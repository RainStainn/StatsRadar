# StatsRadar for Forge 1.8.9

StatsRadar as a regular Forge mod: Bed Wars stats right inside Minecraft, without the desktop app and without inject.

## Features

- **Tab list:** stats table with stars in Hypixel prestige colours, FKDR, BBLR, WLR, wins, winstreak (`?` when hidden), finals, beds, tags from six blacklists in one column and HP
- **Nametags:** stars and FKDR as an extra line above other players' names, and above your own in third person (F5). It follows Minecraft's own visibility rules, so there is no line for invisible players or hidden team names.
- **Auto `/who`** when a Bed Wars round starts
- **Chat notice** for strong opponents (by default over 400 stars or FKDR above 5; both limits can be changed in `/config`) for nicked players and for players blacklisted for cheating
- **`/statsbw <player>`** shows any player's Bed Wars stats and blacklist tags in your chat
- **`/check <player>`** asks your blacklists whether a player is reported for cheating
- **Neighbor teams:** the stats of the two teams next to yours in your chat when a round starts
- **Stats in chat:** stars and FKDR in front of messages from players in your lobby, visible only to you
- **`/srnote <player> <note>`** saves your own note about a player; it appears when you meet them again
- **Key reminder** about two hours before your 24-hour Hypixel key ends, and when Hypixel rejects it
- **`/config`** with one page each for the Tab columns and their order, blacklists, API keys, lobby alerts and appearance
- **Menu key:** choose a key under **Menu key** in `/config`; it then opens (and closes) the settings while you play

## Installation

1. Install [Forge 1.8.9](https://files.minecraftforge.net/net/minecraftforge/forge/index_1.8.9.html) (`11.15.1.2318`), or create a Forge 1.8.9 instance in a launcher such as the Modrinth App
2. Put `StatsRadar-Forge-<version>.jar` from the [releases](https://github.com/RainStainn/StatsRadar/releases) into the `mods` folder
3. Start Minecraft with the Forge profile (Java 8)

## Setup in game

- `/config` → **API keys …** → click the Hypixel field and paste your key (Ctrl+V); it is saved at once
- Hypixel key: open the [Hypixel Developer Dashboard](https://developer.hypixel.net/), click **Login**, then **Create API Key** under **Development Key** and **Copy Key**. Renew it every 24 hours with **Regenerate API Key**. Hypixel warns against using keys in third-party mods, so use it at your own risk.
- Blacklist keys are optional. Vega and Caramel work without one and are on from the start; the [main README](../README.md#api-keys-and-local-data) explains how to get keys for Urchin, Xadia, Watcher and Stain.

You can also use commands:

| Command | What it does |
|---|---|
| `/apikeycheck` | show how long your Hypixel key should still work, counted from when you entered it |
| `/srhelp` | list all commands in your chat |
| `/config` | open the settings |
| `/statsbw <player>` | show a player's Bed Wars stats and blacklist tags in your chat |
| `/check <player>` | ask your blacklists whether a player is reported for cheating |
| `/srnote <player> <note>` | save a note about a player; without a note it shows yours, `-` removes it |
| `/sradd <player> <reason>` | add a player to the Stain blacklist (Stain moderators only) |
| `/statsradar key <key>` | save your Hypixel API key |
| `/statsradar urchin <key>` | save your Urchin key |
| `/statsradar mode <overall\|solo\|doubles\|3s\|4s\|4v4>` | Bed Wars mode used for the stats |
| `/statsradar server <address>` | allow an extra Hypixel address (for example a proxy) |

If you also use the StatsRadar desktop app, you don't have to enter anything twice: the mod and the app read the same settings (`%LOCALAPPDATA%\BedwarsTab\settings.properties`).

## Privacy

- Keys are stored only on your PC and are never shown again in game.
- StatsRadar commands are handled locally by Forge and are never sent to the server.
- The mod asks the Hypixel API and the blacklists you set up for the players in your game and those you look up. For `/statsbw`, `/check` and `/srnote`, the name of a player who is not in your lobby is sent to Mojang to find their account. Your notes stay on your PC. No other data is sent.
- The mod is only active on Hypixel and on addresses you explicitly allow.

## Hypixel rules

Hypixel treats stats overlays and automatic `/who` as "use at your own risk". StatsRadar only shows publicly available stats and changes neither gameplay nor network packets.

## Building

Requirement: JDK 17 (for Gradle). Gradle downloads the Java 8 JDK for the mod by itself.

```bash
cd forge
gradlew build
```

The finished jar is in `forge/build/libs/`. `gradlew runClient` starts Forge 1.8.9 for testing with its own data folder (`forge/run/statsradar-data`), so your real settings stay untouched.

## How it is built

The mod shares its stats logic with the desktop app (Hypixel and blacklist requests, prestige colours, round detection, settings): Gradle compiles it straight from `../src`, so those files must stay Java 8 compatible. Inside the mod jar they live in their own package (`local.bedwarstab.forge.shared`), so they can never clash with other programs. Gson is bundled as well (Apache License 2.0, licence in `META-INF/licenses/gson`).
