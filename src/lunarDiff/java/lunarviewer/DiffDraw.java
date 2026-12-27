package lunarviewer;

import com.google.gson.*;
import java.lang.reflect.*;
import java.lang.reflect.Proxy;
import java.util.*;

/**
 * Whether a cosmetic draws on a player, Lunar's own predicates against the mod's {@link DrawRules}, over a matrix of
 * wearer states and viewer settings for representative cosmetics of every kind.
 *
 * <p>Lunar's side runs its code: what the wearer's cosmetics holder lists ({@code e.f.b.En}: one item per slot, items
 * in no slot dropped, the visibility test {@code u.h.g.c.bo} unless it's a Locker model, each type's
 * {@code canShowCosmetic}), the cosmetics event's spectator and invisible check ({@code u.h.i.p}) and filter
 * ({@code j.e.s.b.n.f}), then each item's own path: GEK through {@code u.h.i.a} (companions, pets mid-emote, held items on
 * 1.8, wings' {@code e.e.a.i.b}, show_during_emote), legacy through {@code e.e.b.e.a} and its armour test, the static
 * cloak through the bake's LayerCape ({@link DiffCloak#staticDraws}) and the cloth cloak through its renderer
 * ({@link DiffCloak#clothDraws}). Settings are Lunar's own setting objects ({@link DiffClient}). The mod's side sets its
 * own settings ({@link LunarConfig}) and asks {@link DrawRules}.
 */
final class DiffDraw {
  static final String NAME = "Draw or not: cosmetics on a player (Lunar's predicates over a state matrix)";

  private final DiffLunar l;
  private final DiffRender render;
  private final DiffPlacement placement;
  private final DiffClient client;
  private final DiffCloak cloaks;
  private final Class<?> player, entity, armour, playerType, typeEnum;
  private final Object armature;
  private static final UUID SELF = new UUID(5, 5), OTHER = new UUID(6, 6);

  DiffDraw(DiffLunar l, DiffRender render, DiffPlacement placement, DiffClient client, DiffCloak cloaks) {
    this.l = l;
    this.render = render;
    this.placement = placement;
    this.client = client;
    this.cloaks = cloaks;
    player = l.type("com.moonsworth.lunar.c.f.h.g.c.g");
    entity = l.type("com.moonsworth.lunar.c.f.g.a");
    armour = l.type("com.moonsworth.lunar.c.f.h.k.b.b");
    playerType = l.type("com.moonsworth.lunar.c.f.h.g.c.g$a");
    typeEnum = l.type("v.b.c");
    Object emote = placement.emoting().get(0).emote();
    armature = DiffLunar.get(((List<?>) DiffLunar.get(DiffLunar.get(DiffLunar.get(emote, "eGY"), "eHG"), "eHz")).get(0), "eHJ");
    // The local player and session Lunar's visibility test reads (aQ.ctK(), the session's id): yours is SELF.
    Object local = Proxy.newProxyInstance(l, new Class<?>[] {l.type("com.moonsworth.lunar.c.f.g.c")}, (p, m, a) -> switch (m.getName()) {
      case "bridge$getUniqueID" -> SELF;
      case "hashCode" -> 1;
      case "equals" -> p == a[0];
      default -> throw new IllegalStateException("local player method not scripted: " + m.getName());
    });
    render.bridge.put("bridge$getPlayer", local);
    render.bridge.put("bridge$getSession", Proxy.newProxyInstance(l, new Class<?>[] {l.type("com.moonsworth.lunar.c.C.E")}, (p, m, a) -> switch (m.getName()) {
      case "bridge$isValidSession" -> true;
      case "bridge$getId" -> SELF;
      case "hashCode" -> 2;
      case "equals" -> p == a[0];
      default -> throw new IllegalStateException("session method not scripted: " + m.getName());
    }));
  }

  /** Who wears it: you, another player, or a Locker model (Lunar's dummy mannequin, its holder showing every type). */
  enum Who { SELF, OTHER, LOCKER }

  /** An emote state: none, or playing with its renderCloak and renderWings flags. */
  enum Emote { NONE, PLAYING, PLAYING_HIDES }

  /** One state of the matrix. */
  record State(Who who, boolean everyone, boolean typeOn, boolean invisible, boolean spectator, Emote emote, boolean armour,
      boolean overArmour, boolean cloth, boolean clothCloaks, boolean hasInfo) {
    String name() {
      return who + (everyone ? ", Everyone" : ", Mine") + (typeOn ? "" : ", type off") + (invisible ? ", invisible" : "")
          + (spectator ? ", spectator" : "") + (emote == Emote.NONE ? "" : emote == Emote.PLAYING ? ", emoting" : ", emoting (hides cloak and wings)")
          + (armour ? ", armour" + (overArmour ? " (shown over it)" : "") : "") + (cloth ? ", Cloth Cloak" : "")
          + (clothCloaks ? "" : ", Show Cloth Cloaks off") + (hasInfo ? "" : ", no Tab entry");
    }
  }

  /** Every combination of the dimensions a kind of item reads (cloaks: cloth, its switch, the Tab entry; others: armour). */
  static List<State> states(boolean cloak) {
    List<State> out = new ArrayList<>();
    boolean[] tf = {true, false};
    for (Who who : Who.values()) for (boolean everyone : tf) for (boolean typeOn : tf) for (boolean invisible : tf)
      for (boolean spectator : tf) for (Emote emote : Emote.values()) {
        if (cloak) {
          for (boolean cloth : tf) for (boolean clothCloaks : tf) for (boolean hasInfo : tf)
            out.add(new State(who, everyone, typeOn, invisible, spectator, emote, false, false, cloth, clothCloaks, hasInfo));
        } else {
          out.add(new State(who, everyone, typeOn, invisible, spectator, emote, false, false, false, true, true));
          out.add(new State(who, everyone, typeOn, invisible, spectator, emote, true, false, false, true, true));
          out.add(new State(who, everyone, typeOn, invisible, spectator, emote, true, true, false, true, true));
        }
      }
    return out;
  }

  /** Legacy kinds {@link #items} left out because the installed Lunar can't read their index entry. */
  int legacyUnreadable;

  /** One item: its catalog category, kind, and what each side needs. */
  private record Item(String name, String category, String kind, JsonObject definition, Object lunarDefinition, String asset,
      JsonObject lunarLegacy, LegacyModel legacy) {}

  /** Representative items: a GEK definition of each type (with and without show_during_emote), classic wings, legacy hats and bodywear, the cloak. */
  List<Item> items(List<String> data, DiffAssets assets, Map<String, String> failed) throws java.io.IOException {
    List<Item> out = new ArrayList<>();
    Map<String, Integer> perType = new HashMap<>();
    for (String p : data) {
      if (!p.startsWith("cosmetics/") || !p.endsWith(".gek.json") || failed.containsKey(p)) continue;
      String json = assets.text(p);
      JsonObject def = JsonParser.parseString(json).getAsJsonObject();
      boolean wings = p.contains("legacy_dragon_wings");
      String type = wings ? "dragon_wings" : DiffPlacement.category(p, def);
      boolean during = !def.has("show_during_emote") || def.get("show_during_emote").getAsBoolean();
      String key = type + (during ? "" : " (hidden mid-emote)");
      if (perType.merge(key, 1, Integer::sum) > 1) continue;
      Object definition = placement.definition(p, json);
      if (definition == null) continue;
      out.add(new Item(p, type, "gek", def, definition, p, null, null));
    }
    Map<String, JsonObject> index = LunarDiff.legacyIndex(assets);
    Map<String, LegacyModel> models = LunarDiff.legacyModels(assets);
    Set<String> legacyKinds = new HashSet<>();
    for (String[] w : LunarDiff.legacyWorn(assets, Map.of(), x -> true)) {
      LegacyModel model = models.get(w[0]);
      if (model == null || !legacyKinds.add(w[1] + " " + model.bodyPart() + " " + model.showWithArmor())) continue;
      // An installed Lunar from before December 2026 can't read the current key-only index entries.
      if (placement.legacyAttachment(w[0], index.get(w[0]), w[1], new JsonObject()) == null) {
        legacyUnreadable++;
        continue;
      }
      out.add(new Item(w[0], w[1], "legacy", null, null, null, index.get(w[0]), model));
    }
    out.add(new Item("cloak", "cloak", "cloak", null, null, null, null, null));
    return out;
  }

  /** Runs every item over its states. */
  void compare(List<Item> items, DiffReport report) throws ReflectiveOperationException {
    DiffHooks.allLoaded = true;
    try {
      compareAll(items, report);
    } finally {
      DiffHooks.allLoaded = false;
      resetSettings();
    }
  }

  private void compareAll(List<Item> items, DiffReport report) throws ReflectiveOperationException {
    for (Item item : items) {
      int n = 0;
      for (State s : states(item.kind.equals("cloak"))) {
        String lunar, mod;
        try {
          lunar = lunar(item, s);
        } catch (RuntimeException e) {
          report.differ(NAME, "harness error", item.name, 0, s.name() + ": " + e);
          if (Boolean.getBoolean("lunarDiff.dump")) e.printStackTrace(System.out);
          break;
        }
        mod = mod(item, s);
        if (!lunar.equals(mod)) {
          report.differ(NAME, item.kind + " (" + item.category + ")", item.name, 0, s.name() + ": Lunar " + lunar + ", mod " + mod);
          break;
        }
        n++;
      }
      report.covered(NAME, n);
      if (item.kind.equals("gek")) firstPerson(item, report);
      if (!item.kind.equals("cloak")) withCloak(item, report);
    }
  }

  static final String WITH_CLOAK = "Draw or not: a cosmetic worn with a cloak (Lunar's one-per-slot listing, e.f.a$a.Ej)";

  /** Whether an item still shows when a cloak is worn too, for you with default settings. */
  private void withCloak(Item item, DiffReport report) {
    State s = new State(Who.SELF, true, true, false, false, Emote.NONE, false, false, false, true, true);
    lunarSettings(s, item.category);
    Object attach = item.kind.equals("gek") ? placement.attachment(item.asset, item.lunarDefinition, new JsonObject())[0]
        : placement.legacyAttachment(item.name, item.lunarLegacy, item.category, new JsonObject())[0];
    Object cloak = placement.cloakAttachment(false)[0];
    boolean alone = listed(s, attach, List.of(attach)), lunar = listed(s, attach, List.of(cloak, attach));
    modSettings(s, item.category);
    boolean mod = DrawRules.withCloak(item.category);
    if (alone && lunar != mod) report.differ(WITH_CLOAK, item.kind + " (" + item.category + ")", item.name, 0, "Lunar " + lunar + ", mod " + mod);
    else report.covered(WITH_CLOAK, 1);
  }

  static final String FIRST_PERSON = "Draw or not: GEK cosmetics in first person (Lunar's hand handler over a state matrix)";

  /** Your player's states (first person is only ever yours) with Swap Arm off and on, for one GEK item. */
  private void firstPerson(Item item, DiffReport report) {
    int n = 0;
    for (State s : states(false)) {
      if (s.who != Who.SELF || s.armour) continue;
      for (boolean swapArm : new boolean[] {false, true}) {
        String what = s.name() + (swapArm ? ", Swap Arm" : "");
        boolean lunar;
        try {
          lunar = lunarFirstPerson(item, s, swapArm);
        } catch (RuntimeException e) {
          report.differ(FIRST_PERSON, "harness error", item.name, 0, what + ": " + e);
          if (Boolean.getBoolean("lunarDiff.dump")) e.printStackTrace(System.out);
          return;
        }
        modSettings(s, item.category);
        boolean emoting = s.emote != Emote.NONE, shows = s.emote == Emote.PLAYING;
        DrawRules.Wearer w = new DrawRules.Wearer(true, false, false, s.invisible, s.spectator, emoting, shows, shows, true, false, false, false, false);
        boolean mod = DrawRules.firstPerson(w, DrawRules.Settings.current(), item.category, item.definition,
            CosmeticSettings.read(swapArm ? Map.of("flipShoulder", true) : Map.of()));
        if (lunar != mod) {
          report.differ(FIRST_PERSON, "gek (" + item.category + ")", item.name, 0, what + ": Lunar " + lunar + ", mod " + mod);
          return;
        }
        n++;
      }
    }
    report.covered(FIRST_PERSON, n);
  }

  // Lunar's side.

  private Object controller(Emote e) {
    return e == Emote.NONE ? null : placement.controller(armature, e == Emote.PLAYING, e == Emote.PLAYING);
  }

  /** Lunar's player bridge for a state. */
  private Object bridge(State s, Object emote) {
    Object type = Enum.valueOf(playerType.asSubclass(Enum.class), s.who == Who.LOCKER ? "DUMMY_MANNEQUIN" : "OTHER");
    UUID id = s.who == Who.SELF ? SELF : OTHER;
    return Proxy.newProxyInstance(l, new Class<?>[] {player, entity}, (proxy, m, args) -> switch (m.getName()) {
      case "bridge$isVisiblyCrouching", "bridge$isSneaking", "bridge$isCrouching", "bridge$isMainHandSwapped" -> false;
      case "bridge$isInvisible" -> s.invisible;
      case "bridge$isSpectator" -> s.spectator;
      case "bridge$isEmoting" -> emote != null;
      case "bridge$getEmoteController" -> emote;
      case "bridge$getPlayerType" -> type;
      case "bridge$isSelf" -> s.who == Who.SELF;
      case "bridge$getUniqueID" -> id;
      case "bridge$getEyeHeight" -> 1.62F;
      case "bridge$isArmorSlotOccupied" -> s.armour;
      case "bridge$getArmor" -> s.armour ? armourItem() : null;
      case "hashCode" -> System.identityHashCode(proxy);
      case "equals" -> proxy == args[0];
      case "toString" -> "player(" + s.name() + ")";
      default -> {
        if (m.isDefault()) yield InvocationHandler.invokeDefault(proxy, m, args);
        throw new IllegalStateException("player bridge method not scripted: " + m.getName());
      }
    });
  }

  private Object armourItem() {
    return Proxy.newProxyInstance(l, new Class<?>[] {armour}, (proxy, m, args) -> switch (m.getName()) {
      case "bridge$getArmorState", "bridge$getItem" -> new Object() {};
      case "bridge$isEmpty" -> false;
      case "hashCode" -> System.identityHashCode(proxy);
      case "equals" -> proxy == args[0];
      default -> {
        if (m.isDefault()) yield InvocationHandler.invokeDefault(proxy, m, args);
        Class<?> r = m.getReturnType();
        if (r.isInterface()) yield Proxy.newProxyInstance(l, new Class<?>[] {r}, (p2, m2, a2) -> null);
        throw new IllegalStateException("armour bridge method not scripted: " + m.getName());
      }
    });
  }

  /** Applies a state's settings to Lunar's setting objects: visibility, Show Cloth Cloaks, the item type's switch. */
  private void lunarSettings(State s, String category) {
    client.everyone(s.everyone);
    client.clothCloaks(s.clothCloaks);
    Object own = typeOf(category);
    for (Object t : typeEnum.getEnumConstants()) client.typeShown(t, s.typeOn || t != own);
  }

  private Object typeOf(String category) {
    Optional<?> t = (Optional<?>) DiffLunar.call(DiffLunar.method(typeEnum, "from", String.class), null, category);
    return t.orElse(null);
  }

  /**
   * Whether Lunar's cosmetics holder lists {@code attachment} for the wearer ({@code e.f.b.En} over the worn
   * attachments, then {@code Et()}): its slot, the visibility test, the type switches.
   */
  private boolean listed(State s, Object attachment, List<Object> worn) {
    Object shown = DiffLunar.call(DiffLunar.method(l.type("e.f.b"), "Et"), holder(s, worn));
    for (Object a : (Object[]) DiffLunar.get(shown, "akx")) if (a == attachment) return true;
    return false;
  }

  /** The wearer's cosmetics holder after Lunar lists what it shows ({@code e.f.b.En}). */
  private Object holder(State s, List<Object> worn) {
    Object holder = DiffLunar.allocate(l.type("e.f.b"));
    DiffLunar.set(holder, "akS", new ArrayList<>(worn));
    DiffLunar.set(holder, "akT", DiffLunar.create(DiffLunar.constructor(l.type("e.f.a$a"))));
    DiffLunar.set(holder, "alc", s.who == Who.SELF ? SELF : OTHER);
    DiffLunar.set(holder, "akV", s.who == Who.LOCKER);
    DiffLunar.set(holder, "akW", DiffLunar.getStatic(l.type("e.f.a"), "ake"));
    DiffLunar.call(DiffLunar.method(l.type("e.f.b"), "En"), holder);
    return holder;
  }

  /**
   * Whether Lunar's first-person handler ({@code v.b.c.c.c(m, false)}: 1.8's right arm) draws a GEK item for your
   * player: it lists what your holder shows and draws each passing item ({@code v.b.c.c.a}, recorded).
   */
  private boolean lunarFirstPerson(Item item, State s, boolean swapArm) {
    lunarSettings(s, item.category);
    JsonObject settings = new JsonObject();
    if (swapArm) settings.addProperty("flipShoulder", true);
    Object attach = placement.attachment(item.asset, item.lunarDefinition, settings)[0];
    Object holder = holder(s, List.of(attach));
    Object emote = controller(s.emote);
    Class<?> local = l.type("com.moonsworth.lunar.c.f.g.c");
    Object skin = render.location("diff/skin.png");
    Object you = Proxy.newProxyInstance(l, new Class<?>[] {local, player, entity}, (p, m, a) -> switch (m.getName()) {
      case "bridge$isInvisible" -> s.invisible;
      case "bridge$isSpectator" -> s.spectator;
      case "bridge$getSkinType" -> "default";
      case "bridge$getCosmetics" -> holder;
      case "bridge$isEmoting" -> emote != null;
      case "bridge$getEmoteController" -> emote;
      case "bridge$getLocationSkin" -> skin;
      case "bridge$getUniqueID" -> SELF;
      case "bridge$isSelf" -> true;
      case "hashCode" -> 3;
      case "equals" -> p == a[0];
      default -> {
        if (m.isDefault()) yield InvocationHandler.invokeDefault(p, m, a);
        throw new IllegalStateException("first-person player method not scripted: " + m.getName());
      }
    });
    Object playerRenderer = Proxy.newProxyInstance(l, new Class<?>[] {l.type("com.moonsworth.lunar.c.f.h.g.b.a")}, (p, m, a) -> switch (m.getName()) {
      case "bridge$getMainModel" -> placement.model(DiffPlacement.scenarios().get(0));
      case "hashCode" -> 4;
      case "equals" -> p == a[0];
      default -> throw new IllegalStateException("player renderer method not scripted: " + m.getName());
    });
    Object previous = render.bridge.put("bridge$getPlayer", you);
    render.bridge.put("bridge$getEntityRenderDispatcher.bridge$getSkinMap", Map.of("default", playerRenderer));
    DiffHooks.firstPersonDrawn.clear();
    try {
      DiffLunar.call(DiffLunar.method(l.type("v.b.c.c"), "c", l.type("com.moonsworth.lunar.c.f.h.m"), boolean.class), null, render.stack(), false);
    } finally {
      render.bridge.put("bridge$getPlayer", previous);
    }
    return DiffHooks.firstPersonDrawn.contains(attach);
  }

  /** Lunar's decision: "drawn", "not drawn", or for a cloak "static", "cloth" or "none". */
  private String lunar(Item item, State s) throws ReflectiveOperationException {
    lunarSettings(s, item.category);
    Object emote = controller(s.emote);
    Object g = bridge(s, emote);
    Object cosmetics = DiffLunar.allocate(l.type("u.h.i"));
    boolean event = !(boolean) DiffLunar.call(DiffLunar.method(l.type("u.h.i"), "p", player), cosmetics, g);
    JsonObject settings = new JsonObject();
    if (s.overArmour) {
      settings.addProperty("showHatsOverHelmet", true);
      settings.addProperty("showOverChestplate", true);
      settings.addProperty("showOverLeggings", true);
      settings.addProperty("showOverBoots", true);
    }
    switch (item.kind) {
      case "gek" -> {
        Object attach = placement.attachment(item.asset, item.lunarDefinition, settings)[0];
        if (!listed(s, attach, List.of(attach)) || !event || !filter(attach)) return "not drawn";
        Object made = DiffLunar.call(DiffLunar.method(l.type("u.h.i"), "a", entity, player, l.type("com.moonsworth.lunar.c.f.c.c"), l.type("e.f.b"),
            l.type("e.e.a"), float.class), cosmetics, g, g, placement.model(DiffPlacement.scenarios().get(0)), null, attach, 0F);
        return made != null ? "drawn" : "not drawn";
      }
      case "legacy" -> {
        Object[] a = placement.legacyAttachment(item.name, item.lunarLegacy, item.category, settings);
        if (a == null) throw new IllegalStateException("Lunar has no legacy renderer for " + item.category);
        Object attach = a[0];
        if (!listed(s, attach, List.of(attach)) || !event || !filter(attach)) return "not drawn";
        DiffHooks.legacyModel = DiffLunar.allocate(l.type("util.j.a"));
        Object made = DiffLunar.call(DiffLunar.method(l.type("e.e.b.e"), "a", l.type("e.e.a"), player, l.type("com.moonsworth.lunar.c.f.c.c"), float.class),
            a[2], attach, g, placement.model(DiffPlacement.scenarios().get(0)), 0F);
        boolean hidden = (boolean) DiffLunar.call(DiffLunar.method(l.type("e.e.b.e"), "a", l.type("e.e.a"), player), a[2], attach, g);
        return made != null && !hidden ? "drawn" : "not drawn";
      }
      default -> {
        Object attach = placement.cloakAttachment(s.cloth)[0];
        Object worn = listed(s, attach, List.of(attach)) ? attach : null;
        boolean statics = cloaks.staticDraws(worn, emote, s.invisible, s.hasInfo || s.who == Who.LOCKER);
        boolean cloth = cloaks.clothDraws(worn, emote, s.invisible, s.spectator);
        if (statics && cloth) return "static and cloth";
        return statics ? "static" : cloth ? "cloth" : "none";
      }
    }
  }

  /** Lunar's cosmetic filter ({@code j.e.s.b.n.f}, server-set). */
  private boolean filter(Object attachment) {
    return (boolean) DiffLunar.call(DiffLunar.method(l.type("j.e.s.b.n"), "f", l.type("e.e.a")), null, attachment);
  }

  // The mod's side.

  /** Applies a state's settings to the mod's own: Cosmetics Visibility, Show Cloth Cloaks, the item type's switch. */
  private static void modSettings(State s, String category) {
    LunarConfig.cosmeticsVisibility = s.everyone ? LunarConfig.EVERYONE : LunarConfig.MINE;
    LunarConfig.showClothCloaks = s.clothCloaks;
    Optional<CosmeticType> own = CosmeticType.of(category);
    for (CosmeticType t : CosmeticType.values()) t.setOwn(s.typeOn || own.isEmpty() || t != own.get());
  }

  private static void resetSettings() {
    LunarConfig.cosmeticsVisibility = LunarConfig.EVERYONE;
    LunarConfig.showClothCloaks = true;
    for (CosmeticType t : CosmeticType.values()) t.setOwn(true);
  }

  private static String mod(Item item, State s) {
    modSettings(s, item.category);
    boolean emoting = s.emote != Emote.NONE, shows = s.emote == Emote.PLAYING;
    DrawRules.Wearer w = new DrawRules.Wearer(s.who == Who.SELF, s.who == Who.LOCKER, s.who == Who.LOCKER, s.invisible, s.spectator,
        emoting, shows, shows, s.hasInfo, s.armour, s.armour, s.armour, s.armour);
    DrawRules.Settings settings = DrawRules.Settings.current();
    Map<String, Object> options = new HashMap<>();
    if (s.overArmour) for (String k : List.of("showHatsOverHelmet", "showOverChestplate", "showOverLeggings", "showOverBoots")) options.put(k, true);
    if (s.cloth) options.put("clothCloak", true);
    CosmeticSettings item0 = CosmeticSettings.read(options);
    return switch (item.kind) {
      case "gek" -> DrawRules.gekDraws(w, settings, item.category, item.definition) ? "drawn" : "not drawn";
      case "legacy" -> DrawRules.legacyDraws(w, settings, item.category, item.legacy, item0) ? "drawn" : "not drawn";
      default -> switch (DrawRules.cloakDraws(w, settings, item0)) {
        case NONE -> "none";
        case STATIC -> "static";
        case CLOTH -> "cloth";
      };
    };
  }
}
