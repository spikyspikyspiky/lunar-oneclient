package lunarviewer;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.platform.GLX;
import net.minecraft.client.render.platform.GlStateManager;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

/**
 * CSS opacity on a 3D model, as Lunar's web UI applies it to the models it shows (the wheel's unhovered emotes are at
 * 0.5): the model is drawn into an offscreen framebuffer, then that image is blended onto the screen at the opacity,
 * so the model fades as one picture instead of showing its own hidden faces.
 */
final class Translucent {
  private Translucent() {}

  private static final String VERTEX = "#version 120\nvoid main() { gl_Position = ftransform(); }\n";
  private static final String FRAGMENT = """
      #version 120
      uniform sampler2D Image;
      uniform vec2 Resolution;
      uniform float Opacity;
      void main() {
        vec4 c = texture2D(Image, gl_FragCoord.xy / Resolution);
        gl_FragColor = vec4(c.rgb, c.a * Opacity);
      }
      """;

  private static int program = -1, fbo = -1, color, depth, width, height;
  private static boolean broken;

  /** Runs {@code content} (which draws inside the GUI rectangle x, y, w, h) at {@code opacity}. */
  static void draw(Runnable content, float opacity, double x, double y, double w, double h) {
    if (opacity >= 1) {
      content.run();
      return;
    }
    int previous = GL11.glGetInteger(0x8CA6 /* FRAMEBUFFER_BINDING */);
    if (!ready(previous)) {
      content.run();
      return;
    }
    GLX.bindFramebuffer(GLX.GL_FRAMEBUFFER, fbo);
    GL11.glPushAttrib(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_SCISSOR_BIT);
    try {
      GL11.glDisable(GL11.GL_SCISSOR_TEST);
      GL11.glClearColor(0, 0, 0, 0);
      GL11.glClearDepth(1);
      GL11.glDepthMask(true);
      GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
    } finally {
      GL11.glPopAttrib();
    }
    try {
      content.run();
    } finally {
      GLX.bindFramebuffer(GLX.GL_FRAMEBUFFER, previous);
    }
    GL11.glPushAttrib(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT);
    try {
      GL11.glDisable(GL11.GL_DEPTH_TEST);
      GL11.glDisable(GL11.GL_ALPHA_TEST);
      GL11.glDisable(GL11.GL_CULL_FACE);
      GL11.glDepthMask(false);
      GL11.glEnable(GL11.GL_BLEND);
      GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
      GLX.useProgram(program);
      GLX.uniform1i(GLX.getUniformLocation(program, "Image"), 0);
      GL20.glUniform2f(GLX.getUniformLocation(program, "Resolution"), width, height);
      GL20.glUniform1f(GLX.getUniformLocation(program, "Opacity"), opacity);
      GlStateManager.activeTexture(GLX.GL_TEXTURE0);
      GlStateManager.bindTexture(color);
      GL11.glBegin(GL11.GL_QUADS);
      GL11.glVertex2d(x, y + h);
      GL11.glVertex2d(x + w, y + h);
      GL11.glVertex2d(x + w, y);
      GL11.glVertex2d(x, y);
      GL11.glEnd();
    } finally {
      GLX.useProgram(0);
      GlStateManager.bindTexture(0);
      GL11.glPopAttrib();
    }
  }

  private static boolean ready(int previous) {
    if (broken || !GLX.useFbo()) return false;
    Minecraft mc = Minecraft.getInstance();
    if (program < 0 && (program = link()) < 0) {
      broken = true;
      return false;
    }
    if (width != mc.width || height != mc.height) {
      width = mc.width;
      height = mc.height;
      if (fbo < 0) {
        fbo = GLX.genFramebuffers();
        color = GlStateManager.genTextures();
        depth = GlStateManager.genTextures();
      }
      texture(color, GL11.GL_RGBA8, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE);
      texture(depth, 0x81A6 /* DEPTH_COMPONENT24 */, GL11.GL_DEPTH_COMPONENT, GL11.GL_UNSIGNED_INT);
      GLX.bindFramebuffer(GLX.GL_FRAMEBUFFER, fbo);
      GLX.framebufferTexture2D(GLX.GL_FRAMEBUFFER, GLX.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, color, 0);
      GLX.framebufferTexture2D(GLX.GL_FRAMEBUFFER, GLX.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, depth, 0);
      if (GLX.checkFramebufferStatus(GLX.GL_FRAMEBUFFER) != GLX.GL_FRAMEBUFFER_COMPLETE) broken = true;
      GLX.bindFramebuffer(GLX.GL_FRAMEBUFFER, previous);
    }
    return !broken;
  }

  private static void texture(int id, int internal, int format, int type) {
    GlStateManager.bindTexture(id);
    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
    GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, internal, width, height, 0, format, type, (ByteBuffer) null);
    GlStateManager.bindTexture(0);
  }

  private static int link() {
    int vertex = compile(GL20.GL_VERTEX_SHADER, VERTEX), fragment = compile(GL20.GL_FRAGMENT_SHADER, FRAGMENT);
    if (vertex < 0 || fragment < 0) return -1;
    int id = GLX.createProgram();
    GLX.attachShader(id, vertex);
    GLX.attachShader(id, fragment);
    GLX.linkProgram(id);
    GLX.deleteShader(vertex);
    GLX.deleteShader(fragment);
    return GL20.glGetProgrami(id, GL20.GL_LINK_STATUS) == 0 ? -1 : id;
  }

  private static int compile(int type, String source) {
    int id = GLX.createShader(type);
    byte[] bytes = source.getBytes(StandardCharsets.UTF_8);
    ByteBuffer buffer = BufferUtils.createByteBuffer(bytes.length);
    buffer.put(bytes).flip();
    GLX.shaderSource(id, buffer);
    GLX.compileShader(id);
    return GL20.glGetShaderi(id, GL20.GL_COMPILE_STATUS) == 0 ? -1 : id;
  }
}
