package lunarviewer.mixin;

import lunarviewer.Hooks;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.client.render.entity.PlayerRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerRenderer.class)
abstract class PlayerRendererMixin {
  @Inject(method = "<init>(Lnet/minecraft/client/render/entity/EntityRenderDispatcher;Z)V", at = @At("RETURN"))
  private void lunarviewer$layers(EntityRenderDispatcher manager, boolean slim, CallbackInfo ci) {
    // Always: the layers check the switch themselves, so a game started with the mod off gets them too.
    Hooks.addLayer((PlayerRenderer) (Object) this);
  }

  @Inject(method = "renderRightArm", at = @At("RETURN"))
  private void lunarviewer$firstPersonArm(ClientPlayerEntity player, CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    Hooks.firstPersonArm((PlayerRenderer) (Object) this, player);
  }

  /** Records the partial tick; while the player emotes, Lunar's emote render replaces the whole vanilla render. */
  @Inject(method = "render(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;DDDFF)V", at = @At("HEAD"), cancellable = true)
  private void lunarviewer$partial(ClientPlayerEntity player, double x, double y, double z, float yaw, float partialTicks, CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    Hooks.partial(partialTicks);
    if (Hooks.emoteRender((PlayerRenderer) (Object) this, player, x, y, z, partialTicks)) ci.cancel();
  }
}
