package lunarviewer;

import static lunarviewer.LockerUi.Weight.*;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import org.lwjgl.opengl.GL11;

/**
 * Lunar's Locker Settings (locker-settings.js): a 900 CSS-pixel modal of the General settings whitelisted to its
 * Cosmetic, Emote and Sprays groups, with a search box and one group shown at a time. Rows are Lunar's: a checkbox
 * under an icon and title with the description beside it, radio lists with "Recommended" on the default, two columns
 * of switches for the cosmetic types, and the Jams row's "View 2 settings" for the volumes. A row away from its
 * default shows the reset icon. Lunar's Interface group (UI transparency, scroll speed, cursors, streamer mode) and
 * Cosmetic Particles have nothing to act on in the mod, so they're left out, as is the radio lists' Friends choice.
 *
 * <p>Icons are Lunar's own (the {@code pi-*} PNGs, rasterized from the SVGs its UI draws for the options' {@code ui.a}
 * icons). Sizes are Lunar's CSS pixels halved, relative to the modal's corner.
 */
final class LockerSettings {
  sealed interface Row permits Check, Radio, Switches, Volumes {}

  /** A checkbox row; {@code divider} is false for Jams, whose "View 2 settings" button closes the row instead. */
  record Check(String id, String icon, String title, String description, Supplier<Boolean> get, Consumer<Boolean> set, boolean fallback, boolean divider) implements Row {
    Check(String id, String icon, String title, String description, Supplier<Boolean> get, Consumer<Boolean> set, boolean fallback) {
      this(id, icon, title, description, get, set, fallback, true);
    }
  }

  /** {@code id} is Lunar's setting id, which its search also matches. */
  record Radio(String id, String icon, String title, String description, List<String> choices, IntSupplier get, IntConsumer set) implements Row {}

  record Switches() implements Row {}

  /** The Jams row's hidden children: Own and Others' Volume (0 to 100). */
  record Volumes() implements Row {}

  private static final String[] GROUPS = {"Cosmetic", "Emote", "Sprays"};
  private static final String[] GROUP_ICONS = {"pi-tshirt-solid", "pi-user-solid", "pi-brush-solid"};
  private static final double W = 450, NAV = 121.5, CONTENT_X = 137.5, CONTENT_W = 296, TOP = 32;
  private static final int CHECKED = 0xff5e606c, DIVIDER = 0xff1a1b21, SWITCH_ON = 0xff103e18, KNOB_ON = 0xff07f361,
      BADGE = 0xff302317, BADGE_TEXT = 0xfff7c13f;

  private int group;
  private boolean volumesOpen;
  private final SmoothScroll scroll = new SmoothScroll();
  private String query = "";
  private boolean searching;
  /** Lunar's Advanced Mode (the shield): shows settings badged Advanced; none of the mod's rows are. */
  private static boolean advanced;
  /** When the modal opened, for Lunar's 0.2 s backdrop fade and slide up. */
  private final long opened = System.nanoTime();
  /** Clickable areas of the last frame: rectangle and action. */
  private final List<Map.Entry<double[], Runnable>> hits = new ArrayList<>();

  private static List<Row> rows(int group) {
    return switch (group) {
      case 0 -> List.of(
          new Check("tabLogo", "pi-eye", "Show Tab Icon", "An option to toggle LC logos in player list tab overlay", () -> LunarConfig.showTabIcon, v -> LunarConfig.showTabIcon = v, true),
          new Check("nametagLogo", "pi-eye", "Show Nametag Icon", "An option to toggle LC logos in nametags", () -> LunarConfig.showNametagIcon, v -> LunarConfig.showNametagIcon = v, true),
          new Check("tabBadge", "pi-eye", "Show Tab Badge", "An option to toggle LC badges in player list tab overlay", () -> LunarConfig.showTabBadge, v -> LunarConfig.showTabBadge = v, true),
          new Check("nametagBadge", "pi-eye", "Show Nametag Badge", "An option to toggle LC badges in nametags", () -> LunarConfig.showNametagBadge, v -> LunarConfig.showNametagBadge = v, true),
          new Check("renderClothCloaks", "pi-eye", "Show Cloth Cloaks", "Render cloth cloaks with physics for you and others. Turn off to show them as regular cloaks for better performance",
              () -> LunarConfig.showClothCloaks, v -> LunarConfig.showClothCloaks = v, true),
          new Check("scaleHatWithSkinLayer", "pi-maximize", "Scale Hat With Headwear", "Increase the size of your hats to make them appear over your helmet",
              () -> LunarConfig.scaleHatWithHeadwear, v -> LunarConfig.scaleHatWithHeadwear = v, true),
          new Radio("cosmeticRenderMode", "pi-tshirt", "Cosmetics Visibility", "Choose whose cosmetics you want to see", List.of("Everyone", "Mine"),
              () -> LunarConfig.cosmeticsVisibility, v -> LunarConfig.cosmeticsVisibility = v),
          new Check("hideLockedCosmetics", "pi-eye-off", "Hide Locked Cosmetics", "Hide cosmetics you have not unlocked or that have expired from the cosmetic locker",
              () -> LunarConfig.hideLockedCosmetics, v -> LunarConfig.hideLockedCosmetics = v, false),
          new Switches());
      case 1 -> List.of(
          new Check("renderEmotes", "pi-user", "Emotes", "Enable emotes for you and others in-game", () -> LunarConfig.showEmotes, v -> LunarConfig.showEmotes = v, true),
          new Check("renderEmoteParticles", "pi-ai01", "Emote Particles", "Enables emote particles", () -> LunarConfig.showEmoteParticles, v -> LunarConfig.showEmoteParticles = v, true),
          new Check("playJams", "pi-music", "Jams", "Enable jams during emotes", () -> LunarConfig.playJams, v -> LunarConfig.playJams = v, true, false),
          new Volumes());
      default -> List.of(
          new Check("renderSprays", "pi-brush", "Sprays", "Enable sprays for you and others in-game", () -> LunarConfig.showSprays, v -> LunarConfig.showSprays = v, true),
          new Radio("sprayRenderMode", null, "Sprays Render Mode", "Choose which sprays to render", List.of("Everyone", "Mine"),
              () -> LunarConfig.sprayVisibility, v -> LunarConfig.sprayVisibility = v));
    };
  }

  /**
   * The number Lunar's search box shows (seen in its modal): every setting of its Interface, Cosmetic, Emote and Sprays
   * groups, the rows the mod leaves out included.
   */
  private static final int COUNT = 53;

  void typed(char c, int key) {
    if (!searching) return;
    if (key == 14) { if (!query.isEmpty()) query = query.substring(0, query.length() - 1); }
    else if (c >= 32 && c != 127) query += c;
    scroll.jump(0);
  }

  /** A wheel step of {@code units} (positive scrolls down), animated as Lunar's web UI scrolls. */
  void scrollBy(double units) {
    scroll.scrollBy(units);
  }

  /** The modal's height: Lunar's window opens 700 CSS px tall, never taller than the screen less 10 px a side. */
  private static double height(double screenH) {
    return Math.min(350, screenH - 10);
  }

  /** Draws the dimmed Locker, then the modal (responsive-modal.js: backdrop to 0.5 black and a 30 px slide, 0.2 s). */
  void draw(int mx, int my, double screenW, double screenH) {
    hits.clear();
    double t = LockerUi.cubicBezier(.42, 0, .58, 1, Math.min(1, (System.nanoTime() - opened) / 200e6));
    LockerUi.rect(0, 0, screenW, screenH, (int) Math.round(127 * t) << 24);
    double h = height(screenH), x = Math.round((screenW - W) / 2), y = Math.round((screenH - h) / 2) + 15 * (1 - t);
    LockerUi.rounded(x, y, W, h, 6, LockerUi.BG);
    // Search and the shield (Lunar's hidden-settings switch).
    LockerUi.rounded(x + 8, y + 8, 97.5, 18, 4, LockerUi.CARD);
    // Lunar's 14 px search icon (measured: 12 px of ink).
    LockerUi.icon("search", x + 13.75, y + 13.25, 8, LockerUi.MUTED);
    String placeholder = "Search " + COUNT + " settings...";
    LockerUi.text(query.isEmpty() && !searching ? placeholder : query + (searching && (System.currentTimeMillis() / 500) % 2 == 0 ? "|" : ""),
        x + 25, y + 13.5, 7, query.isEmpty() && !searching ? LockerUi.MUTED : LockerUi.TEXT, REGULAR);
    hits.add(Map.entry(new double[] {x + 8, y + 8, 97.5, 18}, () -> searching = true));
    // Lunar's Advanced Mode button: primary, or secondary with the checked shield while on; "Advanced Mode" above.
    boolean overShield = LockerUi.hit(mx, my, (int) (x + 109.5), (int) (y + 8), 20, 18);
    LockerUi.rounded(x + 109.5, y + 8, 20, 18, 4, advanced ? (overShield ? 0xff282a34 : LockerUi.CARD) : overShield ? 0xff2f313b : LockerUi.CARD);
    LockerUi.icon(advanced ? "pi-shield-check" : "pi-shield", x + 115.5, y + 13.5, 7, LockerUi.MUTED);
    hits.add(Map.entry(new double[] {x + 109.5, y + 8, 20, 18}, () -> advanced = !advanced));
    if (overShield) {
      double tw = LockerUi.width("Advanced Mode", 6) + 10, tx = x + 119.5 - tw / 2;
      tooltip = () -> {
        LockerUi.rounded(tx, y - 9, tw, 13, 3, 0xff0c0d12);
        LockerUi.text("Advanced Mode", tx + 5, y - 5.5, 6, LockerUi.TEXT);
      };
    }
    for (int i = 0; i < GROUPS.length; i++) {
      double ry = y + 30 + i * 21;
      // Lunar keeps the chosen group lit while searching.
      boolean active = i == group;
      if (active || LockerUi.hit(mx, my, (int) (x + 8), (int) ry, (int) NAV, 19)) LockerUi.rounded(x + 8, ry, NAV, 19, 4, LockerUi.CARD);
      LockerUi.icon(GROUP_ICONS[i], x + 15, ry + 6, 7, active ? LockerUi.TEXT : LockerUi.MUTED);
      LockerUi.text(GROUPS[i], x + 26, ry + 5, 8, active ? LockerUi.TEXT : LockerUi.MUTED);
      int chosen = i;
      hits.add(Map.entry(new double[] {x + 8, ry, NAV, 19}, () -> { group = chosen; query = ""; searching = false; scroll.jump(0); }));
    }
    String title = query.isEmpty() ? GROUPS[group] + " Settings" : "Searching for \u2018" + query + "\u2019";
    LockerUi.text(title, x + CONTENT_X, y + 20 - 12 * .85, 12, LockerUi.TEXT, true);
    // Lunar's close cross: 14 px of ink, as big as the Locker's own.
    LockerUi.centered("×", x + 436, y + 6.65, 18.2, LockerUi.hit(mx, my, (int) (x + 428), (int) (y + 8), 16, 16) ? LockerUi.TEXT : LockerUi.MUTED);
    // Content, scrolled and clipped.
    double cx = x + CONTENT_X, top = y + TOP, bottom = y + h - 4;
    GL11.glPushAttrib(GL11.GL_SCISSOR_BIT);
    LockerUi.scissor(cx - 4, top, CONTENT_W + 10, bottom - top);
    PixelGrid grid = PixelGrid.current();
    double offset = grid == null ? scroll.offset() : scroll.offset(grid.scale());
    double cy = top - offset;
    for (int g = 0; g < GROUPS.length; g++) {
      if (query.isEmpty() && g != group) continue;
      for (Row row : rows(g)) cy = row(row, cx, cy, mx, my, top, bottom);
    }
    GL11.glPopAttrib();
    if (!query.isEmpty() && cy == top - offset) noResults(cx, top, bottom, mx, my);
    if (tooltip != null) tooltip.run();
    tooltip = null;
    double total = cy + offset - top;
    scroll.limit(total - (bottom - top));
    if (total > bottom - top) {
      double barH = (bottom - top) * (bottom - top) / total, barY = top + 5 + (bottom - top - 10 - barH) * offset / Math.max(1, total - (bottom - top));
      LockerUi.rounded(x + 437.5, barY, 2.5, barH, 1.25, 0xff20212a);
    }
  }

  private Runnable tooltip;

  /** Lunar's empty search ({@code se}): a big question mark, "Couldn't find ‘x’ setting", a hint and Clear search. */
  private void noResults(double x, double top, double bottom, int mx, int my) {
    double cx = x + CONTENT_W / 2, cy = (top + bottom) / 2 - 40;
    LockerUi.icon("question-circle", cx - 30, cy - 30, 60, LockerUi.MUTED);
    LockerUi.centered("Couldn't find \u2018" + query + "\u2019 setting", cx, cy + 38, 10, LockerUi.TEXT);
    LockerUi.centered("Are you sure you spelt it correctly?", cx, cy + 53, 8, LockerUi.MUTED, REGULAR);
    double bw = LockerUi.width("Clear search", 7, true) + 22, bx = cx - bw / 2, by = cy + 68;
    boolean over = LockerUi.hit(mx, my, (int) bx, (int) by, (int) bw, 18);
    LockerUi.rounded(bx, by, bw, 18, 4, over ? 0xff282a34 : LockerUi.CARD);
    LockerUi.icon("eraser", bx + 6, by + 5, 8, LockerUi.TEXT);
    LockerUi.text("Clear search", bx + 17, by + 5.5, 7, LockerUi.TEXT, true);
    hits.add(0, Map.entry(new double[] {bx, by, bw, 18}, () -> { query = ""; scroll.jump(0); }));
  }

  /** Lunar's settings search ({@code wt}): the raw query, lower-cased, in the name, description or id. */
  private boolean matches(String title, String description, String id) {
    if (query.isEmpty()) return true;
    String q = query.toLowerCase(Locale.ROOT);
    return title.toLowerCase(Locale.ROOT).contains(q) || description.toLowerCase(Locale.ROOT).contains(q)
        || id.toLowerCase(Locale.ROOT).contains(q);
  }

  /** Draws one row with its top at {@code y}; returns the next row's top. */
  private double row(Row row, double x, double y, int mx, int my, double top, double bottom) {
    switch (row) {
      case Check check -> {
        if (!matches(check.title(), check.description(), check.id())) return y;
        boolean on = check.get().get();
        LockerUi.icon(check.icon(), x, y + 5.5, 8, LockerUi.MUTED);
        LockerUi.text(check.title(), x + 12, y + 11.5 - 8 * .85, 8, LockerUi.TEXT);
        if (on != check.fallback()) reset(x + 12 + LockerUi.width(check.title(), 8) + 4, y + 4, () -> check.set().accept(check.fallback()), top, bottom);
        List<String> lines = LockerUi.wrap(check.description(), CONTENT_W - 14, 7, REGULAR, 4);
        double extra = (lines.size() - 1) * 9.5;
        checkbox(x, y + 18 + extra / 2, on);
        for (int i = 0; i < lines.size(); i++) LockerUi.text(lines.get(i), x + 14, y + 25.5 + i * 9.5 - 7 * .85, 7, LockerUi.MUTED, REGULAR);
        click(x, y + 16, CONTENT_W, 14 + extra, () -> check.set().accept(!on), top, bottom);
        if (check.divider()) LockerUi.rect(x - 1, y + 40 + extra, CONTENT_W, .5, DIVIDER);
        return y + 50.5 + extra;
      }
      case Radio radio -> {
        if (!matches(radio.title(), radio.description(), radio.id())) return y;
        if (radio.icon() != null) LockerUi.icon(radio.icon(), x, y + 5.5, 8, LockerUi.MUTED);
        double tx = radio.icon() == null ? x : x + 12;
        LockerUi.text(radio.title(), tx, y + 11.5 - 8 * .85, 8, LockerUi.TEXT);
        if (radio.get().getAsInt() != 0) reset(tx + LockerUi.width(radio.title(), 8) + 4, y + 4, () -> radio.set().accept(0), top, bottom);
        LockerUi.text(radio.description(), x, y + 25 - 7 * .85, 7, LockerUi.MUTED, REGULAR);
        double oy = y + 40;
        for (int i = 0; i < radio.choices().size(); i++) {
          boolean chosen = radio.get().getAsInt() == i;
          LockerUi.rounded(x, oy - 5, 10, 10, 5, chosen ? CHECKED : LockerUi.CARD);
          if (chosen) LockerUi.rounded(x + 2.5, oy - 2.5, 5, 5, 2.5, LockerUi.TEXT);
          String label = radio.choices().get(i);
          LockerUi.text(label, x + 14, oy - 3.5, 7, chosen ? LockerUi.TEXT : LockerUi.MUTED);
          if (i == 0) {
            double bx = x + 14 + LockerUi.width(label, 7) + 4, bw = LockerUi.width("Recommended", 6) + 17;
            LockerUi.rounded(bx, oy - 6.5, bw, 13, 3, BADGE);
            LockerUi.icon("aura", bx + 4, oy - 3, 6, BADGE_TEXT);
            LockerUi.text("Recommended", bx + 12, oy - 2.5, 6, BADGE_TEXT);
          }
          int index = i;
          click(x, oy - 7, CONTENT_W, 14, () -> radio.set().accept(index), top, bottom);
          oy += i == 0 ? 19.5 : 18;
        }
        LockerUi.rect(x - 1, oy - 1, CONTENT_W, .5, DIVIDER);
        return oy + 9;
      }
      case Switches switches -> {
        List<CosmeticType> types = new ArrayList<>();
        for (CosmeticType type : CosmeticType.values())
          if (matches("Show " + type.label, "", "show" + type.label.replace(" ", ""))) types.add(type);
        if (types.isEmpty()) return y;
        double sy = y + 13;
        for (int i = 0; i < types.size(); i++) {
          CosmeticType type = types.get(i);
          double sx = x + (i % 2) * 154.5, ry = sy + (i / 2) * 22.5;
          boolean on = type.own();
          LockerUi.rounded(sx, ry - 5, 20, 10, 5, on ? SWITCH_ON : LockerUi.CARD);
          LockerUi.rounded(on ? sx + 11.5 : sx + 1.5, ry - 3.5, 7, 7, 3.5, on ? KNOB_ON : LockerUi.MUTED);
          LockerUi.text("Show " + type.label, sx + 24, ry - 3.5, 7, LockerUi.MUTED, REGULAR);
          if (!on) reset(sx + 134.5, ry - 4, () -> type.setOwn(true), top, bottom);
          click(sx, ry - 7, 120, 14, () -> type.setOwn(!type.own()), top, bottom);
        }
        return sy + (types.size() + 1) / 2 * 22.5 + 4;
      }
      case Volumes volumes -> {
        if (!query.isEmpty() && !matches("Own Volume", "The volume of your own Jams", "ownJamsVolume")
            && !matches("Others' Volume", "The volume of someone else's Jams", "jamsOthersVolume")) return y;
        boolean open = volumesOpen || !query.isEmpty();
        if (query.isEmpty()) {
          // Lunar's button closes the Jams row: 40 below its top, then the divider.
          double by = y - 10.5, bw = LockerUi.width("View 2 settings", 7) + 22;
          LockerUi.rounded(x, by, bw, 18.5, 4, LockerUi.CARD);
          LockerUi.icon("settings", x + 6, by + 5.5, 7, LockerUi.MUTED);
          LockerUi.text(open ? "Hide 2 settings" : "View 2 settings", x + 18, by + 6, 7, LockerUi.MUTED);
          click(x, by, bw, 18.5, () -> volumesOpen = !volumesOpen, top, bottom);
          LockerUi.rect(x - 1, y + 20, CONTENT_W, .5, DIVIDER);
          y += 30;
        }
        if (!open) return y;
        y = slider(x, y, "Own Volume", "The volume of your own Jams", () -> LunarConfig.ownVolume, v -> LunarConfig.ownVolume = v, 50, mx, top, bottom);
        return slider(x, y, "Others' Volume", "The volume of someone else's Jams", () -> LunarConfig.otherVolume, v -> LunarConfig.otherVolume = v, 30, mx, top, bottom);
      }
    }
  }

  /** The volume slider being dragged. */
  private IntConsumer dragSet;

  private double slider(double x, double y, String title, String description, IntSupplier get, IntConsumer set, int fallback,
      int mx, double top, double bottom) {
    LockerUi.text(title, x, y + 11.5 - 8 * .85, 8, LockerUi.TEXT);
    if (get.getAsInt() != fallback) reset(x + LockerUi.width(title, 8) + 4, y + 4, () -> set.accept(fallback), top, bottom);
    LockerUi.text(description, x, y + 25 - 7 * .85, 7, LockerUi.MUTED, REGULAR);
    double w = CONTENT_W - 40, f = get.getAsInt() / 100d;
    if (dragSet == set) set.accept((int) Math.round(Math.max(0, Math.min(1, (mx - x) / w)) * 100));
    LockerUi.rounded(x, y + 34, w, 3, 1.5, LockerUi.CARD);
    LockerUi.rounded(x, y + 34, w * f, 3, 1.5, CHECKED);
    LockerUi.rounded(x + w * f - 3.5, y + 32, 7, 7, 3.5, LockerUi.TEXT);
    LockerUi.text(String.format(Locale.ROOT, "%.2f", f), x + w + 8, y + 32.5, 7, LockerUi.MUTED, REGULAR);
    click(x - 4, y + 29, w + 8, 14, () -> dragSet = set, top, bottom);
    LockerUi.rect(x - 1, y + 48, CONTENT_W, .5, DIVIDER);
    return y + 58.5;
  }

  private void reset(double x, double y, Runnable action, double top, double bottom) {
    LockerUi.icon("refresh", x, y, 8, LockerUi.MUTED);
    click(x - 1, y - 1, 10, 10, action, top, bottom);
  }

  /** A clickable area, kept only where the clipped content shows it. Later areas win, so resets beat rows. */
  private void click(double x, double y, double w, double h, Runnable action, double top, double bottom) {
    if (y + h < top || y > bottom) return;
    hits.add(0, Map.entry(new double[] {x, Math.max(y, top), w, Math.min(y + h, bottom) - Math.max(y, top)}, action));
  }

  private static void checkbox(double x, double y, boolean on) {
    LockerUi.rounded(x, y, 10, 10, 2, on ? CHECKED : LockerUi.CARD);
    if (!on) return;
    GL11.glPushMatrix();
    GL11.glTranslated(x + 4, y + 7, 0);
    GL11.glRotated(-45, 0, 0, 1);
    LockerUi.rect(-.6, -2.8, 1.2, 2.8, LockerUi.TEXT);
    LockerUi.rect(-.6, -.6, 5.5, 1.2, LockerUi.TEXT);
    GL11.glPopMatrix();
  }


  /**
   * A press. Returns false when it closes the modal (outside it, or its ×). Settings change at once; the Locker saves
   * them to OneConfig when it closes.
   */
  boolean click(int mx, int my, double screenW, double screenH) {
    double h = height(screenH), x = Math.round((screenW - W) / 2), y = Math.round((screenH - h) / 2);
    if (mx < x || mx >= x + W || my < y || my >= y + h || LockerUi.hit(mx, my, (int) (x + 428), (int) (y + 8), 16, 16)) {
      LockerUi.click();
      return false;
    }
    searching = false;
    for (Map.Entry<double[], Runnable> hit : hits) {
      double[] r = hit.getKey();
      if (mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3]) {
        LockerUi.click();
        hit.getValue().run();
        return true;
      }
    }
    return true;
  }

  void released() {
    dragSet = null;
  }
}
