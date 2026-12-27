package lunarviewer;

import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Lunar's per-cosmetic settings in the metadata Struct ({@code client.e.d}) and its outfit model ({@code v.b.e.b}):
 * the defaults, the Struct round trip and the bytes Lunar's protobuf-java writes.
 */
public final class OutfitModelTest {
  private static void check(boolean value, String message) {
    if (!value) throw new AssertionError(message);
  }

  private static byte[] bytes(int... values) {
    byte[] out = new byte[values.length];
    for (int i = 0; i < values.length; i++) out[i] = (byte) values[i];
    return out;
  }

  public static void main(String[] args) throws Exception {
    // A missing key means shown over armour and the skin layer, no cloth, no swap, no height.
    CosmeticSettings none = CosmeticSettings.read(Map.of());
    check(none.overHelmet() && none.overChest() && none.overLegs() && none.overBoots() && none.overSkinLayer(), "show defaults to true");
    check(!none.cloth() && !none.flipArm() && none.heightOffset() == 0, "cloth, swap and height default off");

    // Any stored show-over key means off, even "true"; cloth and swap read Gson's getAsBoolean.
    CosmeticSettings stored = CosmeticSettings.read(Map.of("showOverChestplate", true, "showHatsOverSkinlayer", false,
        "clothCloak", "true", "flipShoulder", 1.0, "hatHeightOffset", 0.25));
    check(!stored.overChest() && !stored.overSkinLayer() && stored.overHelmet(), "presence means hidden");
    check(stored.cloth() && !stored.flipArm() && stored.heightOffset() == .25F, "cloth from a string, swap only from a boolean");

    // Writing back keeps other keys in place, appends new ones, removes cleared ones and stores false for hidden.
    Map<String, Object> metadata = new LinkedHashMap<>();
    metadata.put("Size", 2.0);
    metadata.put("clothCloak", true);
    metadata.put("glowColor", "red");
    CosmeticSettings changed = CosmeticSettings.read(metadata).with(CosmeticSettings.Flag.CLOTH, false)
        .with(CosmeticSettings.Flag.OVER_HELMET, false).withHeight(.1F);
    Map<String, Object> written = changed.writeTo(metadata);
    check(List.copyOf(written.keySet()).equals(List.of("Size", "glowColor", "hatHeightOffset", "showHatsOverHelmet")), "key order " + written.keySet());
    check(written.get("showHatsOverHelmet").equals(false) && written.get("hatHeightOffset").equals(0.1), "values as Lunar writes them");
    check(CosmeticSettings.DEFAULT.writeTo(Map.of()).isEmpty(), "defaults store nothing");

    // Round trip through the Struct wire format.
    Equipped item = new Equipped(42, written);
    Equipped parsed = new Equipped(Proto.parse(item.encode()));
    check(parsed.options.equals(written) && parsed.settings.equals(changed), "Struct round trip");

    // Bytes: an empty Struct is still written (Lunar always sets the metadata), and {"clothCloak": true}.
    check(Arrays.equals(Equipped.fresh(6461).encode(), bytes(0x08, 0xbd, 0x32, 0x12, 0x00)), "empty metadata");
    byte[] cloth = Equipped.fresh(1).with(CosmeticSettings.DEFAULT.with(CosmeticSettings.Flag.CLOTH, true)).encode();
    byte[] key = "clothCloak".getBytes();
    byte[] expected = new byte[2 + 4 + 2 + key.length + 4];
    int n = 0;
    for (int b : new int[] {0x08, 0x01, 0x12, 0x12, 0x0a, 0x10, 0x0a, key.length}) expected[n++] = (byte) b;
    System.arraycopy(key, 0, expected, n, key.length);
    n += key.length;
    for (int b : new int[] {0x12, 0x02, 0x20, 0x01}) expected[n++] = (byte) b;
    check(Arrays.equals(cloth, expected), "cloth cloak bytes");

    // Fields 3-10 from the server are dropped on read and never written.
    byte[] legacy = Proto.write().number(1, 7).bytes(2, new byte[0]).number(3, 1).number(5, 0).number(9, 5).build();
    check(Arrays.equals(new Equipped(Proto.parse(legacy)).encode(), Equipped.fresh(7).encode()), "fields 3-10 dropped");

    // Outfits: rebuilt in field order with proto3 defaults left out; unknown fields are dropped.
    UUID id = new UUID(0x1122334455667788L, 0x99aabbccddeeff00L);
    Outfit outfit = new Outfit(id, "Fit", List.of(Equipped.fresh(6461)), false, Instant.ofEpochSecond(1700000000), null, "abc", null);
    byte[] encoded = outfit.encode();
    Outfit read = Outfit.read(Proto.parse(Proto.write().raw(encoded).number(99, 1).build()));
    check(Arrays.equals(read.encode(), encoded), "outfit round trip without the unknown field");
    Proto wire = Proto.parse(encoded);
    check(!wire.has(4) && !wire.has(6) && !wire.has(8) && wire.text(7).equals("abc") && wire.msg(5).num(1) == 1700000000L
        && !wire.msg(5).has(2), "outfit fields");
    // The model leaves out cosmetics, skins and badges the client doesn't know.
    Outfit known = outfit.withCosmetics(List.of(Equipped.fresh(1), Equipped.fresh(2)))
        .known(c -> c == 2, skin -> false, badge -> true);
    check(known.cosmetics().size() == 1 && known.cosmetics().get(0).id == 2 && known.skin() == null, "unknown ids dropped");

    // GEK option defaults: numbers become Struct doubles; a missing default is skipped.
    var definition = new com.google.gson.JsonParser().parse("{\"cosmetic_options\":[{\"id\":\"Size\",\"type\":\"FLOAT\",\"default\":1},"
        + "{\"id\":\"glow\",\"type\":\"BOOLEAN\",\"default\":true},{\"id\":\"x\",\"type\":\"INT\"}]}").getAsJsonObject();
    check(CosmeticOptions.defaults(definition).equals(Map.of("Size", 1.0, "glow", true)), "GEK defaults");
    System.out.println("OutfitModelTest passed: settings Struct defaults, round trip and bytes, outfit rebuild, GEK defaults");
  }
}
