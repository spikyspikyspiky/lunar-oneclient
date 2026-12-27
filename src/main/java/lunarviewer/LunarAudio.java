package lunarviewer;

import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;
import java.util.concurrent.*;
import javax.sound.sampled.AudioFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.sound.SoundCategory;
import org.lwjgl.openal.AL10;
import paulscode.sound.ICodec;
import paulscode.sound.SoundBuffer;

/**
 * Emote soundtracks, jam previews and Lunar's sound assets, played on the game's OpenAL context. Sounds are decoded
 * off the client thread (MP3 with JLayer, OGG with paulscode's JOrbis codec) and handed to OpenAL as one buffer, so
 * this works whether Minecraft's own sound system is paulscode (vanilla) or a replacement such as SoundFix, which
 * OneClient ships. Downloads never run on the client thread.
 */
final class LunarAudio {
  private static final ExecutorService loader =
      Executors.newFixedThreadPool(
          2,
          r -> {
            Thread t = new Thread(r, "Lunar audio assets");
            t.setDaemon(true);
            return t;
          });
  private static final Map<UUID, Track> tracks = new HashMap<>();
  private static final Set<String> onceReported = new HashSet<>();
  private static Object world;
  /** Lunar plays emote soundtracks with linear attenuation over 16 blocks. */
  private static final double RANGE = 16;
  /** At most about six minutes of decoded 16-bit stereo sound per track. */
  private static final int MAX_PCM = 64 * 1024 * 1024;

  // OpenAL 1.1 constants (the same in every LWJGL version).
  private static final int AL_FORMAT_MONO16 = 0x1101, AL_FORMAT_STEREO16 = 0x1103, AL_BUFFER = 0x1009,
      AL_GAIN = 0x100A, AL_PITCH = 0x1003, AL_POSITION = 0x1004, AL_LOOPING = 0x1007, AL_SOURCE_RELATIVE = 0x202,
      AL_ROLLOFF_FACTOR = 0x1021, AL_SOURCE_STATE = 0x1010, AL_STOPPED = 0x1014, AL_SEC_OFFSET = 0x1024;

  private static final class Track {
    final String resource;
    final boolean emote;
    final double x, y, z;
    final float gain, pitch;
    final long created = System.currentTimeMillis();
    /** The OpenAL source and buffer once playing, else 0. */
    int source, buffer;
    boolean paused;
    UUID player;
    /** Seconds into the sound at the last tick; a smaller value means it started over (traced for the harness). */
    float offset;

    Track(String resource, boolean emote, double x, double y, double z, float gain, float pitch) {
      this.resource = resource;
      this.emote = emote;
      this.x = x;
      this.y = y;
      this.z = z;
      this.gain = gain;
      this.pitch = pitch;
    }

    /** Emote soundtracks follow their player; previews play in your ears; assets sit where they were played. */
    boolean positional() {
      return player != null || !emote;
    }
  }

  /** Decoded 16-bit little-endian samples ready for OpenAL. */
  record Pcm(byte[] samples, int channels, int rate) {}

  static void playAsset(String resource, double x, double y, double z, float gain, float pitch) {
    start(UUID.randomUUID(), new Track(resource, false, x, y, z, gain, pitch));
  }

  /**
   * An emote's soundtrack, as Lunar's emote manager plays it: only with Play Jams on, from the URL the server sent,
   * at the player's position, at your or others' jam volume, and started again whenever it ends for as long as the
   * emote lasts ({@link #stop} ends it with the emote).
   */
  static void playEmote(UUID player, String url) {
    stop(player);
    if (url == null || url.isEmpty() || !LunarConfig.playJams) return;
    try {
      validateTrack(url);
    } catch (IOException rejected) {
      report("Invalid emote music URL");
      return;
    }
    if (Minecraft.getInstance().world == null
        || Minecraft.getInstance().world.getPlayer(player) == null) return;
    Track track = new Track(url, true, 0, 0, 0, 1, 1);
    track.player = player;
    start(player, track);
  }

  /** A Locker jam preview: at your jam volume, not positional, played once; Lunar ignores Play Jams here. */
  static void playPreview(UUID preview, String url) {
    stop(preview);
    try {
      validateTrack(url);
    } catch (IOException invalid) {
      report("Invalid jam URL");
      return;
    }
    start(preview, new Track(url, true, 0, 0, 0, 1, 1));
  }

  private static void start(UUID id, Track track) {
    if (Minecraft.getInstance().world == null || tracks.size() >= 16) return;
    tracks.put(id, track);
    Object snapshot = Minecraft.getInstance().world;
    loader.execute(
        () -> {
          try {
            Pcm pcm =
                track.emote
                    ? decode(new LunarMp3Codec(), downloadTrack(track.resource))
                    : decode(new paulscode.sound.codecs.CodecJOrbis(), AssetFiles.read(AssetFiles.hash(track.resource), 4 * 1024 * 1024));
            if (track.positional() && pcm.channels() == 2) pcm = mono(pcm);
            Pcm ready = pcm;
            Minecraft.getInstance()
                .executeTask(
                    () -> {
                      if (tracks.get(id) != track || Minecraft.getInstance().world != snapshot) return;
                      // Lunar's emote music starts from the beginning once downloaded (bridge$playMp3FromURL).
                      if (!begin(track, ready)) {
                        tracks.remove(id);
                        report("OpenAL is unavailable for Lunar sounds");
                        return;
                      }
                      if (track.player != null) Viewer.trace("emote soundtrack playing, looped, " + ready.samples().length + " PCM bytes");
                    });
          } catch (Exception failure) {
            Minecraft.getInstance()
                .executeTask(
                    () -> {
                      tracks.remove(id, track);
                      report("Audio asset unavailable (" + failure.getClass().getSimpleName() + ")");
                    });
          }
        });
  }

  /** Decodes a whole MP3 or OGG into 16-bit little-endian PCM. */
  static Pcm decode(ICodec codec, byte[] data) throws IOException {
    if (!codec.initialize(memory(data))) throw new IOException("Undecodable sound");
    try {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      AudioFormat format = null;
      while (!codec.endOfStream()) {
        SoundBuffer chunk = codec.read();
        if (chunk == null) break;
        format = chunk.audioFormat;
        out.write(chunk.audioData);
        if (out.size() > MAX_PCM) throw new IOException("Sound too long");
      }
      if (format == null || format.getSampleSizeInBits() != 16 || format.getChannels() < 1 || format.getChannels() > 2)
        throw new IOException("Unsupported sound format");
      byte[] samples = out.toByteArray();
      if (format.isBigEndian())
        for (int i = 0; i + 1 < samples.length; i += 2) {
          byte b = samples[i];
          samples[i] = samples[i + 1];
          samples[i + 1] = b;
        }
      return new Pcm(samples, format.getChannels(), (int) format.getSampleRate());
    } finally {
      codec.cleanup();
    }
  }

  /** Stereo to mono (the average of both channels): OpenAL only places mono sounds in the world. */
  static Pcm mono(Pcm stereo) {
    byte[] in = stereo.samples(), out = new byte[in.length / 2];
    ByteBuffer src = ByteBuffer.wrap(in).order(ByteOrder.LITTLE_ENDIAN), dst = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN);
    while (src.remaining() >= 4) dst.putShort((short) ((src.getShort() + src.getShort()) / 2));
    return new Pcm(out, 1, stereo.rate());
  }

  /** Creates the track's OpenAL buffer and source and starts it from the beginning. False without OpenAL. */
  private static boolean begin(Track track, Pcm pcm) {
    try {
      AL10.alGetError();
      int buffer = AL10.alGenBuffers();
      ByteBuffer data = ByteBuffer.allocateDirect(pcm.samples().length).order(ByteOrder.nativeOrder());
      data.put(pcm.samples()).flip();
      AL10.alBufferData(buffer, pcm.channels() == 1 ? AL_FORMAT_MONO16 : AL_FORMAT_STEREO16, data, pcm.rate());
      int source = AL10.alGenSources();
      if (AL10.alGetError() != 0) {
        AL10.alDeleteBuffers(buffer);
        return false;
      }
      track.buffer = buffer;
      track.source = source;
      AL10.alSourcei(source, AL_BUFFER, buffer);
      AL10.alSourcef(source, AL_PITCH, track.pitch);
      // Distance is applied in gain() (Lunar's linear 16-block falloff) whatever distance model the context uses.
      AL10.alSourcef(source, AL_ROLLOFF_FACTOR, 0);
      AL10.alSourcei(source, AL_SOURCE_RELATIVE, track.positional() ? 0 : 1);
      AL10.alSourcei(source, AL_LOOPING, track.player != null ? 1 : 0);
      update(track);
      AL10.alSourcePlay(source);
      return AL10.alGetError() == 0;
    } catch (RuntimeException | LinkageError unavailable) {
      return false;
    }
  }

  static void tick() {
    Object current = Minecraft.getInstance().world;
    if (world != current) {
      clear();
      world = current;
    }
    if (current == null) return;
    boolean paused = Minecraft.getInstance().isPaused();
    Iterator<Map.Entry<UUID, Track>> iterator = tracks.entrySet().iterator();
    while (iterator.hasNext()) {
      Track track = iterator.next().getValue();
      if (track.player != null && Minecraft.getInstance().world.getPlayer(track.player) == null) {
        release(track);
        iterator.remove();
        continue;
      }
      if (track.source == 0) {
        if (!track.emote && System.currentTimeMillis() - track.created > 20000) iterator.remove();
        continue;
      }
      update(track);
      if (track.player != null) {
        float offset = AL10.alGetSourcef(track.source, AL_SEC_OFFSET);
        if (offset < track.offset - 1) Viewer.trace("emote soundtrack started over");
        track.offset = offset;
      }
      // Lunar's emote music plays on through a singleplayer pause; its other sounds pause.
      if (!track.emote && paused != track.paused) {
        if (paused) AL10.alSourcePause(track.source);
        else AL10.alSourcePlay(track.source);
        track.paused = paused;
      }
      // Emote soundtracks loop (AL_LOOPING) until the emote stops; everything else ends with its sound.
      if (!track.paused && AL10.alGetSourcei(track.source, AL_SOURCE_STATE) == AL_STOPPED) {
        release(track);
        iterator.remove();
      }
    }
  }

  static void stop(UUID player) {
    Track old = tracks.remove(player);
    if (old != null) release(old);
  }

  static void clear() {
    for (UUID id : new ArrayList<>(tracks.keySet())) stop(id);
    world = null;
  }

  private static void release(Track track) {
    if (track.source == 0) return;
    try {
      AL10.alSourceStop(track.source);
      AL10.alDeleteSources(track.source);
      AL10.alDeleteBuffers(track.buffer);
    } catch (RuntimeException | LinkageError ignored) {
    }
    track.source = track.buffer = 0;
  }

  /** Gain (volume setting and distance) and position for this tick. */
  private static void update(Track track) {
    double x = track.x, y = track.y, z = track.z, falloff = 1;
    Minecraft mc = Minecraft.getInstance();
    if (track.player != null && mc.world != null) {
      net.minecraft.entity.living.player.PlayerEntity player = mc.world.getPlayer(track.player);
      if (player != null) {
        x = player.x;
        y = player.y;
        z = player.z;
      }
      net.minecraft.entity.Entity camera = mc.getCamera();
      if (camera != null) falloff = Math.max(0, 1 - Math.sqrt(sq(camera.x - x) + sq(camera.y - y) + sq(camera.z - z)) / RANGE);
    }
    if (track.positional()) AL10.alSource3f(track.source, AL_POSITION, (float) x, (float) y, (float) z);
    else AL10.alSource3f(track.source, AL_POSITION, 0, 0, 0);
    AL10.alSourcef(track.source, AL_GAIN, (float) (gain(track) * falloff));
  }

  private static double sq(double d) {
    return d * d;
  }

  private static float gain(Track track) {
    float category =
        track.emote
            ? (track.player == null
                    || track.player.equals(
                        Minecraft.getInstance().getSession().getProfile().getId())
                ? LunarConfig.ownVolume / 100f
                : LunarConfig.otherVolume / 100f)
            : Minecraft.getInstance().options.getSoundCategoryVolume(SoundCategory.PLAYERS);
    return Math.max(0, Math.min(1, (track.player != null && !LunarConfig.playJams ? 0 : 1) * track.gain * category));
  }

  /**
   * The soundtrack URLs Lunar's server sends are played as they are; this only refuses what isn't a web URL with a
   * host, or carries credentials.
   */
  static URI validateTrack(String value) throws IOException {
    try {
      URI uri = new URI(value);
      String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
      if (!scheme.equals("https") && !scheme.equals("http") || uri.getHost() == null || uri.getUserInfo() != null)
        throw new IOException("Invalid music URL");
      return uri;
    } catch (URISyntaxException failure) {
      throw new IOException("Invalid music URL");
    }
  }

  private static byte[] downloadTrack(String value) throws IOException {
    // Lunar streams jams with paulscode's URL.openStream, so Java's own User-Agent goes out; no header is set here.
    return Http.get(validateTrack(value).toString()).bytes(16 * 1024 * 1024);
  }

  static URL memory(byte[] bytes) throws MalformedURLException {
    return memory(bytes, 0);
  }

  /** An in-memory URL for the codecs; {@code skipMillis} tells LunarMp3Codec where to start. */
  static URL memory(byte[] bytes, long skipMillis) throws MalformedURLException {
    return new URL(
        null,
        "lunar-audio:memory" + (skipMillis > 0 ? "?skip=" + skipMillis : ""),
        new URLStreamHandler() {
          protected URLConnection openConnection(URL url) {
            return new URLConnection(url) {
              public void connect() {}

              public InputStream getInputStream() {
                return new ByteArrayInputStream(bytes);
              }
            };
          }
        });
  }

  private static void report(String message) {
    if (onceReported.add(message)) Viewer.LOG.warn("" + message);
  }
}
