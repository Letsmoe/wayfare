-- The engine's half of the rules runtime. Loaded once into every Lua state before any game code,
-- with the full global environment; game code later runs in the sandbox built here.
--
-- It defines the protocol the Kotlin engine calls (the `__wayfare` table at the end), keeps the
-- game state, runs handlers, and enforces what makes the state identical on every device:
-- sorted `pairs`, seeded randomness, no wall clock, no floats in state (the C encoder refuses them),
-- and read-only views where a handler must not write.
--
-- State layout (everything that is snapshotted, hashed and replayed):
--   state.public.engine   lobby, players, teams, timers, feed: owned by this prelude
--   state.public.game     owned by the game script; public handlers receive it
--   state.private[team]   { data = ..., feed = ... } for the team(s) this device belongs to

local next, type, error, select, tostring, tonumber = next, type, error, select, tostring, tonumber
local setmetatable, getmetatable, rawget, rawset, rawequal, rawlen = setmetatable, getmetatable, rawget, rawset, rawequal, rawlen
local ipairs, assert, load = ipairs, assert, load
local math_type, math_maxinteger = math.type, math.maxinteger
local sort, concat, unpack = table.sort, table.concat, table.unpack
local string_rep, string_format, string_find, string_sub = string.rep, string.format, string.find, string.sub

local REJECT_MARKER = "wayfare:reject:"
local MAX_STRING = 1000000

---------------------------------------------------------------------------- deterministic basics

-- Integers before strings; strings by bytes (lua_all.c makes `<` on strings compare bytes).
local function key_less(a, b)
  local a_int, b_int = math_type(a) == "integer", math_type(b) == "integer"
  if a_int ~= b_int then return a_int end
  return a < b
end

-- Read-only proxies: proxy -> real table. Reset after every call from the host, so proxies never
-- outlive the call that made them.
local proxy_target = {}
local readonly

local readonly_mt = {
  __index = function(proxy, key)
    local value = proxy_target[proxy][key]
    if type(value) == "table" then return readonly(value) end
    return value
  end,
  __newindex = function()
    error("this table is read-only here", 2)
  end,
  __len = function(proxy)
    return #proxy_target[proxy]
  end,
}

readonly = function(t)
  if t == nil or proxy_target[t] then return t end
  local proxy = setmetatable({}, readonly_mt)
  proxy_target[proxy] = t
  return proxy
end

local function sorted_keys(t)
  local keys = {}
  for key in next, t do
    if type(key) ~= "string" and math_type(key) ~= "integer" then
      error("pairs: game tables may only have string and integer keys (found a " .. type(key) .. " key)", 3)
    end
    keys[#keys + 1] = key
  end
  sort(keys, key_less)
  return keys
end

-- Replaces `pairs`: iterates keys in sorted order, so the order is the same on every device.
local function sorted_pairs(t)
  local target = proxy_target[t]
  local source = target or t
  if type(source) ~= "table" then
    error("bad argument #1 to 'pairs' (table expected, got " .. type(t) .. ")", 2)
  end
  local keys = sorted_keys(source)
  local i = 0
  return function()
    i = i + 1
    local key = keys[i]
    if key == nil then return nil end
    local value = source[key]
    if target and type(value) == "table" then value = readonly(value) end
    return key, value
  end
end

local function deep_copy(value)
  local source = proxy_target[value] or value
  if type(source) ~= "table" then return source end
  local copy = {}
  for key, item in next, source do copy[key] = deep_copy(item) end
  return copy
end

local function reject(reason)
  error(REJECT_MARKER .. tostring(reason or "not allowed"), 0)
end

-- xoshiro256** seeded through splitmix64: integer-only, so it is the same on every device.
local function new_rng(seed)
  local function splitmix(x)
    x = x + 0x9E3779B97F4A7C15
    local z = x
    z = (z ~ (z >> 30)) * 0xBF58476D1CE4E5B9
    z = (z ~ (z >> 27)) * 0x94D049BB133111EB
    return x, z ~ (z >> 31)
  end
  local s0, s1, s2, s3
  local x = seed or 0
  x, s0 = splitmix(x)
  x, s1 = splitmix(x)
  x, s2 = splitmix(x)
  x, s3 = splitmix(x)
  local function rotl(v, k) return (v << k) | (v >> (64 - k)) end
  local function next_bits()
    local result = rotl(s1 * 5, 7) * 9
    local t = s1 << 17
    s2 = s2 ~ s0
    s3 = s3 ~ s1
    s1 = s1 ~ s2
    s0 = s0 ~ s3
    s2 = s2 ~ t
    s3 = rotl(s3, 45)
    return result
  end

  local rng = {}
  -- An integer in [low, high], without modulo bias.
  function rng.int(low, high)
    if high == nil then low, high = 1, low end
    assert(math_type(low) == "integer" and math_type(high) == "integer" and high >= low, "rng.int needs integers low <= high")
    local range = high - low + 1
    assert(range > 0, "rng.int range too large")
    local bound = (math_maxinteger // range) * range
    local v
    repeat v = next_bits() >> 1 until v < bound
    return low + v % range
  end
  -- True with probability numerator/denominator.
  function rng.chance(numerator, denominator)
    return rng.int(1, denominator) <= numerator
  end
  -- A random element of a sequence.
  function rng.pick(list)
    local n = #list
    if n == 0 then return nil end
    return list[rng.int(1, n)]
  end
  -- Shuffles a sequence in place and returns it.
  function rng.shuffle(list)
    for i = #list, 2, -1 do
      local j = rng.int(1, i)
      list[i], list[j] = list[j], list[i]
    end
    return list
  end
  return rng
end

-- Integer square root (floor), so geometry needs no floating point.
local function isqrt(n)
  assert(math_type(n) == "integer" and n >= 0, "isqrt needs a non-negative integer")
  if n < 2 then return n end
  local x = n
  local y = (x + 1) // 2
  while y < x do
    x = y
    y = (x + n // x) // 2
  end
  return x
end

---------------------------------------------------------------------------- the sandbox

local safe_string = {}
for name, fn in next, string do safe_string[name] = fn end
safe_string.dump = nil
safe_string.pack, safe_string.unpack, safe_string.packsize = nil, nil, nil -- native sizes and floats

function safe_string.rep(s, n, sep)
  local total = #s * n + (sep and #sep * (n - 1) or 0)
  if total > MAX_STRING then error("string.rep result too long", 2) end
  return string_rep(s, n, sep)
end

-- Only conversions whose output is the same everywhere; floats go through wayfare helpers.
function safe_string.format(fmt, ...)
  local position = 1
  while true do
    local start, finish, spec = string_find(fmt, "%%[-+ #0]*%d*%.?%d*(.)", position)
    if not start then break end
    if spec ~= "%" and not string_find("dicsqxXou", spec, 1, true) then
      error("string.format: '%" .. spec .. "' is not available in games; format integers instead", 2)
    end
    position = finish + 1
  end
  return string_format(fmt, ...)
end

-- Method calls on strings ("x"):rep(...) go through the string metatable; point it at the safe table.
getmetatable("").__index = safe_string

local safe_math = {
  abs = math.abs, ceil = math.ceil, floor = math.floor, max = math.max, min = math.min,
  fmod = math.fmod, tointeger = math.tointeger, type = math.type, ult = math.ult,
  maxinteger = math.maxinteger, mininteger = math.mininteger, isqrt = isqrt,
}

local safe_table = {
  concat = table.concat, insert = table.insert, remove = table.remove, move = table.move,
  sort = table.sort, unpack = table.unpack, pack = table.pack,
}

local safe_utf8 = {}
for name, fn in next, utf8 do safe_utf8[name] = fn end

local function safe_setmetatable(t, mt)
  if mt ~= nil and (rawget(mt, "__gc") ~= nil or rawget(mt, "__mode") ~= nil) then
    error("__gc and __mode depend on garbage collection and are not available in games", 2)
  end
  return setmetatable(t, mt)
end

local function safe_tostring(value)
  local kind = type(value)
  if kind == "table" or kind == "function" or kind == "userdata" or kind == "thread" then
    return kind -- the default includes a memory address, which differs per device
  end
  return tostring(value)
end

local debug_log = {}
local function log(...)
  local parts = {}
  for i = 1, select("#", ...) do parts[i] = safe_tostring((select(i, ...))) end
  debug_log[#debug_log + 1] = concat(parts, " ")
  if #debug_log > 200 then table.remove(debug_log, 1) end
end

local env = {
  assert = assert, error = error, ipairs = ipairs, pairs = sorted_pairs, select = select,
  tonumber = tonumber, tostring = safe_tostring, type = type, rawequal = rawequal,
  rawget = rawget, rawset = rawset, rawlen = rawlen, setmetatable = safe_setmetatable,
  getmetatable = getmetatable, print = log,
  string = safe_string, table = safe_table, math = safe_math, utf8 = safe_utf8,
}
env._G = env

---------------------------------------------------------------------------- modules and the game

local module_sources = {}
local loaded = {}
local LOADING = {}

function env.require(name)
  local module = loaded[name]
  if module == LOADING then error("module '" .. name .. "' requires itself", 2) end
  if module ~= nil then return module end
  local source = module_sources[name]
  if source == nil then error("no module named '" .. tostring(name) .. "'", 2) end
  local chunk, message = load(source, "=" .. name, "t", env)
  if not chunk then error(message, 0) end
  loaded[name] = LOADING
  module = chunk(name)
  if module == nil then module = true end
  loaded[name] = module
  return module
end

local G             -- the game table returned by the main module
local params        -- the game's parameters, read-only for scripts
local me            -- the player this device belongs to
local state         -- see the header
local last          -- the public occurrence (event or timer) that ran last, for private reactions

local wayfare = { readonly = readonly, copy = deep_copy, reject = reject, isqrt = isqrt }

-- The keys of a table in the order `pairs` uses.
function wayfare.keys(t)
  return sorted_keys(proxy_target[t] or t)
end

-- The number of entries in a table, array and fields together.
function wayfare.count(t)
  local n = 0
  for _ in next, proxy_target[t] or t do n = n + 1 end
  return n
end
env.wayfare = wayfare

-- Declares a game. Scripts fill in the returned table:
--   G.setup(game, ctx)                       when the game starts
--   G.actions.<name> = fn(game, ctx) or { apply = fn, needs_location = true }
--   G.on_timer.<name> = fn(game, ctx)
--   G.private.setup(priv, ctx) / G.private.actions.<name> / G.private.on.<action> / G.private.on_timer.<name>
--   G.view(game, me, ctx) -> widgets;  G.share_location(game, me, ctx) -> policy
--   G.private.automate(priv, ctx) -> actions this device publishes on its own
function wayfare.game(meta)
  assert(type(meta) == "table" and type(meta.id) == "string", "wayfare.game needs a table with an id")
  return {
    meta = meta,
    actions = {},
    on_timer = {},
    private = { actions = {}, on = {}, on_timer = {} },
  }
end

---------------------------------------------------------------------------- state helpers

local function engine() return state.public.engine end

local function team_of(player)
  local record = engine().players[player]
  return record and record.team
end

-- This device's team's private state; created on first use only when `create` is true, so that
-- queries never change the state.
local function my_private(create)
  local team = team_of(me)
  if team == nil then return nil, nil end
  local private = state.private[team]
  if private == nil and create then
    private = { data = {}, feed = {} }
    state.private[team] = private
  end
  return private, team
end

local function insert_timer(timers, timer)
  local i = #timers
  while i >= 1 and (timers[i].at > timer.at or (timers[i].at == timer.at and timers[i].seq > timer.seq)) do
    timers[i + 1] = timers[i]
    i = i - 1
  end
  timers[i + 1] = timer
end

local function feed_writer(feed, occurrence_id)
  local count = 0
  return function(entry)
    assert(type(entry) == "table" and type(entry.text) == "string", "notify needs { text = ... }")
    count = count + 1
    feed[#feed + 1] = {
      id = occurrence_id .. "#" .. count,
      time = entry.time,
      to = entry.to or "all",
      text = entry.text,
      title = entry.title,
      kind = entry.kind or "info",
    }
  end
end

local function new_ctx(now, occurrence_id, seed)
  local e = engine()
  local notify = feed_writer(e.feed, occurrence_id)
  local ctx = {
    now = now,
    params = readonly(params),
    players = readonly(e.players),
    teams = readonly(e.teams),
    team_order = readonly(e.team_order),
    started_at = e.started_at,
    rng = new_rng(seed),
    reject = reject,
    log = log,
  }
  function ctx.notify(entry)
    entry.time = entry.time or now
    notify(entry)
  end
  ctx.timer = {}
  -- Starts a timer that fires `delay` milliseconds from now and calls G.on_timer[name].
  function ctx.timer.start(name, delay, data)
    assert(type(name) == "string", "timer name must be a string")
    assert(math_type(delay) == "integer" and delay >= 0, "timer delay must be a non-negative integer (ms)")
    e.timer_seq = e.timer_seq + 1
    insert_timer(e.timers, { at = now + delay, seq = e.timer_seq, name = name, data = data })
  end
  -- Cancels every pending timer with this name.
  function ctx.timer.cancel(name)
    local kept = {}
    for _, timer in ipairs(e.timers) do
      if timer.name ~= name then kept[#kept + 1] = timer end
    end
    e.timers = kept
  end
  -- When the first pending timer with this name fires, or nil.
  function ctx.timer.at(name)
    for _, timer in ipairs(e.timers) do
      if timer.name == name then return timer.at end
    end
    return nil
  end
  function ctx.finish(result)
    e.phase = "finished"
    e.finished_at = now
    e.result = result
  end
  function ctx.team_of(player) return team_of(player) end
  return ctx
end

-- What view and automate see: facts only, nothing that writes.
local function read_ctx(now)
  local e = engine()
  return {
    now = now,
    params = readonly(params),
    players = readonly(e.players),
    teams = readonly(e.teams),
    team_order = readonly(e.team_order),
    started_at = e.started_at,
    timer = { at = function(name)
      for _, timer in ipairs(e.timers) do
        if timer.name == name then return timer.at end
      end
      return nil
    end },
    team_of = team_of,
    log = log,
  }
end

local function event_ctx(event, seed)
  local ctx = new_ctx(event.time, event.id, seed)
  ctx.event = readonly(event)
  ctx.author = event.author
  ctx.team = team_of(event.author)
  ctx.args = event.body.args or {}
  ctx.loc = event.loc
  return ctx
end

local function call_handler(handler, ...)
  if handler == nil then return end
  if type(handler) == "table" then handler = handler.apply end
  handler(...)
end

---------------------------------------------------------------------------- lobby

local lobby = {}

function lobby.create(event)
  local e = engine()
  if e.phase ~= "new" then reject("the game already exists") end
  e.phase = "lobby"
  e.creator = event.author
  e.created_at = event.time
  for _, team in ipairs(event.body.teams or {}) do
    assert(type(team.id) == "string" and type(team.name) == "string", "teams need an id and a name")
    e.teams[team.id] = { id = team.id, name = team.name, color = team.color }
    e.team_order[#e.team_order + 1] = team.id
  end
end

function lobby.join(event)
  local e = engine()
  if e.phase ~= "lobby" and not e.players[event.author] then reject("the game has already started") end
  local name = event.body.name
  if type(name) ~= "string" or #name == 0 or #name > 40 then reject("a name needs 1 to 40 characters") end
  local record = e.players[event.author] or { joined_at = event.time }
  record.name = name
  e.players[event.author] = record
end

function lobby.pick_team(event)
  local e = engine()
  if e.phase ~= "lobby" then reject("teams are fixed once the game starts") end
  local player = event.body.player or event.author
  local team = event.body.team
  if not e.players[player] then reject("that player has not joined") end
  if team ~= nil and not e.teams[team] then reject("there is no such team") end
  e.players[player].team = team
end

function lobby.set_teams(event)
  local e = engine()
  if e.phase ~= "lobby" then reject("teams are fixed once the game starts") end
  local teams, order = {}, {}
  for _, team in ipairs(event.body.teams or {}) do
    if type(team.id) ~= "string" or type(team.name) ~= "string" then reject("teams need an id and a name") end
    teams[team.id] = { id = team.id, name = team.name, color = team.color }
    order[#order + 1] = team.id
  end
  e.teams, e.team_order = teams, order
  for _, record in pairs(e.players) do
    if record.team and not teams[record.team] then record.team = nil end
  end
end

function lobby.start(event, seed)
  local e = engine()
  if e.phase ~= "lobby" then reject("the game is not in the lobby") end
  local limits = G.meta.teams or {}
  local used = {}
  local used_count = 0
  for _, record in sorted_pairs(e.players) do
    if record.team == nil then reject((record.name or "someone") .. " has no team yet") end
    if not used[record.team] then used[record.team] = true; used_count = used_count + 1 end
  end
  if used_count < (limits.min or 1) then reject("at least " .. (limits.min or 1) .. " teams need players") end
  if limits.max and used_count > limits.max then reject("at most " .. limits.max .. " teams can play") end
  -- Teams without players drop out, so the game only sees teams that play.
  local order = {}
  for _, id in ipairs(e.team_order) do
    if used[id] then order[#order + 1] = id else e.teams[id] = nil end
  end
  e.team_order = order
  e.phase = "running"
  e.started_at = event.time
  local ctx = event_ctx(event, seed)
  call_handler(G.setup, state.public.game, ctx)
end

---------------------------------------------------------------------------- the protocol

local host = {}

function host.init(arg)
  local definition = arg.definition
  module_sources = definition.modules
  params = definition.params or {}
  me = arg.me
  state = {
    public = {
      engine = {
        phase = "new", players = {}, teams = {}, team_order = {},
        timers = {}, timer_seq = 0, feed = {},
      },
      game = {},
    },
    private = {},
  }
  G = env.require(definition.main)
  assert(type(G) == "table" and type(G.meta) == "table", "the main module must return wayfare.game{...}")
  -- From now on globals are read-only: mutable data outside the game table would not be part of
  -- snapshots, and replays would diverge.
  local globals = {}
  for name, value in next, env do globals[name] = value end
  for name in next, globals do env[name] = nil end
  setmetatable(env, {
    __index = globals,
    __newindex = function(_, name)
      error("games cannot set globals (tried to set '" .. tostring(name) .. "'); keep state in the game table", 2)
    end,
  })
  return { id = G.meta.id, name = G.meta.name }
end

function host.apply_public(arg)
  local event, seed = arg.event, arg.seed
  last = { kind = "event", event = event }
  local lobby_handler = lobby[event.type]
  if lobby_handler then
    lobby_handler(event, seed)
    return true
  end
  if event.type ~= "action" then return true end -- transport-level events (key grants) are not rules
  local e = engine()
  if e.phase ~= "running" then reject("the game is not running") end
  if not e.players[event.author] then reject("only players can act") end
  local name = event.body.name
  local spec = G.actions[name]
  if spec == nil then reject("unknown action '" .. tostring(name) .. "'") end
  if type(spec) == "table" and spec.needs_location and event.loc == nil then
    reject("this action needs your location")
  end
  call_handler(spec, state.public.game, event_ctx(event, seed))
  return true
end

local function private_ctx(now, occurrence_id, seed, private, team)
  local ctx = new_ctx(now, occurrence_id, seed)
  ctx.team = team -- the team whose private state this is: this device's team
  ctx.me = me
  ctx.game = readonly(state.public.game)
  ctx.timer = { at = ctx.timer.at }
  ctx.finish = nil
  ctx.notify = (function()
    local write = feed_writer(private.feed, occurrence_id)
    return function(entry)
      entry.time = entry.time or now
      write(entry)
    end
  end)()
  return ctx
end

function host.react_private(arg)
  local private, team = my_private(true)
  if private == nil or last == nil then return true end
  local seed = arg.team_seeds[team]
  if last.kind == "timer" then
    local timer = last.timer
    local ctx = private_ctx(timer.at, "timer:" .. timer.seq, seed, private, team)
    ctx.timer_data = timer.data
    call_handler(G.private.on_timer[timer.name], private.data, ctx)
    return true
  end
  local event = last.event
  local ctx = private_ctx(event.time, event.id, seed, private, team)
  ctx.event = readonly(event)
  ctx.author = event.author
  ctx.args = event.body.args or {}
  if event.type == "start" then
    call_handler(G.private.setup, private.data, ctx)
  elseif event.type == "action" then
    call_handler(G.private.on[event.body.name], private.data, ctx)
  end
  return true
end

function host.apply_team(arg)
  local event = arg.event
  last = nil
  local private, team = my_private(true)
  if private == nil or event.scope ~= "team:" .. team then reject("not this device's team") end
  if team_of(event.author) ~= team then reject("only team members can act in the team log") end
  if event.type ~= "action" then return true end
  local name = event.body.name
  local spec = G.private.actions[name]
  if spec == nil then reject("unknown team action '" .. tostring(name) .. "'") end
  local ctx = private_ctx(event.time, event.id, arg.team_seeds[team], private, team)
  ctx.event = readonly(event)
  ctx.author = event.author
  ctx.args = event.body.args or {}
  ctx.loc = event.loc
  call_handler(spec, private.data, ctx)
  return true
end

function host.has_private()
  return team_of(me) ~= nil and engine().phase ~= "lobby"
end

function host.next_timer()
  local timer = engine().timers[1]
  return timer and timer.at
end

function host.next_timer_id()
  local timer = engine().timers[1]
  return timer and ("timer:" .. timer.seq)
end

function host.fire_timer(arg)
  local e = engine()
  local timer = table.remove(e.timers, 1)
  if timer == nil then return true end
  last = { kind = "timer", timer = timer }
  local ctx = new_ctx(timer.at, "timer:" .. timer.seq, arg.seed)
  ctx.timer_data = timer.data
  if e.phase == "running" then call_handler(G.on_timer[timer.name], state.public.game, ctx) end
  return true
end

function host.drop_timer()
  table.remove(engine().timers, 1)
  return true
end

function host.snapshot()
  return state
end

function host.restore(saved)
  state = saved
  last = nil
  return true
end

function host.public_state()
  return state.public
end

local function visible_to(entry, player, team)
  local to = entry.to
  return to == "all" or to == "player:" .. player or (team ~= nil and to == "team:" .. team)
end

function host.view(arg)
  local player, now = arg.player, arg.now
  local e = engine()
  local team = team_of(player)
  local private = nil
  if player == me then private = my_private(false) end
  local feed = {}
  for _, entry in ipairs(e.feed) do
    if visible_to(entry, player, team) then feed[#feed + 1] = entry end
  end
  if private then
    for _, entry in ipairs(private.feed) do feed[#feed + 1] = entry end
  end
  local timers = {}
  for _, timer in ipairs(e.timers) do timers[#timers + 1] = { name = timer.name, at = timer.at } end
  local result = {
    phase = e.phase, now = now, me = player, team = team, creator = e.creator,
    players = e.players, teams = e.teams, team_order = e.team_order,
    started_at = e.started_at, finished_at = e.finished_at, result = e.result,
    timers = timers, feed = feed, game = { id = G.meta.id, name = G.meta.name },
    widgets = {}, share = { mode = "hidden" },
  }
  if e.phase == "running" or e.phase == "finished" then
    local ctx = read_ctx(now)
    ctx.private = private and readonly(private.data)
    ctx.me, ctx.team = player, team
    local game = readonly(state.public.game)
    if G.view then result.widgets = deep_copy(G.view(game, ctx) or {}) end
    if G.share_location and e.phase == "running" then
      result.share = deep_copy(G.share_location(game, ctx) or { mode = "hidden" })
    end
  end
  return result
end

function host.automate(arg)
  local private, team = my_private(false)
  if private == nil or G.private.automate == nil or engine().phase ~= "running" then return {} end
  local ctx = read_ctx(arg.now)
  ctx.game = readonly(state.public.game)
  ctx.me, ctx.team, ctx.device = arg.player, team, readonly(arg.device)
  return deep_copy(G.private.automate(readonly(private.data), ctx) or {})
end

-- Every host call ends by forgetting the read-only proxies it made.
__wayfare = {}
for name, fn in next, host do
  __wayfare[name] = function(arg)
    local result = fn(arg)
    proxy_target = {}
    return result
  end
end

-- Nothing below the protocol may reach the raw environment from game code.
_G.load, _G.dofile, _G.loadfile, _G.collectgarbage = nil, nil, nil, nil
