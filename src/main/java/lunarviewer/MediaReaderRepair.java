package lunarviewer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

/**
 * Keeps EvergreenHUD's Media Player HUD working on macOS (not a Lunar feature; runs even with the mod switched off).
 *
 * <p>EvergreenHUD unpacks its song reader (a perl script plus {@code MediaRemoteAdapter.framework}) into
 * {@code $TMPDIR/evergreenhud-mediaremote/<hash>/} and reuses it while the script and the framework folder exist.
 * macOS's periodic temp cleanup deletes files there that haven't been used for a few days but leaves the folders, so
 * the framework loses its binary, the reader exits with "Framework not found" every time, and the HUD stays hidden
 * for good. At startup, before any HUD loads, a copy whose framework binary is missing is deleted so EvergreenHUD
 * unpacks a fresh one.
 */
final class MediaReaderRepair {
  private MediaReaderRepair() {}

  static void run() {
    if (!System.getProperty("os.name", "").startsWith("Mac")) return;
    Path root = Path.of(System.getProperty("java.io.tmpdir"), "evergreenhud-mediaremote");
    if (!Files.isDirectory(root)) return;
    try (Stream<Path> copies = Files.list(root)) {
      copies.filter(MediaReaderRepair::broken).forEach(MediaReaderRepair::delete);
    } catch (IOException | RuntimeException e) {
      Viewer.LOG.warn("Couldn't check EvergreenHUD's media reader: {}", e.toString());
    }
  }

  /** An unpacked copy whose script or framework binary is gone. */
  static boolean broken(Path copy) {
    return Files.isDirectory(copy) && (!Files.isRegularFile(copy.resolve("mediaremote-adapter.pl"))
        || !Files.isRegularFile(copy.resolve("MediaRemoteAdapter.framework/Versions/A/MediaRemoteAdapter")));
  }

  private static void delete(Path copy) {
    try (Stream<Path> all = Files.walk(copy)) {
      for (Path p : all.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
      Viewer.LOG.info("Removed EvergreenHUD's damaged media reader ({}); it unpacks a fresh one", copy.getFileName());
    } catch (IOException | RuntimeException e) {
      Viewer.LOG.warn("Couldn't remove EvergreenHUD's damaged media reader: {}", e.toString());
    }
  }
}
