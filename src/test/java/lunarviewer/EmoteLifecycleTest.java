package lunarviewer;

import java.lang.reflect.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Session;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.entity.Entity;

/** Drives emote cancellation and expiry with an active playback; no GL, authentication or broadcasts. */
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
  private static void check(boolean condition, String failure) {
    if (!condition) throw new AssertionError(failure);
  }
  @SuppressWarnings("unchecked")
  public static void main(String[] args) throws Exception {
    unsafe = (sun.misc.Unsafe) field(sun.misc.Unsafe.class, "theUnsafe").get(null);
    mc = (Minecraft) unsafe.allocateInstance(Minecraft.class);
    set(null, Minecraft.class, "INSTANCE", mc);
    set(mc, Minecraft.class, "thread", Thread.currentThread());
    set(mc, Minecraft.class, "session", new Session("EmoteTest", SELF.toString(), "unused", "mojang"));
    mc.player = (LocalClientPlayerEntity) unsafe.allocateInstance(LocalClientPlayerEntity.class);
    set(mc.player, Entity.class, "uuid", SELF);
    playing = (Map<UUID, LunarEmotes.Playing>) field(LunarEmotes.class, "playing").get(null);
    start(); playing.clear(); set(null,Locker.class,"performed",false);
    int request = field(Locker.class,"playRequest").getInt(null);Locker.stopEmote();
    check(field(Locker.class,"playRequest").getInt(null)>request,"A pending UseEmote reply would still play after stopping");
    start();Locker.stopEmote();
    check(LunarEmotes.pendingOrPlaying(OTHER), "Stopping your emote stopped a remote player's");
    mc.world=(net.minecraft.client.world.ClientWorld)unsafe.allocateInstance(net.minecraft.client.world.ClientWorld.class);
    LunarEmotes.use(Proto.parse(Proto.write().bytes(1,Proto.uuid(SELF)).number(2,1).build()));
    check(!LunarEmotes.pendingOrPlaying(SELF),"Late self push restarted the cancelled pose");
    mc.world=null;
    Class<?> dataType=Class.forName("lunarviewer.LunarEmotes$Data");
    Constructor<?> constructor=dataType.getDeclaredConstructor();constructor.setAccessible(true);
    Object data=constructor.newInstance();
    com.google.gson.JsonObject json=new com.google.gson.JsonParser().parse(
        "{\"id\":1,\"name\":\"test\",\"duration\":23,\"looping\":true}").getAsJsonObject();
    Map<Integer,LunarEmotes.Definition> definitions=(Map)field(dataType,"definitions").get(data);
    definitions.put(1,new LunarEmotes.Definition(json));set(null,LunarEmotes.class,"data",data);
    // Lunar's client picks coin flip (1-2) and rock paper scissors (1-3) results; other emotes send 0.
    definitions.put(2,new LunarEmotes.Definition(new com.google.gson.JsonParser().parse(
        "{\"id\":2,\"name\":\"coin_flip\",\"duration\":40,\"looping\":false}").getAsJsonObject()));
    definitions.put(3,new LunarEmotes.Definition(new com.google.gson.JsonParser().parse(
        "{\"id\":3,\"name\":\"rock_paper_scissors\",\"duration\":40,\"looping\":false}").getAsJsonObject()));
    Set<Integer> coin=new HashSet<>(),rps=new HashSet<>();
    for(int i=0;i<200;i++){coin.add(LunarEmotes.metadata(2));rps.add(LunarEmotes.metadata(3));}
    check(coin.equals(Set.of(1,2))&&rps.equals(Set.of(1,2,3))&&LunarEmotes.metadata(1)==0,"Coin/RPS metadata "+coin+" "+rps);
    // Lunar's stop rules: sneaking and item use always stop; movement only for stop-on-move emotes or riders.
    LunarEmotes.Definition still=definitions.get(1);
    check(LunarEmotes.interrupts(still,false,true,false,0,0,0),"Sneaking did not stop the emote");
    check(LunarEmotes.interrupts(still,false,false,true,0,0,0),"Using an item did not stop the emote");
    check(!LunarEmotes.interrupts(still,false,false,false,1,.4,1),"Moving stopped an emote that doesn't stop on move");
    check(!LunarEmotes.interrupts(still,true,false,false,0,0,0),"Riding without moving stopped the emote");
    check(LunarEmotes.interrupts(still,true,false,false,.02,0,0),"Riding movement did not stop the emote");
    json.addProperty("stopOnMove",true);LunarEmotes.Definition moving=new LunarEmotes.Definition(json);json.remove("stopOnMove");
    check(LunarEmotes.interrupts(moving,false,false,false,0,.016,0),"Moving more than 0.015 did not stop a stop-on-move emote");
    check(!LunarEmotes.interrupts(moving,false,false,false,.01,0,.004),"Moving less than 0.015 stopped the emote");
    check(!LunarEmotes.interrupts(moving,false,false,false,.5,0,-.5),"Lunar sums the axes before the threshold");
    start();json.addProperty("looping",false);definitions.put(1,new LunarEmotes.Definition(json));
    playing.get(SELF).start=field(LunarEmotes.class,"ticks").getLong(null)-23;
    ((Map)field(LunarEmotes.class,"lastBones").get(null)).put(SELF,new HashMap<>());
    ((Map)field(LunarEmotes.class,"lastSkin").get(null)).put(SELF,new HashMap<>());
    LunarEmotes.tick();
    check(!LunarEmotes.pendingOrPlaying(SELF)
        && !((Map)field(LunarEmotes.class,"lastBones").get(null)).containsKey(SELF)
        && !((Map)field(LunarEmotes.class,"lastSkin").get(null)).containsKey(SELF),"Expired playback retained a posed body");
    System.out.println("Emote lifecycle: stop rules, coin and RPS metadata, cancellation, late pushes and expired pose cleanup passed");
  }
}
