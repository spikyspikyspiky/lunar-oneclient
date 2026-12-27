package lunarviewer;

import net.minecraft.client.render.platform.GlStateManager;
import org.lwjgl.opengl.GL11;

/**
 * State a draw sets and puts back, as an attribute push and pop would, but touching only what differs: a pop marks
 * every state of its groups as changed, which the driver then revalidates at the next draw. What a state was comes
 * from GlStateManager's cache ({@link GlCache}) and the guard ({@link GlGuard#frontFace}, {@link GlGuard#normalize}),
 * never from a glGet of its own, and changes go through GlStateManager so its cache stays in step (except GL_NORMALIZE
 * where another mod left GL and the cache apart). One per draw (render thread); {@link #restore} undoes
 * the changes in reverse order. Whatever the draw changes itself isn't put back.
 */
final class GlChanges {
  /**
   * Each change: what it was ({@code kind} 0 enable, 1 blend function, 2 alpha function, 3 shade model, 4 front face, 5
   * a raw enable behind GlStateManager's cache) and
   * the old values.
   */
  private final int[] kind = new int[16], a = new int[16], b = new int[16], c = new int[16], d = new int[16];
  private final float[] ref = new float[16];
  private int n;

  /** {@code cap} on or off. */
  GlChanges enable(int cap, boolean on) {
    if (cap == GL11.GL_NORMALIZE && GlGuard.inside() && GlGuard.normalize() != GlCache.enabled(cap)) {
      // Another mod turned it on or off behind GlStateManager's cache (EvergreenHUD's and PolyCompose's previews enable
      // it raw): go by GL's own state and set it raw, so the restore leaves it as that mod has it.
      if (GlGuard.normalize() == on) return this;
      raw(cap, on);
      return push(5, cap, on ? 0 : 1, 0, 0, 0);
    }
    if (GlCache.enabled(cap) == on) return this;
    set(cap, on);
    return push(0, cap, on ? 0 : 1, 0, 0, 0);
  }

  /** Through GlStateManager for the capabilities it caches; raw GL for any other. */
  private static void set(int cap, boolean on) {
    switch (cap) {
      case GL11.GL_CULL_FACE -> { if (on) GlStateManager.enableCull(); else GlStateManager.disableCull(); }
      case GL11.GL_TEXTURE_2D -> { if (on) GlStateManager.enableTexture(); else GlStateManager.disableTexture(); }
      case GL11.GL_BLEND -> { if (on) GlStateManager.enableBlend(); else GlStateManager.disableBlend(); }
      case GL11.GL_ALPHA_TEST -> { if (on) GlStateManager.enableAlphaTest(); else GlStateManager.disableAlphaTest(); }
      case GL11.GL_LIGHTING -> { if (on) GlStateManager.enableLighting(); else GlStateManager.disableLighting(); }
      case GL11.GL_NORMALIZE -> { if (on) GlStateManager.enableNormalize(); else GlStateManager.disableNormalize(); }
      case 0x803A /* RESCALE_NORMAL */ -> { if (on) GlStateManager.enableRescaleNormal(); else GlStateManager.disableRescaleNormal(); }
      default -> raw(cap, on);
    }
  }

  private static void raw(int cap, boolean on) {
    if (on) GL11.glEnable(cap);
    else GL11.glDisable(cap);
  }

  GlChanges blendFuncSeparate(int src, int dst, int srcAlpha, int dstAlpha) {
    int[] was = GlCache.blendFunc();
    if (was[0] == src && was[1] == dst && was[2] == srcAlpha && was[3] == dstAlpha) return this;
    GlStateManager.blendFuncSeparate(src, dst, srcAlpha, dstAlpha);
    return push(1, was[0], was[1], was[2], was[3], 0);
  }

  GlChanges alphaFunc(int func, float reference) {
    int f = GlCache.alphaFunc();
    float r = GlCache.alphaRef();
    if (f == func && r == reference) return this;
    GlStateManager.alphaFunc(func, reference);
    return push(2, f, 0, 0, 0, r);
  }

  GlChanges shadeModel(int mode) {
    int m = GlCache.shadeModel();
    if (m == mode) return this;
    GlStateManager.shadeModel(mode);
    return push(3, m, 0, 0, 0, 0);
  }

  /** Puts the front face back on {@link #restore}, whatever the draw sets it to. */
  GlChanges frontFace() {
    return push(4, GlGuard.frontFace(), 0, 0, 0, 0);
  }

  void restore() {
    while (n > 0) {
      int i = --n;
      switch (kind[i]) {
        case 0 -> set(a[i], b[i] == 1);
        case 1 -> GlStateManager.blendFuncSeparate(a[i], b[i], c[i], d[i]);
        case 2 -> GlStateManager.alphaFunc(a[i], ref[i]);
        case 3 -> GlStateManager.shadeModel(a[i]);
        case 4 -> GL11.glFrontFace(a[i]);
        default -> raw(a[i], b[i] == 1);
      }
    }
  }

  private GlChanges push(int what, int p, int q, int r, int s, float f) {
    kind[n] = what; a[n] = p; b[n] = q; c[n] = r; d[n] = s; ref[n] = f;
    n++;
    return this;
  }
}
