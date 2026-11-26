package lunarviewer;

import com.google.gson.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;

final class Badges {
  static final class Logo {
    final int color, plus, badge;
    Logo(int color, int plus, int badge) { this.color = color; this.plus = plus; this.badge = badge; }
    int width() { return badge > 0 && catalog.containsKey(badge) ? 19 : 10; }
  }
  private static final Map<Integer, JsonObject> catalog = new HashMap<>();
  static final Map<Integer, Assets.Texture> textures = new ConcurrentHashMap<>();
  private static final Set<Integer> requested = Collections.newSetFromMap(new ConcurrentHashMap<Integer, Boolean>());
  private static final Map<Integer, Long> retry = new ConcurrentHashMap<>();

  static void initialize() throws IOException {
    try (Reader in = new InputStreamReader(Badges.class.getResourceAsStream("/assets/lunarviewer/badges.json"), "UTF-8")) {
      for (JsonElement e : new JsonParser().parse(in).getAsJsonArray()) {
        JsonObject b = e.getAsJsonObject(); catalog.put(b.get("id").getAsInt(), b);
      }
    }
  }
  static void request(int id) {
    JsonObject badge = catalog.get(id);
    if (badge == null || System.currentTimeMillis() < retry.getOrDefault(id, 0L) || !requested.add(id)) return;
    Assets.io.execute(() -> {
      try {
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(AssetFiles.read(badge.get("hash").getAsString(), 4 * 1024 * 1024)));
        if (image == null || image.getWidth() > 2048 || (long) image.getWidth() * image.getHeight() > 4_000_000) throw new IOException("Invalid badge texture");
        String metadata = badge.get("metadataHash").getAsString(); JsonObject animation = null;
        if (!metadata.isEmpty()) animation = new JsonParser().parse(new String(AssetFiles.read(metadata, 256 * 1024), "UTF-8")).getAsJsonObject().getAsJsonObject("animation");
        SpriteAnimation sprite = new SpriteAnimation(animation, image.getWidth(), image.getHeight(), image.getWidth());
        Minecraft.getMinecraft().addScheduledTask(() -> textures.put(id, new Assets.Texture(Minecraft.getMinecraft().getTextureManager()
            .getDynamicTextureLocation("lunarviewer/badge/" + id, new DynamicTexture(image)), sprite)));
      } catch (Exception failure) {
        requested.remove(id); retry.put(id, System.currentTimeMillis() + 60000);
        System.err.println("[Lunar viewer] Badge " + id + " unavailable: " + failure.getClass().getSimpleName());
      }
    });
  }
}
