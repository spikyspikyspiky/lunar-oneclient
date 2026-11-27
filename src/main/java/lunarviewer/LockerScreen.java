package lunarviewer;

import java.util.*;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

/** Native Locker layout: category sidebar, owned items and a separate equipped panel. */
public final class LockerScreen extends GuiScreen {
  private static final String[] CATEGORIES = {
    "all",
    "cloak",
    "headwear",
    "pet",
    "bodywear",
    "aura",
    "suit",
    "emote",
    "jam",
    "skin",
    "plus",
    "badge",
    "outfit"
  };
  private static final String[] LABELS = {
    "Cosmetics",
    "Cloaks",
    "Headwear",
    "Pets",
    "Bodywear",
    "Auras",
    "Suits",
    "Emotes",
    "Jams",
    "Skin Changer",
    "Lunar+",
    "Badges",
    "Outfits"
  };
  private String category = "emote";
  private final SkinPanel skins = new SkinPanel();
  private GuiTextField search;
  private int x, y, w, h, side, right, gridX, gridW, bodyY, bodyH, scroll, page;
  private boolean reverse, settings, help;
  private double uiScale = 1;
  private net.minecraft.client.shader.ShaderGroup blur;
  private Locker.Item selected, pressed;
  private int pressedSlot, pressX, pressY;
  private long lastClick, hoverStart;
  private int hoveredSlot;
  private long slotHoverStart;
  private Locker.Item lastItem, hover;
  private long cacheUntil;
  private String cacheQuery = "", cacheCategory = "";
  private boolean cacheReverse;
  private List<Locker.Item> cachedItems = Collections.emptyList();
  private final Map<String, Integer> counts = new HashMap<>();
  private final List<Tile> tiles = new ArrayList<Tile>();

  private static final class Tile {
    final Locker.Item item;
    final int x, y, w, h, slot;

    Tile(Locker.Item item, int x, int y, int w, int h, int slot) {
      this.item = item;
      this.x = x;
      this.y = y;
      this.w = w;
      this.h = h;
      this.slot = slot;
    }
  }

  public LockerScreen() {}

  public LockerScreen(boolean settings) {
    this.settings = settings;
  }

  public boolean doesGuiPauseGame() {
    return false;
  }

  public void initGui() {
    String value = search == null ? "" : search.getText();
    uiScale = LockerUi.screenScale(width, height);
    w = 628;
    h = 334;
    x = (int) ((width / uiScale - w) / 2);
    y = (int) ((height / uiScale - h) / 2);
    side = 120;
    right = 175;
    gridX = x + 138;
    gridW = 295;
    bodyY = y + 36;
    bodyH = h - 46;
    search = new GuiTextField(0, fontRendererObj, gridX + 53, y + 10, gridW - 102, 18);
    search.setEnableBackgroundDrawing(false);
    search.setTextColor(LockerUi.TEXT);
    search.setMaxStringLength(80);
    search.setText(value);
    Keyboard.enableRepeatEvents(true);
    if (blur == null && mc.entityRenderer.getShaderGroup() == null) {
      try {
        for (java.lang.reflect.Method method :
            net.minecraft.client.renderer.EntityRenderer.class.getDeclaredMethods())
          if (method.getParameterTypes().length == 1
              && method.getParameterTypes()[0] == net.minecraft.util.ResourceLocation.class
              && method.getReturnType() == void.class) {
            method.setAccessible(true);
            method.invoke(
                mc.entityRenderer,
                new net.minecraft.util.ResourceLocation("shaders/post/blur.json"));
            blur = mc.entityRenderer.getShaderGroup();
            break;
          }
      } catch (Exception unsupported) {
      }
    }
  }

  private List<Locker.Item> items() {
    long now = System.currentTimeMillis();
    boolean expired = now >= cacheUntil;
    if (expired) {
      counts.clear();
      for (String key : CATEGORIES) {
        int count = 0;
        for (Locker.Item item : Locker.items(key, "")) if (Locker.owns(item)) count++;
        counts.put(key, count);
      }
      cacheUntil = now + 750;
    }
    String query = search.getText();
    if (expired
        || !query.equals(cacheQuery)
        || !category.equals(cacheCategory)
        || reverse != cacheReverse) {
      List<Locker.Item> result = new ArrayList<>();
      for (Locker.Item item : Locker.items(category, query))
        if (Locker.owns(item)) result.add(item);
      result.sort((a, b) -> (reverse ? -1 : 1) * a.name.compareToIgnoreCase(b.name));
      cachedItems = result;
      cacheQuery = query;
      cacheCategory = category;
      cacheReverse = reverse;
    }
    return cachedItems;
  }

  public void drawScreen(int mx, int my, float partial) {
    GL11.glPushMatrix();
    try {
      GL11.glScaled(uiScale, uiScale, 1);
      drawLocker((int) (mx / uiScale), (int) (my / uiScale), partial);
    } finally {
      GL11.glPopMatrix();
    }
  }

  private void drawLocker(int mx, int my, float partial) {
    tiles.clear();
    items();
    LockerUi.rect(0, 0, width / uiScale, height / uiScale, 0x33000000);
    LockerUi.rounded(x, y, w, h, 6, LockerUi.BG);
    LockerUi.icon("logo", x + 10, y + 11, 12, LockerUi.TEXT);
    LockerUi.text("Locker", x + 26, y + 10, 12, LockerUi.TEXT, true);
    LockerUi.icon("settings", x + 110, y + 13, 8, settings ? LockerUi.TEXT : LockerUi.MUTED);
    LockerUi.icon("more", x + 122, y + 13, 7, LockerUi.MUTED);
    int rowH = 19;
    for (int i = 0; i < CATEGORIES.length; i++) {
      int yy = y + 32 + i * rowH;
      boolean active = !settings && category.equals(CATEGORIES[i]);
      if (active || LockerUi.hit(mx, my, x + 10, yy, side, 18))
        LockerUi.rounded(x + 10, yy, side, 18, 4, LockerUi.CARD);
      int indent = i > 0 && i < 7 ? 8 : 0;
      LockerUi.icon(
          CATEGORIES[i].equals("plus") ? "logo" : CATEGORIES[i],
          x + 16 + indent,
          yy + 4,
          10,
          0x80ffffff);
      double textX = x + 30 + indent;
      LockerUi.text(LABELS[i], textX, yy + 5, 8, LockerUi.MUTED);
      int count = counts.getOrDefault(CATEGORIES[i], 0);
      if (!CATEGORIES[i].equals("jam")
          && !CATEGORIES[i].equals("plus")
          && !CATEGORIES[i].equals("skin"))
        LockerUi.text(
            "(" + count + ")", textX + LockerUi.width(LABELS[i], 8) + 2, yy + 5.5, 7, 0xff797b87);
      if (i == 0 || i == 7) LockerUi.centered("^", x + 119, yy + 6, 7, 0xff797b87);
    }
    LockerUi.rounded(
        x + 10,
        y + h - 28,
        side,
        18,
        4,
        LockerUi.hit(mx, my, x + 10, y + h - 28, side, 18) ? 0xff45125d : 0xff341444);
    LockerUi.icon("shop", x + 39, y + h - 23, 8, 0xffe093ff);
    LockerUi.text(
        "Shop " + (category.equals("emote") ? "Emotes" : "Cosmetics"),
        x + 51,
        y + h - 24,
        8,
        0xffe093ff,
        true);
    int rx = x + w - right - 10;
    LockerUi.rounded(rx, y + 10, right - 23, 18, 4, LockerUi.CARD);
    LockerUi.icon("help", rx + 62, y + 15, 8, LockerUi.MUTED);
    LockerUi.text("Help", rx + 74, y + 14, 8, LockerUi.MUTED, true);
    LockerUi.rounded(
        x + w - 28,
        y + 10,
        18,
        18,
        4,
        LockerUi.hit(mx, my, x + w - 28, y + 10, 18, 18) ? LockerUi.HOVER : LockerUi.CARD);
    LockerUi.centered("×", x + w - 19, y + 11, 13, LockerUi.MUTED);
    if (help) {
      LockerUi.rounded(gridX, bodyY, w - side - 32, bodyH, 5, LockerUi.PANEL);
      LockerUi.text("Using your Locker", gridX + 14, bodyY + 16, 15, LockerUi.TEXT);
      String[] lines = {
        "Browse and search items owned by your account.",
        "Click a cosmetic or badge to equip it.",
        "Right-click an equipped cosmetic for its settings.",
        "Double-click an emote to add it to your wheel.",
        "Drag emotes into slots; drag slots to move or swap.",
        "Right-click a slot, or drag it out, to remove it.",
        "Click a jam to preview; drag it onto an emote to attach.",
        "Hold your wheel key, point at an emote, then release."
      };
      for (int i = 0; i < lines.length; i++)
        LockerUi.text(lines[i], gridX + 14, bodyY + 49 + i * 24, 10, LockerUi.MUTED);
      return;
    }
    if (settings) {
      drawSettings(mx, my);
      return;
    }
    LockerUi.rounded(gridX, y + 10, gridW - 44, 18, 4, LockerUi.CARD);
    String filter = category.equals("emote") ? "All Emotes" : categoryLabel();
    LockerUi.icon(
        category.equals("plus") ? "logo" : category, gridX + 6, y + 16, 6, LockerUi.MUTED);
    LockerUi.text(LockerUi.trim(filter, 39, 6), gridX + 14, y + 16, 6, LockerUi.TEXT);
    LockerUi.rect(gridX + 49, y + 16, .5, 6, LockerUi.HOVER);
    if (search.getText().isEmpty() && !search.isFocused())
      LockerUi.text(
          category.equals("skin") ? "Username or texture URL..." : "Search...",
          gridX + 54,
          y + 16,
          6,
          LockerUi.MUTED);
    if (!search.getText().isEmpty())
      LockerUi.text(
          LockerUi.trim(search.getText(), gridW - 108, 6), gridX + 54, y + 16, 6, LockerUi.TEXT);
    if (search.isFocused() && (System.currentTimeMillis() / 500) % 2 == 0) {
      double caret = LockerUi.width(search.getText().substring(0, search.getCursorPosition()), 6);
      LockerUi.rect(gridX + 54 + Math.min(caret, gridW - 110), y + 15, .5, 8, LockerUi.TEXT);
    }
    LockerUi.rounded(
        gridX + gridW - 40,
        y + 10,
        40,
        18,
        4,
        LockerUi.hit(mx, my, gridX + gridW - 40, y + 10, 40, 18) ? LockerUi.HOVER : LockerUi.CARD);
    LockerUi.centeredBold(
        category.equals("skin") ? "Add" : reverse ? "Z-A" : "A-Z",
        gridX + gridW - 20,
        y + 16,
        6,
        LockerUi.MUTED);
    if (category.equals("skin")) {
      skins.draw(mx, my, gridX, bodyY, gridW, bodyH, x + w - right - 10, right, search.getText());
    } else if (category.equals("plus")) {
      int i = 0;
      for (int color : Locker.plusColors()) {
        int cx = gridX + (i % 3) * (gridW / 3), cy = bodyY + (i / 3) * 60;
        LockerUi.rounded(cx, cy, gridW / 3 - 7, 52, 5, LockerUi.CARD);
        LockerUi.centered("+", cx + (gridW / 3 - 7) / 2d, cy + 10, 30, 0xff000000 | color);
        tiles.add(
            new Tile(
                new Locker.Item(Locker.Kind.BADGE, color, "Lunar+", "plus"),
                cx,
                cy,
                gridW / 3 - 7,
                52,
                -1));
        i++;
      }
      if (i == 0)
        LockerUi.text("No Lunar+ colors available", gridX, bodyY + 18, 11, LockerUi.MUTED);
    } else if (category.equals("outfit")) {
      drawOutfits(mx, my);
    } else {
      drawGrid(mx, my);
    }
    if (!category.equals("skin")) drawEquipped(mx, my);
    if (pressed != null && Math.hypot(mx - pressX, my - pressY) > 5) {
      LockerUi.rounded(
          mx + 9,
          my + 10,
          Math.min(140, (int) LockerUi.width(pressed.name, 9) + 14),
          22,
          4,
          0xf03d4050);
      LockerUi.text(pressed.name, mx + 16, my + 16, 9, LockerUi.TEXT);
    }
  }

  private void drawGrid(int mx, int my) {
    if (category.equals("jam")) {
      drawJams(mx, my);
      return;
    }
    List<Locker.Item> all = items();
    int cellW = 88, cellH = 106, stride = 112;
    int visible = Math.max(1, bodyH / stride);
    int rows = (all.size() + 2) / 3;
    scroll = Math.max(0, Math.min(scroll, Math.max(0, rows - visible)));
    int end = Math.min(all.size(), (scroll + visible + 1) * 3);
    Locker.Item nextHover = null;
    // The third row remains partially visible, as in Lunar's scrolling inventory.
    GL11.glPushAttrib(GL11.GL_SCISSOR_BIT);
    GL11.glEnable(GL11.GL_SCISSOR_TEST);
    double pixels = uiScale * mc.displayWidth / width;
    GL11.glScissor(
        (int) (gridX * pixels),
        (int) (mc.displayHeight - (bodyY + bodyH) * pixels),
        (int) (gridW * pixels),
        (int) (bodyH * pixels));
    try {
      for (int i = scroll * 3; i < end; i++) {
        Locker.Item item = all.get(i);
        int xx = gridX + 4 + (i % 3) * 94, yy = bodyY + (i / 3 - scroll) * stride;
        boolean over = my < bodyY + bodyH && LockerUi.hit(mx, my, xx, yy, cellW, cellH);
        if (over) nextHover = item;
        drawTile(item, xx, yy, cellW, cellH, over, -1);
        tiles.add(new Tile(item, xx, yy, cellW, Math.min(cellH, bodyY + bodyH - yy), -1));
      }
    } finally {
      GL11.glPopAttrib();
    }
    if (!same(nextHover, hover)) {
      hover = nextHover;
      hoverStart = System.nanoTime();
    }
    if (all.isEmpty()) {
      String problem = Locker.problem();
      if (problem != null) {
        // "Couldn't sign in to Lunar: <reason>" reads as a heading with the reason below it.
        int split = problem.indexOf(": ");
        String heading = split < 0 ? problem : problem.substring(0, split);
        LockerUi.centered(heading, gridX + gridW / 2d, bodyY + bodyH / 2d - 8, 12, LockerUi.TEXT);
        if (split >= 0)
          LockerUi.centered(
              LockerUi.trim(problem.substring(split + 2), gridW - 16, 9),
              gridX + gridW / 2d,
              bodyY + bodyH / 2d + 9,
              9,
              LockerUi.MUTED);
      } else
        LockerUi.centered(
            search.getText().isEmpty()
                ? "You don't own any " + categoryLabel().toLowerCase() + " yet"
                : "No matching items",
            gridX + gridW / 2d,
            bodyY + bodyH / 2d,
            12,
            LockerUi.TEXT);
    }
    if (rows > visible) {
      double track = bodyH, thumb = track * visible / rows;
      LockerUi.rounded(gridX + gridW - 5, bodyY, 2, track, 1, LockerUi.CARD);
      LockerUi.rounded(
          gridX + gridW - 5,
          bodyY + (track - thumb) * scroll / (rows - visible),
          2,
          thumb,
          1,
          0xff383a44);
    }
  }

  private void drawJams(int mx, int my) {
    List<Locker.Item> all = items();
    int rows = Math.max(1, bodyH / 68);
    scroll = Math.max(0, Math.min(scroll, Math.max(0, all.size() - rows)));
    for (int i = scroll; i < Math.min(all.size(), scroll + rows); i++) {
      Locker.Item item = all.get(i);
      int yy = bodyY + (i - scroll) * 68;
      boolean over = LockerUi.hit(mx, my, gridX, yy, gridW, 62);
      LockerUi.rounded(gridX, yy, gridW, 62, 4, over ? LockerUi.HOVER : LockerUi.CARD);
      net.minecraft.util.ResourceLocation art = LunarJams.thumbnail(item.id);
      if (art != null) LockerUi.texture(art, gridX + 7, yy + 7, 47, 47, 0, 1);
      LockerUi.text(
          LockerUi.trim(item.name, gridW - 68, 10), gridX + 63, yy + 12, 10, LockerUi.TEXT);
      LunarJams.Jam jam = LunarJams.metadata(item.id);
      if (jam != null)
        LockerUi.text(
            LockerUi.trim(jam.artist + " - " + jam.song, gridW - 68, 8),
            gridX + 63,
            yy + 29,
            8,
            LockerUi.MUTED);
      LockerUi.text(
          Locker.equipped(item) ? "Attached" : "Click to preview",
          gridX + 63,
          yy + 45,
          8,
          Locker.equipped(item) ? LockerUi.GREEN : LockerUi.MUTED);
      tiles.add(new Tile(item, gridX, yy, gridW, 62, -1));
    }
    if (all.isEmpty()) {
      String problem = Locker.problem();
      LockerUi.text(
          problem == null ? "You don't own any Jams..." : LockerUi.trim(problem, gridW, 12),
          gridX,
          bodyY + 30,
          12,
          LockerUi.MUTED);
    }
  }

  private void drawTile(Locker.Item item, int xx, int yy, int ww, int hh, boolean over, int slot) {
    boolean equipped = item != null && Locker.equipped(item);
    boolean inventory = slot < 0;
    int pictureH = inventory ? ww : hh;
    int background = inventory && equipped ? 0xff123016 : LockerUi.CARD;
    if (over)
      LockerUi.rounded(
          xx - 1, yy - 1, ww + 2, pictureH + 2, 5, equipped && inventory ? 0xff156b2c : 0xff464752);
    LockerUi.rounded(xx, yy, ww, pictureH, 4, background);
    if (slot > 0) LockerUi.text(String.valueOf(slot), xx + 3.5, yy + 2.25, 6, 0xff797b87, true);
    if (item == null) return;
    if (slot > 0 && over && hoveredSlot != slot) {
      hoveredSlot = slot;
      slotHoverStart = System.nanoTime();
    }
    float elapsed =
        over ? (System.nanoTime() - (slot > 0 ? slotHoverStart : hoverStart)) / 50000000f : 0;
    LockerPreview.draw(
        item,
        xx + ww / 2,
        yy + pictureH - (inventory ? 6 : 2),
        Math.max(12, (int) (pictureH * .43f)),
        elapsed);
    GL11.glDisable(GL11.GL_DEPTH_TEST);
    if (inventory) {
      LockerUi.icon("help", xx + 4, yy + 4, 7, 0xff5e606c);
      LockerUi.centeredBold(
          LockerUi.trim(item.name, ww - 4, 7), xx + ww / 2d, yy + pictureH + 5, 7, LockerUi.TEXT);
      if (equipped) {
        LockerUi.rounded(xx, yy + pictureH - 11, ww, 11, 4, 0xff005b09);
        LockerUi.rect(xx, yy + pictureH - 11, ww, 5, 0xff005b09);
        LockerUi.centeredBold("Equipped", xx + ww / 2d, yy + pictureH - 9, 6, LockerUi.GREEN);
      }
    } else if (over) {
      LockerUi.rounded(xx + ww - 7, yy - 3, 10, 10, 5, 0xff383a44);
      LockerUi.icon("remove", xx + ww - 5, yy - 1, 6, LockerUi.MUTED);
    }
  }

  private void drawEquipped(int mx, int my) {
    int rx = x + w - right - 10, rw = right;
    LockerUi.rounded(rx, bodyY - 1, rw, bodyH + 1, 4, LockerUi.PANEL);
    if (category.equals("emote") || category.equals("jam")) {
      int cw = 44, ch = 44, gap = 8;
      int startX = rx + (rw - (cw * 2 + gap)) / 2;
      int startY = bodyY + (bodyH - 18 - (ch * 4 + gap * 3)) / 2;
      for (int i = 0; i < 8; i++) {
        int slot = page * 8 + i + 1;
        int xx = startX + (i % 2) * (cw + gap), yy = startY + (i / 2) * (ch + gap);
        Locker.Item item = EmoteWheelScreen.find(Locker.wheel().get(slot));
        drawTile(item, xx, yy, cw, ch, LockerUi.hit(mx, my, xx, yy, cw, ch), slot);
        tiles.add(new Tile(item, xx, yy, cw, ch, slot));
      }
      int py = y + h - 28;
      LockerUi.rounded(rx, py, rw, 18, 4, LockerUi.CARD);
      LockerUi.rect(rx, py, rw, 9, LockerUi.CARD);
      LockerUi.icon("left", rx + rw / 2d - 31, py + 6, 7, page > 0 ? LockerUi.MUTED : 0x40b1b3c0);
      LockerUi.centeredBold("Page " + (page + 1), rx + rw / 2d, py + 5, 8, LockerUi.MUTED);
      LockerUi.icon(
          "right",
          rx + rw / 2d + 24,
          py + 6,
          7,
          maxSlot() > page * 8 ? LockerUi.MUTED : 0x40b1b3c0);
    } else {
      int yy = bodyY + 8;
      for (Locker.Item item : Locker.items("all", ""))
        if (Locker.equipped(item)) {
          if (yy + 34 > y + h - 30) break;
          LockerUi.rounded(rx + 8, yy, rw - 16, 29, 3, LockerUi.CARD);
          LockerUi.text(LockerUi.trim(item.name, rw - 30, 9), rx + 15, yy + 9, 9, LockerUi.TEXT);
          tiles.add(new Tile(item, rx + 8, yy, rw - 16, 29, -2));
          yy += 35;
        }
      if (yy == bodyY + 8)
        LockerUi.centered(
            Locker.problem() == null ? "Nothing equipped" : "Not loaded",
            rx + rw / 2d,
            bodyY + 18,
            8,
            LockerUi.MUTED);
    }
  }

  private static boolean same(Locker.Item a, Locker.Item b) {
    return a == b || a != null && b != null && a.id == b.id && a.kind == b.kind;
  }

  private static int maxSlot() {
    int max = 0;
    for (int slot : Locker.wheel().keySet()) max = Math.max(max, slot);
    return max;
  }

  private String categoryLabel() {
    for (int i = 0; i < CATEGORIES.length; i++)
      if (CATEGORIES[i].equals(category)) return LABELS[i];
    return category;
  }

  private void drawOutfits(int mx, int my) {
    int yy = bodyY;
    for (Map.Entry<UUID, String> e : Locker.outfits().entrySet()) {
      LockerUi.button(
          e.getValue(), gridX, yy, gridW, 27, e.getKey().equals(Locker.selectedOutfit()), mx, my);
      yy += 33;
    }
    LockerUi.button("Create outfit", gridX, yy, gridW, 25, false, mx, my);
    LockerUi.text(
        "Type a name in Search, then click Create outfit.", gridX, yy + 34, 8, LockerUi.MUTED);
  }

  private void drawSettings(int mx, int my) {
    LockerUi.text("Settings", gridX, y + 20, 15, LockerUi.TEXT);
    int yy = bodyY;
    // Keybinds live in OneConfig; clicking a key opens this mod's OneConfig page to change it.
    org.polyfrost.oneconfig.api.ui.v1.keybind.OneConfigKeybind[] keys = {LunarConfig.lockerKey, LunarConfig.wheelKey};
    String[] names = {"Open Locker", "Emote Wheel (hold)"};
    for (int i = 0; i < 2; i++) {
      LockerUi.text(names[i], gridX, yy + 7, 11, LockerUi.TEXT);
      LockerUi.button(
          keys[i].isBound() ? keys[i].displayName() : "Not bound",
          gridX + gridW - 100,
          yy,
          100,
          24,
          false,
          mx,
          my);
      yy += 35;
    }
    drawVolume("Your emotes / jams", LunarConfig.ownVolume / 100f, yy);
    drawVolume("Other players", LunarConfig.otherVolume / 100f, yy + 35);
    LockerUi.text("Play jams", gridX, yy + 78, 11, LockerUi.TEXT);
    LockerUi.button(
        LunarConfig.playJams ? "On" : "Off",
        gridX + gridW - 70,
        yy + 70,
        70,
        24,
        LunarConfig.playJams,
        mx,
        my);
    LockerUi.text(
        "Click a volume bar to set it. Click a key to change it in OneConfig.",
        gridX,
        yy + 110,
        8,
        LockerUi.MUTED);
  }

  private void drawVolume(String label, float value, int yy) {
    LockerUi.text(label, gridX, yy + 7, 11, LockerUi.TEXT);
    int sx = gridX + gridW - 100;
    LockerUi.rounded(sx, yy + 9, 100, 5, 2, LockerUi.CARD);
    LockerUi.rounded(sx, yy + 9, 100 * value, 5, 2, LockerUi.ACCENT);
    LockerUi.rounded(sx + 100 * value - 3, yy + 6, 6, 11, 3, LockerUi.TEXT);
    LockerUi.text(Math.round(value * 100) + "%", sx + 105, yy + 7, 9, LockerUi.MUTED);
  }

  protected void mouseClicked(int mx, int my, int button) {
    mx = (int) (mx / uiScale);
    my = (int) (my / uiScale);
    if (LockerUi.hit(mx, my, x + w - right - 10, y + 10, right - 23, 18)) {
      help = !help;
      return;
    }
    if (LockerUi.hit(mx, my, x + 10, y + h - 28, side, 18)) {
      try {
        java.awt.Desktop.getDesktop()
            .browse(
                new java.net.URI(
                    "https://store.lunarclient.com/"
                        + (category.equals("emote") ? "category/emotes" : "")));
      } catch (Exception unavailable) {
      }
      return;
    }
    if (button != 0 && button != 1) return;
    if (LockerUi.hit(mx, my, x + w - 28, y + 10, 18, 18)) {
      mc.displayGuiScreen(null);
      return;
    }
    if (LockerUi.hit(mx, my, x + 108, y + 10, 13, 18)) {
      settings = !settings;
      return;
    }
    if (LockerUi.hit(mx, my, x + 121, y + 10, 9, 18)) {
      help = !help;
      return;
    }
    int rowH = 19;
    for (int i = 0; i < CATEGORIES.length; i++)
      if (LockerUi.hit(mx, my, x + 10, y + 32 + i * rowH, side, 18)) {
        category = CATEGORIES[i];
        settings = false;
        scroll = 0;
        search.setText("");
        selected = null;
        return;
      }
    if (settings) {
      if (LockerUi.hit(mx, my, gridX + gridW - 100, bodyY, 100, 59)) LunarConfig.openPage();
      else if (LockerUi.hit(mx, my, gridX + gridW - 100, bodyY + 70, 100, 24))
        LunarConfig.ownVolume = Math.max(0, Math.min(100, mx - (gridX + gridW - 100)));
      else if (LockerUi.hit(mx, my, gridX + gridW - 100, bodyY + 105, 100, 24))
        LunarConfig.otherVolume = Math.max(0, Math.min(100, mx - (gridX + gridW - 100)));
      else if (LockerUi.hit(mx, my, gridX + gridW - 70, bodyY + 140, 70, 24))
        LunarConfig.playJams = !LunarConfig.playJams;
      return;
    }
    search.mouseClicked(mx, my, button);
    if (search.isFocused()) {
      int cursor = 0;
      while (cursor < search.getText().length()
          && LockerUi.width(search.getText().substring(0, cursor + 1), 6) < mx - gridX - 54)
        cursor++;
      search.setCursorPosition(cursor);
    }
    if (LockerUi.hit(mx, my, gridX + gridW - 40, y + 10, 40, 18)) {
      if (category.equals("skin")) {
        LunarSkins.add(search.getText());
        search.setText("");
        return;
      }
      reverse = !reverse;
      return;
    }
    if (category.equals("skin")) {
      skins.click(mx, my);
      return;
    }
    if (category.equals("outfit")) {
      int yy = bodyY;
      for (Map.Entry<UUID, String> e : Locker.outfits().entrySet()) {
        if (LockerUi.hit(mx, my, gridX, yy, gridW, 27)) {
          Locker.selectOutfit(e.getKey());
          return;
        }
        yy += 33;
      }
      if (LockerUi.hit(mx, my, gridX, yy, gridW, 25) && !search.getText().trim().isEmpty())
        Locker.createOutfit(search.getText().trim());
      return;
    }
    int rx = x + w - right - 10, rw = right, py = y + h - 28;
    if (LockerUi.hit(mx, my, rx + rw / 2 - 35, py, 15, 18)) {
      page = Math.max(0, page - 1);
      return;
    }
    if (LockerUi.hit(mx, my, rx + rw / 2 + 20, py, 15, 18)) {
      if (maxSlot() > page * 8) page++;
      return;
    }
    for (Tile tile : tiles) {
      if (button == 0
          && tile.slot > 0
          && tile.item != null
          && LockerUi.hit(mx, my, tile.x + tile.w - 7, tile.y - 3, 10, 10)) {
        Locker.setWheelSlot(tile.slot, -1);
        return;
      }
    }
    for (Tile tile : tiles)
      if (LockerUi.hit(mx, my, tile.x, tile.y, tile.w, tile.h)) {
        if (button == 1 && tile.slot > 0) {
          Locker.setWheelSlot(tile.slot, -1);
          return;
        }
        if (tile.item == null) {
          if (selected != null && selected.kind == Locker.Kind.EMOTE && tile.slot > 0)
            Locker.setWheelSlot(tile.slot, selected.id);
          return;
        }
        if (button == 1) {
          if (tile.item.kind == Locker.Kind.COSMETIC && Locker.equipped(tile.item))
            mc.displayGuiScreen(new CosmeticSettingsScreen(this, tile.item.id));
          return;
        }
        pressed = tile.item;
        pressedSlot = tile.slot;
        pressX = mx;
        pressY = my;
        return;
      }
  }

  protected void mouseReleased(int mx, int my, int button) {
    mx = (int) (mx / uiScale);
    my = (int) (my / uiScale);
    if (pressed == null) return;
    Locker.Item item = pressed;
    pressed = null;
    boolean drag = Math.hypot(mx - pressX, my - pressY) > 5;
    if (drag) {
      for (Tile target : tiles)
        if (target.slot > 0 && LockerUi.hit(mx, my, target.x, target.y, target.w, target.h)) {
          if (item.kind == Locker.Kind.JAM) {
            Locker.setAttachedJam(target.slot, item.id);
          } else if (item.kind == Locker.Kind.EMOTE) {
            if (pressedSlot > 0) Locker.moveWheelSlot(pressedSlot, target.slot);
            else Locker.setWheelSlot(target.slot, item.id);
          }
          return;
        }
      if (pressedSlot > 0) Locker.setWheelSlot(pressedSlot, -1);
      return;
    }
    selected = item;
    if (category.equals("plus")) {
      Locker.setPlusColor(item.id);
      return;
    }
    if (item.kind == Locker.Kind.EMOTE) {
      long now = System.currentTimeMillis();
      if (lastItem != null && lastItem.id == item.id && now - lastClick < 300) {
        int slot = 1;
        while (Locker.wheel().containsKey(slot)) slot++;
        Locker.setWheelSlot(slot, item.id);
        page = (slot - 1) / 8;
      }
      lastClick = now;
      lastItem = item;
    } else if (item.kind == Locker.Kind.JAM) LunarJams.preview(item.id);
    else if (item.kind == Locker.Kind.COSMETIC || item.kind == Locker.Kind.BADGE)
      Locker.toggle(item);
  }

  protected void keyTyped(char c, int key) {
    if (category.equals("skin") && skins.keyTyped(c, key)) return;
    if (key == Keyboard.KEY_ESCAPE) {
      mc.displayGuiScreen(null);
      return;
    }
    if (search.textboxKeyTyped(c, key)) scroll = 0;
  }

  public void handleMouseInput() {
    super.handleMouseInput();
    int delta = Mouse.getEventDWheel();
    if (delta != 0) {
      if (category.equals("skin")) {
        skins.scroll(delta);
        return;
      }
      int mx = (int) (Mouse.getEventX() * width / mc.displayWidth / uiScale);
      if (mx >= x + w - right - 10)
        page = Math.max(0, page + (delta < 0 && maxSlot() > page * 8 ? 1 : delta > 0 ? -1 : 0));
      else scroll = Math.max(0, scroll + (delta < 0 ? 1 : -1));
    }
  }

  public void updateScreen() {
    search.updateCursorCounter();
  }

  public void onGuiClosed() {
    Keyboard.enableRepeatEvents(false);
    if (blur != null && mc.entityRenderer.getShaderGroup() == blur)
      mc.entityRenderer.stopUseShader();
    blur = null;
    LunarConfig.INSTANCE.save();
    Locker.releasePreviews();
    LunarJams.stopPreview();
    LunarJams.releaseTextures();
  }
}
