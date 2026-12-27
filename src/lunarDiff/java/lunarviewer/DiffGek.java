package lunarviewer;

import com.google.gson.*;
import java.lang.reflect.*;
import java.util.*;

/**
 * GEK model baking: every geometry in Lunar's catalog baked by Lunar's GeckoLib ({@code e.d.d.a.b.a} to
 * {@code e.d.c.b.a}), posed through its CPU bone stack ({@code e.d.f.h$b}, what 1.8 on macOS draws with) and expanded to
 * vertices by its 1.8 renderer ({@code v.b.c.d}), against {@link GekModel#mesh} and the GPU skinning shader
 * ({@link SkinShader}). All get the same poses: rest, and
 * seeded random bone rotations, offsets and scales (one with a mirroring scale).
 *
 * <p>Lunar works in blocks in a frame with X negated; the mod in pixels. A mod quad's corner {@code i} is Lunar's
 * corner {@code 3 - i} mirrored (negating X reverses the winding).
 */
final class DiffGek {
  static final String NAME = "GEK bake (vertices, UVs, normals)";
  private final DiffLunar l;
  private final Object gson;
  private final Class<?> geoFile, snapshot, bone, frame, either;
  private final Method fromJson, bake, boneIndex, renderer, snapshotOf, setScale, setOffset, setRotation, stackCompute, left, right;
  private final Constructor<?> stack, frameNew;

  DiffGek(DiffLunar l) {
    this.l = l;
    geoFile = l.type("e.d.d.a.b.a");
    gson = DiffLunar.getStatic(geoFile, "QX");
    fromJson = DiffLunar.method(gson.getClass(), "fromJson", String.class, Class.class);
    bake = DiffLunar.method(geoFile, "P", l.type("com.moonsworth.lunar.c.C.B"));
    bone = l.type("e.d.c.b.b");
    boneIndex = DiffLunar.method(bone, "index");
    snapshot = l.type("e.d.b.b.d");
    snapshotOf = DiffLunar.method(snapshot, "b", bone);
    setScale = DiffLunar.method(snapshot, "n", float.class, float.class, float.class);
    setOffset = DiffLunar.method(snapshot, "o", float.class, float.class, float.class);
    setRotation = DiffLunar.method(snapshot, "p", float.class, float.class, float.class);
    Class<?> stackType = l.type("e.d.f.h$b");
    stack = DiffLunar.constructor(stackType, snapshot.arrayType(), int.class);
    stackCompute = DiffLunar.method(stackType, "h", bone.arrayType());
    frame = l.type("e.d.g.a$a");
    either = l.type("com.lunarclient.dfu.datafixers.util.Either");
    left = DiffLunar.method(either, "left", Object.class);
    right = DiffLunar.method(either, "right", Object.class);
    frameNew = DiffLunar.constructor(frame, l.type("e.d.c.b.a"), l.type("com.moonsworth.lunar.c.C.B"), either);
    renderer = DiffLunar.method(l.type("v.b.c.d"), "a", frame, boolean.class, boolean.class);
  }

  /** Lunar's baked model of a geometry file. */
  Object bake(String json) {
    Object parsed = DiffLunar.call(fromJson, gson, json, geoFile);
    return DiffLunar.call(bake, parsed, (Object) null);
  }

  /** Lunar's bones by name. */
  @SuppressWarnings("unchecked")
  Map<String, Object> bones(Object model) {
    Object supplier = DiffLunar.call(DiffLunar.method(model.getClass(), "xK"), model);
    return (Map<String, Object>) DiffLunar.call(DiffLunar.method(supplier.getClass(), "get"), supplier);
  }

  /**
   * Lunar's snapshots for a pose in the mod's convention (degrees and pixels in the mod's frame, rotations added to
   * the bone's own): offset (x, y, z) px, rotation (-x, -y, z) in radians, scale as is.
   */
  Object snapshots(Object model, Map<String, GekAnimation.Transform> pose) {
    int count = (int) DiffLunar.call(DiffLunar.method(model.getClass(), "xH"), model);
    Object array = Array.newInstance(snapshot, count);
    Map<String, Object> bones = bones(model);
    for (Map.Entry<String, GekAnimation.Transform> e : pose.entrySet()) {
      Object b = bones.get(e.getKey());
      if (b == null) continue;
      GekAnimation.Transform t = e.getValue();
      Object s = DiffLunar.call(snapshotOf, null, b);
      DiffLunar.call(setOffset, s, (float) t.position[0], (float) t.position[1], (float) t.position[2]);
      DiffLunar.call(setRotation, s, (float) Math.toRadians(-t.rotation[0]), (float) Math.toRadians(-t.rotation[1]),
          (float) Math.toRadians(t.rotation[2]));
      DiffLunar.call(setScale, s, (float) t.scale[0], (float) t.scale[1], (float) t.scale[2]);
      Array.set(array, (int) DiffLunar.call(boneIndex, b), s);
    }
    return array;
  }

  /** Lunar's vertex stream for a pose: x, y, z (blocks), u, v, packed normal bytes; four per quad. */
  float[] lunarVertices(Object model, Object snapshots) {
    Object cubes = DiffLunar.call(DiffLunar.method(model.getClass(), "xM"), model);
    Object cubeArray = DiffLunar.call(DiffLunar.method(cubes.getClass(), "get"), cubes);
    Object topBones = DiffLunar.call(DiffLunar.method(model.getClass(), "xG"), model);
    Object stackObj = DiffLunar.create(stack, snapshots, Array.getLength(cubeArray));
    Object posed = DiffLunar.call(stackCompute, stackObj, topBones);
    Object f = DiffLunar.create(frameNew, model, null, DiffLunar.call(right, null, posed));
    float[] v = (float[]) DiffLunar.call(renderer, null, f, false, false);
    return v == null ? new float[0] : v;
  }

  /** Lunar's posed frame ({@code e.d.g.a$a}) of a baked model at rest, posed through its CPU bone stack. */
  Object restFrame(Object model) {
    Object cubes = DiffLunar.call(DiffLunar.method(model.getClass(), "xM"), model);
    Object cubeArray = DiffLunar.call(DiffLunar.method(cubes.getClass(), "get"), cubes);
    Object topBones = DiffLunar.call(DiffLunar.method(model.getClass(), "xG"), model);
    Object stackObj = DiffLunar.create(stack, snapshots(model, Map.of()), Array.getLength(cubeArray));
    Object posed = DiffLunar.call(stackCompute, stackObj, topBones);
    return DiffLunar.create(frameNew, model, null, DiffLunar.call(right, null, posed));
  }

  /** Random poses for the given bones, seeded by the asset so runs repeat. */
  static List<Map<String, GekAnimation.Transform>> poses(List<String> bones, long seed) {
    List<Map<String, GekAnimation.Transform>> out = new ArrayList<>();
    out.add(Map.of());
    Random r = new Random(seed);
    for (int n = 0; n < 3; n++) {
      Map<String, GekAnimation.Transform> pose = new LinkedHashMap<>();
      for (String b : bones) {
        if (r.nextInt(3) == 0) continue;
        double[] p = {r.nextInt(7) - 3, r.nextInt(7) - 3, r.nextInt(7) - 3},
            rot = {r.nextDouble() * 120 - 60, r.nextDouble() * 120 - 60, r.nextDouble() * 120 - 60},
            s = {1, 1, 1};
        if (n >= 1) s = new double[] {.5 + r.nextDouble(), .5 + r.nextDouble(), .5 + r.nextDouble()};
        if (n == 2 && r.nextInt(4) == 0) s[r.nextInt(3)] *= -1;
        pose.put(b, new GekAnimation.Transform(p, rot, s));
      }
      out.add(pose);
    }
    return out;
  }

  /** Compares one geometry file; returns the samples run. */
  int compare(String asset, String json, DiffReport report) {
    Object model;
    try {
      model = bake(json);
    } catch (RuntimeException e) {
      GekModel mod = null;
      try { mod = GekModel.parse(JsonParser.parseString(json).getAsJsonObject()); } catch (RuntimeException ignored) {}
      if (mod != null) report.differ(NAME, "Lunar rejects a model the mod draws", asset, json.length(), String.valueOf(e));
      return 0;
    }
    GekModel mod;
    try {
      mod = GekModel.parse(JsonParser.parseString(json).getAsJsonObject());
    } catch (RuntimeException e) {
      report.differ(NAME, "mod rejects a model Lunar bakes", asset, json.length(), String.valueOf(e));
      return 0;
    }
    List<String> names = new ArrayList<>();
    for (GekModel.Bone b : mod.bones) names.add(b.name);
    int samples = 0;
    for (Map<String, GekAnimation.Transform> pose : poses(names, asset.hashCode())) {
      float[] lv = lunarVertices(model, snapshots(model, pose));
      float[] mv;
      try {
        mv = mod.mesh(pose).vertices;
      } catch (RuntimeException e) {
        report.differ(NAME, "mod mesh throws", asset, json.length(), String.valueOf(e));
        continue;
      }
      samples++;
      String pname = pose.isEmpty() ? "rest pose" : "random pose " + (samples - 1);
      compareQuads(asset, json.length(), pname, lv, mv, mod, report);
      // The same pose skinned on the GPU (GekSkin's shader, in Java floats): positions within the same tolerance,
      // which float rounding stays far inside; a pose the shader leaves to the CPU is the CPU mesh above.
      GekModel.Buffer posed = new GekModel.Buffer();
      mod.pose(posed, pose, Set.of(), Map.of(), null);
      float[] gv = SkinShader.mesh(posed, false);
      if (gv != null) compareQuads(asset, json.length(), pname + " (GPU skinning)", lv, gv, mod, report);
    }
    return samples;
  }

  private record Quad(float[][] p, float[][] uv, float[] n) {}

  private static List<Quad> lunarQuads(float[] v) {
    List<Quad> q = new ArrayList<>();
    for (int i = 0; i + 24 <= v.length; i += 24) {
      float[][] p = new float[4][], uv = new float[4][];
      for (int k = 0; k < 4; k++) {
        int o = i + k * 6;
        p[k] = new float[] {v[o], v[o + 1], v[o + 2]};
        uv[k] = new float[] {v[o + 3], v[o + 4]};
      }
      int packed = Float.floatToRawIntBits(v[i + 5]);
      float[] n = {(byte) packed / 127f, (byte) (packed >> 8) / 127f, (byte) (packed >> 16) / 127f};
      q.add(new Quad(p, uv, n));
    }
    return q;
  }

  /** The mod's quads in Lunar's frame and order: corner i is the mod's corner 3 - i, X negated, in blocks. */
  private static List<Quad> modQuads(float[] v) {
    List<Quad> q = new ArrayList<>();
    int[] corner = {0, 1, 2, 5};
    for (int i = 0; i + 48 <= v.length; i += 48) {
      float[][] p = new float[4][], uv = new float[4][];
      for (int k = 0; k < 4; k++) {
        int o = i + corner[3 - k] * 8;
        p[k] = new float[] {-v[o] / 16, v[o + 1] / 16, v[o + 2] / 16};
        uv[k] = new float[] {v[o + 3], v[o + 4]};
      }
      int o = i;
      q.add(new Quad(p, uv, new float[] {-v[o + 5], v[o + 6], v[o + 7]}));
    }
    return q;
  }

  private static String fmt(float[] a) {
    StringBuilder s = new StringBuilder("(");
    for (int i = 0; i < a.length; i++) s.append(i == 0 ? "" : ", ").append(String.format(Locale.ROOT, "%.4f", a[i]));
    return s.append(')').toString();
  }

  private static boolean near(float[] a, float[] b, double eps) {
    for (int i = 0; i < a.length; i++) if (!(Math.abs(a[i] - b[i]) <= eps)) return false;
    return true;
  }

  /** Lunar packs each normal component as (int) (n * 127) in a byte. */
  private static boolean normalNear(float[] mod, float[] lunar) {
    for (int i = 0; i < 3; i++) if ((byte) (int) (mod[i] * 127f) / 127f != lunar[i] && Math.abs(mod[i] - lunar[i]) > 1.5 / 127) return false;
    return true;
  }

  /** Whether two quads have the same corners, in any order. */
  private static boolean sameCorners(Quad a, Quad b, double eps) {
    boolean[] used = new boolean[4];
    outer:
    for (float[] p : a.p) {
      for (int k = 0; k < 4; k++)
        if (!used[k] && near(p, b.p[k], eps)) { used[k] = true; continue outer; }
      return false;
    }
    return true;
  }

  private void compareQuads(String asset, long size, String pose, float[] lv, float[] mv, GekModel mod, DiffReport report) {
    compareQuads(NAME, asset, size, pose, lv, mv, report);
  }

  /** Lunar's vertex stream against the mod's mesh, quad by quad, reported under {@code name}; true when equal. */
  static boolean compareQuads(String name, String asset, long size, String pose, float[] lv, float[] mv, DiffReport report) {
    int before = report.total();
    quads(name, asset, size, pose, lv, mv, report);
    return report.total() == before;
  }

  private static void quads(String NAME, String asset, long size, String pose, float[] lv, float[] mv, DiffReport report) {
    List<Quad> lq = lunarQuads(lv), mq = modQuads(mv);
    if (Boolean.getBoolean("lunarDiff.dump")) {
      System.out.println("== " + asset + " " + pose);
      for (int i = 0; i < Math.max(lq.size(), mq.size()); i++)
        System.out.println(i + " L " + (i < lq.size() ? fmt(lq.get(i).p[0]) + fmt(lq.get(i).p[1]) + fmt(lq.get(i).p[2]) + fmt(lq.get(i).p[3]) + " uv" + fmt(lq.get(i).uv[0]) + fmt(lq.get(i).uv[2]) : "")
            + "\n" + i + " M " + (i < mq.size() ? fmt(mq.get(i).p[0]) + fmt(mq.get(i).p[1]) + fmt(mq.get(i).p[2]) + fmt(mq.get(i).p[3]) + " uv" + fmt(mq.get(i).uv[0]) + fmt(mq.get(i).uv[2]) : ""));
    }
    if (lq.size() != mq.size()) {
      report.differ(NAME, "quad count", asset, size, pose + ": Lunar " + lq.size() + ", mod " + mq.size());
      return;
    }
    double eps = 2e-4;
    boolean sameOrder = true;
    for (int i = 0; i < lq.size() && sameOrder; i++) sameOrder = sameCorners(lq.get(i), mq.get(i), eps);
    List<Quad> m2 = mq;
    if (!sameOrder) {
      // Match each Lunar quad to the mod's quad on the same corners, then judge order separately.
      List<Quad> pool = new ArrayList<>(mq);
      m2 = new ArrayList<>();
      for (Quad q : lq) {
        int found = -1;
        for (int j = 0; j < pool.size() && found < 0; j++) if (sameCorners(q, pool.get(j), eps)) found = j;
        if (found < 0) {
          report.differ(NAME, "quad positions", asset, size, pose + ": Lunar quad " + fmt(q.p[0]) + fmt(q.p[1]) + fmt(q.p[2]) + fmt(q.p[3]) + " has no mod quad on the same corners");
          return;
        }
        m2.add(pool.remove(found));
      }
      report.differ(NAME, "draw order", asset, size, pose + ": same quads, different order (matters for translucency)");
    }
    for (int i = 0; i < lq.size(); i++) {
      Quad a = lq.get(i), b = m2.get(i);
      for (int k = 0; k < 4; k++) {
        if (!near(a.p[k], b.p[k], eps)) {
          report.differ(NAME, "corner order (winding or start)", asset, size, pose + ": quad " + i + " corner " + k + " Lunar " + fmt(a.p[k]) + " mod " + fmt(b.p[k]));
          return;
        }
        if (!near(a.uv[k], b.uv[k], 1e-5)) {
          report.differ(NAME, "UV", asset, size, pose + ": quad " + i + " corner " + k + " at " + fmt(a.p[k]) + " Lunar " + fmt(a.uv[k]) + " mod " + fmt(b.uv[k]));
          return;
        }
      }
      if (!normalNear(b.n, a.n)) {
        report.differ(NAME, "normal", asset, size, pose + ": quad " + i + " at " + fmt(a.p[0]) + " Lunar " + fmt(a.n) + " mod " + fmt(b.n));
        return;
      }
    }
  }
}
