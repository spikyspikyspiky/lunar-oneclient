package lunarviewer;

import com.google.gson.*;
import java.util.*;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Lunar's equip rules (its Locker's {@code toggleCosmetic} / {@code previewCosmetics}), applied when changing an
 * outfit, never during rendering. Equipping X into an outfit removes each worn Y that:
 * <ol>
 *   <li>X's compatibility preset rejects, or whose own preset rejects X (GEK items with a loaded model only, as in
 *       Lunar);
 *   <li>renders as a hat (hat, bandanna, glasses, mask) like X, unless {@code hats.json} lets the pair coexist;
 *   <li>is a backpack while X is a cloak, or the other way round;
 *   <li>has X's type, except that one worn pet stays (a second pet goes on the other shoulder; with two worn, a
 *       third replaces both) and held items of different materials coexist.
 * </ol>
 */
final class CosmeticCompatibility {
  /** Presets by name, from {@code cosmetics/compat.json}; empty until {@link Catalog} has loaded. */
  private static volatile Map<String, JsonObject> presets = Map.of();
  /** Hat configs from {@code cosmetics/indexes/hats.json}, keyed by name (a legacy model's {@code indexType}). */
  private static volatile Map<String, JsonObject> hats = Map.of();
  private static final Set<String> HAT_TYPES = Set.of("hat", "bandanna", "glasses", "mask");
  private static final Set<String> HELD_TYPES = Set.of("sword", "pickaxe", "axe", "shovel", "hoe", "hand");

  static void load(JsonObject compat) {
    Map<String, JsonObject> loaded = new HashMap<>();
    for (JsonElement e : compat.getAsJsonArray("presets")) {
      JsonObject p = e.getAsJsonObject();
      loaded.put(p.get("name").getAsString(), p);
    }
    presets = loaded;
  }

  static void loadHats(JsonObject configs) {
    Map<String, JsonObject> loaded = new HashMap<>();
    for (Map.Entry<String, JsonElement> e : configs.entrySet())
      if (e.getValue().isJsonObject()) loaded.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue().getAsJsonObject());
    hats = loaded;
  }

  /** What a cosmetic looks like to these rules. {@code preset} is null until a GEK model has loaded. */
  record Item(int id, String category, String name, String hatConfig, String preset, String material) {
    static Item of(int id) {
      Assets.Entry entry = Assets.catalog.get(id);
      if (entry == null) return null;
      AnimatedCosmetic model = Assets.animated.get(id);
      String preset = !entry.gek ? null : model == null ? null
          : model.definition.has("compat") ? model.definition.get("compat").getAsString() : "allow_all";
      String material = model != null && model.definition.has("item_material")
          ? model.definition.get("item_material").getAsString() : "";
      return new Item(id, entry.category, entry.name, entry.indexType, preset, material);
    }
  }

  /**
   * Equipping {@code adding} into {@code worn}: the ids it removes, in outfit order, and whether the new item must
   * sit on the other shoulder (exactly one pet worn: the opposite of that pet's {@code flipShoulder}).
   */
  record Plan(List<Integer> removed, boolean flipShoulder) {}

  static Plan plan(int adding, List<Integer> worn, IntPredicate flipped) {
    return plan(adding, worn, flipped, Item::of);
  }

  static Plan plan(int adding, List<Integer> worn, IntPredicate flipped, IntFunction<Item> lookup) {
    Item x = lookup.apply(adding);
    if (x == null) return new Plan(List.of(), false);
    List<Item> outfit = new ArrayList<>();
    for (int id : worn) {
      Item y = lookup.apply(id);
      if (y != null && id != adding) outfit.add(y);
    }
    List<Item> pets = outfit.stream().filter(y -> y.category.equals("pet")).toList();
    List<Integer> removed = new ArrayList<>();
    for (Item y : outfit)
      if (conflicts(x, y, pets.size())) removed.add(y.id);
    boolean flip = x.category.equals("pet") && pets.size() == 1 && !flipped.test(pets.get(0).id);
    return new Plan(removed, flip);
  }

  private static boolean conflicts(Item x, Item y, int pets) {
    if (x.preset != null && rejects(x.preset, y, new HashSet<>())) return true;
    if (y.preset != null && rejects(y.preset, x, new HashSet<>())) return true;
    if (HAT_TYPES.contains(x.category) && HAT_TYPES.contains(y.category)) return !hatsCoexist(x, y);
    if (x.category.equals("cloak") && y.category.equals("backpack")
        || x.category.equals("backpack") && y.category.equals("cloak")) return true;
    if (!x.category.equals(y.category)) return false;
    if (x.category.equals("pet") && pets == 1) return false;
    return !HELD_TYPES.contains(x.category) || x.material.equals(y.material);
  }

  /** Lunar's hat rule: either config accepts the other; a missing config means a conflict. */
  private static boolean hatsCoexist(Item x, Item y) {
    JsonObject cx = hats.get(key(x)), cy = hats.get(key(y));
    return cx != null && cy != null && (accepts(cx, cy, x, y) || accepts(cy, cx, x, y));
  }

  private static String key(Item item) {
    return item.hatConfig == null ? "" : item.hatConfig.toLowerCase(Locale.ROOT);
  }

  /**
   * Whether {@code config} accepts {@code other}: only two hats, or two different head types, can coexist; then an
   * entry for the other config's name decides ({@code compatible} true, {@code exclude} false), else "any" in
   * either list allows it (Lunar checks the key, so {@code exclude: ["any"]} allows too).
   */
  private static boolean accepts(JsonObject config, JsonObject other, Item a, Item b) {
    boolean bothHats = a.category.equals("hat") && b.category.equals("hat");
    if (!bothHats && a.category.equals(b.category)) return false;
    Map<String, Boolean> entries = new HashMap<>();
    for (String list : new String[] {"compatible", "exclude"})
      if (config.has(list))
        for (JsonElement e : config.getAsJsonArray(list)) entries.put(e.getAsString(), list.equals("compatible"));
    String name = other.has("name") ? other.get("name").getAsString() : "";
    return entries.containsKey(name) ? entries.get(name) : entries.containsKey("any");
  }

  /** Whether preset {@code name} rejects {@code item}: parent first, then its own lists; {@code compatible} wins. */
  static boolean rejects(String name, Item item, Set<String> seen) {
    if (!seen.add(name)) return false;
    JsonObject preset = presets.get(name);
    if (preset == null) return false;
    boolean rejected = preset.has("parent") && rejects(preset.get("parent").getAsString(), item, seen);
    if (matches(preset, "incompatible", item)) rejected = true;
    if (matches(preset, "compatible", item)) rejected = false;
    return rejected;
  }

  /** Lunar's matchers: {@code type:<category>}, {@code cosmetic:<exact name>} and {@code regex:<name pattern>}. */
  private static boolean matches(JsonObject preset, String key, Item item) {
    if (!preset.has(key)) return false;
    for (JsonElement e : preset.getAsJsonArray(key)) {
      String s = e.getAsString();
      if (s.equals("type:" + item.category) || s.equals("cosmetic:" + item.name)) return true;
      if (s.startsWith("regex:"))
        try {
          if (Pattern.compile(s.substring(6)).matcher(item.name).matches()) return true;
        } catch (PatternSyntaxException ignored) {
        }
    }
    return false;
  }

  /** The singular type name Lunar shows after an item in "Equipping X will unequip:" ("Bunny Hat (Hat)"). */
  static String typeName(String category) {
    return switch (category) {
      case "dragon_wings", "wings" -> "Wings";
      case "auras" -> "Aura";
      case "suits" -> "Suit";
      case "belts" -> "Belt";
      case "shoes" -> "Shoes";
      case "shields" -> "Shield";
      case "glasses" -> "Glasses";
      default -> capitalized(category);
    };
  }

  private static String capitalized(String s) {
    return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
  }
}
