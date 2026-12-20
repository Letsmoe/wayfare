-- The power-ups and curses of Race (page 2 of the sheet). Every team has its own shuffled deck of
-- these; a challenge pays 1 to 5 pulls from it and the team keeps one.
--
-- kind:    "power" helps the team that plays it; "curse" hits another team.
-- target:  "team" the player picks one other team; "others" it hits every other team; "none" it has
--          no target (the effect is on the caster or the board).
-- counter: true when a Curse Reverse may answer it (the 2 minute window); false when it takes
--          effect at once.
-- needs:   what the player fills in when playing it: zone, note (free text), kind (a card),
--          challenge (a board challenge), seconds, replace (up to 3 board challenges).
-- effect:  how the game script applies the card. "honour" cards are shown to the target with their
--          rule text (and a timer where the card has `minutes`); the players keep to them.
-- count:   how many copies a deck holds.

return {
  -- Power-ups
  { id = "unlock_north", kind = "power", target = "none", counter = false, effect = "unlock", count = 2,
    title = "Unlock (north of the river)",
    text = "Unlock the zone you are in without doing a challenge. This version: a zone north of the river." },
  { id = "unlock_south", kind = "power", target = "none", counter = false, effect = "unlock", count = 2,
    title = "Unlock (south of the river)",
    text = "Unlock the zone you are in without doing a challenge. This version: a zone south of the river." },
  { id = "unlock_river", kind = "power", target = "none", counter = false, effect = "unlock", count = 1,
    title = "Unlock (on the river)",
    text = "Unlock the zone you are in without doing a challenge. This version: a zone on the river." },
  { id = "unlock_inland", kind = "power", target = "none", counter = false, effect = "unlock", count = 1,
    title = "Unlock (away from the river)",
    text = "Unlock the zone you are in without doing a challenge. This version: a zone away from the river." },
  { id = "catchup", kind = "power", target = "none", counter = false, effect = "catchup", count = 3,
    title = "Catch-up unlock",
    text = "Unlock the zone you are in, if another team already has it unlocked." },
  { id = "reverse", kind = "power", target = "none", counter = false, effect = "reverse", count = 4,
    title = "Curse Reverse",
    text = "Cancel a curse or steal played on you, or pass it on to another team. Another Curse Reverse can cancel it." },
  { id = "double", kind = "power", target = "none", counter = false, effect = "double", count = 2,
    title = "Double",
    text = "Double the reward of your next completed challenge, if its zone's name ends in a vowel." },
  { id = "reroll", kind = "power", target = "none", counter = false, effect = "reroll", count = 2,
    needs = { "replace" },
    title = "Reroll",
    text = "Swap out up to 3 challenges on the board." },

  -- Curses: movement
  { id = "golden_citycat", kind = "curse", target = "team", counter = false, effect = "honour", count = 2,
    needs = { "note" },
    title = "Golden CityCat",
    text = "Pick a CityCat, ferry, bus or train leaving your stop and stay until it departs. The target team can't board it. Can't be countered." },
  { id = "signal_fault", kind = "curse", target = "team", counter = true, effect = "honour", count = 2,
    needs = { "zone" },
    title = "Signal Fault",
    text = "Pick a zone: the target team can't take a train into or out of it. Not on the finish zone." },
  { id = "bridge_closed", kind = "curse", target = "team", counter = true, effect = "honour", count = 2,
    needs = { "note" }, minutes = 30,
    title = "Bridge Closed",
    text = "Pick a bridge: the target team can't cross it for 30 minutes." },
  { id = "clingy_lover", kind = "curse", target = "team", counter = true, effect = "honour", count = 2,
    needs = { "zone" },
    title = "Clingy Lover",
    text = "Pick a zone: the target team can't leave it while you're in it." },

  -- Curses: cards
  { id = "swooping_magpie", kind = "curse", target = "team", counter = true, effect = "magpie", count = 3,
    title = "Swooping Magpie",
    text = "Steal one random card." },
  { id = "bin_chicken", kind = "curse", target = "team", counter = true, effect = "chicken", count = 2,
    needs = { "kind" },
    title = "Bin Chicken",
    text = "Steal one card of your choice. If the target has none of that kind, you get a random one." },
  { id = "forgetful", kind = "curse", target = "team", counter = true, effect = "forgetful", count = 2,
    title = "Forgetful",
    text = "The target team discards one card at random." },
  { id = "humidity", kind = "curse", target = "team", counter = true, effect = "honour", count = 2,
    needs = { "zone" },
    title = "Humidity",
    text = "Pick a zone: the target team flips a coin for every 20 minutes they spend there, and discards a card on tails (2 cards at most)." },
  { id = "bounty_hunter", kind = "curse", target = "team", counter = true, effect = "bounty", count = 2,
    title = "Bounty Hunter",
    text = "Photograph a player from the target team: take their whole hand and unlock your current zone." },

  -- Curses: challenges
  { id = "magic_mirror", kind = "curse", target = "team", counter = true, effect = "mirror", count = 2,
    title = "Magic Mirror",
    text = "The next zone the target team unlocks is unlocked for you too, and you both get its reward." },
  { id = "hidden_funnel", kind = "curse", target = "team", counter = true, effect = "funnel", count = 2,
    title = "Hidden Funnel",
    text = "The target team's next challenge reward goes to you instead." },
  { id = "apprentice", kind = "curse", target = "team", counter = true, effect = "apprentice", count = 2,
    title = "Apprentice",
    text = "You may redo the target team's next completed challenge, in any zone, at any time." },
  { id = "forbidden_quest", kind = "curse", target = "team", counter = true, effect = "forbid", count = 2,
    needs = { "challenge" },
    title = "Forbidden Quest",
    text = "Pick a challenge on the board: the target team can't attempt it." },
  { id = "divine_quest", kind = "power", target = "none", counter = false, effect = "divine", count = 2,
    title = "Divine Quest",
    text = "Look at the next 3 challenges of the deck and swap one onto the board." },
  { id = "bird_guide", kind = "curse", target = "team", counter = true, effect = "bird", count = 2,
    needs = { "seconds" },
    title = "Bird Guide",
    text = "Film one bird for as long as you can, in one attempt (up to 5 minutes; some of the bird must stay in frame). The target team must film a bird for at least that long before starting their next challenge. They get unlimited attempts." },

  -- Curses: between teams
  { id = "thumb_war", kind = "curse", target = "others", counter = true, effect = "thumb", count = 1,
    title = "Thumb War",
    text = "Played on the other teams. One team's players have a thumb war (on a video call if apart), and the other team must predict the winner first. A wrong guess means another round in 5 minutes, and the two teams may swap roles. Neither team can travel or start a challenge until someone guesses right." },
}
