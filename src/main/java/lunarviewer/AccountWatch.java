package lunarviewer;

import java.util.Objects;

/** Tracks the signed-in session's player ID and reports when OneClient swaps it at runtime. */
final class AccountWatch {
  private boolean seen;
  private String current;

  /** True when {@code playerId} differs from the previous call's; the first call only records it. */
  boolean changed(String playerId) {
    if (seen && Objects.equals(current, playerId)) return false;
    boolean changed = seen;
    seen = true;
    current = playerId;
    return changed;
  }
}
