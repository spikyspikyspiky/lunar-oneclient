package lunarviewer;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public final class BobjTest {
  static void near(double a, double b) {
    if (Math.abs(a - b) > 1e-5) throw new AssertionError(a + " != " + b);
  }

  static Reader read(Path p) throws IOException {
    return Files.newBufferedReader(p, StandardCharsets.UTF_8);
  }

  public static void main(String[] args) throws Exception {
    String source =
        "an test\n"
            + "ao b\n"
            + "ag location 0\n"
            + "kf 0 0 BEZIER 0 0 0 2\n"
            + "kf 2 4 LINEAR 2 2 2 4\n"
            + "kf 2 8 LINEAR 2 8 2 8\n";
    BobjAnimation.Action a = BobjAnimation.parse(new StringReader(source)).get("test");
    near(a.sample("b", 1)[0], 2);
    near(a.sample("b", 2)[0], 8);
    near(a.sample("b", 10)[6], 1);
    String cube =
        "arm_name A\n"
            + "arm_bone b  0 0 0 1 0 0 0 0 1 0 0 0 0 1 0 0 0 0 1\n"
            + "o body\n"
            + "v 0 0 0\n"
            + "vw b 1\n"
            + "v 1 0 0\n"
            + "vw b 1\n"
            + "v 0 1 0\n"
            + "vw b 1\n"
            + "vt 0 0\n"
            + "vt 1 0\n"
            + "vt 0 1\n"
            + "f 1/1 2/2 3/3\n";
    BobjModel model = BobjModel.parse(new StringReader(cube));
    float[] v = model.mesh("body", model.pose(a, 1));
    near(v[0], 2);
    near(v[8], 3);
    near(v[7], 1);
    Path root = args.length > 0 ? Paths.get(args[0]) : Paths.get("tests/fixtures/emotes");
    if (!Files.isDirectory(root)) root = Paths.get("lunar-oneclient/tests/fixtures/emotes");
    Map<String, BobjAnimation.Action> actions = new LinkedHashMap<>();
    try (DirectoryStream<Path> files = Files.newDirectoryStream(root, "actions*.bobj")) {
      for (Path p : files)
        try (Reader r = read(p)) {
          actions.putAll(BobjAnimation.parse(r));
        }
    }
    Path bodyPath =
        Files.exists(root.resolve("entity/default.bobj"))
            ? root.resolve("entity/default.bobj")
            : root.resolve("default.bobj");
    BobjModel body;
    try (Reader r = read(bodyPath)) {
      body = BobjModel.parse(r);
    }
    int count = 0;
    for (Map.Entry<String, BobjAnimation.Action> e : actions.entrySet()) {
      body.mesh("body", body.pose(e.getValue(), e.getValue().duration * .37));
      count++;
    }
    if (count == 0) throw new AssertionError("No fixture animation");
    int props = 0;
    try (DirectoryStream<Path> files = Files.newDirectoryStream(root, "props*.bobj")) {
      for (Path p : files)
        try (Reader r = read(p)) {
          BobjModel prop = BobjModel.parse(r);
          for (String name : prop.meshes.keySet()) {
            Map<String, double[]> matrices = body.pose(null, 0);
            matrices.putAll(prop.pose(null, 0));
            prop.mesh(name, matrices);
            props++;
          }
        }
    }
    System.out.println("BOBJ actions sampled=" + count + " prop meshes=" + props);
  }
}
