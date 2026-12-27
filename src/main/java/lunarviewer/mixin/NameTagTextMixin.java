package lunarviewer.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import lunarviewer.Hooks;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Moves a Lunar player's name text to make room for the logo or badge. PolyNametag's wrappers of the two draws
 * never call through, so this wrapper must be the outer one: a higher priority applies later, and the wrapper
 * applied last runs outermost.
 */
@Mixin(value = EntityRenderer.class, priority = 1100)
abstract class NameTagTextMixin {
  @WrapOperation(method = "renderNameTag(Lnet/minecraft/entity/Entity;Ljava/lang/String;DDDI)V", at = {
      @At(value = "INVOKE", target = "Lnet/minecraft/client/render/TextRenderer;draw(Ljava/lang/String;III)I", ordinal = 0),
      @At(value = "INVOKE", target = "Lnet/minecraft/client/render/TextRenderer;draw(Ljava/lang/String;III)I", ordinal = 1)})
  private int lunarviewer$shift(TextRenderer font, String text, int x, int y, int color, Operation<Integer> original,
      @Local(argsOnly = true) Entity entity, @Local(argsOnly = true) String label) {
    return original.call(font, text, lunarviewer.Viewer.on ? x + Hooks.nameTagShift(entity, label) : x, y, color);
  }
}
