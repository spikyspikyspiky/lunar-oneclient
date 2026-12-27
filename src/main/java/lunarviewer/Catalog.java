package lunarviewer;

import com.google.gson.*;
import java.util.*;
import net.minecraft.client.Minecraft;

/**
 * Builds the cosmetic, badge, spray and compatibility catalogs from Lunar's own files: the asset index
 * (see {@link AssetFiles#loadIndex}), then {@code cosmetics.json}, the legacy model indexes,
 * {@code badges.json}, {@code sprays.json} and {@code cosmetics/compat.json} from the CDN (cached). Only the index and
 * {@code cosmetics.json} are required; a failure in another part costs only that part.
 * It loads in the background from the first tick. Until it's ready, catalog lookups find nothing:
 * equipped cosmetics, badges and emotes load once it is, and the Locker shows {@link #status}.
 */
final class Catalog {
  private static volatile boolean ready, loading;
  private static volatile long retryAt;
  private static volatile String status = "Loading the cosmetic catalog...";

  /** Client thread, every tick: starts the load, and retries a failed one after a minute. */
  static void tick() {
    if (ready || loading || System.currentTimeMillis() < retryAt) return;
    loading = true;
    Assets.io.execute(Catalog::load);
  }

  static boolean ready() {
    return ready;
  }

  /** A short line for the Locker and F3 while the catalog isn't ready; null once it is. */
  static String status() {
    return ready ? null : status;
  }

  /** Bumped by {@link #reset}: a load that started before it doesn't install what it built. */
  private static volatile int generation;

  /**
   * The mod was switched off ({@link Viewer#switchTo}): the catalog goes, and the next tick after it's switched on
   * loads it again, as a fresh launch does.
   */
  static void reset() {
    generation++;
    ready = false;
    retryAt = 0;
    status = "Loading the cosmetic catalog...";
    Assets.catalog = Map.of();
  }

  private static void load() {
    int started = generation;
    try {
      int legacy = build(Viewer.backend.installationId());
      if (started != generation || !Viewer.on) {
        Assets.catalog = Map.of();
        return;
      }
      ready = true;
      Viewer.LOG.info("Lunar cosmetic catalog ready: {} cosmetics, {} legacy models", Assets.catalog.size(), legacy);
      Minecraft.getInstance().executeTask(Catalog::onReady);
    } catch (Exception e) {
      status = "Couldn't load the cosmetic catalog: " + Backend.describe(e);
      retryAt = System.currentTimeMillis() + 60000;
      Viewer.LOG.warn("Lunar cosmetic catalog unavailable; retry in 60 seconds: {}", Backend.describe(e));
    } finally {
      loading = false;
    }
  }

  /**
   * Loads the index and every catalog (no Minecraft needed) and returns the number of legacy models. The cosmetics are
   * required; each other part only loses its own feature when Lunar changes or breaks it.
   */
  static int build(String installationId) throws Exception {
    AssetFiles.loadIndex(installationId);
    Map<String, LegacyModel> legacy = new HashMap<>();
    optional("cosmetics/indexes/hats.json", () -> {
      JsonObject hats = AssetFiles.json("cosmetics/indexes/hats.json");
      CosmeticCompatibility.loadHats(hats);
      legacy.putAll(legacyModels("hats", hats));
    });
    optional("cosmetics/indexes/bodywear.json",
        () -> legacy.putAll(legacyModels("bodywear", AssetFiles.json("cosmetics/indexes/bodywear.json"))));
    Assets.catalog = cosmetics(AssetFiles.array("cosmetics.json"), legacy);
    optional("badges.json", () -> Badges.load(AssetFiles.array("badges.json")));
    optional("sprays.json", () -> LunarSprays.load(AssetFiles.array("sprays.json")));
    optional("cosmetics/compat.json", () -> CosmeticCompatibility.load(AssetFiles.json("cosmetics/compat.json")));
    return legacy.size();
  }

  private interface Part {
    void load() throws Exception;
  }

  /** Loads one optional part of the catalog; a failure is logged with the file's name and the rest goes on. */
  private static void optional(String file, Part part) {
    try {
      part.load();
    } catch (Exception e) {
      Viewer.LOG.warn("Skipped Lunar's {}: {}", file, Backend.describe(e));
    }
  }

  /** Requests what was waiting for the catalog. Equipped cosmetics are re-requested every second anyway. */
  private static void onReady() {
    for (Badges.Logo logo : Viewer.logos.values()) Badges.request(logo.badge());
    if (Minecraft.getInstance().world != null) LunarEmotes.initialize();
  }

  /**
   * Legacy (OBJ) models from {@code cosmetics/indexes/<group>.json}, keyed by their lower-cased name (a catalog item's
   * {@code indexType}). As in Lunar, an entry that can't be read is skipped and logged; one whose OBJ isn't in the
   * asset index is left out too, since nothing could draw it.
   */
  static Map<String, LegacyModel> legacyModels(String group, JsonObject definitions) {
    Map<String, LegacyModel> result = new HashMap<>();
    Skipped skipped = new Skipped(group + ".json");
    for (Map.Entry<String, JsonElement> e : definitions.entrySet()) {
      try {
        String name = e.getKey().toLowerCase(Locale.ROOT);
        String model = AssetFiles.find(LegacyModel.objPath(group, name));
        if (model != null) result.put(name, LegacyModel.parse(group, e.getKey(), e.getValue(), model));
      } catch (RuntimeException malformed) {
        skipped.add(e.getKey(), malformed);
      }
    }
    skipped.log(definitions.size());
    return result;
  }

  /** Catalog entries by cosmetic ID from {@code cosmetics.json}. A malformed entry is skipped and logged. */
  static Map<Integer, Assets.Entry> cosmetics(JsonArray items, Map<String, LegacyModel> legacy) {
    Map<Integer, Assets.Entry> result = new HashMap<>();
    Skipped skipped = new Skipped("cosmetics.json");
    int index = 0;
    for (JsonElement item : items) {
      String where = "#" + index++;
      try {
        JsonObject json = JsonFields.object(item, where);
        if (json.has("id") && json.get("id").isJsonPrimitive()) where = "id " + json.get("id").getAsString();
        result.put(JsonFields.integer(json, "id"), new Assets.Entry(json, legacy));
      } catch (RuntimeException malformed) {
        skipped.add(where, malformed);
      }
    }
    skipped.log(items.size());
    if (result.isEmpty() && !items.isEmpty()) throw new IllegalStateException("No readable entry in cosmetics.json: " + skipped.first);
    return Collections.unmodifiableMap(result);
  }

  /** Entries skipped from one file, logged once as a count and the first reason (a format change hits them all). */
  private static final class Skipped {
    private final String file;
    private int count;
    private String first;

    Skipped(String file) {
      this.file = file;
    }

    void add(String entry, RuntimeException why) {
      if (count++ == 0) first = entry + ": " + Backend.describe(why);
    }

    void log(int total) {
      if (count > 0) Viewer.LOG.warn("Skipped {} of {} entries in Lunar's {} (first: {})", count, total, file, first);
    }
  }
}
