package lunarviewer;

import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.render.platform.GLX;
import net.minecraft.client.render.platform.GlStateManager;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

/**
 * GlStateManager's cache of the state it manages, read without asking GL: each glGet or glIsEnabled makes a threaded
 * driver (NVIDIA's) wait until it has caught up, which per player and per path adds up to a stall every frame.
 * GlStateManager keeps the cache in step with GL while changes go through it, as vanilla's and the mod's do;
 * {@link GlAudit} logs where another mod's raw GL has put it out of step. If its fields can't be found, each read asks
 * GL instead. Render thread only.
 */
final class GlCache {
  private GlCache() {}

  /** Each cached capability's flag holder (GlStateManager's GlState), by capability. */
  private static final Map<Integer, Object> CAPS = new LinkedHashMap<>();
  private static Field enabled, unit, textures, textureState, textureId, shadeModel, alphaFunc, alphaRef;
  private static Field[] blendFactors;
  private static Object alpha, blend;
  /** Null until looked up; then whether the fields were found. */
  private static Boolean found;

  /** Whether {@code cap} is on (GL_TEXTURE_2D: on the active unit). */
  static boolean enabled(int cap) {
    if (cap == GL11.GL_TEXTURE_2D) return textureOn(activeUnit());
    Object state = found() ? CAPS.get(cap) : null;
    return state == null ? GL11.glIsEnabled(cap) : flag(state);
  }

  /** Whether texturing is on for texture unit {@code index} (1: the lightmap). */
  static boolean textureOn(int index) {
    if (found()) return flag(get(textureState, unitState(index)));
    int active = activeUnit();
    if (active != index) GlStateManager.activeTexture(GLX.GL_TEXTURE0 + index);
    boolean on = GL11.glIsEnabled(GL11.GL_TEXTURE_2D);
    if (active != index) GlStateManager.activeTexture(GLX.GL_TEXTURE0 + active);
    return on;
  }

  /** The texture bound on unit {@code index}. */
  static int boundTexture(int index) {
    if (found()) return integer(textureId, unitState(index));
    int active = activeUnit();
    if (active != index) GlStateManager.activeTexture(GLX.GL_TEXTURE0 + index);
    int bound = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
    if (active != index) GlStateManager.activeTexture(GLX.GL_TEXTURE0 + active);
    return bound;
  }

  /** The active texture unit, 0 for GL_TEXTURE0. */
  static int activeUnit() {
    return found() ? integer(unit, null) : GL11.glGetInteger(0x84E0 /* ACTIVE_TEXTURE */) - GLX.GL_TEXTURE0;
  }

  /** The blend factors: source and destination colour, then source and destination alpha. */
  static int[] blendFunc() {
    if (!found())
      return new int[] {GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB), GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),
          GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA), GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA)};
    int[] out = new int[4];
    for (int i = 0; i < 4; i++) out[i] = integer(blendFactors[i], blend);
    return out;
  }

  static int alphaFunc() {
    return found() ? integer(alphaFunc, alpha) : GL11.glGetInteger(GL11.GL_ALPHA_TEST_FUNC);
  }

  static float alphaRef() {
    if (!found()) return GL11.glGetFloat(GL11.GL_ALPHA_TEST_REF);
    try {
      return alphaRef.getFloat(alpha);
    } catch (IllegalAccessException e) {
      throw new IllegalStateException(e);
    }
  }

  static int shadeModel() {
    return found() ? integer(shadeModel, null) : GL11.glGetInteger(GL11.GL_SHADE_MODEL);
  }

  /** The capabilities the cache holds besides texturing ({@link GlAudit} compares them with GL); empty if not found. */
  static Set<Integer> caps() {
    return found() ? CAPS.keySet() : Set.of();
  }

  /** Whether GlStateManager's fields were found (else every read here asks GL). */
  static boolean found() {
    if (found == null) {
      try {
        find();
        found = true;
      } catch (ReflectiveOperationException | RuntimeException e) {
        CAPS.clear();
        found = false;
        Viewer.LOG.warn("GlStateManager's cache isn't readable, so cosmetic draws read GL state instead: " + e);
      }
    }
    return found;
  }

  private static Object unitState(int index) {
    return java.lang.reflect.Array.get(get(textures, null), index);
  }

  /**
   * Field names: Feather's (a development run and lunarDiff), then intermediary's (the released jar, whose names are
   * remapped to intermediary at runtime).
   */
  private static void find() throws ReflectiveOperationException {
    Class<?> gsm = GlStateManager.class;
    Object state = get(field(gsm, "LIGHTING", "f_36099229"), null);
    enabled = field(state.getClass(), "enabled", "f_52913165");
    alpha = get(field(gsm, "ALPHA_TEST", "f_09774559"), null);
    alphaFunc = field(alpha.getClass(), "func", "f_68031712");
    alphaRef = field(alpha.getClass(), "ref", "f_64542369");
    blend = get(field(gsm, "BLEND", "f_11171919"), null);
    blendFactors = new Field[] {field(blend.getClass(), "sfactorRGB", "f_56118113"), field(blend.getClass(), "dfactorRGB", "f_42749517"),
        field(blend.getClass(), "sfactorAlpha", "f_02061329"), field(blend.getClass(), "dfactorAlpha", "f_29619159")};
    unit = field(gsm, "texture", "f_25801157");
    textures = field(gsm, "TEXTURES", "f_60991698");
    Class<?> texture = textures.getType().getComponentType();
    textureState = field(texture, "state", "f_26155339");
    textureId = field(texture, "texture", "f_53492606");
    shadeModel = field(gsm, "shadeModel", "f_67016636");
    CAPS.put(GL11.GL_LIGHTING, state);
    Object[] lights = (Object[]) get(field(gsm, "LIGHT_STATES", "f_74081068"), null);
    CAPS.put(GL11.GL_LIGHT0, lights[0]);
    CAPS.put(GL11.GL_LIGHT1, lights[1]);
    CAPS.put(GL11.GL_NORMALIZE, get(field(gsm, "NORMALIZE", "f_01263825"), null));
    CAPS.put(0x803A /* RESCALE_NORMAL */, get(field(gsm, "RESCALE_NORMAL", "f_83533820"), null));
    CAPS.put(GL11.GL_ALPHA_TEST, get(field(alpha.getClass(), "state", "f_86973981"), alpha));
    CAPS.put(GL11.GL_BLEND, get(field(blend.getClass(), "state", "f_71274619"), blend));
    // Capabilities inside a group: {GlStateManager's field, the group's state field}, in both namespaces.
    String[][] groups = {{"COLOR_MATERIAL", "f_44606157", "f_93046978", "2903"}, {"DEPTH", "f_90299049", "f_23100763", "2929"},
        {"FOG", "f_18095638", "f_89768867", "2912"}, {"CULL", "f_53715499", "f_84476517", "2884"}};
    for (String[] g : groups) {
      Object group = get(field(gsm, g[0], g[1]), null);
      CAPS.put(Integer.parseInt(g[3]), get(field(group.getClass(), "state", g[2]), group));
    }
  }

  private static Field field(Class<?> owner, String named, String intermediary) throws NoSuchFieldException {
    Field f;
    try {
      f = owner.getDeclaredField(named);
    } catch (NoSuchFieldException notNamed) {
      f = owner.getDeclaredField(intermediary);
    }
    f.setAccessible(true);
    return f;
  }

  private static Object get(Field f, Object owner) {
    try {
      return f.get(owner);
    } catch (IllegalAccessException e) {
      throw new IllegalStateException(e);
    }
  }

  private static int integer(Field f, Object owner) {
    try {
      return f.getInt(owner);
    } catch (IllegalAccessException e) {
      throw new IllegalStateException(e);
    }
  }

  private static boolean flag(Object state) {
    try {
      return enabled.getBoolean(state);
    } catch (IllegalAccessException e) {
      throw new IllegalStateException(e);
    }
  }
}
