package lunarviewer;

import java.util.*;

public final class LunarSkinsTest {
  private static LunarSkins.Skin skin(int n, int favoriteIndex) throws Exception {
    return new LunarSkins.Skin("http://textures.minecraft.net/texture/" + String.format("%064x", n), "s" + n, false, favoriteIndex);
  }

  /** Lunar's favourites (u.h.E): file order by favoriteIndex, newest first on toggle, eight at most, oldest shown first. */
  private static void favorites() throws Exception {
    List<LunarSkins.Skin> library = new ArrayList<>();
    for (int i = 0; i < 10; i++) library.add(skin(i, -1));
    library.get(4).favoriteIndex = 1;
    library.get(7).favoriteIndex = 0;
    List<LunarSkins.Skin> list = new ArrayList<>();
    LunarSkins.loadFavorites(library, list);
    if (!list.equals(List.of(library.get(7), library.get(4)))) throw new AssertionError("favourites load order");
    if (!LunarSkins.ordered(library).subList(0, 3).equals(List.of(library.get(4), library.get(7), library.get(0))))
      throw new AssertionError("oldest favourite first, then the library's order");
    LunarSkins.toggleFavorite(library.get(4), library, list);
    if (library.get(4).favoriteIndex != -1 || library.get(7).favoriteIndex != 0) throw new AssertionError("unfavourite");
    for (int i = 0; i < 9; i++) if (i != 7) LunarSkins.toggleFavorite(library.get(i), library, list);
    if (list.size() != LunarSkins.MAX_FAVORITES || library.get(7).favoriteIndex != -1 || library.get(8).favoriteIndex != 0)
      throw new AssertionError("eight favourites, the oldest dropped");
    // The mod's older files said "favorite": true; those follow any numbered ones.
    String url = "http://textures.minecraft.net/texture/" + String.format("%064x", 99);
    if (LunarSkins.parse("{\"" + url + "\":{\"favorite\":true}}").values().iterator().next().favoriteIndex < 1_000_000)
      throw new AssertionError("legacy favourite");
  }

  public static void main(String[] args) throws Exception {
    String hash = "1234567890abcdef1234567890abcdef1234567890abcdef1234567890abcdef";
    Map<String, LunarSkins.Skin> parsed =
        LunarSkins.parse(
            "{\"http://textures.minecraft.net/texture/"
                + hash
                + "\":{\"name\":\"Saved skin\",\"type\":\"slim\",\"favoriteIndex\":3}}");
    LunarSkins.Skin skin = parsed.get(hash);
    if (skin == null || !skin.slim || skin.favoriteIndex != 3 || !skin.url.startsWith("https:"))
      throw new AssertionError("native saved library import");
    favorites();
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
    // Lunar's skin upload: multipart with variant and file, its failure messages, and the ACTIVE skin from the reply.
    String body = new String(LunarSkins.multipart("slim", new byte[] {1, 2, 3}), java.nio.charset.StandardCharsets.ISO_8859_1);
    if (!body.contains("name=\"variant\"\r\n\r\nslim\r\n") || !body.contains("filename=\"skin.png\"\r\nContent-Type: image/png\r\n\r\n\u0001\u0002\u0003\r\n--"))
      throw new AssertionError("multipart body");
    // Lunar takes a 200 reply carrying "message" as a failure with that message; an empty body is fine.
    if (!"Profile not allowed".equals(LunarSkins.uploadFailure(200, "{\"message\":\"Profile not allowed\"}"))
        || LunarSkins.uploadFailure(200, "") != null)
      throw new AssertionError("200 with message");
    if (LunarSkins.uploadFailure(200, "{}") != null
        || !LunarSkins.uploadFailure(429, "").startsWith("Rate limited")
        || !LunarSkins.INVALID_SKIN.equals(LunarSkins.uploadFailure(400, "{\"errorMessage\":\"Invalid skin image\"}"))
        || !LunarSkins.uploadFailure(500, "").equals("Non-200 status code 500 received from server"))
      throw new AssertionError("upload failures");
    LunarSkins.Skin active = LunarSkins.activeSkin(new com.google.gson.JsonParser().parse(
        "{\"skins\":[{\"state\":\"INACTIVE\",\"url\":\"http://textures.minecraft.net/texture/aaaa" + hash.substring(4) + "\",\"variant\":\"CLASSIC\"},"
            + "{\"state\":\"ACTIVE\",\"url\":\"http://textures.minecraft.net/texture/" + hash + "\",\"variant\":\"SLIM\"}]}").getAsJsonObject());
    if (active == null || !active.hash.equals(hash) || !active.slim || !active.name.equals("New skin"))
      throw new AssertionError("active skin");
    System.out.println(
        "Saved skins: native library import, models, favorites and official texture validation,"
            + " multipart upload and replies passed");
  }
}
