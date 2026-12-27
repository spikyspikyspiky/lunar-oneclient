package lunarviewer;

import static lunarviewer.LockerUi.Weight.*;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

/** Native Locker layout: category sidebar, owned items and a separate equipped panel. */
public final class LockerScreen extends Screen {
  // Lunar's tree: Cosmetics with its eight types, Emotes (with Jams), Fits, Sprays, Skin Changer and Nametag
  // (badges, with Lunar+ colors).
  private static final String[] CATEGORIES = {
    "all", "cloak", "headwear", "pet", "companion", "bodywear", "aura", "suit", "item",
    "emote", "jam", "outfit", "spray", "skin", "badge"
  };
  private static final String[] LABELS = {
    "Cosmetics", "Cloaks", "Headwear", "Pets", "Companions", "Bodywear", "Auras", "Suits", "Items",
    "Emotes", "Jams", "Fits", "Sprays", "Skin Changer", "Nametag"
  };
  private static final int ROW_H = 19;
  /** Lunar's sorts, in its menu order, with the short label its sort button shows. */
  private static final String[][] SORTS = {
    {"Alphabetical (A-Z)", "A-Z"}, {"Alphabetical (Z-A)", "Z-A"}, {"Equipped first", "EQ"}, {"New first", "NEW"},
    {"Acquired (Most recent)", "ACQ"}, {"Acquired (Oldest)", "ACQ"}};
  /** Lunar's icons in the sort dropdown. */
  /** Lunar's sort icons (pi-list-arrow-down/up, pi-grid-dashboard02, pi-circle-dot, pi-clock-default). */
  private static final String[] SORT_ICONS = {"sort", "sort-up", "grid-dashboard", "circle-dot", "clock", "clock"};

  /** The sorts (indexes into {@link #SORTS}) each tab offers: Lunar's Je, $e/Ze and Ke lists. */
  private List<Integer> sortChoices() {
    if (category.equals("jam")) return List.of(0, 1);
    if (category.equals("emote") || category.equals("spray")) return List.of(0, 1, 2, 4, 5);
    return List.of(0, 1, 2, 3, 4, 5);
  }

  /**
   * Which of Lunar's tab components a category belongs to. Its search, sort and filters live in that component, so
   * they carry across cosmetic types (and between Emotes and Jams, which share one) and reset when you leave it.
   */
  private static String tabGroup(String key) {
    return switch (key) {
      case "emote", "jam" -> "emote";
      case "outfit", "skin", "badge", "spray" -> key;
      default -> "cosmetic";
    };
  }
  /** The store page each category's Shop button opens (Lunar's storeLinkName per type). */
  private static final Map<String, String> STORE = Map.of(
      "cloak", "cloaks", "headwear", "lunarhats", "pet", "pets", "companion", "companions", "bodywear", "bodywear",
      "aura", "auras", "suit", "suits", "item", "items");

  /** One row of a dropdown or right-click menu; {@link #SEPARATOR} is Lunar's divider line between rows. */
  private record MenuItem(String label, Runnable action, boolean danger, String icon) {
    MenuItem(String label, Runnable action, boolean danger) {
      this(label, action, danger, null);
    }
  }

  private static final MenuItem SEPARATOR = new MenuItem(null, () -> {}, false);

  /** A menu row's height: dividers are thinner than rows. */
  /**
   * Row {@code i}'s height. Lunar's kebab entries ({@code re}) carry their own divider, all but the first, "How to equip
   * Cosmetics" and the last; one without is 2 px shorter (measured: 29 and 31 px).
   */
  private double rowH(List<MenuItem> items, int i) {
    if (items.get(i) == SEPARATOR) return menuCapitalize ? 6.25 : 5;
    return menuSeparators && !kebabDivider(i, items.size()) ? menuRow - 1 : menuRow;
  }

  private static boolean kebabDivider(int i, int size) {
    return i > 0 && i < size - 1 && i != 4;
  }

  private double rowsTotal(List<MenuItem> items) {
    double total = 0;
    for (int i = 0; i < items.size(); i++) total += rowH(items, i);
    return total;
  }

  private List<MenuItem> menu;
  private String menuTitle, menuSubtitle;
  private double menuX, menuY, menuW;
  /** Row height of the open menu: Lunar's sort dropdown has taller rows than its other menus. */
  private double menuRow = 15;
  /** The row Lunar shows as chosen (the current sort), or -1. */
  private int menuChosen = -1;
  /**
   * Lunar's kebab: rows past this height scroll (0 for menus that show every row), with a separator under each row
   * from the second to the one before last; {@code menuScroll} is how far it has scrolled.
   */
  private double menuMaxH, menuPad = 4;
  private final SmoothScroll menuScroll = new SmoothScroll();
  private boolean menuSeparators;
  /** Lunar's right-click menus (its {@code oe} rows) capitalise each word, as CSS text-transform: capitalize. */
  private boolean menuCapitalize;
  private int sort;
  /** The sort before the current one: Lunar sorts its list in place, so equal items keep the previous sort's order. */
  private int previousSort;
  /** Items that were new when the list was last sorted: "New first" doesn't move a card once it's seen (hovered). */
  private Set<Locker.Item> newWhenSorted = Set.of();
  /** Lunar's filter popover: what's chosen, whether it's open, and its "Show more" states. */
  private final LockerFilter filters = new LockerFilter();
  private boolean filterOpen, moreColors, moreTags;
  // Lunar opens the Locker on Cosmetics (showCosmeticLocker).
  private String category = "all";
  private final SkinPanel skins = new SkinPanel();
  private TextFieldWidget search;
  private int x, y, w, h, side, right, gridX, gridW, bodyY, bodyH, page;
  /** How far the tab's list (the cards, jams, Fits) has scrolled, as Lunar's page scrolls; units. */
  private final SmoothScroll scroll = new SmoothScroll();
  /** Wheel events to CSS pixels, as Lunar's browser takes them. */
  private final Wheel wheel = new Wheel();
  private boolean small;
  /** Lunar's Locker Settings modal, while open. */
  private LockerSettings settings;
  /** Lunar's guided tour, while one runs. */
  private LockerTour tour;
  private double uiScale = 1;
  private net.minecraft.client.render.PostChain blur;
  private Locker.Item selected, pressed;
  /** Lunar's per-cosmetic settings view, shown in place of the grid; null otherwise. */
  private CosmeticSettingsPanel editing;
  /** A tooltip to draw over everything else this frame, or null. */
  private Runnable overlay;
  /** The worn cosmetic under the cursor in the loadout preview (-1 for none), and where the cursor was then. */
  private int hovered = -1, pickX = -1, pickY = -1;
  /**
   * The loadout, fit and skin previews' camera, as Lunar's model element keeps it ({@code ui.osr.e.a}): the left
   * drag turns it (1 degree per unit, no limits), the right drag pans, the middle button resets, and each scroll
   * notch adds or takes 0.05 from the zoom while it stays at least 0.05. Lunar's DUMMY display gives the starting
   * angle; the element's own zoom is 0.65. Kept while the Locker is open.
   */
  private float previewYaw, previewPitch, previewZoom;
  private double previewPanX, previewPanY;
  /** The mouse button dragging the preview (0 turns, 1 pans), or -1. */
  private int previewDrag = -1;
  static final double PREVIEW_ZOOM = .65;
  /** Lunar's preview toolbar: highlights on (its default each time the Locker opens) and the equipped list shown. */
  private boolean highlights = true, showEquipped;
  /** Lunar's held-item picker ("Select item to preview"): the preview holds a diamond axe until you pick another. */
  private static final String[] HELD_MATERIALS = {"wood", "stone", "iron", "gold", "diamond"},
      HELD_TYPES = {"sword", "pickaxe", "axe", "shovel", "hoe", ""};
  private int heldMaterial = 4, heldType = 2;
  /** The cosmetic the held tool last followed (Lunar's setSelectedCosmetic sets it once per selection). */
  private Locker.Item toolFollows;
  private boolean heldPicker;
  /** When the press on the preview started (for Lunar's click-to-select: a press under 200 ms). */
  private long previewPressAt;
  private int previewPressHovered = -1;
  /** Opened from the main menu (no world): Lunar's Locker there can't apply a skin. */
  private boolean fromMenu;
  /** The cosmetic hovered in the equipped list, which Lunar force-highlights; -1 for none. */
  private int forced = -1;
  private int dragLastX, dragLastY;
  private int pressedSlot, pressX, pressY;
  private long lastClick, hoverStart;
  private int hoveredSlot;
  private long slotHoverStart;
  private Locker.Item lastItem, hover;
  private long cacheUntil;
  private String cacheQuery = "", cacheCategory = "";
  private int cacheSort, cacheFilter;
  private List<Locker.Item> cachedItems = Collections.emptyList();
  private final Map<String, Integer> counts = new HashMap<>();
  /** Categories with cosmetics you haven't seen (Lunar's green dot). */
  private final Set<String> newCategories = new HashSet<>();
  private final List<Tile> tiles = new ArrayList<Tile>();

  private static final class Tile {
    final Locker.Item item;
    final double x, y, w, h;
    final int slot;

    Tile(Locker.Item item, double x, double y, double w, double h, int slot) {
      this.item = item;
      this.x = x;
      this.y = y;
      this.w = w;
      this.h = h;
      this.slot = slot;
    }
  }

  public LockerScreen() {
    fromMenu = Minecraft.getInstance().world == null;
    behind = Minecraft.getInstance().screen;
  }

  /** The screen this Locker opened over (OneConfig's, or the main menu), or null. */
  private final net.minecraft.client.gui.screen.Screen behind;
  /** When PolyPlus's lobby last drew behind a Locker (System.nanoTime, see {@code LobbySceneMixin}). */
  private static long lobbyShownAt;

  /**
   * For {@code LobbySceneMixin}: a Locker stands for the screen it opened over, so the lobby keeps drawing behind it,
   * as it does behind OneConfig. The windowed Locker shows it around the window. The full-size one covers it, but
   * without a lobby frame OneClient draws the main-menu mannequins 20-40% darker than Lunar (GL state at the draw is
   * the same either way; see 16-stage7.md), and with one they match Lunar's pixels.
   */
  public static net.minecraft.client.gui.screen.Screen opener(net.minecraft.client.gui.screen.Screen current) {
    return current instanceof LockerScreen locker && locker.behind != null ? locker.behind : current;
  }

  public static void lobbyShown() {
    if (Minecraft.getInstance().screen instanceof LockerScreen) lobbyShownAt = System.nanoTime();
  }

  /** True while the lobby draws behind this main-menu Locker (in the last few frames). */
  private static boolean lobbyBehind() {
    return System.nanoTime() - lobbyShownAt < 250_000_000L;
  }

  public LockerScreen(boolean settings) {
    this();
    if (settings) this.settings = new LockerSettings();
  }

  /** The Locker on its Sprays tab (the spray wheel's "Equip Sprays"). */
  /** The Locker on Emotes, as Lunar's showEmoteLocker opens it from the wheel. */
  static LockerScreen emotes() {
    LockerScreen screen = new LockerScreen();
    screen.category = "emote";
    screen.emotesOpen = true;
    screen.cosmeticsOpen = false;  // seen: Lunar's Emotes view from the wheel has Cosmetics folded
    return screen;
  }

  static LockerScreen sprays() {
    LockerScreen screen = new LockerScreen();
    screen.category = "spray";
    return screen;
  }

  public boolean shouldPauseGame() {
    return false;
  }

  /**
   * Lunar's windowed Locker (the header's collapse button, window.js): a 1250 x 669 CSS-pixel window, centred, that
   * can be dragged by its header and resized from its corner (854 x 480 at least); expand fills the screen again.
   * Kept for the session, as Lunar keeps each window's state. In layout units (half CSS pixels).
   */
  private static boolean windowed;
  private static double windowW = 625, windowH = 334.5, windowDX, windowDY;
  /** 1 while the header is dragged, 2 while the corner resizes; the last cursor position. */
  private int windowDrag, windowLastX, windowLastY;

  /**
   * The grid's and the loadout panel's widths sharing {@code available} units (the gap between is outside it), as CSS flex
   * lays out Lunar's row: the grid column ({@code flex: 1 1 auto}, min 275 px, basis about 448 px from its content)
   * and the panel ({@code flex: 0 3 350px}, 270 to 350 px). The panel keeps 350 until the row is full, then both
   * shrink in proportion to shrink factor times basis, each stopping at its minimum.
   */
  static int[] columns(double available) {
    double basisGrid = 224, basisPanel = 175, minGrid = 137.5, minPanel = 135;
    double space = available, overflow = basisGrid + basisPanel - space;
    double grid, panel;
    if (overflow <= 0) {
      panel = basisPanel;
      grid = space - panel;
    } else {
      double panelShrink = overflow * 3 * basisPanel / (3 * basisPanel + basisGrid);
      panel = basisPanel - panelShrink;
      grid = basisGrid - (overflow - panelShrink);
      if (panel < minPanel) {
        panel = minPanel;
        grid = Math.max(minGrid, space - panel);
      } else if (grid < minGrid) {
        grid = minGrid;
        panel = Math.max(minPanel, space - grid);
      }
    }
    return new int[] {(int) Math.round(grid), (int) Math.round(panel)};
  }

  /** The sort button's width: its icon, short label and chevron, or without the label in a small window. */
  private double sortW() {
    return small ? 28 : 41.5;
  }

  /** Lunar's grid columns ({@code _e} in index5.js): 185-pixel minimum cards with 10 between, less its 16-pixel
   * scrollbar allowance while the grid scrolls. In layout units. */
  static int gridColumns(double width, boolean scrolls) {
    return Math.max(1, (int) Math.floor((width - (scrolls ? 8 : 0) + 5) / 97.5));
  }

  public void init() {
    // A resize lays the Locker out again; the search keeps its text, focus and caret, as Lunar's input does.
    String value = search == null ? "" : search.getText();
    boolean focused = search != null && search.isFocused();
    int caret = search == null ? 0 : search.getCursor();
    // Lunar's Locker fills the window with a 16 px margin; a layout unit is two of its CSS pixels, sized by the GUI
    // scale as Lunar's browser is (LockerUi.unitScale).
    uiScale = LockerUi.unitScale(width);
    double screenW = width / uiScale, screenH = height / uiScale;
    if (windowed) {
      // The window's own 16-pixel margin is the same 2-unit bleed as fullscreen's.
      windowW = Math.max(427, Math.min(windowW, Math.min(screenW, 1200)));
      windowH = Math.max(240, Math.min(windowH, Math.min(screenH, 610)));
      windowDX = Math.max(-(screenW - windowW) / 2, Math.min((screenW - windowW) / 2, windowDX));
      windowDY = Math.max(-(screenH - windowH) / 2, Math.min((screenH - windowH) / 2, windowDY));
      w = (int) windowW + 4;
      h = (int) windowH + 4;
      x = (int) Math.round((screenW - windowW) / 2 + windowDX) - 2;
      y = (int) Math.round((screenH - windowH) / 2 + windowDY) - 2;
    } else {
      w = (int) screenW + 4;
      h = (int) screenH + 4;
      x = -2;
      y = -2;
    }
    side = 120;
    int[] split = columns(w - 160);
    gridW = split[0];
    right = split[1];
    gridX = x + 139;
    // Lunar's isSmallWindow: the Locker's content under 900 CSS px hides the type and sort labels.
    small = w - 20 < 450;
    bodyY = y + 35;
    bodyH = h - 45;
    search = new TextFieldWidget(0, textRenderer, gridX + (small ? 27 : 53), y + 10, gridW - (small ? 62 : 102), 18);
    search.setHasBorder(false);
    search.setEditableColor(LockerUi.TEXT);
    search.setMaxLength(80);
    search.setText(value);
    search.setFocused(focused);
    search.setCursor(caret);
    Keyboard.enableRepeatEvents(true);
    if (blur == null && minecraft.gameRenderer.getShader() == null) {
      ((lunarviewer.mixin.GameRendererAccessor) minecraft.gameRenderer)
          .lunarviewer$loadShader(new net.minecraft.resource.Identifier("shaders/post/blur.json"));
      blur = minecraft.gameRenderer.getShader();
    }
  }

  private List<Locker.Item> items() {
    long now = System.currentTimeMillis();
    boolean expired = now >= cacheUntil;
    if (expired) {
      counts.clear();
      newCategories.clear();
      for (String key : CATEGORIES) {
        int count = 0;
        for (Locker.Item item : Locker.items(key)) {
          if (!Locker.listed(item)) continue;
          // Lunar's counts leave out Discord rewards you haven't unlocked.
          if (Locker.ownedEver(item)) count++;
          if (SeenCosmetics.isNew(item)) newCategories.add(key);
        }
        counts.put(key, count);
      }
      if (newCategories.stream().anyMatch(k -> !k.equals("all"))) newCategories.add("all");
      cacheUntil = now + 750;
    }
    String query = search.getText();
    if (expired
        || !query.equals(cacheQuery)
        || !category.equals(cacheCategory)
        || sort != cacheSort
        || filters.key() != cacheFilter) {
      List<Locker.Item> result = new ArrayList<>();
      boolean filtered = cosmeticTab() && filters.active();
      for (Locker.Item item : Locker.items(category))
        if (Locker.listed(item) && (!filtered || filters.matches(Assets.catalog.get(item.id)))) result.add(item);
      if (!category.equals(cacheCategory) || sort != cacheSort || !query.equals(cacheQuery) || filters.key() != cacheFilter) {
        newWhenSorted = new HashSet<>();
        for (Locker.Item item : result) if (SeenCosmetics.isNew(item)) newWhenSorted.add(item);
      }
      Set<Locker.Item> fresh = newWhenSorted;
      result.sort(cosmeticTab() ? order(sort, fresh::contains)
          : listOrder(sort, category).thenComparing(listOrder(previousSort, category)));
      cachedItems = LunarSearch.search(result, query, LockerScreen::searchFields);
      cacheQuery = query;
      cacheCategory = category;
      cacheSort = sort;
      cacheFilter = filters.key();
    }
    return cachedItems;
  }

  /** The fields Lunar's search matches per tab: names; emotes' animators; jams' song details; badges' descriptions. */
  static List<String> searchFields(Locker.Item item) {
    return switch (item.kind) {
      case EMOTE -> List.of(item.name, LunarEmotes.author(item.id));
      case BADGE -> List.of(item.name, Badges.description(item.id));
      case JAM -> {
        LunarJams.Jam jam = LunarJams.metadata(item.id);
        if (jam == null) yield List.of(item.name);
        List<String> fields = new ArrayList<>(List.of(item.name, jam.song, jam.artist, jam.album, jam.lyrics));
        fields.addAll(jam.genres);
        yield fields;
      }
      default -> List.of(item.name);
    };
  }

  /**
   * Lunar's cosmetic order ({@code k} with {@code pn} and {@code Je}): other items, then Discord rewards you haven't
   * unlocked, then expired items; within each, favourites first, then the chosen sort by {@code localeCompare} (its
   * Equipped, New and Acquired sorts break ties by name). {@code fresh} says which items count as new.
   */
  static Comparator<Locker.Item> order(int sort, java.util.function.Predicate<Locker.Item> fresh) {
    Comparator<Locker.Item> group = Comparator.comparingInt(
        (Locker.Item i) -> Locker.expired(i) ? 2 : Locker.discordReward(i) > 0 && !Locker.owns(i) ? 1 : 0);
    Comparator<Locker.Item> favorite = Comparator.comparingInt((Locker.Item i) -> Locker.favorite(i) ? 0 : 1);
    Comparator<Locker.Item> name = Comparator.comparing((Locker.Item i) -> i.name, LockerUi.LOCALE_COMPARE);
    Comparator<Locker.Item> chosen = switch (sort) {
      case 1 -> name.reversed();
      case 2 -> Comparator.comparingInt((Locker.Item i) -> Locker.equipped(i) ? 0 : 1).thenComparing(name);
      case 3 -> Comparator.comparingInt((Locker.Item i) -> fresh.test(i) ? 0 : 1).thenComparing(name);
      case 4 -> Comparator.comparingLong((Locker.Item i) -> -Locker.acquired(i)).thenComparing(name);
      case 5 -> Comparator.comparingLong((Locker.Item i) -> Locker.acquired(i)).thenComparing(name);
      default -> name;
    };
    return group.thenComparing(favorite).thenComparing(chosen);
  }

  /**
   * Lunar's emote, spray and jam sorts ({@code $e}, {@code Ze}, {@code Ke}). No groups or favourites; "Equipped
   * first" has no tie-break, and Lunar's "Acquired (Most recent)" puts the oldest first (and "Oldest" the newest).
   */
  static Comparator<Locker.Item> listOrder(int sort, String category) {
    Comparator<Locker.Item> name = Comparator.comparing((Locker.Item i) -> i.name, LockerUi.LOCALE_COMPARE);
    return switch (sort) {
      case 1 -> name.reversed();
      case 2 -> Comparator.comparingInt((Locker.Item i) -> (category.equals("spray")
          ? Locker.sprayWheel().containsValue(i.id) : Locker.wheel().containsValue(i.id)) ? 0 : 1);
      case 4 -> Comparator.comparingLong((Locker.Item i) -> Locker.acquired(i)).thenComparing(name);
      case 5 -> Comparator.comparingLong((Locker.Item i) -> -Locker.acquired(i)).thenComparing(name);
      default -> name;
    };
  }

  /** Framebuffer pixels per layout unit; the cursor is read in framebuffer pixels so a unit is never coarser. */
  private double framebufferUnit() {
    return uiScale * minecraft.width / width;
  }

  public void render(int guiX, int guiY, float partial) {
    int mx = (int) (Mouse.getX() / framebufferUnit()), my = (int) ((minecraft.height - Mouse.getY() - 1) / framebufferUnit());
    if (windowDrag != 0) {
      int ux = mx, uy = my;
      if (!Mouse.isButtonDown(0)) windowDrag = 0;
      else if (ux != windowLastX || uy != windowLastY) {
        if (windowDrag == 1) {
          windowDX += ux - windowLastX;
          windowDY += uy - windowLastY;
        } else {
          // The window stays centred on its offset, so resizing from the corner grows it both ways; move it by half.
          windowW += ux - windowLastX;
          windowH += uy - windowLastY;
          windowDX += (ux - windowLastX) / 2d;
          windowDY += (uy - windowLastY) / 2d;
        }
        windowLastX = ux;
        windowLastY = uy;
        init();
      }
    }
    GL11.glPushMatrix();
    try {
      GL11.glScaled(uiScale, uiScale, 1);
      PixelGrid.draw(() -> {
        drawLocker(mx, my, partial);
        if (overlay != null) overlay.run();
        overlay = null;
        drawModal(mx, my);
        drawFilters(mx, my);
        drawMenu(mx, my);
        if (settings != null) settings.draw(mx, my, width / uiScale, height / uiScale);
        if (tour != null) tour.draw(mx, my, width / uiScale, height / uiScale, tourHost);
      });
    } finally {
      GL11.glPopMatrix();
    }
  }

  private int lastMouseX, lastMouseY;

  private LockerTour.Host tourHost;

  /** Starts one of Lunar's tours; its steps open tabs and select the first item through this Locker. */
  private void startTour(LockerTour.Kind kind) {
    tour = LockerTour.of(kind, tourHost = new LockerTour.Host() {
      public void openTab(String key) {
        if (key.equals("all")) cosmeticsOpen = true;
        if (key.equals("emote")) emotesOpen = true;
        setEditing(null);
        leaveSkins(key);
        category = key;
        settings = null;
        filterOpen = false;
        scroll.jump(0);
        search.setText("");
        selected = null;
      }

      public void selectFirst() {
        if (category.equals("skin")) skins.selectFirst();
        else if (!items().isEmpty()) selected = items().get(0);
      }

      /** Lunar's tour wheel over the whole window (the Locker's units are the wheel's). */
      public void demoWheel(boolean sprays) {
        EmoteWheelScreen.drawDemo(sprays, width / uiScale, height / uiScale);
      }
    });
  }

  private void drawLocker(int mx, int my, float partial) {
    LockerTour.newFrame();
    lastMouseX = mx;
    lastMouseY = my;
    tiles.clear();
    items();
    // Lunar's in-game UI transparency: the world shows faintly through the Locker (opaque in the main menu).
    int background = minecraft.world == null ? LockerUi.BG : 0xe613141a;
    if (windowed) {
      // Lunar shows its menu around the window; the mod can when PolyPlus's lobby is the menu, else a plain backdrop.
      if (minecraft.world == null && !lobbyBehind()) LockerUi.rect(0, 0, width / uiScale, height / uiScale, 0xff0b0c0f);
      LockerUi.rounded(x + 2, y + 2, w - 4, h - 4, 5, background);
      // Lunar's resize grip in the corner.
      for (int i = 0; i < 2; i++)
        LockerUi.rect(x + w - 5 - i * 2.5, y + h - 4.5 + i * -0d, .5 + i * 2.5, .5, 0x40ffffff);
    } else LockerUi.rect(0, 0, width / uiScale, height / uiScale, background);
    // Title bar placed as measured against Lunar at 1280x720 (stage 13).
    LockerUi.icon("logo", x + 10, y + 12, 12, 0xffffffff);
    LockerUi.text("Locker", x + 26, y + 12, 12, LockerUi.TEXT, true);
    LockerUi.icon("settings", x + 110.5, y + 14, 8, settings != null ? LockerUi.TEXT : LockerUi.MUTED);
    LockerUi.icon("more", x + 122, y + 14.5, 7, LockerUi.MUTED);
    sidebarOffset = 0;
    List<double[]> sidebar = sidebarRows();
    double sidebarEnd = sidebar.isEmpty() ? 0 : sidebar.get(sidebar.size() - 1)[1] + 19.5;
    sidebarScroll.limit(sidebarEnd - (y + h - 32));
    sidebarOffset = sidebarScroll.offset(framebufferUnit());
    if (sidebarOffset > 0) sidebar = sidebarRows();
    // Lunar's sidebar scrolls with its own thin scrollbar at its right edge when the rows don't fit.
    double bandTop = y + 34, bandBottom = y + h - 32, content = sidebarEnd - bandTop;
    if (content > bandBottom - bandTop) {
      double bandH = bandBottom - bandTop, thumb = bandH * bandH / content;
      LockerUi.rounded(x + 125, bandTop + (bandH - thumb) * sidebarOffset / (content - bandH), 2.5, thumb, 1.25, 0xff1f202b);
    }
    GL11.glPushAttrib(GL11.GL_SCISSOR_BIT);
    GL11.glEnable(GL11.GL_SCISSOR_TEST);
    scissor(x, y + 30, side + 20, h - 62);
    for (double[] row : sidebar) {
      int i = (int) row[0];
      double yy = row[1];
      String key = CATEGORIES[i];
      boolean active = category.equals(key);
      if (active || LockerUi.hit(mx, my, x + 10, (int) yy, side, 18))
        LockerUi.rounded(x + 10, yy, side, 18, 4, LockerUi.CARD);
      int indent = indented(key) ? 4 : 0;
      LockerUi.icon(icon(key), x + 17 + indent, yy + 5, 8, 0x80ffffff);
      double textX = x + 30 + indent;
      LockerUi.text(LABELS[i], textX, yy + 5, 8, LockerUi.MUTED);
      Integer count = sidebarCount(key);
      if (count != null)
        LockerUi.text("(" + count + ")", textX + LockerUi.width(LABELS[i], 8) + 2, yy + 5.5, 7, 0xff797b87);
      // Cosmetics and Emotes fold (Lunar opens on Cosmetics with Emotes folded); Fits has its create button.
      if (key.equals("all") || key.equals("emote"))
        LockerUi.icon(open(key) ? "chevron-up" : "chevron-down", x + 114, yy + 6, 6, 0xff797b87);
      if (key.equals("outfit")) {
        boolean plus = LockerUi.hit(mx, my, x + 112, (int) yy + 3, 12, 12);
        LockerUi.icon("plus-square", x + 114, yy + 5, 8, plus ? LockerUi.TEXT : LockerUi.MUTED);
        double plusY = yy;
        if (plus) overlay = () -> tooltipSide("Add", x + 112, plusY + 3, 12, 12, true);
      }
      registerSidebarTarget(key, yy);
      // Lunar's green dot on categories with cosmetics you haven't seen. Seen in Lunar: the Cosmetics group's own dot shows while it's open and not while it's folded.
      if (newCategories.contains(key) && !(key.equals("all") && !open(key)))
        LockerUi.rounded(x + (key.equals("all") ? 106 : 116.5), yy + 7, 4, 4, 2, LockerUi.GREEN);
    }
    GL11.glPopAttrib();
    LockerUi.rounded(
        x + 10,
        y + h - 28,
        side,
        18,
        4,
        LockerUi.hit(mx, my, x + 10, y + h - 28, side, 18) ? 0xff45125d : 0xff341444);
    String shop = shopText();
    double shopW = LockerUi.width(shop, 8, true) + 12;
    LockerUi.icon("shop", x + 10 + (side - shopW) / 2, y + h - 23, 8, 0xffe093ff);
    LockerUi.text(shop, x + 10 + (side - shopW) / 2 + 12, y + h - 24, 8, 0xffe093ff, true);
    int rx = x + w - right - 10;
    if (editing != null && (selected == null || selected.id != editing.item.id)) setEditing(null);
    if (editing != null) {
      editing.draw(mx, my, gridX + 3, y + 12, gridW - 6, h - 22);
      drawEditingPanel(mx, my, rx, right);
      return;
    }
    // Lunar's header over the right panel: your head, "Your Loadout", then help and close.
    // Lunar's panel header is 10 units in grey-300 (#b1b3c0), the head 10 units (measured, stage 13).
    LockerUi.face(LockerPreview.selfSkin(),
        rx, y + 13, 10);
    LockerUi.text("Your Loadout", rx + 14, y + 13, 10, LockerUi.MUTED);
    boolean overHelp = LockerUi.hit(mx, my, x + w - 51, y + 12, 12, 12);
    // Lunar's title-bar "?" is opaque space-11, space-12 on hover (18 px across, measured).
    LockerUi.icon("question-circle", x + w - 49.6, y + 12.4, 11, overHelp ? LockerUi.TEXT : LockerUi.MUTED);
    if (overHelp) overlay = () -> tooltipSide("Help", x + w - 51, y + 12, 12, 12, false);
    // Lunar's window toggle has no tooltip.
    boolean overSize = LockerUi.hit(mx, my, x + w - 38, y + 11, 12, 12);
    LockerUi.icon(windowed ? "expand" : "collapse", x + w - 35.3, y + 13.2, 9.07, overSize ? LockerUi.TEXT : LockerUi.MUTED);
    LockerUi.centered("×", x + w - 16, y + 7.75, 18.2, LockerUi.hit(mx, my, x + w - 26, y + 10, 18, 18) ? LockerUi.TEXT : LockerUi.MUTED);
    // Lunar's bar: search, then the sort button, then (on cosmetic tabs) the filter button.
    // Fits and Nametag have only Lunar's search (with its magnifier), across the bar.
    boolean skin = category.equals("skin"), nametag = category.equals("badge");
    boolean fits = category.equals("outfit") || nametag || skin, filterable = cosmeticTab();
    double sortX = gridX + gridW - (filterable ? 20.5 : 0) - sortW();
    double searchW = nametag ? x + w - 54 - gridX : skin ? gridW - 40 : fits ? gridW : sortX - 4.5 - gridX;
    LockerUi.rounded(gridX, y + 10.5, searchW, 17, 4, LockerUi.CARD);
    if (skin) LockerTour.target("skinChangerTour2", gridX, y + 10.5, searchW, 17);
    // Lunar's Fits search spans the bar (no type label or sort); elsewhere "All <type>" comes first.
    String filter = "All " + categoryLabel();
    double searchX = gridX + 16;
    if (fits) LockerUi.icon("search", gridX + 7, y + 15.5, 6.5, LockerUi.MUTED);
    else {
      // A small window shows only the type's icon and the chevron.
      double labelW = small ? -2 : LockerUi.width(filter, 6, true);
      LockerUi.icon(icon(category), gridX + 6, y + 16, 6, LockerUi.MUTED);
      if (!small) LockerUi.text(filter, gridX + 14, y + 16, 6, LockerUi.TEXT, true);
      // Lunar's "All <type>" has a chevron on cosmetic tabs only (seen: "All Emotes" has none).
      boolean chevron = cosmeticTab();
      if (chevron) chevron(gridX + 17 + labelW, y + 18, LockerUi.MUTED);
      // Without the chevron Lunar's divider follows the label 4.5 units on (measured on Emotes).
      double divider = gridX + labelW + (chevron ? 24 : 18.5);
      LockerUi.rect(divider, y + 15, .5, 8, LockerUi.HOVER);
      searchX = divider + (chevron ? 5 : 3.5);
    }
    if (search.getText().isEmpty() && !search.isFocused())
      LockerUi.text(
          skin ? "Add a new skin by username or URL..." : "Search...",
          searchX,
          y + 16,
          6,
          LockerUi.MUTED,
          REGULAR);
    if (!search.getText().isEmpty())
      LockerUi.text(
          LockerUi.trim(search.getText(), searchW - (searchX - gridX) - 6, 6, REGULAR), searchX, y + 16, 6, LockerUi.TEXT, REGULAR);
    if (search.isFocused() && (System.currentTimeMillis() / 500) % 2 == 0) {
      double caret = LockerUi.width(search.getText().substring(0, search.getCursor()), 6, REGULAR);
      LockerUi.rect(searchX + Math.min(caret, searchW - (searchX - gridX) - 6), y + 15, .5, 8, LockerUi.TEXT);
    }
    if (skin) {
      // Lunar's Add button: a plus and "Add".
      boolean overAdd = LockerUi.hit(mx, my, gridX + gridW - 36, y + 10, 36, 18);
      LockerUi.rounded(gridX + gridW - 36, y + 10.5, 36, 17, 4, overAdd ? LockerUi.HOVER : LockerUi.CARD);
      LockerUi.text("+", gridX + gridW - 29, y + 13.5, 9, LockerUi.TEXT);
      LockerUi.text("Add", gridX + gridW - 19, y + 16, 6, LockerUi.MUTED);
    }
    if (!fits) {
      boolean overSort = LockerUi.hit(mx, my, (int) sortX, y + 10, (int) Math.ceil(sortW()), 18);
      LockerUi.rounded(sortX, y + 10.5, sortW(), 17, 4, overSort ? LockerUi.HOVER : LockerUi.CARD);
      // Lunar's trigger shows the chosen sort's icon.
      LockerUi.icon(SORT_ICONS[sort], sortX + 8, y + 15.5, 7, LockerUi.MUTED);
      // Lunar hides the sort's short label in a small window.
      if (!small) LockerUi.text(SORTS[sort][1], sortX + 17, y + 16, 6, LockerUi.MUTED, true);
      chevron(sortX + sortW() - 7.5, y + 18, LockerUi.MUTED);
    }
    if (filterable) {
      double fx = gridX + gridW - 16;
      boolean overFilter = LockerUi.hit(mx, my, (int) fx, y + 10, 16, 18);
      // Lunar's filter button turns green while any filter is on.
      int fill = filters.active() ? 0x1f00ff65 : overFilter || filterOpen ? 0xff3c3e4b : LockerUi.CARD;
      LockerUi.rounded(fx, y + 10.5, 16, 17, 4, fill);
      LockerUi.icon("filter", fx + 3, y + 14, 10, filters.active() ? 0xc700ff65 : LockerUi.MUTED);
    }
    if (category.equals("skin")) {
      drawOutfitHeader(mx, my, x + w - right - 10, right);
      skins.draw(mx, my, gridX, bodyY, gridW, bodyH, x + w - right - 10, right, previewTop(), buttonY(), !fromMenu);
      // Lunar's Skin Changer reuses the emote tab's empty text.
      String query = search.getText();
      if (skins.empty) emptyState(query.isEmpty() ? "You don't own any emotes..." : "Couldn't find \u2018" + query + "\u2019",
          query.isEmpty() ? "" : "Are you sure you spelled it correctly?", query.isEmpty() ? 43 : 10);
    } else if (category.equals("badge")) {
      drawNametag(mx, my);    } else if (category.equals("outfit")) {
      drawOutfits(mx, my);
    } else {
      drawGrid(mx, my);
    }
    if (!category.equals("skin") && !category.equals("badge")) drawEquipped(mx, my);
    if (dragging(mx, my)) drawDrag(mx, my);
  }

  /** A press on a slot, emote, jam or spray that has moved past Lunar's 5 px: a drag (cosmetic cards don't drag). */
  private boolean dragging(int mx, int my) {
    return pressed != null && pressed.kind != Locker.Kind.COSMETIC && Math.hypot(mx - pressX, my - pressY) > 5;
  }

  /** The slot under the cursor during a drag (null for none). */
  private Tile dragTarget(int mx, int my) {
    for (Tile tile : tiles) if (tile.slot > 0 && LockerUi.hit(mx, my, tile.x, tile.y, tile.w, tile.h)) return tile;
    return null;
  }

  /**
   * Lunar's drag overlay (Wl): the dragged slot tile (or a jam's 80 px cover) at 0.75 under the cursor, and its action
   * 50 px above the cursor: "Remove", "Move", "Swap A with B" or "Replace A with B" ({@code gs}), or for a jam "Add to
   * <emote>". The slot under it shows Lunar's dashed outline and swap arrows, as does the slot it came from.
   */
  private void drawDrag(int mx, int my) {
    Tile over = dragTarget(mx, my);
    for (Tile tile : tiles) {
      boolean source = tile.slot > 0 && tile.slot == pressedSlot, target = tile == over && tile.slot != pressedSlot;
      if (!source && !target) continue;
      if (target) dashedOutline(tile.x - 1.11, tile.y - 1.11, tile.w + 2.22, tile.h + 2.22);
      LockerUi.rounded(tile.x, tile.y, tile.w, tile.h, 4, LockerUi.CARD);
      if (target && tile.slot > 0) LockerUi.text(String.valueOf(tile.slot), tile.x + 3.5, tile.y + 2.25, 6, 0xff797b87, true);
      LockerUi.icon("drag-swap", tile.x + tile.w / 2d - 10.5, tile.y + tile.h / 2d - 10.5, 21, 0xff797b87);
    }
    float base = LockerUi.opacity;
    LockerUi.opacity = base * .75f;
    try {
      if (pressed.kind == Locker.Kind.JAM) {
        net.minecraft.resource.Identifier cover = LunarJams.thumbnail(pressed.id);
        if (cover != null) LockerUi.texture(cover, mx - 20, my - 20, 40, 40, 0, 1);
      } else {
        Locker.Item dragged = pressed;
        Translucent.draw(() -> drawTileOpaque(dragged, mx - 22, my - 22, 44, 44, false, Math.max(pressedSlot, 0)),
            LockerUi.opacity, mx - 22, my - 22, 44, 44);
      }
    } finally {
      LockerUi.opacity = base;
    }
    String action = dragAction(over);
    if (action != null) boldTooltip(action, mx, my - 25);
  }

  /** Lunar's drag action text, with §l / §r around names; null when Lunar shows none. */
  private String dragAction(Tile over) {
    String name = pressed.name;
    if (pressed.kind == Locker.Kind.JAM)
      return over != null && over.item != null ? "Add to \u00a7l" + over.item.name + "\u00a7r" : null;
    boolean fromSlot = pressedSlot > 0;
    if (over == null) return fromSlot ? "Remove \u00a7l" + name + "\u00a7r" : null;
    if (over.slot == pressedSlot) return null;
    if (over.item == null) return fromSlot ? "Move \u00a7l" + name + "\u00a7r" : null;
    return fromSlot ? "Swap \u00a7l" + over.item.name + "\u00a7r with \u00a7l" + name + "\u00a7r"
        : "Replace \u00a7l" + over.item.name + "\u00a7r with \u00a7l" + name + "\u00a7r";
  }

  /** Lunar's 2.22 px dashed white (0.5) outline. */
  private static void dashedOutline(double x, double y, double w, double h) {
    double dash = 3.33, t = 1.11;
    for (double d = 0; d < w; d += dash * 2) {
      LockerUi.rect(x + d, y, Math.min(dash, w - d), t, 0x80ffffff);
      LockerUi.rect(x + d, y + h - t, Math.min(dash, w - d), t, 0x80ffffff);
    }
    for (double d = 0; d < h; d += dash * 2) {
      LockerUi.rect(x, y + d, t, Math.min(dash, h - d), 0x80ffffff);
      LockerUi.rect(x + w - t, y + d, t, Math.min(dash, h - d), 0x80ffffff);
    }
  }

  /** A dark tooltip centred above (cx, bottom) whose §l … §r parts are bold, as Lunar renders Minecraft formatting. */
  private static void boldTooltip(String text, double cx, double bottom) {
    String[] parts = text.split("\u00a7");
    double w = 0;
    for (int i = 0; i < parts.length; i++) {
      if (parts[i].isEmpty()) continue;
      String part = i == 0 ? parts[i] : parts[i].substring(1);
      w += LockerUi.width(part, 7, i > 0 && parts[i].charAt(0) == 'l');
    }
    double x = cx - (w + 12) / 2, y = bottom - 15;
    LockerUi.rounded(x, y, w + 12, 15, 4, 0xff0c0d12);
    double tx = x + 6;
    for (int i = 0; i < parts.length; i++) {
      if (parts[i].isEmpty()) continue;
      boolean bold = i > 0 && parts[i].charAt(0) == 'l';
      String part = i == 0 ? parts[i] : parts[i].substring(1);
      LockerUi.text(part, tx, y + 4, 7, bold ? LockerUi.TEXT : LockerUi.MUTED, bold);
      tx += LockerUi.width(part, 7, bold);
    }
  }

  /** When the current empty state began, for its astronaut's emote clock. */
  private long emptySince;
  private String emptyKey = "";

  /**
   * Lunar's empty states ({@code G1}, {@code Sn}, {@code J1} and the emote and spray tabs' own): the dark astronaut
   * playing an emote above a title (cut at 50 characters) and a subtitle. On the cosmetic tabs "You don't own any"
   * shows whenever the tab has nothing, even while searching or filtering; "Couldn't find" when the search finds
   * nothing; the filter message only when the search found cosmetics but the filters hid them all. Lunar passes a
   * "Get 10% of your first purchase!" line too, but its empty-state component never draws it.
   */
  private void drawEmpty() {
    String query = search.getText();
    boolean none = Locker.items(category).stream().noneMatch(Locker::listed);
    boolean unfound = !query.isEmpty()
        && LunarSearch.search(Locker.items(category).stream().filter(Locker::listed).toList(), query, LockerScreen::searchFields).isEmpty();
    String title, sub;
    int emote;
    if (cosmeticTab()) {
      String type = category.equals("all") ? "cosmetics" : categoryLabel();
      if (none) { title = "You don't own any " + type + "..."; sub = "Nothing here.. yet?"; emote = 43; }
      else if (unfound) { title = "Couldn't find \u2018" + query + "\u2019"; sub = "Are you sure you spelled it correctly?"; emote = 10; }
      else { title = "You don't own any cosmetics that match your filters..."; sub = ""; emote = 54; }
    } else {
      boolean searching = !query.isEmpty();
      // Lunar's jam tab says "Jams"; the emote and spray tabs lower-case theirs.
      String type = category.equals("jam") ? "Jams" : categoryLabel().toLowerCase(Locale.ROOT);
      title = searching ? "Couldn't find \u2018" + query + "\u2019" : "You don't own any " + type + "...";
      sub = searching ? "Are you sure you spelled it correctly?" : "";
      // The spray tab's astronaut always plays 43; the others play 10 while searching.
      emote = searching && !category.equals("spray") ? 10 : 43;
    }
    emptyState(title, sub, emote);
  }

  /** Lunar's empty-state component ({@code Oe}) in the grid: the dark astronaut playing an emote, a title and a subtitle. */
  private void emptyState(String title, String sub, int emote) {
    if (title.length() > 50) title = title.substring(0, 50) + "...";
    String key = category + "/" + emote;
    if (!key.equals(emptyKey)) {
      emptyKey = key;
      emptySince = System.nanoTime();
    }
    // Lunar's astronaut (FRONT display at 0.8) stands about 140 units tall, its feet just above the title.
    int textY = (int) (bodyY + bodyH * .72) + 4;
    double h = 76 * 1.9 / .8;
    Locker.Item astronaut = new Locker.Item(Locker.Kind.EMOTE, emote, "", "emote");
    LockerPreview.draw(astronaut, new LockerPreview.View(ModelDisplay.FRONT, gridX + gridW / 2d - h / 2, textY - 23.5 - .95 * 76 - h / 2, h, h, .8),
        (System.nanoTime() - emptySince) / 50000000f);
    GL11.glDisable(GL11.GL_DEPTH_TEST);
    LockerUi.centeredBold(title, gridX + gridW / 2d, textY, 10, LockerUi.TEXT);
    if (!sub.isEmpty()) LockerUi.centered(sub, gridX + gridW / 2d, textY + 20, 8, LockerUi.MUTED, REGULAR);
  }

  /** Lunar's tile grid: columns at least 92.5 units wide with 5 between (see {@link #gridColumns}), names below. */
  private int columns() {
    int all = gridColumns(gridW, false);
    // While the grid scrolls, Lunar keeps room for its scrollbar, which can drop a column (its windowed Locker).
    boolean scrolls = (cachedItems.size() + all - 1) / all * stride() - 5 > bodyH;
    return scrolls ? gridColumns(gridW, true) : all;
  }

  private double cellW() {
    // Lunar's cards fill the grid's width; its scrollbar sits just outside, under the filter button's right edge.
    return (gridW - (columns() - 1) * 5d) / columns();
  }

  /** Lunar's cards are 225 CSS pixels tall whatever their width (175 of picture), 10 apart. */
  private double pictureH() {
    return 87.5;
  }

  private double stride() {
    return 117.5;
  }

  private void drawGrid(int mx, int my) {
    if (category.equals("jam")) {
      drawJams(mx, my);
      return;
    }
    List<Locker.Item> all = items();
    int cols = columns();
    double cellW = cellW(), pictureH = pictureH(), stride = stride();
    int rows = (all.size() + cols - 1) / cols;
    // Lunar's grid scrolls by pixels: rows show partly at both edges, cut by the grid's box.
    double content = rows * stride - 5, offset = gridOffset(content, GRID_PADDING);
    int end = Math.min(all.size(), ((int) ((offset + bodyH) / stride) + 1) * cols);
    Locker.Item nextHover = null;
    GL11.glPushAttrib(GL11.GL_SCISSOR_BIT);
    GL11.glEnable(GL11.GL_SCISSOR_TEST);
    scissor(gridX, bodyY, gridW, bodyH);
    try {
      for (int i = (int) (offset / stride) * cols; i < end; i++) {
        Locker.Item item = all.get(i);
        int xx = (int) (gridX + (i % cols) * (cellW + 5));
        double yy = bodyY + i / cols * stride - offset;
        String first = category.equals("spray") ? "sprayTour2" : category.equals("emote") ? "emoteTour2" : cosmeticTab() ? "cosmeticTour2" : null;
        if (i == 0 && first != null) LockerTour.target(first, xx, yy, cellW, pictureH);
        boolean over = my < bodyY + bodyH && my >= bodyY && LockerUi.hit(mx, my, xx, yy, (int) cellW, (int) pictureH);
        if (over) {
          nextHover = item;
          if (SeenCosmetics.isNew(item)) {
            SeenCosmetics.see(item);
            cacheUntil = 0;
          }
        }
        drawTile(item, xx, yy, (int) cellW, (int) pictureH, over, -1);
        // Clicks reach only the card's part inside the grid.
        double top = Math.max(yy, bodyY), bottom = Math.min(yy + pictureH, bodyY + bodyH);
        if (bottom > top) tiles.add(new Tile(item, xx, top, (int) cellW, bottom - top, -1));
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
      } else {
        drawEmpty();
      }
    }
    scrollbar(content, offset);
  }

  /**
   * How much further Lunar's card and jam list scrolls than its content's overflow: window-base's scroll container
   * has 2 px of padding, top and bottom, and is 2 px taller than the grid's visible box. Measured at 1280x720: 23
   * cosmetics (8 rows, 1870 px) scroll 1234 px, the last card's name row ending at the grid's bottom.
   */
  static final double GRID_PADDING = 1;

  /** Lays the tab's list out at {@code content} units tall and returns how far it has scrolled, on the pixel grid. */
  private double gridOffset(double content) {
    return gridOffset(content, 0);
  }

  /** {@link #gridOffset(double)} for a list that scrolls {@code padding} units past its content. */
  private double gridOffset(double content, double padding) {
    scroll.limit(content - bodyH + padding);
    return scroll.offset(framebufferUnit());
  }

  /** The grid's scrollbar while its list scrolls, just outside the grid's right edge. */
  private void scrollbar(double content, double offset) {
    scrollbar(gridX + gridW + 3, bodyY, bodyH, content - bodyH + GRID_PADDING, offset);
  }

  /**
   * A list's scrollbar beside its box ({@code top}, {@code h} tall), while it scrolls {@code range} units: the thumb is
   * the visible share of the track, as a browser's, and moves with {@code offset}.
   */
  static void scrollbar(double x, double top, double h, double range, double offset) {
    if (range <= 0) return;
    double thumb = h * h / (h + range);
    LockerUi.rounded(x, top, 2, h, 1, LockerUi.CARD);
    LockerUi.rounded(x, top + (h - thumb) * offset / range, 2, thumb, 1, 0xff383a44);
  }

  /**
   * Lunar's jam cards (index5.js {@code ia}): the cover on the left; the name, then the genre chips, a dot and the
   * album, then the quoted lyric; the artist at the top right above the green play button. Measured in Lunar: 50 units
   * tall, inset 2 from the grid's sides and top, 54 apart.
   */
  private void drawJams(int mx, int my) {
    if (previewingJam != 0 && System.currentTimeMillis() >= previewEnds) stopJamPreview();
    List<Locker.Item> all = items();
    double content = all.size() * 54, offset = gridOffset(content, GRID_PADDING);
    GL11.glPushAttrib(GL11.GL_SCISSOR_BIT);
    GL11.glEnable(GL11.GL_SCISSOR_TEST);
    scissor(gridX, bodyY, gridW, bodyH);
    for (int i = (int) (offset / 54); i < Math.min(all.size(), (int) ((offset + bodyH) / 54) + 1); i++) {
      Locker.Item item = all.get(i);
      double yy = bodyY + i * 54 - offset;
      boolean over = my >= bodyY && my < bodyY + bodyH && LockerUi.hit(mx, my, gridX + 2, yy + 2, gridW - 4, 50);
      LockerUi.rounded(gridX + 2, yy + 2, gridW - 4, 50, 4, over ? 0xff22232b : 0xff1a1b21);
      // The card's contents, 2 units down with it (the cover half a unit more).
      yy += 2;
      net.minecraft.resource.Identifier art = LunarJams.thumbnail(item.id);
      if (art != null) LockerUi.texture(art, gridX + 8, yy + 8, 34, 34, 0, 1);
      LunarJams.Jam jam = LunarJams.metadata(item.id);
      double tx = gridX + 50, textW = gridW - 50 - 60;
      LockerUi.text(LockerUi.trim(item.name, textW, 8), tx, yy + 6, 8, LockerUi.MUTED, true);
      if (jam != null) {
        double cx = tx;
        for (String genre : jam.genres) {
          double cw = LockerUi.width(genre, 6) + 8;
          LockerUi.rounded(cx, yy + 19.5, cw, 11, 3, 0xff391949);
          LockerUi.text(genre, cx + 4, yy + 22, 6, 0xffc89cf0);
          cx += cw + 3;
        }
        if (!jam.album.isEmpty()) {
          if (!jam.genres.isEmpty()) {
            LockerUi.rounded(cx + 1, yy + 24.25, 1.5, 1.5, .75, 0xff5e606c);
            cx += 6;
          }
          LockerUi.text(LockerUi.trim(jam.album, gridX + gridW - 60 - cx, 6), cx, yy + 22, 6, 0xff797b87);
        }
        if (!jam.lyrics.isEmpty())
          LockerUi.text(LockerUi.trim("\"" + jam.lyrics + "\"", textW, 6, MEDIUM_ITALIC), tx, yy + 35.5, 6, LockerUi.MUTED, MEDIUM_ITALIC);
        LockerUi.text(jam.artist, gridX + gridW - 8 - LockerUi.width(jam.artist, 6, REGULAR), yy + 6, 6, 0xff999ba7, REGULAR);
      }
      // Lunar's play button (Yr): emerald-5, emerald-7 on hover; a red stop square while this jam previews.
      // Its play icon: Yr's 18 px svg with an 18 by 20 viewBox (16 by 18 px of ink, measured).
      boolean playing = previewingJam == item.id, overPlay = LockerUi.hit(mx, my, gridX + gridW - 24, yy + 15, 15, 20);
      if (playing) LockerUi.icon("stop", gridX + gridW - 19.5, yy + 20.5, 9, 0xffd13d38);
      else LockerUi.icon("play", gridX + gridW - 17.275, yy + 20.975, 9, overPlay ? 0xff156b2c : 0xff114b1f);
      // Lunar's jam tooltip to the right: name, Song, Artist, Album and the genres.
      if (over && jam != null && !overPlay) {
        LunarJams.Jam info = jam;
        int cardRight = gridX + gridW - 2;
        double cardTop = yy - 2;
        overlay = () -> jamTooltip(info, cardRight, cardTop);
      }
      double top = Math.max(yy, bodyY), bottom = Math.min(yy + 50, bodyY + bodyH);
      if (bottom > top) tiles.add(new Tile(item, gridX + 2, top, gridW - 4, bottom - top, -1));
    }
    GL11.glPopAttrib();
    scrollbar(content, offset);
    if (all.isEmpty()) {
      String problem = Locker.problem();
      if (problem != null) LockerUi.text(LockerUi.trim(problem, gridW, 12), gridX, bodyY + 30, 12, LockerUi.MUTED);
      else drawEmpty();
    }
  }

  /**
   * One card. Lunar's grid cards ({@code dr}): hovered and selected look the same, a 2 px outline (space alpha-9, or
   * emerald alpha-6 when equipped) and a lighter fill; expired cards are at 0.6 opacity with no hover. Slots have no
   * hover style.
   */
  /** The jam previewing from its play button (0 for none) and when its preview ends (Lunar's durationMillis timer). */
  private int previewingJam;
  private long previewEnds;

  /** Lunar's play button: starts this jam's preview, or stops it if it's the one playing. */
  private void toggleJamPreview(int id) {
    if (previewingJam == id) {
      stopJamPreview();
      return;
    }
    LunarJams.Jam jam = LunarJams.metadata(id);
    previewingJam = id;
    previewEnds = System.currentTimeMillis() + (jam == null ? 0 : jam.durationMillis);
    LunarJams.preview(id);
  }

  private void stopJamPreview() {
    previewingJam = 0;
    LunarJams.stopPreview();
  }

  /**
   * Lunar's jam tooltip ({@code oa}, placement right-start): 10 px right of the card and level with its top; 360 px of
   * content (name, Song, Artist, Album on the left, the genre chips at the top right) in the tooltip box, cut off where
   * the web view ends, 16 px (its scrollbar gutter) short of the window's right edge.
   */
  private void jamTooltip(LunarJams.Jam jam, int cardRight, double cardTop) {
    List<String> lines = List.of("Song: " + jam.song, "Artist: " + jam.artist, "Album: " + jam.album);
    double x = cardRight + 5, y = cardTop, w = 192, h = 53.5, viewRight = width / uiScale - 8;
    GL11.glPushAttrib(GL11.GL_SCISSOR_BIT);
    GL11.glEnable(GL11.GL_SCISSOR_TEST);
    scissor(0, 0, (int) viewRight, (int) Math.ceil(height / uiScale));
    try {
      LockerUi.rounded(x, y, w, h, 4, TOOLTIP);
      LockerUi.text(LockerUi.trim(jam.name, 140, 8, EXTRA_BOLD), x + 6, y + 5.5, 8, LockerUi.MUTED, EXTRA_BOLD);
      for (int i = 0; i < lines.size(); i++)
        LockerUi.text(LockerUi.trim(lines.get(i), 140, 7, REGULAR), x + 6, y + 18 + i * 11, 7, 0xff797b87, REGULAR);
      double cx = x + 186;
      for (String genre : jam.genres.reversed()) {
        double cw = LockerUi.width(genre, 6) + 9;
        cx -= cw;
        LockerUi.rounded(cx, y + 4, cw, 12, 3, 0xff391949);
        LockerUi.text(genre, cx + 4.5, y + 7, 6, 0xffc89cf0);
        cx -= 4;
      }
    } finally {
      GL11.glPopAttrib();
    }
  }

  private void drawTile(Locker.Item item, int xx, double yy, int ww, int hh, boolean over, int slot) {
    // Lunar dims expired cosmetic cards to 0.6; its emote and spray cards get no expiry props ({@code Yl}, {@code Dc}).
    boolean expired = item != null && item.kind == Locker.Kind.COSMETIC && Locker.expired(item) && slot < 0;
    if (!expired) {
      drawTileOpaque(item, xx, yy, ww, hh, over, slot);
      return;
    }
    float base = LockerUi.opacity;
    LockerUi.opacity = base * .6f;
    try {
      drawTileOpaque(item, xx, yy, ww, hh, false, slot);
    } finally {
      LockerUi.opacity = base;
    }
  }

  private void drawTileOpaque(Locker.Item item, int xx, double yy, int ww, int hh, boolean over, int slot) {
    boolean equipped = item != null && Locker.equipped(item);
    boolean inventory = slot < 0;
    int pictureH = hh;
    boolean lit = inventory && item != null
        && (over || same(item, selected) && item.kind == Locker.Kind.COSMETIC);
    int background = inventory && equipped ? 0xff123016 : lit ? 0xff2f313c : LockerUi.CARD;
    if (lit) LockerUi.rounded(xx - 1, yy - 1, ww + 2, pictureH + 2, 5, equipped ? 0xff165e26 : 0xff6e707b);
    LockerUi.rounded(xx, yy, ww, pictureH, 4, background);
    if (slot > 0) LockerUi.text(String.valueOf(slot), xx + 3.5, yy + 2.25, 6, 0xff797b87, true);
    if (item == null) return;
    if (slot > 0 && over && hoveredSlot != slot) {
      hoveredSlot = slot;
      slotHoverStart = System.nanoTime();
    }
    else if (slot > 0 && !over && hoveredSlot == slot) hoveredSlot = 0;
    if (LockerUi.opacity < 1) {
      int ph = pictureH;
      Translucent.draw(() -> drawPicture(item, xx, yy, ww, ph, over, slot > 0 ? slotHoverStart : hoverStart, inventory), LockerUi.opacity, xx, yy, ww, pictureH);
    } else drawPicture(item, xx, yy, ww, pictureH, over, slot > 0 ? slotHoverStart : hoverStart, inventory);
    GL11.glDisable(GL11.GL_DEPTH_TEST);
    if (inventory) {
      // Top-left badges, Lunar's order: the padlock of an expiring or expired item, Discord rewards and "Active in
      // outfits" in a row, the gift below them.
      double bx = xx + 4;
      if (item.kind == Locker.Kind.EMOTE) {
        // Lunar's emote "?": loops, duration, animator and when you got it, beside the icon.
        LockerUi.icon("help", bx, yy + 4, 8, equipped ? 0xcc1f9a45 : 0xcc5e606c);
        if (LockerUi.hit(lastMouseX, lastMouseY, (int) bx, yy + 4, 8, 8)) {
          List<String> lines = new ArrayList<>(LunarEmotes.cardInfo(item.id));
          long acquired = Locker.acquired(item);
          if (acquired > 0) lines.add("Acquired at: " + ACQUIRED.format(java.time.LocalDateTime.ofInstant(
              java.time.Instant.ofEpochMilli(acquired), java.time.ZoneId.systemDefault())));
          // Lunar's "?" tooltip: right-start, tippy's 10 px (5 unit) offset from the icon.
          double tipX = bx + 13, tipY = yy + 4;
          if (!lines.isEmpty()) overlay = () -> infoTooltip(lines, tipX, tipY);
        }
        bx += 10;
      }
      // The padlock is a cosmetic card's only; Lunar's emote and spray cards pass no expiry.
      String expiry = item.kind == Locker.Kind.COSMETIC ? Locker.expiryText(item) : null;
      if (expiry != null) {
        LockerUi.icon("lock", bx, yy + 4, 7, equipped ? 0xff1f9a45 : 0xff5e606c);
        if (LockerUi.hit(lastMouseX, lastMouseY, (int) bx, yy + 4, 7, 7)) overlay = () -> tooltip(expiry, lastMouseX, lastMouseY);
        bx += 10;
      }
      int reward = Locker.discordReward(item);
      if (reward > 0) {
        LockerUi.icon("discord", bx, yy + 4, 8, 0xccb1b3c0);
        String text = reward == 2 ? "Reward for wearing the Lunar Client server tag on Discord" : "Reward for being in the Lunar Client Discord";
        if (LockerUi.hit(lastMouseX, lastMouseY, (int) bx, yy + 4, 8, 8)) overlay = () -> tooltip(text, lastMouseX, lastMouseY);
        bx += 10;
      }
      List<String> inOutfits = item.kind == Locker.Kind.COSMETIC ? Locker.outfitsWith(item.id) : List.of();
      if (!inOutfits.isEmpty()) {
        LockerUi.icon("grid", bx, yy + 4, 8, equipped ? 0x9900ff65 : 0x99b1b3c0);
        if (LockerUi.hit(lastMouseX, lastMouseY, (int) bx, yy + 4, 8, 8)) {
          List<String> lines = new ArrayList<>();
          lines.add("Active in outfits:");
          inOutfits.forEach(n -> lines.add(n.replace('\n', ' ')));
          overlay = () -> tooltipBeside(lines, lastMouseX, lastMouseY);
        }
      }
      // Lunar's spray cards have no gifter ({@code Dc}); cosmetics and emotes show the gift.
      String[] gift = item.kind == Locker.Kind.SPRAY ? null : Locker.gift(item);
      if (gift != null) {
        double gy = yy + (bx > xx + 4 || !inOutfits.isEmpty() ? 15.5 : 4);
        LockerUi.icon("gift", xx + 4, gy, 7, equipped ? 0xff1f9a45 : 0xff5e606c);
        if (LockerUi.hit(lastMouseX, lastMouseY, xx + 4, (int) gy, 7, 7)) overlay = () -> giftTooltip(gift, xx + 4, gy);
      }
      // Name row: the favourite star, the name, and Lunar's green NEW dot ({@code qe}'s {@code Bn}).
      boolean fresh = SeenCosmetics.isNew(item);
      boolean star = Locker.favorite(item);
      // With the dot, Lunar centres the name in the row left of it (measured: the dot's centre 5.25 in from the edge).
      double nameW = Math.min(LockerUi.width(item.name.replaceAll(" +", " "), 7), ww - (fresh ? 16 : 4) - (star ? 10 : 0));
      double left = xx + ((fresh ? ww - 9.25 : ww) - nameW - (star ? 10 : 0)) / 2d;
      if (star) LockerUi.icon("star", left, yy + pictureH + 5, 7, 0xffffc53d);
      LockerUi.text(LockerUi.trim(item.name.replaceAll(" +", " "), nameW, 7), left + (star ? 10 : 0), yy + pictureH + 5.5, 7, LockerUi.TEXT);
      if (fresh) LockerUi.rounded(xx + ww - 7.25, yy + pictureH + 7.5, 4, 4, 2, LockerUi.GREEN);
      if (equipped) {
        // Lunar's banner: a check and "Equipped" across the card's foot.
        LockerUi.rounded(xx, yy + pictureH - 12, ww, 12, 4, 0xb3006400);
        LockerUi.rect(xx, yy + pictureH - 12, ww, 5, 0xb3006400);
        double tw = LockerUi.width("Equipped", 6.5) + 8.5, tx = xx + (ww - tw) / 2d;
        LockerUi.icon("check-circle", tx, yy + pictureH - 9, 6, 0xff3dd68c);
        LockerUi.text("Equipped", tx + 8.5, yy + pictureH - 9, 6.5, 0xff3dd68c);
        // Lunar's emote and spray banners say where: "Equipped In:" then "Slot N (Page M)" per slot, above.
        if ((item.kind == Locker.Kind.EMOTE || item.kind == Locker.Kind.SPRAY)
            && LockerUi.hit(lastMouseX, lastMouseY, xx, yy + pictureH - 12, ww, 12)) {
          Map<Integer, Integer> slots = item.kind == Locker.Kind.EMOTE ? Locker.wheel() : Locker.sprayWheel();
          List<String> lines = new ArrayList<>(List.of("Equipped In:"));
          slots.forEach((slotNumber, id) -> {
            if (id == item.id) lines.add("Slot " + slotNumber + " (Page " + ((slotNumber - 1) / 8 + 1) + ")");
          });
          double bannerY = yy + pictureH - 12;
          int cx = xx + ww / 2;
          if (lines.size() > 1) overlay = () -> equippedInTooltip(lines, cx, bannerY);
        }
      }
    } else {
      // Lunar's emote slot (_s): a 16 px music note over its top-left corner when a jam is attached (its tooltip is
      // the jam's name); on hover the trash button and, with a jam, "Remove Jam" below it.
      int jam = item.kind == Locker.Kind.EMOTE ? Locker.wheelJam(slot) : 0;
      if (jam > 0) {
        LockerUi.icon("music", xx - 4, yy - 4, 8, 0xff797b87);
        if (LockerUi.hit(lastMouseX, lastMouseY, xx - 6, yy - 6, 12, 12)) {
          String name = jamName(jam);
          overlay = () -> tooltipLines(List.of(name), xx, yy - 6);
        }
      }
      if (over) {
        LockerUi.rounded(xx + ww - 7, yy - 3, 10, 10, 5, 0xff383a44);
        LockerUi.icon("remove", xx + ww - 5, yy - 1, 6, LockerUi.MUTED);
        if (jam > 0) {
          LockerUi.rounded(xx + ww - 7, yy + 8, 10, 10, 5, 0xff383a44);
          LockerUi.icon("music-off", xx + ww - 5, yy + 10, 6, LockerUi.MUTED);
          if (LockerUi.hit(lastMouseX, lastMouseY, xx + ww - 7, yy + 8, 10, 10))
            overlay = () -> tooltip("Remove Jam", lastMouseX, lastMouseY);
        }
      }
    }
  }

  private static String jamName(int id) {
    for (LunarJams.Jam jam : LunarJams.catalog()) if (jam.id == id) return jam.name;
    return "Jam " + id;
  }

  /**
   * A tile's picture, clipped to the card, as Lunar's cards draw it: a cosmetic on the mannequin in its type's
   * display ({@link ModelDisplay#of}) at the card's own zoom of 1, or alone and fitted to its size for the types
   * without one (pets, companions, wristwear, shields); an emote on the astronaut in the FRONT display at 0.85;
   * sprays fill 65% of the card.
   */
  /**
   * {@code hoverSince}: when the hover began (a slot's own, as Lunar's slots start their emote on mouse enter);
   * {@code inGrid}: a card of the scrolling grid, so the grid's edges clip it too (slots stand outside it).
   */
  private void drawPicture(Locker.Item item, int xx, double yy, int ww, int hh, boolean over, long hoverSince, boolean inGrid) {
    if (item.kind == Locker.Kind.SPRAY) {
      net.minecraft.resource.Identifier art = LunarSprays.texture(item.id);
      double side = Math.min(ww, hh) * .65;
      if (art != null) LockerUi.texture(art, xx + (ww - side) / 2, yy + (hh - side) / 2, side, side, 0, 1);
      return;
    }
    float elapsed = over ? (System.nanoTime() - hoverSince) / 50000000f : 0;
    // Lunar's emote cards hold the emote's middle frame until hovered, then play it.
    if (!over && item.kind == Locker.Kind.EMOTE) elapsed = LunarEmotes.middle(item.id);
    GL11.glPushAttrib(GL11.GL_SCISSOR_BIT);
    GL11.glEnable(GL11.GL_SCISSOR_TEST);
    double top = yy, bottom = yy + hh;
    if (inGrid) {
      top = Math.max(top, bodyY);
      bottom = Math.min(bottom, bodyY + bodyH);
    }
    scissor(xx, top, ww, Math.max(0, bottom - top));
    try {
      ModelDisplay display = cardDisplay(item);
      if (display == null) LockerPreview.drawAlone(item, xx + ww / 2d, yy + hh / 2d, ww, hh);
      else LockerPreview.draw(item, new LockerPreview.View(display, xx, yy, ww, hh, item.kind == Locker.Kind.EMOTE ? .85 : 1), elapsed);
    } finally {
      GL11.glPopAttrib();
    }
  }

  /** A card's display: its cosmetic type's ({@link ModelDisplay#card}), FRONT for emotes and the rest. */
  static ModelDisplay cardDisplay(Locker.Item item) {
    Assets.Entry entry = item.kind == Locker.Kind.COSMETIC ? Assets.catalog.get(item.id) : null;
    return entry == null ? ModelDisplay.FRONT : ModelDisplay.card(entry.category);
  }

  /** Lunar's small cosmetic tiles (the equipped list, a fit's items) draw every cosmetic alone at 0.8. */
  private void drawAloneTile(Locker.Item item, double x, double y, double w, double h) {
    LockerPreview.drawAlone(item, x + w / 2, y + h / 2, w, h);
  }

  private void drawEquipped(int mx, int my) {
    int rx = x + w - right - 10, rw = right;
    LockerUi.rounded(rx, bodyY - 1, rw, bodyH + 1, 4, LockerUi.PANEL);
    if (category.equals("outfit")) {
      drawFitPanel(mx, my, rx, rw);
      return;
    }
    if (category.equals("spray") || category.equals("emote") || category.equals("jam")) {
      int cw = 44, ch = 44, gap = 8;
      int startX = rx + (rw - (cw * 2 + gap)) / 2;
      int startY = bodyY + (bodyH - 18 - (ch * 4 + gap * 3)) / 2;
      for (int i = 0; i < 8; i++) {
        int slot = page * 8 + i + 1;
        int xx = startX + (i % 2) * (cw + gap), yy = startY + (i / 2) * (ch + gap);
        Locker.Item item = category.equals("spray") ? sprayItem(Locker.sprayWheel().get(slot))
            : EmoteWheelScreen.find(Locker.wheel().get(slot));
        if (i == 0) LockerTour.target(category.equals("spray") ? "sprayTour2-2" : "emoteTour2-2", xx, yy, cw, ch);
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
      // Lunar's loadout dummy wears the applied outfit's skin (Rl's skinOverride).
      Outfit wornOutfit = Locker.outfitList().get(Locker.selectedOutfit());
      LockerPreview.withSkin(Locker.outfitSkin(wornOutfit), () -> drawLoadout(mx, my, rx, rw));
    }
  }

  /**
   * Lunar's right side while a cosmetic's settings are open (index5.js {@code Il} and {@code Tl}): the cosmetic's name
   * in a card with the Locker's close button beside it, your skin wearing only that cosmetic (its own display's turns
   * at DUMMY's position and zoom, 0.65, draggable, no highlight or toolbar) over "Editing" and its name, then the back arrow and Equip / Unequip.
   */
  private void drawEditingPanel(int mx, int my, int rx, int rw) {
    Locker.Item item = editing.item;
    LockerUi.rounded(rx, y + 8, rw - 23, 18, 4, LockerUi.CARD);
    LockerUi.centeredBold(LockerUi.trim(item.name.replaceAll(" +", " "), rw - 35, 8), rx + (rw - 23) / 2d, y + 12.5, 8, LockerUi.MUTED);
    boolean overClose = LockerUi.hit(mx, my, rx + rw - 18, y + 8, 18, 18);
    LockerUi.rounded(rx + rw - 18, y + 8, 18, 18, 4, overClose ? LockerUi.HOVER : LockerUi.CARD);
    LockerUi.centered("\u00d7", rx + rw - 9, y + 9.5, 13, overClose ? LockerUi.TEXT : LockerUi.MUTED);
    int py = y + 33, ph = 289, by = buttonY();
    LockerUi.rounded(rx, py, rw, ph, 5, LockerUi.PANEL);
    previewDragged(mx, my);
    Locker.requestPreview(item);
    ModelDisplay display = cardDisplay(item);
    GL11.glPushAttrib(GL11.GL_SCISSOR_BIT);
    GL11.glEnable(GL11.GL_SCISSOR_TEST);
    double pixels = uiScale * minecraft.width / width;
    GL11.glScissor((int) (rx * pixels), (int) (minecraft.height - (py + ph) * pixels), (int) (rw * pixels), (int) (ph * pixels));
    try {
      LockerPreview.drawPlayer(List.of(Locker.equipment(item.id)), item.id,
          new LockerPreview.View(display == null ? ModelDisplay.DEFAULT : display, rx, py, rw, ph, PREVIEW_ZOOM + previewZoom,
              previewYaw, previewPitch, previewPanX, previewPanY).ignoringDisplayZoomOffsets());
    } finally {
      GL11.glPopAttrib();
    }
    GL11.glDisable(GL11.GL_DEPTH_TEST);
    LockerUi.centered("Editing", rx + rw / 2d, y + 291.2, 6, LockerUi.MUTED);
    LockerUi.centeredBold(LockerUi.trim(item.name.replaceAll(" +", " "), rw - 12, 8), rx + rw / 2d, y + 304.8, 8, LockerUi.TEXT);
    boolean equipped = Locker.equipped(item), overButton = LockerUi.hit(mx, my, rx + 25, by, rw - 25, 19);
    boolean back = LockerUi.hit(mx, my, rx, by, 20, 19);
    LockerUi.rounded(rx, by, 20, 19, 4, back ? LockerUi.HOVER : LockerUi.CARD);
    LockerUi.icon("undo", rx + 5, by + 4.5, 10, LockerUi.MUTED);
    LockerTour.target("cosmeticTour3", rx + 25, by, rw - 25, 19);
    LockerUi.rounded(rx + 25, by, rw - 25, 19, 4,
        equipped ? (overButton ? 0xff7a1c1c : 0xff5c1414) : (overButton ? 0xff12572a : 0xff0d3d1a));
    String label = equipped ? "Unequip" : "Equip";
    int labelColor = equipped ? 0xffff8f88 : LockerUi.GREEN;
    double lw = LockerUi.width(label, 8, true) + 11, lx = rx + 25 + (rw - 25 - lw) / 2;
    LockerUi.icon(equipped ? "cross-circle" : "check-circle", lx, by + 5.5, 7.5, labelColor);
    LockerUi.text(label, lx + 11, by + 5.5, 8, labelColor, true);
  }

  /**
   * Lunar's "Your Loadout" panel: the outfit's name, then your own skin wearing the selected outfit plus the selected
   * cosmetic, which can be dragged to turn and scrolled to zoom, with Lunar's toolbar (Hide Cosmetic Highlights, the
   * equipped list) and highlights, then the cosmetic's settings and Equip / Unequip below.
   */
  private void drawLoadout(int mx, int my, int rx, int rw) {
    drawOutfitHeader(mx, my, rx, rw);
    int top = bodyY - 3;
    LockerUi.rect(rx, top + 27, rw, previewTop() + previewHeight() - top - 27, LockerUi.PANEL);
    int py = previewTop(), ph = previewHeight(), by = buttonY();
    previewDragged(mx, my);
    Locker.Item shown = selected != null && selected.kind == Locker.Kind.COSMETIC ? selected : null;
    if (shown != null) Locker.requestPreview(shown);
    if (shown != toolFollows) {
      toolFollows = shown;
      if (shown != null) followTool(shown);
    }
    boolean equipped = shown != null && Locker.equipped(shown);
    boolean overButton = shown != null && LockerUi.hit(mx, my, rx + 25, by, rw - 25, 19);
    List<Equipped> worn = Locker.loadoutPreview(null);
    GL11.glPushAttrib(GL11.GL_SCISSOR_BIT);
    GL11.glEnable(GL11.GL_SCISSOR_TEST);
    double pixels = uiScale * minecraft.width / width;
    GL11.glScissor((int) (rx * pixels), (int) (minecraft.height - (py + ph) * pixels), (int) (rw * pixels), (int) (ph * pixels));
    try {
      LockerPreview.View view = previewView(rx, py, rw, ph);
      int chosen = shown == null ? -1 : shown.id;
      List<Equipped> wearing = Locker.loadoutPreview(shown);
      LockerPreview.held = heldStack();
      // Lunar names (and outlines) the worn cosmetic under the cursor; re-checked when the cursor moves.
      boolean overModel = overPreview(mx, my) && !overToolbar(mx, my, rx, rw) && !overItemPicker(mx, my, rx)
          && previewDrag < 0 && pressed == null && menu == null && modal == null;
      if (overModel) {
        int px = Mouse.getX(), py2 = Mouse.getY();
        if (px != pickX || py2 != pickY) {
          pickX = px;
          pickY = py2;
          hovered = LockerPreview.pick(wearing, view, px, py2);
        }
        // Lunar names the hovered cosmetic unless it's the selected one.
        if (hovered >= 0 && hovered != chosen) {
          Assets.Entry entry = Assets.catalog.get(hovered);
          if (entry != null) overlay = () -> tooltip(entry.name, mx, my);
        }
      } else {
        pickX = -1;
        hovered = -1;
      }
      LockerPreview.drawPlayer(wearing, chosen, view);
      if (highlights) {
        // Lunar: white on the hovered (or list-hovered) cosmetic unless it's the selected one, then the selection.
        int white = forced >= 0 ? forced : hovered;
        if (white >= 0 && white != chosen)
          LockerPreview.highlight(wearing, chosen, white, Highlight.WHITE, view, rx, py, rw, ph);
        if (chosen >= 0)
          LockerPreview.highlight(wearing, chosen, chosen, Highlight.selectedColor(equipped, overButton), view, rx, py, rw, ph);
      }
    } finally {
      LockerPreview.held = null;
      GL11.glPopAttrib();
    }
    GL11.glDisable(GL11.GL_DEPTH_TEST);
    drawToolbar(mx, my, rx, rw, worn, chosenId());
    drawItemPicker(mx, my, rx);
    // Lunar's warnings, stacked under the name: unsupported cosmetics in the outfit, then hidden types. The name
    // moves up to make room.
    int chipY = py + ph - 24;
    boolean hidden = drawHiddenTypes(mx, my, rx, rw, chipY);
    if (drawUnsupported(mx, my, rx, rw, hidden ? chipY - 17 : chipY, worn)) {
      chipY -= hidden ? 17 : 0;
      hidden = true;
    }
    if (shown == null) {
      // Lunar's info strip under the preview.
      LockerUi.rounded(rx, by, rw, 19, 4, LockerUi.PANEL);
      String text = Locker.problem() == null ? "Select a cosmetic to preview it" : "Not loaded";
      hint(text, rx, by, rw);
      return;
    }
    int nameY = hidden ? chipY - 17 : chipY + 3;
    if (editing != null) LockerUi.centered("Editing", rx + rw / 2d, nameY - 9, 6, LockerUi.MUTED);
    else if (!equipped) LockerUi.centered("Previewing", rx + rw / 2d, nameY - 9, 6, LockerUi.MUTED);
    LockerUi.centeredBold(LockerUi.trim(shown.name.replaceAll(" +", " "), rw - 12, 8), rx + rw / 2d, nameY, 8, LockerUi.TEXT);
    String discord = discordCta(shown);
    if (discord != null) {
      // Lunar's locked Discord reward (ll): no settings button; Equip becomes a secondary Discord button.
      boolean over = LockerUi.hit(mx, my, rx, by, rw, 19);
      LockerTour.target("cosmeticTour3", rx, by, rw, 19);
      LockerUi.rounded(rx, by, rw, 19, 4, over ? 0xff282a34 : LockerUi.CARD);
      double dw = LockerUi.width(discord, 8, true) + 12, dx = rx + (rw - dw) / 2;
      LockerUi.icon("discord", dx, by + 5.5, 8, LockerUi.TEXT);
      LockerUi.text(discord, dx + 12, by + 5.5, 8, LockerUi.TEXT, true);
      return;
    }
    // The settings button; while editing it's Lunar's back button.
    LockerTour.target("cosmeticTour4", rx, by, 20, 19);
    LockerTour.target("cosmeticTour3", rx + 25, by, rw - 25, 19);
    boolean gear = LockerUi.hit(mx, my, rx, by, 20, 19);
    LockerUi.rounded(rx, by, 20, 19, 4, gear ? LockerUi.HOVER : LockerUi.CARD);
    LockerUi.icon(editing != null ? "left" : "settings", rx + 6, by + 5.5, 8, LockerUi.MUTED);
    if (overButton && !equipped) {
      // Lunar's Equip tooltip lists what equipping would take off (other types only).
      List<String> lose = Locker.willUnequip(shown);
      if (!lose.isEmpty()) {
        List<String> lines = new ArrayList<>();
        lines.add("Equipping " + shown.name.replaceAll(" +", " ") + " will unequip:");
        lines.addAll(lose);
        overlay = () -> tooltipLines(lines, rx + 25 + (rw - 25) / 2, by);
      }
    }
    LockerUi.rounded(rx + 25, by, rw - 25, 19, 4,
        equipped ? (overButton ? 0xff7a1c1c : 0xff5c1414) : (overButton ? 0xff12572a : 0xff0d3d1a));
    String label = equipped ? "Unequip" : "Equip";
    int labelColor = equipped ? 0xffff8f88 : LockerUi.GREEN;
    double lw = LockerUi.width(label, 8, true) + 11, lx = rx + 25 + (rw - 25 - lw) / 2;
    LockerUi.icon(equipped ? "cross-circle" : "check-circle", lx, by + 5.5, 7.5, labelColor);
    LockerUi.text(label, lx + 11, by + 5.5, 8, labelColor, true);
  }

  /** Selects a cosmetic from outside the grid (the equipped list) and scrolls the grid to it, as Lunar does. */
  private void select(Locker.Item item) {
    selected = item;
    setEditing(null);
    int index = items().indexOf(item);
    if (index < 0) return;
    // Lunar's revealCosmetic: scrollToIndex puts the row above the item's at the top, at once.
    scroll.jump(Math.max(0, (index / columns() - 1) * stride()));
  }

  /** Lunar's card over the right panel: the outfit's name (bold, up to two lines) and its Switch Outfit button. */
  private void drawOutfitHeader(int mx, int my, int rx, int rw) {
    Outfit selected = Locker.outfitList().get(Locker.selectedOutfit());
    String outfit = selected == null ? null : selected.name();
    int top = bodyY - 3;
    LockerUi.rounded(rx, top, rw, 27, 4, LockerUi.CARD);
    // Lunar wraps the name by words with no ellipsis: a long word runs past the line (under the swap button).
    List<String> name = LockerUi.wrapWords(outfit == null ? "" : outfit.replace('\n', ' '), rw - 36, 7.5, true);
    if (name.size() > 2) name = name.subList(0, 2);
    double outfitY = top + (name.size() > 1 ? 4.5 : 9.5);
    // Lunar centres a name that fits on one line; a longer one wraps from the left. Both in its muted grey.
    if (name.size() == 1) LockerUi.centeredBold(name.get(0), rx + rw / 2d, outfitY, 7.5, LockerUi.MUTED);
    else for (int i = 0; i < name.size(); i++) LockerUi.text(name.get(i), rx + 6.5, outfitY + i * 10.5, 7.5, LockerUi.MUTED, true);
    boolean swap = LockerUi.hit(mx, my, rx + rw - 27, top + 6, 15, 15);
    LockerUi.icon("swap", rx + rw - 23.5, top + 9.5, 8, swap ? LockerUi.TEXT : 0xff888a96);
    if (swap) overlay = () -> tooltip("Switch Outfit", mx, my);
  }

  private int chosenId() {
    return selected != null && selected.kind == Locker.Kind.COSMETIC ? selected.id : -1;
  }

  /** Where the loadout's bottom row (settings and Equip, or the info strip) sits. */
  private int buttonY() {
    return y + h - 31;
  }

  /** Lunar's preview toolbar card: top right of the preview, 20 wide. */
  private int toolbarHeight(List<Equipped> worn) {
    return showEquipped ? 37 + worn.size() * 17 : 37;
  }

  private boolean overToolbar(int mx, int my, int rx, int rw) {
    return LockerUi.hit(mx, my, rx + rw - 30, previewTop() + 12, 20, toolbarHeight(Locker.loadoutPreview(null)));
  }

  /** The held item: a vanilla tool of the picked material and type, or nothing. */
  /**
   * Lunar's {@code setSelectedCosmetic}: selecting an item cosmetic makes the preview hold its kind of tool, in its
   * material when 1.8 has it ({@code U1}); a hand cosmetic empties the hand.
   */
  private void followTool(Locker.Item item) {
    Assets.Entry entry = Assets.catalog.get(item.id);
    if (entry == null) return;
    if (entry.category.equalsIgnoreCase("hand")) {
      heldType = HELD_TYPES.length - 1;
      return;
    }
    String material = entry.itemMaterial.toLowerCase(Locale.ROOT);
    int type = Arrays.asList(HELD_TYPES).indexOf(entry.category);
    if (material.isEmpty() || type < 0) return;
    int index = Arrays.asList(HELD_MATERIALS).indexOf(material);
    if (index >= 0) heldMaterial = index;
    heldType = type;
  }

  private net.minecraft.item.ItemStack heldStack() {
    String type = HELD_TYPES[heldType];
    if (type.isEmpty()) return null;
    String material = HELD_MATERIALS[heldMaterial];
    String key = (material.equals("wood") ? "wooden" : material.equals("gold") ? "golden" : material) + "_" + type;
    net.minecraft.item.Item item = net.minecraft.item.Item.byKey(key);
    return item == null ? null : new net.minecraft.item.ItemStack(item);
  }

  /** A tool's 1.8 item texture (the picker's icons), e.g. textures/items/gold_axe.png. */
  private static net.minecraft.resource.Identifier toolTexture(int material, int type) {
    String name = HELD_MATERIALS[material].equals("wood") ? "wood" : HELD_MATERIALS[material];
    return new net.minecraft.resource.Identifier("textures/items/" + name + "_" + HELD_TYPES[type] + ".png");
  }

  /** Lunar's tooltip names: "Diamond Axe", or "No item selected". */
  private static String toolName(int material, int type) {
    if (HELD_TYPES[type].isEmpty()) return "No item selected";
    String m = HELD_MATERIALS[material], t = HELD_TYPES[type];
    return Character.toUpperCase(m.charAt(0)) + m.substring(1) + " " + Character.toUpperCase(t.charAt(0)) + t.substring(1);
  }

  /** Picker geometry: the button at the preview's top left; open, the materials below it and the types beside it. */
  private double pickerX(int rx) {
    return rx + 10;
  }

  private boolean overItemPicker(int mx, int my, int rx) {
    double px = pickerX(rx), py = previewTop() + 12;
    if (LockerUi.hit(mx, my, (int) px, (int) py, 20, 20)) return true;
    if (!heldPicker) return false;
    return LockerUi.hit(mx, my, (int) px + 20, (int) py, 6 * 17 + 4, 20)
        || !HELD_TYPES[heldType].isEmpty() && LockerUi.hit(mx, my, (int) px, (int) py + 20, 20, 5 * 14 + 4);
  }

  private void drawPickerButton(int mx, int my, double bx, double by, boolean selected, int material, int type, String tip) {
    boolean over = LockerUi.hit(mx, my, (int) bx, (int) by, 15, 15);
    if (selected || over) LockerUi.rounded(bx, by, 15, 15, 4, selected ? 0xff3c3e4b : 0xff2f303b);
    if (HELD_TYPES[type].isEmpty()) LockerUi.icon("cross-circle", bx + 4, by + 4, 7, 0xffb0b1b6);
    else LockerUi.texture(toolTexture(material, type), bx + 2.5, by + 2.5, 10, 10, 0, 1);
    if (over) overlay = () -> tooltipLeft(tip, (int) bx - 3, (int) by + 7);
  }

  /**
   * Lunar's "Select item to preview" (index5.js): a button showing the held tool; open, a row of tool types (with
   * no item last) and, while a tool is held, a column of materials. Only the loadout preview holds it.
   */
  private void drawItemPicker(int mx, int my, int rx) {
    double px = pickerX(rx), py = previewTop() + 12;
    LockerUi.rounded(px, py, 20, 20, 4, LockerUi.CARD);
    boolean over = LockerUi.hit(mx, my, (int) px + 2, (int) py + 2, 16, 16);
    if (heldPicker || over) LockerUi.rounded(px + 2.5, py + 2.5, 15, 15, 4, heldPicker ? 0xff3c3e4b : 0xff2f303b);
    if (HELD_TYPES[heldType].isEmpty()) LockerUi.icon("cross-circle", px + 6.5, py + 6.5, 7, 0xffb0b1b6);
    else LockerUi.texture(toolTexture(heldMaterial, heldType), px + 5, py + 5, 10, 10, 0, 1);
    if (over) overlay = () -> tooltipLeft("Select item to preview", (int) px - 3, (int) py + 10);
    if (!heldPicker) return;
    LockerUi.rounded(px + 20, py, 6 * 17 + 4, 20, 4, LockerUi.CARD);
    for (int t = 0; t < HELD_TYPES.length; t++)
      drawPickerButton(mx, my, px + 22.5 + t * 17, py + 2.5, t == heldType, heldMaterial, t, toolName(heldMaterial, t));
    if (HELD_TYPES[heldType].isEmpty()) return;
    LockerUi.rounded(px, py + 20, 20, 5 * 14 + 4, 4, LockerUi.CARD);
    for (int m = 0; m < HELD_MATERIALS.length; m++)
      drawPickerButton(mx, my, px + 2.5, py + 22 + m * 14, m == heldMaterial, m, heldType, toolName(m, heldType));
  }

  private boolean itemPickerClick(int mx, int my, int rx) {
    double px = pickerX(rx), py = previewTop() + 12;
    if (LockerUi.hit(mx, my, (int) px, (int) py, 20, 20)) {
      heldPicker = !heldPicker;
      return true;
    }
    if (!heldPicker) return false;
    for (int t = 0; t < HELD_TYPES.length; t++)
      if (LockerUi.hit(mx, my, (int) (px + 22.5 + t * 17), (int) py + 2, 15, 16)) {
        LockerUi.click();  // Lunar's selectPreviewType clicks even for the type already held
        heldType = t;
        return true;
      }
    if (!HELD_TYPES[heldType].isEmpty())
      for (int m = 0; m < HELD_MATERIALS.length; m++)
        if (LockerUi.hit(mx, my, (int) px + 2, (int) (py + 22 + m * 14), 16, 15)) {
          if (m != heldMaterial) LockerUi.click();
          heldMaterial = m;
          return true;
        }
    return overItemPicker(mx, my, rx);
  }

  /**
   * Lunar's toolbar at the preview's top right: Hide Cosmetic Highlights (eye) and Show Equipped Cosmetics (shirt),
   * which lists the outfit's cosmetics; hovering one highlights it in the preview, clicking selects it.
   */
  private void drawToolbar(int mx, int my, int rx, int rw, List<Equipped> worn, int chosen) {
    double tx = rx + rw - 30, ty = previewTop() + 12;
    LockerUi.rounded(tx, ty, 20, toolbarHeight(worn), 4, LockerUi.CARD);
    boolean eye = LockerUi.hit(mx, my, (int) tx + 2, (int) ty + 2, 16, 16);
    LockerUi.rounded(tx + 2.5, ty + 2.5, 15, 15, 4, highlights ? (eye ? 0xff3c3e4b : 0xff2f303b) : (eye ? 0xff2f303b : LockerUi.CARD));
    // Lunar's eye is a 16 px icon; space-11 on the primary button (highlights on, measured).
    LockerUi.icon(highlights ? "eye-off" : "eye", tx + 6, ty + 6, 8, eye ? 0xffb5b7bf : highlights ? LockerUi.MUTED : 0xff888a96);
    if (eye) overlay = () -> tooltipLeft(highlights ? "Hide Cosmetic Highlights" : "Highlight Cosmetics", (int) tx - 3, (int) ty + 10);
    boolean shirt = LockerUi.hit(mx, my, (int) tx + 2, (int) ty + 20, 16, 16);
    LockerUi.rounded(tx + 2.5, ty + 20, 15, 15, 4, showEquipped || shirt ? 0xff3c3e4b : LockerUi.CARD);
    // Measured in Lunar: #a6a6aa, white on hover.
    LockerUi.icon("all", tx + 6.5, ty + 24, 7, showEquipped || shirt ? 0xffffffff : 0xffa6a6aa);
    if (shirt) overlay = () -> tooltipLeft(showEquipped ? "Hide Equipped Cosmetics" : "Show Equipped Cosmetics", (int) tx - 3, (int) ty + 27);
    forced = -1;
    if (!showEquipped) return;
    for (int i = 0; i < worn.size(); i++) {
      Equipped item = worn.get(i);
      double iy = ty + 37 + i * 17;
      boolean over = LockerUi.hit(mx, my, (int) tx + 2, (int) iy, 16, 16);
      if (item.id == chosen || over) LockerUi.rounded(tx + 2.5, iy, 15, 15, 4, 0xff3c3e4b);
      Locker.Item tile = itemOf(item.id);
      if (tile != null) {
        drawAloneTile(tile, tx + 2.5, iy, 15, 15);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
      }
      if (over) {
        forced = item.id;
        Assets.Entry entry = Assets.catalog.get(item.id);
        if (entry != null) overlay = () -> tooltipLeft(entry.name, (int) tx - 3, (int) iy + 7);
      }
    }
  }

  /** Handles a click on the toolbar; true if it was there. */
  private boolean toolbarClick(int mx, int my, int rx, int rw) {
    double tx = rx + rw - 30, ty = previewTop() + 12;
    if (LockerUi.hit(mx, my, (int) tx + 2, (int) ty + 2, 16, 16)) {
      highlights = !highlights;
      return true;
    }
    if (LockerUi.hit(mx, my, (int) tx + 2, (int) ty + 20, 16, 16)) {
      showEquipped = !showEquipped;
      return true;
    }
    if (!showEquipped) return overToolbar(mx, my, rx, rw);
    List<Equipped> worn = Locker.loadoutPreview(null);
    for (int i = 0; i < worn.size(); i++)
      if (LockerUi.hit(mx, my, (int) tx + 2, (int) (ty + 37 + i * 17), 16, 16)) {
        Locker.Item item = itemOf(worn.get(i).id);
        if (item != null) select(item);
        return true;
      }
    return overToolbar(mx, my, rx, rw);
  }

  /**
   * Lunar's preview hint ({@code bs}): a 16 px info icon (space-11 at 60%), a 10 px gap and 13 px text in space-10 at
   * weight 450 (drawn as Regular), centred together in the 19-unit strip at (x, y, w).
   */
  static void hint(String text, double x, double y, double w) {
    double tw = LockerUi.width(text, 6.5, REGULAR) + 13, left = x + (w - tw) / 2;
    LockerUi.icon("info", left, y + 5.5, 8, 0x99b1b3c0);
    LockerUi.text(text, left + 13, y + 6, 6.5, 0xff797b87, REGULAR);
  }

  /**
   * Lunar's tooltip ({@code s0}, box {@code fW}): #0c0d12, 8 by 12 px padding, 8 px corners, 12 px text at weight 450 in
   * space-11 on an 18 px line, so one line is 17 units tall.
   */
  private static void tooltipBox(String text, double x, double y) {
    LockerUi.rounded(x, y, LockerUi.width(text, 6, REGULAR) + 12, 17, 4, TOOLTIP);
    LockerUi.text(text, x + 6, y + 5.5, 6, LockerUi.MUTED, REGULAR);
  }

  private static final int TOOLTIP = 0xff0c0d12;

  /** Lunar's tooltip to the left of a toolbar button, centred 2 units below cy (measured). */
  private static void tooltipLeft(String text, int right, int cy) {
    tooltipBox(text, right - LockerUi.width(text, 6, REGULAR) - 12, cy - 6.5);
  }

  /**
   * Lunar's "Some cosmetics may be hidden!" chip, centred at {@code chipY}, when any cosmetic type's show switch is
   * off; hovering it lists those types. Returns whether it was drawn.
   */
  private boolean drawHiddenTypes(int mx, int my, int rx, int rw, int chipY) {
    List<CosmeticType> off = new ArrayList<>();
    for (CosmeticType type : CosmeticType.values()) if (type.switchedOff()) off.add(type);
    if (off.isEmpty()) return false;
    String label = "Some cosmetics may be hidden!";
    double cw = LockerUi.width(label, 6) + 20, cx = rx + (rw - cw) / 2;
    LockerUi.rounded(cx, chipY, cw, 13, 3, 0xff36291d);
    LockerUi.centered("!", cx + 8, chipY + 3.5, 6, 0xffffc53d);
    LockerUi.text(label, cx + 14, chipY + 3.5, 6, 0xffffc53d);
    if (LockerUi.hit(mx, my, (int) cx, chipY, (int) cw, 13)) overlay = () -> drawHiddenTooltip(off, rx, rw, chipY);
    return true;
  }

  /**
   * Lunar's "Unsupported cosmetics equipped!" chip ({@code cl} in its Locker), centred at {@code chipY}, when the
   * outfit has something 1.8 can't show: shields, or held items of a material it lacks (netherite on legacy versions,
   * copper before 1.21.9). Hovering lists the types, then "Netherite items" and the like. Returns whether it was drawn.
   */
  private boolean drawUnsupported(int mx, int my, int rx, int rw, int chipY, List<Equipped> worn) {
    List<String> chips = unsupported(worn);
    if (chips.isEmpty()) return false;
    String label = "Unsupported cosmetics equipped!";
    double cw = LockerUi.width(label, 6) + 20, cx = rx + (rw - cw) / 2;
    LockerUi.rounded(cx, chipY, cw, 13, 3, 0xff36291d);
    LockerUi.centered("!", cx + 8, chipY + 3.5, 6, 0xffffc53d);
    LockerUi.text(label, cx + 14, chipY + 3.5, 6, 0xffffc53d);
    if (LockerUi.hit(mx, my, (int) cx, chipY, (int) cw, 13))
      overlay = () -> drawTypesTooltip("On 1.8.9 the following cosmetics are not supported:", chips, rx, rw, chipY);
    return true;
  }

  /** Lunar's unsupported list for 1.8 (index5.js {@code V1}): Shields, then each unsupported item material once. */
  static List<String> unsupported(List<Equipped> worn) {
    List<String> chips = new ArrayList<>();
    if (worn.stream().map(item -> Assets.catalog.get(item.id))
        .anyMatch(entry -> entry != null && CosmeticType.of(entry.category).orElse(null) == CosmeticType.SHIELDS))
      chips.add(CosmeticType.SHIELDS.label);
    Set<String> materials = new LinkedHashSet<>();
    for (Equipped item : worn) {
      CosmeticCompatibility.Item compat = CosmeticCompatibility.Item.of(item.id);
      String material = compat == null ? "" : compat.material().toUpperCase(Locale.ROOT);
      if (material.equals("NETHERITE") || material.equals("COPPER")) materials.add(material);
    }
    for (String material : materials) chips.add(material.charAt(0) + material.substring(1).toLowerCase(Locale.ROOT) + " items");
    return chips;
  }

  private void drawHiddenTooltip(List<CosmeticType> off, int rx, int rw, int chipY) {
    drawTypesTooltip("In Settings you have the following cosmetic types hidden:", off.stream().map(type -> type.label).toList(), rx, rw, chipY);
  }

  private void drawTypesTooltip(String title, List<String> labels, int rx, int rw, int chipY) {
    double tw = Math.min(rw, LockerUi.width(title, 6, REGULAR) + 14), tx = rx + (rw - tw) / 2;
    // The chips wrap inside the tooltip, under its title.
    List<double[]> chips = new ArrayList<>();
    double lineX = 7, lineY = 18;
    for (String label : labels) {
      double w = LockerUi.width(label, 6) + 10;
      if (lineX + w > tw - 7 && lineX > 7) { lineX = 7; lineY += 15; }
      chips.add(new double[] {lineX, lineY, w});
      lineX += w + 4;
    }
    double th = lineY + 19, ty = chipY - th - 4;
    LockerUi.rounded(tx, ty, tw, th, 4, 0xf0101116);
    LockerUi.text(title, tx + 7, ty + 6, 6, LockerUi.MUTED, REGULAR);
    for (int i = 0; i < labels.size(); i++) {
      double[] chip = chips.get(i);
      LockerUi.rounded(tx + chip[0], ty + chip[1], chip[2], 12, 3, LockerUi.CARD);
      LockerUi.text(labels.get(i), tx + chip[0] + 5, ty + chip[1] + 3, 6, LockerUi.TEXT);
    }
  }

  /** The cosmetic tabs (Cosmetics and its types), which have Lunar's filter button. */
  private boolean cosmeticTab() {
    for (int i = 0; i < 9; i++) if (CATEGORIES[i].equals(category)) return editing == null;
    return false;
  }

  /** Lunar's filter choices: every colour and tag of the cosmetics in your Locker, in A-Z order of the cosmetics. */
  private List<Assets.Entry> filterEntries() {
    List<Locker.Item> all = new ArrayList<>();
    for (Locker.Item item : Locker.items("all")) if (Locker.listed(item)) all.add(item);
    all.sort(order(0, SeenCosmetics::isNew));
    List<Assets.Entry> entries = new ArrayList<>();
    for (Locker.Item item : all) entries.add(Assets.catalog.get(item.id));
    return entries;
  }

  /** One row of the popover: Lunar's checkbox, an optional swatch or icon, then the label. */
  private interface FilterRow {
    void draw(double x, double y, boolean checked);
  }

  private double filterX() {
    return Math.min(gridX + gridW - 16, width / uiScale - 8 - 204);
  }

  private double filterHeight(int colors, int tags) {
    int colorRows = moreColors ? colors : Math.min(4, colors), tagRows = (moreTags ? tags : Math.min(8, tags) + 1) / 2;
    int rows = Math.max(colorRows, tagRows);
    boolean more = colors > 4 || tags > 8;
    return 33 + rows * 14.5 + (more ? 13 : 0) + 41;
  }

  /**
   * Lunar's filter popover under the filter button: Colors (four, then "Show more") and Tags (eight in two columns)
   * side by side, then Types (Animated, Scalable). Clicking a row toggles it; the grid shows cosmetics with all of them.
   */
  private void drawFilters(int mx, int my) {
    if (!filterOpen || !cosmeticTab()) return;
    List<Assets.Entry> entries = filterEntries();
    List<String> colors = LockerFilter.colorChoices(entries), tags = LockerFilter.tagChoices(entries);
    double px = filterX(), py = y + 29.5, ph = filterHeight(colors.size(), tags.size());
    LockerUi.rounded(px, py, 204, ph, 4, LockerUi.CARD);
    LockerUi.text("Colors", px + 8, py + 9, 8, LockerUi.TEXT);
    LockerUi.text("Tags", px + 76, py + 9, 8, LockerUi.TEXT);
    double rowY = py + 23;
    int colorRows = moreColors ? colors.size() : Math.min(4, colors.size());
    for (int i = 0; i < colorRows; i++) {
      String color = colors.get(i);
      filterRow(mx, my, px + 8, rowY + i * 14.5, 66, filters.colors.contains(color), LockerFilter.label(color), (x, yy, c) -> {
        int swatch = LockerFilter.swatch(color);
        LockerUi.rounded(x + 14, yy + 2, 5, 5, 2.5, swatch);
      }, 22.5);
    }
    int tagCount = moreTags ? tags.size() : Math.min(8, tags.size());
    for (int i = 0; i < tagCount; i++) {
      String tag = tags.get(i);
      filterRow(mx, my, px + 76 + (i % 2) * 65, rowY + (i / 2) * 14.5, 63, filters.tags.contains(tag), LockerFilter.label(tag), null, 14);
    }
    int rows = Math.max(colorRows, (tagCount + 1) / 2);
    double moreY = rowY + rows * 14.5;
    if (colors.size() > 4) showMore(mx, my, px + 8, moreY, moreColors);
    if (tags.size() > 8) showMore(mx, my, px + 106, moreY, moreTags);
    double typesY = moreY + (colors.size() > 4 || tags.size() > 8 ? 13 : 0);
    LockerUi.text("Types", px + 8, typesY + 7, 8, LockerUi.TEXT);
    LockerFilter.Type[] types = LockerFilter.Type.values();
    for (int i = 0; i < types.length; i++) {
      LockerFilter.Type type = types[i];
      filterRow(mx, my, px + 8 + i * 66.5, typesY + 21, 64, filters.types.contains(type), type.label,
          (x, yy, c) -> LockerUi.icon(type.icon, x + 14.5, yy + 1, 6, LockerUi.MUTED), 23);
    }
  }

  private void filterRow(int mx, int my, double x, double yy, double w, boolean checked, String label, FilterRow extra, double labelX) {
    boolean over = LockerUi.hit(mx, my, (int) x, (int) yy - 2, (int) w, 13);
    int box = checked ? (over ? 0x3d00ff65 : 0x1f00ff65) : (over ? 0xff383a44 : LockerUi.PANEL);
    LockerUi.rounded(x, yy - .5, 9, 9, 2, box);
    if (checked) LockerUi.icon("check", x + 1.5, yy + 1, 6, 0xf207ff65);
    if (extra != null) extra.draw(x, yy, checked);
    LockerUi.text(label, x + labelX, yy + 1, 7, LockerUi.TEXT);
  }

  private static void showMore(int mx, int my, double x, double yy, boolean open) {
    LockerUi.icon(open ? "chevron-up" : "chevron-down", x + 2, yy + 1, 6, LockerUi.MUTED);
    LockerUi.text(open ? "Show less" : "Show more", x + 10, yy + 1, 7, LockerUi.MUTED);
  }

  /** Handles a click while the popover is open; true if it was inside it (a click outside closes it, as in Lunar). */
  private boolean filterClick(int mx, int my) {
    if (!filterOpen) return false;
    List<Assets.Entry> entries = filterEntries();
    List<String> colors = LockerFilter.colorChoices(entries), tags = LockerFilter.tagChoices(entries);
    double px = filterX(), py = y + 29.5, ph = filterHeight(colors.size(), tags.size());
    if (!LockerUi.hit(mx, my, (int) px, (int) py, 204, (int) ph)) {
      filterOpen = false;
      return LockerUi.hit(mx, my, gridX + gridW - 16, y + 10, 16, 18);
    }
    double rowY = py + 23;
    int colorRows = moreColors ? colors.size() : Math.min(4, colors.size());
    for (int i = 0; i < colorRows; i++)
      if (LockerUi.hit(mx, my, (int) px + 8, (int) (rowY + i * 14.5) - 2, 66, 13)) {
        LockerFilter.toggle(filters.colors, colors.get(i));
        return true;
      }
    int tagCount = moreTags ? tags.size() : Math.min(8, tags.size());
    for (int i = 0; i < tagCount; i++)
      if (LockerUi.hit(mx, my, (int) (px + 76 + (i % 2) * 65), (int) (rowY + (i / 2) * 14.5) - 2, 63, 13)) {
        LockerFilter.toggle(filters.tags, tags.get(i));
        return true;
      }
    double moreY = rowY + Math.max(colorRows, (tagCount + 1) / 2) * 14.5;
    if (colors.size() > 4 && LockerUi.hit(mx, my, (int) px + 8, (int) moreY - 2, 50, 12)) moreColors = !moreColors;
    else if (tags.size() > 8 && LockerUi.hit(mx, my, (int) px + 106, (int) moreY - 2, 50, 12)) moreTags = !moreTags;
    double typesY = moreY + (colors.size() > 4 || tags.size() > 8 ? 13 : 0);
    LockerFilter.Type[] types = LockerFilter.Type.values();
    for (int i = 0; i < types.length; i++)
      if (LockerUi.hit(mx, my, (int) (px + 8 + i * 66.5), (int) (typesY + 21) - 2, 64, 13))
        LockerFilter.toggle(filters.types, types[i]);
    return true;
  }

  /** The Nametag page's right edge: it has no loadout panel, so it runs to where the panel would end. */
  private int nametagRight() {
    return x + w - 10;
  }

  /**
   * Lunar's Nametag page: your nametag with its logo, then Logo Color, Lunar+ Color (Subscribe without Lunar+) and
   * Badge (N) with the no-badge tile first. Clicking a badge equips it.
   */
  private void drawNametag(int mx, int my) {
    GL11.glPushAttrib(GL11.GL_SCISSOR_BIT);
    GL11.glEnable(GL11.GL_SCISSOR_TEST);
    scissor(gridX - 2, bodyY, nametagRight() - gridX + 4, bodyH);
    try {
      drawNametagPage(mx, my >= bodyY && my < bodyY + bodyH ? my : Integer.MIN_VALUE, nametagTop(true));
    } finally {
      GL11.glPopAttrib();
    }
  }

  /**
   * Where the Nametag page starts: the body's top, less how far the page has scrolled (it scrolls as a whole when the
   * badges don't fit). {@code layout}: also lay the page out for the scroll range (once a frame, when drawing).
   */
  private double nametagTop(boolean layout) {
    if (layout) {
      List<BadgeTile> tiles = badgeTiles(gridX - 1, bodyY + logoColorShift() + 132.5, nametagRight() - gridX + 1);
      double bottom = tiles.isEmpty() ? bodyY + logoColorShift() + 132.5 : tiles.get(tiles.size() - 1).y + 32;
      return bodyY - gridOffset(bottom - bodyY);
    }
    return bodyY - scroll.offset(framebufferUnit());
  }

  private void drawNametagPage(int mx, int my, double top) {
    // Measured in Lunar: the page's column starts 2 px left of the grid; the name preview is a space-2 box 53 px tall,
    // 2 px below the body's top.
    int left = gridX - 1, right = nametagRight();
    LockerUi.rounded(left, top + 1, right - left, 26.5, 4, 0xff1a1b21);
    String name = minecraft.getSession() == null ? "" : minecraft.getSession().getUsername();
    double scale = 1.375, nw = textRenderer.getWidth(name) * scale, total = nw + 13;
    double nx = left + (right - left - total) / 2;
    LockerUi.icon("logo", nx, top + 7.5, 11, Locker.plusColor() != 0 ? 0xff000000 | Locker.plusColor() : 0xffffffff);
    GL11.glPushMatrix();
    GL11.glTranslated(nx + 13, top + 8, 0);
    GL11.glScaled(scale, scale, 1);
    PixelGrid.suspended(() -> textRenderer.drawWithShadow(name, 0, 0, 0xffffffff));
    GL11.glPopMatrix();
    int badge = Locker.badge();
    if (badge != 0) {
      Assets.Texture texture = Badges.textures.get(badge);
      if (texture != null)
        LockerUi.texture(texture.location, nx + total + 3, top + 8.5, 9, 9,
            texture.animation.frame(Viewer.ticks) / (double) texture.animation.rows, 1d / texture.animation.rows);
    }
    LockerTour.target("nametagTour2", left, top + 33, right - left, 27);
    LockerTour.target("nametagTour3", left, top + 62, right - left, 53);
    LockerTour.target("nametagTour4", left, top + 117, right - left, 42);
    LockerUi.text("Logo Color", left, top + 36.5, 7, LockerUi.TEXT, true);
    List<Locker.LogoColor> logoColors = Locker.logoColors();
    if (!logoColors.isEmpty())
      LockerUi.text("(" + logoColors.size() + ")", left + LockerUi.width("Logo Color", 7, true) + 2.5, top + 37, 7, 0xff797b87);
    if (logoColors.isEmpty())
      // Lunar's He: 12 px at weight 450.
      LockerUi.text("You don't have any logo colors to pick from.", left, top + 50.25, 6, LockerUi.MUTED, REGULAR);
    for (LogoPill pill : logoPills(left, top + 47)) {
      boolean chosen = Integer.valueOf(pill.color.color()).equals(Locker.selectedLogoColor());
      boolean over = LockerUi.hit(mx, my, (int) pill.x, (int) pill.y, (int) Math.ceil(pill.w), 16);
      // Lunar's logo colour pill (Ra): the logo in that colour and the colour's name; the chosen one in emerald.
      LockerUi.rounded(pill.x, pill.y, pill.w, 16, 4, chosen ? 0xff00ff65 : 0xff383a44);
      LockerUi.rounded(pill.x + .5, pill.y + .5, pill.w - 1, 15, 3.5, chosen ? (over ? 0xff113a1b : 0xff123016) : over ? 0xff282a34 : LockerUi.CARD);
      LockerUi.icon("logo", pill.x + 5, pill.y + 4, 8, 0xff000000 | pill.color.color());
      LockerUi.text(pill.color.name(), pill.x + 16, pill.y + 4.75, 6.5, chosen ? 0xff07f361 : LockerUi.MUTED, true);
    }
    // A row of logo swatches is taller than the empty-state line; everything below moves down by the difference.
    top += logoColorShift();
    LockerUi.text("Lunar+ Color", left, top + 66, 7, LockerUi.TEXT, true);
    List<Integer> colors = Locker.plusColors();
    if (colors.isEmpty()) {
      LockerUi.text("Get Lunar+ to color the plus on your nametag.", left, top + 79.5, 6.5, LockerUi.MUTED, REGULAR);
      boolean over = LockerUi.hit(mx, my, left, top + 91, 57, 21);
      LockerUi.rounded(left, top + 91.5, 57, 19.5, 4, over ? 0xff4a1a63 : 0xff3a1450);
      LockerUi.icon("logo", left + 5, top + 96.5, 8, 0xffe093ff);
      LockerUi.text("Subscribe", left + 16, top + 96.5, 8, 0xffe093ff, true);
    } else {
      for (int i = 0; i < colors.size(); i++) {
        double cx = left + i * 24, cy = top + 78;
        boolean chosen = colors.get(i) == Locker.plusColor();
        if (chosen) LockerUi.rounded(cx - 1, cy - 1, 22, 22, 4, 0xff2fbf55);
        LockerUi.rounded(cx, cy, 20, 20, 4, LockerUi.CARD);
        LockerUi.centered("+", cx + 10, cy + 4, 14, 0xff000000 | colors.get(i));
      }
    }
    List<BadgeTile> tiles = badgeTiles(left, top + 132.5, right - left);
    long matched = tiles.stream().filter(t -> t.item != null).count();
    LockerUi.text("Badge", left, top + 119.5, 7, LockerUi.TEXT, true);
    if (!Locker.items("badge").stream().filter(Locker::listed).toList().isEmpty())
      LockerUi.text("(" + matched + ")", left + LockerUi.width("Badge", 7, true) + 2.5, top + 120, 7, 0xff797b87);
    for (BadgeTile tile : tiles) {
      Locker.Item item = tile.item;
      boolean worn = item == null ? badge == 0 : badge == item.id;
      boolean over = LockerUi.hit(mx, my, (int) tile.x, (int) tile.y, 32, 32);
      // Lunar's badge tile (Ht, lg): a 1 px space-6 border, lighter on hover; the worn one in emerald.
      LockerUi.rounded(tile.x, tile.y, 32, 32, 4, worn ? 0xff00ff65 : 0xff383a44);
      LockerUi.rounded(tile.x + .5, tile.y + .5, 31, 31, 3.5, worn ? (over ? 0xff113a1b : 0xff123016) : over && !tile.locked ? 0xff282a34 : LockerUi.CARD);
      if (item == null) {
        LockerUi.icon("none", tile.x + 9.5, tile.y + 9.5, 13, 0xff797b87);
        if (over) overlay = () -> tooltipLines(List.of("None"), (int) (tile.x + 16), (int) tile.y);
        continue;
      }
      Locker.requestPreview(item);
      Assets.Texture texture = Badges.textures.get(item.id);
      float base = LockerUi.opacity;
      if (tile.locked) LockerUi.opacity = base * .5f;
      if (texture != null)
        LockerUi.texture(texture.location, tile.x + 6, tile.y + 6, 20, 20,
            texture.animation.frame(Viewer.ticks) / (double) texture.animation.rows, 1d / texture.animation.rows);
      LockerUi.opacity = base;
      if (tile.locked) LockerUi.icon("lock", tile.x + 2, tile.y + 2, 8, LockerUi.MUTED);
      if (over) {
        List<String> lines = badgeTooltip(item, tile.locked);
        overlay = () -> badgeTooltipDraw(lines, tile.locked, tile.x + 16, tile.y);
      }
    }
  }

  /** A logo colour pill's place on the Nametag page. */
  private record LogoPill(Locker.LogoColor color, double x, double y, double w) {}

  /** Lunar's logo colour pills: in a row 4 units apart, each 10 px padding, the logo, 6 px and the name. */
  private List<LogoPill> logoPills(double left, double y) {
    List<LogoPill> pills = new ArrayList<>();
    double x = left;
    for (Locker.LogoColor color : LunarSearch.search(Locker.logoColors(), search.getText(), c -> List.of(c.name()))) {
      double w = 5 + 8 + 3 + LockerUi.width(color.name(), 6.5, true) + 5;
      pills.add(new LogoPill(color, x, y, w));
      x += w + 4;
    }
    return pills;
  }

  /** A badge tile's place: {@code item} null for "None", {@code locked} for an expired badge. */
  private record BadgeTile(Locker.Item item, boolean locked, double x, double y) {}

  /**
   * Lunar's badge section ({@code oc}): "None" (only while the search matches its name), then your badges through the
   * search by name and description, usable ones first and expired ones locked after them ({@code L1}), wrapping
   * 32-unit tiles 4 apart across the section.
   */
  private List<BadgeTile> badgeTiles(double left, double top, double width) {
    List<Locker.Item> owned = Locker.items("badge").stream().filter(Locker::listed).toList();
    List<BadgeTile> tiles = new ArrayList<>();
    if (owned.isEmpty()) return tiles;
    List<Locker.Item> usable = new ArrayList<>(), locked = new ArrayList<>();
    for (Locker.Item item : owned) (Locker.expired(item) ? locked : usable).add(item);
    List<Locker.Item> ordered = new ArrayList<>(usable);
    ordered.addAll(locked);
    List<Locker.Item> found = LunarSearch.search(ordered, search.getText(), LockerScreen::searchFields);
    int perRow = Math.max(1, (int) ((width + 4) / 36));
    int index = 0;
    if (!LunarSearch.search(List.of("None"), search.getText(), List::of).isEmpty())
      tiles.add(new BadgeTile(null, false, left, top));
    if (!tiles.isEmpty()) index++;
    for (Locker.Item item : found) {
      tiles.add(new BadgeTile(item, Locker.expired(item), left + index % perRow * 36, top + index / perRow * 36));
      index++;
    }
    return tiles;
  }

  /** Lunar's badge tooltip ({@code sc}): name, description, "Acquired at: …", the expiry, and why it expired. */
  private static List<String> badgeTooltip(Locker.Item item, boolean locked) {
    List<String> lines = new ArrayList<>(List.of(item.name));
    String description = Badges.description(item.id);
    if (!description.isEmpty()) lines.add(description);
    long acquired = Locker.acquired(item);
    if (acquired > 0) lines.add("Acquired at: " + ACQUIRED.format(java.time.LocalDateTime.ofInstant(
        java.time.Instant.ofEpochMilli(acquired), java.time.ZoneId.systemDefault())));
    String expiry = Locker.expiryText(item);
    if (expiry != null) lines.add(expiry);
    return lines;
  }

  /** Draws a badge tooltip centred above (cx, bottom): the name bold in white, the rest muted (the expiry red if locked). */
  private static void badgeTooltipDraw(List<String> lines, boolean locked, double cx, double bottom) {
    double w = 0;
    for (int i = 0; i < lines.size(); i++) w = Math.max(w, LockerUi.width(lines.get(i), i == 0 ? 7 : 6, i == 0 ? BOLD : REGULAR));
    w = Math.min(w, 120) + 12;
    double h = 10.5 + (lines.size() - 1) * 9 + 8, tx = cx - w / 2, ty = bottom - h - 4;
    LockerUi.rounded(tx, ty, w, h, 4, 0xff0c0d12);
    LockerUi.text(lines.get(0), tx + 6, ty + 5, 7, LockerUi.TEXT, true);
    for (int i = 1; i < lines.size(); i++) {
      boolean expiry = locked && lines.get(i).startsWith("Expired");
      LockerUi.text(lines.get(i), tx + 6, ty + 5 + 10.5 + (i - 1) * 9, 6, expiry ? 0xffff9592 : LockerUi.MUTED, REGULAR);
    }
  }

  /** How far the Nametag page's lower sections move down when the logo colour swatches show. */
  private static int logoColorShift() {
    return Locker.logoColors().isEmpty() ? 0 : 10;
  }

  /** A click on the Nametag page: a logo colour, Subscribe, a Lunar+ colour or a badge. True if it hit one. */
  private boolean nametagClick(int mx, int my) {
    if (my < bodyY || my >= bodyY + bodyH) return false;
    int left = gridX - 1;
    double top = nametagTop(false);
    for (LogoPill pill : logoPills(left, top + 47))
      if (LockerUi.hit(mx, my, (int) pill.x, (int) pill.y, (int) Math.ceil(pill.w), 16)) {
        Locker.setLogoColor(pill.color.color());
        return true;
      }
    top += logoColorShift();
    List<Integer> colors = Locker.plusColors();
    if (colors.isEmpty() && LockerUi.hit(mx, my, left, top + 91, 57, 21)) {
      LockerUi.click();  // Lunar's Purchase Lunar+ button clicks; its colour and badge picks don't
      org.polyfrost.oneconfig.api.platform.v1.DesktopHelper.browse(java.net.URI.create("https://store.lunarclient.com/category/plus"));
      return true;
    }
    for (int i = 0; i < colors.size(); i++)
      if (LockerUi.hit(mx, my, left + i * 24, top + 78, 20, 20)) {
        Locker.setPlusColor(colors.get(i));
        return true;
      }
    for (BadgeTile tile : badgeTiles(left, top + 132.5, nametagRight() - left))
      if (!tile.locked && LockerUi.hit(mx, my, (int) tile.x, (int) tile.y, 32, 32)) {
        Locker.setBadge(tile.item == null ? 0 : tile.item.id);
        return true;
      }
    return false;
  }

  /** Lunar's Shop button: per tab, and "Shop <Type>" for a cosmetic type. */
  private String shopText() {
    return switch (category) {
      case "emote" -> "Shop Emotes";
      case "spray" -> "Shop Sprays";
      case "badge" -> "Purchase Lunar+";
      case "jam", "outfit" -> "Shop Cosmetics";
      default -> STORE.containsKey(category) ? "Shop " + categoryLabel() : "Shop Cosmetics";
    };
  }

  private String shopLink() {
    return switch (category) {
      case "emote" -> "category/emotes";
      case "spray" -> "category/sprays";
      case "badge" -> "category/plus";
      default -> STORE.containsKey(category) ? "category/" + STORE.get(category) : "";
    };
  }

  private void openMenu(String title, String subtitle, List<MenuItem> items, double mx, double my, double w) {
    menu = items;
    menuRow = 15;
    menuChosen = -1;
    menuMaxH = 0;
    menuScroll.jump(0);
    menuPad = 4;
    menuSeparators = false;
    menuCapitalize = false;
    menuTitle = title;
    menuSubtitle = subtitle;
    menuW = w;
    menuX = Math.min(mx, width / uiScale - w - 4);
    double h = rowsTotal(items) + (title == null ? 8 : 30);
    menuY = Math.min(my, height / uiScale - h - 4);
  }

  /** A right-click menu: {@link #openMenu} with Lunar's capitalised rows. */
  private void contextMenu(String title, String subtitle, List<MenuItem> items, double mx, double my, double w) {
    menuCapitalize = true;  // before openMenu measures the rows
    openMenu(title, subtitle, items, mx, my, 96);
    menuCapitalize = true;
    menuRow = 16.25;
    menuPad = 3.5;
    // Lunar's menu opens 10 px right of the cursor and just below it, or flips above when it doesn't fit (seen).
    double h = rowsTotal(items) + headerH() + menuPad;
    menuX = Math.min(mx + 5, width / uiScale - 96 - 4);
    menuY = my + 1 + h > height / uiScale - 4 ? Math.max(4, my - h) : my + 1;
  }

  /** Where a menu's rows start below its top: Lunar's right-click menus have a taller title block. */
  private double headerH() {
    // Lunar's first row centres 24 px under the divider (measured on the cosmetic and outfit menus).
    return menuTitle == null ? menuPad : menuCapitalize ? (menuSubtitle == null ? 26.5 : 40.5) : 26;
  }

  /** CSS text-transform: capitalize: the first letter of each space-separated word upper-cased. */
  static String capitalize(String text) {
    if (text == null) return null;
    StringBuilder out = new StringBuilder(text.length());
    boolean start = true;
    for (char c : text.toCharArray()) {
      if (Character.isWhitespace(c)) start = true;
      else if (start && Character.isLetter(c)) {
        c = Character.toUpperCase(c);
        start = false;
      } else if (Character.isLetterOrDigit(c)) start = false;
      out.append(c);
    }
    return out.toString();
  }

  /** The open menu's visible row area: all rows, or Lunar's kebab's fixed height. */
  private double menuRowsH() {
    double rows = rowsTotal(menu);
    return menuMaxH > 0 ? Math.min(rows, menuMaxH) : rows;
  }

  /** Menu rows' weight: Lunar's right-click (oe) and kebab (re) labels are 450, drawn as Regular; its sort menu's are 500. */
  private LockerUi.Weight menuWeight() {
    return menuCapitalize || menuSeparators ? REGULAR : MEDIUM;
  }

  /** Lunar's dropdown and right-click menus: a dark card, an optional title, then one row per action. */
  private void drawMenu(int mx, int my) {
    if (menu == null) return;
    double rowsH = menuRowsH(), contentW = menuW - 16;
    boolean scrolls = rowsH < rowsTotal(menu);
    double widest = 0;
    for (MenuItem item : menu) if (item != SEPARATOR) widest = Math.max(widest, LockerUi.width(item.label(), 7, menuWeight()) + (item.icon() != null ? 11 : 0));
    boolean wide = scrolls && widest > contentW;
    double h = rowsH + headerH() + menuPad + (wide ? 6 : 0);
    // Lunar's right-click menus are space-2 with space-6 dividers; its kebab is space-3 (measured).
    LockerUi.rounded(menuX, menuY, menuW, h, 4, menuCapitalize ? 0xff1a1b21 : 0xfa22232c);
    double top = menuY + menuPad;
    if (menuTitle != null && menuCapitalize && menuSubtitle == null) {
      // Lunar's outfit menu header is a label only (oe with just a label): 14 px, then the divider.
      LockerUi.text(LockerUi.trim(capitalize(menuTitle), menuW - 16, 7, REGULAR), menuX + 8, menuY + 8, 7, LockerUi.MUTED, REGULAR);
      LockerUi.rect(menuX + 8, menuY + 22.25, menuW - 16, .5, 0xff383a44);
      top = menuY + headerH();
    } else if (menuTitle != null && menuCapitalize) {
      // Lunar's right-click menu header (oe with a title): the title at 16 px, its label at 14 px, then a divider.
      LockerUi.text(LockerUi.trim(capitalize(menuTitle), menuW - 16, 8), menuX + 8, menuY + 7, 8, LockerUi.TEXT);
      LockerUi.text(capitalize(menuSubtitle), menuX + 8, menuY + 22, 7, LockerUi.MUTED, REGULAR);
      LockerUi.rect(menuX + 8, menuY + 36.25, menuW - 16, .5, 0xff383a44);
      top = menuY + headerH();
    } else if (menuTitle != null) {
      LockerUi.text(LockerUi.trim(menuTitle, menuW - 12, 7), menuX + 6, top + 2, 7, LockerUi.TEXT, true);
      if (menuSubtitle != null) LockerUi.text(menuSubtitle, menuX + 6, top + 11, 6, LockerUi.MUTED);
      LockerUi.rect(menuX + 4, top + 20, menuW - 8, .5, LockerUi.HOVER);
      top += 22;
    }
    double rowsTop = top;
    menuScroll.limit(rowsTotal(menu) - rowsH);
    double menuOffset = menuScroll.offset(framebufferUnit());
    if (scrolls) {
      GL11.glPushAttrib(GL11.GL_SCISSOR_BIT);
      GL11.glEnable(GL11.GL_SCISSOR_TEST);
      scissor((int) menuX, (int) rowsTop, (int) menuW - 2, (int) Math.ceil(rowsH));
      top -= menuOffset;
    }
    for (int i = 0; i < menu.size(); i++) {
      MenuItem item = menu.get(i);
      if (item == SEPARATOR) {
        LockerUi.rect(menuX + (menuCapitalize ? 8 : 4), top + rowH(menu, i) / 2 - .25, menuW - (menuCapitalize ? 16 : 8), .5, menuCapitalize ? 0xff383a44 : LockerUi.HOVER);
        top += rowH(menu, i);
        continue;
      }
      double rowHeight = rowH(menu, i);
      boolean over = my >= rowsTop && my < rowsTop + rowsH
          && LockerUi.hit(mx, my, menuX, top, menuW, rowHeight);
      // Lunar's kebab only brightens the hovered row's text; its other menus fill the row.
      if ((over && !menuSeparators) || i == menuChosen) LockerUi.rounded(menuX + 3, top, menuW - 6, rowHeight, 3, LockerUi.HOVER);
      // Lunar's kebab labels sit half a unit lower (measured).
      double tx = menuX + 8, ty = top + (menuRow - 7) / 2 + (menuSeparators ? 1 : .5);
      // Lunar's sort rows (sort-popover's _): space-11 text and icon, both space-12 on hover and on the chosen sort.
      boolean sortRow = !menuCapitalize && !menuSeparators, lit = sortRow && (over || i == menuChosen);
      int color = item.danger() ? 0xffff6369 : over && menuSeparators || lit ? LockerUi.TEXT : LockerUi.MUTED;
      if (item.icon() != null && menuCapitalize) {
        // Lunar's right-click rows: a 16 px icon, then the label 10 px after it.
        LockerUi.icon(item.icon(), tx, top + (menuRow - 8) / 2, 8, item.danger() ? color : 0xbfb1b3c0);
        tx += 10.25;
      } else if (item.icon() != null && sortRow) {
        // A 16 px icon in the row's 8 px padding, the label 4 px after it.
        LockerUi.icon(item.icon(), tx, top + (menuRow - 8) / 2, 8, lit ? LockerUi.TEXT : 0xffb1b3c0);
        tx += 10;
      } else if (item.icon() != null) {
        // Lunar's kebab icons: 16 px, space-11 at 80%, the label 24 px from the icon's left (measured).
        LockerUi.icon(item.icon(), tx, ty - .5, 8, 0xccb1b3c0);
        tx += 12;
      }
      LockerUi.text(menuCapitalize ? capitalize(item.label()) : item.label(), tx, ty, 7, color, menuWeight());  // long labels are cut at the menu's edge, as Lunar's are
      // Lunar marks Support as a link that leaves the game.
      if (item.label().equals("Support")) LockerUi.icon("external", tx + LockerUi.width("Support", 7, menuWeight()) + 3, ty + .5, 6, 0x99b1b3c0);
      if (menuSeparators && kebabDivider(i, menu.size())) LockerUi.rect(tx - 2, top + rowHeight - .5, 75, .5, 0xff2d2e38);
      top += rowHeight;
    }
    if (scrolls) {
      GL11.glPopAttrib();
      // Lunar's scrollbars: the rows' on the right, and along the bottom one for labels wider than the menu.
      double total = rowsTotal(menu), thumb = rowsH * rowsH / total;
      LockerUi.rounded(menuX + menuW - 5, rowsTop + menuOffset / total * rowsH, 2, thumb, 1, 0xff383a44);
      if (wide) LockerUi.rounded(menuX + 4, rowsTop + rowsH + 3, (menuW - 8) * contentW / widest, 2, 1, 0xff383a44);
    }
  }

  /** Lunar's small down chevron after a dropdown's label. */
  private static void chevron(double cx, double cy, int color) {
    LockerUi.color(color);
    GL11.glDisable(GL11.GL_TEXTURE_2D);
    GL11.glBegin(GL11.GL_TRIANGLES);
    GL11.glVertex2d(cx - 2, cy - 1);
    GL11.glVertex2d(cx, cy + 1.2);
    GL11.glVertex2d(cx + 2, cy - 1);
    GL11.glEnd();
    GL11.glEnable(GL11.GL_TEXTURE_2D);
  }

  /** A multi-line tooltip centred above (cx, bottom). */
  private static void tooltipLines(List<String> lines, double cx, double bottom) {
    double w = 0;
    for (String line : lines) w = Math.max(w, LockerUi.width(line, 6, REGULAR));
    w += 12;
    double h = lines.size() * 9 + 8, tx = cx - w / 2, ty = bottom - h - 4;
    LockerUi.rounded(tx, ty, w, h, 4, TOOLTIP);
    for (int i = 0; i < lines.size(); i++) LockerUi.text(lines.get(i), tx + 6, ty + 5 + i * 9, 6, LockerUi.MUTED, REGULAR);
  }

  /** Lunar's multi-line tooltip to the right of the cursor (its "right-start" placement): a 500 heading, 400 lines. */
  private static void tooltipBeside(List<String> lines, int mx, int my) {
    double w = 0;
    for (int i = 0; i < lines.size(); i++) w = Math.max(w, LockerUi.width(lines.get(i), 7, i == 0 ? MEDIUM : REGULAR));
    w += 12;
    double h = lines.size() * 9.5 + 8;
    LockerUi.rounded(mx + 8, my - 4, w, h, 4, LockerUi.CARD);
    for (int i = 0; i < lines.size(); i++) LockerUi.text(lines.get(i), mx + 14, my + 1 + i * 9.5, 7, LockerUi.MUTED, i == 0 ? MEDIUM : REGULAR);
  }

  /**
   * Lunar's medium date and time; its bundled runtime formats it with the root locale ("2025 Nov 21 02:38:05"),
   * whatever the system's language.
   */
  private static final java.time.format.DateTimeFormatter ACQUIRED = java.time.format.DateTimeFormatter
      .ofLocalizedDateTime(java.time.format.FormatStyle.MEDIUM).withLocale(Locale.ROOT);

  /** Lunar's dark info card to the right of a badge, its top at (x, y): one muted line per row. */
  private static void infoTooltip(List<String> lines, double x, double y) {
    double w = 0;
    for (String line : lines) w = Math.max(w, LockerUi.width(line, 6, REGULAR));
    LockerUi.rounded(x, y, w + 12, lines.size() * 11 + 6, 4, 0xff0c0d12);
    for (int i = 0; i < lines.size(); i++) LockerUi.text(lines.get(i), x + 6, y + 6 + i * 11, 6, LockerUi.MUTED, REGULAR);
  }

  /** Lunar's "Equipped In" tooltip above a banner: 14 px muted lines, the first at weight 500. */
  private static void equippedInTooltip(List<String> lines, double cx, double bottom) {
    double w = 0;
    for (int i = 0; i < lines.size(); i++) w = Math.max(w, LockerUi.width(lines.get(i), 7, i == 0 ? MEDIUM : REGULAR));
    w += 12;
    double h = lines.size() * 9.5 + 8, tx = cx - w / 2, ty = bottom - h - 4;
    LockerUi.rounded(tx, ty, w, h, 4, 0xff0c0d12);
    for (int i = 0; i < lines.size(); i++) LockerUi.text(lines.get(i), tx + 6, ty + 4.5 + i * 9.5, 7, LockerUi.MUTED, i == 0 ? MEDIUM : REGULAR);
  }

  /**
   * Lunar's gift tooltip ({@code Qn} in {@code yr}): "Gifted by:" beside "Anonymous player", or above a row with the
   * gifter's head (24 px) and name, then the message in bold; to the right of the 7-unit gift icon at (ix, iy), 5 units
   * off (tippy's offset) and centred on it.
   */
  private static void giftTooltip(String[] gift, double ix, double iy) {
    boolean anonymous = gift[0].isEmpty() || gift[2].isEmpty();
    String name = anonymous ? "Anonymous player" : gift[0];
    double w = anonymous ? LockerUi.width("Gifted by:", 6) + 4 + LockerUi.width(name, 7, true)
        : Math.max(LockerUi.width("Gifted by:", 6), 16 + LockerUi.width(name, 7, true));
    List<String> message = gift[1].isEmpty() ? List.of() : LockerUi.wrap(gift[1], 194, 7, true, 6);
    for (String line : message) w = Math.max(w, LockerUi.width(line, 7, true));
    w += 12;
    double h = 8 + (anonymous ? 9 : 23.5) + message.size() * 9.5, x = ix + 12, y = iy + 4.5 - h / 2;
    LockerUi.rounded(x, y, w, h, 4, 0xff0c0d12);
    double ty = y + 4.5;
    LockerUi.text("Gifted by:", x + 6, ty + .75, 6, LockerUi.MUTED, true);
    if (anonymous) LockerUi.text(name, x + 6 + LockerUi.width("Gifted by:", 6) + 4, ty, 7, LockerUi.TEXT, true);
    else {
      LockerUi.face(LunarSkins.head(UUID.fromString(gift[2])), x + 6, ty + 9.5, 12);
      LockerUi.text(name, x + 22, ty + 12, 7, LockerUi.TEXT, true);
    }
    ty += anonymous ? 9 : 23.5;
    for (String line : message) {
      LockerUi.text(line, x + 6, ty, 7, LockerUi.MUTED, true);
      ty += 9.5;
    }
  }

  /** Lunar's small dark tooltip to the right (or left) of an element, centred on it vertically. */
  private static void tooltipSide(String text, double ex, double ey, double ew, double eh, boolean right) {
    double w = LockerUi.width(text, 6, REGULAR) + 12;
    tooltipBox(text, right ? ex + ew + 3 : ex - 3 - w, ey + (eh - 17) / 2);
  }

  /** Lunar's small dark tooltip beside the cursor. */
  private static void tooltip(String text, int mx, int my) {
    tooltipBox(text, mx + 6, my - 18);
  }

  private int previewTop() {
    return bodyY + 24;
  }

  private int previewHeight() {
    return buttonY() - 8 - previewTop();
  }

  /** The loadout or fit preview's view: Lunar's DUMMY display in the preview's rectangle, with its camera. */
  private LockerPreview.View previewView(int rx, int py, int rw, int ph) {
    return new LockerPreview.View(ModelDisplay.DUMMY, rx, py, rw, ph, PREVIEW_ZOOM + previewZoom, previewYaw, previewPitch,
        previewPanX, previewPanY);
  }

  /** A right press on the preview starts panning; a middle press resets the camera, as in Lunar. */
  private boolean previewPress(int mx, int my, int button) {
    if (button == 2) {
      previewYaw = previewPitch = previewZoom = 0;
      previewPanX = previewPanY = 0;
      previewDrag = -1;
      return true;
    }
    if (button != 1) return false;
    previewDrag = 1;
    dragLastX = mx;
    dragLastY = my;
    return true;
  }

  /**
   * Follows a drag on the preview: the left button turns it (Lunar: 1 degree per CSS pixel, so 2 per layout unit;
   * yaw and pitch unlimited), the right one pans it with the cursor.
   */
  private void previewDragged(int mx, int my) {
    if (previewDrag < 0) return;
    if (!Mouse.isButtonDown(previewDrag)) {
      previewDrag = -1;
      return;
    }
    if (previewDrag == 0) {
      previewYaw += (mx - dragLastX) * 2;
      previewPitch += (my - dragLastY) * 2;
    } else {
      previewPanX += mx - dragLastX;
      previewPanY += my - dragLastY;
    }
    dragLastX = mx;
    dragLastY = my;
  }

  private boolean overPreview(int mx, int my) {
    int rx = x + w - right - 10;
    return !loadoutHidden() && LockerUi.hit(mx, my, rx, previewTop(), right, previewHeight());
  }

  /** The emote and jam pages show wheel slots there instead; Skin Changer has its own panel. */
  private boolean loadoutHidden() {
    return category.equals("emote") || category.equals("jam") || category.equals("skin")
        || category.equals("spray") || category.equals("badge");
  }

  /** Sidebar icon: Nametag uses the Lunar logo. */
  private static String icon(String category) {
    return category.equals("badge") ? "logo" : category;
  }

  private static boolean indented(String category) {
    switch (category) {
      case "cloak": case "headwear": case "pet": case "companion": case "bodywear": case "aura": case "suit":
      case "item": case "jam":
        return true;
      default:
        return false;
    }
  }

  private static boolean same(Locker.Item a, Locker.Item b) {
    return a == b || a != null && b != null && a.id == b.id && a.kind == b.kind;
  }

  private int maxSlot() {
    int max = 0;
    for (int slot : (category.equals("spray") ? Locker.sprayWheel() : Locker.wheel()).keySet()) max = Math.max(max, slot);
    return max;
  }

  private static Locker.Item sprayItem(Integer id) {
    if (id == null) return null;
    for (Locker.Item item : Locker.items("spray")) if (item.id == id) return item;
    return null;
  }

  /** Lunar's sidebar folds: Cosmetics open and Emotes folded when the Locker opens. */
  private boolean cosmeticsOpen = true, emotesOpen;

  private boolean open(String group) {
    return group.equals("all") ? cosmeticsOpen : emotesOpen;
  }

  /** The sidebar's visible rows as {category index, top}: Lunar's 19.5-unit rows, a unit more before top-level rows. */
  /**
   * How far the sidebar has scrolled: Lunar's scrolls when a short (windowed) Locker can't show every row. The offset
   * is the one last drawn, so clicks and tour targets match the screen.
   */
  private final SmoothScroll sidebarScroll = new SmoothScroll();
  private double sidebarOffset;

  /** The sidebar's visible band, between the header and the Shop button. */
  private boolean inSidebarBand(int my) {
    return my >= y + 30 && my < y + h - 32;
  }

  /** The sidebar rows Lunar's tours point at: the Cosmetics and Emotes groups as a whole, the other tabs alone. */
  private void registerSidebarTarget(String key, double yy) {
    switch (key) {
      case "all" -> LockerTour.target("cosmeticTour1", x + 10, yy, side, 18);
      case "emote" -> LockerTour.target("emoteTour1", x + 10, yy, side, 18);
      case "jam" -> LockerTour.target("emoteTour1", x + 10, yy - 19.5, side, 37.5);
      case "badge" -> LockerTour.target("nametagTour1", x + 10, yy, side, 18);
      case "outfit" -> {
        LockerTour.target("outfitTour1", x + 10, yy, side, 18);
        LockerTour.target("outfitTour3", x + 112, yy + 3, 12, 12);
      }
      case "skin" -> LockerTour.target("skinChangerTour1", x + 10, yy, side, 18);
      case "spray" -> LockerTour.target("sprayTour1", x + 10, yy, side, 18);
      default -> {
        // A cosmetic type row: the Cosmetics group grows down to it.
        if (indented(key)) {
          for (double[] row : sidebarRows())
            if (CATEGORIES[(int) row[0]].equals("all")) LockerTour.target("cosmeticTour1", x + 10, row[1], side, yy + 18 - row[1]);
        }
      }
    }
  }

  private List<double[]> sidebarRows() {
    List<double[]> rows = new ArrayList<>();
    double top = y + 34 - sidebarOffset;
    for (int i = 0; i < CATEGORIES.length; i++) {
      String key = CATEGORIES[i];
      boolean child = indented(key);
      if (child && !open(key.equals("jam") ? "emote" : "all")) continue;
      if (!child && i > 0) top += 1;
      rows.add(new double[] {i, top});
      top += 19.5;
    }
    return rows;
  }

  /** The count after a sidebar label, or null where Lunar shows none (Jams). Fits and Skin Changer count yours. */
  private Integer sidebarCount(String key) {
    return switch (key) {
      case "jam" -> null;
      case "outfit" -> Locker.outfitList().size();
      case "skin" -> LunarSkins.list().size();
      // Lunar's Nametag count: logo colours, Lunar+ colours (with Lunar+) and badges that haven't expired.
      case "badge" -> Locker.logoColors().size() + (Locker.plus() ? Locker.plusColors().size() : 0)
          + (int) Locker.items("badge").stream().filter(i -> Locker.listed(i) && Locker.owns(i) && !Locker.expired(i)).count();
      default -> counts.getOrDefault(key, 0);
    };
  }

  private String categoryLabel() {
    for (int i = 0; i < CATEGORIES.length; i++)
      if (CATEGORIES[i].equals(category)) return LABELS[i];
    return category;
  }

  /** The outfit shown on the Fits tab's right panel (Lunar selects the applied one at first). */
  private UUID fit;
  private long lastFitClick;
  private UUID lastFit;

  private List<Map.Entry<UUID, Outfit>> fitRows() {
    return fitRows(search.getText());
  }

  /** Your outfits in Lunar's order (favourites first, then by name), through Lunar's search by name. */
  private static List<Map.Entry<UUID, Outfit>> fitRows(String search) {
    List<Map.Entry<UUID, Outfit>> rows = new ArrayList<>(Locker.outfitList().entrySet());
    rows.sort(Comparator.comparingInt((Map.Entry<UUID, Outfit> e) -> e.getValue().favorite() ? 0 : 1)
        .thenComparing(e -> e.getValue().name(), LockerUi.LOCALE_COMPARE));
    return LunarSearch.search(rows, search, e -> List.of(e.getValue().name()));
  }

  private static final int FIT_ROW = 104, FIT_CARD = 88, CREATE_ROW = 78;
  /**
   * Lunar's Fits list (measured at 1280x720): the first row 5.5 units below the list's top, "Create new outfit" 4.5
   * further after the last row's step, and 100 units for that tile and the space under it in its scroll height.
   */
  private static final double FIT_TOP = 5.5, CREATE_GAP = 4.5, FIT_END = 100;
  /** How far each Fits row's tiles have scrolled under its chevrons, and the last frame's time for the hold scroll. */
  private final Map<UUID, Double> fitShift = new HashMap<>();
  private long lastFitFrame = System.nanoTime();

  /** Lunar's Fits list: a row per outfit (preview, name, favourite star, item count and item tiles), then "Create". */
  private void drawOutfits(int mx, int my) {
    List<Map.Entry<UUID, Outfit>> rows = fitRows();
    if (fit == null || !Locker.outfitList().containsKey(fit)) fit = Locker.selectedOutfit();
    // The outfit rows, then the "Create new outfit" tile, scrolling by pixels as Lunar's page does.
    double content = rows.size() * FIT_ROW + FIT_END, offset = gridOffset(content);
    GL11.glPushAttrib(GL11.GL_SCISSOR_BIT);
    GL11.glEnable(GL11.GL_SCISSOR_TEST);
    scissor(gridX, bodyY, gridW, bodyH);
    try {
      int firstRow = (int) (Math.max(0, offset - FIT_TOP) / FIT_ROW);
      double yy = bodyY + FIT_TOP + firstRow * FIT_ROW - offset;
      for (int i = firstRow; i < rows.size() && yy < bodyY + bodyH; i++, yy += FIT_ROW) {
        UUID id = rows.get(i).getKey();
        Outfit outfit = rows.get(i).getValue();
        if (i == 0) LockerTour.target("outfitTour4", gridX, yy, gridW, FIT_ROW - 8);
        boolean applied = id.equals(Locker.selectedOutfit()), chosen = id.equals(fit);
        boolean over = my >= bodyY && my < bodyY + bodyH && LockerUi.hit(mx, my, gridX, yy, FIT_CARD, FIT_CARD);
        if (chosen) LockerUi.rounded(gridX - 1, yy - 1, FIT_CARD + 2, FIT_CARD + 2, 5, applied ? 0xff2fbf55 : 0xff8a8c96);
        else if (over) LockerUi.rounded(gridX - 1, yy - 1, FIT_CARD + 2, FIT_CARD + 2, 5, 0xff464752);
        LockerUi.rounded(gridX, yy, FIT_CARD, FIT_CARD, 4, applied ? 0xff123016 : LockerUi.CARD);
        List<Equipped> worn = equippedOf(outfit);
        clipInBody(gridX, yy, FIT_CARD, FIT_CARD);
        double rowY = yy;
        LockerPreview.withSkin(Locker.outfitSkin(outfit),
            () -> LockerPreview.drawPlayer(worn, -1, new LockerPreview.View(ModelDisplay.DEFAULT, gridX, rowY, FIT_CARD, FIT_CARD, .85)));
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        scissor(gridX, bodyY, gridW, bodyH);
        if (applied) {
          LockerUi.rounded(gridX, yy + FIT_CARD - 11, FIT_CARD, 11, 4, 0xff005b09);
          LockerUi.rect(gridX, yy + FIT_CARD - 11, FIT_CARD, 5, 0xff005b09);
          LockerUi.centeredBold("Applied", gridX + FIT_CARD / 2d, yy + FIT_CARD - 9, 6, LockerUi.GREEN);
        }
        // Lunar cuts outfit names at 32 characters with "..".
        String name = outfit.name().length() > 32 ? outfit.name().substring(0, 32) + ".." : outfit.name();
        double nameX = gridX + FIT_CARD + 6;
        LockerUi.text(LockerUi.trim(name, gridW - FIT_CARD - 60, 8), nameX, yy + 13, 8, LockerUi.TEXT, true);
        double starX = nameX + Math.min(LockerUi.width(name, 8, true), gridW - FIT_CARD - 60) + 4;
        LockerUi.icon(outfit.favorite() ? "star" : "star-outline", starX - 1, yy + 12.5, 8,
            outfit.favorite() ? 0xffffc53d : LockerUi.MUTED);
        // Lunar counts the badge and skin tiles too (every outfit has a skin: its own or the one you wear).
        boolean hasBadge = outfit.badge() != null && outfit.badge() > 0;
        int count = worn.size() + 1 + (hasBadge ? 1 : 0);
        String items = count + " items";
        // Lunar's chevrons scroll the tiles when they don't fit: count + 0.5 tiles past the row's width / 100 px.
        double rowPx = (gridW - FIT_CARD - 6) * 2, fitPx = rowPx <= 400 ? rowPx : rowPx - 200;
        boolean chevrons = count + .5 > fitPx / 100;
        double countRight = gridX + gridW - 2 - (chevrons ? 24 : 0);
        LockerUi.text(items, countRight - LockerUi.width(items, 7), yy + 13.5, 7, LockerUi.MUTED);
        double shift = fitShift.getOrDefault(id, 0d), maxShift = Math.max(0, count * 54 - 4 - fitPx / 2);
        if (chevrons) {
          boolean left = LockerUi.hit(mx, my, (int) (gridX + gridW - 22), yy + 11, 10, 10), right = LockerUi.hit(mx, my, (int) (gridX + gridW - 11), yy + 11, 10, 10);
          LockerUi.icon("left", gridX + gridW - 22, yy + 11, 10, left ? LockerUi.TEXT : LockerUi.MUTED);
          LockerUi.icon("right", gridX + gridW - 11, yy + 11, 10, right ? LockerUi.TEXT : LockerUi.MUTED);
          // Held down, Lunar scrolls 10 px every 16 ms.
          if (Mouse.isButtonDown(0) && (left || right)) shift += (right ? 1 : -1) * 5 * (System.nanoTime() - lastFitFrame) / 16e6;
        }
        shift = Math.max(0, Math.min(maxShift, shift));
        fitShift.put(id, shift);
        // Item tiles: the badge, the skin, then each cosmetic.
        GL11.glPushAttrib(GL11.GL_SCISSOR_BIT);
        scissor((int) nameX, bodyY, (int) Math.max(0, Math.min(fitPx / 2, gridX + gridW - nameX)), bodyH);
        double tx = nameX - shift;
        if (hasBadge) {
          LockerUi.rounded(tx, yy + 27, 50, 50, 4, LockerUi.CARD);
          LockerUi.icon("badge", tx + 3, yy + 30, 6, 0xff5e606c);
          Badges.request(outfit.badge());
          Assets.Texture texture = Badges.textures.get(outfit.badge());
          if (texture != null)
            LockerUi.texture(texture.location, tx + 17, yy + 44, 16, 16,
                texture.animation.frame(Viewer.ticks) / (double) texture.animation.rows, 1d / texture.animation.rows);
          tx += 54;
        }
        LockerUi.rounded(tx, yy + 27, 50, 50, 4, LockerUi.CARD);
        LockerUi.icon("skin", tx + 3, yy + 30, 6, 0xff5e606c);
        clipInBody(tx, yy + 27, 50, 50);
        double skinX = tx;
        LockerPreview.withSkin(Locker.outfitSkin(outfit),
            () -> LockerPreview.drawPlayer(List.of(), -1, new LockerPreview.View(ModelDisplay.DEFAULT, skinX, rowY + 27, 50, 50, .85)));
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        scissor(gridX, bodyY, gridW, bodyH);
        tx += 54;
        double tilesRight = nameX + Math.min(fitPx / 2, gridX + gridW - nameX);
        for (Equipped item : worn) {
          if (tx > tilesRight) break;
          LockerUi.rounded(tx, yy + 27, 50, 50, 4, LockerUi.CARD);
          Locker.Item cosmetic = itemOf(item.id);
          if (cosmetic != null && tx + 50 > nameX) {
            double left = Math.max(tx, nameX), right2 = Math.min(tx + 50, tilesRight);
            clipInBody(left, yy + 27, Math.max(0, right2 - left), 50);
            drawAloneTile(cosmetic, tx, yy + 27, 50, 50);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
          }
          tx += 54;
        }
        GL11.glPopAttrib();
        scissor(gridX, bodyY, gridW, bodyH);
      }
      lastFitFrame = System.nanoTime();
      yy += CREATE_GAP;
      if (yy < bodyY + bodyH) {
        LockerTour.target("outfitTour2", gridX, yy, gridW, CREATE_ROW);
        boolean over = my >= bodyY && my < bodyY + bodyH && LockerUi.hit(mx, my, gridX, yy, gridW, CREATE_ROW);
        LockerUi.rounded(gridX, yy, gridW, CREATE_ROW, 5, over ? LockerUi.HOVER : LockerUi.CARD);
        LockerUi.centered("+", gridX + gridW / 2d, yy + 18, 22, 0x99b1b3c0);
        LockerUi.centered("Create new outfit", gridX + gridW / 2d, yy + 48, 8, 0xa0b1b3c0);
      }
    } finally {
      GL11.glPopAttrib();
    }
    scrollbar(gridX + gridW + 3, bodyY, bodyH, content - bodyH, offset);
    // Lunar's Fits list always holds its "Create new outfit" tile, so its "You don't have any fits yet!" empty state
    // never shows.
  }

  /** The Fits tab's right panel: the outfit's name, its preview, and Apply ("Already Applied" for yours). */
  private void drawFitPanel(int mx, int my, int rx, int rw) {
    Outfit outfit = Locker.outfitList().get(fit);
    // Lunar's card with the outfit's name, bold and up to two lines (no Switch Outfit button on this tab).
    int top = bodyY - 3;
    LockerUi.rounded(rx, top, rw, 27, 4, LockerUi.CARD);
    List<String> name = LockerUi.wrap(outfit == null ? "" : outfit.name().replace('\n', ' '), rw - 16, 7.5, true, 2);
    if (name.size() == 1) LockerUi.centeredBold(name.get(0), rx + rw / 2d, top + 9.5, 7.5, LockerUi.MUTED);
    else for (int i = 0; i < name.size(); i++)
      LockerUi.text(name.get(i), rx + 6.5, top + 4.5 + i * 10.5, 7.5, LockerUi.MUTED, true);
    int py = previewTop(), ph = previewHeight(), by = y + h - 28;
    previewDragged(mx, my);
    if (outfit != null) {
      GL11.glPushAttrib(GL11.GL_SCISSOR_BIT);
      GL11.glEnable(GL11.GL_SCISSOR_TEST);
      scissor(rx, py, rw, ph);
      try {
        LockerPreview.withSkin(Locker.outfitSkin(outfit), () -> LockerPreview.drawPlayer(equippedOf(outfit), -1, previewView(rx, py, rw, ph)));
      } finally {
        GL11.glPopAttrib();
      }
      GL11.glDisable(GL11.GL_DEPTH_TEST);
    }
    if (outfit == null) {
      LockerUi.centered("Select an outfit to edit it", rx + rw / 2d, by + 5, 7, LockerUi.MUTED);
      return;
    }
    boolean gear = LockerUi.hit(mx, my, rx, by, 18, 18);
    LockerUi.rounded(rx, by, 18, 18, 4, gear ? LockerUi.HOVER : LockerUi.CARD);
    LockerUi.icon("settings", rx + 5, by + 5, 8, LockerUi.MUTED);
    LockerTour.target("outfitTour5", rx + 22, by, rw - 22, 18);
    boolean applied = fit.equals(Locker.selectedOutfit()), over = !applied && LockerUi.hit(mx, my, rx + 22, by, rw - 22, 18);
    LockerUi.rounded(rx + 22, by, rw - 22, 18, 4, applied ? 0x4036291d : over ? 0xff12572a : 0xff0d3d1a);
    String label = applied ? "Already Applied" : "Apply";
    double labelX = rx + 22 + (rw - 22) / 2d + (applied ? 5 : 0);
    if (applied) Toasts.triangle(labelX - LockerUi.width(label, 8, true) / 2 - 11, by + 4.5, 0x80ffc53d, 0xff22232c, .6);
    LockerUi.centeredBold(label, labelX, by + 5, 8, applied ? 0x80ffc53d : LockerUi.GREEN);
  }

  private boolean fitClick(int mx, int my, int button) {
    int rx = x + w - right - 10, by = y + h - 28;
    if (fit != null && button == 0 && LockerUi.hit(mx, my, rx, by, 18, 18)) {
      LockerUi.click();
      openModal(Modal.RENAME, fit);
      return true;
    }
    if (fit != null && button == 0 && LockerUi.hit(mx, my, rx + 22, by, right - 22, 18)) {
      if (!fit.equals(Locker.selectedOutfit())) {
        LockerUi.click();
        Locker.applyOutfit(fit);
      }
      return true;
    }
    if (button == 0 && overPreview(mx, my)) {
      previewDrag = 0;
      dragLastX = mx;
      dragLastY = my;
      return true;
    }
    List<Map.Entry<UUID, Outfit>> rows = fitRows();
    if (my < bodyY || my >= bodyY + bodyH) return false;
    double offset = scroll.offset(framebufferUnit());
    int firstRow = (int) (Math.max(0, offset - FIT_TOP) / FIT_ROW);
    double yy = bodyY + FIT_TOP + firstRow * FIT_ROW - offset;
    for (int i = firstRow; i < rows.size() && yy < bodyY + bodyH; i++, yy += FIT_ROW) {
      UUID id = rows.get(i).getKey();
      Outfit outfit = rows.get(i).getValue();
      double nameX = gridX + FIT_CARD + 6;
      double starX = nameX + Math.min(LockerUi.width(outfit.name(), 8, true), gridW - FIT_CARD - 60) + 4;
      if (button == 0 && LockerUi.hit(mx, my, (int) starX - 2, yy + 9, 12, 12)) {
        LockerUi.click();
        Locker.favoriteOutfit(id);
        return true;
      }
      if (!LockerUi.hit(mx, my, gridX, yy, gridW, FIT_ROW - 8)) continue;
      if (LockerUi.hit(mx, my, gridX + gridW - 22, yy + 11, 21, 10)) return true;  // the chevrons scroll while held
      boolean applied = id.equals(Locker.selectedOutfit());
      if (button == 1) {
        List<MenuItem> items = new ArrayList<>();
        // Lunar's outfit menu actions click (setDefault, onEdit, onDelete call playClickSound); its rows don't.
        if (!applied) items.add(new MenuItem("Apply", () -> { Locker.applyOutfit(id); LockerUi.click(); }, false, "check-circle-solid"));
        items.add(new MenuItem("Rename", () -> { openModal(Modal.RENAME, id); LockerUi.click(); }, false, "edit-box"));
        if (!applied) items.add(new MenuItem("Delete", () -> { openModal(Modal.DELETE, id); LockerUi.click(); }, true, "trash"));
        contextMenu(outfit.name(), null, items, mx, my, 90);
        return true;
      }
      // Lunar's outfit card selects on click and applies on double-click (fc's onDoubleClick: setDefault + click).
      long now = System.currentTimeMillis();
      if (id.equals(lastFit) && now - lastFitClick < 300 && !applied) {
        LockerUi.click();
        Locker.applyOutfit(id);
      }
      fit = id;
      lastFit = id;
      lastFitClick = now;
      return true;
    }
    // Lunar's "Create new outfit" tile opens on any button's mousedown, silently.
    yy += CREATE_GAP;
    if (yy < bodyY + bodyH && LockerUi.hit(mx, my, gridX, yy, gridW, CREATE_ROW)) {
      openModal(Modal.CREATE, null);
      return true;
    }
    return false;
  }

  private static List<Equipped> equippedOf(Outfit outfit) {
    return outfit.cosmetics();
  }

  private static Locker.Item itemOf(int id) {
    for (Locker.Item item : Locker.items("all")) if (item.id == id) return item;
    return null;
  }

  // ---- Lunar's modals: create, rename and delete an outfit ----

  private enum Modal { CREATE, RENAME, DELETE, SWITCH }

  private Modal modal;
  private UUID modalOutfit;
  private String modalText = "";

  private void openModal(Modal kind, UUID outfit) {
    modal = kind;
    modalOutfit = outfit;
    switchScroll.jump(0);
    Outfit o = outfit == null ? null : Locker.outfitList().get(outfit);
    // Lunar's field sets the name through its onChange filter (letters, digits, space, !'"?, 32 at most).
    modalText = kind == Modal.RENAME && o != null ? Locker.outfitName(o.name()) : "";
  }

  /** Lunar's modal widths ({@code ze}'s width: 532 px Create and Delete, 482 Rename, 690 Switch). */
  private double modalW() {
    return modal == Modal.SWITCH ? 345 : modal == Modal.RENAME ? 241 : 266;
  }

  /** Measured in Lunar: 223 px for the name modals, 174 for Delete. */
  private double modalH() {
    return modal == Modal.SWITCH ? (switchScrolls() ? 300 : 292.5) : modal == Modal.DELETE ? 87 : 111.5;
  }

  /** How far the Switch Outfit picker's band has scrolled (units). */
  private final SmoothScroll switchScroll = new SmoothScroll();

  /**
   * Lunar's Switch Outfit picker: the outfit cards on its usual grid (3 across: 88-unit pictures, 117.5 per row) in a
   * 217-unit band that scrolls, then Apply for the chosen one; while the band scrolls the modal is 7.5 taller, for the
   * bar Lunar shows along its bottom.
   */
  private static final double SWITCH_GRID_TOP = 35, SWITCH_GRID_H = 217, SWITCH_PICTURE = 88, SWITCH_STRIDE = 117.5;

  private int switchColumns() {
    return gridColumns(modalW() - 20, false);
  }

  private double switchCellW() {
    return (modalW() - 20 - (switchColumns() - 1) * 5) / switchColumns();
  }

  private boolean switchScrolls() {
    int cols = switchColumns();
    return (Locker.outfitList().size() + cols - 1) / cols * SWITCH_STRIDE - 5 > SWITCH_GRID_H;
  }

  private void drawSwitchModal(int mx, int my, double mx0, double my0, double mw, double mh) {
    List<Map.Entry<UUID, Outfit>> rows = fitRows("");
    if (modalOutfit == null || !Locker.outfitList().containsKey(modalOutfit)) modalOutfit = Locker.selectedOutfit();
    int cols = switchColumns();
    double cellW = switchCellW(), picH = SWITCH_PICTURE, stride = SWITCH_STRIDE;
    double gridTop = my0 + SWITCH_GRID_TOP, gridBottom = gridTop + SWITCH_GRID_H;
    switchScroll.limit((rows.size() + cols - 1) / cols * stride - 5 - SWITCH_GRID_H);
    double offset = switchScroll.offset(framebufferUnit());
    // The Locker's own preview has already written depth where these mannequins go.
    GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
    GL11.glPushAttrib(GL11.GL_SCISSOR_BIT);
    GL11.glEnable(GL11.GL_SCISSOR_TEST);
    try {
      for (int i = (int) (offset / stride) * cols; i < rows.size(); i++) {
        double cx = mx0 + 10 + (i % cols) * (cellW + 5), cy = gridTop + i / cols * stride - offset;
        if (cy >= gridBottom) break;
        UUID id = rows.get(i).getKey();
        Outfit outfit = rows.get(i).getValue();
        boolean equipped = id.equals(Locker.selectedOutfit()), chosen = id.equals(modalOutfit);
        boolean over = my >= gridTop && my < gridBottom && LockerUi.hit(mx, my, cx, cy, cellW, picH);
        scissor(mx0, gridTop, mw, gridBottom - gridTop);
        if (chosen) LockerUi.rounded(cx - 1, cy - 1, cellW + 2, picH + 2, 5, equipped ? 0xff2fbf55 : 0xff8a8c96);
        else if (over) LockerUi.rounded(cx - 1, cy - 1, cellW + 2, picH + 2, 5, equipped ? 0xff156b2c : 0xff464752);
        LockerUi.rounded(cx, cy, cellW, picH, 4, equipped ? 0xff123016 : LockerUi.CARD);
        scissor(cx, Math.max(cy, gridTop), cellW, Math.max(0, Math.min(cy + picH, gridBottom) - Math.max(cy, gridTop)));
        LockerPreview.withSkin(Locker.outfitSkin(outfit),
            () -> LockerPreview.drawPlayer(equippedOf(outfit), -1, new LockerPreview.View(ModelDisplay.DEFAULT, cx, cy, cellW, picH, .85)));
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        scissor(mx0, gridTop, mw, gridBottom - gridTop);
        if (equipped) {
          LockerUi.rounded(cx, cy + picH - 12, cellW, 12, 4, 0xb3006400);
          LockerUi.rect(cx, cy + picH - 12, cellW, 5, 0xb3006400);
          double tw = LockerUi.width("Equipped", 6.5) + 8.5, tx = cx + (cellW - tw) / 2d;
          LockerUi.icon("check-circle", tx, cy + picH - 9, 6, 0xff3dd68c);
          LockerUi.text("Equipped", tx + 8.5, cy + picH - 9, 6.5, 0xff3dd68c);
        }
        // Name row: Lunar always shows the favourite star here, outlined when it isn't one.
        String name = outfit.name().replace('\n', ' ');
        double nameW = Math.min(LockerUi.width(name, 7, true), cellW - 14), left = cx + (cellW - nameW - 10) / 2d;
        boolean favorite = outfit.favorite();
        LockerUi.icon(favorite ? "star" : "star-outline", left, cy + picH + 5, 7, favorite ? 0xffffc53d : LockerUi.TEXT);
        LockerUi.text(LockerUi.trim(name, nameW, 7), left + 10, cy + picH + 5.5, 7, LockerUi.TEXT, true);
      }
    } finally {
      GL11.glPopAttrib();
    }
    if (switchScrolls()) LockerUi.rounded(mx0 + 12.5, my0 + 284.5, mw - 25, 3, 1.5, 0xff2f313b);
    boolean applied = modalOutfit != null && modalOutfit.equals(Locker.selectedOutfit());
    String label = applied ? "Already Applied" : "Apply";
    double bw = LockerUi.width(label, 8.5, true) + 30, bx = mx0 + mw - 10 - bw, by = my0 + 263;
    boolean over = !applied && LockerUi.hit(mx, my, (int) bx, (int) by, (int) bw, 19);
    LockerUi.rounded(bx, by, bw, 19.5, 4, applied ? 0x4036291d : over ? 0xff12572a : 0xff0d3d1a);
    int color = applied ? 0x80ffc53d : LockerUi.GREEN;
    double lx = bx + 9;
    if (applied) Toasts.triangle(lx, by + 5.5, color, 0xff22232c, .6);
    else LockerUi.icon("check-circle", lx, by + 6, 7.5, color);
    LockerUi.text(label, lx + 11, by + 5.5, 8.5, color, true);
  }

  private boolean switchClick(int mx, int my, double mx0, double my0, double mw, double mh) {
    List<Map.Entry<UUID, Outfit>> rows = fitRows("");
    int cols = switchColumns();
    double cellW = switchCellW(), stride = SWITCH_STRIDE;
    double gridTop = my0 + SWITCH_GRID_TOP, gridBottom = gridTop + SWITCH_GRID_H;
    double offset = switchScroll.offset(framebufferUnit());
    for (int i = (int) (offset / stride) * cols; i < rows.size(); i++) {
      double cx = mx0 + 10 + (i % cols) * (cellW + 5), cy = gridTop + i / cols * stride - offset;
      if (cy >= gridBottom) break;
      if (my >= gridTop && my < gridBottom && LockerUi.hit(mx, my, cx, cy, cellW, stride - 5)) {
        modalOutfit = rows.get(i).getKey();
        return true;
      }
    }
    boolean applied = modalOutfit != null && modalOutfit.equals(Locker.selectedOutfit());
    double bw = LockerUi.width(applied ? "Already Applied" : "Apply", 8.5, true) + 30;
    if (!applied && modalOutfit != null && LockerUi.hit(mx, my, (int) (mx0 + mw - 10 - bw), (int) (my0 + 263), (int) bw, 19)) {
      LockerUi.click();
      Locker.applyOutfit(modalOutfit);
      modal = null;
    }
    return true;
  }

  private void drawModal(int mx, int my) {
    if (modal == null) return;
    double cw = width / uiScale, ch = height / uiScale, mw = modalW(), mh = modalH();
    double mx0 = (cw - mw) / 2, my0 = (ch - mh) / 2;
    LockerUi.rect(0, 0, cw, ch, 0x80000000);
    String title = switch (modal) {
      case CREATE -> "Create new Outfit";
      case RENAME -> "Rename Outfit";
      case DELETE -> "Delete Outfit";
      case SWITCH -> "Switch Outfit";
    };
    if (modal == Modal.SWITCH) {
      LockerUi.rounded(mx0, my0, mw, mh, 6, LockerUi.PANEL);
      LockerUi.text(title, mx0 + 10, my0 + 11, 11, LockerUi.TEXT, true);
      LockerUi.centered("\u00d7", mx0 + mw - 16, my0 + 9, 13, LockerUi.MUTED);
      drawSwitchModal(mx, my, mx0, my0, mw, mh);
      return;
    }
    // Lunar's modal ({@code responsive-modal}, measured): space-1, 20 px padding, a 24 px bold title and a 14 px cross.
    LockerUi.rounded(mx0, my0, mw, mh, 6, 0xff13141a);
    LockerUi.text(title, mx0 + 10, my0 + 10.75, 12, LockerUi.TEXT, true);
    modalCross(mx0 + mw - 18, my0 + 17);
    Outfit outfit = modalOutfit == null ? null : Locker.outfitList().get(modalOutfit);
    if (modal == Modal.DELETE) {
      LockerUi.text(LockerUi.trim("Are you sure you want to delete " + (outfit == null ? "" : outfit.name()) + "?", mw - 20, 8),
          mx0 + 10, my0 + 35.5, 8, LockerUi.TEXT);
      double yes = modalButtonW("Yes, Delete!", true), no = modalButtonW("No, Keep it", false);
      modalButton(mx, my, mx0 + mw - 10 - yes - 4 - no, my0 + 58, "No, Keep it", null, LockerUi.CARD, 0xff2f313b, LockerUi.MUTED);
      modalButton(mx, my, mx0 + mw - 10 - yes, my0 + 58, "Yes, Delete!", "trash", 0x30fd0000, 0x5cff0000, 0xffff8f88);
      return;
    }
    LockerUi.icon("text-cursor", mx0 + 9.2, my0 + 36.2, 9.6, LockerUi.MUTED);
    LockerUi.text("Name", mx0 + 22, my0 + 35.5, 8, LockerUi.TEXT);
    LockerUi.rounded(mx0 + 10, my0 + 52, mw - 20, 18, 5, LockerUi.CARD);
    boolean caret = (System.currentTimeMillis() / 500) % 2 == 0;
    if (modalText.isEmpty())
      LockerUi.text(modal == Modal.CREATE ? "Enter name..." : "Enter outfit name...", mx0 + 16, my0 + 58, 7, 0xff797b87, REGULAR);
    else LockerUi.text(modalText, mx0 + 16, my0 + 58, 7, LockerUi.MUTED, REGULAR);
    if (caret) LockerUi.rect(mx0 + 16 + LockerUi.width(modalText, 7, REGULAR), my0 + 57, .5, 8, LockerUi.MUTED);
    String left = (32 - modalText.length()) + " characters remaining";
    LockerUi.text(left, mx0 + mw - 16 - LockerUi.width(left, 6, REGULAR), my0 + 58.5, 6, 0xff797b87, REGULAR);
    String label = modal == Modal.CREATE ? "Create new outfit" : "Save";
    modalButton(mx, my, mx0 + mw - 10 - modalButtonW(label, true), my0 + 82, label, "check-circle-solid", 0x1c02f900, 0x2e03fd15, 0xff07f361);
  }

  /** Lunar's modal close cross: two 14 px strokes, 1.5 px thick. */
  private static void modalCross(double cx, double cy) {
    GL11.glPushMatrix();
    GL11.glTranslated(cx, cy, 0);
    GL11.glRotated(45, 0, 0, 1);
    LockerUi.rect(-4.95, -.5, 9.9, 1, LockerUi.MUTED);
    LockerUi.rect(-.5, -4.95, 1, 9.9, LockerUi.MUTED);
    GL11.glPopMatrix();
  }

  /** A modal button's width: 12 px padding each side, plus a 16 px icon and 8 px gap when it has one (measured). */
  private static double modalButtonW(String label, boolean icon) {
    return LockerUi.width(label, 8) + 12 + (icon ? 12 : 0);
  }

  /** Lunar's lg modal button: 40 px tall, 16 px medium text after an optional 16 px icon, a translucent fill. */
  private void modalButton(int mx, int my, double bx, double by, String label, String icon, int fill, int hover, int color) {
    double bw = modalButtonW(label, icon != null);
    boolean over = mx >= bx && my >= by && mx < bx + bw && my < by + 20;
    LockerUi.rounded(bx, by, bw, 20, 4, over ? hover : fill);
    if (icon != null) LockerUi.icon(icon, bx + 6, by + 6, 8, color);
    LockerUi.text(label, bx + (icon != null ? 18 : 6), by + 6, 8, color);
  }

  private boolean modalClick(int mx, int my, int button) {
    if (modal == null) return false;
    double cw = width / uiScale, ch = height / uiScale, mw = modalW(), mh = modalH();
    double mx0 = (cw - mw) / 2, my0 = (ch - mh) / 2;
    boolean inside = mx >= mx0 && my >= my0 && mx < mx0 + mw && my < my0 + mh;
    if (!inside || mx >= mx0 + mw - 24 && my < my0 + 24) {
      LockerUi.click();
      modal = null;
      return true;
    }
    if (modal == Modal.SWITCH) return switchClick(mx, my, mx0, my0, mw, mh);
    if (modal == Modal.DELETE) {
      double yes = modalButtonW("Yes, Delete!", true), no = modalButtonW("No, Keep it", false);
      if (my >= my0 + 58 && my < my0 + 78) {
        if (mx >= mx0 + mw - 10 - yes && mx < mx0 + mw - 10) {
          Locker.deleteOutfit(modalOutfit);
          modal = null;
          LockerUi.click();
        } else if (mx >= mx0 + mw - 14 - yes - no && mx < mx0 + mw - 14 - yes) {
          modal = null;
          LockerUi.click();
        }
      }
      return true;
    }
    String label = modal == Modal.CREATE ? "Create new outfit" : "Save";
    double bw = modalButtonW(label, true);
    if (my >= my0 + 82 && my < my0 + 102 && mx >= mx0 + mw - 10 - bw && mx < mx0 + mw - 10) confirmModal();
    return true;
  }

  /**
   * Lunar's Create ({@code l.trim().length > 0 && add(l)}, then close) and Save ({@code rename}, then close): an empty
   * name just closes the modal (its "Please enter a name" state is never set). Both click.
   */
  private void confirmModal() {
    LockerUi.click();
    if (modal == Modal.CREATE) Locker.createOutfit(modalText);
    else if (modal == Modal.RENAME) Locker.renameOutfit(modalOutfit, modalText);
    modal = null;
  }

  private boolean modalKey(char c, int key) {
    if (modal == null) return false;
    if (key == Keyboard.KEY_ESCAPE) modal = null;
    else if (modal == Modal.SWITCH) return true;
    // Lunar's outfit name fields have no onEnter, so Enter does nothing there.
    else if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) return true;
    else if (key == Keyboard.KEY_BACK && !modalText.isEmpty()) modalText = modalText.substring(0, modalText.length() - 1);
    else if (modal != Modal.DELETE && c >= ' ') {
      modalText = Locker.outfitName(modalText + c);
    }
    return true;
  }

  /** Clips to the part of a box inside the tab's list area (a scrolled row's card). */
  private void clipInBody(double bx, double by, double bw, double bh) {
    double top = Math.max(by, bodyY), bottom = Math.min(by + bh, bodyY + bodyH);
    scissor(bx, top, bw, Math.max(0, bottom - top));
  }

  /** Clips to a box in units; edges off the unit grid (scrolled content) round to the nearest framebuffer pixel. */
  private void scissor(double sx, double sy, double sw, double sh) {
    double pixels = framebufferUnit();
    long left = Math.round(sx * pixels), top = Math.round(sy * pixels);
    long right = Math.round((sx + Math.max(0, sw)) * pixels), bottom = Math.round((sy + Math.max(0, sh)) * pixels);
    GL11.glScissor((int) left, (int) (minecraft.height - bottom), (int) (right - left), (int) (bottom - top));
  }

  protected void mouseClicked(int mx, int my, int button) {
    mx = (int) (Mouse.getEventX() / framebufferUnit());
    my = (int) ((minecraft.height - Mouse.getEventY() - 1) / framebufferUnit());
    if (menu != null) {
      List<MenuItem> open = menu;
      menu = null;
      double rowsTop = menuY + headerH(), top = rowsTop - (menuMaxH > 0 ? menuScroll.offset(framebufferUnit()) : 0);
      double rowsH = rowsTotal(open);
      if (menuMaxH > 0) rowsH = Math.min(rowsH, menuMaxH);
      if (mx >= menuX && mx < menuX + menuW && my >= menuY && my < rowsTop + rowsH + 4 && (my < rowsTop || my >= rowsTop + rowsH)) {
        menu = open;  // the menu's padding and scrollbars keep it open
        return;
      }
      for (int i = 0; i < open.size(); i++) {
        MenuItem item = open.get(i);
        double h = rowH(open, i);
        if (item != SEPARATOR && my >= rowsTop && my < rowsTop + rowsH && my >= top && my < top + h
            && mx >= menuX && mx < menuX + menuW) {
          item.action().run();  // Lunar's menu rows are silent; actions that click do it themselves
          return;
        }
        top += h;
      }
      return;
    }
    if (settings != null) {
      if (!settings.click(mx, my, width / uiScale, height / uiScale)) settings = null;
      return;
    }
    if (tour != null && tour.click(mx, my, () -> tour = null)) return;
    if (modalClick(mx, my, button)) return;
    if (filterClick(mx, my)) return;
    if (button != 0 && overPreview(mx, my) && previewPress(mx, my, button)) return;
    if (cosmeticTab() && button == 0 && LockerUi.hit(mx, my, gridX + gridW - 16, y + 10, 16, 18)) {
      filterOpen = true;
      return;
    }
    // The title bar's help, window and gear buttons are silent in Lunar (title-bar.js has no playClickSound).
    if (editing == null && LockerUi.hit(mx, my, x + w - 51, y + 12, 12, 12)) {
      startTour(LockerTour.forTab(category));
      return;
    }
    if (editing == null && button == 0 && LockerUi.hit(mx, my, x + w - 38, y + 11, 12, 12)) {
      windowed = !windowed;
      init();
      return;
    }
    if (button == 0 && windowed && LockerUi.hit(mx, my, x + w - 10, y + h - 10, 10, 10)) {
      windowDrag = 2;
      windowLastX = mx;
      windowLastY = my;
      return;
    }
    if (LockerUi.hit(mx, my, x + 10, y + h - 28, side, 18)) {
      // The game runs headless (no java.awt.Desktop); OneConfig falls back to open/xdg-open/rundll32.
      LockerUi.click();
      org.polyfrost.oneconfig.api.platform.v1.DesktopHelper.browse(java.net.URI.create(
          "https://store.lunarclient.com/" + shopLink()));
      return;
    }
    if (button != 0 && button != 1) return;
    if (LockerUi.hit(mx, my, x + w - 28, y + 10, 18, 18)) {
      minecraft.openScreen(null);
      return;
    }
    if (LockerUi.hit(mx, my, x + 108, y + 10, 13, 18)) {
      settings = new LockerSettings();
      return;
    }
    if (LockerUi.hit(mx, my, x + 121, y + 10, 9, 18)) {
      openMenu(null, null, List.of(
          new MenuItem("Unequip All Cosmetics", Locker::unequipAllCosmetics, false, "rocket"),
          new MenuItem("Unequip All Emotes", Locker::unequipAllEmotes, false, "sync"),
          new MenuItem("Unequip All Sprays", Locker::unequipAllSprays, false, "sync"),
          new MenuItem("Support", () -> org.polyfrost.oneconfig.api.platform.v1.DesktopHelper.browse(
              java.net.URI.create("https://support.lunarclient.com/support/home")), false, "question-circle"),
          new MenuItem("How to equip Cosmetics", () -> startTour(LockerTour.Kind.COSMETICS), false, "question-circle"),
          new MenuItem("How to equip Emotes", () -> startTour(LockerTour.Kind.EMOTES), false, "question-circle"),
          new MenuItem("How to equip Sprays", () -> startTour(LockerTour.Kind.SPRAYS), false, "question-circle"),
          new MenuItem("How to change Skins", () -> startTour(LockerTour.Kind.SKINS), false, "question-circle"),
          new MenuItem("How to customize your Nametag", () -> startTour(LockerTour.Kind.NAMETAG), false, "question-circle"),
          new MenuItem("How to create an outfit", () -> startTour(LockerTour.Kind.OUTFITS), false, "question-circle"),
          new MenuItem("Mark all Cosmetics as seen", () -> {
            SeenCosmetics.seeAll(Locker.items("all"));
            cacheUntil = 0;
          }, false, "all")), x + 116, y + 27, 120);
      // Lunar's kebab scrolls: eight rows show, with separators.
      menuRow = 15.5;
      menuMaxH = 8 * menuRow;
      menuPad = 6;
      menuSeparators = true;
      return;
    }
    // A windowed Locker drags by its header, away from the search, sort and filter controls.
    if (button == 0 && windowed && my >= y + 2 && my < y + 30 && !LockerUi.hit(mx, my, gridX, y + 8, gridW, 22)) {
      windowDrag = 1;
      windowLastX = mx;
      windowLastY = my;
      return;
    }
    for (double[] row : sidebarRows()) {
      String key = CATEGORIES[(int) row[0]];
      if (!inSidebarBand(my) || !LockerUi.hit(mx, my, x + 10, (int) row[1], side, 18)) continue;
      LockerUi.click();
      boolean group = key.equals("all") || key.equals("emote");
      if (key.equals("outfit") && LockerUi.hit(mx, my, x + 112, (int) row[1] + 3, 12, 12)) {
        openModal(Modal.CREATE, null);
        return;
      }
      // The chevron folds or unfolds; the row itself opens the category and unfolds it.
      if (group && LockerUi.hit(mx, my, x + 110, (int) row[1], 20, 18) && category.equals(key) && open(key)) {
        if (key.equals("all")) cosmeticsOpen = false;
        else emotesOpen = false;
        return;
      }
      if (key.equals("all")) cosmeticsOpen = true;
      if (key.equals("emote")) emotesOpen = true;
      setEditing(null);
      leaveSkins(key);
      boolean sameTab = tabGroup(key).equals(tabGroup(category));
      // Lunar's jam cards stop their preview when the Jams list goes away.
      if (category.equals("jam") && !key.equals("jam") && previewingJam != 0) stopJamPreview();
      // Jams keep the emote tab's search but have their own sort list.
      boolean sameSorts = sameTab && key.equals("jam") == category.equals("jam");
      category = key;
      filterOpen = false;
      scroll.jump(0);
      selected = null;
      if (!sameTab) {
        search.setText("");
        filters.clear();
        page = 0;
      }
      if (!sameSorts) sort = previousSort = 0;
      return;
    }
    if (editing != null && button == 0 && editing.click(mx, my, gridX, y + 10, gridW, h - 20)) return;
    if (editing == null) search.mouseClicked(mx, my, button);
    if (search.isFocused()) {
      int cursor = 0;
      while (cursor < search.getText().length()
          && LockerUi.width(search.getText().substring(0, cursor + 1), 6, REGULAR) < mx - search.x - 1)
        cursor++;
      search.setCursor(cursor);
    }
    double sortX = gridX + gridW - (cosmeticTab() ? 20.5 : 0) - sortW();
    if (category.equals("skin") && LockerUi.hit(mx, my, gridX + gridW - 36, y + 10, 36, 18)) {
      LunarSkins.add(search.getText());
      search.setText("");
      return;
    }
    if (editing == null && !category.equals("outfit") && !category.equals("skin") && !category.equals("badge")
        && LockerUi.hit(mx, my, (int) sortX, y + 10, (int) Math.ceil(sortW()), 18)) {
      List<MenuItem> sorts = new ArrayList<>();
      for (int i : sortChoices())
        sorts.add(new MenuItem(SORTS[i][0], () -> {
          if (i != sort) previousSort = sort;
          sort = i;
          scroll.jump(0);
        }, false, SORT_ICONS[i]));
      openMenu(null, null, sorts, sortX, y + 29, 112.5);
      menuRow = 19.5;
      menuChosen = sortChoices().indexOf(sort);
      return;
    }
    if (category.equals("skin")) {
      if (button == 1) {
        LunarSkins.Skin skin = skins.skinAt(mx, my);
        if (skin != null) {
          // Lunar's skin menu (wc): no Apply or Delete on the skin you wear (isActualSkin).
          boolean actual = skin.hash.equals(LunarSkins.actual());
          List<MenuItem> rows = new ArrayList<>();
          if (!actual) rows.add(new MenuItem("Apply", () -> LunarSkins.apply(skin.hash), false, "check-circle-solid"));
          rows.add(new MenuItem("Rename", () -> skins.rename(skin.hash), false, "edit"));
          rows.add(new MenuItem(skin.favorite() ? "Un-favorite" : "favorite", () -> LunarSkins.favorite(skin.hash), false, "star"));
          if (!actual) {
            rows.add(SEPARATOR);
            rows.add(new MenuItem("Delete", () -> skins.remove(skin.hash), false, "trash"));
          }
          contextMenu(skin.name, skin.slim ? "slim" : "classic", rows, mx, my, 100);
        }
        return;
      }
      skins.click(mx, my);
      return;
    }
    if (category.equals("badge")) {
      if (button == 0) nametagClick(mx, my);  // badge and colour picks are silent in Lunar
      return;
    }
    // Lunar's preview: right-clicking the worn cosmetic under the cursor opens its menu (zt around the model).
    if (!loadoutHidden() && !category.equals("outfit") && button == 1 && editing == null && overPreview(mx, my) && hovered >= 0) {
      Locker.Item item = itemOf(hovered);
      if (item != null) cosmeticMenu(item, mx, my);
      return;
    }
    if (!loadoutHidden() && !category.equals("outfit") && button == 0) {
      int rx = x + w - right - 10, by = buttonY();
      if (editing == null && itemPickerClick(mx, my, rx)) return;
      if (editing == null && toolbarClick(mx, my, rx, right)) return;
      if (editing == null && LockerUi.hit(mx, my, rx + right - 27, bodyY + 3, 15, 15)) {
        LockerUi.click();
        openModal(Modal.SWITCH, Locker.selectedOutfit());
        return;
      }
      Locker.Item shown = selected != null && selected.kind == Locker.Kind.COSMETIC ? selected : null;
      if (shown != null && discordCta(shown) != null) {
        if (LockerUi.hit(mx, my, rx, by, right, 19)) {
          LockerUi.click();
          openDiscord(shown);
          return;
        }
      } else if (shown != null && LockerUi.hit(mx, my, rx + 25, by, right - 25, 19)) {
        boolean unequip = Locker.equipped(shown);
        Locker.toggle(shown);
        if (unequip) selected = null;  // Lunar clears the selection on Unequip
        return;
      }
      if (shown != null && LockerUi.hit(mx, my, rx, by, 20, 19)) {
        setEditing(editing == null ? new CosmeticSettingsPanel(shown) : null);
        return;
      }
      if (overPreview(mx, my)) {
        previewDrag = 0;
        dragLastX = mx;
        dragLastY = my;
        previewPressAt = System.currentTimeMillis();
        previewPressHovered = hovered;
        return;
      }
    }
    if (category.equals("outfit")) {
      fitClick(mx, my, button);
      return;
    }
    int rx = x + w - right - 10, rw = right, py = y + h - 28;
    boolean slots = category.equals("emote") || category.equals("jam") || category.equals("spray");
    if (slots && LockerUi.hit(mx, my, rx + rw / 2 - 35, py, 15, 18)) {
      page = Math.max(0, page - 1);
      return;
    }
    if (slots && LockerUi.hit(mx, my, rx + rw / 2 + 20, py, 15, 18)) {
      if (maxSlot() > page * 8) page++;
      return;
    }
    for (Tile tile : tiles) {
      if (button == 0
          && tile.slot > 0
          && tile.item != null
          && LockerUi.hit(mx, my, tile.x + tile.w - 7, tile.y - 3, 10, 10)) {
        clearSlot(tile.slot);
        return;
      }
      // Lunar's "Remove Jam" (styngr.removeJam(index)) under the trash button of a slot with a jam.
      if (button == 0 && tile.slot > 0 && tile.item != null && tile.item.kind == Locker.Kind.EMOTE
          && Locker.wheelJam(tile.slot) > 0 && LockerUi.hit(mx, my, tile.x + tile.w - 7, tile.y + 8, 10, 10)) {
        Locker.setAttachedJam(tile.slot, 0);
        return;
      }
    }
    for (Tile tile : tiles)
      if (LockerUi.hit(mx, my, tile.x, tile.y, tile.w, tile.h)) {
        // Lunar ignores a right-click on an emote or spray slot (its hover trash button removes it), and an empty
        // slot has no click of its own.
        if (button == 1 && tile.slot > 0) return;
        if (tile.item == null) return;
        if (button == 1) {
          if (tile.item.kind == Locker.Kind.COSMETIC) cosmeticMenu(tile.item, mx, my);
          return;
        }
        // Expired cosmetics can't be selected or equipped (Lunar's card ignores clicks on them); emote and spray cards
        // have no expiry props, so their clicks go through.
        if (tile.item.kind == Locker.Kind.COSMETIC && Locker.expired(tile.item) && tile.slot < 0) return;
        if (tile.item.kind == Locker.Kind.JAM && button == 0
            && LockerUi.hit(mx, my, tile.x + tile.w - 24, tile.y + 15, 15, 20)) {
          toggleJamPreview(tile.item.id);
          return;
        }
        pressed = tile.item;
        pressedSlot = tile.slot;
        pressX = mx;
        pressY = my;
        return;
      }
  }

  private void clearSlot(int slot) {
    if (category.equals("spray")) Locker.removeSpray(slot - 1);
    else Locker.removeEmote(slot);
  }

  /**
   * Lunar's right-click menu on a cosmetic ({@code Q1}): its name and type, then for a Discord reward you haven't
   * unlocked only its Discord button, else Equip/Unequip (not on expired items), Favorite/Unfavorite and Settings.
   */
  private void cosmeticMenu(Locker.Item item, int mx, int my) {
    Assets.Entry entry = Assets.catalog.get(item.id);
    List<MenuItem> items = new ArrayList<>();
    String discord = discordCta(item);
    if (discord != null) items.add(new MenuItem(discord, () -> openDiscord(item), false, "discord"));
    else {
      if (!Locker.expired(item)) {
        boolean equipped = Locker.equipped(item);
        items.add(new MenuItem(equipped ? "Unequip" : "Equip", () -> Locker.toggle(item), false, equipped ? "trash" : "check-circle-solid"));
      }
      boolean favorite = Locker.favorite(item);
      items.add(new MenuItem(favorite ? "Unfavorite" : "Favorite", () -> {
        Locker.setFavorite(item, !Locker.favorite(item));
        cacheUntil = 0;
      }, false, favorite ? "heart-break" : "heart"));
      items.add(new MenuItem("Settings", () -> {
        selected = item;
        setEditing(new CosmeticSettingsPanel(item));
      }, false, "settings"));
    }
    contextMenu(item.name.replaceAll(" +", " "), entry == null ? null : CosmeticCompatibility.typeName(entry.category), items, mx, my, 100);
  }

  /**
   * Lunar's Discord reward button text ({@code getDiscordRewardCtaText}) for a Discord reward you haven't unlocked,
   * else null. Lunar says "Link Discord" only once its social panel knows your Discord isn't linked; the mod doesn't
   * load that panel (presence), which leaves Lunar's default: join, or join and adopt the tag for tag rewards.
   */
  static String discordCta(Locker.Item item) {
    int reward = Locker.discordReward(item);
    if (reward == 0 || Locker.owns(item)) return null;
    return reward == 2 ? "Join Discord & Adopt Tag" : "Join Discord";
  }

  /** Lunar's Discord reward action: its invite (Lunar shows the server tag steps first for tag rewards). */
  private void openDiscord(Locker.Item item) {
    org.polyfrost.oneconfig.api.platform.v1.DesktopHelper.browse(java.net.URI.create("https://discord.gg/lunarclient"));
  }

  protected void mouseReleased(int mx, int my, int button) {
    mx = (int) (Mouse.getEventX() / framebufferUnit());
    my = (int) ((minecraft.height - Mouse.getEventY() - 1) / framebufferUnit());
    // Lunar selects the cosmetic under the cursor when the preview is clicked rather than dragged (under 200 ms).
    if (previewDrag == 0 && System.currentTimeMillis() - previewPressAt < 200 && previewPressHovered >= 0) {
      Locker.Item item = itemOf(previewPressHovered);
      if (item != null) select(item);
    }
    if (button == previewDrag) previewDrag = -1;
    if (editing != null) editing.released();
    if (settings != null) settings.released();
    if (pressed == null) return;
    Locker.Item item = pressed;
    pressed = null;
    boolean drag = item.kind != Locker.Kind.COSMETIC && Math.hypot(mx - pressX, my - pressY) > 5;
    // Lunar's cosmetic cards don't drag: the press is a click if it ends on the same card.
    if (item.kind == Locker.Kind.COSMETIC) {
      boolean same = false;
      for (Tile tile : tiles)
        if (same(tile.item, item) && tile.slot == pressedSlot && LockerUi.hit(mx, my, tile.x, tile.y, tile.w, tile.h)) same = true;
      if (!same) return;
    }
    if (drag) {
      for (Tile target : tiles)
        if (target.slot > 0 && LockerUi.hit(mx, my, target.x, target.y, target.w, target.h)) {
          if (item.kind == Locker.Kind.SPRAY) {
            Locker.addSpray(pressedSlot > 0 ? pressedSlot - 1 : -1, target.slot - 1, item.id);
          } else if (item.kind == Locker.Kind.JAM) {
            Locker.setAttachedJam(target.slot, item.id);
          } else if (item.kind == Locker.Kind.EMOTE) {
            if (pressedSlot > 0) Locker.moveWheelSlot(pressedSlot, target.slot);
            else Locker.addEmote(target.slot, item.id);
          }
          return;
        }
      // Lunar's grid cards are drop targets that do nothing; only a drop on empty space removes the slot.
      for (Tile target : tiles)
        if (target.slot < 0 && LockerUi.hit(mx, my, target.x, target.y, target.w, target.h)) return;
      if (pressedSlot > 0) clearSlot(pressedSlot);
      return;
    }
    // Lunar's cards play no click sound (their handlers never call playClickSound).
    long clickTime = System.currentTimeMillis();
    boolean doubleClick = lastItem != null && same(lastItem, item) && clickTime - lastClick < 300;
    if (item.kind == Locker.Kind.SPRAY && pressedSlot < 0) {
      // Lunar's spray cards are never selected (selected: false); a double-click puts the spray in the first free
      // slot and shows that slot's page.
      if (doubleClick) {
        int free = 0;
        while (Locker.sprayWheel().containsKey(free + 1)) free++;
        Locker.addSpray(-1, -1, item.id);
        page = free / 8;
      }
      lastClick = clickTime;
      lastItem = item;
      return;
    }
    if (item.kind == Locker.Kind.COSMETIC && pressedSlot < 0) {
      // Lunar: click selects (or deselects); double-click equips or unequips.
      if (doubleClick && Locker.owns(item)) {
        Locker.toggle(item);
        lastItem = null;
        return;
      }
      selected = same(selected, item) && !doubleClick ? null : item;
      lastClick = clickTime;
      lastItem = item;
      return;
    }
    // Lunar's emote cards are never selected (selected: false).
    if (item.kind != Locker.Kind.EMOTE) selected = item;
    if (item.kind == Locker.Kind.EMOTE) {
      long now = System.currentTimeMillis();
      if (lastItem != null && lastItem.id == item.id && now - lastClick < 300) {
        int slot = 1;
        while (Locker.wheel().containsKey(slot)) slot++;
        Locker.addEmote(slot, item.id);
        page = (slot - 1) / 8;
      }
      lastClick = now;
      lastItem = item;
    }
    // Cosmetics are selected and previewed; the loadout panel's Equip button commits (Lunar's flow).
    else if (item.kind == Locker.Kind.BADGE) Locker.toggle(item);
  }

  protected void keyPressed(char c, int key) {
    if (settings != null) {
      if (key == Keyboard.KEY_ESCAPE) settings = null;
      else settings.typed(c, key);
      return;
    }
    if (modalKey(c, key)) return;
    if (menu != null && key == Keyboard.KEY_ESCAPE) {
      menu = null;
      return;
    }
    if (category.equals("skin") && skins.keyTyped(c, key)) return;
    // Lunar's skin field adds the skin on Enter (its onEnter), as its Add button does.
    if (category.equals("skin") && search.isFocused() && (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER)) {
      LunarSkins.add(search.getText());
      search.setText("");
      return;
    }
    if (key == Keyboard.KEY_ESCAPE) {
      minecraft.openScreen(null);
      return;
    }
    if (search.keyPressed(c, key)) scroll.jump(0);
  }

  /**
   * Wheel events, as Lunar's Locker takes them: over the preview, its zoom gets the notches (0.05 each, before the
   * page sees them); everything else is the web page, which gets whole CSS pixels (100 a notch, see {@link Wheel})
   * and scrolls whatever is under the cursor with WebKit's animation ({@link SmoothScroll}).
   */
  public void handleMouse() {
    super.handleMouse();
    double notches = Wheel.notches();
    if (notches == 0) return;
    int mx = (int) (Mouse.getEventX() * width / minecraft.width / uiScale);
    int my = (int) ((minecraft.height - Mouse.getEventY() - 1) * height / minecraft.height / uiScale);
    boolean page = settings == null && modal != Modal.SWITCH && !(menu != null && menuMaxH > 0) && !category.equals("skin");
    if (page && !(mx < x + side + 15 && inSidebarBand(my)) && !(editing != null && mx < x + w - right - 10) && overPreview(mx, my)) {
      // Lunar (ui.osr.e.d): the zoom moves 0.05 a notch, kept while the total zoom stays at least 0.05.
      float next = previewZoom + (float) (notches * .05);
      if (PREVIEW_ZOOM + next >= .05) previewZoom = next;
      return;
    }
    int pixels = wheel.pixels(notches);
    if (pixels == 0) return;
    double units = pixels / 2d;
    if (settings != null) settings.scrollBy(units);
    else if (modal == Modal.SWITCH) switchScroll.scrollBy(units);
    else if (menu != null && menuMaxH > 0) menuScroll.scrollBy(units);
    else if (category.equals("skin")) skins.scrollBy(units);
    else if (mx < x + side + 15 && inSidebarBand(my)) sidebarScroll.scrollBy(units);
    else if (editing != null && mx < x + w - right - 10) editing.scrollBy(units);
    else if (mx >= x + w - right - 10)
      this.page = Math.max(0, this.page + (pixels > 0 && maxSlot() > this.page * 8 ? 1 : pixels < 0 ? -1 : 0));
    else scroll.scrollBy(units);
  }

  public void tick() {
    search.tick();
  }

  /** Switches the settings view; the one closing syncs its changes, as Lunar's panel does when it unmounts. */
  private void setEditing(CosmeticSettingsPanel next) {
    if (editing != null && editing != next) editing.close();
    editing = next;
  }

  /** Lunar's Skin Changer saves when it unmounts ({@link LunarSkins#leave}): on another tab or the Locker closing. */
  private void leaveSkins(String next) {
    if (category.equals("skin") && !next.equals("skin")) LunarSkins.leave();
  }

  public void removed() {
    if (previewingJam != 0) stopJamPreview();
    setEditing(null);
    leaveSkins("");
    Keyboard.enableRepeatEvents(false);
    if (blur != null && minecraft.gameRenderer.getShader() == blur)
      minecraft.gameRenderer.closeShader();
    blur = null;
    LunarConfig.INSTANCE.save();
    SeenCosmetics.save();
    Locker.releasePreviews();
    LunarJams.stopPreview();
    LunarJams.releaseTextures();
  }
}
