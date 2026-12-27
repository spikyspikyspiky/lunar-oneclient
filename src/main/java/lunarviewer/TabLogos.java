package lunarviewer;

import java.io.IOException;
import java.util.*;

/**
 * Logos for players you aren't subscribed to, as Lunar's Tab logo manager ({@code u.h.O}) gets them: while Tab is
 * drawn, players without a cosmetics push and without a cache entry are queued, and at most every 3 s one
 * {@code LoadTabLogos} asks for all of them. Answers, and a "not Lunar" placeholder for players asked about, live in a
 * 300-entry cache that drops an entry 10 minutes after it was last read. A player leaving your world leaves their
 * logo here. Client thread only, except {@link #accept}, which hands over to it.
 */
final class TabLogos {
  static final int CAPACITY = 300;
  static final long EXPIRY = 10 * 60 * 1000, REQUEST_EVERY = 3000;
  /** The cached answer "not a Lunar player" (Lunar's {@code a(-1, -1, null)}). */
  private static final Badges.Logo NOT_LUNAR = new Badges.Logo(-1, -1, 0, false);

  private record Entry(Badges.Logo logo, long read) {}

  private static final LinkedHashMap<UUID, Entry> cache = new LinkedHashMap<>(16, .75f, true);
  private static final Set<UUID> queued = new LinkedHashSet<>();
  private static long lastRequest;

  /** The logo to show for this player: their cosmetics push, else a cached Tab answer, else null. */
  static Badges.Logo get(UUID id) {
    Badges.Logo pushed = id == null ? null : Viewer.logos.get(id);
    if (pushed != null) return pushed;
    Entry entry = read(id, System.currentTimeMillis());
    return entry == null || entry.logo() == NOT_LUNAR ? null : entry.logo();
  }

  /** The players Tab shows now (at most 80, real players only): queues the unknown ones and maybe asks. */
  static void shown(Collection<UUID> players, long now) {
    if (players.isEmpty()) return;
    for (UUID id : players) {
      if (Viewer.logos.containsKey(id) || read(id, now) != null) continue;
      queued.add(id);
      put(id, NOT_LUNAR, now);
    }
    if (now - lastRequest > REQUEST_EVERY) {
      lastRequest = now;
      if (queued.isEmpty() || !Viewer.backend.connected()) return;
      List<UUID> ask = new ArrayList<>(queued);
      queued.clear();
      Proto.Writer request = Proto.write();
      for (UUID id : ask) request.bytes(1, Proto.uuid(id));
      Viewer.backend
          .request("cosmetic.v2.CosmeticService", "LoadTabLogos", request.build())
          .thenAccept(reply -> net.minecraft.client.Minecraft.getInstance().executeTask(() -> accept(reply)));
    }
  }

  /** A player left your world: Lunar keeps their logo in the cache for Tab. */
  static void left(UUID id) {
    Badges.Logo logo = Viewer.logos.get(id);
    if (logo != null) put(id, logo, System.currentTimeMillis());
  }

  /** A {@code LoadTabLogosResponse}: each tab logo (uuid 1, logo colour 2, Lunar+ colour 3, badge 4) is cached. */
  static void accept(Proto reply) {
    long now = System.currentTimeMillis();
    for (byte[] raw : reply.all(1))
      try {
        Proto p = Proto.parse(raw);
        Badges.Logo logo = new Badges.Logo((int) p.msg(2).num(1), (int) p.msg(3).num(1), (int) p.num(4), false);
        put(p.msg(1).uuid(), logo, now);
        Badges.request(logo.badge());
      } catch (IOException | RuntimeException malformed) {
        Viewer.LOG.warn("Skipped invalid Lunar Tab logo");
      }
  }

  /** Disconnected: Lunar empties the cache. */
  static void clear() {
    cache.clear();
    queued.clear();
  }

  private static Entry read(UUID id, long now) {
    Entry entry = cache.get(id);
    if (entry == null) return null;
    if (now - entry.read() > EXPIRY) {
      cache.remove(id);
      return null;
    }
    Entry touched = new Entry(entry.logo(), now);
    cache.put(id, touched);
    return touched;
  }

  private static void put(UUID id, Badges.Logo logo, long now) {
    cache.put(id, new Entry(logo, now));
    if (cache.size() > CAPACITY) cache.remove(cache.keySet().iterator().next());
  }
}
