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

  GekModel model(Molang.Context context) {
    for (Map.Entry<Molang.Expression, GekModel> variant : variants.entrySet())
      if (variant.getKey().evaluate(context) != 0) return variant.getValue();
    return model;
  }

  static final class State {
    final String clip, easing;
    final Molang.Expression condition, transition, weight;
    State(JsonObject json, String defaultTicks) {
      clip = text(json, "anim", "main");
      easing = text(json, "transition_easing", "linear");
      condition = Molang.compile(text(json, "plays_when", "1"));
      transition = Molang.compile(text(json, "transition_ticks", defaultTicks));
      weight = Molang.compile(text(json, "weight", "1"));
    }
  }

  static final class Controller {
    final List<State> states = new ArrayList<>();
    Controller(JsonObject json) {
      String ticks = text(json, "default_transition_ticks", text(json, "transition_ticks", "0"));
      for (JsonElement state : json.getAsJsonArray("states")) states.add(new State(state.getAsJsonObject(), ticks));
    }
  }

  AnimatedCosmetic(JsonObject definition, GekModel model, GekAnimation animations) {
    this.definition = definition; this.model = model; this.animations = animations;
    attachment = text(definition, "attached_bone", "NONE");
    JsonObject machine = definition.has("state_machine") ? definition.getAsJsonObject("state_machine") : new JsonObject();
    if (machine.has("controllers")) {
      for (JsonElement c : machine.getAsJsonArray("controllers")) controllers.add(new Controller(c.getAsJsonObject()));
    } else {
      JsonObject c = new JsonObject(); JsonArray states = new JsonArray();
      if (definition.has("default_anim") && definition.get("default_anim").isJsonObject()) {
        for (Map.Entry<String, JsonElement> entry : definition.getAsJsonObject("default_anim").entrySet()) {
          JsonObject state = new JsonObject(); state.addProperty("anim", entry.getKey()); state.add("plays_when", entry.getValue()); states.add(state);
        }
      } else {
        JsonObject state = new JsonObject();
        state.addProperty("anim", text(machine, "anim", animations.clips.isEmpty() ? "" : animations.clips.keySet().iterator().next()));
        states.add(state);
      }
      c.add("states", states); c.addProperty("default_transition_ticks", text(machine, "transition_tick_length", "0"));
      controllers.add(new Controller(c));
    }
  }

  final class Playback {
    final List<Track> tracks = new ArrayList<>();
    private String override;
    private double overrideStart;
    Playback() { for (Controller c : controllers) tracks.add(new Track(c)); }
    Map<String, GekAnimation.Transform> sample(double seconds, Molang.Context context) {
      Map<String, GekAnimation.Transform> result = new LinkedHashMap<>();
      for (Track track : tracks) {
        for (Map.Entry<String, GekAnimation.Transform> bone : track.sample(seconds, context).entrySet())
          result.merge(bone.getKey(), bone.getValue(), AnimatedCosmetic::add);
      }
      return result;
    }
    Map<String, GekAnimation.Transform> sample(String clip, double seconds, Molang.Context context) {
      if (clip == null || !animations.clips.containsKey(clip)) { override = null; return sample(seconds, context); }
      if (!clip.equals(override)) { override = clip; overrideStart = seconds; }
      return animations.sample(clip, seconds - overrideStart, context);
    }
  }

  private final class Track {
    final Controller controller;
    State state;
    double started, transition;
    Map<String, GekAnimation.Transform> last = Collections.emptyMap(), previous = Collections.emptyMap();
    Track(Controller controller) { this.controller = controller; }
    Map<String, GekAnimation.Transform> sample(double seconds, Molang.Context context) {
      State selected = null;
      for (State candidate : controller.states) if (candidate.condition.evaluate(context) != 0) { selected = candidate; break; }
      if (selected != state) {
        previous = last; state = selected; started = seconds;
        transition = state == null ? 0 : Math.max(0, state.transition.evaluate(context)) / 20;
      }
      Map<String, GekAnimation.Transform> target = Collections.emptyMap();
      if (state != null && animations.clips.containsKey(state.clip)) {
        target = animations.sample(state.clip, seconds - started, context);
        double weight = state.weight.evaluate(context);
        if (weight != 1) target = blend(Collections.emptyMap(), target, weight);
      }
      double t = transition <= 0 ? 1 : Math.min(1, Math.max(0, (seconds - started) / transition));
      if (t < 1 && state != null) t = GekAnimation.ease(state.easing, t, Double.NaN);
      last = t >= 1 ? target : blend(previous, target, t);
      return last;
    }
  }

  static Map<String, GekAnimation.Transform> blend(Map<String, GekAnimation.Transform> from,
      Map<String, GekAnimation.Transform> to, double t) {
    Map<String, GekAnimation.Transform> result = new LinkedHashMap<>();
    Set<String> names = new LinkedHashSet<>(from.keySet()); names.addAll(to.keySet());
    for (String name : names) {
      GekAnimation.Transform a = from.getOrDefault(name, GekAnimation.Transform.identity()), b = to.getOrDefault(name, GekAnimation.Transform.identity());
      double[] p = new double[3], r = new double[3], s = new double[3];
      for (int i = 0; i < 3; i++) { p[i] = a.position[i] + (b.position[i] - a.position[i]) * t; r[i] = a.rotation[i] + (b.rotation[i] - a.rotation[i]) * t; s[i] = a.scale[i] + (b.scale[i] - a.scale[i]) * t; }
      result.put(name, new GekAnimation.Transform(p, r, s));
    }
    return result;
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
