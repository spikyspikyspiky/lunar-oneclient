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
        Molang.compile(
                "v.x = 4; if (v.x > 2) { c.y = math.sin(90); } return c.y + (q.absent ?? 6);")
            .evaluate(c),
        7);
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
    near(jumps.sample("x", .5, c).get("b").position[0], 1);
    near(jumps.sample("x", 1, c).get("b").position[0], 8);
    Path fixtures = Paths.get("tests/fixtures/gek");
    if (!Files.isDirectory(fixtures)) fixtures = Paths.get("lunar-oneclient/tests/fixtures/gek");
    Molang.compile(
            new String(
                Files.readAllBytes(fixtures.resolve("constants.molang")), StandardCharsets.UTF_8))
        .evaluate(c);
    String functions =
        new String(
            Files.readAllBytes(fixtures.resolve("functions.molang")), StandardCharsets.UTF_8);
    int helpers = 0;
    for (String body : functions.split("(?m)^lunar\\.[^\\n]+: [|]-")) {
      if (body.trim().isEmpty()) continue;
      Molang.compile(body).evaluate(c);
      helpers++;
    }
    if (helpers < 30) throw new AssertionError("Native helper fixtures missing");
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
