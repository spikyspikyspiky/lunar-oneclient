package lunarviewer;

import com.google.gson.*;
import java.util.*;

/**
 * Bedrock geometry in unmodified XYZ pixel coordinates (Y up). Renderer applies its own axis basis
 * and 1/16 scale.
 *
 * <p>Drawing goes through {@link #build} into a per-instance {@link Buffer}: everything about a cube that doesn't depend on
 * the pose is worked out once ({@link Prepared}), bone matrices and vertices are written into reused arrays, and a bone
 * whose world matrix is bit-for-bit the one its vertices were built from keeps them. The arithmetic is the same, in the
 * same order, as building every vertex from scratch, so the vertices are bit-identical.
 */
public final class GekModel {
  public final int textureWidth, textureHeight;
  public final List<Bone> bones;
  public final List<String> unsupported;
  private final Map<String, Bone> byName;
  /** Each bone's parent as an index into {@link #bones}, -1 for a root. */
  private final int[] parents;
  /** Each bone's index in {@link #bones} by name. */
  private final Map<String, Integer> index = new HashMap<>();
  /** {@link #bones} as an array, for the per-frame loops. */
  private final Bone[] boneArray;
  /** Per bone, the floats its cubes write ({@link Prepared#floats}), -1 until first drawn. */
  private final int[] boneFloats;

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
    /** Built the first time the cube is drawn, so a malformed cube fails where it used to: when drawn. */
    Prepared prepared;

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

  /**
   * The pose-independent part of a cube's faces: its own pivot rotation, its eight corners, and per drawn face the
   * corner and UV of each of its four points and its outward direction.
   */
  private static final class Prepared {
    final double[] local, corners;
    final boolean flatX, flatY, flatZ;
    /** Whether {@code local} is finite with a bottom row of exactly (+0, +0, +0, 1) (see {@link #affine}). */
    final boolean affine;
    /** Bit k: corner k is a point of some drawn face. */
    final int usedCorners;
    final int faces;
    /** Per face, four corner indices (q[0..3] in {@code cube}'s terms). */
    final int[] corner;
    /** Per face, four (u, v) pairs already divided by the texture size. */
    final float[] uv;
    /** Per face, its outward direction (mirrored in X on a mirrored cube). */
    final double[] direction;

    Prepared(double[] local, double[] corners, boolean[] flat, int faces, int[] corner, float[] uv, double[] direction) {
      this.local = local; this.corners = corners; flatX = flat[0]; flatY = flat[1]; flatZ = flat[2];
      this.faces = faces; this.corner = corner; this.uv = uv; this.direction = direction;
      boolean finite = true;
      for (double x : local) finite &= Double.isFinite(x);
      affine = finite && Double.doubleToRawLongBits(local[12]) == 0 && Double.doubleToRawLongBits(local[13]) == 0
          && Double.doubleToRawLongBits(local[14]) == 0 && local[15] == 1;
      int used = 0;
      for (int i = 0; i < faces * 4; i++) used |= 1 << corner[i];
      usedCorners = used;
    }

    int floats() { return faces * 48; }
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

  /**
   * Reusable output and scratch space for {@link #build}: one per drawn model instance, used by one thread at a time.
   * {@code vertices[0, size)} hold the last build's mesh (as {@link Mesh#vertices}) until the next build.
   */
  public static final class Buffer {
    public float[] vertices = new float[0];
    public int size;
    /** Changes whenever a build changes {@code vertices[0, size)}: draws can replay what they sent for the same version. */
    int version;
    /** Its display list (see {@link GlMesh.Cache}). */
    final GlMesh.Cache gl = new GlMesh.Cache();
    private GekModel model;
    /** Per bone: this build's world matrix, whether it's computed, what its vertices were built from (null: not yet). */
    private double[][] world, built;
    private boolean[] done;
    /**
     * Per bone: the pose (position, rotation, scale) its world matrix was last computed from, whether that's valid, and
     * whether this build's matrix may differ from the last one's.
     */
    private double[][] inputs;
    private boolean[] known, moved;
    /** Per bone, its local matrix ({@link #local}) from {@code inputs}, kept while they stay (valid when {@code known}). */
    private double[][] locals;
    /** This pose's transform per bone (null: at rest), and each pose key's bone index by identity (-1: none). */
    private GekAnimation.Transform[] byBone;
    private final IdentityHashMap<String, Integer> keys = new IdentityHashMap<>();
    /**
     * The last pose map {@link #resolve} saw, its keys in iteration order and each one's bone (-1: none): the same map
     * with the same keys (a tick's blended pose, frame after frame) resolves without a lookup.
     */
    private Map<String, GekAnimation.Transform> lastPose;
    private String[] poseKeys = new String[0];
    private int[] poseBones = new int[0];
    private int poseSize = -1;
    /** Per bone, its shader uniforms ({@link #skinUniforms}) and whether they're from its current world matrix. */
    float[] skin;
    private boolean[] skinFresh, skinOk;
    /** Per bone, the first float of its geometry in {@code vertices}, -1 when it isn't drawn. */
    private int[] start, nextStart;
    private final double[] t1 = new double[16], t2 = new double[16], t3 = new double[16], rx = new double[16],
        ry = new double[16], rz = new double[16], ryx = new double[16], cube = new double[16], cof = new double[9],
        points = new double[24], normal = new double[3];
    private final double[] r = new double[3], negPivot = new double[3];

    private void reset(GekModel m) {
      model = m;
      version++;
      int n = m.bones.size();
      world = new double[n][16];
      built = new double[n][];
      done = new boolean[n];
      inputs = new double[n][9];
      locals = new double[n][16];
      known = new boolean[n];
      moved = new boolean[n];
      byBone = new GekAnimation.Transform[n];
      keys.clear();
      lastPose = null;
      skin = new float[n * 24];
      skinFresh = new boolean[n];
      skinOk = new boolean[n];
      start = new int[n];
      nextStart = new int[n];
      Arrays.fill(start, -1);
      size = 0;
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
    for (int i = 0; i < list.size(); i++) index.put(list.get(i).name, i);
    boneArray = list.toArray(new Bone[0]);
    boneFloats = new int[list.size()];
    Arrays.fill(boneFloats, -1);
    parents = new int[list.size()];
    for (int i = 0; i < parents.length; i++)
      parents[i] = list.get(i).parent == null ? -1 : index.get(list.get(i).parent);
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
    return mesh(pose, hidden, boneOverrides, null);
  }

  /** As above; a non-null {@code only} draws just the geometry of those bones and their descendants. */
  public Mesh mesh(
      Map<String, GekAnimation.Transform> pose,
      Set<String> hidden,
      Map<String, double[]> boneOverrides,
      Set<String> only) {
    Buffer out = new Buffer();
    build(out, pose, hidden, boneOverrides, only);
    Map<String, double[]> matrices = new LinkedHashMap<>(), locators = new LinkedHashMap<>();
    for (int i = 0; i < bones.size(); i++) {
      Bone b = bones.get(i);
      matrices.put(b.name, out.world[i].clone());
      for (Map.Entry<String, double[]> locator : b.locators.entrySet())
        locators.put(b.name + "/" + locator.getKey(), multiply(out.world[i], locator.getValue()));
    }
    return new Mesh(Arrays.copyOf(out.vertices, out.size), matrices, locators);
  }

  public Mesh mesh(Map<String, GekAnimation.Transform> pose) {
    return mesh(pose, Collections.emptySet());
  }

  /**
   * The posed mesh into {@code out} (as {@link #mesh}, without locators), reusing its arrays and the vertices of every
   * bone whose world matrix and place in the mesh are unchanged since {@code out}'s last build of this model.
   */
  public void build(
      Buffer out,
      Map<String, GekAnimation.Transform> pose,
      Set<String> hidden,
      Map<String, double[]> boneOverrides,
      Set<String> only) {
    pose(out, pose, hidden, boneOverrides, only);
    fill(out);
  }

  /**
   * The first half of {@link #build}: every bone's world matrix and which bones draw, without writing vertices. A GPU
   * draw ({@link GekSkin}) needs only this; {@link #fill} writes the vertices when a CPU draw or a bounds check does.
   */
  void pose(
      Buffer out,
      Map<String, GekAnimation.Transform> pose,
      Set<String> hidden,
      Map<String, double[]> boneOverrides,
      Set<String> only) {
    if (out.model != this) out.reset(this);
    try {
      Arrays.fill(out.done, false);
      resolve(pose, out);
      for (int i = 0; i < parents.length; i++) matrix(i, boneOverrides, out);
      // Which bones draw, and where each one's floats go.
      int size = 0;
      boolean filter = !hidden.isEmpty() || only != null;
      for (int i = 0; i < parents.length; i++) {
        Bone b = boneArray[i];
        boolean visible = !b.hidden;
        if (visible && filter) {
          boolean inside = only == null;
          for (int n = i; n >= 0; n = parents[n]) {
            String name = boneArray[n].name;
            if (hidden.contains(name)) visible = false;
            if (only != null && only.contains(name)) inside = true;
          }
          visible &= inside;
        }
        out.nextStart[i] = visible ? size : -1;
        if (visible) size += floats(i);
      }
      if (!Arrays.equals(out.start, out.nextStart)) {
        int[] swap = out.start; out.start = out.nextStart; out.nextStart = swap;
        Arrays.fill(out.built, null);
      }
      if (out.vertices.length < size) {
        out.vertices = new float[size];
        Arrays.fill(out.built, null);
      }
      if (out.size != size) out.version++;
      out.size = size;
    } catch (RuntimeException failure) {
      out.model = null;
      throw failure;
    }
  }

  /** Bone {@code i}'s float count, worked out the first time it draws (a malformed cube fails then, as before). */
  private int floats(int i) {
    int known = boneFloats[i];
    if (known >= 0) return known;
    int size = 0;
    for (Cube c : boneArray[i].cubes) size += prepared(c).floats();
    return boneFloats[i] = size;
  }

  /** The second half of {@link #build}: the vertices of every drawn bone whose world matrix changed since they were built. */
  void fill(Buffer out) {
    if (out.model != this) throw new IllegalStateException("Buffer not posed for this model");
    try {
      for (int i = 0; i < parents.length; i++) {
        if (out.start[i] < 0) continue;
        double[] m = out.world[i];
        if (out.built[i] != null && Arrays.equals(out.built[i], m)) continue;
        out.version++;
        int at = out.start[i];
        for (Cube c : bones.get(i).cubes) at = cube(c.prepared, m, out, at);
        if (out.built[i] == null) out.built[i] = new double[16];
        System.arraycopy(m, 0, out.built[i], 0, 16);
      }
    } catch (RuntimeException failure) {
      out.model = null;
      throw failure;
    }
  }

  /**
   * This model's static geometry for GPU skinning ({@link GekSkin}): every face {@link #build} can write, in its order,
   * {@link Skin#FLOATS} floats a vertex. {@code first[i]} is bone {@code i}'s first vertex and {@code first[bones]} the
   * count; a {@code neverRender} bone has none. {@code rotated[i]}: bone {@code i} draws a face of a cube with its own
   * rotation.
   */
  record Skin(float[] vertices, int[] first, boolean[] rotated) {
    /**
     * x, y, z: the corner with its cube's own rotation applied, in the bone's frame (pixels); the bone's index; u, v;
     * the face code ({@link #code}); the face's direction turned by the cube's rotation.
     */
    static final int FLOATS = 10;

    /**
     * A face's raw direction (each component -1, 0 or 1, as {@code cube} uses it when the matrix is singular) and its
     * cube's flat axes: {@code (dx + 1) + 3 (dy + 1) + 9 (dz + 1) + 27 (flatX + 2 flatY + 4 flatZ)}.
     */
    static float code(double dx, double dy, double dz, boolean flatX, boolean flatY, boolean flatZ) {
      return (float) ((dx + 1) + 3 * (dy + 1) + 9 * (dz + 1) + 27 * ((flatX ? 1 : 0) + (flatY ? 2 : 0) + (flatZ ? 4 : 0)));
    }
  }

  private Skin skin;

  /** {@link Skin}, built the first time it's asked for. */
  Skin skin() {
    if (skin != null) return skin;
    int[] first = new int[bones.size() + 1];
    boolean[] rotated = new boolean[bones.size()];
    int count = 0;
    for (int i = 0; i < bones.size(); i++) {
      first[i] = count;
      if (bones.get(i).hidden) continue;
      for (Cube c : bones.get(i).cubes) {
        Prepared p = prepared(c);
        count += p.faces * 6;
        double[] m = p.local;
        rotated[i] |= p.faces > 0 && !(m[0] == 1 && m[1] == 0 && m[2] == 0 && m[4] == 0 && m[5] == 1 && m[6] == 0
            && m[8] == 0 && m[9] == 0 && m[10] == 1);
      }
    }
    first[bones.size()] = count;
    float[] v = new float[count * Skin.FLOATS];
    int at = 0;
    for (int i = 0; i < bones.size(); i++) {
      if (bones.get(i).hidden) continue;
      for (Cube cube : bones.get(i).cubes) {
        Prepared c = cube.prepared;
        double[] m = c.local;
        for (int f = 0; f < c.faces; f++) {
          double dx = c.direction[f * 3], dy = c.direction[f * 3 + 1], dz = c.direction[f * 3 + 2];
          float code = Skin.code(dx, dy, dz, c.flatX, c.flatY, c.flatZ);
          // The cube's rotation is orthonormal, so it is its own normal matrix (cofactors(local) = local's 3 x 3).
          float nx = (float) (m[0] * dx + m[1] * dy + m[2] * dz), ny = (float) (m[4] * dx + m[5] * dy + m[6] * dz),
              nz = (float) (m[8] * dx + m[9] * dy + m[10] * dz);
          for (int k = 0; k < 6; k++) {
            int corner = c.corner[f * 4 + TRIANGLES[k]] * 3, uv = f * 8 + TRIANGLES[k] * 2;
            double px = c.corners[corner], py = c.corners[corner + 1], pz = c.corners[corner + 2];
            v[at] = (float) (m[0] * px + m[1] * py + m[2] * pz + m[3]);
            v[at + 1] = (float) (m[4] * px + m[5] * py + m[6] * pz + m[7]);
            v[at + 2] = (float) (m[8] * px + m[9] * py + m[10] * pz + m[11]);
            v[at + 3] = i;
            v[at + 4] = c.uv[uv];
            v[at + 5] = c.uv[uv + 1];
            v[at + 6] = code;
            v[at + 7] = nx;
            v[at + 8] = ny;
            v[at + 9] = nz;
            at += Skin.FLOATS;
          }
        }
      }
    }
    return skin = new Skin(v, first, rotated);
  }

  /** Whether bone {@code i} draws in {@code out}'s last pose. */
  static boolean drawn(Buffer out, int i) {
    return out.start[i] >= 0;
  }

  /**
   * Bone {@code i}'s shader uniforms from {@code out}'s last pose, 24 floats at {@code into[at]}: rows 0 to 2 of its world
   * matrix, then rows 0 to 2 of its normal matrix ({@link #cofactors}) with the first row's fourth float 1 when the
   * matrix is singular (the shader then uses the face's raw direction, as {@code cube} does). Throws as a CPU build would
   * when a drawn bone's matrix isn't finite.
   *
   * <p>False when only the CPU draws this bone as {@code cube} does: it has a rotated cube and its matrix is singular,
   * or so near it (|det| within 1e-9 of its rows' lengths multiplied) that the determinant's sign is rounding noise, but
   * not all zero (a bone scaled to nothing draws nothing). {@code cube} then takes a rotated face's normal, or whether it
   * uses the raw direction, from the noise in that cube's own determinant, which differs from the bone's. An unrotated
   * cube's matrix has the bone's entries, so the bone's decision is the cube's.
   */
  /**
   * {@link #skinUniforms(Buffer, int, float[], int)} into {@code out.skin} at bone {@code i}'s place ({@code i * 24}),
   * worked out again only when the bone's world matrix changed since.
   */
  static boolean skinUniforms(Buffer out, int i) {
    if (!out.skinFresh[i]) {
      out.skinOk[i] = skinUniforms(out, i, out.skin, i * 24);
      out.skinFresh[i] = true;
    }
    return out.skinOk[i];
  }

  static boolean skinUniforms(Buffer out, int i, float[] into, int at) {
    double[] m = out.world[i], cof = out.cof;
    for (int k = 0; k < 12; k++) {
      if (!Double.isFinite(m[k])) throw new IllegalArgumentException("Nonfinite geometry transform");
      into[at + k] = (float) m[k];
    }
    boolean singular = !cofactors(m, cof);
    for (int r = 0; r < 3; r++) {
      into[at + 12 + r * 4] = (float) cof[r * 3];
      into[at + 13 + r * 4] = (float) cof[r * 3 + 1];
      into[at + 14 + r * 4] = (float) cof[r * 3 + 2];
      into[at + 15 + r * 4] = 0;
    }
    if (singular) into[at + 15] = 1;
    if (!out.model.skin().rotated()[i]) return true;
    double det = Math.abs(m[0] * cof[0] + m[1] * cof[1] + m[2] * cof[2]);
    if (singular) det = 0;
    double r0 = Math.sqrt(m[0] * m[0] + m[1] * m[1] + m[2] * m[2]), r1 = Math.sqrt(m[4] * m[4] + m[5] * m[5] + m[6] * m[6]),
        r2 = Math.sqrt(m[8] * m[8] + m[9] * m[9] + m[10] * m[10]);
    return det > 1e-9 * r0 * r1 * r2 || r0 == 0 && r1 == 0 && r2 == 0;
  }

  /** The model {@code out} was last posed for (null when none, or the pose failed). */
  static GekModel model(Buffer out) {
    return out.model;
  }

  /** A bone's own rotation in degrees (zero when the model has no such bone). */
  double[] restRotation(String bone) {
    Bone b = byName.get(bone);
    return b == null ? new double[3] : b.rotation.clone();
  }

  private static final GekAnimation.Transform REST = GekAnimation.Transform.identity();

  /**
   * Bone {@code i}'s world matrix into {@code out.world[i]}: translate(position) * translate(pivot) * rotate(rest +
   * pose) * scale * translate(-pivot), under its parent's.
   */
  /**
   * {@code pose} by bone index into {@code out.byBone}: one pass over its entries, each key's bone found by identity
   * (a pose's keys are the same strings frame after frame), instead of a lookup by name per bone.
   */
  private void resolve(Map<String, GekAnimation.Transform> pose, Buffer out) {
    Arrays.fill(out.byBone, null);
    if (pose == out.lastPose && pose.size() == out.poseSize) {
      int k = 0;
      boolean same = true;
      for (Map.Entry<String, GekAnimation.Transform> e : pose.entrySet()) {
        if (e.getKey() != out.poseKeys[k]) { same = false; break; }
        int index = out.poseBones[k++];
        if (index >= 0) out.byBone[index] = e.getValue();
      }
      if (same) return;
      Arrays.fill(out.byBone, null);
    }
    int size = pose.size(), k = 0;
    if (out.poseKeys.length < size) { out.poseKeys = new String[size]; out.poseBones = new int[size]; }
    // Keys that keep changing (a caller building names each frame) mustn't grow the table without end.
    if (out.keys.size() > 4 * bones.size() + 64) out.keys.clear();
    for (Map.Entry<String, GekAnimation.Transform> e : pose.entrySet()) {
      Integer index = out.keys.get(e.getKey());
      if (index == null) {
        index = this.index.getOrDefault(e.getKey(), -1);
        out.keys.put(e.getKey(), index);
      }
      if (index >= 0) out.byBone[index] = e.getValue();
      out.poseKeys[k] = e.getKey();
      out.poseBones[k++] = index;
    }
    out.lastPose = pose;
    out.poseSize = size;
  }

  private void matrix(int i, Map<String, double[]> overrides, Buffer out) {
    if (out.done[i]) return;
    out.done[i] = true;
    Bone b = boneArray[i];
    double[] m = out.world[i];
    double[] override = overrides.isEmpty() ? null : overrides.get(b.name);
    if (override != null) {
      if (override.length != 16) throw new IllegalArgumentException("Expected bone matrix16");
      for (double value : override)
        if (!Double.isFinite(value)) throw new IllegalArgumentException("Nonfinite bone matrix");
      System.arraycopy(override, 0, m, 0, 16);
      out.known[i] = false;
      out.moved[i] = true;
      out.skinFresh[i] = false;
      return;
    }
    int parent = parents[i];
    if (parent >= 0) matrix(parent, overrides, out);
    GekAnimation.Transform p = out.byBone[i];
    if (p == null) p = REST;
    // The same inputs give the same local matrix, and under an unmoved parent the same world matrix: keep them.
    double[] in = out.inputs[i], local = out.locals[i];
    boolean same = out.known[i] && same(in, p);
    if (same && (parent < 0 || !out.moved[parent])) {
      out.moved[i] = false;
      return;
    }
    if (!same) {
      System.arraycopy(p.position, 0, in, 0, 3);
      System.arraycopy(p.rotation, 0, in, 3, 3);
      System.arraycopy(p.scale, 0, in, 6, 3);
      out.known[i] = true;
      local(b, p, local);
    }
    out.moved[i] = true;
    out.skinFresh[i] = false;
    if (parent < 0) System.arraycopy(local, 0, m, 0, 16);
    else {
      double[] w = out.world[parent];
      if (w[12] == 0 && w[13] == 0 && w[14] == 0 && w[15] == 1) affineTimes(w, local, m);
      else multiply(w, local, m);
    }
  }

  /**
   * A bone's local matrix in closed form, translate(position) * translate(pivot) * rotate(rest + pose) * scale *
   * translate(-pivot) (rotation Z * Y * X from Euler degrees, X and Z negated for this frame), into {@code m}: the same
   * matrix the five 4 x 4 products give, up to float rounding, at a tenth of the arithmetic.
   */
  private static void local(Bone b, GekAnimation.Transform p, double[] m) {
    double x = Math.toRadians(-(b.rotation[0] + p.rotation[0])), y = Math.toRadians(b.rotation[1] + p.rotation[1]),
        z = Math.toRadians(-(b.rotation[2] + p.rotation[2]));
    double cx = Math.cos(x), sx = Math.sin(x), cy = Math.cos(y), sy = Math.sin(y), cz = Math.cos(z), sz = Math.sin(z);
    double s0 = p.scale[0], s1 = p.scale[1], s2 = p.scale[2];
    m[0] = cz * cy * s0; m[1] = (cz * sy * sx - sz * cx) * s1; m[2] = (cz * sy * cx + sz * sx) * s2;
    m[4] = sz * cy * s0; m[5] = (sz * sy * sx + cz * cx) * s1; m[6] = (sz * sy * cx - cz * sx) * s2;
    m[8] = -sy * s0; m[9] = cy * sx * s1; m[10] = cy * cx * s2;
    double px = b.pivot[0], py = b.pivot[1], pz = b.pivot[2];
    m[3] = p.position[0] + px - (m[0] * px + m[1] * py + m[2] * pz);
    m[7] = p.position[1] + py - (m[4] * px + m[5] * py + m[6] * pz);
    m[11] = p.position[2] + pz - (m[8] * px + m[9] * py + m[10] * pz);
    m[12] = 0; m[13] = 0; m[14] = 0; m[15] = 1;
  }

  /** {@code a * b} into {@code m} for two affine matrices (bottom rows 0, 0, 0, 1). */
  private static void affineTimes(double[] a, double[] b, double[] m) {
    for (int r = 0; r < 12; r += 4) {
      double a0 = a[r], a1 = a[r + 1], a2 = a[r + 2];
      m[r] = a0 * b[0] + a1 * b[4] + a2 * b[8];
      m[r + 1] = a0 * b[1] + a1 * b[5] + a2 * b[9];
      m[r + 2] = a0 * b[2] + a1 * b[6] + a2 * b[10];
      m[r + 3] = a0 * b[3] + a1 * b[7] + a2 * b[11] + a[r + 3];
    }
    m[12] = 0; m[13] = 0; m[14] = 0; m[15] = 1;
  }

  /** Whether a pose's position, rotation and scale are bit-for-bit {@code in}. */
  private static boolean same(double[] in, GekAnimation.Transform p) {
    for (int k = 0; k < 3; k++)
      if (Double.doubleToRawLongBits(in[k]) != Double.doubleToRawLongBits(p.position[k])
          || Double.doubleToRawLongBits(in[k + 3]) != Double.doubleToRawLongBits(p.rotation[k])
          || Double.doubleToRawLongBits(in[k + 6]) != Double.doubleToRawLongBits(p.scale[k])) return false;
    return true;
  }

  /**
   * A cube's faces as Lunar's GeckoLib builds them ({@code e.d.d.a.b.c}, {@code e.d.d.a.b.a.a}, {@code .a.d}): in its
   * model frame (this mesh's frame with X negated) the "west" UV goes on the face at its smallest X, and so on; each
   * face's corners take its UV rectangle in the order of {@link #QUADS}, u flipped unless the cube mirrors, then turned
   * by {@code uv_rotation}. Mirroring swaps the west and east corner sets, and for per-face UVs also up and down; the
   * box itself isn't mirrored.
   */
  private Prepared prepared(Cube c) {
    Prepared known = c.prepared;
    if (known != null) return known;
    double x = c.origin[0] - c.inflate,
        y = c.origin[1] - c.inflate,
        z = c.origin[2] - c.inflate,
        X = c.origin[0] + c.size[0] + c.inflate,
        Y = c.origin[1] + c.size[1] + c.inflate,
        Z = c.origin[2] + c.size[2] + c.inflate;
    // Lunar's corners, named by its model frame, here (its x0 is this frame's X).
    double[] corners = {X, y, z, X, y, Z, X, Y, z, X, Y, Z, x, Y, z, x, Y, Z, x, y, z, x, y, Z};
    double[] local =
        multiply(translate(c.pivot), multiply(rotate(c.rotation), translate(negative(c.pivot))));
    boolean boxUv = c.uv != null && c.uv.isJsonArray();
    String[] names = {"west", "east", "north", "south", "up", "down"};
    // Lunar (GeckoLib) builds only the faces on a flat cube's zero axis, judged from the size before inflate.
    int flatAxis = c.size[0] == 0 ? 0 : c.size[1] == 0 ? 1 : c.size[2] == 0 ? 2 : -1;
    int[] faceAxis = {0, 0, 2, 2, 1, 1};
    int faces = 0;
    int[] cornerOf = new int[24];
    float[] uvs = new float[48];
    double[] directions = new double[18];
    for (int f = 0; f < 6; f++) {
      double[] rect;
      int uvRotation = 0;
      if (c.uv == null || flatAxis >= 0 && faceAxis[f] != flatAxis) continue;
      if (boxUv) {
        double[] uv = pair(c.uv);
        double w = Math.floor(c.size[0]), h = Math.floor(c.size[1]), d = Math.floor(c.size[2]);
        double[][] box = {
          {uv[0] + d + w, uv[1] + d, d, h},
          {uv[0], uv[1] + d, d, h},
          {uv[0] + d, uv[1] + d, w, h},
          {uv[0] + 2 * d + w, uv[1] + d, w, h},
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
                    ? new double[] {c.size[2], c.size[1]}
                    : f < 4
                        ? new double[] {c.size[0], c.size[1]}
                        : new double[] {c.size[0], c.size[2]};
        rect = new double[] {uv[0], uv[1], size[0], size[1]};
        uvRotation = Math.floorMod((int) number(face, "uv_rotation", 0), 360);
        if (uvRotation % 90 != 0)
          throw new IllegalArgumentException("UV rotation must be a multiple of 90");
      }
      int set = f;
      if (c.mirror && (f < 2 || f >= 4 && !boxUv)) set = f ^ 1;
      double u0 = rect[0], u1 = rect[0] + rect[2], v0 = rect[1], v1 = rect[1] + rect[3];
      if (!c.mirror) { double t = u0; u0 = u1; u1 = t; }
      double[][] uv = {{u0, v0}, {u1, v0}, {u1, v1}, {u0, v1}};
      // Lunar's corners wind outward in its frame; negating X reverses them, so take them backwards.
      for (int i = 0; i < 4; i++) {
        cornerOf[faces * 4 + i] = QUADS[set][3 - i];
        double[] t = uv[(3 - i + uvRotation / 90) % 4];
        double u = t[0] / textureWidth, v = t[1] / textureHeight;
        if (!Double.isFinite(u) || !Double.isFinite(v))
          throw new IllegalArgumentException("Nonfinite geometry transform");
        uvs[faces * 8 + i * 2] = (float) u;
        uvs[faces * 8 + i * 2 + 1] = (float) v;
      }
      // Lunar lights each face by its own outward direction (negated in X on a mirrored cube, which keeps a mirrored
      // per-face up or down face's direction on the other corner set, pointing into the cube), turned by the cube's
      // normal matrix, so an inside-out cube (a negative inflate past its size) keeps its outward normals.
      System.arraycopy(FACE_DIRECTIONS[f], 0, directions, faces * 3, 3);
      if (c.mirror) directions[faces * 3] = -directions[faces * 3];
      faces++;
    }
    Prepared p = new Prepared(local, corners, new boolean[] {c.size[0] == 0, c.size[1] == 0, c.size[2] == 0}, faces,
        cornerOf, uvs, directions);
    c.prepared = p;
    return p;
  }

  /** Writes a prepared cube's triangles under {@code bone} at {@code vertices[at]}; returns the index after them. */
  private static int cube(Prepared c, double[] bone, Buffer out, int at) {
    if (c.faces == 0) return at;
    double[] m = out.cube, cof = out.cof, q = out.points, normal = out.normal;
    float[] v = out.vertices;
    if (c.affine && Double.isFinite(bone[3]) && Double.isFinite(bone[7]) && Double.isFinite(bone[11])) affine(bone, c.local, m);
    else multiply(bone, c.local, m);
    boolean singular = !cofactors(m, cof);
    for (int k = 0; k < 8; k++) {
      double px = c.corners[k * 3], py = c.corners[k * 3 + 1], pz = c.corners[k * 3 + 2];
      double x = q[k * 3] = m[0] * px + m[1] * py + m[2] * pz + m[3];
      double y = q[k * 3 + 1] = m[4] * px + m[5] * py + m[6] * pz + m[7];
      double z = q[k * 3 + 2] = m[8] * px + m[9] * py + m[10] * pz + m[11];
      // Every drawn vertex is one of these corners: checked once here rather than per vertex.
      if ((c.usedCorners >> k & 1) != 0 && (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)))
        throw new IllegalArgumentException("Nonfinite geometry transform");
    }
    for (int f = 0; f < c.faces; f++) {
      double dx = c.direction[f * 3], dy = c.direction[f * 3 + 1], dz = c.direction[f * 3 + 2];
      if (singular) { normal[0] = dx; normal[1] = dy; normal[2] = dz; }
      else {
        normal[0] = cof[0] * dx + cof[1] * dy + cof[2] * dz;
        normal[1] = cof[3] * dx + cof[4] * dy + cof[5] * dz;
        normal[2] = cof[6] * dx + cof[7] * dy + cof[8] * dz;
      }
      double length =
          Math.sqrt(normal[0] * normal[0] + normal[1] * normal[1] + normal[2] * normal[2]);
      if (length < 1e-12) length = 1;
      fixInvertedFlatCube(c.flatX, c.flatY, c.flatZ, normal, length);
      double nx = normal[0] / length, ny = normal[1] / length, nz = normal[2] / length;
      if (!Double.isFinite(nx) || !Double.isFinite(ny) || !Double.isFinite(nz))
        throw new IllegalArgumentException("Nonfinite geometry transform");
      for (int k = 0; k < 6; k++) {
        int i = TRIANGLES[k], corner = c.corner[f * 4 + i] * 3;
        v[at] = (float) q[corner];
        v[at + 1] = (float) q[corner + 1];
        v[at + 2] = (float) q[corner + 2];
        v[at + 3] = c.uv[f * 8 + i * 2];
        v[at + 4] = c.uv[f * 8 + i * 2 + 1];
        v[at + 5] = (float) nx;
        v[at + 6] = (float) ny;
        v[at + 7] = (float) nz;
        at += 8;
      }
    }
    return at;
  }

  /** The two triangles of a quad, as indices into its four points. */
  private static final int[] TRIANGLES = {0, 1, 2, 0, 2, 3};

  /** Each face's outward direction in this frame (Lunar's {@code Direction} unit vectors with X negated). */
  private static final double[][] FACE_DIRECTIONS = {{1, 0, 0}, {-1, 0, 0}, {0, 0, -1}, {0, 0, 1}, {0, 1, 0}, {0, -1, 0}};

  /** Lunar's corner sets per face ({@code e.d.d.a.b.a.d}), as indices into {@code cube}'s corners. */
  private static final int[][] QUADS = {
    {3, 2, 0, 1}, {4, 5, 7, 6}, {2, 4, 6, 0}, {5, 3, 1, 7}, {3, 5, 4, 2}, {0, 6, 7, 1}
  };

  /**
   * GeckoLib 4's {@code fixInvertedFlatCube}, which Lunar applies to each transformed face normal: on a flat cube,
   * both faces of the plane get the normal on the positive side of each axis it is flat across. Lunar tests in its
   * model frame, which is this mesh's frame with X negated, so the X rule flips a positive X here. {@code length} is
   * the normal's length; {@code x}, {@code y}, {@code z} say which sizes are zero.
   */
  static void fixInvertedFlatCube(boolean x, boolean y, boolean z, double[] normal, double length) {
    if (normal[0] / length > 0 && (y || z)) normal[0] = -normal[0];
    if (normal[1] / length < 0 && (x || z)) normal[1] = -normal[1];
    if (normal[2] / length < 0 && (x || y)) normal[2] = -normal[2];
  }

  /**
   * The inverse transpose of a row-major affine matrix's 3 x 3 part, row-major 3 x 3, up to a positive factor (the
   * cofactor matrix, signed by the determinant), into {@code cof}: what Lunar's pose stack keeps as its normal matrix.
   * False when singular.
   */
  static boolean cofactors(double[] m, double[] cof) {
    double a = m[0], b = m[1], c = m[2], d = m[4], e = m[5], f = m[6], g = m[8], h = m[9], i = m[10];
    cof[0] = e * i - f * h; cof[1] = f * g - d * i; cof[2] = d * h - e * g;
    cof[3] = c * h - b * i; cof[4] = a * i - c * g; cof[5] = b * g - a * h;
    cof[6] = b * f - c * e; cof[7] = c * d - a * f; cof[8] = a * e - b * d;
    double det = a * cof[0] + b * cof[1] + c * cof[2];
    if (det == 0) return false;
    if (det < 0) for (int k = 0; k < 9; k++) cof[k] = -cof[k];
    return true;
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

  public static double[] identity() {
    return new double[] {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
  }

  public static double[] multiply(double[] a, double[] b) {
    double[] m = new double[16];
    multiply(a, b, m);
    return m;
  }

  /**
   * Rows 0 to 2 of {@code a * b} into {@code m} (row 3 is left as it was), bit for bit what {@link #multiply(double[],
   * double[], double[])} gives them, for a {@code b} whose bottom row is exactly (+0, +0, +0, 1) and an {@code a} whose
   * fourth column (3, 7, 11) is finite. The products left out are then that column times +0, each a signed zero, and a
   * sum that starts at +0.0 is never -0.0, so adding a signed zero to it changes nothing; the last term of column 3 is
   * {@code a[i][3] * 1}.
   */
  private static void affine(double[] a, double[] b, double[] m) {
    for (int i = 0; i < 12; i += 4) {
      double a0 = a[i], a1 = a[i + 1], a2 = a[i + 2];
      m[i] = 0.0 + a0 * b[0] + a1 * b[4] + a2 * b[8];
      m[i + 1] = 0.0 + a0 * b[1] + a1 * b[5] + a2 * b[9];
      m[i + 2] = 0.0 + a0 * b[2] + a1 * b[6] + a2 * b[10];
      m[i + 3] = 0.0 + a0 * b[3] + a1 * b[7] + a2 * b[11] + a[i + 3];
    }
  }

  /** {@code a * b} into {@code m}, which must be neither. */
  private static void multiply(double[] a, double[] b, double[] m) {
    for (int i = 0; i < 4; i++)
      for (int j = 0; j < 4; j++) {
        double s = 0;
        for (int k = 0; k < 4; k++) s += a[i * 4 + k] * b[k * 4 + j];
        m[i * 4 + j] = s;
      }
  }

  private static double[] translate(double[] v) {
    double[] m = new double[16];
    translate(v, m);
    return m;
  }

  private static void translate(double[] v, double[] m) {
    setIdentity(m);
    m[3] = v[0];
    m[7] = v[1];
    m[11] = v[2];
  }

  private static void scale(double[] v, double[] m) {
    setIdentity(m);
    m[0] = v[0];
    m[5] = v[1];
    m[10] = v[2];
  }

  private static void setIdentity(double[] m) {
    m[0] = 1; m[1] = 0; m[2] = 0; m[3] = 0;
    m[4] = 0; m[5] = 1; m[6] = 0; m[7] = 0;
    m[8] = 0; m[9] = 0; m[10] = 1; m[11] = 0;
    m[12] = 0; m[13] = 0; m[14] = 0; m[15] = 1;
  }

  private static double[] rotate(double[] v) {
    double[] m = new double[16];
    rotate(v, new Buffer(), m);
    return m;
  }

  /** Z * Y * X from Euler degrees (X and Z negated for this frame) into {@code m}, using {@code s}'s scratch. */
  private static void rotate(double[] v, Buffer s, double[] m) {
    double x = Math.toRadians(-v[0]),
        y = Math.toRadians(v[1]),
        z = Math.toRadians(-v[2]),
        cx = Math.cos(x),
        sx = Math.sin(x),
        cy = Math.cos(y),
        sy = Math.sin(y),
        cz = Math.cos(z),
        sz = Math.sin(z);
    double[] X = s.rx, Y = s.ry, Z = s.rz;
    setIdentity(X); X[5] = cx; X[6] = -sx; X[9] = sx; X[10] = cx;
    setIdentity(Y); Y[0] = cy; Y[2] = sy; Y[8] = -sy; Y[10] = cy;
    setIdentity(Z); Z[0] = cz; Z[1] = -sz; Z[4] = sz; Z[5] = cz;
    multiply(Y, X, s.ryx);
    multiply(Z, s.ryx, m);
  }

  public static double[] point(double[] m, double[] v) {
    return new double[] {
      m[0] * v[0] + m[1] * v[1] + m[2] * v[2] + m[3],
      m[4] * v[0] + m[5] * v[1] + m[6] * v[2] + m[7],
      m[8] * v[0] + m[9] * v[1] + m[10] * v[2] + m[11]
    };
  }
}
