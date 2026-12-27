package lunarviewer;

import java.lang.reflect.*;
import java.util.*;

/**
 * Cosmetic context variables: Lunar's native {@code c.*} functions ({@code e.d.d.c.b}, run through its registry
 * {@code e.d.d.c.e.a(actor, variables, store)} once per frame as its animation processor does) against
 * {@link CosmeticContext}, over a scripted 200-tick motion (walking, running, jumping, turning, crouching, flying,
 * swimming and diving) at three frames per tick.
 */
final class DiffContext {
  static final String NAME = "Cosmetic context variables (c.*, per frame)";

  private final DiffLunar l;
  private final DiffEnv env;

  DiffContext(DiffLunar l, DiffEnv env) {
    this.l = l;
    this.env = env;
  }

  /** The scripted queries at frame {@code k}. */
  static Map<String, Double> queries(int k) {
    Map<String, Double> q = new LinkedHashMap<>();
    double speed = Math.max(0, 4 * Math.sin(k / 40.0));
    q.put("ground_speed", speed);
    q.put("local_x_velocity", .5 * Math.cos(k / 17.0));
    q.put("local_y_velocity", k % 60 < 5 ? 4.0 : -.1);
    q.put("local_z_velocity", 3 * Math.sin(k / 40.0));
    q.put("x_velocity", speed * Math.cos(k / 50.0));
    q.put("y_velocity", k % 60 < 5 ? 4.0 : -.1);
    q.put("z_velocity", speed * Math.sin(k / 50.0));
    q.put("distance_from_surface", k >= 200 && k < 300 ? (k - 200) / 20.0 : 0);
    q.put("entity_y_rotation", 30 * Math.sin(k / 50.0) + k * .5);
    q.put("head_x_rotation", 20 * Math.sin(k / 23.0));
    q.put("head_y_rotation", 40 * Math.sin(k / 31.0));
    q.put("is_crouching", (k / 90) % 2 == 1 ? 1.0 : 0);
    q.put("is_flying", k >= 300 && k < 360 ? 1.0 : 0);
    q.put("is_swimming", k >= 400 && k < 450 ? 1.0 : 0);
    q.put("is_in_water", k >= 380 && k < 470 ? 1.0 : 0);
    q.put("is_running", speed > 3 ? 1.0 : 0);
    return q;
  }

  int compare(DiffReport report) {
    l.type("e.d.d.c.c"); // its static initialiser registers the functions, queries and c.* natives
    Class<?> registry = l.type("e.d.d.c.e"), store = l.type("e.d.g.c"), var = l.type("e.d.d.c.e.n");
    Method variable = DiffLunar.method(registry, "dT", String.class),
        constant = DiffLunar.method(registry, "c", String.class, java.util.function.ToDoubleFunction.class),
        compute = DiffLunar.method(registry, "a", l.type("e.d.d.c.e$a"), Set.class, store),
        read = DiffLunar.method(store, "c", var), write = DiffLunar.method(store, "setQueryValue", var, double.class);
    Class<?> state = l.type("e.d.g.d"), companion = l.type("e.d.g.a.a"), vec = l.type("com.moonsworth.lunar.c.C.H");
    Constructor<?> stateNew = DiffLunar.constructor(state, l.type("com.moonsworth.lunar.c.f.g.a"), l.type("e.f.b"),
        l.type("e.e.a"), l.type("v.b.c.b"), double.class, float.class, vec, l.type("com.moonsworth.lunar.c.C.I"),
        l.type("com.moonsworth.lunar.c.f.c.c"), boolean.class, boolean.class, companion);
    Constructor<?> actorNew = l.type("e.d.d.c.e$a").getDeclaredConstructors()[0];
    actorNew.setAccessible(true);
    Object origin = DiffLunar.call(DiffLunar.method(vec, "nh"), null);
    Object lunarStore = env.owner();
    // Lunar picks the store through the companion state (e.d.g.d.Cw); one made without its constructor carries it.
    Object holder = DiffLunar.allocate(companion);
    DiffLunar.set(holder, "ahU", lunarStore);
    Set<Object> names = new LinkedHashSet<>();
    for (String n : CosmeticContext.NAMES) names.add(DiffLunar.call(variable, null, "c." + n));
    Map<String, Double> modStore = new HashMap<>();
    CosmeticContext mod = new CosmeticContext(modStore);
    int samples = 0;
    double first = 100;
    try {
      for (int k = 0; k < 600; k++) {
        double age = first + k / 3.0, life = (age - first) / 20, previous = k == 0 ? Double.NaN : (age - 1 / 3.0 - first) / 20;
        Map<String, Double> q = queries(k);
        q.put("life_time", life);
        for (Map.Entry<String, Double> e : q.entrySet()) {
          double value = e.getValue();
          DiffLunar.call(constant, null, "query." + e.getKey(), (java.util.function.ToDoubleFunction<Object>) actor -> value);
          modStore.put("query." + e.getKey(), e.getValue());
        }
        // An expression writing c.tick_step_value (as lunar.set_tick_step_value does) before the frame.
        DiffLunar.call(write, lunarStore, DiffLunar.call(variable, null, "c.tick_step_value"), (double) (k % 7));
        modStore.put("context.tick_step_value", (double) (k % 7));
        Object st = DiffLunar.create(stateNew, null, null, null, null, age, 0f, origin, null, null, false, false, holder);
        Object actor = DiffLunar.create(actorNew, null, st, life * 20, previous * 20, 0f, null, null, origin);
        DiffLunar.call(compute, null, actor, names, lunarStore);
        mod.frame(age, life, previous);
        samples++;
        for (String n : CosmeticContext.NAMES) {
          if (n.startsWith("tick_random")) continue; // random draws
          if (n.equals("tmul") || n.equals("ftmul")) continue; // Lunar's constants, read through the variable, not the store
          double lv = (double) DiffLunar.call(read, lunarStore, DiffLunar.call(variable, null, "c." + n));
          Double mv = modStore.get("context." + n);
          double m = mv == null ? Double.NaN : mv;
          if (!(Double.isNaN(lv) && Double.isNaN(m)) && !(Math.abs(lv - m) <= 1e-9 * Math.max(1, Math.abs(lv)))) {
            report.differ(NAME, "c." + n, "(scripted motion)", 0, "frame " + k + ": Lunar " + lv + ", mod " + m);
            break;
          }
        }
      }
    } finally {
      // Lunar's query registry is global; nothing else in this run reads these queries after this.
    }
    report.covered(NAME, samples);
    return samples;
  }
}
