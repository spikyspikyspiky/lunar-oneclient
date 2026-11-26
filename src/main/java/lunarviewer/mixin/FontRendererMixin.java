package lunarviewer.mixin;

import lunarviewer.Hooks;
import net.minecraft.client.gui.FontRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Draws the Lunar icon for tab names carrying the {@code Hooks.tab} marker. */
@Mixin(FontRenderer.class)
abstract class FontRendererMixin {
  @Inject(method = "getStringWidth", at = @At("HEAD"), cancellable = true)
  private void lunarviewer$width(String text, CallbackInfoReturnable<Integer> cir) {
    if (Hooks.marked(text)) cir.setReturnValue(Hooks.width((FontRenderer) (Object) this, text));
  }

  @Inject(method = "drawString(Ljava/lang/String;FFIZ)I", at = @At("HEAD"), cancellable = true)
  private void lunarviewer$draw(String text, float x, float y, int color, boolean shadow, CallbackInfoReturnable<Integer> cir) {
    if (Hooks.marked(text)) cir.setReturnValue(Hooks.text((FontRenderer) (Object) this, text, x, y, color, shadow));
  }
}
