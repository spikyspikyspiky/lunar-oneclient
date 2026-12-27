package lunarviewer;

import com.google.gson.*;
import java.util.*;
import java.util.regex.*;

/**
 * Lunar's emote particles, ported class for class: its copy of Blockbuster's Snowstorm ({@code y.c.a}: scheme
 * {@code e}, parser {@code f}, emitter {@code b.a}, particle {@code b.b}, components {@code a.*}) and its 1.8 renderer
 * ({@code y.d.b}: emitter {@code a}, billboard {@code a.a.c}, tinting {@code a.a.d}). Arithmetic follows Lunar's types
 * (vecmath floats for vectors and matrices, doubles for positions); unseeded draws come from {@link Molang#unseeded}, as
 * Lunar's come from {@code ThreadLocalRandom}. {@code lunarDiff} runs Lunar's classes beside these on one random stream.
 */
final class EmoteParticles {
  private EmoteParticles() {}

  /** Lunar's packed full-bright light ({@code b.cW().cS()}). */
  static final int FULL_BRIGHT = 0xF000F0;

  static float nextFloat() {
    return Molang.unseeded.nextFloat();
  }

  static double nextDouble() {
    return Molang.unseeded.nextDouble();
  }

  // Vecmath's arithmetic, as Lunar's particle code uses it.

  /** A float 3-vector ({@code javax.vecmath.Vector3f}). */
  static final class F3 {
    float x, y, z;

    F3() {}

    F3(float x, float y, float z) {
      this.x = x;
      this.y = y;
      this.z = z;
    }

    F3(F3 v) {
      this(v.x, v.y, v.z);
    }

    void set(float x, float y, float z) {
      this.x = x;
      this.y = y;
      this.z = z;
    }

    float length() {
      return (float) Math.sqrt(x * x + y * y + z * z);
    }

    void normalize() {
      float f = (float) (1.0 / Math.sqrt(x * x + y * y + z * z));
      x *= f;
      y *= f;
      z *= f;
    }

    void scale(float s) {
      x *= s;
      y *= s;
      z *= s;
    }

    void add(F3 v) {
      x += v.x;
      y += v.y;
      z += v.z;
    }

    /** {@code this = a x b}. */
    void cross(F3 a, F3 b) {
      float cx = a.y * b.z - a.z * b.y, cy = b.x * a.z - b.z * a.x;
      z = a.x * b.y - a.y * b.x;
      x = cx;
      y = cy;
    }
  }

  /** A double 3-vector ({@code javax.vecmath.Vector3d}). */
  static final class D3 {
    double x, y, z;

    D3() {}

    D3(double x, double y, double z) {
      this.x = x;
      this.y = y;
      this.z = z;
    }

    void set(double x, double y, double z) {
      this.x = x;
      this.y = y;
      this.z = z;
    }

    void set(D3 v) {
      set(v.x, v.y, v.z);
    }

    void add(D3 v) {
      x += v.x;
      y += v.y;
      z += v.z;
    }

    void sub(D3 v) {
      x -= v.x;
      y -= v.y;
      z -= v.z;
    }

    double length() {
      return Math.sqrt(x * x + y * y + z * z);
    }
  }

  /** A float 3x3 matrix ({@code javax.vecmath.Matrix3f}), row-major fields as vecmath's. */
  static final class M3 {
    float m00 = 1, m01, m02, m10, m11 = 1, m12, m20, m21, m22 = 1;

    void set(M3 m) {
      m00 = m.m00; m01 = m.m01; m02 = m.m02;
      m10 = m.m10; m11 = m.m11; m12 = m.m12;
      m20 = m.m20; m21 = m.m21; m22 = m.m22;
    }

    void identity() {
      m00 = m11 = m22 = 1;
      m01 = m02 = m10 = m12 = m20 = m21 = 0;
    }

    void transform(F3 t) {
      float a = m00 * t.x + m01 * t.y + m02 * t.z, b = m10 * t.x + m11 * t.y + m12 * t.z, c = m20 * t.x + m21 * t.y + m22 * t.z;
      t.set(a, b, c);
    }
  }

  // Molang values ({@code y.b.a.b}): constants and expressions over the scheme's shared variables.

  interface Expr {
    double get();
  }

  record Const(double value) implements Expr {
    public double get() {
      return value;
    }
  }

  static final Expr ZERO = new Const(0), ONE = new Const(1);

  /** The scheme's variables ({@code y.b.b}'s): one value per name, shared by every particle; unknown names read 0. */
  static final class Vars implements Molang.Context {
    final Map<String, Double> values = new HashMap<>();

    public double get(String name) {
      Double v = values.get(name);
      return v == null ? 0 : v;
    }

    public void set(String name, double value) {
      values.put(name, value);
    }
  }

  /** A variable as mclib registers it: any name not followed by a call, dotted or not. */
  private static final Pattern NAME = Pattern.compile("(?<![a-z0-9_.])[a-z_][a-z0-9_]*(\\.[a-z0-9_]+)*(?!\\s*\\(|[a-z0-9_.])");

  /** A curve ({@code y.c.a.a}): linear or Catmull-Rom over its nodes, written to its variable each update. */
  static final class Curve {
    boolean hermite;
    /** Lunar has no defaults (it would fail); 0 over 1 here. */
    Expr input = ZERO, range = ONE;
    Expr[] nodes = {ZERO, ONE, ZERO};
    String key;

    double value() {
      return at(input.get() / range.get());
    }

    private double at(double d) {
      int n = nodes.length;
      if (n == 0) return 0;
      if (n == 1) return nodes[0].get();
      if (d < 0) d = -(1 + d);
      d = Math.max(0, Math.min(1, d));
      if (hermite) {
        if (n <= 3) return nodes[n - 2].get();
        int i = (int) (d *= n - 3) + 1;
        double a = node(i - 1).get(), b = node(i).get(), c = node(i + 1).get(), e = node(i + 2).get(), t = d % 1;
        double p = -.5 * a + 1.5 * b - 1.5 * c + .5 * e, q = a - 2.5 * b + 2 * c - .5 * e, r = -.5 * a + .5 * c;
        return ((p * t + q) * t + r) * t + b;
      }
      int i = (int) (d *= n - 1);
      double a = node(i).get(), b = node(i + 1).get();
      return a + (b - a) * (d % 1);
    }

    private Expr node(int i) {
      return nodes[Math.max(0, Math.min(nodes.length - 1, i))];
    }
  }

  // Component roles, Lunar's interfaces: c, d, e, g, f and y.d.b.a.a.

  /** A scheme component ({@code y.c.a.a.a}) with its order ({@code chz}). */
  abstract static class Component {
    int priority() {
      return 0;
    }
  }

  /** When an emitter takes the scheme ({@code c}). */
  interface Initial { void init(Emitter e); }
  /** Each emitter update ({@code d}). */
  interface EmitterUpdate { void update(Emitter e); }
  /** Each new particle ({@code e}). */
  interface ParticleInit { void init(Emitter e, Particle p); }
  /** Each particle update ({@code g}). */
  interface ParticleUpdate { void update(Emitter e, Particle p); }
  /** Before and after an emitter draws ({@code f}). */
  interface Render { default void before(Emitter e, float partial) {} default void after(Emitter e, float partial) {} }
  /** Draws a particle ({@code y.d.b.a.a}). */
  interface RenderParticle { void draw(Emitter e, Particle p, View view, float scale, QuadSink sink); }

  /** A parsed particle scheme ({@code y.c.a.e}), with Lunar's component registry ({@code f}, {@code y.d.a.a.a}). */
  static final class Scheme {
    final String identifier, texture, material, bone;
    final Vars vars = new Vars();
    final Map<String, Curve> curves = new HashMap<>();
    final List<Component> components = new ArrayList<>();
    final List<Initial> initial;
    final List<EmitterUpdate> emitterUpdates;
    final List<ParticleInit> particleInits;
    final List<ParticleUpdate> particleUpdates;
    final List<Render> renders;
    final Set<String> names = new HashSet<>();
    final JsonObject json;
    /** Component names Lunar doesn't know (it skips them). */
    final List<String> unsupported = new ArrayList<>();

    Scheme(JsonObject root) {
      json = root.getAsJsonObject("particle_effect");
      JsonObject description = json.getAsJsonObject("description");
      identifier = description.has("identifier") ? description.get("identifier").getAsString() : "";
      JsonObject render = description.getAsJsonObject("basic_render_parameters");
      material = render.has("material") ? render.get("material").getAsString() : "particles_alpha";
      bone = render.has("bone") ? render.get("bone").getAsString() : null;
      String path = render.has("texture") ? render.get("texture").getAsString() : "textures/particle/particles";
      // Lunar's own copy of the vanilla particle atlas is Snowstorm's default (e.ftY); 1.8 names block/item folders in
      // the plural.
      texture = path.equals("textures/particle/particles") ? "lunar:particles/textures/default_particles.webp"
          : path.replace("minecraft:textures/block/", "minecraft:textures/blocks/").replace("minecraft:textures/item/", "minecraft:textures/items/");
      if (json.has("curves") && json.get("curves").isJsonObject())
        for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("curves").entrySet()) {
          if (!e.getValue().isJsonObject()) continue;
          JsonObject o = e.getValue().getAsJsonObject();
          Curve c = new Curve();
          if (o.has("type")) c.hermite = o.get("type").getAsString().equals("catmull_rom");
          if (o.has("input")) c.input = expr(o.get("input"));
          if (o.has("horizontal_range")) c.range = expr(o.get("horizontal_range"));
          if (o.has("nodes")) {
            JsonArray a = o.getAsJsonArray("nodes");
            c.nodes = new Expr[a.size()];
            for (int i = 0; i < a.size(); i++) c.nodes[i] = expr(a.get(i));
          }
          c.key = e.getKey();
          curves.put(e.getKey(), c);
        }
      for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("components").entrySet()) {
        Component c = component(e.getKey());
        if (c == null) {
          unsupported.add(e.getKey());
          continue;
        }
        parse(c, e.getValue());
        components.add(c);
      }
      // Lunar adds the initial speed when absent (setup's L(e.a)).
      if (components.stream().noneMatch(c -> c instanceof InitialSpeed)) components.add(new InitialSpeed());
      initial = role(Initial.class);
      emitterUpdates = role(EmitterUpdate.class);
      particleInits = role(ParticleInit.class);
      particleUpdates = role(ParticleUpdate.class);
      renders = role(Render.class);
      // A curve only runs when some expression names its variable (Lunar binds it to the parser's variable, if any).
      curves.values().removeIf(c -> !names.contains(c.key));
    }

    private <T> List<T> role(Class<T> type) {
      List<Component> list = new ArrayList<>();
      for (Component c : components) if (type.isInstance(c)) list.add(c);
      list.sort(Comparator.comparingInt(Component::priority));
      List<T> out = new ArrayList<>();
      for (Component c : list) out.add(type.cast(c));
      return out;
    }

    private static Component component(String name) {
      return switch (name) {
        case "minecraft:emitter_local_space" -> new LocalSpace();
        case "minecraft:emitter_initialization" -> new Initialization();
        case "minecraft:emitter_rate_instant" -> new RateInstant();
        case "minecraft:emitter_rate_steady" -> new RateSteady();
        case "minecraft:emitter_lifetime_looping" -> new LifetimeLooping();
        case "minecraft:emitter_lifetime_once" -> new LifetimeOnce();
        case "minecraft:emitter_lifetime_expression" -> new LifetimeExpression();
        case "minecraft:emitter_shape_disc" -> new Disc();
        case "minecraft:emitter_shape_box" -> new Box();
        case "minecraft:emitter_shape_entity_aabb" -> new EntityBox();
        case "minecraft:emitter_shape_point" -> new Point();
        case "minecraft:emitter_shape_sphere" -> new Sphere();
        case "minecraft:particle_lifetime_expression" -> new ParticleLifetime();
        case "minecraft:particle_kill_plane" -> new KillPlane();
        case "minecraft:particle_appearance_lighting" -> new Lighting();
        case "minecraft:particle_initial_speed" -> new InitialSpeed();
        case "minecraft:particle_initial_spin" -> new InitialSpin();
        case "minecraft:particle_motion_collision" -> new Collision();
        case "minecraft:particle_motion_dynamic" -> new Dynamic();
        case "minecraft:particle_motion_parametric" -> new Parametric();
        case "minecraft:particle_appearance_billboard" -> new Billboard();
        case "minecraft:particle_appearance_tinting" -> new Tinting();
        // Drawn only for particles flagged by a collision, which Lunar's collision never flags: no effect.
        case "blockbuster:particle_collision_appearance" -> new CollisionAppearance();
        case "blockbuster:particle_collision_tinting" -> new CollisionTinting();
        default -> null;
      };
    }

    boolean has(String name) {
      return json.getAsJsonObject("components").has("minecraft:" + name);
    }

    /** The billboard's facing mode, or null. */
    String facing() {
      for (Component c : components) if (c instanceof Billboard b) return b.facing;
      return null;
    }

    /** Lunar's {@code y.b.b.A}: a number, a string that parses as a float, an expression, or 0 for anything else. */
    Expr expr(JsonElement e) {
      if (!e.isJsonPrimitive()) return ZERO;
      JsonPrimitive p = e.getAsJsonPrimitive();
      if (!p.isString()) return new Const(p.getAsDouble());
      String s = p.getAsString();
      try {
        return new Const(Float.parseFloat(s));
      } catch (NumberFormatException notNumber) {
        Molang.Expression x = Molang.compileParticle(s);
        Matcher m = NAME.matcher(s.toLowerCase(Locale.ROOT));
        while (m.find()) names.add(m.group());
        return () -> x.evaluate(vars);
      }
    }

    Expr[] exprs(JsonElement e, int n) {
      JsonArray a = e.getAsJsonArray();
      Expr[] out = new Expr[n];
      for (int i = 0; i < n; i++) out[i] = expr(a.get(i));
      return out;
    }

    /** Each component's own parsing. */
    private void parse(Component c, JsonElement e) {
      JsonObject o = e.isJsonObject() ? e.getAsJsonObject() : null;
      switch (c) {
        case InitialSpeed s -> {
          if (e.isJsonArray() && e.getAsJsonArray().size() >= 3) s.vector = exprs(e, 3);
          else if (e.isJsonPrimitive()) s.speed = expr(e);
        }
        case KillPlane k -> {
          if (e.isJsonArray() && e.getAsJsonArray().size() >= 4)
            for (int i = 0; i < 4; i++) k.plane[i] = e.getAsJsonArray().get(i).getAsFloat();
        }
        default -> {
          if (o != null) parseObject(c, o);
        }
      }
    }

    private void parseObject(Component c, JsonObject o) {
      switch (c) {
        case LocalSpace l -> {
          if (o.has("position")) l.position = o.get("position").getAsBoolean();
          if (o.has("rotation")) l.rotation = o.get("rotation").getAsBoolean();
          if (o.has("scale")) l.scale = o.get("scale").getAsBoolean();
          if (o.has("scale_billboard")) l.scaleBillboard = o.get("scale_billboard").getAsBoolean();
          if (o.has("direction")) l.direction = o.get("direction").getAsBoolean();
          if (o.has("acceleration")) l.acceleration = o.get("acceleration").getAsBoolean();
          if (o.has("gravity")) l.gravity = o.get("gravity").getAsBoolean();
          if (o.has("linear_velocity")) l.linearVelocity = o.get("linear_velocity").getAsFloat();
          if (o.has("angular_velocity")) l.angularVelocity = o.get("angular_velocity").getAsFloat();
        }
        case Initialization i -> {
          if (o.has("creation_expression")) i.creation = expr(o.get("creation_expression"));
          if (o.has("per_update_expression")) i.perUpdate = expr(o.get("per_update_expression"));
        }
        case RateInstant r -> {
          if (o.has("num_particles")) r.count = expr(o.get("num_particles"));
        }
        case RateSteady r -> {
          if (o.has("spawn_rate")) r.rate = expr(o.get("spawn_rate"));
          if (o.has("max_particles")) r.max = expr(o.get("max_particles"));
        }
        case LifetimeExpression l -> {
          if (o.has("activation_expression")) l.active = expr(o.get("activation_expression"));
          if (o.has("expiration_expression")) l.expiration = expr(o.get("expiration_expression"));
        }
        case Lifetime l -> {
          if (o.has("active_time")) l.active = expr(o.get("active_time"));
          if (l instanceof LifetimeLooping looping && o.has("sleep_time")) looping.sleep = expr(o.get("sleep_time"));
        }
        case Shape s -> {
          if (o.has("offset") && o.getAsJsonArray("offset").size() >= 3) s.offset = exprs(o.get("offset"), 3);
          if (o.has("direction")) {
            JsonElement d = o.get("direction");
            if (d.isJsonPrimitive()) s.factor = d.getAsString().equals("inwards") ? -1 : 1;
            else if (d.isJsonArray() && d.getAsJsonArray().size() >= 3) s.direction = exprs(d, 3);
          }
          if (o.has("surface_only")) s.surface = o.get("surface_only").getAsBoolean();
          if (s instanceof Box b && o.has("half_dimensions") && o.getAsJsonArray("half_dimensions").size() >= 3)
            b.half = exprs(o.get("half_dimensions"), 3);
          if (s instanceof Sphere sp && o.has("radius")) sp.radius = expr(o.get("radius"));
          if (s instanceof Disc d && o.has("plane_normal") && o.getAsJsonArray("plane_normal").size() >= 3)
            d.normal = exprs(o.get("plane_normal"), 3);
        }
        case ParticleLifetime l -> {
          if (o.has("expiration_expression")) {
            l.value = expr(o.get("expiration_expression"));
            l.max = false;
          } else if (o.has("max_lifetime")) {
            l.value = expr(o.get("max_lifetime"));
            l.max = true;
          } else throw new JsonParseException("No expiration_expression or max_lifetime in particle_lifetime_expression");
        }
        case InitialSpin s -> {
          if (o.has("rotation")) s.rotation = expr(o.get("rotation"));
          if (o.has("rotation_rate")) s.rate = expr(o.get("rotation_rate"));
        }
        case Collision k -> {
          if (o.has("enabled")) k.enabled = expr(o.get("enabled"));
          if (o.has("collision_drag")) k.drag = o.get("collision_drag").getAsFloat();
          if (o.has("coefficient_of_restitution")) k.restitution = o.get("coefficient_of_restitution").getAsFloat();
          if (o.has("collision_radius")) k.radius = o.get("collision_radius").getAsFloat();
          if (o.has("expire_on_contact")) k.expire = o.get("expire_on_contact").getAsBoolean();
        }
        case Dynamic d -> {
          if (o.has("linear_acceleration") && o.getAsJsonArray("linear_acceleration").size() >= 3)
            d.acceleration = exprs(o.get("linear_acceleration"), 3);
          if (o.has("linear_drag_coefficient")) d.drag = expr(o.get("linear_drag_coefficient"));
          if (o.has("rotation_acceleration")) d.rotationAcceleration = expr(o.get("rotation_acceleration"));
          if (o.has("rotation_drag_coefficient")) d.rotationDrag = expr(o.get("rotation_drag_coefficient"));
        }
        case Parametric p -> {
          if (o.has("relative_position") && o.get("relative_position").isJsonArray())
            p.relative = exprs(o.get("relative_position"), 3);
          if (o.has("rotation")) p.rotation = expr(o.get("rotation"));
        }
        case BillboardBase b -> parseBillboard(b, o);
        case Tinting t -> {
          if (o.has("color")) t.color = color(o.get("color"));
        }
        case CollisionTinting t -> {
          if (o.has("enabled")) expr(o.get("enabled"));
          if (o.has("color")) color(o.get("color"));
        }
        default -> {}
      }
    }

    private void parseBillboard(BillboardBase b, JsonObject o) {
      if (b instanceof CollisionAppearance && o.has("enabled")) expr(o.get("enabled"));
      if (o.has("size") && o.get("size").isJsonArray() && o.getAsJsonArray("size").size() >= 2) {
        b.width = expr(o.getAsJsonArray("size").get(0));
        b.height = expr(o.getAsJsonArray("size").get(1));
      }
      if (o.has("facing_camera_mode")) b.facing = o.get("facing_camera_mode").getAsString();
      if (!o.has("uv") || !o.get("uv").isJsonObject()) return;
      JsonObject uv = o.getAsJsonObject("uv");
      if (uv.has("texture_width")) b.textureWidth = uv.get("texture_width").getAsInt();
      if (uv.has("texture_height")) b.textureHeight = uv.get("texture_height").getAsInt();
      if (uv.has("uv") && uv.get("uv").isJsonArray() && uv.getAsJsonArray("uv").size() >= 2) {
        b.u = expr(uv.getAsJsonArray("uv").get(0));
        b.v = expr(uv.getAsJsonArray("uv").get(1));
      }
      if (uv.has("uv_size") && uv.get("uv_size").isJsonArray() && uv.getAsJsonArray("uv_size").size() >= 2) {
        b.uSize = expr(uv.getAsJsonArray("uv_size").get(0));
        b.vSize = expr(uv.getAsJsonArray("uv_size").get(1));
      }
      if (!uv.has("flipbook") || !uv.get("flipbook").isJsonObject()) return;
      b.flipbook = true;
      JsonObject f = uv.getAsJsonObject("flipbook");
      if (f.has("base_UV") && f.get("base_UV").isJsonArray() && f.getAsJsonArray("base_UV").size() >= 2) {
        b.u = expr(f.getAsJsonArray("base_UV").get(0));
        b.v = expr(f.getAsJsonArray("base_UV").get(1));
      }
      if (f.has("size_UV") && f.get("size_UV").isJsonArray() && f.getAsJsonArray("size_UV").size() >= 2) {
        b.uSize = expr(f.getAsJsonArray("size_UV").get(0));
        b.vSize = expr(f.getAsJsonArray("size_UV").get(1));
      }
      if (f.has("step_UV") && f.get("step_UV").isJsonArray() && f.getAsJsonArray("step_UV").size() >= 2) {
        b.uStep = f.getAsJsonArray("step_UV").get(0).getAsFloat();
        b.vStep = f.getAsJsonArray("step_UV").get(1).getAsFloat();
      }
      if (f.has("frames_per_second")) b.fps = f.get("frames_per_second").getAsFloat();
      if (f.has("max_frame")) b.maxFrame = expr(f.get("max_frame"));
      if (f.has("stretch_to_lifetime")) b.stretch = f.get("stretch_to_lifetime").getAsBoolean();
      if (f.has("loop")) b.loop = f.get("loop").getAsBoolean();
    }

    /** Lunar's tint ({@code y.c.a.a.a.e}): a hex string, an array of 3 or 4 values, or a gradient. */
    private Color color(JsonElement e) {
      if (e.isJsonArray() || e.isJsonPrimitive()) return solid(e);
      if (!e.isJsonObject()) return new Solid(ONE, ONE, ONE, ONE);
      JsonObject o = e.getAsJsonObject();
      JsonElement g = o.get("gradient");
      List<Stop> stops = new ArrayList<>();
      if (g.isJsonObject()) {
        for (Map.Entry<String, JsonElement> s : g.getAsJsonObject().entrySet()) stops.add(new Stop(Float.parseFloat(s.getKey()), solid(s.getValue())));
        stops.sort((a, b) -> a.at > b.at ? 1 : -1);
      } else if (g.isJsonArray()) {
        JsonArray a = g.getAsJsonArray();
        for (int i = 0; i < a.size(); i++) stops.add(new Stop((float) i / (float) (a.size() - 1), solid(a.get(i))));
      }
      return new Gradient(stops, o.has("interpolant") ? expr(o.get("interpolant")) : ZERO);
    }

    private Solid solid(JsonElement e) {
      Expr r = ONE, g = ONE, b = ONE, a = ONE;
      if (e.isJsonPrimitive()) {
        String s = e.getAsString();
        if (s.startsWith("#") && (s.length() == 7 || s.length() == 9))
          try {
            int n = Integer.parseInt(s.substring(1), 16);
            r = new Const((float) (n >> 16 & 255) / 255.0F);
            g = new Const((float) (n >> 8 & 255) / 255.0F);
            b = new Const((float) (n & 255) / 255.0F);
            a = new Const(s.length() == 9 ? (float) (n >> 24 & 255) : 1.0F);
          } catch (NumberFormatException ignored) {
            // Past 0x7FFFFFFF: white.
          }
      } else if (e.isJsonArray() && (e.getAsJsonArray().size() == 3 || e.getAsJsonArray().size() == 4)) {
        JsonArray arr = e.getAsJsonArray();
        r = expr(arr.get(0));
        g = expr(arr.get(1));
        b = expr(arr.get(2));
        if (arr.size() == 4) a = expr(arr.get(3));
      }
      return new Solid(r, g, b, a);
    }

    /** Lunar's {@code chw}: every bound curve's value into its variable. */
    void curves() {
      for (Curve c : curves.values()) vars.set(MolangParticle.key(c.key), c.value());
    }
  }

  // Colours.

  interface Color {
    void apply(Particle p);
  }

  record Solid(Expr r, Expr g, Expr b, Expr a) implements Color {
    public void apply(Particle p) {
      p.r = (float) r.get();
      p.g = (float) g.get();
      p.b = (float) b.get();
      p.a = (float) a.get();
    }

    void blend(Particle p, float f) {
      p.r = p.r + ((float) r.get() - p.r) * f;
      p.g = p.g + ((float) g.get() - p.g) * f;
      p.b = p.b + ((float) b.get() - p.b) * f;
      p.a = p.a + ((float) a.get() - p.a) * f;
    }
  }

  record Stop(float at, Solid color) {}

  record Gradient(List<Stop> stops, Expr interpolant) implements Color {
    public void apply(Particle p) {
      int n = stops.size();
      if (n == 0) {
        p.r = p.g = p.b = p.a = 1;
        return;
      }
      if (n == 1) {
        stops.get(0).color.apply(p);
        return;
      }
      double t = Math.max(0, Math.min(1, interpolant.get()));
      Stop a = stops.get(0);
      if (t < a.at) {
        a.color.apply(p);
        return;
      }
      for (int i = 1; i < n; i++) {
        Stop b = stops.get(i);
        if (b.at > t) {
          a.color.apply(p);
          b.color.blend(p, (float) (t - a.at) / (b.at - a.at));
          return;
        }
        a = b;
      }
      a.color.apply(p);
    }
  }

  // Components.

  static class Initialization extends Component implements Initial, EmitterUpdate {
    Expr creation = ZERO, perUpdate = ZERO;

    public void init(Emitter e) {
      creation.get();
    }

    public void update(Emitter e) {
      perUpdate.get();
    }
  }

  static final class LocalSpace extends Initialization implements ParticleInit {
    boolean position, rotation, scale = true, scaleBillboard = true, direction, acceleration, gravity;
    float linearVelocity, angularVelocity;

    @Override
    int priority() {
      return 1000;
    }

    public void init(Emitter e, Particle p) {
      p.localPosition = position;
      p.localRotation = rotation;
      p.scale = scale;
      p.scaleBillboard = scaleBillboard;
      p.localDirection = direction;
      p.localAcceleration = acceleration;
      p.gravity = gravity;
      p.linearVelocity = linearVelocity;
      p.angularVelocity = angularVelocity;
      p.frame(e);
    }
  }

  static final class RateInstant extends Component implements EmitterUpdate {
    Expr count = new Const(10);

    public void update(Emitter e) {
      if (e.playing && equal(e.age(), 0)) {
        e.emitterVariables(0);
        int n = (int) count.get();
        for (int i = 0; i < n; i++) e.spawn();
      }
    }
  }

  static final class RateSteady extends Component implements Render {
    Expr rate = ONE, max = new Const(50);

    @Override
    int priority() {
      return 10;
    }

    public void after(Emitter e, float partial) {
      double n;
      if (e.playing && (n = Math.ceil(e.age(partial) * rate.get() - e.spawned)) > 0) {
        e.emitterVariables(partial);
        for (int i = 0; i < n; i++) if (e.particles.size() < max.get()) e.spawn();
        e.spawned += n;
      }
    }
  }

  abstract static class Lifetime extends Component implements EmitterUpdate {
    Expr active = new Const(10);

    @Override
    int priority() {
      return -10;
    }
  }

  static final class LifetimeLooping extends Lifetime {
    Expr sleep = ZERO;

    public void update(Emitter e) {
      double activeTime = active.get(), sleepTime = sleep.get(), age = e.age();
      e.lifetime = (int) (activeTime * 20);
      if (age >= activeTime && e.playing) e.stop();
      if (age >= sleepTime && !e.playing) e.start();
    }
  }

  /** Lunar compares the age in seconds with the lifetime in ticks, so a once-emitter runs 20 times its active time. */
  static final class LifetimeOnce extends Lifetime {
    public void update(Emitter e) {
      e.lifetime = (int) (active.get() * 20);
      if (e.age() >= e.lifetime) e.stop();
    }
  }

  static final class LifetimeExpression extends Lifetime {
    Expr expiration = ZERO;

    public void update(Emitter e) {
      if (!equal(active.get(), 0)) e.start();
      if (!equal(expiration.get(), 0)) e.stop();
    }
  }

  /** Lunar's emitter shapes ({@code g.a}): an offset, then a direction (outwards, inwards or a vector). */
  abstract static class Shape extends Component implements ParticleInit {
    Expr[] offset = {ZERO, ZERO, ZERO};
    /** Outwards 1, inwards -1; ignored when {@link #direction} is set. */
    float factor = 1;
    Expr[] direction;
    boolean surface;

    void direct(Particle p, double x, double y, double z) {
      if (direction != null) {
        p.speed.set((float) direction[0].get(), (float) direction[1].get(), (float) direction[2].get());
        if (p.speed.length() <= 0) p.speed.set(0, 0, 0);
        else p.speed.normalize();
        return;
      }
      D3 v = new D3(p.position.x - x, p.position.y - y, p.position.z - z);
      if (v.length() <= 0) v.set(0, 0, 0);
      else {
        double n = 1.0 / Math.sqrt(v.x * v.x + v.y * v.y + v.z * v.z);
        v.set(v.x * n * factor, v.y * n * factor, v.z * n * factor);
      }
      p.speed.set((float) v.x, (float) v.y, (float) v.z);
    }
  }

  static final class Point extends Shape {
    public void init(Emitter e, Particle p) {
      p.position.set((float) offset[0].get(), (float) offset[1].get(), (float) offset[2].get());
      if (direction != null) direct(p, p.position.x, p.position.y, p.position.z);
    }
  }

  static final class Box extends Shape {
    Expr[] half = {ZERO, ZERO, ZERO};

    public void init(Emitter e, Particle p) {
      float x = (float) offset[0].get(), y = (float) offset[1].get(), z = (float) offset[2].get();
      float hx = (float) half[0].get(), hy = (float) half[1].get(), hz = (float) half[2].get();
      p.position.x = x + (nextFloat() * 2.0F - 1.0F) * hx;
      p.position.y = y + (nextFloat() * 2.0F - 1.0F) * hy;
      p.position.z = z + (nextFloat() * 2.0F - 1.0F) * hz;
      if (surface) {
        int side = (int) (nextDouble() * 6.0 * 100.0) % 6;
        switch (side) {
          case 0 -> p.position.x = x + hx;
          case 1 -> p.position.x = x - hx;
          case 2 -> p.position.y = y + hy;
          case 3 -> p.position.y = y - hy;
          case 4 -> p.position.z = z + hz;
          default -> p.position.z = z - hz;
        }
      }
      direct(p, x, y, z);
    }
  }

  /** {@code emitter_shape_entity_aabb}: the emitter entity's width and eye height ({@link Emitter#entityWidth}). */
  static final class EntityBox extends Shape {
    public void init(Emitter e, Particle p) {
      float x = (float) offset[0].get(), y = (float) offset[1].get(), z = (float) offset[2].get();
      float w = e.entityWidth, h = e.entityEyeHeight;
      p.position.x = x + (nextFloat() - .5F) * w;
      p.position.y = y + (nextFloat() - .5F) * h;
      p.position.z = z + (nextFloat() - .5F) * w;
      if (surface) {
        int side = (int) (nextDouble() * 6.0 * 100.0) % 6;
        switch (side) {
          case 0 -> p.position.x = x + w / 2.0F;
          case 1 -> p.position.x = x - w / 2.0F;
          case 2 -> p.position.y = y + h / 2.0F;
          case 3 -> p.position.y = y - h / 2.0F;
          case 4 -> p.position.z = z + w / 2.0F;
          default -> p.position.z = z - w / 2.0F;
        }
      }
      direct(p, x, y, z);
    }
  }

  static class Sphere extends Shape {
    Expr radius = ZERO;

    public void init(Emitter e, Particle p) {
      float x = (float) offset[0].get(), y = (float) offset[1].get(), z = (float) offset[2].get(), r = (float) radius.get();
      F3 v = new F3((float) nextDouble() * 2.0F - 1.0F, (float) nextDouble() * 2.0F - 1.0F, (float) nextDouble() * 2.0F - 1.0F);
      v.normalize();
      if (!surface) r = (float) ((double) r * nextDouble());
      v.scale(r);
      p.position.x = x + v.x;
      p.position.y = y + v.y;
      p.position.z = z + v.z;
      direct(p, x, y, z);
    }
  }

  /** The disc: the XZ plane turned by the normalised quaternion (n, 1), on the particle's position as it stands. */
  static final class Disc extends Sphere {
    Expr[] normal = {ZERO, ONE, ZERO};

    @Override
    public void init(Emitter e, Particle p) {
      float x = (float) offset[0].get(), y = (float) offset[1].get(), z = (float) offset[2].get();
      F3 n = new F3((float) normal[0].get(), (float) normal[1].get(), (float) normal[2].get());
      n.normalize();
      float mag = (float) (1.0 / Math.sqrt(n.x * n.x + n.y * n.y + n.z * n.z + 1.0F * 1.0F));
      float qx = n.x * mag, qy = n.y * mag, qz = n.z * mag, qw = 1.0F * mag;
      float m00 = 1.0F - 2.0F * qy * qy - 2.0F * qz * qz, m10 = 2.0F * (qx * qy + qw * qz), m20 = 2.0F * (qx * qz - qw * qy);
      float m01 = 2.0F * (qx * qy - qw * qz), m11 = 1.0F - 2.0F * qx * qx - 2.0F * qz * qz, m21 = 2.0F * (qy * qz + qw * qx);
      float m02 = 2.0F * (qx * qz + qw * qy), m12 = 2.0F * (qy * qz - qw * qx), m22 = 1.0F - 2.0F * qx * qx - 2.0F * qy * qy;
      float vx = nextFloat() - .5F, vy = 0, vz = nextFloat() - .5F, vw = 0;
      float f = (float) (1.0 / Math.sqrt(vx * vx + vy * vy + vz * vz + vw * vw));
      vx *= f;
      vy *= f;
      vz *= f;
      vw *= f;
      float tx = m00 * vx + m01 * vy + m02 * vz + 0 * vw, ty = m10 * vx + m11 * vy + m12 * vz + 0 * vw,
          tz = m20 * vx + m21 * vy + m22 * vz + 0 * vw;
      float s = (float) (radius.get() * (surface ? 1.0 : nextDouble()));
      tx = tx * s + x;
      ty = ty * s + y;
      tz = tz * s + z;
      p.position.x += tx;
      p.position.y += ty;
      p.position.z += tz;
      direct(p, x, y, z);
    }
  }

  static final class ParticleLifetime extends Component implements ParticleInit, ParticleUpdate {
    Expr value = ZERO;
    boolean max;

    public void init(Emitter e, Particle p) {
      p.lifetime = max ? (int) (value.get() * 20.0) : -1;
    }

    public void update(Emitter e, Particle p) {
      if (!max && value.get() != 0) p.dead = true;
    }
  }

  static final class KillPlane extends Component implements ParticleUpdate {
    final float[] plane = new float[4];

    @Override
    int priority() {
      return 100;
    }

    public void update(Emitter e, Particle p) {
      if (p.dead) return;
      D3 was = new D3(p.previous.x, p.previous.y, p.previous.z), now = new D3(p.position.x, p.position.y, p.position.z);
      if (!p.localPosition) {
        now.sub(e.position);
        was.sub(e.position);
      }
      double a = (double) plane[0] * was.x + (double) plane[1] * was.y + (double) plane[2] * was.z + (double) plane[3],
          b = (double) plane[0] * now.x + (double) plane[1] * now.y + (double) plane[2] * now.z + (double) plane[3];
      if (a > 0 && b < 0 || a < 0 && b > 0) p.dead = true;
    }
  }

  static final class InitialSpeed extends Component implements ParticleInit {
    Expr speed = ONE;
    Expr[] vector;

    @Override
    int priority() {
      return 5;
    }

    public void init(Emitter e, Particle p) {
      // Lunar reads the Y expression for Z as well.
      if (vector != null) p.speed.set((float) vector[0].get(), (float) vector[1].get(), (float) vector[1].get());
      else p.speed.scale((float) speed.get());
    }
  }

  static final class InitialSpin extends Component implements ParticleInit {
    Expr rotation = ZERO, rate = ZERO;

    public void init(Emitter e, Particle p) {
      p.initialRotation = (float) rotation.get();
      p.rotationVelocity = (float) rate.get() / 20.0F;
    }
  }

  /** 1.8's collision against the emitter's world, as Lunar runs it ({@code e.d}); never in a GUI preview. */
  static final class Collision extends Component implements ParticleUpdate {
    Expr enabled = ONE;
    float drag, restitution = 1, radius = .01F;
    boolean expire;

    @Override
    int priority() {
      return 50;
    }

    public void update(Emitter e, Particle p) {
      if (e.collider == null || p.parametric || equal(enabled.get(), 0)) return;
      float r = radius;
      D3 from = new D3(), to = new D3();
      from.set(p.world(e, p.previous));
      to.set(p.world(e, p.position));
      double dx = to.x - from.x, dy = to.y - from.y, dz = to.z - from.z;
      boolean far = Math.abs(dx) > 10 || Math.abs(dy) > 10 || Math.abs(dz) > 10;
      if (far || !e.collider.loaded(to.x, to.y, to.z)) return;
      double[] box = box(from.x - r, from.y - r, from.z - r, from.x + r, from.y + r, from.z + r);
      double oy = dy, ox = dx, oz = dz;
      List<double[]> boxes = e.collider.boxes(expand(box, dx, dy, dz));
      for (double[] b : boxes) dy = offset(b, box, dy, 1);
      box = moved(box, 0, dy, 0);
      for (double[] b : boxes) dx = offset(b, box, dx, 0);
      box = moved(box, dx, 0, 0);
      for (double[] b : boxes) dz = offset(b, box, dz, 2);
      box = moved(box, 0, 0, dz);
      if (oy == dy && ox == dx && oz == dz) return;
      if (expire) {
        p.dead = true;
        return;
      }
      if (p.localPosition) {
        p.localPosition = false;
        p.previous.set(from);
      }
      to.set(box[0] + r, box[1] + r, box[2] + r);
      if (oy != dy) {
        p.accelerationFactor.y *= -restitution;
        to.y = to.y + (oy < dy ? r : -r);
      }
      if (ox != dx) {
        p.accelerationFactor.x *= -restitution;
        to.x = to.x + (ox < dx ? r : -r);
      }
      if (oz != dz) {
        p.accelerationFactor.z *= -restitution;
        to.z = to.z + (oz < dz ? r : -r);
      }
      p.position.set(to);
      p.collisionDrag += drag;
    }
  }

  static final class Dynamic extends Component implements ParticleUpdate {
    Expr[] acceleration = {ZERO, ZERO, ZERO};
    Expr drag = ZERO, rotationAcceleration = ZERO, rotationDrag = ZERO;

    public void update(Emitter e, Particle p) {
      p.acceleration.x += (float) acceleration[0].get();
      p.acceleration.y += (float) acceleration[1].get();
      p.acceleration.z += (float) acceleration[2].get();
      p.drag = (float) drag.get();
      p.rotationAcceleration += (float) rotationAcceleration.get() / 20.0F;
      p.rotationDrag = (float) rotationDrag.get();
    }
  }

  static final class Parametric extends Component implements ParticleInit, ParticleUpdate {
    Expr[] relative = {ZERO, ZERO, ZERO};
    Expr rotation = ZERO;

    @Override
    int priority() {
      return 10;
    }

    public void init(Emitter e, Particle p) {
      F3 v = new F3((float) relative[0].get(), (float) relative[1].get(), (float) relative[2].get());
      p.parametric = true;
      p.initial.set(p.position);
      place(p, v);
    }

    public void update(Emitter e, Particle p) {
      place(p, new F3((float) relative[0].get(), (float) relative[1].get(), (float) relative[2].get()));
    }

    private void place(Particle p, F3 v) {
      p.frame.transform(v);
      p.position.set(p.initial.x + (double) v.x, p.initial.y + (double) v.y, p.initial.z + (double) v.z);
      p.rotation = (float) rotation.get();
    }
  }

  static final class Lighting extends BillboardBase implements Initial {
    public void init(Emitter e) {
      e.fullBright = false;
    }
  }

  /** The billboard's fields and its size and UV step ({@code y.c.a.a.a.a}). */
  static class BillboardBase extends Component implements Render {
    Expr width = ZERO, height = ZERO, u = ZERO, v = ZERO, uSize = ZERO, vSize = ZERO, maxFrame = ZERO;
    String facing = "lookat_xyz";
    int textureWidth = 128, textureHeight = 128;
    boolean flipbook, stretch, loop;
    float uStep, vStep, fps;
    float w, h, u0, v0, u1, v1;

    void size(Particle p, float partial) {
      w = (float) width.get() * 2.25F;
      h = (float) height.get() * 2.25F;
      float x = (float) u.get(), y = (float) v.get(), sx = (float) uSize.get(), sy = (float) vSize.get();
      if (flipbook) {
        int frame = (int) (p.age(partial) * (double) fps);
        int max = (int) maxFrame.get();
        if (stretch) frame = (int) ((p.lifetime <= 0 ? 0.0F : ((float) p.age + partial) / (float) p.lifetime) * (float) max);
        if (loop && max != 0) frame %= max;
        if (frame > max) frame = max;
        x += uStep * (float) frame;
        y += vStep * (float) frame;
      }
      u0 = x;
      v0 = y;
      u1 = x + sx;
      v1 = y + sy;
    }
  }

  static final class CollisionAppearance extends BillboardBase {
    @Override
    int priority() {
      return 200;
    }
  }

  static final class CollisionTinting extends Component implements Render {
    @Override
    int priority() {
      return -5;
    }
  }

  static final class Tinting extends Component implements Render, RenderParticle {
    Color color = new Solid(ONE, ONE, ONE, ONE);

    @Override
    int priority() {
      return -10;
    }

    public void draw(Emitter e, Particle p, View view, float scale, QuadSink sink) {
      if (color != null) color.apply(p);
      else p.r = p.g = p.b = p.a = 1;
    }
  }

  /**
   * The billboard ({@code y.d.b.a.a.c}) on Lunar's default path ({@code ENTITIES_6} on): the quad turned by the view's
   * yaw and pitch (both for the xyz modes, yaw for the y modes), then the spin, scaled, at the particle less the camera.
   */
  static final class Billboard extends BillboardBase implements RenderParticle {
    public void draw(Emitter e, Particle p, View view, float scale, QuadSink sink) {
      float partial = view.partial;
      size(p, partial);
      double x = p.previous.x + (p.position.x - p.previous.x) * (double) partial,
          y = p.previous.y + (p.position.y - p.previous.y) * (double) partial,
          z = p.previous.z + (p.position.z - p.previous.z) * (double) partial;
      float spin = p.previousRotation + (p.rotation - p.previousRotation) * partial;
      D3 at = p.drawn(e, x, y, z);
      boolean look = facing.equals("lookat_xyz") || facing.equals("lookat_y");
      if (view.gui != look) w = -w;
      int light = e.light(at.x, at.y, at.z);
      float hw = w * .5F, hh = h * .5F;
      if (p.scaleBillboard) {
        hw *= e.scale;
        hh *= e.scale;
      }
      float[][] corners = {{hw, -hh}, {-hw, -hh}, {-hw, hh}, {hw, hh}};
      float tx = (float) (at.x - view.x), ty = (float) (at.y - view.y), tz = (float) (at.z - view.z);
      boolean xyz = facing.equals("rotate_xyz") || facing.equals("lookat_xyz"), yOnly = xyz || facing.equals("rotate_y") || facing.equals("lookat_y");
      float sy = 0, cy = 1, sp = 0, cp = 1;
      if (yOnly) {
        float a = view.yaw / 180.0F * (float) Math.PI;
        sy = (float) Math.sin(a);
        cy = (float) Math.cos(a);
      }
      if (xyz) {
        float a = view.pitch / 180.0F * (float) Math.PI;
        sp = (float) Math.sin(a);
        cp = (float) Math.cos(a);
      }
      float a = spin / 180.0F * (float) Math.PI, ss = (float) Math.sin(a), cs = (float) Math.cos(a), ns = -ss;
      float r00 = cy, r01 = sy * sp, r02 = sy * cp, r10 = 0, r11 = cp, r12 = -sp, r20 = -sy, r21 = cy * sp, r22 = cy * cp;
      float m00 = (r00 * cs + r01 * ss) * scale, m01 = (r00 * ns + r01 * cs) * scale, m02 = r02 * scale;
      float m10 = (r10 * cs + r11 * ss) * scale, m11 = (r10 * ns + r11 * cs) * scale, m12 = r12 * scale;
      float m20 = (r20 * cs + r21 * ss) * scale, m21 = (r20 * ns + r21 * cs) * scale, m22 = r22 * scale;
      float[] us = {u0 / (float) textureWidth, u1 / (float) textureWidth, u1 / (float) textureWidth, u0 / (float) textureWidth};
      float[] vs = {v0 / (float) textureHeight, v0 / (float) textureHeight, v1 / (float) textureHeight, v1 / (float) textureHeight};
      for (int i = 0; i < 4; i++) {
        float cx = corners[i][0], cyy = corners[i][1];
        sink.vertex(m00 * cx + m01 * cyy + m02 * 0.0F + tx * 1.0F, m10 * cx + m11 * cyy + m12 * 0.0F + ty * 1.0F,
            m20 * cx + m21 * cyy + m22 * 0.0F + tz * 1.0F, us[i], vs[i], p.r, p.g, p.b, p.a, light);
      }
    }
  }

  /** The camera an emitter draws for (Lunar's {@code y.d.b.a.b}): position, 180 - view yaw and pitch, GUI flag. */
  record View(double x, double y, double z, float yaw, float pitch, boolean gui, float partial) {}

  /** Receives quads, four vertices each, relative to the camera. */
  interface QuadSink {
    void vertex(float x, float y, float z, float u, float v, float r, float g, float b, float a, int light);
  }

  /** What particles collide with and are lit by; null in GUI previews, where Lunar skips both. */
  interface Collider {
    /** 1.8's {@code World.getCollisions} for the emitter's player: boxes as {minX, minY, minZ, maxX, maxY, maxZ}. */
    List<double[]> boxes(double[] box);

    boolean loaded(double x, double y, double z);

    /** The packed light at a position, 0 where unloaded. */
    int light(double x, double y, double z);
  }

  /** A particle ({@code y.c.a.b.b}). */
  static final class Particle {
    float random1 = nextFloat(), random2 = nextFloat(), random3 = nextFloat(), random4 = nextFloat();
    int age, lifetime;
    boolean dead, localPosition, localRotation, localDirection, scale, scaleBillboard, localAcceleration, gravity;
    boolean parametric, frameSet;
    float linearVelocity, angularVelocity;
    float rotation, initialRotation, previousRotation, rotationVelocity, rotationAcceleration, rotationDrag;
    final D3 position = new D3(), initial = new D3(), previous = new D3();
    final M3 frame = new M3();
    final F3 speed = new F3(), acceleration = new F3(), accelerationFactor = new F3(1, 1, 1);
    float drag, collisionDrag;
    float r = 1, g = 1, b = 1, a = 1;

    Particle() {
      speed.set(nextFloat() - .5F, nextFloat() - .5F, nextFloat() - .5F);
      speed.normalize();
    }

    double age(float partial) {
      return (double) ((float) age + partial) / 20.0;
    }

    /** Its position in the world ({@code a}): through the emitter when local in position and rotation. */
    D3 world(Emitter e, D3 v) {
      double x = v.x, y = v.y, z = v.z;
      if (localPosition && localRotation) {
        F3 f = new F3((float) x, (float) y, (float) z);
        e.rotation.transform(f);
        x = f.x + e.position.x;
        y = f.y + e.position.y;
        z = f.z + e.position.z;
      }
      return new D3(x, y, z);
    }

    /** Where the billboard draws it ({@code c.a}): its world position, the emitter's scale applied. */
    D3 drawn(Emitter e, double x, double y, double z) {
      if (localPosition && localRotation) {
        F3 f = new F3((float) x, (float) y, (float) z);
        if (scale && e.scale != 1.0F) f.set((float) ((double) e.scale * x), (float) ((double) e.scale * y), (float) ((double) e.scale * z));
        e.rotation.transform(f);
        return new D3((double) f.x + e.position.x, (double) f.y + e.position.y, (double) f.z + e.position.z);
      }
      if (scale && e.scale != 1.0F) {
        double s = e.scale;
        return new D3((x - e.position.x) * s + e.position.x, (y - e.position.y) * s + e.position.y, (z - e.position.z) * s + e.position.z);
      }
      return new D3(x, y, z);
    }

    /** The particle's frame ({@code d}): identity when local in both, the emitter's at spawn or now otherwise. */
    void frame(Emitter e) {
      if (localPosition) {
        if (localRotation) frame.identity();
        else if (!frameSet) {
          frame.set(e.rotation);
          frameSet = true;
        }
      } else if (localRotation) frame.set(e.rotation);
    }

    /** One update ({@code b}). */
    void update(Emitter e) {
      previousRotation = rotation;
      previous.set(position);
      frame(e);
      if (!parametric) {
        float spin = rotationAcceleration / 20.0F - rotationDrag * rotationVelocity;
        rotationVelocity += spin / 20.0F;
        rotation = initialRotation + rotationVelocity * (float) age;
        if (age == 0) {
          if (localDirection) e.rotation.transform(speed);
          if (linearVelocity != 0) {
            F3 moved = new F3((float) e.position.x, (float) e.position.y, (float) e.position.z);
            moved.x = (float) ((double) moved.x - e.lastPosition.x);
            moved.y = (float) ((double) moved.y - e.lastPosition.y);
            moved.z = (float) ((double) moved.z - e.lastPosition.z);
            speed.x += moved.x * linearVelocity;
            speed.y += moved.y * linearVelocity;
            speed.z += moved.z * linearVelocity;
          }
          // angular_velocity (no shipped scheme uses it) is left out.
        }
        if (localAcceleration) e.rotation.transform(acceleration);
        F3 resistance = new F3(speed);
        resistance.scale(-(drag + collisionDrag));
        if (gravity) acceleration.y = (float) ((double) acceleration.y - 9.81);
        acceleration.add(resistance);
        acceleration.scale(.05F);
        speed.add(acceleration);
        F3 step = new F3(speed);
        step.x *= accelerationFactor.x;
        step.y *= accelerationFactor.y;
        step.z *= accelerationFactor.z;
        if (localPosition || localRotation) frame.transform(step);
        position.x += (double) (step.x / 20.0F);
        position.y += (double) (step.y / 20.0F);
        position.z += (double) (step.z / 20.0F);
      }
      if (lifetime >= 0 && age >= lifetime) dead = true;
      age++;
    }
  }

  /** An emitter ({@code y.c.a.b.a} with its 1.8 renderer {@code y.d.b.a}). */
  static final class Emitter {
    final Scheme scheme;
    final List<Particle> particles = new ArrayList<>();
    float random1 = nextFloat(), random2 = nextFloat(), random3 = nextFloat(), random4 = nextFloat();
    /** Full bright ({@code fvN}); the lighting component clears it so the world lights the particles. */
    boolean fullBright;
    /** Spawning allowed ({@code running}); an ended morph clears it and lets the particles run out. */
    boolean running = true;
    /** Emitting ({@code bLf}). */
    boolean playing = true;
    int age, lifetime, lastTick;
    double spawned;
    final D3 position = new D3(), lastPosition = new D3();
    M3 rotation = new M3(), lastRotation = new M3();
    float scale = 1;
    boolean placed;
    float entityWidth, entityEyeHeight;
    Collider collider;

    Emitter(Scheme scheme) {
      this.scheme = scheme;
      fullBright = true;
      stop();
      start();
      emitterVariables(0);
      for (Initial c : scheme.initial) c.init(this);
    }

    double age() {
      return age(0);
    }

    double age(float partial) {
      return (double) ((float) age + partial) / 20.0;
    }

    boolean finished() {
      return !running && particles.isEmpty();
    }

    void start() {
      if (playing) return;
      age = 0;
      spawned = 0;
      playing = true;
    }

    void stop() {
      if (!playing) return;
      spawned = 0;
      playing = false;
      random1 = nextFloat();
      random2 = nextFloat();
      random3 = nextFloat();
      random4 = nextFloat();
    }

    /** {@code cM}: the emitter's variables at {@code partial}, then the curves. */
    void emitterVariables(float partial) {
      Vars v = scheme.vars;
      v.set("variable.emitter_age", age(partial));
      v.set("variable.emitter_lifetime", (double) lifetime / 20.0);
      v.set("variable.emitter_random_1", random1);
      v.set("variable.emitter_random_2", random2);
      v.set("variable.emitter_random_3", random3);
      v.set("variable.emitter_random_4", random4);
      scheme.curves();
    }

    /** {@code c(particle, partial)}: a particle's variables, then the curves. */
    void particleVariables(Particle p, float partial) {
      Vars v = scheme.vars;
      v.set("variable.particle_age", p.age(partial));
      v.set("variable.particle_lifetime", (double) p.lifetime / 20.0);
      v.set("variable.particle_random_1", p.random1);
      v.set("variable.particle_random_2", p.random2);
      v.set("variable.particle_random_3", p.random3);
      v.set("variable.particle_random_4", p.random4);
      scheme.curves();
    }

    /** Where the emitter is ({@code a(Vector4f, Matrix3f)}), from a row-major world matrix; called each frame. */
    void place(double[] m) {
      float x = (float) m[3], y = (float) m[7], z = (float) m[11];
      M3 r = new M3();
      r.m00 = (float) m[0]; r.m01 = (float) m[1]; r.m02 = (float) m[2];
      r.m10 = (float) m[4]; r.m11 = (float) m[5]; r.m12 = (float) m[6];
      r.m20 = (float) m[8]; r.m21 = (float) m[9]; r.m22 = (float) m[10];
      if (!placed) {
        placed = true;
        double dx = (double) x - position.x, dy = (double) y - position.y, dz = (double) z - position.z;
        if (dx != 0 || dy != 0 || dz != 0)
          for (Particle p : particles) {
            if (p.localPosition && p.localRotation) continue;
            p.position.set(p.position.x + dx, p.position.y + dy, p.position.z + dz);
            p.previous.set(p.previous.x + dx, p.previous.y + dy, p.previous.z + dz);
            p.initial.set(p.initial.x + dx, p.initial.y + dy, p.initial.z + dz);
          }
        lastPosition.set(x, y, z);
      }
      if (lastTick != age) {
        lastRotation.set(rotation);
        lastPosition.set(position);
      }
      lastTick = age;
      position.set(x, y, z);
      rotation = r;
    }

    /** Turned by a body yaw, as Lunar starts a morph's emitter ({@code f.g.a}: rotY(180 - (yaw - 180))). */
    void turn(float bodyYaw) {
      float angle = (float) Math.toRadians(180.0F - (bodyYaw - 180.0F)), sin = (float) Math.sin(angle), cos = (float) Math.cos(angle);
      rotation = new M3();
      rotation.m00 = cos;
      rotation.m02 = sin;
      rotation.m20 = -sin;
      rotation.m22 = cos;
    }

    double[] position() {
      return new double[] {position.x, position.y, position.z};
    }

    /** One game tick ({@code Fc}): the update, then the draw components' after-step at the timer's partial. */
    void tick(float partial) {
      emitterVariables(0);
      for (EmitterUpdate d : scheme.emitterUpdates) d.update(this);
      emitterVariables(0);
      List<Particle> dead = new ArrayList<>();
      for (Particle p : new ArrayList<>(particles)) {
        p.update(this);
        particleVariables(p, 0);
        for (ParticleUpdate g : scheme.particleUpdates) g.update(this, p);
        if (p.dead) dead.add(p);
      }
      particles.removeAll(dead);
      age++;
      for (Render f : scheme.renders) f.after(this, partial);
    }

    /** {@code chH}: a new particle, if spawning is allowed. */
    void spawn() {
      if (!running) return;
      Particle p = new Particle();
      particleVariables(p, 0);
      p.frame(this);
      for (ParticleInit e : scheme.particleInits) e.init(this, p);
      if (p.localPosition && !p.localRotation) {
        F3 v = new F3((float) p.position.x, (float) p.position.y, (float) p.position.z);
        p.frame.transform(v);
        p.position.set(v.x, v.y, v.z);
      }
      if (!p.localPosition || !p.localRotation) {
        p.position.add(position);
        p.initial.add(position);
      }
      p.previous.set(p.position);
      p.previousRotation = p.rotation = p.initialRotation;
      particles.add(p);
    }

    /** The light a particle draws with ({@code a(f, x, y, z)}). */
    int light(double x, double y, double z) {
      if (fullBright || collider == null) return FULL_BRIGHT;
      return collider.light(x, y, z);
    }

    /**
     * One frame ({@code a(m, entity)}): the particles farthest from the camera first, each drawn by the scheme's draw
     * components, then their after-step (steady spawning) at the frame's partial. {@code scale} is the wearer's.
     */
    void render(View view, float scale, QuadSink sink) {
      float partial = view.partial;
      for (Render f : scheme.renders) f.before(this, partial);
      if (!particles.isEmpty()) {
        Map<Particle, Double> distance = new IdentityHashMap<>();
        for (Particle p : particles) {
          D3 w = p.world(this, p.position);
          double dx = view.x - w.x, dy = view.y - w.y, dz = view.z - w.z;
          distance.put(p, dx * dx + dy * dy + dz * dz);
        }
        particles.sort((a, b) -> Double.compare(distance.get(b), distance.get(a)));
        emitterVariables(partial);
        for (Particle p : particles) {
          particleVariables(p, partial);
          for (Render f : scheme.renders) if (f instanceof RenderParticle r) r.draw(this, p, view, scale, sink);
        }
      }
      for (Render f : scheme.renders) f.after(this, partial);
    }
  }

  /** mclib's {@code equals}: within 1e-5. */
  static boolean equal(double a, double b) {
    return Math.abs(a - b) < 1.0E-5;
  }

  // 1.8's AxisAlignedBB.

  private static double[] box(double x0, double y0, double z0, double x1, double y1, double z1) {
    return new double[] {Math.min(x0, x1), Math.min(y0, y1), Math.min(z0, z1), Math.max(x0, x1), Math.max(y0, y1), Math.max(z0, z1)};
  }

  /** 1.8's {@code expand}: grown both ways by the move, so a negative move shrinks or flips it (then ordered). */
  private static double[] expand(double[] b, double x, double y, double z) {
    return box(b[0] - x, b[1] - y, b[2] - z, b[3] + x, b[4] + y, b[5] + z);
  }

  /**
   * 1.8's {@code AxisAlignedBB.calculate[XYZ]Offset}: how far the {@code moving} box may travel {@code d} along
   * {@code axis} (0 x, 1 y, 2 z) before it meets {@code obstacle}. Boxes are {minX, minY, minZ, maxX, maxY, maxZ}.
   */
  static double offset(double[] obstacle, double[] moving, double d, int axis) {
    int a = (axis + 1) % 3, b = (axis + 2) % 3;
    if (moving[a + 3] <= obstacle[a] || moving[a] >= obstacle[a + 3] || moving[b + 3] <= obstacle[b] || moving[b] >= obstacle[b + 3])
      return d;
    if (d > 0 && moving[axis + 3] <= obstacle[axis]) d = Math.min(d, obstacle[axis] - moving[axis + 3]);
    else if (d < 0 && moving[axis] >= obstacle[axis + 3]) d = Math.max(d, obstacle[axis + 3] - moving[axis]);
    return d;
  }

  private static double[] moved(double[] box, double x, double y, double z) {
    return new double[] {box[0] + x, box[1] + y, box[2] + z, box[3] + x, box[4] + y, box[5] + z};
  }

  static double distanceSquared(double[] a, double[] b) {
    double x = a[0] - b[0], y = a[1] - b[1], z = a[2] - b[2];
    return x * x + y * y + z * z;
  }
}
