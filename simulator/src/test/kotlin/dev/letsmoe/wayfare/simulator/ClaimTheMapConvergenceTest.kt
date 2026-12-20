package dev.letsmoe.wayfare.simulator

import dev.letsmoe.wayfare.engine.Value
import dev.letsmoe.wayfare.engine.valueOf
import dev.letsmoe.wayfare.games.BuiltInGames

/** Random bots playing Claim the map over a faulty network. */
class ClaimTheMapConvergenceTest :
    GameConvergenceSuite(
        definition =
            BuiltInGames.definition(
                BuiltInGames.claimTheMap,
                valueOf(
                    mapOf(
                        "regions" to Berlin.districts,
                        "geo_scale" to Berlin.GEO_SCALE,
                        "duration_ms" to 90 * 60_000L,
                        "veto_penalty_ms" to 2 * 60_000L,
                    ),
                ) as Value.Table,
            ),
        keyAction = "draw",
        // A claim exists once a team has drawn and completed a challenge.
        progressed = { view -> view.widgetItems("claims").isNotEmpty() },
    )
