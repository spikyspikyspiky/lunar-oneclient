package lunarviewer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/**
 * The mod's own installation id: a random UUID kept in {@code config/lunarviewer/installation-id}, so it stays the
 * same across launches as Lunar's does. It's never Lunar's own id. The handshake, the launch API and the CDN send it.
 */
final class Installation {
  private static volatile String id;

  private Installation() {}

  static String id() {
    String known = id;
    if (known != null) return known;
    synchronized (Installation.class) {
      if (id == null) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        id = mc == null || mc.gameDir == null ? UUID.randomUUID().toString()
            : load(mc.gameDir.toPath().resolve("config/lunarviewer/installation-id"));
      }
      return id;
    }
  }

  /** The id stored in {@code file}; a new one is written there first if it's missing or not a UUID. */
  static String load(Path file) {
    try {
      if (Files.isRegularFile(file) && Files.size(file) < 128) {
        String stored = Files.readString(file, StandardCharsets.UTF_8).trim();
        if (UUID.fromString(stored).toString().equals(stored)) return stored;
      }
    } catch (IOException | IllegalArgumentException unreadable) {
      // replaced below
    }
    String fresh = UUID.randomUUID().toString();
    try {
      Files.createDirectories(file.getParent());
      Files.writeString(file, fresh, StandardCharsets.UTF_8);
    } catch (IOException unwritable) {
      Viewer.LOG.warn("Couldn't save the installation id: {}", Backend.describe(unwritable));
    }
    return fresh;
  }
}
