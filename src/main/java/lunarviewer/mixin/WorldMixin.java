package lunarviewer.mixin;

import lunarviewer.Viewer;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(World.class)
abstract class WorldMixin {
  @Shadow @Final public boolean isClient;

  // Lunar's lunar$entityRemoveEvents: a player leaving the client world ends their emote.
  @Inject(method = "removeEntity", at = @At("TAIL"))
  private void lunarviewer$playerLeft(Entity entity, CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    if (isClient && entity instanceof net.minecraft.entity.living.player.PlayerEntity player) Viewer.playerLeft(player);
  }
}
