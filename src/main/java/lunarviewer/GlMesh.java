package lunarviewer;

import java.nio.FloatBuffer;
import net.minecraft.client.render.platform.GLX;
import org.lwjgl.opengl.GL11;

/**
 * Draws interleaved {@code x,y,z,u,v,nx,ny,nz} triangles with a {@code glNormal} per vertex. Normals put through
 * Minecraft's BufferBuilder never reach the fixed-function lighting in OneClient's renderer: every face then got only
 * the 0.4 ambient, which is why GEK and legacy cosmetics drew at 40% of their texture while Lunar's are lit.
 */
final class GlMesh {
  private GlMesh() {}

  /**
   * The first {@code size} floats of {@code v}. {@code byteNormals} rounds each normal component as Lunar's GEK renderer
   * packs it ({@code v.b.c.d}): to a signed byte of {@code (int) (n * 127)}, read back as that over 127. Every vertex gets
   * its normal, even when it repeats: Apple's immediate mode was slower (frame time, not render-thread CPU) with a
   * normal per face.
   */
  static void draw(float[] v, int size, boolean byteNormals) {
    GL11.glBegin(GL11.GL_TRIANGLES);
    for (int i = 0; i < size; i += 8) {
      if (byteNormals) GL11.glNormal3f((int) (v[i + 5] * 127) / 127f, (int) (v[i + 6] * 127) / 127f, (int) (v[i + 7] * 127) / 127f);
      else GL11.glNormal3f(v[i + 5], v[i + 6], v[i + 7]);
      GL11.glTexCoord2f(v[i + 3], v[i + 4]);
      GL11.glVertex3f(v[i], v[i + 1], v[i + 2]);
    }
    GL11.glEnd();
  }

  /**
   * A mesh's vertex buffer: once a mesh has been drawn unchanged in an earlier frame, its vertices (normals rounded as
   * {@code byteNormals} rounds them) go to a buffer and draw from it, as the same triangles with the same values, until
   * it changes; on macOS that costs a fraction of replaying the immediate-mode calls, or a display list of them. A mesh
   * that changes every frame keeps drawing directly. Unlike the direct draw, the buffer draw leaves the current normal and
   * texture coordinate as they were; nothing after a cosmetic draw reads them before setting its own (vanilla's models
   * and the tesselator both do). The buffer goes when its owner (an instance's mesh buffer, a legacy mesh) is collected.
   */
  static final class Cache {
    private BufferRef buffer;
    private int seen = Integer.MIN_VALUE, seenFrame = Integer.MIN_VALUE, uploaded = Integer.MIN_VALUE, vertices;
  }

  private static final class BufferRef extends java.lang.ref.WeakReference<Cache> {
    final int id;

    BufferRef(Cache cache, int id) {
      super(cache, gone);
      this.id = id;
    }
  }

  private static final java.lang.ref.ReferenceQueue<Cache> gone = new java.lang.ref.ReferenceQueue<>();
  private static final java.util.Set<BufferRef> buffers = new java.util.HashSet<>();

  /** {@link #draw(float[], int, boolean)} through {@code cache}; {@code version} changes whenever the vertices do. */
  static void draw(Cache cache, int version, float[] v, int size, boolean byteNormals) {
    for (java.lang.ref.Reference<? extends Cache> r; (r = gone.poll()) != null; ) {
      buffers.remove(r);
      GLX.deleteBuffers(((BufferRef) r).id);
    }
    if (cache.buffer != null && cache.uploaded == version) {
      drawBuffer(cache.buffer.id, cache.vertices);
      return;
    }
    int frame = Viewer.frames();
    if (cache.seen == version && cache.seenFrame != frame) {
      if (cache.buffer == null) {
        int id = GLX.genBuffers();
        if (id != 0) buffers.add(cache.buffer = new BufferRef(cache, id));
      }
      if (cache.buffer != null) {
        upload(cache.buffer.id, v, size, byteNormals);
        cache.uploaded = version;
        cache.vertices = size / 8;
        drawBuffer(cache.buffer.id, cache.vertices);
        return;
      }
    }
    if (cache.seen != version) {
      cache.seen = version;
      cache.seenFrame = frame;
    }
    draw(v, size, byteNormals);
  }

  /** The first {@code size} floats of {@code v} into buffer {@code id}, with the normals {@link #draw} sends. */
  private static void upload(int id, float[] v, int size, boolean byteNormals) {
    java.nio.ByteBuffer bytes = org.lwjgl.BufferUtils.createByteBuffer(Math.max(4, size * 4));
    FloatBuffer data = bytes.asFloatBuffer();
    for (int i = 0; i < size; i += 8) {
      data.put(v[i]).put(v[i + 1]).put(v[i + 2]).put(v[i + 3]).put(v[i + 4]);
      if (byteNormals) data.put((int) (v[i + 5] * 127) / 127f).put((int) (v[i + 6] * 127) / 127f).put((int) (v[i + 7] * 127) / 127f);
      else data.put(v[i + 5]).put(v[i + 6]).put(v[i + 7]);
    }
    GLX.bindBuffer(GLX.GL_ARRAY_BUFFER, id);
    GLX.bufferData(GLX.GL_ARRAY_BUFFER, bytes, GLX.GL_STATIC_DRAW);
    GLX.bindBuffer(GLX.GL_ARRAY_BUFFER, 0);
  }

  private static final int STRIDE = 32;

  /** {@code vertices} triangles from buffer {@code id}; leaves no buffer bound and the arrays off. */
  private static void drawBuffer(int id, int vertices) {
    GLX.bindBuffer(GLX.GL_ARRAY_BUFFER, id);
    GLX.clientActiveTexture(GLX.GL_TEXTURE0);
    GL11.glVertexPointer(3, GL11.GL_FLOAT, STRIDE, 0);
    GL11.glTexCoordPointer(2, GL11.GL_FLOAT, STRIDE, 12);
    GL11.glNormalPointer(GL11.GL_FLOAT, STRIDE, 20);
    GL11.glEnableClientState(GL11.GL_VERTEX_ARRAY);
    GL11.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
    GL11.glEnableClientState(GL11.GL_NORMAL_ARRAY);
    GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, vertices);
    GL11.glDisableClientState(GL11.GL_VERTEX_ARRAY);
    GL11.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
    GL11.glDisableClientState(GL11.GL_NORMAL_ARRAY);
    GLX.bindBuffer(GLX.GL_ARRAY_BUFFER, 0);
  }

  /**
   * The mod was switched off ({@link Viewer#switchTo}; client thread): every buffer is deleted now, and a cache that is
   * still around uploads a new one when it next draws.
   */
  static void release() {
    for (BufferRef ref : buffers) {
      Cache cache = ref.get();
      if (cache != null) {
        cache.buffer = null;
        cache.uploaded = cache.seen = cache.seenFrame = Integer.MIN_VALUE;
      }
      ref.clear();
      GLX.deleteBuffers(ref.id);
    }
    buffers.clear();
  }

  private static final FloatBuffer MATRIX = org.lwjgl.BufferUtils.createFloatBuffer(16);

  /**
   * The front face that keeps a mesh's outward faces in front under the current projection and modelview: GL_CCW
   * unless they mirror it on screen (a negative modelview determinant, or a projection that flips one screen axis,
   * as the GUI's top-left ortho does). Lunar reverses the winding for each mirror it adds ({@code v.f.b.gL}); this
   * does the same for whatever transforms the mod's draw goes through. Mirrored bones still turn inside out, as in
   * GeckoLib.
   */
  static int frontFace() {
    MATRIX.clear();
    GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, MATRIX);
    FloatBuffer m = MATRIX;
    double det = m.get(0) * (m.get(5) * m.get(10) - m.get(6) * m.get(9)) - m.get(4) * (m.get(1) * m.get(10) - m.get(2) * m.get(9))
        + m.get(8) * (m.get(1) * m.get(6) - m.get(2) * m.get(5));
    MATRIX.clear();
    GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, MATRIX);
    return det * MATRIX.get(0) * MATRIX.get(5) >= 0 ? GL11.GL_CCW : GL11.GL_CW;
  }
}
