package lunarviewer;

import java.lang.reflect.Field;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

/**
 * Lunar's emote camera (EmoteManager): starting your own emote in first person switches to third person
 * (behind) and remembers that it did; any stop returns to first person only if it did. Starting an emote while
 * one is playing clears the flag, so a chained emote leaves you in third person (Lunar does the same).
 * Seen in real Lunar 1.8.9: start in F5 stays in F5 after the stop; chained emotes stay in third person.
 *
 * <p>Lunar's own Freelook treats an emote-forced F5 as first person: a stop during Freelook leaves the camera
 * alone, and ending Freelook goes back to first person. OneClient's Freelook mod saves the perspective when it
 * starts and restores it when it ends, so the same is done by editing what it saved ({@link Freelook}).
 */
final class EmoteCamera {
  private static boolean forced;

  private EmoteCamera() {}

  /** Your own emote started playing locally; {@code chained} when it replaced one that was still playing. */
  static void started(boolean chained) {
    Minecraft mc = Minecraft.getInstance();
    if (mc.player == null || mc.options == null) return;
    mc.options.perspective = onStart(mc.options.perspective, mc.player.isSneaking(), chained);
  }

  /** Your own emote stopped, for any reason. */
  static void stopped() {
    Minecraft mc = Minecraft.getInstance();
    if (mc.options == null) return;
    if (forced && Freelook.active()) {
      // Freelook ends in first person instead; the camera stays as Freelook has it until then.
      forced = false;
      Freelook.restoreTo(0);
      return;
    }
    mc.options.perspective = onStop(mc.options.perspective);
  }

  /** Every tick: Freelook started during a forced F5 restores to first person, as Lunar's does. */
  static void tick() {
    if (forced && Freelook.active() && Freelook.restoresTo() == 1) Freelook.restoreTo(0);
  }

  /** The perspective after a start, updating the flag. 0 is first person, 1 third person behind. */
  static int onStart(int perspective, boolean sneaking, boolean chained) {
    if (chained) forced = false;
    if (perspective != 0 || sneaking) return perspective;
    forced = true;
    return 1;
  }

  /** The perspective after a stop, clearing the flag. */
  static int onStop(int perspective) {
    boolean restore = forced;
    forced = false;
    return restore ? 0 : perspective;
  }

  /**
   * OneClient's Freelook mod (id {@code freelook}), read by reflection so it stays optional: whether it is active
   * and which perspective it restores when it ends. Inert if the mod is missing or its fields change.
   */
  static final class Freelook {
    private static Object handler;
    private static Field toggled, last;

    static {
      if (FabricLoader.getInstance().isModLoaded("freelook")) {
        try {
          Class<?> type = Class.forName("org.codeberg.chromatic.freelook.handler.FreelookHandler");
          handler = type.getField("INSTANCE").get(null);
          toggled = type.getField("freelookToggled");
          last = type.getDeclaredField("lastPerspective");
          last.setAccessible(true);
        } catch (ReflectiveOperationException | RuntimeException incompatible) {
          handler = null;
          Viewer.LOG.warn("Freelook found but not recognised; emote camera ignores it");
        }
      }
    }

    private Freelook() {}

    static boolean active() {
      try {
        return handler != null && toggled.getBoolean(handler);
      } catch (IllegalAccessException e) {
        return false;
      }
    }

    static int restoresTo() {
      try {
        return handler == null ? -1 : last.getInt(handler);
      } catch (IllegalAccessException e) {
        return -1;
      }
    }

    static void restoreTo(int perspective) {
      try {
        if (handler != null) last.setInt(handler, perspective);
      } catch (IllegalAccessException ignored) {
      }
    }
  }
}
