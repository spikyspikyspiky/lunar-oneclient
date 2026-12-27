package lunarviewer;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;

public class GeometryTest {
  static void check(boolean b, String s) {
    if (!b) throw new AssertionError(s);
  }

  public static void main(String[] args) throws Exception {
    String quad =
        "o quad\n"
            + "v 0 0 0\n"
            + "v 1 0 0\n"
            + "v 1 1 0\n"
            + "v 0 1 0\n"
            + "vt 0 0\n"
            + "vt 1 0\n"
            + "vt 1 1\n"
            + "vt 0 1\n"
            + "f -4/-4 -3/-3 -2/-2 -1/-1\n";
    ObjMesh mesh = ObjMesh.read(new StringReader(quad));
    // As Lunar's loader reads OBJ cosmetics: a quad draws as the triangle of its first three corners, without a normal.
    check(mesh.vertices.length == 24, "quad must keep its first triangle");
    check(mesh.vertices[4] == 1 && mesh.vertices[7] == 0, "OBJ UV origin, no generated normal");
    check(mesh.vertices[16] == 1 && mesh.vertices[17] == 1, "relative OBJ indices");
    // Objects are kept by name: a later object of the same name replaces the earlier one.
    ObjMesh twice = ObjMesh.read(new StringReader("v 0 0 0\nv 1 0 0\nv 0 1 0\no a\nf 1 2 3\no a\nf 3 2 1\n"));
    check(twice.vertices.length == 24 && twice.vertices[1] == 1, "same-named object replaced");
    for (String bad : new String[] {"o a\nv NaN 0 0\nf 1 1 1", "o a\nv 0 0 0\nf 0 1 1", "o a\nv 0 0 0\nf 1 2 3", "v 0 0 0\nf 1 1 1"})
      try {
        ObjMesh.read(new StringReader(bad));
        throw new AssertionError("Accepted malformed OBJ");
      } catch (IOException expected) {
      }
    int files = 0, triangles = 0;
    try (DirectoryStream<Path> paths =
        Files.newDirectoryStream(Paths.get("tests/fixtures"), "*.obj")) {
      for (Path path : paths) {
        ObjMesh actual = ObjMesh.read(Files.newBufferedReader(path));
        check(actual.vertices.length % 24 == 0, "real model triangles");
        for (float v : actual.vertices) check(Float.isFinite(v), "finite real model geometry");
        files++;
        triangles += actual.vertices.length / 24;
      }
    }
    check(files >= 8, "expected actual head and body model fixtures");
    JsonObject animation =
        new JsonParser()
            .parse("{\"height\":16,\"frametime\":2,\"frames\":[2,{\"index\":0,\"time\":3}]}")
            .getAsJsonObject();
    SpriteAnimation sprite = new SpriteAnimation(animation, 16, 48, 16);
    check(
        sprite.rows == 3
            && sprite.frame(0) == 2
            && sprite.frame(1) == 2
            && sprite.frame(2) == 0
            && sprite.frame(4) == 0
            && sprite.frame(5) == 2,
        "explicit sprite timing");
    // Lunar's draw clock: the first call steps at once, then at most one frame per call once the time has passed.
    SpriteAnimation clock = new SpriteAnimation(animation, 16, 48, 16);
    check(clock.current() == 2 && clock.step() == 0 && clock.step() == 0 && clock.current() == 0, "draw clock steps");
    try {
      new SpriteAnimation(animation, 16, 17, 16);
      throw new AssertionError("Accepted partial frame");
    } catch (IOException expected) {
    }
    System.out.println(
        "Geometry tests passed: "
            + files
            + " actual legacy models, "
            + triangles
            + " triangles; negative indices, UVs, normals, malformed geometry and sprite timelines"
            + " verified");
  }
}
