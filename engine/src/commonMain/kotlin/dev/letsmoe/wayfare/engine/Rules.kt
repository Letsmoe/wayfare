package dev.letsmoe.wayfare.engine

/** What happened when the rules processed one event or timer. */
public sealed interface StepResult {
    public data object Accepted : StepResult

    /** The rules refused the action (`ctx.reject`). The same on every device. */
    public data class Rejected(
        val reason: String,
    ) : StepResult

    /** The script failed: a bug, or the instruction budget ran out. The same on every device. */
    public data class Failed(
        val message: String,
    ) : StepResult
}

/** The game cannot continue on this device; see [ScriptException.OutOfMemory]. */
public class GameHaltedException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * One game's rules running in a [ScriptHost]: the Kotlin side of the prelude's protocol.
 *
 * The state lives inside Lua. This class only moves events in, and snapshots, views and hashes
 * out. It does not roll anything back on its own; [GameFold] decides that.
 *
 * @param me The player this device belongs to; their team's private state is kept here.
 * @param teamSecrets Secrets of the teams this device may read, by team id. They seed private
 *   randomness (card draws) that only teammates can reproduce.
 * @param gameSeed Public seed for shared randomness, usually the genesis event id.
 */
public class Rules(
    private val host: ScriptHost,
    public val definition: GameDefinition,
    private val me: String,
    private val gameSeed: String,
    private val teamSecrets: Map<String, ByteArray> = emptyMap(),
    private val instructionBudget: Long = DEFAULT_INSTRUCTION_BUDGET,
) : AutoCloseable {
    init {
        require(definition.apiVersion == GameDefinition.API_VERSION) {
            "this game needs engine API ${definition.apiVersion}, this app has ${GameDefinition.API_VERSION}"
        }
        val prelude = checkNotNull(EngineLua.sources["prelude"]) { "prelude missing from the build" }
        host.load("=prelude", prelude, instructionBudget)
        callValue("init", tableOf("definition" to definition.toValue(), "me" to me))
    }

    public fun applyPublic(event: LogEvent): StepResult =
        step("apply_public", tableOf("event" to event.toValue(), "seed" to seed(gameSeed, event.id)))

    /** Lets this device's team react privately to the public event or timer that just ran. */
    public fun reactPrivate(occurrenceId: String): StepResult = step("react_private", tableOf("team_seeds" to teamSeeds(occurrenceId)))

    public fun applyTeam(event: LogEvent): StepResult =
        step("apply_team", tableOf("event" to event.toValue(), "team_seeds" to teamSeeds(event.id)))

    /** When the earliest pending timer fires, or null if none is pending. */
    public fun nextTimer(): Long? = callValue("next_timer", Value.Nil).long

    /** Fires the earliest pending timer, whose id is [timerId] (see [nextTimerId]). */
    public fun fireTimer(timerId: String): StepResult = step("fire_timer", tableOf("seed" to seed(gameSeed, timerId)))

    /** Removes the earliest pending timer without running it, after it failed. */
    public fun dropTimer() {
        callValue("drop_timer", Value.Nil)
    }

    /** An id for the timer that fires next, stable across devices; used to seed private reactions. */
    public fun nextTimerId(): String = callValue("next_timer_id", Value.Nil).text ?: ""

    /** Whether this device holds private state that reacts to public events. */
    public fun hasPrivateState(): Boolean = callValue("has_private", Value.Nil).bool == true

    public fun snapshot(): ByteArray = call("snapshot", Value.Nil)

    public fun restore(snapshot: ByteArray) {
        try {
            host.call("restore", snapshot, instructionBudget)
        } catch (error: ScriptException.OutOfMemory) {
            throw GameHaltedException("the rules ran out of memory while restoring", error)
        }
    }

    /** The canonical bytes of the public state; equal on every device that has the same events. */
    public fun publicState(): ByteArray = call("public_state", Value.Nil)

    public fun publicStateHash(): String = Sha256.digest(publicState()).toHex()

    /** What [player] should see at [now]: widgets, prompts and alerts. */
    public fun view(
        player: String,
        now: Long,
    ): Value = callValue("view", tableOf("player" to player, "now" to now))

    /**
     * Actions this device should publish on its own, such as answering a question that can be
     * computed from private state. [device] carries local facts like the current location.
     */
    public fun automate(
        player: String,
        now: Long,
        device: Value,
    ): Value = callValue("automate", tableOf("player" to player, "now" to now, "device" to device))

    override fun close() {
        host.close()
    }

    private fun teamSeeds(occurrenceId: String): Value =
        Value.Table(fields = teamSecrets.mapValues { (_, secret) -> Value.Integer(seed(secret.toHex(), occurrenceId)) })

    private fun step(
        function: String,
        argument: Value,
    ): StepResult =
        try {
            callValue(function, argument)
            StepResult.Accepted
        } catch (error: ScriptException.Error) {
            val message = error.message.orEmpty()
            val marker = message.indexOf(REJECT_MARKER)
            if (marker >= 0) {
                StepResult.Rejected(message.substring(marker + REJECT_MARKER.length))
            } else {
                StepResult.Failed(message)
            }
        } catch (error: ScriptException.BudgetExhausted) {
            StepResult.Failed(error.message.orEmpty())
        }

    private fun callValue(
        function: String,
        argument: Value,
    ): Value = ValueCodec.decode(call(function, argument))

    private fun call(
        function: String,
        argument: Value,
    ): ByteArray =
        try {
            host.call(function, ValueCodec.encode(argument), instructionBudget)
        } catch (error: ScriptException.OutOfMemory) {
            throw GameHaltedException("the rules ran out of memory in $function", error)
        }

    public companion object {
        /** Enough for any sensible handler; a runaway loop stops after about a second on a phone. */
        public const val DEFAULT_INSTRUCTION_BUDGET: Long = 20_000_000

        /** Prefix the prelude puts on the error message of `ctx.reject`. */
        public const val REJECT_MARKER: String = "wayfare:reject:"

        /** 64 bits of SHA-256 over a seed and an occurrence id: the randomness for one event. */
        public fun seed(
            base: String,
            occurrenceId: String,
        ): Long {
            val digest = Sha256.digest("$base/$occurrenceId".encodeToByteArray())
            var seed = 0L
            for (i in 0 until 8) seed = (seed shl 8) or (digest[i].toLong() and 0xFF)
            return seed
        }
    }
}
