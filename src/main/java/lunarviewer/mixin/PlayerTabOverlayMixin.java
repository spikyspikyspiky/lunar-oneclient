package lunarviewer.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import lunarviewer.Hooks;
import net.minecraft.client.gui.overlay.PlayerTabOverlay;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardObjective;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Lunar logos and badges in Tab, laid out as Lunar's Tab mixin does: the logo at the name's x with the name 9
 * right, the badge 1 right of the name. The name string is left alone (HyInfo and others edit it); instead the
 * name column gets room for them, and they are drawn after the whole list, so batching mods (Argentum) can't
 * paint the slot backgrounds over them. Poly+ does the same for its badges.
 */
@Mixin(PlayerTabOverlay.class)
abstract class PlayerTabOverlayMixin {
  // The name column width: the first getWidth in render() measures each player's display name.
  @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/TextRenderer;getWidth(Ljava/lang/String;)I", ordinal = 0))
  private int lunarviewer$nameWidth(TextRenderer font, String name, Operation<Integer> original, @Local PlayerInfo info) {
    return lunarviewer.Viewer.on ? original.call(font, name) + Hooks.tabIconWidth(info) : original.call(font, name);
  }

  // The spectator and normal name draws (0 is the header, 3 the footer).
  @WrapOperation(method = "render", at = {
      @At(value = "INVOKE", target = "Lnet/minecraft/client/render/TextRenderer;drawWithShadow(Ljava/lang/String;FFI)I", ordinal = 1),
      @At(value = "INVOKE", target = "Lnet/minecraft/client/render/TextRenderer;drawWithShadow(Ljava/lang/String;FFI)I", ordinal = 2)})
  private int lunarviewer$name(TextRenderer font, String name, float x, float y, int color, Operation<Integer> original, @Local PlayerInfo info) {
    if (!lunarviewer.Viewer.on) return original.call(font, name, x, y, color);
    return Hooks.tabNameEnd(info, original.call(font, name, Hooks.tabNameX(info, x, y), y, color), y);
  }

  // "Show Lunar Icons on Right" with Show Tab Icon: the head column's 9 in the column width and in the ping's x become 18.
  @ModifyConstant(method = "render", constant = {@Constant(intValue = 9, ordinal = 0), @Constant(intValue = 9, ordinal = 3)})
  private int lunarviewer$iconsOnRight(int nine) {
    return lunarviewer.Viewer.on && Hooks.tabWideHead() ? 18 : nine;
  }

  @ModifyVariable(method = "renderPing", at = @At("HEAD"), argsOnly = true, ordinal = 0)
  private int lunarviewer$pingWidth(int width, int unusedWidth, int x, int y, PlayerInfo info) {
    return lunarviewer.Viewer.on ? Hooks.tabPingWidth(info, width, x, y) : width;
  }

  @WrapMethod(method = "render", order = 2000)
  private void lunarviewer$drawIcons(int width, Scoreboard scoreboard, ScoreboardObjective objective, Operation<Void> original) {
    try {
      original.call(width, scoreboard, objective);
    } finally {
      if (lunarviewer.Viewer.on) Hooks.drawTabIcons();
    }
  }
}
