package dev.letsmoe.wayfare.games

import dev.letsmoe.wayfare.engine.GameDefinition
import dev.letsmoe.wayfare.engine.Value

/** A game that ships with the app. */
public data class BuiltInGame(
    val id: String,
    val name: String,
    val tagline: String,
    /** Folder of its Lua modules under `games/src/commonMain/lua/`. */
    val folder: String,
)

/** The games that ship with the app, and how to turn one into a [GameDefinition]. */
public object BuiltInGames {
    public val hideAndSeek: BuiltInGame =
        BuiltInGame(
            id = "wayfare.hide-and-seek",
            name = "Hide and seek",
            tagline = "One team hides in the city, the others ask questions to find them.",
            folder = "hide_and_seek",
        )

    public val claimTheMap: BuiltInGame =
        BuiltInGame(
            id = "wayfare.claim-the-map",
            name = "Claim the map",
            tagline = "Complete challenges to claim regions. Most regions at the end wins.",
            folder = "claim_the_map",
        )

    public val bingo: BuiltInGame =
        BuiltInGame(
            id = "wayfare.bingo",
            name = "Bingo",
            tagline = "Race to complete a row of challenges on a shared board.",
            folder = "bingo",
        )

    public val race: BuiltInGame =
        BuiltInGame(
            id = "wayfare.race",
            name = "Race",
            tagline = "Unlock zones with challenges and cards, then race to the finish.",
            folder = "race",
        )

    public val all: List<BuiltInGame> = listOf(hideAndSeek, claimTheMap, bingo, race)

    /**
     * The definition a new game of [game] carries in its genesis event: the game's modules and the
     * standard library, so the game keeps its rules even if a later app version changes them.
     */
    public fun definition(
        game: BuiltInGame,
        params: Value.Table,
    ): GameDefinition = definition(game.folder, params)

    /** Like [definition], for a folder of modules; used by tests and custom games. */
    public fun definition(
        folder: String,
        params: Value.Table,
        extraModules: Map<String, String> = emptyMap(),
    ): GameDefinition {
        val modules =
            GamesLua.sources.filterKeys { it.startsWith("stdlib/") || it.startsWith("$folder/") } + extraModules
        require("$folder/game" in modules) { "no module $folder/game" }
        return GameDefinition(
            apiVersion = GameDefinition.API_VERSION,
            modules = modules,
            main = "$folder/game",
            params = params,
        )
    }
}
