package lunarviewer;

import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import org.polyfrost.oneconfig.api.config.v1.Config;
import org.polyfrost.oneconfig.api.config.v1.annotations.Button;
import org.polyfrost.oneconfig.api.config.v1.annotations.Dropdown;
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

  /** Values of the visibility dropdowns. */
  static final int EVERYONE = 0, MINE = 1;

  /**
   * The master switch's saved state ({@link ModSwitch}, on the mod's OneConfig card, not this page). Not named
   * {@code enabled}: OneConfig would take a root boolean of that name for a master switch of its own.
   */
  @Include
  public static boolean masterSwitch = true;

  @Info(title = "Your Lunar account", description = "Signs in with your Minecraft session when you join a world. Locker changes update your Lunar account and other players can see them.", subcategory = "Locker")
  public static String accountInfo = "";

  // Lunar's "Cosmetic", "Emote" and "Sprays" groups (General settings), with Lunar's labels, descriptions and
  // defaults. Left out: Cosmetic Particles (the mod draws no cosmetic particles), Use Simplified Emote Model (the
  // mod has one emote model) and Lunar's Friends visibility, which needs Lunar's friend service (see DESIGN.md).
  // Hide Locked Cosmetics hides expired and reward items, the only locked ones the Locker lists.

  @Switch(title = "Show Tab Icon", description = "An option to toggle LC logos in player list tab overlay", subcategory = "Cosmetic")
  public static boolean showTabIcon = true;

  @Switch(title = "Show Nametag Icon", description = "An option to toggle LC logos in nametags", subcategory = "Cosmetic")
  public static boolean showNametagIcon = true;

  @Switch(title = "Show Tab Badge", description = "An option to toggle LC badges in player list tab overlay", subcategory = "Cosmetic")
  public static boolean showTabBadge = true;

  @Switch(title = "Show Nametag Badge", description = "An option to toggle LC badges in nametags", subcategory = "Cosmetic")
  public static boolean showNametagBadge = true;

  @Switch(title = "Show Cloth Cloaks", description = "Render cloth cloaks with physics for you and others. Turn off to show them as regular cloaks for better performance", subcategory = "Cosmetic")
  public static boolean showClothCloaks = true;

  // As in Lunar: GEK hats ignore it at render time; legacy head models worn over a helmet grow with it (Placement.armourFit).
  @Switch(title = "Scale Hat With Headwear", description = "Increase the size of your hats to make them appear over your helmet", subcategory = "Cosmetic")
  public static boolean scaleHatWithHeadwear = true;

  /** {@link #EVERYONE} or {@link #MINE}. */
  @Dropdown(title = "Cosmetics Visibility", description = "Choose whose cosmetics you want to see", options = {"Everyone", "Mine"}, subcategory = "Cosmetic")
  public static int cosmeticsVisibility = EVERYONE;

  @Switch(title = "Hide Locked Cosmetics", description = "Hide cosmetics you have not unlocked or that have expired from the cosmetic locker", subcategory = "Cosmetic")
  public static boolean hideLockedCosmetics = false;

  @Switch(title = "Show Cloaks", subcategory = "Cosmetic") public static boolean showCloak = true;
  @Switch(title = "Show Headwear (All)", subcategory = "Cosmetic") public static boolean showHeadwear = true;
  @Switch(title = "Show Hats", subcategory = "Cosmetic") public static boolean showHat = true;
  @Switch(title = "Show Bandannas", subcategory = "Cosmetic") public static boolean showBandanna = true;
  @Switch(title = "Show Glasses", subcategory = "Cosmetic") public static boolean showGlasses = true;
  @Switch(title = "Show Masks", subcategory = "Cosmetic") public static boolean showMask = true;
  @Switch(title = "Show Pets", subcategory = "Cosmetic") public static boolean showPet = true;
  @Switch(title = "Show Companions", subcategory = "Cosmetic") public static boolean showCompanion = true;
  @Switch(title = "Show Bodywear (All)", subcategory = "Cosmetic") public static boolean showBodywearAll = true;
  @Switch(title = "Show Backpacks", subcategory = "Cosmetic") public static boolean showBackpack = true;
  @Switch(title = "Show Bodywear", subcategory = "Cosmetic") public static boolean showBodywear = true;
  @Switch(title = "Show Neckwear", subcategory = "Cosmetic") public static boolean showNeckwear = true;
  @Switch(title = "Show Wings", subcategory = "Cosmetic") public static boolean showWings = true;
  @Switch(title = "Show Belts", subcategory = "Cosmetic") public static boolean showBelts = true;
  @Switch(title = "Show Shoes", subcategory = "Cosmetic") public static boolean showShoes = true;
  @Switch(title = "Show Wristwear", subcategory = "Cosmetic") public static boolean showWristwear = true;
  @Switch(title = "Show Shields", subcategory = "Cosmetic") public static boolean showShields = true;
  @Switch(title = "Show Auras", subcategory = "Cosmetic") public static boolean showAuras = true;
  @Switch(title = "Show Suits", subcategory = "Cosmetic") public static boolean showSuits = true;
  @Switch(title = "Show Items", subcategory = "Cosmetic") public static boolean showItems = true;
  @Switch(title = "Show Swords", subcategory = "Cosmetic") public static boolean showSword = true;
  @Switch(title = "Show Pickaxes", subcategory = "Cosmetic") public static boolean showPickaxe = true;
  @Switch(title = "Show Axes", subcategory = "Cosmetic") public static boolean showAxe = true;
  @Switch(title = "Show Shovels", subcategory = "Cosmetic") public static boolean showShovel = true;
  @Switch(title = "Show Hoes", subcategory = "Cosmetic") public static boolean showHoe = true;
  @Switch(title = "Show Empty Hand Items", subcategory = "Cosmetic") public static boolean showHand = true;

  // Lunar keeps Show New Bubbles under Notifications.
  @Switch(title = "Show New Bubbles", description = "Display Green bubbles for new cosmetics and emotes.", subcategory = "Notifications")
  public static boolean showNewBubbles = true;

  @Switch(title = "Emotes", description = "Enable emotes for you and others in-game", subcategory = "Emote")
  public static boolean showEmotes = true;

  @Switch(title = "Emote Particles", description = "Enables emote particles", subcategory = "Emote")
  public static boolean showEmoteParticles = true;

  @Switch(title = "Jams", description = "Enable jams during emotes", subcategory = "Emote")
  public static boolean playJams = true;

  @Slider(title = "Own Volume", description = "The volume of your own Jams", subcategory = "Emote", min = 0, max = 100)
  public static int ownVolume = 50;

  @Slider(title = "Others' Volume", description = "The volume of someone else's Jams", subcategory = "Emote", min = 0, max = 100)
  public static int otherVolume = 30;

  @Switch(title = "Sprays", description = "Enable sprays for you and others in-game", subcategory = "Sprays")
  public static boolean showSprays = true;

  /** {@link #EVERYONE} or {@link #MINE}. */
  @Dropdown(title = "Sprays Render Mode", description = "Choose which sprays to render", options = {"Everyone", "Mine"}, subcategory = "Sprays")
  public static int sprayVisibility = EVERYONE;

  @Switch(title = "Always Snap Sprays", subcategory = "Sprays")
  public static boolean alwaysSnapSprays = true;

  // Lunar's Tab mod option.
  @Switch(title = "Show Lunar Icons on Right", subcategory = "Tab")
  public static boolean tabIconsOnRight = false;

  // Not a Lunar option: the mod's own self-updater (Updater), read at launch and when the game closes.
  @Switch(title = "Auto-update", description = "Downloads new signed releases of this mod from GitHub and installs them when the game closes", subcategory = "Updates")
  public static boolean autoUpdate = true;

  // For a report from a setup we can't test on (README, Troubleshooting). Neither switch costs anything while off.
  @Switch(title = "Rendering Diagnostics", description = "Checks the graphics state around every cosmetic draw and keeps what it finds for Copy Diagnostics. Only turn on when asked: it slows rendering", subcategory = "Troubleshooting")
  public static boolean renderingDiagnostics = false;

  @Switch(title = "GPU Skinning", description = "Animate cosmetics on the graphics card. Turn off if animated cosmetics look broken", subcategory = "Troubleshooting")
  public static boolean gpuSkinning = true;

  // Locker, wheel and slot keys open screens or play emotes only outside other screens. The wheel
  // bind also fires inside screens so the release that closes the wheel is seen.
  @Keybind(title = "Open Locker", description = "Unbound by default: Right Shift opens OneConfig. The Locker is also on the emote wheel and this page.", category = "Keybinds", subcategory = "Keybinds")
  public static OneConfigKeybind lockerKey = bind(-1, false, down -> { if (down) openLockerFromKey(); });

  @Keybind(title = "Emote Wheel", category = "Keybinds", subcategory = "Keybinds")
  public static OneConfigKeybind wheelKey = bind(Platform.compatibility().keys().getKeyB(), true, LunarConfig::wheelInput);

  @Keybind(title = "Emote Key One", category = "Keybinds", subcategory = "Emote Keys") public static OneConfigKeybind slot1 = slot(1);
  @Keybind(title = "Emote Key Two", category = "Keybinds", subcategory = "Emote Keys") public static OneConfigKeybind slot2 = slot(2);
  @Keybind(title = "Emote Key Three", category = "Keybinds", subcategory = "Emote Keys") public static OneConfigKeybind slot3 = slot(3);
  @Keybind(title = "Emote Key Four", category = "Keybinds", subcategory = "Emote Keys") public static OneConfigKeybind slot4 = slot(4);
  @Keybind(title = "Emote Key Five", category = "Keybinds", subcategory = "Emote Keys") public static OneConfigKeybind slot5 = slot(5);
  @Keybind(title = "Emote Key Six", category = "Keybinds", subcategory = "Emote Keys") public static OneConfigKeybind slot6 = slot(6);
  @Keybind(title = "Emote Key Seven", category = "Keybinds", subcategory = "Emote Keys") public static OneConfigKeybind slot7 = slot(7);
  @Keybind(title = "Emote Key Eight", category = "Keybinds", subcategory = "Emote Keys") public static OneConfigKeybind slot8 = slot(8);

  // Lunar's spray binds: the wheel on Y (hold, point, release), Spray Keys (hold to aim, scroll to turn, release to
  // place), Spray Snap (hold) and Remove Spray.
  @Keybind(title = "Spray Wheel", category = "Keybinds", subcategory = "Sprays")
  public static OneConfigKeybind sprayWheelKey = bind(Platform.compatibility().keys().getKeyY(), true, LunarConfig::sprayWheelInput);
  @Keybind(title = "Spray Key One", category = "Keybinds", subcategory = "Sprays") public static OneConfigKeybind spray1 = sprayKey(1);
  @Keybind(title = "Spray Key Two", category = "Keybinds", subcategory = "Sprays") public static OneConfigKeybind spray2 = sprayKey(2);
  @Keybind(title = "Spray Key Three", category = "Keybinds", subcategory = "Sprays") public static OneConfigKeybind spray3 = sprayKey(3);
  @Keybind(title = "Spray Key Four", category = "Keybinds", subcategory = "Sprays") public static OneConfigKeybind spray4 = sprayKey(4);
  @Keybind(title = "Spray Key Five", category = "Keybinds", subcategory = "Sprays") public static OneConfigKeybind spray5 = sprayKey(5);
  @Keybind(title = "Spray Key Six", category = "Keybinds", subcategory = "Sprays") public static OneConfigKeybind spray6 = sprayKey(6);
  @Keybind(title = "Spray Key Seven", category = "Keybinds", subcategory = "Sprays") public static OneConfigKeybind spray7 = sprayKey(7);
  @Keybind(title = "Spray Key Eight", category = "Keybinds", subcategory = "Sprays") public static OneConfigKeybind spray8 = sprayKey(8);
  @Keybind(title = "Spray Snap Keybind", category = "Keybinds", subcategory = "Sprays")
  public static OneConfigKeybind spraySnapKey = bind(-1, true, SprayPlacer::snapKey);
  @Keybind(title = "Remove Spray Keybind", category = "Keybinds", subcategory = "Sprays")
  public static OneConfigKeybind removeSprayKey = bind(-1, false, down -> { if (down) SprayPlacer.remove(); });

  private static boolean wheelHeld, sprayWheelHeld;

  // Created after the option fields above so their initializers have run.
  static final LunarConfig INSTANCE = new LunarConfig();

  private LunarConfig() {
    super("lunarviewer.json", "/assets/lunarviewer/locker/logo.svg", "Lunar Cosmetics", Category.VISUALS);
  }

  @Button(title = "Locker", description = "Equip cosmetics, emotes, outfits and skins.", text = "Open Locker", subcategory = "Locker")
  private void openLockerButton() {
    if (!Viewer.on) return;
    // Opened on the next tick, replacing the OneConfig screen.
    Minecraft.getInstance().executeTask(LunarConfig::openLocker);
  }

  @Button(title = "Copy Diagnostics", description = "Copies a short report (graphics card, settings, what nearby players wear) to paste into Discord", text = "Copy", subcategory = "Troubleshooting")
  private void copyDiagnosticsButton() {
    // On the client thread, where GL can be asked for the driver's names.
    Minecraft.getInstance().executeTask(Diagnostics::copy);
  }

  /**
   * Opens the Locker over the game, or from the main menu as Lunar's does (previews then stand in an empty world, and
   * Skin Changer can't apply a skin).
   */
  static void openLocker() {
    Minecraft mc = Minecraft.getInstance();
    if (mc.world == null && LockerPreview.world() == null) {
      Toasts.error("The Locker couldn't open here; join a world to open it");
      return;
    }
    // No reload here: Lunar's Login answers with the connection's first snapshot, so reloading on every open
    // would undo what you changed since. The inventory loads once per connection (Locker.tick).
    mc.openScreen(new LockerScreen());
  }

  /** Opens this config page in OneConfig. */
  static void openPage() {
    ScreensKt.openUI(INSTANCE);
  }

  static boolean wheelHeld() {
    return wheelHeld;
  }

  private static void openLockerFromKey() {
    Minecraft mc = Minecraft.getInstance();
    if (mc.screen == null) openLocker();
  }

  /**
   * Lunar's wheel keys ({@code u.h.g.b}) do nothing while F3 is held (F3+B shows hitboxes) or while it isn't signed in
   * to its services.
   */
  private static boolean wheelAllowed() {
    Minecraft mc = Minecraft.getInstance();
    return mc.screen == null && mc.world != null && mc.player != null && Viewer.backend.connected()
        && !org.lwjgl.input.Keyboard.isKeyDown(org.lwjgl.input.Keyboard.KEY_F3);
  }

  private static void wheelInput(boolean down) {
    if (down && !wheelHeld && wheelAllowed()) Minecraft.getInstance().openScreen(new EmoteWheelScreen());
    wheelHeld = down;
  }

  static boolean sprayWheelHeld() {
    return sprayWheelHeld;
  }

  /** The spray wheel opens even with Sprays off; choosing a spray then says so ({@code y.ai}). */
  private static void sprayWheelInput(boolean down) {
    if (down && !sprayWheelHeld && wheelAllowed()) Minecraft.getInstance().openScreen(new EmoteWheelScreen(true));
    sprayWheelHeld = down;
  }

  private static OneConfigKeybind sprayKey(int slot) {
    return bind(-1, true, down -> {
      if (down) SprayPlacer.keyDown(slot);
      else SprayPlacer.keyUp(slot);
    });
  }

  private static OneConfigKeybind slot(int slot) {
    return bind(-1, false, down -> {
      if (down) emoteKey(slot);
    });
  }

  /** Lunar's emote keys ({@code u.h.g.b.gM}): the slot's emote with the slot's jam, or an error toast. */
  private static void emoteKey(int slot) {
    if (Minecraft.getInstance().player == null) return;
    if (!Locker.playSlot(slot)) Toasts.error("No emote selected in slot " + slot);
  }

  /** A keybind whose action does nothing while the mod is switched off. */
  private static OneConfigKeybind bind(int key, boolean inScreens, Consumer<Boolean> action) {
    KeybindHelper builder = KeybindHelper.builder().action(down -> {
      if (Viewer.on) action.accept(down);
    });
    if (key >= 0) builder.key(key);
    if (inScreens) builder.inScreens();
    return builder.build();
  }
}
