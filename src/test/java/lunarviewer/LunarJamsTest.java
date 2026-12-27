package lunarviewer;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Lunar's jam catalog format, the GetJamPlayback cache rule and the UseEmote wire shape; no network. */
public final class LunarJamsTest {
  private static void check(boolean value, String message) {
    if (!value) throw new AssertionError(message);
  }

  public static void main(String[] args) throws Exception {
    Path fixture = Paths.get("tests/fixtures/wheel/jams.json");
    if (!Files.exists(fixture)) fixture = Paths.get("lunar-oneclient").resolve(fixture);
    Map<Integer, LunarJams.Jam> jams =
        LunarJams.parseCatalog(
            new JsonParser().parse(new String(Files.readAllBytes(fixture), StandardCharsets.UTF_8)));
    check(jams.size() == 2, "catalog count");
    for (LunarJams.Jam jam : jams.values())
      check(jam.id > 0 && !jam.name.isEmpty() && !jam.artist.isEmpty() && jam.durationMillis > 0, "catalog fields");
    // Lunar's codec has no styngrId and every field is optional.
    check(LunarJams.parseCatalog(new JsonParser().parse("[{\"id\":7}]")).get(7).name.isEmpty(), "optional fields");
    try {
      LunarJams.parseCatalog(new JsonObject());
      throw new AssertionError("Accepted non-catalog");
    } catch (java.io.IOException expected) {
    }

    // GetJamPlaybackResponse: url (1), expires_at (2: seconds, nanos); cached until 30 s before expiry.
    long now = 1_000_000_000_000L;
    Proto reply = Proto.parse(Proto.write().text(1, "https://music.example.test/a.mp3")
        .bytes(2, Proto.write().number(1, now / 1000 + 600).number(2, 500_000_000).build()).build());
    LunarJams.Link link = LunarJams.link(reply, now);
    check(link != null && link.url().endsWith("a.mp3") && link.until() == now + 600_000 + 500 - 30_000, "cache expiry");
    Proto soon = Proto.parse(Proto.write().text(1, "https://music.example.test/a.mp3")
        .bytes(2, Proto.write().number(1, now / 1000 + 20).build()).build());
    check(LunarJams.link(soon, now) == null, "a link expiring within 30 s is refused");
    check(LunarJams.link(Proto.parse(Proto.write().text(1, "https://x.test/a").build()), now) == null, "no expiry");
    check(LunarJams.link(Proto.parse(Proto.write().bytes(2, new byte[0]).build()), now) == null, "no URL");

    // UseEmoteRequest: fields 1, 2 and 4 only; zeros stay off the wire; never a client soundtrack (3).
    Proto use = Proto.parse(Locker.useEmote(95, 2, 4));
    check(use.num(1) == 95 && use.num(2) == 2 && use.num(4) == 4 && !use.has(3), "UseEmote fields");
    Proto plain = Proto.parse(Locker.useEmote(95, 0, 0));
    check(!plain.has(2) && !plain.has(3) && !plain.has(4), "UseEmote zeros");
    // Lunar's failure toasts; rate-limited (4) is silent.
    check(Locker.useEmoteFailure(4) == null, "rate limited is silent");
    check("You do not own that emote.".equals(Locker.useEmoteFailure(2)), "not owned");
    check("Invalid emote soundtrack.".equals(Locker.useEmoteFailure(3)), "illegal soundtrack");
    check("Unknown error.".equals(Locker.useEmoteFailure(0)), "unknown");
    System.out.println("LunarJamsTest passed: catalog, GetJamPlayback cache rule, UseEmote fields and failures");
  }
}
