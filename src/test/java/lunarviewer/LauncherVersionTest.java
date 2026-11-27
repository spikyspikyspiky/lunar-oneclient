package lunarviewer;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lunarviewer.LauncherVersion.Candidate;

/** Version parsing, numeric comparison, picking the newest source, and reading an app.asar. */
public final class LauncherVersionTest {
  public static void main(String[] args) throws Exception {
    check(LauncherVersion.normalize(" 3.7.41\n").equals("3.7.41-ow"), "bare versions gain -ow");
    check(LauncherVersion.normalize("3.7.40-ow").equals("3.7.40-ow"), "-ow is kept");
    for (String bad : new String[] {"", "3.7", "3.7.40-beta", "v3.7.40", "3.7.40-ow\n<html>", "1.2.9999999999"})
      check(LauncherVersion.normalize(bad) == null, "rejects " + bad);

    check(LauncherVersion.compare("3.7.100-ow", "3.7.40-ow") > 0, "components compare as numbers");
    check(LauncherVersion.compare("3.10.0-ow", "3.9.99-ow") > 0, "minor beats patch");
    check(LauncherVersion.compare("3.7.40-ow", "3.7.40") == 0, "suffix doesn't affect order");

    Candidate baked = new Candidate("3.7.40-ow", "baked");
    Candidate local = new Candidate("3.7.39-ow", "local");
    Candidate newer = new Candidate("3.8.0-ow", "newer install");
    check(LauncherVersion.pick(List.of(baked)) == baked, "baked alone");
    check(LauncherVersion.pick(List.of(baked, local)) == baked, "older install is ignored");
    check(LauncherVersion.pick(List.of(baked, newer)) == newer, "newer install wins");
    check(LauncherVersion.pick(List.of(baked, new Candidate("3.7.40-ow", "tie"))) == baked, "earlier wins a tie");

    check("3.8.2-ow".equals(LauncherVersion.feedVersion("version: 3.8.2-ow\nfiles:\n  - url: x\n")), "feed version line");
    check("3.8.2-ow".equals(LauncherVersion.feedVersion("version: '3.8.2-ow'\n")), "quoted feed version");
    check(LauncherVersion.feedVersion("files:\n  version: 1\n") == null, "no version line");
    check("3.8.2-ow".equals(LauncherVersion.fileVersion("Lunar Client v3.8.2-ow-arm64.dmg")), "dmg name");
    check("3.8.2-ow".equals(LauncherVersion.fileVersion("Lunar Client-3.8.2-ow.AppImage")), "AppImage name");
    check(LauncherVersion.fileVersion("Download?ExtensionId=abc") == null, "no version in name");

    Path asar = Files.createTempFile("lunar", ".asar");
    try {
      Files.write(asar, asar("{\"name\":\"lunarclient\",\"version\":\"3.7.40-ow\"}"));
      check(LauncherVersion.asarVersion(asar).equals("3.7.40-ow"), "reads package.json from app.asar");
    } finally {
      Files.delete(asar);
    }
    System.out.println("LauncherVersionTest passed: normalize, compare, pick, asar");
  }

  /** A minimal app.asar holding one package.json, laid out the way Electron writes it. */
  private static byte[] asar(String packageJson) {
    byte[] pkg = packageJson.getBytes(StandardCharsets.UTF_8);
    byte[] index = ("{\"files\":{\"package.json\":{\"size\":" + pkg.length + ",\"offset\":\"0\"}}}")
        .getBytes(StandardCharsets.UTF_8);
    int padded = (index.length + 3) & ~3;
    ByteBuffer out = ByteBuffer.allocate(16 + padded + pkg.length).order(ByteOrder.LITTLE_ENDIAN);
    out.putInt(4).putInt(8 + padded).putInt(4 + padded).putInt(index.length).put(index);
    out.position(16 + padded).put(pkg);
    return out.array();
  }

  private static void check(boolean ok, String what) {
    if (!ok) throw new AssertionError(what);
  }
}
