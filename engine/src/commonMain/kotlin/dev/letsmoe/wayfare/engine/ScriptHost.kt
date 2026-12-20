package dev.letsmoe.wayfare.engine

/**
 * A sandboxed Lua interpreter, as the engine needs it. Implemented by the `:lua` module.
 *
 * The interface is deliberately tiny: values cross it in [ValueCodec]'s encoding, and the host
 * never calls back into Kotlin. All engine behaviour on the Lua side lives in the prelude
 * (`engine/src/commonMain/lua/prelude.lua`), which the engine loads with [load].
 */
public interface ScriptHost : AutoCloseable {
    /** Compiles and runs [source] in the global environment. Throws [ScriptException]. */
    public fun load(
        chunkName: String,
        source: String,
        instructionBudget: Long,
    )

    /**
     * Calls `__wayfare[function]` with one argument, both encoded with [ValueCodec], and returns
     * the encoded result. Throws [ScriptException].
     */
    public fun call(
        function: String,
        argument: ByteArray,
        instructionBudget: Long,
    ): ByteArray
}

/** Creates fresh, empty [ScriptHost]s. */
public fun interface ScriptHostFactory {
    public fun create(): ScriptHost
}

/** A failure inside Lua. Whether it is the same on every device decides how the engine treats it. */
public sealed class ScriptException(
    message: String,
) : Exception(message) {
    /** A script error (a bug or a rejected action). Every device sees the same one. */
    public class Error(
        message: String,
    ) : ScriptException(message)

    /** The instruction budget ran out. Every device runs out at the same instruction. */
    public class BudgetExhausted(
        message: String,
    ) : ScriptException(message)

    /**
     * The memory cap was hit. NOT the same on every device (allocation sizes differ between
     * 32- and 64-bit phones), so it must never decide a game outcome: the engine halts instead.
     */
    public class OutOfMemory(
        message: String,
    ) : ScriptException(message)
}
