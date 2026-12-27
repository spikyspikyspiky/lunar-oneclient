package lunarviewer;

import java.lang.reflect.*;
import java.util.*;
import net.minecraft.client.render.platform.GLX;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.texture.DynamicTexture;
import org.lwjgl.opengl.GL11;

/**
 * The GL state each cosmetic draw happens in, Lunar's against the mod's. Both sides start from the state vanilla leaves
 * for the pass the draw belongs to (set through each side's own GlStateManager), then run their own draw code on the
 * fake GL ({@link GlRecorder}): Lunar's 1.8 draw functions with its render types built by its render system
 * ({@link DiffRender}), the mod's draw functions as the game calls them. Each draw's state is compared (what is enabled,
 * cull face and winding, blend functions, alpha function and reference, depth function and writes, lighting, the
 * lightmap and its coordinates, colour, normal scaling, shade model, which texture is bound and its filters), in order,
 * and so is the state left afterwards.
 */
final class DiffGlState {
  static final String NAME = "GL state per draw (cosmetic paths; Lunar's 1.8 draw code and render types)";

  private final DiffLunar l;
  private final DiffRender r;
  /** Texture names by role ("texture", "glow", ...), per side; draws compare roles, not names. */
  private final Map<Integer, String> roles = new HashMap<>();

  DiffGlState(DiffLunar l, DiffRender r) {
    this.l = l;
    this.r = r;
    DiffRender.glContext(GLX.class, "GL_TEXTURE0", "GL_TEXTURE1", "separateBlend");
    client();
  }

  /**
   * The mod's side of {@link DiffRender}'s blank client: vanilla texture uploads read the anaglyph option, so
   * {@code Minecraft.getInstance()} is an unconstructed client holding unconstructed options.
   */
  private void client() {
    try {
      Class<?> mc = net.minecraft.client.Minecraft.class;
      Object client = DiffLunar.allocate(mc);
      for (Field f : mc.getDeclaredFields()) {
        f.setAccessible(true);
        if (Modifier.isStatic(f.getModifiers()) && f.getType() == mc && f.get(null) == null) setStatic(f, client);
        else if (!Modifier.isStatic(f.getModifiers()) && f.getType().getSimpleName().equals("GameOptions")) f.set(client, DiffLunar.allocate(f.getType()));
      }
      // The lightmap, for draws that turn it on (vanilla's GameRenderer.enableLightMap, as the mod calls it).
      net.minecraft.client.render.texture.TextureManager textures = new DeferringTextures();
      DiffLunar.set(client, "textureManager", textures);
      net.minecraft.client.render.GameRenderer renderer = (net.minecraft.client.render.GameRenderer) DiffLunar.allocate(net.minecraft.client.render.GameRenderer.class);
      DiffLunar.set(renderer, "minecraft", client);
      DynamicTexture lightmap = new DynamicTexture(16, 16);
      DiffLunar.set(renderer, "lightmapTexture", lightmap);
      DiffLunar.set(renderer, "lightMapTextureLocation", textures.register("lightMap", lightmap));
      DiffLunar.set(client, "gameRenderer", renderer);
      modLightmap = lightmap.getGlId();
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  private int modLightmap;

  /**
   * Vanilla's TextureManager, except that while {@link #defer} is set its {@code bind} binds nothing, as OneClient's
   * Argentum (1.1.1 and later) does while it captures an entity for instancing: it records the texture and binds it at
   * the next display list call, which the mod's buffer and immediate draws never make.
   */
  static final class DeferringTextures extends net.minecraft.client.render.texture.TextureManager {
    static boolean defer;
    /** What GL has bound when a captured entity's layer binds its texture: the entity's skin, bound by the capture. */
    static final int SKIN = 9013;

    DeferringTextures() {
      super(null);
    }

    @Override
    public void bind(net.minecraft.resource.Identifier id) {
      if (!defer || get(id) == null) super.bind(id);
    }
  }

  private static void setStatic(Field f, Object value) throws ReflectiveOperationException {
    if (!Modifier.isFinal(f.getModifiers())) {
      f.set(null, value);
      return;
    }
    Field u = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
    u.setAccessible(true);
    sun.misc.Unsafe unsafe = (sun.misc.Unsafe) u.get(null);
    unsafe.putObject(unsafe.staticFieldBase(f), unsafe.staticFieldOffset(f), value);
  }

  /** A state with every unit's texture given by role. */
  private record Seen(int mode, GlRecorder.State state, Map<Integer, String> textures, int[] filter, float[] color, float[] light) {}

  /** Each side's lightmap texture is "lightmap". */
  private void lightmapRoles() {
    roles.put(modLightmap, "lightmap");
    roles.put(r.lightmap, "lightmap");
  }

  private List<Seen> seen() {
    List<Seen> out = new ArrayList<>();
    for (GlRecorder.Draw d : GlRecorder.draws) out.add(new Seen(d.mode(), d.state(), named(d.state()), d.filter(), d.color(), d.light()));
    return out;
  }

  private Map<Integer, String> named(GlRecorder.State s) {
    Map<Integer, String> m = new TreeMap<>();
    s.textures.forEach((unit, id) -> m.put(unit, id == 0 ? "none" : roles.getOrDefault(id, "texture " + id)));
    return m;
  }

  /**
   * The GL state a draw starts from: capabilities, alpha function, cull face and winding, depth function and writes,
   * blend functions, shade model, colour, the lightmap and its coordinates.
   */
  record Ambient(String name, Set<Integer> enabled, int alphaFunc, float alphaRef, int cullFace, int frontFace, int depthFunc,
      boolean depthMask, int[] blend, int shadeModel, float[] color, boolean lightmap, float[] light) {
    boolean on(int cap) {
      return enabled.contains(cap);
    }
  }

  /**
   * Vanilla 1.8.9's entity layer pass (RenderGlobal.renderEntities, RendererLivingEntity.doRender): item lighting
   * (lights 0 and 1, colour material, flat shading), the lightmap on, fog, rescaled normals, no culling, alpha test
   * GREATER 0.1, depth test LEQUAL with writes, no blending, white.
   */
  static final Ambient ENTITY = new Ambient("entity layer pass", Set.of(0x803A, 0x0BC0, 0x0B50, 0x4000, 0x4001, 0x0B57, 0x0B60, 0x0B71, 0x0DE1),
      516, .1F, 1029, 2305, 515, true, new int[] {770, 771, 1, 0}, 7424, new float[] {1, 1, 1, 1}, true, new float[] {176, 240});

  /**
   * A screen (GuiInventory.drawEntityOnScreen, the Locker): GUI item lighting, no lightmap, no fog, blending on,
   * depth test LEQUAL, culling off.
   */
  static final Ambient SCREEN = new Ambient("screen", Set.of(0x803A, 0x0BC0, 0x0B50, 0x4000, 0x4001, 0x0B57, 0x0B71, 0x0DE1, 0x0BE2),
      516, .1F, 1029, 2305, 515, true, new int[] {770, 771, 1, 0}, 7424, new float[] {1, 1, 1, 1}, false, new float[] {240, 240});

  /**
   * Vanilla 1.8.9 just before the hand (EntityRenderer.renderWorldPass after the clouds; Forge's RenderWorldLastEvent,
   * where Lunar's emote particles and sprays draw): no lighting, lightmap or fog, culling, no blending, alpha test
   * GREATER 0.1, depth test LEQUAL with writes, flat shading, white.
   */
  static final Ambient WORLD_LAST = new Ambient("world-last pass", Set.of(0x0B44, 0x0BC0, 0x0B71, 0x0DE1),
      516, .1F, 1029, 2305, 515, true, new int[] {770, 771, 1, 0}, 7424, new float[] {1, 1, 1, 1}, false, new float[] {240, 240});

  /**
   * {@code count} states drawn at random (seeded), every capability and setting free but the front face, which vanilla
   * 1.8.9 never changes from CCW.
   */
  static List<Ambient> random(int count) {
    Random random = new Random(36);
    int[] caps = {0x0B44, 0x0BE2, 0x0BC0, 0x0B50, 0x4000, 0x4001, 0x0B57, 0x0BA1, 0x803A, 0x0DE1, 0x0B71, 0x0B60};
    int[][] blends = {{770, 771, 1, 0}, {770, 771, 1, 771}, {1, 1, 1, 1}, {774, 768, 1, 0}, {770, 1, 1, 0}};
    int[] funcs = {512, 513, 514, 515, 516, 517, 518, 519};
    List<Ambient> out = new ArrayList<>();
    for (int n = 0; n < count; n++) {
      Set<Integer> on = new TreeSet<>();
      for (int c : caps) if (random.nextBoolean()) on.add(c);
      out.add(new Ambient("random state " + n, on, funcs[random.nextInt(8)], random.nextInt(5) / 4F, random.nextBoolean() ? 1029 : 1028,
          2305, funcs[random.nextInt(8)], random.nextBoolean(), blends[random.nextInt(blends.length)],
          random.nextBoolean() ? 7424 : 7425, new float[] {random.nextInt(5) / 4F, random.nextInt(5) / 4F, random.nextInt(5) / 4F, random.nextInt(5) / 4F},
          random.nextBoolean(), new float[] {random.nextInt(16) * 16, random.nextInt(16) * 16}));
    }
    return out;
  }

  /** The mod's side of {@link DiffRender#apply}, through its own GlStateManager. */
  static void apply(Ambient a) {
    toggle(a.on(0x0B44), GlStateManager::enableCull, GlStateManager::disableCull);
    toggle(a.on(0x803A), GlStateManager::enableRescaleNormal, GlStateManager::disableRescaleNormal);
    toggle(a.on(0x0BA1), GlStateManager::enableNormalize, GlStateManager::disableNormalize);
    toggle(a.on(0x0BC0), GlStateManager::enableAlphaTest, GlStateManager::disableAlphaTest);
    toggle(a.on(0x0B50), GlStateManager::enableLighting, GlStateManager::disableLighting);
    for (int i = 0; i < 2; i++) {
      int light = i;
      toggle(a.on(0x4000 + i), () -> GlStateManager.enableLight(light), () -> GlStateManager.disableLight(light));
    }
    toggle(a.on(0x0B57), GlStateManager::enableColorMaterial, GlStateManager::disableColorMaterial);
    toggle(a.on(0x0B60), GlStateManager::enableFog, GlStateManager::disableFog);
    toggle(a.on(0x0B71), GlStateManager::enableDepthTest, GlStateManager::disableDepthTest);
    toggle(a.on(0x0BE2), GlStateManager::enableBlend, GlStateManager::disableBlend);
    GlStateManager.alphaFunc(a.alphaFunc() == 519 ? 516 : 519, .5F); GlStateManager.alphaFunc(a.alphaFunc(), a.alphaRef());
    GlStateManager.cullFace(a.cullFace() == 1029 ? 1028 : 1029); GlStateManager.cullFace(a.cullFace());
    GlStateManager.depthFunc(a.depthFunc() == 519 ? 515 : 519); GlStateManager.depthFunc(a.depthFunc());
    GlStateManager.depthMask(!a.depthMask()); GlStateManager.depthMask(a.depthMask());
    int[] b = a.blend();
    GlStateManager.blendFuncSeparate(b[0] == 1 ? 0 : 1, 0, 1, 0); GlStateManager.blendFuncSeparate(b[0], b[1], b[2], b[3]);
    GlStateManager.shadeModel(a.shadeModel() == 7425 ? 7424 : 7425); GlStateManager.shadeModel(a.shadeModel());
    float[] c = a.color();
    GlStateManager.color4f(c[0] == 0 ? 1 : 0, 0, 0, 0); GlStateManager.color4f(c[0], c[1], c[2], c[3]);
    org.lwjgl.opengl.GL11.glFrontFace(a.frontFace());
    for (int unit : new int[] {GLX.GL_TEXTURE1, GLX.GL_TEXTURE0}) {
      GlStateManager.activeTexture(unit == GLX.GL_TEXTURE1 ? GLX.GL_TEXTURE0 : GLX.GL_TEXTURE1);
      GlStateManager.activeTexture(unit);
      toggle(unit == GLX.GL_TEXTURE0 ? a.on(0x0DE1) : a.lightmap(), GlStateManager::enableTexture, GlStateManager::disableTexture);
      GlStateManager.bindTexture(Integer.MAX_VALUE); GlStateManager.bindTexture(0);
    }
    GLX.multiTexCoord2f(GLX.GL_TEXTURE1, a.light()[0], a.light()[1]);
  }

  private static void toggle(boolean on, Runnable enable, Runnable disable) {
    (on ? disable : enable).run();
    (on ? enable : disable).run();
  }

  /** The starting states every path is compared from. */
  private static final List<Ambient> AMBIENTS = new ArrayList<>(List.of(ENTITY, SCREEN));
  static { AMBIENTS.addAll(random(48)); }

  /** A mod-side texture, uploaded by vanilla's DynamicTexture and registered as the mod's Assets does, with its role. */
  private int modTexture(String role) {
    DynamicTexture t = new DynamicTexture(new java.awt.image.BufferedImage(4, 4, java.awt.image.BufferedImage.TYPE_INT_ARGB));
    roles.put(t.getGlId(), role);
    locations.put(t.getGlId(), net.minecraft.client.Minecraft.getInstance().getTextureManager().register("diff_" + role, t));
    return t.getGlId();
  }

  private final Map<Integer, net.minecraft.resource.Identifier> locations = new HashMap<>();

  /**
   * Binds mod texture {@code id} as every cosmetic path does: by its location, through {@link Assets#bind}. Under a
   * deferring capture the skin is bound first (uploading the test's texture bound it, which would hide a lost bind).
   */
  private Runnable bind(int id) {
    net.minecraft.resource.Identifier location = locations.get(id);
    return () -> {
      if (DeferringTextures.defer) GlStateManager.bindTexture(DeferringTextures.SKIN);
      Assets.bind(location);
    };
  }

  private Object lunarTexture(String role) {
    Object location = r.location("diff/" + role + ".png");
    roles.put(r.id(location), role);
    return location;
  }

  /**
   * GEK cosmetics on 1.8 ({@code e.h.f.a} → {@code v.b.c.d.a}): the glow texture, when there is one, then the base,
   * each in {@code lunar_entity_translucent_cull} ({@code c.f.h.a.b.f.vw}, white). The mod: {@link Placement#gekDraw}
   * for the glow, then the base ({@code AnimatedLayer.glow}, {@code draw}).
   */
  void gek(DiffReport report) {
    Method draw = DiffLunar.method(l.type("v.b.c.d"), "a", float[].class, l.type("com.moonsworth.lunar.c.f.h.s"), int.class, boolean.class, boolean.class);
    for (boolean glow : new boolean[] {false, true}) {
      List<String> passes = glow ? List.of("glow", "texture") : List.of("texture");
      paths(report, "GEK" + (glow ? ", glow texture then base" : ""), () -> {
        for (String pass : passes) {
          // One quad: x y z u v, then the packed normal (Lunar's 24-byte vertex).
          DiffLunar.call(draw, null, new float[24], r.type("vw", lunarTexture(pass)), -1, false, false);
        }
      }, () -> {
        for (String pass : passes) {
          int id = modTexture(pass);
          Placement.gekDraw(bind(id), () -> {}, () -> GlStateManager.scalef(1F / 16, 1F / 16, 1F / 16), new float[24], 24);
        }
      });
    }
  }

  /** A one-triangle OBJ. */
  private static final String OBJ = "o diff\nv 0 0 0\nv 1 0 0\nv 0 1 0\nvt 0 0\nvt 1 0\nvt 0 1\nvn 0 0 1\nf 1/1/1 2/2/1 3/3/1\n";

  /**
   * Legacy (OBJ) cosmetics on 1.8 ({@code e.h.h.a} → {@code util.j.a.a(m, s, int)} → {@code util.j.d}): Lunar's OBJ
   * model, loaded by its OBJ reader, drawn from its vertex buffers in {@code lunar_cosmetic} ({@code c.f.h.a.b.f.vu})
   * with the item's colour (white) on Lunar's 1.8 matrix stack ({@code c.f.h.n}). The mod: {@link LegacyLayer#drawOnBody}.
   */
  void legacy(DiffReport report) throws java.io.IOException {
    Class<?> reader = l.type("r.a.a.f.a.b.h");
    Object data = DiffLunar.call(DiffLunar.method(reader, "g", java.io.InputStream.class), null,
        new java.io.ByteArrayInputStream(OBJ.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    Object model = DiffLunar.create(DiffLunar.constructor(l.type("util.j.a"), l.type("r.a.a.f.a.b.h$a")), data);
    Method draw = DiffLunar.method(model.getClass(), "a", l.type("com.moonsworth.lunar.c.f.h.m"), l.type("com.moonsworth.lunar.c.f.h.s"), int.class);
    ObjMesh mesh = ObjMesh.read(new java.io.StringReader(OBJ));
    paths(report, "legacy OBJ", () -> DiffLunar.call(draw, model, r.stack(), r.type("vu", lunarTexture("texture")), -1), () -> {
      int id = modTexture("texture");
      LegacyLayer.drawOnBody(bind(id), () -> {}, mesh::render);
    });
  }

  /**
   * The static cloak on 1.8 (Lunar's LayerCape: its white, then {@code e.h.j.a} → {@code legacy.wrapper.util.h.a}): culling on through its matrix
   * stack, then its box from a display list in {@code lunar_cloak} ({@code c.f.h.a.b.f.vE}). The mod:
   * {@link CapeLayer#drawStatic} with its cape box.
   */
  void staticCloak(DiffReport report) {
    Object model = DiffLunar.call(DiffLunar.method(l.type("com.moonsworth.lunar.legacy.wrapper.util.h"), "cr", int.class, int.class), null, 64, 32);
    Method draw = DiffLunar.method(model.getClass(), "a", l.type("com.moonsworth.lunar.c.f.h.m"), float.class, l.type("com.moonsworth.lunar.c.C.B"), UUID.class);
    net.minecraft.client.render.model.ModelPart cape = CapeLayer.capeModel();
    Method white = DiffLunar.method(l.type("net.minecraft.client.renderer.GlStateManager"), "color", float.class, float.class, float.class, float.class);
    paths(report, "static cloak", () -> {
      // LayerCape's own white, then Lunar's cloak (e.h.j.a: the cloak model at 0.0315).
      DiffLunar.call(white, null, 1F, 1F, 1F, 1F);
      DiffLunar.call(draw, model, r.stack(), .0315F, lunarTexture("texture"), new UUID(1, 2));
    }, () -> {
      int id = modTexture("texture");
      CapeLayer.drawStatic(bind(id), () -> cape.render(.063F));
    });
  }

  /** The cloth cloak ({@link DiffCloak}): Lunar's {@code v.b.b.e.a} against {@link ClothCape#draw}, standing. */
  void cloth(DiffReport report, DiffCloak cloak) {
    DiffCloak.Scenario standing = DiffCloak.SCENARIOS.get(0);
    paths(report, "cloth cloak", () -> cloak.lunar(standing, lunarTexture("texture")), () -> {
      int id = modTexture("texture");
      DiffCloak.mod(standing, bind(id));
    });
  }

  /**
   * Emote particles: Lunar's particle pass ({@code y.d.b.a(m, camera, emitters)}, each emitter's {@code y.d.b.a.a}: its
   * particles into a buffer in {@code lunar_particle}, {@code c.f.h.a.b.f.vm}, with each vertex's colour and packed
   * light) for a scheme after a few ticks, from the world-last state. The mod: {@code EmoteEffects.renderParticles} on
   * its emitter after the same ticks.
   */
  void particles(DiffReport report, DiffParticles particles, String asset, String json) throws ReflectiveOperationException {
    Object[] emitters = particles.emitters(json, 12);
    if (emitters == null) return;
    Object lunar = emitters[0];
    EmoteParticles.Emitter mod = (EmoteParticles.Emitter) emitters[1];
    if (mod.particles.isEmpty()) return;
    Class<?> camera = l.type("com.moonsworth.lunar.c.f.a");
    Object entity = Proxy.newProxyInstance(l, new Class<?>[] {camera}, (p, m, a) -> switch (m.getName()) {
      case "bridge$getPosX" -> DiffParticles.CX;
      case "bridge$getPosY" -> DiffParticles.CY;
      case "bridge$getPosZ" -> DiffParticles.CZ;
      case "hashCode" -> 0;
      default -> throw new IllegalStateException("camera method not scripted: " + m.getName());
    });
    // Lunar reads 180 - the dispatcher's view angles; the mod's view takes them already turned.
    r.viewYaw = 180 - DiffParticles.VIEW_YAW;
    r.viewPitch = 180 - DiffParticles.VIEW_PITCH;
    Method draw = DiffLunar.method(lunar.getClass(), "a", l.type("com.moonsworth.lunar.c.f.h.m"), camera);
    Object location = DiffLunar.get(DiffLunar.get(lunar, "fvL"), "wP");
    Method pass = DiffLunar.method(l.type("y.d.b"), "a", l.type("com.moonsworth.lunar.c.f.h.m"), camera, List.class);
    net.minecraft.client.render.texture.TextureManager manager = net.minecraft.client.Minecraft.getInstance().getTextureManager();
    paths(report, "emote particles (" + asset + ")", List.of(WORLD_LAST), () -> {
      roles.put(r.id(location), "texture");
      DiffLunar.call(pass, null, r.stack(DiffParticles.PARTIALS[0]), entity, new ArrayList<>(List.of(lunar)));
    }, () -> {
      DynamicTexture t = new DynamicTexture(new java.awt.image.BufferedImage(4, 4, java.awt.image.BufferedImage.TYPE_INT_ARGB));
      roles.put(t.getGlId(), "texture");
      net.minecraft.resource.Identifier id = manager.register("diff_particle", t);
      EmoteEffects.renderParticles(List.of(mod), new EmoteParticles.View(DiffParticles.CX, DiffParticles.CY, DiffParticles.CZ,
          DiffParticles.VIEW_YAW, DiffParticles.VIEW_PITCH, false, DiffParticles.PARTIALS[0]), name -> id, null);
    });
  }

  /**
   * Sprays ({@code u.h.J}'s quad draw: a buffer in {@code lunar_sprays}, {@code c.f.h.a.b.f.vI}, with the spray's tint
   * and packed light on each vertex), white and the ghost's translucent red, from the world-last state. The mod:
   * {@link LunarSprays#state} around {@link LunarSprays#quad}.
   */
  void sprays(DiffReport report) {
    Class<?> sprays = l.type("u.h.J"), spray = l.type("u.h.m.c");
    Object renderer = DiffLunar.allocate(sprays);
    Object definition = DiffLunar.create(DiffLunar.constructor(spray, int.class, String.class, l.type("com.moonsworth.lunar.c.C.B"), int.class,
        float.class, float.class, float.class, float.class, boolean.class, boolean.class, boolean.class, int.class),
        7, "diff", r.location("diff/spray.png"), 0xffffff, 1F, 1F, 0F, 0F, false, false, false, -1);
    Object location = DiffLunar.call(DiffLunar.method(spray, "bYa"), definition);
    Method draw = DiffLunar.method(sprays, "a", l.type("com.moonsworth.lunar.c.f.h.m"), spray, int.class, int.class);
    int light = 0x00A000B0;
    for (int tint : new int[] {-1, 0x88ff8888})
      paths(report, "spray" + (tint == -1 ? "" : ", ghost tint"), List.of(WORLD_LAST), () -> {
        roles.put(r.id(location), "texture");
        DiffLunar.call(draw, renderer, r.stack(), definition, light, tint);
      }, () -> {
        int id = modTexture("texture");
        LunarSprays.state(() -> LunarSprays.quad(id, light, tint, new double[][] {{0, 1, 0}, {1, 1, 0}, {1, 0, 0}, {0, 0, 0}}));
      });
  }

  /**
   * The emote body and its props ({@code r.a.a.f.a.a.c.a}, each mesh drawn with its material as Lunar's deserializer
   * {@code r.a.a.f.a.a.a.b} reads it from the body configs and emotes.json, made visible) inside the state calls Lunar's
   * emote renderer makes around it on 1.8 ({@code r.a.a.f.a.a.b.f.a(n, a, d, d, d, f)}: {@code gp gk gq}, then
   * {@code a(n, a, f, f)}'s {@code gq}, the body, {@code gr}, and {@code go gr} at the end), from the entity pass. Left
   * out: its hurt and fire overlay ({@code b.ds().a}, nothing for a player that isn't hurt or burning) and the mesh's
   * buffers (the draw's state is what's compared). The mod: {@link Hooks#emoteState}, {@link LunarEmotes#meshState} in
   * its attribute push, the draw, {@link Hooks#emoteStateEnd}.
   */
  void emoteMeshes(DiffReport report, List<String> materials) {
    Class<?> deserializer = l.type("r.a.a.f.a.a.a.b"), json = l.type("com.google.gson.JsonElement");
    Method parse = DiffLunar.method(l.type("com.google.gson.JsonParser"), "parseString", String.class);
    Method read = DiffLunar.method(deserializer, "deserialize", json, java.lang.reflect.Type.class, l.type("com.google.gson.JsonDeserializationContext"));
    Object reader = DiffLunar.allocate(deserializer);
    Class<?> meshType = l.type("r.a.a.f.a.a.c"), stackType = l.type("com.moonsworth.lunar.c.f.h.m");
    Object minecraft = DiffLunar.call(DiffLunar.method(l.type("com.moonsworth.lunar.c.b"), "cX"), null);
    r.bridge.put("bridge$getGameSettings.bridge$showDebugInfo", false);
    r.bridge.put("bridge$getGameSettings.bridge$isHideGui", false);
    Method draw = DiffLunar.method(meshType, "a", stackType, l.type("com.moonsworth.lunar.c.f.e"), l.type("r.a.a.f.a.a.d"));
    int n = 0;
    Set<String> seen = new TreeSet<>();
    for (String m : materials) {
      com.google.gson.JsonObject j = com.google.gson.JsonParser.parseString(m).getAsJsonObject();
      j.addProperty("visible", true);
      j.addProperty("texture", "lunar:diff/emote.png");
      j.remove("modern_texture");
      if (!seen.add(j.toString())) continue;
      Object material = DiffLunar.call(read, reader, DiffLunar.call(parse, null, j.toString()), null, null);
      Object mesh = DiffLunar.allocate(meshType);
      for (String b : new String[] {"eHO", "eHP", "eHQ", "eHR"}) DiffLunar.set(mesh, b, 1);
      Object data = DiffLunar.allocate(fieldType(meshType, "eHI"));
      DiffLunar.set(data, "eKw", new int[3]);
      DiffLunar.set(mesh, "eHI", data);
      Object texture = DiffLunar.get(material, "wP");
      paths(report, "emote mesh " + j, List.of(ENTITY, SCREEN), false, () -> {
        roles.put(r.id(texture), "texture");
        Object stack = r.stack();
        for (String c : new String[] {"gp", "gk", "gq", "gq"}) DiffLunar.call(DiffLunar.method(stack.getClass(), c), stack);
        DiffLunar.call(draw, mesh, stack, minecraft, material);
        for (String c : new String[] {"gr", "go", "gr"}) DiffLunar.call(DiffLunar.method(stack.getClass(), c), stack);
      }, () -> {
        int id = modTexture("texture");
        Hooks.emoteState();
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT | GL11.GL_LIGHTING_BIT);
        try {
          LunarEmotes.meshState();
          bind(id).run();
          GL11.glBegin(GL11.GL_TRIANGLES);
          for (int v = 0; v < 3; v++) {
            GL11.glTexCoord2f(0, 0);
            GL11.glNormal3f(0, 1, 0);
            GL11.glVertex3f(v, 0, 0);
          }
          GL11.glEnd();
        } finally {
          GL11.glPopAttrib();
          LunarEmotes.meshStateEnd();
          Hooks.emoteStateEnd();
        }
      });
      n++;
    }
    report.note(NAME, n + " distinct emote mesh materials (of " + materials.size() + " in the body configs and emotes.json)");
  }

  private static Class<?> fieldType(Class<?> c, String name) {
    try {
      return c.getDeclaredField(name).getType();
    } catch (NoSuchFieldException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Runs one path on both sides from every starting state and compares. */
  private void paths(DiffReport report, String what, Runnable lunarSide, Runnable modSide) {
    paths(report, what, List.of(), lunarSide, modSide);
  }

  /** As {@link #paths(DiffReport, String, Runnable, Runnable)}, from {@code first} too (the path's own pass). */
  private void paths(DiffReport report, String what, List<Ambient> first, Runnable lunarSide, Runnable modSide) {
    paths(report, what, first, true, lunarSide, modSide);
  }

  /** As above; with {@code random} false, only from {@code first} (a path that only ever runs in those passes). */
  private void paths(DiffReport report, String what, List<Ambient> first, boolean random, Runnable lunarSide, Runnable modSide) {
    int matched = 0;
    List<Ambient> starts = new ArrayList<>(first);
    if (random) starts.addAll(AMBIENTS);
    for (Ambient a : starts) {
      roles.clear();
      lightmapRoles();
      GlRecorder.reset();
      r.apply(a);
      lunarSide.run();
      List<Seen> lunar = seen();
      GlRecorder.State lunarAfter = GlRecorder.state.clone();
      GlRecorder.reset();
      apply(a);
      modSide.run();
      if (!compare(report, what + ", from the " + a.name(), lunar, GlRecorder.state.clone(), lunarAfter, seen())) return;
      matched += runs(lunar).size();
    }
    report.covered(NAME, matched);
    report.note(NAME, what + ": " + matched + " draw states match from " + starts.size() + " starting states");
    dirty(report, what, starts.get(0), modSide);
  }

  /**
   * The mod's buffer-backed draws, which no Lunar path matches one for one, from the dirty states only: the worn static
   * cloak's box from its vertex buffer ({@link ModelBuffer}, as {@code CapeLayer} draws it) and a GEK mesh drawn
   * unchanged on a later frame, from its cached buffer ({@link GlMesh.Cache}).
   */
  void buffers(DiffReport report) {
    ModelBuffer box;
    try {
      // The box's six faces (the harness has no mixins for ModelBuffer.of's face accessor; the bytes don't matter here).
      Constructor<ModelBuffer> make = ModelBuffer.class.getDeclaredConstructor(int.class, int.class);
      make.setAccessible(true);
      box = make.newInstance(org.lwjgl.opengl.GL15.glGenBuffers(), 24);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
    dirty(report, "static cloak from its vertex buffer", ENTITY, () -> {
      int id = modTexture("texture");
      // Placed through GlStateManager as the cape layer places it (staticPlacement's first steps), so the draw's matrix counts.
      GlStateManager.translatef(0, 0, .125F);
      GlStateManager.rotatef(6, 1, 0, 0);
      CapeLayer.drawStatic(bind(id), box::draw);
    });
    float[] mesh = new float[24];
    for (int i = 0; i < 24; i += 8) { mesh[i] = i; mesh[i + 4] = 1; mesh[i + 7] = 1; }
    dirty(report, "GEK mesh from its cached buffer", ENTITY, () -> {
      int id = modTexture("texture");
      GlMesh.Cache cache = new GlMesh.Cache();
      try {
        Method draw = Placement.class.getDeclaredMethod("gekDraw", Runnable.class, Runnable.class, Runnable.class, Runnable.class);
        draw.setAccessible(true);
        for (int frame = 1; frame <= 2; frame++) {
          DiffLunar.setStatic(Viewer.class, "frames", frame);
          draw.invoke(null, bind(id), (Runnable) () -> {},
              (Runnable) () -> GlStateManager.scalef(1F / 16, 1F / 16, 1F / 16), (Runnable) () -> GlMesh.draw(cache, 1, mesh, 24, true));
        }
      } catch (ReflectiveOperationException e) {
        throw new IllegalStateException(e);
      }
    });
  }

  static final String READS = "GL reads per frame (glGet, glIsEnabled; each stalls NVIDIA's threaded driver), wearers in the entity pass";

  /**
   * The GL queries in one frame of {@code wearers} players, each wearing a GEK cosmetic with a glow texture, a static
   * cloak and a legacy model under a nametag logo, drawn as the layers draw them (each entry point inside its
   * {@link GlGuard}), then the world-last entry points. The count must not grow with the number of wearers. Not
   * covered: GPU skinning ({@link GekSkin}, which needs a shader compiler), whose reads come from GlStateManager's
   * cache and the guard instead.
   */
  void crowdReads(DiffReport report) throws java.io.IOException {
    int texture = modTexture("texture"), glow = modTexture("glow");
    ObjMesh obj = ObjMesh.read(new java.io.StringReader(OBJ));
    net.minecraft.client.render.model.ModelPart cape = CapeLayer.capeModel();
    float[] quad = new float[24];
    Runnable wearer = () -> {
      GlGuard.run("gek layer", () -> {
        Placement.beginGroup();
        try {
          for (int id : new int[] {glow, texture})
            Placement.gekDraw(() -> GlStateManager.bindTexture(id), () -> {}, CROWD_MODEL, quad, 24);
        } finally {
          Placement.endGroup();
        }
      });
      GlGuard.run("cape layer", () -> CapeLayer.drawStatic(() -> GlStateManager.bindTexture(texture), () -> cape.render(.063F)));
      GlGuard.run("legacy layer", () -> LegacyLayer.drawOnBody(() -> GlStateManager.bindTexture(texture), () -> {}, obj::render));
      GlGuard.run("nametag logo", () -> {});
    };
    long[] reads = new long[2];
    int[] counts = {1, 20};
    for (int c = 0; c < 2; c++) {
      // The last of three frames: first-use queries (the context's version, a skin's hat pixels) are behind it.
      for (int frame = 0; frame < 3; frame++) {
        GlRecorder.reset();
        apply(ENTITY);
        DiffLunar.setStatic(Viewer.class, "frames", 1000 * (c + 1) + frame);
        GlRecorder.reads = 0;
        GlGuard.run("companions", () -> {});
        for (int w = 0; w < counts[c]; w++) wearer.run();
        GlGuard.run("sprays", () -> {});
        GlGuard.run("emote effects", () -> {});
        reads[c] = GlRecorder.reads;
      }
    }
    report.note(READS, reads[0] + " per frame with 1 wearer, " + reads[1] + " with 20");
    if (reads[1] != reads[0]) report.differ(READS, "reads grow with wearers", "crowd", 0, "1 wearer " + reads[0] + ", 20 wearers " + reads[1]);
    report.covered(READS, 1);
  }

  /** A GEK model's last step as {@link Placement#gekModel} takes it: to the mesh's pixels, then its front face. */
  private static final Runnable CROWD_MODEL = () -> {
    GlStateManager.scalef(1F / 16, 1F / 16, 1F / 16);
    GL11.glFrontFace(Placement.gekFrontFace());
  };

  static final String DIRTY = "Dirty inherited GL state: the mod's draws and the state it leaves, from states other mods leave (honoured by non-Apple drivers)";

  /**
   * GL state another mod may leave when a cosmetic path starts, each set as that mod would (through GlStateManager where
   * it caches the state, raw GL otherwise). Apple's driver forgives some of these; NVIDIA, AMD and Mesa honour them all.
   */
  private static final Map<String, Runnable> DIRT = new LinkedHashMap<>();
  static {
    DIRT.put("a program bound", () -> org.lwjgl.opengl.GL20.glUseProgram(9007));
    DIRT.put("a vertex array bound", () -> org.lwjgl.opengl.GL30.glBindVertexArray(9005));
    DIRT.put("an array buffer bound", () -> org.lwjgl.opengl.GL15.glBindBuffer(0x8892, 9009));
    DIRT.put("an element buffer bound", () -> org.lwjgl.opengl.GL15.glBindBuffer(0x8893, 9011));
    DIRT.put("client arrays enabled", () -> {
      for (int cap : new int[] {0x8074, 0x8075, 0x8076, 0x8078}) GL11.glEnableClientState(cap);
      org.lwjgl.opengl.GL13.glClientActiveTexture(0x84C1);
      GL11.glEnableClientState(0x8078);
      org.lwjgl.opengl.GL13.glClientActiveTexture(0x84C0);
    });
    DIRT.put("client texture unit 1 active", () -> org.lwjgl.opengl.GL13.glClientActiveTexture(0x84C1));
    DIRT.put("generic attribute arrays enabled (an instancing mod's)", () -> {
      for (int i : new int[] {0, 1, 3, 7}) org.lwjgl.opengl.GL20.glEnableVertexAttribArray(i);
    });
    DIRT.put("texture unit 1 active", () -> GlStateManager.activeTexture(GLX.GL_TEXTURE1));
    DIRT.put("texture matrix mode", () -> GlStateManager.matrixMode(GL11.GL_TEXTURE));
    DIRT.put("a texture matrix", () -> {
      GL11.glMatrixMode(GL11.GL_TEXTURE);
      GL11.glScalef(2, 3, 1);
      GL11.glTranslatef(.25F, .5F, 0);
      GL11.glMatrixMode(GL11.GL_MODELVIEW);
    });
    DIRT.put("line polygon mode", () -> GL11.glPolygonMode(0x0408, 0x1B01));
    DIRT.put("clockwise front face", () -> GL11.glFrontFace(GL11.GL_CW));
    DIRT.put("an entity capture deferring TextureManager binds (Argentum 1.1.1+)", () -> DeferringTextures.defer = true);
    DIRT.put("an entity capture deferring GlStateManager's modelview calls (Argentum 1.3+)", () -> ArgentumDeferral.active = new ArgentumDeferral());
    // EvergreenHUD's player preview and PolyCompose's entity preview enable it with raw GL around their entity render.
    DIRT.put("GL_NORMALIZE on behind GlStateManager's cache (a mod's entity preview)", () -> GL11.glEnable(GL11.GL_NORMALIZE));
    DIRT.put("an instancing mod's whole state (program, vertex array, buffers, generic arrays)", () -> {
      org.lwjgl.opengl.GL20.glUseProgram(9007);
      org.lwjgl.opengl.GL30.glBindVertexArray(9005);
      org.lwjgl.opengl.GL15.glBindBuffer(0x8892, 9009);
      org.lwjgl.opengl.GL15.glBindBuffer(0x8893, 9011);
      for (int i = 0; i < 12; i++) org.lwjgl.opengl.GL20.glEnableVertexAttribArray(i);
    });
  }

  /** One run of the mod's side: its draws with the GL state each saw, and the state left. */
  private record Run(List<GlRecorder.Draw> draws, List<Map<String, Object>> envs, List<Map<Integer, String>> textures, Map<String, Object> after,
      String cacheAfter) {}

  private Run run(Ambient a, Runnable dirt, Runnable modSide) {
    // Same unseeded draws in every run (particle paths draw random sizes and spins per frame).
    java.util.random.RandomGenerator before = Molang.unseeded;
    Molang.unseeded = new Random(42);
    try {
      return runSeeded(a, dirt, modSide);
    } finally {
      Molang.unseeded = before;
    }
  }

  private Run runSeeded(Ambient a, Runnable dirt, Runnable modSide) {
    DeferringTextures.defer = false;
    ArgentumDeferral.active = null;
    GlRecorder.reset();
    apply(a);
    dirt.run();
    // Each run is a frame of its own: the guard reads what it inherits again.
    GlGuard.forget();
    Map<String, Object> start = GlRecorder.env();
    // As the game calls every path: inside the guard.
    try {
      GlGuard.run("lunarDiff", modSide);
    } finally {
      DeferringTextures.defer = false;
      // The capture ends with the entity render, after the path.
      ArgentumDeferral.end();
    }
    List<Map<Integer, String>> textures = new ArrayList<>();
    for (GlRecorder.Draw d : GlRecorder.draws) textures.add(named(d.state()));
    Map<String, Object> after = GlRecorder.env();
    // What the path changed and didn't put back.
    Map<String, Object> left = new LinkedHashMap<>();
    for (Map.Entry<String, Object> e : start.entrySet())
      if (!Objects.equals(e.getValue(), after.get(e.getKey()))) left.put(e.getKey(), e.getValue() + " -> " + after.get(e.getKey()));
    return new Run(new ArrayList<>(GlRecorder.draws), new ArrayList<>(GlRecorder.drawEnvs), textures, left, cacheMismatch());
  }

  /** Where GlStateManager's cache (active unit, each unit's texture) disagrees with the recorded GL state, or "". */
  private static String cacheMismatch() {
    try {
      Field unitField = GlStateManager.class.getDeclaredField("texture");
      unitField.setAccessible(true);
      int unit = unitField.getInt(null);
      if (unit != GlRecorder.state.activeTexture - 0x84C0) return "active unit: cache " + unit + ", GL " + (GlRecorder.state.activeTexture - 0x84C0);
      Field texturesField = GlStateManager.class.getDeclaredField("TEXTURES");
      texturesField.setAccessible(true);
      Object[] units = (Object[]) texturesField.get(null);
      for (int u = 0; u < 2; u++) {
        Field id = units[u].getClass().getDeclaredField("texture");
        id.setAccessible(true);
        int cached = id.getInt(units[u]), bound = GlRecorder.state.textures.getOrDefault(0x84C0 + u, 0);
        if (cached != bound) return "unit " + u + " texture: cache " + cached + ", GL " + bound;
      }
      return "";
    } catch (ReflectiveOperationException e) {
      return "cache unreadable: " + e;
    }
  }

  /**
   * The mod's side of a path from {@code a}, clean and then with each {@link #DIRT}: every draw must be the same (same
   * vertices or count, matrices, texture on unit 0 and texture matrix) and drawn with no program, vertex array or generic
   * array in the way, filled polygons, and (for array draws) the same client arrays and buffer; afterwards the inherited
   * state must be as it was and GlStateManager's cache must still match GL.
   */
  private void dirty(DiffReport report, String what, Ambient a, Runnable modSide) {
    Run clean = run(a, () -> {}, modSide);
    if (!clean.after.isEmpty()) report.differ(DIRTY, "state left changed from a clean start", what, 0, String.valueOf(clean.after));
    int checked = 0;
    for (Map.Entry<String, Runnable> dirt : DIRT.entrySet()) {
      String where = what + ", " + dirt.getKey();
      Run d;
      try {
        d = run(a, dirt.getValue(), modSide);
      } catch (RuntimeException failed) {
        report.differ(DIRTY, "inherited state", where, 0, "the path failed: " + failed);
        if (Boolean.getBoolean("lunarDiff.dump")) System.out.println("dirty: " + where + ": the path failed: " + failed);
        continue;
      }
      String problem = dirtyProblem(clean, d);
      if (problem != null) {
        report.differ(DIRTY, "inherited state", where, 0, problem);
        if (Boolean.getBoolean("lunarDiff.dump")) System.out.println("dirty: " + where + ": " + problem);
        continue;
      }
      checked += d.draws.size();
    }
    report.covered(DIRTY, checked);
  }

  private static String dirtyProblem(Run clean, Run d) {
    if (clean.draws.size() != d.draws.size()) return "draws: clean " + clean.draws.size() + ", dirty " + d.draws.size();
    for (int i = 0; i < d.draws.size(); i++) {
      GlRecorder.Draw x = clean.draws.get(i), y = d.draws.get(i);
      Map<String, Object> e = d.envs.get(i), ce = clean.envs.get(i);
      String at = "draw " + i + ": ";
      if (x.mode() != y.mode() || x.count() != y.count() || x.vertices().size() != y.vertices().size()) return at + "different primitive or vertex count";
      for (int v = 0; v < x.vertices().size(); v++)
        if (!Arrays.equals(x.vertices().get(v), y.vertices().get(v))) return at + "vertex " + v + " differs";
      if (!Arrays.equals(x.modelview(), y.modelview())) return at + "modelview differs";
      if (!Arrays.equals(x.projection(), y.projection())) return at + "projection differs";
      if (!Objects.equals(clean.textures.get(i).get(0x84C0), d.textures.get(i).get(0x84C0)))
        return at + "unit 0 texture: clean " + clean.textures.get(i).get(0x84C0) + ", dirty " + d.textures.get(i).get(0x84C0);
      if (!Objects.equals(ce.get("textureMatrix"), e.get("textureMatrix"))) return at + "texture matrix " + e.get("textureMatrix");
      if (!Integer.valueOf(0).equals(e.get("program"))) return at + "drawn through program " + e.get("program");
      if (!"1b02".equals(e.get("polygonMode"))) return at + "polygon mode " + e.get("polygonMode");
      if (Boolean.TRUE.equals(e.get("compilingList"))) return at + "compiled into a display list";
      if (y.vertices().isEmpty()) { // an array or buffer draw
        if (!Integer.valueOf(0).equals(e.get("vertexArray"))) return at + "array draw with vertex array " + e.get("vertexArray") + " bound";
        // Fixed-function draws read only the generic arrays NVIDIA aliases onto the attributes they use (position,
        // normal, colour, units 0 and 1); the spec reads attribute 0 alone.
        Set<Integer> read = new TreeSet<>((Set<Integer>) e.get("genericArrays"));
        read.retainAll(Set.of(0, 2, 3, 8, 9));
        if (!read.isEmpty()) return at + "array draw with generic arrays " + read + " enabled";
        if (!Objects.equals(ce.get("clientArrays"), e.get("clientArrays"))) return at + "client arrays " + e.get("clientArrays") + ", clean " + ce.get("clientArrays");
        // The mod's own buffer (a fresh name each run) or none, as clean; never the inherited one (9009).
        int buffer = (Integer) e.get("arrayBuffer"), cleanBuffer = (Integer) ce.get("arrayBuffer");
        if ((buffer == 0) != (cleanBuffer == 0) || buffer == 9009) return at + "array buffer " + buffer + ", clean " + cleanBuffer;
      }
    }
    if (!d.after.isEmpty()) return "left changed: " + d.after;
    if (!d.cacheAfter.isEmpty()) return "GlStateManager cache out of step with GL afterwards: " + d.cacheAfter;
    return null;
  }

  /** Compares two runs draw by draw and the state each leaves. */
  private boolean compare(DiffReport report, String what, List<Seen> lunar, GlRecorder.State modAfter, GlRecorder.State lunarAfter, List<Seen> mod) {
    // Batching is geometry, not state: consecutive draws in one state count as one.
    lunar = runs(lunar);
    mod = runs(mod);
    if (lunar.size() != mod.size()) {
      report.differ(NAME, "number of draw states", what, 0, "Lunar " + lunar.size() + ", mod " + mod.size()
          + "\n    Lunar " + String.join("\n          ", lunar.stream().map(DiffGlState::describe).toList())
          + "\n    mod   " + String.join("\n          ", mod.stream().map(DiffGlState::describe).toList()));
      return false;
    }
    for (int i = 0; i < lunar.size(); i++) {
      String d = differ(lunar.get(i), mod.get(i));
      if (d != null) {
        report.differ(NAME, "state at a draw", what, 0, "draw " + i + ": " + d + "\n    Lunar " + describe(lunar.get(i)) + "\n    mod   " + describe(mod.get(i)));
        return false;
      }
    }
    Seen a = new Seen(0, lunarAfter, named(lunarAfter), null, lunarAfter.color, lunarAfter.lightmap),
        b = new Seen(0, modAfter, named(modAfter), null, modAfter.color, modAfter.lightmap);
    String d = differ(a, b);
    if (d != null) {
      report.differ(NAME, "state left after the draws", what, 0, d + "\n    Lunar " + describe(a) + "\n    mod   " + describe(b));
      return false;
    }
    return true;
  }

  private static List<Seen> runs(List<Seen> draws) {
    List<Seen> out = new ArrayList<>();
    for (Seen d : draws) if (out.isEmpty() || differ(out.get(out.size() - 1), d) != null) out.add(d);
    return out;
  }

  /** Capabilities that change how a cosmetic draw looks. */
  private static final int[] CAPS = {0x0B44, 0x0BE2, 0x0BC0, 0x0B50, 0x4000, 0x4001, 0x0B57, 0x0BA1, 0x803A, 0x0DE1, 0x0B71, 0x0B60, 0x8037};
  private static final Map<Integer, String> CAP_NAMES = Map.ofEntries(Map.entry(0x0B44, "cull"), Map.entry(0x0BE2, "blend"),
      Map.entry(0x0BC0, "alpha test"), Map.entry(0x0B50, "lighting"), Map.entry(0x4000, "light 0"), Map.entry(0x4001, "light 1"),
      Map.entry(0x0B57, "colour material"), Map.entry(0x0BA1, "normalize"), Map.entry(0x803A, "rescale normal"), Map.entry(0x0DE1, "texture"),
      Map.entry(0x0B71, "depth test"), Map.entry(0x0B60, "fog"), Map.entry(0x8037, "polygon offset"));

  /** The first visible difference between two draw states, or null. Settings of disabled features don't count. */
  private static String differ(Seen a, Seen b) {
    GlRecorder.State x = a.state, y = b.state;
    for (int cap : CAPS)
      if (x.enabled.contains(cap) != y.enabled.contains(cap))
        return CAP_NAMES.get(cap) + ": Lunar " + on(x.enabled.contains(cap)) + ", mod " + on(y.enabled.contains(cap));
    if (x.enabled.contains(0x0B44) && x.cullFace != y.cullFace) return "cull face: Lunar " + hex(x.cullFace) + ", mod " + hex(y.cullFace);
    if (x.enabled.contains(0x0B44) && x.frontFace != y.frontFace) return "front face: Lunar " + hex(x.frontFace) + ", mod " + hex(y.frontFace);
    if (x.enabled.contains(0x0BE2) && (x.blendSrc != y.blendSrc || x.blendDst != y.blendDst || x.blendSrcAlpha != y.blendSrcAlpha || x.blendDstAlpha != y.blendDstAlpha))
      return "blend functions: Lunar " + blend(x) + ", mod " + blend(y);
    if (x.enabled.contains(0x0BC0) && (x.alphaFunc != y.alphaFunc || x.alphaRef != y.alphaRef))
      return "alpha function: Lunar " + hex(x.alphaFunc) + "@" + x.alphaRef + ", mod " + hex(y.alphaFunc) + "@" + y.alphaRef;
    if (x.enabled.contains(0x0B71) && x.depthFunc != y.depthFunc) return "depth function: Lunar " + hex(x.depthFunc) + ", mod " + hex(y.depthFunc);
    if (x.depthMask != y.depthMask) return "depth writes: Lunar " + on(x.depthMask) + ", mod " + on(y.depthMask);
    if (!Arrays.equals(x.colorMask, y.colorMask)) return "colour mask: Lunar " + Arrays.toString(x.colorMask) + ", mod " + Arrays.toString(y.colorMask);
    if (x.lightmapOn != y.lightmapOn) return "lightmap: Lunar " + on(x.lightmapOn) + ", mod " + on(y.lightmapOn);
    if (x.lightmapOn && !Arrays.equals(a.light, b.light))
      return "lightmap coordinates: Lunar " + text(a.light) + ", mod " + text(b.light);
    if (!Arrays.equals(a.color, b.color)) return "colour: Lunar " + text(a.color) + ", mod " + text(b.color);
    if (x.enabled.contains(0x0B50) && x.shadeModel != y.shadeModel) return "shade model: Lunar " + hex(x.shadeModel) + ", mod " + hex(y.shadeModel);
    if (x.activeTexture != y.activeTexture) return "active texture unit: Lunar " + hex(x.activeTexture) + ", mod " + hex(y.activeTexture);
    String tx = a.textures.getOrDefault(0x84C0, "none"), ty = b.textures.getOrDefault(0x84C0, "none");
    if (x.enabled.contains(0x0DE1) && !tx.equals(ty)) return "bound texture: Lunar " + tx + ", mod " + ty;
    if (x.enabled.contains(0x0DE1) && a.filter != null && b.filter != null && !Arrays.equals(a.filter, b.filter))
      return "texture filters (min, mag): Lunar " + hexes(a.filter) + ", mod " + hexes(b.filter);
    return null;
  }

  private static String describe(Seen s) {
    GlRecorder.State x = s.state;
    StringBuilder b = new StringBuilder();
    for (int cap : CAPS) if (x.enabled.contains(cap)) b.append(CAP_NAMES.get(cap)).append(", ");
    b.append("cull ").append(hex(x.cullFace)).append('/').append(hex(x.frontFace));
    b.append(", blend ").append(blend(x)).append(", alpha ").append(hex(x.alphaFunc)).append('@').append(x.alphaRef);
    b.append(", depth ").append(hex(x.depthFunc)).append(x.depthMask ? " write" : " no write");
    b.append(", lightmap ").append(on(x.lightmapOn)).append(text(s.light)).append(", colour ").append(text(s.color));
    b.append(", shade ").append(hex(x.shadeModel)).append(", textures ").append(s.textures);
    if (s.filter != null) b.append(" filters ").append(hexes(s.filter));
    return b.toString();
  }

  /** A per-draw value: null when the vertices carry different ones. */
  private static String text(float[] v) {
    return v == null ? "(varies per vertex)" : Arrays.toString(v);
  }

  private static String blend(GlRecorder.State s) {
    return hex(s.blendSrc) + "," + hex(s.blendDst) + "," + hex(s.blendSrcAlpha) + "," + hex(s.blendDstAlpha);
  }

  private static String hexes(int[] v) {
    return hex(v[0]) + "," + hex(v[1]);
  }

  private static String hex(int v) {
    return "0x" + Integer.toHexString(v);
  }

  private static String on(boolean b) {
    return b ? "on" : "off";
  }
}
