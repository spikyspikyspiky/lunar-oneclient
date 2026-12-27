package lunarviewer;

import com.google.gson.JsonObject;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;

/**
 * Whether a cosmetic draws: the decisions Lunar makes before placing one, as functions of plain inputs, so the layers
 * and lunarDiff (which runs them against Lunar's own predicates over a matrix of states) run the same code. A layer
 * draws an item when the wearer isn't {@link #hidden}, the item is {@link #listed} and the item's own rule holds
 * ({@link #gek}, {@link #legacy}, {@link #cloak}); {@link #gekDraws} and the others spell that sum out.
 */
final class DrawRules {
  private DrawRules() {}

  /**
   * The wearer as the decisions read it: yours ({@code own}), the Locker's preview mannequin ({@code preview}, by its
   * id) or any Locker model ({@code mannequin}, {@link Hooks#isPreviewMannequin}), invisible, spectating, emoting (with
   * the emote's renderCloak and renderWings flags), whether it has a Tab entry, and the armour worn.
   */
  record Wearer(boolean own, boolean preview, boolean mannequin, boolean invisible, boolean spectator, boolean emoting,
      boolean rendersCloak, boolean rendersWings, boolean hasInfo, boolean helmet, boolean chestplate, boolean leggings, boolean boots) {
    static Wearer of(ClientPlayerEntity p) {
      java.util.UUID id = p.getUuid();
      Minecraft mc = Minecraft.getInstance();
      return new Wearer(mc.player != null && mc.player.getUuid().equals(id), LockerPreview.ID.equals(id), Hooks.isPreviewMannequin(p),
          p.isInvisible(), p.isSpectator(), LunarEmotes.rendered(id), LunarEmotes.rendersCloak(id), LunarEmotes.rendersWings(id),
          p.hasInfo(), p.getArmor(3) != null, p.getArmor(2) != null, p.getArmor(1) != null, p.getArmor(0) != null);
    }
  }

  /** The viewer's settings: Cosmetics Visibility (Everyone or Mine), Show Cloth Cloaks, and each type's Show switches. */
  record Settings(boolean everyone, boolean clothCloaks, Predicate<String> typeShown) {
    /** The current settings; the same instance while they don't change (it is read per player per frame). */
    static Settings current() {
      Settings s = last;
      boolean everyone = LunarConfig.cosmeticsVisibility == LunarConfig.EVERYONE;
      if (s.everyone != everyone || s.clothCloaks != LunarConfig.showClothCloaks)
        last = s = new Settings(everyone, LunarConfig.showClothCloaks, CosmeticType::shows);
      return s;
    }

    private static volatile Settings last = new Settings(true, true, CosmeticType::shows);
  }

  /** Whether a player's cosmetics show (Lunar's Cosmetics Visibility): yours and the preview mannequin's always. */
  static boolean showsCosmetics(boolean own, boolean preview, Settings s) {
    return s.everyone || preview || own;
  }

  /** Whether the wearer shows no cosmetics at all: invisible, spectating, or hidden by Cosmetics Visibility. */
  static boolean hidden(Wearer w, Settings s) {
    return w.invisible || w.spectator || !showsCosmetics(w.own, w.preview, s);
  }

  /**
   * Whether an item of {@code category} is among what the wearer shows: its type's Show switch (and its parents') is
   * on, unless it's the preview mannequin's or the item the Locker exempts ({@code exempt}).
   */
  static boolean listed(boolean preview, boolean exempt, String category, Settings s) {
    return preview || exempt || category == null || s.typeShown.test(category);
  }

  /**
   * A GEK cosmetic's own rule: drawn on a 1.8 player at all ({@link CosmeticType#drawnOn18}); wings (any wings-category
   * cosmetic, classic or GEK: Lunar's wing attachment, {@code e.e.a.i.b}) only with their type's Show switch on, even on
   * the Locker's models, and not mid-emote when the emote's renderWings is off; not mid-emote when its definition says
   * {@code show_during_emote: false}; no pet mid-emote; companions only beside the Locker's preview
   * ({@code besidePreview}: drawing the preview mannequin in the GUI; in the world they draw from their own pass).
   */
  static boolean gek(Wearer w, Settings s, String category, JsonObject definition, boolean besidePreview) {
    if (!CosmeticType.drawnOn18(category)) return false;
    boolean wings = CosmeticType.of(category).filter(t -> t == CosmeticType.WINGS).isPresent();
    if (wings && (!s.typeShown.test(category) || w.emoting && !w.rendersWings)) return false;
    if (w.emoting && definition.has("show_during_emote") && !definition.get("show_during_emote").getAsBoolean()) return false;
    if (w.emoting && category.equals("pet")) return false;
    return !AnimatedCosmetic.text(definition, "type", "").equals("companion") || besidePreview;
  }

  /**
   * A legacy (OBJ) cosmetic's own rule: mid-emote only headwear-type items and BODY-part items draw; with armour in its
   * body part's slot it draws only if its definition allows it ({@code showWithArmor}) and the player chose to wear it
   * over that piece.
   */
  static boolean legacy(Wearer w, String category, LegacyModel legacy, CosmeticSettings item) {
    String part = legacy.bodyPart();
    if (w.emoting && !LegacyLayer.hatType(category) && !part.equals("BODY")) return false;
    boolean allowed = legacy.showWithArmor();
    return switch (part) {
      case "HEAD" -> !w.helmet || allowed && item.overHelmet();
      case "BODY" -> !w.chestplate || allowed && item.overChest();
      case "RIGHT_LEG", "LEFT_LEG" -> !w.leggings || allowed && item.overLegs();
      default -> true; // Lunar's arm parts have no armour slot
    };
  }

  enum Cloak { NONE, STATIC, CLOTH }

  /**
   * A cloak's own rule: none mid-emote when the emote's renderCloak is off; cloth with its Cloth Cloak option unless
   * Show Cloth Cloaks is off; otherwise static, which needs the player's Tab entry (Lunar's LayerCape reads
   * {@code hasPlayerInfo}), except on the Locker's models.
   */
  static Cloak cloak(Wearer w, Settings s, CosmeticSettings item) {
    if (w.emoting && !w.rendersCloak) return Cloak.NONE;
    if (cloth(item, s)) return Cloak.CLOTH;
    return w.hasInfo || w.mannequin ? Cloak.STATIC : Cloak.NONE;
  }

  /** Whether a cloak draws as cloth: its own Cloth Cloak option, unless Show Cloth Cloaks is off (for everyone). */
  static boolean cloth(CosmeticSettings item, Settings s) {
    return item.cloth() && s.clothCloaks;
  }

  /**
   * A GEK cosmetic in first person (Lunar's hand handler, {@code v.b.c.c}, for 1.8's right arm): its
   * {@code render_first_person} (always both arms for a definition of type suits), no {@code item_render_type}, mid-emote
   * only with {@code show_during_emote} and never a pet, and a single-arm one only on the arm Swap Arm picks (the right
   * one when it's off).
   */
  static boolean firstPerson(Wearer w, Settings s, String category, JsonObject definition, CosmeticSettings item) {
    if (hidden(w, s) || !listed(w.preview, false, category, s) || !CosmeticType.drawnOn18(category)) return false;
    String mode = firstPersonMode(definition);
    if (mode.equals("NONE") || !AnimatedCosmetic.text(definition, "item_render_type", "NONE").equals("NONE")) return false;
    if (w.emoting && (category.equals("pet") || definition.has("show_during_emote") && !definition.get("show_during_emote").getAsBoolean()))
      return false;
    return !mode.equals("SINGLE_ARM") || !item.flipArm();
  }

  /** A definition's {@code render_first_person}: NONE, SINGLE_ARM or DOUBLE_ARM, always DOUBLE_ARM for type suits. */
  static String firstPersonMode(JsonObject definition) {
    return AnimatedCosmetic.text(definition, "type", "").equals("suits") ? "DOUBLE_ARM" : AnimatedCosmetic.text(definition, "render_first_person", "NONE");
  }

  /**
   * Whether an item of {@code category} still shows when a cloak shows too: Lunar's cosmetics holder keeps its backpack
   * slot only while its cloak slot is empty ({@code e.f.a$a.Ej}), so no backpack does.
   */
  static boolean withCloak(String category) {
    return CosmeticType.of(category).filter(t -> t == CosmeticType.BACKPACK).isEmpty();
  }

  /** The whole decision for a GEK cosmetic on a player. */
  static boolean gekDraws(Wearer w, Settings s, String category, JsonObject definition) {
    return !hidden(w, s) && listed(w.preview, false, category, s) && gek(w, s, category, definition, false);
  }

  /** The whole decision for a legacy cosmetic on a player. */
  static boolean legacyDraws(Wearer w, Settings s, String category, LegacyModel legacy, CosmeticSettings item) {
    return !hidden(w, s) && listed(w.preview, false, category, s) && legacy(w, category, legacy, item);
  }

  /**
   * The whole decision for a cloak on a player. Lunar's cloak paths check invisibility themselves, and only the cloth
   * renderer skips spectators ({@code v.b.b.e.a}); the static one, vanilla's LayerCape with Lunar's mixin, doesn't.
   */
  static Cloak cloakDraws(Wearer w, Settings s, CosmeticSettings item) {
    if (w.invisible || !showsCosmetics(w.own, w.preview, s) || !listed(w.preview, false, "cloak", s)) return Cloak.NONE;
    Cloak kind = cloak(w, s, item);
    return kind == Cloak.CLOTH && w.spectator ? Cloak.NONE : kind;
  }
}
