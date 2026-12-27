package lunarviewer;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.resource.Identifier;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

/**
 * Lunar's notification toasts, measured side by side in real Lunar (stages 2 and 3): a 355 px wide dark card 24 px
 * from the window's top-right corner, 16 px padding, a close cross, and a 3 px bar along the bottom that empties
 * over 2.5 s. They fade and slide in from above and leave the same way. Hovering a toast (with a screen open) holds
 * its timer, and clicking its cross closes it, as in Lunar. The kinds are Lunar's:
 * <ul>
 *   <li>{@link Kind#PLAIN}: bold text (the emote refusals);
 *   <li>{@link Kind#LOGO}: bold text after Lunar's logo (Lunar+ prompts, the first-join hint);
 *   <li>{@link Kind#TITLED}: a bold title over grey text ("Created Outfit" / "Created Outfit: name");
 *   <li>{@link Kind#LOGO_TITLED}: a titled toast after Lunar's logo (server notifications);
 *   <li>{@link Kind#WARNING}: bold text after an amber triangle (equip conflicts, "Failed to create spray");
 *   <li>{@link Kind#ERROR}: bold text after a red disc with an exclamation mark (spray keys, outfit errors).
 * </ul>
 * Sizes are framebuffer pixels: Lunar's web UI uses CSS pixels, which match them on a standard-density window.
 */
final class Toasts {
  private static final long DURATION = 2500, FADE = 400;
  private static final int WIDTH = 355, MARGIN = 24, PADDING = 16, LINE = 18, BAR = 3, ICON = 36, ICON_GAP = 10, CLOSE = 24, GAP = 14;
  private static final int CARD = 0xff22232c, TRACK = 0xff2e303a, FILL = 0xff5d5f6b, TEXT = 0xffe7e8ee, CROSS = 0xffb0b2bf,
      BODY = 0xffa9abb6, AMBER = 0xffffc53d, RED = 0xffff6369;
  /** Line height of wrapped toast text (Lunar's two-line conflict toast: 21 px between baselines). */
  private static final int WRAP_LINE = 21, TRIANGLE = 15, TRIANGLE_GAP = 5;
  /** The error mark's room: Lunar's text starts 18 px in (stage 12, pixel-compared). */
  private static final int ERROR_INDENT = 18;
  /** The action button under an error toast's text. */
  private static final int ACTION_GAP = 10, ACTION_HEIGHT = 28, ACTION_PADDING = 12;

  enum Kind { PLAIN, LOGO, TITLED, LOGO_TITLED, WARNING, ERROR }
  private static final Identifier LOGO = new Identifier("lunarviewer", "logo/logo-100x100.png");

  private static final class Toast {
    final Kind kind;
    final String title, text;
    /** An action button under the text (Lunar's "Enable emotes"), or null; clicking it runs {@code action}. */
    String actionLabel;
    Runnable action;
    final long shown = System.currentTimeMillis();
    /** Milliseconds of the 2.5 s already used up; it doesn't grow while the toast is hovered. */
    long elapsed, last = shown, closing;
    List<String> lines;

    Toast(Kind kind, String title, String text) {
      this.kind = kind;
      this.title = title;
      this.text = text;
    }

    boolean logo() {
      return kind == Kind.LOGO || kind == Kind.LOGO_TITLED;
    }

    boolean titled() {
      return kind == Kind.TITLED || kind == Kind.LOGO_TITLED;
    }

    /** Width taken on the left by the logo or the triangle. */
    int indent() {
      return logo() ? ICON + ICON_GAP : kind == Kind.WARNING ? TRIANGLE + TRIANGLE_GAP : kind == Kind.ERROR ? ERROR_INDENT : 0;
    }

    int height() {
      int text = titled() ? LINE + 4 + lines.size() * LINE : lines.size() == 1 ? LINE : lines.size() * WRAP_LINE;
      return 2 * PADDING + Math.max(text, logo() ? ICON : 0) + BAR + (action == null ? 0 : ACTION_GAP + ACTION_HEIGHT);
    }
  }

  private static final List<Toast> toasts = new ArrayList<>();
  private static boolean mouseWasDown;

  private Toasts() {}

  /** Shows a toast; {@code logo} adds Lunar's logo, as Lunar's Locker messages have. Any thread. */
  static void show(String text, boolean logo) {
    show(logo ? Kind.LOGO : Kind.PLAIN, null, text);
  }

  /** Lunar's titled notification: a bold title over grey text. Any thread. */
  static void titled(String title, String text) {
    show(Kind.TITLED, title, text);
  }

  /** Lunar's titled notification with its logo (a server's {@code DisplayNotificationPush}). Any thread. */
  static void logoTitled(String title, String text) {
    show(Kind.LOGO_TITLED, plain(title), plain(text));
  }

  /** Minecraft formatting codes left out: the toast draws plain text. */
  private static String plain(String text) {
    return text.replaceAll("\u00a7.", "");
  }

  static void warning(String text) {
    show(Kind.WARNING, null, text);
  }

  static void error(String text) {
    show(Kind.ERROR, null, text);
  }

  /** An error toast with an action button (Lunar's "Emotes currently not shown." / "Enable emotes"). */
  static void error(String text, String actionLabel, Runnable action) {
    Toast toast = new Toast(Kind.ERROR, null, text);
    toast.actionLabel = actionLabel;
    toast.action = action;
    Minecraft.getInstance().executeTask(() -> toasts.add(0, toast));
  }

  private static void show(Kind kind, String title, String text) {
    Minecraft.getInstance().executeTask(() -> toasts.add(0, new Toast(kind, title, text)));
  }

  /** End of each frame, over the HUD and any screen. */
  static void render() {
    if (toasts.isEmpty()) return;
    Minecraft mc = Minecraft.getInstance();
    long now = System.currentTimeMillis();
    int mouseX = Mouse.getX(), mouseY = mc.height - Mouse.getY() - 1;
    boolean down = Mouse.isButtonDown(0), clicked = down && !mouseWasDown && mc.screen != null;
    mouseWasDown = down;
    GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
    GL11.glMatrixMode(GL11.GL_PROJECTION);
    GL11.glPushMatrix();
    GL11.glLoadIdentity();
    GL11.glOrtho(0, mc.width, mc.height, 0, -1000, 1000);
    GL11.glMatrixMode(GL11.GL_MODELVIEW);
    GL11.glPushMatrix();
    GL11.glLoadIdentity();
    try {
      GL11.glDisable(GL11.GL_DEPTH_TEST);
      GL11.glDisable(GL11.GL_LIGHTING);
      GL11.glDisable(GL11.GL_ALPHA_TEST);
      PixelGrid.draw(() -> {
        int top = MARGIN;
        for (Iterator<Toast> it = toasts.iterator(); it.hasNext(); ) {
          Toast toast = it.next();
          if (toast.lines == null)
            toast.lines = wrap(toast.text, WIDTH - 2 * PADDING - CLOSE - toast.indent(), !toast.titled());
          int height = toast.height();
          int left = mc.width - MARGIN - WIDTH;
          boolean hovered = mc.screen != null && mouseX >= left && mouseX < left + WIDTH && mouseY >= top && mouseY < top + height;
          // The close cross: an 18 px box at the top-right padding corner.
          if (clicked && toast.closing == 0 && mouseX >= left + WIDTH - PADDING - 22 && mouseX < left + WIDTH - PADDING + 4
              && mouseY >= top + PADDING - 4 && mouseY < top + PADDING + 22) toast.closing = now;
          if (clicked && toast.closing == 0 && toast.action != null) {
            double ax = left + PADDING + toast.indent(), ay = top + height - BAR - PADDING - ACTION_HEIGHT;
            if (mouseX >= ax && mouseX < ax + actionWidth(toast) && mouseY >= ay && mouseY < ay + ACTION_HEIGHT) {
              toast.action.run();
              toast.closing = now;
            }
          }
          if (toast.closing == 0) {
            if (!hovered) toast.elapsed += now - toast.last;
            if (toast.elapsed >= DURATION) toast.closing = now;
          }
          toast.last = now;
          if (toast.closing != 0 && now - toast.closing >= FADE) { it.remove(); continue; }
          // Ease out on the way in, ease in on the way out; both slide by the toast's height.
          double in = Math.min(1, (now - toast.shown) / (double) FADE), visible = 1 - Math.pow(1 - in, 3);
          if (toast.closing != 0) visible = Math.min(visible, 1 - Math.pow((now - toast.closing) / (double) FADE, 3));
          draw(toast, left, top - (1 - visible) * height, height, (float) visible);
          top += (int) Math.round((height + GAP) * visible);
        }
      });
    } finally {
      GL11.glMatrixMode(GL11.GL_PROJECTION);
      GL11.glPopMatrix();
      GL11.glMatrixMode(GL11.GL_MODELVIEW);
      GL11.glPopMatrix();
      GL11.glPopAttrib();
    }
  }

  private static void draw(Toast toast, int x, double y, int height, float alpha) {
    LockerUi.rounded(x, y, WIDTH, height, 6, fade(CARD, alpha));
    int textX = x + PADDING + toast.indent();
    if (toast.logo()) LockerUi.texture(LOGO, x + PADDING, y + PADDING, ICON, ICON, 0, 1);
    if (toast.kind == Kind.WARNING)
      triangle(x + PADDING, y + PADDING + 3, fade(AMBER, alpha), fade(CARD, alpha));
    if (toast.kind == Kind.ERROR) {
      // Lunar's error mark: a 12 px red disc with an exclamation mark.
      LockerUi.rounded(x + PADDING + .75, y + PADDING + 3, 12, 12, 6, fade(RED, alpha));
      LockerUi.rect(x + PADDING + 5.85, y + PADDING + 5.8, 1.8, 4.3, fade(CARD, alpha));
      LockerUi.rect(x + PADDING + 5.85, y + PADDING + 11.1, 1.8, 1.8, fade(CARD, alpha));
    }
    if (toast.titled()) {
      LockerUi.text(toast.title, textX, y + PADDING + 3, 14, fade(TEXT, alpha), true);
      double textY = y + PADDING + LINE + 4 + 3;
      for (String line : toast.lines) {
        LockerUi.text(line, textX, textY, 14, fade(BODY, alpha));
        textY += LINE;
      }
    } else {
      int step = toast.lines.size() == 1 ? LINE : WRAP_LINE;
      double textY = y + PADDING + Math.max(0, ((toast.logo() ? ICON : 0) - toast.lines.size() * step) / 2d) + 3;
      for (String line : toast.lines) {
        LockerUi.text(line, textX, textY, 14, fade(TEXT, alpha), true);
        textY += step;
      }
    }
    if (toast.action != null) {
      double ax = textX, ay = y + height - BAR - PADDING - ACTION_HEIGHT;
      LockerUi.rounded(ax, ay, actionWidth(toast), ACTION_HEIGHT, 4, fade(TRACK, alpha));
      LockerUi.text(toast.actionLabel, ax + ACTION_PADDING, ay + 8, 13, fade(TEXT, alpha), true);
    }
    // Close cross, about 10 px across, centred in an 18 px box at the top-right padding corner.
    double cx = x + WIDTH - PADDING - 9, cy = y + PADDING + 8.5;
    GL11.glPushMatrix();
    GL11.glTranslated(cx, cy, 0);
    GL11.glRotated(45, 0, 0, 1);
    LockerUi.rect(-7, -.75, 14, 1.5, fade(CROSS, alpha));
    LockerUi.rect(-.75, -7, 1.5, 14, fade(CROSS, alpha));
    GL11.glPopMatrix();
    // The bar, inset from the rounded corners like Lunar's clipped one.
    double barY = y + height - BAR, left = Math.max(0, 1 - toast.elapsed / (double) DURATION);
    LockerUi.rect(x + 2, barY, WIDTH - 4, BAR, fade(TRACK, alpha));
    LockerUi.rect(x + 2, barY, (WIDTH - 4) * left, BAR, fade(FILL, alpha));
  }

  private static double actionWidth(Toast toast) {
    return LockerUi.width(toast.actionLabel, 13, true) + 2 * ACTION_PADDING;
  }

  /** Lunar's alert triangle (about 15 x 13 px) with an exclamation mark cut out in the card colour. */
  private static void triangle(double x, double y, int color, int card) {
    triangle(x, y, color, card, 1);
  }

  /** The alert triangle at {@code scale} (the Locker's "Already Applied" uses a smaller one). */
  static void triangle(double x, double y, int color, int card, double scale) {
    GL11.glPushMatrix();
    GL11.glTranslated(x, y, 0);
    GL11.glScaled(scale, scale, 1);
    drawTriangle(color, card);
    GL11.glPopMatrix();
  }

  private static void drawTriangle(int color, int card) {
    double x = 0, y = 0;
    LockerUi.color(color);
    GL11.glDisable(GL11.GL_TEXTURE_2D);
    GL11.glBegin(GL11.GL_TRIANGLES);
    GL11.glVertex2d(x + TRIANGLE / 2d, y);
    GL11.glVertex2d(x, y + 13);
    GL11.glVertex2d(x + TRIANGLE, y + 13);
    GL11.glEnd();
    GL11.glEnable(GL11.GL_TEXTURE_2D);
    LockerUi.rect(x + TRIANGLE / 2d - .9, y + 4, 1.8, 4.5, card);
    LockerUi.rect(x + TRIANGLE / 2d - .9, y + 9.6, 1.8, 1.8, card);
  }

  /** Splits text into lines no wider than {@code width} at Lunar's toast text size (bold or regular). */
  static List<String> wrap(String text, double width) {
    return wrap(text, width, true);
  }

  static List<String> wrap(String text, double width, boolean bold) {
    List<String> lines = new ArrayList<>();
    StringBuilder line = new StringBuilder();
    // HTML collapses runs of spaces, so Lunar shows "Fire  Elemental Suit" with one.
    for (String word : text.trim().split(" +")) {
      String next = line.isEmpty() ? word : line + " " + word;
      if (!line.isEmpty() && LockerUi.width(next, 14, bold) > width) {
        lines.add(line.toString());
        line = new StringBuilder(word);
      } else line = new StringBuilder(next);
    }
    if (!line.isEmpty()) lines.add(line.toString());
    return lines;
  }

  private static int fade(int argb, float alpha) {
    return Math.round((argb >>> 24) * alpha) << 24 | argb & 0xffffff;
  }
}
