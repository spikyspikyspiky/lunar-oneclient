package lunarviewer.mixin;

import net.minecraft.client.network.PlayerInfo;
import net.minecraft.resource.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Applies a Locker skin to your own tab/player entry without rejoining. */
@Mixin(PlayerInfo.class)
public interface PlayerInfoAccessor {
  @Accessor("skinTexture") void lunarviewer$setLocationSkin(Identifier skin);
  @Accessor("modelType") void lunarviewer$setSkinType(String type);
  @Accessor("waitingForTextures") void lunarviewer$setPlayerTexturesLoaded(boolean loaded);
}
