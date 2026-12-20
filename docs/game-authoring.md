# Writing a game for Wayfare

A Wayfare game is a Lua 5.5 script. The app handles everything mechanical around it: the lobby,
syncing every phone, timers, maps, notifications, photos and the claim flow. Your script only
says what the rules are and what each player should see.

The built-in games use exactly what this guide describes; there is nothing they can do that your
game cannot. Read `games/src/commonMain/lua/example_race/game.lua` alongside this guide. It is
complete, short, and covered by tests (`simulator/src/test/.../ExampleRaceTest.kt`).

## How a game runs

Every phone keeps the game's log: an ordered list of everything any player did. Each phone runs
your script over that log, so every phone computes the same game. There is no host phone. If a
phone was offline and its events arrive late, they are slotted into the log where they belong,
and the game is recomputed from there.

This has one big consequence. **Your script must give the same result on every phone, every time
it runs.** The engine enforces most of this for you (see [Determinism](#determinism)). The rules to
remember:

- Keep all changing data in the tables your handlers receive (`game`, `priv`). Module-level
  variables must be constants; the engine blocks new globals once the game has loaded.
- Store only integers, strings, booleans and tables. Floats are refused: use whole milliseconds,
  whole meters and microdegrees, and `//` for division.
- Tables in state either hold a list (keys 1..n, no holes) or use string keys. If you need a map
  keyed by number, use `tostring(id)` as the key.
- Never use `math.random`, `os.time` or similar. Use `ctx.rng` and `ctx.now`.

## A minimal game

```lua
local ui = require("stdlib/ui")

local G = wayfare.game({ id = "me.tap-race", name = "Tap race", teams = { min = 2, max = 4 } })

function G.setup(game, ctx)          -- the lobby's "start" button was pressed
  game.taps = {}
  for _, team in ipairs(ctx.team_order) do game.taps[team] = 0 end
end

G.actions.tap = function(game, ctx)  -- a player pressed "Tap"
  game.taps[ctx.team] = game.taps[ctx.team] + 1
  if game.taps[ctx.team] == 10 then ctx.finish({ winner = ctx.team }) end
end

function G.view(game, ctx)           -- what one player sees
  return { ui.actions({ { action = "tap", label = "Tap", style = "primary" } }) }
end

return G
```

The main module returns the table from `wayfare.game{...}`:

| Field | Meaning |
|---|---|
| `id` | Unique id, reverse-domain style. |
| `name` | Shown in the app. |
| `teams = { min, max }` | How many teams with players may start the game. |

## Handlers

| Handler | Runs when | Receives |
|---|---|---|
| `G.setup(game, ctx)` | the game starts | public state, context |
| `G.actions.<name>` | a player performs action `<name>` | `(game, ctx)` |
| `G.on_timer.<name>` | a timer started with `ctx.timer.start(name, ...)` fires | `(game, ctx)`; `ctx.timer_data` |
| `G.view(game, ctx)` | the app draws a player's screen | read-only state; returns widgets |
| `G.share_location(game, ctx)` | the app decides whom to send this player's position to | read-only state; returns a policy |
| `G.private.*` | see [Team secrets](#team-secrets) | |

An action can be a function, or a table when it needs options:

```lua
G.actions.check_in = {
  needs_location = true,   -- the app attaches the player's position; refused without one
  apply = function(game, ctx) ... end,
}
```

### Refusing an action

Call `ctx.reject("reason")`. Everything the handler changed so far is undone, and the player
sees the reason. A script error behaves the same way, so a bug in one action cannot corrupt the
game; it only refuses that action.

Actions can be refused *after* they were shown as done. If a late event from an offline phone
lands earlier in the log, your rules run again in the corrected order. The app tells players when
this changes something they saw.

## The context `ctx`

Every public handler receives `ctx`:

| Field | Meaning |
|---|---|
| `ctx.now` | Time of the event or timer, in ms since the epoch. The same on every phone. |
| `ctx.author`, `ctx.team` | Who acted, and their team id. |
| `ctx.args` | The action's arguments, from the form the player filled in. |
| `ctx.loc` | `{ lat, lon, acc }` in microdegrees and meters, if the action carried a location. |
| `ctx.event` | The whole event (`id`, `time`, `author`, `body`...), read-only. |
| `ctx.params` | The parameters chosen when the game was created, read-only. |
| `ctx.players` | `players[id] = { name, team }`, read-only. |
| `ctx.teams`, `ctx.team_order` | `teams[id] = { id, name }`, and team ids in lobby order. |
| `ctx.started_at` | When the game started. |
| `ctx.rng` | Seeded randomness: `int(low, high)`, `chance(n, d)`, `pick(list)`, `shuffle(list)`. |
| `ctx.timer` | `start(name, delay_ms, data)`, `cancel(name)`, `at(name)` (when it fires, or nil). |
| `ctx.notify{ text, title, to, kind }` | Adds to the game feed and notifies players. `to` is `"all"` (default), `"team:<id>"` or `"player:<id>"`. |
| `ctx.finish(result)` | Ends the game. Put `winner = <team id>` in the result for the app to celebrate. |
| `ctx.reject(reason)` | Refuses the action. |
| `ctx.log(...)` | Debug output. |

Randomness is seeded per event, so the same event always draws the same numbers on every phone.

### Timers

`ctx.timer.start("hiding_over", 30 * 60 * 1000)` fires `G.on_timer.hiding_over` 30 minutes after
the event that started it. No phone has to announce it, and no phone has to be online for it.
Every phone agrees that it fired before any action stamped at or after that moment. Pass `data`
to tell several timers of the same name apart; the handler reads it as `ctx.timer_data`.

## Team secrets

Some state belongs to one team: where the hiders are, which cards they hold. That state is kept
only on that team's phones, encrypted on the relays, and computed by private handlers:

| Handler | Runs on the team's phones when | Receives |
|---|---|---|
| `G.private.setup(priv, ctx)` | the game starts | private state, context |
| `G.private.on.<action>` | the public action `<action>` was accepted | `(priv, ctx)` |
| `G.private.on_timer.<name>` | timer `<name>` fired | `(priv, ctx)` |
| `G.private.actions.<name>` | a team member performs a team action | `(priv, ctx)` |
| `G.private.automate(priv, ctx)` | the app checks what to do on its own | read-only; returns actions |

`priv` starts as an empty table per team. In private handlers:

- `ctx.team` is the team whose secrets these are.
- `ctx.game` is the public state, read-only.
- `ctx.rng` is seeded with the team's secret key, so a card draw is the same on every
  teammate's phone and unpredictable to everyone else.

Private handlers can never change public state. To make something public, such as playing a card
or answering a question, the team's phone publishes a public action. Private handlers are not
allowed to fail the public step: if one errors, only its own changes are undone.

### Automatic actions

`G.private.automate(priv, ctx)` runs on the team's phones every few seconds. It receives the
device's facts in `ctx.device` (for now `ctx.device.location = { lat, lon }`). It returns a list
of public actions to publish:

```lua
function G.private.automate(priv, ctx)
  local q = ctx.game.pending_question
  if q and ctx.device.location then
    local inside = geo.within(ctx.device.location, q.at, q.meters, geo.scale(ctx.params))
    return { { action = "answer", args = { question = q.id, answer = inside and "yes" or "no" } } }
  end
  return {}
end
```

This is how hide and seek answers distance questions without the hiders touching their phones.
Several teammates' phones may publish the same action. Make the action refuse duplicates
("already answered") and only the first in the log counts.

## Views

A view is a list of widgets, built with `stdlib/ui`. The app renders each with a standard
component, so games look consistent and need no drawing code.

| Widget | Use |
|---|---|
| `ui.header(title, subtitle)` | The phase headline. |
| `ui.text(text, tone)` | A paragraph. `tone`: `muted`, `success`, `warning`, `danger`. |
| `ui.timer(label, { at = ms })` or `{ since = ms }` | A countdown or a count-up. |
| `ui.map{ zones, markers, players }` | See below. |
| `ui.actions{ { action, label, fields, needs_location, team, confirm, style, args } }` | Buttons; with `fields` a button opens a form. `team = true` sends a team action. `args` are preset arguments. |
| `ui.hand(cards, limit, title)` | Cards: `{ uid, title, text, kind, actions = { action specs } }`. |
| `ui.card{ title, text, kind, value }` | One large card, such as the current challenge. |
| `ui.questions(items, title)` | Questions between teams. |
| `claims.widget(game, ctx, kinds)` | Open claims with accept, dispute and vote buttons. |
| `ui.scoreboard(rows, unit, title)` | Rows of `{ team, score, detail }`. `unit` is `"points"` or `"ms"`. |
| `ui.bingo(size, cells)` | A board of `{ id, text, owner }`. |

Form fields come from `ui.field`:

- `choice(name, label, options)` with options `{ value, label }`
- `text`, `number(name, label, min, max)`
- `photo` (the app takes the picture and attaches it)
- `point` (the player taps the map)
- `cards(name, label, count)` (pick cards from the player's hand)

Map zones are:

- `{ kind = "circle", center = { lat, lon }, radius_m, label, tone }`
- `{ kind = "area", rings = { { {lat, lon}, ... } }, label, tone, owner }`

`players` is `"none"`, `"team"` or `"all"`: whose live positions to show. In views,
`ctx.private` is the viewer's team's private state, if any. `ctx.me` and `ctx.team` are the
viewer and their team.

### Location sharing

`G.share_location(game, ctx)` returns `{ mode = "always" | "interval" | "hidden", every = ms,
to = "team" | "all" }`. Positions shared this way are live and never part of the log. When the
rules need a position, the action carries it (`needs_location`).

## The standard library

| Module | Provides |
|---|---|
| `stdlib/geo` | `distance`, `within`, `inside` (point in area), `nearest`, `format_distance`. Integer-only geometry on microdegrees. Pass `geo.scale(ctx.params)`. |
| `stdlib/deck` | `new(definitions, rng)`, `draw(pile, rng, n)`, `discard(pile, ids)`, `index(definitions)`. Shuffled decks as plain data. |
| `stdlib/claims` | `install(G, { resolved = { kind = fn } })`, `open(game, ctx, { kind, text, data })`, `pending`, `widget`. The human-judgment flow: accept, dispute, vote. |
| `stdlib/ui` | Widget constructors (above). |

Use them with `require("stdlib/geo")`. Your own modules work the same way:
`require("my_game/cards")`.

## Determinism

The engine does this for you:

| Risk | What the engine does |
|---|---|
| Table iteration order | `pairs` visits keys sorted: integers first, then strings by bytes. `next` is not available. |
| Randomness | `math.random` is gone. Use `ctx.rng`, seeded per event. |
| Time | `os` is gone. `ctx.now` is the event's time. |
| Floats | Floats cannot be stored. `math.sin` and friends are gone. Geometry is in `stdlib/geo`. |
| String formatting | `string.format` accepts integer and string conversions only. |
| Runaway loops | Each handler has an instruction budget. A handler that exceeds it is refused, at the same point on every phone. |
| Locale | String comparison and `string.upper` behave the same on every phone. |

What you must do yourself: keep changing data out of module-level variables.

## Testing a game

The simulator runs real phones against an unreliable relay. Copy `ExampleRaceTest` for scenario
tests with a `Table` (every phone online). Add your game to `ConvergenceTest` to let random
players hammer it under network faults; every phone must end with the same state. Most
determinism mistakes show up there within seconds.

```
./gradlew :simulator:test
```

## Parameters and loading

A game's parameters (`ctx.params`) are chosen when it is created and never change. Coordinates
are microdegrees. The app adds `geo_scale` for the play area automatically. During development
you can load a script from a file in the app's debug menu. Its modules and the standard library
are embedded in the game, so everyone plays by the same rules even if their app is older or
newer.
