package lunarviewer;

/** Server-selected cosmetic plus the actual per-equipment visibility and fit options. */
final class Equipped {
  final int id;
  final boolean overSkin, overHelmet, overChest, overLegs, overBoots, cloth, flipArm;
  final java.util.Map<String, Object> options;
  final float heightOffset;

  Equipped(Proto p) {
    id = (int) p.num(1);
    overSkin = p.num(4) != 0;
    overHelmet = p.num(5) != 0;
    overChest = p.num(6) != 0;
    overLegs = p.num(7) != 0;
    overBoots = p.num(8) != 0;
    cloth = p.num(3) != 0;
    flipArm = p.num(10) != 0;
    heightOffset = Float.intBitsToFloat((int) p.num(9));
    try { options = java.util.Collections.unmodifiableMap(p.msg(2).struct()); }
    catch (java.io.IOException error) { throw new IllegalArgumentException("Invalid equipment options", error); }
  }
}
