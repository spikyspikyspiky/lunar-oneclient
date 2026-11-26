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
    private final Map<String, Channel[]> bones = new LinkedHashMap<>();

    Clip(String name, JsonObject json) {
      this.name = name;
      JsonElement l = json.get("loop");
      loop = l != null && l.isJsonPrimitive() && l.getAsString().equals("true");
      hold = l != null && l.getAsString().equals("hold_on_last_frame");
      List<String> warnings = new ArrayList<>();
      double end = 0;
      if (json.has("bones"))
        for (Map.Entry<String, JsonElement> bone : json.getAsJsonObject("bones").entrySet()) {
          JsonObject b = bone.getValue().getAsJsonObject();
          Channel[] channels = new Channel[3];
          String[] names = {"position", "rotation", "scale"};
          for (int i = 0; i < 3; i++) {
            channels[i] = new Channel(b.get(names[i]), i == 2 ? 1 : 0);
            end = Math.max(end, channels[i].end());
          }
          bones.put(bone.getKey(), channels);
        }
      length = json.has("animation_length") ? json.get("animation_length").getAsDouble() : end;
      if (!Double.isFinite(length) || length < 0)
        throw new IllegalArgumentException("Invalid clip duration");
      for (String k :
          Arrays.asList(
              "sound_effects",
              "particle_effects",
              "timeline",
              "anim_time_update",
              "blend_weight",
              "start_delay",
              "loop_delay")) if (json.has(k)) warnings.add(k);
      unsupported = Collections.unmodifiableList(warnings);
    }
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
    final double local = time;
    Molang.Context timed =
        new Molang.Context() {
          public double get(String n) {
            return Molang.canonical(n).equals("query.anim_time") ? local : context.get(n);
          }

          public void set(String n, double v) {
            context.set(n, v);
          }

          public double call(String n, double[] a) {
            return context.call(n, a);
          }

          public double random() {
            return context.random();
          }
        };
    Map<String, Transform> out = new LinkedHashMap<>();
    for (Map.Entry<String, Channel[]> e : clip.bones.entrySet()) {
      Channel[] c = e.getValue();
      out.put(
          e.getKey(),
          new Transform(
              c[0].sample(time, timed), c[1].sample(time, timed), c[2].sample(time, timed)));
    }
    return out;
  }

  private static final class Vector {
    final Molang.Expression[] values = new Molang.Expression[3];

    Vector(JsonElement input, double fallback) {
      if (input != null && input.isJsonObject()) input = input.getAsJsonObject().get("vector");
      for (int i = 0; i < 3; i++) {
        JsonElement v =
            input == null ? null : input.isJsonArray() ? input.getAsJsonArray().get(i) : input;
        values[i] = Molang.compile(v == null ? Double.toString(fallback) : v.getAsString());
      }
    }

    double[] eval(Molang.Context c) {
      return new double[] {values[0].evaluate(c), values[1].evaluate(c), values[2].evaluate(c)};
    }
  }

  private static final class Frame {
    final double time;
    final Vector pre, post;
    final String easing;
    final double arg;
    final boolean catmull;

    Frame(double time, JsonElement e, double fallback) {
      this.time = time;
      JsonObject o = e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
      pre =
          new Vector(
              o != null && o.has("pre")
                  ? o.get("pre")
                  : o != null && o.has("post") ? o.get("post") : e,
              fallback);
      post =
          new Vector(
              o != null && o.has("post")
                  ? o.get("post")
                  : o != null && o.has("pre") ? o.get("pre") : e,
              fallback);
      easing = o != null && o.has("easing") ? o.get("easing").getAsString() : "linear";
      arg =
          o != null && o.has("easingArgs") && o.getAsJsonArray("easingArgs").size() > 0
              ? o.getAsJsonArray("easingArgs").get(0).getAsDouble()
              : Double.NaN;
      catmull =
          o != null && o.has("lerp_mode") && o.get("lerp_mode").getAsString().equals("catmullrom");
    }
  }

  private static final class Channel {
    final List<Frame> frames = new ArrayList<>();

    Channel(JsonElement e, double fallback) {
      if (e != null
          && e.isJsonObject()
          && !e.getAsJsonObject().has("vector")
          && !e.getAsJsonObject().has("pre")
          && !e.getAsJsonObject().has("post")) {
        for (Map.Entry<String, JsonElement> f : e.getAsJsonObject().entrySet()) {
          double t = Double.parseDouble(f.getKey());
          if (!Double.isFinite(t) || t < 0)
            throw new IllegalArgumentException("Invalid keyframe time");
          frames.add(new Frame(t, f.getValue(), fallback));
        }
        Collections.sort(frames, Comparator.comparingDouble(f -> f.time));
      } else frames.add(new Frame(0, e, fallback));
      if (frames.isEmpty()) frames.add(new Frame(0, null, fallback));
    }

    double end() {
      return frames.get(frames.size() - 1).time;
    }

    double[] sample(double time, Molang.Context context) {
      if (time < frames.get(0).time) return frames.get(0).pre.eval(context);
      int i = 0;
      while (i + 1 < frames.size() && frames.get(i + 1).time <= time) i++;
      Frame a = frames.get(i);
      if (i + 1 == frames.size() || time == a.time) return a.post.eval(context);
      Frame b = frames.get(i + 1);
      double t = (time - a.time) / (b.time - a.time);
      double[] x = a.post.eval(context), y = b.pre.eval(context), v = new double[3];
      if (a.catmull || b.catmull) {
        double[] p = frames.get(Math.max(0, i - 1)).post.eval(context),
            q = frames.get(Math.min(frames.size() - 1, i + 2)).pre.eval(context);
        for (int n = 0; n < 3; n++)
          v[n] =
              .5
                  * ((2 * x[n])
                      + (-p[n] + y[n]) * t
                      + (2 * p[n] - 5 * x[n] + 4 * y[n] - q[n]) * t * t
                      + (-p[n] + 3 * x[n] - 3 * y[n] + q[n]) * t * t * t);
      } else {
        t = ease(b.easing, t, b.arg);
        for (int n = 0; n < 3; n++) v[n] = x[n] + (y[n] - x[n]) * t;
      }
      return v;
    }
  }

  /** Gecko easing names; unknown names fail visibly rather than silently changing motion. */
  static double ease(String name, double t, double arg) {
    String n = name.toLowerCase(Locale.ROOT).replace("_", "");
    if (n.equals("linear")) return t;
    if (n.equals("step"))
      return Math.floor(t * (Double.isNaN(arg) ? 2 : Math.max(1, arg)))
          / (Double.isNaN(arg) ? 2 : Math.max(1, arg));
    boolean inout = n.startsWith("easeinout"), out = !inout && n.startsWith("easeout");
    String kind = n.replaceFirst("^ease(inout|in|out)", "");
    if (inout) return t < .5 ? base(kind, 2 * t, arg) / 2 : 1 - base(kind, 2 - 2 * t, arg) / 2;
    return out ? 1 - base(kind, 1 - t, arg) : base(kind, t, arg);
  }

  private static double base(String n, double t, double arg) {
    switch (n) {
      case "sine":
        return 1 - Math.cos(t * Math.PI / 2);
      case "quad":
        return t * t;
      case "cubic":
        return t * t * t;
      case "quart":
        return t * t * t * t;
      case "quint":
        return Math.pow(t, 5);
      case "expo":
        return t == 0 ? 0 : Math.pow(2, 10 * t - 10);
      case "circ":
        return 1 - Math.sqrt(1 - t * t);
      case "back":
        double s = Double.isNaN(arg) ? 1.70158 : arg;
        return (s + 1) * t * t * t - s * t * t;
      case "elastic":
        if (t == 0 || t == 1) return t;
        double p = Double.isNaN(arg) ? .3 : arg;
        return -Math.pow(2, 10 * t - 10) * Math.sin((t - 1 - p / 4) * 2 * Math.PI / p);
      case "bounce":
        return 1 - bounce(1 - t);
      default:
        throw new IllegalArgumentException("Unsupported animation easing " + n);
    }
  }

  private static double bounce(double x) {
    double n = 7.5625, d = 2.75;
    if (x < 1 / d) return n * x * x;
    if (x < 2 / d) {
      x -= 1.5 / d;
      return n * x * x + .75;
    }
    if (x < 2.5 / d) {
      x -= 2.25 / d;
      return n * x * x + .9375;
    }
    x -= 2.625 / d;
    return n * x * x + .984375;
  }
}
