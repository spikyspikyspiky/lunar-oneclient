package lunarviewer;

import com.google.gson.*;
import java.lang.reflect.*;
import java.util.*;

/**
 * Molang, cosmetic engine: every expression in the catalog's GEK animation and definition files compiled by Lunar
 * ({@code e.d.d.c.c.dV}, with its native {@code lunar.*} helpers) and by {@link Molang#compile} (with the asset
 * helpers the mod binds), evaluated in the same environment ({@link DiffEnv}) at a few animation times.
 */
final class DiffMolang {
  static final String NAME = "Molang (cosmetic engine)";
  private final DiffEnv env;
  private final Object compiler;
  private final Method compile, get, used;
  private final Constructor<?> stateNew;
  private final Map<String, Object[]> seen = new HashMap<>();

  DiffMolang(DiffLunar l, DiffEnv env) {
    this.env = env;
    Class<?> compilerType = l.type("e.d.d.c.c"), value = l.type("e.d.d.c.d"), state = l.type("e.d.b.b.e");
    compiler = DiffLunar.getStatic(compilerType, "Xk");
    compile = DiffLunar.method(compilerType, "dV", String.class);
    get = DiffLunar.method(value, "get", state);
    used = DiffLunar.method(value, "getUsedVariables");
    Class<?> instance = l.type("e.d.b.b.a");
    stateNew = DiffLunar.constructor(state, instance, instance, double.class, double.class, int.class, boolean.class,
        boolean.class, l.type("e.d.b.a.b"), l.type("e.d.d.c.a.b").arrayType(), l.type("e.d.g.c"), l.type("e.d.g.c$a"));
  }

  /** Every Molang string in a cosmetic JSON file: keyframe values, and the state machine's conditions and settings. */
  static void collect(JsonElement e, String key, Set<String> out) {
    if (e == null || e.isJsonNull()) return;
    if (e.isJsonPrimitive()) {
      JsonPrimitive p = e.getAsJsonPrimitive();
      if (p.isString() && looksLikeMolang(key, p.getAsString())) out.add(p.getAsString());
    } else if (e.isJsonArray()) for (JsonElement x : e.getAsJsonArray()) collect(x, key, out);
    else for (Map.Entry<String, JsonElement> x : e.getAsJsonObject().entrySet()) collect(x.getValue(), x.getKey(), out);
  }

  private static boolean looksLikeMolang(String key, String s) {
    if (s.isBlank() || s.contains(":") && !s.contains("?") || s.endsWith(".json") || s.endsWith(".webp")) return false;
    if (Set.of("name", "anim", "type", "attached_bone", "loop", "easing", "lerp_mode", "transition_easing", "effect",
        "locator", "format_version", "identifier", "texture", "model", "animation", "parent", "binding").contains(key))
      return false;
    return s.matches(".*[a-zA-Z_.0-9()].*") && !s.matches("[A-Za-z_ ]+") || s.matches("-?[0-9.]+");
  }

  /** Whether an expression draws random numbers without a seed argument (seeded draws are deterministic). */
  static boolean unseeded(String expression) {
    String e = expression.toLowerCase(Locale.ROOT).replaceAll("\\s", "");
    if (e.contains("speed_vibration") || e.contains("lunar.random_integer") || e.contains("tick_random")) return true;
    for (String f : new String[] {"math.random(", "math.random_integer(", "math.die_roll(", "math.die_roll_integer("}) {
      int seededArgs = f.contains("die_roll") ? 4 : 3;
      for (int i = e.indexOf(f); i >= 0; i = e.indexOf(f, i + 1)) {
        int depth = 0, args = 1;
        for (int j = i + f.length(); j < e.length(); j++) {
          char c = e.charAt(j);
          if (c == '(') depth++;
          else if (c == ')') { if (depth-- == 0) break; }
          else if (c == ',' && depth == 0) args++;
        }
        if (args < seededArgs) return true;
      }
    }
    return false;
  }

  private static final java.util.regex.Pattern CALL = java.util.regex.Pattern.compile("(?i)\\b([a-z_]+\\.[a-z_0-9]+)\\s*\\(");

  /** The functions an expression calls, for grouping differences by cause. */
  static String functions(String expression) {
    TreeSet<String> f = new TreeSet<>();
    var m = CALL.matcher(expression);
    while (m.find()) f.add(Molang.canonical(m.group(1)));
    return f.isEmpty() ? "no calls" : String.join(", ", f);
  }

  /**
   * Synthetic expressions: every function Lunar registers ({@code e.d.d.c.c.Xj}) over a grid of arguments (seeded
   * random draws included, since they are deterministic), and operator and syntax edge cases.
   */
  @SuppressWarnings("unchecked")
  List<String> synthetic(DiffLunar l) {
    List<String> out = new ArrayList<>();
    Map<String, Object> registry = (Map<String, Object>) DiffLunar.getStatic(l.type("e.d.d.c.c"), "Xj");
    double[] grid = {0, 0.5, -0.7, 1, 1.5, 3, 45, -200, 720.3, 0.999};
    for (String f : new TreeSet<>(registry.keySet())) {
      if (!f.startsWith("math.") && !f.startsWith("lunar.")) continue;
      for (int arity = 0; arity <= 4; arity++)
        for (int k = 0; k < (arity == 0 ? 1 : grid.length); k++) {
          StringBuilder call = new StringBuilder(f).append('(');
          for (int a = 0; a < arity; a++) call.append(a == 0 ? "" : ", ").append(grid[(k + a * 3) % grid.length]);
          out.add(call.append(')').toString());
        }
    }
    out.addAll(List.of("1/0", "5%0", "-5 % 3", "0.1+0.2==0.3", "1==1.0000001", "1!=1.0000001", "!0.5", "-2^2", "2^3^2",
        "1?2:3", "0?2:3", "0?2", "1?2", "v.x = 3; v.x += 2; return v.x;", "v.y = 2; v.y *= 4; v.y -= 1; v.y /= 2; return v.y;",
        "q.missing_value ?? 4", "v.never_set ?? 7", "(1 > 0) && (2 > 1)", "0 || 0.0001", "1 < 2 < 3", "true", "false + 1",
        "-(-3)", "!!2", "5 * -2", "3 - -2", "10 % 3", "2 * (3 + 4)", "1e3", ".5", "4.", "1 + 2 * 3 - 4 / 2",
        "return 3; return 4;", "{v.a = 1; v.b = 2;}; return v.a + v.b;", "v.c = 1 > 0 ? 5 : 6; return v.c;",
        "math.min(1, 2, 3)", "math.max(1, 2, 3)", "math.clamp(5, 3, 1)", "math.lerp(0, 10, 1.5)", "math.lerp(0, 10, -1)",
        "math.lerprotate(350, 10, 0.5)", "math.lerprotate(10, 350, 0.25)", "math.lerprotate(0, 720, 0.5)", "math.round(-2.5)",
        "math.round(2.5)", "math.trunc(-2.7)", "math.mod(-7, 3)", "math.ln(-1)", "math.sqrt(-4)", "math.asin(2)",
        "math.acos(-2)", "math.atan2(1, -1)", "math.random(5, 9, 1234)", "math.random(9, 5, 99)", "math.random(4, 0, 7)",
        "math.random_integer(1, 6, 42)", "math.random_integer(6, 1, 7)", "math.random_integer(3, 0, 11)",
        "math.die_roll(3, 1, 2, 5)", "math.die_roll_integer(3, 1, 6, 8)", "math.sin(90)", "math.cos(180)",
        "math.tan(45)", "math.to_rad(180)", "math.to_deg(math.pi)", "math.min_angle(540)", "math.min_angle(-190)",
        "math.hermite_blend(0.3)", "math.sign(-0.0)", "math.abs(-3)", "math.exp(1)", "math.pow(2, 0.5)", "math.pow(-8, 1/3)",
        "math.floor(-1.5)", "math.ceil(-1.5)", "q.life_time * 1500", "math.sin(q.life_time * 1500)",
        "loop(3, {v.i = (v.i ?? 0) + 1;}); return v.i;", "t.a = 2; return t.a * t.a;", "c.k = 3; return c.k;",
        "o.unknown_option", "geo.x", "m.sin(30)", "var.z = 2; return var.z;", "query.anim_time", "q.anim_time * 2",
        "lunar.unknown_fn(2) + 3", "math.unknown(1) + 3", "foo.bar(1) + 3", "lunar.sinw(1) + 2; 5",
        "v.q = math.cos(); return v.q + 1;", "lunar.is_biome_cold()", "q.is_moving_smooth(0.5)",
        // Unseeded draws, on the shared stream.
        "math.random(1, 5)", "math.random()", "math.random(2)", "math.random_integer(0, 1)", "math.random_integer(3)",
        "math.random_integer(-3)", "math.random_integer(0, 1) + math.random_integer(5, 2)", "math.die_roll(3, 1, 6)",
        "math.die_roll_integer(2, 1, 6)", "lunar.random_integer(2, 9)", "lunar.random_integer(9, 2)",
        "lunar.speed_vibration(2)", "math.random_integer(0, 1) ? 180 : 0"));
    return out;
  }

  /** Compares one expression; returns whether it ran. */
  boolean compare(String asset, String expression, DiffReport report) {
    if (seen.containsKey(expression)) return false;
    seen.put(expression, null);
    Object compiled;
    boolean random = unseeded(expression);
    try {
      // Folded constant draws (none should be unseeded, but fold order is no difference): one value on both sides.
      DiffHooks.constant(.75);
      compiled = DiffLunar.call(compile, compiler, expression);
    } catch (RuntimeException e) {
      DiffHooks.stream(-1);
      report.differ(NAME, "Lunar can't compile", asset, expression.length(), "`" + expression + "`: " + e);
      return false;
    }
    Molang.Expression mod;
    try {
      DiffHooks.constant(.75);
      mod = Molang.compile(expression);
    } catch (RuntimeException e) {
      DiffHooks.stream(-1);
      report.differ(NAME, "mod can't compile what Lunar compiles", asset, expression.length(), "`" + expression + "`: " + e);
      return false;
    }
    DiffHooks.stream(-1);
    Set<Object> vars = new HashSet<>((Collection<?>) DiffLunar.call(used, compiled));
    vars.addAll(env.spelled(expression));
    if (random) report.tally(NAME, "expressions with unseeded draws, compared on a shared stream");
    for (double t : new double[] {0, 0.35, 1.7}) {
      long seed = Objects.hash(expression, t) & 0x7fffffffL;
      Object owner = env.owner();
      Object table = env.table(owner, vars);
      Object state = DiffLunar.create(stateNew, null, null, t, -1.0, 0, false, false, null, null, owner, table);
      if (random) DiffHooks.stream(seed);
      double lv = (double) DiffLunar.call(get, compiled, state);
      if (random) DiffHooks.stream(seed);
      Molang.Context base = env.context();
      final double time = t;
      Molang.Context ctx = new Molang.Context() {
        public double get(String n) { return Molang.canonical(n).equals("query.anim_time") ? time : base.get(n); }
        public void set(String n, double v) { base.set(n, v); }
        public double random() { return base.random(); }
      };
      double mv = mod.evaluate(ctx);
      DiffHooks.stream(-1);
      if (lv != mv && !(Math.abs(lv - mv) <= 1e-6 * Math.max(1, Math.abs(lv))) && !(Double.isNaN(lv) && Double.isNaN(mv))) {
        report.differ(NAME, asset.equals("(synthetic)") ? "synthetic `" + expression + "`" : "value: " + functions(expression), asset, expression.length(), "`" + expression + "` at anim_time " + t + ": Lunar " + lv + ", mod " + mv);
        return true;
      }
    }
    return true;
  }
}
