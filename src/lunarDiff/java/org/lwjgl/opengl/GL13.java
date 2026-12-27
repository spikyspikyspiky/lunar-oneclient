package org.lwjgl.opengl;

import lunarviewer.GlRecorder;

/** The harness's LWJGL 2 {@code GL13} (see {@link GL11}): texture units and the lightmap's coordinates. */
public final class GL13 {
  private GL13() {}

  public static final int GL_TEXTURE0 = 0x84C0, GL_TEXTURE1 = 0x84C1;

  public static void glActiveTexture(int unit) { GlRecorder.set(s -> s.activeTexture = unit); }
  public static void glClientActiveTexture(int unit) { GlRecorder.clientActive(unit); }
  public static void glMultiTexCoord2f(int unit, float s, float t) { GlRecorder.texCoord(unit, s, t); }
  public static void glMultiTexCoord2s(int unit, short s, short t) { GlRecorder.texCoord(unit, s, t); }
}
