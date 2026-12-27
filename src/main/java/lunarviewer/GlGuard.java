package lunarviewer;

import java.nio.FloatBuffer;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.render.platform.GLX;
import net.minecraft.client.render.platform.GlStateManager;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

/**
 * The GL state every cosmetic path draws in without setting it itself, made what the path assumes for the length of
 * the path and put back exactly after: no shader program, no vertex array or array buffer bound, texture unit 0 active,
 * the modelview matrix mode, filled polygons, counter-clockwise front faces, an identity texture matrix on unit 0, and
 * none of the client or generic arrays that a fixed-function draw would read enabled; and GL's modelview the one
 * GlStateManager's calls built ({@link #loadDeferredModelview}). Another mod (an instancing or
 * batching renderer) can leave any of these behind; Apple's driver happens to forgive some of them, NVIDIA, AMD and
 * Mesa honour them all, which turns a cosmetic into geometry drawn through someone else's program, buffer or texture.
 * lunarDiff's dirty-state comparison checks every path through this guard. Nested guards (a layer inside an emote
 * render) do nothing. Render thread only.
 *
 * <p>Cost: every glGet stalls a threaded driver (NVIDIA's), so what a pass's entry points inherit ({@link #pass}) is
 * read from GL on the pass's first run in a frame (in a GUI, and after the world, separately) and reused for the rest of it:
 * between one player's layers and the next nothing changes this state, as vanilla never does and another mod that
 * left it changed would break vanilla's own draws. The active unit comes from GlStateManager's cache. So the reads per
 * frame don't grow with the number of players, and with nothing left changed a guarded path makes no GL calls of its
 * own. What this gives up: a mod that leaves such state behind for some players only (after its own cosmetic, say)
 * isn't corrected for them. {@link GlAudit} reads again on every run and logs any entry point that inherits other
 * state than its pass did earlier in the frame.
 */
final class GlGuard {
  private GlGuard() {}

  /** What an entry point's paths inherit in the current frame. */
  private static final class Inherited {
    int frame = Integer.MIN_VALUE;
    int program, vertexArray, arrayBuffer, matrixMode, polygonMode, frontFace, clientUnit;
    /** Client arrays on: position, normal, colour, unit 0's and unit 1's coordinates. */
    boolean vertexArrayOn, normalArray, colorArray, uvArray, lightArray;
    /** Bit i: generic array {@link #ALIASED}[i] on. */
    int genericArrays;
    /** Whether unit 0's texture matrix isn't the identity, and what it is. */
    boolean textureMatrix;
    /** GL_NORMALIZE in GL itself (for {@link GlChanges}: other mods' entity previews turn it on behind GlStateManager). */
    boolean normalize;
    final FloatBuffer matrix = org.lwjgl.BufferUtils.createFloatBuffer(16);
    /** GL_POLYGON_MODE's front and back values (16 ints: LWJGL 2 checks for room for any glGet result). */
    final java.nio.IntBuffer polygonModes = org.lwjgl.BufferUtils.createIntBuffer(16);

    /** Reads it all from GL, leaving GL as it was. Expects texture unit 0 active (its texture matrix is unit 0's). */
    void read() {
      program = GL11.glGetInteger(0x8B8D);
      vertexArray = vertexArrays() ? GL11.glGetInteger(0x85B5) : 0;
      arrayBuffer = GL11.glGetInteger(0x8894);
      matrixMode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
      // GL_POLYGON_MODE returns two values (front, back): the single-int glGetInteger(int) overload would write
      // past LWJGL's one-int scratch on the native stack and corrupt memory, so read it into a buffer.
      polygonModes.clear();
      GL11.glGetInteger(GL11.GL_POLYGON_MODE, polygonModes);
      polygonMode = polygonModes.get(0);
      frontFace = GL11.glGetInteger(GL11.GL_FRONT_FACE);
      matrix.clear();
      GL11.glGetFloat(GL11.GL_TEXTURE_MATRIX, matrix);
      textureMatrix = !identity(matrix);
      clientUnit = GL11.glGetInteger(0x84E1);
      normalize = GL11.glIsEnabled(GL11.GL_NORMALIZE);
      vertexArrayOn = GL11.glIsEnabled(GL11.GL_VERTEX_ARRAY);
      normalArray = GL11.glIsEnabled(GL11.GL_NORMAL_ARRAY);
      colorArray = GL11.glIsEnabled(GL11.GL_COLOR_ARRAY);
      // Texture coordinate arrays are per client unit.
      if (clientUnit != GLX.GL_TEXTURE0) GLX.clientActiveTexture(GLX.GL_TEXTURE0);
      uvArray = GL11.glIsEnabled(GL11.GL_TEXTURE_COORD_ARRAY);
      GLX.clientActiveTexture(GLX.GL_TEXTURE1);
      lightArray = GL11.glIsEnabled(GL11.GL_TEXTURE_COORD_ARRAY);
      GLX.clientActiveTexture(clientUnit);
      genericArrays = 0;
      if (genericAttributes())
        for (int i = 0; i < ALIASED.length; i++) if (GL20.glGetVertexAttribi(ALIASED[i], 0x8622) != 0) genericArrays |= 1 << i;
    }

    /** What differs from {@code o}, or "" (for {@link GlAudit}). */
    String differences(Inherited o) {
      StringBuilder b = new StringBuilder();
      if (program != o.program) b.append("program ").append(o.program).append(" -> ").append(program).append(' ');
      if (vertexArray != o.vertexArray) b.append("vertexArray ").append(o.vertexArray).append(" -> ").append(vertexArray).append(' ');
      if (arrayBuffer != o.arrayBuffer) b.append("arrayBuffer ").append(o.arrayBuffer).append(" -> ").append(arrayBuffer).append(' ');
      if (matrixMode != o.matrixMode) b.append("matrixMode ").append(Integer.toHexString(o.matrixMode)).append(" -> ").append(Integer.toHexString(matrixMode)).append(' ');
      if (polygonMode != o.polygonMode) b.append("polygonMode ").append(Integer.toHexString(o.polygonMode)).append(" -> ").append(Integer.toHexString(polygonMode)).append(' ');
      if (frontFace != o.frontFace) b.append("frontFace ").append(Integer.toHexString(o.frontFace)).append(" -> ").append(Integer.toHexString(frontFace)).append(' ');
      if (normalize != o.normalize) b.append("normalize ").append(o.normalize).append(" -> ").append(normalize).append(' ');
      if (textureMatrix != o.textureMatrix) b.append("textureMatrix ").append(o.textureMatrix).append(" -> ").append(textureMatrix).append(' ');
      if (clientUnit != o.clientUnit) b.append("clientUnit ").append(o.clientUnit - GLX.GL_TEXTURE0).append(" -> ").append(clientUnit - GLX.GL_TEXTURE0).append(' ');
      if (vertexArrayOn != o.vertexArrayOn || normalArray != o.normalArray || colorArray != o.colorArray || uvArray != o.uvArray
          || lightArray != o.lightArray) b.append("client arrays ");
      if (genericArrays != o.genericArrays) b.append("generic arrays ");
      return b.toString().trim();
    }
  }

  /** Generic attributes NVIDIA aliases onto the fixed-function ones a draw reads: position, normal, colour, unit 0 and 1. */
  private static final int[] ALIASED = {0, 2, 3, 8, 9};

  /** Each entry point's inherited state, in the world and in a GUI. */
  private static final Map<String, Inherited> WORLD = new HashMap<>(), GUI = new HashMap<>();
  private static int depth;
  /** The outermost guard's: what it inherited, and the active unit (from GlStateManager's cache). */
  private static Inherited now;
  private static int unit;
  private static Boolean vertexArrays, shaders;

  /** Runs one cosmetic path inside the guard, audited when {@link GlAudit#on}. */
  static void run(String where, Runnable path) {
    if (GlAudit.on()) GlAudit.around(where, () -> guarded(where, path));
    else guarded(where, path);
  }

  /** {@link #run} for a path that returns whether it drew. */
  static boolean run(String where, java.util.function.BooleanSupplier path) {
    boolean[] out = new boolean[1];
    run(where, (Runnable) () -> out[0] = path.getAsBoolean());
    return out[0];
  }

  /** GL_NORMALIZE as the outermost running guard inherited it from GL. Inside a guard only. */
  static boolean normalize() {
    return now.normalize;
  }

  /** The frame ({@link Viewer#frames}) whose world is drawn: after it, the HUD and screens (other mods' previews). */
  private static int worldDone = -1;

  /**
   * The world is drawn (end of {@link Viewer#renderWorldLast}): what entry points inherit is read again for the rest of
   * the frame, where other mods draw players again in their own state (EvergreenHUD's and PolyCompose's previews, with
   * GL_NORMALIZE turned on behind GlStateManager's cache). Once more per frame, not per player.
   */
  static void worldDone() {
    worldDone = Viewer.frames();
  }

  /** Whether a guarded path is running (so the state above holds). */
  static boolean inside() {
    return depth > 0;
  }

  /** The front face a path starts from: counter-clockwise inside the guard (which sets it), else GL's. */
  static int frontFace() {
    return depth > 0 ? GL11.GL_CCW : GL11.glGetInteger(GL11.GL_FRONT_FACE);
  }

  /** Whether another program is bound: never inside the guard (which unbinds it), else asks GL. */
  static boolean programBound() {
    return depth == 0 && GL11.glGetInteger(0x8B8D) != 0;
  }

  /** Forgets what every entry point inherited, so the next run of each reads again (lunarDiff's runs are frames). */
  static void forget() {
    WORLD.clear();
    GUI.clear();
  }

  private static void guarded(String where, Runnable path) {
    if (depth++ == 0) {
      loadDeferredModelview();
      enter(where);
    }
    try {
      path.run();
    } finally {
      if (--depth == 0) exit();
    }
  }

  /**
   * Makes GL's modelview the one GlStateManager's calls have built. Argentum 1.3+ (OneClient), while it captures an
   * entity for instancing or batches nametags, keeps GlStateManager's modelview calls (push, pop, translate, rotate,
   * scale) in a matrix of its own and writes it to GL only before a draw it knows: a display list through
   * GlStateManager.callList, a modelview read through GlStateManager.getFloat, the Tessellator, a vanilla VBO. The
   * paths here draw their own buffers with glDrawArrays, so without this they draw in the matrix the entity render
   * started with, the camera's: cosmetics around the viewer instead of on the player. A call of display list 0 (which
   * doesn't exist, so GL ignores it, and makes no GL read) is such a draw: Argentum writes its matrix to GL, and passes
   * every later matrix call through to GL until the entity render ends. Without Argentum it does nothing.
   */
  private static void loadDeferredModelview() {
    GlStateManager.callList(0);
  }

  /** Whether the context has vertex array objects (GL 3.0, or Apple's legacy context's APPLE_vertex_array_object). */
  private static boolean vertexArrays() {
    if (vertexArrays == null) {
      String version = GL11.glGetString(GL11.GL_VERSION);
      String extensions = GL11.glGetString(GL11.GL_EXTENSIONS);
      vertexArrays = version != null && !version.isEmpty() && Character.isDigit(version.charAt(0)) && version.charAt(0) >= '3'
          || extensions != null && (extensions.contains("_vertex_array_object"));
    }
    return vertexArrays;
  }

  /** Whether generic attribute arrays exist to check (GL 2.0). */
  private static boolean genericAttributes() {
    if (shaders == null) {
      String version = GL11.glGetString(GL11.GL_VERSION);
      shaders = version != null && !version.isEmpty() && Character.isDigit(version.charAt(0)) && version.charAt(0) >= '2';
    }
    return shaders;
  }

  /**
   * The pass an entry point runs in; entry points in one pass share what they inherit. A player's layers (and the
   * emote render around them) run in one entity render, sprays and emote effects back to back after the world; the
   * others each have a pass of their own (Argentum, for one, can batch nametags and draw them later).
   */
  private static String pass(String where) {
    return switch (where) {
      case "gek layer", "cape layer", "legacy layer", "emote render" -> "player layers";
      case "sprays", "emote effects" -> "world last";
      default -> where;
    };
  }

  private static void enter(String where) {
    unit = GlCache.activeUnit();
    if (unit != 0) GlStateManager.activeTexture(GLX.GL_TEXTURE0);
    Inherited s = (Hooks.inGui() ? GUI : WORLD).computeIfAbsent(pass(where), k -> new Inherited());
    int frame = Viewer.frames() * 2 + (worldDone == Viewer.frames() ? 1 : 0);
    if (s.frame != frame) {
      s.frame = frame;
      s.read();
    } else if (GlAudit.on()) {
      Inherited fresh = new Inherited();
      fresh.read();
      GlAudit.report(where, "inherits other state than earlier this frame", fresh.differences(s));
    }
    now = s;
    if (s.program != 0) GLX.useProgram(0);
    if (s.vertexArray != 0) org.lwjgl.opengl.GL30.glBindVertexArray(0);
    if (s.arrayBuffer != 0) GLX.bindBuffer(GLX.GL_ARRAY_BUFFER, 0);
    if (s.matrixMode != GL11.GL_MODELVIEW) GlStateManager.matrixMode(GL11.GL_MODELVIEW);
    if (s.polygonMode != GL11.GL_FILL) GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_FILL);
    if (s.frontFace != GL11.GL_CCW) GL11.glFrontFace(GL11.GL_CCW);
    // Unit 0's texture matrix: reloaded rather than pushed (the texture stack may be only 2 deep, and paths push their own).
    if (s.textureMatrix) {
      GL11.glMatrixMode(GL11.GL_TEXTURE);
      GL11.glLoadIdentity();
      GL11.glMatrixMode(GL11.GL_MODELVIEW);
    }
    // Stray arrays: the paths' own array draws enable only position, unit 0 coordinates and normals (and set the
    // client unit they need), so the path runs with the inherited client unit.
    if (s.vertexArrayOn) GL11.glDisableClientState(GL11.GL_VERTEX_ARRAY);
    if (s.normalArray) GL11.glDisableClientState(GL11.GL_NORMAL_ARRAY);
    if (s.colorArray) GL11.glDisableClientState(GL11.GL_COLOR_ARRAY);
    if (s.uvArray || s.lightArray) {
      if (s.uvArray) clientArray(GLX.GL_TEXTURE0, false);
      if (s.lightArray) clientArray(GLX.GL_TEXTURE1, false);
      GLX.clientActiveTexture(s.clientUnit);
    }
    for (int i = 0; i < ALIASED.length; i++) if ((s.genericArrays & 1 << i) != 0) GL20.glDisableVertexAttribArray(ALIASED[i]);
  }

  private static void clientArray(int clientUnit, boolean on) {
    GLX.clientActiveTexture(clientUnit);
    if (on) GL11.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
    else GL11.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
  }

  private static boolean identity(FloatBuffer m) {
    for (int i = 0; i < 16; i++) if (m.get(i) != (i % 5 == 0 ? 1 : 0)) return false;
    return true;
  }

  private static void exit() {
    Inherited s = now;
    for (int i = 0; i < ALIASED.length; i++) if ((s.genericArrays & 1 << i) != 0) GL20.glEnableVertexAttribArray(ALIASED[i]);
    if (s.vertexArrayOn) GL11.glEnableClientState(GL11.GL_VERTEX_ARRAY);
    if (s.normalArray) GL11.glEnableClientState(GL11.GL_NORMAL_ARRAY);
    if (s.colorArray) GL11.glEnableClientState(GL11.GL_COLOR_ARRAY);
    if (s.uvArray) clientArray(GLX.GL_TEXTURE0, true);
    if (s.lightArray) clientArray(GLX.GL_TEXTURE1, true);
    // The paths' array draws switch to client unit 0.
    if (s.uvArray || s.lightArray || s.clientUnit != GLX.GL_TEXTURE0) GLX.clientActiveTexture(s.clientUnit);
    // Unit 0's texture matrix back, whichever unit the path left active (GlStateManager keeps the cache in step).
    GlStateManager.activeTexture(GLX.GL_TEXTURE0);
    if (s.textureMatrix) {
      GL11.glMatrixMode(GL11.GL_TEXTURE);
      s.matrix.rewind();
      GL11.glLoadMatrix(s.matrix);
      GL11.glMatrixMode(GL11.GL_MODELVIEW);
    }
    if (s.frontFace != GL11.GL_CCW) GL11.glFrontFace(s.frontFace);
    if (s.polygonMode != GL11.GL_FILL) GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, s.polygonMode);
    if (s.matrixMode != GL11.GL_MODELVIEW) GlStateManager.matrixMode(s.matrixMode);
    if (unit != 0) GlStateManager.activeTexture(GLX.GL_TEXTURE0 + unit);
    if (s.arrayBuffer != 0) GLX.bindBuffer(GLX.GL_ARRAY_BUFFER, s.arrayBuffer);
    if (s.vertexArray != 0) org.lwjgl.opengl.GL30.glBindVertexArray(s.vertexArray);
    if (s.program != 0) GLX.useProgram(s.program);
  }
}
