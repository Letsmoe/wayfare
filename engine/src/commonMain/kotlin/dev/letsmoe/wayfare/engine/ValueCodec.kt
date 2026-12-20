package dev.letsmoe.wayfare.engine

/**
 * Wayfare's canonical binary encoding of a [Value], identical byte for byte to the C encoder in
 * `lua/native/wayfare/wf_codec.c`. State hashes are computed over these bytes, so the format and
 * the key order must never change without a new engine API version.
 *
 * ```
 * 0x00                 nil
 * 0x01 / 0x02          false / true
 * 0x03 + 8 bytes       integer, big-endian two's complement
 * 0x04 + u32 + bytes   string (UTF-8), big-endian length
 * 0x05 + u32 + pairs   table: pair count, then the items as keys 1..n, then the fields sorted by
 *                      the bytes of their key
 * ```
 */
public object ValueCodec {
    private const val TAG_NIL = 0
    private const val TAG_FALSE = 1
    private const val TAG_TRUE = 2
    private const val TAG_INTEGER = 3
    private const val TAG_STRING = 4
    private const val TAG_TABLE = 5
    private const val MAX_DEPTH = 64

    public fun encode(value: Value): ByteArray = Writer().apply { write(value, 0) }.toByteArray()

    /** Decodes bytes produced by [encode] or by the Lua runtime. Throws [IllegalArgumentException] if malformed. */
    public fun decode(bytes: ByteArray): Value {
        val reader = Reader(bytes)
        val value = reader.read(0)
        require(reader.position == bytes.size) { "trailing bytes after the encoded value" }
        return value
    }

    /** Orders strings the way the C encoder does: by their UTF-8 bytes, unsigned. */
    internal fun compareKeys(
        a: ByteArray,
        b: ByteArray,
    ): Int {
        for (i in 0 until minOf(a.size, b.size)) {
            val difference = (a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF)
            if (difference != 0) return difference
        }
        return a.size - b.size
    }

    private class Writer {
        private var buffer = ByteArray(256)
        private var size = 0

        fun write(
            value: Value,
            depth: Int,
        ) {
            require(depth <= MAX_DEPTH) { "value nested deeper than $MAX_DEPTH levels" }
            when (value) {
                Value.Nil -> {
                    byte(TAG_NIL)
                }

                is Value.Bool -> {
                    byte(if (value.value) TAG_TRUE else TAG_FALSE)
                }

                is Value.Integer -> {
                    byte(TAG_INTEGER)
                    long(value.value)
                }

                is Value.Text -> {
                    string(value.value.encodeToByteArray())
                }

                is Value.Table -> {
                    table(value, depth)
                }
            }
        }

        private fun table(
            table: Value.Table,
            depth: Int,
        ) {
            byte(TAG_TABLE)
            int(table.items.size + table.fields.size)
            table.items.forEachIndexed { index, item ->
                byte(TAG_INTEGER)
                long(index + 1L)
                write(item, depth + 1)
            }
            val sortedFields =
                table.fields.entries
                    .map { it.key.encodeToByteArray() to it.value }
                    .sortedWith { a, b -> compareKeys(a.first, b.first) }
            for ((key, item) in sortedFields) {
                string(key)
                write(item, depth + 1)
            }
        }

        private fun string(bytes: ByteArray) {
            byte(TAG_STRING)
            int(bytes.size)
            ensure(bytes.size)
            bytes.copyInto(buffer, size)
            size += bytes.size
        }

        private fun byte(value: Int) {
            ensure(1)
            buffer[size++] = value.toByte()
        }

        private fun int(value: Int) {
            ensure(4)
            for (shift in 24 downTo 0 step 8) buffer[size++] = (value ushr shift).toByte()
        }

        private fun long(value: Long) {
            ensure(8)
            for (shift in 56 downTo 0 step 8) buffer[size++] = (value ushr shift).toByte()
        }

        private fun ensure(extra: Int) {
            if (size + extra > buffer.size) buffer = buffer.copyOf(maxOf(buffer.size * 2, size + extra))
        }

        fun toByteArray(): ByteArray = buffer.copyOf(size)
    }

    private class Reader(
        private val bytes: ByteArray,
    ) {
        var position = 0

        fun read(depth: Int): Value {
            require(depth <= MAX_DEPTH) { "value nested deeper than $MAX_DEPTH levels" }
            return when (val tag = byte()) {
                TAG_NIL -> Value.Nil
                TAG_FALSE -> Value.False
                TAG_TRUE -> Value.True
                TAG_INTEGER -> Value.Integer(long())
                TAG_STRING -> Value.Text(string())
                TAG_TABLE -> table(depth)
                else -> throw IllegalArgumentException("unknown value tag $tag")
            }
        }

        private fun table(depth: Int): Value.Table {
            val count = int()
            val items = ArrayList<Value>()
            val fields = LinkedHashMap<String, Value>()
            repeat(count) {
                when (val keyTag = byte()) {
                    TAG_INTEGER -> {
                        val key = long()
                        require(fields.isEmpty() && key == items.size + 1L) { "table keys out of canonical order" }
                        items += read(depth + 1)
                    }

                    TAG_STRING -> {
                        fields[string()] = read(depth + 1)
                    }

                    else -> {
                        throw IllegalArgumentException("unsupported key tag $keyTag")
                    }
                }
            }
            return Value.Table(items, fields)
        }

        private fun string(): String {
            val length = int()
            require(length >= 0 && position + length <= bytes.size) { "string runs past the end" }
            val text = bytes.decodeToString(position, position + length)
            position += length
            return text
        }

        private fun byte(): Int {
            require(position < bytes.size) { "unexpected end of encoded value" }
            return bytes[position++].toInt() and 0xFF
        }

        private fun int(): Int {
            var value = 0
            repeat(4) { value = (value shl 8) or byte() }
            return value
        }

        private fun long(): Long {
            var value = 0L
            repeat(8) { value = (value shl 8) or byte().toLong() }
            return value
        }
    }
}
