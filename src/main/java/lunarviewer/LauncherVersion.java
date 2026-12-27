package lunarviewer;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Lunar launcher version the mod presents, in the game handshake's launcher field (where Lunar's own game puts
 * the version its launcher passed), the launch API request and the asset User-Agent. So the mod keeps working when
 * Lunar raises its minimum launcher version, this uses the newest of a baked default, the locally installed Lunar
 * Client and Lunar's release feed on its public website (not its game servers).
 *
 * <p>{@link #current()} reads local files only. {@link Backend} calls {@link #refresh()} on its sign-in thread, which
 * checks the release feed at most once a day ({@link #FEED_TTL_MS}, remembered in {@code config/lunarviewer/launcher-feed.txt});
 * a refused sign-in checks it again at once ({@link #recheck()}).
 */
final class LauncherVersion {
  static final String BAKED = "3.8.2-ow";
  /** The website's download button for this OS; redirects into the current release folder. */
  static String download(String osName) {
    String os = osName.toLowerCase(java.util.Locale.ROOT);
    return "https://api.lunarclientprod.com/site/download?os=" + (os.contains("win") ? "windows" : os.contains("mac") ? "macos" : "linux");
  }
  private static final Pattern FEED_VERSION =
      Pattern.compile("(?m)^version:\\s*['\"]?(\\d{1,9}\\.\\d{1,9}\\.\\d{1,9}(?:-ow)?)['\"]?\\s*$");
  private static final Pattern FILE_VERSION = Pattern.compile("(\\d{1,9}\\.\\d{1,9}\\.\\d{1,9}-ow)");
  private static boolean fetched, fromCache;
  /** How long a release-feed answer is reused across launches. Lunar's launcher releases come days apart. */
  static final long FEED_TTL_MS = 24 * 60 * 60 * 1000L;
  /** {@code major.minor.patch} with an optional {@code -ow}; components are capped so they fit an int. */
  private static final Pattern FORMAT = Pattern.compile("(\\d{1,9})\\.(\\d{1,9})\\.(\\d{1,9})(-ow)?");
  private static final Pattern PLIST =
      Pattern.compile("<key>CFBundleShortVersionString</key>\\s*<string>([^<]*)</string>");

  /** A normalized version and where it came from, for the log. */
  record Candidate(String version, String source) {}

  private static volatile Candidate current;

  /** The version to present, e.g. {@code 3.7.40-ow}. Picked once, on first use. */
  static String current() {
    Candidate c = current;
    if (c == null)
      synchronized (LauncherVersion.class) {
        if ((c = current) == null) current = c = log(pick(offline()));
      }
    return c.version();
  }

  /**
   * Checks Lunar's release feed once per launch and re-picks. Blocks for a few seconds at most; call it
   * off the render thread. A failure keeps the local choice for the rest of the launch.
   */
  static synchronized void refresh() {
    current();
    if (fetched) return;
    fetched = true;
    Path file = feedFile();
    Feed cached = file == null ? null : Feed.read(file);
    long now = System.currentTimeMillis();
    if (cached != null && cached.fresh(now)) {
      fromCache = true;
      use(cached.version(), "Lunar release feed, checked " + java.time.Instant.ofEpochMilli(cached.checked()));
      return;
    }
    String latest = normalize(latestRelease());
    if (latest != null && file != null) new Feed(latest, now).write(file);
    // A failed check falls back to the last answer, however old.
    if (latest == null && cached != null) use(cached.version(), "Lunar release feed, last checked " + java.time.Instant.ofEpochMilli(cached.checked()));
    else use(latest, "Lunar release feed");
  }

  /**
   * After a refused sign-in: checks the release feed now if this launch's answer came from the cache. True when that
   * changed the version presented.
   */
  static synchronized boolean recheck() {
    if (!fromCache) return false;
    fromCache = false;
    String latest = normalize(latestRelease());
    if (latest == null) return false;
    Path file = feedFile();
    if (file != null) new Feed(latest, System.currentTimeMillis()).write(file);
    Candidate before = current;
    use(latest, "Lunar release feed");
    return current != before;
  }

  private static void use(String version, String source) {
    if (version == null) return;
    Candidate after = pick(List.of(current, new Candidate(version, source)));
    if (after != current) current = log(after);
  }

  /** A release-feed answer and when it was fetched, as one line: {@code <version> <epoch millis>}. */
  record Feed(String version, long checked) {
    boolean fresh(long now) { return now >= checked && now - checked < FEED_TTL_MS; }

    static Feed parse(String line) {
      String[] parts = line.trim().split(" ");
      if (parts.length != 2 || normalize(parts[0]) == null) return null;
      try {
        return new Feed(normalize(parts[0]), Long.parseLong(parts[1]));
      } catch (NumberFormatException bad) {
        return null;
      }
    }

    static Feed read(Path file) {
      try {
        return Files.isRegularFile(file) ? parse(Files.readString(file)) : null;
      } catch (IOException | RuntimeException unreadable) {
        return null;
      }
    }

    void write(Path file) {
      try {
        Files.createDirectories(file.getParent());
        Files.writeString(file, version + " " + checked + "\n");
      } catch (IOException | RuntimeException ignored) {
        // next launch checks again
      }
    }
  }

  private static Path feedFile() {
    try {
      return net.minecraft.client.Minecraft.getInstance().gameDir.toPath().resolve("config/lunarviewer/launcher-feed.txt");
    } catch (RuntimeException noGame) {
      return null;
    }
  }

  /**
   * The latest launcher release, or null. The download link redirects to an installer inside the current
   * release folder (whose path changes between builds); that folder's {@code latest-ow.yml} is the
   * launcher's own update feed. Falls back to the version in the installer's file name.
   */
  private static String latestRelease() {
    try {
      String location = Http.get(download(System.getProperty("os.name", ""))).header("User-Agent", Backend.agent()).timeout(3000).redirect();
      if (location == null) return null;
      int slash = location.lastIndexOf('/');
      URI folder = URI.create(location.substring(0, slash + 1).replace(" ", "%20"));
      String host = folder.getHost();
      if (!"https".equals(folder.getScheme()) || host == null || !host.endsWith(".lunarclientprod.com"))
        return null;
      String version = null;
      try {
        version = feedVersion(Http.get(folder.resolve("latest-ow.yml").toString()).header("User-Agent", Backend.agent()).timeout(3000).text(64 * 1024));
      } catch (IOException noFeed) {
        // fall back to the installer's name
      }
      return version != null ? version : fileVersion(location.substring(slash + 1));
    } catch (Exception ignored) {
      return null;
    }
  }

  /** The {@code version:} line of an electron-updater feed, or null. */
  static String feedVersion(String yml) {
    Matcher m = FEED_VERSION.matcher(yml);
    return m.find() ? m.group(1) : null;
  }

  /** The version in an installer name like {@code Lunar Client v3.8.2-ow-arm64.dmg}, or null. */
  static String fileVersion(String name) {
    Matcher m = FILE_VERSION.matcher(name);
    return m.find() ? m.group(1) : null;
  }

  /** Validates a version and gives it the {@code -ow} suffix; null if it isn't one. */
  static String normalize(String version) {
    if (version == null) return null;
    version = version.trim();
    if (!FORMAT.matcher(version).matches()) return null;
    return version.endsWith("-ow") ? version : version + "-ow";
  }

  /** Compares two normalized versions as dotted numbers. */
  static int compare(String a, String b) {
    Matcher x = FORMAT.matcher(a), y = FORMAT.matcher(b);
    if (!x.matches() || !y.matches()) throw new IllegalArgumentException(a + " / " + b);
    for (int i = 1; i <= 3; i++) {
      int c = Integer.compare(Integer.parseInt(x.group(i)), Integer.parseInt(y.group(i)));
      if (c != 0) return c;
    }
    return 0;
  }

  /** The newest candidate; the earlier one wins a tie. */
  static Candidate pick(List<Candidate> candidates) {
    Candidate best = candidates.get(0);
    for (Candidate c : candidates) if (compare(c.version(), best.version()) > 0) best = c;
    return best;
  }

  private static List<Candidate> offline() {
    List<Candidate> list = new ArrayList<>();
    list.add(new Candidate(BAKED, "baked default"));
    String installed = normalize(installed());
    if (installed != null) list.add(new Candidate(installed, "Lunar Client install"));
    return list;
  }

  /**
   * The installed Lunar Client's version, or null. macOS reads the app's Info.plist; Windows and
   * Linux read package.json from the launcher's app.asar.
   */
  private static String installed() {
    try {
      for (Path file : installFiles(System.getProperty("os.name", ""), System.getProperty("user.home", ""), System.getenv("LOCALAPPDATA"))) {
        if (!Files.isRegularFile(file)) continue;
        if (file.getFileName().toString().equals("Info.plist")) {
          Matcher m = PLIST.matcher(Files.readString(file));
          if (m.find()) return m.group(1);
        } else return asarVersion(file);
      }
      return null;
    } catch (Exception ignored) {
      return null;
    }
  }

  /**
   * Where the installed launcher's version lives, in order: macOS the app's Info.plist (system or user Applications);
   * Windows the per-user install's app.asar under {@code %LOCALAPPDATA%\Programs\lunarclient} (the package's name);
   * Linux the .deb/.rpm and AUR installs (the AppImage has no fixed path; the release feed covers it).
   */
  static List<Path> installFiles(String osName, String home, String localAppData) {
    String os = osName.toLowerCase(Locale.ROOT);
    if (os.contains("mac"))
      return List.of(Path.of("/Applications", "Lunar Client.app", "Contents", "Info.plist"),
          Path.of(home, "Applications", "Lunar Client.app", "Contents", "Info.plist"));
    if (os.contains("win"))
      return localAppData == null || localAppData.isEmpty() ? List.of()
          : List.of(Path.of(localAppData, "Programs", "lunarclient", "resources", "app.asar"));
    return List.of(Path.of("/opt/lunarclient/resources/app.asar"), Path.of("/opt/lunar-client/resources/app.asar"));
  }

  /**
   * Reads {@code version} from package.json inside an Electron app.asar: a 16-byte Pickle header
   * (header size at byte 4, JSON length at byte 12), a JSON file index, then the file data.
   */
  static String asarVersion(Path asar) throws IOException {
    try (FileChannel channel = FileChannel.open(asar)) {
      ByteBuffer head = read(channel, 0, 16).order(ByteOrder.LITTLE_ENDIAN);
      int pickle = head.getInt(4), length = head.getInt(12);
      if (length <= 0 || length > 16 << 20) throw new IOException("Invalid asar header");
      JsonObject entry =
          json(read(channel, 16, length)).getAsJsonObject("files").getAsJsonObject("package.json");
      int size = entry.get("size").getAsInt();
      if (size <= 0 || size > 1 << 20) throw new IOException("Invalid package.json size");
      long offset = 8L + pickle + Long.parseLong(entry.get("offset").getAsString());
      return json(read(channel, offset, size)).get("version").getAsString();
    }
  }

  private static ByteBuffer read(FileChannel channel, long position, int size) throws IOException {
    ByteBuffer buffer = ByteBuffer.allocate(size);
    while (buffer.hasRemaining())
      if (channel.read(buffer, position + buffer.position()) < 0) throw new IOException("Truncated asar");
    return buffer.flip();
  }

  private static JsonObject json(ByteBuffer bytes) {
    return new JsonParser()
        .parse(new String(bytes.array(), StandardCharsets.UTF_8))
        .getAsJsonObject();
  }

  private static Candidate log(Candidate c) {
    Viewer.LOG.info("Presenting as Lunar launcher {} ({})", c.version(), c.source());
    return c;
  }
}
