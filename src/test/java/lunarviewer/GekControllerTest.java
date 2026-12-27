package lunarviewer;

import com.google.gson.*;
import java.util.*;

/** Lunar's GeckoLib 5 controller (e.d.b.a, e.d.b.b) and keyframe parsing, driven tick by tick without a model. */
public final class GekControllerTest {
  static void near(double actual, double expected, String what) {
    if (Math.abs(actual - expected) > 1e-6) throw new AssertionError(what + ": " + actual + " != " + expected);
  }

  static JsonObject json(String s) {
    return JsonParser.parseString(s.replace('\'', '"')).getAsJsonObject();
  }

  static double x(Map<String, GekAnimation.Transform> pose) {
    GekAnimation.Transform t = pose.get("b");
    return t == null ? 0 : t.position[0];
  }

  public static void main(String[] args) {
    Molang.MapContext c = new Molang.MapContext();
    // lerp_mode wins over easing; "loop" loops.
    GekAnimation keys = GekAnimation.parse(json(
        "{'animations':{'a':{'loop':'loop','animation_length':2,'bones':{'b':{'position':{'0':[0,0,0],'1':{'vector':[10,0,0],'easing':'step','lerp_mode':'linear'}}}}}}}"));
    near(x(keys.sample("a", .5, c)), 5, "lerp_mode linear beats easing step");
    near(x(keys.sample("a", 2.5, c)), 5, "a 'loop' clip loops");
    near(AnimatedCosmetic.wrapDegrees(350), -10, "wrap 350");
    near(AnimatedCosmetic.wrapDegrees(180), -180, "wrap 180");

    // A Molang controller: 'hold' (x = 10) while v.s == 1, its transition 2.5 ticks rounded up to 3. A state's string
    // anim loops (Lunar's raw animation), and the controller runs on whole ticks.
    GekAnimation clips = GekAnimation.parse(json(
        "{'animations':{'hold':{'animation_length':1,'bones':{'b':{'position':[10,0,0]}}}}}"));
    JsonObject definition = json(
        "{'state_machine':{'name':'molang','controllers':[{'name':'c','states':["
            + "{'anim':'hold','plays_when':'v.s == 1','transition_ticks':'2.5'},"
            + "{'anim':'hold','plays_when':'v.s * 3'}]}]}}");
    AnimatedCosmetic.Playback playback = new AnimatedCosmetic(definition, null, clips).new Playback();
    c.set("v.s", 3);
    near(x(playback.sample(0, c)), 0, "plays_when 3 isn't exactly 1: nothing plays");
    c.set("v.s", 1);
    near(x(playback.sample(1, c)), 0, "the transition starts from rest");
    // Lunar divides by ceil(((float) 3 / 20f) * 20) = 4 ticks, while the stage lasts 3.
    near(x(playback.sample(1.05, c)), 2.5, "a quarter after one tick");
    near(x(playback.sample(1.2, c)), 10, "the clip after the transition");
    near(x(playback.sample(2.3, c)), 10, "it loops");
    // No state matches: from the clip's last frame to rest over the trailing transition, linearly.
    c.set("v.s", 0);
    near(x(playback.sample(3, c)), 10, "the stop starts at the last frame");
    near(x(playback.sample(3.05, c)), 7.5, "a quarter of the way to rest");
    near(x(playback.sample(3.2, c)), 0, "then rests");
    // A cosmetic's first update starts past the leading transition.
    AnimatedCosmetic.Playback fresh = new AnimatedCosmetic(definition, null, clips).new Playback();
    c.set("v.s", 1);
    near(x(fresh.sample(5, c)), 10, "first update: no lead-in");
    System.out.println("GekControllerTest passed: lerp_mode, loop types, plays_when == 1, ceil ticks, looping states, stop, first update");
  }
}
