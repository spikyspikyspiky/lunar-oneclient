package lunarviewer;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import org.lwjgl.opengl.GL11;

/** Native Lunar cloth grid and constraints, advanced on the render thread at 10ms steps. */
public final class ClothCape {
  private static final Map<UUID, Simulation> states = new HashMap<>();
  private static Object world;

  public static void clear() {
    states.clear();
    world = null;
  }

  /**
   * Player layer matrix, before vanilla cape sway; the caller may attach an emote body delta first.
   */
  public static void render(
      AbstractClientPlayer player, Assets.Texture texture, float partial, float scale) {
    Minecraft mc = Minecraft.getMinecraft();
    if (world != mc.theWorld) {
      states.clear();
      world = mc.theWorld;
    }
    long now = System.nanoTime() / 1000000L;
    states.values().removeIf(s -> now - s.seen > 5000);
    Simulation s = states.computeIfAbsent(player.getUniqueID(), id -> new Simulation());
    s.seen = now;
    double angle = Math.toRadians(-player.renderYawOffset),
        c = Math.cos(angle),
        sin = Math.sin(angle);
    double vx = (player.posX - player.lastTickPosX) * 20,
        vz = (player.posZ - player.lastTickPosZ) * 20;
    s.advance(
        now,
        (vx * c - vz * sin) * .06,
        (player.posY - player.lastTickPosY) * 1.2,
        (vx * sin + vz * c) * .06,
        player.isSneaking());
    mc.getTextureManager().bindTexture(texture.location);
    GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
    GL11.glPushMatrix();
    GL11.glMatrixMode(GL11.GL_TEXTURE);
    GL11.glPushMatrix();
    GL11.glScalef(1, 1f / texture.animation.rows, 1);
    GL11.glTranslatef(0, texture.animation.frame(Viewer.ticks), 0);
    GL11.glMatrixMode(GL11.GL_MODELVIEW);
    try {
      GL11.glEnable(GL11.GL_TEXTURE_2D);
      GL11.glEnable(GL11.GL_BLEND);
      GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
      GL11.glDisable(GL11.GL_CULL_FACE);
      GL11.glEnable(GL11.GL_NORMALIZE);
      GL11.glColor4f(1, 1, 1, 1);
      // Native cloth uses meters independently of ModelRenderer's pixel scale.
      if (player.getCurrentArmor(2) != null) GL11.glTranslated(0, 0, .08);
      GL11.glTranslated(.08, .635, .14);
      GL11.glRotated(2.76, 1, 0, 0);
      if (player.isSneaking()) {
        GL11.glRotated(30, 1, 0, 0);
        GL11.glTranslated(0, .19, .21);
      }
      GL11.glScaled(1.5, 1.5, 1.5);
      GL11.glBegin(GL11.GL_QUADS);
      for (Vertex v : s.mesh()) {
        GL11.glNormal3d(v.normal.x, v.normal.y, v.normal.z);
        GL11.glTexCoord2d(v.u, v.v);
        GL11.glVertex3d(v.position.x, v.position.y, v.position.z);
      }
      GL11.glEnd();
    } finally {
      GL11.glMatrixMode(GL11.GL_TEXTURE);
      GL11.glPopMatrix();
      GL11.glMatrixMode(GL11.GL_MODELVIEW);
      GL11.glPopMatrix();
      GL11.glPopAttrib();
    }
  }

  static final class Vec {
    double x, y, z;

    Vec(double x, double y, double z) {
      this.x = x;
      this.y = y;
      this.z = z;
    }

    Vec copy() {
      return new Vec(x, y, z);
    }

    Vec add(Vec v) {
      x += v.x;
      y += v.y;
      z += v.z;
      return this;
    }

    Vec sub(Vec v) {
      x -= v.x;
      y -= v.y;
      z -= v.z;
      return this;
    }

    Vec mul(double n) {
      x *= n;
      y *= n;
      z *= n;
      return this;
    }

    double length() {
      return Math.sqrt(x * x + y * y + z * z);
    }

    Vec unit() {
      double len = length();
      return len < 1e-12 ? new Vec(0, 0, 1) : mul(1 / len);
    }

    Vec cross(Vec v) {
      return new Vec(y * v.z - z * v.y, z * v.x - x * v.z, x * v.y - y * v.x);
    }
  }

  static final class Point {
    final Vec pos, previous;
    Vec normal = new Vec(0, 0, 1);
    final boolean locked;

    Point(int x, int y) {
      pos = new Vec(-.25 + x * .1, -.4 + y * .1, 5e-7 * Math.sin(x * 1.2 + y * .5));
      previous = pos.copy();
      locked = y == 0 && (x == 0 || x == 4);
    }

    void force(Vec f) {
      if (!locked) pos.add(f);
    }

    void integrate(double damping) {
      if (locked) return;
      Vec velocity = pos.copy().sub(previous).mul(damping);
      previous.x = pos.x;
      previous.y = pos.y;
      previous.z = pos.z;
      pos.add(velocity);
    }

    void collision(boolean crouching) {
      if (locked) return;
      box(-.29, .29, -1.8, crouching ? .11 : 1.8, -.3, -.016);
      box(-.35, .35, -1.5, -.5, -.15, .15);
    }

    private void box(double x0, double x1, double y0, double y1, double z0, double z1) {
      if (pos.x < x0 || pos.x > x1 || pos.y < y0 || pos.y > y1 || pos.z < z0 || pos.z > z1) return;
      double[] distance = {pos.x - x0, x1 - pos.x, pos.y - y0, y1 - pos.y, pos.z - z0, z1 - pos.z};
      int side = 0;
      for (int i = 1; i < 6; i++) if (distance[i] < distance[side]) side = i;
      switch (side) {
        case 0:
          pos.x = x0;
          break;
        case 1:
          pos.x = x1;
          break;
        case 2:
          pos.y = y0;
          break;
        case 3:
          pos.y = y1;
          break;
        case 4:
          pos.z = z0;
          break;
        default:
          pos.z = z1;
      }
    }
  }

  static final class Link {
    final Point a, b;
    final double length;

    Link(Point a, Point b, double length) {
      this.a = a;
      this.b = b;
      this.length = length;
    }

    void solve() {
      Vec delta = b.pos.copy().sub(a.pos);
      double len = delta.length();
      if (len == 0) return;
      delta.mul(.5 * (len - length) / len);
      if (!a.locked) a.pos.add(delta);
      if (!b.locked) b.pos.sub(delta);
    }
  }

  static final class Vertex {
    final Vec position, normal;
    final double u, v;

    Vertex(Point p, double offset, Vec normal, double u, double v) {
      position = p.pos.copy().add(p.normal.copy().mul(offset));
      this.normal = normal;
      this.u = u;
      this.v = v;
    }
  }

  static final class Simulation {
    final Point[][] points = new Point[5][8];
    final List<Link> links = new ArrayList<>();
    long last = -1, seen, crouchChanged = -1000;
    boolean crouching;

    Simulation() {
      for (int x = 0; x < 5; x++) for (int y = 0; y < 8; y++) points[x][y] = new Point(x, y);
      for (int x = 0; x < 5; x++)
        for (int y = 0; y < 8; y++) {
          Point p = points[x][y];
          if (x < 4) links.add(new Link(p, points[x + 1][y], .1));
          if (y < 7) links.add(new Link(p, points[x][y + 1], .1));
          if (x < 4 && y < 7) links.add(new Link(p, points[x + 1][y + 1], .14141999));
          if (x > 0 && y < 7) links.add(new Link(p, points[x - 1][y + 1], .14141999));
        }
    }

    void advance(long now, double vx, double vy, double vz, boolean crouch) {
      if (last < 0) {
        last = now;
        return;
      }
      // A hidden/stalled renderer resumes without applying seconds of stale motion.
      if (now - last > 250) last = now - 10;
      while (now - last >= 10) {
        last += 10;
        step(last, new Vec(-vx, vy, vz).mul(.1), crouch);
      }
    }

    void step(long now, Vec velocity, boolean crouch) {
      double speed = velocity.length();
      if (speed > .2) {
        velocity.mul(.2 / speed);
        speed = .2;
      }
      if (crouching != crouch) {
        crouching = crouch;
        crouchChanged = now;
        if (crouch && speed <= 1e-4)
          for (int x = 0; x < 5; x++)
            for (int y = 0; y < 8; y++)
              points[x][y].force(
                  new Vec(0, 0, y == 5 ? 0 : 4.5 * Math.sin(Math.toRadians(-30)) * .015));
      }
      double damping = now - crouchChanged < 100 ? .75 : .95;
      double gravityAngle = Math.toRadians(crouch ? -30 : 0), time = (now % 180000) / 1000d;
      for (int pass = 0; pass < 2; pass++) {
        for (int x = 0; x < 5; x++)
          for (int y = 0; y < 8; y++) {
            Point p = points[x][y];
            p.force(velocity.copy().mul(.015));
            p.force(
                new Vec(
                    0, .02 * Math.cos(gravityAngle) * .015, .02 * Math.sin(gravityAngle) * .015));
            double phase = y * .3 * (1 + speed * 4) + time * 2 * (1 + speed * 4) + x * .3;
            p.force(
                new Vec(0, 0, 2e-4 * (1 + speed) * (3 + speed * 4000) * Math.sin(phase) * .015));
            p.integrate(damping);
            p.collision(crouch);
            Vec side = points[x > 0 ? x - 1 : x + 1][y].pos.copy().sub(p.pos);
            Vec vertical = points[x][y > 0 ? y - 1 : y + 1].pos.copy().sub(p.pos);
            Vec normal = vertical.cross(side);
            if (x > 0 && y > 0 || x == 0 && y == 0) normal.mul(-1);
            if (normal.length() < .001) normal = new Vec(0, 0, 1);
            p.normal = normal.unit();
          }
        for (Link link : links) link.solve();
      }
    }

    /** Closed 22x17 cape atlas, with the native 1/32 meter front thickness. */
    List<Vertex> mesh() {
      List<Vertex> out = new ArrayList<>();
      for (int y = 0; y < 7; y++)
        for (int j = 0; j < 4; j++) {
          int x = 4 - j;
          Point a = points[x][y],
              b = points[x][y + 1],
              c = points[x - 1][y + 1],
              d = points[x - 1][y];
          double v0 = (1 + y * 16d / 7) / 17, v1 = (1 + (y + 1) * 16d / 7) / 17;
          double u0 = (1 + j * 10d / 4) / 22, u1 = (1 + (j + 1) * 10d / 4) / 22;
          out.add(new Vertex(b, .03125, b.normal, u0, v1));
          out.add(new Vertex(a, .03125, a.normal, u0, v0));
          out.add(new Vertex(d, .03125, d.normal, u1, v0));
          out.add(new Vertex(c, .03125, c.normal, u1, v1));
          u0 = 1 - j * 10d / 4 / 22;
          u1 = 1 - (j + 1) * 10d / 4 / 22;
          out.add(new Vertex(a, 0, a.normal.copy().mul(-1), u0, v0));
          out.add(new Vertex(b, 0, b.normal.copy().mul(-1), u0, v1));
          out.add(new Vertex(c, 0, c.normal.copy().mul(-1), u1, v1));
          out.add(new Vertex(d, 0, d.normal.copy().mul(-1), u1, v0));
        }
      for (int side = 0; side < 2; side++)
        for (int y = 0; y < 7; y++) {
          int x = side == 0 ? 4 : 0;
          Point a = points[x][y], b = points[x][y + 1];
          Vec n = a.pos.copy().sub(points[side == 0 ? 3 : 1][y].pos).unit();
          double u = side == 0 ? 0 : .5;
          edge(
              out,
              a,
              b,
              n,
              u,
              u + 1d / 22,
              (1 + y * 16d / 7) / 17,
              (1 + (y + 1) * 16d / 7) / 17,
              false,
              side != 0);
        }
      for (int side = 0; side < 2; side++)
        for (int x = 0; x < 4; x++) {
          int y = side == 0 ? 0 : 7;
          Point a = points[x][y], b = points[x + 1][y];
          Vec n = a.pos.copy().sub(points[x][side == 0 ? 1 : 6].pos).unit();
          double hi = side == 0 ? 11d / 22 : 21d / 22;
          edge(
              out,
              a,
              b,
              n,
              hi - x * 10d / 4 / 22,
              hi - (x + 1) * 10d / 4 / 22,
              0,
              1d / 17,
              true,
              side != 0);
        }
      return out;
    }

    private static void edge(
        List<Vertex> out,
        Point a,
        Point b,
        Vec n,
        double u0,
        double u1,
        double v0,
        double v1,
        boolean horizontal,
        boolean flip) {
      double o0 = flip ? .03125 : 0, o1 = flip ? 0 : .03125;
      out.add(new Vertex(a, o0, n, u0, v0));
      out.add(new Vertex(a, o1, n, horizontal ? u0 : u1, horizontal ? v1 : v0));
      out.add(new Vertex(b, o1, n, u1, v1));
      out.add(new Vertex(b, o0, n, horizontal ? u1 : u0, horizontal ? v0 : v1));
    }
  }
}
