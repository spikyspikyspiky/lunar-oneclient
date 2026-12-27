package lunarviewer;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.IntPredicate;
import java.util.function.Predicate;

/**
 * One of your outfits as Lunar's model keeps it ({@code v.b.e.b}). Lunar never echoes the server's bytes: every
 * UpdateOutfit is rebuilt from this model ({@link #encode}). That drops unknown fields, and with {@link #known} any
 * cosmetic, skin or badge the client doesn't know.
 *
 * @param skin the saved skin's hash, or null for none
 * @param badge the badge id, or null for none
 */
record Outfit(UUID id, String name, List<Equipped> cosmetics, boolean favorite, Instant created, Instant updated, String skin, Integer badge) {
  Outfit {
    cosmetics = List.copyOf(cosmetics);
  }

  /** Reads Outfit fields 1 to 8 (id, name, cosmetics, favourite, created, updated, skin hash, badge id). */
  static Outfit read(Proto p) throws IOException {
    List<Equipped> cosmetics = new ArrayList<>();
    for (byte[] raw : p.all(3)) cosmetics.add(new Equipped(Proto.parse(raw)));
    return new Outfit(p.msg(1).uuid(), p.text(2), cosmetics, p.num(4) != 0, time(p, 5), time(p, 6),
        p.has(7) ? p.text(7) : null, p.has(8) ? (int) p.num(8) : null);
  }

  private static Instant time(Proto p, int field) throws IOException {
    if (!p.has(field)) return null;
    Proto t = p.msg(field);
    return Instant.ofEpochSecond(t.num(1), t.num(2));
  }

  /**
   * Lunar's {@code cbJ}, as protobuf-java writes it: fields in number order, proto3 defaults left out, the optional
   * skin and badge only when set, and every cosmetic with its metadata.
   */
  byte[] encode() {
    Proto.Writer out = Proto.write().bytes(1, Proto.uuid(id));
    if (!name.isEmpty()) out.text(2, name);
    for (Equipped item : cosmetics) out.bytes(3, item.encode());
    if (favorite) out.number(4, 1);
    if (created != null) out.bytes(5, timestamp(created));
    if (updated != null) out.bytes(6, timestamp(updated));
    if (skin != null) out.text(7, skin);
    if (badge != null) out.number(8, badge);
    return out.build();
  }

  private static byte[] timestamp(Instant at) {
    Proto.Writer out = Proto.write();
    if (at.getEpochSecond() != 0) out.number(1, at.getEpochSecond());
    if (at.getNano() != 0) out.number(2, at.getNano());
    return out.build();
  }

  /**
   * What Lunar's model holds after reading this outfit ({@code b.a(Outfit)}): cosmetics missing from the catalog, a
   * skin missing from the saved-skin library and a badge missing from the badge list are left out.
   */
  Outfit known(IntPredicate cosmetic, Predicate<String> knownSkin, IntPredicate knownBadge) {
    List<Equipped> kept = cosmetics.stream().filter(item -> cosmetic.test(item.id)).toList();
    return new Outfit(id, name, kept, favorite, created, updated, skin != null && knownSkin.test(skin) ? skin : null,
        badge != null && knownBadge.test(badge) ? badge : null);
  }

  boolean wears(int cosmetic) {
    return cosmetics.stream().anyMatch(item -> item.id == cosmetic);
  }

  Outfit withCosmetics(List<Equipped> next) {
    return new Outfit(id, name, next, favorite, created, updated, skin, badge);
  }

  Outfit withName(String next) {
    return new Outfit(id, next, cosmetics, favorite, created, updated, skin, badge);
  }

  Outfit withFavorite(boolean next) {
    return new Outfit(id, name, cosmetics, next, created, updated, skin, badge);
  }

  Outfit withSkin(String next) {
    return new Outfit(id, name, cosmetics, favorite, created, updated, next, badge);
  }
}
