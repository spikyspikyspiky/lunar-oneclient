package lunarviewer;

import java.util.*;
import org.lwjgl.opengl.GL11;

/** Saved skins are previewed locally; only the separate Apply button changes the account skin. */
final class SkinPanel {
  private String selected = "";
  private net.minecraft.client.gui.GuiTextField rename;
  private int scroll, gx, gy, gw, gh, rx, rw;
  private final List<SkinTile> tiles = new ArrayList<>();

  private static final class SkinTile {
    final LunarSkins.Skin skin;
    final int x, y, w, h;

    SkinTile(LunarSkins.Skin skin, int x, int y, int w, int h) {
      this.skin = skin;
      this.x = x;
      this.y = y;
      this.w = w;
      this.h = h;
    }
  }

  void draw(
      int mx,
      int my,
      int x,
      int y,
      int width,
      int height,
      int rightX,
      int rightWidth,
      String query) {
    gx = x;
    gy = y;
    gw = width;
    gh = height;
    rx = rightX;
    rw = rightWidth;
    tiles.clear();
    List<LunarSkins.Skin> skins = LunarSkins.list();
    LunarSkins.Skin chosen = null;
    for (LunarSkins.Skin skin : skins) if (skin.hash.equals(selected)) chosen = skin;
    if (!query.trim().isEmpty())
      skins.removeIf(
          skin ->
              !skin.name.toLowerCase(Locale.ROOT).contains(query.trim().toLowerCase(Locale.ROOT)));
    int cw = (gw - 12) / 3, ch = 110, rows = Math.max(1, gh / (ch + 6));
    scroll = Math.max(0, Math.min(scroll, Math.max(0, (skins.size() + 2) / 3 - rows)));

    for (int i = scroll * 3; i < Math.min(skins.size(), (scroll + rows) * 3); i++) {
      LunarSkins.Skin skin = skins.get(i);
      int xx = gx + (i % 3) * (cw + 6), yy = gy + (i / 3 - scroll) * (ch + 6);
      boolean active = skin.hash.equals(selected);
      LockerUi.rounded(
          xx,
          yy,
          cw,
          ch,
          4,
          active
              ? 0xff3b354f
              : LockerUi.hit(mx, my, xx, yy, cw, ch) ? LockerUi.HOVER : LockerUi.CARD);
      LockerPreview.drawSkin(LunarSkins.texture(skin), skin.slim, xx + cw / 2, yy + ch - 21, 34);
      GL11.glDisable(GL11.GL_DEPTH_TEST);
      LockerUi.centered(
          LockerUi.trim(skin.name, cw - 10, 8), xx + cw / 2d, yy + ch - 14, 8, LockerUi.TEXT);
      if (skin.favorite) LockerUi.text("*", xx + 5, yy + 5, 13, LockerUi.ACCENT);
      tiles.add(new SkinTile(skin, xx, yy, cw, ch));
    }
    LockerUi.text("Selected Skin", rx, gy - 27, 11, LockerUi.TEXT);
    if (chosen != null) {
      LockerPreview.drawSkin(
          LunarSkins.texture(chosen), chosen.slim, rx + rw / 2, gy + gh - 107, 62);
      GL11.glDisable(GL11.GL_DEPTH_TEST);
      LockerUi.centered(
          LockerUi.trim(chosen.name, rw, 10), rx + rw / 2d, gy + gh - 99, 10, LockerUi.TEXT);
      LockerUi.button(
          selected.equals(LunarSkins.applied()) ? "Applied" : "Apply",
          rx,
          gy + gh - 43,
          rw,
          20,
          true,
          mx,
          my);
      if (rename != null) {
        LockerUi.rounded(rx, gy + gh - 87, rw, 18, 3, LockerUi.CARD);
        LockerUi.text(
            LockerUi.trim(rename.getText(), rw - 8, 9), rx + 4, gy + gh - 82, 9, LockerUi.TEXT);
      } else LockerUi.button("Rename", rx, gy + gh - 87, rw, 18, false, mx, my);
      LockerUi.button(
          chosen.slim ? "Model: Slim" : "Model: Classic", rx, gy + gh - 65, rw, 18, false, mx, my);
      LockerUi.button(
          chosen.favorite ? "Unfavorite" : "Favorite",
          rx,
          gy + gh - 19,
          (rw - 5) / 2,
          20,
          false,
          mx,
          my);
      LockerUi.button("Remove", rx + (rw + 5) / 2, gy + gh - 19, (rw - 5) / 2, 20, false, mx, my);
    } else LockerUi.text("Select a skin to preview", rx, gy + 30, 9, LockerUi.MUTED);
    if (skins.isEmpty())
      LockerUi.text("Add a skin by username or texture URL above.", gx, gy + 25, 9, LockerUi.MUTED);
    LockerUi.text(LockerUi.trim(LunarSkins.status(), gw, 8), gx, gy + gh - 9, 8, LockerUi.MUTED);
  }

  boolean click(int x, int y) {
    for (SkinTile tile : tiles)
      if (LockerUi.hit(x, y, tile.x, tile.y, tile.w, tile.h)) {
        selected = tile.skin.hash;
        rename = null;
        return true;
      }
    if (selected.isEmpty()) return false;
    if (LockerUi.hit(x, y, rx, gy + gh - 87, rw, 18)) {
      if (rename == null) {
        rename =
            new net.minecraft.client.gui.GuiTextField(
                7,
                net.minecraft.client.Minecraft.getMinecraft().fontRendererObj,
                rx,
                gy + gh - 87,
                rw,
                18);
        for (LunarSkins.Skin skin : LunarSkins.list())
          if (skin.hash.equals(selected)) rename.setText(skin.name);
        rename.setMaxStringLength(64);
        rename.setFocused(true);
      }
      return true;
    }
    if (LockerUi.hit(x, y, rx, gy + gh - 65, rw, 18)) {
      for (LunarSkins.Skin skin : LunarSkins.list())
        if (skin.hash.equals(selected)) LunarSkins.setSlim(selected, !skin.slim);
      return true;
    }
    if (LockerUi.hit(x, y, rx, gy + gh - 43, rw, 22)) {
      LunarSkins.apply(selected);
      return true;
    }
    if (LockerUi.hit(x, y, rx, gy + gh - 19, (rw - 5) / 2, 20)) {
      LunarSkins.favorite(selected);
      return true;
    }
    if (LockerUi.hit(x, y, rx + (rw + 5) / 2, gy + gh - 19, (rw - 5) / 2, 20)) {
      LunarSkins.remove(selected);
      selected = "";
      return true;
    }
    return false;
  }

  boolean keyTyped(char character, int key) {
    if (rename == null) return false;
    if (key == org.lwjgl.input.Keyboard.KEY_ESCAPE) {
      rename = null;
      return true;
    }
    if (key == org.lwjgl.input.Keyboard.KEY_RETURN) {
      LunarSkins.rename(selected, rename.getText());
      rename = null;
      return true;
    }
    rename.textboxKeyTyped(character, key);
    return true;
  }

  void scroll(int delta) {
    scroll = Math.max(0, scroll + (delta < 0 ? 1 : -1));
  }
}
