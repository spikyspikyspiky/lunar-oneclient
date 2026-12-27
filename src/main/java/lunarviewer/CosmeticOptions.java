package lunarviewer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Which settings Lunar's Locker offers for one cosmetic (its {@code requestData}), in Lunar's order: Cloth Cloak
 * for cloaks, one armor toggle picked by the legacy model's armor slot (only if it may show over armor), Swap Arm
 * for pets, Height when the legacy model has a range, then the GEK model's own {@code cosmetic_options}. The
 * built-in options are {@link CosmeticSettings}, stored in the equipment's metadata.
 */
final class CosmeticOptions {

  /** One setting row. */
  sealed interface Option permits Toggle, Height, Custom {}

  /** A checkbox for one of Lunar's built-in settings. */
  record Toggle(CosmeticSettings.Flag flag, String label, String description) implements Option {}

  /** Lunar's Height slider ({@code hatHeightOffset}), clamped to the model's range. */
  record Height(float min, float max) implements Option {
    float clamp(float value) { return Float.isFinite(value) ? Math.max(min, Math.min(max, value)) : 0; }
  }

  /**
   * A GEK model option ({@code e.c.a.e}), stored in the equipment's metadata by {@code id}. As Lunar's, a missing
   * {@code min}/{@code max} is 0/100; BOOLEAN is a checkbox, INT and FLOAT sliders, ENUM a dropdown.
   */
  record Custom(String id, String type, JsonElement fallback, float min, float max, List<String> choices) implements Option {
    /**
     * Lunar's {@code settings.<id>} translation, else {@code WordUtils.capitalize(id.replace('_', ' '))}: every
     * space-separated word's first letter upper-cased, the rest kept. No option id in Lunar's catalog (all 1,524 GEK
     * definitions, checked against its en_US file) has a translation, so the fallback is the whole rule.
     */
    String label() {
      return capitalize(id.replace('_', ' '));
    }

    /** The default as Lunar's settings view compares it: a JSON primitive's value, else nothing. */
    Object defaultValue() {
      return fallback == null || !fallback.isJsonPrimitive() ? null : primitive(fallback.getAsJsonPrimitive());
    }
  }

  /** Apache Commons' {@code WordUtils.capitalize} with whitespace delimiters. */
  static String capitalize(String text) {
    StringBuilder out = new StringBuilder(text.length());
    boolean start = true;
    for (char c : text.toCharArray()) {
      out.append(start ? Character.toTitleCase(c) : c);
      start = Character.isWhitespace(c);
    }
    return out.toString();
  }

  private static Object primitive(JsonPrimitive value) {
    return value.isBoolean() ? (Object) value.getAsBoolean() : value.isNumber() ? (Object) value.getAsDouble() : value.getAsString();
  }

  /**
   * The value Lunar's Molang reads for an option ({@code e.c.a.e.c(JsonObject)}): the metadata entry under its
   * {@code id}, else the default; a boolean is 1 or 0, a number is clamped to [min, max] (0 and 100 when absent), and
   * anything else is 0.
   */
  static double molangValue(JsonObject option, Object stored) {
    Object value = stored;
    if (!(value instanceof Boolean || value instanceof Number || value instanceof String))
      value = option.has("default") && option.get("default").isJsonPrimitive() ? primitive(option.getAsJsonPrimitive("default")) : null;
    if (value instanceof Boolean on) return on ? 1 : 0;
    if (!(value instanceof Number number)) return 0;
    double min = option.has("min") ? option.get("min").getAsDouble() : 0, max = option.has("max") ? option.get("max").getAsDouble() : 100;
    return Math.max(min, Math.min(max, number.doubleValue()));
  }

  static final Toggle CLOTH_CLOAK = new Toggle(CosmeticSettings.Flag.CLOTH, "Cloth Cloak", "Adds additional physics to your equipped cloaks for you and others");
  static final Toggle SWAP_ARM = new Toggle(CosmeticSettings.Flag.FLIP_ARM, "Swap Arm", "Flips this cosmetic to your left arm!");

  private CosmeticOptions() {}

  /** The rows for a catalog entry; {@code definition} is its GEK definition, or null. */
  static List<Option> of(Assets.Entry entry, JsonObject definition) {
    List<Option> options = new ArrayList<>();
    if (entry.category.equals("cloak")) options.add(CLOTH_CLOAK);
    LegacyModel legacy = entry.legacy;
    if (legacy != null && legacy.showWithArmor()) {
      Toggle armor = armorToggle(legacy.bodyPart());
      if (armor != null) options.add(armor);
    }
    if (entry.category.equals("pet")) options.add(SWAP_ARM);
    if (legacy != null && legacy.heightOffsetRange() != null)
      options.add(new Height(legacy.heightOffsetRange()[0], legacy.heightOffsetRange()[1]));
    if (definition != null && definition.has("cosmetic_options"))
      for (JsonElement element : definition.getAsJsonArray("cosmetic_options")) {
        JsonObject json = element.getAsJsonObject();
        if (!json.has("id") || !json.has("type")) continue;
        List<String> choices = new ArrayList<>();
        if (json.has("enum_values")) for (JsonElement value : json.getAsJsonArray("enum_values")) choices.add(value.getAsString());
        options.add(new Custom(json.get("id").getAsString(), json.get("type").getAsString().toLowerCase(Locale.ROOT), json.get("default"),
            json.has("min") ? json.get("min").getAsFloat() : 0, json.has("max") ? json.get("max").getAsFloat() : 100, choices));
      }
    return options;
  }

  /**
   * The GEK model's option defaults, which Lunar writes into a newly equipped cosmetic's metadata
   * ({@code e.c.a.e.b}): each {@code cosmetic_options} entry's {@code default} by id, numbers as Struct doubles.
   */
  static Map<String, Object> defaults(JsonObject definition) {
    Map<String, Object> out = new LinkedHashMap<>();
    if (!definition.has("cosmetic_options") || !definition.get("cosmetic_options").isJsonArray()) return out;
    for (JsonElement element : definition.getAsJsonArray("cosmetic_options")) {
      if (!element.isJsonObject()) continue;
      JsonObject json = element.getAsJsonObject();
      if (!json.has("id") || !json.has("default") || !json.get("default").isJsonPrimitive()) continue;
      out.putIfAbsent(json.get("id").getAsString(), primitive(json.getAsJsonPrimitive("default")));
    }
    return out;
  }

  /** Lunar's legacy body parts map to armor slots: the head to the helmet, the body to the chestplate, legs to leggings. */
  static Toggle armorToggle(String bodyPart) {
    return switch (bodyPart) {
      case "HEAD" -> new Toggle(CosmeticSettings.Flag.OVER_HELMET, "Show Hat Above Helmet", "Whether you want hats to show when wearing a helmet");
      case "BODY" -> new Toggle(CosmeticSettings.Flag.OVER_CHEST, "Show Bodywear Over Chestplate", "Whether you want bodywear to show when wearing a chestplate");
      case "RIGHT_LEG", "LEFT_LEG" -> new Toggle(CosmeticSettings.Flag.OVER_LEGS, "Show Cosmetics Over Leggings", "Whether you want cosmetics to show when wearing leggings");
      default -> null;
    };
  }
}
