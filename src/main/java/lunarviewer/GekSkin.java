package lunarviewer;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.render.platform.GLX;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/**
 * GEK meshes skinned on the GPU. Each model's faces go to a vertex buffer once ({@link GekModel#skin}); a draw sends
 * only its bones' matrices to a GLSL 1.20 vertex shader, which does per vertex what {@code GekModel.cube} does on the
 * CPU (position, normal matrix, the flat-cube fix, Lunar's byte normals) and then the fixed-function vertex stage the
 * CPU draw goes through (modelview and projection, the two Minecraft lights with colour material, the texture
 * matrices, fog distance). There is no fragment shader: texturing, the lightmap, fog and blending stay fixed-function.
 * Same faces, same order, same state; positions differ from the CPU draw by float rounding only.
 *
 * <p>The CPU draw ({@link GlMesh}) is used instead when shaders don't work here, when another program is bound (a
 * shader pack draws entities through its own), when a model fails to build its buffer, with the GPU Skinning switch
 * off ({@link LunarConfig#gpuSkinning}), or with {@code -Dlunarviewer.cpuSkinning=true}.
 */
final class GekSkin {
  private GekSkin() {}

  /** Vec4 uniforms a bone takes (see {@link GekModel#skinUniforms}). */
  private static final int VEC4S = 6, BONE_FLOATS = VEC4S * 4;

  private static final String SHADER = """
      #version 120
      uniform vec4 bones[BONES * 6];
      uniform int base;
      // x: lighting, y: light 0, z: light 1, w: colour material (ambient and diffuse, as Minecraft sets it).
      uniform vec4 lights;

      // A light's ambient and diffuse terms (Minecraft's lights have no specular, attenuation or spot).
      vec3 light(int i, vec3 n, vec3 eye, vec4 ambient, vec4 diffuse) {
        vec4 p = gl_LightSource[i].position;
        vec3 l = normalize(p.xyz - eye * p.w);
        return (gl_LightSource[i].ambient * ambient + gl_LightSource[i].diffuse * diffuse * max(dot(n, l), 0.0)).rgb;
      }

      void main() {
        int b = (int(gl_Vertex.w + 0.5) - base) * 6;
        vec4 p = vec4(gl_Vertex.xyz, 1.0);
        vec4 pos = vec4(dot(bones[b], p), dot(bones[b + 1], p), dot(bones[b + 2], p), 1.0);

        // GekModel.cube's normal: the face direction under the bone's normal matrix, or raw when that is singular.
        float code = gl_MultiTexCoord0.z;
        float flags = floor((code + 0.5) / 27.0), dir = code - 27.0 * flags;
        vec3 n;
        if (bones[b + 3].w != 0.0) {
          float dz = floor((dir + 0.5) / 9.0), rest = dir - 9.0 * dz, dy = floor((rest + 0.5) / 3.0);
          n = vec3(rest - 3.0 * dy, dy, dz) - 1.0;
        } else {
          n = vec3(dot(bones[b + 3].xyz, gl_Normal), dot(bones[b + 4].xyz, gl_Normal), dot(bones[b + 5].xyz, gl_Normal));
        }
        float len = length(n);
        if (len < 1e-12) len = 1.0;
        float flatZ = floor((flags + 0.5) / 4.0), flatY = floor((flags - 4.0 * flatZ + 0.5) / 2.0),
            flatX = flags - 4.0 * flatZ - 2.0 * flatY;
        // GekModel.fixInvertedFlatCube.
        if (n.x / len > 0.0 && flatY + flatZ > 0.0) n.x = -n.x;
        if (n.y / len < 0.0 && flatX + flatZ > 0.0) n.y = -n.y;
        if (n.z / len < 0.0 && flatX + flatY > 0.0) n.z = -n.z;
        n /= len;
        // Lunar's byte normals (GlMesh.draw): (int) (n * 127) / 127.
        n = sign(n) * floor(abs(n) * 127.0) / 127.0;

        // The fixed-function vertex stage, with GL_NORMALIZE on (Placement.gekState).
        vec4 eye = gl_ModelViewMatrix * pos;
        gl_Position = gl_ProjectionMatrix * eye;
        vec3 en = gl_NormalMatrix * n;
        float el = length(en);
        if (el > 0.0) en /= el;
        vec4 color = gl_Color;
        if (lights.x != 0.0) {
          vec4 ambient = lights.w != 0.0 ? gl_Color : gl_FrontMaterial.ambient,
              diffuse = lights.w != 0.0 ? gl_Color : gl_FrontMaterial.diffuse;
          vec3 c = gl_FrontMaterial.emission.rgb + (gl_LightModel.ambient * ambient).rgb;
          if (lights.y != 0.0) c += light(0, en, eye.xyz, ambient, diffuse);
          if (lights.z != 0.0) c += light(1, en, eye.xyz, ambient, diffuse);
          color = vec4(c, diffuse.a);
        }
        color = clamp(color, 0.0, 1.0);
        gl_FrontColor = color;
        gl_BackColor = color;
        gl_TexCoord[0] = gl_TextureMatrix[0] * vec4(gl_MultiTexCoord0.xy, 0.0, 1.0);
        gl_TexCoord[1] = gl_TextureMatrix[1] * gl_MultiTexCoord1;
        gl_FogFragCoord = abs(eye.z);
      }
      """;

  /** -1 until first tried, 0 when shaders don't work here, else the program. */
  private static int program = -1;
  private static int bonesAt, baseAt, lightsAt, chunk;
  private static FloatBuffer uniformBuffer;
  private static final FloatBuffer LIGHTS = BufferUtils.createFloatBuffer(4);
  private static int forcedFrame = Integer.MIN_VALUE;
  private static boolean forced;

  /**
   * Inside a group ({@link #begin} to {@link #end}: one player's cosmetics) the program check is made once. Nothing stays
   * bound between draws: placing the next cosmetic can flush another mod's batched model draw (Argentum's, from a
   * model part's transform), which must find no program, buffer or arrays of ours.
   */
  private static boolean grouped, groupUsable;

  static void begin() {
    groupUsable = usableNow();
    grouped = true;
  }

  static void end() {
    grouped = false;
  }

  /** Whether this draw can be skinned on the GPU (see the class comment). Render thread only. */
  static boolean usable() {
    return grouped ? groupUsable : usableNow();
  }

  private static boolean usableNow() {
    if (program == 0) return false;
    int frame = Viewer.frames();
    if (frame != forcedFrame) {
      forcedFrame = frame;
      forced = !LunarConfig.gpuSkinning || Boolean.getBoolean("lunarviewer.cpuSkinning");
    }
    if (forced || GlGuard.programBound()) return false;
    if (program < 0) program = link();
    return program > 0;
  }

  private static final int GL_MAX_VERTEX_UNIFORM_COMPONENTS = 0x8B4A;

  /** Compiles and links the shader; 0 (logged once) when that fails. */
  private static int link() {
    try {
      // Bones per draw: what the vertex uniforms hold, less room for the built-in state, at most 128.
      int components = GL11.glGetInteger(GL_MAX_VERTEX_UNIFORM_COMPONENTS);
      chunk = Math.min(128, (components / 4 - 64) / VEC4S);
      if (chunk < 8) throw new IllegalStateException("only " + components + " vertex uniform components");
      int shader = GLX.createShader(GLX.GL_VERTEX_SHADER);
      byte[] source = SHADER.replace("BONES", Integer.toString(chunk)).getBytes(java.nio.charset.StandardCharsets.US_ASCII);
      GLX.shaderSource(shader, (ByteBuffer) BufferUtils.createByteBuffer(source.length).put(source).flip());
      GLX.compileShader(shader);
      if (GLX.getShader(shader, GLX.GL_COMPILE_STATUS) == 0) throw new IllegalStateException(GLX.getShaderInfoLog(shader, 4096));
      int id = GLX.createProgram();
      GLX.attachShader(id, shader);
      GLX.linkProgram(id);
      GLX.deleteShader(shader);
      if (GLX.getProgram(id, GLX.GL_LINK_STATUS) == 0) throw new IllegalStateException(GLX.getProgramInfoLog(id, 4096));
      bonesAt = GLX.getUniformLocation(id, "bones");
      baseAt = GLX.getUniformLocation(id, "base");
      lightsAt = GLX.getUniformLocation(id, "lights");
      uniformBuffer = BufferUtils.createFloatBuffer(chunk * BONE_FLOATS);
      Viewer.LOG.info("GEK cosmetics skin on the GPU ({} bones a draw)", chunk);
      return id;
    } catch (RuntimeException | LinkageError failure) {
      Viewer.LOG.warn("GEK cosmetics skin on the CPU: " + failure.getMessage());
      return 0;
    }
  }

  /** A model's vertex buffer, deleted once the model is collected. */
  private static final class Vbo extends WeakReference<GekModel> {
    final int id;
    final int[] first;

    Vbo(GekModel model, int id, int[] first) {
      super(model, gone);
      this.id = id;
      this.first = first;
    }
  }

  private static final ReferenceQueue<GekModel> gone = new ReferenceQueue<>();
  private static final Set<Vbo> buffers = new HashSet<>();
  private static final java.util.Map<GekModel, Vbo> byModel = new java.util.WeakHashMap<>();
  /** Models whose geometry failed to build (they draw on the CPU, and fail there if that bone shows). */
  private static final Set<GekModel> failed = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

  private static Vbo vbo(GekModel model) {
    for (java.lang.ref.Reference<? extends GekModel> r; (r = gone.poll()) != null; ) {
      buffers.remove(r);
      GLX.deleteBuffers(((Vbo) r).id);
    }
    Vbo vbo = byModel.get(model);
    if (vbo != null || failed.contains(model)) return vbo;
    GekModel.Skin skin;
    try {
      skin = model.skin();
    } catch (RuntimeException failure) {
      failed.add(model);
      return null;
    }
    ByteBuffer data = BufferUtils.createByteBuffer(Math.max(4, skin.vertices().length * 4));
    data.asFloatBuffer().put(skin.vertices());
    int id = GLX.genBuffers();
    GLX.bindBuffer(GLX.GL_ARRAY_BUFFER, id);
    GLX.bufferData(GLX.GL_ARRAY_BUFFER, data, GLX.GL_STATIC_DRAW);
    GLX.bindBuffer(GLX.GL_ARRAY_BUFFER, 0);
    vbo = new Vbo(model, id, skin.first());
    buffers.add(vbo);
    byModel.put(model, vbo);
    return vbo;
  }

  /**
   * The mod was switched off ({@link Viewer#switchTo}; client thread): every vertex buffer and the program are deleted;
   * the next GPU draw links the program again.
   */
  /** Whether GEK cosmetics skin on the GPU, and if not why, for {@link Diagnostics}. */
  static String status() {
    if (forced) return "off (GPU Skinning switch or -Dlunarviewer.cpuSkinning)";
    if (program < 0) return "not tried yet (no GEK cosmetic drawn)";
    return program == 0 ? "off (the shader failed; see the log)" : "on";
  }

  static void release() {
    for (Vbo vbo : buffers) {
      vbo.clear(); // never enqueued now, so its id isn't deleted twice
      GLX.deleteBuffers(vbo.id);
    }
    buffers.clear();
    byModel.clear();
    failed.clear();
    if (program > 0) GLX.deleteProgram(program);
    program = -1;
  }

  /**
   * Draws {@code posed}'s last pose (see {@link GekModel#pose}) in the current GL state, as {@link GlMesh#draw} would
   * draw its vertices, once per texture: {@code binds[0]} is already bound, the others are bound between passes. False,
   * having drawn nothing, when this model can't be skinned here: draw it on the CPU.
   */
  static boolean draw(GekModel.Buffer posed, Runnable[] binds) {
    GekModel model = GekModel.model(posed);
    Vbo vbo = model == null ? null : vbo(model);
    if (vbo == null) return false;
    int[] first = vbo.first;
    int bones = first.length - 1;
    // Every drawn bone's uniforms first: one the shader can't draw sends the whole mesh to the CPU.
    boolean any = false;
    for (int i = 0; i < bones; i++)
      if (GekModel.drawn(posed, i) && first[i] < first[i + 1]) {
        if (!GekModel.skinUniforms(posed, i)) return false;
        any = true;
      }
    if (!any) return true;
    bind(vbo);
    try {
      // One chunk (the usual case) uploads its bones once for every pass.
      boolean once = bones <= chunk;
      if (once) upload(posed, first, 0, bones);
      for (int pass = 0; pass < binds.length; pass++) {
        if (pass > 0) binds[pass].run();
        for (int from = 0; from < bones; from += chunk) {
          int to = Math.min(bones, from + chunk);
          if (!once && !upload(posed, first, from, to)) continue;
          // One draw per run of drawn bones (a bone without faces doesn't break a run).
          int start = -1, end = -1;
          for (int i = from; i < to; i++) {
            if (first[i] == first[i + 1]) continue;
            if (GekModel.drawn(posed, i)) {
              if (start < 0) start = first[i];
              end = first[i + 1];
            } else if (start >= 0) {
              GL11.glDrawArrays(GL11.GL_TRIANGLES, start, end - start);
              start = -1;
            }
          }
          if (start >= 0) GL11.glDrawArrays(GL11.GL_TRIANGLES, start, end - start);
        }
      }
    } finally {
      unbind();
    }
    return true;
  }

  /** Bones [from, to)'s uniforms into the program, from their first to their last drawn one; false when none draws. */
  private static boolean upload(GekModel.Buffer posed, int[] first, int from, int to) {
    int lo = -1, hi = -1;
    for (int i = from; i < to; i++)
      if (GekModel.drawn(posed, i) && first[i] < first[i + 1]) {
        if (lo < 0) lo = i;
        hi = i;
      }
    if (lo < 0) return false;
    uniformBuffer.clear();
    uniformBuffer.put(posed.skin, from * BONE_FLOATS, (hi + 1 - from) * BONE_FLOATS).flip();
    GLX.uniform4(bonesAt, uniformBuffer);
    GLX.uniform1i(baseAt, from);
    return true;
  }

  private static final int STRIDE = GekModel.Skin.FLOATS * 4;

  /** The program with the current lights, {@code vbo} and its client arrays. */
  private static void bind(Vbo vbo) {
    LIGHTS.clear();
    LIGHTS.put(GlCache.enabled(GL11.GL_LIGHTING) ? 1 : 0).put(GlCache.enabled(GL11.GL_LIGHT0) ? 1 : 0)
        .put(GlCache.enabled(GL11.GL_LIGHT1) ? 1 : 0).put(GlCache.enabled(GL11.GL_COLOR_MATERIAL) ? 1 : 0).flip();
    GLX.useProgram(program);
    GLX.uniform4(lightsAt, LIGHTS);
    GLX.bindBuffer(GLX.GL_ARRAY_BUFFER, vbo.id);
    GLX.clientActiveTexture(GLX.GL_TEXTURE0);
    GL11.glVertexPointer(4, GL11.GL_FLOAT, STRIDE, 0);
    GL11.glTexCoordPointer(3, GL11.GL_FLOAT, STRIDE, 16);
    GL11.glNormalPointer(GL11.GL_FLOAT, STRIDE, 28);
    GL11.glEnableClientState(GL11.GL_VERTEX_ARRAY);
    GL11.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
    GL11.glEnableClientState(GL11.GL_NORMAL_ARRAY);
  }

  /**
   * Back to the state the CPU draw leaves: no program, no buffer, arrays off. The CPU draw's last {@code glNormal} and
   * {@code glTexCoord} stay current after it; nothing after a GEK draw reads them before setting its own (vanilla's
   * models and the tesselator both do).
   */
  private static void unbind() {
    GL11.glDisableClientState(GL11.GL_VERTEX_ARRAY);
    GL11.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
    GL11.glDisableClientState(GL11.GL_NORMAL_ARRAY);
    GLX.bindBuffer(GLX.GL_ARRAY_BUFFER, 0);
    GLX.useProgram(0);
  }
}
