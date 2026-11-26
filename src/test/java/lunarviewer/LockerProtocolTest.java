package lunarviewer;

import java.util.*;

public final class LockerProtocolTest {
  private static void check(boolean value, String message) {
    if (!value) throw new AssertionError(message);
  }

  public static void main(String[] args) throws Exception {
    byte[] unknown = Proto.write().text(67, "future field").fixed(81, 123456).build();
    Proto old =
        Proto.parse(
            Proto.write()
                .text(2, "My outfit")
                .bytes(3, new byte[] {8, 1})
                .bytes(3, new byte[] {8, 2})
                .text(7, "skin hash")
                .raw(unknown)
                .build());
    Proto edited =
        Proto.parse(Proto.write().raw(old.without(3)).bytes(3, new byte[] {8, 3}).build());
    check(edited.all(3).size() == 1 && edited.msg(3).num(1) == 3, "equipment replaced once");
    check(
        edited.text(2).equals("My outfit")
            && edited.text(7).equals("skin hash")
            && edited.num(81) == 123456
            && edited.text(67).equals("future field"),
        "unrelated and unknown outfit fields survive");
    Proto packed = Proto.parse(Proto.write().bytes(1, new byte[] {1, 2, (byte) 172, 2}).build());
    check(packed.ints(1).equals(Arrays.asList(1, 2, 300)), "packed owned IDs");
    Proto unpacked = Proto.parse(Proto.write().number(1, 1).number(1, 2).number(1, 300).build());
    check(unpacked.ints(1).equals(packed.ints(1)), "unpacked IDs preserve repetitions");
    try {
      Proto.parse(new byte[] {10, 1, (byte) 128}).ints(1);
      throw new AssertionError("truncated packed value accepted");
    } catch (java.io.IOException expected) {
    }
    check(
        Locker.entitlementValid(0, 100)
            && Locker.entitlementValid(101, 100)
            && !Locker.entitlementValid(100, 100)
            && !Locker.entitlementValid(99, 100),
        "grant expiration boundary");
    check(
        !CosmeticCompatibility.rejects("suits_use_other", 42, "hat", new HashSet<>()),
        "use-other suit permits hats");
    check(
        CosmeticCompatibility.rejects("suits_full_coverage", 42, "hat", new HashSet<>()),
        "full suit conflicts with hats");
    check(
        !CosmeticCompatibility.rejects("suits_full_coverage", 42, "glasses", new HashSet<>()),
        "full suit keeps glasses");
    System.out.println(
        "Locker protocol: packed grants, expiration, lossless outfit edits and native compatibility"
            + " passed");
  }
}
