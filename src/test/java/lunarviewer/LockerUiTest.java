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
    pixelGrid();
    if (LockerUi.resample(new java.awt.image.BufferedImage(96, 96, 2), 25).getWidth() != 25
        || LockerUi.resample(new java.awt.image.BufferedImage(28, 28, 2), 40).getHeight() != 40)
      throw new AssertionError("Icons resample to the exact on-screen pixel size");
    System.out.println(
        "LockerUiTest passed: native clockwise sectors, dead zone, card boundaries, pixel grid");
  }

  /**
   * Retina: a 3024x1890 framebuffer, GUI scale 4 (756x472.5 GUI units), Locker scaled by 0.7875 and
   * translated. One GUI unit must be 3.15 pixels and pixel/GUI conversion must round-trip.
   */
  private static void pixelGrid() {
    float[] projection = new float[16];
    projection[0] = 2f / 756;
    projection[5] = -2f / 472.5f;
    projection[10] = -1;
    projection[12] = -1;
    projection[13] = 1;
    projection[15] = 1;
    float[] modelview = new float[16];
    modelview[0] = modelview[5] = 0.7875f;
    modelview[10] = modelview[15] = 1;
    modelview[12] = 10;
    modelview[13] = 20;
    PixelGrid grid = PixelGrid.of(modelview, projection, 3024, 1890);
    if (grid == null || Math.abs(grid.scale() - 3.15) > 1e-3)
      throw new AssertionError("Pixel density includes Retina, GUI scale and Locker scale");
    if (Math.abs(grid.toPixelX(0) - 40) > 1e-3 || Math.abs(grid.toPixelY(0) - 80) > 1e-2)
      throw new AssertionError("Translation maps to framebuffer pixels, y down");
    if (Math.abs(grid.toGuiX(grid.toPixelX(123.4)) - 123.4) > 1e-9
        || Math.abs(grid.toGuiY(grid.toPixelY(56.7)) - 56.7) > 1e-9)
      throw new AssertionError("Pixel and GUI coordinates round-trip");
    modelview[1] = 0.5f;
    if (PixelGrid.of(modelview, projection, 3024, 1890) != null)
      throw new AssertionError("Rotated text is not snapped");
  }
}
