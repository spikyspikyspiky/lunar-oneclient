package lunarviewer;

import java.io.*;
import java.math.BigInteger;
import java.net.*;
import java.nio.*;
import java.security.*;
import java.security.spec.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import javax.crypto.*;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Session;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;
import org.slf4j.Logger;

/** Cosmetic subscriptions and explicit Locker actions. Credentials never enter logs or disk. */
final class Backend {
  private static final Logger LOG = Viewer.LOG;
  /** The launcher User-Agent; the version comes from {@link LauncherVersion}. */
  static String agent() {
    return "Lunar Client Launcher v" + LauncherVersion.current();
  }

  private final String installationId = UUID.randomUUID().toString();
  private static final ExecutorService musicWorker =
      Executors.newSingleThreadExecutor(
          r -> {
            Thread t = new Thread(r, "Lunar music authentication");
            t.setDaemon(true);
            return t;
          });
  private final Set<UUID> subscribed = new HashSet<>();
  private final Map<String, CompletableFuture<Proto>> pending = new ConcurrentHashMap<>();
  private final Map<String, Long> deadlines = new ConcurrentHashMap<>();
  private volatile int generation;
  private volatile boolean resetSubscriptions;
  private volatile Socket socket;
  private volatile boolean connecting;
  private volatile long retryAt;
  private volatile String status = "Waiting for a world";
  /** Short reason the last sign-in or connection failed; null once connected or reset. */
  private volatile String failure;

  String status() {
    return status;
  }

  String failure() {
    return failure;
  }

  void tick(Set<UUID> players) {
    long now = System.currentTimeMillis();
    for (Map.Entry<String, Long> entry : deadlines.entrySet())
      if (now > entry.getValue()) {
        CompletableFuture<Proto> result = pending.remove(entry.getKey());
        deadlines.remove(entry.getKey());
        if (result != null)
          result.completeExceptionally(new IOException("Lunar request timed out"));
      }
    if (resetSubscriptions) {
      subscribed.clear();
      resetSubscriptions = false;
    }
    Socket s = socket;
    if (s == null || !s.isOpen()) {
      if (!connecting && (s == null || s.isClosed()) && System.currentTimeMillis() > retryAt) {
        connecting = true;
        Session session = Minecraft.getMinecraft().getSession();
        final int epoch = generation;
        new Thread(() -> connect(session, epoch), "Lunar viewer authentication").start();
      }
      return;
    }
    Set<UUID> removed = new HashSet<>(subscribed);
    removed.removeAll(players);
    if (!removed.isEmpty()) {
      rpc("subscription.v1.SubscriptionService", "Unsubscribe", ids(removed), p -> {});
      subscribed.removeAll(removed);
      for (UUID id : removed) LunarSprays.removePlayer(id);
    }
    Set<UUID> added = new HashSet<>(players);
    added.removeAll(subscribed);
    if (!added.isEmpty()) {
      subscribed.addAll(added);
      rpc(
          "subscription.v1.SubscriptionService",
          "SubscribeV2",
          ids(added),
          p -> {
            try {
              for (byte[] b : p.all(1)) Viewer.acceptCosmetics(Proto.parse(b));
              for (byte[] b : p.all(2)) Viewer.acceptRadio(Proto.parse(b));
            } catch (IOException e) {
              fail("Invalid cosmetic data");
            }
          });
    }
    if (Viewer.ticks % 600 == 0 || !added.isEmpty())
      rpc(
          "cosmetic.v2.CosmeticService",
          "LoadTabLogos",
          ids(players),
          p -> {
            try {
              Viewer.acceptLogos(p, players);
            } catch (IOException e) {
              fail("Invalid logo data");
            }
          });
  }

  private byte[] ids(Collection<UUID> ids) {
    Proto.Writer w = Proto.write();
    int n = 0;
    for (UUID id : ids) {
      if (++n > 200) break;
      w.bytes(1, Proto.uuid(id));
    }
    return w.build();
  }

  /** Drops the connection and all received data; the next tick reconnects without waiting. */
  void stop() {
    generation++;
    connecting = false;
    retryAt = 0;
    failure = null;
    Socket s = socket;
    socket = null;
    if (s != null) s.close();
    subscribed.clear();
    for (CompletableFuture<Proto> request : pending.values())
      request.completeExceptionally(new IOException("Lunar disconnected"));
    pending.clear();
    deadlines.clear();
    Viewer.clear();
    status = "Waiting for a world";
  }

  /** Disconnects and retries in 60 seconds. {@code reason} is short and shown in the Locker. */
  private void fail(String reason) {
    failure = reason;
    status = reason + "; retry in 60 seconds";
    retryAt = System.currentTimeMillis() + 60000;
    Socket s = socket;
    socket = null;
    if (s != null) s.close();
    for (CompletableFuture<Proto> request : pending.values())
      request.completeExceptionally(new IOException("Lunar disconnected"));
    pending.clear();
    deadlines.clear();
    Viewer.clear();
  }

  /** Identity sent in the handshake; kept identical to the Forge viewer so Lunar sees the same client. */
  private static final String HANDSHAKE_VERSION = "0.2.0-beta.1";

  /** Build each handshake from the current Minecraft session; no saved launcher accounts. */
  byte[] gameHandshake(Session session, String jwt) {
      byte[] who = Proto.write().bytes(1, Proto.uuid(session.getProfile().getId())).text(2, session.getUsername()).build();
      byte[] version = Proto.write().text(1, "v1_8").number(2, 1).text(3, "1.8.9").build();
      byte[] mod =
          Proto.write()
              .text(1, "lunarviewer")
              .text(2, "Lunar Forge Viewer")
              .text(3, HANDSHAKE_VERSION)
              .number(4, 4)
              .build();
      byte[] game =
          Proto.write()
              .bytes(1, version)
              .bytes(2, Proto.write().text(1, "master").text(3, HANDSHAKE_VERSION).build())
              .bytes(3, Proto.write().bytes(4, new byte[0]).build())
              .bytes(5, mod)
              .build();
      return
          Proto.write()
              .bytes(1, Proto.write().bytes(1, who).number(2, 2).text(3, jwt).build())
              .bytes(2, Proto.write().text(1, LauncherVersion.current()).build())
              .text(3, installationId)
              .text(5, System.getProperty("os.name"))
              .text(6, System.getProperty("os.arch"))
              .bytes(7, Proto.write().text(1, "eng").text(2, "en_us").build())
              .bytes(8, game)
              .build();
  }

  private void connect(Session session, int epoch) {
    try {
      UUID id = session.getProfile().getId();
      if (id == null) throw new IOException("No authenticated profile");
      status = "Authenticating";
      LOG.info("Signing in to Lunar as {}", session.getUsername());
      LauncherVersion.refresh(false);
      String jwt;
      try {
        jwt = authenticate(session, "LAUNCHER_BADLION_AUTHENTICATE", epoch);
      } catch (Rejected rejected) {
        // Lunar raised its minimum launcher version. A newer remote override may fix it; else say so.
        if (!LauncherVersion.refresh(true)) throw rejected.withUpdateHint();
        try {
          jwt = authenticate(session, "LAUNCHER_BADLION_AUTHENTICATE", epoch);
        } catch (Rejected again) {
          throw again.withUpdateHint();
        }
      }
      LOG.info("Signed in to Lunar as {}", session.getUsername());
      final byte[] handshake = gameHandshake(session, jwt);
      Socket ws =
          new Socket("wss://websocket.lunarclientprod.com/game") {
            public void onOpen(ServerHandshake h) {
              send(handshake);
              status = "Connected";
              failure = null;
              LOG.info("Connected to Lunar as {}", session.getUsername());
            }

            public void onMessage(ByteBuffer b) {
              if (socket != this) return;
              try {
                byte[] raw = new byte[b.remaining()];
                b.get(raw);
                Proto p = Proto.parse(raw);
                if (p.has(1)) {
                  Proto r = p.msg(1);
                  String key = Base64.getEncoder().encodeToString(r.data(1));
                  CompletableFuture<Proto> callback = pending.remove(key);
                  deadlines.remove(key);
                  if (callback != null) callback.complete(Proto.parse(r.data(2)));
                } else if (p.has(2)) {
                  Proto push = p.msg(2);
                  if (push.text(1).endsWith("PlayerCosmeticsPushV2"))
                    Viewer.acceptCosmetics(push.msg(2));
                  else if (push.text(1).endsWith("PlayerRadioPush"))
                    Viewer.acceptRadio(push.msg(2));
                  else if (push.text(1).endsWith("emote.v1.UseEmotePush"))
                    LunarEmotes.use(push.msg(2));
                  else if (push.text(1).endsWith("emote.v1.StopEmotePush"))
                    LunarEmotes.stop(push.msg(2));
                  else if (push.text(1).endsWith("spray.v1.UseSprayPush"))
                    LunarSprays.use(push.msg(2));
                  else if (push.text(1).endsWith("spray.v1.RemoveSprayPush"))
                    LunarSprays.remove(push.msg(2));
                }
              } catch (Exception e) {
                LOG.warn("Invalid Lunar message: {}", describe(e));
                fail("Invalid backend response");
              }
            }

            public void onClose(int code, String reason, boolean remote) {
              if (socket != this) return;
              LOG.warn(
                  "Lunar connection closed by {} ({}{})",
                  remote ? "server" : "client",
                  code,
                  reason == null || reason.isEmpty() ? "" : ": " + reason);
              fail(closeReason("Lunar", code, reason));
            }

            public void onError(Exception e) {
              if (socket != this) return;
              LOG.warn("Lunar connection error: {}", describe(e));
              fail("connection failed (" + describe(e) + ")");
            }
          };
      if (epoch != generation) return;
      resetSubscriptions = true;
      socket = ws;
      ws.setConnectionLostTimeout(30);
      ws.connect();
    } catch (Exception e) {
      if (epoch == generation) {
        LOG.warn("Lunar sign-in failed for {}: {}", session.getUsername(), describe(e));
        fail(describe(e));
      }
    } finally {
      if (epoch == generation) connecting = false;
    }
  }

  private String authenticate(Session session, String purpose, int epoch) throws Exception {
    UUID id = session.getProfile().getId();
    if (id == null) throw new IOException("No authenticated profile");
    byte[] who = Proto.write().bytes(1, Proto.uuid(id)).text(2, session.getUsername()).build();
    CompletableFuture<String> token = new CompletableFuture<>();
    Socket auth =
        new Socket("wss://authenticator.lunarclientprod.com/launcher-v3") {
          public void onOpen(ServerHandshake h) {
            send(
                Proto.write()
                    .bytes(1, Proto.write().bytes(1, who).text(2, purpose).build())
                    .build());
          }

          public void onMessage(ByteBuffer b) {
            if (epoch != generation) {
              close();
              return;
            }
            try {
              byte[] raw = new byte[b.remaining()];
              b.get(raw);
              Proto p = Proto.parse(raw);
              if (p.has(1)) {
                Proto challenge = p.msg(1);
                byte[] der = challenge.data(1), nonce = challenge.data(2);
                if (der.length > 4096 || nonce.length > 4096)
                  throw new IOException("Invalid challenge");
                PublicKey key =
                    KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
                KeyGenerator gen = KeyGenerator.getInstance("AES");
                gen.init(128);
                byte[] secret = gen.generateKey().getEncoded();
                MessageDigest sha = MessageDigest.getInstance("SHA-1");
                sha.update(secret);
                sha.update(der);
                String hash = new BigInteger(sha.digest()).toString(16);
                Minecraft.getMinecraft()
                    .getSessionService()
                    .joinServer(session.getProfile(), session.getToken(), hash);
                Cipher rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding");
                rsa.init(Cipher.ENCRYPT_MODE, key);
                send(
                    Proto.write()
                        .bytes(
                            2,
                            Proto.write()
                                .bytes(1, rsa.doFinal(secret))
                                .bytes(2, rsa.doFinal(nonce))
                                .build())
                        .build());
              } else if (p.has(2)) {
                token.complete(p.msg(2).text(1));
                close();
              }
            } catch (Exception e) {
              token.completeExceptionally(
                  new IOException("Authentication failed: " + describe(e), e));
              close();
            }
          }

          public void onClose(int c, String reason, boolean remote) {
            if (token.isDone()) return;
            String message = closeReason("Lunar's authenticator", c, reason);
            token.completeExceptionally(
                httpStatus(reason) == 403 ? new Rejected(message) : new IOException(message));
          }

          public void onError(Exception e) {
            token.completeExceptionally(
                new IOException("Lunar authenticator unreachable: " + describe(e)));
          }
        };
    auth.addHeader("X-Initiator", purpose);

    String jwt;
    try {
      auth.connect();
      jwt = token.get(30, TimeUnit.SECONDS);
    } catch (ExecutionException wrapped) {
      throw wrapped.getCause() instanceof Exception cause ? cause : wrapped;
    } catch (TimeoutException slow) {
      throw new IOException("Lunar authenticator timed out");
    } finally {
      auth.close();
    }
    if (epoch != generation) throw new IOException("Session changed");
    return jwt;
  }

  /** The music service requires a separately scoped token; it is never written to disk. */
  CompletableFuture<String> requestMusicJwt() {
    Session session = Minecraft.getMinecraft().getSession();
    int epoch = generation;
    return CompletableFuture.supplyAsync(
        () -> {
          try {
            String auth = authenticate(session, "GAME_STYNGR_JWT", epoch);
            HttpURLConnection connection =
                (HttpURLConnection)
                    new URL("https://api.lunarclientprod.com/styngr/jwt").openConnection();
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Authorization", auth);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("User-Agent", agent());
            connection.setRequestProperty("x-installation-id", installationId);
            try {
              byte[] body =
                  "{\"platform\":\"GAME\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
              try (OutputStream out = connection.getOutputStream()) {
                out.write(body);
              }
              if (connection.getResponseCode() != 200)
                throw new IOException("Music authentication rejected");
              ByteArrayOutputStream bytes = new ByteArrayOutputStream();
              try (InputStream in = connection.getInputStream()) {
                byte[] block = new byte[4096];
                int n;
                while ((n = in.read(block)) != -1) {
                  if (bytes.size() + n > 65536)
                    throw new IOException("Music authentication response exceeds limit");
                  bytes.write(block, 0, n);
                }
              }
              com.google.gson.JsonObject json =
                  new com.google.gson.JsonParser().parse(bytes.toString("UTF-8")).getAsJsonObject();
              if (epoch != generation || !json.has("styngrJwt"))
                throw new IOException("Music session unavailable");
              return json.get("styngrJwt").getAsString();
            } finally {
              connection.disconnect();
            }
          } catch (Exception failure) {
            throw new CompletionException(new IOException("Music authentication unavailable"));
          }
        },
        musicWorker);
  }

  /**
   * A short, user-facing description of a failure. Exception messages here come from Mojang's
   * session service, the websocket library or this class; none of them contain credentials.
   */
  static String describe(Throwable e) {
    String message = e.getMessage();
    if (message == null || message.isEmpty()) return e.getClass().getSimpleName();
    message = message.replaceAll("\\s+", " ").trim();
    return message.length() > 120 ? message.substring(0, 117) + "..." : message;
  }

  /**
   * Describes a websocket close. A rejected upgrade (Java-WebSocket reports it as close 1002 with
   * "Invalid status code received: 403 ...") reads as "refused the connection (HTTP 403)".
   */
  static String closeReason(String who, int code, String reason) {
    int http = httpStatus(reason);
    if (http > 0) return who + " refused the connection (HTTP " + http + ")";
    return who + " closed the connection (" + code + (reason == null || reason.isEmpty() ? "" : ", " + reason) + ")";
  }

  /** The HTTP status of a rejected websocket upgrade from its close reason, or -1. */
  static int httpStatus(String reason) {
    java.util.regex.Matcher http =
        java.util.regex.Pattern.compile("Invalid status code received: (\\d{3})")
            .matcher(reason == null ? "" : reason);
    return http.find() ? Integer.parseInt(http.group(1)) : -1;
  }

  /** The authenticator refused the upgrade with HTTP 403: usually a launcher version below Lunar's minimum. */
  private static final class Rejected extends IOException {
    Rejected(String message) {
      super(message);
    }

    IOException withUpdateHint() {
      return new IOException(getMessage() + "; the mod may need an update");
    }
  }

  String installationId() {
    return installationId;
  }

  private void rpc(String service, String method, byte[] payload, Consumer<Proto> callback) {
    request(service, method, payload).thenAccept(callback);
  }

  CompletableFuture<Proto> request(String service, String method, byte[] payload) {
    CompletableFuture<Proto> result = new CompletableFuture<>();
    Socket active = socket;
    if (active == null || !active.isOpen() || pending.size() >= 32) {
      result.completeExceptionally(new IOException("Lunar is not ready"));
      return result;
    }
    UUID requestId = UUID.randomUUID();
    byte[] rid =
        ByteBuffer.allocate(16)
            .putLong(requestId.getMostSignificantBits())
            .putLong(requestId.getLeastSignificantBits())
            .array();
    String key = Base64.getEncoder().encodeToString(rid);
    pending.put(key, result);
    deadlines.put(key, System.currentTimeMillis() + 15000);
    try {
      active.send(
          Proto.write()
              .bytes(1, rid)
              .text(2, "lunarclient.websocket." + service)
              .text(3, method)
              .bytes(4, payload)
              .build());
    } catch (RuntimeException failure) {
      pending.remove(key);
      deadlines.remove(key);
      result.completeExceptionally(new IOException("Lunar request failed"));
    }
    return result;
  }

  boolean connected() {
    return socket != null && socket.isOpen();
  }

  private abstract static class Socket extends WebSocketClient {
    Socket(String uri) {
      super(URI.create(uri), headers());
    }

    private static Map<String, String> headers() {
      Map<String, String> h = new HashMap<>();
      h.put("User-Agent", agent());
      h.put("Accept", "application/x-protobuf");
      return h;
    }

    public void onMessage(String s) {}

    public void onClose(int c, String r, boolean b) {}

    public void onError(Exception e) {}
  }
}
