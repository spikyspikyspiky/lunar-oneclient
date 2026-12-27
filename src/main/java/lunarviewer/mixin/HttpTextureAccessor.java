package lunarviewer.mixin;

import java.awt.image.BufferedImage;
import net.minecraft.client.render.texture.HttpTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A downloaded skin's state, for Lunar's "modern skin" test that picks the emote mesh ({@code LunarEmotes#bodyModel}). */
@Mixin(HttpTexture.class)
public interface HttpTextureAccessor {
  @Accessor("uploaded") boolean lunarviewer$uploaded();
  @Accessor("image") BufferedImage lunarviewer$image();
}
