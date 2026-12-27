package lunarviewer;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import org.lwjgl.opengl.GL11;

/**
 * Maps the current GUI coordinates to framebuffer pixels (top-down) using the live GL matrices and
 * viewport. Works out Retina density, GUI scale and the Locker's own scaling in one place, so text
 * and icons can be rasterized at their real pixel size and snapped to whole pixels.
 */
final class PixelGrid {
  /** One GUI unit per pixel, for when there is no usable GL state. */
  static final PixelGrid IDENTITY = new PixelGrid(1, 0, 0);

  private static final FloatBuffer matrix = direct().asFloatBuffer();
  private static final IntBuffer viewport = direct().asIntBuffer();

  /** pixel = gui * scale + offset, per axis; scale is shared because GUI scaling is uniform. */
  private final double scale, offsetX, offsetY;

  private PixelGrid(double scale, double offsetX, double offsetY) {
    this.scale = scale;
    this.offsetX = offsetX;
    this.offsetY = offsetY;
  }

  /** The grid of the screen being drawn (see {@link #draw}), so text and icons don't each read GL state. */
  private static PixelGrid screen;
  private static boolean inScreen;
  /** The last screen grid's scale, for text measured outside a draw (input handling); 1 before any. */
  private static double lastScale = 1;

  /**
   * Runs one screen draw with its grid read once up front. Reading GL state stalls threaded drivers, and
   * a Locker frame draws hundreds of text runs. Code inside that changes the matrix must use
   * {@link #suspended}.
   */
  static void draw(Runnable body) {
    PixelGrid previous = screen;
    boolean was = inScreen;
    screen = read();
    if (screen != null) lastScale = screen.scale;
    inScreen = true;
    try { body.run(); } finally { screen = previous; inScreen = was; }
  }

  /**
   * Pixels per GUI unit for measuring text, matching what {@link LockerUi#text} draws with inside a screen draw (1 under
   * a suspended or skewed grid), without reading GL state.
   */
  static double textScale() {
    if (inScreen) return screen == null ? 1 : screen.scale;
    return lastScale;
  }

  /** Runs a draw under a non-GUI transform (a 3D preview) with no pixel grid. */
  static void suspended(Runnable body) {
    PixelGrid previous = screen;
    boolean was = inScreen;
    screen = null;
    inScreen = true;
    try { body.run(); } finally { screen = previous; inScreen = was; }
  }

  /** The current grid: the screen's when inside {@link #draw}, else read from GL. Null if it rotates or skews. */
  static PixelGrid current() {
    return inScreen ? screen : read();
  }

  /** Reads the current modelview, projection and viewport; null if they rotate or skew. */
  private static PixelGrid read() {
    float[] modelview = read(GL11.GL_MODELVIEW_MATRIX), projection = read(GL11.GL_PROJECTION_MATRIX);
    viewport.clear();
    GL11.glGetInteger(GL11.GL_VIEWPORT, viewport);
    return of(modelview, projection, viewport.get(2), viewport.get(3));
  }

  private static float[] read(int which) {
    matrix.clear();
    GL11.glGetFloat(which, matrix);
    float[] values = new float[16];
    matrix.get(values);
    return values;
  }

  /**
   * Builds the mapping from column-major GL matrices and the viewport size. Pixel y grows downward
   * like GUI y. Returns null for transforms that aren't a uniform scale plus translation.
   */
  static PixelGrid of(float[] m, float[] p, int viewportW, int viewportH) {
    if (m[1] != 0 || m[4] != 0 || p[1] != 0 || p[4] != 0 || p[3] != 0 || p[7] != 0) return null;
    double sx = p[0] * m[0] * viewportW / 2d, sy = -p[5] * m[5] * viewportH / 2d;
    if (sx <= 0 || Math.abs(sx - sy) > sx * 1e-3) return null;
    double ox = (p[0] * m[12] + p[12] + 1) / 2 * viewportW;
    double oy = (1 - (p[5] * m[13] + p[13])) / 2 * viewportH;
    return new PixelGrid(sx, ox, oy);
  }

  private static ByteBuffer direct() {
    return ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder());
  }

  /** Framebuffer pixels per GUI unit. */
  double scale() {
    return scale;
  }

  double toPixelX(double x) {
    return x * scale + offsetX;
  }

  double toPixelY(double y) {
    return y * scale + offsetY;
  }

  double toGuiX(double px) {
    return (px - offsetX) / scale;
  }

  double toGuiY(double py) {
    return (py - offsetY) / scale;
  }
}
