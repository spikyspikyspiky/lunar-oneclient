package lunarviewer;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;

public final class AnimationIntegrationTest {
  static JsonObject json(String text) { return new JsonParser().parse(text.replace('\'', '"')).getAsJsonObject(); }
  static void near(double actual, double expected) { if (Math.abs(actual - expected) > 1e-5) throw new AssertionError(actual + " != " + expected); }
  public static void main(String[] args) throws Exception {
    AnimationPrograms programs = new AnimationPrograms(
        new String(Files.readAllBytes(Paths.get("tests/fixtures/gek/functions.molang")), "UTF-8"),
        new String(Files.readAllBytes(Paths.get("tests/fixtures/gek/constants.molang")), "UTF-8"));
    Molang.MapContext variables = new Molang.MapContext(); Molang.Context context = programs.bind(variables);
    variables.set("q.life_time", 1);
    near(Molang.compile("lunar.sin(90, 3, 0)").evaluate(context), 3);
    near(Molang.compile("lunar.cos(180, 2, 0)").evaluate(context), -2);
    for (int tick = 0; tick < 20; tick++) { variables.set("q.life_time", tick / 20.0); variables.set("q.ground_speed", 4); programs.constants.evaluate(context); }
    if (variables.get("c.distance_moved") <= 0) throw new AssertionError("Native constants lost persistent motion state");
    GekModel model = GekModel.parse(json("{'bones':[{'name':'root'}]}"));
    GekAnimation animations = GekAnimation.parse(json("{'animations':{'idle':{'bones':{'root':{'rotation':[0,0,0]}}},'walk':{'bones':{'root':{'rotation':[0,90,0]}}}}}"));
    AnimatedCosmetic cosmetic = new AnimatedCosmetic(json("{'state_machine':{'name':'molang','controllers':[{'default_transition_ticks':20,'states':[{'anim':'walk','plays_when':'q.is_moving'},{'anim':'idle','plays_when':1}]}]}}"), model, animations);
    AnimatedCosmetic.Playback playback = cosmetic.new Playback();
    variables.set("q.is_moving", 0); near(playback.sample(0, context).get("root").rotation[1], 0);
    variables.set("q.is_moving", 1); near(playback.sample(2, context).get("root").rotation[1], 0);
    near(playback.sample(2.5, context).get("root").rotation[1], 45);
    near(playback.sample(3, context).get("root").rotation[1], 90);
    variables.set("q.is_moving", 0); near(playback.sample(4, context).get("root").rotation[1], 90);
    near(playback.sample(5, context).get("root").rotation[1], 0);
    SmoothQuery smooth = new SmoothQuery(false);
    near(smooth.sample(true, 0, 1, "linear", Double.NaN), 0);
    near(smooth.sample(true, .5, 1, "linear", Double.NaN), .5);
    near(smooth.sample(true, 1, 1, "linear", Double.NaN), 1);
    near(smooth.sample(false, 2, 1, "easeInOutSine", Double.NaN), 1);
    near(smooth.sample(false, 2.5, 1, "easeInOutSine", Double.NaN), .5);
    // An emote translation must move geometry by the same meters in both render bases.
    double[] delta = GekModel.identity(); delta[3] = .25; delta[7] = .5; delta[11] = .75;
    double[] mc = EmoteAttachments.changeBasis(delta, 1, -1, -1, 1.5078125);
    near(mc[3], .25); near(mc[7], -.5); near(mc[11], -.75);
    double[] raw = EmoteAttachments.changeBasis(delta, 16, 16, -16, .035);
    near(raw[3], 4); near(raw[7], 8); near(raw[11], -12);
    double[] rest = EmoteAttachments.changeBasis(GekModel.identity(), 16, 16, -16, .035);
    for (int i = 0; i < 16; i++) near(rest[i], GekModel.identity()[i]);
    java.awt.image.BufferedImage base = new java.awt.image.BufferedImage(128, 128, 2);
    java.awt.image.BufferedImage skin = new java.awt.image.BufferedImage(64, 32, 2);
    base.setRGB(80, 80, 0xffaabbcc); skin.setRGB(4, 20, 0xff123456); skin.setRGB(8, 8, 0xffabcdef);
    java.awt.image.BufferedImage mini = MiniMe.compose(base, skin);
    if (mini.getRGB(80, 80) != 0xffaabbcc || mini.getRGB(20, 52) != 0xff123456 || mini.getRGB(8, 8) != 0xffabcdef || mini.getRGB(0, 0) != 0)
      throw new AssertionError("Mini-Me skin atlas mapping");
    System.out.println("Animation integration passed: actual Lunar helpers, persistent constants, conditional transitions");
  }
}
