package lunarviewer;

import java.io.File;
import java.nio.file.*;
import java.util.*;
import net.minecraft.util.Session;

/** Synthetic identities and an optional empty-cache CDN check; never signs in. */
public final class PortabilityTest {
  private static void check(boolean value, String message) {
    if (!value) throw new AssertionError(message);
  }
  public static void main(String[] args) throws Exception {
    Backend backend = new Backend();
    UUID first = UUID.fromString("00000000-0000-4000-8000-000000000001");
    UUID second = UUID.fromString("00000000-0000-4000-8000-000000000002");
    Proto a = Proto.parse(backend.gameHandshake(new Session("FirstPlayer", first.toString(), "unused", "mojang"), "first-proof"));
    Proto b = Proto.parse(backend.gameHandshake(new Session("SecondPlayer", second.toString(), "unused", "mojang"), "second-proof"));
    check(a.msg(1).msg(1).msg(1).uuid().equals(first), "First account UUID");
    check(b.msg(1).msg(1).msg(1).uuid().equals(second), "Second account UUID");
    check(b.msg(1).msg(1).text(2).equals("SecondPlayer") && b.msg(1).text(3).equals("second-proof"), "Session identity leaked across accounts");
    Proto c = Proto.parse(new Backend().gameHandshake(new Session("SecondPlayer", second.toString(), "unused", "mojang"), "second-proof"));
    check(!a.text(3).equals(c.text(3)), "Shared installation identifier");
    System.out.println("Portability: current account identity/proof and fresh installation identifier passed");
    if (args.length == 0) return;
    File directory = new File(args[0]);
    check(!directory.exists(), "Fresh game directory must not already exist");
    AssetFiles.initialize(directory);
    for (String resource : new String[]{"emotes/emotes.json", "emotes/models/actions.bobj"}) {
      String hash = AssetFiles.hash(resource);
      byte[] downloaded = AssetFiles.read(hash, 16 * 1024 * 1024);
      Path cached = directory.toPath().resolve("config/lunarviewer/assets").resolve(hash);
      check(Arrays.equals(downloaded, Files.readAllBytes(cached)), "Fresh asset cache differs");
      check(Arrays.equals(downloaded, AssetFiles.read(hash, 16 * 1024 * 1024)), "Cached asset differs");
    }
    System.out.println("Portability: public assets downloaded and cached without an existing game/Lunar directory");
  }
}
