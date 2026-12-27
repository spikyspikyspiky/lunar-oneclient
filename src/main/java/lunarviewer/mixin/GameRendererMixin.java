package lunarviewer.mixin;

import lunarviewer.Viewer;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
  // Where Forge fires RenderWorldLastEvent: after the world, before the hand.
  @Inject(method = "render(IFJ)V", at = @At(value = "INVOKE_STRING",
      target = "Lnet/minecraft/util/profiler/Profiler;swap(Ljava/lang/String;)V", args = "ldc=hand"))
  private void lunarviewer$renderLast(int pass, float partialTicks, long finishTimeNano, CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    Viewer.renderWorldLast(partialTicks);
  }
}
