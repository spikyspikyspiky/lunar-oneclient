package lunarviewer;

import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.HitResult;

/**
 * Placing and removing your own sprays, with Lunar's sender rules (its spray manager, decoded in stage 3):
 * <ul>
 *   <li>A block ray from your eyes, as long as your reach, that passes through blocks without a collision box. The
 *       hit face must lie on a whole-block plane (no slab tops or stair steps), and every block the spray covers must
 *       pass {@link LunarSprays#valid}; at most 8 sprays stack on one spot.
 *   <li>Floors and ceilings take your head's yaw (negated on ceilings); walls take 0.
 *   <li>The wheel always snaps hard: centred on the block face, yaw to 90 degrees. Spray Keys snap softly while
 *       Always Snap Sprays is on or Spray Snap is held: in-plane coordinates to the nearest half block within 0.1,
 *       and the rotation to the nearest 90 degrees within 4.5.
 *   <li>Placing and removing share a 900 ms cooldown. Your spray shows at once (Lunar doesn't wait for the server)
 *       and your oldest goes when you're over Lunar's active limit; the server's reply is ignored, as in Lunar.
 * </ul>
 */
final class SprayPlacer {
  static final long COOLDOWN_MS = 900;
  /** Degrees per mouse-wheel notch while a Spray Key is held. */
  static final float SCROLL_STEP = 2;
  private static long lastUse;
  /** The one-based Spray Key being held (its ghost follows the crosshair), or 0. */
  private static int heldSlot;
  private static float scrollOffset;
  private static boolean snapHeld;

  private SprayPlacer() {}

  /** Where a spray would go and whether Lunar would accept it there. */
  record Aim(LunarSprays.Placement placement, boolean valid) {}

  static void snapKey(boolean down) {
    snapHeld = down;
  }

  private static boolean snapping() {
    return LunarConfig.alwaysSnapSprays || snapHeld;
  }

  /** Spray Key N pressed: the ghost preview appears; empty slots and disabled sprays say so instead. */
  static void keyDown(int slot) {
    if (Minecraft.getInstance().player == null || Minecraft.getInstance().screen != null) return;
    if (!LunarConfig.showSprays) {
      Toasts.error("Sprays are disabled, you must enable sprays first");
      return;
    }
    if (!Locker.sprayWheel().containsKey(slot)) {
      Toasts.error("No spray selected in slot " + slot);
      return;
    }
    heldSlot = slot;
    scrollOffset = 0;
  }

  /** Spray Key N released: places where the ghost is, if Lunar would accept it there. */
  static void keyUp(int slot) {
    if (heldSlot != slot) return;
    heldSlot = 0;
    Integer id = Locker.sprayWheel().get(slot);
    if (id != null) place(id, false, scrollOffset);
  }

  /** The mouse wheel turns the ghost while a Spray Key is held; true consumes the scroll (no hotbar change). */
  static boolean scrolled(int direction) {
    if (heldSlot == 0) return false;
    scrollOffset += direction > 0 ? SCROLL_STEP : -SCROLL_STEP;
    return true;
  }

  /** The ghost to draw this frame, or null. */
  static Aim ghost(float partial) {
    if (heldSlot == 0) return null;
    Integer id = Locker.sprayWheel().get(heldSlot);
    return id == null ? null : aim(id, false, scrollOffset, partial);
  }

  /**
   * The wheel's placement (hard snap), as Lunar's {@code spray(slot)}: with Sprays off it says so; otherwise, in a
   * world, it clicks and places, warning "Failed to create spray" when it can't.
   */
  static void placeFromWheel(int sprayId) {
    if (!LunarConfig.showSprays) {
      Toasts.error("Sprays are disabled, you must enable sprays first");
      return;
    }
    if (Minecraft.getInstance().world == null) return;
    LockerUi.click();
    place(sprayId, true, 0);
  }

  /**
   * Lunar's {@code blockInteractionRange} on 1.8: 6 blocks with the creative "extended reach", else the controller's
   * reach (4.5 in survival). Sprays aim, remove and accept others' sprays by it.
   */
  static double reach() {
    Minecraft mc = Minecraft.getInstance();
    return mc.interactionManager.hasExtendedReach() ? 6 : mc.interactionManager.getReach();
  }

  private static void place(int sprayId, boolean wheel, float extraRotation) {
    long now = System.currentTimeMillis();
    if (now - lastUse < COOLDOWN_MS || !Viewer.backend.connected()) return;
    Aim aim = aim(sprayId, wheel, extraRotation, 1);
    if (aim == null || !aim.valid()) {
      if (wheel) Toasts.warning("Failed to create spray");
      return;
    }
    lastUse = now;
    LunarSprays.Placement p = aim.placement();
    LunarSprays.addOwn(p, Locker.maxActiveSprays());
    Viewer.backend.request("spray.v1.SprayService", "UseSpray", Proto.write()
        .number(1, sprayId)
        .bytes(2, vector(p.x, p.y, p.z))
        .number(3, p.face)
        .floating(4, p.rotation)
        .build());
  }

  /**
   * Remove Spray ({@code J.bPP}): your nearest spray along your view within reach (blocks in between don't matter, as
   * in Lunar). It goes locally even offline; {@code RemoveSpray} is sent only while connected.
   */
  static void remove() {
    long now = System.currentTimeMillis();
    Minecraft mc = Minecraft.getInstance();
    if (now - lastUse < COOLDOWN_MS || mc.player == null) return;
    // Lunar starts the cooldown on every press, whether or not a spray is hit.
    lastUse = now;
    Vec3d eye = mc.player.getEyePosition(1), look = mc.player.getRotationVector(1);
    LunarSprays.Placement hit = LunarSprays.nearestOwn(mc.player.getUuid(), eye, look, reach());
    if (hit == null) return;
    LunarSprays.removeOwn(hit);
    if (Viewer.backend.connected())
      Viewer.backend.request("spray.v1.SprayService", "RemoveSpray", Proto.write().bytes(1, vector(hit.x, hit.y, hit.z)).build());
  }

  static byte[] vector(float x, float y, float z) {
    return Proto.write().floating(1, x).floating(2, y).floating(3, z).build();
  }

  /** Lunar's aim: null when the ray hits nothing or a face off the block grid. */
  static Aim aim(int sprayId, boolean hardSnap, float extraRotation, float partial) {
    Minecraft mc = Minecraft.getInstance();
    LocalClientPlayerEntity player = mc.player;
    LunarSprays.Definition definition = LunarSprays.definition(sprayId);
    if (player == null || mc.world == null || definition == null) return null;
    Vec3d eye = player.getEyePosition(partial), look = player.getRotationVector(partial);
    double reach = reach();
    HitResult hit = mc.world.rayTrace(eye, eye.add(look.x * reach, look.y * reach, look.z * reach), false, true, false);
    if (hit == null || hit.type != HitResult.Type.BLOCK || hit.face == null) return null;
    float yaw = player.lastHeadYaw + (player.headYaw - player.lastHeadYaw) * partial;
    float[] placed = placement(hit.facePos.x, hit.facePos.y, hit.facePos.z, hit.face, yaw, hardSnap, snapping(), extraRotation);
    if (placed == null) return null;
    UUID self = player.getUuid();
    LunarSprays.Placement p = new LunarSprays.Placement(self, sprayId, placed[0], placed[1], placed[2], hit.face.getId() + 1,
        placed[3], Locker.maxActiveSprays());
    p.definition = definition;
    p.support = LunarSprays.support(p);
    p.depth = LunarSprays.depthFor(p);
    return new Aim(p, !p.support.isEmpty() && p.depth <= 8 && LunarSprays.valid(p));
  }

  /**
   * The position (x, y, z) and rotation Lunar sends for a hit at {@code hx, hy, hz} on {@code face}, or null for a
   * face that isn't on a whole-block plane. Pure, for tests.
   */
  static float[] placement(double hx, double hy, double hz, Direction face, float headYaw, boolean hardSnap, boolean softSnap,
      float extraRotation) {
    int ox = face.getOffsetX(), oy = face.getOffsetY(), oz = face.getOffsetZ();
    if (Math.floor(hx - Math.abs(ox) * .025) == Math.floor(hx) && Math.floor(hy - Math.abs(oy) * .025) == Math.floor(hy)
        && Math.floor(hz - Math.abs(oz) * .025) == Math.floor(hz)) return null;
    boolean negative = face.getAxisDirection() == Direction.AxisDirection.NEGATIVE;
    double[] pos = {
      hx + (negative ? ox : 0) + ox * .005f - (ox == 0 ? .5f : 0),
      hy + (negative ? oy : 0) + oy * .005f - (oy == 0 ? .5f : 0),
      hz + (negative ? oz : 0) + oz * .005f - (oz == 0 ? .5f : 0)};
    int[] offsets = {ox, oy, oz};
    for (int axis = 0; axis < 3; axis++) {
      if (offsets[axis] != 0) continue;
      if (hardSnap) pos[axis] = Math.floor(pos[axis] + .5);
      else if (softSnap) {
        double half = Math.round(pos[axis] / .5f) * .5f;
        if (Math.abs(pos[axis] - half) <= .1) pos[axis] = half;
      }
    }
    float rotation = 0;
    if (oy != 0) {
      rotation = oy < 0 ? -headYaw : headYaw;
      if (hardSnap) rotation = Math.round(rotation / 90) * 90f;
    }
    rotation += extraRotation;
    if (!hardSnap && softSnap) {
      float quarter = Math.round(rotation / 90) * 90f;
      if (Math.abs(rotation - quarter) <= .05f * 90) rotation = quarter;
    }
    return new float[] {(float) pos[0], (float) pos[1], (float) pos[2], rotation % 360f};
  }
}
