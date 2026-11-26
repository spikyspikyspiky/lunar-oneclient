package lunarviewer;

import com.google.gson.*;
import java.util.*;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.entity.Entity;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.pathfinding.*;
import net.minecraft.util.*;
import net.minecraft.world.World;
import net.minecraft.world.pathfinder.WalkNodeProcessor;

/** Client-only companion motion. This entity is never inserted into the world or sent to a server. */
final class Companion extends Entity {
  private final List<State> states = new ArrayList<>();
  private final Molang.Expression speed, yawSpeed;
  private final boolean physics, canFloat, canJump;
  private final double friction;
  private final PathFinder finder;
  private final Random random = new Random();
  private final Map<String, Molang.Expression> expressions = new HashMap<>();
  private AbstractClientPlayer owner;
  private State state;
  private String previousState = "";
  private PathEntity path;
  private Vec3 target;
  private int lastTick = -1, pathTick;
  private final Map<String, Integer> available = new HashMap<>();

  private static final class State {
    final String name;
    final Molang.Expression condition;
    final JsonArray tasks;
    final JsonElement animation;
    final int cooldown;
    State(JsonObject value) {
      name = value.get("id").getAsString(); condition = Molang.compile(value.get("condition").getAsString());
      tasks = value.has("tasks") ? value.getAsJsonArray("tasks") : new JsonArray();
      animation = value.get("animation"); cooldown = value.has("cooldown") ? value.get("cooldown").getAsInt() : 0;
    }
  }
  Companion(AbstractClientPlayer owner, JsonObject definition) {
    super(owner.worldObj); this.owner = owner;
    JsonObject a = definition.getAsJsonObject("attributes");
    setSize((float) number(a, "hitbox_width", .8), (float) number(a, "hitbox_height", .8));
    stepHeight = (float) number(a, "step_height", .6);
    friction = number(a, "friction", .875); physics = bool(a, "has_physics", true);
    canFloat = bool(a, "can_float", true); canJump = bool(a, "can_jump", true);
    speed = Molang.compile(AnimatedCosmetic.text(a, "speed", ".1"));
    yawSpeed = Molang.compile(AnimatedCosmetic.text(a, "yaw_speed", "4"));
    WalkNodeProcessor nodes = new WalkNodeProcessor(); nodes.setCanSwim(canFloat); nodes.setEnterDoors(true);
    finder = new PathFinder(nodes);
    for (JsonElement entry : definition.getAsJsonArray("states")) states.add(new State(entry.getAsJsonObject()));
    teleport(3); previousState = "";
  }
  protected void entityInit() { }
  protected void readEntityFromNBT(NBTTagCompound data) { }
  protected void writeEntityToNBT(NBTTagCompound data) { }
  public boolean isInRangeToRenderDist(double distance) { return distance < 4096; }

  void tick(AbstractClientPlayer owner, Molang.Context context) {
    this.owner = owner;
    if (lastTick == Viewer.ticks) return;
    lastTick = Viewer.ticks; ticksExisted++;
    prevPosX = lastTickPosX = posX; prevPosY = lastTickPosY = posY; prevPosZ = lastTickPosZ = posZ; prevRotationYaw = rotationYaw;
    if (worldObj != owner.worldObj || getDistanceSqToEntity(owner) > 1600 || posY < -64) { worldObj = owner.worldObj; teleport(6); }
    State selected = null;
    for (State candidate : states) if (Viewer.ticks >= available.getOrDefault(candidate.name, 0) && candidate.condition.evaluate(context) != 0) { selected = candidate; break; }
    if (selected != state) {
      if (state != null) { previousState = state.name; available.put(state.name, Viewer.ticks + state.cooldown); }
      state = selected; path = null; target = null;
      if (state != null) for (JsonElement element : state.tasks) {
        JsonObject task = element.getAsJsonObject(); String type = task.get("type").getAsString();
        if (type.equals("teleport_to_owner")) teleport((int) number(task, "radius", 6));
        if (type.equals("random_wander")) target = randomTarget((int) number(task, "radius", 4));
      }
    }
    boolean look = false;
    if (state != null) for (JsonElement element : state.tasks) {
      JsonObject task = element.getAsJsonObject();
      switch (task.get("type").getAsString()) {
        case "look_at_target": look = true; break;
        case "move_to_owner":
          if (!task.has("should_continue") || expression(task.get("should_continue").getAsString()).evaluate(context) != 0)
            target = new Vec3(owner.posX, owner.posY, owner.posZ);
          else target = null;
          break;
        case "random_wander":
          if (target == null || distance(target) < .6) target = randomTarget((int) number(task, "radius", 4));
          break;
        default: break;
      }
    }
    if (target != null && distance(target) > .8) {
      if (path == null || path.isFinished() || Viewer.ticks - pathTick >= 20) {
        path = finder.createEntityPathTo(worldObj, this, new BlockPos(target), 32); pathTick = Viewer.ticks;
      }
      if (path != null && !path.isFinished()) {
        Vec3 next = path.getPosition(this);
        if (distance(next) < .4) { path.incrementPathIndex(); if (!path.isFinished()) next = path.getPosition(this); }
        double dx = next.xCoord - posX, dz = next.zCoord - posZ, length = Math.sqrt(dx * dx + dz * dz);
        double movement = Math.max(0, Math.min(.5, speed.evaluate(context)));
        if (length > .01) { motionX = dx / length * movement; motionZ = dz / length * movement; }
        if (canJump && onGround && next.yCoord > posY + stepHeight) motionY = .42;
      }
    } else { motionX *= friction; motionZ *= friction; path = null; }
    if (look && target != null) {
      float desired = (float) Math.toDegrees(Math.atan2(target.zCoord - posZ, target.xCoord - posX)) - 90;
      context.set("query.entity_y_rotation_target", desired);
      float change = MathHelper.wrapAngleTo180_float(desired - rotationYaw);
      float limit = (float) Math.max(0, yawSpeed.evaluate(context));
      rotationYaw += MathHelper.clamp_float(change, -limit, limit);
    }
    handleWaterMovement();
    if (physics) {
      motionY = isInWater() && canFloat ? .04 : (motionY - .08) * .98;
      moveEntity(motionX, motionY, motionZ);
    } else setPosition(posX + motionX, posY + motionY, posZ + motionZ);
  }

  void queries(PlayerAnimationContext context, float partial) {
    double vx = (posX - prevPosX) * 20, vy = (posY - prevPosY) * 20, vz = (posZ - prevPosZ) * 20, yaw = Math.toRadians(rotationYaw);
    context.set("q.owner_distance", getDistanceToEntity(owner));
    context.set("q.x_velocity", vx); context.set("q.y_velocity", vy); context.set("q.z_velocity", vz);
    context.set("q.local_x_velocity", vx * Math.cos(yaw) + vz * Math.sin(yaw)); context.set("q.local_y_velocity", vy); context.set("q.local_z_velocity", vz * Math.cos(yaw) - vx * Math.sin(yaw));
    context.set("q.ground_speed", Math.sqrt(vx * vx + vz * vz)); context.set("q.entity_y_rotation", rotationYaw);
    context.set("q.is_in_water", isInWater() ? 1 : 0); context.set("q.is_on_ground", onGround ? 1 : 0);
    context.set("q.world_x_pos", posX); context.set("q.world_y_pos", posY); context.set("q.world_z_pos", posZ);
  }
  boolean wasState(String name) { return state != null && state.name.equals(name) || previousState.equals(name); }
  String animation(Molang.Context context) {
    if (state == null || state.animation == null) return null;
    if (state.animation.isJsonPrimitive()) return state.animation.getAsString();
    for (Map.Entry<String, JsonElement> entry : state.animation.getAsJsonObject().entrySet())
      if (expression(entry.getValue().getAsString()).evaluate(context) != 0) return entry.getKey();
    return null;
  }
  private Molang.Expression expression(String value) { return expressions.computeIfAbsent(value, Molang::compile); }
  private double distance(Vec3 p) { return Math.sqrt(getDistanceSq(p.xCoord, p.yCoord, p.zCoord)); }
  private Vec3 randomTarget(int radius) {
    for (int attempt = 0; attempt < 10; attempt++) {
      BlockPos p = new BlockPos(owner.posX + random.nextInt(radius * 2 + 1) - radius, owner.posY, owner.posZ + random.nextInt(radius * 2 + 1) - radius);
      for (int y = 3; y >= -3; y--) {
        BlockPos candidate = p.up(y);
        if (worldObj.getBlockState(candidate.down()).getBlock().isFullCube() && worldObj.isAirBlock(candidate) && worldObj.isAirBlock(candidate.up()))
          return new Vec3(candidate.getX() + .5, candidate.getY(), candidate.getZ() + .5);
      }
    }
    return new Vec3(owner.posX, owner.posY, owner.posZ);
  }
  private void teleport(int radius) {
    Vec3 p = randomTarget(Math.max(1, radius)); setPosition(p.xCoord, p.yCoord, p.zCoord);
    prevPosX = posX; prevPosY = posY; prevPosZ = posZ; motionX = motionY = motionZ = 0; path = null;
  }
  private static double number(JsonObject j, String key, double fallback) { return j.has(key) ? j.get(key).getAsDouble() : fallback; }
  private static boolean bool(JsonObject j, String key, boolean fallback) { return j.has(key) ? j.get(key).getAsBoolean() : fallback; }
}
