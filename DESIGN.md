# Design notes

This is a port of the Forge 1.8.9 Lunar viewer to OneClient's 1.8.9 Fabric instance (Ornithe mappings,
Pylon/LWJGL 3, OneConfig 1.9). The goal was a port, not a rewrite: the viewer logic is unchanged, and only
the Forge glue was replaced. Each choice below says why.

## Build: Feather names on Ornithe

The source uses Ornithe's Feather names (`ploceus.featherMappings`, build 2, the same build OneConfig uses),
like OneClient's Polyfrost mods: `net.minecraft.client.render.entity.PlayerRenderer`, `Minecraft.getInstance()`
and so on. Loom remaps the jar, mixins included, to Ornithe's gen2 intermediary names.

The Forge source used MCP names, and the first version of this port compiled it unchanged against a
generated MCP-to-intermediary mappings jar. The source was then migrated once with Loom's `migrateMappings`
(main, test and probe). Mercury doesn't touch reflection strings, so the tests' field names were fixed by
hand, and a field renamed to the same name as a local (`rotationYaw` to `yaw` in `Companion`) needed
`this.`. The remapped jar was then compared, class by class with `javap`, against the MCP build: apart from
the layers' `render` method name and three mixin targets that now spell out their descriptor, the bytecode
is the same. The mixin classes were renamed after their Feather targets (`EntityRendererMixin`, `PlayerInfoAccessor`, ...).

The code targets Java 21 because OneConfig's artifacts require it. OneClient runs Java 25.

Java-WebSocket and JLayer ship as Fabric nested jars, so the release is still one jar. WebP decoding uses
TwelveMonkeys 3.15.3, which every OneConfig 1.9.x release nests, so the mod doesn't bundle its own copy and
depends on OneConfig 1.9.0 or newer.

## Forge glue to mixins

| Forge | Here |
|---|---|
| ASM coremod (`Transformer`) | Mixins in `lunarviewer.mixin`. Tab, nametags and armor moved to other hook points for mod compatibility (below) |
| `ClientTickEvent` END | `Minecraft.tick` TAIL |
| `MouseEvent` / `KeyInputEvent` emote cancel | Removed. Emotes end on Lunar's own rules, checked every tick (below) |
| `WorldEvent.Unload` | `Minecraft.setWorld` HEAD while a world is loaded |
| `RenderWorldLastEvent` | `GameRenderer.render(IFJ)V` (MCP's `renderWorldPass`) at the `"hand"` profiler section, where Forge fires it |
| F3 `RenderGameOverlayEvent.Text` | `DebugOverlay.getGameInfo` RETURN |
| Reflection with SRG names (`addLayer`, `PlayerInfo` skin fields), `GameRenderer.loadShader` and the sound manager lookup | Mixin accessors. The sound system field's type is a private class an accessor can't name, so `LunarAudio` still finds that one field by type |
| `ForgeHooksClient.getArmorTexture` for emote armor | Vanilla armor texture paths |
| `ClientRegistry` keybinds | OneConfig keybinds (below) |
| `ClientCommandHandler` | Removed. The port has no chat commands (below) |

All mixins use `defaultRequire: 1`, so a missing target fails at load time instead of failing silently.

## OneConfig page

The mod has one OneConfig page, "Lunar Cosmetics", in the Visuals category, with the Lunar logo as its icon.

- **General tab.** The Locker section comes first: a short note on what signing in means, then an **Open
  Locker** button. Lunar's Cosmetic, Emote and Sprays groups follow, then Lunar's Tab option. OneConfig lists
  fields before `@Button` methods, so the `@Info` field in the Locker subcategory is what puts the button at the
  top. `@Primary` only works on accordions and submenus, not at page level.
- **Keybinds tab.** Open Locker, Emote Wheel, Lunar's "Emote Keys" group (Emote Key One to Eight), and Lunar's spray binds: Spray Wheel, Spray Key
  One to Eight, Spray Snap Keybind and Remove Spray Keybind.
- The groups copy Lunar's General settings (checked in real Lunar's menu, stage 2), with its labels,
  descriptions, defaults and order. OneConfig shows them one per row where Lunar uses two columns.
  - **Cosmetic:** Show Tab Icon, Show Nametag Icon, Show Tab Badge, Show Nametag Badge, Show Cloth Cloaks
    (Lunar's `renderClothCloaks`: off draws every cloth cloak flat, for performance), Scale Hat With Headwear,
    Cosmetics Visibility (Everyone or Mine), then one "Show ..." switch per cosmetic type (`CosmeticType`).
    Lunar's type switches nest: Hats sit under Headwear (All), Wristwear and Shields under Backpacks, and a
    type shows only if its parents do. They hide those types on your own player too (real Lunar shows your
    vanilla or OptiFine cape when Show Cloaks is off, and so does the mod), and in the Locker's loadout preview,
    except for the item you've selected. Locker tiles always show their item.
  - **Emote:** Emotes (yours and others'), Emote Particles, Jams with Own Volume and Others' Volume. The Locker's
    Settings modal and the wheel's jam toggle read and write the same values.
  - **Sprays:** Sprays and Sprays Render Mode (Everyone or Mine).
  - **Tab:** Show Lunar Icons on Right, from Lunar's Tab mod.
- Stage 3 added **Hide Locked Cosmetics** (off: expired items stay in the Locker with a padlock), **Always Snap
  Sprays** (on) and **Show New Bubbles** (on, under Notifications as in Lunar). Stage 9 dropped Lunar Sounds Volume:
  Lunar's click ignores it (it scales only Lunar's own sound files). Options Lunar has no description for (Always
  Snap Sprays, Show Lunar Icons on Right, the wheel and spray binds) have none here either.
- Left out on purpose: **Cosmetic Particles**, because Lunar's switch only gates its cosmetic morph particles
  (`cosmetic_morphs.json`, five cosmetics, none owned by the test account), which the mod doesn't draw; GEK
  `particle_effects` / `sound_effects` keyframes on cosmetics aren't played by Lunar either (it registers no handler),
  so the mod ignores them too. **Use Simplified Emote Model** swaps Lunar's emote meshes for `_simple` ones and
  couldn't be confirmed to do anything on 1.8.9. Lunar's Emotes Render Mode is kept but not shown in its menu.
- **Friends visibility isn't offered.** Lunar's third Cosmetics Visibility and Sprays Render Mode value needs
  your Lunar friend list, which comes from Lunar's friend service. Signing in to it would also make you show as
  online to your Lunar friends, which the mod doesn't do now, so Everyone and Mine are the choices.
- **Correction:** the Forge port had a "Cloth Cloaks for Others" switch, read as Lunar's
  `showClothCloaksForOthers`. That key is the id of the per-cosmetic Cloth Cloak option, not a display setting;
  Lunar's display setting is Show Cloth Cloaks, which covers everyone.
- **Hats' `skin_layer` offsets** follow Lunar's `SKIN_LAYER` condition (`util.bo$c`) on the GEK path (legacy models
  lost their transformations in December 2026; see "Legacy models since December 2026"). All three must hold: the helmet condition doesn't apply (no helmet, or the item isn't shown over one); the
  item's "show over skin layer" setting (no `showHatsOverSkinlayer` key in its metadata) is on; and the
  wearer's 64x64 skin has a non-transparent pixel in its hat area (x 32–63, y 0–15). The player's hat-layer toggle
  plays no part. **Scale Hat With Headwear** is listed as in Lunar. For GEK hats Lunar never reads it at render time
  (changing it only reloads cosmetics); since December 2026 Lunar's legacy renderer reads it for a head model worn
  over a helmet (below).
- The Lunar logo's `logoAlwaysShow` flag (cosmetics push field 3) keeps a player's nametag logo and badge visible
  even with your Nametag Icon or Badge switch off, as in Lunar. Tab ignores it, as Lunar's Tab does.

On the first world join, a toast says where the wheel and the Locker are. It shows once.

## Keybinds

- **Open Locker: unbound by default.** Lunar uses Right Shift, but in OneClient Right Shift opens OneConfig
  (`oneConfigKeybind`). That is the most-used key in the client, so I didn't take it. The Locker is reachable
  without a key in two ways: the OneConfig page button and the emote wheel's "Equip Emotes" button.
- **Emote Wheel: hold B.** This is Lunar's default, so Lunar players already know it. B is unbound in vanilla
  1.8.9. I checked the user's options and OneConfig keybind configs (OneConfig, Keyyyyyyyy, PolyZoom,
  Freelook, PolySprint) and found nothing on B. OneConfig shows conflicts if a user binds something else there.
- **Emote slots 1 to 8: unbound,** as in the Forge mod.
- **Spray Wheel: hold Y,** Lunar's default (nothing in vanilla or this OneClient install uses Y). Spray Keys, Spray
  Snap and Remove Spray are unbound, as in Lunar.
- The wheel bind is built with `inScreens()`, so its release still arrives while the wheel screen is open. The
  wheel uses that release to play the hovered emote. Only a press with no screen open opens the wheel. The
  Locker and slot binds use OneConfig's default not-in-screens bind.
- OneConfig on Pylon uses SDL scancodes (`getKeyB()` returns 5), not LWJGL 2 codes. Hold state therefore
  comes from the bind's callback. The code never calls `Keyboard.isKeyDown` with OneConfig codes.
- Binds live only in OneConfig: Lunar's Locker Settings modal has no keybinds, and neither does the mod's.

## No chat commands

The Forge `/lunarviewer` command is gone. Its `locker` and `settings` subcommands duplicated the OneConfig
button, the wheel and the OneConfig page. The nearby-player listing was a debug aid; the F3 line still
shows connection status. OneConfig 1.9 also failed to register the command ("Command node ... is null").

## Account switches and failures

OneClient can switch accounts in-game by replacing `Minecraft.getSession()`. Every tick, `Viewer` compares
the session's player ID with the last one (`AccountWatch`). On a change it calls `Backend.stop()`, which
closes the socket, drops all received cosmetics, outfits and the Locker, and clears the reconnect delay and
reconnect JWT, so the next tick signs in as the new account. Saved skins stay; the applied-skin marker
resets.

**The has-joined race.** At startup and right after a switch, Badlion, Dawn, LabyMod, PolyPlus and OneConfig make
Mojang session joins for the same account within a second. Mojang keeps one pending serverId per account: a second join
replaces the first, and `hasJoined` for the first then answers 204. So another mod's join landing between ours and
Lunar's authenticator check fails it with "Invalid session (HTTP_ERROR_204)" (5 of 10 switches with all four vendor
mods, 0 of 10 with this mod alone; `review/39-signin-race.md`).

- **`SessionJoinLock`**: a JVM-wide lease shared with the other vendor mods without a dependency
  (`SESSION-JOIN-LOCK.md`, shared by the vendor mods, protocol v1, frozen). The monitor is the interned string
  `"mwe.sessionJoinLock.v1"`; the holder is the String system property `mwe.sessionJoinLock.v1.holder`
  (`who@expiry#nonce`). `Backend.authenticate` holds it for the whole authenticator exchange, from before the join
  until the JWT or the failure. A lease expires after 10 s; a mod waits at most 15 s, then signs in anyway.
- **Retry**: PolyPlus and OneConfig don't take the lease, so a has-joined failure still gets Lunar's own session-join
  backoff (`util.bc`: 3 s, then 6 s; Lunar applies it to a 429 from 1.19 on), and then Lunar's 15 s reconnect
  schedule.

The mod logs through SLF4J as "Lunar Cosmetics", which reaches `latest.log`. `System.out` doesn't in
OneClient. It logs sign-in start, success and failure (account name only), connection close codes and
reasons, and Locker load counts or failures. While the inventory isn't loaded, `Locker.problem()` gives
the Locker a status line ("Connecting to Lunar...", "Couldn't sign in to Lunar: <reason>", "Loading your
Locker...") in place of "You don't own any ... yet".

## Sign-in and versions

The mod signs in the way Lunar's game does (`client.b.b`, stage 6a): the authenticator's `/game` endpoint with
initiator `GAME_WEBSOCKET`, Lunar's game headers (`User-Agent: Lunar Client v<version>`, `sentry-trace`), a Mojang
session join on the challenge, then the game websocket with the JWT. Before stage 6a it used the launcher's
`/launcher-v3` endpoint with a launcher User-Agent, which no Lunar game client does. No token the mod can't produce
is needed: Lunar's own game sends "not supplied" for launch values its launcher didn't pass.

- **Client version** (`ClientVersion`): a `lunarBuildData.txt`. The game User-Agent carries its version, the
  handshake the branch, full commit and UI branch and commit, and the CDN User-Agent the short commit (stage 8).
  The authenticator refuses a `User-Agent: Lunar Client v<version>` below Lunar's minimum with HTTP 403 (probed:
  `2.23.24-2648` and `9.9.9-9999` get 101, `2.20.0-2400` and `2.10.0-2000` get 403). So the mod presents the
  **newest** of three builds, compared as `major.minor.patch-build` numbers and always used whole, so fields from
  different builds never mix: the baked copy (`2.23.24-2648`), the installed Lunar Client's
  `~/.lunarclient/offline/multiver/lunar.jar` (the same path under the user's home on Windows), and
  `config/lunarviewer/lunar-build.txt`, the build data of the current `lunar.jar` saved after an earlier 403. Until
  the 2026-11-28 fix an installed jar always won, even an older one, so a friend with an outdated Lunar install got
  403. The log says which one it uses: "Presenting as Lunar Client 2.23.24-2648 (baked)".
- **On a 403** the mod reads the current build and signs in once more. The launch API response has no version
  field, but its `launchTypeData.artifacts` names the current `lunar.jar` with its SHA-1 and URL on
  `multiver-releases.lunarclientprod.com` (`LaunchApi.artifact`). It is the same launch call the asset index uses,
  so no extra request. If neither the cache nor the installed jar has that SHA-1, the mod downloads the jar from
  that URL, as Lunar's launcher does when it updates (about 66 MB, about 2 s here, once per Lunar release). It
  checks the SHA-1, reads `lunarBuildData.txt`, keeps only the build data, and deletes the jar. Only if the newer
  build is also refused does the Locker show the 403 message. The rollout is staged per installation id: the same
  request can name a canary `lunar.jar` (seen: `2.23.25-2648`, branch `canary`) for some ids, as it would for
  Lunar's launcher with that id.
- **Launcher version** (`LauncherVersion`): still sent after the move to Lunar's `/game` sign-in path. Lunar's
  own game puts the version its launcher passed it into the handshake's `launcher_version` field 2
  (`client.a.oF`), and the mod sends it there too, in the launch API request (`launcher_version`) and in the asset
  User-Agent. It is the newest of a baked default (`3.8.2-ow`), the local Lunar Client install (macOS
  `Lunar Client.app/Contents/Info.plist`; Windows and Linux `package.json` inside the launcher's `app.asar`) and
  Lunar's release feed: at most once a day (see Performance), on the sign-in thread, the mod follows the website's download link
  (`api.lunarclientprod.com/site/download`) to the current release folder and reads its `latest-ow.yml`, falling back
  to the installer's file name. Those are requests to Lunar's public website, not its game servers, and they keep
  the mod working when Lunar raises its minimum launcher version. Stage 6a had removed the feed check because
  Lunar's game doesn't make those requests; stage 6b restored it because the version is still sent and checked.
  A GitHub-hosted version file was rejected.

If the retry is refused too, the Locker shows "Couldn't sign in to Lunar: ... (HTTP 403); the mod may need an
update". Then bump the baked versions and release a new jar.

## Authenticator JWT

The authenticator's success message carries the JWT either as plain text (field 1) or, as of launcher
3.8, as `encryptedJwt` (field 2): AES-128-GCM under the AES secret the client sent with its challenge
response, laid out as a 12-byte IV, the ciphertext and a 16-byte tag. `Backend.successJwt` reads either.
Before this, the mod sent an empty JWT and the game socket closed with "Failed to validate JWT".

## Runtime catalog

The Forge mod shipped catalogs built offline from a local `~/.lunarclient` (`catalog.json`, `badges.json`,
`sprays.json`, `compat.json`, `jams.json`) plus a frozen asset index, about 3.5 MB that went stale with every
Lunar release. Now `Catalog` builds them on the first tick, on the asset thread:

- **Asset index.** Lunar's launcher gets it from `POST api.lunarclientprod.com/launcher/launch` (`LaunchApi`, asked
  once per launch and shared with `ClientVersion`), which needs no account: an installation ID, OS, OS release,
  architecture, launcher version (a SemVer, after the release-feed check), game version, branch and module. The response's `textures.jitIndexUrl` and `jitIndexSha1` name a CDN text file of
  `assets/lunar/<path> <sha1> <size> <time>` lines. It is checked against the SHA-1 and saved as
  `config/lunarviewer/asset-index.txt`; if the API is unreachable, the saved copy is used.
- **Catalogs.** `cosmetics.json`, `cosmetics/indexes/{hats,bodywear}.json`, `badges.json`, `sprays.json`
  and `cosmetics/compat.json` come from the CDN through that index (cached like any asset, about 5 MB on
  the first run). This is the Forge repo's `catalog.py`, run in the game: each cosmetic's texture and
  `.mcmeta` hashes come from the index, and a non-GEK cosmetic gets the legacy definition of its
  `indexType` plus the hash of `cosmetics/models/<group>/<name>/<name>.obj`.
- **Animation.** `catalog.py` copied each `.mcmeta`'s `animation` from Lunar's local JIT folder. Every
  cosmetic with one also has the `.mcmeta` in the index (sampled ones are identical), and `Assets` already
  downloads it when the field is absent, so the field is gone.
- **Until it's ready**, lookups find nothing. Equipped cosmetics are re-requested every second and load
  once it is; badges and emote definitions are requested when it finishes. The Locker shows "Loading the
  cosmetic catalog..." (or why it failed), and F3 shows the same. A failed load retries after a minute.
- The jam catalog was already fetched from the API (now `GET /jams`, stage 6a); the bundled copy was only an offline
  fallback.
- **Reading the JSON** goes through `JsonFields`: a required field that is missing or of the wrong type throws an
  error naming it (`missing string field "name"`), never a bare `NullPointerException`. Only the launch response's
  `textures.jitIndexSha1` and the `cosmetics.json` array are required for the catalog. `hats.json`, `bodywear.json`,
  `badges.json`, `sprays.json` and `compat.json` are each optional ("Skipped Lunar's X: ..." in the log), and a bad
  entry skips only that entry, with one warning per file naming the first reason, as Lunar's own loaders skip it.

### Legacy models since December 2026

On about 2026-12-01 Lunar re-exported its legacy (OBJ) cosmetics: each OBJ now carries its own placement, and
`cosmetics/indexes/{hats,bodywear}.json` lost `name`, `cosmeticType`, `transformations`, `animated`, `dynamic` and
(mostly) `bodyPart`. The entry's key is now the name. The mod read `name` and so failed the whole catalog with
"Cannot invoke JsonElement.getAsString()" on every launch with a fresh or cached index alike (the launch API always
names the current index), and no cosmetics or capes loaded. It now reads the files as Lunar's current jar does
(`u.h.i`, `e.a.load`, `v.b.d.a`; `LegacyModel`):

- the key, lower-cased, is the model name; the OBJ is `cosmetics/models/<group>/<name>/<name>.obj`;
- `bodyPart` is HEAD for anything in `hats.json`, else the field, else BODY; `showWithArmor` is false when absent;
  `heightOffsetRange` counts only as a two-number array; `compat` is read by the equip rules as before.

Placement follows Lunar's new renderer `e.e.b.f` (`Placement.legacyOnBody`): on the body, the crouch and the part's
transform; mid-emote, the bone, then a half turn about Y for a hat or 0.35 down otherwise; then the armour offsets
of `g.a` from the mesh's fit (`e.e.b.g$a`: HEAD for head models, else BACK, AROUND or FRONT from the OBJ's depth
bounds); then a hat's height offset; then `scale(-1, -1, 1)`. Over a helmet with Scale Hat With Headwear, a head model
grows 1.25 about the head's top; over a chestplate, FRONT moves 1 px forward, BACK 1 px back and AROUND scales
1.25 x 1.5. Not ported: Lunar's new 32 x 32 skin-layer pixel mask (`e.e.b.e`), which only Lunar's skin-layer
module uses. `lunarDiff` compares the new placement and tiles only against a Lunar install from December 2026 on
(the one on a test machine predates it, so those two checks print a note). The legacy rows of the draw matrix run only
when the installed Lunar can read the index the mod saved; an older Lunar can't read the key-only entries, so those
rows are skipped with a note too.

## Locker text and icons

The Forge Locker rasterized DM Sans once at 40 px and drew it scaled with linear filtering, which looks
soft on Retina and at most GUI scales. Now `PixelGrid` reads the live modelview, projection and viewport,
which covers Retina density, GUI scale and the Locker's own scale. `LockerUi.text` rasterizes an atlas at
the text's real pixel size (cached per weight and size) and snaps each glyph origin to a whole pixel, so
texels map 1:1 to pixels. Since stage 14 each glyph advances by its width at that pixel size rounded to a whole
pixel, as Ultralight lays text out, so widths match Lunar's to the pixel.
Icons get the same treatment: each PNG is resampled once per pixel size (premultiplied, halving steps)
and drawn pixel-aligned.

## Coexisting with OneClient's mods

- **Capes.** A player with a Lunar cape gets only the Lunar cape. `CapeLayerMixin` cancels the cape layer for
  that player. LegacyWaveyCapes replaces the same method from its own HEAD inject. HEAD callbacks run in the
  order mixins apply, lowest priority first, so ours uses priority 500 against WaveyCapes' 1000. I confirmed
  the order in the exported transformed class on the bench box: our check runs, then WaveyCapes. Poly+ capes
  and cera's OptiFine capes go through the same layer and get the same treatment. Players without a Lunar
  cape are untouched.
- **LegacySkinLayers.** Its 3D layers render from `ModelPart.render`. During an emote, the viewer
  replaces `PlayerModel.render` with the emote model, so the 3D layers don't float in the rest pose. Outside
  emotes, `SkinVisibility` hides covered parts the same way it did on Forge.
- **Tab (HyInfo, Argentum, Poly+).** The layout is Lunar's Tab mixin's: the logo at the name's x (Lunar's
  16, 24, 32 or 100 px logo by GUI scale) with the name 9 right, the badge 1 right of the name, and the name
  column 9 wider for each, but only when Show Tab Badge is on or icons are on the right with Show Tab Icon on
  (Lunar's `bUh()`). "Show Lunar Icons on Right" with Show Tab Icon on turns the head column's two 9s into 18
  (Lunar's `offsetText`), draws the logo
  where vanilla's ping was and moves the ping 10 right, as Lunar's does. The Lunar logo never goes into the name
  string. `PlayerTabOverlayMixin`
  wraps the name-width call inside `PlayerTabOverlay.render` to add the icons' width, wraps the two name draws
  to shift the name right and queue the logo and badge, and draws the queued icons after the whole list (a
  `@WrapMethod` outside Argentum's, which batches the slot backgrounds and would otherwise paint over them).
  Logos are looked up by the entry's profile UUID. So HyInfo's stats prefix (a `getDisplayName` RETURN
  hook) still runs, Argentum's `TextRenderer.getWidth` takeover can't measure a marker, and Poly+'s badge,
  which works the same way, sits next to the Lunar logo. OverflowAnimations' 1.7 Tab style replaces the whole
  method, so it shows no Lunar logos.
- **Poly+** has its own cosmetics and emotes. A player with both kinds can show both, and nothing tries to
  merge them.
- **Nametags (PolyNametag, cera, HyInfo).** The layout is Lunar's `renderLivingLabel`: the box grows 6 on each
  side for a 10-pixel logo inside it on the left (Lunar's 256 px logo, smoothed) and 5 for an 8-pixel badge at
  its right end, the text moves to Lunar's x (`-pad + (logo ? 12 : 0)`, so -5 with only a badge), and the icons are drawn twice, at 0.15 alpha after the
  see-through text and at full alpha before the opaque text. Any label of a Lunar player that contains their
  profile name is decorated, so HyInfo's stat lines without the name aren't; a sneaking player's label never is
  (Lunar's sneaking label has none, and PolyNametag sends sneaking labels through this method too). There is no
  invisibility check: if a label still renders for an invisible player, it keeps its logo, as in Lunar. The icons
  are drawn inside `renderNameTag`, in the label's matrix, so PolyNametag's scale and sneak offset apply, and
  when PolyNametag or cera cancel the nametag, they go too. PolyNametag replaces vanilla's box from its own
  wrapper of `Tesselator.end` and never calls the original text draws, so the box is widened by an inner wrapper
  (`NameTagBackgroundMixin`, priority 900), which moves the queued vertices left or right of the middle
  outwards and so keeps PolyNametag's padding and rounded corners, and the text is moved by an outer wrapper
  (`NameTagTextMixin`, priority 1100). Checked in OneClient with PolyNametag on. PolyNametag's height offset
  moves only its text, so with a non-zero offset the icons stay at the vanilla height.
- **Armor during emotes (HyBedWars).** The armor layer still runs during an emote. At the point where vanilla
  starts drawing each piece (after the stack check and after HyBedWars' hide check at the same point, since
  our mixin has priority 1100), the piece is drawn on the emote model and vanilla's is skipped. Pieces another
  mod hid stay hidden.
- **Other mods during a Lunar emote (LabyMod, Badlion, Dawn).** Lunar's emote cancels the vanilla player draw
  (`PlayerRendererMixin`) and `Hooks.emoteRender` runs the renderer's layers itself, the other mods' included. Those
  mods attach their cosmetics to the vanilla `PlayerModel` parts (`ModelPart.transform`, or the parts' pivots and
  angles), which an emote doesn't move, so before each layer that isn't this mod's own, `EmoteParts` puts every part
  on its emote bone: the bone's motion from its bind pose (`head`, `low_body` for the torso, the arm and leg bones),
  carried into model space and applied at vanilla's standing pivot, with the second skin layer on its base part.
  Badlion draws from vanilla's cape layer callback, so vanilla layers get the posed parts too; the vanilla layers
  that run don't read them (the armour is the emote armour, the cape uses only its own part). This mod's layers get
  the parts as they were, since Lunar's GEK animation context reads them, and the parts are restored after.
  The label is vanilla's own `renderName` call, moved so its `height + 0.5` lift lands 0.9 above the head bone,
  where Lunar's emote label sits. So the other mods' nametag hooks (LabyMod's badges and voice icon on its main tag,
  Badlion's icons, PolyNametag) decorate it where they decorate any label, and `Hooks.nameTag` reports the emote
  label's own additions (`NameTag.emote`: the logo only, no badge, drawn only in the depth-tested pass with
  Lunar's larger Plus dot), which LabyMod and Badlion read to leave room for it. Other labels for an emoting player
  are still skipped, as they would float where the body stood. Not covered: vanilla's call keeps its sneaking
  style and score line, which Lunar's label doesn't have (a sneaking player can't start an emote, and the score line
  needs a below-name objective); held items, stuck arrows and deadmau5 ears stay hidden as in Lunar; a part's own
  scale or a bone stretch beyond rotation isn't carried (vanilla parts have none).
- **LabyMod's own emote model** draws its own mesh in place of the vanilla model (its `PlayerModel.render` HEAD
  cancel runs before Lunar's), and that mesh never reads `ModelPart.visible`, so Lunar's skin-part hiding
  (`SkinVisibility`) doesn't apply to it. That can only change on LabyMod's side.
- **Argentum** batches entity rendering. The bench check rendered GEK hats, pets and backpacks, an animated
  WebP cloak and an emote through it without errors.
- **Argentum 1.1.1+ defers texture binds.** While it captures an entity for instancing (the whole entity render,
  layers included), `TextureManager.bind` only records the texture and binds it at the next `GlStateManager.callList`
  or batch flush. Our buffer, client-array and immediate draws call no list, so with 1.1.2 every cosmetic drew with
  the texture bound before it (the friend's torn, wrongly textured shards, report 45), and the pending bind landed on
  the next list drawn (a skin layer). Every cosmetic path binds through `Assets.bind`: the TextureManager loads the
  texture, then its id is bound through GlStateManager, which also drops Argentum's pending bind. lunarDiff's dirty
  state "an entity capture deferring TextureManager binds" checks it.

## Master switch

The switch on the mod's OneConfig card (`ModSwitch`, the `oneconfig:toggle` entrypoint that OneConfig 1.10 reads;
spec `MASTER-TOGGLE.md`). Saved as `LunarConfig.masterSwitch` (not `enabled`, which OneConfig would take for a switch
of its own), on by default.

- **Off costs nothing measurable.** `Viewer.on` (static, volatile) is the first thing every mixin handler, the three
  player layers, the tick and the frame hooks read; wrapped calls (nametag and Tab layout) pass straight through.
  `Viewer.visible`, which Badlion and Dawn call, answers null at once, so `Assets.cape` does too; `CosmeticType.of` is a
  pure lookup and stays as it is. Keybinds and the Locker button do nothing.
- **No network.** Every request site (`Http`, the authenticator and game sockets, the jam catalog, skin uploads and
  downloads) fails before it connects while off. Nothing else polls: reconnects, subscriptions and heartbeats run from
  the tick.
- **Switching off** (`Viewer.switchTo`, client thread): your emote stops as when you leave a world (the one request
  sent, before the socket closes), the Locker and emote wheel close, the connection closes, and everything an account
  change drops goes, with the Locker's inventory. Textures (cosmetics, glow, badges, Mini Me), GEK vertex buffers and
  the shader, display lists, loaded models and the catalog are released. Loads still in flight find nothing equipped
  (or a newer catalog generation) and drop what they read.
- **Switching on**: the next tick loads the catalog and signs in through the normal flow (`SessionJoinLock`,
  `PolyPlusGate`), then the Login, subscriptions and asset loads refill everything, as on a fresh launch.
- `ModSwitchTest`: off, the tick and `visible` return at once and a request opens no connection.

## Inherited GL state (GlGuard)

Every cosmetic path (the three player layers, companions, first person, the emote render, nametag logos, sprays and
emote effects) runs inside `GlGuard`. It makes the state the fixed-function draws assume true for the path and puts
back exactly what it changed: no program, vertex array or array buffer bound, texture unit 0 active, modelview matrix
mode, filled polygons, counter-clockwise front faces, an identity texture matrix on unit 0, and none of the client arrays (position, normal, colour,
both units' coordinates) or the generic arrays NVIDIA aliases onto them (0, 2, 3, 8, 9) enabled. Apple's driver
forgives some of these; NVIDIA, AMD and Mesa honour them all. lunarDiff checks it ("Dirty inherited GL state"): each
mod path through the guard, from 16 dirty starting states (including Argentum's deferred binds and a raw
GL_NORMALIZE), must draw the same vertices, matrices, unit-0 texture and
texture matrix as from a clean start, with nothing foreign in the way, and leave the inherited state and
GlStateManager's cache as they were. Nested guards (layers inside the emote render) do nothing.

What a pass inherits (a player's layers, nametag logos, companions, first person, sprays and emote effects) is read
from GL on the pass's first run in a frame, 19 values, and reused until the world is drawn, then read once more for
the rest of the frame (the HUD and screens, where other mods' previews draw players again in their own state); the active unit comes
from GlStateManager's cache. Nothing else on the paths reads GL either: `GlChanges` and GPU skinning's light flags read
GlStateManager's cache (`GlCache`, reflection on its fields, GL reads only if they can't be found), the front face a
path restores is the guard's counter-clockwise, and a GEK draw's front face follows the mirrors its own transforms
add (`Placement.scale`), as Lunar's does, from the unmirrored frame every entry point hands it. lunarDiff counts the
reads in a frame of 1 and of 20 wearers ("GL reads per frame") and fails if they differ: 76 for both (four passes),
where the guard and paths used to make 2,357 for 20. The cost: a mod that leaves state behind for some players only
isn't corrected for them; Rendering Diagnostics logs any pass whose later runs inherit other state.

GL_NORMALIZE is the one capability `GlChanges` checks against GL rather than GlStateManager's cache: EvergreenHUD's
player preview and PolyCompose's entity preview turn it on with raw GL around their render, so the cache says off
while it is on. A GEK draw used to "restore" it off under them. Where the guard's read and the cache disagree, the
GEK state goes by GL and sets it raw, leaving it as that mod has it.

Rendering Diagnostics (OneConfig, Troubleshooting; or `-Dlunarviewer.glAudit=true`, `GlAudit`) logs, once each, any
state a path inherits, leaves changed or leaves out of step with GlStateManager's cache, a GEK front face that
disagrees with GL's matrices, and what each player wears (catalog ids, options, settings). Copy Diagnostics
(`Diagnostics`) puts those findings on the clipboard with the build, OS, GL driver, Argentum's model instancing, GPU
skinning and what nearby players wear, for a player who can't dig out a log. The GPU Skinning switch replaces
`-Dlunarviewer.cpuSkinning=true` (both still work).

## No GL readbacks per frame

`glGet*` makes threaded drivers (NVIDIA's, and Apple's to a lesser degree) wait for the GL thread, so nothing
reads GL state every frame:

- Texture binds go through the `TextureManager`, which keeps `GlStateManager`'s binding cache right, so draws
  don't save and restore the previous binding, and no `glPushAttrib` includes `GL_TEXTURE_BIT` (its pop would
  restore a binding the cache doesn't know about).
- Emote particles billboard from the render dispatcher's view angles, as Lunar's 1.8 renderer does; nothing is read
  back from GL.
- Locker text and icons snap to the pixel grid. Each Locker, wheel and cosmetic settings frame reads that grid
  once (`PixelGrid.draw`) instead of three `glGet` calls per text run.
- The Locker's store button uses OneConfig's `DesktopHelper.browse`: the game runs headless, so
  `java.awt.Desktop` throws, and OneConfig falls back to `open`, `xdg-open` or `rundll32`.

## Matching Lunar's animation

The Forge mod's drawing code was checked against the decompiled Lunar classes in the Forge repo's `research/`
(and upstream GeckoLib 3 where Lunar uses it unchanged). These are the places the port now follows them:

- **GEK cosmetics run per tick.** Lunar runs a cosmetic's queries, constants and controllers once per game
  tick and blends the last two bone poses by the partial tick (`AnimatedCosmetic.TickBlend`). Each model's
  tick count gets a random offset in [0, 1), as in Lunar, and the clock reads the game timer's partial tick,
  because GUI draws pass 1.0. So `math.lerp` smoothing and `math.random` keys behave the same at 20 or 2000
  FPS.
- **GEK controllers** are a port of Lunar's GeckoLib 5 controller (`e.d.b.a`, `AnimatedCosmetic.Runner`): its stages
  (`e.d.b.b.c`: a transition before each clip and one after the last), its time with the -1/-2 end markers, loop
  handlers, the applier that writes each controller's channels over the previous ones (`e.d.b.b.a(e, f.a)`), and
  the state handlers (`g.b.b` "molang", `g.b.f` "single"). `lunarDiff` runs Lunar's own controllers beside it over
  the catalog. What that showed:
  - A state's `anim` given as a string always loops (Lunar's raw animation), whatever the clip says.
  - A cosmetic's first update starts past the leading transition (its manager has no previous time).
  - Transition progress divides by `ceil(((float) ticks / 20f) * 20)` ticks, one more than the stage lasts for most
    counts, so a transition stops short and jumps to the clip.
  - A transition's source is the previous clip, sampled with the current clip's `query.anim_time`; rotations wrap in
    Lunar's space (X and Y negated, through its `57.2957763671875` factor, so multiples of 180 stay put). Source
    and target are evaluated per axis, source first, which orders Molang assignments.
  - The transition easing is the state's only while a transition runs; the keyframes' own otherwise.
  - The older `default_anim` format (no state machine; Lunar can't load it) becomes a molang machine, 10 ticks.
  - Controllers in their trailing transition (resetting to rest) apply after all the others, as Lunar's renderer
    (`e.d.f.h`) orders them, so they only ease channels nothing else set that update.
  - A clip's `timeline` instructions run as Lunar's stage dispatch fires them (`e.d.b.b.c.a`: entries between the old
    and new clock, the lower bound only on a start or a wrap), each in a fresh frame (own temps, `query.anim_time`
    0). Their variables reach the cosmetic's store, not the frame being evaluated, so they show from the next update
    unless that frame sets the same variable later. Heart Candy picks its candy this way (`v.appearance`); without
    it no candy showed.
- **Render contexts** (stage 7, Lunar's `v.b.c.b` and the `renderContext` index5.js gives each element): a player
  is never "in GUI" for its cosmetics' queries. The Locker's cards and its loadout and fit previews are
  IN_COSMETIC_PLAYER_MODEL (`q.is_in_preview_model` on, `q.is_in_gui` off); your own player anywhere else, the vanilla
  inventory included, is IN_WORLD_PLAYER_MODEL (both off); only a cosmetic drawn alone on a small tile is
  IN_COSMETIC_PLAYER_GUI (`q.is_in_gui` on). Setting `q.is_in_gui` for every GUI draw had made auras play their small
  `gui` clip on cards (the root bone moved up 21 and scaled to 0.5). GUI draws keep controller state separate from
  the world draw of the same player, and each card keeps its own: one mannequin draws every card, so its GUI
  instances stay until unused for two seconds instead of being dropped on every draw, which had restarted each card's
  first transition every frame and held animated cards (Small Particles, Snowflake Aura) at the rest pose.
- **Companions** are drawn inside the world's entity pass where Lunar draws its submitted cosmetics
  (`lunar$drawSubmits`: after the block entities, before the mining progress, with fog on and before translucent
  terrain) at their own position, up to 64 blocks away, so your own pet shows in first person and pets stay visible
  when their owner is off screen. They no longer follow the owner's sneak offset. Their light is Lunar's
  (`e.h.a.d`): the block at their feet, or the one above when that is dark and they stand in its top quarter. The inventory doesn't show pets (Lunar renders them as
  separate entities); the Locker preview shows one a block to the mannequin's side. `move_to_owner` follows
  Lunar's MoveToOwnerTask: walk to within `distance` (default 4) and set off again only once the owner has
  moved max(2, `distance`) blocks.
- **Emote head.** The head bone starts from the player's look (pitch, and body yaw minus head yaw), as in
  Lunar's AnimatorController, and only rotation channels the emote animates replace it.
- **Emote stop rules** are Lunar's EmoteController's, checked every tick: sneaking or using an item ends an
  emote, and so does moving more than 0.015 (Lunar sums the three axes before taking the absolute value)
  during a stop-on-move emote or while riding. Walking, sprinting and jumping don't end other emotes; they
  slide. Any player's arm swing (`LivingEntity.swingArm`: attacking, placing a block, another player's
  animation packet) ends that player's emote, as Lunar's `swingItem` hook does; so do your own hurt status
  (a 0-damage `attackEntityFrom`) and health loss (`damageEntity`). An emote that arrives while the player
  sneaks or rides is ignored; on 1.8 Lunar's swimming check is always false, so emotes play in water. Your own
  emote ending this way sends `StopEmote`, and only then.
- **No fade from idle or running.** Lunar's Animator fades into an emote from its active idle, running or
  crouching action, but the shipped `base.bobj` only has `consume`, `crouching`, `crouching_idle` and `dying`,
  so standing and moving players have no active action and the emote starts directly, as here. Crouching
  players can't emote.
- **Static cloaks** follow Lunar's 1.8 `LayerCape` mixin. When sneaking (not during an emote) the cape tilts 25
  more degrees and moves `translate(0, 0.142, -0.0178)`. That translate is Lunar's own; vanilla 1.8.9 has no 0.142
  constant. An earlier note here called it a 1.9+ port and removed it, which was wrong. Lunar also clamps the
  forward lean to 0–150 (after vanilla's 0–165), the side lean to ±20 and the vertical swing to a -5 floor.
- **Head items during emotes.** A block or skull worn on the head is drawn on the emote's head bone with
  Lunar's renderHeadLegacy offsets, and the vanilla WornSkullLayer steps aside.
- **Legacy (OBJ) items during emotes** follow Lunar's legacy renderer (`e.e.b.e`, `e.e.b.f` since December 2026): hat-type items and BODY-part items stay, others
  hide. The emote's `renderBodywear` flag is checked only from Minecraft 1.12 on, so on 1.8 it plays no part (the
  mod used to hide every legacy item when it was false).
- **Shields and held-item cosmetics** (swords, tools, empty-hand items) are never drawn on 1.8 players, the
  Locker's mannequin included: Lunar sends shields to its held-item slot and items to none, and every held-item
  render path returns early below Minecraft version 5 (`e.h.k`). Their Locker cards still show them. With
  shields in the outfit, the loadout shows Lunar's "Unsupported cosmetics equipped!" chip ("On 1.8.9 the following
  cosmetics are not supported: Shields"). Lunar's same chip also lists netherite and copper items; the mod's
  catalog has no item materials, so that part isn't shown.
- **Legacy (OBJ) items over armor.** With armor in the item's body-part slot, it shows only when its
  definition has `showWithArmor` (false when missing, as Lunar's LegacyDefinition reads it) and the player
  chose to wear it over that piece. Lunar's legacy body parts map head to helmet (`overHelmet`), body to
  chestplate (`overChest`) and both legs to leggings (`overLegs`); arms have no slot. (The port had looked for
  `LEGS` and `FEET`, which no model uses, so leg items ignored leggings.)
- **Easing** is Lunar's GeckoLib 5 set (stage 13; it was GeckoLib 3's until then). A finished play-once clip
  eases back to rest over a trailing transition; `hold_on_last_frame` clips keep their last frame.
- **First person.** Cosmetics with `render_first_person` (any definition of type suits always, as Lunar's `vq`)
  draw after vanilla's first-person arm: the geometry under `armorRightArm`/`bipedRightArm`, or all of it for
  cosmetics attached to the right arm. As Lunar's hand handler (`v.b.c.c`): none with an `item_render_type`, none
  mid-emote unless `show_during_emote` (and never a pet), and a SINGLE_ARM one only while Swap Arm is off (it picks
  the left arm, which 1.8.9's first person never draws). Vanilla 1.8.9 only draws the right arm in first person, so
  DOUBLE_ARM does the same.
- **Draw or not** (`DrawRules`): every decision before a cosmetic is placed, as functions of plain inputs that the
  layers and `lunarDiff` call alike. Spectators show no cosmetics or emotes, but a static cloak still draws on one
  (Lunar's LayerCape checks only invisibility; its cloth renderer skips spectators). Wings (any `dragon_wings` item,
  classic or GEK: Lunar's wing attachment `e.e.a.i.b`) need their type's Show switch even on the Locker's models and
  hide while an emote's renderWings is off. No backpack shows beside a cloak (Lunar's holder keeps its backpack slot
  only while its cloak slot is empty, `e.f.a$a.Ej`).
- **`offset_with_chestplate`** lifts the cosmetic by 0.065 over a chestplate (Lunar's anchor code).
- **Glow.** Lunar's 1.8 draw (`e.h.f.a`) draws the emissive texture *first*, in the same state and light as the
  base (its 1.8 draw `v.b.c.d.a` has no lightmap input), so the base covers it wherever the base is opaque; there is
  effectively no glow on 1.8. The mod does the same (stage 10; this replaces the earlier 240/240 pass after the base).
- **Emote particles.** GUI draws (the inventory renders at partial 1) don't advance or stop a player's
  effects, so opening the inventory no longer restarts them; Locker previews still run their own. Particles
  are full bright unless the scheme has `particle_appearance_lighting` (then the world's light, in the world only).
  Lunar parses the Bedrock material but never uses it: every emitter draws
  with `lunar_particle` (translucent blending, texturing and the lightmap on, so each vertex's light applies;
  culling, lighting, depth writes and the alpha test as the pass left them; vertex colours as bytes), its particles
  sorted far to near (stage 10; this replaces the earlier Bedrock cutout/additive materials).
- **Emote music** starts from the beginning once the MP3 has downloaded, as Lunar's `bridge$playMp3FromURL`
  (stage 10; this replaces the earlier skip of the download time). It plays on through a singleplayer pause while
  the emote clock (entity ticks) stops.
- **Cloth cloaks** are Lunar's cloth (`v.b.b`) ported: the simulation in floats with JOML's arithmetic (its `fma` is
  `a * b + c`, as Lunar's launcher doesn't set `joml.useMathFma`), stepped on Lunar's cloth thread's 10 ms wake-ups
  (none once a cape hasn't been drawn for 5 s; the first wake-up after scales its wind by the gap), and drawn as the
  one triangle strip its renderer emits (each side vertex with its own normal), front faces counter-clockwise.
  `lunarDiff` matches both exactly. Show Cloth Cloaks (Lunar's `renderClothCloaks`, on by default) draws every cloth
  cloak flat when off.
- **Cloth anchor.** Lunar's 1.8 layer adds RY180·RZ180·T(0, 0, -.15), the cape part's `postRender`, R(0, 180, 180)
  and T(0, -.03, -.15) before the renderer constants. Both 180-degree pairs are RX180 and cancel, leaving
  T(0, -.03 - pivotY/16, 0), where 1.8's cape pivot Y is 2 while sneaking.
- **Molang** is ported from Lunar's two engines and checked against them by `lunarDiff` (see "Molang: two
  engines" below).

Not changed, with reasons:

- **Argentum draw order.** The review suspected that translucent cosmetic pixels in front of the body would
  let the world show through it, because Argentum draws the body later. A bench shot of a translucent GEK aura
  (Bubbles Aura) in front of the body through Argentum didn't show it, so the draws are unchanged.
- **The overlay pass on cloth cloaks and wings.** The flag that turns it on isn't identified in `research/`.

## Matching Lunar's emote controls

Checked side by side against real Lunar 1.8.9 in singleplayer, same account and wheel (stage 1, with the
harness in `review/HARNESS.md`). Where that disagreed with the decompiled code, the game won.

- **Camera** (`EmoteCamera`). Starting your own emote in first person switches to third person behind and sets
  a flag; any stop returns to first person if the flag is set. Starting in F5 leaves the camera alone, before
  and after. Starting an emote while one plays clears the flag, so a chained emote ends in third person. A
  world change counts as a stop. There is no setting, as in Lunar.
- **Refusal.** While sneaking or riding, playing an emote does nothing but show "Can not emote in
  current state!"; nothing goes to Lunar. "You do not own that emote." is shown the same way;
  "No emote selected in slot N" (slot keys) is an error toast, as Lunar's (stage 12).
- **Freelook** (stage 2). Lunar's own Freelook treats an emote-forced F5 as first person: a stop during
  Freelook leaves the camera alone, and Freelook then ends in first person. OneClient's Freelook mod saves the
  perspective when it starts and restores it when it ends, so `EmoteCamera` sets that saved value to first
  person (by reflection, inert without the mod) instead of switching the camera under it. In the tested
  OneClient install Freelook is switched off in OneConfig's mod toggles, which stops it every tick, so only the
  code path without an active Freelook was exercised in game.
- **Toasts** (`Toasts`, stage 2) are Lunar's, measured in real Lunar: a 355 px card (`#22232c`) 24 px from the
  top-right corner, bold 14 px text with 16 px padding, a close cross, and a 3 px bar that empties over 2.5 s
  (Lunar's bar shrank at 142 px/s, the mod's at 140). They fade and slide in from above over 0.4 s and leave the
  same way, stack downwards and hold while hovered. They're drawn at the end of the frame, after the HUD mods and
  any screen. Stage 3 added Lunar's other kinds (titled "Created Outfit" / "Updated outfit" toasts with grey body
  text, warnings with an amber triangle, errors with a red disc) and a clickable close cross.
- **Wheel backdrop** (stage 2). Lunar's wheel sits on a radial gradient, black at 0.63 alpha at the bottom
  middle fading out 62.22% across, faded in over 0.15 s; the mod draws the same. Its centre disc was already
  Lunar's `rgba(19, 20, 26, 0.2)`: stage 1's "darker hole" was the dark sky in Lunar's world.
- **Wheel.** Movement keys keep working while it is open (Lunar's route allows them and doesn't pause); the
  screen re-applies the movement keys' held state each tick, because opening a screen releases them. Mouse
  look stops because the cursor is free. Hover counts only inside a ring segment, as before; the hovered segment
  gets Lunar's hover group (stage 11, below). Clicking a segment plays it at once with Lunar's 500 ms debounce;
  releasing the key or pressing Esc plays the hovered one through the same debounce (Lunar's unmount calls
  `selectEmote`, seen with Esc); right-click does nothing. The wheel is 480 CSS pixels across with its centre 60
  above the middle, and its CSS pixels follow the GUI scale like the Locker's (stage 11, "UI scale"), so a bigger
  window shows more around it and a small one cuts off its page bar and buttons, as Lunar's does.
- **Names.** Emote names are title-cased catalog keys ("get_griddy" is "Get Griddy"), which matches every name
  on the test wheel.
- The ring was invisible in OneClient: its quad strip winds clockwise and OneClient draws GUIs with face
  culling on. It now draws with culling off, inside a pushed enable state so GlStateManager's cache stays right.

## Matching Lunar's Locker flow

Also checked side by side with real Lunar (stage 1).

- **Categories** follow Lunar's tree: Cosmetics (Cloaks, Headwear, Pets, Companions, Bodywear, Auras, Suits,
  Items), Emotes (Jams), Fits, Sprays, Skin Changer and Nametag (stage 4: Lunar+ colours moved onto the Nametag page,
  as in Lunar, and Cosmetics and Emotes fold, Emotes folded at first; Fits and Skin Changer show counts, and Fits has
  Lunar's create button). The Locker opens on
  Cosmetics, like Lunar's showCosmeticLocker. Counts leave out Discord rewards you haven't unlocked, as Lunar's do.
- **Layout** (stage 3, stage 11): the Locker fills the window with Lunar's 16 px margin over a translucent backdrop;
  the sidebar keeps Lunar's 240 px, and the grid and loadout panel share the rest as Lunar's CSS flex row does
  (`LockerScreen.columns`): the panel stays 350 px until the row is full, then both shrink by shrink factor times
  basis (grid 1 x about 448 px, panel 3 x 350), each stopping at its minimum (275 and 270 px). Below 900 CSS px of
  content Lunar's isSmallWindow hides the "All <type>" and sort labels. Tiles follow Lunar's grid (columns at least
  185 px with 10 px gaps, cards 7/8 as tall as wide) and its order: favourites, then owned items, then Discord
  rewards you haven't unlocked, then expired items, each in the chosen sort (Lunar's six: A-Z, Z-A, Equipped first,
  New first, Acquired newest and oldest). Expired items keep a padlock whose tooltip is Lunar's "Expired N days
  ago." and can't be selected; Hide Locked Cosmetics hides them. Discord rewards and gifts get Lunar's badges and
  tooltips. Owned cosmetics you haven't hovered show Lunar's green NEW dot (also on their categories), kept for
  every account in `config/lunarviewer/seen.txt` as Lunar keeps `knownCosmetics` per install (stage 12); the menu's
  Mark all Cosmetics as seen clears them.
- **Model displays** (stage 6b, `ModelDisplay`, `LockerPreview.View`): every mannequin in the Locker is drawn the
  way Lunar's 1.8 model element is (`ui.osr.e.c.c`), from Lunar's display table (`ui.osr.e.b.c`). The pivot sits at
  `(x + w * display.x + panX, y + h / 2 + h * display.y + panY)`; the model is drawn at `h / 1.9 * display zoom *
  element zoom` GUI units per block, with its feet 0.95 blocks below the pivot. The turns are the drag pitch, the
  display's own rotations, then the drag yaw. Each element's display and zoom are Lunar's own (index5.js):
  - cosmetic cards use their type's display (`v.b.c`) at zoom 1: cloaks and backpacks CLOAK, headwear HAT,
    bodywear and neckwear BUST, wings WING, belts BELT, shoes SHOES, auras DEFAULT, suits SUITS, items ITEM;
  - pets, companions, wristwear and shields have no display and are drawn alone (Pet cards below);
  - emote cards use FRONT at 0.85 and the emote wheel slots FRONT at zoom 1 (Lunar passes the wheel no zoom), empty
    states FRONT at 0.8;
  - outfit cards, outfit skin tiles and the Switch Outfit picker use DEFAULT at 0.85; skin cards use DEFAULT at 1;
  - the loadout, Fits and Skin Changer previews use DUMMY at 0.65;
  - the equipped list and a fit's item tiles draw cosmetics alone at 0.8, as Lunar does (`ui.osr.e.c.a`): GEK models
    fitted to the tile; cloaks as Lunar's 20 x 32 x 2 box at 0.0315 (vanilla's cape box at 0.063), x mirrored, turned
    180 + 35 degrees, the top 0.4 of the size above the middle less 2 CSS pixels; legacy models as Lunar's
    December 2026 tile (`ui.osr.e.c.a`): x mirrored, turned -35 about y and -5 about x, then the turned mesh bounds
    fitted to the tile like a GEK model (`Placement.legacyTile`). Classic (non-GEK) wings draw through Lunar's GEK model `legacy_dragon_wings`
    placed like a cloak at the tile's size, then the wing renderer's attachment with no wearer (`e.e.a.i`: turned 180
    about Z, 1.51 down) on its X-mirrored model.

  Lights are Minecraft's GUI item lighting in screen space (tops brightest, left faces lit, right faces dim),
  whatever the turn; this replaces renderEntity's own lights during Locker draws (`Hooks.tileLights`).
  In game the astronaut's pixels now match Lunar's exactly. The mod's own framing table was removed.
  Every card is drawn with depth testing (stage 7): the tiles switch it off with raw GL behind GlStateManager's
  cache, and emote cards drawn without it showed the voxel body mesh's back and inner faces as diagonal stripes on
  every card but the first. The mannequin shows every skin layer, as Lunar's do (byte 255); the main menu's
  stand-in for your own player shows the layers your options show.
- **Menus** (stage 3): the kebab has Lunar's Unequip All Cosmetics / Emotes / Sprays, Support, the "How to" entries
  (Lunar's guided tours) and Mark all Cosmetics as seen; right-clicking a cosmetic gives Equip/Unequip,
  Favorite/Unfavorite (`FavoriteCosmetic`) and Settings. The Shop button is per tab ("Shop Headwear" opens
  `category/lunarhats`, "Shop Sprays", "Shop Emotes", "Purchase Lunar+"). Clicks play vanilla's button sound, as
  Lunar's `playClickSound` does on 1.8: 0.25, not positional.
- **Select, then Equip.** Clicking a cosmetic selects it (outlined) instead of saving the outfit; double-clicking
  equips or unequips it, as in Lunar. The right
  panel is Lunar's loadout: the outfit's name, then your own player wearing the selected outfit plus the
  selection, with whatever it conflicts with dropped (`Locker.loadoutPreview`, Lunar's previewCosmetics). Its
  camera is Lunar's (`ui.osr.e.a`, stage 6b), kept while the Locker is open:
  - left drag turns it, 1 degree per CSS pixel (2 per layout unit), unlimited on both axes;
  - right drag pans it with the cursor; middle click resets;
  - each scroll notch adds or takes 0.05 from the zoom (in proportion for a trackpad's fractions), which stays at
    least 0.05.

  It starts from DUMMY's angle (20 degrees from above, turned -35). Below it: "Previewing" and the name, a settings button and a green Equip or red Unequip
  button. Unequip clears the selection, as in Lunar; badges still toggle on click.
- **Per-cosmetic settings** (stage 2). The settings button opens Lunar's settings view in place of the grid: the
  name, "Acquired:" with the grant time (owned cosmetic field 2), and "Cosmetic Settings" with only the options
  Lunar's `requestData` gives that item (`CosmeticOptions`): Cloth Cloak for cloaks; one armor toggle, picked by
  the legacy model's body part (head to helmet, body to chestplate, legs to leggings, arms none) and only if
  the model may show over armor; Swap Arm for pets; Height when the legacy model has a `heightOffsetRange`,
  clamped to it; then the GEK model's `cosmetic_options`, labelled from their ids because Lunar's labels come
  from its language file. Otherwise it says "This cosmetic does not have any settings." Changes apply at once,
  to the outfit for an equipped cosmetic, or kept for this session and used when you equip it. The button
  becomes Lunar's back button and the preview says "Editing". Checked against real Lunar for a cloak, a hat, a
  pet, wings and an aura. Lunar's tag and colour chips aren't drawn (their colour values aren't in its UI code).
- **Lunar+ cloth gate.** Lunar treats a non-zero Lunar+ colour from sign-in as having Lunar+ (`Locker.plus`).
  Without it, Cloth Cloak stays off, switching it on shows Lunar's "Purchase Lunar+ to enable Cloth Cloaks!"
  toast, and a cloth cloak is switched off when its settings open, as in Lunar.
- **Hidden types.** When a type switch is off, the loadout shows Lunar's "Some cosmetics may be hidden!" chip,
  whose tooltip lists the types ("In Settings you have the following cosmetic types hidden:").
- **Worn-cosmetic tooltip.** Hovering a worn cosmetic in the loadout preview shows its name, as Lunar does. It's
  picked with depth-only passes (your player alone, then with each cosmetic) and one depth read per pass, only
  when the cursor moves over the preview; other capes are hidden during the passes, or one would stand in for a
  Lunar cloak.
- **Tiles** draw Lunar's grey astronaut mannequin (see Model displays). They had come out near-black: the Locker
  draws with raw `glColor`, behind GlStateManager's cache, so renderEntity's colour reset was a no-op and the
  mannequin took the card's colour.
- The preview draws your real player through `SurvivalInventoryScreen.renderEntity` at size 1 inside the view's
  transform, with the cosmetic list swapped for the draw.
- **Empty states** (stage 6b, index5.js `G1`, `Sn`, `J1`): the astronaut plays emote 43 (nothing owned), 10 (search
  found nothing) or 54 (filters hid everything) above a title cut at 50 characters and a subtitle. On cosmetic
  tabs "You don't own any <Type>..." / "Nothing here.. yet?" shows whenever the tab has nothing, even while
  searching; "Couldn't find ‘…’" / "Are you sure you spelled it correctly?" when the search finds nothing; the
  filter message only when the search found cosmetics but the filters hid them all. Lunar also passes "Get 10% of
  your first purchase!", but its empty-state component never draws it, so the mod doesn't either.
- **Jam cards** (stage 6b, index5.js `ia`): the cover, the name, the genre chips with a dot and the album, the
  quoted lyric, and the artist above a green play button on the right. The catalog's `album`, `lyrics` and
  `genres` fields are read for it. The Locker's tiles turn depth testing
  off with raw GL behind GlStateManager's cache, so the preview turns it on itself.

## Locker, stage 4

Checked against real Lunar 1.8.9 side by side (`review/10-stage4.md`).

- **Highlights** (`Highlight`) port Lunar's `cosmetic_highlight` post shader: the cosmetic is drawn depth-only (no
  body, armor, held or head item) into one framebuffer and the whole preview into another, both with depth textures;
  a full-screen pass adds a one-pixel edge at 0.75 alpha where the cosmetic is in front and a glow up to 0.25 around
  its silhouette. White for the cosmetic under the cursor or hovered in the equipped list; the selected one is green
  when equipped and white when not, red or green while Unequip or Equip is hovered (Lunar's colours, read from its
  code and confirmed on screen). Both passes run only while something is highlighted. The toolbar at the preview's
  top right is Lunar's: Hide Cosmetic Highlights (on each time the Locker opens) and Show Equipped Cosmetics, whose
  list highlights an item on hover and selects it on click (the grid scrolls to it).
- **Filters** (`LockerFilter`): the funnel button on cosmetic tabs opens Lunar's popover, Colors (four, then Show
  more), Tags (eight in two columns) and Types (Animated, Scalable). The choices are the colours and tags of your
  cosmetics, from `cosmetics.json`, first seen in A-Z order (the same eight tags in the same order as Lunar on the
  test account). A cosmetic matches when it has every chosen colour, tag and type; Scalable, as Lunar's, means the GEK definition
  has a cosmetic option with id "Size" (stage 5; `Assets.sizeOption` reads each definition once in the background,
  and the catalog's own `scalable` flag isn't used). The button turns green while a filter is on.
- **Layout**: the search bar, sort button and filter button at Lunar's widths; cards fill the grid with the scrollbar
  outside; Lunar's outfit card (its name centred in Lunar's muted grey when it fits on a line, else two lines from the left, and
  a Switch Outfit button that opens Lunar's picker; see Locker, stage 5), the info strip under an empty preview, check and cross icons on Equip and Unequip, the Equipped banner's
  check, and the "Active in outfits:" icon and tooltip on cosmetics that are in your outfits. Sort entries and the
  kebab have Lunar's icons (drawn from its inline SVGs where it has them, otherwise close Material shapes; its own
  icon font isn't in the UI bundle), and the current sort is highlighted.
- **Nametag page**: your nametag with the Lunar logo, Logo Color, Lunar+ Color (Subscribe without Lunar+, colours
  with it) and Badge (N) with the no-badge card first, without the loadout panel.
- **Skin Changer**: the cosmetic grid's cards with a favourite star, in the library's own (file) order with
  favourites first, as Lunar lists them (stage 6b; the mod used to sort A-Z). "Equipped" marks the selected outfit's
  skin, or the one you wear when the outfit has none (index5.js), also in the main menu, where the skin you wear
  comes from the skin manager instead of the player list. The right panel has Classic / Slim, Lunar's warning, rename and Apply ("Already Applied" for the
  skin you wear); right-click gives Favorite, Rename and Delete. The Default / World / Nether / End backdrops are stage 5's.
- **Emote cards** rest on the emote's middle frame (Lunar seeks its cards to 0.5) and play on hover. Props already
  out at that frame show (stage 6b: real Lunar shows the sax, the boat and 67's numbers on resting cards; the earlier
  "without props" note was wrong). The astronaut is drawn with alpha cut-out, so its empty outer layer no longer
  fights the body in depth. Cards use Lunar's FRONT display at 0.85 (see "Model displays"). Stage 5 added Lunar's
  "?" badge (see below).
- **Pet cards** (stage 5, from `ui/osr/e/c/a`): Lunar draws the GEK model alone, turned 35 degrees and seen 15.5
  degrees from above, and frames it from the model's own vertex bounds: their middle on the card's middle, at
  0.8 card heights per block, smaller only if the box wouldn't fit. So each pet keeps its own size (Mr Shark large,
  Mrs Tarantula small). The bounds settle as Lunar's do: re-measured each tick until three in a row agree to 1%, or
  40 were taken (the controller blends into its animation first). `AnimatedLayer.drawAlone` does the same. Stage 4
  measured each pet's screen bounds offscreen at its card's own spot, which for zoomed pets in the top row lay above
  the window, so Mr Piranha and Mr Shark were never measured and drew outside their cards.
- **Main-menu Locker**: Open Locker works from the title screen. Previews stand in an empty client world, your
  player is a stand-in with your UUID and your skin from vanilla's skin manager. The Lunar connection is already up:
  like Lunar's game, the mod connects at launch and stays connected (stage 9). Skin Changer's Apply works
  there as in Lunar (stage 5 checked Lunar's own main-menu Locker: `isMainMenu` only hides the "Others may not see
  your new skin instantly!" warning, which in game shows only while the selected skin isn't the one you wear). Mannequins skip vanilla's nametag check, which compares teams with a local player that doesn't
  exist in the menu.

## Locker, stage 5

Checked against Lunar's own Locker in its main menu (the shirt in the main menu's bottom bar) and in game, on two
test accounts. Lunar's code: `ui/osr/e` in `lunar.jar` (card rendering), `index5.js` and `window.js` in its UI bundle.

- **Windowed Locker** (`window.js`): the header's collapse button turns the fullscreen Locker into a 1250 x 669 CSS
  pixel window (625 x 334.5 layout units), centred, dragged by its header, resized from its bottom-right corner
  (854 x 480 at least) and expanded again by the same button. The mod keeps the state for the session (Lunar saves
  it). Everything lays out from the window's rectangle, as it already did from the screen's. Lunar's grids (`_e`)
  fit columns of at least 185 px with 10 between, less 16 px for the scrollbar while the grid scrolls, which is
  why the window shows two columns; cards stay 225 px tall at any width (`LockerScreen.gridColumns`, `stride`).
  The sidebar clips and scrolls when the window is short.
- **Main-menu backdrop** (stage 7). OneClient's main menu is PolyPlus's lobby, a live scene that PolyPlus draws only
  while its own screen, a OneConfig screen or a held screen is open (`LobbyScene.shown`). `LobbySceneMixin` (optional:
  `@Pseudo`, `require = 0`) makes a Locker stand for the screen it opened over, so the lobby keeps drawing behind it,
  as it does behind OneConfig: the windowed Locker shows it around the window, as Lunar shows its menu. The
  full-size Locker covers it, but keeps it for another reason: without a lobby frame the main-menu mannequins came
  out 20-40% darker than Lunar's (per face, so the light direction differs), and with one they match Lunar's pixels.
  The GL state at the model draw is identical either way (lights, material, colour material, normal rescaling,
  texture environments, lightmap unit, blending, program, attenuation), and Argentum's entity instancing isn't
  batching then, so the mechanism is inside OneClient's renderer stack and wasn't found. Without PolyPlus's lobby the
  Locker keeps its plain backdrop (and the darker mannequins).
- **Switch Outfit** (`P1` in index5.js): a 690 px modal with your outfits on the same grid (DEFAULT display, the
  equipped one green), Apply or Already Applied for the chosen one. Outfit names sort with JavaScript's
  `localeCompare` (ICU root collation: control characters, then ASCII punctuation and symbols in ICU's order, digits, letters
  ignoring case); `LockerUi.LOCALE_COMPARE` follows that, and the Fits tab uses it too.
- **Select item to preview** (`xl`): the loadout preview holds a diamond axe until you pick another tool type
  (sword, pickaxe, axe, shovel, hoe, none) or material (wood, stone, iron, gold, diamond); icons are the vanilla item
  textures, as Lunar's. Only that preview holds it: Lunar's dummy never holds your real item, so outfit cards hold
  nothing (`LockerPreview.held`).
- **Click in the preview**: a press under 200 ms on a worn cosmetic selects it (Lunar's model callback), the grid
  scrolls to it, and its name tooltip hides once it is selected.
- **Kebab**: Lunar's list is 260 px tall and scrolls (100 px per notch), with a separator under each row from the
  second to the one before last, text-only hover, a bottom scrollbar for the longest label, and How to customize
  your Nametag.
- **Emote "?" badge**: green on equipped emotes, grey otherwise. Its tooltip is Lunar's `v/c/a.provide`: "Loops:
  Yes/No", "Duration: Ns" (ticks to seconds rounded to hundredths, printed as a float), "Animator: <author>" from
  `emotes.json`, and "Acquired at: <date>" from the emote Login's grant time, formatted MEDIUM in the root locale
  ("2025 Nov 21 02:38:05"), which is what Lunar's bundled runtime prints. Emote gifts now show too.
- **Skin Changer backdrops**: Lunar's overworld, nether and end images (960 x 540 in its UI bundle, shipped as 640 x
  360 JPEGs) fill the preview like CSS `cover`, at background-position 50% plus a fifth of the cursor's offset from
  the middle, easing over about 0.2 s. The tab bar sits 22.5 units under the outfit card's top whatever its height.
- **Cards drawn alone**: cosmetics whose type has no display (pets, companions, wristwear, shields) use Lunar's
  alone render; shields turn side-on at 0.7 of the size.
- **Main menu**: Skin Changer's Apply works there (see Main-menu Locker above).

## Lunar's Login is a per-connection snapshot

Each service's `Login` answers with the account as it was when the websocket connected, not as it is now (checked in
stage 3: an outfit created and items equipped in one session were missing from a later `Login` on the same
connection, then present after reconnecting). The Locker therefore loads once per connection and keeps its own
copy up to date from each change's reply; it used to reload on every open, which undid recent changes on screen.

## Sprays (stage 3)

Decoded from Lunar's spray manager and checked in game (the test account owns no sprays, so the server refuses them;
your own spray still shows, as in Lunar, which doesn't wait for a reply):

- **Aim** (`SprayPlacer`): a block ray from your eyes as long as your reach that passes through blocks without a
  collision box. The face must lie on a whole-block plane (slab tops and stair steps are refused). Every block the
  spray covers must hold it (`LunarSprays.valid`), and at most 8 sprays stack on one spot.
- **Position and facing** are Lunar's: on the face's axis the air block in front, pushed 0.005 out; across it, the
  hit point minus half a block (the renderer adds it back). Facing is `EnumFacing` + 1. Floors and ceilings take
  your head's yaw (negated on ceilings), walls 0.
- **Snapping**: the wheel always snaps hard (centred on the block, yaw to 90 degrees). Spray Keys snap softly while
  Always Snap Sprays is on (Lunar's default) or Spray Snap is held: in-plane coordinates to the nearest half block
  within 0.1, rotation to the nearest 90 degrees within 4.5.
- **Spray Keys**: hold to show Lunar's ghost (white where it sticks, red where it doesn't), scroll to turn it 2
  degrees a notch (a `PlayerInventory.scrollInHotbar` mixin keeps the hotbar still), release to place.
- **Cooldown** 900 ms, shared with Remove Spray. Remove Spray takes your nearest spray along your view within reach,
  testing its rectangle without offsets and ignoring blocks in between, as Lunar does.
- **Placing** adds the spray locally with Lunar's sound and puffs, evicting your oldest over the server's
  `max_active_sprays`, then sends `UseSpray`; the reply is ignored. Every push is added, a repeat at the same spot
  too, as Lunar appends each (stage 12). Messages: "Failed to create spray" (wheel, warning), "No spray selected in slot N" and "Sprays are
  disabled, you must enable sprays first" (errors).
- **Wheel**: the emote wheel's component with "Equip Sprays", spray images at 70% and no jam button; release places
  the hovered spray once the wheel has closed.
- **Locker Sprays tab**: owned sprays on the left (search, sorts), Lunar's 8 slots a page on the right with page
  arrows; double-click puts a spray in the first free slot, drag puts it in a slot (dragging between slots swaps),
  the cross or a right-click empties a slot, and the menu has Unequip All Sprays (`UpdateEquippedSprays`). With
  none owned it shows Lunar's "You don't own any sprays...".

## Equip rules (stage 3)

`CosmeticCompatibility.plan` is Lunar's `toggleCosmetic`. Equipping X removes each worn Y that X's preset rejects or
whose preset rejects X (GEK items with a loaded model, as in Lunar; matchers `type:`, `cosmetic:` and `regex:`); that
renders as a hat like X unless `hats.json` lets the pair coexist (only two hats, or two different head types, can;
the other config's name decides, else "any"; a missing config is a conflict); that is a backpack against a cloak or
the other way; or that has X's type, except that one worn pet stays (the new one gets the other shoulder through
the metadata's `flipShoulder`, as Lunar stores it) and two worn pets are both replaced, and held items of different
materials coexist. Each removed item of another type shows Lunar's warning "Y was unequipped as it is incompatible
with X" (checked in real Lunar with Bunny Hat and Fire Elemental Suit), and the Equip button's tooltip lists them
first ("Equipping X will unequip:"). Swap Arm writes `flipShoulder` too, and with two pets moves both.

## Outfits (stage 3)

From Lunar's outfit manager, checked in real Lunar:

- **Apply** sends `SelectOutfit`, shows "Updated outfit / Applied <name> outfit", equips the outfit's badge (or none),
  and if the outfit has a saved skin other than the one you wear, applies it; your other outfits without a skin (and
  outside the conditional tree) then get the skin you had, as Lunar does.
- **Create** (32 characters) shows "Created Outfit / Created Outfit: <name>". Like Lunar, the new outfit becomes the
  one you wear locally without telling the server, so the outfit you had shows Apply again.
- **Rename** keeps Lunar's characters (letters, digits, space, `!'"?`); **favourite** toggles the star (favourites
  sort first); **delete** asks "Are you sure you want to delete <name>?" and is refused for the outfit you wear
  ("Cannot delete the default outfit"). These go through `UpdateOutfit` / `DeleteOutfit`.
- **No outfits at all**: equipping silently does nothing, as in Lunar's current client (`toggleCosmetic` needs the
  outfit you wear). Stage 4 removed the mod's own "Default Outfit", which was a deliberate difference.
- The Fits tab draws Lunar's rows (preview, name, star, "N items" counting the skin tile, item tiles), the "Create new
  outfit" row, the right-click menu (Apply and Delete only for other outfits), and the modals.

## Stage 8: settings in the metadata, outfits from a model

- **Per-cosmetic settings** (`CosmeticSettings`, Lunar's `client.e.d`) are keys of the equipped cosmetic's metadata
  Struct (EquippedCosmetic field 2): `clothCloak`, `hatHeightOffset`, `flipShoulder`, `showHatsOverHelmet`,
  `showOverChestplate`, `showOverLeggings`, `showOverBoots` and `showHatsOverSkinlayer`. A show-over key is stored
  (as `false`) only when off, and any stored value means off; cloth and Swap Arm only when on; the height only when
  non-zero. Lunar reads nothing else, for your outfits and other players' pushes alike, so `Equipped` reads fields 1
  and 2 only and every save writes those two. Verified both ways in game: a change in the mod shows in real Lunar
  after it connects, and Lunar's change reads back in the mod.
- **Outfits** (`Outfit`, Lunar's `v.b.e.b`): every `UpdateOutfit` is rebuilt from a typed model in field order, with
  proto3 defaults left out. That drops unknown fields, and drops cosmetics missing from the catalog, skins missing
  from the saved-skin library and badges missing from the badge list. The outfit tree for `SelectOutfit` is rebuilt
  too (conditionals, then the default).
- **Saves don't wait** (Lunar's `bLi`): equipping, settings, names, favourites, skins, spray slots and emote slots show
  at once and go out without waiting; the replies are ignored. There's no busy lock and no "Loading cosmetic"
  refusal. A new GEK cosmetic's definition is read first when it isn't loaded yet, because its option defaults go
  in.
- **Equipping** (`toggleCosmetic`): fresh settings plus the GEK model's `cosmetic_options` defaults; a second pet goes
  on the other shoulder; with Lunar+, a cloak replacing a cloth cloak is cloth too. Settings changed on an unworn
  cosmetic show only in its preview, as Lunar's preview list does.
- **Settings panel**: a worn cosmetic's change is saved at once (the Height slider when let go), and closing the
  panel after a change saves the outfit once more (Lunar's `sync`). Opening a cloth cloak's settings without Lunar+
  turns cloth off locally only.
- **Applying an outfit** (`u.h.z.bb`) is optimistic: you wear it at once, an OK reply toasts "Applied <name> outfit"
  and equips its badge, anything else toasts "Failed to apply outfit". The skin upload starts at once and the other
  skinless outfits get your old skin only after it succeeds.
- **Logins** go once per connection (emote, cosmetic, badge, jam, spray, as Lunar's `onOpen`) with no retry.
- **Emote meshes** (`r.a.a.a`, `r.a.a.b.a.a`): Use Simple Emote Models is on by default and 1.8 isn't excluded, so the
  bodies are `default_simple`/`slim_simple` and the props `props_simple.bobj`. A player whose skin isn't a
  downloaded image taller than 32 px asks for `legacy_simple`, which doesn't exist, so Lunar draws no emote mesh for
  them; neither does the mod.
- **Classic wings** draw through Lunar's `legacy_dragon_wings` GEK model with the wing's own texture
  (`u.h.e.c.a.a.i`), in the world, on cards and alone; the alone tile places them as Lunar's `ui.osr.e.c.a` does.
  The old `ClassicWings` reconstruction is gone.
- **Unsupported chip**: after Shields it lists held items of a material 1.8 lacks ("Netherite items", "Copper items").

## Kept from the Forge mod on purpose

- The asset cache and saved skins stay in `config/lunarviewer/`. The Forge `lunarviewer-locker.properties`
  file isn't read. Those settings live in OneConfig now.

## Testing

- `./gradlew lunarTest` runs every `src/test/java/lunarviewer/*Test.java` (each a `main` that throws on
  failure, in its own JVM) on the Feather-named Minecraft classpath: the Forge viewer's tests, plus
  `AccountWatchTest`, `CatalogTest`, pixel-grid checks in `LockerUiTest`, the emote camera rules in
  `EmoteCameraTest` and, in `CosmeticSettingsTest`, which per-cosmetic options an item gets, the type switches,
  the nametag layout and toast wrapping.
  `EmoteLifecycleTest` drives emote stop and expiry through `Locker`. The Forge
  `TransformTest` and `ArtifactLinkageTest` were dropped, because they tested the coremod and the Forge
  artifact.
- `src/probe` builds a separate test-only mod (`./gradlew probeJar`, output in `build/probe/`). The bench
  harness adds it next to the release jar and uses it to equip synthetic cosmetics and an emote offline,
  through the same entry points the Lunar websocket uses. It is never part of the release jar. For the
  side-by-side harness it also opens a singleplayer world, holds keys, runs chat commands and reports state
  (`world`, `setup`, `key`, `wheel`, `play`, `state`), and for stage 2 sets options, fakes a logo with a
  badge and Lunar+ colour, opens the config page and drives Freelook (`set`, `logo`, `page`, `freelookMode`,
  `freelookDirect`).

## Stage 6a: Lunar's protocol, request for request

Audit 1 (`review/12-audit1.md`) compared the mod's requests with Lunar's 1.8 client. Stage 6a made
the mod send what Lunar sends and nothing else.

- **Handshake** (`Backend.gameHandshake`, Lunar's `client.a.oF`): identity and JWT, launcher version, installation
  id, OS name, release (`os.version`) and architecture, the Minecraft language code, Minecraft `v1_8`, location "in
  menus", the GPU's GL extensions (read once on the render thread, as Lunar lists them), the Lunar build it presents
  (`LunarClientVersion` {branch, full commit, `v<version>`}, field 12 `LunarClientUiVersion` {UI branch, UI commit})
  and the modpack, which Lunar always sets: "not supplied" in its fields 1, 4, 5 and 6. No `InstalledMod` entry and
  no Ichor modules. The launch id and Overwolf id say "not supplied", what Lunar's game sends when its launcher
  passes none. 2.23.33 added the GPU and processor names (game fields 13 and 14); the mod leaves them out, and the
  server accepts that.
- **Canary token** (handshake field 10): the launch API's `canaryToken` (seen `control:<hex>,<hex>`), which Lunar's
  launcher passes to its game. Since 2026-12-10 the game socket closes a handshake without it with 1013 "Too many
  connections, try again later", about 300 ms after the handshake and with no close push, whatever game build or
  installation id is presented (`review/46-1013.md`). The mod reads it from its once-per-launch
  launch API answer (`LaunchApi.canaryToken`). After a 1013, an answer at least 10 minutes old is asked again, so a
  token the server stops accepting is replaced on the next attempt.
- **Installation id** (`Installation`, stage 8): the mod's own random UUID, kept in
  `config/lunarviewer/installation-id`. It is never Lunar's own id.
- **Connection** (stage 8, `client.b.a`, `b.e`, `b.j`): request ids count from 1 per connection as decimal text; a
  request is forgotten after a minute. The TCP connect gets 30 s and Java-WebSocket's ping stays at 60 s; there's no
  request cap. After a close the next attempt waits 15 s, or 1 s when the server's `WebSocketRichClosePush` asked
  for IMMEDIATE, and each attempt doubles the wait up to 120 s. The push's `reconnect_authenticator_jwt` is reused
  until its `exp`, skipping the authenticator and the Mojang join. A failed Mojang join sends the authenticator
  Lunar's `EncryptionFail` reason ("Invalid Session (InvalidCredentialsException)" and the like).
- **Downloads** (stage 8): CDN files carry `User-Agent: LunarClient/<short commit>`, `X-Installation-Id` and a 30 s
  timeout (Lunar's `u.h.e.c`); jam MP3s go out with Java's own User-Agent, as paulscode's `URL.openStream` does; the
  release feed asks for this OS (`?os=windows|macos|linux`).
- **Heartbeat** (stage 6b, timing stage 8): an empty `HeartbeatService.GameHeartbeat` whenever the client's tick
  count since launch reaches a whole minute, as Lunar's game sends it (`client.a`: ticks / 20 % 60 == 0 on its
  once-a-second event; its only other idle message,
  `RecordEnabledMods`, goes out only when the mod set changes). Without it the server closed the idle socket after
  about four minutes ("Timeout while waiting for messages"); before stage 6a the mod's 30-second Tab logo polling had
  kept it busy. Stage 7 left a session idle in a world for more than ten minutes: it stayed connected.
- **Emotes** (`Locker.playEmote`, Lunar's `u.h.l.F`): `UseEmote` carries the emote (1), the client-picked metadata
  (2: coin flip 1-2, rock paper scissors 1-3) and the slot's jam (4), never a soundtrack URL (3). Ownership is the
  only local check. The reply decides: rate-limited is silent; "You do not own that emote.", "Invalid emote
  soundtrack." and "Unknown error." are error toasts; with Emotes off Lunar shows "Emotes currently not shown." and
  plays nothing (your own push with Emotes off adds the "Enable emotes" action). Only then is a sneaking or riding
  player refused ("Can not emote in current state!"). The soundtrack is the reply's field 4. `StopEmote` goes out
  only when your emote was playing.
- **Jams**: emotes get their soundtrack from `UseEmote`; Locker previews from `EmoteService.GetJamPlayback`, cached
  per account until 30 s before `expires_at` (Lunar's `u.g.b`), with a "Previewing "<name>"" toast. The Styngr
  path (a second sign-in for `GAME_STYNGR_JWT`, `/styngr/jwt`, Styngr's API) is gone. The catalog is
  `GET {api}/jams` with `X-Installation-Id` and `X-Overwolf-Muid: not supplied`, through Java's HttpClient.
- **Sound** (`LunarAudio`): OneClient ships SoundFix, which replaces Minecraft's paulscode sound system, so the
  mod's paulscode streaming found nothing and no jam ever played there. Sounds are now decoded whole off-thread
  (JLayer for MP3, paulscode's JOrbis codec for OGG) and played as one OpenAL buffer on the game's context, which
  works under paulscode and SoundFix. Emote soundtracks need Play Jams, play from whatever URL the server sends,
  are mixed to mono so they sit at the player (linear 16-block falloff, computed in the gain so the context's
  distance model doesn't matter) and loop until the emote stops. Previews play in your ears and ignore Play Jams,
  as in Lunar.
- **Subscriptions** (`Subscriptions`, Lunar's `s.b.f`): player entities as they load into your world, never you and
  never NPCs (a team containing "npc" or starting "CIT-", a UUID that isn't version 4, a blank name or one with a
  space or section sign). Subscribed 150 ms after they appear in batches at most every 150 ms; unsubscribed in
  batches at most every 750 ms after their entity leaves the world, which drops their logo and radio state but not
  their worn cosmetics (stage 13). Leaving a world unsubscribes everyone; a respawn or dimension change unsubscribes
  no one. Your own cosmetics come from the Locker's Login, as in Lunar.
- **Tab logos** (`TabLogos`, Lunar's `u.h.O`): only while Tab is drawn, for its listed real players (not version 2
  UUIDs, unless the name starts with "!") without a cosmetics push or a cache entry, in one `LoadTabLogos` at most
  every 3 s. A 300-entry cache keeps answers and a "not Lunar" placeholder until 10 minutes after the entry was last
  read; a player leaving your world leaves their logo there.
- **Locker edits**: the badge is shown at once and `EquipBadge{-1}` takes it off; emote slots add (no jam, "Added
  Emote / X has been added to slot N!"), remove ("Removed Emote / X has been removed from slot N.", from the hover
  button; a right-click does nothing), swap and attach jams locally and send `UpdateEquippedEmotes` without waiting,
  and an emote may sit in several slots. Logo colours (cosmetic Login 17, picked 18) show on the Nametag page and
  `UpdateLogoColor` goes out without waiting.
- **Skin Changer**: Apply downloads the skin and uploads it to Mojang as multipart (variant and `skin.png`), with
  Lunar's failure toasts; the outfit you wear gets the new skin and every other skinless outfit outside the
  conditional tree gets the one you had. A link in the Add bar is uploaded as a classic skin at once and saved as
  "New skin".
- `-Dlunarviewer.logRequests=true` logs each request's kind and target (never headers or bodies) and soundtrack
  loops, for the parity harness.

### Still different from Lunar

- Lunar's Ichor modules and installed mods in the handshake (see above).
- The launch API request (`POST /launcher/launch`) and the asset CDN downloads are what Lunar's launcher sends; the
  mod sends them itself because it has no launcher.
- Lunar's location broadcasts (`BroadcastLocationChange` on joining singleplayer, servers and menus) and the
  other services' Logins (friends, conversations, store, socials, hosted worlds) aren't sent: the mod has no such
  features.
- Lunar's Emotes Render Mode is a hidden setting (it isn't in Lunar's Emote menu group; its default is Everyone), so
  the mod has none. Streamer Mode (Lunar's general setting, which mutes jams that aren't `copyrightSafe` and shows a
  warning) has no equivalent in the mod or OneClient.
- Lunar+ free items (Login 5, 9, 6) aren't shown; real Lunar doesn't show them to the test account either, and no tested
  account had logo colours, so the colour swatches were only checked in their empty state.

## Stage 9: matching Lunar's Locker views and lighting

- **Lighting.** Normals put through Minecraft's `BufferBuilder` (client arrays) never reach the fixed-function
  lighting in OneClient's renderer, so every GEK and legacy face drew at the 0.4 GUI/world ambient: the dragon aura
  was exactly 0.4 x its texture, the Bunny Hat grey. `GlMesh` sends a `glNormal` per vertex instead; GEK normals are
  rounded to Lunar's signed bytes (`v.b.c.d`). Emote meshes were already immediate-mode.
- **GEK normals** follow GeckoLib 4 exactly: the inverse-transpose bone matrix keeps faces outward under a mirroring
  scale (`5462495`), then `fixInvertedFlatCube` flips a flat cube's negative components, tested in Lunar's model
  frame (this mesh's frame with X negated, so the X rule flips a positive X here). Flat cubes keep only the faces on
  their zero axis, judged before inflate.
- **Locker Settings** (`LockerSettings`) is Lunar's locker-settings.js modal: the General groups Cosmetic, Emote
  and Sprays with Lunar's rows, search, radio lists, type switches, reset icons and the Jams volumes. Left out:
  Interface (UI transparency, scroll, cursors, streamer mode), Cosmetic Particles and the Friends choices.
- **Tours** (`LockerTour`) replace the help panel: Lunar's six step lists, the dimmed screen with the target lit and
  its card placed 30 CSS px below the target. The demo wheel Lunar draws for the last emote and spray steps isn't.
- **Settings view**: tag and colour chips, reset icons, sliders and a dropdown for GEK options (0/100 when unbounded),
  `WordUtils.capitalize` labels (no option id in Lunar's catalog has a translation), defaults written into the
  metadata on open; on the right, the name card, your skin wearing only that cosmetic, and the undo arrow.
- **Connection**: the mod connects at launch and stays connected; leaving a world unsubscribes its players (stage 13
  corrects the rest of this: a dimension change doesn't).
- **Main menu**: Locker emote models draw no props while no world is loaded, as Lunar's main-menu cards.

## Stage 10: audit 5 (render states, account safety)

Basis: `21-audit5.md` and the "Still different" list of stage 9; lunar.jar 2.23.24, UI bundle ae8de366. Results and
screenshot pairs are in `22-stage10.md`.

- **Render states** follow Lunar's render types through its 1.8 wrapper (`legacy.wrapper.d`), which turns a render
  type into GL state: culling only when forced (`ik()`), depth writes only ever switched off, the alpha test only
  from `ALPHA_CUTOUT`, blending from the pipeline's function (none disables it).
  - GEK (`lunar_entity_translucent_cull`): culled, alpha GREATER 0.1, blend (SRC_ALPHA, ONE_MINUS_SRC_ALPHA, ONE,
    ONE_MINUS_SRC_ALPHA). Lunar reverses the winding for each mirror it adds (flip arm, the left first-person arm,
    `v.f.b.gL`); the mod picks `glFrontFace` from the projection-and-modelview determinant at draw time
    (`GlMesh.frontFace`), which does the same for any transform chain. Mirrored bones still turn inside out, as in
    GeckoLib.
  - Static cloak (`legacy.wrapper.util.h`, `lunar_cloak`): culled (its box winds counter-clockwise from outside,
    as vanilla's), texturing, rescaled normals, no blending, alpha 0.1, 0.063 a pixel; only with a Tab entry. Cloth
    (`lunar_cloth_cloak`): no blending, alpha 0.1, culled, smooth shading, normals as they come; its strip winds
    counter-clockwise around its normals.
  - Legacy OBJ (`lunar_cosmetic`): alpha 0.1, lighting, the lightmap (turned on only when off), smooth shading,
    translucent blending, no culling, rescaled (not normalised) normals; white left after. Sprays (`lunar_sprays`):
    LEQUAL, alpha 0.1, smooth shading, the lightmap, the view-offset scale (0.99975586); culling, lighting and depth
    writes as the pass left them.
  - GEK (`lunar_entity_translucent_cull`, drawn by `v.b.c.d`): smooth shading (left so), texturing, culling in
    whatever cull face is set, normals normalised and rescaled, white (left so).
  - None of these set a cull face or front face: Lunar's state shards (`legacy.wrapper.d$*`) only change what differs
    from its copy of the GL state and put back what they changed, and the mod does the same with attribute pushes.
    `lunarDiff` compares every path's state from 50 starting states.
  - Emote body and armour: blending off (`r.a.a.f.a.a.c.a`).
- **Animated textures** run on Lunar's clock (`e.b.a.uf`): each draw checks whether the shown frame's time (50 ms
  ticks of wall clock) has passed and steps at most one frame, the first draw stepping at once; Lunar reads the time
  by the frame number as a list position, and so does the mod. Animated sheets are uploaded one texture per frame, as
  Lunar's are (`e.i.a`), so faces never sample the next frame at their edges. Emote props marked `animated_texture`
  (the fire breath) animate, stepped once a tick (`r.a.a.f.a.a.b.f.bIl`).
- **Transformation conditions** (`util.bo$c`): WORLD and GUI hold only with no wearer (companions in the world;
  cards and the Locker's companion), PLAYER, THIRD_PERSON / FIRST_PERSON and the armour and skin-layer ones only on
  a wearer.
- **Others' cosmetics**: everyone wears the push's default cosmetics only. Nothing in Lunar evaluates the
  conditional outfits (`v.b.e.c.R` has no callers).
- **Emotes**: pets hide while their wearer emotes (`u.h.i`); emotes end when a player leaves the world or their
  entity is rebuilt (`u.h.l`); an emote's `particleEffect` (Make It Rain) starts a new emitter at the player every
  tick (`f.k.a`); an emoting player's label is Lunar's own (`r.a.a.b.a.a.a`), 0.9 above the head bone, with the logo
  and no badge, and none over the camera's own player. A mod in OneClient's instance frees a skin's image after
  upload, so the modern-skin test reads the uploaded texture's height instead.
- **Account safety**: Apply on the skin you wear sends nothing; outfits keep any skin Lunar's library has (its own
  file, the worn skin, or one saved here); Refresh pushes re-send that service's Login; no StopEmote after the
  server's own StopEmotePush; the Lunar+ colour needs Lunar+ and shows at once; outfit badges are filtered by the
  badge list. The Skin Changer re-uploads the worn skin when it is deleted (Lunar's default Steve / Alex, by UUID)
  or its Classic / Slim changes (on leaving the Skin Changer), treats a 200 reply carrying `"message"` as a failure,
  shows Lunar's busy toast, and looks names up through authlib.
- **Requests once per launch**: the launch API, the release feed (with the launcher User-Agent; at most once a day since the performance pass) and the jam catalog
  (falling back to its cache, `config/lunarviewer/jams.json`, else Lunar's).
- **Locker**: Lunar's own option icons (rasterized from the SVGs its UI draws for the options' `ui.a` icons) and the
  modal's count (53); the tours' drag line to the first equipped slot, the demo wheel and its target on the last
  steps, bold key names; CHROMA swatches animate as Lunar's SVG gradient; the settings view takes the cosmetic
  display's turns at DUMMY's position and zoom (`ignoreDisplayZoomOffsets`). The first-join welcome toast is gone
  (Lunar has none).

## Stage 11: audit 6 (UI scale, search, the emote render, Locker details)

- **UI scale** (`LockerUi.unitScale`). Lunar's browser draws one CSS pixel over `max(1, bAE / 2)` framebuffer pixels
  (`ui.osr.b.aGg`), with `bAE = (int) (scaleFactor * bAD)` and `bAD = 2 / max(1, (int) (scaleFactor / dpi))`, the 2
  doubled when `scaleFactor / dpi > 4` (`l.f.f`, "Use Minecraft Scale" AUTO, its default). So the Locker, wheels and
  their CSS pixels keep their framebuffer size at GUI scales 1 to 4 (and Auto up to 4) and double above; the window
  size only changes how much fits. A layout unit is two CSS pixels, so `uiScale = 2 * cssPixel / scaleFactor` GUI
  pixels. The cursor is read in framebuffer pixels so units stay fine at high GUI scales. Seen in both games at GUI
  1, 2, 3, 4 and Auto and at 854x480, 1000x600, 1100x650, 1280x720 and 1920x1022 (the screen caps the height).
- **Search** (`LunarSearch`, Lunar's `le`): whole query in any field, then every word (a plural "s" dropped), then
  only if neither matched a fuzzy pass on the first field (Damerau-Levenshtein within 1 or 2 edits, or a tight
  subsequence), best first. Fields: names; emotes' animators; jams' song, artist, album, lyrics and genres; badges'
  descriptions. `LunarSearchTest` holds what Lunar's own function returned in node.
- **Emote render** (V17): while a player's emote model draws, `PlayerRenderer.render` is cancelled at HEAD, as
  Lunar's `r.a.a.c.a` cancels `doRender`, and the model draws in Lunar's transform: to the player, 0.9375, turned by
  the body yaw (the vehicle's while riding, +90 for minecarts) or the bed's angle and 270 asleep. No death tilt, hurt
  tint, sneak offset, Dinnerbone flip, stuck arrows, deadmau5 ears or held item; armour, capes and cosmetics follow
  the emote pose through the mod's layers, then Lunar's label.
- **Sorts and tab state**: cosmetics sort by Lunar's `pn` groups (other, locked Discord rewards, expired) before
  favourites, then the chosen sort by `localeCompare`; emotes and sprays offer five sorts (Lunar's "Most recent"
  puts the oldest first), jams two. Search, sort and filters live in the tab component, so they carry across cosmetic
  types (and Emotes / Jams) and reset when you leave. "New first" doesn't move a card when it's seen.
- **Wheel**: the whole wheel fades in over 0.15 s (ease-in); unhovered models are at 0.5 opacity, drawn offscreen and
  blended (`Translucent`); the hover group (gradient to 0.15, the 3 px curve at 91.5-99, the 11 x 7 pointer) fades
  over 0.2 s; the page pill, buttons with hover fills, jam note and spray image follow the component; scrolling over
  the wheel's column turns the page with Lunar's 200 ms same-direction throttle; Equip Emotes opens Emotes.
- **Account guards**: no Apply or Delete on the skin you wear, no equip from an empty emote slot, no right-click
  removal of spray slots, drops on grid cards do nothing, repeat picks of the badge or colours send nothing, outfit
  names go as typed, and a slot's jam has Lunar's Remove Jam button.
- **Locker details**: right-click menus as Lunar's (capitalised, icons, separators, its size, flipping above the
  cursor); the cosmetic menu by `Q1` (a locked Discord reward shows only its Discord button, which also replaces Equip
  in the panel); cards by `dr` (hover = selected style, expired at 0.6); the tours' overlay takes every click as Next
  and only undims the first target; the Nametag view's pills, badge tooltips and wrapping; the settings modal's 700
  px window, fade and slide, "Searching for", empty state and Advanced Mode button; jams preview only from their play
  button, with a stop; Lunar's drag overlay; spray toasts; Equipped In, Add and Help tooltips; Fits badge tiles and
  chevrons; the item held for item cosmetics.


## Stage 12: audit 7 (user actions, server messages, constants)

- **Spray slot swap (a deliberate difference).** Swapping two filled spray slots in Lunar (`ui.osr.g.a.y.add`)
  rewrites the target to the source slot but removes the source only when the target was empty, then adds the source
  at the target: `UpdateEquippedSprays` then carries the source spray twice and two sprays in one slot. The mod keeps
  a clean swap and doesn't copy that corruption. Emote swaps are clean in Lunar too.
- **Edits that always send.** Unequip All (cosmetics, emotes, sprays) and slot removes send even when nothing
  changes, as Lunar's `cpO`/`ad` do.
- **Wheel and keys.** Both wheels need the connection and do nothing while F3 is held (F3+B); the spray wheel opens
  with Sprays off and says so on choosing. Using a slot plays the emote with that slot's jam. The wheel's settings,
  Equip and mute take any mouse button (Lunar's `onMouseDown`) and click; the emote and spray uses click after the
  debounce, in a world. Empty emote keys show an error toast.
- **Click sounds.** Only what Lunar's Locker plays: tab switches, Shop, Switch Outfit open and close, outfit Apply,
  favourite, rename, the outfit modals' close and confirm, the held-item type and material, Discord buttons, Purchase
  Lunar+. Cards, menu rows, the title bar's buttons, the kebab, sorts, filters and slot trash are silent.
- **Incoming sprays** (`b.a.a(UseSprayPush)`): with Sprays off they're dropped (yours toasts "Sprays currently not
  shown." with Enable sprays); the sprayer must be loaded and shown by Sprays Render Mode; building the spray plays
  its puff and sound, and it's kept only within 1.6 times the reach (Lunar's `blockInteractionRange`: 6 with the
  creative extended reach, else the controller's) of the sprayer. Kept sprays draw whatever the switches say later,
  survive a disconnect and a world change (they go when their blocks fail `valid`), and Remove Spray works offline
  (sent only while connected).
- **Disconnect and world change.** A closed connection stops emotes and drops logos, but worn cosmetics and sprays
  stay (`b.a.onClose`). Stage 13 corrected the rest: the subscribed players' radio state goes too, the Locker keeps
  its inventory, and the server-change event fires on leaving a world, not on a dimension change.
- **Cards.** Padlock, 0.6 dimming and the click block are on cosmetic cards only; spray cards have no gift and are
  never selected. Hide Locked Cosmetics covers cosmetics, Discord rewards and emotes. The NEW dot sits 5.25 units in
  from the card's edge with the name centred left of it.
- **Toasts and notifications.** Lunar's cosmetic, emote and spray toasts all use its 2.5 s default (`l.k.f`); only
  server notifications carry their own time. `DisplayNotificationPush` shows Lunar's logo, title and message.
- **Measured in Lunar this stage:** tooltips are opaque `mightnight-1` (#0c0d12), placed by tippy (10 px off, right
  of the gift icon centred, right-start for the emote help); context menus are `space-2` with `space-6` dividers and
  the first row 24 px under the divider, the outfit menu's header is a label only; outfit modals are 532 / 482 / 532
  px wide and 223 / 223 / 174 px tall, `space-1`, with a 24 px title, a thin cross, the text-cursor label icon, a
  36 px field and buttons with icons; an empty name just closes them and Enter does nothing there; the error toast's
  disc is 12 px with the text 18 px in.
- **Skin Changer.** Favourites are Lunar's ordered list (`favoriteIndex`, newest first, eight at most) and the grid
  shows the oldest favourite first. Rename replaces the bottom bar with Lunar's field (no autofocus) and check / cross
  buttons; Enter renames, an empty name shakes the field (Lunar's 0.3 s keyframes) and Esc closes the Locker.
  Clicking the selected skin picks the first again. The bar's buttons are 40 px (Apply 44) in Lunar's fills.
- **Outfit skins.** The loadout, Fits rows and skin tile, Fits panel and Switch Outfit wear the outfit's skin
  (Lunar's `skinOverride`), through a hook on your player that only acts while the Locker draws it.
- **Gifts.** The gift tooltip shows the gifter's head; Lunar loads it from a third-party face renderer, the mod
  through Minecraft's session service (as vanilla heads do).
- **Text.** Locker text collapses whitespace as HTML does and draws control characters as Chromium's missing-glyph
  box, so odd outfit names read as in Lunar.
- **Not copied:** Lunar's Nametag preview shows its launcher account's `username` (the Microsoft-side name, which can differ
  from the Minecraft name), which the mod can only read from Lunar's launcher account file; it shows the
  Minecraft name.

## Stage 13: audit 8 and three deep checks

- **Expired items** (Lunar's `osr.g.a.g.b`, `osr.g.a.y.b`, `u.h.l.E`): emote and spray slots and playing an emote
  check only the owned lists, which keep expired items, so expired emotes and sprays can be slotted and played; the
  server answers an expired emote with "You do not own that emote.".
- **Server change.** Lunar's `g.a.h.t` fires on connecting (GuiConnecting), on leaving a world and on a REGISTER
  plugin message (`w.a`), never on a respawn or dimension change. It queues every subscribed player for
  unsubscribing and drops other players' logo, badge and radio record (`u.h.i`). Worn cosmetics live in `u.h.z`,
  which only an account switch empties. Lunar subscribes when a player entity is built and unsubscribes when it is
  removed from the world, which a world swap never does: after a dimension change nobody is unsubscribed and the new
  world's players are subscribed again. Unsubscribing drops the logo and radio only. Sprays go when their player's
  entity leaves the world (`u.h.J` on the player-removed event), yours included.
- **Disconnect** keeps the Locker's inventory, slots and outfits (`b.a.onClose` → `u.h.l.bII` stops emotes only);
  replies still on the way are ignored. Subscribed players' radio state goes with their record.
- **UseEmotePush** first stops the player's emote and sound (`u.h.l.L`), so an unknown emote id or a refused emote
  (sneaking, riding) just stops the current one.
- **GeckoLib 5 easing** (`e.d.b.a.b`): names are only lower-cased (unknown means linear); back scales its argument
  by 1.70158 and in-out back by 1.525 more; elastic is `2^(10t-10)·cos((t-1)·arg·20π/3)`; bounce is the four
  parabolas with bounciness 0.25 (out is `bounce(t)`, in `1-bounce(1-t)`); expo starts at exactly 0; step takes at
  least two steps and never reaches 1. `lerp_mode` is read ahead of `easing`; loop types are `true`/"true"/"loop",
  "hold_on_last_frame", else play once.
- **GeckoLib 5 controller** (`e.d.b.a`, stages in `e.d.b.b.c`, poses in `e.d.b.b`; Molang state machine `g.b.b`):
  a state plays while `plays_when` is exactly 1; `transition_ticks` round up to whole ticks; there is no `weight`.
  A leading transition eases each channel from the previous clip (frozen where it was, rotations wrapped to ±180°)
  to the new clip's first frame with the state's easing and the first keyframe's easing argument. A play-once clip
  that ends, or a controller whose states all stop matching, jumps to the clip's last frame and eases to rest over
  a trailing transition of the same length (linear when stopped).
- **Locker text** gets Ultralight's default font gamma (1.8): the glyph atlas alpha is `coverage^(1/1.8)`, as
  Ultralight's glyph shader comes to for light text. Ultralight's hinting isn't reproduced.
- **Molang: two engines**, each ported from Lunar's code and compared against it by `lunarDiff`.
  - Cosmetics (`MolangCosmetic`, Lunar's `e.d.d.c.c`): source is lower-cased with whitespace stripped; a leading
    minus binds to its atom; `^` is right-associative; ternary, then `??`, then binary operators by precedence.
    A statement list without `return`, and an assignment, are worth 0. What fails to compile is 0 where it stands.
    Constants fold; unseeded random calls (`math.random`, `math.random_integer` under 3 arguments, `math.die_roll*`
    under 4) count as mutable and draw anew each time. `x / 0` is 0 and `==` is exact.
    Trig uses the float degree factor `0.01745329238474369`. `MolangFunctions` holds Lunar's `math.*` and native
    `lunar.*` functions with their arities.
  - Particles (`MolangParticle`, mclib's MathBuilder under Lunar's snowstorm parser `y.b.b`): precedence `+ -` 1,
    `* / %` 2, `^` 3, comparisons and logic 5; `x / 0` is x; `==` and truth have a 1e-5 tolerance; names are kept
    as written (no alias folding).
- **Molang queries** as Lunar computes them (`e.d.d.c.e`): `distance_from_surface` (with water above the feet' block,
  from the feet to the first air block above, less one; else 0), `surface_blocked` (from the head's block past any
  water), `body_x_rotation` 0 on 1.8, `head_y_rotation` wrapped to ±180°, `lunar.get_light_level(block, sky)` (raw
  chunk light one block up, no time-of-day darkening, 15 without a world), and `lunar.is_state_*` /
  `lunar.is_or_was_state_*` read as variables.
- **Context variables** (`c.*`): `CosmeticContext` ports Lunar's natives (`e.d.d.c.b`) and computes all of them once
  per frame from the queries, as Lunar's animation processor does. The old `functions.molang`/`constants.molang`
  are gone; `c.pi` is unset (reads 0), as in Lunar.
- **Emote particles** follow Lunar's Snowstorm port (`y.c.a`, drawn by `y.d.b`):
  - Lunar's own copy of the particle atlas (`lunar:particles/textures/default_particles.webp`).
  - Quads with a half-extent of 1.125 × size; `rotate_xyz` is mirrored left to right and `lookat_y` upside down.
  - Ages in whole ticks; lifetimes truncated to ticks; a particle moves in the tick it spawns.
  - Steady rate: `ceil(age × rate)` in total (default max 50), after every tick and frame (stage 14). Instant: once
    per start.
  - Looping lifetime cycles over `max(active, sleep)`, resetting the emitter age and re-rolling its randoms. A once
    lifetime runs 20× its active time, as Lunar compares seconds with ticks.
  - A point shape keeps a random direction unless given an array. The sphere's direction is a normalised cube sample
    with a linear radius. The disc is the XZ plane turned 90° about its normal. Radii default to 0.
  - Dynamic motion integrates with the previous tick's acceleration and drag. Rotation acceleration accumulates.
    Parametric motion adds the spawn position and defaults the rotation to 0.
  - Local space: position + rotation follows the emitter; position only stays where it spawned; neither uses world
    axes at the spawn point. Emitters move every frame. A `particleEffect` emitter sits on its scheme's bone.
  - Flipbook fps defaults to 0 and the frame may reach `max_frame`. A kill plane kills only on crossing (stage 14:
    in Lunar's coordinates, see there).
  - 8-digit hex colours past 0x7FFFFFFF are white. Lit schemes take the world's light at each particle.
  - Collision, per-frame spawning and the sort across emitters followed in stage 14.
- **Locker title bar and preview header** (measured, stage 13): logo (pure white), title, settings and kebab 1-2 units
  lower; "Your Loadout" 10 units in grey-300 beside a 10-unit head; larger help, collapse and close. (The preview
  hint's colour was corrected in stage 14.)

## Stage 14: fonts, particles, shoulder flip, account switch

- **DM Sans weights.** Lunar's CSS asks for 400, 450, 500, 700 and 800. Ultralight's WebKit accepts only hundreds,
  so `font-weight: 450` is dropped and the text inherits 400: everything Lunar marks 450 or leaves at the default is
  DM Sans Regular (measured: the preview hint is exactly Regular's width). That is the tooltips, right-click and
  kebab menu labels (sort menus stay 500), inputs and their placeholders and counters, the emote and badge info
  lines, Acquired and expiry, settings descriptions and switch labels, empty-state subtitles, the jam artist and the
  jam tooltip lines, and the Nametag page's notes. The jam tooltip's name is 800 (ExtraBold) and jam lyrics are
  500 italic. `LockerUi.Weight` names the five bundled faces; the boolean overloads mean Medium or Bold.
- **Whole-pixel advances.** Ultralight rounds each glyph's advance to a pixel; `LockerUi` does the same at the
  pixel size it draws (`PixelGrid.textScale` measures with the screen's scale without reading GL).
- **Remaining text difference:** grey Regular text has 5–9% more ink than Lunar's (white and Medium text match).
  Ultralight's glyph gamma depends on the text colour; its curve isn't public, so the mod keeps one 1/1.8 curve.
- **Tooltips** (`s0`, box `fW`): #0c0d12, 8 by 12 px padding, 8 px corners, 12 px space-11 text on an 18 px line.
  The preview hint (`bs`) is a 16 px info icon, a 10 px gap and space-10 text. Measured placements: the preview
  toolbar and item picker 1 unit lower, the eye icon 16 px, the shirt #a6a6aa (white on hover), the title-bar "?"
  opaque. Menus: Lunar's kebab icons (rocket, arrows) and 29/31 px rows; sort rows with Lunar's icons, white when
  chosen or hovered. Jam cards are inset 2 units and 50 tall with Lunar's rounded play icon; the jam tooltip opens
  right of the card and is cut off at the web view's edge (16 px short of the window). Nametag page and settings
  icons as measured. The Items icon is Lunar's `item-40x40.png`.
- **Emote particles** (`y.c.a`, `y.d.b`):
  - Collision (`y.c.a.a.e.d`, priority 50): on by default; skipped for parametric particles, moves over 10 blocks,
    unloaded chunks and the Locker preview's world. The particle's box (its radius around the previous position) is
    grown both ways by the move (1.8's `expand`), then the move is clipped Y, X, Z against `World.getCollisions` for
    the emitter's player. On contact a particle dies (`expire_on_contact`) or rests a radius off the box, its
    acceleration factor on each blocked axis times minus the restitution (Blockbuster scales the velocity by that
    factor when moving), and the collision drag adds to its drag. A local-position particle leaves its emitter's
    space; one that followed rotation still turns its moves with the emitter.
  - Steady spawning runs after every frame as well as every tick, at the partial tick
    (`ceil((age + partial) × rate)`).
  - Motion components (dynamic, parametric) see the particle's age after the tick's increment, as Lunar evaluates
    them after `c(particle, 0)`.
  - Kill plane: Lunar compares local coordinates for local-position particles and world position less the emitter's
    current position for the rest; a position-only particle compares its raw world position. A value of exactly 0
    is on neither side.
  - All emitters draw in one pass just before the hand (Lunar's world-render event), farthest first by their position,
    and each emitter's particles farthest first, both from the view entity's interpolated position (`c.f.a$a`). GUI
    previews still draw in place.
- **Shoulder flip** (`e.d.g.d.isShoulderFlipped`): true for a pet (`e.e.a.e`) whose settings have `flipShoulder`, the
  flag the Locker calls Swap Arm (FLIP_ARM). Lunar's queries (`e.d.d.c.e`) then negate `local_x_velocity`, the head
  and body Y rotations and every limb rotation; head yaw is wrapped after negating. Only pets mirror.
- **Account switch** (`client.a` → `u.h.z.bLh`, `u.h.i.bLl`): outfits, the default outfit, everyone's worn cosmetics,
  logos and radio go at once; the connection restarts. Owned items, favourites, the wheel, sprays, badge and colours
  stay until the new account's Logins replace them (about a second). The Locker keeps showing a loaded inventory
  through a disconnect or switch instead of "Connecting to Lunar...".

## Scrolling: pixels and Ultralight's animation

Lunar's Locker is a web page in Ultralight, so it scrolls by pixels. The mod used to scroll by whole rows, a jump of
117.5 units (235 px) per wheel event, and OneClient's Pylon rounds `Mouse.getEventDWheel` to whole notches, so on a
trackpad the grid sat still and then jumped a row.

- **Input** (`Wheel`). Lunar 1.8 hands its browser `getEventDWheel / 120` and scrolls 100 CSS px a notch on macOS
  (`WheelScrollDistance`: 3 lines of 33.3 px times UI Scroll Speed, 100% by default). It keeps the fraction of a pixel
  and sends whole pixels (`ui.osr.browser.a.a`). The mod reads Pylon's unrounded `getEventDWheelPrecise` when present
  (plain LWJGL 2 falls back to `getEventDWheel`) and converts the same way. The preview zoom still takes notches,
  before the page sees them (`ui.osr.e.d`); the emote wheel's page turn only sees events worth a whole pixel.
- **Animation** (`SmoothScroll`). Ultralight's WebKit animates every wheel step: CSS `ease` from where the content is
  to the previous destination plus the step, over distance / 1.5 CSS px per ms, at most 200 ms. One notch takes
  67 ms. A step that can't move does nothing. The curve was fitted to frame captures of real Lunar (RMS 1.8 px, mostly
  Ultralight's ~60 Hz repaint). Lunar's CSS sets no `scroll-behavior`, `scroll-snap` or `overscroll`. As in vanilla
  1.8, both games handle input once per 50 ms tick, so a trackpad scrolls in eased steps 50 ms apart; offsets are drawn
  every frame on the framebuffer's pixel grid.
- **Every list** scrolls this way: the cards (cosmetics, emotes, sprays), jams, Fits, Skin Changer, the Nametag page,
  the sidebar, the settings modal, a cosmetic's settings, the Switch Outfit picker and the kebab. Rows show partly at
  both edges, clipped to the list (emote and spray card models included), and only cards that touch the box draw.
  Clicks and hovers reach only the visible part of a card.
- **Ranges**. Lunar's cards, jams and skins share window-base's scroll container (2 px padding, 2 px taller than the
  visible grid), so they scroll `content - visible + 1` unit: 23 cosmetics scroll 1234 px, the last name row ending
  at the grid's bottom. Fits start 5.5 units down, put Create 4.5 further, and end 100 units after the last row's step.
  The mod used to stop with only two rows left, short of that range, and Fits didn't scroll at all.
- **Scrollbars**. The thumb is the visible share of the track and moves with the offset; Fits and the Skin Changer
  now have one, as in Lunar. Lunar's equipped-list `revealCosmetic` jumps (no animation) to put the row above the
  item at the top (`scrollToIndex`).
- Scrolling a full Cosmetics grid costs about 0.3 ms a frame more than idle (1.8 vs 1.5 ms average, p95 3.0 ms). The
  only hitch was 93 ms, once, the first time unseen cards' models loaded.

## Wings and emotes (31-wings-emotes.md, audit 9)

A player reported classic wings sticking out sideways and forward on Locker cards, and distorted emotes (Bongo Cat,
Wave) on a server.

- **GEK cube faces** (`GekModel.cube`) are now Lunar's GeckoLib quad builder (`e.d.d.a.b.c`, `.a.a`, `.a.d`). In Lunar's
  model frame (this mesh's frame with X negated) the "west" UV goes on the face at its smallest X, so here on the max-X
  face. Each face takes Lunar's corner set, u flipped unless the cube mirrors, then `uv_rotation`. Mirroring swaps the
  west and east corner sets, and for per-face UVs also up and down; the box itself no longer mirrors. The old corners
  turned up faces 90 degrees and down faces 180, and put west and east UVs on swapped faces. Classic wings'
  membranes are up and down faces, so they showed as torn triangles pointing forward. Seen side by side with Lunar on
  Orange Galaxy Wings (card, preview, world). Hats, pets, suits, cloaks and auras look as before.
- **Emote skinning** (`BobjModel.skin`): Lunar sends each skinned vertex with w = the sum of its weights as a
  4-component vertex (`r.a.a.f.a.a.c`), so GL divides by it. `slim_simple` has hand vertices whose weights sum to
  1.235, so slim players' hands were 4 to 8 px off.
- **Bezier keyframes** (`BobjAnimation.bezier`): Lunar's `r.a.a.f.a.b.g$a.BEZIER`. Handles are normalised to the
  segment, their frames clamped to [0, 1], t solved for the frame fraction (`r.a.b.a.b.v`: Newton, then bisection), in
  floats. The mod had treated the handle values as control points against the raw fraction. Arm angles were off by up
  to 26 degrees in Bongo Cat, 108 in Orange Justice and 373 in Breakdance.
- **Alone tiles** (equipped list, fit items): classic wings get Lunar's attachment (above). They used to draw upside
  down below the tile.
- **Placement** (`Placement`): the transforms from a player model's (or a tile's) space to a cosmetic model, as
  functions of plain inputs (`Placement.Wearer`: sneaking, emote state, armour, hat-layer pixels), which the layers
  and `lunarDiff` call alike. `lunarDiff` runs them against Lunar's own placement code (below). What that changed:
  - **During an emote**, cosmetics hang off the emote bone as Lunar's `e.e.b.d.a` and `e.e.b.e` place them: the
    bone's global matrix in the BOBJ body's space, Rz(180), then for GEK 0.3 down on the shoulder or a half turn about
    Y, for legacy a half turn about Y for hats or 0.35 down (December 2026; it was a quarter turn back for hats). The mod had used the bone's skin matrix in model space,
    so shoulder items sat 0.083 blocks high, legacy body items 0.033, and heads 1/8 px. NONE-attached suits keep the
    model's frame; Lunar's own draws them from its emote body's frame with no bone, 1.51 blocks below the feet, which
    looks like a bug and isn't ported (an expected difference in `lunarDiff`; only `dino_tail` draws mid-emote).
  - **Suits' armour bones** follow the player model's parts as Lunar's `e.d.f.g.a` sets them, during an emote too
    (Lunar's emote renderer hands its cosmetics the player model as the last vanilla draw left it): each bone moved by
    its part's pivot (x as Lunar's `pivot - x`, so legs sit 0.1 px further out than the mod had them) and turned to
    the part's angles, replacing the bone's own rotation. The emote-bone overrides the mod had used mid-emote are gone.
  - **Cloaks mid-emote**: the cloth cloak hangs off the emote's `low_body` bone then 0.35 down (`v.b.b.e.a(m, g)`),
    the static one off `low_body`, 0.375 up, Rz(180) (LayerCape's mixin), both from the bone's global matrix.
  - **Pet cards** don't mirror for Swap Arm: Lunar mirrors only on a wearer (`e.e.b.d`), never on a card.
  - **Hat height offset** (legacy hats): the stored setting, a tenth of a block per unit, for any headwear-type item;
    Lunar's slider range (`heightOffsetRange`) only bounds the slider. The mod clamped to the range and skipped items
    without one.
  - **Locker models** (the preview mannequin and your own player drawn in the Locker, Lunar's dummy players) meet no
    armour or skin-layer condition and get no chestplate lift, as in Lunar (`c.f.h.g.c.g.iT`). The mod applied the
    skin-layer offsets when your skin had hat pixels.
- Not changed: a missing `attached_bone` defaulting to HEAD (only companions omit it, and they never attach).
- Probe: `npc <ids|-> <distance> <yaw>` spawns another player offline wearing your skin and these cosmetics, and
  `npcEmote <id>` plays an emote on it through the UseEmotePush path.

## Performance

The mod should cost nothing you can measure when nobody near you wears Lunar cosmetics, and as little as possible
when a crowd does, without changing what you see. Measured on a laptop, 1280x720, RD 12, on the
perf-audit scenes (`review/41-perf.md` and `42-gpu.md` have the tables and the method). The rules:

- **Same output.** The CPU changes do the same arithmetic in the same order, or leave out only terms that are exactly
  signed zeros: bit for bit. Two changes the user accepted aren't: GPU skinning moves vertices by float rounding, and
  Argentum batching the nametag logos can reorder overlapping nametags (both below). `lunarDiff` (0 differences, the
  GPU path's shader maths included), a bit-for-bit comparison of the old and new mesh code, and `GekSkinTest` back it.
- **GEK poses are cheap per frame.** `GekModel.pose` writes into a per-instance `GekModel.Buffer`: the pose map is
  resolved to a per-bone array once (its keys by identity, the same strings every frame), a bone's local matrix is
  built in closed form (`GekModel.local`: rotation, scale and pivot in one step, then one affine product with its
  parent's) and kept when its inputs are bit-for-bit the last ones and its parent didn't move. The closed form matches
  the five 4 x 4 products it replaced up to float rounding (`lunarDiff` and `GekSkinTest` hold it to Lunar and to the
  CPU mesh). A cube's pose-independent part (corners, UVs, face directions, its pivot rotation) is worked out once
  (`Prepared`); vertices are only written (`GekModel.fill`) when a CPU draw or a Locker card's bounds need them.
- **Per-tick and per-draw work is read once.** `TickBlend` builds its blended map once per tick and blends in place
  each frame; a GEK definition's `transformations` (`Placement.steps`), `hide_*` flags and Mini Me type are parsed once;
  the per-tick context variables use prebuilt names; nametag label stripping is remembered per text; `Viewer.visible`
  answers each player once per frame and tick. A cosmetic's glow and base passes share one draw setup (state,
  placement, uploaded bones) and differ only in the bound texture, glow first as before.
- **Unchanged meshes replay a display list** (`GlMesh.Cache`): once a mesh has been drawn unchanged in an earlier
  frame its immediate-mode calls are compiled and replayed until its buffer's version changes. Same vertices, same
  current normal afterwards; vanilla's own model parts draw the same way. Animated meshes keep drawing directly, with
  a normal per vertex as before (a normal per face was slower on Apple's driver: longer frames, same render-thread
  CPU).
- **GEK meshes skin on the GPU** (`GekSkin`, since the user accepted float-rounding differences). A model's faces go to
  a vertex buffer once (`GekModel.skin`: each corner with its cube's own rotation applied, its bone's index, UV, a
  face code and the cube-rotated face direction). A frame only poses the bones (`GekModel.pose`: world matrices and
  which bones draw) and sends each drawn bone's world matrix and normal matrix (24 floats) to a GLSL 1.20 vertex
  shader, at most 128 bones per draw call, one draw per run of drawn bones. The shader does what `GekModel.cube`
  does (position, normal matrix or the raw direction when singular, `fixInvertedFlatCube`, Lunar's byte normals)
  and then what the fixed-function vertex stage did (modelview and projection, normalise, Minecraft's two lights with
  colour material, texture matrices, fog distance). There is no fragment shader, so texturing, the lightmap, fog,
  alpha test and blending stay fixed-function. Same faces in the same order, same state; positions differ by float
  rounding (`GekSkinTest`: worst 1e-6 blocks over every cached model and random poses; a byte normal now and then one
  step off where the CPU value sits on a step boundary).
  - **The CPU draw stays** (`GekModel.fill` + `GlMesh`) and is used when shaders don't compile or link here, when
    another program is bound at the draw (a shader pack's pipeline), when a model's buffer can't be built, with
    `-Dlunarviewer.cpuSkinning=true`, and for a pose with a bone that has a rotated cube and a singular or
    near-singular matrix: `cube` then takes the normal's sign, or whether it uses the raw direction, from the
    rounding noise in that cube's own determinant, which the bone's can't reproduce. Lunar's own animations do that
    in 0.5% of sampled poses (pet blinks).
  - Locker cards that frame a model by its bounds fill in the vertices for that.
- **Per-frame lookups don't allocate**: `CosmeticType.of` is memoised, `DrawRules.Settings.current` is reused while
  the settings stay, `Viewer.visible` returns the equipped list itself when nothing is filtered and keeps a filtered
  list for the frame. Badlion and Dawn call `Viewer.visible`, `Assets.cape`, `DrawRules.Wearer.of`,
  `DrawRules.Settings.current` and `DrawRules.cloakDraws` (and read `Assets.catalog`, `Assets.textures`,
  `Assets.Entry.category`, `Equipped.id`/`settings`, `CosmeticSettings.DEFAULT`, `LockerPreview.picking`) through
  method handles, so those names and signatures stay.
- **Locker**: its item lists are built once per tick (and again after an ownership reply or a size change), sorted on
  a name lower-cased once per item; before, every count and lookup rebuilt and re-sorted thousands of items, about ten
  times a frame.
- **Release feed**: `LauncherVersion` checks Lunar's release feed at most once a day (`config/lunarviewer/launcher-feed.txt`);
  a failed check uses the last answer; a refused sign-in after a cached answer checks again at once.
- **OneClient's Argentum and nametags.** Argentum batches nametag text and backgrounds and draws them later, pass
  by pass, for all tags at once. The logo, Lunar+ dot and badge on a nametag (`Hooks.tagQuad`) are quads in its
  text format (POSITION_TEX_COLOR, the tint in the vertices) with their state set through `GlStateManager`, where
  Argentum reads it, so Argentum batches them too. They used to be a format it can't batch, which made it draw its
  pending batch first, and its next batch then waited on the GPU (that, and a `glFlush` to soften it, was most of a
  crowd's cost). Accepted by the user: a logo now draws after the text of every tag in its pass, so where nametags
  overlap the order can differ. Texture, position, size, tint and the see-through pass (no depth test, 0.15 alpha)
  are what they were. Without Argentum the quads draw at once, in the label's state, as before.

## Differential harness (`lunarDiff`)

`./gradlew lunarDiff` loads installed Lunar's real classes (the 1.8 bake, `lunar.jar`, its genesis, common and legacy
jars, from `~/.lunarclient`; nothing of Lunar is committed) in a child class loader and runs them beside the mod's code
over the whole catalog, comparing numbers. It skips with a note when Lunar isn't installed. Lunar runs headless in its
own JUnit test mode (`util.aQ` initialised from an `org.junit` class), with `MC_VERSION` set to 1.8 and its platform's
version read from `versions.conf`; objects whose constructors reach the live client are allocated without them.
`DiffRedirect` rewrites a few call sites as Lunar's classes load: the client clock, unseeded random draws, thread
starts in static initialisers, a cosmetic's animation lookup, a legacy model, renderer and skin lookups (`DiffHooks`),
and drops the animation-frame and texture plumbing beside the placement matrix in `u.h.i` and `e.e.b.e`. Random draws on both sides come from
one deterministic stream (`DiffHooks.stream`, the mod's through `Molang.unseeded`), so random animations, Molang and
particles compare by value.

Covered: GEK bake, GEK keyframes (random ones included), cosmetic Molang (catalog plus synthetic expressions, random
ones included), particle Molang, `c.*` context variables, GEK controllers over a scripted run (timelines included),
emote bone matrices, skinning, props, fade and playback clock, emote particle emitters (with and without a world), the
cloth cloak's simulation and strip, legacy OBJ, texture animation, and cosmetic placement on a player: the matrix from
the player model to every GEK and legacy cosmetic over a grid of wearer states (sneaking, slim, head turns, armour,
Swap Arm, hat-layer pixels, hat height, Locker models, first person, mid-emote), Lunar's side through its renderer
(`u.h.i.a`, `e.e.b.e.a`) with its player and model as proxies of its bridge interfaces (`DiffPlacement`), the mod's
through `Placement` into a recording fake LWJGL 2 GL (`GlRecorder`, `src/lunarDiff/java/org/lwjgl`). GL state per
draw: Lunar's 1.8 render system started headless (`DiffRender`: vertex formats, GL bridges, pipelines and render types
as `legacy.a.enable` builds them; a blank client with a real texture manager and lightmap on both sides; Lunar's GL
state copy kept equal to the recorder), then each path's real draw (GEK `v.b.c.d`, legacy `util.j.d`, static cloak
`util.h`, cloth `v.b.b.e`, particles `y.d.b`, sprays `u.h.J`) against the mod's from vanilla's pass states and 48
random ones (`DiffGlState`), and the emote body and props (`r.a.a.f.a.a.c.a` with Lunar's own materials inside its
emote renderer's state calls). Cloaks (`DiffCloak`): the cloth cloak's attachment (Lunar's `v.b.b.e.a` on the bake's
own cape part, mid-emote included) and the static cloak's (the bake's own `LayerCape` on a bake player). The Locker
(`DiffUi`): the display table, model element frames (preview, cards, emote cards, wheel slots; `ui.osr.e.c.c`) and
every cosmetic alone (`ui.osr.e.c.a`, with Lunar's own model bounds). Suits (`DiffPlacement`): the posed mesh with
Lunar's armour-bone overrides (`e.d.f.g.a`). Draw or not (`DiffDraw`): Lunar's predicates (its holder's listing
`e.f.b.En`, `u.h.i`, `e.e.b.e`, LayerCape, the cloth renderer, the first-person handler `v.b.c.c`) against
`DrawRules` over a matrix of wearer states and settings, with Lunar's client services as a stand-in (`DiffClient`).
Documented differences left unported are listed apart and don't fail the run (`DiffReport.expect`). See
`review/37-differential5.md` for what isn't covered. `-PlunarDiff.args="only=<kind> asset=<name>[,<name>...]"` narrows a
run; `-PlunarDiff.dump=true` (with `-PlunarDiff.from=<tick>`, `-PlunarDiff.bone=<name>` and `-PlunarDiff.dbg=<bone>`
for controllers) prints internals. The reports are `review/33-differential.md` to `37-differential5.md`.

## Self-updater (`Updater`)

Not a Lunar feature: friends running the mod should get fixes without reinstalling by hand. `Updater` is one portable
file (JDK, Gson, SLF4J and Fabric Loader only) shared with the Badlion, Dawn and LabyMod ports; `AUTO-UPDATE.md` beside
the repos is the port spec.

- **Source.** GitHub's `releases/latest` for `spikyspikyspiky/lunar-oneclient`, unauthenticated (60 requests an hour
  per IP; the mod asks at most every six hours, remembered by `config/lunarviewer/update/last-check`). Modrinth was
  considered and rejected.
- **Trust.** A release must carry `lunar-oneclient-<version>.jar` and `.jar.sig`: an Ed25519 signature (the JDK's own
  EdDSA, no new library) over the jar's SHA-256, checked against the public key in `Updater.PUBLIC_KEY`. The jar's
  own fabric.mod.json must be `lunarviewer` at the tag's version, so an older signed jar re-served under a newer tag
  is refused. Versions compare as dotted numbers; anything unparseable, equal or older never installs.
- **Swap.** OneClient's mod list is its database; the cluster's `mods/` entries are symlinks into its package store
  (hard links or copies on Windows), rebuilt at launch. Its launch-time sync treats a plain file at an entry's name
  with a new hash as "replaced by hand": it imports the new file and switches the old copy off. Right after the game
  exits it only imports unknown file names, so it leaves a replaced entry alone. So the updater keeps the entry's
  name, copies the verified jar beside it as a dotfile (OneClient skips those) and renames it over the entry in a
  shutdown hook. On macOS and Linux a rename replaces the link itself while the JVM keeps its open store file. On
  Windows the entry's file is the open jar and can't be replaced while the game runs, so the rename fails and
  `Updater.Swap`, extracted as a single class file, runs in its own JVM, waits for the game's PID to exit and
  renames then. OneClient stops games by PID (not by process group), so the helper outlives the game.
- **Killed games.** OneClient's stop button on Windows ends the game without shutdown hooks. The pending jar stays,
  is re-verified at the next launch and armed again.
- **Opt-out.** Auto-update (Updates) on the config page, read at launch and at shutdown. With the master switch off
  the mod makes no requests (MASTER-TOGGLE.md), so it doesn't update either.

