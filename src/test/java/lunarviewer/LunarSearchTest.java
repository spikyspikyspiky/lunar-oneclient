package lunarviewer;

import java.util.List;
import java.util.Map;

/** Lunar's Locker search: each expected list is what Lunar's own {@code le} (index5.js, run in node) returned. */
public final class LunarSearchTest {
  private static void expect(List<String> items, String query, List<String> expected) {
    List<String> got = LunarSearch.search(items, query, List::of);
    if (!got.equals(expected)) throw new AssertionError("'" + query + "': " + got + ", Lunar " + expected);
  }

  public static void main(String[] args) {
    List<String> items = List.of("Dragon Wings (Pink)", "Bunny Hat (White)", "Galaxy Wings (Orange)", "Fire Elemental Suit",
        "Snowflake Aura", "Santa Hat", "Rudolph Nose", "Max", "White Unicorn", "Small Particles", "Dragon Aura (Pink)",
        "Halo", "Angel Wings", "Sword Pack", "Top Hat");
    Map<String, List<String>> lunar = Map.ofEntries(
        Map.entry("wing", List.of("Dragon Wings (Pink)", "Galaxy Wings (Orange)", "Angel Wings")),
        Map.entry("hats", List.of("Bunny Hat (White)", "Santa Hat", "Top Hat")),  // plural "s" dropped
        Map.entry("dragn", List.of("Dragon Wings (Pink)", "Dragon Aura (Pink)")),  // one edit
        Map.entry("drgon wngs", List.of("Dragon Wings (Pink)")),
        Map.entry("pink wings", List.of("Dragon Wings (Pink)")),  // every word, any order
        Map.entry("aura pink", List.of("Dragon Aura (Pink)")),
        Map.entry("xyz", List.of()),
        Map.entry("snwflake", List.of("Snowflake Aura")),
        Map.entry("angle", List.of("Angel Wings")),  // transposition
        Map.entry("unicron", List.of("White Unicorn")),
        Map.entry("top-hat", List.of("Top Hat")),
        Map.entry("sw", List.of("Sword Pack")),
        Map.entry("  HAT ", List.of("Bunny Hat (White)", "Santa Hat", "Top Hat")),
        Map.entry("--", List.of()),
        Map.entry("whte", List.of("Bunny Hat (White)", "White Unicorn")),
        Map.entry("wngs", List.of("Dragon Wings (Pink)", "Galaxy Wings (Orange)", "Angel Wings")),  // subsequence
        Map.entry("sant hta", List.of()),
        Map.entry("partcles", List.of("Small Particles")),
        Map.entry("unicorn whit", List.of("White Unicorn")));
    lunar.forEach((query, expected) -> expect(items, query, expected));
    expect(items, "", items);
    // Fuzzy results go best first: "winged" is one transposition away, "wing" two edits.
    expect(List.of("Wizard Hat", "Wing Cape", "Wigs", "Winged Helmet", "Swing"), "wingde", List.of("Winged Helmet", "Wing Cape"));
    // Later fields count for whole-word matches but fuzzy matching only looks at the first.
    List<List<String>> jams = List.of(List.of("Sunrise", "Kevin MacLeod"), List.of("Rain", "Other Artist"));
    if (!LunarSearch.search(jams, "macleod", f -> f).equals(List.of(jams.get(0)))) throw new AssertionError("second field");
    if (!LunarSearch.search(jams, "macleud", f -> f).isEmpty()) throw new AssertionError("fuzzy uses the first field only");
    System.out.println("LunarSearchTest passed: Lunar's contains, every-word and fuzzy passes, order");
  }
}
