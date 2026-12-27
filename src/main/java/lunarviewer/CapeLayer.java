package lunarviewer;

import java.util.List;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.entity.layer.EntityRenderLayer;
import net.minecraft.client.render.model.Model;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.opengl.GL11;

final class CapeLayer implements EntityRenderLayer<ClientPlayerEntity> {
  private final ModelPart cape;

  CapeLayer() {
    cape = capeModel();
  }

  /** Vanilla's cape: a 10 x 16 x 1 box on Lunar's 22 x 17 cloak texture layout. */
  static ModelPart capeModel() {
    Model base = new Model() {};
    base.textureWidth = 22;
    base.textureHeight = 17;
    ModelPart cape = new ModelPart(base, 0, 0);
    cape.addBox(-5, 0, -1, 10, 16, 1);
    return cape;
  }

  private static ModelPart tileCape;
  /** The worn cloak's box at 0.063, as one buffer draw ({@link ModelBuffer}); null until drawn, and after a switch-off. */
  private static ModelBuffer buffer;

  private ModelBuffer buffer() {
    if (buffer == null) buffer = ModelBuffer.of(cape, .063F);
    return buffer;
  }

  /** The mod was switched off ({@link Viewer#switchTo}; render thread): the buffer goes, and comes back when next drawn. */
  static void release() {
    if (buffer != null) buffer.delete();
    buffer = null;
  }

  /** Lunar's cloak tile ({@link Placement#cloakTile}), in its cloak state. */
  static void drawAlone(Assets.Texture t, double x, double y, double w, double h, double zoom) {
    if (tileCape == null) tileCape = capeModel();
    GlStateManager.pushMatrix();
    try {
      Placement.cloakTile(x, y, w, h, zoom);
      t.withFrame(() -> cloakState(() -> tileCape.render(.063F)));
    } finally {
      GlStateManager.popMatrix();
    }
  }

  public void render(ClientPlayerEntity p, float limb, float amount, float partial, float age, float yaw, float pitch, float scale) {
    if (!Viewer.on || Viewer.visible(p.getUuid()) == null) return;
    GlGuard.run("cape layer", () -> renderDrawn(p, limb, amount, partial, age, yaw, pitch, scale));
  }

  private void renderDrawn(ClientPlayerEntity p, float limb, float amount, float partial, float age, float yaw, float pitch, float scale) {
    if (!Viewer.on) return;
    Assets.Texture t = Assets.cape(p.getUuid());
    if (t == null) return;
    CosmeticSettings settings = CosmeticSettings.DEFAULT;
    List<Equipped> shown = Viewer.visible(p.getUuid());
    if (shown != null)
      for (Equipped item : shown) {
        Assets.Entry entry = Assets.catalog.get(item.id);
        if (entry != null && entry.category.equals("cloak") && Assets.textures.containsKey(item.id)) {
          settings = item.settings;
          break;
        }
      }
    DrawRules.Cloak kind = DrawRules.cloakDraws(DrawRules.Wearer.of(p), DrawRules.Settings.current(), settings);
    if (kind == DrawRules.Cloak.CLOTH) {
      GlStateManager.pushMatrix();
      try { Placement.clothCloak(Placement.Wearer.of(p)); ClothCape.render(p, t, partial, scale); }
      finally { GlStateManager.popMatrix(); }
      return;
    }
    if (kind == DrawRules.Cloak.NONE) return;
    GlStateManager.pushMatrix();
    try {
      double dx =
          p.lastCapeX
              + (p.capeX - p.lastCapeX) * partial
              - (p.lastX + (p.x - p.lastX) * partial);
      double dy =
          p.lastCapeY
              + (p.capeY - p.lastCapeY) * partial
              - (p.lastY + (p.y - p.lastY) * partial);
      double dz =
          p.lastCapeZ
              + (p.capeZ - p.lastCapeZ) * partial
              - (p.lastZ + (p.z - p.lastZ) * partial);
      float angle = p.lastBodyYaw + (p.bodyYaw - p.lastBodyYaw) * partial;
      float walk = p.lastWalkDistance + (p.walkDistance - p.lastWalkDistance) * partial;
      staticPlacement(Placement.Wearer.of(p), dx, dy, dz, angle, walk, p.lastBob + (p.bob - p.lastBob) * partial);
      // Lunar's 20 x 32 x 2 box at 0.0315 (legacy.wrapper.util.h): vanilla's box at 0.063 a pixel, not 0.0625.
      drawStatic(() -> Assets.bind(t.step()), () -> buffer().draw());
    } finally {
      GlStateManager.popMatrix();
    }
  }

  /**
   * The static cloak's transform from the player model's space, vanilla's LayerCape with Lunar's mixin: during an emote
   * the emote's body first ({@link Placement#staticCloak}), then 0.125 back, the lean from the cape trail ({@code dx, dy,
   * dz}: trail minus position) at body yaw {@code yaw}, the walk bob, and Lunar's sneak. Vanilla clamps the rise to
   * -6..32 and floors it at -5, and the forward lean to 0..165; Lunar's mixin then clamps the forward lean to 0..150 and
   * the side lean to -20..20.
   */
  static void staticPlacement(Placement.Wearer w, double dx, double dy, double dz, float yaw, float walk, float bob) {
    Placement.staticCloak(w);
    GlStateManager.translatef(0, 0, 0.125F);
    double sin = MathHelper.sin(yaw * (float) Math.PI / 180), cos = -MathHelper.cos(yaw * (float) Math.PI / 180);
    float rise = Math.max(-5, MathHelper.clamp((float) dy * 10, -6, 32));
    float forward = MathHelper.clamp((float) (dx * sin + dz * cos) * 100, 0, 150);
    float side = MathHelper.clamp((float) (dx * cos - dz * sin) * 100, -20, 20);
    rise += MathHelper.sin(walk * 6) * 32 * bob;
    // Lunar's sneak (not during an emote): 25 more degrees, and its own translate(0, 0.142, -0.0178), which isn't in
    // vanilla 1.8.9 (LayerCape's isSneaking mixin).
    if (w.crouching()) {
      rise += 25;
      GlStateManager.translatef(0, .142F, -.0178F);
    }
    GlStateManager.rotatef(6 + forward / 2 + rise, 1, 0, 0);
    GlStateManager.rotatef(side / 2, 0, 0, 1);
    GlStateManager.rotatef(-side / 2, 0, 1, 0);
    GlStateManager.rotatef(180, 0, 1, 0);
  }

  /** The static cloak's draw ({@code legacy.wrapper.util.h.a}): {@code bind} its texture, white, then {@link #cloakState}. */
  static void drawStatic(Runnable bind, Runnable draw) {
    bind.run();
    GlStateManager.color4f(1, 1, 1, 1);
    cloakState(draw);
  }

  /**
   * Lunar's static cloak state ({@code legacy.wrapper.util.h.a}, render type {@code lunar_cloak}): culling (its box is
   * wound counter-clockwise from outside, as vanilla's), texturing, rescaled normals, no blending, alpha GREATER 0.1.
   * Only what differs is changed, and changed back afterwards ({@link GlChanges}).
   */
  static void cloakState(Runnable draw) {
    // Its matrix stack turns culling on (in whatever cull face is set), its texture state texturing; lunar_cloak's
    // rescale-normal state (r(true)).
    GlChanges state = new GlChanges().enable(GL11.GL_CULL_FACE, true).enable(GL11.GL_TEXTURE_2D, true)
        .enable(org.lwjgl.opengl.GL12.GL_RESCALE_NORMAL, true).enable(GL11.GL_BLEND, false).enable(GL11.GL_ALPHA_TEST, true)
        .alphaFunc(GL11.GL_GREATER, .1F);
    try {
      draw.run();
    } finally {
      state.restore();
    }
  }

  public boolean colorsWhenDamaged() {
    return false;
  }
}
