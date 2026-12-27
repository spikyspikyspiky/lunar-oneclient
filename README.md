# Lunar Cosmetics for OneClient

An unofficial client-side mod for OneClient's Minecraft 1.8.9 (Fabric, Ornithe). It shows Lunar Client player
icons, cosmetics and emotes, and lets you manage your own Lunar Locker. It is a port of Lunar Forge Viewer
0.2.0-beta.1. See [DESIGN.md](DESIGN.md) for what changed and why.

## Install

1. In OneClient, open the 1.8.9 Fabric instance and open its mods folder.
2. Drop `lunar-oneclient-<version>.jar` in. It needs OneConfig 1.9 or newer, which OneClient already bundles.
3. Launch while signed in to your Minecraft account and join a server. On the first launch the mod
   downloads Lunar's cosmetic catalog (about 5 MB, then cached), so cosmetics take a few seconds to appear.

## Updates

From 0.2.0 the mod updates itself. At launch, at most every six hours, it asks this repository's GitHub releases for a
newer version. A newer jar is only accepted with a valid signature from the release key, whose public half is built
into the mod. It downloads in the background, a toast says "Lunar Cosmetics updated, restart to apply", and the new jar
replaces the old one in the mods folder when the game closes. The file keeps its old name; OneClient picks up the new
jar at the next launch. Turn **Auto-update** off on the Lunar Cosmetics page (Updates) to stop it; with the mod switched off it doesn't
update either. Updates are logged
to the game log, and the swap to `config/lunarviewer/update/swap.log`. Versions before 0.2.0 have to be replaced by hand
once.

## Using it

- **Hold B** for the emote wheel. Point at an emote and release to play it, or click it (Esc also plays the one
  you point at, as in Lunar). The Locker and wheel keep their size across GUI scales, as Lunar's do. You can keep
  walking while the wheel is open. As in Lunar, playing an emote in first person switches to third person
  until it ends; sneaking, using an item, swinging (attacking or placing a block) or taking damage ends your
  emote, emotes that stop on movement also end when you move, and you can't emote while sneaking or riding
  (you can in water). With Emotes switched off, Lunar plays nothing and says "Emotes currently not shown."
  Jams play while their emote lasts, at the player, with Play Jams on.
- **Locker.** Use the **Open Locker** button on the Lunar Cosmetics page in OneConfig (Right Shift, then
  Mods), in a world or from the main menu, or the
  "Equip Emotes" button on the wheel. The Locker has no default key, because Right Shift
  opens OneConfig. You can bind one on the page's Keybinds tab.
- In the Locker, click a cosmetic to preview it on your own player (drag to turn, scroll to zoom), then
  press Equip or Unequip, or double-click it. Right-click a cosmetic to equip, favourite or open its settings
  (Cloth Cloak needs Lunar+). Hover a worn cosmetic in the preview to see its name and outline, and click it to
  select it; the eye button hides the outlines and the shirt button lists what you wear. The button at the
  preview's top left picks the tool your preview holds. The arrows next to ? make the Locker a window you can
  drag by its header and resize from its corner. The funnel filters by colour, tag and type. As in Lunar, equipping
  something that can't be worn together with what you wear takes the other item off and says so; the Equip
  button's tooltip tells you first. Expired cosmetics stay listed with a padlock unless Hide Locked Cosmetics is on.
- **Fits** are Lunar's outfits: create, apply (with the outfit's badge and skin), rename, favourite and delete
  them; right-click an outfit for its menu. The arrows on the outfit card open Switch Outfit, a quicker picker.
  Skin Changer previews a skin against Lunar's World, Nether or End backdrop.
- **Sprays.** Hold **Y** for the spray wheel and release over a spray to place it where you look. Spray Keys
  1-8 (unbound) let you aim first: hold to see where it goes, scroll to turn it, release to place. Remove Spray
  (unbound) takes your spray off again. Equip sprays on the Locker's Sprays tab (double-click or drag them into
  the eight slots). You need to own sprays on your Lunar account; others see them through Lunar.
- **Key clashes.** B and Y are Lunar's own defaults, so they stay. In OneClient, Y also triggers PolyPlus's "Accept
  Duo Emote". If that gets in the way, rebind either key in OneConfig (this mod's page, Keybinds tab, or PolyPlus's).
- The Lunar Cosmetics page also has Lunar's display settings: separate Tab and nametag icon and badge
  switches, Cosmetics Visibility (Everyone or Mine), a show switch per cosmetic type (these hide your own too),
  Show Cloth Cloaks, Scale Hat With Headwear, Hide Locked Cosmetics, emote, jam and spray options (Always Snap
  Sprays), Show Lunar Icons on Right for Tab, and emote and spray keys.
- Messages appear as Lunar's toasts in the top-right corner.
- The mod adds no chat commands. F3 shows the connection status.
- If the Locker can't sign in or load, it says why (for example "Couldn't sign in to Lunar: ...") instead
  of showing an empty inventory. Sign-in, Locker loads and disconnects are logged to the game log
  (`logs/latest.log`) under "Lunar Cosmetics". Account names appear there; tokens never do.
- Switching accounts in OneClient while the game runs signs the mod in again as the new account.
- The mod presents your installed Lunar Client's game version, and the newest launcher version among your
  install, its built-in one and Lunar's public release feed (checked on Lunar's website at most once a day). If sign-in
  fails with HTTP 403, the Locker says so and the mod needs an update.

The Locker works on your own Lunar account. Equipping cosmetics, editing emote slots, playing emotes and
applying skins can change your account, and other players can see the result.

On macOS the mod also keeps Cmd+W and Cmd+Q from closing the game. With a key bound to Command, such as zoom,
pressing W or Q while holding it would otherwise quit mid-match. The window's close button and the game's Quit still
work, except within a second of using Command, when the first click is ignored. This is always on, even with the
mod switched off. Each close request is logged ("Close request ...").

It also repairs EvergreenHUD's Media Player on macOS. macOS's temp cleanup can delete part of the song reader that
HUD unpacks, which leaves the HUD hidden; at startup a damaged copy is removed so EvergreenHUD unpacks a fresh one.

## Troubleshooting

If cosmetics look broken (torn pieces, parts in the wrong place), the Lunar Cosmetics page in OneConfig has a
Troubleshooting section:

- **GPU Skinning** (on by default). Animated cosmetics are moved by your graphics card. Turn it off to have them
  moved by the game instead. If that fixes it, say so when you report it.
- **Rendering Diagnostics** (off by default). Turn it on, then play until the problem shows. The mod then checks
  what other mods leave behind before each cosmetic draws. It slows rendering a little, so turn it off afterwards.
- **Copy Diagnostics.** Press it and paste the result into Discord. It lists your graphics card and driver, a few
  mod settings, what Rendering Diagnostics found and what the players around you wear. It holds no login details;
  the only names in it are the players'. If the report is too long for one message, the copy is cut and the
  whole report is saved as `config/lunarviewer/diagnostics.txt`.

## Privacy and connections

The mod signs in with the Minecraft session of whoever runs it, through the official Minecraft session
service, the way Lunar's game does, and like Lunar's game it connects at launch (the main menu included) and stays connected while the game runs. It sends that account's UUID, name and a sign-in proof to Lunar, and in
the handshake your OS, its version, your CPU architecture, your Minecraft language and your graphics card's
OpenGL extensions, as Lunar does. Tokens stay in memory. It subscribes to the players around you to get their
cosmetics, so using it can mark your account as connected to Lunar. Once per launch it asks Lunar's launch API
which asset index is current and loads Lunar's jam catalog, sending the mod's own installation ID (a random UUID kept in `config/lunarviewer`) (and, for the
index, your OS, architecture and the launcher version; no account data). The index, the cosmetic catalogs and
the assets download from Lunar's CDN into `config/lunarviewer`; jam music streams from the links Lunar's server
gives. The jam catalog is cached there for when it can't be fetched. Saved skins also live under
`config/lunarviewer`; the mod reads Lunar's own `saved_skins.json` too, so outfits keep skins saved in Lunar. Adding a
skin by name looks the player up through Minecraft's own profile service, and the gift tooltip loads the gifter's head
through Minecraft's session service, as vanilla player heads do. The self-updater asks GitHub's API for this repository's latest release
and downloads release files from GitHub; it sends nothing but a generic User-Agent. The mod has no telemetry of its own.

This project is not affiliated with or endorsed by Lunar Client or Polyfrost. Lunar names and UI assets
belong to their owners. Notices for the bundled libraries (Java-WebSocket, JLayer) and the DM Sans font are
in `META-INF/licenses` inside the jar.

## Build

Requires JDK 25. Gradle downloads Minecraft, Ornithe's Feather mappings, OneConfig and the libraries.

```sh
JAVA_HOME=/path/to/jdk-25 ./gradlew build      # build/libs/lunar-oneclient-<version>.jar, runs lunarTest
JAVA_HOME=/path/to/jdk-25 ./gradlew lunarTest  # the viewer's tests only
JAVA_HOME=/path/to/jdk-25 ./gradlew probeJar   # test-only bench probe, build/probe/ (never ship it)
JAVA_HOME=/path/to/jdk-25 ./gradlew lunarDiff  # compare against installed Lunar's classes (skips without Lunar)
```

Releases are signed with a key that never leaves the maintainer's machine: bump `mod_version` in `gradle.properties`,
build, then `GH_TOKEN=... tools/release.sh OWNER/lunar-oneclient build/libs/lunar-oneclient-<version>.jar <version>`
(`tools/Sign.java` makes the key and the signature).
