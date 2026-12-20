-- Station race: the example game from docs/game-authoring.md.
--
-- Teams race to check in at target stations. A check-in counts when the phone is within 150 m of
-- the station. The first team to check in at `goal` stations wins; when the time runs out, the
-- team with the most check-ins wins. Each team also gets a secret "lucky station" worth double.

local geo = require("stdlib/geo")
local ui = require("stdlib/ui")

local G = wayfare.game({ id = "example.station-race", name = "Station race", teams = { min = 2, max = 4 } })

local CHECK_IN_RADIUS = 150

function G.setup(game, ctx)
  game.points = {}
  game.visited = {}
  for _, team in ipairs(ctx.team_order) do
    game.points[team] = 0
    game.visited[team] = {}
  end
  ctx.timer.start("time_up", ctx.params.duration_ms or 2 * 60 * 60 * 1000)
end

local function station(ctx, id)
  for _, candidate in ipairs(ctx.params.stations) do
    if candidate.id == id then return candidate end
  end
  ctx.reject("there is no such station")
end

local function winner(game, ctx)
  local best, best_points = nil, -1
  for _, team in ipairs(ctx.team_order) do
    if game.points[team] > best_points then best, best_points = team, game.points[team] end
  end
  return best
end

G.actions.check_in = {
  needs_location = true,
  apply = function(game, ctx)
    local target = station(ctx, ctx.args.station)
    if game.visited[ctx.team][target.id] then ctx.reject("you already checked in here") end
    if not geo.within(ctx.loc, target, CHECK_IN_RADIUS, geo.scale(ctx.params)) then
      ctx.reject("you are not at " .. target.name)
    end
    game.visited[ctx.team][target.id] = true
    game.points[ctx.team] = game.points[ctx.team] + 1
    ctx.notify({ text = ctx.teams[ctx.team].name .. " checked in at " .. target.name })
    if game.points[ctx.team] >= (ctx.params.goal or 3) then ctx.finish({ winner = ctx.team }) end
  end,
}

G.on_timer.time_up = function(game, ctx)
  ctx.finish({ winner = winner(game, ctx) })
end

-- Private: each team draws a secret lucky station when the game starts.
G.private.setup = function(priv, ctx)
  priv.lucky = ctx.rng.pick(ctx.params.stations).id
end

-- Private handlers react to public actions too. This one runs on every phone of every team after
-- each check-in, and remembers when the team reached its lucky station. It may read the public
-- game (ctx.game) but not change it.
G.private.on.check_in = function(priv, ctx)
  if ctx.game.visited[ctx.team][priv.lucky] then priv.lucky_found = true end
end

function G.view(game, ctx)
  local options = {}
  for _, target in ipairs(ctx.params.stations) do
    if not (ctx.team and game.visited[ctx.team][target.id]) then
      options[#options + 1] = { value = target.id, label = target.name }
    end
  end
  local rows = {}
  for _, team in ipairs(ctx.team_order) do rows[#rows + 1] = { team = team, score = game.points[team] } end
  local widgets = {
    ui.header("Station race", "First to " .. (ctx.params.goal or 3) .. " stations wins"),
    ui.timer("Time left", { at = ctx.timer.at("time_up") }),
    ui.actions({ { action = "check_in", label = "Check in", needs_location = true, style = "primary",
                   fields = { ui.field.choice("station", "Station", options) } } }),
    ui.scoreboard(rows, "points"),
  }
  if ctx.private and ctx.private.lucky then
    widgets[#widgets + 1] = ui.text("Your lucky station: " .. ctx.private.lucky, ctx.private.lucky_found and "success" or "muted")
  end
  return widgets
end

function G.share_location(game, ctx)
  return { mode = "always", to = "team" }
end

return G
