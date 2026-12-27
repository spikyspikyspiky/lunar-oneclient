package lunarviewer;

import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * The Molang environment both sides see: every query, variable, context and temp value preset to the same number,
 * Lunar's through its query table ({@code e.d.g.c$a}), the mod's through a {@link Molang.Context}.
 */
final class DiffEnv {
  /** Representative values for queries that matter; anything else gets {@link #value}'s hash-derived number. */
  static final Map<String, Double> FIXED = Map.ofEntries(
      Map.entry("query.life_time", 3.7), Map.entry("query.ground_speed", 0.23), Map.entry("query.is_on_ground", 1.0),
      Map.entry("query.head_x_rotation", 12.5), Map.entry("query.head_y_rotation", -21.0),
      Map.entry("query.body_y_rotation", 33.0), Map.entry("query.is_crouching", 0.0), Map.entry("query.is_moving", 1.0),
      Map.entry("query.partial_ticks", 0.37), Map.entry("query.is_in_gui", 0.0), Map.entry("query.is_first_person", 0.0),
      Map.entry("query.y_velocity", -0.08), Map.entry("query.is_sprinting", 0.0), Map.entry("query.is_swimming", 0.0),
      Map.entry("query.tick", 74.0), Map.entry("query.is_in_water", 0.0), Map.entry("query.camera_yaw", 41.0),
      Map.entry("query.camera_pitch", 7.0), Map.entry("query.is_on_fire", 0.0), Map.entry("query.is_riding_boat", 0.0),
      Map.entry("query.is_flying", 0.0), Map.entry("query.is_elytra_flying", 0.0), Map.entry("query.is_slim_model", 0.0),
      Map.entry("query.absolute_speed", 0.25), Map.entry("query.x_velocity", 0.1), Map.entry("query.z_velocity", 0.15),
      Map.entry("math.pi", Math.PI));

  /** The value of {@code name} (canonical, lower case) in this environment. */
  static double value(String name) {
    String n = Molang.canonical(name);
    Double fixed = FIXED.get(n), intrinsic = INTRINSIC.get(n);
    if (intrinsic != null) return intrinsic;
    if (fixed != null) return fixed;
    int h = n.hashCode() * 0x9E3779B1;
    if (n.contains(".is_") || n.contains(".has_") || n.startsWith("query.can_")) return (h >>> 31);
    return ((h >>> 4) % 5000) / 1000.0 - 1.5;
  }

  /** Lunar's own value of a variable (a constant such as {@code c.tmul}), once a table has met it; else null. */
  static Double intrinsic(String canonical) {
    return INTRINSIC.get(canonical);
  }

  /** Variables Lunar gives a value of its own (constants such as {@code c.tmul}), learned as they're met. */
  private static final Map<String, Double> INTRINSIC = new HashMap<>();

  private final Method variable, setQuery, raw;
  private final Constructor<?> tableNew, stateNew;
  private final Class<?> owner, listType;
  private final Method count;

  DiffEnv(DiffLunar l, DiffAssets assets) throws Exception {
    Class<?> registry = l.type("e.d.d.c.e"), table = l.type("e.d.g.c$a");
    owner = l.type("e.d.g.c");
    listType = l.type("it.unimi.dsi.fastutil.objects.ReferenceArrayList");
    count = DiffLunar.method(registry, "AA");
    variable = DiffLunar.method(registry, "dT", String.class);
    setQuery = DiffLunar.method(table, "setQueryValue", l.type("e.d.d.c.e.n"), double.class);
    tableNew = DiffLunar.constructor(table, owner, double[].class);
    Class<?> state = l.type("e.d.b.b.e"), instance = l.type("e.d.b.b.a");
    raw = DiffLunar.method(l.type("e.d.d.c.e.n"), "getRaw", state);
    stateNew = DiffLunar.constructor(state, instance, instance, double.class, double.class, int.class, boolean.class,
        boolean.class, l.type("e.d.b.a.b"), l.type("e.d.d.c.a.b").arrayType(), owner, table);
  }

  /**
   * A Lunar query owner ({@code e.d.g.c}) made without its constructor (which reaches the running client), with
   * empty persistent values.
   */
  Object owner() {
    Object store = DiffLunar.allocate(owner);
    int size = size();
    double[] values = new double[size], seen = new double[size];
    Arrays.fill(values, Double.NaN);
    Arrays.fill(seen, Double.NaN);
    DiffLunar.set(store, "ahn", values);
    DiffLunar.set(store, "aho", seen);
    DiffLunar.set(store, "ahm", size);
    DiffLunar.set(store, "ahj", DiffLunar.create(DiffLunar.constructor(listType, int.class), 2));
    return store;
  }

  /** Room for every variable Lunar's registry holds now, and more registered later. */
  private int size() {
    return Math.max(4096, (int) DiffLunar.call(count, null) + 4096);
  }

  private static final java.util.regex.Pattern NAMES = java.util.regex.Pattern.compile("(?i)[a-z_]+(\\.\\w+)+");

  /** Lunar variables for every name an expression spells (not followed by a call), so unreported ones are set too. */
  List<Object> spelled(String expression) {
    List<Object> out = new ArrayList<>();
    var m = NAMES.matcher(expression);
    while (m.find()) {
      int after = m.end();
      while (after < expression.length() && Character.isWhitespace(expression.charAt(after))) after++;
      if (after < expression.length() && expression.charAt(after) == '(') continue;
      // Never register math.* as variables: once Lunar's registry holds math.pi, its parser reads it as a variable
      // (NaN) rather than the constant, for every expression compiled after.
      if (Molang.canonical(m.group()).startsWith("math.")) continue;
      out.add(DiffLunar.call(variable, null, m.group().toLowerCase(Locale.ROOT)));
    }
    return out;
  }

  /** A Lunar query table with each of {@code used} (Lunar variables, {@code e.d.d.c.e.n}) set to its value. */
  Object table(Object owner, Collection<?> used) {
    double[] values = new double[((double[]) DiffLunar.get(owner, "ahn")).length];
    Arrays.fill(values, Double.NaN);
    Object q = DiffLunar.create(tableNew, owner, values);
    for (Map.Entry<String, Double> e : FIXED.entrySet())
      if (!e.getKey().startsWith("math.")) DiffLunar.call(setQuery, q, DiffLunar.call(variable, null, e.getKey()), e.getValue());
    Object blankOwner = owner();
    double[] blank = new double[((double[]) DiffLunar.get(blankOwner, "ahn")).length];
    Arrays.fill(blank, Double.NaN);
    Object blankState = DiffLunar.create(stateNew, null, null, 0.0, -1.0, 0, false, false, null, null, blankOwner,
        DiffLunar.create(tableNew, blankOwner, blank));
    for (Object v : used) {
      String name = (String) DiffLunar.call(DiffLunar.method(v.getClass(), "name"), v);
      if (name.startsWith("math.")) continue;
      double own = (double) DiffLunar.call(raw, v, blankState);
      if (!Double.isNaN(own)) {
        INTRINSIC.put(Molang.canonical(name), own);
        continue;
      }
      DiffLunar.call(setQuery, q, v, value(name));
    }
    return q;
  }

  /** The mod's context: the same values, assignments kept, a fixed random sequence. */
  Molang.Context context() {
    Map<String, Double> set = new HashMap<>();
    Random random = new Random(7);
    Molang.Context base = new Molang.Context() {
      public double get(String name) {
        String n = Molang.canonical(name);
        Double v = set.get(n);
        return v != null ? v : value(n);
      }

      public void set(String name, double value) {
        set.put(Molang.canonical(name), value);
      }

      public double random() {
        return DiffHooks.streaming() ? DiffHooks.next() : random.nextDouble();
      }
    };
    return base;
  }
}
