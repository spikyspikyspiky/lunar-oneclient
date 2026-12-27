package lunarviewer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

/**
 * Null-safe reads of the fields in Lunar's JSON (the launch API, the catalogs). A required field that is missing or of
 * the wrong type throws {@link Missing}, whose message names the field, so a format change on Lunar's side logs what
 * changed instead of a bare {@link NullPointerException}. Optional reads return the fallback instead.
 */
final class JsonFields {
  private JsonFields() {}

  /** A required field that is absent, null or of the wrong type. */
  static final class Missing extends IllegalArgumentException {
    Missing(String field, String expected) {
      super("missing " + expected + " field \"" + field + "\"");
    }
  }

  static JsonObject object(JsonElement element, String what) {
    if (element == null || !element.isJsonObject()) throw new Missing(what, "object");
    return element.getAsJsonObject();
  }

  static JsonObject object(JsonObject o, String field) {
    JsonElement e = o.get(field);
    if (e == null || !e.isJsonObject()) throw new Missing(field, "object");
    return e.getAsJsonObject();
  }

  static JsonArray array(JsonObject o, String field) {
    JsonElement e = o.get(field);
    if (e == null || !e.isJsonArray()) throw new Missing(field, "array");
    return e.getAsJsonArray();
  }

  static String string(JsonObject o, String field) {
    JsonPrimitive p = primitive(o, field);
    if (p == null) throw new Missing(field, "string");
    return p.getAsString();
  }

  static String string(JsonObject o, String field, String fallback) {
    JsonPrimitive p = primitive(o, field);
    return p == null ? fallback : p.getAsString();
  }

  static int integer(JsonObject o, String field) {
    JsonPrimitive p = primitive(o, field);
    if (p == null || !p.isNumber()) throw new Missing(field, "number");
    return p.getAsInt();
  }

  /** Gson's own boolean reading (a "true" string counts), as Lunar's {@code getAsBoolean} calls do. */
  static boolean bool(JsonObject o, String field, boolean fallback) {
    JsonPrimitive p = primitive(o, field);
    return p == null ? fallback : p.getAsBoolean();
  }

  private static JsonPrimitive primitive(JsonObject o, String field) {
    JsonElement e = o.get(field);
    return e != null && e.isJsonPrimitive() ? e.getAsJsonPrimitive() : null;
  }
}
