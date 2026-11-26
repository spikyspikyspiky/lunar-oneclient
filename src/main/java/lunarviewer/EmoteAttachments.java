package lunarviewer;

import java.util.*;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.GlStateManager;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/** Changes basis for the same skin deformation used by the emote body. */
final class EmoteAttachments {
  private static final double HEIGHT = 1.5078125;

  static void attach(AbstractClientPlayer player, String name, ModelRenderer normal, float scale) {
    double[] delta = LunarEmotes.boneSkinMatrix(player.getUniqueID(), bone(name));
    if (delta == null) { if (normal != null) normal.postRender(scale); return; }
    multiply(changeBasis(delta, 1, -1, -1, HEIGHT));
    switch (name) {
      case "LEFT_ARM": GlStateManager.translate(5 * scale, 2 * scale, 0); break;
      case "RIGHT_ARM": GlStateManager.translate(-5 * scale, 2 * scale, 0); break;
      case "LEFT_LEG": GlStateManager.translate(2 * scale, 12 * scale, 0); break;
      case "RIGHT_LEG": GlStateManager.translate(-2 * scale, 12 * scale, 0); break;
      default: break;
    }
  }

  static Map<String, double[]> armor(UUID player) {
    Map<String, double[]> result = new HashMap<>();
    String[] names = {"armorHead", "armorBody", "armorLeftArm", "armorRightArm", "armorLeftLeg", "armorRightLeg", "armorLeftBoot", "armorRightBoot"};
    String[] bones = {"head", "low_body", "left_arm", "right_arm", "left_leg", "right_leg", "left_leg", "right_leg"};
    for (int i = 0; i < names.length; i++) {
      double[] delta = LunarEmotes.boneSkinMatrix(player, bones[i]);
      if (delta != null) result.put(names[i], changeBasis(delta, 16, 16, -16, (1.51 - HEIGHT) * 16));
    }
    return result;
  }

  static double[] changeBasis(double[] delta, double x, double y, double z, double offsetY) {
    double[] basis = GekModel.identity(), inverse = GekModel.identity();
    basis[0] = x; basis[5] = y; basis[10] = z; basis[7] = offsetY;
    inverse[0] = 1 / x; inverse[5] = 1 / y; inverse[10] = 1 / z; inverse[7] = -offsetY / y;
    return GekModel.multiply(basis, GekModel.multiply(delta, inverse));
  }

  private static String bone(String name) {
    switch (name) {
      case "HEAD": return "head"; case "LEFT_ARM": return "left_arm"; case "RIGHT_ARM": return "right_arm";
      case "LEFT_LEG": return "left_leg"; case "RIGHT_LEG": return "right_leg";
      default: return "low_body";
    }
  }
  private static void multiply(double[] matrix) {
    java.nio.DoubleBuffer buffer = BufferUtils.createDoubleBuffer(16);
    for (int column = 0; column < 4; column++) for (int row = 0; row < 4; row++) buffer.put(matrix[row * 4 + column]);
    buffer.flip(); GL11.glMultMatrixd(buffer);
  }
}
