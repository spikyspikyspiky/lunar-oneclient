package lunarviewer;

import com.google.gson.*;
import java.lang.reflect.*;
import java.lang.reflect.Proxy;
import java.util.*;

/**
 * GEK animation controllers: each catalog cosmetic's {@code state_machine}, parsed by Lunar ({@code e.c.a.c.a}, its
 * GeckoLib cosmetic definition) into its controllers ({@code g.b.b} "molang", {@code g.b.f} "single"), run tick by tick
 * through Lunar's GeckoLib 5 controller ({@code e.d.b.a}) and applied to fresh bone snapshots ({@code e.d.b.b.a(e, f.a)},
 * resetting states last, as {@code e.d.f.h} does), against {@link AnimatedCosmetic.Playback}. The queries move
 * over a scripted 30 s run (switching states, transitions, play-once clips, stops), the same on both sides.
 *
 * <p>Lunar's animation lookup ({@code e.c.a.d.N}, through its asset system) is redirected to the file under test.
 *
 * <p>{@code -PlunarDiff.dump=true -PlunarDiff.from=<tick> -PlunarDiff.bone=<bone>} prints both sides' controllers for
 * 20 ticks; adding {@code -PlunarDiff.dbg=<bone>} traces that bone's position after each Lunar sample, and the stages,
 * and every variable both sides read at {@code from}.
 */
final class DiffControllers {
  static final String NAME = "GEK controllers (bone poses over a scripted run)";
  static final int TICKS = 600;
  /** Bone samples away from rest (for the report's notes). */
  int animated;

  private final DiffLunar l;
  private final DiffEnv env;
  private final Method parseDefinition, stateMachine, build, controllers, controllerMap, tick, apply, managerTime, used, variable,
      cr, setQuery, storeSet, release, queryState, boneOf, makeId, getRaw;
  private final Constructor<?> listNew, stateNew;
  private final Class<?> managerType, animatableType, resourcesType, boneType, snapshotsType, holderType, sampleType;
  private final DiffGekAnim baker;

  DiffControllers(DiffLunar l, DiffEnv env) {
    this.l = l;
    this.env = env;
    baker = new DiffGekAnim(l, env);
    Class<?> def = l.type("e.c.a.c"), id = l.type("com.moonsworth.lunar.c.C.B");
    makeId = DiffLunar.method(id, "cS", String.class);
    parseDefinition = DiffLunar.method(def, "a", id, String.class);
    stateMachine = DiffLunar.method(l.type("e.c.a.g"), "vr");
    Class<?> listType = l.type("e.d.a.b.a$a");
    listNew = DiffLunar.constructor(listType, List.class);
    build = DiffLunar.method(l.type("e.d.g.b.g"), "a", l.type("e.d.a.a"), listType);
    controllers = DiffLunar.method(listType, "vE");
    controllerMap = DiffLunar.method(listType, "vD");
    managerType = l.type("e.d.a.b.a");
    animatableType = l.type("e.c.a.d");
    resourcesType = l.type("e.d.a.a");
    Class<?> controller = l.type("e.d.b.a"), state = l.type("e.d.g.d");
    sampleType = l.type("e.d.b.b.e");
    tick = DiffLunar.method(controller, "a", l.type("e.c.a.d"), state, managerType, l.type("e.d.a.c"), sampleType);
    snapshotsType = l.type("e.d.f.a");
    apply = DiffLunar.method(l.type("e.d.b.b"), "a", sampleType, snapshotsType);
    managerTime = DiffLunar.method(managerType, "m", double.class);
    used = DiffLunar.method(managerType, "getUsedVariables");
    variable = DiffLunar.method(l.type("e.d.d.c.e"), "dT", String.class);
    Class<?> store = l.type("e.d.g.c"), table = l.type("e.d.g.c$a");
    cr = DiffLunar.method(store, "Cr");
    storeSet = DiffLunar.method(store, "setQueryValue", l.type("e.d.d.c.e.n"), double.class);
    setQuery = DiffLunar.method(table, "setQueryValue", l.type("e.d.d.c.e.n"), double.class);
    release = DiffLunar.method(table, "release");
    queryState = DiffLunar.method(sampleType, "a", store, table);
    boneType = l.type("e.d.c.b.a.a");
    boneOf = DiffLunar.method(l.type("e.d.b.b.d"), "b", l.type("e.d.c.b.b"));
    getRaw = DiffLunar.method(l.type("e.d.d.c.e.n"), "getRaw", sampleType);
    holderType = l.type("e.d.g.a.a");
    stateNew = DiffLunar.constructor(state, l.type("com.moonsworth.lunar.c.f.g.a"), l.type("e.f.b"), l.type("e.e.a"),
        l.type("v.b.c.b"), double.class, float.class, l.type("com.moonsworth.lunar.c.C.H"), l.type("com.moonsworth.lunar.c.C.I"),
        l.type("com.moonsworth.lunar.c.f.c.c"), boolean.class, boolean.class, holderType);
  }

  /** A query's value at tick {@code t}: flags switch on and off on their own periods, numbers drift. */
  static double scripted(String name, int t) {
    String n = Molang.canonical(name);
    if (n.equals("query.anim_time") || n.equals("query.life_time")) return t / 20.0;
    Double own = DiffEnv.intrinsic(n);
    if (own != null) return own;
    int h = n.hashCode() * 0x9E3779B1;
    int period = 30 + ((h >>> 8) & 63);
    boolean flag = n.contains(".is_") || n.contains(".has_") || n.startsWith("query.can_") || n.startsWith("context.is_");
    if (flag) return ((t + (h & 31)) / period) % 3 == 0 ? 1 : 0;
    return DiffEnv.value(n) * (1 + Math.sin(t / (double) period));
  }

  void compare(String asset, String json, DiffAssets assets, DiffReport report) {
    JsonObject def = JsonParser.parseString(json).getAsJsonObject();
    if (!def.has("animation") || !def.get("animation").isJsonPrimitive()) return;
    String animPath = def.get("animation").getAsString().replaceFirst("^lunar(-jit)?:", "");
    if (!assets.has(animPath)) return;
    String animJson;
    try {
      animJson = assets.text(animPath);
    } catch (Exception e) {
      return;
    }
    Object definition;
    try {
      definition = DiffLunar.call(parseDefinition, null, DiffLunar.call(makeId, null, "lunar:" + asset), json);
    } catch (RuntimeException e) {
      report.tally(NAME, "definitions Lunar doesn't parse (not compared)");
      return;
    }
    if (!l.type("e.c.a.g").isInstance(definition)) return;
    AnimatedCosmetic.Playback mod;
    GekAnimation animations;
    try {
      animations = GekAnimation.parse(JsonParser.parseString(animJson).getAsJsonObject());
      mod = new AnimatedCosmetic(def, null, animations).new Playback();
    } catch (RuntimeException e) {
      report.differ(NAME, "mod rejects a definition Lunar loads", asset, json.length(), String.valueOf(e));
      return;
    }
    Object baked = DiffLunar.call(DiffLunar.method(l.type("e.d.d.a.a.d"), "a", l.type("com.moonsworth.lunar.c.C.B"), l.type("e.d.d.c.c")),
        DiffLunar.call(DiffLunar.method(DiffLunar.getStatic(l.type("e.d.d.a.a.d"), "QC").getClass(), "fromJson", String.class, Class.class),
            DiffLunar.getStatic(l.type("e.d.d.a.a.d"), "QC"), animJson, l.type("e.d.d.a.a.d")),
        null, DiffLunar.getStatic(l.type("e.d.d.c.c"), "Xk"));
    DiffHooks.animations = baked;

    // Lunar's controllers from its own state machine, in a manager made without its constructor.
    Object list = DiffLunar.create(listNew, new ArrayList<>());
    DiffLunar.call(build, DiffLunar.call(stateMachine, definition), null, list);
    @SuppressWarnings("unchecked")
    List<Object> ctrls = (List<Object>) DiffLunar.call(controllers, list);
    Object manager = DiffLunar.allocate(managerType);
    DiffLunar.set(manager, "LY", DiffLunar.call(controllerMap, list));
    DiffLunar.set(manager, "LZ", new HashSet<>());
    DiffLunar.set(manager, "Ma", Double.MAX_VALUE);
    DiffLunar.set(manager, "Mb", Double.NaN);
    DiffLunar.set(manager, "Mc", Double.NaN);
    Object animatable = DiffLunar.allocate(animatableType);
    Object resources = DiffLunar.allocate(resourcesType);
    Class<?> providerType = l.type("e.d.g.e"), entryType = l.type("e.d.g.e$b");
    Object entries = Array.newInstance(entryType, 1);
    Array.set(entries, 0, DiffLunar.create(DiffLunar.constructor(entryType, l.type("com.moonsworth.lunar.c.C.B"), l.type("e.d.d.c.a.b")),
        null, DiffLunar.call(DiffLunar.method(l.type("e.d.d.c.a.b"), "e", l.type("e.d.d.c.d")), null, (Object) null)));
    DiffLunar.set(resources, "LW", DiffLunar.create(DiffLunar.constructor(providerType, entries.getClass()), entries));
    // A real store (its frame tables are clones of it, so assignments persist as in Lunar).
    // Its constructor reaches the live client; only the table pool and the values are needed.
    Object store = DiffLunar.allocate(l.type("e.d.g.c"));
    DiffLunar.set(store, "ahj", DiffLunar.create(DiffLunar.constructor(l.type("it.unimi.dsi.fastutil.objects.ReferenceArrayList"), int.class), 2));
    Object holder = DiffLunar.allocate(holderType);
    DiffLunar.set(holder, "ahU", store);
    Object origin = DiffLunar.call(DiffLunar.method(l.type("com.moonsworth.lunar.c.C.H"), "nh"), null);

    // Every name either side reads, set in each tick's table (Lunar) and context (the mod).
    Set<Object> names = new LinkedHashSet<>(env.spelled(json));
    names.addAll(env.spelled(animJson));
    // And every variable Lunar's baked clips read, implicit ones too (c.distance_moved behind lunar.movewave_sin).
    @SuppressWarnings("unchecked")
    Map<String, Object> clips = (Map<String, Object>) DiffLunar.call(DiffLunar.method(l.type("e.d.c.a.b"), "xm"), baked);
    for (Object clip : clips.values()) names.addAll((Collection<?>) DiffLunar.call(DiffLunar.method(l.type("e.d.c.a.a"), "xe"), clip));
    env.table(env.owner(), names); // learns Lunar's own constants (DiffEnv.intrinsic)
    Map<String, Double> persistent = new HashMap<>();
    Map<String, Object> bones = new LinkedHashMap<>();
    for (String bone : boneNames(animJson)) {
      Object b = DiffLunar.allocate(boneType);
      DiffLunar.set(b, "Pt", bone);
      bones.put(bone, b);
    }
    int samples = 0;
    for (int t = 0; t < TICKS; t++) {
      final int tt = t;
      double time = 100 + t;
      Object st = DiffLunar.create(stateNew, null, null, null, null, time, 0f, origin, null, null, false, false, holder);
      DiffHooks.constant((int) ((t * 0.6180339887) % 1 * (1 << 24)) / (double) (1 << 24));
      DiffLunar.call(DiffLunar.method(l.type("e.d.g.c"), "Cs"), store); // sizes the store to the registry
      // Into the store, which each frame's table clones (Lunar's c.* natives read the store itself).
      Set<Object> all = new LinkedHashSet<>(names);
      all.addAll((Collection<?>) DiffLunar.call(used, manager));
      for (Object v : all) {
        String n = (String) DiffLunar.call(DiffLunar.method(v.getClass(), "name"), v);
        String c = Molang.canonical(n);
        if (c.startsWith("variable.") || c.startsWith("temp.") || c.startsWith("math.")) continue;
        DiffLunar.call(storeSet, store, v, scripted(c, t));
      }
      Object table = DiffLunar.call(cr, store);
      Object qs = DiffLunar.call(queryState, null, store, table);
      DiffLunar.call(managerTime, manager, time);
      List<Object> states = new ArrayList<>();
      String failure = null;
      try {
        for (Object ctrl : ctrls) {
          Object s = DiffLunar.call(tick, ctrl, animatable, st, manager, resources, qs);
          if (s != null) states.add(s);
        }
      } catch (RuntimeException e) {
        failure = String.valueOf(e);
      }
      if (failure != null) {
        report.differ(NAME, "harness error", asset, json.length(), "tick " + t + ": " + failure);
        DiffHooks.stream(-1);
        return;
      }
      Map<String, Object> snapshots = new LinkedHashMap<>();
      Object view = Proxy.newProxyInstance(snapshotsType.getClassLoader(), new Class<?>[] {snapshotsType}, (proxy, m, args) -> switch (m.getName()) {
        case "en" -> {
          Object b = bones.get((String) args[0]);
          yield b == null ? null : snapshots.computeIfAbsent((String) args[0], k -> DiffLunar.call(boneOf, null, b));
        }
        case "c" -> snapshots.computeIfAbsent((String) DiffLunar.call(DiffLunar.method(args[0].getClass(), "name"), args[0]),
            k -> DiffLunar.call(boneOf, null, args[0]));
        default -> InvocationHandler.invokeDefault(proxy, m, args);
      });
      Method resetting = DiffLunar.method(sampleType, "wP");
      try {
        for (Object s : states) if (!(boolean) DiffLunar.call(resetting, s)) {
          DiffLunar.call(apply, null, s, view);
          String dbg = System.getProperty("lunarDiff.dbg");
          if (dbg != null) System.out.println("   Ldbg after tt=" + DiffLunar.call(DiffLunar.method(sampleType, "wN"), s) + " reset=" + DiffLunar.call(DiffLunar.method(sampleType, "wP"), s) + " pos " + (snapshots.get(dbg) == null ? "none" : f(snapshots.get(dbg), "wC")));
        }
        for (Object s : states) if ((boolean) DiffLunar.call(resetting, s)) DiffLunar.call(apply, null, s, view);
      } catch (RuntimeException e) {
        report.differ(NAME, "harness error", asset, json.length(), "tick " + t + " applying: " + e);
        DiffHooks.stream(-1);
        return;
      }
      if (System.getProperty("lunarDiff.dbg") != null && t == Integer.getInteger("lunarDiff.from", 60)) {
        StringBuilder b = new StringBuilder("  VARS t=" + t);
        for (Object v : all) {
          String n = (String) DiffLunar.call(DiffLunar.method(v.getClass(), "name"), v);
          b.append("\n    ").append(n).append(" L=").append(DiffLunar.call(getRaw, v, qs)).append(" M=").append(scripted(lunarName(Molang.canonical(n)), t));
        }
        System.out.println(b);
      }
      DiffLunar.call(release, table);
      // The mod at the same tick and the same query values; its variables persist as Lunar's store does.
      DiffHooks.constant((int) ((t * 0.6180339887) % 1 * (1 << 24)) / (double) (1 << 24));
      Map<String, Double> frame = new HashMap<>();
      Molang.Context ctx = new Molang.Context() {
        public double get(String name) {
          String c = Molang.canonical(name);
          if (c.equals("query.anim_time")) return Double.NaN;
          if (c.startsWith("variable.")) return persistent.getOrDefault(c, Double.NaN);
          Double v = frame.get(c);
          if (v != null) return v;
          return c.startsWith("temp.") ? Double.NaN : scripted(lunarName(c), tt);
        }

        public void set(String name, double value) {
          String c = Molang.canonical(name);
          frame.put(c, value);
          if (!c.startsWith("temp.")) persistent.put(c, value);
        }
      };
      Map<String, GekAnimation.Transform> pose;
      try {
        pose = mod.sample(time / 20.0, ctx);
      } catch (RuntimeException e) {
        report.differ(NAME, "mod error", asset, json.length(), "tick " + t + ": " + e);
        DiffHooks.stream(-1);
        return;
      }
      DiffHooks.stream(-1);
      if (Boolean.getBoolean("lunarDiff.dump") && t >= Integer.getInteger("lunarDiff.from", 60) && t <= Integer.getInteger("lunarDiff.from", 60) + 20) {
        StringBuilder b = new StringBuilder("DUMP " + asset + " t=" + t);
        for (int i = 0; i < ctrls.size(); i++) {
          Object c = ctrls.get(i);
          Object mv = DiffLunar.get(c, "Mv"), mu = DiffLunar.get(c, "Mu");
          b.append("\n  L[").append(i).append("] Mw=").append(DiffLunar.get(c, "Mw")).append(" Ms=").append(DiffLunar.get(c, "Ms"))
              .append(" Mm=").append(DiffLunar.get(c, "Mm")).append(" Mt=").append(DiffLunar.get(c, "Mt"))
              .append(" Mv=").append(mv == null ? null : DiffLunar.call(DiffLunar.method(DiffLunar.get(mv, "MU").getClass(), "name"), DiffLunar.get(mv, "MU")) + "@" + DiffLunar.get(mv, "MX"))
              .append(" Mu=").append(mu == null ? null : DiffLunar.get(mu, "MX"))
              .append(System.getProperty("lunarDiff.dbg") != null ? " vQ=" + DiffLunar.call(DiffLunar.method(l.type("e.d.b.a"), "vQ"), c) + " states=" + states.size() + " Mr=" + (DiffLunar.get(c, "Mr") == null ? null : Arrays.toString((Object[]) DiffLunar.get(DiffLunar.get(c, "Mr"), "Nq"))) : "");
          AnimatedCosmetic.Runner r = mod.runners.get(i);
          b.append("\n  M[").append(i).append("] time=").append(r.time).append(" run=").append(r.run).append(" ticks=").append(r.ticks)
              .append(" anim=").append(r.animation).append(" cur=").append(r.current == null ? null : r.current.clip().name + "@" + r.current.time())
              .append(" prev=").append(r.previous == null ? null : r.previous.time());
        }
        System.out.println(b);
        String probe = System.getProperty("lunarDiff.bone");
        if (probe != null && snapshots.containsKey(probe)) {
          Object sn = snapshots.get(probe);
          GekAnimation.Transform mp = pose.get(probe);
          System.out.println("  L " + probe + " scale " + f(sn, "wy") + " " + f(sn, "wz") + " " + f(sn, "wA") + " pos " + f(sn, "wB") + " " + f(sn, "wC") + " " + f(sn, "wD")
              + " rot " + f(sn, "wE") + " " + f(sn, "wF") + " " + f(sn, "wG"));
          System.out.println("  M " + probe + (mp == null ? " null" : " scale " + Arrays.toString(mp.scale) + " pos " + Arrays.toString(mp.position) + " rot " + Arrays.toString(mp.rotation)));
          for (AnimatedCosmetic.Runner r : mod.runners) {
            if (r.previous != null && GekAnimation.bones(r.previous.clip()).contains(probe)) System.out.println("  M prev rot " + Arrays.toString(GekAnimation.channel(r.previous.clip(), probe, 1, r.previous.time(), r.current.time(), ctx, null, Double.NaN)));
            if (r.current != null && GekAnimation.bones(r.current.clip()).contains(probe)) System.out.println("  M cur rot " + Arrays.toString(GekAnimation.channel(r.current.clip(), probe, 1, r.current.time(), r.current.time(), ctx, null, Double.NaN)));
          }
        }
      }
      samples++;
      String d = differ(snapshots, pose, bones.keySet());
      if (d != null) {
        report.differ(NAME, d.substring(0, d.indexOf(':')), asset, json.length(), "tick " + t + " " + d.substring(d.indexOf(':') + 1));
        return;
      }
    }
    report.covered(NAME, samples * Math.max(1, bones.size()));
  }

  private final Map<String, String> aliases = new HashMap<>();

  /**
   * The name Lunar stores a query under: an alias ({@code query.is_running} for {@code query.is_sprinting}, Lunar's
   * {@code e.d.d.c.e.u}) shares its target's slot, so both sides must read the target's scripted value.
   */
  private String lunarName(String canonical) {
    return aliases.computeIfAbsent(canonical, c -> {
      Object v = DiffLunar.call(variable, null, c);
      return v == null ? c : Molang.canonical((String) DiffLunar.call(DiffLunar.method(v.getClass(), "name"), v));
    });
  }

  /** The first bone channel that differs, as "kind: detail", or null. */
  private String differ(Map<String, Object> snapshots, Map<String, GekAnimation.Transform> pose, Set<String> bones) {
    for (String bone : bones) {
      Object s = snapshots.get(bone);
      GekAnimation.Transform m = pose.get(bone);
      float[] lunar = s == null ? new float[] {1, 1, 1, 0, 0, 0, 0, 0, 0} : new float[] {
          f(s, "wy"), f(s, "wz"), f(s, "wA"), f(s, "wB"), f(s, "wC"), f(s, "wD"), f(s, "wE"), f(s, "wF"), f(s, "wG")};
      double[] mod = m == null ? new double[] {1, 1, 1, 0, 0, 0, 0, 0, 0} : new double[] {m.scale[0], m.scale[1], m.scale[2],
          m.position[0], m.position[1], m.position[2], Math.toRadians(-m.rotation[0]), Math.toRadians(-m.rotation[1]), Math.toRadians(m.rotation[2])};
      for (int k = 0; k < 9; k++) if (lunar[k] != (k < 3 ? 1 : 0)) { animated++; break; }
      String[] names = {"scale x", "scale y", "scale z", "position x", "position y", "position z", "rotation x", "rotation y", "rotation z"};
      for (int k = 0; k < 9; k++) {
        double tol = Math.max(k >= 6 ? 1e-4 : 1e-4 * Math.max(1, Math.abs(lunar[k])), 4 * Math.ulp(lunar[k]));
        if (!(Math.abs(lunar[k] - mod[k]) <= tol))
          return names[k] + ": " + bone + " " + names[k] + ": Lunar " + lunar[k] + ", mod " + mod[k] + (k >= 6 ? " (radians)" : "");
      }
    }
    return null;
  }

  private static float f(Object snapshot, String getter) {
    return (float) DiffLunar.call(DiffLunar.method(snapshot.getClass(), getter), snapshot);
  }

  private static Set<String> boneNames(String animJson) {
    Set<String> out = new LinkedHashSet<>();
    JsonObject root = JsonParser.parseString(animJson).getAsJsonObject();
    if (!root.has("animations")) return out;
    for (Map.Entry<String, JsonElement> clip : root.getAsJsonObject("animations").entrySet())
      if (clip.getValue().isJsonObject() && clip.getValue().getAsJsonObject().has("bones"))
        out.addAll(clip.getValue().getAsJsonObject().getAsJsonObject("bones").keySet());
    return out;
  }
}
