package lunarviewer;

import org.polyfrost.oneconfig.api.toggle.v1.ModToggle;

/**
 * The master switch on the mod's OneConfig card (the {@code oneconfig:toggle} entrypoint; OneConfig loads this class
 * only when it is installed). The state is {@link Viewer#on}, saved as {@link LunarConfig#masterSwitch}, on by default;
 * a change runs {@link Viewer#switchTo} on the client thread.
 */
public final class ModSwitch implements ModToggle {
  @Override
  public boolean isEnabled() {
    return Viewer.on;
  }

  @Override
  public void setEnabled(boolean enabled) {
    set(enabled);
  }

  /** Switches the mod on or off on the client thread (at once when called there, as OneConfig's card is). */
  static void set(boolean enabled) {
    net.minecraft.client.Minecraft.getInstance().executeTask(() -> Viewer.switchTo(enabled));
  }
}
