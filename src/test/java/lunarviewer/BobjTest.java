package lunarviewer;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public final class BobjTest {
  static void near(double a, double b) {
    if (Math.abs(a - b) > 1e-5) throw new AssertionError(a + " != " + b);
  }

  /** Within Lunar's solver tolerance (it stops once x is within 1e-4 or so of the frame fraction). */
  static void close(double a, double b) {
    if (Math.abs(a - b) > 2e-3) throw new AssertionError(a + " != " + b);
  }

  /** A unit Bezier's value where its x reaches {@code x}, found by plain bisection (y controls 0, 0, 1, 1). */
  static double bezierAt(double x, double x1, double x2) { return bezierAt(x, x1, x2, 0, 1); }

  static double bezierAt(double x, double x1, double x2, double y1, double y2) {
    double low = 0, high = 1, t = .5;
    for (int i = 0; i < 100; i++) {
      t = (low + high) / 2;
      if (cubic(0, x1, x2, 1, t) < x) low = t; else high = t;
    }
    return cubic(0, y1, y2, 1, t);
  }

  static double cubic(double a, double b, double c, double d, double t) {
    double s = 1 - t;
    return s * s * s * a + 3 * s * s * t * b + 3 * s * t * t * c + t * t * t * d;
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
    // Weights summing past 1 (slim_simple's hands reach 1.235): Lunar's 4-component vertex divides by the sum.
    BobjModel heavy = BobjModel.parse(new StringReader(cube.replaceFirst("vw b 1", "vw b .6\nvw b .6")));
    near(heavy.mesh("body", heavy.pose(a, 1))[0], 2);
    // Lunar's Bezier: handle frames count (normalised and clamped to the segment), and t is solved for the frame.
    BobjAnimation.Action ease = BobjAnimation.parse(new StringReader(
        "an e\nao b\nag location 0\nkf 0 0 BEZIER -1 0 1 0\nkf 4 4 LINEAR 3 4 9 4\n")).get("e");
    close(ease.sample("b", 1)[0], 4 * bezierAt(.25, .25, .75));
    BobjAnimation.Action wide = BobjAnimation.parse(new StringReader(
        "an w\nao b\nag location 0\nkf 0 0 BEZIER 0 0 -2 4\nkf 4 4 LINEAR 8 0 9 4\n")).get("w");
    // Handle frames -2 and 8 clamp to the ends: x(t) = 3(1-t)t^2 + t^3, y control points 0, 1, 0, 1.
    close(wide.sample("b", 2)[0], 4 * bezierAt(.5, 0, 1, 1, 0));
    // Head look: the head bone starts from {pitch, body yaw - head yaw}; only animated channels replace it.
    BobjModel headModel = BobjModel.parse(new StringReader(cube.replace("arm_bone b ", "arm_bone head ").replace("vw b", "vw head")));
    double[] look = {.5, -.25};
    double[] rest = headModel.pose(null, 0, null, 0, 1, look).get("head");
    near(rest[9], Math.sin(.5) * Math.cos(-.25)); // Rz*Ry*Rx row 2, column 1: cos(y) sin(x)
    near(rest[8], -Math.sin(-.25));
    BobjAnimation.Action nod = BobjAnimation.parse(new StringReader("an nod\nao head\nag rotation 0\nkf 0 0\n")).get("nod");
    double[] nodded = headModel.pose(nod, 0, null, 0, 1, look).get("head");
    near(nodded[9], 0); // pitch channel animated: replaced
    near(nodded[8], -Math.sin(-.25)); // yaw channel not animated: still follows the look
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
