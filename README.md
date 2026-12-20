# Wayfare

Real-world travel games with friends: hide and seek across a city, claiming regions on a map,
challenge bingo. Wayfare deals the cards, runs the timers, shares locations the way each game
allows, and keeps every phone in sync.

There is no server. Phones talk to each other only through public
[Nostr](https://nostr.com) relays, with everything encrypted, and the game keeps working while
someone is in a tunnel or their battery is dead. Games are scripts in Lua, so new games need no
app update.

> Status: early. Android only. Expect rough edges and please report them.

## The games

| Game | In short |
|---|---|
| Hide and seek | One team hides near a station. The others ask questions: radius, warmer or colder, same as me, closer than me, photos. Every answer gives the hiders cards that buy time or curse the seekers. The longest hiding time wins. |
| Claim the map | Travel between districts. Complete a challenge inside one to claim it; beat a claim to steal it. Most regions at the end wins. |
| Bingo | A shared board of challenges. Prove a square with a photo; the first full line wins. |

The rules are Wayfare's own, written for this app.

## Install

Download the APK from the latest [release](https://github.com/Letsmoe/wayfare/releases) or a
CI run, and open it on your phone. Android 8 or newer.

During a game Wayfare runs a location service with a permanent notification. Some phones (Xiaomi,
realme/OPPO, Samsung, Huawei) kill such services to save battery. The app's settings explain how
to exempt it on your phone.

## Build and run

You need JDK 21 and the Android SDK with NDK 29.0.14206865 and CMake 3.31.

```sh
./gradlew :android-app:installDebug      # build and install on a connected phone
./gradlew check                          # all lint and tests
./gradlew :simulator:test                # the engine's convergence tests and game scenarios
```

Point `local.properties` at your SDK (`sdk.dir=/path/to/Android/Sdk`) if `ANDROID_HOME` is not set.

## How it works

- [ARCHITECTURE.md](ARCHITECTURE.md): the design and the reasons for it.
- [DECISIONS.md](DECISIONS.md): what was chosen and why.
- [docs/game-authoring.md](docs/game-authoring.md): write your own game in Lua.
- [CONTRIBUTING.md](CONTRIBUTING.md): how to work on Wayfare.

## License

Apache-2.0, see [LICENSE](LICENSE). Lua is © Lua.org, PUC-Rio (MIT). Map data © OpenStreetMap
contributors (ODbL); map tiles by [OpenFreeMap](https://openfreemap.org).
