package lunarviewer.mixin;

import lunarviewer.Hooks;
import lunarviewer.SkinVisibility;
import net.minecraft.client.render.model.entity.PlayerModel;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hides skin parts covered by cosmetics; the Locker's highlight pass skips the body (emotes draw in Hooks.emoteRender). */
@Mixin(PlayerModel.class)
abstract class PlayerModelMixin {
  @Inject(method = "render", at = @At("HEAD"), cancellable = true)
  private void lunarviewer$before(Entity entity, float limb, float amount, float age, float yaw, float pitch, float scale, CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    PlayerModel self = (PlayerModel) (Object) this;
    SkinVisibility.before(self, entity);
    if (Hooks.emote(entity)) {
      SkinVisibility.after(self);
      ci.cancel();
    }
  }

  @Inject(method = "render", at = @At("RETURN"))
  private void lunarviewer$after(Entity entity, float limb, float amount, float age, float yaw, float pitch, float scale, CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    SkinVisibility.after((PlayerModel) (Object) this);
  }
}
