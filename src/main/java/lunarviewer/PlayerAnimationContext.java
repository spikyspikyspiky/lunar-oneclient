package lunarviewer;

import com.google.gson.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.model.*;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityBoat;
import net.minecraft.util.*;

/** Per-player, per-cosmetic variables survive frames, but never survive leaving the lobby. */
final class PlayerAnimationContext extends Molang.MapContext {
  private double previousTime = -1;
  private double lastDamage = -1000, lastSwing = -1000;
  private int previousHurt;
  private boolean swinging;
  private final Map<String, SmoothQuery> smooth = new HashMap<>();
  private AbstractClientPlayer player;
  Companion companion;
  final Molang.Context evaluator;

  PlayerAnimationContext() { evaluator = Assets.programs.bind(this); }

  void update(AbstractClientPlayer p, ModelBiped model, Equipped item, AnimatedCosmetic cosmetic, float partial) {
    player = p;
    double time = (p.ticksExisted + partial) / 20.0;
    set("q.life_time", time); set("q.tick", p.ticksExisted); set("q.partial_ticks", partial);
    double vx = (p.posX - p.lastTickPosX) * 20, vy = (p.posY - p.lastTickPosY) * 20, vz = (p.posZ - p.lastTickPosZ) * 20;
    double speed = Math.sqrt(vx * vx + vz * vz), yaw = Math.toRadians(p.rotationYaw);
    set("q.x_velocity", vx); set("q.y_velocity", vy); set("q.z_velocity", vz);
    set("q.local_x_velocity", vx * Math.cos(yaw) + vz * Math.sin(yaw));
    set("q.local_y_velocity", vy); set("q.local_z_velocity", vz * Math.cos(yaw) - vx * Math.sin(yaw));
    set("q.ground_speed", speed); set("q.absolute_speed", Math.sqrt(speed * speed + vy * vy));
    flag("is_moving", speed > .25); flag("is_flying", p.capabilities.isFlying);
    flag("is_elytra_flying", false); flag("is_sprinting", p.isSprinting()); flag("is_running", p.isSprinting());
    flag("is_crouching", p.isSneaking()); flag("is_on_fire", p.isBurning()); flag("is_riding_boat", p.ridingEntity instanceof EntityBoat);
    flag("is_on_ground", p.onGround); flag("is_swimming", false); flag("is_in_water", p.isInWater()); flag("is_blocking", p.isBlocking());
    flag("head_slot_equipped", p.getCurrentArmor(3) != null); flag("body_slot_equipped", p.getCurrentArmor(2) != null);
    flag("legs_slot_equipped", p.getCurrentArmor(1) != null); flag("feet_slot_equipped", p.getCurrentArmor(0) != null);
    flag("is_slim_model", p.getSkinType().equals("slim")); flag("is_radio_playing", Viewer.radio.contains(p.getUniqueID()));
    flag("is_raining", p.worldObj.isRaining()); flag("is_in_gui", false); flag("is_in_preview_model", false);
    set("q.entity_y_rotation", p.rotationYaw); set("q.entity_y_rotation_target", p.rotationYaw);
    set("q.world_x_pos", p.posX); set("q.world_y_pos", p.posY); set("q.world_z_pos", p.posZ);
    set("q.owner_distance", 0); set("q.minecraft_version", 2);
    // Remote 1.8 entities expose hurt/swing transitions, not Lunar's private combat timestamps.
    if (p.hurtTime > previousHurt) lastDamage = time;
    if (p.isSwingInProgress && !swinging) lastSwing = time;
    previousHurt = p.hurtTime; swinging = p.isSwingInProgress;
    set("q.last_damaged", time - lastDamage); set("q.last_attacked_someone", time - lastSwing); set("q.last_attacked_by", time - lastDamage);
    Entity camera = Minecraft.getMinecraft().getRenderViewEntity();
    if (camera != null) {
      set("q.camera_x", camera.posX); set("q.camera_y", camera.posY); set("q.camera_z", camera.posZ);
      set("q.camera_yaw", camera.rotationYaw); set("q.camera_pitch", camera.rotationPitch);
    }
    rotations("head", model.bipedHead); rotations("body", model.bipedBody);
    rotations("left_arm", model.bipedLeftArm); rotations("right_arm", model.bipedRightArm);
    rotations("left_leg", model.bipedLeftLeg); rotations("right_leg", model.bipedRightLeg);
    int depth = 0;
    BlockPos position = new BlockPos(p);
    while (depth < 32 && p.worldObj.getBlockState(position.up(depth)).getBlock().getMaterial().isLiquid()) depth++;
    set("q.distance_from_surface", depth); flag("surface_blocked", depth > 0 && p.worldObj.getBlockState(position.up(depth)).getBlock().isFullCube());
    if (cosmetic.definition.has("cosmetic_options")) for (JsonElement element : cosmetic.definition.getAsJsonArray("cosmetic_options")) {
      JsonObject option = element.getAsJsonObject();
      String id = AnimatedCosmetic.text(option, "id", ""), query = AnimatedCosmetic.text(option, "molang_query", "option." + id.toLowerCase(Locale.ROOT));
      Object value = item.options.get(id);
      if (value == null) value = item.options.get(query);
      double number = value instanceof Number ? ((Number) value).doubleValue() : value instanceof Boolean ? ((Boolean) value ? 1 : 0)
          : option.has("default") && option.get("default").isJsonPrimitive() ? numeric(option.get("default")) : 0;
      if (option.has("min")) number = Math.max(option.get("min").getAsDouble(), number);
      if (option.has("max")) number = Math.min(option.get("max").getAsDouble(), number);
      set(query, number);
    }
    if (companion != null) companion.queries(this, partial);
    // Render passes can repeat at the same timestamp (glow, skin overlays). Advance once.
    if (time != previousTime) { Assets.programs.constants.evaluate(evaluator); previousTime = time; }
  }

  private static double numeric(JsonElement value) {
    try { return value.getAsJsonPrimitive().isBoolean() ? (value.getAsBoolean() ? 1 : 0) : value.getAsDouble(); }
    catch (NumberFormatException ignored) { return 0; }
  }
  private void flag(String name, boolean value) { set("q." + name, value ? 1 : 0); }
  private void rotations(String part, ModelRenderer bone) {
    set("q." + part + "_x_rotation", Math.toDegrees(bone.rotateAngleX));
    set("q." + part + "_y_rotation", Math.toDegrees(bone.rotateAngleY));
    set("q." + part + "_z_rotation", Math.toDegrees(bone.rotateAngleZ));
  }
  @Override public double call(String name, double[] args) {
    if (companion != null && name.startsWith("lunar.is_or_was_state_"))
      return companion.wasState(name.substring("lunar.is_or_was_state_".length())) ? 1 : 0;
    int marker = name.indexOf("_smooth");
    if (name.startsWith("query.") && marker > 0 && args.length > 0) {
      String variable = name.substring(0, marker);
      double value = get(variable); boolean target = Double.isFinite(value) && value != 0;
      String easing = marker + 7 == name.length() ? "linear" : name.substring(marker + 8);
      SmoothQuery query = smooth.computeIfAbsent(name, ignored -> new SmoothQuery(target));
      return query.sample(target, get("query.life_time"), args[0], easing, args.length > 1 ? args[1] : Double.NaN);
    }
    if (name.equals("lunar.is_biome_cold")) return player.worldObj.getBiomeGenForCoords(new BlockPos(player)).getFloatTemperature(new BlockPos(player)) < .15 ? 1 : 0;
    if (name.equals("lunar.is_biome_hot")) return player.worldObj.getBiomeGenForCoords(new BlockPos(player)).getFloatTemperature(new BlockPos(player)) > 1 ? 1 : 0;
    return super.call(name, args);
  }
}
