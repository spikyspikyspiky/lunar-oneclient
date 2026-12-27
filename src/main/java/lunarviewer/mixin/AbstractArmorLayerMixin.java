package lunarviewer.mixin;

import lunarviewer.Hooks;
import net.minecraft.client.render.entity.layer.AbstractArmorLayer;
import net.minecraft.entity.living.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * During an emote each armor piece vanilla would draw goes on the emote model instead. The hook sits
 * where vanilla starts drawing a piece, after the stack check, and runs after other mods' handlers at
 * the same point (priority over 1000), so a piece another mod hid (HyBedWars) stays hidden.
 */
@Mixin(value = AbstractArmorLayer.class, priority = 1100)
abstract class AbstractArmorLayerMixin {
  @Inject(method = "renderArmor", at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/render/entity/layer/AbstractArmorLayer;getModel(I)Lnet/minecraft/client/render/model/Model;"), cancellable = true)
  private void lunarviewer$emote(LivingEntity entity, float a, float b, float partial, float d, float e, float f, float g, int slot, CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    if (Hooks.emoteArmor(entity, slot, partial)) ci.cancel();
  }
}
