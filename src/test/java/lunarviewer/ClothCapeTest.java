package lunarviewer;

public final class ClothCapeTest {
  public static void main(String[] args) {
    ClothCape.Simulation s = new ClothCape.Simulation();
    if (s.links.size() != 123) throw new AssertionError("constraint count " + s.links.size());
    ClothCape.Vec left = s.points[0][0].pos.copy(), right = s.points[4][0].pos.copy();
    for (int i = 0; i < 2000; i++) s.step(i * 10, new ClothCape.Vec(.003, 0, .006), i % 600 > 300);
    near(s.points[0][0].pos.copy().sub(left).length(), 0);
    near(s.points[4][0].pos.copy().sub(right).length(), 0);
    double maxError = 0;
    for (ClothCape.Link l : s.links)
      maxError = Math.max(maxError, Math.abs(l.a.pos.copy().sub(l.b.pos).length() - l.length));
    if (maxError > .08) throw new AssertionError("unstable constraints " + maxError);
    if (s.mesh().size() != 312) throw new AssertionError("closed mesh vertices " + s.mesh().size());
    for (ClothCape.Vertex v : s.mesh())
      if (!Double.isFinite(v.position.x + v.position.y + v.position.z)
          || v.u < 0
          || v.u > 1
          || v.v < 0
          || v.v > 1) throw new AssertionError("invalid mesh");
    ClothCape.Simulation a = new ClothCape.Simulation(), b = new ClothCape.Simulation();
    a.advance(0, 0, 0, 0, false);
    b.advance(0, 0, 0, 0, false);
    for (int t = 10; t <= 100; t += 10) a.advance(t, .1, 0, .1, false);
    b.advance(100, .1, 0, .1, false);
    for (int x = 0; x < 5; x++)
      for (int y = 0; y < 8; y++)
        near(a.points[x][y].pos.copy().sub(b.points[x][y].pos).length(), 0);
    System.out.println(
        "ClothCapeTest passed: native123 constraints, pinned corners,20s moving/crouching"
            + " stability,closed78-quad UVmesh,fixed-step cadence");
  }

  private static void near(double a, double b) {
    if (Math.abs(a - b) > 1e-9) throw new AssertionError(a + " != " + b);
  }
}
