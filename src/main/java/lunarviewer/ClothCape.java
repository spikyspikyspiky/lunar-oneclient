package lunarviewer;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import org.lwjgl.opengl.GL11;

/**
 * Lunar's cloth cloak ({@code v.b.b}): a 5x8 point grid stepped as its cloth thread does, in floats with JOML's
 * arithmetic, and drawn as the single triangle strip its renderer ({@code v.b.b.e}) emits. {@code lunarDiff} compares
 * the simulation and the strip with Lunar's own classes.
 */
public final class ClothCape {
  private static final Map<UUID, Simulation> states = new HashMap<>();
  private static Object world;

  public static void clear() {
    states.clear();
    world = null;
  }

  /**
   * Every client tick: keeps each cloth cape's simulation running while its wearer is in the world, as Lunar's
   * background cloth thread does; {@link Simulation#update} skips a cape that hasn't been drawn for 5 s.
   */
  static void tick() {
    Minecraft mc = Minecraft.getInstance();
    if (world != mc.world) { states.clear(); world = mc.world; }
    if (mc.world == null) return;
    for (Map.Entry<UUID, List<Equipped>> player : Viewer.cosmetics.entrySet()) {
      net.minecraft.entity.living.player.PlayerEntity entity = mc.world.getPlayer(player.getKey());
      List<Equipped> shown = Viewer.visible(player.getKey());
      boolean cloth = entity instanceof ClientPlayerEntity && shown != null && shown.stream().anyMatch(item -> shows(entity, item));
      if (cloth) step(states.computeIfAbsent(player.getKey(), id -> new Simulation(System.nanoTime() / 1000000L)), (ClientPlayerEntity) entity);
      else states.remove(player.getKey());
    }
    states.keySet().retainAll(Viewer.cosmetics.keySet());
  }

  /** Whether this cloak draws as cloth: its own Cloth Cloak option, unless Show Cloth Cloaks is off (for everyone). */
  static boolean shows(net.minecraft.entity.Entity player, Equipped item) {
    return DrawRules.cloth(item.settings, DrawRules.Settings.current());
  }

  /**
   * Sets the simulation's inputs from the wearer, as Lunar's renderer does each frame ({@code v.b.b.e.b}: the velocity
   * in blocks per second turned by -body yaw, times 0.06, in floats), then runs the cloth thread's wake-ups up to now.
   */
  private static void step(Simulation s, ClientPlayerEntity player) {
    float vx = (float) ((player.x - player.prevX) * 20), vy = (float) ((player.y - player.prevY) * 20),
        vz = (float) ((player.z - player.prevZ) * 20);
    float angle = (float) Math.toRadians(-player.bodyYaw), sin = (float) Math.sin(angle), cos = (float) Math.cos(angle);
    s.input(vx * cos - vz * sin, vy, vx * sin + vz * cos, player.isSneaking());
    s.run(System.nanoTime() / 1000000L);
  }

  /**
   * Player layer matrix, before vanilla cape sway; the caller may attach an emote body delta first.
   */
  public static void render(
      ClientPlayerEntity player, Assets.Texture texture, float partial, float scale) {
    Minecraft mc = Minecraft.getInstance();
    if (world != mc.world) {
      states.clear();
      world = mc.world;
    }
    long now = System.nanoTime() / 1000000L;
    Simulation s = states.computeIfAbsent(player.getUuid(), id -> new Simulation(now));
    s.rendered = now;
    step(s, player);
    draw(() -> Assets.bind(texture.step()), s, player.isSneaking(), player.getArmor(2) != null);
  }

  /**
   * The cloth cloak's draw from the player model's space ({@code v.b.b.e.a} and {@code .b} on 1.8): {@code bind} its
   * texture, Lunar's {@code lunar_cloth_cloak} state, the cloak's attachment for a wearer {@code sneaking} or wearing a
   * {@code chestplate}, then the strip of {@code s}. The state and matrix come back after.
   */
  static void draw(Runnable bind, Simulation s, boolean sneaking, boolean chestplate) {
    bind.run();
    GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
    GL11.glPushMatrix();
    GL11.glMatrixMode(GL11.GL_TEXTURE);
    GL11.glPushMatrix();
    GL11.glMatrixMode(GL11.GL_MODELVIEW);
    try {
      GL11.glEnable(GL11.GL_TEXTURE_2D);
      // Lunar's lunar_cloth_cloak (pipeline te): no blending, alpha GREATER 0.1, culling on (in whatever cull face is
      // set), smooth shading, normals as they come; its strip winds counter-clockwise around the outward normals
      // (GL's default front face).
      GL11.glDisable(GL11.GL_BLEND);
      GL11.glEnable(GL11.GL_ALPHA_TEST);
      GL11.glAlphaFunc(GL11.GL_GREATER, .1F);
      GL11.glEnable(GL11.GL_CULL_FACE);
      GL11.glShadeModel(GL11.GL_SMOOTH);
      GL11.glColor4f(1, 1, 1, 1);
      // Native cloth uses meters independently of ModelPart's pixel scale. Lunar's 1.8 layer (v.b.b.e.a) applies
      // RY180 RZ180 T(0, 0, -.15), the cape part's postRender, R(0, 180, 180) and T(0, -.03, -.15). Both 180-degree
      // pairs are RX180 and cancel, leaving T(0, -.03 - pivotY / 16, 0); 1.8's cape pivot Y is 2 while sneaking.
      GL11.glTranslated(0, -.03 - (sneaking ? .125 : 0), 0);
      if (chestplate) GL11.glTranslated(0, 0, .08);
      GL11.glTranslated(.08, .635, .14);
      GL11.glRotated(2.76, 1, 0, 0);
      if (sneaking) {
        GL11.glRotated(30, 1, 0, 0);
        GL11.glTranslated(0, .19, .21);
      }
      GL11.glScaled(1.5, 1.5, 1.5);
      GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
      s.strip((p, u, v, n) -> {
        GL11.glNormal3f(n.x, n.y, n.z);
        GL11.glTexCoord2f(u, v);
        GL11.glVertex3f(p.x, p.y, p.z);
      });
      GL11.glEnd();
    } finally {
      GL11.glMatrixMode(GL11.GL_TEXTURE);
      GL11.glPopMatrix();
      GL11.glMatrixMode(GL11.GL_MODELVIEW);
      GL11.glPopMatrix();
      GL11.glPopAttrib();
    }
  }

  /**
   * A float vector with JOML's arithmetic, as Lunar's cloth uses: JOML's {@code fma} is {@code a * b + c} unless
   * {@code joml.useMathFma} is set, which Lunar's launcher doesn't.
   */
  static final class V {
    float x, y, z;

    V(float x, float y, float z) {
      this.x = x;
      this.y = y;
      this.z = z;
    }

    V(V v) {
      this(v.x, v.y, v.z);
    }

    V add(V v) {
      x += v.x;
      y += v.y;
      z += v.z;
      return this;
    }

    V sub(V v) {
      x -= v.x;
      y -= v.y;
      z -= v.z;
      return this;
    }

    V mul(float n) {
      x *= n;
      y *= n;
      z *= n;
      return this;
    }

    float lengthSquared() {
      return x * x + (y * y + z * z);
    }

    float length() {
      return (float) Math.sqrt(lengthSquared());
    }

    V normalize() {
      return mul(1.0F / (float) Math.sqrt(lengthSquared()));
    }

    /** {@code this = this x v}. */
    V cross(V v) {
      float rx = y * v.z + -z * v.y, ry = z * v.x + -x * v.z, rz = x * v.y + -y * v.x;
      x = rx;
      y = ry;
      z = rz;
      return this;
    }
  }

  /** A grid point ({@code v.b.b.b}): Verlet position, the previous one, its normal; the two top corners are pinned. */
  static final class Point {
    final V pos, previous, normal = new V(0, 0, 1);
    boolean locked;

    Point(V start) {
      pos = new V(start);
      previous = new V(start);
    }

    void force(V f) {
      if (!locked) pos.add(f);
    }

    void integrate(float damping) {
      if (locked) return;
      V velocity = new V(pos).sub(previous).mul(damping);
      V before = new V(pos);
      pos.add(velocity);
      previous.x = before.x;
      previous.y = before.y;
      previous.z = before.z;
    }

    /** The normal from its grid neighbours, flipped where Lunar flips it. */
    void normal(Point side, Point vertical, boolean flip) {
      V a = new V(side.pos).sub(pos), n = new V(vertical.pos).sub(pos).cross(a);
      if (flip) n.mul(-1);
      if (n.lengthSquared() < 1.0E-6F) {
        n.x = 0;
        n.y = 0;
        n.z = 1;
      }
      n.normalize();
      normal.x = n.x;
      normal.y = n.y;
      normal.z = n.z;
    }

    void collision(boolean crouching) {
      if (locked) return;
      box(-.29F, .29F, -1.8F, crouching ? .11F : 1.8F, -.3F, -.016F);
      box(-.35F, .35F, -1.5F, -.5F, -.15F, .15F);
    }

    /** Inside the box, moves to its nearest face. */
    private void box(float x0, float x1, float y0, float y1, float z0, float z1) {
      if (!(pos.x >= x0 && pos.x <= x1 && pos.y >= y0 && pos.y <= y1 && pos.z >= z0 && pos.z <= z1)) return;
      float[] distance = {pos.x - x0, x1 - pos.x, pos.y - y0, y1 - pos.y, pos.z - z0, z1 - pos.z};
      int side = 0;
      float least = distance[0];
      for (int i = 1; i < 6; i++)
        if (distance[i] < least) {
          least = distance[i];
          side = i;
        }
      switch (side) {
        case 0 -> pos.x = x0;
        case 1 -> pos.x = x1;
        case 2 -> pos.y = y0;
        case 3 -> pos.y = y1;
        case 4 -> pos.z = z0;
        default -> pos.z = z1;
      }
    }
  }

  /** A distance constraint ({@code v.b.b.c}). */
  static final class Link {
    final Point a, b;
    final float length;

    Link(Point a, Point b, float length) {
      this.a = a;
      this.b = b;
      this.length = length;
    }

    void solve() {
      V delta = new V(b.pos).sub(a.pos);
      float len = delta.length();
      if (len == 0) return;
      V half = new V(delta).mul(.5F * ((len - length) / len) * 1.0F);
      if (!a.locked) a.pos.add(half);
      if (!b.locked) b.pos.sub(half);
    }
  }

  /** Receives the strip's vertices: position, texture coordinates, normal. */
  interface StripVertex {
    void vertex(V position, float u, float v, V normal);
  }

  /**
   * Lunar's cloth simulation ({@code v.b.b.a}). The renderer sets the inputs and the drawn time each frame; Lunar's cloth
   * thread calls {@link #update} every 10 ms, which here {@link #run} does from the client thread.
   */
  static final class Simulation {
    final Point[][] points = new Point[5][8];
    final List<Link> links = new ArrayList<>();
    /** The renderer's inputs: the turned velocity times 0.06 (Lunar's AtomicDoubles) and the crouch flag. */
    double inputX, inputY, inputZ;
    boolean crouchInput;
    /** When the cape was last drawn; the time of the last step; when the crouch flag last changed. */
    long rendered, lastUpdate, crouchChanged;
    boolean crouching;
    /** The cloth thread's last wake-up, for {@link #run}. */
    long woke;

    Simulation(long now) {
      rendered = lastUpdate = woke = now;
      crouchChanged = now - 100;
      float y = -.4F;
      for (int j = 0; j < 8; j++) {
        float x = -.25F;
        for (int i = 0; i < 5; i++) {
          float z = 5.0E-7F * (float) Math.sin((float) i * 1.2F + (float) j * .5F);
          points[i][j] = new Point(new V(x, y, z));
          x += .1F;
        }
        y += .1F;
      }
      points[0][0].locked = true;
      points[4][0].locked = true;
      for (int i = 0; i < 5; i++)
        for (int j = 0; j < 8; j++) {
          Point p = points[i][j];
          if (i < 4) links.add(new Link(p, points[i + 1][j], .1F));
          if (j < 7) links.add(new Link(p, points[i][j + 1], .1F));
          if (i < 4 && j < 7) links.add(new Link(points[i][j], points[i + 1][j + 1], .14141999F));
          if (i > 0 && j < 7) links.add(new Link(points[i][j], points[i - 1][j + 1], .14141999F));
        }
    }

    /** The renderer's inputs ({@code v.b.b.e.b}): velocity in blocks per second turned by -body yaw, and crouching. */
    void input(float x, float y, float z, boolean crouch) {
      inputX = x * .06F;
      inputY = y * .06F;
      inputZ = z * .06F;
      crouchInput = crouch;
    }

    /** The cloth thread's wake-ups (every 10 ms) up to {@code now}. */
    void run(long now) {
      while (now - woke >= 10) {
        woke += 10;
        update(woke);
      }
    }

    /** One wake-up of Lunar's cloth thread ({@code cbb}) at {@code now}. */
    void update(long now) {
      if (now - rendered > 5000) return;
      long elapsed = now - lastUpdate;
      if (elapsed < 10) return;
      float scale = (float) ((double) elapsed / 10.0);
      V velocity = new V((float) -inputX, (float) inputY, (float) inputZ).mul(.1F).mul(scale);
      if (velocity.length() > .2F) velocity.normalize().mul(.2F);
      float damping = .95F;
      if (crouching != crouchInput) {
        crouching = crouchInput;
        crouchChanged = now;
        if (crouching && velocity.length() <= 1.0E-4F) crouchImpulse();
      }
      if (now - crouchChanged < 100L) damping = .75F;
      float dt = .015F;
      boolean crouch = crouchInput;
      for (int pass = 0; pass < 2; pass++) {
        for (int i = 0; i < 5; i++)
          for (int j = 0; j < 8; j++) {
            Point p = points[i][j];
            p.force(new V(velocity).mul(dt));
            p.force(gravity(crouch, dt));
            p.force(wind(velocity, i, j, now, dt));
            p.integrate(damping);
            p.collision(crouch);
            p.normal(i > 0 ? points[i - 1][j] : points[i + 1][j], j > 0 ? points[i][j - 1] : points[i][j + 1],
                i > 0 && j > 0 || i == 0 && j == 0);
          }
        for (Link link : links) link.solve();
      }
      lastUpdate = now;
    }

    private static V gravity(boolean crouch, float dt) {
      float angle = (float) Math.toRadians(crouch ? -30.0 : 0.0), g = .02F;
      V v = new V(0, 0, 0);
      v.y += g * (float) Math.cos(angle);
      v.z += g * (float) Math.sin(angle);
      return v.mul(dt);
    }

    private static V wind(V velocity, int i, int j, long now, float dt) {
      float time = (float) (now % 180000L) / 1000.0F, speed = velocity.length();
      float frequency = 2.0F * (1.0F + speed * 4.0F), spread = .3F * (1.0F + speed * 4.0F);
      float strength = 2.0E-4F * (1.0F + speed) * (3.0F + speed * 4000.0F);
      float phase = (float) j * spread + time * frequency + (float) i * .3F;
      return new V(0, 0, strength * (float) Math.sin(phase)).mul(dt);
    }

    /** Crouching while still flicks the cloth back ({@code cbc}). */
    private void crouchImpulse() {
      for (int i = 0; i < 5; i++)
        for (int j = 0; j < 8; j++) {
          V v = new V(0, 0, 0);
          v.z += 4.5F * (float) Math.sin((float) Math.toRadians(j == 5 ? 0.0 : -30.0));
          points[i][j].force(v.mul(.015F));
        }
    }

    /**
     * The renderer's vertex stream, one triangle strip: each run starts with its first vertex twice and ends with its
     * last twice, so runs join with degenerate triangles. The runs are {@code v.b.b.e}'s builders in its order: the
     * front 1/32 out along the normals, the back, both sides, the bottom and top edges, on the 22x17 atlas.
     */
    void strip(StripVertex out) {
      StripVertex[] last = new StripVertex[1];
      V[] held = new V[2];
      float[] heldUv = new float[2];
      boolean[] first = {true};
      StripVertex emit = (p, u, v, n) -> {
        out.vertex(p, u, v, n);
        if (first[0]) {
          out.vertex(p, u, v, n);
          first[0] = false;
        }
        held[0] = p;
        held[1] = n;
        heldUv[0] = u;
        heldUv[1] = v;
      };
      Runnable split = () -> {
        if (held[0] != null) {
          out.vertex(held[0], heldUv[0], heldUv[1], held[1]);
          held[0] = null;
          first[0] = true;
        }
      };
      front(emit, split);
      back(emit, split);
      side(emit, split, 4, 3, 0, 1 / 22F, false);
      side(emit, split, 0, 1, .5F, .54545456F, true);
      edge(emit, split, 7, 6, .5F, .95454544F, 0, .05882353F);
      edge(emit, split, 0, 1, .045454547F, .5F, 0, .05882353F);
    }

    /** Lunar's linear map of {@code i} from [0, n] to [a, b] ({@code util.at.c}). */
    private static float map(int i, float n, float a, float b) {
      return ((float) i - 0F) / (n - 0F) * (b - a) + a;
    }

    private V offset(Point p) {
      return new V(p.pos).add(new V(p.normal).mul(.03125F));
    }

    private void front(StripVertex out, Runnable split) {
      for (int j = 0; j < 7; j++) {
        split.run();
        for (int i = 0; i < 5; i++) {
          Point a = points[4 - i][j], b = points[4 - i][j + 1];
          float u = map(i, 4, .045454547F, .5F), v0 = map(j, 7, .05882353F, 1), v1 = map(j + 1, 7, .05882353F, 1);
          out.vertex(offset(b), u, v1, b.normal);
          out.vertex(offset(a), u, v0, a.normal);
        }
        split.run();
      }
    }

    private void back(StripVertex out, Runnable split) {
      for (int j = 0; j < 7; j++) {
        split.run();
        for (int i = 0; i < 5; i++) {
          Point a = points[4 - i][j], b = points[4 - i][j + 1];
          float u = map(i, 4, 1, .54545456F), v0 = map(j, 7, .05882353F, 1), v1 = map(j + 1, 7, .05882353F, 1);
          out.vertex(a.pos, u, v0, new V(a.normal).mul(-1));
          out.vertex(b.pos, u, v1, new V(b.normal).mul(-1));
        }
        split.run();
      }
    }

    /** A side column ({@code i} 4 or 0), its normals pointing away from the next column in. */
    private void side(StripVertex out, Runnable split, int i, int inner, float u0, float u1, boolean outerFirst) {
      split.run();
      for (int j = 0; j < 8; j++) {
        Point p = points[i][j];
        float v = map(j, 7, .05882353F, 1);
        V n = new V(p.pos).sub(points[inner][j].pos).normalize();
        if (outerFirst) {
          out.vertex(offset(p), u0, v, n);
          out.vertex(p.pos, u1, v, n);
        } else {
          out.vertex(p.pos, u0, v, n);
          out.vertex(offset(p), u1, v, n);
        }
      }
      split.run();
    }

    /** The bottom ({@code j} 7) or top (0) edge, its normals pointing away from the next row in. */
    private void edge(StripVertex out, Runnable split, int j, int inner, float u0, float u1, float v0, float v1) {
      split.run();
      for (int i = 0; i < 5; i++) {
        Point p = points[i][j];
        float u = map(i, 4, u1, u0);
        V n = new V(p.pos).sub(points[i][inner].pos).normalize();
        if (j == 7) {
          out.vertex(offset(p), u, v0, n);
          out.vertex(p.pos, u, v1, n);
        } else {
          out.vertex(p.pos, u, v0, n);
          out.vertex(offset(p), u, v1, n);
        }
      }
      split.run();
    }
  }
}
