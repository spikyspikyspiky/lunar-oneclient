package lunarviewer;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Session;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.entity.Entity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fabric entrypoint and shared state. Game events arrive through the mixins in
 * {@code lunarviewer.mixin}, which call the static hooks below.
 */
public final class Viewer implements ClientModInitializer {
  /** Goes to the game log (latest.log); System.out does not reach it in OneClient. */
  static final Logger LOG = LoggerFactory.getLogger("Lunar Cosmetics");
  /**
   * {@code -Dlunarviewer.logRequests=true} logs each outgoing request's kind and target (never headers or bodies),
   * and a few events the parity harness can't see, such as an emote soundtrack starting over.
   */
  private static final boolean LOG_REQUESTS = Boolean.getBoolean("lunarviewer.logRequests");

  static void logRequest(String what) {
    if (LOG_REQUESTS) LOG.info("Request: {}", what);
  }

  static void trace(String what) {
    if (LOG_REQUESTS) LOG.info("Trace: {}", what);
  }
  static final Backend backend = new Backend();
  static final Map<UUID, Badges.Logo> logos = new ConcurrentHashMap<>();
  /** Players whose radio is playing (PlayerRadioPush), for the {@code is_radio_playing} animation flag. */
  static final Set<UUID> radio = Collections.newSetFromMap(new ConcurrentHashMap<UUID, Boolean>());
  static final Map<UUID, List<Equipped>> cosmetics = new ConcurrentHashMap<>();
  static volatile int ticks;
  /**
   * The master switch ({@link ModSwitch}, on the mod's OneConfig card): the first thing every mixin, layer and per-frame
   * or per-tick hook reads. Written on the client thread by {@link #switchTo}; volatile for the loader and network
   * threads, which check it before each request.
   */
  public static volatile boolean on = true;

  /** What every request fails with while the mod is switched off. Thrown before any connection is made. */
  static IOException switchedOff() {
    return new IOException("Lunar Cosmetics is switched off");
  }
  private static boolean inWorld;
  private static final AccountWatch account = new AccountWatch();

  @Override
  public void onInitializeClient() {
    MediaReaderRepair.run();
    LunarConfig.INSTANCE.preload();
    on = LunarConfig.masterSwitch;
    AssetFiles.initialize(Minecraft.getInstance().gameDir);
    ClientVersion.initialize(Minecraft.getInstance().gameDir.toPath().resolve("config/lunarviewer"));
    javax.imageio.ImageIO.scanForPlugins();
    new Updater("spikyspikyspiky/lunar-oneclient", "lunarviewer", "Lunar Cosmetics", LOG, text -> Toasts.show(text, true),
        () -> LunarConfig.autoUpdate && on).start();
  }

  /**
   * Whether this player's cosmetics show (Lunar's Cosmetics Visibility): yours always, and so do the Locker
   * mannequin's; other players' unless the setting is Mine.
   */
  static boolean showsCosmetics(UUID player) {
    return DrawRules.showsCosmetics(own(player), LockerPreview.ID.equals(player), DrawRules.Settings.current());
  }

  /** Whether this player's emotes (and their sounds) show: Lunar's Emotes switch covers you and others. */
  static boolean showsEmotes(UUID player) {
    return LunarConfig.showEmotes || LockerPreview.ID.equals(player);
  }

  /** Whether sprays placed by this player show (Lunar's Sprays switch and Sprays Render Mode). */
  static boolean showsSprays(UUID owner) {
    return LunarConfig.showSprays && (LunarConfig.sprayVisibility == LunarConfig.EVERYONE || own(owner));
  }

  private static boolean own(UUID player) {
    Minecraft mc = Minecraft.getInstance();
    return mc.player != null && mc.player.getUuid().equals(player);
  }

  /**
   * What this player shows of their equipped cosmetics: null when their cosmetics are hidden, otherwise the
   * equipped items whose type is switched on (Lunar hides those types on your own player too). The Locker's
   * item tiles show everything, and its loadout preview always shows the selected item ({@link LockerPreview#exempt}).
   * Null too when they wear nothing: most players, so every per-player-per-frame caller asks this first and stops there.
   * The Badlion and Dawn mods call it by reflection, so its signature stays.
   */
  static List<Equipped> visible(UUID player) {
    if (!on) return null;
    List<Equipped> all = cosmetics.get(player);
    if (all == null || all.isEmpty() || !showsCosmetics(player)) return null;
    DrawRules.Settings settings = DrawRules.Settings.current();
    // What this frame and tick already answered, while the equipped list, exempt item and settings are the same.
    long stamp = ((long) frames << 32) ^ ticks;
    Shown known = shownCache.get(player);
    if (known != null && known.all == all && known.exempt == LockerPreview.exempt && known.settings == settings && known.stamp == stamp)
      return known.shown;
    boolean preview = LockerPreview.ID.equals(player);
    // Plain loops, and the list itself when nothing is left out: this runs several times per player per frame.
    boolean allListed = true, cloak = false, backpack = false;
    for (Equipped item : all) {
      String category = category(item);
      if (!DrawRules.listed(preview, item.id == LockerPreview.exempt, category, settings)) allListed = false;
      else if ("cloak".equals(category)) cloak = true;
      else if (category != null && !DrawRules.withCloak(category)) backpack = true;
    }
    if (allListed && !(cloak && backpack)) {
      shownCache.put(player, new Shown(all, LockerPreview.exempt, settings, stamp, all));
      return all;
    }
    List<Equipped> shown = new ArrayList<>(all.size());
    for (Equipped item : all) {
      String category = category(item);
      if (!DrawRules.listed(preview, item.id == LockerPreview.exempt, category, settings)) continue;
      // No backpack beside a cloak (DrawRules.withCloak).
      if (cloak && category != null && !DrawRules.withCloak(category)) continue;
      shown.add(item);
    }
    shown = Collections.unmodifiableList(shown);
    shownCache.put(player, new Shown(all, LockerPreview.exempt, settings, stamp, shown));
    return shown;
  }

  private record Shown(List<Equipped> all, int exempt, DrawRules.Settings settings, long stamp, List<Equipped> shown) {}
  private static final Map<UUID, Shown> shownCache = new ConcurrentHashMap<>();

  /** An equipped item's catalog category, or null when the catalog doesn't have it yet. */
  private static String category(Equipped item) {
    Assets.Entry entry = Assets.catalog.get(item.id);
    return entry == null ? null : entry.category;
  }

  /**
   * End of {@code Minecraft.tick}. As Lunar's game, the mod connects to Lunar as soon as there's a session (the main
   * menu included) and stays connected across worlds; leaving a world only unsubscribes its players.
   */
  public static void tick() {
    if (!on) return;
    ticks++;
    shownCache.clear();
    Backend.readGlExtensions();
    checkAccount();
    Catalog.tick();
    LunarAudio.tick();
    LunarEmotes.tick();
    EmoteCamera.tick();
    Locker.tick();
    LunarSprays.tick();
    Minecraft mc = Minecraft.getInstance();
    if (mc.world == null || mc.player == null) {
      if (inWorld) {
        serverChanged();
        world = null;
        inWorld = false;
      }
      if (mc.getSession() != null) backend.tick(Set.of());
      return;
    }
    if (!inWorld) LunarEmotes.initialize();
    inWorld = true;
    AnimatedLayer.tickCompanions();
    ClothCape.tick();
    if (mc.world != world) {
      if (world != null) backend.worldReplaced();
      world = mc.world;
    }
    if (ticks % 20 == 0) Assets.dropUnused();
    backend.tick(subscribable(mc));
  }

  /**
   * Lunar's server-change event ({@code g.a.h.t}). It fires on connecting to a server, on leaving one (singleplayer
   * included) and on a REGISTER plugin message, never on a respawn or dimension change. The subscription manager queues
   * everyone for unsubscribing ({@link Subscriptions#serverChanged}), and {@code u.h.i} drops every other player's
   * record: logo, badge and radio state. Worn cosmetics live elsewhere ({@code u.h.z}) and stay until an account
   * switch. Connecting needs no handling here: leaving already ran it.
   */
  public static void serverChanged() {
    backend.serverChanged();
    UUID self = self();
    logos.keySet().removeIf(id -> !id.equals(self));
    radio.removeIf(id -> !id.equals(self));
  }

  private static UUID self() {
    Session session = Minecraft.getInstance().getSession();
    return session == null ? null : session.getProfile().getId();
  }

  /** The world {@link #tick} last saw; a different one while in a world means a respawn or dimension change. */
  private static Object world;

  /** Player entities Lunar subscribes to: everyone in your world but you and NPCs ({@link Subscriptions#npc}). */
  private static Set<UUID> subscribable(Minecraft mc) {
    Set<UUID> ids = new HashSet<>();
    for (Object entity : mc.world.players)
      if (entity instanceof net.minecraft.entity.living.player.PlayerEntity player && player != mc.player) {
        net.minecraft.scoreboard.team.AbstractTeam team = player.getScoreboardTeam();
        if (!Subscriptions.npc(player.getUuid(), player.getGameProfile().getName(), team == null ? null : team.getName()))
          ids.add(player.getUuid());
      }
    return ids;
  }

  /**
   * Lunar's {@code u.h.i.removePlayer} after unsubscribing: their logo, badge and radio state go. Worn cosmetics stay
   * ({@code u.h.z} only loses a player through Apollo or the Locker's mannequins), and sprays go when the entity
   * leaves the world ({@link #playerLeft}).
   */
  static void removePlayer(UUID id) {
    logos.remove(id);
    radio.remove(id);
  }

  /**
   * OneClient can switch accounts in-game by replacing the session. The connection, outfits, skin and everyone's worn
   * cosmetics go at once and the new account signs in; the rest of the old Locker stays until its Logins arrive.
   */
  private static void checkAccount() {
    Session session = Minecraft.getInstance().getSession();
    String id = session == null ? null : session.getUuid();
    if (!account.changed(id)) return;
    LOG.info("Minecraft account changed to {}; reconnecting to Lunar", session == null ? "none" : session.getUsername());
    backend.stop();
    // Lunar's account switch (client.a) empties u.h.i and u.h.z: every logo, radio state and worn cosmetic.
    cosmetics.clear();
    radio.clear();
    Locker.accountChanged();
    LunarSkins.accountChanged();
  }

  /** The current world is about to be replaced or unloaded. */
  public static void worldUnloading() {
    if (Minecraft.getInstance().player != null && Locker.emoting()) Locker.stopEmote();
    LunarEmotes.clear();
  }

  /**
   * A player swung their arm (attacking, placing a block, or another player's animation packet). Lunar ends that
   * player's emote; yours also tells the server.
   */
  public static void swung(net.minecraft.entity.living.player.PlayerEntity player) {
    Minecraft mc = Minecraft.getInstance();
    if (player == mc.player) stopOwnEmote();
    else LunarEmotes.interrupt(player.getUuid());
  }

  /**
   * A player left the client world (Lunar's player-removed event {@code q}): their emote and its sound end, and the
   * sprays they placed go ({@code u.h.J}), yours included (respawning removes your old player entity). Your own emote
   * goes through {@link Locker#stopEmote}, which tells the server if it was playing, as Lunar does.
   */
  public static void playerLeft(net.minecraft.entity.living.player.PlayerEntity player) {
    Minecraft mc = Minecraft.getInstance();
    if (player == mc.player) stopOwnEmote();
    else LunarEmotes.interrupt(player.getUuid());
    LunarSprays.removePlayer(player.getUuid());
  }

  /**
   * A player entity was built in the current world (Lunar's AbstractClientPlayer event): an emote kept for that
   * player ends here, so a looping one doesn't resume silently when they come back into view. Nothing is sent.
   */
  public static void playerCreated(net.minecraft.client.entity.living.player.ClientPlayerEntity player) {
    Minecraft mc = Minecraft.getInstance();
    if (mc.world == null || player.world != mc.world) return;
    LunarEmotes.interrupt(player.getUuid());
    if (mc.getSession() != null && player.getUuid().equals(mc.getSession().getProfile().getId())) Locker.forgetEmote();
  }

  /** You swung, were hurt or took damage: Lunar ends your emote. */
  public static void stopOwnEmote() {
    if (Minecraft.getInstance().player != null && Locker.emoting()) Locker.stopEmote();
  }

  /** Inside the world's entity pass, where Lunar draws its submitted cosmetics: companions. */
  public static void renderSubmits(float partialTicks) {
    if (!on) return;
    GlGuard.run("companions", () -> AnimatedLayer.renderCompanions(partialTicks));
  }

  /** World render pass, after the world and before the hand (Forge's RenderWorldLastEvent). */
  public static void renderWorldLast(float partialTicks) {
    if (!on) return;
    GlGuard.run("sprays", () -> LunarSprays.render(partialTicks));
    GlGuard.run("emote effects", () -> LunarEmotes.renderEffects(partialTicks));
    GlGuard.worldDone();
  }

  private static int frames;

  /** Frames drawn so far (counted at the end of each frame). */
  static int frames() {
    return frames;
  }

  /** End of each frame. */
  public static void renderToasts() {
    if (!on) return;
    frames++;
    Toasts.render();
  }

  /** Extra F3 line. */
  /**
   * The F3 line, kept within F3's left column at 1280x720 (about 60 characters): the catalog's state while it isn't
   * ready, else the connection's, clipped. The full reasons are in the log and the Locker.
   */
  public static String debugLine() {
    String catalog = Catalog.status(), state = catalog != null ? "catalog " + catalog : backend.status();
    if (state.length() > 30) state = state.substring(0, 27) + "...";
    return "Lunar: " + state + ", " + logos.size() + " logos, " + Assets.textures.size() + " textures";
  }

  /**
   * Switches the mod off or on (client thread; {@link ModSwitch}). Off: the connection closes, every player's state,
   * the Locker's inventory and your emote go as on an account change, the mod's screens close, and textures, vertex
   * buffers and the catalog are released; nothing is requested until it's on again. On: the next tick signs in through
   * the normal flow and everything reloads as on a fresh launch.
   */
  static void switchTo(boolean enabled) {
    if (enabled == on) return;
    on = enabled;
    LunarConfig.masterSwitch = enabled;
    LunarConfig.INSTANCE.save();
    if (enabled) {
      LOG.info("Lunar Cosmetics switched on");
      return;
    }
    LOG.info("Lunar Cosmetics switched off");
    Minecraft mc = Minecraft.getInstance();
    if (mc.screen instanceof LockerScreen || mc.screen instanceof EmoteWheelScreen) mc.openScreen(null);
    // Your emote ends as when you leave a world (camera restored, the server told) before the connection closes.
    stopOwnEmote();
    backend.stop();
    cosmetics.clear();
    logos.clear();
    radio.clear();
    shownCache.clear();
    inWorld = false;
    world = null;
    Locker.clear();
    Locker.accountChanged();
    LunarSkins.accountChanged();
    LunarEmotes.clear();
    LunarAudio.clear();
    LunarSprays.clear();
    ClothCape.clear();
    AnimatedLayer.clear();
    TabLogos.clear();
    Assets.release();
    Badges.release();
    Catalog.reset();
    GekSkin.release();
    GlMesh.release();
    CapeLayer.release();
    Placement.release();
    GlGuard.forget();
  }

  /**
   * The connection closed, as Lunar's {@code b.a.onClose}: emotes stop, logos go, and the subscription manager's
   * {@code bII} drops every subscribed player's record (logo and radio). Worn cosmetics (yours and others'), sprays
   * and the Locker's inventory stay; the next connection's Logins and pushes replace them.
   */
  static void clear() {
    logos.clear();
    UUID self = self();
    radio.removeIf(id -> !id.equals(self));
    Minecraft.getInstance().executeTask(TabLogos::clear);
    LunarEmotes.clear();
    Minecraft.getInstance().executeTask(() -> { LunarAudio.clear(); Locker.disconnected(); });
  }

  static void acceptCosmetics(Proto p) throws IOException {
    UUID id = p.msg(1).uuid();
    Minecraft mc = Minecraft.getInstance();

    // Lunar keeps the badge only if its id is in the badge list when the push arrives (u.h.i: a catalog lookup).
    int badge = (int) p.num(7);
    Badges.Logo logo = new Badges.Logo((int) p.msg(2).num(1), (int) p.msg(4).num(1), Badges.names().containsKey(badge) ? badge : 0, p.num(3) != 0);
    logos.put(id, logo); Badges.request(logo.badge());
    // Lunar wears the push's default cosmetics (field 6) only, for everyone: nothing in it evaluates the
    // conditional outfits (u.h.z.b, v.b.e.c.R is never called).
    List<Equipped> worn = new ArrayList<>();
    for (byte[] b : p.all(6)) worn.add(new Equipped(Proto.parse(b)));
    List<Equipped> defaults = Collections.unmodifiableList(worn);
    mc.executeTask(() -> {
      cosmetics.put(id, defaults);
      for (Equipped item : defaults) Assets.request(item.id);
    });
  }

  static void acceptRadio(Proto p) throws IOException {
    UUID id = p.msg(1).uuid();
    if (p.num(2) != 0) radio.add(id); else radio.remove(id);
  }
}
