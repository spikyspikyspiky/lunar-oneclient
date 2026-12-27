package lunarviewer;

import com.google.gson.*;
import java.lang.reflect.*;
import java.util.*;

/**
 * GEK keyframe sampling: every clip of every animation file in Lunar's catalog, baked by Lunar ({@code e.d.d.a.a.d} to
 * {@code e.d.c.a.b}) and sampled by its keyframe evaluator ({@code e.d.b.b.a} for the frame lookup, {@code e.d.b.b.a}
 * static {@code a(...)} for the value, no transition), against {@link GekAnimation#sampleAt}, at a grid of times and at
 * and around every keyframe, in the same Molang environment ({@link DiffEnv}).
 *
 * <p>Conventions: Lunar keeps rotations in radians with X and Y negated, offsets and scales as authored.
 */
final class DiffGekAnim {
  static final String NAME = "GEK keyframes (bone values over time)";

  private final Object gson, compiler;
  private final Class<?> animFile, instance, state, channelType, axisType, persistent, queriesType;
  private final Method fromJson, bake, instanceOf, sample, map, length, usedVariables;
  private final DiffEnv env;
  private final Constructor<?> stateNew;
  private final Object[] channels, axes;

  DiffGekAnim(DiffLunar l, DiffEnv env) {
    animFile = l.type("e.d.d.a.a.d");
    gson = DiffLunar.getStatic(animFile, "QC");
    fromJson = DiffLunar.method(gson.getClass(), "fromJson", String.class, Class.class);
    Class<?> compilerType = l.type("e.d.d.c.c");
    compiler = DiffLunar.getStatic(compilerType, "Xk");
    bake = DiffLunar.method(animFile, "a", l.type("com.moonsworth.lunar.c.C.B"), compilerType);
    Class<?> baked = l.type("e.d.c.a.b"), anim = l.type("e.d.c.a.a");
    map = DiffLunar.method(baked, "xm");
    length = DiffLunar.method(anim, "length");
    instance = l.type("e.d.b.b.a");
    Class<?> easing = l.type("e.d.b.a.b"), loop = l.type("e.d.b.a.c");
    instanceOf = DiffLunar.method(instance, "a", anim, easing, loop, double.class);
    state = l.type("e.d.b.b.e");
    persistent = l.type("e.d.g.c");
    queriesType = l.type("e.d.g.c$a");
    stateNew = DiffLunar.constructor(state, instance, instance, double.class, double.class, int.class, boolean.class,
        boolean.class, easing, l.type("e.d.d.c.a.b").arrayType(), persistent, queriesType);
    channelType = l.type("e.d.b.b.a$d");
    axisType = l.type("e.d.b.b.a$a");
    channels = channelType.getEnumConstants();
    axes = axisType.getEnumConstants();
    sample = DiffLunar.method(l.type("e.d.b.b"), "a", state, state, instance, instance, int.class, int.class,
        channelType, axisType, easing, float.class);
    usedVariables = DiffLunar.method(anim, "xe");
    this.env = env;
  }

  /** Lunar's baked clips of an animation file, by name. */
  @SuppressWarnings("unchecked")
  Map<String, Object> bake(String json) {
    Object parsed = DiffLunar.call(fromJson, gson, json, animFile);
    return (Map<String, Object>) DiffLunar.call(map, DiffLunar.call(bake, parsed, null, compiler));
  }

  /** Lunar's channel values of bone animation {@code bone} of {@code clip} at {@code time}: [channel][axis], or null when absent. */
  float[][] lunar(Object clip, int bone, double time, Object store, Object queries) {
    Object loop = DiffLunar.call(DiffLunar.method(clip.getClass(), "wb"), clip);
    Object inst = DiffLunar.call(instanceOf, null, clip, null, loop, time);
    Object st = DiffLunar.create(stateNew, inst, null, time, -1.0, 0, false, false, null, null, store, queries);
    float[][] out = new float[3][];
    Object bones = DiffLunar.call(DiffLunar.method(clip.getClass(), "xd"), clip);
    Object boneAnim = Array.get(bones, bone);
    for (int c = 0; c < 3; c++) {
      Object stack = DiffLunar.call(DiffLunar.method(channelType, "keyframeStack", boneAnim.getClass()), channels[c], boneAnim);
      boolean any = false;
      for (Object axis : axes)
        any |= Array.getLength(DiffLunar.call(DiffLunar.method(axisType, "keyframes", stack.getClass()), axis, stack)) > 0;
      if (!any) continue;
      float def = (float) DiffLunar.get(channels[c], "defaultValue");
      out[c] = new float[3];
      for (int a = 0; a < 3; a++)
        out[c][a] = (float) DiffLunar.call(sample, null, st, null, inst, null, bone, -1, channels[c], axes[a], null, def);
    }
    return out;
  }

  int compare(String asset, String json, DiffReport report, DiffLunar l) {
    Map<String, Object> clips;
    try {
      // Constant random calls are folded when compiled, in a different order on each side: all draw one value.
      DiffHooks.constant(.75);
      clips = bake(json);
    } catch (RuntimeException e) {
      report.differ(NAME, "Lunar rejects an animation file", asset, json.length(), String.valueOf(e));
      DiffHooks.stream(-1);
      return 0;
    }
    GekAnimation mod;
    JsonObject root = JsonParser.parseString(json).getAsJsonObject();
    try {
      DiffHooks.constant(.75);
      mod = GekAnimation.parse(root);
    } catch (RuntimeException e) {
      report.differ(NAME, "mod rejects an animation file Lunar bakes", asset, json.length(), String.valueOf(e));
      DiffHooks.stream(-1);
      return 0;
    }
    DiffHooks.stream(-1);
    Object store = env.owner();
    int samples = 0;
    for (Map.Entry<String, Object> clipEntry : clips.entrySet()) {
      String name = clipEntry.getKey();
      Object clip = clipEntry.getValue();
      GekAnimation.Clip modClip = mod.clips.get(name);
      if (modClip == null) {
        report.differ(NAME, "clip missing in the mod", asset, json.length(), name);
        continue;
      }
      double len = (double) DiffLunar.call(length, clip);
      if (len != modClip.length)
        report.differ(NAME, "clip length", asset, json.length(), name + ": Lunar " + len + ", mod " + modClip.length);
      TreeSet<Double> times = new TreeSet<>();
      // An unbounded clip (no animation_length, keyframes only at 0) is sampled over its keyframes, or 2 s.
      double span = len;
      if (len == Double.MAX_VALUE) {
        span = 0;
        for (double k : keyTimes(root, name)) span = Math.max(span, k);
        if (span == 0) span = 2;
      }
      for (int k = 0; k <= 16; k++) times.add(span * k / 16);
      for (double kt : keyTimes(root, name))
        for (double d : new double[] {-1e-3, -2e-5, 0, 2e-5, 1e-3}) if (kt + d >= 0 && kt + d <= span) times.add(kt + d);
      Object bones = DiffLunar.call(DiffLunar.method(clip.getClass(), "xd"), clip);
      Set<Object> used = new HashSet<>((Collection<?>) DiffLunar.call(usedVariables, clip));
      used.addAll(env.spelled(json));
      for (double t : times) {
        // One table and one context for the whole frame, as Lunar shares its table across bones and channels.
        Object frameTable = env.table(store, used);
        Molang.Context ctx = env.context();
        // The keyframe math alone, at the same clip time (looping and controllers are compared elsewhere), bone by
        // bone in Lunar's order on both sides.
        for (int b = 0; b < Array.getLength(bones); b++) {
          Object boneAnim = Array.get(bones, b);
          String bone = (String) DiffLunar.call(DiffLunar.method(boneAnim.getClass(), "xn"), boneAnim);
          // Unseeded random draws: both sides draw from one deterministic stream (DiffHooks), restarted for this bone.
          JsonElement boneJson = root.getAsJsonObject("animations").getAsJsonObject(name).getAsJsonObject("bones").get(bone);
          boolean random = boneJson != null && DiffMolang.unseeded(boneJson.toString());
          long seed = Objects.hash(asset, name, bone, t) & 0x7fffffffL;
          if (random) {
            DiffHooks.stream(seed);
            if (t == times.first()) report.tally(NAME, "bone animations with unseeded random draws, compared on a shared stream");
          }
          float[][] lv = lunar(clip, b, t, store, frameTable);
          if (random) DiffHooks.stream(seed);
          GekAnimation.Transform mt = mod.sampleBone(modClip, bone, t, ctx);
          DiffHooks.stream(-1);
          samples++;
          // Lunar's channel order: scale, rotation, translation.
          double[][] expect = mt == null ? null : new double[][] {mt.scale,
              {Math.toRadians(-mt.rotation[0]), Math.toRadians(-mt.rotation[1]), Math.toRadians(mt.rotation[2])}, mt.position};
          String[] cname = {"scale", "rotation", "position"};
          for (int c = 0; c < 3; c++) {
            if (lv[c] == null) continue;
            if (expect == null) {
              report.differ(NAME, "bone missing in the mod", asset, json.length(), name + "/" + bone);
              break;
            }
            for (int a = 0; a < 3; a++) {
              // Lunar's values are floats; allow a few float steps at large magnitudes.
              double tol = Math.max(c == 1 ? 1e-4 : 1e-4 * Math.max(1, Math.abs(lv[c][a])), 4 * Math.ulp(lv[c][a]));
              if (!(Math.abs(lv[c][a] - expect[c][a]) <= tol)) {
                String unit = c == 1 ? " (degrees: Lunar " + fmt(Math.toDegrees(c == 1 && a < 2 ? -lv[c][a] : lv[c][a])) + ", mod " + fmt(mt.rotation[a]) + ")" : "";
                report.differ(NAME, cname[c] + " value", asset, json.length(), name + "/" + bone + " " + cname[c] + "." + "xyz".charAt(a)
                    + " at t=" + fmt(t) + ": Lunar " + fmt(lv[c][a]) + ", mod " + fmt(expect[c][a]) + unit);
                c = 3;
                break;
              }
            }
          }
        }
      }
    }
    return samples;
  }

  private static String fmt(double d) {
    return String.format(Locale.ROOT, "%.5f", d);
  }

  /** Every keyframe time of a clip, from the JSON. */
  static List<Double> keyTimes(JsonObject root, String clip) {
    List<Double> out = new ArrayList<>();
    JsonObject a = root.getAsJsonObject("animations");
    if (a == null || !a.has(clip)) return out;
    JsonObject bones = a.getAsJsonObject(clip).getAsJsonObject("bones");
    if (bones == null) return out;
    for (Map.Entry<String, JsonElement> b : bones.entrySet())
      if (b.getValue().isJsonObject())
        for (Map.Entry<String, JsonElement> ch : b.getValue().getAsJsonObject().entrySet())
          if (ch.getValue().isJsonObject() && !ch.getValue().getAsJsonObject().has("vector"))
            for (String k : ch.getValue().getAsJsonObject().keySet())
              try { out.add(Double.parseDouble(k)); } catch (NumberFormatException ignored) {}
    return out;
  }
}
