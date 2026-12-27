package lunarviewer;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModOrigin;
import org.slf4j.Logger;

/**
 * A signed self-updater for a Fabric mod released on GitHub. Portable: it uses only the JDK, Gson, SLF4J and Fabric
 * Loader, so another mod copies this file in, changes the package line and wires it up in its client entrypoint:
 *
 * <pre>
 *   new Updater("owner/repo", "modid", "Mod Name", LOG, text -> showToast(text), () -> Config.autoUpdate).start();
 * </pre>
 *
 * <p>{@link #start} returns at once. On a background thread, at most every {@link #CHECK_INTERVAL_MS}, it asks GitHub
 * for the repo's latest release. A release newer than the running build must carry {@code <repo name>-<version>.jar}
 * and {@code <repo name>-<version>.jar.sig}, an Ed25519 signature over the jar's SHA-256 that verifies against
 * {@link #PUBLIC_KEY}, and the jar's fabric.mod.json must name this mod at the release's version; anything else is
 * dropped. The verified jar waits in {@code config/<modid>/update/pending.jar}, the player gets {@code toast} once,
 * and a shutdown hook renames it over this mod's mods-folder entry when the game closes, keeping the entry's file
 * name. OneClient imports a replaced entry on the next launch and switches the old copy off.
 *
 * <p>If the game can't replace its own entry (Windows keeps a running jar locked), {@link Swap}, this file's nested
 * class, runs in a separate JVM, waits for the game to exit and replaces it then. A pending jar that never got swapped
 * (the game was killed) is checked again and re-armed on the next launch. Never downgrades: a release, a downloaded
 * jar and a pending jar must all be newer than the running build. {@code enabled} false (the mod's "Auto-update"
 * switch) stops the check and the swap. See AUTO-UPDATE.md beside the mods' repos.
 *
 * @param repo    GitHub {@code owner/name}; release assets are named after {@code name}
 * @param modId   the mod's Fabric id; also names its config folder
 * @param name    the mod's display name, for the toast
 * @param toast   shows a message in game; called off the client thread
 * @param enabled the Auto-update switch, read at launch and again at shutdown
 */
public record Updater(String repo, String modId, String name, Logger log, Consumer<String> toast, BooleanSupplier enabled) {
  /** X.509 Ed25519 public key shared by all the mods; its private half signs releases ({@code tools/Sign.java}). */
  static final String PUBLIC_KEY = "MCowBQYDK2VwAyEA8vVVmVogqjsysH1uYLlOkUR5p/s5ICy/M50rk3cwbr0=";
  static final long CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L;
  private static final int MAX_JAR = 64 << 20;
  private static final String AGENT = "oneclient-mod-updater";
  /** The copy made in the mods folder just before the swap; OneClient skips dotfiles. */
  private static final String SWAP_SUFFIX = ".update.tmp";
  private static final Pattern VERSION = Pattern.compile("v?(\\d{1,9}(?:\\.\\d{1,9}){0,3})");

  /** A release's version and where its jar and signature download from. */
  record Release(String version, String jarUrl, String sigUrl) {}

  /** A downloaded jar and its signature, verified. */
  record Download(byte[] jar, String sig) {}

  /** Starts the background check; does nothing with the switch off, in a dev run or without a mods-folder entry. */
  public void start() {
    if (!enabled.getAsBoolean()) return;
    ModContainer mod = FabricLoader.getInstance().getModContainer(modId).orElse(null);
    if (mod == null || mod.getOrigin().getKind() != ModOrigin.Kind.PATH) return;
    Path jar = mod.getOrigin().getPaths().get(0);
    if (!Files.isRegularFile(jar)) return; // a dev run's class folder
    String running = mod.getMetadata().getVersion().getFriendlyString();
    String folder = System.getProperty("fabric.modsFolder");
    Path mods = folder != null ? Path.of(folder) : FabricLoader.getInstance().getGameDir().resolve("mods");
    Path dir = FabricLoader.getInstance().getConfigDir().resolve(modId).resolve("update");
    Thread thread = new Thread(() -> {
      try {
        run(dir, mods, jar, running);
      } catch (Exception | LinkageError e) {
        log.warn("Update check failed: {}", e.toString());
      }
    }, name + " updater");
    thread.setDaemon(true);
    thread.start();
  }

  private void run(Path dir, Path mods, Path jar, String running) throws IOException, GeneralSecurityException {
    Path entry = modsEntry(mods, jar);
    if (entry == null) {
      log.info("Auto-update: this jar ({}) isn't in {}; update it by hand", jar.getFileName(), mods);
      return;
    }
    Files.deleteIfExists(swapCopy(entry));
    Files.createDirectories(dir);
    PublicKey key = publicKey(PUBLIC_KEY);
    Path pending = dir.resolve("pending.jar"), pendingSig = dir.resolve("pending.jar.sig");
    String staged = pendingVersion(pending, pendingSig, running, key);
    if (staged != null) {
      arm(pending, entry, staged);
      return;
    }
    Files.deleteIfExists(pending);
    Files.deleteIfExists(pendingSig);

    Path lastCheck = dir.resolve("last-check");
    long now = System.currentTimeMillis();
    if (Files.isRegularFile(lastCheck) && now - Files.getLastModifiedTime(lastCheck).toMillis() < CHECK_INTERVAL_MS) return;
    Files.writeString(lastCheck, Instant.ofEpochMilli(now) + "\n");

    Release release = check("https://api.github.com/repos/" + repo + "/releases/latest", running);
    if (release == null) return;
    log.info("Auto-update: {} {} is out (running {})", name, release.version(), running);
    Download download = download(release, key);
    Path part = dir.resolve("pending.jar.part");
    Files.write(part, download.jar());
    Files.writeString(pendingSig, download.sig());
    Files.move(part, pending, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    arm(pending, entry, release.version());
  }

  /** The latest release at {@code api} when it is newer than {@code running}, else null. */
  Release check(String api, String running) throws IOException {
    JsonElement answer;
    try {
      answer = new JsonParser().parse(new String(get(api, 1 << 20), StandardCharsets.UTF_8));
    } catch (RuntimeException malformed) {
      throw new IOException("Invalid JSON from " + api, malformed);
    }
    Release release = answer.isJsonObject() ? release(answer.getAsJsonObject()) : null;
    return release != null && newer(release.version(), running) ? release : null;
  }

  /** The release a GitHub {@code releases/latest} answer describes: its tag, its jar and the jar's {@code .sig}. */
  Release release(JsonObject latest) {
    if (!latest.has("tag_name") || !latest.has("assets")) return null;
    var tag = VERSION.matcher(latest.get("tag_name").getAsString());
    if (!tag.matches()) return null;
    String jarName = repo.substring(repo.indexOf('/') + 1) + "-" + tag.group(1) + ".jar";
    String jar = null, sig = null;
    for (JsonElement asset : latest.getAsJsonArray("assets")) {
      String assetName = asset.getAsJsonObject().get("name").getAsString();
      String url = asset.getAsJsonObject().get("browser_download_url").getAsString();
      if (assetName.equals(jarName)) jar = url;
      else if (assetName.equals(jarName + ".sig")) sig = url;
    }
    return jar == null || sig == null ? null : new Release(tag.group(1), jar, sig);
  }

  /** Downloads a release's jar; throws unless its signature verifies and it is this mod at the release's version. */
  Download download(Release release, PublicKey key) throws IOException, GeneralSecurityException {
    byte[] jar = get(release.jarUrl(), MAX_JAR);
    String sig = new String(get(release.sigUrl(), 4096), StandardCharsets.UTF_8);
    if (!verify(jar, sig, key)) throw new GeneralSecurityException("bad signature on " + release.version());
    String inside = jarVersion(jar);
    if (!release.version().equals(inside)) throw new GeneralSecurityException("jar says " + inside + ", release says " + release.version());
    return new Download(jar, sig);
  }

  /** Whether {@code sigBase64} is an Ed25519 signature by {@code key} over the SHA-256 of {@code jar}. */
  static boolean verify(byte[] jar, String sigBase64, PublicKey key) {
    try {
      Signature verifier = Signature.getInstance("Ed25519");
      verifier.initVerify(key);
      verifier.update(MessageDigest.getInstance("SHA-256").digest(jar));
      return verifier.verify(Base64.getDecoder().decode(sigBase64.trim()));
    } catch (GeneralSecurityException | IllegalArgumentException e) {
      return false;
    }
  }

  static PublicKey publicKey(String base64) throws GeneralSecurityException {
    return KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(base64)));
  }

  /** The version in a jar's fabric.mod.json when its id is this mod's, else null. */
  String jarVersion(byte[] jar) throws IOException {
    try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(jar))) {
      for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
        if (!e.getName().equals("fabric.mod.json")) continue;
        JsonObject meta = new JsonParser().parse(new String(zip.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        return modId.equals(meta.get("id").getAsString()) ? meta.get("version").getAsString() : null;
      }
    } catch (RuntimeException malformed) {
      return null;
    }
    return null;
  }

  /** The version of a verified pending jar newer than {@code running}, else null. */
  String pendingVersion(Path jar, Path sig, String running, PublicKey key) throws IOException {
    if (!Files.isRegularFile(jar) || !Files.isRegularFile(sig)) return null;
    byte[] bytes = Files.readAllBytes(jar);
    if (!verify(bytes, Files.readString(sig), key)) return null;
    String version = jarVersion(bytes);
    return version != null && newer(version, running) ? version : null;
  }

  /** Whether {@code candidate} is a higher dotted version than {@code running}; false when either doesn't parse. */
  static boolean newer(String candidate, String running) {
    int[] a = parse(candidate), b = parse(running);
    if (a == null || b == null) return false;
    for (int i = 0; i < Math.max(a.length, b.length); i++) {
      int x = i < a.length ? a[i] : 0, y = i < b.length ? b[i] : 0;
      if (x != y) return x > y;
    }
    return false;
  }

  private static int[] parse(String version) {
    var m = VERSION.matcher(version);
    return m.matches() ? Stream.of(m.group(1).split("\\.")).mapToInt(Integer::parseInt).toArray() : null;
  }

  /** The mods-folder entry that is, or links to, the running jar; null if there is none. */
  static Path modsEntry(Path mods, Path jar) throws IOException {
    if (!Files.isDirectory(mods)) return null;
    try (Stream<Path> entries = Files.list(mods)) {
      return entries.filter(p -> p.getFileName().toString().endsWith(".jar")).filter(p -> sameFile(p, jar)).findFirst().orElse(null);
    }
  }

  private static boolean sameFile(Path a, Path b) {
    try {
      return Files.isSameFile(a, b);
    } catch (IOException e) {
      return false;
    }
  }

  private static Path swapCopy(Path entry) {
    return entry.resolveSibling("." + entry.getFileName() + SWAP_SUFFIX);
  }

  private static final AtomicBoolean armed = new AtomicBoolean();

  /** Tells the player once per launch and swaps {@code pending} in when the game closes. */
  private void arm(Path pending, Path entry, String version) throws IOException {
    if (!armed.compareAndSet(false, true)) return;
    Path helper = pending.resolveSibling("helper");
    Swap.extract(helper);
    log.info("Auto-update: {} {} is ready; it replaces {} when the game closes", name, version, entry.getFileName());
    toast.accept(name + " updated, restart to apply");
    Runtime.getRuntime().addShutdownHook(new Thread(() -> swap(pending, entry, helper), name + " update swap"));
  }

  /**
   * At shutdown: copies the pending jar next to the entry and renames it over the entry (a rename replaces a link
   * itself, never the file it points to). If the rename fails (Windows: the running jar is locked), hands the copy to
   * {@link Swap} in a separate process. Logs to {@code update/swap.log}: the game log may already be closed.
   */
  void swap(Path pending, Path entry, Path helper) {
    if (!enabled.getAsBoolean()) return;
    Path log = pending.resolveSibling("swap.log");
    Path copy = swapCopy(entry);
    try {
      Files.copy(pending, copy, StandardCopyOption.REPLACE_EXISTING);
    } catch (IOException e) {
      Swap.note(log, "copy failed: " + e);
      return;
    }
    try {
      Files.move(copy, entry, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      Files.deleteIfExists(pending);
      Swap.note(log, "replaced " + entry);
    } catch (IOException e) {
      Swap.note(log, "in-game replace failed (" + e + "); handing over to the helper");
      try {
        Swap.launch(helper, ProcessHandle.current().pid(), copy, entry, log);
      } catch (IOException f) {
        Swap.note(log, "helper failed to start: " + f);
      }
    }
  }

  /** A GET's 200 body, following redirects (GitHub's downloads redirect to its asset host); throws over {@code limit} bytes. */
  private static byte[] get(String url, int limit) throws IOException {
    HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
    connection.setConnectTimeout(10000);
    connection.setReadTimeout(30000);
    connection.setRequestProperty("User-Agent", AGENT);
    connection.setRequestProperty("Accept", url.contains("api.github.com") ? "application/vnd.github+json" : "*/*");
    try {
      if (connection.getResponseCode() != 200) throw new IOException("HTTP " + connection.getResponseCode() + " from " + url);
      try (InputStream in = connection.getInputStream()) {
        byte[] body = in.readNBytes(limit + 1);
        if (body.length > limit) throw new IOException("Response over " + limit + " bytes from " + url);
        return body;
      }
    } finally {
      connection.disconnect();
    }
  }

  /**
   * The fallback swap in its own JVM. {@link #extract} copies this class's bytes out of the mod jar; it references
   * nothing outside the JDK, so it runs with only that one class file on its class path and the mod jar stays free.
   * It waits for the game to exit, then renames the prepared copy over the entry, retrying for a while in case the
   * launcher is still reading the folder.
   */
  public static final class Swap {
    private Swap() {}

    /** {@code pid source target log}. */
    public static void main(String[] args) throws Exception {
      Path source = Path.of(args[1]), target = Path.of(args[2]), log = Path.of(args[3]);
      ProcessHandle game = ProcessHandle.of(Long.parseLong(args[0])).orElse(null);
      if (game != null) {
        try {
          game.onExit().get(5, TimeUnit.MINUTES);
        } catch (java.util.concurrent.TimeoutException e) {
          note(log, "helper: the game is still running after 5 minutes; giving up");
          return;
        }
      }
      note(log, moveWithRetries(source, target, 60, 500) ? "helper: replaced " + target : "helper: couldn't replace " + target);
    }

    /** Renames {@code source} over {@code target}, trying up to {@code tries} times {@code pauseMs} apart. */
    static boolean moveWithRetries(Path source, Path target, int tries, long pauseMs) throws InterruptedException {
      for (int i = 0; i < tries; i++) {
        try {
          Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
          return true;
        } catch (IOException e) {
          Thread.sleep(pauseMs);
        }
      }
      return false;
    }

    /** Writes this class file under {@code dir}, the helper's class path. */
    static void extract(Path dir) throws IOException {
      String resource = Swap.class.getName().replace('.', '/') + ".class";
      Path file = dir.resolve(resource);
      Files.createDirectories(file.getParent());
      try (InputStream in = Swap.class.getClassLoader().getResourceAsStream(resource)) {
        if (in == null) throw new IOException(resource + " not found in the jar");
        Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
      }
    }

    /** Starts the helper in its own JVM, which outlives this one. */
    static void launch(Path classes, long pid, Path source, Path target, Path log) throws IOException {
      boolean windows = System.getProperty("os.name", "").startsWith("Windows");
      Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "javaw.exe" : "java");
      new ProcessBuilder(java.toString(), "-cp", classes.toString(), Swap.class.getName(), Long.toString(pid),
          source.toString(), target.toString(), log.toString())
          .redirectOutput(ProcessBuilder.Redirect.DISCARD)
          .redirectError(ProcessBuilder.Redirect.DISCARD)
          .start();
    }

    /** Appends a timestamped line to the updater's own log. */
    static void note(Path log, String line) {
      try {
        Files.writeString(log, Instant.now() + " " + line + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
      } catch (IOException ignored) {
        // Nowhere left to report it.
      }
    }
  }
}
