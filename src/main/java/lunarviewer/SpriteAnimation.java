package lunarviewer;

import com.google.gson.*;
import java.io.IOException;

/** Vertical spritesheet timing, including explicit frame sequences and per-frame durations. */
final class SpriteAnimation {
  final int rows;
  private final int[] frames, durations;
  private final int total, time;
  private final boolean listed;
  /** Lunar's clock state ({@code e.b.a}): the position in the frame list and when it last stepped (ms). */
  private int position;
  private long stepped;

  SpriteAnimation(JsonObject animation, int width, int height, int fallbackHeight)
      throws IOException {
    int frameHeight =
        animation != null && animation.has("height")
            ? animation.get("height").getAsInt()
            : fallbackHeight;
    if (frameHeight < 1) throw new IOException("Unknown sprite frame layout");
    // Lunar's frame count (e.i.a.b): the height over the frame height, rounded down, at least 1; the mcmeta's width
    // isn't checked, and each frame is the image's full width and height / count.
    rows = Math.max(1, height / frameHeight);
    int time =
        animation != null && animation.has("frametime") ? animation.get("frametime").getAsInt() : 2;
    JsonArray list =
        animation != null && animation.has("frames") ? animation.getAsJsonArray("frames") : null;
    this.time = time;
    listed = list != null && list.size() > 0;
    int count = list == null || list.size() == 0 ? rows : list.size();
    if (count > 10000) throw new IOException("Oversized animation");
    frames = new int[count];
    durations = new int[count];
    int sum = 0;
    for (int i = 0; i < count; i++) {
      int frame = i, duration = time;
      if (list != null && list.size() > 0) {
        JsonElement e = list.get(i);
        if (e.isJsonObject()) {
          frame = e.getAsJsonObject().get("index").getAsInt();
          if (e.getAsJsonObject().has("time"))
            duration = e.getAsJsonObject().get("time").getAsInt();
        } else frame = e.getAsInt();
      }
      if (frame < 0 || frame >= rows || duration < 1 || duration > 10000)
        throw new IOException("Invalid animation frame");
      frames[i] = frame;
      durations[i] = duration;
      sum += duration;
    }
    total = sum;
  }

  /**
   * Lunar's cosmetic texture clock ({@code e.b.a.uf}), called once per draw (props: once per tick): it steps to the
   * next frame once the shown frame's time, in 50 ms of wall clock, has passed since the last step, so it moves at
   * most one frame per call (slower below 20 calls a second), and the first call steps at once. Lunar looks the time
   * up by the shown frame's number as a list position; so does this. Returns the frame to show.
   */
  int step() {
    long now = System.currentTimeMillis();
    int shown = frames[position], wait = listed && shown < durations.length ? durations[shown] : time;
    if (now - stepped >= wait * 50L) {
      position = (position + 1) % frames.length;
      stepped = now;
    }
    return frames[position];
  }

  /** The frame {@link #step} last chose, without stepping. */
  int current() {
    return frames[position];
  }

  /** The frame at a tick count, looping; badges use it. */
  int frame(int ticks) {
    int phase = Math.floorMod(ticks, total);
    for (int i = 0; i < frames.length; i++) {
      if (phase < durations[i]) return frames[i];
      phase -= durations[i];
    }
    return frames[0];
  }
}
