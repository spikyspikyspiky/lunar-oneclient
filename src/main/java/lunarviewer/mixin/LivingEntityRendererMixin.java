package lunarviewer.mixin;

import lunarviewer.Hooks;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.entity.living.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Locker mannequins never show a nametag. Answering here, before vanilla's check, also keeps the main-menu Locker
 * working: vanilla's check compares teams with the local player, which doesn't exist there.
 */
@Mixin(LivingEntityRenderer.class)
abstract class LivingEntityRendererMixin {
  @Inject(method = "shouldRenderNameTag(Lnet/minecraft/entity/living/LivingEntity;)Z", at = @At("HEAD"), cancellable = true)
  private void lunarviewer$previewName(LivingEntity entity, CallbackInfoReturnable<Boolean> cir) {
    if (!lunarviewer.Viewer.on) return;
    if (Hooks.isPreviewMannequin(entity)) cir.setReturnValue(false);
  }
}
