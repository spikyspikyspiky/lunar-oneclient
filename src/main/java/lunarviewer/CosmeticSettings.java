package lunarviewer;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Lunar's per-cosmetic settings ({@code client.e.d}). They live as keys of the equipped cosmetic's metadata Struct
 * (EquippedCosmetic field 2), never in fields 3 to 10. Lunar reads them with {@link #read} and writes them back with
 * {@link #writeTo} before every outfit save. The show-over flags are stored only when off, and any stored value
 * means off. Cloth Cloak and Swap Arm are stored only when on, and the height offset only when non-zero.
 */
record CosmeticSettings(
    boolean cloth,
    boolean overHelmet,
    boolean overChest,
    boolean overLegs,
    boolean overBoots,
    boolean overSkinLayer,
    boolean flipArm,
    float heightOffset) {
  static final String CLOTH = "clothCloak", HEIGHT = "hatHeightOffset", FLIP = "flipShoulder", OVER_HELMET = "showHatsOverHelmet",
      OVER_CHEST = "showOverChestplate", OVER_LEGS = "showOverLeggings", OVER_BOOTS = "showOverBoots", OVER_SKIN_LAYER = "showHatsOverSkinlayer";

  /** What an empty metadata Struct means: shown over armour and the skin layer, no cloth, right shoulder. */
  static final CosmeticSettings DEFAULT = read(Map.of());

  /** The checkbox settings Lunar's Locker offers (see {@link CosmeticOptions}). */
  enum Flag { CLOTH, OVER_HELMET, OVER_CHEST, OVER_LEGS, FLIP_ARM }

  /** Lunar's {@code d.a(JsonObject)}. */
  static CosmeticSettings read(Map<String, ?> metadata) {
    return new CosmeticSettings(
        bool(metadata.get(CLOTH)),
        !metadata.containsKey(OVER_HELMET),
        !metadata.containsKey(OVER_CHEST),
        !metadata.containsKey(OVER_LEGS),
        !metadata.containsKey(OVER_BOOTS),
        !metadata.containsKey(OVER_SKIN_LAYER),
        bool(metadata.get(FLIP)),
        number(metadata.get(HEIGHT)));
  }

  /**
   * Lunar's {@code d.b(JsonObject)}: a copy of {@code metadata} with these settings written in. A key that stays keeps
   * its place, a new key goes last and a cleared one is removed, so every other entry (GEK options) is kept as it was.
   * The height is stored as Lunar's Gson writes a float and protobuf's JSON parser reads it back: 0.1F becomes 0.1.
   */
  Map<String, Object> writeTo(Map<String, ?> metadata) {
    Map<String, Object> out = new LinkedHashMap<>(metadata);
    put(out, CLOTH, cloth, true);
    put(out, FLIP, flipArm, true);
    if (heightOffset != 0) out.put(HEIGHT, Double.parseDouble(Float.toString(heightOffset)));
    else out.remove(HEIGHT);
    put(out, OVER_HELMET, !overHelmet, false);
    put(out, OVER_CHEST, !overChest, false);
    put(out, OVER_LEGS, !overLegs, false);
    put(out, OVER_BOOTS, !overBoots, false);
    put(out, OVER_SKIN_LAYER, !overSkinLayer, false);
    return out;
  }

  boolean get(Flag flag) {
    return switch (flag) {
      case CLOTH -> cloth;
      case OVER_HELMET -> overHelmet;
      case OVER_CHEST -> overChest;
      case OVER_LEGS -> overLegs;
      case FLIP_ARM -> flipArm;
    };
  }

  CosmeticSettings with(Flag flag, boolean on) {
    return new CosmeticSettings(
        flag == Flag.CLOTH ? on : cloth,
        flag == Flag.OVER_HELMET ? on : overHelmet,
        flag == Flag.OVER_CHEST ? on : overChest,
        flag == Flag.OVER_LEGS ? on : overLegs,
        overBoots,
        overSkinLayer,
        flag == Flag.FLIP_ARM ? on : flipArm,
        heightOffset);
  }

  CosmeticSettings withHeight(float offset) {
    return new CosmeticSettings(cloth, overHelmet, overChest, overLegs, overBoots, overSkinLayer, flipArm, offset);
  }

  private static void put(Map<String, Object> out, String key, boolean stored, boolean value) {
    if (stored) out.put(key, value);
    else out.remove(key);
  }

  /** Gson's {@code getAsBoolean}: a boolean, or a string spelling "true". */
  private static boolean bool(Object value) {
    return value instanceof Boolean on ? on : value instanceof String text && Boolean.parseBoolean(text);
  }

  private static float number(Object value) {
    if (value instanceof Number n) return n.floatValue();
    if (value instanceof String text)
      try {
        return Float.parseFloat(text);
      } catch (NumberFormatException ignored) {
      }
    return 0;
  }
}
