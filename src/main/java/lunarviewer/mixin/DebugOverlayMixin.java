package lunarviewer.mixin;

import java.util.List;
import lunarviewer.Viewer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.overlay.DebugOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(DebugOverlay.class)
abstract class DebugOverlayMixin {
  @Inject(method = "getGameInfo", at = @At("RETURN"))
  private void lunarviewer$debugLine(CallbackInfoReturnable<List<String>> cir) {
    if (!lunarviewer.Viewer.on) return;
    try {
      cir.getReturnValue().add(Viewer.debugLine());
    } catch (UnsupportedOperationException immutable) {
      // Another mod returned a fixed list; skip the line rather than break F3.
    }
  }
}
