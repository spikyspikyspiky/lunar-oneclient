package lunarviewer;

import java.nio.IntBuffer;
import java.util.*;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

/**
 * Opt-in check ({@code -Dlunarviewer.glAudit=true}) of the GL state around each of the mod's draw paths, for drivers we
 * can't test on. Before a path it logs state the path would inherit and silently depend on (a bound program, vertex
 * array or buffer, enabled client or generic arrays, a non-modelview matrix mode, another texture unit, a non-fill
 * polygon mode, a display list being compiled); after it, any of that the path changed, and any place where the real
 * GL state no longer matches GlStateManager's cache (a cache that disagrees with GL makes later binds and enables be
 * skipped, so the next draw uses whatever really is bound). Each distinct finding is logged once, and kept for
 * {@link Diagnostics}. On with the Rendering Diagnostics switch or the JVM flag; off, it costs a flag test per path.
 */
final class GlAudit {
  private GlAudit() {}

  private static final boolean FLAG = Boolean.getBoolean("lunarviewer.glAudit");

  /** {@code -Dlunarviewer.glAudit=true}, or the Rendering Diagnostics switch ({@link LunarConfig#renderingDiagnostics}). */
  static boolean on() {
    return FLAG || LunarConfig.renderingDiagnostics;
  }

  /** Each finding logged, in order (at most 200); {@link Diagnostics} copies them. */
  private static final Set<String> logged = new LinkedHashSet<>();
  private static final IntBuffer BUF = BufferUtils.createIntBuffer(16);
  private static boolean attribsBroken;

  /** Runs {@code draw}, auditing the state around it when the audit is on. */
  static void around(String where, Runnable draw) {
    if (!on()) {
      draw.run();
      return;
    }
    Map<String, Object> before = snapshot();
    report(where, "inherits", hazards(before));
    report(where, "cache mismatch before", cacheMismatches());
    draw.run();
    Map<String, Object> after = snapshot();
    List<String> leaks = new ArrayList<>();
    for (Map.Entry<String, Object> e : before.entrySet())
      if (!Objects.equals(e.getValue(), after.get(e.getKey()))) leaks.add(e.getKey() + " " + e.getValue() + " -> " + after.get(e.getKey()));
    report(where, "leaves changed", leaks);
    report(where, "cache mismatch after", cacheMismatches());
  }

  /**
   * What a player wears, logged once per player and list: each item's catalog id and name, its options and settings, so
   * a report from a player we can't see names the exact items and per-item settings Lunar's server sent.
   */
  static void wearer(net.minecraft.entity.living.player.PlayerEntity player, List<Equipped> items) {
    if (!on() || items == null) return;
    report("wears", player.getName() + " " + player.getUuid(), List.of(describe(items)));
  }

  /** Each item's catalog id and name, its options and settings. */
  static String describe(List<Equipped> items) {
    StringBuilder b = new StringBuilder();
    for (Equipped e : items) {
      Assets.Entry entry = Assets.catalog.get(e.id);
      b.append(e.id).append(" (").append(entry == null ? "not in catalog" : entry.name + ", " + entry.category).append(')');
      if (e.options != null && !e.options.isEmpty()) b.append(" options ").append(e.options);
      if (e.settings != null && e.settings != CosmeticSettings.DEFAULT) b.append(" settings ").append(e.settings);
      b.append("; ");
    }
    return b.toString();
  }

  /** The findings logged so far (state hazards, leaks and cache mismatches; not what players wear). */
  static List<String> findings() {
    List<String> out = new ArrayList<>();
    for (String line : logged) if (!line.startsWith("wears ")) out.add(line);
    return out;
  }

  /** Logs one finding ("" is none) once. */
  static void report(String where, String what, String finding) {
    if (!finding.isEmpty()) report(where, what, List.of(finding));
  }

  private static void report(String where, String what, List<String> findings) {
    if (findings.isEmpty()) return;
    String line = where + " " + what + ": " + String.join(", ", findings);
    if (logged.size() < 200 && logged.add(line)) Viewer.LOG.warn("[glAudit] " + line);
  }

  private static int integer(int pname) {
    BUF.clear();
    GL11.glGetInteger(pname, BUF);
    return BUF.get(0);
  }

  /** The state a fixed-function draw path depends on without setting it itself, and that it could leave behind. */
  static Map<String, Object> snapshot() {
    Map<String, Object> s = new LinkedHashMap<>();
    s.put("program", integer(0x8B8D));
    s.put("vertexArray", integer(0x85B5));
    s.put("arrayBuffer", integer(0x8894));
    s.put("elementBuffer", integer(0x8895));
    s.put("matrixMode", integer(GL11.GL_MATRIX_MODE));
    s.put("activeTexture", integer(0x84E0) - 0x84C0);
    s.put("clientActiveTexture", integer(0x84E1) - 0x84C0);
    BUF.clear();
    GL11.glGetInteger(GL11.GL_POLYGON_MODE, BUF);
    s.put("polygonMode", BUF.get(0) == GL11.GL_FILL && BUF.get(1) == GL11.GL_FILL ? "fill" : Integer.toHexString(BUF.get(0)) + "/" + Integer.toHexString(BUF.get(1)));
    // LIST_INDEX, the list under construction (0 when none). Not LIST_MODE: that is undefined outside a compile, and
    // NVIDIA's answers GL_COMPILE once any list has been compiled, which flagged every path on the friend's GTX 1060.
    s.put("listCompiling", integer(0x0B33) != 0);
    s.put("vertexArrayOn", GL11.glIsEnabled(GL11.GL_VERTEX_ARRAY));
    s.put("normalArrayOn", GL11.glIsEnabled(GL11.GL_NORMAL_ARRAY));
    s.put("colorArrayOn", GL11.glIsEnabled(GL11.GL_COLOR_ARRAY));
    int client = integer(0x84E1);
    for (int unit = 0; unit < 2; unit++) {
      org.lwjgl.opengl.GL13.glClientActiveTexture(0x84C0 + unit);
      s.put("texCoordArrayOn" + unit, GL11.glIsEnabled(GL11.GL_TEXTURE_COORD_ARRAY));
    }
    org.lwjgl.opengl.GL13.glClientActiveTexture(client);
    s.put("genericArraysOn", genericArrays());
    return s;
  }

  /** The generic vertex attribute arrays that are enabled, as a sorted list of indices. */
  private static List<Integer> genericArrays() {
    List<Integer> on = new ArrayList<>();
    if (attribsBroken) return on;
    try {
      int max = Math.min(16, integer(0x8869));
      for (int i = 0; i < max; i++) {
        if (GL20.glGetVertexAttribi(i, 0x8622) != 0) on.add(i);
      }
    } catch (RuntimeException | LinkageError unsupported) {
      attribsBroken = true;
    }
    return on;
  }

  private static List<String> hazards(Map<String, Object> s) {
    List<String> out = new ArrayList<>();
    for (String k : List.of("program", "vertexArray", "arrayBuffer", "elementBuffer", "activeTexture", "clientActiveTexture"))
      if (!Integer.valueOf(0).equals(s.get(k))) out.add(k + "=" + s.get(k));
    if (!Integer.valueOf(GL11.GL_MODELVIEW).equals(s.get("matrixMode"))) out.add("matrixMode=" + Integer.toHexString((Integer) s.get("matrixMode")));
    if (!"fill".equals(s.get("polygonMode"))) out.add("polygonMode=" + s.get("polygonMode"));
    for (String k : List.of("listCompiling", "vertexArrayOn", "normalArrayOn", "colorArrayOn", "texCoordArrayOn0", "texCoordArrayOn1"))
      if (Boolean.TRUE.equals(s.get(k))) out.add(k);
    if (!((List<?>) s.get("genericArraysOn")).isEmpty()) out.add("genericArraysOn=" + s.get("genericArraysOn"));
    return out;
  }

  /** Where GlStateManager's cache disagrees with GL: active unit, texture bindings and enables, the cached capabilities. */
  private static List<String> cacheMismatches() {
    List<String> out = new ArrayList<>();
    if (!GlCache.found()) return out;
    int unit = integer(0x84E0) - 0x84C0;
    int cachedUnit = GlCache.activeUnit();
    if (unit != cachedUnit) out.add("activeTexture GL " + unit + " cache " + cachedUnit);
    for (int u = 0; u < 2; u++) {
      org.lwjgl.opengl.GL13.glActiveTexture(0x84C0 + u);
      int bound = integer(GL11.GL_TEXTURE_BINDING_2D);
      boolean textured = GL11.glIsEnabled(GL11.GL_TEXTURE_2D);
      if (bound != GlCache.boundTexture(u)) out.add("texture" + u + " GL " + bound + " cache " + GlCache.boundTexture(u));
      if (textured != GlCache.textureOn(u)) out.add("texture2D" + u + " GL " + textured + " cache " + GlCache.textureOn(u));
    }
    org.lwjgl.opengl.GL13.glActiveTexture(0x84C0 + unit);
    for (int cap : GlCache.caps()) {
      boolean gl = GL11.glIsEnabled(cap), cached = GlCache.enabled(cap);
      if (gl != cached) out.add("cap " + Integer.toHexString(cap) + " GL " + gl + " cache " + cached);
    }
    return out;
  }
}
