package lunarviewer;

/** Lunar's pet cards: mesh bounds, and how they settle (three agreeing ticks in a row, or 40 ticks). */
public final class PetCardTest {
  private static void check(boolean value, String message) {
    if (!value) throw new AssertionError(message);
  }

  public static void main(String[] args) {
    // Two vertices (x, y, z, u, v, nx, ny, nz).
    float[] box = AnimatedLayer.bounds(new float[] {-2, 30, 1, 0, 0, 0, 1, 0, 4, 40, -3, 0, 0, 0, 1, 0}, 16);
    check(java.util.Arrays.equals(box, new float[] {-2, 30, -3, 4, 40, 1}), "bounds of the vertices");
    check(AnimatedLayer.bounds(new float[0], 0) == null, "no vertices, no bounds");

    // The controller blends into its animation over the first ticks: the box follows until it holds still.
    AnimatedLayer.CardBounds settling = new AnimatedLayer.CardBounds();
    float[] rest = {0, 34, -3, 4, 47, 6}, moved = {-18, 25, -3, -10, 36, 4};
    check(settling.update(rest, 0) == rest, "first measurement");
    check(settling.update(moved, 0) == rest, "one measurement per tick");
    settling.update(moved, 1);
    settling.update(moved, 2);
    settling.update(moved, 3);
    float[] jitter = {-17.95F, 25, -3, -10, 36, 4};
    check(settling.update(moved, 4) == moved && settling.update(jitter, 5) == moved, "settled after three agreeing ticks");

    AnimatedLayer.CardBounds restless = new AnimatedLayer.CardBounds();
    for (int tick = 0; tick < 40; tick++) restless.update(new float[] {tick, 0, 0, tick + 10, 10, 10}, tick);
    check(restless.update(rest, 40)[0] == 39, "kept after 40 measurements");
    System.out.println("PetCardTest passed");
  }
}
