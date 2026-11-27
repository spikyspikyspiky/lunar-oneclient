package lunarviewer;

/** An in-game account switch is reported once; the boot account and repeats are not. */
public final class AccountWatchTest {
  public static void main(String[] args) {
    AccountWatch watch = new AccountWatch();
    if (watch.changed("e9608065857a4ccdafbce6b066a36aac"))
      throw new AssertionError("The first session seen is not a change");
    if (watch.changed("e9608065857a4ccdafbce6b066a36aac"))
      throw new AssertionError("Same account every tick is not a change");
    if (!watch.changed("3b2e9de1cecf4e1299a6deee068f4e6c"))
      throw new AssertionError("A new player ID is a change");
    if (watch.changed("3b2e9de1cecf4e1299a6deee068f4e6c"))
      throw new AssertionError("A change is reported once");
    if (!watch.changed(null)) throw new AssertionError("Losing the session is a change");
    System.out.println("AccountWatchTest passed: boot account, repeats, switch, signed out");
  }
}
