package lunarviewer;

import java.util.*;

/**
 * Lunar's Locker filter popover (Colors, Tags, Types): the choices come from the cosmetics you have, in the grid's
 * order, and a cosmetic matches when it has every chosen colour and tag and every chosen type (Animated, Scalable).
 * Lunar's swatch colour is the colour name in lower case, read as a CSS colour; "chroma" is its rainbow.
 */
final class LockerFilter {
  enum Type {
    ANIMATED("Animated", "animated"),
    SCALABLE("Scalable", "scalable");

    final String label, icon;

    Type(String label, String icon) {
      this.label = label;
      this.icon = icon;
    }
  }

  final Set<String> colors = new LinkedHashSet<>(), tags = new LinkedHashSet<>();
  final EnumSet<Type> types = EnumSet.noneOf(Type.class);

  /** A value that changes whenever the choices do (for the grid's cache). */
  int key() {
    return Objects.hash(colors, tags, types);
  }

  void clear() {
    colors.clear();
    tags.clear();
    types.clear();
  }

  boolean active() {
    return !colors.isEmpty() || !tags.isEmpty() || !types.isEmpty();
  }

  /** Lunar's q1: every chosen colour, tag and type. A cosmetic without catalog data matches only an empty filter. */
  boolean matches(Assets.Entry entry) {
    if (!active()) return true;
    if (entry == null) return false;
    return entry.colors.containsAll(colors)
        && entry.tags.containsAll(tags)
        && (!types.contains(Type.ANIMATED) || entry.animated)
        && (!types.contains(Type.SCALABLE) || Boolean.TRUE.equals(Assets.sizeOption(entry)));
  }

  static <T> void toggle(Set<T> set, T value) {
    if (!set.remove(value)) set.add(value);
  }

  /** The distinct colour names of {@code entries}, first seen first (Lunar's W1). */
  static List<String> colorChoices(List<Assets.Entry> entries) {
    Set<String> result = new LinkedHashSet<>();
    for (Assets.Entry entry : entries) if (entry != null) result.addAll(entry.colors);
    return List.copyOf(result);
  }

  /** The distinct tag names of {@code entries}, first seen first (Lunar's z1). */
  static List<String> tagChoices(List<Assets.Entry> entries) {
    Set<String> result = new LinkedHashSet<>();
    for (Assets.Entry entry : entries) if (entry != null) result.addAll(entry.tags);
    return List.copyOf(result);
  }

  /**
   * The swatch for a catalog colour: CSS's colour of that name, as Lunar's SVG circle fills it; chroma is its animated
   * gradient ({@link #chroma}).
   */
  static int swatch(String name) {
    return switch (name.toLowerCase(Locale.ROOT)) {
      case "chroma" -> chroma(System.currentTimeMillis());
      case "white" -> 0xffffffff;
      case "black" -> 0xff000000;
      case "red" -> 0xffff0000;
      case "pink" -> 0xffffc0cb;
      case "orange" -> 0xffffa500;
      case "yellow" -> 0xffffff00;
      case "green" -> 0xff008000;
      case "blue" -> 0xff0000ff;
      case "purple" -> 0xff800080;
      case "brown" -> 0xffa52a2a;
      case "grey", "gray" -> 0xff808080;
      case "silver" -> 0xffc0c0c0;
      case "gold" -> 0xffffd700;
      default -> 0xff808080;
    };
  }

  private static final int[] RAINBOW = {0xff0000, 0xffa500, 0xffff00, 0x008000, 0x0000ff, 0x4b0082, 0xee82ee, 0xff0000};

  /**
   * Lunar's chroma swatch: an SVG gradient whose two stops both animate stop-color through "red; orange; yellow;
   * green; blue; indigo; violet; red" over 5 s, so the circle is one colour moving linearly between those CSS colours.
   */
  static int chroma(long millis) {
    double t = Math.floorMod(millis, 5000L) / 5000d * (RAINBOW.length - 1);
    int i = (int) t, a = RAINBOW[i], b = RAINBOW[i + 1];
    double f = t - i;
    int color = 0xff000000;
    for (int shift = 16; shift >= 0; shift -= 8)
      color |= (int) Math.round((a >> shift & 255) + ((b >> shift & 255) - (a >> shift & 255)) * f) << shift;
    return color;
  }

  /** Lunar's label: lower case, the first underscore as a space, each word capitalised ("8_BIT" reads "8 Bit"). */
  static String label(String name) {
    String[] words = name.toLowerCase(Locale.ROOT).replaceFirst("_", " ").split(" ", -1);
    StringBuilder result = new StringBuilder();
    for (String word : words) {
      if (result.length() > 0) result.append(' ');
      result.append(word.isEmpty() ? word : Character.toUpperCase(word.charAt(0)) + word.substring(1));
    }
    return result.toString();
  }
}
