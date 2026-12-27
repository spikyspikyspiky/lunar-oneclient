package lunarviewer;

import com.google.gson.*;
import java.util.List;
import java.util.Map;

/**
 * Lunar's per-cosmetic settings (which options an item gets), its cosmetic type switches and the nametag layout,
 * as read from Lunar's Locker code and checked side by side in stage 2.
 */
public final class CosmeticSettingsTest {
  private static void check(boolean value, String message) {
    if (!value) throw new AssertionError(message);
  }

  private static Assets.Entry entry(String category, String legacy) {
    JsonObject json = new JsonParser().parse("{\"category\":\"" + category + "\",\"resource\":\"lunar:x.png\",\"indexType\":\"model\","
        + "\"geckolibCosmetic\":false}").getAsJsonObject();
    return new Assets.Entry(json, legacy == null ? Map.of()
        : Map.of("model", LegacyModel.parse("bodywear", "model", new JsonParser().parse(legacy), "c".repeat(40))));
  }

  static com.google.gson.JsonObject json(String s) {
    return new com.google.gson.JsonParser().parse(s.replace('\'', '"')).getAsJsonObject();
  }

  public static void main(String[] args) throws Exception {
    // Cloaks: Cloth Cloak only.
    check(CosmeticOptions.of(entry("cloak", null), null).equals(List.of(CosmeticOptions.CLOTH_CLOAK)), "cloak: cloth only");
    // A legacy hat that may show over a helmet, with a height range: the helmet toggle, then Height.
    List<CosmeticOptions.Option> hat = CosmeticOptions.of(
        entry("hat", "{\"bodyPart\":\"HEAD\",\"showWithArmor\":true,\"heightOffsetRange\":[-0.1,0.3]}"), null);
    check(hat.size() == 2 && hat.get(0) instanceof CosmeticOptions.Toggle t && t.flag() == CosmeticSettings.Flag.OVER_HELMET
        && t.label().equals("Show Hat Above Helmet"), "hat: helmet toggle");
    check(hat.get(1) instanceof CosmeticOptions.Height h && h.clamp(5) == .3F && h.clamp(-5) == -.1F && h.clamp(Float.NaN) == 0,
        "hat: Height clamped to the model's range");
    // Without showWithArmor there is no armor toggle; legs map to leggings, arms to nothing.
    check(CosmeticOptions.of(entry("hat", "{\"bodyPart\":\"HEAD\"}"), null).isEmpty(), "no showWithArmor: no settings");
    check(CosmeticOptions.armorToggle("LEFT_LEG").flag() == CosmeticSettings.Flag.OVER_LEGS, "legs: leggings toggle");
    check(CosmeticOptions.armorToggle("BODY").flag() == CosmeticSettings.Flag.OVER_CHEST, "body: chestplate toggle");
    check(CosmeticOptions.armorToggle("RIGHT_ARM") == null, "arms: no armor slot");
    // Pets: Swap Arm; then the GEK model's own options, labelled from their ids.
    JsonObject gek = new JsonParser().parse("{\"cosmetic_options\":[{\"id\":\"glowColor\",\"type\":\"ENUM\",\"default\":\"red\","
        + "\"enum_values\":[\"red\",\"blue\"]},{\"type\":\"int\"}]}").getAsJsonObject();
    List<CosmeticOptions.Option> pet = CosmeticOptions.of(entry("pet", null), gek);
    check(pet.size() == 2 && pet.get(0).equals(CosmeticOptions.SWAP_ARM), "pet: Swap Arm first");
    // Lunar's label is WordUtils.capitalize over the id with '_' as spaces: camelCase isn't split.
    check(pet.get(1) instanceof CosmeticOptions.Custom c && c.label().equals("GlowColor") && c.type().equals("enum")
        && c.choices().equals(List.of("red", "blue")) && c.min() == 0 && c.max() == 100,
        "GEK option without an id is skipped; label from the id; min/max default to 0/100");
    check(CosmeticOptions.capitalize("hide Platform").equals("Hide Platform") && CosmeticOptions.capitalize("hide_platform".replace('_', ' '))
        .equals("Hide Platform"), "every word capitalised");
    // Molang reads the id's value (else the default), clamped to [min, max] with 0/100 when absent.
    JsonObject size = new JsonParser().parse("{\"id\":\"Size\",\"type\":\"float\",\"default\":3,\"molang_query\":\"option.size\"}").getAsJsonObject();
    check(CosmeticOptions.molangValue(size, null) == 3 && CosmeticOptions.molangValue(size, 250d) == 100
        && CosmeticOptions.molangValue(size, -1d) == 0 && CosmeticOptions.molangValue(size, true) == 1
        && CosmeticOptions.molangValue(size, "x") == 0, "Molang option value");
    // Auras, suits and wings have nothing to set.
    check(CosmeticOptions.of(entry("auras", null), null).isEmpty(), "aura: no settings");

    // Type switches: a child hides with its parent; Lunar parents wristwear under backpacks; classic wings.
    check(CosmeticType.of("dragon_wings").orElseThrow() == CosmeticType.WINGS, "dragon_wings are wings");
    check(CosmeticType.WRISTWEAR.parent == CosmeticType.BACKPACK, "wristwear sits under backpacks");
    LunarConfig.showHeadwear = false;
    check(!CosmeticType.HAT.shown() && !CosmeticType.HAT.switchedOff() && CosmeticType.HEADWEAR.switchedOff(), "parent hides child");
    check(!CosmeticType.shows("mask") && CosmeticType.shows("cloak") && CosmeticType.shows("unknown"), "by category");
    LunarConfig.showHeadwear = true;

    // Nametag layout: logo pads 6 and badge 5 on each side; the text moves to Lunar's x.
    Badges.Logo logo = new Badges.Logo(0x3fa9f5, 0, 1, false);
    check(new Hooks.NameTag(logo, true, false, false).pad() == 6 && new Hooks.NameTag(logo, true, false, false).shift() == 6, "logo only");
    check(new Hooks.NameTag(logo, true, true, false).pad() == 11 && new Hooks.NameTag(logo, true, true, false).shift() == 1, "logo and badge");
    check(new Hooks.NameTag(logo, false, true, false).shift() == -5, "badge only: -pad, no logo offset");

    // Lunar's skin-layer test: any non-transparent pixel in the 64x64 skin's hat area (x 32-63, y 0-15).
    java.awt.image.BufferedImage skin = new java.awt.image.BufferedImage(64, 64, java.awt.image.BufferedImage.TYPE_INT_ARGB);
    check(!SkinLayer.hasHatPixels(skin), "empty hat area");
    skin.setRGB(63, 15, 0x01000000);
    check(SkinLayer.hasHatPixels(skin), "one faint hat pixel counts");
    skin.setRGB(63, 15, 0);
    skin.setRGB(31, 0, 0xff000000);
    skin.setRGB(32, 16, 0xff000000);
    check(!SkinLayer.hasHatPixels(skin), "pixels just outside the hat area don't");
    check(!SkinLayer.hasHatPixels(new java.awt.image.BufferedImage(64, 32, java.awt.image.BufferedImage.TYPE_INT_ARGB)), "64x32 never");

    // Lunar's card displays by cosmetic type (v.b.c), and its display table (ui.osr.e.b.c).
    check(ModelDisplay.of("bandanna").orElseThrow() == ModelDisplay.HAT && ModelDisplay.of("backpack").orElseThrow() == ModelDisplay.CLOAK
        && ModelDisplay.of("neckwear").orElseThrow() == ModelDisplay.BUST && ModelDisplay.of("dragon_wings").orElseThrow() == ModelDisplay.WING
        && ModelDisplay.of("auras").orElseThrow() == ModelDisplay.DEFAULT && ModelDisplay.of("hand").orElseThrow() == ModelDisplay.ITEM, "type displays");
    check(ModelDisplay.of("pet").isEmpty() && ModelDisplay.of("shields").isEmpty() && ModelDisplay.of("wristwear").isEmpty(), "alone types");
    check(ModelDisplay.HAT.zoom == 1.35 && ModelDisplay.HAT.y == .4 && ModelDisplay.BELT.y == -.275 && ModelDisplay.CLOAK.x == .55
        && ModelDisplay.SHOES.zoom == 1.6, "display table values");
    float[][] turns = new LockerPreview.View(ModelDisplay.DUMMY, 0, 0, 100, 190, .65, 10, 5, 0, 0).turns();
    check(turns.length == 5 && turns[0][0] == 5 && turns[0][1] == 1 && turns[3][0] == 145 && turns[4][0] == 10 && turns[4][2] == 1,
        "drag pitch first, display turns, drag yaw last");
    check(Math.abs(new LockerPreview.View(ModelDisplay.DUMMY, 0, 0, 100, 190, .65).scale() - 190 / 1.9 * .9 * .65) < 1e-9, "units per block");

    // Toast text wraps at Lunar's width.
    check(Toasts.wrap("Can not emote in current state!", 291).size() == 1, "short toast is one line");
    System.out.println("CosmeticSettingsTest passed: per-cosmetic options, type switches, nametag layout, skin-layer pixels, model displays, toast wrap");
  }
}
