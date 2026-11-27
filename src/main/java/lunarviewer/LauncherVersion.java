package lunarviewer;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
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
 * The Lunar launcher version the mod presents as, in the User-Agent and the game handshake. Lunar's
 * authenticator refuses launchers below a minimum version (HTTP 403), so this uses the newest of a
 * baked default, the locally installed Lunar Client and Lunar's own release feed.
 *
 * <p>{@link #current()} reads local files only. {@link Backend} calls {@link #refresh()} once per
 * launch on its sign-in thread to check the release feed.
 */
final class LauncherVersion {
  static final String BAKED = "3.7.40-ow";
  /** The website's download button; redirects into the current release folder. */
  static final String DOWNLOAD = "https://api.lunarclientprod.com/site/download?os=macos";
  private static final Pattern FEED_VERSION =
      Pattern.compile("(?m)^version:\\s*['\"]?(\\d{1,9}\\.\\d{1,9}\\.\\d{1,9}(?:-ow)?)['\"]?\\s*$");
  private static final Pattern FILE_VERSION = Pattern.compile("(\\d{1,9}\\.\\d{1,9}\\.\\d{1,9}-ow)");
  private static boolean fetched;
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
   * off the render thread. Any failure keeps the local choice.
   */
  static synchronized void refresh() {
    current();
    if (fetched) return;
    fetched = true;
    String latest = normalize(latestRelease());
    if (latest == null) return;
    Candidate after = pick(List.of(current, new Candidate(latest, "Lunar release feed")));
    if (after != current) current = log(after);
  }

  /**
   * The latest launcher release, or null. The download link redirects to an installer inside the current
   * release folder (whose path changes between builds); that folder's {@code latest-ow.yml} is the
   * launcher's own update feed. Falls back to the version in the installer's file name.
   */
  private static String latestRelease() {
    try {
      String location = redirectTarget(DOWNLOAD);
      if (location == null) return null;
      int slash = location.lastIndexOf('/');
      URI folder = URI.create(location.substring(0, slash + 1).replace(" ", "%20"));
      String host = folder.getHost();
      if (!"https".equals(folder.getScheme()) || host == null || !host.endsWith(".lunarclientprod.com"))
        return null;
      String feed = get(folder.resolve("latest-ow.yml").toString());
      String version = feed == null ? null : feedVersion(feed);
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

  private static HttpURLConnection open(String url) throws IOException {
    HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
    connection.setConnectTimeout(3000);
    connection.setReadTimeout(3000);
    connection.setInstanceFollowRedirects(false);
    return connection;
  }

  private static String redirectTarget(String url) throws IOException {
    HttpURLConnection connection = open(url);
    try {
      int code = connection.getResponseCode();
      return code / 100 == 3 ? connection.getHeaderField("Location") : null;
    } finally {
      connection.disconnect();
    }
  }

  private static String get(String url) throws IOException {
    HttpURLConnection connection = open(url);
    try {
      if (connection.getResponseCode() != 200) return null;
      try (InputStream in = connection.getInputStream()) {
        return new String(in.readNBytes(4096), StandardCharsets.UTF_8);
      }
    } finally {
      connection.disconnect();
    }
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
    String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
    String home = System.getProperty("user.home", "");
    try {
      if (os.contains("mac")) {
        for (String root : List.of("/Applications", home + "/Applications")) {
          Path plist = Path.of(root, "Lunar Client.app", "Contents", "Info.plist");
          if (!Files.isRegularFile(plist)) continue;
          Matcher m = PLIST.matcher(Files.readString(plist));
          if (m.find()) return m.group(1);
        }
        return null;
      }
      String localAppData = System.getenv("LOCALAPPDATA");
      Path asar =
          os.contains("win")
              ? localAppData == null
                  ? null
                  : Path.of(localAppData, "Programs", "lunarclient", "resources", "app.asar")
              : Path.of("/opt/lunarclient/resources/app.asar");
      return asar != null && Files.isRegularFile(asar) ? asarVersion(asar) : null;
    } catch (Exception ignored) {
      return null;
    }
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
