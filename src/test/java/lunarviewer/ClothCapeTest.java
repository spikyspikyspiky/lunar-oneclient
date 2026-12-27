package lunarviewer;

/** The cloth simulation's own invariants; its match with Lunar's classes is checked by {@code lunarDiff}. */
public final class ClothCapeTest {
  public static void main(String[] args) {
    ClothCape.Simulation s = new ClothCape.Simulation(0);
    if (s.links.size() != 123) throw new AssertionError("constraint count " + s.links.size());
    float lx = s.points[0][0].pos.x, rx = s.points[4][0].pos.x;
    for (int t = 10; t <= 20_000; t += 10) {
      s.rendered = t;
      s.input(1, 0, 3, t % 6000 > 3000);
      s.update(t);
    }
    near(s.points[0][0].pos.x, lx);
    near(s.points[4][0].pos.x, rx);
    double maxError = 0;
    for (ClothCape.Link l : s.links) maxError = Math.max(maxError, Math.abs(new ClothCape.V(l.a.pos).sub(l.b.pos).length() - l.length));
    if (maxError > .08) throw new AssertionError("unstable constraints " + maxError);
    int[] count = {0};
    s.strip((p, u, v, n) -> {
      count[0]++;
      if (!Float.isFinite(p.x + p.y + p.z) || u < 0 || u > 1 || v < 0 || v > 1) throw new AssertionError("invalid strip");
    });
    // 14 runs of 10 (front, back), 2 of 16 (sides), 2 of 10 (edges), each with its ends doubled.
    if (count[0] != 14 * 12 + 2 * 18 + 2 * 12) throw new AssertionError("strip vertices " + count[0]);

    // The client-thread driver wakes the simulation every 10 ms, as Lunar's cloth thread.
    ClothCape.Simulation a = new ClothCape.Simulation(0), b = new ClothCape.Simulation(0);
    a.input(2, 0, 2, false);
    b.input(2, 0, 2, false);
    a.run(100);
    for (int t = 10; t <= 100; t += 10) b.update(t);
    for (int x = 0; x < 5; x++) for (int y = 0; y < 8; y++) near(a.points[x][y].pos.x, b.points[x][y].pos.x);
    // Not drawn for over 5 s: no more steps.
    ClothCape.Simulation idle = new ClothCape.Simulation(0);
    idle.run(5000);
    float before = idle.points[2][7].pos.z;
    idle.run(6000);
    near(idle.points[2][7].pos.z, before);
    System.out.println("ClothCapeTest passed: 123 links, pinned corners, stable, strip layout, 10 ms wake-ups, 5 s pause");
  }

  private static void near(float a, float b) {
    if (Math.abs(a - b) > 1e-9) throw new AssertionError(a + " != " + b);
  }
}
