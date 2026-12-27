package lunarviewer.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import lunarviewer.CloseShortcut;
import lunarviewer.Viewer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.world.ClientWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
  @Shadow public ClientWorld world;

  @Inject(method = "tick", at = @At("TAIL"))
  private void lunarviewer$tick(CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    Viewer.tick();
  }

  @Inject(method = "setWorld(Lnet/minecraft/client/world/ClientWorld;Ljava/lang/String;)V", at = @At("HEAD"))
  private void lunarviewer$unload(ClientWorld next, String message, CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    if (world != null) Viewer.worldUnloading();
  }

  /** Cmd+W and Cmd+Q don't close the game ({@link CloseShortcut}); not gated on the mod's switch. */
  @WrapOperation(method = "runGame", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/Display;isCloseRequested()Z"))
  private boolean lunarviewer$closeShortcut(Operation<Boolean> original) {
    return CloseShortcut.allow(original.call());
  }

  /** End of each frame, after the HUD, any screen and vanilla's toasts: Lunar's toasts go over everything. */
  @Inject(method = "runGame", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/pipeline/RenderTarget;unbindWrite()V", ordinal = 0))
  private void lunarviewer$toasts(CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    Viewer.renderToasts();
  }
}
