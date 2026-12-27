package lunarviewer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * Differences, grouped by comparison and kind. Each kind keeps its count and the smallest failing example (by the
 * asset's size, so the minimal reproduction is listed), and each comparison counts the assets it ran over.
 */
final class DiffReport {
  private record Example(String asset, long size, String detail) {}

  private static final class Kind {
    int count;
    final Set<String> assets = new TreeSet<>();
    Example smallest;
  }

  private final Map<String, Map<String, Kind>> kinds = new TreeMap<>();
  private final Map<String, int[]> coverage = new LinkedHashMap<>(); // {assets compared, samples, assets failed}
  private final Map<String, List<String>> notes = new LinkedHashMap<>();

  /** Starts a comparison so it is listed even when nothing differs. */
  void begin(String comparison) {
    coverage.putIfAbsent(comparison, new int[3]);
  }

  void covered(String comparison, int samples) {
    int[] c = coverage.computeIfAbsent(comparison, k -> new int[3]);
    c[0]++;
    c[1] += samples;
  }

  void note(String comparison, String text) {
    notes.computeIfAbsent(comparison, k -> new ArrayList<>()).add(text);
  }

  private final Map<String, Map<String, Integer>> tallies = new LinkedHashMap<>();

  /** Counts something left out of a comparison, listed as one line per label. */
  void tally(String comparison, String label) {
    tallies.computeIfAbsent(comparison, k -> new LinkedHashMap<>()).merge(label, 1, Integer::sum);
  }

  /**
   * A documented difference left unported (it looks like a Lunar bug, pending a decision): matching differences are
   * listed apart under its reason and don't count against the run.
   */
  private record Expected(String comparison, String kind, java.util.function.BiPredicate<String, String> matches, String why) {}

  private final List<Expected> expected = new ArrayList<>();
  private final Map<Expected, List<String>> expectedSeen = new LinkedHashMap<>();

  /** Declares an expected difference: in {@code comparison}, kinds starting with {@code kind}, where {@code matches(asset, detail)}. */
  void expect(String comparison, String kind, java.util.function.BiPredicate<String, String> matches, String why) {
    Expected e = new Expected(comparison, kind, matches, why);
    expected.add(e);
    expectedSeen.put(e, new ArrayList<>());
  }

  /** Records a difference; false when it was an expected one (listed apart, not counted). */
  boolean differ(String comparison, String kind, String asset, long size, String detail) {
    for (Expected e : expected)
      if (e.comparison.equals(comparison) && kind.startsWith(e.kind) && e.matches.test(asset, detail)) {
        expectedSeen.get(e).add(asset + ": " + detail);
        return false;
      }
    Kind k = kinds.computeIfAbsent(comparison, x -> new TreeMap<>()).computeIfAbsent(kind, x -> new Kind());
    k.count++;
    if (k.assets.add(asset) && k.assets.size() == 1) coverage.computeIfAbsent(comparison, x -> new int[3])[2]++;
    if (k.smallest == null || size < k.smallest.size) k.smallest = new Example(asset, size, detail);
    return true;
  }

  int total() {
    int n = 0;
    for (Map<String, Kind> m : kinds.values()) for (Kind k : m.values()) n += k.count;
    return n;
  }

  String render() {
    StringBuilder s = new StringBuilder("# Lunar differential report\n\n## Coverage\n\n| Comparison | Assets | Samples | Differences |\n|---|---|---|---|\n");
    for (Map.Entry<String, int[]> e : coverage.entrySet()) {
      int n = 0;
      for (Kind k : kinds.getOrDefault(e.getKey(), Map.of()).values()) n += k.count;
      s.append("| ").append(e.getKey()).append(" | ").append(e.getValue()[0]).append(" | ").append(e.getValue()[1])
          .append(" | ").append(n).append(" |\n");
    }
    for (Map.Entry<String, Map<String, Integer>> e : tallies.entrySet())
      for (Map.Entry<String, Integer> t : e.getValue().entrySet())
        note(e.getKey(), t.getKey() + ": " + t.getValue());
    tallies.clear();
    for (Map.Entry<String, List<String>> e : notes.entrySet()) {
      s.append("\n### ").append(e.getKey()).append(" notes\n\n");
      for (String n : e.getValue()) s.append("- ").append(n).append('\n');
    }
    if (!expected.isEmpty()) {
      s.append("\n## Expected differences (documented, not ported; they don't fail the run)\n");
      for (Map.Entry<Expected, List<String>> e : expectedSeen.entrySet()) {
        List<String> seen = e.getValue();
        s.append("\n- **").append(e.getKey().comparison).append(", ").append(e.getKey().kind).append("**: ").append(e.getKey().why)
            .append("\n  - ").append(seen.isEmpty() ? "not seen this run" : seen.size() + " samples; first: " + seen.get(0)).append('\n');
      }
    }
    s.append("\n## Differences\n");
    if (kinds.isEmpty()) s.append("\nNone.\n");
    for (Map.Entry<String, Map<String, Kind>> e : kinds.entrySet()) {
      s.append("\n### ").append(e.getKey()).append("\n");
      for (Map.Entry<String, Kind> k : e.getValue().entrySet()) {
        Kind v = k.getValue();
        s.append("\n- **").append(k.getKey()).append("**: ").append(v.count).append(" samples in ").append(v.assets.size())
            .append(" assets. Smallest: `").append(v.smallest.asset).append("`: ").append(v.smallest.detail).append('\n');
        List<String> some = new ArrayList<>(v.assets);
        if (some.size() > 1)
          s.append("  - also: ").append(String.join(", ", some.subList(0, Math.min(8, some.size())))).append(some.size() > 8 ? ", ..." : "").append('\n');
      }
    }
    return s.toString();
  }

  void write(Path file) throws IOException {
    Files.createDirectories(file.getParent());
    Files.writeString(file, render(), StandardCharsets.UTF_8);
  }
}
