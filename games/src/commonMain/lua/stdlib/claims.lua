-- Claims: anything that needs human judgment ("we found them", "we did the challenge") goes
-- through one flow. A team makes a claim, optionally with a photo; the other teams accept it or
-- dispute it.
--
--   open      -> every other team accepts        -> accepted
--             -> nobody objects within the window -> accepted
--             -> a player of another team disputes -> disputed
--   disputed  -> the players outside the claiming team vote; when all have voted, or the vote
--                window ends, the majority of cast votes decides (a tie keeps the claim, unless
--                the game installs claims with tie = "reject")
--   open or disputed -> the claiming team withdraws -> withdrawn
--
-- Usage in a game:
--   claims.install(G, { resolved = { found = function(game, claim, accepted, ctx) ... end } })
--   claims.open(game, ctx, { kind = "found", text = "We found them at the fountain" })
-- Claims live in game.claims, keyed by the id of the event that opened them. A photo is not
-- copied into the state (it would make every snapshot large): the claim records that the opening
-- event carried one, and the app shows it from the log.

local ui = require("stdlib/ui")

local claims = {}

local DEFAULT_WINDOW = 10 * 60 * 1000
local DEFAULT_VOTE_WINDOW = 10 * 60 * 1000

local options -- set by install

local function judging_teams(ctx, claim)
  local teams = {}
  for _, team in ipairs(ctx.team_order) do
    if team ~= claim.team then teams[#teams + 1] = team end
  end
  return teams
end

local function voters(ctx, claim)
  local list = {}
  for player, record in pairs(ctx.players) do
    if record.team ~= claim.team then list[#list + 1] = player end
  end
  return list
end

local function resolve(game, claim, accepted, ctx)
  claim.status = accepted and "accepted" or "rejected"
  claim.resolved_at = ctx.now
  ctx.notify({
    title = accepted and "Claim accepted" or "Claim rejected",
    text = claim.text,
    kind = accepted and "success" or "danger",
  })
  local handler = options.resolved and options.resolved[claim.kind]
  if handler then handler(game, claim, accepted, ctx) end
end

local function count_votes(game, claim, ctx)
  local yes, no = 0, 0
  for _, vote in pairs(claim.votes) do
    if vote then yes = yes + 1 else no = no + 1 end
  end
  if yes > no then return true end
  if no > yes then return false end
  return options.tie ~= "reject"
end

local function find(game, ctx)
  local claim = game.claims and game.claims[ctx.args.claim]
  if claim == nil then ctx.reject("there is no such claim") end
  return claim
end

-- Opens a claim for the acting player's team. Returns the claim.
function claims.open(game, ctx, spec)
  game.claims = game.claims or {}
  local id = ctx.event.id
  local window = spec.window or options.window or DEFAULT_WINDOW
  local claim = {
    id = id,
    kind = spec.kind,
    team = spec.team or ctx.team,
    by = ctx.author,
    text = spec.text,
    data = spec.data,
    has_photo = ctx.args.photo ~= nil,
    loc = ctx.loc,
    opened_at = ctx.now,
    deadline = ctx.now + window,
    status = "open",
    accepts = {},
    votes = {},
  }
  game.claims[id] = claim
  ctx.timer.start("claims:window", window, { claim = id })
  ctx.notify({ title = "New claim", text = claim.text, kind = "claim" })
  return claim
end

-- Claims of this kind that are not resolved yet.
function claims.pending(game, kind)
  local list = {}
  for _, claim in pairs(game.claims or {}) do
    if (kind == nil or claim.kind == kind) and (claim.status == "open" or claim.status == "disputed") then
      list[#list + 1] = claim
    end
  end
  return list
end

-- Adds the claim actions and timers to a game. `opts.resolved[kind]` is called once per claim.
function claims.install(G, opts)
  options = opts or {}

  G.actions.claim_accept = function(game, ctx)
    local claim = find(game, ctx)
    if claim.status ~= "open" then ctx.reject("this claim is no longer open") end
    if ctx.team == claim.team then ctx.reject("you cannot accept your own team's claim") end
    claim.accepts[ctx.team] = true
    for _, team in ipairs(judging_teams(ctx, claim)) do
      if not claim.accepts[team] then return end
    end
    resolve(game, claim, true, ctx)
  end

  G.actions.claim_dispute = function(game, ctx)
    local claim = find(game, ctx)
    if claim.status ~= "open" then ctx.reject("only open claims can be disputed") end
    if ctx.team == claim.team then ctx.reject("you cannot dispute your own team's claim") end
    claim.status = "disputed"
    claim.disputed_by = ctx.author
    claim.deadline = ctx.now + (options.vote_window or DEFAULT_VOTE_WINDOW)
    ctx.timer.start("claims:vote", options.vote_window or DEFAULT_VOTE_WINDOW, { claim = claim.id })
    ctx.notify({ title = "Claim disputed", text = claim.text .. " — everyone else votes", kind = "warning" })
  end

  G.actions.claim_vote = function(game, ctx)
    local claim = find(game, ctx)
    if claim.status ~= "disputed" then ctx.reject("there is no vote on this claim") end
    if ctx.team == claim.team then ctx.reject("the claiming team does not vote") end
    if type(ctx.args.accept) ~= "boolean" then ctx.reject("a vote is accept = true or false") end
    claim.votes[ctx.author] = ctx.args.accept
    for _, player in ipairs(voters(ctx, claim)) do
      if claim.votes[player] == nil then return end
    end
    resolve(game, claim, count_votes(game, claim, ctx), ctx)
  end

  G.actions.claim_withdraw = function(game, ctx)
    local claim = find(game, ctx)
    if claim.team ~= ctx.team then ctx.reject("only the claiming team can withdraw") end
    if claim.status ~= "open" and claim.status ~= "disputed" then ctx.reject("this claim is already resolved") end
    claim.status = "withdrawn"
    claim.resolved_at = ctx.now
  end

  G.on_timer["claims:window"] = function(game, ctx)
    local claim = game.claims[ctx.timer_data.claim]
    if claim and claim.status == "open" then resolve(game, claim, true, ctx) end
  end

  G.on_timer["claims:vote"] = function(game, ctx)
    local claim = game.claims[ctx.timer_data.claim]
    if claim and claim.status == "disputed" then resolve(game, claim, count_votes(game, claim, ctx), ctx) end
  end
end

-- The claims widget for one viewer: pending claims with what this viewer may do about them.
function claims.widget(game, ctx, kinds)
  local items = {}
  for _, claim in pairs(game.claims or {}) do
    if kinds == nil or kinds[claim.kind] then
      local judge = ctx.team ~= nil and ctx.team ~= claim.team
      items[#items + 1] = {
        id = claim.id,
        kind = claim.kind,
        team = claim.team,
        by = claim.by,
        text = claim.text,
        status = claim.status,
        deadline = claim.deadline,
        has_photo = claim.has_photo,
        photo_event = claim.has_photo and claim.id or nil,
        can_accept = judge and claim.status == "open" and not claim.accepts[ctx.team],
        can_dispute = judge and claim.status == "open",
        can_vote = judge and claim.status == "disputed" and claim.votes[ctx.me] == nil,
        can_withdraw = ctx.team == claim.team and (claim.status == "open" or claim.status == "disputed"),
      }
    end
  end
  -- Newest deadline first; the id breaks ties so the order is the same on every phone.
  table.sort(items, function(a, b)
    if a.deadline ~= b.deadline then return a.deadline > b.deadline end
    return a.id < b.id
  end)
  return ui.claims(items)
end

return claims
