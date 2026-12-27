package lunarviewer;

import java.io.*;
import java.net.URL;
import javax.sound.sampled.AudioFormat;
import javazoom.jl.decoder.*;
import paulscode.sound.*;

/** Streaming MP3 decoding inside Minecraft's existing sound engine. No native decoder required. */
public final class LunarMp3Codec implements ICodec {
  private Bitstream stream;
  private Decoder decoder;
  private AudioFormat format;
  private SoundBuffer first;
  private boolean ended, reverse;
  private long samples;

  public void reverseByteOrder(boolean value) {
    reverse = value;
  }

  public boolean initialize(URL url) {
    cleanup();
    ended = false;
    samples = 0;
    try {
      stream = new Bitstream(new BufferedInputStream(url.openStream()));
      decoder = new Decoder();
      skip(url.getQuery());
      first = decode();
      if (first == null) {
        cleanup();
        return false;
      }
      return true;
    } catch (Exception failure) {
      cleanup();
      return false;
    }
  }

  /** Skips whole frames for a {@code skip=<ms>} query (LunarAudio.memory), without decoding them. */
  private void skip(String query) throws BitstreamException {
    if (query == null || !query.startsWith("skip=")) return;
    double remaining = Long.parseLong(query.substring(5));
    Header header;
    while (remaining > 0 && (header = stream.readFrame()) != null) {
      remaining -= header.ms_per_frame();
      stream.closeFrame();
    }
  }

  public boolean initialized() {
    return stream != null && format != null;
  }

  public boolean endOfStream() {
    return ended && first == null;
  }

  public AudioFormat getAudioFormat() {
    return format;
  }

  public SoundBuffer read() {
    if (first != null) {
      SoundBuffer result = first;
      first = null;
      return result;
    }
    if (ended || stream == null) return null;
    try {
      return decode();
    } catch (Exception failure) {
      ended = true;
      return null;
    }
  }

  private SoundBuffer decode() throws JavaLayerException {
    Header header = stream.readFrame();
    if (header == null) {
      ended = true;
      return null;
    }
    try {
      SampleBuffer out = (SampleBuffer) decoder.decodeFrame(header, stream);
      AudioFormat current =
          new AudioFormat(out.getSampleFrequency(), 16, out.getChannelCount(), true, reverse);
      if (format == null) format = current;
      else if (!format.matches(current)) throw new IllegalArgumentException("MP3 format changed");
      int count = out.getBufferLength();
      samples += count;
      if (samples > 600L * out.getSampleFrequency() * out.getChannelCount()) {
        ended = true;
        return null;
      }
      byte[] bytes = new byte[count * 2];
      short[] pcm = out.getBuffer();
      for (int i = 0; i < count; i++) {
        bytes[i * 2 + (reverse ? 1 : 0)] = (byte) pcm[i];
        bytes[i * 2 + (reverse ? 0 : 1)] = (byte) (pcm[i] >>> 8);
      }
      return new SoundBuffer(bytes, format);
    } finally {
      stream.closeFrame();
    }
  }

  public SoundBuffer readAll() {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    SoundBuffer buffer;
    while ((buffer = read()) != null) {
      if (bytes.size() + buffer.audioData.length > 64 * 1024 * 1024) {
        ended = true;
        return null;
      }
      bytes.write(buffer.audioData, 0, buffer.audioData.length);
    }
    return format == null ? null : new SoundBuffer(bytes.toByteArray(), format);
  }

  public void cleanup() {
    if (stream != null)
      try {
        stream.close();
      } catch (BitstreamException ignored) {
      }
    stream = null;
    decoder = null;
    first = null;
    format = null;
    ended = true;
  }
}
