package lunarviewer.mixin;

import lunarviewer.SprayHooks;
import net.minecraft.entity.living.player.PlayerInventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** While a Spray Key is held, the mouse wheel turns the spray's ghost instead of the hotbar (Lunar). */
@Mixin(PlayerInventory.class)
public class PlayerInventoryMixin {
  @Inject(method = "scrollInHotbar", at = @At("HEAD"), cancellable = true)
  private void lunarviewer$turnSpray(int direction, CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    if (SprayHooks.scrolled(direction)) ci.cancel();
  }
}
