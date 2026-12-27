package lunarviewer;

import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Emotes: every BOBJ action in Lunar's catalog on every player model (and every prop file on its own armature), posed
 * by Lunar's BOBJ library ({@code r.a.a.f.a.b}: loader {@code h}, channel {@code e}, keyframes {@code g}, bones
 * {@code c}) and skinned by its CPU skinning ({@code r.a.a.f.a.a.c.fU}), against {@link BobjModel#pose} and
 * {@link BobjModel#mesh}; and Lunar's action fade ({@code r.a.a.f.a.a.b.b}, five ticks) against the mod's.
 */
final class DiffBobj {
  static final String BONES = "Emote bone matrices (BOBJ actions, Bezier/linear/constant keys)";
  static final String SKIN = "Emote skinning (positions with weight sum, normals, UVs)";
  static final String FADE = "Emote action fade (previous action blended out)";

  private final DiffLunar l;
  private final Method load, compile, initialize, boneReset, boneMatrix, groupApply, skin, expand;
  private final Class<?> renderer, playback, config;
  private final Constructor<?> playbackNew;

  DiffBobj(DiffLunar l) {
    this.l = l;
    Class<?> loader = l.type("r.a.a.f.a.b.h"), data = l.type("r.a.a.f.a.b.h$a"), armature = l.type("r.a.a.f.a.b.b");
    Class<?> bone = l.type("r.a.a.f.a.b.c"), group = l.type("r.a.a.f.a.b.f");
    load = DiffLunar.method(loader, "g", InputStream.class);
    compile = DiffLunar.method(loader, "b", data);
    initialize = DiffLunar.method(armature, "bIo");
    boneReset = DiffLunar.method(bone, "reset");
    boneMatrix = DiffLunar.method(bone, "bIq");
    groupApply = DiffLunar.method(group, "a", bone, float.class);
    renderer = l.type("r.a.a.f.a.a.c");
    skin = DiffLunar.method(renderer, "fU", boolean.class);
    expand = DiffLunar.method(renderer, "bHZ");
    playback = l.type("r.a.a.f.a.a.b.b");
    config = l.type("r.a.a.f.a.a.b.a");
    playbackNew = DiffLunar.constructor(playback, l.type("r.a.a.f.a.b.a"), config, boolean.class);
  }

  Object lunarData(byte[] bobj) {
    return DiffLunar.call(load, null, new ByteArrayInputStream(bobj));
  }

  @SuppressWarnings("unchecked")
  static <T> Map<String, T> map(Object o, String field) {
    return (Map<String, T>) DiffLunar.get(o, field);
  }

  @SuppressWarnings("unchecked")
  static List<Object> list(Object o, String field) {
    return (List<Object>) DiffLunar.get(o, field);
  }

  /** Lunar's pose of {@code armature} for {@code action} at {@code frame}: every bone reset, then the action's groups. */
  void lunarPose(Object armature, Object action, float frame) {
    Map<String, Object> bones = map(armature, "eJN");
    for (Object b : bones.values()) DiffLunar.call(boneReset, b);
    if (action != null)
      for (Object g : DiffBobj.<Object>map(action, "eJL").values()) {
        Object b = bones.get((String) DiffLunar.get(g, "name"));
        if (b != null) DiffLunar.call(groupApply, g, b, frame);
      }
  }

  /** Lunar's skinning matrices ({@code eJQ}) after a pose, by bone name; row-major. */
  Map<String, double[]> lunarMatrices(Object armature) {
    Map<String, double[]> out = new LinkedHashMap<>();
    Object[] matrices = (Object[]) DiffLunar.get(armature, "eJQ");
    for (Object b : list(armature, "eJO")) {
      Object m = DiffLunar.call(boneMatrix, b);
      matrices[(int) DiffLunar.get(b, "index")] = m;
      double[] d = new double[16];
      String[] f = {"m00", "m01", "m02", "m03", "m10", "m11", "m12", "m13", "m20", "m21", "m22", "m23", "m30", "m31", "m32", "m33"};
      for (int i = 0; i < 16; i++) d[i] = ((Number) DiffLunar.get(m, f[i])).doubleValue();
      out.put((String) DiffLunar.get(b, "name"), d);
    }
    return out;
  }

  /** Lunar's skinned vertex stream of a compiled mesh: {x, y, z, w} and normals, per face corner. */
  float[][] lunarSkin(Object mesh, Object armature) {
    Object r = DiffLunar.allocate(renderer);
    DiffLunar.set(r, "eHI", mesh);
    DiffLunar.set(r, "eHJ", armature);
    DiffLunar.call(skin, r, true);
    if ((boolean) DiffLunar.get(r, "eHY")) DiffLunar.call(expand, r);
    return new float[][] {(float[]) DiffLunar.get(r, "eHS"), (float[]) DiffLunar.get(r, "eHT"), (float[]) DiffLunar.get(mesh, "eKs")};
  }

  private static String fmt(double... v) {
    StringBuilder s = new StringBuilder("(");
    for (int i = 0; i < v.length; i++) s.append(i == 0 ? "" : ", ").append(String.format(Locale.ROOT, "%.5f", v[i]));
    return s.append(')').toString();
  }

  /** Frames to sample: every tick and a fraction past some, to the action's end. */
  static float[] frames(double duration) {
    List<Float> out = new ArrayList<>();
    for (int f = 0; f <= Math.ceil(duration); f++) {
      out.add((float) f);
      if (f % 3 == 0) out.add(f + .375f);
    }
    float[] a = new float[out.size()];
    for (int i = 0; i < a.length; i++) a[i] = out.get(i);
    return a;
  }

  /**
   * Compares one model file's armature and meshes over {@code actions} (Lunar's and the mod's, by name). Returns the
   * samples run. {@code meshes} limits which meshes are skinned.
   */
  int compare(String asset, byte[] modelBytes, Map<String, Object> lunarActions, Map<String, BobjAnimation.Action> modActions,
      Set<String> meshes, DiffReport report) throws IOException {
    Object data = lunarData(modelBytes);
    BobjModel mod = BobjModel.parse(new StringReader(new String(modelBytes, StandardCharsets.UTF_8)));
    Map<String, Object> armatures = map(data, "eKp");
    if (armatures.isEmpty()) return 0;
    Object armature = armatures.values().iterator().next();
    DiffLunar.call(initialize, armature);
    @SuppressWarnings("unchecked")
    Map<String, Object> compiled = (Map<String, Object>) DiffLunar.call(compile, null, data);
    int samples = 0;
    for (Map.Entry<String, Object> a : lunarActions.entrySet()) {
      BobjAnimation.Action modAction = modActions.get(a.getKey());
      if (modAction == null) {
        report.differ(BONES, "action missing in the mod", asset, modelBytes.length, a.getKey());
        continue;
      }
      boolean skinned = false;
      for (float frame : frames(modAction.duration)) {
        lunarPose(armature, a.getValue(), frame);
        Map<String, double[]> lm = lunarMatrices(armature), mm = mod.pose(modAction, frame);
        samples++;
        for (Map.Entry<String, double[]> e : lm.entrySet()) {
          double[] m = mm.get(e.getKey());
          if (m == null) {
            report.differ(BONES, "bone missing in the mod", asset, modelBytes.length, e.getKey());
            continue;
          }
          for (int i = 0; i < 16; i++)
            if (!(Math.abs(m[i] - e.getValue()[i]) <= 2e-4 * Math.max(1, Math.abs(e.getValue()[i])))) {
              report.differ(BONES, "matrix", asset, modelBytes.length, a.getKey() + " frame " + frame + " bone " + e.getKey()
                  + " element " + i + ": Lunar " + fmt(e.getValue()) + ", mod " + fmt(m));
              break;
            }
        }
        // Skin each mesh at a few frames per action (the matrices above are compared at every frame).
        if (skinned && frame % 7 != 0) continue;
        skinned = true;
        for (Map.Entry<String, Object> c : compiled.entrySet()) {
          if (!meshes.isEmpty() && !meshes.contains(c.getKey())) continue;
          float[][] lv = lunarSkin(c.getValue(), armature);
          float[] mv = mod.mesh(c.getKey(), mm);
          report.covered(SKIN, 1);
          compareSkin(asset + " " + c.getKey(), modelBytes.length, a.getKey() + " frame " + frame, lv, mv, report);
        }
      }
    }
    return samples;
  }

  private void compareSkin(String asset, long size, String where, float[][] lv, float[] mv, DiffReport report) {
    int n = mv.length / 8;
    if (lv[0].length / 4 != n) {
      report.differ(SKIN, "vertex count", asset, size, where + ": Lunar " + lv[0].length / 4 + ", mod " + n);
      return;
    }
    for (int i = 0; i < n; i++) {
      float w = lv[0][i * 4 + 3];
      double[] lp = {lv[0][i * 4] / w, lv[0][i * 4 + 1] / w, lv[0][i * 4 + 2] / w}, mp = {mv[i * 8], mv[i * 8 + 1], mv[i * 8 + 2]};
      for (int k = 0; k < 3; k++)
        if (!(Math.abs(lp[k] - mp[k]) <= 2e-4)) {
          report.differ(SKIN, "position", asset, size, where + " vertex " + i + ": Lunar " + fmt(lp) + " (w " + w + "), mod " + fmt(mp));
          return;
        }
      double[] ln = {lv[1][i * 3], lv[1][i * 3 + 1], lv[1][i * 3 + 2]};
      double len = Math.sqrt(ln[0] * ln[0] + ln[1] * ln[1] + ln[2] * ln[2]);
      if (len > 0) for (int k = 0; k < 3; k++) ln[k] /= len;
      double[] mn = {mv[i * 8 + 5], mv[i * 8 + 6], mv[i * 8 + 7]};
      if (len > 0)
        for (int k = 0; k < 3; k++)
          if (!(Math.abs(ln[k] - mn[k]) <= 1e-3)) {
            report.differ(SKIN, "normal", asset, size, where + " vertex " + i + ": Lunar " + fmt(ln) + ", mod " + fmt(mn));
            return;
          }
      double[] lu = {lv[2][i * 2], lv[2][i * 2 + 1]}, mu = {mv[i * 8 + 3], mv[i * 8 + 4]};
      if (!(Math.abs(lu[0] - mu[0]) <= 1e-6 && Math.abs(lu[1] - mu[1]) <= 1e-6)) {
        report.differ(SKIN, "UV", asset, size, where + " vertex " + i + ": Lunar " + fmt(lu) + ", mod " + fmt(mu));
        return;
      }
    }
  }

  static final String TIMING = "Emote playback frame (loop wrap, gun_lean restart)";

  /**
   * Lunar's playback clock ({@code r.a.a.f.a.a.b.b}: {@code reset}, {@code update} per tick, {@code cw(partial)}, with
   * the config its emote player builds: defaults, {@code chv} 8 for gun_lean) against {@link LunarEmotes#frame}, for
   * three durations of every emote.
   */
  int compareTiming(Map<String, Object> lunarActions, Map<String, BobjAnimation.Action> modActions,
      com.google.gson.JsonArray emotes, DiffReport report) throws ReflectiveOperationException {
    Class<?> dataType = Class.forName("lunarviewer.LunarEmotes$Data");
    Constructor<?> dataNew = dataType.getDeclaredConstructor();
    dataNew.setAccessible(true);
    Object data = dataNew.newInstance();
    @SuppressWarnings("unchecked")
    Map<String, BobjAnimation.Action> modded = (Map<String, BobjAnimation.Action>) DiffLunar.get(data, "actions");
    modded.putAll(modActions);
    Field field = LunarEmotes.class.getDeclaredField("data");
    field.setAccessible(true);
    Object saved = field.get(null);
    field.set(null, data);
    Method reset = DiffLunar.method(playback, "reset"), update = DiffLunar.method(playback, "update"),
        frame = DiffLunar.method(playback, "cw", float.class);
    int samples = 0;
    try {
      for (com.google.gson.JsonElement e : emotes) {
        LunarEmotes.Definition def = new LunarEmotes.Definition(e.getAsJsonObject());
        Object action = lunarActions.get("emote_" + def.name);
        if (action == null) continue;
        Object cfg = DiffLunar.create(DiffLunar.constructor(config, String.class), "emote_" + def.name);
        if (def.name.equals("gun_lean")) DiffLunar.set(cfg, "chv", 8);
        Object clock = DiffLunar.create(playbackNew, action, cfg, def.looping);
        DiffLunar.call(reset, clock);
        LunarEmotes.Playing playing = new LunarEmotes.Playing(def.id, 0, 0);
        int end = Math.max(def.duration, (int) (modActions.get("emote_" + def.name).duration)) * 3;
        for (int tick = 0; tick < end; tick++) {
          for (float partial : new float[] {0, .5f}) {
            if (!def.looping && tick + partial >= def.duration) continue; // the emote has ended
            double lunar = (float) DiffLunar.call(frame, clock, partial), mod = LunarEmotes.frame(def, playing, tick + partial);
            samples++;
            if (Math.abs(lunar - mod) > 1e-4) {
              report.differ(TIMING, def.looping ? "looping frame" : "frame", "emote_" + def.name, def.duration,
                  "tick " + tick + " + " + partial + ": Lunar " + lunar + ", mod " + mod);
              tick = end;
              break;
            }
          }
          DiffLunar.call(update, clock);
        }
        report.covered(TIMING, 0);
      }
    } finally {
      field.set(null, saved);
    }
    return samples;
  }

  /**
   * A prop file merged into a player model as Lunar loads it ({@code h.a(body, prop)}: its meshes bind to the body's
   * armature by name), skinned over the actions that move it, against the mod's prop mesh posed with the body's
   * matrices and the prop's own.
   */
  int compareProp(String asset, byte[] bodyBytes, byte[] propBytes, Map<String, Object> lunarActions,
      Map<String, BobjAnimation.Action> modActions, DiffReport report) throws IOException {
    Object body = lunarData(bodyBytes), prop = lunarData(propBytes);
    DiffLunar.call(DiffLunar.method(l.type("r.a.a.f.a.b.h"), "a", body.getClass(), prop.getClass()), null, body, prop);
    BobjModel modBody = BobjModel.parse(new StringReader(new String(bodyBytes, StandardCharsets.UTF_8))),
        modProp = BobjModel.parse(new StringReader(new String(propBytes, StandardCharsets.UTF_8)));
    Set<String> propMeshes = new HashSet<>(modProp.meshes.keySet());
    for (Object a : DiffBobj.<Object>map(body, "eKp").values()) DiffLunar.call(initialize, a);
    @SuppressWarnings("unchecked")
    Map<String, Object> compiled = (Map<String, Object>) DiffLunar.call(compile, null, body);
    int samples = 0;
    for (Map.Entry<String, Object> a : lunarActions.entrySet()) {
      BobjAnimation.Action modAction = modActions.get(a.getKey());
      if (modAction == null) continue;
      // Only actions that move one of the prop's bones (or the prop has none and rides the body).
      float[] all = frames(modAction.duration);
      for (int k = 0; k < all.length; k += 9) {
        float frame = all[k];
        for (Object arm : DiffBobj.<Object>map(body, "eKp").values()) {
          lunarPose(arm, a.getValue(), frame);
          lunarMatrices(arm);
        }
        Map<String, double[]> pose = new LinkedHashMap<>(modBody.pose(modAction, frame));
        pose.putAll(modProp.pose(modAction, frame));
        for (String mesh : propMeshes) {
          Object c = compiled.get(mesh);
          if (c == null) continue;
          Object arm = DiffLunar.get(DiffLunar.get(c, "eKx"), "eHJ");
          float[][] lv = lunarSkin(c, arm);
          float[] mv;
          try {
            mv = modProp.mesh(mesh, pose);
          } catch (RuntimeException e) {
            report.differ(SKIN, "mod prop mesh throws", asset + " " + mesh, propBytes.length, a.getKey() + ": " + e);
            continue;
          }
          samples++;
          compareSkin(asset + " " + mesh, propBytes.length, a.getKey() + " frame " + frame, lv, mv, report);
        }
      }
    }
    return samples;
  }

  /**
   * Lunar's fade: the new action playing, the previous one frozen at its frame and blended out over its five fade
   * ticks ({@code b.bIe}, then {@code a(armature, partial, 1 - cu(partial))} each frame), against
   * {@link BobjModel#pose} with the previous action and progress.
   */
  int compareFade(String asset, byte[] modelBytes, String nowName, Object now, BobjAnimation.Action modNow, String beforeName,
      Object before, BobjAnimation.Action modBefore, DiffReport report) throws IOException {
    Object data = lunarData(modelBytes);
    BobjModel mod = BobjModel.parse(new StringReader(new String(modelBytes, StandardCharsets.UTF_8)));
    Object armature = DiffBobj.<Object>map(data, "eKp").values().iterator().next();
    DiffLunar.call(initialize, armature);
    Object cfg = DiffLunar.create(DiffLunar.constructor(config));
    Object current = DiffLunar.create(playbackNew, now, cfg, true), previous = DiffLunar.create(playbackNew, before, cfg, true);
    Method reset = DiffLunar.method(playback, "reset"), update = DiffLunar.method(playback, "update"),
        fade = DiffLunar.method(playback, "bIe"), fading = DiffLunar.method(playback, "bId"),
        progress = DiffLunar.method(playback, "cu", float.class),
        apply = DiffLunar.method(playback, "a", l.type("r.a.a.f.a.b.b"), float.class),
        blend = DiffLunar.method(playback, "a", l.type("r.a.a.f.a.b.b"), float.class, float.class);
    // The previous action played 13 ticks, then the new one starts and the old one fades.
    DiffLunar.call(reset, previous);
    for (int i = 0; i < 13; i++) DiffLunar.call(update, previous);
    DiffLunar.call(reset, current);
    DiffLunar.call(fade, previous);
    // The frame the old action froze at, after Lunar's loop wrap (the mod's LunarEmotes.frame does the same wrap).
    double oldFrame = (float) DiffLunar.get(previous, "eIu");
    int samples = 0;
    for (int tick = 0; tick < 7; tick++) {
      for (float partial : new float[] {0, .25f, .75f}) {
        Map<String, Object> bones = map(armature, "eJN");
        for (Object b : bones.values()) DiffLunar.call(boneReset, b);
        DiffLunar.call(apply, current, armature, partial);
        if ((boolean) DiffLunar.call(fading, previous))
          DiffLunar.call(blend, previous, armature, partial, 1 - (float) DiffLunar.call(progress, previous, partial));
        Map<String, double[]> lm = lunarMatrices(armature);
        Map<String, double[]> mm = mod.pose(modNow, tick + partial, modBefore, oldFrame, (tick + partial) / 5d, null);
        samples++;
        for (Map.Entry<String, double[]> e : lm.entrySet()) {
          double[] m = mm.get(e.getKey());
          if (m == null) continue;
          for (int i = 0; i < 16; i++)
            if (!(Math.abs(m[i] - e.getValue()[i]) <= 2e-4 * Math.max(1, Math.abs(e.getValue()[i])))) {
              report.differ(FADE, "matrix", asset, modelBytes.length, beforeName + " -> " + nowName + " tick " + tick
                  + " + " + partial + " bone " + e.getKey() + ": Lunar " + fmt(e.getValue()) + ", mod " + fmt(m));
              return samples;
            }
        }
      }
      DiffLunar.call(update, current);
      DiffLunar.call(update, previous);
    }
    return samples;
  }
}
