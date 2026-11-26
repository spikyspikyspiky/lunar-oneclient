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
        "v 0 0 0\n"
            + "v 1 0 0\n"
            + "v 1 1 0\n"
            + "v 0 1 0\n"
            + "vt 0 0\n"
            + "vt 1 0\n"
            + "vt 1 1\n"
            + "vt 0 1\n"
            + "f -4/-4 -3/-3 -2/-2 -1/-1\n";
    ObjMesh mesh = ObjMesh.read(new StringReader(quad));
    check(mesh.vertices.length == 48, "quad must triangulate to six vertices");
    check(mesh.vertices[4] == 1 && mesh.vertices[7] == 1, "OBJ UV origin and generated normal");
    check(mesh.vertices[40] == 0 && mesh.vertices[41] == 1, "relative OBJ indices");
    for (String bad : new String[] {"v NaN 0 0\nf 1 1 1", "v 0 0 0\nf 0 1 1", "v 0 0 0\nf 1 2 3"})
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
