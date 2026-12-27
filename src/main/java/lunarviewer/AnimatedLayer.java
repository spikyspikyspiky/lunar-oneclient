package lunarviewer;

import java.util.*;
import lunarviewer.AnimatedCosmetic.Playback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.entity.PlayerRenderer;
import net.minecraft.client.render.entity.layer.EntityRenderLayer;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.model.entity.HumanoidModel;
import net.minecraft.client.render.platform.GLX;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.platform.Lighting;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.opengl.GL11;

/**
 * Gecko model geometry, controller motion, vanilla biped poses and emissive texture passes. Cosmetics on the
 * body draw from the player's layer; companions (pets) are their own entities, ticked and drawn from the world
 * pass, so they show in first person and when their owner is off screen.
 */
final class AnimatedLayer implements EntityRenderLayer<ClientPlayerEntity> {
  private static final Set<AnimatedLayer> layers = Collections.newSetFromMap(new WeakHashMap<AnimatedLayer, Boolean>());
  /** Companions by owner and cosmetic id, outside any layer. */
  private static final Map<UUID, Map<Integer, Instance>> companions = new HashMap<>();
  private static final Set<Integer> reported = new HashSet<>();
  private final PlayerRenderer renderer;
  // GUI draws (inventory, Locker previews) keep their own state: different queries, and their partial tick
  // doesn't follow the world's.
  private final Map<UUID, Map<Integer, Instance>> world = new HashMap<>(), gui = new HashMap<>();
  private int cleaned;

  /** One cosmetic on one player: controller state plus the last two tick poses. */
  private static final class Instance {
    final AnimatedCosmetic cosmetic;
    final AnimatedCosmetic.Playback playback;
    final PlayerAnimationContext context = new PlayerAnimationContext();
    final Companion companion;
    // Lunar offsets each model's tick by a random fraction so cosmetics don't all step on the same frame.
    final double offset = Math.random();
    final AnimatedCosmetic.TickBlend ticks = new AnimatedCosmetic.TickBlend();
    /** This instance's posed mesh, posed in place each frame (only the bones that moved); see {@link GekModel#pose}. */
    final GekModel.Buffer mesh = new GekModel.Buffer();
    /** The last tick a GUI draw used this instance (see {@link AnimatedLayer#render}). */
    int used;

    Instance(AnimatedCosmetic cosmetic, ClientPlayerEntity owner) {
      this.cosmetic = cosmetic; playback = cosmetic.new Playback();
      companion = cosmetic.companion ? new Companion(owner, cosmetic.definition) : null;
      context.companion = companion;
    }

    /** Poses this instance's current model variant into {@link #mesh}: bone matrices only, vertices when a draw needs them. */
    GekModel.Buffer build(Map<String, GekAnimation.Transform> pose, Set<String> hidden, Set<String> only) {
      cosmetic.model(context).pose(mesh, pose, hidden, Collections.emptyMap(), only);
      return mesh;
    }

    /** The queries, context variables and controllers run once per tick; frames in between blend (see TickBlend). */
    Map<String, GekAnimation.Transform> pose(ClientPlayerEntity p, HumanoidModel model, Equipped item, float partial, boolean gui, boolean preview) {
      // Lunar's clock uses the game timer's partial tick, which keeps moving in GUI draws (their partial is 1).
      double clock = p.ticks + Hooks.framePartial();
      return ticks.pose(clock + offset, () -> {
        context.update(p, model, item, cosmetic, partial, gui, preview);
        String clip = companion == null ? null : companion.animation(context);
        return playback.sample(clip, clock / 20.0, context);
      });
    }
  }

  AnimatedLayer(PlayerRenderer renderer) { this.renderer = renderer; layers.add(this); }

  static void clear() {
    for (AnimatedLayer layer : layers) { layer.world.clear(); layer.gui.clear(); }
    companions.clear();
    alone.clear();
    aloneBounds.clear();
  }

  private static HumanoidModel model(ClientPlayerEntity p) {
    return ((PlayerRenderer) Minecraft.getInstance().getEntityRenderDispatcher().<ClientPlayerEntity>getRenderer(p)).getModel();
  }

  /** Whether this player's cosmetics are hidden: toggled off, invisible or spectating. */
  static boolean hidden(ClientPlayerEntity p) {
    return DrawRules.hidden(DrawRules.Wearer.of(p), DrawRules.Settings.current());
  }

  /** End of each client tick: creates, updates and moves every visible player's companions. */
  static void tickCompanions() {
    Minecraft mc = Minecraft.getInstance();
    companions.keySet().retainAll(Viewer.cosmetics.keySet());
    for (Map.Entry<UUID, List<Equipped>> player : Viewer.cosmetics.entrySet()) {
      net.minecraft.entity.living.player.PlayerEntity entity = mc.world.getPlayer(player.getKey());
      List<Equipped> shown = Viewer.visible(player.getKey());
      if (!(entity instanceof ClientPlayerEntity) || shown == null) { companions.remove(player.getKey()); continue; }
      ClientPlayerEntity owner = (ClientPlayerEntity) entity;
      Map<Integer, Instance> owned = companions.computeIfAbsent(player.getKey(), id -> new HashMap<>());
      Set<Integer> active = new HashSet<>();
      for (Equipped item : shown) {
        AnimatedCosmetic cosmetic = Assets.animated.get(item.id);
        if (cosmetic == null || !cosmetic.companion || !Assets.textures.containsKey(item.id)) continue;
        active.add(item.id);
        try {
          Instance instance = owned.get(item.id);
          if (instance == null || instance.cosmetic != cosmetic) { instance = new Instance(cosmetic, owner); owned.put(item.id, instance); }
          // Queries only: the constants advance once per tick when the pose is sampled.
          instance.context.update(owner, model(owner), item, cosmetic, 0, false, false);
          instance.companion.tick(owner, instance.context);
        } catch (RuntimeException failure) {
          if (reported.add(item.id)) Viewer.LOG.warn("Companion " + item.id + " update failed: " + failure.getClass().getSimpleName());
        }
      }
      owned.keySet().retainAll(active);
    }
  }

  /** In the entity pass (Lunar's drawSubmits): draws companions at their own positions, up to 64 blocks away, in fog. */
  static void renderCompanions(float partial) {
    Minecraft mc = Minecraft.getInstance();
    Entity camera = mc.getCamera();
    if (camera == null || mc.world == null || companions.isEmpty()) return;
    double cx = camera.lastX + (camera.x - camera.lastX) * partial, cy = camera.lastY + (camera.y - camera.lastY) * partial,
        cz = camera.lastZ + (camera.z - camera.lastZ) * partial;
    // The entity pass has the item lighting, the lightmap and fog on already.
    {
      for (Map.Entry<UUID, Map<Integer, Instance>> player : companions.entrySet()) {
        net.minecraft.entity.living.player.PlayerEntity entity = mc.world.getPlayer(player.getKey());
        List<Equipped> equipment = Viewer.visible(player.getKey());
        if (!(entity instanceof ClientPlayerEntity) || equipment == null || hidden((ClientPlayerEntity) entity)) continue;
        ClientPlayerEntity owner = (ClientPlayerEntity) entity;
        for (Equipped item : equipment) {
          Instance instance = player.getValue().get(item.id);
          Assets.Texture texture = Assets.textures.get(item.id);
          if (instance == null || texture == null || !showsDuringEmote(owner, instance.cosmetic)) continue;
          Companion c = instance.companion;
          double x = c.lastX + (c.x - c.lastX) * partial - cx, y = c.lastY + (c.y - c.lastY) * partial - cy,
              z = c.lastZ + (c.z - c.lastZ) * partial - cz;
          if (x * x + y * y + z * z > 64 * 64) continue;
          try {
            Map<String, GekAnimation.Transform> pose = instance.pose(owner, model(owner), item, partial, false, false);
            GekModel.Buffer mesh = instance.build(pose, Collections.emptySet(), null);
            float yaw = c.lastYaw + MathHelper.wrapDegrees(c.yaw - c.lastYaw) * partial;
            int light = companionLight(c);
            GLX.multiTexCoord2f(GLX.GL_TEXTURE1, light % 65536, light / 65536);
            Runnable place = () -> {
              GlStateManager.translated(x, y, z);
              GlStateManager.rotatef(180 - yaw, 0, 1, 0);
              Placement.scale(-1, 1, 1);
            };
            draw(owner, item, instance.cosmetic, texture, mesh, place, Placement.Where.WORLD);
          } catch (RuntimeException failure) {
            if (reported.add(item.id)) Viewer.LOG.warn("Companion " + item.id + " failed: " + failure.getClass().getSimpleName() + ": " + failure.getMessage());
          }
        }
      }
    }
  }

  /**
   * Lunar's companion light ({@code e.h.a.d}): the packed light of the block at its feet, or of the block above when
   * that is 0 and the companion stands in the top quarter of its block.
   */
  private static int companionLight(Companion c) {
    net.minecraft.util.math.BlockPos feet = new net.minecraft.util.math.BlockPos(c);
    int light = c.world.getLightColor(feet, 0);
    return light == 0 && c.y - Math.floor(c.y) > .75 ? c.world.getLightColor(feet.up(), 0) : light;
  }

  private static boolean showsDuringEmote(ClientPlayerEntity p, AnimatedCosmetic cosmetic) {
    return !LunarEmotes.rendered(p.getUuid()) || !cosmetic.definition.has("show_during_emote") || cosmetic.definition.get("show_during_emote").getAsBoolean();
  }

  public void render(ClientPlayerEntity p, float limb, float amount, float partial, float age, float yaw, float pitch, float scale) {
    if (!Viewer.on || Viewer.visible(p.getUuid()) == null) return;
    if (GlAudit.on()) GlAudit.wearer(p, Viewer.visible(p.getUuid()));
    GlGuard.run("gek layer", () -> renderDrawn(p, limb, amount, partial, age, yaw, pitch, scale));
  }

  private void renderDrawn(ClientPlayerEntity p, float limb, float amount, float partial,
      float age, float yaw, float pitch, float scale) {
    if (!Viewer.on) return;
    if (Viewer.ticks - cleaned >= 20) {
      world.keySet().retainAll(Viewer.cosmetics.keySet());
      for (Map<Integer, Instance> drawn : gui.values()) drawn.values().removeIf(i -> Viewer.ticks - i.used > 40);
      gui.values().removeIf(Map::isEmpty);
      cleaned = Viewer.ticks;
    }
    List<Equipped> equipment = Viewer.visible(p.getUuid());
    if (equipment == null || hidden(p)) return;
    // Lunar's render contexts (v.b.c.b): a player is never "in GUI" for its cosmetics' queries; the Locker's model
    // elements (cards, the loadout and fit previews) are IN_COSMETIC_PLAYER_MODEL, on the preview model, and your own
    // player anywhere else, the vanilla inventory included, is IN_WORLD_PLAYER_MODEL.
    boolean inGui = Hooks.inGui(), preview = inGui && Hooks.isPreviewMannequin(p);
    Map<Integer, Instance> instances = (inGui ? gui : world).computeIfAbsent(p.getUuid(), id -> new HashMap<>());
    // Each Locker card draws the one mannequin with its own cosmetic and keeps its own state, as Lunar's elements do,
    // so GUI instances stay until unused for two seconds; dropping the others on every draw restarted each card's
    // first transition every frame and held it at the rest pose. A player in the world keeps only what it wears.
    if (!inGui && !instances.isEmpty())
      for (Iterator<Integer> it = instances.keySet().iterator(); it.hasNext(); )
        if (!wears(equipment, it.next())) it.remove();
    DrawRules.Wearer wearer = DrawRules.Wearer.of(p);
    Placement.beginGroup();
    try {
      drawWorn(p, equipment, instances, wearer, preview, partial, scale);
    } finally {
      Placement.endGroup();
    }
  }

  /** {@link #render}'s draws: each GEK cosmetic {@code p} wears, in one {@link Placement#beginGroup group}. */
  private void drawWorn(ClientPlayerEntity p, List<Equipped> equipment, Map<Integer, Instance> instances, DrawRules.Wearer wearer,
      boolean preview, float partial, float scale) {
    for (Equipped item : equipment) {
      Assets.Entry entry = Assets.catalog.get(item.id);
      Assets.Texture texture = Assets.textures.get(item.id);
      AnimatedCosmetic cosmetic = Assets.animated.get(item.id);
      if (entry == null || texture == null || cosmetic == null) continue;
      if (!DrawRules.gek(wearer, DrawRules.Settings.current(), entry.category, cosmetic.definition, preview)) continue;
      boolean companion = cosmetic.companion;
      try {
        Instance instance = instances.get(item.id);
        if (instance == null || instance.cosmetic != cosmetic) { instance = new Instance(cosmetic, p); instances.put(item.id, instance); }
        instance.used = Viewer.ticks;
        Map<String, GekAnimation.Transform> pose = instance.pose(p, renderer.getModel(), item, partial, false, preview);
        // A suit's armour bones follow the player model's parts, during an emote too: Lunar's emote renderer hands its
        // cosmetics the player model as the last vanilla draw left it (r.a.a.f.a.a.b.f.a), and so does the mod's.
        if (!companion && cosmetic.attachment.equals("NONE")) bipedPose(cosmetic.model(instance.context), renderer.getModel(), pose);
        GekModel.Buffer mesh = instance.build(pose, visibility(p, item), null);
        Runnable place = companion ? () -> besideOwner() : () -> onBody(p, cosmetic, scale);
        Placement.Where where = companion ? Placement.Where.GUI : Placement.Where.PLAYER;
        draw(p, item, cosmetic, texture, mesh, place, where);
      } catch (RuntimeException failure) {
        if (reported.add(item.id)) Viewer.LOG.warn("Animated cosmetic " + item.id + " failed: " + failure.getClass().getSimpleName() + ": " + failure.getMessage());
      }
    }
  }

  private static boolean wears(List<Equipped> equipment, int id) {
    for (Equipped item : equipment) if (item.id == id) return true;
    return false;
  }

  /** Lunar's pet cards: one pose state and its settling model bounds per cosmetic. */
  private static final Map<Integer, Instance> alone = new HashMap<>();
  private static final Map<Integer, CardBounds> aloneBounds = new HashMap<>();

  /**
   * A card's model bounds, as Lunar settles them ({@code ui/osr/e/a/a.g}): measured again each tick until three
   * measurements in a row agree to 1% of the box's size, or 40 have been taken, then kept.
   */
  static final class CardBounds {
    float[] box;
    int taken, agreeing, tick = Integer.MIN_VALUE;

    /** Feeds this tick's measurement (ignored once settled or already fed this tick); returns the box to frame with. */
    float[] update(float[] measured, int now) {
      if (taken >= 40 || agreeing >= 3 || now == tick || measured == null) return box;
      tick = now;
      agreeing = agrees(box, measured) ? agreeing + 1 : 0;
      box = measured;
      taken++;
      return box;
    }

    static boolean agrees(float[] a, float[] b) {
      if (a == null) return false;
      float size = Math.max(b[3] - b[0], Math.max(b[4] - b[1], b[5] - b[2])), tolerance = Math.max(.001F, size * .01F);
      for (int k = 0; k < 6; k++) if (Math.abs(a[k] - b[k]) >= tolerance) return false;
      return true;
    }
  }

  /**
   * Lunar's card for a GEK cosmetic shown alone (pets, companions, wristwear, shields; {@code ui/osr/e/c/a}): the model without its wearer, turned 35
   * degrees and seen 15.5 degrees from above, the middle of its bounds on (cx, cy), at {@code h * zoom} GUI units per
   * block or smaller if it wouldn't fit the w x h card. The bounds settle over the first ticks (see {@link CardBounds}),
   * then the model moves inside a fixed frame. False until the model and texture have loaded.
   */
  static boolean drawAlone(ClientPlayerEntity p, Equipped item, double cx, double cy, double w, double h, double zoom) {
    AnimatedCosmetic cosmetic = Assets.animated.get(item.id);
    Assets.Texture texture = Assets.textures.get(item.id);
    if (cosmetic == null || texture == null) return false;
    Instance instance = alone.get(item.id);
    if (instance == null || instance.cosmetic != cosmetic) {
      instance = new Instance(cosmetic, p);
      alone.put(item.id, instance);
      aloneBounds.remove(item.id);
    }
    // Lunar's IN_COSMETIC_PLAYER_GUI: in GUI, not on the preview model.
    Map<String, GekAnimation.Transform> pose = instance.pose(p, model(p), item, 1, true, false);
    GekModel.Buffer mesh = instance.build(pose, Collections.emptySet(), null);
    GekModel.model(mesh).fill(mesh);
    float[] box = aloneBounds.computeIfAbsent(item.id, id -> new CardBounds()).update(bounds(mesh.vertices, mesh.size), Viewer.ticks);
    if (box == null) return false;
    // Lunar turns shields side-on and shows them at 0.7 of the size.
    Assets.Entry entry = Assets.catalog.get(item.id);
    boolean shield = entry != null && entry.category.equals("shields");
    double s = Placement.aloneScale(box, w, h, zoom, shield), size = h * zoom;
    // Classic wings aren't fitted: Lunar places its legacy_dragon_wings model like a cloak, at the tile's size, then
    // applies the wing renderer's own attachment with no wearer (e.e.a.i: turned 180 about Z, 1.51 down) to its
    // X-mirrored model.
    Runnable place = entry != null && entry.classicWings() ? () -> Placement.aloneWings(cx, cy, size) : () -> Placement.aloneCard(box, cx, cy, s, shield);
    // The card's mirroring turns the mesh's normals inside out, so mirror the GUI item light too: lit from the upper
    // left, as Lunar's cards are.
    GlStateManager.pushMatrix();
    GlStateManager.scalef(-1, 1, 1);
    Lighting.turnOnGui();
    GlStateManager.popMatrix();
    try {
      draw(p, item, cosmetic, texture, mesh, place, Placement.Where.GUI);
    } finally {
      Lighting.turnOff();
    }
    return true;
  }

  /** {minX, minY, minZ, maxX, maxY, maxZ} of a mesh's first {@code size} floats of vertices, or null when it has none. */
  static float[] bounds(float[] vertices, int size) {
    if (size == 0) return null;
    float[] box = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
    for (int i = 0; i < size; i += 8)
      for (int k = 0; k < 3; k++) {
        box[k] = Math.min(box[k], vertices[i + k]);
        box[k + 3] = Math.max(box[k + 3], vertices[i + k]);
      }
    return box;
  }

  /** The right-arm bones a first-person draw keeps (vanilla 1.8.9 only draws the right arm). */
  private static final Set<String> RIGHT_ARM = Set.of("armorRightArm", "bipedRightArm");

  /**
   * After vanilla's first-person arm: cosmetics that declare {@code render_first_person} (suits always do)
   * draw their right-arm geometry, or all of it when attached to the right arm.
   */
  static void renderFirstPerson(PlayerRenderer renderer, ClientPlayerEntity p) {
    for (AnimatedLayer layer : layers) if (layer.renderer == renderer) layer.firstPerson(p);
  }

  private void firstPerson(ClientPlayerEntity p) {
    List<Equipped> equipment = Viewer.visible(p.getUuid());
    if (equipment == null || hidden(p)) return;
    DrawRules.Wearer wearer = DrawRules.Wearer.of(p);
    DrawRules.Settings settings = DrawRules.Settings.current();
    Map<Integer, Instance> instances = world.computeIfAbsent(p.getUuid(), id -> new HashMap<>());
    float partial = Hooks.framePartial();
    for (Equipped item : equipment) {
      Assets.Entry entry = Assets.catalog.get(item.id);
      Assets.Texture texture = Assets.textures.get(item.id);
      AnimatedCosmetic cosmetic = Assets.animated.get(item.id);
      if (entry == null || texture == null || cosmetic == null || cosmetic.companion) continue;
      if (!DrawRules.firstPerson(wearer, settings, entry.category, cosmetic.definition, item.settings)) continue;
      try {
        Instance instance = instances.get(item.id);
        if (instance == null || instance.cosmetic != cosmetic) { instance = new Instance(cosmetic, p); instances.put(item.id, instance); }
        Map<String, GekAnimation.Transform> pose = instance.pose(p, renderer.getModel(), item, partial, false, false);
        if (cosmetic.attachment.equals("NONE")) bipedPose(cosmetic.model(instance.context), renderer.getModel(), pose);
        Set<String> only = cosmetic.attachment.equals("RIGHT_ARM") ? null : RIGHT_ARM;
        GekModel.Buffer mesh = instance.build(pose, visibility(p, item), only);
        // First person never crouches its cosmetics.
        Placement.Wearer standing = Placement.Wearer.of(p).standing();
        Runnable place = () -> attach(standing, cosmetic, .0625F);
        draw(p, item, cosmetic, texture, mesh, place, Placement.Where.FIRST_PERSON);
      } catch (RuntimeException failure) {
        if (reported.add(item.id)) Viewer.LOG.warn("First-person cosmetic " + item.id + " failed: " + failure.getClass().getSimpleName());
      }
    }
  }

  /** From the player model's space to a body-attached GEK model's origin. */
  private void onBody(ClientPlayerEntity p, AnimatedCosmetic cosmetic, float scale) {
    attach(Placement.Wearer.of(p), cosmetic, scale);
  }

  private void attach(Placement.Wearer w, AnimatedCosmetic cosmetic, float scale) {
    Placement.gekOnBody(w, cosmetic.attachment, bone(renderer.getModel(), cosmetic.attachment), scale,
        cosmetic.offsetWithChestplate);
  }

  /** Locker preview: the companion stands a block to the mannequin's side, facing the same way. */
  private static void besideOwner() {
    // Undo the player model transform (Y-down, mirrored X, 0.9375 scale), keeping the owner's facing.
    GlStateManager.translatef(0, 1.5078125F, 0);
    Placement.scale(-1F / .9375F, -1F / .9375F, 1F / .9375F);
    GlStateManager.translatef(1, 0, 0);
    Placement.scale(-1, 1, 1);
  }

  /**
   * Draws a posed mesh with the cosmetic's texture; {@code place} moves to the GEK model's origin. Lunar's emissive pass
   * on 1.8 ({@code e.h.f.a}) comes first: the glow texture in the same state and light as the base (its 1.8 draw has no
   * lightmap input), so the base covers it wherever the base is opaque. Both passes share one setup.
   */
  private static void draw(ClientPlayerEntity p, Equipped item, AnimatedCosmetic cosmetic, Assets.Texture texture, GekModel.Buffer mesh, Runnable place, Placement.Where where) {
    Assets.Texture glow = Assets.emissive.get(item.id);
    Runnable base = bind(p, cosmetic, texture);
    Placement.gekDraw(glow == null ? new Runnable[] {base} : new Runnable[] {bind(p, cosmetic, glow), base}, place,
        () -> Placement.gekModel(cosmetic.definition, Placement.Wearer.of(p), item.settings, Locker.isPet(item.id), where), mesh);
  }

  /** Binds {@code texture}'s current frame (a Mini Me's skin-tinted copy for Mini Me). */
  private static Runnable bind(ClientPlayerEntity p, AnimatedCosmetic cosmetic, Assets.Texture texture) {
    return () -> Assets.bind(cosmetic.minime ? MiniMe.texture(p, texture) : texture.step());
  }

  private static ModelPart bone(HumanoidModel m, String name) {
    switch (name) {
      case "HEAD": return m.head; case "SHOULDER": return m.body;
      case "LEFT_ARM": return m.leftArm; case "RIGHT_ARM": return m.rightArm;
      case "LEFT_LEG": return m.leftLeg; case "RIGHT_LEG": return m.rightLeg;
      default: return null;
    }
  }

  static void bipedPose(GekModel model, HumanoidModel m, Map<String, GekAnimation.Transform> pose) {
    bipedPose(model, m.head, m.body, m.rightArm, m.leftArm, m.rightLeg, m.leftLeg, pose);
  }

  /**
   * A suit's armour bones following the player model's parts (Lunar's {@code e.d.f.g.a}): each bone moved by its part's
   * pivot off the bone's rest pivot ({@code x} across, {@code y} down: x as Lunar's {@code pivot - x}, so a leg's 1.9 pivot
   * moves it 0.1 outwards) and turned to the part's angles, replacing the bone's own rotation (a pose adds to it, so its
   * rest is taken off).
   */
  static void bipedPose(GekModel model, ModelPart head, ModelPart body, ModelPart rightArm, ModelPart leftArm, ModelPart rightLeg,
      ModelPart leftLeg, Map<String, GekAnimation.Transform> pose) {
    bind(model, pose, "armorHead", head, 0, 0); bind(model, pose, "armorBody", body, 0, 0);
    bind(model, pose, "armorRightArm", rightArm, -5, 2); bind(model, pose, "armorLeftArm", leftArm, 5, 2);
    bind(model, pose, "armorRightLeg", rightLeg, -2, 12); bind(model, pose, "armorLeftLeg", leftLeg, 2, 12);
    bind(model, pose, "armorRightBoot", rightLeg, -2, 12); bind(model, pose, "armorLeftBoot", leftLeg, 2, 12);
  }
  private static void bind(GekModel model, Map<String, GekAnimation.Transform> pose, String name, ModelPart bone, float x, float y) {
    double[] rest = model.restRotation(name);
    pose.put(name, new GekAnimation.Transform(new double[]{bone.x - x, y - bone.y, bone.z},
        new double[]{Math.toDegrees(bone.rotationX) - rest[0], Math.toDegrees(bone.rotationY) - rest[1], Math.toDegrees(bone.rotationZ) - rest[2]},
        new double[]{1, 1, 1}));
  }
  /** The bones armour hides on this player (render thread only: the set is reused). */
  private static Set<String> visibility(ClientPlayerEntity p, Equipped item) {
    Set<String> hidden = HIDDEN;
    hidden.clear();
    if (p.getArmor(3) != null && !item.settings.overHelmet()) hidden.add("bipedHead");
    if (p.getArmor(2) != null && !item.settings.overChest()) { hidden.add("bipedBody"); hidden.add("bipedLeftArm"); hidden.add("bipedRightArm"); }
    if (p.getArmor(1) != null && !item.settings.overLegs()) { hidden.add("bipedLeftLeg"); hidden.add("bipedRightLeg"); }
    if (p.getArmor(0) != null && !item.settings.overBoots()) { hidden.add("armorLeftBoot"); hidden.add("armorRightBoot"); }
    return hidden;
  }
  private static final Set<String> HIDDEN = new HashSet<>();
  public boolean colorsWhenDamaged() { return false; }
}
