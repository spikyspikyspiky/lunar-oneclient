package lunarviewer;

import com.google.gson.*;
import java.util.*;

/**
 * Headless Bedrock animation sampler. Clip names are exact, times are seconds, rotations degrees.
 */
public final class GekAnimation {
  public static final class Transform {
    public final double[] position, rotation, scale;

    public Transform(double[] position, double[] rotation, double[] scale) {
      this.position = position;
      this.rotation = rotation;
      this.scale = scale;
    }

    public static Transform identity() {
      return new Transform(new double[3], new double[3], new double[] {1, 1, 1});
    }
  }

  public static final class Clip {
    public final String name;
    public final double length;
    public final boolean loop, hold;
    public final List<String> unsupported;
    /** Its {@code timeline} instruction keyframes, by time (Lunar's {@code e.d.c.a.a.a}). */
    final List<Instruction> timeline;
    private final Map<String, Channel[]> bones = new LinkedHashMap<>();

    Clip(String name, JsonObject json) {
      this.name = name;
      // Lunar's loop types (e.d.b.a.c): true, "true" and "loop" loop; "hold_on_last_frame" holds; anything else plays once.
      JsonElement l = json.get("loop");
      String type = l != null && l.isJsonPrimitive() ? l.getAsString() : "";
      loop = type.equals("true") || type.equals("loop");
      hold = type.equals("hold_on_last_frame");
      List<String> warnings = new ArrayList<>();
      double end = 0;
      if (json.has("bones"))
        for (Map.Entry<String, JsonElement> bone : json.getAsJsonObject("bones").entrySet()) {
          JsonObject b = bone.getValue().getAsJsonObject();
          Channel[] channels = new Channel[3];
          String[] names = {"position", "rotation", "scale"};
          for (int i = 0; i < 3; i++) {
            channels[i] = new Channel(b.get(names[i]), i == 2 ? 1 : 0);
            end = Math.max(end, channels[i].end);
          }
          bones.put(bone.getKey(), channels);
        }
      // Lunar reads animation_length as a float; without one, the last keyframe, or unbounded when that's 0.
      length = json.has("animation_length") ? (double) json.get("animation_length").getAsFloat()
          : end == 0 ? Double.MAX_VALUE : end;
      if (!Double.isFinite(length) || length < 0)
        throw new IllegalArgumentException("Invalid clip duration");
      timeline = instructions(json.get("timeline"));
      for (String k :
          Arrays.asList(
              "sound_effects",
              "particle_effects",
              "anim_time_update",
              "blend_weight",
              "start_delay",
              "loop_delay")) if (json.has(k)) warnings.add(k);
      unsupported = Collections.unmodifiableList(warnings);
    }
  }

  /** A timeline entry: Molang run once as a controller's clock passes {@code time} seconds into the clip. */
  record Instruction(double time, Molang.Expression expression) {}

  /**
   * Lunar's timeline ({@code e.d.d.a.a.a}): each timestamp (a double) maps to one string or an array of them, all
   * sorted by time (stable, so a timestamp's strings keep their order).
   */
  private static List<Instruction> instructions(JsonElement timeline) {
    if (timeline == null || !timeline.isJsonObject()) return List.of();
    List<Instruction> out = new ArrayList<>();
    for (Map.Entry<String, JsonElement> e : timeline.getAsJsonObject().entrySet()) {
      double time = Double.parseDouble(e.getKey());
      JsonElement v = e.getValue();
      for (JsonElement s : v.isJsonArray() ? v.getAsJsonArray() : List.of(v))
        if (s.isJsonPrimitive()) out.add(new Instruction(time, Molang.compile(s.getAsString())));
    }
    out.sort(Comparator.comparingDouble(Instruction::time));
    return List.copyOf(out);
  }

  public final Map<String, Clip> clips;

  private GekAnimation(JsonObject json) {
    Map<String, Clip> m = new LinkedHashMap<>();
    JsonObject a = json.has("animations") ? json.getAsJsonObject("animations") : json;
    for (Map.Entry<String, JsonElement> e : a.entrySet())
      if (e.getValue().isJsonObject())
        m.put(e.getKey(), new Clip(e.getKey(), e.getValue().getAsJsonObject()));
    clips = Collections.unmodifiableMap(m);
  }

  public static GekAnimation parse(JsonObject json) {
    return new GekAnimation(json);
  }

  public Map<String, Transform> sample(String name, double seconds, Molang.Context context) {
    Clip clip = clips.get(name);
    if (clip == null) throw new IllegalArgumentException("Unknown animation " + name);
    double time = Math.max(0, seconds);
    if (clip.length > 0) time = clip.loop ? time % clip.length : Math.min(time, clip.length);
    return sampleAt(clip, time, context);
  }

  /**
   * The clip's last frame, where Lunar's trailing transition starts: sampled at its length without looping (a clip
   * without one, whose length Lunar takes as unbounded, at its last keyframe).
   */
  public Map<String, Transform> sampleEnd(String name, Molang.Context context) {
    Clip clip = clips.get(name);
    if (clip == null) throw new IllegalArgumentException("Unknown animation " + name);
    return sampleAt(clip, clip.length > 0 ? clip.length : Double.MAX_VALUE, context);
  }

  Map<String, Transform> sampleAt(Clip clip, double time, Molang.Context context) {
    Molang.Context timed = timed(time, context);
    Map<String, Transform> out = new LinkedHashMap<>();
    // Lunar's order (e.d.b.b): bone by bone.
    for (Map.Entry<String, Channel[]> e : clip.bones.entrySet()) out.put(e.getKey(), sample(e.getValue(), time, timed));
    return out;
  }

  /** One bone of a clip at {@code time}, as {@link #sampleAt} samples it; null when the clip doesn't animate it. */
  Transform sampleBone(Clip clip, String bone, double time, Molang.Context context) {
    Channel[] c = clip.bones.get(bone);
    return c == null ? null : sample(c, time, timed(time, context));
  }

  /** Scale, then rotation, then position, as Lunar evaluates a bone's channels. */
  private static Transform sample(Channel[] c, double time, Molang.Context timed) {
    double[] scale = c[2].sample(time, timed), rotation = c[1].sample(time, timed);
    return new Transform(c[0].sample(time, timed), rotation, scale);
  }

  /** {@code context} with {@code query.anim_time} at the clip time. */
  private static Molang.Context timed(double time, Molang.Context context) {
    return new Molang.Context() {
      public double get(String n) {
        return Molang.canonical(n).equals("query.anim_time") ? time : context.get(n);
      }

      public void set(String n, double v) {
        context.set(n, v);
      }

      public double random() {
        return context.random();
      }
    };
  }

  /**
   * The easing argument of the first keyframe of a bone's channel (0 position, 1 rotation, 2 scale) in clip
   * {@code name}, or NaN. A transition into the clip eases each channel with it (Lunar's {@code e.d.b.b.b}, with no
   * {@code transition_args}).
   */
  public double firstArg(String name, String bone, int channel) {
    Clip clip = clips.get(name);
    Channel[] channels = clip == null ? null : clip.bones.get(bone);
    return channels == null ? Double.NaN : channels[channel].frames.get(0).arg;
  }

  /** The bones a clip animates, in its order. */
  static Set<String> bones(Clip clip) {
    return clip.bones.keySet();
  }

  /** Whether a clip's bone has keyframes for a channel (0 position, 1 rotation, 2 scale). */
  static boolean keyed(Clip clip, String bone, int channel) {
    Channel[] c = clip.bones.get(bone);
    return c != null && c[channel].keyed;
  }

  /**
   * A clip's bone channel at {@code time}, its keyframes eased with {@code override} when given; its Molang sees
   * {@code query.anim_time} as {@code animTime}, which Lunar takes from the controller's current clip even when it
   * samples the previous one for a transition.
   */
  static double[] channel(Clip clip, String bone, int channel, double time, double animTime, Molang.Context context, String override, double arg) {
    return clip.bones.get(bone)[channel].sample(time, timed(animTime, context), override, arg);
  }

  /** One axis of {@link #channel}. */
  static double axis(Clip clip, String bone, int channel, int axis, double time, double animTime, Molang.Context context, String override, double arg) {
    return clip.bones.get(bone)[channel].axis(axis, time, timed(animTime, context), override, arg);
  }

  /** The easing and argument of a channel's first keyframe, which a transition into the clip eases with by default. */
  static String firstEasing(Clip clip, String bone, int channel) {
    return clip.bones.get(bone)[channel].frames.get(0).easing;
  }

  static double firstArg(Clip clip, String bone, int channel) {
    return clip.bones.get(bone)[channel].frames.get(0).arg;
  }

  private static final class Vector {
    final Molang.Expression[] values = new Molang.Expression[3];

    /**
     * Lunar's keyframe values ({@code e.d.d.a.a.h}/{@code i}): one value or a one-element array for all three axes, or
     * three; a JSON number is a constant and a string is Molang.
     */
    Vector(JsonElement input, double fallback) {
      if (input != null && input.isJsonObject()) input = input.getAsJsonObject().get("vector");
      for (int i = 0; i < 3; i++) {
        JsonElement v =
            input == null ? null : input.isJsonArray() ? input.getAsJsonArray().get(input.getAsJsonArray().size() == 1 ? 0 : i) : input;
        if (v == null || v.isJsonPrimitive() && v.getAsJsonPrimitive().isNumber()) {
          double constant = v == null ? fallback : v.getAsDouble();
          values[i] = c -> constant;
        } else values[i] = Molang.compile(v.getAsString());
      }
    }

    double[] eval(Molang.Context c) {
      return new double[] {values[0].evaluate(c), values[1].evaluate(c), values[2].evaluate(c)};
    }
  }

  /**
   * One of Lunar's keyframes ({@code e.d.c.a.d}): a value reached at {@code time} from the previous keyframe's, with
   * that keyframe's easing.
   */
  private static final class Frame {
    final double time;
    final Vector value;
    final String easing;
    final double arg;
    final boolean catmull;

    Frame(double time, Vector value, String easing, double arg) {
      this.time = time;
      this.value = value;
      this.easing = easing.toLowerCase(Locale.ROOT);
      this.arg = arg;
      catmull = this.easing.equals("catmullrom");
    }
  }

  /** Lunar's pre/post offset: {@code (double) 1.0E-5f}. */
  private static final double PRE_POST = 1.0E-5f;

  private static final class Channel {
    final List<Frame> frames = new ArrayList<>();
    /** Whether the channel has keyframes of its own (Lunar animates only those). */
    final boolean keyed;
    /** The latest keyframe time as written, which sets a clip's length when it gives none ({@code yS}). */
    final double end;

    /**
     * Lunar's keyframe bake ({@code e.d.d.a.a.f}/{@code g}): a timestamp map, or one value at 0. A keyframe with
     * {@code pre} and {@code post} becomes up to three: pre at {@code t - 1e-5f}, its value at {@code t}, post at
     * {@code t + 1e-5f} (one, at {@code t}, when pre and post are equal and there's no value); pre and post inherit its
     * easing. A channel of one keyframe is linear.
     */
    Channel(JsonElement e, double fallback) {
      double last = 0;
      if (e != null && e.isJsonObject() && !e.getAsJsonObject().has("vector")
          && !e.getAsJsonObject().has("pre") && !e.getAsJsonObject().has("post")) {
        TreeMap<Double, JsonElement> keys = new TreeMap<>();
        for (Map.Entry<String, JsonElement> f : e.getAsJsonObject().entrySet()) {
          double t = Double.parseDouble(f.getKey());
          if (!Double.isFinite(t) || t < 0) throw new IllegalArgumentException("Invalid keyframe time");
          keys.put(t, f.getValue());
          last = Math.max(last, t);
        }
        for (Map.Entry<Double, JsonElement> k : keys.entrySet())
          keyframe(k.getKey(), k.getValue(), null, Double.NaN, keys.size() == 1, fallback);
      } else if (e != null) keyframe(0, e, null, Double.NaN, true, fallback);
      keyed = !frames.isEmpty();
      if (frames.isEmpty()) frames.add(new Frame(0, new Vector(null, fallback), "linear", Double.NaN));
      end = last;
    }

    private void keyframe(double time, JsonElement e, String inherited, double inheritedArg, boolean single, double fallback) {
      JsonObject o = e.isJsonObject() ? e.getAsJsonObject() : null;
      if (o == null) {
        frames.add(new Frame(time, new Vector(e, fallback), single || inherited == null ? "linear" : inherited, inheritedArg));
        return;
      }
      // Lunar reads lerp_mode ahead of easing; either may name catmullrom.
      String easing = o.has("lerp_mode") ? o.get("lerp_mode").getAsString()
          : o.has("easing") ? o.get("easing").getAsString() : inherited;
      double arg = o.has("easingArgs") ? (o.getAsJsonArray("easingArgs").isEmpty() ? Double.NaN
          : o.getAsJsonArray("easingArgs").get(0).getAsDouble()) : easing == inherited ? inheritedArg : Double.NaN;
      JsonElement vector = o.get("vector"), pre = o.get("pre"), post = o.get("post");
      if (vector == null && pre == null && post == null) return;
      if (vector == null && pre != null && post != null && pre.isJsonObject() && post.isJsonObject()
          && pre.getAsJsonObject().has("vector") && pre.getAsJsonObject().get("vector").equals(post.getAsJsonObject().get("vector"))) {
        keyframe(time, pre, easing, arg, single, fallback);
        return;
      }
      if (pre != null) keyframe(time - PRE_POST, pre, easing, arg, single, fallback);
      if (vector != null) frames.add(new Frame(time, new Vector(vector, fallback), single || easing == null ? "linear" : easing, arg));
      if (post != null) keyframe(time + PRE_POST, post, easing, arg, single, fallback);
    }

    /**
     * Lunar's value at {@code time} ({@code e.d.b.b} with {@code e.d.b.b.a}'s frame lookup): the segment ending at the
     * first keyframe at or after {@code time}, eased by that keyframe's easing (a keyframe after a catmull-rom one is
     * catmull-rom too). Each axis evaluates its start value, then its end value.
     */
    double[] sample(double time, Molang.Context context) {
      return sample(time, context, null, Double.NaN);
    }

    /**
     * With {@code override} (a controller's transition easing, in effect for a tick as a transition ends), the segment
     * is eased with it instead of the keyframe's: linear ignores catmull-rom too ({@code e.d.b.b.a}).
     */
    double[] sample(double time, Molang.Context context, String override, double overrideArg) {
      return new double[] {axis(0, time, context, override, overrideArg), axis(1, time, context, override, overrideArg),
          axis(2, time, context, override, overrideArg)};
    }

    /** One axis at {@code time}: its start value, then its end value. */
    double axis(int axis, double time, Molang.Context context, String override, double overrideArg) {
      int n = frames.size(), i = -1;
      if (frames.get(0).time <= time) {
        i = n - 1;
        for (int k = 0; k + 1 < n; k++)
          if (frames.get(k + 1).time >= time) {
            i = k;
            break;
          }
      }
      int from = Math.max(i, 0), to = i < 0 ? 0 : Math.min(i + 1, n - 1);
      Frame a = frames.get(from), b = frames.get(to);
      double length = b.time - a.time, t = length == 0 ? 0 : (time - a.time) / length;
      boolean catmull = override == null && (b.catmull || to > 0 && frames.get(to - 1).catmull);
      String easing = override != null ? override.toLowerCase(Locale.ROOT) : b.easing;
      double arg = override != null && !Double.isNaN(overrideArg) ? overrideArg : b.arg;
      double x = a.value.values[axis].evaluate(context);
      if (a == b) return x;
      double y = b.value.values[axis].evaluate(context);
      if (catmull) {
        if (t >= 1) return y;
        if (t <= 0) return x;
        double p = (to < 2 ? a : frames.get(to - 2)).value.values[axis].evaluate(context),
            q = (to + 1 >= n ? b : frames.get(to + 1)).value.values[axis].evaluate(context);
        return .5 * (2 * x + (y - p) * t + (2 * p - 5 * x + 4 * y - q) * t * t + (3 * x - p - 3 * y + q) * t * t * t);
      }
      if (easing.equals("linear") || easing.equals("none") || easing.equals("custom") || !EASINGS.contains(easing))
        return t >= 1 ? y : t <= 0 ? x : x + (y - x) * t;
      return t >= 1 ? y : t <= 0 ? x : x + (y - x) * ease(easing, t, arg);
    }
  }

  /** The easing names Lunar knows besides linear ({@code e.d.b.a.b.EASING_TYPES}). */
  private static final Set<String> EASINGS = Set.of("step", "easeinsine", "easeoutsine", "easeinoutsine", "easeinquad",
      "easeoutquad", "easeinoutquad", "easeincubic", "easeoutcubic", "easeinoutcubic", "easeinquart", "easeoutquart",
      "easeinoutquart", "easeinquint", "easeoutquint", "easeinoutquint", "easeinexpo", "easeoutexpo", "easeinoutexpo",
      "easeincirc", "easeoutcirc", "easeinoutcirc", "easeinback", "easeoutback", "easeinoutback", "easeinelastic",
      "easeoutelastic", "easeinoutelastic", "easeinbounce", "easeoutbounce", "easeinoutbounce");

  /**
   * Lunar's GeckoLib easing ({@code e.d.b.a.b} and its enum {@code a}): the name is only lower-cased, so an unknown
   * or underscored name is linear, as is "custom" or "none". {@code arg} is the keyframe's first easingArgs value, or
   * NaN.
   */
  static double ease(String name, double t, double arg) {
    return switch (name.toLowerCase(Locale.ROOT)) {
      case "step" -> step(t, arg);
      case "easeinsine" -> sine(t);
      case "easeoutsine" -> 1 - sine(1 - t);
      case "easeinoutsine" -> t < .5 ? sine(t * 2) / 2 : 1 - sine((1 - t) * 2) / 2;
      case "easeinquad" -> t * t;
      case "easeoutquad" -> 1 - (1 - t) * (1 - t);
      case "easeinoutquad" -> t < .5 ? 4 * t * t / 2 : 1 - Math.pow((1 - t) * 2, 2) / 2;
      case "easeincubic" -> t * t * t;
      case "easeoutcubic" -> 1 - Math.pow(1 - t, 3);
      case "easeinoutcubic" -> t < .5 ? Math.pow(t * 2, 3) / 2 : 1 - Math.pow((1 - t) * 2, 3) / 2;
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
      case "easeinback" -> back(t, arg);
      case "easeoutback" -> 1 - back(1 - t, arg);
      case "easeinoutback" -> {
        double overshoot = Double.isNaN(arg) ? 1.525 : arg * 1.525;
        yield t < .5 ? back(t * 2, overshoot) / 2 : 1 - back((1 - t) * 2, overshoot) / 2;
      }
      case "easeinelastic" -> elastic(t, arg);
      case "easeoutelastic" -> 1 - elastic(1 - t, arg);
      case "easeinoutelastic" -> {
        double a = (Double.isNaN(arg) ? 1 : arg) / 1.5;
        yield t < .5 ? elastic(t * 2, a) / 2 : 1 - elastic((1 - t) * 2, a) / 2;
      }
      case "easeinbounce" -> 1 - bounce(1 - t, arg);
      case "easeoutbounce" -> bounce(t, arg);
      case "easeinoutbounce" -> t < .5 ? (1 - bounce(1 - t * 2, arg)) / 2 : (1 + bounce(t * 2 - 1, arg)) / 2;
      default -> t;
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

  /** {@code arg} scales the 1.70158 overshoot; NaN keeps it. */
  private static double back(double t, double arg) {
    double s = Double.isNaN(arg) ? 1.70158 : arg * 1.70158;
    return t * t * ((s + 1) * t - s);
  }

  private static double elastic(double t, double arg) {
    if (t == 0) return 0;
    if (t == 1) return 1;
    double a = Double.isNaN(arg) ? 1 : arg;
    return Math.pow(2, 10 * t - 10) * Math.cos((t - 1) * a * 20 * Math.PI / 3);
  }

  /** The lowest of four parabolas; {@code arg} (default .25) is the bounciness. Lunar's constants are floats. */
  private static double bounce(double t, double arg) {
    double k = Double.isNaN(arg) ? .25 : arg;
    return Math.min(
        Math.min(7.5625 * t * t, 30.25 * k * Math.pow(t - 0.5454545617103577, 2) + 1 - k),
        Math.min(121 * k * k * Math.pow(t - 0.8181818127632141, 2) + 1 - k * k,
            484 * k * k * k * Math.pow(t - 0.9545454382896423, 2) + 1 - k * k * k));
  }

  /**
   * {@code max(2, arg)} steps (truncated): 0 below 0, (n-1)/n above (n-1)/n, else the largest k/n not above t found
   * by Lunar's binary search, which never returns 1.
   */
  private static double step(double t, double arg) {
    int n = (int) (Double.isNaN(arg) ? 2 : Math.max(2, arg));
    if (t < 0) return 0;
    double size = 1.0 / n, last = (n - 1) * size;
    if (t > last) return last;
    int lo = 0, hi = n - 1;
    while (hi - lo != 1) {
      int mid = lo + (hi - lo) / 2;
      if (t >= mid * size) lo = mid;
      else hi = mid;
    }
    return lo * size;
  }
}
