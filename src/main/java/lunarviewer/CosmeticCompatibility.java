package lunarviewer;

import com.google.gson.*;
import java.io.*;
import java.util.*;

/** Native compatibility presets are applied when changing an outfit, never during rendering. */
final class CosmeticCompatibility {
  private static final Map<String, JsonObject> presets = new HashMap<>();

  static {
    try (Reader reader =
        new InputStreamReader(
            CosmeticCompatibility.class.getResourceAsStream("/assets/lunarviewer/compat.json"),
            "UTF-8")) {
      for (JsonElement e :
          new JsonParser().parse(reader).getAsJsonObject().getAsJsonArray("presets")) {
        JsonObject p = e.getAsJsonObject();
        presets.put(p.get("name").getAsString(), p);
      }
    } catch (IOException failure) {
      throw new ExceptionInInitializerError(failure);
    }
  }

  static boolean conflicts(int a, int b) {
    Assets.Entry first = Assets.catalog.get(a), second = Assets.catalog.get(b);
    if (first == null || second == null) return false;
    if (first.category.equals(second.category) && !first.category.equals("pet")) return true;
    if (first.category.equals("backpack") && second.category.equals("cloak")
        || first.category.equals("cloak") && second.category.equals("backpack")) return true;
    return rejects(preset(a), b, second.category, new HashSet<>())
        || rejects(preset(b), a, first.category, new HashSet<>());
  }

  private static String preset(int id) {
    AnimatedCosmetic model = Assets.animated.get(id);
    return model != null && model.definition.has("compat")
        ? model.definition.get("compat").getAsString()
        : "allow_all";
  }

  static boolean rejects(String name, int id, String type, Set<String> seen) {
    if (!seen.add(name)) return false;
    JsonObject preset = presets.get(name);
    if (preset == null) return false;
    boolean rejected =
        preset.has("parent") && rejects(preset.get("parent").getAsString(), id, type, seen);
    if (matches(preset, "incompatible", id, type)) rejected = true;
    if (matches(preset, "compatible", id, type)) rejected = false;
    return rejected;
  }

  private static boolean matches(JsonObject preset, String key, int id, String type) {
    if (!preset.has(key)) return false;
    for (JsonElement e : preset.getAsJsonArray(key)) {
      String s = e.getAsString();
      if (s.equals("type:" + type) || s.equals("id:" + id)) return true;
    }
    return false;
  }
}
