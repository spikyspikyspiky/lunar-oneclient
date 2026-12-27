package lunarviewer.mixin;

import net.minecraft.client.render.model.Box;
import net.minecraft.client.render.model.Polygon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A model box's faces, for {@code ModelBuffer}. */
@Mixin(Box.class)
public interface BoxAccessor {
  @Accessor("faces") Polygon[] lunarviewer$faces();
}
