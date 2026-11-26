package lunarviewer;

import java.io.File;
import javax.imageio.ImageIO;

public class AssetDecodeTest {
  public static void main(String[] args) throws Exception {
    for (String path : new String[]{"tests/fixtures/cloak.webp", "tests/fixtures/guillgames.webp"}) {
    java.awt.image.BufferedImage image = ImageIO.read(new File(path));
    if (image == null || image.getWidth() < 1)
      throw new AssertionError("Packaged WebP provider failed");
    int h = image.getWidth() * 17 / 22;
    if (h < 1 || image.getHeight() % h != 0)
      throw new AssertionError("Unrecognized Lunar cloak layout");
    System.out.println(
        "Packaged WebP provider decoded real CDN cloak: "
            + image.getWidth()
            + "x"
            + image.getHeight()
            + ", frames="
            + image.getHeight() / h);
    }
  }
}
