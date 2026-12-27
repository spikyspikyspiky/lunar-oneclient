package lunarviewer;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.net.URI;
import java.util.Locale;

/**
 * Lunar's launch API ({@code POST api.lunarclientprod.com/launcher/launch}), asked once per launch as Lunar's launcher
 * does: an anonymous request (installation id, OS, architecture, launcher version; no account data). The response names
 * the asset index ({@link AssetFiles#loadIndex}), the current game artifacts, whose {@code lunar.jar}
 * {@link ClientVersion#refresh} reads when the authenticator refuses the version the mod presents, and the canary token
 * the game socket requires in the handshake ({@link #canaryToken}).
 */
final class LaunchApi {
  /** A downloadable game artifact: its SHA-1 and URL. */
  record Artifact(String sha1, String url) {}

  private static boolean asked;
  private static long askedAt;
  private static JsonObject response;

  /** The launch response; the first call asks the API, later ones reuse its answer (or its failure). */
  static synchronized JsonObject response(String installationId) throws IOException {
    if (!asked) {
      asked = true;
      askedAt = System.currentTimeMillis();
      // The request carries the launcher version, so check Lunar's release feed first.
      LauncherVersion.refresh();
      response = Http.post("https://api.lunarclientprod.com/launcher/launch", request(installationId))
          .header("User-Agent", Backend.agent())
          .header("X-Installation-Id", installationId)
          .json(1024 * 1024)
          .getAsJsonObject();
    }
    if (response == null) throw new IOException("The launch API was unavailable");
    return response;
  }

  /**
   * Lets the next {@link #response} ask the API again if this launch's answer is at least {@code minAgeMs} old. For the
   * game socket's 1013 refusal of a canary token it no longer accepts. True when it will ask again.
   */
  static synchronized boolean renew(long minAgeMs) {
    if (!asked || System.currentTimeMillis() - askedAt < minAgeMs) return false;
    asked = false;
    response = null;
    return true;
  }

  /**
   * The response's {@code canaryToken} (seen {@code "control:<hex>,<hex>"}), or "" when it has none. Lunar's launcher
   * passes it to its game, which sends it in the handshake's field 10; since 2026-12-10 the game socket closes a
   * handshake without it with 1013 "Too many connections, try again later".
   */
  static String canaryToken(JsonObject response) {
    JsonElement token = response.get("canaryToken");
    if (token == null || !token.isJsonPrimitive() || !token.getAsJsonPrimitive().isString()) return "";
    String text = token.getAsString();
    return text.length() <= 1024 ? text : "";
  }

  /**
   * The artifact called {@code name} in {@code launchTypeData.artifacts}, or null. Only a well-formed SHA-1 and an
   * https URL on Lunar's release host are accepted.
   */
  static Artifact artifact(JsonObject response, String name) {
    try {
      for (JsonElement element : response.getAsJsonObject("launchTypeData").getAsJsonArray("artifacts")) {
        JsonObject artifact = element.getAsJsonObject();
        if (!name.equals(artifact.get("name").getAsString())) continue;
        String sha1 = artifact.get("sha1").getAsString().toLowerCase(Locale.ROOT), url = artifact.get("url").getAsString();
        URI uri = URI.create(url);
        boolean trusted = "https".equals(uri.getScheme()) && uri.getHost() != null && uri.getHost().endsWith(".lunarclientprod.com");
        return sha1.matches("[0-9a-f]{40}") && trusted ? new Artifact(sha1, url) : null;
      }
    } catch (RuntimeException malformed) {
      // a missing or odd field: no artifact
    }
    return null;
  }

  /** The request body, with the fields Lunar's API requires. */
  private static String request(String installationId) {
    JsonObject body = new JsonObject();
    body.addProperty("installation_id", installationId);
    body.addProperty("os", launcherOs(System.getProperty("os.name", "")));
    body.addProperty("os_release", System.getProperty("os.version"));
    body.addProperty("arch", launcherArch(System.getProperty("os.arch", "")));
    body.addProperty("launcher_version", LauncherVersion.current());
    body.addProperty("version", "1.8.9");
    body.addProperty("branch", "master");
    body.addProperty("module", "lunar");
    return body.toString();
  }

  /** Java's {@code os.name} as Lunar's launcher (Electron's {@code process.platform}) names it: win32, darwin or linux. */
  static String launcherOs(String osName) {
    String os = osName.toLowerCase(Locale.ROOT);
    return os.contains("win") ? "win32" : os.contains("mac") ? "darwin" : "linux";
  }

  /** Java's {@code os.arch} (amd64, x86_64, aarch64) as Electron's {@code process.arch}: arm64 or x64. */
  static String launcherArch(String arch) {
    String a = arch.toLowerCase(Locale.ROOT);
    return a.contains("aarch64") || a.contains("arm") ? "arm64" : "x64";
  }
}
