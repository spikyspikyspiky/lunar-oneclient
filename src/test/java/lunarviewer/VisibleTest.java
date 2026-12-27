package lunarviewer;

import java.util.List;
import java.util.UUID;

/**
 * {@link Viewer#visible} is null for a player who wears nothing, so the per-player-per-frame callers stop there. It
 * answers before reading the game or the settings, which is what keeps a crowd of non-wearers cheap.
 */
public final class VisibleTest {
  public static void main(String[] args) {
    Viewer.on = true;
    UUID nobody = UUID.randomUUID(), empty = UUID.randomUUID();
    Viewer.cosmetics.put(empty, List.of());
    if (Viewer.visible(nobody) != null) throw new AssertionError("a player without a push shows cosmetics");
    if (Viewer.visible(empty) != null) throw new AssertionError("an empty push shows a list");
    System.out.println("VisibleTest passed");
  }
}
