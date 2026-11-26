package lunarviewer;

import com.google.gson.*;
import java.io.IOException;
import java.util.*;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;

/** Edits the native equipment protobuf while preserving every untouched outfit/item field. */
final class CosmeticSettingsScreen extends GuiScreen {
  private final GuiScreen parent;
  private final int id;
  private Proto original;
  private final List<Option> options = new ArrayList<>();
  private int x, y, w, h, scroll;

  private static final class Option {
    final String label, key;
    final int field;
    final List<Object> choices;
    final double min, max, step;
    Object value;

    Option(
        String label,
        String key,
        int field,
        Object value,
        double min,
        double max,
        double step,
        List<Object> choices) {
      this.label = label;
      this.key = key;
      this.field = field;
      this.value = value;
      this.min = min;
      this.max = max;
      this.step = step;
      this.choices = choices;
    }

    void change(int direction) {
      if (value instanceof Boolean) value = !(Boolean) value;
      else if (!choices.isEmpty()) {
        int i = choices.indexOf(value);
        value = choices.get(Math.floorMod(i + direction, choices.size()));
      } else if (value instanceof Number) {
        double next = ((Number) value).doubleValue() + direction * step;
        value = Math.max(min, Math.min(max, Math.round(next * 100d) / 100d));
      }
    }
  }

  CosmeticSettingsScreen(GuiScreen parent, int id) {
    this.parent = parent;
    this.id = id;
  }

  public boolean doesGuiPauseGame() {
    return false;
  }

  public void initGui() {
    w = Math.min(390, width - 20);
    h = Math.min(320, height - 20);
    x = (width - w) / 2;
    y = (height - h) / 2;
    if (original != null) return;
    original = Locker.cosmeticEquipment(id);
    if (original == null) return;
    String[] labels = {
      "Cloth cloak",
      "Over skin layer",
      "Over helmet",
      "Over chestplate",
      "Over leggings",
      "Over boots",
      "Height offset",
      "Flip arm / pet side"
    };
    for (int field = 3; field <= 10; field++) {
      if (field == 9)
        options.add(
            new Option(
                labels[field - 3],
                null,
                field,
                (double) Float.intBitsToFloat((int) original.num(field)),
                -1,
                1,
                .01,
                Collections.emptyList()));
      else
        options.add(
            new Option(
                labels[field - 3],
                null,
                field,
                original.num(field) != 0,
                0,
                1,
                1,
                Collections.emptyList()));
    }
    AnimatedCosmetic cosmetic = Assets.animated.get(id);
    if (cosmetic == null || !cosmetic.definition.has("cosmetic_options")) return;
    try {
      Map<String, Object> metadata = original.msg(2).struct();
      for (JsonElement e : cosmetic.definition.getAsJsonArray("cosmetic_options")) {
        JsonObject json = e.getAsJsonObject();
        String key = json.get("id").getAsString(), type = json.get("type").getAsString();
        Object value = metadata.get(key);
        if (value == null && json.has("default")) value = primitive(json.get("default"));
        if (value == null) continue;
        List<Object> choices = new ArrayList<>();
        if (json.has("values"))
          for (JsonElement choice : json.getAsJsonArray("values")) choices.add(primitive(choice));
        options.add(
            new Option(
                key,
                key,
                0,
                value,
                json.has("min") ? json.get("min").getAsDouble() : 0,
                json.has("max") ? json.get("max").getAsDouble() : 1,
                type.equals("int") ? 1 : .1,
                choices));
      }
    } catch (IOException ignored) {
    }
  }

  private static Object primitive(JsonElement e) {
    JsonPrimitive p = e.getAsJsonPrimitive();
    return p.isBoolean() ? p.getAsBoolean() : p.isNumber() ? p.getAsDouble() : p.getAsString();
  }

  public void drawScreen(int mx, int my, float partial) {
    LockerUi.rect(0, 0, width, height, 0x99000000);
    LockerUi.rounded(x, y, w, h, 6, LockerUi.BG);
    Assets.Entry item = Assets.catalog.get(id);
    LockerUi.text(
        LockerUi.trim(item == null ? "Cosmetic settings" : item.name, w - 28, 13),
        x + 14,
        y + 14,
        13,
        LockerUi.TEXT);
    if (original == null) {
      LockerUi.text(
          "Equip this cosmetic before changing its settings.", x + 14, y + 53, 10, LockerUi.MUTED);
    } else {
      int visible = Math.max(1, (h - 88) / 25);
      scroll = Math.max(0, Math.min(scroll, Math.max(0, options.size() - visible)));
      for (int i = scroll; i < Math.min(options.size(), scroll + visible); i++) {
        Option option = options.get(i);
        int yy = y + 43 + (i - scroll) * 25;
        LockerUi.text(option.label, x + 14, yy + 5, 10, LockerUi.TEXT);
        LockerUi.button("<", x + w - 124, yy, 18, 20, false, mx, my);
        LockerUi.centered(String.valueOf(option.value), x + w - 66, yy + 5, 9, LockerUi.MUTED);
        LockerUi.button(">", x + w - 27, yy, 18, 20, false, mx, my);
      }
    }
    LockerUi.button("Cancel", x + 14, y + h - 31, 65, 20, false, mx, my);
    LockerUi.button("Save", x + w - 79, y + h - 31, 65, 20, true, mx, my);
  }

  protected void mouseClicked(int mx, int my, int button) {
    if (button != 0) return;
    if (LockerUi.hit(mx, my, x + 14, y + h - 31, 65, 20)) {
      mc.displayGuiScreen(parent);
      return;
    }
    if (LockerUi.hit(mx, my, x + w - 79, y + h - 31, 65, 20)) {
      try {
        save();
      } catch (IOException invalid) {
        mc.displayGuiScreen(parent);
      }
      return;
    }
    int visible = Math.max(1, (h - 88) / 25);
    for (int i = scroll; i < Math.min(options.size(), scroll + visible); i++) {
      int yy = y + 43 + (i - scroll) * 25;
      if (LockerUi.hit(mx, my, x + w - 124, yy, 18, 20)) options.get(i).change(-1);
      if (LockerUi.hit(mx, my, x + w - 27, yy, 18, 20)) options.get(i).change(1);
    }
  }

  protected void keyTyped(char c, int key) {
    if (key == Keyboard.KEY_ESCAPE) mc.displayGuiScreen(parent);
  }

  public void handleMouseInput() {
    super.handleMouseInput();
    int delta = org.lwjgl.input.Mouse.getEventDWheel();
    if (delta != 0) scroll = Math.max(0, scroll + (delta < 0 ? 1 : -1));
  }

  private void save() throws IOException {
    if (original == null || Locker.busy()) return;
    Proto.Writer item = Proto.write().raw(original.without(2, 3, 4, 5, 6, 7, 8, 9, 10));
    Proto oldMetadata = original.msg(2);
    Set<String> edited = new HashSet<>();
    for (Option option : options) if (option.key != null) edited.add(option.key);
    Proto.Writer metadata = Proto.write();
    for (byte[] raw : oldMetadata.all(1))
      if (!edited.contains(Proto.parse(raw).text(1))) metadata.bytes(1, raw);
    for (Option option : options) {
      if (option.key == null) {
        if (option.field == 9) item.floating(9, ((Number) option.value).floatValue());
        else item.number(option.field, (Boolean) option.value ? 1 : 0);
      } else {
        Proto.Writer value = Proto.write();
        if (option.value instanceof Boolean) value.number(4, (Boolean) option.value ? 1 : 0);
        else if (option.value instanceof Number)
          value.fixed(2, Double.doubleToLongBits(((Number) option.value).doubleValue()));
        else value.text(3, option.value.toString());
        metadata.bytes(1, Proto.write().text(1, option.key).bytes(2, value.build()).build());
      }
    }
    item.bytes(2, metadata.build());
    Locker.updateEquipment(id, Proto.parse(item.build()));
    mc.displayGuiScreen(parent);
  }
}
