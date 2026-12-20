-- Widget constructors. Games never draw: a view returns a list of these tables and the app renders
-- each type with a standard component. The types and fields here are the contract with the app
-- (see docs/game-authoring.md); unknown types are ignored by the app.

local ui = {}

-- A headline for the current phase: ui.header("Hiding", "Seekers wait at the start").
function ui.header(title, subtitle)
  return { type = "header", title = title, subtitle = subtitle }
end

-- A paragraph; tone is nil, "muted", "success", "warning" or "danger".
function ui.text(text, tone)
  return { type = "text", text = text, tone = tone }
end

-- A countdown to `at` (ms since epoch), or a count-up from `since`.
function ui.timer(label, spec)
  return { type = "timer", label = label, at = spec.at, since = spec.since }
end

-- A map. zones: { id, kind = "circle", center = {lat, lon}, radius_m, label, tone }
--                or { id, kind = "area", rings = { {points...} }, label, tone, owner };
-- markers: { lat, lon, label, tone }; players: "none" | "team" | "all" (live positions shown).
function ui.map(spec)
  return {
    type = "map",
    zones = spec.zones or {},
    markers = spec.markers or {},
    players = spec.players or "team",
    focus = spec.focus,
  }
end

-- Buttons for actions. Each: { action = name, label, fields = { field... }, needs_location,
-- confirm = "question to confirm", team = true for team-private actions, style = "primary" }.
function ui.actions(list)
  return { type = "actions", actions = list }
end

-- Form fields for an action's arguments.
ui.field = {}
function ui.field.choice(name, label, options)
  return { name = name, label = label, kind = "choice", options = options }
end
function ui.field.text(name, label)
  return { name = name, label = label, kind = "text" }
end
function ui.field.number(name, label, min, max)
  return { name = name, label = label, kind = "number", min = min, max = max }
end
function ui.field.photo(name, label)
  return { name = name, label = label, kind = "photo" }
end
function ui.field.point(name, label)
  return { name = name, label = label, kind = "point" }
end
function ui.field.cards(name, label, count)
  return { name = name, label = label, kind = "cards", count = count }
end

-- A hand of cards: { uid, title, text, kind, playable }.
function ui.hand(cards, limit, title)
  return { type = "hand", cards = cards, limit = limit, title = title }
end

-- One card shown large, like the current challenge.
function ui.card(card)
  return { type = "card", title = card.title, text = card.text, kind = card.kind, value = card.value }
end

-- Questions between teams: { id, category, text, asked_by, deadline, answer, answerable, fields }.
function ui.questions(items, title)
  return { type = "questions", items = items, title = title }
end

-- Pending claims; see claims.widget.
function ui.claims(items)
  return { type = "claims", items = items }
end

-- Rows of { team, score, detail }; unit = "ms" (times) or "points".
function ui.scoreboard(rows, unit, title)
  return { type = "scoreboard", rows = rows, unit = unit or "points", title = title }
end

-- A bingo board: size x size cells of { id, text, owner }.
function ui.bingo(size, cells)
  return { type = "bingo", size = size, cells = cells }
end

return ui
