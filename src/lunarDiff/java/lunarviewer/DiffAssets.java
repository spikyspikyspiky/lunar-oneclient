package lunarviewer;

import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.ZipFile;

/**
 * Lunar's asset catalog for the harness: the index (path to SHA-1) the mod saved under OneClient's
 * {@code config/lunarviewer}, files read from the mod's cache, Lunar's own {@code ~/.lunarclient/textures} or the
 * harness cache ({@code build/lunarDiff/assets}), and otherwise downloaded from Lunar's CDN by hash, as the mod does.
 * Only asset files are fetched; no account data is sent.
 */
final class DiffAssets {
  private static final String CDN = "https://textures.lunarclientcdn.com/file/";
  final Map<String, String> index = new TreeMap<>();
  private final List<Path> caches = new ArrayList<>();
  private final Path own, lunarTextures;
  private final String agent;
  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
  int downloaded;

  DiffAssets(Path lunarJar, Path projectDir) throws IOException {
    Path oneclient = Paths.get(System.getProperty("user.home"),
        "Library/Application Support/Polyfrost/OneClient/.minecraft/config/lunarviewer");
    Path override = Optional.ofNullable(System.getProperty("lunarDiff.index")).map(Paths::get).orElse(null);
    Path indexFile = override != null ? override : oneclient.resolve("asset-index.txt");
    own = projectDir.resolve("build/lunarDiff/assets");
    Files.createDirectories(own);
    if (!Files.isRegularFile(indexFile)) indexFile = own.resolve("asset-index.txt");
    if (!Files.isRegularFile(indexFile))
      throw new FileNotFoundException("No Lunar asset index: start the mod once (it saves config/lunarviewer/asset-index.txt)"
          + " or set -DlunarDiff.index=<file>");
    for (String line : Files.readAllLines(indexFile, StandardCharsets.UTF_8)) {
      String[] p = line.trim().split(" ");
      if (p.length < 4 || !p[0].startsWith("assets/lunar/")) continue;
      String path = String.join(" ", Arrays.copyOf(p, p.length - 3)).substring("assets/lunar/".length());
      index.put(path, p[p.length - 3]);
    }
    caches.add(oneclient.resolve("assets"));
    caches.add(own);
    lunarTextures = Paths.get(System.getProperty("user.home"), ".lunarclient/textures/assets/lunar");
    String hash = "unknown";
    try (ZipFile z = new ZipFile(lunarJar.toFile())) {
      var e = z.getEntry("lunarBuildData.txt");
      if (e != null)
        for (String l : new String(z.getInputStream(e).readAllBytes(), StandardCharsets.UTF_8).split("\n"))
          if (l.startsWith("gitHash=")) hash = l.substring(8).trim();
    }
    agent = "LunarClient/" + hash;
  }

  boolean has(String path) {
    return index.containsKey(path);
  }

  String text(String path) throws IOException {
    return new String(bytes(path), StandardCharsets.UTF_8);
  }

  byte[] bytes(String path) throws IOException {
    String hash = index.get(path);
    if (hash == null) throw new FileNotFoundException("Not in Lunar's index: " + path);
    for (Path c : caches) {
      byte[] b = verified(c.resolve(hash), hash);
      if (b != null) return b;
    }
    byte[] b = verified(lunarTextures.resolve(path), hash);
    if (b != null) return b;
    b = fetch(hash, -1);
    if (!sha1(b).equals(hash)) throw new IOException("Checksum mismatch for " + path);
    Path tmp = Files.createTempFile(own, hash, ".tmp");
    Files.write(tmp, b);
    Files.move(tmp, own.resolve(hash), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    downloaded++;
    return b;
  }

  /** The first bytes of an asset (an image header), from a cached copy or a ranged CDN request. */
  byte[] head(String path, int length) throws IOException {
    String hash = index.get(path);
    if (hash == null) throw new FileNotFoundException(path);
    for (Path c : caches) if (Files.isRegularFile(c.resolve(hash))) return prefix(c.resolve(hash), length);
    Path heads = own.resolve("heads");
    Files.createDirectories(heads);
    Path h = heads.resolve(hash);
    if (Files.isRegularFile(h) && Files.size(h) >= length) return prefix(h, length);
    byte[] b = fetch(hash, length);
    Files.write(h, b);
    return b;
  }

  /** Fetches many assets with a few threads; failures are returned, not thrown. */
  Map<String, String> prefetch(Collection<String> paths) {
    Map<String, String> failed = new ConcurrentHashMap<>();
    ExecutorService pool = Executors.newFixedThreadPool(8);
    for (String p : paths) pool.submit(() -> {
      try { bytes(p); } catch (Exception e) { failed.put(p, String.valueOf(e)); }
    });
    pool.shutdown();
    try { pool.awaitTermination(1, TimeUnit.HOURS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    return failed;
  }

  private byte[] fetch(String hash, int range) throws IOException {
    HttpRequest.Builder r = HttpRequest.newBuilder(URI.create(CDN + hash)).timeout(Duration.ofSeconds(60))
        .header("User-Agent", agent);
    if (range > 0) r.header("Range", "bytes=0-" + (range - 1));
    for (int attempt = 0; ; attempt++)
      try {
        HttpResponse<byte[]> res = http.send(r.build(), HttpResponse.BodyHandlers.ofByteArray());
        if (res.statusCode() / 100 != 2) throw new IOException("HTTP " + res.statusCode() + " for " + hash);
        return res.body();
      } catch (IOException e) {
        if (attempt >= 2) throw e;
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IOException(e);
      }
  }

  private static byte[] prefix(Path p, int n) throws IOException {
    try (InputStream in = Files.newInputStream(p)) {
      return in.readNBytes(n);
    }
  }

  private static byte[] verified(Path p, String hash) throws IOException {
    if (!Files.isRegularFile(p)) return null;
    byte[] b = Files.readAllBytes(p);
    return sha1(b).equals(hash) ? b : null;
  }

  static String sha1(byte[] b) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(b));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
