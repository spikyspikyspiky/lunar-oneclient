package lunarviewer;

import java.nio.*;
import java.util.*;

/**
 * The fixed-function GL the harness's fake LWJGL 2 classes ({@code src/lunarDiff/java/org/lwjgl/opengl}) draw into: real
 * matrix stacks (column-major doubles), the state the cosmetic paths set, and each draw with the matrices and state it
 * happened under. Shared with Lunar's class loader (see {@link DiffLunar}), so both sides record into one instance.
 */
public final class GlRecorder {
  private GlRecorder() {}

  public static final int MODELVIEW = 0x1700, PROJECTION = 0x1701, TEXTURE = 0x1702;

  /** A snapshot of the state a draw sees. */
  public static final class State implements Cloneable {
    public final Set<Integer> enabled = new TreeSet<>();
    public int cullFace = 0x0405 /* BACK */, frontFace = 0x0901 /* CCW */, depthFunc = 0x0201 /* LESS */;
    public int blendSrc = 1, blendDst = 0, blendSrcAlpha = 1, blendDstAlpha = 0, alphaFunc = 0x0207 /* ALWAYS */, shadeModel = 0x1D01;
    public float alphaRef;
    public boolean depthMask = true;
    public float[] color = {1, 1, 1, 1};
    /** Lightmap coordinates (texture unit 1's coordinates). */
    public float[] lightmap = {0, 0};
    public int activeTexture = 0x84C0;
    public final Map<Integer, Integer> textures = new TreeMap<>();
    /** Whether unit 1 (the lightmap) has GL_TEXTURE_2D on. */
    public boolean lightmapOn;
    public boolean[] colorMask = {true, true, true, true};
    public float lineWidth = 1;

    @Override public State clone() {
      State s = new State();
      s.enabled.addAll(enabled);
      s.cullFace = cullFace; s.frontFace = frontFace; s.depthFunc = depthFunc;
      s.blendSrc = blendSrc; s.blendDst = blendDst; s.blendSrcAlpha = blendSrcAlpha; s.blendDstAlpha = blendDstAlpha;
      s.alphaFunc = alphaFunc; s.alphaRef = alphaRef; s.shadeModel = shadeModel; s.depthMask = depthMask;
      s.color = color.clone(); s.lightmap = lightmap.clone(); s.activeTexture = activeTexture; s.textures.putAll(textures);
      s.lightmapOn = lightmapOn;
      s.colorMask = colorMask.clone();
      s.lineWidth = lineWidth;
      return s;
    }
  }

  /**
   * One draw: its primitive, the modelview and projection at the time, the state, its immediate-mode vertices (empty
   * for array and buffer draws, which give {@code count}), and the min and mag filter of the texture bound to unit 0.
   */
  public record Draw(int mode, double[] modelview, double[] projection, State state, List<float[]> vertices, int count, int[] filter,
      float[] color, float[] light) {}

  /** A client array: components, GL type, stride and data (positioned at the array's start). */
  private record Pointer(int size, int type, int stride, java.nio.ByteBuffer data) {}
  private static int clientActive = 0x84C0;
  private static final Set<String> arrays = new HashSet<>();
  private static Pointer colors, lights;

  public static void clientActive(int unit) { clientActive = unit; }

  /** glEnableClientState / glDisableClientState. */
  public static void clientState(int cap, boolean on) {
    String name = switch (cap) {
      case 0x8074 -> "vertex";
      case 0x8075 -> "normal";
      case 0x8076 -> "color";
      case 0x8078 -> clientActive == 0x84C1 ? "light" : "uv";
      default -> "other " + Integer.toHexString(cap);
    };
    if (on) arrays.add(name);
    else arrays.remove(name);
  }

  public static void colorPointer(int size, int type, int stride, java.nio.ByteBuffer data) { colors = new Pointer(size, type, stride, data.duplicate().order(data.order())); }

  public static void texCoordPointer(int size, int type, int stride, java.nio.ByteBuffer data) {
    if (clientActive == 0x84C1) lights = new Pointer(size, type, stride, data.duplicate().order(data.order()));
  }

  /** Components [from, from + n) of immediate-mode vertices when all agree (null when not), else {@code none} without vertices. */
  private static float[] uniform(List<float[]> vertices, int from, int n, float[] none) {
    if (vertices.isEmpty()) return none.clone();
    float[] value = Arrays.copyOfRange(vertices.get(0), from, from + n);
    for (float[] v : vertices) if (!Arrays.equals(value, Arrays.copyOfRange(v, from, from + n))) return null;
    return value;
  }

  /** The value of each vertex in [first, first + count) of an array, or null when they differ. */
  private static float[] uniform(Pointer p, int first, int count) {
    float[] value = null;
    for (int v = first; v < first + count; v++) {
      float[] x = new float[p.size];
      int base = p.data.position() + v * p.stride;
      for (int c = 0; c < p.size; c++)
        x[c] = switch (p.type) {
          case 0x1401 -> (p.data.get(base + c) & 0xFF) / 255F; // unsigned byte colours
          case 0x1402 -> p.data.getShort(base + 2 * c); // short lightmap coordinates
          default -> p.data.getFloat(base + 4 * c);
        };
      if (value == null) value = x;
      else if (!Arrays.equals(value, x)) return null;
    }
    return value;
  }

  /** Texture parameters by texture name: min filter, mag filter, wrap s, wrap t. */
  public static final Map<Integer, int[]> textureParams = new HashMap<>();
  /** Called after every state change (Lunar's GL mixins mirror the state, see {@link DiffRender}). */
  public static Runnable onChange = () -> {};

  static void changed() {
    onChange.run();
  }

  private static final Map<Integer, Deque<double[]>> stacks = new HashMap<>();
  private record Pushed(int mask, State state) {}
  private static final Deque<Pushed> pushed = new ArrayDeque<>();

  private static int mode = MODELVIEW;
  public static State state = new State();
  public static final List<Draw> draws = new ArrayList<>();
  /** Open immediate-mode primitive (-1 when none), its vertices; the current normal and texture coordinate. */
  private static int begun = -1;
  private static List<float[]> vertices;
  private static float[] normal = {0, 0, 1}, uv = {0, 0};
  /** Display lists: what each recorded, replayed by glCallList. */
  private static final Map<Integer, List<Runnable>> lists = new HashMap<>();
  private static List<Runnable> compiling;
  private static int nextList = 1, nextTexture = 1;

  // State a fixed-function draw depends on without setting it, as a driver honours it (the dirty-state fuzz).

  /** The bound program, array and element buffers and vertex array, the polygon mode (front and back). */
  public static int program, arrayBuffer, elementBuffer, vertexArray, polygonMode = 0x1B02 /* FILL */;
  /** Enabled generic vertex attribute arrays. */
  public static final Set<Integer> generic = new TreeSet<>();
  /** {@link #env()} at each draw, in the order of {@link #draws}. */
  public static final List<Map<String, Object>> drawEnvs = new ArrayList<>();

  /**
   * That state now: the bindings above, matrix mode, the active and client-active texture units, the enabled client
   * arrays, generic arrays, whether a display list is being compiled, the texture matrix, the front face and the depth of
   * each matrix stack.
   */
  public static Map<String, Object> env() {
    Map<String, Object> e = new LinkedHashMap<>();
    e.put("program", program);
    e.put("arrayBuffer", arrayBuffer);
    e.put("elementBuffer", elementBuffer);
    e.put("vertexArray", vertexArray);
    e.put("polygonMode", Integer.toHexString(polygonMode));
    e.put("matrixMode", Integer.toHexString(mode));
    e.put("activeTexture", state.activeTexture - 0x84C0);
    e.put("clientActiveTexture", clientActive - 0x84C0);
    e.put("clientArrays", new TreeSet<>(arrays));
    e.put("genericArrays", new TreeSet<>(generic));
    e.put("compilingList", compiling != null);
    e.put("normalize", state.enabled.contains(0x0BA1));
    e.put("textureMatrix", Arrays.toString(top(TEXTURE)));
    e.put("frontFace", Integer.toHexString(state.frontFace));
    e.put("stackDepths", stack(MODELVIEW, 0).size() + "/" + stack(PROJECTION, 0).size() + "/" + stack(TEXTURE, 0).size() + "/" + stack(TEXTURE, 1).size());
    return e;
  }

  public static void bindBuffer(int target, int buffer) {
    if (target == 0x8893) elementBuffer = buffer;
    else arrayBuffer = buffer;
  }

  public static void genericArray(int index, boolean on) {
    if (on) generic.add(index);
    else generic.remove(index);
  }

  /** Back to identity matrices, default state and no draws. */
  /**
   * GL queries made (glGet*, glIsEnabled, glGetVertexAttribi): each one stalls a threaded driver (NVIDIA's) until it has
   * caught up. Never reset by {@link #reset}; whoever counts zeroes it.
   */
  public static long reads;

  public static void reset() {
    stacks.clear();
    for (int m : new int[] {MODELVIEW, PROJECTION, TEXTURE}) stacks.computeIfAbsent(m, k -> new ArrayDeque<>()).push(identity());
    mode = MODELVIEW;
    state = new State();
    pushed.clear();
    draws.clear();
    drawEnvs.clear();
    arrays.clear();
    program = arrayBuffer = elementBuffer = vertexArray = 0;
    polygonMode = 0x1B02;
    generic.clear();
    compiling = null;
    colors = lights = null;
    clientActive = 0x84C0;
    begun = -1;
    textureParams.clear();
    changed();
  }

  static { reset(); }

  public static double[] identity() {
    double[] m = new double[16];
    m[0] = m[5] = m[10] = m[15] = 1;
    return m;
  }

  public static double[] top(int which) {
    return stack(which == TEXTURE ? TEXTURE : which, 0).peek().clone();
  }

  /** A matrix stack; texture matrices are per texture unit ({@code unit} counts from 0). */
  private static Deque<double[]> stack(int which, int unit) {
    int key = which == TEXTURE ? TEXTURE | unit << 16 : which;
    return stacks.computeIfAbsent(key, k -> {
      Deque<double[]> s = new ArrayDeque<>();
      s.push(identity());
      return s;
    });
  }

  /** The stack the current matrix mode names (the active unit's, for textures). */
  private static Deque<double[]> stack() {
    return stack(mode, state.activeTexture - 0x84C0);
  }

  public static double[] modelview() {
    return top(MODELVIEW);
  }

  private static double[] current() {
    return stack().peek();
  }

  // Matrices.

  public static void matrixMode(int m) { mode = m; }
  public static int matrixMode() { return mode; }
  public static void push() { stack().push(current().clone()); }
  public static void pop() {
    if (stack().size() <= 1) throw new IllegalStateException("GL matrix stack underflow");
    stack().pop();
  }
  public static void loadIdentity() { set(identity()); }
  public static void load(double[] m) { set(m.clone()); }

  private static void set(double[] m) {
    Deque<double[]> s = stack();
    s.pop();
    s.push(m);
  }

  /** current = current * m (column-major), as every GL matrix call. */
  public static void multiply(double[] m) {
    set(multiply(current(), m));
  }

  public static double[] multiply(double[] a, double[] b) {
    double[] r = new double[16];
    for (int c = 0; c < 4; c++)
      for (int row = 0; row < 4; row++) {
        double s = 0;
        for (int k = 0; k < 4; k++) s += a[k * 4 + row] * b[c * 4 + k];
        r[c * 4 + row] = s;
      }
    return r;
  }

  public static void translate(double x, double y, double z) { multiply(translation(x, y, z)); }

  public static void scale(double x, double y, double z) { multiply(scaling(x, y, z)); }

  public static void rotate(double angle, double x, double y, double z) {
    double[] m = rotation(angle, x, y, z);
    if (m != null) multiply(m);
  }

  public static double[] translation(double x, double y, double z) {
    double[] m = identity();
    m[12] = x; m[13] = y; m[14] = z;
    return m;
  }

  public static double[] scaling(double x, double y, double z) {
    double[] m = identity();
    m[0] = x; m[5] = y; m[10] = z;
    return m;
  }

  /** glRotate's matrix: {@code angle} degrees about the normalised axis; null for no axis (GL changes nothing). */
  public static double[] rotation(double angle, double x, double y, double z) {
    double len = Math.sqrt(x * x + y * y + z * z);
    if (len == 0) return null;
    x /= len; y /= len; z /= len;
    double a = Math.toRadians(angle), c = Math.cos(a), s = Math.sin(a), t = 1 - c;
    double[] m = identity();
    m[0] = x * x * t + c;     m[4] = x * y * t - z * s; m[8] = x * z * t + y * s;
    m[1] = y * x * t + z * s; m[5] = y * y * t + c;     m[9] = y * z * t - x * s;
    m[2] = x * z * t - y * s; m[6] = y * z * t + x * s; m[10] = z * z * t + c;
    return m;
  }

  public static void ortho(double l, double r, double b, double t, double n, double f) {
    double[] m = identity();
    m[0] = 2 / (r - l); m[5] = 2 / (t - b); m[10] = -2 / (f - n);
    m[12] = -(r + l) / (r - l); m[13] = -(t + b) / (t - b); m[14] = -(f + n) / (f - n);
    multiply(m);
  }

  public static void multiply(FloatBuffer b) {
    double[] m = new double[16];
    for (int i = 0; i < 16; i++) m[i] = b.get(b.position() + i);
    multiply(m);
  }

  public static void multiply(DoubleBuffer b) {
    double[] m = new double[16];
    for (int i = 0; i < 16; i++) m[i] = b.get(b.position() + i);
    multiply(m);
  }

  public static void get(int pname, FloatBuffer out) {
    double[] m = switch (pname) {
      case 0x0BA6 -> top(MODELVIEW);
      case 0x0BA7 -> top(PROJECTION);
      case 0x0BA8 -> stack(TEXTURE, state.activeTexture - 0x84C0).peek().clone();
      default -> null;
    };
    if (m != null) {
      for (int i = 0; i < 16; i++) out.put(out.position() + i, (float) m[i]);
      return;
    }
    if (pname == 0x0B00 /* CURRENT_COLOR */) for (int i = 0; i < 4; i++) out.put(out.position() + i, state.color[i]);
    if (pname == 0x0BC2 /* ALPHA_TEST_REF */) out.put(out.position(), state.alphaRef);
  }

  /** glGetInteger, for the state queries the cosmetic paths make (0 for anything else, as before). */
  public static int getInteger(int pname) {
    return switch (pname) {
      case 0x0BC1 -> state.alphaFunc; // ALPHA_TEST_FUNC
      case 0x0B54 -> state.shadeModel; // SHADE_MODEL
      case 0x0B46 -> state.frontFace; // FRONT_FACE
      case 0x80C9 -> state.blendSrc; // BLEND_SRC_RGB
      case 0x80C8 -> state.blendDst; // BLEND_DST_RGB
      case 0x80CB -> state.blendSrcAlpha; // BLEND_SRC_ALPHA
      case 0x80CA -> state.blendDstAlpha; // BLEND_DST_ALPHA
      case 0x8B8D -> program; // CURRENT_PROGRAM
      case 0x8894 -> arrayBuffer; // ARRAY_BUFFER_BINDING
      case 0x8895 -> elementBuffer; // ELEMENT_ARRAY_BUFFER_BINDING
      case 0x85B5 -> vertexArray; // VERTEX_ARRAY_BINDING
      case 0x0BA0 -> mode; // MATRIX_MODE
      case 0x84E0 -> state.activeTexture; // ACTIVE_TEXTURE
      case 0x84E1 -> clientActive; // CLIENT_ACTIVE_TEXTURE
      case 0x0B40 -> polygonMode; // POLYGON_MODE (both faces)
      case 0x0B30 -> compiling != null ? 0x1300 : 0; // LIST_MODE
      case 0x0B33 -> compiling != null ? 1 : 0; // LIST_INDEX
      case 0x8869 -> 16; // MAX_VERTEX_ATTRIBS
      case 0x8069 -> state.textures.getOrDefault(state.activeTexture, 0); // TEXTURE_BINDING_2D
      default -> 0;
    };
  }

  // State.

  public static void enable(int cap) {
    if (cap == 0x0DE1 /* TEXTURE_2D */ && state.activeTexture == 0x84C1) state.lightmapOn = true;
    else state.enabled.add(cap);
    changed();
  }

  public static void disable(int cap) {
    if (cap == 0x0DE1 && state.activeTexture == 0x84C1) state.lightmapOn = false;
    else state.enabled.remove(cap);
    changed();
  }

  public static boolean isEnabled(int cap) {
    switch (cap) {
      case 0x8074: return arrays.contains("vertex");
      case 0x8075: return arrays.contains("normal");
      case 0x8076: return arrays.contains("color");
      case 0x8078: return arrays.contains(clientActive == 0x84C1 ? "light" : "uv");
      default: break;
    }
    return cap == 0x0DE1 && state.activeTexture == 0x84C1 ? state.lightmapOn : state.enabled.contains(cap);
  }


  public static void pushAttrib(int mask) { pushed.push(new Pushed(mask, state.clone())); }

  /** glPopAttrib: brings back the groups the matching push named, as GL does; the rest stays. */
  public static void popAttrib() {
    Pushed p = pushed.pop();
    State from = p.state, to = state;
    int m = p.mask;
    boolean all = (m & 0xFFFFF) == 0xFFFFF;
    if (all || (m & 0x2000) != 0) { // GL_ENABLE_BIT: every capability, the texture units' GL_TEXTURE_2D included
      to.enabled.clear();
      to.enabled.addAll(from.enabled);
      to.lightmapOn = from.lightmapOn;
    }
    if (all || (m & 0x4000) != 0) { // GL_COLOR_BUFFER_BIT: alpha test, blending, colour mask
      restore(to, from, 0x0BC0, 0x0BE2);
      to.alphaFunc = from.alphaFunc; to.alphaRef = from.alphaRef;
      to.blendSrc = from.blendSrc; to.blendDst = from.blendDst; to.blendSrcAlpha = from.blendSrcAlpha; to.blendDstAlpha = from.blendDstAlpha;
      to.colorMask = from.colorMask.clone();
    }
    if (all || (m & 1) != 0) { // GL_CURRENT_BIT: colour, normal, texture coordinates (the lightmap's too)
      to.color = from.color.clone();
      to.lightmap = from.lightmap.clone();
    }
    if (all || (m & 0x100) != 0) { // GL_DEPTH_BUFFER_BIT
      restore(to, from, 0x0B71);
      to.depthFunc = from.depthFunc; to.depthMask = from.depthMask;
    }
    if (all || (m & 8) != 0) { // GL_POLYGON_BIT
      restore(to, from, 0x0B44, 0x8037);
      to.cullFace = from.cullFace; to.frontFace = from.frontFace;
    }
    if (all || (m & 0x40) != 0) { // GL_LIGHTING_BIT
      restore(to, from, 0x0B50, 0x0B57, 0x4000, 0x4001);
      to.shadeModel = from.shadeModel;
    }
    if (all || (m & 0x800) != 0) restore(to, from, 0x0B60); // GL_FOG_BIT
    if (all || (m & 0x200) != 0) restore(to, from, 0x0BA1); // GL_TRANSFORM_BIT: normalize
    changed();
  }

  private static void restore(State to, State from, int... caps) {
    for (int cap : caps) {
      if (from.enabled.contains(cap)) to.enabled.add(cap);
      else to.enabled.remove(cap);
    }
  }

  public static void blend(int src, int dst) { state.blendSrc = state.blendSrcAlpha = src; state.blendDst = state.blendDstAlpha = dst; changed(); }
  public static void blend(int src, int dst, int srcAlpha, int dstAlpha) {
    state.blendSrc = src; state.blendDst = dst; state.blendSrcAlpha = srcAlpha; state.blendDstAlpha = dstAlpha;
    changed();
  }
  public static void alpha(int func, float ref) { state.alphaFunc = func; state.alphaRef = ref; changed(); }
  public static void set(java.util.function.Consumer<State> change) { change.accept(state); changed(); }
  public static void texParameter(int pname, int value) {
    Integer bound = state.textures.get(state.activeTexture);
    if (bound == null) return;
    int[] p = textureParams.computeIfAbsent(bound, k -> new int[] {0x2702 /* NEAREST_MIPMAP_LINEAR */, 0x2601 /* LINEAR */, 0x2901, 0x2901});
    switch (pname) {
      case 0x2801 -> p[0] = value;
      case 0x2800 -> p[1] = value;
      case 0x2802 -> p[2] = value;
      case 0x2803 -> p[3] = value;
      default -> {}
    }
  }

  /**
   * An array or buffer draw of {@code count} vertices from {@code first}. Its colour and lightmap coordinates are the
   * vertices' when they carry them (null when they differ), else the current ones.
   */
  public static void drawArrays(int primitive, int first, int count) {
    boolean colored = arrays.contains("color") && colors != null, lit = arrays.contains("light") && lights != null;
    float[] color = colored ? uniform(colors, first, count) : null, light = lit ? uniform(lights, first, count) : null;
    // GL reads a list's arrays when it compiles them: at replay the arrays and buffers in effect are the compile's.
    Map<String, Object> compiled = compiling != null ? env() : null;
    Runnable draw = () -> {
      draws.add(new Draw(primitive, top(MODELVIEW), top(PROJECTION), state.clone(), List.of(), count, filter(),
          colored ? color : state.color.clone(), lit ? light : state.lightmap.clone()));
      Map<String, Object> e = env();
      if (compiled != null)
        for (String k : List.of("clientArrays", "genericArrays", "arrayBuffer", "vertexArray", "clientActiveTexture")) e.put(k, compiled.get(k));
      drawEnvs.add(e);
    };
    // A display list keeps the vertex data; the state is the replay's.
    if (compiling != null) compiling.add(draw);
    else draw.run();
  }

  private static int[] filter() {
    Integer bound = state.textures.get(0x84C0);
    int[] p = bound == null ? null : textureParams.get(bound);
    return p == null ? null : new int[] {p[0], p[1]};
  }
  public static void color(float r, float g, float b, float a) { state.color = new float[] {r, g, b, a}; changed(); }
  public static void texCoord(int unit, float s, float t) {
    if (unit == 0x84C1) state.lightmap = new float[] {s, t};
    else uv = new float[] {s, t};
  }
  public static void bindTexture(int target, int id) { state.textures.put(state.activeTexture, id); changed(); }
  public static int genTexture() { return nextTexture++; }

  /** A state as text, for reports. */
  public static String describe(State s) {
    return "enabled=" + s.enabled + " cull=" + Integer.toHexString(s.cullFace) + " front=" + Integer.toHexString(s.frontFace)
        + " depth=" + Integer.toHexString(s.depthFunc) + (s.depthMask ? " write" : " nowrite") + " blend=" + Integer.toHexString(s.blendSrc) + ","
        + Integer.toHexString(s.blendDst) + "," + Integer.toHexString(s.blendSrcAlpha) + "," + Integer.toHexString(s.blendDstAlpha) + " alpha="
        + Integer.toHexString(s.alphaFunc) + "@" + s.alphaRef + " shade=" + Integer.toHexString(s.shadeModel) + " color=" + Arrays.toString(s.color)
        + " lightmap=" + (s.lightmapOn ? "on" : "off") + Arrays.toString(s.lightmap) + " textures=" + s.textures
        + (s.colorMask[0] && s.colorMask[1] && s.colorMask[2] && s.colorMask[3] ? "" : " colorMask=" + Arrays.toString(s.colorMask));
  }

  // Drawing.

  public static void begin(int primitive) {
    if (compiling != null) { compiling.add(() -> begin(primitive)); return; }
    begun = primitive;
    vertices = new ArrayList<>();
  }

  public static void normal(float x, float y, float z) {
    if (compiling != null) { compiling.add(() -> normal(x, y, z)); return; }
    normal = new float[] {x, y, z};
  }

  public static void texCoord(float s, float t) {
    if (compiling != null) { compiling.add(() -> texCoord(s, t)); return; }
    uv = new float[] {s, t};
  }

  public static void vertex(float x, float y, float z) {
    if (compiling != null) { compiling.add(() -> vertex(x, y, z)); return; }
    if (begun < 0) throw new IllegalStateException("glVertex outside glBegin");
    vertices.add(new float[] {x, y, z, normal[0], normal[1], normal[2], uv[0], uv[1], state.color[0], state.color[1], state.color[2],
        state.color[3], state.lightmap[0], state.lightmap[1]});
  }

  public static void end() {
    if (compiling != null) { compiling.add(GlRecorder::end); return; }
    draws.add(new Draw(begun, top(MODELVIEW), top(PROJECTION), state.clone(), vertices, vertices.size(), filter(),
        uniform(vertices, 8, 4, state.color), uniform(vertices, 12, 2, state.lightmap)));
    drawEnvs.add(env());
    begun = -1;
  }

  public static int genLists(int n) {
    int first = nextList;
    nextList += n;
    return first;
  }

  public static void newList(int list) { compiling = new ArrayList<>(); lists.put(list, compiling); }
  public static void endList() { compiling = null; }

  public static void callList(int list) {
    for (Runnable r : lists.getOrDefault(list, List.of())) r.run();
  }
}
