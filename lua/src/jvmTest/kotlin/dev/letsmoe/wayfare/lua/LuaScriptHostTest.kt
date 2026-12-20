package dev.letsmoe.wayfare.lua

import dev.letsmoe.wayfare.engine.ScriptException
import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.ValueCodec
import dev.letsmoe.wayfare.engine.tableOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class LuaScriptHostTest {
    private val budget = 1_000_000L

    private fun hostWith(source: String): LuaScriptHost = LuaScriptHost().also { it.load("=test", source, budget) }

    private fun LuaScriptHost.callValue(
        function: String,
        argument: Value,
    ): Value = ValueCodec.decode(call(function, ValueCodec.encode(argument), budget))

    @Test
    fun `values round-trip through Lua unchanged`() {
        hostWith("__wayfare = { echo = function(v) return v end }").use { host ->
            val value =
                tableOf(
                    "list" to listOf(1, 2, 3),
                    "name" to "Zoë",
                    "nested" to mapOf("flag" to true, "n" to Long.MIN_VALUE),
                )
            assertEquals(value, host.callValue("echo", value))
        }
    }

    @Test
    fun `lua encoding matches the kotlin encoding byte for byte`() {
        hostWith("__wayfare = { echo = function(v) return v end }").use { host ->
            val value = tableOf("b" to 1, "a" to listOf("x", mapOf("z" to false, "aa" to 2)), "é" to "", "B" to 3)
            val encoded = ValueCodec.encode(value)
            assertTrue(encoded.contentEquals(host.call("echo", encoded, budget)))
        }
    }

    @Test
    fun `floats cannot leave lua`() {
        hostWith("__wayfare = { f = function() return { score = 7 / 2 } end }").use { host ->
            val error = assertFailsWith<ScriptException.Error> { host.callValue("f", Value.Nil) }
            assertTrue("floats cannot be stored" in error.message!!, error.message)
            assertTrue("score" in error.message!!, "the message names the field: ${error.message}")
        }
    }

    @Test
    fun `tables with holes cannot leave lua`() {
        hostWith("__wayfare = { f = function() return { [1] = 'a', [3] = 'c' } end }").use { host ->
            assertFailsWith<ScriptException.Error> { host.callValue("f", Value.Nil) }
        }
    }

    @Test
    fun `an endless loop stops at the instruction budget`() {
        hostWith("__wayfare = { spin = function() while true do end end }").use { host ->
            assertFailsWith<ScriptException.BudgetExhausted> { host.callValue("spin", Value.Nil) }
            // The state stays usable afterwards.
            host.load("=again", "__wayfare.ok = function() return 1 end", budget)
            assertEquals(Value.Integer(1), host.callValue("ok", Value.Nil))
        }
    }

    @Test
    fun `pcall cannot swallow the instruction budget`() {
        val source = "__wayfare = { spin = function() for i = 1, 100 do pcall(function() while true do end end) end end }"
        hostWith(source).use { host ->
            assertFailsWith<ScriptException.BudgetExhausted> { host.callValue("spin", Value.Nil) }
        }
    }

    @Test
    fun `running out of memory is reported separately`() {
        LuaScriptHost(memoryLimitBytes = 2L * 1024 * 1024).use { host ->
            host.load("=t", "__wayfare = { grow = function() local t = {} for i = 1, 1e9 do t[i] = {} end end }", budget * 100)
            assertFailsWith<ScriptException.OutOfMemory> { host.call("grow", ValueCodec.encode(Value.Nil), budget * 100) }
        }
    }

    @Test
    fun `string comparison is by bytes regardless of the process locale`() {
        hostWith("__wayfare = { cmp = function() return { 'B' < 'a', 'Z' < 'a', ('é'):upper() } end }").use { host ->
            assertEquals(valueList(true, true, "é"), host.callValue("cmp", Value.Nil))
        }
    }

    private fun valueList(vararg items: Any): Value =
        dev.letsmoe.wayfare.engine
            .valueOf(items.toList())
}
