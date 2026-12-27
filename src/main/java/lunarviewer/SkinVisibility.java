package lunarviewer;

import java.util.*;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.model.entity.PlayerModel;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.player.PlayerEntity;

/** Hide skin only during the base-model draw; restore it before other player's layers run. */
public final class SkinVisibility {
  private static final ThreadLocal<Deque<boolean[]>> saved = ThreadLocal.withInitial(ArrayDeque::new);

  private static ModelPart[] parts(PlayerModel model) {
    return new ModelPart[]{model.head, model.hat, model.body, model.jacket,
        model.leftArm, model.leftSleeve, model.rightArm, model.rightSleeve,
        model.leftLeg, model.leftPants, model.rightLeg, model.rightPants};
  }
  /** Pushed for a model this class leaves alone (no cosmetics shown): {@link #after} has nothing to put back. */
  private static final boolean[] UNTOUCHED = new boolean[0];

  public static void before(PlayerModel model, Entity entity) {
    List<Equipped> equipped = Viewer.visible(entity.getUuid());
    if (equipped == null || !(entity instanceof PlayerEntity player)) {
      saved.get().push(UNTOUCHED);
      return;
    }
    ModelPart[] parts = parts(model); boolean[] original = new boolean[parts.length];
    for (int i = 0; i < parts.length; i++) original[i] = parts[i].visible;
    saved.get().push(original);
    for (Equipped item : equipped) {
      AnimatedCosmetic cosmetic = Assets.animated.get(item.id);
      if (cosmetic == null || !Assets.textures.containsKey(item.id)) continue;
      for (int part = 0; part < 6; part++) {
        if (!cosmetic.hides[part]) continue;
        boolean covered = part == 0 ? player.getArmor(3) != null && !item.settings.overHelmet()
            : part < 4 ? player.getArmor(2) != null && !item.settings.overChest()
            : player.getArmor(1) != null && !item.settings.overLegs();
        if (!covered) {
          parts[part * 2].visible = false; parts[part * 2 + 1].visible = false;
        }
      }
    }
  }
  public static void after(PlayerModel model) {
    Deque<boolean[]> stack = saved.get(); if (stack.isEmpty()) return;
    boolean[] previous = stack.pop();
    if (previous == UNTOUCHED) return;
    ModelPart[] parts = parts(model);
    for (int i = 0; i < parts.length; i++) parts[i].visible = previous[i];
  }
}
