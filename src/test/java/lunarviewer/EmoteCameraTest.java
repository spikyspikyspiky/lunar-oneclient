package lunarviewer;

/** Lunar's emote camera flag, as seen side by side in real Lunar 1.8.9 (stage 1). */
public final class EmoteCameraTest {
  private static void check(boolean ok, String what) {
    if (!ok) throw new AssertionError(what);
  }

  public static void main(String[] args) {
    // First person: start forces third person behind, stop returns.
    check(EmoteCamera.onStart(0, false, false) == 1, "start in first person goes to third person");
    check(EmoteCamera.onStop(1) == 0, "stop returns to first person");
    // Already in F5 (behind or front): left alone, and the stop doesn't touch it either.
    check(EmoteCamera.onStart(1, false, false) == 1 && EmoteCamera.onStop(1) == 1, "F5 behind stays");
    check(EmoteCamera.onStart(2, false, false) == 2 && EmoteCamera.onStop(2) == 2, "F5 front stays");
    // Sneaking start (refused anyway) doesn't switch.
    check(EmoteCamera.onStart(0, true, false) == 0 && EmoteCamera.onStop(0) == 0, "sneaking doesn't switch");
    // Chained emote: the forced flag is cleared, so the final stop stays in third person.
    int p = EmoteCamera.onStart(0, false, false);
    p = EmoteCamera.onStart(p, false, true);
    check(EmoteCamera.onStop(p) == 1, "chained emotes stay in third person");
    // The player changed view during the emote: the stop still returns to first person, as Lunar does.
    EmoteCamera.onStart(0, false, false);
    check(EmoteCamera.onStop(2) == 0, "a forced view is restored even after F5 cycling");
    check(Locker.emoteTitle("get_griddy").equals("Get Griddy") && Locker.emoteTitle("67").equals("67"), "emote titles");
    System.out.println("EmoteCameraTest passed: forced F5, restore, F5 kept, chained");
  }
}
