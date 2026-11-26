package lunarviewer.mixin;

import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Applies a Locker skin to your own tab/player entry without rejoining. */
@Mixin(NetworkPlayerInfo.class)
public interface NetworkPlayerInfoAccessor {
  @Accessor("locationSkin") void lunarviewer$setLocationSkin(ResourceLocation skin);
  @Accessor("skinType") void lunarviewer$setSkinType(String type);
  @Accessor("playerTexturesLoaded") void lunarviewer$setPlayerTexturesLoaded(boolean loaded);
}
