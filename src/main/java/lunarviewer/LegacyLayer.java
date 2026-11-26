package lunarviewer;

import com.google.gson.*;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.RenderPlayer;
import net.minecraft.client.renderer.entity.layers.LayerRenderer;
import net.minecraft.entity.player.EnumPlayerModelParts;
import org.lwjgl.opengl.GL11;

/** Lunar's legacy OBJ path: exact indexed model geometry attached to the animated player bone. */
final class LegacyLayer implements LayerRenderer<AbstractClientPlayer> {
  private final RenderPlayer renderer;

  LegacyLayer(RenderPlayer renderer) {
    this.renderer = renderer;
  }

  public void doRenderLayer(
      AbstractClientPlayer player,
      float limb,
      float amount,
      float partial,
      float age,
      float yaw,
      float pitch,
      float scale) {
    if (!Viewer.shows(player)) return;
    List<Equipped> list = Viewer.cosmetics.get(player.getUniqueID());
    if (list == null || player.isInvisible()) return;
    for (Equipped item : list) {
      Assets.Entry entry = Assets.catalog.get(item.id);
      Assets.Texture texture = Assets.textures.get(item.id);
      if (entry == null || entry.legacy == null || texture == null) continue;
      ObjMesh mesh = Assets.meshes.get(entry.modelHash());
      if (mesh == null || !LunarEmotes.rendersBodywear(player.getUniqueID())) continue;
      boolean head = entry.legacy.get("bodyPart").getAsString().equals("HEAD");
      boolean helmet = player.getCurrentArmor(3) != null,
          chestplate = player.getCurrentArmor(2) != null;
      if (head && helmet && !item.overHelmet || !head && chestplate && !item.overChest) continue;
      if ((head && helmet || !head && chestplate)
          && entry.legacy.has("showWithArmor")
          && !entry.legacy.get("showWithArmor").getAsBoolean()) continue;
      Minecraft.getMinecraft().getTextureManager().bindTexture(texture.location);
      GlStateManager.pushMatrix();
      GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
      GL11.glMatrixMode(GL11.GL_TEXTURE);
      GL11.glPushMatrix();
      GL11.glScalef(1, 1F / texture.animation.rows, 1);
      GL11.glTranslatef(0, texture.animation.frame(Viewer.ticks), 0);
      GL11.glMatrixMode(GL11.GL_MODELVIEW);
      try {
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_NORMALIZE);
        GL11.glColor4f(1, 1, 1, 1);
        if (player.isSneaking() && !LunarEmotes.rendered(player.getUniqueID())) GlStateManager.translate(0, 0.2F, 0);
        if (head) {
          EmoteAttachments.attach(player, "HEAD", renderer.getMainModel().bipedHead, scale);
          if (entry.legacy.get("cosmeticType").getAsString().equals("HATS"))
            GlStateManager.rotate(90, 0, 1, 0);
        } else EmoteAttachments.attach(player, "SHOULDER", renderer.getMainModel().bipedBody, scale);
        if (Float.isFinite(item.heightOffset) && entry.legacy.has("heightOffsetRange")) {
          JsonArray range = entry.legacy.getAsJsonArray("heightOffsetRange");
          float offset =
              Math.max(
                  range.get(0).getAsFloat(),
                  Math.min(range.get(1).getAsFloat(), item.heightOffset));
          GlStateManager.translate(0, -offset / 10, 0);
        }
        for (JsonElement element : entry.legacy.getAsJsonArray("transformations")) {
          JsonObject transform = element.getAsJsonObject(),
              values = transform.getAsJsonObject("values");
          String type = transform.get("transformType").getAsString();
          if (values.has("x")) apply(type, values);
          else {
            // Lunar applies every matching condition in enum order; armor offsets augment player
            // offsets.
            if (values.has("player")) apply(type, values.getAsJsonObject("player"));
            if (helmet && item.overHelmet && values.has("helmet"))
              apply(type, values.getAsJsonObject("helmet"));
            if (chestplate && item.overChest && values.has("chestplate"))
              apply(type, values.getAsJsonObject("chestplate"));
            if (!helmet
                && player.isWearing(EnumPlayerModelParts.HAT)
                && item.overSkin
                && values.has("skin_layer")) apply(type, values.getAsJsonObject("skin_layer"));
          }
        }
        mesh.render();
      } finally {
        GL11.glMatrixMode(GL11.GL_TEXTURE);
        GL11.glPopMatrix();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPopAttrib();
        GlStateManager.popMatrix();
      }
    }
  }

  private static void apply(String type, JsonObject value) {
    float x = value.get("x").getAsFloat(),
        y = value.get("y").getAsFloat(),
        z = value.get("z").getAsFloat();
    switch (type) {
      case "translate":
        GlStateManager.translate(x, y, z);
        break;
      case "scale":
        GlStateManager.scale(x, y, z);
        break;
      case "rotate":
        GlStateManager.rotate(value.get("angle").getAsFloat(), x, y, z);
        break;
      default:
        break;
    }
  }

  public boolean shouldCombineTextures() {
    return false;
  }
}
