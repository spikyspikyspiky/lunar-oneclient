package lunarviewer;

import java.util.*;
import net.minecraft.client.gui.screen.Screen;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

/**
 * Lunar's emote wheel, and its spray wheel (the same web component with "Equip Sprays", spray images and no jam
 * button): eight ring segments per page. Releasing the bound key uses the hovered slot (plays the emote, or places
 * the spray with the wheel's hard snap); clicking a segment uses it at once (500 ms debounce). Movement keys keep
 * working while it is open, as in Lunar's {@code /emote_wheel} route (allowMovementKeys, no pause); mouse look stops
 * because the cursor is free.
 */
public final class EmoteWheelScreen extends Screen {
  /** True for the spray wheel. */
  private final boolean sprays;

  public EmoteWheelScreen() {
    this(false);
  }

  EmoteWheelScreen(boolean sprays) {
    this.sprays = sprays;
  }

  private Map<Integer, Integer> slots() {
    return sprays ? Locker.sprayWheel() : Locker.wheel();
  }

  /**
   * Uses wheel slot {@code slot} (keyed as {@link Locker#wheel()}): Lunar's {@code emote(slot)} clicks (in a world) and
   * plays the slot's emote with the slot's jam; {@code spray(slot)} places the spray.
   */
  private void use(int slot) {
    if (sprays) {
      Integer id = slots().get(slot);
      if (id != null) SprayPlacer.placeFromWheel(id);
      return;
    }
    if (minecraft.world == null) return;
    LockerUi.click();
    Locker.playSlot(slot);
  }

  private static String name(boolean sprays, Integer id) {
    if (id == null) return null;
    if (sprays) {
      LunarSprays.Definition d = LunarSprays.definition(id);
      return d == null ? null : d.name;
    }
    Locker.Item item = find(id);
    return item == null ? null : item.name;
  }
  /** Lunar's click debounce on {@code emote(slot)}, shared across wheel openings. */
  private static final long CLICK_DEBOUNCE_MS = 500;
  private static long lastClick;
  private int selected, page;
  private double uiScale = 1;

  public void init() {
    // Lunar's wheel is 480 CSS pixels across (outer radius 240) with its centre 60 above the middle, and its CSS
    // pixels follow the GUI scale like the Locker's, so it doesn't grow with the window. A unit is two CSS pixels.
    uiScale = LockerUi.unitScale(width);
  }

  /** Movement keys pass through to the player while the wheel is open (opening a screen released them). */
  public void tick() {
    for (net.minecraft.client.options.KeyBinding key : new net.minecraft.client.options.KeyBinding[] {
        minecraft.options.forwardKey, minecraft.options.backKey, minecraft.options.leftKey, minecraft.options.rightKey,
        minecraft.options.jumpKey, minecraft.options.sneakKey, minecraft.options.sprintKey}) {
      int code = key.getKeyCode();
      boolean down = code < 0 ? Mouse.isButtonDown(code + 100) : code > 0 && Keyboard.isKeyDown(code);
      net.minecraft.client.options.KeyBinding.set(code, down);
    }
  }

  private boolean chosen;
  private long opened = System.nanoTime();

  public boolean shouldPauseGame() {
    return false;
  }

  /** Lunar's wheel container fades in, all of it, over 0.15 s with CSS ease-in. */
  private float fade() {
    return (float) LockerUi.cubicBezier(.42, 0, 1, 1, Math.min(1, (System.nanoTime() - opened) / 150e6));
  }

  public void render(int mx, int my, float partial) {
    shade();
    GL11.glPushMatrix();
    LockerUi.opacity = fade();
    try {
      GL11.glScaled(uiScale, uiScale, 1);
      PixelGrid.draw(() -> drawWheel((int) (mx / uiScale), (int) (my / uiScale), partial));
    } finally {
      LockerUi.opacity = 1;
      GL11.glPopMatrix();
    }
  }

  /**
   * Lunar's backdrop behind the wheel: a radial gradient from black at 0.63 alpha at the bottom middle to clear,
   * 62.22% of the width and height out, fading in with the rest of the wheel. The gradient is linear in the ellipse's radius,
   * which a fan from the centre with clear rim colours reproduces exactly.
   */
  private void shade() {
    double fade = fade();
    double rx = width * .6222, ry = height * .6222;
    // The lighting bit restores the shade model, so GlStateManager's cache stays right.
    GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT | GL11.GL_LIGHTING_BIT);
    try {
      GL11.glDisable(GL11.GL_TEXTURE_2D);
      GL11.glDisable(GL11.GL_ALPHA_TEST);
      GL11.glEnable(GL11.GL_BLEND);
      GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
      GL11.glShadeModel(GL11.GL_SMOOTH);
      GL11.glBegin(GL11.GL_TRIANGLE_FAN);
      GL11.glColor4d(0, 0, 0, .63 * fade);
      GL11.glVertex2d(width / 2d, height);
      GL11.glColor4d(0, 0, 0, 0);
      for (int i = 0; i <= 64; i++) {
        double a = Math.PI + Math.PI * i / 64;
        GL11.glVertex2d(width / 2d + Math.cos(a) * rx, height + Math.sin(a) * ry);
      }
      GL11.glEnd();
    } finally {
      GL11.glPopAttrib();
    }
  }

  private void drawWheel(int mx, int my, float partial) {
    selected = wheel(sprays, slots(), page, pages(), mx, my, width / uiScale, height / uiScale, opened, true);
    if (!(sprays ? LunarConfig.sprayWheelHeld() : LunarConfig.wheelHeld()) && !chosen) {
      chosen = true;
      int slot = page * 8 + selected;
      boolean filled = selected != 0 && slots().containsKey(slot);
      // Closing first: Lunar places a wheel spray only once no screen is open.
      minecraft.openScreen(null);
      if (filled) debounced(slot);
    }
  }

  /**
   * Lunar's {@code emote(slot)} with its shared 500 ms debounce: a click, and on closing (the key released or Esc)
   * the hovered slot through {@code selectEmote}, which goes through the same debounce.
   */
  private void debounced(int slot) {
    long now = System.currentTimeMillis();
    if (now - lastClick < CLICK_DEBOUNCE_MS) return;
    lastClick = now;
    use(slot);
  }

  private static final long DEMO_OPENED = System.nanoTime();

  /**
   * The demo wheel's fourth slot item (Lunar gives it the {@code emoteTour3} / {@code sprayTour3} class, the tour's
   * target): {x, y, w, h} in the wheel's units for a {@code unitsW} x {@code unitsH} window.
   */
  static double[] demoTarget(double unitsW, double unitsH) {
    int cx = (int) (unitsW / 2), cy = (int) (unitsH / 2) - 30;
    double angle = 3 * Math.PI / 4 - Math.PI / 2;
    int px = (int) (cx + Math.cos(angle) * 82.5), py = (int) (cy + Math.sin(angle) * 82.5);
    return new double[] {px - 22.8, py + 21 - 45.6, 45.6, 45.6};
  }

  /**
   * The demo wheel in Lunar's "Use an Emote" / "Use a Spray" tour steps ({@code extraContent}): the same component
   * with four emotes (ids 10 to 13, no names) or four rocket sprays (34), over the whole window and not interactive.
   * Drawn in the wheel's units in the current matrix.
   */
  static void drawDemo(boolean sprays, double unitsW, double unitsH) {
    Map<Integer, Integer> slots = new HashMap<>();
    for (int slot = 1; slot <= 4; slot++) slots.put(slot, sprays ? 34 : 9 + slot);
    wheel(sprays, slots, 0, 1, Integer.MIN_VALUE / 2, Integer.MIN_VALUE / 2, unitsW, unitsH, DEMO_OPENED, false);
  }

  /**
   * Draws Lunar's wheel component in its units ({@code unitsW} x {@code unitsH} the window) and returns the hovered
   * slot (0 for none). {@code named} is false for the tour's demo, whose items have no names and no jams.
   */
  /** Each slot's hover highlight, 0 to 1: Lunar's segment-hover fades over 0.2 s (CSS ease) both ways. */
  private static final double[] hoverLevels = new double[9];
  private static long hoverFrame;

  private static int wheel(boolean sprays, Map<Integer, Integer> slots, int page, int pages, int mx, int my, double unitsW, double unitsH,
      long opened, boolean named) {
    int cx = (int) (unitsW / 2), cy = (int) (unitsH / 2) - 30, radius = 120;
    int selected = LockerUi.wheelSlot(mx - cx, my - cy, radius * 97d / 240, radius);
    long now = System.nanoTime();
    double step = named ? Math.min(1, (now - hoverFrame) / 200e6) : 0;
    if (named) hoverFrame = now;
    // Lunar's complete ring stays visible even for pages with empty slots.
    ring(cx, cy, 48.5, radius, 0, Math.PI * 2, 0xed13141a, 0xed13141a);
    LockerUi.rounded(cx - 48.5, cy - 48.5, 97, 97, 48.5, 0x3313141a);
    for (int slot = 1; slot <= 8; slot++) {
      Integer slotId = slots.get(page * 8 + slot);
      if (slotId == null) continue;
      boolean hover = selected == slot;
      double angle = (slot - 1) * Math.PI / 4 - Math.PI / 2;
      if (named) hoverLevels[slot] = Math.max(0, Math.min(1, hoverLevels[slot] + (hover ? step : -step)));
      double level = named ? LockerUi.cubicBezier(.25, .1, .25, 1, hoverLevels[slot]) : hover ? 1 : 0;
      if (level > 0) {
        float base = LockerUi.opacity;
        LockerUi.opacity = (float) (base * level);
        try {
          segmentHover(cx, cy, angle);
        } finally {
          LockerUi.opacity = base;
        }
      }
      int px = (int) (cx + Math.cos(angle) * 82.5), py = (int) (cy + Math.sin(angle) * 82.5);
      LockerUi.centeredBold(
          String.valueOf(slot),
          cx + Math.cos(angle) * 105 + Math.sin(angle) * 30,
          cy + Math.sin(angle) * 105 - Math.cos(angle) * 30 - 5,
          10,
          0x26ffffff);
      // Lunar's note marks a slot with a jam: a 16 px #797B87 note 125 px in from the ring's edge, 28 px round from
      // the number's side.
      if (named && !sprays && Locker.wheelJam(page * 8 + slot) != 0)
        LockerUi.icon("music", cx + Math.cos(angle) * 57.5 + Math.sin(angle) * 14 - 4, cy + Math.sin(angle) * 57.5 - Math.cos(angle) * 14 - 4, 8, 0xff797b87);
      if (sprays) {
        // The spray image at 70% of its 90 px box, at 80% brightness until hovered (then a soft white glow).
        net.minecraft.resource.Identifier art = LunarSprays.texture(slotId);
        if (art != null) {
          if (hover) LockerUi.rounded(px - 19.75, py - 19.75, 39.5, 39.5, 8, 0x14ffffff);
          LockerUi.texture(art, px - 15.75, py - 15.75, 31.5, 31.5, 0, 1, hover ? 0xffffffff : 0xffcccccc);
        }
        continue;
      }
      Locker.Item item = find(slotId);
      if (item != null) {
        // Feet at (px, py + 21), 24 units per block, facing the viewer.
        // Lunar's unhovered models are at CSS opacity 0.5 (seen: they fade as one picture), with the wheel's fade.
        float elapsed = (System.nanoTime() - opened) / 50000000f;
        Translucent.draw(() -> LockerPreview.draw(item, new LockerPreview.View(ModelDisplay.FRONT, px - 22.5, py - 22.5, 45, 45, 1), elapsed),
            (hover ? 1 : .5f) * LockerUi.opacity, px - 45, py - 45, 90, 90);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
      }
    }
    LockerUi.icon("logo", cx - 19.5, cy - 19.5, 39, LockerUi.TEXT);
    // Lunar's page pill: 8 x 12 px padding, 21 x 20 arrows at 0.3 opacity (1 while hovered and usable), a 65 px label.
    double barY = cy - radius - 43;
    LockerUi.rounded(cx - 38.75, barY, 77.5, 18, 4, 0xed13141a);
    boolean overLeft = page > 0 && LockerUi.hit(mx, my, (int) (cx - 32.75), (int) barY + 4, 11, 10);
    boolean overRight = page + 1 < pages && LockerUi.hit(mx, my, (int) (cx + 22.25), (int) barY + 4, 11, 10);
    LockerUi.icon("left", cx - 32.75, barY + 4, 10, overLeft ? 0xff797b87 : 0x4d797b87);
    LockerUi.centeredBold("Page " + (page + 1), cx, barY + 5, 8, LockerUi.MUTED);
    LockerUi.icon("right", cx + 22.25, barY + 4, 10, overRight ? 0xff797b87 : 0x4d797b87);
    String active = named ? name(sprays, slots.get(page * 8 + selected)) : null;
    if (selected > 0 && active != null) {
      net.minecraft.resource.Identifier sprayArt = sprays ? LunarSprays.texture(slots.get(page * 8 + selected)) : null;
      if (sprayArt != null) {
        // Lunar's spray title: the spray's 32 px image, 8 px, then the name.
        double tw = LockerUi.width(active, 16, true), left = cx - (16 + 4 + tw) / 2;
        LockerUi.texture(sprayArt, left, cy + radius + 27.5 + 1, 16, 16, 0, 1);
        LockerUi.text(active, left + 20, cy + radius + 27.5, 16, LockerUi.TEXT, true);
      } else LockerUi.centeredBold(active, cx, cy + radius + 27.5, 16, LockerUi.TEXT);
      // Lunar's C1: under the title, the slot's jam as a 24 px cover and its name at 16 px bold.
      LunarJams.Jam jam = sprays ? null : LunarJams.metadata(Locker.wheelJam(page * 8 + selected));
      if (jam != null) {
        double w = 12 + 4 + LockerUi.width(jam.name, 8, true), jx = cx - w / 2, jy = cy + radius + 46;
        net.minecraft.resource.Identifier cover = LunarJams.thumbnail(jam.id);
        if (cover != null) LockerUi.texture(cover, jx, jy, 12, 12, 0, 1);
        LockerUi.text(jam.name, jx + 16, jy + 6 - 8 * .5, 8, LockerUi.MUTED, true);
      }
    }
    // Lunar's controls (d1): 35 x 36 settings, 199 x 36 Equip and 35 x 36 mute, 12 px apart, each with a hover fill.
    int controlsY = cy + radius + 85;
    boolean overSettings = named && LockerUi.hit(mx, my, (int) (cx - 73.25), controlsY, 18, 18);
    LockerUi.rounded(cx - 73.25, controlsY, 17.5, 18, 4, overSettings ? 0x26d4dcfe : 0x1cccd6ff);
    LockerUi.icon("settings", cx - 68.5, controlsY + 5, 8, LockerUi.MUTED);
    boolean overEquip = named && LockerUi.hit(mx, my, (int) (cx - 49.75), controlsY, 100, 18);
    LockerUi.rounded(cx - 49.75, controlsY, 99.5, 18, 4, overEquip ? 0x5200b1fd : 0x3d00abfc);
    String equip = sprays ? "Equip Sprays" : "Equip Emotes";
    double equipW = 8.5 + 4 + LockerUi.width(equip, 8), ex = cx - equipW / 2;
    LockerUi.icon("wheel-equip", ex, controlsY + 5, 8, 0xff27cbff);
    LockerUi.text(equip, ex + 12.5, controlsY + 5, 8, 0xff27cbff);
    if (!sprays) {
      boolean muted = !LunarConfig.playJams, overMute = named && LockerUi.hit(mx, my, (int) (cx + 55.75), controlsY, 18, 18);
      LockerUi.rounded(cx + 55.75, controlsY, 17.5, 18, 4,
          muted ? overMute ? 0x5cff0000 : 0x4afe0000 : overMute ? 0x26d4dcfe : 0x1cccd6ff);
      LockerUi.icon(muted ? "muted" : "speaker", cx + 60.5, controlsY + 5, 8, muted ? 0xffff8f88 : LockerUi.MUTED);
      // Lunar's tooltip above the button.
      if (overMute) {
        String tip = muted ? "Unmute Jams" : "Mute Jams";
        double tw = LockerUi.width(tip, 7) + 12;
        LockerUi.rounded(cx + 64.5 - tw / 2, controlsY - 19, tw, 15, 4, 0xff0c0d12);  // Lunar's tooltip: mightnight-1
        LockerUi.centered(tip, cx + 64.5, controlsY - 15, 7, LockerUi.MUTED);
      }
    }
    return selected;
  }

  /**
   * Lunar's segment-hover group: a white gradient shape (0 at the rim to 0.15 inside), a 3 px white curve at radius
   * 91.5-99 and an 11 x 7 {@code #EDEEF3} pointer at 103, all in the 480 px SVG's units rotated to the slot.
   */
  private static void segmentHover(double cx, double cy, double angle) {
    double c = Math.cos(angle), s = Math.sin(angle), turn = angle + Math.PI / 2, tc = Math.cos(turn), ts = Math.sin(turn);
    // Local (x, y) about (ox, oy), placed at radius r: x runs along the rim, y inwards. Units are CSS px; /2 for ours.
    java.util.function.BiFunction<double[], double[], double[]> place = (local, frame) -> {
      double lx = local[0] - frame[0], ly = local[1] - frame[1], r = frame[2];
      double px = tc * lx - ts * ly + c * r, py = ts * lx + tc * ly + s * r;
      return new double[] {cx + px / 2, cy + py / 2};
    };
    double[] shape = {51.5, 148, .5, 15, 46, 2.5, 84.65, .94, 106.27, 1.91, 137.5, 6, 173, 17, 122, 148, 99.82, 141.15,
        76.12, 140.92, 53.8, 147.34};
    double[] frame = {87, 72.5, 168};
    GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_LIGHTING_BIT);
    try {
      GL11.glDisable(GL11.GL_TEXTURE_2D);
      GL11.glDisable(GL11.GL_CULL_FACE);
      // The gradient is fainter than the GUI's 0.1 alpha cut-off for most of its length.
      GL11.glDisable(GL11.GL_ALPHA_TEST);
      GL11.glEnable(GL11.GL_BLEND);
      GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
      GL11.glShadeModel(GL11.GL_SMOOTH);
      GL11.glBegin(GL11.GL_TRIANGLE_FAN);
      double[] centre = place.apply(new double[] {87, 80}, frame);
      LockerUi.color(Math.round(255 * .15f * 80 / 146) << 24 | 0xffffff);
      GL11.glVertex2d(centre[0], centre[1]);
      for (int i = 0; i <= shape.length / 2; i++) {
        int k = i % (shape.length / 2);
        double y = shape[2 * k + 1];
        double[] p = place.apply(new double[] {shape[2 * k], y}, frame);
        LockerUi.color((int) Math.round(255 * .15 * Math.min(1, y / 146)) << 24 | 0xffffff);
        GL11.glVertex2d(p[0], p[1]);
      }
      GL11.glEnd();
      // The curve: M0 5 Q35 -10 70 5, stroke 3 with round ends.
      double[] line = {35, 3.5, 93};
      double[] previous = null;
      for (int i = 0; i <= 16; i++) {
        double t = i / 16d, x = 70 * t, y = 5 * (1 - t) * (1 - t) - 20 * (1 - t) * t + 5 * t * t;
        double[] p = place.apply(new double[] {x, y}, line);
        if (previous != null) LockerUi.segment(previous[0], previous[1], p[0], p[1], 1.5, 0xffffffff);
        previous = p;
      }
      // The pointer, its tip outwards.
      double[] arrow = {5.5, 3.5, 103};
      double[] tip = place.apply(new double[] {5.5, 0}, arrow), right = place.apply(new double[] {11, 7}, arrow),
          left = place.apply(new double[] {0, 7}, arrow);
      LockerUi.polygon(tip[0], tip[1], right[0], right[1], left[0], left[1], left[0], left[1], 0xffedeef3);
    } finally {
      GL11.glPopAttrib();
    }
  }

  private static void ring(
      double cx,
      double cy,
      double inner,
      double outer,
      double start,
      double end,
      int innerColor,
      int outerColor) {
    GL11.glPushAttrib(GL11.GL_ENABLE_BIT);
    GL11.glDisable(GL11.GL_TEXTURE_2D);
    GL11.glEnable(GL11.GL_BLEND);
    GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
    GL11.glShadeModel(GL11.GL_SMOOTH);
    // The strip winds clockwise on screen; with face culling on (OneClient's GUI state) it would vanish.
    GL11.glDisable(GL11.GL_CULL_FACE);
    GL11.glBegin(GL11.GL_QUAD_STRIP);
    int steps = Math.max(16, (int) ((end - start) * 40));
    for (int i = 0; i <= steps; i++) {
      double angle = start + (end - start) * i / steps;
      LockerUi.color(innerColor);
      GL11.glVertex2d(cx + Math.cos(angle) * inner, cy + Math.sin(angle) * inner);
      LockerUi.color(outerColor);
      GL11.glVertex2d(cx + Math.cos(angle) * outer, cy + Math.sin(angle) * outer);
    }
    GL11.glEnd();
    GL11.glShadeModel(GL11.GL_FLAT);
    GL11.glPopAttrib();  // texture, blend and cull back as the state cache expects
  }

  static Locker.Item find(Integer id) {
    if (id == null) return null;
    for (Locker.Item item : Locker.items("emote")) if (item.id == id) return item;
    return null;
  }

  /** Esc closes the wheel; Lunar's unmount then plays the hovered slot (selectEmote), through the debounce. */
  protected void keyPressed(char c, int key) {
    if (key == Keyboard.KEY_ESCAPE) {
      chosen = true;
      int slot = page * 8 + selected;
      boolean filled = selected != 0 && slots().containsKey(slot);
      minecraft.openScreen(null);
      if (filled) debounced(slot);
    }
  }

  protected void mouseClicked(int x, int y, int button) {
    x = (int) (x / uiScale);
    y = (int) (y / uiScale);
    int cx = (int) (width / uiScale / 2),
        cy = (int) (height / uiScale / 2) - 30,
        radius = 120,
        controlsY = cy + radius + 85;
    // Lunar's controls and page arrows take onMouseDown, so any button works; each control clicks (settings and
    // mute through playClickSound, Equip through showEmoteLocker), the arrows don't.
    if (LockerUi.hit(x, y, (int) (cx - 73.25), controlsY, 18, 18)) {
      chosen = true;
      LockerUi.click();
      minecraft.openScreen(new LockerScreen(true));
      return;
    }
    if (LockerUi.hit(x, y, (int) (cx - 49.75), controlsY, 100, 18)) {
      chosen = true;
      LockerUi.click();
      // Lunar's showEmoteLocker opens the Locker on Emotes; the spray wheel's on Sprays.
      minecraft.openScreen(sprays ? LockerScreen.sprays() : LockerScreen.emotes());
      return;
    }
    if (!sprays && LockerUi.hit(x, y, (int) (cx + 55.75), controlsY, 18, 18)) {
      LunarConfig.playJams = !LunarConfig.playJams;
      LunarConfig.INSTANCE.save();
      LockerUi.click();
      return;
    }
    if (LockerUi.hit(x, y, (int) (cx - 32.75), cy - radius - 39, 11, 10)) {
      page = Math.max(0, page - 1);
      return;
    }
    if (LockerUi.hit(x, y, (int) (cx + 22.25), cy - radius - 39, 11, 10)) {
      page = Math.min(pages() - 1, page + 1);
      return;
    }
    // Lunar's wheel has no right-click; a left click on a slot plays it at once.
    if (button == 0 && selected > 0) {
      int slot = page * 8 + selected;
      long now = System.currentTimeMillis();
      if (slots().containsKey(slot) && now - lastClick >= CLICK_DEBOUNCE_MS) {
        lastClick = now;
        chosen = true;
        minecraft.openScreen(null);
        use(slot);
      }
    }
  }

  /** The last page turn by the scroll wheel: Lunar ignores a turn in the same direction within 200 ms. */
  private long lastScroll;
  private int lastScrollDirection;

  /** Wheel events to whole CSS pixels, as Lunar's browser sends them: the page only sees events worth a pixel. */
  private final Wheel wheel = new Wheel();

  /** Scrolling over the wheel's column (page bar to controls, the wheel's width) turns the page. */
  public void handleMouse() {
    super.handleMouse();
    double notches = Wheel.notches();
    if (notches == 0) return;
    int delta = wheel.pixels(notches);
    if (delta == 0) return;
    double unit = uiScale * minecraft.width / width;
    double x = Mouse.getEventX() / unit, y = (minecraft.height - Mouse.getEventY() - 1) / unit;
    int cx = (int) (width / uiScale / 2), cy = (int) (height / uiScale / 2) - 30;
    if (x < cx - 120 || x >= cx + 120 || y < cy - 163 || y >= cy + 223) return;
    int direction = delta > 0 ? 1 : -1;
    long now = System.currentTimeMillis();
    if (direction == lastScrollDirection && now - lastScroll < 200) return;
    lastScroll = now;
    lastScrollDirection = direction;
    page = Math.max(0, Math.min(pages() - 1, page + direction));
  }

  private int pages() {
    int highest = 1;
    for (int slot : slots().keySet()) highest = Math.max(highest, slot);
    return (highest + 7) / 8;
  }

  public void removed() {
    Locker.releasePreviews();
  }
}
