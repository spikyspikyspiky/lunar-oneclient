package lunarviewer;

import java.io.*;
import java.math.BigInteger;
import java.net.*;
import java.nio.*;
import java.security.*;
import java.security.spec.*;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Session;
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

  private final String installationId = Installation.id();
  /** Lunar's request ids: a counter from 1 per connection, sent as decimal text ({@code client.b.j}). */
  private final java.util.concurrent.atomic.AtomicInteger requestIds = new java.util.concurrent.atomic.AtomicInteger(1);
  /** Client thread only; {@link #resetSubscriptions} hands resets over from other threads. */
  private final Subscriptions subscriptions = new Subscriptions();
  private final Map<String, CompletableFuture<Proto>> pending = new ConcurrentHashMap<>();
  private final Map<String, Long> deadlines = new ConcurrentHashMap<>();
  private volatile int generation;
  private volatile boolean resetSubscriptions;
  private volatile Socket socket;
  private volatile boolean connecting;
  /**
   * Lunar's reconnect ({@code client.b.e}): after a close the next attempt waits 15 s, or 1 s when the server's
   * {@code WebSocketRichClosePush} asked for IMMEDIATE. Each attempt doubles the wait, up to 120 s.
   */
  private volatile long retryAt, retryDelay = FIRST_DELAY;
  private static final long NORMAL_DELAY = 15_000, IMMEDIATE_DELAY = 1_000, MAX_DELAY = 120_000;
  /** Before any close, a failed first sign-in retries after 15 s, as Lunar's fallback reconnect state does. */
  private static final long FIRST_DELAY = NORMAL_DELAY / 2;
  /**
   * How many fast retries this account's sign-in has had after a failed has-joined check ("Invalid session
   * (HTTP_ERROR_204)"): Mojang keeps one pending join per account, and a join by a mod that doesn't take
   * {@link SessionJoinLock} (OneClient's PolyPlus) can replace ours before the authenticator checks it. The retries
   * follow Lunar's session-join backoff ({@code util.bc}: 3 s, then 6 s, which Lunar applies to a 429 from 1.19 on);
   * after them, Lunar's 15 s reconnect schedule resumes.
   */
  private volatile int joinRaceRetries;
  /** {@code util.bc}'s backoff for session-join retries. */
  private static final long[] JOIN_RACE_DELAYS = {3_000, 6_000};
  /** The last close push's {@code reconnect_authenticator_jwt}: reused until its {@code exp} instead of signing in again. */
  private volatile String reconnectJwt;
  /** The rich close push the server sent on the open socket, read when it closes. */
  private volatile Proto closePush;
  private volatile String status = "Not connected";
  /** Short reason the last sign-in or connection failed; null once connected or reset. */
  private volatile String failure;

  String status() {
    return status;
  }

  String failure() {
    return failure;
  }

  /**
   * One client tick: {@code players} are the player entities in your world that Lunar would subscribe to (not you,
   * no NPCs; empty outside a world). Connects when needed and sends subscription batches.
   */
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
      subscriptions.reset();
      resetSubscriptions = false;
    }
    Socket s = socket;
    if (s == null || !s.isOpen()) {
      if (!connecting && (s == null || s.isClosed()) && now >= retryAt) {
        connecting = true;
        retryDelay = Math.min(retryDelay * 2, MAX_DELAY);
        retryAt = now + retryDelay;
        Session session = Minecraft.getInstance().getSession();
        final int epoch = generation;
        new Thread(() -> connect(session, epoch), "Lunar viewer authentication").start();
      }
      return;
    }
    subscriptions.tick(players, now, this::subscribe, this::unsubscribe, TabLogos::left);
    // Lunar's game sends an empty GameHeartbeat whenever its tick count since launch reaches a whole minute
    // (client.a: ticks / 20 % 60 == 0 on its once-a-second event); without traffic the server closes the socket.
    if (Viewer.ticks % 1200 == 0)
      request("heartbeat.v1.HeartbeatService", "GameHeartbeat", new byte[0]);
  }

  /** Lunar's server change ({@link Subscriptions#serverChanged}). Client thread. */
  void serverChanged() {
    subscriptions.serverChanged();
  }

  /** A respawn or dimension change ({@link Subscriptions#worldReplaced}). Client thread. */
  void worldReplaced() {
    subscriptions.worldReplaced();
  }

  /** {@code SubscribeV2}; the reply carries the players' cosmetics and radio pushes. Failures are ignored, as in Lunar. */
  private void subscribe(List<UUID> players) {
    request("subscription.v1.SubscriptionService", "SubscribeV2", ids(players))
        .thenAccept(
            p -> {
              for (byte[] b : p.all(1)) accept("cosmetics", () -> Viewer.acceptCosmetics(Proto.parse(b)));
              for (byte[] b : p.all(2)) accept("radio", () -> Viewer.acceptRadio(Proto.parse(b)));
            });
  }

  private void unsubscribe(List<UUID> players) {
    request("subscription.v1.SubscriptionService", "Unsubscribe", ids(players));
    players.forEach(Viewer::removePlayer);
  }

  private interface DataTask {
    void run() throws Exception;
  }

  /** Applies one received entry. Bad data is logged and skipped; it never drops the connection. */
  private static void accept(String what, DataTask task) {
    try {
      task.run();
    } catch (Exception e) {
      LOG.warn("Skipped invalid Lunar {} data: {}", what, describe(e));
    }
  }

  private static byte[] ids(Collection<UUID> ids) {
    Proto.Writer w = Proto.write();
    for (UUID id : ids) w.bytes(1, Proto.uuid(id));
    return w.build();
  }

  /**
   * Drops the connection and all received data; the next tick reconnects without waiting.
   * Synchronized with the socket install in {@link #connect} so an old account's socket can't
   * slip in after this.
   */
  synchronized void stop() {
    generation++;
    connecting = false;
    retryAt = 0;
    retryDelay = FIRST_DELAY;
    reconnectJwt = null;
    failure = null;
    joinRaceRetries = 0;
    Socket s = socket;
    socket = null;
    if (s != null) s.close();
    resetSubscriptions = true;
    for (CompletableFuture<Proto> request : pending.values())
      request.completeExceptionally(new IOException("Lunar disconnected"));
    pending.clear();
    deadlines.clear();
    Viewer.clear();
    status = "Not connected";
  }

  /**
   * The socket closed: the next attempt waits as Lunar's does, 1 s if the close push asked for IMMEDIATE, else 15 s,
   * and keeps the push's reconnect JWT (or the previous one when it has none).
   */
  private void closed(String reason, Proto push) {
    retryDelay = push != null && push.num(1) == 1 ? IMMEDIATE_DELAY : NORMAL_DELAY;
    retryAt = System.currentTimeMillis() + retryDelay;
    String jwt = push == null ? "" : push.text(3);
    if (!jwt.isEmpty()) reconnectJwt = jwt;
    fail(reason);
  }

  /** The game socket's close code for "Too many connections, try again later". */
  private static final int TRY_AGAIN_LATER = 1013;

  /** A launch-API answer at least this old is asked again after a 1013 ({@link LaunchApi#renew}). */
  private static final long CANARY_RENEW_MS = 10 * 60_000;

  /**
   * The game socket closes a handshake without a canary token it accepts with 1013 "Too many connections, try again
   * later", right after the handshake (since 2026-12-10; the game build presented doesn't matter). The mod asks the
   * launch API once per launch, so if this launch's token is old enough the next attempt asks for a new one.
   */
  private void refusedCanary() {
    if (LaunchApi.renew(CANARY_RENEW_MS)) LOG.info("Lunar refused the connection; asking its launch API for a new canary token");
  }

  /** This launch's canary token from Lunar's launch API, or "" (the game socket then refuses the handshake). */
  private String canaryToken() {
    try {
      String token = LaunchApi.canaryToken(LaunchApi.response(installationId));
      if (token.isEmpty()) LOG.warn("Lunar's launch API sent no canary token");
      return token;
    } catch (IOException unavailable) {
      LOG.warn("No canary token from Lunar's launch API: {}", describe(unavailable));
      return "";
    }
  }

  /** Disconnects; the next attempt is due at {@link #retryAt}. {@code reason} is short and shown in the Locker. */
  private void fail(String reason) {
    failure = reason;
    status = reason + "; retrying in " + Math.max(1, (retryAt - System.currentTimeMillis() + 999) / 1000) + " s";
    Socket s = socket;
    socket = null;
    if (s != null) s.close();
    for (CompletableFuture<Proto> request : pending.values())
      request.completeExceptionally(new IOException("Lunar disconnected"));
    pending.clear();
    deadlines.clear();
    Viewer.clear();
  }

  /**
   * What Lunar's game sends for a launch value its launcher didn't pass ({@code --launchId}, {@code --overwolfMuid},
   * {@code --sentryTraceId}): the mod has none of these, so it says so the same way instead of inventing one.
   */
  static final String NOT_SUPPLIED = "not supplied";
  /** The GL extensions Lunar lists in the handshake, read once on the render thread ({@link #readGlExtensions}). */
  private static volatile List<String> glExtensions = List.of();

  /**
   * The game handshake, shaped like Lunar's ({@code client.a.oF}): your identity and JWT, the launcher version it
   * presents ({@link LauncherVersion}), its installation id, this machine's OS, release and architecture, your
   * Minecraft language, Minecraft 1.8 with the Lunar build it presents ({@link ClientVersion}: branch, full commit,
   * version; UI branch and commit), "in menus", Lunar's modpack with its "not supplied" defaults, this GPU's GL
   * extensions, and the launch API's canary token ({@link LaunchApi#canaryToken}; left out when empty). Ichor modules
   * and installed mods are Lunar's own and left out; the launch id and Overwolf id say "not supplied", as Lunar's do
   * without its launcher's arguments. 2.23.33's GPU and processor names (game fields 13 and 14) are left out too: the
   * server doesn't need them.
   */
  byte[] gameHandshake(Session session, String jwt, String canaryToken) {
    byte[] who = Proto.write().bytes(1, Proto.uuid(session.getProfile().getId())).text(2, session.getUsername()).build();
    ClientVersion.Build build = ClientVersion.build();
    Proto.Writer game =
        Proto.write()
            .bytes(1, Proto.write().text(1, "v1_8").build())
            .bytes(2, Proto.write().text(1, build.branch()).text(2, build.fullGitHash()).text(3, "v" + build.version()).build())
            .bytes(3, Proto.write().bytes(4, new byte[0]).build())
            .bytes(6, Proto.write().text(1, NOT_SUPPLIED).text(4, NOT_SUPPLIED).text(5, NOT_SUPPLIED).text(6, NOT_SUPPLIED).build());
    for (String extension : glExtensions) game.text(7, extension);
    game.text(8, NOT_SUPPLIED);
    game.bytes(12, Proto.write().text(1, build.uiBranch()).text(2, build.uiGitHash()).build());
    Minecraft mc = Minecraft.getInstance();
    String language = mc == null || mc.options == null ? "en_US" : mc.options.language;
    Proto.Writer handshake = Proto.write()
        .bytes(1, Proto.write().bytes(1, who).number(2, 2).text(3, jwt).build())
        .bytes(2, Proto.write().text(1, LauncherVersion.current()).build())
        .text(3, installationId)
        .text(5, System.getProperty("os.name"))
        .text(6, Objects.requireNonNullElse(System.getenv("PROCESSOR_ARCHITECTURE"), System.getProperty("os.arch")))
        .bytes(7, Proto.write().text(2, language).build())
        .bytes(8, game.build());
    if (!canaryToken.isEmpty()) handshake.text(10, canaryToken);
    return handshake.text(11, System.getProperty("os.version")).text(12, NOT_SUPPLIED).build();
  }

  /** Lunar's GL extension list: indexed strings on GL 3.0+, else the space-separated string. Render thread. */
  static void readGlExtensions() {
    if (!glExtensions.isEmpty()) return;
    try {
      List<String> list = new ArrayList<>();
      if (org.lwjgl.opengl.GLContext.getCapabilities().OpenGL30) {
        int count = org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_NUM_EXTENSIONS);
        for (int i = 0; i < count; i++) list.add(org.lwjgl.opengl.GL30.glGetStringi(org.lwjgl.opengl.GL11.GL_EXTENSIONS, i));
      } else {
        String all = org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_EXTENSIONS);
        if (all != null) for (String extension : all.split(" ")) if (!extension.isEmpty()) list.add(extension);
      }
      glExtensions = List.copyOf(list);
    } catch (RuntimeException unavailable) {
      LOG.warn("GL extensions unavailable: {}", describe(unavailable));
    }
  }

  private void connect(Session session, int epoch) {
    try {
      if (!Viewer.on) throw Viewer.switchedOff();
      UUID id = session.getProfile().getId();
      if (id == null) throw new IOException("No authenticated profile");
      status = "Authenticating";
      LOG.info("Signing in to Lunar as {}", session.getUsername());
      LauncherVersion.refresh();
      String jwt = reconnectJwt;
      if (jwt != null && unexpired(jwt, System.currentTimeMillis())) {
        // Lunar skips the authenticator (and the Mojang join) while the server's reconnect JWT is valid.
        LOG.info("Reconnecting to Lunar as {} with its reconnect token", session.getUsername());
      } else {
        reconnectJwt = null;
        try {
          jwt = authenticate(session, epoch);
        } catch (Rejected rejected) {
          // Lunar raised its minimum game version: read the current lunar.jar's build (and, if this launch reused a
          // cached release-feed answer, the launcher's) and try once more with it.
          boolean launcher = LauncherVersion.recheck();
          if (!ClientVersion.refresh(installationId) && !launcher) throw rejected.withUpdateHint();
          LOG.info("Lunar's authenticator refused the old version; signing in again as {}", ClientVersion.current());
          try {
            jwt = authenticate(session, epoch);
          } catch (Rejected again) {
            throw again.withUpdateHint();
          }
        }
        LOG.info("Signed in to Lunar as {}", session.getUsername());
      }
      final byte[] handshake = gameHandshake(session, jwt, canaryToken());
      Socket ws =
          new Socket("wss://websocket.lunarclientprod.com/game", Map.of("sentry-trace", NOT_SUPPLIED, "User-Agent", ClientVersion.agent()), CONNECT_TIMEOUT) {
            public void onOpen(ServerHandshake h) {
              // close() is a no-op while connecting, so a socket replaced or stopped mid-handshake
              // only learns it here. Close it before it sends the old handshake.
              if (socket != this) {
                close();
                return;
              }
              send(handshake);
              Viewer.logRequest("websocket /game handshake");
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
                  String key = r.text(1);
                  CompletableFuture<Proto> callback = pending.remove(key);
                  deadlines.remove(key);
                  if (callback != null) callback.complete(Proto.parse(r.data(2)));
                } else if (p.has(2)) {
                  Proto push = p.msg(2);
                  if (push.text(1).endsWith("protocol.v1.WebSocketRichClosePush"))
                    closePush = push.msg(2);
                  else if (push.text(1).endsWith("PlayerCosmeticsPushV2"))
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
                  else if (push.text(1).endsWith("notification.v1.DisplayNotificationPush"))
                    notification(push.msg(2));
                  else if (push.text(1).contains("Refresh")) {
                    String type = push.text(1);
                    Minecraft.getInstance().executeTask(() -> Locker.reload(type));
                  }
                }
              } catch (Exception e) {
                // Bad data is skipped; it never drops the connection.
                LOG.warn("Skipped invalid Lunar message: {}", describe(e));
              }
            }

            public void onClose(int code, String reason, boolean remote) {
              if (socket != this) return;
              LOG.warn(
                  "Lunar connection closed by {} ({}{})",
                  remote ? "server" : "client",
                  code,
                  reason == null || reason.isEmpty() ? "" : ": " + reason);
              Proto push = closePush;
              closePush = null;
              if (push != null) LOG.info("Lunar's close push: reconnect {}, reason \"{}\"", push.num(1), push.text(2));
              closed(closeReason("Lunar", code, reason), push);
              if (remote && code == TRY_AGAIN_LATER) refusedCanary();
            }

            public void onError(Exception e) {
              // Java-WebSocket follows an error with onClose, which handles the reconnect.
              if (socket == this) LOG.warn("Lunar connection error: {}", describe(e));
            }
          };
      synchronized (this) {
        if (epoch != generation) return;
        resetSubscriptions = true;
        requestIds.set(1);
        closePush = null;
        socket = ws;
      }
      // Lunar keeps Java-WebSocket's 60 s ping and gives the TCP connect 30 s. A stalled TLS handshake or upgrade
      // would otherwise sit on "Connecting" forever; on timeout the library closes the half-open socket.
      if (!ws.connectBlocking(CONNECT_TIMEOUT, TimeUnit.MILLISECONDS) && epoch == generation && socket == ws) {
        LOG.warn("Lunar connection timed out");
        ws.close();
      }
    } catch (Exception e) {
      if (epoch == generation) {
        LOG.warn("Lunar sign-in failed for {}: {}", session.getUsername(), describe(e));
        if (joinRaceRetries < JOIN_RACE_DELAYS.length && describe(e).contains("HTTP_ERROR_204"))
          retryAt = System.currentTimeMillis() + JOIN_RACE_DELAYS[joinRaceRetries++];
        fail(describe(e));
      }
    } finally {
      if (epoch == generation) connecting = false;
    }
  }

  private static final int CONNECT_TIMEOUT = 30_000;

  /** Whether a JWT's {@code exp} (seconds) is still ahead of {@code now} (ms); an unreadable one isn't. */
  static boolean unexpired(String jwt, long now) {
    try {
      String[] parts = jwt.split("\\.");
      if (parts.length < 2) return false;
      com.google.gson.JsonObject payload = new com.google.gson.JsonParser()
          .parse(new String(Base64.getUrlDecoder().decode(parts[1]), java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
      return payload.has("exp") && now < payload.get("exp").getAsLong() * 1000;
    } catch (RuntimeException unreadable) {
      return false;
    }
  }

  /** The initiator Lunar's game names when it asks the authenticator for its websocket JWT. */
  private static final String PURPOSE = "GAME_WEBSOCKET";

  /**
   * A JWT from Lunar's authenticator, as Lunar's game gets one ({@code client.b.b}): the {@code /game} endpoint,
   * initiator {@code GAME_WEBSOCKET}, a Mojang session join on the challenge, and the AES-GCM sealed JWT back. The
   * whole exchange holds the {@link SessionJoinLock} lease, so other vendor mods' joins can't replace ours before the
   * authenticator's has-joined check. Before the lease it waits for OneClient's PolyPlus to finish signing in
   * ({@link PolyPlusGate}), so our join can't replace PolyPlus's either.
   */
  private String authenticate(Session session, int epoch) throws Exception {
    long polyPlus = PolyPlusGate.await(session.getProfile().getId());
    if (polyPlus >= PolyPlusGate.WAIT_MS) LOG.warn("PolyPlus was still signing in after {} ms; signing in to Lunar anyway", polyPlus);
    else if (polyPlus >= 100) LOG.info("Waited {} ms for PolyPlus to sign in", polyPlus);
    long asked = System.currentTimeMillis();
    String lease = SessionJoinLock.acquire("lunar");
    long waited = System.currentTimeMillis() - asked;
    if (lease == null) LOG.warn("Another mod held the session join for {} ms; signing in to Lunar anyway", waited);
    else if (waited >= 100) LOG.info("Waited {} ms for another mod's session join", waited);
    try {
      return authenticateLeased(session, epoch);
    } finally {
      SessionJoinLock.release(lease);
    }
  }

  private String authenticateLeased(Session session, int epoch) throws Exception {
    if (!Viewer.on) throw Viewer.switchedOff();
    String purpose = PURPOSE;
    UUID id = session.getProfile().getId();
    if (id == null) throw new IOException("No authenticated profile");
    byte[] who = Proto.write().bytes(1, Proto.uuid(id)).text(2, session.getUsername()).build();
    CompletableFuture<String> token = new CompletableFuture<>();
    // The AES secret sent with the challenge response; the authenticator encrypts the JWT with it.
    byte[][] shared = new byte[1][];
    Socket auth =
        new Socket(
            "wss://authenticator.lunarclientprod.com/game",
            Map.of("Accept", "application/x-protobuf", "sentry-trace", NOT_SUPPLIED, "User-Agent", ClientVersion.agent(), "X-Initiator", purpose)) {
          public void onOpen(ServerHandshake h) {
            Viewer.logRequest("authenticator /game hello " + purpose);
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
                shared[0] = secret;
                MessageDigest sha = MessageDigest.getInstance("SHA-1");
                sha.update(secret);
                sha.update(der);
                String hash = new BigInteger(sha.digest()).toString(16);
                Viewer.logRequest("sessionserver.mojang.com join (authenticator challenge)");
                try {
                  Minecraft.getInstance()
                      .getSessionService()
                      .joinServer(session.getProfile(), session.getAccessToken(), hash);
                } catch (Exception joinFailed) {
                  // Lunar tells the authenticator why ({@code EncryptionFail}, field 3) instead of just leaving.
                  Viewer.logRequest("authenticator /game encryption fail");
                  send(Proto.write().bytes(3, Proto.write().text(1, encryptionFailure(joinFailed)).build()).build());
                  throw joinFailed;
                }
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
                token.complete(successJwt(p.msg(2), shared[0]));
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

  /**
   * Lunar's {@code EncryptionFail} reason for a failed Mojang join ({@code client.b.b}): its title, then the exception's
   * simple name in brackets.
   */
  static String encryptionFailure(Exception e) {
    String type = e.getClass().getSimpleName();
    String title = switch (type) {
      case "AuthenticationUnavailableException" -> "Servers Unavailable";
      case "InvalidCredentialsException" -> "Invalid Session";
      case "InsufficientPrivilegesException" -> "Insufficient Privileges";
      case "ForcedUsernameChangeException", "UserBannedException" -> "User Banned";
      default -> e instanceof com.mojang.authlib.exceptions.AuthenticationException ? "Authentication Error" : "Internal Error";
    };
    return title + " (" + type + ")";
  }

  /**
   * The JWT from the authenticator's success message: {@code jwt} (field 1), or, since launcher 3.8,
   * {@code encryptedJwt} (field 2), AES-128-GCM under the shared secret: a 12-byte IV, then the
   * ciphertext and its 16-byte tag.
   */
  static String successJwt(Proto success, byte[] secret) throws Exception {
    String jwt = success.text(1);
    if (!jwt.isEmpty()) return jwt;
    byte[] sealed = success.data(2);
    if (secret == null || sealed.length <= 28) throw new IOException("No JWT in the authenticator's reply");
    Cipher gcm = Cipher.getInstance("AES/GCM/NoPadding");
    gcm.init(Cipher.DECRYPT_MODE, new javax.crypto.spec.SecretKeySpec(secret, "AES"),
        new javax.crypto.spec.GCMParameterSpec(128, sealed, 0, 12));
    return new String(gcm.doFinal(sealed, 12, sealed.length - 12), java.nio.charset.StandardCharsets.UTF_8);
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

  /** The authenticator refused the upgrade with HTTP 403: a game version (User-Agent) below Lunar's minimum. */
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

  CompletableFuture<Proto> request(String service, String method, byte[] payload) {
    CompletableFuture<Proto> result = new CompletableFuture<>();
    Socket active = socket;
    if (active == null || !active.isOpen()) {
      result.completeExceptionally(new IOException("Lunar is not ready"));
      return result;
    }
    String key = Integer.toString(requestIds.getAndIncrement());
    byte[] rid = key.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    pending.put(key, result);
    // Lunar forgets a request after a minute (its callback then never runs).
    deadlines.put(key, System.currentTimeMillis() + 60_000);
    Viewer.logRequest("websocket " + service + "/" + method);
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

  /**
   * Lunar's {@code DisplayNotificationPush}: a toast with Lunar's logo, the title (field 1) over the message (field 2),
   * for the default 2.5 s ({@code pI().az}).
   */
  private static void notification(Proto push) {
    Toasts.logoTitled(push.text(1), push.text(2));
  }

  boolean connected() {
    return socket != null && socket.isOpen();
  }

  private abstract static class Socket extends WebSocketClient {
    Socket(String uri, Map<String, String> headers) {
      super(URI.create(uri), headers);
    }

    Socket(String uri, Map<String, String> headers, int connectTimeout) {
      super(URI.create(uri), new org.java_websocket.drafts.Draft_6455(), headers, connectTimeout);
    }

    public void onMessage(String s) {}

    public void onClose(int c, String r, boolean b) {}

    public void onError(Exception e) {}
  }
}
