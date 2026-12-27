package lunarviewer;

import com.google.gson.*;
import java.lang.reflect.*;
import java.lang.reflect.Proxy;
import java.util.*;
import net.minecraft.client.render.model.Model;
import net.minecraft.client.render.model.ModelPart;

/**
 * Where cosmetics draw on a player: the matrix from the player model's space to a cosmetic mesh, Lunar's against the
 * mod's, for every GEK and legacy cosmetic over a grid of wearer states.
 *
 * <p>Lunar's side is its own placement code: the GEK path of its cosmetic renderer ({@code u.h.i.a}: crouch, the
 * attached part through {@code c.f.c.d.b}, {@code Rz(pi)·T(0,-1.51)}, the chestplate lift {@code e.e.b.d.a}, the
 * definition's transformations with their {@code util.bo$c} conditions, then {@code e.e.b.d.a}'s Swap Arm mirror) and
 * the legacy one ({@code e.e.b.e.a}), on Lunar's attachment classes made by its own factory ({@code e.f.b.a}). The
 * player and its model are proxies of Lunar's bridge interfaces answering the scenario (armour, crouching, the model
 * parts' pivots and angles). {@link DiffRedirect} drops the animation-frame plumbing in {@code u.h.i} (the frame and its
 * render context), which the matrix doesn't read. The mod's side is {@link Placement}, recorded by the fake GL
 * ({@link GlRecorder}).
 *
 * <p>Lunar's GEK matrix ends in its bake's frame (blocks, X negated); the mod's in mesh pixels, so Lunar's is compared
 * times {@code diag(-1/16, 1/16, 1/16)}.
 */
final class DiffPlacement {
  static final String GEK = "Placement: GEK cosmetics on a player (matrix to the mesh)";
  static final String LEGACY = "Placement: legacy OBJ cosmetics on a player (matrix to the mesh)";
  static final String SUITS = "Suits (NONE-attached GEK): armour bones following the player model (posed mesh), on a player and mid-emote";

  /** One wearer state. Part angles in radians, pivots in pixels; {@code dummy}: a Locker mannequin. */
  record Scenario(String name, boolean sneaking, boolean slim, boolean helmet, boolean chestplate, boolean leggings,
      boolean boots, boolean hatPixels, boolean dummy, boolean firstPerson, JsonObject settings, float[][] parts,
      Object emote, Map<String, double[]> pose, Map<String, double[]> global) {
    Scenario(String name, boolean sneaking, boolean slim, boolean helmet, boolean chestplate, boolean leggings, boolean boots,
        boolean hatPixels, boolean dummy, boolean firstPerson, JsonObject settings, float[][] parts) {
      this(name, sneaking, slim, helmet, chestplate, leggings, boots, hatPixels, dummy, firstPerson, settings, parts, null, null, null);
    }

    boolean emoting() {
      return emote != null;
    }
  }

  /** The vanilla biped's parts (head, body, right arm, left arm, right leg, left leg): pivot x y z, angle x y z. */
  static float[][] parts(boolean sneaking, boolean slim, float headYaw, float headPitch, float swing) {
    float arm = slim ? 2.5F : 2F;
    float[][] p = {
        {0, 0, 0, headPitch, headYaw, 0},
        {0, 0, 0, 0, 0, 0},
        {-5, arm, 0, swing, 0, .05F},
        {5, arm, 0, -swing, 0, -.05F},
        {-1.9F, 12, .1F, -swing * 1.4F, 0, 0},
        {1.9F, 12, .1F, swing * 1.4F, 0, 0}};
    if (sneaking) {
      // ModelBiped.setRotationAngles with isSneak.
      p[1][3] = .5F;
      p[2][3] += .4F;
      p[3][3] += .4F;
      p[4][2] = p[5][2] = 4;
      p[4][1] = p[5][1] = 9;
      p[0][1] = 1;
    }
    return p;
  }

  /** Emote states added by {@link #emotes}. */
  private final List<Scenario> emoting = new ArrayList<>();

  /** The mid-emote wearer states {@link #emotes} added. */
  List<Scenario> emoting() {
    return emoting;
  }

  private List<Scenario> all() {
    List<Scenario> out = new ArrayList<>(scenarios());
    out.addAll(emoting);
    return out;
  }

  /**
   * Adds wearer states mid-emote: {@code actions} posed on the body model at a few frames by Lunar's BOBJ library
   * (its armature then sits in an emote controller, {@code r.a.a.b.a.a.eGY.eHG.eHz[0].eHJ}, as Lunar's placement reads
   * it) and by the mod's ({@link BobjModel#pose}; each bone's pose times its bind is what {@link LunarEmotes#boneMatrix} hands {@link Placement}).
   */
  void emotes(DiffBobj bobj, byte[] model, Map<String, Object> lunarActions, Map<String, BobjAnimation.Action> modActions, int count) throws java.io.IOException {
    Object data = bobj.lunarData(model);
    BobjModel mod = BobjModel.parse(new java.io.StringReader(new String(model, java.nio.charset.StandardCharsets.UTF_8)));
    Object armature = DiffBobj.<Object>map(data, "eKp").values().iterator().next();
    DiffLunar.call(DiffLunar.method(armature.getClass(), "bIo"), armature);
    int n = 0;
    for (Map.Entry<String, Object> a : lunarActions.entrySet()) {
      BobjAnimation.Action action = modActions.get(a.getKey());
      if (action == null || n++ >= count) continue;
      for (double f : new double[] {0, action.duration * .37, action.duration * .81}) {
        // Each state keeps its own armature, posed now.
        Object own = DiffBobj.<Object>map(bobj.lunarData(model), "eKp").values().iterator().next();
        DiffLunar.call(DiffLunar.method(own.getClass(), "bIo"), own);
        bobj.lunarPose(own, a.getValue(), (float) f);
        bobj.lunarMatrices(own);
        Map<String, double[]> pose = mod.pose(action, (float) f), global = new LinkedHashMap<>();
        // As LunarEmotes keeps them: each bone's pose times its bind.
        for (BobjModel.Bone bone : mod.bones.values()) global.put(bone.name, BobjModel.mul(pose.get(bone.name), bone.bind));
        emoting.add(new Scenario(a.getKey() + " frame " + (float) f, false, false, false, true, false, false, true, false, false,
            new JsonObject(), parts(false, false, 0, 0, 0), controller(own, true, true), pose, global));
      }
    }
  }

  /**
   * Lunar's emote controller holding a posed armature where its placement looks, and an emote definition
   * ({@code r.a.a.d.a.b}) with the given flags: renderCloak ({@code bHE}), renderWings ({@code bHH}), and bodywear
   * ({@code bHI}, read from Minecraft 1.12 on only).
   */
  Object controller(Object armature, boolean renderCloak, boolean renderWings) {
    Object c = controller(armature);
    Object emote = DiffLunar.allocate(l.type("r.a.a.d.a.b"));
    DiffLunar.set(emote, "eHj", renderCloak);
    DiffLunar.set(emote, "eHk", renderWings);
    DiffLunar.set(emote, "eHl", true);
    DiffLunar.set(c, "eHa", emote);
    return c;
  }

  /** As {@link #controller(Object, boolean, boolean)}, with no emote definition (Lunar's {@code bHD} false). */
  private Object controller(Object armature) {
    Object c = DiffLunar.allocate(l.type("r.a.a.b.a.a"));
    Object gy = DiffLunar.allocate(fieldType(c.getClass(), "eGY"));
    DiffLunar.set(c, "eGY", gy);
    Object hg = DiffLunar.allocate(fieldType(gy.getClass(), "eHG"));
    DiffLunar.set(gy, "eHG", hg);
    Object r = DiffLunar.allocate(l.type("r.a.a.f.a.a.c"));
    DiffLunar.set(r, "eHJ", armature);
    DiffLunar.set(hg, "eHz", new ArrayList<>(List.of(r)));
    return c;
  }

  private static Class<?> fieldType(Class<?> c, String name) {
    for (Class<?> k = c; k != null; k = k.getSuperclass())
      try {
        return k.getDeclaredField(name).getType();
      } catch (NoSuchFieldException ignored) {
      }
    throw new IllegalStateException("No field " + name + " on " + c.getName());
  }

  static List<Scenario> scenarios() {
    List<Scenario> out = new ArrayList<>();
    JsonObject plain = new JsonObject(), swap = new JsonObject(), under = new JsonObject(), hat = new JsonObject();
    swap.addProperty("flipShoulder", true);
    under.addProperty("showOverChestplate", false);
    under.addProperty("showHatsOverHelmet", false);
    under.addProperty("showOverLeggings", false);
    hat.addProperty("hatHeightOffset", 2.5);
    float[] yaws = {-.6F, 0, .7F};
    for (boolean slim : new boolean[] {false, true})
      for (boolean sneaking : new boolean[] {false, true})
        for (float yaw : yaws)
          out.add(new Scenario((slim ? "slim" : "classic") + (sneaking ? ", sneaking" : "") + ", head yaw " + yaw, sneaking, slim,
              false, false, false, false, false, false, false, plain, parts(sneaking, slim, yaw, .25F, .35F)));
    out.add(new Scenario("full armour", false, false, true, true, true, true, true, false, false, plain, parts(false, false, .2F, -.1F, .2F)));
    out.add(new Scenario("full armour, sneaking", true, false, true, true, true, true, false, false, false, plain, parts(true, false, .2F, -.1F, .2F)));
    out.add(new Scenario("full armour, shown under it", false, true, true, true, true, true, true, false, false, under, parts(false, true, 0, 0, 0)));
    out.add(new Scenario("Swap Arm", false, false, false, false, false, false, false, false, false, swap, parts(false, false, .3F, .2F, .3F)));
    out.add(new Scenario("Swap Arm, chestplate, sneaking", true, true, false, true, false, false, false, false, false, swap, parts(true, true, -.3F, .1F, .1F)));
    out.add(new Scenario("hat-layer pixels", false, false, false, false, false, false, true, false, false, plain, parts(false, false, .4F, .3F, 0)));
    out.add(new Scenario("hat-layer pixels, helmet", false, false, true, false, false, false, true, false, false, plain, parts(false, false, .4F, .3F, 0)));
    out.add(new Scenario("hat height offset", false, false, false, false, false, false, false, false, false, hat, parts(false, false, 0, .1F, 0)));
    out.add(new Scenario("Locker mannequin, hat-layer pixels", false, false, false, false, false, false, true, true, false, plain, parts(false, false, .2F, .1F, .1F)));
    out.add(new Scenario("first person", false, false, false, true, false, false, false, false, true, plain, parts(false, false, 0, 0, .6F)));
    out.add(new Scenario("first person, slim, Swap Arm", false, true, false, false, false, false, false, false, true, swap, parts(false, true, 0, 0, -.4F)));
    return out;
  }

  private final DiffLunar l;
  private final Method parseDefinition, makeId, factory, place, legacyDefinition, legacyPlace, toArray, parseJson;
  private final Class<?> lunarJson;

  /** JSON in Lunar's own Gson (its classes, not the harness's). */
  private Object lunar(JsonElement json) {
    return DiffLunar.call(parseJson, null, json.toString());
  }
  private final Constructor<?> entryNew;
  private final Object renderer;
  private final Class<?> player, entity, model, part, armour, slot, playerType, gekEntry, typeEnum;

  DiffPlacement(DiffLunar l) {
    this.l = l;
    Class<?> def = l.type("e.c.a.c"), id = l.type("com.moonsworth.lunar.c.C.B");
    makeId = DiffLunar.method(id, "cS", String.class);
    parseDefinition = DiffLunar.method(def, "a", id, String.class);
    Class<?> entry = l.type("v.b.a"), settingsEntry = l.type("v.b.d"), attachment = l.type("e.e.a");
    lunarJson = l.type("com.google.gson.JsonObject");
    parseJson = DiffLunar.method(l.type("com.google.gson.JsonParser"), "parseString", String.class);
    entryNew = DiffLunar.constructor(settingsEntry, entry, lunarJson);
    factory = DiffLunar.method(l.type("e.f.b"), "a", settingsEntry, UUID.class);
    player = l.type("com.moonsworth.lunar.c.f.h.g.c.g");
    entity = l.type("com.moonsworth.lunar.c.f.g.a");
    model = l.type("com.moonsworth.lunar.c.f.c.c");
    part = l.type("com.moonsworth.lunar.c.f.c.d");
    armour = l.type("com.moonsworth.lunar.c.f.h.k.b.b");
    slot = l.type("com.moonsworth.lunar.c.C.j");
    playerType = l.type("com.moonsworth.lunar.c.f.h.g.c.g$a");
    gekEntry = l.type("e.c.a.d");
    typeEnum = l.type("v.b.c");
    Class<?> cosmetics = l.type("u.h.i");
    renderer = DiffLunar.allocate(cosmetics);
    place = DiffLunar.method(cosmetics, "a", entity, player, model, l.type("e.f.b"), attachment, float.class);
    toArray = DiffLunar.method(l.type("org.joml.Matrix4f"), "get", float[].class);
    legacyDefinition = DiffLunar.method(cosmetics, "T", lunarJson);
    legacyPlace = DiffLunar.method(l.type("e.e.b.e"), "a", attachment, l.type("com.moonsworth.lunar.c.f.h.g.c.g"), model, float.class);
  }

  /** Lunar's player bridge for a scenario: armour, crouch, player type, no emote. */
  private Object player(Scenario s) {
    Object type = Enum.valueOf(playerType.asSubclass(Enum.class), s.dummy ? "DUMMY_MANNEQUIN" : "OTHER");
    return Proxy.newProxyInstance(l, new Class<?>[] {player, entity}, (proxy, m, args) -> switch (m.getName()) {
      case "bridge$isVisiblyCrouching", "bridge$isSneaking", "bridge$isCrouching" -> s.sneaking;
      case "bridge$isEmoting" -> s.emoting();
      case "bridge$isInvisible", "bridge$isMainHandSwapped" -> false;
      case "bridge$getEmoteController" -> s.emote;
      case "bridge$getPlayerType" -> type;
      case "bridge$getEyeHeight" -> s.sneaking ? 1.54F : 1.62F;
      // Another player's (wings' attachment asks Lunar's visibility test, Everyone).
      case "bridge$getUniqueID" -> new UUID(8, 8);
      case "bridge$isSelf" -> false;
      case "bridge$isArmorSlotOccupied" -> worn(s, ((Enum<?>) args[0]).name());
      case "bridge$getArmor" -> worn(s, ((Enum<?>) args[0]).name()) ? armour() : null;
      case "hashCode" -> System.identityHashCode(proxy);
      case "equals" -> proxy == args[0];
      case "toString" -> "player(" + s.name + ")";
      default -> {
        if (m.isDefault()) yield InvocationHandler.invokeDefault(proxy, m, args);
        throw new IllegalStateException("player bridge method not scripted: " + m.getName());
      }
    });
  }

  private static boolean worn(Scenario s, String slot) {
    return switch (slot) {
      case "HEAD" -> s.helmet;
      case "CHEST" -> s.chestplate;
      case "LEGS" -> s.leggings;
      case "FEET" -> s.boots;
      default -> false;
    };
  }

  /** A worn armour item: only its having an armour state is read. */
  private Object armour() {
    return Proxy.newProxyInstance(l, new Class<?>[] {armour}, (proxy, m, args) -> switch (m.getName()) {
      case "bridge$getArmorState", "bridge$getItem" -> new Object() {};
      case "bridge$isEmpty" -> false;
      case "hashCode" -> System.identityHashCode(proxy);
      case "equals" -> proxy == args[0];
      default -> {
        if (m.isDefault()) yield InvocationHandler.invokeDefault(proxy, m, args);
        Class<?> r = m.getReturnType();
        if (r.isInterface()) yield Proxy.newProxyInstance(l, new Class<?>[] {r}, (p2, m2, a2) -> null);
        throw new IllegalStateException("armour bridge method not scripted: " + m.getName());
      }
    });
  }

  private static final String[] PARTS = {"bridge$bipedHead", "bridge$bipedBody", "bridge$bipedRightArm", "bridge$bipedLeftArm",
      "bridge$bipedRightLeg", "bridge$bipedLeftLeg"};

  /** Lunar's model bridge over the scenario's parts. */
  Object model(Scenario s) {
    Object[] parts = new Object[6];
    for (int i = 0; i < 6; i++) {
      float[] v = s.parts[i];
      parts[i] = Proxy.newProxyInstance(l, new Class<?>[] {part}, (proxy, m, args) -> switch (m.getName()) {
        case "bridge$getRotatePointX" -> v[0];
        case "bridge$getRotatePointY" -> v[1];
        case "bridge$getRotatePointZ" -> v[2];
        case "bridge$getRotateAngleX" -> v[3];
        case "bridge$getRotateAngleY" -> v[4];
        case "bridge$getRotateAngleZ" -> v[5];
        case "bridge$isVisible" -> true;
        case "hashCode" -> System.identityHashCode(proxy);
        case "equals" -> proxy == args[0];
        default -> {
          if (m.isDefault()) yield InvocationHandler.invokeDefault(proxy, m, args);
          throw new IllegalStateException("model part bridge method not scripted: " + m.getName());
        }
      });
    }
    return Proxy.newProxyInstance(l, new Class<?>[] {model}, (proxy, m, args) -> {
      int k = Arrays.asList(PARTS).indexOf(m.getName());
      if (k >= 0) return parts[k];
      return switch (m.getName()) {
        case "bridge$isSlim" -> s.slim;
        case "hashCode" -> System.identityHashCode(proxy);
        case "equals" -> proxy == args[0];
        default -> {
          if (m.isDefault()) yield InvocationHandler.invokeDefault(proxy, m, args);
          throw new IllegalStateException("model bridge method not scripted: " + m.getName());
        }
      };
    });
  }

  /** The mod's model part for Lunar's attached bone name, posed as the scenario's. */
  private static ModelPart modPart(Scenario s, String bone) {
    int k = switch (bone) {
      case "HEAD" -> 0;
      case "SHOULDER" -> 1;
      case "RIGHT_ARM" -> 2;
      case "LEFT_ARM" -> 3;
      case "RIGHT_LEG" -> 4;
      case "LEFT_LEG" -> 5;
      default -> -1;
    };
    if (k < 0) return null;
    ModelPart p = new ModelPart(new Model() {}, 0, 0);
    float[] v = s.parts[k];
    p.x = v[0]; p.y = v[1]; p.z = v[2];
    p.rotationX = v[3]; p.rotationY = v[4]; p.rotationZ = v[5];
    return p;
  }

  static Placement.Wearer wearer(Scenario s) {
    return Placement.Wearer.of(s.sneaking && !s.firstPerson, s.emoting(), s.dummy, new boolean[] {s.helmet, s.chestplate, s.leggings, s.boots},
        s.hatPixels, bone -> s.global == null || !s.global.containsKey(bone) ? null : s.global.get(bone).clone());
  }

  /** A JOML matrix as column-major doubles. */
  private double[] doubles(Object joml) {
    float[] f = new float[16];
    DiffLunar.call(toArray, joml, (Object) f);
    double[] d = new double[16];
    for (int i = 0; i < 16; i++) d[i] = f[i];
    return d;
  }

  private DiffGek bake;

  /**
   * Each GEK definition's catalog category ({@code cosmetics.json}, by resource), which is what Lunar's catalog entry
   * types it as ({@code e.c.a.d} takes the catalog item's type; the attachment class and the pet, companion and wings
   * rules follow it). A definition's own {@code type} only stands in when no catalog item uses it.
   */
  static final Map<String, String> categories = new HashMap<>();

  /** A GEK definition's category: its catalog item's, else its own type. */
  static String category(String asset, JsonObject def) {
    return categories.getOrDefault(asset, AnimatedCosmetic.text(def, "type", ""));
  }

  /** Lunar's type for a category ({@code v.b.c.from}), or the definition's own when Lunar has none for it. */
  private Object lunarType(String category, Object definition) {
    Optional<?> t = (Optional<?>) DiffLunar.call(DiffLunar.method(typeEnum, "from", String.class), null, category);
    return t.isPresent() ? t.get() : DiffLunar.call(DiffLunar.method(l.type("e.c.a.c"), "uN"), definition);
  }

  /** Compares one GEK definition over every scenario. */
  void gek(String asset, String json, DiffReport report) {
    gek(asset, json, null, report);
  }

  /**
   * As {@link #gek(String, String, DiffReport)}; with {@code assets}, a NONE-attached (suit) definition's posed mesh is
   * compared too ({@link #suit}).
   */
  void gek(String asset, String json, DiffAssets assets, DiffReport report) {
    JsonObject def = JsonParser.parseString(json).getAsJsonObject();
    String type = AnimatedCosmetic.text(def, "type", "");
    if (type.equals("companion")) return;
    Object definition;
    try {
      definition = DiffLunar.call(parseDefinition, null, DiffLunar.call(makeId, null, "lunar:" + asset), json);
    } catch (RuntimeException e) {
      report.tally(GEK, "definitions Lunar doesn't parse (not compared)");
      return;
    }
    if (!l.type("e.c.a.g").isInstance(definition)) {
      report.tally(GEK, "definitions that aren't GEK models (not compared)");
      return;
    }
    String category = category(asset, def);
    Object cosmeticType = lunarType(category, definition);
    Object entry = DiffLunar.allocate(gekEntry);
    DiffLunar.set(entry, "Ly", definition);
    DiffLunar.set(entry, "fkd", cosmeticType);
    String attachment = AnimatedCosmetic.text(def, "attached_bone", "NONE");
    boolean offset = def.has("offset_with_chestplate") && def.get("offset_with_chestplate").getAsBoolean();
    int samples = 0, suits = 0;
    Object[] baked = attachment.equals("NONE") && assets != null ? suitModel(def, assets, report) : null;
    for (Scenario s : all()) {
      DiffHooks.hatPixels = s.hatPixels;
      Object settingsEntry = DiffLunar.create(entryNew, entry, lunar(s.settings));
      Object attach = DiffLunar.call(factory, null, settingsEntry, UUID.nameUUIDFromBytes(asset.getBytes()));
      Object g = player(s);
      Object item;
      try {
        item = DiffLunar.call(place, renderer, g, g, model(s), null, attach, 0F);
      } catch (RuntimeException e) {
        report.differ(GEK, "harness error", asset, json.length(), s.name + ": " + e);
        return;
      }
      boolean modDraws = !s.emoting() || !def.has("show_during_emote") || def.get("show_during_emote").getAsBoolean();
      if (attachment.equals("NONE") && s.emoting()) {
        // Suits mid-emote: whether each side draws (show_during_emote), then where.
        if ((item != null) != modDraws) {
          report.differ(SUITS, "drawn mid-emote", asset, json.length(), s.name + ": Lunar " + (item != null) + ", mod " + modDraws);
          return;
        }
        suits++;
      }
      if (item == null) {
        report.tally(GEK, "cosmetic and scenario pairs Lunar doesn't draw (no render item; not compared)");
        continue;
      }
      if (baked != null && !s.firstPerson()) {
        if (!suit(asset, json.length(), def, s, attach, entry, baked, report)) return;
        suits++;
      }
      double[] lunar = GlRecorder.multiply(frame(s, doubles(DiffLunar.call(DiffLunar.method(item.getClass(), "EC"), item))), mesh());
      GlRecorder.reset();
      CosmeticSettings settings = CosmeticSettings.read(gsonMap(s.settings));
      Placement.Wearer w = wearer(s);
      Placement.gekOnBody(w, attachment, modPart(s, attachment), .0625F, offset);
      Placement.gekModel(def, w, settings, category.equals("pet"), s.firstPerson ? Placement.Where.FIRST_PERSON : Placement.Where.PLAYER);
      double[] mod = GlRecorder.modelview();
      samples++;
      String d = differ(lunar, mod);
      if (d != null) {
        if (report.differ(GEK, kind(def, s), asset, json.length(), s.name + ": " + d)) return;
        samples--;
      }
    }
    report.covered(GEK, samples);
    if (suits > 0) report.covered(SUITS, suits);
  }

  /** {Lunar's baked model, the mod's model} of a suit's geometry, or null (tallied) when it can't be compared. */
  private Object[] suitModel(JsonObject def, DiffAssets assets, DiffReport report) {
    if (!def.has("model") || !def.get("model").isJsonPrimitive()) {
      report.tally(SUITS, "suits with a model per variant (not compared)");
      return null;
    }
    String path = def.get("model").getAsString().replace("lunar:", "");
    try {
      if (bake == null) bake = new DiffGek(l);
      String geo = assets.text(path);
      return new Object[] {bake.bake(geo), GekModel.parse(JsonParser.parseString(geo).getAsJsonObject())};
    } catch (Exception e) {
      report.tally(SUITS, "suits whose model isn't available or doesn't bake (not compared)");
      return null;
    }
  }

  /**
   * A suit's mesh as each side poses its armour bones from the player model, at rest otherwise. Lunar: its bone stack
   * ({@code e.d.f.h}) with the overrides {@code e.d.f.g.a} adds from the frame's player model (each armour bone turned
   * and moved as its biped part; during an emote that's still the player model Lunar's emote renderer hands its cosmetics,
   * {@code r.a.a.f.a.a.b.f.a(m, g, model, false, -1)}), posed through its CPU bone stack ({@link DiffGek}). The mod:
   * {@link AnimatedLayer#bipedPose} (during an emote too), through {@link GekModel#mesh}. Armour hiding bones isn't part
   * of this (scenarios wearing armour are left out), nor are held items, which Lunar never draws on a 1.8 player (no slot
   * holds them, {@code e.f.b.En}; the draw matrix covers that).
   */
  private boolean suit(String asset, long size, JsonObject def, Scenario s, Object attach, Object entry, Object[] baked, DiffReport report) {
    if (!CosmeticType.drawnOn18(AnimatedCosmetic.text(def, "type", ""))) {
      report.tally(SUITS, "held-item and scenario pairs (never drawn on a 1.8 player; not compared)");
      return true;
    }
    if (s.helmet || s.chestplate || s.leggings || s.boots) {
      report.tally(SUITS, "suit and scenario pairs wearing armour (bone hiding; not compared)");
      return true;
    }
    Object model = baked[0];
    GekModel mod = (GekModel) baked[1];
    Class<?> stackType = l.type("e.d.f.h"), frameType = l.type("e.d.g.d");
    Constructor<?> make = stackType.getDeclaredConstructors()[0];
    make.setAccessible(true);
    Object stack = DiffLunar.create(make, model, Array.newInstance(make.getParameterTypes()[1].getComponentType(), 0));
    Object frame = DiffLunar.allocate(frameType);
    DiffLunar.set(frame, "ahv", Enum.valueOf(l.type("v.b.c.b").asSubclass(Enum.class), s.dummy ? "IN_COSMETIC_PLAYER_MODEL" : "IN_WORLD_PLAYER_MODEL"));
    DiffLunar.set(frame, "ahA", model(s));
    DiffLunar.set(frame, "ahs", player(s));
    DiffLunar.set(frame, "ahC", false);
    DiffLunar.set(frame, "ahu", attach);
    DiffLunar.call(DiffLunar.method(l.type("e.d.f.g"), "a", stackType, gekEntry, frameType), null, stack, entry, frame);
    float[] lunar = bake.lunarVertices(model, DiffLunar.call(DiffLunar.method(stackType, "Cb"), stack));
    Map<String, GekAnimation.Transform> pose = new LinkedHashMap<>();
    AnimatedLayer.bipedPose(mod, modPart(s, "HEAD"), modPart(s, "SHOULDER"), modPart(s, "RIGHT_ARM"), modPart(s, "LEFT_ARM"),
        modPart(s, "RIGHT_LEG"), modPart(s, "LEFT_LEG"), pose);
    float[] modVertices = mod.mesh(pose, Set.of(), Map.of()).vertices;
    boolean ok = DiffGek.compareQuads(SUITS, asset, size, s.name, lunar, modVertices, report);
    if (!ok && Boolean.getBoolean("lunarDiff.dump")) {
      Object[] snaps = (Object[]) DiffLunar.call(DiffLunar.method(stackType, "Cb"), stack);
      for (Map.Entry<String, Object> b : bake.bones(model).entrySet())
        if (b.getKey().startsWith("armor")) {
          Object sn = snaps[(int) DiffLunar.call(DiffLunar.method(b.getValue().getClass(), "index"), b.getValue())];
          StringBuilder f = new StringBuilder();
          if (sn != null) for (Field x : sn.getClass().getDeclaredFields()) { x.setAccessible(true); if (x.getType().isPrimitive()) try { f.append(x.getName()).append("=").append(x.get(sn)).append(" "); } catch (Exception ignored) {} }
          GekAnimation.Transform t = pose.get(b.getKey());
          System.out.println("SUITDBG " + s.name + " " + b.getKey() + " lunar{" + f + "} mod " + (t == null ? null : Arrays.toString(t.position) + Arrays.toString(t.rotation))
              + " rest " + Arrays.toString(mod.restRotation(b.getKey())));
        }
    }
    return ok;
  }

  /**
   * Compares one legacy cosmetic over every scenario: its definition JSON (from {@code cosmetics/indexes}) worn as a
   * catalog item of {@code category}, on the attachment class Lunar's factory picks for that category.
   */
  void legacy(String name, JsonObject json, ObjMesh mesh, String category, DiffReport report) {
    Object definition;
    try {
      definition = DiffLunar.call(legacyDefinition, null, lunar(json));
    } catch (RuntimeException e) {
      report.tally(LEGACY, "definitions Lunar doesn't parse (not compared)");
      return;
    }
    if (definition == null) return;
    Object type;
    try {
      type = Enum.valueOf(typeEnum.asSubclass(Enum.class), category.toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException e) {
      report.tally(LEGACY, "catalog categories Lunar has no type for (not compared)");
      return;
    }
    DiffHooks.legacyModel = DiffLunar.allocate(l.type("util.j.a"));
    Object legacyRenderer = DiffLunar.create(DiffLunar.constructor(l.type("e.e.b.e"), l.type("e.a")), definition);
    boolean hat = DiffLunar.call(DiffLunar.method(typeEnum, "getRenderAs"), type).toString().equals("HAT");
    int samples = 0;
    for (Scenario s : all()) {
      DiffHooks.hatPixels = s.hatPixels;
      Object entry = DiffLunar.allocate(l.type("v.b.a"));
      DiffLunar.set(entry, "fkd", type);
      Object settingsEntry = DiffLunar.create(entryNew, entry, lunar(s.settings));
      Object attach;
      DiffHooks.renderer = legacyRenderer;
      try {
        attach = DiffLunar.call(factory, null, settingsEntry, UUID.nameUUIDFromBytes(name.getBytes()));
      } finally {
        DiffHooks.renderer = null;
      }
      Object g = player(s);
      Object item;
      try {
        item = DiffLunar.call(legacyPlace, legacyRenderer, attach, g, model(s), 0F);
      } catch (RuntimeException e) {
        if (Boolean.getBoolean("lunarDiff.dump")) e.printStackTrace(System.out);
        report.differ(LEGACY, "harness error", name, 0, s.name + ": " + e);
        return;
      }
      if (item == null) {
        report.tally(LEGACY, "cosmetic and scenario pairs Lunar doesn't draw (not compared)");
        continue;
      }
      double[] lunar = frame(s, doubles(DiffLunar.call(DiffLunar.method(item.getClass(), "EC"), item)));
      GlRecorder.reset();
      Placement.legacyOnBody(LegacyModel.parse(hat ? "hats" : "bodywear", name, json, ""), mesh.bounds, hat, wearer(s),
          CosmeticSettings.read(gsonMap(s.settings)), LunarConfig.scaleHatWithHeadwear, modPart(s, "HEAD"), modPart(s, "SHOULDER"), .0625F);
      double[] mod = GlRecorder.modelview();
      samples++;
      String d = differ(lunar, mod);
      if (d != null) {
        report.differ(LEGACY, "matrix (" + category + ")", name, 0, s.name + ": " + d);
        return;
      }
    }
    report.covered(LEGACY, samples);
  }

  /**
   * Lunar's placement in the player model's space. Mid-emote, Lunar's matrix starts from the emote bone in its BOBJ
   * body's space, which sits at {@code T(0, 1.5078125, 0)·S(1, -1, -1)} in model space (where {@link LunarEmotes}
   * draws the body Lunar draws, and where {@link DiffBobj} compares its vertices).
   */
  static double[] frame(Scenario s, double[] lunar) {
    if (!s.emoting()) return lunar;
    double[] root = GlRecorder.identity();
    root[13] = 1.5078125;
    root[5] = root[10] = -1;
    return GlRecorder.multiply(root, lunar);
  }

  // Pieces for DiffUi: Lunar's objects for a cosmetic shown alone.

  /** Lunar's parsed GEK model definition, or null when Lunar doesn't parse it as one. */
  Object definition(String asset, String json) {
    try {
      Object d = DiffLunar.call(parseDefinition, null, DiffLunar.call(makeId, null, "lunar:" + asset), json);
      return l.type("e.c.a.g").isInstance(d) ? d : null;
    } catch (RuntimeException e) {
      return null;
    }
  }

  /**
   * A catalog entry for a GEK definition, its settings entry, and the attachment Lunar's factory makes: {attachment,
   * settings entry}. Classic wings ({@code legacy_dragon_wings}) are Lunar's {@code e.c.a.f} entry of the catalog's
   * {@code dragon_wings} category (type WINGS; the model's own definition says pet).
   */
  Object[] attachment(String asset, Object definition, JsonObject settings) {
    boolean wings = asset.contains("legacy_dragon_wings");
    Object entry = DiffLunar.allocate(wings ? l.type("e.c.a.f") : gekEntry);
    DiffLunar.set(entry, "Ly", definition);
    String own = (String) DiffLunar.get(DiffLunar.call(DiffLunar.method(l.type("e.c.a.c"), "uN"), definition), "name");
    DiffLunar.set(entry, "fkd", lunarType(wings ? "dragon_wings" : categories.getOrDefault(asset, own), definition));
    Object settingsEntry = DiffLunar.create(entryNew, entry, lunar(settings));
    return new Object[] {DiffLunar.call(factory, null, settingsEntry, UUID.nameUUIDFromBytes(asset.getBytes())), settingsEntry};
  }

  /**
   * The render item Lunar's card holder builds for a GEK attachment alone ({@code ui.osr.e.a.b.b}): the posed
   * {@code frame}, and the matrix of classic wings' attachment with no wearer ({@code e.e.a.i.a}) or else of the
   * transformations whose condition holds in Lunar's GUI context ({@code util.bo$c.applies(frame, entry)}), by Lunar's own
   * transformation objects. Only the frame builder around it (the live cosmetics service) is left out.
   */
  Object cardItem(Object attachment, Object settingsEntry, Object definition, Object frame) {
    Object renderer = DiffLunar.call(DiffLunar.method(attachment.getClass(), "DZ"), attachment);
    Object entry = DiffLunar.call(DiffLunar.method(renderer.getClass(), "Eh"), renderer);
    Object type = DiffLunar.call(DiffLunar.method(renderer.getClass(), "Eg"), renderer);
    Class<?> supplierType = l.type("e.d.g.a$d"), matrixType = l.type("org.joml.Matrix4f");
    Object supplier = Proxy.newProxyInstance(l, new Class<?>[] {supplierType}, (p, m, a) -> switch (m.getName()) {
      case "hashCode" -> System.identityHashCode(p);
      case "equals" -> p == a[0];
      case "toString" -> "frame";
      default -> m.isDefault() ? InvocationHandler.invokeDefault(p, m, a) : frame;
    });
    Object matrix;
    Method vf = DiffLunar.method(entry.getClass(), "vf");
    if (l.type("e.c.a.f").isInstance(entry) && l.type("e.e.a.i").isInstance(attachment)) {
      Object made = DiffLunar.call(DiffLunar.method(l.type("e.e.a.i"), "a", l.type("e.c.a.g"), player, model, float.class), attachment,
          DiffLunar.call(vf, entry), null, null, 0F);
      matrix = ((java.util.function.Supplier<?>) made).get();
    } else {
      matrix = DiffLunar.create(DiffLunar.constructor(matrixType));
      Object context = DiffLunar.allocate(l.type("e.d.g.d"));
      DiffLunar.set(context, "ahv", Enum.valueOf(l.type("v.b.c.b").asSubclass(Enum.class), "IN_COSMETIC_PLAYER_GUI"));
      Object def = DiffLunar.call(vf, entry);
      for (Object t : (List<?>) DiffLunar.call(DiffLunar.method(l.type("e.c.a.c"), "uU"), def)) {
        Object condition = DiffLunar.call(DiffLunar.method(t.getClass(), "getCondition"), t);
        if ((boolean) DiffLunar.call(DiffLunar.method(condition.getClass(), "applies", l.type("e.d.g.d"), l.type("v.b.d")), condition, context, settingsEntry))
          DiffLunar.call(DiffLunar.method(t.getClass(), "transform", matrixType, player, float.class), t, matrix, null, 0F);
      }
    }
    return DiffLunar.create(DiffLunar.constructor(l.type("e.h.e"), l.type("v.f.b"), supplierType, matrixType), type, supplier, matrix);
  }

  /** A render item's matrix ({@code EC}). */
  double[] itemMatrix(Object item) {
    return doubles(DiffLunar.call(DiffLunar.method(item.getClass(), "EC"), item));
  }

  /** As {@link #legacy}: {attachment, settings entry, legacy renderer} for a legacy definition worn as {@code category}, or null. */
  Object[] legacyAttachment(String name, JsonObject json, String category, JsonObject settings) {
    Object definition;
    Object type;
    try {
      definition = DiffLunar.call(legacyDefinition, null, lunar(json));
      type = Enum.valueOf(typeEnum.asSubclass(Enum.class), category.toUpperCase(Locale.ROOT));
    } catch (RuntimeException e) {
      return null;
    }
    if (definition == null) return null;
    DiffHooks.legacyModel = DiffLunar.allocate(l.type("util.j.a"));
    Object legacyRenderer = DiffLunar.create(DiffLunar.constructor(l.type("e.e.b.e"), l.type("e.a")), definition);
    Object entry = DiffLunar.allocate(l.type("v.b.a"));
    DiffLunar.set(entry, "fkd", type);
    Object settingsEntry = DiffLunar.create(entryNew, entry, lunar(settings));
    DiffHooks.renderer = legacyRenderer;
    try {
      return new Object[] {DiffLunar.call(factory, null, settingsEntry, UUID.nameUUIDFromBytes(name.getBytes())), settingsEntry, legacyRenderer};
    } finally {
      DiffHooks.renderer = null;
    }
  }

  /** Lunar's legacy render item with no wearer ({@code e.e.b.e.a(a, null, null, f)}, as its card holder asks). */
  Object legacyItem(Object legacyRenderer, Object attachment) {
    return DiffLunar.call(legacyPlace, legacyRenderer, attachment, null, null, 0F);
  }

  /** {attachment, settings entry} for a cloak, from Lunar's factory. */
  Object[] cloakAttachment() {
    return cloakAttachment(false);
  }

  /** As {@link #cloakAttachment()}, with its Cloth Cloak option ({@code clothCloak}). */
  Object[] cloakAttachment(boolean cloth) {
    Object entry = DiffLunar.allocate(l.type("v.b.a"));
    DiffLunar.set(entry, "fkd", Enum.valueOf(typeEnum.asSubclass(Enum.class), "CLOAK"));
    JsonObject settings = new JsonObject();
    if (cloth) settings.addProperty(CosmeticSettings.CLOTH, true);
    Object settingsEntry = DiffLunar.create(entryNew, entry, lunar(settings));
    // Its renderer comes through the asset system; the card only checks it isn't a GEK one.
    DiffHooks.renderer = Proxy.newProxyInstance(l, new Class<?>[] {l.type("e.e.b.a")},
        (p, m, a) -> m.isDefault() ? InvocationHandler.invokeDefault(p, m, a) : m.getReturnType() == boolean.class ? (Object) true : null);
    try {
      return new Object[] {DiffLunar.call(factory, null, settingsEntry, new UUID(3, 3)), settingsEntry};
    } finally {
      DiffHooks.renderer = null;
    }
  }

  /** A stand-in for the Locker's dummy player where only its presence is read. */
  Object dummy() {
    Class<?> type = l.type("com.moonsworth.lunar.c.f.g.c");
    return Proxy.newProxyInstance(l, new Class<?>[] {type}, (p, m, a) -> switch (m.getName()) {
      case "hashCode" -> System.identityHashCode(p);
      case "equals" -> p == a[0];
      default -> throw new IllegalStateException("dummy player method not scripted: " + m.getName());
    });
  }

  /** Lunar's GEK bake frame to the mod's mesh pixels. */
  private static double[] mesh() {
    double[] m = GlRecorder.identity();
    m[0] = -1 / 16.0;
    m[5] = m[10] = 1 / 16.0;
    return m;
  }

  private static String kind(JsonObject def, Scenario s) {
    return "matrix (" + AnimatedCosmetic.text(def, "attached_bone", "NONE") + (def.has("transformations") ? ", transformations" : "") + ")";
  }

  static Map<String, Object> gsonMap(JsonObject o) {
    Map<String, Object> out = new LinkedHashMap<>();
    for (Map.Entry<String, JsonElement> e : o.entrySet()) {
      JsonPrimitive p = e.getValue().getAsJsonPrimitive();
      out.put(e.getKey(), p.isBoolean() ? (Object) p.getAsBoolean() : (Object) p.getAsDouble());
    }
    return out;
  }

  /** The first entry that differs (tolerance relative to the matrix's scale), or null. */
  static String differ(double[] lunar, double[] mod) {
    double scale = 0;
    for (double v : lunar) scale = Math.max(scale, Math.abs(v));
    for (int i = 0; i < 16; i++)
      if (!(Math.abs(lunar[i] - mod[i]) <= 1e-5 * Math.max(1, scale)))
        return "entry [row " + i % 4 + ", col " + i / 4 + "]: Lunar " + (float) lunar[i] + ", mod " + (float) mod[i]
            + "\n    Lunar " + fmt(lunar) + "\n    mod   " + fmt(mod);
    return null;
  }

  static String fmt(double[] m) {
    StringBuilder b = new StringBuilder();
    for (int r = 0; r < 4; r++) {
      b.append(r == 0 ? "[" : " [");
      for (int c = 0; c < 4; c++) b.append(c == 0 ? "" : " ").append(String.format(Locale.ROOT, "%.4f", m[c * 4 + r]));
      b.append("]");
    }
    return b.toString();
  }
}
