package lunarviewer;

import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import org.polyfrost.oneconfig.api.config.v1.Config;
import org.polyfrost.oneconfig.api.config.v1.annotations.Button;
import org.polyfrost.oneconfig.api.config.v1.annotations.Include;
import org.polyfrost.oneconfig.api.config.v1.annotations.Keybind;
import org.polyfrost.oneconfig.api.config.v1.annotations.Info;
import org.polyfrost.oneconfig.api.config.v1.annotations.Slider;
import org.polyfrost.oneconfig.api.config.v1.annotations.Switch;
import org.polyfrost.oneconfig.api.platform.v1.Platform;
import org.polyfrost.oneconfig.api.ui.v1.keybind.KeybindHelper;
import org.polyfrost.oneconfig.api.ui.v1.keybind.OneConfigKeybind;
import org.polyfrost.oneconfig.utils.v1.dsl.ScreensKt;

/**
 * The mod's OneConfig page: Locker button, display and audio options, and keybinds.
 * Fields are static so render and audio code can read them directly; call {@link #save()} after
 * changing one from code (the Locker and emote wheel do this).
 */
public final class LunarConfig extends Config {
  // Field order is page order: OneConfig lists fields, then @Button methods, grouped by category and
  // subcategory in first-seen order. The info field puts the Locker section (and its button) first.

  @Info(title = "Your Lunar account", description = "Signs in with your Minecraft session when you join a world. Locker changes update your Lunar account and other players can see them.", subcategory = "Locker")
  public static String accountInfo = "";

  @Switch(title = "Lunar Icons", description = "Show the Lunar logo and badge next to Lunar players in Tab and above their heads.", subcategory = "Display")
  public static boolean showIcons = true;

  @Switch(title = "Lunar Cosmetics", description = "Render other players' Lunar cosmetics and emotes. Lunar capes replace other cape mods' capes on those players.", subcategory = "Display")
  public static boolean showCosmetics = true;

  @Slider(title = "Your Emotes and Jams", description = "Volume of your own emote sounds and jams.", subcategory = "Audio", min = 0, max = 100)
  public static int ownVolume = 50;

  @Slider(title = "Other Players", description = "Volume of other players' emote sounds and jams.", subcategory = "Audio", min = 0, max = 100)
  public static int otherVolume = 30;

  @Switch(title = "Play Jams", description = "Play music attached to jam emotes.", subcategory = "Audio")
  public static boolean playJams = true;

  // Locker, wheel and slot keys open screens or play emotes only outside other screens. The wheel
  // bind also fires inside screens so the release that closes the wheel is seen.
  @Keybind(title = "Open Locker", description = "Unbound by default: Right Shift opens OneConfig. The Locker is also on the emote wheel and this page.", category = "Keybinds", subcategory = "Keybinds")
  public static OneConfigKeybind lockerKey = bind(-1, false, down -> { if (down) openLockerFromKey(); });

  @Keybind(title = "Emote Wheel (hold)", description = "Hold, point at an emote, release to play it.", category = "Keybinds", subcategory = "Keybinds")
  public static OneConfigKeybind wheelKey = bind(Platform.compatibility().keys().getKeyB(), true, LunarConfig::wheelInput);

  @Keybind(title = "Emote Slot 1", category = "Keybinds", subcategory = "Emote Slots") public static OneConfigKeybind slot1 = slot(1);
  @Keybind(title = "Emote Slot 2", category = "Keybinds", subcategory = "Emote Slots") public static OneConfigKeybind slot2 = slot(2);
  @Keybind(title = "Emote Slot 3", category = "Keybinds", subcategory = "Emote Slots") public static OneConfigKeybind slot3 = slot(3);
  @Keybind(title = "Emote Slot 4", category = "Keybinds", subcategory = "Emote Slots") public static OneConfigKeybind slot4 = slot(4);
  @Keybind(title = "Emote Slot 5", category = "Keybinds", subcategory = "Emote Slots") public static OneConfigKeybind slot5 = slot(5);
  @Keybind(title = "Emote Slot 6", category = "Keybinds", subcategory = "Emote Slots") public static OneConfigKeybind slot6 = slot(6);
  @Keybind(title = "Emote Slot 7", category = "Keybinds", subcategory = "Emote Slots") public static OneConfigKeybind slot7 = slot(7);
  @Keybind(title = "Emote Slot 8", category = "Keybinds", subcategory = "Emote Slots") public static OneConfigKeybind slot8 = slot(8);

  /** Set once the first-join hint has been shown. */
  @Include public static boolean welcomed = false;

  private static boolean wheelHeld;

  // Created after the option fields above so their initializers have run.
  static final LunarConfig INSTANCE = new LunarConfig();

  private LunarConfig() {
    super("lunarviewer.json", "/assets/lunarviewer/locker/logo.svg", "Lunar Cosmetics", Category.VISUALS);
  }

  @Button(title = "Locker", description = "Equip cosmetics, emotes, outfits and skins.", text = "Open Locker", subcategory = "Locker")
  private void openLockerButton() {
    // Opened on the next tick, replacing the OneConfig screen.
    Minecraft.getMinecraft().addScheduledTask(LunarConfig::openLocker);
  }

  /** Opens the Locker over the game. Needs a world: it previews your own player. */
  static void openLocker() {
    Minecraft mc = Minecraft.getMinecraft();
    if (mc.theWorld == null || mc.thePlayer == null) {
      Platform.compatibility().displayChatMessage("Join a world to open the Lunar Locker.");
      return;
    }
    mc.displayGuiScreen(new LockerScreen());
    Locker.refresh();
  }

  /** Opens this config page in OneConfig. */
  static void openPage() {
    ScreensKt.openUI(INSTANCE);
  }

  static boolean wheelHeld() {
    return wheelHeld;
  }

  static OneConfigKeybind slotKey(int slot) {
    return new OneConfigKeybind[] {slot1, slot2, slot3, slot4, slot5, slot6, slot7, slot8}[slot - 1];
  }

  private static void openLockerFromKey() {
    Minecraft mc = Minecraft.getMinecraft();
    if (mc.currentScreen == null) openLocker();
  }

  private static void wheelInput(boolean down) {
    Minecraft mc = Minecraft.getMinecraft();
    if (down && !wheelHeld && mc.currentScreen == null && mc.theWorld != null && mc.thePlayer != null)
      mc.displayGuiScreen(new EmoteWheelScreen());
    wheelHeld = down;
  }

  private static OneConfigKeybind slot(int slot) {
    return bind(-1, false, down -> {
      if (!down || Minecraft.getMinecraft().thePlayer == null) return;
      Integer id = Locker.wheel().get(slot);
      if (id != null) Locker.playEmote(id);
    });
  }

  private static OneConfigKeybind bind(int key, boolean inScreens, Consumer<Boolean> action) {
    KeybindHelper builder = KeybindHelper.builder().action(action);
    if (key >= 0) builder.key(key);
    if (inScreens) builder.inScreens();
    return builder.build();
  }
}
