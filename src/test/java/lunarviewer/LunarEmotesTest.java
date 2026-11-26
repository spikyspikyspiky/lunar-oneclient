package lunarviewer;

import com.google.gson.*;

public final class LunarEmotesTest {
  static void near(double a, double b) {
    if (Math.abs(a - b) > 1e-6) throw new AssertionError(a + " != " + b);
  }

  public static void main(String[] args) {
    JsonObject j =
        new JsonParser()
            .parse("{\"id\":44,\"name\":\"dab\",\"duration\":23,\"looping\":false}")
            .getAsJsonObject();
    LunarEmotes.Definition d = new LunarEmotes.Definition(j);
    LunarEmotes.Playing p = new LunarEmotes.Playing(44, 0, 10);
    near(LunarEmotes.frame(d, p, 10), 0);
    near(LunarEmotes.frame(d, p, 32.5), 22.5);
    near(LunarEmotes.frame(d, p, 80), 23);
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
    if (LunarEmotes.skinPart(40, 8) != net.minecraft.entity.player.EnumPlayerModelParts.HAT
        || LunarEmotes.skinPart(24, 40) != net.minecraft.entity.player.EnumPlayerModelParts.JACKET
        || LunarEmotes.skinPart(24, 24) != null)
      throw new AssertionError("Skin overlay atlas regions");
    System.out.println("Lunar emote exact duration, metadata and skin atlas checks passed");
  }
}
