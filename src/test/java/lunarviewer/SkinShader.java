package lunarviewer;

/**
 * {@link GekSkin}'s vertex shader, line for line in float arithmetic, up to the eye-space transform: what the GPU draws
 * as a mesh in {@link GekModel.Mesh#vertices}'s layout. Keep it in step with {@code GekSkin.SHADER}. Used by
 * {@code GekSkinTest} (against the CPU mesh) and {@code lunarDiff} (against Lunar).
 */
final class SkinShader {
  private SkinShader() {}

  /**
   * {@code posed}'s last pose (see {@link GekModel#pose}) as the shader draws it. {@code quantized}: normals as the
   * shader hands them on, rounded to Lunar's bytes; otherwise as they were just before that rounding (as the CPU mesh
   * keeps them). Null when {@link GekSkin} leaves this pose to the CPU.
   */
  static float[] mesh(GekModel.Buffer posed, boolean quantized) {
    GekModel model = GekModel.model(posed);
    GekModel.Skin skin = model.skin();
    int[] first = skin.first();
    float[] in = skin.vertices(), u = new float[24];
    int count = 0;
    for (int i = 0; i + 1 < first.length; i++) if (GekModel.drawn(posed, i)) count += first[i + 1] - first[i];
    float[] out = new float[count * 8];
    int at = 0;
    for (int i = 0; i + 1 < first.length; i++) {
      if (!GekModel.drawn(posed, i) || first[i] == first[i + 1]) continue;
      if (!GekModel.skinUniforms(posed, i, u, 0)) return null;
      for (int v = first[i]; v < first[i + 1]; v++) {
        int o = v * GekModel.Skin.FLOATS;
        float x = in[o], y = in[o + 1], z = in[o + 2];
        out[at] = u[0] * x + u[1] * y + u[2] * z + u[3];
        out[at + 1] = u[4] * x + u[5] * y + u[6] * z + u[7];
        out[at + 2] = u[8] * x + u[9] * y + u[10] * z + u[11];
        out[at + 3] = in[o + 4];
        out[at + 4] = in[o + 5];
        float code = in[o + 6];
        float flags = (float) Math.floor((code + .5f) / 27f), dir = code - 27f * flags;
        float nx, ny, nz;
        if (u[15] != 0) {
          float dz = (float) Math.floor((dir + .5f) / 9f), rest = dir - 9f * dz, dy = (float) Math.floor((rest + .5f) / 3f);
          nx = rest - 3f * dy - 1;
          ny = dy - 1;
          nz = dz - 1;
        } else {
          float gx = in[o + 7], gy = in[o + 8], gz = in[o + 9];
          nx = u[12] * gx + u[13] * gy + u[14] * gz;
          ny = u[16] * gx + u[17] * gy + u[18] * gz;
          nz = u[20] * gx + u[21] * gy + u[22] * gz;
        }
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len < 1e-12f) len = 1;
        float flatZ = (float) Math.floor((flags + .5f) / 4f), flatY = (float) Math.floor((flags - 4f * flatZ + .5f) / 2f),
            flatX = flags - 4f * flatZ - 2f * flatY;
        if (nx / len > 0 && flatY + flatZ > 0) nx = -nx;
        if (ny / len < 0 && flatX + flatZ > 0) ny = -ny;
        if (nz / len < 0 && flatX + flatY > 0) nz = -nz;
        nx /= len;
        ny /= len;
        nz /= len;
        out[at + 5] = quantized ? bytes(nx) : nx;
        out[at + 6] = quantized ? bytes(ny) : ny;
        out[at + 7] = quantized ? bytes(nz) : nz;
        at += 8;
      }
    }
    return out;
  }

  /** {@code sign(n) * floor(abs(n) * 127.0) / 127.0}. */
  private static float bytes(float n) {
    return Math.signum(n) * (float) Math.floor(Math.abs(n) * 127f) / 127f;
  }
}
