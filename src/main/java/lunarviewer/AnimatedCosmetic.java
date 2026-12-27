package lunarviewer;

import com.google.gson.*;
import java.util.*;

/** Shared immutable assets; each visible player gets independent controller state. */
final class AnimatedCosmetic {
  final JsonObject definition;
  final GekModel model;
  final GekAnimation animations;
  final String attachment;
  final List<Controller> controllers = new ArrayList<>();
  final Map<Molang.Expression, GekModel> variants = new LinkedHashMap<>();
  /** The definition's {@code hide_head} ... {@code hide_right_leg} flags, in {@link SkinVisibility}'s part order. */
  final boolean[] hides = new boolean[6];
  /** Whether this is a Mini Me ({@code special_cosmetic_type}), drawn with its wearer's skin. */
  final boolean minime;
  /** Whether it's a companion ({@code type}), and whether it lifts over a chestplate ({@code offset_with_chestplate}). */
  final boolean companion, offsetWithChestplate;

  GekModel model(Molang.Context context) {
    for (Map.Entry<Molang.Expression, GekModel> variant : variants.entrySet())
      if (variant.getKey().evaluate(context) != 0) return variant.getValue();
    return model;
  }

  /** A queued clip of a state ({@code e.d.b.c$b}): a string names a looping clip; an object's clip loops when it says so. */
  record Entry(String clip, Loop loop) {}

  /** Lunar's loop types ({@code e.d.b.a.c}); DEFAULT defers to the clip's own. */
  enum Loop { DEFAULT, PLAY_ONCE, HOLD, LOOP }

  /** Lunar's raw animation from a state's {@code anim} ({@code e.d.b.c$a}). */
  static List<Entry> entries(JsonElement anim) {
    List<Entry> out = new ArrayList<>();
    if (anim == null || anim.isJsonNull()) return out;
    if (anim.isJsonPrimitive()) out.add(new Entry(anim.getAsString(), Loop.LOOP));
    else if (anim.isJsonArray()) {
      for (JsonElement e : anim.getAsJsonArray()) if (e.isJsonObject()) entry(e.getAsJsonObject(), out);
    } else if (anim.isJsonObject()) entry(anim.getAsJsonObject(), out);
    return out;
  }

  private static void entry(JsonObject o, List<Entry> out) {
    if (o.has("name") && o.get("name").isJsonPrimitive())
      out.add(new Entry(o.get("name").getAsString(), o.has("loop") && o.get("loop").getAsBoolean() ? Loop.LOOP : Loop.DEFAULT));
  }

  /**
   * One state of a Molang controller (Lunar's {@code g.b.b$b}): it plays while {@code plays_when} is exactly 1, with
   * its transition length (rounded up to whole ticks, the controller's default without one), easing and arguments.
   * Lunar reads no weight, and never applies {@code animation_speed}.
   */
  static final class State {
    final List<Entry> entries;
    final String easing;
    final Molang.Expression condition, transition;
    final double arg;
    State(JsonObject json) {
      entries = entries(json.get("anim"));
      easing = text(json, "transition_easing", "linear");
      condition = Molang.compile(text(json, "plays_when", "1"));
      transition = json.has("transition_ticks") ? Molang.compile(json.get("transition_ticks").getAsString()) : null;
      JsonElement args = json.get("transition_args");
      arg = args != null && args.isJsonArray() && !args.getAsJsonArray().isEmpty() ? args.getAsJsonArray().get(0).getAsDouble() : Double.NaN;
    }
  }

  /** Lunar's controller default (g.b.g: 10 ticks), also used for companion clip changes. */
  static final String DEFAULT_TRANSITION_TICKS = "10";

  /**
   * A controller definition: Lunar's "molang" state machine ({@code g.b.b}: states, a default transition) or its "single"
   * one ({@code g.b.f}: one clip, its transition fixed).
   */
  static final class Controller {
    final List<State> states = new ArrayList<>();
    final int defaultTicks;
    /** The "single" machine's clip, or null. */
    final List<Entry> single;
    Controller(JsonObject json) {
      defaultTicks = json.has("default_transition_ticks") ? json.get("default_transition_ticks").getAsInt() : 10;
      for (JsonElement state : json.getAsJsonArray("states")) states.add(new State(state.getAsJsonObject()));
      single = null;
    }
    Controller(List<Entry> single, int ticks) {
      this.single = single;
      defaultTicks = ticks;
    }
  }

  AnimatedCosmetic(JsonObject definition, GekModel model, GekAnimation animations) {
    this.definition = definition; this.model = model; this.animations = animations;
    attachment = text(definition, "attached_bone", "NONE");
    minime = text(definition, "special_cosmetic_type", "").equals("minime");
    companion = text(definition, "type", "").equals("companion");
    offsetWithChestplate = definition.has("offset_with_chestplate") && definition.get("offset_with_chestplate").getAsBoolean();
    String[] parts = {"head", "body", "left_arm", "right_arm", "left_leg", "right_leg"};
    for (int i = 0; i < parts.length; i++) {
      JsonElement hide = definition.get("hide_" + parts[i]);
      hides[i] = hide != null && hide.isJsonPrimitive() && hide.getAsBoolean();
    }
    JsonObject machine = definition.has("state_machine") ? definition.getAsJsonObject("state_machine") : new JsonObject();
    if (machine.has("controllers")) {
      for (JsonElement c : machine.getAsJsonArray("controllers")) controllers.add(new Controller(c.getAsJsonObject()));
    } else {
      int ticks = machine.has("transition_tick_length") ? ceil(machine.get("transition_tick_length").getAsFloat()) : 10;
      if (definition.has("default_anim") && definition.get("default_anim").isJsonObject()) {
        // The old format (not Lunar's; it requires a state machine): a molang machine of the clips' conditions.
        JsonObject c = new JsonObject(); JsonArray states = new JsonArray();
        for (Map.Entry<String, JsonElement> entry : definition.getAsJsonObject("default_anim").entrySet()) {
          JsonObject state = new JsonObject(); state.addProperty("anim", entry.getKey()); state.add("plays_when", entry.getValue()); states.add(state);
        }
        c.add("states", states); c.addProperty("default_transition_ticks", ticks);
        controllers.add(new Controller(c));
      } else {
        JsonElement anim = machine.has("anim") ? machine.get("anim")
            : new JsonPrimitive(animations.clips.isEmpty() ? "" : animations.clips.keySet().iterator().next());
        controllers.add(new Controller(entries(anim), ticks));
      }
    }
  }

  /** Lunar's {@code at.bt}: up to the next integer above, toward zero below. */
  static int ceil(double d) {
    int n = (int) d;
    return d > n ? n + 1 : n;
  }

  /**
   * One player's controllers for this cosmetic, sampled once per update: Lunar's GeckoLib 5 controllers
   * ({@link Runner}) applied in order to fresh bone poses, non-additive as all of Lunar's cosmetic controllers are,
   * those resetting to rest last.
   */
  final class Playback {
    final List<Runner> runners = new ArrayList<>();
    private final Layer override = new Layer();
    /** The manager's update times ({@code e.d.a.b.a.m}): the last and the one before (NaN until two differ). */
    private double last = Double.NaN, before = Double.NaN;
    Playback() { for (Controller c : controllers) runners.add(new Runner(c)); }
    Map<String, GekAnimation.Transform> sample(double seconds, Molang.Context context) {
      double time = seconds * 20;
      if (time != last) { before = Math.min(time, last); last = time; }
      Map<String, Pose> poses = new LinkedHashMap<>();
      List<Sample> samples = new ArrayList<>();
      // Lunar's frame reads a copy of the cosmetic's variables taken as the update starts; timeline instructions write
      // only the variables themselves (their own frames), so what they set shows from the next update, unless this
      // frame sets the same variable after them.
      Map<String, Double> stored = new LinkedHashMap<>();
      Molang.Context frame = new Molang.Context() {
        public double get(String n) {
          return context.get(n);
        }

        public void set(String n, double v) {
          context.set(n, v);
          stored.remove(Molang.canonical(n));
        }

        public double random() {
          return context.random();
        }
      };
      for (Runner runner : runners) {
        Sample sample = runner.tick(time, Double.isNaN(before), frame, stored);
        if (sample != null) samples.add(sample);
      }
      // As Lunar's renderer (e.d.f.h): controllers in a trailing transition after the rest, so they ease only the
      // channels nothing else set this update.
      for (Sample sample : samples) if (!sample.resetting) apply(sample, poses, frame);
      for (Sample sample : samples) if (sample.resetting) apply(sample, poses, frame);
      stored.forEach(context::set);
      Map<String, GekAnimation.Transform> result = new LinkedHashMap<>();
      for (Map.Entry<String, Pose> pose : poses.entrySet()) result.put(pose.getKey(), pose.getValue().transform());
      return result;
    }
    /** A companion's clip, when its state names one, replaces the controllers; changes blend like a state change. */
    Map<String, GekAnimation.Transform> sample(String clip, double seconds, Molang.Context context) {
      if (clip == null || !animations.clips.containsKey(clip)) { override.stop(seconds); return sample(seconds, context); }
      return override.play(clip, seconds, Integer.parseInt(DEFAULT_TRANSITION_TICKS), "linear", context);
    }
  }

  // Lunar's GeckoLib 5 controller (e.d.b.a), its stages (e.d.b.b.c), animation points (e.d.b.b.a) and the bone
  // applier (e.d.b.b.a(e, f.a)), ported.

  /** Where a controller is in a clip ({@code e.d.b.b.a}): the clip, its time, the loop type and an easing override. */
  record Point(GekAnimation.Clip clip, String easing, Loop loop, double time) {
    boolean atEnd() {
      return Math.abs(time - clip.length) < (double) 1.0E-5F;
    }

    Point at(double t, String easing) {
      if (Math.abs(t - time) < (double) 1.0E-5F) return new Point(clip, easing, loop, time);
      return new Point(clip, easing, loop, Math.max(0, Math.min(t, clip.length)));
    }
  }

  /** One stage of a controller's timeline ({@code e.d.b.b.c$a}): a clip, or a transition (leading or trailing). */
  record Stage(double start, double end, boolean transition, GekAnimation.Clip clip, Loop loop) {}

  /** A controller's timeline ({@code e.d.b.b.c}). */
  record Stages(Stage[] stages) {
    /** When it ends: the trailing transition's start, or the last clip's end. */
    double done() {
      Stage s = stages[stages.length - 1];
      return s.transition ? s.start : s.end;
    }

    double end() {
      return stages[stages.length - 1].end;
    }

    int index(double t) {
      for (int i = 0; i < stages.length; i++) if (t < stages[i].end) return i;
      return stages.length - 1;
    }

    Stage at(double t) {
      return stages[index(t)];
    }

    int transitionTicks() {
      return stages[0].transition ? ceil(stages[0].end * 20.0) : 0;
    }

    double transitionTime(double t) {
      Stage s = at(t);
      return s.transition ? t - s.start : -1;
    }

    boolean resetting(double t) {
      int i = index(t);
      return i == stages.length - 1 && stages[i].transition;
    }

    /** The clip stage at {@code t}: itself, or a transition's neighbour. */
    Stage clipStage(double t) {
      int i = index(t);
      Stage s = stages[i];
      if (!s.transition) return s;
      return i >= stages.length - 1 ? stages[i - 1] : stages[i + 1];
    }

    Point point(double t, Point previous, String easing) {
      int i = index(t);
      Stage s = stages[i];
      double local = t - s.start;
      if (s.transition) {
        boolean last = i >= stages.length - 1;
        s = stages[last ? i - 1 : i + 1];
        local = last ? s.clip.length : 0.0;
      }
      if (previous == null || previous.clip != s.clip || local * 2.0 < previous.time)
        return new Point(s.clip, easing, s.loop, Math.max(0, Math.min(local, s.clip.length)));
      return previous.at(local, easing);
    }
  }

  /** What a controller hands the applier each update ({@code e.d.b.b.e}). */
  record Sample(Point point, Point previous, double animTime, double transitionTime, int transitionTicks, boolean resetting, String easing, double arg) {
    /** {@code e.d.b.b.a(point, sample, time, resetting)}: another point under this sample's clock. */
    Sample with(Point p, double time, boolean reset) {
      return new Sample(p == null ? point : p, null, animTime, time, transitionTicks, reset, easing, arg);
    }
  }

  private enum Run { STOP, CONTINUE }

  /** Lunar's GeckoLib 5 controller ({@code e.d.b.a}) with its cosmetic state handler ({@code g.b.b} or {@code g.b.f}). */
  final class Runner {
    final Controller controller;
    List<Entry> animation;
    Point current, previous;
    Stages stages;
    /** The controller's time in its stages; -1 and -2 mark a finished run forwards and backwards. */
    double time = -1;
    double lastUpdate;
    Run run = Run.STOP;
    int ticks;
    String easing;
    double arg = Double.NaN;

    Runner(Controller controller) {
      this.controller = controller;
      ticks = controller.single != null ? controller.defaultTicks : 0;
    }

    private void play(List<Entry> next) {
      if (next == null || next.isEmpty()) return;
      if (next.equals(animation) && run != Run.STOP) return;
      animation = next;
      previous = time > 0.0 ? current : null;
      current = null;
    }

    /** The state handler: the first state whose condition is exactly 1 plays; none stops. */
    private Run handle(Molang.Context context) {
      if (controller.single != null) {
        play(controller.single);
        return Run.CONTINUE;
      }
      easing = null;
      arg = Double.NaN;
      ticks = 0;
      for (State state : controller.states) {
        if (state.condition.evaluate(context) != 1.0) continue;
        if (stages != null && time >= 0.0 && stages.at(time).transition) easing = state.easing;
        ticks = state.transition == null ? controller.defaultTicks : ceil(state.transition.evaluate(context));
        if (!Double.isNaN(state.arg)) arg = state.arg;
        play(state.entries);
        return Run.CONTINUE;
      }
      return Run.STOP;
    }

    /** Lunar's tick ({@code b}): the time advances, the handler picks, the stages start or move on. */
    Sample tick(double now, boolean firstUpdate, Molang.Context context, Map<String, Double> stored) {
      boolean wasStopped = run == Run.STOP;
      List<Entry> before = animation;
      double old = time;
      double delta = (advanceTo(now, lastUpdate) - lastUpdate) / 20.0;
      if (stages != null) time = time < 0.0 ? time : Math.max(0, Math.min(time + delta, stages.end()));
      lastUpdate = now;
      run = handle(context);
      if (run != Run.STOP) {
        if (current == null || !Objects.equals(before, animation)) start(firstUpdate, context, stored);
        else if (time >= 0.0 || delta < 0.0 == (time == -2.0)) advance(old, delta, context, stored);
      } else if (!wasStopped) {
        if (time >= 0.0) time = stages == null ? -1.0 : stages.done();
      } else if (current != null && stages != null && (time >= 0.0 || delta < 0.0 == (time == -2.0))) advance(old, delta, context, stored);
      if (current == null || stages == null || time < 0.0) return null;
      if (run == Run.STOP && stages.transitionTicks() == 0) return null;
      if (GekAnimation.bones(current.clip).isEmpty() && (previous == null || GekAnimation.bones(previous.clip).isEmpty())) return null;
      return new Sample(current, previous, current.time, stages.transitionTime(time), stages.transitionTicks(), stages.resetting(time), easing, arg);
    }

    /** {@code e(now, last)}: forwards only; a step back of up to a tick keeps the whole ticks. */
    private double advanceTo(double now, double last) {
      if (now > last) return now;
      if (now < last - 1.0) return last;
      return (double) (int) last + (now - (double) (int) now);
    }

    private void start(boolean firstUpdate, Molang.Context context, Map<String, Double> stored) {
      if (animation == null) return;
      stages = build(animation, ticks);
      if (stages == null) return;
      double t = 0.0, from = 0.0;
      // A manager's first update starts past the leading transition.
      if (firstUpdate) t = from = Math.max(stages.clipStage(0.0).start, t);
      time = t;
      current = stages.point(time, current, easing);
      instructions(stages.stages, from, time, true, context, stored);
    }

    private void advance(double old, double delta, Molang.Context context, Map<String, Double> stored) {
      if (delta == 0.0 || current == null || stages == null) return;
      boolean back = delta < 0.0;
      if (time < 0.0 && back == (time == -2.0)) time = back ? stages.end() : 0.0;
      Stage was = stages.clipStage(old), now = stages.clipStage(time);
      if (previous != null && was != now) previous = null;
      if (was != now || time >= now.end) {
        double reached = time;
        if (!back && run != Run.STOP && keepPlaying(current, was)) {
          // The clip's instructions up to its end, then (looping) from its start to where the clock wrapped.
          if (old < was.end) instructions(time >= was.end ? stages.stages : new Stage[] {was}, old, time >= was.end ? time : was.end, false, context, stored);
          current = stages.point(time, current, easing);
          previous = null;
          if (time >= was.start && time < Math.min(reached, was.end)) instructions(stages.stages, was.start, time, true, context, stored);
          return;
        }
        if (old < now.end && time < stages.done()) previous = old < time ? current : stages.point(now.end, null, easing);
      }
      instructions(stages.stages, old, time, false, context, stored);
      current = stages.point(time, current, easing);
      if (delta > 0.0 ? time >= stages.end() : time == 0.0) time = back ? -1.0 : -2.0;
    }

    /**
     * Lunar's instruction dispatch ({@code e.d.b.b.c.a(stages, ..., from, to, inclusive, ...)}): the timeline entries of
     * every clip stage between {@code from} and {@code to}, an entry exactly at the lower bound only when
     * {@code inclusive} or running backwards, one at the upper bound only forwards; run in time order (reversed
     * backwards), each in a fresh frame ({@code e.a(store)}: its own temps, {@code query.anim_time} 0) whose variable
     * writes go to {@code stored}.
     */
    private void instructions(Stage[] list, double from, double to, boolean inclusive, Molang.Context context, Map<String, Double> stored) {
      boolean forward = to >= from;
      double lo = Math.min(from, to), hi = Math.max(from, to);
      List<GekAnimation.Instruction> out = new ArrayList<>();
      for (Stage stage : list) {
        if (stage.start > hi) break;
        if (!(stage.end >= lo) || stage.transition || stage.clip.timeline.isEmpty()) continue;
        for (GekAnimation.Instruction i : stage.clip.timeline) {
          double at = stage.start + i.time();
          if (i.time() > stage.clip.length || at > hi || at == hi && !forward) break;
          if (!(at > lo) && (at != lo || !inclusive && forward)) continue;
          out.add(i);
        }
      }
      if (!forward) Collections.reverse(out);
      for (GekAnimation.Instruction i : out) i.expression().evaluate(instructionFrame(context, stored));
    }

    /** The point's loop type ({@code shouldKeepPlaying}), DEFAULT deferring to the clip's own. */
    private boolean keepPlaying(Point point, Stage stage) {
      Loop loop = point.loop == Loop.DEFAULT ? (point.clip.loop ? Loop.LOOP : point.clip.hold ? Loop.HOLD : Loop.PLAY_ONCE) : point.loop;
      switch (loop) {
        case LOOP -> {
          time = stage.start + (time - stage.end);
          return true;
        }
        case HOLD -> {
          time = stage.end;
          return true;
        }
        default -> {
          return false;
        }
      }
    }

    /** The stages ({@code e.d.b.b.c.a}): each clip with a transition before it, and one after the last. */
    private Stages build(List<Entry> entries, int ticks) {
      List<Stage> out = new ArrayList<>();
      double length = (float) ticks / 20.0F, at = 0.0;
      GekAnimation.Clip last = null;
      for (Entry e : entries) {
        GekAnimation.Clip clip = animations.clips.get(e.clip());
        if (clip == null) continue;
        if (length > 0.0) {
          out.add(new Stage(at, at + length, true, clip, null));
          at += length;
        }
        out.add(new Stage(at, at + clip.length, false, clip, e.loop()));
        at += clip.length;
        last = clip;
      }
      if (out.isEmpty()) return null;
      if (length > 0.0) out.add(new Stage(at, at + length, true, last, null));
      return new Stages(out.toArray(new Stage[0]));
    }
  }

  /**
   * Lunar's fresh instruction frame over the cosmetic's variables ({@code stored}, then {@code context}): temps of its
   * own, {@code query.anim_time} 0, and variable writes into {@code stored} alone.
   */
  private static Molang.Context instructionFrame(Molang.Context context, Map<String, Double> stored) {
    Map<String, Double> temps = new HashMap<>();
    return new Molang.Context() {
      public double get(String n) {
        String c = Molang.canonical(n);
        if (c.equals("query.anim_time")) return 0;
        if (c.startsWith("temp.")) return temps.getOrDefault(c, Double.NaN);
        Double v = stored.get(c);
        return v != null ? v : context.get(n);
      }

      public void set(String n, double v) {
        String c = Molang.canonical(n);
        if (c.startsWith("temp.")) temps.put(c, v);
        else stored.put(c, v);
      }

      public double random() {
        return context.random();
      }
    };
  }

  /** A bone's pose as the applier builds it ({@code e.d.b.b.d}), and which channels a controller has set. */
  static final class Pose {
    final double[][] channels = {{0, 0, 0}, {0, 0, 0}, {1, 1, 1}};
    final boolean[] set = new boolean[3];

    GekAnimation.Transform transform() {
      return new GekAnimation.Transform(channels[0].clone(), channels[1].clone(), channels[2].clone());
    }
  }

  /** Lunar's order of channels: scale, rotation, position (the mod's indices 2, 1, 0). */
  private static final int[] ORDER = {2, 1, 0};

  /** Lunar's applier ({@code e.d.b.b.a(e, f.a)}) for one controller's sample. */
  private void apply(Sample s, Map<String, Pose> poses, Molang.Context context) {
    Point point = s.point;
    boolean resetting = s.resetting;
    Point previous = resetting ? null : s.previous;
    boolean transition = s.transitionTime >= 0.0;
    Set<String> seen = transition ? new HashSet<>() : null;
    Sample source = transition ? s.with(previous, -1.0, false) : null;
    Sample old = transition && previous != null ? s.with(previous, s.transitionTime, true) : null;
    for (String bone : GekAnimation.bones(point.clip)) {
      Pose pose = poses.computeIfAbsent(bone, b -> new Pose());
      boolean inPrevious = false;
      if (seen != null) {
        seen.add(bone);
        inPrevious = previous != null && GekAnimation.bones(previous.clip).contains(bone);
      }
      for (int channel : ORDER) {
        boolean here = GekAnimation.keyed(point.clip, bone, channel);
        boolean there = inPrevious && GekAnimation.keyed(previous.clip, bone, channel);
        if (!here && !there || resetting && pose.set[channel]) continue;
        if (here) pose.channels[channel] = value(s, source, point, there ? previous : null, bone, channel, pose.channels[channel], context);
        else pose.channels[channel] = value(old, source, previous, null, bone, channel, pose.channels[channel], context);
        if (!resetting) pose.set[channel] = true;
      }
    }
    if (previous != null && seen != null)
      for (String bone : GekAnimation.bones(previous.clip)) {
        if (seen.contains(bone)) continue;
        Pose pose = poses.computeIfAbsent(bone, b -> new Pose());
        for (int channel : ORDER) {
          if (!GekAnimation.keyed(previous.clip, bone, channel)) continue;
          pose.channels[channel] = value(old, source, previous, null, bone, channel, pose.channels[channel], context);
          pose.set[channel] = true;
        }
      }
  }

  /**
   * A channel's value ({@code e.d.b.b.a(...)}): in a transition, from the source (the previous clip where it was, else
   * what the bone holds) to the clip's first frame, or from the clip's end to rest while resetting; otherwise the clip.
   */
  private double[] value(Sample s, Sample source, Point point, Point from, String bone, int channel, double[] current, Molang.Context context) {
    double[] out = new double[3];
    for (int axis = 0; axis < 3; axis++) out[axis] = value(s, source, point, from, bone, channel, axis, current[axis], context);
    return out;
  }

  /** One axis, in Lunar's order of evaluation: the source, then the target. */
  private double value(Sample s, Sample source, Point point, Point from, String bone, int channel, int axis, double current, Molang.Context context) {
    if (s.transitionTime < 0.0) return GekAnimation.axis(point.clip, bone, channel, axis, point.time, s.animTime, context, s.easing, s.arg);
    double progress = s.transitionTicks == 0 ? 1.0 : Math.min(1.0, s.transitionTime / ((double) s.transitionTicks / 20.0));
    double start, target;
    String easing;
    double arg;
    if (s.resetting) {
      start = wrap(GekAnimation.axis(point.clip, bone, channel, axis, point.time, s.animTime, context, s.easing, s.arg), channel, axis);
      target = channel == 2 ? 1 : 0;
      easing = s.easing == null ? "linear" : s.easing;
      arg = s.arg;
    } else {
      start = wrap(from == null ? current : GekAnimation.axis(from.clip, bone, channel, axis, from.time, s.animTime, context, from.easing, s.arg), channel, axis);
      target = GekAnimation.axis(point.clip, bone, channel, axis, point.time, s.animTime, context, null, Double.NaN);
      easing = s.easing != null ? s.easing : GekAnimation.firstEasing(point.clip, bone, channel);
      arg = !Double.isNaN(s.arg) ? s.arg : GekAnimation.firstArg(point.clip, bone, channel);
    }
    double t = easing.equalsIgnoreCase("linear") ? progress : GekAnimation.ease(easing, progress, arg);
    return start + (target - start) * t;
  }

  /**
   * A transition source's rotation wrapped as Lunar wraps it: to [-180, 180) in its own space, where X and Y are
   * negated, so those two land in (-180, 180] here.
   */
  private static double wrap(double v, int channel, int axis) {
    if (channel != 1) return v;
    // Lunar's round trip: radians times 57.2957763671875 (just under 180/pi), wrapped, times 0.01745329238474369. An
    // exact multiple of 180 therefore stays on its own side.
    double sign = axis < 2 ? -1 : 1, radian = Math.PI / 180;
    return sign * wrapDegrees(sign * v * radian * 57.2957763671875) * 0.01745329238474369 / radian;
  }

  /**
   * One controller's playing clip, as Lunar's GeckoLib 5 controller ({@code e.d.b.a}, stages from {@code e.d.b.b.c},
   * poses from {@code e.d.b.b}) plays it. Starting a clip adds a leading transition of the state's ticks: each channel
   * goes from the source pose (the previous clip frozen where it was, rotations wrapped to ±180°) to the clip's first
   * frame, eased with the state's easing and the first keyframe's argument; the clip's clock starts after it. A
   * play-once clip that ends, or a controller whose states all stop matching, jumps to the clip's last frame and eases
   * from there to rest over a trailing transition of the same length (linear when stopped), then rests.
   */
  private final class Layer {
    private String clip, easing = "linear";
    /** When the clip (with its leading transition) started; NaN while nothing plays. */
    private double started = Double.NaN;
    /** When a stop sent the clip into its trailing transition; NaN unless stopped. */
    private double stopped = Double.NaN;
    private double length;
    private Map<String, GekAnimation.Transform> from = Collections.emptyMap();

    Map<String, GekAnimation.Transform> play(String clip, double seconds, int ticks, String easing, Molang.Context context) {
      return play(clip, seconds, ticks, easing, context, false);
    }

    /**
     * {@code first}: the cosmetic's first update, where GeckoLib starts a clip past its leading transition (its manager
     * has no previous update time, {@code e.d.a.b.a.vC} NaN); the trailing transition keeps its length.
     */
    Map<String, GekAnimation.Transform> play(String clip, double seconds, int ticks, String easing, Molang.Context context, boolean first) {
      if (Double.isNaN(started) || !Double.isNaN(stopped) || !Objects.equals(clip, this.clip)) {
        from = wrapped(source(seconds, context));
        length = ticks / 20.0;
        this.clip = clip; this.easing = easing; started = first ? seconds - length : seconds; stopped = Double.NaN;
      }
      return pose(seconds, context);
    }

    /** Lunar's STOP: into the trailing transition (linear), or straight to rest without one. */
    void stop(double seconds) {
      if (Double.isNaN(started) || !Double.isNaN(stopped)) return;
      stopped = seconds;
      easing = "linear";
    }

    private Map<String, GekAnimation.Transform> pose(double seconds, Molang.Context context) {
      if (Double.isNaN(started)) return Collections.emptyMap();
      GekAnimation.Clip c = animations.clips.get(clip);
      if (c == null) return Collections.emptyMap();
      double elapsed = seconds - started;
      if (!Double.isNaN(stopped)) return trailing(c, seconds - stopped, context);
      if (elapsed < length) {
        double t = elapsed / length;
        Map<String, GekAnimation.Transform> target = animations.sample(clip, 0, context), result = new LinkedHashMap<>();
        Set<String> names = new LinkedHashSet<>(from.keySet()); names.addAll(target.keySet());
        for (String name : names) {
          GekAnimation.Transform a = from.getOrDefault(name, GekAnimation.Transform.identity()), b = target.getOrDefault(name, GekAnimation.Transform.identity());
          result.put(name, new GekAnimation.Transform(
              lerp(a.position, b.position, GekAnimation.ease(easing, t, animations.firstArg(clip, name, 0))),
              lerp(a.rotation, b.rotation, GekAnimation.ease(easing, t, animations.firstArg(clip, name, 1))),
              lerp(a.scale, b.scale, GekAnimation.ease(easing, t, animations.firstArg(clip, name, 2)))));
        }
        return result;
      }
      double time = elapsed - length;
      if (!c.loop && !c.hold && c.length > 0 && time >= c.length) return trailing(c, time - c.length, context);
      return animations.sample(clip, time, context);
    }

    /** {@code time} seconds into the trailing transition: from the clip's last frame to rest. */
    private Map<String, GekAnimation.Transform> trailing(GekAnimation.Clip c, double time, Molang.Context context) {
      if (length == 0 || time >= length) return Collections.emptyMap();
      return blend(wrapped(animations.sampleEnd(clip, context)), Collections.emptyMap(), GekAnimation.ease(easing, time / length, Double.NaN));
    }

    /**
     * Lunar's transition source: the previous clip where it is now (its first frame during the leading transition,
     * its last frame during the trailing one), or rest when nothing plays or the trailing transition is over.
     */
    private Map<String, GekAnimation.Transform> source(double seconds, Molang.Context context) {
      if (Double.isNaN(started)) return Collections.emptyMap();
      GekAnimation.Clip c = animations.clips.get(clip);
      if (c == null) return Collections.emptyMap();
      double time = seconds - started - length;
      boolean ended = !c.loop && !c.hold && c.length > 0 && time >= c.length;
      if (!Double.isNaN(stopped) || ended) {
        double into = !Double.isNaN(stopped) ? seconds - stopped : time - c.length;
        return length == 0 || into >= length ? Collections.emptyMap() : animations.sampleEnd(clip, context);
      }
      return animations.sample(clip, Math.max(0, time), context);
    }
  }

  private static double[] lerp(double[] a, double[] b, double t) {
    return new double[] {a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t};
  }

  /** A pose with its rotations wrapped to [-180, 180) degrees, as Lunar wraps a transition's source. */
  private static Map<String, GekAnimation.Transform> wrapped(Map<String, GekAnimation.Transform> pose) {
    Map<String, GekAnimation.Transform> result = new LinkedHashMap<>();
    for (Map.Entry<String, GekAnimation.Transform> bone : pose.entrySet()) {
      GekAnimation.Transform t = bone.getValue();
      double[] r = {wrapDegrees(t.rotation[0]), wrapDegrees(t.rotation[1]), wrapDegrees(t.rotation[2])};
      result.put(bone.getKey(), new GekAnimation.Transform(t.position, r, t.scale));
    }
    return result;
  }

  static double wrapDegrees(double degrees) {
    double d = degrees % 360;
    if (d >= 180) d -= 360;
    if (d < -180) d += 360;
    return d;
  }

  /**
   * The last two tick poses, blended by the partial tick. The blended map and its transforms are built once per tick
   * ({@link #blend}'s keys and order) and refilled in place each frame with the same arithmetic ({@link #mix}). Callers
   * may put entries into the returned map for the frame (suit bones, {@code AnimatedLayer.bipedPose}).
   */
  static final class TickBlend {
    private int tick = Integer.MIN_VALUE;
    private Map<String, GekAnimation.Transform> previous, current, blended;
    /**
     * Per blended entry, in order: the two transforms it mixes and the one it writes; {@code moving} lists the entries
     * whose two transforms differ. An entry whose two are bit for bit the same blends to the same value at any fraction
     * ({@code a + (a - a) * t}), so the value written at the tick stands.
     */
    private GekAnimation.Transform[] from, to, out;
    private int[] moving;

    Map<String, GekAnimation.Transform> pose(double time, java.util.function.Supplier<Map<String, GekAnimation.Transform>> sample) {
      int now = (int) Math.floor(time);
      if (current == null || now != tick) {
        Map<String, GekAnimation.Transform> next = sample.get();
        previous = current == null ? next : current;
        current = next;
        tick = now;
        blended = blend(previous, current, 0);
        int n = blended.size(), k = 0;
        from = new GekAnimation.Transform[n]; to = new GekAnimation.Transform[n]; out = new GekAnimation.Transform[n];
        int[] changing = new int[n];
        int m = 0;
        for (Map.Entry<String, GekAnimation.Transform> e : blended.entrySet()) {
          from[k] = previous.getOrDefault(e.getKey(), REST);
          to[k] = current.getOrDefault(e.getKey(), REST);
          out[k] = e.getValue();
          if (!same(from[k], to[k])) changing[m++] = k;
          k++;
        }
        moving = java.util.Arrays.copyOf(changing, m);
      }
      double t = time - now;
      for (int k : moving) mix(from[k], to[k], t, out[k]);
      return blended;
    }
  }

  /** Each bone of either pose (from's first, in order), from {@code from} to {@code to} by {@code t}; a missing bone is at rest. */
  static Map<String, GekAnimation.Transform> blend(Map<String, GekAnimation.Transform> from,
      Map<String, GekAnimation.Transform> to, double t) {
    Map<String, GekAnimation.Transform> result = new LinkedHashMap<>(Math.max(16, (from.size() + to.size()) * 4 / 3));
    for (Map.Entry<String, GekAnimation.Transform> e : from.entrySet())
      result.put(e.getKey(), mix(e.getValue(), to.getOrDefault(e.getKey(), REST), t));
    for (Map.Entry<String, GekAnimation.Transform> e : to.entrySet())
      if (!from.containsKey(e.getKey())) result.put(e.getKey(), mix(REST, e.getValue(), t));
    return result;
  }

  /** A bone at rest (read only). */
  private static final GekAnimation.Transform REST = GekAnimation.Transform.identity();

  private static GekAnimation.Transform mix(GekAnimation.Transform a, GekAnimation.Transform b, double t) {
    GekAnimation.Transform m = new GekAnimation.Transform(new double[3], new double[3], new double[3]);
    mix(a, b, t, m);
    return m;
  }

  /** Whether two transforms are bit for bit the same. */
  private static boolean same(GekAnimation.Transform a, GekAnimation.Transform b) {
    return java.util.Arrays.equals(a.position, b.position) && java.util.Arrays.equals(a.rotation, b.rotation)
        && java.util.Arrays.equals(a.scale, b.scale);
  }

  /** {@code a} to {@code b} by {@code t}, into {@code m}'s arrays. */
  private static void mix(GekAnimation.Transform a, GekAnimation.Transform b, double t, GekAnimation.Transform m) {
    for (int i = 0; i < 3; i++) {
      m.position[i] = a.position[i] + (b.position[i] - a.position[i]) * t;
      m.rotation[i] = a.rotation[i] + (b.rotation[i] - a.rotation[i]) * t;
      m.scale[i] = a.scale[i] + (b.scale[i] - a.scale[i]) * t;
    }
  }

  static GekAnimation.Transform add(GekAnimation.Transform a, GekAnimation.Transform b) {
    double[] p = new double[3], r = new double[3], s = new double[3];
    for (int i = 0; i < 3; i++) { p[i] = a.position[i] + b.position[i]; r[i] = a.rotation[i] + b.rotation[i]; s[i] = a.scale[i] * b.scale[i]; }
    return new GekAnimation.Transform(p, r, s);
  }

  static String text(JsonObject json, String key, String fallback) {
    return json.has(key) && !json.get(key).isJsonNull() ? json.get(key).getAsString() : fallback;
  }
}
