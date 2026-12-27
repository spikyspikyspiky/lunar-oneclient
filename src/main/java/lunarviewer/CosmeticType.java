package lunarviewer;

import java.util.Arrays;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * Lunar's cosmetic types, in its order, with the parent each one's show switch sits under. A type shows only when
 * its own switch and every parent's are on (Lunar's {@code canShowCosmetic}). Lunar's names match the catalog's
 * {@code category} values, except that classic wings are {@code dragon_wings}. Its dev-only type is left out.
 */
enum CosmeticType {
  CLOAK("cloak", null, "Cloaks", () -> LunarConfig.showCloak, v -> LunarConfig.showCloak = v),
  HEADWEAR("headwearui", null, "Headwear (All)", () -> LunarConfig.showHeadwear, v -> LunarConfig.showHeadwear = v),
  HAT("hat", HEADWEAR, "Hats", () -> LunarConfig.showHat, v -> LunarConfig.showHat = v),
  BANDANNA("bandanna", HEADWEAR, "Bandannas", () -> LunarConfig.showBandanna, v -> LunarConfig.showBandanna = v),
  GLASSES("glasses", HEADWEAR, "Glasses", () -> LunarConfig.showGlasses, v -> LunarConfig.showGlasses = v),
  MASK("mask", HEADWEAR, "Masks", () -> LunarConfig.showMask, v -> LunarConfig.showMask = v),
  PET("pet", null, "Pets", () -> LunarConfig.showPet, v -> LunarConfig.showPet = v),
  COMPANION("companion", null, "Companions", () -> LunarConfig.showCompanion, v -> LunarConfig.showCompanion = v),
  BODYWEAR_UI("bodywearui", null, "Bodywear (All)", () -> LunarConfig.showBodywearAll, v -> LunarConfig.showBodywearAll = v),
  BACKPACK("backpack", BODYWEAR_UI, "Backpacks", () -> LunarConfig.showBackpack, v -> LunarConfig.showBackpack = v),
  BODYWEAR("bodywear", BODYWEAR_UI, "Bodywear", () -> LunarConfig.showBodywear, v -> LunarConfig.showBodywear = v),
  NECKWEAR("neckwear", BODYWEAR_UI, "Neckwear", () -> LunarConfig.showNeckwear, v -> LunarConfig.showNeckwear = v),
  WINGS("wings", BODYWEAR_UI, "Wings", () -> LunarConfig.showWings, v -> LunarConfig.showWings = v),
  BELTS("belts", BODYWEAR_UI, "Belts", () -> LunarConfig.showBelts, v -> LunarConfig.showBelts = v),
  SHOES("shoes", BODYWEAR_UI, "Shoes", () -> LunarConfig.showShoes, v -> LunarConfig.showShoes = v),
  // Lunar parents these two under backpacks, not bodywear.
  WRISTWEAR("wristwear", BACKPACK, "Wristwear", () -> LunarConfig.showWristwear, v -> LunarConfig.showWristwear = v),
  SHIELDS("shields", BACKPACK, "Shields", () -> LunarConfig.showShields, v -> LunarConfig.showShields = v),
  AURAS("auras", null, "Auras", () -> LunarConfig.showAuras, v -> LunarConfig.showAuras = v),
  SUITS("suits", null, "Suits", () -> LunarConfig.showSuits, v -> LunarConfig.showSuits = v),
  ITEM("items", null, "Items", () -> LunarConfig.showItems, v -> LunarConfig.showItems = v),
  SWORD("sword", ITEM, "Swords", () -> LunarConfig.showSword, v -> LunarConfig.showSword = v),
  PICKAXE("pickaxe", ITEM, "Pickaxes", () -> LunarConfig.showPickaxe, v -> LunarConfig.showPickaxe = v),
  AXE("axe", ITEM, "Axes", () -> LunarConfig.showAxe, v -> LunarConfig.showAxe = v),
  SHOVEL("shovel", ITEM, "Shovels", () -> LunarConfig.showShovel, v -> LunarConfig.showShovel = v),
  HOE("hoe", ITEM, "Hoes", () -> LunarConfig.showHoe, v -> LunarConfig.showHoe = v),
  HAND("hand", ITEM, "Empty Hand Items", () -> LunarConfig.showHand, v -> LunarConfig.showHand = v);

  final String id;
  final CosmeticType parent;
  /** The plural Lunar shows in "Show ..." switches and the Locker's hidden-types list. */
  final String label;
  private final BooleanSupplier own;
  private final java.util.function.Consumer<Boolean> set;

  CosmeticType(String id, CosmeticType parent, String label, BooleanSupplier own, java.util.function.Consumer<Boolean> set) {
    this.id = id;
    this.parent = parent;
    this.label = label;
    this.own = own;
    this.set = set;
  }

  /** This type's own switch. */
  boolean own() { return own.getAsBoolean(); }

  void setOwn(boolean on) { set.accept(on); }

  /** Whether this type shows: its own switch and every parent's are on. */
  boolean shown() {
    return own.getAsBoolean() && (parent == null || parent.shown());
  }

  /** Whether this type's own switch is off, which is what Lunar's Locker lists as hidden. */
  boolean switchedOff() {
    return !own.getAsBoolean();
  }

  /** The type of a catalog category ({@code dragon_wings} is classic wings), as Lunar's {@code from}. */
  static Optional<CosmeticType> of(String category) {
    Optional<CosmeticType> known = BY_CATEGORY.get(category);
    return known != null ? known : BY_CATEGORY.computeIfAbsent(category, CosmeticType::find);
  }

  /** {@link #of} by category, filled as categories are seen (the catalog has a few dozen); it runs per item per frame. */
  private static final java.util.Map<String, Optional<CosmeticType>> BY_CATEGORY = new java.util.concurrent.ConcurrentHashMap<>();

  private static Optional<CosmeticType> find(String category) {
    if (category.equalsIgnoreCase("dragon_wings")) return Optional.of(WINGS);
    return Arrays.stream(values()).filter(type -> type.id.equalsIgnoreCase(category)).findFirst();
  }

  /**
   * Whether Lunar draws this category on a 1.8 player at all. Shields go to Lunar's held-item slot and items to none,
   * and every held-item render path returns early below Minecraft version 5 ({@code e.h.k}), so on 1.8 they're
   * never drawn on players, not even on the Locker's mannequin. Their cards still show them (see
   * {@code AnimatedLayer.drawAlone}).
   */
  static boolean drawnOn18(String category) {
    return of(category).map(type -> type != SHIELDS && type != ITEM && type.parent != ITEM).orElse(true);
  }

  /** Whether a cosmetic of this catalog category shows; unknown categories always do. */
  static boolean shows(String category) {
    return of(category).map(CosmeticType::shown).orElse(true);
  }
}
