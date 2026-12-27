package lunarviewer;

import java.lang.reflect.*;
import java.util.*;

/** A looping emote keeps animating when its BOBJ action is shorter than the catalog duration. */
public final class EmoteTimingTest {
  private static Field field(Class<?> type, String name) throws Exception {
    Field f = type.getDeclaredField(name); f.setAccessible(true); return f;
  }
  private static void set(Object target, Class<?> type, String name, Object value) throws Exception {
    field(type, name).set(target, value);
  }
  private static void check(boolean condition, String failure) {
    if (!condition) throw new AssertionError(failure);
  }
  @SuppressWarnings("unchecked")
  public static void main(String[] args) throws Exception {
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
  }
}
