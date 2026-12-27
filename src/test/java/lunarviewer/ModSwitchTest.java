package lunarviewer;

import java.net.ServerSocket;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.UUID;

/**
 * The master switch off: the tick and the cross-mod lookup return on their first check, and a request fails before it
 * opens a connection (a local server sees none).
 */
public final class ModSwitchTest {
  public static void main(String[] args) throws Exception {
    UUID player = UUID.randomUUID();
    Viewer.cosmetics.put(player, List.of());
    Viewer.on = false;

    // No Minecraft here: anything past the first check would fail.
    int ticks = Viewer.ticks;
    Viewer.tick();
    if (Viewer.ticks != ticks) throw new AssertionError("tick ran while off");
    if (Viewer.visible(player) != null) throw new AssertionError("visible answered with cosmetics while off");

    try (ServerSocket server = new ServerSocket(0)) {
      server.setSoTimeout(300);
      try {
        Http.get("http://127.0.0.1:" + server.getLocalPort() + "/").bytes(1024);
        throw new AssertionError("request succeeded while off");
      } catch (java.io.IOException off) {
        if (!off.getMessage().contains("switched off")) throw new AssertionError("wrong failure: " + off);
      }
      try {
        server.accept().close();
        throw new AssertionError("a connection was opened while off");
      } catch (SocketTimeoutException none) {
        // expected
      }
    }
    System.out.println("ModSwitchTest passed: tick and visible return at once, no connection while off");
  }
}
