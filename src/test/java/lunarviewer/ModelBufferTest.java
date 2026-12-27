package lunarviewer;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.*;
import net.minecraft.client.render.model.Box;
import net.minecraft.client.render.model.Model;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.model.Polygon;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.BufferUploader;
import net.minecraft.client.render.vertex.Tesselator;

/**
 * {@link ModelBuffer}'s bytes are the ones vanilla's display list draws: for each face of the static cloak's box (and
 * a mirrored box, whose faces turn round), what {@code Polygon.compile} hands the tesselator's uploader, which is
 * swapped for one that records the bytes instead of drawing them.
 */
public final class ModelBufferTest {
  private static byte[] drawn;

  public static void main(String[] args) throws Exception {
    field(Tesselator.class, "uploader").set(Tesselator.getInstance(), new BufferUploader() {
      @Override public void end(BufferBuilder buffer) {
        ByteBuffer data = buffer.getBuffer();
        drawn = new byte[buffer.getVertexCount() * 24];
        data.get(0, drawn);
        buffer.clear();
      }
    });
    Model model = new Model() {};
    model.textureWidth = 22;
    model.textureHeight = 17;
    ModelPart cloak = CapeLayer.capeModel(), mirrored = new ModelPart(model, 3, 1);
    mirrored.addBox(-2.5F, 1, -3, 5, 7, 2, true);
    int faces = 0;
    for (ModelPart part : List.of(cloak, mirrored))
      for (Box box : part.boxes) {
        Polygon[] polygons = (Polygon[]) field(Box.class, "faces").get(box);
        boolean[] flipped = new boolean[polygons.length];
        for (int i = 0; i < polygons.length; i++) flipped[i] = field(Polygon.class, "flipNormal").getBoolean(polygons[i]);
        ByteBuffer ours = ModelBuffer.bytes(polygons, .063F, flipped);
        if (ours.remaining() != polygons.length * 96) throw new AssertionError(ours.remaining() + " bytes for " + polygons.length + " faces");
        for (int i = 0; i < polygons.length; i++) {
          byte[] vanilla = vanilla(polygons[i], .063F), mine = new byte[96];
          ours.get(i * 96, mine);
          if (!Arrays.equals(vanilla, mine)) throw new AssertionError("face " + i + " differs from vanilla's");
          faces++;
        }
      }
    System.out.println("ModelBufferTest passed: " + faces + " faces byte for byte as vanilla's Polygon.compile");
  }

  /** What {@code face.compile} draws. */
  private static byte[] vanilla(Polygon face, float scale) {
    drawn = null;
    face.compile(Tesselator.getInstance().getBuffer(), scale);
    if (drawn == null || drawn.length != 96) throw new AssertionError("vanilla drew " + (drawn == null ? "nothing" : drawn.length + " bytes"));
    return drawn;
  }

  private static Field field(Class<?> type, String name) throws NoSuchFieldException {
    Field f = type.getDeclaredField(name);
    f.setAccessible(true);
    return f;
  }
}
