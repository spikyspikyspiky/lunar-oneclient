package lunarviewer.mixin;

import java.util.List;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.layer.EntityRenderLayer;
import net.minecraft.entity.living.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Lets {@code Hooks.addLayer} add the Lunar layers, and Lunar's emote render run the layers and the name label. */
@Mixin(LivingEntityRenderer.class)
public interface LivingEntityRendererAccessor {
  @Invoker("addLayer")
  <V extends net.minecraft.entity.living.LivingEntity, U extends EntityRenderLayer<V>> boolean lunarviewer$addLayer(U layer);

  @Accessor("layers")
  List<EntityRenderLayer<LivingEntity>> lunarviewer$layers();

  /** Vanilla's whole name label ({@code renderName}: the name test, distance, sneaking style, score line). */
  @Invoker("renderNameTag")
  void lunarviewer$renderNameTag(LivingEntity entity, double x, double y, double z);
}
