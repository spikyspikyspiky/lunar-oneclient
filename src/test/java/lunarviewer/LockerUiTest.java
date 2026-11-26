package lunarviewer;

/** Directional selection is compared to the native SVG's eight sector centers and boundaries. */
public final class LockerUiTest {
  public static void main(String[] args) {
    if (LockerUi.screenScale(960, 540) != 1
        || LockerUi.screenScale(640, 360) != 2d / 3
        || LockerUi.screenScale(1920, 1080) != 2)
      throw new AssertionError("GUI scale independent virtual canvas");
    for (int slot = 1; slot <= 8; slot++) {
      double center = Math.toRadians((slot - 1) * 45 - 90);
      for (double offset : new double[] {-22.49, 0, 22.49}) {
        double a = center + Math.toRadians(offset);
        if (LockerUi.wheelSlot(Math.cos(a) * 165, Math.sin(a) * 165, 97, 240) != slot)
          throw new AssertionError("Native wheel sector " + slot + " offset " + offset);
      }
    }
    if (LockerUi.wheelSlot(0, 0, 97, 240) != 0
        || LockerUi.wheelSlot(0, -96.99, 97, 240) != 0
        || LockerUi.wheelSlot(0, -240.01, 97, 240) != 0)
      throw new AssertionError("Wheel dead zone / outer boundary");
    if (!LockerUi.hit(10, 10, 10, 10, 20, 20) || LockerUi.hit(30, 15, 10, 10, 20, 20))
      throw new AssertionError("Adjacent cards must not both capture a boundary click");
    System.out.println("LockerUiTest passed: native clockwise sectors, dead zone, card boundaries");
  }
}
