package lunarviewer;

import java.io.File;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.Session;

/** Synthetic identities and an optional empty-cache CDN check; never signs in. */
public final class PortabilityTest {
  private static void check(boolean value, String message) {
    if (!value) throw new AssertionError(message);
  }
  public static void main(String[] args) throws Exception {
    Backend backend = new Backend();
    UUID first = UUID.fromString("00000000-0000-4000-8000-000000000001");
    UUID second = UUID.fromString("00000000-0000-4000-8000-000000000002");
    Proto a = Proto.parse(backend.gameHandshake(new Session("FirstPlayer", first.toString(), "unused", "mojang"), "first-proof", ""));
    Proto b = Proto.parse(backend.gameHandshake(new Session("SecondPlayer", second.toString(), "unused", "mojang"), "second-proof", "control:abc,def"));
    check(a.msg(1).msg(1).msg(1).uuid().equals(first), "First account UUID");
    check(b.msg(1).msg(1).msg(1).uuid().equals(second), "Second account UUID");
    check(b.msg(1).msg(1).text(2).equals("SecondPlayer") && b.msg(1).text(3).equals("second-proof"), "Session identity leaked across accounts");
    // The installation id is the mod's own, kept in a file: the same next time, a new one for another install.
    Path temp = Files.createTempDirectory("installation");
    String stored = Installation.load(temp.resolve("one/installation-id"));
    check(stored.equals(Installation.load(temp.resolve("one/installation-id"))) && !stored.equals(Installation.load(temp.resolve("two/installation-id"))),
        "Installation id kept per install");
    check(!a.text(3).isEmpty() && a.text(3).equals(b.text(3)), "One installation id per launch");
    // Lunar's handshake shape: the Lunar build presented, its modpack defaults, no InstalledMod or invented launch ids.
    Proto game = a.msg(8);
    ClientVersion.Build build = ClientVersion.build();
    check(!game.has(5) && !game.has(4) && game.msg(1).text(1).equals("v1_8"), "Handshake mods");
    check(game.msg(2).text(1).equals(build.branch()) && game.msg(2).text(2).equals(build.fullGitHash())
        && game.msg(2).text(3).equals("v" + build.version()) && game.msg(12).text(1).equals(build.uiBranch()), "Handshake build");
    Proto modpack = game.msg(6);
    check(modpack.text(1).equals(Backend.NOT_SUPPLIED) && modpack.text(6).equals(Backend.NOT_SUPPLIED) && !modpack.has(2), "Handshake modpack");
    check(game.text(8).equals(Backend.NOT_SUPPLIED) && a.text(12).equals(Backend.NOT_SUPPLIED), "Handshake launch values");
    check(!a.has(10) && b.text(10).equals("control:abc,def"), "Handshake canary token, left out when empty");
    check(a.text(11).equals(System.getProperty("os.version")) && a.msg(7).text(2).equals("en_US") && !a.msg(7).has(1), "Handshake OS release and language");
    System.out.println("Portability: current account identity/proof and fresh installation identifier passed");
    if (args.length == 0) return;
    File directory = new File(args[0]);
    check(!directory.exists(), "Fresh game directory must not already exist");
    AssetFiles.initialize(directory);
    AssetFiles.loadIndex(UUID.randomUUID().toString());
    for (String resource : new String[]{"emotes/emotes.json", "emotes/models/actions.bobj"}) {
      String hash = AssetFiles.hash(resource);
      byte[] downloaded = AssetFiles.read(hash, 16 * 1024 * 1024);
      Path cached = directory.toPath().resolve("config/lunarviewer/assets").resolve(hash);
      check(Arrays.equals(downloaded, Files.readAllBytes(cached)), "Fresh asset cache differs");
      check(Arrays.equals(downloaded, AssetFiles.read(hash, 16 * 1024 * 1024)), "Cached asset differs");
    }
    check(Files.isRegularFile(directory.toPath().resolve("config/lunarviewer/asset-index.txt")), "Asset index not saved");
    System.out.println("Portability: current asset index and public assets downloaded and cached without an existing game/Lunar directory");
  }
}
