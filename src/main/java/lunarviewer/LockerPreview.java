package lunarviewer;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.gui.screen.game.inventory.SurvivalInventoryScreen;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.platform.Lighting;
import org.lwjgl.opengl.GL11;

/** Local previews temporarily replace only this draw's cosmetic list, then restore it. */
final class LockerPreview {
  private static PreviewPlayer model;
  /** The preview mannequin's UUID; all of its cosmetics render (see {@link Viewer#visible}). */
  static final UUID ID = new UUID(0, 0x4c554e4152L);
  /** During the loadout preview, the selected cosmetic, which shows even if its type is switched off; else -1. */
  static int exempt = -1;

  private static final class PreviewPlayer extends net.minecraft.client.entity.living.player.RemoteClientPlayerEntity {
    net.minecraft.resource.Identifier skin =
        new net.minecraft.resource.Identifier("lunarviewer:skins/astronaut_dark.png");
    String type = "default";
    /** False for the mannequin, true for the main menu's stand-in for your own player (see isModelPartVisible). */
    boolean ownPlayer;

    PreviewPlayer(net.minecraft.world.World world) {
      this(world, new com.mojang.authlib.GameProfile(ID, "Locker Preview"));
    }

    PreviewPlayer(net.minecraft.world.World world, com.mojang.authlib.GameProfile profile) {
      super(world, profile);
    }

    public net.minecraft.resource.Identifier getSkinTextureLocation() {
      return ownPlayer && overrideSkin() != null ? overrideSkin() : skin;
    }

    public String getModelType() {
      return ownPlayer && overrideSkin() != null ? overrideType() : type;
    }

    // Lunar's model elements ({@code ui.osr.e.c.c}): the mannequin shows every skin layer (byte 255), your own player
    // the layers your options show. Without this the layers stayed hidden, as nothing sets the entity's flags here.
    public boolean isModelPartVisible(net.minecraft.client.render.model.PlayerModelPart part) {
      return !ownPlayer || Minecraft.getInstance().options.getPlayerModelParts().contains(part);
    }

    // The main-menu Locker has no network handler to ask for player info (spectator mode, capes, skin state).
    protected net.minecraft.client.network.PlayerInfo getInfo() {
      return Minecraft.getInstance().getNetworkHandler() == null ? null : super.getInfo();
    }

    public boolean isSpectator() {
      return Minecraft.getInstance().getNetworkHandler() != null && super.isSpectator();
    }

    // Full daylight wherever it stands (the world origin is often underground); cosmetics' glow pass restores
    // the lightmap to this after drawing.
    public int getLightLevel(float partial) {
      return 0xF000F0;
    }

    public float getBrightness(float partial) {
      return 1;
    }
  }

  /** A world-less client world for previews in the main-menu Locker; null if it can't be made. */
  private static net.minecraft.client.world.ClientWorld menuWorld;
  private static boolean menuWorldFailed;

  /** The world previews stand in: the game's, or in the main menu an empty one. */
  static net.minecraft.world.World world() {
    Minecraft mc = Minecraft.getInstance();
    if (mc.world != null) return mc.world;
    if (menuWorld == null && !menuWorldFailed) {
      try {
        menuWorld = new net.minecraft.client.world.ClientWorld(null,
            new net.minecraft.world.WorldSettings(0, net.minecraft.world.WorldSettings.GameMode.NOT_SET, false, false,
                net.minecraft.world.gen.WorldGeneratorType.DEFAULT),
            0, net.minecraft.world.Difficulty.PEACEFUL, mc.profiler);
      } catch (RuntimeException failed) {
        menuWorldFailed = true;
        Viewer.LOG.warn("Couldn't make the main-menu Locker's preview world", failed);
      }
    }
    return menuWorld;
  }

  /** In the main menu, a stand-in for your own player: your UUID and name, wearing your skin. */
  private static PreviewPlayer self;

  private static ClientPlayerEntity self() {
    Minecraft mc = Minecraft.getInstance();
    if (mc.player != null) return mc.player;
    net.minecraft.world.World world = world();
    if (world == null || mc.getSession() == null) return null;
    UUID id = mc.getSession().getProfile().getId();
    if (self == null || self.world != world || !self.getUuid().equals(id)) {
      PreviewPlayer stand = new PreviewPlayer(world, new com.mojang.authlib.GameProfile(id, mc.getSession().getUsername()));
      stand.skin = new net.minecraft.resource.Identifier("textures/entity/steve.png");
      stand.ownPlayer = true;
      // Vanilla's skin manager fills your own profile's textures from the launch, as it does for the player.
      mc.getSkinManager().register(stand.getGameProfile(), (type, location, texture) -> {
        if (type != com.mojang.authlib.minecraft.MinecraftProfileTexture.Type.SKIN) return;
        stand.skin = location;
        stand.type = "slim".equals(texture.getMetadata("model")) ? "slim" : "default";
      }, true);
      self = stand;
    }
    self.ticks = Viewer.ticks;
    return self;
  }

  /** Your skin for the Locker's header face. */
  static net.minecraft.resource.Identifier selfSkin() {
    ClientPlayerEntity player = self();
    return player == null ? null : player.getSkinTextureLocation();
  }

  /** True for the main menu's stand-in for your player (its nametag stays hidden, as your own does). */
  static boolean isSelf(net.minecraft.entity.Entity entity) {
    return entity != null && entity == self && Minecraft.getInstance().player == null;
  }

  private static ClientPlayerEntity player() {
    Minecraft mc = Minecraft.getInstance();
    net.minecraft.world.World world = world();
    if (world == null) return null;
    if (model == null || model.world != world) {
      model = new PreviewPlayer(world);
      // The player constructor moves the mannequin to the world spawn but leaves its cape trail at the origin, which
      // swung Lunar cloaks out flat on the tiles; start the trail where it stands.
      model.capeX = model.lastCapeX = model.x;
      model.capeY = model.lastCapeY = model.y;
      model.capeZ = model.lastCapeZ = model.z;
    }
    model.ticks = Viewer.ticks;
    return model;
  }

  /**
   * A Lunar model element's view ({@code ui.osr.e.b.a}): its display, the element's GUI rectangle, its zoom (the
   * page's value plus any scrolling), and the drag turn (yaw and pitch, degrees) and pan (GUI units).
   */
  record View(ModelDisplay display, double x, double y, double w, double h, double zoom, float yaw, float pitch, double panX, double panY,
      ModelDisplay frame) {
    View(ModelDisplay display, double x, double y, double w, double h, double zoom, float yaw, float pitch, double panX, double panY) {
      this(display, x, y, w, h, zoom, yaw, pitch, panX, panY, display);
    }

    View(ModelDisplay display, double x, double y, double w, double h, double zoom) {
      this(display, x, y, w, h, zoom, 0, 0, 0, 0);
    }

    /**
     * Lunar's {@code ignoreDisplayZoomOffsets} ({@code ui.osr.e.c.c.d}): the display's turns, but DUMMY's position and
     * zoom.
     */
    View ignoringDisplayZoomOffsets() {
      return new View(display, x, y, w, h, zoom, yaw, pitch, panX, panY, ModelDisplay.DUMMY);
    }

    /** GUI units per block: Lunar's {@code height / 1.9 * display zoom * element zoom}. */
    double scale() {
      return h / 1.9 * frame.zoom * zoom;
    }

    /** {degrees, axis} turns in Lunar's order: the drag pitch, the display's own, then the drag yaw. */
    float[][] turns() {
      List<float[]> turns = new ArrayList<>();
      if (pitch != 0) turns.add(new float[] {pitch, 1, 0, 0});
      turns.addAll(Arrays.asList(display.rotations));
      if (yaw != 0) turns.add(new float[] {yaw, 0, 1, 0});
      return turns.toArray(new float[0][]);
    }
  }

  /**
   * From GUI space to the model's feet in block units, y up, facing the viewer, as Lunar's 1.8 renderer does it
   * ({@code ui.osr.e.c.c}): the pivot at {@code (x + w * display.x + panX, y + h / 2 + h * display.y + panY)},
   * {@link View#scale} units per block, the turns about the pivot, and the feet 0.95 blocks below it.
   */
  static void place(View v) {
    double s = v.scale();
    GL11.glTranslated(v.x() + v.w() * v.frame().x + v.panX(), v.y() + v.h() / 2 + v.h() * v.frame().y + v.panY(), 50);
    GL11.glScaled(s, -s, s);
    for (float[] turn : v.turns()) GL11.glRotatef(turn[0], turn[1], turn[2], turn[3]);
    GL11.glTranslated(0, -.95, 0);
  }

  /**
   * An emote card's frame: from GUI space to the player model's (where {@link LunarEmotes} draws the emote body), as
   * Lunar's emote renderer turns and scales its body at the view's feet ({@code r.a.a.f.a.a.b.f.a}, body yaw 0).
   */
  static void emoteFrame(View view) {
    place(view);
    GL11.glRotated(180, 0, 1, 0);
    GL11.glScaled(-.9375, -.9375, .9375);
    GL11.glTranslated(0, -1.5078125, 0);
  }

  /** Vanilla's GUI entity draw at a view's feet (it undoes renderEntity's own move and flip). */
  static void renderEntity(View v, net.minecraft.entity.living.LivingEntity entity) {
    GL11.glPushMatrix();
    tileTurns = v.turns();
    try {
      place(v);
      GL11.glScaled(1, -1, 1);
      GL11.glTranslated(0, 0, -50);
      SurvivalInventoryScreen.renderEntity(0, 0, 1, 0, 0, entity);
    } finally {
      tileTurns = null;
      GL11.glPopMatrix();
    }
  }

  /** A skin on the mannequin in a view (lit from the viewer's side, as Lunar's elements are). */
  static void drawSkin(net.minecraft.resource.Identifier texture, boolean slim, View view) {
    PreviewPlayer player = (PreviewPlayer) player();
    if (player == null || texture == null) return;
    net.minecraft.resource.Identifier old = player.skin;
    String type = player.type;
    GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
    try {
      player.skin = texture;
      player.type = slim ? "slim" : "default";
      // Undo a raw glColor and depth switch-off behind GlStateManager's cache (see drawItem).
      GL11.glEnable(GL11.GL_DEPTH_TEST);
      GL11.glColor4f(1, 1, 1, 1);
      renderEntity(view, player);
    } finally {
      player.skin = old;
      player.type = type;
      GL11.glPopAttrib();
      GlStateManager.color4f(1, 1, 1, 1);
    }
  }

  /** The skin your player wears in {@link #drawPlayer} while {@link #withSkin} runs, once its texture has loaded. */
  private static LunarSkins.Skin skinOverride;

  /**
   * Runs {@code draw} with your player in the Locker wearing {@code skin} (an outfit's, Lunar's {@code skinOverride});
   * null keeps your own.
   */
  static void withSkin(LunarSkins.Skin skin, Runnable draw) {
    LunarSkins.Skin previous = skinOverride;
    skinOverride = skin;
    try {
      draw.run();
    } finally {
      skinOverride = previous;
    }
  }

  /** The override's texture while your player is drawn in the Locker, else null. */
  static net.minecraft.resource.Identifier overrideSkin() {
    return drawingPlayer && skinOverride != null ? LunarSkins.texture(skinOverride) : null;
  }

  static String overrideType() {
    return skinOverride != null && skinOverride.slim ? "slim" : "default";
  }

  /** True while your own player is drawn in the Locker (its nametag stays hidden there). */
  static boolean drawingPlayer;
  /**
   * What {@link #drawPlayer} puts in the player's hand (null: nothing). Lunar's dummy holds only the loadout preview's
   * picked tool, never your real item; the Locker sets this around that preview.
   */
  static net.minecraft.item.ItemStack held;

  /**
   * Your own player wearing {@code cosmetics} in a view (the loadout preview, fits, outfit cards). The live cosmetic
   * list is restored afterwards.
   */
  static void drawPlayer(java.util.List<Equipped> cosmetics, int selected, View view) {
    ClientPlayerEntity player = self();
    if (player == null) return;
    drawingPlayer = true;
    UUID id = player.getUuid();
    List<Equipped> previous = Viewer.cosmetics.get(id);
    net.minecraft.item.ItemStack[] hand = player.inventory.items;
    int slot = player.inventory.selectedSlot;
    net.minecraft.item.ItemStack real = hand[slot];
    hand[slot] = held;
    GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
    GL11.glPushMatrix();
    try {
      Viewer.cosmetics.put(id, cosmetics);
      exempt = selected;
      // The Locker's tiles switch depth testing off with raw GL after each draw, behind GlStateManager's cache,
      // so renderEntity's enableDepth can be a no-op: switch it on here (restored by the attrib pop).
      GL11.glEnable(GL11.GL_DEPTH_TEST);
      GL11.glColor4f(1, 1, 1, 1);  // see draw(): undo a raw glColor that GlStateManager doesn't know about
      renderEntity(view, player);
    } finally {
      hand[slot] = real;
      drawingPlayer = false;
      exempt = -1;
      if (previous == null) Viewer.cosmetics.remove(id);
      else Viewer.cosmetics.put(id, previous);
      GL11.glPopMatrix();
      GL11.glPopAttrib();
      GlStateManager.color4f(1, 1, 1, 1);
    }
  }

  /** True during the highlight's cosmetic pass: the player's body, armor, held item and head item stay undrawn. */
  static boolean cosmeticOnly;

  /**
   * Lunar's highlight on cosmetic {@code id} of the loadout preview drawn by {@link #drawPlayer} with the same
   * arguments, in {@code color}, clipped to the GUI rectangle (x, y, w, h). Nothing when it isn't worn there.
   */
  static void highlight(List<Equipped> cosmetics, int selected, int id, int color, View view, double x, double y, double w, double h) {
    Equipped item = cosmetics.stream().filter(e -> e.id == id).findFirst().orElse(null);
    if (item == null) return;
    picking = true;
    try {
      Highlight.draw(
          () -> drawPlayer(cosmetics, selected, view),
          () -> {
            cosmeticOnly = true;
            try {
              drawPlayer(List.of(item), selected, view);
            } finally {
              cosmeticOnly = false;
            }
          },
          color, x, y, w, h);
    } finally {
      picking = false;
    }
  }

  private static final java.nio.FloatBuffer depth = org.lwjgl.BufferUtils.createFloatBuffer(1);
  /** True during {@link #pick}: vanilla and other mods' capes stay hidden, or one would stand in for a Lunar cloak. */
  static boolean picking;
  /**
   * While a view draws, its turns ({@link View#turns}); renderEntity's lights are then replaced with screen-space GUI
   * item lighting ({@code SurvivalInventoryScreenMixin}, {@link Hooks#tileLights}).
   */
  static float[][] tileTurns;

  /**
   * Which of {@code cosmetics} is frontmost at framebuffer pixel (px, py) in the loadout preview, or -1: the
   * player is drawn depth-only alone and then with each cosmetic, and a cosmetic that brings the depth under the
   * cursor closer is there. Reads the depth buffer once per pass, so call it only while the cursor moves over the
   * preview. The caller scissors to the preview; the depth there is cleared afterwards.
   */
  static int pick(List<Equipped> cosmetics, View view, int px, int py) {
    GL11.glPushAttrib(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
    picking = true;
    try {
      GL11.glColorMask(false, false, false, false);
      float body = depthPass(List.of(), view, px, py), nearest = body;
      int found = -1;
      for (Equipped item : cosmetics) {
        float d = depthPass(List.of(item), view, px, py);
        if (d < nearest - 1e-6F) { nearest = d; found = item.id; }
      }
      GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
      return found;
    } finally {
      picking = false;
      GL11.glPopAttrib();
    }
  }

  private static float depthPass(List<Equipped> cosmetics, View view, int px, int py) {
    GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
    drawPlayer(cosmetics, -1, view);
    depth.clear();
    GL11.glReadPixels(px, py, 1, 1, GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT, depth);
    return depth.get(0);
  }

  /** A Locker item's card picture in a view: the mannequin wearing a cosmetic, or playing an emote. */
  static void draw(Locker.Item item, View view, float elapsed) {
    ClientPlayerEntity player = player();
    if (player != null) drawItem(item, player, view, elapsed);
  }

  /**
   * A cosmetic alone, as Lunar's {@code ui.osr.e.c.a} draws it at 0.8 in the w x h card around (cx, cy): GEK models
   * fitted to the card (pet cards, the equipped list, a fit's items; see {@link AnimatedLayer#drawAlone}), cloaks
   * ({@link CapeLayer#drawAlone}) and legacy models ({@link LegacyLayer#drawAlone}); classic wings go through their
   * GEK model. False when it can't yet (assets loading).
   */
  static boolean drawAlone(Locker.Item item, double cx, double cy, double w, double h) {
    ClientPlayerEntity player = player();
    Assets.Entry entry = Assets.catalog.get(item.id);
    if (player == null || entry == null) return false;
    Locker.requestPreview(item);
    Assets.Texture texture = Assets.textures.get(item.id);
    ObjMesh mesh = entry.legacy == null ? null : Assets.meshes.get(entry.modelHash());
    if (!entry.animated() && (texture == null || !entry.category.equals("cloak") && mesh == null)) return false;
    GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
    try {
      GL11.glEnable(GL11.GL_DEPTH_TEST);  // see drawItem: raw GL behind GlStateManager's cache
      GL11.glColor4f(1, 1, 1, 1);
      if (entry.animated()) return AnimatedLayer.drawAlone(player, Locker.previewEquipment(item).get(0), cx, cy, w, h, .8);
      // Lunar's element state for these: rescaled normals, blending, alpha test, colour material, GUI item light.
      GL11.glEnable(org.lwjgl.opengl.GL12.GL_RESCALE_NORMAL);
      GL11.glDisable(GL11.GL_CULL_FACE);
      GL11.glEnable(GL11.GL_BLEND);
      GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
      GL11.glPushMatrix();
      GL11.glLoadIdentity();
      Lighting.turnOnGui();
      GL11.glPopMatrix();
      if (entry.category.equals("cloak")) CapeLayer.drawAlone(texture, cx - w / 2, cy - h / 2, w, h, .8);
      else LegacyLayer.drawAlone(entry, texture, mesh, cx - w / 2, cy - h / 2, w, h, .8);
      return true;
    } finally {
      Lighting.turnOff();
      GL11.glPopAttrib();
      GlStateManager.color4f(1, 1, 1, 1);
    }
  }

  private static void drawItem(Locker.Item item, ClientPlayerEntity player, View view, float elapsed) {
    Locker.requestPreview(item);
    GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
    try {
      // Each tile switches depth testing off with raw GL afterwards, behind GlStateManager's cache, so renderEntity's
      // enableDepth can be a no-op. Without depth the mannequin's back drew over its front, and every emote card but
      // the first showed the body mesh's back and inner faces as stripes (Lunar draws each card with depth).
      GL11.glEnable(GL11.GL_DEPTH_TEST);
      if (item.kind == Locker.Kind.EMOTE) {
        GL11.glPushMatrix();
        try {
          // Screen-space GUI item lighting, as Lunar's elements (see Hooks.tileLights).
          GL11.glPushMatrix();
          GL11.glLoadIdentity();
          Lighting.turnOnGui();
          GL11.glPopMatrix();
          emoteFrame(view);
          Hooks.gui(true);
          if (!LunarEmotes.preview(item.id, player, elapsed))
            PixelGrid.suspended(() -> LockerUi.centered("Loading...", 0, 0, 8, LockerUi.MUTED));
        } finally {
          Hooks.gui(false);
          GL11.glPopMatrix();
          Lighting.turnOff();
        }
      } else if (item.kind == Locker.Kind.COSMETIC) {
        UUID id = player.getUuid();
        List<Equipped> previous = Viewer.cosmetics.get(id);
        GlStateManager.pushMatrix();
        try {
          Viewer.cosmetics.put(id, Locker.previewEquipment(item));
          // The tile behind was drawn with a raw glColor, so renderEntity's GlStateManager.color(1, 1, 1, 1) is a
          // cached no-op and the mannequin came out tinted with the card's near-black colour.
          GL11.glColor4f(1, 1, 1, 1);
          renderEntity(view, player);
        } finally {
          GlStateManager.popMatrix();
          if (previous == null) Viewer.cosmetics.remove(id);
          else Viewer.cosmetics.put(id, previous);
        }
      } else if (item.kind == Locker.Kind.BADGE) {
        Assets.Texture badge = Badges.textures.get(item.id);
        // The card's old badge placement: 0.43 of its height, the bottom at 0.7 of that above its foot.
        double hh = view.h(), size = Math.max(12, (int) (hh * .43)), foot = view.y() + hh - (hh > 60 ? 6 : 2);
        if (badge != null)
          LockerUi.texture(
              badge.location,
              view.x() + (view.w() - size) / 2,
              foot - size * 1.7,
              size,
              size,
              badge.animation.frame(Viewer.ticks) / (double) badge.animation.rows,
              1d / badge.animation.rows);
      } else LockerUi.centered("JAM", view.x() + view.w() / 2, view.y() + view.h() / 2 - 9, 18, LockerUi.ACCENT);
    } finally {
      GL11.glPopAttrib();
      GlStateManager.color4f(1, 1, 1, 1);
    }
  }
}
