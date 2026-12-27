package lunarviewer;

import net.minecraft.client.*;
import net.minecraft.client.gui.*;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.entity.PlayerRenderer;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.resource.Identifier;
import org.lwjgl.opengl.GL11;

public final class Hooks {
  private static float partial;
  // Lunar's logo sizes: Tab picks one per GUI scale, nametags use the 256-pixel one.
  private static final Identifier LOGO_16 = new Identifier("lunarviewer", "logo/logo-16x16.png");
  private static final Identifier LOGO_24 = new Identifier("lunarviewer", "logo/logo-24x24.png");
  private static final Identifier LOGO_32 = new Identifier("lunarviewer", "logo/logo-32x32.png");
  private static final Identifier LOGO_100 = new Identifier("lunarviewer", "logo/logo-100x100.png");
  private static final Identifier LOGO_NAMETAG = new Identifier("lunarviewer", "logo/logo-256x256.png");
  private static final Identifier PLUS = new Identifier("lunarviewer", "plus.png");

  private static int gui;

  public static void partial(float value) { partial = value; }

  /** An outfit's skin on your player while the Locker draws its mannequin (Lunar's skinOverride), else null. */
  public static net.minecraft.resource.Identifier lockerSkin() { return LockerPreview.overrideSkin(); }

  /** The model type ("slim" or "default") that goes with {@link #lockerSkin}. */
  public static String lockerModel() { return LockerPreview.overrideType(); }

  /** Entering (true) or leaving a GUI entity draw: the inventory player or a Locker preview. */
  public static void gui(boolean entering) { gui += entering ? 1 : -1; }

  /**
   * This frame's partial tick from the game timer. GUI entity draws pass 1.0 as their partial, so animation
   * clocks that must keep moving smoothly in GUIs read this instead.
   */
  static float framePartial() {
    return ((lunarviewer.mixin.MinecraftAccessor) Minecraft.getInstance()).lunarviewer$timer().partialTick;
  }

  /** True while an entity is drawn into a GUI rather than the world. */
  static boolean inGui() { return gui > 0; }
  /** Whether PlayerModel.render skips the body: the Locker's highlight pass draws one cosmetic without it. */
  public static boolean emote(Entity entity) {
    return LockerPreview.cosmeticOnly;
  }

  /** The GL state around an emote's draw, as the vanilla player render it replaces leaves it: no culling, rescaled normals, alpha test. */
  static void emoteState() {
    GlStateManager.disableCull();
    GlStateManager.enableRescaleNormal();
    GlStateManager.enableAlphaTest();
  }

  /** After an emote's draw ({@link #emoteState}). */
  static void emoteStateEnd() {
    GlStateManager.disableRescaleNormal();
    GlStateManager.enableCull();
  }

  /**
   * Lunar's emote render ({@code r.a.a.c.a}, at priority 99 on RenderPlayer.doRender's HEAD): while a player's emote
   * model draws, the whole vanilla render is cancelled and the model draws in Lunar's own transform
   * ({@code r.a.a.f.a.a.b.f.a}): to the player, scaled 0.9375, turned by the body yaw (the vehicle's while riding, +90
   * for minecarts) or, asleep, by the bed's angle and 270 with no lying down. So there's no death tilt, hurt tint,
   * sneak offset, Dinnerbone flip, stuck arrows, deadmau5 ears or held item. The armour, cape and cosmetics draw on
   * the emote pose (the mod's layers, which follow it), then Lunar's label. True when the emote drew.
   */
  public static boolean emoteRender(PlayerRenderer renderer, net.minecraft.client.entity.living.player.ClientPlayerEntity player,
      double x, double y, double z, float partial) {
    if (!LunarEmotes.active(player.getUuid())) return false;
    return GlGuard.run("emote render", () -> emoteRenderDrawn(renderer, player, x, y, z, partial));
  }

  private static boolean emoteRenderDrawn(PlayerRenderer renderer, net.minecraft.client.entity.living.player.ClientPlayerEntity player,
      double x, double y, double z, float partial) {
    if (LockerPreview.cosmeticOnly || player.isInvisible() || player.isSpectator()
        || !Viewer.showsEmotes(player.getUuid()) || !LunarEmotes.active(player.getUuid())) return false;
    float yaw = player.lastBodyYaw + (player.bodyYaw - player.lastBodyYaw) * partial;
    if (player.vehicle instanceof net.minecraft.entity.living.LivingEntity mount)
      yaw = mount.lastBodyYaw + (mount.bodyYaw - mount.lastBodyYaw) * partial;
    else if (player.vehicle != null) {
      yaw = player.vehicle.lastYaw + (player.vehicle.yaw - player.vehicle.lastYaw) * partial;
      if (player.vehicle instanceof net.minecraft.entity.vehicle.MinecartEntity) yaw += 90;
    }
    lunarviewer.mixin.LivingEntityRendererAccessor access = (lunarviewer.mixin.LivingEntityRendererAccessor) renderer;
    GlStateManager.pushMatrix();
    try {
      GlStateManager.translated(x, y, z);
      GlStateManager.scalef(.9375F, .9375F, .9375F);
      if (player.isSleeping()) {
        GlStateManager.rotatef(player.getSleepingCameraAngle(), 0, 1, 0);
        GlStateManager.rotatef(270, 0, 1, 0);
      } else GlStateManager.rotatef(360 - yaw, 0, 1, 0);
      // Into PlayerModel space (Y down, facing -Z), where the emote draw and the layers expect to start.
      GlStateManager.scalef(1, -1, -1);
      GlStateManager.translatef(0, -1.5078125F, 0);
      emoteState();
      if (!LunarEmotes.renderModel(player, partial)) return false;
      float age = player.ticks + partial;
      float headYaw = player.lastHeadYaw + (player.headYaw - player.lastHeadYaw) * partial;
      float pitch = player.lastPitch + (player.pitch - player.lastPitch) * partial;
      float speed = Math.min(1, player.lastWalkAnimationSpeed + (player.walkAnimationSpeed - player.lastWalkAnimationSpeed) * partial);
      float progress = player.walkAnimationProgress - player.walkAnimationSpeed * (1 - partial);
      // Other mods' cosmetics attach to the model's parts (Badlion's from vanilla's cape layer), so every layer but
      // this mod's own draws with the parts on the emote (EmoteParts). Vanilla's running layers don't read them: the
      // armour is Lunar's emote armour, the cape uses only its own part.
      net.minecraft.client.render.model.entity.PlayerModel model = renderer.getModel();
      float[] rest = EmoteParts.read(model), posed = EmoteParts.posed(player.getUuid(), "slim".equals(player.getModelType()));
      try {
        for (net.minecraft.client.render.entity.layer.EntityRenderLayer<net.minecraft.entity.living.LivingEntity> layer : access.lunarviewer$layers()) {
          Object kind = layer;
          if (kind instanceof net.minecraft.client.render.entity.layer.StuckArrowLayer
              || kind instanceof net.minecraft.client.render.entity.layer.Deadmau5Layer
              || kind instanceof net.minecraft.client.render.entity.layer.ItemInHandLayer) continue;
          boolean own = layer.getClass().getName().startsWith("lunarviewer.");
          EmoteParts.apply(model, own || posed == null ? rest : posed);
          GlStateManager.color4f(1, 1, 1, 1);
          layer.render(player, progress, speed, partial, age, headYaw - yaw, pitch, .0625F);
        }
      } finally {
        EmoteParts.apply(model, rest);
      }
    } finally {
      emoteStateEnd();
      GlStateManager.popMatrix();
    }
    emoteLabel(access, player, x, y, z, partial);
    return true;
  }
  /** During an emote, draws this armor piece on the emote model; true replaces vanilla's piece. */
  public static boolean emoteArmor(Entity entity, int slot, float partial) {
    if (LockerPreview.cosmeticOnly) return true;
    if (!(entity instanceof net.minecraft.client.entity.living.player.ClientPlayerEntity) || !LunarEmotes.rendered(entity.getUuid())) return false;
    LunarEmotes.drawArmorPiece((net.minecraft.client.entity.living.player.ClientPlayerEntity) entity, slot, partial);
    return true;
  }

  /** Whether this entity's emote model was drawn this frame. */
  public static boolean emoting(Entity entity) { return LockerPreview.cosmeticOnly || LunarEmotes.rendered(entity.getUuid()); }

  public static boolean emoteHeldItem(Entity entity) {
    return LockerPreview.cosmeticOnly || LunarEmotes.rendered(entity.getUuid()) && LunarEmotes.heldItemScale(entity.getUuid()) == 0;
  }

  /** True when a Lunar cape replaces the vanilla (or another mod's) cape for this player. */
  public static boolean customCape(Entity entity) {
    return Viewer.on && (LockerPreview.picking || Assets.cape(entity.getUuid()) != null);
  }

  // ---- Lunar logos and badges in Tab (Lunar's GuiPlayerTabOverlay mixin) ----

  /** The players this Tab render lists (it measures each one's name once); Lunar asks about their logos. */
  private static final java.util.Set<java.util.UUID> tabShown = new java.util.LinkedHashSet<>();

  /** A logo, Lunar+ overlay or badge queued by {@code PlayerTabOverlay.render}, drawn after the list. */
  /** A queued Tab logo, or (with a null logo) a badge by id, drawn once its texture has loaded. */
  private record TabIcon(Badges.Logo logo, int badge, float x, float y) {}
  private static final java.util.List<TabIcon> tabIcons = new java.util.ArrayList<>();

  private static Badges.Logo logo(PlayerInfo info) {
    return info == null ? null : TabLogos.get(info.getProfile().getId());
  }

  private static boolean tabLogo(Badges.Logo logo) { return logo != null && LunarConfig.showTabIcon; }

  /** Lunar's {@code offsetText}: the head column widens 9 to 18 only with icons on the right and Show Tab Icon on. */
  public static boolean tabWideHead() { return LunarConfig.tabIconsOnRight && LunarConfig.showTabIcon; }

  /** Whether Tab shows a badge: Lunar gates it (and its width) on the badge id, before the texture has loaded. */
  private static boolean tabBadge(Badges.Logo logo) {
    return logo != null && LunarConfig.showTabBadge && logo.badge() > 0;
  }

  /**
   * Extra Tab name width, as Lunar's {@code bUh()}: 9 for the logo and 9 for the badge, but only when icons are on the
   * right with Show Tab Icon on, or Show Tab Badge is on (with neither, the name column keeps vanilla's width).
   */
  public static int tabIconWidth(PlayerInfo info) {
    if (info != null && info.getProfile().getId() != null
        && Subscriptions.realTabPlayer(info.getProfile().getId(), info.getProfile().getName()))
      tabShown.add(info.getProfile().getId());
    if (!(LunarConfig.tabIconsOnRight && LunarConfig.showTabIcon) && !LunarConfig.showTabBadge) return 0;
    Badges.Logo logo = logo(info);
    return (tabLogo(logo) ? 9 : 0) + (tabBadge(logo) ? 9 : 0);
  }

  /** Where the name draws: 9 right of {@code x} when its logo goes before it (queued here), else at {@code x}. */
  public static float tabNameX(PlayerInfo info, float x, float y) {
    Badges.Logo logo = logo(info);
    if (!tabLogo(logo) || LunarConfig.tabIconsOnRight) return x;
    tabIcons.add(new TabIcon(logo, 0, x, y));
    return x + 9;
  }

  /** After the name draw returned {@code end}: queues the badge 1 right of the name; returns the new end. */
  public static int tabNameEnd(PlayerInfo info, int end, float y) {
    Badges.Logo logo = logo(info);
    if (!tabBadge(logo)) return end;
    tabIcons.add(new TabIcon(null, logo.badge(), end + 1, y));
    return end + 8;
  }

  /** "Show Lunar Icons on Right": the logo sits where vanilla's ping was (queued here), and the ping moves 10 right. */
  public static int tabPingWidth(PlayerInfo info, int width, int x, int y) {
    if (!LunarConfig.tabIconsOnRight) return width;
    Badges.Logo logo = logo(info);
    if (tabLogo(logo)) tabIcons.add(new TabIcon(logo, 0, x + width - 2 - 9, y));
    return width + 10;
  }

  public static void drawTabIcons() {
    TabLogos.shown(tabShown, System.currentTimeMillis());
    tabShown.clear();
    if (tabIcons.isEmpty()) return;
    // Lunar picks the logo resolution from the GUI scale.
    Identifier logoTexture = switch (new net.minecraft.client.render.Window(Minecraft.getInstance()).getScale()) {
      case 1, 2 -> LOGO_16;
      case 3 -> LOGO_24;
      case 4 -> LOGO_32;
      default -> LOGO_100;
    };
    for (TabIcon icon : tabIcons) {
      if (icon.logo() != null) {
        quad(logoTexture, icon.x(), icon.y(), 8, icon.logo().color(), 1, true, 0, 1);
        if (icon.logo().plus() != 0) quad(PLUS, icon.x() + 5, icon.y() + 1.5F, 3, icon.logo().plus(), 1, true, 0, 1);
      } else {
        Assets.Texture badge = Badges.textures.get(icon.badge());
        if (badge != null) quad(badge.location, icon.x(), icon.y(), 8, 0xffffff, 1, false, badge.animation.frame(Viewer.ticks), badge.animation.rows);
      }
    }
    tabIcons.clear();
  }

  /** After vanilla draws the first-person right arm. */
  public static void firstPersonArm(PlayerRenderer renderer, net.minecraft.client.entity.living.player.ClientPlayerEntity player) {
    GlGuard.run("first person", () -> AnimatedLayer.renderFirstPerson(renderer, player));
  }

  public static void addLayer(PlayerRenderer player) {
    lunarviewer.mixin.LivingEntityRendererAccessor layers = (lunarviewer.mixin.LivingEntityRendererAccessor) player;
    layers.lunarviewer$addLayer(new CapeLayer());
    layers.lunarviewer$addLayer(new LegacyLayer(player));
    layers.lunarviewer$addLayer(new AnimatedLayer(player));
  }

  /**
   * Draws a {@code size}-square texture at (x, y), tinted {@code color} at {@code alpha}, showing animation frame
   * {@code frame} of {@code rows}. Binds go through the TextureManager (GlStateManager's cache), so the binding
   * isn't read back with glGet, which would stall threaded drivers every frame.
   */
  private static void quad(Identifier texture, float x, float y, float size, int color, float alpha, boolean smooth, int frame, int rows) {
    GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
    try {
      Assets.bind(texture);
      if (smooth) GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
      GL11.glEnable(GL11.GL_TEXTURE_2D);
      GL11.glEnable(GL11.GL_BLEND);
      GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
      GL11.glColor4f((color >> 16 & 255) / 255F, (color >> 8 & 255) / 255F, (color & 255) / 255F, alpha);
      float v0 = frame / (float) rows, v1 = (frame + 1) / (float) rows;
      net.minecraft.client.render.vertex.Tesselator tesselator = net.minecraft.client.render.vertex.Tesselator.getInstance();
      net.minecraft.client.render.vertex.BufferBuilder buffer = tesselator.getBuffer();
      buffer.begin(GL11.GL_QUADS, net.minecraft.client.render.vertex.DefaultVertexFormat.POSITION_TEX);
      buffer.vertex(x, y + size, 0).texture(0, v1).nextVertex();
      buffer.vertex(x + size, y + size, 0).texture(1, v1).nextVertex();
      buffer.vertex(x + size, y, 0).texture(1, v0).nextVertex();
      buffer.vertex(x, y, 0).texture(0, v0).nextVertex();
      tesselator.end();
    } finally {
      GL11.glPopAttrib();
    }
  }

  /**
   * {@link #quad} inside a nametag, as a draw OneClient's Argentum can batch with the label's own: the tint in the
   * vertices (its text format, POSITION_TEX_COLOR) and the state through GlStateManager, where Argentum reads it. The
   * state is what vanilla's label already has at both hooks (texturing, blending with its blend function), so nothing
   * needs restoring. With Argentum's batching, the logo then draws with every label's pass of the same state, after
   * the text of that pass; without it, it draws at once, as before.
   */
  private static void tagQuad(Identifier texture, float x, float y, float size, int color, float alpha, boolean smooth, int frame, int rows) {
    net.minecraft.client.render.texture.TextureManager textures = Minecraft.getInstance().getTextureManager();
    Assets.bind(texture);
    if (smooth) smooth(textures.get(texture));
    GlStateManager.enableTexture();
    GlStateManager.enableBlend();
    GlStateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
    float r = (color >> 16 & 255) / 255F, g = (color >> 8 & 255) / 255F, b = (color & 255) / 255F;
    float v0 = frame / (float) rows, v1 = (frame + 1) / (float) rows;
    // The bytes BufferBuilder's vertex/texture/color calls write (floats, then the colour as its (int) (c * 255) bytes
    // in R, G, B, A order, read as a little-endian int: every platform OneClient runs on), in one bulk write; Argentum's
    // capture reads the same buffer.
    int rgba = (int) (r * 255F) & 255 | ((int) (g * 255F) & 255) << 8 | ((int) (b * 255F) & 255) << 16 | ((int) (alpha * 255F) & 255) << 24;
    int[] q = QUAD;
    corner(q, 0, x, y + size, 0, v1, rgba);
    corner(q, 1, x + size, y + size, 1, v1, rgba);
    corner(q, 2, x + size, y, 1, v0, rgba);
    corner(q, 3, x, y, 0, v0, rgba);
    net.minecraft.client.render.vertex.Tesselator tesselator = net.minecraft.client.render.vertex.Tesselator.getInstance();
    net.minecraft.client.render.vertex.BufferBuilder buffer = tesselator.getBuffer();
    buffer.begin(GL11.GL_QUADS, net.minecraft.client.render.vertex.DefaultVertexFormat.POSITION_TEX_COLOR);
    buffer.vertices(q);
    tesselator.end();
  }

  /** {@link #tagQuad}'s four POSITION_TEX_COLOR vertices, 6 ints each (render thread). */
  private static final int[] QUAD = new int[24];

  private static void corner(int[] q, int i, float x, float y, float u, float v, int rgba) {
    // vertex() adds its (zero) offset in double: -0 becomes +0.
    q[i * 6] = Float.floatToRawIntBits(x + 0F);
    q[i * 6 + 1] = Float.floatToRawIntBits(y + 0F);
    q[i * 6 + 2] = 0;
    q[i * 6 + 3] = Float.floatToRawIntBits(u);
    q[i * 6 + 4] = Float.floatToRawIntBits(v);
    q[i * 6 + 5] = rgba;
  }

  /**
   * Linear minification on a bound logo texture, set once per texture object and GL id (a resource reload gives the
   * object a new id): it's the texture's own state, and nothing else changes it.
   */
  private static void smooth(net.minecraft.client.render.texture.Texture texture) {
    if (texture == null) return;
    int id = texture.getGlId();
    if (SMOOTHED.size() > 64) SMOOTHED.clear();
    Integer set = SMOOTHED.put(texture, id);
    if (set == null || set != id) GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
  }

  /** By identity: a handful of logo and badge textures (dropped wholesale past 64, should textures keep coming). */
  private static final java.util.Map<net.minecraft.client.render.texture.Texture, Integer> SMOOTHED = new java.util.IdentityHashMap<>();


  /** The player whose emote label is drawing: its nametag hooks run in emote style ({@link NameTag#emote}). */
  private static Entity emoteTag;

  /**
   * An emoting player's label. Lunar draws its own in place of the vanilla one ({@code r.a.a.b.a.a.a},
   * {@code legacy.wrapper.i.a}): the display name once, 0.9 above the head bone's origin (its +0.7, -0.3 and +0.5),
   * otherwise as vanilla's label (box, see-through then depth-tested text), with the Lunar logo and Plus dot only in
   * the depth-tested pass and no badge. Here vanilla's own label call ({@code renderName}) draws it, moved so vanilla's
   * {@code height + 0.5} lift lands on that point, so the other mods' nametag hooks (LabyMod's badges and voice icon,
   * Badlion's icons, PolyNametag) decorate it where they decorate any label. Vanilla's call keeps its name test (none
   * over the camera's own player), distance, sneaking style and score line, which Lunar's label doesn't have.
   */
  private static void emoteLabel(lunarviewer.mixin.LivingEntityRendererAccessor renderer,
      net.minecraft.entity.living.player.PlayerEntity player, double x, double y, double z, float partial) {
    double[] head = LunarEmotes.headOffset(player, partial);
    if (head == null) return;
    emoteTag = player;
    try {
      renderer.lunarviewer$renderNameTag(player, x + head[0], y + head[1] + .9 - (player.height + .5), z + head[2]);
    } finally {
      emoteTag = null;
    }
  }

  /** Whether to skip this label: an emoting player's other labels, which would float over where the body stood. */
  public static boolean hideEmotingLabel(Entity e) {
    return e != emoteTag && e instanceof net.minecraft.entity.living.player.PlayerEntity && LunarEmotes.rendered(e.getUuid());
  }

  // ---- Lunar logos and badges on nametags (Lunar's renderLivingLabel and renderNametagAdditions) ----

  /**
   * One label's Lunar additions. The box grows {@link #pad} on each side: 6 for the 10-pixel logo inside it on
   * the left, 5 for the 8-pixel badge at its right end; the text moves {@link #shift} from vanilla's x (Lunar's
   * {@code -pad + (logo ? 12 : 0)}). {@code emote}: an emoting player's label ({@link #emoteLabel}).
   */
  record NameTag(Badges.Logo logo, boolean icon, boolean badge, boolean emote) {
    int pad() { return (icon ? 6 : 0) + (badge ? 5 : 0); }
    int shift() { return (icon ? 12 : 0) - pad(); }
  }

  private static Entity tagEntity;
  private static String tagLabel;
  private static boolean tagEmote;
  private static NameTag tag;

  /**
   * The additions for this label, or null: Lunar decorates any label of a Lunar player that contains their
   * profile name (so HyInfo's stat lines without it get none), never a sneaking player's (Lunar's sneaking label
   * has none; PolyNametag sends those through this method too), with no invisibility check of its own (a label that
   * still renders for an invisible player keeps its logo), and shows the logo and badge per its nametag
   * switches unless the player's logo always shows. An emote label has the logo only, sneaking or not. Cached per
   * label: the nametag mixins (and the other mods, by reflection) ask several times.
   */
  public static NameTag nameTag(Entity e, String label) {
    if (!Viewer.on) return null;
    boolean emote = e == emoteTag;
    if (e == tagEntity && label == tagLabel && emote == tagEmote) return tag;
    tagEntity = e;
    tagLabel = label;
    tagEmote = emote;
    tag = null;
    if (!(e instanceof net.minecraft.entity.living.player.PlayerEntity player) || e.isSneaking() && !emote) return null;
    // Only players with a cosmetics push (Lunar's ps().bLr()); Tab's cached logos don't reach nametags.
    Badges.Logo logo = Viewer.logos.get(e.getUuid());
    if (logo == null) return null;
    String name = strip(player.getGameProfile().getName());
    if (name == null || name.isEmpty() || !strip(label).contains(name)) return null;
    boolean icon = logo.alwaysShow() || LunarConfig.showNametagIcon;
    boolean badge = !emote && (logo.alwaysShow() || LunarConfig.showNametagBadge) && logo.badge() > 0;
    return tag = icon || badge ? new NameTag(logo, icon, badge, emote) : null;
  }

  /** {@code Formatting.strip} (a regex), remembered per text: labels are rebuilt each frame with the same contents. */
  private static String strip(String text) {
    if (text == null) return null;
    String known = STRIPPED.get(text);
    if (known != null) return known;
    if (STRIPPED.size() > 512) STRIPPED.clear();
    String stripped = net.minecraft.text.Formatting.strip(text);
    if (stripped != null) STRIPPED.put(text, stripped);
    return stripped;
  }

  private static final java.util.Map<String, String> STRIPPED = new java.util.HashMap<>();

  /**
   * Widens the background vanilla or PolyNametag queued, before it's drawn: every vertex left of the middle
   * moves {@code pad} left and every other one right, which keeps PolyNametag's rounded corners and padding.
   */
  public static void widenNameTag(net.minecraft.client.render.vertex.BufferBuilder buffer, Entity e, String label) {
    NameTag tag = nameTag(e, label);
    int count = buffer.getVertexCount();
    if (tag == null || count == 0) return;
    java.nio.ByteBuffer bytes = buffer.getBuffer();
    int stride = buffer.getFormat().getVertexSize();
    float min = Float.MAX_VALUE, max = -Float.MAX_VALUE;
    for (int i = 0; i < count; i++) { float x = bytes.getFloat(i * stride); min = Math.min(min, x); max = Math.max(max, x); }
    float middle = (min + max) / 2;
    for (int i = 0; i < count; i++) {
      float x = bytes.getFloat(i * stride);
      bytes.putFloat(i * stride, x < middle ? x - tag.pad() : x + tag.pad());
    }
  }

  /** How far this label's text moves right of vanilla's x. */
  public static int nameTagShift(Entity e, String label) {
    NameTag tag = nameTag(e, label);
    return tag == null ? 0 : tag.shift();
  }

  /**
   * The logo, Lunar+ overlay and badge in the label's own transform: once after the see-through text (alpha
   * 0.15, no depth test) and once before the opaque text, as Lunar does. Mods that scale, offset or cancel the
   * nametag (PolyNametag, cera) apply to them too. An emote label's logo draws only before the opaque text, with a
   * larger Plus dot ({@link #emoteLabel}).
   */
  public static void nameTagAdditions(Entity e, String label, TextRenderer font, boolean seeThrough) {
    if (nameTag(e, label) == null) return;
    GlGuard.run("nametag logo", () -> nameTagAdditionsDrawn(e, label, font, seeThrough));
  }

  private static void nameTagAdditionsDrawn(Entity e, String label, TextRenderer font, boolean seeThrough) {
    NameTag tag = nameTag(e, label);
    if (tag == null || tag.emote() && seeThrough) return;
    float alpha = seeThrough ? .15F : 1, half = font.getWidth(label) / 2, top = label.equals("deadmau5") ? -10 : 0;
    float left = -half - 1 - tag.pad(), right = half + 1 + tag.pad();
    if (tag.emote()) {
      tagQuad(LOGO_NAMETAG, left + 1, top - 1.5F, 10, tag.logo().color(), 1, true, 0, 1);
      if (tag.logo().plus() != 0) tagQuad(PLUS, left + 8, top + .5F, 4, tag.logo().plus(), 1, true, 0, 1);
      return;
    }
    if (tag.icon()) {
      tagQuad(LOGO_NAMETAG, left + 1, top - 1.5F, 10, tag.logo().color(), alpha, true, 0, 1);
      if (tag.logo().plus() != 0) {
        GlStateManager.pushMatrix();
        GlStateManager.translatef(0, 0, -1);
        tagQuad(PLUS, left + 1 + 7.25F, top - 1.5F + 1.5F, 3, tag.logo().plus(), alpha, true, 0, 1);
        GlStateManager.popMatrix();
      }
    }
    Assets.Texture badge = tag.badge() ? Badges.textures.get(tag.logo().badge()) : null;
    if (badge != null)
      tagQuad(badge.location, right - 10, top - .5F, 8, 0xffffff, alpha, false, badge.animation.frame(Viewer.ticks), badge.animation.rows);
  }

  /**
   * After renderEntity's light setup in a Locker view ({@link LockerPreview#tileTurns} set): replaces its lights with
   * Minecraft's GUI item lighting in screen space, which is what Lunar's model elements show (tops brightest, the
   * left faces lit, the right ones dim, whatever the display's turn).
   */
  public static void tileLights(boolean before) {
    if (before || LockerPreview.tileTurns == null) return;
    GlStateManager.pushMatrix();
    GL11.glLoadIdentity();
    net.minecraft.client.render.platform.Lighting.turnOnGui();
    GlStateManager.popMatrix();
  }

  /** The Locker's preview mannequin (see {@link LockerPreview#ID}). */
  public static boolean isPreviewMannequin(net.minecraft.entity.Entity entity) {
    return entity != null && (LockerPreview.ID.equals(entity.getUuid())
        || LockerPreview.drawingPlayer && entity == net.minecraft.client.Minecraft.getInstance().player
        || LockerPreview.isSelf(entity));
  }
}
