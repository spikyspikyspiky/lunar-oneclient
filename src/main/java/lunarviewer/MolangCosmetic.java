package lunarviewer;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Lunar's cosmetic Molang compiler ({@code e.d.d.c.c}), ported for GEK animations, controllers and companions. It
 * works as Lunar's does, not as the Molang spec says:
 *
 * <ul>
 *   <li>Whitespace is removed and the text lower-cased first; statements split on top-level {@code ;}.
 *   <li>A statement list without {@code return} is worth 0, as is an assignment.
 *   <li>A {@code -} at the start or after an operator belongs to the next atom ({@code -2^2} is 4), and {@code !} to the
 *       atom it prefixes.
 *   <li>The first top-level {@code ?} splits a ternary before anything else, then {@code ??}, then the binary operators
 *       by precedence ({@code ||}/{@code |} 2, {@code &&}/{@code &} 3, {@code == !=} 4, comparisons 5, {@code + -} 6,
 *       {@code * / %} 7, {@code ^} 8 and right-associative).
 *   <li>Anything that fails to compile is worth 0 where it stands (a bad call, an unknown name); a {@code break} or
 *       {@code continue} outside a loop makes the whole expression 0.
 *   <li>Division and {@code %} by zero give 0; truth is {@code != 0}; unset variables read as 0, except on the left of
 *       {@code ??}.
 * </ul>
 */
final class MolangCosmetic {
  private MolangCosmetic() {}

  /** Lunar's allowed characters ({@code WZ}; its {@code +-/} is a range, so {@code ,} {@code -} {@code .} too). */
  private static final Pattern ALLOWED = Pattern.compile("^[\\w\\s_+-/*%^&|<>=!?:;.,(){}]+$");
  private static final Pattern NUMBER = Pattern.compile("^-?(\\d+(\\.\\d+)?|\\.\\d+)$");
  private static final Pattern NAME = Pattern.compile("^[a-z_]+(\\.\\w+)+$");
  private static final Map<String, Integer> PRECEDENCE = Map.ofEntries(Map.entry("=", 1), Map.entry("||", 2),
      Map.entry("|", 2), Map.entry("&&", 3), Map.entry("&", 3), Map.entry("==", 4), Map.entry("!=", 4),
      Map.entry("<", 5), Map.entry("<=", 5), Map.entry(">", 5), Map.entry(">=", 5), Map.entry("+", 6),
      Map.entry("-", 6), Map.entry("*", 7), Map.entry("/", 7), Map.entry("%", 7), Map.entry("^", 8));
  private static final String OPERATOR_CHARS = "=|&!<>+-*/%^?:,";

  /** A compile error; Lunar logs it and uses 0 for the part that failed. */
  private static final class Invalid extends RuntimeException {
    Invalid(String message) {
      super(message, null, false, false);
    }
  }

  private static final class Flow extends RuntimeException {
    final double value;
    final int kind; // 0 return, 1 break, 2 continue

    Flow(int kind, double value) {
      super(null, null, false, false);
      this.kind = kind;
      this.value = value;
    }
  }

  private static final Flow BREAK = new Flow(1, 0), CONTINUE = new Flow(2, 0);

  /** A compiled node. {@code kind} marks the nodes Lunar's checks and rules single out. */
  private interface Node {
    double get(Molang.Context c);
  }

  private record Constant(double value) implements Node {
    public double get(Molang.Context c) { return value; }
  }

  private static final Node ZERO = new Constant(0);

  private record Variable(String name) implements Node {
    public double get(Molang.Context c) {
      double v = raw(c);
      return Double.isNaN(v) ? 0 : v;
    }

    double raw(Molang.Context c) {
      return name.equals("math.pi") ? Math.PI : c.get(name);
    }
  }

  private record Sequence(List<Node> nodes) implements Node {
    public double get(Molang.Context c) {
      for (Node n : nodes) n.get(c);
      return 0;
    }
  }

  private record Loop(Node count, Node body) implements Node {
    public double get(Molang.Context c) {
      int n = Math.min(Math.max((int) count.get(c), 0), 1024);
      for (int i = 0; i < n; i++)
        try {
          body.get(c);
        } catch (Flow f) {
          if (f.kind == 1) break;
          if (f.kind == 0) throw f;
        }
      return 0;
    }
  }

  private record Jump(Flow flow) implements Node {
    public double get(Molang.Context c) { throw flow; }
  }

  private record Return(Node value) implements Node {
    public double get(Molang.Context c) { throw new Flow(0, value.get(c)); }
  }

  /** Compiled expressions by source, shared as Lunar's compiler shares them (its folded random draws too). */
  private static final Map<String, Molang.Expression> COMPILED = new java.util.concurrent.ConcurrentHashMap<>();

  /** Compiles {@code source}; never throws (what fails is 0, as in Lunar). */
  static Molang.Expression compile(String source) {
    return source == null ? c -> 0 : COMPILED.computeIfAbsent(source, MolangCosmetic::uncached);
  }

  private static Molang.Expression uncached(String source) {
    Node root = expression(source);
    return c -> {
      try {
        return root.get(c);
      } catch (Flow f) {
        return f.kind == 0 ? f.value : 0;
      }
    };
  }

  private static Node expression(String source) {
    if (source == null || source.isBlank()) return ZERO;
    if (!ALLOWED.matcher(source).matches()) return ZERO;
    String s = source.replaceAll("\\s", "").toLowerCase(Locale.ROOT);
    try {
      List<Node> list = new ArrayList<>();
      for (String part : split(s)) {
        if (part.isBlank()) continue;
        if (part.startsWith("return")) {
          Node value = statement(part.substring(6));
          list.add(list.isEmpty() ? value : new Return(value));
          break;
        }
        list.add(statement(part));
      }
      if (list.isEmpty()) return ZERO;
      Node root = list.size() == 1 ? list.get(0) : new Sequence(list);
      validate(root, false, true);
      return root;
    } catch (RuntimeException e) {
      return ZERO;
    }
  }

  /** Top-level {@code ;} splits ({@code dW}); brackets of either kind nest. */
  private static List<String> split(String s) {
    List<String> out = new ArrayList<>();
    int depth = 0, start = 0;
    for (int i = 0; i < s.length(); i++) {
      char ch = s.charAt(i);
      if (ch == '(' || ch == '{') depth++;
      else if (ch == ')' || ch == '}') depth--;
      else if (ch == ';' && depth == 0) {
        out.add(s.substring(start, i));
        start = i + 1;
      }
    }
    if (start < s.length()) out.add(s.substring(start));
    return out;
  }

  /** A statement ({@code dY}): 0 when its brackets don't balance or it fails to tokenize. */
  private static Node statement(String s) {
    try {
      int round = 0, curly = 0;
      for (char ch : s.toCharArray()) {
        if (ch == '(') round++;
        else if (ch == ')') round--;
        else if (ch == '{') curly++;
        else if (ch == '}') curly--;
        if (round < 0 || curly < 0) throw new Invalid("Closing bracket before opening");
      }
      if (round != 0 || curly != 0) throw new Invalid("Uneven brackets");
      if (s.isEmpty()) return ZERO;
      return build(tokenize(s));
    } catch (Invalid e) {
      return ZERO;
    }
  }

  /** A braced block ({@code dX}): its statements up to a return, break or continue; worth 0. */
  private static Node block(String s) {
    List<Node> list = new ArrayList<>();
    for (String part : split(s)) {
      if (part.isBlank()) continue;
      if (part.startsWith("return")) {
        list.add(new Return(statement(part.substring(6))));
        break;
      }
      Node n = statement(part);
      list.add(n);
      if (n instanceof Jump) break;
    }
    if (list.isEmpty()) throw new Invalid("Found empty scoped brace block");
    return new Sequence(list);
  }

  /** A token: an operator or name ({@code text}), or a bracketed group of compiled arguments ({@code group}). */
  private record Token(String text, List<Node> group) {
    boolean is(String s) { return s.equals(text); }
  }

  private static String operatorAt(String s, int i) {
    char ch = s.charAt(i);
    if (OPERATOR_CHARS.indexOf(ch) < 0) return null;
    if (i + 1 < s.length() && PRECEDENCE.containsKey(s.substring(i, i + 2))) return s.substring(i, i + 2);
    if (PRECEDENCE.containsKey(String.valueOf(ch))) return String.valueOf(ch);
    if (ch == '?' && i + 1 < s.length() && s.charAt(i + 1) == '?') return "??";
    if (ch == '?' || ch == ':' || ch == ',') return String.valueOf(ch);
    return null;
  }

  private static boolean isOperator(String s) {
    return s != null && PRECEDENCE.containsKey(s);
  }

  /** Lunar's tokenizer ({@code c(char[])}). */
  private static List<Token> tokenize(String s) {
    List<Token> list = new ArrayList<>();
    StringBuilder word = new StringBuilder();
    int lastOperator = -1;
    for (int i = 0; i < s.length(); i++) {
      char ch = s.charAt(i);
      if (ch == '-' && word.isEmpty() && (list.isEmpty() || lastOperator == list.size() - 1)) {
        word.append(ch);
        continue;
      }
      String op = operatorAt(s, i);
      if (op != null) {
        i += op.length() - 1;
        if (!word.isEmpty()) list.add(new Token(word.toString(), null));
        lastOperator = list.size();
        list.add(new Token(op, null));
        word.setLength(0);
        continue;
      }
      if (ch == '(') {
        if (!word.isEmpty()) {
          list.add(new Token(word.toString(), null));
          word.setLength(0);
        }
        List<Node> args = new ArrayList<>();
        int depth = 1, j = i + 1;
        for (; j < s.length(); j++) {
          char c = s.charAt(j);
          if (c == '(') depth++;
          else if (c == ')') depth--;
          else if (c == ',' && depth == 1) {
            args.add(build(tokenize(word.toString())));
            word.setLength(0);
            continue;
          }
          if (depth == 0) {
            if (!word.isEmpty()) {
              Node last = build(tokenize(word.toString()));
              if (negatesGroup(list)) {
                list.remove(list.size() - 1);
                last = negate(last);
              }
              args.add(last);
            }
            break;
          }
          word.append(c);
        }
        i = j;
        list.add(new Token(null, args));
        word.setLength(0);
        continue;
      }
      if (ch == '{') {
        if (!word.isEmpty()) {
          list.add(new Token(word.toString(), null));
          word.setLength(0);
        }
        int depth = 1, j = i + 1;
        for (; j < s.length(); j++) {
          char c = s.charAt(j);
          if (c == '{') depth++;
          else if (c == '}') depth--;
          if (depth == 0) {
            Node b = block(word.toString());
            if (negatesGroup(list)) {
              list.remove(list.size() - 1);
              b = negate(b);
            }
            list.add(new Token(null, List.of(b)));
            word.setLength(0);
            break;
          }
          word.append(c);
        }
        i = j;
        continue;
      }
      word.append(ch);
    }
    if (!word.isEmpty()) list.add(new Token(word.toString(), null));
    return list;
  }

  /** Whether the tokens end in a {@code -} that negates the group about to follow. */
  private static boolean negatesGroup(List<Token> list) {
    return !list.isEmpty() && list.get(list.size() - 1).is("-")
        && (list.size() == 1 || isOperator(list.get(list.size() - 2).text));
  }

  private static Node negate(Node n) {
    return fold(c -> -n.get(c), n);
  }

  private static Node not(Node n) {
    return fold(c -> n.get(c) == 0 ? 1 : 0, n);
  }

  /** Evaluates constant folds; nothing pure reads variables. */
  private static final Molang.Context FOLDING = new Molang.MapContext();

  /**
   * Lunar folds a node whose inputs are all constant into its value when it compiles it ({@code c$a.Aw}), random
   * draws included where the function counts as pure (seeded ones; {@code math.random_integer(0, 1)} draws anew).
   */
  private static Node fold(Node n, Node... inputs) {
    for (Node i : inputs) if (!(i instanceof Constant)) return n;
    return new Constant(n.get(FOLDING));
  }

  /** Lunar's functions whose value depends only on their arguments ({@code e(d...)} not overridden to true). */
  private static boolean pure(String name, int args) {
    return switch (name) {
      case "math.random", "math.random_integer" -> args >= 3;
      case "math.die_roll", "math.die_roll_integer" -> args >= 4;
      default -> name.startsWith("math.") || name.startsWith("lunar.ease") || Set.of("lunar.highfalloff",
          "lunar.linear_wave", "lunar.lopsided_wave", "lunar.sigmoid", "lunar.smoothclamp", "lunar.smoothmin").contains(name);
    };
  }

  /** Compiles a token list ({@code C(List)}); what fails is 0 here. */
  private static Node build(List<Token> list) {
    try {
      if (list.size() == 2 && list.get(0).text != null && list.get(1).group != null) {
        String head = list.get(0).text;
        if (head.startsWith("-") || head.startsWith("!") || head.equals("loop") || function(head) >= 0)
          return call(head, list.get(1).group);
      }
      Node n = compound(list);
      if (n == null) throw new Invalid("Unable to parse " + list);
      return n;
    } catch (Invalid e) {
      return ZERO;
    }
  }

  private static Node call(String name, List<Node> args) {
    if (name.startsWith("!")) {
      if (name.length() == 1) {
        if (args.isEmpty()) throw new Invalid("Found empty expression group '!()'");
        return not(args.get(0));
      }
      return not(call(name.substring(1), args));
    }
    if (name.startsWith("-")) {
      if (name.length() == 1) {
        if (args.isEmpty()) throw new Invalid("Found empty expression group '-()'");
        return negate(args.get(0));
      }
      return negate(call(name.substring(1), args));
    }
    if (name.equals("loop")) {
      if (args.size() != 2) throw new Invalid("Expected 2 arguments for loop statement");
      return new Loop(args.get(0), args.get(1));
    }
    int arity = function(name);
    if (arity < 0) throw new Invalid("Unknown function " + name);
    String canonical = Molang.canonical(name);
    if (args.size() < arity) throw new Invalid("Too few arguments for " + name);
    // Lunar's argument checks (e.d.d.c.c.a.h/i/m): a constant negative logarithm or root, or a constant zero modulus.
    if ((canonical.equals("math.ln") || canonical.equals("math.sqrt")) && args.get(0) instanceof Constant k && k.value < 0
        || canonical.equals("math.mod") && args.get(1) instanceof Constant m && m.value == 0)
      throw new Invalid("Invalid argument for " + name);
    Node[] a = args.toArray(new Node[0]);
    Node call = c -> {
      double[] v = new double[a.length];
      for (int i = 0; i < v.length; i++) v[i] = a[i].get(c);
      return MolangFunctions.call(canonical, v, c);
    };
    return pure(canonical, a.length) ? fold(call, a) : call;
  }

  /** The arity of a function name as written ({@code m.sin} is {@code math.sin}), or -1. */
  private static int function(String name) {
    return MolangFunctions.arity(Molang.canonical(name));
  }

  /** {@code D(List)}: an atom, assignment, ternary, coalesce or operator chain, in that order. */
  private static Node compound(List<Token> list) {
    if (list.size() == 1) return atom(list.get(0));
    Node n = assignment(list);
    if (n != null) return n;
    n = ternary(list);
    if (n != null) return n;
    n = coalesce(list);
    if (n != null) return n;
    return operators(list);
  }

  private static Node atom(Token t) {
    if (t.group != null) {
      if (t.group.isEmpty()) throw new Invalid("Found empty expression group");
      if (t.group.size() > 1) throw new Invalid("Found expression group with more than one value");
      return t.group.get(0);
    }
    String s = t.text;
    if (s.startsWith("!")) {
      Node inner = atom(new Token(s.substring(1), null));
      return inner == null ? null : not(inner);
    }
    if (NUMBER.matcher(s).matches()) return new Constant(Double.parseDouble(s));
    if (s.equals("break")) return new Jump(BREAK);
    if (s.equals("continue")) return new Jump(CONTINUE);
    boolean negative = s.startsWith("-");
    if (negative) s = s.substring(1);
    if (NAME.matcher(s).matches() && function(s) < 0 && !isOperator(s)) {
      Variable v = new Variable(Molang.canonical(s));
      return negative ? negate(v) : v;
    }
    if (function(s) >= 0) {
      Node call = call(s, List.of());
      return negative ? negate(call) : call;
    }
    return null;
  }

  private static Node assignment(List<Token> list) {
    if (list.size() < 3 || !list.get(1).is("=")) return null;
    Node target = build(list.subList(0, 1));
    if (!(target instanceof Variable v)) throw new Invalid("Attempted to assign a value to a non-variable");
    Node value = build(list.subList(2, list.size()));
    return c -> {
      c.set(v.name, value.get(c));
      return 0;
    };
  }

  private static Node ternary(List<Token> list) {
    int n = list.size();
    if (n < 3) return null;
    int depth = 0, thenStart = -1, elseAt = -1, conditionEnd = -1, thenEnd = -1;
    for (int i = 0; i < n; i++) {
      if (list.get(i).is("?")) {
        if (conditionEnd < 0) {
          conditionEnd = i;
          thenStart = i + 1;
        }
        depth++;
        continue;
      }
      if (!list.get(i).is(":")) continue;
      if (depth == 1 && thenEnd < 0 && thenStart > 0) {
        thenEnd = i;
        elseAt = i;
      }
      depth--;
    }
    if (conditionEnd < 0) return null;
    Node condition = build(list.subList(0, conditionEnd));
    if (thenEnd >= 0 && elseAt < n - 1) {
      Node yes = build(list.subList(thenStart, thenEnd)), no = build(list.subList(elseAt + 1, n));
      return c -> condition.get(c) != 0 ? yes.get(c) : no.get(c);
    }
    if (thenEnd < 0 && thenStart < n) {
      Node yes = build(list.subList(thenStart, n));
      return c -> condition.get(c) != 0 ? yes.get(c) : 0;
    }
    return null;
  }

  private static Node coalesce(List<Token> list) {
    for (int i = 1; i < list.size() - 1; i++)
      if (list.get(i).is("??")) {
        Node left = build(list.subList(0, i)), right = build(list.subList(i + 1, list.size()));
        return c -> {
          double v = left instanceof Variable var ? var.raw(c) : left.get(c);
          return Double.isNaN(v) ? right.get(c) : v;
        };
      }
    return null;
  }

  private static Node operators(List<Token> list) {
    int n = list.size();
    if (n < 3) return null;
    List<String> ops = new ArrayList<>();
    List<Node> operands = new ArrayList<>();
    int last = -1;
    for (int i = 0; i < n; i++) {
      String op = list.get(i).text;
      if (!isOperator(op)) continue;
      if (op.equals("=")) {
        Node a = assignment(list);
        if (a == null) throw new Invalid("Attempted to assign a value to a non-variable");
        return a;
      }
      operands.add(build(list.subList(last + 1, i)));
      ops.add(op);
      last = i;
    }
    if (operands.isEmpty()) return null;
    operands.add(build(list.subList(last + 1, n)));
    while (!ops.isEmpty()) {
      int best = -1;
      for (int i = 0; i < ops.size(); i++) {
        if (best >= 0) {
          int p = PRECEDENCE.get(ops.get(i)), q = PRECEDENCE.get(ops.get(best));
          if (!(p > q || ops.get(i).equals("^") && p == q)) continue;
        }
        best = i;
      }
      Node a = operands.get(best), b = operands.get(best + 1);
      operands.set(best, fold(binary(ops.get(best), a, b), a, b));
      operands.remove(best + 1);
      ops.remove(best);
    }
    return operands.get(0);
  }

  private static Node binary(String op, Node a, Node b) {
    return switch (op) {
      case "||", "|" -> c -> a.get(c) != 0 || b.get(c) != 0 ? 1 : 0;
      case "&&", "&" -> c -> a.get(c) != 0 && b.get(c) != 0 ? 1 : 0;
      case "==" -> c -> a.get(c) == b.get(c) ? 1 : 0;
      case "!=" -> c -> a.get(c) != b.get(c) ? 1 : 0;
      case "<" -> c -> a.get(c) < b.get(c) ? 1 : 0;
      case "<=" -> c -> a.get(c) <= b.get(c) ? 1 : 0;
      case ">" -> c -> a.get(c) > b.get(c) ? 1 : 0;
      case ">=" -> c -> a.get(c) >= b.get(c) ? 1 : 0;
      case "+" -> c -> a.get(c) + b.get(c);
      case "-" -> c -> a.get(c) - b.get(c);
      case "*" -> c -> a.get(c) * b.get(c);
      case "/" -> c -> {
        double x = a.get(c), y = b.get(c);
        return y == 0 ? 0 : x / y;
      };
      case "%" -> c -> {
        double x = a.get(c), y = b.get(c);
        return y == 0 ? 0 : x % y;
      };
      case "^" -> c -> Math.pow(a.get(c), b.get(c));
      default -> throw new Invalid("Unknown operator " + op);
    };
  }

  /** Lunar's check ({@code a(d, inLoop, asStatement)}): {@code break} and {@code continue} only as loop statements. */
  private static void validate(Node n, boolean inLoop, boolean statement) {
    if (n instanceof Jump && (!inLoop || !statement)) throw new Invalid("break or continue outside a loop");
    if (n instanceof Loop l) {
      validate(l.count, inLoop, false);
      validate(l.body, true, true);
    } else if (n instanceof Sequence s) for (Node x : s.nodes) validate(x, inLoop, statement);
  }
}
