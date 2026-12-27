package lunarviewer;

import java.awt.*;
import java.awt.font.FontRenderContext;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.texture.DynamicTexture;
import net.minecraft.resource.Identifier;
import org.lwjgl.opengl.GL11;

/** Small shared Locker drawing primitives; coordinates use Minecraft GUI units. */
final class LockerUi {
  static final int BG = 0xff13141a,
      PANEL = 0xff1a1b21,
      CARD = 0xff22232c,
      HOVER = 0xff2f313b,
      TEXT = 0xffedeef3,
      MUTED = 0xffb1b3c0,
      ACCENT = 0xff8b78fa,
      GREEN = 0xff00ff65;
  /** Text top to baseline, as a fraction of the text size (unchanged from the 40 px atlas). */
  private static final double BASELINE = 0.85;
  private static final FontRenderContext FRC = new FontRenderContext(null, true, true);
  /**
   * The DM Sans faces Lunar's Locker uses. Its CSS asks for 400, 450, 500, 700 and 800; Ultralight's WebKit takes only
   * hundreds, so 450 falls back to the inherited 400 (Regular). The one italic run (jam lyrics) is 500 italic.
   */
  enum Weight {
    REGULAR("Regular"), MEDIUM("Medium"), BOLD("Bold"), EXTRA_BOLD("ExtraBold"), MEDIUM_ITALIC("MediumItalic");

    final String file;

    Weight(String file) {
      this.file = file;
    }

    static Weight of(boolean bold) {
      return bold ? BOLD : MEDIUM;
    }
  }

  private static final Font[] fonts = new Font[Weight.values().length];
  /** Whole-pixel advances per weight and pixel size (see {@link #advances}). */
  private static final Map<Integer, int[]> pixelAdvances = new HashMap<>();
  private static final Map<Integer, Glyphs> glyphs = new HashMap<>();
  private static final Map<String, Identifier> icons = new HashMap<>();
  private static Identifier roundMask;

  /**
   * GUI pixels per layout unit for the Locker and wheels at Minecraft scale factor {@code scaleFactor}. A unit is two
   * of Lunar's CSS pixels, and Lunar's browser draws a CSS pixel over {@code max(1, bAE / 2)} framebuffer pixels
   * ({@code ui.osr.b.aGg}). {@code bAE = (int) (scaleFactor * bAD)} with {@code bAD = 2 / max(1, (int) (scaleFactor /
   * dpi))}, the 2 doubled when {@code scaleFactor / dpi > 4} ({@code l.f.f}, with Lunar's default "Use Minecraft
   * Scale" AUTO). So the UI keeps its framebuffer size at every GUI scale up to 4 and doubles above; it depends on the
   * window size only through how much fits. {@code dpi} is Lunar's highDPIScale (on by default): the whole number of
   * framebuffer pixels per window point.
   */
  static double unitScale(int scaleFactor, int dpi) {
    int d = Math.max(1, dpi);
    float bad = (scaleFactor / (float) d > 4 ? 4f : 2f) / Math.max(1, (int) (scaleFactor / (float) d));
    int bae = (int) (scaleFactor * bad);
    double cssPixel = Math.max(1f, bae / 2f);  // framebuffer pixels per CSS pixel
    return 2 * cssPixel / scaleFactor;
  }

  /** {@link #unitScale(int, int)} for a screen {@code width} GUI pixels wide in the current window. */
  static double unitScale(int width) {
    Minecraft mc = Minecraft.getInstance();
    int scaleFactor = Math.max(1, Math.round(mc.width / (float) Math.max(1, width)));
    int dpi = 1;
    try {
      // Not in the compile-time LWJGL; OneClient's LWJGL 2.9.4 has it.
      dpi = (int) Math.floor(Math.max(1, (float) org.lwjgl.opengl.Display.class.getMethod("getPixelScaleFactor").invoke(null)));
    } catch (Throwable ignored) {
    }
    return unitScale(scaleFactor, dpi);
  }

  static boolean hit(int mx, int my, int x, int y, int w, int h) {
    return mx >= x && my >= y && mx < x + w && my < y + h;
  }

  /** {@link #hit(int, int, int, int, int, int)} for a box off the unit grid (a scrolled card). */
  static boolean hit(int mx, int my, double x, double y, double w, double h) {
    return mx >= x && my >= y && mx < x + w && my < y + h;
  }

  /** Turns on clipping to a box in the current GUI space (PixelGrid knows the real pixels); push GL_SCISSOR_BIT first. */
  static void scissor(double x, double y, double w, double h) {
    PixelGrid grid = PixelGrid.current();
    if (grid == null) return;
    GL11.glEnable(GL11.GL_SCISSOR_TEST);
    double x0 = grid.toPixelX(x), x1 = grid.toPixelX(x + w), y0 = grid.toPixelY(y), y1 = grid.toPixelY(y + h);
    int fh = net.minecraft.client.Minecraft.getInstance().height;
    GL11.glScissor((int) x0, (int) (fh - y1), (int) Math.max(0, x1 - x0), (int) Math.max(0, y1 - y0));
  }

  /** A whole-UI opacity multiplier, as CSS opacity on a container (the wheel's fade-in); 1 otherwise. */
  static float opacity = 1;

  static void color(int argb) {
    GL11.glColor4f(
        (argb >> 16 & 255) / 255f,
        (argb >> 8 & 255) / 255f,
        (argb & 255) / 255f,
        (argb >>> 24) / 255f * opacity);
  }

  /** CSS's cubic-bezier(x1, y1, x2, y2) timing function at time {@code x} in [0, 1]. */
  static double cubicBezier(double x1, double y1, double x2, double y2, double x) {
    double lo = 0, hi = 1;
    for (int i = 0; i < 30; i++) {
      double t = (lo + hi) / 2, bx = 3 * (1 - t) * (1 - t) * t * x1 + 3 * (1 - t) * t * t * x2 + t * t * t;
      if (bx < x) lo = t; else hi = t;
    }
    double t = (lo + hi) / 2;
    return 3 * (1 - t) * (1 - t) * t * y1 + 3 * (1 - t) * t * t * y2 + t * t * t;
  }

  static void rect(double x, double y, double w, double h, int color) {
    GL11.glDisable(GL11.GL_TEXTURE_2D);
    GL11.glEnable(GL11.GL_BLEND);
    GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
    color(color);
    GL11.glBegin(GL11.GL_QUADS);
    GL11.glVertex2d(x, y);
    GL11.glVertex2d(x, y + h);
    GL11.glVertex2d(x + w, y + h);
    GL11.glVertex2d(x + w, y);
    GL11.glEnd();
    GL11.glEnable(GL11.GL_TEXTURE_2D);
  }

  /** A filled quadrilateral through four corners in order. */
  /** A line of the given width with a round cap at its end (chain segments for a round-capped polyline). */
  static void segment(double x1, double y1, double x2, double y2, double width, int color) {
    double dx = x2 - x1, dy = y2 - y1, length = Math.sqrt(dx * dx + dy * dy);
    if (length > 1e-6) {
      double nx = -dy / length * width / 2, ny = dx / length * width / 2;
      polygon(x1 + nx, y1 + ny, x2 + nx, y2 + ny, x2 - nx, y2 - ny, x1 - nx, y1 - ny, color);
    }
    rounded(x2 - width / 2, y2 - width / 2, width, width, width / 2, color);
  }

  static void polygon(double x1, double y1, double x2, double y2, double x3, double y3, double x4, double y4, int color) {
    GL11.glDisable(GL11.GL_TEXTURE_2D);
    GL11.glEnable(GL11.GL_BLEND);
    GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
    color(color);
    GL11.glBegin(GL11.GL_QUADS);
    GL11.glVertex2d(x1, y1);
    GL11.glVertex2d(x2, y2);
    GL11.glVertex2d(x3, y3);
    GL11.glVertex2d(x4, y4);
    GL11.glEnd();
    GL11.glEnable(GL11.GL_TEXTURE_2D);
  }

  // Nine-slice an antialiased mask so corners stay smooth at every Minecraft GUI scale.
  static void rounded(double x, double y, double w, double h, double radius, int tint) {
    if (w <= 0 || h <= 0) return;
    if (roundMask == null) {
      BufferedImage mask = new BufferedImage(96, 96, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = mask.createGraphics();
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setColor(Color.WHITE);
      g.fillRoundRect(0, 0, 96, 96, 64, 64);
      g.dispose();
      roundMask =
          Minecraft.getInstance()
              .getTextureManager()
              .register("locker_corners", new DynamicTexture(mask));
    }
    radius = Math.min(radius, Math.min(w, h) / 2);
    bindSmooth(roundMask);
    color(tint);
    double[] xs = {x, x + radius, x + w - radius, x + w};
    double[] ys = {y, y + radius, y + h - radius, y + h};
    GL11.glBegin(GL11.GL_QUADS);
    for (int row = 0; row < 3; row++)
      for (int col = 0; col < 3; col++)
        quad(
            xs[col],
            ys[row],
            xs[col + 1],
            ys[row + 1],
            col / 3d,
            row / 3d,
            (col + 1) / 3d,
            (row + 1) / 3d);
    GL11.glEnd();
  }

  private static void bindSmooth(Identifier texture) {
    Minecraft.getInstance().getTextureManager().bind(texture);
    GL11.glEnable(GL11.GL_TEXTURE_2D);
    GL11.glEnable(GL11.GL_BLEND);
    GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
  }

  private static void quad(
      double x, double y, double right, double bottom, double u, double v, double u1, double v1) {
    GL11.glTexCoord2d(u, v);
    GL11.glVertex2d(x, y);
    GL11.glTexCoord2d(u, v1);
    GL11.glVertex2d(x, bottom);
    GL11.glTexCoord2d(u1, v1);
    GL11.glVertex2d(right, bottom);
    GL11.glTexCoord2d(u1, v);
    GL11.glVertex2d(right, y);
  }

  /**
   * Draws a Locker icon. The PNG is resampled once per on-screen pixel size and drawn 1:1 on the
   * framebuffer's pixel grid, so it stays sharp on Retina and at every GUI scale.
   */
  static void icon(String name, double x, double y, double size, int tint) {
    PixelGrid grid = PixelGrid.current();
    int px = grid == null ? 0 : (int) Math.round(size * grid.scale());
    Identifier texture = px > 0 && px <= 256 ? iconTexture(name, px) : null;
    if (texture == null) {
      bindSmooth(new Identifier("lunarviewer:locker/" + name + ".png"));
      color(tint);
      GL11.glBegin(GL11.GL_QUADS);
      quad(x, y, x + size, y + size, 0, 0, 1, 1);
      GL11.glEnd();
      return;
    }
    bindSmooth(texture);
    color(tint);
    double left = Math.round(grid.toPixelX(x)), top = Math.round(grid.toPixelY(y));
    GL11.glBegin(GL11.GL_QUADS);
    quad(
        grid.toGuiX(left),
        grid.toGuiY(top),
        grid.toGuiX(left + px),
        grid.toGuiY(top + px),
        0,
        0,
        1,
        1);
    GL11.glEnd();
  }

  private static Identifier iconTexture(String name, int px) {
    String key = name + "@" + px;
    if (icons.containsKey(key)) return icons.get(key);
    if (icons.size() >= 128) {
      for (Identifier old : icons.values())
        if (old != null) Minecraft.getInstance().getTextureManager().close(old);
      icons.clear();
    }
    Identifier location = null;
    try (InputStream in =
        LockerUi.class.getResourceAsStream("/assets/lunarviewer/locker/" + name + ".png")) {
      if (in != null)
        location =
            Minecraft.getInstance()
                .getTextureManager()
                .register(
                    "locker_icon_" + name, new DynamicTexture(resample(ImageIO.read(in), px)));
    } catch (Exception e) {
      location = null;
    }
    icons.put(key, location);
    return location;
  }

  /** Square resample with premultiplied alpha: halving steps, then one final interpolated pass. */
  static BufferedImage resample(BufferedImage source, int px) {
    BufferedImage current =
        new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB_PRE);
    Graphics2D copy = current.createGraphics();
    copy.drawImage(source, 0, 0, null);
    copy.dispose();
    while (current.getWidth() != px || current.getHeight() != px) {
      int w = current.getWidth() / 2 >= px ? current.getWidth() / 2 : px;
      int h = current.getHeight() / 2 >= px ? current.getHeight() / 2 : px;
      BufferedImage next = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB_PRE);
      Graphics2D g = next.createGraphics();
      g.setRenderingHint(
          RenderingHints.KEY_INTERPOLATION,
          w > current.getWidth()
              ? RenderingHints.VALUE_INTERPOLATION_BICUBIC
              : RenderingHints.VALUE_INTERPOLATION_BILINEAR);
      g.drawImage(current, 0, 0, w, h, null);
      g.dispose();
      current = next;
    }
    return current;
  }

  /** DM Sans at one weight and one pixel size: a 16x14 grid of equal cells for chars 32 to 255. */
  private static final class Glyphs {
    final Identifier atlas;
    final int cellW, cellH, originX, originY;

    Glyphs(Identifier atlas, int cellW, int cellH, int originX, int originY) {
      this.atlas = atlas;
      this.cellW = cellW;
      this.cellH = cellH;
      this.originX = originX;
      this.originY = originY;
    }
  }

  private static Font baseFont(Weight weight) {
    int w = weight.ordinal();
    if (fonts[w] != null) return fonts[w];
    try (InputStream in = LockerUi.class.getResourceAsStream("/assets/lunarviewer/fonts/DMSans-" + weight.file + ".ttf")) {
      fonts[w] = Font.createFont(Font.TRUETYPE_FONT, in);
    } catch (Exception e) {
      fonts[w] = new Font("SansSerif", weight == Weight.BOLD || weight == Weight.EXTRA_BOLD ? Font.BOLD : Font.PLAIN, 1);
    }
    return fonts[w];
  }

  /**
   * Each glyph's advance at {@code px}, rounded to a whole pixel: Ultralight lays text out with hinted advances (seen:
   * Lunar's 14 px "Bunny Hat (White)" is exactly the sum of DM Sans Medium's rounded advances, 122 px).
   */
  private static int[] advances(Weight weight, int px) {
    return pixelAdvances.computeIfAbsent(weight.ordinal() << 16 | px, key -> {
      Font font = baseFont(weight).deriveFont((float) px);
      int[] advance = new int[224];
      for (int i = 0; i < 224; i++) advance[i] = (int) Math.round(font.getStringBounds(String.valueOf(cell(i)), FRC).getWidth());
      return advance;
    });
  }

  /** The atlas pixel size for text {@code size} GUI units tall at {@code scale} pixels per unit. */
  private static int pixelSize(double size, double scale) {
    return (int) Math.round(Math.max(4, Math.min(160, size * scale)));
  }

  /**
   * Lunar's UI is drawn by Ultralight, which Lunar leaves at its default font gamma of 1.8 ({@code ui.osr.browser.c}
   * sets none). For light text on a dark background its glyph shader's gamma preblend comes to
   * {@code coverage^(1/1.8)}; Java2D's coverage is linear, so the atlas alpha is remapped. (Ultralight's hinting
   * can't be reproduced in Java2D.)
   */
  static final int[] GAMMA = new int[256];

  static {
    for (int a = 0; a < 256; a++) GAMMA[a] = (int) Math.round(255 * Math.pow(a / 255.0, 1 / 1.8));
  }

  /** Rasterizes (once) the glyph atlas for this weight at an exact pixel size. */
  private static Glyphs glyphs(Weight weight, int px) {
    int key = weight.ordinal() << 16 | px;
    Glyphs cached = glyphs.get(key);
    if (cached != null) return cached;
    if (glyphs.size() >= 48) {
      for (Glyphs old : glyphs.values())
        Minecraft.getInstance().getTextureManager().close(old.atlas);
      glyphs.clear();
    }
    Font font = baseFont(weight).deriveFont((float) px);
    double left = 0, right = 0, top = 0, bottom = 0;
    for (int i = 0; i < 224; i++) {
      Rectangle2D b = font.createGlyphVector(FRC, String.valueOf(cell(i))).getVisualBounds();
      left = Math.min(left, b.getMinX());
      right = Math.max(right, b.getMaxX());
      top = Math.min(top, b.getMinY());
      bottom = Math.max(bottom, b.getMaxY());
    }
    int pad = 2;
    int originX = pad + (int) Math.ceil(-left), originY = pad + (int) Math.ceil(-top);
    int cellW = originX + (int) Math.ceil(right) + pad;
    int cellH = originY + (int) Math.ceil(bottom) + pad;
    BufferedImage image = new BufferedImage(cellW * 16, cellH * 14, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = image.createGraphics();
    g.setFont(font);
    g.setRenderingHint(
        RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    g.setRenderingHint(
        RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    g.setColor(Color.WHITE);
    for (int i = 0; i < 224; i++)
      g.drawString(String.valueOf(cell(i)), (i % 16) * cellW + originX, (i / 16) * cellH + originY);
    g.dispose();
    int[] pixels = image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    for (int i = 0; i < pixels.length; i++) pixels[i] = GAMMA[pixels[i] >>> 24] << 24 | pixels[i] & 0xFFFFFF;
    image.setRGB(0, 0, image.getWidth(), image.getHeight(), pixels, 0, image.getWidth());
    Glyphs result =
        new Glyphs(
            Minecraft.getInstance()
                .getTextureManager()
                .register("locker_font_" + weight.ordinal() + "_" + px, new DynamicTexture(image)),
            cellW,
            cellH,
            originX,
            originY);
    glyphs.put(key, result);
    return result;
  }

  static double width(String text, double size) {
    return width(text, size, false);
  }

  static double width(String text, double size, boolean bold) {
    return width(text, size, Weight.of(bold));
  }

  /** Text width in GUI units, as {@link #text} lays it out at the current screen's pixel size. */
  static double width(String text, double size, Weight weight) {
    double scale = PixelGrid.textScale();
    int px = pixelSize(size, scale);
    int[] advance = advances(weight, px);
    double pixels = 0, tofu = 0;
    for (char c : css(text).toCharArray())
      if (c < 32) tofu += TOFU_ADVANCE * size;
      else pixels += advance[glyph(c)];
    return pixels * (size * scale / px) / scale + tofu;
  }

  /**
   * Text as Lunar's HTML lays it out ({@code white-space: normal}): runs of spaces, tabs and line breaks become one
   * space and the ends are trimmed. Other control characters stay, drawn as the browser's missing-glyph box.
   */
  static String css(String text) {
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c == '\n' || c == '\r' || c == '\t' || c == '\f' || c == ' ' && (i == 0 || i == text.length() - 1 || text.charAt(i + 1) == ' '))
        return text.replaceAll("[ \\t\\n\\r\\f]+", " ").replaceAll("^ | $", "");
    }
    return text;
  }

  /** Chromium's missing-glyph box for control characters (measured at 16 px): 0.55 em advance, 0.4 em wide. */
  private static final double TOFU_ADVANCE = .55, TOFU_W = .4;

  /**
   * The character in atlas cell {@code i}: Latin-1 from 32 to 255, except that the C1 control slots 0x80 to 0x9F hold
   * Windows-1252's punctuation there (curly quotes, dashes, the ellipsis), which Lunar's strings use.
   */
  private static final String C1 = new String(new byte[] {
      (byte) 0x80, (byte) 0x81, (byte) 0x82, (byte) 0x83, (byte) 0x84, (byte) 0x85, (byte) 0x86, (byte) 0x87,
      (byte) 0x88, (byte) 0x89, (byte) 0x8a, (byte) 0x8b, (byte) 0x8c, (byte) 0x8d, (byte) 0x8e, (byte) 0x8f,
      (byte) 0x90, (byte) 0x91, (byte) 0x92, (byte) 0x93, (byte) 0x94, (byte) 0x95, (byte) 0x96, (byte) 0x97,
      (byte) 0x98, (byte) 0x99, (byte) 0x9a, (byte) 0x9b, (byte) 0x9c, (byte) 0x9d, (byte) 0x9e, (byte) 0x9f},
      java.nio.charset.Charset.forName("windows-1252"));

  private static char cell(int i) {
    int c = i + 32;
    return c >= 0x80 && c < 0xa0 ? C1.charAt(c - 0x80) : (char) c;
  }

  private static int glyph(char c) {
    if (c >= 32 && c < 256 && (c < 0x80 || c >= 0xa0)) return c - 32;
    int slot = c >= 0x100 ? C1.indexOf(c) : -1;
    return slot >= 0 ? 0x80 + slot - 32 : '?' - 32;
  }

  static void text(String text, double x, double y, double size, int tint) {
    text(text, x, y, size, tint, false);
  }

  /**
   * Draws text with its top at {@code y}. Glyphs come from an atlas rasterized at the text's real
   * on-screen pixel size, and each glyph origin is snapped to a whole framebuffer pixel, so each
   * texel covers exactly one pixel. Pen advances are each glyph's advance rounded to a whole pixel at that size
   * (Ultralight's hinted advances), so widths match {@link #width} inside a screen draw.
   */
  static void text(String text, double x, double y, double size, int tint, boolean bold) {
    text(text, x, y, size, tint, Weight.of(bold));
  }

  static void text(String text, double x, double y, double size, int tint, Weight weight) {
    baseFont(weight);
    PixelGrid grid = PixelGrid.current();
    if (grid == null) grid = PixelGrid.IDENTITY;
    double scale = size * grid.scale();
    int px = pixelSize(size, grid.scale());
    Glyphs glyphs = glyphs(weight, px);
    int[] advance = advances(weight, px);
    bindSmooth(glyphs.atlas);
    color(tint);
    // 1 unless the size was clamped; then glyphs stretch to keep the layout size.
    double stretch = scale / px;
    double atlasW = glyphs.cellW * 16d, atlasH = glyphs.cellH * 14d;
    double top = Math.round(grid.toPixelY(y + size * BASELINE)) - glyphs.originY * stretch;
    java.util.List<Double> tofus = null;
    GL11.glBegin(GL11.GL_QUADS);
    for (char ch : css(text).toCharArray()) {
      if (ch < 32) {
        if (tofus == null) tofus = new java.util.ArrayList<>();
        tofus.add(x);
        x += TOFU_ADVANCE * size;
        continue;
      }
      int i = glyph(ch);
      double left = Math.round(grid.toPixelX(x)) - glyphs.originX * stretch;
      double u = (i % 16) * glyphs.cellW / atlasW, v = (i / 16) * glyphs.cellH / atlasH;
      quad(
          grid.toGuiX(left),
          grid.toGuiY(top),
          grid.toGuiX(left + glyphs.cellW * stretch),
          grid.toGuiY(top + glyphs.cellH * stretch),
          u,
          v,
          u + glyphs.cellW / atlasW,
          v + glyphs.cellH / atlasH);
      x += advance[i] * stretch / grid.scale();
    }
    GL11.glEnd();
    if (tofus != null) {
      double line = size / 16, base = y + size * BASELINE, capTop = base - .72 * size, w = TOFU_W * size;
      for (double tx : tofus) {
        rect(tx, capTop, w, line, tint);
        rect(tx, base - line, w, line, tint);
        rect(tx, capTop, line, base - capTop, tint);
        rect(tx + w - line, capTop, line, base - capTop, tint);
      }
    }
  }

  static void centeredBold(String text, double x, double y, double size, int color) {
    text(text, x - width(text, size, true) / 2, y, size, color, true);
  }

  static void centered(String text, double x, double y, double size, int color) {
    centered(text, x, y, size, color, Weight.MEDIUM);
  }

  static void centered(String text, double x, double y, double size, int color, Weight weight) {
    text(text, x - width(text, size, weight) / 2, y, size, color, weight);
  }

  /** Breaks {@code text} into at most {@code lines} lines of {@code max} width; the last one is trimmed with "...". */
  static java.util.List<String> wrap(String text, double max, double size, boolean bold, int lines) {
    return wrap(text, max, size, Weight.of(bold), lines);
  }

  static java.util.List<String> wrap(String text, double max, double size, Weight weight, int lines) {
    java.util.List<String> result = new java.util.ArrayList<>();
    String rest = text.trim();
    while (!rest.isEmpty() && result.size() < lines - 1 && width(rest, size, weight) > max) {
      int cut = rest.length();
      while (cut > 1 && width(rest.substring(0, cut), size, weight) > max) cut--;
      int space = rest.lastIndexOf(' ', cut);
      if (space > 0) cut = space;
      result.add(rest.substring(0, cut).trim());
      rest = rest.substring(cut).trim();
    }
    if (!rest.isEmpty() || result.isEmpty()) {
      String last = rest;
      if (width(last, size, weight) > max) {
        while (last.length() > 0 && width(last + "...", size, weight) > max) last = last.substring(0, last.length() - 1);
        last += "...";
      }
      result.add(last);
    }
    return result;
  }

  /** CSS's normal wrapping: whole words per line, a word longer than the line left whole (it overflows). */
  static java.util.List<String> wrapWords(String text, double max, double size, boolean bold) {
    return wrapWords(text, max, size, Weight.of(bold));
  }

  static java.util.List<String> wrapWords(String text, double max, double size, Weight weight) {
    java.util.List<String> lines = new java.util.ArrayList<>();
    String line = "";
    for (String word : text.trim().split(" +")) {
      String next = line.isEmpty() ? word : line + " " + word;
      if (!line.isEmpty() && width(next, size, weight) > max) {
        lines.add(line);
        line = word;
      } else line = next;
    }
    lines.add(line);
    return lines;
  }

  static String trim(String text, double max, double size) {
    return trim(text, max, size, Weight.MEDIUM);
  }

  static String trim(String text, double max, double size, Weight weight) {
    if (width(text, size, weight) <= max) return text;
    while (text.length() > 0 && width(text + "...", size, weight) > max)
      text = text.substring(0, text.length() - 1);
    return text + "...";
  }

  static void button(String label, int x, int y, int w, int h, boolean selected, int mx, int my) {
    rounded(x, y, w, h, 5, selected ? ACCENT : hit(mx, my, x, y, w, h) ? HOVER : CARD);
    centered(label, x + w / 2d, y + (h - 10) / 2d, 10, TEXT);
  }

  /** A skin's face (with its hat layer), {@code size} square: Lunar's head icon. */
  static void face(net.minecraft.resource.Identifier skin, double x, double y, double size) {
    if (skin == null) return;
    Minecraft.getInstance().getTextureManager().bind(skin);
    GL11.glEnable(GL11.GL_TEXTURE_2D);
    GL11.glEnable(GL11.GL_BLEND);
    GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
    color(0xffffffff);
    GL11.glBegin(GL11.GL_QUADS);
    quad(x, y, x + size, y + size, 8 / 64d, 8 / 64d, 16 / 64d, 16 / 64d);
    quad(x, y, x + size, y + size, 40 / 64d, 8 / 64d, 48 / 64d, 16 / 64d);
    GL11.glEnd();
  }

  static void texture(
      net.minecraft.resource.Identifier texture,
      double x,
      double y,
      double w,
      double h,
      double v,
      double vh) {
    texture(texture, x, y, w, h, v, vh, 0xffffffff);
  }

  /** {@link #texture} multiplied by {@code tint} (CSS brightness below 100% is a grey tint). */
  static void texture(net.minecraft.resource.Identifier texture, double x, double y, double w, double h, double v, double vh, int tint) {
    Minecraft.getInstance().getTextureManager().bind(texture);
    GL11.glEnable(GL11.GL_TEXTURE_2D);
    GL11.glEnable(GL11.GL_BLEND);
    GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
    color(tint);
    GL11.glBegin(GL11.GL_QUADS);
    GL11.glTexCoord2d(0, v);
    GL11.glVertex2d(x, y);
    GL11.glTexCoord2d(0, v + vh);
    GL11.glVertex2d(x, y + h);
    GL11.glTexCoord2d(1, v + vh);
    GL11.glVertex2d(x + w, y + h);
    GL11.glTexCoord2d(1, v);
    GL11.glVertex2d(x + w, y);
    GL11.glEnd();
  }

  /**
   * An image of the given aspect (width / height) filling (x, y, w, h) like CSS {@code background-size: cover}, at
   * background-position (posX, posY) in 0..1; drawn smoothly.
   */
  static void cover(Identifier texture, double x, double y, double w, double h, double aspect, double posX, double posY) {
    bindSmooth(texture);
    // The visible part of the image, in texture coordinates.
    double uw = Math.min(1, w / h / aspect), vh = Math.min(1, h / w * aspect);
    double u = (1 - uw) * posX, v = (1 - vh) * posY;
    color(0xffffffff);
    GL11.glBegin(GL11.GL_QUADS);
    GL11.glTexCoord2d(u, v);
    GL11.glVertex2d(x, y);
    GL11.glTexCoord2d(u, v + vh);
    GL11.glVertex2d(x, y + h);
    GL11.glTexCoord2d(u + uw, v + vh);
    GL11.glVertex2d(x + w, y + h);
    GL11.glTexCoord2d(u + uw, v);
    GL11.glVertex2d(x + w, y);
    GL11.glEnd();
  }

  /**
   * JavaScript's {@code localeCompare} as Lunar's UI runs it (ICU's root collation) for the names people give
   * outfits: control characters first, then ICU's punctuation and symbol order, digits, then letters ignoring case
   * (lower case first on a tie). Other characters fall back to their code points after letters.
   */
  static final java.util.Comparator<String> LOCALE_COMPARE = (a, b) -> {
    int tie = 0;
    for (int i = 0; i < Math.min(a.length(), b.length()); i++) {
      char x = a.charAt(i), y = b.charAt(i);
      int rx = collationRank(x), ry = collationRank(y);
      if (rx != ry) return Integer.compare(rx, ry);
      if (tie == 0 && x != y) tie = Character.isLowerCase(x) ? -1 : 1;
    }
    return a.length() != b.length() ? Integer.compare(a.length(), b.length()) : tie;
  };

  /** ICU root's ASCII punctuation and symbols, in collation order (after control characters and spaces). */
  private static final String SYMBOL_ORDER = "\t\n\u000b\f\r _-,;:!?.'\"()[]{}@*/\\&#%`^+<=>|~$";

  private static int collationRank(char c) {
    if (c < 9 || c > 13 && c < 32) return c;  // control characters, lowest
    int symbol = SYMBOL_ORDER.indexOf(c);
    if (symbol >= 0) return 100 + symbol;
    if (c >= '0' && c <= '9') return 200 + c - '0';
    if (c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z') return 300 + Character.toLowerCase(c) - 'a';
    return 400 + c;
  }

  private static long lastClick;

  /**
   * Lunar's UI click ({@code l.f.f.aWX}): vanilla's button sound (1.8's {@code gui.button.press}) at 0.25, not
   * positional, at most once per 50 ms. Lunar Sounds Volume doesn't scale it; that setting is only for Lunar's own
   * sound files, which the mod doesn't play.
   */
  static void click() {
    long now = System.currentTimeMillis();
    if (now - lastClick <= 50) return;
    lastClick = now;
    Minecraft.getInstance().getSoundManager().play(
        net.minecraft.client.sound.instance.SimpleSoundInstance.of(new Identifier("gui.button.press"), 1));
  }

  static int wheelSlot(double dx, double dy, double inner, double outer) {
    double r = Math.hypot(dx, dy);
    if (r < inner || r > outer) return 0;
    double angle = Math.atan2(dy, dx) + Math.PI / 2 + Math.PI / 8;
    return Math.floorMod((int) Math.floor(angle / (Math.PI / 4)), 8) + 1;
  }
}
