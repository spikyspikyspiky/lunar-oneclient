package lunarviewer;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.Display;

/**
 * Keeps Cmd+W and Cmd+Q from closing the game (macOS). With a key bound to Command (OptiFine zoom, say), pressing W or
 * Q while holding it is the system's Close Window or Quit shortcut, which reaches the game as a close request and
 * quits mid-match. A close request that arrives while Command is held, or within a second of it, is dropped; the
 * window's close button and the game's own Quit still work. Always on, even with the mod switched off: it isn't a
 * cosmetic.
 *
 * <p>"Now" isn't enough. Pylon defers AppKit input and the shortcut's menu flash blocks its main thread, so Command
 * down, W, the close request and Command up can all arrive in one {@code pollEvents} batch, and by the time
 * {@code runGame} checks, the key buffer and {@code SDL_GetModState()} both say Command is up (the 5e64b16 check failed
 * that way in the user's game). So every SDL key event Pylon handles is also watched ({@code PylonKeyboardMixin}):
 * one that had GUI in its modifiers, or was a GUI key going down, counts as Command seen.
 *
 * <p>Pylon's {@code Display.isCloseRequested()} is a flag that stays set, so a dropped request is cleared through
 * Pylon's {@code DisplaySdl.closeRequested}; without Pylon (or if its fields change) nothing is dropped. Every close
 * request is logged with what was seen, so a repro can be read from the game log.
 */
public final class CloseShortcut {
  private CloseShortcut() {}

  /** {@code SDL_KMOD_LGUI | SDL_KMOD_RGUI}. */
  private static final int SDL_KMOD_GUI = 0x0C00;
  /** {@code SDL_SCANCODE_LGUI} and {@code SDL_SCANCODE_RGUI}. */
  private static final int LGUI = 227, RGUI = 231;
  /** {@code SDL_EVENT_KEY_DOWN}, {@code SDL_EVENT_KEY_UP}. */
  private static final int KEY_DOWN = 0x300, KEY_UP = 0x301;
  /** How long after Command was last seen a close request still counts as Cmd+W/Cmd+Q. */
  static final long RECENT_MS = 1000;

  /** Setter for Pylon's sticky close flag and {@code SDL_GetModState}, or null. Looked up once, on the first request. */
  private static MethodHandle clearFlag, modState;
  private static boolean looked;

  /** {@code KeyboardSdl.keyboardEvent} and its {@code type()}, {@code mod()}, {@code scancode()}, {@code down()}. */
  private static MethodHandle eventField, type, mod, scancode, down;
  private static boolean eventLooked;
  /** {@link System#nanoTime} when a key event last showed Command held; written on Pylon's main thread. */
  private static volatile long commandSeen = Long.MIN_VALUE;

  /** Pylon is about to handle an SDL keyboard event ({@code keyboard} is its {@code KeyboardSdl}). */
  public static void keyEvent(Object keyboard) {
    try {
      if (!eventLooked) lookUpEvent(keyboard);
      if (eventField == null) return;
      Object event = eventField.invoke(keyboard);
      int t = (int) type.invoke(event);
      if (t != KEY_DOWN && t != KEY_UP) return;
      int mods = ((Number) mod.invoke(event)).intValue() & 0xFFFF, code = (int) scancode.invoke(event);
      if ((mods & SDL_KMOD_GUI) != 0 || (code == LGUI || code == RGUI) && (boolean) down.invoke(event)) commandSeen = System.nanoTime();
    } catch (Throwable e) {
      eventField = null; // stop trying; the other checks remain
    }
  }

  /** Whether Command counts as held: a Meta key down, GUI in SDL's mods ({@code mods} -1 if unknown), or seen recently. */
  static boolean commandHeld(boolean metaKey, int mods, long sinceSeenMs) {
    return metaKey || mods >= 0 && (mods & SDL_KMOD_GUI) != 0 || sinceSeenMs >= 0 && sinceSeenMs < RECENT_MS;
  }

  /** Whether the game should act on a close request; {@code requested} is what {@code Display.isCloseRequested()} said. */
  public static boolean allow(boolean requested) {
    if (!requested) return false;
    lookUp();
    boolean keys = Keyboard.isKeyDown(Keyboard.KEY_LMETA) || Keyboard.isKeyDown(Keyboard.KEY_RMETA);
    int mods = modState();
    long seen = commandSeen;
    long since = seen == Long.MIN_VALUE ? -1 : (System.nanoTime() - seen) / 1_000_000;
    String what = "Meta key " + (keys ? "down" : "up") + ", SDL mods " + (mods < 0 ? "unavailable" : "0x" + Integer.toHexString(mods))
        + ", Command last seen " + (since < 0 ? (eventField == null ? "unwatched" : "never") : since + " ms ago");
    if (!commandHeld(keys, mods, since)) {
      Viewer.LOG.info("Close request without Command ({}): closing", what);
      return true;
    }
    if (clearFlag == null) {
      Viewer.LOG.info("Close request with Command ({}), but Pylon's close flag can't be cleared: closing", what);
      return true;
    }
    try {
      clearFlag.invoke();
    } catch (Throwable e) {
      Viewer.LOG.info("Close request with Command ({}), but clearing it failed ({}): closing", what, e.toString());
      return true;
    }
    commandSeen = Long.MIN_VALUE; // one shortcut drops one request
    Viewer.LOG.info("Close request with Command ({}): dropped (Cmd+W/Cmd+Q)", what);
    return false;
  }

  /** SDL's current modifier state, or -1 when it can't be read. */
  private static int modState() {
    if (modState == null) return -1;
    try {
      return ((Number) modState.invoke()).intValue() & 0xFFFF;
    } catch (Throwable e) {
      return -1;
    }
  }

  private static void lookUpEvent(Object keyboard) throws ReflectiveOperationException {
    eventLooked = true;
    Field field = keyboard.getClass().getDeclaredField("keyboardEvent");
    field.setAccessible(true);
    Class<?> event = field.getType();
    MethodHandles.Lookup lookup = MethodHandles.publicLookup();
    type = lookup.findVirtual(event, "type", MethodType.methodType(int.class)).asType(MethodType.methodType(int.class, Object.class));
    mod = lookup.findVirtual(event, "mod", MethodType.methodType(short.class)).asType(MethodType.methodType(Object.class, Object.class));
    scancode = lookup.findVirtual(event, "scancode", MethodType.methodType(int.class)).asType(MethodType.methodType(int.class, Object.class));
    down = lookup.findVirtual(event, "down", MethodType.methodType(boolean.class)).asType(MethodType.methodType(boolean.class, Object.class));
    eventField = MethodHandles.lookup().unreflectGetter(field).asType(MethodType.methodType(Object.class, Object.class));
  }

  private static void lookUp() {
    if (looked) return;
    looked = true;
    Object window = null;
    try {
      Field sdl = Display.class.getDeclaredField("SDL");
      sdl.setAccessible(true);
      window = sdl.get(null);
      Field flag = window.getClass().getDeclaredField("closeRequested");
      flag.setAccessible(true);
      clearFlag = MethodHandles.insertArguments(MethodHandles.lookup().unreflectSetter(flag), 0, window, false);
    } catch (ReflectiveOperationException | RuntimeException e) {
      Viewer.LOG.warn("Can't keep Cmd+W/Cmd+Q from closing the game: {}", e.toString());
    }
    try {
      // Pylon's bundled LWJGL 3 SDL bindings, from the loader that has Pylon's window.
      ClassLoader loader = window != null ? window.getClass().getClassLoader() : Display.class.getClassLoader();
      Class<?> keyboard = Class.forName("org.lwjgl.sdl.SDLKeyboard", false, loader);
      MethodHandle get = null;
      for (Class<?> result : new Class<?>[] {short.class, int.class})
        try {
          get = MethodHandles.publicLookup().findStatic(keyboard, "SDL_GetModState", MethodType.methodType(result));
          break;
        } catch (NoSuchMethodException other) {
          // try the next return type
        }
      if (get != null) modState = get.asType(MethodType.methodType(Object.class));
    } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
      Viewer.LOG.info("SDL modifier state unavailable for Cmd+W/Cmd+Q: {}", e.toString());
    }
  }
}
