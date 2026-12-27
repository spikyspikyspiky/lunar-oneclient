package lunarviewer.mixin;

import lunarviewer.Hooks;
import net.minecraft.client.gui.screen.game.inventory.SurvivalInventoryScreen;
import net.minecraft.entity.living.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Marks GUI entity draws (the inventory and the Locker's previews), which Lunar renders differently. */
@Mixin(SurvivalInventoryScreen.class)
abstract class SurvivalInventoryScreenMixin {
  @Inject(method = "renderEntity", at = @At("HEAD"))
  private static void lunarviewer$enterGui(int x, int y, int size, float mouseX, float mouseY, LivingEntity entity, CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    Hooks.gui(true);
  }

  // renderEntity places its lights here; a Locker tile turned its mannequin, so turn the lights back by as much
  // (in this frame the outer turn reads as the same turn about y).
  @Inject(method = "renderEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/platform/Lighting;turnOn()V"))
  private static void lunarviewer$lightsBefore(int x, int y, int size, float mouseX, float mouseY, LivingEntity entity, CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    Hooks.tileLights(true);
  }

  @Inject(method = "renderEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/platform/Lighting;turnOn()V", shift = At.Shift.AFTER))
  private static void lunarviewer$lightsAfter(int x, int y, int size, float mouseX, float mouseY, LivingEntity entity, CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    Hooks.tileLights(false);
  }

  @Inject(method = "renderEntity", at = @At("RETURN"))
  private static void lunarviewer$leaveGui(int x, int y, int size, float mouseX, float mouseY, LivingEntity entity, CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    Hooks.gui(false);
  }
}
