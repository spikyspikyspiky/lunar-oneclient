package lunarviewer;

import com.google.gson.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.model.entity.HumanoidModel;
import net.minecraft.entity.Entity;
import net.minecraft.entity.vehicle.BoatEntity;
import net.minecraft.util.*;
import net.minecraft.util.math.BlockPos;

/** Per-player, per-cosmetic variables survive frames, but never survive leaving the lobby. */
final class PlayerAnimationContext extends Molang.MapContext {
  private double lastDamage = -1000, lastSwing = -1000;
  private int previousHurt;
  private boolean swinging;
  /** This update's isShoulderFlipped. */
  private boolean flipped;
  private ClientPlayerEntity player;
  Companion companion;
  /** Lunar's native c.* variables, kept in this context's values. */
  private final CosmeticContext natives = new CosmeticContext(values);
  /** The first frame's age and the previous frame's ({@code e.d.a.b.a}'s Ma and Mb), in ticks. */
  private double firstAge = Double.MAX_VALUE, lastAge = Double.NaN, previousAge = Double.NaN;

  /**
   * Sets the queries for this moment. {@code gui} and {@code preview} are Lunar's render context flags
   * ({@code v.b.c.b}): only a cosmetic drawn alone (a small Locker tile) is in GUI; the Locker's mannequin and
   * loadout preview are on the preview model.
   */
  void update(ClientPlayerEntity p, HumanoidModel model, Equipped item, AnimatedCosmetic cosmetic, float partial, boolean gui, boolean preview) {
    player = p;
    // Lunar's temp variables live only in a frame's borrowed table.
    values.keySet().removeIf(k -> k.startsWith("temp."));
    // Lunar's life time counts from the cosmetic's first animated frame (e.d.b.b: age minus e.d.a.b.a's first age).
    double age = p.ticks + partial;
    if (age < firstAge) firstAge = age;
    if (age != lastAge) {
      previousAge = Math.min(age, lastAge);
      lastAge = age;
    }
    double time = (age - firstAge) / 20.0;
    set("q.life_time", time); set("q.tick", p.ticks); set("q.partial_ticks", partial);
    double vx = (p.x - p.prevX) * 20, vy = (p.y - p.prevY) * 20, vz = (p.z - p.prevZ) * 20;
    double speed = Math.sqrt(vx * vx + vz * vz), yaw = Math.toRadians(p.yaw);
    set("q.x_velocity", vx); set("q.y_velocity", vy); set("q.z_velocity", vz);
    // Lunar's isShoulderFlipped (e.d.g.d): a pet worn with Swap Arm on. Its queries (e.d.d.c.e) then negate the local x
    // velocity, the head and body yaw and every limb rotation.
    flipped = item.settings.flipArm() && Locker.isPet(item.id);
    set("q.local_x_velocity", (flipped ? -1 : 1) * (vx * Math.cos(yaw) + vz * Math.sin(yaw)));
    set("q.local_y_velocity", vy); set("q.local_z_velocity", vz * Math.cos(yaw) - vx * Math.sin(yaw));
    set("q.ground_speed", speed); set("q.absolute_speed", Math.sqrt(speed * speed + vy * vy));
    flag("q.is_moving", speed > .25); flag("q.is_flying", p.abilities.flying);
    flag("q.is_elytra_flying", false); flag("q.is_sprinting", p.isSprinting()); flag("q.is_running", p.isSprinting());
    flag("q.is_crouching", p.isSneaking()); flag("q.is_on_fire", p.isOnFire()); flag("q.is_riding_boat", p.vehicle instanceof BoatEntity);
    flag("q.is_on_ground", p.onGround); flag("q.is_swimming", false); flag("q.is_in_water", p.isInWater()); flag("q.is_blocking", p.isSwordBlocking());
    flag("q.head_slot_equipped", p.getArmor(3) != null); flag("q.body_slot_equipped", p.getArmor(2) != null);
    flag("q.legs_slot_equipped", p.getArmor(1) != null); flag("q.feet_slot_equipped", p.getArmor(0) != null);
    flag("q.is_slim_model", p.getModelType().equals("slim")); flag("q.is_radio_playing", Viewer.radio.contains(p.getUuid()));
    flag("q.is_raining", p.world.isRaining()); flag("q.is_in_gui", gui); flag("q.is_in_preview_model", preview);
    set("q.entity_y_rotation", p.yaw); set("q.entity_y_rotation_target", p.yaw);
    set("q.world_x_pos", p.x); set("q.world_y_pos", p.y); set("q.world_z_pos", p.z);
    set("q.owner_distance", 0); set("q.minecraft_version", 2);
    // Remote 1.8 entities expose hurt/swing transitions, not Lunar's private combat timestamps.
    if (p.damagedTimer > previousHurt) lastDamage = time;
    if (p.armSwinging && !swinging) lastSwing = time;
    previousHurt = p.damagedTimer; swinging = p.armSwinging;
    set("q.last_damaged", time - lastDamage); set("q.last_attacked_someone", time - lastSwing); set("q.last_attacked_by", time - lastDamage);
    Entity camera = Minecraft.getInstance().getCamera();
    if (camera != null) {
      set("q.camera_x", camera.x); set("q.camera_y", camera.y); set("q.camera_z", camera.z);
      set("q.camera_yaw", camera.yaw); set("q.camera_pitch", camera.pitch);
    }
    rotations(HEAD, model.head); rotations(BODY, model.body);
    rotations(LEFT_ARM, model.leftArm); rotations(RIGHT_ARM, model.rightArm);
    rotations(LEFT_LEG, model.leftLeg); rotations(RIGHT_LEG, model.rightLeg);
    set("q.distance_from_surface", distanceFromSurface(p)); flag("q.surface_blocked", surfaceBlocked(p));
    set("q.block_light", lightLevel(1, 0)); set("q.sky_light", lightLevel(0, 1)); set("q.combined_light", lightLevel(1, 1));
    // Lunar's body_x_rotation is the pitch while swimming, which 1.8 never is.
    set("q.body_x_rotation", 0);
    if (cosmetic.definition.has("cosmetic_options")) for (JsonElement element : cosmetic.definition.getAsJsonArray("cosmetic_options")) {
      JsonObject option = element.getAsJsonObject();
      String id = AnimatedCosmetic.text(option, "id", ""), query = AnimatedCosmetic.text(option, "molang_query", "option." + id.toLowerCase(Locale.ROOT));
      set(query, CosmeticOptions.molangValue(option, item.options.get(id)));
    }
    if (companion != null) companion.queries(this, partial);
    natives.frame(age, time, (previousAge - firstAge) / 20.0);
  }

  private void flag(String name, boolean value) { set(name, value ? 1 : 0); }
  /** A model part's rotation queries, {@code q.<part>_x_rotation} and so on, named once. */
  private record Part(String x, String y, String z, boolean head, boolean limb) {
    Part(String part) {
      this("q." + part + "_x_rotation", "q." + part + "_y_rotation", "q." + part + "_z_rotation", part.equals("head"),
          !part.equals("head") && !part.equals("body"));
    }
  }

  private static final Part HEAD = new Part("head"), BODY = new Part("body"), LEFT_ARM = new Part("left_arm"),
      RIGHT_ARM = new Part("right_arm"), LEFT_LEG = new Part("left_leg"), RIGHT_LEG = new Part("right_leg");

  private void rotations(Part part, ModelPart bone) {
    double sign = flipped ? -1 : 1;
    set(part.x, (part.limb ? sign : 1) * Math.toDegrees(bone.rotationX));
    // Lunar wraps the head's yaw to [-180, 180) (at.i), after the shoulder flip's negation.
    double y = sign * Math.toDegrees(bone.rotationY);
    set(part.y, part.head ? AnimatedCosmetic.wrapDegrees(y) : y);
    set(part.z, (part.limb ? sign : 1) * Math.toDegrees(bone.rotationZ));
  }

  private static boolean water(net.minecraft.world.World world, double x, int y, double z) {
    return world.getBlockState(new BlockPos(x, y, z)).getBlock().getMaterial() == net.minecraft.block.material.Material.WATER;
  }

  private static boolean air(net.minecraft.world.World world, double x, int y, double z) {
    return world.getBlockState(new BlockPos(x, y, z)).getBlock().getMaterial() == net.minecraft.block.material.Material.AIR;
  }

  /**
   * Lunar's {@code distance_from_surface} ({@code e.d.d.c.e.h}): with water in the block above the feet' block, the
   * height from the feet to the bottom of the first air block above, less one; otherwise 0.
   */
  static double distanceFromSurface(Entity p) {
    int y = (int) p.y + 1;
    if (!water(p.world, p.x, y, p.z)) return 0;
    while (y < 256) if (air(p.world, p.x, ++y, p.z)) return y - p.y - 1;
    return 0;
  }

  /**
   * Lunar's {@code surface_blocked} ({@code e.d.d.c.e.i}): from the block at the top of the head (rounded up), past
   * any water, whether the first other block isn't air; without water there, whether it's neither air nor water.
   */
  static boolean surfaceBlocked(Entity p) {
    int y = (int) Math.ceil(p.y + p.height);
    if (water(p.world, p.x, y, p.z)) {
      while (y < 256) if (!water(p.world, p.x, ++y, p.z)) return !air(p.world, p.x, y, p.z);
    }
    return !air(p.world, p.x, y, p.z) && !water(p.world, p.x, y, p.z);
  }

  /**
   * Lunar's light queries behind {@code lunar.get_light_level(block, sky)} ({@code e.d.d.c.e}, the 1.8 bridge in
   * {@code legacy c.e.f.e}): the
   * chunk's raw light one block above the player's block: block light, sky light, or (both) the brighter of the two
   * with no time-of-day darkening; 0 when neither is asked for, 15 without a world.
   */
  private double lightLevel(double block, double sky) {
    boolean b = block != 0, s = sky != 0;
    if (!b && !s) return 0;
    if (player == null || player.world == null) return 15;
    BlockPos pos = new BlockPos(player).up();
    net.minecraft.world.chunk.WorldChunk chunk = player.world.getChunk(pos);
    if (b && s) return chunk.getLight(pos, 0);
    return chunk.getLight(b ? net.minecraft.world.LightType.BLOCK : net.minecraft.world.LightType.SKY, pos);
  }

  /** Lunar registers {@code lunar.is_state_*} and {@code lunar.is_or_was_state_*} as variables (e.c.a.b). */
  @Override public double get(String name) {
    if (name.startsWith("lunar.is_or_was_state_"))
      return companion != null && companion.wasState(name.substring("lunar.is_or_was_state_".length())) ? 1 : 0;
    if (name.startsWith("lunar.is_state_"))
      return companion != null && companion.isState(name.substring("lunar.is_state_".length())) ? 1 : 0;
    return super.get(name);
  }

}
