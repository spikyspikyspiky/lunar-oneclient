package lunarviewer;

import java.io.*;
import java.util.*;

/** Native BOBJ scalar animation channels; frames are Minecraft ticks, rotations radians. */
final class BobjAnimation {
  static final class Key {
    /** Bezier handles: the left one before this key, the right one after it, each a (frame, value) point. */
    final float frame, value, leftFrame, left, rightFrame, right;
    final String interpolation;

    Key(String[] p) {
      frame = Float.parseFloat(p[1]);
      value = Float.parseFloat(p[2]);
      interpolation = p.length > 3 ? p[3] : "LINEAR";
      leftFrame = p.length == 8 ? Float.parseFloat(p[4]) : 0;
      left = p.length == 8 ? Float.parseFloat(p[5]) : 0;
      rightFrame = p.length == 8 ? Float.parseFloat(p[6]) : 0;
      right = p.length == 8 ? Float.parseFloat(p[7]) : 0;
    }
  }

  /**
   * Lunar's BEZIER interpolation ({@code r.a.a.f.a.b.g$a}), in floats as Lunar computes it: the handles normalised to
   * the segment, their frames clamped to [0, 1], the curve's t solved for the frame fraction, then its value.
   */
  static float bezier(Key a, Key b, float fraction) {
    if (fraction <= 0) return a.value;
    if (fraction >= 1) return b.value;
    float frames = b.frame - a.frame, values = b.value - a.value;
    if (values == 0) values = 1e-5f;
    float x1 = clamp((a.rightFrame - a.frame) / frames), y1 = (a.right - a.value) / values;
    float x2 = clamp((b.leftFrame - a.frame) / frames), y2 = (b.left - a.value) / values;
    float epsilon = Math.max(Math.min(5e-4f, 1 / values * 5e-4f), 1e-5f);
    return curve(0, y1, y2, 1, solve(x1, x2, fraction, epsilon)) * values + a.value;
  }

  private static float clamp(float v) { return Math.max(0, Math.min(1, v)); }

  /** De Casteljau, as Lunar's {@code r.a.b.a.b.bezier}. */
  private static float curve(float p0, float p1, float p2, float p3, float t) {
    float a = p0 + (p1 - p0) * t, b = p1 + (p2 - p1) * t, c = p2 + (p3 - p2) * t, d = a + (b - a) * t, e = b + (c - b) * t;
    return d + (e - d) * t;
  }

  /** The t where the curve's x reaches {@code x} (Lunar's {@code r.a.b.a.b.v}): Newton steps, then bisection. */
  private static float solve(float x1, float x2, float x, float epsilon) {
    float c = 3 * x1, b = 3 * (x2 - x1) - c, a = 1 - c - b, t = x;
    for (int i = 0; i < 8; i++) {
      float error = ((a * t + b) * t + c) * t - x;
      if (Math.abs(error) <= epsilon) return t;
      float slope = (3 * a * t + 2 * b) * t + c;
      if (Math.abs(slope) < 1e-6f || (t -= error / slope) < 0 || t > 1) break;
    }
    float low = 0, high = 1;
    t = x;
    for (int i = 0; i < 64; i++) {
      float error = ((a * t + b) * t + c) * t - x;
      if (Math.abs(error) <= epsilon) return t;
      if (error > 0) high = t;
      else low = t;
      t = (low + high) * .5f;
    }
    return t;
  }

  static final class Channel {
    final List<Key> keys = new ArrayList<>();

    double sample(double frame) {
      if (keys.isEmpty()) return 0;
      int low = 0, high = keys.size();
      while (low < high) {
        int mid = (low + high) >>> 1;
        if (keys.get(mid).frame <= frame) low = mid + 1;
        else high = mid;
      }
      if (low == 0) return keys.get(0).value;
      if (low == keys.size()) return keys.get(low - 1).value;
      Key a = keys.get(low - 1), b = keys.get(low);
      double t = (frame - a.frame) / (b.frame - a.frame);
      switch (a.interpolation) {
        case "CONSTANT":
          return a.value;
        case "BEZIER":
          return bezier(a, b, (float) t);
        default:
          return a.value + (b.value - a.value) * t;
      }
    }
  }

  static final class Action {
    final Map<String, Channel[]> bones = new LinkedHashMap<>();
    double duration;

    double[] sample(String bone, double frame) {
      double[] out = {0, 0, 0, 0, 0, 0, 1, 1, 1};
      fill(bone, frame, out);
      return out;
    }

    /** Overwrites only the channels this action animates; the rest keep their values in {@code out}. */
    void fill(String bone, double frame, double[] out) {
      Channel[] c = bones.get(bone);
      if (c != null) for (int i = 0; i < 9; i++) if (c[i] != null) out[i] = c[i].sample(frame);
    }
  }

  static Map<String, Action> parse(Reader reader) throws IOException {
    return parse(reader, null);
  }

  static Map<String, Action> parse(Reader reader, Set<String> wanted) throws IOException {
    Map<String, Action> actions = new LinkedHashMap<>();
    BufferedReader in = new BufferedReader(reader);
    Action action = null;
    String bone = null;
    Channel channel = null;
    String line;
    int count = 0;
    while ((line = in.readLine()) != null) {
      if (line.length() > 8192 || ++count > 3000000) throw new IOException("BOBJ animation limit");
      String[] p = line.trim().split("\\s+");
      if (p.length < 2) continue;
      switch (p[0]) {
        case "an":
          action = wanted == null || wanted.contains(p[1]) ? new Action() : null;
          if (action != null) actions.put(p[1], action);
          channel = null;
          break;
        case "ao":
          bone = p[1];
          break;
        case "ag":
          if (action != null) {
            int index = Integer.parseInt(p[2]),
                offset =
                    p[1].equals("location")
                        ? 0
                        : p[1].equals("rotation") ? 3 : p[1].equals("scale") ? 6 : -1;
            if (offset < 0 || index < 0 || index > 2 || bone == null)
              throw new IOException("Invalid animation channel");
            channel = new Channel();
            action.bones.computeIfAbsent(bone, k -> new Channel[9])[offset + index] = channel;
          }
          break;
        case "kf":
          if (action != null) {
            if (channel == null || p.length != 3 && p.length != 4 && p.length != 8)
              throw new IOException("Invalid BOBJ keyframe");
            Key key = new Key(p);
            if (!Double.isFinite(key.frame)
                || !Double.isFinite(key.value)
                || !channel.keys.isEmpty()
                    && key.frame < channel.keys.get(channel.keys.size() - 1).frame)
              throw new IOException("Invalid keyframe ordering");
            channel.keys.add(key);
            action.duration = Math.max(action.duration, key.frame);
          }
          break;
        default:
          break;
      }
    }
    return actions;
  }
}
