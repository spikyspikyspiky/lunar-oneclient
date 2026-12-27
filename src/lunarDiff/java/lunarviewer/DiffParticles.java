package lunarviewer;

import java.lang.reflect.*;
import java.lang.reflect.Proxy;
import java.util.*;

/**
 * Emote particle emitters: Lunar's Snowstorm ({@code y.c.a.e} parsed by its 1.8 parser, emitter {@code y.d.b.a},
 * particles {@code y.c.a.b.b} and every component) against {@link EmoteParticles}, over a scripted 8 s run per scheme:
 * an emitter moving and turning, spawning for 3 s then ended ({@code Fd}), three frames a tick. Both draw from one
 * random stream ({@link DiffHooks}). Compared each tick: the particles (count, position, speed, age, lifetime,
 * rotation); each frame: every quad's vertices, UVs, colour and light.
 *
 * <p>The tick is Lunar's {@code Fc} body (update, then the draw components' after-step), and the frame Lunar's
 * {@code a(m, entity)} body with the camera fields set directly; both bodies are glue that reaches the live client
 * (its timer, texture manager and buffers), while every value comes from Lunar's own methods and components.
 */
final class DiffParticles {
  static final String TICKS = "Emote particles: emitter and particle state per tick";
  static final String QUADS = "Emote particles: drawn quads per frame (positions, UVs, colours, light)";

  private final Class<?> schemeType, emitterType, particleType, vec4, mat3, renderType, drawType, consumerType, stackType;
  private final Method parse, update, emitterVars, particleVars, place, distance, after, before, draw;
  private final Constructor<?> emitterNew;

  DiffParticles(DiffLunar l) {
    schemeType = l.type("y.c.a.e");
    emitterType = l.type("y.d.b.a");
    particleType = l.type("y.c.a.b.b");
    vec4 = l.type("javax.vecmath.Vector4f");
    mat3 = l.type("javax.vecmath.Matrix3f");
    renderType = l.type("y.c.a.a.f");
    drawType = l.type("y.d.b.a.a");
    consumerType = l.type("com.moonsworth.lunar.c.f.h.a.d.d");
    stackType = l.type("com.moonsworth.lunar.c.f.h.n");
    parse = DiffLunar.method(schemeType, "rR", String.class);
    emitterNew = DiffLunar.constructor(emitterType);
    Class<?> base = l.type("y.c.a.b.a");
    update = DiffLunar.method(base, "update");
    emitterVars = DiffLunar.method(base, "cM", float.class);
    particleVars = DiffLunar.method(base, "c", particleType, float.class);
    place = DiffLunar.method(emitterType, "a", vec4, mat3);
    distance = DiffLunar.method(emitterType, "c", particleType);
    after = DiffLunar.method(renderType, "b", base, float.class);
    before = DiffLunar.method(renderType, "a", base, float.class);
    // The Locker preview's player (ui.osr.e.c.c.fIN), whose world collisions skip: one with no world, not built from the
    // live client.
    Class<?> previewType = l.type("com.moonsworth.lunar.c.f.g.c");
    DiffLunar.setStatic(l.type("ui.osr.e.c.c"), "fIN", Proxy.newProxyInstance(previewType.getClassLoader(), new Class<?>[] {previewType},
        (proxy, m, args) -> m.getName().equals("hashCode") ? 0 : m.getReturnType() == boolean.class ? false : null));
    draw = DiffLunar.method(drawType, "a", emitterType, particleType, consumerType, l.type("com.moonsworth.lunar.c.f.h.m"), float.class,
        l.type("com.moonsworth.lunar.c.C.B"));
  }

  static final int TICK_COUNT = 160, RUNNING = 60;
  static final float[] PARTIALS = {.2F, .55F, .9F};
  /** The camera: position, then Lunar's 180 - view yaw and pitch. */
  static final double CX = 103.2, CY = 65.4, CZ = -16.7;
  static final float VIEW_YAW = 180 - 214.5F, VIEW_PITCH = 180 - 12.25F;

  /** The emitter's world matrix (row-major) at tick {@code t} plus {@code partial}: moving, turning, scaled 0.9375. */
  static double[] matrix(int t, float partial) {
    double s = t + partial, yaw = Math.toRadians(25 + s * 3), c = Math.cos(yaw) * .9375, n = Math.sin(yaw) * .9375;
    return new double[] {c, 0, -n, 100.5 + s * .04, 0, .9375, 0, 64 + .3 * Math.sin(s / 7), n, 0, c, -20 + s * .02, 0, 0, 0, 1};
  }

  /** The scripted world for the second run: a floor under the emitter and a wall beside it. */
  static final double[][] WORLD = {{90, 50, -30, 112, 63.6, -10}, {101.9, 50, -30, 103, 70, -10}};

  static boolean intersects(double[] b, double[] q) {
    return b[0] < q[3] && b[3] > q[0] && b[1] < q[4] && b[4] > q[1] && b[2] < q[5] && b[5] > q[2];
  }

  /** A packed light per block, from its coordinates. */
  static int light(int x, int y, int z) {
    return ((x * 31 + y * 17 + z) & 15) << 4 | ((x + y * 5 + z * 3) & 15) << 20;
  }

  /**
   * Both sides' emitters for a scheme after {@code ticks} ticks on one random stream, placed for the frame at
   * {@link #PARTIALS}[0]: {Lunar's {@code y.d.b.a}, the mod's emitter}, or null when either side rejects the scheme.
   */
  Object[] emitters(String json, int ticks) throws ReflectiveOperationException {
    Object scheme = DiffLunar.call(parse, null, json);
    EmoteParticles.Scheme ours = new EmoteParticles.Scheme(com.google.gson.JsonParser.parseString(json).getAsJsonObject());
    if (scheme == null) return null;
    DiffHooks.stream(json.hashCode());
    Object emitter = DiffLunar.create(emitterNew);
    DiffLunar.call(DiffLunar.method(schemeTypeOf(emitter), "c", schemeType), emitter, scheme);
    DiffLunar.set(emitter, "running", true);
    double[] start = matrix(0, 0);
    setVec(DiffLunar.get(emitter, "fvP"), start[3], start[7], start[11]);
    List<?> renders = (List<?>) DiffLunar.get(scheme, "fug");
    for (int t = 0; t < ticks; t++) {
      DiffLunar.call(update, emitter);
      for (Object f : renders) DiffLunar.call(after, f, emitter, PARTIALS[0]);
    }
    DiffLunar.call(place, emitter, vec4(matrix(ticks, PARTIALS[0])), mat3(matrix(ticks, PARTIALS[0])));
    DiffHooks.stream(json.hashCode());
    EmoteParticles.Emitter mod = new EmoteParticles.Emitter(ours);
    mod.position.set(start[3], start[7], start[11]);
    for (int t = 0; t < ticks; t++) mod.tick(PARTIALS[0]);
    mod.place(matrix(ticks, PARTIALS[0]));
    DiffHooks.stream(-1);
    return new Object[] {emitter, mod};
  }

  /** What one run records: per tick the particle rows, per frame the quad vertex rows. */
  record Run(List<List<double[]>> ticks, List<List<double[]>> frames, String failure) {}

  void compare(String asset, String json, DiffReport report) {
    compare(asset, json, report, false);
    compare(asset, json, report, true);
  }

  private boolean world;
  /** Particle-ticks after a bounce, and in a world below the start height (for the report's notes). */
  int collided, below;

  void compare(String asset, String json, DiffReport report, boolean world) {
    this.world = world;
    String label = world ? asset + " (in a world: floor, wall, light)" : asset;
    long seed = (asset.hashCode() & 0x7fffffffL) + (world ? 1 : 0);
    Run lunar, mod;
    Object scheme;
    try {
      scheme = DiffLunar.call(parse, null, json);
    } catch (RuntimeException e) {
      scheme = null;
    }
    EmoteParticles.Scheme ours;
    try {
      ours = new EmoteParticles.Scheme(com.google.gson.JsonParser.parseString(json).getAsJsonObject());
    } catch (RuntimeException e) {
      ours = null;
    }
    if (scheme == null || ours == null) {
      if ((scheme == null) != (ours == null))
        report.differ(TICKS, scheme == null ? "Lunar rejects a scheme the mod loads" : "mod rejects a scheme Lunar loads", label, json.length(), "");
      return;
    }
    DiffHooks.stream(seed);
    lunar = runLunar(scheme);
    DiffHooks.stream(seed);
    mod = runMod(ours);
    DiffHooks.stream(-1);
    if (lunar.failure != null || mod.failure != null) {
      report.differ(TICKS, "harness error", label, json.length(), "Lunar: " + lunar.failure + "; mod: " + mod.failure);
      return;
    }
    int ticks = 0, quads = 0;
    String[] field = {"x", "y", "z", "speed x", "speed y", "speed z", "age", "lifetime", "rotation"};
    for (int t = 0; t < lunar.ticks.size(); t++) {
      List<double[]> a = lunar.ticks.get(t), b = mod.ticks.get(t);
      ticks += a.size();
      if (a.size() != b.size()) {
        report.differ(TICKS, "particle count", label, json.length(), "tick " + t + ": Lunar " + a.size() + ", mod " + b.size());
        break;
      }
      String d = rows(a, b, field, 1e-5);
      if (d != null) {
        report.differ(TICKS, "particle " + d.substring(0, d.indexOf(':')), label, json.length(), "tick " + t + " " + d);
        break;
      }
    }
    String[] vertex = {"x", "y", "z", "u", "v", "r", "g", "b", "a", "light"};
    for (int f = 0; f < lunar.frames.size(); f++) {
      List<double[]> a = lunar.frames.get(f), b = mod.frames.get(f);
      quads += a.size() / 4;
      if (a.size() != b.size()) {
        report.differ(QUADS, "vertex count", label, json.length(), "frame " + f + ": Lunar " + a.size() + ", mod " + b.size());
        break;
      }
      String d = rows(a, b, vertex, 2e-4);
      if (d != null && Boolean.getBoolean("lunarDiff.dump")) {
        System.out.println("DUMP " + label + " frame " + f + " tick rows L " + lunar.ticks.get(f / 3).stream().map(Arrays::toString).toList() + " M " + mod.ticks.get(f / 3).stream().map(Arrays::toString).toList());
        for (int i = 0; i < a.size(); i += 1) System.out.println("  L " + Arrays.toString(a.get(i)) + "\n  M " + Arrays.toString(b.get(i)));
      }
      if (d != null) {
        report.differ(QUADS, "vertex " + d.substring(0, d.indexOf(':')), label, json.length(), "frame " + f + " (tick " + f / 3 + ") " + d);
        break;
      }
    }
    report.covered(TICKS, ticks);
    report.covered(QUADS, quads);
  }

  private static String rows(List<double[]> a, List<double[]> b, String[] names, double tolerance) {
    for (int i = 0; i < a.size(); i++)
      for (int k = 0; k < names.length; k++) {
        double x = a.get(i)[k], y = b.get(i)[k];
        if (!(Math.abs(x - y) <= tolerance * Math.max(1, Math.abs(x))) && !(Double.isNaN(x) && Double.isNaN(y)))
          return names[k] + ": row " + i + ": Lunar " + x + ", mod " + y + " (Lunar row " + Arrays.toString(a.get(i)) + ", mod " + Arrays.toString(b.get(i)) + ")";
      }
    return null;
  }

  private Run runLunar(Object scheme) {
    List<List<double[]>> ticks = new ArrayList<>(), frames = new ArrayList<>();
    try {
      Object emitter = DiffLunar.create(emitterNew);
      DiffLunar.call(DiffLunar.method(schemeTypeOf(emitter), "c", schemeType), emitter, scheme);
      DiffLunar.set(emitter, "running", true);
      if (world) DiffLunar.set(emitter, "atg", lunarWorld());
      double[] start = matrix(0, 0);
      setVec(DiffLunar.get(emitter, "fvP"), start[3], start[7], start[11]);
      List<?> renders = (List<?>) DiffLunar.get(scheme, "fug");
      Object stack = DiffLunar.allocate(stackType);
      Field partialField = stackType.getDeclaredField("ru");
      partialField.setAccessible(true);
      for (int t = 0; t < TICK_COUNT; t++) {
        if (t == RUNNING) DiffLunar.set(emitter, "running", false);
        // Fc: the update, then the draw components' after-step at the timer's partial (the first frame's here).
        DiffLunar.call(update, emitter);
        for (Object f : renders) DiffLunar.call(after, f, emitter, PARTIALS[0]);
        ticks.add(particles(emitter));
        for (float partial : PARTIALS) {
          DiffLunar.call(place, emitter, vec4(matrix(t, partial)), mat3(matrix(t, partial)));
          partialField.setFloat(stack, partial);
          frames.add(frame(emitter, stack, renders, partial));
        }
      }
    } catch (RuntimeException | ReflectiveOperationException e) {
      return new Run(ticks, frames, String.valueOf(e) + " at " + (e.getStackTrace().length > 0 ? e.getStackTrace()[0] : ""));
    }
    return new Run(ticks, frames, null);
  }

  /** Lunar's world bridge ({@code c.D.e}) over {@link #WORLD}. */
  private Object lunarWorld() {
    Class<?> worldType = emitterType.getClassLoader() instanceof DiffLunar l ? l.type("com.moonsworth.lunar.c.D.e") : null;
    Class<?> boxType = ((DiffLunar) emitterType.getClassLoader()).type("com.moonsworth.lunar.c.C.a");
    Method make = DiffLunar.method(boxType, "f", double.class, double.class, double.class, double.class, double.class, double.class);
    String[] getters = {"bridge$getMinX", "bridge$getMinY", "bridge$getMinZ", "bridge$getMaxX", "bridge$getMaxY", "bridge$getMaxZ"};
    return Proxy.newProxyInstance(worldType.getClassLoader(), new Class<?>[] {worldType}, (proxy, m, args) -> switch (m.getName()) {
      case "bridge$isBlockLoaded" -> true;
      case "bridge$getPackedLight" -> light((int) DiffLunar.call(DiffLunar.method(args[0].getClass(), "bridge$getX"), args[0]),
          (int) DiffLunar.call(DiffLunar.method(args[0].getClass(), "bridge$getY"), args[0]),
          (int) DiffLunar.call(DiffLunar.method(args[0].getClass(), "bridge$getZ"), args[0]));
      case "bridge$getCollisionBoxes" -> {
        double[] q = new double[6];
        for (int k = 0; k < 6; k++) q[k] = (double) DiffLunar.call(DiffLunar.method(args[1].getClass(), getters[k]), args[1]);
        List<Object> out = new ArrayList<>();
        for (double[] b : WORLD) if (intersects(b, q)) out.add(DiffLunar.call(make, null, b[0], b[1], b[2], b[3], b[4], b[5]));
        yield out;
      }
      case "hashCode" -> System.identityHashCode(proxy);
      case "equals" -> proxy == args[0];
      default -> null;
    });
  }

  private Class<?> schemeTypeOf(Object emitter) {
    return emitter.getClass();
  }

  /** Lunar's {@code y.d.b.a.a(m, entity)} with its camera set: sort, variables, each particle's draw components, then the after-step. */
  private List<double[]> frame(Object emitter, Object stack, List<?> renders, float partial) throws ReflectiveOperationException {
    DiffLunar.set(emitter, "fwO", VIEW_YAW);
    DiffLunar.set(emitter, "fwP", VIEW_PITCH);
    DiffLunar.set(emitter, "fwQ", CX);
    DiffLunar.set(emitter, "fwR", CY);
    DiffLunar.set(emitter, "fwS", CZ);
    DiffLunar.set(emitter, "perspective", 0);
    List<double[]> out = new ArrayList<>();
    for (Object f : renders) DiffLunar.call(before, f, emitter, partial);
    @SuppressWarnings("unchecked")
    List<Object> particles = (List<Object>) DiffLunar.get(emitter, "fvM");
    if (!particles.isEmpty()) {
      particles.sort((a, b) -> {
        double da = (double) DiffLunar.call(distance, emitter, a), db = (double) DiffLunar.call(distance, emitter, b);
        return da < db ? 1 : da > db ? -1 : 0;
      });
      double[] current = new double[10];
      Object consumer = Proxy.newProxyInstance(consumerType.getClassLoader(), new Class<?>[] {consumerType}, (proxy, m, args) -> {
        String n = m.getName();
        Class<?>[] p = m.getParameterTypes();
        if (n.equals("e") && p.length == 3 && p[0] == double.class) for (int k = 0; k < 3; k++) current[k] = (Double) args[k];
        else if (n.equals("e") && p.length == 2 && p[0] == float.class) { current[3] = (Float) args[0]; current[4] = (Float) args[1]; }
        else if (n.equals("m") && p.length == 4) for (int k = 0; k < 4; k++) current[5 + k] = (Float) args[k];
        else if (n.equals("B")) current[9] = (Integer) args[0];
        else if (n.equals("iI")) out.add(current.clone());
        return m.getReturnType() == consumerType ? proxy : m.getReturnType() == boolean.class ? false : null;
      });
      DiffLunar.call(emitterVars, emitter, partial);
      for (Object p : particles) {
        DiffLunar.call(particleVars, emitter, p, partial);
        for (Object f : renders) if (drawType.isInstance(f)) DiffLunar.call(draw, f, emitter, p, consumer, stack, 1.0F, null);
      }
    }
    for (Object f : renders) DiffLunar.call(after, f, emitter, partial);
    return out;
  }

  private List<double[]> particles(Object emitter) {
    List<double[]> out = new ArrayList<>();
    for (Object p : (List<?>) DiffLunar.get(emitter, "fvM")) {
      Object pos = DiffLunar.get(p, "fwA"), speed = DiffLunar.get(p, "fwF");
      out.add(new double[] {(double) DiffLunar.get(pos, "x"), (double) DiffLunar.get(pos, "y"), (double) DiffLunar.get(pos, "z"),
          (float) DiffLunar.get(speed, "x"), (float) DiffLunar.get(speed, "y"), (float) DiffLunar.get(speed, "z"),
          (int) DiffLunar.get(p, "aih"), (int) DiffLunar.get(p, "lifetime"), (float) DiffLunar.get(p, "rotation")});
    }
    return out;
  }

  private Object vec4(double[] m) {
    return DiffLunar.create(DiffLunar.constructor(vec4, float.class, float.class, float.class, float.class), (float) m[3], (float) m[7], (float) m[11], 1.0F);
  }

  private Object mat3(double[] m) {
    return DiffLunar.create(DiffLunar.constructor(mat3, float.class, float.class, float.class, float.class, float.class, float.class,
        float.class, float.class, float.class), (float) m[0], (float) m[1], (float) m[2], (float) m[4], (float) m[5], (float) m[6],
        (float) m[8], (float) m[9], (float) m[10]);
  }

  private static void setVec(Object v, double x, double y, double z) {
    DiffLunar.set(v, "x", x);
    DiffLunar.set(v, "y", y);
    DiffLunar.set(v, "z", z);
  }

  private Run runMod(EmoteParticles.Scheme scheme) {
    List<List<double[]>> ticks = new ArrayList<>(), frames = new ArrayList<>();
    try {
      EmoteParticles.Emitter emitter = new EmoteParticles.Emitter(scheme);
      double[] start = matrix(0, 0);
      emitter.position.set(start[3], start[7], start[11]);
      if (world) emitter.collider = new EmoteParticles.Collider() {
        public List<double[]> boxes(double[] q) {
          List<double[]> out = new ArrayList<>();
          for (double[] b : WORLD) if (intersects(b, q)) out.add(b);
          return out;
        }

        public boolean loaded(double x, double y, double z) {
          return true;
        }

        public int light(double x, double y, double z) {
          return DiffParticles.light((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
        }
      };
      for (int t = 0; t < TICK_COUNT; t++) {
        if (t == RUNNING) emitter.running = false;
        emitter.tick(PARTIALS[0]);
        List<double[]> rows = new ArrayList<>();
        for (EmoteParticles.Particle p : emitter.particles) {
          if (p.collisionDrag != 0 || p.accelerationFactor.x != 1 || p.accelerationFactor.y != 1 || p.accelerationFactor.z != 1) collided++;
          if (p.position.y < 64 - 1e-9 && world) below++;
        }
        for (EmoteParticles.Particle p : emitter.particles)
          rows.add(new double[] {p.position.x, p.position.y, p.position.z, p.speed.x, p.speed.y, p.speed.z, p.age, p.lifetime, p.rotation});
        ticks.add(rows);
        for (float partial : PARTIALS) {
          emitter.place(matrix(t, partial));
          List<double[]> out = new ArrayList<>();
          emitter.render(new EmoteParticles.View(CX, CY, CZ, VIEW_YAW, VIEW_PITCH, false, partial), 1,
              (x, y, z, u, v, r, g, b, a, light) -> out.add(new double[] {x, y, z, u, v, r, g, b, a, light}));
          frames.add(out);
        }
      }
    } catch (RuntimeException e) {
      return new Run(ticks, frames, String.valueOf(e) + " at " + (e.getStackTrace().length > 0 ? e.getStackTrace()[0] : ""));
    }
    return new Run(ticks, frames, null);
  }
}
