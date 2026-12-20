package dev.letsmoe.wayfare.lua

import dev.letsmoe.wayfare.engine.ScriptException
import dev.letsmoe.wayfare.engine.ScriptHost

/** A [ScriptHost] backed by the native Lua runtime through JNI. */
public class LuaScriptHost(
    memoryLimitBytes: Long = DEFAULT_MEMORY_LIMIT,
) : ScriptHost {
    private var handle: Long = LuaNative.create(memoryLimitBytes)

    init {
        check(handle != 0L) { "could not create a Lua state" }
    }

    override fun load(
        chunkName: String,
        source: String,
        instructionBudget: Long,
    ) {
        unwrap(LuaNative.load(liveHandle(), chunkName, source.encodeToByteArray(), instructionBudget))
    }

    override fun call(
        function: String,
        argument: ByteArray,
        instructionBudget: Long,
    ): ByteArray = unwrap(LuaNative.call(liveHandle(), function, argument, instructionBudget))

    override fun close() {
        if (handle != 0L) {
            LuaNative.destroy(handle)
            handle = 0L
        }
    }

    private fun liveHandle(): Long {
        check(handle != 0L) { "this Lua state is closed" }
        return handle
    }

    private fun unwrap(result: ByteArray): ByteArray {
        val payload = result.copyOfRange(1, result.size)
        return when (result[0].toInt()) {
            STATUS_OK -> payload
            STATUS_ERROR -> throw ScriptException.Error(payload.decodeToString())
            STATUS_BUDGET -> throw ScriptException.BudgetExhausted(payload.decodeToString())
            else -> throw ScriptException.OutOfMemory(payload.decodeToString())
        }
    }

    private companion object {
        const val DEFAULT_MEMORY_LIMIT = 64L * 1024 * 1024
        const val STATUS_OK = 0
        const val STATUS_ERROR = 1
        const val STATUS_BUDGET = 2
    }
}
