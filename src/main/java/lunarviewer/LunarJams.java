package lunarviewer;

import com.google.gson.*;
import java.io.*;
import java.net.*;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.client.Minecraft;

/**
 * Lunar's jam catalog and Locker jam previews, as Lunar's jam manager ({@code u.g.b}) does them: the catalog from
 * {@code GET {api}/jams}, and a preview's playback URL from {@code EmoteService.GetJamPlayback} on the Lunar
 * connection, cached per account until 30 s before it expires. Emotes with a jam don't come through here: the
 * server returns their soundtrack URL in the {@code UseEmote} reply and in the push.
 */
final class LunarJams {
  /** One catalog entry; the fields of Lunar's jam codec ({@code u.g.a}) that the Locker shows. */
  static final class Jam {
    final int id;
    final String name, image, song, artist, album, lyrics;
    final List<String> genres;
    final long durationMillis;

    Jam(JsonObject json) {
      id = json.has("id") ? json.get("id").getAsInt() : 0;
      name = text(json, "name");
      image = text(json, "image");
      song = text(json, "song");
      artist = text(json, "artist");
      album = text(json, "album");
      lyrics = text(json, "lyrics");
      List<String> genres = new ArrayList<>();
      if (json.has("genres") && json.get("genres").isJsonArray())
        for (JsonElement genre : json.getAsJsonArray("genres")) if (genre.isJsonPrimitive()) genres.add(genre.getAsString());
      this.genres = List.copyOf(genres);
      durationMillis = json.has("durationMillis") ? json.get("durationMillis").getAsLong() : 0;
    }
  }

  private static final String CATALOG = "https://api.lunarclientprod.com/jams";
  /** What Lunar sends as {@code X-Overwolf-Muid} when its launcher passed none (its {@code --overwolfMuid} default). */
  static final String NO_OVERWOLF_MUID = "not supplied";
  /** Lunar's own catalog client: Java's HttpClient with its default User-Agent and a 5 s connect timeout. */
  private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
  private static volatile Map<Integer, Jam> catalog = Collections.emptyMap();
  private static final Map<String, net.minecraft.resource.Identifier> images =
      new ConcurrentHashMap<>();
  private static final Set<String> imageRequests =
      Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
  private static volatile int imageGeneration;
  private static final UUID PREVIEW = new UUID(0, 0x5354594e4752L);
  private static boolean requested;
  /** Playback URLs by jam id for {@link #account}, each until 30 s before the server's expiry (Lunar's rule). */
  private static final Map<Integer, Link> links = new HashMap<>();
  private static UUID account;
  private static int generation, previewGeneration;

  record Link(String url, long until) {}

  /**
   * Lunar's jam catalog load ({@code u.g.b.bKs}): one request per launch. A good reply replaces the catalog and is
   * cached; anything else loads the cache (the mod's {@code config/lunarviewer/jams.json}, else Lunar's own).
   */
  static synchronized void initialize() {
    if (requested || !Viewer.on) return;
    requested = true;
    HttpRequest request =
        HttpRequest.newBuilder(URI.create(CATALOG))
            .timeout(Duration.ofSeconds(10))
            .header("X-Installation-Id", Viewer.backend.installationId())
            .header("X-Overwolf-Muid", NO_OVERWOLF_MUID)
            .GET()
            .build();
    Viewer.logRequest("GET api.lunarclientprod.com/jams (HttpClient)");
    HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString())
        .orTimeout(10, TimeUnit.SECONDS)
        .whenComplete(
            (response, error) -> {
              try {
                if (error != null || response.statusCode() < 200 || response.statusCode() >= 300)
                  throw new IOException("Jam catalog unavailable");
                JsonElement json = new JsonParser().parse(response.body());
                catalog = parseCatalog(json);
                JsonObject cached = new JsonObject();
                cached.add("jams", json);
                java.nio.file.Files.createDirectories(cache().getParent());
                java.nio.file.Files.writeString(cache(), cached.toString());
              } catch (Exception failure) {
                loadCache();
              }
            });
  }

  private static java.nio.file.Path cache() {
    return Minecraft.getInstance().gameDir.toPath().resolve("config/lunarviewer/jams.json");
  }

  /** Lunar's fallback ({@code bJA}): the last catalog it saved. */
  private static void loadCache() {
    java.nio.file.Path lunar = java.nio.file.Paths.get(System.getProperty("user.home"), ".lunarclient/settings/game/jams.json");
    for (java.nio.file.Path file : List.of(cache(), lunar)) {
      try {
        if (!java.nio.file.Files.isRegularFile(file) || java.nio.file.Files.size(file) > 8 * 1024 * 1024) continue;
        catalog = parseCatalog(new JsonParser().parse(java.nio.file.Files.readString(file)).getAsJsonObject().get("jams"));
        return;
      } catch (Exception unreadable) {
      }
    }
  }

  static Map<Integer, Jam> parseCatalog(JsonElement json) throws IOException {
    if (!json.isJsonArray()) throw new IOException("Invalid jam catalog");
    Map<Integer, Jam> result = new LinkedHashMap<>();
    for (JsonElement value : json.getAsJsonArray()) {
      try {
        Jam jam = new Jam(value.getAsJsonObject());
        if (jam.id > 0) result.put(jam.id, jam);
      } catch (RuntimeException malformed) {
        throw new IOException("Invalid jam metadata");
      }
    }
    return Collections.unmodifiableMap(result);
  }

  static List<Jam> catalog() {
    return new ArrayList<>(catalog.values());
  }

  static int size() {
    return catalog.size();
  }

  static Jam metadata(int id) {
    return catalog.get(id);
  }

  static net.minecraft.resource.Identifier thumbnail(int id) {
    Jam jam = catalog.get(id);
    if (jam == null) return null;
    net.minecraft.resource.Identifier loaded = images.get(jam.image);
    if (loaded != null) return loaded;
    if (imageRequests.add(jam.image)) {
      int epoch = imageGeneration;
      Assets.io.execute(
          () -> {
            try {
              URI uri = new URI(jam.image);
              if (!"https".equals(uri.getScheme())
                  || !"musicassets.lunarclientprod.com".equals(uri.getHost())
                  || uri.getUserInfo() != null
                  || uri.getPort() != -1) throw new IOException("Invalid jam artwork");
              byte[] data = Http.get(uri.toString()).bytes(4 * 1024 * 1024);
              java.awt.image.BufferedImage image =
                  javax.imageio.ImageIO.read(new ByteArrayInputStream(data));
              if (image == null || image.getWidth() > 2048 || image.getHeight() > 2048)
                throw new IOException("Invalid artwork");
              Minecraft.getInstance()
                  .executeTask(
                      () -> {
                        if (epoch != imageGeneration) return;
                        images.put(
                            jam.image,
                            Minecraft.getInstance()
                                .getTextureManager()
                                .register(
                                    "lunarviewer/jam_art",
                                    new net.minecraft.client.render.texture.DynamicTexture(
                                        image)));
                      });
            } catch (Exception unavailable) {
            }
          });
    }
    return null;
  }

  static void releaseTextures() {
    imageGeneration++;
    for (net.minecraft.resource.Identifier image : images.values())
      Minecraft.getInstance().getTextureManager().close(image);
    images.clear();
    imageRequests.clear();
  }

  /**
   * The playback URL for one of your jams, or null (Lunar's {@code u.g.b.a(int, Consumer)}): a cached link that's
   * still valid, else one {@code GetJamPlayback}. A reply without a URL or expiry, or one that expires within 30 s,
   * gives null; so does a reply for an account you've since switched away from. Completes off the client thread.
   */
  static CompletableFuture<String> playbackUrl(int jamId) {
    UUID self = Minecraft.getInstance().getSession().getProfile().getId();
    int epoch;
    synchronized (LunarJams.class) {
      if (!self.equals(account)) {
        links.clear();
        account = self;
        generation++;
      }
      epoch = generation;
      Link cached = links.get(jamId);
      if (cached != null && cached.until() > System.currentTimeMillis())
        return CompletableFuture.completedFuture(cached.url());
    }
    return Viewer.backend
        .request("emote.v1.EmoteService", "GetJamPlayback", Proto.write().number(1, jamId).build())
        .completeOnTimeout(null, 10, TimeUnit.SECONDS)
        .handle(
            (reply, error) -> {
              Link link = error == null && reply != null ? link(reply, System.currentTimeMillis()) : null;
              synchronized (LunarJams.class) {
                if (link == null || epoch != generation) return null;
                links.put(jamId, link);
                return link.url();
              }
            });
  }

  /**
   * A {@code GetJamPlaybackResponse} as a cache entry: {@code url} (field 1) until 30 s before {@code expires_at}
   * (field 2, a Timestamp of seconds and nanos). Null when either is missing or it's already that close to expiry.
   */
  static Link link(Proto reply, long now) {
    try {
      if (reply.text(1).isEmpty() || !reply.has(2)) return null;
      Proto expires = reply.msg(2);
      long until = expires.num(1) * 1000 + expires.num(2) / 1_000_000 - 30_000;
      return until <= now ? null : new Link(reply.text(1), until);
    } catch (IOException malformed) {
      return null;
    }
  }

  /**
   * Lunar's Locker preview ({@code previewJam}): a "Previewing" toast, then the jam at your emote volume, not
   * positional and not looped. It plays whatever the Play Jams setting says, as in Lunar. Only one preview plays.
   */
  static void preview(int id) {
    Jam jam = catalog.get(id);
    if (jam == null || !Locker.owns(new Locker.Item(Locker.Kind.JAM, id, jam.name, "jam"))) return;
    if (!Viewer.backend.connected()) return;
    int epoch = ++previewGeneration;
    LunarAudio.stop(PREVIEW);
    Toasts.show("Previewing \"" + jam.name + "\"", true);
    playbackUrl(id)
        .thenAccept(
            url ->
                Minecraft.getInstance()
                    .executeTask(
                        () -> {
                          if (url != null && epoch == previewGeneration) LunarAudio.playPreview(PREVIEW, url);
                        }));
  }

  static void stopPreview() {
    previewGeneration++;
    LunarAudio.stop(PREVIEW);
  }

  /** Disconnected or switched accounts: Lunar drops every cached link. */
  static synchronized void clear() {
    generation++;
    account = null;
    links.clear();
    stopPreview();
  }

  private static String text(JsonObject json, String field) {
    JsonElement value = json.get(field);
    return value == null || value.isJsonNull() ? "" : value.getAsString();
  }
}
