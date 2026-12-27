package lunarviewer;

import java.nio.file.*;
import java.util.*;
import java.util.function.Predicate;

/**
 * Entry point of {@code ./gradlew lunarDiff}: runs every comparison over Lunar's catalog, writes
 * {@code build/lunarDiff/report.md} and fails when anything differs. Skips (and passes) when Lunar isn't installed.
 * Arguments ({@code -PlunarDiff.args="..."}): {@code only=<comparison prefix>}, {@code asset=<path substring>[,<another>...]}.
 */
public final class LunarDiff {
  static final String FRAME = "Mid-emote frame: Lunar's emote body frame in the player model's space (assumed by the placement comparisons)";

  /** Mid-emote wearer states for {@code placement}: a few catalog actions on the default body, at three frames each. */
  static void emoteStates(DiffLunar l, DiffAssets assets, DiffPlacement placement) throws java.io.IOException {
    DiffBobj bobj = new DiffBobj(l);
    com.google.gson.JsonObject catalog = com.google.gson.JsonParser.parseString(assets.text("emotes/emotes.json")).getAsJsonObject();
    Map<String, Object> lunarActions = new LinkedHashMap<>();
    Map<String, BobjAnimation.Action> modActions = new LinkedHashMap<>();
    int files = 0;
    for (com.google.gson.JsonElement a : catalog.getAsJsonArray("actions")) {
      if (files++ >= 3) break;
      byte[] bytes = assets.bytes(a.getAsString().replace("lunar:", ""));
      lunarActions.putAll(DiffBobj.map(bobj.lunarData(bytes), "eJa"));
      modActions.putAll(BobjAnimation.parse(new java.io.StringReader(new String(bytes, java.nio.charset.StandardCharsets.UTF_8))));
    }
    placement.emotes(bobj, assets.bytes("emotes/models/entity/default_simple.bobj"), lunarActions, modActions, 3);
  }

  /** Whether a comparison runs for {@code only=} (every one when empty). */
  static boolean wants(String only, String name) {
    return name.startsWith(only) || only.startsWith(name);
  }

  /** The legacy definitions by name ({@code cosmetics/indexes/hats.json}, {@code bodywear.json}). */
  static Map<String, com.google.gson.JsonObject> legacyIndex(DiffAssets assets) throws java.io.IOException {
    Map<String, com.google.gson.JsonObject> legacy = new HashMap<>();
    for (String group : new String[] {"hats", "bodywear"}) {
      String index = "cosmetics/indexes/" + group + ".json";
      if (assets.has(index))
        for (Map.Entry<String, com.google.gson.JsonElement> e : com.google.gson.JsonParser.parseString(assets.text(index)).getAsJsonObject().entrySet())
          legacy.put(e.getKey(), e.getValue().getAsJsonObject());
    }
    return legacy;
  }

  /**
   * The legacy models by name as the mod reads them ({@link LegacyModel#parse}); the hash is the OBJ's, or "" when the
   * index lacks it.
   */
  static Map<String, LegacyModel> legacyModels(DiffAssets assets) throws java.io.IOException {
    Map<String, LegacyModel> models = new HashMap<>();
    for (String group : new String[] {"hats", "bodywear"}) {
      String index = "cosmetics/indexes/" + group + ".json";
      if (!assets.has(index)) continue;
      for (Map.Entry<String, com.google.gson.JsonElement> e : com.google.gson.JsonParser.parseString(assets.text(index)).getAsJsonObject().entrySet())
        try {
          models.put(e.getKey(), LegacyModel.parse(group, e.getKey(), e.getValue(), ""));
        } catch (RuntimeException unreadable) {
          // Lunar skips it too.
        }
    }
    return models;
  }

  /**
   * Whether the installed Lunar places legacy models from their meshes ({@code e.e.b.g}, from its December 2026 build
   * on), as the mod does. An older Lunar applies the per-model {@code transformations} its old assets had, so the
   * legacy placement and tile comparisons would only measure the format change; they're skipped with a note.
   */
  static boolean bakedLegacyMeshes(DiffLunar l) {
    try {
      l.type("e.e.b.g");
      return true;
    } catch (IllegalStateException older) {
      return false;
    }
  }

  /** A legacy model's mesh, from whichever index names it. */
  static ObjMesh legacyMesh(DiffAssets assets, String name) throws java.io.IOException {
    for (String group : new String[] {"hats", "bodywear"}) {
      String obj = LegacyModel.objPath(group, name);
      if (assets.has(obj)) return ObjMesh.read(new java.io.StringReader(assets.text(obj)));
    }
    throw new java.io.FileNotFoundException("No OBJ for legacy model " + name);
  }

  static final String OLD_LEGACY = "skipped: the installed Lunar predates its baked legacy meshes (December 2026); update Lunar to compare";

  /** Each legacy definition as worn by the catalog's items of each category using it: {name, category}. */
  static List<String[]> legacyWorn(DiffAssets assets, Map<String, String> options, Predicate<String> wanted) throws java.io.IOException {
    Map<String, com.google.gson.JsonObject> legacy = legacyIndex(assets);
    Set<String> worn = new TreeSet<>();
    if (assets.has("cosmetics.json"))
      for (com.google.gson.JsonElement e : com.google.gson.JsonParser.parseString(assets.text("cosmetics.json")).getAsJsonArray()) {
        com.google.gson.JsonObject item = e.getAsJsonObject();
        if (item.has("indexType") && item.has("category") && legacy.containsKey(item.get("indexType").getAsString())
            && !(item.has("geckolibCosmetic") && item.get("geckolibCosmetic").getAsBoolean()))
          worn.add(item.get("indexType").getAsString() + " " + item.get("category").getAsString());
      }
    List<String[]> out = new ArrayList<>();
    for (String w : worn) {
      String name = w.substring(0, w.indexOf(' ')), category = w.substring(w.indexOf(' ') + 1);
      if (options.containsKey("asset") && !wanted.test(name)) continue;
      out.add(new String[] {name, category});
    }
    return out;
  }

  public static void main(String[] args) throws Exception {
    Map<String, String> options = new HashMap<>();
    for (String a : args) {
      int eq = a.indexOf('=');
      if (eq > 0) options.put(a.substring(0, eq), a.substring(eq + 1));
    }
    Optional<DiffLunar> lunar = DiffLunar.open();
    if (lunar.isEmpty()) return;
    DiffLunar l = lunar.get();
    System.out.println("lunarDiff: Lunar " + l.jar + ", bake " + l.bake);
    Path project = Paths.get("").toAbsolutePath();
    DiffAssets assets = new DiffAssets(l.jar, project);
    // asset=a,b,c: any of the substrings.
    Predicate<String> wanted = p -> !options.containsKey("asset") || Arrays.stream(options.get("asset").split(",")).anyMatch(p::contains);
    String only = options.getOrDefault("only", "");
    List<String> data = new ArrayList<>();
    for (String p : assets.index.keySet())
      if ((p.endsWith(".json") || p.endsWith(".obj") || p.endsWith(".bobj") || p.endsWith(".mcmeta") || p.endsWith(".molang"))
          && wanted.test(p))
        data.add(p);
    System.out.println("lunarDiff: " + assets.index.size() + " assets in the index, " + data.size() + " data files");
    Map<String, String> failed = assets.prefetch(data);
    System.out.println("lunarDiff: downloaded " + assets.downloaded + ", unavailable " + failed.size());
    DiffReport report = new DiffReport();
    if (assets.has("cosmetics.json"))
      for (com.google.gson.JsonElement e : com.google.gson.JsonParser.parseString(assets.text("cosmetics.json")).getAsJsonArray()) {
        com.google.gson.JsonObject item = e.getAsJsonObject();
        if (item.has("geckolibCosmetic") && item.get("geckolibCosmetic").getAsBoolean() && item.has("resource") && item.has("category"))
          DiffPlacement.categories.putIfAbsent(item.get("resource").getAsString().replace("lunar:", ""), item.get("category").getAsString());
      }
    // Lunar draws suits (NONE-attached GEK) mid-emote from its emote body's frame with no bone (e.e.b.d.a): at its
    // origin, the feet, then 1.51 further down, so under the floor. Only dino_tail draws mid-emote (the rest set
    // show_during_emote false). Not ported until it's checked in Lunar.
    report.expect(DiffPlacement.GEK, "matrix (NONE", (asset, detail) -> detail.contains(" frame "),
        "suits mid-emote: Lunar's own path draws them 1.51 blocks lower (below the feet), which looks like a bug; the mod keeps them on the body. Needs a look in Lunar (emote while wearing dino_tail) before porting");
    failed.forEach((p, why) -> report.note("assets", "unavailable: " + p + " (" + why + ")"));

    if (options.containsKey("eval")) {
      // Debugging aid: -PlunarDiff.args="eval=<expression>" prints both engines' values.
      DiffMolang molang = new DiffMolang(l, new DiffEnv(l, assets));
      molang.compare("(eval)", options.get("eval").replace('_', ' ').replace("~", "_"), report);
      System.out.println(report.render());
      return;
    }
    if ("gek".startsWith(only) || only.startsWith("gek")) {
      DiffGek gek = new DiffGek(l);
      report.begin(DiffGek.NAME);
      for (String p : data)
        if (p.endsWith(".geo.json") && !failed.containsKey(p))
          try {
            int n = gek.compare(p, assets.text(p), report);
            if (n > 0) report.covered(DiffGek.NAME, n);
          } catch (Exception e) {
            report.differ(DiffGek.NAME, "harness error", p, 0, String.valueOf(e));
          }
    }

    if ("anim".startsWith(only) || only.startsWith("anim")) {
      DiffGekAnim anim = new DiffGekAnim(l, new DiffEnv(l, assets));
      report.begin(DiffGekAnim.NAME);
      for (String p : data)
        if (p.endsWith(".anim.json") && p.startsWith("cosmetics/") && !failed.containsKey(p))
          try {
            int n = anim.compare(p, assets.text(p), report, l);
            if (n > 0) report.covered(DiffGekAnim.NAME, n);
            else report.tally(DiffGekAnim.NAME, "animation files with no bone keyframes (particle or sound only)");
          } catch (Exception e) {
            report.differ(DiffGekAnim.NAME, "harness error", p, 0, String.valueOf(e));
            if (Boolean.getBoolean("lunarDiff.dump")) e.printStackTrace();
          }
    }

    if ("molang".startsWith(only) || only.startsWith("molang")) {
      DiffMolang molang = new DiffMolang(l, new DiffEnv(l, assets));
      report.begin(DiffMolang.NAME);
      int synthetic = 0;
      for (String x : molang.synthetic(l)) if (molang.compare("(synthetic)", x, report)) synthetic++;
      report.note(DiffMolang.NAME, synthetic + " synthetic expressions (every registered function over an argument grid, operators)");
      for (String p : data)
        if ((p.endsWith(".anim.json") || p.endsWith(".gek.json")) && p.startsWith("cosmetics/") && !failed.containsKey(p))
          try {
            Set<String> expressions = new TreeSet<>();
            DiffMolang.collect(com.google.gson.JsonParser.parseString(assets.text(p)), "", expressions);
            int n = 0;
            for (String x : expressions) if (molang.compare(p, x, report)) n++;
            if (n > 0) report.covered(DiffMolang.NAME, n);
          } catch (Exception e) {
            report.differ(DiffMolang.NAME, "harness error", p, 0, String.valueOf(e));
            if (Boolean.getBoolean("lunarDiff.dump")) e.printStackTrace();
          }
    }

    if ("emote".startsWith(only) || only.startsWith("emote")) {
      DiffBobj bobj = new DiffBobj(l);
      report.begin(DiffBobj.BONES);
      report.begin(DiffBobj.SKIN);
      report.begin(DiffBobj.FADE);
      com.google.gson.JsonObject catalog = com.google.gson.JsonParser.parseString(assets.text("emotes/emotes.json")).getAsJsonObject();
      Map<String, Object> lunarActions = new LinkedHashMap<>();
      Map<String, BobjAnimation.Action> modActions = new LinkedHashMap<>();
      for (com.google.gson.JsonElement a : catalog.getAsJsonArray("actions")) {
        String path = a.getAsString().replace("lunar:", "");
        if (!wanted.test(path) && options.containsKey("asset") && !options.get("asset").startsWith("emote_")) continue;
        byte[] bytes = assets.bytes(path);
        lunarActions.putAll(DiffBobj.map(bobj.lunarData(bytes), "eJa"));
        modActions.putAll(BobjAnimation.parse(new java.io.StringReader(new String(bytes, java.nio.charset.StandardCharsets.UTF_8))));
      }
      if (options.containsKey("asset") && options.get("asset").startsWith("emote_")) {
        lunarActions.keySet().retainAll(Set.of(options.get("asset")));
      }
      report.begin(DiffBobj.TIMING);
      report.covered(DiffBobj.TIMING, bobj.compareTiming(lunarActions, modActions, catalog.getAsJsonArray("emotes"), report));
      for (String model : List.of("default_simple", "slim_simple", "default", "slim", "default_1_7")) {
        String path = "emotes/models/entity/" + model + ".bobj";
        if (!assets.has(path)) continue;
        int n = bobj.compare(path, assets.bytes(path), lunarActions, modActions, Set.of(), report);
        if (n > 0) report.covered(DiffBobj.BONES, n);
        List<String> names = new ArrayList<>(lunarActions.keySet());
        for (int i = 0; i + 1 < names.size() && i < 24 && model.endsWith("simple"); i += 2) {
          int f = bobj.compareFade(path, assets.bytes(path), names.get(i), lunarActions.get(names.get(i)), modActions.get(names.get(i)),
              names.get(i + 1), lunarActions.get(names.get(i + 1)), modActions.get(names.get(i + 1)), report);
          report.covered(DiffBobj.FADE, f);
        }
      }
      List<String> props = new ArrayList<>(List.of("lunar:emotes/models/props_simple.bobj"));
      for (com.google.gson.JsonElement p : catalog.getAsJsonArray("props")) props.add(p.getAsString());
      for (String prop : props) {
        String path = prop.replace("lunar:", "");
        if (!assets.has(path)) continue;
        for (String model : List.of("default_simple", "slim_simple")) {
          int n = bobj.compareProp(path + " on " + model, assets.bytes("emotes/models/entity/" + model + ".bobj"),
              assets.bytes(path), lunarActions, modActions, report);
          if (n > 0) report.covered(DiffBobj.SKIN, n);
        }
      }
    }

    if ("particle".startsWith(only) || only.startsWith("particle")) {
      DiffParticleMolang pm = new DiffParticleMolang(l);
      report.begin(DiffParticleMolang.NAME);
      List<String> synthetic = List.of("1/0", "5%0", "0.1+0.2==0.3", "1!=1.000001", "-2^2", "2^3^2", "1?2:3", "0?2",
          "math.lerp(0,10,2)", "math.lerprotate(350,10,0.5)", "math.asin(2)", "math.acos(-2)", "math.sin(90)",
          "math.cos(180)", "math.round(-2.5)", "math.trunc(-2.7)", "math.mod(-7,3)", "math.clamp(5,3,1)",
          "math.min(1,2)", "math.max(1,2)", "math.pow(2,0.5)", "math.sqrt(-4)", "math.ln(-1)", "math.hermite_blend(0.3)",
          "v.x = 3; v.x * 2", "v.y = 2; return v.y + 1;", "(1 > 0) && (2 > 1)", "!0.5", "-(-3)", "q.x ?? 4");
      int n = 0;
      for (String x : synthetic) if (pm.compare("(synthetic)", x, report)) n++;
      report.note(DiffParticleMolang.NAME, n + " synthetic expressions");
      for (String p : data)
        if (p.startsWith("particles/") && p.endsWith(".json") && !failed.containsKey(p))
          try {
            Set<String> expressions = new TreeSet<>();
            DiffMolang.collect(com.google.gson.JsonParser.parseString(assets.text(p)), "", expressions);
            int c = 0;
            for (String x : expressions) if (pm.compare(p, x, report)) c++;
            if (c > 0) report.covered(DiffParticleMolang.NAME, c);
          } catch (Exception e) {
            report.differ(DiffParticleMolang.NAME, "harness error", p, 0, String.valueOf(e));
          }
    }

    if ("obj".startsWith(only) || only.startsWith("obj")) {
      DiffObj obj = new DiffObj(l);
      report.begin(DiffObj.NAME);
      for (String p : data)
        if (p.endsWith(".obj") && !failed.containsKey(p))
          try {
            report.covered(DiffObj.NAME, obj.compare(p, assets.bytes(p), report));
          } catch (Exception e) {
            report.differ(DiffObj.NAME, "harness error", p, 0, String.valueOf(e));
          }
    }

    if ("sprite".startsWith(only) || only.startsWith("sprite")) {
      DiffSprite sprite = new DiffSprite(l);
      report.begin(DiffSprite.NAME);
      for (String p : data) {
        if (!p.endsWith(".mcmeta") || failed.containsKey(p)) continue;
        String texture = p.substring(0, p.length() - ".mcmeta".length());
        if (!assets.has(texture)) continue;
        try {
          int[] size = DiffSprite.dimensions(assets.head(texture, 64));
          if (size == null) {
            report.differ(DiffSprite.NAME, "harness: unreadable image header", texture, 0, "");
            continue;
          }
          // The frame height the mod assumes when the mcmeta gives none (Assets, LunarEmotes).
          int fallback = size[0];
          if (texture.startsWith("cosmetics/cloaks/")) fallback = size[0] * 17 / 22;
          else if (texture.startsWith("cosmetics/models/gek/")) {
            String geo = texture.substring(0, texture.lastIndexOf('.')) + ".geo.json";
            if (assets.has(geo)) {
              GekModel g = GekModel.parse(com.google.gson.JsonParser.parseString(assets.text(geo)).getAsJsonObject());
              fallback = Math.max(1, size[0] * g.textureHeight / g.textureWidth);
            }
          }
          int n = sprite.compare(texture, assets.text(p), size[0], size[1], fallback, report);
          if (n > 0) report.covered(DiffSprite.NAME, n);
        } catch (Exception e) {
          report.differ(DiffSprite.NAME, "harness error", texture, 0, String.valueOf(e));
        }
      }
    }

    if ("emitter".startsWith(only) || only.startsWith("emitter")) {
      DiffParticles particles = new DiffParticles(l);
      report.begin(DiffParticles.TICKS);
      report.begin(DiffParticles.QUADS);
      for (String p : data)
        if (p.startsWith("particles/schemes/") && p.endsWith(".json") && !failed.containsKey(p))
          try {
            particles.compare(p, assets.text(p), report);
          } catch (Exception e) {
            report.differ(DiffParticles.TICKS, "harness error", p, 0, String.valueOf(e));
            if (Boolean.getBoolean("lunarDiff.dump")) e.printStackTrace();
          }
      report.note(DiffParticles.TICKS, "each scheme twice: no world, then a floor, a wall and per-block light; "
          + particles.collided + " particle-ticks after a collision bounce");
    }

    if ("controller".startsWith(only) || only.startsWith("controller")) {
      DiffControllers controllers = new DiffControllers(l, new DiffEnv(l, assets));
      report.begin(DiffControllers.NAME);
      for (String p : data)
        if (p.startsWith("cosmetics/") && p.endsWith(".gek.json") && !failed.containsKey(p))
          try {
            controllers.compare(p, assets.text(p), assets, report);
          } catch (Exception e) {
            report.differ(DiffControllers.NAME, "harness error", p, 0, String.valueOf(e));
            if (Boolean.getBoolean("lunarDiff.dump")) e.printStackTrace();
          }
      report.note(DiffControllers.NAME, DiffControllers.TICKS + " ticks per cosmetic; " + controllers.animated + " bone samples away from rest");
    }

    // Lunar's client singleton, for the comparisons from here on that read its services (wings' attachment, the
    // Locker, cloaks, draw decisions); the ones above must not see one.
    DiffClient client = wants(only, "placement") || wants(only, "glstate") || wants(only, "ui") || wants(only, "cloak") || wants(only, "draw")
        ? new DiffClient(l) : null;

    if ("placement".startsWith(only) || only.startsWith("placement")) {
      DiffPlacement placement = new DiffPlacement(l);
      emoteStates(l, assets, placement);
      report.begin(DiffPlacement.GEK);
      report.begin(DiffPlacement.SUITS);
      for (String p : data)
        if (p.startsWith("cosmetics/") && p.endsWith(".gek.json") && !failed.containsKey(p))
          try {
            placement.gek(p, assets.text(p), assets, report);
          } catch (Exception e) {
            report.differ(DiffPlacement.GEK, "harness error", p, 0, String.valueOf(e));
            if (Boolean.getBoolean("lunarDiff.dump")) e.printStackTrace();
          }
      report.begin(DiffPlacement.LEGACY);
      if (!bakedLegacyMeshes(l)) report.note(DiffPlacement.LEGACY, OLD_LEGACY);
      else for (String[] w : legacyWorn(assets, options, wanted)) {
        String name = w[0], category = w[1];
        try {
          placement.legacy(name, legacyIndex(assets).get(name), legacyMesh(assets, name), category, report);
        } catch (Exception x) {
          report.differ(DiffPlacement.LEGACY, "harness error", name, 0, String.valueOf(x));
          if (Boolean.getBoolean("lunarDiff.dump")) x.printStackTrace();
        }
      }
    }

    // Lunar's render system and the mod's blank client, started once (Lunar's services can't be registered twice).
    DiffRender render = null;
    DiffGlState gl = null;
    if (wants(only, "glstate") || wants(only, "ui") || wants(only, "cloak") || wants(only, "draw")) {
      render = new DiffRender(l);
      gl = new DiffGlState(l, render);
    }

    if (wants(only, "glstate")) {
      DiffCloak cloak = new DiffCloak(l, render);
      report.begin(DiffGlState.NAME);
      report.begin(DiffGlState.DIRTY);
      report.begin(DiffGlState.READS);
      gl.gek(report);
      gl.buffers(report);
      gl.legacy(report);
      gl.staticCloak(report);
      gl.cloth(report, cloak);
      gl.sprays(report);
      gl.crowdReads(report);
      // Every emote mesh material Lunar 1.8 draws: the simple body configs' meshes (Use Simple Emote Models, on by
      // default and not offered by the mod) and emotes.json's props.
      List<String> materials = new ArrayList<>();
      for (String path : List.of("emotes/models/entity/default_simple.json", "emotes/models/entity/slim_simple.json", "emotes/emotes.json"))
        if (assets.has(path))
          for (Map.Entry<String, com.google.gson.JsonElement> e : com.google.gson.JsonParser.parseString(assets.text(path)).getAsJsonObject()
              .getAsJsonObject("meshes").entrySet())
            materials.add(e.getValue().toString());
      gl.emoteMeshes(report, materials);
      DiffParticles particles = new DiffParticles(l);
      int schemes = 0;
      for (String p : data)
        if (p.startsWith("particles/schemes/") && p.endsWith(".json") && !failed.containsKey(p))
          try {
            gl.particles(report, particles, p, assets.text(p));
            schemes++;
          } catch (Exception e) {
            report.differ(DiffGlState.NAME, "harness error", p, 0, String.valueOf(e));
            if (Boolean.getBoolean("lunarDiff.dump")) e.printStackTrace();
          }
      report.begin(DiffCloak.CLOTH);
      cloak.attachment(report);
      DiffPlacement placement = new DiffPlacement(l);
      emoteStates(l, assets, placement);
      cloak.midEmote(report, placement);
      // The mid-emote frame: Lunar's emote renderer (r.a.a.f.a.a.b.f.a(n, a, d, d, d, f)) draws from the entity's
      // position, scaled by its body config's scale, turned 360 - body yaw; vanilla's model frame is the entity's position
      // turned 180 - body yaw, scaled (-1, -1, 1) and 0.9375, moved 1.5078125 down. Their ratio, with each body config's
      // scale as Lunar loads it (emotes/models/entity/<model>.json), against the frame the placement comparisons assume.
      report.begin(FRAME);
      for (String m : List.of("default_simple", "slim_simple", "default", "slim", "default_1_7")) {
        String path = "emotes/models/entity/" + m + ".json";
        if (!assets.has(path)) continue;
        double scale = com.google.gson.JsonParser.parseString(assets.text(path)).getAsJsonObject().get("scale").getAsDouble();
        double[] frame = GlRecorder.identity();
        frame[0] = scale / .9375;
        frame[5] = frame[10] = -scale / .9375;
        frame[13] = 1.5078125;
        String d = DiffPlacement.differ(frame, DiffPlacement.frame(placement.emoting().get(0), GlRecorder.identity()));
        if (d != null) report.differ(FRAME, "frame", path, 0, d);
        else report.covered(FRAME, 1);
      }
    }


    if (wants(only, "ui")) {
      DiffPlacement placement = new DiffPlacement(l);
      DiffUi ui = new DiffUi(l, render, placement);
      report.begin(DiffUi.TABLE);
      ui.table(report);
      report.begin(DiffUi.VIEW);
      ui.views(report);
      report.begin(DiffUi.ALONE);
      for (String p : data)
        if (p.startsWith("cosmetics/") && p.endsWith(".gek.json") && !failed.containsKey(p))
          try {
            ui.gek(p, assets.text(p), assets, report);
          } catch (Exception e) {
            report.differ(DiffUi.ALONE, "harness error", p, 0, String.valueOf(e));
            if (Boolean.getBoolean("lunarDiff.dump")) e.printStackTrace();
          }
      if (!bakedLegacyMeshes(l)) report.note(DiffUi.ALONE, "legacy tiles " + OLD_LEGACY);
      else for (String[] w : legacyWorn(assets, options, wanted))
        try {
          ui.legacy(w[0], legacyIndex(assets).get(w[0]), legacyModels(assets).get(w[0]), legacyMesh(assets, w[0]), w[1], report);
        } catch (Exception e) {
          report.differ(DiffUi.ALONE, "harness error", w[0], 0, String.valueOf(e));
          if (Boolean.getBoolean("lunarDiff.dump")) e.printStackTrace();
        }
      try {
        ui.cloak(report);
      } catch (Exception e) {
        report.differ(DiffUi.ALONE, "harness error", "cloak", 0, String.valueOf(e));
        e.printStackTrace(System.out);
        if (Boolean.getBoolean("lunarDiff.dump")) e.printStackTrace();
      }
    }

    if (wants(only, "cloak")) {
      DiffPlacement placement = new DiffPlacement(l);
      emoteStates(l, assets, placement);
      report.begin(DiffCloak.STATIC);
      try {
        new DiffCloak(l, render).staticCloak(report, placement);
      } catch (Exception e) {
        report.differ(DiffCloak.STATIC, "harness error", "static cloak", 0, String.valueOf(e));
        e.printStackTrace(System.out);
      }
    }

    if (wants(only, "draw")) {
      DiffPlacement placement = new DiffPlacement(l);
      emoteStates(l, assets, placement);
      report.begin(DiffDraw.NAME);
      report.begin(DiffDraw.FIRST_PERSON);
      report.begin(DiffDraw.WITH_CLOAK);
      try {
        DiffDraw draw = new DiffDraw(l, render, placement, client, new DiffCloak(l, render));
        draw.compare(draw.items(data, assets, failed), report);
        if (draw.legacyUnreadable > 0)
          report.note(DiffDraw.NAME, draw.legacyUnreadable + " legacy kinds skipped: the installed Lunar can't read the current"
              + " (December 2026) hats/bodywear index entries; update Lunar to compare");
      } catch (Exception e) {
        report.differ(DiffDraw.NAME, "harness error", "draw matrix", 0, String.valueOf(e));
        e.printStackTrace(System.out);
      }
    }

    if ("cloth".startsWith(only) || only.startsWith("cloth")) {
      report.begin(DiffCloth.SIM);
      report.begin(DiffCloth.MESH);
      new DiffCloth(l).compare(report);
    }

    // Last: it replaces Lunar's query functions with constants, which the comparisons above must not see.
    if ("context".startsWith(only) || only.startsWith("context")) {
      report.begin(DiffContext.NAME);
      new DiffContext(l, new DiffEnv(l, assets)).compare(report);
    }

    Path out = project.resolve("build/lunarDiff/report.md");
    report.write(out);
    System.out.println(report.render());
    System.out.println("lunarDiff: report at " + out);
    if (report.total() > 0) {
      System.out.println("lunarDiff: " + report.total() + " differences");
      System.exit(1);
    }
  }
}
