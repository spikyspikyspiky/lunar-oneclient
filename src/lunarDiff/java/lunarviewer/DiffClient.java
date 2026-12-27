package lunarviewer;

import java.lang.reflect.*;
import java.util.*;

/**
 * A stand-in for Lunar's client singleton ({@code aQ.ctH()}, {@code client.a.Dp}) holding only what the compared draw
 * decisions read: the cosmetics service ({@code ps}, its cloak table), the settings module ({@code pe().bOU()},
 * {@code u.h.g.c}, with Lunar's own setting objects for Cosmetics Visibility and Show Cloth Cloaks), the emote service
 * ({@code pj}, whose {@code K} asks a player's emote controller), Lunar's armour-hiding module ({@code pd().bOC()},
 * off) and Apollo ({@code pW}, no server modules). Each is Lunar's class made without its constructor.
 */
final class DiffClient {
  private final DiffLunar l;
  private final Object general;
  private final Object visibility, cloth;

  DiffClient(DiffLunar l) {
    this.l = l;
    Class<?> clientType = l.type("a");
    Object client = DiffLunar.allocate(clientType);
    DiffLunar.setStatic(clientType, "Dp", client);
    Object cosmetics = DiffLunar.allocate(l.type("u.h.i"));
    DiffLunar.set(cosmetics, "ePA", new HashMap<>());
    DiffLunar.set(client, "DQ", cosmetics);
    Object modules = DiffLunar.allocate(l.type("u.h.y"));
    general = DiffLunar.allocate(l.type("u.h.g.c"));
    DiffLunar.set(modules, "eTt", general);
    DiffLunar.set(client, "DC", modules);
    Object mods = DiffLunar.allocate(l.type("u.h.w"));
    DiffLunar.set(mods, "eTc", DiffLunar.allocate(l.type("j.e.ai.g")));
    DiffLunar.set(client, "DA", mods);
    DiffLunar.set(client, "Eu", DiffLunar.allocate(l.type("a.c")));
    DiffLunar.set(client, "DH", DiffLunar.allocate(l.type("u.h.l")));
    // Lunar's settings, built by its own builders (x.Q) as u.h.g.c builds them.
    Class<?> builders = l.type("x.Q");
    Object mode = Enum.valueOf(l.type("u.h.g.c$a").asSubclass(Enum.class), "EVERYONE");
    visibility = build(DiffLunar.call(DiffLunar.method(builders, "b", String.class, Enum.class), null, "cosmeticRenderMode", mode));
    cloth = build(DiffLunar.call(DiffLunar.method(l.type("x.k$a"), "hf", boolean.class),
        DiffLunar.call(DiffLunar.method(builders, "qZ", String.class), null, "renderClothCloaks"), true));
    DiffLunar.set(general, "fdf", visibility);
    DiffLunar.set(general, "fch", cloth);
  }

  private static Object build(Object builder) {
    return DiffLunar.call(DiffLunar.method(builder.getClass(), "cdT"), builder);
  }

  /** Lunar's general settings module ({@code u.h.g.c}). */
  Object general() {
    return general;
  }

  /** Cosmetics Visibility: Everyone, or Mine (Lunar's SELF_ONLY). */
  void everyone(boolean on) {
    value(visibility, Enum.valueOf(l.type("u.h.g.c$a").asSubclass(Enum.class), on ? "EVERYONE" : "SELF_ONLY"));
  }

  /** Show Cloth Cloaks. */
  void clothCloaks(boolean on) {
    value(cloth, on);
  }

  /** A cosmetic type's own Show switch ({@code v.b.c.showCosmetic}). */
  void typeShown(Object type, boolean on) {
    value(DiffLunar.get(type, "showCosmetic"), on);
  }

  /** Sets a Lunar setting's value as its own setter does ({@code x.h.aw}), without its change listeners. */
  private static void value(Object setting, Object v) {
    for (Class<?> c = setting.getClass(); c != null; c = c.getSuperclass())
      for (Method m : c.getDeclaredMethods())
        if (m.getName().equals("aw") && m.getParameterCount() == 1 && m.getParameterTypes()[0] == Object.class) {
          m.setAccessible(true);
          DiffLunar.call(m, setting, v);
          return;
        }
    throw new IllegalStateException("No setter on " + setting.getClass());
  }

  /** A setting's value as Lunar reads it ({@code get()}). */
  static Object get(Object setting) {
    return DiffLunar.call(DiffLunar.method(setting.getClass(), "get"), setting);
  }
}
