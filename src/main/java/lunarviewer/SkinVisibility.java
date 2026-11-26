package lunarviewer;

import java.util.*;
import net.minecraft.client.model.*;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;

/** Hide skin only during the base-model draw; restore it before other player's layers run. */
public final class SkinVisibility {
  private static final ThreadLocal<Deque<boolean[]>> saved = ThreadLocal.withInitial(ArrayDeque::new);

  private static ModelRenderer[] parts(ModelPlayer model) {
    return new ModelRenderer[]{model.bipedHead, model.bipedHeadwear, model.bipedBody, model.bipedBodyWear,
        model.bipedLeftArm, model.bipedLeftArmwear, model.bipedRightArm, model.bipedRightArmwear,
        model.bipedLeftLeg, model.bipedLeftLegwear, model.bipedRightLeg, model.bipedRightLegwear};
  }
  public static void before(ModelPlayer model, Entity entity) {
    ModelRenderer[] parts = parts(model); boolean[] original = new boolean[parts.length];
    for (int i = 0; i < parts.length; i++) original[i] = parts[i].showModel;
    saved.get().push(original);
    List<Equipped> equipped = Viewer.cosmetics.get(entity.getUniqueID());
    if (equipped == null || !(entity instanceof EntityPlayer)) return;
    EntityPlayer player = (EntityPlayer) entity;
    String[] names = {"head", "body", "left_arm", "right_arm", "left_leg", "right_leg"};
    for (Equipped item : equipped) {
      AnimatedCosmetic cosmetic = Assets.animated.get(item.id);
      if (cosmetic == null || !Assets.textures.containsKey(item.id)) continue;
      for (int part = 0; part < names.length; part++) {
        String key = "hide_" + names[part];
        boolean covered = part == 0 ? player.getCurrentArmor(3) != null && !item.overHelmet
            : part < 4 ? player.getCurrentArmor(2) != null && !item.overChest
            : player.getCurrentArmor(1) != null && !item.overLegs;
        if (!covered && cosmetic.definition.has(key) && cosmetic.definition.get(key).getAsBoolean()) {
          parts[part * 2].showModel = false; parts[part * 2 + 1].showModel = false;
        }
      }
    }
  }
  public static void after(ModelPlayer model) {
    Deque<boolean[]> stack = saved.get(); if (stack.isEmpty()) return;
    boolean[] previous = stack.pop(); ModelRenderer[] parts = parts(model);
    for (int i = 0; i < parts.length; i++) parts[i].showModel = previous[i];
  }
}
