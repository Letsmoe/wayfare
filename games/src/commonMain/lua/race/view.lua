-- What a player sees in Race: the clock, the map, what their team can do right now, the board, the
-- hand and everything that is happening to or around their team.

local ui = require("stdlib/ui")
local claims = require("stdlib/claims")
local common = require("race/common")

local view = {}

local CARD = common.CARD
local team_name, zone_name = common.team_name, common.zone_name

------------------------------------------------------------------------------ choices for forms

local function team_options(ctx, except_a, except_b)
  local options = {}
  for _, team in ipairs(ctx.team_order) do
    if team ~= except_a and team ~= except_b then options[#options + 1] = { value = team, label = team_name(ctx, team) } end
  end
  return options
end

local function zone_options(ctx)
  local options = {}
  for _, zone in ipairs(ctx.params.zones) do options[#options + 1] = { value = zone.id, label = zone.name } end
  return options
end

local function board_options(game, ctx, with_none)
  local options = {}
  if with_none then options[#options + 1] = { value = "", label = "(none)" } end
  for _, id in ipairs(game.board) do
    local challenge = common.challenge(ctx, id)
    options[#options + 1] = { value = id, label = challenge and challenge.title or id }
  end
  return options
end

local function card_options()
  local options = {}
  for _, card in ipairs(common.CARDS) do options[#options + 1] = { value = card.id, label = card.title } end
  return options
end

local NOTE_LABELS = { golden_citycat = "The vehicle you are waiting for", bridge_closed = "The bridge" }

-- The form of a card: whom it is played on and what else it needs.
local function card_fields(game, ctx, card)
  local fields = {}
  if card.target == "team" then
    fields[#fields + 1] = ui.field.choice("target", "Play it on", team_options(ctx, ctx.team))
  end
  for _, need in ipairs(card.needs or {}) do
    if need == "zone" then
      fields[#fields + 1] = ui.field.choice("zone", "Zone", zone_options(ctx))
    elseif need == "note" then
      fields[#fields + 1] = ui.field.text("note", NOTE_LABELS[card.id] or "Details")
    elseif need == "kind" then
      fields[#fields + 1] = ui.field.choice("kind", "Card to steal", card_options())
    elseif need == "challenge" then
      fields[#fields + 1] = ui.field.choice("challenge", "Board challenge", board_options(game, ctx, false))
    elseif need == "seconds" then
      fields[#fields + 1] = ui.field.number("seconds", "Seconds you filmed a bird", 1, 300)
    elseif need == "replace" then
      for i = 1, 3 do
        fields[#fields + 1] = ui.field.choice("replace" .. i, "Swap out #" .. i, board_options(game, ctx, true))
      end
    end
  end
  return fields
end

------------------------------------------------------------------------------ the clock and the map

local function header_widgets(game, ctx)
  local widgets = {}
  if game.over then
    local winner = game.winner
    widgets[#widgets + 1] = ui.header("The race is over", winner and (team_name(ctx, winner) .. " wins") or "Nobody wins: it is a tie")
  else
    widgets[#widgets + 1] = ui.header("Race", "Unlock zones, then reach " .. (ctx.params.finish.name or "the finish"))
    widgets[#widgets + 1] = ui.timer("Time left", { at = game.ends_at })
  end
  return widgets
end

local function map_widget(game, ctx)
  local t = ctx.team and game.teams[ctx.team]
  local finish_zone = ctx.params.finish_zone
  local zones, markers = {}, {}
  for _, zone in ipairs(ctx.params.zones) do
    local label, tone = zone.name, "muted"
    if zone.id == finish_zone then
      label = label .. " (finish zone)"
      tone = "warning"
    end
    if t and t.zone == zone.id then
      label = label .. " (you are here)"
      tone = "accent"
    end
    if t and t.unlocked[zone.id] then tone = "success" end
    zones[#zones + 1] = { id = "zone:" .. zone.id, kind = "area", rings = zone.rings, label = label, tone = tone }
  end
  local finish = ctx.params.finish
  zones[#zones + 1] = {
    id = "finish", kind = "circle", center = { lat = finish.lat, lon = finish.lon },
    radius_m = finish.radius_m or 300, label = "Finish: " .. (finish.name or "finish"), tone = "warning",
  }
  markers[#markers + 1] = { lat = finish.lat, lon = finish.lon, label = "Finish: " .. (finish.name or "finish"), tone = "warning" }
  local start = ctx.params.start
  if start then
    markers[#markers + 1] = { lat = start.lat, lon = start.lon, label = "Start: " .. (start.name or "start"), tone = "muted" }
  end
  return ui.map({ zones = zones, markers = markers, players = "team" })
end

------------------------------------------------------------------------------ what the team can do

local function status_widgets(game, ctx, t)
  local widgets = {}
  local zone = common.current_zone(game, ctx.team)
  if zone == nil then
    widgets[#widgets + 1] = ui.text("You are between zones. Grey areas are free to cross.", "muted")
  elseif t.unlocked[zone] then
    widgets[#widgets + 1] = ui.text("You are in " .. zone_name(ctx, zone) .. ", which you unlocked. Move on.", "success")
  else
    widgets[#widgets + 1] = ui.text("You are in " .. zone_name(ctx, zone) .. ". Unlock it to leave: complete a challenge, recycle cards or play an Unlock.", "warning")
  end
  if t.finish_ready then
    widgets[#widgets + 1] = ui.text("You completed a challenge in the finish zone. Get to the finish!", "success")
    widgets[#widgets + 1] = ui.actions({ { action = "arrive", label = "We are at the finish", needs_location = true, style = "primary" } })
  end
  widgets[#widgets + 1] = ui.actions({
    { action = "enter", label = "Report my position", needs_location = true },
  })
  return widgets
end

local function attempt_widgets(game, ctx, t)
  local widgets = {}
  local state = common.attempt_state(game, ctx.team)
  if state == "none" then
    if ctx.now < t.fail_until then
      widgets[#widgets + 1] = ui.text("Your team failed an attempt and has to wait.", "warning")
      widgets[#widgets + 1] = ui.timer("You can attempt again in", { at = t.fail_until })
    end
    return widgets
  end
  local attempt = t.attempt
  local challenge = common.challenge(ctx, attempt.challenge)
  local where = attempt.apprentice and "Apprentice redo" or ("in " .. zone_name(ctx, attempt.zone))
  widgets[#widgets + 1] = ui.card({
    title = "Your challenge: " .. challenge.title,
    text = challenge.text .. " (" .. where .. ")",
    kind = "challenge",
    value = challenge.cards,
  })
  if state == "judging" then
    widgets[#widgets + 1] = ui.text("The other teams are judging your claim.", "muted")
  else
    widgets[#widgets + 1] = ui.actions({
      { action = "complete", label = "We did it", needs_location = true, style = "primary",
        fields = { ui.field.photo("photo", "Photo (optional)") } },
      { action = "bail", label = "Bail (no penalty)", confirm = "Give up this challenge? It only costs time." },
      { action = "fail", label = "We failed",
        confirm = "Failing means waiting " .. (common.fail_wait(ctx) // common.MINUTE) .. " minutes before the next attempt." },
    })
  end
  return widgets
end

-- Why the team cannot start an attempt here, or nil.
local function attempt_reason(game, ctx, t)
  local blocker = common.attempt_blocker(game, ctx, ctx.team)
  if blocker then return blocker end
  local zone = common.current_zone(game, ctx.team)
  if zone == nil then return "You are not in a zone." end
  if t.unlocked[zone] then return "You already unlocked " .. zone_name(ctx, zone) .. ": one challenge per zone." end
  return nil
end

local function board_widgets(game, ctx, t)
  local widgets = {}
  widgets[#widgets + 1] = ui.header("The board", #game.board .. " challenges are open")
  local reason = t and attempt_reason(game, ctx, t)
  if t and reason then widgets[#widgets + 1] = ui.text(reason, "muted") end
  if t and t.may_clear then
    widgets[#widgets + 1] = ui.text("You completed a challenge: you may clear one other challenge from the board.", "success")
    widgets[#widgets + 1] = ui.actions({ { action = "skip_clear", label = "Skip clearing" } })
  end
  for _, id in ipairs(game.board) do
    local challenge = common.challenge(ctx, id)
    widgets[#widgets + 1] = ui.card({ title = challenge.title, text = challenge.text, kind = "challenge", value = challenge.cards })
    local protector = common.protector(game, id, nil)
    if protector then widgets[#widgets + 1] = ui.text("Protected by " .. team_name(ctx, protector), "muted") end
    if t then
      local actions = {}
      if t.forbidden[id] then
        widgets[#widgets + 1] = ui.text("Forbidden Quest: your team cannot attempt this one.", "warning")
      elseif reason == nil then
        actions[#actions + 1] = { action = "attempt", label = "Attempt", needs_location = true, style = "primary", args = { challenge = id } }
      end
      if t.may_clear and not common.protector(game, id, ctx.team) then
        actions[#actions + 1] = { action = "clear", label = "Clear it", args = { challenge = id } }
      end
      local mine = game.protect[ctx.team] == id
      actions[#actions + 1] = {
        action = "protect", label = mine and "Remove protection" or "Protect", args = { challenge = mine and "" or id },
      }
      widgets[#widgets + 1] = ui.actions(actions)
    end
  end
  if t then
    for _, id in ipairs(t.apprentice) do
      local challenge = common.challenge(ctx, id)
      widgets[#widgets + 1] = ui.card({
        title = "Apprentice: " .. challenge.title, text = "You may redo this challenge, in any zone, for its card pulls. " .. challenge.text,
        kind = "challenge", value = challenge.cards,
      })
      if common.attempt_blocker(game, ctx, ctx.team) == nil then
        widgets[#widgets + 1] = ui.actions({
          { action = "attempt", label = "Redo it", needs_location = true, style = "primary", args = { challenge = id, apprentice = true } },
        })
      end
    end
  end
  return widgets
end

local function recycle_widgets(game, ctx, t, priv)
  local zone = common.current_zone(game, ctx.team)
  if zone == nil or t.unlocked[zone] or priv == nil or priv.hand == nil then return {} end
  local cost = common.recycle_cost(ctx)
  if #priv.hand < cost then return {} end
  return {
    ui.actions({
      { action = "recycle", team = true, label = "Recycle " .. cost .. " cards to unlock " .. zone_name(ctx, zone),
        confirm = "Put " .. cost .. " cards in the recycling bin instead of doing a challenge?",
        fields = { ui.field.cards("cards", "Cards to recycle", cost) } },
    }),
  }
end

local function divine_widgets(game, ctx)
  local offer = game.divine[ctx.team]
  if offer == nil then return {} end
  local widgets = { ui.header("Divine Quest", "Swap one of the next challenges onto the board") }
  local actions = {}
  for _, id in ipairs(offer.options) do
    local challenge = common.challenge(ctx, id)
    widgets[#widgets + 1] = ui.card({ title = challenge.title, text = challenge.text, kind = "challenge", value = challenge.cards })
    actions[#actions + 1] = {
      action = "divine", label = "Take: " .. challenge.title, args = { take = id },
      fields = { ui.field.choice("replace", "Swap out", board_options(game, ctx, false)) },
    }
  end
  actions[#actions + 1] = { action = "divine_skip", label = "Keep the board as it is" }
  widgets[#widgets + 1] = ui.actions(actions)
  return widgets
end

------------------------------------------------------------------------------ the hand

-- The uid of a free Curse Reverse in the hand, or nil.
local function reverse_uid(priv)
  if priv == nil or priv.hand == nil then return nil end
  for _, entry in ipairs(priv.hand) do
    if entry.card == "reverse" and not entry.held then return entry.uid end
  end
  return nil
end

local function reverse_labels(ctx, list)
  local options = {}
  for _, item in ipairs(list) do
    options[#options + 1] = { value = item.id, label = CARD[item.entry.card].title .. " from " .. team_name(ctx, item.entry.caster) }
  end
  return options
end

-- The options for what a Curse Reverse does to a curse played on this team.
local function pass_on_options(ctx, entry)
  local options = { { value = "", label = "Cancel it" } }
  for _, team in ipairs(ctx.team_order) do
    if team ~= ctx.team and team ~= entry.caster then
      options[#options + 1] = { value = team, label = "Pass it on to " .. team_name(ctx, team) }
    end
  end
  return options
end

local function hand_widgets(game, ctx, priv)
  local widgets = {}
  if priv == nil or priv.hand == nil then return widgets end
  local limit = common.hand_limit(ctx)
  local over = math.max(0, #priv.hand - limit)
  local offer = priv.pending[1]

  if offer then
    local cards = {}
    local need = #priv.hand + math.min(offer.keep, #offer.cards) - limit
    for _, entry in ipairs(offer.cards) do
      local card = CARD[entry.card]
      local fields = {}
      if need > 0 then fields[#fields + 1] = ui.field.cards("drop", "Cards to discard from your hand (" .. need .. ")", need) end
      cards[#cards + 1] = {
        uid = entry.uid, title = card.title, text = card.text, kind = card.kind,
        actions = { { action = "keep", team = true, label = "Keep this one", style = "primary", args = { cards = { entry.uid } }, fields = fields } },
      }
    end
    local more = #priv.pending > 1 and (" (" .. (#priv.pending - 1) .. " more draws waiting)") or ""
    widgets[#widgets + 1] = ui.hand(cards, nil, "Keep " .. offer.keep .. " of " .. #offer.cards .. ": " .. offer.title .. more)
  end

  if over > 0 then
    widgets[#widgets + 1] = ui.text("Your hand is over the limit of " .. limit .. ". Discard " .. over .. " card" .. (over == 1 and "" or "s") .. " before you play or recycle.", "warning")
  end

  local reversible = common.reversible(game, ctx.team)
  local cards = {}
  for _, entry in ipairs(priv.hand) do
    local card = CARD[entry.card]
    local actions = {}
    local text = card.text
    if entry.held then
      text = text .. " (being played...)"
    else
      if over == 0 then
        if card.effect == "reverse" then
          if #reversible > 0 then
            actions[#actions + 1] = {
              action = "use", team = true, label = "Play", args = { uid = entry.uid },
              fields = {
                ui.field.choice("incoming", "Answer which curse", reverse_labels(ctx, reversible)),
                ui.field.choice("to", "What it does", pass_on_options(ctx, reversible[1].entry)),
              },
            }
          end
        else
          actions[#actions + 1] = { action = "use", team = true, label = "Play", args = { uid = entry.uid }, fields = card_fields(game, ctx, card) }
        end
      end
      actions[#actions + 1] = { action = "discard", team = true, label = "Discard", args = { cards = { entry.uid } } }
    end
    cards[#cards + 1] = { uid = entry.uid, title = card.title, text = text, kind = card.kind, actions = actions }
  end
  widgets[#widgets + 1] = ui.hand(cards, limit, "Your hand")
  return widgets
end

------------------------------------------------------------------------------ curses and effects

local function incoming_widgets(game, ctx, priv)
  local widgets = {}
  local free = reverse_uid(priv)
  for _, id in ipairs(wayfare.keys(game.incoming)) do
    local entry = game.incoming[id]
    local card = CARD[entry.card]
    local caster = team_name(ctx, entry.caster)
    local on_me = entry.target == ctx.team or (entry.all and entry.caster ~= ctx.team)
    if entry.status == "pending" and on_me then
      widgets[#widgets + 1] = ui.card({ title = card.title .. " is coming", text = caster .. " played it on you. " .. card.text, kind = "curse" })
      widgets[#widgets + 1] = ui.timer("It takes effect in", { at = entry.resolve_at })
      if free then
        local fields = {}
        if not entry.all then fields[1] = ui.field.choice("to", "What it does", pass_on_options(ctx, entry)) end
        widgets[#widgets + 1] = ui.actions({
          { action = "use", team = true, label = "Play Curse Reverse", style = "primary", args = { uid = free, incoming = id }, fields = fields },
        })
      end
    elseif entry.status == "pending" and entry.caster == ctx.team then
      local on = entry.all and "the other teams" or team_name(ctx, entry.target)
      widgets[#widgets + 1] = ui.text("Your " .. card.title .. " on " .. on .. " takes effect soon unless it is answered.", "muted")
      widgets[#widgets + 1] = ui.timer("It takes effect in", { at = entry.resolve_at })
    elseif entry.status == "reversed" and entry.caster == ctx.team then
      widgets[#widgets + 1] = ui.card({
        title = "Your " .. card.title .. " was answered",
        text = team_name(ctx, entry.reversed_by) .. " played Curse Reverse on it. Answer with your own Curse Reverse and it goes through.",
        kind = "curse",
      })
      widgets[#widgets + 1] = ui.timer("Your answer is due in", { at = entry.counter_until })
      if free then
        widgets[#widgets + 1] = ui.actions({
          { action = "use", team = true, label = "Play Curse Reverse", style = "primary", args = { uid = free, incoming = id } },
        })
      end
    elseif entry.status == "reversed" and entry.reversed_by == ctx.team then
      widgets[#widgets + 1] = ui.text("Your Curse Reverse waits for " .. caster .. "'s answer.", "muted")
      widgets[#widgets + 1] = ui.timer("It is settled in", { at = entry.counter_until })
    end
  end
  return widgets
end

local function effect_widgets(game, ctx)
  local widgets = {}
  local team = ctx.team
  for _, id in ipairs(wayfare.keys(game.effects)) do
    local effect = game.effects[id]
    local card = CARD[effect.card]
    local mine = effect.caster == team
    local on_me = effect.target == team or (effect.all and effect.caster ~= team)
    local live = effect.until_at == nil or effect.until_at > ctx.now
    if effect.kind == "honour" and live and (mine or on_me) then
      local cling = effect.zone and card.id == "clingy_lover"
      if not cling or common.current_zone(game, effect.caster) == effect.zone then
        local who = mine and ("You played this on " .. team_name(ctx, effect.target) .. ". ") or (team_name(ctx, effect.caster) .. " played this on you. ")
        local detail = effect.detail and (effect.detail .. ". ") or ""
        widgets[#widgets + 1] = ui.card({ title = card.title, text = who .. detail .. card.text, kind = "curse" })
        if effect.until_at then
          widgets[#widgets + 1] = ui.timer(card.title .. " ends in", { at = effect.until_at })
        else
          widgets[#widgets + 1] = ui.actions({ { action = "effect_done", label = "This is over", args = { effect = id } } })
        end
      end
    elseif effect.kind == "bird" and on_me then
      widgets[#widgets + 1] = ui.card({
        title = "Bird Guide",
        text = team_name(ctx, effect.caster) .. " filmed a bird for " .. effect.seconds .. " seconds. Film a bird for at least that long before you start your next challenge. Unlimited attempts.",
        kind = "curse",
      })
      widgets[#widgets + 1] = ui.actions({ { action = "bird_done", label = "We filmed our bird", style = "primary" } })
    elseif effect.kind == "thumb" and (on_me or mine) then
      widgets[#widgets + 1] = ui.card({
        title = "Thumb War",
        text = mine and "Your Thumb War is on. The other teams cannot travel or start a challenge until someone guesses right."
          or (team_name(ctx, effect.caster) .. " played a Thumb War on you. " .. card.text),
        kind = "curse",
      })
      widgets[#widgets + 1] = ui.actions({ { action = "thumb_war_done", label = "Someone guessed right", args = { effect = id } } })
    elseif effect.kind == "bounty" and mine then
      local claim = effect.claim and game.claims and game.claims[effect.claim]
      local judging = claim and (claim.status == "open" or claim.status == "disputed")
      widgets[#widgets + 1] = ui.card({
        title = "Bounty Hunter",
        text = "Photograph a player of " .. team_name(ctx, effect.target) .. ": take their whole hand and unlock your current zone.",
        kind = "curse",
      })
      if judging then
        widgets[#widgets + 1] = ui.text("The other teams are judging your photo.", "muted")
      else
        widgets[#widgets + 1] = ui.actions({
          { action = "bounty_claim", label = "Send the photo", style = "primary", args = { effect = id },
            fields = { ui.field.photo("photo", "Photo of a player") } },
        })
      end
    elseif effect.kind == "mirror" and (mine or on_me) then
      widgets[#widgets + 1] = ui.text(
        mine and ("Magic Mirror: the next zone " .. team_name(ctx, effect.target) .. " unlocks is yours too.")
          or ("Magic Mirror: the next zone you unlock is unlocked for " .. team_name(ctx, effect.caster) .. " too, and they get its reward."),
        mine and "muted" or "warning")
    elseif effect.kind == "funnel" and (mine or on_me) then
      widgets[#widgets + 1] = ui.text(
        mine and ("Hidden Funnel: the next reward of " .. team_name(ctx, effect.target) .. " is yours.")
          or ("Hidden Funnel: your next challenge reward goes to " .. team_name(ctx, effect.caster) .. "."),
        mine and "muted" or "warning")
    elseif effect.kind == "apprentice" and (mine or on_me) then
      widgets[#widgets + 1] = ui.text(
        mine and ("Apprentice: you may redo the next challenge " .. team_name(ctx, effect.target) .. " completes.")
          or ("Apprentice: " .. team_name(ctx, effect.caster) .. " may redo the next challenge you complete."),
        mine and "muted" or "warning")
    elseif effect.kind == "forbid" and on_me then
      local challenge = common.challenge(ctx, effect.challenge)
      widgets[#widgets + 1] = ui.text("Forbidden Quest: you cannot attempt \"" .. (challenge and challenge.title or "?") .. "\".", "warning")
    end
  end
  if game.teams[team].double then
    widgets[#widgets + 1] = ui.text("Double is armed: your next accepted challenge pays twice if its zone ends in a vowel.", "success")
  end
  return widgets
end

------------------------------------------------------------------------------ the scoreboard

local function scoreboard_widget(game, ctx)
  local rows = {}
  for index, team in ipairs(ctx.team_order) do
    local names = {}
    for _, zone in ipairs(ctx.params.zones) do
      if game.teams[team].unlocked[zone.id] then names[#names + 1] = zone.name end
    end
    local zone = common.current_zone(game, team)
    local detail = "now: " .. (zone and zone_name(ctx, zone) or "between zones")
    if #names > 0 then detail = detail .. "; unlocked: " .. table.concat(names, ", ") end
    if game.teams[team].finish_ready then detail = detail .. "; heading for the finish" end
    rows[#rows + 1] = { team = team, score = common.unlocked_count(game, team), detail = detail, order = index }
  end
  table.sort(rows, function(a, b)
    if a.score ~= b.score then return a.score > b.score end
    return a.order < b.order
  end)
  return ui.scoreboard(rows, "points", "Zones unlocked")
end

------------------------------------------------------------------------------ the whole screen

function view.build(game, ctx)
  local widgets = {}
  local function add(list)
    for _, widget in ipairs(list) do widgets[#widgets + 1] = widget end
  end
  local t = ctx.team and game.teams[ctx.team]
  local priv = ctx.private

  add(header_widgets(game, ctx))
  widgets[#widgets + 1] = map_widget(game, ctx)
  if t and not game.over then
    add(status_widgets(game, ctx, t))
    add(attempt_widgets(game, ctx, t))
    add(divine_widgets(game, ctx))
    add(incoming_widgets(game, ctx, priv))
    add(effect_widgets(game, ctx))
    add(hand_widgets(game, ctx, priv))
    add(recycle_widgets(game, ctx, t, priv))
    add(board_widgets(game, ctx, t))
  elseif not game.over then
    add(board_widgets(game, ctx, nil))
  end
  widgets[#widgets + 1] = scoreboard_widget(game, ctx)
  widgets[#widgets + 1] = claims.widget(game, ctx, { challenge = true, bounty = true })
  return widgets
end

return view
