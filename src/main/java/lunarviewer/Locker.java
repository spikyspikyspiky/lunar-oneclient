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
    BADGE
  }

  static final class Item {
    final Kind kind;
    final int id;
    final String name, category;

    Item(Kind kind, int id, String name, String category) {
      this.kind = kind;
      this.id = id;
      this.name = name;
      this.category = category;
    }
  }

  private static final String COSMETIC = "cosmetic.v2.CosmeticService",
      EMOTE = "emote.v1.EmoteService",
      BADGE = "badge.v1.BadgeService",
      JAM = "jam.v1.JamService";
  private static final Map<Kind, Map<Integer, Item>> catalog = new EnumMap<>(Kind.class);
  private static final Map<Kind, Map<Integer, Long>> owned = new EnumMap<>(Kind.class);
  private static final Set<Kind> allOwned = EnumSet.noneOf(Kind.class);
  private static final Map<UUID, Proto> accountOutfits = new LinkedHashMap<>();
  private static final Map<Integer, Proto> slots = new TreeMap<>();
  private static final List<Integer> colors = new ArrayList<>();
  private static Proto outfitTree = new Proto();
  private static int badge, logoColor, plusColor, generation, playRequest;
  private static String loadError;
  private static boolean synced, connected, loading, mutating, catalogLoading, performed, preparingJam, requestingEmote;
  private static String message = "Connecting to Lunar...";
  private static long retryAt;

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
      clear();
    }
    if (ready
        && !loading
        && System.currentTimeMillis() > retryAt
        && message.equals("Inventory unavailable; retrying...")) refresh();
    if (performed && !LunarEmotes.pendingOrPlaying(self())) finishEmote();
  }

  static void clear() {
    generation++;
    playRequest++;
    LunarJams.clear();
    connected = false;
    synced = false;
    loadError = null;
    loading = false;
    mutating = false;
    performed = false;
    preparingJam = false;
    requestingEmote = false;
    for (Map<Integer, Long> ids : owned.values()) ids.clear();
    allOwned.clear();
    accountOutfits.clear();
    slots.clear();
    colors.clear();
    outfitTree = new Proto();
    message = "Connecting to Lunar...";
    releasePreviews();
  }

  static String status() {
    return message;
  }

  static boolean busy() {
    return loading || mutating;
  }

  private static UUID self() {
    return Minecraft.getMinecraft().getSession().getProfile().getId();
  }

  static void refresh() {
    loadCatalog();
    LunarJams.initialize();
    if (!Viewer.backend.connected() || busy()) return;
    loading = true;
    message = "Loading your Locker...";
    int epoch = generation;
    CompletableFuture<Proto> cosmetics = Viewer.backend.request(COSMETIC, "Login", new byte[0]);
    CompletableFuture<Proto> emotes = Viewer.backend.request(EMOTE, "Login", new byte[0]);
    CompletableFuture<Proto> badges = Viewer.backend.request(BADGE, "Login", new byte[0]);
    CompletableFuture<Proto> jams = Viewer.backend.request(JAM, "Login", new byte[0]);
    CompletableFuture.allOf(cosmetics, emotes, badges, jams)
        .whenComplete(
            (v, error) ->
                Minecraft.getMinecraft()
                    .addScheduledTask(
                        () -> {
                          if (epoch != generation) return;
                          loading = false;
                          if (error != null) {
                            loadFailed(Backend.describe(error instanceof CompletionException && error.getCause() != null ? error.getCause() : error), null);
                            return;
                          }
                          try {
                            Proto c = cosmetics.join(),
                                e = emotes.join(),
                                b = badges.join(),
                                j = jams.join();
                            readOwned(Kind.COSMETIC, c, 6);
                            readOwned(Kind.EMOTE, e, 7);
                            readOwned(Kind.BADGE, b, 1);
                            readOwned(Kind.JAM, j, 1);
                            for (int id : e.ints(1)) owned.get(Kind.EMOTE).putIfAbsent(id, 0L);
                            allOwned.clear();
                            if (c.num(7) != 0) allOwned.add(Kind.COSMETIC);
                            if (e.num(5) != 0) allOwned.add(Kind.EMOTE);
                            if (b.num(3) != 0) allOwned.add(Kind.BADGE);
                            accountOutfits.clear();
                            for (byte[] raw : c.all(10)) {
                              Proto outfit = Proto.parse(raw);
                              accountOutfits.put(outfit.msg(1).uuid(), outfit);
                            }
                            outfitTree = c.msg(11);
                            slots.clear();
                            for (byte[] raw : e.all(8)) {
                              Proto slot = Proto.parse(raw);
                              if (slot.num(1) > 0)
                                slots.put(Math.toIntExact(slot.num(2)) + 1, slot);
                            }
                            if (!e.has(8)) {
                              int n = 1;
                              for (int id : e.ints(2)) {
                                if (id > 0)
                                  slots.put(
                                      n,
                                      Proto.parse(
                                          Proto.write().number(1, id).number(2, n - 1).build()));
                                n++;
                              }
                            }
                            badge = (int) b.num(2);
                            logoColor = (int) c.msg(1).num(1);
                            plusColor = (int) c.msg(3).num(1);
                            colors.clear();
                            for (byte[] raw : c.all(4)) colors.add((int) Proto.parse(raw).num(1));
                            publishSelf();
                            message = "Locker synced";
                            loadError = null;
                            synced = true;
                            Viewer.LOG.info(
                                "Locker loaded for {}: cosmetics={}{}, emotes={}{}, badges={}, jams={},"
                                    + " outfits={}, wheel slots={}",
                                Minecraft.getMinecraft().getSession().getUsername(),
                                owned.get(Kind.COSMETIC).size(),
                                allOwned.contains(Kind.COSMETIC) ? " (all)" : "",
                                owned.get(Kind.EMOTE).size(),
                                allOwned.contains(Kind.EMOTE) ? " (all)" : "",
                                owned.get(Kind.BADGE).size(),
                                owned.get(Kind.JAM).size(),
                                accountOutfits.size(),
                                slots.size());
                          } catch (Exception malformed) {
                            loadFailed("unreadable response (" + Backend.describe(malformed) + ")", malformed);
                          }
                        }));
  }

  private static void loadFailed(String reason, Exception detail) {
    message = "Inventory unavailable; retrying...";
    loadError = reason;
    retryAt = System.currentTimeMillis() + 30000;
    if (detail == null) Viewer.LOG.warn("Locker load failed: {}", reason);
    else Viewer.LOG.warn("Locker load failed: {}", reason, detail);
  }

  /**
   * What the Locker should say instead of "you don't own anything" while the inventory isn't known:
   * signing in, a sign-in failure, loading, or a load failure. Null once the inventory is loaded.
   */
  static String problem() {
    if (!Viewer.backend.connected()) {
      String failure = Viewer.backend.failure();
      return failure == null ? "Connecting to Lunar..." : "Couldn't sign in to Lunar: " + failure;
    }
    if (loadError != null) return "Couldn't load your Locker: " + loadError;
    return synced ? null : "Loading your Locker...";
  }

  private static void readOwned(Kind kind, Proto response, int field) throws IOException {
    Map<Integer, Long> ids = owned.get(kind);
    ids.clear();
    for (byte[] raw : response.all(field)) {
      Proto item = Proto.parse(raw);
      ids.put((int) item.num(1), item.msg(3).num(1));
    }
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

  static List<Item> items(String category, String search) {
    loadCatalog();
    String query = search.toLowerCase(Locale.ROOT).trim();
    List<Item> result = new ArrayList<>();
    for (LunarJams.Jam jam : LunarJams.catalog())
      catalog.get(Kind.JAM).putIfAbsent(jam.id, new Item(Kind.JAM, jam.id, jam.name, "jam"));
    for (Map<Integer, Item> group : catalog.values())
      for (Item item : group.values())
        if ((category.equals("all") ? item.kind == Kind.COSMETIC : item.category.equals(category))
            && item.name.toLowerCase(Locale.ROOT).contains(query)) result.add(item);
    for (Kind kind : Kind.values())
      for (int id : owned.get(kind).keySet())
        if (!catalog.get(kind).containsKey(id)) {
          Item item = find(kind, id);
          if (item.category.equals(category) && item.name.toLowerCase(Locale.ROOT).contains(query))
            result.add(item);
        }
    result.sort(Comparator.comparing(i -> i.name.toLowerCase(Locale.ROOT)));
    return result;
  }

  private static String category(String raw) {
    switch (raw) {
      case "hat":
      case "bandanna":
      case "glasses":
      case "mask":
        return "headwear";
      case "pet":
      case "companion":
        return "pet";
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
                      j.get("name").getAsString().replace('_', ' '),
                      "emote"));
            }
            try (Reader in =
                new InputStreamReader(
                    Locker.class.getResourceAsStream("/assets/lunarviewer/badges.json"), "UTF-8")) {
              for (JsonElement e : new JsonParser().parse(in).getAsJsonArray()) {
                JsonObject j = e.getAsJsonObject();
                loaded.add(
                    new Item(
                        Kind.BADGE, j.get("id").getAsInt(), j.get("name").getAsString(), "badge"));
              }
            }
            Minecraft.getMinecraft()
                .addScheduledTask(
                    () -> {
                      for (Item item : loaded) catalog.get(item.kind).put(item.id, item);
                      catalogLoading = false;
                    });
          } catch (Exception failure) {
            Minecraft.getMinecraft().addScheduledTask(() -> catalogLoading = false);
          }
        });
  }

  static Map<Integer, Integer> wheel() {
    Map<Integer, Integer> result = new TreeMap<>();
    for (Map.Entry<Integer, Proto> e : slots.entrySet())
      result.put(e.getKey(), (int) e.getValue().num(1));
    return result;
  }

  static boolean equipped(Item item) {
    if (item.kind == Kind.EMOTE) return wheel().containsValue(item.id);
    if (item.kind == Kind.BADGE) return badge == item.id;
    if (item.kind == Kind.JAM) {
      for (Proto slot : slots.values()) if (slot.num(3) == item.id) return true;
      return false;
    }
    Proto selected = accountOutfits.get(selectedOutfit());
    if (selected != null)
      for (byte[] raw : selected.all(3))
        try {
          if (Proto.parse(raw).num(1) == item.id) return true;
        } catch (IOException ignored) {
        }
    return false;
  }

  static void setWheelSlot(int oneBasedSlot, int emoteId) {
    Map<Integer, Integer> updated = wheel();
    if (emoteId <= 0) updated.remove(oneBasedSlot);
    else {
      updated.values().removeIf(id -> id == emoteId);
      updated.put(oneBasedSlot, emoteId);
    }
    setWheel(updated);
  }

  static void moveWheelSlot(int from, int to) {
    Map<Integer, Integer> updated = wheel();
    Integer a = updated.remove(from), b = updated.remove(to);
    if (a == null) return;
    updated.put(to, a);
    if (b != null) updated.put(from, b);
    setWheel(updated);
  }

  static void setWheel(Map<Integer, Integer> updated) {
    if (busy()) return;
    for (Map.Entry<Integer, Integer> entry : updated.entrySet())
      if (entry.getKey() < 1
          || entry.getKey() > 1024
          || !owns(find(Kind.EMOTE, entry.getValue()))) {
        message = "Choose an emote you own";
        return;
      }
    try {
      Map<Integer, Proto> result = new TreeMap<>();
      Proto.Writer writer = Proto.write();
      for (Map.Entry<Integer, Integer> e : updated.entrySet()) {
        Proto old = null;
        for (Proto slot : slots.values())
          if (slot.num(1) == e.getValue()) {
            old = slot;
            break;
          }
        Proto next =
            Proto.parse(
                Proto.write()
                    .raw(old == null ? new byte[0] : old.without(1, 2))
                    .number(1, e.getValue())
                    .number(2, e.getKey() - 1)
                    .build());
        result.put(e.getKey(), next);
        writer.bytes(2, next.encoded());
      }
      action(
          EMOTE,
          "UpdateEquippedEmotes",
          writer.build(),
          false,
          p -> {
            slots.clear();
            slots.putAll(result);
            message = "Emote wheel saved";
          });
    } catch (IOException invalid) {
      message = "Could not update wheel";
    }
  }

  static Map<UUID, String> outfits() {
    Map<UUID, String> names = new LinkedHashMap<>();
    for (Map.Entry<UUID, Proto> e : accountOutfits.entrySet())
      names.put(e.getKey(), e.getValue().text(2));
    return names;
  }

  static UUID selectedOutfit() {
    try {
      return outfitTree.msg(2).uuid();
    } catch (IOException invalid) {
      return new UUID(0, 0);
    }
  }

  static void selectOutfit(UUID id) {
    if (!accountOutfits.containsKey(id)) return;
    try {
      Proto tree =
          Proto.parse(Proto.write().raw(outfitTree.without(2)).bytes(2, Proto.uuid(id)).build());
      action(
          COSMETIC,
          "SelectOutfit",
          Proto.write().bytes(1, tree.encoded()).build(),
          true,
          p -> {
            outfitTree = tree;
            publishSelf();
            message = "Outfit selected";
          });
    } catch (IOException invalid) {
      message = "Could not select outfit";
    }
  }

  static void createOutfit(String name) {
    if (name.trim().isEmpty() || name.length() > 64) return;
    action(
        COSMETIC,
        "CreateOutfit",
        Proto.write().text(1, name.trim()).build(),
        true,
        p -> {
          Proto outfit = p.msg(2);
          accountOutfits.put(outfit.msg(1).uuid(), outfit);
          message = "Outfit created; select it to equip";
        });
  }

  static void renameOutfit(String name) {
    Proto old = accountOutfits.get(selectedOutfit());
    if (old == null || name.trim().isEmpty() || name.length() > 64) return;
    try {
      updateOutfit(Proto.parse(Proto.write().raw(old.without(2)).text(2, name.trim()).build()));
    } catch (IOException invalid) {
      message = "Could not rename outfit";
    }
  }

  static void toggle(Item item) {
    if (!owns(item)) {
      message = "You don't own this item";
      return;
    }
    if (item.kind == Kind.BADGE) {
      setBadge(equipped(item) ? 0 : item.id);
      return;
    }
    if (item.kind != Kind.COSMETIC || busy()) return;
    Proto outfit = accountOutfits.get(selectedOutfit());
    if (outfit == null) {
      message = "Create and select an outfit first";
      return;
    }
    requestPreview(item);
    boolean remove = equipped(item);
    if (!remove && Assets.catalog.get(item.id).gek && !Assets.animated.containsKey(item.id)) {
      message = "Loading cosmetic; try again shortly";
      return;
    }
    try {
      Proto.Writer next = Proto.write().raw(outfit.without(3));
      for (byte[] raw : outfit.all(3)) {
        Proto old = Proto.parse(raw);
        int id = (int) old.num(1);
        if (id != item.id && (remove || !CosmeticCompatibility.conflicts(item.id, id)))
          next.bytes(3, raw);
      }
      if (!remove) next.bytes(3, defaultEquipment(item.id));
      updateOutfit(Proto.parse(next.build()));
    } catch (IOException invalid) {
      message = "Could not update outfit";
    }
  }

  private static void updateOutfit(Proto outfit) {
    action(
        COSMETIC,
        "UpdateOutfit",
        Proto.write().bytes(1, outfit.encoded()).build(),
        true,
        p -> {
          Proto saved = p.msg(2);
          accountOutfits.put(saved.msg(1).uuid(), saved);
          publishSelf();
          message = "Outfit saved";
        });
  }

  static Proto cosmeticEquipment(int id) {
    Proto outfit = accountOutfits.get(selectedOutfit());
    if (outfit != null)
      for (byte[] raw : outfit.all(3))
        try {
          Proto item = Proto.parse(raw);
          if (item.num(1) == id) return item;
        } catch (IOException ignored) {
        }
    return null;
  }

  static void updateEquipment(int id, Proto equipment) {
    if (equipment.num(1) != id || !owns(find(Kind.COSMETIC, id))) return;
    Proto outfit = accountOutfits.get(selectedOutfit());
    if (outfit == null) return;
    try {
      Proto.Writer next = Proto.write().raw(outfit.without(3));
      boolean found = false;
      for (byte[] raw : outfit.all(3)) {
        if (Proto.parse(raw).num(1) == id) {
          next.bytes(3, equipment.encoded());
          found = true;
        } else next.bytes(3, raw);
      }
      if (found) updateOutfit(Proto.parse(next.build()));
    } catch (IOException invalid) {
      message = "Could not save cosmetic settings";
    }
  }

  static void setOutfitSkin(String hash) {
    Proto outfit = accountOutfits.get(selectedOutfit());
    if (outfit == null || busy()) return;
    try {
      updateOutfit(Proto.parse(Proto.write().raw(outfit.without(7)).text(7, hash).build()));
    } catch (IOException invalid) {
      message = "Could not save outfit skin";
    }
  }

  static List<Integer> plusColors() {
    return new ArrayList<>(colors);
  }

  static void setPlusColor(int color) {
    if (!colors.contains(color)) return;
    action(
        COSMETIC,
        "UpdateLunarPlusColor",
        Proto.write().bytes(3, Proto.write().number(1, color).build()).build(),
        false,
        p -> {
          plusColor = color;
          publishSelf();
          message = "Lunar+ color saved";
        });
  }

  static void setBadge(int id) {
    if (id != 0 && !owns(find(Kind.BADGE, id))) return;
    action(
        BADGE,
        "EquipBadge",
        Proto.write().number(1, id).build(),
        false,
        p -> {
          badge = id;
          publishSelf();
          message = "Badge saved";
        });
  }

  static void playEmote(int id) {
    if (!owns(find(Kind.EMOTE, id))) {
      message = "Choose an emote you own";
      return;
    }
    if (busy()) return;
    LunarEmotes.allowLocalPlayback();
    int attached = 0;
    for (Proto slot : slots.values())
      if (slot.num(1) == id) {
        attached = (int) slot.num(3);
        break;
      }
    final int jam = attached, request = ++playRequest, epoch = generation;
    if (jam > 0) {
      mutating = true;
      preparingJam = true;
      message = "Loading jam...";
      LunarJams.playbackUrl(jam)
          .whenComplete(
              (url, error) ->
                  Minecraft.getMinecraft()
                      .addScheduledTask(
                          () -> {
                            if (epoch != generation || request != playRequest) return;
                            mutating = false;
                            preparingJam = false;
                            if (error != null) {
                              message = "Jam unavailable; detach it to play silently";
                              return;
                            }
                            perform(id, jam, url, request);
                          }));
    } else perform(id, 0, "", request);
  }

  private static void perform(int id, int jam, String soundtrack, int request) {
    if (!owns(find(Kind.EMOTE, id))) {
      message = "This emote is no longer owned";
      return;
    }
    Proto.Writer payload = Proto.write().number(1, id);
    if (jam > 0) payload.number(4, jam).text(3, soundtrack);
    requestingEmote = true;
    action(
        EMOTE,
        "UseEmote",
        payload.build(),
        true,
        p -> {
          if (request != playRequest) {
            Viewer.backend.request(EMOTE, "StopEmote", new byte[0]);
            return;
          }
          int accepted = (int) p.num(2);
          if (accepted <= 0) accepted = id;
          LunarEmotes.use(
              Proto.parse(
                  Proto.write()
                      .bytes(1, Proto.uuid(self()))
                      .number(2, accepted)
                      .number(3, p.num(3))
                      .text(4, soundtrack)
                      .number(5, jam)
                      .build()));
          performed = true;
          message = "Playing " + find(Kind.EMOTE, accepted).name;
        });
  }

  static void stopEmote() {
    playRequest++;
    requestingEmote = false;
    if (preparingJam) {
      preparingJam = false;
      mutating = false;
    }
    LunarEmotes.cancelLocal(self());
    finishEmote();
  }

  static boolean emoting() {
    return performed || preparingJam || requestingEmote || LunarEmotes.pendingOrPlaying(self());
  }

  private static void finishEmote() {
    performed = false;
    try {
      LunarEmotes.stop(Proto.parse(Proto.write().bytes(1, Proto.uuid(self())).build()));
    } catch (IOException ignored) {
    }
    if (Viewer.backend.connected()) Viewer.backend.request(EMOTE, "StopEmote", new byte[0]);
  }

  private interface Success {
    void accept(Proto response) throws IOException;
  }

  private static void action(
      String service, String method, byte[] payload, boolean checked, Success success) {
    if (busy() || !Viewer.backend.connected()) {
      if (method.equals("UseEmote")) requestingEmote = false;
      message = "Waiting for Lunar...";
      return;
    }
    mutating = true;
    message = "Saving...";
    int epoch = generation;
    Viewer.backend
        .request(service, method, payload)
        .whenComplete(
            (p, error) ->
                Minecraft.getMinecraft()
                    .addScheduledTask(
                        () -> {
                          if (epoch != generation) return;
                          mutating = false;
                          if (method.equals("UseEmote")) requestingEmote = false;
                          if (error != null) {
                            message = "Request failed; please try again";
                            return;
                          }
                          if (checked && p.num(1) != 1) {
                            message =
                                p.num(1) == 4
                                    ? "Please wait before playing another emote"
                                    : "Lunar did not accept this change";
                            return;
                          }
                          try {
                            success.accept(p);
                          } catch (IOException invalid) {
                            message = "Invalid Lunar response";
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
    Proto selected = accountOutfits.get(selectedOutfit());
    if (selected != null) for (byte[] raw : selected.all(3)) push.bytes(6, raw);
    for (byte[] raw : outfitTree.all(1)) {
      Proto condition = Proto.parse(raw), outfit = accountOutfits.get(condition.msg(2).uuid());
      if (outfit == null) continue;
      Proto.Writer entry = Proto.write().bytes(1, condition.data(1));
      for (byte[] equipment : outfit.all(3)) entry.bytes(2, equipment);
      push.bytes(5, entry.build());
    }
    Viewer.acceptCosmetics(Proto.parse(push.build()));
  }

  static void setAttachedJam(int slot, int jamId) {
    Proto old = slots.get(slot);
    if (old == null || busy() || jamId > 0 && !owns(find(Kind.JAM, jamId))) return;
    try {
      Proto next =
          Proto.parse(Proto.write().raw(old.without(3)).number(3, Math.max(0, jamId)).build());
      Proto.Writer update = Proto.write();
      for (Map.Entry<Integer, Proto> e : slots.entrySet())
        update.bytes(2, e.getKey() == slot ? next.encoded() : e.getValue().encoded());
      action(
          EMOTE,
          "UpdateEquippedEmotes",
          update.build(),
          false,
          p -> {
            slots.put(slot, next);
            message = "Jam attached";
          });
    } catch (IOException invalid) {
      message = "Could not attach jam";
    }
  }

  static int attachedJam(int slot) {
    Proto equipped = slots.get(slot);
    return equipped == null ? 0 : (int) equipped.num(3);
  }

  private static byte[] defaultEquipment(int id) {
    return Proto.write()
        .number(1, id)
        .number(4, 1)
        .number(5, 1)
        .number(6, 1)
        .number(7, 1)
        .number(8, 1)
        .build();
  }

  static List<Equipped> previewEquipment(Item item) {
    try {
      return Collections.singletonList(new Equipped(Proto.parse(defaultEquipment(item.id))));
    } catch (IOException impossible) {
      throw new IllegalStateException(impossible);
    }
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
