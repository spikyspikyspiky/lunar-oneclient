package lunarviewer;

import java.util.*;

/** Lunar's subscription timing and NPC rule (s.b.f, util.aA), driven tick by tick without a connection. */
public final class SubscriptionsTest {
  private static final UUID A = UUID.fromString("00000000-0000-4000-8000-00000000000a");
  private static final UUID B = UUID.fromString("00000000-0000-4000-8000-00000000000b");
  private static final List<List<UUID>> subscribed = new ArrayList<>(), unsubscribed = new ArrayList<>();
  private static final List<UUID> left = new ArrayList<>();

  private static void check(boolean value, String message) {
    if (!value) throw new AssertionError(message);
  }

  private static void tick(Subscriptions s, long now, UUID... players) {
    s.tick(Set.of(players), now, subscribed::add, unsubscribed::add, left::add);
  }

  public static void main(String[] args) {
    Subscriptions s = new Subscriptions();
    tick(s, 1000, A, B);
    check(subscribed.isEmpty(), "subscribed before the 150 ms delay");
    tick(s, 1100, A, B);
    check(subscribed.isEmpty(), "subscribed after 100 ms");
    tick(s, 1200, A, B);
    check(subscribed.size() == 1 && Set.copyOf(subscribed.get(0)).equals(Set.of(A, B)), "one batch for both players");
    tick(s, 1250, A);
    check(left.equals(List.of(B)) && unsubscribed.size() == 1 && unsubscribed.get(0).equals(List.of(B)),
        "unsubscribe is due at once after a quiet 750 ms");
    // Back and gone again within 750 ms: the second unsubscribe waits for the next window.
    tick(s, 1300, A, B);
    tick(s, 1500, A, B);
    tick(s, 1600, A);
    check(subscribed.size() == 2 && unsubscribed.size() == 1, "unsubscribe batches are at least 750 ms apart");
    // B comes back before that unsubscribe goes out: it stays subscribed and is subscribed again.
    tick(s, 1700, A, B);
    tick(s, 1900, A, B);
    tick(s, 2100, A, B);
    check(unsubscribed.size() == 1 && subscribed.size() == 3 && subscribed.get(2).equals(List.of(B)),
        "a returning player was unsubscribed or not subscribed again");
    // A respawn or dimension change swaps the world without removing entities: nobody is unsubscribed, and the new
    // world's players are subscribed again.
    s.worldReplaced();
    tick(s, 3000, B);
    tick(s, 3200, B);
    check(unsubscribed.size() == 1 && left.size() == 2 && subscribed.size() == 4 && subscribed.get(3).equals(List.of(B)),
        "a world swap unsubscribed someone or skipped the new subscribe");
    // A REGISTER-driven server change with B still there: B stays subscribed and is subscribed again; A, kept since
    // the swap, is unsubscribed.
    s.serverChanged();
    tick(s, 4000, B);
    tick(s, 4200, B);
    check(unsubscribed.size() == 2 && unsubscribed.get(1).equals(List.of(A)) && subscribed.get(4).equals(List.of(B)),
        "server change with players present");
    // Leaving the world: everyone subscribed is unsubscribed.
    s.serverChanged();
    tick(s, 5000);
    check(unsubscribed.size() == 3 && unsubscribed.get(2).equals(List.of(B)), "leaving unsubscribes everyone");
    // NPC rule.
    check(!Subscriptions.npc(A, "Steve", null), "a real player");
    check(Subscriptions.npc(UUID.fromString("00000000-0000-2000-8000-000000000001"), "Steve", null), "version 2 UUID");
    check(Subscriptions.npc(A, "Shop Keeper", null) && Subscriptions.npc(A, "§aGuide", null) && Subscriptions.npc(A, " ", null), "NPC names");
    check(Subscriptions.npc(A, "Steve", "npc_team") && Subscriptions.npc(A, "Steve", "CIT-12"), "NPC teams");
    check(Subscriptions.realTabPlayer(A, "x") && !Subscriptions.realTabPlayer(UUID.fromString("00000000-0000-2000-8000-000000000001"), "x"),
        "Tab asks about real players only");
    System.out.println("SubscriptionsTest passed: 150 ms batches, 750 ms unsubscribes, returns, world swap, server change, NPC rule");
  }
}
