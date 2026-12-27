package lunarviewer;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.entity.PlayerRenderer;
import net.minecraft.client.render.entity.layer.EntityRenderLayer;
import net.minecraft.client.render.platform.GLX;
import net.minecraft.client.render.platform.GlStateManager;
import org.lwjgl.opengl.GL11;

/** Lunar's legacy OBJ path: exact indexed model geometry attached to the animated player bone. */
final class LegacyLayer implements EntityRenderLayer<ClientPlayerEntity> {
  private final PlayerRenderer renderer;

  LegacyLayer(PlayerRenderer renderer) {
    this.renderer = renderer;
  }

  public void render(ClientPlayerEntity player, float limb, float amount, float partial, float age, float yaw, float pitch, float scale) {
    if (!Viewer.on || Viewer.visible(player.getUuid()) == null) return;
    GlGuard.run("legacy layer", () -> renderDrawn(player, limb, amount, partial, age, yaw, pitch, scale));
  }

  private void renderDrawn(ClientPlayerEntity player, float limb, float amount, float partial, float age, float yaw, float pitch, float scale) {
    if (!Viewer.on) return;
    // What they wear first: it's null for most players, and cheaper than the hidden check's Wearer.
    List<Equipped> list = Viewer.visible(player.getUuid());
    if (list == null || AnimatedLayer.hidden(player)) return;
    DrawRules.Wearer rules = DrawRules.Wearer.of(player);
    for (Equipped item : list) {
      Assets.Entry entry = Assets.catalog.get(item.id);
      Assets.Texture texture = Assets.textures.get(item.id);
      if (entry == null || entry.legacy == null || texture == null) continue;
      ObjMesh mesh = Assets.meshes.get(entry.modelHash());
      if (mesh == null) continue;
      // During an emote Lunar keeps hat-type items and BODY-part items (e.e.b.e; the emote's bodywear flag only counts
      // from Minecraft 1.12 on), and armour in the item's slot hides it unless allowed (DrawRules.legacy).
      if (!DrawRules.legacy(rules, entry.category, entry.legacy, item.settings)) continue;
      Placement.Wearer wearer = Placement.Wearer.of(player);
      drawOnBody(() -> Assets.bind(texture.step()),
          () -> Placement.legacyOnBody(entry.legacy, mesh.bounds, hatType(entry.category), wearer, item.settings,
              LunarConfig.scaleHatWithHeadwear, renderer.getModel().head, renderer.getModel().body, scale),
          mesh::render);
    }
  }

  /**
   * One legacy draw on a player: {@code bind} its texture, Lunar's {@code lunar_cosmetic} state ({@code c.f.h.a.b.f},
   * drawn by {@code util.j.d}), {@code place} at the model, then the {@code mesh}. The state and matrix come back after,
   * except the colour, which Lunar leaves white.
   */
  static void drawOnBody(Runnable bind, Runnable place, Runnable mesh) {
    bind.run();
    GlStateManager.pushMatrix();
    // Lunar's lunar_cosmetic (c.f.h.a.b.f): entity cutout at 0.1 with translucent blending, no culling, diffuse
    // lighting, the lightmap and smooth shading. Only what differs is changed and put back (GlChanges).
    boolean lightmap = GlCache.textureOn(1);
    // Lunar's lightmap state turns it on only when it's off, and back off after.
    if (!lightmap) Minecraft.getInstance().gameRenderer.enableLightMap();
    GlChanges state = new GlChanges();
    try {
      // Its texture state turns texturing on; its rescale-normal state (r(true)), not GL_NORMALIZE.
      state.enable(GL11.GL_TEXTURE_2D, true).enable(GL11.GL_BLEND, true)
          .blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA)
          .enable(GL11.GL_ALPHA_TEST, true).alphaFunc(GL11.GL_GREATER, .1F).enable(GL11.GL_LIGHTING, true)
          .shadeModel(GL11.GL_SMOOTH).enable(GL11.GL_CULL_FACE, false).enable(org.lwjgl.opengl.GL12.GL_RESCALE_NORMAL, true);
      // White (util.j.d's colour, then its reset), through GlStateManager, and left so.
      GlStateManager.color4f(1, 1, 1, 1);
      place.run();
      mesh.run();
    } finally {
      state.restore();
      if (!lightmap) Minecraft.getInstance().gameRenderer.disableLightMap();
      GlStateManager.popMatrix();
    }
  }

  /** Lunar's tile for a legacy model alone (see {@link Placement#legacyTile}). */
  static void drawAlone(Assets.Entry entry, Assets.Texture texture, ObjMesh mesh, double x, double y, double w, double h, double zoom) {
    GlStateManager.pushMatrix();
    try {
      Placement.legacyTile(entry.legacy.onHead(), mesh.bounds, x, y, w, h, zoom);
      texture.withFrame(mesh::render);
    } finally {
      GlStateManager.popMatrix();
    }
  }

  /** Lunar's cosmetic types that render as hats (hats, bandannas, glasses, masks). */
  static boolean hatType(String category) {
    return CosmeticType.of(category).filter(type -> type == CosmeticType.HEADWEAR || type.parent == CosmeticType.HEADWEAR).isPresent();
  }

  public boolean colorsWhenDamaged() {
    return false;
  }
}
