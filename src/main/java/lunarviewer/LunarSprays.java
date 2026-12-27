package lunarviewer;

import com.google.gson.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.platform.GLX;
import net.minecraft.client.render.texture.DynamicTexture;
import net.minecraft.entity.Entity;
import net.minecraft.resource.Identifier;
import net.minecraft.util.*;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.World;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL13;

/**
 * Spray placements: other players' from the spray pushes, and your own from {@link SprayPlacer}. All world and GL
 * work runs on the client thread.
 */
public final class LunarSprays {
  /** Sprays by ID; empty until {@link Catalog} has loaded. */
  private static volatile Map<Integer, Definition> catalog = Map.of();
  private static final Map<Integer, Identifier> textures = new ConcurrentHashMap<>();
  private static final Set<Integer> requested =
      Collections.newSetFromMap(new ConcurrentHashMap<Integer, Boolean>());
  private static final ExecutorService loader =
      Executors.newSingleThreadExecutor(
          r -> {
            Thread t = new Thread(r, "Lunar spray assets");
            t.setDaemon(true);
            return t;
          });
  private static final Queue<Pending> pending = new ConcurrentLinkedQueue<>();
  private static final State state = new State();
  private static World world;

  /** Installs the spray catalog from {@code sprays.json}. A malformed spray is skipped. */
  static void load(JsonArray sprays) {
    Map<Integer, Definition> loaded = new HashMap<>();
    for (JsonElement e : sprays) {
      try {
        Definition d = new Definition(e.getAsJsonObject());
        loaded.put(d.id, d);
      } catch (RuntimeException malformed) {
        Viewer.LOG.debug("Skipped a malformed spray definition");
      }
    }
    catalog = loaded;
  }

  static Definition definition(int id) {
    return catalog.get(id);
  }

  /** Spray names by id, for the Locker. */
  static Map<Integer, String> names() {
    Map<Integer, String> names = new HashMap<>();
    for (Definition d : catalog.values()) names.put(d.id, d.name);
    return names;
  }

  /** The spray's image once loaded (requested on first use), or null. Client thread. */
  static Identifier texture(int id) {
    Definition d = catalog.get(id);
    if (d != null) request(d);
    return textures.get(id);
  }

  /** Your own spray, shown at once with its sound and puffs, as Lunar does before the server answers. */
  static void addOwn(Placement p, int cap) {
    if (world == null) return;
    state.add(p, p.definition.duration, cap);
    if (state.items.contains(p)) placementEffects(p);
    request(p.definition);
  }

  static void removeOwn(Placement p) {
    state.items.remove(p);
  }

  /**
   * Your spray nearest along the ray, within {@code reach}. Like Lunar, the test uses the spray's rectangle without
   * its offsets, and blocks in between don't stop it.
   */
  static Placement nearestOwn(UUID self, net.minecraft.util.math.Vec3d eye, net.minecraft.util.math.Vec3d look, double reach) {
    Placement best = null;
    double bestT = reach;
    for (Placement p : state.items) {
      if (!p.owner.equals(self)) continue;
      double t = p.rayHit(eye.x, eye.y, eye.z, look.x, look.y, look.z);
      if (t >= 0 && t <= bestT) {
        bestT = t;
        best = p;
      }
    }
    return best;
  }

  /** The layer a new spray would take on its face (Lunar rejects one above 8). */
  static int depthFor(Placement p) {
    return state.depthFor(p);
  }

  public static void use(Proto message) {
    try {
      Placement p = Placement.read(message);
      if (p != null) pending.add(new Pending(Minecraft.getInstance().world, p, false));
    } catch (IOException ignored) {
    }
  }

  public static void remove(Proto message) {
    try {
      Proto v = message.msg(2);
      Placement p = new Placement(message.msg(1).uuid(), 0, f(v, 1), f(v, 2), f(v, 3), 1, 0, 1);
      pending.add(new Pending(Minecraft.getInstance().world, p, true));
    } catch (IOException ignored) {
    }
  }

  /** Client thread only, like tick/clear/render. */
  public static void removePlayer(UUID player) {
    state.removePlayer(player);
  }

  public static void clear() {
    pending.clear();
    state.clear();
    world = null;
  }

  /**
   * Client tick. Sprays outlive a world change, as Lunar's list does (it has no world handler); one whose blocks aren't
   * there in the new world fails {@link #valid} and goes, as Lunar's per-tick check drops it.
   */
  public static void tick() {
    world = Minecraft.getInstance().world;
    if (world == null) {
      pending.clear();
      return;
    }
    Pending event;
    while ((event = pending.poll()) != null) {
      if (event.world != world) continue;
      Placement p = event.placement;
      if (event.remove) {
        state.remove(p);
        continue;
      }
      accept(p);
    }
    state.tick();
    for (Iterator<Placement> it = state.items.iterator(); it.hasNext(); )
      if (!valid(it.next())) it.remove();
  }

  /**
   * Someone's {@code UseSprayPush}, as Lunar's {@code b.a.a(UseSprayPush)}: with Sprays off it's dropped (yours says
   * "Sprays currently not shown." with an Enable sprays button); the sprayer must be loaded and shown by Sprays Render
   * Mode. Building the spray plays its puff and sound (Lunar's {@code J.a}), and it's kept only within 1.6 times the
   * reach of the sprayer. A repeat at the same spot is added again, as Lunar appends every push.
   */
  private static void accept(Placement p) {
    Minecraft mc = Minecraft.getInstance();
    boolean own = mc.player != null && mc.player.getUuid().equals(p.owner);
    if (!LunarConfig.showSprays) {
      if (own) Toasts.error("Sprays currently not shown.", "Enable sprays", () -> {
        LunarConfig.showSprays = true;
        LunarConfig.INSTANCE.save();
      });
      return;
    }
    net.minecraft.entity.living.player.PlayerEntity sprayer = world.getPlayer(p.owner);
    Definition d = catalog.get(p.id);
    if (sprayer == null || !Viewer.showsSprays(p.owner) || d == null) return;
    p.definition = d;
    p.support = support(p);
    if (p.support.isEmpty() || !valid(p) || state.depthFor(p) > 8) return;
    placementEffects(p);
    if (sprayer.distanceTo(p.x, p.y, p.z) > SprayPlacer.reach() * 1.6) return;
    state.add(p, d.duration, p.cap);
    request(d);
  }

  static void placementEffects(Placement p) {
    for (Puff puff : puffs(p, java.util.concurrent.ThreadLocalRandom.current()))
      Minecraft.getInstance()
          .particleManager
          .add(new SprayPuff(world, puff, p.definition.color));
    LunarAudio.playAsset(
        "lunar:sound/spray/spraySound" + ((p.definition.hashCode() & 3) + 1) + ".ogg",
        p.x,
        p.y,
        p.z,
        1,
        1);
  }

  /** Native SNOW_SHOVEL puff recipe, independent of Minecraft for protocol/geometry tests. */
  static List<Puff> puffs(Placement p, Random random) {
    Definition d = p.definition;
    float extent = (float) (Math.max(d.width, d.height) + Math.max(d.offsetX, d.offsetY));
    int axis = p.face <= 2 ? 1 : p.face <= 4 ? 2 : 0;
    double[] origin = {p.x, p.y, p.z};
    int[] normal = NORMALS[p.face];
    List<Puff> result = new ArrayList<>();
    for (int i = 0; i < 27 + extent * 3; i++) {
      double[] velocity = new double[3], position = new double[3];
      for (int a = 0; a < 3; a++)
        velocity[a] = (random.nextFloat() - .5) * (a == axis ? .02 : .15 + (extent - 1) * .1);
      for (int a = 0; a < 3; a++)
        position[a] =
            a == axis
                ? (float) (origin[a] + .5 + normal[a] * -.45) + random.nextFloat() * .15
                : origin[a] + .5 + random.nextFloat() * extent - extent * .5;
      result.add(new Puff(position, velocity, (int) (random.nextFloat() * 14 + 7 + extent)));
    }
    return result;
  }

  static final class Puff {
    final double[] position, velocity;
    final int lifetime;

    Puff(double[] position, double[] velocity, int lifetime) {
      this.position = position;
      this.velocity = velocity;
      this.lifetime = lifetime;
    }
  }

  private static final class SprayPuff extends net.minecraft.client.entity.particle.SnowShovelParticle {
    SprayPuff(World world, Puff p, int color) {
      super(
          world,
          p.position[0],
          p.position[1],
          p.position[2],
          p.velocity[0],
          p.velocity[1],
          p.velocity[2]);
      setColor(
          ((color >>> 16) & 255) / 255f, ((color >>> 8) & 255) / 255f, (color & 255) / 255f);
      gravity = 0;
      lifetime = p.lifetime;
    }
  }

  private static void request(Definition d) {
    if (!requested.add(d.id)) return;
    loader.execute(
        () -> {
          try {
            ImageIO.scanForPlugins();
            BufferedImage image =
                ImageIO.read(new ByteArrayInputStream(AssetFiles.read(AssetFiles.hash(d.resource), 8 * 1024 * 1024)));
            if (image == null) throw new IOException("Unsupported spray image");
            Minecraft.getInstance()
                .executeTask(
                    () ->
                        textures.put(
                            d.id,
                            Minecraft.getInstance()
                                .getTextureManager()
                                .register(
                                    "lunar_spray_" + d.id, new DynamicTexture(image))));
          } catch (Exception e) {
            requested.remove(d.id);
            Viewer.LOG.warn("Spray " + d.id + ": " + e.getClass().getSimpleName());
          }
        });
  }

  /** Called from RenderWorldLastEvent; the incoming modelview already includes camera rotation. */
  public static void render(float partial) {
    Minecraft mc = Minecraft.getInstance();
    SprayPlacer.Aim ghost = SprayPlacer.ghost(partial);
    if (world == null || world != mc.world || state.items.isEmpty() && ghost == null) return;
    Entity camera = mc.getCamera();
    if (camera == null) return;
    double cx = camera.prevX + (camera.x - camera.prevX) * partial;
    double cy = camera.prevY + (camera.y - camera.prevY) * partial;
    double cz = camera.prevZ + (camera.z - camera.prevZ) * partial;
    state(() -> {
      // Lunar draws every spray it keeps; the switches only decide which pushes it keeps.
      for (Placement p : state.items) draw(p, cx, cy, cz, 0xffffffff);
      // Lunar's ghost while a Spray Key is held: white where the spray would stick, red where it wouldn't.
      if (ghost != null) {
        request(ghost.placement().definition);
        draw(ghost.placement(), cx, cy, cz, ghost.valid() ? 0x88ffffff : 0x88ff8888);
      }
    });
  }

  /**
   * Lunar's {@code lunar_sprays} (c.f.h.a.b.f, pipeline ts) through its 1.8 wrapper (legacy.wrapper.d) around
   * {@code draw}: the lightmap, translucent blending, LEQUAL depth, alpha GREATER 0.1, smooth shading and the
   * view-offset layering scale; lighting, culling and depth writes as they were. The state and matrix come back after.
   */
  static void state(Runnable draw) {
    // Its lightmap state: vanilla's enableLightMap when the lightmap is off (and off again after), outside the
    // attribute push, as it leaves the colour white.
    boolean lightmap = GlCache.textureOn(1);
    if (!lightmap) Minecraft.getInstance().gameRenderer.enableLightMap();
    GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
    try {
      GL11.glEnable(GL11.GL_TEXTURE_2D);
      GL11.glEnable(GL11.GL_BLEND);
      GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
      // Lighting and culling stay as the pass left them: Lunar's spray pipeline changes neither (its quads wind as
      // Lunar's, see Placement.quad, so culling keeps the same faces).
      GL11.glEnable(GL11.GL_DEPTH_TEST);
      GL11.glDepthFunc(GL11.GL_LEQUAL);
      GL11.glEnable(GL11.GL_ALPHA_TEST);
      GL11.glAlphaFunc(GL11.GL_GREATER, .1F);
      GL11.glShadeModel(GL11.GL_SMOOTH);
      GL11.glColor4f(1, 1, 1, 1);
      GL11.glPushMatrix();
      GL11.glScalef(.99975586F, .99975586F, .99975586F);
      draw.run();
      GL11.glPopMatrix();
    } finally {
      GL11.glPopAttrib();
      if (!lightmap) Minecraft.getInstance().gameRenderer.disableLightMap();
    }
  }

  private static void draw(Placement p, double cx, double cy, double cz, int tint) {
    Identifier texture = textures.get(p.id);
    if (texture == null) return;
    double[][] q = p.quad();
    int[] normal = NORMALS[p.face];
    BlockPos lightPos = new BlockPos(q[0][0] + normal[0], q[0][1] + normal[1], q[0][2] + normal[2]);
    double[][] relative = new double[4][];
    for (int i = 0; i < 4; i++) relative[i] = new double[] {q[i][0] - cx, q[i][1] - cy, q[i][2] - cz};
    quad(Minecraft.getInstance().getTextureManager().get(texture).getGlId(), world.getLightColor(lightPos, 0), tint, relative);
  }

  /** One spray quad (corners relative to the camera) with its GL texture, packed light and ARGB tint. */
  static void quad(int glTexture, int light, int tint, double[][] q) {
    GLX.multiTexCoord2f(GLX.GL_TEXTURE1, light & 65535, light >>> 16);
    GL11.glColor4f((tint >> 16 & 255) / 255f, (tint >> 8 & 255) / 255f, (tint & 255) / 255f, (tint >>> 24) / 255f);
    // Raw binding is restored by glPopAttrib without invalidating Minecraft's texture cache.
    GL11.glBindTexture(GL11.GL_TEXTURE_2D, glTexture);
    GL11.glBegin(GL11.GL_QUADS);
    for (int i = 0; i < 4; i++) {
      GL11.glTexCoord2d(i == 1 || i == 2 ? 1 : 0, i < 2 ? 1 : 0);
      GL11.glVertex3d(q[i][0], q[i][1], q[i][2]);
    }
    GL11.glEnd();
  }

  static boolean valid(Placement p) {
    if (world == null) world = Minecraft.getInstance().world;
    if (world == null) return false;
    for (BlockPos pos : p.support) {
      if (!world.isChunkLoaded(pos)) return false;
      Block block = world.getBlockState(pos).getBlock();
      if (block.getRenderType() == -1 || world.isAir(pos)) return false;
      if (!p.definition.canCover) {
        if (!block.isSolidRender() || !block.isCube()) return false;
      } else {
        Box box = block.getCollisionShape(world, pos, world.getBlockState(pos));
        if (box == null || !fullFace(box, pos, p.face)) return false;
      }
    }
    return true;
  }

  private static boolean fullFace(Box b, BlockPos p, int face) {
    int axis = face <= 2 ? 1 : face <= 4 ? 2 : 0;
    double[] min = {b.minX - p.getX(), b.minY - p.getY(), b.minZ - p.getZ()};
    double[] max = {b.maxX - p.getX(), b.maxY - p.getY(), b.maxZ - p.getZ()};
    for (int i = 0; i < 3; i++) if (i != axis && (min[i] > 1e-5 || max[i] < 1 - 1e-5)) return false;
    return NORMALS[face][axis] < 0 ? min[axis] <= 1e-5 : max[axis] >= 1 - 1e-5;
  }

  /** Intersect the rotated decal with block-face tiles, excluding mere edge contact. */
  static List<BlockPos> support(Placement p) {
    double[][] q = p.quad();
    int[] n = NORMALS[p.face];
    int axis = p.face <= 2 ? 1 : p.face <= 4 ? 2 : 0;
    int a = (axis + 1) % 3, b = (axis + 2) % 3;
    double minA = Double.POSITIVE_INFINITY, minB = minA, maxA = -minA, maxB = -minA;
    for (double[] v : q) {
      minA = Math.min(minA, v[a]);
      maxA = Math.max(maxA, v[a]);
      minB = Math.min(minB, v[b]);
      maxB = Math.max(maxB, v[b]);
    }
    int plane = (int) Math.floor(q[0][axis] - n[axis] * .02);
    List<BlockPos> result = new ArrayList<>();
    for (int x = (int) Math.floor(minA + 1e-6); x < Math.ceil(maxA - 1e-6); x++)
      for (int y = (int) Math.floor(minB + 1e-6); y < Math.ceil(maxB - 1e-6); y++) {
        double[][] tile = {{x, y}, {x + 1, y}, {x + 1, y + 1}, {x, y + 1}};
        double[][] rect = new double[4][2];
        for (int i = 0; i < 4; i++) {
          rect[i][0] = q[i][a];
          rect[i][1] = q[i][b];
        }
        if (!overlap(rect, tile)) continue;
        int[] c = new int[3];
        c[axis] = plane;
        c[a] = x;
        c[b] = y;
        result.add(new BlockPos(c[0], c[1], c[2]));
      }
    return result;
  }

  static boolean overlap(double[][] a, double[][] b) {
    for (double[][] polygon : new double[][][] {a, b})
      for (int i = 0; i < 2; i++) {
        double nx = polygon[i + 1][1] - polygon[i][1], ny = polygon[i][0] - polygon[i + 1][0];
        double amin = Double.POSITIVE_INFINITY, amax = -amin, bmin = amin, bmax = -amin;
        for (double[] p : a) {
          double d = p[0] * nx + p[1] * ny;
          amin = Math.min(amin, d);
          amax = Math.max(amax, d);
        }
        for (double[] p : b) {
          double d = p[0] * nx + p[1] * ny;
          bmin = Math.min(bmin, d);
          bmax = Math.max(bmax, d);
        }
        if (amax <= bmin + 1e-8 || bmax <= amin + 1e-8) return false;
      }
    return true;
  }

  static final int[][] NORMALS = {
    {0, 0, 0}, {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}
  };

  static float f(Proto p, int field) {
    return Float.intBitsToFloat((int) p.num(field));
  }

  static final class Definition {
    final int id, duration, color;
    final double width, height, offsetX, offsetY;
    final boolean canCover;
    final String resource, name;

    Definition(JsonObject j) {
      id = j.get("id").getAsInt();
      color =
          j.has("particleColor") && !j.get("particleColor").isJsonNull()
              ? Integer.parseInt(j.get("particleColor").getAsString(), 16)
              : 0xffffff;
      name = j.has("name") && !j.get("name").isJsonNull() ? j.get("name").getAsString() : "Spray " + id;
      resource = j.get("resource").getAsString();
      width = value(j, "width", 1);
      height = value(j, "height", 1);
      offsetX = value(j, "offsetX", 0);
      offsetY = value(j, "offsetY", 0);
      int ticks = (int) value(j, "durationTicks", value(j, "duration", 600));
      duration = ticks < 0 ? 600 : ticks;
      canCover = j.has("canCover") && j.get("canCover").getAsBoolean();
      if (width <= 0
          || height <= 0
          || width > 16
          || height > 16
          || Math.abs(offsetX) > 16
          || Math.abs(offsetY) > 16) throw new IllegalArgumentException("Spray bounds");
    }

    private static double value(JsonObject j, String k, double fallback) {
      return !j.has(k) || j.get(k).isJsonNull() ? fallback : j.get(k).getAsDouble();
    }
  }

  static final class Placement {
    final UUID owner;
    final int id, face, cap;
    final float x, y, z, rotation;
    int depth = 1;
    long expires;
    Definition definition;
    List<BlockPos> support = Collections.emptyList();

    Placement(UUID owner, int id, float x, float y, float z, int face, float rotation, int cap) {
      this.owner = owner;
      this.id = id;
      this.x = x;
      this.y = y;
      this.z = z;
      this.face = face;
      this.rotation = rotation % 360;
      this.cap = cap;
    }

    static Placement read(Proto p) throws IOException {
      Proto v = p.msg(3);
      float x = f(v, 1), y = f(v, 2), z = f(v, 3), r = f(p, 5);
      int face = (int) p.num(4), cap = (int) p.num(6);
      if (!p.has(1)
          || !p.has(3)
          || face < 1
          || face > 6
          || cap < 1
          || cap > 256
          || !Float.isFinite(x)
          || !Float.isFinite(y)
          || !Float.isFinite(z)
          || !Float.isFinite(r)
          || Math.abs(x) > 30000000
          || Math.abs(z) > 30000000
          || Math.abs(y) > 4096) return null;
      return new Placement(p.msg(1).uuid(), (int) p.num(2), x, y, z, face, r, cap);
    }

    double[][] quad() {
      return quad(true);
    }

    double[][] quad(boolean offsets) {
      double w = definition.width,
          h = definition.height,
          ox = offsets ? definition.offsetX : 0,
          oy = offsets ? definition.offsetY : 0;
      double[][] result = {{ox, oy + h, 0}, {ox + w, oy + h, 0}, {ox + w, oy, 0}, {ox, oy, 0}};
      for (double[] v : result) {
        v[0] -= .5;
        v[1] -= .5;
        v[2] -= .5;
        rotate(v, 2, rotation + (face > 2 ? 180 : 0));
        if (face > 2) rotate(v, 1, 180 - new double[] {0, 0, 0, 180, 0, 90, 270}[face]);
        else {
          rotate(v, 1, 180);
          rotate(v, 0, -90 * NORMALS[face][1]);
        }
        v[0] += x + .5 - (1 - depth * .001) * NORMALS[face][0];
        v[1] += y + .5 - (1 - depth * .001) * NORMALS[face][1];
        v[2] += z + .5 - (1 - depth * .001) * NORMALS[face][2];
      }
      return result;
    }

    private static void rotate(double[] v, int axis, double degrees) {
      int a = (axis + 1) % 3, b = (axis + 2) % 3;
      double c = Math.cos(Math.toRadians(degrees)), s = Math.sin(Math.toRadians(degrees));
      double x = v[a], y = v[b];
      v[a] = c * x - s * y;
      v[b] = s * x + c * y;
    }

    /**
     * Distance along the ray to this spray's rectangle (without its offsets, as Lunar's Remove Spray tests it), or
     * -1 for a miss. The look vector is a unit vector.
     */
    double rayHit(double ex, double ey, double ez, double lx, double ly, double lz) {
      double[][] q = quad(false);
      double[] u = sub(q[1], q[0]), v = sub(q[3], q[0]), n = cross(u, v);
      double denom = n[0] * lx + n[1] * ly + n[2] * lz;
      if (Math.abs(denom) < 1e-9) return -1;
      double[] w = {q[0][0] - ex, q[0][1] - ey, q[0][2] - ez};
      double t = (n[0] * w[0] + n[1] * w[1] + n[2] * w[2]) / denom;
      if (t < 0) return -1;
      double[] hit = {ex + lx * t - q[0][0], ey + ly * t - q[0][1], ez + lz * t - q[0][2]};
      double a = dot(hit, u) / dot(u, u), b = dot(hit, v) / dot(v, v);
      return a >= 0 && a <= 1 && b >= 0 && b <= 1 ? t : -1;
    }

    private static double[] sub(double[] a, double[] b) {
      return new double[] {a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    private static double[] cross(double[] a, double[] b) {
      return new double[] {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    private static double dot(double[] a, double[] b) {
      return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    boolean samePosition(Placement p) {
      return owner.equals(p.owner)
          && Float.compare(x, p.x) == 0
          && Float.compare(y, p.y) == 0
          && Float.compare(z, p.z) == 0;
    }
  }

  /** Deterministic lifetime/FIFO bookkeeping, independent of Minecraft and wall-clock time. */
  static final class State {
    final List<Placement> items = new ArrayList<>();
    long time;

    /** The overlap layer {@code p} takes: one above the highest same-face spray it overlaps. */
    int depthFor(Placement p) {
      int depth = 1;
      int axis = p.face <= 2 ? 1 : p.face <= 4 ? 2 : 0, a = (axis + 1) % 3, b = (axis + 2) % 3;
      for (Placement old : items)
        if (old.face == p.face) {
          double[][] q = p.quad(), r = old.quad(), u = new double[4][2], v = new double[4][2];
          if (Math.abs(q[0][axis] - r[0][axis]) > .02) continue;
          for (int i = 0; i < 4; i++) {
            u[i][0] = q[i][a];
            u[i][1] = q[i][b];
            v[i][0] = r[i][a];
            v[i][1] = r[i][b];
          }
          if (overlap(u, v)) depth = Math.max(depth, old.depth + 1);
        }
      return depth;
    }

    /** Adds a spray unless it would stack above 8; the owner's oldest go first when they're at {@code cap}. */
    void add(Placement p, int duration, int cap) {
      p.depth = depthFor(p);
      if (p.depth > 8) return;
      int count = 0;
      for (Placement old : items) if (old.owner.equals(p.owner)) count++;
      for (Iterator<Placement> it = items.iterator(); it.hasNext() && count >= cap; )
        if (it.next().owner.equals(p.owner)) {
          it.remove();
          count--;
        }
      p.expires = time + duration;
      items.add(p);
    }

    void remove(Placement p) {
      items.removeIf(p::samePosition);
    }

    void removePlayer(UUID p) {
      items.removeIf(item -> item.owner.equals(p));
    }

    void tick() {
      time++;
      items.removeIf(p -> p.expires <= time);
    }

    void clear() {
      items.clear();
      time = 0;
    }
  }

  private static final class Pending {
    final World world;
    final Placement placement;
    final boolean remove;

    Pending(World world, Placement placement, boolean remove) {
      this.world = world;
      this.placement = placement;
      this.remove = remove;
    }
  }
}
