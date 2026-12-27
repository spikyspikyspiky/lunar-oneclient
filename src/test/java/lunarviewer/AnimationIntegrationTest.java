package lunarviewer;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;

public final class AnimationIntegrationTest {
  static JsonObject json(String text) { return new JsonParser().parse(text.replace('\'', '"')).getAsJsonObject(); }
  static void near(double actual, double expected) { if (Math.abs(actual - expected) > 1e-5) throw new AssertionError(actual + " != " + expected); }
  public static void main(String[] args) throws Exception {
    Molang.MapContext variables = new Molang.MapContext(); Molang.Context context = variables;
    variables.set("q.life_time", 1);
    near(Molang.compile("lunar.sin(90, 3, 0)").evaluate(context), 3);
    near(Molang.compile("lunar.cos(180, 2, 0)").evaluate(context), -2);
    CosmeticContext natives = new CosmeticContext(variables.values);
    for (int tick = 0; tick < 20; tick++) {
      variables.set("q.life_time", tick / 20.0); variables.set("q.ground_speed", 4);
      natives.frame(tick, tick / 20.0, tick == 0 ? Double.NaN : (tick - 1) / 20.0);
    }
    if (variables.get("c.distance_moved") <= 0) throw new AssertionError("Native context lost persistent motion state");
    near(variables.get("c.normalized_ground_speed"), Math.min(variables.get("c.ground_speed_smoothed"), 6) / 6);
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
    // GeckoLib transitions: blend toward the new clip's first frame, then start its clock (default 10 ticks).
    GekAnimation spin = GekAnimation.parse(json("{'animations':{'idle':{'bones':{'root':{'rotation':[0,0,0]}}},'spin':{'loop':true,'bones':{'root':{'rotation':{'0':[0,0,0],'1':[0,180,0]}}}}}}"));
    AnimatedCosmetic spinning = new AnimatedCosmetic(json("{'state_machine':{'name':'molang','controllers':[{'states':[{'anim':'spin','plays_when':'q.is_moving'},{'anim':'idle','plays_when':1}]}]}}"), model, spin);
    AnimatedCosmetic.Playback spinner = spinning.new Playback();
    variables.set("q.is_moving", 0); spinner.sample(0, context);
    variables.set("q.is_moving", 1); near(spinner.sample(1, context).get("root").rotation[1], 0);
    near(spinner.sample(1.25, context).get("root").rotation[1], 0); // halfway to spin's first frame (0)
    near(spinner.sample(1.5, context).get("root").rotation[1], 0); // transition over: spin's clock starts
    near(spinner.sample(2, context).get("root").rotation[1], 90);
    variables.set("q.is_moving", 0); near(spinner.sample(2, context).get("root").rotation[1], 90);
    near(spinner.sample(2.25, context).get("root").rotation[1], 45); // frozen pose eases back to idle
    // Tick-based sampling: one sample per whole tick, frames in between blend the last two samples.
    AnimatedCosmetic.TickBlend ticks = new AnimatedCosmetic.TickBlend();
    int[] samples = {0};
    java.util.function.Supplier<Map<String, GekAnimation.Transform>> sampler = () -> {
      samples[0]++;
      return Map.of("root", new GekAnimation.Transform(new double[3], new double[]{0, samples[0] * 10, 0}, new double[]{1, 1, 1}),
          "still", new GekAnimation.Transform(new double[]{1, 2, 3}, new double[]{0, 0, 7}, new double[]{1, 1, 1}));
    };
    near(ticks.pose(4.2, sampler).get("root").rotation[1], 10); // first sample: nothing to blend from
    for (double frame = 4.25; frame < 5; frame += .05) ticks.pose(frame, sampler); // a high frame rate
    if (samples[0] != 1) throw new AssertionError("Sampled " + samples[0] + " times within one tick");
    near(ticks.pose(5.5, sampler).get("root").rotation[1], 15); // halfway between tick 4 (10) and tick 5 (20)
    Map<String, GekAnimation.Transform> late = ticks.pose(5.75, sampler);
    near(late.get("root").rotation[1], 17.5);
    // A bone the same in both ticks isn't re-blended each frame, and keeps its value.
    if (late.get("still").rotation[2] != 7 || late.get("still").position[2] != 3) throw new AssertionError("Unchanged bone moved");
    if (samples[0] != 2) throw new AssertionError("Expected one sample per tick, got " + samples[0]);
    java.awt.image.BufferedImage base = new java.awt.image.BufferedImage(128, 128, 2);
    java.awt.image.BufferedImage skin = new java.awt.image.BufferedImage(64, 32, 2);
    base.setRGB(80, 80, 0xffaabbcc); skin.setRGB(4, 20, 0xff123456); skin.setRGB(8, 8, 0xffabcdef);
    java.awt.image.BufferedImage mini = MiniMe.compose(base, skin);
    if (mini.getRGB(80, 80) != 0xffaabbcc || mini.getRGB(20, 52) != 0xff123456 || mini.getRGB(8, 8) != 0xffabcdef || mini.getRGB(0, 0) != 0)
      throw new AssertionError("Mini-Me skin atlas mapping");
    System.out.println("Animation integration passed: Lunar helpers, native context variables, conditional transitions");
  }
}
