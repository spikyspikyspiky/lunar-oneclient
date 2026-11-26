package lunarviewer;

import com.google.gson.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.client.Minecraft;

/** Native Styngr catalog and user-owned playback resolution. Tokens remain only in memory. */
final class LunarJams {
  static final class Jam {
    final int id;
    final UUID styngrId;
    final String name, image, song, artist, album, lyrics;
    final long durationMillis;
    final boolean copyrightSafe;
    final List<String> genres;

    Jam(JsonObject json) {
      id = json.get("id").getAsInt();
      styngrId = UUID.fromString(text(json, "styngrId"));
      name = text(json, "name");
      image = text(json, "image");
      song = text(json, "song");
      artist = text(json, "artist");
      album = text(json, "album");
      lyrics = text(json, "lyrics");
      durationMillis = json.has("durationMillis") ? json.get("durationMillis").getAsLong() : 0;
      copyrightSafe = json.has("copyrightSafe") && json.get("copyrightSafe").getAsBoolean();
      List<String> values = new ArrayList<>();
      if (json.has("genres"))
        for (JsonElement value : json.getAsJsonArray("genres")) values.add(value.getAsString());
      genres = Collections.unmodifiableList(values);
    }

    boolean matches(String query) {
      String q = query.toLowerCase(Locale.ROOT);
      if ((name + " " + song + " " + artist + " " + album + " " + lyrics)
          .toLowerCase(Locale.ROOT)
          .contains(q)) return true;
      for (String genre : genres) if (genre.toLowerCase(Locale.ROOT).contains(q)) return true;
      return false;
    }
  }

  private static final String LUNAR = "https://api.lunarclientprod.com",
      STYNGR = "https://api.styngr.com/api";
  private static volatile Map<Integer, Jam> catalog = Collections.emptyMap();
  private static final Map<String, net.minecraft.util.ResourceLocation> images =
      new ConcurrentHashMap<>();
  private static final Set<String> imageRequests =
      Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
  private static volatile int imageGeneration;
  private static final UUID PREVIEW = new UUID(0, 0x5354594e4752L);
  private static String installation = "", overwolf = "", sdkToken = "";
  private static UUID sdkAccount;
  private static long tokenUntil;
  private static volatile int generation;
  private static int previewGeneration;
  private static volatile boolean loading;
  private static volatile long retryAt;
  private static volatile String status = "";
  private static final Map<UUID, Link> links = new HashMap<>();

  private static final class Link {
    final String url;
    final long expires;

    Link(String u, long e) {
      url = u;
      expires = e;
    }
  }

  static synchronized void initialize() {
    installation = Viewer.backend.installationId();
    overwolf = "";
    if (loading || !catalog.isEmpty() || System.currentTimeMillis() < retryAt) return;
    loading = true;
    try (java.io.Reader in =
        new java.io.InputStreamReader(
            LunarJams.class.getResourceAsStream("/assets/lunarviewer/jams.json"),
            StandardCharsets.UTF_8)) {
      catalog = parseCatalog(new JsonParser().parse(in));
    } catch (Exception unavailable) {
    }
    Assets.io.execute(
        () -> {
          try {
            Map<Integer, Jam> loaded =
                parseCatalog(request(LUNAR + "/styngr/jams", null, null, true));
            catalog = loaded;
            status = "";
          } catch (Exception error) {
            status = "Jam catalog unavailable";
            retryAt = System.currentTimeMillis() + 60000;
          } finally {
            loading = false;
          }
        });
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

  static Jam metadata(int id) {
    return catalog.get(id);
  }

  static net.minecraft.util.ResourceLocation thumbnail(int id) {
    Jam jam = catalog.get(id);
    if (jam == null) return null;
    net.minecraft.util.ResourceLocation loaded = images.get(jam.image);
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
              HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection();
              connection.setInstanceFollowRedirects(false);
              connection.setConnectTimeout(10000);
              connection.setReadTimeout(10000);
              byte[] data;
              try {
                if (connection.getResponseCode() != 200)
                  throw new IOException("Artwork unavailable");
                try (InputStream in = connection.getInputStream();
                    ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                  byte[] bytes = new byte[8192];
                  int count;
                  while ((count = in.read(bytes)) != -1) {
                    if (out.size() + count > 4 * 1024 * 1024)
                      throw new IOException("Oversized artwork");
                    out.write(bytes, 0, count);
                  }
                  data = out.toByteArray();
                }
              } finally {
                connection.disconnect();
              }
              java.awt.image.BufferedImage image =
                  javax.imageio.ImageIO.read(new ByteArrayInputStream(data));
              if (image == null || image.getWidth() > 2048 || image.getHeight() > 2048)
                throw new IOException("Invalid artwork");
              Minecraft.getMinecraft()
                  .addScheduledTask(
                      () -> {
                        if (epoch != imageGeneration) return;
                        images.put(
                            jam.image,
                            Minecraft.getMinecraft()
                                .getTextureManager()
                                .getDynamicTextureLocation(
                                    "lunarviewer/jam_art",
                                    new net.minecraft.client.renderer.texture.DynamicTexture(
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
    for (net.minecraft.util.ResourceLocation image : images.values())
      Minecraft.getMinecraft().getTextureManager().deleteTexture(image);
    images.clear();
    imageRequests.clear();
  }

  static String status() {
    return status;
  }

  static CompletableFuture<String> playbackUrl(int id) {
    if (Minecraft.getMinecraft().theWorld == null) return failed("Join a world to preview jams");
    Jam jam = catalog.get(id);
    Locker.Item item = new Locker.Item(Locker.Kind.JAM, id, jam == null ? "Jam" : jam.name, "jam");
    if (jam == null || !Locker.owns(item)) return failed("Choose a jam you own");
    UUID account = Minecraft.getMinecraft().getSession().getProfile().getId();
    int epoch = generation;
    Object world = Minecraft.getMinecraft().theWorld;
    synchronized (LunarJams.class) {
      if (!account.equals(sdkAccount)) {
        sdkAccount = account;
        sdkToken = "";
        tokenUntil = 0;
        links.clear();
      }
      Link cached = links.get(jam.styngrId);
      if (cached != null && cached.expires > System.currentTimeMillis()) {
        try { LunarAudio.authorizeJamUrl(cached.url); }
        catch(IOException invalid){return failed("Jam playback unavailable");}
        return CompletableFuture.completedFuture(cached.url);
      }
    }
    CompletableFuture<String> token;
    synchronized (LunarJams.class) {
      token =
          !sdkToken.isEmpty() && tokenUntil > System.currentTimeMillis()
              ? CompletableFuture.completedFuture(sdkToken)
              : Viewer.backend
                  .requestMusicJwt()
                  .thenApplyAsync(
                      jwt -> {
                        try {
                          String result =
                              request(STYNGR + "/v2/sdk/tokens/sdkuser", "Bearer " + jwt, "", false)
                                  .getAsJsonObject()
                                  .get("accessToken")
                                  .getAsString();
                          synchronized (LunarJams.class) {
                            if (epoch == generation && account.equals(sdkAccount)) {
                              sdkToken = result;
                              tokenUntil = System.currentTimeMillis() + 6600000;
                            }
                          }
                          return result;
                        } catch (Exception failure) {
                          throw new CompletionException(
                              new IOException("Jam authorization failed"));
                        }
                      },
                      Assets.io);
    }
    return token.thenApplyAsync(
        access -> {
          try {
            if (epoch != generation || Minecraft.getMinecraft().theWorld != world)
              throw new IOException("Jam request expired");
            JsonObject response =
                request(
                        STYNGR + "/v1/sdk/styngs/" + jam.styngrId + "/play",
                        "Bearer " + access,
                        "",
                        false)
                    .getAsJsonObject();
            String url = response.get("url").getAsString();
            validatePlayback(url);
            long expires = Instant.parse(response.get("expiresAt").getAsString()).toEpochMilli();
            long safeExpiry =
                System.currentTimeMillis() + (long) ((expires - System.currentTimeMillis()) * .9);
            synchronized (LunarJams.class) {
              if (epoch != generation || !account.equals(sdkAccount))
                throw new IOException("Jam request expired");
              links.put(jam.styngrId, new Link(url, safeExpiry));
            }
            LunarAudio.authorizeJamUrl(url);
            return url;
          } catch (Exception failure) {
            throw new CompletionException(new IOException("Jam playback unavailable"));
          }
        },
        Assets.io);
  }

  static URI validatePlayback(String value) throws IOException {
    try {
      URI uri = new URI(value);
      if (!"https".equalsIgnoreCase(uri.getScheme())
          || uri.getHost() == null
          || uri.getUserInfo() != null
          || uri.getFragment() != null
          || (uri.getPort() != -1 && uri.getPort() != 443))
        throw new IOException("Invalid jam URL");
      return uri;
    } catch (URISyntaxException invalid) {
      throw new IOException("Invalid jam URL");
    }
  }

  static void preview(int id) {
    int epoch = ++previewGeneration;
    status = "Loading jam...";
    playbackUrl(id)
        .whenComplete(
            (url, error) ->
                Minecraft.getMinecraft()
                    .addScheduledTask(
                        () -> {
                          if (epoch != previewGeneration) return;
                          if (error != null) {
                            status = "Jam preview unavailable";
                            return;
                          }
                          LunarAudio.playPreview(PREVIEW, url);
                          status = "Previewing jam";
                        }));
  }

  static void stopPreview() {
    previewGeneration++;
    LunarAudio.stop(PREVIEW);
  }

  static synchronized void clear() {
    generation++;
    sdkAccount = null;
    sdkToken = "";
    tokenUntil = 0;
    links.clear();
    stopPreview();
  }

  private static CompletableFuture<String> failed(String message) {
    CompletableFuture<String> future = new CompletableFuture<>();
    future.completeExceptionally(new IOException(message));
    return future;
  }

  private static String text(JsonObject json, String field) {
    JsonElement value = json.get(field);
    return value == null || value.isJsonNull() ? "" : value.getAsString();
  }

  private static JsonElement request(String url, String authorization, String body, boolean device)
      throws IOException {
    HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
    connection.setInstanceFollowRedirects(false);
    connection.setConnectTimeout(10000);
    connection.setReadTimeout(15000);
    connection.setRequestProperty("User-Agent", "Lunar Client");
    connection.setRequestProperty("Content-Type", "application/json");
    if (authorization != null) connection.setRequestProperty("Authorization", authorization);
    if (device) {
      if (!installation.isEmpty()) connection.setRequestProperty("X-Installation-Id", installation);
      if (!overwolf.isEmpty()) connection.setRequestProperty("X-Overwolf-Muid", overwolf);
    }
    try {
      if (body != null) {
        connection.setRequestMethod("POST");
        connection.setDoOutput(true);
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        connection.setFixedLengthStreamingMode(bytes.length);
        try (OutputStream out = connection.getOutputStream()) {
          out.write(bytes);
        }
      }
      if (connection.getResponseCode() != 200)
        throw new IOException("Music service rejected request");
      try (InputStream in = connection.getInputStream();
          ByteArrayOutputStream out = new ByteArrayOutputStream()) {
        byte[] chunk = new byte[8192];
        int count;
        while ((count = in.read(chunk)) != -1) {
          if (out.size() + count > 4 * 1024 * 1024)
            throw new IOException("Music response too large");
          out.write(chunk, 0, count);
        }
        return new JsonParser().parse(new String(out.toByteArray(), StandardCharsets.UTF_8));
      }
    } finally {
      connection.disconnect();
    }
  }
}
