package lunarviewer;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import lunarviewer.ClientVersion.Build;
import lunarviewer.ClientVersion.Source;

/** Game version comparison, ignoring an older installed Lunar, the build cache, and the launch response's lunar.jar. */
public final class ClientVersionTest {
  public static void main(String[] args) throws Exception {
    check(ClientVersion.compare("2.23.24-2648", "2.20.0-2400") > 0, "newer minor wins");
    check(ClientVersion.compare("2.23.100-1", "2.23.24-9999") > 0, "components compare as numbers");
    check(ClientVersion.compare("2.23.24-2649", "2.23.24-2648") > 0, "build number breaks a tie");
    check(ClientVersion.compare("2.23.24", "2.23.24-0") == 0, "a missing build number is 0");

    Path temp = Files.createTempDirectory("client-version");
    Path missing = temp.resolve("absent/lunar.jar");
    check(ClientVersion.newest(ClientVersion.candidates(missing, null)).build() == Build.BAKED, "no install: baked");

    // The friend's case: an outdated Lunar install must not lower the version presented.
    Path old = jar(temp.resolve("old.jar"), buildData("2.20.0-2400", "1234567"));
    List<Source> stale = ClientVersion.candidates(old, null);
    check(stale.size() == 2 && stale.get(1).build().version().equals("2.20.0-2400"), "old install is read");
    check(ClientVersion.newest(stale).build() == Build.BAKED, "older install is ignored, baked used whole");

    Path newer = jar(temp.resolve("new.jar"), buildData("2.24.0-2700", "abcdef0"));
    Build installed = ClientVersion.newest(ClientVersion.candidates(newer, null)).build();
    check(installed.version().equals("2.24.0-2700") && installed.gitHash().equals("abcdef0"), "newer install wins whole");

    check(ClientVersion.parseBuild("lunarVersion=2.30.0-1\ngitBranch=master\n") == null, "partial build data is rejected");

    // A build read from the current lunar.jar is cached with its SHA-1 and becomes a candidate.
    Path cache = temp.resolve("lunar-build.txt");
    Build current = ClientVersion.parseBuild(buildData("2.25.1-2800", "fedcba9"));
    String sha1 = "a880aa4fbecb48ab07d444ba5cad01e8ae6c5e51";
    Files.writeString(cache, ClientVersion.cacheText(sha1, current));
    check(current.equals(ClientVersion.cached(cache, sha1)) && ClientVersion.cached(cache, "0".repeat(40)) == null, "cache keyed by SHA-1");
    Source picked = ClientVersion.newest(ClientVersion.candidates(old, cache));
    check(picked.build().equals(current), "cached current build beats baked and old install");

    // The launch response's artifacts, shaped like Lunar's.
    JsonObject response = new JsonParser().parse("""
        {"success":true,"canaryToken":"control:592013eb,6c214fa2","launchTypeData":{"mainClass":"x","artifacts":[
          {"name":"lunar-lang.jar","sha1":"4d19fc4743c0cf78697ebd0603bde9b2496000cb","url":"https://multiver-releases.lunarclientprod.com/lunar-lang.jar/4d19fc4743c0cf78697ebd0603bde9b2496000cb","type":"CLASS_PATH"},
          {"name":"lunar.jar","sha1":"A880AA4FBECB48AB07D444BA5CAD01E8AE6C5E51","url":"https://multiver-releases.lunarclientprod.com/lunar.jar/a880aa4fbecb48ab07d444ba5cad01e8ae6c5e51","type":"CLASS_PATH"}]}}
        """).getAsJsonObject();
    LaunchApi.Artifact artifact = LaunchApi.artifact(response, "lunar.jar");
    check(artifact != null && artifact.sha1().equals(sha1) && artifact.url().endsWith("/lunar.jar/" + sha1), "lunar.jar artifact");
    check(LaunchApi.artifact(response, "absent.jar") == null, "missing artifact");
    JsonObject foreign = new JsonParser().parse("{\"launchTypeData\":{\"artifacts\":[{\"name\":\"lunar.jar\",\"sha1\":\"" + sha1
        + "\",\"url\":\"https://example.com/lunar.jar\"}]}}").getAsJsonObject();
    check(LaunchApi.artifact(foreign, "lunar.jar") == null, "only Lunar's release host");
    check(LaunchApi.artifact(new JsonObject(), "lunar.jar") == null, "no artifacts");
    check(LaunchApi.canaryToken(response).equals("control:592013eb,6c214fa2") && LaunchApi.canaryToken(foreign).isEmpty()
        && LaunchApi.canaryToken(new JsonParser().parse("{\"canaryToken\":{}}").getAsJsonObject()).isEmpty(), "canary token");
    System.out.println("ClientVersionTest passed");
  }

  private static String buildData(String version, String hash) {
    return "# Build data for Lunar Client\ngitBranch=master\ngitHash=" + hash + "\nfullGitHash=" + hash + "0000\nproduction=true\nlunarVersion="
        + version + "\nuiBranch=mc-multiver:master\nuiGitHash=" + hash + "0000\n";
  }

  private static Path jar(Path file, String buildData) throws Exception {
    try (OutputStream out = Files.newOutputStream(file); ZipOutputStream zip = new ZipOutputStream(out)) {
      zip.putNextEntry(new ZipEntry("lunarBuildData.txt"));
      zip.write(buildData.getBytes(StandardCharsets.UTF_8));
      zip.closeEntry();
    }
    return file;
  }

  private static void check(boolean ok, String what) {
    if (!ok) throw new AssertionError(what);
  }
}
