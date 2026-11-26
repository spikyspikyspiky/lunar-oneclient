package lunarviewer;

import java.io.*;
import java.util.*;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.lwjgl.opengl.GL11;

/**
 * Indexed Wavefront geometry expanded to triangles; no material filenames or external paths are
 * followed.
 */
final class ObjMesh {
  final float[] vertices;

  ObjMesh(float[] vertices) {
    this.vertices = vertices;
  }

  static ObjMesh read(Reader input) throws IOException {
    List<float[]> positions = new ArrayList<>(),
        uvs = new ArrayList<>(),
        normals = new ArrayList<>(),
        triangles = new ArrayList<>();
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
              if (p.length < 4 || p.length > 258) throw new IOException("Invalid OBJ polygon");
              float[][] face = new float[p.length - 1][];
              for (int i = 1; i < p.length; i++) {
                String[] ref = p[i].split("/", -1);
                float[] pos = positions.get(index(ref[0], positions.size()));
                float[] uv =
                    ref.length > 1 && !ref[1].isEmpty()
                        ? uvs.get(index(ref[1], uvs.size()))
                        : new float[2];
                float[] normal =
                    ref.length > 2 && !ref[2].isEmpty()
                        ? normals.get(index(ref[2], normals.size()))
                        : new float[3];
                face[i - 1] =
                    new float[] {
                      pos[0], pos[1], pos[2], uv[0], 1 - uv[1], normal[0], normal[1], normal[2]
                    };
              }
              for (int i = 1; i < face.length - 1; i++) {
                float[][] tri = {face[0].clone(), face[i].clone(), face[i + 1].clone()};
                float ax = tri[1][0] - tri[0][0],
                    ay = tri[1][1] - tri[0][1],
                    az = tri[1][2] - tri[0][2];
                float bx = tri[2][0] - tri[0][0],
                    by = tri[2][1] - tri[0][1],
                    bz = tri[2][2] - tri[0][2];
                for (float[] v : tri) {
                  if (v[5] == 0 && v[6] == 0 && v[7] == 0) {
                    v[5] = ay * bz - az * by;
                    v[6] = az * bx - ax * bz;
                    v[7] = ax * by - ay * bx;
                  }
                  float length = (float) Math.sqrt(v[5] * v[5] + v[6] * v[6] + v[7] * v[7]);
                  if (length > 0) {
                    v[5] /= length;
                    v[6] /= length;
                    v[7] /= length;
                  }
                  triangles.add(v);
                }
                if (triangles.size() > 300000) throw new IOException("Oversized OBJ mesh");
              }
              break;
            default:
              break;
          }
        } catch (NumberFormatException | IndexOutOfBoundsException e) {
          throw new IOException("Invalid OBJ coordinate or index");
        }
      }
    }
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

  void render() {
    Tessellator tessellator = Tessellator.getInstance();
    WorldRenderer buffer = tessellator.getWorldRenderer();
    buffer.begin(GL11.GL_TRIANGLES, DefaultVertexFormats.POSITION_TEX_NORMAL);
    for (int i = 0; i < vertices.length; i += 8)
      buffer
          .pos(vertices[i], vertices[i + 1], vertices[i + 2])
          .tex(vertices[i + 3], vertices[i + 4])
          .normal(vertices[i + 5], vertices[i + 6], vertices[i + 7])
          .endVertex();
    tessellator.draw();
  }
}
