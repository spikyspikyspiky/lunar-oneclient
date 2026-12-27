package org.junit;

/**
 * Lunar's client utility ({@code util.aQ}) finds its Ichor loader pipeline when it initialises, except under JUnit,
 * which it detects by an {@code org.junit.*} frame on the stack; then it runs headless (Minecraft version ordinal 0).
 * The harness initialises it from this class to get that headless mode, then sets the version to 1.8's ordinal.
 */
public final class LunarDiffBoot {
  private LunarDiffBoot() {}

  public static void initialize(ClassLoader lunar, String name) throws ClassNotFoundException {
    Class.forName(name, true, lunar);
  }
}
