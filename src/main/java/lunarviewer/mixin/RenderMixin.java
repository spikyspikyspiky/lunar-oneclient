package lunarviewer.mixin;

import lunarviewer.Hooks;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Render.class)
abstract class RenderMixin {
  @Inject(method = "renderLivingLabel", at = @At("HEAD"))
  private void lunarviewer$icon(Entity entity, String label, double x, double y, double z, int distance, CallbackInfo ci) {
    Hooks.name(entity, label, x, y, z, distance);
  }
}
