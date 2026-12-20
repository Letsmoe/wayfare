package dev.letsmoe.wayfare.session

import dev.letsmoe.wayfare.engine.GeoPoint
import dev.letsmoe.wayfare.engine.ScriptHostFactory
import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.valueOf
import dev.letsmoe.wayfare.games.BuiltInGames
import dev.letsmoe.wayfare.lua.LuaScriptHost
import dev.letsmoe.wayfare.nostr.LocalRelay
import dev.letsmoe.wayfare.nostr.RelayTransport
import dev.letsmoe.wayfare.session.model.FeedEntry
import dev.letsmoe.wayfare.session.model.GameScreen
import dev.letsmoe.wayfare.session.model.Phase
import dev.letsmoe.wayfare.session.model.Widget
import dev.letsmoe.wayfare.session.store.InMemoryGameStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Two phones, each with the full core, playing through an in-memory relay: everything real
 * (signing, NIP-44 sealing, the outbox, backfill, team key grants) except the network.
 */
open class TwoPhonesTest {
    /** Where the phones' events go; [RealRelaysTwoPhonesTest] swaps in public relays. */
    protected open val transport: RelayTransport = LocalRelay()
    protected open val relays: List<String> = listOf("wss://local-a", "wss://local-b")

    /** Lets a subclass skip the test (for example without network). */
    protected open fun enabled(): Boolean = true

    private val scripts = ScriptHostFactory { LuaScriptHost() }
    private val minute = 60_000L

    private class Phone(
        start: Long,
    ) : DeviceServices {
        var clock = start
        val notifications = mutableListOf<FeedEntry>()
        override val location: MutableStateFlow<GeoPoint?> = MutableStateFlow(null)

        override fun now(): Long = clock

        override fun notify(
            gameId: String,
            gameName: String,
            entry: FeedEntry,
        ) {
            notifications += entry
        }

        override fun scheduleTimerAlerts(
            gameId: String,
            gameName: String,
            timers: List<TimerAlert>,
        ) = Unit
    }

    private val start = System.currentTimeMillis()
    private val anaPhone = Phone(start)
    private val benPhone = Phone(start)

    private suspend fun core(
        phone: Phone,
        name: String,
    ): WayfareCore =
        WayfareCore(
            settings = InMemorySettings(),
            store = InMemoryGameStore(),
            services = phone,
            scripts = scripts,
            transport = transport,
            geoData = NoGeoData,
            webLinkBase = "https://example.org/wayfare",
        ).also {
            it.load()
            it.setRelays(relays)
            it.setName(name)
        }

    private suspend fun StateFlow<GameScreen?>.awaitThat(check: (GameScreen) -> Boolean): GameScreen =
        withTimeout(90_000) {
            while (true) {
                val screen = value
                if (screen != null && check(screen)) return@withTimeout screen
                kotlinx.coroutines.delay(50)
            }
            @Suppress("UNREACHABLE_CODE")
            error("unreachable")
        }

    @Test
    fun `a game created on one phone is joined from its invite and played on both`() =
        runBlocking {
            if (!enabled()) return@runBlocking
            val ana = core(anaPhone, "Ana")
            val ben = core(benPhone, "Ben")
            val params =
                GameSetup.hideAndSeek(
                    center = model(52.52, 13.405),
                    radiusMeters = 3_000,
                    stations = listOf(Station("alex", "Alexanderplatz", model(52.521918, 13.413215))),
                    hidingMinutes = 1,
                )
            val gameId =
                ana.createGame(
                    CreateGameRequest(BuiltInGames.hideAndSeek.id, params, listOf(TeamDraft("red", "Red"), TeamDraft("blue", "Blue"))),
                )
            val anaGame = ana.session(gameId)
            anaGame.screen.awaitThat { it.phase == Phase.Lobby && it.players.any { p -> p.name == "Ana" } }

            val joinedId = ben.joinGame(anaGame.invite.webLink)
            assertEquals(gameId, joinedId)
            val benGame = ben.session(gameId)
            benGame.screen.awaitThat { screen -> screen.phase == Phase.Lobby && screen.players.size == 2 }
            anaGame.screen.awaitThat { it.players.size == 2 }

            anaGame.pickTeam("red")
            benGame.pickTeam("blue")
            anaGame.screen.awaitThat { screen -> screen.players.all { it.team != null } }
            assertEquals(ActionResult.Done, anaGame.start())
            benGame.screen.awaitThat { it.phase == Phase.Running }

            // The hiders' phone creates the team key and the private side starts working.
            anaPhone.clock += 15_000
            benPhone.clock += 15_000
            anaGame.screen.awaitThat { screen -> screen.widgets.any { it is Widget.Hand } }

            anaPhone.clock += 2 * minute
            benPhone.clock += 2 * minute
            benGame.screen.awaitThat { screen -> screen.widgets.any { it is Widget.Header && it.title.contains("seeking") } }

            benPhone.location.value = GeoPoint.fromDegrees(52.5225, 13.4024)
            anaPhone.location.value = GeoPoint.fromDegrees(52.5219, 13.4132)
            val ask =
                benGame.screen.value!!
                    .widgets
                    .filterIsInstance<Widget.Actions>()
                    .flatMap { it.actions }
                    .first { it.action == "ask" }
            assertEquals(ActionResult.Done, benGame.perform(ask, mapOf("question" to valueOf("radius:1000"))))

            // Ana's phone answers by itself (automation runs on the slow tick).
            val answered =
                benGame.screen.awaitThat { screen ->
                    screen.widgets.filterIsInstance<Widget.Questions>().any { q -> q.items.any { it.answer != null } }
                }
            val answer =
                answered.widgets
                    .filterIsInstance<Widget.Questions>()
                    .first()
                    .items
                    .first()
                    .answer
            assertEquals("yes", answer)
            assertTrue(benPhone.notifications.isNotEmpty(), "the seeker was notified")
        }

    private fun model(
        latitude: Double,
        longitude: Double,
    ) = dev.letsmoe.wayfare.session.model.LatLon(
        (latitude * 1e6).toLong(),
        (longitude * 1e6).toLong(),
    )

    private object NoGeoData : GeoData {
        override suspend fun stations(
            center: dev.letsmoe.wayfare.session.model.LatLon,
            radiusMeters: Long,
        ): List<Station> = emptyList()

        override suspend fun regions(
            center: dev.letsmoe.wayfare.session.model.LatLon,
            radiusMeters: Long,
            adminLevel: Int,
        ): List<Region> = emptyList()
    }

    @Suppress("unused")
    private fun unused(value: Value) = value
}
