package lunarviewer;

import java.util.*;
import java.util.regex.*;

/** Lunar's asset-defined helpers execute in the same persistent context as a cosmetic. */
final class AnimationPrograms {
  private static final Pattern HEADER = Pattern.compile("(?m)^([a-zA-Z_.]+)\\(([^)]*)\\):\\s*\\|-\\s*\\n");
  final Molang.Expression constants;
  private final Map<String, Function> functions = new HashMap<>();

  private static final class Function {
    final String[] arguments;
    final Molang.Expression body;
    Function(String arguments, String body) {
      this.arguments = arguments.trim().isEmpty() ? new String[0] : arguments.trim().split("\\s*,\\s*");
      this.body = Molang.compile(body);
    }
  }

  AnimationPrograms(String definitions, String constants) {
    this.constants = Molang.compile(constants);
    Matcher matcher = HEADER.matcher(definitions);
    String name = null, arguments = null;
    int start = 0;
    while (matcher.find()) {
      if (name != null) functions.put(name, new Function(arguments, definitions.substring(start, matcher.start())));
      name = matcher.group(1); arguments = matcher.group(2); start = matcher.end();
    }
    if (name != null) functions.put(name, new Function(arguments, definitions.substring(start)));
  }

  Molang.Context bind(Molang.Context values) { return new Scope(values, Collections.emptyMap(), 0); }

  private final class Scope implements Molang.Context {
    private final Molang.Context parent;
    private final Map<String, Double> local;
    private final int depth;
    Scope(Molang.Context parent, Map<String, Double> local, int depth) {
      this.parent = parent; this.local = local; this.depth = depth;
    }
    public double get(String name) { return local.containsKey(name) ? local.get(name) : parent.get(name); }
    public void set(String name, double value) { parent.set(name, value); }
    public double random() { return parent.random(); }
    public double call(String name, double[] arguments) {
      Function function = functions.get(name);
      if (function == null) return parent.call(name, arguments);
      if (depth >= 32) throw new IllegalArgumentException("Recursive cosmetic function");
      Map<String, Double> args = new HashMap<>();
      for (int i = 0; i < function.arguments.length; i++)
        args.put(function.arguments[i], i < arguments.length ? arguments[i] : 0);
      return function.body.evaluate(new Scope(this, args, depth + 1));
    }
  }
}
