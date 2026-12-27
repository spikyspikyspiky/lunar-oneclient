package lunarviewer;

import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Legacy OBJ cosmetics: every {@code .obj} in the catalog read by Lunar (its BOBJ loader, {@code r.a.a.f.a.b.h.g}, then
 * {@code h.b} per object, as {@code util.j.a} loads them) against {@link ObjMesh#read}: triangles, UVs and normals.
 */
final class DiffObj {
  static final String NAME = "Legacy OBJ meshes (triangles, UVs, normals)";
  private final Method load, compile;

  DiffObj(DiffLunar l) {
    Class<?> loader = l.type("r.a.a.f.a.b.h");
    load = DiffLunar.method(loader, "g", InputStream.class);
    compile = DiffLunar.method(loader, "b", l.type("r.a.a.f.a.b.h$a"));
  }

  private record Corner(float x, float y, float z, float u, float v, float nx, float ny, float nz) {}

  private static String key(List<Corner> tri) {
    StringBuilder s = new StringBuilder();
    for (Corner c : tri) s.append(Math.round(c.x * 1e4)).append(',').append(Math.round(c.y * 1e4)).append(',').append(Math.round(c.z * 1e4)).append(';');
    return s.toString();
  }

  int compare(String asset, byte[] obj, DiffReport report) throws IOException {
    Object data = DiffLunar.call(load, null, new ByteArrayInputStream(obj));
    @SuppressWarnings("unchecked")
    Map<String, Object> meshes = (Map<String, Object>) DiffLunar.call(compile, null, data);
    List<List<Corner>> lunar = new ArrayList<>();
    for (Object m : meshes.values()) {
      float[] p = (float[]) DiffLunar.get(m, "eKr"), uv = (float[]) DiffLunar.get(m, "eKs"), n = (float[]) DiffLunar.get(m, "eKt");
      for (int i = 0; i + 3 <= p.length / 4; i += 3) {
        List<Corner> tri = new ArrayList<>();
        for (int k = i; k < i + 3; k++)
          tri.add(new Corner(p[k * 4], p[k * 4 + 1], p[k * 4 + 2], uv[k * 2], uv[k * 2 + 1], n[k * 3], n[k * 3 + 1], n[k * 3 + 2]));
        lunar.add(tri);
      }
    }
    ObjMesh mod;
    try {
      mod = ObjMesh.read(new StringReader(new String(obj, StandardCharsets.UTF_8)));
    } catch (IOException e) {
      report.differ(NAME, "mod rejects", asset, obj.length, String.valueOf(e));
      return 0;
    }
    List<List<Corner>> modTris = new ArrayList<>();
    float[] v = mod.vertices;
    for (int i = 0; i + 24 <= v.length; i += 24) {
      List<Corner> tri = new ArrayList<>();
      for (int k = 0; k < 3; k++) {
        int o = i + k * 8;
        tri.add(new Corner(v[o], v[o + 1], v[o + 2], v[o + 3], v[o + 4], v[o + 5], v[o + 6], v[o + 7]));
      }
      modTris.add(tri);
    }
    if (lunar.size() != modTris.size()) {
      report.differ(NAME, "triangle count", asset, obj.length, "Lunar " + lunar.size() + ", mod " + modTris.size());
      return 1;
    }
    for (int i = 0; i < lunar.size(); i++)
      if (!key(lunar.get(i)).equals(key(modTris.get(i)))) {
        report.differ(NAME, "draw order", asset, obj.length, "triangle " + i + " differs in order");
        break;
      }
    Map<String, Deque<List<Corner>>> byKey = new HashMap<>();
    for (List<Corner> t : modTris) byKey.computeIfAbsent(key(t), k -> new ArrayDeque<>()).add(t);
    for (List<Corner> t : lunar) {
      Deque<List<Corner>> d = byKey.get(key(t));
      if (d == null || d.isEmpty()) {
        report.differ(NAME, "triangle positions", asset, obj.length, "Lunar triangle " + t + " missing in the mod");
        return 1;
      }
      List<Corner> m = d.poll();
      for (int k = 0; k < 3; k++) {
        Corner a = t.get(k), b = m.get(k);
        if (Math.abs(a.u - b.u) > 1e-6 || Math.abs(a.v - b.v) > 1e-6) {
          report.differ(NAME, "UV", asset, obj.length, "Lunar " + a + ", mod " + b);
          return 1;
        }
        double ln = Math.sqrt(a.nx * a.nx + a.ny * a.ny + a.nz * a.nz);
        double[] an = ln == 0 ? new double[3] : new double[] {a.nx / ln, a.ny / ln, a.nz / ln};
        if (Math.abs(an[0] - b.nx) > 1e-4 || Math.abs(an[1] - b.ny) > 1e-4 || Math.abs(an[2] - b.nz) > 1e-4) {
          report.differ(NAME, ln == 0 ? "normal (Lunar has none)" : "normal", asset, obj.length, "Lunar " + a + ", mod " + b);
          return 1;
        }
      }
    }
    return 1;
  }
}
