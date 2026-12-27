package lunarviewer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.Minecraft;

/**
 * Lunar's NEW markers: cosmetics you own but haven't hovered in the Locker show a green dot, and so do their
 * categories. Hovering a tile marks it seen, and the Locker menu's "Mark all Cosmetics as seen" marks them all.
 * Like Lunar's {@code knownCosmetics} ({@code settings/game/internal.json}), one list serves every account on this
 * install: {@code config/lunarviewer/seen.txt}, one cosmetic id per line. Real Lunar's own list stays its own.
 */
final class SeenCosmetics {
  private static final Set<Integer> seen = new HashSet<>();
  private static boolean loaded, dirty;

  private SeenCosmetics() {}

  private static Path dir() {
    return Minecraft.getInstance().gameDir.toPath().resolve("config/lunarviewer");
  }

  private static void load() {
    if (loaded) return;
    loaded = true;
    Path file = dir().resolve("seen.txt");
    // Before 0.1.0's stage 12 the list was per account (seen-<uuid>.txt); the current account's seeds the shared one.
    if (!Files.exists(file)) file = dir().resolve("seen-" + Minecraft.getInstance().getSession().getProfile().getId() + ".txt");
    try {
      for (String line : Files.readAllLines(file, StandardCharsets.UTF_8))
        if (!line.isBlank()) seen.add(Integer.parseInt(line.trim()));
    } catch (IOException | NumberFormatException missing) {
      // First use: everything you own is new, as in Lunar.
    }
  }

  /** Whether a cosmetic you have (expired ones too) still shows Lunar's NEW dot; never for unowned rewards. */
  static boolean isNew(Locker.Item item) {
    if (!LunarConfig.showNewBubbles || item.kind != Locker.Kind.COSMETIC || !Locker.ownedEver(item)) return false;
    load();
    return !seen.contains(item.id);
  }

  static void see(Locker.Item item) {
    load();
    if (item.kind == Locker.Kind.COSMETIC && seen.add(item.id)) dirty = true;
  }

  static void seeAll(Collection<Locker.Item> items) {
    for (Locker.Item item : items) see(item);
  }

  /** Written when the Locker closes. */
  static void save() {
    if (!dirty) return;
    dirty = false;
    try {
      Files.createDirectories(dir());
      StringBuilder out = new StringBuilder();
      for (int id : new TreeSet<>(seen)) out.append(id).append('\n');
      Files.write(dir().resolve("seen.txt"), out.toString().getBytes(StandardCharsets.UTF_8));
    } catch (IOException e) {
      Viewer.LOG.warn("Couldn't save seen cosmetics: {}", e.toString());
    }
  }
}
