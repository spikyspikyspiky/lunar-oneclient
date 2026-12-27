package lunarviewer;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Argentum 1.3's modelview deferral ({@code dev.rdh.argentum.impl.render.matrix.DeferredModelView} and its
 * GlStateManager mixin), in the fake GL: while it captures an entity, GlStateManager's modelview calls (push, pop,
 * translate, rotate, scale, multiply) change a matrix of its own and never reach GL, until something loads it:
 * {@code GlStateManager.callList}, a modelview read through {@code GlStateManager.getFloat}, or a vanilla draw (its
 * BufferUploader and VertexBuffer). Loading pushes GL's modelview and multiplies the deferred matrix in; from then on
 * the calls reach GL as well. Raw GL calls load nothing, so a raw draw before a load gets the matrix the entity render
 * started with. The dirty-state fuzz turns it on ({@link #active}) for one run of a path. Render thread only.
 */
public final class ArgentumDeferral {
  /** The capture in progress, or null. */
  public static ArgentumDeferral active;

  private static final String STATE_MANAGER = "net.minecraft.client.render.platform.GlStateManager";
  private static final StackWalker WALKER = StackWalker.getInstance();

  private final Deque<double[]> matrices = new ArrayDeque<>();
  /** GlStateManager's matrix mode, as Argentum tracks it (raw glMatrixMode isn't seen). */
  private int matrixMode = GlRecorder.MODELVIEW;
  private int depth, loadDepth;
  private boolean loaded, lost, underflowed;

  public ArgentumDeferral() {
    matrices.push(GlRecorder.identity());
  }

  /** The class that called the fake GL method in progress. */
  private static String caller() {
    return WALKER.walk(s -> s.dropWhile(f -> !f.getClassName().startsWith("org.lwjgl.opengl."))
        .dropWhile(f -> f.getClassName().startsWith("org.lwjgl.opengl.")).findFirst().map(StackWalker.StackFrame::getClassName).orElse(""));
  }

  /** Whether the GL11 call in progress is GlStateManager's. */
  public static boolean fromStateManager() {
    return active != null && caller().equals(STATE_MANAGER);
  }

  // The fake GL11's hooks. Each returns true when it consumed the call (GL isn't changed).

  public static void matrixMode(int mode) {
    if (active != null && caller().equals(STATE_MANAGER)) active.matrixMode = mode;
  }

  public static boolean push() {
    return fromStateManager() && active.deferPush();
  }

  public static boolean pop() {
    return fromStateManager() && active.deferPop();
  }

  public static boolean loadIdentity() {
    if (!fromStateManager() || !active.tracks()) return false;
    active.lose();
    return false;
  }

  /** A translate, rotate, scale or multiply by {@code m} (null: a rotation about no axis, which changes nothing). */
  public static boolean multiply(double[] m) {
    if (!fromStateManager() || !active.tracks()) return false;
    if (m != null) active.matrices.push(GlRecorder.multiply(active.matrices.pop(), m));
    return !active.loaded;
  }

  /** Before GlStateManager.callList, or a modelview read through GlStateManager.getFloat. */
  public static void loadFromStateManager() {
    if (fromStateManager()) active.load();
  }

  /** Before a draw: vanilla's (its BufferUploader and VertexBuffer) load the matrix; the mod's raw draws don't. */
  public static void beforeDraw() {
    if (active == null) return;
    String c = caller();
    if (c.startsWith("net.minecraft.") && !c.equals(STATE_MANAGER)) active.load();
  }

  /** The entity render is over: GL's modelview as Argentum leaves it ({@code DeferredModelView.end}). */
  public static void end() {
    ArgentumDeferral d = active;
    active = null;
    if (d == null) return;
    boolean pop = d.loaded && !d.underflowed, moved = !d.lost && d.depth == 0 && !java.util.Arrays.equals(d.matrices.peek(), GlRecorder.identity());
    if (pop || moved) d.inModelview(() -> {
      if (pop) GlRecorder.pop();
      if (moved) GlRecorder.multiply(d.matrices.peek());
    });
  }

  private boolean tracks() {
    return !lost && matrixMode == GlRecorder.MODELVIEW;
  }

  private boolean deferPush() {
    if (!tracks()) return false;
    if (depth == 63) {
      lose();
      return false;
    }
    matrices.push(matrices.peek().clone());
    depth++;
    return !loaded;
  }

  private boolean deferPop() {
    if (!tracks()) return false;
    if (depth == 0) {
      underflowed = true;
      lose();
      return false;
    }
    matrices.pop();
    depth--;
    if (!loaded || depth >= loadDepth) return !loaded;
    loadDepth = depth;
    inModelview(() -> {
      GlRecorder.pop();
      pushLoaded();
    });
    return true;
  }

  private void load() {
    if (loaded) return;
    inModelview(this::pushLoaded);
    loaded = true;
    loadDepth = depth;
  }

  private void lose() {
    load();
    lost = true;
  }

  private void pushLoaded() {
    GlRecorder.push();
    GlRecorder.multiply(matrices.peek());
  }

  private void inModelview(Runnable action) {
    int mode = GlRecorder.matrixMode();
    if (mode != GlRecorder.MODELVIEW) GlRecorder.matrixMode(GlRecorder.MODELVIEW);
    action.run();
    if (mode != GlRecorder.MODELVIEW) GlRecorder.matrixMode(mode);
  }
}
