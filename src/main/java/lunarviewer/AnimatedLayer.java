package lunarviewer;

import com.google.gson.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.model.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.RenderPlayer;
import net.minecraft.client.renderer.entity.layers.LayerRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.player.EnumPlayerModelParts;
import net.minecraft.util.MathHelper;
import org.lwjgl.opengl.GL11;

/** Gecko model geometry, controller motion, vanilla biped poses and emissive texture passes. */
final class AnimatedLayer implements LayerRenderer<AbstractClientPlayer> {
  private static final Set<AnimatedLayer> layers = Collections.newSetFromMap(new WeakHashMap<AnimatedLayer, Boolean>());
  private final RenderPlayer renderer;
  private final Map<UUID, Map<Integer, Instance>> players = new HashMap<>();
  private final Set<Integer> reported = new HashSet<>();
  private int cleaned;

  private static final class Instance {
    final AnimatedCosmetic cosmetic;
    final AnimatedCosmetic.Playback playback;
    final PlayerAnimationContext context = new PlayerAnimationContext();
    final Companion companion;
    Instance(AnimatedCosmetic cosmetic, AbstractClientPlayer owner) {
      this.cosmetic = cosmetic; playback = cosmetic.new Playback();
      companion = AnimatedCosmetic.text(cosmetic.definition, "type", "").equals("companion") ? new Companion(owner, cosmetic.definition) : null;
      context.companion = companion;
    }
  }

  AnimatedLayer(RenderPlayer renderer) { this.renderer = renderer; layers.add(this); }

  static void clear() { for (AnimatedLayer layer : layers) layer.players.clear(); }

  /** Existing companions continue moving when their owner is outside the camera frustum. */
  static void tickCompanions() {
    Minecraft mc = Minecraft.getMinecraft();
    for (AnimatedLayer layer : layers) {
      layer.players.keySet().retainAll(Viewer.cosmetics.keySet());
      for (Map.Entry<UUID, Map<Integer, Instance>> player : layer.players.entrySet()) {
        net.minecraft.entity.player.EntityPlayer entity = mc.theWorld.getPlayerEntityByUUID(player.getKey());
        if (!(entity instanceof AbstractClientPlayer)) continue;
        List<Equipped> equipped = Viewer.cosmetics.get(player.getKey());
        if (equipped == null) continue;
        for (Equipped item : equipped) {
          Instance instance = player.getValue().get(item.id);
          if (instance == null || instance.companion == null) continue;
          try {
            instance.context.update((AbstractClientPlayer) entity, layer.renderer.getMainModel(), item, instance.cosmetic, 0);
            instance.companion.tick((AbstractClientPlayer) entity, instance.context.evaluator);
          } catch (RuntimeException failure) {
            if (layer.reported.add(item.id)) System.err.println("[Lunar viewer] Companion " + item.id + " update failed: " + failure.getClass().getSimpleName());
          }
        }
      }
    }
  }

  public void doRenderLayer(AbstractClientPlayer p, float limb, float amount, float partial,
      float age, float yaw, float pitch, float scale) {
    if (Viewer.ticks - cleaned >= 20) { players.keySet().retainAll(Viewer.cosmetics.keySet()); cleaned = Viewer.ticks; }
    List<Equipped> equipment = Viewer.cosmetics.get(p.getUniqueID());
    if (equipment == null || p.isInvisible() || !Viewer.shows(p)) return;
    Map<Integer, Instance> instances = players.computeIfAbsent(p.getUniqueID(), id -> new HashMap<>());
    Set<Integer> active = new HashSet<>();
    for (Equipped item : equipment) active.add(item.id);
    instances.keySet().retainAll(active);
    for (Equipped item : equipment) {
      Assets.Entry entry = Assets.catalog.get(item.id);
      Assets.Texture texture = Assets.textures.get(item.id);
      if (entry == null || texture == null) continue;
      if (!entry.gek && entry.category.equals("dragon_wings")) {
        if (!LunarEmotes.rendersWings(p.getUniqueID())) continue;
        GlStateManager.pushMatrix();
        try { EmoteAttachments.attach(p, "SHOULDER", renderer.getMainModel().bipedBody, scale); ClassicWings.render(p, texture, partial); }
        finally { GlStateManager.popMatrix(); }
        continue;
      }
      AnimatedCosmetic cosmetic = Assets.animated.get(item.id);
      if (cosmetic == null) continue;
      boolean emoting = LunarEmotes.rendered(p.getUniqueID());
      if (emoting && cosmetic.definition.has("show_during_emote") && !cosmetic.definition.get("show_during_emote").getAsBoolean()) continue;
      try {
        Instance instance = instances.get(item.id);
        if (instance == null || instance.cosmetic != cosmetic) { instance = new Instance(cosmetic, p); instances.put(item.id, instance); }
        instance.context.update(p, renderer.getMainModel(), item, cosmetic, partial);
        if (instance.companion != null) { instance.companion.tick(p, instance.context.evaluator); instance.companion.queries(instance.context, partial); }
        String clip = instance.companion == null ? null : instance.companion.animation(instance.context.evaluator);
        Map<String, GekAnimation.Transform> pose = instance.playback.sample(clip, (p.ticksExisted + partial) / 20.0, instance.context.evaluator);
        Set<String> hidden = new HashSet<>();
        if (instance.companion == null && cosmetic.attachment.equals("NONE")) bipedPose(renderer.getMainModel(), pose);
        visibility(p, item, hidden);
        Map<String, double[]> overrides = emoting && instance.companion == null && cosmetic.attachment.equals("NONE")
            ? EmoteAttachments.armor(p.getUniqueID()) : Collections.emptyMap();
        GekModel.Mesh mesh = cosmetic.model(instance.context.evaluator).mesh(pose, hidden, overrides);
        render(p, item, cosmetic, texture, mesh, scale, instance.companion, partial);
        Assets.Texture glow = Assets.emissive.get(item.id);
        if (glow != null) {
          int unit = GL11.glGetInteger(org.lwjgl.opengl.GL13.GL_ACTIVE_TEXTURE);
          org.lwjgl.opengl.GL13.glActiveTexture(OpenGlHelper.lightmapTexUnit);
          java.nio.FloatBuffer coordinates = org.lwjgl.BufferUtils.createFloatBuffer(4);
          GL11.glGetFloat(GL11.GL_CURRENT_TEXTURE_COORDS, coordinates);
          org.lwjgl.opengl.GL13.glActiveTexture(unit);
          float oldX = coordinates.get(0), oldY = coordinates.get(1);
          GL11.glPushAttrib(GL11.GL_ENABLE_BIT);
          try {
            GL11.glDisable(GL11.GL_LIGHTING);
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240, 240);
            render(p, item, cosmetic, glow, mesh, scale, instance.companion, partial);
          } finally { OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, oldX, oldY); GL11.glPopAttrib(); }
        }
      } catch (RuntimeException failure) {
        if (reported.add(item.id)) System.err.println("[Lunar viewer] Animated cosmetic " + item.id + " failed: " + failure.getClass().getSimpleName() + ": " + failure.getMessage());
      }
    }
  }

  private void render(AbstractClientPlayer p, Equipped item, AnimatedCosmetic cosmetic, Assets.Texture texture, GekModel.Mesh mesh, float scale, Companion companion, float partial) {
    int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
    GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT | GL11.GL_DEPTH_BUFFER_BIT);
    GlStateManager.pushMatrix();
    GL11.glMatrixMode(GL11.GL_TEXTURE); GL11.glPushMatrix();
    GL11.glScalef(1, 1F / texture.animation.rows, 1); GL11.glTranslatef(0, texture.animation.frame(Viewer.ticks), 0);
    GL11.glMatrixMode(GL11.GL_MODELVIEW);
    try {
      Minecraft.getMinecraft().getTextureManager().bindTexture(AnimatedCosmetic.text(cosmetic.definition, "special_cosmetic_type", "").equals("minime")
          ? MiniMe.texture(p, texture) : texture.location);
      GL11.glEnable(GL11.GL_BLEND); GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
      GL11.glDisable(GL11.GL_CULL_FACE); GL11.glEnable(GL11.GL_NORMALIZE); GL11.glColor4f(1, 1, 1, 1);
      if (companion == null) {
        if (p.isSneaking() && !LunarEmotes.rendered(p.getUniqueID())) GlStateManager.translate(0, .2F, 0);
        ModelRenderer attached = bone(renderer.getMainModel(), cosmetic.attachment);
        if (attached != null) EmoteAttachments.attach(p, cosmetic.attachment, attached, scale);
        GlStateManager.translate(0, 1.51F, 0);
        // Lunar uses Rz(180) over an X-reflected Gecko bake. Raw geometry is therefore Y-reflected.
        GlStateManager.scale(1, -1, 1);
      } else {
        // Remove the owner's model transform before positioning an independently moving companion.
        GlStateManager.translate(0, 1.5078125F, 0);
        GlStateManager.scale(-1F / .9375F, -1F / .9375F, 1F / .9375F);
        float bodyYaw = p.prevRenderYawOffset + MathHelper.wrapAngleTo180_float(p.renderYawOffset - p.prevRenderYawOffset) * partial;
        GlStateManager.rotate(bodyYaw - 180, 0, 1, 0);
        GlStateManager.translate(companion.prevPosX + (companion.posX - companion.prevPosX) * partial - (p.lastTickPosX + (p.posX - p.lastTickPosX) * partial),
            companion.prevPosY + (companion.posY - companion.prevPosY) * partial - (p.lastTickPosY + (p.posY - p.lastTickPosY) * partial),
            companion.prevPosZ + (companion.posZ - companion.prevPosZ) * partial - (p.lastTickPosZ + (p.posZ - p.lastTickPosZ) * partial));
        GlStateManager.rotate(180 - (companion.prevRotationYaw + MathHelper.wrapAngleTo180_float(companion.rotationYaw - companion.prevRotationYaw) * partial), 0, 1, 0);
        GlStateManager.scale(-1, 1, 1);
      }
      transformations(cosmetic.definition, p, item);
      if (item.flipArm) GlStateManager.scale(-1, 1, 1);
      GlStateManager.scale(1F / 16, 1F / 16, 1F / 16);
      WorldRenderer out = Tessellator.getInstance().getWorldRenderer();
      out.begin(GL11.GL_TRIANGLES, DefaultVertexFormats.POSITION_TEX_NORMAL);
      for (int i = 0; i < mesh.vertices.length; i += 8)
        out.pos(mesh.vertices[i], mesh.vertices[i + 1], mesh.vertices[i + 2])
            .tex(mesh.vertices[i + 3], mesh.vertices[i + 4]).normal(mesh.vertices[i + 5], mesh.vertices[i + 6], mesh.vertices[i + 7]).endVertex();
      Tessellator.getInstance().draw();
    } finally {
      GL11.glMatrixMode(GL11.GL_TEXTURE); GL11.glPopMatrix(); GL11.glMatrixMode(GL11.GL_MODELVIEW);
      GlStateManager.popMatrix(); GL11.glPopAttrib(); GlStateManager.bindTexture(previous);
    }
  }

  private static ModelRenderer bone(ModelBiped m, String name) {
    switch (name) {
      case "HEAD": return m.bipedHead; case "SHOULDER": return m.bipedBody;
      case "LEFT_ARM": return m.bipedLeftArm; case "RIGHT_ARM": return m.bipedRightArm;
      case "LEFT_LEG": return m.bipedLeftLeg; case "RIGHT_LEG": return m.bipedRightLeg;
      default: return null;
    }
  }

  static void bipedPose(ModelBiped m, Map<String, GekAnimation.Transform> pose) {
    bind(pose, "armorHead", m.bipedHead, 0, 0); bind(pose, "armorBody", m.bipedBody, 0, 0);
    bind(pose, "armorRightArm", m.bipedRightArm, -5, 2); bind(pose, "armorLeftArm", m.bipedLeftArm, 5, 2);
    bind(pose, "armorRightLeg", m.bipedRightLeg, -2, 12); bind(pose, "armorLeftLeg", m.bipedLeftLeg, 2, 12);
    bind(pose, "armorRightBoot", m.bipedRightLeg, -2, 12); bind(pose, "armorLeftBoot", m.bipedLeftLeg, 2, 12);
  }
  private static void bind(Map<String, GekAnimation.Transform> pose, String name, ModelRenderer bone, float x, float y) {
    pose.put(name, new GekAnimation.Transform(new double[]{x - bone.rotationPointX, y - bone.rotationPointY, bone.rotationPointZ},
        new double[]{Math.toDegrees(bone.rotateAngleX), Math.toDegrees(bone.rotateAngleY), Math.toDegrees(bone.rotateAngleZ)}, new double[]{1, 1, 1}));
  }
  private static void visibility(AbstractClientPlayer p, Equipped item, Set<String> hidden) {
    if (p.getCurrentArmor(3) != null && !item.overHelmet) hidden.add("bipedHead");
    if (p.getCurrentArmor(2) != null && !item.overChest) { hidden.add("bipedBody"); hidden.add("bipedLeftArm"); hidden.add("bipedRightArm"); }
    if (p.getCurrentArmor(1) != null && !item.overLegs) { hidden.add("bipedLeftLeg"); hidden.add("bipedRightLeg"); }
    if (p.getCurrentArmor(0) != null && !item.overBoots) { hidden.add("armorLeftBoot"); hidden.add("armorRightBoot"); }
  }
  private static void transformations(JsonObject definition, AbstractClientPlayer p, Equipped item) {
    if (!definition.has("transformations")) return;
    for (JsonElement element : definition.getAsJsonArray("transformations")) {
      JsonObject t = element.getAsJsonObject(), values = t.getAsJsonObject("values");
      if (values == null) continue;
      if (values.has("x")) apply(t, values);
      else {
        if (values.has("player")) apply(t, values.getAsJsonObject("player"));
        if (item.overHelmet && p.getCurrentArmor(3) != null && values.has("helmet")) apply(t, values.getAsJsonObject("helmet"));
        if (item.overChest && p.getCurrentArmor(2) != null && values.has("chestplate")) apply(t, values.getAsJsonObject("chestplate"));
        if (item.overLegs && p.getCurrentArmor(1) != null && values.has("leggings")) apply(t, values.getAsJsonObject("leggings"));
        if (item.overBoots && p.getCurrentArmor(0) != null && values.has("boots")) apply(t, values.getAsJsonObject("boots"));
        if (item.overSkin && p.isWearing(EnumPlayerModelParts.HAT) && values.has("skin_layer")) apply(t, values.getAsJsonObject("skin_layer"));
      }
    }
  }
  private static void apply(JsonObject t, JsonObject v) {
    float x = v.get("x").getAsFloat(), y = v.get("y").getAsFloat(), z = v.get("z").getAsFloat();
    switch (t.get("transformType").getAsString()) {
      case "translate": GlStateManager.translate(-x, y, z); break;
      case "scale": GlStateManager.scale(x, y, z); break;
      case "rotate": GlStateManager.rotate(v.get("angle").getAsFloat(), x, -y, -z); break;
      default: throw new IllegalArgumentException("Unknown cosmetic transform");
    }
  }
  public boolean shouldCombineTextures() { return false; }
}
