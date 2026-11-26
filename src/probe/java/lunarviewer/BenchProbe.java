package lunarviewer;

import java.io.IOException;
import java.util.UUID;
import net.minecraft.client.Minecraft;

/**
 * Test-only (separate jar, never in the release): the bench agent calls these through
 * {@code !call lunarviewer.BenchProbe <method>} to exercise rendering offline, without a Lunar account.
 * Data goes through the same entry points the Lunar websocket uses.
 */
public final class BenchProbe {
  // Catalog ids: an animated WebP cloak, a GEK hat, a GEK pet, a legacy OBJ bandanna, a GEK backpack.
  private static final int[] COSMETICS = {9691, 9642, 9697, 9619, 9626};
  private static final int EMOTE = 11;

  private static UUID self() {
    return Minecraft.getMinecraft().thePlayer.getUniqueID();
  }

  /** A cosmetics push for the local player, as SubscribeV2 delivers it, plus a Lunar logo and badge. */
  static void equip() throws IOException, ReflectiveOperationException {
    // Offline, each failed Lunar sign-in (every 60 s) clears all viewer data; hold off retries.
    java.lang.reflect.Field retry = Backend.class.getDeclaredField("retryAt");
    retry.setAccessible(true);
    retry.setLong(Viewer.backend, Long.MAX_VALUE);
    Proto.Writer push = Proto.write()
        .bytes(1, Proto.uuid(self()))
        .bytes(2, Proto.write().number(1, 0x3fa9f5).build())
        .bytes(4, Proto.write().number(1, 0).build())
        .number(7, 1);
    for (int id : COSMETICS) push.bytes(6, Proto.write().number(1, id).bytes(2, new byte[0]).build());
    Viewer.acceptCosmetics(Proto.parse(push.build()));
    Viewer.logos.put(self(), new Badges.Logo(0x3fa9f5, 0, 1));
  }

  /** Logs what the viewer holds for the local player (client.log). */
  static void dump() {
    UUID id = self();
    System.out.println("[probe] self=" + id + " tab=" + (Minecraft.getMinecraft().getNetHandler().getPlayerInfo(id) != null)
        + " logo=" + Viewer.logos.get(id) + " cosmetics=" + Viewer.cosmetics.get(id) + " outfits=" + Viewer.outfits.containsKey(id)
        + " textures=" + Assets.textures.size() + " status=" + Viewer.backend.status());
    java.util.List<Equipped> list = Viewer.cosmetics.get(id);
    if (list != null) for (Equipped e : list) System.out.println("[probe]  " + e.id + " " + Assets.catalog.get(e.id) + " loaded=" + Assets.textures.containsKey(e.id));
  }

  static void unequip() throws IOException {
    Viewer.acceptCosmetics(Proto.parse(Proto.write().bytes(1, Proto.uuid(self())).build()));
  }

  /** An emote push for the local player, as the emote service broadcasts it. */
  static void emote() throws IOException {
    LunarEmotes.allowLocalPlayback();
    LunarEmotes.use(Proto.parse(Proto.write().bytes(1, Proto.uuid(self())).number(2, EMOTE).build()));
  }

  /** true: third person facing the player; false: first person. */
  static void front(boolean on) {
    Minecraft.getMinecraft().gameSettings.thirdPersonView = on ? 2 : 0;
  }

  /** true: third person from behind (shows the cloak); false: first person. */
  static void back(boolean on) {
    Minecraft.getMinecraft().gameSettings.thirdPersonView = on ? 1 : 0;
  }

  static void debug(boolean on) {
    Minecraft.getMinecraft().gameSettings.showDebugInfo = on;
  }

  static void tab(boolean on) {
    // Vanilla draws the tab list while the key is held; hold it virtually.
    net.minecraft.client.settings.KeyBinding.setKeyBindState(Minecraft.getMinecraft().gameSettings.keyBindPlayerList.getKeyCode(), on);
  }
}
