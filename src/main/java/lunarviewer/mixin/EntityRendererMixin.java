package lunarviewer.mixin;

import lunarviewer.Hooks;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Lunar's nametag logo and badge, drawn in the label's own matrix after any mod that cancels the nametag has
 * returned. The wider box and the text shift are {@link NameTagBackgroundMixin} and {@link NameTagTextMixin}.
 */
@Mixin(EntityRenderer.class)
abstract class EntityRendererMixin {
  // After the see-through name draw (depth test off): Lunar's 0.15-alpha pass.
  @Inject(method = "renderNameTag(Lnet/minecraft/entity/Entity;Ljava/lang/String;DDDI)V",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/TextRenderer;draw(Ljava/lang/String;III)I", ordinal = 0, shift = At.Shift.AFTER))
  private void lunarviewer$seeThroughIcons(Entity entity, String label, double x, double y, double z, int distance, CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    Hooks.nameTagAdditions(entity, label, ((EntityRenderer<?>) (Object) this).getTextRenderer(), true);
  }

  // Before the opaque, depth-tested name draw: Lunar's full-alpha pass.
  @Inject(method = "renderNameTag(Lnet/minecraft/entity/Entity;Ljava/lang/String;DDDI)V",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/TextRenderer;draw(Ljava/lang/String;III)I", ordinal = 1))
  private void lunarviewer$icons(Entity entity, String label, double x, double y, double z, int distance, CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    Hooks.nameTagAdditions(entity, label, ((EntityRenderer<?>) (Object) this).getTextRenderer(), false);
  }

  /**
   * The Locker's preview mannequin has no nametag (vanilla drew "Locker Preview" over every tile); an emoting player
   * has only the emote label ({@code Hooks.emoteLabel}).
   */
  @Inject(method = "renderNameTag(Lnet/minecraft/entity/Entity;Ljava/lang/String;DDDI)V", at = @At("HEAD"), cancellable = true)
  private void lunarviewer$previewName(Entity entity, String label, double x, double y, double z, int distance, CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    if (Hooks.isPreviewMannequin(entity) || Hooks.hideEmotingLabel(entity)) ci.cancel();
  }
}
