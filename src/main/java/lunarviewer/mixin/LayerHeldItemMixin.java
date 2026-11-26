package lunarviewer.mixin;

import lunarviewer.Hooks;
import net.minecraft.client.renderer.entity.layers.LayerHeldItem;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LayerHeldItem.class)
abstract class LayerHeldItemMixin {
  @Inject(method = "doRenderLayer", at = @At("HEAD"), cancellable = true)
  private void lunarviewer$emote(EntityLivingBase entity, float a, float b, float c, float d, float e, float f, float g, CallbackInfo ci) {
    if (Hooks.emoteHeldItem(entity)) ci.cancel();
  }
}
