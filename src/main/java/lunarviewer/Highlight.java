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
 * Lunar's cosmetic highlight in the Locker's loadout preview (its {@code cosmetic_highlight} post shader): the
 * cosmetic is drawn depth-only into one framebuffer and the whole preview into another, then a full-screen pass
 * draws a one-pixel edge at 0.75 alpha where the cosmetic is in front, and a soft glow (up to 0.25) around its
 * silhouette, added onto the screen. Lunar draws it white for the hovered cosmetic, and for the selected one green
 * when equipped (white when not), red or green while the Unequip or Equip button is hovered.
 */
final class Highlight {
  private Highlight() {}

  private static final String VERTEX = "#version 120\nvoid main() { gl_Position = ftransform(); }\n";
  // Lunar's shader with normal-Z depth; the cosmetic's depth texture is 1.0 where it isn't.
  private static final String FRAGMENT = """
      #version 120
      uniform sampler2D CosmeticDepth;
      uniform sampler2D SceneDepth;
      uniform vec3 HighlightColor;
      uniform vec2 Resolution;
      void main() {
        vec2 px = 1.0 / Resolution;
        vec2 uv = gl_FragCoord.xy * px;
        float c = texture2D(CosmeticDepth, uv).r;
        if (c < 1.0) {
          for (int i = -1; i <= 1; i++)
            for (int j = -1; j <= 1; j++)
              if (texture2D(CosmeticDepth, uv + px * vec2(i, j)).r == 1.0) {
                if (c <= texture2D(SceneDepth, uv).r + 0.000001) { gl_FragColor = vec4(HighlightColor, 0.75); return; }
                discard;
              }
          discard;
        }
        float n = 0.0;
        for (int i = -4; i <= 4; i++)
          for (int j = -4; j <= 4; j++)
            if (texture2D(CosmeticDepth, uv + vec2(i, j) * px).r < 1.0) n += 1.0;
        gl_FragColor = vec4(HighlightColor, n / 16.0 * 0.05);
      }
      """;

  static final int WHITE = 0xffffff;

  /** The selected cosmetic's colour: Lunar's green when equipped, red/green while Unequip/Equip is hovered. */
  static int selectedColor(boolean equipped, boolean buttonHovered) {
    if (buttonHovered) return equipped ? 0xff1111 : 0x11ff22;
    return equipped ? 0x11ff11 : WHITE;
  }

  private static int program = -1, width, height;
  private static boolean broken;
  private static final Target scene = new Target(), cosmetic = new Target();

  private static final class Target {
    int fbo = -1, color, depth;

    void create(int w, int h) {
      if (fbo < 0) {
        fbo = GLX.genFramebuffers();
        color = GlStateManager.genTextures();
        depth = GlStateManager.genTextures();
      }
      GlStateManager.bindTexture(color);
      parameters();
      GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
      GlStateManager.bindTexture(depth);
      parameters();
      GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, 0x81A6 /* DEPTH_COMPONENT24 */, w, h, 0, GL11.GL_DEPTH_COMPONENT,
          GL11.GL_UNSIGNED_INT, (ByteBuffer) null);
      GlStateManager.bindTexture(0);
      GLX.bindFramebuffer(GLX.GL_FRAMEBUFFER, fbo);
      GLX.framebufferTexture2D(GLX.GL_FRAMEBUFFER, GLX.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, color, 0);
      GLX.framebufferTexture2D(GLX.GL_FRAMEBUFFER, GLX.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, depth, 0);
      if (GLX.checkFramebufferStatus(GLX.GL_FRAMEBUFFER) != GLX.GL_FRAMEBUFFER_COMPLETE) broken = true;
    }

    private static void parameters() {
      GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
      GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
      GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, 0x812F /* CLAMP_TO_EDGE */);
      GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, 0x812F);
    }

    /** Draws {@code depthOnly} into this target's depth, cleared first, then rebinds {@code previous}. */
    void render(Runnable depthOnly, int previous) {
      GLX.bindFramebuffer(GLX.GL_FRAMEBUFFER, fbo);
      GL11.glPushAttrib(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_SCISSOR_BIT);
      try {
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL11.glDepthMask(true);
        GL11.glClearDepth(1);
        GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
        GL11.glColorMask(false, false, false, false);
        depthOnly.run();
      } finally {
        GL11.glPopAttrib();
        GLX.bindFramebuffer(GLX.GL_FRAMEBUFFER, previous);
      }
    }
  }

  private static boolean ready(int previous) {
    if (broken || !GLX.useFbo()) return false;
    Minecraft mc = Minecraft.getInstance();
    if (program < 0) {
      program = link();
      if (program < 0) {
        broken = true;
        return false;
      }
    }
    if (width != mc.width || height != mc.height) {
      width = mc.width;
      height = mc.height;
      scene.create(width, height);
      cosmetic.create(width, height);
      GLX.bindFramebuffer(GLX.GL_FRAMEBUFFER, previous);
    }
    return !broken;
  }

  /**
   * Draws the highlight of the cosmetic that {@code cosmeticOnly} draws (depth-only, without the body), against
   * {@code wholeScene} (the full preview), over the GUI rectangle (x, y, w, h). Call it after the preview itself,
   * with the preview's scissor still set.
   */
  static void draw(Runnable wholeScene, Runnable cosmeticOnly, int color, double x, double y, double w, double h) {
    // Whichever framebuffer the GUI draws into (the game's, or another mod's); read once per highlighted frame.
    int previous = GL11.glGetInteger(0x8CA6 /* FRAMEBUFFER_BINDING */);
    if (!ready(previous)) return;
    scene.render(wholeScene, previous);
    cosmetic.render(cosmeticOnly, previous);
    GL11.glPushAttrib(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT);
    try {
      GL11.glDisable(GL11.GL_DEPTH_TEST);
      GL11.glDisable(GL11.GL_ALPHA_TEST);
      GL11.glDisable(GL11.GL_CULL_FACE);
      GL11.glDepthMask(false);
      GL11.glEnable(GL11.GL_BLEND);
      GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
      GLX.useProgram(program);
      GLX.uniform1i(GLX.getUniformLocation(program, "CosmeticDepth"), 0);
      GLX.uniform1i(GLX.getUniformLocation(program, "SceneDepth"), 1);
      GL20.glUniform3f(GLX.getUniformLocation(program, "HighlightColor"),
          (color >> 16 & 255) / 255f, (color >> 8 & 255) / 255f, (color & 255) / 255f);
      GL20.glUniform2f(GLX.getUniformLocation(program, "Resolution"), width, height);
      GlStateManager.activeTexture(GLX.GL_TEXTURE1);
      GlStateManager.bindTexture(scene.depth);
      GlStateManager.activeTexture(GLX.GL_TEXTURE0);
      GlStateManager.bindTexture(cosmetic.depth);
      GL11.glBegin(GL11.GL_QUADS);
      GL11.glVertex2d(x, y + h);
      GL11.glVertex2d(x + w, y + h);
      GL11.glVertex2d(x + w, y);
      GL11.glVertex2d(x, y);
      GL11.glEnd();
    } finally {
      GLX.useProgram(0);
      GlStateManager.activeTexture(GLX.GL_TEXTURE1);
      GlStateManager.bindTexture(0);
      GlStateManager.activeTexture(GLX.GL_TEXTURE0);
      GlStateManager.bindTexture(0);
      GL11.glPopAttrib();
    }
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
    if (GL20.glGetProgrami(id, GL20.GL_LINK_STATUS) == 0) {
      Viewer.LOG.warn("Cosmetic highlight shader didn't link: {}", GL20.glGetProgramInfoLog(id, 4096));
      return -1;
    }
    return id;
  }

  private static int compile(int type, String source) {
    int id = GLX.createShader(type);
    byte[] bytes = source.getBytes(StandardCharsets.UTF_8);
    ByteBuffer buffer = BufferUtils.createByteBuffer(bytes.length);
    buffer.put(bytes).flip();
    GLX.shaderSource(id, buffer);
    GLX.compileShader(id);
    if (GL20.glGetShaderi(id, GL20.GL_COMPILE_STATUS) == 0) {
      Viewer.LOG.warn("Cosmetic highlight shader didn't compile: {}", GL20.glGetShaderInfoLog(id, 4096));
      return -1;
    }
    return id;
  }
}
