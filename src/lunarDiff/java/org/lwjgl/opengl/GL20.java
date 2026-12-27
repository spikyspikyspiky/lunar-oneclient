package org.lwjgl.opengl;

import lunarviewer.GlRecorder;

/** The harness's LWJGL 2 {@code GL20} (see {@link GL11}): the bound program and generic attribute arrays, as state only. */
public final class GL20 {
  private GL20() {}

  public static void glUseProgram(int program) { GlRecorder.program = program; }
  public static void glEnableVertexAttribArray(int index) { GlRecorder.genericArray(index, true); }
  public static void glDisableVertexAttribArray(int index) { GlRecorder.genericArray(index, false); }
  /** GL_VERTEX_ATTRIB_ARRAY_ENABLED only. */
  public static int glGetVertexAttribi(int index, int pname) { GlRecorder.reads++; return pname == 0x8622 && GlRecorder.generic.contains(index) ? 1 : 0; }
}
