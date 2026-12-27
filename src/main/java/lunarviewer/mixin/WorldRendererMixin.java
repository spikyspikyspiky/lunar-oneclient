package lunarviewer.mixin;

import lunarviewer.Viewer;
import net.minecraft.client.render.Culler;
import net.minecraft.client.render.world.WorldRenderer;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WorldRenderer.class)
abstract class WorldRendererMixin {
  // Where Lunar draws its submitted cosmetics (lunar$drawSubmits): after the block entities, before the mining
  // progress, with fog, the lightmap and the item lighting on, and before translucent terrain.
  @Inject(method = "renderEntities", at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/render/world/WorldRenderer;setupMiningProgressState()V"))
  private void lunarviewer$drawSubmits(Entity camera, Culler culler, float partialTicks, CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    Viewer.renderSubmits(partialTicks);
  }
}
