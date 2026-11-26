package lunarviewer;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;

public final class EmoteParticlesTest {
  private static void near(double a, double b) {
    if (Math.abs(a - b) > 1e-8) throw new AssertionError(a + " != " + b);
  }

  public static void main(String[] args) throws Exception {
    Path root = args.length > 0 ? Paths.get(args[0]) : Paths.get("tests/fixtures/emotes/particles");
    if (!Files.isDirectory(root))
      root = Paths.get("lunar-oneclient/tests/fixtures/emotes/particles");
    JsonObject basic =
        new JsonParser()
            .parse(
                "{\"particle_effect\":{\"description\":{\"basic_render_parameters\":{\"texture\":\"textures/particle/particles\",\"material\":\"particles_alpha\"}},\"components\":{\"minecraft:emitter_rate_instant\":{\"num_particles\":3},\"minecraft:particle_lifetime_expression\":{\"max_lifetime\":0.1},\"minecraft:particle_appearance_billboard\":{\"facing_camera_mode\":\"rotate_xyz\"}}}}")
            .getAsJsonObject();
    EmoteParticles.Emitter instant =
        new EmoteParticles.Emitter(new EmoteParticles.Scheme(basic), 1);
    instant.tick(BobjModel.identity(), true);
    if (instant.particles.size() != 3) throw new AssertionError("Instant rate");
    instant.tick(BobjModel.identity(), true);
    if (instant.particles.size() != 3) throw new AssertionError("Instant emits once");
    instant.tick(BobjModel.identity(), false);
    if (!instant.particles.isEmpty()) throw new AssertionError("Particle lifetime");
    JsonObject moving = new JsonParser().parse(basic.toString()).getAsJsonObject();
    JsonObject components = moving.getAsJsonObject("particle_effect").getAsJsonObject("components");
    components
        .getAsJsonObject("minecraft:particle_lifetime_expression")
        .addProperty("max_lifetime", .2);
    components.add("minecraft:particle_initial_speed", new JsonParser().parse("[40,0,0]"));
    components.add(
        "minecraft:particle_initial_spin",
        new JsonParser().parse("{\"rotation\":10,\"rotation_rate\":120}"));
    EmoteParticles.Emitter tail = new EmoteParticles.Emitter(new EmoteParticles.Scheme(moving), 7);
    tail.tick(BobjModel.identity(), true);
    double startX = tail.sprites(0).get(0).position[0];
    tail.tick(BobjModel.identity(), false);
    if (tail.particles.size() != 3) throw new AssertionError("Stop must retain living particles");
    near(tail.sprites(0).get(0).position[0], startX);
    near(tail.sprites(.5f).get(0).position[0], startX + 1);
    near(tail.sprites(1).get(0).position[0], startX + 2);
    near(tail.sprites(.5f).get(0).rotation, 13);
    double age = tail.particles.get(0).age;
    tail.sprites(.25f);
    tail.sprites(.75f);
    near(tail.particles.get(0).age, age);
    tail.tick(BobjModel.identity(), false);
    tail.tick(BobjModel.identity(), false);
    if (tail.particles.size() != 3) throw new AssertionError("Tail expired before lifetime");
    tail.tick(BobjModel.identity(), false);
    if (!tail.particles.isEmpty()) throw new AssertionError("Stopped tail did not expire");
    int count = 0, sprites = 0;
    try (DirectoryStream<Path> files = Files.newDirectoryStream(root, "*.particle.json")) {
      for (Path file : files) {
        try (Reader reader = Files.newBufferedReader(file)) {
          EmoteParticles.Scheme scheme =
              new EmoteParticles.Scheme(new JsonParser().parse(reader).getAsJsonObject());
          EmoteParticles.Emitter emitter = new EmoteParticles.Emitter(scheme, 123);
          for (int t = 0; t < 50; t++) emitter.tick(BobjModel.identity(), true);
          for (EmoteParticles.Sprite sprite : emitter.sprites()) {
            for (double x : sprite.position)
              if (!Double.isFinite(x)) throw new AssertionError(file + " position");
            for (double x : sprite.size)
              if (!Double.isFinite(x)) throw new AssertionError(file + " size");
            sprites++;
          }
          count++;
        } catch (Exception e) {
          throw new AssertionError(file.getFileName() + ": " + e, e);
        }
      }
    }
    System.out.println("Snowstorm schemes simulated=" + count + " final sprites=" + sprites);
  }
}
