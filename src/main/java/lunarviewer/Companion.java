package lunarviewer;

import com.google.gson.*;
import java.util.*;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.entity.ai.pathing.PathFinder;
import net.minecraft.entity.ai.pathing.WalkNodeEvaluator;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.*;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/** Client-only companion motion. This entity is never inserted into the world or sent to a server. */
final class Companion extends Entity {
  private final List<State> states = new ArrayList<>();
  private final Molang.Expression speed, yawSpeed;
  private final boolean physics, canFloat, canJump;
  private final double friction;
  private final PathFinder finder;
  private final Random random = new Random();
  private final Map<String, Molang.Expression> expressions = new HashMap<>();
  private ClientPlayerEntity owner;
  private State state;
  private String previousState = "";
  private Path path;
  private Vec3d target;
  // move_to_owner: stop within this many blocks of the target, and where the owner stood when the path started.
  private double reach = .8;
  private BlockPos ownerAt;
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
  Companion(ClientPlayerEntity owner, JsonObject definition) {
    super(owner.world); this.owner = owner;
    JsonObject a = definition.getAsJsonObject("attributes");
    setSize((float) number(a, "hitbox_width", .8), (float) number(a, "hitbox_height", .8));
    stepHeight = (float) number(a, "step_height", .6);
    friction = number(a, "friction", .875); physics = bool(a, "has_physics", true);
    canFloat = bool(a, "can_float", true); canJump = bool(a, "can_jump", true);
    speed = Molang.compile(AnimatedCosmetic.text(a, "speed", ".1"));
    yawSpeed = Molang.compile(AnimatedCosmetic.text(a, "yaw_speed", "4"));
    WalkNodeEvaluator nodes = new WalkNodeEvaluator(); nodes.setCanFloat(canFloat); nodes.setCanPassThroughDoors(true);
    finder = new PathFinder(nodes);
    for (JsonElement entry : definition.getAsJsonArray("states")) states.add(new State(entry.getAsJsonObject()));
    teleport(3); previousState = "";
  }
  protected void registerSyncedData() { }
  protected void readCustomNbt(NbtCompound data) { }
  protected void writeCustomNbt(NbtCompound data) { }
  public boolean shouldRender(double distance) { return distance < 4096; }

  void tick(ClientPlayerEntity owner, Molang.Context context) {
    this.owner = owner;
    if (lastTick == Viewer.ticks) return;
    lastTick = Viewer.ticks; ticks++;
    lastX = prevX = x; lastY = prevY = y; lastZ = prevZ = z; lastYaw = yaw;
    if (world != owner.world || squaredDistanceTo(owner) > 1600 || y < -64) { world = owner.world; teleport(6); }
    State selected = null;
    for (State candidate : states) if (Viewer.ticks >= available.getOrDefault(candidate.name, 0) && candidate.condition.evaluate(context) != 0) { selected = candidate; break; }
    if (selected != state) {
      if (state != null) { previousState = state.name; available.put(state.name, Viewer.ticks + state.cooldown); }
      state = selected; path = null; target = null; reach = .8; ownerAt = null;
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
        case "move_to_owner": {
          // Lunar's MoveToOwnerTask: walk to within `distance` (default 4) of the owner, and only set off again
          // once the owner has moved max(2, distance) blocks from where they stood when the walk started.
          int distance = (int) number(task, "distance", 4), restart = Math.max(2, distance);
          reach = distance;
          BlockPos at = new BlockPos(owner);
          if (ownerAt == null || ownerAt.squaredDistanceTo(at) >= restart * restart) {
            if (!task.has("should_continue") || expression(task.get("should_continue").getAsString()).evaluate(context) != 0) {
              target = new Vec3d(owner.x, owner.y, owner.z); ownerAt = at;
            } else target = null;
          }
          break;
        }
        case "random_wander":
          if (target == null || distance(target) < .6) target = randomTarget((int) number(task, "radius", 4));
          break;
        default: break;
      }
    }
    if (target != null && distance(target) > reach) {
      if (path == null || path.isDone() || Viewer.ticks - pathTick >= 20) {
        path = finder.findPath(world, this, new BlockPos(target), 32); pathTick = Viewer.ticks;
      }
      if (path != null && !path.isDone()) {
        Vec3d next = path.getCurrentPos(this);
        if (distance(next) < .4) { path.advance(); if (!path.isDone()) next = path.getCurrentPos(this); }
        double dx = next.x - x, dz = next.z - z, length = Math.sqrt(dx * dx + dz * dz);
        double movement = Math.max(0, Math.min(.5, speed.evaluate(context)));
        if (length > .01) { velocityX = dx / length * movement; velocityZ = dz / length * movement; }
        if (canJump && onGround && next.y > y + stepHeight) velocityY = .42;
      }
    } else { velocityX *= friction; velocityZ *= friction; path = null; }
    if (look && target != null) {
      float desired = (float) Math.toDegrees(Math.atan2(target.z - z, target.x - x)) - 90;
      context.set("query.entity_y_rotation_target", desired);
      float change = MathHelper.wrapDegrees(desired - yaw);
      float limit = (float) Math.max(0, yawSpeed.evaluate(context));
      yaw += MathHelper.clamp(change, -limit, limit);
    }
    checkWaterCollisions();
    if (physics) {
      velocityY = isInWater() && canFloat ? .04 : (velocityY - .08) * .98;
      move(velocityX, velocityY, velocityZ);
    } else setPosition(x + velocityX, y + velocityY, z + velocityZ);
  }

  void queries(PlayerAnimationContext context, float partial) {
    double vx = (x - lastX) * 20, vy = (y - lastY) * 20, vz = (z - lastZ) * 20, yaw = Math.toRadians(this.yaw);
    context.set("q.owner_distance", distanceTo(owner));
    context.set("q.x_velocity", vx); context.set("q.y_velocity", vy); context.set("q.z_velocity", vz);
    context.set("q.local_x_velocity", vx * Math.cos(yaw) + vz * Math.sin(yaw)); context.set("q.local_y_velocity", vy); context.set("q.local_z_velocity", vz * Math.cos(yaw) - vx * Math.sin(yaw));
    context.set("q.ground_speed", Math.sqrt(vx * vx + vz * vz)); context.set("q.entity_y_rotation", this.yaw);
    context.set("q.is_in_water", isInWater() ? 1 : 0); context.set("q.is_on_ground", onGround ? 1 : 0);
    context.set("q.world_x_pos", x); context.set("q.world_y_pos", y); context.set("q.world_z_pos", z);
  }
  boolean isState(String name) { return state != null && state.name.equals(name); }
  boolean wasState(String name) { return state != null && state.name.equals(name) || previousState.equals(name); }
  String animation(Molang.Context context) {
    if (state == null || state.animation == null) return null;
    if (state.animation.isJsonPrimitive()) return state.animation.getAsString();
    for (Map.Entry<String, JsonElement> entry : state.animation.getAsJsonObject().entrySet())
      if (expression(entry.getValue().getAsString()).evaluate(context) != 0) return entry.getKey();
    return null;
  }
  private Molang.Expression expression(String value) { return expressions.computeIfAbsent(value, Molang::compile); }
  private double distance(Vec3d p) { return Math.sqrt(squaredDistanceTo(p.x, p.y, p.z)); }
  private Vec3d randomTarget(int radius) {
    for (int attempt = 0; attempt < 10; attempt++) {
      BlockPos p = new BlockPos(owner.x + random.nextInt(radius * 2 + 1) - radius, owner.y, owner.z + random.nextInt(radius * 2 + 1) - radius);
      for (int y = 3; y >= -3; y--) {
        BlockPos candidate = p.up(y);
        if (world.getBlockState(candidate.down()).getBlock().isCube() && world.isAir(candidate) && world.isAir(candidate.up()))
          return new Vec3d(candidate.getX() + .5, candidate.getY(), candidate.getZ() + .5);
      }
    }
    return new Vec3d(owner.x, owner.y, owner.z);
  }
  private void teleport(int radius) {
    Vec3d p = randomTarget(Math.max(1, radius)); setPosition(p.x, p.y, p.z);
    lastX = x; lastY = y; lastZ = z; velocityX = velocityY = velocityZ = 0; path = null;
  }
  private static double number(JsonObject j, String key, double fallback) { return j.has(key) ? j.get(key).getAsDouble() : fallback; }
  private static boolean bool(JsonObject j, String key, boolean fallback) { return j.has(key) ? j.get(key).getAsBoolean() : fallback; }
}
