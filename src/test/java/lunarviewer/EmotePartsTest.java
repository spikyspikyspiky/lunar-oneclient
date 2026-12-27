package lunarviewer;

/**
 * Other mods' layers on a Lunar emote follow the bones: a body part posed by {@link EmoteParts#pose} must put every
 * point of the part where the bone's motion puts it in the emote's own draw.
 */
public final class EmotePartsTest {
  public static void main(String[] args) {
    restIsStanding();
    partFollowsBone();
    System.out.println("EmotePartsTest passed: bind pose keeps vanilla's standing pivots, posed parts follow their bone");
  }

  /** No motion: each part stays at vanilla's standing pivot with no rotation. */
  private static void restIsStanding() {
    double[] identity = BobjModel.identity();
    for (boolean slim : new boolean[] {false, true})
      for (int i = 0; i < EmoteParts.BONES.length; i++) {
        float[] pivot = EmoteParts.standingPivot(i, slim), pose = EmoteParts.pose(identity, pivot);
        for (int k = 0; k < 3; k++) near(pose[k], pivot[k], EmoteParts.BONES[i] + " pivot " + k);
        for (int k = 3; k < 6; k++) near(pose[k], 0, EmoteParts.BONES[i] + " angle " + k);
      }
  }

  /**
   * The left arm raised and twisted about its shoulder joint, with the whole body lifted: points of the arm (part
   * pixels) land where the motion takes their standing positions, through model space's flip.
   */
  private static void partFollowsBone() {
    double[] joint = {.375, 1.375, 0};
    double[] motion = BobjModel.mul(translate(0, .3, -.1),
        BobjModel.mul(translate(joint[0], joint[1], joint[2]),
            BobjModel.mul(rotation(1.1, -.4, .7), translate(-joint[0], -joint[1], -joint[2]))));
    float[] pivot = EmoteParts.standingPivot(2, false), pose = EmoteParts.pose(motion, pivot);
    double[] r = rotation(pose[3], pose[4], pose[5]); // ModelPart.transform: rotZ·rotY·rotX
    for (double[] p : new double[][] {{0, 0, 0}, {1, 10, -2}, {-1, 4, 2}, {3, -2, 1}}) {
      double[] posed = new double[3], expected = fromBody(apply(motion, toBody(new double[] {
          (pivot[0] + p[0]) / 16, (pivot[1] + p[1]) / 16, (pivot[2] + p[2]) / 16})));
      for (int k = 0; k < 3; k++) posed[k] = pose[k] / 16 + (r[k * 4] * p[0] + r[k * 4 + 1] * p[1] + r[k * 4 + 2] * p[2]) / 16;
      for (int k = 0; k < 3; k++) near(posed[k], expected[k], "arm point " + java.util.Arrays.toString(p) + " axis " + k);
    }
  }

  private static final double HEIGHT = 1.5078125;

  /** Model space (blocks, Y down, facing -Z) to the emote body's space, and back: the same flip. */
  private static double[] toBody(double[] m) {
    return new double[] {m[0], HEIGHT - m[1], -m[2]};
  }

  private static double[] fromBody(double[] b) {
    return toBody(b);
  }

  private static double[] apply(double[] m, double[] p) {
    double[] out = new double[3];
    for (int row = 0; row < 3; row++) out[row] = m[row * 4] * p[0] + m[row * 4 + 1] * p[1] + m[row * 4 + 2] * p[2] + m[row * 4 + 3];
    return out;
  }

  private static double[] translate(double x, double y, double z) {
    double[] m = BobjModel.identity();
    m[3] = x;
    m[7] = y;
    m[11] = z;
    return m;
  }

  /** rotZ(z)·rotY(y)·rotX(x), row-major. */
  private static double[] rotation(double x, double y, double z) {
    double[] rx = {1, 0, 0, 0, 0, Math.cos(x), -Math.sin(x), 0, 0, Math.sin(x), Math.cos(x), 0, 0, 0, 0, 1};
    double[] ry = {Math.cos(y), 0, Math.sin(y), 0, 0, 1, 0, 0, -Math.sin(y), 0, Math.cos(y), 0, 0, 0, 0, 1};
    double[] rz = {Math.cos(z), -Math.sin(z), 0, 0, Math.sin(z), Math.cos(z), 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
    return BobjModel.mul(rz, BobjModel.mul(ry, rx));
  }

  private static void near(double actual, double expected, String what) {
    if (Math.abs(actual - expected) > 1e-4) throw new AssertionError(what + ": expected " + expected + ", got " + actual);
  }
}
