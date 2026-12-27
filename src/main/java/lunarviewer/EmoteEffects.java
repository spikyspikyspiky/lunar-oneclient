package lunarviewer;

import com.google.gson.*;
import java.nio.FloatBuffer;
import java.util.*;
import java.util.regex.*;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.platform.GLX;
import net.minecraft.client.render.texture.TextureAtlas;
import net.minecraft.resource.Identifier;
import org.lwjgl.BufferUtils;
import net.minecraft.client.render.platform.GlStateManager;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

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
    /** The emote's particleEffect emitters: one more each tick, each where the player stood. */
    final List<EmoteParticles.Emitter> spawned = new ArrayList<>();
    long tick = Long.MIN_VALUE;
    double lastFrame = -1;
  }

  private static final List<EmoteParticles.Emitter> detached = new ArrayList<>();
  private static Object detachedWorld;
  /** This frame's attached emitters, drawn with the detached ones in {@link #renderWorld}. */
  private static final Set<EmoteParticles.Emitter> queued = new LinkedHashSet<>();

  /** Stop spawning ({@code Fd}) while keeping particles alive where they are. Client thread. */
  static void stop(State state) {
    checkWorld();
    for (EmoteParticles.Emitter e : state.emitters.values()) e.running = false;
    for (EmoteParticles.Emitter e : state.spawned) e.running = false;
    if (!state.preview) {
      detached.addAll(state.emitters.values());
      detached.addAll(state.spawned);
    }
    state.emitters.clear();
    state.spawned.clear();
  }

  static void clearDetached() {
    detached.clear();
    queued.clear();
    detachedWorld = null;
  }

  private static void checkWorld() {
    Object current = Minecraft.getInstance().world;
    if (current != detachedWorld) {
      detached.clear();
      detachedWorld = current;
    }
  }

  static void tickDetached() {
    checkWorld();
    for (Iterator<EmoteParticles.Emitter> it = detached.iterator(); it.hasNext(); ) {
      EmoteParticles.Emitter emitter = it.next();
      emitter.tick(0);
      if (emitter.finished()) it.remove();
    }
  }

  /**
   * Lunar's particle pass (u.h.A on its world-render event, just before the hand; y.d.b): every emitter of this frame,
   * attached or detached, farthest from the camera first, then each emitter's post-frame steady spawning. The camera is
   * the view entity's interpolated position ({@code c.f.a$a}), as for Lunar's per-particle sort.
   */
  static void renderWorld(float partial, Textures textures) {
    checkWorld();
    Minecraft mc = Minecraft.getInstance();
    net.minecraft.entity.Entity camera = mc.getCamera();
    List<EmoteParticles.Emitter> all = new ArrayList<>(queued);
    queued.clear();
    all.addAll(detached);
    if (camera == null || all.isEmpty()) return;
    double[] eye = {
      camera.prevX + (camera.x - camera.prevX) * partial,
      camera.prevY + (camera.y - camera.prevY) * partial,
      camera.prevZ + (camera.z - camera.prevZ) * partial
    };
    Map<EmoteParticles.Emitter, Double> distance = new IdentityHashMap<>();
    for (EmoteParticles.Emitter emitter : all) distance.put(emitter, EmoteParticles.distanceSquared(emitter.position(), eye));
    all.sort((a, b) -> Double.compare(distance.get(b), distance.get(a)));
    // Lunar's camera (y.d.b.a.b on 1.8): 180 less the render dispatcher's view angles.
    var dispatcher = mc.getEntityRenderDispatcher();
    EmoteParticles.View view = new EmoteParticles.View(eye[0], eye[1], eye[2], 180 - dispatcher.cameraYaw,
        180 - dispatcher.cameraPitch, false, partial);
    renderParticles(all, view, textures, null);
  }

  /** Lunar's particle collision world on 1.8: {@code World.getCollisions} for the emitter's player. */
  private static EmoteParticles.Collider collider(net.minecraft.entity.Entity player) {
    return new EmoteParticles.Collider() {
      @Override
      public List<double[]> boxes(double[] q) {
        List<double[]> out = new ArrayList<>();
        for (net.minecraft.util.math.Box b : player.world.getCollisions(player, new net.minecraft.util.math.Box(q[0], q[1], q[2], q[3], q[4], q[5])))
          out.add(new double[] {b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ});
        return out;
      }

      @Override
      public boolean loaded(double x, double y, double z) {
        return player.world.isChunkLoaded(new net.minecraft.util.math.BlockPos(x, y, z));
      }

      @Override
      public int light(double x, double y, double z) {
        net.minecraft.util.math.BlockPos at = new net.minecraft.util.math.BlockPos(x, y, z);
        return player.world.isChunkLoaded(at) ? player.world.getLightColor(at, 0) : 0;
      }
    };
  }

  interface Textures {
    Identifier get(String name);
  }

  void render(
      State state,
      String name,
      String particleEffect,
      ClientPlayerEntity player,
      Map<String, double[]> bones,
      double frame,
      long tick,
      float partial,
      Textures textures) {
    List<Morph> morphs = name == null ? List.of() : timelines.get(name);
    EmoteParticles.Scheme effect = particleEffect == null ? null : schemes.get(particleEffect);
    if (morphs == null || morphs.isEmpty() && effect == null) return;
    double
        angle =
            Math.toRadians(
                player.lastBodyYaw
                    + (player.bodyYaw - player.lastBodyYaw) * partial),
        c = Math.cos(angle),
        s = Math.sin(angle),
        scale = .9375;
    double px = player.lastX + (player.x - player.lastX) * partial,
        py = player.lastY + (player.y - player.lastY) * partial,
        pz = player.lastZ + (player.z - player.lastZ) * partial;
    double[] world = {
      c * scale, 0, -s * scale, px, 0, scale, 0, py, s * scale, 0, c * scale, pz, 0, 0, 0, 1
    };
    if (frame < state.lastFrame) stop(state);
    state.lastFrame = frame;
    if (state.tick != tick) {
      int steps =
          state.tick == Long.MIN_VALUE ? 1 : (int) Math.min(5, Math.max(1, tick - state.tick));
      state.tick = tick;
      // Lunar's particleEffect (f.k.a): every tick a new emitter of that scheme starts at the player's position and
      // runs out on its own.
      double[] here = effect == null ? null : effectMatrix(effect, world, bones, px, py, pz);
      EmoteParticles.Collider collider = Hooks.inGui() ? null : collider(player);
      for (int i = 0; i < steps; i++) {
        if (effect != null) {
          // f.k.a: the scheme at the player's position, unturned; placed on the effect's bone each frame.
          EmoteParticles.Emitter spawn = new EmoteParticles.Emitter(effect);
          spawn.position.set(px, py, pz);
          spawn.collider = collider;
          state.spawned.add(spawn);
        }
        for (EmoteParticles.Emitter spawned : state.spawned) spawned.tick(partial);
      }
      state.spawned.removeIf(EmoteParticles.Emitter::finished);
      for (Morph morph : morphs) {
        double[] bone = bones.get(morph.bone);
        if (bone == null) continue;
        boolean active = morph.active(frame);
        EmoteParticles.Scheme scheme = schemes.get(morph.scheme);
        if (!morph.type.equals("snowstorm") || scheme == null) continue;
        EmoteParticles.Emitter emitter = state.emitters.get(morph);
        if (active && emitter == null) {
          // f.g.a: at the player, turned by the body yaw, until the first frame places it on its bone.
          emitter = new EmoteParticles.Emitter(scheme);
          emitter.position.set(px, py, pz);
          emitter.turn(player.bodyYaw);
          emitter.collider = collider;
          state.emitters.put(morph, emitter);
        }
        if (emitter != null) {
          // Out of its window the morph's emitter stops spawning (Fd) and goes once its particles have.
          if (!active) emitter.running = false;
          for (int i = 0; i < steps; i++) emitter.tick(partial);
          if (emitter.finished()) state.emitters.remove(morph);
        }
      }
    }
    // Lunar moves its emitters every frame (fvP, amB), not only on ticks.
    for (Morph morph : morphs) {
      EmoteParticles.Emitter emitter = state.emitters.get(morph);
      double[] bone = bones.get(morph.bone);
      if (emitter != null && bone != null) emitter.place(BobjModel.mul(world, BobjModel.mul(bone, morph.transform)));
    }
    if (effect != null) {
      double[] moved = effectMatrix(effect, world, bones, px, py, pz);
      for (EmoteParticles.Emitter spawned : state.spawned) spawned.place(moved);
    }
    for (Morph morph : morphs)
      if (morph.type.equals("block") && morph.active(frame)) {
        double[] bone = bones.get(morph.bone);
        Block block = Block.byKey(morph.block);
        if (bone == null || block == null) continue;
        GL11.glPushMatrix();
        try {
          multiply(BobjModel.mul(bone, morph.transform));
          GL11.glTranslatef(-.5f, 0, -.5f);
          Assets.bind(TextureAtlas.BLOCKS_LOCATION);
          Minecraft.getInstance()
              .getBlockRenderDispatcher()
              .renderAsItem(block.getStateFromMetadata(morph.metadata), 1);
        } finally {
          GL11.glPopMatrix();
        }
      }
    List<EmoteParticles.Emitter> all = new ArrayList<>(state.emitters.values());
    all.addAll(state.spawned);
    if (Hooks.inGui()) {
      // A GUI preview draws its own particles in place (Lunar's GUI flag on), seen from the player's own position and
      // look, into the player's model frame.
      EmoteParticles.View view = new EmoteParticles.View(px, py, pz, 180 - player.yaw, 180 - player.pitch, true, partial);
      double[] local = {c / scale, 0, s / scale, 0, 0, 1 / scale, 0, 0, -s / scale, 0, c / scale, 0, 0, 0, 0, 1};
      int light = player.getLightLevel(partial);
      renderParticles(all, view, textures, local);
      GLX.multiTexCoord2f(GLX.GL_TEXTURE1, light % 65536, light / 65536);
    } else queued.addAll(all);
  }

  /**
   * Where a {@code particleEffect} emitter sits (Lunar's u.h.A.a, every tick and frame): the scheme's
   * {@code basic_render_parameters.bone} with its rotation, or the player's position when the scheme names none.
   */
  private static double[] effectMatrix(EmoteParticles.Scheme effect, double[] world, Map<String, double[]> bones, double px, double py, double pz) {
    double[] bone = effect.bone == null || bones == null ? null : bones.get(effect.bone);
    if (bone == null && effect.bone != null && bones != null && effect.bone.endsWith(".end"))
      bone = bones.get(effect.bone.substring(0, effect.bone.length() - 4));
    return bone != null ? BobjModel.mul(world, bone) : new double[] {1, 0, 0, px, 0, 1, 0, py, 0, 0, 1, pz, 0, 0, 0, 1};
  }

  /**
   * Draws emitters as Lunar's {@code lunar_particle} (c.f.h.a.b.f.vm, pipeline core/particle) does for every material:
   * translucent blending, texturing and the lightmap on, the alpha test, culling, lighting and depth writes as they were. Each emitter draws its
   * particles (Lunar's per-emitter draw, then its after-frame steady spawning). Vertices are relative to the view; a
   * GUI preview turns them into the player's model frame with {@code local}.
   */
  static void renderParticles(Collection<EmoteParticles.Emitter> emitters, EmoteParticles.View view, Textures textures, double[] local) {
    // lunar_particle's lightmap state: on (only if off, and back off after), so each vertex's packed light applies.
    // Outside the attribute push: vanilla's enableLightMap leaves the colour white, as it does in Lunar.
    boolean lightmap = GlCache.textureOn(1);
    if (!lightmap) Minecraft.getInstance().gameRenderer.enableLightMap();
    GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_CURRENT_BIT);
    try {
      // Lighting, culling and depth writes stay as the pass left them (Lunar's particle pipeline changes none);
      // its texture state turns texturing on.
      GL11.glEnable(GL11.GL_TEXTURE_2D);
      GL11.glEnable(GL11.GL_BLEND);
      GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
      for (EmoteParticles.Emitter emitter : emitters) {
        Identifier texture = textures.get(emitter.scheme.texture);
        if (texture == null) {
          emitter.render(view, 1, (x, y, z, u, v, r, g, b, a, light) -> {});
          continue;
        }
        Assets.bind(texture);
        GL11.glBegin(GL11.GL_QUADS);
        emitter.render(view, 1, (x, y, z, u, v, r, g, b, a, light) -> {
          // As Lunar's vertex buffer stores them: bytes, truncated (1.8's WorldRenderer.color(float...)).
          GL11.glColor4f((int) (r * 255) / 255F, (int) (g * 255) / 255F, (int) (b * 255) / 255F, (int) (a * 255) / 255F);
          GLX.multiTexCoord2f(GLX.GL_TEXTURE1, light & 0xFFFF, light >>> 16);
          GL11.glTexCoord2f(u, v);
          if (local == null) GL11.glVertex3f(x, y, z);
          else GL11.glVertex3d(local[0] * x + local[1] * y + local[2] * z, local[4] * x + local[5] * y + local[6] * z,
              local[8] * x + local[9] * y + local[10] * z);
        });
        GL11.glEnd();
      }
    } finally {
      GL11.glPopAttrib();
      if (!lightmap) Minecraft.getInstance().gameRenderer.disableLightMap();
    }
  }

  /** Multiplies the GL matrix by a row-major 4x4 matrix. */
  static void multiply(double[] m) {
    FloatBuffer f = BufferUtils.createFloatBuffer(16);
    for (int col = 0; col < 4; col++)
      for (int row = 0; row < 4; row++) f.put((float) m[row * 4 + col]);
    f.flip();
    GL11.glMultMatrix(f);
  }
}
