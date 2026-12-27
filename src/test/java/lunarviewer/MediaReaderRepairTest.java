package lunarviewer;

import java.nio.file.Files;
import java.nio.file.Path;

/** {@link MediaReaderRepair#broken}: a copy missing its framework binary (what macOS's temp cleanup leaves) is broken. */
public final class MediaReaderRepairTest {
  public static void main(String[] args) throws Exception {
    Path copy = Files.createTempDirectory("reader");
    Path binary = copy.resolve("MediaRemoteAdapter.framework/Versions/A/MediaRemoteAdapter");
    Files.createDirectories(binary.getParent());
    Files.writeString(copy.resolve("mediaremote-adapter.pl"), "");
    Files.writeString(binary, "");
    if (MediaReaderRepair.broken(copy)) throw new AssertionError("a whole copy counts as broken");
    Files.delete(binary);
    if (!MediaReaderRepair.broken(copy)) throw new AssertionError("a copy without its framework binary counts as whole");
    System.out.println("MediaReaderRepairTest passed");
  }
}
