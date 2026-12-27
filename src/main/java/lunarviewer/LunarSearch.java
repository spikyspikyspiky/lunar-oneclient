package lunarviewer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Lunar's Locker search ({@code le} in index5.js), used by every search box in the Locker. In order:
 * <ol>
 *   <li>items with a field containing the whole query;</li>
 *   <li>then items where every word of the query is in some field (a word of four or more letters ending in one "s"
 *       also matches without it);</li>
 *   <li>only if neither found anything, a fuzzy match on the first field, best first: each word must be in a field or
 *       be close to one of its words (Damerau-Levenshtein, 1 edit for 4-5 letters, 2 above) or appear as a
 *       subsequence within a short span.</li>
 * </ol>
 * The first two keep the list's order (the chosen sort); the fuzzy results are sorted by score, ties in list order.
 */
final class LunarSearch {
  /** Lunar's word separators ({@code ms}). */
  private static final Pattern WORDS = Pattern.compile("[\\s\\-/_.,:;!?()\\[\\]'\"]+");

  private LunarSearch() {}

  static <T> List<T> search(List<T> items, String query, Function<T, List<String>> fields) {
    String whole = query.trim().toLowerCase(Locale.ROOT);
    if (whole.isEmpty()) return items;
    List<String> words = words(whole);
    List<T> contains = new ArrayList<>(), allWords = new ArrayList<>();
    List<List<String>> texts = new ArrayList<>();
    for (T item : items) {
      List<String> lower = fields.apply(item).stream().map(t -> t == null ? "" : t.toLowerCase(Locale.ROOT)).toList();
      texts.add(lower);
      if (lower.stream().anyMatch(t -> t.contains(whole))) contains.add(item);
      else if (!words.isEmpty() && words.stream().allMatch(w -> wordIn(w, lower))) allWords.add(item);
    }
    if (!contains.isEmpty() || !allWords.isEmpty()) {
      contains.addAll(allWords);
      return contains;
    }
    record Scored<T>(T item, double score) {}
    List<Scored<T>> scored = new ArrayList<>();
    for (int i = 0; i < items.size(); i++) {
      double score = score(words, texts.get(i));
      if (score > 0) scored.add(new Scored<>(items.get(i), score));
    }
    scored.sort(Comparator.comparingDouble((Scored<T> s) -> s.score).reversed());  // stable, as JS's sort
    return scored.stream().map(Scored::item).toList();
  }

  private static List<String> words(String text) {
    return Arrays.stream(WORDS.split(text)).filter(w -> !w.isEmpty()).toList();
  }

  /** Lunar's {@code Cs}: the word, or the word without a plural "s", in any field. */
  static boolean wordIn(String word, List<String> texts) {
    String singular = word.length() >= 4 && word.endsWith("s") && !word.endsWith("ss") ? word.substring(0, word.length() - 1) : word;
    return texts.stream().anyMatch(t -> t.contains(word) || t.contains(singular));
  }

  /** Lunar's {@code v1}: the sum of each word's score, 0 if any word scores 0. Fuzzy matching uses the first field. */
  private static double score(List<String> words, List<String> texts) {
    double total = 0;
    for (String word : words) {
      double s = wordIn(word, texts) ? 1 : fuzzy(word, texts.isEmpty() ? "" : texts.get(0));
      if (s == 0) return 0;
      total += s;
    }
    return total;
  }

  /** Lunar's {@code p1}. */
  static double fuzzy(String word, String text) {
    double score = 0;
    if (word.length() > 3) {
      int allowed = word.length() <= 5 ? 1 : 2;
      for (String other : WORDS.split(text, -1)) {
        if (Math.abs(other.length() - word.length()) > allowed) continue;
        int d = distance(word, other);
        if (d <= allowed) score = Math.max(score, 1 - d / (double) word.length());
      }
    }
    double span = subsequence(word, text);
    if (span >= .5) score = Math.max(score, span / 2);
    return score;
  }

  /** Lunar's {@code C1}: optimal-string-alignment Damerau-Levenshtein distance. */
  static int distance(String a, String b) {
    int[][] d = new int[a.length() + 1][b.length() + 1];
    for (int i = 0; i <= a.length(); i++) d[i][0] = i;
    for (int j = 0; j <= b.length(); j++) d[0][j] = j;
    for (int i = 1; i <= a.length(); i++)
      for (int j = 1; j <= b.length(); j++) {
        int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
        d[i][j] = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost);
        if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1))
          d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1);
      }
    return d[a.length()][b.length()];
  }

  /**
   * Lunar's {@code x1}: the word's letters in order in the text, scored by how tight the match is: the word's length
   * over the span from the first complete match's end back to the latest start that still contains it.
   */
  static double subsequence(String word, String text) {
    int matched = 0, end = -1;
    for (int r = 0; r < text.length(); r++)
      if (matched < word.length() && text.charAt(r) == word.charAt(matched) && ++matched == word.length()) {
        end = r;
        break;
      }
    if (end == -1) return 0;
    int back = word.length() - 1, start = end;
    for (int r = end; r >= 0; r--)
      if (text.charAt(r) == word.charAt(back) && --back < 0) {
        start = r;
        break;
      }
    return word.length() / (double) (end - start + 1);
  }
}
