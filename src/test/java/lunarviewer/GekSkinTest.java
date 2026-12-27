package lunarviewer;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * The GPU skinning shader's maths ({@link SkinShader}, the shader in Java floats) against the CPU mesh
 * ({@link GekModel#build}) on the fixture models and every GEK model cached by the mod on this machine (OneClient's
 * {@code config/lunarviewer}, or the directory given as the first argument), over random poses with signed zeros, zero
 * and mirroring scales, hidden bones and {@code only} sets. Positions may differ by float rounding (at most 1e-4 blocks),
 * UVs not at all, Lunar's byte normals by at most one step on a component that sits on a step boundary.
 */
public final class GekSkinTest {
  private static final Random random = new Random(7);

  public static void main(String[] args) throws Exception {
    Map<String, JsonObject> models = new TreeMap<>();
    try (var files = Files.list(Paths.get("tests/fixtures/gek"))) {
      for (Path p : (Iterable<Path>) files::iterator)
        if (p.toString().endsWith(".geo.json")) models.put(p.getFileName().toString(), json(p));
    }
    Path cache = args.length > 0 ? Paths.get(args[0])
        : Paths.get(System.getProperty("user.home"), "Library/Application Support/Polyfrost/OneClient/.minecraft/config/lunarviewer");
    if (Files.isRegularFile(cache.resolve("asset-index.txt")))
      for (String line : Files.readAllLines(cache.resolve("asset-index.txt"))) {
        String[] f = line.split(" ");
        Path file = f.length > 1 ? cache.resolve("assets").resolve(f[1]) : null;
        if (f[0].endsWith(".geo.json") && Files.isRegularFile(file)) models.put(f[0], json(file));
      }
    int checked = 0, vertices = 0, normalSteps = 0, toCpu = 0, poses = 0;
    double worst = 0;
    for (Map.Entry<String, JsonObject> entry : models.entrySet()) {
      GekModel model;
      try {
        model = GekModel.parse(entry.getValue());
      } catch (RuntimeException rejected) {
        continue;
      }
      checked++;
      List<String> names = new ArrayList<>();
      for (GekModel.Bone b : model.bones) names.add(b.name);
      GekModel.Buffer cpu = new GekModel.Buffer();
      Map<String, GekAnimation.Transform> pose = new HashMap<>();
      for (int frame = 0; frame < 24; frame++) {
        for (String n : names)
          if (frame % 4 == 0 || random.nextInt(3) == 0) {
            if (random.nextInt(5) == 0) pose.remove(n);
            else pose.put(n, transform());
          }
        Set<String> hidden = new HashSet<>();
        if (frame % 5 == 4) for (String n : names) if (random.nextInt(4) == 0) hidden.add(n);
        Set<String> only = frame % 7 == 6 && !names.isEmpty() ? Set.of(names.get(random.nextInt(names.size()))) : null;
        String where = entry.getKey() + " frame " + frame;
        poses++;
        String cpuError = null, gpuError = null;
        try {
          model.build(cpu, pose, hidden, Map.of(), only);
        } catch (IllegalArgumentException e) {
          cpuError = e.getMessage();
        }
        if (cpuError == null) cachedUniforms(cpu, model.bones.size(), where);
        float[] gpu = null;
        if (cpuError == null)
          try {
            gpu = SkinShader.mesh(cpu, true);
          } catch (IllegalArgumentException e) {
            gpuError = e.getMessage();
          }
        if (!Objects.equals(cpuError, gpuError)) throw new AssertionError(where + ": CPU " + cpuError + ", GPU " + gpuError);
        if (cpuError != null) continue;
        if (gpu == null) {
          toCpu++;
          continue;
        }
        if (gpu.length != cpu.size) throw new AssertionError(where + ": " + gpu.length / 8 + " vertices, CPU " + cpu.size / 8);
        for (int i = 0; i < gpu.length; i += 8) {
          for (int k = 0; k < 3; k++) {
            double d = Math.abs(gpu[i + k] - cpu.vertices[i + k]) / 16;
            worst = Math.max(worst, d);
            if (!(d <= 1e-4)) throw new AssertionError(where + ": vertex " + i / 8 + " moved " + d + " blocks");
          }
          for (int k = 3; k < 5; k++)
            if (Float.floatToRawIntBits(gpu[i + k]) != Float.floatToRawIntBits(cpu.vertices[i + k]))
              throw new AssertionError(where + ": vertex " + i / 8 + " UV differs");
          for (int k = 5; k < 8; k++) {
            int a = (int) (cpu.vertices[i + k] * 127), b = Math.round(gpu[i + k] * 127);
            if (a == b) continue;
            // A component one step off is a CPU value within float rounding of a step boundary.
            double boundary = Math.abs(cpu.vertices[i + k] * 127 - Math.round(cpu.vertices[i + k] * 127));
            if (Math.abs(a - b) > 1 || boundary > 1e-3) throw new AssertionError(where + ": vertex " + i / 8 + " normal " + a + " vs " + b);
            normalSteps++;
          }
        }
        vertices += gpu.length / 8;
      }
    }
    if (checked < models.size() / 2 || checked == 0) throw new AssertionError("Only " + checked + " of " + models.size() + " models parsed");
    System.out.printf(Locale.ROOT, "GekSkinTest: %d models, %d poses (%d left to the CPU), %d vertices, worst position %.2e blocks,"
        + " %d normal components one step off%n", checked, poses, toCpu, vertices, worst, normalSteps);
  }

  /**
   * Each drawn bone's cached uniforms ({@link GekModel#skinUniforms(GekModel.Buffer, int)}, kept while its matrix stays)
   * are bit for bit what this pose gives afresh: the buffer is reused across poses that leave some bones alone.
   */
  private static void cachedUniforms(GekModel.Buffer posed, int bones, String where) {
    float[] fresh = new float[24];
    for (int i = 0; i < bones; i++) {
      if (!GekModel.drawn(posed, i)) continue;
      boolean ok;
      try {
        ok = GekModel.skinUniforms(posed, i, fresh, 0);
      } catch (IllegalArgumentException nonfinite) {
        continue;
      }
      if (GekModel.skinUniforms(posed, i) != ok) throw new AssertionError(where + ": bone " + i + " cached decision differs");
      for (int k = 0; k < 24; k++)
        if (Float.floatToRawIntBits(fresh[k]) != Float.floatToRawIntBits(posed.skin[i * 24 + k]))
          throw new AssertionError(where + ": bone " + i + " cached uniform " + k + " differs");
    }
  }

  private static JsonObject json(Path p) throws Exception {
    return JsonParser.parseString(new String(Files.readAllBytes(p), StandardCharsets.UTF_8)).getAsJsonObject();
  }

  /** A random bone pose: offsets, any rotation, scales near 1 with some flattening, mirroring and zero ones, signed zeros. */
  private static GekAnimation.Transform transform() {
    double[] p = {random.nextGaussian() * 3, random.nextGaussian(), random.nextGaussian()},
        r = {random.nextDouble() * 360 - 180, random.nextDouble() * 90, random.nextGaussian() * 30},
        s = {1 + random.nextGaussian() * .2, random.nextInt(10) == 0 ? -1 : 1, random.nextInt(80) == 0 ? 0 : 1};
    for (double[] v : new double[][] {p, r})
      for (int i = 0; i < 3; i++) if (random.nextInt(6) == 0) v[i] = random.nextBoolean() ? -0.0 : 0.0;
    // A bone scaled to nothing, as hiding animations do.
    if (random.nextInt(40) == 0) s = new double[] {0, random.nextBoolean() ? -0.0 : 0.0, 0};
    return new GekAnimation.Transform(p, r, s);
  }
}
