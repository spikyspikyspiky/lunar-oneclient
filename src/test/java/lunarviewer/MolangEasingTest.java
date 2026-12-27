package lunarviewer;

/** Lunar's Molang operator rules and Lunar's GeckoLib easing curves, at a few hand-computed points. */
public final class MolangEasingTest {
  static void near(double actual, double expected, String what) {
    if (Math.abs(actual - expected) > 1e-6) throw new AssertionError(what + ": " + actual + " != " + expected);
  }

  static double eval(String source) {
    return Molang.compile(source).evaluate(new Molang.MapContext());
  }

  static double particle(String source) {
    return Molang.compileParticle(source).evaluate(new Molang.MapContext());
  }

  public static void main(String[] args) {
    // Lunar's cosmetic engine (e.d.d.c): x / 0 is 0, comparisons are exact, ^ is a power.
    near(eval("5 / 0"), 0, "cosmetics: division by zero is 0");
    near(eval("2 ^ 3"), 8, "power");
    near(eval("2 * 3 ^ 2"), 18, "power binds tighter than *");
    near(eval("-2 ^ 2"), 4, "a leading minus belongs to its number, as Lunar tokenizes it");
    near(eval("2 ^ 3 ^ 2"), 512, "power is right-associative");
    near(eval("0.1 + 0.2 == 0.3"), 0, "cosmetics: == is exact");
    near(eval("1 != 1.000001"), 1, "cosmetics: != is exact");
    // The particle engine (y.a.a, mclib): x / 0 is x and == has a tolerance.
    near(particle("5 / 0"), 5, "particles: division by zero keeps the dividend");
    near(particle("(0.1 + 0.2) == 0.3"), 1, "particles: == tolerates rounding");
    near(particle("0.1 + 0.2 == 0.3"), .1, "particles (mclib): comparisons bind tighter than arithmetic");
    near(particle("6 / 3 < 1"), 6, "particles (mclib): a / b < c is a / (b < c), and x / 0 is x");
    near(eval("math.asin(2)"), Math.PI / 2, "cosmetic asin clamps its input");
    near(eval("math.acos(-3)"), Math.PI, "cosmetic acos clamps its input");
    near(eval("math.lerp(0, 10, 2)"), 10, "cosmetic lerp clamps t");
    near(particle("math.lerp(0, 10, 2)"), 20, "particle lerp doesn't");
    near(particle("v.a = 2; v.a * 3"), 6, "particles: the last statement's value");
    near(eval("math.lerprotate(170, -170, 0.5)"), 180, "lerprotate goes the short way");
    near(eval("math.lerprotate(350, 10, 0.5)"), 0, "lerprotate wraps its inputs");
    Molang.MapContext init = new Molang.MapContext();
    init.set("q.x", 4);
    Molang.compile("c.x ?? q.x; c.y = c.x;").evaluate(init);
    near(init.get("c.y"), 0, "a bare coalesce statement sets nothing (Lunar computes c.* natively)");
    near(eval("math.asin(1)"), Math.PI / 2, "inverse trig returns radians");
    near(eval("math.sin(90)"), 1, "trig takes degrees");

    // Lunar's GeckoLib easing (e.d.b.a.b and its enum a), values worked out by hand from its formulas.
    near(GekAnimation.ease("easeInBack", .5, Double.NaN), .25 * (2.70158 * .5 - 1.70158), "back, default overshoot");
    near(GekAnimation.ease("easeInBack", .5, 2), .25 * (4.40316 * .5 - 3.40316), "back scales its argument by 1.70158");
    near(GekAnimation.ease("easeInOutBack", .25, Double.NaN), .25 * (3.5949095 * .5 - 2.5949095) / 2, "in-out back overshoots 1.525 x 1.70158");
    near(GekAnimation.ease("easeInOutBack", .25, .5), .25 * ((1 + .5 * 2.5949095) * .5 - .5 * 2.5949095) / 2, "in-out back scales its argument");
    near(GekAnimation.ease("easeInElastic", .5, Double.NaN), -1 / 64.0, "elastic: 2^(10t-10) cos((t-1) 20pi/3)");
    near(GekAnimation.ease("easeOutElastic", .5, 1), 1 + 1 / 64.0, "out elastic mirrors it");
    near(GekAnimation.ease("easeInOutElastic", .25, Double.NaN), Math.cos(Math.toRadians(40)) / 64, "in-out elastic divides the argument by 1.5");
    near(GekAnimation.ease("easeInElastic", 0, 3), 0, "elastic starts at 0");
    near(GekAnimation.ease("easeOutBounce", .5, Double.NaN), .765625, "out bounce is the parabolas, bounciness .25");
    near(GekAnimation.ease("easeInBounce", .5, Double.NaN), .234375, "in bounce runs them backwards");
    near(GekAnimation.ease("easeInExpo", 0, Double.NaN), 0, "expo starts at exactly 0");
    near(GekAnimation.ease("easeInExpo", .5, Double.NaN), 1 / 32.0, "expo");
    near(GekAnimation.ease("step", .5, 2), 0, "step: .5 is still the first step");
    near(GekAnimation.ease("step", .51, 2), .5, "step: second of two");
    near(GekAnimation.ease("step", .99, 2), .5, "step never reaches 1");
    near(GekAnimation.ease("step", .5, 3), 1 / 3.0, "step: second of three");
    near(GekAnimation.ease("step", .7, 3), 2 / 3.0, "step: above (n-1)/n is the last step");
    near(GekAnimation.ease("step", .7, 1), .5, "step takes at least two steps");
    near(GekAnimation.ease("ease_in_sine", .3, Double.NaN), .3, "an unknown name is linear");
    near(GekAnimation.ease("EASEINQUAD", .5, Double.NaN), .25, "names are case-insensitive");
    System.out.println("MolangEasingTest passed: Lunar operators, inverse trig, Lunar's GeckoLib back/elastic/bounce/expo/step");
  }
}
