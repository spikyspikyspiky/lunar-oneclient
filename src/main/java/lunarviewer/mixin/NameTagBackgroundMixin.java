package lunarviewer.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import lunarviewer.Hooks;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.vertex.Tesselator;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Widens a Lunar player's nametag box for the logo and badge. PolyNametag replaces vanilla's box from its own
 * wrapper of this call before calling through, so this wrapper must be the inner one: a lower priority applies
 * first, and the wrapper applied last runs outermost.
 */
@Mixin(value = EntityRenderer.class, priority = 900)
abstract class NameTagBackgroundMixin {
  @WrapOperation(method = "renderNameTag(Lnet/minecraft/entity/Entity;Ljava/lang/String;DDDI)V",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/vertex/Tesselator;end()V"))
  private void lunarviewer$widen(Tesselator tesselator, Operation<Void> original,
      @Local(argsOnly = true) Entity entity, @Local(argsOnly = true) String label) {
    if (lunarviewer.Viewer.on) Hooks.widenNameTag(tesselator.getBuffer(), entity, label);
    original.call(tesselator);
  }
}
