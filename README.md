# Lunar Cosmetics for OneClient

An unofficial client-side mod for OneClient's Minecraft 1.8.9 (Fabric, Ornithe). It shows Lunar Client player
icons, cosmetics and emotes, and lets you manage your own Lunar Locker. It is a port of Lunar Forge Viewer
0.2.0-beta.1. See [DESIGN.md](DESIGN.md) for what changed and why.

## Install

1. In OneClient, open the 1.8.9 Fabric instance and open its mods folder.
2. Drop `lunar-oneclient-0.1.0.jar` in. It needs OneConfig 1.9 or newer, which OneClient already bundles.
3. Launch while signed in to your Minecraft account and join a server. The first cosmetic downloads take a
   few seconds.

## Using it

- **Hold B** for the emote wheel. Point at an emote and release to play it. Attack, use, sneak or jump
  cancels your emote.
- **Locker.** Use the **Open Locker** button on the Lunar Cosmetics page in OneConfig (Right Shift, then
  Mods) or the "Equip Emotes" button on the wheel. The Locker has no default key, because Right Shift
  opens OneConfig. You can bind one on the page's Keybinds tab.
- The Lunar Cosmetics page also has display toggles, emote and jam volume, and emote slot keys.
- The mod adds no chat commands. F3 shows the connection status.
- If the Locker can't sign in or load, it says why (for example "Couldn't sign in to Lunar: ...") instead
  of showing an empty inventory. Sign-in, Locker loads and disconnects are logged to the game log
  (`logs/latest.log`) under "Lunar Cosmetics". Account names appear there; tokens never do.
- Switching accounts in OneClient while the game runs signs the mod in again as the new account.
- The mod presents the newest Lunar launcher version it can find: its built-in one, your installed Lunar
  Client's, or Lunar's current release (read once per launch from Lunar's own download link and update
  feed). If sign-in still fails with HTTP 403, the Locker says so and the mod needs an update.

The Locker works on your own Lunar account. Equipping cosmetics, editing emote slots, playing emotes and
applying skins can change your account, and other players can see the result.

## Privacy and connections

The mod signs in with the Minecraft session of whoever runs it, through the official Minecraft session
service. It sends that account's UUID, name and a sign-in proof to Lunar. Tokens stay in memory. It
subscribes to nearby players' IDs to get their cosmetics, so using it can mark your account as connected to
Lunar. Assets download from Lunar's CDN into `config/lunarviewer/assets`. Once per launch it asks Lunar's
download link and update feed for the current launcher version (no account data). Saved skins also live under
`config/lunarviewer`. The mod has no telemetry of its own.

This project is not affiliated with or endorsed by Lunar Client or Polyfrost. Lunar names and UI assets
belong to their owners. Bundled library and font notices are in `META-INF/licenses` inside the jar.

## Build

Requires JDK 25. Gradle downloads Minecraft, Ornithe, OneConfig, MCP mappings (SHA-256 pinned) and the
libraries.

```sh
JAVA_HOME=/path/to/jdk-25 ./gradlew build      # build/libs/lunar-oneclient-<version>.jar, runs lunarTest
JAVA_HOME=/path/to/jdk-25 ./gradlew lunarTest  # the viewer's tests only
JAVA_HOME=/path/to/jdk-25 ./gradlew probeJar   # test-only bench probe, build/probe/ (never ship it)
```
