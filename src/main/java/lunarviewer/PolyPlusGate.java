package lunarviewer;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.UUID;
import org.slf4j.LoggerFactory;

/**
 * Keeps our Mojang session joins out of OneClient's PolyPlus sign-in (SESSION-JOIN-LOCK.md, "Addendum: PolyPlusGate";
 * every vendor mod carries a copy of this class).
 *
 * <p>PolyPlus 2.5.x signs in with its own join and then {@code POST plus.polyfrost.org/account/login}, whose has-joined
 * check fails with 401 if anyone joins in between. It retries that 401 only when a vanilla server login failed open
 * during the attempt, so a join from one of our mods makes its cosmetics refresh fail for the session. PolyPlus
 * doesn't take {@link SessionJoinLock}, and we don't change it, so we wait for it instead: call {@link #await} before
 * taking the lease for a join. It only reads PolyPlus's state ({@code PolyAuthorization}'s private statics), by
 * reflection, and never blocks PolyPlus.
 *
 * <p>Ready means: PolyPlus has no sign-in in flight ({@code currentJob}), and it has either signed in as this profile
 * ({@code cachedResponse}, {@code cachedProfileId}), finished an attempt while we watched (success or failure), or
 * won't sign in (online services declined, or Mojang rejected this session). At startup and after an account switch
 * that means waiting for PolyPlus's first sign-in; afterwards it returns at once unless PolyPlus is signing in again
 * (token renewal, a websocket 401, a switch). Without PolyPlus, or if its fields changed, it never waits.
 */
final class PolyPlusGate {
  private PolyPlusGate() {}

  static final long WAIT_MS = 15_000;
  private static final long POLL_MS = 25;

  /** PolyPlus's state on this game's class loader; null when PolyPlus isn't installed. */
  private static final Probe POLYPLUS = Probe.find(PolyPlusGate.class.getClassLoader());

  /** Waits until PolyPlus is ready for a join as {@code profile} (see the class comment), at most {@link #WAIT_MS}; returns ms waited. */
  static long await(UUID profile) throws InterruptedException {
    return POLYPLUS == null ? 0 : await(POLYPLUS, profile, WAIT_MS);
  }

  static long await(Probe polyPlus, UUID profile, long waitMs) throws InterruptedException {
    long start = System.currentTimeMillis();
    boolean sawAttempt = false;
    while (true) {
      State state = polyPlus.read();
      long waited = System.currentTimeMillis() - start;
      if (state == null || state.ready(profile, sawAttempt) || waited >= waitMs) return waited;
      sawAttempt |= state.signingIn();
      Thread.sleep(POLL_MS);
    }
  }

  /** One read of PolyPlus's sign-in state. {@code signedInAs} is null until it holds a token. */
  record State(boolean signingIn, UUID signedInAs, boolean wontSignIn) {
    boolean ready(UUID profile, boolean sawAttempt) {
      return !signingIn && (sawAttempt || wontSignIn || (profile != null && profile.equals(signedInAs)));
    }
  }

  /**
   * Reflective handles on {@code PolyAuthorization} (private statics {@code currentJob}, {@code cachedResponse},
   * {@code cachedProfileId}; {@code INSTANCE.isSessionRejected()}) and {@code PrivacyConsent.allowsOnlineServices()}.
   */
  record Probe(Field job, Field token, Field tokenProfile, Object instance, Method rejected, Method online) {
    static final String AUTHORIZATION = "org.polyfrost.polyplus.client.network.http.PolyAuthorization";
    static final String CONSENT = "org.polyfrost.polyplus.privacy.PrivacyConsent";

    static Probe find(ClassLoader loader) {
      Class<?> authorization, consent;
      try {
        authorization = Class.forName(AUTHORIZATION, false, loader);
        consent = Class.forName(CONSENT, false, loader);
      } catch (ClassNotFoundException | LinkageError absent) {
        return null;
      }
      return of(authorization, consent);
    }

    /** Null (never wait) if PolyPlus's shape isn't the one this was written against. */
    static Probe of(Class<?> authorization, Class<?> consent) {
      try {
        Probe probe =
            new Probe(
                open(authorization.getDeclaredField("currentJob")),
                open(authorization.getDeclaredField("cachedResponse")),
                open(authorization.getDeclaredField("cachedProfileId")),
                authorization.getField("INSTANCE").get(null),
                open(authorization.getDeclaredMethod("isSessionRejected")),
                open(consent.getDeclaredMethod("allowsOnlineServices")));
        return probe.read() == null ? null : probe;
      } catch (ReflectiveOperationException | RuntimeException | LinkageError changed) {
        LoggerFactory.getLogger("PolyPlusGate")
            .warn("PolyPlus is installed but its sign-in state isn't readable; not waiting for it ({})", changed.toString());
        return null;
      }
    }

    /** Null if a read fails (then the caller stops waiting). */
    State read() {
      try {
        boolean declined = !(Boolean) online.invoke(null);
        boolean rejectedSession = (Boolean) rejected.invoke(instance);
        Object profile = token.get(null) == null ? null : tokenProfile.get(null);
        return new State(job.get(null) != null, profile instanceof UUID id ? id : null, declined || rejectedSession);
      } catch (ReflectiveOperationException | RuntimeException | LinkageError unreadable) {
        return null;
      }
    }

    private static <T extends java.lang.reflect.AccessibleObject> T open(T member) {
      member.setAccessible(true);
      return member;
    }
  }
}
