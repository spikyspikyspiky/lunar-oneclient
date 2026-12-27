package lunarviewer;

import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Two copies of {@link SessionJoinLock} in separate class loaders (as two mods have) exclude each other, a release
 * from another thread wakes the waiter, and a lease nobody releases expires.
 */
public final class SessionJoinLockTest {
  public static void main(String[] args) throws Exception {
    URL classes = SessionJoinLock.class.getProtectionDomain().getCodeSource().getLocation();
    Method acquireA = method(classes, "acquire"), releaseA = method(classes, "release");
    Method acquireB = method(classes, "acquire"), releaseB = method(classes, "release");
    if (acquireA.getDeclaringClass() == acquireB.getDeclaringClass()) throw new AssertionError("Copies must be distinct classes");

    String a = (String) acquireA.invoke(null, "modA");
    if (a == null || !a.startsWith("modA@")) throw new AssertionError("A free lease is taken at once: " + a);
    CompletableFuture<String> b = CompletableFuture.supplyAsync(() -> invoke(acquireB, "modB"));
    try {
      b.get(300, TimeUnit.MILLISECONDS);
      throw new AssertionError("The second mod's copy took a lease the first holds");
    } catch (TimeoutException expected) {
      // B waits
    }
    long released = System.nanoTime();
    CompletableFuture.runAsync(() -> invoke(releaseA, a)).get(); // released on another thread
    String bToken = b.get(1, TimeUnit.SECONDS);
    if (!bToken.startsWith("modB@")) throw new AssertionError("B gets the lease after A's release: " + bToken);
    if ((System.nanoTime() - released) / 1_000_000 > 200) throw new AssertionError("The release wakes the waiter at once");
    releaseB.invoke(null, a); // a stale token releases nothing
    if (!bToken.equals(System.getProperty(SessionJoinLock.KEY))) throw new AssertionError("A stale release must not end B's lease");
    releaseB.invoke(null, bToken);
    if (System.getProperty(SessionJoinLock.KEY) != null) throw new AssertionError("Release clears the holder");

    System.setProperty(SessionJoinLock.KEY, "crashed@" + (System.currentTimeMillis() + 300) + "#0");
    long asked = System.currentTimeMillis();
    String c = (String) acquireA.invoke(null, "modC");
    long waited = System.currentTimeMillis() - asked;
    if (c == null || waited < 250 || waited > 1_000) throw new AssertionError("An unreleased lease expires: waited " + waited + " ms");
    releaseA.invoke(null, c);
    System.out.println("SessionJoinLockTest passed: two loaders exclude, cross-thread release, stale token, expiry");
  }

  private static Method method(URL classes, String name) throws Exception {
    ClassLoader loader = new URLClassLoader(new URL[] {classes}, ClassLoader.getPlatformClassLoader());
    Method m = loader.loadClass("lunarviewer.SessionJoinLock").getDeclaredMethod(name, String.class);
    m.setAccessible(true);
    return m;
  }

  private static String invoke(Method m, String arg) {
    try {
      return (String) m.invoke(null, arg);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }
}
