package lunarviewer;

import com.google.gson.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.texture.DynamicTexture;
import net.minecraft.resource.Identifier;

final class Assets {
  static final Set<Integer> previewRequests = Collections.newSetFromMap(new ConcurrentHashMap<Integer, Boolean>());
  /** Cosmetics by ID; empty until {@link Catalog} has loaded, then replaced whole. */
  static volatile Map<Integer, Entry> catalog = Map.of();
  static final Map<Integer, Texture> textures = new ConcurrentHashMap<>();
  static final Map<String, ObjMesh> meshes = new ConcurrentHashMap<>();
  static final Map<Integer, AnimatedCosmetic> animated = new ConcurrentHashMap<>();
  static final Map<Integer, Texture> emissive = new ConcurrentHashMap<>();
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

  /**
   * Binds {@code id} on the active unit now; every cosmetic draw binds through this, never TextureManager.bind alone.
   * While Argentum (1.1.1 and later) captures an entity for instancing, TextureManager.bind only records the texture
   * and binds it at the next {@code GlStateManager.callList}. Our buffer, client-array and immediate draws call no
   * list, so they drew with the previous texture, and the pending bind landed on whatever called the next list (a skin
   * layer). The TextureManager still loads the texture; binding its id through GlStateManager also drops the pending
   * bind (Argentum's hook), and is a cache hit when the TextureManager already bound it.
   */
  static void bind(Identifier id) {
    net.minecraft.client.render.texture.TextureManager manager = Minecraft.getInstance().getTextureManager();
    manager.bind(id);
    net.minecraft.client.render.texture.Texture texture = manager.get(id);
    if (texture == null) return;
    if (GlAudit.on() && GlCache.found() && GlCache.boundTexture(GlCache.activeUnit()) != texture.getGlId())
      GlAudit.report("texture bind", "deferred by another mod", "TextureManager.bind left it unbound (Argentum's entity capture); bound directly");
    net.minecraft.client.render.platform.GlStateManager.bindTexture(texture.getGlId());
  }

  /**
   * Lunar's Scalable filter: a cosmetic is scalable when its GEK definition has a cosmetic option with id "Size"
   * (index5.js; the catalog's own {@code scalable} flag isn't used). Non-GEK cosmetics have no definition, so never.
   * The definition is read once in the background; null until then.
   */
  static Boolean sizeOption(Entry entry) {
    if (!entry.gek) return false;
    Boolean known = entry.sized;
    if (known == null && sizeLookups.add(entry.resource))
      io.execute(() -> {
        try {
          entry.sized = hasSizeOption(AssetFiles.json(entry.resource));
        } catch (IOException | RuntimeException unreadable) {
          entry.sized = false;
        }
      });
    return known;
  }

  private static final Set<String> sizeLookups = ConcurrentHashMap.newKeySet();

  static boolean hasSizeOption(JsonObject definition) {
    if (!definition.has("cosmetic_options") || !definition.get("cosmetic_options").isJsonArray()) return false;
    for (JsonElement option : definition.getAsJsonArray("cosmetic_options"))
      if (option.isJsonObject() && option.getAsJsonObject().has("id")
          && option.getAsJsonObject().get("id").getAsString().equals("Size")) return true;
    return false;
  }

  /** One {@code cosmetics.json} entry, with its hashes resolved through the asset index. */
  static final class Entry {
    final String category, name, resource;
    /** The legacy model's index type ("bunnyhat"), which also names its {@code hats.json} config; null if none. */
    final String indexType;
    /** Content hashes from the asset index; {@code hash} is null and {@code metadataHash} empty when absent. */
    final String hash, metadataHash;
    final boolean gek;
    /** Lunar's filter data from {@code cosmetics.json}: colour and tag names, and the Animated type. */
    final List<String> colors, tags;
    final boolean animated;
    /** A held-item cosmetic's material ("DIAMOND", "NETHERITE", ...), "" for other cosmetics. */
    final String itemMaterial;
    /** Whether the GEK definition offers a Size option (Lunar's Scalable filter); null until read. See {@link #sizeOption}. */
    volatile Boolean sized;
    /** The legacy OBJ model (see {@link Catalog#legacyModels}), or null. */
    final LegacyModel legacy;

    /**
     * {@code legacy} maps a legacy model's lower-cased name to it (shared by its variants); Lunar looks an item's
     * {@code indexType} up lower-cased too ({@code u.h.i}). {@code category} and {@code resource} are required.
     */
    Entry(JsonObject p, Map<String, LegacyModel> legacy) {
      category = JsonFields.string(p, "category");
      name = JsonFields.string(p, "name", category);
      resource = JsonFields.string(p, "resource");
      indexType = JsonFields.string(p, "indexType", null);
      gek = JsonFields.bool(p, "geckolibCosmetic", false);
      colors = strings(p, "colors");
      tags = strings(p, "tags");
      animated = JsonFields.bool(p, "animated", false);
      itemMaterial = JsonFields.string(p, "item_material", "");
      hash = AssetFiles.find(resource);
      metadataHash = Objects.requireNonNullElse(AssetFiles.find(resource + ".mcmeta"), "");
      this.legacy = gek || indexType == null ? null : legacy.get(indexType.toLowerCase(Locale.ROOT));
    }

    private static List<String> strings(JsonObject p, String key) {
      if (!p.has(key) || !p.get(key).isJsonArray()) return List.of();
      List<String> result = new ArrayList<>();
      p.getAsJsonArray(key).forEach(e -> {
        if (e.isJsonPrimitive()) result.add(e.getAsString());
      });
      return List.copyOf(result);
    }

    boolean supported() {
      return category.equals("cloak") || category.equals("dragon_wings") || legacy != null || gek;
    }

    /** Non-GEK dragon wings, which Lunar 1.8 draws through its {@code legacy_dragon_wings} GEK model. */
    boolean classicWings() {
      return !gek && category.equals("dragon_wings");
    }

    /** Whether this draws as a GEK model: its own, or classic wings' {@link #LEGACY_WINGS}. */
    boolean animated() {
      return gek || classicWings();
    }

    String modelHash() {
      return legacy == null ? "" : legacy.modelHash();
    }
  }

  /**
   * A cosmetic texture. An animated sheet (more than one row) is also uploaded as one texture per frame, as Lunar's
   * animated textures are ({@code e.i.a}), so a face never samples the next frame's pixels at its edge.
   */
  static final class Texture {
    final Identifier location;
    final SpriteAnimation animation;
    private final Identifier[] frames;

    Texture(Identifier location, SpriteAnimation animation) {
      this(location, animation, null);
    }

    private Texture(Identifier location, SpriteAnimation animation, Identifier[] frames) {
      this.location = location;
      this.animation = animation;
      this.frames = frames;
    }

    /** Registers {@code image} as {@code name}, and each of its frames when it has more than one. Render thread. */
    static Texture register(String name, BufferedImage image, SpriteAnimation animation) {
      net.minecraft.client.render.texture.TextureManager manager = Minecraft.getInstance().getTextureManager();
      Identifier sheet = manager.register(name, new DynamicTexture(image));
      if (animation.rows <= 1) return new Texture(sheet, animation);
      Identifier[] frames = new Identifier[animation.rows];
      int height = image.getHeight() / animation.rows;
      for (int i = 0; i < frames.length; i++)
        frames[i] = manager.register(name + "/frame" + i, new DynamicTexture(image.getSubimage(0, i * height, image.getWidth(), height)));
      return new Texture(sheet, animation, frames);
    }

    /** The texture to bind for this draw: the frame Lunar's clock shows now ({@link SpriteAnimation#step}). */
    Identifier step() {
      int frame = animation.step();
      return frames == null ? location : frames[frame];
    }

    /** Runs {@code draw} with this texture's current frame bound. */
    void withFrame(Runnable draw) {
      bind(step());
      draw.run();
    }

    void close() {
      Minecraft.getInstance().getTextureManager().close(location);
      if (frames != null) for (Identifier frame : frames) Minecraft.getInstance().getTextureManager().close(frame);
    }
  }

  static void request(int id) {
    Entry e = catalog.get(id);
    if (e == null
        || !e.supported()
        || e.hash == null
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
                          new ByteArrayInputStream(AssetFiles.read(e.modelHash(), 8 * 1024 * 1024)),
                          "UTF-8")));
            }
            AnimatedCosmetic model = null;
            String imageHash = e.hash, metaHash = e.metadataHash;
            JsonObject animation = null;
            if (e.animated()) {
              model = loadAnimated(e);
              JsonObject definition = model.definition;
              String texture = definition.get("texture").getAsString();
              imageHash = AssetFiles.hash(texture);
              metaHash = AssetFiles.exists(texture + ".mcmeta") ? AssetFiles.hash(texture + ".mcmeta") : "";
            }
            if (!metaHash.isEmpty()) {
              try (Reader r =
                  new InputStreamReader(
                      new ByteArrayInputStream(AssetFiles.read(metaHash, 256 * 1024)), "UTF-8")) {
                JsonObject meta = new JsonParser().parse(r).getAsJsonObject();
                animation = meta.has("animation") ? meta.getAsJsonObject("animation") : null;
              }
            }
            BufferedImage image =
                ImageIO.read(new ByteArrayInputStream(AssetFiles.read(imageHash, 8 * 1024 * 1024)));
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
            Minecraft.getInstance()
                .executeTask(
                    () -> {
                      if (!stillEquipped(id)) {
                        requested.remove(id);
                        return;
                      }
                      textures.put(id, Texture.register("lunarviewer/" + id, image, sprite));
                      if (loadedModel != null) animated.put(id, loadedModel);
                      if (glow != null) emissive.put(id, Texture.register("lunarviewer/glow/" + id, glow, sprite));
                    });
          } catch (Exception failure) {
            retryAt.put(id, System.currentTimeMillis() + 60000);
            requested.remove(id);
            Viewer.LOG.warn(
                "Asset "
                    + id
                    + " unavailable ("
                    + failure.getClass().getSimpleName()
                    + "); retry in 60 seconds");
          }
        });
  }

  /**
   * Lunar's GEK model for classic wings ({@code u.h.e.c.a.a.i}): its definition with the wing item's texture in place
   * of its own.
   */
  static final String LEGACY_WINGS = "lunar-jit:cosmetics/models/gek/wings/legacy_dragon_wings/legacy_dragon_wings.gek.json";

  static AnimatedCosmetic loadAnimated(Entry e) throws IOException {
    JsonObject definition;
    if (e.classicWings()) {
      definition = AssetFiles.json(LEGACY_WINGS);
      definition.addProperty("texture", e.resource);
    } else definition = AssetFiles.json(e.resource);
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

  /**
   * The mod was switched off ({@link Viewer#switchTo}; client thread): every texture is deleted and every loaded model,
   * mesh and lookup forgotten. Loads still in flight find nothing equipped and drop what they read.
   */
  static void release() {
    previewRequests.clear();
    for (Texture t : textures.values()) t.close();
    for (Texture t : emissive.values()) t.close();
    textures.clear();
    emissive.clear();
    animated.clear();
    meshes.clear();
    requested.clear();
    retryAt.clear();
    sizeLookups.clear();
    MiniMe.retain(Set.of());
  }

  /** Called on Minecraft's render thread so GPU textures do not accumulate across lobbies. */
  static void dropUnused() {
    MiniMe.retain(Viewer.cosmetics.keySet());
    Set<Integer> equipped = new HashSet<>(previewRequests);
    for (List<Equipped> list : Viewer.cosmetics.values())
      for (Equipped item : list) equipped.add(item.id);
    for (Map.Entry<Integer, Texture> e : textures.entrySet())
      if (!equipped.contains(e.getKey()) && textures.remove(e.getKey(), e.getValue())) {
        e.getValue().close();
        requested.remove(e.getKey());
        animated.remove(e.getKey());
        Texture glow = emissive.remove(e.getKey());
        if (glow != null) glow.close();
      }
    for (Integer id : equipped) request(id);
  }

  static Texture cape(UUID id) {
    List<Equipped> equipped = Viewer.visible(id);
    if (equipped == null) return null;
    for (Equipped item : equipped) {
      Entry e = catalog.get(item.id);
      Texture t = textures.get(item.id);
      if (e != null && e.category.equals("cloak") && t != null) return t;
    }
    return null;
  }
}
