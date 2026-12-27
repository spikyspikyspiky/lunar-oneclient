package lunarviewer;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public final class GekEngineTest {
  static JsonObject json(String s) {
    return new JsonParser().parse(s.replace('\'', '"')).getAsJsonObject();
  }

  static void near(double a, double b) {
    if (Math.abs(a - b) > 1e-5) throw new AssertionError(a + " != " + b);
  }

  public static void main(String[] args) throws Exception {
    Molang.MapContext c = new Molang.MapContext();
    near(
        Molang.compile("v.x = 4; v.x > 2 ? { c.y = math.sin(90); }; return c.y + (q.absent ?? 6);").evaluate(c),
        7);
    // Lunar's compiler: unary minus binds to its atom, ^ is right-associative, a list without return is 0.
    near(Molang.compile("-2^2").evaluate(c), 4);
    near(Molang.compile("2^3^2").evaluate(c), 512);
    near(Molang.compile("v.z = 3; v.z * 2").evaluate(c), 0);
    near(Molang.compile("0 && (v.x = 99); return v.x;").evaluate(c), 4);
    GekAnimation a =
        GekAnimation.parse(
            json(
                "{'animations':{'move':{'animation_length':2,'loop':true,'bones':{'root':{'position':{'0':[0,0,0],'2':[4,0,0]},'rotation':[0,0,'q.anim_time"
                    + " * 90']}}}}}"));
    GekAnimation.Transform pose = a.sample("move", 3, c).get("root");
    near(pose.position[0], 2);
    near(pose.rotation[2], 90);
    near(pose.scale[0], 1);
    GekModel m =
        GekModel.parse(
            json(
                "{'bones':[{'name':'root','pivot':[1,0,0],'locators':{'tip':[2,0,0]},'cubes':[{'origin':[0,0,0],'size':[2,2,2],'uv':[0,0]}]},{'name':'child','parent':'root','pivot':[2,0,0]}]}"));
    GekModel.Mesh mesh = m.mesh(a.sample("move", 1, c));
    if (mesh.vertices.length != 36 * 8) throw new AssertionError("Cube triangles");
    double[] tip = GekModel.point(mesh.locators.get("root/tip"), new double[3]);
    near(tip[0], 3);
    near(tip[1], -1);
    if (m.mesh(Collections.emptyMap(), Collections.singleton("root")).vertices.length != 0)
      throw new AssertionError("Hidden hierarchy");
    for (int i = 0; i < mesh.vertices.length; i += 8)
      near(
          Math.sqrt(
              mesh.vertices[i + 5] * mesh.vertices[i + 5]
                  + mesh.vertices[i + 6] * mesh.vertices[i + 6]
                  + mesh.vertices[i + 7] * mesh.vertices[i + 7]),
          1);
    GekAnimation jumps =
        GekAnimation.parse(
            json(
                "{'animations':{'x':{'bones':{'b':{'position':{'0':[0,0,0],'1':{'pre':[2,0,0],'post':[8,0,0]}}}}}}}"));
    // Lunar splits pre and post into keyframes 1e-5f s either side, so the jump is a very short ramp.
    near(jumps.sample("x", .5, c).get("b").position[0], 2 * .5 / (1 - (double) 1.0E-5f));
    near(jumps.sample("x", 1, c).get("b").position[0], 5);
    Path fixtures = Paths.get("tests/fixtures/gek");
    if (!Files.isDirectory(fixtures)) fixtures = Paths.get("lunar-oneclient/tests/fixtures/gek");
    GekModel face =
        GekModel.parse(
            json(
                "{'description':{'texture_width':16,'texture_height':16},'bones':[{'name':'b','cubes':[{'origin':[0,0,0],'size':[2,2,2],'inflate':0.5,'mirror':true,'uv':{'north':{'uv':[2,4],'uv_size':[-2,4],'uv_rotation':90}}}]}]}"));
    float[] fv = face.mesh(Collections.emptyMap()).vertices;
    if (fv.length != 6 * 8) throw new AssertionError("Per-face visibility");
    for (int i = 0; i < fv.length; i += 8) {
      near(fv[i + 2], -.5);
      near(fv[i + 7], -1);
      if (fv[i + 3] < 0 || fv[i + 3] > .125 || fv[i + 4] < .25 || fv[i + 4] > .5)
        throw new AssertionError("Signed UV bounds");
    }
    // Lunar's GeckoLib corners: an up face starts its texture (u0, v0) at this frame's min X and max Z; the "west" UV
    // sits on this frame's max-X face, which is Lunar's min X. The old corners turned up faces 90 degrees.
    float[] up = GekModel.parse(json("{'description':{'texture_width':16,'texture_height':16},'bones':[{'name':'b','cubes':[{'origin':[0,0,0],'size':[2,0,2],'uv':{'up':{'uv':[0,0],'uv_size':[4,4]}}}]}]}")).mesh(Collections.emptyMap()).vertices;
    for (int i = 0; i < up.length; i += 8) {
      near(up[i + 3], up[i] == 0 ? 0 : .25);
      near(up[i + 4], up[i + 2] == 2 ? 0 : .25);
    }
    float[] west = GekModel.parse(json("{'bones':[{'name':'b','cubes':[{'origin':[0,0,0],'size':[2,2,2],'uv':{'west':{'uv':[0,0]}}}]}]}")).mesh(Collections.emptyMap()).vertices;
    if (west.length != 6 * 8) throw new AssertionError("West face only");
    for (int i = 0; i < west.length; i += 8) { near(west[i], 2); near(west[i + 5], 1); }
    near(GekAnimation.ease("easeInQuad", .5, Double.NaN), .25);
    near(GekAnimation.ease("easeOutQuad", .5, Double.NaN), .75);
    near(GekAnimation.ease("easeInOutSine", .5, Double.NaN), .5);
    near(Molang.compile("v.x = 0; 1 ? {v.x = 8;}; return v.x;").evaluate(c), 8);
    near(Molang.compile("1 ? v.x = 3 : v.x = 9; return v.x;").evaluate(c), 3);
    double[] override = GekModel.identity();
    override[3] = 7;
    Map<String, GekAnimation.Transform> childPose = new HashMap<>();
    childPose.put(
        "child",
        new GekAnimation.Transform(new double[] {2, 0, 0}, new double[3], new double[] {1, 1, 1}));
    GekModel.Mesh overridden =
        m.mesh(childPose, Collections.emptySet(), Collections.singletonMap("root", override));
    near(overridden.boneMatrices.get("root")[3], 7);
    near(overridden.boneMatrices.get("child")[3], 9);
    override[3] = 99;
    near(overridden.boneMatrices.get("root")[3], 7);
    // A mirroring bone scale keeps every face's normal pointing out of the cube, as Lunar's transformed face normals do.
    GekModel unit = GekModel.parse(json("{'bones':[{'name':'b','cubes':[{'origin':[0,0,0],'size':[2,2,2],'uv':[0,0]}]}]}"));
    float[] mirrored = unit.mesh(Map.of("b", new GekAnimation.Transform(new double[3], new double[3], new double[] {-1, 1, 1}))).vertices;
    for (int i = 0; i < mirrored.length; i += 24) {
      double out = 0;
      for (int k = 0; k < 3; k++) {
        double centre = (mirrored[i + k] + mirrored[i + 8 + k] + mirrored[i + 16 + k]) / 3 - (k == 0 ? -1 : 1);
        out += centre * mirrored[i + 5 + k];
      }
      if (out <= 0) throw new AssertionError("Mirrored cube normal points inward");
    }
    // Flat cubes, as GeckoLib: only the zero axis's two faces, inflated or not. Turned off its axis, both faces take
    // the positive side of each other axis (Lunar's frame), which is -X in this mesh's frame: rotated about Z, an
    // X-flat plane faces +Y; about X, a Y-flat plane faces +Z; about Y, a Z-flat plane faces -X here.
    String[][] planes = {{"[0,2,2]", "[0,0,30]", "1", "1"}, {"[2,0,2]", "[30,0,0]", "2", "1"}, {"[2,2,0]", "[0,30,0]", "0", "-1"}};
    for (String[] plane : planes) {
      float[] v = GekModel.parse(json("{'bones':[{'name':'b','cubes':[{'origin':[0,0,0],'size':" + plane[0]
          + ",'inflate':0.5,'rotation':" + plane[1] + ",'uv':[0,0]}]}]}")).mesh(Map.of()).vertices;
      if (v.length != 2 * 6 * 8) throw new AssertionError("Flat cube " + plane[0] + " drew " + v.length / 48 + " faces");
      int axis = Integer.parseInt(plane[2]), sign = Integer.parseInt(plane[3]);
      for (int i = 0; i < v.length; i += 8)
        if (v[i + 5 + axis] * sign <= 0) throw new AssertionError("Flat cube " + plane[0] + " normal " + v[i + 5 + axis]);
    }
    // A reused buffer keeps unmoved bones' vertices and rebuilds the rest: each build matches a fresh mesh bit for bit.
    {
      GekModel two = GekModel.parse(json("{'bones':[{'name':'a','cubes':[{'origin':[0,0,0],'size':[1,2,3],'uv':[0,0]}]},"
          + "{'name':'b','parent':'a','pivot':[1,0,0],'cubes':[{'origin':[1,0,0],'size':[2,2,0],'uv':[4,4]}]}]}"));
      GekModel.Buffer reused = new GekModel.Buffer();
      List<Map<String, GekAnimation.Transform>> poses = List.of(Map.of(),
          Map.of("b", new GekAnimation.Transform(new double[3], new double[] {0, 30, 0}, new double[] {1, 1, 1})),
          Map.of("b", new GekAnimation.Transform(new double[3], new double[] {0, 30, 0}, new double[] {1, 1, 1})),
          // The parent moves under an unchanged child: the child keeps its local matrix, not its world matrix.
          Map.of("a", new GekAnimation.Transform(new double[] {1, 0, 0}, new double[] {10, 0, 0}, new double[] {1, 1, 1}),
              "b", new GekAnimation.Transform(new double[3], new double[] {0, 30, 0}, new double[] {1, 1, 1})),
          Map.of("a", new GekAnimation.Transform(new double[] {1, 0, 0}, new double[3], new double[] {1, 1, 1})));
      for (Map<String, GekAnimation.Transform> p : poses)
        for (Set<String> hide : List.of(Set.<String>of(), Set.of("b"))) {
          two.build(reused, p, hide, Map.of(), null);
          if (!Arrays.equals(Arrays.copyOf(reused.vertices, reused.size), two.mesh(p, hide).vertices))
            throw new AssertionError("Reused mesh buffer differs from a fresh mesh");
        }
    }
    int geometries = 0, animations = 0, failures = 0;
    {
      List<Path> files = new ArrayList<>();
      try (java.util.stream.Stream<Path> s =
          Files.walk(args.length > 0 ? Paths.get(args[0]) : fixtures)) {
        s.filter(
                p ->
                    p.toString().endsWith(".geo.json")
                        || p.toString().endsWith(".animation.json")
                        || p.toString().endsWith(".anim.json"))
            .forEach(files::add);
      }
      for (Path p : files) {
        try {
          JsonObject j =
              new JsonParser()
                  .parse(new String(Files.readAllBytes(p), StandardCharsets.UTF_8))
                  .getAsJsonObject();
          if (p.toString().endsWith(".geo.json")) {
            GekModel model = GekModel.parse(j);
            model.mesh(Collections.emptyMap());
            geometries++;
          } else {
            GekAnimation anim = GekAnimation.parse(j);
            for (String name : anim.clips.keySet()) anim.sample(name, .37, c);
            animations++;
          }
        } catch (Exception e) {
          failures++;
          if (failures < 30) System.out.println(p.getFileName() + ": " + e);
        }
      }
    }
    System.out.println(
        "Geometry=" + geometries + " animation=" + animations + " failures=" + failures);
    if (failures > 0) throw new AssertionError("Asset parse/sample failures");
  }
}
