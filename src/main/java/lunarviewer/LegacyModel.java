package lunarviewer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.Locale;
import java.util.Set;

/**
 * A legacy (OBJ) cosmetic model from Lunar's {@code cosmetics/indexes/hats.json} or {@code bodywear.json}, read as
 * Lunar's {@code u.h.i} and {@code e.a.load} read it (the hat subclass {@code v.b.d.a} adds the height range). The
 * entry's key, lower-cased, is the model's name; every field is optional:
 * <ul>
 *   <li>{@code bodyPart}: HEAD for hats whatever it says ({@code v.b.d.a.wf}), else the field, else BODY;
 *   <li>{@code showWithArmor}: false when absent;
 *   <li>{@code heightOffsetRange}: the Height option's slider range, read only as a two-number array.
 * </ul>
 * Lunar's December 2026 assets dropped {@code name}, {@code bodyPart}, {@code cosmeticType} and
 * {@code transformations} from these files: each OBJ now carries its own placement (see {@link Placement#legacyOnBody}).
 *
 * @param hat whether it comes from {@code hats.json} (Lunar's HATS index type)
 * @param heightOffsetRange {min, max}, or null
 * @param modelHash the OBJ's content hash in the asset index
 */
record LegacyModel(String name, boolean hat, String bodyPart, boolean showWithArmor, float[] heightOffsetRange, String modelHash) {
  /** Lunar's body parts ({@code e.b}). */
  static final Set<String> BODY_PARTS = Set.of("HEAD", "BODY", "RIGHT_ARM", "LEFT_ARM", "RIGHT_LEG", "LEFT_LEG");

  /**
   * One index entry, or an exception naming the bad field (Lunar skips such an entry and logs it). {@code group} is the
   * index ("hats" or "bodywear"); {@code modelHash} is the OBJ's hash, or null when the asset index lacks it.
   */
  static LegacyModel parse(String group, String key, JsonElement value, String modelHash) {
    JsonObject json = JsonFields.object(value, group + "." + key);
    boolean hat = group.equals("hats");
    String part = JsonFields.string(json, "bodyPart", hat ? "HEAD" : "BODY");
    if (!BODY_PARTS.contains(part)) throw new IllegalArgumentException("unknown bodyPart \"" + part + "\"");
    return new LegacyModel(key.toLowerCase(Locale.ROOT), hat, hat ? "HEAD" : part,
        JsonFields.bool(json, "showWithArmor", false), range(json), modelHash);
  }

  /** The model's OBJ, as Lunar's {@code e.a} names it: {@code cosmetics/models/<group>/<name>/<name>.obj}. */
  static String objPath(String group, String name) {
    return "cosmetics/models/" + group + "/" + name + "/" + name + ".obj";
  }

  private static float[] range(JsonObject json) {
    JsonElement e = json.get("heightOffsetRange");
    if (e == null || !e.isJsonArray()) return null;
    JsonArray a = e.getAsJsonArray();
    return a.size() == 2 ? new float[] {a.get(0).getAsFloat(), a.get(1).getAsFloat()} : null;
  }

  boolean onHead() {
    return bodyPart.equals("HEAD");
  }
}
