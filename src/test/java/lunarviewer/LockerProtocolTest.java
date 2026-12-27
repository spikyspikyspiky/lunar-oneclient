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
    CosmeticCompatibility.load(
        new com.google.gson.JsonParser()
            .parse(new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("tests/fixtures/compat.json")), "UTF-8"))
            .getAsJsonObject());
    check(
        !CosmeticCompatibility.rejects("suits_use_other", hat("hat"), new HashSet<>()),
        "use-other suit permits hats");
    check(
        CosmeticCompatibility.rejects("suits_full_coverage", hat("hat"), new HashSet<>()),
        "full suit conflicts with hats");
    check(
        !CosmeticCompatibility.rejects("suits_full_coverage", hat("glasses"), new HashSet<>()),
        "full suit keeps glasses");
    // Lunar takes a badge off with EquipBadge{-1}; badge_id 0 would put nothing on the wire.
    check(Proto.parse(Locker.equipBadge(0)).num(1) == -1 && Proto.parse(Locker.equipBadge(289)).num(1) == 289, "EquipBadge");
    // Lunar doesn't dedupe the wheel: the same emote in two slots goes out as two EquippedEmotes, in slot order.
    Proto wheel = Proto.parse(Locker.equippedEmotes(List.of(new Locker.EmoteSlot(95, 0, 0), new Locker.EmoteSlot(95, 1, 8))));
    check(wheel.all(2).size() == 2 && Proto.parse(wheel.all(2).get(1)).num(3) == 8, "UpdateEquippedEmotes");
    // Canonical protobuf: slot 0 and no jam stay off the wire.
    check(java.util.Arrays.equals(wheel.all(2).get(0), new byte[] {8, 95}), "zeros left out");
    // Logo colours: LoginResponse 17 (LogoColor{Color{1}, name}) and 18 (selected Color); UpdateLogoColor{Color{1}}.
    Locker.readLogoColors(Proto.parse(Proto.write()
        .bytes(17, Proto.write().bytes(1, Proto.write().number(1, 0xff5555).build()).text(2, "Red").build())
        .bytes(18, Proto.write().number(1, 0xff5555).build()).build()));
    check(Locker.logoColors().equals(List.of(new Locker.LogoColor(0xff5555, "Red"))) && Locker.selectedLogoColor() == 0xff5555, "logo colours");
    check(Proto.parse(Locker.updateLogoColor(0xff5555)).msg(1).num(1) == 0xff5555, "UpdateLogoColor");
    Locker.readLogoColors(new Proto());
    check(Locker.logoColors().isEmpty() && Locker.selectedLogoColor() == null, "no logo colours");
    // Account switch (Lunar's client.a, u.h.z.bLh): outfits go at once; owned items stay until the new Logins.
    UUID outfitId = UUID.randomUUID();
    Locker.readCosmetics(Proto.parse(Proto.write()
        .bytes(6, Proto.write().number(1, 1252).build())
        .bytes(10, Proto.write().bytes(1, Proto.uuid(outfitId)).text(2, "Fit").build()).build()));
    Locker.Item hat = new Locker.Item(Locker.Kind.COSMETIC, 1252, "Bunny Hat", "hat");
    check(Locker.outfitList().containsKey(outfitId) && Locker.ownedEver(hat), "cosmetic Login read");
    Locker.accountChanged();
    check(Locker.outfitList().isEmpty() && Locker.ownedEver(hat), "account switch keeps owned items, drops outfits");
    System.out.println(
        "Locker protocol: packed grants, expiration, lossless outfit edits and native compatibility"
            + " passed");
  }

  private static CosmeticCompatibility.Item hat(String category) {
    return new CosmeticCompatibility.Item(42, category, "Test", null, null, "");
  }
}
