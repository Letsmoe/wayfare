-- Helpers shared by the rules (game.lua) and the screens (view.lua) of Race. Nothing here changes
-- the game state.

local geo = require("stdlib/geo")
local deck = require("stdlib/deck")
local CHALLENGE_DECKS = require("race/challenges")
local CARDS = require("race/cards")

local common = {}

common.MINUTE = 60 * 1000
common.HOUR = 60 * 60 * 1000
-- How long a curse or steal stays "incoming" before it takes effect, and so how long the target
-- (or the caster, answering a reverse) has to play a Curse Reverse.
common.COUNTER_WINDOW = 2 * common.MINUTE
-- A card that was sent to be played but never showed up in the public log is given back after this.
common.HOLD_MS = 5 * common.MINUTE

common.CARDS = CARDS
common.CARD = deck.index(CARDS)

function common.param(ctx, name, default)
  local value = ctx.params[name]
  if value == nil then return default end
  return value
end

function common.hand_limit(ctx) return common.param(ctx, "hand_limit", 4) end
function common.recycle_cost(ctx) return common.param(ctx, "recycle_cost", 2) end
function common.fail_wait(ctx) return common.param(ctx, "fail_wait_ms", 10 * common.MINUTE) end

------------------------------------------------------------------------------ challenges

-- The challenge list of this game: an explicit `challenges` parameter wins over the named `deck`.
function common.challenges(ctx)
  local explicit = ctx.params.challenges
  if explicit ~= nil and #explicit > 0 then return explicit end
  return CHALLENGE_DECKS[common.param(ctx, "deck", "general")] or CHALLENGE_DECKS.general
end

function common.challenge(ctx, id)
  for _, challenge in ipairs(common.challenges(ctx)) do
    if challenge.id == id then return challenge end
  end
  return nil
end

-- The position of a challenge on the board, or nil.
function common.board_index(game, id)
  for index, candidate in ipairs(game.board) do
    if candidate == id then return index end
  end
  return nil
end

-- The team that protects this challenge, other than `except`.
function common.protector(game, id, except)
  for team, protected in pairs(game.protect) do
    if protected == id and team ~= except then return team end
  end
  return nil
end

------------------------------------------------------------------------------ zones and teams

function common.zone(ctx, id)
  for _, zone in ipairs(ctx.params.zones) do
    if zone.id == id then return zone end
  end
  return nil
end

-- The zone a position is in, or nil in the grey areas. Overlapping zones go to the one listed first.
function common.zone_at(ctx, point)
  for _, zone in ipairs(ctx.params.zones) do
    if geo.inside(point, zone.rings) then return zone end
  end
  return nil
end

function common.zone_name(ctx, id)
  local zone = common.zone(ctx, id)
  return zone and zone.name or "no zone"
end

function common.team_name(ctx, team)
  local record = ctx.teams[team]
  return record and record.name or "?"
end

-- The id of the zone a team is standing in, or nil in a grey area.
function common.current_zone(game, team)
  local zone = game.teams[team].zone
  if zone == "" then return nil end
  return zone
end

function common.unlocked_count(game, team)
  local count = 0
  for _ in pairs(game.teams[team].unlocked) do count = count + 1 end
  return count
end

-- Whether the last letter of a zone's name is a vowel (for the Double card).
function common.ends_in_vowel(name)
  local letter = string.match(string.lower(name), "(%a)[^%a]*$")
  return letter ~= nil and string.find("aeiou", letter, 1, true) ~= nil
end

-- A string of at most `max` characters, or nil when `value` is not a string.
function common.clip(value, max)
  if type(value) ~= "string" then return nil end
  return string.sub(value, 1, max or 80)
end

------------------------------------------------------------------------------ attempts

-- "none", "working" (an attempt is running) or "judging" (its claim waits for the other teams).
-- A withdrawn claim ends the attempt.
function common.attempt_state(game, team)
  local attempt = game.teams[team].attempt
  if attempt == nil then return "none" end
  if attempt.claim == nil then return "working" end
  local claim = game.claims and game.claims[attempt.claim]
  if claim == nil or claim.status == "withdrawn" then return "none" end
  if claim.status == "open" or claim.status == "disputed" then return "judging" end
  return "none"
end

-- An open Thumb War played on this team.
function common.thumb_war_on(game, team)
  for id, effect in pairs(game.effects) do
    if effect.kind == "thumb" and effect.caster ~= team then return id, effect end
  end
  return nil
end

-- Why this team may not start an attempt right now (position aside), or nil.
function common.attempt_blocker(game, ctx, team)
  local t = game.teams[team]
  if common.attempt_state(game, team) ~= "none" then return "Finish, bail or fail your current attempt first." end
  if ctx.now < t.fail_until then return "Your team failed an attempt and has to wait." end
  if t.bird_owed then return "Film a bird before your next challenge." end
  if common.thumb_war_on(game, team) then return "A Thumb War is on: nobody travels or starts a challenge until someone guesses right." end
  return nil
end

------------------------------------------------------------------------------ cards

-- The active incoming curses and steals a team could answer with a Curse Reverse: each is
-- { id, entry, mode } where mode is "target" (played on the team) or "caster" (the reverse was
-- played on this team's own curse).
function common.reversible(game, team)
  local list = {}
  for id, entry in pairs(game.incoming) do
    if entry.status == "pending" and (entry.target == team or (entry.all and entry.caster ~= team)) then
      list[#list + 1] = { id = id, entry = entry, mode = "target" }
    elseif entry.status == "reversed" and entry.caster == team then
      list[#list + 1] = { id = id, entry = entry, mode = "caster" }
    end
  end
  return list
end

return common
