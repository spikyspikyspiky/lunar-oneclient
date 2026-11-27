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
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;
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
  private static final Font[] fonts = new Font[2];
  private static final double[][] advances = new double[2][224];
  private static final Map<Integer, Glyphs> glyphs = new HashMap<>();
  private static final Map<String, ResourceLocation> icons = new HashMap<>();
  private static ResourceLocation roundMask;

  static boolean hit(int mx, int my, int x, int y, int w, int h) {
    return mx >= x && my >= y && mx < x + w && my < y + h;
  }

  static void color(int argb) {
    GL11.glColor4f(
        (argb >> 16 & 255) / 255f,
        (argb >> 8 & 255) / 255f,
        (argb & 255) / 255f,
        (argb >>> 24) / 255f);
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
          Minecraft.getMinecraft()
              .getTextureManager()
              .getDynamicTextureLocation("locker_corners", new DynamicTexture(mask));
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

  private static void bindSmooth(ResourceLocation texture) {
    Minecraft.getMinecraft().getTextureManager().bindTexture(texture);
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
    ResourceLocation texture = px > 0 && px <= 256 ? iconTexture(name, px) : null;
    if (texture == null) {
      bindSmooth(new ResourceLocation("lunarviewer:locker/" + name + ".png"));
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

  private static ResourceLocation iconTexture(String name, int px) {
    String key = name + "@" + px;
    if (icons.containsKey(key)) return icons.get(key);
    if (icons.size() >= 128) {
      for (ResourceLocation old : icons.values())
        if (old != null) Minecraft.getMinecraft().getTextureManager().deleteTexture(old);
      icons.clear();
    }
    ResourceLocation location = null;
    try (InputStream in =
        LockerUi.class.getResourceAsStream("/assets/lunarviewer/locker/" + name + ".png")) {
      if (in != null)
        location =
            Minecraft.getMinecraft()
                .getTextureManager()
                .getDynamicTextureLocation(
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
    final ResourceLocation atlas;
    final int cellW, cellH, originX, originY;

    Glyphs(ResourceLocation atlas, int cellW, int cellH, int originX, int originY) {
      this.atlas = atlas;
      this.cellW = cellW;
      this.cellH = cellH;
      this.originX = originX;
      this.originY = originY;
    }
  }

  private static Font baseFont(int weight) {
    if (fonts[weight] != null) return fonts[weight];
    try (InputStream in =
        LockerUi.class.getResourceAsStream(
            "/assets/lunarviewer/fonts/DMSans-" + (weight == 1 ? "Bold" : "Medium") + ".ttf")) {
      fonts[weight] = Font.createFont(Font.TRUETYPE_FONT, in);
    } catch (Exception e) {
      fonts[weight] = new Font("SansSerif", weight == 1 ? Font.BOLD : Font.PLAIN, 1);
    }
    // Layout keeps the original 40 px advances, so text sizes and positions match the old renderer.
    Font layout = fonts[weight].deriveFont(40f);
    for (int i = 0; i < 224; i++)
      advances[weight][i] = layout.getStringBounds(String.valueOf((char) (i + 32)), FRC).getWidth();
    return fonts[weight];
  }

  /** Rasterizes (once) the glyph atlas for this weight at an exact pixel size. */
  private static Glyphs glyphs(int weight, int px) {
    int key = weight << 16 | px;
    Glyphs cached = glyphs.get(key);
    if (cached != null) return cached;
    if (glyphs.size() >= 48) {
      for (Glyphs old : glyphs.values())
        Minecraft.getMinecraft().getTextureManager().deleteTexture(old.atlas);
      glyphs.clear();
    }
    Font font = baseFont(weight).deriveFont((float) px);
    double left = 0, right = 0, top = 0, bottom = 0;
    for (int i = 0; i < 224; i++) {
      Rectangle2D b = font.createGlyphVector(FRC, String.valueOf((char) (i + 32))).getVisualBounds();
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
      g.drawString(
          String.valueOf((char) (i + 32)), (i % 16) * cellW + originX, (i / 16) * cellH + originY);
    g.dispose();
    Glyphs result =
        new Glyphs(
            Minecraft.getMinecraft()
                .getTextureManager()
                .getDynamicTextureLocation("locker_font_" + weight + "_" + px, new DynamicTexture(image)),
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
    int weight = bold ? 1 : 0;
    baseFont(weight);
    double w = 0;
    for (char c : text.toCharArray()) w += advances[weight][glyph(c)];
    return w * size / 40;
  }

  private static int glyph(char c) {
    return c >= 32 && c < 256 ? c - 32 : '?' - 32;
  }

  static void text(String text, double x, double y, double size, int tint) {
    text(text, x, y, size, tint, false);
  }

  /**
   * Draws text with its top at {@code y}. Glyphs come from an atlas rasterized at the text's real
   * on-screen pixel size, and each glyph origin is snapped to a whole framebuffer pixel, so each
   * texel covers exactly one pixel. Pen advances use the 40 px layout metrics, so widths match
   * {@link #width}.
   */
  static void text(String text, double x, double y, double size, int tint, boolean bold) {
    int weight = bold ? 1 : 0;
    baseFont(weight);
    PixelGrid grid = PixelGrid.current();
    if (grid == null) grid = PixelGrid.IDENTITY;
    double scale = size * grid.scale();
    int px = (int) Math.round(Math.max(4, Math.min(160, scale)));
    Glyphs glyphs = glyphs(weight, px);
    bindSmooth(glyphs.atlas);
    color(tint);
    // 1 unless the size was clamped; then glyphs stretch to keep the layout size.
    double stretch = scale / px;
    double atlasW = glyphs.cellW * 16d, atlasH = glyphs.cellH * 14d;
    double top = Math.round(grid.toPixelY(y + size * BASELINE)) - glyphs.originY * stretch;
    GL11.glBegin(GL11.GL_QUADS);
    for (char ch : text.toCharArray()) {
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
      x += advances[weight][i] * size / 40;
    }
    GL11.glEnd();
  }

  static void centeredBold(String text, double x, double y, double size, int color) {
    text(text, x - width(text, size, true) / 2, y, size, color, true);
  }

  static void centered(String text, double x, double y, double size, int color) {
    text(text, x - width(text, size) / 2, y, size, color);
  }

  static String trim(String text, double max, double size) {
    if (width(text, size) <= max) return text;
    while (text.length() > 0 && width(text + "...", size) > max)
      text = text.substring(0, text.length() - 1);
    return text + "...";
  }

  static void button(String label, int x, int y, int w, int h, boolean selected, int mx, int my) {
    rounded(x, y, w, h, 5, selected ? ACCENT : hit(mx, my, x, y, w, h) ? HOVER : CARD);
    centered(label, x + w / 2d, y + (h - 10) / 2d, 10, TEXT);
  }

  static void texture(
      net.minecraft.util.ResourceLocation texture,
      double x,
      double y,
      double w,
      double h,
      double v,
      double vh) {
    Minecraft.getMinecraft().getTextureManager().bindTexture(texture);
    GL11.glEnable(GL11.GL_TEXTURE_2D);
    GL11.glEnable(GL11.GL_BLEND);
    GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
    color(0xffffffff);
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

  static double screenScale(int width, int height) {
    return Math.min(width / 960d, height / 540d);
  }

  static int wheelSlot(double dx, double dy, double inner, double outer) {
    double r = Math.hypot(dx, dy);
    if (r < inner || r > outer) return 0;
    double angle = Math.atan2(dy, dx) + Math.PI / 2 + Math.PI / 8;
    return Math.floorMod((int) Math.floor(angle / (Math.PI / 4)), 8) + 1;
  }
}
