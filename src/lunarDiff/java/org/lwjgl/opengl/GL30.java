package org.lwjgl.opengl;

/** The harness's LWJGL 2 {@code GL30} (see {@link GL11}): the bound vertex array, as state only. */
public final class GL30 {
  private GL30() {}

  public static void glBindVertexArray(int array) { lunarviewer.GlRecorder.vertexArray = array; }
}
