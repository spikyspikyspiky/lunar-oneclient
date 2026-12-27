package lunarviewer;

import com.google.gson.*;
import java.lang.reflect.*;
import java.lang.reflect.Proxy;
import java.util.*;

/**
 * The Locker's model pictures, Lunar's UI element renderers ({@code ui.osr.e.c.c} for model elements: the preview,
 * cosmetic and emote cards, wheel slots; {@code ui.osr.e.c.a} for a cosmetic alone: pet and shield cards, the equipped
 * list, a fit's items) against the mod's ({@link LockerPreview}, {@link Placement}).
 *
 * <p>Units: Lunar's elements are laid out in CSS pixels, the mod's in layout units of two CSS pixels ({@link #K}). Lunar
 * renders each element into its own framebuffer with an orthographic projection over the element, so its matrices are
 * compared as {@code S(K)·Lunar} against the mod's taken from the tile's corner, with the depth offset left out: it only
 * moves the model inside the depth range, which both keep it within.
 */
final class DiffUi {
  static final String TABLE = "Locker: display per cosmetic type and the displays' values (v.b.c, ui.osr.e.b.c)";
  static final String VIEW = "Locker: model element frames (preview, cards, emote cards, wheel slots; ui.osr.e.c.c)";
  static final String ALONE = "Locker: cosmetics alone (cards and tiles; ui.osr.e.c.a, matrix to the mesh)";

  /** Layout units per CSS pixel. */
  static final double K = .5;

  private final DiffLunar l;
  private final DiffRender render;
  private final DiffPlacement placement;
  private final DiffGek gek;
  private final Class<?> displays, types, modelElement, cardElement, position;

  DiffUi(DiffLunar l, DiffRender render, DiffPlacement placement) {
    this.l = l;
    this.render = render;
    this.placement = placement;
    gek = new DiffGek(l);
    displays = l.type("ui.osr.e.b.c");
    types = l.type("v.b.c");
    modelElement = l.type("ui.osr.e.b.a");
    cardElement = l.type("ui.osr.e.a.a");
    position = l.type("ui.osr.e.e");
    modClient();
  }

  // The display table.

  /** Each cosmetic type's display ({@code v.b.c.getDisplay}, none: drawn alone) and each display's values. */
  void table(DiffReport report) {
    int n = 0;
    for (Object type : types.getEnumConstants()) {
      String name = (String) DiffLunar.get(type, "name");
      if (name.equals("devCosmetics")) {
        report.note(TABLE, "devCosmetics (Lunar's dev-only type) has no mod type and isn't compared");
        continue;
      }
      Object d = DiffLunar.call(DiffLunar.method(types, "getDisplay"), type);
      ModelDisplay m = ModelDisplay.card(name);
      String lunar = d == null ? "alone" : ((Enum<?>) d).name(), mod = m == null ? "alone" : m.name();
      if (!lunar.equals(mod)) report.differ(TABLE, "display of a type", name, 0, "Lunar " + lunar + ", mod " + mod);
      else n++;
    }
    for (Object d : displays.getEnumConstants()) {
      String name = ((Enum<?>) d).name();
      ModelDisplay m;
      try {
        m = ModelDisplay.valueOf(name);
      } catch (IllegalArgumentException e) {
        report.differ(TABLE, "display missing from the mod", name, 0, "");
        continue;
      }
      float x = (float) DiffLunar.get(d, "xOffset"), y = (float) DiffLunar.get(d, "yOffset"), zoom = (float) DiffLunar.get(d, "zoom");
      List<float[]> turns = new ArrayList<>();
      for (Object v : (List<?>) DiffLunar.get(d, "rotation")) {
        float[] t = {(float) DiffLunar.get(v, "x"), (float) DiffLunar.get(v, "y"), (float) DiffLunar.get(v, "z"), (float) DiffLunar.get(v, "w")};
        // A turn by 0 (BACK's second entry) is no turn.
        if (t[0] != 0) turns.add(t);
      }
      String why = null;
      if (x != (float) m.x || y != (float) m.y || zoom != (float) m.zoom) why = "offsets/zoom: Lunar " + x + ", " + y + ", " + zoom + "; mod " + m.x + ", " + m.y + ", " + m.zoom;
      else if (turns.size() != m.rotations.length) why = "turns: Lunar " + turns.size() + ", mod " + m.rotations.length;
      else for (int i = 0; i < turns.size() && why == null; i++)
        if (!Arrays.equals(turns.get(i), m.rotations[i])) why = "turn " + i + ": Lunar " + Arrays.toString(turns.get(i)) + ", mod " + Arrays.toString(m.rotations[i]);
      if (why != null) report.differ(TABLE, "display values", name, 0, why);
      else n++;
    }
    report.covered(TABLE, n);
  }

  // Model elements (ui.osr.e.c.c).

  /** One model element: its rectangle (layout units), zoom, drag turn (degrees) and pan (layout units). */
  record View(String name, double w, double h, double zoom, float yaw, float pitch, double panX, double panY, boolean ignoreOffsets) {}

  /**
   * The views the mod draws: cosmetic cards (225 CSS pixels tall), emote cards (zoom 0.85), the fits' 50-unit skin and
   * card previews, wheel slots (45 units, FRONT), and the loadout preview with drag turns and pans, zoomed in and out.
   */
  static List<View> views() {
    return List.of(
        new View("cosmetic card", 105, 87.5, 1, 0, 0, 0, 0, false),
        new View("emote card", 105, 87.5, .85, 0, 0, 0, 0, false),
        new View("fit card", 70, 70, .85, 0, 0, 0, 0, false),
        new View("wheel slot", 45, 45, 1, 0, 0, 0, 0, false),
        new View("preview", 160, 220, 1.1, 0, 0, 0, 0, false),
        new View("preview, turned", 160, 220, 1.1, 37, -21, 0, 0, false),
        new View("preview, turned past 180", 160, 220, 1.1, 250, 190, 0, 0, false),
        new View("preview, panned and zoomed", 160, 220, 1.6, -12, 8, 23.5, -17, false),
        new View("preview, zoomed out", 160, 220, .45, 0, 0, -9, 4, false),
        new View("preview, ignoring display offsets", 160, 220, 1.1, 15, 5, 3, 2, true));
  }

  /** Lunar's model element for a view: a {@code ui.osr.e.b.a} with its display, rectangle, zoom, turn and pan. */
  private Object element(Class<?> type, View v, Object display) {
    Object e = DiffLunar.allocate(type);
    if (display != null) DiffLunar.set(e, "display", display);
    Object rect = DiffLunar.allocate(position);
    DiffLunar.set(rect, "width", (float) (v.w / K));
    DiffLunar.set(rect, "height", (float) (v.h / K));
    DiffLunar.set(e, "fHl", rect);
    DiffLunar.set(e, "ced", (float) v.zoom);
    DiffLunar.set(e, "fHx", 0F);
    // Lunar's drag (ui.osr.e.a.a(int, int, d.d), d(d.d)): a degree per CSS pixel, the pan following the cursor
    // (getX() is -posX, and y draws at -getY()).
    DiffLunar.set(e, "fHv", v.yaw);
    DiffLunar.set(e, "fHw", v.pitch);
    DiffLunar.set(e, "fHn", true);
    DiffLunar.set(e, "fHo", true);
    DiffLunar.set(e, "posX", -v.panX / K);
    DiffLunar.set(e, "posY", -v.panY / K);
    DiffLunar.set(e, "fHq", v.ignoreOffsets);
    return e;
  }

  /**
   * Lunar's model element frame at the entity: its framing ({@code ui.osr.e.c.c.d}: projection, offsets, scale, the turn
   * to face the viewer), its turns ({@code e}), then the entity's draw position ({@code d}'s return, 0.95 down) and
   * vanilla's body turn for the dummy's body yaw (0: it's never ticked).
   */
  private double[] lunarView(View v, Object display) {
    Class<?> renderer = l.type("ui.osr.e.c.c"), stack = l.type("com.moonsworth.lunar.c.f.h.m");
    Object c = DiffLunar.allocate(renderer), e = element(modelElement, v, display);
    GlRecorder.reset();
    Object m = render.stack();
    double feet = (double) DiffLunar.call(DiffLunar.method(renderer, "d", stack, modelElement), c, m, e);
    DiffLunar.call(DiffLunar.method(renderer, "e", stack, modelElement), c, m, e);
    GlRecorder.translate(0, feet, 0);
    GlRecorder.rotate(180 - 0F, 0, 1, 0);
    double[] out = GlRecorder.modelview();
    GlRecorder.reset();
    return out;
  }

  /** The mod's frame at the entity: {@link LockerPreview#renderEntity} through vanilla's GUI entity draw, then its body turn. */
  private double[] modView(View v, ModelDisplay display) {
    LockerPreview.View view = new LockerPreview.View(display, 0, 0, v.w, v.h, v.zoom, v.yaw, v.pitch, v.panX, v.panY);
    if (v.ignoreOffsets) view = view.ignoringDisplayZoomOffsets();
    GlRecorder.reset();
    DiffDispatcher.modelview = null;
    LockerPreview.renderEntity(view, entity);
    double[] out = DiffDispatcher.modelview;
    if (out == null) return null;
    GlRecorder.reset();
    GlRecorder.load(out);
    GlRecorder.rotate(180 - DiffDispatcher.bodyYaw, 0, 1, 0);
    out = GlRecorder.modelview();
    GlRecorder.reset();
    return out;
  }

  /**
   * An emote card: Lunar's emote renderer replaces the entity's draw ({@code r.a.a.f.a.a.b.f.a(n, a, d, d, d, f)}): at the
   * draw position, its body config's scale (0.9375 for every config, {@link LunarDiff#FRAME}), turned 360 - body yaw
   * (0), into the emote body's space; the mod: {@link LockerPreview#emoteFrame} to model space, where the body sits at
   * {@link DiffPlacement#frame}.
   */
  private double[] lunarEmote(View v, Object display) {
    Class<?> renderer = l.type("ui.osr.e.c.c"), stack = l.type("com.moonsworth.lunar.c.f.h.m");
    Object c = DiffLunar.allocate(renderer), e = element(modelElement, v, display);
    GlRecorder.reset();
    Object m = render.stack();
    double feet = (double) DiffLunar.call(DiffLunar.method(renderer, "d", stack, modelElement), c, m, e);
    DiffLunar.call(DiffLunar.method(renderer, "e", stack, modelElement), c, m, e);
    GlRecorder.translate(0, feet, 0);
    GlRecorder.scale(.9375, .9375, .9375);
    GlRecorder.rotate(360 - 0F, 0, 1, 0);
    double[] out = GlRecorder.modelview();
    GlRecorder.reset();
    return out;
  }

  private double[] modEmote(View v, ModelDisplay display) {
    GlRecorder.reset();
    LockerPreview.View view = new LockerPreview.View(display, 0, 0, v.w, v.h, v.zoom, v.yaw, v.pitch, v.panX, v.panY);
    LockerPreview.emoteFrame(v.ignoreOffsets ? view.ignoringDisplayZoomOffsets() : view);
    double[] root = GlRecorder.identity();
    root[13] = 1.5078125;
    root[5] = root[10] = -1;
    double[] out = GlRecorder.multiply(GlRecorder.modelview(), root);
    GlRecorder.reset();
    return out;
  }

  /** Every view over every display, for the mannequin and for an emote card. */
  void views(DiffReport report) {
    int n = 0;
    for (Object d : displays.getEnumConstants()) {
      ModelDisplay display = ModelDisplay.valueOf(((Enum<?>) d).name());
      for (View v : views()) {
        String what = display + ", " + v.name;
        String diff = compare(lunarView(v, d), modView(v, display));
        if (diff != null) report.differ(VIEW, "frame at the entity", what, 0, diff);
        else n++;
        diff = compare(lunarEmote(v, d), modEmote(v, display));
        if (diff != null) report.differ(VIEW, "emote body frame", what, 0, diff);
        else n++;
      }
    }
    report.covered(VIEW, n);
    report.note(VIEW, views().size() + " views (rectangle, zoom, drag turn and pan) over " + displays.getEnumConstants().length
        + " displays, the mannequin's frame and an emote's body frame each");
  }

  /** {@code S(K)·lunar} against {@code mod}, the depth offset aside; null when equal. */
  static String compare(double[] lunar, double[] mod) {
    if (lunar == null || mod == null) return "no draw: Lunar " + (lunar != null) + ", mod " + (mod != null);
    double[] k = GlRecorder.identity();
    k[0] = k[5] = k[10] = K;
    double[] a = GlRecorder.multiply(k, lunar), b = mod.clone();
    a[14] = b[14] = 0;
    return DiffPlacement.differ(a, b);
  }

  // The mod's GUI entity: vanilla's renderEntity on an entity whose draw the recording dispatcher catches.

  private net.minecraft.entity.living.LivingEntity entity;

  private void modClient() {
    try {
      net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
      DiffLunar.set(mc, "entityRenderDispatcher", DiffLunar.allocate(DiffDispatcher.class));
      entity = (net.minecraft.entity.living.LivingEntity) DiffLunar.allocate(net.minecraft.client.entity.living.player.RemoteClientPlayerEntity.class);
    } catch (RuntimeException e) {
      throw new IllegalStateException("The mod's GUI entity draw couldn't be set up", e);
    }
  }

  // Cosmetics alone (ui.osr.e.c.a).

  /** A card or tile: its rectangle (layout units), zoom and the cosmetic's settings. */
  record Tile(String name, double w, double h, double zoom, JsonObject settings) {}

  static List<Tile> tiles() {
    JsonObject flip = new JsonObject();
    flip.addProperty("flipShoulder", true);
    return List.of(new Tile("card", 105, 87.5, .8, new JsonObject()), new Tile("equipped tile", 40, 40, .8, new JsonObject()),
        new Tile("wide tile", 70, 30, .8, new JsonObject()), new Tile("card, Swap Arm", 105, 87.5, .8, flip));
  }

  /**
   * Runs Lunar's card renderer ({@code ui.osr.e.c.a.a(m, element, d)}) for an attachment and render item; returns the
   * modelview its draw started from (S(K) and the depth offset are applied by {@link #compare}).
   */
  private double[] lunarCard(Object attachment, Object settingsEntry, Object item, Tile t) {
    Object e = element(cardElement, new View(t.name, t.w, t.h, t.zoom, 0, 0, 0, 0, false), null);
    // Rotation off (cards don't turn), the card's attachment and its settings entry.
    DiffLunar.set(e, "fHn", false);
    DiffLunar.set(e, "fHo", false);
    Object holder = DiffLunar.allocate(l.type("ui.osr.e.a.b"));
    DiffLunar.set(holder, "fIa", attachment);
    DiffLunar.set(e, "alh", holder);
    DiffLunar.set(e, "fHU", settingsEntry);
    DiffHooks.cardItem = item;
    DiffHooks.dummy = placement.dummy();
    DiffHooks.cardDrawn.clear();
    GlRecorder.reset();
    Class<?> renderer = l.type("ui.osr.e.c.a"), stack = l.type("com.moonsworth.lunar.c.f.h.m");
    try {
      DiffLunar.call(DiffLunar.method(renderer, "a", stack, cardElement, l.type("ui.d$d")), DiffLunar.allocate(renderer), render.stack(), e, null);
    } finally {
      DiffHooks.cardItem = DiffHooks.dummy = null;
    }
    GlRecorder.reset();
    return DiffHooks.cardDrawn.isEmpty() ? null : DiffHooks.cardDrawn.get(0);
  }

  /** Lunar's GEK bake frame to the mod's mesh pixels. */
  private static double[] mesh() {
    double[] m = GlRecorder.identity();
    m[0] = -1 / 16.0;
    m[5] = m[10] = 1 / 16.0;
    return m;
  }

  /**
   * One GEK definition alone in each tile. Lunar: the card renderer with the definition's model baked and posed at rest
   * (its bounds from Lunar's {@code ui.osr.e.a.c}), and the item's matrix as {@code ui.osr.e.a.b.b} builds it: classic
   * wings through the wing attachment ({@code e.e.a.i.a}, no wearer), anything else the transformations whose condition
   * holds in Lunar's GUI context ({@code util.bo$c.applies(frame, entry)}: GUI and NONE), by Lunar's own transformation
   * objects. The mod: {@link Placement#aloneCard} (or {@link Placement#aloneWings}) at {@link Placement#aloneScale}, with
   * the bounds of its mesh, then {@link Placement#gekModel} in the GUI.
   */
  void gek(String asset, String json, DiffAssets assets, DiffReport report) throws java.io.IOException {
    JsonObject def = JsonParser.parseString(json).getAsJsonObject();
    if (!def.has("model") || !def.get("model").isJsonPrimitive()) {
      report.tally(ALONE, "GEK definitions with a model per variant (not compared)");
      return;
    }
    String geoPath = def.get("model").getAsString().replace("lunar:", "");
    if (!assets.has(geoPath)) {
      report.tally(ALONE, "GEK definitions whose model isn't in the index (not compared)");
      return;
    }
    String geo = assets.text(geoPath);
    Object definition = placement.definition(asset, json);
    if (definition == null) {
      report.tally(ALONE, "GEK definitions Lunar doesn't parse as models (not compared)");
      return;
    }
    Object model;
    GekModel mod;
    try {
      model = gek.bake(geo);
      mod = GekModel.parse(JsonParser.parseString(geo).getAsJsonObject());
    } catch (RuntimeException e) {
      report.tally(ALONE, "GEK models one side doesn't bake (compared by the bake comparison)");
      return;
    }
    Object frame = gek.restFrame(model);
    float[] meshVertices = mod.mesh(Map.of()).vertices, box = AnimatedLayer.bounds(meshVertices, meshVertices.length);
    if (box == null) {
      report.tally(ALONE, "GEK models with no geometry (not compared)");
      return;
    }
    String category = DiffPlacement.category(asset, def);
    boolean shield = category.equals("shields"), wings = asset.contains("legacy_dragon_wings");
    int samples = 0;
    for (Tile t : tiles()) {
      Object[] made = placement.attachment(asset, definition, t.settings);
      Object attachment = made[0], settingsEntry = made[1];
      Object item = placement.cardItem(attachment, settingsEntry, definition, frame);
      double[] lunar = lunarCard(attachment, settingsEntry, item, t);
      if (lunar != null) lunar = GlRecorder.multiply(GlRecorder.multiply(lunar, placement.itemMatrix(item)), mesh());
      GlRecorder.reset();
      CosmeticSettings settings = CosmeticSettings.read(DiffPlacement.gsonMap(t.settings));
      if (wings) Placement.aloneWings(t.w / 2, t.h / 2, t.h * t.zoom);
      else Placement.aloneCard(box, t.w / 2, t.h / 2, Placement.aloneScale(box, t.w, t.h, t.zoom, shield), shield);
      Placement.gekModel(def, DiffPlacement.wearer(DiffPlacement.scenarios().get(0)), settings, category.equals("pet"), Placement.Where.GUI);
      double[] modMatrix = GlRecorder.modelview();
      GlRecorder.reset();
      samples++;
      String d = compare(lunar, modMatrix);
      if (d != null) {
        report.differ(ALONE, "GEK alone (" + (wings ? "classic wings" : shield ? "shield" : category) + ")", asset, json.length(), t.name + ": " + d);
        return;
      }
    }
    report.covered(ALONE, samples);
  }

  /**
   * One legacy definition alone, worn as a catalog item of {@code category}: Lunar's card renderer's legacy branch with
   * the item Lunar's legacy renderer makes with no wearer ({@code e.e.b.e.a(a, null, null, f)}); the mod:
   * {@link Placement#legacyTile}.
   */
  void legacy(String name, JsonObject lunarJson, LegacyModel json, ObjMesh mesh, String category, DiffReport report) {
    int samples = 0;
    for (Tile t : tiles()) {
      if (!t.settings.entrySet().isEmpty()) continue;
      Object[] made = placement.legacyAttachment(name, lunarJson, category, t.settings);
      if (made == null) {
        report.tally(ALONE, "legacy definitions or categories Lunar has no renderer for (not compared)");
        return;
      }
      Object item = placement.legacyItem(made[2], made[0]);
      double[] lunar = lunarCard(made[0], made[1], item, t);
      if (lunar != null) lunar = GlRecorder.multiply(lunar, placement.itemMatrix(item));
      GlRecorder.reset();
      Placement.legacyTile(json.onHead(), mesh.bounds, 0, 0, t.w, t.h, t.zoom);
      double[] mod = GlRecorder.modelview();
      GlRecorder.reset();
      samples++;
      String d = compare(lunar, mod);
      if (d != null) {
        report.differ(ALONE, "legacy alone (" + category + ")", name, 0, t.name + ": " + d);
        return;
      }
    }
    report.covered(ALONE, samples);
  }

  /** The cloak alone: Lunar's card renderer's cloak branch (its cloak model draws from there); the mod: {@link Placement#cloakTile}. */
  void cloak(DiffReport report) {
    int samples = 0;
    for (Tile t : tiles()) {
      if (!t.settings.entrySet().isEmpty()) continue;
      Object[] made = placement.cloakAttachment();
      Object item = Proxy.newProxyInstance(l, new Class<?>[] {l.type("E.a")}, (p, m, a) -> m.isDefault() ? InvocationHandler.invokeDefault(p, m, a) : null);
      double[] lunar = lunarCard(made[0], made[1], item, t);
      GlRecorder.reset();
      Placement.cloakTile(0, 0, t.w, t.h, t.zoom);
      double[] mod = GlRecorder.modelview();
      GlRecorder.reset();
      samples++;
      String d = compare(lunar, mod);
      if (d != null) report.differ(ALONE, "cloak alone", t.name, 0, d);
    }
    report.covered(ALONE, samples);
  }
}
