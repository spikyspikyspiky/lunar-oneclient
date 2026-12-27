package lunarviewer.mixin;

import lunarviewer.LockerScreen;
import net.minecraft.client.gui.screen.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * OneClient's main menu is PolyPlus's lobby, a live scene it draws only while its own screen or a OneConfig screen is
 * open ({@code LobbyScene.shown}). Lunar's windowed Locker shows its menu around the window, so a Locker opened over
 * the lobby (or over OneConfig on it) counts as the screen it opened over. Optional: without PolyPlus, or if this
 * private method changes, nothing applies and the Locker keeps its plain backdrop.
 */
@Pseudo
@Mixin(targets = "org.polyfrost.polyplus.client.lobby.LobbyScene", remap = false)
abstract class LobbySceneMixin {
  @ModifyVariable(method = "shown", at = @At("STORE"), require = 0)
  private Screen lunarviewer$lockerOpener(Screen current) {
    return lunarviewer.Viewer.on ? LockerScreen.opener(current) : current;
  }

  @Inject(method = "shown", at = @At("RETURN"), require = 0)
  private void lunarviewer$lobbyShown(CallbackInfoReturnable<?> cir) {
    if (!lunarviewer.Viewer.on) return;
    if (cir.getReturnValue() != null) LockerScreen.lobbyShown();
  }
}
