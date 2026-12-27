package lunarviewer;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public class ProtocolTest {
  static void check(boolean b, String s) {
    if (!b) throw new AssertionError(s);
  }

  public static void main(String[] args) throws Exception {
    UUID id = UUID.fromString("01234567-89ab-cdef-0123-456789abcdef");
    check(Proto.parse(Proto.uuid(id)).uuid().equals(id), "UUID endian round trip");
    byte[] wire =
        Proto.write()
            .text(1, "hello")
            .number(2, -1)
            .bytes(3, new byte[] {1, 2})
            .bytes(3, new byte[] {3})
            .build();
    Proto p = Proto.parse(wire);
    check(p.text(1).equals("hello") && p.num(2) == -1 && p.all(3).size() == 2, "wire fields");
    byte[] options = Proto.write()
        .bytes(1, Proto.write().text(1, "Size").bytes(2, Proto.write().fixed(2, Double.doubleToLongBits(3.5)).build()).build())
        .bytes(1, Proto.write().text(1, "Enabled").bytes(2, Proto.write().number(4, 1).build()).build())
        .bytes(1, Proto.write().text(1, "Color").bytes(2, Proto.write().text(3, "pink").build()).build()).build();
    Equipped equippedOptions = new Equipped(Proto.parse(Proto.write().number(1, 42).bytes(2, options).number(7, 0).number(10, 1).build()));
    check(equippedOptions.options.get("Size").equals(3.5) && equippedOptions.options.get("Enabled").equals(true)
        && equippedOptions.options.get("Color").equals("pink"), "Typed equipment options");
    // Lunar never reads EquippedCosmetic fields 3 to 10: the metadata alone decides.
    check(equippedOptions.settings.equals(CosmeticSettings.DEFAULT), "fields 3-10 ignored");
    byte[] nested = options;
    for (int i = 0; i < 20; i++) nested = Proto.write().bytes(1, Proto.write().text(1, "nested").bytes(2, Proto.write().bytes(5, nested).build()).build()).build();
    try { Proto.parse(nested).struct(); throw new AssertionError("Unbounded option nesting"); }
    catch (IOException expected) { }
    for (byte[] bad :
        new byte[][] {
          {10, 5, 1},
          {0},
          {8, (byte) 128},
          {11},
          {
            8,
            (byte) 255,
            (byte) 255,
            (byte) 255,
            (byte) 255,
            (byte) 255,
            (byte) 255,
            (byte) 255,
            (byte) 255,
            (byte) 255,
            2
          }
        }) {
      try {
        Proto.parse(bad);
        throw new AssertionError("Accepted malformed wire");
      } catch (IOException expected) {
      }
    }
    // Synthetic wire responses: no player/account captures in the source distribution.
    Proto logos = Proto.parse(Proto.write().bytes(1, Proto.write()
        .bytes(1, Proto.uuid(id)).bytes(2, Proto.write().number(1, 1).build()).build()).build());
    check(!logos.all(1).isEmpty(), "synthetic logo response");
    for (byte[] b : logos.all(1)) {
      Proto logo = Proto.parse(b);
      check(logo.msg(1).has(1) && logo.msg(1).has(2), "synthetic UUID fields");
    }
    Proto cosmetics = Proto.parse(Proto.write().bytes(1, Proto.write()
        .bytes(1, Proto.uuid(id)).bytes(6, Proto.write().number(1, 42).build()).build()).build());
    check(!cosmetics.all(1).isEmpty(), "synthetic subscription response");
    int equipped = 0;
    for (byte[] b : cosmetics.all(1))
      for (byte[] c : Proto.parse(b).all(6)) {
        check(Proto.parse(c).num(1) > 0, "equipped cosmetic id");
        equipped++;
      }
    System.out.println(
        "Protocol tests passed; synthetic logos="
            + logos.all(1).size()
            + ", synthetic cosmetic snapshots="
            + cosmetics.all(1).size()
            + ", equipped cosmetics="
            + equipped);
  }
}
