package lunarviewer;

import java.util.*;

/**
 * Lunar's Locker tours (index5.js {@code De} with the step lists {@code as}, {@code ls}, {@code cs}, {@code ds},
 * {@code us}, {@code hs}): the help button starts the active tab's tour, the kebab's "How to" entries a given one.
 * Each step dims the screen except its target, which glows, and shows a card with the step's title and message and
 * Previous / Next / Finish. A click outside the card and target goes to the next step. A step whose target isn't on
 * screen (Lunar's element is missing) shows the card in the middle.
 *
 * <p>Lunar finds targets by CSS class; here the Locker's draw code registers each target's rectangle under the same
 * name with {@link #target} every frame. Sizes are Lunar's CSS pixels halved.
 */
final class LockerTour {
  /**
   * One step: Lunar's class name of its target (or null) and of a second target (its {@code secondClassName}: it
   * gets the glow, stays dimmed, and the drag line runs to it), title, message (Minecraft's §l / §r mark bold), what it does
   * when it starts, and its {@code extraContent}: a demo wheel of emotes or sprays, or none.
   */
  record Step(String target, String second, String title, String message, Demo demo, Runnable onStep) {
    Step(String target, String title, String message, Runnable onStep) {
      this(target, null, title, message, Demo.NONE, onStep);
    }
  }

  /** Lunar's demo wheels: four emotes (ids 10 to 13) or four rocket sprays (34), not interactive. */
  enum Demo { NONE, EMOTES, SPRAYS }

  /** What a tour can ask of the Locker: open a tab, select its first item, and draw a demo wheel over the screen. */
  interface Host {
    void openTab(String category);
    void selectFirst();
    void demoWheel(boolean sprays);
  }

  enum Kind { COSMETICS, EMOTES, NAMETAG, OUTFITS, SKINS, SPRAYS }

  private static final Map<String, double[]> targets = new HashMap<>();
  private static final int OVERLAY = 0xba12131a, CARD = 0xff0c0d12, BUTTON = 0xff1b1c25, FINISH = 0xff2e0e3d, FINISH_TEXT = 0xffe093ff;
  /** Lunar's card: at most 300 x 150 CSS pixels, 30 below its target and 20 left of it, kept 10 inside the window. */
  private static final double MAX_W = 150, NOMINAL_H = 75, GAP = 15, SHIFT = 10, MARGIN = 5;

  private final List<Step> steps;
  private int index;
  /** The card's last drawn rectangle and its buttons, for clicks. */
  private double cardX, cardY, cardW, cardH;

  private LockerTour(List<Step> steps) {
    this.steps = steps;
    start();
  }

  /** Registers this frame's rectangle for a tour target. */
  static void target(String name, double x, double y, double w, double h) {
    targets.put(name, new double[] {x, y, w, h});
  }

  /** Forgets the last frame's targets; called before each Locker draw. */
  static void newFrame() {
    targets.clear();
  }

  static LockerTour of(Kind kind, Host host) {
    String emoteKey = LunarConfig.wheelKey.isBound() ? LunarConfig.wheelKey.displayName() : "None";
    String sprayKey = LunarConfig.sprayWheelKey.isBound() ? LunarConfig.sprayWheelKey.displayName() : "None";
    Runnable none = () -> {};
    return new LockerTour(switch (kind) {
      case COSMETICS -> List.of(
          new Step("cosmeticTour1", "Browse Cosmetics", "Open the Cosmetics list", () -> host.openTab("all")),
          new Step("cosmeticTour2", "Select a Cosmetic", "Find a Cosmetic you want to equip in the list, and select it.", host::selectFirst),
          new Step("cosmeticTour3", "Equip the Cosmetic", "Equip the Cosmetic by clicking on the 'Equip' button.", none),
          new Step("cosmeticTour4", "(Optional) Adjust the settings",
              "Some Cosmetics have settings that can be adjusted. Click on the 'Settings' button to open the settings menu.", none));
      case EMOTES -> List.of(
          new Step("emoteTour1", "Browse Emotes", "Open the Emotes list", () -> host.openTab("emote")),
          new Step("emoteTour2", "Choose an Emote", "Find an Emote you want to equip in the list", none),
          new Step("emoteTour2", "emoteTour2-2", "Drag the Emote", "You can equip the Emote by dragging it to the Equipped emotes list.", Demo.NONE, none),
          new Step(null, "(Optional) Double click", "You can also equip an Emote by double clicking on it in the preview list.", none),
          new Step("emoteTour3", null, "Use an Emote",
              "You can use an Emote in-game by pressing §l[" + emoteKey + "]§r and clicking the emote you wish to use.", Demo.EMOTES, none));
      case NAMETAG -> List.of(
          new Step("nametagTour1", "Customize your nametag", "Open the Nametag tab", () -> host.openTab("badge")),
          new Step("nametagTour2", "Pick a logo color", "Choose the color of the Lunar Client logo next to your name.", none),
          new Step("nametagTour3", "Pick a Lunar+ color", "Choose the color of the plus on your logo.", none),
          new Step("nametagTour4", "Equip a badge", "Click a badge to show it next to your name, or None to take it off.", none));
      case OUTFITS -> List.of(
          new Step("outfitTour1", "Fits", "Open the Fits tab", () -> host.openTab("outfit")),
          new Step("outfitTour2", "Create new Fit", "Open the outfit creation menu by clicking on the 'Create new outfit' button.", none),
          new Step("outfitTour3", "Create new Fit", "The creation menu can also be opened from the \"Add\" button", none),
          new Step("outfitTour4", "Select a Fit", "After creating a new Fit, select it in the list", none),
          new Step("outfitTour5", "Apply your Fit", "Apply your new Fit simply by pressing the 'Apply' button", none));
      case SKINS -> List.of(
          new Step("skinChangerTour1", "Browse Skins", "Open the Skin Changer", () -> host.openTab("skin")),
          new Step("skinChangerTour2", "(Optional) Add a new Skin",
              "You can copy someones skin by typing in their username, or you can paste a skin url directly", none),
          new Step("skinChangerTour3", "Select a Skin", "Find the Skin you want to use in the list, and select it.", host::selectFirst),
          new Step("skinChangerTour4", "Apply your Skin", "Apply your new skin simply by pressing the 'Apply' button.", none),
          new Step("skinChangerTour5", "(Optional) Change type", "You can switch the type of the skin at any time by selecting it here.", none));
      case SPRAYS -> List.of(
          new Step("sprayTour1", "Browse Sprays", "Open the Sprays list", () -> host.openTab("spray")),
          new Step("sprayTour2", "Choose a Spray", "Find a Spray you want to equip in the list", none),
          new Step("sprayTour2", "sprayTour2-2", "Drag the Spray", "You can equip the Spray by dragging it to the Equipped sprays list.", Demo.NONE, none),
          new Step(null, "(Optional) Double click", "You can also equip a Spray by double clicking on it in the preview list.", none),
          new Step("sprayTour3", null, "Use a Spray",
              "You can use a Spray in-game by pressing §l[" + sprayKey + "]§r and clicking the spray you wish to use.", Demo.SPRAYS, none));
    });
  }

  /** The tour Lunar's help button starts on this tab. */
  static Kind forTab(String category) {
    return switch (category) {
      case "emote", "jam" -> Kind.EMOTES;
      case "badge" -> Kind.NAMETAG;
      case "outfit" -> Kind.OUTFITS;
      case "skin" -> Kind.SKINS;
      case "spray" -> Kind.SPRAYS;
      default -> Kind.COSMETICS;
    };
  }

  private void start() {
    steps.get(index).onStep().run();
  }

  /** Draws the dimmed screen, the target's glow and the card, over everything else. */
  void draw(int mx, int my, double screenW, double screenH, Host host) {
    Step step = steps.get(index);
    // The demo wheel's fourth slot carries the last step's class, so it's that step's target.
    double[] t = step.demo() != Demo.NONE ? EmoteWheelScreen.demoTarget(screenW, screenH)
        : step.target() == null ? null : targets.get(step.target());
    double[] second = t == null || step.second() == null ? null : targets.get(step.second());
    // Lunar dims everything but the target (its Ct with overlay); the second target only gets the glow.
    dim(screenW, screenH, t);
    if (t != null) glow(t);
    if (step.demo() != Demo.NONE) host.demoWheel(step.demo() == Demo.SPRAYS);
    if (second != null) {
      glow(second);
      dragLine(t, second);
    }
    String message = step.message().replace("§l", "").replace("§r", "");
    boolean back = index > 0, forward = index < steps.size() - 1;
    double buttonsW = (back ? 44 + 2 : 0) + (forward ? 29 : 0) + 7.5 + 33.5;
    double natural = Math.max(Math.max(LockerUi.width(step.title(), 8, true), LockerUi.width(message, 7)), buttonsW);
    cardW = Math.min(MAX_W, natural + 12);
    List<String> lines = LockerUi.wrap(message, cardW - 12, 7, false, 6);
    cardH = 12.5 + 17 + (lines.size() - 1) * 9.5 + 10.5 + 20 + 3.5;
    if (t == null) {
      cardX = (screenW - cardW) / 2;
      cardY = (screenH - cardH) / 2;
    } else {
      double top = t[1] + t[3] + GAP;
      if (top + NOMINAL_H > screenH - MARGIN) top = t[1] - NOMINAL_H - GAP;
      cardY = Math.max(MARGIN, Math.min(top, Math.max(MARGIN, screenH - NOMINAL_H - MARGIN)));
      cardX = Math.max(MARGIN, Math.min(t[0] - SHIFT, Math.max(MARGIN, screenW - MAX_W - MARGIN)));
    }
    LockerUi.rounded(cardX, cardY, cardW, cardH, 4, CARD);
    LockerUi.text(step.title(), cardX + 6, cardY + 12.5 - 8 * .85, 8, LockerUi.MUTED, true);
    richLines(step.message(), lines, cardX + 6, cardY + 29.5 - 7 * .85);
    double by = buttonsY(), bx = cardX + 6;
    if (back) { button("Previous", bx, by, 44, BUTTON, LockerUi.TEXT, mx, my); bx += 46; }
    if (forward) button("Next", bx, by, 29, BUTTON, LockerUi.TEXT, mx, my);
    button("Finish", cardX + cardW - 6 - 33.5, by, 33.5, FINISH, FINISH_TEXT, mx, my);
  }

  /** The overlay over the whole screen except the target (everything when it's null), band by band. */
  private static void dim(double screenW, double screenH, double[] hole) {
    List<double[]> rects = new ArrayList<>();
    if (hole != null) rects.add(hole);
    TreeSet<Double> edges = new TreeSet<>(List.of(0d, screenH));
    for (double[] r : rects) { edges.add(Math.max(0, Math.min(screenH, r[1]))); edges.add(Math.max(0, Math.min(screenH, r[1] + r[3]))); }
    Double top = null;
    for (double edge : edges) {
      if (top != null && edge > top) {
        double mid = (top + edge) / 2, x = 0;
        List<double[]> row = new ArrayList<>();
        for (double[] r : rects) if (mid > r[1] && mid < r[1] + r[3]) row.add(r);
        row.sort(Comparator.comparingDouble(r -> r[0]));
        for (double[] r : row) {
          if (r[0] > x) LockerUi.rect(x, top, r[0] - x, edge - top, OVERLAY);
          x = Math.max(x, r[0] + r[2]);
        }
        if (x < screenW) LockerUi.rect(x, top, screenW - x, edge - top, OVERLAY);
      }
      top = edge;
    }
  }

  /** Lunar's target highlight: box-shadow 0 0 5px 5px rgba(255, 255, 255, .4) round an 8 px radius. */
  private static void glow(double[] t) {
    for (int i = 0; i < 5; i++) {
      double d = i * .5 + .5;
      int glow = ((int) (0x66 * (1 - i / 5d)) << 24) | 0xffffff;
      LockerUi.rect(t[0] - d, t[1] - d, t[2] + 2 * d, .5, glow);
      LockerUi.rect(t[0] - d, t[1] + t[3] + d - .5, t[2] + 2 * d, .5, glow);
      LockerUi.rect(t[0] - d, t[1] - d + .5, .5, t[3] + 2 * d - 1, glow);
      LockerUi.rect(t[0] + t[2] + d - .5, t[1] - d + .5, .5, t[3] + 2 * d - 1, glow);
    }
  }

  /** The drag line's trail: points sampled at most every 16 ms, each kept 350 ms. */
  private final ArrayDeque<double[]> trail = new ArrayDeque<>();
  private long trailStarted, trailSampled;
  private double trailLast;

  /**
   * Lunar's drag line ({@code hn}): a point moves from the middle of one target to the other's over 1 s (framer-motion's
   * default ease-in-out), waits 1 s, and starts again; it leaves a 3 px white trail whose segments fade out over
   * 350 ms. The trail clears when the point starts over.
   */
  private void dragLine(double[] from, double[] to) {
    long now = System.currentTimeMillis();
    if (trailStarted == 0) trailStarted = now;
    double cycle = (now - trailStarted) % 2000 / 1000d, progress = LockerUi.cubicBezier(.42, 0, .58, 1, Math.min(1, cycle));  // CSS ease-in-out
    if (progress < trailLast) trail.clear();
    trailLast = progress;
    if (now - trailSampled > 16) {
      double fx = from[0] + from[2] / 2, fy = from[1] + from[3] / 2, tx = to[0] + to[2] / 2, ty = to[1] + to[3] / 2;
      trail.addLast(new double[] {fx + (tx - fx) * progress, fy + (ty - fy) * progress, now});
      trailSampled = now;
    }
    while (!trail.isEmpty() && now - trail.peekFirst()[2] >= 350) trail.removeFirst();
    double[] previous = null;
    for (double[] point : trail) {
      if (previous != null) {
        double alpha = Math.max(0, 1 - (now - point[2]) / 350);
        LockerUi.segment(previous[0], previous[1], point[0], point[1], 1.5, ((int) (alpha * 255) << 24) | 0xffffff);
      }
      previous = point;
    }
  }

  /**
   * Draws a message's wrapped lines (wrapped without its §l / §r marks) with the marked parts in bold, as Lunar's
   * card renders Minecraft formatting.
   */
  private static void richLines(String message, List<String> lines, double x, double y) {
    boolean[] bold = new boolean[message.length()];
    StringBuilder plain = new StringBuilder();
    boolean on = false;
    for (int i = 0; i < message.length(); i++) {
      if (message.charAt(i) == '§' && i + 1 < message.length()) {
        on = message.charAt(i + 1) == 'l' || on && message.charAt(i + 1) != 'r';
        i++;
        continue;
      }
      bold[plain.length()] = on;
      plain.append(message.charAt(i));
    }
    int at = 0;
    for (int line = 0; line < lines.size(); line++) {
      String text = lines.get(line);
      int start = plain.indexOf(text, at);
      if (start < 0) start = at;
      double cx = x;
      for (int i = 0; i < text.length(); ) {
        int j = i;
        boolean b = start + i < bold.length && bold[start + i];
        while (j < text.length() && (start + j < bold.length && bold[start + j]) == b) j++;
        String part = text.substring(i, j);
        LockerUi.text(part, cx, y + line * 9.5, 7, LockerUi.MUTED, b);
        cx += LockerUi.width(part, 7, b);
        i = j;
      }
      at = start + text.length();
    }
  }

  private double buttonsY() {
    return cardY + cardH - 3.5 - 20;
  }

  private static void button(String label, double x, double y, double w, int fill, int text, int mx, int my) {
    boolean over = mx >= x && mx < x + w && my >= y && my < y + 20;
    LockerUi.rounded(x, y, w, 20, 4, over ? fill + 0x0a0a0a : fill);
    LockerUi.centered(label, x + w / 2, y + 10 - 8 * .5, 8, text);
  }

  /**
   * A press while the tour shows. Returns true when the tour took it (its buttons, or a click outside the card and
   * target, which goes on); false when it landed on the target, which then works as usual. {@code finished} runs on
   * Finish.
   */
  boolean click(int mx, int my, Runnable finished) {
    double by = buttonsY();
    boolean back = index > 0, forward = index < steps.size() - 1;
    if (hit(mx, my, cardX + cardW - 6 - 33.5, by, 33.5, 20)) { LockerUi.click(); finished.run(); return true; }
    double bx = cardX + 6;
    if (back) {
      if (hit(mx, my, bx, by, 44, 20)) { LockerUi.click(); index--; start(); return true; }
      bx += 46;
    }
    if (forward && hit(mx, my, bx, by, 29, 20)) { LockerUi.click(); index++; start(); return true; }
    if (hit(mx, my, cardX, cardY, cardW, cardH)) return true;
    // Lunar's overlay covers the whole screen, the target too: any other click is "next" (nothing on the last step).
    if (forward) { index++; start(); }
    return true;
  }

  private static boolean hit(int mx, int my, double x, double y, double w, double h) {
    return mx >= x && mx < x + w && my >= y && my < y + h;
  }
}
