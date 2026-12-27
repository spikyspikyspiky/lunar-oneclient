package lunarviewer;

import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One worn cosmetic as Lunar keeps it ({@code v.b.d}): the cosmetic id and its metadata Struct, EquippedCosmetic
 * fields 1 and 2. Lunar reads every setting from the metadata ({@link CosmeticSettings}) and nothing else. That holds
 * for your outfits and for other players' pushes: it never reads fields 3 to 10, so the mod doesn't either.
 */
final class Equipped {
  final int id;
  /** The metadata Struct in wire order: the settings' keys plus the GEK model's options. */
  final Map<String, Object> options;
  final CosmeticSettings settings;

  Equipped(int id, Map<String, ?> options) {
    this.id = id;
    this.options = Collections.unmodifiableMap(new LinkedHashMap<>(options));
    this.settings = CosmeticSettings.read(this.options);
  }

  Equipped(Proto p) {
    this((int) p.num(1), metadata(p));
  }

  private static Map<String, Object> metadata(Proto p) {
    try {
      return p.msg(2).struct();
    } catch (IOException error) {
      throw new IllegalArgumentException("Invalid equipment options", error);
    }
  }

  /** A cosmetic with nothing set, as Lunar's toggleCosmetic starts one. */
  static Equipped fresh(int id) {
    return new Equipped(id, Map.of());
  }

  Equipped with(CosmeticSettings next) {
    return new Equipped(id, next.writeTo(options));
  }

  /** With metadata entry {@code key} set to {@code value}, or removed when {@code value} is null. */
  Equipped withOption(String key, Object value) {
    Map<String, Object> next = new LinkedHashMap<>(options);
    if (value == null) next.remove(key);
    else next.put(key, value);
    return new Equipped(id, next);
  }

  /**
   * Lunar's EquippedCosmetic ({@code v.b.d.cah}): the id, then the metadata with the settings written back in, which
   * Lunar always sets, even when empty. Writing back normalises a stored {@code showOverChestplate: true} to false,
   * as Lunar does.
   */
  byte[] encode() {
    return Proto.write().number(1, id).bytes(2, Proto.struct(settings.writeTo(options))).build();
  }
}
