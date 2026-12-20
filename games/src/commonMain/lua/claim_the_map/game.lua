-- Claim the map.
--
-- The play area is split into regions (districts, states or any zones the creator draws). Teams
-- travel between them and claim a region by completing a challenge while standing inside it.
-- A team inside a region draws a challenge from one shared public deck. The card has a value from
-- 1 to 5. The team either completes it, which opens a claim the other teams judge, or vetoes it,
-- which discards the card but keeps the team from drawing for a while.
--
-- An accepted claim gives the team the region with a strength equal to the card's value. A region
-- that already belongs to another team is only taken over by a card of a higher value (a steal).
-- A region claimed in the last minutes of the game is locked: it cannot be stolen any more, so the
-- final minutes are about grabbing land and not about a last-second steal. When time runs out the
-- team with the most regions wins; equal counts are decided by total strength, and if that is
-- equal too nobody wins.
--
-- Parameters (all optional except regions):
--   regions          { { id, name, rings } }   rings: a list of lists of { lat, lon } microdegrees
--   duration_ms      4 h        how long the game runs
--   veto_penalty_ms  10 min     how long a team that vetoes cannot draw
--   lock_ms          15 min     regions claimed this close to the end cannot be stolen
--   geo_scale        cos(latitude) * 65536 of the play area (see stdlib/geo)

local geo = require("stdlib/geo")
local deck = require("stdlib/deck")
local claims = require("stdlib/claims")
local ui = require("stdlib/ui")
local CHALLENGES = require("claim_the_map/challenges")

local MINUTE = 60 * 1000
local MAX_VALUE = 5
local CHALLENGE = deck.index(CHALLENGES)

local G = wayfare.game({
  id = "wayfare.claim-the-map",
  name = "Claim the map",
  teams = { min = 2, max = 6 },
})

------------------------------------------------------------------------------ helpers

local function param(ctx, name, default)
  local value = ctx.params[name]
  if value == nil then return default end
  return value
end

local function region_by_id(ctx, id)
  for _, region in ipairs(param(ctx, "regions", {})) do
    if region.id == id then return region end
  end
  return nil
end

-- The region a position is in. Regions that overlap go to the one listed first.
local function region_at(ctx, point)
  for _, region in ipairs(param(ctx, "regions", {})) do
    if geo.inside(point, region.rings) then return region end
  end
  return nil
end

local function team_name(ctx, team)
  return ctx.teams[team].name
end

local function minutes_ceil(ms)
  return (ms + MINUTE - 1) // MINUTE
end

-- A region held by a team that was claimed too late in the game to be stolen back.
local function is_locked(game, ctx, owned)
  return owned.at >= game.ends_at - param(ctx, "lock_ms", 15 * MINUTE)
end

-- A team's claim is "pending" while the other teams are still judging it. A withdrawn claim
-- (the claims library lets a team withdraw) frees the team to try again with the same card.
local function claim_pending(game, active)
  local claim = active.claim and game.claims and game.claims[active.claim]
  return claim ~= nil and (claim.status == "open" or claim.status == "disputed")
end

-- Per team: how many regions it holds and their combined strength.
local function standings(game, ctx)
  local by_team, list = {}, {}
  for _, team in ipairs(ctx.team_order) do
    local row = { team = team, regions = 0, strength = 0 }
    by_team[team] = row
    list[#list + 1] = row
  end
  for _, owned in pairs(game.owned) do
    local row = by_team[owned.team]
    if row then
      row.regions = row.regions + 1
      row.strength = row.strength + owned.strength
    end
  end
  return list
end

local function better(a, b)
  if a.regions ~= b.regions then return a.regions > b.regions end
  return a.strength > b.strength
end

-- The team in front, or nil when the two best teams are level on regions and strength.
local function leader(game, ctx)
  local best, tied = nil, false
  for _, row in ipairs(standings(game, ctx)) do
    if best == nil or better(row, best) then
      best, tied = row, false
    elseif not better(best, row) then
      tied = true
    end
  end
  if tied then return nil end
  return best and best.team
end

------------------------------------------------------------------------------ setup and the end

function G.setup(game, ctx)
  local regions = param(ctx, "regions", {})
  if #regions == 0 then ctx.reject("this game needs regions to claim") end
  local duration = param(ctx, "duration_ms", 4 * 60 * MINUTE)
  game.ends_at = ctx.now + duration
  game.deck = deck.new(CHALLENGES, ctx.rng)
  game.owned = {}   -- region id -> { team, strength, at }
  game.active = {}  -- team id -> { challenge, region, value, claim }
  game.blocked = {} -- team id -> when it may draw again after a veto
  game.over = false
  ctx.timer.start("time_up", duration)
  ctx.notify({ title = "Claim the map", text = "The map is open. Reach a region, draw a challenge and claim it." })
end

G.on_timer.time_up = function(game, ctx)
  local winner = leader(game, ctx)
  local regions, strength = {}, {}
  for _, row in ipairs(standings(game, ctx)) do
    regions[row.team] = row.regions
    strength[row.team] = row.strength
  end
  game.over = true
  game.winner = winner
  ctx.notify({
    title = "Time is up",
    text = winner and (team_name(ctx, winner) .. " wins the map.") or "Nobody wins: the top teams are exactly level.",
    kind = "success",
  })
  ctx.finish({ winner = winner, regions = regions, strength = strength })
end

------------------------------------------------------------------------------ drawing and vetoing

G.actions.draw = {
  needs_location = true,
  apply = function(game, ctx)
    if ctx.team == nil then ctx.reject("only players in a team can draw") end
    if game.active[ctx.team] then ctx.reject("finish or veto your current challenge first") end
    local blocked_until = game.blocked[ctx.team] or 0
    if ctx.now < blocked_until then
      ctx.reject("you vetoed a challenge; you can draw again in " .. minutes_ceil(blocked_until - ctx.now) .. " min")
    end
    local region = region_at(ctx, ctx.loc)
    if region == nil then ctx.reject("you are not inside any region") end
    local owned = game.owned[region.id]
    if owned and owned.team == ctx.team then ctx.reject("your team already owns " .. region.name) end
    if owned and owned.strength >= MAX_VALUE then ctx.reject(region.name .. " is held at full strength and cannot be stolen") end
    if owned and is_locked(game, ctx, owned) then ctx.reject(region.name .. " is locked and cannot be stolen any more") end

    local drawn = deck.draw(game.deck, ctx.rng, 1)
    local challenge = CHALLENGE[drawn[1] or ""]
    if challenge == nil then ctx.reject("the challenge deck is empty") end
    game.active[ctx.team] = { challenge = challenge.id, region = region.id, value = challenge.value }
    ctx.notify({
      text = team_name(ctx, ctx.team) .. " drew a challenge worth " .. challenge.value .. " in " .. region.name,
    })
  end,
}

G.actions.veto = function(game, ctx)
  local active = ctx.team and game.active[ctx.team]
  if active == nil then ctx.reject("you have no challenge to veto") end
  if claim_pending(game, active) then ctx.reject("your claim is being judged; withdraw it first") end
  local penalty = param(ctx, "veto_penalty_ms", 10 * MINUTE)
  deck.discard(game.deck, { active.challenge })
  game.active[ctx.team] = nil
  game.blocked[ctx.team] = ctx.now + penalty
  ctx.notify({
    text = team_name(ctx, ctx.team) .. " vetoed a challenge and cannot draw for " .. minutes_ceil(penalty) .. " min",
    kind = "warning",
  })
end

------------------------------------------------------------------------------ completing and claiming

-- The claim is resolved by the other teams. Whatever the outcome, the card is spent and the team
-- may draw again; only an accepted claim changes the map.
local function region_resolved(game, claim, accepted, ctx)
  local team = claim.team
  local active = game.active[team]
  if active and active.claim == claim.id then
    deck.discard(game.deck, { active.challenge })
    game.active[team] = nil
  end
  if not accepted then return end

  local region = region_by_id(ctx, claim.data.region)
  local value = claim.data.value
  local who = team_name(ctx, team)
  local owned = game.owned[claim.data.region]
  if region == nil then return end
  if owned == nil then
    game.owned[region.id] = { team = team, strength = value, at = ctx.now }
    ctx.notify({ title = "Region claimed", text = who .. " claimed " .. region.name .. " with strength " .. value, kind = "success" })
  elseif owned.team == team then
    ctx.notify({ text = who .. " already owns " .. region.name .. "; nothing changes" })
  elseif is_locked(game, ctx, owned) then
    ctx.notify({
      text = region.name .. " was claimed too late in the game to be stolen; " .. who .. " gets nothing",
      kind = "warning",
    })
  elseif value > owned.strength then
    local previous = owned.team
    game.owned[region.id] = { team = team, strength = value, at = ctx.now }
    ctx.notify({
      title = "Region stolen",
      text = who .. " took " .. region.name .. " from " .. team_name(ctx, previous) .. " with strength " .. value,
      kind = "success",
    })
  else
    ctx.notify({
      text = who .. "'s challenge (" .. value .. ") does not beat the strength " .. owned.strength .. " of " .. region.name,
      kind = "warning",
    })
  end
end

claims.install(G, { resolved = { region = region_resolved } })

G.actions.complete = {
  needs_location = true,
  apply = function(game, ctx)
    local active = ctx.team and game.active[ctx.team]
    if active == nil then ctx.reject("draw a challenge first") end
    if claim_pending(game, active) then ctx.reject("your claim is already waiting for the other teams") end
    local region = region_by_id(ctx, active.region)
    if region == nil or not geo.inside(ctx.loc, region.rings) then
      ctx.reject("you have to be inside " .. (region and region.name or "the region") .. " to complete this challenge")
    end
    local challenge = CHALLENGE[active.challenge]
    local claim = claims.open(game, ctx, {
      kind = "region",
      text = team_name(ctx, ctx.team) .. " completed \"" .. challenge.title .. "\" in " .. region.name .. " (value " .. active.value .. ")",
      data = { region = region.id, challenge = challenge.id, value = active.value },
    })
    active.claim = claim.id
  end,
}

------------------------------------------------------------------------------ what players see

function G.share_location(game, ctx)
  return { mode = "always", to = "all" }
end

local function zone_for(game, ctx, region)
  local owned = game.owned[region.id]
  local label, tone, owner = region.name .. ": unclaimed", "muted", nil
  if owned then
    owner = owned.team
    label = region.name .. ": " .. team_name(ctx, owned.team) .. ", strength " .. owned.strength
    if is_locked(game, ctx, owned) then label = label .. " (locked)" end
    tone = (owned.team == ctx.team) and "success" or "danger"
  end
  return { id = "region:" .. region.id, kind = "area", rings = region.rings, label = label, tone = tone, owner = owner }
end

local function map_widget(game, ctx)
  local zones = {}
  for _, region in ipairs(param(ctx, "regions", {})) do zones[#zones + 1] = zone_for(game, ctx, region) end
  return ui.map({ zones = zones, players = "all" })
end

local function scoreboard(game, ctx)
  local rows = {}
  for _, row in ipairs(standings(game, ctx)) do rows[#rows + 1] = row end
  table.sort(rows, better)
  local out = {}
  for _, row in ipairs(rows) do
    out[#out + 1] = { team = row.team, score = row.regions, detail = "total strength " .. row.strength }
  end
  return ui.scoreboard(out, "points", "Regions")
end

-- Everything the viewer's team can do right now, and the status text that explains why not.
local function team_widgets(game, ctx)
  local widgets = {}
  local active = game.active[ctx.team]
  local blocked_until = game.blocked[ctx.team] or 0
  local penalty = param(ctx, "veto_penalty_ms", 10 * MINUTE)

  if active then
    local challenge = CHALLENGE[active.challenge]
    local region = region_by_id(ctx, active.region)
    widgets[#widgets + 1] = ui.card({
      title = challenge.title .. (region and (" in " .. region.name) or ""),
      text = challenge.text,
      kind = challenge.kind,
      value = challenge.value,
    })
    if claim_pending(game, active) then
      widgets[#widgets + 1] = ui.text("The other teams are judging your claim.", "muted")
    else
      widgets[#widgets + 1] = ui.actions({
        { action = "complete", label = "We did it", needs_location = true, style = "primary",
          fields = { ui.field.photo("photo", "Photo (optional)") } },
        { action = "veto", label = "Veto this challenge",
          confirm = "Discard this challenge? You cannot draw for " .. minutes_ceil(penalty) .. " minutes." },
      })
    end
  elseif blocked_until > ctx.now then
    widgets[#widgets + 1] = ui.text("You vetoed a challenge. Drawing is blocked for now.", "warning")
    widgets[#widgets + 1] = ui.timer("You can draw again in", { at = blocked_until })
  else
    widgets[#widgets + 1] = ui.actions({
      { action = "draw", label = "Draw a challenge here", needs_location = true, style = "primary" },
    })
  end
  return widgets
end

function G.view(game, ctx)
  local widgets = {}
  if game.over then
    local winner = game.winner
    widgets[#widgets + 1] = ui.header("Time is up", winner and (team_name(ctx, winner) .. " wins the map") or "Nobody wins: it is a tie")
  else
    widgets[#widgets + 1] = ui.header("Claim the map", "Complete a challenge inside a region to claim it")
    widgets[#widgets + 1] = ui.timer("Time left", { at = game.ends_at })
  end
  widgets[#widgets + 1] = map_widget(game, ctx)
  if ctx.team and not game.over then
    for _, widget in ipairs(team_widgets(game, ctx)) do widgets[#widgets + 1] = widget end
  end
  widgets[#widgets + 1] = scoreboard(game, ctx)
  widgets[#widgets + 1] = claims.widget(game, ctx, { region = true })
  return widgets
end

return G
