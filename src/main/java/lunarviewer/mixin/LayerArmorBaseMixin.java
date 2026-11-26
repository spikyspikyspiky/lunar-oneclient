package lunarviewer.mixin;

import lunarviewer.Hooks;
import net.minecraft.client.renderer.entity.layers.LayerArmorBase;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Emotes draw armor on the emote model, so the vanilla armor layer steps aside. */
@Mixin(LayerArmorBase.class)
abstract class LayerArmorBaseMixin {
  @Inject(method = "doRenderLayer", at = @At("HEAD"), cancellable = true)
  private void lunarviewer$emote(EntityLivingBase entity, float a, float b, float c, float d, float e, float f, float g, CallbackInfo ci) {
    if (Hooks.emoteArmor(entity)) ci.cancel();
  }
}
