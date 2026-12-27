package lunarviewer;

import com.google.gson.JsonObject;
import java.lang.reflect.*;
import java.lang.reflect.Proxy;
import java.util.*;

/**
 * Cloaks on a player, Lunar's against the mod's: where the cloak draws (the matrix from the player model's space at its
 * draw) and, through {@link DiffGlState}, the GL state it draws in.
 *
 * <p>Cloth: Lunar's 1.8 cloth renderer as its layer calls it ({@code v.b.b.e.a}: the turn to the cape, its part's
 * postRender, the chestplate and crouch offsets, the strip in {@code lunar_cloth_cloak}), on a player and model bridge
 * answering the scenario; the cape part is the bake's own ModelPlayer cape, posed as vanilla's {@code ModelPlayer}
 * poses it (pivot Y 2 while sneaking). Its draw-or-not module check and the wearer's cloak lookup are the scenario's
 * ({@link DiffRedirect}). The mod: {@link ClothCape#draw}.
 */
final class DiffCloak {
  static final String CLOTH = "Cloak attachment: cloth cloak on a player (matrix at the strip's draw)";
  static final String STATIC = "Cloak attachment: static cloak on a player (Lunar's 1.8 LayerCape; matrix at the box's draw)";

  /** One wearer state for a cloak. */
  record Scenario(String name, boolean sneaking, boolean chestplate, float bodyYaw, double[] motion) {}

  static final List<Scenario> SCENARIOS = List.of(
      new Scenario("standing", false, false, 0, new double[] {0, 0, 0}),
      new Scenario("sneaking", true, false, 30, new double[] {0, 0, 0}),
      new Scenario("chestplate", false, true, -50, new double[] {.1, 0, .05}),
      new Scenario("chestplate, sneaking", true, true, 120, new double[] {-.05, .2, .1}),
      new Scenario("walking, turned", false, false, 200, new double[] {.2, 0, -.15}),
      new Scenario("falling", false, true, 75, new double[] {0, -.6, 0}));

  private final DiffLunar l;
  private final DiffRender r;
  private final Object renderer, cape, cloak, modelPlayer;
  private final Method outer;
  private final Class<?> player, entity, model;

  DiffCloak(DiffLunar l, DiffRender r) {
    this.l = l;
    this.r = r;
    Class<?> cloth = l.type("v.b.b.e");
    renderer = DiffLunar.allocate(cloth);
    player = l.type("com.moonsworth.lunar.c.f.h.g.c.g");
    entity = l.type("com.moonsworth.lunar.c.f.g.a");
    model = l.type("com.moonsworth.lunar.c.f.c.c");
    outer = DiffLunar.method(cloth, "a", l.type("com.moonsworth.lunar.c.f.h.n"), entity, model, float.class, float.class, float.class,
        float.class, float.class, float.class, float.class);
    // The bake's ModelPlayer, built as the game builds it; its cape is the part Lunar's renderer posts to.
    modelPlayer = DiffLunar.create(DiffLunar.constructor(l.type("net.minecraft.client.model.ModelPlayer"), float.class, boolean.class), 0F, false);
    cape = DiffLunar.get(modelPlayer, "bipedCape");
    // A cloak attachment holding a catalog entry of its own (only its entry's flags are read).
    Object entry = DiffLunar.allocate(l.type("v.b.a"));
    Object settings = DiffLunar.create(DiffLunar.constructor(l.type("v.b.d"), l.type("v.b.a"), l.type("com.google.gson.JsonObject")), entry,
        DiffLunar.call(DiffLunar.method(l.type("com.google.gson.JsonParser"), "parseString", String.class), null, "{}"));
    cloak = DiffLunar.allocate(l.type("e.e.a.c"));
    DiffLunar.set(cloak, "ajG", settings);
  }

  /** Lunar's player bridge for a cloak scenario, not emoting. */
  private Object player(Scenario s) {
    return player(s, null);
  }

  /** Lunar's player bridge for a cloak scenario; emoting when {@code emote} (Lunar's emote controller) is set. */
  private Object player(Scenario s, Object emote) {
    return player(s, emote, false, false);
  }

  private Object player(Scenario s, Object emote, boolean invisible, boolean spectator) {
    UUID id = new UUID(7, 7);
    double[] at = {10, 64, -3};
    return Proxy.newProxyInstance(l, new Class<?>[] {player, entity}, (proxy, m, a) -> switch (m.getName()) {
      case "bridge$isInvisible" -> invisible;
      case "bridge$isSpectator" -> spectator;
      case "bridge$isElytraFlying", "bridge$isInvisibleToPlayer" -> false;
      case "bridge$isEmoting" -> emote != null;
      case "bridge$getEmoteController" -> emote;
      case "bridge$isVisiblyCrouching", "bridge$isSneaking", "bridge$isCrouching" -> s.sneaking;
      case "bridge$getUniqueID" -> id;
      case "bridge$getPosX" -> at[0];
      case "bridge$getPosY" -> at[1];
      case "bridge$getPosZ" -> at[2];
      case "bridge$lastTickX" -> at[0] - s.motion[0];
      case "bridge$lastTickY" -> at[1] - s.motion[1];
      case "bridge$lastTickZ" -> at[2] - s.motion[2];
      case "bridge$getBodyRot" -> s.bodyYaw;
      case "bridge$getChestItem" -> s.chestplate ? Proxy.newProxyInstance(l, new Class<?>[] {m.getReturnType()}, (p, x, y) -> null) : null;
      case "hashCode" -> System.identityHashCode(proxy);
      case "equals" -> proxy == a[0];
      case "toString" -> "player(" + s.name + ")";
      default -> {
        if (m.isDefault()) yield InvocationHandler.invokeDefault(proxy, m, a);
        throw new IllegalStateException("player bridge method not scripted: " + m.getName());
      }
    });
  }

  private Object model() {
    return Proxy.newProxyInstance(l, new Class<?>[] {model}, (proxy, m, a) -> switch (m.getName()) {
      case "bridge$cloak" -> cape;
      case "hashCode" -> System.identityHashCode(proxy);
      case "equals" -> proxy == a[0];
      default -> {
        if (m.isDefault()) yield InvocationHandler.invokeDefault(proxy, m, a);
        throw new IllegalStateException("model bridge method not scripted: " + m.getName());
      }
    });
  }

  /** Lunar's cloth cloak drawn for {@code s} with its texture at {@code texture}. */
  void lunar(Scenario s, Object texture) {
    lunar(s, texture, null);
  }

  /** As {@link #lunar(Scenario, Object)}, emoting with Lunar's emote controller {@code emote} when set. */
  void lunar(Scenario s, Object texture, Object emote) {
    // Vanilla's ModelPlayer.setRotationAngles: the cape's pivot drops 2 pixels while sneaking.
    DiffLunar.set(cape, "rotationPointY", s.sneaking ? 2F : 0F);
    DiffHooks.cloak = cloak;
    DiffHooks.cloakTexture = texture;
    try {
      DiffLunar.call(outer, renderer, r.stack(), player(s, emote), model(), 0F, 0F, 1F, 0F, 0F, 0F, .0625F);
    } finally {
      DiffHooks.cloak = DiffHooks.cloakTexture = null;
    }
  }

  /** The mod's cloth cloak drawn for {@code s}, bound with {@code bind}. */
  static void mod(Scenario s, Runnable bind) {
    ClothCape.draw(bind, new ClothCape.Simulation(0), s.sneaking, s.chestplate);
  }

  /**
   * Mid-emote, Lunar's emote renderer draws the cloth cloak itself, from its body's frame
   * ({@code r.a.a.f.a.a.b.f.a(n, a, f, f)} calls the cloth renderer's {@code a} there; {@link DiffPlacement#frame}),
   * which hangs it off the emote's {@code low_body} bone ({@code v.b.b.e.a(m, g)}). The mod: {@link Placement#clothCloak}
   * for the emoting wearer, then {@link ClothCape#draw}.
   */
  void midEmote(DiffReport report, DiffPlacement placement) {
    int n = 0;
    Scenario standing = SCENARIOS.get(0);
    for (DiffPlacement.Scenario e : placement.emoting()) {
      GlRecorder.reset();
      lunar(standing, r.location("diff/cloak.png"), e.emote());
      double[] lunar = GlRecorder.draws.isEmpty() ? null : DiffPlacement.frame(e, GlRecorder.draws.get(0).modelview());
      GlRecorder.reset();
      Placement.clothCloak(DiffPlacement.wearer(e));
      mod(standing, () -> {});
      double[] mod = GlRecorder.draws.isEmpty() ? null : GlRecorder.draws.get(0).modelview();
      String d = lunar == null || mod == null ? "no draw" : DiffPlacement.differ(lunar, mod);
      if (d != null) report.differ(CLOTH, "matrix mid-emote", e.name(), 0, d);
      else n++;
    }
    report.covered(CLOTH, n);
  }

  /** A static cloak state: the cape trail behind the player, body yaw, walk distance and bob, sneaking. */
  record Static(String name, double[] trail, float yaw, float walk, float bob, boolean sneaking) {}

  static final List<Static> STATICS = List.of(
      new Static("standing", new double[] {0, 0, 0}, 0, 0, 0, false),
      new Static("walking forward", new double[] {.12, -.02, -.3}, 30, 3.7F, .08F, false),
      new Static("running, turned", new double[] {-.5, 0, .9}, 210, 11.2F, .1F, false),
      new Static("sideways", new double[] {.4, .1, .05}, -75, 1.3F, .05F, false),
      new Static("falling", new double[] {0, 1.4, 0}, 90, 0, 0, false),
      new Static("jumping (trail below)", new double[] {.05, -.9, .1}, 15, .5F, 0, false),
      new Static("sneaking", new double[] {0, 0, -.05}, 45, 2.1F, .02F, true),
      new Static("sneaking, leaning far", new double[] {1.9, .3, -2.4}, 160, 7, .1F, true));

  /**
   * The static cloak, Lunar's 1.8 LayerCape (the bake's {@code LayerCape.doRenderLayer} with Lunar's mixins: the lean
   * clamps, the sneak offset, the emote branch's {@code low_body} bone, then its cloak model, {@code e.h.j.a} with
   * {@code legacy.wrapper.util.h} at 0.0315) on a bake player ({@code EntityOtherPlayerMP} made without its constructor,
   * with its data watcher, player info, cape trail and Lunar's cosmetics holding the cloak); mid-emote from its emote
   * body's frame, as Lunar's emote renderer calls it. The mod: {@link CapeLayer#staticPlacement}, then its box at 0.063.
   */
  void staticCloak(DiffReport report, DiffPlacement placement) throws ReflectiveOperationException {
    Object cloakAttachment = placement.cloakAttachment()[0];
    net.minecraft.client.render.model.ModelPart box = CapeLayer.capeModel();
    int n = 0;
    List<Object[]> cases = new ArrayList<>();
    for (Static s : STATICS) cases.add(new Object[] {s, null});
    for (DiffPlacement.Scenario e : placement.emoting()) cases.add(new Object[] {STATICS.get(1), e});
    for (Object[] c : cases) {
      Static s = (Static) c[0];
      DiffPlacement.Scenario e = (DiffPlacement.Scenario) c[1];
      String what = s.name + (e == null ? "" : ", mid-emote " + e.name());
      double[] lunar = layerCape(bakePlayer(s, cloakAttachment, e == null ? null : e.emote()));
      if (lunar != null && e != null) lunar = DiffPlacement.frame(e, lunar);
      GlRecorder.reset();
      Placement.Wearer w = e == null ? Placement.Wearer.of(s.sneaking, false, false, new boolean[4], false, b -> null)
          : DiffPlacement.wearer(e);
      CapeLayer.staticPlacement(w, s.trail[0], s.trail[1], s.trail[2], s.yaw, s.walk, s.bob);
      CapeLayer.drawStatic(() -> {}, () -> box.render(.063F));
      double[] mod = GlRecorder.draws.isEmpty() ? null : GlRecorder.draws.get(0).modelview();
      GlRecorder.reset();
      String d = lunar == null || mod == null ? "draws: Lunar " + (lunar != null) + ", mod " + (mod != null) : DiffPlacement.differ(lunar, mod);
      if (d != null) report.differ(STATIC, e == null ? "matrix" : "matrix mid-emote", what, 0, d);
      else n++;
    }
    report.covered(STATIC, n);
  }

  @SuppressWarnings("unchecked")
  private Map<UUID, Object> emotes() {
    return (Map<UUID, Object>) DiffLunar.getStatic(l.type("r.a.a.b.a.a"), "eHe");
  }

  /** A bake player for a static cloak state, wearing {@code cloak} through Lunar's cosmetics holder; emoting with {@code emote}. */
  private Object bakePlayer(Static s, Object cloak, Object emote) throws ReflectiveOperationException {
    Object p = DiffLunar.allocate(l.type("net.minecraft.client.entity.EntityOtherPlayerMP"));
    UUID id = new UUID(9, 9);
    DiffLunar.set(p, "entityUniqueID", id);
    // Its data watcher (made without its constructor, which OptiFine's patch has reach the biome registry) holding
    // entry 0, the flags byte (sneaking is bit 1), and entry 10, the shown skin parts: none, so with no Lunar cloak
    // listed, vanilla's own cape (which the mod doesn't draw) stays off.
    Object watcher = DiffLunar.allocate(l.type("net.minecraft.entity.DataWatcher"));
    Class<?> entryType = l.type("net.minecraft.entity.DataWatcher$WatchableObject");
    Map<Integer, Object> entries = new HashMap<>();
    entries.put(0, DiffLunar.create(DiffLunar.constructor(entryType, int.class, int.class, Object.class), 0, 0, (byte) (s.sneaking ? 2 : 0)));
    entries.put(10, DiffLunar.create(DiffLunar.constructor(entryType, int.class, int.class, Object.class), 0, 10, (byte) 0));
    DiffLunar.set(watcher, "watchedObjects", entries);
    DiffLunar.set(watcher, "lock", new java.util.concurrent.locks.ReentrantReadWriteLock());
    DiffLunar.set(p, "dataWatcher", watcher);
    DiffLunar.set(p, "playerInfo", DiffLunar.allocate(l.type("net.minecraft.client.network.NetworkPlayerInfo")));
    Object holder = DiffLunar.allocate(l.type("e.f.b")), worn = DiffLunar.allocate(l.type("e.f.a"));
    DiffLunar.set(worn, "akf", cloak);
    DiffLunar.set(holder, "akW", worn);
    DiffLunar.set(p, "lunar$cosmetics", holder);
    // The trail (chasing position) relative to the position, at partial tick 1 (each field's previous value equal).
    String[] axes = {"X", "Y", "Z"};
    for (int i = 0; i < 3; i++) {
      DiffLunar.set(p, "pos" + axes[i], 0D);
      DiffLunar.set(p, "prevPos" + axes[i], 0D);
      DiffLunar.set(p, "chasingPos" + axes[i], s.trail[i]);
      DiffLunar.set(p, "prevChasingPos" + axes[i], s.trail[i]);
    }
    DiffLunar.set(p, "renderYawOffset", s.yaw);
    DiffLunar.set(p, "prevRenderYawOffset", s.yaw);
    DiffLunar.set(p, "distanceWalkedModified", s.walk);
    DiffLunar.set(p, "prevDistanceWalkedModified", s.walk);
    DiffLunar.set(p, "cameraYaw", s.bob);
    DiffLunar.set(p, "prevCameraYaw", s.bob);
    if (emote != null) emotes().put(id, emote);
    else emotes().remove(id);
    return p;
  }

  /**
   * Whether Lunar's cloth renderer draws for a wearer ({@code v.b.b.e.a}: invisible, spectating, its emote check, then the
   * wearer's cloak, {@code v.b.b.e.A}, with Lunar's own cloth test {@code e.e.a.c.Eb}); {@code cloak} null when Lunar
   * lists none.
   */
  boolean clothDraws(Object cloak, Object emote, boolean invisible, boolean spectator) {
    GlRecorder.reset();
    DiffHooks.cloak = cloak;
    DiffHooks.clothChecked = true;
    DiffHooks.cloakTexture = r.location("diff/cloak.png");
    try {
      DiffLunar.call(outer, renderer, r.stack(), player(SCENARIOS.get(0), emote, invisible, spectator), model(), 0F, 0F, 1F, 0F, 0F, 0F, .0625F);
    } finally {
      DiffHooks.cloak = DiffHooks.cloakTexture = null;
      DiffHooks.clothChecked = false;
    }
    boolean drew = !GlRecorder.draws.isEmpty();
    GlRecorder.reset();
    return drew;
  }

  private Object layer;
  private Method layerDraw;

  /** The bake's LayerCape on a RenderPlayer holding the bake's ModelPlayer, with the cloak texture registered. */
  private void layer() throws ReflectiveOperationException {
    if (layer != null) return;
    Class<?> layerType = l.type("net.minecraft.client.renderer.entity.layers.LayerCape");
    layer = DiffLunar.allocate(layerType);
    Object render = DiffLunar.allocate(l.type("net.minecraft.client.renderer.entity.RenderPlayer"));
    DiffLunar.set(render, "mainModel", modelPlayer);
    Object client = DiffLunar.getStatic(l.type("net.minecraft.client.Minecraft"), "theMinecraft");
    Object textures = DiffLunar.get(client, "renderEngine");
    Object manager = DiffLunar.allocate(l.type("net.minecraft.client.renderer.entity.RenderManager"));
    DiffLunar.set(manager, "renderEngine", textures);
    DiffLunar.set(render, "renderManager", manager);
    DiffLunar.set(layer, "playerRenderer", render);
    Object location = r.location("diff/cloak.png");
    Object texture = DiffLunar.create(DiffLunar.constructor(l.type("net.minecraft.client.renderer.texture.SimpleTexture"),
        l.type("net.minecraft.util.ResourceLocation")), location);
    DiffLunar.set(texture, "glTextureId", r.id(location));
    @SuppressWarnings("unchecked") Map<Object, Object> loaded = (Map<Object, Object>) DiffLunar.get(textures, "mapTextureObjects");
    loaded.put(location, texture);
    layerDraw = DiffLunar.method(layerType, "doRenderLayer", l.type("net.minecraft.client.entity.AbstractClientPlayer"),
        float.class, float.class, float.class, float.class, float.class, float.class, float.class);
  }

  /** Runs the bake's LayerCape for a bake player; the modelview of its first draw, or null when it draws nothing. */
  private double[] layerCape(Object player) throws ReflectiveOperationException {
    layer();
    GlRecorder.reset();
    DiffHooks.cloakTexture = r.location("diff/cloak.png");
    try {
      DiffLunar.call(layerDraw, layer, player, 0F, 0F, 1F, 0F, 0F, 0F, .0625F);
    } finally {
      DiffHooks.cloakTexture = null;
      emotes().remove(new UUID(9, 9));
    }
    double[] out = GlRecorder.draws.isEmpty() ? null : GlRecorder.draws.get(0).modelview();
    GlRecorder.reset();
    return out;
  }

  /**
   * Whether Lunar's LayerCape draws the static cloak for a wearer: invisible (the flags byte's bit 5), with or without a
   * Tab entry, emoting with {@code emote}, wearing {@code cloak} (null when Lunar lists none).
   */
  boolean staticDraws(Object cloak, Object emote, boolean invisible, boolean hasInfo) throws ReflectiveOperationException {
    Object p = bakePlayer(STATICS.get(0), cloak, emote);
    if (invisible) setFlags(p, (byte) 32);
    if (!hasInfo) {
      DiffLunar.set(p, "playerInfo", null);
      noTabList();
    }
    return layerCape(p) != null;
  }

  /** The bake client's net handler with an empty Tab list, through the local player as {@code getNetHandler} reads it. */
  private void noTabList() {
    Object client = DiffLunar.getStatic(l.type("net.minecraft.client.Minecraft"), "theMinecraft");
    if (DiffLunar.get(client, "thePlayer") != null) return;
    Object handler = DiffLunar.allocate(l.type("net.minecraft.client.network.NetHandlerPlayClient"));
    DiffLunar.set(handler, "playerInfoMap", new HashMap<>());
    Object local = DiffLunar.allocate(l.type("net.minecraft.client.entity.EntityPlayerSP"));
    DiffLunar.set(local, "sendQueue", handler);
    DiffLunar.set(client, "thePlayer", local);
  }

  private void setFlags(Object player, byte flags) {
    @SuppressWarnings("unchecked") Map<Integer, Object> entries = (Map<Integer, Object>) DiffLunar.get(DiffLunar.get(player, "dataWatcher"), "watchedObjects");
    entries.put(0, DiffLunar.create(DiffLunar.constructor(l.type("net.minecraft.entity.DataWatcher$WatchableObject"), int.class, int.class, Object.class), 0, 0, flags));
  }

  /** Compares where the strip draws for every scenario. */
  void attachment(DiffReport report) {
    int n = 0;
    for (Scenario s : SCENARIOS) {
      GlRecorder.reset();
      lunar(s, r.location("diff/cloak.png"));
      List<GlRecorder.Draw> lunar = new ArrayList<>(GlRecorder.draws);
      GlRecorder.reset();
      mod(s, () -> {});
      List<GlRecorder.Draw> mod = new ArrayList<>(GlRecorder.draws);
      if (lunar.isEmpty() || mod.isEmpty()) {
        report.differ(CLOTH, "draws", s.name, 0, "Lunar " + lunar.size() + " draws, mod " + mod.size());
        continue;
      }
      String d = DiffPlacement.differ(lunar.get(0).modelview(), mod.get(0).modelview());
      if (d != null) report.differ(CLOTH, "matrix", s.name, 0, d);
      else n++;
    }
    report.covered(CLOTH, n);
  }
}
