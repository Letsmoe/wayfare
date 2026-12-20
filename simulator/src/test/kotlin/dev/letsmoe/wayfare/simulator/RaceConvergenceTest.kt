package dev.letsmoe.wayfare.simulator

import dev.letsmoe.wayfare.games.BuiltInGames

/**
 * Random bots playing Race over a faulty network. Every team starts with a hand of curses and
 * power-ups, so the bots play, answer, steal and discard cards as well as attempting challenges.
 */
class RaceConvergenceTest :
    GameConvergenceSuite(
        definition =
            BuiltInGames.definition(
                BuiltInGames.race,
                RaceParams.of(
                    mapOf(
                        "duration_ms" to 90 * RaceParams.MINUTE,
                        "fail_wait_ms" to 2 * RaceParams.MINUTE,
                        "hand_limit" to 6,
                        "start_cards" to
                            listOf(
                                "unlock_north",
                                "swooping_magpie",
                                "reverse",
                                "reverse",
                                "forgetful",
                                "bin_chicken",
                                "bird_guide",
                                "magic_mirror",
                                "hidden_funnel",
                                "apprentice",
                                "reroll",
                                "divine_quest",
                                "forbidden_quest",
                                "thumb_war",
                                "bounty_hunter",
                                "double",
                            ),
                    ),
                ),
            ),
        keyAction = "attempt",
        // A claim exists once a team has attempted and completed a challenge.
        progressed = { view -> view.widgetItems("claims").isNotEmpty() },
    )
