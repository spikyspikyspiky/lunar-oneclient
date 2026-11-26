package lunarviewer;

import net.minecraft.client.*;
import net.minecraft.client.gui.*;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

public final class Hooks {
  private static float partial;
  private static final ResourceLocation LOGO = new ResourceLocation("lunarviewer", "logo.png");
  private static final ResourceLocation PLUS = new ResourceLocation("lunarviewer", "plus.png");

  public static void partial(float value) { partial = value; }
  public static boolean emote(Entity entity) {
    return entity instanceof net.minecraft.client.entity.AbstractClientPlayer
        && Viewer.shows(entity)
        && LunarEmotes.renderModel((net.minecraft.client.entity.AbstractClientPlayer) entity, partial);
  }
  public static boolean emoteArmor(Entity entity) { return LunarEmotes.rendered(entity.getUniqueID()); }

  public static boolean emoteHeldItem(Entity entity) {
    return LunarEmotes.rendered(entity.getUniqueID()) && LunarEmotes.heldItemScale(entity.getUniqueID()) == 0;
  }

  /** True when a Lunar cape replaces the vanilla (or another mod's) cape for this player. */
  public static boolean customCape(Entity entity) { return Viewer.shows(entity) && Assets.cape(entity.getUniqueID()) != null; }

  public static String tab(String original, NetworkPlayerInfo info) {
    Badges.Logo c = LunarConfig.showIcons ? Viewer.logos.get(info.getGameProfile().getId()) : null;
    return c == null
        ? original
        : "\ue000" + info.getGameProfile().getId().toString() + "\ue001" + original;
  }

  public static boolean marked(String s) {
    return s != null && s.length() >= 38 && s.charAt(0) == '\ue000' && s.charAt(37) == '\ue001';
  }

  public static int width(FontRenderer f, String s) {
    Badges.Logo logo = logo(s);
    return (logo == null ? 10 : logo.width()) + f.getStringWidth(s.substring(38));
  }

  public static int text(FontRenderer f, String s, float x, float y, int color, boolean shadow) {
    Badges.Logo logo = logo(s);
    GlStateManager.pushMatrix();
    GlStateManager.translate(x, y, 0);
    if (logo != null) decoration(0, 0, logo);
    GlStateManager.popMatrix();
    return f.drawString(s.substring(38), x + (logo == null ? 10 : logo.width()), y, color, shadow);
  }

  private static Badges.Logo logo(String s) {
    try { return Viewer.logos.get(java.util.UUID.fromString(s.substring(1, 37))); }
    catch (IllegalArgumentException invalid) { return null; }
  }

  public static void addLayer(RenderPlayer player) {
    lunarviewer.mixin.RendererLivingEntityAccessor layers = (lunarviewer.mixin.RendererLivingEntityAccessor) player;
    layers.lunarviewer$addLayer(new CapeLayer());
    layers.lunarviewer$addLayer(new LegacyLayer(player));
    layers.lunarviewer$addLayer(new AnimatedLayer(player));
  }

  private static void decoration(int x, int y, Badges.Logo logo) {
    icon(LOGO, x, y, 8, logo.color, 0, 1);
    if (logo.plus != 0) {
      GlStateManager.pushMatrix(); GlStateManager.translate(0, .5F, 0);
      icon(PLUS, x + 5, y + 1, 3, logo.plus, 0, 1);
      GlStateManager.popMatrix();
    }
    Assets.Texture badge = Badges.textures.get(logo.badge);
    if (badge != null) icon(badge.location, x + 9, y, 8, 0xffffff, badge.animation.frame(Viewer.ticks), badge.animation.rows);
  }

  private static void icon(ResourceLocation texture, int x, int y, int size, int color, int frame, int rows) {
    int old = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
    GL11.glPushAttrib(
        GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_TEXTURE_BIT | GL11.GL_CURRENT_BIT);
    try {
      Minecraft.getMinecraft().getTextureManager().bindTexture(texture);
      GL11.glEnable(GL11.GL_TEXTURE_2D);
      GL11.glEnable(GL11.GL_BLEND);
      GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
      GL11.glColor4f(
          (color >> 16 & 255) / 255F, (color >> 8 & 255) / 255F, (color & 255) / 255F, 1);
      Gui.drawModalRectWithCustomSizedTexture(x, y, 0, frame * size, size, size, size, size * rows);
    } finally {
      GL11.glPopAttrib();
      GlStateManager.bindTexture(old);
    }
  }

  public static void name(Entity e, String label, double x, double y, double z, int distance) {
    Badges.Logo logo = LunarConfig.showIcons ? Viewer.logos.get(e.getUniqueID()) : null;
    Minecraft mc = Minecraft.getMinecraft();
    if (!label.equals(e.getDisplayName().getFormattedText())
        || logo == null
        || mc.thePlayer == null
        || e.isInvisible()
        || e.getDistanceSqToEntity(mc.thePlayer) > distance * distance) return;
    RenderManager rm = mc.getRenderManager();
    GlStateManager.pushMatrix();
    GL11.glPushAttrib(
        GL11.GL_ENABLE_BIT
            | GL11.GL_COLOR_BUFFER_BIT
            | GL11.GL_DEPTH_BUFFER_BIT
            | GL11.GL_TEXTURE_BIT
            | GL11.GL_CURRENT_BIT);
    try {
      // Match vanilla's label origin and left edge, including formatting/rank text.
      GlStateManager.translate(x, y + e.height + 0.5, z);
      GlStateManager.rotate(-rm.playerViewY, 0, 1, 0);
      GlStateManager.rotate(rm.playerViewX, 1, 0, 0);
      GlStateManager.scale(-0.02666667F, -0.02666667F, 0.02666667F);
      GL11.glDisable(GL11.GL_LIGHTING);
      GL11.glDepthMask(false);
      int labelLeft = -mc.fontRendererObj.getStringWidth(label) / 2;
      decoration(labelLeft - logo.width(), label.equals("deadmau5") ? -10 : 0, logo);
    } finally {
      GL11.glPopAttrib();
      GlStateManager.popMatrix();
    }
  }
}
