package lunarviewer;

import com.google.gson.*;
import java.io.*;
import java.nio.*;
import java.util.*;

public final class LunarSpraysTest {
  private static final UUID PLAYER = new UUID(1, 2);

  private static LunarSprays.Definition definition() {
    return new LunarSprays.Definition(
        new JsonParser()
            .parse(
                "{\"id\":69,\"resource\":\"lunar:sprays/lunar_gold.webp\",\"canCover\":true}")
            .getAsJsonObject());
  }

  private static LunarSprays.Placement placement(int face, float rotation, float x, int cap) {
    LunarSprays.Placement p = new LunarSprays.Placement(PLAYER, 69, x, 20, 30, face, rotation, cap);
    p.definition = definition();
    return p;
  }

  public static void main(String[] args) throws Exception {
    for (int face = 1; face <= 6; face++) {
      LunarSprays.Placement p = placement(face, 0, 10, 3);
      double[][] q = p.quad();
      int axis = face <= 2 ? 1 : face <= 4 ? 2 : 0;
      double[] origin = {10, 20, 30};
      double expected = origin[axis] + .5 - .499 * LunarSprays.NORMALS[face][axis];
      for (double[] v : q) near(v[axis], expected);
      double[] edge = {q[1][0] - q[0][0], q[1][1] - q[0][1], q[1][2] - q[0][2]};
      near(edge[0] * edge[0] + edge[1] * edge[1] + edge[2] * edge[2], 1);
      if (LunarSprays.support(p).size() != 1)
        throw new AssertionError("support face " + face + ": " + LunarSprays.support(p));
      double[][] rotated = placement(face, 90, 10, 3).quad();
      for (double[] v : rotated) near(v[axis], expected);
      if (LunarSprays.support(placement(face, 45, 10, 3)).size() != 5)
        throw new AssertionError("rotated support " + face);
    }
    for (int face = 1; face <= 6; face++) {
      LunarSprays.Placement p = placement(face, 0, 10, 3);
      java.util.List<LunarSprays.Puff> puffs = LunarSprays.puffs(p, new java.util.Random(9));
      if (puffs.size() != 30) throw new AssertionError("Native unit spray puff count");
      int axis = face <= 2 ? 1 : face <= 4 ? 2 : 0;
      double[] origin = {10, 20, 30};
      for (LunarSprays.Puff puff : puffs) {
        if (puff.lifetime < 8 || puff.lifetime > 21)
          throw new AssertionError("Native puff lifetime");
        for (int a = 0; a < 3; a++) {
          if (Math.abs(puff.velocity[a]) > (a == axis ? .010001 : .075001))
            throw new AssertionError("Puff velocity");
          double low = a == axis ? origin[a] + .5 - .45 * LunarSprays.NORMALS[face][a] : origin[a];
          if (puff.position[a] < low - 1e-5
              || puff.position[a] > low + (a == axis ? .15 : 1) + 1e-5)
            throw new AssertionError("Puff face position");
        }
      }
    }
    // South-facing zero rotation: left/top texture corner is high world Y and low world X.
    double[][] south = placement(4, 0, 10, 3).quad();
    near(south[3][0], 10);
    near(south[3][1], 21);
    near(south[0][1], 20);
    LunarSprays.State state = new LunarSprays.State();
    state.add(placement(4, 0, 10, 2), 600, placement(4, 0, 10, 2).cap);
    state.add(placement(4, 0, 12, 2), 600, placement(4, 0, 12, 2).cap);
    state.add(placement(4, 0, 14, 2), 600, placement(4, 0, 14, 2).cap);
    if (state.items.size() != 2 || state.items.get(0).x != 12) throw new AssertionError("FIFO cap");
    for (int i = 0; i < 599; i++) state.tick();
    if (state.items.size() != 2) throw new AssertionError("early expiry");
    state.tick();
    if (!state.items.isEmpty()) throw new AssertionError("600 tick expiry");
    for (int i = 0; i < 9; i++) state.add(placement(4, 0, 10, 16), 600, placement(4, 0, 10, 16).cap);
    if (state.items.size() != 8 || state.items.get(7).depth != 8)
      throw new AssertionError("overlap depth cap");
    state.remove(placement(4, 0, 10, 16));
    if (!state.items.isEmpty()) throw new AssertionError("position removal");
    Proto.Writer uuid =
        new Proto.Writer()
            .fixed(1, PLAYER.getMostSignificantBits())
            .fixed(2, PLAYER.getLeastSignificantBits());
    byte[] vector =
        ByteBuffer.allocate(15)
            .order(ByteOrder.LITTLE_ENDIAN)
            .put((byte) 13)
            .putFloat(1.25f)
            .put((byte) 21)
            .putFloat(-2.5f)
            .put((byte) 29)
            .putFloat(3.75f)
            .array();
    byte[] wire =
        new Proto.Writer()
            .bytes(1, uuid.build())
            .number(2, 69)
            .bytes(3, vector)
            .number(4, 6)
            .number(6, 2)
            .build();
    LunarSprays.Placement parsed = LunarSprays.Placement.read(Proto.parse(wire));
    if (parsed == null || !parsed.owner.equals(PLAYER)) throw new AssertionError("protocol UUID");
    near(parsed.x, 1.25);
    near(parsed.y, -2.5);
    near(parsed.z, 3.75);
    byte[] invalid =
        new Proto.Writer()
            .bytes(1, uuid.build())
            .number(2, 69)
            .bytes(3, vector)
            .number(4, 0)
            .number(6, 2)
            .build();
    if (LunarSprays.Placement.read(Proto.parse(invalid)) != null)
      throw new AssertionError("unspecified direction accepted");
    System.out.println(
        "LunarSpraysTest passed: six face bases, rotation/support, protobuf floats, FIFO, lifetime"
            + " and overlap depth");
  }

  private static void near(double a, double b) {
    if (Math.abs(a - b) > 1e-6) throw new AssertionError(a + " != " + b);
  }
}
