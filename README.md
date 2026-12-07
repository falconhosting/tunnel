# Falcon Tunnel

A Fabric mod for playing your singleplayer world with friends. Press Esc, click **Share World**, and you get an address like `quiet-fox.falconserver.io`. Friends join it from Multiplayer like any server, from anywhere, without the mod and without you port forwarding.

It's free, from [Falcon Hosting](https://falconhosting.co.uk/tunnel).

## Download

Grab the jar for your Minecraft version from [Releases](https://github.com/falconhosting/tunnel/releases) or from [falconhosting.co.uk/tunnel](https://falconhosting.co.uk/tunnel).

| Minecraft | Jar | Java |
|---|---|---|
| 1.20 – 1.20.1 | `+1.20.1` | 17 |
| 1.20.2 | `+1.20.2` | 17 |
| 1.20.3 – 1.20.4 | `+1.20.4` | 17 |
| 1.20.5 – 1.20.6 | `+1.20.6` | 21 |
| 1.21 – 1.21.1 | `+1.21.1` | 21 |
| 1.21.2 – 1.21.3 | `+1.21.3` | 21 |
| 1.21.4 | `+1.21.4` | 21 |
| 1.21.5 | `+1.21.5` | 21 |
| 1.21.6 | `+1.21.6` | 21 |
| 1.21.7 – 1.21.8 | `+1.21.8` | 21 |
| 1.21.9 | `+1.21.9` | 21 |
| 1.21.10 | `+1.21.10` | 21 |
| 1.21.11 | `+1.21.11` | 21 |
| 26.1 – 26.1.2 | `+26.1.2` | 25 |
| 26.2 | `+26.2` | 25 |
| 26.3 | `+26.3` | 25 |

Install [Fabric Loader](https://fabricmc.net/use/) and [Fabric API](https://modrinth.com/mod/fabric-api), then put the jar in your `mods` folder. Only the person sharing the world needs it.

## Using it

Open a world, press Esc and click **Share World**, then **Start Sharing**. Copy the address and send it to your friends.

**Players...** shows who's on, with a Kick button, and who's allowed in. To start with, only allowed players can join. Switch Who Can Join to anyone with the address if you'd rather not add everyone. You can also pick your friends' game mode and whether they get cheats.

When you stop sharing or leave the world, anyone who tries the address sees that you're offline. Sign in with a Falcon account to keep the same address every time and see your worlds on the website.

**Move to Falcon...** puts the world on a [Falcon Hosting](https://falconhosting.co.uk/minecraft) server, so friends can play while you're offline. Pick a server or start a free trial in your browser, and keep the game open while the world sends. Mods from Modrinth go with it. There's a [guide](https://falconhosting.co.uk/wiki/tutorials/move-your-singleplayer-world-to-a-server).

Everything is a command too:

| Command | Does |
|---|---|
| `/tunnel` | Opens Share World |
| `/tunnel start`, `/tunnel stop` | Starts or stops sharing |
| `/tunnel address` | Shows the address (click to copy) |
| `/tunnel players` | Who's on and who's allowed |
| `/tunnel allow <name>`, `/tunnel remove <name>` | Adds to or removes from the allowed list |
| `/tunnel kick <name>` | Kicks a player |
| `/tunnel who anyone`, `/tunnel who allowed` | Anyone with the address, or allowed players only |
| `/tunnel keep` | A link to keep this world's address |

The allowed list is the game's whitelist, so it's one list for all your worlds.

## Settings

`config/falcon-tunnel.json` is written the first time the game starts:

```json
{ "relay": "", "onlyAllowed": true, "gameMode": "survival", "allowCheats": false, "website": "" }
```

`onlyAllowed`, `gameMode` and `allowCheats` are the Share World choices, remembered between worlds. Leave `relay` and `website` empty. The mod only accepts Falcon's relay and website there, since it sends them your sign-in.

Your sign-in is kept in `falcon-tunnel/credentials.json` in the game folder, not in `config`, so it doesn't end up in modpack exports.

## Building

Gradle needs Java 25. It downloads Java 17 and 21 for the older Minecraft versions itself.

```sh
./gradlew :1.21.11:build      # one version, in versions/1.21.11/build/libs/
./gradlew buildAndCollect     # every version, in build/libs/<mod version>/
```

One codebase builds every version with [Stonecutter](https://stonecutter.kikugie.dev). Where Minecraft's code differs between versions, each version's lines sit side by side in `//? if` comments, mostly in `client/compat`. The source is kept at 1.21.11, so switch back to it before committing. The version list is in `settings.gradle.kts`, and each version's Fabric API and supported releases are in `stonecutter.properties.toml`.

`./gradlew build` runs the unit tests. `TunnelClientTest` also runs against a real relay when `FALCON_RELAY_DIR` points at one, and is skipped otherwise. From 1.21.4, `./gradlew :1.21.11:runClientGameTest` plays the whole thing in a real game (`src/gametest`), which needs a relay running on your machine. On older versions, `./gradlew :1.20.1:runClient -Psmoke` opens each of the mod's screens, takes a screenshot of each and quits.

## Code

| Where | What |
|---|---|
| `FalconTunnelClient` | The pause menu button, `/tunnel` commands and game events |
| `ShareScreen`, `PlayersScreen`, `AccountScreen`, `TunnelScreen` | The screens |
| `Sharing` | Starting and stopping, and the who-can-join choices |
| `Account` | Signing in and out |
| `Settings` | The config and credentials files |
| `Chat` | Chat messages and the clickable address |
| `WorldPlayers` | Who's on, the allowed list, kicks |
| `client/compat` | Differences between Minecraft versions |
| `core/TunnelClient` | The connection to the relay and the players' connections through it |
| `core/TunnelAccount` | Requests to the Falcon website |
| `core/TunnelConfig`, `core/TunnelCredentials` | `falcon-tunnel.json` and `credentials.json` |

`core` has no Minecraft code in it, so its tests run without the game.

## Licence

[GPL-3.0](LICENSE). Use it, change it and share it, as long as what you share stays open under the same licence.

The licence covers the code. It doesn't give you the Falcon Hosting or Falcon Tunnel names or logo: if you release your own version, give it your own name.
