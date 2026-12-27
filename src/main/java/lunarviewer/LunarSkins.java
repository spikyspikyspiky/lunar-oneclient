package lunarviewer;

import com.google.gson.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.*;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Session;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.client.render.texture.DynamicTexture;
import net.minecraft.client.render.texture.SkinImageProcessor;
import net.minecraft.resource.Identifier;

/** Saved skin library and explicit Mojang skin changes, following the native Locker flow. */
final class LunarSkins {
  static final class Skin {
    final String hash, url;
    String name;
    boolean slim;
    /**
     * Lunar's {@code favoriteIndex}: the place in its favourites list (0 is the newest favourite), or -1. A parsed file's
     * value until the library loads and numbers them again.
     */
    int favoriteIndex;

    Skin(String url, String name, boolean slim, int favoriteIndex) throws IOException {
      this.url = skinUrl(url);
      this.hash = this.url.substring(this.url.lastIndexOf('/') + 1);
      this.name = name;
      this.slim = slim;
      this.favoriteIndex = favoriteIndex;
    }

    boolean favorite() {
      return favoriteIndex >= 0;
    }
  }

  /** Lunar keeps at most eight favourite skins ({@code E.bPv}); older ones fall off the end. */
  static final int MAX_FAVORITES = 8;
  private static final Map<String, Skin> skins = new LinkedHashMap<>();
  /** Lunar's favourites list ({@code E.eUd}), newest first. */
  private static final List<Skin> favorites = new ArrayList<>();
  private static final Map<String, Identifier> textures = new HashMap<>();
  private static final Set<String> requested = new HashSet<>();
  private static final ExecutorService worker =
      Executors.newSingleThreadExecutor(
          r -> {
            Thread t = new Thread(r, "Lunar saved skins");
            t.setDaemon(true);
            return t;
          });
  private static boolean initialized, finding;
  /** A Mojang skin upload is under way (Lunar's {@code u.k.a.fiy}); a second one is refused with a toast. */
  private static boolean uploading;
  /** False until the library file loads; saving before that would overwrite it with a partial list. */
  private static boolean loaded;
  private static String applied = "";
  private static Path file;
  private static UUID appliedAccount;
  /** Hashes in real Lunar's own library file: Lunar keeps an outfit's skin only if its library has it. */
  private static final Map<String, Skin> lunarLibrary = new HashMap<>();
  /**
   * Lunar's "actual" skin ({@code u.h.E.eUf}): the one you wear, and the type it had when it became that
   * ({@code eUg}). Switching its Classic / Slim and leaving the Skin Changer re-uploads it ({@link #leave}).
   */
  private static String actual;
  private static boolean actualSlim;
  private static UUID actualAccount;

  static final String BUSY = "Your skin is still being changed, please wait a moment.";

  /** Forgets the applied and actual skin after an in-game account switch; saved skins stay. */
  static void accountChanged() {
    applied = "";
    appliedAccount = null;
    actual = null;
    actualAccount = null;
  }

  static String applied() {
    return Objects.equals(
            appliedAccount, Minecraft.getInstance().getSession().getProfile().getId())
        ? applied
        : "";
  }

  static void initialize() {
    if (initialized) return;
    initialized = true;
    file =
        Minecraft.getInstance().gameDir.toPath().resolve("config/lunarviewer/saved_skins.json");
    Path lunar = Paths.get(System.getProperty("user.home"), ".lunarclient/settings/game/saved_skins.json");
    worker.execute(
        () -> {
          Map<String, Skin> lunarSkins = new HashMap<>();
          try {
            if (Files.isRegularFile(lunar))
              lunarSkins.putAll(parse(new String(readFile(lunar, 2 * 1024 * 1024), StandardCharsets.UTF_8)));
          } catch (IOException unreadable) {
          }
          try {
            Path source = Files.isRegularFile(file) ? file : lunar;
            Map<String, Skin> loaded =
                Files.isRegularFile(source)
                    ? parse(new String(readFile(source, 2 * 1024 * 1024), StandardCharsets.UTF_8))
                    : new LinkedHashMap<>();
            Minecraft.getInstance()
                .executeTask(
                    () -> {
                      skins.putAll(loaded);
                      loadFavorites(skins.values(), favorites);
                      lunarLibrary.putAll(lunarSkins);
                      LunarSkins.loaded = true;
                    });
          } catch (Exception failure) {
            Minecraft.getInstance().executeTask(() -> lunarLibrary.putAll(lunarSkins));
          }
        });
  }

  /**
   * Lunar's actual skin ({@code u.h.E.bPz}), or null before the library loads. At first it's your profile's skin (or
   * the default Steve / Alex skin), added to the library as "{@code <name>}'s skin" when it isn't there
   * ({@code u.a.a.bJR}, {@code E.pI}); after an upload it's the skin uploaded.
   */
  static String actual() {
    initialize();
    UUID account = Minecraft.getInstance().getSession().getProfile().getId();
    if (!Objects.equals(account, actualAccount)) actual = null;
    if (actual == null && loaded) {
      Skin skin = library(profileSkin());
      if (skin != null) {
        actual = skin.hash;
        actualSlim = skin.slim;
        actualAccount = account;
      }
    }
    return actual;
  }

  /** Lunar's {@code E.b(b)}: the library's skin with that hash, adding this one if there's none. */
  private static Skin library(Skin skin) {
    return skin == null ? null : skins.computeIfAbsent(skin.hash, hash -> skin);
  }

  /** Your profile's skin from the session's textures property, else Lunar's default for your UUID. */
  private static Skin profileSkin() {
    String name = Minecraft.getInstance().getSession().getUsername();
    try {
      com.mojang.authlib.properties.PropertyMap properties = Minecraft.getInstance().getProfileProperties();
      List<JsonElement> list = new ArrayList<>();
      for (com.mojang.authlib.properties.Property property : properties.get("textures")) {
        JsonObject json = new JsonObject();
        json.addProperty("name", property.getName());
        json.addProperty("value", property.getValue());
        list.add(json);
      }
      JsonObject texture = skinTexture(list);
      if (texture != null) return new Skin(texture.get("url").getAsString(), name + "'s skin", slim(texture), -1);
    } catch (Exception unknown) {
    }
    return defaultSkin();
  }

  /**
   * Lunar's default skin for your UUID ({@code E.bPw}): Alex when the UUID's hash is odd, else Steve. Lunar builds
   * both with the Slim type ({@code E.a(e)}), so that's the variant it uploads.
   */
  static Skin defaultSkin() {
    UUID id = Minecraft.getInstance().getSession().getProfile().getId();
    boolean alex = id != null && (id.hashCode() & 1) == 1;
    try {
      return new Skin(alex ? ALEX : STEVE, (alex ? "Alex" : "Steve") + "'s skin", true, -1);
    } catch (IOException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  private static final String STEVE = "http://textures.minecraft.net/texture/1a4af718455d4aab528e7a61f86fa25e6a369d1768dcb13f7df319a713eb810b";
  private static final String ALEX = "http://textures.minecraft.net/texture/3b60a1f6d562f52aaebbf1434f1de147933a3affe0e764fa49ea057536623cd3";

  /**
   * Whether an outfit's skin hash names a skin in Lunar's library, which its outfit model keeps ({@code v.b.e.b.a}):
   * real Lunar's own file, the actual skin, or one saved here. Until the library has loaded every hash counts, so
   * nothing is dropped early.
   */
  private static final Map<UUID, Identifier> heads = new HashMap<>();

  /**
   * A player's skin for a face (Lunar's gift tooltip shows the gifter's head): their profile is filled once through
   * Minecraft's session service, as vanilla does for player heads; until then, the default skin for that UUID.
   */
  static Identifier head(UUID id) {
    Identifier known = heads.get(id);
    if (known != null) return known;
    if (!heads.containsKey(id)) {
      heads.put(id, null);
      Minecraft mc = Minecraft.getInstance();
      worker.execute(() -> {
        try {
          Viewer.logRequest("sessionserver.mojang.com profile (gifter's head)");
          com.mojang.authlib.GameProfile filled = mc.getSessionService().fillProfileProperties(new com.mojang.authlib.GameProfile(id, null), false);
          mc.executeTask(() -> mc.getSkinManager().register(filled, (type, location, texture) -> {
            if (type == com.mojang.authlib.minecraft.MinecraftProfileTexture.Type.SKIN) heads.put(id, location);
          }, false));
        } catch (RuntimeException unavailable) {
        }
      });
    }
    return net.minecraft.client.resource.skin.DefaultSkinUtils.getDefaultSkin(id);
  }

  /** The library's skin with this hash (the mod's or real Lunar's), or null. */
  static Skin find(String hash) {
    return hash == null ? null : skins.containsKey(hash) ? skins.get(hash) : lunarLibrary.get(hash);
  }

  static boolean knows(String hash) {
    return !loaded || skins.containsKey(hash) || lunarLibrary.containsKey(hash) || hash.equals(actual());
  }

  static List<Skin> list() {
    actual();
    return ordered(skins.values());
  }

  /**
   * The Skin Changer's order: the library's own, sorted as Lunar's UI does ({@code U.favoriteIndex - z.favoriteIndex}),
   * so the oldest favourite comes first and skins that aren't favourites keep their order at the end. Pure, for tests.
   */
  static List<Skin> ordered(Collection<Skin> library) {
    List<Skin> result = new ArrayList<>(library);
    result.sort(Comparator.comparingInt((Skin s) -> s.favoriteIndex).reversed());
    return result;
  }

  /**
   * Lunar's library load ({@code E.w}): skins with a {@code favoriteIndex} go in that order, at most
   * {@link #MAX_FAVORITES}, and every skin is numbered by its place again. Pure, for tests.
   */
  static void loadFavorites(Collection<Skin> library, List<Skin> into) {
    into.clear();
    for (Skin skin : library) if (skin.favoriteIndex >= 0) into.add(skin);
    into.sort(Comparator.comparingInt(s -> s.favoriteIndex));
    renumber(library, into);
  }

  /**
   * Lunar's favourite toggle ({@code E.a}): a favourite leaves the list, anything else goes in first; the list keeps
   * {@link #MAX_FAVORITES}. Pure, for tests.
   */
  static void toggleFavorite(Skin skin, Collection<Skin> library, List<Skin> list) {
    if (!list.remove(skin)) list.add(0, skin);
    renumber(library, list);
  }

  private static void renumber(Collection<Skin> library, List<Skin> list) {
    while (list.size() > MAX_FAVORITES) list.remove(list.size() - 1);
    for (Skin skin : library) skin.favoriteIndex = list.indexOf(skin);
  }

  static Map<String, Skin> parse(String json) throws IOException {
    try {
      Map<String, Skin> result = new LinkedHashMap<>();
      for (Map.Entry<String, JsonElement> entry :
          new JsonParser().parse(json).getAsJsonObject().entrySet()) {
        JsonObject value = entry.getValue().getAsJsonObject();
        Skin skin =
            new Skin(
                entry.getKey(),
                value.has("name") ? value.get("name").getAsString() : "Saved skin",
                value.has("type") && value.get("type").getAsString().equals("slim"),
                favoriteIndex(value, result.size()));
        result.put(skin.hash, skin);
      }
      return result;
    } catch (RuntimeException invalid) {
      throw new IOException("Invalid saved skins");
    }
  }

  /**
   * A library entry's {@code favoriteIndex} (Lunar's field), or for the mod's older files {@code "favorite": true}
   * after any numbered ones, in file order; else -1.
   */
  private static int favoriteIndex(JsonObject value, int position) {
    if (value.has("favoriteIndex")) return value.get("favoriteIndex").getAsInt();
    if (value.has("favorite") && value.get("favorite").getAsBoolean()) return 1_000_000 + position;
    return -1;
  }

  static String skinUrl(String input) throws IOException {
    try {
      URI uri = new URI(input);
      String path = uri.getPath();
      if (!("https".equals(uri.getScheme()) || "http".equals(uri.getScheme()))
          || !"textures.minecraft.net".equalsIgnoreCase(uri.getHost())
          || uri.getUserInfo() != null
          || uri.getPort() != -1
          || uri.getRawQuery() != null
          || uri.getFragment() != null
          || path == null
          || !path.matches("/texture/[0-9a-fA-F]{32,64}"))
        throw new IOException("Use a Minecraft texture URL");
      return "https://textures.minecraft.net" + path.toLowerCase(Locale.ROOT);
    } catch (URISyntaxException invalid) {
      throw new IOException("Invalid skin URL");
    }
  }

  /**
   * Skin Changer's Add bar ({@code ui.osr.g.a.s.add}). A link is uploaded to your account as a classic skin at once,
   * saved as "New skin", and your outfits are updated as after Apply. A username is looked up through authlib, as
   * Lunar's {@code E.pG} does, and that player's skin (or their default) is saved as "{@code <name>}'s skin".
   * Lunar's toasts say how it went.
   */
  static void add(String input) {
    initialize();
    if (input.isEmpty()) return;
    Set<String> known = new HashSet<>(skins.keySet());
    if (input.startsWith("http://") || input.startsWith("https://")) {
      String previous = actual();
      upload(false, () -> download(input), profile -> {
        Skin skin = activeSkin(profile);
        if (skin == null) return;
        Skin saved = library(skin);
        becameActual(saved);
        Locker.applySkin(previous, saved.hash);
        save();
        Toasts.show(known.contains(saved.hash) ? "You already had that skin saved!" : "Added " + saved.name + "!", true);
      }, problem -> Toasts.show("Couldn't add that skin: " + problem, true));
      return;
    }
    if (finding) return;
    finding = true;
    worker.execute(
        () -> {
          String failure = null;
          Skin found = null;
          try {
            found = lookup(input);
          } catch (Exception error) {
            failure = error.getMessage();
          }
          Skin skin = found;
          String problem = failure;
          Minecraft.getInstance()
              .executeTask(
                  () -> {
                    finding = false;
                    if (skin == null) {
                      Toasts.show(problem == null ? "Unknown error adding skin! Please make a ticket including a log file." : "Couldn't add that skin: " + problem, true);
                      return;
                    }
                    Skin saved = library(skin);
                    Toasts.show(known.contains(saved.hash) ? "You already had that skin saved!" : "Added " + saved.name + "!", true);
                    save();
                  });
        });
  }

  /**
   * Lunar's username lookup ({@code E.pH}, {@code E.g}, {@code E.b}): authlib's profile repository finds the name,
   * the session service fills its textures, and the skin is named after the profile's own spelling. A profile with
   * no skin gets the default one. Failures carry Lunar's messages; anything else returns null.
   */
  private static Skin lookup(String name) throws IOException {
    com.mojang.authlib.minecraft.MinecraftSessionService service = Minecraft.getInstance().getSessionService();
    if (!(service instanceof com.mojang.authlib.yggdrasil.YggdrasilMinecraftSessionService yggdrasil)) return null;
    Viewer.logRequest("authlib profile lookup (skin add)");
    com.mojang.authlib.GameProfile[] found = new com.mojang.authlib.GameProfile[1];
    String[] failure = new String[1];
    yggdrasil.getAuthenticationService().createProfileRepository().findProfilesByNames(new String[] {name}, com.mojang.authlib.Agent.MINECRAFT,
        new com.mojang.authlib.ProfileLookupCallback() {
          public void onProfileLookupSucceeded(com.mojang.authlib.GameProfile profile) {
            found[0] = profile;
          }

          public void onProfileLookupFailed(com.mojang.authlib.GameProfile profile, Exception error) {
            failure[0] = error.getClass().getSimpleName().equals("ProfileNotFoundException")
                ? "No account with that username exists" : "An unknown server error occurred";
          }
        });
    if (found[0] == null) throw new IOException(failure[0] == null ? "An unknown server error occurred" : failure[0]);
    com.mojang.authlib.GameProfile profile = service.fillProfileProperties(found[0], true);
    com.mojang.authlib.minecraft.MinecraftProfileTexture texture =
        service.getTextures(profile, false).get(com.mojang.authlib.minecraft.MinecraftProfileTexture.Type.SKIN);
    if (texture == null) return defaultSkin();
    return new Skin(texture.getUrl(), profile.getName() + "'s skin", "slim".equals(texture.getMetadata("model")), -1);
  }

  /** The SKIN texture ({@code url}, {@code metadata.model}) in a profile's {@code textures} property, or null. */
  static JsonObject skinTexture(Iterable<JsonElement> properties) {
    for (JsonElement e : properties) {
      JsonObject property = e.getAsJsonObject();
      if (!property.get("name").getAsString().equals("textures")) continue;
      JsonObject body =
          new JsonParser()
              .parse(new String(Base64.getDecoder().decode(property.get("value").getAsString()), StandardCharsets.UTF_8))
              .getAsJsonObject()
              .getAsJsonObject("textures");
      return body == null ? null : body.getAsJsonObject("SKIN");
    }
    return null;
  }

  private static boolean slim(JsonObject texture) {
    return texture.has("metadata") && "slim".equals(texture.getAsJsonObject("metadata").get("model").getAsString());
  }

  static void rename(String hash, String name) {
    Skin skin = skins.get(hash);
    if (skin == null || name.isEmpty()) return;
    skin.name = name;
    save();
  }

  static void favorite(String hash) {
    Skin skin = skins.get(hash);
    if (skin != null) {
      toggleFavorite(skin, skins.values(), favorites);
      save();
    }
  }

  /**
   * Lunar's Skin Changer delete ({@code s.delete}). Refused with the busy toast while a skin uploads. Deleting the
   * skin you wear first uploads Lunar's default skin; once that works the outfit you wear gets it and the skin is
   * removed (a failure is a plain toast and nothing is removed). Any other skin goes at once.
   */
  static void remove(String hash) {
    Skin skin = skins.get(hash);
    if (skin == null) return;
    if (uploading) {
      Toasts.show(BUSY, true);
      return;
    }
    if (hash.equals(actual())) {
      Skin fallback = library(defaultSkin());
      upload(fallback.slim, () -> download(fallback.url), reply -> {
        becameActual(fallback);
        Locker.applySkin(null, fallback.hash);
        skins.remove(hash);
        save();
      }, problem -> Toasts.show(problem, true));
      return;
    }
    skins.remove(hash);
    save();
  }

  /** Lunar's Classic / Slim switch ({@code updateSkinType}): local until you leave the Skin Changer ({@link #leave}). */
  static void setSlim(String hash, boolean slim) {
    Skin skin = skins.get(hash);
    if (skin != null) skin.slim = slim;
  }

  /**
   * Leaving the Skin Changer (Lunar's {@code s.save} on unmount): the library is written, and if the skin you wear
   * now has another type than when it became yours, it's uploaded again with that type. A failure is an error toast
   * and the type goes back.
   */
  static void leave() {
    save();
    Skin skin = actual() == null ? null : skins.get(actual);
    if (skin == null || skin.slim == actualSlim) return;
    upload(skin.slim, () -> download(skin.url), reply -> {
      becameActual(skin);
      updateSelf(skin);
    }, problem -> {
      Toasts.error(problem);
      skin.slim = actualSlim;
    });
  }

  /**
   * Skin Changer's Apply ({@code s.apply}): nothing for the skin you already wear; otherwise the saved skin is
   * uploaded, and once that works the outfit you wear gets it and your other skinless outfits get the one you wore.
   * Failures are error toasts.
   */
  static void apply(String hash) {
    Skin skin = skins.containsKey(hash) ? skins.get(hash) : lunarLibrary.get(hash);
    if (skin == null || hash.equals(actual())) return;
    String previous = actual;
    upload(skin.slim, () -> download(skin.url), reply -> {
      becameActual(skin);
      Locker.applySkin(previous, skin.hash);
    }, Toasts::error);
  }

  /** Lunar's {@code s.f}: the skin is now the one you wear, here and on your own model. */
  private static void becameActual(Skin skin) {
    actual = skin.hash;
    actualSlim = skin.slim;
    actualAccount = Minecraft.getInstance().getSession().getProfile().getId();
    appliedAccount = actualAccount;
    applied = skin.hash;
    texture(skin);
    updateSelf(skin);
  }

  /** Where an upload's image comes from: null means there's none (Lunar's invalid-link message). */
  private interface Image {
    byte[] get() throws Exception;
  }

  /**
   * Lunar's skin change ({@code u.k.a}): the image is sent to Mojang as a multipart upload with its variant, and
   * {@code success} gets the reply on the game thread, or {@code failure} Lunar's message. A second change while one
   * is under way gets the busy toast; a reply that arrives after an account switch is ignored.
   */
  private static void upload(boolean slim, Image image, java.util.function.Consumer<JsonObject> success, java.util.function.Consumer<String> failure) {
    Session session = Minecraft.getInstance().getSession();
    UUID account = session.getProfile().getId();
    if (uploading) {
      Toasts.show(BUSY, true);
      return;
    }
    uploading = true;
    worker.execute(
        () -> {
          String problem;
          JsonObject reply = null;
          try {
            byte[] bytes = image.get();
            if (bytes == null) problem = INVALID_SKIN;
            else {
              HttpResponse<String> response = post(multipart(slim ? "slim" : "classic", bytes), session.getAccessToken());
              problem = uploadFailure(response.statusCode(), response.body());
              if (problem == null) reply = replyJson(response.body());
            }
          } catch (Exception error) {
            problem = "Unexpected error: " + error.getMessage();
          }
          String message = problem;
          JsonObject profile = reply;
          Minecraft.getInstance()
              .executeTask(
                  () -> {
                    uploading = false;
                    if (!account.equals(Minecraft.getInstance().getSession().getProfile().getId())) return;
                    if (message != null) failure.accept(message);
                    else success.accept(profile);
                  });
        });
  }

  /** Lunar's message when Mojang can't read the image, or there's none at the link. */
  static final String INVALID_SKIN = "Invalid skin URL. Please provide a direct link to the skin's image.";

  /**
   * Lunar's message for a skin upload reply, or null when it worked: HTTP 200 whose body has no {@code "message"}
   * (Lunar takes that message as the failure).
   */
  static String uploadFailure(int status, String body) {
    if (status == 200) {
      com.google.gson.JsonElement message = replyJson(body).get("message");
      return message != null && message.isJsonPrimitive() ? message.getAsString() : null;
    }
    if (status == 429) return "Rate limited by Mojang. Please try again later.";
    try {
      String error = new JsonParser().parse(body).getAsJsonObject().get("errorMessage").getAsString();
      if (error.equals("Could not read image data.") || error.equals("Invalid skin image")) return INVALID_SKIN;
    } catch (RuntimeException unreadable) {
    }
    return "Non-200 status code " + status + " received from server" + (body.isEmpty() ? "" : " (body: " + body + ")");
  }

  /** A reply body as JSON, as Lunar reads it ({@code u.k.a.qx}): empty or not an object is {@code {}}. */
  static JsonObject replyJson(String body) {
    if (body.isEmpty()) return new JsonObject();
    JsonElement json = new JsonParser().parse(body);
    return json.isJsonObject() ? json.getAsJsonObject() : new JsonObject();
  }

  /** The ACTIVE skin in a skin upload's reply, as a saved skin named "New skin", or null. */
  static Skin activeSkin(JsonObject profile) {
    try {
      for (JsonElement e : profile.getAsJsonArray("skins")) {
        JsonObject skin = e.getAsJsonObject();
        if ("ACTIVE".equals(skin.get("state").getAsString()))
          return new Skin(skin.get("url").getAsString(), "New skin", "SLIM".equalsIgnoreCase(skin.get("variant").getAsString()), -1);
      }
    } catch (Exception unreadable) {
    }
    return null;
  }

  private static final java.net.http.HttpClient HTTP =
      java.net.http.HttpClient.newBuilder()
          .connectTimeout(java.time.Duration.ofSeconds(15))
          .followRedirects(java.net.http.HttpClient.Redirect.NORMAL)
          .build();
  private static final String BOUNDARY = "lunarviewer" + UUID.randomUUID().toString().replace("-", "");

  /** The image at a skin link (redirects followed, 15 s), or null if there's none. */
  private static byte[] download(String url) throws Exception {
    if (!Viewer.on) throw Viewer.switchedOff();
    Viewer.logRequest("GET " + URI.create(url).getHost() + " (skin image)");
    HttpResponse<byte[]> response =
        HTTP.send(
            HttpRequest.newBuilder(URI.create(url)).timeout(java.time.Duration.ofSeconds(15)).build(),
            HttpResponse.BodyHandlers.ofByteArray());
    byte[] body = response.body();
    return response.statusCode() / 100 != 2 || body == null || body.length == 0 || body.length > 1024 * 1024 ? null : body;
  }

  private static HttpResponse<String> post(byte[] body, String token) throws Exception {
    if (!Viewer.on) throw Viewer.switchedOff();
    Viewer.logRequest("POST api.minecraftservices.com/minecraft/profile/skins (multipart)");
    return HTTP.send(
        HttpRequest.newBuilder(URI.create("https://api.minecraftservices.com/minecraft/profile/skins"))
            .timeout(java.time.Duration.ofSeconds(30))
            .header("Authorization", "Bearer " + token)
            .header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY + "; charset=utf-8")
            .POST(HttpRequest.BodyPublishers.ofByteArray(body))
            .build(),
        HttpResponse.BodyHandlers.ofString());
  }

  /** A multipart/form-data body with {@code variant} and the image as {@code file} ("skin.png", image/png). */
  static byte[] multipart(String variant, byte[] png) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    String head =
        "--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"variant\"\r\n\r\n" + variant + "\r\n"
            + "--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"skin.png\"\r\n"
            + "Content-Type: image/png\r\n\r\n";
    out.writeBytes(head.getBytes(StandardCharsets.UTF_8));
    out.writeBytes(png);
    out.writeBytes(("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.UTF_8));
    return out.toByteArray();
  }

  static Identifier texture(Skin skin) {
    Identifier loaded = textures.get(skin.hash);
    if (loaded != null || !requested.add(skin.hash)) return loaded;
    worker.execute(
        () -> {
          try {
            BufferedImage image =
                ImageIO.read(new ByteArrayInputStream(request(skin.url)));
            if (image == null
                || image.getWidth() != 64
                || (image.getHeight() != 32 && image.getHeight() != 64))
              throw new IOException("Invalid skin dimensions");
            BufferedImage normalized = new SkinImageProcessor().process(image);
            Minecraft.getInstance()
                .executeTask(
                    () -> {
                      textures.put(
                          skin.hash,
                          Minecraft.getInstance()
                              .getTextureManager()
                              .register(
                                  "lunarviewer/skin/" + skin.hash, new DynamicTexture(normalized)));
                      if (skin.hash.equals(applied())) updateSelf(skin);
                    });
          } catch (Exception unavailable) {
          }
        });
    return null;
  }

  private static void updateSelf(Skin skin) {
    Minecraft mc = Minecraft.getInstance();
    if (!Objects.equals(appliedAccount, mc.getSession().getProfile().getId())
        || mc.getNetworkHandler() == null
        || !textures.containsKey(skin.hash)) return;
    PlayerInfo info = mc.getNetworkHandler().getOnlinePlayer(mc.getSession().getProfile().getId());
    if (info == null) return;
    lunarviewer.mixin.PlayerInfoAccessor access = (lunarviewer.mixin.PlayerInfoAccessor) info;
    access.lunarviewer$setLocationSkin(textures.get(skin.hash));
    access.lunarviewer$setSkinType(skin.slim ? "slim" : "default");
    access.lunarviewer$setPlayerTexturesLoaded(true);
  }

  private static void save() {
    if (!loaded) return;
    JsonObject json = new JsonObject();
    for (Skin skin : skins.values()) {
      JsonObject item = new JsonObject();
      item.addProperty("name", skin.name);
      item.addProperty("type", skin.slim ? "slim" : "classic");
      if (skin.favoriteIndex >= 0) item.addProperty("favoriteIndex", skin.favoriteIndex);
      json.add(skin.url, item);
    }
    byte[] bytes = json.toString().getBytes(StandardCharsets.UTF_8);
    worker.execute(
        () -> {
          try {
            Files.createDirectories(file.getParent());
            Path temp = Files.createTempFile(file.getParent(), "skins-", ".tmp");
            try {
              Files.write(temp, bytes);
              Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            } finally {
              Files.deleteIfExists(temp);
            }
          } catch (IOException failure) {
          }
        });
  }

  private static byte[] readFile(Path path, int max) throws IOException {
    if (Files.size(path) > max) throw new IOException("Oversized skin library");
    return Files.readAllBytes(path);
  }

  private static byte[] request(String url) throws IOException {
    return Http.get(url).header("User-Agent", Backend.agent()).bytes(1024 * 1024);
  }
}
