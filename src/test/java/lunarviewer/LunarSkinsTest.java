package lunarviewer;

import java.util.*;

public final class LunarSkinsTest {
  public static void main(String[] args) throws Exception {
    String hash = "1234567890abcdef1234567890abcdef1234567890abcdef1234567890abcdef";
    Map<String, LunarSkins.Skin> parsed =
        LunarSkins.parse(
            "{\"http://textures.minecraft.net/texture/"
                + hash
                + "\":{\"name\":\"Saved skin\",\"type\":\"slim\",\"favorite\":true}}");
    LunarSkins.Skin skin = parsed.get(hash);
    if (skin == null || !skin.slim || !skin.favorite || !skin.url.startsWith("https:"))
      throw new AssertionError("native saved library import");
    for (String url :
        Arrays.asList(
            "https://textures.minecraft.net.evil.test/texture/" + hash,
            "https://user@textures.minecraft.net/texture/" + hash,
            "file:///tmp/skin.png",
            "https://textures.minecraft.net/texture/../secret")) {
      try {
        LunarSkins.skinUrl(url);
        throw new AssertionError("invalid texture accepted");
      } catch (java.io.IOException expected) {
      }
    }
    System.out.println(
        "Saved skins: native library import, models, favorites and official texture validation"
            + " passed");
  }
}
