package lunarviewer.mixin;

import lunarviewer.Hooks;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.entity.layer.CapeLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Skips the cape layer for players wearing a Lunar cape, so only the Lunar cape draws.
 * LegacyWaveyCapes replaces this method's body from its own HEAD inject (priority 1000). HEAD callbacks
 * run in the order mixins apply, lowest priority first, so 500 makes this check run before it.
 */
@Mixin(value = CapeLayer.class, priority = 500)
abstract class CapeLayerMixin {
  @Inject(method = "render(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;FFFFFFF)V", at = @At("HEAD"), cancellable = true)
  private void lunarviewer$lunarCape(ClientPlayerEntity player, float a, float b, float c, float d, float e, float f, float g, CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    if (Hooks.customCape(player)) ci.cancel();
  }
}
