package lunarviewer.mixin;

import lunarviewer.Viewer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
  @Shadow public WorldClient theWorld;

  @Inject(method = "runTick", at = @At("TAIL"))
  private void lunarviewer$tick(CallbackInfo ci) {
    Viewer.tick();
  }

  @Inject(method = "loadWorld(Lnet/minecraft/client/multiplayer/WorldClient;Ljava/lang/String;)V", at = @At("HEAD"))
  private void lunarviewer$unload(WorldClient next, String message, CallbackInfo ci) {
    if (theWorld != null) Viewer.worldUnloading();
  }
}
