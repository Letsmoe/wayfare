package dev.letsmoe.wayfare.engine

/**
 * A game's state as a deterministic fold over its log, kept up to date as events arrive in any
 * order. Every device that holds the same events computes the same public state.
 *
 * How it stays correct when events arrive late:
 * - Events are kept sorted by [LogEvent.orderKey]. An event that belongs before ones already
 *   applied rolls the rules back to the latest snapshot before its place and replays from there.
 * - Timers fire as virtual events: a timer due at `t` fires before the first event stamped `>= t`.
 *   [advanceTo] also fires due timers so the live state follows the clock; if an event stamped
 *   earlier arrives afterwards, that counts as late and triggers a replay as well.
 * - An event the rules reject, or that fails in the script, leaves no trace: the state from just
 *   before it is restored. Its [outcomes] entry says why.
 *
 * Not thread-safe; one caller drives it.
 *
 * @param createRules Builds fresh rules in their initial state; called again only if a snapshot
 *   cannot be restored.
 */
public class GameFold(
    private val createRules: () -> Rules,
    private val snapshotInterval: Int = DEFAULT_SNAPSHOT_INTERVAL,
) : AutoCloseable {
    private var rules: Rules = createRules()
    private val log = ArrayList<LogEvent>()
    private val ids = HashSet<String>()

    /** snapshots[i] is the state after the first `snapshotIndex[i]` events, timers due by then fired. */
    private val snapshotIndex = ArrayList<Int>()
    private val snapshots = ArrayList<ByteArray>()

    /** How many events of [log] the live rules have applied. */
    private var applied = 0

    /** The time up to which the live rules have fired timers. */
    private var advancedTo = Long.MIN_VALUE

    private val outcomeById = HashMap<String, StepResult>()

    /**
     * Failures that leave no outcome: timers and private reactions whose script failed. The public
     * state is unaffected by design, but these are bugs in a game script worth surfacing.
     */
    public val diagnostics: MutableList<String> = mutableListOf()

    /** Number of full or partial replays so far; useful in tests and diagnostics. */
    public var replays: Int = 0
        private set

    init {
        takeSnapshot(0)
    }

    /** The events applied, in their total order. */
    public val events: List<LogEvent> get() = log

    /** Whether each event was accepted, rejected or failed, by event id. */
    public val outcomes: Map<String, StepResult> get() = outcomeById

    public fun contains(eventId: String): Boolean = eventId in ids

    /**
     * Adds events (duplicates are ignored) and brings the state up to date.
     * Returns the events that were new.
     */
    public fun insert(newEvents: Collection<LogEvent>): List<LogEvent> {
        val fresh = newEvents.filter { ids.add(it.id) }.sortedBy { it.orderKey }
        if (fresh.isEmpty()) return fresh
        val earliest = fresh.first()
        val appendsAtEnd = log.isEmpty() || earliest.orderKey > log.last().orderKey
        fresh.forEach { insertSorted(it) }
        if (appendsAtEnd && applied == log.size - fresh.size && earliest.hlc.millis >= advancedTo) {
            applyFrom(applied)
        } else {
            replayFrom(log.indexOf(earliest))
        }
        return fresh
    }

    /** Fires the timers due by [now] on the live state, so it reflects the clock. */
    public fun advanceTo(now: Long) {
        fireTimersUpTo(now)
    }

    /** When the next timer fires, if any; the caller should [advanceTo] that time. */
    public fun nextTimer(): Long? = rules.nextTimer()

    public fun publicStateHash(): String = rules.publicStateHash()

    /** The full live state, including this device's private part; for diagnostics and tests. */
    public fun stateBytes(): ByteArray = rules.snapshot()

    public fun view(
        player: String,
        now: Long,
    ): Value = rules.view(player, now)

    public fun automate(
        player: String,
        now: Long,
        device: Value,
    ): Value = rules.automate(player, now, device)

    override fun close() {
        rules.close()
    }

    private fun insertSorted(event: LogEvent) {
        var low = 0
        var high = log.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (log[mid].orderKey < event.orderKey) low = mid + 1 else high = mid
        }
        log.add(low, event)
    }

    private fun replayFrom(position: Int) {
        replays++
        var i = snapshotIndex.size - 1
        while (snapshotIndex[i] > position) i--
        val start = snapshotIndex[i]
        // Snapshots after the insertion point describe a past that no longer happened.
        while (snapshotIndex.size > i + 1) {
            snapshotIndex.removeAt(snapshotIndex.size - 1)
            snapshots.removeAt(snapshots.size - 1)
        }
        rules.restore(snapshots[i])
        applied = start
        advancedTo = if (start == 0) Long.MIN_VALUE else log[start - 1].hlc.millis
        for (k in start until log.size) outcomeById.remove(log[k].id)
        applyFrom(start)
    }

    private fun applyFrom(start: Int) {
        for (k in start until log.size) {
            applyEvent(log[k])
            applied = k + 1
            if (applied % snapshotInterval == 0) takeSnapshot(applied)
        }
    }

    private fun applyEvent(event: LogEvent) {
        fireTimersUpTo(event.hlc.millis)
        val before = rules.snapshot()
        val result =
            when (event.scope) {
                Scope.Game -> rules.applyPublic(event)
                is Scope.Team -> rules.applyTeam(event)
            }
        if (result != StepResult.Accepted) {
            rules.restore(before)
        } else if (event.scope == Scope.Game) {
            reactPrivately(event.id)
        }
        outcomeById[event.id] = result
        if (event.hlc.millis > advancedTo) advancedTo = event.hlc.millis
    }

    private fun fireTimersUpTo(time: Long) {
        var due = rules.nextTimer()
        while (due != null && due <= time) {
            val timerId = rules.nextTimerId()
            val before = rules.snapshot()
            val result = rules.fireTimer(timerId)
            if (result == StepResult.Accepted) {
                reactPrivately(timerId)
            } else {
                diagnostics += "timer $timerId: $result"
                rules.restore(before)
                rules.dropTimer()
            }
            due = rules.nextTimer()
        }
        if (time > advancedTo) advancedTo = time
    }

    /** A failure in private reactions must never undo the public step every device agreed on. */
    private fun reactPrivately(occurrenceId: String) {
        if (!rules.hasPrivateState()) return
        val before = rules.snapshot()
        val result = rules.reactPrivate(occurrenceId)
        if (result != StepResult.Accepted) {
            diagnostics += "private reaction to $occurrenceId: $result"
            rules.restore(before)
        }
    }

    private fun takeSnapshot(index: Int) {
        snapshotIndex += index
        snapshots += rules.snapshot()
    }

    public companion object {
        public const val DEFAULT_SNAPSHOT_INTERVAL: Int = 8
    }
}
