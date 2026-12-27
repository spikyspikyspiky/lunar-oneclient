package lunarviewer;

import com.google.gson.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.texture.DynamicTexture;

final class Badges {
  /**
   * A Lunar player's logo colour, Lunar+ colour (0 without Lunar+), badge ID and whether their nametag logo shows
   * even with your Nametag Icon/Badge switches off (Lunar's {@code logoAlwaysShow}).
   */
  record Logo(int color, int plus, int badge, boolean alwaysShow) {}
  /** Badges by ID; empty until {@link Catalog} has loaded. */
  private static volatile Map<Integer, JsonObject> catalog = Map.of();
  static final Map<Integer, Assets.Texture> textures = new ConcurrentHashMap<>();
  private static final Set<Integer> requested = Collections.newSetFromMap(new ConcurrentHashMap<Integer, Boolean>());
  private static final Map<Integer, Long> retry = new ConcurrentHashMap<>();

  /** Installs the badge catalog from {@code badges.json}. */
  static void load(JsonArray badges) {
    Map<Integer, JsonObject> loaded = new HashMap<>();
    for (JsonElement e : badges) {
      // A badge without an id or a name can't be shown; skip it rather than lose them all.
      if (!e.isJsonObject()) continue;
      JsonObject b = e.getAsJsonObject();
      try {
        JsonFields.string(b, "name");
        loaded.put(JsonFields.integer(b, "id"), b);
      } catch (JsonFields.Missing missing) {
        Viewer.LOG.warn("Skipped a badge in Lunar's badges.json: {}", missing.getMessage());
      }
    }
    catalog = loaded;
  }

  /** Badge names by ID, for the Locker. */
  static Map<Integer, String> names() {
    Map<Integer, String> names = new LinkedHashMap<>();
    catalog.forEach((id, badge) -> names.put(id, badge.get("name").getAsString()));
    return names;
  }
  /** A badge's description ("" if none), which Lunar's badge search also matches. */
  static String description(int id) {
    JsonObject badge = catalog.get(id);
    return badge == null || !badge.has("description") || badge.get("description").isJsonNull() ? "" : badge.get("description").getAsString();
  }

  /** The mod was switched off ({@link Viewer#switchTo}; client thread): badge textures and the badge catalog go. */
  static void release() {
    for (Assets.Texture t : textures.values()) t.close();
    textures.clear();
    requested.clear();
    retry.clear();
    catalog = Map.of();
  }

  static void request(int id) {
    JsonObject badge = catalog.get(id);
    if (badge == null || System.currentTimeMillis() < retry.getOrDefault(id, 0L) || !requested.add(id)) return;
    Assets.io.execute(() -> {
      try {
        String resource = badge.get("resource").getAsString();
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(AssetFiles.read(AssetFiles.hash(resource), 4 * 1024 * 1024)));
        if (image == null || image.getWidth() > 2048 || (long) image.getWidth() * image.getHeight() > 4_000_000) throw new IOException("Invalid badge texture");
        String metadata = AssetFiles.find(resource + ".mcmeta"); JsonObject animation = null;
        if (metadata != null) animation = new JsonParser().parse(new String(AssetFiles.read(metadata, 256 * 1024), "UTF-8")).getAsJsonObject().getAsJsonObject("animation");
        SpriteAnimation sprite = new SpriteAnimation(animation, image.getWidth(), image.getHeight(), image.getWidth());
        Minecraft.getInstance().executeTask(() -> {
          if (Viewer.on) textures.put(id, new Assets.Texture(Minecraft.getInstance().getTextureManager()
              .register("lunarviewer/badge/" + id, new DynamicTexture(image)), sprite));
        });
      } catch (Exception failure) {
        requested.remove(id); retry.put(id, System.currentTimeMillis() + 60000);
        Viewer.LOG.warn("Badge " + id + " unavailable: " + failure.getClass().getSimpleName());
      }
    });
  }
}
