package org.lwjgl.opengl;

import lunarviewer.GlRecorder;

/** The harness's LWJGL 2 {@code GL14} (see {@link GL11}): separate blend functions. */
public final class GL14 {
  private GL14() {}

  public static void glBlendFuncSeparate(int src, int dst, int srcAlpha, int dstAlpha) { GlRecorder.blend(src, dst, srcAlpha, dstAlpha); }
}
