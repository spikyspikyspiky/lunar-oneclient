package lunarviewer;

import java.util.function.LongSupplier;

/**
 * A scroll offset in layout units (0 at the top, growing as the content moves up) that moves the way Lunar's web
 * Locker scrolls. Lunar's Locker is a page in Ultralight (WebKit), and each wheel step there starts WebKit's smooth
 * scroll animation: from where the content is now to the previous destination plus the step, eased by CSS
 * {@code ease} over the distance at 1.5 CSS pixels per millisecond, at most 200 ms. Measured frame by frame in real
 * Lunar 1.8.9 (one notch, 100 CSS px, takes 67 ms; see 30-scrolling.md).
 *
 * <p>Owners call {@link #limit} with the content's scroll range each time they lay it out, {@link #scrollBy} for a
 * wheel step and {@link #offset} to draw.
 */
final class SmoothScroll {
  /** CSS pixels per millisecond: an animation lasts its distance over this, up to {@link #MAX_MS}. */
  static final double SPEED = 1.5;
  static final double MAX_MS = 200;
  /** CSS pixels per layout unit. */
  private static final double CSS = 2;

  private final LongSupplier clock;
  private double from, to, max = Double.MAX_VALUE;
  private long start, duration;

  SmoothScroll() {
    this(System::nanoTime);
  }

  /** With a nanosecond clock (tests pass their own). */
  SmoothScroll(LongSupplier clock) {
    this.clock = clock;
  }

  /** Where the content is now. */
  double offset() {
    long elapsed = clock.getAsLong() - start;
    if (elapsed >= duration) return to;
    return from + (to - from) * ease((double) elapsed / duration);
  }

  /** Where the content is heading: the offset once the animation ends. */
  double target() {
    return to;
  }

  /** {@link #offset} on the framebuffer's pixel grid ({@code pixelsPerUnit} framebuffer pixels a unit), so text stays sharp. */
  double offset(double pixelsPerUnit) {
    return Math.round(offset() * pixelsPerUnit) / pixelsPerUnit;
  }

  /**
   * A wheel step of {@code units} (positive scrolls down). As WebKit, the new destination is the old one plus the step,
   * kept in range, and the animation restarts from where the content is now; a step that can't move does nothing.
   */
  void scrollBy(double units) {
    double next = clamp(to + units);
    if (next == to) return;
    from = offset();
    to = next;
    start = clock.getAsLong();
    duration = (long) (Math.min(Math.abs(to - from) * CSS / SPEED, MAX_MS) * 1_000_000);
  }

  /** Moves without animating (a new tab or search, or bringing an item into view). */
  void jump(double units) {
    from = to = clamp(units);
    duration = 0;
  }

  /** The content's scroll range from its latest layout, 0 to {@code max}; shrinking content pulls the offset in at once. */
  void limit(double max) {
    this.max = Math.max(0, max);
    if (to > this.max) jump(Math.min(offset(), this.max));
  }

  private double clamp(double units) {
    return Math.max(0, Math.min(units, max));
  }

  /** CSS {@code ease}, cubic-bezier(0.25, 0.1, 0.25, 1), at progress {@code x} (0 to 1). */
  static double ease(double x) {
    if (x <= 0) return 0;
    if (x >= 1) return 1;
    // The curve's x(t) is increasing: bisect for t, then read y(t).
    double lo = 0, hi = 1, t = x;
    for (int i = 0; i < 40; i++) {
      t = (lo + hi) / 2;
      if (bezier(t, .25, .25) < x) lo = t;
      else hi = t;
    }
    return bezier(t, .1, 1);
  }

  /** One coordinate of a cubic bezier from 0 to 1 with control points {@code p1}, {@code p2}, at {@code t}. */
  private static double bezier(double t, double p1, double p2) {
    double u = 1 - t;
    return 3 * u * u * t * p1 + 3 * u * t * t * p2 + t * t * t;
  }
}
