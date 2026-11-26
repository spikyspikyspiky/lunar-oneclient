package lunarviewer;

import java.util.*;

/**
 * Compiled scalar Molang. Angles in math functions are degrees; unknown symbols remain diagnosable.
 */
public final class Molang {
  public interface Context {
    /** Return NaN for an absent value so the ?? operator can distinguish it from zero. */
    double get(String name);

    void set(String name, double value);

    /** Extension point for Lunar-specific functions and query functions. */
    double call(String name, double[] arguments);

    default double random() {
      return java.util.concurrent.ThreadLocalRandom.current().nextDouble();
    }
  }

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

    public double call(String name, double[] args) {
      missing.add(name + "()");
      return 0;
    }
  }

  public interface Expression {
    double evaluate(Context context);
  }

  private interface Node {
    double eval(Context context);
  }

  private static final class Variable implements Node {
    final String name;

    Variable(String name) {
      this.name = canonical(name);
    }

    public double eval(Context context) {
      return name.equals("math.pi") ? Math.PI : context.get(name);
    }
  }

  private static final class Return extends RuntimeException {
    final double value;

    Return(double v) {
      super(null, null, false, false);
      value = v;
    }
  }

  private Molang() {}

  public static String canonical(String n) {
    n = n.toLowerCase(Locale.ROOT);
    if (n.startsWith("q.")) return "query." + n.substring(2);
    if (n.startsWith("v.")) return "variable." + n.substring(2);
    if (n.startsWith("c.")) return "context." + n.substring(2);
    if (n.startsWith("t.")) return "temp." + n.substring(2);
    return n;
  }

  private static double value(double x) {
    return Double.isFinite(x) ? x : 0;
  }

  private static boolean truth(double x) {
    return value(x) != 0;
  }

  public static Expression compile(String source) {
    if (source == null || source.length() > 65536)
      throw new IllegalArgumentException("Invalid Molang source length");
    Parser parser = new Parser(source);
    Node root = parser.sequence("");
    parser.expect("");
    return context -> {
      try {
        return value(root.eval(context));
      } catch (Return r) {
        return value(r.value);
      }
    };
  }

  private static final class Parser {
    final String source;
    int offset;
    String token;
    double numeric;
    int depth;

    Parser(String source) {
      this.source = source;
      next();
    }

    void next() {
      while (offset < source.length() && Character.isWhitespace(source.charAt(offset))) offset++;
      if (offset == source.length()) {
        token = "";
        return;
      }
      int start = offset;
      char c = source.charAt(offset++);
      if (Character.isDigit(c)
          || c == '.' && offset < source.length() && Character.isDigit(source.charAt(offset))) {
        while (offset < source.length()
            && (Character.isDigit(source.charAt(offset)) || source.charAt(offset) == '.')) offset++;
        if (offset < source.length()
            && (source.charAt(offset) == 'e' || source.charAt(offset) == 'E')) {
          offset++;
          if (offset < source.length()
              && (source.charAt(offset) == '+' || source.charAt(offset) == '-')) offset++;
          while (offset < source.length() && Character.isDigit(source.charAt(offset))) offset++;
        }
        numeric = Double.parseDouble(source.substring(start, offset));
        token = "#";
        return;
      }
      if (Character.isLetter(c) || c == '_') {
        while (offset < source.length()
            && (Character.isLetterOrDigit(source.charAt(offset))
                || source.charAt(offset) == '_'
                || source.charAt(offset) == '.')) offset++;
        token = source.substring(start, offset).toLowerCase(Locale.ROOT);
        return;
      }
      token = String.valueOf(c);
      if (offset < source.length()) {
        String pair = token + source.charAt(offset);
        if (Arrays.asList("&&", "||", "==", "!=", "<=", ">=", "??", "+=", "-=", "*=", "/=")
            .contains(pair)) {
          token = pair;
          offset++;
        }
      }
    }

    boolean take(String s) {
      if (!token.equals(s)) return false;
      next();
      return true;
    }

    void expect(String s) {
      if (!take(s))
        throw new IllegalArgumentException("Expected '" + s + "' at " + offset + " in Molang");
    }

    Node sequence(String end) {
      List<Node> list = new ArrayList<>();
      while (!token.equals(end) && !token.isEmpty()) {
        if (take(";")) continue;
        if (take("if")) {
          list.add(conditional());
          take(";");
          continue;
        }
        if (take("return")) {
          Node n = expression(0);
          list.add(
              c -> {
                throw new Return(n.eval(c));
              });
        } else list.add(expression(0));
        if (!take(";") && !token.equals(end) && !token.isEmpty())
          throw new IllegalArgumentException("Unexpected Molang token " + token + " at " + offset);
      }
      return c -> {
        double result = 0;
        for (Node n : list) result = n.eval(c);
        return result;
      };
    }

    Node conditional() {
      expect("(");
      Node condition = expression(0);
      expect(")");
      Node yes = block(), no = c -> 0;
      if (take("else")) no = take("if") ? conditional() : block();
      Node other = no;
      return c -> truth(condition.eval(c)) ? yes.eval(c) : other.eval(c);
    }

    Node block() {
      if (take("{")) {
        Node n = sequence("}");
        expect("}");
        return n;
      }
      Node n = expression(0);
      take(";");
      return n;
    }

    Node expression(int min) {
      if (++depth > 128) throw new IllegalArgumentException("Molang nesting limit");
      Node left = prefix();
      while (true) {
        String op = token;
        int p = precedence(op);
        if (p < min) break;
        next();
        if (op.equals("?")) {
          Node yes = expression(0);
          Node no = take(":") ? expression(0) : c -> 0;
          Node condition = left;
          left = c -> truth(condition.eval(c)) ? yes.eval(c) : no.eval(c);
          continue;
        }
        boolean assignment =
            op.equals("=")
                || op.equals("+=")
                || op.equals("-=")
                || op.equals("*=")
                || op.equals("/=");
        Node right = expression(p + (assignment || op.equals("??") ? 0 : 1)), a = left;
        if (assignment) {
          if (!(a instanceof Variable))
            throw new IllegalArgumentException("Assignment target must be a variable");
          String name = ((Variable) a).name;
          left =
              c -> {
                double r = value(right.eval(c));
                if (!op.equals("=")) r = binary(op.substring(0, 1), value(a.eval(c)), r);
                c.set(name, r);
                return r;
              };
        } else if (op.equals("&&")) left = c -> truth(a.eval(c)) && truth(right.eval(c)) ? 1 : 0;
        else if (op.equals("||")) left = c -> truth(a.eval(c)) || truth(right.eval(c)) ? 1 : 0;
        else if (op.equals("??"))
          left =
              c -> {
                double v = a.eval(c);
                return Double.isNaN(v) ? right.eval(c) : v;
              };
        else left = c -> binary(op, value(a.eval(c)), value(right.eval(c)));
      }
      depth--;
      return left;
    }

    Node prefix() {
      if (take("+")) {
        Node n = expression(9);
        return c -> value(n.eval(c));
      }
      if (take("-")) {
        Node n = expression(9);
        return c -> -value(n.eval(c));
      }
      if (take("!")) {
        Node n = expression(9);
        return c -> truth(n.eval(c)) ? 0 : 1;
      }
      if (take("(")) {
        Node n = expression(0);
        expect(")");
        return n;
      }
      if (take("{")) {
        Node n = sequence("}");
        expect("}");
        return n;
      }
      if (token.equals("#")) {
        double n = numeric;
        next();
        return c -> n;
      }
      if (token.equals("true") || token.equals("false")) {
        boolean b = token.equals("true");
        next();
        return c -> b ? 1 : 0;
      }
      if (token.isEmpty() || !Character.isLetter(token.charAt(0)) && token.charAt(0) != '_')
        throw new IllegalArgumentException("Expected expression at " + offset);
      String name = canonical(token);
      next();
      if (!take("(")) return new Variable(name);
      List<Node> args = new ArrayList<>();
      if (!take(")")) {
        do {
          args.add(expression(0));
        } while (take(","));
        expect(")");
      }
      return c -> {
        double[] v = new double[args.size()];
        for (int i = 0; i < v.length; i++) v[i] = value(args.get(i).eval(c));
        return function(name, v, c);
      };
    }

    int precedence(String s) {
      switch (s) {
        case "=":
        case "+=":
        case "-=":
        case "*=":
        case "/=":
          return 0;
        case "?":
          return 1;
        case "??":
          return 2;
        case "||":
          return 3;
        case "&&":
          return 4;
        case "==":
        case "!=":
          return 5;
        case "<":
        case ">":
        case "<=":
        case ">=":
          return 6;
        case "+":
        case "-":
          return 7;
        case "*":
        case "/":
        case "%":
          return 8;
        default:
          return -1;
      }
    }
  }

  private static double binary(String op, double a, double b) {
    switch (op) {
      case "+":
        return a + b;
      case "-":
        return a - b;
      case "*":
        return a * b;
      case "/":
        return b == 0 ? 0 : a / b;
      case "%":
        return b == 0 ? 0 : a % b;
      case "<":
        return a < b ? 1 : 0;
      case ">":
        return a > b ? 1 : 0;
      case "<=":
        return a <= b ? 1 : 0;
      case ">=":
        return a >= b ? 1 : 0;
      case "==":
        return a == b ? 1 : 0;
      case "!=":
        return a != b ? 1 : 0;
      default:
        throw new IllegalArgumentException(op);
    }
  }

  private static double arg(double[] a, int i) {
    return i < a.length ? a[i] : 0;
  }

  private static double function(String name, double[] a, Context context) {
    double x = arg(a, 0), y = arg(a, 1), z = arg(a, 2);
    switch (name) {
      case "math.sin":
        return Math.sin(Math.toRadians(x));
      case "math.cos":
        return Math.cos(Math.toRadians(x));
      case "math.tan":
        return Math.tan(Math.toRadians(x));
      case "math.asin":
        return Math.toDegrees(Math.asin(x));
      case "math.acos":
        return Math.toDegrees(Math.acos(x));
      case "math.atan":
        return Math.toDegrees(Math.atan(x));
      case "math.atan2":
        return Math.toDegrees(Math.atan2(x, y));
      case "math.abs":
        return Math.abs(x);
      case "math.floor":
        return Math.floor(x);
      case "math.ceil":
        return Math.ceil(x);
      case "math.round":
        return Math.floor(x + 0.5);
      case "math.trunc":
        return x < 0 ? Math.ceil(x) : Math.floor(x);
      case "math.sqrt":
        return Math.sqrt(x);
      case "math.exp":
        return Math.exp(x);
      case "math.ln":
        return Math.log(x);
      case "math.pow":
        return Math.pow(x, y);
      case "math.mod":
        return y == 0 ? 0 : x % y;
      case "math.min":
        for (double v : a) x = Math.min(x, v);
        return x;
      case "math.max":
        for (double v : a) x = Math.max(x, v);
        return x;
      case "math.clamp":
        return Math.max(y, Math.min(z, x));
      case "math.lerp":
        return x + (y - x) * z;
      case "math.lerprotate":
        return x + (((y - x) % 360 + 540) % 360 - 180) * z;
      case "math.hermite_blend":
        return x * x * (3 - 2 * x);
      case "math.sign":
        return Math.signum(x);
      case "math.pi":
        return Math.PI;
      case "math.random":
        return x + (y - x) * context.random();
      case "math.random_integer":
        return Math.floor(
            Math.ceil(Math.min(x, y))
                + context.random() * (Math.floor(Math.max(x, y)) - Math.ceil(Math.min(x, y)) + 1));
      default:
        return context.call(name, a);
    }
  }
}
