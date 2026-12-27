package lunarviewer;

import java.lang.reflect.*;
import java.lang.reflect.Proxy;
import java.util.*;

/**
 * Cloth cloak: Lunar's simulation ({@code v.b.b.a}, points {@code v.b.b.b}, links {@code v.b.b.c}), stepped by
 * {@code cbb()} as its cloth thread does, against {@link ClothCape.Simulation#update}, over a scripted 24 s motion on
 * Lunar's clock (walking, sprinting, turning, jumping, crouching, a 6.5 s stretch undrawn); and the vertex stream
 * Lunar's renderer emits ({@code v.b.b.e}'s strip builders through its legacy strip writer) against
 * {@link ClothCape.Simulation#strip}.
 */
final class DiffCloth {
  static final String SIM = "Cloth cloak simulation (points, normals; cloth thread steps)";
  static final String MESH = "Cloth cloak strip (vertices, UVs, normals)";

  private final Class<?> simType, pointType, vec, sink;
  private final Method update, rendered, grid, position, normal, inX, inY, inZ, crouch, set, setBool;
  private final Method[] builders = new Method[6];
  private final Constructor<?> writerNew;
  private final Method vertex, split;
  private final Field x, y, z;

  DiffCloth(DiffLunar l) throws ReflectiveOperationException {
    simType = l.type("v.b.b.a");
    pointType = l.type("v.b.b.b");
    vec = l.type("org.joml.Vector3f");
    sink = l.type("v.b.b.e$d");
    update = DiffLunar.method(simType, "cbb");
    rendered = DiffLunar.method(simType, "aY", long.class);
    grid = DiffLunar.method(simType, "cbm");
    position = DiffLunar.method(pointType, "bXU");
    normal = DiffLunar.method(pointType, "cbp");
    inX = DiffLunar.method(simType, "cbe");
    inY = DiffLunar.method(simType, "cbf");
    inZ = DiffLunar.method(simType, "cbg");
    crouch = DiffLunar.method(simType, "cbh");
    set = DiffLunar.method(l.type("com.google.common.util.concurrent.AtomicDouble"), "set", double.class);
    setBool = java.util.concurrent.atomic.AtomicBoolean.class.getMethod("set", boolean.class);
    Class<?> renderer = l.type("v.b.b.e");
    // In the order v.b.b.e.b draws them: front, back, two sides, two edges.
    String[] order = {"b", "a", "c", "d", "e", "f"};
    for (int i = 0; i < 6; i++) builders[i] = DiffLunar.method(renderer, order[i], simType, sink, Runnable.class);
    Class<?> writer = l.type("v.b.b.e$b");
    writerNew = writer.getDeclaredConstructors()[0];
    writerNew.setAccessible(true);
    vertex = DiffLunar.method(writer, "vertex", vec, float.class, float.class, vec);
    split = DiffLunar.method(writer, "split");
    x = vec.getField("x");
    y = vec.getField("y");
    z = vec.getField("z");
  }

  /** The wearer at {@code t} ms into the script: velocity in blocks per second, body yaw, sneaking, drawn. */
  record Motion(double vx, double vy, double vz, float yaw, boolean sneaking, boolean drawn) {}

  static Motion motion(long t) {
    long tick = t / 50; // positions change once a tick
    double s = tick / 20.0;
    double speed = s < 1 ? 0 : s < 4 ? 4.3 : s < 6 ? 5.6 : s < 7 ? 0 : s < 10 ? 2 * Math.abs(Math.sin(s)) : s < 11 ? 0 : 3;
    float yaw = (float) (s < 4 ? 10 : 10 + (s - 4) * 40);
    double heading = Math.toRadians(s < 6 ? 30 : 30 + (s - 6) * 90);
    double vy = (tick % 37) < 4 && s > 2 && s < 9 ? 4.2 - (tick % 37) * 1.6 : 0;
    boolean sneaking = (s > 4.5 && s < 5.2) || (s > 7 && s < 8.5) || (s > 11 && s < 11.3) || (s > 20 && s < 20.4);
    // Not drawn between 12 s and 18.5 s: Lunar's thread skips a cape unseen for 5 s, then takes one long step.
    boolean drawn = s < 12 || s > 18.5;
    return new Motion(-Math.sin(heading) * speed, vy, Math.cos(heading) * speed, yaw, sneaking, drawn);
  }

  /** Lunar's renderer turns the velocity by -body yaw in floats ({@code v.b.b.e.b}); the mod's step does the same. */
  static float[] turned(Motion m) {
    float vx = (float) m.vx, vy = (float) m.vy, vz = (float) m.vz;
    float r = (float) Math.toRadians(-m.yaw), sin = (float) Math.sin(r), cos = (float) Math.cos(r);
    return new float[] {vx * cos - vz * sin, vy, vx * sin + vz * cos};
  }

  void compare(DiffReport report) throws ReflectiveOperationException {
    long start = 1_234_567; // the wind reads the clock modulo 180 s
    DiffHooks.millis = start;
    Object lunar = DiffLunar.create(DiffLunar.constructor(simType));
    ClothCape.Simulation mod = new ClothCape.Simulation(start);
    long t = start;
    int steps = 0;
    double worst = 0;
    while (t - start < 24_000) {
      // The thread sleeps 10 ms; now and then a wake-up comes late, which Lunar scales the step by.
      t += (t - start) % 970 == 0 ? 23 : 10;
      Motion m = motion(t - start);
      float[] v = turned(m);
      DiffHooks.millis = t;
      if (m.drawn) {
        DiffLunar.call(rendered, lunar, t);
        mod.rendered = t;
      }
      // What Lunar's renderer writes into the simulation each frame.
      DiffLunar.call(set, DiffLunar.call(inX, lunar), (double) (v[0] * .06F));
      DiffLunar.call(set, DiffLunar.call(inY, lunar), (double) (v[1] * .06F));
      DiffLunar.call(set, DiffLunar.call(inZ, lunar), (double) (v[2] * .06F));
      DiffLunar.call(setBool, DiffLunar.call(crouch, lunar), m.sneaking);
      mod.input(v[0], v[1], v[2], m.sneaking);
      DiffLunar.call(update, lunar);
      mod.update(t);
      steps++;
      Object[][] points = (Object[][]) DiffLunar.call(grid, lunar);
      for (int i = 0; i < 5; i++)
        for (int j = 0; j < 8; j++) {
          ClothCape.Point p = mod.points[i][j];
          double dp = distance(DiffLunar.call(position, points[i][j]), p.pos), dn = distance(DiffLunar.call(normal, points[i][j]), p.normal);
          worst = Math.max(worst, dp);
          if (dp > 1e-6 || dn > 1e-5)
            report.differ(SIM, dp > 1e-6 ? "point position" : "point normal", "cloth", t - start,
                String.format("t=%d ms point (%d,%d): Lunar %s, mod %s; normal Lunar %s, mod %s", t - start, i, j,
                    fmt(DiffLunar.call(position, points[i][j])), fmt(p.pos), fmt(DiffLunar.call(normal, points[i][j])), fmt(p.normal)));
        }
      if (steps % 50 == 0) compareStrip(lunar, mod, t - start, report);
    }
    report.covered(SIM, steps * 40);
    report.note(SIM, steps + " thread steps over 24 s of scripted motion, 40 points each; largest position difference " + worst);
  }

  /**
   * The stream Lunar's legacy strip writer ({@code v.b.b.e$b}, the 1.8 path) sends to its vertex consumer, with the
   * renderer's six builders feeding it, against {@link ClothCape.Simulation#strip}.
   */
  private void compareStrip(Object lunar, ClothCape.Simulation mod, long t, DiffReport report) throws ReflectiveOperationException {
    List<float[]> theirs = new ArrayList<>(), ours = new ArrayList<>();
    float[] current = new float[8];
    Class<?> consumerType = writerNew.getParameterTypes()[0];
    Object consumer = Proxy.newProxyInstance(consumerType.getClassLoader(), new Class<?>[] {consumerType}, (proxy, method, args) -> {
      String n = method.getName();
      Class<?>[] p = method.getParameterTypes();
      if (n.equals("g") && p.length == 3 && p[0] == double.class) for (int k = 0; k < 3; k++) current[k] = (float) (double) (Double) args[k];
      else if (n.equals("e") && p.length == 2 && p[0] == float.class) { current[3] = (Float) args[0]; current[4] = (Float) args[1]; }
      else if (n.equals("h") && p.length == 3 && p[0] == float.class) for (int k = 0; k < 3; k++) current[5 + k] = (Float) args[k];
      else if (n.equals("iI")) theirs.add(current.clone());
      return method.getReturnType() == consumerType ? proxy : method.getReturnType() == boolean.class ? false : null;
    });
    Object writer = DiffLunar.create(writerNew, consumer, 0, 0, 0);
    Object sinkProxy = Proxy.newProxyInstance(sink.getClassLoader(), new Class<?>[] {sink},
        (proxy, method, args) -> method.getName().equals("vertex") ? DiffLunar.call(vertex, writer, args) : null);
    Runnable split = () -> DiffLunar.call(this.split, writer);
    for (Method b : builders) DiffLunar.call(b, null, lunar, sinkProxy, split);
    DiffLunar.call(this.split, writer);
    mod.strip((p, u, v, n) -> ours.add(new float[] {p.x, p.y, p.z, u, v, n.x, n.y, n.z}));
    report.covered(MESH, theirs.size());
    if (theirs.size() != ours.size()) {
      report.differ(MESH, "vertex count", "cloth", t, "Lunar " + theirs.size() + ", mod " + ours.size());
      return;
    }
    for (int i = 0; i < theirs.size(); i++) {
      float[] a = theirs.get(i), b = ours.get(i);
      for (int k = 0; k < 8; k++)
        if (!(Math.abs(a[k] - b[k]) <= (k < 3 ? 1e-6 : 1e-5))) {
          report.differ(MESH, k < 3 ? "position" : k < 5 ? "uv" : "normal", "cloth", t,
              "t=" + t + " ms vertex " + i + ": Lunar " + Arrays.toString(a) + ", mod " + Arrays.toString(b));
          break;
        }
    }
  }

  private double distance(Object lunarVec, ClothCape.V v) throws IllegalAccessException {
    double dx = x.getFloat(lunarVec) - v.x, dy = y.getFloat(lunarVec) - v.y, dz = z.getFloat(lunarVec) - v.z;
    return Math.sqrt(dx * dx + dy * dy + dz * dz);
  }

  private String fmt(Object lunarVec) throws IllegalAccessException {
    return String.format("(%.7f, %.7f, %.7f)", x.getFloat(lunarVec), y.getFloat(lunarVec), z.getFloat(lunarVec));
  }

  private static String fmt(ClothCape.V v) {
    return String.format("(%.7f, %.7f, %.7f)", v.x, v.y, v.z);
  }
}
