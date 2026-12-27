package lunarviewer.mixin;

import net.minecraft.client.render.GameRenderer;
import net.minecraft.resource.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Lets the Locker blur the world behind it with vanilla's blur shader. */
@Mixin(GameRenderer.class)
public interface GameRendererAccessor {
  @Invoker("loadShader") void lunarviewer$loadShader(Identifier shader);
}
