package dev.letsmoe.wayfare.engine

import io.kotest.property.Arb
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.long
import io.kotest.property.arbitrary.map
import io.kotest.property.arbitrary.string
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ValueCodecTest {
    @Test
    fun `every value survives an encode and decode round trip`() =
        runTest {
            checkAll(arbitraryValue(depth = 3)) { value ->
                assertEquals(value, ValueCodec.decode(ValueCodec.encode(value)))
            }
        }

    @Test
    fun `the encoding does not depend on the order fields were added`() {
        val a = Value.Table(fields = linkedMapOf("b" to Value.Integer(1), "a" to Value.Integer(2)))
        val b = Value.Table(fields = linkedMapOf("a" to Value.Integer(2), "b" to Value.Integer(1)))
        assertContentEquals(ValueCodec.encode(a), ValueCodec.encode(b))
    }

    @Test
    fun `fields are ordered by their utf-8 bytes, not by utf-16 code units`() {
        // In UTF-16, U+1F600 starts with a surrogate (0xD83D) that sorts before U+FF5E; in UTF-8 it sorts after.
        val keys = listOf("～", "😀", "Z", "a")
        val encoded = ValueCodec.encode(Value.Table(fields = keys.associateWith { Value.True }))
        val decoded = ValueCodec.decode(encoded) as Value.Table
        val expected = keys.sortedWith { x, y -> ValueCodec.compareKeys(x.encodeToByteArray(), y.encodeToByteArray()) }
        assertEquals(expected, decoded.fields.keys.toList())
        assertEquals(listOf("Z", "a", "～", "😀"), expected)
    }

    @Test
    fun `a known value has a fixed encoding`() {
        val value = tableOf("n" to 1, "list" to listOf(true))
        val hex = ValueCodec.encode(value).toHex()
        assertEquals(
            "05" + "00000002" +
                "04" + "00000004" + "6c697374" + "05" + "00000001" + "03" + "0000000000000001" + "02" +
                "04" + "00000001" + "6e" + "03" + "0000000000000001",
            hex,
        )
    }

    @Test
    fun `truncated or trailing bytes are refused`() {
        val bytes = ValueCodec.encode(tableOf("a" to "b"))
        assertFailsWith<IllegalArgumentException> { ValueCodec.decode(bytes.copyOf(bytes.size - 1)) }
        assertFailsWith<IllegalArgumentException> { ValueCodec.decode(bytes + byteArrayOf(0)) }
    }

    @Test
    fun `floating-point numbers cannot become values`() {
        assertFailsWith<IllegalArgumentException> { valueOf(1.5) }
    }

    private fun arbitraryValue(depth: Int): Arb<Value> =
        arbitrary { rs ->
            val leaf: Value =
                when (Arb.int(0, 3).bind()) {
                    0 -> Value.Bool(Arb.boolean().bind())
                    1 -> Value.Integer(Arb.long().bind())
                    2 -> Value.Text(Arb.string(0, 8).bind())
                    else -> Value.Nil
                }
            if (depth == 0 || Arb.int(0, 2).bind() == 0) {
                if (leaf == Value.Nil) Value.Empty else leaf
            } else {
                val items = Arb.list(arbitraryValue(depth - 1), 0..3).bind().filter { it != Value.Nil }
                val fields = Arb.map(Arb.string(0, 5), arbitraryValue(depth - 1), 0, 3).bind()
                Value.Table(items, fields)
            }
        }
}
