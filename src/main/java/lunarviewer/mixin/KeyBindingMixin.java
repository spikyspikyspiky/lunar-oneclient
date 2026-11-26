package lunarviewer.mixin;

import lunarviewer.Viewer;
import net.minecraft.client.settings.KeyBinding;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanilla calls {@code onTick} for every key or mouse press while no screen is open. */
@Mixin(KeyBinding.class)
abstract class KeyBindingMixin {
  @Inject(method = "onTick", at = @At("HEAD"))
  private static void lunarviewer$pressed(int keyCode, CallbackInfo ci) {
    Viewer.keyPressed(keyCode);
  }
}
