package lunarviewer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

/**
 * The Lunar game build the mod presents, from a {@code lunarBuildData.txt} ({@code client.d.a} in Lunar's game): its
 * version goes in the game User-Agent ({@code "Lunar Client v2.23.24-2648"}), its git data in the handshake, and its
 * short hash in the CDN User-Agent. Lunar's authenticator refuses versions below its minimum with HTTP 403, so this
 * presents the newest of a baked copy, the installed Lunar Client's {@code ~/.lunarclient/offline/multiver/lunar.jar}
 * (the same path under the user's home on Windows) and the build data of the current {@code lunar.jar} read after an
 * earlier 403 ({@link #refresh}). The newest build is used whole, so its fields never mix.
 */
final class ClientVersion {
  static final String BAKED = "2.23.24-2648";

  /** The build data lines the mod uses. */
  record Build(String version, String branch, String gitHash, String fullGitHash, String uiBranch, String uiGitHash) {
    static final Build BAKED = new Build(ClientVersion.BAKED, "master", "211210e", "211210ec0419d2afad1d2b497ebf84141400c201",
        "mc-multiver:master", "211210ec0419d2afad1d2b497ebf84141400c201");
  }

  /** A build and where it came from, for the log. */
  record Source(Build build, String name) {}

  private static final Pattern LINE = Pattern.compile("(?m)^([A-Za-z0-9]+)=([^\\r\\n]*)$");
  private static final Pattern VERSION = Pattern.compile("(\\d{1,9})\\.(\\d{1,9})\\.(\\d{1,9})(?:-(\\d{1,9}))?");
  private static final Pattern TEXT = Pattern.compile("[A-Za-z0-9._:/-]{1,64}");
  /** Lunar's {@code lunar.jar} is about 66 MB; anything far bigger isn't it. */
  private static final long JAR_LIMIT = 512L << 20;
  private static volatile Source current;
  /** {@code config/lunarviewer/lunar-build.txt}: the current {@code lunar.jar}'s SHA-1 and build data, once read. */
  private static Path cacheFile;

  static void initialize(Path configDirectory) {
    cacheFile = configDirectory.resolve("lunar-build.txt");
  }

  /** The game User-Agent Lunar sends: {@code "Lunar Client v" + version}. */
  static String agent() {
    return "Lunar Client v" + current();
  }

  /** Lunar's CDN User-Agent ({@code u.h.e.c}): {@code "LunarClient/" + short git hash}. */
  static String cdnAgent() {
    return "LunarClient/" + build().gitHash();
  }

  static String current() {
    return build().version();
  }

  /** The build to present, picked from local files on first use. */
  static Build build() {
    Source source = current;
    if (source == null)
      synchronized (ClientVersion.class) {
        if ((source = current) == null) current = source = log(newest(candidates(installedJar(), cacheFile)));
      }
    return source.build();
  }

  /**
   * After the authenticator refused the version presented: reads the build data of the {@code lunar.jar} Lunar's launch
   * API names as current and re-picks. That build comes from the cache or the installed jar when either has the
   * current SHA-1, else from downloading the artifact as Lunar's launcher does (once per Lunar release; the build data
   * is kept, the jar isn't). True when the presented version became newer, so signing in again is worth it.
   */
  static synchronized boolean refresh(String installationId) {
    build();
    try {
      LaunchApi.Artifact jar = LaunchApi.artifact(LaunchApi.response(installationId), "lunar.jar");
      if (jar == null) return false;
      Build latest = cached(cacheFile, jar.sha1());
      if (latest == null) {
        Path installed = installedJar();
        if (Files.isRegularFile(installed) && sha1(installed).equals(jar.sha1())) return false; // already a candidate
        latest = download(jar);
        if (cacheFile != null) {
          Files.createDirectories(cacheFile.getParent());
          Files.writeString(cacheFile, cacheText(jar.sha1(), latest));
        }
      }
      Source after = newest(List.of(current, new Source(latest, "current lunar.jar " + jar.sha1().substring(0, 7))));
      if (after == current) return false;
      current = log(after);
      return true;
    } catch (Exception e) {
      Viewer.LOG.warn("Couldn't read the current Lunar build: {}", Backend.describe(e));
      return false;
    }
  }

  /** The baked build, then the installed jar's and the cached current one's when readable. */
  static List<Source> candidates(Path installedJar, Path cache) {
    List<Source> list = new ArrayList<>();
    list.add(new Source(Build.BAKED, "baked"));
    try {
      if (installedJar != null && Files.isRegularFile(installedJar)) {
        Build installed = readJar(installedJar);
        if (installed != null) list.add(new Source(installed, "Lunar Client install"));
      }
    } catch (IOException unreadable) {
      // not a usable jar
    }
    Build cached = cached(cache, null);
    if (cached != null) list.add(new Source(cached, "current lunar.jar, cached"));
    return list;
  }

  /** The source with the newest version; the earlier one wins a tie. */
  static Source newest(List<Source> sources) {
    Source best = sources.get(0);
    for (Source source : sources) if (compare(source.build().version(), best.build().version()) > 0) best = source;
    return best;
  }

  /** Compares two valid versions ({@code major.minor.patch-build}) as numbers; a missing build number counts as 0. */
  static int compare(String a, String b) {
    Matcher x = VERSION.matcher(a), y = VERSION.matcher(b);
    if (!x.matches() || !y.matches()) throw new IllegalArgumentException(a + " / " + b);
    for (int i = 1; i <= 4; i++) {
      int c = Integer.compare(number(x.group(i)), number(y.group(i)));
      if (c != 0) return c;
    }
    return 0;
  }

  private static int number(String group) {
    return group == null ? 0 : Integer.parseInt(group);
  }

  /** The {@code lunarVersion} line of a {@code lunarBuildData.txt}, or null. */
  static String parse(String buildData) {
    Build build = parseBuild(buildData);
    return build == null ? null : build.version();
  }

  /** A whole {@code lunarBuildData.txt}; null unless every line the mod uses is present and valid. */
  static Build parseBuild(String buildData) {
    Map<String, String> lines = new HashMap<>();
    Matcher m = LINE.matcher(buildData);
    while (m.find()) lines.put(m.group(1), m.group(2).trim());
    String version = lines.get("lunarVersion");
    if (version == null || !VERSION.matcher(version).matches()) return null;
    String[] keys = {"gitBranch", "gitHash", "fullGitHash", "uiBranch", "uiGitHash"};
    for (String key : keys) if (lines.get(key) == null || !TEXT.matcher(lines.get(key)).matches()) return null;
    return new Build(version, lines.get("gitBranch"), lines.get("gitHash"), lines.get("fullGitHash"), lines.get("uiBranch"), lines.get("uiGitHash"));
  }

  /** The build data inside a Lunar game jar, or null when it has none. */
  static Build readJar(Path jar) throws IOException {
    try (ZipFile zip = new ZipFile(jar.toFile())) {
      var entry = zip.getEntry("lunarBuildData.txt");
      if (entry == null || entry.getSize() > 64 * 1024) return null;
      try (InputStream in = zip.getInputStream(entry)) {
        return parseBuild(new String(in.readNBytes(64 * 1024), StandardCharsets.UTF_8));
      }
    }
  }

  /** The cache file's text: the jar's SHA-1, then its build data. */
  static String cacheText(String sha1, Build build) {
    return "sha1=" + sha1 + "\nlunarVersion=" + build.version() + "\ngitBranch=" + build.branch() + "\ngitHash=" + build.gitHash()
        + "\nfullGitHash=" + build.fullGitHash() + "\nuiBranch=" + build.uiBranch() + "\nuiGitHash=" + build.uiGitHash() + "\n";
  }

  /** The cached build, or null; with a {@code sha1}, only if it was read from that jar. */
  static Build cached(Path cache, String sha1) {
    try {
      if (cache == null || !Files.isRegularFile(cache)) return null;
      String text = Files.readString(cache);
      if (sha1 != null && !text.startsWith("sha1=" + sha1 + "\n")) return null;
      return parseBuild(text);
    } catch (IOException unreadable) {
      return null;
    }
  }

  /** Downloads a {@code lunar.jar} to a temporary file, checks its SHA-1 and reads its build data. */
  private static Build download(LaunchApi.Artifact jar) throws Exception {
    Viewer.LOG.info("Reading the current Lunar build from lunar.jar {}", jar.sha1());
    Path temporary = Files.createTempFile("lunar", ".jar");
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-1");
      try (OutputStream out = new DigestOutputStream(Files.newOutputStream(temporary), digest)) {
        Http.get(jar.url()).header("User-Agent", Backend.agent()).timeout(30_000).copy(out, JAR_LIMIT);
      }
      if (!HexFormat.of().formatHex(digest.digest()).equals(jar.sha1())) throw new IOException("lunar.jar checksum mismatch");
      Build build = readJar(temporary);
      if (build == null) throw new IOException("lunar.jar has no build data");
      return build;
    } finally {
      Files.deleteIfExists(temporary);
    }
  }

  private static String sha1(Path file) throws Exception {
    MessageDigest digest = MessageDigest.getInstance("SHA-1");
    try (InputStream in = Files.newInputStream(file)) {
      byte[] block = new byte[65536];
      int count;
      while ((count = in.read(block)) != -1) digest.update(block, 0, count);
    }
    return HexFormat.of().formatHex(digest.digest());
  }

  private static Path installedJar() {
    return Path.of(System.getProperty("user.home", ""), ".lunarclient", "offline", "multiver", "lunar.jar");
  }

  private static Source log(Source source) {
    Viewer.LOG.info("Presenting as Lunar Client {} ({})", source.build().version(), source.name());
    return source;
  }
}
