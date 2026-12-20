-- Bingo across the city.
--
-- All teams share one board of challenges, drawn at random when the game starts. A team that has
-- done a challenge photographs it and submits it as a claim; the other teams accept it (or
-- stay silent until the window closes) or dispute it. The first accepted claim for a square
-- gives that square to the team. Squares are never contested again: once a square has an owner,
-- later claims for it change nothing.
--
-- The first team to own a whole row, column or diagonal wins at once. If the time runs out first,
-- the team with the most squares wins; equal counts mean nobody wins.
--
-- Parameters (all optional):
--   size         5      the board is size x size squares, 3 to 5
--   duration_ms  3 h    how long the game runs
--   pool         { text... }   replaces the built-in challenges; if it has fewer than size * size
--                       different texts, the board is topped up from the built-in ones
--   geo_scale    cos(latitude) * 65536 of the play area (see stdlib/geo)

local claims = require("stdlib/claims")
local ui = require("stdlib/ui")
local CHALLENGES = require("bingo/challenges")

local MINUTE = 60 * 1000

local G = wayfare.game({
  id = "wayfare.bingo",
  name = "Bingo",
  teams = { min = 2, max = 6 },
})

------------------------------------------------------------------------------ helpers

local function param(ctx, name, default)
  local value = ctx.params[name]
  if value == nil then return default end
  return value
end

local function team_name(ctx, team)
  return ctx.teams[team].name
end

-- Cells are stored row by row. "r2c3" is the third cell of the second row.
local function cell_at(game, row, col)
  return game.cells[(row - 1) * game.size + col]
end

local function cell_by_id(game, id)
  local row, col = string.match(type(id) == "string" and id or "", "^r(%d+)c(%d+)$")
  if row == nil then return nil end
  row, col = tonumber(row), tonumber(col)
  if row < 1 or row > game.size or col < 1 or col > game.size then return nil end
  return cell_at(game, row, col)
end

-- Whether this team has a claim for the square that the other teams have not decided yet.
-- Rejected or withdrawn claims are finished, so the team may try again.
local function has_open_claim(game, team, cell_id)
  for _, claim in ipairs(claims.pending(game, "square")) do
    if claim.team == team and claim.data.cell == cell_id then return true end
  end
  return false
end

-- A row, column or diagonal completely owned by this team, as a description, or nil.
local function complete_line(game, team)
  local size = game.size
  local function owns(row, col) return cell_at(game, row, col).owner == team end
  for row = 1, size do
    local all = true
    for col = 1, size do all = all and owns(row, col) end
    if all then return "row " .. row end
  end
  for col = 1, size do
    local all = true
    for row = 1, size do all = all and owns(row, col) end
    if all then return "column " .. col end
  end
  local down, up = true, true
  for i = 1, size do
    down = down and owns(i, i)
    up = up and owns(i, size + 1 - i)
  end
  if down then return "the diagonal from top left" end
  if up then return "the diagonal from top right" end
  return nil
end

-- Squares per team, in lobby order.
local function standings(game, ctx)
  local rows, by_team = {}, {}
  for _, team in ipairs(ctx.team_order) do
    local row = { team = team, squares = 0 }
    rows[#rows + 1] = row
    by_team[team] = row
  end
  for _, cell in ipairs(game.cells) do
    local row = cell.owner and by_team[cell.owner]
    if row then row.squares = row.squares + 1 end
  end
  return rows
end

-- The team with the most squares, or nil when the best two are level.
local function leader(game, ctx)
  local best, tied = nil, false
  for _, row in ipairs(standings(game, ctx)) do
    if best == nil or row.squares > best.squares then
      best, tied = row, false
    elseif row.squares == best.squares then
      tied = true
    end
  end
  if tied or best == nil or best.squares == 0 then return nil end
  return best.team
end

------------------------------------------------------------------------------ setup and the end

-- size * size different texts: the creator's pool first, topped up from the built-in challenges.
local function draw_board_texts(ctx, needed)
  local picked, seen = {}, {}
  local function take(list)
    local fresh = {}
    for _, text in ipairs(list) do
      if type(text) == "string" and not seen[text] then
        seen[text] = true
        fresh[#fresh + 1] = text
      end
    end
    ctx.rng.shuffle(fresh)
    for _, text in ipairs(fresh) do
      if #picked < needed then picked[#picked + 1] = text end
    end
  end
  local custom = param(ctx, "pool", nil)
  if custom then take(custom) end
  take(CHALLENGES)
  return picked
end

function G.setup(game, ctx)
  local size = param(ctx, "size", 5)
  if math.type(size) ~= "integer" or size < 3 or size > 5 then ctx.reject("the board size must be 3, 4 or 5") end
  local duration = param(ctx, "duration_ms", 180 * MINUTE)
  local texts = draw_board_texts(ctx, size * size)
  game.size = size
  game.cells = {}
  for row = 1, size do
    for col = 1, size do
      game.cells[#game.cells + 1] = { id = "r" .. row .. "c" .. col, text = texts[(row - 1) * size + col] }
    end
  end
  game.ends_at = ctx.now + duration
  game.over = false
  ctx.timer.start("time_up", duration)
  ctx.notify({ title = "Bingo", text = "The board is set. Complete squares, photograph them and claim them." })
end

local function finish(game, ctx, winner, why)
  game.over = true
  game.winner = winner
  game.why = why
  local counts = {}
  for _, row in ipairs(standings(game, ctx)) do counts[row.team] = row.squares end
  ctx.finish({ winner = winner, squares = counts, line = why })
end

G.on_timer.time_up = function(game, ctx)
  local winner = leader(game, ctx)
  ctx.notify({
    title = "Time is up",
    text = winner and (team_name(ctx, winner) .. " owns the most squares and wins.") or "Nobody wins: no team is clearly ahead.",
    kind = "success",
  })
  finish(game, ctx, winner, nil)
end

------------------------------------------------------------------------------ claiming squares

local function square_resolved(game, claim, accepted, ctx)
  if not accepted then return end
  local cell = cell_by_id(game, claim.data.cell)
  if cell == nil then return end
  if cell.owner then
    ctx.notify({ text = "Square " .. cell.id .. " already belongs to " .. team_name(ctx, cell.owner) .. "; nothing changes" })
    return
  end
  cell.owner = claim.team
  ctx.notify({
    title = "Square taken",
    text = team_name(ctx, claim.team) .. " took \"" .. cell.text .. "\"",
    kind = "success",
  })
  local line = complete_line(game, claim.team)
  if line then
    ctx.notify({ title = "Bingo!", text = team_name(ctx, claim.team) .. " completed " .. line, kind = "success" })
    finish(game, ctx, claim.team, line)
  end
end

claims.install(G, { resolved = { square = square_resolved } })

G.actions.complete = function(game, ctx)
  if ctx.team == nil then ctx.reject("only players in a team can claim squares") end
  local cell = cell_by_id(game, ctx.args.cell)
  if cell == nil then ctx.reject("there is no such square") end
  if cell.owner then ctx.reject("this square already belongs to " .. team_name(ctx, cell.owner)) end
  if has_open_claim(game, ctx.team, cell.id) then ctx.reject("your team already has a claim open for this square") end
  if ctx.args.photo == nil then ctx.reject("attach a photo as proof") end
  claims.open(game, ctx, {
    kind = "square",
    text = team_name(ctx, ctx.team) .. " completed \"" .. cell.text .. "\"",
    data = { cell = cell.id },
  })
end

------------------------------------------------------------------------------ what players see

function G.share_location(game, ctx)
  return { mode = "always", to = "team" }
end

-- The squares this team could claim now: nobody owns them and the team has no claim open on them.
local function claimable(game, ctx)
  local options = {}
  for _, cell in ipairs(game.cells) do
    if cell.owner == nil and not has_open_claim(game, ctx.team, cell.id) then
      options[#options + 1] = { value = cell.id, label = cell.id .. ": " .. cell.text }
    end
  end
  return options
end

local function scoreboard(game, ctx)
  local rows = {}
  for _, row in ipairs(standings(game, ctx)) do rows[#rows + 1] = row end
  table.sort(rows, function(a, b) return a.squares > b.squares end)
  local out = {}
  for _, row in ipairs(rows) do
    out[#out + 1] = { team = row.team, score = row.squares, detail = row.squares == 1 and "1 square" or (row.squares .. " squares") }
  end
  return ui.scoreboard(out, "points", "Squares")
end

function G.view(game, ctx)
  local widgets = {}
  if game.over then
    local winner = game.winner
    local text = "Nobody wins"
    if winner then text = team_name(ctx, winner) .. " wins" .. (game.why and (" with " .. game.why) or " on squares") end
    widgets[#widgets + 1] = ui.header("Game over", text)
  else
    widgets[#widgets + 1] = ui.header("Bingo", "Own a full row, column or diagonal, or the most squares at the end")
    widgets[#widgets + 1] = ui.timer("Time left", { at = game.ends_at })
  end

  local cells = {}
  for _, cell in ipairs(game.cells) do cells[#cells + 1] = { id = cell.id, text = cell.text, owner = cell.owner } end
  widgets[#widgets + 1] = ui.bingo(game.size, cells)

  if ctx.team and not game.over then
    local options = claimable(game, ctx)
    if #options > 0 then
      widgets[#widgets + 1] = ui.actions({
        { action = "complete", label = "We did a square", style = "primary",
          fields = { ui.field.choice("cell", "Square", options), ui.field.photo("photo", "Photo proof") } },
      })
    end
  end
  widgets[#widgets + 1] = claims.widget(game, ctx, { square = true })
  widgets[#widgets + 1] = scoreboard(game, ctx)
  return widgets
end

return G
