package lunarviewer.mixin;

import lunarviewer.Hooks;
import net.minecraft.client.render.entity.layer.WornSkullLayer;
import net.minecraft.entity.living.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** During an emote the worn block or skull is drawn on the emote's head bone instead. */
@Mixin(WornSkullLayer.class)
abstract class WornSkullLayerMixin {
  @Inject(method = "render", at = @At("HEAD"), cancellable = true)
  private void lunarviewer$emote(LivingEntity entity, float a, float b, float c, float d, float e, float f, float g, CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    if (Hooks.emoting(entity)) ci.cancel();
  }
}
