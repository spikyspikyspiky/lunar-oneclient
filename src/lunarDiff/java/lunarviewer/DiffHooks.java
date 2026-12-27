package lunarviewer;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/**
 * What {@link DiffLunar} redirects some of Lunar's calls to (it rewrites the call sites as it defines Lunar's classes):
 * the client clock ({@code util.aQ.ctQ}), unseeded random draws ({@code ThreadLocalRandom}, {@code Math.random}) and
 * thread starts in static initialisers. Shared with Lunar's class loader, so it uses JDK types only.
 *
 * <p>Random draws come from one deterministic stream while {@link #stream} is set; both implementations under test
 * read the same stream (the mod through {@link StreamRandom}), so equal logic draws equal values in equal order.
 * Each value has 24 bits, so a float draw and a double draw of it agree.
 */
public final class DiffHooks {
  private DiffHooks() {}

  /** Lunar's client clock in milliseconds, set by the comparisons. */
  public static volatile long millis;

  public static long millis() {
    return millis;
  }

  private static Random source;
  /** Draws taken from the stream since {@link #stream} was set. */
  public static int draws;

  /** Starts a deterministic stream (or ends it with -1: draws go back to the real generators). */
  public static void stream(long seed) {
    source = seed < 0 ? null : new Random(seed);
    draws = 0;
    constant = -1;
    Molang.unseeded = source == null ? DEFAULT_UNSEEDED : STREAM;
  }

  private static final java.util.random.RandomGenerator DEFAULT_UNSEEDED = Molang.unseeded;
  private static final StreamRandom STREAM = new StreamRandom();

  /** The next value of the stream in [0, 1), 24 bits. */
  public static double next() {
    if (source == null) return ThreadLocalRandom.current().nextFloat();
    draws++;
    return constant >= 0 ? constant : (source.nextInt() >>> 8) / (double) (1 << 24);
  }

  private static double constant = -1;

  /**
   * A stream that always draws {@code value}: for draws whose order differs between the sides without showing (Lunar
   * folds constant random calls while it compiles, in its hash map's order).
   */
  public static void constant(double value) {
    stream(0);
    constant = value;
  }

  public static boolean streaming() {
    return source != null;
  }

  // Call-site replacements. The receiver comes first; a plain (seeded) Random keeps its own sequence.

  public static float nextFloat(Random r) {
    return isStream(r) ? (float) next() : r.nextFloat();
  }

  public static double nextDouble(Random r) {
    return isStream(r) ? next() : r.nextDouble();
  }

  public static int nextInt(Random r, int bound) {
    return isStream(r) ? (int) (next() * bound) : r.nextInt(bound);
  }

  public static int nextInt(Random r, int origin, int bound) {
    return isStream(r) ? origin + (int) (next() * (bound - origin)) : r.nextInt(origin, bound);
  }

  public static double nextDouble(Random r, double origin, double bound) {
    return isStream(r) ? origin + next() * (bound - origin) : r.nextDouble(origin, bound);
  }

  public static boolean nextBoolean(Random r) {
    return isStream(r) ? next() < .5 : r.nextBoolean();
  }

  public static double random() {
    return streaming() ? next() : Math.random();
  }

  /** The baked animation file every cosmetic resolves to while a controller comparison runs. */
  public static volatile Object animations;

  public static Object animations(Object animatable, Object resource) {
    return animations;
  }

  /** Whether the player under test's skin has hat-layer pixels (Lunar's skin-layer condition). */
  public static volatile boolean hatPixels;

  public static boolean hatPixels(Object player) {
    return hatPixels;
  }

  /** The stand-in for a legacy cosmetic's loaded model (Lunar's {@code util.j.a}). */
  public static volatile Object legacyModel;

  public static Optional<Object> legacyModel(Object renderer) {
    return Optional.ofNullable(legacyModel);
  }

  /** The renderer an attachment made now gets instead of its own lookup ({@code e.e.b.b.f}), or null for Lunar's. */
  public static volatile Object renderer;

  public static Object renderer(Object settingsEntry) {
    if (renderer != null) return renderer;
    try {
      Class<?> factory = Class.forName("com.moonsworth.lunar.client.e.e.b.b", true, settingsEntry.getClass().getClassLoader());
      return factory.getMethod("f", settingsEntry.getClass()).invoke(null, settingsEntry);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  /** The cloak the cloth renderer draws ({@code v.b.b.e.A}), and its texture; set by {@link DiffCloak}. */
  public static volatile Object cloak, cloakTexture;

  /** When set, {@link #cloak} applies Lunar's own cloth check ({@code e.e.a.c.Eb}: Show Cloth Cloaks and the cloak's option). */
  public static volatile boolean clothChecked;

  public static Object cloak(Object player) {
    if (cloak == null || !clothChecked) return cloak;
    try {
      return (boolean) cloak.getClass().getMethod("Eb").invoke(cloak) ? cloak : null;
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  public static Object cloakTexture(Object cloak) {
    if (cloakTexture != null) return cloakTexture;
    try {
      java.lang.reflect.Method m = cloak.getClass().getMethod("tW");
      return m.invoke(cloak);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  /** The Locker's dummy player ({@code ui.osr.e.c.c.coX}) the card renderer asks for; set by {@link DiffUi}. */
  public static volatile Object dummy;

  public static Object dummy() {
    if (dummy != null) return dummy;
    try {
      Class<?> c = Class.forName("com.moonsworth.lunar.client.ui.osr.e.c.c", true, lunar);
      return c.getMethod("coX").invoke(null);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Lunar's class loader, for calls the hooks pass through to Lunar's own code. */
  static volatile ClassLoader lunar;

  /** The render item a card draws ({@code ui.osr.e.a.b.b}), set by {@link DiffUi}. */
  public static volatile Object cardItem;

  public static Object cardItem(Object card, Object entity, float partial) {
    return cardItem;
  }

  /** The modelview each card draw ({@code ui.osr.e.a.b.c}) started from, and its item, recorded instead of drawing. */
  public static final List<double[]> cardDrawn = new ArrayList<>();

  public static void cardDraw(Object stack, Object item) {
    cardDrawn.add(GlRecorder.modelview());
  }

  /** When set, every cosmetic counts as loaded ({@link DiffDraw}); otherwise Lunar's own check runs. */
  public static volatile boolean allLoaded;

  public static boolean loaded(Object attachment) {
    if (allLoaded) return true;
    try {
      java.lang.reflect.Method m = attachment.getClass().getMethod("cub");
      return (boolean) m.invoke(attachment);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  /** The attachments Lunar's first-person handler drew ({@code v.b.c.c.a}), recorded instead of drawn. */
  public static final List<Object> firstPersonDrawn = new ArrayList<>();

  public static void firstPersonDraw(Object stack, Object player, Object model, Object holder, Object attachment, Object renderer,
      Object definition, boolean left) {
    firstPersonDrawn.add(attachment);
  }

  /** OptiFine's shader switch: off. */
  public static boolean noShaders() {
    return false;
  }

  /** Static initialisers that start background threads (Lunar's cloth thread) don't start them here. */
  public static void start(Thread t) {}

  private static boolean isStream(Random r) {
    return streaming() && r instanceof ThreadLocalRandom;
  }

  /** The mod's view of the stream: a {@link Random} whose draws are {@link #next}. */
  static final class StreamRandom extends Random {
    @Override public double nextDouble() { return DiffHooks.next(); }
    @Override public float nextFloat() { return (float) DiffHooks.next(); }
    @Override public int nextInt(int bound) { return (int) (DiffHooks.next() * bound); }
    @Override public boolean nextBoolean() { return DiffHooks.next() < .5; }
  }
}
