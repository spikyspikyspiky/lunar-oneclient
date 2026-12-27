package lunarviewer;

import static lunarviewer.LockerUi.Weight.*;

import java.util.*;
import org.lwjgl.opengl.GL11;

/** Saved skins are previewed locally; only the separate Apply button changes the account skin. */
final class SkinPanel {
  private String selected = "";
  /** Lunar's inline rename field (null when not renaming) and when its empty-name shake started (0: none). */
  private net.minecraft.client.gui.widget.TextFieldWidget rename;
  private long shakeAt;
  private int gx, gy, gw, gh, rx, rw, by, previewTopLast;
  /** How far the skin grid has scrolled (units), as Lunar's page scrolls. */
  private final SmoothScroll scroll = new SmoothScroll();
  /** Lunar's preview backdrops: Default (none), World, Nether, End; the image follows the cursor a little. */
  private static final String[] BACKDROPS = {"Default", "World", "Nether", "End"};
  private static final net.minecraft.resource.Identifier[] BACKDROP_IMAGES = {null,
      new net.minecraft.resource.Identifier("lunarviewer:locker/backdrops/overworld.jpg"),
      new net.minecraft.resource.Identifier("lunarviewer:locker/backdrops/nether.jpg"),
      new net.minecraft.resource.Identifier("lunarviewer:locker/backdrops/end.jpg")};
  private int backdrop;
  /** Where the backdrop sits, in CSS background-position percent, and when it last moved. */
  private double backdropX = 50, backdropY = 50;
  private long backdropAt;
  private final List<SkinTile> tiles = new ArrayList<>();

  private static final class SkinTile {
    final LunarSkins.Skin skin;
    final double x, y, w, h;

    SkinTile(LunarSkins.Skin skin, double x, double y, double w, double h) {
      this.skin = skin;
      this.x = x;
      this.y = y;
      this.w = w;
      this.h = h;
    }
  }

  /**
   * Lunar's Skin Changer: the cosmetic grid's cards (a star, the skin turned like a cosmetic mannequin, the name
   * below, "Equipped" on the skin you wear), and on the right the selected skin with Classic / Slim, Lunar's
   * warning, rename and Apply. {@code inGame} is false in the main-menu Locker, where Lunar leaves out the skin-update warning (Apply still works).
   */
  /** Lunar's name cut ({@code AK1}): the first {@code max} characters, then "..." when there were more. */
  static String cut(String name, int max) {
    return name.length() > max ? name.substring(0, max) + "..." : name;
  }

  /** Selects the first skin, as Lunar's tour does. */
  void selectFirst() {
    List<LunarSkins.Skin> skins = LunarSkins.list();
    if (!skins.isEmpty()) selected = skins.get(0).hash;
  }

  /** Whether the last draw listed no skins (the Locker then draws Lunar's empty state). */
  boolean empty;

  void draw(int mx, int my, int x, int y, int width, int height, int rightX, int rightWidth, int previewTop,
      int buttonY, boolean inGame) {
    gx = x;
    gy = y;
    gw = width;
    gh = height;
    rx = rightX;
    rw = rightWidth;
    by = buttonY;
    previewTopLast = previewTop;
    tiles.clear();
    List<LunarSkins.Skin> skins = LunarSkins.list();
    LunarSkins.Skin chosen = null;
    for (LunarSkins.Skin skin : skins) if (skin.hash.equals(selected)) chosen = skin;
    // Lunar previews the first skin when none is chosen or the chosen one is gone.
    if (chosen == null && !skins.isEmpty()) selected = (chosen = skins.get(0)).hash;
    // Lunar's Skin Changer field adds a skin by name or URL; it doesn't filter the list.
    int cols = LockerScreen.gridColumns(gw, false);
    if ((skins.size() + cols - 1) / cols * 117.5 - 5 > gh) cols = LockerScreen.gridColumns(gw, true);
    // Lunar's cards keep their height (175 CSS pixels of picture, 225 with the name) whatever their width.
    double cw = (gw - (cols - 1) * 5d) / cols, ch = 87.5, stride = 117.5;
    // Lunar's skin grid scrolls in the same container as its cosmetic grid (see LockerScreen.GRID_PADDING).
    double range = (skins.size() + cols - 1) / cols * stride - 5 - gh + LockerScreen.GRID_PADDING;
    scroll.limit(range);
    // Lunar marks the outfit's skin (or the one you wear) "Equipped"; Apply is off for the one you wear.
    String equipped = Locker.equippedSkin(), wearing = Locker.currentSkin();
    GL11.glPushAttrib(GL11.GL_SCISSOR_BIT);
    GL11.glEnable(GL11.GL_SCISSOR_TEST);
    PixelGrid grid = PixelGrid.current();
    double offset = grid == null ? scroll.offset() : scroll.offset(grid.scale());
    if (grid != null) {
      int top = (int) grid.toPixelY(gy), bottom = (int) grid.toPixelY(gy + gh);
      GL11.glScissor(0, net.minecraft.client.Minecraft.getInstance().height - bottom, 100000, bottom - top);
    }
    try {
      for (int i = (int) (offset / stride) * cols; i < Math.min(skins.size(), ((int) ((offset + gh) / stride) + 1) * cols); i++) {
        LunarSkins.Skin skin = skins.get(i);
        int xx = (int) (gx + (i % cols) * (cw + 5));
        double yy = gy + i / cols * stride - offset;
        boolean active = skin.hash.equals(selected), worn = skin.hash.equals(equipped);
        boolean over = my >= gy && my < gy + gh && LockerUi.hit(mx, my, xx, yy, (int) cw, (int) ch);
        if (active) LockerUi.rounded(xx - 1, yy - 1, cw + 2, ch + 2, 5, worn ? 0xff2fbf55 : 0xff8a8c96);
        else if (over) LockerUi.rounded(xx - 1, yy - 1, cw + 2, ch + 2, 5, worn ? 0xff156b2c : 0xff464752);
        LockerUi.rounded(xx, yy, cw, ch, 4, worn ? 0xff123016 : LockerUi.CARD);
        // Lunar's skin cards: the DEFAULT display at zoom 1.
        LockerPreview.drawSkin(LunarSkins.texture(skin), skin.slim, new LockerPreview.View(ModelDisplay.DEFAULT, xx, yy, cw, ch, 1));
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        LockerUi.icon(skin.favorite() ? "star" : "star-outline", xx + 4, yy + 4, 7, skin.favorite() ? 0xffffc53d : 0xffb1b3c0);
        if (worn) {
          LockerUi.rounded(xx, yy + ch - 12, cw, 12, 4, 0xb3006400);
          LockerUi.rect(xx, yy + ch - 12, cw, 5, 0xb3006400);
          double tw = LockerUi.width("Equipped", 6.5) + 8.5, tx = xx + (cw - tw) / 2d;
          LockerUi.icon("check-circle", tx, yy + ch - 9, 6, 0xff3dd68c);
          LockerUi.text("Equipped", tx + 8.5, yy + ch - 9, 6.5, 0xff3dd68c);
        }
        LockerUi.centered(LockerUi.trim(skin.name, cw - 10, 7), xx + cw / 2d, yy + ch + 5.5, 7, LockerUi.TEXT);
        if (tiles.isEmpty()) LockerTour.target("skinChangerTour3", xx, yy, cw, ch);
        tiles.add(new SkinTile(skin, xx, yy, (int) cw, (int) ch));
      }
    } finally {
      GL11.glPopAttrib();
    }
    LockerScreen.scrollbar(gx + gw + 3, gy, gh, range, offset);
    empty = skins.isEmpty();
    int ph = by - 8 - previewTop;
    LockerUi.rect(rx, previewTop - 3, rw, ph + 3, LockerUi.PANEL);
    drawBackdrop(mx, my, previewTop, ph);
    if (chosen == null) {
      LockerUi.rounded(rx, by, rw, 19, 4, LockerUi.PANEL);
      LockerScreen.hint("Select a skin to preview it", rx, by, rw);
      return;
    }
    // Lunar's Skin Changer preview: the DUMMY display at 0.65, as the loadout preview.
    // Lunar's model stands smaller than the loadout's (290 of 580 CSS pixels, centred 382 down) to leave room for
    // the name and the Classic / Slim switch under it.
    LockerPreview.drawSkin(LunarSkins.texture(chosen), chosen.slim, new LockerPreview.View(ModelDisplay.DUMMY, rx, previewTop + 17.5, rw, ph * .887, LockerScreen.PREVIEW_ZOOM));
    GL11.glDisable(GL11.GL_DEPTH_TEST);
    // Lunar's name and Classic / Slim switch sit under the model (side by side at 1280x720).
    double nameY = previewTop + 204.5;
    LockerUi.centeredBold(cut(chosen.name, 16), rx + rw / 2d, nameY, 8, LockerUi.TEXT);
    // Lunar's Classic / Slim switch.
    double sx = rx + rw / 2d - 30, sy = nameY + 16;
    LockerUi.rounded(sx, sy, 60, 14, 4, LockerUi.CARD);
    LockerTour.target("skinChangerTour5", sx, sy, 60, 14);
    LockerUi.rounded(chosen.slim ? sx + 37 : sx + 2, sy + 2, chosen.slim ? 21 : 33, 10, 3, 0xff2f303b);
    LockerUi.centered("Classic", sx + 18.5, sy + 3.5, 7, chosen.slim ? LockerUi.MUTED : LockerUi.TEXT);
    LockerUi.centered("Slim", sx + 47.5, sy + 3.5, 7, chosen.slim ? LockerUi.TEXT : LockerUi.MUTED);
    boolean already = chosen.hash.equals(wearing);
    // Lunar warns only in game, and only while the selected skin isn't the one you wear.
    if (inGame && !already) {
      String warning = "Others may not see your new skin instantly!";
      double ww = LockerUi.width(warning, 6) + 20, wx = rx + (rw - ww) / 2, wy = previewTop + ph - 24;
      LockerUi.rounded(wx, wy, ww, 13, 3, 0xff36291d);
      Toasts.triangle(wx + 5, wy + 3.5, 0xffffc53d, 0xff36291d, .5);
      LockerUi.text(warning, wx + 14, wy + 3.5, 6, 0xffffc53d);
      // Lunar's tooltip above the chip.
      if (LockerUi.hit(mx, my, (int) wx, (int) wy, (int) ww, 13)) {
        String tip = "You will need to reconnect to the server to update your skin for other players";
        List<String> lines = LockerUi.wrap(tip, 150, 6, REGULAR, 3);
        double widest = 0;
        for (String line : lines) widest = Math.max(widest, LockerUi.width(line, 6, REGULAR));
        double tw = widest, bx = wx + ww / 2 - (tw + 12) / 2, bh = lines.size() * 9 + 8, by2 = wy - bh - 4;
        tooltip = () -> {
          LockerUi.rounded(bx, by2, tw + 12, bh, 4, 0xff0c0d12);
          for (int i = 0; i < lines.size(); i++) LockerUi.text(lines.get(i), bx + 6, by2 + 5 + i * 9, 6, LockerUi.MUTED, REGULAR);
        };
      }
    }
    if (rename != null) {
      drawRename(mx, my);
      if (tooltip != null) tooltip.run();
      tooltip = null;
      return;
    }
    boolean pencil = LockerUi.hit(mx, my, rx, by - 1, 20, 20);
    LockerUi.rounded(rx, by - 1, 20, 20, 4, pencil ? BUTTON_HOVER : BUTTON);
    LockerUi.icon("edit", rx + 6, by + 5, 8, pencil ? HOVER_ICON : LockerUi.MUTED);
    LockerTour.target("skinChangerTour4", rx + 25, by, rw - 25, 19);
    boolean over = !already && LockerUi.hit(mx, my, rx + 25, by, rw - 25, 19);
    LockerUi.rounded(rx + 25, by - 1, rw - 25, 22, 4, already ? 0x4036291d : over ? APPLY_HOVER : APPLY);
    String label = already ? "Already Applied" : "Apply";
    int color = already ? 0x80ffc53d : LockerUi.GREEN;
    double lw = LockerUi.width(label, 8, true) + 11, lx = rx + 25 + (rw - 25 - lw) / 2;
    if (already) Toasts.triangle(lx, by + 5, color, 0xff22232c, .6);
    else LockerUi.icon("check-circle", lx, by + 5.5, 7.5, color);
    LockerUi.text(label, lx + 11, by + 5.5, 8, color, true);
    if (tooltip != null) tooltip.run();
    tooltip = null;
  }

  /**
   * Lunar's lg buttons, measured: icon buttons 40 px from one unit above {@code by}, {@code space-alpha-3} (hover
   * {@code -5}); the text button 44 px, {@code emerald-green-alpha-3} (hover {@code -4}). These are the colours they
   * make over the panel, opaque: an 8% fill would vanish under Minecraft's alpha test.
   */
  private static final int BUTTON = 0xff252631, BUTTON_HOVER = 0xff333440, HOVER_ICON = 0xffedeef3, APPLY = 0xff14301b,
      APPLY_HOVER = 0xff12401d;

  /** Lunar's rename bar ({@code bc} while editing): the name field (its search icon, "Name"), then ✓ and ✕. */
  private static final double RENAME_BUTTON = 20, RENAME_GAP = 5;

  private void drawRename(int mx, int my) {
    double fieldW = rw - 2 * (RENAME_BUTTON + RENAME_GAP);
    double[] shake = shake(System.nanoTime() - shakeAt);
    double fx = rx + shake[0], fy = by - .5 + shake[1];
    LockerUi.rounded(fx, fy, fieldW, 21, 4, LockerUi.CARD);
    LockerUi.icon("search-field", fx + 6, fy + 7.25, 6.5, LockerUi.MUTED);
    String text = rename.getText();
    double tx = fx + 16.5, maxW = fieldW - 22.5;
    if (text.isEmpty()) LockerUi.text("Name", tx, fy + 7, 7, 0xff797b87, REGULAR);
    else {
      // The field shows the end of a long name, as an input scrolled to its caret.
      String shown = text;
      while (shown.length() > 1 && LockerUi.width(shown, 7, REGULAR) > maxW) shown = shown.substring(1);
      LockerUi.text(shown, tx, fy + 7, 7, LockerUi.MUTED, REGULAR);
      tx += LockerUi.width(shown, 7, REGULAR);
    }
    if (rename.isFocused() && System.currentTimeMillis() / 530 % 2 == 0) LockerUi.rect(tx + .5, fy + 6, .5, 9, LockerUi.MUTED);
    double ok = rx + fieldW + RENAME_GAP, cancel = ok + RENAME_BUTTON + RENAME_GAP;
    boolean overOk = LockerUi.hit(mx, my, (int) ok, by - 1, (int) RENAME_BUTTON, 20), overCancel = LockerUi.hit(mx, my, (int) cancel, by - 1, (int) RENAME_BUTTON, 20);
    LockerUi.rounded(ok, by - 1, RENAME_BUTTON, 20, 4, overOk ? BUTTON_HOVER : BUTTON);
    LockerUi.icon("tick-circle", ok + 5.5, by + 4.5, 9, overOk ? HOVER_ICON : LockerUi.MUTED);
    LockerUi.rounded(cancel, by - 1, RENAME_BUTTON, 20, 4, overCancel ? BUTTON_HOVER : BUTTON);
    LockerUi.icon("cross", cancel + 5.5, by + 4.5, 9, overCancel ? HOVER_ICON : LockerUi.MUTED);
  }

  /**
   * Lunar's {@code shake} keyframes (index.css, 0.3 s, CSS {@code ease} per step), in layout units (two CSS pixels each)
   * for {@code nanos} since the shake started; none once it's over.
   */
  static double[] shake(long nanos) {
    double[][] frames = {{0, 0}, {-5, 4}, {7, -4}, {-7, -6}, {6, 4}, {-4, 8}, {5, -5}, {-5, 6}, {4, -6}, {-3, 2}, {0, 0}};
    double t = nanos / 300e6;
    if (t <= 0 || t >= 1) return new double[] {0, 0};
    int i = (int) (t * 10);
    double f = LockerUi.cubicBezier(.25, .1, .25, 1, t * 10 - i);
    return new double[] {(frames[i][0] + (frames[i + 1][0] - frames[i][0]) * f) / 2, (frames[i][1] + (frames[i + 1][1] - frames[i][1]) * f) / 2};
  }

  /** Lunar's {@code onRename}: an empty name shakes the field; any other renames the selected skin and closes it. */
  private void confirmRename() {
    if (rename.getText().isEmpty()) {
      shakeAt = System.nanoTime();
      return;
    }
    LunarSkins.rename(selected, rename.getText());
    rename = null;
  }

  private void startRename(String name) {
    rename = new net.minecraft.client.gui.widget.TextFieldWidget(7, net.minecraft.client.Minecraft.getInstance().textRenderer, rx, by, rw, 18);
    rename.setMaxLength(Integer.MAX_VALUE);  // Lunar's field has no limit
    rename.setText(name);
    rename.setFocused(false);  // Lunar's field has no autoFocus: typing needs a click on it first
    shakeAt = 0;
  }

  /** A tooltip drawn last, over the panel (the warning chip's). */
  private Runnable tooltip;

  /**
   * The chosen backdrop over the preview, as Lunar's CSS draws it: cover-sized, its position 50% plus a fifth of the
   * cursor's offset from the middle (easing there over about 0.2 s), then the Default / World / Nether / End tabs.
   */
  private void drawBackdrop(int mx, int my, int previewTop, int ph) {
    long now = System.nanoTime();
    double dt = backdropAt == 0 ? 0 : Math.min(.1, (now - backdropAt) / 1e9);
    backdropAt = now;
    boolean inside = LockerUi.hit(mx, my, rx, previewTop, rw, ph);
    double targetX = inside ? 50 + ((mx - rx) * 100d / rw - 50) * .2 : 50;
    double targetY = inside ? 50 + ((my - previewTop) * 100d / ph - 50) * .2 : 50;
    double ease = 1 - Math.exp(-dt / .06);
    backdropX += (targetX - backdropX) * ease;
    backdropY += (targetY - backdropY) * ease;
    if (BACKDROP_IMAGES[backdrop] != null)
      LockerUi.cover(BACKDROP_IMAGES[backdrop], rx, previewTop, rw, ph, 960 / 540d, backdropX / 100, backdropY / 100);
    double total = 5;
    for (String tab : BACKDROPS) total += LockerUi.width(tab, 7) + 8;
    // Lunar's bar sits 22.5 below the outfit card's top whatever its height (over a two-line name's bottom edge).
    double tx = rx + (rw - total) / 2, ty = previewTop - 4.5;
    LockerUi.rounded(tx, ty, total, 18, 5, LockerUi.CARD);
    tx += 2.5;
    for (int i = 0; i < BACKDROPS.length; i++) {
      double tw = LockerUi.width(BACKDROPS[i], 7) + 8;
      if (i == backdrop) LockerUi.rounded(tx, ty + 2, tw, 14, 4, 0xff2f313b);
      boolean over = LockerUi.hit(mx, my, (int) tx, (int) ty + 2, (int) tw, 14);
      LockerUi.text(BACKDROPS[i], tx + 4, ty + 5.5, 7, i == backdrop || over ? LockerUi.TEXT : LockerUi.MUTED);
      tx += tw;
    }
  }

  /** The backdrop tab under (x, y), or -1. */
  private int backdropTab(int x, int y) {
    double total = 5;
    for (String tab : BACKDROPS) total += LockerUi.width(tab, 7) + 8;
    double tx = rx + (rw - total) / 2 + 2.5, ty = previewTopLast - 2.5;
    for (int i = 0; i < BACKDROPS.length; i++) {
      double tw = LockerUi.width(BACKDROPS[i], 7) + 8;
      if (LockerUi.hit(x, y, (int) tx, (int) ty, (int) tw, 14)) return i;
      tx += tw;
    }
    return -1;
  }

  /** The skin card under (x, y), for the Locker's right-click menu; null if none. */
  LunarSkins.Skin skinAt(int x, int y) {
    if (y < gy || y >= gy + gh) return null;
    for (SkinTile tile : tiles) if (LockerUi.hit(x, y, tile.x, tile.y, tile.w, tile.h)) return tile.skin;
    return null;
  }

  /** Clicks inside the panel. */
  boolean click(int x, int y) {
    if (rename != null) rename.setFocused(false);
    int tab = backdropTab(x, y);
    if (tab >= 0) {
      if (tab != backdrop) LockerUi.click();
      backdrop = tab;
      return true;
    }
    // Cards scrolled past the grid's edges take no clicks there.
    for (SkinTile tile : y >= gy && y < gy + gh ? tiles : List.<SkinTile>of()) {
      if (LockerUi.hit(x, y, tile.x + 2, tile.y + 2, 11, 11)) {
        LunarSkins.favorite(tile.skin.hash);
        return true;
      }
      if (LockerUi.hit(x, y, tile.x, tile.y, tile.w, tile.h)) {
        // Lunar's card toggles the selection; with none, its effect picks the first skin again. While renaming, the
        // field takes the clicked skin's name.
        selected = tile.skin.hash.equals(selected) ? "" : tile.skin.hash;
        if (rename != null) rename.setText(tile.skin.name);
        return true;
      }
    }
    if (selected.isEmpty()) return false;
    if (rename != null) {
      double fieldW = rw - 2 * (RENAME_BUTTON + RENAME_GAP), ok = rx + fieldW + RENAME_GAP;
      boolean field = LockerUi.hit(x, y, rx, by, (int) fieldW, 19);
      rename.setFocused(field);
      if (LockerUi.hit(x, y, (int) ok, by, (int) RENAME_BUTTON, 19)) confirmRename();
      else if (LockerUi.hit(x, y, (int) (ok + RENAME_BUTTON + RENAME_GAP), by, (int) RENAME_BUTTON, 19)) rename = null;
      else return field;
      return true;
    }
    if (LockerUi.hit(x, y, rx, by, 20, 19)) {
      for (LunarSkins.Skin skin : LunarSkins.list()) if (skin.hash.equals(selected)) startRename(skin.name);
      return true;
    }
    if (LockerUi.hit(x, y, rx + 25, by, rw - 25, 19)) {
      LunarSkins.apply(selected);
      return true;
    }
    for (LunarSkins.Skin skin : LunarSkins.list())
      if (skin.hash.equals(selected)) {
        // Where draw puts Lunar's switch: 16 under the name, 204.5 under the preview's top.
        double sx = rx + rw / 2d - 30;
        int sy = (int) (previewTopLast + 204.5 + 16);
        if (LockerUi.hit(x, y, (int) sx, sy, 34, 14) && skin.slim) LunarSkins.setSlim(selected, false);
        else if (LockerUi.hit(x, y, (int) sx + 35, sy, 25, 14) && !skin.slim) LunarSkins.setSlim(selected, true);
        else continue;
        return true;
      }
    return false;
  }

  void remove(String hash) {
    LunarSkins.remove(hash);
  }

  /** The skin card menu's Rename ({@code onRename}): selects the skin and opens the field with its name. */
  void rename(String hash) {
    selected = hash;
    for (LunarSkins.Skin skin : LunarSkins.list()) if (skin.hash.equals(selected)) startRename(skin.name);
  }

  /** Typing goes to the rename field; Enter renames (Lunar's onEnter). Esc isn't the field's, so it closes the Locker. */
  boolean keyTyped(char character, int key) {
    if (rename == null || !rename.isFocused() || key == org.lwjgl.input.Keyboard.KEY_ESCAPE) return false;
    if (key == org.lwjgl.input.Keyboard.KEY_RETURN || key == org.lwjgl.input.Keyboard.KEY_NUMPADENTER) {
      confirmRename();
      return true;
    }
    rename.keyPressed(character, key);
    return true;
  }

  /** A wheel step of {@code units} (positive scrolls down), animated as Lunar's web UI scrolls. */
  void scrollBy(double units) {
    scroll.scrollBy(units);
  }
}
