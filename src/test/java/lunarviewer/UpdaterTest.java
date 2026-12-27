package lunarviewer;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.*;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.slf4j.LoggerFactory;

/** The self-updater: version order, the signature check, a fake GitHub release, and the shutdown swap. */
public final class UpdaterTest {
  private static final Updater UPDATER = new Updater("owner/lunar-oneclient", "lunarviewer", "Lunar Cosmetics",
      LoggerFactory.getLogger("UpdaterTest"), text -> {}, () -> true);

  public static void main(String[] args) throws Exception {
    check(Updater.newer("0.2.0", "0.1.0"), "newer minor");
    check(Updater.newer("v0.10.0", "0.9.3"), "tags may start with v; parts compare as numbers");
    check(Updater.newer("1.0", "0.99.99"), "newer major");
    check(!Updater.newer("0.2.0", "0.2.0") && !Updater.newer("0.2", "0.2.0"), "same version is not newer");
    check(!Updater.newer("0.1.9", "0.2.0"), "never a downgrade");
    check(!Updater.newer("0.3.0-beta", "0.2.0") && !Updater.newer("latest", "0.2.0") && !Updater.newer("0.3.0", "dev"),
        "unparseable versions never update");

    KeyPair keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    KeyPair other = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    byte[] jar = jar("lunarviewer", "0.3.0");
    String sig = sign(jar, keys.getPrivate());
    check(Updater.verify(jar, sig, keys.getPublic()), "good signature verifies");
    byte[] tampered = jar.clone();
    tampered[tampered.length / 2] ^= 1;
    check(!Updater.verify(tampered, sig, keys.getPublic()), "tampered jar is rejected");
    check(!Updater.verify(jar, sig, other.getPublic()), "wrong key is rejected");
    check(!Updater.verify(jar, "", keys.getPublic()) && !Updater.verify(jar, "not base64!", keys.getPublic()), "missing signature is rejected");
    check(Updater.publicKey(Updater.PUBLIC_KEY) != null, "embedded public key parses");
    check("0.3.0".equals(UPDATER.jarVersion(jar)) && UPDATER.jarVersion(jar("othermod", "0.3.0")) == null, "jar version, this mod only");

    fakeRelease(keys, other, jar, sig);
    swap();
    System.out.println("UpdaterTest passed");
  }

  /** A local server shaped like GitHub's releases/latest and its asset downloads. */
  private static void fakeRelease(KeyPair keys, KeyPair other, byte[] jar, String sig) throws Exception {
    Map<String, byte[]> files = new ConcurrentHashMap<>();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/", exchange -> {
      byte[] body = files.get(exchange.getRequestURI().getPath());
      if (body == null) exchange.sendResponseHeaders(404, -1);
      else {
        exchange.sendResponseHeaders(200, body.length);
        exchange.getResponseBody().write(body);
      }
      exchange.close();
    });
    server.start();
    try {
      String base = "http://127.0.0.1:" + server.getAddress().getPort();
      files.put("/latest", ("{\"tag_name\":\"v0.3.0\",\"assets\":["
          + "{\"name\":\"lunar-oneclient-0.3.0.jar\",\"browser_download_url\":\"" + base + "/jar\"},"
          + "{\"name\":\"lunar-oneclient-0.3.0.jar.sig\",\"browser_download_url\":\"" + base + "/sig\"}]}").getBytes(StandardCharsets.UTF_8));
      files.put("/jar", jar);
      files.put("/sig", sig.getBytes(StandardCharsets.UTF_8));

      check(UPDATER.check(base + "/latest", "0.3.0") == null && UPDATER.check(base + "/latest", "0.4.0") == null, "no update when current or ahead");
      Updater.Release release = UPDATER.check(base + "/latest", "0.2.0");
      check(release != null && release.version().equals("0.3.0"), "newer release found");
      check(java.util.Arrays.equals(UPDATER.download(release, keys.getPublic()).jar(), jar), "signed jar downloads");

      rejects(release, other.getPublic(), "jar signed by another key");
      byte[] tampered = jar.clone();
      tampered[tampered.length / 2] ^= 1;
      files.put("/jar", tampered);
      rejects(release, keys.getPublic(), "tampered download");
      // A genuinely signed older build served under a newer tag (a replayed release): its own version doesn't match.
      byte[] old = jar("lunarviewer", "0.1.0");
      files.put("/jar", old);
      files.put("/sig", sign(old, keys.getPrivate()).getBytes(StandardCharsets.UTF_8));
      rejects(release, keys.getPublic(), "signed jar whose version isn't the release's");
    } finally {
      server.stop(0);
    }
  }

  private static void rejects(Updater.Release release, PublicKey key, String what) throws Exception {
    try {
      UPDATER.download(release, key);
    } catch (GeneralSecurityException expected) {
      return;
    }
    throw new AssertionError("accepted: " + what);
  }

  /** The shutdown swap on a OneClient-like mods folder (entries are links into a package store), and the helper JVM. */
  private static void swap() throws Exception {
    Path temp = Files.createTempDirectory("updater");
    Path store = Files.write(temp.resolve("store-lunar-oneclient-0.2.0.jar"), "old".getBytes());
    Path mods = Files.createDirectories(temp.resolve("mods"));
    Path entry = Files.createSymbolicLink(mods.resolve("lunar-oneclient-0.1.0.jar"), store);
    Files.write(mods.resolve("other.jar"), "other".getBytes());
    check(entry.equals(Updater.modsEntry(mods, store)), "finds its own entry through the link");

    Path dir = Files.createDirectories(temp.resolve("config/lunarviewer/update"));
    Path pending = Files.write(dir.resolve("pending.jar"), "new".getBytes());
    UPDATER.swap(pending, entry, dir.resolve("helper"));
    check(!Files.isSymbolicLink(entry) && Files.readString(entry).equals("new"), "entry replaced by a plain jar, same name");
    check(Files.readString(store).equals("old"), "the store file behind the link is untouched");
    check(!Files.exists(pending) && Files.list(mods).count() == 2, "pending jar used up, no leftovers");

    // The fallback: a separate JVM with only Updater$Swap on its class path waits for a process to exit, then swaps.
    Path helper = dir.resolve("helper");
    Updater.Swap.extract(helper);
    Process game = new ProcessBuilder("sleep", "1").start();
    Path copy = Files.write(mods.resolve(".lunar-oneclient-0.1.0.jar.update.tmp"), "newer".getBytes());
    Path log = dir.resolve("swap.log");
    Updater.Swap.launch(helper, game.pid(), copy, entry, log);
    check(Files.readString(entry).equals("new"), "helper waits for the game");
    // Generous: a cold JVM start on a busy machine can take seconds.
    for (int i = 0; i < 300 && !Files.readString(entry).equals("newer"); i++) Thread.sleep(100);
    check(Files.readString(entry).equals("newer") && Files.readString(log).contains("helper: replaced"), "helper swaps after exit: " + (Files.exists(log) ? Files.readString(log) : "no log"));
  }

  private static byte[] jar(String id, String version) throws Exception {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
      zip.putNextEntry(new ZipEntry("fabric.mod.json"));
      zip.write(("{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"" + version + "\"}").getBytes(StandardCharsets.UTF_8));
      zip.putNextEntry(new ZipEntry("lunarviewer/Payload.class"));
      zip.write(new byte[4096]);
    }
    return bytes.toByteArray();
  }

  private static String sign(byte[] jar, PrivateKey key) throws Exception {
    Signature signer = Signature.getInstance("Ed25519");
    signer.initSign(key);
    signer.update(MessageDigest.getInstance("SHA-256").digest(jar));
    return Base64.getEncoder().encodeToString(signer.sign());
  }

  private static void check(boolean ok, String what) {
    if (!ok) throw new AssertionError(what);
  }
}
