package lunarviewer;

import java.util.*;
import java.util.function.Consumer;

/**
 * Which players' cosmetics to subscribe to, as Lunar's subscription manager ({@code s.b.f}) decides: player entities
 * as they load into your world (never you, never NPCs), subscribed 150 ms after they appear in batches at most every
 * 150 ms, and unsubscribed in batches at most every 750 ms after they leave. A player who comes back before the
 * unsubscribe goes out stays subscribed (and is subscribed again). Client thread only.
 */
final class Subscriptions {
  static final long SUBSCRIBE_DELAY = 150, SUBSCRIBE_EVERY = 150, UNSUBSCRIBE_EVERY = 750;

  private final Set<UUID> subscribed = new HashSet<>();
  /** Players waiting to be subscribed, with the time they become due. */
  private final Map<UUID, Long> pending = new LinkedHashMap<>();
  private final Set<UUID> leaving = new LinkedHashSet<>();
  private Set<UUID> present = Set.of();
  private long lastSubscribe, lastUnsubscribe;

  /**
   * One client tick: {@code players} are the qualifying player entities in your world now. Sends due batches through
   * {@code subscribe} and {@code unsubscribe}; {@code left} hears each player who left the world this tick.
   */
  void tick(Set<UUID> players, long now, Consumer<List<UUID>> subscribe, Consumer<List<UUID>> unsubscribe, Consumer<UUID> left) {
    for (UUID id : players)
      if (!present.contains(id)) {
        pending.put(id, now + SUBSCRIBE_DELAY);
        if (leaving.remove(id)) subscribed.add(id);
      }
    for (UUID id : present)
      if (!players.contains(id)) {
        left.accept(id);
        pending.remove(id);
        if (subscribed.contains(id)) leaving.add(id);
      }
    present = Set.copyOf(players);
    if (now - lastSubscribe > SUBSCRIBE_EVERY && !pending.isEmpty()) {
      List<UUID> due = new ArrayList<>();
      for (Map.Entry<UUID, Long> entry : pending.entrySet()) if (entry.getValue() <= now) due.add(entry.getKey());
      if (!due.isEmpty()) {
        subscribe.accept(due);
        subscribed.addAll(due);
        due.forEach(pending::remove);
      }
      lastSubscribe = now;
    }
    if (now - lastUnsubscribe > UNSUBSCRIBE_EVERY && !leaving.isEmpty()) {
      List<UUID> gone = new ArrayList<>(leaving);
      unsubscribe.accept(gone);
      subscribed.removeAll(gone);
      leaving.clear();
      lastUnsubscribe = now;
    }
  }

  /**
   * Lunar's server-change event ({@code g.a.h.t} in {@code s.b.f}), fired on leaving a world and on a REGISTER plugin
   * message: queued unsubscribes are dropped unsent, everyone subscribed is queued to be unsubscribed, and the next tick
   * takes the world's players again (Lunar's {@code bIH}), which keeps those still there subscribed.
   */
  void serverChanged() {
    pending.clear();
    leaving.clear();
    leaving.addAll(subscribed);
    subscribed.clear();
    present = Set.of();
  }

  /**
   * A new client world from a respawn or dimension change. Lunar unsubscribes only when an entity is removed from the
   * world, which a world swap never does, so nobody is unsubscribed; the new world's players are subscribed again as
   * their entities are built ({@code F} on the player-created event).
   */
  void worldReplaced() {
    present = Set.of();
  }

  /** The connection closed or opened: nothing is subscribed. */
  void reset() {
    subscribed.clear();
    pending.clear();
    leaving.clear();
    present = Set.of();
  }

  /**
   * Lunar's NPC rule ({@code util.aA}): a team whose name contains "npc" or starts with "CIT-", a UUID that isn't
   * version 4, or a name that is blank or contains a space or a section sign.
   */
  static boolean npc(UUID id, String name, String team) {
    if (team != null && (team.contains("npc") || team.startsWith("CIT-"))) return true;
    return id.version() != 4 || name.isBlank() || name.contains(" ") || name.contains("§");
  }

  /** Lunar's Tab rule for asking about logos: any UUID but version 2, or a version 2 one whose name starts with '!'. */
  static boolean realTabPlayer(UUID id, String name) {
    return id.version() != 2 || name.startsWith("!");
  }
}
