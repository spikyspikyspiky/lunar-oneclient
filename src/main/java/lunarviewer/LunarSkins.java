package lunarviewer;

import com.google.gson.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.client.renderer.ImageBufferDownload;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.Session;

/** Saved skin library and explicit Mojang skin changes, following the native Locker flow. */
final class LunarSkins {
  static final class Skin {
    final String hash, url;
    String name;
    boolean slim, favorite;

    Skin(String url, String name, boolean slim, boolean favorite) throws IOException {
      this.url = skinUrl(url);
      this.hash = this.url.substring(this.url.lastIndexOf('/') + 1);
      this.name = name;
      this.slim = slim;
      this.favorite = favorite;
    }
  }

  private static final Map<String, Skin> skins = new LinkedHashMap<>();
  private static final Map<String, ResourceLocation> textures = new HashMap<>();
  private static final Set<String> requested = new HashSet<>();
  private static final ExecutorService worker =
      Executors.newSingleThreadExecutor(
          r -> {
            Thread t = new Thread(r, "Lunar saved skins");
            t.setDaemon(true);
            return t;
          });
  private static boolean initialized, busy;
  private static String message = "", applied = "";
  private static Path file;
  private static UUID appliedAccount;

  static String status() {
    return message;
  }

  /** Forgets the applied skin and status after an in-game account switch; saved skins stay. */
  static void accountChanged() {
    applied = "";
    appliedAccount = null;
    message = "";
  }

  static String applied() {
    return Objects.equals(
            appliedAccount, Minecraft.getMinecraft().getSession().getProfile().getId())
        ? applied
        : "";
  }

  static void initialize() {
    if (initialized) return;
    initialized = true;
    file =
        Minecraft.getMinecraft().mcDataDir.toPath().resolve("config/lunarviewer/saved_skins.json");
    worker.execute(
        () -> {
          try {
            Path source =
                Files.isRegularFile(file)
                    ? file
                    : Paths.get(
                        System.getProperty("user.home"),
                        ".lunarclient/settings/game/saved_skins.json");
            Map<String, Skin> loaded =
                Files.isRegularFile(source)
                    ? parse(new String(readFile(source, 2 * 1024 * 1024), StandardCharsets.UTF_8))
                    : new LinkedHashMap<>();
            Minecraft.getMinecraft()
                .addScheduledTask(
                    () -> {
                      skins.putAll(loaded);
                      message = "Saved skins ready";
                    });
          } catch (Exception failure) {
            Minecraft.getMinecraft()
                .addScheduledTask(() -> message = "Saved skins could not be loaded");
          }
        });
  }

  static List<Skin> list() {
    initialize();
    List<Skin> result = new ArrayList<>(skins.values());
    result.sort(
        Comparator.<Skin>comparingInt(s -> s.favorite ? 0 : 1)
            .thenComparing(s -> s.name.toLowerCase(Locale.ROOT)));
    return result;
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
                value.has("favorite") && value.get("favorite").getAsBoolean());
        result.put(skin.hash, skin);
      }
      return result;
    } catch (RuntimeException invalid) {
      throw new IOException("Invalid saved skins");
    }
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

  static void add(String input) {
    initialize();
    if (busy) return;
    String query = input.trim();
    if (!query.matches("[A-Za-z0-9_]{1,16}") && !query.startsWith("http")) {
      message = "Enter a username or Minecraft texture URL";
      return;
    }
    busy = true;
    message = "Finding skin...";
    worker.execute(
        () -> {
          try {
            Skin skin;
            if (query.startsWith("http")) skin = new Skin(query, "New skin", false, false);
            else {
              JsonObject profile =
                  getJson("https://api.mojang.com/users/profiles/minecraft/" + query);
              String id = profile.get("id").getAsString();
              if (!id.matches("[0-9a-fA-F]{32}")) throw new IOException("Invalid profile");
              JsonObject session =
                  getJson("https://sessionserver.mojang.com/session/minecraft/profile/" + id);
              JsonObject texture = null;
              for (JsonElement e : session.getAsJsonArray("properties")) {
                JsonObject property = e.getAsJsonObject();
                if (property.get("name").getAsString().equals("textures")) {
                  JsonObject body =
                      new JsonParser()
                          .parse(
                              new String(
                                  Base64.getDecoder().decode(property.get("value").getAsString()),
                                  StandardCharsets.UTF_8))
                          .getAsJsonObject();
                  texture = body.getAsJsonObject("textures").getAsJsonObject("SKIN");
                  break;
                }
              }
              if (texture == null) throw new IOException("No skin found");
              skin =
                  new Skin(
                      texture.get("url").getAsString(),
                      query + "'s skin",
                      texture.has("metadata")
                          && "slim"
                              .equals(
                                  texture.getAsJsonObject("metadata").get("model").getAsString()),
                      false);
            }
            Minecraft.getMinecraft()
                .addScheduledTask(
                    () -> {
                      skins.put(skin.hash, skin);
                      busy = false;
                      message = "Skin added";
                      save();
                    });
          } catch (Exception failure) {
            Minecraft.getMinecraft()
                .addScheduledTask(
                    () -> {
                      busy = false;
                      message = "Could not find that skin";
                    });
          }
        });
  }

  static void rename(String hash, String name) {
    Skin skin = skins.get(hash);
    if (skin == null || name.trim().isEmpty() || name.length() > 64) return;
    skin.name = name.trim();
    save();
  }

  static void favorite(String hash) {
    Skin skin = skins.get(hash);
    if (skin != null) {
      skin.favorite = !skin.favorite;
      save();
    }
  }

  static void remove(String hash) {
    if (skins.remove(hash) != null) {
      save();
      message = "Removed from saved skins";
    }
  }

  static void setSlim(String hash, boolean slim) {
    Skin skin = skins.get(hash);
    if (skin != null) {
      skin.slim = slim;
      save();
    }
  }

  static void apply(String hash) {
    Skin skin = skins.get(hash);
    if (skin == null || busy) return;
    Session session = Minecraft.getMinecraft().getSession();
    UUID account = session.getProfile().getId();
    String url = skin.url;
    boolean slim = skin.slim;
    busy = true;
    message = "Applying skin...";
    worker.execute(
        () -> {
          try {
            JsonObject body = new JsonObject();
            body.addProperty("variant", slim ? "slim" : "classic");
            body.addProperty("url", url);
            request(
                "https://api.minecraftservices.com/minecraft/profile/skins",
                session.getToken(),
                body.toString());
            Minecraft.getMinecraft()
                .addScheduledTask(
                    () -> {
                      busy = false;
                      if (!account.equals(
                          Minecraft.getMinecraft().getSession().getProfile().getId())) return;
                      appliedAccount = account;
                      applied = hash;
                      message = "Skin applied; other players may need you to rejoin";
                      texture(skin);
                      updateSelf(skin);
                      Locker.setOutfitSkin(hash);
                    });
          } catch (Exception failure) {
            Minecraft.getMinecraft()
                .addScheduledTask(
                    () -> {
                      busy = false;
                      message = "Mojang did not confirm the skin change";
                    });
          }
        });
  }

  static ResourceLocation texture(Skin skin) {
    ResourceLocation loaded = textures.get(skin.hash);
    if (loaded != null || !requested.add(skin.hash)) return loaded;
    worker.execute(
        () -> {
          try {
            BufferedImage image =
                ImageIO.read(new ByteArrayInputStream(request(skin.url, null, null)));
            if (image == null
                || image.getWidth() != 64
                || (image.getHeight() != 32 && image.getHeight() != 64))
              throw new IOException("Invalid skin dimensions");
            BufferedImage normalized = new ImageBufferDownload().parseUserSkin(image);
            Minecraft.getMinecraft()
                .addScheduledTask(
                    () -> {
                      textures.put(
                          skin.hash,
                          Minecraft.getMinecraft()
                              .getTextureManager()
                              .getDynamicTextureLocation(
                                  "lunarviewer/skin/" + skin.hash, new DynamicTexture(normalized)));
                      if (skin.hash.equals(applied())) updateSelf(skin);
                    });
          } catch (Exception failure) {
            Minecraft.getMinecraft()
                .addScheduledTask(
                    () -> {
                      message = "Skin preview unavailable";
                    });
          }
        });
    return null;
  }

  private static void updateSelf(Skin skin) {
    Minecraft mc = Minecraft.getMinecraft();
    if (!Objects.equals(appliedAccount, mc.getSession().getProfile().getId())
        || mc.getNetHandler() == null
        || !textures.containsKey(skin.hash)) return;
    NetworkPlayerInfo info = mc.getNetHandler().getPlayerInfo(mc.getSession().getProfile().getId());
    if (info == null) return;
    lunarviewer.mixin.NetworkPlayerInfoAccessor access = (lunarviewer.mixin.NetworkPlayerInfoAccessor) info;
    access.lunarviewer$setLocationSkin(textures.get(skin.hash));
    access.lunarviewer$setSkinType(skin.slim ? "slim" : "default");
    access.lunarviewer$setPlayerTexturesLoaded(true);
  }

  private static void save() {
    JsonObject json = new JsonObject();
    for (Skin skin : skins.values()) {
      JsonObject item = new JsonObject();
      item.addProperty("name", skin.name);
      item.addProperty("type", skin.slim ? "slim" : "classic");
      item.addProperty("favorite", skin.favorite);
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
            Minecraft.getMinecraft()
                .addScheduledTask(() -> message = "Could not save skin library");
          }
        });
  }

  private static byte[] readFile(Path path, int max) throws IOException {
    if (Files.size(path) > max) throw new IOException("Oversized skin library");
    return Files.readAllBytes(path);
  }

  private static JsonObject getJson(String url) throws IOException {
    return new JsonParser()
        .parse(new String(request(url, null, null), StandardCharsets.UTF_8))
        .getAsJsonObject();
  }

  private static byte[] request(String url, String token, String body) throws IOException {
    HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
    connection.setConnectTimeout(10000);
    connection.setReadTimeout(10000);
    connection.setInstanceFollowRedirects(false);
    connection.setRequestProperty("User-Agent", Backend.agent());
    if (token != null) connection.setRequestProperty("Authorization", "Bearer " + token);
    try {
      if (body != null) {
        connection.setDoOutput(true);
        connection.setRequestMethod("POST");
        connection.setRequestProperty("Content-Type", "application/json");
        try (OutputStream out = connection.getOutputStream()) {
          out.write(body.getBytes(StandardCharsets.UTF_8));
        }
      }
      if (connection.getResponseCode() != 200) throw new IOException("Skin request failed");
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      try (InputStream in = connection.getInputStream()) {
        byte[] block = new byte[8192];
        int n;
        while ((n = in.read(block)) != -1) {
          if (bytes.size() + n > 1024 * 1024) throw new IOException("Skin response exceeds limit");
          bytes.write(block, 0, n);
        }
      }
      return bytes.toByteArray();
    } finally {
      connection.disconnect();
    }
  }
}
