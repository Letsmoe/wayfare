# Architecture

Status: **implemented, v0.1.** The design below was approved on 2026-12-20 and
then built. Where the implementation refined it, the section
[Changes during implementation](#changes-during-implementation) says how; it
wins over older text further down.
Research date for every version, limit and service below: 2026-12-20. Treat
the numbers as a snapshot and re-check them when you upgrade.

## Changes during implementation

- **Lua state is data, owned by Lua.** The game state lives inside the Lua VM.
  The engine exchanges values with it only in a canonical binary encoding
  (`ValueCodec` in Kotlin, `wf_codec.c` in C). The native binding therefore has
  four calls (`create`, `load`, `call`, `destroy`) and no callbacks, so an iOS
  binding is a few lines of cinterop.
- **Tables in state are lists (keys 1..n) or string-keyed.** Lua's length
  operator depends on a table's internal layout when it has holes, and that
  layout differs between a table built step by step and the same table restored
  from a snapshot. The encoder refuses holes.
- **More of Lua is pinned at compile time** (`lua/native/wayfare/lua_all.c`):
  - the string hash seed and `table.sort`'s random pivots;
  - string comparison (`strcoll`, which follows the process locale);
  - the decimal point;
  - the `<ctype.h>` classes that string patterns use.
  The JVM sets a locale and Android does not, so all of these would otherwise
  differ between test runs and phones.
- **Once the instruction budget is spent, every instruction raises.** Without
  that, a script could catch the budget error with `pcall` and carry on.
- **Rollback is a snapshot of the step before.** The fold snapshots before every
  event and timer. A rejected or failed step restores that snapshot, so a script
  can never leave half-applied changes. Recovery snapshots are kept every 8
  events.
- **Private reactions run as a separate step.** A failure on the team side can
  never undo a public step that every phone agreed on. Failures that leave no
  outcome are recorded in `GameFold.diagnostics`, and tests assert it is empty.
- **The public random seed is the game id, not the genesis event id.** The id is
  known before the first event exists.
- **Big events are deflated and chunked.** The genesis carries all Lua sources
  and map data, roughly 60–150 KB. Any signed event over 30 KB is split into
  compressed chunk events, which the receiver reassembles and verifies
  (`session/sync/Chunks.kt`).
- **Outer kind is 4247.** An event leaves the outbox once two relays acknowledge
  it.
- **Stale outbox entries are resealed.** An event that waited more than 45
  minutes is sealed again with a fresh hourly tag. Live subscribers only watch
  recent tags and would otherwise miss it. The inner event and its id stay the
  same.
- **Team keys are issued by grant events in the log.** At the start, the team
  member with the lowest id creates the key. Any member does if that one stays
  silent for a minute. The first grant in log order wins on every phone, and a
  new key triggers a rebuild of the private state.
- **Automatic actions are taken by one phone first.** The teammate with the
  lowest id acts immediately. The others act after 30 s if nothing happened.
  Duplicates are refused by the rules.
- **Positions go into the log only when an action needs them**
  (`needs_location`). The session never attaches a location to other actions,
  so hiders' positions cannot leak through ordinary events.
- **There is no in-app QR scanner.** The invite QR holds the web link. Phone
  camera apps read QR codes and open links, and the link opens Wayfare.
- **Full-size photos on Blossom are deferred.** Proofs travel as compressed
  JPEGs of about 720 px inside the event, re-encoded so no EXIF or GPS data
  survives. Events that end up too big are chunked like any other.
- **There is a `:storage` module (SQLDelight).** Game and team keys are sealed
  with an Android Keystore key before they reach the database.
- **NIP-77 negentropy and per-peer republishing are not built.** Gap recovery is
  a catch-up fetch every 5 minutes, plus a full one when a team key arrives.

The app coordinates real-world travel games among friends: hide and seek
across a city, claiming regions, challenge bingo. It deals cards, runs timers,
shares locations according to each game's rules, and keeps every phone in
sync. There is no server. Phones talk only through public Nostr relays.

The app is called **Wayfare** (working name). Its URI scheme is `wayfare`. It
is licensed under Apache-2.0.

---

## 1. Overview

```
             ┌──────────────────────────── shared Kotlin (commonMain) ───────────────────────────┐
             │                                                                                    │
  Lua game ──▶  :lua  ──implements──▶  :engine  ◀──uses──  :session  ──uses──▶  :nostr          │
  scripts    │  (C Lua 5.5,           (log order, fold,     (one running        (relay pool,     │
  (:games)   │   sandbox,              timers, RNG,          game: glues         envelope crypto, │
             │   stdlib prelude)       int geometry,         engine, store,      outbox, backfill)│
             │                         privacy scopes)       transport,                           │
             │                                               presence)  ──uses──▶  :storage      │
             │                                                   ▲                 (SQLDelight)    │
             │                                    :ui (Compose Multiplatform: screens, widgets,   │
             │                                         map wrapper) ────────────────┘              │
             └────────────────────────────────────────────────────────────────────────────────────┘
  :androidApp  location foreground service, notifications and alarms, Keystore, camera, deep links
  :simulator   (JVM tests only) virtual devices + in-memory faulty relay + convergence property tests
```

The engine depends on nothing else in the repository. The transport moves
opaque bytes and does not know the engine's types. Only `:session` knows both.

Three ideas carry the design:

1. **The game is a deterministic fold over a signed event log.** Every device
   sorts the same events in the same total order and runs the same Lua rules
   over them, so every device computes the same state. There is no host phone.
2. **Two kinds of traffic.** *Log events* are durable, ordered and folded:
   joining, asking, answering, claiming, playing a card. *Presence* is
   latest-value-wins and never folded: live positions, "I have seen up to
   here", state hashes. Live locations would otherwise flood the log.
   A location that matters for the rules (where a claim was made) is attached
   to the log event itself.
3. **Secrets stay on the devices that own them.** A team's hidden location and
   hand live in a team-private log only its members can decrypt. Other teams
   learn things only through answers and played cards that the owning team's
   phones publish.

---

## 2. Lua runtime

### Options found

| Option | Lua | Targets | License | State (2026-12) | Verdict |
|---|---|---|---|---|---|
| [lua-kmp](https://github.com/sproctor/lua-kmp) | 5.5.1 (C) | Android (JNI), iOS (cinterop), JVM, desktop | MIT | 0.1.2 on Maven Central, created 2026-07, one author, CI on the iOS simulator and the Android emulator | **Base for ours** |
| [klua](https://github.com/caffeine-mgn/klua) | 5.4 (C) | Android arm64/x86_64, JVM, desktop. No iOS artifact | Apache-2.0 | 0.3.1, has instruction and memory limits. A self-audit found and fixed binding bugs | Fallback |
| [Luak (Blueva)](https://github.com/BluevaDevelopment/Luak) | 5.5 (pure Kotlin) | JVM, JS, Wasm, desktop native. **No Android or iOS target** | MIT | Four months old, own test suite only | Watch; not viable yet |
| korlibs luak, LuaJ | 5.2 | | MIT | Archived (2022) or stale (2019), JVM only | No |
| TENUM | 5.4 | | Source-available, non-OSS | Fails parts of the Lua test suite | No |
| Luau, mlua via UniFFI, piccolo | | | | No Kotlin wrapper, a Rust toolchain, or experimental | No |

**A pure-Kotlin interpreter is not viable today.** No such interpreter supports
Android and iOS and is mature enough for something whose bugs would desync a
real game.

### Decision: reference C Lua 5.5.1 behind our own small binding

We vendor lua-kmp's approach and code (MIT) into `:lua`:

- Lua's C sources are compiled as one unit.
- On Android, CMake builds a JNI library per ABI with NDK 29 (installed in
  `~/Android/Sdk`). The binary is aligned to 16 KB pages.
- On the JVM, the simulator and unit tests use a host build of the same C code.
- **iOS path:** Kotlin/Native cinterop of the same sources with
  `-DLUA_USE_IOS`. lua-kmp already publishes and tests exactly this, so the
  commonMain binding code does not change.

We vendor rather than depend on lua-kmp because it lacks hooks we need, and the
needed changes live in its C shim:

- `lua_newstate` with a **fixed hash seed** and a counting allocator. lua-kmp
  calls `luaL_newstate`, which seeds from time and ASLR.
- An **instruction-count hook** that keeps raising once the budget is spent, so
  a script cannot swallow the error with `pcall`.

### Sandbox

- **Libraries:** only `base`, `table`, `string`, `math`, `utf8` and
  `coroutine` are opened. `io`, `os`, `package` and `debug` are never loaded.
- **Removed globals:** `dofile`, `loadfile`, `load`, `collectgarbage` and
  `require`. `print` goes to the engine's debug log.
- **Instruction budget per handler call.** This is consensus-relevant: the
  same bytecode spends the same count on every device. A handler that runs out
  rejects its event *deterministically* on every device.
- **`string.rep`, `string.format` and the pattern functions** run inside a
  single C call that the count hook cannot interrupt. They get wrappers with
  size caps.
- **Memory cap: a safety net only, never consensus.** Allocation sizes differ
  between 32-bit and 64-bit ABIs. Hitting the cap halts the game on that
  device with an error report, rather than producing a different state.

### Determinism rules the engine enforces

| Risk | Mitigation |
|---|---|
| Table iteration order (hash seed; pointer hashing of table keys) | Fixed seed. `pairs` is replaced by one that iterates **sorted** keys. `next` is removed. State keys may only be strings or integers. |
| Randomness | `math.random` and `math.randomseed` are removed. `ctx.rng` is a per-event stream seeded from `hash(game_seed, event_id)`, so a late event does not shift other events' draws. |
| Time | No `os`. Time reaches scripts only as `ctx.now`, the event's ordering timestamp, and through engine timers. |
| Floats (libm transcendental functions, `printf` formatting, locale) | **Game state holds no floats.** The state serializer rejects them. Durations are integer milliseconds, coordinates integer microdegrees, money and scores integers. `math.sin`, `math.cos` and friends are removed, and geometry comes from the engine (§5). |
| GC-observable behaviour | `__gc` and `__mode` metatables are rejected. State holds no functions, no metatables and no userdata. |
| Addresses in `tostring(table)` | `tostring` is replaced for non-primitive values. |

Because **state is plain data owned by the engine** (nil, boolean, integer,
string, tables of those), it can be serialized canonically. That makes three
things cheap: snapshots, a state hash for divergence detection, and replay
from a snapshot. Lua functions are stateless handlers `(state, event, ctx)`.

---

## 3. Event log, ordering and convergence

### Inner event (what is signed)

Each action is a NIP-01 event signed by the player's identity key. Its content
is canonical JSON:

```
{ v: 1,
  scope: "game" | "team:<teamId>",   # which log it belongs to
  seq: 17,                            # per author, per scope, gapless from 1
  prev: "<id of this author's seq-1>",
  hlc: [1766230000123, 0],            # hybrid logical clock: ms, counter
  type: "action" | "join" | "team_key_grant" | "start" | ...,
  body: { ... },                      # action name + arguments
  loc: { lat: 52520008, lon: 13404954, acc_m: 12, t: 1766230000000 }   # optional, microdegrees
}
```

### Total order

`(hlc.ms, hlc.counter, author pubkey, event id)`, compared lexicographically.

- **Hybrid logical clock instead of a Lamport clock.** In a real-world game,
  "who claimed the region first" should mean *first in real time*. A Lamport
  clock would place an offline player's later action before online actions
  that happened earlier. HLC stamps are close to wall time and still respect
  causality: an event is always stamped after every event its author had seen.
- **Timers are virtual events.** A timer started with duration `d` by an event
  at time `t` fires at `t + d`. The fold processes it immediately before the
  first event whose `hlc.ms >= t + d`, with ties broken by timer creation
  order. Every device agrees on expiry without anyone announcing it.
- **Event validity is decided by the rules at the event's position in the
  order.** An action that is illegal there (the region was already claimed, a
  phase ended) becomes a deterministic no-op with a reason. The author's UI
  shows "rejected: X happened first".

### Late events and snapshots

- The device keeps the sorted log plus canonical state snapshots: every 64
  events, at every phase change, and the latest. Old ones are thinned out.
- An event arriving out of order is inserted at its position. State is
  restored from the latest snapshot before that position and replayed.
- A device back from four hours offline might replay a few thousand handler
  calls. That is cheap: handlers are small and Lua is fast enough.
- **The past can change.** When a replay changes something the player has
  already seen (a claim, a score, a phase), the UI shows a "corrected"
  notice. This is inherent to a serverless log, not a bug, so the UI says it
  plainly.

### Gap detection

- Per-author `seq` and `prev` show missing events ("I have 5 and 7 from Ana").
- Presence messages carry a compact *seen vector* (highest gapless seq per
  author). Peers notice when **someone else** is missing events and republish
  them verbatim. Every device is a backup for every other.

### Clock skew

- A device corrects its own clock before stamping. It uses
  `SystemClock.currentNetworkTimeClock()` (API 33+), else the HTTP `Date`
  header of relay NIP-11 fetches, else GNSS time from location fixes.
- If its corrected clock still disagrees with network time by more than 30 s,
  it refuses to create events and tells the player to fix the phone's time.
- Peers whose stamps are more than 30 s off from their receive time get a
  visible warning.
- Outer Nostr `created_at` never goes more than 15 minutes into the future.
  strfry relays reject that by default.
- Players are trusted, so there is no stamp validation beyond warnings.

### Divergence detection

Presence carries `(order position, state hash)` checkpoints. A mismatch between
devices means a determinism bug. It is logged with both logs attached for a bug
report. This is the most important field-test instrument.

### Script pinning

The **genesis event** carries the engine API version, the stdlib, the game
script source (deflated) and the game parameters. Geodata is carried by hash
and chunks (§5). Every device runs exactly the rules the game was created
with, even across app updates. Scripts are tens of KB, well under event limits.

---

## 4. Nostr transport and encryption

### Library decision: a thin client of our own

| Option | Why not / why |
|---|---|
| [Quartz](https://github.com/vitorpamplona/quartz) (Amethyst) | KMP and MIT, but releases after 2.15.1 left Maven Central for a Nostr/Blossom-based plugin. That is a supply-chain risk. The AAR is about 15 MB of features we do not use. |
| [rust-nostr KMP bindings](https://github.com/nostrdevkit/nostr-sdk-ffi) | Alpha, breaking APIs, 5–9 MB native library per ABI. The raw NIP-44 conversation-key API we need is not exposed. |
| **Ktor 3.6 websockets + [secp256k1-kmp](https://github.com/ACINQ/secp256k1-kmp) 0.26 + [crypto-kmp](https://github.com/vitorpamplona/crypto-kmp) 2.2** | **Chosen.** All three are on Maven Central with Android and iOS targets. We need about four relay operations: connect, publish, paged REQ, and later NEG. NIP-44 is tested against the published vectors. Quartz is a reference for reconnect logic. |

Ktor WebSockets run on the OkHttp engine on Android and the Darwin engine on
iOS. The ping interval is set on the `OkHttpClient`, because OkHttp ignores
Ktor's setting.

### Keys

| Key | Origin | Use |
|---|---|---|
| Identity key | Generated on first launch, wrapped by an Android Keystore key | Signs inner events. Receives team-key grants. |
| `game_secret` (32 B) | Random, carried in the invite | HKDF → `game_id`, `k_enc`, `k_tag` |
| `team_secret` (32 B) | Random, generated by **a member of that team** (the lowest pubkey, when the game starts) | HKDF → `k_team`. Granted to teammates as NIP-44 messages to their identity keys, inside the game envelope. If two members race, the first grant in log order wins. The game creator never learns other teams' keys. |

### Envelope (what relays see)

- **Outer event:**
  - Kind: a regular-range kind (1000–9999) of our own, configurable. It is
    picked in Phase 3 after checking the NIP kind registry. We do **not** reuse
    Marmot's 445. Blending in would make White Noise clients waste work trying
    to decrypt our events.
  - `pubkey`: a fresh random key per event.
  - `tags`: `[["h", HMAC(k_tag, window_index)]]`, with one-hour windows by
    publish time, plus `["expiration", created_at + 30 days]` (NIP-40, which
    relays may ignore).
  - `content`: NIP-44 v2 ciphertext with `conversation_key = HKDF-extract("nip44-v2", k_enc)`.
- **Inside:** the signed inner event. For team scope it is encrypted again with
  `k_team`, so relays cannot count teams.
- **Visible to a relay:** a throwaway pubkey, the kind, a tag that changes
  hourly and cannot be linked across hours without the key, publish time, a
  padded size bucket, and the IP address of each client.
- **Not visible:** game, players, teams, event types, locations.
- **Residual leak:** a relay operator can link the IP addresses that subscribe
  to the same tag in the same hour. Hiding that would need Tor. That is out of
  scope for v1 and listed as a risk.

### Relays

- **Defaults:** relay.damus.io, nos.lol, relay.primal.net, offchain.pub,
  relay.ditto.pub, relay.nostr.net. The user can edit the list; the app
  publishes to all and needs at least 2 OKs.
- **Event size:** kept under 60 KB. nos.lol and nostr.mom cap messages at
  131,072 bytes; strfry's default event cap is 65,536.
- **Limits seen:** no relay probed required proof of work. Some send NIP-42
  AUTH challenges; we answer with the outer throwaway key.
- **Rate limits:** undocumented and per IP or per pubkey. The outbox
  rate-limits per relay and backs off on `rate-limited:` OK messages.

### Outbox and backfill

- **Outbox:** persisted. An event is retried per relay until that relay acks
  it, with exponential backoff.
- **Live:** one REQ per relay for the current and previous hour's tag.
- **Backfill after offline:** compute every window tag since the last cursor,
  then query `{kinds, #h: [...], since: cursor - 15 min}`. Pages go backwards
  with `until`, under each relay's `max_limit`. Results are merged across
  relays and deduplicated by id.
- **NIP-77 negentropy** works on about half the relays probed. It is deferred
  to after v1; paged REQ is enough at our volumes.
- **Self-healing:** detected gaps trigger re-queries. Events a peer lacks are
  republished verbatim (same outer id).

### Presence

Presence uses the same envelope with a different inner `type`. Under the
`interval` location policy it is sent every 1–5 minutes; under `always`, about
every 30 s while moving. A game of 8 players over 8 hours produces a few
thousand small events, which is acceptable. It is published to fewer relays
(two) than log events.

### Invite

```
wayfare://join#<base64url TLV>
```

The TLV fields are: `0x00` version, `0x02` game_secret, `0x04` relay URL
(repeatable), `0x05` expiry (optional), and a 4-byte checksum. That is about
150–200 bytes, which fits a QR code.

```
https://<user>.github.io/wayfare/j#<same blob>
```

- The secret sits in the fragment, so it is never sent to any web server. That
  includes GitHub Pages.
- The shared link is the `https` form, because chat apps make it clickable.
  The project's GitHub Pages site serves `/.well-known/assetlinks.json`, so
  Android opens the link directly in the app.
- Without the app installed, the page explains what Wayfare is and links to
  the APK. Its JavaScript re-launches `wayfare://join#…` with the fragment,
  which never leaves the phone.
- The invite is also shown as a QR code and a copyable code.
- The page is static files only. It is built from `docs/site/` in this
  repository by GitHub Actions. That lands in Phase 4.

---

## 5. Maps and geodata

### Map component: [maplibre-compose](https://github.com/maplibre/maplibre-compose) (BSD-3), behind our own thin `GameMap` composable

- It is Compose Multiplatform with Android and iOS (both Beta). It supports
  GeoJSON layers, markers, a location puck, camera control and offline packs.
- **It churns fast.** v0.21.0 (2026-12-03) is the last release on the C++
  MapLibre Native engine. v0.22.0 (2026-12-17) swapped in an experimental Rust
  renderer. We pin **0.21.0** and move only after a field test.
- 0.21 requires Kotlin 2.4.21, Compose Multiplatform 1.13.0 and compileSdk 37.
  Those set the toolchain floor.
- **Fallback:** [MapComposeMP](https://github.com/p-lr/MapComposeMP)
  (Apache-2.0, raster only). Our `GameMap` wrapper keeps a swap local to `:ui`.
- osmdroid is archived, and Google Maps needs an API key that would be public
  in an open-source APK. Both are ruled out.

### Tiles

- **Primary:** [OpenFreeMap](https://openfreemap.org/) vector tiles. No key,
  MIT code, OSM data.
  - Its ToS allows user-initiated offline downloads of at most 3,000 tiles and
    50 MB each, and asks for a unique User-Agent.
  - A 20×20 km city at zoom ≤ 14 is about 250 tiles. Downloading the play area
    when a game is created is therefore within the terms.
  - That offline download is planned for Phase 4. It is the first thing cut if
    time runs short.
- **Secondary, online only:** VersaTiles (no key, no prefetch allowed).
- **Not used:** OSM's own tile servers (their policy forbids app use and
  offline use), MapTiler and Stadia (keys).
- **Attribution:** "© OpenStreetMap contributors" stays reachable on the map,
  through MapLibre's attribution button.

### Regions and points of interest

| Need | Source | License |
|---|---|---|
| States and provinces (claim-the-map at country scale) | [Natural Earth](https://www.naturalearthdata.com/) admin-1, simplified and shipped in the APK | Public domain |
| City districts and boroughs | OSM admin boundaries via Overpass, fetched once by the game creator | ODbL |
| Transit stations (hide-and-seek zones) | OSM via Overpass, fetched once by the game creator | ODbL |
| Country-level districts (alternative) | geoBoundaries | Per-country license, mostly CC-BY-compatible. Not used in v1 |

- **Overpass is flaky.** On 2026-12-20 the main instance answered 502
  ("capacity") before a 200, with about 50 s query times. The fetch retries,
  fails over across instances, sends a stable User-Agent, and shows progress.
  It happens once per game, on the creator's phone.
- **Geometry goes into the game definition**, so every phone has identical
  geometry:
  1. Simplify with Douglas-Peucker per shared way, so neighbouring borders stay
     seamless.
  2. Quantize to integer microdegrees, then delta-varint encode and deflate.
  3. Measured: Berlin's 12 districts come to about 7–11 KB.
  4. The genesis event carries the hash. Geometry over 30 KB is chunked into
     events.
- **ODbL:** embedded OSM extracts are ODbL data. They are tagged as such and
  attributed in the app. Share-alike applies to the data, not to our code.

### Geometry in the engine: integers only

- Point in polygon uses exact `Long` cross products.
- Distances are computed in a local equirectangular plane, with a per-game
  `cos(latitude)` scale factor fixed at creation as an integer ratio, so no
  device runs trigonometry during the fold. Over city scales the error is
  under 0.5 %, and it is identical on every device. That matters more than
  accuracy.
- [Spatial K](https://github.com/maplibre/spatial-k) (MIT) may be used in the
  UI for display only.
- **Most location questions never run in the fold anyway.** The hiders' phone
  computes "are you within 5 km?" from private state and publishes the answer.

---

## 6. Photo proofs

- **Every proof carries an inline thumbnail.** It is a 10–20 KB WebP inside the
  encrypted log event, so the claim flow works when every media server is
  down. EXIF and GPS data are stripped first.
- **The full image (100–300 KB) is encrypted** with a per-photo AES-256-GCM
  key. That key, the nonce and the hashes travel in NIP-17 kind-15-style fields
  inside the encrypted event.
- **It is uploaded to two Blossom servers** from a ranked, user-editable list.
  - The client probes each with `HEAD /upload` first and falls back on 4xx.
  - Servers that accepted `application/octet-stream` from an unknown key on
    2026-12-20: blossom.sector01.com, blossom.yakihonne.com, nostr.download,
    blossom.jumble.social.
  - Servers that rejected it: primal, nostr.build and blossom.band only take
    media, and several others need allow-listing or payment.
- **Fallback:** if no server accepts the upload, a 30–60 KB image is chunked
  into encrypted log events of about 30 KB each.
- **Retention on free Blossom servers is undocumented.** Photos are a
  convenience; the thumbnail is the durable proof.

---

## 7. Background location, notifications, battery (Android)

- **Foreground service** with type `location`.
  - It is declared with `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_LOCATION`.
  - It is started **from the visible app** when a game starts or is opened.
    Starting it that way needs only while-in-use location, no
    `ACCESS_BACKGROUND_LOCATION`.
  - The same service keeps the process, websockets and Lua engine alive for
    the whole game, with a persistent "game in progress" notification.
- **Optional `ACCESS_BACKGROUND_LOCATION`**, requested with an explanation.
  Without it, if the system kills and restarts the service (`START_STICKY`),
  the restarted service cannot read location until the user reopens the app.
  With it, location resumes on its own.
- **Location provider:** the platform `LocationManager`, using `FUSED_PROVIDER`
  on API 31+ and GPS plus network below that. This avoids Google Play
  services, which are proprietary. That suits an open-source APK, works on
  de-Googled phones and keeps an F-Droid option open.
- **Timers and alerts:**
  - While the service lives, in-process coroutines fire timer notifications on
    time.
  - As a backup, `AlarmManager.setExactAndAllowWhileIdle` with
    `USE_EXACT_ALARM`. That permission is granted at install, and its Play
    Store policy restriction does not apply to a sideloaded APK.
  - `POST_NOTIFICATIONS` is requested on Android 13+.
- **Battery restrictions, honestly:**
  - Stock Android leaves a foreground service with network access in Doze.
    This is to be confirmed on the test phone in Phase 4.
  - Manufacturer battery managers, Xiaomi's MIUI/HyperOS above all, can still
    kill the service. The test phone, a Xiaomi on Android 14, is a worst case
    for this.
  - The app detects the manufacturer and walks the player through the
    exemptions, with links from dontkillmyapp.com: autostart on, battery saver
    "No restrictions", lock in recents, and the system's "ignore battery
    optimizations" prompt.
  - **When the service is killed, alerts arrive late or not at all** until the
    player opens the app. The game log is never affected, only timeliness.
    The app tells the player so.

---

## 8. Storage

- **[SQLDelight](https://github.com/sqldelight/sqldelight) 2.x** (Apache-2.0,
  KMP, Android and iOS drivers) stores the inner events of each scope, the
  outbox, snapshots, relay cursors and presence caches.
- The database lives in app-private storage.
- The identity key and game and team secrets are stored encrypted under an
  Android Keystore AES key. On iOS that becomes the Keychain.
- Whole-database encryption (SQLCipher) is left out of v1 and listed as a risk.

---

## 9. Module layout

| Module | Kind | Depends on | Contents |
|---|---|---|---|
| `:engine` | KMP common | kotlinx-serialization only | Event model, HLC, ordering, fold, timers, snapshots, state model and canonical encoding, RNG, integer geometry, privacy scopes, `RulesRuntime` interface |
| `:lua` | KMP + C (CMake/NDK) | `:engine` | C Lua 5.5.1, binding, sandbox, ctx bindings; implements `RulesRuntime` |
| `:games` | Resources + tests | `:lua` (tests) | `stdlib/*.lua`, `hide-and-seek.lua`, `claim-the-map.lua`, `bingo.lua` |
| `:simulator` | JVM tests | `:engine`, `:lua`, `:games` | Virtual devices, in-memory relay with drop, delay, duplicate and reorder faults, skewed clocks, offline periods; convergence properties |
| `:nostr` | KMP common | Ktor, secp256k1-kmp, crypto-kmp | Relay pool, NIP-44, envelope, outbox, backfill. Moves bytes; knows nothing about games |
| `:storage` | KMP common | SQLDelight | Implements the store interfaces of `:engine` and `:nostr` |
| `:session` | KMP common | all of the above | One running game: identity, keys, presence, location policy, auto-answers, notifications to schedule |
| `:ui` | Compose Multiplatform | `:session` | Screens, standard widgets, `GameMap` |
| `:androidApp` | Android | `:ui` | Service, location, alarms, Keystore, camera, deep links, permissions |

Toolchain floor, set by maplibre-compose 0.21:

- Kotlin 2.4.21
- Compose Multiplatform 1.13.0
- AGP 9.5.x
- Gradle 9.9
- compileSdk 37 (installed), minSdk 26

Checks:

- ktlint and detekt, run together with the tests by `./gradlew check`.
- GitHub Actions on every push: check, all tests, a debug APK artifact.
- Property tests with [kotest](https://kotest.io) property testing (Apache-2.0).

---

## 10. Lua API

The reference is [docs/game-authoring.md](docs/game-authoring.md); this section keeps the design reasoning. The sketch below predates it: the real API uses `G.actions.<name>` tables or functions, `wayfare.game{...}`, and `ctx.*` as documented there.

### Kotlin core and Lua stdlib

Primitives that must be deterministic and fast live in the **Kotlin core**:

- ordering and the fold
- the state store
- timers
- RNG
- integer geometry
- privacy scopes
- the location policy hook

Everything game-shaped lives in a **Lua standard library** that ships with the
app and is pinned in each game's genesis event:

- teams and roles
- phases
- decks and hands
- budgets and currencies
- zones and geofences
- questions and answers
- claims with dispute
- scoring and win conditions
- views

This keeps the engine free of game-specific cases, and the built-in games use
nothing a custom game cannot.

### A game script

```lua
local G = game {
  id = "example.tag", api = 1,
  teams = { min = 2, max = 4 },
  params = { hide_minutes = param.int { default = 30, min = 5, max = 120 } },
}

function G.setup(state, ctx)                       -- runs on the start event
  phases.enter(state, ctx, "hiding")
  ctx.timer.start("hide_over", ctx.params.hide_minutes * 60000)
end

G.on_timer.hide_over = function(state, ctx) phases.enter(state, ctx, "seeking") end

G.action.found {                                  -- a player taps "Found them"
  who = roles.is("seeker"), needs = { location = true },
  apply = function(state, ev, ctx)
    claims.open(state, ctx, { kind = "found", by = ev.team, at = ev.loc,
                              judges = teams.except(state, ev.team), window_ms = 120000 })
  end,
}

G.on_claim.found = function(state, claim, accepted, ctx)
  if accepted then scoring.add(state, claim.target, ctx.now - state.phase_started) end
end

G.private.answer.radius = function(priv, q, ctx)   -- runs on the asked team's phones
  if not priv.location then return nil end         -- nil: prompt the player instead
  return { yes = geo.within(priv.location, q.at, q.meters) }
end

function G.view(state, viewer)                     -- declarative; the app renders it
  return {
    share_location = roles.of(state, viewer) == "seeker" and share.interval(300000) or share.hidden(),
    screen.map { zones = state.zones, show_players = "own_team" },
    widget.timer { timer = "hide_over" },
    widget.actions { "found" },
  }
end
```

### Rules

- Handlers get `state` (public), the event, and `ctx`. `ctx` provides `now`,
  `rng`, `timer`, `params`, `reject(reason)` and `log`.
- **Private handlers** (`G.private.*`) see `priv`, their team's private state,
  and read-only public state. Public handlers never see private state. The
  engine enforces this by never giving them a reference to it.
- Private state is the fold of the public log plus the team's own log, merged
  in one order. Private handlers' effects on other teams always go out as new
  public events: an answer, a played card.
- **Auto-answers** run on the asked team's phones. One device answers. Others
  wait about 30 s and answer only if no answer has arrived. Duplicates are
  harmless: the first in log order wins.
- **Card draws** use `ctx.rng` seeded from the team secret and the event id.
  Every teammate's phone computes the same draw, and nobody else can.
- **Views are pure functions of state.** Standard screens: map, hand, timer,
  challenge card, question prompt, claim and dispute, scoreboard, bingo board.
  Scripts never draw.
- **The location-sharing policy** (`always`, `interval`, `on_demand`,
  `hidden`) is read from the view. `:session` obeys it when publishing
  presence.

The game author's guide (Phase 2) documents this with a complete small example
game.

---

## 11. The three built-in games

### Original rules, not a reproduction

The brief asked for the show's real rules, card types, effects and values.
**The built-in games are original designs in the same genre instead.**

- The hide-and-seek home game is a commercial product. Its rulebook is marked
  "All Rights Reserved", and the wording belongs to Wendover Productions.
- Fan projects such as
  [world-hide-and-seek](https://github.com/mcfx/world-hide-and-seek)
  deliberately do not redistribute its card or rule text.
- The general mechanics are free for anyone to use: hiding in a city,
  distance questions, cards that add time or hinder seekers.
- Reproducing the specific deck, categories, costs and values recreates that
  product. The built-in games won't do that.

What this means for the code:

- Built-in games have original categories, decks and values, recognisable to
  fans as the same genre.
- Nothing in the app or the repository references the show.
- The engine is fully general and loads any Lua script, so players can write
  and share their own rule sets. The engine has no game-specific cases.

The three games keep the brief's purpose of exercising secrecy, questions,
decks, timers, geofences, claims and scoring. Outlines below; full rules come
in Phase 2 and Phase 5 for your review.

1. **Hide and seek** (working name)
   - The hiders get a head start inside the play area, then must stay inside a
     hiding zone around a transit stop they choose.
   - Seekers ask questions from our own categories, each with its own cost in
     hider draws:
     - distance check ("within X of me?")
     - warmer/colder after moving
     - same-as ("is your nearest station on my line?")
     - photo request
     - landmark ("which of these is closest to you?")
   - Each answer lets the hiders draw from a deck of our design: time bonuses,
     seeker penalties and curses, and a few wildcards.
   - Score = time until found, confirmed through the claim flow. Roles rotate;
     the longest total wins.
2. **Claim the map:** travel between regions, complete a drawn challenge
   inside a region to claim it. Claims are geofenced: the claim event must
   carry a location inside the region. Other teams take a region by beating
   its claim value. Most regions at the end wins.
3. **Bingo:** a shared board of challenges drawn by a seed from a pool.
   Squares are completed through the photo claim flow. First line, or most
   squares at the time limit, wins.

---

## 12. Phase plan

| Phase | Content | Done when | Review stop |
|---|---|---|---|
| 1a | Repository skeleton: Gradle catalog, modules, ktlint and detekt, CI, README, CONTRIBUTING, license | `./gradlew check` green in CI, APK artifact produced | |
| 1b | `:engine`, `:lua` (Android plus host JVM build), `:simulator` | Property tests pass: N devices × random fault schedules converge to the same state hash. Determinism tests: golden logs produce golden hashes on the JVM and on the phone (instrumented test) | |
| 2 | Lua stdlib, hide-and-seek, game author's guide with an example game | Full hide-and-seek games run in the simulator, including offline hiders and late answers | **Lua API review** |
| 3 | `:nostr`, `:storage`, `:session`; a JVM CLI that plays a simulated game over real relays | Simulated game converges over real public relays; outbox and gap recovery shown | |
| 4 | Android app: identity, create and join (QR and link), lobby, map, widgets, location service, notifications, battery guide | A real game across two phones. Xiaomi kill and restart behaviour documented | |
| 5 | Claim the map, bingo, photo proofs (Blossom plus fallback), Overpass import | Both games playable on phones | |

### Cut from v1 (candidates for later)

- iOS
- A game editor (dev-only script loading stays)
- Custom zone drawing (regions and circles only)
- NIP-77 negentropy
- Tor
- Key rotation or forward secrecy (MLS)
- Database encryption
- Peer-to-peer photo transfer
- Spectators
- Translations

Offline tile download stays in Phase 4 but is the first cut if needed.

---

## 13. Assumptions, open questions and risks

### Settled in the Phase 0 review (2026-12-20)

- **Name:** Wayfare. URI scheme `wayfare`; package id `app.wayfare` unless you
  prefer another.
- **License:** Apache-2.0.
- **Invite links:** through a static GitHub Pages page (§4).
- **Built-in games:** original rule sets (§11).

### Assumptions

- Friends do not cheat. There is no validation of locations, clocks or card
  ownership beyond warnings.
- Public relays keep regular-kind events for the length of a game. Observed:
  months to years.
- Phones have network time available. Clocks within 30 s are good enough for
  real-world ordering.
- Games last hours to a few days, have up to about 12 players, and produce up
  to a few thousand log events.
- A game is fixed at creation: teams, script, parameters, geometry. Nobody
  joins after the start.
- Anyone who gets the invite later can read the whole game history for as long
  as relays keep it. Fine for friends; stated in the app.

### Risks

| Risk | Impact | Mitigation |
|---|---|---|
| A determinism bug (Lua or engine) | Devices disagree mid-game | State-hash checkpoints in presence, golden-log tests on JVM and phone, integers-only state |
| lua-kmp is four months old, one author | Binding bugs | We vendor and own the code. klua is the fallback. The official Lua test suite runs in CI |
| maplibre-compose churn (engine swapped twice in 2026) | Upgrade pain | Pinned at 0.21.0 behind the `GameMap` wrapper. MapComposeMP fallback |
| Public relays rate-limit, drop or vanish (relay.nostr.band died in 2026) | Late or lost events | 6 relays, outbox, peers republish, user-editable list |
| Manufacturer battery killers | Late alerts, missing presence | Exemption guide, honest UI. The log is unaffected |
| Overpass unavailable when a game is created | Cannot create a district game | Retries and failover. Natural Earth regions are shipped |
| Free Blossom servers drop files | Full photos lost | Inline thumbnail is the durable proof |
| Relay operators link IP addresses | Who-plays-with-whom metadata | Rotating tags and throwaway keys. Tor later |
| Experimental Android behaviour (FGS in Doze, OEM restarts) | Unverified assumptions | Measured on the Xiaomi test phone in Phase 4 |

---

## 14. Sources

- **Lua:** [lua-kmp](https://github.com/sproctor/lua-kmp),
  [klua](https://github.com/caffeine-mgn/klua),
  [Luak](https://github.com/BluevaDevelopment/Luak),
  [Lua 5.5 releases](https://www.lua.org/download.html)
- **Nostr:**
  - NIPs: [NIP-44](https://github.com/nostr-protocol/nips/blob/master/44.md),
    [NIP-59](https://github.com/nostr-protocol/nips/blob/master/59.md),
    [NIP-77](https://github.com/nostr-protocol/nips/blob/master/77.md),
    [NIP-40](https://github.com/nostr-protocol/nips/blob/master/40.md)
  - [Marmot transport](https://github.com/marmot-protocol/marmot/blob/main/transports/nostr.md)
  - [strfry config defaults](https://github.com/hoytech/strfry/blob/master/strfry.conf)
  - Libraries: [secp256k1-kmp](https://github.com/ACINQ/secp256k1-kmp),
    [crypto-kmp](https://github.com/vitorpamplona/crypto-kmp),
    [Ktor websockets](https://ktor.io/docs/client-websockets.html)
- **Maps:**
  - [maplibre-compose releases](https://github.com/maplibre/maplibre-compose/releases)
  - Tiles: [OpenFreeMap ToS](https://openfreemap.org/tos/),
    [VersaTiles terms](https://versatiles.org/terms/),
    [OSM tile policy](https://operations.osmfoundation.org/policies/tiles/)
  - Data: [Overpass commons](https://dev.overpass-api.de/overpass-doc/en/preface/commons.html),
    [Natural Earth terms](https://www.naturalearthdata.com/about/terms-of-use/),
    [OSMF attribution](https://osmfoundation.org/wiki/Licence/Attribution_Guidelines)
  - Geometry: [Spatial K](https://github.com/maplibre/spatial-k)
- **Media:** [Blossom BUDs](https://github.com/hzrd149/blossom),
  [NIP-17 kind 15](https://github.com/nostr-protocol/nips/blob/master/17.md)
- **Android:**
  [Foreground service types](https://developer.android.com/develop/background-work/services/fgs/service-types),
  [Background start restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start),
  [dontkillmyapp: Xiaomi](https://dontkillmyapp.com/xiaomi)
