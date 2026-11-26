package lunarviewer;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.InputStream;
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
  private static final ResourceLocation[] atlases = new ResourceLocation[2];
  private static final double[][] advances = new double[2][224];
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

  static void icon(String name, double x, double y, double size, int tint) {
    bindSmooth(new ResourceLocation("lunarviewer:locker/" + name + ".png"));
    color(tint);
    GL11.glBegin(GL11.GL_QUADS);
    quad(x, y, x + size, y + size, 0, 0, 1, 1);
    GL11.glEnd();
  }

  private static void font(int weight) {
    if (atlases[weight] != null) return;
    BufferedImage image = new BufferedImage(1024, 896, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = image.createGraphics();
    try (InputStream in =
        LockerUi.class.getResourceAsStream(
            "/assets/lunarviewer/fonts/DMSans-" + (weight == 1 ? "Bold" : "Medium") + ".ttf")) {
      g.setFont(Font.createFont(Font.TRUETYPE_FONT, in).deriveFont(40f));
    } catch (Exception e) {
      g.setFont(new Font("SansSerif", weight == 1 ? Font.BOLD : Font.PLAIN, 40));
    }
    g.setRenderingHint(
        RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    g.setRenderingHint(
        RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
    g.setColor(Color.WHITE);
    for (int i = 0; i < 224; i++) {
      String c = String.valueOf((char) (i + 32));
      advances[weight][i] = g.getFont().getStringBounds(c, g.getFontRenderContext()).getWidth();
      g.drawString(c, (i % 16) * 64 + 4, (i / 16) * 64 + 44);
    }
    g.dispose();
    atlases[weight] =
        Minecraft.getMinecraft()
            .getTextureManager()
            .getDynamicTextureLocation("locker_font_" + weight, new DynamicTexture(image));
  }

  static double width(String text, double size) {
    return width(text, size, false);
  }

  static double width(String text, double size, boolean bold) {
    int weight = bold ? 1 : 0;
    font(weight);
    double w = 0;
    for (char c : text.toCharArray()) w += advances[weight][c >= 32 && c < 256 ? c - 32 : '?' - 32];
    return w * size / 40;
  }

  static void text(String text, double x, double y, double size, int tint) {
    text(text, x, y, size, tint, false);
  }

  static void text(String text, double x, double y, double size, int tint, boolean bold) {
    int weight = bold ? 1 : 0;
    font(weight);
    bindSmooth(atlases[weight]);
    color(tint);
    double scale = size / 40;
    GL11.glBegin(GL11.GL_QUADS);
    for (char ch : text.toCharArray()) {
      int i = ch >= 32 && ch < 256 ? ch - 32 : '?' - 32;
      double u = (i % 16) * 64 / 1024d, v = (i / 16) * 64 / 896d;
      quad(
          x - 4 * scale,
          y - 10 * scale,
          x + 60 * scale,
          y + 54 * scale,
          u,
          v,
          u + 64d / 1024,
          v + 64d / 896);
      x += advances[weight][i] * scale;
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
