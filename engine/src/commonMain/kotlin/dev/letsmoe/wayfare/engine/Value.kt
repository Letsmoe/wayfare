package dev.letsmoe.wayfare.engine

/**
 * A value that can live in game state and cross between Kotlin and the Lua rules.
 *
 * The model mirrors what game state may contain, and nothing more: nil, booleans, 64-bit integers,
 * strings and tables. A table is an array part (Lua keys 1..n) plus string-keyed fields. There are
 * deliberately no floats, so every device computes bit-identical state (see ARCHITECTURE.md §2).
 */
public sealed interface Value {
    public data object Nil : Value

    public data class Bool(
        val value: Boolean,
    ) : Value

    public data class Integer(
        val value: Long,
    ) : Value

    public data class Text(
        val value: String,
    ) : Value

    /**
     * A Lua table. [items] are the values at keys 1..n; [fields] are the string-keyed entries.
     * Neither holds [Nil]: an absent key and a nil value are the same thing in Lua.
     */
    public class Table(
        items: List<Value> = emptyList(),
        fields: Map<String, Value> = emptyMap(),
    ) : Value {
        public val items: List<Value> = items.toList()
        public val fields: Map<String, Value> = fields.filterValues { it != Nil }

        init {
            require(Nil !in this.items) { "a table's array part cannot contain nil" }
        }

        public operator fun get(key: String): Value = fields[key] ?: Nil

        public operator fun get(index: Int): Value = items.getOrNull(index - 1) ?: Nil

        override fun equals(other: Any?): Boolean = other is Table && items == other.items && fields == other.fields

        override fun hashCode(): Int = 31 * items.hashCode() + fields.hashCode()

        override fun toString(): String {
            val parts = items.map { it.toString() } + fields.entries.sortedBy { it.key }.map { "${it.key}=${it.value}" }
            return parts.joinToString(prefix = "{", postfix = "}")
        }
    }

    public companion object {
        public val True: Value = Bool(true)
        public val False: Value = Bool(false)
        public val Empty: Table = Table()
    }
}

/** The string, or null if this is not a [Value.Text]. */
public val Value.text: String? get() = (this as? Value.Text)?.value

/** The integer, or null if this is not a [Value.Integer]. */
public val Value.long: Long? get() = (this as? Value.Integer)?.value

/** The boolean, or null if this is not a [Value.Bool]. */
public val Value.bool: Boolean? get() = (this as? Value.Bool)?.value

/** The table, or null if this is not a [Value.Table]. */
public val Value.table: Value.Table? get() = this as? Value.Table

/**
 * Converts plain Kotlin data into a [Value]: null, Boolean, Int, Long, String, List, Map with
 * String keys, and Value itself. Anything else, including floating-point numbers, is refused.
 */
public fun valueOf(data: Any?): Value =
    when (data) {
        null -> {
            Value.Nil
        }

        is Value -> {
            data
        }

        is Boolean -> {
            Value.Bool(data)
        }

        is Int -> {
            Value.Integer(data.toLong())
        }

        is Long -> {
            Value.Integer(data)
        }

        is String -> {
            Value.Text(data)
        }

        is List<*> -> {
            Value.Table(items = data.map(::valueOf))
        }

        is Map<*, *> -> {
            Value.Table(
                fields =
                    data.entries.associate { (key, value) ->
                        require(key is String) { "map keys must be strings, got $key" }
                        key to valueOf(value)
                    },
            )
        }

        else -> {
            throw IllegalArgumentException("cannot convert ${data::class.simpleName} to a game value")
        }
    }

/** Builds a table with string fields: `tableOf("type" to "join", "name" to "Ana")`. */
public fun tableOf(vararg fields: Pair<String, Any?>): Value.Table = valueOf(mapOf(*fields)) as Value.Table
