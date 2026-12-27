package lunarviewer.mixin;

import lunarviewer.Viewer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.handler.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.CustomPayloadS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPlayNetworkHandler.class)
abstract class ClientPlayNetworkHandlerMixin {
  // Lunar's w.a: a REGISTER plugin message from the server fires its server-change event (t(false)). The handler runs
  // once on the network thread (which only re-queues it) and again on the client thread.
  @Inject(method = "handleCustomPayload", at = @At("HEAD"))
  private void lunarviewer$register(CustomPayloadS2CPacket packet, CallbackInfo ci) {
    if (!lunarviewer.Viewer.on) return;
    if (Minecraft.getInstance().isOnSameThread() && "REGISTER".equals(packet.getChannel())) Viewer.serverChanged();
  }
}
