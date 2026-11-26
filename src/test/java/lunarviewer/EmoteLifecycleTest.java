package lunarviewer;

import java.lang.reflect.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.Entity;
import net.minecraft.util.Session;

/** Drives the real input hooks with an active playback; no GL, authentication or broadcasts. */
public final class EmoteLifecycleTest {
  private static final UUID SELF = UUID.fromString("00000000-0000-4000-8000-000000000001");
  private static final UUID OTHER = UUID.fromString("00000000-0000-4000-8000-000000000002");
  private static sun.misc.Unsafe unsafe;
  private static Minecraft mc;
  private static Map<UUID, LunarEmotes.Playing> playing;

  private static Field field(Class<?> type, String name) throws Exception {
    Field f = type.getDeclaredField(name); f.setAccessible(true); return f;
  }
  private static void set(Object target, Class<?> type, String name, Object value) throws Exception {
    field(type, name).set(target, value);
  }
  private static void start() throws Exception {
    LunarEmotes.allowLocalPlayback();
    playing.clear();
    playing.put(SELF, new LunarEmotes.Playing(1, 0, 0));
    playing.put(OTHER, new LunarEmotes.Playing(1, 0, 0));
    set(null, Locker.class, "performed", true);
  }
  /** Like vanilla's runTick: KeyBinding.onTick (our mixin hook) runs only for presses with no screen open. */
  private static void click(int button, boolean down) {
    if (down && mc.currentScreen == null) Viewer.keyPressed(button - 100);
  }
  private static void check(boolean condition, String failure) {
    if (!condition) throw new AssertionError(failure);
  }
  @SuppressWarnings("unchecked")
  public static void main(String[] args) throws Exception {
    unsafe = (sun.misc.Unsafe) field(sun.misc.Unsafe.class, "theUnsafe").get(null);
    mc = (Minecraft) unsafe.allocateInstance(Minecraft.class);
    set(null, Minecraft.class, "theMinecraft", mc);
    set(mc, Minecraft.class, "mcThread", Thread.currentThread());
    set(mc, Minecraft.class, "session", new Session("EmoteTest", SELF.toString(), "unused", "mojang"));
    mc.thePlayer = (EntityPlayerSP) unsafe.allocateInstance(EntityPlayerSP.class);
    set(mc.thePlayer, Entity.class, "entityUniqueID", SELF);
    mc.gameSettings = (GameSettings) unsafe.allocateInstance(GameSettings.class);
    mc.gameSettings.keyBindAttack = new KeyBinding("Attack", -100, "test");
    mc.gameSettings.keyBindUseItem = new KeyBinding("Use", -99, "test");
    mc.gameSettings.keyBindSneak = new KeyBinding("Sneak", 42, "test");
    mc.gameSettings.keyBindJump = new KeyBinding("Jump", 57, "test");
    playing = (Map<UUID, LunarEmotes.Playing>) field(LunarEmotes.class, "playing").get(null);
    if (args.length > 0 && args[0].equals("timing")) {
      com.google.gson.JsonObject json = new com.google.gson.JsonParser().parse(
          "{\"id\":96,\"name\":\"around\",\"duration\":170,\"looping\":true}").getAsJsonObject();
      LunarEmotes.Definition def = new LunarEmotes.Definition(json);
      BobjAnimation.Action action = BobjAnimation.parse(new java.io.StringReader(
          "an emote_around\nao body\nag location 0\nkf 0 0\nkf 28 1\nkf 56.666667 0\n")).get("emote_around");
      Class<?> dataType = Class.forName("lunarviewer.LunarEmotes$Data");
      Constructor<?> constructor = dataType.getDeclaredConstructor(); constructor.setAccessible(true);
      Object data = constructor.newInstance();
      ((Map<Integer,LunarEmotes.Definition>)field(dataType,"definitions").get(data)).put(96,def);
      ((Map<String,BobjAnimation.Action>)field(dataType,"actions").get(data)).put("emote_around",action);
      set(null,LunarEmotes.class,"data",data);
      LunarEmotes.Playing playback = new LunarEmotes.Playing(96,0,0);
      double a = action.sample("body", LunarEmotes.frame(def,playback,70))[0];
      double b = action.sample("body", LunarEmotes.frame(def,playback,71))[0];
      check(Math.abs(a-b)>0.001, "Around freezes at the final key between the action's 56-tick loop and the 170-tick emote duration");
      System.out.println("Emote timing: short animation continues across the longer catalog duration");
      return;
    }
    for (int button : new int[]{0,1}) {
      start(); click(button, true);
      check(!LunarEmotes.pendingOrPlaying(SELF), "Mouse button " + button + " left the local emote active");
      check(LunarEmotes.pendingOrPlaying(OTHER), "Local input stopped a remote player's emote");
    }
    start(); click(0,false);
    check(LunarEmotes.pendingOrPlaying(SELF), "Mouse release should not stop a newly started emote");
    start(); mc.currentScreen = new net.minecraft.client.gui.GuiScreen() {}; click(0,true);
    check(LunarEmotes.pendingOrPlaying(SELF), "A Locker click cancelled world playback");
    mc.currentScreen = null;
    start(); mc.gameSettings.keyBindAttack.setKeyCode(-98); click(2,true);
    check(!LunarEmotes.pendingOrPlaying(SELF), "Rebound attack mouse button did not cancel");
    mc.gameSettings.keyBindAttack.setKeyCode(-100);
    start(); playing.clear(); set(null,Locker.class,"performed",false);
    set(null,Locker.class,"preparingJam",true);set(null,Locker.class,"mutating",true);
    int request = field(Locker.class,"playRequest").getInt(null);click(0,true);
    check(!field(Locker.class,"preparingJam").getBoolean(null)
        && !field(Locker.class,"mutating").getBoolean(null)
        && field(Locker.class,"playRequest").getInt(null)>request,"Pending jam preparation survived cancellation");
    start(); set(null,Locker.class,"requestingEmote",true);click(1,true);
    check(!field(Locker.class,"requestingEmote").getBoolean(null),"Pending use request survived cancellation");
    mc.theWorld=(net.minecraft.client.multiplayer.WorldClient)unsafe.allocateInstance(net.minecraft.client.multiplayer.WorldClient.class);
    LunarEmotes.use(Proto.parse(Proto.write().bytes(1,Proto.uuid(SELF)).number(2,1).build()));
    check(!LunarEmotes.pendingOrPlaying(SELF),"Late self push restarted the cancelled pose");
    mc.theWorld=null;
    Class<?> dataType=Class.forName("lunarviewer.LunarEmotes$Data");
    Constructor<?> constructor=dataType.getDeclaredConstructor();constructor.setAccessible(true);
    Object data=constructor.newInstance();
    com.google.gson.JsonObject json=new com.google.gson.JsonParser().parse(
        "{\"id\":1,\"name\":\"test\",\"duration\":23,\"looping\":true}").getAsJsonObject();
    Map<Integer,LunarEmotes.Definition> definitions=(Map)field(dataType,"definitions").get(data);
    definitions.put(1,new LunarEmotes.Definition(json));set(null,LunarEmotes.class,"data",data);
    for(KeyBinding binding:new KeyBinding[]{mc.gameSettings.keyBindAttack,mc.gameSettings.keyBindUseItem,
        mc.gameSettings.keyBindSneak,mc.gameSettings.keyBindJump}) {
      start();KeyBinding.setKeyBindState(binding.getKeyCode(),true);LunarEmotes.tick();
      KeyBinding.setKeyBindState(binding.getKeyCode(),false);
      check(!LunarEmotes.pendingOrPlaying(SELF),"Held gameplay binding did not cancel playback");
      check(LunarEmotes.pendingOrPlaying(OTHER),"Held gameplay binding cancelled remote playback");
    }
    start();json.addProperty("looping",false);definitions.put(1,new LunarEmotes.Definition(json));
    playing.get(SELF).start=field(LunarEmotes.class,"ticks").getLong(null)-23;
    ((Map)field(LunarEmotes.class,"lastBones").get(null)).put(SELF,new HashMap<>());
    ((Map)field(LunarEmotes.class,"lastSkin").get(null)).put(SELF,new HashMap<>());
    LunarEmotes.tick();
    check(!LunarEmotes.pendingOrPlaying(SELF)
        && !((Map)field(LunarEmotes.class,"lastBones").get(null)).containsKey(SELF)
        && !((Map)field(LunarEmotes.class,"lastSkin").get(null)).containsKey(SELF),"Expired playback retained a posed body");
    System.out.println("Emote lifecycle: mouse/rebound/held actions, GUI isolation, pending jam cancellation, late pushes and expired pose cleanup passed");
  }
}
