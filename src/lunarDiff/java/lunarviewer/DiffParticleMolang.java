package lunarviewer;

import java.lang.reflect.*;
import java.util.*;

/**
 * Molang, particle engine: every expression in Lunar's emote particle schemes compiled by its snowstorm-style parser
 * ({@code y.b.b.rK}) and by {@link Molang#compileParticle}, with the same variable values.
 */
final class DiffParticleMolang {
  static final String NAME = "Molang (particle engine)";
  private static final java.util.regex.Pattern NAMES = java.util.regex.Pattern.compile("(?i)[a-z_]+(\\.\\w+)+");
  private final Class<?> parserType;
  private final Method parse, set, get;
  private final Set<String> seen = new HashSet<>();

  DiffParticleMolang(DiffLunar l) {
    parserType = l.type("y.b.b");
    parse = DiffLunar.method(parserType, "rK", String.class);
    set = DiffLunar.method(parserType, "g", String.class, double.class);
    get = DiffLunar.method(l.type("y.b.a.b"), "get");
  }

  boolean compare(String asset, String expression, DiffReport report) {
    if (!seen.add(expression) || DiffMolang.unseeded(expression) || expression.contains("random")) return false;
    Object parser = DiffLunar.create(DiffLunar.constructor(parserType));
    Object compiled;
    try {
      compiled = DiffLunar.call(parse, parser, expression);
    } catch (RuntimeException e) {
      try {
        Molang.compileParticle(expression);
        report.differ(NAME, "Lunar can't compile what the mod compiles", asset, expression.length(), "`" + expression + "`: " + e);
      } catch (RuntimeException alsoMod) {
        // Both reject it.
      }
      return false;
    }
    Molang.Expression mod;
    try {
      mod = Molang.compileParticle(expression);
    } catch (RuntimeException e) {
      report.differ(NAME, "mod can't compile what Lunar compiles", asset, expression.length(), "`" + expression + "`: " + e);
      return false;
    }
    Map<String, Double> given = new HashMap<>();
    var m = NAMES.matcher(expression.toLowerCase(Locale.ROOT));
    while (m.find()) {
      int after = m.end();
      if (after < expression.length() && expression.charAt(after) == '(') continue;
      String name = m.group();
      double v = DiffEnv.value(name);
      // The particle engine keeps names as written; the mod's port stores aliases under their own key.
      given.put(Molang.canonical(name).equals(name) ? name : "particle-name:" + name, v);
      DiffLunar.call(set, parser, name, v);
    }
    double lv = (double) DiffLunar.call(get, compiled);
    Map<String, Double> assigned = new HashMap<>();
    Molang.Context ctx = new Molang.Context() {
      public double get(String name) {
        Double v = assigned.containsKey(name) ? assigned.get(name) : given.get(name);
        return v != null ? v : Double.NaN;
      }

      public void set(String name, double value) {
        assigned.put(name, value);
      }
    };
    double mv = mod.evaluate(ctx);
    if (lv != mv && !(Math.abs(lv - mv) <= 1e-6 * Math.max(1, Math.abs(lv))) && !(Double.isNaN(lv) && Double.isNaN(mv)))
      report.differ(NAME, asset.equals("(synthetic)") ? "synthetic `" + expression + "`" : "value: " + DiffMolang.functions(expression), asset, expression.length(),
          "`" + expression + "`: Lunar " + lv + ", mod " + mv);
    return true;
  }
}
