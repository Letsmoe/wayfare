package dev.letsmoe.wayfare.simulator

import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.valueOf
import dev.letsmoe.wayfare.games.BuiltInGames

/** Random bots playing Bingo over a faulty network. A small board makes lines, and so endings, likely. */
class BingoConvergenceTest :
    GameConvergenceSuite(
        definition =
            BuiltInGames.definition(
                BuiltInGames.bingo,
                valueOf(
                    mapOf("size" to 3, "geo_scale" to Berlin.GEO_SCALE, "duration_ms" to 90 * 60_000L),
                ) as Value.Table,
            ),
        keyAction = "complete",
        progressed = { view -> view.widgetItems("claims").isNotEmpty() },
    )
