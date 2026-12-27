package lunarviewer;

/** {@link CloseShortcut#commandHeld}: a close request counts as Cmd+W/Cmd+Q on any of the three signals. */
public final class CloseShortcutTest {
  private static void check(boolean value, String message) {
    if (!value) throw new AssertionError(message);
  }

  public static void main(String[] args) {
    check(!CloseShortcut.commandHeld(false, 0, -1), "close button with nothing held closes");
    check(!CloseShortcut.commandHeld(false, -1, -1), "no SDL, never seen: closes");
    check(CloseShortcut.commandHeld(true, 0, -1), "Meta key down");
    check(CloseShortcut.commandHeld(false, 0x0400, -1) && CloseShortcut.commandHeld(false, 0x0800, -1), "SDL left/right GUI");
    check(!CloseShortcut.commandHeld(false, 0x0040, -1), "Ctrl isn't Command");
    // The race: Command already released when runGame checks, but seen in this batch of key events.
    check(CloseShortcut.commandHeld(false, 0, 0) && CloseShortcut.commandHeld(false, 0, CloseShortcut.RECENT_MS - 1), "seen recently");
    check(!CloseShortcut.commandHeld(false, 0, CloseShortcut.RECENT_MS), "seen long ago");
    System.out.println("CloseShortcutTest passed: key buffer, SDL mods, recently seen Command");
  }
}
