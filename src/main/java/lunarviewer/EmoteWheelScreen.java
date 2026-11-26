package lunarviewer;

import java.util.*;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

/** Eight directional slots per page; releasing the bound key plays the selected owned emote. */
public final class EmoteWheelScreen extends GuiScreen {
  private int selected, page;
  private double uiScale = 1;

  public void initGui() {
    uiScale = LockerUi.screenScale(width, height);
  }

  private boolean cancelled, chosen;
  private long opened = System.nanoTime();

  public boolean doesGuiPauseGame() {
    return false;
  }

  public void drawScreen(int mx, int my, float partial) {
    GL11.glPushMatrix();
    try {
      GL11.glScaled(uiScale, uiScale, 1);
      drawWheel((int) (mx / uiScale), (int) (my / uiScale), partial);
    } finally {
      GL11.glPopMatrix();
    }
  }

  private void drawWheel(int mx, int my, float partial) {
    int cx = (int) (width / uiScale / 2), cy = (int) (height / uiScale / 2) - 26, radius = 120;
    selected = LockerUi.wheelSlot(mx - cx, my - cy, radius * 97d / 240, radius);
    Map<Integer, Integer> slots = Locker.wheel();
    // Lunar's complete ring stays visible even for pages with empty slots.
    ring(cx, cy, 48.5, radius, 0, Math.PI * 2, 0xed13141a, 0xed13141a);
    LockerUi.rounded(cx - 48.5, cy - 48.5, 97, 97, 48.5, 0x3313141a);
    for (int slot = 1; slot <= 8; slot++) {
      Integer slotId = slots.get(page * 8 + slot);
      if (slotId == null) continue;
      boolean hover = selected == slot;
      double angle = (slot - 1) * Math.PI / 4 - Math.PI / 2;
      double start = angle - Math.PI / 8, end = angle + Math.PI / 8;
      if (hover) ring(cx, cy, 48.5, radius, start, end, 0x26ffffff, 0x00ffffff);
      int px = (int) (cx + Math.cos(angle) * 82.5), py = (int) (cy + Math.sin(angle) * 82.5);
      LockerUi.centeredBold(
          String.valueOf(slot),
          cx + Math.cos(angle) * 105 + Math.sin(angle) * 30,
          cy + Math.sin(angle) * 105 - Math.cos(angle) * 30 - 5,
          10,
          0x26ffffff);
      Locker.Item item = find(slotId);
      if (item != null) {
        LockerPreview.draw(item, px, py + 21, 24, (System.nanoTime() - opened) / 50000000f);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
      }
    }
    LockerUi.icon("logo", cx - 19.5, cy - 19.5, 39, LockerUi.TEXT);
    LockerUi.rounded(cx - 33, cy - radius - 43, 66, 18, 4, 0xed13141a);
    LockerUi.icon("left", cx - 29, cy - radius - 38, 9, page > 0 ? LockerUi.MUTED : 0x40b1b3c0);
    LockerUi.centeredBold("Page " + (page + 1), cx, cy - radius - 38, 8, LockerUi.MUTED);
    LockerUi.icon(
        "right", cx + 20, cy - radius - 38, 9, page + 1 < pages() ? LockerUi.MUTED : 0x40b1b3c0);
    Locker.Item active = find(slots.get(page * 8 + selected));
    if (selected > 0 && active != null)
      LockerUi.centeredBold(active.name, cx, cy + radius + 25, 16, LockerUi.TEXT);
    int controlsY = cy + radius + 85;
    LockerUi.rounded(cx - 73, controlsY, 18, 18, 4, 0x1cccd6ff);
    LockerUi.icon("settings", cx - 68, controlsY + 5, 8, LockerUi.MUTED);
    LockerUi.rounded(cx - 49, controlsY, 99, 18, 4, 0x3d00abfc);
    LockerUi.centeredBold("Equip Emotes", cx, controlsY + 5, 8, 0xff27cbff);
    LockerUi.rounded(cx + 56, controlsY, 18, 18, 4, LunarConfig.playJams ? 0x1cccd6ff : 0x30ff5040);
    LockerUi.icon(
        LunarConfig.playJams ? "speaker" : "muted",
        cx + 61,
        controlsY + 5,
        8,
        LunarConfig.playJams ? LockerUi.MUTED : 0xffff8f88);
    if (!LunarConfig.wheelHeld() && !chosen) {
      chosen = true;
      if (!cancelled && selected != 0) {
        Integer id = slots.get(page * 8 + selected);
        if (id != null) Locker.playEmote(id);
      }
      mc.displayGuiScreen(null);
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
    GL11.glDisable(GL11.GL_TEXTURE_2D);
    GL11.glEnable(GL11.GL_BLEND);
    GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
    GL11.glShadeModel(GL11.GL_SMOOTH);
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
    GL11.glEnable(GL11.GL_TEXTURE_2D);
  }

  static Locker.Item find(Integer id) {
    if (id == null) return null;
    for (Locker.Item item : Locker.items("emote", "")) if (item.id == id) return item;
    return null;
  }

  protected void keyTyped(char c, int key) {
    if (key == Keyboard.KEY_ESCAPE) {
      cancelled = true;
      mc.displayGuiScreen(null);
    }
  }

  protected void mouseClicked(int x, int y, int button) {
    x = (int) (x / uiScale);
    y = (int) (y / uiScale);
    int cx = (int) (width / uiScale / 2),
        cy = (int) (height / uiScale / 2) - 26,
        radius = 120,
        controlsY = cy + radius + 85;
    if (button == 0) {
      if (LockerUi.hit(x, y, cx - 73, controlsY, 18, 18)) {
        chosen = true;
        mc.displayGuiScreen(new LockerScreen(true));
        return;
      }
      if (LockerUi.hit(x, y, cx - 49, controlsY, 99, 18)) {
        chosen = true;
        mc.displayGuiScreen(new LockerScreen());
        Locker.refresh();
        return;
      }
      if (LockerUi.hit(x, y, cx + 56, controlsY, 18, 18)) {
        LunarConfig.playJams = !LunarConfig.playJams;
        LunarConfig.INSTANCE.save();
        return;
      }
      if (LockerUi.hit(x, y, cx - 33, cy - radius - 43, 17, 18)) {
        page = Math.max(0, page - 1);
        return;
      }
      if (LockerUi.hit(x, y, cx + 16, cy - radius - 43, 17, 18)) {
        page = Math.min(pages() - 1, page + 1);
        return;
      }
    }
    if (button == 1) {
      cancelled = true;
      mc.displayGuiScreen(null);
    } else if (button == 0 && selected > 0) {
      Integer id = Locker.wheel().get(page * 8 + selected);
      if (id != null) {
        chosen = true;
        Locker.playEmote(id);
        mc.displayGuiScreen(null);
      }
    }
  }

  public void handleMouseInput() {
    super.handleMouseInput();
    int delta = Mouse.getEventDWheel();
    if (delta != 0) page = Math.max(0, Math.min(pages() - 1, page + (delta < 0 ? 1 : -1)));
  }

  private int pages() {
    int highest = 1;
    for (int slot : Locker.wheel().keySet()) highest = Math.max(highest, slot);
    return (highest + 7) / 8;
  }

  public void onGuiClosed() {
    Locker.releasePreviews();
  }
}
