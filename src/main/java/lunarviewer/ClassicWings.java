package lunarviewer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.model.ModelRenderer;
import org.lwjgl.opengl.GL11;

/** Classic Lunar dragon wings, reconstructed from the installed 1.8 legacy wrapper. */
final class ClassicWings extends ModelBase {
  private final ModelRenderer wing, tip;
  private static ClassicWings instance;

  private ClassicWings() {
    textureWidth = textureHeight = 256;
    setTextureOffset("wing.skin", -56, 88);
    setTextureOffset("wingtip.skin", -56, 144);
    setTextureOffset("wing.bone", 112, 88);
    setTextureOffset("wingtip.bone", 112, 136);
    wing = new ModelRenderer(this, "wing");
    wing.setRotationPoint(-12, 5, 2);
    wing.addBox("bone", -56, -4, -4, 56, 8, 8);
    wing.addBox("skin", -56, 0, 2, 56, 0, 56);
    tip = new ModelRenderer(this, "wingtip");
    tip.setRotationPoint(-56, 0, 0);
    tip.addBox("bone", -56, -2, -2, 56, 4, 4);
    tip.addBox("skin", -56, 0, 2, 56, 0, 56);
    wing.addChild(tip);
  }

  /** Radians: upper XYZ, then tip Z. Native wings use a shared two-second wall-clock cycle. */
  static float[] angles(long milliseconds) {
    float phase = (float) Math.floorMod(milliseconds, 2000L) / 2000f * (float) Math.PI * 2;
    return new float[] {
      -.125f - (float) Math.cos(phase) * .2f,
      .75f,
      ((float) Math.sin(phase) + .125f) * .8f,
      ((float) Math.sin(phase + 2f) + .5f) * .75f
    };
  }

  /** Called in the player's body attachment matrix; caller posts the biped body part first. */
  static void render(AbstractClientPlayer player, Assets.Texture texture, float partial) {
    if (player.isInvisible()) return;
    if (instance == null) instance = new ClassicWings();
    Minecraft.getMinecraft().getTextureManager().bindTexture(texture.location);
    GL11.glPushAttrib(
        GL11.GL_ENABLE_BIT
            | GL11.GL_COLOR_BUFFER_BIT
            | GL11.GL_POLYGON_BIT
            | GL11.GL_LIGHTING_BIT
            | GL11.GL_CURRENT_BIT);
    GL11.glPushMatrix();
    GL11.glMatrixMode(GL11.GL_TEXTURE);
    GL11.glPushMatrix();
    GL11.glScalef(1, 1f / texture.animation.rows, 1);
    GL11.glTranslatef(0, texture.animation.frame(Viewer.ticks), 0);
    GL11.glMatrixMode(GL11.GL_MODELVIEW);
    try {
      GL11.glEnable(GL11.GL_BLEND);
      GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
      GL11.glColor4f(1, 1, 1, 1);
      if (player.isSneaking()) GL11.glTranslatef(0, .2f, 0);
      GL11.glScalef(.13f, .13f, .13f);
      GL11.glRotatef(15, 1, 0, 0);
      GL11.glTranslatef(0, .5f, .25f);
      float[] a = angles(System.currentTimeMillis());
      instance.wing.rotateAngleX = a[0];
      instance.wing.rotateAngleY = a[1];
      instance.wing.rotateAngleZ = a[2];
      instance.tip.rotateAngleZ = a[3];
      GL11.glEnable(GL11.GL_CULL_FACE);
      GL11.glCullFace(GL11.GL_BACK);
      instance.wing.render(.0625f);
      GL11.glScalef(-1, 1, 1);
      GL11.glCullFace(GL11.GL_FRONT);
      GL11.glShadeModel(GL11.GL_FLAT);
      instance.wing.render(.0625f);
    } finally {
      GL11.glMatrixMode(GL11.GL_TEXTURE);
      GL11.glPopMatrix();
      GL11.glMatrixMode(GL11.GL_MODELVIEW);
      GL11.glPopMatrix();
      GL11.glPopAttrib();
    }
  }
}
