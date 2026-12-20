package dev.letsmoe.wayfare.engine

/**
 * Everything that fixes a game's rules, carried by its genesis event so every device runs exactly
 * the rules the game was created with, even after app updates.
 *
 * @property modules Lua sources by module name: the game script and the standard library.
 * @property main The module that returns the game.
 * @property params The parameters chosen at creation (durations, play area, ...).
 */
public data class GameDefinition(
    val apiVersion: Long,
    val modules: Map<String, String>,
    val main: String,
    val params: Value.Table,
) {
    public fun toValue(): Value.Table =
        tableOf(
            "api" to apiVersion,
            "modules" to modules,
            "main" to main,
            "params" to params,
        )

    public companion object {
        /** The engine API this build implements. Games created for another version will not load. */
        public const val API_VERSION: Long = 1

        /** The genesis event's type. */
        public const val GENESIS_TYPE: String = "create"

        /** Reads the definition from a genesis event's body. */
        public fun fromValue(body: Value): GameDefinition {
            val table = requireNotNull(body.table) { "genesis body must be a table" }
            val modules =
                requireNotNull(table["modules"].table) { "genesis has no modules" }
                    .fields
                    .mapValues { (name, source) -> requireNotNull(source.text) { "module $name is not text" } }
            return GameDefinition(
                apiVersion = requireNotNull(table["api"].long) { "genesis has no api version" },
                modules = modules,
                main = requireNotNull(table["main"].text) { "genesis has no main module" },
                params = table["params"].table ?: Value.Empty,
            )
        }
    }
}
