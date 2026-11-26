package lunarviewer;

import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.model.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.layers.LayerRenderer;
import net.minecraft.util.MathHelper;
import org.lwjgl.opengl.GL11;

final class CapeLayer implements LayerRenderer<AbstractClientPlayer> {
  private final ModelRenderer cape;

  CapeLayer() {
    ModelBase base = new ModelBase() {};
    base.textureWidth = 22;
    base.textureHeight = 17;
    cape = new ModelRenderer(base, 0, 0);
    cape.addBox(-5, 0, -1, 10, 16, 1);
  }

  public void doRenderLayer(
      AbstractClientPlayer p,
      float limb,
      float amount,
      float partial,
      float age,
      float yaw,
      float pitch,
      float scale) {
    if (!Viewer.shows(p)) return;
    Assets.Texture t = Assets.cape(p.getUniqueID());
    if (t == null || p.isInvisible() || !LunarEmotes.rendersCloak(p.getUniqueID())) return;
    for (Equipped item : Viewer.cosmetics.get(p.getUniqueID())) {
      Assets.Entry entry = Assets.catalog.get(item.id);
      if (entry == null || !entry.category.equals("cloak") || !Assets.textures.containsKey(item.id)) continue;
      if (item.cloth) {
        GlStateManager.pushMatrix();
        try { EmoteAttachments.attach(p, "SHOULDER", null, scale); ClothCape.render(p, t, partial, scale); }
        finally { GlStateManager.popMatrix(); }
        return;
      }
      break;
    }
    net.minecraft.client.Minecraft.getMinecraft().getTextureManager().bindTexture(t.location);
    GlStateManager.color(1, 1, 1, 1);
    GlStateManager.pushMatrix();
    GL11.glMatrixMode(GL11.GL_TEXTURE);
    GL11.glPushMatrix();
    GL11.glScalef(1, 1F / t.animation.rows, 1);
    GL11.glTranslatef(0, t.animation.frame(Viewer.ticks), 0);
    GL11.glMatrixMode(GL11.GL_MODELVIEW);
    try {
      EmoteAttachments.attach(p, "SHOULDER", null, scale);
      GlStateManager.translate(0, 0, 0.125F);
      double dx =
          p.prevChasingPosX
              + (p.chasingPosX - p.prevChasingPosX) * partial
              - (p.prevPosX + (p.posX - p.prevPosX) * partial);
      double dy =
          p.prevChasingPosY
              + (p.chasingPosY - p.prevChasingPosY) * partial
              - (p.prevPosY + (p.posY - p.prevPosY) * partial);
      double dz =
          p.prevChasingPosZ
              + (p.chasingPosZ - p.prevChasingPosZ) * partial
              - (p.prevPosZ + (p.posZ - p.prevPosZ) * partial);
      float angle = p.prevRenderYawOffset + (p.renderYawOffset - p.prevRenderYawOffset) * partial;
      double sin = MathHelper.sin(angle * (float) Math.PI / 180),
          cos = -MathHelper.cos(angle * (float) Math.PI / 180);
      float rise = MathHelper.clamp_float((float) dy * 10, -6, 32);
      float forward = Math.max(0, (float) (dx * sin + dz * cos) * 100);
      float side = (float) (dx * cos - dz * sin) * 100;
      float walk =
          p.prevDistanceWalkedModified
              + (p.distanceWalkedModified - p.prevDistanceWalkedModified) * partial;
      rise +=
          MathHelper.sin(walk * 6)
              * 32
              * (p.prevCameraYaw + (p.cameraYaw - p.prevCameraYaw) * partial);
      if (p.isSneaking()) {
        rise += 25;
        GlStateManager.translate(0, 0.142F, -0.0178F);
      }
      GlStateManager.rotate(6 + forward / 2 + rise, 1, 0, 0);
      GlStateManager.rotate(side / 2, 0, 0, 1);
      GlStateManager.rotate(-side / 2, 0, 1, 0);
      GlStateManager.rotate(180, 0, 1, 0);
      cape.render(0.0625F);
    } finally {
      GL11.glMatrixMode(GL11.GL_TEXTURE);
      GL11.glPopMatrix();
      GL11.glMatrixMode(GL11.GL_MODELVIEW);
      GlStateManager.popMatrix();
    }
  }

  public boolean shouldCombineTextures() {
    return false;
  }
}
