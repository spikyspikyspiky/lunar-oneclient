package lunarviewer;

import com.google.gson.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;

final class Assets {
  static final Set<Integer> previewRequests = Collections.newSetFromMap(new ConcurrentHashMap<Integer, Boolean>());
  static final Map<Integer, Entry> catalog = new HashMap<>();
  static final Map<Integer, Texture> textures = new ConcurrentHashMap<>();
  static final Map<String, ObjMesh> meshes = new ConcurrentHashMap<>();
  static final Map<Integer, AnimatedCosmetic> animated = new ConcurrentHashMap<>();
  static final Map<Integer, Texture> emissive = new ConcurrentHashMap<>();
  static volatile AnimationPrograms programs;
  private static final Map<Integer, Long> retryAt = new ConcurrentHashMap<>();
  private static final Set<Integer> requested =
      Collections.newSetFromMap(new ConcurrentHashMap<Integer, Boolean>());
  static final ExecutorService io =
      Executors.newSingleThreadExecutor(
          r -> {
            Thread t = new Thread(r, "Lunar viewer assets");
            t.setDaemon(true);
            return t;
          });

  static final class Entry {
    final String category, hash, metadataHash, name, resource;
    final boolean gek;
    final JsonObject animation, legacy;

    Entry(JsonObject p) {
      category = p.get("category").getAsString();
      name = p.has("name") ? p.get("name").getAsString() : category;
      resource = p.get("resource").getAsString();
      gek = p.has("gek") && p.get("gek").getAsBoolean();
      hash = p.get("hash").getAsString();
      metadataHash = p.has("metadataHash") ? p.get("metadataHash").getAsString() : "";
      animation = p.has("animation") ? p.getAsJsonObject("animation") : null;
      legacy = p.has("legacy") ? p.getAsJsonObject("legacy") : null;
    }

    boolean supported() {
      return category.equals("cloak") || category.equals("dragon_wings") || legacy != null || gek;
    }

    String modelHash() {
      return legacy == null ? "" : legacy.get("modelHash").getAsString();
    }
  }

  static final class Texture {
    final ResourceLocation location;
    final SpriteAnimation animation;

    Texture(ResourceLocation location, SpriteAnimation animation) {
      this.location = location;
      this.animation = animation;
    }
  }

  static void loadCatalog() {
    try (Reader r =
        new InputStreamReader(
            Assets.class.getResourceAsStream("/assets/lunarviewer/catalog.json"), "UTF-8")) {
      AssetFiles.initialize(Minecraft.getMinecraft().mcDataDir);
      for (Map.Entry<String, JsonElement> e :
          new JsonParser().parse(r).getAsJsonObject().entrySet())
        catalog.put(Integer.parseInt(e.getKey()), new Entry(e.getValue().getAsJsonObject()));
      ImageIO.scanForPlugins();
      Badges.initialize();
    } catch (Exception e) {
      System.err.println("[Lunar viewer] Cosmetic catalog unavailable");
    }
  }

  private static byte[] download(String hash, int limit) throws IOException {
    return AssetFiles.read(hash, limit);
  }

  static void request(int id) {
    Entry e = catalog.get(id);
    if (e == null
        || !e.supported()
        || !e.hash.matches("[0-9a-f]{40}")
        || System.currentTimeMillis() < retryAt.getOrDefault(id, 0L)
        || !requested.add(id)) return;
    io.execute(
        () -> {
          try {
            if (!stillEquipped(id)) {
              requested.remove(id);
              return;
            }
            if (e.legacy != null && !meshes.containsKey(e.modelHash())) {
              meshes.put(
                  e.modelHash(),
                  ObjMesh.read(
                      new InputStreamReader(
                          new ByteArrayInputStream(download(e.modelHash(), 8 * 1024 * 1024)),
                          "UTF-8")));
            }
            AnimatedCosmetic model = null;
            String imageHash = e.hash, metaHash = e.metadataHash;
            JsonObject animation = e.animation;
            if (e.gek) {
              model = loadAnimated(e);
              JsonObject definition = model.definition;
              String texture = definition.get("texture").getAsString();
              imageHash = AssetFiles.hash(texture);
              metaHash = AssetFiles.exists(texture + ".mcmeta") ? AssetFiles.hash(texture + ".mcmeta") : "";
            }
            if (animation == null && !metaHash.isEmpty()) {
              try (Reader r =
                  new InputStreamReader(
                      new ByteArrayInputStream(download(metaHash, 256 * 1024)), "UTF-8")) {
                JsonObject meta = new JsonParser().parse(r).getAsJsonObject();
                animation = meta.has("animation") ? meta.getAsJsonObject("animation") : null;
              }
            }
            BufferedImage image =
                ImageIO.read(new ByteArrayInputStream(download(imageHash, 8 * 1024 * 1024)));
            if (image == null
                || image.getWidth() > 4096
                || image.getHeight() > 32768
                || (long) image.getWidth() * image.getHeight() > 16_000_000)
              throw new IOException("Invalid texture");
            int defaultHeight =
                e.category.equals("cloak")
                    ? image.getWidth() * 17 / 22
                    : model != null ? Math.max(1, image.getWidth() * model.model.textureHeight / model.model.textureWidth)
                    : animation == null ? image.getHeight() : image.getWidth();
            SpriteAnimation sprite =
                new SpriteAnimation(animation, image.getWidth(), image.getHeight(), defaultHeight);
            if (!stillEquipped(id)) {
              requested.remove(id);
              return;
            }
            final AnimatedCosmetic loadedModel = model;
            final BufferedImage glow;
            JsonElement emissiveSource = model == null ? null : model.definition.get("emissive_texture");
            if (emissiveSource != null && emissiveSource.isJsonPrimitive() && emissiveSource.getAsJsonPrimitive().isString()) {
              glow = ImageIO.read(new ByteArrayInputStream(AssetFiles.read(
                  AssetFiles.hash(model.definition.get("emissive_texture").getAsString()), 8 * 1024 * 1024)));
              if (glow == null || glow.getWidth() != image.getWidth() || glow.getHeight() != image.getHeight())
                throw new IOException("Invalid emissive texture");
            } else glow = emissiveSource != null && emissiveSource.isJsonPrimitive()
                && emissiveSource.getAsJsonPrimitive().isBoolean() && emissiveSource.getAsBoolean() ? image : null;
            Minecraft.getMinecraft()
                .addScheduledTask(
                    () -> {
                      if (!stillEquipped(id)) {
                        requested.remove(id);
                        return;
                      }
                      textures.put(
                          id,
                          new Texture(
                              Minecraft.getMinecraft()
                                  .getTextureManager()
                                  .getDynamicTextureLocation(
                                      "lunarviewer/" + id, new DynamicTexture(image)),
                              sprite));
                      if (loadedModel != null) animated.put(id, loadedModel);
                      if (glow != null) emissive.put(id, new Texture(Minecraft.getMinecraft()
                          .getTextureManager().getDynamicTextureLocation("lunarviewer/glow/" + id, new DynamicTexture(glow)), sprite));
                    });
          } catch (Exception failure) {
            retryAt.put(id, System.currentTimeMillis() + 60000);
            requested.remove(id);
            System.err.println(
                "[Lunar viewer] Asset "
                    + id
                    + " unavailable ("
                    + failure.getClass().getSimpleName()
                    + "); retry in 60 seconds");
          }
        });
  }

  static AnimatedCosmetic loadAnimated(Entry e) throws IOException {
    if (programs == null) programs = new AnimationPrograms(
        new String(AssetFiles.read(AssetFiles.hash("cosmetics/functions.molang"), 256 * 1024), "UTF-8"),
        new String(AssetFiles.read(AssetFiles.hash("cosmetics/constants.molang"), 256 * 1024), "UTF-8"));
    JsonObject definition = AssetFiles.json(e.resource);
    Map<String, GekModel> models = new LinkedHashMap<>();
    JsonElement modelResource = definition.get("model");
    if (modelResource.isJsonObject()) {
      for (Map.Entry<String, JsonElement> variant : modelResource.getAsJsonObject().entrySet())
        models.put(variant.getValue().getAsString(), GekModel.parse(AssetFiles.json(variant.getKey())));
    } else models.put("1", GekModel.parse(AssetFiles.json(modelResource.getAsString())));
    AnimatedCosmetic model = new AnimatedCosmetic(definition, models.values().iterator().next(),
        GekAnimation.parse(AssetFiles.json(definition.get("animation").getAsString())));
    for (Map.Entry<String, GekModel> variant : models.entrySet()) model.variants.put(Molang.compile(variant.getKey()), variant.getValue());
    return model;
  }

  private static boolean stillEquipped(int id) {
    if (previewRequests.contains(id)) return true;
    for (List<Equipped> list : Viewer.cosmetics.values())
      for (Equipped equipped : list) if (equipped.id == id) return true;
    return false;
  }

  /** Called on Minecraft's render thread so GPU textures do not accumulate across lobbies. */
  static void dropUnused() {
    MiniMe.retain(Viewer.cosmetics.keySet());
    Set<Integer> equipped = new HashSet<>(previewRequests);
    for (List<Equipped> list : Viewer.cosmetics.values())
      for (Equipped item : list) equipped.add(item.id);
    for (Map.Entry<Integer, Texture> e : textures.entrySet())
      if (!equipped.contains(e.getKey()) && textures.remove(e.getKey(), e.getValue())) {
        Minecraft.getMinecraft().getTextureManager().deleteTexture(e.getValue().location);
        requested.remove(e.getKey());
        animated.remove(e.getKey());
        Texture glow = emissive.remove(e.getKey());
        if (glow != null) Minecraft.getMinecraft().getTextureManager().deleteTexture(glow.location);
      }
    for (Integer id : equipped) request(id);
  }

  static Texture cape(UUID id) {
    List<Equipped> equipped = Viewer.cosmetics.get(id);
    if (equipped == null) return null;
    for (Equipped item : equipped) {
      Entry e = catalog.get(item.id);
      Texture t = textures.get(item.id);
      if (e != null && e.category.equals("cloak") && t != null) return t;
    }
    return null;
  }
}
