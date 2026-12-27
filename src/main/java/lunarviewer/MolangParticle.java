package lunarviewer;

import java.util.*;

/**
 * Lunar's emote particle Molang: McHorse's mclib {@code MathBuilder} ({@code y.a.a.d}) under its snowstorm parser
 * ({@code y.b.b}), ported as they work:
 *
 * <ul>
 *   <li>Precedence: {@code + -} 1, {@code * / %} 2, {@code ^} 3, and every comparison and logical operator 5, so they
 *       bind tighter than arithmetic ({@code a / b < c} is {@code a / (b < c)}). A leading {@code -} joins its number.
 *   <li>{@code x / 0} is {@code x}; {@code ==} and truth allow 1e-5; {@code && ||} test {@code != 0}.
 *   <li>Statements split on every {@code ;}; {@code name = ...} assigns; the last statement's value is the result.
 *   <li>Only the {@code math.*} functions it registers exist (trigonometry in degrees); an unknown one, too few
 *       arguments or a malformed expression fails the parse. Names are as written, lower-cased: {@code v.x} is not
 *       {@code variable.x}; an unknown name reads 0.
 * </ul>
 */
final class MolangParticle {
  private MolangParticle() {}

  private interface Node {
    double get(Molang.Context c);
  }

  private static final double EPSILON = 1.0E-5;

  private static boolean isTrue(double d) {
    return !(Math.abs(d) < EPSILON);
  }

  private enum Op {
    ADD("+", 1), SUB("-", 1), MUL("*", 2), DIV("/", 2), MOD("%", 2), POW("^", 3), AND("&&", 5), OR("||", 5),
    LESS("<", 5), LESS_EQUAL("<=", 5), GREATER_EQUAL(">=", 5), GREATER(">", 5), EQUALS("==", 5), NOT_EQUALS("!=", 5);

    final String sign;
    final int precedence;

    Op(String sign, int precedence) {
      this.sign = sign;
      this.precedence = precedence;
    }

    double apply(double a, double b) {
      return switch (this) {
        case ADD -> a + b;
        case SUB -> a - b;
        case MUL -> a * b;
        case DIV -> a / (b == 0 ? 1 : b);
        case MOD -> a % b;
        case POW -> Math.pow(a, b);
        case AND -> a != 0 && b != 0 ? 1 : 0;
        case OR -> a != 0 || b != 0 ? 1 : 0;
        case LESS -> a < b ? 1 : 0;
        case LESS_EQUAL -> a <= b ? 1 : 0;
        case GREATER_EQUAL -> a >= b ? 1 : 0;
        case GREATER -> a > b ? 1 : 0;
        case EQUALS -> Math.abs(a - b) < EPSILON ? 1 : 0;
        case NOT_EQUALS -> Math.abs(a - b) < EPSILON ? 0 : 1;
      };
    }

    static Op of(String sign) {
      for (Op o : values()) if (o.sign.equals(sign)) return o;
      throw new IllegalArgumentException("There is no such operator '" + sign + "'!");
    }
  }

  private static final Set<String> OPERATORS = new HashSet<>();
  static {
    for (Op o : Op.values()) OPERATORS.add(o.sign);
  }

  /** The functions and the arguments each needs. */
  private static final Map<String, Integer> FUNCTIONS = Map.ofEntries(Map.entry("math.floor", 1),
      Map.entry("math.round", 1), Map.entry("math.ceil", 1), Map.entry("math.trunc", 1), Map.entry("math.clamp", 3),
      Map.entry("math.max", 2), Map.entry("math.min", 2), Map.entry("math.abs", 1), Map.entry("math.cos", 1),
      Map.entry("math.sin", 1), Map.entry("math.exp", 1), Map.entry("math.ln", 1), Map.entry("math.sqrt", 1),
      Map.entry("math.mod", 2), Map.entry("math.pow", 2), Map.entry("math.lerp", 3), Map.entry("math.lerprotate", 3),
      Map.entry("math.random", 0), Map.entry("math.hermite_blend", 1));

  static Molang.Expression compile(String source) {
    List<String> statements = new ArrayList<>();
    for (String s : source.toLowerCase(Locale.ROOT).trim().split(";")) if (!s.trim().isEmpty()) statements.add(s.trim());
    if (statements.isEmpty()) throw new IllegalArgumentException("Molang expression cannot be blank!");
    List<Node> nodes = new ArrayList<>();
    for (String s : statements) nodes.add(statement(s));
    return c -> {
      double v = 0;
      for (Node n : nodes) v = n.get(c);
      return v;
    };
  }

  private static Node statement(String s) {
    if (s.startsWith("return ")) return build(tokenize(characters(s.substring(7))));
    List<Object> list = tokenize(characters(s));
    if (list.size() >= 3 && list.get(0) instanceof String name && isName(name) && "=".equals(list.get(1))) {
      Node value = build(list.subList(2, list.size()));
      return c -> {
        double v = value.get(c);
        c.set(key(name), v);
        return v;
      };
    }
    return build(list);
  }

  /** The context key for a name as written: full prefixes are the variables; aliases are names of their own. */
  static String key(String name) {
    String canonical = Molang.canonical(name);
    return canonical.equals(name) ? name : "particle-name:" + name;
  }

  private static String[] characters(String s) {
    if (!s.matches("^[\\w\\d\\s_+-/*%^&|<>=!?:.,()\"'@~\\[\\]]+$"))
      throw new IllegalArgumentException("Given expression '" + s + "' contains illegal characters!");
    String[] chars = s.split("(?!^)");
    int open = 0, close = 0;
    for (String c : chars) {
      if (c.equals("(")) open++;
      else if (c.equals(")")) close++;
    }
    if (open != close) throw new IllegalArgumentException("Uneven parentheses in '" + s + "'");
    return chars;
  }

  private static boolean isOperator(Object o) {
    return o instanceof String s && isOperatorString(s);
  }

  private static boolean isNumber(String s) {
    return s.matches("^-?\\d+(\\.\\d+)?$");
  }

  private static boolean isName(Object o) {
    return o instanceof String s && !isNumber(s) && !isOperator(s);
  }

  /** mclib's {@code breakdownChars}. */
  private static List<Object> tokenize(String[] chars) {
    List<Object> list = new ArrayList<>();
    String word = "";
    boolean quoted = false;
    for (int i = 0; i < chars.length; i++) {
      String c = chars[i];
      boolean pair = i < chars.length - 1 && isOperatorString(c + chars[i + 1]);
      if (c.equals("\"")) quoted = !quoted;
      if (quoted) {
        word += c;
        continue;
      }
      if (isOperatorString(c) || pair || c.equals(",")) {
        if (c.equals("-")) {
          int size = list.size();
          boolean empty = word.trim().isEmpty();
          if (size == 0 && empty || size > 0 && (isOperator(list.get(size - 1)) || list.get(size - 1).equals(",")) && empty) {
            word += c;
            continue;
          }
        }
        if (!word.isEmpty()) {
          list.add(word);
          word = "";
        }
        if (pair) {
          list.add(c + chars[i + 1]);
          i++;
          continue;
        }
        list.add(c);
        continue;
      }
      if (c.equals("(")) {
        if (!word.isEmpty()) {
          list.add(word);
          word = "";
        }
        int depth = 1;
        for (int j = i + 1; j < chars.length; j++) {
          String d = chars[j];
          if (d.equals("(")) depth++;
          else if (d.equals(")")) depth--;
          if (depth == 0) {
            list.add(tokenize(word.split("(?!^)")));
            i = j;
            word = "";
            break;
          }
          word += d;
        }
        continue;
      }
      word += c;
    }
    if (!word.isEmpty()) list.add(word);
    return trim(list);
  }

  /** mclib's operator test, with snowstorm's {@code =} (y.b.b.eh). */
  private static boolean isOperatorString(String s) {
    return OPERATORS.contains(s) || s.equals("?") || s.equals(":") || s.equals("=");
  }

  @SuppressWarnings("unchecked")
  private static List<Object> trim(List<Object> list) {
    List<Object> out = new ArrayList<>();
    for (Object o : list) {
      if (o instanceof String s) {
        s = s.trim();
        if (!s.isEmpty()) out.add(s);
      } else out.add(trim((List<Object>) o));
    }
    return out;
  }

  /** mclib's {@code parseSymbols}. */
  @SuppressWarnings("unchecked")
  private static Node build(List<Object> list) {
    Node ternary = ternary(list);
    if (ternary != null) return ternary;
    int size = list.size();
    if (size == 1) return atom(list.get(0));
    if (size == 2 && (isName(list.get(0)) || "-".equals(list.get(0))) && list.get(1) instanceof List)
      return function((String) list.get(0), (List<Object>) list.get(1));
    int last = lastOperator(list, size - 1);
    for (int index = last; index != -1; ) {
      int previous = lastOperator(list, index - 1);
      if (previous != -1) {
        Op left = Op.of((String) list.get(previous)), right = Op.of((String) list.get(index));
        if (right.precedence > left.precedence)
          return binary(left, build(list.subList(0, previous)), build(list.subList(previous + 1, size)));
        if (left.precedence > right.precedence) {
          Op tail = Op.of((String) list.get(last));
          if (tail.precedence < left.precedence)
            return binary(tail, build(list.subList(0, last)), build(list.subList(last + 1, size)));
          return binary(right, build(list.subList(0, index)), build(list.subList(index + 1, size)));
        }
      }
      index = previous;
    }
    if (last < 0) throw new IllegalArgumentException("Couldn't parse " + list);
    return binary(Op.of((String) list.get(last)), build(list.subList(0, last)), build(list.subList(last + 1, size)));
  }

  private static Node binary(Op op, Node a, Node b) {
    return c -> op.apply(a.get(c), b.get(c));
  }

  private static int lastOperator(List<Object> list, int from) {
    for (int i = from; i >= 0; i--) {
      Object o = list.get(i);
      if (!isOperator(o)) continue;
      if (o.equals("-")) {
        Object next = i < list.size() - 1 ? list.get(i + 1) : null, before = i > 0 ? list.get(i - 1) : null;
        if (next instanceof List && (isOperator(before) || before == null)) continue;
      }
      return i;
    }
    return -1;
  }

  private static Node ternary(List<Object> list) {
    int question = -1, questions = 0, colon = -1, colons = 0, size = list.size();
    for (int i = 0; i < size; i++) {
      Object o = list.get(i);
      if (!(o instanceof String)) continue;
      if (o.equals("?")) {
        if (question == -1) question = i;
        questions++;
      } else if (o.equals(":")) {
        if (colons + 1 == questions && colon == -1) colon = i;
        colons++;
      }
    }
    if (questions == colons && question > 0 && question + 1 < colon && colon < size - 1) {
      Node condition = build(list.subList(0, question)), yes = build(list.subList(question + 1, colon)),
          no = build(list.subList(colon + 1, size));
      return c -> isTrue(condition.get(c)) ? yes.get(c) : no.get(c);
    }
    return null;
  }

  private static Node not(Node n) {
    return c -> isTrue(n.get(c)) ? 0 : 1;
  }

  private static Node negate(Node n) {
    return c -> -n.get(c);
  }

  @SuppressWarnings("unchecked")
  private static Node function(String name, List<Object> args) {
    if (name.equals("!")) return not(build(args));
    if (name.startsWith("!") && name.length() > 1) return not(function(name.substring(1), args));
    if (name.equals("-")) return negate(build(args));
    if (name.startsWith("-") && name.length() > 1) return negate(function(name.substring(1), args));
    Integer needs = FUNCTIONS.get(name);
    if (needs == null) throw new IllegalArgumentException("Function '" + name + "' couldn't be found!");
    List<Node> values = new ArrayList<>();
    List<Object> current = new ArrayList<>();
    for (Object o : args) {
      if (o.equals(",")) {
        values.add(build(current));
        current = new ArrayList<>();
      } else current.add(o);
    }
    if (!current.isEmpty()) values.add(build(current));
    if (values.size() < needs) throw new IllegalArgumentException("Function '" + name + "' requires " + needs + " arguments");
    Node[] a = values.toArray(new Node[0]);
    Random seeded = new Random();
    return switch (name) {
      case "math.floor" -> c -> Math.floor(a[0].get(c));
      case "math.round" -> c -> Math.round(a[0].get(c));
      case "math.ceil" -> c -> Math.ceil(a[0].get(c));
      case "math.trunc" -> c -> {
        double x = a[0].get(c);
        return x < 0 ? Math.ceil(x) : Math.floor(x);
      };
      case "math.clamp" -> c -> {
        double x = a[0].get(c), lo = a[1].get(c), hi = a[2].get(c);
        return x < lo ? lo : x > hi ? hi : x;
      };
      case "math.max" -> c -> Math.max(a[0].get(c), a[1].get(c));
      case "math.min" -> c -> Math.min(a[0].get(c), a[1].get(c));
      case "math.abs" -> c -> Math.abs(a[0].get(c));
      case "math.cos" -> c -> Math.cos(a[0].get(c) / 180.0 * Math.PI);
      case "math.sin" -> c -> Math.sin(a[0].get(c) / 180.0 * Math.PI);
      case "math.exp" -> c -> Math.exp(a[0].get(c));
      case "math.ln" -> c -> Math.log(a[0].get(c));
      case "math.sqrt" -> c -> Math.sqrt(a[0].get(c));
      case "math.mod" -> c -> a[0].get(c) % a[1].get(c);
      case "math.pow" -> c -> Math.pow(a[0].get(c), a[1].get(c));
      case "math.lerp" -> c -> {
        double x = a[0].get(c);
        return x + (a[1].get(c) - x) * a[2].get(c);
      };
      case "math.lerprotate" -> c -> {
        double from = AnimatedCosmetic.wrapDegrees(a[0].get(c)), to = AnimatedCosmetic.wrapDegrees(a[1].get(c));
        double d = from - to;
        if (d > 180 || d < -180) to = from + Math.copySign(360 - Math.abs(d), d);
        return from + (to - from) * a[2].get(c);
      };
      case "math.random" -> c -> {
        double r;
        if (a.length >= 3) {
          seeded.setSeed((long) a[2].get(c));
          r = seeded.nextDouble();
        } else r = c.random();
        if (a.length >= 2) {
          double x = a[0].get(c), y = a[1].get(c), lo = Math.min(x, y), hi = Math.max(x, y);
          return r * (hi - lo) + lo;
        }
        return a.length >= 1 ? r * a[0].get(c) : r;
      };
      case "math.hermite_blend" -> c -> {
        double x = a[0].get(c);
        return 3 * x * x - 2 * x * x * x;
      };
      default -> throw new IllegalStateException(name);
    };
  }

  @SuppressWarnings("unchecked")
  private static Node atom(Object o) {
    if (o instanceof List) {
      Node inner = build((List<Object>) o);
      return inner;
    }
    String s = (String) o;
    if (s.startsWith("!")) return not(atom(s.substring(1)));
    if (isNumber(s)) {
      double v = Double.parseDouble(s);
      return c -> v;
    }
    if (isName(s)) {
      boolean negative = s.startsWith("-");
      String name = key(negative ? s.substring(1) : s);
      Node read = c -> {
        double v = c.get(name);
        return Double.isNaN(v) ? 0 : v;
      };
      return negative ? negate(read) : read;
    }
    throw new IllegalArgumentException("Given object couldn't be converted to value! " + o);
  }
}
