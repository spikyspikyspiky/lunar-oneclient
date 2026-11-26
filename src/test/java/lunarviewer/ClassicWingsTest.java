package lunarviewer;

public final class ClassicWingsTest {
  private static void near(double a, double b) {
    if (Math.abs(a - b) > 1e-6) throw new AssertionError(a + " != " + b);
  }

  public static void main(String[] args) {
    float[] a = ClassicWings.angles(0), b = ClassicWings.angles(500), c = ClassicWings.angles(2000);
    near(a[0], -.325);
    near(a[1], .75);
    near(a[2], .1);
    near(a[3], (Math.sin(2) + .5) * .75);
    near(b[0], -.125);
    near(b[2], .9);
    for (int i = 0; i < 4; i++) near(a[i], c[i]);
    System.out.println("Classic wings native phase checks passed");
  }
}
