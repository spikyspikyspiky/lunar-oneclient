package lunarviewer;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import org.polyfrost.oneconfig.api.commands.v1.factories.annotated.Command;
import org.polyfrost.oneconfig.api.commands.v1.factories.annotated.Handler;
import org.polyfrost.oneconfig.api.platform.v1.Platform;

/**
 * {@code /lunarviewer}: lists equipped data already received for nearby players.
 * {@code locker} and {@code settings} open the Locker and the OneConfig page.
 */
@Command(value = {"lunarviewer", "lunar"}, description = "Lunar Cosmetics")
final class ViewerCommand {
  @Handler(description = "Show Lunar cosmetics of nearby players")
  private static void main() {
    list(null);
  }

  @Handler(description = "Show one nearby player's Lunar cosmetics")
  private static void player(String name) {
    list(name);
  }

  @Handler(description = "Open the Lunar Locker")
  private static void locker() {
    // Chat closes after the command runs; open on the next tick.
    Minecraft.getMinecraft().addScheduledTask(LunarConfig::openLocker);
  }

  @Handler(description = "Open Lunar Cosmetics settings")
  private static void settings() {
    Minecraft.getMinecraft().addScheduledTask(LunarConfig::openPage);
  }

  private static void list(String name) {
    Minecraft mc = Minecraft.getMinecraft();
    if (mc.theWorld == null || mc.thePlayer == null) return;
    List<EntityPlayer> players = new ArrayList<>(mc.theWorld.playerEntities);
    players.sort(Comparator.comparingDouble(p -> p.getDistanceSqToEntity(mc.thePlayer)));
    int shown = 0;
    for (EntityPlayer player : players) {
      if (name != null && !player.getName().equalsIgnoreCase(name)) continue;
      List<Equipped> items = Viewer.cosmetics.get(player.getUniqueID());
      if (items == null || items.isEmpty()) continue;
      List<String> names = new ArrayList<>();
      for (Equipped item : items) {
        Assets.Entry entry = Assets.catalog.get(item.id);
        names.add((entry == null ? "Unknown " + item.id : entry.name) + (Assets.textures.containsKey(item.id) ? "" : " (loading)"));
      }
      say("§b" + player.getName() + "§7 (" + (int) player.getDistanceToEntity(mc.thePlayer) + "m): §f" + String.join(", ", names));
      if (++shown >= 8) break;
    }
    if (shown == 0) say("No equipped Lunar cosmetics received for those nearby players yet. Status: " + Viewer.backend.status());
  }

  private static void say(String message) {
    Platform.compatibility().displayChatMessage(message);
  }
}
