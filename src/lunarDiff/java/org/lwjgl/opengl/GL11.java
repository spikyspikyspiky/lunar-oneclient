package org.lwjgl.opengl;

import java.nio.*;
import lunarviewer.ArgentumDeferral;
import lunarviewer.GlRecorder;

/**
 * The harness's LWJGL 2 {@code GL11}: records into {@link GlRecorder} instead of reaching a driver. It shadows Pylon's
 * GL11 on the harness classpath and is shared with Lunar's class loader, so the mod, Minecraft's GlStateManager and
 * Lunar's bake all draw into one recorder. Only what the compared paths call is here; anything else fails loudly
 * (NoSuchMethodError) rather than drawing nothing.
 */
public final class GL11 {
  private GL11() {}

  public static final int GL_POLYGON_MODE = 0x0B40, GL_FILL = 0x1B02, GL_LINE = 0x1B01, GL_MATRIX_MODE = 0x0BA0,
      GL_TEXTURE_BINDING_2D = 0x8069, GL_VERTEX_ARRAY = 0x8074, GL_NORMAL_ARRAY = 0x8075, GL_COLOR_ARRAY = 0x8076,
      GL_TEXTURE_COORD_ARRAY = 0x8078, GL_FLOAT = 0x1406;
  public static final int GL_MODELVIEW = 0x1700, GL_PROJECTION = 0x1701, GL_TEXTURE = 0x1702;
  public static final int GL_MODELVIEW_MATRIX = 0x0BA6, GL_PROJECTION_MATRIX = 0x0BA7;
  public static final int GL_TEXTURE_2D = 0x0DE1, GL_BLEND = 0x0BE2, GL_ALPHA_TEST = 0x0BC0, GL_CULL_FACE = 0x0B44,
      GL_DEPTH_TEST = 0x0B71, GL_LIGHTING = 0x0B50, GL_NORMALIZE = 0x0BA1, GL_RESCALE_NORMAL = 0x803A, GL_COLOR_MATERIAL = 0x0B57,
      GL_FOG = 0x0B60, GL_LIGHT0 = 0x4000, GL_LIGHT1 = 0x4001, GL_POLYGON_OFFSET_FILL = 0x8037;
  public static final int GL_BACK = 0x0405, GL_FRONT = 0x0404, GL_CW = 0x0900, GL_CCW = 0x0901;
  public static final int GL_SRC_ALPHA = 0x0302, GL_ONE_MINUS_SRC_ALPHA = 0x0303, GL_ONE = 1, GL_ZERO = 0;
  public static final int GL_GREATER = 0x0204, GL_LEQUAL = 0x0203, GL_LESS = 0x0201, GL_EQUAL = 0x0202, GL_ALWAYS = 0x0207;
  public static final int GL_SMOOTH = 0x1D01, GL_FLAT = 0x1D00;
  public static final int GL_TRIANGLES = 4, GL_TRIANGLE_STRIP = 5, GL_QUADS = 7;
  public static final int GL_ENABLE_BIT = 0x2000, GL_COLOR_BUFFER_BIT = 0x4000, GL_CURRENT_BIT = 1, GL_DEPTH_BUFFER_BIT = 0x100,
      GL_POLYGON_BIT = 8, GL_LIGHTING_BIT = 0x40, GL_ALL_ATTRIB_BITS = 0xFFFFF;

  // Matrix calls go through ArgentumDeferral first: while the fuzz has it on, GlStateManager's are deferred.
  public static void glMatrixMode(int mode) { ArgentumDeferral.matrixMode(mode); GlRecorder.matrixMode(mode); }
  public static void glPushMatrix() { if (!ArgentumDeferral.push()) GlRecorder.push(); }
  public static void glPopMatrix() { if (!ArgentumDeferral.pop()) GlRecorder.pop(); }
  public static void glLoadIdentity() { if (!ArgentumDeferral.loadIdentity()) GlRecorder.loadIdentity(); }
  public static void glTranslatef(float x, float y, float z) { glTranslated(x, y, z); }
  public static void glTranslated(double x, double y, double z) {
    if (!ArgentumDeferral.multiply(GlRecorder.translation(x, y, z))) GlRecorder.translate(x, y, z);
  }
  public static void glScalef(float x, float y, float z) { glScaled(x, y, z); }
  public static void glScaled(double x, double y, double z) {
    if (!ArgentumDeferral.multiply(GlRecorder.scaling(x, y, z))) GlRecorder.scale(x, y, z);
  }
  public static void glRotatef(float a, float x, float y, float z) { glRotated(a, x, y, z); }
  public static void glRotated(double a, double x, double y, double z) {
    if (!ArgentumDeferral.multiply(GlRecorder.rotation(a, x, y, z))) GlRecorder.rotate(a, x, y, z);
  }
  public static void glMultMatrix(FloatBuffer m) {
    double[] d = new double[16];
    for (int i = 0; i < 16; i++) d[i] = m.get(m.position() + i);
    if (!ArgentumDeferral.multiply(d)) GlRecorder.multiply(d);
  }
  public static void glLoadMatrix(FloatBuffer m) {
    double[] d = new double[16];
    for (int i = 0; i < 16; i++) d[i] = m.get(m.position() + i);
    GlRecorder.load(d);
  }
  public static void glMultMatrix(DoubleBuffer m) { GlRecorder.multiply(m); }
  public static void glMultMatrixd(DoubleBuffer m) { GlRecorder.multiply(m); }
  public static void glMultMatrixf(FloatBuffer m) { GlRecorder.multiply(m); }
  public static void glOrtho(double l, double r, double b, double t, double n, double f) { GlRecorder.ortho(l, r, b, t, n, f); }
  public static void glGetFloat(int pname, FloatBuffer out) {
    if (pname == 0x0BA6) ArgentumDeferral.loadFromStateManager();
    GlRecorder.reads++;
    GlRecorder.get(pname, out);
  }
  public static float glGetFloat(int pname) { FloatBuffer b = FloatBuffer.allocate(16); glGetFloat(pname, b); return b.get(0); }

  public static void glEnable(int cap) { GlRecorder.enable(cap); }
  public static void glDisable(int cap) { GlRecorder.disable(cap); }
  public static boolean glIsEnabled(int cap) { GlRecorder.reads++; return GlRecorder.isEnabled(cap); }
  public static void glPushAttrib(int mask) { GlRecorder.pushAttrib(mask); }
  public static void glPopAttrib() { GlRecorder.popAttrib(); }
  public static void glCullFace(int mode) { GlRecorder.set(s -> s.cullFace = mode); }
  public static void glFrontFace(int mode) { GlRecorder.set(s -> s.frontFace = mode); }
  public static void glBlendFunc(int src, int dst) { GlRecorder.blend(src, dst); }
  public static void glAlphaFunc(int func, float ref) { GlRecorder.alpha(func, ref); }
  public static void glDepthMask(boolean flag) { GlRecorder.set(s -> s.depthMask = flag); }
  public static void glDepthFunc(int func) { GlRecorder.set(s -> s.depthFunc = func); }
  public static void glShadeModel(int mode) { GlRecorder.set(s -> s.shadeModel = mode); }
  public static void glLineWidth(float width) { GlRecorder.set(s -> s.lineWidth = width); }
  public static void glColor4f(float r, float g, float b, float a) { GlRecorder.color(r, g, b, a); }
  public static void glColor4d(double r, double g, double b, double a) { GlRecorder.color((float) r, (float) g, (float) b, (float) a); }
  public static void glColor3f(float r, float g, float b) { GlRecorder.color(r, g, b, 1); }
  public static void glColorMask(boolean r, boolean g, boolean b, boolean a) { GlRecorder.set(s -> s.colorMask = new boolean[] {r, g, b, a}); }
  public static void glColorMaterial(int face, int mode) {}
  public static void glPolygonOffset(float factor, float units) {}
  public static void glBindTexture(int target, int texture) { GlRecorder.bindTexture(target, texture); }
  public static int glGenTextures() { return GlRecorder.genTexture(); }
  public static void glDeleteTextures(int texture) {}
  public static void glTexParameteri(int target, int pname, int param) { GlRecorder.texParameter(pname, param); }
  public static void glTexParameterf(int target, int pname, float param) { GlRecorder.texParameter(pname, (int) param); }
  public static void glTexImage2D(int target, int level, int internal, int w, int h, int border, int format, int type, IntBuffer data) {}
  public static void glTexImage2D(int target, int level, int internal, int w, int h, int border, int format, int type, ByteBuffer data) {}
  public static void glTexSubImage2D(int target, int level, int x, int y, int w, int h, int format, int type, IntBuffer data) {}
  public static void glTexSubImage2D(int target, int level, int x, int y, int w, int h, int format, int type, ByteBuffer data) {}
  public static void glPixelStorei(int pname, int param) {}
  public static void glLight(int light, int pname, FloatBuffer params) {}
  public static void glLightModel(int pname, FloatBuffer params) {}
  public static void glFogf(int pname, float param) {}
  public static void glFogi(int pname, int param) {}
  public static void glNormal3f(float x, float y, float z) { GlRecorder.normal(x, y, z); }
  public static void glNormal3b(byte x, byte y, byte z) { GlRecorder.normal(x / 127f, y / 127f, z / 127f); }
  public static void glTexCoord2f(float s, float t) { GlRecorder.texCoord(s, t); }
  public static void glTexCoord2d(double s, double t) { GlRecorder.texCoord((float) s, (float) t); }
  public static void glVertex3f(float x, float y, float z) { GlRecorder.vertex(x, y, z); }
  public static void glVertex3d(double x, double y, double z) { GlRecorder.vertex((float) x, (float) y, (float) z); }
  public static void glVertex2d(double x, double y) { GlRecorder.vertex((float) x, (float) y, 0); }
  public static void glBegin(int mode) { ArgentumDeferral.beforeDraw(); GlRecorder.begin(mode); }
  public static void glEnd() { GlRecorder.end(); }
  public static int glGenLists(int range) { return GlRecorder.genLists(range); }
  public static void glNewList(int list, int mode) { GlRecorder.newList(list); }
  public static void glEndList() { GlRecorder.endList(); }
  public static void glCallList(int list) { ArgentumDeferral.loadFromStateManager(); GlRecorder.callList(list); }
  public static void glDeleteLists(int list, int range) {}
  public static void glEnableClientState(int cap) { GlRecorder.clientState(cap, true); }
  public static void glDisableClientState(int cap) { GlRecorder.clientState(cap, false); }
  public static void glVertexPointer(int size, int type, int stride, ByteBuffer pointer) {}
  public static void glVertexPointer(int size, int type, int stride, FloatBuffer pointer) {}
  public static void glVertexPointer(int size, int type, int stride, long offset) {}
  public static void glTexCoordPointer(int size, int type, int stride, ByteBuffer pointer) { GlRecorder.texCoordPointer(size, type, stride, pointer); }
  public static void glTexCoordPointer(int size, int type, int stride, FloatBuffer pointer) {}
  public static void glTexCoordPointer(int size, int type, int stride, long offset) {}
  public static void glNormalPointer(int type, int stride, ByteBuffer pointer) {}
  public static void glNormalPointer(int type, int stride, FloatBuffer pointer) {}
  public static void glNormalPointer(int type, int stride, long offset) {}
  public static void glColorPointer(int size, int type, int stride, ByteBuffer pointer) { GlRecorder.colorPointer(size, type, stride, pointer); }
  public static void glColorPointer(int size, int type, int stride, long offset) {}
  public static void glDrawArrays(int mode, int first, int count) { ArgentumDeferral.beforeDraw(); GlRecorder.drawArrays(mode, first, count); }
  public static void glDrawElements(int mode, int count, int type, long offset) { ArgentumDeferral.beforeDraw(); GlRecorder.drawArrays(mode, 0, 0); }
  public static void glDrawElements(int mode, IntBuffer indices) { ArgentumDeferral.beforeDraw(); GlRecorder.drawArrays(mode, 0, 0); }
  public static void glGetBoolean(int pname, ByteBuffer out) { GlRecorder.reads++; out.put(out.position(), (byte) (GlRecorder.isEnabled(pname) ? 1 : 0)); }
  public static void glGetInteger(int pname, IntBuffer out) {
    out.put(out.position(), glGetInteger(pname));
    if (pname == GL_POLYGON_MODE) out.put(out.position() + 1, GlRecorder.getInteger(pname));
  }
  public static void glPolygonMode(int face, int mode) { GlRecorder.polygonMode = mode; }
  public static final int GL_VERSION = 0x1F02, GL_EXTENSIONS = 0x1F03, GL_FRONT_AND_BACK = 0x0408;
  /** A compatibility 4.6 context, as NVIDIA's, AMD's and Mesa's drivers give Minecraft. */
  public static String glGetString(int name) { GlRecorder.reads++; return name == GL_VERSION ? "4.6 (Compatibility Profile)" : "GL_ARB_vertex_array_object"; }
  public static int glGetInteger(int pname) { GlRecorder.reads++; return GlRecorder.getInteger(pname); }
  public static void glViewport(int x, int y, int w, int h) {}
  public static void glClear(int mask) {}
}
