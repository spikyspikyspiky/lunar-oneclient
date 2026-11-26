package lunarviewer;

import com.google.gson.*;
import java.util.*;

/** Bounded headless Snowstorm particle simulation for Lunar's public Bedrock schemes. */
final class EmoteParticles {
  static final double DT = .05;

  static final class Scheme {
    final JsonObject components, curves;
    final String texture, material, facing;
    final List<String> unsupported = new ArrayList<>();
    final Map<String, Molang.Expression> expressions = new HashMap<>();

    Scheme(JsonObject root) {
      JsonObject effect = root.getAsJsonObject("particle_effect");
      components = effect.getAsJsonObject("components");
      curves = effect.has("curves") ? effect.getAsJsonObject("curves") : new JsonObject();
      JsonObject render =
          effect.getAsJsonObject("description").getAsJsonObject("basic_render_parameters");
      String path = render.get("texture").getAsString();
      texture =
          path.equals("textures/particle/particles")
              ? "minecraft:textures/particle/particles.png"
              : path;
      material = render.get("material").getAsString();
      facing = component("particle_appearance_billboard").get("facing_camera_mode").getAsString();
      for (Map.Entry<String, JsonElement> e : components.entrySet()) {
        String k = e.getKey();
        if (k.equals("minecraft:particle_motion_collision")
            || k.startsWith("blockbuster:particle_collision")
            || k.equals("blockbuster:particle_morph")) {
          JsonObject o = e.getValue().getAsJsonObject();
          if (o.has("enabled")
              && !o.get("enabled").getAsString().equals("0.0")
              && !o.get("enabled").getAsString().equals("0")
              && !o.get("enabled").getAsString().equals("false")) unsupported.add(k);
        } else if (!SUPPORTED.contains(k)) unsupported.add(k);
      }
      compileTree(components);
      compileTree(curves);
    }

    private void compileTree(JsonElement e) {
      if (e.isJsonArray()) for (JsonElement child : e.getAsJsonArray()) compileTree(child);
      else if (e.isJsonObject())
        for (Map.Entry<String, JsonElement> child : e.getAsJsonObject().entrySet())
          compileTree(child.getValue());
    }

    JsonObject component(String name) {
      JsonElement e = components.get("minecraft:" + name);
      return e != null && e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
    }

    boolean has(String name) {
      return components.has("minecraft:" + name);
    }

    double eval(JsonElement e, Molang.Context context, double fallback) {
      if (e == null || e.isJsonNull()) return fallback;
      if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean())
        return e.getAsBoolean() ? 1 : 0;
      String source = e.getAsString();
      Molang.Expression expression = expressions.get(source);
      if (expression == null) {
        expression = Molang.compile(source);
        expressions.put(source, expression);
      }
      return expression.evaluate(context);
    }

    double number(String component, String field, Molang.Context c, double fallback) {
      return eval(component(component).get(field), c, fallback);
    }

    double[] vector(JsonElement e, Molang.Context c, int dimensions, double fallback) {
      double[] out = new double[dimensions];
      for (int i = 0; i < dimensions; i++)
        out[i] =
            eval(e == null ? null : e.isJsonArray() ? e.getAsJsonArray().get(i) : e, c, fallback);
      return out;
    }

    void curves(Molang.Context context) {
      for (Map.Entry<String, JsonElement> e : curves.entrySet()) {
        JsonObject curve = e.getValue().getAsJsonObject();
        double range = eval(curve.get("horizontal_range"), context, 1),
            input = eval(curve.get("input"), context, 0) / (range == 0 ? 1 : range);
        JsonArray nodes = curve.getAsJsonArray("nodes");
        if (nodes == null || nodes.size() == 0) continue;
        boolean cat = curve.get("type").getAsString().equals("catmull_rom");
        double x = Math.max(0, Math.min(1, input)) * (cat ? nodes.size() - 3 : nodes.size() - 1);
        int index = Math.min((int) x, cat ? nodes.size() - 4 : nodes.size() - 2);
        double t = x - index, value;
        if (nodes.size() == 1) value = eval(nodes.get(0), context, 0);
        else if (cat && nodes.size() >= 4) {
          double p = eval(nodes.get(index), context, 0),
              a = eval(nodes.get(index + 1), context, 0),
              b = eval(nodes.get(index + 2), context, 0),
              q = eval(nodes.get(index + 3), context, 0);
          value =
              .5
                  * (2 * a
                      + (-p + b) * t
                      + (2 * p - 5 * a + 4 * b - q) * t * t
                      + (-p + 3 * a - 3 * b + q) * t * t * t);
        } else {
          index = Math.max(0, index);
          double a = eval(nodes.get(index), context, 0), b = eval(nodes.get(index + 1), context, 0);
          value = a + (b - a) * t;
        }
        context.set(e.getKey(), value);
      }
    }
  }

  private static final Set<String> SUPPORTED =
      new HashSet<>(
          Arrays.asList(
              "minecraft:emitter_local_space",
              "minecraft:emitter_rate_steady",
              "minecraft:emitter_rate_instant",
              "minecraft:emitter_lifetime_once",
              "minecraft:emitter_lifetime_looping",
              "minecraft:emitter_lifetime_expression",
              "minecraft:emitter_initialization",
              "minecraft:emitter_shape_point",
              "minecraft:emitter_shape_disc",
              "minecraft:emitter_shape_sphere",
              "minecraft:emitter_shape_box",
              "minecraft:particle_lifetime_expression",
              "minecraft:particle_initial_speed",
              "minecraft:particle_initial_spin",
              "minecraft:particle_motion_dynamic",
              "minecraft:particle_motion_parametric",
              "minecraft:particle_appearance_billboard",
              "minecraft:particle_appearance_tinting",
              "minecraft:particle_appearance_lighting",
              "minecraft:particle_kill_plane",
              "blockbuster:particle_appearance_tinting"));

  static final class Context extends Molang.MapContext {
    final Random random;

    Context(Random r) {
      random = r;
    }

    public double random() {
      return random.nextDouble();
    }
  }

  static final class Particle {
    final Context context;
    final double[] birth;
    double[] position, previousPosition, velocity;
    double age, lifetime, spin, previousSpin, spinRate;

    Particle(Context c, double[] birth) {
      context = c;
      this.birth = birth.clone();
    }
  }

  static final class Sprite {
    final double[] position, size, uv, color;
    final double rotation;
    final boolean local;

    Sprite(double[] p, double[] s, double[] u, double[] c, double r, boolean local) {
      position = p;
      size = s;
      uv = u;
      color = c;
      rotation = r;
      this.local = local;
    }
  }

  static final class Emitter {
    final Scheme scheme;
    final Random random;
    final Context context;
    final List<Particle> particles = new ArrayList<>();
    double age, carry, cycleAge;
    boolean emitted;
    double[] matrix = BobjModel.identity();

    Emitter(Scheme scheme, long seed) {
      this.scheme = scheme;
      random = new Random(seed);
      context = new Context(random);
      for (int i = 1; i <= 4; i++) context.set("variable.emitter_random_" + i, random.nextDouble());
      scheme.eval(
          scheme.component("emitter_initialization").get("creation_expression"), context, 0);
    }

    void tick(double[] attachment, boolean emitting) {
      matrix = attachment.clone();
      context.set("variable.emitter_age", age);
      context.set(
          "variable.emitter_lifetime",
          scheme.number(
              "emitter_lifetime_once",
              "active_time",
              context,
              scheme.number("emitter_lifetime_looping", "active_time", context, 1)));
      scheme.eval(
          scheme.component("emitter_initialization").get("per_update_expression"), context, 0);
      scheme.curves(context);
      Iterator<Particle> it = particles.iterator();
      while (it.hasNext()) {
        Particle p = it.next();
        p.previousPosition = p.position.clone();
        p.previousSpin = p.spin;
        p.age += DT;
        if (p.age >= p.lifetime) {
          it.remove();
          continue;
        }
        update(p);
        if (scheme.has("particle_kill_plane")) {
          double[] plane =
              scheme.vector(
                  scheme.components.get("minecraft:particle_kill_plane"), p.context, 4, 0);
          if (p.position[0] * plane[0]
                  + p.position[1] * plane[1]
                  + p.position[2] * plane[2]
                  + plane[3]
              < 0) it.remove();
        }
      }
      double
          active =
              scheme.number(
                  "emitter_lifetime_looping", "active_time", context, Double.POSITIVE_INFINITY),
          sleep = scheme.number("emitter_lifetime_looping", "sleep_time", context, 0);
      if (scheme.has("emitter_lifetime_looping")
          && active + sleep > 0
          && cycleAge >= active + sleep) {
        cycleAge %= active + sleep;
        emitted = false;
      }
      boolean enabled =
          emitting
              && (!scheme.has("emitter_lifetime_once")
                  || age < scheme.number("emitter_lifetime_once", "active_time", context, 1))
              && cycleAge < active
              && scheme.number("emitter_lifetime_expression", "activation_expression", context, 1)
                  != 0
              && scheme.number("emitter_lifetime_expression", "expiration_expression", context, 0)
                  == 0;
      if (enabled) {
        int amount = 0;
        if (scheme.has("emitter_rate_instant") && !emitted) {
          amount = (int) scheme.number("emitter_rate_instant", "num_particles", context, 1);
          emitted = true;
        }
        if (scheme.has("emitter_rate_steady")) {
          carry += Math.max(0, scheme.number("emitter_rate_steady", "spawn_rate", context, 1)) * DT;
          amount += (int) carry;
          carry -= Math.floor(carry);
        }
        int limit =
            (int)
                Math.min(
                    2048, scheme.number("emitter_rate_steady", "max_particles", context, 2048));
        for (int i = 0; i < amount && particles.size() < limit; i++) spawn();
      }
      age += DT;
      cycleAge += DT;
    }

    private void spawn() {
      Context c = new Context(random);
      c.values.putAll(context.values);
      for (int i = 1; i <= 4; i++) c.set("variable.particle_random_" + i, random.nextDouble());
      c.set("variable.particle_age", 0);
      Particle p = new Particle(c, matrix);
      p.lifetime =
          Math.max(
              DT,
              Math.min(120, scheme.number("particle_lifetime_expression", "max_lifetime", c, 1)));
      c.set("variable.particle_lifetime", p.lifetime);
      scheme.curves(c);
      JsonObject shape = scheme.component("emitter_shape_point");
      String type = "point";
      for (String kind : Arrays.asList("disc", "sphere", "box"))
        if (scheme.has("emitter_shape_" + kind)) {
          shape = scheme.component("emitter_shape_" + kind);
          type = kind;
        }
      double[] offset = scheme.vector(shape.get("offset"), c, 3, 0),
          dir = new double[] {0, 1, 0},
          pos = new double[3];
      boolean surface = scheme.eval(shape.get("surface_only"), c, 0) != 0;
      if (type.equals("sphere")) {
        double z = random.nextDouble() * 2 - 1,
            angle = random.nextDouble() * Math.PI * 2,
            r = Math.sqrt(1 - z * z);
        dir = new double[] {r * Math.cos(angle), z, r * Math.sin(angle)};
        double radius =
            scheme.eval(shape.get("radius"), c, 1) * (surface ? 1 : Math.cbrt(random.nextDouble()));
        for (int i = 0; i < 3; i++) pos[i] = dir[i] * radius;
      }
      if (type.equals("disc")) {
        double angle = random.nextDouble() * Math.PI * 2,
            radius =
                scheme.eval(shape.get("radius"), c, 1)
                    * (surface ? 1 : Math.sqrt(random.nextDouble()));
        double[] normal = normalize(scheme.vector(shape.get("plane_normal"), c, 3, 0));
        if (length(normal) == 0) normal = new double[] {0, 1, 0};
        double[]
            u =
                normalize(
                    cross(
                        normal,
                        Math.abs(normal[1]) < .9
                            ? new double[] {0, 1, 0}
                            : new double[] {1, 0, 0})),
            v = cross(normal, u);
        for (int i = 0; i < 3; i++)
          pos[i] = radius * (u[i] * Math.cos(angle) + v[i] * Math.sin(angle));
        dir = normalize(pos);
      }
      if (type.equals("box")) {
        double[] half = scheme.vector(shape.get("half_dimensions"), c, 3, 0);
        for (int i = 0; i < 3; i++) pos[i] = (random.nextDouble() * 2 - 1) * half[i];
        if (surface) {
          int axis = random.nextInt(3);
          pos[axis] = half[axis] * (random.nextBoolean() ? 1 : -1);
        }
        dir = normalize(pos);
      }
      if (shape.has("direction")) {
        JsonElement direction = shape.get("direction");
        if (direction.isJsonArray()) dir = normalize(scheme.vector(direction, c, 3, 0));
        else if (direction.getAsString().equals("inwards"))
          for (int i = 0; i < 3; i++) dir[i] = -dir[i];
      }
      p.position = pos;
      for (int i = 0; i < 3; i++) pos[i] += offset[i];
      JsonElement speed = scheme.components.get("minecraft:particle_initial_speed");
      p.velocity =
          speed != null && speed.isJsonArray()
              ? scheme.vector(speed, c, 3, 0)
              : new double[] {
                dir[0] * scheme.eval(speed, c, 0),
                dir[1] * scheme.eval(speed, c, 0),
                dir[2] * scheme.eval(speed, c, 0)
              };
      p.spin = scheme.number("particle_initial_spin", "rotation", c, 0);
      p.spinRate = scheme.number("particle_initial_spin", "rotation_rate", c, 0);
      p.previousPosition = p.position.clone();
      p.previousSpin = p.spin;
      particles.add(p);
    }

    private void update(Particle p) {
      Context c = p.context;
      c.set("variable.emitter_age", age);
      c.set("variable.particle_age", p.age);
      scheme.curves(c);
      if (scheme.has("particle_motion_parametric")) {
        JsonObject motion = scheme.component("particle_motion_parametric");
        p.position = scheme.vector(motion.get("relative_position"), c, 3, 0);
        p.spin = scheme.eval(motion.get("rotation"), c, p.spin);
      } else {
        double[] a =
            scheme.vector(
                scheme.component("particle_motion_dynamic").get("linear_acceleration"), c, 3, 0);
        double drag = scheme.number("particle_motion_dynamic", "linear_drag_coefficient", c, 0);
        for (int i = 0; i < 3; i++) {
          p.velocity[i] += (a[i] - drag * p.velocity[i]) * DT;
          p.position[i] += p.velocity[i] * DT;
        }
        double spinDrag =
            scheme.number("particle_motion_dynamic", "rotation_drag_coefficient", c, 0);
        p.spinRate +=
            (scheme.number("particle_motion_dynamic", "rotation_acceleration", c, 0)
                    - spinDrag * p.spinRate)
                * DT;
        p.spin += p.spinRate * DT;
      }
    }

    List<Sprite> sprites() {
      return sprites(1);
    }

    List<Sprite> sprites(float partial) {
      partial = Math.max(0, Math.min(1, partial));
      List<Sprite> out = new ArrayList<>();
      boolean local = scheme.number("emitter_local_space", "position", context, 0) != 0;
      JsonObject billboard = scheme.component("particle_appearance_billboard"),
          uv = billboard.has("uv") ? billboard.getAsJsonObject("uv") : new JsonObject();
      for (Particle p : particles) {
        Context c = p.context;
        double renderAge = p.age + partial * DT;
        c.set("variable.particle_age", renderAge);
        scheme.curves(c);
        double[] size = scheme.vector(billboard.get("size"), c, 2, .1),
            origin = scheme.vector(uv.get("uv"), c, 2, 0),
            extent = scheme.vector(uv.get("uv_size"), c, 2, 1);
        double width = scheme.eval(uv.get("texture_width"), c, 1),
            height = scheme.eval(uv.get("texture_height"), c, 1);
        if (uv.has("flipbook")) {
          JsonObject f = uv.getAsJsonObject("flipbook");
          double max = Math.max(1, scheme.eval(f.get("max_frame"), c, 1));
          double frame =
              scheme.eval(f.get("stretch_to_lifetime"), c, 0) != 0
                  ? renderAge / p.lifetime * max
                  : renderAge * scheme.eval(f.get("frames_per_second"), c, 1);
          frame =
              scheme.eval(f.get("loop"), c, 0) != 0
                  ? Math.floor(frame) % max
                  : Math.min(max - 1, Math.floor(frame));
          origin = scheme.vector(f.get("base_UV"), c, 2, 0);
          extent = scheme.vector(f.get("size_UV"), c, 2, 1);
          double[] step = scheme.vector(f.get("step_UV"), c, 2, 0);
          for (int i = 0; i < 2; i++) origin[i] += step[i] * frame;
        }
        double[] color = color(scheme.component("particle_appearance_tinting").get("color"), c),
            position =
                point(
                    local ? matrix : p.birth, interpolate(p.previousPosition, p.position, partial));
        out.add(
            new Sprite(
                position,
                size,
                new double[] {
                  origin[0] / width, origin[1] / height, extent[0] / width, extent[1] / height
                },
                color,
                p.previousSpin + (p.spin - p.previousSpin) * partial,
                local));
        c.set("variable.particle_age", p.age);
        scheme.curves(c);
      }
      return out;
    }

    private static double[] interpolate(double[] previous, double[] current, float partial) {
      double[] result = new double[3];
      for (int i = 0; i < 3; i++) result[i] = previous[i] + (current[i] - previous[i]) * partial;
      return result;
    }

    private double[] color(JsonElement e, Context c) {
      if (e == null) return new double[] {1, 1, 1, 1};
      if (e.isJsonArray()) return scheme.vector(e, c, 4, 1);
      if (e.isJsonPrimitive()) return hex(e.getAsString());
      JsonObject o = e.getAsJsonObject(), gradient = o.getAsJsonObject("gradient");
      if (gradient == null) return new double[] {1, 1, 1, 1};
      TreeMap<Double, double[]> points = new TreeMap<>();
      for (Map.Entry<String, JsonElement> v : gradient.entrySet())
        points.put(
            Double.parseDouble(v.getKey()),
            v.getValue().isJsonArray()
                ? scheme.vector(v.getValue(), c, 4, 1)
                : hex(v.getValue().getAsString()));
      double t = scheme.eval(o.get("interpolant"), c, 0);
      Map.Entry<Double, double[]> a = points.floorEntry(t), b = points.ceilingEntry(t);
      if (a == null) return points.firstEntry().getValue();
      if (b == null || a.getKey().equals(b.getKey())) return a.getValue();
      double f = (t - a.getKey()) / (b.getKey() - a.getKey());
      double[] out = new double[4];
      for (int i = 0; i < 4; i++)
        out[i] = a.getValue()[i] + f * (b.getValue()[i] - a.getValue()[i]);
      return out;
    }
  }

  static double[] hex(String source) {
    String s = source.replace("#", "");
    long n = Long.parseLong(s, 16);
    return new double[] {
      (n >> 16 & 255) / 255d,
      (n >> 8 & 255) / 255d,
      (n & 255) / 255d,
      s.length() == 8 ? (n >> 24 & 255) / 255d : 1
    };
  }

  static double[] point(double[] m, double[] p) {
    return new double[] {
      m[0] * p[0] + m[1] * p[1] + m[2] * p[2] + m[3],
      m[4] * p[0] + m[5] * p[1] + m[6] * p[2] + m[7],
      m[8] * p[0] + m[9] * p[1] + m[10] * p[2] + m[11]
    };
  }

  private static double length(double[] v) {
    return Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
  }

  private static double[] normalize(double[] v) {
    double length = length(v);
    return length < 1e-12 ? v : new double[] {v[0] / length, v[1] / length, v[2] / length};
  }

  private static double[] cross(double[] a, double[] b) {
    return new double[] {
      a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]
    };
  }
}
