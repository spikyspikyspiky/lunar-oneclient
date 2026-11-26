package lunarviewer.mixin;

import lunarviewer.Viewer;
import net.minecraft.client.renderer.EntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderer.class)
abstract class EntityRendererMixin {
  // Where Forge fires RenderWorldLastEvent: after the world, before the hand.
  @Inject(method = "renderWorldPass", at = @At(value = "INVOKE_STRING",
      target = "Lnet/minecraft/profiler/Profiler;endStartSection(Ljava/lang/String;)V", args = "ldc=hand"))
  private void lunarviewer$renderLast(int pass, float partialTicks, long finishTimeNano, CallbackInfo ci) {
    Viewer.renderWorldLast(partialTicks);
  }
}
