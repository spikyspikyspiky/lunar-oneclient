package lunarviewer;

import com.google.gson.*;
import java.lang.reflect.*;
import java.util.*;

/**
 * Cosmetic texture animation: every {@code .mcmeta} in the catalog read by 1.8's {@code AnimationMetadataSection}
 * (from Lunar's bake), its frame count by Lunar's texture component ({@code e.i.a.b}) and its frames by Lunar's
 * clock ({@code e.b.a.uf}, driven through a scripted sequence of draws) against {@link SpriteAnimation}.
 */
final class DiffSprite {
  static final String NAME = "Texture animation (frame count and frame per draw)";
  private final Object serializer;
  private final Method deserialize, frameCount, step, getFrame, frameTime, framesListed;
  private final Constructor<?> imageNew;
  private final Class<?> clock;

  DiffSprite(DiffLunar l) {
    Class<?> ser = l.type("net.minecraft.client.resources.data.AnimationMetadataSectionSerializer");
    serializer = DiffLunar.create(DiffLunar.constructor(ser));
    Class<?> gsonContext = l.type("com.google.gson.JsonDeserializationContext"), element = l.type("com.google.gson.JsonElement");
    deserialize = DiffLunar.method(ser, "deserialize", element, Type.class, gsonContext);
    Class<?> image = l.type("com.moonsworth.lunar.c.f.h.m.f"), section = l.type("com.moonsworth.lunar.c.f.i.a.b");
    imageNew = DiffLunar.constructor(image, boolean.class, boolean.class, section, l.type("com.moonsworth.lunar.c.f.i.a.c"),
        int.class, int.class, int.class, l.type("com.moonsworth.lunar.c.f.h.m.c"), int[].class, String.class);
    frameCount = DiffLunar.method(l.type("e.i.a"), "b", image);
    clock = l.type("e.b.a");
    step = DiffLunar.method(clock, "uf");
    getFrame = DiffLunar.method(clock, "getFrame");
    frameTime = DiffLunar.method(section, "bridge$getFrameTime");
    framesListed = DiffLunar.method(section, "bridge$getFrameCount");
    this.lunar = l;
  }

  private final DiffLunar lunar;

  /** Width and height from a WebP or PNG header, or null. */
  static int[] dimensions(byte[] b) {
    if (b.length >= 24 && b[0] == (byte) 0x89 && b[1] == 'P')
      return new int[] {((b[16] & 255) << 24) | ((b[17] & 255) << 16) | ((b[18] & 255) << 8) | (b[19] & 255),
          ((b[20] & 255) << 24) | ((b[21] & 255) << 16) | ((b[22] & 255) << 8) | (b[23] & 255)};
    if (b.length < 30 || b[0] != 'R' || b[8] != 'W') return null;
    String chunk = new String(b, 12, 4, java.nio.charset.StandardCharsets.US_ASCII);
    switch (chunk) {
      case "VP8 ":
        return new int[] {((b[26] & 255) | (b[27] & 255) << 8) & 0x3fff, ((b[28] & 255) | (b[29] & 255) << 8) & 0x3fff};
      case "VP8L": {
        int bits = (b[21] & 255) | (b[22] & 255) << 8 | (b[23] & 255) << 16 | (b[24] & 255) << 24;
        return new int[] {(bits & 0x3fff) + 1, ((bits >> 14) & 0x3fff) + 1};
      }
      case "VP8X":
        return new int[] {((b[24] & 255) | (b[25] & 255) << 8 | (b[26] & 255) << 16) + 1,
            ((b[27] & 255) | (b[28] & 255) << 8 | (b[29] & 255) << 16) + 1};
      default:
        return null;
    }
  }

  /** The draw gaps (ms) the clocks are driven through: steady frames, hitches, and bursts. */
  private static final int[] GAPS = {17, 17, 17, 17, 233, 17, 51, 17, 17, 401, 9, 9, 17, 17, 17, 117, 17};

  /**
   * Compares one texture; {@code defaultHeight} is the frame height the mod assumes for this cosmetic kind when the
   * mcmeta gives none.
   */
  int compare(String asset, String mcmeta, int width, int height, int defaultHeight, DiffReport report) throws Exception {
    JsonObject meta = JsonParser.parseString(mcmeta).getAsJsonObject();
    JsonObject animation = meta.has("animation") ? meta.getAsJsonObject("animation") : null;
    if (animation == null) return 0;
    Object lunarJson = DiffLunar.call(DiffLunar.method(lunar.type("com.google.gson.JsonParser"), "parseString", String.class), null,
        animation.toString());
    Object section;
    try {
      section = DiffLunar.call(deserialize, serializer, lunarJson, null, null);
    } catch (RuntimeException e) {
      report.differ(NAME, "1.8 rejects the mcmeta", asset, mcmeta.length(), String.valueOf(e));
      return 0;
    }
    Object image = DiffLunar.create(imageNew, false, false, section, null, width, height, height, null, null, asset);
    int lunarFrames = (int) DiffLunar.call(frameCount, null, image);
    SpriteAnimation mod;
    try {
      mod = new SpriteAnimation(animation, width, height, defaultHeight);
    } catch (Exception e) {
      report.differ(NAME, "mod rejects a texture Lunar animates", asset, mcmeta.length(),
          width + "x" + height + ", mcmeta " + animation + ": " + e.getMessage());
      return 0;
    }
    int listed = (int) DiffLunar.call(framesListed, section);
    if (listed == 0 && lunarFrames != mod.rows)
      report.differ(NAME, "frame count", asset, mcmeta.length(), width + "x" + height + " " + animation + ": Lunar "
          + lunarFrames + ", mod " + mod.rows + " (mod default frame height " + defaultHeight + ")");
    // Lunar's clock, made without its constructor (which uploads the frames), fields as the constructor sets them.
    Object c = DiffLunar.allocate(clock);
    DiffLunar.set(c, "KA", section);
    DiffLunar.set(c, "KC", DiffLunar.call(frameTime, section));
    DiffLunar.set(c, "KD", listed > 0);
    DiffLunar.set(c, "KE", listed);
    DiffLunar.set(c, "frameCount", listed > 0 ? listed : lunarFrames);
    Field stepped = SpriteAnimation.class.getDeclaredField("stepped");
    stepped.setAccessible(true);
    long lunarLast = 0, modLast = 0, now = 1_000_000;
    int samples = 0;
    for (int i = 0; i < 400; i++) {
      now += GAPS[i % GAPS.length];
      // Both clocks read the wall clock; give each the elapsed time this draw would see.
      long real = System.currentTimeMillis();
      DiffLunar.set(c, "lastUpdated", lunarLast == 0 ? 0L : real - (now - lunarLast));
      long before = (long) DiffLunar.get(c, "lastUpdated");
      DiffLunar.call(step, c);
      if ((long) DiffLunar.get(c, "lastUpdated") != before) lunarLast = now;
      stepped.setLong(mod, modLast == 0 ? 0L : System.currentTimeMillis() - (now - modLast));
      long modBefore = stepped.getLong(mod);
      int mf = mod.step();
      if (stepped.getLong(mod) != modBefore) modLast = now;
      int lf = (int) DiffLunar.call(getFrame, c);
      samples++;
      if (lf != mf) {
        report.differ(NAME, "frame", asset, mcmeta.length(), "draw " + i + " (" + animation + "): Lunar frame " + lf + ", mod " + mf);
        break;
      }
    }
    return samples;
  }
}
