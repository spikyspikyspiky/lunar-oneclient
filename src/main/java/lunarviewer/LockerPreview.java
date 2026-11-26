package lunarviewer;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.client.renderer.*;
import org.lwjgl.opengl.GL11;

/** Local previews temporarily replace only this draw's cosmetic list, then restore it. */
final class LockerPreview {
  private static PreviewPlayer model;

  private static final class PreviewPlayer extends net.minecraft.client.entity.EntityOtherPlayerMP {
    net.minecraft.util.ResourceLocation skin =
        new net.minecraft.util.ResourceLocation("lunarviewer:skins/astronaut_dark.png");
    String type = "default";

    PreviewPlayer(net.minecraft.world.World world) {
      super(
          world, new com.mojang.authlib.GameProfile(new UUID(0, 0x4c554e4152L), "Locker Preview"));
    }

    public net.minecraft.util.ResourceLocation getLocationSkin() {
      return skin;
    }

    public String getSkinType() {
      return type;
    }
  }

  private static AbstractClientPlayer player() {
    Minecraft mc = Minecraft.getMinecraft();
    if (mc.theWorld == null) return null;
    if (model == null || model.worldObj != mc.theWorld) model = new PreviewPlayer(mc.theWorld);
    model.ticksExisted = Viewer.ticks;
    return model;
  }

  static void drawSkin(
      net.minecraft.util.ResourceLocation texture, boolean slim, int x, int y, int size) {
    PreviewPlayer player = (PreviewPlayer) player();
    if (player == null || texture == null) return;
    net.minecraft.util.ResourceLocation old = player.skin;
    String type = player.type;
    GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
    try {
      player.skin = texture;
      player.type = slim ? "slim" : "default";
      GuiInventory.drawEntityOnScreen(x, y, size, 0, 0, player);
    } finally {
      player.skin = old;
      player.type = type;
      GL11.glPopAttrib();
      GlStateManager.color(1, 1, 1, 1);
    }
  }

  static void draw(Locker.Item item, int centerX, int feetY, int size, float elapsed) {
    AbstractClientPlayer player = player();
    if (player == null) return;
    Locker.requestPreview(item);
    GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
    try {
      if (item.kind == Locker.Kind.EMOTE) {
        GL11.glPushMatrix();
        try {
          GL11.glTranslated(centerX, feetY, 100);
          GL11.glScaled(size, -size, size);
          GL11.glRotated(180, 0, 1, 0);
          RenderHelper.enableStandardItemLighting();
          GL11.glScaled(-.9375, -.9375, .9375);
          GL11.glTranslated(0, -1.5078125, 0);
          if (!LunarEmotes.preview(item.id, player, elapsed))
            LockerUi.centered("Loading...", 0, 0, 8, LockerUi.MUTED);
        } finally {
          GL11.glPopMatrix();
          RenderHelper.disableStandardItemLighting();
        }
      } else if (item.kind == Locker.Kind.COSMETIC) {
        UUID id = player.getUniqueID();
        List<Equipped> previous = Viewer.cosmetics.get(id);
        try {
          Viewer.cosmetics.put(id, Locker.previewEquipment(item));
          GuiInventory.drawEntityOnScreen(centerX, feetY, size, 0, 0, player);
        } finally {
          if (previous == null) Viewer.cosmetics.remove(id);
          else Viewer.cosmetics.put(id, previous);
        }
      } else if (item.kind == Locker.Kind.BADGE) {
        Assets.Texture badge = Badges.textures.get(item.id);
        if (badge != null)
          LockerUi.texture(
              badge.location,
              centerX - size / 2d,
              feetY - size * 1.7,
              size,
              size,
              badge.animation.frame(Viewer.ticks) / (double) badge.animation.rows,
              1d / badge.animation.rows);
      } else LockerUi.centered("JAM", centerX, feetY - size, 18, LockerUi.ACCENT);
    } finally {
      GL11.glPopAttrib();
      GlStateManager.color(1, 1, 1, 1);
    }
  }
}
