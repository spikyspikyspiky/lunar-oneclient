package lunarviewer;

import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.resource.Identifier;
import org.lwjgl.opengl.GL11;

/**
 * Lunar's {@code SKIN_LAYER} transform condition ({@code util.bo$c}), used by GEK and legacy hats: the item's
 * {@code skin_layer} offsets apply when the helmet condition doesn't (no helmet, or the item isn't shown over one),
 * the item's "show over skin layer" option is on, and the wearer's 64x64 skin has any non-transparent pixel in its
 * hat area (x 32-63, y 0-15). The player's own hat-layer toggle and the global Scale Hat With Headwear switch play
 * no part (Lunar only reloads cosmetics when that switch changes).
 */
final class SkinLayer {
  private static final Map<Identifier, Boolean> hatPixels = new HashMap<>();

  /** Whether this wearer's skin has hat-layer pixels (the condition itself is {@link Placement.Wearer#skinLayer}). */
  static boolean hasHatPixels(ClientPlayerEntity p) {
    return hasHatPixels(p.getSkinTextureLocation());
  }

  /** Whether a skin texture has a non-transparent pixel in its hat area; read once per texture. */
  private static boolean hasHatPixels(Identifier skin) {
    if (skin == null) return false;
    Boolean known = hatPixels.get(skin);
    if (known != null) return known;
    int binding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
    boolean found = false;
    try {
      found = hasHatPixels(MiniMe.read(skin));
    } catch (RuntimeException unreadable) {
      // Not a skin we can read (too small or odd-sized): Lunar's check fails the same way.
    } finally {
      GlStateManager.bindTexture(binding);
    }
    hatPixels.put(skin, found);
    return found;
  }

  static boolean hasHatPixels(BufferedImage image) {
    if (image.getWidth() != 64 || image.getHeight() != 64) return false;
    for (int x = 32; x < 64; x++)
      for (int y = 0; y < 16; y++)
        if ((image.getRGB(x, y) & 0xff000000) != 0) return true;
    return false;
  }

  private SkinLayer() {}
}
