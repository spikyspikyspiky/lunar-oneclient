package lunarviewer;

import com.google.gson.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.model.PlayerModelPart;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.texture.DynamicTexture;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.ItemStack;
import net.minecraft.resource.Identifier;
import org.lwjgl.opengl.GL11;

/**
 * Lunar emote playback and isolated Locker previews. Public asset fetches run off-thread; GL work stays on render
 * thread.
 */
final class LunarEmotes {
  static final class Definition {
    final int id, duration;
    final String name, morph, author;
    /** A particle scheme Lunar spawns at the player every tick of the emote ({@code r.a.a.d.a.c}, {@code f.k}). */
    final String particleEffect;
    // renderBodywear isn't read: Lunar checks it only from Minecraft 1.12 on.
    final boolean rendersCloak, rendersWings;
    final boolean looping, stopOnMove;
    final Map<String, Double> meshes = new LinkedHashMap<>();

    Definition(JsonObject j) {
      id = j.get("id").getAsInt();
      name = j.get("name").getAsString();
      morph = j.has("morph") ? j.get("morph").getAsString() : null;
      particleEffect = j.has("particleEffect") ? j.get("particleEffect").getAsString() : null;
      author = j.has("author") ? j.get("author").getAsString() : "";
      rendersCloak = !j.has("renderCloak") || j.get("renderCloak").getAsBoolean();
      rendersWings = !j.has("renderWings") || j.get("renderWings").getAsBoolean();
      duration = j.get("duration").getAsInt();
      looping = j.get("looping").getAsBoolean();
      stopOnMove = j.has("stopOnMove") && j.get("stopOnMove").getAsBoolean();
      if (duration <= 0) throw new IllegalArgumentException("Invalid emote duration");
      if (j.has("meshes"))
        for (JsonElement e : j.getAsJsonArray("meshes")) {
          JsonObject m = e.getAsJsonObject();
          meshes.put(m.get("name").getAsString(), m.get("show_at").getAsDouble());
        }
    }
  }

  /**
   * The first lines of Lunar's emote card "?" tooltip ({@code v/c/a.provide}): "Loops: Yes", "Duration: 2.3s" (ticks
   * to seconds, rounded to hundredths) and "Animator: McHorse"; empty until the emote list has loaded.
   */
  static List<String> cardInfo(int id) {
    initialize();
    Data loaded = data;
    Definition def = loaded == null ? null : loaded.definitions.get(id);
    if (def == null) return List.of();
    return List.of("Loops: " + (def.looping ? "Yes" : "No"), "Duration: " + seconds(def.duration) + "s", "Animator: " + def.author);
  }

  /** The emote's animator ("" if unknown), which Lunar's emote search also matches. */
  static String author(int id) {
    initialize();
    Data loaded = data;
    Definition def = loaded == null ? null : loaded.definitions.get(id);
    return def == null || def.author == null ? "" : def.author;
  }

  /** Lunar's duration text: ticks as seconds rounded to hundredths, printed as a float ("2.3", "5.05", "2.0"). */
  static String seconds(int ticks) {
    return String.valueOf(Math.round(ticks * 50L / 1000f * 100f) / 100f);
  }

  static final class Playing {
    final int id, metadata;
    Playing previous;
    final EmoteEffects.State effects = new EmoteEffects.State();
    long start;
    double x, y, z;
    boolean positioned;

    Playing(int id, int metadata, long start) {
      this.id = id;
      this.metadata = metadata;
      this.start = start;
    }
  }

  private static final Map<Integer, Playing> previews = new HashMap<>();
  private static final Map<UUID, Playing> playing = new ConcurrentHashMap<>();
  private static final Map<UUID, Map<String, double[]>> lastBones = new ConcurrentHashMap<>();
  private static final Map<UUID, Map<String, double[]>> lastSkin = new ConcurrentHashMap<>();
  private static final Set<UUID> rendered =
      Collections.newSetFromMap(new ConcurrentHashMap<UUID, Boolean>());
  private static final ExecutorService worker =
      Executors.newSingleThreadExecutor(
          r -> {
            Thread t = new Thread(r, "Lunar viewer emotes");
            t.setDaemon(true);
            return t;
          });
  private static final Map<String, Identifier> textures = new ConcurrentHashMap<>();
  /** Frame clocks of animated prop textures; Lunar steps them once a tick (r.a.a.f.a.a.b.f.bIl). */
  private static final Map<String, SpriteAnimation> animations = new ConcurrentHashMap<>();
  private static final Set<String> requested =
      Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
  private static volatile Data data;
  private static volatile EmoteEffects effects;
  private static volatile boolean loading;
  private static volatile long retryAfter;
  private static volatile long ticks;
  private static UUID cancelledLocal;
  private static final java.util.concurrent.atomic.AtomicLong epoch = new java.util.concurrent.atomic.AtomicLong();

  private static final class Data {
    final Map<Integer, Definition> definitions = new LinkedHashMap<>();
    final Map<String, BobjAnimation.Action> actions = new LinkedHashMap<>();
    final Map<String, BobjModel> models = new LinkedHashMap<>(), props = new LinkedHashMap<>();
    final Map<String, String> textureResources = new LinkedHashMap<>();
    /** Textures a mesh marks {@code animated_texture}: Lunar registers them as animated (r.a.a.d.a.c.bHL). */
    final Set<String> animatedResources = new HashSet<>();
  }

  /** Lunar's "popups.emotesDisabled" and "popups.emoteFailure" texts. */
  static final String EMOTES_DISABLED = "Emotes currently not shown.", EMOTE_FAILURE = "Can not emote in current state!";

  /**
   * The metadata Lunar's client picks when you play an emote: coin flip lands on heads (1) or tails (2) and rock
   * paper scissors on rock (1), paper (2) or scissors (3), at random; every other emote sends 0.
   */
  static int metadata(int id) {
    Data loaded = data;
    Definition def = loaded == null ? null : loaded.definitions.get(id);
    if (def == null) return 0;
    return switch (def.name) {
      case "coin_flip" -> java.util.concurrent.ThreadLocalRandom.current().nextInt(2) + 1;
      case "rock_paper_scissors" -> java.util.concurrent.ThreadLocalRandom.current().nextInt(3) + 1;
      default -> 0;
    };
  }

  /**
   * A {@code UseEmotePush} (and your own accepted emote, shaped the same way), as Lunar's push handler and
   * {@code u.h.l.a(player, ...)} treat it. With Emotes off nothing plays, and your own push says so with an
   * "Enable emotes" action. A player who is sneaking or riding doesn't emote (you get "Can not emote in current
   * state!"); swimming doesn't count on 1.8. The soundtrack plays for as long as the emote does. Whatever the push
   * carries, the player's current emote and its sound end first ({@code u.h.l.L}), so an unknown emote id (Lunar's
   * {@code gr(id)} is null) or a refused one just stops them.
   */
  static void use(Proto event) throws IOException {
    UUID uuid = event.msg(1).uuid();
    int id = (int) event.num(2);
    String soundtrack = event.text(4);
    Data loaded = data;
    boolean known = id > 0 && (loaded == null || loaded.definitions.containsKey(id));
    Playing next = new Playing(id, (int) event.num(3), ticks);
    Minecraft mc = Minecraft.getInstance(); Object world = mc.world; long current = epoch.get();
    mc.executeTask(() -> {
      if (world == null || world != mc.world || current != epoch.get()) return;
      if (uuid.equals(cancelledLocal)) return;
      boolean self = mc.player != null && uuid.equals(mc.player.getUuid());
      if (!LunarConfig.showEmotes) {
        if (self) Toasts.error(EMOTES_DISABLED, "Enable emotes", () -> { LunarConfig.showEmotes = true; LunarConfig.INSTANCE.save(); });
        return;
      }
      PlayerEntity player = mc.world.getPlayer(uuid);
      if (player == null) return;
      if (!known || refuses(player)) {
        removePlayback(uuid);
        if (known && self) Toasts.show(EMOTE_FAILURE, false);
        return;
      }
      next.previous = playing.put(uuid, next);
      if (next.previous != null) EmoteEffects.stop(next.previous.effects);
      if (self) EmoteCamera.started(next.previous != null);
      LunarAudio.playEmote(uuid, soundtrack);
      initialize();
    });
  }

  static void stop(Proto event) throws IOException {
    UUID uuid = event.msg(1).uuid();
    Minecraft mc = Minecraft.getInstance(); Object world = mc.world; long current = epoch.get();
    mc.executeTask(() -> {
      if (world != mc.world || current != epoch.get()) return;
      removePlayback(uuid);
      // Lunar only removes the emote here; your own stop isn't echoed back with StopEmote.
      if (mc.player != null && uuid.equals(mc.player.getUuid())) Locker.forgetEmote();
    });
  }

  static void clear() {
    long current = epoch.incrementAndGet();
    Minecraft.getInstance().executeTask(() -> { if (epoch.get() == current) EmoteEffects.clearDetached(); });
    Minecraft mc = Minecraft.getInstance();
    if (mc.player != null && playing.containsKey(mc.player.getUuid())) EmoteCamera.stopped();
    playing.clear();
    lastBones.clear();
    lastSkin.clear();
    rendered.clear();
    cancelledLocal = null;
  }

  /** A fresh explicit play request re-enables self pushes after a local cancellation. */
  static void allowLocalPlayback() { cancelledLocal = null; }

  static void cancelLocal(UUID uuid) {
    cancelledLocal = uuid;
    removePlayback(uuid);
  }

  /** Ends another player's emote here only (their swing); the server isn't told, as in Lunar. */
  static void interrupt(UUID uuid) {
    if (playing.containsKey(uuid)) removePlayback(uuid);
  }

  private static void removePlayback(UUID uuid) {
    Playing old = playing.remove(uuid);
    Minecraft mc = Minecraft.getInstance();
    if (old != null && !old.effects.preview && mc.player != null && uuid.equals(mc.player.getUuid())) EmoteCamera.stopped();
    if (old != null) { EmoteEffects.stop(old.effects); old.previous = null; }
    lastBones.remove(uuid);
    lastSkin.remove(uuid);
    rendered.remove(uuid);
    if (old == null || !old.effects.preview) LunarAudio.stop(uuid);
  }

  static void tick() {
    rendered.clear();
    for (SpriteAnimation animation : animations.values()) animation.step();
    // Lunar's emote clock runs in the entity tick, which a singleplayer pause stops.
    if (Minecraft.getInstance().isPaused()) return;
    ticks++;
    Minecraft mc = Minecraft.getInstance();
    EmoteEffects.tickDetached();
    Data d = data;
    if (d == null) {
      if (!playing.isEmpty()) initialize();
      for (Map.Entry<UUID, Playing> entry : playing.entrySet())
        if (ticks - entry.getValue().start > 1200) removePlayback(entry.getKey());
      return;
    }
    for (Map.Entry<UUID, Playing> e : playing.entrySet()) {
      Playing p = e.getValue();
      Definition def = d.definitions.get(p.id);
      PlayerEntity player = mc.world == null ? null : mc.world.getPlayer(e.getKey());
      boolean interrupted = false;
      if (player != null && def != null) {
        interrupted = player.removed || p.positioned && interrupts(def, player.isRiding(), player.isSneaking(),
            player.hasItemInUse(), player.x - p.x, player.y - p.y, player.z - p.z);
        p.x = player.x; p.y = player.y; p.z = player.z; p.positioned = true;
      }
      if (interrupted && mc.player != null && e.getKey().equals(mc.player.getUuid())) Locker.stopEmote();
      else if (def == null || interrupted || !def.looping && ticks - p.start >= def.duration) removePlayback(e.getKey());
    }
  }

  /**
   * Lunar's {@code avoidEmote}: no emote while sneaking or riding ("Can not emote in current state!"). Its swimming
   * and elytra checks are always false on 1.8, so emotes work in water.
   */
  static boolean refuses(PlayerEntity player) {
    return player.isSneaking() || player.isRiding();
  }

  /**
   * Lunar's EmoteController.updateClient stop rules, checked once per tick with the movement since the last
   * tick: sneaking or using an item, or moving more than 0.015 (|dx + dy + dz|, as Lunar sums it) during a
   * stop-on-move emote or while riding. Jumping and attacking don't stop an emote.
   */
  static boolean interrupts(Definition def, boolean riding, boolean sneaking, boolean usingItem, double dx, double dy, double dz) {
    return sneaking || usingItem || (def.stopOnMove || riding) && Math.abs(dx + dy + dz) > .015;
  }

  static void renderEffects(float partial) {
    if (!LunarConfig.showEmoteParticles) return;
    try { EmoteEffects.renderWorld(partial, LunarEmotes::texture); }
    catch (RuntimeException error) {
      EmoteEffects.clearDetached();
      Viewer.LOG.warn("Detached emote effect failed: " + error.getClass().getSimpleName());
    }
  }

  /**
   * Where Lunar's emote cards rest when not hovered, in ticks; 0 until the catalog has loaded. Lunar's card
   * ({@code ui.osr.e.b.a.tick}) ticks the emote once, then {@code r.a.a.d.a.a(player, 0.5f)} ticks it
   * {@code (int) (duration * 0.5)} more times, where duration is the catalog's, not the animation's (Get Griddy:
   * 364 ticks over a 121-tick looping animation), and renders that frame once.
   */
  static float middle(int id) {
    Data loaded = data;
    Definition d = loaded == null ? null : loaded.definitions.get(id);
    return d == null ? 0 : 1 + (int) (d.duration * .5f);
  }

  static double frame(Definition d, Playing p, double now) {
    double elapsed = Math.max(0, now - p.start);
    Data loaded = data;
    BobjAnimation.Action action = loaded == null ? null : loaded.actions.get("emote_" + d.name);
    // Native ActionPlayback loops the BOBJ action independently of the emote's lifetime.
    int duration = action == null ? d.duration : Math.max(1, (int) action.duration);
    // A one-shot action's clock (r.a.a.f.a.a.b.b.update/cw) holds at the action's end for its five fade ticks, then
    // runs on; past the last keyframe every frame shows the same pose.
    if (!d.looping) {
      double ticks = Math.floor(elapsed), partial = elapsed - ticks;
      return ticks < duration ? elapsed : ticks <= duration + 5 ? duration + partial : elapsed - 5;
    }
    int restart = d.name.equals("gun_lean") ? Math.min(8, duration - 1) : 0;
    return elapsed < duration ? elapsed : restart + (elapsed - duration) % (duration - restart);
  }

  static synchronized void initialize() {
    // Catalog calls this again once the asset index is ready.
    if (data != null || loading || !Catalog.ready() || System.currentTimeMillis() < retryAfter) return;
    loading = true;
    worker.execute(
        () -> {
          try {
            Data d = new Data();
            JsonObject catalog = AssetFiles.json("lunar:emotes/emotes.json");
            Set<String> wanted = new HashSet<>();
            for (JsonElement e : catalog.getAsJsonArray("emotes")) {
              Definition def = new Definition(e.getAsJsonObject());
              d.definitions.put(def.id, def);
              wanted.add("emote_" + def.name);
            }
            for (JsonElement e : catalog.getAsJsonArray("actions"))
              try (Reader r = reader(e.getAsString(), 48 * 1024 * 1024)) {
                d.actions.putAll(BobjAnimation.parse(r, wanted));
              }
            for (String name : BODY_MODELS) {
              String resource = "lunar:emotes/models/entity/" + name + ".bobj";
              if (AssetFiles.exists(resource))
                try (Reader r = reader(resource, 8 * 1024 * 1024)) {
                  BobjModel model = BobjModel.parse(r);
                  d.models.put(name, model);
                  for (String mesh : model.meshes.keySet())
                    if (!mesh.equals("body") && !mesh.startsWith("armor_"))
                      d.props.putIfAbsent(mesh, model);
                }
            }
            List<String> propResources = new ArrayList<>();
            propResources.add("lunar:emotes/models/props_simple.bobj");
            for (JsonElement e : catalog.getAsJsonArray("props"))
              propResources.add(e.getAsString());
            for (String resource : propResources)
              try (Reader r = reader(resource, 8 * 1024 * 1024)) {
                BobjModel model = BobjModel.parse(r);
                for (String mesh : model.meshes.keySet()) d.props.put(mesh, model);
              }
            for (Map.Entry<String, JsonElement> e : catalog.getAsJsonObject("meshes").entrySet()) {
              JsonObject m = e.getValue().getAsJsonObject();
              if (m.has("texture"))
                d.textureResources.put(e.getKey(), m.get("texture").getAsString());
              if (m.has("texture") && m.has("animated_texture") && m.get("animated_texture").getAsBoolean())
                d.animatedResources.add(m.get("texture").getAsString());
            }
            JsonObject entity = AssetFiles.json("lunar:emotes/models/entity/default_simple.json");
            for (Map.Entry<String, JsonElement> e : entity.getAsJsonObject("meshes").entrySet()) {
              JsonObject m = e.getValue().getAsJsonObject();
              if (m.has("texture") && !e.getKey().equals("body"))
                d.textureResources.put(e.getKey(), m.get("texture").getAsString());
            }
            data = d;
            try {
              EmoteEffects loaded =
                  new EmoteEffects(AssetFiles.json("lunar:particles/configuration.json"));
              Set<String> names = new LinkedHashSet<>();
              for (List<EmoteEffects.Morph> list : loaded.timelines.values())
                for (EmoteEffects.Morph m : list)
                  if (m.type.equals("snowstorm")) names.add(m.scheme);
              for (Definition definition : d.definitions.values())
                if (definition.particleEffect != null) names.add(definition.particleEffect);
              for (String name : names)
                try {
                  loaded.schemes.put(
                      name,
                      new EmoteParticles.Scheme(
                          AssetFiles.json("lunar:particles/schemes/" + name + ".particle.json")));
                } catch (Exception error) {
                  Viewer.LOG.warn("Particle scheme unavailable: " + name);
                }
              effects = loaded;
            } catch (Exception error) {
              Viewer.LOG.warn(
                  "Emote effect catalog unavailable: "
                      + error.getClass().getSimpleName());
            }
          } catch (Exception error) {
            Viewer.LOG.warn(
                "Emote asset load failed: "
                    + error.getClass().getSimpleName()
                    + ": "
                    + error.getMessage());
            retryAfter = System.currentTimeMillis() + 30000;
          } finally {
            loading = false;
          }
        });
  }

  private static Reader reader(String resource, int limit) throws IOException {
    return new InputStreamReader(
        new ByteArrayInputStream(AssetFiles.read(AssetFiles.hash(resource), limit)),
        StandardCharsets.UTF_8);
  }

  private static Identifier texture(String resource) {
    Identifier known = textures.get(resource);
    if (known != null) return known;
    if (resource.startsWith("minecraft:")) return new Identifier(resource);
    if (requested.add(resource))
      worker.execute(
          () -> {
            try {
              BufferedImage image =
                  ImageIO.read(
                      new ByteArrayInputStream(
                          AssetFiles.read(AssetFiles.hash(resource), 8 * 1024 * 1024)));
              if (image == null) throw new IOException("Unknown emote prop image");
              Data loaded = data;
              if (loaded != null && loaded.animatedResources.contains(resource) && AssetFiles.exists(resource + ".mcmeta")) {
                JsonObject meta = new JsonParser().parse(reader(resource + ".mcmeta", 256 * 1024)).getAsJsonObject();
                if (meta.has("animation"))
                  animations.put(resource, new SpriteAnimation(meta.getAsJsonObject("animation"), image.getWidth(), image.getHeight(), image.getWidth()));
              }
              Minecraft.getInstance()
                  .executeTask(
                      () ->
                          textures.put(
                              resource,
                              Minecraft.getInstance()
                                  .getTextureManager()
                                  .register(
                                      "lunarviewer/emote/" + resource.hashCode(),
                                      new DynamicTexture(image))));
            } catch (Exception error) {
              Viewer.LOG.warn("Emote prop texture failed: " + resource);
            }
          });
    return null;
  }

  /**
   * Where Lunar puts an emoting player's label ({@code r.a.a.b.a.a.a}): the head bone's origin, from the player's
   * feet in world axes (the emote's world matrix: body yaw and 0.9375 scale), or null when the emote drew no pose.
   */
  static double[] headOffset(PlayerEntity player, float partial) {
    Map<String, double[]> bones = lastBones.get(player.getUuid());
    double[] head = bones == null ? null : bones.get("head");
    if (head == null || !rendered(player.getUuid())) return null;
    double angle = Math.toRadians(player.lastBodyYaw + (player.bodyYaw - player.lastBodyYaw) * partial),
        c = Math.cos(angle), s = Math.sin(angle), scale = .9375;
    return new double[] {(c * head[3] - s * head[11]) * scale, head[7] * scale, (s * head[3] + c * head[11]) * scale};
  }

  /** Draws this player's emote in place of PlayerModel.render; true when it drew. */
  static boolean renderModel(ClientPlayerEntity player, float partial) {
    return renderInternal(player, partial);
  }

  /** Draw an isolated, looping mannequin pose without changing live playback or sending events. */
  static boolean preview(int id, ClientPlayerEntity player, float elapsedTicks) {
    initialize(); Data loaded=data; Definition def=loaded==null?null:loaded.definitions.get(id);if(def==null)return false;
    UUID uuid=player.getUuid();Playing preview=previews.computeIfAbsent(id,key->new Playing(key,0,ticks));
    float elapsed=Math.max(0,elapsedTicks)%def.duration;
    preview.start=ticks-(long)elapsed;preview.positioned=false;preview.effects.preview=true;
    Playing previous=playing.put(uuid,preview);Map<String,double[]> bones=lastBones.get(uuid),skin=lastSkin.get(uuid);boolean wasRendered=rendered.contains(uuid);
    try{return renderModel(player,elapsed-(long)elapsed);}
    finally{if(previous==null)playing.remove(uuid);else playing.put(uuid,previous);if(bones==null)lastBones.remove(uuid);else lastBones.put(uuid,bones);if(skin==null)lastSkin.remove(uuid);else lastSkin.put(uuid,skin);if(wasRendered)rendered.add(uuid);else rendered.remove(uuid);}
  }
  static void releasePreviews(){previews.clear();}

  private static Definition definition(UUID uuid) {
    Playing p = playing.get(uuid);
    Data d = data;
    return p == null || d == null ? null : d.definitions.get(p.id);
  }

  static boolean rendersCloak(UUID uuid) {
    Definition d = definition(uuid);
    return d == null || d.rendersCloak;
  }

  static boolean rendersWings(UUID uuid) {
    Definition d = definition(uuid);
    return d == null || d.rendersWings;
  }

  static float heldItemScale(UUID uuid) {
    return active(uuid) ? 0 : 1;
  }

  static boolean rendered(UUID uuid) {
    return rendered.contains(uuid) && active(uuid);
  }

  static boolean pendingOrPlaying(UUID uuid) { return playing.containsKey(uuid); }

  static boolean active(UUID uuid) {
    Playing p = playing.get(uuid);
    Data d = data;
    if (p == null || d == null) return false;
    Definition def = d.definitions.get(p.id);
    return def != null
        && d.actions.containsKey("emote_" + def.name)
        && (def.looping || ticks - p.start < def.duration);
  }

  /** An emote bone's global matrix (its pose times its bind, BOBJ space; Lunar's {@code r.a.a.f.a.b.c.eJV}), or null. */
  static double[] boneMatrix(UUID uuid, String name) {
    if (!rendered(uuid)) return null;
    Map<String, double[]> bones = lastBones.get(uuid);
    double[] matrix = bones == null ? null : bones.get(name);
    return matrix == null ? null : matrix.clone();
  }

  /**
   * How an emote bone moved from its bind pose this frame (its global matrix times its bind's inverse, row-major, BOBJ
   * space), or null. {@link EmoteParts} poses the vanilla model's parts with it.
   */
  static double[] boneMotion(UUID uuid, String name) {
    if (!rendered(uuid)) return null;
    Map<String, double[]> pose = lastSkin.get(uuid);
    double[] matrix = pose == null ? null : pose.get(name);
    return matrix == null ? null : matrix.clone();
  }

  /**
   * The emote meshes Lunar 1.8 uses ({@code r.a.a.a}): with Advanced's Use Simple Emote Models, on by default and not
   * offered as a setting here, the 156-vertex {@code default_simple}/{@code slim_simple} bodies and
   * {@code props_simple.bobj}.
   */
  private static final List<String> BODY_MODELS = List.of("default_simple", "slim_simple");

  /**
   * The body mesh Lunar picks for a player ({@code r.a.a.b.a.a}): the skin's model type for a downloaded skin (an
   * uploaded image taller than 32 px), else "legacy", plus "_simple". There's no {@code legacy_simple} model, so a
   * player on a default skin gets no emote mesh at all and is drawn as usual; null then.
   */
  static String bodyModel(ClientPlayerEntity player) {
    // Lunar's Locker models (the astronaut, your own preview) carry their skins as UI textures, which always have a
    // body mesh; the downloaded-skin test is for players in the world.
    if (Hooks.isPreviewMannequin(player)) return player.getModelType() + "_simple";
    return modernSkin(player.getSkinTextureLocation()) ? player.getModelType() + "_simple" : null;
  }

  /** Lunar's {@code hasModernSkin}: the texture is a downloaded skin that has uploaded, and its image is taller than 32 px. */
  static boolean modernSkin(net.minecraft.resource.Identifier skin) {
    if (skin == null) return false;
    net.minecraft.client.render.texture.Texture texture = Minecraft.getInstance().getTextureManager().get(skin);
    if (!(texture instanceof lunarviewer.mixin.HttpTextureAccessor http) || !http.lunarviewer$uploaded()) return false;
    java.awt.image.BufferedImage image = http.lunarviewer$image();
    if (image != null) return image.getHeight() > 32;
    // A mod in OneClient's instance frees the image once it has uploaded; the uploaded texture has its height.
    return uploadedHeights.computeIfAbsent(texture, t -> {
      int bound = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
      GL11.glBindTexture(GL11.GL_TEXTURE_2D, t.getGlId());
      int height = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
      GL11.glBindTexture(GL11.GL_TEXTURE_2D, bound);
      return height;
    }) > 32;
  }

  /** Heights of uploaded skins whose image was freed, read once from GL. */
  private static final Map<net.minecraft.client.render.texture.Texture, Integer> uploadedHeights = new WeakHashMap<>();

  private static boolean renderInternal(ClientPlayerEntity player, float partial) {
    rendered.remove(player.getUuid());
    Playing p = playing.get(player.getUuid());
    Data d = data;
    if (p == null || d == null || player.isInvisible() || player.isSpectator()) return false;
    Definition def = d.definitions.get(p.id);
    if (def == null) return false;
    BobjAnimation.Action action = d.actions.get("emote_" + def.name);
    if (action == null || !def.looping && ticks + partial - p.start >= def.duration) {
      removePlayback(player.getUuid());
      return false;
    }
    String bodyName = bodyModel(player);
    BobjModel body = bodyName == null ? null : d.models.get(bodyName);
    if (body == null) return false;
    double frame = frame(def, p, ticks + partial);
    Map<String, double[]> pose, globals;
    float[] skin;
    try {
      Definition previousDef = p.previous == null ? null : d.definitions.get(p.previous.id);
      BobjAnimation.Action previous =
          previousDef == null ? null : d.actions.get("emote_" + previousDef.name);
      double oldFrame = previousDef == null ? 0 : frame(previousDef, p.previous, p.start);
      float bodyYaw = player.lastBodyYaw + (player.bodyYaw - player.lastBodyYaw) * partial;
      float headYaw = player.lastHeadYaw + (player.headYaw - player.lastHeadYaw) * partial;
      float pitch = player.lastPitch + (player.pitch - player.lastPitch) * partial;
      double[] head = {Math.toRadians(pitch), Math.toRadians(bodyYaw - headYaw)};
      pose = body.pose(action, frame, previous, oldFrame, (ticks + partial - p.start) / 5d, head);
      if (ticks - p.start >= 5) p.previous = null;
      skin = body.mesh("body", pose);
      globals = new LinkedHashMap<>();
      for (BobjModel.Bone bone : body.bones.values())
        globals.put(bone.name, BobjModel.mul(pose.get(bone.name), bone.bind));
      lastBones.put(player.getUuid(), globals);
      lastSkin.put(player.getUuid(), pose);
    } catch (RuntimeException error) {
      removePlayback(player.getUuid());
      return false;
    }
    if (skin.length == 0) { removePlayback(player.getUuid()); return false; }
    GL11.glPushAttrib(
        GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT | GL11.GL_LIGHTING_BIT);
    GL11.glPushMatrix();
    try {
      // From PlayerModel space (Y down, facing -Z) to the BOBJ's (Y up, origin at the feet).
      GL11.glTranslatef(0, 1.5078125f, 0);
      GL11.glScalef(1, -1, -1);
      meshState();
      Assets.bind(player.getSkinTextureLocation());
      drawSkin(skin, player);
      drawHeadItem(player, globals.get("head"));
      // Lunar's Locker models draw no props in the main menu (its emote cards there show the body and particles
      // only); in a world they do.
      Map<String, Double> props = Minecraft.getInstance().world == null ? Map.of() : visibleMeshes(def, p.metadata);
      for (Map.Entry<String, Double> e : props.entrySet()) {
        if (ticks + partial - p.start < e.getValue()) continue;
        BobjModel prop = d.props.get(e.getKey());
        String resource = d.textureResources.get(e.getKey());
        if (prop == null || resource == null) continue;
        Identifier tex = texture(resource);
        if (tex == null) continue;
        try {
          Map<String, double[]> propPose = new LinkedHashMap<>(pose);
          propPose.putAll(prop.pose(action, frame));
          float[] mesh = prop.mesh(e.getKey(), propPose);
          Assets.bind(tex);
          SpriteAnimation animation = animations.get(resource);
          if (animation == null) draw(mesh);
          else {
            GL11.glMatrixMode(GL11.GL_TEXTURE);
            GL11.glPushMatrix();
            GL11.glScalef(1, 1F / animation.rows, 1);
            GL11.glTranslatef(0, animation.current(), 0);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            try {
              draw(mesh);
            } finally {
              GL11.glMatrixMode(GL11.GL_TEXTURE);
              GL11.glPopMatrix();
              GL11.glMatrixMode(GL11.GL_MODELVIEW);
            }
          }
        } catch (IllegalArgumentException ignored) {
          /* A custom morph may supply a different armature; leave its prop absent. */
        }
      }
      EmoteEffects loadedEffects = effects;
      // A GUI draw (the inventory renders at partial 1) would step the frame back and forth and restart the
      // world playback's emitters; only the world draw and Locker previews run effects.
      if (loadedEffects != null && (def.morph != null || def.particleEffect != null) && LunarConfig.showEmoteParticles && (!Hooks.inGui() || p.effects.preview))
        try {
          loadedEffects.render(
              p.effects,
              def.morph,
              def.particleEffect,
              player,
              lastBones.get(player.getUuid()),
              frame,
              ticks,
              partial,
              LunarEmotes::texture);
        } catch (RuntimeException error) {
          /* Preserve the body if an optional effect fails. */
        }
      rendered.add(player.getUuid());
      return true;
    } finally {
      GL11.glPopMatrix();
      GL11.glPopAttrib();
      meshStateEnd();
    }
  }

  /** The GL state the emote body and its props draw in (inside {@link Hooks#emoteState}; the caller restores it). */
  static void meshState() {
    GL11.glEnable(GL11.GL_TEXTURE_2D);
    // Lunar's emote mesh draw (r.a.a.f.a.a.c.a) turns blending off.
    GL11.glDisable(GL11.GL_BLEND);
    GL11.glDisable(GL11.GL_CULL_FACE);
    // Normals stay as the player render left them: rescaled, not normalized (Lunar's draw turns neither on).
    // Cut out transparent texels, as the world pass does: in GUIs alpha testing can be off, and the skin's empty
    // outer layer then wrote depth and fought with the body (striped emote cards).
    GL11.glEnable(GL11.GL_ALPHA_TEST);
    GL11.glAlphaFunc(GL11.GL_GREATER, .1F);
    GL11.glColor4f(1, 1, 1, 1);
  }

  /**
   * What Lunar's emote mesh draw leaves after each mesh ({@code r.a.a.f.a.a.c.a}: {@code gi}, then the blend function):
   * blending on, SRC_ALPHA / ONE_MINUS_SRC_ALPHA for colour and alpha (a glBlendFunc), which the cosmetics drawn after
   * the body inherit. Through GlStateManager, so its cache knows.
   */
  static void meshStateEnd() {
    GlStateManager.enableBlend();
    GlStateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
  }

  static Map<String, Double> visibleMeshes(Definition def, int metadata) {
    Map<String, Double> meshes = new LinkedHashMap<>(def.meshes);
    if (def.name.equals("coin_flip")) {
      meshes.put("tone_coin", 0d);
      meshes.put(metadata == 1 ? "coin_heads" : "coin_tails", 0d);
    }
    if (def.name.equals("rock_paper_scissors")) {
      meshes.clear();
      meshes.put(metadata == 1 ? "rps_rock" : metadata == 2 ? "rps_paper" : "rps_scissors", 1d);
    }
    return meshes;
  }

  /**
   * Draws one armor piece (vanilla slot 1 = feet .. 4 = helmet) on the pose this player's emote just
   * rendered. Called from the armor layer, in the same model transform as the emote body, for exactly
   * the pieces vanilla (and mods that hide armor) would draw.
   */
  static void drawArmorPiece(ClientPlayerEntity player, int slot, float partial) {
    Map<String, double[]> pose = lastSkin.get(player.getUuid());
    Data d = data;
    ItemStack stack = player.getArmor(slot - 1);
    if (pose == null || d == null || stack == null || !(stack.getItem() instanceof ArmorItem)) return;
    String name = ARMOR_MESHES[slot - 1];
    BobjModel mesh = d.props.get(name);
    if (mesh == null) return;
    float[] v = mesh.mesh(name, pose);
    ArmorItem armor = (ArmorItem) stack.getItem();
    String base = "textures/models/armor/" + armor.getTier().getKey() + "_layer_" + (slot == 2 ? 2 : 1);
    GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT | GL11.GL_LIGHTING_BIT);
    GL11.glPushMatrix();
    try {
      GL11.glTranslatef(0, 1.5078125f, 0);
      GL11.glScalef(1, -1, -1);
      GL11.glEnable(GL11.GL_TEXTURE_2D);
      // Lunar's emote mesh draw (r.a.a.f.a.a.c.a) turns blending off.
      GL11.glDisable(GL11.GL_BLEND);
      GL11.glDisable(GL11.GL_CULL_FACE);
      int color = armor.getColor(stack);
      if (color != -1)
        GL11.glColor4f((color >> 16 & 255) / 255f, (color >> 8 & 255) / 255f, (color & 255) / 255f, 1);
      else GL11.glColor4f(1, 1, 1, 1);
      Assets.bind(new Identifier(base + ".png"));
      draw(v);
      GL11.glColor4f(1, 1, 1, 1);
      if (armor.getTier() == ArmorItem.Tier.CLOTH) {
        Assets.bind(new Identifier(base + "_overlay.png"));
        draw(v);
      }
      if (stack.hasEnchantments()) drawGlint(v, player.ticks + partial);
    } finally {
      GL11.glPopMatrix();
      GL11.glPopAttrib();
      meshStateEnd();
    }
  }

  private static final String[] ARMOR_MESHES = {"armor_feet", "armor_leggings", "armor_chest", "armor_helmet"};

  /**
   * A block or skull worn on the head, on the emote's head bone, as Lunar's renderHeadLegacy draws it (the
   * vanilla WornSkullLayer is cancelled while emoting). {@code head} is the bone's global matrix.
   */
  private static void drawHeadItem(ClientPlayerEntity player, double[] head) {
    ItemStack stack = player.getArmor(3);
    if (stack == null || stack.getItem() == null || stack.getItem() instanceof ArmorItem || head == null) return;
    boolean skull = stack.getItem() == net.minecraft.item.Items.SKULL;
    GL11.glPushMatrix();
    try {
      EmoteEffects.multiply(head);
      float scale = .625f;
      if (!skull) GL11.glRotatef(180, 0, 1, 0);
      if (skull) { scale = 1.1875f; GL11.glTranslatef(0, .585f, 0); }
      else GL11.glTranslatef(0, .25f, 0);
      GL11.glScalef(scale, scale, scale);
      Minecraft.getInstance().getItemInHandRenderer().render(player, stack, net.minecraft.client.resource.model.ModelTransformations.Type.HEAD);
    } finally {
      GL11.glPopMatrix();
    }
  }

  /** Vanilla's two scrolling armor glint passes over the already deformed armor mesh. */
  private static void drawGlint(float[] mesh, float age) {
    GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_CURRENT_BIT);
    GL11.glMatrixMode(GL11.GL_TEXTURE); GL11.glPushMatrix();
    try {
      Assets.bind(new Identifier("textures/misc/enchanted_item_glint.png"));
      GL11.glEnable(GL11.GL_BLEND); GL11.glDisable(GL11.GL_LIGHTING);
      GL11.glDepthFunc(GL11.GL_EQUAL); GL11.glDepthMask(false);
      GL11.glBlendFunc(GL11.GL_SRC_COLOR, GL11.GL_ONE);
      GL11.glColor4f(.38f, .19f, .608f, 1);
      for (int pass = 0; pass < 2; pass++) {
        GL11.glMatrixMode(GL11.GL_TEXTURE); GL11.glLoadIdentity();
        GL11.glScalef(1f / 3, 1f / 3, 1f / 3);
        GL11.glRotatef(30 - pass * 60, 0, 0, 1);
        GL11.glTranslatef(0, age * (.001f + pass * .003f) * 20, 0);
        GL11.glMatrixMode(GL11.GL_MODELVIEW); draw(mesh);
      }
    } finally {
      GL11.glMatrixMode(GL11.GL_TEXTURE); GL11.glPopMatrix(); GL11.glMatrixMode(GL11.GL_MODELVIEW);
      GL11.glPopAttrib();
    }
  }

  private static void drawSkin(float[] v, ClientPlayerEntity player) {
    GL11.glBegin(GL11.GL_TRIANGLES);
    for (int i = 0; i < v.length; i += 24) {
      double u = (v[i + 3] + v[i + 11] + v[i + 19]) * 64 / 3d,
          y = (v[i + 4] + v[i + 12] + v[i + 20]) * 64 / 3d;
      PlayerModelPart part = skinPart(u, y);
      if (part != null && !player.isModelPartVisible(part)) continue;
      for (int j = i; j < i + 24; j += 8) vertex(v, j);
    }
    GL11.glEnd();
  }

  static PlayerModelPart skinPart(double x, double y) {
    if (y < 16 && x >= 32) return PlayerModelPart.HAT;
    if (y >= 32 && y < 48) {
      if (x < 16) return PlayerModelPart.RIGHT_PANTS_LEG;
      if (x < 40) return PlayerModelPart.JACKET;
      if (x < 56) return PlayerModelPart.RIGHT_SLEEVE;
    }
    if (y >= 48) {
      if (x < 16) return PlayerModelPart.LEFT_PANTS_LEG;
      if (x >= 48) return PlayerModelPart.LEFT_SLEEVE;
    }
    return null;
  }

  private static void vertex(float[] v, int i) {
    GL11.glTexCoord2f(v[i + 3], v[i + 4]);
    GL11.glNormal3f(v[i + 5], v[i + 6], v[i + 7]);
    GL11.glVertex3f(v[i], v[i + 1], v[i + 2]);
  }

  private static void draw(float[] v) {
    GL11.glBegin(GL11.GL_TRIANGLES);
    for (int i = 0; i < v.length; i += 8) {
      GL11.glTexCoord2f(v[i + 3], v[i + 4]);
      GL11.glNormal3f(v[i + 5], v[i + 6], v[i + 7]);
      GL11.glVertex3f(v[i], v[i + 1], v[i + 2]);
    }
    GL11.glEnd();
  }
}
