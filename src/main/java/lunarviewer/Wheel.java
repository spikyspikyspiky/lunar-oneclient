package lunarviewer;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import org.lwjgl.input.Mouse;

/**
 * The mouse wheel the way Lunar's web UI gets it. Lunar 1.8.9 hands its browser LWJGL's event delta over 120
 * (notches, fractional for a trackpad's small steps) and scrolls 100 CSS pixels a notch on macOS (WheelScrollDistance:
 * three lines of 33.3 px, times the UI Scroll Speed setting, 100% by default). It keeps the fraction of a pixel for
 * the next event and sends only whole pixels (ui.osr.browser.a.a), so an event worth less than a pixel scrolls nothing.
 *
 * <p>A Locker keeps one of these for its wheel events, as Lunar keeps one per browser.
 */
final class Wheel {
  /** CSS pixels a notch. */
  static final double PIXELS_PER_NOTCH = 100;

  /**
   * OneClient's Pylon (SDL3) rounds {@code getEventDWheel} to whole notches, so a trackpad's small steps add up to a
   * sudden 120; its {@code getEventDWheelPrecise} has the unrounded notches. Absent under plain LWJGL 2.
   */
  private static final MethodHandle PRECISE = precise();

  private double carry;

  /** The current mouse event's wheel delta in notches, positive away from you (up), as finely as LWJGL gives it. */
  static double notches() {
    if (PRECISE != null) {
      try {
        return (double) PRECISE.invokeExact();
      } catch (Throwable ignored) {
        // Fall back to the rounded delta.
      }
    }
    return Mouse.getEventDWheel() / 120d;
  }

  /**
   * The whole CSS pixels a wheel event of {@code notches} scrolls, positive down (the content moves up), keeping the
   * fraction for the next event as Lunar does.
   */
  int pixels(double notches) {
    carry += notches * PIXELS_PER_NOTCH;
    int up = (int) carry;
    carry -= up;
    return -up;
  }

  private static MethodHandle precise() {
    try {
      return MethodHandles.publicLookup().findStatic(Mouse.class, "getEventDWheelPrecise", MethodType.methodType(double.class));
    } catch (ReflectiveOperationException | RuntimeException e) {
      return null;
    }
  }
}
