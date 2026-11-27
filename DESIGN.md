# Design notes

This is a port of the Forge 1.8.9 Lunar viewer to OneClient's 1.8.9 Fabric instance (Ornithe mappings,
Pylon/LWJGL 3, OneConfig 1.9). The goal was a port, not a rewrite: the viewer logic is unchanged, and only
the Forge glue was replaced. Each choice below says why.

## Build: MCP names on Ornithe

The Forge source uses MCP names everywhere (about 1,200 Minecraft references). Rewriting it to Feather names
would touch nearly every file. Instead, `build.gradle.kts` generates a Loom mappings jar whose `named`
namespace is MCP stable_22. It composes Ornithe's calamus gen2 intermediary (official to intermediary) with
MCP's `joined.srg` and CSVs (official to srg to name). The inputs are SHA-256 pinned. Loom then compiles the
old source as-is and remaps the jar, mixins included, to intermediary names. Only one source line needed a
real change: `glMultMatrix(DoubleBuffer)` became `glMultMatrixd`, because the build compiles against Pylon's
LWJGL 3 API.

The code targets Java 21 because OneConfig's artifacts require it. OneClient runs Java 25.

Java-WebSocket, JLayer and TwelveMonkeys WebP ship as Fabric nested jars, so the release is still one jar.
OneConfig also bundles TwelveMonkeys, and the loader keeps the newer copy.

## Forge glue to mixins

| Forge | Here |
|---|---|
| ASM coremod (`Transformer`) | One mixin per hooked method in `lunarviewer.mixin`, same hook points |
| `ClientTickEvent` END | `Minecraft.runTick` TAIL |
| `MouseEvent` / `KeyInputEvent` emote cancel | `KeyBinding.onTick` HEAD. Vanilla calls it for every key and mouse press when no screen is open, the same filter the Forge handlers had |
| `WorldEvent.Unload` | `Minecraft.loadWorld` HEAD while a world is loaded |
| `RenderWorldLastEvent` | `EntityRenderer.renderWorldPass` at the `"hand"` profiler section, where Forge fires it |
| F3 `RenderGameOverlayEvent.Text` | `GuiOverlayDebug.call` RETURN |
| Reflection with SRG names (`addLayer`, `NetworkPlayerInfo` skin fields) | Mixin accessors |
| `ClientRegistry` keybinds | OneConfig keybinds (below) |
| `ClientCommandHandler` | Removed. The port has no chat commands (below) |

All 14 mixins use `defaultRequire: 1`, so a missing target fails at load time instead of failing silently.

## OneConfig page

The mod has one OneConfig page, "Lunar Cosmetics", in the Visuals category, with the Lunar logo as its icon.

- **General tab.** The Locker section comes first: a short note on what signing in means, then an **Open
  Locker** button. Display and Audio follow. OneConfig lists fields before `@Button` methods, so the `@Info`
  field in the Locker subcategory is what puts the button at the top. `@Primary` only works on accordions and
  submenus, not at page level.
- **Keybinds tab.** Open Locker, Emote Wheel and Emote Slots 1 to 8.
- **Display.** "Lunar Icons" turns off the logo and badge in Tab and on nametags. "Lunar Cosmetics" turns off
  other players' cosmetics and emotes. Your own always render, because the Locker previews depend on them.
- **Audio.** These are the Forge Locker settings (your volume, other players' volume, play jams), stored by
  OneConfig now. The Locker's own Settings tab and the wheel's jam toggle read and write the same values.

On the first world join, a OneConfig notification says where the wheel and the Locker are. It shows once.

## Keybinds

- **Open Locker: unbound by default.** Lunar uses Right Shift, but in OneClient Right Shift opens OneConfig
  (`oneConfigKeybind`). That is the most-used key in the client, so I didn't take it. The Locker is reachable
  without a key in two ways: the OneConfig page button and the emote wheel's "Equip Emotes" button.
- **Emote Wheel: hold B.** This is Lunar's default, so Lunar players already know it. B is unbound in vanilla
  1.8.9. I checked the user's options and OneConfig keybind configs (OneConfig, Keyyyyyyyy, PolyZoom,
  Freelook, PolySprint) and found nothing on B. OneConfig shows conflicts if a user binds something else there.
- **Emote slots 1 to 8: unbound,** as in the Forge mod.
- The wheel bind is built with `inScreens()`, so its release still arrives while the wheel screen is open. The
  wheel uses that release to play the hovered emote. Only a press with no screen open opens the wheel. The
  Locker and slot binds use OneConfig's default not-in-screens bind.
- OneConfig on Pylon uses SDL scancodes (`getKeyB()` returns 5), not LWJGL 2 codes. Hold state therefore
  comes from the bind's callback. The code never calls `Keyboard.isKeyDown` with OneConfig codes.
- The Locker's Settings tab shows the current binds. Clicking one opens this mod's OneConfig page instead of
  running a second rebinding UI.

## No chat commands

The Forge `/lunarviewer` command is gone. Its `locker` and `settings` subcommands duplicated the OneConfig
button, the wheel and the OneConfig page. The nearby-player listing was a debug aid; the F3 line still
shows connection status. OneConfig 1.9 also failed to register the command ("Command node ... is null").

## Account switches and failures

OneClient can switch accounts in-game by replacing `Minecraft.getSession()`. Every tick, `Viewer` compares
the session's player ID with the last one (`AccountWatch`). On a change it calls `Backend.stop()`, which
closes the socket, drops all received cosmetics, outfits and the Locker, and clears the 60-second retry
delay, so the next in-world tick signs in as the new account. Saved skins stay; the applied-skin marker
resets.

The mod logs through SLF4J as "Lunar Cosmetics", which reaches `latest.log`. `System.out` doesn't in
OneClient. It logs sign-in start, success and failure (account name only), connection close codes and
reasons, and Locker load counts or failures. While the inventory isn't loaded, `Locker.problem()` gives
the Locker a status line ("Connecting to Lunar...", "Couldn't sign in to Lunar: <reason>", "Loading your
Locker...") in place of "You don't own any ... yet".

## Launcher version

The mod signs in as Lunar's launcher, and Lunar's authenticator refuses launcher versions below a minimum
with HTTP 403. 3.7.17-ow and 3.5.20-ow were refused in November 2026, so the version can't stay hardcoded.
`LauncherVersion` is the only source for the User-Agent (`Backend.agent()`) and the handshake's launcher
field. It uses the newest of these three sources, compared as dotted numbers and always with the `-ow` suffix:

- **Baked default** (`3.7.40-ow`). Always present.
- **Local Lunar Client install.** Most users have one. macOS reads `CFBundleShortVersionString` from
  `Lunar Client.app/Contents/Info.plist` in `/Applications` or `~/Applications`. Windows reads `version`
  from `package.json` inside `%LOCALAPPDATA%\Programs\lunarclient\resources\app.asar`, and Linux from
  `/opt/lunarclient/resources/app.asar`. The asar index is a short JSON header, which is simpler than
  parsing exe version resources. An unreadable install is skipped.

- **Lunar's release feed.** Once per launch, on the sign-in thread, the mod asks the website's download
  link (`api.lunarclientprod.com/site/download?os=macos`) where it redirects, without following it. The
  target is an installer inside the current release folder, whose path changes between builds, so nothing
  rotating is hardcoded. It reads `version:` from that folder's `latest-ow.yml`, the launcher's own update
  feed, or else the version in the installer's file name. 3-second timeouts; any failure keeps the local
  choice. It sends no account data.

When the version or its source changes, it's logged ("Presenting as Lunar launcher 3.7.40-ow (baked
default)"). On a 403 the Locker shows "Couldn't sign in to
Lunar: ... (HTTP 403); the mod may need an update". That only happens if every source is behind
Lunar's minimum, so bump the baked default and release a new jar. It never guesses version numbers.

## Locker text and icons

The Forge Locker rasterized DM Sans once at 40 px and drew it scaled with linear filtering, which looks
soft on Retina and at most GUI scales. Now `PixelGrid` reads the live modelview, projection and viewport,
which covers Retina density, GUI scale and the Locker's own scale. `LockerUi.text` rasterizes an atlas at
the text's real pixel size (cached per weight and size) and snaps each glyph origin to a whole pixel, so
texels map 1:1 to pixels. Layout still uses the 40 px advances, so widths and positions are unchanged.
Icons get the same treatment: each PNG is resampled once per pixel size (premultiplied, halving steps)
and drawn pixel-aligned.

## Coexisting with OneClient's mods

- **Capes.** A player with a Lunar cape gets only the Lunar cape. `LayerCapeMixin` cancels the cape layer for
  that player. LegacyWaveyCapes replaces the same method from its own HEAD inject. HEAD callbacks run in the
  order mixins apply, lowest priority first, so ours uses priority 500 against WaveyCapes' 1000. I confirmed
  the order in the exported transformed class on the bench box: our check runs, then WaveyCapes. Poly+ capes
  and cera's OptiFine capes go through the same layer and get the same treatment. Players without a Lunar
  cape are untouched.
- **LegacySkinLayers.** Its 3D layers render from `ModelRenderer.render`. During an emote, the viewer
  replaces `ModelPlayer.render` with the emote model, so the 3D layers don't float in the rest pose. Outside
  emotes, `SkinVisibility` hides covered parts the same way it did on Forge.
- **Poly+.** Its Tab badges wrap the Tab list's `getStringWidth`/`drawString` calls and pass the name string
  through unchanged, so the Poly+ badge and the Lunar logo sit side by side. Poly+ has its own cosmetics and
  emotes. A player with both kinds can show both, and nothing tries to merge them.
- **Argentum** batches entity rendering. The bench check rendered GEK hats, pets and backpacks, an animated
  WebP cloak and an emote through it without errors.

## Kept from the Forge mod on purpose

- The Lunar handshake still identifies as "Lunar Forge Viewer 0.2.0-beta.1" (`Backend.HANDSHAKE_VERSION`), so
  Lunar's services see the same client the Forge mod was tested with.
- The asset cache and saved skins stay in `config/lunarviewer/`. The Forge `lunarviewer-locker.properties`
  file isn't read. Those settings live in OneConfig now.

## Testing

- `./gradlew lunarTest` runs the Forge viewer's main-method tests, plus `AccountWatchTest` and pixel-grid
  checks in `LockerUiTest`, on the MCP-named Minecraft classpath.
  `EmoteLifecycleTest` now drives `Viewer.keyPressed` the way vanilla's `KeyBinding.onTick` does. The Forge
  `TransformTest` and `ArtifactLinkageTest` were dropped, because they tested the coremod and the Forge
  artifact.
- `src/probe` builds a separate test-only mod (`./gradlew probeJar`, output in `build/probe/`). The bench
  harness adds it next to the release jar and uses it to equip synthetic cosmetics and an emote offline,
  through the same entry points the Lunar websocket uses. It is never part of the release jar.
