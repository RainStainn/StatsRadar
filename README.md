<div align="center">
  <img src="assets/statsradar-logo.png" alt="StatsRadar" width="240">
  <h1>StatsRadar</h1>
  <p>Your lobby. Your stats. At a glance.</p>
  <p>Bedwars statistics right in the Minecraft player list.</p>
  <p><a href="https://rainstainn.github.io/StatsRadar/"><b>Website</b></a> · <a href="https://github.com/RainStainn/StatsRadar/releases/latest"><b>Download</b></a></p>
</div>

## Download

Get the installer **StatsRadar_…_x64-setup.exe** from [Releases](https://github.com/RainStainn/StatsRadar/releases).
About 3 MB, installs for your Windows account only (no admin rights), with a Start menu entry and uninstall via Windows Settings. **Updates arrive automatically:** when a new version is out, the app tells you at start and installs it with one click. Every update is digitally signed and verified before it is installed.

Since version 0.4 the app is written in Rust (Tauri) and starts in well under a second. It no longer ships Java, because Minecraft brings its own. Requirements: Windows 10/11 (64-bit, WebView2 is already included), Badlion and Minecraft **1.8.9**.

**Forge 1.8.9 instead of Badlion?** The Forge mod `StatsRadar-Forge-….jar` is on the [Releases](https://github.com/RainStainn/StatsRadar/releases) page too; see [forge/README.md](forge/README.md).

You only need the installer from Releases. The folders here contain source code, tests, artwork and build tools for development.

![StatsRadar desktop app](docs/img/app.png)

## Features

- Ordered Tab table with tag/stars, name, FKDR, BBLR, WLR, wins, winstreak and more selectable stats. Players can hide their winstreak; it then shows `?`.
- Hypixel prestige colours for stars, from 0 to 10,000+.
- An extra line with stars and FKDR above every player's nametag; the normal name stays unchanged.
- Colour tiers for stat values; blacklist tags and HP on the far right.
- **Six blacklists** in one column. Vega and Caramel work without a key; Urchin, Xadia, Watcher and Stain need your own. The letters behind a tag show who reported it, for example `CHEAT UX`; `?` marks unverified reports. Each list can be switched off.
- **`/config`** in game with one page each for the Tab columns and their order, blacklists, API keys, lobby alerts and appearance. Set a **Menu key** there to open the settings with one key press.
- Automatic **`/who`** when a Bedwars round starts, plus `[StatsRadar]` chat alerts for strong players (by default above 400 stars or FKDR 5), nicked players and players blacklisted for cheating.
- **`/statsbw <player>`** shows any player's Bed Wars stats and blacklist tags in your chat.
- **`/check <player>`** asks your blacklists whether a player is reported for cheating. It cannot detect cheats by itself.
- **`/denick <nick>`** searches Denicker and TrickAPI for the player behind a nick; the Windows app also looks up nicks in the Tab list. Off until you enter a key for one of them under `/config` → **API keys**. Identifying nicked players is against Hypixel's API policy. Use it at your own risk.
- **Neighbor teams:** when a round starts, the stats of the two teams next to yours appear in your chat.
- **Stats in chat:** stars and FKDR in front of messages from players in your lobby. Only you see them. Both can be switched off in `/config` → **Lobby alerts**.
- **`/srnote <player> <note>`** saves your own note about a player, only on your PC. It appears in your chat when you meet them again; `-` as the note removes it.
- A **reminder** in chat about two hours before your 24-hour Hypixel key ends, and when Hypixel rejects it.
- **`/srhelp`** lists all StatsRadar commands in your chat.
- Masked API key fields; keys can be changed while you play.
- **Inject** and **Deactivate** for a prepared game session.
- Optional additional Hypixel server addresses for proxies.
- Clean black design with a green accent and Windows window controls.

## Get your Hypixel API key

1. Open the [Hypixel Developer Dashboard](https://developer.hypixel.net/), click **Login** and sign in with your Hypixel account.
2. In the dashboard, find **Development Key** and click **Create API Key**.
3. Click **Copy Key** and paste the key into StatsRadar.
4. Renew it every 24 hours: click **Regenerate API Key** and paste the new key. The dashboard shows when yours expires.

Treat the key like a password. Hypixel's dashboard warns against using keys in third-party mods, so use it at your own risk.

## Quick start

1. Download and run the installer, then open StatsRadar.
2. Enter your own Hypixel API key, optionally your blacklist keys, and click **Save**.
3. Either click **Start Badlion** in StatsRadar, or turn on **Always start Badlion with StatsRadar** and start Badlion as usual.
4. Start Minecraft **1.8.9**, click **Inject** in StatsRadar and press **Tab** on Hypixel.
5. Adjust the display with **`/config`**.

Badlion blocks connecting to a game that is already running, and StatsRadar does not bypass that block. That is why StatsRadar is loaded when the game starts: either via **Start Badlion** in the app, or permanently via the **Always start Badlion with StatsRadar** switch – then Badlion's own shortcut is enough and Inject works as soon as Minecraft is running. The switch applies to all Java programs of your Windows account; please turn it off before removing StatsRadar. After an update, restart Minecraft once.

## API keys and local data

**The download and the source code contain no personal API keys.** Everyone uses their own. Hypixel keys expire and have to be renewed every 24 hours on the [Hypixel Developer Dashboard](https://developer.hypixel.net/); paste the new one into the app or `/config`, no restart needed.

Settings are stored in `%LOCALAPPDATA%\BedwarsTab\settings.properties`, the in-game part in `%LOCALAPPDATA%\BedwarsTab\app`. Keys are masked in the input fields but stored as plain text in the local settings file. Do not upload or share this file or your logs.

Hypixel keys are used for stats requests to Hypixel. Every active blacklist is asked for the tags of the players in your game, so it receives their Minecraft UUIDs and, like any web service, sees your IP address. Vega and Caramel are active from the start because they need no key; turn them off in `/config` → **Blacklists** if you do not want that. If you enter a Denicker or TrickAPI key, the nicks you look up and the nicks in your Tab list are sent to that service. A tag is a provider's marking and not proof of cheating on its own.

| Blacklist | Letter | How to get a key |
|---|---|---|
| [Urchin](https://urchin.gg/) | U | Discord server linked on the website, `/dashboard` |
| [Xadia](https://xadia.club/) | X | Discord server linked on the website, `/key generate` |
| [Watcher](https://www.watchertag.com/) | W | Discord server linked on the website, `/dashboard` |
| [Stain](https://api.stainbot.workers.dev/docs) | S | Discord server linked in its documentation, `/apikey create` |
| [Vega](https://api.bordic.xyz/) | V | no key needed |
| [Caramel](https://foo.aurevelle.men/docs) | C | no key needed |

## Status

Made for Badlion 1.8.9. A Badlion update can change the integration; if something stops working, check for a new version.

The installer is not code-signed yet, so Windows SmartScreen may ask once ("More info" → "Run anyway"). Every download comes with a SHA-256 file for comparison. Updates are additionally signed with the StatsRadar update key.

## Development

Build, requirements and tests: [docs/BUILD.md](docs/BUILD.md).
The desktop app lives in [`desktop/`](desktop) (Rust/Tauri, UI in HTML/CSS). `tools\desktop.ps1` builds and tests the in-game Java part, runs the Rust tests, creates the signed installer and `latest.json` for automatic updates, and checks the signature against the app's public key. Requirements: Rust (`winget install Rustlang.Rustup`), Visual Studio Build Tools with C++, Node.js and the private update key in `%USERPROFILE%\.tauri\statsrader-updater.key` (never in the repository).

Third-party components: [desktop/THIRD-PARTY.txt](desktop/THIRD-PARTY.txt) (desktop app since 0.4) and [packaging/THIRD-PARTY.txt](packaging/THIRD-PARTY.txt) (former Java app).

Badlion, Minecraft and OptiFine client files are not included. StatsRadar is not an official product of Badlion, Hypixel, Mojang or any of the blacklists.
