package lunarviewer.mixin;

import net.minecraft.client.render.model.Polygon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Whether a face's normal is negated, for {@code ModelBuffer}. */
@Mixin(Polygon.class)
public interface PolygonAccessor {
  @Accessor("flipNormal") boolean lunarviewer$flipNormal();
}
