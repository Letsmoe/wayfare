# Contributing to Wayfare

Thanks for helping. This page covers setup, the checks to run, and how changes get in.

## Setup

- JDK 21.
- Android SDK with platform 37, NDK `29.0.14206865` and CMake `3.31.6`. The Lua runtime is C,
  built with the NDK for phones and with your system C compiler for desktop tests.
- Linux or macOS. The desktop Lua library is built with `cc`; Windows is not set up.

`./gradlew check` needs nothing else: Gradle downloads everything it uses.

## Where things are

| Module | What it is |
|---|---|
| `engine` | Event log, ordering, the fold, timers, the Lua prelude. Depends on nothing else here. |
| `lua` | Lua 5.5.1 in C and its JNI binding (`lua/native`). |
| `lua-native-android` | Builds that C code with the NDK. |
| `games` | The built-in games and the Lua standard library, in Lua. |
| `simulator` | Virtual phones on a faulty relay; convergence and game tests. |
| `nostr` | Keys, NIP-44, the envelope, relay pool, outbox, backfill. |
| `session` | One running game on a phone: sync, team keys, automation, the screen model. |
| `storage` | SQLDelight database. |
| `ui` | Compose Multiplatform screens and widgets. |
| `android-app` | The Android app: location service, notifications, Keystore, camera. |

Read [ARCHITECTURE.md](ARCHITECTURE.md) before changing the engine or the session.

## Checks

Run before you push; CI runs the same:

```sh
./gradlew check          # ktlint, detekt, all tests
./gradlew ktlintFormat   # fixes most formatting findings
```

Style is never a review topic: if `check` passes, the format is fine.

## Changing things

- **Small commits** whose message says what changed and why.
- **A bug fix comes with a test that fails without it.**
- **Engine or game changes:** run `./gradlew :simulator:test`. If you touch ordering, the fold, the
  prelude or the Lua build, also run the convergence tests with more seeds:
  `./gradlew :simulator:test -Dwayfare.simRuns=200`.
- **Determinism is the one hard rule.** Every phone must compute the same state from the same events.
  Anything that reads the clock, randomness, floats, iteration order of maps or the locale inside
  the rules is a bug. ARCHITECTURE.md §2 lists how the engine prevents these.
- **Network:** the default test run never contacts real relays. To check against them:
  `./gradlew :session:jvmTest -Dwayfare.realRelays=true --tests '*RealRelays*'`.
- **New dependencies** need a reason in DECISIONS.md and a pinned version in
  `gradle/libs.versions.toml`.
- **No secrets or personal data** in the repository: no keystores, no `.env` files, no real game
  invites.

## Writing a game

See [docs/game-authoring.md](docs/game-authoring.md). A new built-in game is a folder under
`games/src/commonMain/lua/`, an entry in `BuiltInGames.kt`, scenario tests and a convergence test
in `simulator`.

## Signing releases

Friends update by installing a newer APK over the old one, which only works if both are signed
with the same key. Debug and CI builds use a debug key. For a release, create a keystore outside
the repository and build with
`./gradlew :android-app:assembleRelease -Pwayfare.keystore=/path/to/keystore` (see
`android-app/build.gradle.kts`). Never commit it.

## Proposing changes

Open an issue for anything bigger than a fix so we can agree on the approach, then a pull request
that links to it. Describe what you tested, on which phone if it touches Android behaviour.
