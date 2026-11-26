package lunarviewer.mixin;

import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.client.renderer.entity.layers.LayerRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Lets {@code Hooks.addLayer} add the Lunar layers to player renderers. */
@Mixin(RendererLivingEntity.class)
public interface RendererLivingEntityAccessor {
  @Invoker("addLayer")
  <V extends net.minecraft.entity.EntityLivingBase, U extends LayerRenderer<V>> boolean lunarviewer$addLayer(U layer);
}
