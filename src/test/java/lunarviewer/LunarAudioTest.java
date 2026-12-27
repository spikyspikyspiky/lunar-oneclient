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
    // A late emote starts its music partway in: 100 ms at 44.1 kHz stereo 16-bit is 17640 bytes. The skip is
    // in whole 26 ms frames, and the encoder's info frame and the bit reservoir can cost a frame or two more.
    LunarMp3Codec late = new LunarMp3Codec();
    check(late.initialize(LunarAudio.memory(mp3, 100)), "initialize with a skip");
    int skipped = pcm.audioData.length - late.readAll().audioData.length;
    check(skipped >= 17640 && skipped <= 17640 + 3 * 4608, "skip 100 ms of music, skipped " + skipped + " bytes");
    late.cleanup();
    check(
        !little.initialize(LunarAudio.memory(new byte[] {1, 2, 3})) && !little.initialized(),
        "invalid input");
    // Whole-file decode for OpenAL, and the mono mix positional sounds need.
    LunarAudio.Pcm decoded = LunarAudio.decode(new LunarMp3Codec(), mp3);
    check(decoded.channels() == 2 && decoded.rate() == 44100 && decoded.samples().length == pcm.audioData.length, "decode to PCM");
    LunarAudio.Pcm mono = LunarAudio.mono(new LunarAudio.Pcm(new byte[] {10, 0, 30, 0, -2, -1, -4, -1}, 2, 44100));
    check(mono.channels() == 1 && Arrays.equals(mono.samples(), new byte[] {20, 0, -3, -1}), "stereo to mono");
    // Lunar plays whatever soundtrack URL its server sends; only non-web URLs and credentials are refused.
    LunarAudio.validateTrack("https://assets.lunarclientcdn.com/music.mp3");
    LunarAudio.validateTrack("https://music.example.test/exact.mp3?signature=x");
    for (String url : Arrays.asList("file:///tmp/a.mp3", "https://user@music.example.test/a", "jar:https://x.test/a!/b")) {
      try {
        LunarAudio.validateTrack(url);
        throw new AssertionError("unsafe URL accepted: " + url);
      } catch (java.io.IOException expected) {
      }
    }
    System.out.println(
        "Lunar audio: real stereo MP3, byte order, cleanup and URL checks passed");
  }
}
