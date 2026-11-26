package lunarviewer;

import java.nio.file.*;
import java.util.*;
import paulscode.sound.SoundBuffer;

public final class LunarAudioTest {
  private static void check(boolean value, String message) {
    if (!value) throw new AssertionError(message);
  }

  public static void main(String[] args) throws Exception {
    byte[] mp3 = Files.readAllBytes(Paths.get("tests/fixtures/tone.mp3"));
    LunarMp3Codec little = new LunarMp3Codec();
    check(little.initialize(LunarAudio.memory(mp3)), "initialize real MP3");
    SoundBuffer pcm = little.readAll();
    check(
        pcm != null
            && pcm.audioFormat.getChannels() == 2
            && pcm.audioFormat.getSampleRate() == 44100
            && pcm.audioData.length > 10000,
        "decode stereo PCM");
    check(little.endOfStream() && little.read() == null, "end of stream");
    little.cleanup();
    check(!little.initialized(), "cleanup");
    LunarMp3Codec big = new LunarMp3Codec();
    big.reverseByteOrder(true);
    check(big.initialize(LunarAudio.memory(mp3)), "initialize big endian");
    SoundBuffer reversed = big.readAll();
    check(reversed.audioData.length == pcm.audioData.length, "same decoded length");
    for (int i = 0; i < pcm.audioData.length; i += 2)
      check(
          pcm.audioData[i] == reversed.audioData[i + 1]
              && pcm.audioData[i + 1] == reversed.audioData[i],
          "PCM byte order");
    big.cleanup();
    check(
        !little.initialize(LunarAudio.memory(new byte[] {1, 2, 3})) && !little.initialized(),
        "invalid input");
    LunarAudio.validateTrack("https://assets.lunarclientcdn.com/music.mp3");
    for (String url :
        Arrays.asList(
            "http://assets.lunarclientcdn.com/a",
            "https://assets.lunarclientcdn.com.evil.test/a",
            "https://evil.test/a",
            "https://user@assets.lunarclientcdn.com/a",
            "https://assets.lunarclientcdn.com:444/a")) {
      try {
        LunarAudio.validateTrack(url);
        throw new AssertionError("unsafe URL accepted");
      } catch (java.io.IOException expected) {
      }
    }
    LunarAudio.authorizeJamUrl("https://music.example.test/exact.mp3");
    LunarAudio.validateTrack("https://music.example.test/exact.mp3");
    try {
      LunarAudio.validateTrack("https://music.example.test/other.mp3");
      throw new AssertionError("trusted URL broadened to host");
    } catch (java.io.IOException expected) {
    }
    System.out.println(
        "Lunar audio: real stereo MP3, byte order, cleanup and exact-URL trust passed");
  }
}
