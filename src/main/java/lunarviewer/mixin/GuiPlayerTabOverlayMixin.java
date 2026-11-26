package lunarviewer.mixin;

import lunarviewer.Hooks;
import net.minecraft.client.gui.GuiPlayerTabOverlay;
import net.minecraft.client.network.NetworkPlayerInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GuiPlayerTabOverlay.class)
abstract class GuiPlayerTabOverlayMixin {
  @Inject(method = "getPlayerName", at = @At("RETURN"), cancellable = true)
  private void lunarviewer$mark(NetworkPlayerInfo info, CallbackInfoReturnable<String> cir) {
    cir.setReturnValue(Hooks.tab(cir.getReturnValue(), info));
  }
}
