-- Race: unlock zones, then reach the finish.
--
-- The play area is split into zones. Every team starts in the zone of the start point and has to
-- unlock zones to leave them: by completing a challenge from the board while standing in the zone,
-- by recycling cards, or with an Unlock card. Challenges pay card pulls (power-ups and curses);
-- the team keeps one. The first team to complete a challenge in the finish zone and then arrive at
-- the finish wins. If time runs out first, the team with the most unlocked zones wins; equal
-- counts leave nobody the winner.
--
-- Parameters (all optional except zones, finish_zone and finish):
--   zones          { { id, name, rings } }   rings: lists of { lat, lon } microdegrees, even-odd;
--                                            a position in no zone is grey and free to cross
--   finish_zone    zone id                   a challenge here is needed before the finish counts
--   finish         { lat, lon, radius_m = 300, name }
--   start          { lat, lon, name }        teams start in the zone containing it
--   duration_ms    7 h        deck  "general" ("general" or "brisbane"; see challenges.lua)
--   challenges     { { id, title, text, cards } }   replaces the deck
--   board_size     6          hand_limit  4        fail_wait_ms  10 min      recycle_cost  2
--   start_cards    { card id }   cards every team starts with (a handicap, and handy in tests)
--   geo_scale      cos(latitude) * 65536 of the play area (see stdlib/geo)
--
-- How it maps onto the app:
--   * The sheet's "post in the Discord when you enter a zone" is the action `enter`. A team's phones
--     publish it themselves (G.private.automate) when their position is in another zone than the
--     public record says. Positions are never shared live with other teams.
--   * Cards live in each team's private state. Playing one is a private action (`use`) that holds
--     the card and queues a public `play`, which the team's phones publish; the card leaves the
--     hand once the public log has it. Steals work the same way in reverse: the victim's phones
--     pick the card with their private randomness and publish the hand-over (`settle_take`).
--
-- Simplifications of the sheet:
--   * Nothing stops a team from walking out of a locked zone. Entering a new zone while the
--     previous one is still locked puts a warning in everybody's feed.
--   * Protection: any team may protect one board challenge at any time (it can pick another to
--     move it). A challenge a team protects cannot be cleared by the others. Reroll ignores it.
--   * Playing a card is not checked against the player's hand in the public log (the card was
--     checked on the player's own phone), and a stolen card is named in the public hand-over.
--   * Curses and steals wait 2 minutes before they take effect; the target may answer with Curse
--     Reverse (cancel it, or pass it on to another team, which then gets its own 2 minutes). The
--     caster may answer a reverse with a Curse Reverse of their own: the curse goes through at
--     once. The chain stops there. Golden CityCat cannot be answered. A Thumb War can only be
--     cancelled by one of the teams it was played on, never passed on.
--   * Divine Quest and the other "play when a new challenge appears" cards can be played any time.
--   * Double only counts when the zone of the next accepted challenge ends in a vowel; the card is
--     spent either way. Apprentice gives the caster a one-off redo of the challenge for its card
--     pulls only: the zone it was done in is not unlocked for the caster.
--   * Unlock versions (north or south of the river, on the river, away from it) are rules text the
--     players keep to. Golden CityCat, Signal Fault, Bridge Closed, Clingy Lover and Humidity are
--     shown to the target as active effects (with a timer for Bridge Closed) and honoured.
--   * A team that goes over the hand limit by keeping a card must name cards to discard in the same
--     step. Cards that arrive from a steal can still push a hand over the limit; until it is
--     discarded down, the team cannot play or recycle cards.
--   * When two teams attempt the same challenge and one is accepted first, the other team's accepted
--     claim still unlocks its zone and pays its pulls; there is just nothing left to take off the
--     board.

local geo = require("stdlib/geo")
local deck = require("stdlib/deck")
local claims = require("stdlib/claims")
local common = require("race/common")
local view = require("race/view")

local param, team_name, zone_name = common.param, common.team_name, common.zone_name
local MINUTE = common.MINUTE
local CARD = common.CARD

local G = wayfare.game({
  id = "wayfare.race",
  name = "Race",
  teams = { min = 2, max = 6 },
})

------------------------------------------------------------------------------ helpers

local function require_team(game, ctx)
  if ctx.team == nil or game.teams[ctx.team] == nil then ctx.reject("only players in a team can do this") end
  return game.teams[ctx.team]
end

local function say(ctx, text, kind, title)
  ctx.notify({ text = text, kind = kind, title = title })
end

-- A withdrawn claim ends the attempt behind it.
local function refresh_attempt(game, team)
  if common.attempt_state(game, team) == "none" then game.teams[team].attempt = nil end
end

local function remove_value(list, value)
  for index, item in ipairs(list) do
    if item == value then
      table.remove(list, index)
      return true
    end
  end
  return false
end

------------------------------------------------------------------------------ setup and the end

function G.setup(game, ctx)
  local zones = ctx.params.zones
  if zones == nil or #zones < 2 then ctx.reject("a race needs at least two zones") end
  if common.zone(ctx, ctx.params.finish_zone) == nil then ctx.reject("the finish zone must be one of the zones") end
  if ctx.params.finish == nil then ctx.reject("a race needs a finish") end

  local duration = param(ctx, "duration_ms", 7 * common.HOUR)
  game.ends_at = ctx.now + duration
  game.over = false
  game.deck = deck.new(common.challenges(ctx), ctx.rng)
  game.board = {}
  game.protect = {}    -- team id -> the board challenge it protects
  game.incoming = {}   -- play id -> a curse or steal waiting out its counter window
  game.effects = {}    -- id -> an active effect (see EFFECTS)
  game.plays = {}      -- play id -> true, so a card is played once however many phones publish it
  game.takes = {}      -- id -> a steal, discard or hand-over between teams
  game.rewards = {}    -- claim id and team -> card pulls the team's phones draw
  game.divine = {}     -- team id -> the three challenges it may swap in
  game.teams = {}

  local start = ctx.params.start and common.zone_at(ctx, ctx.params.start)
  for _, team in ipairs(ctx.team_order) do
    game.teams[team] = {
      zone = start and start.id or "",   -- "" is a grey area
      last = start and start.id or "",   -- the last real zone this team was in
      unlocked = {},
      apprentice = {},                   -- challenges this team may redo thanks to Apprentice
      forbidden = {},                    -- board challenges it may not attempt
      fail_until = 0,
      bird_owed = false,
      may_clear = false,
      finish_ready = false,
      double = false,
    }
  end

  for _ = 1, param(ctx, "board_size", 6) do
    local drawn = deck.draw(game.deck, ctx.rng, 1)
    if drawn[1] then game.board[#game.board + 1] = drawn[1] end
  end
  ctx.timer.start("time_up", duration)
  say(ctx, "The race is on. Unlock zones to get to " .. zone_name(ctx, ctx.params.finish_zone) .. ", then reach the finish.", "info", "Race")
end

G.on_timer.time_up = function(game, ctx)
  if game.over then return end
  local best, tied = nil, false
  local counts = {}
  for _, team in ipairs(ctx.team_order) do
    local count = common.unlocked_count(game, team)
    counts[team] = count
    if best == nil or count > counts[best] then
      best, tied = team, false
    elseif count == counts[best] then
      tied = true
    end
  end
  local winner = (not tied) and best or nil
  game.over = true
  game.winner = winner
  say(ctx, winner and (team_name(ctx, winner) .. " wins with the most zones unlocked.") or "Nobody wins: the best teams are level.", "success", "Time is up")
  ctx.finish({ winner = winner, unlocked = counts })
end

------------------------------------------------------------------------------ zones and movement

-- Records that a team is now in `zone_id` ("" for a grey area). Returns false when nothing changed.
local function move_team(game, ctx, team, zone_id)
  local t = game.teams[team]
  if t.zone == zone_id then return false end
  t.zone = zone_id
  if zone_id == "" then return true end
  local previous = t.last
  say(ctx, team_name(ctx, team) .. " entered " .. zone_name(ctx, zone_id), "info", "Zone")
  if previous ~= "" and previous ~= zone_id and not t.unlocked[previous] then
    say(ctx, team_name(ctx, team) .. " left " .. zone_name(ctx, previous) .. " without unlocking it", "warning", "Left a locked zone")
  end
  t.last = zone_id
  return true
end

-- Reported by a team's phones (and by hand). With a position attached it must really be in that
-- zone; without one the named zone is taken as reported.
G.actions.enter = function(game, ctx)
  require_team(game, ctx)
  local claimed = ctx.args.zone
  if claimed ~= nil and type(claimed) ~= "string" then ctx.reject("a zone is an id") end
  local actual
  if ctx.loc then
    local zone = common.zone_at(ctx, ctx.loc)
    actual = zone and zone.id or ""
    if claimed ~= nil and claimed ~= actual then ctx.reject("your position is not in that zone") end
  else
    if claimed == nil then ctx.reject("say which zone you are in, or share your position") end
    if claimed ~= "" and common.zone(ctx, claimed) == nil then ctx.reject("there is no such zone") end
    actual = claimed
  end
  if not move_team(game, ctx, ctx.team, actual) then ctx.reject("your team is already there") end
end

------------------------------------------------------------------------------ the board

-- Forgets everything that hangs on a challenge that leaves the board.
local function forget_challenge(game, id)
  for _, team in ipairs(wayfare.keys(game.protect)) do
    if game.protect[team] == id then game.protect[team] = nil end
  end
  for _, t in pairs(game.teams) do t.forbidden[id] = nil end
  for _, effect_id in ipairs(wayfare.keys(game.effects)) do
    local effect = game.effects[effect_id]
    if effect.kind == "forbid" and effect.challenge == id then game.effects[effect_id] = nil end
  end
end

-- Takes a challenge off the board and draws the next one. Returns false when it was not on it.
local function leave_board(game, ctx, id)
  local index = common.board_index(game, id)
  if index == nil then return false end
  table.remove(game.board, index)
  deck.discard(game.deck, { id })
  forget_challenge(game, id)
  local drawn = deck.draw(game.deck, ctx.rng, 1)
  if drawn[1] then
    game.board[#game.board + 1] = drawn[1]
    local challenge = common.challenge(ctx, drawn[1])
    if challenge then say(ctx, "New on the board: " .. challenge.title, "info", "Board") end
  end
  return true
end

G.actions.protect = function(game, ctx)
  require_team(game, ctx)
  local id = ctx.args.challenge
  if id == nil or id == "" then
    game.protect[ctx.team] = nil
    return
  end
  if common.board_index(game, id) == nil then ctx.reject("that challenge is not on the board") end
  game.protect[ctx.team] = id
  local challenge = common.challenge(ctx, id)
  say(ctx, team_name(ctx, ctx.team) .. " protects \"" .. challenge.title .. "\"", "info", "Protected")
end

G.actions.clear = function(game, ctx)
  local t = require_team(game, ctx)
  if not t.may_clear then ctx.reject("you can clear a challenge right after completing one") end
  local id = ctx.args.challenge
  if id == nil or common.board_index(game, id) == nil then ctx.reject("that challenge is not on the board") end
  local protector = common.protector(game, id, ctx.team)
  if protector then ctx.reject(team_name(ctx, protector) .. " protects that challenge") end
  t.may_clear = false
  local challenge = common.challenge(ctx, id)
  say(ctx, team_name(ctx, ctx.team) .. " cleared \"" .. challenge.title .. "\" off the board", "info", "Cleared")
  leave_board(game, ctx, id)
end

G.actions.skip_clear = function(game, ctx)
  local t = require_team(game, ctx)
  if not t.may_clear then ctx.reject("there is nothing to skip") end
  t.may_clear = false
end

------------------------------------------------------------------------------ unlocking and rewards

-- Unlocks a zone for a team. Returns the teams a Magic Mirror unlocked it for as well.
local function unlock_zone(game, ctx, team, zone_id)
  local t = game.teams[team]
  t.unlocked[zone_id] = true
  local attempt = t.attempt
  if attempt and attempt.claim == nil and not attempt.apprentice and attempt.zone == zone_id then t.attempt = nil end
  say(ctx, team_name(ctx, team) .. " unlocked " .. zone_name(ctx, zone_id), "success", "Zone unlocked")
  local mirrored = {}
  for _, id in ipairs(wayfare.keys(game.effects)) do
    local effect = game.effects[id]
    if effect.kind == "mirror" and effect.target == team then
      game.effects[id] = nil
      game.teams[effect.caster].unlocked[zone_id] = true
      mirrored[#mirrored + 1] = effect.caster
      say(ctx, "Magic Mirror: " .. team_name(ctx, effect.caster) .. " unlocked " .. zone_name(ctx, zone_id) .. " too", "success", "Magic Mirror")
    end
  end
  return mirrored
end

-- The team's phones draw `pulls` cards from the team's private deck and keep one.
local function add_reward(game, ctx, team, pulls, title, claim_id)
  game.rewards[claim_id .. ":" .. team] = { team = team, pulls = pulls, title = title }
  say(ctx, team_name(ctx, team) .. " draws " .. pulls .. " card" .. (pulls == 1 and "" or "s") .. " (" .. title .. ")", "info", "Reward")
end

G.actions.recycle = function(game, ctx)
  local t = require_team(game, ctx)
  local id = ctx.args.id
  if type(id) ~= "string" or string.sub(id, 1, #ctx.team + 1) ~= ctx.team .. ":" then ctx.reject("not a recycling of your team's") end
  if game.plays[id] then ctx.reject("these cards were already recycled") end
  local zone = common.current_zone(game, ctx.team)
  if zone == nil then ctx.reject("you are not in a zone") end
  if t.unlocked[zone] then ctx.reject("you already unlocked " .. zone_name(ctx, zone)) end
  if ctx.args.zone ~= zone then ctx.reject("you have moved on since") end
  game.plays[id] = true
  say(ctx, team_name(ctx, ctx.team) .. " put " .. common.recycle_cost(ctx) .. " cards in the recycling bin", "info", "Recycled")
  unlock_zone(game, ctx, ctx.team, zone)
end

------------------------------------------------------------------------------ attempts

G.actions.attempt = {
  needs_location = true,
  apply = function(game, ctx)
    local t = require_team(game, ctx)
    refresh_attempt(game, ctx.team)
    local blocker = common.attempt_blocker(game, ctx, ctx.team)
    if blocker then ctx.reject(blocker) end
    local id = ctx.args.challenge
    local zone = common.zone_at(ctx, ctx.loc)
    move_team(game, ctx, ctx.team, zone and zone.id or "")
    local challenge = type(id) == "string" and common.challenge(ctx, id)
    if not challenge then ctx.reject("there is no such challenge") end

    if ctx.args.apprentice == true then
      local allowed = false
      for _, owed in ipairs(t.apprentice) do allowed = allowed or owed == id end
      if not allowed then ctx.reject("you may not redo that challenge") end
      t.attempt = { challenge = id, zone = zone and zone.id or "", apprentice = true, at = ctx.now }
      say(ctx, team_name(ctx, ctx.team) .. " is redoing \"" .. challenge.title .. "\" (Apprentice)", "info", "Attempt")
      return
    end

    if zone == nil then ctx.reject("you are not inside any zone") end
    if t.unlocked[zone.id] then ctx.reject("you already unlocked " .. zone.name) end
    if common.board_index(game, id) == nil then ctx.reject("that challenge is not on the board") end
    if t.forbidden[id] then ctx.reject("a Forbidden Quest keeps you from that challenge") end
    t.attempt = { challenge = id, zone = zone.id, at = ctx.now }
    say(ctx, team_name(ctx, ctx.team) .. " is attempting \"" .. challenge.title .. "\" in " .. zone.name, "info", "Attempt")
  end,
}

G.actions.bail = function(game, ctx)
  local t = require_team(game, ctx)
  refresh_attempt(game, ctx.team)
  if t.attempt == nil then ctx.reject("you have no attempt to bail on") end
  if t.attempt.claim then ctx.reject("your claim is being judged; withdraw it first") end
  t.attempt = nil
  say(ctx, team_name(ctx, ctx.team) .. " bailed on their challenge", "info", "Bailed")
end

G.actions.fail = function(game, ctx)
  local t = require_team(game, ctx)
  refresh_attempt(game, ctx.team)
  if t.attempt == nil then ctx.reject("you have no attempt to fail") end
  if t.attempt.claim then ctx.reject("your claim is being judged; withdraw it first") end
  t.attempt = nil
  t.fail_until = ctx.now + common.fail_wait(ctx)
  say(ctx, team_name(ctx, ctx.team) .. " failed their challenge and wait " .. (common.fail_wait(ctx) // MINUTE) .. " min", "warning", "Failed")
end

G.actions.complete = {
  needs_location = true,
  apply = function(game, ctx)
    local t = require_team(game, ctx)
    refresh_attempt(game, ctx.team)
    local attempt = t.attempt
    if attempt == nil then ctx.reject("start an attempt first") end
    if attempt.claim then ctx.reject("your claim is already waiting for the other teams") end
    if not attempt.apprentice then
      local zone = common.zone(ctx, attempt.zone)
      if zone == nil or not geo.inside(ctx.loc, zone.rings) then
        ctx.reject("you have to be inside " .. (zone and zone.name or "the zone") .. " to complete this challenge")
      end
    end
    local challenge = common.challenge(ctx, attempt.challenge)
    local where = attempt.apprentice and "as an apprentice" or ("in " .. zone_name(ctx, attempt.zone))
    local claim = claims.open(game, ctx, {
      kind = "challenge",
      text = team_name(ctx, ctx.team) .. " completed \"" .. challenge.title .. "\" " .. where,
      data = { challenge = attempt.challenge, zone = attempt.zone, apprentice = attempt.apprentice == true },
    })
    attempt.claim = claim.id
  end,
}

-- The other teams judged a challenge. Only an accepted claim changes the race.
local function challenge_resolved(game, claim, accepted, ctx)
  local team = claim.team
  local t = game.teams[team]
  local data = claim.data
  if t.attempt and t.attempt.claim == claim.id then t.attempt = nil end
  if data.apprentice then remove_value(t.apprentice, data.challenge) end
  if not accepted then return end

  local challenge = common.challenge(ctx, data.challenge)
  local pulls = challenge.cards
  if data.apprentice then
    add_reward(game, ctx, team, pulls, challenge.title .. ", as an apprentice", claim.id)
    return
  end

  if t.double then
    t.double = false
    if common.ends_in_vowel(zone_name(ctx, data.zone)) then
      pulls = pulls * 2
      say(ctx, "Double: " .. team_name(ctx, team) .. " doubles the reward", "success", "Double")
    else
      say(ctx, "Double does nothing: " .. zone_name(ctx, data.zone) .. " does not end in a vowel", "warning", "Double")
    end
  end

  local mirrored = unlock_zone(game, ctx, team, data.zone)

  local receiver = team
  for _, id in ipairs(wayfare.keys(game.effects)) do
    local effect = game.effects[id]
    if effect.kind == "funnel" and effect.target == team then
      receiver = effect.caster
      game.effects[id] = nil
      say(ctx, "Hidden Funnel: the reward of " .. team_name(ctx, team) .. " goes to " .. team_name(ctx, receiver), "warning", "Hidden Funnel")
      break
    end
  end
  add_reward(game, ctx, receiver, pulls, challenge.title, claim.id)
  for _, caster in ipairs(mirrored) do
    if caster ~= receiver then add_reward(game, ctx, caster, pulls, challenge.title .. " (Magic Mirror)", claim.id) end
  end

  for _, id in ipairs(wayfare.keys(game.effects)) do
    local effect = game.effects[id]
    if effect.kind == "apprentice" and effect.target == team then
      game.effects[id] = nil
      local list = game.teams[effect.caster].apprentice
      list[#list + 1] = data.challenge
      say(ctx, team_name(ctx, effect.caster) .. " may redo \"" .. challenge.title .. "\" (Apprentice)", "info", "Apprentice")
    end
  end

  leave_board(game, ctx, data.challenge)
  t.may_clear = true
  if data.zone == ctx.params.finish_zone then
    t.finish_ready = true
    say(ctx, team_name(ctx, team) .. " finished the challenge in the finish zone: next stop " .. (ctx.params.finish.name or "the finish"), "success", "Finish zone")
  end
end

------------------------------------------------------------------------------ the finish

G.actions.arrive = {
  needs_location = true,
  apply = function(game, ctx)
    local t = require_team(game, ctx)
    if not t.finish_ready then ctx.reject("complete a challenge in " .. zone_name(ctx, ctx.params.finish_zone) .. " first") end
    local finish = ctx.params.finish
    local radius = finish.radius_m or 300
    if not geo.within(ctx.loc, finish, radius, geo.scale(ctx.params)) then
      ctx.reject("you are " .. geo.format_distance(geo.distance(ctx.loc, finish, geo.scale(ctx.params))) .. " from the finish")
    end
    game.over = true
    game.winner = ctx.team
    say(ctx, team_name(ctx, ctx.team) .. " reached the finish and wins the race!", "success", "Finish")
    ctx.finish({ winner = ctx.team })
  end,
}

------------------------------------------------------------------------------ playing cards

local EFFECTS = {}

-- What a player may put into a card's form, cleaned up.
local function collect_args(raw)
  local args = {}
  for _, name in ipairs({ "target", "incoming", "to", "zone", "note", "kind", "challenge" }) do
    local value = common.clip(raw[name], 80)
    if value ~= nil and value ~= "" then args[name] = value end
  end
  if math.type(raw.seconds) == "integer" then args.seconds = raw.seconds end
  local replace, seen = {}, {}
  local function add(id)
    if type(id) == "string" and id ~= "" and #replace < 3 and not seen[id] then
      seen[id] = true
      replace[#replace + 1] = id
    end
  end
  if type(raw.replace) == "table" then
    for _, id in ipairs(raw.replace) do add(id) end
  end
  for i = 1, 3 do add(raw["replace" .. i]) end
  if #replace > 0 then args.replace = replace end
  return args
end

-- Why a card cannot be played like this right now, or nil. Runs on the player's own phone first,
-- so a card with a mistake in its form never leaves the hand, and again in the public log.
local function validate_play(game, ctx, team, card, args)
  if card.target == "team" then
    if args.target == nil or game.teams[args.target] == nil then return "pick a team to play it on" end
    if args.target == team then return "pick another team" end
  end
  for _, need in ipairs(card.needs or {}) do
    if need == "zone" then
      if args.zone == nil or common.zone(ctx, args.zone) == nil then return "pick a zone" end
      if card.id == "signal_fault" and args.zone == ctx.params.finish_zone then return "Signal Fault cannot hit the finish zone" end
    elseif need == "note" then
      if args.note == nil then return "write down what you picked" end
    elseif need == "kind" then
      if args.kind == nil or CARD[args.kind] == nil then return "pick the card to steal" end
    elseif need == "challenge" then
      if args.challenge == nil or common.board_index(game, args.challenge) == nil then return "pick a challenge on the board" end
    elseif need == "seconds" then
      if args.seconds == nil or args.seconds < 1 or args.seconds > 300 then return "say how long you filmed a bird (1 to 300 seconds)" end
    elseif need == "replace" then
      if args.replace == nil then return "pick the challenges to swap out" end
      for _, id in ipairs(args.replace) do
        if common.board_index(game, id) == nil then return "that challenge is not on the board" end
      end
    end
  end

  local zone = common.current_zone(game, team)
  if card.effect == "unlock" or card.effect == "catchup" then
    if zone == nil then return "you are not in a zone" end
    if game.teams[team].unlocked[zone] then return "you already unlocked " .. zone_name(ctx, zone) end
  end
  if card.effect == "catchup" then
    local known = false
    for _, other in ipairs(ctx.team_order) do
      known = known or (other ~= team and game.teams[other].unlocked[zone] == true)
    end
    if not known then return "no other team has unlocked " .. zone_name(ctx, zone) .. " yet" end
  end

  if card.effect == "reverse" then
    local entry = game.incoming[args.incoming or ""]
    if entry == nil then return "there is nothing to answer" end
    if entry.status == "pending" then
      if not (entry.target == team or (entry.all and entry.caster ~= team)) then return "that curse is not played on you" end
      if args.to then
        if entry.all then return "a Thumb War can only be cancelled" end
        if game.teams[args.to] == nil or args.to == team or args.to == entry.caster then return "pick another team to pass it to" end
      end
    elseif entry.status == "reversed" then
      if entry.caster ~= team then return "only the caster can answer a reverse" end
    else
      return "it is too late to answer that"
    end
  end
  return nil
end

-- The three challenges on top of the deck, topped up from the discards if the pile is short.
local function top_challenges(game, ctx, count)
  local pile = game.deck
  if #pile.draw < count and #pile.discard > 0 then
    local merged = {}
    for _, id in ipairs(ctx.rng.shuffle(pile.discard)) do merged[#merged + 1] = id end
    for _, id in ipairs(pile.draw) do merged[#merged + 1] = id end
    pile.draw, pile.discard = merged, {}
  end
  local options = {}
  for i = #pile.draw, math.max(1, #pile.draw - count + 1), -1 do options[#options + 1] = pile.draw[i] end
  return options
end

local function fizzle(ctx, entry, card, why)
  say(ctx, card.title .. " from " .. team_name(ctx, entry.caster) .. " has no effect: " .. why, "warning", card.title)
end

-- Stores an effect other players see; `fields` adds what the card needs.
local function add_effect(game, ctx, entry, card, kind, fields)
  local effect = {
    id = entry.id, kind = kind, card = card.id,
    caster = entry.caster, target = entry.target, all = entry.all,
    at = ctx.now,
  }
  for name, value in pairs(fields or {}) do effect[name] = value end
  game.effects[entry.id] = effect
  return effect
end

function EFFECTS.unlock(game, ctx, entry, card)
  local zone = common.current_zone(game, entry.caster)
  if zone == nil or game.teams[entry.caster].unlocked[zone] then return fizzle(ctx, entry, card, "nothing to unlock here") end
  say(ctx, team_name(ctx, entry.caster) .. " plays " .. card.title, "info", "Power-up")
  unlock_zone(game, ctx, entry.caster, zone)
end

function EFFECTS.catchup(game, ctx, entry, card)
  local zone = common.current_zone(game, entry.caster)
  local known = false
  for _, other in ipairs(ctx.team_order) do
    known = known or (zone ~= nil and other ~= entry.caster and game.teams[other].unlocked[zone] == true)
  end
  if not known or game.teams[entry.caster].unlocked[zone] then return fizzle(ctx, entry, card, "no zone to catch up on") end
  say(ctx, team_name(ctx, entry.caster) .. " plays " .. card.title, "info", "Power-up")
  unlock_zone(game, ctx, entry.caster, zone)
end

function EFFECTS.double(game, ctx, entry, card)
  game.teams[entry.caster].double = true
  say(ctx, team_name(ctx, entry.caster) .. " plays Double: their next accepted challenge may pay twice", "info", "Power-up")
end

function EFFECTS.reroll(game, ctx, entry, card)
  local swapped = 0
  for _, id in ipairs(entry.args.replace or {}) do
    if leave_board(game, ctx, id) then swapped = swapped + 1 end
  end
  say(ctx, team_name(ctx, entry.caster) .. " rerolls " .. swapped .. " challenge" .. (swapped == 1 and "" or "s"), "info", "Reroll")
end

function EFFECTS.divine(game, ctx, entry, card)
  local options = top_challenges(game, ctx, 3)
  if #options == 0 then return fizzle(ctx, entry, card, "the deck is empty") end
  game.divine[entry.caster] = { options = options }
  say(ctx, team_name(ctx, entry.caster) .. " plays Divine Quest and looks at the next challenges", "info", "Divine Quest")
end

function EFFECTS.honour(game, ctx, entry, card)
  local args = entry.args
  local detail
  if args.zone then detail = "Zone: " .. zone_name(ctx, args.zone) end
  if args.note then detail = args.note end
  local until_at = card.minutes and (ctx.now + card.minutes * MINUTE) or nil
  add_effect(game, ctx, entry, card, "honour", { detail = detail, zone = args.zone, until_at = until_at })
  local on = entry.all and "everyone else" or team_name(ctx, entry.target)
  say(ctx, team_name(ctx, entry.caster) .. " played " .. card.title .. " on " .. on .. (detail and (" (" .. detail .. ")") or ""), "warning", card.title)
end

-- Registers a hand-over or discard that the victim's phones carry out.
local function add_take(game, ctx, entry, card, mode, kind)
  game.takes[entry.id] = {
    id = entry.id, victim = entry.target, taker = mode ~= "discard" and entry.caster or nil,
    mode = mode, kind = kind, source = card.id, done = false,
  }
end

function EFFECTS.magpie(game, ctx, entry, card)
  add_take(game, ctx, entry, card, "random")
  say(ctx, "Swooping Magpie: " .. team_name(ctx, entry.caster) .. " steals a card from " .. team_name(ctx, entry.target), "warning", card.title)
end

function EFFECTS.chicken(game, ctx, entry, card)
  add_take(game, ctx, entry, card, "kind", entry.args.kind)
  say(ctx, "Bin Chicken: " .. team_name(ctx, entry.caster) .. " goes after a card of " .. team_name(ctx, entry.target), "warning", card.title)
end

function EFFECTS.forgetful(game, ctx, entry, card)
  add_take(game, ctx, entry, card, "discard")
  say(ctx, "Forgetful: " .. team_name(ctx, entry.target) .. " discards a card at random", "warning", card.title)
end

function EFFECTS.bounty(game, ctx, entry, card)
  add_effect(game, ctx, entry, card, "bounty", {})
  say(ctx, team_name(ctx, entry.caster) .. " is hunting a player of " .. team_name(ctx, entry.target) .. " (Bounty Hunter)", "warning", card.title)
end

function EFFECTS.mirror(game, ctx, entry, card)
  add_effect(game, ctx, entry, card, "mirror", {})
  say(ctx, "Magic Mirror: the next zone " .. team_name(ctx, entry.target) .. " unlocks is unlocked for " .. team_name(ctx, entry.caster) .. " too", "warning", card.title)
end

function EFFECTS.funnel(game, ctx, entry, card)
  add_effect(game, ctx, entry, card, "funnel", {})
  say(ctx, "Hidden Funnel: the next reward of " .. team_name(ctx, entry.target) .. " goes to " .. team_name(ctx, entry.caster), "warning", card.title)
end

function EFFECTS.apprentice(game, ctx, entry, card)
  add_effect(game, ctx, entry, card, "apprentice", {})
  say(ctx, team_name(ctx, entry.caster) .. " will redo the next challenge " .. team_name(ctx, entry.target) .. " completes (Apprentice)", "warning", card.title)
end

function EFFECTS.forbid(game, ctx, entry, card)
  local id = entry.args.challenge
  if common.board_index(game, id) == nil then return fizzle(ctx, entry, card, "that challenge left the board") end
  game.teams[entry.target].forbidden[id] = true
  add_effect(game, ctx, entry, card, "forbid", { challenge = id })
  say(ctx, team_name(ctx, entry.target) .. " cannot attempt \"" .. common.challenge(ctx, id).title .. "\" (Forbidden Quest)", "warning", card.title)
end

function EFFECTS.bird(game, ctx, entry, card)
  game.teams[entry.target].bird_owed = true
  add_effect(game, ctx, entry, card, "bird", { seconds = entry.args.seconds })
  say(ctx, team_name(ctx, entry.target) .. " must film a bird for " .. entry.args.seconds .. " seconds before their next challenge", "warning", card.title)
end

function EFFECTS.thumb(game, ctx, entry, card)
  add_effect(game, ctx, entry, card, "thumb", {})
  say(ctx, "Thumb War from " .. team_name(ctx, entry.caster) .. ": nobody else travels or starts a challenge until someone guesses right", "warning", card.title)
end

local function apply_card(game, ctx, entry)
  local card = CARD[entry.card]
  local handler = EFFECTS[card.effect]
  if handler then handler(game, ctx, entry, card) end
end

-- A Curse Reverse. On a pending curse it cancels it or passes it on, unless the caster answers in
-- time; on a reversed curse (played by the caster) the curse goes through at once.
local function play_reverse(game, ctx, args)
  local entry = game.incoming[args.incoming]
  local who = team_name(ctx, ctx.team)
  local card = CARD[entry.card]
  if entry.status == "pending" then
    entry.status = "reversed"
    entry.reversed_by = ctx.team
    entry.pass_to = args.to
    entry.counter_until = ctx.now + common.COUNTER_WINDOW
    ctx.timer.start("incoming", common.COUNTER_WINDOW, { id = entry.id, stage = "reverse" })
    local what = args.to and ("passes it on to " .. team_name(ctx, args.to)) or "cancels it"
    say(ctx, who .. " plays Curse Reverse on " .. card.title .. " and " .. what .. ". " .. team_name(ctx, entry.caster) .. " has 2 minutes to answer with a Curse Reverse.", "warning", "Curse Reverse")
  else
    entry.status = "done"
    say(ctx, who .. " answers with a Curse Reverse: " .. card.title .. " goes through", "warning", "Curse Reverse")
    apply_card(game, ctx, entry)
  end
end

G.actions.play = function(game, ctx)
  require_team(game, ctx)
  local id = ctx.args.id
  if type(id) ~= "string" or string.sub(id, 1, #ctx.team + 1) ~= ctx.team .. ":" then ctx.reject("not a card of your team's") end
  if game.plays[id] then ctx.reject("that card was already played") end
  local card = type(ctx.args.card) == "string" and CARD[ctx.args.card]
  if not card then ctx.reject("there is no such card") end
  local args = collect_args(ctx.args)
  local why = validate_play(game, ctx, ctx.team, card, args)
  if why then ctx.reject(why) end
  game.plays[id] = true

  if card.effect == "reverse" then return play_reverse(game, ctx, args) end

  local entry = { id = id, card = card.id, caster = ctx.team, args = args, at = ctx.now, status = "pending" }
  if card.target == "team" then
    entry.target = args.target
  elseif card.target == "others" then
    entry.all = true
  else
    entry.target = ctx.team
  end
  if not card.counter then
    entry.status = "done"
    return apply_card(game, ctx, entry)
  end
  entry.resolve_at = ctx.now + common.COUNTER_WINDOW
  game.incoming[id] = entry
  ctx.timer.start("incoming", common.COUNTER_WINDOW, { id = id, stage = "resolve" })
  local on = entry.all and "the other teams" or team_name(ctx, entry.target)
  say(ctx, team_name(ctx, ctx.team) .. " played " .. card.title .. " on " .. on .. ". It takes effect in 2 minutes unless it is answered with a Curse Reverse.", "warning", card.title)
end

G.on_timer.incoming = function(game, ctx)
  local data = ctx.timer_data
  local entry = game.incoming[data.id]
  if entry == nil then return end
  if data.stage == "resolve" and entry.status == "pending" then
    entry.status = "done"
    apply_card(game, ctx, entry)
  elseif data.stage == "reverse" and entry.status == "reversed" then
    local card = CARD[entry.card]
    if entry.pass_to then
      entry.status = "passed"
      local passed = {
        id = entry.id .. ">" .. entry.pass_to, card = entry.card, caster = entry.caster, target = entry.pass_to,
        args = wayfare.copy(entry.args), at = ctx.now, status = "pending", resolve_at = ctx.now + common.COUNTER_WINDOW,
      }
      game.incoming[passed.id] = passed
      ctx.timer.start("incoming", common.COUNTER_WINDOW, { id = passed.id, stage = "resolve" })
      say(ctx, card.title .. " is passed on to " .. team_name(ctx, entry.pass_to) .. ". It takes effect in 2 minutes.", "warning", "Curse Reverse")
    else
      entry.status = "cancelled"
      say(ctx, card.title .. " from " .. team_name(ctx, entry.caster) .. " is cancelled", "success", "Curse Reverse")
    end
  end
end

-- The victim's phones announce which cards a steal took.
G.actions.settle_take = function(game, ctx)
  require_team(game, ctx)
  local take = game.takes[ctx.args.take or ""]
  if take == nil or take.victim ~= ctx.team or take.taker == nil then ctx.reject("there is nothing to hand over") end
  if take.done then ctx.reject("already handed over") end
  local given = {}
  if type(ctx.args.cards) == "table" then
    for _, id in ipairs(ctx.args.cards) do
      if CARD[id] and #given < 40 then given[#given + 1] = id end
    end
  end
  take.done = true
  take.cards = given
  local title = take.source and CARD[take.source].title or "A steal"
  if #given == 0 then
    say(ctx, title .. ": " .. team_name(ctx, take.victim) .. " had no card to hand over", "info", title)
  elseif #given == 1 then
    say(ctx, title .. ": " .. team_name(ctx, take.victim) .. " hands " .. CARD[given[1]].title .. " to " .. team_name(ctx, take.taker), "warning", title)
  else
    say(ctx, title .. ": " .. team_name(ctx, take.victim) .. " hands " .. #given .. " cards to " .. team_name(ctx, take.taker), "warning", title)
  end
end

-- Bounty Hunter: the caster photographs a player of the target team and the others judge it.
G.actions.bounty_claim = function(game, ctx)
  require_team(game, ctx)
  local effect = game.effects[ctx.args.effect or ""]
  if effect == nil or effect.kind ~= "bounty" or effect.caster ~= ctx.team then ctx.reject("you have no bounty to claim") end
  local previous = effect.claim and game.claims and game.claims[effect.claim]
  if previous and (previous.status == "open" or previous.status == "disputed") then ctx.reject("your claim is already waiting for the other teams") end
  local claim = claims.open(game, ctx, {
    kind = "bounty",
    text = team_name(ctx, ctx.team) .. " photographed a player of " .. team_name(ctx, effect.target) .. " (Bounty Hunter)",
    data = { effect = effect.id, victim = effect.target },
  })
  effect.claim = claim.id
end

local function bounty_resolved(game, claim, accepted, ctx)
  local effect = game.effects[claim.data.effect]
  if effect == nil or effect.claim ~= claim.id then return end
  game.effects[effect.id] = nil
  if not accepted then return end
  game.takes[claim.id] = {
    id = claim.id, victim = effect.target, taker = effect.caster, mode = "all", source = effect.card, done = false,
  }
  say(ctx, team_name(ctx, effect.caster) .. " takes the whole hand of " .. team_name(ctx, effect.target), "warning", "Bounty Hunter")
  local zone = common.current_zone(game, effect.caster)
  if zone and not game.teams[effect.caster].unlocked[zone] then unlock_zone(game, ctx, effect.caster, zone) end
end

claims.install(G, { resolved = { challenge = challenge_resolved, bounty = bounty_resolved } })

------------------------------------------------------------------------------ other effects' actions

G.actions.divine = function(game, ctx)
  require_team(game, ctx)
  local offer = game.divine[ctx.team]
  if offer == nil then ctx.reject("you have no Divine Quest to finish") end
  local take, replace = ctx.args.take, ctx.args.replace
  local offered = false
  for _, id in ipairs(offer.options) do offered = offered or id == take end
  if not offered then ctx.reject("pick one of the three challenges") end
  local index = common.board_index(game, replace or "")
  if index == nil then ctx.reject("pick the board challenge to swap out") end
  if not remove_value(game.deck.draw, take) then ctx.reject("that challenge is no longer in the deck") end
  game.board[index] = take
  deck.discard(game.deck, { replace })
  forget_challenge(game, replace)
  game.divine[ctx.team] = nil
  say(ctx, team_name(ctx, ctx.team) .. " swaps \"" .. common.challenge(ctx, take).title .. "\" onto the board (Divine Quest)", "info", "Divine Quest")
end

G.actions.divine_skip = function(game, ctx)
  require_team(game, ctx)
  if game.divine[ctx.team] == nil then ctx.reject("you have no Divine Quest to finish") end
  game.divine[ctx.team] = nil
end

G.actions.bird_done = function(game, ctx)
  local t = require_team(game, ctx)
  if not t.bird_owed then ctx.reject("your team owes no bird") end
  t.bird_owed = false
  for _, id in ipairs(wayfare.keys(game.effects)) do
    local effect = game.effects[id]
    if effect.kind == "bird" and effect.target == ctx.team then game.effects[id] = nil end
  end
  say(ctx, team_name(ctx, ctx.team) .. " filmed their bird", "info", "Bird Guide")
end

G.actions.thumb_war_done = function(game, ctx)
  require_team(game, ctx)
  local effect = game.effects[ctx.args.effect or ""]
  if effect == nil or effect.kind ~= "thumb" then ctx.reject("there is no Thumb War to end") end
  game.effects[effect.id] = nil
  say(ctx, "The Thumb War is over: someone guessed right", "success", "Thumb War")
end

-- Ends an honour effect that has no timer, when the target or the caster says it is over.
G.actions.effect_done = function(game, ctx)
  require_team(game, ctx)
  local effect = game.effects[ctx.args.effect or ""]
  if effect == nil or effect.kind ~= "honour" then ctx.reject("there is no such effect") end
  if effect.target ~= ctx.team and effect.caster ~= ctx.team then ctx.reject("this effect is not yours") end
  game.effects[effect.id] = nil
  say(ctx, CARD[effect.card].title .. " is over", "info", CARD[effect.card].title)
end

------------------------------------------------------------------------------ the team's private side

local function new_entry(priv, card_id)
  priv.next_uid = priv.next_uid + 1
  return { uid = "c" .. priv.next_uid, card = card_id }
end

local function find_entry(priv, uid)
  for _, entry in ipairs(priv.hand) do
    if entry.uid == uid then return entry end
  end
  return nil
end

-- Takes cards out of the hand by uid; returns their card ids. With `discard` they go to the
-- discard pile of the team's deck.
local function remove_from_hand(priv, uids, discard)
  local gone = {}
  for _, uid in ipairs(uids) do gone[uid] = true end
  local kept, removed = {}, {}
  for _, entry in ipairs(priv.hand) do
    if gone[entry.uid] then removed[#removed + 1] = entry.card else kept[#kept + 1] = entry end
  end
  priv.hand = kept
  if discard then deck.discard(priv.deck, removed) end
  return removed
end

local function over_limit(priv, ctx)
  return math.max(0, #priv.hand - common.hand_limit(ctx))
end

-- A list of distinct uids from a form, each of which must be a card in hand that is not on its way
-- to being played.
local function chosen_uids(priv, ctx, list)
  local uids, seen = {}, {}
  for _, uid in ipairs(type(list) == "table" and list or {}) do
    local entry = type(uid) == "string" and find_entry(priv, uid)
    if not entry or entry.held then ctx.reject("one of those cards is not free in your hand") end
    if not seen[uid] then
      seen[uid] = true
      uids[#uids + 1] = uid
    end
  end
  return uids
end

G.private.setup = function(priv, ctx)
  priv.deck = deck.new(common.CARDS, ctx.rng)
  priv.hand, priv.pending, priv.outbox, priv.handled = {}, {}, {}, {}
  priv.next_uid = 0
  for _, card_id in ipairs(ctx.params.start_cards or {}) do
    if CARD[card_id] then priv.hand[#priv.hand + 1] = new_entry(priv, card_id) end
  end
end

-- Chooses and removes the cards a steal takes from this team. Returns their card ids.
local function cards_taken(priv, ctx, take)
  local picked = {}
  if take.mode == "all" then
    for _, entry in ipairs(priv.hand) do picked[#picked + 1] = entry.uid end
  else
    local chosen
    if take.mode == "kind" then
      local matches = {}
      for _, entry in ipairs(priv.hand) do
        if entry.card == take.kind then matches[#matches + 1] = entry end
      end
      chosen = ctx.rng.pick(matches)
    end
    chosen = chosen or ctx.rng.pick(priv.hand)
    if chosen then picked[1] = chosen.uid end
  end
  return remove_from_hand(priv, picked, take.mode == "discard")
end

-- Brings this team's private state in line with the public game after every public step: draws the
-- cards a reward pays, carries out steals on this team, receives what a steal brought, and settles
-- cards that were queued for playing.
local function observe(priv, ctx)
  if priv.hand == nil then return end
  local game = ctx.game

  local queue = {}
  for _, entry in ipairs(priv.outbox) do
    if entry.action == "settle_take" then
      local take = game.takes[entry.args.take]
      if take and not take.done then queue[#queue + 1] = entry end
    elseif game.plays[entry.id] then
      remove_from_hand(priv, entry.uids, true)
    elseif ctx.now - entry.at > common.HOLD_MS then
      for _, uid in ipairs(entry.uids) do
        local held = find_entry(priv, uid)
        if held then held.held = nil end
      end
    else
      queue[#queue + 1] = entry
    end
  end
  priv.outbox = queue

  for key, reward in pairs(game.rewards) do
    if reward.team == ctx.team and not priv.handled[key] then
      priv.handled[key] = true
      local offered = {}
      for _, card_id in ipairs(deck.draw(priv.deck, ctx.rng, reward.pulls)) do offered[#offered + 1] = new_entry(priv, card_id) end
      priv.pending[#priv.pending + 1] = { cards = offered, keep = 1, title = reward.title }
      ctx.notify({ title = "Card pulls", text = "Keep 1 of " .. #offered .. " cards (" .. reward.title .. ")", kind = "cards" })
    end
  end

  for id, take in pairs(game.takes) do
    if take.victim == ctx.team and not priv.handled[id] then
      priv.handled[id] = true
      local taken = cards_taken(priv, ctx, take)
      if take.mode == "discard" then
        if #taken > 0 then ctx.notify({ title = "Forgetful", text = "You discarded " .. CARD[taken[1]].title, kind = "cards" }) end
      else
        priv.outbox[#priv.outbox + 1] = {
          id = "take:" .. id, action = "settle_take", args = { take = id, cards = taken }, at = ctx.now, uids = {},
        }
      end
    end
    local received = id .. "+"
    if take.taker == ctx.team and take.done and not priv.handled[received] then
      priv.handled[received] = true
      local titles = {}
      for _, card_id in ipairs(take.cards) do
        priv.hand[#priv.hand + 1] = new_entry(priv, card_id)
        titles[#titles + 1] = CARD[card_id].title
      end
      if #titles > 0 then ctx.notify({ title = "Cards received", text = "You got: " .. table.concat(titles, ", "), kind = "cards" }) end
    end
  end
end

-- Every public step may change what this team has to do privately.
for name in pairs(G.actions) do G.private.on[name] = observe end
for name in pairs(G.on_timer) do G.private.on_timer[name] = observe end

-- Keep cards from an offer; when the hand would end up over the limit, `drop` names the cards to
-- discard from the hand in the same step.
G.private.actions.keep = function(priv, ctx)
  local offer = priv.pending[1]
  if offer == nil then ctx.reject("there is nothing to keep") end
  local chosen = {}
  for _, uid in ipairs(type(ctx.args.cards) == "table" and ctx.args.cards or {}) do chosen[uid] = true end
  local keeping, rest = {}, {}
  for _, entry in ipairs(offer.cards) do
    if chosen[entry.uid] then keeping[#keeping + 1] = entry else rest[#rest + 1] = entry.card end
  end
  if #keeping ~= math.min(offer.keep, #offer.cards) then ctx.reject("keep exactly " .. math.min(offer.keep, #offer.cards) .. " of the new cards") end
  local drop = chosen_uids(priv, ctx, ctx.args.drop)
  local limit = common.hand_limit(ctx)
  if #priv.hand - #drop + #keeping > limit then
    ctx.reject("your hand holds at most " .. limit .. " cards: name " .. (#priv.hand + #keeping - limit) .. " cards to discard")
  end
  remove_from_hand(priv, drop, true)
  for _, entry in ipairs(keeping) do priv.hand[#priv.hand + 1] = entry end
  deck.discard(priv.deck, rest)
  table.remove(priv.pending, 1)
end

G.private.actions.discard = function(priv, ctx)
  local uids = chosen_uids(priv, ctx, ctx.args.cards)
  if #uids == 0 then ctx.reject("pick the cards to discard") end
  remove_from_hand(priv, uids, true)
end

-- Plays a card: it stays in the hand, marked as held, until the public log has the play.
G.private.actions.use = function(priv, ctx)
  local game = ctx.game
  local entry = type(ctx.args.uid) == "string" and find_entry(priv, ctx.args.uid)
  if not entry then ctx.reject("that card is not in your hand") end
  if entry.held then ctx.reject("that card is already being played") end
  if over_limit(priv, ctx) > 0 then ctx.reject("discard down to " .. common.hand_limit(ctx) .. " cards first") end
  local card = CARD[entry.card]
  local args = collect_args(ctx.args)
  local why = validate_play(game, ctx, ctx.team, card, args)
  if why then ctx.reject(why) end
  local id = ctx.team .. ":" .. entry.uid
  args.id, args.card = id, card.id
  entry.held = id
  priv.outbox[#priv.outbox + 1] = { id = id, action = "play", args = args, at = ctx.now, uids = { entry.uid } }
end

-- Recycles cards instead of the zone's challenge.
G.private.actions.recycle = function(priv, ctx)
  local game = ctx.game
  local t = game.teams[ctx.team]
  if over_limit(priv, ctx) > 0 then ctx.reject("discard down to " .. common.hand_limit(ctx) .. " cards first") end
  local zone = common.current_zone(game, ctx.team)
  if zone == nil then ctx.reject("you are not in a zone") end
  if t.unlocked[zone] then ctx.reject("you already unlocked " .. zone_name(ctx, zone)) end
  local uids = chosen_uids(priv, ctx, ctx.args.cards)
  if #uids ~= common.recycle_cost(ctx) then ctx.reject("recycling takes exactly " .. common.recycle_cost(ctx) .. " cards") end
  priv.next_uid = priv.next_uid + 1
  local id = ctx.team .. ":r" .. priv.next_uid
  for _, uid in ipairs(uids) do find_entry(priv, uid).held = id end
  priv.outbox[#priv.outbox + 1] = { id = id, action = "recycle", args = { id = id, zone = zone }, at = ctx.now, uids = uids }
end

-- Runs on the team's phones every few seconds: reports a change of zone, and publishes what the
-- private side has queued (cards to play, cards a steal took).
function G.private.automate(priv, ctx)
  local game = ctx.game
  local actions = {}
  if game.over or priv.outbox == nil then return actions end
  local here = ctx.device and ctx.device.location
  local t = game.teams[ctx.team]
  if here and t then
    local zone = common.zone_at(ctx, here)
    local id = zone and zone.id or ""
    if id ~= t.zone then actions[#actions + 1] = { action = "enter", args = { zone = id }, needs_location = true } end
  end
  for _, entry in ipairs(priv.outbox) do
    actions[#actions + 1] = { action = entry.action, args = entry.args }
  end
  return actions
end

------------------------------------------------------------------------------ what players see

-- Positions stay inside the team; other teams learn the zone from `enter`.
function G.share_location(game, ctx)
  return { mode = "always", to = "team" }
end

function G.view(game, ctx)
  return view.build(game, ctx)
end

return G
