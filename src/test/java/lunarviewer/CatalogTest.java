package lunarviewer;

import com.google.gson.*;
import java.util.Map;

/** The runtime catalog: index parsing, legacy model lookup and cosmetics.json entries. No network. */
public final class CatalogTest {
  private static final String A = "a".repeat(40), B = "b".repeat(40), C = "c".repeat(40), D = "d".repeat(40);

  private static void check(boolean value, String message) {
    if (!value) throw new AssertionError(message);
  }

  public static void main(String[] args) throws Exception {
    AssetFiles.useIndex(String.join("\n",
        "assets/lunar/cosmetics/models/hats/bandanna/textures/red.webp " + A + " 10 1",
        "assets/lunar/cosmetics/models/hats/bandanna/textures/red.webp.mcmeta " + B + " 10 1",
        "assets/lunar/cosmetics/models/hats/bandanna/bandanna.obj " + C + " 10 1",
        "assets/lunar/cosmetics/cloaks/with space.webp " + D + " 10 1",
        "assets/minecraft/ignored.png " + D + " 10 1",
        "malformed line"));
    check(AssetFiles.hash("lunar:cosmetics/cloaks/with space.webp").equals(D), "path with a space");
    check(!AssetFiles.exists("minecraft/ignored.png") && !AssetFiles.exists("assets/minecraft/ignored.png"), "non-Lunar path");

    // hats.json and bodywear.json as Lunar serves them since December 2026: keyed by name, no name, bodyPart,
    // cosmeticType or transformations (the OBJs carry their own placement); every field optional.
    JsonObject hats = new JsonParser().parse("{\"Bandanna\":{\"heightOffsetRange\":[-1.0,0.5],\"compat\":\"headwear_head_face\"},"
        + "\"missing\":{},\"broken\":[1]}").getAsJsonObject();
    Map<String, LegacyModel> legacy = Catalog.legacyModels("hats", hats);
    check(legacy.keySet().equals(java.util.Set.of("bandanna")), "legacy models are keyed by lower-cased name and need their OBJ");
    LegacyModel hat = legacy.get("bandanna");
    check(hat.modelHash().equals(C) && hat.hat() && hat.onHead() && !hat.showWithArmor(), "hat defaults");
    check(hat.heightOffsetRange()[0] == -1F && hat.heightOffsetRange()[1] == .5F, "height range");
    check(LegacyModel.parse("hats", "x", JsonParser.parseString("{\"bodyPart\":\"BODY\"}"), C).onHead(), "hats are always on the head");
    LegacyModel tie = LegacyModel.parse("bodywear", "tie", JsonParser.parseString("{\"showWithArmor\":false}"), C);
    check(tie.bodyPart().equals("BODY") && !tie.hat() && tie.heightOffsetRange() == null, "bodywear defaults to BODY");
    check(LegacyModel.parse("bodywear", "catglasses", JsonParser.parseString("{\"bodyPart\":\"HEAD\",\"showWithArmor\":true}"), C)
        .onHead(), "bodywear's own bodyPart");
    check(throwsWith(() -> LegacyModel.parse("bodywear", "x", JsonParser.parseString("{\"bodyPart\":\"TAIL\"}"), C), "bodyPart"),
        "an unknown bodyPart names the field");

    // The launch response's textures object (POST /launcher/launch): the JIT index is the one Lunar's game reads.
    JsonObject launch = JsonParser.parseString("{\"success\":true,\"textures\":{\"indexUrl\":\"https://x/index/" + A
        + "\",\"indexSha1\":\"" + A + "\",\"jitIndexUrl\":\"https://x/index/" + B.toUpperCase() + "\",\"jitIndexSha1\":\""
        + B.toUpperCase() + "\",\"baseUrl\":\"https://textures.lunarclientcdn.com/file/\"}}").getAsJsonObject();
    check(AssetFiles.indexSha1(launch).equals(B), "JIT index hash, lower-cased");
    check(throwsWith(() -> AssetFiles.indexSha1(JsonParser.parseString("{\"textures\":{}}").getAsJsonObject()), "jitIndexSha1"),
        "a missing index hash names the field");
    check(throwsWith(() -> AssetFiles.indexSha1(new JsonObject()), "textures"), "a missing textures object names it");

    JsonArray items = new JsonParser().parse("["
        + "{\"id\":1,\"name\":\"Red Bandanna\",\"category\":\"bandanna\",\"indexType\":\"bandanna\","
        + "\"geckolibCosmetic\":false,\"resource\":\"lunar:cosmetics/models/hats/bandanna/textures/red.webp\"},"
        + "{\"id\":2,\"name\":\"Pet\",\"category\":\"pet\",\"indexType\":\"bandanna\",\"geckolibCosmetic\":true,"
        + "\"resource\":\"lunar:cosmetics/pet.gek.json\"},"
        + "{\"id\":3},{\"name\":\"no id\"},\"not an object\","
        + "{\"id\":4,\"name\":\"Cloak\",\"category\":\"cloak\",\"indexType\":\"NONE\",\"resource\":\"lunar:cosmetics/cloaks/with space.webp\"}"
        + "]").getAsJsonArray();
    Map<Integer, Assets.Entry> catalog = Catalog.cosmetics(items, legacy);
    check(catalog.keySet().equals(java.util.Set.of(1, 2, 4)), "malformed entry skipped");
    Assets.Entry bandanna = catalog.get(1), pet = catalog.get(2), cloak = catalog.get(4);
    check(bandanna.hash.equals(A) && bandanna.metadataHash.equals(B), "texture and mcmeta hashes");
    check(bandanna.legacy == hat && bandanna.modelHash().equals(C) && bandanna.supported(), "legacy bandanna");
    check(throwsWith(() -> Catalog.cosmetics(JsonParser.parseString("[{\"id\":1}]").getAsJsonArray(), legacy), "category"),
        "no readable entry names the missing field");

    // Lunar's armour fit from the mesh bounds (e.e.b.g$a), and the tile's placed bounds and fit.
    check(Placement.legacyFit(true, new float[] {0, 0, 1, 0, 0, 2}) == Placement.LegacyFit.HEAD, "head");
    check(Placement.legacyFit(false, new float[] {-.2F, 0, 0F, .2F, .5F, .04F}) == Placement.LegacyFit.BACK, "back: middle past 1/64");
    check(Placement.legacyFit(false, new float[] {-.2F, 0, -.13F, .2F, .5F, .13F}) == Placement.LegacyFit.AROUND, "around");
    check(Placement.legacyFit(false, new float[] {-.2F, 0, -.2F, .2F, .5F, .02F}) == Placement.LegacyFit.FRONT, "front");
    float[] b = {-.3F, .08F, -.3F, .3F, .61F, .31F};
    check(java.util.Arrays.equals(Placement.placedTileBounds(b, false), new float[] {-.3F, -.61F, -.31F, .3F, -.08F, .3F}), "tile bounds");
    check(java.util.Arrays.equals(Placement.placedTileBounds(b, true), new float[] {-.3F, -.61F, -.3F, .3F, -.08F, .31F}), "back tile bounds");
    check(Placement.fitScale(.6F, .53F, .61F, 50, 50, 40) == 40, "fits as is");
    check(Placement.fitScale(2, 2, 2, 50, 50, 40) == 50 / 3.1F, "shrinks to fit");
    check(Placement.fitScale(0, 0, 0, 50, 50, 40) == 40, "flat bounds keep the scale");
    check(pet.gek && pet.legacy == null && pet.hash == null, "GEK cosmetics never use legacy models");
    check(cloak.supported() && cloak.legacy == null && cloak.metadataHash.isEmpty(), "plain cloak");
    System.out.println("CatalogTest passed: index parsing, the launch response, legacy models and fits, cosmetics entries");
  }

  /** Whether {@code run} throws with a message containing {@code text}. */
  private static boolean throwsWith(Runnable run, String text) {
    try {
      run.run();
      return false;
    } catch (RuntimeException e) {
      return String.valueOf(e.getMessage()).contains(text);
    }
  }
}
