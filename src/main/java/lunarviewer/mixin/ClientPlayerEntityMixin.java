package lunarviewer.mixin;

import lunarviewer.Hooks;
import lunarviewer.Viewer;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientPlayerEntity.class)
abstract class ClientPlayerEntityMixin {
  // Lunar fires an event when an AbstractClientPlayer is built; its emote manager ends that player's emote.
  @Inject(method = "<init>", at = @At("RETURN"))
  private void lunarviewer$created(CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    Viewer.playerCreated((ClientPlayerEntity) (Object) this);
  }

  // An outfit's mannequin in the Locker wears the outfit's skin (Lunar's skinOverride).
  @Inject(method = "getSkinTextureLocation", at = @At("HEAD"), cancellable = true)
  private void lunarviewer$outfitSkin(CallbackInfoReturnable<net.minecraft.resource.Identifier> cir) {
    if (!lunarviewer.Viewer.on) return;
    net.minecraft.resource.Identifier skin = Hooks.lockerSkin();
    if (skin != null) cir.setReturnValue(skin);
  }

  @Inject(method = "getModelType", at = @At("HEAD"), cancellable = true)
  private void lunarviewer$outfitModel(CallbackInfoReturnable<String> cir) {
    if (!lunarviewer.Viewer.on) return;
    if (Hooks.lockerSkin() != null) cir.setReturnValue(Hooks.lockerModel());
  }
}
