package lunarviewer;

import java.io.IOException;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.BlockPos;

/** Ordered server-provided conditional outfits; never infers equipment from ownership. */
final class Outfits {
  static final class State {
    String dimension, server, passenger;
    long worldTime;
    float temperature = .2f;
    boolean world, rain, thunder, water, lava, swimming, flying, elytra, radio, onFire;
  }

  private static final class Choice {
    final int kind;
    final Proto value;
    final List<Equipped> cosmetics;

    Choice(Proto p) throws IOException {
      Proto condition = p.msg(1);
      int found = 0;
      for (int i = 1; i <= 10; i++)
        if (condition.has(i)) {
          if (found != 0) {
            found = -1;
            break;
          }
          found = i;
        }
      kind = found;
      value = kind > 0 ? condition.msg(kind) : new Proto();
      cosmetics = equipment(p, 2);
    }

    boolean matches(State s) {
      int n = (int) value.num(1);
      switch (kind) {
        case 1:
          return s.world && Objects.equals(s.dimension, value.text(1));
        case 2:
          return s.world
              && n != 0
              && n
                  == (s.thunder
                      ? 3
                      : s.rain ? s.temperature >= 2 ? 4 : s.temperature < .15f ? 2 : 1 : 4);
        case 3:
          return s.world
              && (n == 1 && s.temperature >= 1 && s.temperature <= 2
                  || n == 2 && s.temperature >= -1 && s.temperature <= 0);
        case 4:
          return s.passenger != null && s.passenger.equals(value.text(1));
        case 5:
          return n != 0 && n == (s.swimming ? 1 : s.elytra ? 3 : s.flying ? 2 : 0);
        case 6:
          return n != 0 && n == (s.water ? 1 : s.lava ? 2 : 0);
        case 7:
          return s.radio;
        case 8:
          return s.onFire;
        case 9:
          return s.server != null && s.server.equalsIgnoreCase(value.text(1));
        case 10:
          long t = s.worldTime % 24000;
          return s.world && n == (t >= 0 && t < 13000 ? 1 : 2);
        default:
          return false;
      }
    }
  }

  private final List<Choice> choices = new ArrayList<>();
  private final List<Equipped> defaults;

  Outfits(Proto playerPush) throws IOException {
    defaults = equipment(playerPush, 6);
    for (byte[] b : playerPush.all(5)) choices.add(new Choice(Proto.parse(b)));
  }

  private static List<Equipped> equipment(Proto p, int field) throws IOException {
    List<Equipped> out = new ArrayList<>();
    for (byte[] b : p.all(field)) out.add(new Equipped(Proto.parse(b)));
    return Collections.unmodifiableList(out);
  }

  List<Equipped> select(State state) {
    for (Choice c : choices) if (c.matches(state)) return c.cosmetics;
    return defaults;
  }

  List<Equipped> select(EntityPlayer player, boolean radio) {
    State s = new State();
    s.radio = radio;
    if (player == null) return defaults;
    s.world = player.worldObj != null;
    s.water = player.isInWater();
    s.lava = player.isInLava();
    s.flying = player.capabilities.isFlying;
    s.onFire = player.isBurning();
    // Vanilla 1.8 has no swimming/elytra pose; those condition states remain false.
    if (s.world) {
      s.dimension =
          player.dimension == -1
              ? "minecraft:the_nether"
              : player.dimension == 0
                  ? "minecraft:overworld"
                  : player.dimension == 1
                      ? "minecraft:the_end"
                      : Integer.toString(player.dimension);
      s.worldTime = player.worldObj.getWorldTime();
      s.rain = player.worldObj.isRaining();
      s.thunder = player.worldObj.isThundering();
      BlockPos pos = new BlockPos(player);
      s.temperature = player.worldObj.getBiomeGenForCoords(pos).getFloatTemperature(pos);
    }
    if (player.ridingEntity != null) {
      String name = EntityList.getEntityString(player.ridingEntity);
      s.passenger = entityKey(name);
    }
    if (Minecraft.getMinecraft().getCurrentServerData() != null)
      s.server = Minecraft.getMinecraft().getCurrentServerData().serverIP;
    return select(s);
  }

  private static String entityKey(String name) {
    if (name == null) return null;
    if (name.contains(":")) return name;
    switch (name) {
      case "EntityHorse":
        return "minecraft:horse";
      case "MinecartRideable":
        return "minecraft:minecart";
      case "Pig":
        return "minecraft:pig";
      case "Boat":
        return "minecraft:boat";
      default:
        return "minecraft:" + name.toLowerCase(Locale.ROOT);
    }
  }
}
