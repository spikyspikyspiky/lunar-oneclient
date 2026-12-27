package lunarviewer;

/** Public entry points for the spray mixins (the placer itself stays package-private). */
public final class SprayHooks {
  private SprayHooks() {}

  public static boolean scrolled(int direction) {
    return SprayPlacer.scrolled(direction);
  }
}
