package lunarviewer.mixin;

import lunarviewer.CloseShortcut;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Each SDL keyboard event Pylon handles, for {@link CloseShortcut}: whether Command was held at that event. Without
 * Pylon (or if it renames the method) nothing is injected.
 */
@Pseudo
@Mixin(targets = "pl.tomgirl.pylon.window.KeyboardSdl", remap = false)
abstract class PylonKeyboardMixin {
  @Inject(method = "processKeyboardEvent", at = @At("HEAD"), require = 0, remap = false)
  private void lunarviewer$command(CallbackInfo ci) {
    CloseShortcut.keyEvent(this);
  }
}
