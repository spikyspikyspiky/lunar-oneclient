package lunarviewer.mixin;

import lunarviewer.Viewer;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Lunar's {@code swingItem} hook: any player's swing (attacking, placing a block) ends their emote. */
@Mixin(LivingEntity.class)
abstract class LivingEntityMixin {
  @Inject(method = "swingArm", at = @At("HEAD"))
  private void lunarviewer$swing(CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    if ((Object) this instanceof PlayerEntity player) Viewer.swung(player);
  }
}
