package lunarviewer;

import java.util.UUID;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.model.entity.PlayerModel;

/**
 * Other mods' player layers on a Lunar emote. The emote replaces the vanilla player draw ({@link Hooks#emoteRender}),
 * which still runs every layer on the renderer, but the LabyMod, Badlion and Dawn mods attach their cosmetics to the
 * renderer's {@link PlayerModel} parts ({@code ModelPart.transform}, or the parts' pivots and angles), which an emote
 * doesn't move. So for those layers' draw each body part follows its emote bone: the motion the bone made from its
 * bind pose, carried into model space and applied to the part at vanilla's standing pivot. This mod's own layers draw
 * with the parts as they were (Lunar's GEK animation context reads them), and the parts are put back after.
 */
final class EmoteParts {
  private EmoteParts() {}

  /** The model's lift: model space is the emote body's space moved this far down, Y and Z flipped. */
  private static final double HEIGHT = 1.5078125;
  /** Each body part's emote bone, in {@link #parts}' order (the torso takes {@code low_body}, which carries the head and arms). */
  static final String[] BONES = {"head", "low_body", "left_arm", "right_arm", "left_leg", "right_leg"};

  /**
   * The parts' pose ({@link #read}'s layout) for this player's emote, or null when the emote has no bones to follow.
   */
  static float[] posed(UUID player, boolean slim) {
    float[] out = new float[BONES.length * 2 * 6];
    for (int i = 0; i < BONES.length; i++) {
      double[] motion = LunarEmotes.boneMotion(player, BONES[i]);
      if (motion == null) return null;
      float[] part = pose(motion, standingPivot(i, slim));
      // The second skin layer follows its base part, as PlayerModel.setAngles has it.
      System.arraycopy(part, 0, out, i * 6, 6);
      System.arraycopy(part, 0, out, (i + BONES.length) * 6, 6);
    }
    return out;
  }

  /** The 12 parts' pivots and angles, six floats each in {@link #parts}' order. */
  static float[] read(PlayerModel model) {
    ModelPart[] parts = parts(model);
    float[] out = new float[parts.length * 6];
    for (int i = 0; i < parts.length; i++) {
      ModelPart p = parts[i];
      System.arraycopy(new float[] {p.x, p.y, p.z, p.rotationX, p.rotationY, p.rotationZ}, 0, out, i * 6, 6);
    }
    return out;
  }

  /** Sets the 12 parts from {@link #read}'s layout. */
  static void apply(PlayerModel model, float[] pose) {
    ModelPart[] parts = parts(model);
    for (int i = 0; i < parts.length; i++) {
      ModelPart p = parts[i];
      p.x = pose[i * 6];
      p.y = pose[i * 6 + 1];
      p.z = pose[i * 6 + 2];
      p.rotationX = pose[i * 6 + 3];
      p.rotationY = pose[i * 6 + 4];
      p.rotationZ = pose[i * 6 + 5];
    }
  }

  /**
   * Vanilla's standing pivot (pixels) of {@link #BONES}' part {@code i} ({@code BipedModel.setAngles}; slim arms sit
   * half a pixel lower, from {@code PlayerModel}'s constructor).
   */
  static float[] standingPivot(int i, boolean slim) {
    float arm = slim ? 2.5F : 2;
    return switch (i) {
      case 2 -> new float[] {5, arm, 0};
      case 3 -> new float[] {-5, arm, 0};
      case 4 -> new float[] {1.9F, 12, .1F};
      case 5 -> new float[] {-1.9F, 12, .1F};
      default -> new float[] {0, 0, 0};
    };
  }

  /**
   * A part's pivot (pixels) and angles (radians: x, y, z) when its bone moved by {@code motion} (row-major: the bone's
   * global matrix times its bind's inverse, in the emote body's space). The motion goes into model space through
   * {@code F = T(0, 1.5078125, 0)·S(1, -1, -1)} (its own inverse) and moves the part from {@code pivot}; the result is
   * split as {@code ModelPart.transform} applies it, {@code translate(pivot / 16)·rotZ·rotY·rotX}, with the rotation's
   * columns normalised (a bone may carry a little scale).
   */
  static float[] pose(double[] motion, float[] pivot) {
    double[] q = {pivot[0] / 16.0, HEIGHT - pivot[1] / 16.0, -pivot[2] / 16.0};
    double[] r = new double[3];
    for (int row = 0; row < 3; row++)
      r[row] = motion[row * 4] * q[0] + motion[row * 4 + 1] * q[1] + motion[row * 4 + 2] * q[2] + motion[row * 4 + 3];
    // F·R·F keeps the rotation's (1, -1, -1) signs on both sides.
    double[] sign = {1, -1, -1};
    double[][] m = new double[3][3];
    for (int col = 0; col < 3; col++) {
      double length = 0;
      for (int row = 0; row < 3; row++) length += motion[row * 4 + col] * motion[row * 4 + col];
      length = Math.sqrt(length);
      for (int row = 0; row < 3; row++) m[row][col] = length == 0 ? 0 : sign[row] * motion[row * 4 + col] * sign[col] / length;
    }
    double y = Math.asin(Math.max(-1, Math.min(1, -m[2][0])));
    return new float[] {(float) (r[0] * 16), (float) ((HEIGHT - r[1]) * 16), (float) (-r[2] * 16),
        (float) Math.atan2(m[2][1], m[2][2]), (float) y, (float) Math.atan2(m[1][0], m[0][0])};
  }

  /** The body parts in {@link #BONES}' order, then their second-layer parts in the same order. */
  private static ModelPart[] parts(PlayerModel m) {
    return new ModelPart[] {m.head, m.body, m.leftArm, m.rightArm, m.leftLeg, m.rightLeg,
        m.hat, m.jacket, m.leftSleeve, m.rightSleeve, m.leftPants, m.rightPants};
  }
}
