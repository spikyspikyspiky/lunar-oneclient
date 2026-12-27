package lunarviewer;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * {@link PolyPlusGate} against a stand-in with PolyPlus 2.5.4's field and method names: it waits for a sign-in that
 * hasn't started or is in flight, returns once one finishes (success or failure), and gives up at its timeout.
 */
public final class PolyPlusGateTest {
  /** Shaped like {@code PolyAuthorization} (a Kotlin object with private static state). */
  static final class FakeAuthorization {
    public static final FakeAuthorization INSTANCE = new FakeAuthorization();
    private static volatile Object currentJob;
    private static volatile Object cachedResponse;
    private static volatile UUID cachedProfileId;
    static volatile boolean rejected;

    public boolean isSessionRejected() {
      return rejected;
    }
  }

  /** Shaped like {@code PrivacyConsent}. */
  static final class FakeConsent {
    static volatile boolean online = true;

    public static boolean allowsOnlineServices() {
      return online;
    }
  }

  private static final UUID ME = UUID.randomUUID(), OTHER = UUID.randomUUID();

  public static void main(String[] args) throws Exception {
    PolyPlusGate.Probe probe = PolyPlusGate.Probe.of(FakeAuthorization.class, FakeConsent.class);
    if (probe == null) throw new AssertionError("PolyPlus 2.5.4's shape is readable");
    if (PolyPlusGate.Probe.of(Object.class, FakeConsent.class) != null) throw new AssertionError("Another shape means no gate");

    // Startup: nothing has started yet. PolyPlus starts 200 ms later, finishes (fails) 300 ms after that.
    CompletableFuture<Long> waiting = CompletableFuture.supplyAsync(() -> await(probe, ME, 5_000));
    Thread.sleep(200);
    FakeAuthorization.currentJob = new Object();
    Thread.sleep(300);
    if (waiting.isDone()) throw new AssertionError("Waits while PolyPlus signs in");
    FakeAuthorization.currentJob = null; // failed: no token
    long waited = waiting.get(1, TimeUnit.SECONDS);
    if (waited < 480 || waited > 700) throw new AssertionError("Returns when the attempt ends: " + waited + " ms");

    // Signed in as this profile: no wait. As another profile (an account switch): wait.
    FakeAuthorization.cachedResponse = "token";
    FakeAuthorization.cachedProfileId = ME;
    if (await(probe, ME, 5_000) > 50) throw new AssertionError("No wait once PolyPlus has signed in as us");
    if (await(probe, OTHER, 300) < 300) throw new AssertionError("A switched account waits for PolyPlus's sign-in, up to the timeout");

    // Won't sign in: online services declined, or Mojang rejected the session.
    FakeConsent.online = false;
    if (await(probe, OTHER, 5_000) > 50) throw new AssertionError("Declined online services: no wait");
    FakeConsent.online = true;
    FakeAuthorization.rejected = true;
    if (await(probe, OTHER, 5_000) > 50) throw new AssertionError("Rejected session: no wait");
    System.out.println("PolyPlusGateTest passed: startup, in flight, signed in, switch, timeout, declined, rejected");
  }

  private static long await(PolyPlusGate.Probe probe, UUID profile, long waitMs) {
    try {
      return PolyPlusGate.await(probe, profile, waitMs);
    } catch (InterruptedException e) {
      throw new IllegalStateException(e);
    }
  }
}
