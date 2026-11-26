package lunarviewer;

import java.io.*;
import java.lang.reflect.Field;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.*;
import paulscode.sound.*;

/**
 * Uses the game's sound system, master volume and output device; downloads never run on its thread.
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
  private static SoundSystem system;
  private static Object world;
  private static boolean codecRegistered;
  private static final Map<String, Long> trustedJamUrls = new ConcurrentHashMap<>();

  private static final class Track {
    final String source = "lunarviewer_" + UUID.randomUUID();
    final String resource;
    final boolean emote;
    final double x, y, z;
    final float gain, pitch;
    final long created = System.currentTimeMillis();
    boolean started, paused, jam;
    UUID player;
    long startedAt;

    Track(String resource, boolean emote, double x, double y, double z, float gain, float pitch) {
      this.resource = resource;
      this.emote = emote;
      this.x = x;
      this.y = y;
      this.z = z;
      this.gain = gain;
      this.pitch = pitch;
    }
  }

  static void playAsset(String resource, double x, double y, double z, float gain, float pitch) {
    start(UUID.randomUUID(), new Track(resource, false, x, y, z, gain, pitch));
  }

  static void playEmote(UUID player, String url, boolean jam) {
    stop(player);
    if (url == null || url.isEmpty() || jam && !LunarConfig.playJams) return;
    try {
      validateTrack(url);
    } catch (IOException rejected) {
      report("Unsupported emote music host");
      return;
    }
    if (Minecraft.getMinecraft().theWorld == null
        || Minecraft.getMinecraft().theWorld.getPlayerEntityByUUID(player) == null) return;
    Track track = new Track(url, true, 0, 0, 0, 1, 1);
    track.jam = jam;
    track.player = player;
    start(player, track);
  }

  static void playPreview(UUID preview, String url) {
    stop(preview);
    if (!LunarConfig.playJams) return;
    try {
      validateTrack(url);
    } catch (IOException invalid) {
      report("Unsupported jam music host");
      return;
    }
    Track track = new Track(url, true, 0, 0, 0, 1, 1);
    track.jam = true;
    start(preview, track);
  }

  private static void start(UUID id, Track track) {
    if (Minecraft.getMinecraft().theWorld == null || tracks.size() >= 16) return;
    soundSystem();
    tracks.put(id, track);
    Object snapshot = Minecraft.getMinecraft().theWorld;
    loader.execute(
        () -> {
          try {
            byte[] data =
                track.emote
                    ? downloadTrack(track.resource)
                    : AssetFiles.read(AssetFiles.hash(track.resource), 4 * 1024 * 1024);
            URL memory = memory(data);
            Minecraft.getMinecraft()
                .addScheduledTask(
                    () -> {
                      if (tracks.get(id) != track || Minecraft.getMinecraft().theWorld != snapshot)
                        return;
                      SoundSystem sound = soundSystem();
                      if (tracks.get(id) != track) return;
                      if (sound == null) {
                        tracks.remove(id);
                        report("Minecraft sound engine is unavailable");
                        return;
                      }
                      String file = track.source + (track.emote ? ".mp3" : ".ogg");
                      sound.newStreamingSource(
                          false,
                          track.source,
                          memory,
                          file,
                          false,
                          (float) track.x,
                          (float) track.y,
                          (float) track.z,
                          track.player == null
                              ? SoundSystemConfig.ATTENUATION_NONE
                              : SoundSystemConfig.ATTENUATION_LINEAR,
                          16);
                      sound.setVolume(track.source, gain(track));
                      sound.setPitch(track.source, track.pitch);
                      position(sound, track);
                      sound.play(track.source);
                      track.started = true;
                      track.startedAt = System.currentTimeMillis();
                    });
          } catch (Exception failure) {
            Minecraft.getMinecraft()
                .addScheduledTask(
                    () -> {
                      tracks.remove(id, track);
                      report(
                          "Audio asset unavailable (" + failure.getClass().getSimpleName() + ")");
                    });
          }
        });
  }

  static void tick() {
    Object current = Minecraft.getMinecraft().theWorld;
    if (world != current) {
      clear();
      world = current;
    }
    if (current == null) return;
    SoundSystem sound = soundSystem();
    if (sound == null) return;
    Iterator<Map.Entry<UUID, Track>> iterator = tracks.entrySet().iterator();
    while (iterator.hasNext()) {
      Track track = iterator.next().getValue();
      if (track.player != null
          && Minecraft.getMinecraft().theWorld.getPlayerEntityByUUID(track.player) == null) {
        sound.stop(track.source);
        sound.removeSource(track.source);
        iterator.remove();
        continue;
      }
      if (track.started) {
        sound.setVolume(track.source, gain(track));
        position(sound, track);
        boolean paused = Minecraft.getMinecraft().isGamePaused();
        if (paused != track.paused) {
          if (paused) sound.pause(track.source);
          else sound.play(track.source);
          track.paused = paused;
        }
      }
      if ((!track.emote && System.currentTimeMillis() - track.created > 20000)
          || (track.started
              && !track.paused
              && System.currentTimeMillis() - track.startedAt > 2000
              && !sound.playing(track.source))) {
        sound.stop(track.source);
        sound.removeSource(track.source);
        iterator.remove();
      }
    }
  }

  static void stop(UUID player) {
    Track old = tracks.remove(player);
    if (old != null && system != null) {
      system.stop(old.source);
      system.removeSource(old.source);
    }
  }

  static void clear() {
    for (UUID id : new ArrayList<>(tracks.keySet())) stop(id);
    world = null;
    trustedJamUrls.clear();
  }

  private static float gain(Track track) {
    float category =
        track.emote
            ? (track.player == null
                    || track.player.equals(
                        Minecraft.getMinecraft().getSession().getProfile().getId())
                ? LunarConfig.ownVolume / 100f
                : LunarConfig.otherVolume / 100f)
            : Minecraft.getMinecraft().gameSettings.getSoundLevel(SoundCategory.PLAYERS);
    return Math.max(0, Math.min(1, (track.jam && !LunarConfig.playJams ? 0 : 1) * track.gain * category));
  }

  private static void position(SoundSystem sound, Track track) {
    if (track.player == null || Minecraft.getMinecraft().theWorld == null) return;
    net.minecraft.entity.player.EntityPlayer player =
        Minecraft.getMinecraft().theWorld.getPlayerEntityByUUID(track.player);
    if (player != null)
      sound.setPosition(
          track.source, (float) player.posX, (float) player.posY, (float) player.posZ);
  }

  private static SoundSystem soundSystem() {
    try {
      if (!codecRegistered) {
        SoundSystemConfig.setCodec("mp3", LunarMp3Codec.class);
        codecRegistered = true;
      }
      SoundManager manager = member(Minecraft.getMinecraft().getSoundHandler(), SoundManager.class);
      SoundSystem current = manager == null ? null : member(manager, SoundSystem.class);
      if (system != current) {
        tracks.clear();
        system = current;
      }
      return current;
    } catch (Exception failure) {
      report("Sound integration unavailable (" + failure.getClass().getSimpleName() + ")");
      return null;
    }
  }

  private static <T> T member(Object object, Class<T> type) throws ReflectiveOperationException {
    for (Class<?> owner = object.getClass(); owner != null; owner = owner.getSuperclass())
      for (Field field : owner.getDeclaredFields())
        if (type.isAssignableFrom(field.getType())) {
          field.setAccessible(true);
          return type.cast(field.get(object));
        }
    return null;
  }

  /** Trust only exact URLs returned by the authenticated Styngr playback endpoint. */
  static void authorizeJamUrl(String value) throws IOException {
    try {
      URI uri = new URI(value);
      if (!"https".equalsIgnoreCase(uri.getScheme())
          || uri.getHost() == null
          || uri.getUserInfo() != null
          || uri.getPort() != -1 && uri.getPort() != 443) throw new IOException("Invalid jam URL");
      long now = System.currentTimeMillis();
      trustedJamUrls.values().removeIf(expiry -> expiry < now);
      if (trustedJamUrls.size() >= 64) throw new IOException("Jam URL limit reached");
      trustedJamUrls.put(value, now + 10 * 60 * 1000);
    } catch (URISyntaxException error) {
      throw new IOException("Invalid jam URL");
    }
  }

  static URI validateTrack(String value) throws IOException {
    try {
      URI uri = new URI(value);
      String host = uri.getHost();
      if (!"https".equalsIgnoreCase(uri.getScheme())
          || uri.getUserInfo() != null
          || uri.getPort() != -1 && uri.getPort() != 443
          || host == null) throw new IOException("Invalid music URL");
      host = host.toLowerCase(Locale.ROOT);
      Long expiry = trustedJamUrls.get(value);
      if (expiry != null && expiry < System.currentTimeMillis()) trustedJamUrls.remove(value);
      if (!trustedJamUrls.containsKey(value)
          && !host.equals("lunarclientcdn.com")
          && !host.endsWith(".lunarclientcdn.com")
          && !host.equals("lunarclientprod.com")
          && !host.endsWith(".lunarclientprod.com"))
        throw new IOException("Unsupported music host");
      return uri;
    } catch (URISyntaxException failure) {
      throw new IOException("Invalid music URL");
    }
  }

  private static byte[] downloadTrack(String value) throws IOException {
    HttpURLConnection connection =
        (HttpURLConnection) validateTrack(value).toURL().openConnection();
    connection.setConnectTimeout(10000);
    connection.setReadTimeout(10000);
    connection.setInstanceFollowRedirects(false);
    connection.setRequestProperty("User-Agent", Backend.AGENT);
    try (InputStream in = connection.getInputStream()) {
      if (connection.getResponseCode() != 200) throw new IOException("Music download failed");
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      byte[] block = new byte[8192];
      int count;
      while ((count = in.read(block)) != -1) {
        if (bytes.size() + count > 16 * 1024 * 1024) throw new IOException("Music exceeds limit");
        bytes.write(block, 0, count);
      }
      return bytes.toByteArray();
    } finally {
      connection.disconnect();
    }
  }

  static URL memory(byte[] bytes) throws MalformedURLException {
    return new URL(
        null,
        "lunar-audio:memory",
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
    if (onceReported.add(message)) System.err.println("[Lunar viewer] " + message);
  }
}
