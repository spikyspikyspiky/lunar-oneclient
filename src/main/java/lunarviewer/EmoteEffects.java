package lunarviewer;

import com.google.gson.*;
import java.nio.FloatBuffer;
import java.util.*;
import java.util.regex.*;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/** Native emote morph timelines and their bone-attached Snowstorm emitters. */
final class EmoteEffects {
  static final class Morph {
    final String type, scheme, block, bone;
    final double start, length;
    final double[] transform;
    final int metadata;

    Morph(JsonObject j) {
      String nbt = j.get("morph").getAsString();
      type = tag(nbt, "Name");
      scheme = tag(nbt, "Scheme");
      block = tag(nbt, "Block");
      bone = j.get("bone").getAsString();
      start = j.get("start").getAsDouble();
      length = j.get("length").getAsDouble();
      Matcher meta = Pattern.compile("Meta:([0-9]+)").matcher(nbt);
      metadata = meta.find() ? Integer.parseInt(meta.group(1)) : 0;
      double[] t = vec(j, "translate", 0), r = vec(j, "rotation", 0), s = vec(j, "scale", 1);
      double x = Math.toRadians(r[0]),
          y = Math.toRadians(r[1]),
          z = Math.toRadians(r[2]),
          cx = Math.cos(x),
          sx = Math.sin(x),
          cy = Math.cos(y),
          sy = Math.sin(y),
          cz = Math.cos(z),
          sz = Math.sin(z);
      transform =
          new double[] {
            (cz * cy) * s[0],
            (cz * sy * sx - sz * cx) * s[1],
            (cz * sy * cx + sz * sx) * s[2],
            t[0],
            (sz * cy) * s[0],
            (sz * sy * sx + cz * cx) * s[1],
            (sz * sy * cx - cz * sx) * s[2],
            t[1],
            (-sy) * s[0],
            cy * sx * s[1],
            cy * cx * s[2],
            t[2],
            0,
            0,
            0,
            1
          };
    }

    boolean active(double frame) {
      return frame >= start && frame < start + length;
    }

    private static String tag(String nbt, String key) {
      Matcher m = Pattern.compile("(?:^|[,\\{])\\s*" + key + ":\\s*\"([^\"]*)\"").matcher(nbt);
      return m.find() ? m.group(1) : "";
    }

    private static double[] vec(JsonObject o, String name, double fallback) {
      double[] v = {fallback, fallback, fallback};
      if (o.has(name))
        for (int i = 0; i < 3; i++) v[i] = o.getAsJsonArray(name).get(i).getAsDouble();
      return v;
    }
  }

  final Map<String, List<Morph>> timelines = new LinkedHashMap<>();
  final Map<String, EmoteParticles.Scheme> schemes = new LinkedHashMap<>();

  EmoteEffects(JsonObject json) {
    for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
      List<Morph> list = new ArrayList<>();
      JsonArray a = entry.getValue().getAsJsonObject().getAsJsonArray("morphs");
      if (a != null) for (JsonElement e : a) list.add(new Morph(e.getAsJsonObject()));
      timelines.put(entry.getKey(), list);
    }
  }

  static final class State {
    boolean preview;
    final Map<Morph, EmoteParticles.Emitter> emitters = new LinkedHashMap<>();
    long tick = Long.MIN_VALUE;
    double lastFrame = -1;
  }

  private static final List<EmoteParticles.Emitter> detached = new ArrayList<>();
  private static Object detachedWorld;

  /** Stop spawning while keeping particles alive at the last attachment matrix. Client thread. */
  static void stop(State state) {
    checkWorld();
    if (!state.preview) detached.addAll(state.emitters.values());
    state.emitters.clear();
  }

  static void clearDetached() {
    detached.clear();
    detachedWorld = null;
  }

  private static void checkWorld() {
    Object current = Minecraft.getMinecraft().theWorld;
    if (current != detachedWorld) {
      detached.clear();
      detachedWorld = current;
    }
  }

  static void tickDetached() {
    checkWorld();
    for (Iterator<EmoteParticles.Emitter> it = detached.iterator(); it.hasNext(); ) {
      EmoteParticles.Emitter emitter = it.next();
      emitter.tick(emitter.matrix, false);
      if (emitter.particles.isEmpty()) it.remove();
    }
  }

  /** RenderWorldLastEvent modelview; tails render independently of their former player/model. */
  static void renderDetached(float partial, Textures textures) {
    checkWorld();
    net.minecraft.entity.Entity camera = Minecraft.getMinecraft().getRenderViewEntity();
    if (camera == null || detached.isEmpty()) return;
    double x = camera.lastTickPosX + (camera.posX - camera.lastTickPosX) * partial;
    double y = camera.lastTickPosY + (camera.posY - camera.lastTickPosY) * partial;
    double z = camera.lastTickPosZ + (camera.posZ - camera.lastTickPosZ) * partial;
    renderParticles(detached, x, y, z, 1, 0, 1, partial, textures);
  }

  interface Textures {
    ResourceLocation get(String name);
  }

  void render(
      State state,
      String name,
      AbstractClientPlayer player,
      Map<String, double[]> bones,
      double frame,
      long tick,
      float partial,
      Textures textures) {
    List<Morph> morphs = timelines.get(name);
    if (morphs == null) return;
    double
        angle =
            Math.toRadians(
                player.prevRenderYawOffset
                    + (player.renderYawOffset - player.prevRenderYawOffset) * partial),
        c = Math.cos(angle),
        s = Math.sin(angle),
        scale = .9375;
    double px = player.prevPosX + (player.posX - player.prevPosX) * partial,
        py = player.prevPosY + (player.posY - player.prevPosY) * partial,
        pz = player.prevPosZ + (player.posZ - player.prevPosZ) * partial;
    double[] world = {
      c * scale, 0, -s * scale, px, 0, scale, 0, py, s * scale, 0, c * scale, pz, 0, 0, 0, 1
    };
    if (frame < state.lastFrame) stop(state);
    state.lastFrame = frame;
    if (state.tick != tick) {
      int steps =
          state.tick == Long.MIN_VALUE ? 1 : (int) Math.min(5, Math.max(1, tick - state.tick));
      state.tick = tick;
      for (Morph morph : morphs) {
        double[] bone = bones.get(morph.bone);
        if (bone == null) continue;
        boolean active = morph.active(frame);
        EmoteParticles.Scheme scheme = schemes.get(morph.scheme);
        if (!morph.type.equals("snowstorm") || scheme == null) continue;
        EmoteParticles.Emitter emitter = state.emitters.get(morph);
        if (active && emitter == null) {
          emitter =
              new EmoteParticles.Emitter(
                  scheme,
                  player.getUniqueID().getLeastSignificantBits() ^ tick ^ morph.scheme.hashCode());
          state.emitters.put(morph, emitter);
        }
        if (emitter != null) {
          double[] matrix = BobjModel.mul(world, BobjModel.mul(bone, morph.transform));
          for (int i = 0; i < steps; i++) emitter.tick(matrix, active);
          if (!active && emitter.particles.isEmpty()) state.emitters.remove(morph);
        }
      }
    }
    for (Morph morph : morphs)
      if (morph.type.equals("block") && morph.active(frame)) {
        double[] bone = bones.get(morph.bone);
        Block block = Block.getBlockFromName(morph.block);
        if (bone == null || block == null) continue;
        GL11.glPushMatrix();
        try {
          multiply(BobjModel.mul(bone, morph.transform));
          GL11.glTranslatef(-.5f, 0, -.5f);
          Minecraft.getMinecraft()
              .getTextureManager()
              .bindTexture(TextureMap.locationBlocksTexture);
          Minecraft.getMinecraft()
              .getBlockRendererDispatcher()
              .renderBlockBrightness(block.getStateFromMeta(morph.metadata), 1);
        } finally {
          GL11.glPopMatrix();
        }
      }
    renderParticles(state.emitters.values(), px, py, pz, c, s, scale, partial, textures);
  }

  private static void renderParticles(
      Collection<EmoteParticles.Emitter> emitters,
      double px,
      double py,
      double pz,
      double c,
      double s,
      double scale,
      float partial,
      Textures textures) {
    FloatBuffer modelview = BufferUtils.createFloatBuffer(16);
    GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, modelview);
    double[] right = {modelview.get(0), modelview.get(4), modelview.get(8)},
        up = {modelview.get(1), modelview.get(5), modelview.get(9)};
    normalize(right);
    normalize(up);
    GL11.glPushAttrib(
        GL11.GL_ENABLE_BIT
            | GL11.GL_COLOR_BUFFER_BIT
            | GL11.GL_DEPTH_BUFFER_BIT
            | GL11.GL_CURRENT_BIT);
    try {
      GL11.glDisable(GL11.GL_LIGHTING);
      GL11.glDisable(GL11.GL_CULL_FACE);
      GL11.glEnable(GL11.GL_BLEND);
      GL11.glDepthMask(false);
      for (EmoteParticles.Emitter emitter : emitters) {
        ResourceLocation texture = textures.get(emitter.scheme.texture);
        if (texture == null) continue;
        Minecraft.getMinecraft().getTextureManager().bindTexture(texture);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        if (emitter.scheme.material.equals("particles_alpha")) {
          GL11.glEnable(GL11.GL_ALPHA_TEST);
          GL11.glAlphaFunc(GL11.GL_GREATER, .1f);
        } else GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glBegin(GL11.GL_QUADS);
        for (EmoteParticles.Sprite sprite : emitter.sprites(partial)) {
          double dx = sprite.position[0] - px,
              dy = sprite.position[1] - py,
              dz = sprite.position[2] - pz;
          double[] pos = {(c * dx + s * dz) / scale, dy / scale, (-s * dx + c * dz) / scale};
          double[] billboardUp =
              emitter.scheme.facing.equals("lookat_y") ? new double[] {0, 1, 0} : up;
          double spin = Math.toRadians(sprite.rotation), cs = Math.cos(spin), sn = Math.sin(spin);
          GL11.glColor4d(sprite.color[0], sprite.color[1], sprite.color[2], sprite.color[3]);
          for (int i = 0; i < 4; i++) {
            double u = i == 0 || i == 3 ? -1 : 1,
                v = i < 2 ? -1 : 1,
                ox = (u * sprite.size[0] * cs - v * sprite.size[1] * sn) / scale,
                oy = (u * sprite.size[0] * sn + v * sprite.size[1] * cs) / scale;
            GL11.glTexCoord2d(
                sprite.uv[0] + (u + 1) / 2 * sprite.uv[2],
                sprite.uv[1] + (1 - v) / 2 * sprite.uv[3]);
            GL11.glVertex3d(
                pos[0] + right[0] * ox + billboardUp[0] * oy,
                pos[1] + right[1] * ox + billboardUp[1] * oy,
                pos[2] + right[2] * ox + billboardUp[2] * oy);
          }
        }
        GL11.glEnd();
      }
    } finally {
      GL11.glPopAttrib();
    }
  }

  private static void normalize(double[] v) {
    double n = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
    if (n > 1e-9) for (int i = 0; i < 3; i++) v[i] /= n;
  }

  private static void multiply(double[] m) {
    FloatBuffer f = BufferUtils.createFloatBuffer(16);
    for (int col = 0; col < 4; col++)
      for (int row = 0; row < 4; row++) f.put((float) m[row * 4 + col]);
    f.flip();
    GL11.glMultMatrix(f);
  }
}
