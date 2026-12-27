package lunarviewer;

import java.io.*;
import java.util.*;
import org.lwjgl.opengl.GL11;

/**
 * Indexed Wavefront geometry, each face as the triangle of its first three corners (as Lunar reads it); no material filenames or external paths are
 * followed.
 */
final class ObjMesh {
  final float[] vertices;
  /** The drawn corners' bounds in model units (blocks): min x, y, z, then max x, y, z; Lunar's {@code util.j.a.pT}. */
  final float[] bounds;

  ObjMesh(float[] vertices) {
    this.vertices = vertices;
    bounds = bounds(vertices);
  }

  /** The bounds of every 8-float vertex's position; an empty array's are all 0. */
  static float[] bounds(float[] vertices) {
    if (vertices.length == 0) return new float[6];
    float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
    for (int i = 0; i < vertices.length; i += 8)
      for (int axis = 0; axis < 3; axis++) {
        b[axis] = Math.min(b[axis], vertices[i + axis]);
        b[axis + 3] = Math.max(b[axis + 3], vertices[i + axis]);
      }
    return b;
  }

  /**
   * Reads an OBJ as Lunar does (its BOBJ loader, {@code r.a.a.f.a.b.h.g}, then {@code h.b}): each face is the triangle
   * of its first three corners (a quad draws half), faces belong to the {@code o} object above them, and objects are
   * kept by name, so a later object with the same name replaces an earlier one; they draw in Lunar's {@code HashMap}
   * order. A corner without a normal has none (0, 0, 0).
   */
  static ObjMesh read(Reader input) throws IOException {
    List<float[]> positions = new ArrayList<>(), uvs = new ArrayList<>(), normals = new ArrayList<>();
    Map<String, List<float[]>> objects = new HashMap<>();
    List<float[]> current = null;
    int total = 0;
    try (BufferedReader reader = new BufferedReader(input)) {
      String line;
      int count = 0;
      while ((line = reader.readLine()) != null) {
        if (++count > 300000 || line.length() > 65536) throw new IOException("Oversized OBJ");
        int comment = line.indexOf('#');
        if (comment >= 0) line = line.substring(0, comment);
        String[] p = line.trim().split("\\s+");
        if (p.length == 0 || p[0].isEmpty()) continue;
        try {
          switch (p[0]) {
            case "o":
              if (p.length < 2) throw new IOException("Unnamed OBJ object");
              current = new ArrayList<>();
              objects.put(p[1], current);
              break;
            case "v":
              positions.add(vector(p, 3));
              break;
            case "vt":
              uvs.add(vector(p, 2));
              break;
            case "vn":
              normals.add(vector(p, 3));
              break;
            case "f":
              if (p.length < 4) throw new IOException("Invalid OBJ polygon");
              if (current == null) throw new IOException("OBJ face outside an object");
              for (int i = 1; i <= 3; i++) {
                String[] ref = p[i].split("/", -1);
                float[] pos = positions.get(index(ref[0], positions.size()));
                float[] uv = ref.length > 1 && !ref[1].isEmpty() ? uvs.get(index(ref[1], uvs.size())) : new float[2];
                float[] normal = ref.length > 2 && !ref[2].isEmpty() ? normals.get(index(ref[2], normals.size())) : new float[3];
                float length = (float) Math.sqrt(normal[0] * normal[0] + normal[1] * normal[1] + normal[2] * normal[2]);
                if (length == 0) length = 1;
                current.add(new float[] {pos[0], pos[1], pos[2], uv[0], 1 - uv[1], normal[0] / length, normal[1] / length, normal[2] / length});
              }
              if ((total += 3) > 300000) throw new IOException("Oversized OBJ mesh");
              break;
            default:
              break;
          }
        } catch (NumberFormatException | IndexOutOfBoundsException e) {
          throw new IOException("Invalid OBJ coordinate or index");
        }
      }
    }
    List<float[]> triangles = new ArrayList<>();
    for (List<float[]> object : objects.values()) triangles.addAll(object);
    if (triangles.isEmpty()) throw new IOException("OBJ contains no faces");
    float[] vertices = new float[triangles.size() * 8];
    int offset = 0;
    for (float[] v : triangles) {
      System.arraycopy(v, 0, vertices, offset, 8);
      offset += 8;
    }
    return new ObjMesh(vertices);
  }

  private static int index(String value, int length) throws IOException {
    int index = Integer.parseInt(value);
    int result = index < 0 ? length + index : index - 1;
    if (index == 0 || result < 0 || result >= length)
      throw new IOException("OBJ index out of bounds");
    return result;
  }

  private static float[] vector(String[] p, int length) throws IOException {
    if (p.length <= length) throw new IOException("Missing OBJ coordinate");
    float[] v = new float[length];
    for (int i = 0; i < length; i++) {
      v[i] = Float.parseFloat(p[i + 1]);
      if (!Float.isFinite(v[i]) || Math.abs(v[i]) > 1e6)
        throw new IOException("Invalid OBJ coordinate");
    }
    return v;
  }

  private final GlMesh.Cache gl = new GlMesh.Cache();

  void render() {
    GlMesh.draw(gl, 0, vertices, vertices.length, false);
  }
}
