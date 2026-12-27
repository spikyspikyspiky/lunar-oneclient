package lunarviewer;

import com.google.gson.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.client.Minecraft;

/** Account inventory and user-initiated actions share the existing authenticated connection. */
final class Locker {
  enum Kind {
    COSMETIC,
    EMOTE,
    JAM,
    BADGE,
    SPRAY
  }

  static final class Item {
    final Kind kind;
    final int id;
    final String name, category;
    /** The name lower-cased, the Locker's sort key. */
    final String sortName;

    Item(Kind kind, int id, String name, String category) {
      this.kind = kind;
      this.id = id;
      this.name = name;
      this.category = category;
      sortName = name == null ? null : name.toLowerCase(Locale.ROOT);
    }
  }

  private static final String COSMETIC = "cosmetic.v2.CosmeticService",
      EMOTE = "emote.v1.EmoteService",
      BADGE = "badge.v1.BadgeService",
      JAM = "jam.v1.JamService",
      SPRAY = "spray.v1.SprayService";
  private static final Map<Kind, Map<Integer, Item>> catalog = new EnumMap<>(Kind.class);
  private static final Map<Kind, Map<Integer, Long>> owned = new EnumMap<>(Kind.class);
  private static final Set<Kind> allOwned = EnumSet.noneOf(Kind.class);
  private static final Map<UUID, Outfit> accountOutfits = new LinkedHashMap<>();
  /** Emote wheel slots by one-based slot. */
  private static final Map<Integer, EmoteSlot> slots = new TreeMap<>();

  /**
   * One EquippedEmote: the emote, its zero-based slot and its attached jam (0 for none). {@link #encode} writes it as
   * protobuf-java does, zeros left out.
   */
  record EmoteSlot(int emote, int slot, int jam) {
    static EmoteSlot read(Proto p) {
      return new EmoteSlot((int) p.num(1), (int) p.num(2), (int) Math.max(0, p.num(3)));
    }

    byte[] encode() {
      Proto.Writer out = Proto.write();
      if (emote != 0) out.number(1, emote);
      if (slot != 0) out.number(2, slot);
      if (jam != 0) out.number(3, jam);
      return out.build();
    }
  }
  /** When each owned cosmetic was granted (ms since the epoch). */
  private static final Map<Integer, Long> granted = new HashMap<>();
  /** Equipped sprays by zero-based slot (Lunar's slot_number); a spray may sit in several slots. */
  private static final Map<Integer, Integer> spraySlots = new TreeMap<>();
  /** Gift details by grant key (see {@link #key}): who gave it ("" when anonymous) and their message. */
  private static final Map<Integer, String[]> gifts = new HashMap<>();
  /** Discord reward cosmetics: joining Lunar's Discord (1) or wearing its server tag (2). */
  private static final Map<Integer, Integer> discordRewards = new HashMap<>();
  private static final Set<Integer> favorites = new HashSet<>();
  /** Lunar's cap on your sprays placed at once (LoginResponse.max_active_sprays), 1 until signed in. */
  private static int maxActiveSprays = 1;
  /**
   * Settings changed on cosmetics you haven't equipped. Like Lunar's preview list they show only in the preview:
   * equipping starts from fresh settings (Lunar's toggleCosmetic).
   */
  private static final Map<Integer, Equipped> pending = new HashMap<>();
  private static final List<Integer> colors = new ArrayList<>();
  /** Logo colours you may pick (cosmetic Login field 17) as colour and name; empty for most accounts. */
  private static final List<LogoColor> logoColors = new ArrayList<>();

  record LogoColor(int color, String name) {}

  /** The picked logo colour (cosmetic Login field 18), or null if none is picked. */
  private static Integer selectedLogoColor;
  private static Proto outfitTree = new Proto();
  /** A just-created outfit Lunar wears locally before it's applied (see {@link #selectedOutfit}). */
  private static UUID localDefault;
  private static int badge, logoColor, plusColor, generation, playRequest;
  private static String loadError;
  private static boolean synced, connected, loading, catalogLoading, performed;

  static {
    for (Kind kind : Kind.values()) {
      catalog.put(kind, new LinkedHashMap<>());
      owned.put(kind, new HashMap<>());
    }
  }

  static void tick() {
    boolean ready = Viewer.backend.connected();
    if (ready && !connected) {
      connected = true;
      refresh();
    } else if (!ready && connected) {
      disconnected();
    }
    if (performed && !LunarEmotes.pendingOrPlaying(self())) finishEmote();
  }

  /**
   * The connection closed (Lunar's {@code b.a.onClose} → {@code u.h.l.bII}): your emote stops, replies still on the way
   * are ignored and jam links go. Owned items, emote and spray slots and outfits stay, as Lunar's do, until the next
   * connection's Logins replace them.
   */
  static void disconnected() {
    generation++;
    playRequest++;
    LunarJams.clear();
    connected = false;
    loading = false;
    performed = false;
  }

  /**
   * Another account signed in. Lunar's switch ({@code client.a}, then {@code u.h.z.bLh}) drops your outfits and default
   * outfit at once, with everyone's worn cosmetics, and reconnects; the rest of the old account's Locker (owned items,
   * favourites, wheel, sprays, badge, colours) stays until the new account's Logins replace it, about a second later.
   */
  static void accountChanged() {
    disconnected();
    loadError = null;
    accountOutfits.clear();
    outfitTree = new Proto();
    localDefault = null;
    pending.clear();
  }

  /** Forgets everything loaded (the bench probe's restore). */
  static void clear() {
    disconnected();
    synced = false;
    loadError = null;
    for (Map<Integer, Long> ids : owned.values()) ids.clear();
    allOwned.clear();
    granted.clear();
    gifts.clear();
    discordRewards.clear();
    favorites.clear();
    spraySlots.clear();
    maxActiveSprays = 1;
    pending.clear();
    accountOutfits.clear();
    slots.clear();
    colors.clear();
    logoColors.clear();
    selectedLogoColor = null;
    outfitTree = new Proto();
    localDefault = null;
    releasePreviews();
  }


  private static UUID self() {
    return Minecraft.getInstance().getSession().getProfile().getId();
  }

  /**
   * The five Logins, sent once per connection as Lunar's {@code onOpen} does (emote before cosmetic), with no retry: a
   * failed load stays failed until the next connection.
   */
  static void refresh() {
    loadCatalog();
    LunarJams.initialize();
    if (!Viewer.backend.connected() || loading) return;
    loading = true;
    int epoch = generation;
    CompletableFuture<Proto> emotes = Viewer.backend.request(EMOTE, "Login", new byte[0]);
    CompletableFuture<Proto> cosmetics = Viewer.backend.request(COSMETIC, "Login", new byte[0]);
    CompletableFuture<Proto> badges = Viewer.backend.request(BADGE, "Login", new byte[0]);
    CompletableFuture<Proto> jams = Viewer.backend.request(JAM, "Login", new byte[0]);
    CompletableFuture<Proto> sprays = Viewer.backend.request(SPRAY, "Login", new byte[0]);
    CompletableFuture.allOf(cosmetics, emotes, badges, jams, sprays)
        .whenComplete(
            (v, error) ->
                Minecraft.getInstance()
                    .executeTask(
                        () -> {
                          if (epoch != generation) return;
                          loading = false;
                          if (error != null) {
                            loadFailed(Backend.describe(error instanceof CompletionException && error.getCause() != null ? error.getCause() : error), null);
                            return;
                          }
                          try {
                            // Every Login re-sends its grant times and gifts in full; a previous account's go.
                            granted.clear();
                            gifts.clear();
                            Proto c = cosmetics.join(),
                                e = emotes.join(),
                                b = badges.join(),
                                j = jams.join(),
                                sp = sprays.join();
                            readCosmetics(c);
                            readEmotes(e);
                            readBadges(b);
                            readJams(j);
                            readSprays(sp);
                            publishSelf();
                            loadError = null;
                            synced = true;
                            Viewer.LOG.info(
                                "Locker loaded for {}: cosmetics={}{}, emotes={}{}, badges={}, jams={},"
                                    + " sprays={}, outfits={}, wheel slots={}",
                                Minecraft.getInstance().getSession().getUsername(),
                                owned.get(Kind.COSMETIC).size(),
                                allOwned.contains(Kind.COSMETIC) ? " (all)" : "",
                                owned.get(Kind.EMOTE).size(),
                                allOwned.contains(Kind.EMOTE) ? " (all)" : "",
                                owned.get(Kind.BADGE).size(),
                                owned.get(Kind.JAM).size(),
                                owned.get(Kind.SPRAY).size(),
                                accountOutfits.size(),
                                slots.size());
                          } catch (Exception malformed) {
                            loadFailed("unreadable response (" + Backend.describe(malformed) + ")", malformed);
                          }
                        }));
  }

  /** The cosmetic Login ({@code client.b.a.sx}): owned, favourites, outfits and tree, Lunar+ and logo colours. */
  static void readCosmetics(Proto c) throws IOException {
    readOwned(Kind.COSMETIC, c, 6);
    discordRewards.clear();
    for (int id : c.ints(15)) discordRewards.put(id, 1);
    for (int id : c.ints(16)) discordRewards.put(id, 2);
    favorites.clear();
    favorites.addAll(c.ints(9));
    if (c.num(7) != 0) allOwned.add(Kind.COSMETIC);
    else allOwned.remove(Kind.COSMETIC);
    accountOutfits.clear();
    for (byte[] raw : c.all(10)) {
      Outfit outfit = Outfit.read(Proto.parse(raw));
      accountOutfits.put(outfit.id(), outfit);
    }
    outfitTree = c.msg(11);
    localDefault = null;
    logoColor = (int) c.msg(1).num(1);
    plusColor = (int) c.msg(3).num(1);
    colors.clear();
    for (byte[] raw : c.all(4)) colors.add((int) Proto.parse(raw).num(1));
    readLogoColors(c);
  }

  /** The emote Login ({@code client.b.a.sw}): owned emotes and the wheel. */
  private static void readEmotes(Proto e) throws IOException {
    readOwned(Kind.EMOTE, e, 7);
    for (int id : e.ints(1)) owned.get(Kind.EMOTE).putIfAbsent(id, 0L);
    if (e.num(5) != 0) allOwned.add(Kind.EMOTE);
    else allOwned.remove(Kind.EMOTE);
    slots.clear();
    for (byte[] raw : e.all(8)) {
      EmoteSlot slot = EmoteSlot.read(Proto.parse(raw));
      if (slot.emote() > 0) slots.put(slot.slot() + 1, slot);
    }
    if (!e.has(8)) {
      int n = 1;
      for (int id : e.ints(2)) {
        if (id > 0) slots.put(n, new EmoteSlot(id, n - 1, 0));
        n++;
      }
    }
  }

  /** The badge Login ({@code client.b.a.sA}): owned badges and the one you wear. */
  private static void readBadges(Proto b) throws IOException {
    readOwned(Kind.BADGE, b, 1);
    if (b.num(3) != 0) allOwned.add(Kind.BADGE);
    else allOwned.remove(Kind.BADGE);
    badge = (int) b.num(2);
  }

  /** The jam Login ({@code client.b.a.sB}): owned jams. */
  private static void readJams(Proto j) throws IOException {
    readOwned(Kind.JAM, j, 1);
  }

  /** The spray Login ({@code client.b.a.sC}): owned sprays, their slots and the active limit. */
  private static void readSprays(Proto sp) throws IOException {
    readOwned(Kind.SPRAY, sp, 1);
    spraySlots.clear();
    for (byte[] raw : sp.all(2)) {
      Proto slot = Proto.parse(raw);
      if (slot.num(1) > 0) spraySlots.put((int) slot.num(2), (int) slot.num(1));
    }
    maxActiveSprays = (int) Math.max(1, sp.num(5));
    if (sp.num(4) != 0) allOwned.add(Kind.SPRAY);
    else allOwned.remove(Kind.SPRAY);
  }

  /**
   * Lunar's {@code Refresh*Push} handlers ({@code client.b.a}): the service's Login goes out again and its reply
   * replaces what that Login set, as at connection. {@code push} is the push's type name; others are ignored.
   */
  static void reload(String push) {
    String service = push.endsWith("cosmetic.v2.RefreshCosmeticsPush") ? COSMETIC
        : push.endsWith("emote.v1.RefreshEmotesPush") ? EMOTE
        : push.endsWith("badge.v1.RefreshBadgesPush") ? BADGE
        : push.endsWith("jam.v1.RefreshJamsPush") ? JAM
        : push.endsWith("spray.v1.RefreshSpraysPush") ? SPRAY : null;
    if (service == null || !Viewer.backend.connected() || !synced) return;
    int epoch = generation;
    Viewer.backend.request(service, "Login", new byte[0]).whenComplete((login, error) -> Minecraft.getInstance().executeTask(() -> {
      if (epoch != generation || error != null) return;
      try {
        switch (service) {
          case COSMETIC -> readCosmetics(login);
          case EMOTE -> readEmotes(login);
          case BADGE -> readBadges(login);
          case JAM -> readJams(login);
          default -> readSprays(login);
        }
        publishSelf();
        Viewer.LOG.info("Lunar asked for a refresh; reloaded {}", service);
      } catch (Exception malformed) {
        Viewer.LOG.warn("Unreadable {} Login on refresh: {}", service, Backend.describe(malformed));
      }
    }));
  }

  /** Cosmetic Login fields 17 (LogoColor: Color 1, name 2) and 18 (the selected Color), as Lunar's {@code u.h.v}. */
  static void readLogoColors(Proto login) throws IOException {
    logoColors.clear();
    for (byte[] raw : login.all(17)) {
      Proto entry = Proto.parse(raw);
      logoColors.add(new LogoColor((int) entry.msg(1).num(1), entry.text(2)));
    }
    selectedLogoColor = login.has(18) ? (int) login.msg(18).num(1) : null;
  }

  static List<LogoColor> logoColors() {
    return List.copyOf(logoColors);
  }

  static Integer selectedLogoColor() {
    return selectedLogoColor;
  }

  /**
   * Lunar's logo colour pick: your logo changes at once and {@code UpdateLogoColor} goes out without waiting. Only a
   * colour Lunar offered you (field 17).
   */
  static void setLogoColor(int color) {
    if (!Viewer.backend.connected() || logoColors.stream().noneMatch(c -> c.color() == color)) return;
    if (selectedLogoColor != null && selectedLogoColor == color) return;  // Lunar: p !== o && setLogoColor(p)
    logoColor = color;
    selectedLogoColor = color;
    try {
      publishSelf();
    } catch (IOException ignored) {
    }
    quiet(COSMETIC, "UpdateLogoColor", updateLogoColor(color), p -> {});
  }

  /** An {@code UpdateLogoColorRequest}: the colour as a Color message (field 1). */
  static byte[] updateLogoColor(int color) {
    return Proto.write().bytes(1, Proto.write().number(1, color).build()).build();
  }

  private static void loadFailed(String reason, Exception detail) {
    loadError = reason;
    if (detail == null) Viewer.LOG.warn("Locker load failed: {}", reason);
    else Viewer.LOG.warn("Locker load failed: {}", reason, detail);
  }

  /**
   * What the Locker should say instead of "you don't own anything" while the inventory isn't known:
   * signing in, a sign-in failure, loading, or a load failure. Null once an inventory is loaded: like Lunar's, the
   * Locker keeps showing it through a disconnect or an account switch until new Logins replace it.
   */
  static String problem() {
    if (!Catalog.ready()) return Catalog.status();
    if (synced) return null;
    if (!Viewer.backend.connected()) {
      String failure = Viewer.backend.failure();
      return failure == null ? "Connecting to Lunar..." : "Couldn't sign in to Lunar: " + failure;
    }
    if (loadError != null) return "Couldn't load your Locker: " + loadError;
    return "Loading your Locker...";
  }

  private static void readOwned(Kind kind, Proto response, int field) throws IOException {
    Map<Integer, Long> ids = owned.get(kind);
    ownedVersion++;
    ids.clear();
    for (byte[] raw : response.all(field)) {
      Proto item = Proto.parse(raw);
      ids.put((int) item.num(1), item.msg(3).num(1));
      // Badges carry when you got them too (Lunar's badge tooltip shows it), but no gift.
      if (kind == Kind.BADGE) granted.put(key(kind, (int) item.num(1)), item.msg(2).num(1) * 1000);
      if (kind == Kind.COSMETIC || kind == Kind.SPRAY || kind == Kind.EMOTE) {
        int key = key(kind, (int) item.num(1));
        granted.put(key, item.msg(2).num(1) * 1000);
        Proto gift = item.msg(kind == Kind.SPRAY ? 4 : 5);
        if (gift.has(1) || gift.has(3))
          gifts.put(key, new String[] {gift.num(3) != 0 ? "" : gift.msg(1).text(2), gift.text(2),
              gift.num(3) != 0 || !gift.msg(1).has(1) ? "" : gift.msg(1).msg(1).uuid().toString()});
      }
    }
  }

  /** When you got this cosmetic (ms since the epoch), or 0 if unknown. */
  static long acquired(int id) {
    return granted.getOrDefault(id, 0L);
  }

  /** When you got this item (ms since the epoch), or 0 if unknown; cosmetics, sprays and emotes. */
  static long acquired(Item item) {
    return granted.getOrDefault(key(item.kind, item.id), 0L);
  }

  /** Cosmetics, sprays, emotes and badges share the grant and gift maps: spray ids are kept negative, emote and badge ids offset. */
  private static int key(Kind kind, int id) {
    return kind == Kind.SPRAY ? -id - 1 : kind == Kind.EMOTE ? 1_000_000 + id : kind == Kind.BADGE ? 2_000_000 + id : id;
  }

  /**
   * Whether the Locker lists this item: anything you own, including expired items, and Discord reward cosmetics you
   * haven't unlocked. Hide Locked Cosmetics leaves out expired cosmetics, Discord rewards and expired emotes only
   * (Lunar's {@code u.h.i} and {@code u.h.l.bMc}); sprays, jams and badges are always listed ({@code J.bPS}). Lunar+'s
   * free items (Login fields 5, 9 and 6) aren't listed: real Lunar's Locker doesn't show them to an account without
   * Lunar+.
   */
  static boolean listed(Item item) {
    if (item == null) return false;
    if (owns(item)) return true;
    boolean expired = owned.get(item.kind).containsKey(item.id);
    boolean reward = item.kind == Kind.COSMETIC && discordRewards.containsKey(item.id);
    boolean hideable = item.kind == Kind.COSMETIC || item.kind == Kind.EMOTE;
    return (expired || reward) && !(hideable && LunarConfig.hideLockedCosmetics);
  }

  /** Whether the account has this item, expired or not (Lunar's {@code owned !== false}). */
  static boolean ownedEver(Item item) {
    return item != null && (allOwned.contains(item.kind) || owned.get(item.kind).containsKey(item.id));
  }

  /** When an owned item expires (seconds since the epoch), or 0 if it doesn't. */
  static long expires(Item item) {
    return owned.get(item.kind).getOrDefault(item.id, 0L);
  }

  static boolean expired(Item item) {
    long at = expires(item);
    return at > 0 && !entitlementValid(at, System.currentTimeMillis() / 1000);
  }

  /** Lunar's padlock tooltip: "Expired 324 days ago." or the temporary-item line; null without an expiry. */
  static String expiryText(Item item) {
    long at = expires(item);
    if (at <= 0) return null;
    String noun = item.kind == Kind.EMOTE ? "emote" : item.kind == Kind.SPRAY ? "spray" : "cosmetic";
    long days = Math.abs(at - System.currentTimeMillis() / 1000) / 86400;
    return expired(item)
        ? "Expired " + days + (days == 1 ? " day" : " days") + " ago."
        : "This is a temporary " + noun + ", it will expire in " + days + (days == 1 ? " day." : " days.");
  }

  /** 1 for a Discord-member reward, 2 for a server-tag reward, else 0. */
  static int discordReward(Item item) {
    return item.kind == Kind.COSMETIC ? discordRewards.getOrDefault(item.id, 0) : 0;
  }

  /** {gifter ("" when anonymous), message, gifter's UUID ("" when anonymous)} for a gifted item, or null. */
  static String[] gift(Item item) {
    return gifts.get(key(item.kind, item.id));
  }

  static boolean favorite(Item item) {
    return item.kind == Kind.COSMETIC && favorites.contains(item.id);
  }

  /** Lunar's Favorite / Unfavorite: fire-and-forget, sent only when it changes. */
  static void setFavorite(Item item, boolean on) {
    if (item.kind != Kind.COSMETIC || on == favorites.contains(item.id)) return;
    if (on) favorites.add(item.id);
    else favorites.remove(item.id);
    quiet(COSMETIC, on ? "FavoriteCosmetic" : "UnfavoriteCosmetic", Proto.write().number(1, item.id).build(), r -> {});
  }

  /** Whether you have Lunar+: Lunar treats a non-zero Lunar+ colour from sign-in as having it. */
  static boolean plus() {
    return plusColor > 0;
  }

  static boolean entitlementValid(long expires, long now) {
    return expires == 0 || expires > now;
  }

  static boolean owns(Item item) {
    if (item == null) return false;
    Long expires = owned.get(item.kind).get(item.id);
    return allOwned.contains(item.kind)
        || expires != null && entitlementValid(expires, System.currentTimeMillis() / 1000);
  }

  private static Item find(Kind kind, int id) {
    Item item = catalog.get(kind).get(id);
    return item == null
        ? new Item(kind, id, kind.name() + " " + id, kind.name().toLowerCase(Locale.ROOT))
        : item;
  }

  /**
   * Every item listed under {@code category} ("all" for every cosmetic), owned or not, by name (unmodifiable). The
   * Locker asks for the same lists many times a frame, so each is kept until an ownership reply or the size of what
   * it's built from changes (and at least every five seconds); the catalog and ownership only change on the client
   * thread, in tasks and ticks, and a catalog item is never replaced by another of the same id.
   */
  static List<Item> items(String category) {
    loadCatalog();
    long stamp = itemsStamp();
    if (stamp != itemsStamp) {
      itemsStamp = stamp;
      itemLists.clear();
    }
    return itemLists.computeIfAbsent(category, Locker::build);
  }

  private static final Map<String, List<Item>> itemLists = new HashMap<>();
  private static long itemsStamp = -1;

  /** Bumped whenever an ownership reply is read (it can swap items without changing a size). */
  private static int ownedVersion;

  /** Changes with ownership replies and the sizes of the catalog, ownership and jam lists {@link #build} reads. */
  private static long itemsStamp() {
    long h = ((long) ownedVersion << 32) ^ Viewer.ticks / 100;
    for (Kind kind : Kind.values())
      h = h * 31 + catalog.get(kind).size() * 7919L + owned.get(kind).size();
    return h * 31 + LunarJams.size();
  }

  private static List<Item> build(String category) {
    List<Item> result = new ArrayList<>();
    for (LunarJams.Jam jam : LunarJams.catalog())
      catalog.get(Kind.JAM).putIfAbsent(jam.id, new Item(Kind.JAM, jam.id, jam.name, "jam"));
    for (Map<Integer, Item> group : catalog.values())
      for (Item item : group.values())
        if (category.equals("all") ? item.kind == Kind.COSMETIC : item.category.equals(category)) result.add(item);
    for (Kind kind : Kind.values())
      for (int id : owned.get(kind).keySet())
        if (!catalog.get(kind).containsKey(id)) {
          Item item = find(kind, id);
          if (item.category.equals(category)) result.add(item);
        }
    result.sort(Comparator.comparing(i -> i.sortName));
    return Collections.unmodifiableList(result);
  }

  private static String category(String raw) {
    switch (raw) {
      case "hat":
      case "bandanna":
      case "glasses":
      case "mask":
        return "headwear";
      case "pet":
        return "pet";
      case "companion":
        return "companion";
      case "sword":
      case "pickaxe":
      case "axe":
      case "shovel":
      case "hoe":
      case "hand":
        return "item";
      case "suits":
        return "suit";
      case "auras":
        return "aura";
      case "cloak":
        return "cloak";
      default:
        return "bodywear";
    }
  }

  private static void loadCatalog() {
    if (!Catalog.ready()) return;
    if (catalog.get(Kind.COSMETIC).isEmpty())
      for (Map.Entry<Integer, Assets.Entry> e : Assets.catalog.entrySet())
        catalog
            .get(Kind.COSMETIC)
            .put(
                e.getKey(),
                new Item(
                    Kind.COSMETIC, e.getKey(), e.getValue().name, category(e.getValue().category)));
    if (catalogLoading || !catalog.get(Kind.EMOTE).isEmpty()) return;
    catalogLoading = true;
    Assets.io.execute(
        () -> {
          try {
            List<Item> loaded = new ArrayList<>();
            for (JsonElement e :
                AssetFiles.json("lunar:emotes/emotes.json").getAsJsonArray("emotes")) {
              JsonObject j = e.getAsJsonObject();
              loaded.add(
                  new Item(
                      Kind.EMOTE,
                      j.get("id").getAsInt(),
                      emoteTitle(j.get("name").getAsString()),
                      "emote"));
            }
            Badges.names().forEach((id, name) -> loaded.add(new Item(Kind.BADGE, id, name, "badge")));
            LunarSprays.names().forEach((id, name) -> loaded.add(new Item(Kind.SPRAY, id, name, "spray")));
            Minecraft.getInstance()
                .executeTask(
                    () -> {
                      for (Item item : loaded) catalog.get(item.kind).put(item.id, item);
                      catalogLoading = false;
                    });
          } catch (Exception failure) {
            Minecraft.getInstance().executeTask(() -> catalogLoading = false);
          }
        });
  }

  /**
   * The display name of an emote from its catalog key, as Lunar shows it: "get_griddy" is "Get Griddy",
   * "instruments_sax" is "Instruments Sax" (matched on the wheel and Locker in real Lunar).
   */
  static String emoteTitle(String key) {
    StringBuilder out = new StringBuilder();
    for (String word : key.split("_")) {
      if (word.isEmpty()) continue;
      if (out.length() > 0) out.append(' ');
      out.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
    }
    return out.toString();
  }

  static Map<Integer, Integer> wheel() {
    Map<Integer, Integer> result = new TreeMap<>();
    for (Map.Entry<Integer, EmoteSlot> e : slots.entrySet()) result.put(e.getKey(), e.getValue().emote());
    return result;
  }

  /** The jam set on wheel slot {@code slot} (keyed as {@link #wheel()}), or 0. */
  static int wheelJam(int slot) {
    EmoteSlot set = slots.get(slot);
    return set == null ? 0 : set.jam();
  }

  static boolean equipped(Item item) {
    if (item.kind == Kind.EMOTE) return wheel().containsValue(item.id);
    if (item.kind == Kind.BADGE) return badge == item.id;
    if (item.kind == Kind.SPRAY) return spraySlots.containsValue(item.id);
    if (item.kind == Kind.JAM) {
      return slots.values().stream().anyMatch(slot -> slot.jam() == item.id);
    }
    Outfit selected = accountOutfits.get(selectedOutfit());
    return selected != null && selected.wears(item.id);
  }

  /**
   * Lunar's emote slot {@code add} from the emote grid: the emote goes in {@code slot} (one-based), replacing what was
   * there, with no jam, and "Added Emote / X has been added to slot N!" shows. The same emote may sit in several
   * slots. Like every slot edit it shows at once and is sent without waiting. Lunar checks only its owned list
   * ({@code bMe}), which keeps expired emotes, so those can be slotted too.
   */
  static void addEmote(int slot, int emoteId) {
    Item emote = find(Kind.EMOTE, emoteId);
    if (slot < 1 || !ownedEver(emote)) return;
    slots.put(slot, new EmoteSlot(emoteId, slot - 1, 0));
    Toasts.titled("Added Emote", emote.name + " has been added to slot " + slot + "!");
    saveWheel();
  }

  /**
   * Lunar's slot {@code remove} ({@code ui.osr.g.a.g.ad}): "Removed Emote / X has been removed from slot N." when the
   * slot held one; {@code UpdateEquippedEmotes} goes out either way.
   */
  static void removeEmote(int slot) {
    EmoteSlot old = slots.remove(slot);
    if (old != null) Toasts.titled("Removed Emote", find(Kind.EMOTE, old.emote()).name + " has been removed from slot " + slot + ".");
    saveWheel();
  }

  /** Dragging one slot onto another swaps them, silently (Lunar's {@code add} from a slot). */
  static void moveWheelSlot(int from, int to) {
    EmoteSlot a = slots.remove(from), b = slots.remove(to);
    if (a == null) {
      if (b != null) slots.put(to, b);
      return;
    }
    slots.put(to, withSlot(a, to));
    if (b != null) slots.put(from, withSlot(b, from));
    saveWheel();
  }

  /** Lunar's Unequip All Emotes ({@code g.cpO}): clears every wheel slot, silently, and always sends. */
  static void unequipAllEmotes() {
    slots.clear();
    saveWheel();
  }

  /** Lunar's {@code addJam}/{@code removeJam}: the slot's attached jam (0 for none), silently. */
  static void setAttachedJam(int slot, int jamId) {
    EmoteSlot old = slots.get(slot);
    if (old == null || jamId > 0 && !owns(find(Kind.JAM, jamId))) return;
    slots.put(slot, new EmoteSlot(old.emote(), old.slot(), Math.max(0, jamId)));
    saveWheel();
  }

  private static EmoteSlot withSlot(EmoteSlot slot, int oneBased) {
    return new EmoteSlot(slot.emote(), oneBased - 1, slot.jam());
  }

  /** {@code UpdateEquippedEmotes} with every slot in slot order, without waiting for the reply (Lunar's bMb). */
  private static void saveWheel() {
    quiet(EMOTE, "UpdateEquippedEmotes", equippedEmotes(slots.values()), p -> {});
  }

  /** An {@code UpdateEquippedEmotesRequest}: each slot (emote 1, slot 2, jam 3) as field 2. */
  static byte[] equippedEmotes(Collection<EmoteSlot> slots) {
    Proto.Writer writer = Proto.write();
    for (EmoteSlot slot : slots) writer.bytes(2, slot.encode());
    return writer.build();
  }


  /** Your outfits by id, in the account's order. */
  static Map<UUID, Outfit> outfitList() {
    return Collections.unmodifiableMap(accountOutfits);
  }

  /** The names of your outfits that contain cosmetic {@code id} (Lunar's "Active in outfits:" list). */
  static List<String> outfitsWith(int id) {
    return accountOutfits.values().stream().filter(outfit -> outfit.wears(id)).map(Outfit::name).toList();
  }

  /**
   * The outfit you wear and equip into. Like Lunar, a newly created outfit becomes it locally (Lunar's outfit
   * manager makes it the tree's default without telling the server) until you apply one.
   */
  static UUID selectedOutfit() {
    if (localDefault != null && accountOutfits.containsKey(localDefault)) return localDefault;
    return serverDefault();
  }

  private static UUID serverDefault() {
    try {
      return outfitTree.msg(2).uuid();
    } catch (IOException invalid) {
      return new UUID(0, 0);
    }
  }

  /**
   * Applies an outfit as Lunar's outfit manager does ({@code u.h.z.bb}). You wear it at once and {@code SelectOutfit}
   * goes out with the new tree. An OK reply shows "Applied <name> outfit" and equips the outfit's badge (none
   * unequips yours); any other reply is the "Failed to apply outfit" toast, and the outfit stays on. If the outfit
   * has a saved skin other than the one you wear, its upload starts at once; once it succeeds, your other skinless
   * outfits get the skin you had ({@link #applySkin}).
   */
  static void applyOutfit(UUID id) {
    Outfit chosen = accountOutfits.get(id);
    if (chosen == null) return;
    try {
      // Lunar rebuilds the tree from its model (v.b.e.c.cbO): the conditional outfits, then the default.
      Proto.Writer rebuilt = Proto.write();
      for (byte[] conditional : outfitTree.all(1)) rebuilt.bytes(1, conditional);
      Proto tree = Proto.parse(rebuilt.bytes(2, Proto.uuid(id)).build());
      outfitTree = tree;
      localDefault = null;
      publishSelf();
      quiet(COSMETIC, "SelectOutfit", Proto.write().bytes(1, tree.encoded()).build(), p -> {
        if (p.num(1) != 1) {
          Toasts.error("Failed to apply outfit");
          return;
        }
        Toasts.titled("Updated outfit", "Applied " + chosen.name() + " outfit");
        // Lunar's outfit model keeps only badges in the badge list ({@code v.b.e.b.a}); none sends EquipBadge(-1).
        Integer kept = chosen.badge();
        int outfitBadge = kept == null || !(Badges.names().isEmpty() || Badges.names().containsKey(kept)) ? 0 : kept;
        quiet(BADGE, "EquipBadge", equipBadge(outfitBadge), r -> {});
        badge = outfitBadge;
        publishSelf();
      });
      String skin = chosen.skin();
      if (skin != null && LunarSkins.knows(skin)) LunarSkins.apply(skin);
    } catch (IOException invalid) {
    }
  }

  /**
   * The texture hash of the skin you wear now: Lunar's actual skin ({@link LunarSkins#actual}), or before the library
   * loads the one in Minecraft's skin cache ("skins/<hash>"); null if neither is known. In the main menu, where
   * there's no player list, that's the one the skin manager loaded for your profile.
   */
  static String currentSkin() {
    String actual = LunarSkins.actual();
    if (actual != null) return actual;
    var handler = Minecraft.getInstance().getNetworkHandler();
    net.minecraft.client.network.PlayerInfo info = handler == null ? null : handler.getOnlinePlayer(self());
    net.minecraft.resource.Identifier texture = handler == null ? LockerPreview.selfSkin()
        : info != null && info.hasSkinTexture() ? info.getSkinTexture() : null;
    String path = texture == null ? "" : texture.getPath();
    return path.startsWith("skins/") ? path.substring(6) : null;
  }

  /**
   * The skin Lunar's Skin Changer marks "Equipped": the selected outfit's skin, or the one you wear when the outfit
   * has none (index5.js); null when neither is known.
   */
  /**
   * The skin an outfit's mannequins wear (Lunar's {@code skinOverride: outfit.skin}): its own if the library has it,
   * else none (your own skin).
   */
  static LunarSkins.Skin outfitSkin(Outfit outfit) {
    return outfit == null || outfit.skin() == null || outfit.skin().isEmpty() ? null : LunarSkins.find(outfit.skin());
  }

  static String equippedSkin() {
    Outfit outfit = accountOutfits.get(selectedOutfit());
    String skin = outfit == null ? null : outfit.skin();
    return skin == null || skin.isEmpty() ? currentSkin() : skin;
  }

  /**
   * Lunar's "Create new outfit": sent as typed (at most 32 characters) when it isn't blank; Lunar doesn't trim it.
   * On success it shows "Created Outfit: <name>" and the new outfit becomes the one you wear locally (see
   * {@link #selectedOutfit}).
   */
  static void createOutfit(String name) {
    if (name.trim().isEmpty()) return;
    String capped = name.length() > 32 ? name.substring(0, 32) : name;
    request(
        COSMETIC,
        "CreateOutfit",
        Proto.write().text(1, capped).build(),
        p -> {
          if (p.num(1) != 1 || !p.has(2)) return;
          Outfit outfit = Outfit.read(p.msg(2));
          UUID id = outfit.id();
          accountOutfits.put(id, outfit);
          if (!outfitTree.has(2)) outfitTree = Proto.parse(Proto.write().raw(outfitTree.encoded()).bytes(2, Proto.uuid(id)).build());
          else localDefault = id;
          publishSelf();
          Toasts.titled("Created Outfit", "Created Outfit: " + capped);
        });
  }

  /** The characters Lunar's rename box keeps: letters, digits, space and {@code !'"?}, at most 32. */
  static String outfitName(String typed) {
    String kept = typed.replaceAll("[^a-zA-Z0-9 !'\"?]", "");
    return kept.length() > 32 ? kept.substring(0, 32) : kept;
  }

  static void renameOutfit(UUID id, String name) {
    Outfit outfit = accountOutfits.get(id);
    if (outfit != null && !name.isEmpty()) save(outfit.withName(name));
  }

  static void favoriteOutfit(UUID id) {
    Outfit outfit = accountOutfits.get(id);
    if (outfit != null) save(outfit.withFavorite(!outfit.favorite()));
  }

  /** Lunar refuses to delete the outfit you wear: "Cannot delete the default outfit". */
  static void deleteOutfit(UUID id) {
    if (id.equals(selectedOutfit())) {
      Toasts.error("Cannot delete the default outfit");
      return;
    }
    if (!accountOutfits.containsKey(id)) return;
    request(
        COSMETIC,
        "DeleteOutfit",
        Proto.write().bytes(1, Proto.uuid(id)).build(),
        p -> {
          if (p.num(1) != 1) {
            Toasts.error("Failed to delete outfit");
            return;
          }
          accountOutfits.remove(id);
        });
  }

  /**
   * Lunar's outfit save ({@code b.bLi}): the change shows at once on you, and {@code UpdateOutfit} goes out rebuilt
   * from the model ({@link Outfit#known}) without waiting for the reply, which Lunar ignores.
   */
  private static void save(Outfit outfit) {
    accountOutfits.put(outfit.id(), outfit);
    try {
      publishSelf();
    } catch (IOException ignored) {
    }
    Outfit rebuilt = outfit.known(id -> Assets.catalog.isEmpty() || Assets.catalog.containsKey(id), LunarSkins::knows,
        id -> Badges.names().isEmpty() || Badges.names().containsKey(id));
    quiet(COSMETIC, "UpdateOutfit", Proto.write().bytes(1, rebuilt.encode()).build(), r -> {});
  }

  /**
   * Lunar's toggleCosmetic ({@code ui.osr.g.a.e.hY}): unequips a worn cosmetic, or equips one with fresh settings in
   * place of whatever it conflicts with. A new GEK cosmetic gets its model's option defaults
   * ({@code cosmetic_options}). A second pet goes on the other shoulder. A new cloak is cloth when you have Lunar+ and
   * a cloak it replaces was cloth. The outfit is saved at once, without waiting ({@link #save}).
   */
  static void toggle(Item item) {
    if (!owns(item)) {
      return;
    }
    if (item.kind == Kind.BADGE) {
      setBadge(equipped(item) ? 0 : item.id);
      return;
    }
    if (item.kind != Kind.COSMETIC) return;
    // Lunar's toggleCosmetic needs the outfit you wear; with none it silently does nothing.
    if (!accountOutfits.containsKey(selectedOutfit())) return;
    requestPreview(item);
    Assets.Entry entry = Assets.catalog.get(item.id);
    AnimatedCosmetic model = Assets.animated.get(item.id);
    if (equipped(item) || entry == null || !entry.gek || model != null) {
      toggle(item, model == null ? null : model.definition);
      return;
    }
    // Lunar has every GEK definition at hand; the mod reads it first (from the cache once downloaded).
    int epoch = generation;
    Assets.io.execute(() -> {
      JsonObject definition;
      try {
        definition = AssetFiles.json(entry.resource);
      } catch (IOException | RuntimeException unreadable) {
        definition = null;
      }
      JsonObject read = definition;
      Minecraft.getInstance().executeTask(() -> { if (epoch == generation) toggle(item, read); });
    });
  }

  private static void toggle(Item item, JsonObject definition) {
    Outfit outfit = accountOutfits.get(selectedOutfit());
    if (outfit == null) return;
    boolean remove = outfit.wears(item.id);
    List<Equipped> worn = outfit.cosmetics(), next = new ArrayList<>();
    CosmeticCompatibility.Plan plan = remove ? null : plan(item.id, worn);
    for (Equipped old : worn)
      if (old.id != item.id && (remove || !plan.removed().contains(old.id))) next.add(old);
    if (!remove) {
      Equipped added = Equipped.fresh(item.id);
      if (definition != null)
        for (Map.Entry<String, Object> option : CosmeticOptions.defaults(definition).entrySet())
          added = added.withOption(option.getKey(), option.getValue());
      Assets.Entry entry = Assets.catalog.get(item.id);
      String type = entry == null ? "" : entry.category;
      CosmeticSettings settings = added.settings;
      if (plan.flipShoulder()) settings = settings.with(CosmeticSettings.Flag.FLIP_ARM, true);
      if (type.equals("cloak") && plus() && worn.stream().anyMatch(old -> old.id != item.id && old.settings.cloth() && isCloak(old.id)))
        settings = settings.with(CosmeticSettings.Flag.CLOTH, true);
      next.add(added.with(settings));
      // One warning per removed item of another type; same-type replacements are silent (Lunar).
      for (int id : plan.removed()) {
        Assets.Entry old = Assets.catalog.get(id);
        if (old != null && !old.category.equals(type))
          Toasts.warning(old.name + " was unequipped as it is incompatible with " + item.name);
      }
    }
    save(outfit.withCosmetics(next));
  }

  private static CosmeticCompatibility.Plan plan(int id, List<Equipped> worn) {
    Map<Integer, Boolean> flips = new HashMap<>();
    for (Equipped item : worn) flips.put(item.id, item.settings.flipArm());
    return CosmeticCompatibility.plan(id, worn.stream().map(item -> item.id).toList(), other -> flips.getOrDefault(other, false));
  }

  /**
   * What Lunar's Equip button tooltip lists for {@code item}: "Name (Type)" for each worn cosmetic of another type
   * that equipping it would remove. Empty when it's equipped or removes nothing.
   */
  static List<String> willUnequip(Item item) {
    List<String> result = new ArrayList<>();
    Outfit outfit = accountOutfits.get(selectedOutfit());
    Assets.Entry adding = Assets.catalog.get(item.id);
    if (item.kind != Kind.COSMETIC || outfit == null || adding == null || equipped(item)) return result;
    for (int id : plan(item.id, outfit.cosmetics()).removed()) {
      Assets.Entry old = Assets.catalog.get(id);
      if (old != null && !old.category.equals(adding.category))
        result.add(old.name.trim().replaceAll(" +", " ") + " (" + CosmeticCompatibility.typeName(old.category) + ")");
    }
    return result;
  }

  /** Your worn copy of cosmetic {@code id}, or null. */
  static Equipped cosmeticEquipment(int id) {
    Outfit outfit = accountOutfits.get(selectedOutfit());
    if (outfit != null) for (Equipped item : outfit.cosmetics()) if (item.id == id) return item;
    return null;
  }

  /** This cosmetic's settings: from your outfit when equipped, else your preview-only changes or nothing set. */
  static Equipped equipment(int id) {
    Equipped equipped = cosmeticEquipment(id);
    return equipped != null ? equipped : pending.getOrDefault(id, Equipped.fresh(id));
  }

  /**
   * Lunar's updateCosmeticOption: a worn cosmetic's change is saved to your outfit at once ({@code send}), or only
   * shown when {@code send} is false (Cloth Cloak switched off without Lunar+, which Lunar doesn't send). An unworn
   * cosmetic's change stays in the preview.
   */
  static void setEquipment(Equipped equipment, boolean send) {
    if (cosmeticEquipment(equipment.id) == null) {
      pending.put(equipment.id, equipment);
      return;
    }
    Outfit outfit = accountOutfits.get(selectedOutfit());
    // With two pets, Swap Arm moves both, so they stay on opposite shoulders (Lunar).
    boolean pet = isPet(equipment.id), flip = equipment.settings.flipArm();
    List<Equipped> next = new ArrayList<>();
    for (Equipped old : outfit.cosmetics()) {
      if (old.id == equipment.id) next.add(equipment);
      else if (pet && isPet(old.id) && old.settings.flipArm() == flip) next.add(old.with(old.settings.with(CosmeticSettings.Flag.FLIP_ARM, !flip)));
      else next.add(old);
    }
    Outfit changed = outfit.withCosmetics(next);
    if (send) save(changed);
    else {
      accountOutfits.put(changed.id(), changed);
      try {
        publishSelf();
      } catch (IOException ignored) {
      }
    }
  }

  /** Lunar's settings {@code sync} when the panel closes after a change: your outfit is saved once more. */
  static void syncSettings() {
    Outfit outfit = accountOutfits.get(selectedOutfit());
    if (outfit != null) save(outfit);
  }

  static boolean isPet(int id) {
    Assets.Entry entry = Assets.catalog.get(id);
    return entry != null && entry.category.equals("pet");
  }

  private static boolean isCloak(int id) {
    Assets.Entry entry = Assets.catalog.get(id);
    return entry != null && entry.category.equals("cloak");
  }

  /**
   * After a skin change, as Lunar's outfit manager does it ({@code z.a}): the outfit you wear gets the new skin, and
   * every other outfit without a skin that no condition picks gets {@code previous} (the skin you wore before; null
   * leaves them alone). Each changed outfit is saved without toasts.
   */
  static void applySkin(String previous, String next) {
    Set<UUID> conditional = new HashSet<>();
    for (byte[] raw : outfitTree.all(1))
      try {
        conditional.add(Proto.parse(raw).msg(2).uuid());
      } catch (IOException ignored) {
      }
    UUID selected = selectedOutfit();
    for (Outfit outfit : new ArrayList<>(accountOutfits.values())) {
      String skin = outfit.skin(), wanted =
          outfit.id().equals(selected) ? next : skin == null && previous != null && !conditional.contains(outfit.id()) ? previous : skin;
      if (!Objects.equals(wanted, skin)) save(outfit.withSkin(wanted));
    }
    try {
      publishSelf();
    } catch (IOException ignored) {
    }
  }

  /** Your equipped badge id, 0 for none. */
  static int badge() {
    return badge;
  }

  /** Your Lunar+ plus colour (0 without Lunar+). */
  static int plusColor() {
    return plusColor;
  }

  static List<Integer> plusColors() {
    return new ArrayList<>(colors);
  }

  /**
   * Lunar's {@code setColor} ({@code ui.osr.g.a.k.ag}): only with Lunar+ and an offered colour; it shows at once and
   * {@code UpdateLunarPlusColor} goes out without waiting for the reply.
   */
  static void setPlusColor(int color) {
    if (!plus() || !colors.contains(color) || color == plusColor) return;  // Lunar: o !== n && setColor(o)
    plusColor = color;
    try {
      publishSelf();
    } catch (IOException ignored) {
    }
    quiet(COSMETIC, "UpdateLunarPlusColor", Proto.write().bytes(3, Proto.write().number(1, color).build()).build(), r -> {});
  }

  /**
   * Lunar's badge {@code equip}: shown at once and sent without waiting, {@code EquipBadge{-1}} to take the badge off
   * (0 would leave the field off the wire). {@code id} 0 means none.
   */
  static void setBadge(int id) {
    if (id != 0 && !owns(find(Kind.BADGE, id))) return;
    if (id == badge) return;  // Lunar: h !== d && badges.equip(h)
    badge = id;
    try {
      publishSelf();
    } catch (IOException ignored) {
    }
    quiet(BADGE, "EquipBadge", equipBadge(id), p -> {});
  }

  /** An {@code EquipBadgeRequest}: the badge, or -1 for none. */
  static byte[] equipBadge(int id) {
    return Proto.write().number(1, id == 0 ? -1 : id).build();
  }

  /** Equipped sprays by one-based slot (8 per page), as the spray wheel and Spray Keys use them. */
  static Map<Integer, Integer> sprayWheel() {
    Map<Integer, Integer> result = new TreeMap<>();
    for (Map.Entry<Integer, Integer> e : spraySlots.entrySet()) result.put(e.getKey() + 1, e.getValue());
    return result;
  }

  static int maxActiveSprays() {
    return maxActiveSprays;
  }

  /**
   * Lunar's {@code spray.add(from, to, id)} ({@code ui.osr.g.a.y}): puts spray {@code id} in zero-based slot
   * {@code to}, or the first free slot when {@code to} is -1 (double-click), with "Added Spray / X has been added to
   * slot N!". Dragged from an occupied slot {@code from}, the two slots swap, without a toast. Like Lunar's owned map
   * ({@code bPV}, filled from the spray Login with each expiry), expired sprays count.
   */
  static void addSpray(int from, int to, int id) {
    if (!ownedEver(find(Kind.SPRAY, id))) return;
    Map<Integer, Integer> next = new TreeMap<>(spraySlots);
    if (to < 0) {
      to = 0;
      while (next.containsKey(to)) to++;
    }
    boolean moved = from >= 0 && next.containsKey(from);
    Integer displaced = next.put(to, id);
    if (moved && from != to) {
      next.remove(from);
      if (displaced != null) next.put(from, displaced);
    }
    setSpraySlots(next);
    if (!moved) Toasts.titled("Added Spray", sprayName(id) + " has been added to slot " + (to + 1) + "!");
  }

  /**
   * Lunar's spray slot {@code remove} ({@code y.ad}): "Removed Spray / X has been removed from slot N." when the slot
   * held one; {@code UpdateEquippedSprays} goes out either way.
   */
  static void removeSpray(int slot) {
    Map<Integer, Integer> next = new TreeMap<>(spraySlots);
    Integer removed = next.remove(slot);
    setSpraySlots(next);
    if (removed != null) Toasts.titled("Removed Spray", sprayName(removed) + " has been removed from slot " + (slot + 1) + ".");
  }

  private static String sprayName(int id) {
    LunarSprays.Definition d = LunarSprays.definition(id);
    return d == null ? find(Kind.SPRAY, id).name : d.name;
  }

  /** Lunar's Unequip All Sprays ({@code y.cpO}): always sends. */
  static void unequipAllSprays() {
    setSpraySlots(new TreeMap<>());
  }

  /** Lunar's spray slots: shown at once and {@code UpdateEquippedSprays} sent without waiting. */
  private static void setSpraySlots(Map<Integer, Integer> next) {
    spraySlots.clear();
    spraySlots.putAll(next);
    quiet(SPRAY, "UpdateEquippedSprays", equippedSprays(next), p -> {});
  }

  /** An {@code UpdateEquippedSpraysRequest}: each slot as field 1 (spray 1, zero-based slot 2; slot 0 left out). */
  static byte[] equippedSprays(Map<Integer, Integer> slots) {
    Proto.Writer request = Proto.write();
    for (Map.Entry<Integer, Integer> e : slots.entrySet()) {
      Proto.Writer slot = Proto.write().number(1, e.getValue());
      if (e.getKey() != 0) slot.number(2, e.getKey());
      request.bytes(1, slot.build());
    }
    return request.build();
  }

  /**
   * Lunar's Unequip All Cosmetics ({@code e.cpO}): empties the outfit's cosmetics, keeping its name, skin and badge,
   * and saves it even when it was already empty.
   */
  static void unequipAllCosmetics() {
    Outfit outfit = accountOutfits.get(selectedOutfit());
    if (outfit != null) save(outfit.withCosmetics(List.of()));
  }

  /**
   * Plays one of your emotes (wheel, slot keys, Locker), as Lunar's emote manager ({@code u.h.l.E}/{@code F}) does:
   * {@code UseEmote} with the emote, its client-side metadata (coin flip and rock paper scissors pick a result) and
   * the jam attached to its slot. Nothing is checked locally first except ownership, which Lunar only logs; its owned
   * list keeps expired emotes, so those are sent and the server answers "You do not own that emote.". The
   * reply decides what happens: rate-limited replies do nothing, failures are toasts, and with Emotes off Lunar
   * says so and plays nothing. An accepted emote is then refused locally while sneaking or riding ("Can not emote
   * in current state!"); otherwise it plays with the soundtrack URL the server returned.
   */
  static void playEmote(int id, int jam) {
    if (!ownedEver(find(Kind.EMOTE, id)) || !Viewer.backend.connected()) return;
    int metadata = LunarEmotes.metadata(id), request = ++playRequest, epoch = generation;
    LunarEmotes.allowLocalPlayback();
    Viewer.backend
        .request(EMOTE, "UseEmote", useEmote(id, metadata, jam))
        .thenAccept(
            reply ->
                Minecraft.getInstance()
                    .executeTask(
                        () -> {
                          if (epoch != generation || request != playRequest) return;
                          try {
                            accepted(reply, id, metadata, jam);
                          } catch (IOException invalid) {
                            Toasts.error("Unknown error.");
                          }
                        }));
  }

  /**
   * Plays the emote in wheel slot {@code slot} (keyed as {@link #wheel()}) with that slot's jam, as Lunar's wheel and
   * emote keys pass {@code getJamId()} of the slot used. False when the slot is empty.
   */
  static boolean playSlot(int slot) {
    EmoteSlot set = slots.get(slot);
    if (set == null) return false;
    playEmote(set.emote(), set.jam());
    return true;
  }

  /** A {@code UseEmoteRequest}: emote id (1), metadata (2) and jam id (4); zeros stay off the wire. */
  static byte[] useEmote(int id, int metadata, int jam) {
    Proto.Writer payload = Proto.write().number(1, id);
    if (metadata != 0) payload.number(2, metadata);
    if (jam > 0) payload.number(4, jam);
    return payload.build();
  }

  /** Lunar's toast for a {@code UseEmoteResponse} status other than OK, or null for none (rate-limited). */
  static String useEmoteFailure(long status) {
    return status == 4 ? null
        : status == 2 ? "You do not own that emote."
        : status == 3 ? "Invalid emote soundtrack."
        : "Unknown error.";
  }

  private static void accepted(Proto reply, int id, int metadata, int jam) throws IOException {
    if (reply.num(1) != 1) {
      String failure = useEmoteFailure(reply.num(1));
      if (failure != null) Toasts.error(failure);
      return;
    }
    if (!LunarConfig.showEmotes) {
      Toasts.error(LunarEmotes.EMOTES_DISABLED);
      return;
    }
    net.minecraft.client.entity.living.player.LocalClientPlayerEntity player = Minecraft.getInstance().player;
    if (player == null) return;
    if (LunarEmotes.refuses(player)) {
      Toasts.show(LunarEmotes.EMOTE_FAILURE, false);
      return;
    }
    LunarEmotes.use(
        Proto.parse(
            Proto.write()
                .bytes(1, Proto.uuid(self()))
                .number(2, id)
                .number(3, metadata)
                .text(4, reply.text(4))
                .number(5, jam)
                .build()));
    performed = true;
  }

  /**
   * Ends your emote (sneaking, item use, movement, a swing, damage, leaving the world). A reply still on its way
   * plays nothing. {@code StopEmote} goes out only if your emote was playing, as in Lunar.
   */
  static void stopEmote() {
    playRequest++;
    boolean playing = LunarEmotes.pendingOrPlaying(self());
    LunarEmotes.cancelLocal(self());
    performed = false;
    if (playing && Viewer.backend.connected()) Viewer.backend.request(EMOTE, "StopEmote", new byte[0]);
  }

  /** Your emote ended without you stopping it (the server's StopEmotePush, a new player entity): nothing is sent. */
  static void forgetEmote() {
    performed = false;
  }

  static boolean emoting() {
    return performed || LunarEmotes.pendingOrPlaying(self());
  }

  /** Your emote ended by itself (its duration ran out): Lunar tells the server. */
  private static void finishEmote() {
    performed = false;
    if (Viewer.backend.connected()) Viewer.backend.request(EMOTE, "StopEmote", new byte[0]);
  }

  private interface Success {
    void accept(Proto response) throws IOException;
  }

  /**
   * A request whose reply matters (create and delete an outfit, the Lunar+ colour). Nothing waits for it and nothing
   * is locked meanwhile; {@code success} runs on the client thread with the reply, and a failure only sets the status.
   */
  private static void request(String service, String method, byte[] payload, Success success) {
    if (!Viewer.backend.connected()) return;
    int epoch = generation;
    Viewer.backend
        .request(service, method, payload)
        .whenComplete(
            (p, error) ->
                Minecraft.getInstance()
                    .executeTask(
                        () -> {
                          if (epoch != generation) return;
                          if (error != null) {
                            return;
                          }
                          try {
                            success.accept(p);
                          } catch (IOException invalid) {
                          }
                        }));
  }

  /**
   * Lunar's fire-and-forget calls (outfit saves, badge, favourites, slots). {@code ok} runs on the client thread
   * after a reply; failures are ignored.
   */
  private static void quiet(String service, String method, byte[] payload, Success ok) {
    if (!Viewer.backend.connected()) return;
    int epoch = generation;
    Viewer.backend
        .request(service, method, payload)
        .whenComplete(
            (p, error) ->
                Minecraft.getInstance()
                    .executeTask(
                        () -> {
                          if (epoch != generation || error != null) return;
                          try {
                            ok.accept(p);
                          } catch (IOException ignored) {
                          }
                        }));
  }

  private static void publishSelf() throws IOException {
    Proto.Writer push =
        Proto.write()
            .bytes(1, Proto.uuid(self()))
            .bytes(2, Proto.write().number(1, logoColor).build())
            .bytes(4, Proto.write().number(1, plusColor).build())
            .number(7, badge);
    Outfit selected = accountOutfits.get(selectedOutfit());
    if (selected != null) for (Equipped item : selected.cosmetics()) push.bytes(6, item.encode());
    for (byte[] raw : outfitTree.all(1)) {
      Proto condition = Proto.parse(raw);
      Outfit outfit = accountOutfits.get(condition.msg(2).uuid());
      if (outfit == null) continue;
      Proto.Writer entry = Proto.write().bytes(1, condition.data(1));
      for (Equipped item : outfit.cosmetics()) entry.bytes(2, item.encode());
      push.bytes(5, entry.build());
    }
    Viewer.acceptCosmetics(Proto.parse(push.build()));
  }

  /**
   * What the Locker's loadout preview wears: your selected outfit, plus {@code selected} (with default settings)
   * in place of anything it conflicts with, as Lunar's previewCosmetics does. Null previews the outfit alone.
   */
  static List<Equipped> loadoutPreview(Item selected) {
    List<Equipped> result = new ArrayList<>();
    Outfit outfit = accountOutfits.get(selectedOutfit());
    boolean adding = selected != null && selected.kind == Kind.COSMETIC && !equipped(selected);
    List<Equipped> worn = outfit == null ? List.of() : outfit.cosmetics();
    CosmeticCompatibility.Plan plan = adding ? plan(selected.id, worn) : null;
    for (Equipped item : worn) if (!adding || !plan.removed().contains(item.id)) result.add(item);
    if (adding) {
      Equipped preview = equipment(selected.id);
      result.add(plan.flipShoulder() ? preview.with(preview.settings.with(CosmeticSettings.Flag.FLIP_ARM, true)) : preview);
    }
    return result;
  }

  static List<Equipped> previewEquipment(Item item) {
    return List.of(equipment(item.id));
  }

  static void requestPreview(Item item) {
    if (item.kind == Kind.COSMETIC) {
      Assets.previewRequests.add(item.id);
      Assets.request(item.id);
    } else if (item.kind == Kind.EMOTE) LunarEmotes.initialize();
    else if (item.kind == Kind.BADGE) Badges.request(item.id);
  }

  static void releasePreviews() {
    Assets.previewRequests.clear();
    LunarEmotes.releasePreviews();
    LunarJams.stopPreview();
  }
}
