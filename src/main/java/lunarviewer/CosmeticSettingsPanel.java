package lunarviewer;

import static lunarviewer.LockerUi.Weight.*;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.lwjgl.opengl.GL11;

/**
 * Lunar's per-cosmetic settings view, which replaces the Locker's grid: the cosmetic's name, its tag and colour chips,
 * when you got it, and a collapsible "Cosmetic Settings" section with only the options that apply to it
 * ({@link CosmeticOptions}). A row shows Lunar's reset icon while its value isn't the default. As in Lunar, opening
 * the view writes the GEK options' defaults into the metadata (locally), a worn cosmetic's change is saved to the
 * outfit at once (a slider when it's let go), an unworn one's shows only in the preview, and closing the view after a
 * change saves the outfit once more.
 *
 * <p>Positions are Lunar's, measured in its 1280 x 720 window and halved, relative to the Locker's top.
 */
final class CosmeticSettingsPanel {
  private static final DateTimeFormatter ACQUIRED = DateTimeFormatter.ofPattern("yyyy MMM d HH:mm:ss", Locale.ENGLISH);
  /** The section's divider, and each row's height (85 px) from one divider to the next. */
  private static final double DIVIDER = 88.5, ROW = 42.5, EXPIRY = 10.5;

  /** How far the expiry line moves everything under the header down. */
  private double shift() {
    return Locker.expiryText(item) == null ? 0 : EXPIRY;
  }
  private static final int CHIP_TAG = 0xff341343, CHIP_TAG_TEXT = 0xffe093ff, CHIP = 0xff22222c;

  final Locker.Item item;
  private final List<CosmeticOptions.Option> options;
  private final Assets.Entry entry;
  private Equipped equipment;
  private boolean changed, collapsed;
  /** The slider being dragged, and the dropdown that's open, if any. */
  private CosmeticOptions.Option dragging, open;
  /** How far the options have scrolled (units), and the offset last drawn, which clicks use. */
  private final SmoothScroll scroll = new SmoothScroll();
  private double offset;

  CosmeticSettingsPanel(Locker.Item item) {
    this.item = item;
    entry = Assets.catalog.get(item.id);
    AnimatedCosmetic cosmetic = Assets.animated.get(item.id);
    options = entry == null ? List.of() : CosmeticOptions.of(entry, cosmetic == null ? null : cosmetic.definition);
    equipment = Locker.equipment(item.id);
    // Lunar's requestData adds each missing GEK option default to the metadata (e.c.a.e.b), locally; the next save
    // carries them.
    Equipped withDefaults = equipment;
    if (cosmetic != null)
      for (Map.Entry<String, Object> option : CosmeticOptions.defaults(cosmetic.definition).entrySet())
        if (!withDefaults.options.containsKey(option.getKey())) withDefaults = withDefaults.withOption(option.getKey(), option.getValue());
    // Without Lunar+ a cloth cloak is switched back off when its settings open, only locally, as Lunar does.
    if (options.contains(CosmeticOptions.CLOTH_CLOAK) && !Locker.plus() && withDefaults.settings.cloth())
      withDefaults = withDefaults.with(withDefaults.settings.with(CosmeticSettings.Flag.CLOTH, false));
    if (withDefaults != equipment) {
      equipment = withDefaults;
      Locker.setEquipment(equipment, false);
    }
  }

  /** The panel is closing: Lunar's {@code sync} after any change. */
  void close() {
    if (changed) Locker.syncSettings();
  }

  void draw(int mx, int my, int x, int y, int w, int h) {
    double top = y - 10;
    LockerUi.text(LockerUi.trim(item.name, w, 12), x, top + 20 - 12 * .85, 12, LockerUi.TEXT, true);
    double cx = x;
    if (entry != null) {
      // CSS text-transform: capitalize over the lower-cased name, as Lunar's chips.
      for (String tag : entry.tags) cx = chip(cx, top + 30, CosmeticOptions.capitalize(tag.toLowerCase(Locale.ROOT)), null, true);
      for (String color : entry.colors) cx = chip(cx, top + 30, CosmeticOptions.capitalize(color.toLowerCase(Locale.ROOT)), color, false);
    }
    long acquired = Locker.acquired(item.id);
    if (acquired > 0)
      LockerUi.text("Acquired: " + ACQUIRED.format(Instant.ofEpochMilli(acquired).atZone(ZoneId.systemDefault())), x, top + 54.5 - 7 * .85, 7, LockerUi.MUTED, REGULAR);
    // Lunar's header adds the expiry ("This is a temporary cosmetic…" / "Expired N days ago.") under Acquired.
    String expiry = Locker.expiryText(item);
    if (expiry != null) LockerUi.text(expiry, x, top + 54.5 + EXPIRY - 7 * .85, 7, LockerUi.MUTED, REGULAR);
    top += shift();
    LockerUi.text("Cosmetic Settings", x, top + 80 - 9 * .85, 9, LockerUi.TEXT);
    caret(x + w - 8, top + 76.5, collapsed);
    LockerUi.rect(x, top + DIVIDER, w, .5, LockerUi.HOVER);
    if (collapsed) return;
    double rows = top + DIVIDER;
    if (options.isEmpty()) {
      // Centred text in a box as wide as the text: it sits on the left, as in Lunar.
      LockerUi.text("This cosmetic does not have any settings.", x, rows + 14.5 - 8 * .85, 8, LockerUi.MUTED, true);
      return;
    }
    // The options scroll by pixels under the header, cut at its divider, as a scrolling part of Lunar's page.
    double area = y + h - rows;
    scroll.limit(options.size() * ROW - area);
    PixelGrid grid = PixelGrid.current();
    offset = grid == null ? scroll.offset() : scroll.offset(grid.scale());
    CosmeticOptions.Option dropdown = null;
    double dropdownY = 0;
    GL11.glPushAttrib(GL11.GL_SCISSOR_BIT);
    LockerUi.scissor(x - 4, rows, w + 8, area);
    for (int i = (int) (offset / ROW); i < Math.min(options.size(), (int) ((offset + area) / ROW) + 1); i++) {
      double ry = rows + i * ROW - offset;
      CosmeticOptions.Option option = options.get(i);
      String label = label(option);
      LockerUi.text(label, x, ry + 16 - 8 * .85, 8, LockerUi.TEXT);
      if (!isDefault(option)) LockerUi.icon("refresh", x + LockerUi.width(label, 8) + 4, ry + 8.5, 8, LockerUi.MUTED);
      switch (option) {
        case CosmeticOptions.Toggle toggle -> {
          checkbox(x, ry + 22.5, on(toggle), mx, my);
          LockerUi.text(LockerUi.trim(toggle.description(), w - 14, 7, REGULAR), x + 14, ry + 30 - 7 * .85, 7, LockerUi.MUTED, REGULAR);
        }
        case CosmeticOptions.Height height -> {
          if (dragging == height) change(height, (mx - x) / (double) (w - 40));
          float value = height.clamp(equipment.settings.heightOffset());
          slider(x, ry + 24, w - 40, (value - height.min()) / (height.max() - height.min()));
          LockerUi.text(String.format(Locale.ROOT, "%.2f", value), x + w - 32, ry + 30 - 7 * .85, 7, LockerUi.MUTED, REGULAR);
        }
        case CosmeticOptions.Custom custom -> {
          Object value = customValue(custom);
          switch (custom.type()) {
            case "boolean" -> checkbox(x, ry + 22.5, Boolean.TRUE.equals(value), mx, my);
            case "enum" -> {
              dropdownBox(x, ry + 22, w, String.valueOf(value), open == custom, mx, my);
              if (open == custom) { dropdown = custom; dropdownY = ry + 34; }
            }
            default -> {
              if (dragging == custom) change(custom, sliderValue(custom, (mx - x) / (double) (w - 40)));
              double number = value instanceof Number n ? n.doubleValue() : 0;
              slider(x, ry + 24, w - 40, (number - custom.min()) / (custom.max() - custom.min()));
              LockerUi.text(String.format(Locale.ROOT, "%.2f", number), x + w - 32, ry + 30 - 7 * .85, 7, LockerUi.MUTED, REGULAR);
            }
          }
        }
      }
      LockerUi.rect(x, ry + ROW, w, .5, LockerUi.HOVER);
    }
    GL11.glPopAttrib();
    if (dropdown instanceof CosmeticOptions.Custom custom) dropdownList(custom, x, dropdownY, w, mx, my);
  }

  /** One of Lunar's chips: tags on purple, colours on grey with a swatch. Returns the next chip's x. */
  private static double chip(double x, double y, String text, String color, boolean tag) {
    double textW = LockerUi.width(text, 6), w = 8 + textW + (color == null ? 0 : 9.5);
    LockerUi.rounded(x, y, w, 13, 3, tag ? CHIP_TAG : CHIP);
    double tx = x + 4;
    if (color != null) {
      LockerUi.rounded(tx, y + 3, 7, 7, 3.5, LockerFilter.swatch(color));
      tx += 9.5;
    }
    LockerUi.text(text, tx, y + 8.75 - 6 * .85, 6, tag ? CHIP_TAG_TEXT : LockerUi.MUTED);
    return x + w + 4;
  }

  /** Lunar's section caret: a small filled triangle, up while the section is open. */
  private static void caret(double cx, double cy, boolean down) {
    GL11.glPushAttrib(GL11.GL_ENABLE_BIT);
    GL11.glDisable(GL11.GL_TEXTURE_2D);
    LockerUi.color(LockerUi.TEXT);
    GL11.glBegin(GL11.GL_TRIANGLES);
    double d = down ? 1 : -1;
    GL11.glVertex2d(cx - 2.5, cy - d * 1.25);
    GL11.glVertex2d(cx + 2.5, cy - d * 1.25);
    GL11.glVertex2d(cx, cy + d * 1.25);
    GL11.glEnd();
    GL11.glPopAttrib();
  }

  private static String label(CosmeticOptions.Option option) {
    return switch (option) {
      case CosmeticOptions.Toggle toggle -> toggle.label();
      case CosmeticOptions.Height height -> "Height";
      case CosmeticOptions.Custom custom -> custom.label();
    };
  }

  /** Lunar's {@code canReset}: the value differs from the option's default. */
  private boolean isDefault(CosmeticOptions.Option option) {
    return switch (option) {
      case CosmeticOptions.Toggle toggle -> on(toggle) == (toggle.flag() != CosmeticSettings.Flag.CLOTH && toggle.flag() != CosmeticSettings.Flag.FLIP_ARM);
      case CosmeticOptions.Height height -> height.clamp(equipment.settings.heightOffset()) == 0;
      case CosmeticOptions.Custom custom -> Objects.equals(customValue(custom), custom.defaultValue());
    };
  }

  /** Lunar's checkbox: a rounded square, filled with a check when on. */
  private static void checkbox(double x, double y, boolean on, int mx, int my) {
    boolean over = LockerUi.hit(mx, my, (int) x, (int) y, 10, 10);
    LockerUi.rounded(x, y, 10, 10, 2, on ? 0xff5a5c69 : over ? LockerUi.HOVER : LockerUi.CARD);
    if (!on) return;
    GL11.glPushMatrix();
    GL11.glTranslated(x + 4, y + 7, 0);
    GL11.glRotated(-45, 0, 0, 1);
    LockerUi.rect(-.6, -2.8, 1.2, 2.8, LockerUi.TEXT);
    LockerUi.rect(-.6, -.6, 5.5, 1.2, LockerUi.TEXT);
    GL11.glPopMatrix();
  }

  private static void slider(double x, double y, double w, double fraction) {
    fraction = Math.max(0, Math.min(1, fraction));
    LockerUi.rounded(x, y + 2, w, 3, 1.5, LockerUi.CARD);
    LockerUi.rounded(x, y + 2, w * fraction, 3, 1.5, 0xff5a5c69);
    LockerUi.rounded(x + w * fraction - 3.5, y, 7, 7, 3.5, LockerUi.TEXT);
  }

  private static void dropdownBox(double x, double y, double w, String value, boolean open, int mx, int my) {
    double bw = Math.min(w, 100);
    boolean over = LockerUi.hit(mx, my, (int) x, (int) y, (int) bw, 12);
    LockerUi.rounded(x, y, bw, 12, 3, open || over ? LockerUi.HOVER : LockerUi.CARD);
    LockerUi.text(LockerUi.trim(value, bw - 16, 7), x + 5, y + 8.75 - 7 * .85, 7, LockerUi.TEXT);
    LockerUi.icon(open ? "chevron-up" : "chevron-down", x + bw - 9, y + 3.5, 5, LockerUi.MUTED);
  }

  private void dropdownList(CosmeticOptions.Custom custom, double x, double y, int w, int mx, int my) {
    double bw = Math.min(w, 100);
    LockerUi.rounded(x, y, bw, custom.choices().size() * 12 + 2, 3, LockerUi.CARD);
    for (int i = 0; i < custom.choices().size(); i++) {
      String choice = custom.choices().get(i);
      double cy = y + 1 + i * 12;
      if (LockerUi.hit(mx, my, (int) x, (int) cy, (int) bw, 12)) LockerUi.rect(x, cy, bw, 12, LockerUi.HOVER);
      LockerUi.text(LockerUi.trim(choice, bw - 10, 7), x + 5, cy + 8.75 - 7 * .85, 7, choice.equals(String.valueOf(customValue(custom))) ? LockerUi.TEXT : LockerUi.MUTED);
    }
  }

  /** Handles a press inside the panel; true if it hit something. */
  boolean click(int mx, int my, int x, int y, int w, int h) {
    double top = y - 10 + shift(), rows = top + DIVIDER;
    if (open instanceof CosmeticOptions.Custom custom) {
      int index = options.indexOf(custom);
      double listY = rows + index * ROW - offset + 34;
      for (int i = 0; i < custom.choices().size(); i++)
        if (LockerUi.hit(mx, my, x, (int) (listY + 1 + i * 12), (int) Math.min(w, 100), 12)) {
          open = null;
          change(custom, custom.choices().get(i));
          return true;
        }
      open = null;
    }
    if (LockerUi.hit(mx, my, x, (int) (top + 70), w, 16)) {
      collapsed = !collapsed;
      return true;
    }
    if (collapsed) return false;
    if (my < rows || my >= y + h) return false;
    double area = y + h - rows;
    for (int i = (int) (offset / ROW); i < Math.min(options.size(), (int) ((offset + area) / ROW) + 1); i++) {
      double ry = rows + i * ROW - offset;
      CosmeticOptions.Option option = options.get(i);
      if (!isDefault(option) && LockerUi.hit(mx, my, (int) (x + LockerUi.width(label(option), 8) + 3), (int) (ry + 7.5), 10, 10)) {
        reset(option);
        return true;
      }
      int rowY = (int) (ry + 20);
      switch (option) {
        case CosmeticOptions.Toggle toggle -> {
          if (!LockerUi.hit(mx, my, x, rowY, w, 14)) continue;
          boolean on = !on(toggle);
          if (toggle.flag() == CosmeticSettings.Flag.CLOTH && on && !Locker.plus()) {
            Toasts.show("Purchase Lunar+ to enable Cloth Cloaks!", true);
            return true;
          }
          commit(equipment.with(equipment.settings.with(toggle.flag(), on)), true);
          return true;
        }
        case CosmeticOptions.Height height -> {
          if (!LockerUi.hit(mx, my, x - 4, rowY, w - 32, 14)) continue;
          dragging = height;
          change(height, (mx - x) / (double) (w - 40));
          return true;
        }
        case CosmeticOptions.Custom custom -> {
          Object value = customValue(custom);
          switch (custom.type()) {
            case "boolean" -> {
              if (!LockerUi.hit(mx, my, x, rowY, w, 14)) continue;
              change(custom, !Boolean.TRUE.equals(value));
            }
            case "enum" -> {
              if (!LockerUi.hit(mx, my, x, rowY, (int) Math.min(w, 100), 14)) continue;
              open = custom;
            }
            default -> {
              if (!LockerUi.hit(mx, my, x - 4, rowY, w - 32, 14)) continue;
              dragging = custom;
              equipment = equipment.withOption(custom.id(), sliderValue(custom, (mx - x) / (double) (w - 40)));
              Locker.setEquipment(equipment, false);
            }
          }
          return true;
        }
      }
    }
    return false;
  }

  void released() {
    if (dragging != null) commit(equipment, true);
    dragging = null;
  }

  private boolean on(CosmeticOptions.Toggle toggle) {
    return equipment.settings.get(toggle.flag());
  }

  /** A wheel step of {@code units} (positive scrolls down), animated as Lunar's web UI scrolls. */
  void scrollBy(double units) {
    scroll.scrollBy(units);
  }

  /** Lunar's onReset: the option set back to its default, saved like any change. */
  private void reset(CosmeticOptions.Option option) {
    switch (option) {
      case CosmeticOptions.Toggle toggle -> commit(equipment.with(equipment.settings.with(toggle.flag(), !on(toggle))), true);
      case CosmeticOptions.Height height -> commit(equipment.with(equipment.settings.withHeight(0)), true);
      case CosmeticOptions.Custom custom -> change(custom, custom.defaultValue());
    }
  }

  private void change(CosmeticOptions.Height height, double fraction) {
    float value = height.clamp((float) (height.min() + Math.max(0, Math.min(1, fraction)) * (height.max() - height.min())));
    if (value != equipment.settings.heightOffset()) {
      equipment = equipment.with(equipment.settings.withHeight(value));
      changed = true;
      Locker.setEquipment(equipment, false);
    }
  }

  /** A GEK option: one metadata entry rewritten, every other entry kept. Sliders send when let go. */
  private void change(CosmeticOptions.Custom custom, Object value) {
    if (dragging == custom) {
      equipment = equipment.withOption(custom.id(), value);
      changed = true;
      Locker.setEquipment(equipment, false);
    } else commit(equipment.withOption(custom.id(), value), true);
  }

  private void commit(Equipped next, boolean send) {
    equipment = next;
    changed = true;
    Locker.setEquipment(next, send);
  }

  /** A slider position as the option's value: an INT rounds, a FLOAT keeps two places, as Lunar's input shows. */
  private static double sliderValue(CosmeticOptions.Custom custom, double fraction) {
    double value = custom.min() + Math.max(0, Math.min(1, fraction)) * (custom.max() - custom.min());
    return custom.type().equals("int") ? Math.round(value) : Math.round(value * 100) / 100d;
  }

  private Object customValue(CosmeticOptions.Custom custom) {
    Object value = equipment.options.get(custom.id());
    return value != null ? value : custom.defaultValue();
  }
}
