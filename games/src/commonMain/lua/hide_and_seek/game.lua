-- Hide and seek across a city.
--
-- Each round one team hides and every other team seeks. The hiders get a head start, then stay
-- inside a hiding zone around a station of their choice. The seekers ask questions; every answer
-- given on time lets the hiders draw cards that add time or slow the seekers down. The round ends
-- when the seekers' "found" claim is accepted, or when the time limit runs out. The hiders' score is
-- the time from the end of their head start until they were found, plus the time cards in their
-- hand. Every team hides once; the longest time wins.
--
-- Parameters (all optional except stations):
--   stations       { { id, name, lat, lon } }   hiding zones are centred on these
--   play_area      { rings = { { {lat, lon}... } } }
--   districts      { { id, name, rings } }       enables the "same district" question
--   zone_radius_m  500       hiding_ms  30 min       max_seek_ms  3 h
--   geo_scale      cos(latitude) * 65536 of the play area (see stdlib/geo)

local geo = require("stdlib/geo")
local deck = require("stdlib/deck")
local claims = require("stdlib/claims")
local ui = require("stdlib/ui")
local CARDS = require("hide_and_seek/cards")
local QUESTIONS = require("hide_and_seek/questions")

local MINUTE = 60 * 1000
local HAND_LIMIT = 6
local CARD = deck.index(CARDS)
local QUESTION = deck.index(QUESTIONS)

local G = wayfare.game({
  id = "wayfare.hide-and-seek",
  name = "Hide and seek",
  teams = { min = 2, max = 6 },
})

------------------------------------------------------------------------------ helpers

local function param(ctx, name, default)
  local value = ctx.params[name]
  if value == nil then return default end
  return value
end

local function variant_of(category, variant_id)
  for _, variant in ipairs(category.variants) do
    if variant.id == variant_id then return variant end
  end
  return nil
end

local function station_by_id(ctx, id)
  for _, station in ipairs(param(ctx, "stations", {})) do
    if station.id == id then return station end
  end
  return nil
end

local function district_of(ctx, point)
  for _, district in ipairs(param(ctx, "districts", {})) do
    if geo.inside(point, district.rings) then return district.id end
  end
  return nil
end

local function is_seeker(game, ctx)
  return ctx.team ~= nil and ctx.team ~= game.hiders
end

local function silenced_until(game)
  return game.silence_until or 0
end

local function start_round(game, ctx)
  game.phase = "hiding"
  game.hiders = game.order[game.round]
  game.phase_started = ctx.now
  game.seek_started = nil
  game.questions, game.question_order, game.asked = {}, {}, {}
  game.pending_question = nil
  game.marks = {}
  game.curses = {}
  game.silence_until = nil
  game.fog_pending = nil
  ctx.timer.start("hiding_over", param(ctx, "hiding_ms", 30 * MINUTE))
  ctx.notify({ title = "Round " .. game.round, text = ctx.teams[game.hiders].name .. " are hiding. Seekers, wait." })
end

local function end_round(game, ctx, found_at)
  if game.phase ~= "seeking" and game.phase ~= "hiding" then return end
  local seek_ms = 0
  if game.seek_started then
    seek_ms = math.min(found_at - game.seek_started, param(ctx, "max_seek_ms", 180 * MINUTE))
  end
  game.results[#game.results + 1] = { round = game.round, team = game.hiders, seek_ms = seek_ms }
  ctx.timer.cancel("hiding_over")
  ctx.timer.cancel("seek_limit")
  game.pending_question = nil
  game.phase = game.round < #game.order and "between" or "over"
  ctx.notify({ title = "Round over", text = ctx.teams[game.hiders].name .. " hid for " .. (seek_ms // MINUTE) .. " minutes." })
end

local function total_of(result)
  return result.seek_ms + (result.bonus_ms or 0)
end

local function maybe_finish(game, ctx)
  if game.phase ~= "over" then return end
  for _, result in ipairs(game.results) do
    if result.bonus_ms == nil then return end
  end
  local best
  for _, result in ipairs(game.results) do
    if best == nil or total_of(result) > total_of(best) then best = result end
  end
  ctx.finish({ winner = best and best.team, results = game.results })
end

------------------------------------------------------------------------------ setup and phases

function G.setup(game, ctx)
  game.order = {}
  for _, team in ipairs(ctx.team_order) do game.order[#game.order + 1] = team end
  game.round = 1
  game.results = {}
  start_round(game, ctx)
end

G.on_timer.hiding_over = function(game, ctx)
  if game.phase ~= "hiding" then return end
  game.phase = "seeking"
  game.seek_started = ctx.now
  ctx.timer.start("seek_limit", param(ctx, "max_seek_ms", 180 * MINUTE))
  ctx.notify({ title = "Seeking", text = "The head start is over. Seekers, go!" })
end

G.on_timer.seek_limit = function(game, ctx)
  end_round(game, ctx, ctx.now)
end

G.actions.next_round = function(game, ctx)
  if game.phase ~= "between" then ctx.reject("the round is not over") end
  game.round = game.round + 1
  start_round(game, ctx)
end

------------------------------------------------------------------------------ questions

G.actions.mark = {
  needs_location = true,
  apply = function(game, ctx)
    if game.phase ~= "seeking" or not is_seeker(game, ctx) then ctx.reject("only seekers mark a starting point while seeking") end
    game.marks[ctx.author] = { lat = ctx.loc.lat, lon = ctx.loc.lon, at = ctx.now }
  end,
}

G.actions.ask = {
  needs_location = true,
  apply = function(game, ctx)
    if game.phase ~= "seeking" then ctx.reject("questions can only be asked while seeking") end
    if not is_seeker(game, ctx) then ctx.reject("only seekers ask questions") end
    if game.pending_question then ctx.reject("wait for the answer to the last question") end
    if ctx.now < silenced_until(game) then ctx.reject("a curse keeps you quiet for now") end
    local category_id, variant_id = string.match(ctx.args.question or "", "^([%w_]+):([%w_]+)$")
    local category = QUESTION[category_id or ""]
    local variant = category and variant_of(category, variant_id)
    if variant == nil then ctx.reject("unknown question") end
    if variant.needs and ctx.params[variant.needs] == nil then ctx.reject("this game has no " .. variant.needs) end
    local key = category.id .. ":" .. variant.id
    if game.asked[key] then ctx.reject("that question was already asked this round") end

    local question = {
      id = ctx.event.id,
      category = category.id,
      variant = variant.id,
      text = category.text(variant),
      asked_by = ctx.author,
      asked_at = ctx.now,
      deadline = ctx.now + category.answer_ms,
      at = { lat = ctx.loc.lat, lon = ctx.loc.lon },
    }
    if category.id == "warmer" then
      local mark = game.marks[ctx.author]
      if mark == nil then ctx.reject("mark your starting point first") end
      if geo.distance(mark, ctx.loc, geo.scale(ctx.params)) < variant.meters then
        ctx.reject("you have not moved " .. geo.format_distance(variant.meters) .. " from your mark yet")
      end
      question.from = { lat = mark.lat, lon = mark.lon }
      game.marks[ctx.author] = nil
    elseif category.id == "closer" then
      local landmark = ctx.args.landmark
      if type(landmark) ~= "table" or math.type(landmark.lat) ~= "integer" then ctx.reject("pick a landmark on the map") end
      question.landmark = { lat = landmark.lat, lon = landmark.lon }
    end
    if game.fog_pending then
      question.reveal_at = ctx.now + game.fog_pending
      game.fog_pending = nil
    end
    game.asked[key] = true
    game.questions[question.id] = question
    game.question_order[#game.question_order + 1] = question.id
    game.pending_question = question.id
    ctx.notify({ to = "team:" .. game.hiders, title = category.title, text = question.text, kind = "question" })
  end,
}

G.actions.answer = function(game, ctx)
  if ctx.team ~= game.hiders then ctx.reject("only the hiders answer") end
  local question = game.questions[ctx.args.question or ""]
  if question == nil then ctx.reject("there is no such question") end
  if question.answer ~= nil then ctx.reject("this question is already answered") end
  local category = QUESTION[question.category]
  local answer = ctx.args.answer
  if category.photo then
    if ctx.args.photo == nil then ctx.reject("this question needs a photo") end
    answer = "photo"
  else
    local valid = false
    for _, option in ipairs(category.answers) do valid = valid or option == answer end
    if not valid then ctx.reject("not a possible answer") end
  end
  question.answer = answer
  question.answered_at = ctx.now
  question.answer_event = ctx.event.id
  question.on_time = ctx.now <= question.deadline
  if game.pending_question == question.id then game.pending_question = nil end
  ctx.notify({ title = "Answer", text = question.text .. " " .. answer, kind = "answer" })
end

------------------------------------------------------------------------------ playing cards

local curse_effects = {}

function curse_effects.silence(game, ctx, card)
  game.silence_until = math.max(silenced_until(game), ctx.now + card.minutes * MINUTE)
end

function curse_effects.fog(game, ctx, card)
  game.fog_pending = card.minutes * MINUTE
end

function curse_effects.coin(game, ctx, card)
  local heads = ctx.rng.chance(1, 2)
  game.coin = { at = ctx.now, heads = heads }
  ctx.notify({ title = "Coin flip", text = heads and "Heads: carry on." or "Tails: seekers wait 10 minutes.", kind = "curse" })
  if not heads then return { until_at = ctx.now + card.minutes * MINUTE } end
  return { done = true }
end

function curse_effects.veto(game, ctx)
  local question = game.questions[game.pending_question or ""]
  if question == nil then ctx.reject("there is no question to veto") end
  question.answer = "vetoed"
  question.answered_at = ctx.now
  question.on_time = false
  game.pending_question = nil
end

function curse_effects.relocate(game, ctx, card)
  game.silence_until = math.max(silenced_until(game), ctx.now + card.minutes * MINUTE)
end

-- Hiders play a curse or a public power. The card leaves their hand privately (see G.private.on.play).
G.actions.play = function(game, ctx)
  if ctx.team ~= game.hiders then ctx.reject("only the hiders play cards") end
  if game.phase ~= "seeking" and game.phase ~= "hiding" then ctx.reject("cards are played during a round") end
  local card = CARD[ctx.args.card or ""]
  if card == nil or (card.kind ~= "curse" and card.enforced == nil) then ctx.reject("that card is not played openly") end
  local discards = ctx.args.discard or {}
  if #discards < (card.cost or 0) then ctx.reject(card.title .. " costs " .. card.cost .. " other cards") end
  local effect = card.enforced and curse_effects[card.enforced]
  local outcome = effect and effect(game, ctx, card) or {}
  if card.kind == "curse" and not outcome.done then
    game.curses[#game.curses + 1] = {
      card = card.id,
      title = card.title,
      text = card.text,
      played_at = ctx.now,
      until_at = outcome.until_at or (card.minutes and ctx.now + card.minutes * MINUTE) or nil,
      station = ctx.args.station,
    }
  end
  ctx.notify({ title = card.title, text = card.text, kind = "curse" })
end

-- At the end of a round the hiders' phones declare the time cards still in hand.
G.actions.declare_bonus = function(game, ctx)
  local result = game.results[#game.results]
  if result == nil or result.team ~= ctx.team or result.bonus_ms ~= nil then ctx.reject("nothing to declare") end
  local minutes = ctx.args.minutes
  if math.type(minutes) ~= "integer" or minutes < 0 then ctx.reject("minutes must be a whole number") end
  result.bonus_ms = minutes * MINUTE
  result.bonus_cards = ctx.args.cards
  maybe_finish(game, ctx)
end

------------------------------------------------------------------------------ found

claims.install(G, {
  resolved = {
    found = function(game, claim, accepted, ctx)
      if accepted and claim.data.round == game.round then end_round(game, ctx, claim.opened_at) end
    end,
  },
})

G.actions.found = {
  needs_location = true,
  apply = function(game, ctx)
    if game.phase ~= "seeking" or not is_seeker(game, ctx) then ctx.reject("only seekers can claim a find while seeking") end
    local open = claims.pending(game, "found")
    if #open > 0 then ctx.reject("a find is already waiting for the hiders") end
    claims.open(game, ctx, {
      kind = "found",
      text = ctx.players[ctx.author].name .. " found " .. ctx.teams[game.hiders].name,
      data = { round = game.round },
    })
  end,
}

------------------------------------------------------------------------------ the hiders' private side

local function new_card(priv, card_id)
  priv.next_uid = (priv.next_uid or 0) + 1
  return { uid = "c" .. priv.next_uid, card = card_id }
end

local function hand_limit(priv)
  return HAND_LIMIT + (priv.extra_pockets or 0)
end

local function remove_from_hand(priv, uids)
  local remove = {}
  for _, uid in ipairs(uids or {}) do remove[uid] = true end
  local kept, removed = {}, {}
  for _, entry in ipairs(priv.hand) do
    if remove[entry.uid] then removed[#removed + 1] = entry.card else kept[#kept + 1] = entry end
  end
  priv.hand = kept
  deck.discard(priv.deck, removed)
  return removed
end

-- A new deck and an empty hand whenever this team starts hiding.
local function reset_if_new_round(priv, ctx)
  local game = ctx.game
  if game.hiders ~= ctx.team then return end
  if priv.round == game.round then return end
  priv.round = game.round
  priv.deck = deck.new(CARDS, ctx.rng)
  priv.hand, priv.pending, priv.extra_pockets, priv.station, priv.declared = {}, nil, 0, nil, nil
end

G.private.setup = function(priv, ctx) reset_if_new_round(priv, ctx) end
G.private.on.next_round = function(priv, ctx) reset_if_new_round(priv, ctx) end

-- An answer given on time draws cards; the team then keeps some of them (private action "keep").
G.private.on.answer = function(priv, ctx)
  local game = ctx.game
  if game.hiders ~= ctx.team then return end
  local question = game.questions[ctx.args.question]
  if question == nil or question.answer_event ~= ctx.event.id or not question.on_time then return end
  local reward = QUESTION[question.category].reward
  local drawn = {}
  for _, card_id in ipairs(deck.draw(priv.deck, ctx.rng, reward.draw)) do drawn[#drawn + 1] = new_card(priv, card_id) end
  priv.pending = priv.pending or {}
  priv.pending[#priv.pending + 1] = { cards = drawn, keep = reward.keep }
  ctx.notify({ title = "Draw", text = "Keep " .. reward.keep .. " of " .. #drawn .. " cards.", kind = "cards" })
end

G.private.on.play = function(priv, ctx)
  if ctx.team ~= ctx.game.hiders or priv.hand == nil then return end
  local uids = { ctx.args.uid }
  for _, uid in ipairs(ctx.args.discard or {}) do uids[#uids + 1] = uid end
  remove_from_hand(priv, uids)
end

G.private.actions.keep = function(priv, ctx)
  local offer = priv.pending and priv.pending[1]
  if offer == nil then ctx.reject("there is nothing to keep") end
  local chosen = {}
  for _, uid in ipairs(ctx.args.cards or {}) do chosen[uid] = true end
  local kept, rest = 0, {}
  for _, entry in ipairs(offer.cards) do
    if chosen[entry.uid] then
      kept = kept + 1
      priv.hand[#priv.hand + 1] = entry
    else
      rest[#rest + 1] = entry.card
    end
  end
  if kept ~= math.min(offer.keep, #offer.cards) then ctx.reject("keep exactly " .. offer.keep) end
  deck.discard(priv.deck, rest)
  table.remove(priv.pending, 1)
end

G.private.actions.discard = function(priv, ctx)
  remove_from_hand(priv, ctx.args.cards)
end

G.private.actions.settle = function(priv, ctx)
  local station = station_by_id(ctx, ctx.args.station)
  if station == nil then ctx.reject("pick a station") end
  priv.station = station.id
end

G.private.actions.use = function(priv, ctx)
  local entry
  for _, candidate in ipairs(priv.hand) do
    if candidate.uid == ctx.args.uid then entry = candidate end
  end
  if entry == nil then ctx.reject("that card is not in your hand") end
  local card = CARD[entry.card]
  if card.id == "shuffle" then
    remove_from_hand(priv, { entry.uid })
    local gone = remove_from_hand(priv, ctx.args.cards)
    for _, card_id in ipairs(deck.draw(priv.deck, ctx.rng, #gone)) do priv.hand[#priv.hand + 1] = new_card(priv, card_id) end
  elseif card.id == "copy" then
    local target
    for _, candidate in ipairs(priv.hand) do
      if candidate.uid == ctx.args.target and candidate.uid ~= entry.uid then target = candidate end
    end
    if target == nil then ctx.reject("pick another card to copy") end
    entry.card = target.card
  elseif card.id == "pockets" then
    remove_from_hand(priv, { entry.uid })
    priv.extra_pockets = (priv.extra_pockets or 0) + 1
  else
    ctx.reject("this card is played openly")
  end
end

------------------------------------------------------------------------------ automatic answers

local function auto_answer(question, ctx, here)
  local scale = geo.scale(ctx.params)
  local category = question.category
  if category == "radius" then
    local meters = variant_of(QUESTION.radius, question.variant).meters
    return geo.within(here, question.at, meters, scale) and "yes" or "no"
  elseif category == "warmer" then
    return geo.distance(here, question.at, scale) < geo.distance(here, question.from, scale) and "warmer" or "colder"
  elseif category == "same" then
    if question.variant == "district" then
      return district_of(ctx, here) == district_of(ctx, question.at) and "yes" or "no"
    end
    local stations = param(ctx, "stations", {})
    local _, mine = geo.nearest(here, stations, scale)
    local _, theirs = geo.nearest(question.at, stations, scale)
    return mine == theirs and "yes" or "no"
  elseif category == "closer" then
    return geo.distance(here, question.landmark, scale) < geo.distance(question.at, question.landmark, scale) and "yes" or "no"
  end
  return nil -- photos need a person
end

-- Runs on the hiders' phones: answer what can be computed, and declare time cards after a round.
function G.private.automate(priv, ctx)
  local game = ctx.game
  local actions = {}
  if game.hiders == ctx.team and game.pending_question then
    local question = game.questions[game.pending_question]
    local here = ctx.device and ctx.device.location
    local now_ok = question.reveal_at == nil or ctx.now >= question.reveal_at
    if here and now_ok and question.answer == nil then
      local answer = auto_answer(question, ctx, here)
      if answer then actions[#actions + 1] = { action = "answer", args = { question = question.id, answer = answer } } end
    end
  end
  local result = game.results[#game.results]
  if result and result.team == ctx.team and result.bonus_ms == nil and priv.round == result.round then
    local minutes, titles = 0, {}
    for _, entry in ipairs(priv.hand or {}) do
      local card = CARD[entry.card]
      if card.kind == "time" then
        minutes = minutes + card.minutes
        titles[#titles + 1] = card.title
      end
    end
    actions[#actions + 1] = { action = "declare_bonus", args = { minutes = minutes, cards = titles } }
  end
  return actions
end

------------------------------------------------------------------------------ what players see

function G.share_location(game, ctx)
  if ctx.team == game.hiders then return { mode = "always", to = "team" } end
  if game.phase == "seeking" then return { mode = "always", to = "all" } end
  return { mode = "always", to = "team" }
end

local function question_items(game, ctx)
  local items = {}
  for i = #game.question_order, 1, -1 do
    local question = game.questions[game.question_order[i]]
    local category = QUESTION[question.category]
    local answerable = ctx.team == game.hiders and question.answer == nil
    local hidden = question.reveal_at and ctx.now < question.reveal_at and ctx.team ~= game.hiders
    local fields
    if answerable and category.photo then fields = { ui.field.photo("photo", "Photo") } end
    items[#items + 1] = {
      id = question.id,
      category = category.title,
      text = question.text,
      asked_by = question.asked_by,
      deadline = question.deadline,
      answer = (not hidden) and question.answer or nil,
      answer_event = question.answer_event,
      on_time = question.on_time,
      answerable = answerable,
      answers = answerable and not category.photo and category.answers or nil,
      fields = fields,
    }
  end
  return items
end

local function question_options(game, ctx)
  local options = {}
  for _, category in ipairs(QUESTIONS) do
    for _, variant in ipairs(category.variants) do
      local available = not game.asked[category.id .. ":" .. variant.id]
      if variant.needs and ctx.params[variant.needs] == nil then available = false end
      if available then
        options[#options + 1] = {
          value = category.id .. ":" .. variant.id,
          label = category.title .. " — " .. variant.label,
          group = category.title,
        }
      end
    end
  end
  return options
end

local function hand_cards(priv, game)
  local cards = {}
  for _, entry in ipairs(priv.hand or {}) do
    local card = CARD[entry.card]
    local actions = {}
    if card.kind == "curse" or card.enforced then
      local fields = {}
      if (card.cost or 0) > 0 then fields[#fields + 1] = ui.field.cards("discard", "Discard " .. card.cost, card.cost) end
      for _, field in ipairs(card.fields or {}) do fields[#fields + 1] = field end
      actions[#actions + 1] = { action = "play", label = "Play", args = { card = card.id, uid = entry.uid }, fields = fields }
    elseif card.kind == "power" then
      local fields = {}
      if card.id == "shuffle" then fields = { ui.field.cards("cards", "Cards to swap", nil) } end
      if card.id == "copy" then fields = { ui.field.cards("target", "Card to copy", 1) } end
      actions[#actions + 1] = { action = "use", team = true, label = "Use", args = { uid = entry.uid }, fields = fields }
    end
    actions[#actions + 1] = { action = "discard", team = true, label = "Discard", args = { cards = { entry.uid } } }
    cards[#cards + 1] = { uid = entry.uid, title = card.title, text = card.text, kind = card.kind, actions = actions }
  end
  return cards
end

local function scoreboard(game, ctx)
  local rows = {}
  for _, result in ipairs(game.results) do
    rows[#rows + 1] = {
      team = result.team,
      score = total_of(result),
      detail = result.bonus_ms == nil and "time cards pending" or ("incl. " .. (result.bonus_ms // MINUTE) .. " min from cards"),
    }
  end
  table.sort(rows, function(a, b) return a.score > b.score end)
  return ui.scoreboard(rows, "ms", "Hiding times")
end

local function map_widget(game, ctx)
  local zones, markers = {}, {}
  local area = ctx.params.play_area
  if area then zones[#zones + 1] = { id = "play_area", kind = "area", rings = area.rings, label = "Play area", tone = "muted" } end
  if ctx.team == game.hiders and ctx.private and ctx.private.station then
    local station = station_by_id(ctx, ctx.private.station)
    zones[#zones + 1] = {
      id = "zone", kind = "circle", center = { lat = station.lat, lon = station.lon },
      radius_m = param(ctx, "zone_radius_m", 500), label = "Your hiding zone", tone = "accent",
    }
  end
  local mark = game.marks and game.marks[ctx.me]
  if mark then markers[#markers + 1] = { lat = mark.lat, lon = mark.lon, label = "Your mark", tone = "accent" } end
  for _, id in ipairs(game.question_order or {}) do
    local question = game.questions[id]
    if question.landmark then
      markers[#markers + 1] = { lat = question.landmark.lat, lon = question.landmark.lon, label = "Landmark", tone = "muted" }
    end
  end
  return ui.map({ zones = zones, markers = markers, players = (ctx.team == game.hiders) and "team" or "all" })
end

function G.view(game, ctx)
  local widgets = {}
  local hiders_name = game.hiders and ctx.teams[game.hiders].name or ""
  local hiding = ctx.team == game.hiders
  if game.phase == "hiding" then
    widgets[#widgets + 1] = ui.header("Round " .. game.round .. ": hiding", hiding and "Get away and pick a station" or (hiders_name .. " are hiding"))
    widgets[#widgets + 1] = ui.timer("Head start ends", { at = ctx.timer.at("hiding_over") })
  elseif game.phase == "seeking" then
    widgets[#widgets + 1] = ui.header("Round " .. game.round .. ": seeking", hiding and "Stay in your zone" or ("Find " .. hiders_name))
    widgets[#widgets + 1] = ui.timer("Seeking for", { since = game.seek_started })
    if (game.silence_until or 0) > ctx.now then
      widgets[#widgets + 1] = ui.timer("No questions until", { at = game.silence_until })
    end
  elseif game.phase == "between" then
    widgets[#widgets + 1] = ui.header("Round " .. game.round .. " is over", "Regroup, then start the next round")
    widgets[#widgets + 1] = ui.actions({ { action = "next_round", label = "Start round " .. (game.round + 1), style = "primary" } })
  else
    widgets[#widgets + 1] = ui.header("Game over", "")
  end

  widgets[#widgets + 1] = map_widget(game, ctx)

  if hiding and ctx.private then
    local priv = ctx.private
    if game.phase == "hiding" or game.phase == "seeking" then
      local stations = {}
      for _, station in ipairs(param(ctx, "stations", {})) do stations[#stations + 1] = { value = station.id, label = station.name } end
      widgets[#widgets + 1] = ui.actions({
        { action = "settle", team = true, label = priv.station and "Change station" or "Pick your station",
          fields = { ui.field.choice("station", "Station", stations) } },
      })
    end
    for _, offer in ipairs(priv.pending or {}) do
      local offered = {}
      for _, entry in ipairs(offer.cards) do
        local card = CARD[entry.card]
        offered[#offered + 1] = { uid = entry.uid, title = card.title, text = card.text, kind = card.kind }
      end
      widgets[#widgets + 1] = ui.hand(offered, nil, "Keep " .. offer.keep)
      widgets[#widgets + 1] = ui.actions({ { action = "keep", team = true, label = "Keep", style = "primary",
        fields = { ui.field.cards("cards", "Cards to keep", offer.keep) } } })
      break
    end
    widgets[#widgets + 1] = ui.hand(hand_cards(priv, game), hand_limit(priv), "Your hand")
  end

  if game.phase == "seeking" and not hiding and ctx.team then
    widgets[#widgets + 1] = ui.actions({
      { action = "ask", label = "Ask a question", needs_location = true, style = "primary",
        fields = { ui.field.choice("question", "Question", question_options(game, ctx)),
                   ui.field.point("landmark", "Landmark (Closer questions only)") } },
      { action = "mark", label = "Mark starting point", needs_location = true },
      { action = "found", label = "We found them", needs_location = true, confirm = "Are the hiders right in front of you?",
        fields = { ui.field.photo("photo", "Photo (optional)") } },
    })
  end

  if #(game.curses or {}) > 0 then
    for i = #game.curses, 1, -1 do
      local curse = game.curses[i]
      if curse.until_at == nil or curse.until_at > ctx.now then
        widgets[#widgets + 1] = ui.card({ title = curse.title, text = curse.text, kind = "curse" })
        if curse.until_at then widgets[#widgets + 1] = ui.timer(curse.title .. " ends", { at = curse.until_at }) end
      end
    end
  end

  widgets[#widgets + 1] = ui.questions(question_items(game, ctx), "Questions")
  widgets[#widgets + 1] = claims.widget(game, ctx, { found = true })
  if #game.results > 0 then widgets[#widgets + 1] = scoreboard(game, ctx) end
  return widgets
end

return G
