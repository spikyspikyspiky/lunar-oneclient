package lunarviewer;

import java.util.*;

/**
 * The cosmetic Molang engine's built-in functions, ported from Lunar's ({@code e.d.d.c.c} registers {@code math.*} from
 * {@code e.d.d.c.c.a/b/d/e/f} and {@code h}; {@code e.d.d.c.a} registers the native {@code lunar.*} helpers in
 * {@code e.d.d.c.c.c}). Lunar implements the helpers in Java and never reads the {@code functions.molang} asset. Each
 * function needs at least {@link #arity} arguments; extra ones are ignored. Variables they read count as 0 when unset.
 */
final class MolangFunctions {
  private MolangFunctions() {}

  /** Lunar's degrees-to-radians factor: {@code (float) Math.PI / 180}, widened. */
  static final double RADIANS = 0.01745329238474369;

  /** The fewest arguments each function takes ({@code Bm()}), or -1 for a name the engine doesn't know. */
  static int arity(String name) {
    return switch (name) {
      case "math.pi", "math.random", "lunar.check_for_snowy_biome", "lunar.is_jumping", "lunar.swim_x_stabilize" -> 0;
      case "math.abs", "math.acos", "math.asin", "math.atan", "math.ceil", "math.cos", "math.exp", "math.floor",
          "math.hermite_blend", "math.ln", "math.min_angle", "math.random_integer", "math.round", "math.sign",
          "math.sin", "math.sqrt", "math.tan", "math.to_deg", "math.to_rad", "math.trunc", "lunar.check_for_groundspeed",
          "lunar.linear_wave", "lunar.set_tick_step_value", "lunar.speed_vibration" -> 1;
      case "math.atan2", "math.max", "math.min", "math.mod", "math.pow", "lunar.adapt_ampl", "lunar.adapt_freq",
          "lunar.cosw", "lunar.get_light_level", "lunar.interval", "lunar.lopsided_wave", "lunar.random_integer",
          "lunar.sinw" -> 2;
      case "math.clamp", "math.die_roll", "math.die_roll_integer", "math.lerp", "math.lerprotate", "lunar.cos",
          "lunar.highfalloff", "lunar.movewave", "lunar.movewave_cos", "lunar.movewave_sin", "lunar.sigmoid", "lunar.sin",
          "lunar.smoothmin" -> 3;
      case "lunar.smoothclamp", "lunar.speed_adapt_sin" -> 4;
      default -> name.startsWith("lunar.ease") && ease(name.substring(6), 0.5) != null ? 1 : -1;
    };
  }

  private static double var(Molang.Context c, String name) {
    double v = c.get(name);
    return Double.isNaN(v) ? 0 : v;
  }

  /** Evaluates {@code name} (known to {@link #arity}) on its arguments. */
  static double call(String name, double[] a, Molang.Context c) {
    double x = a.length > 0 ? a[0] : 0, y = a.length > 1 ? a[1] : 0, z = a.length > 2 ? a[2] : 0;
    switch (name) {
      case "math.abs": return Math.abs(x);
      case "math.acos": return x >= 1 ? 0 : x <= -1 ? Math.PI : Math.acos(x);
      case "math.asin": return x >= 1 ? Math.PI / 2 : x == 0 ? 0 : x <= -1 ? -Math.PI / 2 : Math.asin(x);
      case "math.atan": return x == 0 ? 0 : Math.atan(x);
      case "math.atan2": return Math.atan2(x, y);
      case "math.ceil": return Math.ceil(x);
      case "math.clamp": return Math.min(Math.max(x, y), z);
      case "math.cos": return Math.cos(x * RADIANS);
      case "math.exp": return Math.exp(x);
      case "math.floor": return Math.floor(x);
      case "math.hermite_blend": return 3 * x * x - 2 * x * x * x;
      case "math.lerp": return lerp(x, y, z);
      case "math.lerprotate": return Molang.lerpYaw(x, y, z);
      case "math.ln": return Math.log(Math.max(0, x));
      case "math.max": return Math.max(x, y);
      case "math.min": return Math.min(x, y);
      case "math.min_angle": return AnimatedCosmetic.wrapDegrees(x);
      case "math.mod": return y == 0 ? 0 : x % y;
      case "math.pi": return Math.PI;
      case "math.pow": return Math.pow(x, y);
      case "math.round": return Math.round(x);
      case "math.sign": return Math.signum(x);
      case "math.sin": return Math.sin(x * RADIANS);
      case "math.sqrt": return Math.sqrt(Math.max(0, x));
      case "math.tan": return Math.tan(x * RADIANS);
      case "math.to_deg": return Math.toDegrees(x);
      case "math.to_rad": return Math.toRadians(x);
      case "math.trunc": return (long) x;
      case "math.random": {
        // e.d.d.c.c.e.c: no bound draws [0, 1); one scales by it; a third argument seeds the draw.
        if (a.length == 0) return c.random();
        double r = a.length >= 3 ? seeded(a[2]).nextDouble() : c.random();
        return a.length >= 2 ? Math.min(x, y) + r * (Math.max(x, y) - Math.min(x, y)) : r * x;
      }
      case "math.random_integer": {
        // e.d.d.c.c.e.d: bounds rounded, both inclusive; one bound draws from [min(n + 1, 0), max(n + 1, 0)).
        int n = (int) Math.round(x);
        if (a.length >= 2) {
          int m = (int) Math.round(y), lo = Math.min(n, m), hi = Math.max(n, m);
          return lo + (a.length >= 3 ? seeded(a[2]).nextInt(hi + 1 - lo) : (int) (c.random() * (hi + 1 - lo)));
        }
        int lo = Math.min(n + 1, 0), hi = Math.max(n + 1, 0);
        return lo + (int) (c.random() * (hi - lo));
      }
      case "math.die_roll": {
        Random seeded = a.length >= 4 ? seeded(a[3]) : null;
        double sum = 0;
        for (int i = 0, n = (int) Math.floor(x); i < n; i++) sum += y + (seeded != null ? seeded.nextDouble() : c.random()) * (z - y);
        return sum;
      }
      case "math.die_roll_integer": {
        Random seeded = a.length >= 4 ? seeded(a[3]) : null;
        int lo = floor(y), hi = ceil(z), min = Math.min(lo, hi), max = Math.max(lo, hi), sum = 0;
        for (int i = 0, n = (int) Math.floor(x); i < n; i++)
          sum += min + (seeded != null ? seeded.nextInt(max + 1 - min) : (int) (c.random() * (max + 1 - min)));
        return sum;
      }
      case "lunar.adapt_ampl": return Math.min(var(c, "context.ground_speed_smoothed"), x) * y;
      case "lunar.adapt_freq": return adaptFreq(x, y, c);
      case "lunar.check_for_groundspeed": return var(c, "context.ground_speed_smoothed") >= x ? 1 : 0;
      case "lunar.check_for_snowy_biome": return var(c, "query.is_snowy_biome");
      case "lunar.cos": return Math.cos((z + var(c, "query.life_time") * x) * RADIANS) * y;
      case "lunar.cosw": return Math.cos(var(c, "query.life_time") * x * RADIANS) * y;
      case "lunar.get_light_level": {
        boolean block = x != 0, sky = y != 0;
        if (!block && !sky) return 0;
        return var(c, block ? sky ? "query.combined_light" : "query.block_light" : "query.sky_light");
      }
      case "lunar.highfalloff": return Math.min(Math.max(Math.exp((x - y) * -z), 0), 1);
      case "lunar.interval": {
        double t = var(c, "query.life_time");
        return Math.floor(t / x) - Math.floor((t - y) / x);
      }
      case "lunar.is_jumping": return var(c, "query.y_velocity") > 3 ? 1 : 0;
      case "lunar.linear_wave": {
        double d = Math.abs(x * (Math.PI / 180) + 1884.9555921538758), offset = (a.length >= 2 ? y : 0) * (Math.PI / 180);
        return d % (Math.PI * 2 + offset * 2) > Math.PI + offset
            ? Math.min(Math.max(-(d % (Math.PI + offset)) / Math.PI + 1, 0), 1)
            : Math.min(Math.max(d % (Math.PI + offset) / Math.PI, 0), 1);
      }
      case "lunar.lopsided_wave": return Math.sin((x + Math.cos(x * RADIANS) * y) * RADIANS);
      case "lunar.movewave": return Math.cos((var(c, "context.distance_moved") * x + z) * RADIANS) * 20 * var(c, "context.normalized_ground_speed") * y;
      case "lunar.movewave_cos": return Math.cos((var(c, "context.distance_moved") * x + z) * RADIANS) * var(c, "context.normalized_ground_speed") * y;
      case "lunar.movewave_sin": return Math.sin((var(c, "context.distance_moved") * x + z) * RADIANS) * var(c, "context.normalized_ground_speed") * y;
      case "lunar.random_integer": return x >= y ? y : Math.round(c.random() * (y - x) + x);
      case "lunar.set_tick_step_value": c.set("context.tick_step_value", x); return x;
      case "lunar.sigmoid": return y * 2 / (1 + Math.pow(z, -x)) - y;
      case "lunar.sin": return Math.sin((z + var(c, "query.life_time") * x) * RADIANS) * y;
      case "lunar.sinw": return Math.sin(var(c, "query.life_time") * x * RADIANS) * y;
      case "lunar.smoothclamp": return smoothMin(smoothMin(x, y, -a[3]), z, a[3]);
      case "lunar.smoothmin": return smoothMin(x, y, z);
      case "lunar.speed_adapt_sin": return adaptFreq(x, y, c) * Math.min(var(c, "context.ground_speed_smoothed"), z) * a[3];
      case "lunar.speed_vibration": {
        double d = var(c, "context.movement_speed_smoothed") * x;
        return d == 0 ? 0 : (c.random() * 2 - 1) * d;
      }
      case "lunar.swim_x_stabilize": return var(c, "query.is_swimming") * -90;
      default:
        Double eased = ease(name.substring(6), x);
        if (eased == null) throw new IllegalArgumentException(name);
        return eased;
    }
  }

  private static double adaptFreq(double delay, double wavelength, Molang.Context c) {
    return Math.sin((delay + wavelength * var(c, "query.life_time") - Math.sin(var(c, "context.ground_speed_smoothed") * RADIANS)) * RADIANS);
  }

  /** Lunar's {@code at.lerp}: t clamped to [0, 1]. */
  static double lerp(double a, double b, double t) {
    return t >= 1 ? b : t <= 0 ? a : a + (b - a) * t;
  }

  private static double smoothMin(double a, double b, double k) {
    double h = Math.min(Math.max(0.5 + 0.5 * (a - b) / k, 0), 1);
    return lerp(a, b, h) - k * h * (1 - h);
  }

  private static int floor(double d) {
    int n = (int) d;
    return d < n ? n - 1 : n;
  }

  private static int ceil(double d) {
    int n = (int) d;
    return d > n ? n + 1 : n;
  }

  private static Random seeded(double seed) {
    Random r = new Random();
    r.setSeed((long) seed);
    return r;
  }

  /** The one-argument easings behind {@code lunar.ease*} ({@code e.d.b.a.b}'s static methods), or null. */
  static Double ease(String name, double t) {
    return switch (name) {
      case "easeinsine" -> sine(t);
      case "easeoutsine" -> 1 - sine(1 - t);
      case "easeinoutsine" -> t < .5 ? sine(t * 2) / 2 : 1 - sine((1 - t) * 2) / 2;
      case "easeinquad" -> t * t;
      case "easeoutquad" -> 1 - (1 - t) * (1 - t);
      case "easeinoutquad" -> t < .5 ? t * 2 * (t * 2) / 2 : 1 - (1 - t) * 2 * ((1 - t) * 2) / 2;
      case "easeincubic" -> t * t * t;
      case "easeoutcubic" -> 1 - (1 - t) * (1 - t) * (1 - t);
      case "easeinoutcubic" -> t < .5 ? t * 2 * (t * 2) * (t * 2) / 2 : 1 - (1 - t) * 2 * ((1 - t) * 2) * ((1 - t) * 2) / 2;
      case "easeinquart" -> Math.pow(t, 4);
      case "easeoutquart" -> 1 - Math.pow(1 - t, 4);
      case "easeinoutquart" -> t < .5 ? Math.pow(t * 2, 4) / 2 : 1 - Math.pow((1 - t) * 2, 4) / 2;
      case "easeinquint" -> Math.pow(t, 5);
      case "easeoutquint" -> 1 - Math.pow(1 - t, 5);
      case "easeinoutquint" -> t < .5 ? Math.pow(t * 2, 5) / 2 : 1 - Math.pow((1 - t) * 2, 5) / 2;
      case "easeinexpo" -> t == 0 ? 0 : exp(t);
      case "easeoutexpo" -> t == 1 ? 1 : 1 - exp(1 - t);
      case "easeinoutexpo" -> t == 0 ? 0 : t == 1 ? 1 : t < .5 ? exp(t * 2) / 2 : 1 - exp((1 - t) * 2) / 2;
      case "easeincirc" -> circle(t);
      case "easeoutcirc" -> 1 - circle(1 - t);
      case "easeinoutcirc" -> t < .5 ? circle(t * 2) / 2 : 1 - circle((1 - t) * 2) / 2;
      case "easeinback" -> 2.70158 * t * t * t - 1.70158 * t * t;
      case "easeoutback" -> 1 + 2.70158 * Math.pow(t - 1, 3) + 1.70158 * Math.pow(t - 1, 2);
      case "easeinoutback" -> t < .5 ? Math.pow(t * 2, 2) * (7.189819 * t - 2.5949095) / 2
          : (Math.pow(t * 2 - 2, 2) * (3.5949095 * (t * 2 - 2) + 2.5949095) + 2) / 2;
      case "easeinelastic" -> GekAnimation.ease("easeinelastic", t, Double.NaN);
      case "easeoutelastic" -> GekAnimation.ease("easeoutelastic", t, Double.NaN);
      case "easeinoutelastic" -> GekAnimation.ease("easeinoutelastic", t, Double.NaN);
      case "easeinbounce" -> 1 - bounce(1 - t);
      case "easeoutbounce" -> bounce(t);
      case "easeinoutbounce" -> t < .5 ? (1 - bounce(1 - 2 * t)) / 2 : (1 + bounce(2 * t - 1)) / 2;
      default -> null;
    };
  }

  private static double sine(double t) {
    return 1 - Math.cos(t * Math.PI / 2);
  }

  private static double circle(double t) {
    return 1 - Math.sqrt(1 - t * t);
  }

  private static double exp(double t) {
    return Math.pow(2, 10 * (t - 1));
  }

  /** {@code easeOutBounce}: Robert Penner's four parabolas (not the parameterised keyframe bounce). */
  private static double bounce(double t) {
    if (t < 0.36363636363636365) return 7.5625 * t * t;
    if (t < 0.7272727272727273) return 7.5625 * (t - 0.5454545454545454) * (t - 0.5454545454545454) + 0.75;
    if (t < 0.9090909090909091) return 7.5625 * (t - 0.8181818181818182) * (t - 0.8181818181818182) + 0.9375;
    return 7.5625 * (t - 0.9545454545454546) * (t - 0.9545454545454546) + 0.984375;
  }
}
