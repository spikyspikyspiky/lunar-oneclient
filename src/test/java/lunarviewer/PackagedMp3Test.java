package lunarviewer;

import java.nio.file.*;

/** Decodes MP3 through the codec and the bundled JLayer library. */
public class PackagedMp3Test {
  public static void main(String[] args) throws Exception {
    Class<?> type = Class.forName("lunarviewer.LunarMp3Codec");
    Object codec = type.getConstructor().newInstance();
    if (!(Boolean)
        type.getMethod("initialize", java.net.URL.class)
            .invoke(codec, Paths.get("tests/fixtures/tone.mp3").toUri().toURL()))
      throw new AssertionError("packaged MP3 decoder failed");
    Object buffer = type.getMethod("readAll").invoke(codec);
    byte[] pcm = (byte[]) buffer.getClass().getField("audioData").get(buffer);
    if (pcm.length < 10000) throw new AssertionError("packaged PCM too short");
    type.getMethod("cleanup").invoke(codec);
    Class.forName("javazoom.jl.decoder.Decoder");
    System.out.println("Nested JLayer decoded " + pcm.length + " PCM bytes");
  }
}
