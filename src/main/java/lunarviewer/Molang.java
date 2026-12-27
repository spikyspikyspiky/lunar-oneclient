package lunarviewer;

import java.util.*;

/**
 * Scalar Molang. Lunar runs two engines, ported as they work: its own for cosmetics ({@code e.d.d.c}:
 * {@link #compile}, see {@link MolangCosmetic}) and McHorse's mclib for emote particles ({@code y.a.a}/{@code y.b.b}:
 * {@link #compileParticle}, see {@link MolangParticle}). Both read and write a {@link Context}.
 */
public final class Molang {
  private Molang() {}

  /** Where unseeded draws come from (as Lunar, {@code ThreadLocalRandom}); {@code lunarDiff} swaps in a shared stream. */
  static java.util.random.RandomGenerator unseeded = java.util.concurrent.ThreadLocalRandom.current();

  public interface Context {
    /** Return NaN for an absent value so the ?? operator can distinguish it from zero. */
    double get(String name);

    void set(String name, double value);

    default double random() {
      return unseeded.nextDouble();
    }
  }

  /** A context over a map of canonical names; absent names read NaN and are listed in {@link #missing}. */
  public static class MapContext implements Context {
    public final Map<String, Double> values = new HashMap<>();
    public final Set<String> missing = new LinkedHashSet<>();

    public double get(String name) {
      String key = canonical(name);
      Double value = values.get(key);
      if (value == null) {
        missing.add(key);
        return Double.NaN;
      }
      return value;
    }

    public void set(String name, double value) {
      values.put(canonical(name), value);
    }
  }

  public interface Expression {
    double evaluate(Context context);
  }

  /** Lunar's reference prefixes ({@code e.d.d.c.f}), each full name first, then its aliases. */
  private static final String[][] PREFIXES = {{"query.", "q."}, {"math.", "m."}, {"variable.", "v.", "var."},
      {"context.", "c."}, {"temp.", "t."}, {"option.", "o."}, {"geometry.", "geo."}, {"material.", "mat."},
      {"texture.", "tex."}};

  /** {@link #canonical} by name: the same few hundred names (literals and compiled variables) come by every tick. */
  private static final Map<String, String> CANONICAL = new java.util.concurrent.ConcurrentHashMap<>();

  /** A name in lower case with its alias prefix spelled out ({@code q.x} is {@code query.x}), as Lunar normalises it. */
  public static String canonical(String n) {
    String known = CANONICAL.get(n);
    if (known != null) return known;
    String c = spelledOut(n);
    // Names built at run time (option queries, companion states) mustn't grow the table without end.
    if (CANONICAL.size() < 16384) CANONICAL.put(n, c);
    return c;
  }

  private static String spelledOut(String n) {
    n = n.toLowerCase(Locale.ROOT);
    for (String[] prefix : PREFIXES)
      for (int i = 0; i < prefix.length; i++)
        if (n.startsWith(prefix[i]) && n.length() > prefix[i].length())
          return i == 0 ? n : prefix[0] + n.substring(prefix[i].length());
    return n;
  }

  /** A cosmetic expression (GEK animations, controllers, companions); never throws, as Lunar's compiler. */
  public static Expression compile(String source) {
    return MolangCosmetic.compile(source);
  }

  /** An emote particle expression; throws on a malformed one, as Lunar's particle parser does. */
  public static Expression compileParticle(String source) {
    if (source == null || source.length() > 65536) throw new IllegalArgumentException("Invalid Molang source length");
    return MolangParticle.compile(source);
  }

  /** Lunar's {@code e.d.h.e.lerpYaw}: both angles wrapped, the short way round, t clamped. */
  static double lerpYaw(double from, double to, double t) {
    from = AnimatedCosmetic.wrapDegrees(from);
    to = AnimatedCosmetic.wrapDegrees(to);
    double d = from - to;
    if (d > 180 || d < -180) to = from + Math.copySign(360 - Math.abs(d), d);
    return MolangFunctions.lerp(from, to, t);
  }
}
