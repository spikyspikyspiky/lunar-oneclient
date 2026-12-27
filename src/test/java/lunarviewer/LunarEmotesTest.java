package lunarviewer;

import com.google.gson.*;

public final class LunarEmotesTest {
  static void near(double a, double b) {
    if (Math.abs(a - b) > 1e-6) throw new AssertionError(a + " != " + b);
  }

  public static void main(String[] args) {
    // Lunar's emote card tooltip durations ("67" is 46 ticks: "Duration: 2.3s").
    if (!LunarEmotes.seconds(46).equals("2.3") || !LunarEmotes.seconds(101).equals("5.05") || !LunarEmotes.seconds(40).equals("2.0"))
      throw new AssertionError("Lunar's duration text");
    JsonObject j =
        new JsonParser()
            .parse("{\"id\":44,\"name\":\"dab\",\"duration\":23,\"looping\":false}")
            .getAsJsonObject();
    LunarEmotes.Definition d = new LunarEmotes.Definition(j);
    LunarEmotes.Playing p = new LunarEmotes.Playing(44, 0, 10);
    near(LunarEmotes.frame(d, p, 10), 0);
    near(LunarEmotes.frame(d, p, 32.5), 22.5);
    near(LunarEmotes.frame(d, p, 35.5), 23.5); // held at the end through the five fade ticks (plus the partial)
    near(LunarEmotes.frame(d, p, 80), 65); // then Lunar's clock runs on (past the last keyframe: the same pose)
    j.addProperty("looping", true);
    d = new LunarEmotes.Definition(j);
    near(LunarEmotes.frame(d, p, 34), 1);
    j.addProperty("name", "rock_paper_scissors");
    d = new LunarEmotes.Definition(j);
    if (!LunarEmotes.visibleMeshes(d, 2).containsKey("rps_paper"))
      throw new AssertionError("RPS metadata");
    j.addProperty("name", "coin_flip");
    d = new LunarEmotes.Definition(j);
    if (!LunarEmotes.visibleMeshes(d, 1).containsKey("coin_heads")
        || LunarEmotes.visibleMeshes(d, 1).containsKey("coin_tails"))
      throw new AssertionError("Coin metadata");
    if (LunarEmotes.skinPart(40, 8) != net.minecraft.client.render.model.PlayerModelPart.HAT
        || LunarEmotes.skinPart(24, 40) != net.minecraft.client.render.model.PlayerModelPart.JACKET
        || LunarEmotes.skinPart(24, 24) != null)
      throw new AssertionError("Skin overlay atlas regions");
    System.out.println("Lunar emote exact duration, metadata and skin atlas checks passed");
  }
}
