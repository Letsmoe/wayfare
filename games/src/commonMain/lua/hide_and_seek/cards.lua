-- The hiders' deck. Every time a hiding team answers a question on time it draws from this deck
-- and keeps some of the cards (see questions.lua for how many).
--
-- kind = "time":  worth `minutes` extra on the team's hiding time if still held when found
-- kind = "curse": played on the seekers; `cost` is how many other cards the hiders discard
-- kind = "power": helps the hiders directly
-- `enforced` names effects the app applies itself; all other effects are honour-system, shown
-- to everyone as an active card with its timer.

return {
  { id = "time3", kind = "time", minutes = 3, count = 14, title = "Head start", text = "+3 minutes on your hiding time." },
  { id = "time5", kind = "time", minutes = 5, count = 8, title = "Long way round", text = "+5 minutes on your hiding time." },
  { id = "time8", kind = "time", minutes = 8, count = 4, title = "Lost the trail", text = "+8 minutes on your hiding time." },
  { id = "time12", kind = "time", minutes = 12, count = 2, title = "Vanished", text = "+12 minutes on your hiding time." },

  { id = "red_light", kind = "curse", cost = 1, count = 2, minutes = 5, title = "Red light",
    text = "The seekers stand still for 5 minutes. No walking, no riding." },
  { id = "quiet_hour", kind = "curse", cost = 2, count = 2, minutes = 15, enforced = "silence", title = "Quiet hour",
    text = "The seekers cannot ask questions for 15 minutes." },
  { id = "scenic_route", kind = "curse", cost = 0, count = 2, title = "Scenic route",
    text = "The seekers let the next vehicle they could board leave without them and take the one after." },
  { id = "snack_run", kind = "curse", cost = 0, count = 2, title = "Snack run",
    text = "Before their next question the seekers buy a snack and finish eating it." },
  { id = "fog", kind = "curse", cost = 1, count = 1, minutes = 10, enforced = "fog", title = "Fog",
    text = "The answer to the seekers' next question is held back for 10 minutes." },
  { id = "coin_flip", kind = "curse", cost = 0, count = 2, minutes = 10, enforced = "coin", title = "Coin flip",
    text = "The app flips a coin. Tails: the seekers wait 10 minutes where they are." },
  { id = "detour", kind = "curse", cost = 1, count = 1, title = "Detour",
    text = "The seekers visit a station the hiders choose before asking their next question.",
    fields = { { name = "station", label = "Station", kind = "station" } } },

  { id = "veto", kind = "power", count = 4, enforced = "veto", title = "Veto",
    text = "Refuse to answer the question the seekers are waiting on. You draw nothing for it." },
  { id = "shuffle", kind = "power", count = 3, title = "Shuffle",
    text = "Discard any number of cards from your hand and draw as many new ones." },
  { id = "copy", kind = "power", count = 2, title = "Copy",
    text = "Becomes a copy of another card in your hand." },
  { id = "pockets", kind = "power", count = 2, title = "Bigger pockets",
    text = "You may hold one more card for the rest of this hiding round." },
  { id = "relocate", kind = "power", count = 1, minutes = 15, enforced = "relocate", title = "Relocate",
    text = "Pick a new hiding zone. The seekers cannot ask questions for 15 minutes while you move." },
}
