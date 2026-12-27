package lunarviewer;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.List;
import java.util.UUID;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.entity.living.player.PlayerEntity;
import org.lwjgl.opengl.GL11;

/**
 * The Copy Diagnostics button ({@link LunarConfig}): a short plain-text report for a player whose cosmetics draw
 * wrong on a setup we can't test, copied to the clipboard to paste into Discord, and written whole to
 * {@code config/lunarviewer/diagnostics.txt}. It names the mod build, the system and graphics driver, Argentum's model
 * instancing, GPU skinning, the Rendering Diagnostics findings ({@link GlAudit}) and what each nearby player wears.
 * Of the account, only player names: no token, session, UUID or Lunar account details. Client thread (GL calls).
 */
final class Diagnostics {
  private Diagnostics() {}

  /** One Discord message (2,000 characters) less room for a code fence. */
  private static final int LIMIT = 1900;
  private static String jarHash;

  /** Builds the report, saves it, copies it (cut to {@link #LIMIT}) and says so in a toast. */
  static void copy() {
    String full = report();
    Path file = FabricLoader.getInstance().getConfigDir().resolve("lunarviewer").resolve("diagnostics.txt");
    String where = "config/lunarviewer/diagnostics.txt";
    try {
      Files.createDirectories(file.getParent());
      Files.writeString(file, full);
    } catch (IOException e) {
      Viewer.LOG.warn("Couldn't save the diagnostics report: " + e);
      where = null;
    }
    boolean fits = full.length() <= LIMIT;
    String tail = "\n... (cut; the full report is in " + (where == null ? "the log" : where) + ")";
    if (where == null) Viewer.LOG.info("Diagnostics report:\n" + full);
    Screen.setClipboard(fits ? full : full.substring(0, LIMIT - tail.length()) + tail);
    Toasts.show(fits ? "Copied" : "Copied (the full report is in " + (where == null ? "the log" : where) + ")", false);
  }

  static String report() {
    StringBuilder b = new StringBuilder();
    b.append("Lunar Cosmetics ").append(version()).append(", jar ").append(jarHash()).append('\n');
    b.append("OS: ").append(System.getProperty("os.name")).append(' ').append(System.getProperty("os.version")).append(' ')
        .append(System.getProperty("os.arch")).append(", Java ").append(System.getProperty("java.version")).append('\n');
    b.append("GL: ").append(GL11.glGetString(GL11.GL_VENDOR)).append(" | ").append(GL11.glGetString(GL11.GL_RENDERER)).append(" | ")
        .append(GL11.glGetString(GL11.GL_VERSION)).append('\n');
    b.append("Argentum model instancing: ").append(argentum()).append('\n');
    b.append("GPU skinning: ").append(GekSkin.status()).append('\n');
    List<String> findings = GlAudit.findings();
    b.append("Rendering Diagnostics: ").append(GlAudit.on() ? "on" : "off").append(", ").append(findings.size()).append(" findings\n");
    for (String f : findings) b.append("- ").append(f).append('\n');
    b.append("Nearby players' cosmetics:\n");
    Minecraft mc = Minecraft.getInstance();
    int none = 0;
    if (mc.world != null)
      for (PlayerEntity p : mc.world.players) {
        UUID id = p.getUuid();
        List<Equipped> items = Viewer.visible(id);
        if (items == null) none++;
        else b.append("- ").append(p.getName()).append(": ").append(GlAudit.describe(items)).append('\n');
      }
    b.append("(").append(none).append(" players with none shown)\n");
    return b.toString();
  }

  private static String version() {
    return FabricLoader.getInstance().getModContainer("lunarviewer").map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("?");
  }

  /** The start of the mod jar's SHA-256 (enough to tell builds apart), worked out once. */
  private static String jarHash() {
    if (jarHash != null) return jarHash;
    jarHash = "?";
    try {
      ModContainer mod = FabricLoader.getInstance().getModContainer("lunarviewer").orElse(null);
      Path jar = mod == null ? null : mod.getOrigin().getPaths().get(0);
      if (jar == null || !Files.isRegularFile(jar)) return jarHash = "not a jar";
      MessageDigest sha = MessageDigest.getInstance("SHA-256");
      try (InputStream in = Files.newInputStream(jar)) {
        byte[] buffer = new byte[1 << 16];
        for (int n; (n = in.read(buffer)) > 0; ) sha.update(buffer, 0, n);
      }
      jarHash = java.util.HexFormat.of().formatHex(sha.digest()).substring(0, 16);
    } catch (Exception e) {
      Viewer.LOG.warn("Couldn't hash the mod jar: " + e);
    }
    return jarHash;
  }

  /**
   * Argentum's entity instancing as it runs: on when it set up its instance draw target (it logs "Model instancing
   * failed to initialize" and runs without one when a driver drops a uniform), off otherwise.
   */
  private static String argentum() {
    var mod = FabricLoader.getInstance().getModContainer("argentum");
    if (mod.isEmpty()) return "Argentum not installed";
    String version = " (Argentum " + mod.get().getMetadata().getVersion().getFriendlyString() + ")";
    try {
      Object mc = Minecraft.getInstance();
      Object target = mc.getClass().getMethod("argentum$getInstanceDrawTarget").invoke(mc);
      return (target != null ? "on" : "off") + version;
    } catch (ReflectiveOperationException | RuntimeException e) {
      return "unknown (" + e.getClass().getSimpleName() + ")";
    }
  }
}
