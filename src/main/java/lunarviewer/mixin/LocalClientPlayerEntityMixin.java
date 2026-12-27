package lunarviewer.mixin;

import lunarviewer.Viewer;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.entity.damage.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Lunar's damage stops for your own emote: the hurt status from the server (it reaches the client as a 0-damage
 * {@code attackEntityFrom}) and a health drop ({@code damageEntity} setting your health).
 */
@Mixin(LocalClientPlayerEntity.class)
abstract class LocalClientPlayerEntityMixin {
  @Inject(method = "takeDamage", at = @At("HEAD"))
  private void lunarviewer$hurt(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
    if (!lunarviewer.Viewer.on) return;
    if (amount == 0) Viewer.stopOwnEmote();
  }

  @Inject(method = "applyDamage", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/entity/living/player/LocalClientPlayerEntity;setHealth(F)V"))
  private void lunarviewer$damaged(DamageSource source, float amount, CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    if (amount > 0) Viewer.stopOwnEmote();
  }
}
