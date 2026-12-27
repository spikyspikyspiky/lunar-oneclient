package lunarviewer;

import java.io.IOException;
import java.util.UUID;
import net.minecraft.client.Minecraft;

/**
 * Test-only (separate jar, never in the release): the bench agent calls these through
 * {@code !call lunarviewer.BenchProbe <method>} to exercise rendering offline, without a Lunar account.
 * Data goes through the same entry points the Lunar websocket uses.
 */
public final class BenchProbe {
  // Catalog ids: an animated WebP cloak, a GEK hat, a GEK pet, a legacy OBJ bandanna, a GEK backpack.
  private static final int[] COSMETICS = {9691, 9642, 9697, 9619, 9626};
  private static final int EMOTE = 11;

  private static UUID self() {
    return Minecraft.getInstance().player.getUuid();
  }

  /** A cosmetics push for the local player, as SubscribeV2 delivers it, plus a Lunar logo and badge. */
  static void equip() throws IOException, ReflectiveOperationException {
    // Offline, each failed Lunar sign-in (every 60 s) clears all viewer data; hold off retries.
    java.lang.reflect.Field retry = Backend.class.getDeclaredField("retryAt");
    retry.setAccessible(true);
    retry.setLong(Viewer.backend, Long.MAX_VALUE);
    Proto.Writer push = Proto.write()
        .bytes(1, Proto.uuid(self()))
        .bytes(2, Proto.write().number(1, 0x3fa9f5).build())
        .bytes(4, Proto.write().number(1, 0).build())
        .number(7, 1);
    for (int id : COSMETICS) push.bytes(6, Proto.write().number(1, id).bytes(2, new byte[0]).build());
    Viewer.acceptCosmetics(Proto.parse(push.build()));
    Viewer.logos.put(self(), new Badges.Logo(0x3fa9f5, 0, 1, false));
  }

  /** Like {@link #equip}, with these cosmetics (comma-separated catalog ids). */
  static void equipIds(String ids) throws IOException, ReflectiveOperationException {
    equip();
    Proto.Writer push = Proto.write().bytes(1, Proto.uuid(self())).bytes(2, Proto.write().number(1, 0x3fa9f5).build())
        .bytes(4, Proto.write().number(1, 0).build()).number(7, 1);
    for (String id : ids.split(",")) push.bytes(6, Proto.write().number(1, Integer.parseInt(id)).bytes(2, new byte[0]).build());
    Viewer.acceptCosmetics(Proto.parse(push.build()));
  }

  /** Like {@link #equipIds}, with every cosmetic marked as cloth (cloaks then use the cloth simulation). */
  static void equipCloth(String ids) throws IOException, ReflectiveOperationException {
    equip();
    Proto.Writer push = Proto.write().bytes(1, Proto.uuid(self())).bytes(2, Proto.write().number(1, 0x3fa9f5).build())
        .bytes(4, Proto.write().number(1, 0).build()).number(7, 1);
    for (String id : ids.split(",")) push.bytes(6, Proto.write().number(1, Integer.parseInt(id)).bytes(2, new byte[0]).number(3, 1).build());
    Viewer.acceptCosmetics(Proto.parse(push.build()));
  }

  /** Opens the pause menu (a singleplayer pause). */
  static void pause() { Minecraft.getInstance().pauseGame(); }

  /** Logs why your emote does or doesn't draw in the world. */
  static void emoteDebug() {
    net.minecraft.client.entity.living.player.LocalClientPlayerEntity p = Minecraft.getInstance().player;
    System.out.println("[probe] emoteDebug body=" + LunarEmotes.bodyModel(p) + " skin=" + p.getSkinTextureLocation()
        + " modern=" + LunarEmotes.modernSkin(p.getSkinTextureLocation()) + " shows=" + Viewer.showsEmotes(p.getUuid())
        + " playing=" + LunarEmotes.pendingOrPlaying(p.getUuid()) + " rendered=" + LunarEmotes.rendered(p.getUuid())
        + " paused=" + Minecraft.getInstance().isPaused() + " invisible=" + p.isInvisible());
    Object texture = Minecraft.getInstance().getTextureManager().get(p.getSkinTextureLocation());
    String detail = texture == null ? "null" : texture.getClass().getName();
    if (texture instanceof lunarviewer.mixin.HttpTextureAccessor http) {
      java.awt.image.BufferedImage image = http.lunarviewer$image();
      detail += " uploaded=" + http.lunarviewer$uploaded() + " image=" + (image == null ? "null" : image.getWidth() + "x" + image.getHeight());
    }
    System.out.println("[probe] emoteDebug texture=" + detail);
  }

  /** Logs what the viewer holds for the local player (client.log). */
  static void dump() {
    UUID id = self();
    System.out.println("[probe] self=" + id + " tab=" + (Minecraft.getInstance().getNetworkHandler().getOnlinePlayer(id) != null)
        + " logo=" + Viewer.logos.get(id) + " cosmetics=" + Viewer.cosmetics.get(id)
        + " textures=" + Assets.textures.size() + " status=" + Viewer.backend.status());
    java.util.List<Equipped> list = Viewer.cosmetics.get(id);
    if (list != null) for (Equipped e : list) System.out.println("[probe]  " + e.id + " " + Assets.catalog.get(e.id) + " loaded=" + Assets.textures.containsKey(e.id));
  }

  static void unequip() throws IOException {
    Viewer.acceptCosmetics(Proto.parse(Proto.write().bytes(1, Proto.uuid(self())).build()));
  }

  /** An emote push for the local player, as the emote service broadcasts it. */
  static void emote() throws IOException {
    LunarEmotes.allowLocalPlayback();
    LunarEmotes.use(Proto.parse(Proto.write().bytes(1, Proto.uuid(self())).number(2, EMOTE).build()));
  }

  /** true: third person facing the player; false: first person. */
  static void front(boolean on) {
    Minecraft.getInstance().options.perspective = on ? 2 : 0;
  }

  /** true: third person from behind (shows the cloak); false: first person. */
  static void back(boolean on) {
    Minecraft.getInstance().options.perspective = on ? 1 : 0;
  }

  static void debug(boolean on) {
    Minecraft.getInstance().options.debugEnabled = on;
  }

  static void tab(boolean on) {
    // Vanilla draws the tab list while the key is held; hold it virtually.
    net.minecraft.client.options.KeyBinding.set(Minecraft.getInstance().options.playerListKey.getKeyCode(), on);
  }

  /**
   * Runs the command in {@code <gameDir>/probe.cmd}: a method of this class and its arguments, each parsed
   * as the parameter's type (int, float, boolean or String). The agent passes no argument or one boolean,
   * so callers alternate {@code exec} and {@code exec true} to get past its repeat filter.
   */
  static void exec() throws Exception { exec(false); }

  static void exec(boolean ignored) throws Exception {
    String[] p = new String(java.nio.file.Files.readAllBytes(Minecraft.getInstance().gameDir.toPath().resolve("probe.cmd")), "UTF-8").trim().split("\\s+");
    for (java.lang.reflect.Method m : BenchProbe.class.getDeclaredMethods()) {
      if (!m.getName().equals(p[0]) || m.getParameterCount() != p.length - 1) continue;
      Object[] args = new Object[p.length - 1];
      Class<?>[] types = m.getParameterTypes();
      for (int i = 0; i < args.length; i++) {
        String v = p[i + 1];
        args[i] = types[i] == int.class ? (Object) Integer.parseInt(v) : types[i] == float.class ? (Object) Float.parseFloat(v)
            : types[i] == boolean.class ? (Object) Boolean.parseBoolean(v) : v;
      }
      m.setAccessible(true);
      m.invoke(null, args);
      System.out.println("[probe] exec " + String.join(" ", p));
      return;
    }
    System.out.println("[probe] no method for " + String.join(" ", p));
  }

  // ---- Stage 8: per-cosmetic settings in the metadata Struct ----

  /** Prints each owned cosmetic that has Lunar settings, with its current metadata. */
  static void ownedSettings() {
    for (Locker.Item item : Locker.items("all")) {
      Assets.Entry entry = Assets.catalog.get(item.id);
      if (!Locker.owns(item) || entry == null) continue;
      AnimatedCosmetic model = Assets.animated.get(item.id);
      java.util.List<CosmeticOptions.Option> options = CosmeticOptions.of(entry, model == null ? null : model.definition);
      if (!options.isEmpty())
        System.out.println("[probe] settings " + item.id + " " + entry.category + " '" + item.name + "' equipped=" + Locker.equipped(item)
            + " metadata=" + Locker.equipment(item.id).options + " options=" + options);
    }
  }

  /** Lunar's updateCosmeticOption for a built-in flag (CLOTH, OVER_HELMET, OVER_CHEST, OVER_LEGS, FLIP_ARM). */
  static void setting(int id, String flag, boolean on) {
    Equipped e = Locker.equipment(id);
    Locker.setEquipment(e.with(e.settings.with(CosmeticSettings.Flag.valueOf(flag), on)), true);
    System.out.println("[probe] setting " + id + " now " + Locker.equipment(id).options);
  }

  static void settingHeight(int id, float value) {
    Equipped e = Locker.equipment(id);
    Locker.setEquipment(e.with(e.settings.withHeight(value)), true);
    System.out.println("[probe] setting " + id + " now " + Locker.equipment(id).options);
  }

  /** The Locker's Equip/Unequip for an owned cosmetic. */
  static void toggleItem(int id) {
    for (Locker.Item item : Locker.items("all")) if (item.id == id) { Locker.toggle(item); return; }
  }

  static void showEquipment(int id) {
    Equipped e = Locker.equipment(id);
    System.out.println("[probe] equipment " + id + " " + e.options + " " + e.settings);
  }

  /** A Lunar logo, badge and these cosmetics (comma-separated ids) for every other player in Tab. */
  static void others(String ids) throws IOException {
    UUID self = self();
    for (net.minecraft.client.network.PlayerInfo info : Minecraft.getInstance().getNetworkHandler().getOnlinePlayers()) {
      UUID id = info.getProfile().getId();
      if (id.equals(self)) continue;
      Proto.Writer push = Proto.write().bytes(1, Proto.uuid(id)).bytes(2, Proto.write().number(1, 0x3fa9f5).build())
          .bytes(4, Proto.write().number(1, 0).build()).number(7, 1);
      for (String c : ids.split(",")) push.bytes(6, Proto.write().number(1, Integer.parseInt(c)).bytes(2, new byte[0]).build());
      Viewer.acceptCosmetics(Proto.parse(push.build()));
      Viewer.logos.put(id, new Badges.Logo(0x3fa9f5, 0, 1, false));
    }
  }

  /** Head yaw and pitch, with the body turned {@code bodyOffset} degrees from the head. */
  static void look(float yaw, float pitch, float bodyOffset) {
    net.minecraft.client.entity.living.player.LocalClientPlayerEntity p = Minecraft.getInstance().player;
    p.yaw = p.lastYaw = p.headYaw = p.lastHeadYaw = yaw;
    p.pitch = p.lastPitch = pitch;
    p.bodyYaw = p.lastBodyYaw = yaw - bodyOffset;
  }

  static void emoteId(int id) throws IOException {
    LunarEmotes.allowLocalPlayback();
    LunarEmotes.use(Proto.parse(Proto.write().bytes(1, Proto.uuid(self())).number(2, id).build()));
  }

  static void perspective(int view) { Minecraft.getInstance().options.perspective = view; }

  static void fps(int limit) { Minecraft.getInstance().options.fpsLimit = limit; }

  static void sneak(boolean on) { hold(Minecraft.getInstance().options.sneakKey, on); }

  static void forward(boolean on) { hold(Minecraft.getInstance().options.forwardKey, on); }

  private static void hold(net.minecraft.client.options.KeyBinding key, boolean on) {
    net.minecraft.client.options.KeyBinding.set(key.getKeyCode(), on);
  }

  static void inventory(boolean open) {
    Minecraft mc = Minecraft.getInstance();
    mc.openScreen(open ? new net.minecraft.client.gui.screen.game.inventory.SurvivalInventoryScreen(mc.player) : null);
  }

  /**
   * Opens a singleplayer world (harness for stage-1 parity checks; singleplayer only). Creates a flat survival
   * world with commands enabled if {@code saves/<name>} doesn't exist yet.
   */
  static void world(String name) {
    Minecraft mc = Minecraft.getInstance();
    boolean exists = new java.io.File(mc.gameDir, "saves/" + name).isDirectory();
    net.minecraft.world.WorldSettings settings = exists ? null
        : new net.minecraft.world.WorldSettings(404L, net.minecraft.world.WorldSettings.GameMode.SURVIVAL, false, false,
            net.minecraft.world.gen.WorldGeneratorType.FLAT).enableCommands();
    mc.options.pauseOnUnfocus = false; // the harness drives an unfocused window
    mc.startGame(name, name, settings);
  }

  /** Sends a chat line or command as the player (e.g. {@code chat /give @p bread 16}); '~' stands for a space. */
  static void chat(String a) { Minecraft.getInstance().player.sendChat(a.replace('~', ' ')); }

  /** Holds or releases a vanilla key by its GameOptions field (forwardKey, jumpKey, sprintKey, useKey, attackKey...). */
  static void key(String field, boolean on) throws ReflectiveOperationException {
    hold((net.minecraft.client.options.KeyBinding) net.minecraft.client.options.GameOptions.class.getField(field).get(Minecraft.getInstance().options), on);
  }

  /** One press of a vanilla key, as a real key press counts it (attackKey swings once). */
  static void click(String field) throws ReflectiveOperationException {
    net.minecraft.client.options.KeyBinding.click(((net.minecraft.client.options.KeyBinding) net.minecraft.client.options.GameOptions.class
        .getField(field).get(Minecraft.getInstance().options)).getKeyCode());
  }

  /** Selects a hotbar slot (0-8). */
  static void slot(int i) { Minecraft.getInstance().player.inventory.selectedSlot = i; }

  /** Warps the cursor to window pixel (x, y from the bottom-left, LWJGL convention). */
  static void cursor(int x, int y) { org.lwjgl.input.Mouse.setCursorPosition(x, y); }

  /** Holds or releases the emote wheel key, as its OneConfig bind callback would. */
  static void wheel(boolean down) throws ReflectiveOperationException {
    java.lang.reflect.Method m = LunarConfig.class.getDeclaredMethod("wheelInput", boolean.class);
    m.setAccessible(true);
    m.invoke(null, down);
  }

  /** Presses Emote Key {@code slot}, as its OneConfig bind would. */
  static void emoteKey(int slot) throws ReflectiveOperationException {
    java.lang.reflect.Method m = LunarConfig.class.getDeclaredMethod("emoteKey", int.class);
    m.setAccessible(true);
    m.invoke(null, slot);
  }

  /** Logs player state for scripted checks (client.log / latest.log). */
  static void state() {
    Minecraft mc = Minecraft.getInstance();
    net.minecraft.client.entity.living.player.LocalClientPlayerEntity p = mc.player;
    System.out.println("[probe] state perspective=" + mc.options.perspective + " screen=" + (mc.screen == null ? null : mc.screen.getClass().getSimpleName())
        + " emoting=" + Locker.emoting() + " playing=" + LunarEmotes.pendingOrPlaying(p.getUuid()) + " sneaking=" + p.isSneaking()
        + " sprinting=" + p.isSprinting() + " using=" + p.hasItemInUse() + " pos=" + p.x + "," + p.y + "," + p.z);
  }


  /** F1: hides the HUD and chat, for clean screenshots. */
  static void hud(boolean on) { Minecraft.getInstance().options.hideGui = !on; }

  /** Closes any screen (the pause menu included). */
  static void close() { Minecraft.getInstance().openScreen(null); }

  /** Respawns after death and closes the death screen. */
  static void respawn() { Minecraft.getInstance().player.respawn(); Minecraft.getInstance().openScreen(null); }

  /** Peaceful, frozen midday, golden apples (always edible) in slot 1: a stable scene for the parity checks. */
  static void setup() {
    for (String c : new String[] {"/difficulty 0", "/gamerule doDaylightCycle false", "/time set 6000", "/gamerule keepInventory true",
        "/clear @p", "/give @p golden_apple 16", "/weather clear 99999"}) chat(c);
    slot(0);
  }

  static void locker() { LunarConfig.openLocker(); }

  /** Holds or releases OneClient's Freelook key, as its bind callback would (hold mode). */
  static void freelook(boolean down) throws ReflectiveOperationException {
    Class<?> type = Class.forName("org.codeberg.chromatic.freelook.handler.FreelookHandler");
    type.getMethod("setKeyDown", boolean.class).invoke(type.getField("INSTANCE").get(null), down);
  }

  /** Starts or stops Freelook directly (its OneConfig mod toggle can keep the key path from running). */
  static void freelookDirect(boolean on) throws ReflectiveOperationException {
    Class<?> type = Class.forName("org.codeberg.chromatic.freelook.handler.FreelookHandler");
    type.getMethod(on ? "start" : "stop").invoke(type.getField("INSTANCE").get(null));
  }

  /** Sets Freelook's press mode (0 hold, 1 press and hold, 2 toggle), so the tests can start it directly. */
  static void freelookMode(int mode) throws ReflectiveOperationException {
    Class.forName("org.codeberg.chromatic.freelook.option.FreelookConfig").getField("pressMode").setInt(null, mode);
  }

  /** Opens this mod's OneConfig page. */
  static void page() { LunarConfig.openPage(); }

  /** Replaces your Lunar logo with {@code color,plus,badge,alwaysShow} (hex colours), to check badge and Lunar+ layouts. */
  static void logo(String spec) {
    String[] p = spec.split(",");
    Badges.Logo logo = new Badges.Logo(Integer.parseInt(p[0], 16), Integer.parseInt(p[1], 16), Integer.parseInt(p[2]), Boolean.parseBoolean(p[3]));
    Viewer.logos.put(self(), logo);
    Badges.request(logo.badge());
  }

  /** Sets a LunarConfig option by field name, e.g. {@code set tabIconsOnRight true} or {@code set cosmeticsVisibility 1}. */
  static void set(String field, String value) throws ReflectiveOperationException {
    java.lang.reflect.Field f = LunarConfig.class.getField(field);
    f.set(null, f.getType() == boolean.class ? (Object) Boolean.parseBoolean(value) : (Object) Integer.parseInt(value));
  }

  static void play(int id) { Locker.playEmote(id, 0); }

  private static net.minecraft.client.entity.living.player.RemoteClientPlayerEntity npc;

  /**
   * Another player offline: a remote player entity {@code distance} blocks ahead of you, turned {@code yaw} degrees from
   * facing you, wearing your skin and these cosmetics (comma-separated ids, or "-" for none) through the cosmetics push.
   */
  static void npc(String ids, float distance, float yaw) throws IOException {
    Minecraft mc = Minecraft.getInstance();
    net.minecraft.client.entity.living.player.LocalClientPlayerEntity me = mc.player;
    if (npc != null) mc.world.removeEntity(npc);
    UUID id = UUID.randomUUID();
    npc = new net.minecraft.client.entity.living.player.RemoteClientPlayerEntity(mc.world, new com.mojang.authlib.GameProfile(id, "Npc")) {
      @Override public net.minecraft.resource.Identifier getSkinTextureLocation() { return me.getSkinTextureLocation(); }
      @Override public String getModelType() { return me.getModelType(); }
    };
    double r = Math.toRadians(me.yaw);
    float facing = me.yaw + 180 + yaw;
    npc.setPositionAndAngles(me.x - Math.sin(r) * distance, me.y, me.z + Math.cos(r) * distance, facing, 0);
    npc.headYaw = npc.lastHeadYaw = npc.bodyYaw = npc.lastBodyYaw = facing;
    mc.world.forceEntity(-4242, npc);
    Proto.Writer push = Proto.write().bytes(1, Proto.uuid(id)).bytes(2, Proto.write().number(1, 0x3fa9f5).build())
        .bytes(4, Proto.write().number(1, 0).build()).number(7, 1);
    if (!ids.equals("-"))
      for (String c : ids.split(",")) push.bytes(6, Proto.write().number(1, Integer.parseInt(c)).bytes(2, new byte[0]).build());
    Viewer.acceptCosmetics(Proto.parse(push.build()));
    System.out.println("[probe] npc " + id + " wearing " + ids);
  }

  /** The npc's emote as a UseEmotePush from Lunar (0 stops it). */
  static void npcEmote(int emote) throws IOException {
    LunarEmotes.use(Proto.parse(Proto.write().bytes(1, Proto.uuid(npc.getUuid())).number(2, emote).build()));
  }

  // ---- Account snapshot and restore (stage 3: the Locker tests change the real account) ----

  private static final String[][] SERVICES = {
    {"cosmetic", "cosmetic.v2.CosmeticService"}, {"emote", "emote.v1.EmoteService"},
    {"badge", "badge.v1.BadgeService"}, {"spray", "spray.v1.SprayService"}};

  private static java.util.Map<String, Proto> logins() throws Exception {
    java.util.Map<String, Proto> result = new java.util.LinkedHashMap<>();
    for (String[] s : SERVICES)
      result.put(s[0], Viewer.backend.request(s[1], "Login", new byte[0]).get(15, java.util.concurrent.TimeUnit.SECONDS));
    return result;
  }

  private static Proto call(String service, String method, byte[] payload) throws Exception {
    Proto p = Viewer.backend.request(service, method, payload).get(15, java.util.concurrent.TimeUnit.SECONDS);
    System.out.println("[probe] restore " + method + " status=" + p.num(1));
    return p;
  }

  /** Readable account state: outfits, selection, badge, wheel, sprays, favourites. No tokens. */
  static String summary(java.util.Map<String, Proto> l) throws IOException {
    StringBuilder out = new StringBuilder();
    Proto c = l.get("cosmetic");
    out.append("selected ").append(c.msg(11).msg(2).uuid()).append(" conditional=").append(c.msg(11).all(1).size()).append('\n');
    java.util.List<String> outfits = new java.util.ArrayList<>();
    for (byte[] raw : c.all(10)) {
      StringBuilder line = new StringBuilder();
      Proto o = Proto.parse(raw);
      java.util.List<String> items = new java.util.ArrayList<>();
      for (byte[] e : o.all(3)) {
        Proto q = Proto.parse(e);
        items.add(q.num(1) + (q.has(10) ? "f" + q.num(10) : "") + (q.has(3) ? "c" + q.num(3) : "") + (q.has(2) ? "g" : ""));
      }
      java.util.Collections.sort(items);
      line.append("outfit ").append(o.msg(1).uuid()).append(" '").append(o.text(2)).append("' fav=").append(o.num(4))
          .append(" skin=").append(o.text(7)).append(" badge=").append(o.num(8)).append(" items=").append(items).append('\n');
      outfits.add(line.toString());
    }
    java.util.Collections.sort(outfits);
    for (String line : outfits) out.append(line);
    out.append("favorites ").append(new java.util.TreeSet<>(c.ints(9))).append('\n');
    out.append("badge ").append(l.get("badge").num(2)).append('\n');
    java.util.List<String> wheel = new java.util.ArrayList<>();
    for (byte[] raw : l.get("emote").all(8)) { Proto q = Proto.parse(raw); wheel.add((q.num(2) + 1) + ":" + q.num(1) + (q.num(3) > 0 ? "+jam" + q.num(3) : "")); }
    java.util.Collections.sort(wheel);
    out.append("wheel ").append(wheel).append('\n');
    java.util.List<String> sprays = new java.util.ArrayList<>();
    for (byte[] raw : l.get("spray").all(2)) { Proto q = Proto.parse(raw); sprays.add(q.num(2) + ":" + q.num(1)); }
    java.util.Collections.sort(sprays);
    out.append("sprays ").append(sprays).append(" owned=").append(l.get("spray").all(1).size()).append(" max=").append(l.get("spray").num(5)).append('\n');
    return out.toString();
  }

  /** Saves the account's raw Login responses to {@code path} and a readable summary to {@code path.txt}. */
  static void snapshot(String path) {
    new Thread(() -> {
      try {
        java.util.Map<String, Proto> l = logins();
        StringBuilder raw = new StringBuilder();
        for (java.util.Map.Entry<String, Proto> e : l.entrySet())
          raw.append(e.getKey()).append(' ').append(java.util.Base64.getEncoder().encodeToString(e.getValue().encoded())).append('\n');
        java.nio.file.Files.write(java.nio.file.Paths.get(path), raw.toString().getBytes("UTF-8"));
        java.nio.file.Files.write(java.nio.file.Paths.get(path + ".txt"), summary(l).getBytes("UTF-8"));
        System.out.println("[probe] snapshot saved " + path);
      } catch (Exception e) { System.out.println("[probe] snapshot failed " + e); }
    }, "probe snapshot").start();
  }

  /** Logs the current account summary to {@code path}. */
  static void accountState(String path) {
    new Thread(() -> {
      try {
        java.nio.file.Files.write(java.nio.file.Paths.get(path), summary(logins()).getBytes("UTF-8"));
        System.out.println("[probe] account state " + path);
      } catch (Exception e) { System.out.println("[probe] account state failed " + e); }
    }, "probe state").start();
  }

  /**
   * Puts the account back to a {@link #snapshot}: rewrites saved outfits that differ (an outfit deleted since is
   * re-created under a new id), re-selects, deletes outfits made since, re-equips the badge, wheel and sprays, and
   * restores favourites. Lunar's Login is a per-connection snapshot, so verify after {@link #reconnect}.
   */
  static void restore(String path) {
    new Thread(() -> {
      try {
        java.util.Map<String, Proto> saved = new java.util.HashMap<>();
        for (String line : java.nio.file.Files.readAllLines(java.nio.file.Paths.get(path))) {
          String[] p = line.split(" ");
          if (p.length == 2) saved.put(p[0], Proto.parse(java.util.Base64.getDecoder().decode(p[1])));
        }
        java.util.Map<String, Proto> now = logins();
        String C = "cosmetic.v2.CosmeticService";
        Proto sc = saved.get("cosmetic"), nc = now.get("cosmetic");
        java.util.Map<UUID, Proto> current = new java.util.HashMap<>();
        for (byte[] raw : nc.all(10)) { Proto o = Proto.parse(raw); current.put(o.msg(1).uuid(), o); }
        java.util.Set<UUID> keep = new java.util.HashSet<>();
        java.util.Map<UUID, UUID> moved = new java.util.HashMap<>();
        for (byte[] raw : sc.all(10)) {
          Proto o = Proto.parse(raw);
          UUID id = o.msg(1).uuid();
          byte[] body = o.without(1, 5, 6);
          if (!current.containsKey(id)) {
            Proto made = call(C, "CreateOutfit", Proto.write().text(1, o.text(2)).build()).msg(2);
            moved.put(id, made.msg(1).uuid());
            System.out.println("[probe] restore re-created " + o.text(2) + " as " + made.msg(1).uuid());
            id = made.msg(1).uuid();
          }
          keep.add(id);
          Proto now2 = current.get(id);
          if (now2 == null || !java.util.Arrays.equals(now2.without(1, 5, 6), body))
            call(C, "UpdateOutfit", Proto.write().bytes(1, Proto.write().bytes(1, Proto.uuid(id)).raw(body).build()).build());
        }
        java.util.List<UUID> extra = new java.util.ArrayList<>();
        for (UUID id : current.keySet()) if (!keep.contains(id)) extra.add(id);
        byte[] tree = sc.data(11);
        if (!moved.isEmpty()) {
          String hex = new String(tree, "ISO-8859-1");
          for (java.util.Map.Entry<UUID, UUID> m : moved.entrySet())
            hex = hex.replace(new String(Proto.uuid(m.getKey()), "ISO-8859-1"), new String(Proto.uuid(m.getValue()), "ISO-8859-1"));
          tree = hex.getBytes("ISO-8859-1");
        }
        call(C, "SelectOutfit", Proto.write().bytes(1, tree).build());
        // Lunar refuses to delete the selected outfit, so outfits made since go after the selection.
        for (UUID id : extra) call(C, "DeleteOutfit", Proto.write().bytes(1, Proto.uuid(id)).build());
        java.util.Set<Integer> fav = new java.util.HashSet<>(sc.ints(9)), favNow = new java.util.HashSet<>(nc.ints(9));
        for (int id : fav) if (!favNow.contains(id)) call(C, "FavoriteCosmetic", Proto.write().number(1, id).build());
        for (int id : favNow) if (!fav.contains(id)) call(C, "UnfavoriteCosmetic", Proto.write().number(1, id).build());
        call("badge.v1.BadgeService", "EquipBadge", Proto.write().number(1, saved.get("badge").num(2)).build());
        Proto.Writer wheel = Proto.write();
        for (byte[] raw : saved.get("emote").all(8)) wheel.bytes(2, raw);
        call("emote.v1.EmoteService", "UpdateEquippedEmotes", wheel.build());
        Proto.Writer sprays = Proto.write();
        for (byte[] raw : saved.get("spray").all(2)) sprays.bytes(1, raw);
        call("spray.v1.SprayService", "UpdateEquippedSprays", sprays.build());
        // Login answers with this connection's first snapshot; check with accountState after reconnect.
        System.out.println("[probe] restore done; reconnect and run accountState to verify");
        Minecraft.getInstance().executeTask(() -> { Locker.clear(); });
      } catch (Exception e) { System.out.println("[probe] restore failed " + e); e.printStackTrace(System.out); }
    }, "probe restore").start();
  }

  // ---- Stage 3: sprays and Locker tabs ----

  /**
   * Locally (no request) gives you every catalog spray and puts {@code ids} (comma-separated) in slots 1.., so the
   * placement path can be checked on an account without sprays. Lunar's server would refuse them.
   */
  @SuppressWarnings("unchecked")
  static void fakeSprays(String ids) throws ReflectiveOperationException {
    java.lang.reflect.Field owned = Locker.class.getDeclaredField("owned"), slots = Locker.class.getDeclaredField("spraySlots");
    owned.setAccessible(true);
    slots.setAccessible(true);
    java.util.Map<Integer, Long> sprays = ((java.util.Map<Locker.Kind, java.util.Map<Integer, Long>>) owned.get(null)).get(Locker.Kind.SPRAY);
    for (Integer id : LunarSprays.names().keySet()) sprays.put(id, 0L);
    java.util.Map<Integer, Integer> map = (java.util.Map<Integer, Integer>) slots.get(null);
    map.clear();
    int slot = 0;
    for (String id : ids.split(",")) map.put(slot++, Integer.parseInt(id));
    System.out.println("[probe] fake sprays " + sprays.keySet() + " slots " + map);
  }

  /** Places slot {@code slot}'s spray as the wheel does. */
  static void sprayWheelSlot(int slot) {
    Integer id = Locker.sprayWheel().get(slot);
    if (id != null) SprayPlacer.placeFromWheel(id);
  }

  static void sprayKey(int slot, boolean down) {
    if (down) SprayPlacer.keyDown(slot);
    else SprayPlacer.keyUp(slot);
  }

  static void sprayScroll(int direction) { SprayPlacer.scrolled(direction); }

  static void sprayRemove() { SprayPlacer.remove(); }

  /** Holds or releases the spray wheel key, as its OneConfig bind callback would. */
  static void sprayWheel(boolean down) throws ReflectiveOperationException {
    java.lang.reflect.Method m = LunarConfig.class.getDeclaredMethod("sprayWheelInput", boolean.class);
    m.setAccessible(true);
    m.invoke(null, down);
  }

  /** Sets the GUI scale (0 Auto) and lays the open screen out again, as the Video Settings button does. */
  static void guiScale(int value) {
    Minecraft mc = Minecraft.getInstance();
    mc.options.guiScale = value;
    net.minecraft.client.render.Window window = new net.minecraft.client.render.Window(mc);
    if (mc.screen != null) mc.screen.init(mc, window.getWidth(), window.getHeight());
    System.out.println("[probe] guiScale " + value + " -> " + window.getWidth() + "x" + window.getHeight());
  }

  /** Opens the Locker on a category ("all", "headwear", "pet", "spray", "outfit", ...). */
  static void lockerAt(String category) throws ReflectiveOperationException {
    LunarConfig.openLocker();
    Object screen = Minecraft.getInstance().screen;
    if (!(screen instanceof LockerScreen)) return;
    java.lang.reflect.Field f = LockerScreen.class.getDeclaredField("category");
    f.setAccessible(true);
    f.set(screen, category);
  }

  /** Logs the placed sprays (owner, id, position, face, rotation). */
  static void sprayState() throws ReflectiveOperationException {
    java.lang.reflect.Field f = LunarSprays.class.getDeclaredField("state");
    f.setAccessible(true);
    LunarSprays.State state = (LunarSprays.State) f.get(null);
    for (LunarSprays.Placement p : state.items)
      System.out.println("[probe] spray " + p.id + " at " + p.x + "," + p.y + "," + p.z + " face=" + p.face + " rot=" + p.rotation + " depth=" + p.depth);
    System.out.println("[probe] sprays placed=" + state.items.size());
  }

  static void sprayAim(int id) {
    SprayPlacer.Aim aim = SprayPlacer.aim(id, true, 0, 1);
    System.out.println("[probe] aim " + (aim == null ? "null" : aim.placement().x + "," + aim.placement().y + "," + aim.placement().z
        + " face=" + aim.placement().face + " support=" + aim.placement().support + " depth=" + aim.placement().depth + " valid=" + aim.valid()));
    System.out.println("[probe] spray items " + Locker.items("spray").size() + " listed=" + Locker.items("spray").stream().filter(Locker::listed).count());
  }

  /** Drops the Lunar connection; the next in-world tick signs in again, so Login answers with fresh data. */
  static void reconnect() { Viewer.backend.stop(); }

  /** Leaves the world for the title screen (the world saves), for the main-menu Locker. */
  static void title() {
    Minecraft mc = Minecraft.getInstance();
    if (mc.world != null) mc.world.disconnect();
    mc.setWorld(null);
    mc.openScreen(new net.minecraft.client.gui.screen.menu.TitleScreen());
  }

  // ---- In-game account switch, as OneClient's switcher does it (replacing Minecraft's session) ----

  private static net.minecraft.client.Session original;

  /**
   * Switches the game to another OneClient account in-process: mints its Minecraft token from OneClient's stored
   * refresh token (OneClient's app id; nothing is printed or written) and replaces the session. restoreAccount puts
   * the original session object back.
   */
  static void switchAccount(String name) {
    System.out.println("[probe] switching account to " + name);
    new Thread(() -> {
      try {
        String[] minted = mint(name);
        System.out.println("[probe] minted a session for " + minted[1]);
        Minecraft.getInstance().executeTask(() -> {
          try {
            if (original == null) original = Minecraft.getInstance().getSession();
            setSession(new net.minecraft.client.Session(minted[1], minted[0].replace("-", ""), minted[2], "msa"));
            System.out.println("[probe] switched account to " + minted[1]);
          } catch (Throwable failed) {
            System.out.println("[probe] account switch failed: " + failed);
          }
        });
      } catch (Throwable failed) {
        System.out.println("[probe] account switch failed: " + failed.getClass().getSimpleName() + " " + failed.getMessage());
      }
    }, "probe account switch").start();
  }

  static void restoreAccount() {
    if (original == null) return;
    setSession(original);
    System.out.println("[probe] restored account " + original.getUsername());
    original = null;
  }

  /** Minecraft's session field is final; reflection can't always write it, so this goes through Unsafe. */
  private static void setSession(net.minecraft.client.Session session) {
    try {
      java.lang.reflect.Field field = null;
      for (java.lang.reflect.Field f : Minecraft.class.getDeclaredFields())
        if (f.getType() == net.minecraft.client.Session.class) field = f;
      java.lang.reflect.Field theUnsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
      theUnsafe.setAccessible(true);
      sun.misc.Unsafe unsafe = (sun.misc.Unsafe) theUnsafe.get(null);
      unsafe.putObject(Minecraft.getInstance(), unsafe.objectFieldOffset(field), session);
    } catch (ReflectiveOperationException failed) {
      throw new IllegalStateException(failed);
    }
  }

  /** {uuid, name, token} for a OneClient account: refresh token, then Xbox Live, XSTS and Minecraft's login. */
  private static String[] mint(String name) throws IOException {
    java.nio.file.Path auth = java.nio.file.Paths.get(System.getProperty("user.home"),
        "Library/Application Support/Polyfrost/OneClient/auth.json");
    com.google.gson.JsonObject users = new com.google.gson.JsonParser()
        .parse(new String(java.nio.file.Files.readAllBytes(auth), java.nio.charset.StandardCharsets.UTF_8))
        .getAsJsonObject().getAsJsonObject("users");
    com.google.gson.JsonObject user = null;
    for (java.util.Map.Entry<String, com.google.gson.JsonElement> e : users.entrySet())
      if (e.getValue().getAsJsonObject().get("username").getAsString().equals(name)) user = e.getValue().getAsJsonObject();
    if (user == null) throw new IOException("no such account");
    String form = "client_id=9419b7ee-1448-4d1b-b52a-550d8f36ab56&grant_type=refresh_token&scope="
        + java.net.URLEncoder.encode("XboxLive.signin XboxLive.offline_access", "UTF-8")
        + "&refresh_token=" + java.net.URLEncoder.encode(user.get("refresh_token").getAsString(), "UTF-8");
    String ms = post("https://login.microsoftonline.com/consumers/oauth2/v2.0/token", form, true).get("access_token").getAsString();
    com.google.gson.JsonObject xbl = post("https://user.auth.xboxlive.com/user/authenticate",
        "{\"Properties\":{\"AuthMethod\":\"RPS\",\"SiteName\":\"user.auth.xboxlive.com\",\"RpsTicket\":\"d=" + ms
            + "\"},\"RelyingParty\":\"http://auth.xboxlive.com\",\"TokenType\":\"JWT\"}", false);
    String uhs = xbl.getAsJsonObject("DisplayClaims").getAsJsonArray("xui").get(0).getAsJsonObject().get("uhs").getAsString();
    com.google.gson.JsonObject xsts = post("https://xsts.auth.xboxlive.com/xsts/authorize",
        "{\"Properties\":{\"SandboxId\":\"RETAIL\",\"UserTokens\":[\"" + xbl.get("Token").getAsString()
            + "\"]},\"RelyingParty\":\"rp://api.minecraftservices.com/\",\"TokenType\":\"JWT\"}", false);
    String token = post("https://api.minecraftservices.com/authentication/login_with_xbox",
        "{\"identityToken\":\"XBL3.0 x=" + uhs + ";" + xsts.get("Token").getAsString() + "\"}", false)
        .get("access_token").getAsString();
    return new String[] {user.get("id").getAsString(), name, token};
  }

  private static com.google.gson.JsonObject post(String url, String body, boolean form) throws IOException {
    java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
    c.setRequestMethod("POST");
    c.setDoOutput(true);
    c.setConnectTimeout(20000);
    c.setReadTimeout(20000);
    c.setRequestProperty("Content-Type", form ? "application/x-www-form-urlencoded" : "application/json");
    c.setRequestProperty("Accept", "application/json");
    c.getOutputStream().write(body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    if (c.getResponseCode() / 100 != 2) throw new IOException("HTTP " + c.getResponseCode());
    try (java.io.InputStream in = c.getInputStream()) {
      return new com.google.gson.JsonParser().parse(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8))
          .getAsJsonObject();
    }
  }
}
