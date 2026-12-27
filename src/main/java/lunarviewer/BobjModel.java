package lunarviewer;

import java.io.*;
import java.util.*;

/**
 * Weighted BOBJ mesh and hierarchy, independent of GL. Matrices row-major; coordinates world units.
 */
final class BobjModel {
  static final class Bone {
    final String name, parent;
    final double[] bind, inverse, local;

    Bone(String name, String parent, double[] bind, Map<String, Bone> bones) throws IOException {
      this.name = name;
      this.parent = parent;
      this.bind = bind;
      inverse = inverse(bind);
      if (!parent.isEmpty() && !bones.containsKey(parent))
        throw new IOException("Parent must precede BOBJ bone");
      local = parent.isEmpty() ? bind : mul(bones.get(parent).inverse, bind);
    }
  }

  static final class Weight {
    final String bone;
    double value;

    Weight(String b, double v) {
      bone = b;
      value = v;
    }
  }

  static final class Vertex {
    final double[] position;
    final List<Weight> weights = new ArrayList<>();

    Vertex(double[] p) {
      position = p;
    }
  }

  static final class Face {
    final int[] v = new int[3], uv = new int[3], normal = new int[3];

    Face(String[] p) {
      for (int i = 0; i < 3; i++) {
        String[] q = p[i + 1].split("/");
        v[i] = Integer.parseInt(q[0]) - 1;
        uv[i] = q.length > 1 && !q[1].isEmpty() ? Integer.parseInt(q[1]) - 1 : -1;
        normal[i] = q.length > 2 ? Integer.parseInt(q[2]) - 1 : -1;
      }
    }
  }

  final Map<String, Bone> bones = new LinkedHashMap<>();
  final Map<String, List<Face>> meshes = new LinkedHashMap<>();
  final List<Vertex> vertices = new ArrayList<>();
  final List<double[]> uv = new ArrayList<>(), normals = new ArrayList<>();
  final List<String> unsupported = new ArrayList<>();

  static BobjModel parse(Reader reader) throws IOException {
    BobjModel model = new BobjModel();
    BufferedReader in = new BufferedReader(reader);
    List<Face> mesh = null;
    Vertex vertex = null;
    String line;
    int count = 0;
    while ((line = in.readLine()) != null) {
      if (line.length() > 8192 || ++count > 2000000) throw new IOException("BOBJ model limit");
      String[] p = line.trim().split("\\s+");
      if (p.length < 2) continue;
      switch (p[0]) {
        case "arm_bone":
          int start = p.length - 19;
          String parent = start == 2 ? "" : p[2];
          double[] bind = new double[16];
          for (int i = 0; i < 16; i++) bind[i] = Double.parseDouble(p[start + 3 + i]);
          if (model.bones.containsKey(p[1])) throw new IOException("Duplicate BOBJ bone");
          model.bones.put(p[1], new Bone(p[1], parent, bind, model.bones));
          break;
        case "arm_ik":
          model.unsupported.add(line);
          break;
        case "o":
          mesh = new ArrayList<>();
          model.meshes.put(p[1], mesh);
          break;
        case "v":
          vertex = new Vertex(vector(p));
          model.vertices.add(vertex);
          break;
        case "vw":
          if (vertex == null) throw new IOException("Weight without vertex");
          double weight = Double.parseDouble(p[2]);
          if (weight >= .05) vertex.weights.add(new Weight(p[1], weight));
          break;
        case "vt":
          model.uv.add(new double[] {Double.parseDouble(p[1]), Double.parseDouble(p[2])});
          break;
        case "vn":
          model.normals.add(vector(p));
          break;
        case "f":
          if (mesh == null || p.length != 4)
            throw new IOException("Expected triangulated BOBJ mesh");
          mesh.add(new Face(p));
          break;
        default:
          break;
      }
    }
    for (Vertex v : model.vertices) {
      double total = 0;
      for (Weight w : v.weights) total += w.value;
      if (total > 0 && total < 1) v.weights.get(v.weights.size() - 1).value += 1 - total;
      while (v.weights.size() > 4) v.weights.remove(v.weights.size() - 1);
    }
    for (List<Face> faces : model.meshes.values())
      for (Face f : faces)
        for (int i = 0; i < 3; i++)
          if (f.v[i] < 0
              || f.v[i] >= model.vertices.size()
              || f.uv[i] >= model.uv.size()
              || f.normal[i] >= model.normals.size())
            throw new IOException("BOBJ face index out of bounds");
    return model;
  }

  Map<String, double[]> pose(BobjAnimation.Action action, double frame) {
    return pose(action, frame, null, 0, 1, null);
  }

  /**
   * Skinning matrices for {@code action} at {@code frame}, faded in from {@code previous} (frozen at
   * {@code previousFrame}) while {@code progress < 1}. {@code head} is the player's look as
   * {pitch, body yaw - head yaw} in radians: like Lunar's AnimatorController, the head bone starts from it
   * and only rotation channels the action animates replace it. Null leaves the head at rest.
   */
  Map<String, double[]> pose(
      BobjAnimation.Action action,
      double frame,
      BobjAnimation.Action previous,
      double previousFrame,
      double progress,
      double[] head) {
    Map<String, double[]> global = new LinkedHashMap<>(), skin = new LinkedHashMap<>();
    for (Bone b : bones.values()) {
      double[] v = {0, 0, 0, 0, 0, 0, 1, 1, 1};
      if (head != null && b.name.equals("head")) { v[3] = head[0]; v[4] = head[1]; }
      if (action != null) action.fill(b.name, frame, v);
      if (previous != null && progress < 1) {
        BobjAnimation.Channel[] channels = previous.bones.get(b.name);
        if (channels != null)
          for (int i = 0; i < 9; i++)
            if (channels[i] != null) {
              double old = channels[i].sample(previousFrame);
              v[i] = old + (v[i] - old) * Math.max(0, progress);
            }
      }
      double[] t = identity();
      t[3] = v[0];
      t[7] = v[1];
      t[11] = v[2];
      t[0] = v[6];
      t[5] = v[7];
      t[10] = v[8];
      double[] local = mul(mul(b.local, t), rotation(v[3], v[4], v[5]));
      double[] world = b.parent.isEmpty() ? local : mul(global.get(b.parent), local);
      global.put(b.name, world);
      skin.put(b.name, mul(world, b.inverse));
    }
    return skin;
  }

  /** Interleaved triangle XYZ UV normals. Props can use the body model's skinning matrices. */
  float[] mesh(String name, Map<String, double[]> pose) {
    List<Face> faces = meshes.get(name);
    if (faces == null) return new float[0];
    float[] out = new float[faces.size() * 24];
    int n = 0;
    for (Face f : faces) {
      double[][] points = new double[3][], ns = new double[3][];
      for (int i = 0; i < 3; i++) {
        Vertex v = vertices.get(f.v[i]);
        double[] normal = f.normal[i] < 0 ? null : normals.get(f.normal[i]);
        points[i] = skin(v, v.position, pose, false);
        ns[i] = normal == null ? null : skin(v, normal, pose, true);
      }
      double[] a = sub(points[1], points[0]),
          b = sub(points[2], points[0]),
          flat = {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
      for (int i = 0; i < 3; i++) {
        double[] p = points[i],
            u = f.uv[i] < 0 ? new double[2] : uv.get(f.uv[i]),
            normal = ns[i] == null ? flat : ns[i];
        double length =
            Math.sqrt(normal[0] * normal[0] + normal[1] * normal[1] + normal[2] * normal[2]);
        if (length == 0) length = 1;
        double[] data = {
          p[0],
          p[1],
          p[2],
          u[0],
          1 - u[1],
          normal[0] / length,
          normal[1] / length,
          normal[2] / length
        };
        for (double d : data) {
          if (!Double.isFinite(d)) throw new IllegalArgumentException("Nonfinite BOBJ pose");
          out[n++] = (float) d;
        }
      }
    }
    return out;
  }

  /**
   * Lunar's skinning ({@code r.a.a.f.a.a.c}): each bone's transform weighted, summed with w = the summed weight, and
   * drawn as a 4-component vertex, so GL divides the position by the weights' sum (above 1 on some slim hand vertices).
   * Normals aren't divided.
   */
  private static double[] skin(Vertex v, double[] p, Map<String, double[]> pose, boolean normal) {
    if (v.weights.isEmpty()) return p;
    double[] out = new double[3];
    double sum = 0;
    for (Weight w : v.weights) {
      double[] m = pose.get(w.bone);
      if (m == null) throw new IllegalArgumentException("Missing BOBJ bone " + w.bone);
      sum += w.value;
      for (int i = 0; i < 3; i++)
        out[i] +=
            w.value
                * (m[i * 4] * p[0]
                    + m[i * 4 + 1] * p[1]
                    + m[i * 4 + 2] * p[2]
                    + (normal ? 0 : m[i * 4 + 3]));
    }
    if (!normal) for (int i = 0; i < 3; i++) out[i] /= sum;
    return out;
  }

  private static double[] vector(String[] p) {
    return new double[] {
      Double.parseDouble(p[1]), Double.parseDouble(p[2]), Double.parseDouble(p[3])
    };
  }

  private static double[] sub(double[] a, double[] b) {
    return new double[] {a[0] - b[0], a[1] - b[1], a[2] - b[2]};
  }

  static double[] identity() {
    return new double[] {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
  }

  static double[] mul(double[] a, double[] b) {
    double[] m = new double[16];
    for (int i = 0; i < 4; i++)
      for (int j = 0; j < 4; j++)
        for (int k = 0; k < 4; k++) m[i * 4 + j] += a[i * 4 + k] * b[k * 4 + j];
    return m;
  }

  private static double[] inverse(double[] a) throws IOException {
    double[][] m = new double[4][8];
    for (int i = 0; i < 4; i++) {
      System.arraycopy(a, i * 4, m[i], 0, 4);
      m[i][i + 4] = 1;
    }
    for (int c = 0; c < 4; c++) {
      int pivot = c;
      for (int i = c + 1; i < 4; i++) if (Math.abs(m[i][c]) > Math.abs(m[pivot][c])) pivot = i;
      if (Math.abs(m[pivot][c]) < 1e-12) throw new IOException("Singular BOBJ bind matrix");
      double[] row = m[c];
      m[c] = m[pivot];
      m[pivot] = row;
      double d = m[c][c];
      for (int j = 0; j < 8; j++) m[c][j] /= d;
      for (int i = 0; i < 4; i++)
        if (i != c) {
          double f = m[i][c];
          for (int j = 0; j < 8; j++) m[i][j] -= f * m[c][j];
        }
    }
    double[] out = new double[16];
    for (int i = 0; i < 4; i++) System.arraycopy(m[i], 4, out, i * 4, 4);
    return out;
  }

  private static double[] rotation(double x, double y, double z) {
    double cx = Math.cos(x),
        sx = Math.sin(x),
        cy = Math.cos(y),
        sy = Math.sin(y),
        cz = Math.cos(z),
        sz = Math.sin(z);
    return new double[] {
      cz * cy,
      cz * sy * sx - sz * cx,
      cz * sy * cx + sz * sx,
      0,
      sz * cy,
      sz * sy * sx + cz * cx,
      sz * sy * cx - cz * sx,
      0,
      -sy,
      cy * sx,
      cy * cx,
      0,
      0,
      0,
      0,
      1
    };
  }
}
