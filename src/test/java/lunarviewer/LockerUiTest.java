package lunarviewer;

/** Directional selection is compared to the native SVG's eight sector centers and boundaries. */
public final class LockerUiTest {
  public static void main(String[] args) {
    // Lunar's browser scale (ui.osr.b, l.f.f): one CSS pixel per framebuffer pixel at GUI scales 1-4, two above 4,
    // so a layout unit (two CSS pixels) is 2/scaleFactor GUI pixels, then 4/scaleFactor. Retina (dpi 2) halves the
    // scale factor Lunar compares, with odd factors rounding as its integer maths does.
    double[][] cases = {{1, 1, 2}, {2, 1, 1}, {3, 1, 2d / 3}, {4, 1, .5}, {5, 1, .8}, {6, 1, 4d / 6}, {2, 2, 2}, {3, 2, 2}, {4, 2, 1}};
    for (double[] c : cases)
      if (LockerUi.unitScale((int) c[0], (int) c[1]) != c[2])
        throw new AssertionError("unitScale(" + (int) c[0] + ", dpi " + (int) c[1] + ") = " + LockerUi.unitScale((int) c[0], (int) c[1]));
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
    // Every DM Sans face is bundled (a missing one would fall back to a system font with other advances): Regular is
    // narrower than Medium, Medium than Bold, Bold than ExtraBold.
    String hint = "Select a cosmetic to preview it";
    double regular = LockerUi.width(hint, 13, LockerUi.Weight.REGULAR), medium = LockerUi.width(hint, 13, LockerUi.Weight.MEDIUM),
        bold = LockerUi.width(hint, 13, LockerUi.Weight.BOLD), extra = LockerUi.width(hint, 13, LockerUi.Weight.EXTRA_BOLD);
    if (!(regular < medium && medium < bold && bold < extra) || LockerUi.width(hint, 13, LockerUi.Weight.MEDIUM_ITALIC) <= 0)
      throw new AssertionError("DM Sans weights " + regular + " " + medium + " " + bold + " " + extra);
    // Lunar's Locker row (flex): grid and loadout panel widths, in CSS px, as measured in Lunar at these window widths.
    int[][] seen = {{854, 275, 270}, {1000, 417, 273}, {1100, 447, 342}, {1280, 618, 350}};
    for (int[] c : seen) {
      int[] split = LockerScreen.columns(c[0] / 2d + 4 - 160);
      if (Math.abs(split[0] * 2 - c[1]) > 4 || Math.abs(split[1] * 2 - c[2]) > 4)
        throw new AssertionError("Locker row at " + c[0] + ": " + split[0] * 2 + "/" + split[1] * 2 + ", Lunar " + c[1] + "/" + c[2]);
    }
    // CSS text-transform: capitalize, as Lunar's right-click menus show their labels (seen: "ExamplePlayer's Skin").
    if (!LockerScreen.capitalize("ExamplePlayer's skin").equals("ExamplePlayer's Skin")
        || !LockerScreen.capitalize("favorite").equals("Favorite") || !LockerScreen.capitalize("Un-favorite").equals("Un-favorite")
        || !LockerScreen.capitalize("bunny hat (white)").equals("Bunny Hat (White)"))
      throw new AssertionError("capitalize");
    // Outfit names as Lunar's Switch Outfit picker orders them (localeCompare), from its screenshot.
    java.util.List<String> names = new java.util.ArrayList<>(java.util.List.of(
        "${7*7}", "<img src=x onerror=alert(document.cookie)>", "#{7*7}", "' OR '1'='1", "..\\..\\windows", "\u0001hello",
        "Zed", "apple", "Apple", "9 lives"));
    names.sort(LockerUi.LOCALE_COMPARE);
    if (!names.equals(java.util.List.of("\u0001hello", "..\\..\\windows", "' OR '1'='1", "#{7*7}",
        "<img src=x onerror=alert(document.cookie)>", "${7*7}", "9 lives", "apple", "Apple", "Zed")))
      throw new AssertionError("Lunar's name order: " + names);
    if (LockerUi.resample(new java.awt.image.BufferedImage(96, 96, 2), 25).getWidth() != 25
        || LockerUi.resample(new java.awt.image.BufferedImage(28, 28, 2), 40).getHeight() != 40)
      throw new AssertionError("Icons resample to the exact on-screen pixel size");
    // HTML's white-space: normal: line breaks and runs of spaces collapse and the ends trim; other control characters
    // stay (drawn as the missing-glyph box), as in Lunar's outfit names.
    if (!LockerUi.css("\n\u0005hello").equals("\u0005hello") || !LockerUi.css("Bunny  Hat\n").equals("Bunny Hat")
        || !LockerUi.css("plain").equals("plain"))
      throw new AssertionError("css whitespace");
    // Lunar's 0.3 s shake: moving at 0.15 s, still before and after.
    double[] mid = SkinPanel.shake(150_000_000L), end = SkinPanel.shake(300_000_000L), before = SkinPanel.shake(0);
    if (mid[0] == 0 && mid[1] == 0 || end[0] != 0 || end[1] != 0 || before[0] != 0 || before[1] != 0)
      throw new AssertionError("shake keyframes");
    // Ultralight's default font gamma 1.8 on light text: alpha = coverage^(1/1.8).
    if (LockerUi.GAMMA[0] != 0 || LockerUi.GAMMA[255] != 255 || LockerUi.GAMMA[128] != 174 || LockerUi.GAMMA[64] != 118)
      throw new AssertionError("glyph gamma");
    System.out.println(
        "LockerUiTest passed: native clockwise sectors, dead zone, card boundaries, pixel grid, glyph gamma");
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
