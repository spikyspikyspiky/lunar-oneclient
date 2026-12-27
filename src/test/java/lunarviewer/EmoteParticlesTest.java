package lunarviewer;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;

/** The particle port's own behaviour on small schemes and the fixtures; its match with Lunar is checked by {@code lunarDiff}. */
public final class EmoteParticlesTest {
  private static final String BASIC =
      "{\"particle_effect\":{\"description\":{\"basic_render_parameters\":{\"texture\":\"textures/particle/particles\",\"material\":\"particles_alpha\"}},"
          + "\"components\":{\"minecraft:emitter_rate_instant\":{\"num_particles\":3},\"minecraft:particle_lifetime_expression\":{\"max_lifetime\":0.1},"
          + "\"minecraft:particle_appearance_billboard\":{\"size\":[0.1,0.1],\"facing_camera_mode\":\"rotate_xyz\"}}}}";

  public static void main(String[] args) throws Exception {
    // Instant rate: once, on the first update; max_lifetime 0.1 is 2 ticks, so the particles go on the third.
    EmoteParticles.Emitter instant = new EmoteParticles.Emitter(scheme(BASIC));
    instant.tick(0);
    if (instant.particles.size() != 3) throw new AssertionError("instant rate " + instant.particles.size());
    instant.tick(0);
    if (instant.particles.size() != 3) throw new AssertionError("instant emits once");
    instant.tick(0);
    if (!instant.particles.isEmpty()) throw new AssertionError("particle lifetime");
    // Ended (Fd): no new particles; finished once the last one goes.
    instant.running = false;
    if (!instant.finished()) throw new AssertionError("finished");

    // A frame draws one quad per particle, relative to the camera.
    EmoteParticles.Emitter drawn = new EmoteParticles.Emitter(scheme(BASIC));
    drawn.position.set(10, 0, 0);
    drawn.tick(0);
    int[] vertices = {0};
    drawn.render(new EmoteParticles.View(10, 0, 0, 0, 0, false, .5F), 1, (x, y, z, u, v, r, g, b, a, light) -> {
      vertices[0]++;
      if (Math.abs(x) > 1 || light != EmoteParticles.FULL_BRIGHT) throw new AssertionError("quad " + x + " " + light);
    });
    if (vertices[0] != 12) throw new AssertionError("vertices " + vertices[0]);

    Path root = Paths.get("tests/fixtures/emotes/particles");
    int count = 0;
    try (DirectoryStream<Path> files = Files.newDirectoryStream(root, "*.particle.json")) {
      for (Path file : files) {
        try (Reader reader = Files.newBufferedReader(file)) {
          EmoteParticles.Emitter emitter = new EmoteParticles.Emitter(new EmoteParticles.Scheme(JsonParser.parseReader(reader).getAsJsonObject()));
          for (int t = 0; t < 50; t++) {
            emitter.tick(.5F);
            emitter.render(new EmoteParticles.View(2, 1, 3, 30, 10, false, .5F), 1, (x, y, z, u, v, r, g, b, a, light) -> {
              if (!Float.isFinite(x + y + z + u + v)) throw new AssertionError("non-finite vertex");
            });
          }
          count++;
        } catch (Exception e) {
          throw new AssertionError(file.getFileName() + ": " + e, e);
        }
      }
    }
    System.out.println("EmoteParticlesTest passed: instant rate, lifetime, end, quads; " + count + " fixture schemes run");
  }

  private static EmoteParticles.Scheme scheme(String json) {
    return new EmoteParticles.Scheme(JsonParser.parseString(json).getAsJsonObject());
  }
}
