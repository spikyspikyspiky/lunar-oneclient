package lunarviewer;

import java.util.*;

/**
 * Lunar's native context variables ({@code e.d.d.c.b}): the {@code c.*} values its cosmetic animations read, computed
 * in Java once per frame from the queries and the cosmetic's persistent values (Lunar never reads the
 * {@code constants.molang} asset). Smoothing is frame-rate independent: a factor {@code f} per tick becomes
 * {@code 1 - (1 - f)^(ticks since the last frame)}.
 *
 * <p>Lunar's {@code c.pi} is an alias of a variable nothing sets, so it reads 0; {@code c.tmul} and {@code c.ftmul} are
 * the constants 80 and 256.
 *
 * <p>{@link #frame} runs at the start of each frame, after the queries are set, on the cosmetic's store (names in
 * canonical form). An expression may overwrite any of these; the next frame starts from what it wrote, as in Lunar.
 */
final class CosmeticContext {
  private final Map<String, Double> store;
  /** The frame (age in ticks) each variable was last computed at ({@code e.d.g.c.aho}). */
  private final Map<String, Double> computed = new HashMap<>();
  private double age, delta, lifeTime, previousLifeTime;

  CosmeticContext(Map<String, Double> store) {
    this.store = store;
  }

  /** The variables this computes, by canonical name. */
  static final List<String> NAMES = List.of("abs_groundspeed", "actual_local_velocity", "actual_velocity", "afk_timer",
      "delta", "distance_from_surface_smoothed", "distance_moved", "entity_age", "entity_y_rotation_smoothed",
      "entity_y_rotation_smoothed_diff", "entity_y_rotation_smoothed_diff_smoothed", "eye_look_x_position_offset",
      "eye_look_y_position_offset", "ftmul", "ground_speed_smoothed", "head_x_rotation_diff", "head_y_rotation_diff",
      "highspeed", "in_special_env", "is_crouching_smoothed", "is_deep_underwater_smoothed", "is_flying_smoothed",
      "is_moving", "is_moving_backwards", "is_moving_backwards_smoothed", "is_moving_smoothed", "is_running_smoothed",
      "is_submerged_smoothed", "is_swimming_smoothed", "is_walking_smoothed", "last_active_age", "last_age_holder",
      "last_frame", "last_head_x_rotation", "last_head_y_rotation", "last_tick", "last_tick_step_tick", "leg_ampl",
      "local_x_velocity_smoothed", "local_x_velocity_smoothed4", "local_y_velocity_smoothed", "local_y_velocity_smoothed4",
      "local_z_velocity_smoothed", "local_z_velocity_smoothed4", "lvs_x", "lvs_y", "lvs_z", "movement_speed_smoothed",
      "normalized_ground_speed", "nutcracker_anim_speed", "second_delta", "smooth1", "smooth1_target", "tick_delta",
      "tick_random", "tick_random_int", "tick_step0", "tick_step1", "tick_step2", "tick_step3", "tick_step4",
      "tick_step5", "tick_step6", "tick_step7", "tick_step8", "tick_step9", "tick_step10", "tick_step_tick",
      "tick_step_value", "timer1", "timer2", "tmul", "toggle1", "toggle2", "toggle3", "toggle4", "x_velocity_smoothed",
      "y_velocity_smoothed", "z_velocity_smoothed");

  private double raw(String name) {
    Double v = store.get(name);
    return v == null ? Double.NaN : v;
  }

  private double put(String name, double v) {
    store.put(name, v);
    return v;
  }

  /** Lunar's once-per-frame check ({@code c.b(n, a)}): true the first time a variable is asked for this frame. */
  private boolean fresh(String name) {
    Double at = computed.get(name);
    if (at != null && at == age) return false;
    computed.put(name, age);
    return true;
  }

  /** {@code query.} + a short name, built once per name (this runs for every variable of every cosmetic each tick). */
  private static final Map<String, String> QUERY = new java.util.concurrent.ConcurrentHashMap<>();

  private double query(String name) {
    double v = raw(QUERY.computeIfAbsent(name, n -> "query." + n));
    return Double.isNaN(v) ? 0 : v;
  }

  private static double coalesce(double v, double fallback) {
    return Double.isNaN(v) ? fallback : v;
  }

  /** {@code 1 - (1 - f)^(delta * 20)}: a per-tick factor over this frame. */
  private double factor(double f) {
    return 1 - Math.pow(1 - f, delta * 20);
  }

  private double smooth(String name, double target, double f) {
    if (!fresh(name)) return raw(name);
    return put(name, MolangFunctions.lerp(coalesce(raw(name), target), target, factor(f)));
  }

  private double smooth(String name, boolean target, double f) {
    if (!fresh(name)) return raw(name);
    return put(name, MolangFunctions.lerp(coalesce(raw(name), 0), target ? 1 : 0, factor(f)));
  }

  private double stored(String name) {
    double v = raw(name);
    return Double.isNaN(v) ? put(name, 0) : v;
  }

  /**
   * Computes every variable for a frame at {@code age} ticks, {@code lifeTime} seconds since the cosmetic first
   * animated and {@code previousLifeTime} at its previous frame (NaN on its first).
   */
  void frame(double age, double lifeTime, double previousLifeTime) {
    this.age = age;
    this.lifeTime = lifeTime;
    this.previousLifeTime = previousLifeTime;
    delta = Math.abs(lifeTime - coalesce(previousLifeTime, 0));
    for (int i = 0; i < KEYS.length; i++) value(KEYS[i], NAMES.get(i));
  }

  /** {@link #NAMES} as their {@code context.} variables, built once (this runs per variable per tick per cosmetic). */
  private static final String[] KEYS = NAMES.stream().map(n -> "context." + n).toArray(String[]::new);

  /** Computes the variable {@code name} ({@code context.} + {@code shortName}). */
  private double value(String name, String shortName) {
    return switch (shortName) {
      case "tmul" -> put(name, 80);
      case "ftmul" -> put(name, 256);
      case "abs_groundspeed" -> absGroundSpeed();
      case "actual_local_velocity" -> put(name, Math.sqrt(Math.pow(query("local_x_velocity"), 2) + Math.pow(query("local_y_velocity"), 2) + Math.pow(query("local_z_velocity"), 2)));
      case "actual_velocity" -> put(name, Math.sqrt(Math.pow(query("x_velocity"), 2) + Math.pow(query("y_velocity"), 2) + Math.pow(query("z_velocity"), 2)));
      case "afk_timer" -> afkTimer();
      case "delta" -> put(name, delta);
      case "distance_from_surface_smoothed" -> smooth(name, query("distance_from_surface"), .25);
      case "distance_moved" -> distanceMoved();
      case "entity_age" -> put(name, age);
      case "entity_y_rotation_smoothed" -> yawSmoothed();
      case "entity_y_rotation_smoothed_diff" -> yawDiff();
      case "entity_y_rotation_smoothed_diff_smoothed" -> smooth(name, yawDiff(), .05);
      case "eye_look_x_position_offset" -> eye(name, headYDiff());
      case "eye_look_y_position_offset" -> eye(name, headXDiff());
      case "ground_speed_smoothed" -> groundSpeed();
      case "head_x_rotation_diff" -> headXDiff();
      case "head_y_rotation_diff" -> headYDiff();
      case "highspeed" -> put(name, groundSpeed() > 8 ? 1 : 0);
      case "in_special_env" -> put(name, query("is_flying") != 0 || query("is_swimming") != 0 || query("is_in_water") != 0 ? 1 : 0);
      case "is_crouching_smoothed" -> crouching();
      case "is_deep_underwater_smoothed" -> smooth(name, query("distance_from_surface") > 2, .08);
      case "is_flying_smoothed" -> smooth(name, query("is_flying") != 0, .1);
      case "is_moving" -> put(name, query("ground_speed") > .25 ? 1 : 0);
      case "is_moving_backwards" -> put(name, query("local_z_velocity") < -1 ? 1 : 0);
      case "is_moving_backwards_smoothed" -> smooth(name, query("local_z_velocity") < -1, .08);
      case "is_moving_smoothed" -> smooth(name, query("ground_speed") >= .25, .1);
      case "is_running_smoothed" -> smooth(name, query("is_running") != 0, .1);
      case "is_submerged_smoothed" -> smooth(name, query("distance_from_surface") > 1, .08);
      case "is_swimming_smoothed" -> smooth(name, query("is_swimming") != 0, .1);
      case "is_walking_smoothed" -> smooth(name, query("ground_speed") >= 2.85, .1);
      case "last_active_age" -> { afkTimer(); yield raw(name); }
      case "last_age_holder" -> { distanceMoved(); yield raw(name); }
      case "last_frame" -> put(name, coalesce(previousLifeTime, 0));
      case "last_head_x_rotation" -> { headXDiff(); yield raw(name); }
      case "last_head_y_rotation" -> { headYDiff(); yield raw(name); }
      case "last_tick" -> { tick(); yield raw(name); }
      case "last_tick_step_tick" -> { tickSteps(); yield raw(name); }
      case "leg_ampl" -> put(name, Math.min(absGroundSpeed(), 4) * 15);
      case "local_x_velocity_smoothed" -> lvs("x");
      case "local_y_velocity_smoothed" -> lvs("y");
      case "local_z_velocity_smoothed" -> lvs("z");
      case "local_x_velocity_smoothed4" -> smooth(name, query("local_x_velocity"), .125);
      case "local_y_velocity_smoothed4" -> smooth(name, query("local_y_velocity"), .125);
      case "local_z_velocity_smoothed4" -> smooth(name, query("local_z_velocity"), .125);
      case "lvs_x" -> put(name, lvs("x"));
      case "lvs_y" -> put(name, lvs("y"));
      case "lvs_z" -> put(name, lvs("z"));
      case "movement_speed_smoothed" -> put(name, Math.sqrt(Math.pow(lvs("x"), 2) + Math.pow(lvs("y"), 2) + Math.pow(lvs("z"), 2)));
      case "normalized_ground_speed" -> put(name, Math.min(Math.max(groundSpeed(), 0), 6) / 6);
      case "nutcracker_anim_speed" -> put(name, groundSpeed() < .25 ? 384 : 90);
      case "second_delta" -> put(name, lifeTime % 1);
      case "smooth1", "smooth1_target", "toggle1", "toggle2", "toggle3", "toggle4", "tick_step_value" -> stored(name);
      case "tick_delta" -> put(name, age - Math.floor(age));
      case "tick_random", "tick_random_int" -> { tick(); yield stored(name); }
      case "tick_step_tick" -> { tickSteps(); yield raw(name); }
      case "timer1", "timer2" -> timer(name);
      case "x_velocity_smoothed" -> smooth(name, query("x_velocity"), .125);
      case "y_velocity_smoothed" -> smooth(name, query("y_velocity"), .125);
      case "z_velocity_smoothed" -> smooth(name, query("z_velocity"), .125);
      default -> {
        if (name.startsWith("context.tick_step")) {
          tickSteps();
          yield stored(name);
        }
        throw new IllegalArgumentException(name);
      }
    };
  }

  private double absGroundSpeed() {
    if (!fresh("context.abs_groundspeed")) return raw("context.abs_groundspeed");
    return put("context.abs_groundspeed", Math.abs(query("local_z_velocity")));
  }

  private double afkTimer() {
    String name = "context.afk_timer";
    if (!fresh(name)) return raw(name);
    double last = raw("context.last_active_age");
    boolean active = query("ground_speed") != 0 || query("y_velocity") != 0;
    if (active || Double.isNaN(last) || age < last) {
      put("context.last_active_age", age);
      return put(name, 0);
    }
    return put(name, (age - last) / 20);
  }

  private double distanceMoved() {
    String name = "context.distance_moved";
    if (!fresh(name)) return raw(name);
    double last = raw("context.last_age_holder"), moved = coalesce(raw(name), 0);
    put("context.last_age_holder", age);
    if (Double.isNaN(last) || age < last) return put(name, moved);
    return put(name, moved + Math.abs(query("ground_speed")) * (age - last) / 20);
  }

  private double yawSmoothed() {
    return smooth("context.entity_y_rotation_smoothed", query("entity_y_rotation"), .05);
  }

  private double yawDiff() {
    String name = "context.entity_y_rotation_smoothed_diff";
    if (!fresh(name)) return raw(name);
    return put(name, yawSmoothed() - query("entity_y_rotation"));
  }

  private double eye(String name, double diff) {
    if (!fresh(name)) return raw(name);
    double ticks = delta * 20;
    return put(name, (coalesce(raw(name), 0) + diff * ticks / 45) * Math.pow(.85, ticks));
  }

  private double groundSpeed() {
    return smooth("context.ground_speed_smoothed", query("ground_speed"), .5);
  }

  private double perTick(double change) {
    double ticks = delta * 20;
    return ticks > 0 ? change / ticks : 0;
  }

  private double headXDiff() {
    String name = "context.head_x_rotation_diff";
    if (!fresh(name)) return raw(name);
    double now = query("head_x_rotation"), change = coalesce(raw("context.last_head_x_rotation"), 0) - now;
    put("context.last_head_x_rotation", now);
    return put(name, perTick(change));
  }

  private double headYDiff() {
    String name = "context.head_y_rotation_diff";
    if (!fresh(name)) return raw(name);
    double now = query("head_y_rotation"), change = coalesce(raw("context.last_head_y_rotation"), 0) - now;
    put("context.last_head_y_rotation", now);
    return put(name, perTick(change));
  }

  private double crouching() {
    String name = "context.is_crouching_smoothed";
    if (!fresh(name)) return raw(name);
    double crouch = query("is_crouching");
    double v = MolangFunctions.lerp(coalesce(raw(name), crouch), crouch, factor(.05));
    return put(name, MolangFunctions.lerp(v, crouch != 0 ? 1 : 0, factor(.1)));
  }

  private static final String[] LVS = {"context.local_x_velocity_smoothed", "context.local_y_velocity_smoothed",
      "context.local_z_velocity_smoothed"}, LOCAL_VELOCITY = {"local_x_velocity", "local_y_velocity", "local_z_velocity"};

  /** {@code axis}: "x", "y" or "z". */
  private double lvs(String axis) {
    int i = axis.charAt(0) - 'x';
    return smooth(LVS[i], query(LOCAL_VELOCITY[i]), .25);
  }

  /** {@code q()}: a new random draw for each new whole tick. */
  private void tick() {
    double tick = Math.floor(age);
    if (coalesce(raw("context.last_tick"), 0) != tick) {
      put("context.tick_random", Math.random());
      put("context.tick_random_int", (double) Math.round(java.util.concurrent.ThreadLocalRandom.current().nextDouble(0, 100000)));
    }
    put("context.last_tick", tick);
  }

  private static final String[] TICK_STEP = java.util.stream.IntStream.rangeClosed(0, 10).mapToObj(i -> "context.tick_step" + i)
      .toArray(String[]::new);

  /** {@code r()}: on each new whole tick, tick_step0..10 shift by one and tick_step0 takes tick_step_value. */
  private void tickSteps() {
    if (!fresh("context.tick_step_tick")) return;
    double last = coalesce(raw("context.tick_step_tick"), 0), tick = Math.floor(age);
    put("context.last_tick_step_tick", last);
    put("context.tick_step_tick", tick);
    if (tick != last) {
      for (int i = 10; i > 0; i--) put(TICK_STEP[i], coalesce(raw(TICK_STEP[i - 1]), 0));
      put(TICK_STEP[0], coalesce(raw("context.tick_step_value"), 0));
    }
  }

  private double timer(String name) {
    if (!fresh(name)) return raw(name);
    double v = coalesce(raw(name), 0);
    if (v > 0) v = Math.max(v - delta, 0);
    return put(name, v);
  }
}
