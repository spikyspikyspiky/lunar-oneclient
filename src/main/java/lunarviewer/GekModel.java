package lunarviewer;

import com.google.gson.*;
import java.util.*;

/**
 * Bedrock geometry in unmodified XYZ pixel coordinates (Y up). Renderer applies its own axis basis
 * and 1/16 scale.
 */
public final class GekModel {
  public final int textureWidth, textureHeight;
  public final List<Bone> bones;
  public final List<String> unsupported;
  private final Map<String, Bone> byName;

  public static final class Bone {
    public final String name, parent;
    public final double[] pivot, rotation;
    public final Map<String, double[]> locators;
    private final List<Cube> cubes;
    private final boolean hidden;

    Bone(JsonObject b) {
      name = b.get("name").getAsString();
      parent = b.has("parent") ? b.get("parent").getAsString() : null;
      pivot = vector(b, "pivot", 0);
      rotation = vector(b, "rotation", 0);
      hidden = bool(b, "neverRender", false);
      locators = new LinkedHashMap<>();
      if (b.has("locators"))
        for (Map.Entry<String, JsonElement> e : b.getAsJsonObject("locators").entrySet()) {
          JsonElement v = e.getValue();
          JsonObject o = v.isJsonObject() ? v.getAsJsonObject() : null;
          double[] offset = o == null ? vector(v, 0) : vector(o, "offset", 0),
              rotate = o == null ? new double[3] : vector(o, "rotation", 0);
          locators.put(e.getKey(), multiply(translate(offset), rotate(rotate)));
        }
      cubes = new ArrayList<>();
      if (b.has("cubes"))
        for (JsonElement c : b.getAsJsonArray("cubes"))
          cubes.add(
              new Cube(c.getAsJsonObject(), number(b, "inflate", 0), bool(b, "mirror", false)));
    }
  }

  private static final class Cube {
    final double[] origin, size, pivot, rotation;
    final double inflate;
    final boolean mirror;
    final JsonElement uv;

    Cube(JsonObject c, double inflate, boolean mirror) {
      origin = vector(c, "origin", 0);
      size = vector(c, "size", 0);
      pivot = vector(c, "pivot", 0);
      rotation = vector(c, "rotation", 0);
      this.inflate = number(c, "inflate", inflate);
      this.mirror = bool(c, "mirror", mirror);
      uv = c.get("uv");
    }
  }

  public static final class Mesh {
    /** Interleaved x,y,z,u,v,nx,ny,nz; xyz in pixels, UV normalized. */
    public final float[] vertices;

    /** Row-major affine matrices in pixel coordinates. Locator keys are boneName/locatorName. */
    public final Map<String, double[]> boneMatrices, locators;

    Mesh(float[] v, Map<String, double[]> bones, Map<String, double[]> locators) {
      vertices = v;
      boneMatrices = Collections.unmodifiableMap(bones);
      this.locators = Collections.unmodifiableMap(locators);
    }
  }

  private GekModel(JsonObject geometry) {
    JsonObject desc =
        geometry.has("description") ? geometry.getAsJsonObject("description") : geometry;
    textureWidth = (int) number(desc, "texture_width", number(desc, "texturewidth", 64));
    textureHeight = (int) number(desc, "texture_height", number(desc, "textureheight", 64));
    if (textureWidth < 1 || textureHeight < 1)
      throw new IllegalArgumentException("Invalid geometry texture size");
    List<Bone> list = new ArrayList<>();
    byName = new LinkedHashMap<>();
    List<String> warnings = new ArrayList<>();
    JsonArray input = geometry.getAsJsonArray("bones");
    if (input == null || input.size() > 4096)
      throw new IllegalArgumentException("Invalid geometry bone count");
    int count = 0;
    for (JsonElement e : input) {
      JsonObject b = e.getAsJsonObject();
      Bone bone = new Bone(b);
      if (byName.put(bone.name, bone) != null)
        throw new IllegalArgumentException("Duplicate bone " + bone.name);
      count += bone.cubes.size();
      if (count > 100000) throw new IllegalArgumentException("Geometry cube limit");
      list.add(bone);
      for (String key : Arrays.asList("poly_mesh", "texture_meshes", "binding", "reset"))
        if (b.has(key)) warnings.add(bone.name + ":" + key);
    }
    for (Bone b : list) {
      Set<String> visited = new HashSet<>();
      Bone n = b;
      while (n != null) {
        if (!visited.add(n.name))
          throw new IllegalArgumentException("Cyclic bone parent " + n.name);
        if (n.parent != null && !byName.containsKey(n.parent))
          throw new IllegalArgumentException("Missing bone parent " + n.parent);
        n = byName.get(n.parent);
      }
    }
    bones = Collections.unmodifiableList(list);
    unsupported = Collections.unmodifiableList(warnings);
  }

  public static GekModel parse(JsonObject json) {
    if (json.has("minecraft:geometry")) {
      JsonArray a = json.getAsJsonArray("minecraft:geometry");
      if (a.size() != 1) throw new IllegalArgumentException("Select one geometry before parsing");
      return new GekModel(a.get(0).getAsJsonObject());
    }
    if (json.has("bones")) return new GekModel(json);
    for (Map.Entry<String, JsonElement> e : json.entrySet())
      if (e.getKey().startsWith("geometry.") && e.getValue().isJsonObject())
        return new GekModel(e.getValue().getAsJsonObject());
    throw new IllegalArgumentException("Expected geometry JSON, not a .gek wrapper");
  }

  public Mesh mesh(Map<String, GekAnimation.Transform> pose, Set<String> hidden) {
    return mesh(pose, hidden, Collections.emptyMap());
  }

  /** Overrides replace a bone's global deformation matrix; children retain local transforms. */
  public Mesh mesh(
      Map<String, GekAnimation.Transform> pose,
      Set<String> hidden,
      Map<String, double[]> boneOverrides) {
    Map<String, double[]> matrices = new LinkedHashMap<>(), locators = new LinkedHashMap<>();
    FloatList out = new FloatList();
    for (Bone b : bones) {
      double[] m = matrix(b, pose, matrices, boneOverrides);
      for (Map.Entry<String, double[]> locator : b.locators.entrySet())
        locators.put(b.name + "/" + locator.getKey(), multiply(m, locator.getValue()));
      boolean visible = !b.hidden;
      for (Bone n = b; n != null; n = byName.get(n.parent))
        if (hidden.contains(n.name)) visible = false;
      if (!visible) continue;
      for (Cube c : b.cubes) cube(c, m, out);
    }
    return new Mesh(out.array(), matrices, locators);
  }

  public Mesh mesh(Map<String, GekAnimation.Transform> pose) {
    return mesh(pose, Collections.emptySet());
  }

  private double[] matrix(
      Bone b,
      Map<String, GekAnimation.Transform> pose,
      Map<String, double[]> cache,
      Map<String, double[]> overrides) {
    double[] known = cache.get(b.name);
    if (known != null) return known;
    double[] override = overrides.get(b.name);
    if (override != null) {
      if (override.length != 16) throw new IllegalArgumentException("Expected bone matrix16");
      for (double value : override)
        if (!Double.isFinite(value)) throw new IllegalArgumentException("Nonfinite bone matrix");
      double[] copy = override.clone();
      cache.put(b.name, copy);
      return copy;
    }
    GekAnimation.Transform p = pose.get(b.name);
    if (p == null) p = GekAnimation.Transform.identity();
    double[] r = {
      b.rotation[0] + p.rotation[0], b.rotation[1] + p.rotation[1], b.rotation[2] + p.rotation[2]
    };
    double[] m =
        multiply(
            translate(p.position),
            multiply(
                translate(b.pivot),
                multiply(rotate(r), multiply(scale(p.scale), translate(negative(b.pivot))))));
    if (b.parent != null) m = multiply(matrix(byName.get(b.parent), pose, cache, overrides), m);
    cache.put(b.name, m);
    return m;
  }

  private void cube(Cube c, double[] bone, FloatList out) {
    double x = c.origin[0] - c.inflate,
        y = c.origin[1] - c.inflate,
        z = c.origin[2] - c.inflate,
        X = c.origin[0] + c.size[0] + c.inflate,
        Y = c.origin[1] + c.size[1] + c.inflate,
        Z = c.origin[2] + c.size[2] + c.inflate;
    double[][] points = {
      {x, y, z}, {X, y, z}, {X, Y, z}, {x, Y, z}, {x, y, Z}, {X, y, Z}, {X, Y, Z}, {x, Y, Z}
    };
    if (c.mirror) for (double[] p : points) p[0] = x + X - p[0];
    double[] m =
        multiply(
            bone,
            multiply(
                translate(c.pivot), multiply(rotate(c.rotation), translate(negative(c.pivot)))));
    String[] names = {"north", "south", "west", "east", "up", "down"};
    int[][] indices = {
      {1, 0, 3, 2}, {4, 5, 6, 7}, {0, 4, 7, 3}, {5, 1, 2, 6}, {3, 7, 6, 2}, {0, 1, 5, 4}
    };
    for (int f = 0; f < 6; f++) {
      double[] rect;
      int uvRotation = 0;
      if (c.uv == null) continue;
      if (c.uv.isJsonArray()) {
        double[] uv = pair(c.uv);
        double w = Math.floor(c.size[0]), h = Math.floor(c.size[1]), d = Math.floor(c.size[2]);
        double[][] box = {
          {uv[0] + d, uv[1] + d, w, h},
          {uv[0] + 2 * d + w, uv[1] + d, w, h},
          {uv[0] + d + w, uv[1] + d, d, h},
          {uv[0], uv[1] + d, d, h},
          {uv[0] + d, uv[1], w, d},
          {uv[0] + d + w, uv[1] + d, w, -d}
        };
        rect = box[f];
      } else {
        JsonObject face =
            c.uv.getAsJsonObject().has(names[f])
                ? c.uv.getAsJsonObject().getAsJsonObject(names[f])
                : null;
        if (face == null) continue;
        double[] uv = pair(face.get("uv"));
        double[] size =
            face.has("uv_size")
                ? pair(face.get("uv_size"))
                : f < 2
                    ? new double[] {c.size[0], c.size[1]}
                    : f < 4
                        ? new double[] {c.size[2], c.size[1]}
                        : new double[] {c.size[0], c.size[2]};
        rect = new double[] {uv[0], uv[1], size[0], size[1]};
        uvRotation = (int) number(face, "uv_rotation", 0);
        if (uvRotation % 90 != 0)
          throw new IllegalArgumentException("UV rotation must be a multiple of 90");
      }
      double[][] q = new double[4][],
          uv =
              {
                {rect[0] + rect[2], rect[1] + rect[3]},
                {rect[0], rect[1] + rect[3]},
                {rect[0], rect[1]},
                {rect[0] + rect[2], rect[1]}
              };
      for (int i = 0; i < 4; i++) q[i] = point(m, points[indices[f][i]]);
      int[] order = c.mirror ? new int[] {3, 2, 1, 3, 1, 0} : new int[] {0, 1, 2, 0, 2, 3};
      double[] a = subtract(q[order[1]], q[order[0]]),
          b = subtract(q[order[2]], q[order[0]]),
          normal =
              {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
      double length =
          Math.sqrt(normal[0] * normal[0] + normal[1] * normal[1] + normal[2] * normal[2]);
      if (length < 1e-12) continue;
      for (int i : order) {
        int t = Math.floorMod(i + uvRotation / 90, 4);
        out.add(
            q[i][0],
            q[i][1],
            q[i][2],
            uv[t][0] / textureWidth,
            uv[t][1] / textureHeight,
            normal[0] / length,
            normal[1] / length,
            normal[2] / length);
      }
    }
  }

  private static final class FloatList {
    float[] values = new float[4096];
    int size;

    void add(double... v) {
      if (size + v.length > values.length)
        values = Arrays.copyOf(values, Math.max(values.length * 2, size + v.length));
      for (double x : v) {
        if (!Double.isFinite(x)) throw new IllegalArgumentException("Nonfinite geometry transform");
        values[size++] = (float) x;
      }
    }

    float[] array() {
      return Arrays.copyOf(values, size);
    }
  }

  static double number(JsonObject o, String key, double fallback) {
    return o.has(key) ? o.get(key).getAsDouble() : fallback;
  }

  static boolean bool(JsonObject o, String key, boolean fallback) {
    return o.has(key) ? o.get(key).getAsBoolean() : fallback;
  }

  static double[] vector(JsonObject o, String key, double fallback) {
    return o.has(key) ? vector(o.get(key), fallback) : new double[] {fallback, fallback, fallback};
  }

  static double[] vector(JsonElement e, double fallback) {
    if (e == null) return new double[] {fallback, fallback, fallback};
    if (e.isJsonPrimitive()) {
      double v = e.getAsDouble();
      return new double[] {v, v, v};
    }
    JsonArray a = e.getAsJsonArray();
    if (a.size() != 3) throw new IllegalArgumentException("Expected vector3");
    double[] v = {a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble()};
    for (double n : v)
      if (!Double.isFinite(n)) throw new IllegalArgumentException("Nonfinite vector");
    return v;
  }

  private static double[] pair(JsonElement e) {
    JsonArray a = e.getAsJsonArray();
    if (a.size() != 2) throw new IllegalArgumentException("Expected UV pair");
    return new double[] {a.get(0).getAsDouble(), a.get(1).getAsDouble()};
  }

  private static double[] negative(double[] v) {
    return new double[] {-v[0], -v[1], -v[2]};
  }

  private static double[] subtract(double[] a, double[] b) {
    return new double[] {a[0] - b[0], a[1] - b[1], a[2] - b[2]};
  }

  public static double[] identity() {
    return new double[] {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
  }

  public static double[] multiply(double[] a, double[] b) {
    double[] m = new double[16];
    for (int i = 0; i < 4; i++)
      for (int j = 0; j < 4; j++)
        for (int k = 0; k < 4; k++) m[i * 4 + j] += a[i * 4 + k] * b[k * 4 + j];
    return m;
  }

  private static double[] translate(double[] v) {
    double[] m = identity();
    m[3] = v[0];
    m[7] = v[1];
    m[11] = v[2];
    return m;
  }

  private static double[] scale(double[] v) {
    double[] m = identity();
    m[0] = v[0];
    m[5] = v[1];
    m[10] = v[2];
    return m;
  }

  private static double[] rotate(double[] v) {
    double x = Math.toRadians(-v[0]),
        y = Math.toRadians(v[1]),
        z = Math.toRadians(-v[2]),
        cx = Math.cos(x),
        sx = Math.sin(x),
        cy = Math.cos(y),
        sy = Math.sin(y),
        cz = Math.cos(z),
        sz = Math.sin(z);
    double[] X = {1, 0, 0, 0, 0, cx, -sx, 0, 0, sx, cx, 0, 0, 0, 0, 1},
        Y = {cy, 0, sy, 0, 0, 1, 0, 0, -sy, 0, cy, 0, 0, 0, 0, 1},
        Z = {cz, -sz, 0, 0, sz, cz, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
    return multiply(Z, multiply(Y, X));
  }

  public static double[] point(double[] m, double[] v) {
    return new double[] {
      m[0] * v[0] + m[1] * v[1] + m[2] * v[2] + m[3],
      m[4] * v[0] + m[5] * v[1] + m[6] * v[2] + m[7],
      m[8] * v[0] + m[9] * v[1] + m[10] * v[2] + m[11]
    };
  }
}
