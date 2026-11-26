package lunarviewer;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public final class LunarJamsTest {
  public static void main(String[] args) throws Exception {
    Path fixture = Paths.get("tests/fixtures/wheel/jams.json");
    if (!Files.exists(fixture)) fixture = Paths.get("lunar-oneclient").resolve(fixture);
    Map<Integer, LunarJams.Jam> jams =
        LunarJams.parseCatalog(
            new JsonParser()
                .parse(new String(Files.readAllBytes(fixture), StandardCharsets.UTF_8)));
    if (jams.size() != 2) throw new AssertionError("Native cached fixture count");
    for (LunarJams.Jam jam : jams.values()) {
      if (jam.id <= 0 || jam.styngrId == null || jam.name.isEmpty() || jam.durationMillis <= 0)
        throw new AssertionError("Native metadata");
      if (!jam.matches(jam.artist.toUpperCase(Locale.ROOT)) || !jam.matches(jam.name))
        throw new AssertionError("Native jam search");
    }
    LunarJams.validatePlayback("https://media.example.test/song.mp3?signature=example");
    for (String bad :
        new String[] {
          "http://media.example.test/song.mp3",
          "https://token@media.example.test/song.mp3",
          "https://media.example.test:8443/song.mp3",
          "file:///tmp/song.mp3",
          "https://media.example.test/song.mp3#fragment"
        }) {
      try {
        LunarJams.validatePlayback(bad);
        throw new AssertionError("Accepted invalid playback URI");
      } catch (java.io.IOException expected) {
      }
    }
    try {
      LunarJams.parseCatalog(new JsonObject());
      throw new AssertionError("Accepted non-catalog");
    } catch (java.io.IOException expected) {
    }
    System.out.println(
        "LunarJamsTest passed: native metadata/search and playback URI validation; no network");
  }
}
