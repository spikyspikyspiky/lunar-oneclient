package lunarviewer;

import com.google.gson.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.entity.Entity;
import net.minecraft.util.*;
import net.minecraft.world.World;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;

/** Receive-only spray placements. All world and GL work runs on the client thread. */
public final class LunarSprays {
  private static final Map<Integer, Definition> catalog = new ConcurrentHashMap<>();
  private static final Map<Integer, ResourceLocation> textures = new ConcurrentHashMap<>();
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
  private static boolean initialized;

  public static synchronized void initialize() {
    if (initialized) return;
    initialized = true;
    try (Reader r =
        new InputStreamReader(
            LunarSprays.class.getResourceAsStream("/assets/lunarviewer/sprays.json"),
            StandardCharsets.UTF_8)) {
      for (JsonElement e : new JsonParser().parse(r).getAsJsonArray()) {
        Definition d = new Definition(e.getAsJsonObject());
        catalog.put(d.id, d);
      }
    } catch (Exception e) {
      System.err.println("[LunarViewer] Spray catalog: " + e.getClass().getSimpleName());
    }
  }

  public static void use(Proto message) {
    try {
      Placement p = Placement.read(message);
      if (p != null) pending.add(new Pending(Minecraft.getMinecraft().theWorld, p, false));
    } catch (IOException ignored) {
    }
  }

  public static void remove(Proto message) {
    try {
      Proto v = message.msg(2);
      Placement p = new Placement(message.msg(1).uuid(), 0, f(v, 1), f(v, 2), f(v, 3), 1, 0, 1);
      pending.add(new Pending(Minecraft.getMinecraft().theWorld, p, true));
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

  public static void tick() {
    World current = Minecraft.getMinecraft().theWorld;
    if (world != current) {
      state.clear();
      world = current;
    }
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
      Definition d = catalog.get(p.id);
      if (d == null) continue;
      p.definition = d;
      p.support = support(p);
      if (p.support.isEmpty() || !valid(p)) continue;
      state.add(p, d.duration);
      if (state.items.contains(p)) placementEffects(p);
      request(d);
    }
    state.tick();
    for (Iterator<Placement> it = state.items.iterator(); it.hasNext(); )
      if (!valid(it.next())) it.remove();
  }

  private static void placementEffects(Placement p) {
    for (Puff puff : puffs(p, java.util.concurrent.ThreadLocalRandom.current()))
      Minecraft.getMinecraft()
          .effectRenderer
          .addEffect(new SprayPuff(world, puff, p.definition.color));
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

  private static final class SprayPuff extends net.minecraft.client.particle.EntitySnowShovelFX {
    SprayPuff(World world, Puff p, int color) {
      super(
          world,
          p.position[0],
          p.position[1],
          p.position[2],
          p.velocity[0],
          p.velocity[1],
          p.velocity[2]);
      setRBGColorF(
          ((color >>> 16) & 255) / 255f, ((color >>> 8) & 255) / 255f, (color & 255) / 255f);
      particleGravity = 0;
      particleMaxAge = p.lifetime;
    }
  }

  private static void request(Definition d) {
    if (!requested.add(d.id)) return;
    loader.execute(
        () -> {
          try {
            ImageIO.scanForPlugins();
            BufferedImage image =
                ImageIO.read(new ByteArrayInputStream(AssetFiles.read(d.hash, 8 * 1024 * 1024)));
            if (image == null) throw new IOException("Unsupported spray image");
            Minecraft.getMinecraft()
                .addScheduledTask(
                    () ->
                        textures.put(
                            d.id,
                            Minecraft.getMinecraft()
                                .getTextureManager()
                                .getDynamicTextureLocation(
                                    "lunar_spray_" + d.id, new DynamicTexture(image))));
          } catch (Exception e) {
            requested.remove(d.id);
            System.err.println("[LunarViewer] Spray " + d.id + ": " + e.getClass().getSimpleName());
          }
        });
  }

  /** Called from RenderWorldLastEvent; the incoming modelview already includes camera rotation. */
  public static void render(float partial) {
    Minecraft mc = Minecraft.getMinecraft();
    if (world == null || world != mc.theWorld || state.items.isEmpty()) return;
    Entity camera = mc.getRenderViewEntity();
    if (camera == null) return;
    double cx = camera.lastTickPosX + (camera.posX - camera.lastTickPosX) * partial;
    double cy = camera.lastTickPosY + (camera.posY - camera.lastTickPosY) * partial;
    double cz = camera.lastTickPosZ + (camera.posZ - camera.lastTickPosZ) * partial;
    GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
    try {
      GL13.glActiveTexture(OpenGlHelper.lightmapTexUnit);
      GL11.glEnable(GL11.GL_TEXTURE_2D);
      GL13.glActiveTexture(OpenGlHelper.defaultTexUnit);
      GL11.glEnable(GL11.GL_TEXTURE_2D);
      GL11.glEnable(GL11.GL_BLEND);
      GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
      GL11.glDisable(GL11.GL_LIGHTING);
      GL11.glDisable(GL11.GL_CULL_FACE);
      GL11.glEnable(GL11.GL_DEPTH_TEST);
      GL11.glDepthMask(false);
      GL11.glEnable(GL11.GL_ALPHA_TEST);
      GL11.glAlphaFunc(GL11.GL_GREATER, 1f / 255f);
      GL11.glColor4f(1, 1, 1, 1);
      for (Placement p : state.items) {
        ResourceLocation texture = textures.get(p.id);
        if (texture == null) continue;
        double[][] q = p.quad();
        int[] normal = NORMALS[p.face];
        BlockPos lightPos =
            new BlockPos(q[0][0] + normal[0], q[0][1] + normal[1], q[0][2] + normal[2]);
        int light = world.getCombinedLight(lightPos, 0);
        OpenGlHelper.setLightmapTextureCoords(
            OpenGlHelper.lightmapTexUnit, light & 65535, light >>> 16);
        // Raw binding is restored by glPopAttrib without invalidating Minecraft's texture cache.
        GL11.glBindTexture(
            GL11.GL_TEXTURE_2D, mc.getTextureManager().getTexture(texture).getGlTextureId());
        GL11.glBegin(GL11.GL_QUADS);
        for (int i = 0; i < 4; i++) {
          GL11.glTexCoord2d(i == 1 || i == 2 ? 1 : 0, i < 2 ? 1 : 0);
          GL11.glVertex3d(q[i][0] - cx, q[i][1] - cy, q[i][2] - cz);
        }
        GL11.glEnd();
      }
    } finally {
      GL11.glPopAttrib();
    }
  }

  private static boolean valid(Placement p) {
    for (BlockPos pos : p.support) {
      if (!world.isBlockLoaded(pos)) return false;
      Block block = world.getBlockState(pos).getBlock();
      if (block.getRenderType() == -1 || world.isAirBlock(pos)) return false;
      if (!p.definition.canCover) {
        if (!block.isOpaqueCube() || !block.isFullCube()) return false;
      } else {
        AxisAlignedBB box = block.getCollisionBoundingBox(world, pos, world.getBlockState(pos));
        if (box == null || !fullFace(box, pos, p.face)) return false;
      }
    }
    return true;
  }

  private static boolean fullFace(AxisAlignedBB b, BlockPos p, int face) {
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
    final String hash;

    Definition(JsonObject j) {
      id = j.get("id").getAsInt();
      color =
          j.has("particleColor")
              ? Integer.parseInt(j.get("particleColor").getAsString(), 16)
              : 0xffffff;
      hash = j.get("hash").getAsString();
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
      double w = definition.width,
          h = definition.height,
          ox = definition.offsetX,
          oy = definition.offsetY;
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

    void add(Placement p, int duration) {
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
          if (overlap(u, v)) p.depth = Math.max(p.depth, old.depth + 1);
        }
      if (p.depth > 8) return;
      int count = 0;
      for (Placement old : items) if (old.owner.equals(p.owner)) count++;
      for (Iterator<Placement> it = items.iterator(); it.hasNext() && count >= p.cap; )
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
