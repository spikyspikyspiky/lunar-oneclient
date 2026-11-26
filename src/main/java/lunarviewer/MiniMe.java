package lunarviewer;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/** Mini-Me models reserve the first 64x64 pixels of their texture for the owner's skin. */
final class MiniMe {
  private static final Map<UUID, Map<String, ResourceLocation>> cache = new HashMap<>();

  static ResourceLocation texture(AbstractClientPlayer player, Assets.Texture base) {
    Map<String, ResourceLocation> textures = cache.computeIfAbsent(player.getUniqueID(), ignored -> new HashMap<>());
    String key = base.location + "/" + player.getLocationSkin();
    ResourceLocation found = textures.get(key);
    if (found != null) return found;
    int binding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
    try {
      BufferedImage image = compose(read(base.location), read(player.getLocationSkin()));
      ResourceLocation location = Minecraft.getMinecraft().getTextureManager().getDynamicTextureLocation("lunarviewer/minime", new DynamicTexture(image));
      textures.put(key, location);
      return location;
    } finally { GlStateManager.bindTexture(binding); }
  }

  static void retain(Set<UUID> players) {
    Iterator<Map.Entry<UUID, Map<String, ResourceLocation>>> entries = cache.entrySet().iterator();
    while (entries.hasNext()) {
      Map.Entry<UUID, Map<String, ResourceLocation>> entry = entries.next();
      if (players.contains(entry.getKey())) continue;
      for (ResourceLocation texture : entry.getValue().values()) Minecraft.getMinecraft().getTextureManager().deleteTexture(texture);
      entries.remove();
    }
  }

  private static BufferedImage read(ResourceLocation location) {
    Minecraft.getMinecraft().getTextureManager().bindTexture(location);
    int width = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
    int height = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
    if (width < 64 || height < 32 || (long) width * height > 8_000_000) throw new IllegalArgumentException("Invalid Mini-Me texture dimensions");
    ByteBuffer data = BufferUtils.createByteBuffer(width * height * 4);
    GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, data);
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
      int i = (y * width + x) * 4;
      image.setRGB(x, y, (data.get(i + 3) & 255) << 24 | (data.get(i) & 255) << 16 | (data.get(i + 1) & 255) << 8 | data.get(i + 2) & 255);
    }
    return image;
  }

  static BufferedImage compose(BufferedImage base, BufferedImage skin) {
    if (base.getWidth() < 64 || base.getHeight() < 64 || skin.getWidth() != 64 || skin.getHeight() != 64 && skin.getHeight() != 32)
      throw new IllegalArgumentException("Invalid Mini-Me atlas");
    BufferedImage result = new BufferedImage(base.getWidth(), base.getHeight(), BufferedImage.TYPE_INT_ARGB);
    result.setRGB(0, 0, base.getWidth(), base.getHeight(), base.getRGB(0, 0, base.getWidth(), base.getHeight(), null, 0, base.getWidth()), 0, base.getWidth());
    for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) result.setRGB(x, y, 0);
    for (int y = 0; y < skin.getHeight(); y++) for (int x = 0; x < 64; x++) {
      if (y < 8 && x < 8 || skin.getHeight() == 64 && x >= 56 && y >= 16 && y < 48
          || skin.getHeight() == 32 && (y < 16 && x >= 32 || x >= 56)) continue;
      result.setRGB(x, y, skin.getRGB(x, y));
    }
    if (skin.getHeight() == 32) {
      for (int y = 16; y < 32; y++) for (int x = 0; x < 16; x++) result.setRGB(x + 16, y + 32, skin.getRGB(x, y));
      for (int y = 16; y < 32; y++) for (int x = 40; x < 56; x++) result.setRGB(x - 8, y + 32, skin.getRGB(x, y));
    }
    return result;
  }
}
