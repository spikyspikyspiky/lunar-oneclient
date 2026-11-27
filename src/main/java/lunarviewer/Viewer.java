package lunarviewer;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.entity.Entity;
import net.minecraft.util.Session;
import org.polyfrost.oneconfig.api.notifications.v1.Notifications;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fabric entrypoint and shared state. Game events arrive through the mixins in
 * {@code lunarviewer.mixin}, which call the static hooks below.
 */
public final class Viewer implements ClientModInitializer {
  public static final String VERSION = "0.1.0";
  /** Goes to the game log (latest.log); System.out does not reach it in OneClient. */
  static final Logger LOG = LoggerFactory.getLogger("Lunar Cosmetics");
  static final Backend backend = new Backend();
  static final Map<UUID, Badges.Logo> logos = new ConcurrentHashMap<>();
  static final Map<UUID, List<Equipped>> cosmetics = new ConcurrentHashMap<>();
  static final Set<UUID> radio = Collections.newSetFromMap(new ConcurrentHashMap<UUID, Boolean>());
  static final Map<UUID, Outfits> outfits = new ConcurrentHashMap<>();
  static volatile int ticks;
  private static boolean inWorld;
  private static final AccountWatch account = new AccountWatch();

  @Override
  public void onInitializeClient() {
    LunarConfig.INSTANCE.preload();
    Assets.loadCatalog();
    LunarSprays.initialize();
  }

  /** Whether this entity's Lunar cosmetics and emotes render; your own always do. */
  static boolean shows(Entity entity) {
    return LunarConfig.showCosmetics || entity == Minecraft.getMinecraft().thePlayer;
  }

  /** End of {@code Minecraft.runTick}. */
  public static void tick() {
    ticks++;
    checkAccount();
    LunarAudio.tick();
    LunarEmotes.tick();
    Locker.tick();
    LunarSprays.tick();
    Minecraft mc = Minecraft.getMinecraft();
    if (mc.theWorld == null || mc.thePlayer == null) {
      if (inWorld) {
        backend.stop();
        inWorld = false;
      }
      return;
    }
    if (!inWorld) {
      LunarEmotes.initialize();
      welcome();
    }
    inWorld = true;
    AnimatedLayer.tickCompanions();
    if (ticks % 5 == 0) for (Map.Entry<UUID, Outfits> entry : outfits.entrySet()) {
      List<Equipped> selected = entry.getValue().select(mc.theWorld.getPlayerEntityByUUID(entry.getKey()), radio.contains(entry.getKey()));
      List<Equipped> previous = cosmetics.put(entry.getKey(), selected);
      if (previous != selected) for (Equipped item : selected) Assets.request(item.id);
    }
    if (ticks % 20 != 0) return;
    Set<UUID> ids = new HashSet<>();
    for (NetworkPlayerInfo p : mc.getNetHandler().getPlayerInfoMap()) {
      UUID id = p.getGameProfile().getId();
      if (id != null) ids.add(id);
      if (ids.size() >= 200) break;
    }
    logos.keySet().retainAll(ids);
    cosmetics.keySet().retainAll(ids);
    outfits.keySet().retainAll(ids);
    radio.retainAll(ids);
    Assets.dropUnused();
    backend.tick(ids);
  }

  /**
   * OneClient can switch accounts in-game by replacing the session. Everything received for the
   * old account (connection, Locker, outfits, skin) is dropped and the new one signs in.
   */
  private static void checkAccount() {
    Session session = Minecraft.getMinecraft().getSession();
    String id = session == null ? null : session.getPlayerID();
    if (!account.changed(id)) return;
    LOG.info("Minecraft account changed to {}; reconnecting to Lunar", session == null ? "none" : session.getUsername());
    backend.stop();
    LunarSkins.accountChanged();
  }

  /** One-time OneConfig toast on first world join explaining where things are. */
  private static void welcome() {
    if (LunarConfig.welcomed) return;
    LunarConfig.welcomed = true;
    LunarConfig.INSTANCE.save();
    String wheel = LunarConfig.wheelKey.isBound() ? LunarConfig.wheelKey.displayName() : "your emote key";
    Notifications.info("Lunar Cosmetics", "Hold " + wheel + " for emotes. Open the Locker from the wheel or the Lunar Cosmetics page in OneConfig.");
  }

  /**
   * A key binding was pressed outside screens ({@code KeyBinding.onTick}; mouse buttons are negative).
   * Attack, use, sneak and jump cancel your emote, as in Lunar.
   */
  public static void keyPressed(int keyCode) {
    Minecraft mc = Minecraft.getMinecraft();
    if (mc.thePlayer == null || keyCode == 0 || !Locker.emoting()) return;
    if (keyCode == mc.gameSettings.keyBindAttack.getKeyCode()
        || keyCode == mc.gameSettings.keyBindUseItem.getKeyCode()
        || keyCode == mc.gameSettings.keyBindSneak.getKeyCode()
        || keyCode == mc.gameSettings.keyBindJump.getKeyCode()) Locker.stopEmote();
  }

  /** The current world is about to be replaced or unloaded. */
  public static void worldUnloading() {
    if (Minecraft.getMinecraft().thePlayer != null && Locker.emoting()) Locker.stopEmote();
    LunarEmotes.clear();
  }

  /** World render pass, after the world and before the hand (Forge's RenderWorldLastEvent). */
  public static void renderWorldLast(float partialTicks) {
    LunarSprays.render(partialTicks);
    LunarEmotes.renderEffects(partialTicks);
  }

  /** Extra F3 line. */
  public static String debugLine() {
    return "Lunar viewer: " + backend.status() + "; logos=" + logos.size() + "; textures=" + Assets.textures.size();
  }

  static void clear() {
    logos.clear();
    cosmetics.clear();
    radio.clear();
    outfits.clear();
    LunarEmotes.clear();
    Minecraft.getMinecraft().addScheduledTask(() -> { LunarSprays.clear(); LunarAudio.clear(); Locker.clear(); });
    Minecraft.getMinecraft().addScheduledTask(() -> { AnimatedLayer.clear(); ClothCape.clear(); Assets.dropUnused(); });
  }

  static void acceptLogos(Proto response, Set<UUID> requested) throws IOException {
    Map<UUID, Badges.Logo> found = new HashMap<>();
    for (byte[] b : response.all(1)) {
      Proto p = Proto.parse(b);
      UUID id = p.msg(1).uuid();
      if (requested.contains(id)) found.put(id, new Badges.Logo((int) p.msg(2).num(1), (int) p.msg(3).num(1), (int) p.num(4)));
    }
    for (UUID id : requested) {
      Badges.Logo c = found.get(id);
      if (c == null) logos.remove(id);
      else { logos.put(id, c); Badges.request(c.badge); }
    }
  }

  static void acceptCosmetics(Proto p) throws IOException {
    UUID id = p.msg(1).uuid();
    Minecraft mc = Minecraft.getMinecraft();

    Badges.Logo logo = new Badges.Logo((int) p.msg(2).num(1), (int) p.msg(4).num(1), (int) p.num(7));
    logos.put(id, logo); Badges.request(logo.badge);
    Outfits choices = new Outfits(p);
    outfits.put(id, choices);
    // Selection uses live world state on Minecraft's thread, not this websocket callback.
    mc.addScheduledTask(() -> {
      if (outfits.get(id) != choices || mc.theWorld == null) return;
      List<Equipped> selected = choices.select(mc.theWorld.getPlayerEntityByUUID(id), radio.contains(id));
      cosmetics.put(id, selected);
      for (Equipped item : selected) Assets.request(item.id);
    });
  }

  static void acceptRadio(Proto p) throws IOException {
    UUID id = p.msg(1).uuid();
    if (p.num(2) != 0) radio.add(id); else radio.remove(id);
  }
}
