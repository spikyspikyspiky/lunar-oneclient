package lunarviewer;

import com.google.gson.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.entity.player.EnumPlayerModelParts;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

/**
 * Lunar emote playback and isolated Locker previews. Public asset fetches run off-thread; GL work stays on render
 * thread.
 */
final class LunarEmotes {
  static final class Definition {
    final int id, duration;
    final String name, morph;
    final boolean rendersCloak, rendersWings, rendersBodywear;
    final boolean looping, stopOnMove;
    final Map<String, Double> meshes = new LinkedHashMap<>();

    Definition(JsonObject j) {
      id = j.get("id").getAsInt();
      name = j.get("name").getAsString();
      morph = j.has("morph") ? j.get("morph").getAsString() : null;
      rendersCloak = !j.has("renderCloak") || j.get("renderCloak").getAsBoolean();
      rendersWings = !j.has("renderWings") || j.get("renderWings").getAsBoolean();
      rendersBodywear = !j.has("renderBodywear") || j.get("renderBodywear").getAsBoolean();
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
  private static final Map<String, ResourceLocation> textures = new ConcurrentHashMap<>();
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
  }

  static void use(Proto event) throws IOException {
    UUID uuid = event.msg(1).uuid();
    int id = (int) event.num(2);
    String soundtrack = event.text(4);
    if (!soundtrack.isEmpty()) {
      try {
        java.net.URI uri = new java.net.URI(soundtrack);
        String host = uri.getHost();
        if (host != null && host.matches("[A-Za-z0-9.-]{1,253}"))
          System.out.println("[Lunar viewer] Emote " + id + " soundtrack host: " + host);
      } catch (java.net.URISyntaxException ignored) { }
    }
    if (id <= 0) return;
    Playing next = new Playing(id, (int) event.num(3), ticks);
    Minecraft mc = Minecraft.getMinecraft(); Object world = mc.theWorld; long current = epoch.get();
    mc.addScheduledTask(() -> {
      if (world == null || world != mc.theWorld || current != epoch.get()) return;
      if (uuid.equals(cancelledLocal)) return;
      next.previous = playing.put(uuid, next);
      if (next.previous != null) EmoteEffects.stop(next.previous.effects);
      LunarAudio.playEmote(uuid, soundtrack, event.num(5) != 0);
      initialize();
    });
  }

  static void stop(Proto event) throws IOException {
    UUID uuid = event.msg(1).uuid();
    Minecraft mc = Minecraft.getMinecraft(); Object world = mc.theWorld; long current = epoch.get();
    mc.addScheduledTask(() -> {
      if (world != mc.theWorld || current != epoch.get()) return;
      removePlayback(uuid);
    });
  }

  static void clear() {
    long current = epoch.incrementAndGet();
    Minecraft.getMinecraft().addScheduledTask(() -> { if (epoch.get() == current) EmoteEffects.clearDetached(); });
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

  private static void removePlayback(UUID uuid) {
    Playing old = playing.remove(uuid);
    if (old != null) { EmoteEffects.stop(old.effects); old.previous = null; }
    lastBones.remove(uuid);
    lastSkin.remove(uuid);
    rendered.remove(uuid);
    if (old == null || !old.effects.preview) LunarAudio.stop(uuid);
  }

  static void tick() {
    rendered.clear();
    ticks++;
    Minecraft mc = Minecraft.getMinecraft();
    if (mc.thePlayer != null && mc.currentScreen == null && Locker.emoting()) {
      net.minecraft.client.settings.GameSettings keys = mc.gameSettings;
      if (keys.keyBindAttack.isKeyDown() || keys.keyBindUseItem.isKeyDown()
          || keys.keyBindSneak.isKeyDown() || keys.keyBindJump.isKeyDown()) Locker.stopEmote();
    }
    EmoteEffects.tickDetached();
    Data d = data;
    if (d == null) {
      if (!playing.isEmpty()) initialize();
      for (Map.Entry<UUID, Playing> entry : playing.entrySet())
        if (ticks - entry.getValue().start > 1200) removePlayback(entry.getKey());
      return;
    }
    for (Map.Entry<UUID, Playing> e : playing.entrySet()) {
      Definition def = d.definitions.get(e.getValue().id);
      net.minecraft.entity.player.EntityPlayer player=Minecraft.getMinecraft().theWorld==null?null:Minecraft.getMinecraft().theWorld.getPlayerEntityByUUID(e.getKey());
      Playing p=e.getValue();boolean moved=def!=null&&def.stopOnMove&&player!=null&&p.positioned&&(Math.abs(player.posX-p.x)+Math.abs(player.posY-p.y)+Math.abs(player.posZ-p.z)>.01);
      if(player!=null&&!p.positioned){p.x=player.posX;p.y=player.posY;p.z=player.posZ;p.positioned=true;}
      boolean interrupted = player != null && (player.isSneaking() || player.isUsingItem()
          || player.isRiding() || player.isPlayerSleeping() || player.isDead);
      if (def == null || moved || interrupted || !def.looping && ticks - e.getValue().start >= def.duration) {
        removePlayback(e.getKey());
      }
    }
  }

  static void renderEffects(float partial) {
    try { EmoteEffects.renderDetached(partial, LunarEmotes::texture); }
    catch (RuntimeException error) {
      EmoteEffects.clearDetached();
      System.err.println("[Lunar viewer] Detached emote effect failed: " + error.getClass().getSimpleName());
    }
  }

  static double frame(Definition d, Playing p, double now) {
    double elapsed = Math.max(0, now - p.start);
    if (!d.looping) return Math.min(elapsed, d.duration);
    Data loaded = data;
    BobjAnimation.Action action = loaded == null ? null : loaded.actions.get("emote_" + d.name);
    // Native ActionPlayback loops the BOBJ action independently of the emote's lifetime.
    int duration = action == null ? d.duration : Math.max(1, (int) action.duration);
    int restart = d.name.equals("gun_lean") ? Math.min(8, duration - 1) : 0;
    return elapsed < duration ? elapsed : restart + (elapsed - duration) % (duration - restart);
  }

  static synchronized void initialize() {
    if (data != null || loading || System.currentTimeMillis() < retryAfter) return;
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
            for (String name : Arrays.asList("default", "slim", "default_1_7")) {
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
            propResources.add("lunar:emotes/models/props.bobj");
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
            }
            JsonObject entity = AssetFiles.json("lunar:emotes/models/entity/default.json");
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
              for (String name : names)
                try {
                  loaded.schemes.put(
                      name,
                      new EmoteParticles.Scheme(
                          AssetFiles.json("lunar:particles/schemes/" + name + ".particle.json")));
                } catch (Exception error) {
                  System.err.println("[LunarViewer] Particle scheme unavailable: " + name);
                }
              effects = loaded;
            } catch (Exception error) {
              System.err.println(
                  "[LunarViewer] Emote effect catalog unavailable: "
                      + error.getClass().getSimpleName());
            }
          } catch (Exception error) {
            System.err.println(
                "[LunarViewer] Emote asset load failed: "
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

  private static ResourceLocation texture(String resource) {
    ResourceLocation known = textures.get(resource);
    if (known != null) return known;
    if (resource.startsWith("minecraft:")) return new ResourceLocation(resource);
    if (requested.add(resource))
      worker.execute(
          () -> {
            try {
              BufferedImage image =
                  ImageIO.read(
                      new ByteArrayInputStream(
                          AssetFiles.read(AssetFiles.hash(resource), 8 * 1024 * 1024)));
              if (image == null) throw new IOException("Unknown emote prop image");
              Minecraft.getMinecraft()
                  .addScheduledTask(
                      () ->
                          textures.put(
                              resource,
                              Minecraft.getMinecraft()
                                  .getTextureManager()
                                  .getDynamicTextureLocation(
                                      "lunarviewer/emote/" + resource.hashCode(),
                                      new DynamicTexture(image))));
            } catch (Exception error) {
              System.err.println("[LunarViewer] Emote prop texture failed: " + resource);
            }
          });
    return null;
  }

  /**
   * Called before RenderPlayer.doRender with camera-relative coordinates. True suppresses vanilla
   * body only.
   */
  static boolean render(
      AbstractClientPlayer player, double x, double y, double z, float yaw, float partial) {
    return renderInternal(player, x, y, z, partial, false);
  }

  static boolean renderModel(AbstractClientPlayer player, float partial) {
    return renderInternal(player, 0, 0, 0, partial, true);
  }

  /** Draw an isolated, looping mannequin pose without changing live playback or sending events. */
  static boolean preview(int id, AbstractClientPlayer player, float elapsedTicks) {
    initialize(); Data loaded=data; Definition def=loaded==null?null:loaded.definitions.get(id);if(def==null)return false;
    UUID uuid=player.getUniqueID();Playing preview=previews.computeIfAbsent(id,key->new Playing(key,0,ticks));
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

  static boolean rendersBodywear(UUID uuid) {
    Definition d = definition(uuid);
    return d == null || d.rendersBodywear;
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

  /**
   * Last rendered global BOBJ bone matrix, row-major in meters before body-to-Minecraft conversion.
   */
  static double[] boneMatrix(UUID uuid, String name) {
    if (!active(uuid)) return null;
    Map<String, double[]> bones = lastBones.get(uuid);
    double[] matrix = bones == null ? null : bones.get(name);
    return matrix == null ? null : matrix.clone();
  }

  static double[] boneSkinMatrix(UUID uuid, String name) {
    if (!rendered(uuid)) return null;
    Map<String, double[]> bones = lastSkin.get(uuid);
    double[] matrix = bones == null ? null : bones.get(name);
    return matrix == null ? null : matrix.clone();
  }

  private static boolean renderInternal(
      AbstractClientPlayer player,
      double x,
      double y,
      double z,
      float partial,
      boolean modelSpace) {
    rendered.remove(player.getUniqueID());
    Playing p = playing.get(player.getUniqueID());
    Data d = data;
    if (p == null || d == null || player.isInvisible()) return false;
    Definition def = d.definitions.get(p.id);
    if (def == null) return false;
    BobjAnimation.Action action = d.actions.get("emote_" + def.name);
    BobjModel body = d.models.get(player.getSkinType().equals("slim") ? "slim" : "default");
    if (action == null || body == null || !def.looping && ticks + partial - p.start >= def.duration) {
      removePlayback(player.getUniqueID());
      return false;
    }
    if (p.positioned
        && def.stopOnMove
        && (Math.abs(player.posX - p.x) + Math.abs(player.posY - p.y) + Math.abs(player.posZ - p.z)
            > .01)) {
      removePlayback(player.getUniqueID());
      return false;
    }
    p.positioned = true;
    p.x = player.posX;
    p.y = player.posY;
    p.z = player.posZ;
    double frame = frame(def, p, ticks + partial);
    Map<String, double[]> pose;
    float[] skin;
    try {
      Definition previousDef = p.previous == null ? null : d.definitions.get(p.previous.id);
      BobjAnimation.Action previous =
          previousDef == null ? null : d.actions.get("emote_" + previousDef.name);
      double oldFrame = previousDef == null ? 0 : frame(previousDef, p.previous, p.start);
      pose = body.pose(action, frame, previous, oldFrame, (ticks + partial - p.start) / 5d);
      if (ticks - p.start >= 5) p.previous = null;
      skin = body.mesh("body", pose);
      Map<String, double[]> globals = new LinkedHashMap<>();
      for (BobjModel.Bone bone : body.bones.values())
        globals.put(bone.name, BobjModel.mul(pose.get(bone.name), bone.bind));
      lastBones.put(player.getUniqueID(), globals);
      lastSkin.put(player.getUniqueID(), pose);
    } catch (RuntimeException error) {
      removePlayback(player.getUniqueID());
      return false;
    }
    if (skin.length == 0) { removePlayback(player.getUniqueID()); return false; }
    GL11.glPushAttrib(
        GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT | GL11.GL_LIGHTING_BIT);
    GL11.glPushMatrix();
    try {
      if (modelSpace) {
        GL11.glTranslatef(0, 1.5078125f, 0);
        GL11.glScalef(1, -1, -1);
      } else {
        GL11.glTranslated(x, y, z);
        float angle =
            player.prevRenderYawOffset
                + (player.renderYawOffset - player.prevRenderYawOffset) * partial;
        GL11.glRotatef(-angle, 0, 1, 0);
        GL11.glScalef(.9375f, .9375f, .9375f);
      }
      GL11.glEnable(GL11.GL_TEXTURE_2D);
      GL11.glEnable(GL11.GL_BLEND);
      GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
      GL11.glDisable(GL11.GL_CULL_FACE);
      GL11.glEnable(GL11.GL_NORMALIZE);
      GL11.glColor4f(1, 1, 1, 1);
      Minecraft.getMinecraft().getTextureManager().bindTexture(player.getLocationSkin());
      drawSkin(skin, player);
      drawArmor(player, d, pose, partial);
      for (Map.Entry<String, Double> e : visibleMeshes(def, p.metadata).entrySet()) {
        if (ticks + partial - p.start < e.getValue()) continue;
        BobjModel prop = d.props.get(e.getKey());
        String resource = d.textureResources.get(e.getKey());
        if (prop == null || resource == null) continue;
        ResourceLocation tex = texture(resource);
        if (tex == null) continue;
        try {
          Map<String, double[]> propPose = new LinkedHashMap<>(pose);
          propPose.putAll(prop.pose(action, frame));
          float[] mesh = prop.mesh(e.getKey(), propPose);
          Minecraft.getMinecraft().getTextureManager().bindTexture(tex);
          draw(mesh);
        } catch (IllegalArgumentException ignored) {
          /* A custom morph may supply a different armature; leave its prop absent. */
        }
      }
      EmoteEffects loadedEffects = effects;
      if (loadedEffects != null && def.morph != null)
        try {
          loadedEffects.render(
              p.effects,
              def.morph,
              player,
              lastBones.get(player.getUniqueID()),
              frame,
              ticks,
              partial,
              LunarEmotes::texture);
        } catch (RuntimeException error) {
          /* Preserve the body if an optional effect fails. */
        }
      rendered.add(player.getUniqueID());
      return true;
    } finally {
      GL11.glPopMatrix();
      GL11.glPopAttrib();
    }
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

  private static String armorTexture(
      AbstractClientPlayer player, ItemStack stack, String fallback, int slot, String type) {
    try {
      for (java.lang.reflect.Method method :
          Class.forName("net.minecraftforge.client.ForgeHooksClient").getMethods())
        if (method.getName().equals("getArmorTexture") && method.getParameterTypes().length == 5)
          return (String) method.invoke(null, player, stack, fallback, slot, type);
    } catch (ReflectiveOperationException | LinkageError ignored) {
    }
    return fallback;
  }

  private static void drawArmor(
      AbstractClientPlayer player, Data data, Map<String, double[]> pose, float partial) {
    String[] names = {"armor_feet", "armor_leggings", "armor_chest", "armor_helmet"};
    for (int slot = 0; slot < 4; slot++) {
      ItemStack stack = player.getCurrentArmor(slot);
      if (stack == null || !(stack.getItem() instanceof ItemArmor)) continue;
      BobjModel mesh = data.props.get(names[slot]);
      if (mesh == null) continue;
      ItemArmor armor = (ItemArmor) stack.getItem();
      String material = armor.getArmorMaterial().getName();
      String base = "textures/models/armor/" + material + "_layer_" + (slot == 1 ? 2 : 1);
      float[] v = mesh.mesh(names[slot], pose);
      int color = armor.getColor(stack);
      if (color != -1)
        GL11.glColor4f(
            (color >> 16 & 255) / 255f, (color >> 8 & 255) / 255f, (color & 255) / 255f, 1);
      String resource = armorTexture(player, stack, base + ".png", 3 - slot, null);
      Minecraft.getMinecraft().getTextureManager().bindTexture(new ResourceLocation(resource));
      draw(v);
      GL11.glColor4f(1, 1, 1, 1);
      if (armor.getArmorMaterial() == ItemArmor.ArmorMaterial.LEATHER) {
        resource = armorTexture(player, stack, base + "_overlay.png", 3 - slot, "overlay");
        Minecraft.getMinecraft().getTextureManager().bindTexture(new ResourceLocation(resource));
        draw(v);
      }
      if (stack.isItemEnchanted()) drawGlint(v, player.ticksExisted + partial);
    }
  }

  /** Vanilla's two scrolling armor glint passes over the already deformed armor mesh. */
  private static void drawGlint(float[] mesh, float age) {
    int binding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
    GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_CURRENT_BIT);
    GL11.glMatrixMode(GL11.GL_TEXTURE); GL11.glPushMatrix();
    try {
      Minecraft.getMinecraft().getTextureManager().bindTexture(new ResourceLocation("textures/misc/enchanted_item_glint.png"));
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
      GL11.glPopAttrib(); net.minecraft.client.renderer.GlStateManager.bindTexture(binding);
    }
  }

  private static void drawSkin(float[] v, AbstractClientPlayer player) {
    GL11.glBegin(GL11.GL_TRIANGLES);
    for (int i = 0; i < v.length; i += 24) {
      double u = (v[i + 3] + v[i + 11] + v[i + 19]) * 64 / 3d,
          y = (v[i + 4] + v[i + 12] + v[i + 20]) * 64 / 3d;
      EnumPlayerModelParts part = skinPart(u, y);
      if (part != null && !player.isWearing(part)) continue;
      for (int j = i; j < i + 24; j += 8) vertex(v, j);
    }
    GL11.glEnd();
  }

  static EnumPlayerModelParts skinPart(double x, double y) {
    if (y < 16 && x >= 32) return EnumPlayerModelParts.HAT;
    if (y >= 32 && y < 48) {
      if (x < 16) return EnumPlayerModelParts.RIGHT_PANTS_LEG;
      if (x < 40) return EnumPlayerModelParts.JACKET;
      if (x < 56) return EnumPlayerModelParts.RIGHT_SLEEVE;
    }
    if (y >= 48) {
      if (x < 16) return EnumPlayerModelParts.LEFT_PANTS_LEG;
      if (x >= 48) return EnumPlayerModelParts.LEFT_SLEEVE;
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
