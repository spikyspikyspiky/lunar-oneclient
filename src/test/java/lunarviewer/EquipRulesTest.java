package lunarviewer;

import com.google.gson.JsonParser;
import java.util.List;
import java.util.Map;

/**
 * Lunar's equip rules (toggleCosmetic, decoded in stage 3): the hats.json head rule, the two-pet cap with the second
 * pet on the other shoulder, cloak/backpack exclusivity, same-type replacement, held-item materials and presets.
 */
public final class EquipRulesTest {
  private static void check(boolean value, String message) {
    if (!value) throw new AssertionError(message);
  }

  private static final Map<Integer, CosmeticCompatibility.Item> ITEMS = Map.ofEntries(
      item(857, "hat", "Santa Hat", "santa", null),
      item(862, "hat", "Santa Beard", "beard", null),
      item(1252, "hat", "Bunny Hat (White)", "bunnyhat", null),
      item(2494, "glasses", "Sun Glasses", "sunglasses", null),
      item(5535, "mask", "Landscape Mask", "mask", null),
      item(5536, "mask", "Other Mask", "mask", null),
      item(1194, "hat", "St Patrick's Beard", "beard_stpatrick", null),
      item(9003, "glasses", "BSOD Shades", "NONE", null),
      item(5709, "suits", "Fire  Elemental Suit", "NONE", "suits_full_coverage"),
      item(6461, "cloak", "White Unicorn", "NONE", null),
      item(7000, "backpack", "Backpack", "NONE", null),
      item(1049, "dragon_wings", "Orange Galaxy Wings", "NONE", null),
      item(6325, "dragon_wings", "Unicorn Wings", "NONE", "allow_all"),
      item(1, "pet", "Max", "NONE", "allow_all"),
      item(2, "pet", "Mr Shark", "NONE", "allow_all"),
      item(3, "pet", "Mrs Snake", "NONE", "allow_all"));

  private static Map.Entry<Integer, CosmeticCompatibility.Item> item(int id, String category, String name, String hat, String preset) {
    return Map.entry(id, new CosmeticCompatibility.Item(id, category, name, hat, preset, ""));
  }

  private static CosmeticCompatibility.Plan plan(int adding, List<Integer> worn, int... flipped) {
    return CosmeticCompatibility.plan(adding, worn, id -> java.util.Arrays.stream(flipped).anyMatch(f -> f == id), ITEMS::get);
  }

  public static void main(String[] args) throws Exception {
    CosmeticCompatibility.load(new JsonParser().parse(new String(java.nio.file.Files.readAllBytes(
        java.nio.file.Paths.get("tests/fixtures/compat.json")), "UTF-8")).getAsJsonObject());
    CosmeticCompatibility.loadHats(new JsonParser().parse("""
        {"santa": {"name": "santa", "compatible": ["beard"]},
         "beard": {"name": "beard", "compatible": ["any"], "exclude": ["beard_stpatrick", "mask"]},
         "bunnyhat": {"name": "bunnyhat"},
         "sunglasses": {"name": "sunglasses", "compatible": ["any"]},
         "mask": {"name": "mask", "compatible": ["any"], "exclude": ["beard", "beard_stpatrick"]},
         "beard_stpatrick": {"name": "beard_stpatrick", "compatible": ["any"], "exclude": ["mask"]}}
        """).getAsJsonObject());

    // Head items: two hats coexist only through a compatible list; different head types through "any".
    check(plan(862, List.of(857)).removed().isEmpty(), "santa lists beard");
    check(plan(1252, List.of(857)).removed().equals(List.of(857)), "two hats without a listing conflict");
    check(plan(2494, List.of(857)).removed().isEmpty(), "glasses with 'any' keep a hat");
    check(plan(1194, List.of(5535)).removed().equals(List.of(5535)), "mask and beard exclude each other");
    check(plan(5536, List.of(5535)).removed().equals(List.of(5535)), "two masks conflict");
    check(plan(9003, List.of(2494)).removed().equals(List.of(2494)), "no hats.json config means a conflict");

    // Presets (GEK items with a loaded model): the full-coverage suit removes hats, both ways.
    check(plan(5709, List.of(1252, 6461)).removed().equals(List.of(1252)), "suit removes the hat, keeps the cloak");
    check(plan(1252, List.of(5709)).removed().equals(List.of(5709)), "hat removes a full-coverage suit");

    // Cloak and backpack exclude each other; same-type items replace.
    check(plan(7000, List.of(6461)).removed().equals(List.of(6461)), "backpack replaces cloak");
    check(plan(6325, List.of(1049)).removed().equals(List.of(1049)), "wings replace wings");

    // Pets: a second pet joins on the other shoulder; a third replaces both.
    CosmeticCompatibility.Plan second = plan(2, List.of(1));
    check(second.removed().isEmpty() && second.flipShoulder(), "second pet kept, flipped");
    check(!plan(2, List.of(1), 1).flipShoulder(), "second pet goes opposite a flipped first pet");
    CosmeticCompatibility.Plan third = plan(3, List.of(1, 2), 2);
    check(third.removed().equals(List.of(1, 2)) && !third.flipShoulder(), "third pet replaces both");
    check(!plan(1, List.of()).flipShoulder(), "a lone pet isn't flipped");

    check(CosmeticCompatibility.typeName("hat").equals("Hat") && CosmeticCompatibility.typeName("dragon_wings").equals("Wings"),
        "type names");
    check(Locker.outfitName("Stage <3> Three!?").equals("Stage 3 Three!?") && Locker.outfitName("x".repeat(40)).length() == 32,
        "outfit names keep Lunar's characters, at most 32");
    System.out.println("EquipRulesTest passed: hats.json head rule, presets, cloak/backpack, pets and shoulders, outfit names");
  }
}
