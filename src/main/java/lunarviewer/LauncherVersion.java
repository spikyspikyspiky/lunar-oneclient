package lunarviewer;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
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
import net.minecraft.client.Minecraft;

/**
 * The Lunar launcher version the mod presents as, in the User-Agent and the game handshake. Lunar's
 * authenticator refuses launchers below a minimum version (HTTP 403), so this uses the newest of a
 * baked default, the locally installed Lunar Client and a remote override file.
 *
 * <p>{@link #current()} never touches the network. {@link Backend} calls {@link #refresh} on its
 * sign-in thread: once per launch, and again with {@code force} after a 403.
 */
final class LauncherVersion {
  static final String BAKED = "3.7.40-ow";
  static final String REMOTE_URL =
      "https://raw.githubusercontent.com/spikyspikyspiky/lunar-oneclient/main/launcher-version.txt";
  /** {@code major.minor.patch} with an optional {@code -ow}; components are capped so they fit an int. */
  private static final Pattern FORMAT = Pattern.compile("(\\d{1,9})\\.(\\d{1,9})\\.(\\d{1,9})(-ow)?");
  private static final Pattern PLIST =
      Pattern.compile("<key>CFBundleShortVersionString</key>\\s*<string>([^<]*)</string>");

  /** A normalized version and where it came from, for the log. */
  record Candidate(String version, String source) {}

  private static volatile Candidate current;
  private static boolean fetched;

  /** The version to present, e.g. {@code 3.7.40-ow}. The first call reads local files only. */
  static String current() {
    Candidate c = current;
    if (c == null)
      synchronized (LauncherVersion.class) {
        if ((c = current) == null) current = c = log(pick(offline()));
      }
    return c.version();
  }

  /**
   * Fetches the remote override (once per launch unless {@code force}) and re-picks. Returns true if
   * the version went up. Blocks for up to a few seconds; call it off the render thread.
   */
  static synchronized boolean refresh(boolean force) {
    current();
    if (fetched && !force) return false;
    fetched = true;
    Candidate remote = fetchRemote();
    if (remote == null) return false;
    Candidate before = current, after = pick(List.of(before, remote));
    if (after == before) return false;
    current = log(after);
    return true;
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
    String cached = null;
    try {
      cached = normalize(Files.readString(cacheFile()));
    } catch (Exception ignored) {
    }
    if (cached != null) list.add(new Candidate(cached, "cached remote override"));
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

  /** The remote override, cached on success; null on any failure. */
  private static Candidate fetchRemote() {
    try {
      HttpURLConnection connection = (HttpURLConnection) new URL(REMOTE_URL).openConnection();
      connection.setConnectTimeout(3000);
      connection.setReadTimeout(3000);
      connection.setInstanceFollowRedirects(false);
      try {
        if (connection.getResponseCode() != 200) return null;
        String version;
        try (InputStream in = connection.getInputStream()) {
          version = normalize(new String(in.readNBytes(64), StandardCharsets.US_ASCII));
        }
        if (version == null) return null;
        try {
          Files.createDirectories(cacheFile().getParent());
          Files.writeString(cacheFile(), version);
        } catch (Exception ignored) {
        }
        return new Candidate(version, "remote override");
      } finally {
        connection.disconnect();
      }
    } catch (Exception ignored) {
      return null;
    }
  }

  private static Path cacheFile() {
    return Minecraft.getMinecraft().mcDataDir.toPath().resolve("config/lunarviewer/launcher-version.txt");
  }

  private static Candidate log(Candidate c) {
    Viewer.LOG.info("Presenting as Lunar launcher {} ({})", c.version(), c.source());
    return c;
  }
}
