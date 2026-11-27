package lunarviewer;

import com.google.gson.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Public content-addressed Lunar assets, resolved through the bundled manifest. */
final class AssetFiles {
  private static final Map<String, String> index = new HashMap<>();
  private static Path cache;

  static void initialize(File gameDirectory) throws IOException {
    cache = gameDirectory.toPath().resolve("config/lunarviewer/assets");
    try (Reader reader = new InputStreamReader(AssetFiles.class.getResourceAsStream(
        "/assets/lunarviewer/asset-index.json"), StandardCharsets.UTF_8)) {
      for (Map.Entry<String, JsonElement> entry : new JsonParser().parse(reader).getAsJsonObject().entrySet())
        index.put(entry.getKey(), entry.getValue().getAsString());
    }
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
    try { hash(resource); return true; }
    catch (IOException ignored) { return false; }
  }

  static JsonObject json(String resource) throws IOException {
    return new JsonParser().parse(new String(read(hash(resource), 8 * 1024 * 1024),
        StandardCharsets.UTF_8)).getAsJsonObject();
  }

  static byte[] read(String hash, int limit) throws IOException {
    if (!hash.matches("[0-9a-f]{40}")) throw new IOException("Invalid asset hash");
    Path file = cache == null ? null : cache.resolve(hash);
    if (file != null && Files.isRegularFile(file) && Files.size(file) <= limit) {
      byte[] bytes = Files.readAllBytes(file);
      if (digest(bytes).equals(hash)) return bytes;
    }
    HttpURLConnection connection = (HttpURLConnection)
        new URL("https://textures.lunarclientcdn.com/file/" + hash).openConnection();
    connection.setRequestProperty("User-Agent", Backend.agent());
    connection.setConnectTimeout(10000);
    connection.setReadTimeout(10000);
    connection.setInstanceFollowRedirects(false);
    byte[] bytes;
    try (InputStream in = connection.getInputStream()) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      byte[] buffer = new byte[8192]; int count;
      while ((count = in.read(buffer)) >= 0) {
        if (out.size() + count > limit) throw new IOException("Oversized asset");
        out.write(buffer, 0, count);
      }
      bytes = out.toByteArray();
    } finally { connection.disconnect(); }
    if (!digest(bytes).equals(hash)) throw new IOException("Asset checksum mismatch");
    if (file != null) {
      Files.createDirectories(file.getParent());
      Path temporary = Files.createTempFile(file.getParent(), hash, ".tmp");
      try {
        Files.write(temporary, bytes);
        Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
      } finally { Files.deleteIfExists(temporary); }
    }
    return bytes;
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
