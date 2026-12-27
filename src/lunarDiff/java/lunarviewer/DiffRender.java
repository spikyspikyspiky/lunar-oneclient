package lunarviewer;

import java.lang.reflect.*;
import java.util.*;

/**
 * Lunar's 1.8 render system, started headless on the fake GL ({@link GlRecorder}): what its 1.8 platform's
 * {@code enable()} ({@code legacy.a}) and {@code cy()} do for rendering, and nothing else. That is the vertex formats
 * ({@code c.f.h.a.f.c}, from the bake's {@code DefaultVertexFormats}), the GL bridges ({@code c.f.h.r}, the bake's
 * GlStateManager; {@code c.f.h.h}, its OpenGlHelper), then the pipelines and render types ({@code c.f.h.a.b.b.a/b},
 * {@code c.f.h.a.b.f.iF/s}). A render type ({@code legacy.wrapper.d.f.j}) is then a list of GL state shards whose setup
 * and clear run on the fake GL like any other GL call.
 */
final class DiffRender {
  private final DiffLunar l;

  DiffRender(DiffLunar l) {
    this.l = l;
    glContext(l.type("net.minecraft.client.renderer.OpenGlHelper"), "defaultTexUnit", "lightmapTexUnit", "openGL14");
    // OptiFine (in the bake) reads its options from the game settings it is handed at start-up: blank ones, which only
    // mipmapped textures would notice (no cosmetic draw asks for mipmaps).
    // Vanilla texture uploads read the anaglyph option from the client's settings: an unconstructed client holding them.
    try {
      Object settings = DiffLunar.allocate(l.type("net.minecraft.client.settings.GameSettings"));
      DiffLunar.setStatic(Class.forName("Config", true, l), "gameSettings", settings);
      Object client = DiffLunar.allocate(l.type("net.minecraft.client.Minecraft"));
      DiffLunar.set(client, "gameSettings", settings);
      DiffLunar.setStatic(l.type("net.minecraft.client.Minecraft"), "theMinecraft", client);
      DiffLunar.setStatic(Class.forName("Config", true, l), "minecraft", client);
      // The lightmap, for render types that turn it on (Lunar's lightmap state calls EntityRenderer.enableLightmap).
      Object textures = DiffLunar.create(DiffLunar.constructor(l.type("net.minecraft.client.renderer.texture.TextureManager"),
          l.type("net.minecraft.client.resources.IResourceManager")), (Object) null);
      DiffLunar.set(client, "renderEngine", textures);
      Class<?> dynamic = l.type("net.minecraft.client.renderer.texture.DynamicTexture");
      Object map = DiffLunar.create(DiffLunar.constructor(dynamic, int.class, int.class), 16, 16);
      Object renderer = DiffLunar.allocate(l.type("net.minecraft.client.renderer.EntityRenderer"));
      DiffLunar.set(renderer, "mc", client);
      DiffLunar.set(renderer, "lightmapTexture", map);
      DiffLunar.set(renderer, "locationLightMap", DiffLunar.call(DiffLunar.method(textures.getClass(), "getDynamicTextureLocation", String.class, dynamic),
          textures, "lightMap", map));
      DiffLunar.set(client, "entityRenderer", renderer);
      lightmap = (Integer) DiffLunar.call(DiffLunar.method(dynamic, "getGlTextureId"), map);
    } catch (ClassNotFoundException e) {
      throw new IllegalStateException(e);
    }
    Class<?> formats = l.type("com.moonsworth.lunar.c.f.h.a.f.c"), vanilla = l.type("net.minecraft.client.renderer.vertex.DefaultVertexFormats");
    Class<?> format = l.type("net.minecraft.client.renderer.vertex.VertexFormat"), element = l.type("net.minecraft.client.renderer.vertex.VertexFormatElement");
    // legacy.a.enable(), line for line.
    DiffLunar.setStatic(formats, "wb", DiffLunar.getStatic(vanilla, "POSITION"));
    DiffLunar.setStatic(formats, "wc", DiffLunar.getStatic(vanilla, "POSITION_TEX"));
    DiffLunar.setStatic(formats, "wd", DiffLunar.getStatic(vanilla, "POSITION_COLOR"));
    DiffLunar.setStatic(formats, "wf", DiffLunar.getStatic(vanilla, "POSITION_TEX_NORMAL"));
    DiffLunar.setStatic(formats, "wh", DiffLunar.getStatic(vanilla, "POSITION_TEX_COLOR_NORMAL"));
    DiffLunar.setStatic(formats, "wi", DiffLunar.getStatic(vanilla, "POSITION_TEX_COLOR"));
    DiffLunar.setStatic(formats, "wj", format(format, element, vanilla, "POSITION_3F", "COLOR_4UB", "TEX_2F", "TEX_2S"));
    DiffLunar.setStatic(formats, "wk", DiffLunar.getStatic(vanilla, "PARTICLE_POSITION_TEX_COLOR_LMAP"));
    DiffLunar.setStatic(formats, "wg", format(format, element, vanilla, "POSITION_3F", "TEX_2F", "NORMAL_3B", "TEX_2S"));
    DiffLunar.setStatic(formats, "wl", DiffLunar.getStatic(vanilla, "BLOCK"));
    DiffLunar.setStatic(formats, "wm", DiffLunar.getStatic(formats, "wh"));
    DiffLunar.setStatic(formats, "we", format(format, element, vanilla, "POSITION_3F", "COLOR_4UB", "NORMAL_3B"));
    Class<?> services = l.type("com.moonsworth.lunar.c.b");
    register(services, "com.moonsworth.lunar.c.f.h.r", "com.moonsworth.lunar.legacy.wrapper.d.f.b");
    register(services, "com.moonsworth.lunar.c.f.h.h", "com.moonsworth.lunar.legacy.wrapper.d.f.d");
    Class<?> registrar = l.type("com.moonsworth.lunar.c.a$a");
    Object none = Proxy.newProxyInstance(l, new Class<?>[] {registrar}, (p, m, a) -> m.isDefault() ? InvocationHandler.invokeDefault(p, m, a) : null);
    Class<?> pipelines = l.type("com.moonsworth.lunar.c.f.h.a.b.b"), types = l.type("com.moonsworth.lunar.c.f.h.a.b.f");
    DiffLunar.call(DiffLunar.method(pipelines, "a", boolean.class, registrar), null, true, none);
    DiffLunar.call(DiffLunar.method(types, "iF"), null);
    DiffLunar.call(DiffLunar.method(pipelines, "b", boolean.class, registrar), null, true, none);
    DiffLunar.call(DiffLunar.method(types, "s", boolean.class), null, true);
    mirror();
    minecraft(services);
  }

  /**
   * Lunar's GL mixins (the bake's {@code org.lwjgl.opengl.GL11/GL13/GL14}, {@code EntityRenderer}) keep a copy of the
   * GL state ({@code legacy.wrapper.d.iwO}, a {@code d.f.k}) that its render-state shards read to decide what to change
   * and what to restore. In the game every GL call goes through them, so the copy is the GL state; the harness's GL
   * classes aren't Lunar's, so the copy follows the recorder after every change instead.
   */
  private void mirror() {
    Object k = DiffLunar.getStatic(l.type("com.moonsworth.lunar.legacy.wrapper.d"), "iwO");
    String[] names = {"ixX", "izZ", "ixi", "ixj", "ixk", "apC", "ixJ", "iAa", "iAb", "feu", "ixy", "ixz", "ixA", "ixB", "izA", "lineWidth",
        "ixo", "ixp", "ixq", "ixr", "ixs", "eIj", "iAc"};
    Map<String, Field> fields = new HashMap<>();
    for (String n : names)
      try {
        Field x = k.getClass().getDeclaredField(n);
        x.setAccessible(true);
        fields.put(n, x);
      } catch (NoSuchFieldException e) {
        throw new IllegalStateException("Lunar's GL state copy has no " + n, e);
      }
    GlRecorder.onChange = () -> {
      GlRecorder.State s = GlRecorder.state;
      try {
        fields.get("ixX").setInt(k, s.shadeModel);
        fields.get("izZ").setBoolean(k, s.enabled.contains(0x0B44));
        fields.get("ixi").setBoolean(k, s.enabled.contains(0x0BC0));
        fields.get("ixj").setInt(k, s.alphaFunc);
        fields.get("ixk").setFloat(k, s.alphaRef);
        fields.get("apC").setBoolean(k, s.enabled.contains(0x0B71));
        fields.get("ixJ").setInt(k, s.depthFunc);
        boolean[] units = (boolean[]) fields.get("iAa").get(k);
        units[0] = s.enabled.contains(0x0DE1);
        units[1] = s.lightmapOn;
        fields.get("iAb").setInt(k, s.activeTexture - 0x84C0);
        fields.get("feu").setBoolean(k, s.lightmapOn);
        fields.get("ixy").setBoolean(k, s.colorMask[0]);
        fields.get("ixz").setBoolean(k, s.colorMask[1]);
        fields.get("ixA").setBoolean(k, s.colorMask[2]);
        fields.get("ixB").setBoolean(k, s.colorMask[3]);
        fields.get("izA").setBoolean(k, s.depthMask);
        fields.get("lineWidth").setFloat(k, s.lineWidth);
        fields.get("ixo").setBoolean(k, s.enabled.contains(0x0BE2));
        fields.get("ixp").setInt(k, s.blendSrc);
        fields.get("ixq").setInt(k, s.blendSrcAlpha);
        fields.get("ixr").setInt(k, s.blendDst);
        fields.get("ixs").setInt(k, s.blendDstAlpha);
        fields.get("eIj").setBoolean(k, s.enabled.contains(0x0B50));
        fields.get("iAc").setBoolean(k, s.enabled.contains(0x803A));
      } catch (IllegalAccessException e) {
        throw new IllegalStateException(e);
      }
    };
    GlRecorder.reset();
  }

  /** The GL name of the lightmap texture. */
  int lightmap;

  /** The camera's view angles in degrees, for {@code bridge$getEntityRenderDispatcher}. */
  float viewYaw, viewPitch;

  /** Extra answers of Lunar's Minecraft bridge, by method name (the local player, the session), set by comparisons. */
  final Map<String, Object> bridge = new HashMap<>();

  /** GL texture names the stand-in texture manager gave Lunar's resource locations, by location text. */
  final Map<String, Integer> textures = new HashMap<>();

  /**
   * Lunar's Minecraft bridge ({@code c.f.e}, {@code aQ.ctG()}) for what drawing reads: its texture manager. Binding a
   * location binds that location's GL texture through the bake's GlStateManager, as the 1.8 TextureManager does; its
   * texture is a bake {@code SimpleTexture} holding that name, so Lunar's filter call ({@code bridge$setFilter}, the
   * bake's AbstractTexture) runs as in the game.
   */
  private void minecraft(Class<?> services) {
    Class<?> gsm = l.type("net.minecraft.client.renderer.GlStateManager");
    Method bind = DiffLunar.method(gsm, "bindTexture", int.class);
    Class<?> simple = l.type("net.minecraft.client.renderer.texture.SimpleTexture"), rl = l.type("net.minecraft.util.ResourceLocation");
    Constructor<?> make = DiffLunar.constructor(simple, rl);
    Constructor<?> location = DiffLunar.constructor(rl, String.class);
    Map<String, Object> made = new HashMap<>();
    Class<?> manager = l.type("com.moonsworth.lunar.c.f.h.m.u");
    Object textureManager = Proxy.newProxyInstance(l, new Class<?>[] {manager}, (p, m, a) -> switch (m.getName()) {
      case "bridge$bindTexture" -> {
        DiffLunar.call(bind, null, id(a[0]));
        yield null;
      }
      case "bridge$getTexture" -> made.computeIfAbsent(a[0].toString(), k -> {
        Object t = DiffLunar.create(make, DiffLunar.create(location, k.replace(':', '_')));
        DiffLunar.set(t, "glTextureId", id(a[0]));
        return t;
      });
      case "hashCode" -> System.identityHashCode(p);
      case "equals" -> p == a[0];
      default -> {
        if (m.isDefault()) yield InvocationHandler.invokeDefault(p, m, a);
        throw new IllegalStateException("texture manager bridge method not scripted: " + m.getName());
      }
    });
    Class<?> client = l.type("com.moonsworth.lunar.c.f.e");
    Object mc = Proxy.newProxyInstance(l, new Class<?>[] {client}, (p, m, a) -> switch (m.getName()) {
      case "bridge$getTextureManager" -> textureManager;
      // The camera's view angles (particle billboards) and third-person view (0).
      case "bridge$getEntityRenderDispatcher", "bridge$getGameSettings" -> Proxy.newProxyInstance(l, new Class<?>[] {m.getReturnType()}, (q, x, y) -> switch (x.getName()) {
        case "bridge$playerViewY" -> (double) viewYaw;
        case "bridge$playerViewX" -> (double) viewPitch;
        case "bridge$getThirdPersonView" -> 0;
        default -> {
          if (bridge.containsKey(m.getName() + "." + x.getName())) yield bridge.get(m.getName() + "." + x.getName());
          throw new IllegalStateException(m.getName() + " method not scripted: " + x.getName());
        }
      });
      case "hashCode" -> System.identityHashCode(p);
      case "equals" -> p == a[0];
      default -> {
        if (bridge.containsKey(m.getName())) yield bridge.get(m.getName());
        if (m.isDefault()) yield InvocationHandler.invokeDefault(p, m, a);
        throw new IllegalStateException("Minecraft bridge method not scripted: " + m.getName());
      }
    });
    DiffLunar.call(DiffLunar.method(services, "a", client), null, mc);
  }

  /** The GL texture name for a Lunar resource location. */
  int id(Object location) {
    return textures.computeIfAbsent(location.toString(), k -> GlRecorder.genTexture());
  }

  /**
   * Sets {@code a} through the bake's GlStateManager (and GL for the front face, which it doesn't manage), each value
   * after its opposite, so its cache holds what GL does.
   */
  void apply(DiffGlState.Ambient a) {
    Class<?> g = l.type("net.minecraft.client.renderer.GlStateManager");
    Class<?> h = l.type("net.minecraft.client.renderer.OpenGlHelper");
    toggle(g, "Cull", a.on(0x0B44));
    toggle(g, "RescaleNormal", a.on(0x803A));
    toggle(g, "Normalize", a.on(0x0BA1));
    toggle(g, "Alpha", a.on(0x0BC0));
    toggle(g, "Lighting", a.on(0x0B50));
    for (int i = 0; i < 2; i++) {
      boolean on = a.on(0x4000 + i);
      call(g, on ? "disableLight" : "enableLight", new Class<?>[] {int.class}, i);
      call(g, on ? "enableLight" : "disableLight", new Class<?>[] {int.class}, i);
    }
    toggle(g, "ColorMaterial", a.on(0x0B57));
    toggle(g, "Fog", a.on(0x0B60));
    toggle(g, "Depth", a.on(0x0B71));
    toggle(g, "Blend", a.on(0x0BE2));
    Class<?>[] i1 = {int.class}, i4 = {int.class, int.class, int.class, int.class}, f4 = {float.class, float.class, float.class, float.class};
    call(g, "alphaFunc", new Class<?>[] {int.class, float.class}, a.alphaFunc() == 519 ? 516 : 519, .5F);
    call(g, "alphaFunc", new Class<?>[] {int.class, float.class}, a.alphaFunc(), a.alphaRef());
    call(g, "cullFace", i1, a.cullFace() == 1029 ? 1028 : 1029); call(g, "cullFace", i1, a.cullFace());
    call(g, "depthFunc", i1, a.depthFunc() == 519 ? 515 : 519); call(g, "depthFunc", i1, a.depthFunc());
    call(g, "depthMask", new Class<?>[] {boolean.class}, !a.depthMask()); call(g, "depthMask", new Class<?>[] {boolean.class}, a.depthMask());
    int[] b = a.blend();
    call(g, "tryBlendFuncSeparate", i4, b[0] == 1 ? 0 : 1, 0, 1, 0); call(g, "tryBlendFuncSeparate", i4, b[0], b[1], b[2], b[3]);
    call(g, "shadeModel", i1, a.shadeModel() == 7425 ? 7424 : 7425); call(g, "shadeModel", i1, a.shadeModel());
    float[] c = a.color();
    call(g, "color", f4, c[0] == 0 ? 1F : 0F, 0F, 0F, 0F); call(g, "color", f4, c[0], c[1], c[2], c[3]);
    org.lwjgl.opengl.GL11.glFrontFace(a.frontFace());
    for (int unit : new int[] {0x84C1, 0x84C0}) {
      call(g, "setActiveTexture", i1, unit == 0x84C1 ? 0x84C0 : 0x84C1);
      call(g, "setActiveTexture", i1, unit);
      toggle(g, "Texture2D", unit == 0x84C0 ? a.on(0x0DE1) : a.lightmap());
      call(g, "bindTexture", i1, Integer.MAX_VALUE); call(g, "bindTexture", i1, 0);
    }
    DiffLunar.call(DiffLunar.method(h, "setLightmapTextureCoords", int.class, float.class, float.class), null, 0x84C1, a.light()[0], a.light()[1]);
  }

  private static void toggle(Class<?> g, String what, boolean on) {
    run(g, (on ? "disable" : "enable") + what);
    run(g, (on ? "enable" : "disable") + what);
  }

  private static void run(Class<?> owner, String name) {
    DiffLunar.call(DiffLunar.method(owner, name), null);
  }

  private static void call(Class<?> owner, String name, Class<?>[] types, Object... args) {
    DiffLunar.call(DiffLunar.method(owner, name, types), null, args);
  }

  /** What a 1.8 GL 2.1 context gives OpenGlHelper's init: texture units 0 and 1, GL 1.4 separate blending. */
  static void glContext(Class<?> helper, String defaultUnit, String lightmapUnit, String gl14) {
    DiffLunar.setStatic(helper, defaultUnit, 0x84C0);
    DiffLunar.setStatic(helper, lightmapUnit, 0x84C1);
    DiffLunar.setStatic(helper, gl14, true);
  }

  private static Object format(Class<?> format, Class<?> element, Class<?> vanilla, String... elements) {
    Object f = DiffLunar.create(DiffLunar.constructor(format));
    Method add = DiffLunar.method(format, "addElement", element);
    for (String e : elements) DiffLunar.call(add, f, DiffLunar.getStatic(vanilla, e));
    return f;
  }

  private void register(Class<?> services, String type, String impl) {
    DiffLunar.call(DiffLunar.method(services, "a", l.type(type)), null, DiffLunar.create(DiffLunar.constructor(l.type(impl))));
  }

  /** A render type of {@code c.f.h.a.b.f} by field: a texture function ({@code g}) applied to {@code texture}, or itself. */
  Object type(String field, Object texture) {
    Object t = DiffLunar.getStatic(l.type("com.moonsworth.lunar.c.f.h.a.b.f"), field);
    if (l.type("com.moonsworth.lunar.c.f.h.a.b.g").isInstance(t))
      for (Method m : l.type("com.moonsworth.lunar.c.f.h.a.b.g").getMethods())
        if (m.getName().equals("get") && m.getParameterCount() == 1) return DiffLunar.call(m, t, texture);
    return t;
  }

  /** Lunar's 1.8 matrix stack ({@code c.f.h.n}, on the GL bridge), as its renderers are handed one. */
  Object stack() {
    return stack(1F);
  }

  /** {@link #stack()} at a frame's partial tick (what its renderers read as the frame time). */
  Object stack(float partial) {
    return DiffLunar.call(DiffLunar.method(l.type("com.moonsworth.lunar.c.f.h.m"), "b", float.class), null, partial);
  }

  /** Lunar's resource location for {@code path} (namespace lunar). */
  Object location(String path) {
    return DiffLunar.call(DiffLunar.method(l.type("com.moonsworth.lunar.c.C.B"), "h", String.class, String.class), null, "lunar", path);
  }

  static void setup(Object renderType) {
    DiffLunar.call(DiffLunar.method(renderType.getClass(), "bridge$setupRenderState"), renderType);
  }

  static void clear(Object renderType) {
    DiffLunar.call(DiffLunar.method(renderType.getClass(), "bridge$clearRenderState"), renderType);
  }

  static String name(Object renderType) {
    return (String) DiffLunar.call(DiffLunar.method(renderType.getClass(), "bridge$getName"), renderType);
  }
}
