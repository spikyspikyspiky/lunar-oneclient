package lunarviewer;

/** Native Lunar boolean-query transition; duration is seconds, including reverse transitions. */
final class SmoothQuery {
  private boolean source, moving;
  private double start;
  SmoothQuery(boolean initial) { source = initial; }
  double sample(boolean target, double now, double duration, String easing, double argument) {
    if (target == source) {
      if (!moving) return source ? 1 : 0;
      start = now; source = !source;
    }
    if (!moving) start = now;
    moving = true;
    if (duration <= 0 || now - start >= duration) { moving = false; source = target; return target ? 1 : 0; }
    double weight = GekAnimation.ease(easing, Math.max(0, (now - start) / duration), argument);
    return (source ? 1 : 0) + ((target ? 1 : 0) - (source ? 1 : 0)) * weight;
  }
}
