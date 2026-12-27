package lunarviewer;

/** An in-game account switch is reported once; the boot account and repeats are not. */
public final class AccountWatchTest {
  public static void main(String[] args) {
    AccountWatch watch = new AccountWatch();
    if (watch.changed("0f1e2d3c4b5a49788796a5b4c3d2e1f0"))
      throw new AssertionError("The first session seen is not a change");
    if (watch.changed("0f1e2d3c4b5a49788796a5b4c3d2e1f0"))
      throw new AssertionError("Same account every tick is not a change");
    if (!watch.changed("1a2b3c4d5e6f47819a0b1c2d3e4f5a6b"))
      throw new AssertionError("A new player ID is a change");
    if (watch.changed("1a2b3c4d5e6f47819a0b1c2d3e4f5a6b"))
      throw new AssertionError("A change is reported once");
    if (!watch.changed(null)) throw new AssertionError("Losing the session is a change");
    System.out.println("AccountWatchTest passed: boot account, repeats, switch, signed out");
  }
}
