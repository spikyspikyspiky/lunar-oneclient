package lunarviewer;

/**
 * A JVM-wide lease on the Mojang session join, shared with the Badlion, LabyMod and Dawn mods without a shared
 * dependency (see {@code SESSION-JOIN-LOCK.md}; every mod carries a copy of this class).
 *
 * <p>Mojang keeps one pending serverId per account: a second {@code session/minecraft/join} replaces the first, and the
 * first vendor's {@code hasJoined} check then answers 204. So each mod holds the lease from just before its join until
 * its vendor has confirmed (or the attempt failed), and the joins of different mods run one at a time.
 *
 * <p>The monitor is an interned string literal, which is one object in the whole JVM whatever class loader loaded the
 * copy. The holder is a plain String system property ({@code "<who>@<expiry ms>#<nonce>"}), so no non-String value goes
 * into {@code System.getProperties()}, a release can come from another thread, and a holder that dies or hangs loses
 * the lease when it expires. {@link #acquire} waits at most {@link #WAIT_MS}, then goes ahead without the lease (the
 * behaviour without this class).
 */
final class SessionJoinLock {
  private SessionJoinLock() {}

  /** Version 1 of the protocol. The literal is interned, so every mod's copy synchronizes on the same object. */
  private static final String MONITOR = "mwe.sessionJoinLock.v1";
  /** The system property naming the current holder. */
  static final String KEY = "mwe.sessionJoinLock.v1.holder";
  /** How long a lease lasts if it isn't released: a join plus a vendor's check takes about a second. */
  static final long LEASE_MS = 10_000;
  /** The longest {@link #acquire} waits for another mod's lease. */
  static final long WAIT_MS = 15_000;

  /**
   * Takes the lease for {@code who} ("lunar", "badlion", ...), waiting while another holder's lease runs. Returns the
   * token to pass to {@link #release}, or null if {@link #WAIT_MS} ran out (go ahead anyway).
   */
  static String acquire(String who) throws InterruptedException {
    long deadline = System.currentTimeMillis() + WAIT_MS;
    synchronized (MONITOR) {
      while (true) {
        long now = System.currentTimeMillis();
        String holder = System.getProperty(KEY);
        long expiry = expiry(holder);
        if (expiry <= now) {
          String token = who + "@" + (now + LEASE_MS) + "#" + Long.toHexString(System.nanoTime());
          System.setProperty(KEY, token);
          return token;
        }
        if (now >= deadline) return null;
        MONITOR.wait(Math.max(1, Math.min(expiry, deadline) - now));
      }
    }
  }

  /** Ends the lease if {@code token} still holds it (an expired one may have passed on) and wakes the waiters. */
  static void release(String token) {
    if (token == null) return;
    synchronized (MONITOR) {
      if (token.equals(System.getProperty(KEY))) System.clearProperty(KEY);
      MONITOR.notifyAll();
    }
  }

  /** The expiry of a holder value, or 0 for none or an unreadable one. */
  static long expiry(String holder) {
    if (holder == null) return 0;
    int at = holder.lastIndexOf('@'), hash = holder.lastIndexOf('#');
    try {
      return Long.parseLong(holder.substring(at + 1, hash > at ? hash : holder.length()));
    } catch (RuntimeException unreadable) {
      return 0;
    }
  }
}
