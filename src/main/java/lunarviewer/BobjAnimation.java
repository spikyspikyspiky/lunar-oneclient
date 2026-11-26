package lunarviewer;

import java.io.*;
import java.util.*;

/** Native BOBJ scalar animation channels; frames are Minecraft ticks, rotations radians. */
final class BobjAnimation {
  static final class Key {
    final double frame, value, left, right;
    final String interpolation;

    Key(String[] p) {
      frame = Double.parseDouble(p[1]);
      value = Double.parseDouble(p[2]);
      interpolation = p.length > 3 ? p[3] : "LINEAR";
      left = p.length == 8 ? Double.parseDouble(p[5]) : 0;
      right = p.length == 8 ? Double.parseDouble(p[7]) : 0;
    }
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
      double t = (frame - a.frame) / (b.frame - a.frame), s = 1 - t;
      switch (a.interpolation) {
        case "CONSTANT":
          return a.value;
        case "BEZIER":
          return s * s * s * a.value
              + 3 * s * s * t * a.right
              + 3 * s * t * t * b.left
              + t * t * t * b.value;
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
      Channel[] c = bones.get(bone);
      if (c != null) for (int i = 0; i < 9; i++) if (c[i] != null) out[i] = c[i].sample(frame);
      return out;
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
