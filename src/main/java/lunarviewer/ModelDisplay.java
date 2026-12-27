package lunarviewer;

import java.util.Optional;

/**
 * Lunar's model displays ({@code ui.osr.e.b.c}): how a Locker model element frames the mannequin. Each has its
 * rotations (applied in order after the drag pitch and before the drag yaw), where the pivot sits as fractions of
 * the element ({@code x} across, {@code y} below the middle) and a zoom that multiplies the element's own. Lunar's
 * renderer ({@code ui.osr.e.c.c}) draws the model at {@code height / 1.9 * zoom} pixels per block with its feet
 * 0.95 blocks below the pivot; see {@link LockerPreview#drawModel}.
 */
enum ModelDisplay {
  FRONT(.5, 0, 1),
  BACK(.5, 0, 1, new float[] {180, 0, 1, 0}),
  DEFAULT(.5, 0, .9, Rot.X20, Rot.Y_90, new float[] {135, 0, 1, 0}),
  SUITS(.5, 0, .75, Rot.X20, Rot.Y_90, new float[] {135, 0, 1, 0}),
  HAT(.5, .4, 1.35, Rot.X20, Rot.Y_90, new float[] {135, 0, 1, 0}),
  CLOAK(.55, -.15, 1.35, Rot.X20, new float[] {135, 0, 1, 0}),
  WING(.6, 0, .8, Rot.X20, new float[] {135, 0, 1, 0}),
  SHOES(.5, -.75, 1.6, Rot.X20, Rot.Y_90, new float[] {115, 0, 1, 0}),
  BELT(.5, -.275, 1.75, Rot.X20, Rot.Y_90, new float[] {115, 0, 1, 0}),
  NECK(.5, 0, 1),
  BUST(.5, .2, 1.65, Rot.X20, Rot.Y_90, new float[] {115, 0, 1, 0}),
  DUMMY(.5, 0, .9, Rot.X20, new float[] {-180, 0, 1, 0}, new float[] {145, 0, 1, 0}),
  WRIST(.65, -.25, 2, new float[] {70.5F, 0, 1, 0}),
  ITEM(.35, 0, .9, new float[] {70.5F, 0, 1, 0});

  private static final class Rot {
    static final float[] X20 = {20, 1, 0, 0}, Y_90 = {-90, 0, 1, 0};
  }

  final double x, y, zoom;
  /** {degrees, axis x, axis y, axis z} each. */
  final float[][] rotations;

  ModelDisplay(double x, double y, double zoom, float[]... rotations) {
    this.x = x;
    this.y = y;
    this.zoom = zoom;
    this.rotations = rotations;
  }

  /** A cosmetic card's display: its type's ({@link #of}), DEFAULT for a category Lunar has no type for, or null to draw it alone. */
  static ModelDisplay card(String category) {
    return CosmeticType.of(category).isEmpty() ? DEFAULT : of(category).orElse(null);
  }

  /**
   * A cosmetic card's display, as Lunar's cosmetic types declare it ({@code v.b.c}); empty for the types Lunar draws
   * alone, without the mannequin (pets, companions, wristwear and shields), and for unknown types.
   */
  static Optional<ModelDisplay> of(String category) {
    return CosmeticType.of(category).map(type -> switch (type) {
      case CLOAK, BACKPACK -> CLOAK;
      case HEADWEAR, HAT, BANDANNA, GLASSES, MASK -> HAT;
      case BODYWEAR_UI, BODYWEAR, NECKWEAR -> BUST;
      case WINGS -> WING;
      case BELTS -> BELT;
      case SHOES -> SHOES;
      case AURAS -> DEFAULT;
      case SUITS -> SUITS;
      case ITEM, SWORD, PICKAXE, AXE, SHOVEL, HOE, HAND -> ITEM;
      case PET, COMPANION, WRISTWEAR, SHIELDS -> null;
    });
  }
}
