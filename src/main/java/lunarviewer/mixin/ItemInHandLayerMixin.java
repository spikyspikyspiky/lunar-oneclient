package lunarviewer.mixin;

import lunarviewer.Hooks;
import net.minecraft.client.render.entity.layer.ItemInHandLayer;
import net.minecraft.entity.living.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandLayer.class)
abstract class ItemInHandLayerMixin {
  @Inject(method = "render", at = @At("HEAD"), cancellable = true)
  private void lunarviewer$emote(LivingEntity entity, float a, float b, float c, float d, float e, float f, float g, CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    if (Hooks.emoteHeldItem(entity)) ci.cancel();
  }
}
