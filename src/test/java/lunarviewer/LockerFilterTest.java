package lunarviewer;

import com.google.gson.JsonParser;
import java.util.List;
import java.util.Map;

/** Lunar's filter popover: choices in first-seen order, "every chosen" matching, Lunar's labels and swatches. */
public final class LockerFilterTest {
  private static void check(boolean value, String message) {
    if (!value) throw new AssertionError(message);
  }

  private static Assets.Entry entry(String json) {
    return new Assets.Entry(new JsonParser().parse(json).getAsJsonObject(), Map.of());
  }

  public static void main(String[] args) {
    Assets.Entry hat = entry("{\"category\":\"hat\",\"name\":\"Bunny Hat (White)\",\"resource\":\"lunar:a\","
        + "\"colors\":[\"WHITE\",\"PINK\"],\"tags\":[\"ANIMALS\"],\"animated\":false,\"scalable\":true,\"geckolibCosmetic\":true}");
    hat.sized = true;  // as if its GEK definition had been read and offered Size
    Assets.Entry aura = entry("{\"category\":\"aura\",\"name\":\"Dragon Aura (Pink)\",\"resource\":\"lunar:b\","
        + "\"colors\":[\"PINK\"],\"tags\":[\"MYTHICAL\",\"FIRE\"],\"animated\":true}");
    Assets.Entry bare = entry("{\"category\":\"cloak\",\"name\":\"Plain\",\"resource\":\"lunar:c\"}");
    List<Assets.Entry> all = List.of(hat, aura, bare);

    check(LockerFilter.colorChoices(all).equals(List.of("WHITE", "PINK")), "colours, first seen first");
    check(LockerFilter.tagChoices(all).equals(List.of("ANIMALS", "MYTHICAL", "FIRE")), "tags, first seen first");

    LockerFilter filter = new LockerFilter();
    check(!filter.active() && filter.matches(bare) && filter.matches(null), "an empty filter matches everything");
    filter.colors.add("PINK");
    check(filter.matches(hat) && filter.matches(aura) && !filter.matches(bare), "one colour");
    filter.colors.add("WHITE");
    check(filter.matches(hat) && !filter.matches(aura), "every chosen colour, not any");
    LockerFilter.toggle(filter.colors, "WHITE");
    filter.types.add(LockerFilter.Type.ANIMATED);
    check(!filter.matches(hat) && filter.matches(aura), "Animated");
    filter.types.clear();
    filter.types.add(LockerFilter.Type.SCALABLE);
    check(filter.matches(hat) && !filter.matches(aura), "Scalable: a Size option, not the catalog's flag");
    check(Assets.hasSizeOption(new JsonParser().parse("{\"cosmetic_options\":[{\"id\":\"Color\"},{\"id\":\"Size\"}]}").getAsJsonObject())
        && !Assets.hasSizeOption(new JsonParser().parse("{\"cosmetic_options\":[{\"id\":\"Color\"}]}").getAsJsonObject()), "Size option");
    filter.types.clear();
    filter.colors.clear();
    filter.tags.add("FIRE");
    check(filter.matches(aura) && !filter.matches(hat) && !filter.matches(null), "tags; no catalog data never matches");

    check(LockerFilter.label("8_BIT").equals("8 Bit") && LockerFilter.label("WHITE").equals("White"), "labels");
    check(LockerFilter.swatch("PINK") == 0xffffc0cb, "swatches");
    // Chroma: red at 0 s and 5 s; at 2.5 s halfway from CSS green to blue.
    check(LockerFilter.chroma(0) == 0xffff0000 && LockerFilter.chroma(5000) == 0xffff0000
        && LockerFilter.chroma(2500) == 0xff004080, "chroma swatch");
    System.out.println("Locker filter checks passed");
  }
}
