package org.lwjgl.opengl;

import java.nio.*;

/** The harness's LWJGL 2 {@code GL15} (see {@link GL11}): vertex buffers, which hold nothing here; draws record their counts. */
public final class GL15 {
  private GL15() {}

  private static int next = 1;

  public static int glGenBuffers() { return next++; }
  public static void glBindBuffer(int target, int buffer) { lunarviewer.GlRecorder.bindBuffer(target, buffer); }
  public static void glBufferData(int target, FloatBuffer data, int usage) {}
  public static void glBufferData(int target, IntBuffer data, int usage) {}
  public static void glBufferData(int target, ByteBuffer data, int usage) {}
  public static void glBufferData(int target, long size, int usage) {}
  public static void glDeleteBuffers(int buffer) {}
}
