package lunarviewer;

import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.entity.Entity;

/**
 * Vanilla's entity render dispatcher for the mod's GUI entity draws ({@code SurvivalInventoryScreen.renderEntity}):
 * instead of rendering, it records the modelview the entity would render from and the body yaw the call set. Made
 * without its constructor ({@link DiffLunar#allocate}).
 */
final class DiffDispatcher extends EntityRenderDispatcher {
  private DiffDispatcher() {
    super(null, null);
  }

  static double[] modelview;
  static float bodyYaw;

  @Override
  public boolean render(Entity entity, double x, double y, double z, float yaw, float partial) {
    GlRecorder.translate(x, y, z);
    modelview = GlRecorder.modelview();
    bodyYaw = ((net.minecraft.entity.living.LivingEntity) entity).bodyYaw;
    return true;
  }
}
