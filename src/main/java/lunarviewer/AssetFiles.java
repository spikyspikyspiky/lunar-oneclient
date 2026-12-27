package lunarviewer;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/**
 * Public content-addressed Lunar assets. Lunar's asset index maps each resource path to a SHA-1, and
 * the CDN serves the file under that hash. Files are cached under {@code config/lunarviewer/assets}.
 */
final class AssetFiles {
  private static final String CDN = "https://textures.lunarclientcdn.com/";
  private static final String PREFIX = "assets/lunar/";
  /** Resource path (without {@code assets/lunar/}) to SHA-1; empty until {@link #loadIndex} runs. */
  private static volatile Map<String, String> index = Map.of();
  private static Path cache, indexFile;

  static void initialize(File gameDirectory) {
    Path root = gameDirectory.toPath().resolve("config/lunarviewer");
    cache = root.resolve("assets");
    indexFile = root.resolve("asset-index.txt");
  }

  static boolean indexed() {
    return !index.isEmpty();
  }

  /**
   * Loads the current asset index. Lunar's launch API names it ({@link LaunchApi}, asked once per launch); the index
   * itself is a CDN file checked against its SHA-1 and kept on disk. If the API can't be reached, the copy on disk is
   * used.
   */
  static void loadIndex(String installationId) throws IOException {
    String text;
    try {
      String sha1 = indexSha1(LaunchApi.response(installationId));
      if (!sha1.matches("[0-9a-f]{40}")) throw new IOException("Invalid index hash");
      byte[] cached = Files.isRegularFile(indexFile) ? Files.readAllBytes(indexFile) : null;
      byte[] bytes = cached != null && digest(cached).equals(sha1)
          ? cached
          : Http.get(CDN + "index/" + sha1).header("User-Agent", Backend.agent()).header("X-Installation-Id", installationId)
              .bytes(32 * 1024 * 1024);
      if (!digest(bytes).equals(sha1)) throw new IOException("Asset index checksum mismatch");
      if (bytes != cached) write(indexFile, bytes);
      text = new String(bytes, StandardCharsets.UTF_8);
    } catch (Exception e) {
      if (!Files.isRegularFile(indexFile)) throw e instanceof IOException io ? io : new IOException(e);
      Viewer.LOG.warn("Using the saved Lunar asset index; the current one is unavailable: {}", Backend.describe(e));
      text = new String(Files.readAllBytes(indexFile), StandardCharsets.UTF_8);
    }
    useIndex(text);
  }

  /** The asset index the launch response names ({@code textures.jitIndexSha1}, lower-cased), as Lunar's game reads it. */
  static String indexSha1(JsonObject launch) {
    try {
      return JsonFields.string(JsonFields.object(launch, "textures"), "jitIndexSha1").toLowerCase(Locale.ROOT);
    } catch (JsonFields.Missing missing) {
      throw new IllegalArgumentException("Launch response: " + missing.getMessage(), missing);
    }
  }

  /** Installs an index in Lunar's text format ({@code assets/lunar/<path> <sha1> <size> <time>} lines). */
  static void useIndex(String text) throws IOException {
    Map<String, String> parsed = parseIndex(text);
    if (parsed.isEmpty()) throw new IOException("Empty asset index");
    index = parsed;
  }

  /** Index lines to resource paths and hashes; lines outside {@code assets/lunar/} are skipped. */
  private static Map<String, String> parseIndex(String text) {
    Map<String, String> result = new HashMap<>();
    for (String line : text.split("\n")) {
      String[] parts = line.trim().split(" ");
      if (parts.length < 4) continue;
      String path = String.join(" ", Arrays.copyOf(parts, parts.length - 3)), hash = parts[parts.length - 3];
      if (path.startsWith(PREFIX) && hash.matches("[0-9a-f]{40}")) result.put(path.substring(PREFIX.length()), hash);
    }
    return result;
  }

  /** The content hash of {@code resource}, or null when the manifest doesn't list it. */
  static String find(String resource) {
    try { return hash(resource); }
    catch (IOException absent) { return null; }
  }

  static String hash(String resource) throws IOException {
    String path = resource;
    int colon = path.indexOf(':');
    if (colon >= 0) {
      String namespace = path.substring(0, colon);
      if (!namespace.equals("lunar") && !namespace.equals("lunar-jit"))
        throw new IOException("Unknown asset namespace");
      path = path.substring(colon + 1);
    }
    String hash = index.get(path);
    if (hash == null) throw new IOException("Asset absent from manifest: " + path);
    return hash;
  }

  static boolean exists(String resource) {
    return find(resource) != null;
  }

  static JsonObject json(String resource) throws IOException {
    JsonElement json = parse(resource);
    if (!json.isJsonObject()) throw new IOException(resource + " is not a JSON object");
    return json.getAsJsonObject();
  }

  static JsonArray array(String resource) throws IOException {
    JsonElement json = parse(resource);
    if (!json.isJsonArray()) throw new IOException(resource + " is not a JSON array");
    return json.getAsJsonArray();
  }

  static JsonElement parse(String resource) throws IOException {
    try {
      return new JsonParser().parse(new String(read(hash(resource), 8 * 1024 * 1024), StandardCharsets.UTF_8));
    } catch (RuntimeException malformed) {
      throw new IOException("Invalid " + resource, malformed);
    }
  }

  static byte[] read(String hash, int limit) throws IOException {
    if (!hash.matches("[0-9a-f]{40}")) throw new IOException("Invalid asset hash");
    Path file = cache == null ? null : cache.resolve(hash);
    if (file != null && Files.isRegularFile(file) && Files.size(file) <= limit) {
      byte[] bytes = Files.readAllBytes(file);
      if (digest(bytes).equals(hash)) return bytes;
    }
    // Lunar's game downloads ({@code u.h.e.c}): its CDN User-Agent, the installation id and a 30 s timeout.
    byte[] bytes = Http.get(CDN + "file/" + hash).header("User-Agent", ClientVersion.cdnAgent())
        .header("X-Installation-Id", Installation.id()).timeout(30_000).bytes(limit);
    if (!digest(bytes).equals(hash)) throw new IOException("Asset checksum mismatch");
    if (file != null) {
      // The download is already verified; a failed cache write (full disk, or another thread moving
      // the same file into place on Windows) only costs a re-download later.
      try {
        write(file, bytes);
      } catch (IOException e) {
        Viewer.LOG.warn("Couldn't cache Lunar asset {}: {}", hash, Backend.describe(e));
      }
    }
    return bytes;
  }

  /** Writes through a temporary file, so a crash never leaves a partial file. */
  private static void write(Path file, byte[] bytes) throws IOException {
    Files.createDirectories(file.getParent());
    Path temporary = Files.createTempFile(file.getParent(), file.getFileName().toString(), ".tmp");
    try {
      Files.write(temporary, bytes);
      Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
    } finally { Files.deleteIfExists(temporary); }
  }

  private static String digest(byte[] bytes) {
    try {
      byte[] digest = MessageDigest.getInstance("SHA-1").digest(bytes);
      StringBuilder value = new StringBuilder(40);
      for (byte b : digest) value.append(String.format(Locale.ROOT, "%02x", b & 255));
      return value.toString();
    } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
  }
}
