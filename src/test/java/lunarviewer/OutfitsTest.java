package lunarviewer;

public final class OutfitsTest {
  static byte[] cosmetic(int id) {
    return new Proto.Writer().number(1, id).number(5, 1).build();
  }

  static byte[] condition(int kind, int value, int id) {
    return new Proto.Writer()
        .bytes(
            1, new Proto.Writer().bytes(kind, new Proto.Writer().number(1, value).build()).build())
        .bytes(2, cosmetic(id))
        .build();
  }

  static void selected(Outfits o, Outfits.State s, int id) {
    if (o.select(s).size() != 1 || o.select(s).get(0).id != id)
      throw new AssertionError("Expected " + id);
  }

  public static void main(String[] args) throws Exception {
    Outfits o =
        new Outfits(
            Proto.parse(
                new Proto.Writer()
                    .bytes(5, condition(2, 2, 2))
                    .bytes(5, condition(10, 2, 3))
                    .bytes(6, cosmetic(1))
                    .build()));
    Outfits.State s = new Outfits.State();
    s.world = true;
    s.worldTime = 12999;
    selected(o, s, 1);
    s.worldTime = 13000;
    selected(o, s, 3);
    s.rain = true;
    s.temperature = 0;
    selected(o, s, 2);
    s.thunder = true;
    selected(o, s, 3);
    Outfits empty =
        new Outfits(
            Proto.parse(
                new Proto.Writer()
                    .bytes(
                        5,
                        new Proto.Writer()
                            .bytes(1, new Proto.Writer().bytes(7, new byte[0]).build())
                            .build())
                    .bytes(6, cosmetic(1))
                    .build()));
    s.radio = true;
    if (!empty.select(s).isEmpty())
      throw new AssertionError("Matched empty outfit must clear cosmetics");
    Outfits cold =
        new Outfits(
            Proto.parse(
                new Proto.Writer().bytes(5, condition(3, 2, 4)).bytes(6, cosmetic(1)).build()));
    s.temperature = -1;
    selected(cold, s, 4);
    s.temperature = -1.01f;
    selected(cold, s, 1);
    s.temperature = 0;
    selected(cold, s, 4);
    s.temperature = .01f;
    selected(cold, s, 1);
    if (!o.select(new Outfits.State()).get(0).overHelmet)
      throw new AssertionError("Equipped options retained");
    System.out.println("Conditional outfit selection checks passed");
  }
}
