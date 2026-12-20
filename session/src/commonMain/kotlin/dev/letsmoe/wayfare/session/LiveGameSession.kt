package dev.letsmoe.wayfare.session

import dev.letsmoe.wayfare.engine.GameDefinition
import dev.letsmoe.wayfare.engine.GameFold
import dev.letsmoe.wayfare.engine.GeoPoint
import dev.letsmoe.wayfare.engine.HybridClock
import dev.letsmoe.wayfare.engine.LogEvent
import dev.letsmoe.wayfare.engine.Rules
import dev.letsmoe.wayfare.engine.Scope
import dev.letsmoe.wayfare.engine.ScriptHostFactory
import dev.letsmoe.wayfare.engine.StepResult
import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.ValueCodec
import dev.letsmoe.wayfare.engine.long
import dev.letsmoe.wayfare.engine.table
import dev.letsmoe.wayfare.engine.tableOf
import dev.letsmoe.wayfare.engine.text
import dev.letsmoe.wayfare.engine.toHex
import dev.letsmoe.wayfare.nostr.Backfill
import dev.letsmoe.wayfare.nostr.ConnectionState
import dev.letsmoe.wayfare.nostr.Envelope
import dev.letsmoe.wayfare.nostr.GameKeys
import dev.letsmoe.wayfare.nostr.Invite
import dev.letsmoe.wayfare.nostr.KeyPair
import dev.letsmoe.wayfare.nostr.NostrEvent
import dev.letsmoe.wayfare.nostr.Outbox
import dev.letsmoe.wayfare.nostr.RelayPool
import dev.letsmoe.wayfare.nostr.RelayTransport
import dev.letsmoe.wayfare.nostr.TeamKeyGrants
import dev.letsmoe.wayfare.nostr.TeamKeys
import dev.letsmoe.wayfare.session.model.ActionSpec
import dev.letsmoe.wayfare.session.model.GameScreen
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.session.model.Phase
import dev.letsmoe.wayfare.session.model.PlayerPosition
import dev.letsmoe.wayfare.session.model.SharePolicy
import dev.letsmoe.wayfare.session.model.ViewParser
import dev.letsmoe.wayfare.session.model.Widget
import dev.letsmoe.wayfare.session.store.GameRecord
import dev.letsmoe.wayfare.session.store.GameStore
import dev.letsmoe.wayfare.session.sync.Chunks
import dev.letsmoe.wayfare.session.sync.InnerEvents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile
import kotlin.io.encoding.Base64

/**
 * One game on this phone, connected to its relays: it turns relay traffic into log events for the
 * engine, the player's actions into signed and sealed events, and the engine's view into the
 * [GameScreen] the UI draws. It also runs the phone's automatic actions, shares the player's
 * position as the game allows, hands out team keys, and raises notifications.
 *
 * All game state is touched on one single-threaded context, so the engine never sees two callers.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class LiveGameSession(
    private var record: GameRecord,
    private val identity: KeyPair,
    private val playerName: suspend () -> String,
    private val store: GameStore,
    private val services: DeviceServices,
    private val scripts: ScriptHostFactory,
    private val transport: RelayTransport,
    private val webLinkBase: String,
    private val onRecordChanged: suspend (GameRecord) -> Unit,
) : GameSession {
    override val gameId: String = record.gameId
    private val me = identity.publicKeyHex
    private val gameKeys = GameKeys.fromSecret(record.gameKey)
    private val context = Dispatchers.Default.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + context)
    private val clock = HybridClock(services::now)
    private val assembler = Chunks.Assembler()

    private val inner = LinkedHashMap<String, NostrEvent>()
    private val log = LinkedHashMap<String, LogEvent>()
    private var genesis: LogEvent? = null
    private var fold: GameFold? = null
    private var teamKeyBytes: Map<String, ByteArray> = emptyMap()
    private val ownSeq = mutableMapOf<Scope, Long>()
    private val ownOutcomes = mutableMapOf<String, StepResult>()
    private var corrections: List<String> = emptyList()
    private var correctionsShownAt = 0L
    private var seenFeed: MutableSet<String> = mutableSetOf()
    private var firstRefresh = true
    private var joinSent = false
    private var grantSent = false
    private var lastPresenceAt = 0L
    private var lastReceivedAt: Long? = null
    private val automationFirstSeen = mutableMapOf<String, Long>()
    private val automationSent = mutableMapOf<String, Long>()
    private var pool: RelayPool? = null
    private var outbox: Outbox? = null
    private var cursor: Long = 0
    private val positionsByPlayer = mutableMapOf<String, PlayerPosition>()

    @Volatile
    private var bodies: Map<String, Value> = emptyMap()

    private val screenFlow = MutableStateFlow<GameScreen?>(null)
    private val positionFlow = MutableStateFlow<List<PlayerPosition>>(emptyList())

    override val screen: StateFlow<GameScreen?> get() = screenFlow
    override val positions: StateFlow<List<PlayerPosition>> get() = positionFlow

    override val invite: InviteLinks
        get() {
            val invite = Invite(record.gameKey, record.relays)
            return InviteLinks(appLink = invite.encode(), webLink = invite.toWebLink(webLinkBase), code = invite.toBlob())
        }

    /** Loads the stored game, connects to the relays and starts the background work. */
    suspend fun connect(): Unit =
        withContext(context) {
            teamKeyBytes = store.teamKeys(gameId)
            seenFeed = store.seenFeed(gameId).toMutableSet()
            cursor = store.cursor(gameId) ?: 0
            ingest(store.events(gameId), persist = false)
            rebuildFold()
            val relays = RelayPool(record.relays, transport, scope)
            pool = relays
            outbox = Outbox(store.outbox(gameId), relays, nowMillis = services::now).also { it.start(scope) }
            scope.launch { followLive(relays) }
            scope.launch { catchUpPeriodically(relays) }
            scope.launch { tickPeriodically() }
            refresh()
        }

    /** Stops all background work; the game stays stored. */
    fun stop() {
        pool?.close()
        scope.cancel()
    }

    /** Publishes the game's first event: its rules, parameters and teams. Only the creator calls this. */
    suspend fun publishGenesis(
        definition: GameDefinition,
        teams: List<TeamDraft>,
    ) {
        val body = Value.Table(fields = definition.toValue().fields + ("teams" to teamsValue(teams)))
        publish(GameDefinition.GENESIS_TYPE, body)
    }

    override suspend fun pickTeam(teamId: String) {
        publish("pick_team", tableOf("team" to teamId))
    }

    override suspend fun setTeams(teams: List<TeamDraft>) {
        publish("set_teams", tableOf("teams" to teamsValue(teams)))
    }

    override suspend fun start(): ActionResult = resultOf(publish("start", Value.Empty))

    override suspend fun perform(
        action: ActionSpec,
        args: Map<String, Value>,
    ): ActionResult =
        withContext(context) {
            if (fold == null) return@withContext ActionResult.Unavailable("the game is still loading")
            // A position goes into the log only when the rules ask for one: hiders' positions must not leak.
            val location =
                if (action.needsLocation) {
                    services.location.value ?: return@withContext ActionResult.Unavailable("waiting for your location")
                } else {
                    null
                }
            val scope =
                if (action.team) {
                    val team = myTeam() ?: return@withContext ActionResult.Unavailable("you are not in a team")
                    if (team !in teamKeyBytes) return@withContext ActionResult.Unavailable("waiting for your team's key")
                    Scope.Team(team)
                } else {
                    Scope.Game
                }
            val body = tableOf("name" to action.action, "args" to Value.Table(fields = action.presetArgs.fields + args))
            resultOf(publish("action", body, scope, location))
        }

    override suspend fun attachPhoto(jpeg: ByteArray): Value = tableOf("thumb" to Base64.encode(jpeg))

    override fun eventBody(eventId: String): Value? = bodies[eventId]

    // ----------------------------------------------------------------- receiving

    private suspend fun followLive(relays: RelayPool) {
        Backfill(gameKeys)
            .live(relays, since = services.now() / MILLIS - LIVE_LOOKBACK_SECONDS) { services.now() / MILLIS }
            .collect { outer -> withContext(context) { receive(listOf(outer)) } }
    }

    private suspend fun catchUpPeriodically(relays: RelayPool) {
        while (scope.isActive) {
            catchUp(relays, from = cursor)
            delay(CATCH_UP_INTERVAL_MS)
        }
    }

    private suspend fun catchUp(
        relays: RelayPool,
        from: Long,
    ) {
        val since = if (from == 0L) record.createdAt / MILLIS else from
        val found = runCatching { Backfill(gameKeys).catchUp(relays, since, services.now() / MILLIS) }.getOrDefault(emptyList())
        withContext(context) { receive(found) }
    }

    private suspend fun receive(outers: List<NostrEvent>) {
        if (outers.isEmpty()) return
        val keys = teamKeyBytes.values.map { TeamKeys.fromSecret(it) }
        val wholes = mutableListOf<NostrEvent>()
        for (outer in outers) {
            val opened = Envelope.open(outer, gameKeys, keys) ?: continue
            if (outer.createdAt > cursor) cursor = outer.createdAt
            lastReceivedAt = services.now()
            when (InnerEvents.typeOf(opened.event)) {
                InnerEvents.TYPE_PRESENCE -> receivePresence(opened.event)
                InnerEvents.TYPE_CHUNK -> assembler.add(opened.event)?.let { wholes += it }
                else -> wholes += opened.event
            }
        }
        store.saveCursor(gameId, cursor)
        ingest(wholes, persist = true)
        refresh()
    }

    /** Adds signed events to the log; returns the ones that were new. */
    private suspend fun ingest(
        events: List<NostrEvent>,
        persist: Boolean,
    ): List<LogEvent> {
        val fresh =
            events.filter { it.id !in inner && it.verify() }.mapNotNull { event ->
                InnerEvents.toLogEvent(event, gameId)?.let { event to it }
            }
        if (fresh.isEmpty()) return emptyList()
        if (persist) store.addEvents(gameId, fresh.map { it.first })
        fresh.forEach { (event, logEvent) ->
            inner[event.id] = event
            log[event.id] = logEvent
            clock.observe(logEvent.hlc)
            if (logEvent.author == me) ownSeq[logEvent.scope] = maxOf(ownSeq[logEvent.scope] ?: 0, logEvent.seq)
            if (logEvent.type == GameDefinition.GENESIS_TYPE && genesis == null) genesis = logEvent
        }
        bodies = log.mapValues { it.value.body }
        val logEvents = fresh.map { it.second }
        val current = fold
        if (current == null) {
            rebuildFold()
        } else {
            current.insert(logEvents)
        }
        if (logEvents.any { it.type == InnerEvents.TYPE_TEAM_KEY_GRANT }) applyTeamKeyGrants()
        return logEvents
    }

    private fun receivePresence(event: NostrEvent) {
        if (event.pubkey == me) return
        val body = InnerEvents.presenceBody(event, gameId) ?: return
        val lat = body["lat"].long ?: return
        val lon = body["lon"].long ?: return
        val players = screenFlow.value?.players.orEmpty()
        positionsByPlayer[event.pubkey] =
            PlayerPosition(
                player = event.pubkey,
                team = players.firstOrNull { it.id == event.pubkey }?.team,
                position = LatLon(lat, lon),
                accuracyMeters = body["acc"].long ?: 0,
                at = body["at"].long ?: event.createdAt * MILLIS,
            )
    }

    // ----------------------------------------------------------------- the engine

    private fun rebuildFold() {
        val first = genesis ?: return
        fold?.close()
        val definition =
            runCatching { GameDefinition.fromValue(first.body) }.getOrElse {
                fold = null
                return
            }
        val created =
            runCatching {
                GameFold({ Rules(scripts.create(), definition, me = me, gameSeed = gameId, teamSecrets = teamKeyBytes) })
            }.getOrNull()
        fold = created
        created?.insert(log.values.filter { it.type != InnerEvents.TYPE_PRESENCE })
    }

    private fun myTeam(): String? = screenFlow.value?.myTeam

    /** Grant events for [team] in log order; the first one is the team's key. */
    private fun grantsFor(team: String): List<LogEvent> =
        log.values
            .filter {
                it.type == InnerEvents.TYPE_TEAM_KEY_GRANT && it.body.table
                    ?.get("team")
                    ?.text == team
            }.sortedBy { it.orderKey }

    /** The key in [grant] addressed to this player, if any. */
    private fun keyFrom(grant: LogEvent): ByteArray? {
        val sealed =
            grant.body.table
                ?.get("keys")
                ?.table
                ?.get(me)
                ?.text ?: return null
        return runCatching { TeamKeyGrants.decrypt(sealed, identity, grant.author) }.getOrNull()
    }

    /**
     * Team keys travel as grants in the game log. If several members raced to create one, the first
     * grant in log order wins on every phone. A new key means the private state must be recomputed.
     */
    private suspend fun applyTeamKeyGrants() {
        val team = currentTeam() ?: return
        val key = grantsFor(team).firstOrNull()?.let(::keyFrom) ?: return
        if (teamKeyBytes[team]?.contentEquals(key) == true) return
        teamKeyBytes = teamKeyBytes + (team to key)
        store.saveTeamKey(gameId, team, key)
        rebuildFold()
        // Team events that arrived before the key could not be opened; fetch them again.
        pool?.let { relays -> scope.launch { catchUp(relays, from = 0) } }
    }

    /** This player's team, read from the engine directly (the screen may lag behind). */
    private fun currentTeam(): String? {
        val view = fold?.view(me, services.now()) as? Value.Table ?: return null
        return view["team"].text
    }

    /**
     * The team whose key this phone should create now, or null. The member with the lowest id
     * creates it; anyone does if that member stays silent for a minute after the start.
     */
    private fun teamNeedingKey(screen: GameScreen): String? {
        val team = screen.myTeam?.takeIf { !grantSent && screen.phase == Phase.Running } ?: return null
        if (grantsFor(team).isNotEmpty()) return null
        val members = screen.players.filter { it.team == team }.map { it.id }
        val startedAt =
            log.values
                .firstOrNull { it.type == "start" }
                ?.hlc
                ?.millis ?: return null
        val myTurn = members.minOrNull() == me || services.now() - startedAt > TEAM_KEY_FALLBACK_MS
        return team.takeIf { myTurn }
    }

    private suspend fun maybeIssueTeamKey(screen: GameScreen) {
        val team = teamNeedingKey(screen) ?: return
        grantSent = true
        val key = KeyPair.generate().secretKey
        val members = screen.players.filter { it.team == team }.map { it.id }
        val keys = members.associateWith { member -> TeamKeyGrants.encrypt(key, identity, member) }
        publish(InnerEvents.TYPE_TEAM_KEY_GRANT, tableOf("team" to team, "keys" to keys))
    }

    // ----------------------------------------------------------------- publishing

    /** Signs, applies and queues one log event; returns its id. */
    private suspend fun publish(
        type: String,
        body: Value,
        scope: Scope = Scope.Game,
        location: GeoPoint? = null,
    ): String =
        withContext(context) {
            val seq = (ownSeq[scope] ?: 0) + 1
            ownSeq[scope] = seq
            val event = InnerEvents.sign(identity, gameId, scope, seq, clock.next(), type, body, location)
            ingest(listOf(event), persist = true)
            seal(event, scope)
            refresh()
            event.id
        }

    private suspend fun seal(
        event: NostrEvent,
        scope: Scope,
    ) {
        val team = (scope as? Scope.Team)?.let { teamKeyBytes[it.teamId] }?.let { TeamKeys.fromSecret(it) }
        val parts = if (Chunks.needsSplitting(event)) Chunks.split(identity, gameId, event) else listOf(event)
        val now = services.now() / MILLIS
        parts.forEach { part -> outbox?.enqueue(Envelope.seal(part, gameKeys, team, now)) }
    }

    private suspend fun resultOf(eventId: String): ActionResult =
        withContext(context) {
            when (val outcome = fold?.outcomes?.get(eventId)) {
                StepResult.Accepted -> {
                    ownOutcomes[eventId] = outcome
                    ActionResult.Done
                }

                is StepResult.Rejected -> {
                    ActionResult.Refused(outcome.reason)
                }

                is StepResult.Failed -> {
                    ActionResult.Refused("the game script failed: ${outcome.message.take(MESSAGE_LIMIT)}")
                }

                null -> {
                    ActionResult.Unavailable("the game is still loading")
                }
            }
        }

    // ----------------------------------------------------------------- periodic work

    private suspend fun tickPeriodically() {
        var tick = 0L
        while (scope.isActive) {
            delay(TICK_MS)
            tick++
            withContext(context) {
                val now = services.now()
                // The screen is rebuilt when something can have changed: a timer fired, or on the slow
                // tick (connection state, positions). Countdowns tick in the UI on their own, and a
                // game's view can be large (every station of a country), so not every second.
                val timerFired =
                    fold?.let { current -> current.nextTimer()?.takeIf { it <= now }?.let { current.advanceTo(now) } } != null
                val slow = tick % SLOW_TICKS == 0L
                if (slow) slowTick(now)
                if (timerFired || slow) refresh()
            }
        }
    }

    private suspend fun slowTick(now: Long) {
        val screen = screenFlow.value ?: return
        maybeIssueTeamKey(screen)
        runAutomations(screen, now)
        sharePosition(screen, now)
        resealStale(now)
    }

    /**
     * Publishes what the game wants this phone to do on its own. Teammates' phones would all do the
     * same, so only the teammate with the lowest id acts at once; the others step in if nothing
     * happened after a while.
     */
    private suspend fun runAutomations(
        screen: GameScreen,
        now: Long,
    ) {
        val current = fold ?: return
        if (screen.phase != Phase.Running) return
        val location = services.location.value
        val device = tableOf("location" to location?.let { tableOf("lat" to it.latE6, "lon" to it.lonE6) })
        val actions = (current.automate(me, now, device) as? Value.Table)?.items.orEmpty().mapNotNull { it.table }
        val teammates = screen.players.filter { it.team == screen.myTeam }.map { it.id }
        val first = teammates.minOrNull() == me
        val due =
            actions.filter { action ->
                val key = ValueCodec.encode(action).toHex()
                val seenAt = automationFirstSeen.getOrPut(key) { now }
                val recentlySent = automationSent[key]?.let { now - it < AUTOMATION_REPEAT_MS } == true
                val myTurn = first || now - seenAt >= AUTOMATION_BACKUP_MS
                (!recentlySent && myTurn).also { if (it) automationSent[key] = now }
            }
        for (action in due) publishAutomation(action, location)
    }

    /**
     * Publishes one automatic action. As for a player's action, the position goes along only when
     * the rules ask for it, and an action that needs one waits until the phone has one.
     */
    private suspend fun publishAutomation(
        action: Value.Table,
        location: GeoPoint?,
    ) {
        val name = action["action"].text ?: return
        val needsLocation = action["needs_location"] == Value.Bool(true)
        if (needsLocation && location == null) return
        publish(
            "action",
            tableOf("name" to name, "args" to (action["args"].table ?: Value.Empty)),
            location = location.takeIf { needsLocation },
        )
    }

    private fun sharePosition(
        screen: GameScreen,
        now: Long,
    ) {
        val policy = screen.share
        val location = services.location.value ?: return
        val every =
            when (policy.mode) {
                SharePolicy.Mode.Hidden -> return
                SharePolicy.Mode.Always -> ALWAYS_SHARE_MS
                SharePolicy.Mode.Interval -> policy.everyMillis ?: ALWAYS_SHARE_MS
            }
        if (now - lastPresenceAt < every) return
        val team = screen.myTeam
        val audience = if (policy.to == SharePolicy.Audience.Team && team != null) Scope.Team(team) else Scope.Game
        val teamKey = (audience as? Scope.Team)?.let { teamKeyBytes[it.teamId] }
        if (audience is Scope.Team && teamKey == null) return
        lastPresenceAt = now
        val body =
            tableOf(
                "lat" to location.latE6,
                "lon" to location.lonE6,
                "acc" to location.accuracyMeters,
                "at" to now,
                "events" to log.size.toLong(),
                "hash" to fold?.publicStateHash(),
            )
        val event = InnerEvents.presence(identity, gameId, audience, now, body)
        val sealed = Envelope.seal(event, gameKeys, teamKey?.let { TeamKeys.fromSecret(it) }, now / MILLIS)
        pool?.let { relays -> scope.launch { runCatching { relays.publish(sealed) } } }
    }

    /**
     * An event that waited in the outbox for long carries an old hourly tag, which live subscribers
     * no longer watch. Seal it again with a fresh tag; the inner event, and so its id, stays the same.
     */
    private suspend fun resealStale(now: Long) {
        val queue = store.outbox(gameId)
        val cutoff = now / MILLIS - RESEAL_AFTER_SECONDS
        val keys = teamKeyBytes.values.map { TeamKeys.fromSecret(it) }
        for (entry in queue.pending().filter { it.enqueuedAt < cutoff }) {
            val opened = Envelope.open(entry.event, gameKeys, keys) ?: continue
            val team = if (opened.teamScoped) InnerEvents.toLogEvent(opened.event, gameId)?.scope else null
            queue.remove(entry.event.id)
            seal(opened.event, team ?: Scope.Game)
        }
    }

    // ----------------------------------------------------------------- the screen

    private suspend fun refresh() {
        val current = fold ?: return
        val now = services.now()
        val view = current.view(me, now) as? Value.Table ?: return
        val parsed = ViewParser.parse(gameId, view)
        updateCorrections(current, now)
        val connected = pool?.urls.orEmpty().count { pool?.connection(it)?.state?.value == ConnectionState.Connected }
        val screen =
            parsed.copy(
                connection =
                    dev.letsmoe.wayfare.session.model.ConnectionState(
                        relaysConnected = connected,
                        relaysTotal = record.relays.size,
                        unsentEvents = runCatching { outbox?.pendingCount() ?: 0 }.getOrDefault(0),
                        lastReceivedAt = lastReceivedAt,
                    ),
                corrections = corrections,
            )
        screenFlow.value = screen
        positionFlow.value = positionsByPlayer.values.filter { now - it.at < POSITION_MAX_AGE_MS }.sortedBy { it.player }
        joinIfNeeded(screen)
        notifyNewFeed(screen, now)
        scheduleTimers(screen, now)
        saveRecordIfChanged(screen)
    }

    private suspend fun joinIfNeeded(screen: GameScreen) {
        if (joinSent || screen.phase != Phase.Lobby || screen.players.any { it.id == me }) return
        joinSent = true
        publish("join", tableOf("name" to playerName()))
    }

    /** Own actions that a late event undid are reported once, so the player is not left confused. */
    private fun updateCorrections(
        current: GameFold,
        now: Long,
    ) {
        val undone =
            ownOutcomes.mapNotNull { (id, before) ->
                val after = current.outcomes[id]
                if (before == StepResult.Accepted && after is StepResult.Rejected) id to after.reason else null
            }
        undone.forEach { (id, _) -> ownOutcomes.remove(id) }
        if (undone.isNotEmpty()) {
            corrections =
                undone.map { (id, reason) ->
                    val name =
                        log[id]
                            ?.body
                            ?.table
                            ?.get("name")
                            ?.text ?: "your action"
                    "Something happened earlier that you had not seen yet: “$name” was undone ($reason)."
                }
            correctionsShownAt = now
        } else if (corrections.isNotEmpty() && now - correctionsShownAt > CORRECTION_SHOW_MS) {
            corrections = emptyList()
        }
    }

    private suspend fun notifyNewFeed(
        screen: GameScreen,
        now: Long,
    ) {
        val fresh = screen.feed.filter { it.id !in seenFeed }
        if (fresh.isEmpty()) return
        seenFeed.addAll(fresh.map { it.id })
        store.markFeedSeen(gameId, fresh.map { it.id })
        // After a restart the whole history is "new"; only recent entries deserve a notification.
        val worthNotifying = if (firstRefresh) fresh.filter { now - it.time < STALE_NOTIFICATION_MS } else fresh
        firstRefresh = false
        worthNotifying.forEach { services.notify(gameId, screen.gameName, it) }
    }

    private var lastAlerts: List<TimerAlert> = emptyList()

    private fun scheduleTimers(
        screen: GameScreen,
        now: Long,
    ) {
        val alerts =
            screen.widgets
                .filterIsInstance<Widget.Timer>()
                .mapNotNull { timer -> timer.at?.takeIf { it > now }?.let { TimerAlert("${timer.label}@$it", timer.label, it) } }
        if (alerts == lastAlerts) return
        lastAlerts = alerts
        services.scheduleTimerAlerts(gameId, screen.gameName, alerts)
    }

    private suspend fun saveRecordIfChanged(screen: GameScreen) {
        val phase = screen.phase.name.lowercase()
        val gameType = (
            genesis
                ?.body
                ?.table
                ?.get("main")
                ?.text ?: record.gameType
        )
        if (record.phase == phase && record.name == screen.gameName && record.gameType == gameType) return
        record = record.copy(phase = phase, name = screen.gameName, gameType = gameType)
        store.saveGame(record)
        onRecordChanged(record)
    }

    private fun teamsValue(teams: List<TeamDraft>): Value =
        dev.letsmoe.wayfare.engine.valueOf(
            teams.map { team -> listOfNotNull("id" to team.id, "name" to team.name, team.color?.let { "color" to it }).toMap() },
        )

    private companion object {
        const val MILLIS = 1000L
        const val TICK_MS = 1_000L
        const val SLOW_TICKS = 10L
        const val CATCH_UP_INTERVAL_MS = 5 * 60_000L
        const val LIVE_LOOKBACK_SECONDS = 2 * 3600L
        const val TEAM_KEY_FALLBACK_MS = 60_000L
        const val AUTOMATION_REPEAT_MS = 2 * 60_000L
        const val AUTOMATION_BACKUP_MS = 30_000L
        const val ALWAYS_SHARE_MS = 60_000L
        const val RESEAL_AFTER_SECONDS = 45 * 60L
        const val POSITION_MAX_AGE_MS = 20 * 60_000L
        const val CORRECTION_SHOW_MS = 30_000L
        const val STALE_NOTIFICATION_MS = 10 * 60_000L
        const val MESSAGE_LIMIT = 200
    }
}
