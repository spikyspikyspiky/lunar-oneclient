package lunarviewer;

import com.google.gson.*;
import java.util.*;
import java.util.function.Function;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.platform.GlStateManager;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL14;

/**
 * Where cosmetics draw: the GL transforms from the space a caller leaves (a player model's, a GUI tile's) to a
 * cosmetic model's own, and the state its draw sets. Each is a function of plain inputs ({@link Wearer}, model parts,
 * the definition), so the game and lunarDiff, which runs them against Lunar's own placement code, run the same code.
 */
final class Placement {
  private Placement() {}

  /**
   * What a placement reads from its wearer: raw sneaking, whether an emote plays (and each emote bone's global matrix,
   * {@link LunarEmotes#boneMatrix}, or null), the armour worn, and whether the skin has hat-layer pixels.
   */
  record Wearer(boolean sneaking, boolean emoting, boolean helmet, boolean chestplate, boolean leggings, boolean boots,
      boolean hatPixels, Function<String, double[]> emoteGlobal) {
    static Wearer of(ClientPlayerEntity p) {
      java.util.UUID id = p.getUuid();
      return of(p.isSneaking(), LunarEmotes.rendered(id), Hooks.isPreviewMannequin(p),
          new boolean[] {p.getArmor(3) != null, p.getArmor(2) != null, p.getArmor(1) != null, p.getArmor(0) != null},
          SkinLayer.hasHatPixels(p), bone -> LunarEmotes.boneMatrix(id, bone));
    }

    /**
     * {@code armour}: helmet, chestplate, leggings, boots. A Locker model ({@code dummy}: Lunar's dummy players,
     * {@code c.f.h.g.c.g.iT}) meets no armour or skin-layer condition, so its placement reads neither.
     */
    static Wearer of(boolean sneaking, boolean emoting, boolean dummy, boolean[] armour, boolean hatPixels,
        Function<String, double[]> emoteGlobal) {
      return new Wearer(sneaking, emoting, !dummy && armour[0], !dummy && armour[1], !dummy && armour[2], !dummy && armour[3],
          !dummy && hatPixels, emoteGlobal);
    }

    /** This wearer not sneaking. */
    Wearer standing() {
      return new Wearer(false, emoting, helmet, chestplate, leggings, boots, hatPixels, emoteGlobal);
    }

    /** Lunar's crouch offsets apply to a sneaking wearer only while no emote plays. */
    boolean crouching() {
      return sneaking && !emoting;
    }

    /** Lunar's {@code SKIN_LAYER} condition (see {@link SkinLayer}). */
    boolean skinLayer(CosmeticSettings s) {
      return !(helmet && s.overHelmet()) && s.overSkinLayer() && hatPixels;
    }
  }

  /**
   * Where a GEK draw happens, for Lunar's transformation conditions ({@code util.bo$c}): WORLD and GUI hold only with
   * no wearer (a companion in the world; a card or the Locker's companion), PLAYER and the armour and skin-layer ones
   * only on a wearer, THIRD_PERSON or FIRST_PERSON by the view.
   */
  enum Where { PLAYER, FIRST_PERSON, WORLD, GUI }

  private static final double HEIGHT = 1.5078125;

  /** Onto a player model part ({@code name}: Lunar's attached bone), outside emotes: the part's own transform. */
  static void onPart(Wearer w, String name, ModelPart part, float scale) {
    if (part != null) part.transform(scale);
  }

  /** The emote bone for Lunar's attached bone name. */
  private static String boneName(String name) {
    return switch (name) {
      case "HEAD" -> "head";
      case "LEFT_ARM" -> "left_arm";
      case "RIGHT_ARM" -> "right_arm";
      case "LEFT_LEG" -> "left_leg";
      case "RIGHT_LEG" -> "right_leg";
      default -> "low_body";
    };
  }

  /**
   * Whether the transforms since the current GEK draw began ({@link #gekDraw}) mirror its frame: {@link #scale} and
   * {@link #multiply} flip it. Lunar keeps the same flag on its matrix stack ({@code v.f.b.gL}).
   */
  private static boolean mirrored;

  /** GlStateManager's scale, noting a mirror ({@link #mirrored}). */
  static void scale(float x, float y, float z) {
    GlStateManager.scalef(x, y, z);
    if (x * y * z < 0) mirrored = !mirrored;
  }

  /** As {@link #scale(float, float, float)}. */
  static void scale(double x, double y, double z) {
    GlStateManager.scaled(x, y, z);
    if (x * y * z < 0) mirrored = !mirrored;
  }

  private static void multiply(double[] matrix) {
    // Row-major: the upper 3x3's determinant says whether it mirrors.
    double det = matrix[0] * (matrix[5] * matrix[10] - matrix[6] * matrix[9]) - matrix[1] * (matrix[4] * matrix[10] - matrix[6] * matrix[8])
        + matrix[2] * (matrix[4] * matrix[9] - matrix[5] * matrix[8]);
    if (det < 0) mirrored = !mirrored;
    java.nio.DoubleBuffer buffer = org.lwjgl.BufferUtils.createDoubleBuffer(16);
    for (int column = 0; column < 4; column++) for (int row = 0; row < 4; row++) buffer.put(matrix[row * 4 + column]);
    buffer.flip();
    GL11.glMultMatrixd(buffer);
  }

  /**
   * The static cloak's attachment (Lunar's LayerCape mixin): nothing outside an emote; during one, the emote's
   * {@code low_body} bone in its body's space (as {@link #emoteBone}), 0.375 up, then Rz(180).
   */
  static void staticCloak(Wearer w) {
    if (!w.emoting()) return;
    GlStateManager.translatef(0, (float) HEIGHT, 0);
    scale(1, -1, -1);
    double[] global = w.emoteGlobal().apply("low_body");
    if (global != null) multiply(global);
    GlStateManager.translatef(0, .375F, 0);
    GlStateManager.rotatef(180, 0, 0, 1);
  }

  /**
   * The cloth cloak's attachment ({@code v.b.b.e.a(m, g)}): nothing outside an emote; during one, the emote's
   * {@code low_body} bone in its body's space (see {@link #emoteBone}), then 0.35 down. The strip's own transforms
   * ({@link ClothCape#draw}) follow.
   */
  static void clothCloak(Wearer w) {
    if (!w.emoting()) return;
    emoteBone(w, "low_body");
    GlStateManager.translatef(0, -.35F, 0);
  }

  /**
   * During an emote, Lunar's cosmetics hang off the emote bone in its body's space (the BOBJ's: model space moved
   * 1.5078125 down and turned, Y and Z flipped, where {@link LunarEmotes} draws the body): the bone's global matrix
   * (none when the emote's armature lacks it), then Rz(180).
   */
  private static void emoteBone(Wearer w, String bone) {
    GlStateManager.translatef(0, (float) HEIGHT, 0);
    scale(1, -1, -1);
    double[] global = w.emoteGlobal().apply(bone);
    if (global != null) multiply(global);
    GlStateManager.rotatef(180, 0, 0, 1);
  }

  /**
   * From the player model's space to a body-attached GEK model's origin: crouch, the attached part (none for
   * {@code NONE}), then Lunar's Rz(180) and 1.51 down over its X-mirrored bake, which is the mod's raw geometry
   * Y-reflected; 0.065 up over a chestplate for {@code offset_with_chestplate}. During an emote the part is the emote
   * bone instead, as Lunar's {@code e.e.b.d.a} places it: 0.3 down for the shoulder, else a half turn about Y.
   */
  static void gekOnBody(Wearer w, String attachment, ModelPart part, float scale, boolean offsetWithChestplate) {
    if (w.emoting()) {
      // NONE (suits) keeps the player model's frame. Lunar's draws it from its emote body's frame with no bone
      // (e.e.b.d.a), 1.51 below the feet; that looks like a bug, so it isn't ported (an expected difference in lunarDiff).
      if (!attachment.equals("NONE")) {
        emoteBone(w, boneName(attachment));
        if (attachment.equals("SHOULDER")) GlStateManager.translatef(0, -.3F, 0);
        else GlStateManager.rotatef(180, 0, 1, 0);
      }
    } else {
      if (w.crouching()) GlStateManager.translatef(0, .2F, 0);
      if (part != null) part.transform(scale);
    }
    GlStateManager.translatef(0, 1.51F, 0);
    scale(1, -1, 1);
    if (w.chestplate() && offsetWithChestplate) GlStateManager.translatef(0, .065F, 0);
  }

  /**
   * The GL state of a GEK draw, Lunar's {@code lunar_entity_translucent_cull} ({@code c.f.h.a.b.f.A}): blending
   * (SRC_ALPHA, ONE_MINUS_SRC_ALPHA, ONE, ONE_MINUS_SRC_ALPHA), alpha GREATER 0.1, culling, normals normalised and
   * rescaled, white. Lunar's 1.8 draw ({@code v.b.c.d}) also switches to smooth shading first and never switches back,
   * so neither does this. Returns what to put back afterwards (the front face too, which the draw sets).
   */
  static GlChanges gekState() {
    GlStateManager.shadeModel(GL11.GL_SMOOTH);
    // Lunar's texture state (legacy.wrapper.d$m) turns texturing on with the texture. Culling on, in whatever cull face
    // is set (Lunar's cull state sets none; vanilla's is BACK). Lunar's draw (v.b.c.d) turns on both normal fixes.
    GlChanges state = new GlChanges().frontFace().enable(GL11.GL_TEXTURE_2D, true).enable(GL11.GL_BLEND, true)
        .blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA)
        .enable(GL11.GL_ALPHA_TEST, true).alphaFunc(GL11.GL_GREATER, .1F).enable(GL11.GL_CULL_FACE, true)
        .enable(GL11.GL_NORMALIZE, true).enable(GL12.GL_RESCALE_NORMAL, true);
    // White through GlStateManager, as Lunar sets it, and left so afterwards.
    GlStateManager.color4f(1, 1, 1, 1);
    return state;
  }

  /**
   * One GEK draw: {@code bind} its texture, {@link #gekState}, {@code place} then {@code model} (to the mesh's pixels),
   * then the mesh. The GL state and matrix come back afterwards, as Lunar's render-type clear restores what its setup
   * changed, except what Lunar leaves set too: the colour (white) and the shade model (smooth).
   */
  /**
   * As below for a posed mesh ({@link GekModel#pose}), once per texture in {@code binds} (the first is bound before the
   * state, the others between passes): skinned on the GPU ({@link GekSkin}) when it can be, else its vertices are filled
   * in and drawn on the CPU.
   */
  static void gekDraw(Runnable[] binds, Runnable place, Runnable model, GekModel.Buffer mesh) {
    gekDraw(binds[0], place, model, () -> {
      if (GekSkin.usable() && GekSkin.draw(mesh, binds)) return;
      GekModel.model(mesh).fill(mesh);
      for (int pass = 0; pass < binds.length; pass++) {
        if (pass > 0) binds[pass].run();
        GlMesh.draw(mesh.gl, mesh.version, mesh.vertices, mesh.size, true);
      }
    });
  }

  static void gekDraw(Runnable bind, Runnable place, Runnable model, float[] vertices, int size) {
    gekDraw(bind, place, model, () -> GlMesh.draw(vertices, size, true));
  }

  /** Between {@link #beginGroup} and {@link #endGroup}; {@code groupOpen}: its state is set up (by its first draw). */
  private static boolean grouping, groupOpen;
  /** What the open group puts back, and the front face before it. */
  private static GlChanges groupState;
  private static int groupFrontFace;

  /**
   * Starts a group of GEK draws (one player's cosmetics): the state is set ({@link #gekState}) once, by the group's
   * first draw, with one GPU skinning check ({@link GekSkin#begin}); each draw then only binds, places and draws inside
   * its own matrix. Every draw, and whatever its placement flushes (Argentum draws its batched model parts when one
   * moves the matrix to a part), sees the state it would see alone: the draws change nothing in it but the front face,
   * which goes back after each one. Always ended with {@link #endGroup}.
   */
  static void beginGroup() {
    grouping = true;
  }

  /** Ends a group: everything a lone draw puts back comes back once. */
  static void endGroup() {
    grouping = false;
    if (!groupOpen) return;
    groupOpen = false;
    try {
      GekSkin.end();
    } finally {
      groupState.restore();
      groupState = null;
    }
  }

  private static void gekDraw(Runnable bind, Runnable place, Runnable model, Runnable mesh) {
    if (grouping) {
      if (!groupOpen) {
        groupFrontFace = GlGuard.frontFace();
        groupState = gekState();
        groupOpen = true;
        GekSkin.begin();
      }
      GlStateManager.pushMatrix();
      boolean outer = mirrored;
      mirrored = false;
      try {
        bind.run();
        place.run();
        model.run();
        mesh.run();
      } finally {
        GlStateManager.popMatrix();
        mirrored = outer;
        GL11.glFrontFace(groupFrontFace);
      }
      return;
    }
    GlStateManager.pushMatrix();
    boolean outer = mirrored;
    mirrored = false;
    GlChanges state = null;
    try {
      bind.run();
      state = gekState();
      place.run();
      model.run();
      mesh.run();
    } finally {
      GlStateManager.popMatrix();
      mirrored = outer;
      if (state != null) state.restore();
    }
  }

  /**
   * From a GEK model's origin to its mesh's pixels: the definition's transformations for {@code where}, a pet's
   * mirror for Swap Arm (Lunar mirrors only pets, and only on a wearer: {@code e.e.b.d}'s render item, which a card's,
   * {@code ui.osr.e.a.b.b}, doesn't go through), then pixels; outward faces stay in front through whatever mirrors the
   * draw went through.
   */
  static void gekModel(JsonObject definition, Wearer w, CosmeticSettings settings, boolean pet, Where where) {
    transformations(definition, w, settings, where);
    if (settings.flipArm() && pet && (where == Where.PLAYER || where == Where.FIRST_PERSON)) scale(-1, 1, 1);
    scale(1F / 16, 1F / 16, 1F / 16);
    GL11.glFrontFace(gekFrontFace());
  }

  /**
   * The front face that keeps a GEK mesh's outward faces in front: clockwise when the draw's own transforms mirror it.
   * Inside the guard each draw starts from a player model's frame, which every entry point hands over unmirrored on
   * screen (the world's and the hand's perspective, and the inventory's and the Locker's mirrored model under the GUI's
   * flipped ortho), so this needs no glGet; Lunar assumes the same. Outside it (Locker cards) it comes from GL's
   * matrices ({@link GlMesh#frontFace}).
   */
  static int gekFrontFace() {
    if (!GlGuard.inside()) return GlMesh.frontFace();
    int face = mirrored ? GL11.GL_CW : GL11.GL_CCW;
    if (GlAudit.on()) {
      int gl = GlMesh.frontFace();
      if (gl != face) GlAudit.report("GEK front face", "differs from GL's matrices", "tracked " + Integer.toHexString(face) + ", GL " + Integer.toHexString(gl));
    }
    return face;
  }

  private static void transformations(JsonObject definition, Wearer w, CosmeticSettings s, Where where) {
    boolean wearer = where == Where.PLAYER || where == Where.FIRST_PERSON;
    for (Step t : steps(definition)) {
      if (t.all != null) t.apply(t.all);
      else {
        // In Lunar's enum order.
        if (where == Where.WORLD) t.apply(t.world);
        if (where == Where.GUI) t.apply(t.gui);
        if (!wearer) continue;
        t.apply(t.player);
        if (where == Where.FIRST_PERSON) t.apply(t.firstPerson);
        if (where == Where.PLAYER) t.apply(t.thirdPerson);
        if (s.overHelmet() && w.helmet()) t.apply(t.helmet);
        if (s.overChest() && w.chestplate()) t.apply(t.chestplate);
        if (s.overLegs() && w.leggings()) t.apply(t.leggings);
        if (s.overBoots() && w.boots()) t.apply(t.boots);
        if (t.skinLayer != null && w.skinLayer(s)) t.apply(t.skinLayer);
      }
    }
  }

  /**
   * One entry of a GEK definition's {@code transformations}, read once: its type and {x, y, z, angle} for every case
   * ({@code all}), or per case (null where the entry has none).
   */
  private record Step(String type, float[] all, float[] world, float[] gui, float[] player, float[] firstPerson,
      float[] thirdPerson, float[] helmet, float[] chestplate, float[] leggings, float[] boots, float[] skinLayer) {
    /** One GEK transformation, in the mod's Y-reflected frame (X and the rotation's Y and Z axes negated). */
    void apply(float[] v) {
      if (v == null) return;
      switch (type) {
        case "translate" -> GlStateManager.translatef(-v[0], v[1], v[2]);
        case "scale" -> scale(v[0], v[1], v[2]);
        case "rotate" -> GlStateManager.rotatef(v[3], v[0], -v[1], -v[2]);
        default -> throw new IllegalArgumentException("Unknown cosmetic transform");
      }
    }

    static Step of(JsonObject t, JsonObject values) {
      String type = t.get("transformType").getAsString();
      if (values.has("x")) return new Step(type, xyz(values, type), null, null, null, null, null, null, null, null, null, null);
      return new Step(type, null, at(values, "world", type), at(values, "gui", type), at(values, "player", type),
          at(values, "first_person", type), at(values, "third_person", type), at(values, "helmet", type),
          at(values, "chestplate", type), at(values, "leggings", type), at(values, "boots", type), at(values, "skin_layer", type));
    }

    private static float[] at(JsonObject values, String key, String type) {
      return values.has(key) ? xyz(values.getAsJsonObject(key), type) : null;
    }

    private static float[] xyz(JsonObject v, String type) {
      return new float[] {v.get("x").getAsFloat(), v.get("y").getAsFloat(), v.get("z").getAsFloat(),
          type.equals("rotate") ? v.get("angle").getAsFloat() : 0};
    }
  }

  /** Each definition's steps, by identity (render thread; a definition lives as long as its cosmetic). */
  private static final Map<JsonObject, Step[]> STEPS = new java.util.IdentityHashMap<>();

  private static Step[] steps(JsonObject definition) {
    Step[] known = STEPS.get(definition);
    if (known != null) return known;
    List<Step> steps = new ArrayList<>();
    if (definition.has("transformations"))
      for (JsonElement element : definition.getAsJsonArray("transformations")) {
        JsonObject t = element.getAsJsonObject(), values = t.getAsJsonObject("values");
        if (values != null) steps.add(Step.of(t, values));
      }
    Step[] parsed = steps.toArray(new Step[0]);
    STEPS.put(definition, parsed);
    return parsed;
  }

  /** The mod was switched off: parsed steps go with the definitions. */
  static void release() {
    STEPS.clear();
  }

  /**
   * GUI units per block for a GEK cosmetic alone in a w x h card ({@code ui/osr/e/c/a}): {@code h * zoom} (0.7 of it
   * for shields), or smaller if the model's bounds ({@code box}, mesh pixels) wouldn't fit, never under 0.1.
   */
  static double aloneScale(float[] box, double w, double h, double zoom, boolean shield) {
    // Sizes in blocks (the mesh is in model pixels).
    double dx = (box[3] - box[0]) / 16, dy = (box[4] - box[1]) / 16, dz = (box[5] - box[2]) / 16;
    double fitW = (dx + dz) * .725, fitH = dy + (dx + dz) * .275, scale = h * zoom * (shield ? .7 : 1);
    if (fitW > 0 && fitH > 0) scale = Math.max(.1, Math.min(scale, Math.min(w / fitW, h / fitH)));
    return scale;
  }

  /**
   * Lunar's cloak tile ({@code ui.osr.e.c.a}'s cloak branch): the flat cloak alone at {@code s = h * zoom} GUI units per
   * block, x mirrored, turned 180 + 35 degrees, its top {@code 0.4 s} above the tile's middle less 1 unit (Lunar's 2 CSS
   * pixels). Lunar's 20 x 32 x 2 box at 0.0315 follows (the same box as vanilla's at 0.063).
   */
  static void cloakTile(double x, double y, double w, double h, double zoom) {
    double s = h * zoom;
    GlStateManager.translated(x + w / 2, y + h / 2 - s / 2 - 1, 100);
    scale(-s, s, s);
    GlStateManager.translated(0, .1, 0);
    GlStateManager.rotatef(180, 0, 1, 0);
    GlStateManager.rotatef(35, 0, 1, 0);
  }

  /**
   * Lunar's card for a GEK cosmetic alone ({@code ui/osr/e/c/a}): its model bounds' middle on (cx, cy) at {@code s} GUI
   * units per block, turned 35 degrees and seen 15.5 from above; shields side-on. {@code box} is in mesh pixels.
   */
  static void aloneCard(float[] box, double cx, double cy, double s, boolean shield) {
    GlStateManager.translated(cx, cy, 100);
    scale(-1, -1, -1);
    GlStateManager.rotatef(-15.5F, 1, 0, 0);
    GlStateManager.rotatef(35, 0, 1, 0);
    if (shield) {
      GlStateManager.rotatef(90, 0, 1, 0);
      GlStateManager.rotatef(90, 1, 0, 0);
    }
    scale(s, s, s);
    // Lunar's model space mirrors the mesh's X; centre the box there.
    GlStateManager.translated((box[0] + box[3]) / 32, -(box[1] + box[4]) / 32, -(box[2] + box[5]) / 32);
    scale(-1, 1, 1);
  }

  /**
   * Classic wings alone: Lunar places its legacy_dragon_wings model like a cloak at the tile's {@code size}, then
   * applies the wing renderer's attachment with no wearer ({@code e.e.a.i}: turned 180 about Z, 1.51 down) to its
   * X-mirrored model.
   */
  static void aloneWings(double cx, double cy, double size) {
    GlStateManager.translated(cx, cy - size / 2, 100);
    scale(size, size, size);
    GlStateManager.translated(.2, .5, 0);
    GlStateManager.rotatef(180, 0, 1, 0);
    GlStateManager.rotatef(35, 0, 1, 0);
    GlStateManager.rotatef(180, 0, 0, 1);
    GlStateManager.translatef(0, -1.51F, 0);
    scale(-1, 1, 1);
  }

  /**
   * A legacy (OBJ) model on its wearer, after Lunar's {@code e.e.b.f} (since its December 2026 assets, whose meshes
   * carry their own placement): crouch and the head or body part, or during an emote the emote bone (see
   * {@link #emoteBone}) and then a half turn for an item of a headwear type ({@code hat}: Lunar's render-as HAT) or
   * 0.35 down for others; then the armour offsets for the mesh's {@link LegacyFit}, the hat height offset (the setting
   * as stored, a tenth of a block per unit; Lunar's slider range plays no part here) and Lunar's final X and Y mirror.
   * {@code bounds} is the mesh's ({@link ObjMesh#bounds}); {@code scaleHat} is Scale Hat With Headwear.
   */
  static void legacyOnBody(LegacyModel legacy, float[] bounds, boolean hat, Wearer w, CosmeticSettings s, boolean scaleHat,
      ModelPart head, ModelPart body, float scale) {
    boolean onHead = legacy.onHead();
    if (w.emoting()) {
      emoteBone(w, onHead ? "head" : "low_body");
      if (hat) GlStateManager.rotatef(180, 0, 1, 0);
      else GlStateManager.translatef(0, -.35F, 0);
    } else {
      if (w.crouching()) GlStateManager.translatef(0, 0.2F, 0);
      if (onHead) onPart(w, "HEAD", head, scale);
      else onPart(w, "SHOULDER", body, scale);
    }
    armourFit(legacyFit(onHead, bounds), w.helmet() && s.overHelmet(), w.chestplate() && s.overChest(), scaleHat);
    if (hat && Float.isFinite(s.heightOffset())) GlStateManager.translatef(0, -(s.heightOffset() * .1F), 0);
    scale(-1, -1, 1);
  }

  /** How a legacy model sits on its part, which picks its armour offsets (Lunar's {@code e.e.b.g$a}). */
  enum LegacyFit { HEAD, FRONT, BACK, AROUND }

  /**
   * A legacy model's fit from its mesh bounds ({@code e.e.b.g.a}): anything on the head is HEAD; otherwise BACK when the
   * bounds' middle is more than 1/64 block behind, AROUND when they reach more than 1/8 block both ways, else FRONT.
   */
  static LegacyFit legacyFit(boolean onHead, float[] bounds) {
    if (onHead) return LegacyFit.HEAD;
    double middle = ((double) bounds[2] + bounds[5]) / 2;
    if (middle > 0.015625) return LegacyFit.BACK;
    if (bounds[2] < -0.125 && bounds[5] > 0.125) return LegacyFit.AROUND;
    return LegacyFit.FRONT;
  }

  /**
   * Lunar's armour offsets for a legacy model ({@code e.e.b.g.a}): over a helmet (when the item is shown over it), a
   * head item grows by a quarter about a point a quarter block up, only with Scale Hat With Headwear on; over a
   * chestplate, a body item moves 1/16 block out at the front or back, or one around the body widens.
   */
  static void armourFit(LegacyFit fit, boolean overHelmet, boolean overChestplate, boolean scaleHat) {
    if (fit == LegacyFit.HEAD) {
      if (scaleHat && overHelmet) {
        GlStateManager.translatef(0, -.25F, 0);
        scale(1.25F, 1.25F, 1.25F);
        GlStateManager.translatef(0, .25F, 0);
      }
      return;
    }
    if (!overChestplate) return;
    switch (fit) {
      case FRONT -> GlStateManager.translatef(0, 0, -.0625F);
      case BACK -> GlStateManager.translatef(0, 0, .0625F);
      case AROUND -> scale(1.25F, 1, 1.5F);
      default -> {}
    }
  }

  /**
   * Lunar's tile for a legacy model alone ({@code ui.osr.e.c.a}'s legacy branch, with {@code e.e.b.f}'s matrix for no
   * player): from the tile's middle, x mirrored and turned -35 degrees about y and -5 about x, the mesh's placed bounds
   * centred and fitted as a GEK card's are ({@link #fitScale}, from {@code h * zoom} GUI units per block); then the
   * placement itself, a half turn unless the model sits at the back, and the X and Y mirror.
   */
  static void legacyTile(boolean onHead, float[] bounds, double x, double y, double w, double h, double zoom) {
    boolean back = legacyFit(onHead, bounds) == LegacyFit.BACK;
    GlStateManager.translated(x + w / 2, y + h / 2, 100);
    scale(-1, 1, 1);
    GlStateManager.rotatef(-35, 0, 1, 0);
    GlStateManager.rotatef(-5, 1, 0, 0);
    float[] box = placedTileBounds(bounds, back);
    float dx = box[3] - box[0], dy = box[4] - box[1], dz = box[5] - box[2];
    float s = fitScale(dx, dy, dz, (float) w, (float) h, (float) (h * zoom));
    GlStateManager.translated(-(box[0] + dx / 2) * s, -(box[1] + dy / 2) * s, -(box[2] + dz / 2) * s);
    scale(s, s, s);
    if (!back) GlStateManager.rotatef(180, 0, 1, 0);
    scale(-1, -1, 1);
  }

  /**
   * The mesh bounds after the tile's placement (Lunar's {@code transformAab} of it): the X and Y mirror, then a half
   * turn about y unless at the back. Min x, y, z, then max.
   */
  static float[] placedTileBounds(float[] b, boolean back) {
    return back ? new float[] {-b[3], -b[4], b[2], -b[0], -b[1], b[5]} : new float[] {b[0], -b[4], -b[5], b[3], -b[1], -b[2]};
  }

  /**
   * Lunar's card fit ({@code ui.osr.e.c.a}): {@code scale} GUI units per block, or smaller if a box of {@code dx, dy, dz}
   * blocks turned for the card wouldn't fit {@code w x h}, never under 0.1.
   */
  static float fitScale(float dx, float dy, float dz, float w, float h, float scale) {
    float fitW = (dx + dz) * .725F, fitH = dy + (dx + dz) * .275F;
    return fitW > 0 && fitH > 0 ? Math.max(.1F, Math.min(scale, Math.min(w / fitW, h / fitH))) : scale;
  }

}
