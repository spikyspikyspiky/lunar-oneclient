package lunarviewer;

import java.nio.ByteBuffer;
import java.util.List;
import net.minecraft.client.render.model.Box;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.model.Polygon;
import net.minecraft.client.render.model.Vertex;
import net.minecraft.client.render.platform.GLX;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/**
 * A vanilla model part drawn from one vertex buffer in one call. Vanilla compiles a part into a display list of one
 * draw per face ({@code Polygon.compile}, each ending in its own {@code Tesselator.end}); on macOS replaying that list
 * costs several times a buffer draw. The buffer holds the bytes those draws send (ENTITY format: position, UV, byte
 * normal, padding), face after face, and draws them as the same quads in the same order, with the same arrays vanilla's
 * uploader points at them. For a part without rotation, offset or children (the static cloak's), whose
 * {@code render} only replays the list.
 */
final class ModelBuffer {
  private static final int STRIDE = 24;
  private final int vbo, vertices;

  private ModelBuffer(int vbo, int vertices) {
    this.vbo = vbo;
    this.vertices = vertices;
  }

  /** {@code part}'s boxes at {@code scale}, uploaded (render thread). */
  static ModelBuffer of(ModelPart part, float scale) {
    ByteBuffer data = bytes(faces(part), scale);
    int id = GLX.genBuffers();
    GLX.bindBuffer(GLX.GL_ARRAY_BUFFER, id);
    GLX.bufferData(GLX.GL_ARRAY_BUFFER, data, GLX.GL_STATIC_DRAW);
    GLX.bindBuffer(GLX.GL_ARRAY_BUFFER, 0);
    return new ModelBuffer(id, data.remaining() / STRIDE);
  }

  private static Polygon[] faces(ModelPart part) {
    List<Polygon> faces = new java.util.ArrayList<>();
    for (Box box : part.boxes) faces.addAll(List.of(((lunarviewer.mixin.BoxAccessor) box).lunarviewer$faces()));
    return faces.toArray(new Polygon[0]);
  }

  /**
   * The bytes {@code Polygon.compile} writes for each face in turn, the same calls on the same values: the face normal
   * from its first three corners (negated for a flipped face), then each corner times {@code scale}, its UV and that
   * normal. {@code flipped} is null to read each face's own flag.
   */
  static ByteBuffer bytes(Polygon[] faces, float scale, boolean[] flipped) {
    BufferBuilder b = new BufferBuilder(faces.length * 4 * STRIDE / 4);
    b.begin(GL11.GL_QUADS, DefaultVertexFormat.ENTITY);
    for (int f = 0; f < faces.length; f++) {
      Vertex[] v = faces[f].vertices;
      Vec3d u = v[1].pos.subtractFrom(v[0].pos), w = v[1].pos.subtractFrom(v[2].pos), n = w.cross(u).normalize();
      float nx = (float) n.x, ny = (float) n.y, nz = (float) n.z;
      boolean flip = flipped != null ? flipped[f] : ((lunarviewer.mixin.PolygonAccessor) faces[f]).lunarviewer$flipNormal();
      if (flip) {
        nx = -nx;
        ny = -ny;
        nz = -nz;
      }
      for (int i = 0; i < 4; i++)
        b.vertex(v[i].pos.x * (double) scale, v[i].pos.y * (double) scale, v[i].pos.z * (double) scale)
            .texture(v[i].u, v[i].v).normal(nx, ny, nz).nextVertex();
    }
    b.end();
    ByteBuffer out = BufferUtils.createByteBuffer(b.getVertexCount() * STRIDE);
    out.put(b.getBuffer()).flip();
    return out;
  }

  private static ByteBuffer bytes(Polygon[] faces, float scale) {
    return bytes(faces, scale, null);
  }

  /** Draws the part in the current state and matrix; leaves no buffer bound and the arrays off, as vanilla's uploader. */
  void draw() {
    GLX.bindBuffer(GLX.GL_ARRAY_BUFFER, vbo);
    GL11.glVertexPointer(3, GL11.GL_FLOAT, STRIDE, 0);
    GL11.glEnableClientState(GL11.GL_VERTEX_ARRAY);
    GLX.clientActiveTexture(GLX.GL_TEXTURE0);
    GL11.glTexCoordPointer(2, GL11.GL_FLOAT, STRIDE, 12);
    GL11.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
    GL11.glNormalPointer(GL11.GL_BYTE, STRIDE, 20);
    GL11.glEnableClientState(GL11.GL_NORMAL_ARRAY);
    GL11.glDrawArrays(GL11.GL_QUADS, 0, vertices);
    GL11.glDisableClientState(GL11.GL_VERTEX_ARRAY);
    GL11.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
    GL11.glDisableClientState(GL11.GL_NORMAL_ARRAY);
    GLX.bindBuffer(GLX.GL_ARRAY_BUFFER, 0);
  }

  /** Deletes the buffer (the mod was switched off; render thread). */
  void delete() {
    GLX.deleteBuffers(vbo);
  }
}
