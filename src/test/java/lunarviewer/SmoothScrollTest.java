package lunarviewer;

/**
 * The Locker's scrolling follows Lunar's (Ultralight's WebKit) animation as measured in real Lunar: CSS ease over the
 * distance at 1.5 CSS px per ms, at most 200 ms, retargeting from where the content is; and wheel events become whole
 * CSS pixels, 100 a notch, with the fraction carried, as Lunar's browser forwards them.
 */
public final class SmoothScrollTest {
  private static long now;

  public static void main(String[] args) {
    ease();
    oneNotch();
    longScrollIsCapped();
    retarget();
    range();
    wheelPixels();
    System.out.println("SmoothScrollTest passed: ease, one notch, 200 ms cap, retarget, range, wheel pixels");
  }

  private static void ease() {
    near(SmoothScroll.ease(0), 0, "ease starts at 0");
    near(SmoothScroll.ease(1), 1, "ease ends at 1");
    // CSS ease (cubic-bezier(0.25, 0.1, 0.25, 1)) is 0.8024 halfway: most of a scroll happens early.
    near(SmoothScroll.ease(.5), .8024, "ease halfway");
    near(SmoothScroll.ease(.25), .4094, "ease a quarter in");
  }

  /** One notch is 100 CSS px (50 units) and takes 100 / 1.5 = 66.7 ms. */
  private static void oneNotch() {
    SmoothScroll scroll = scroll();
    scroll.limit(1000);
    scroll.scrollBy(50);
    near(scroll.offset(), 0, "nothing has moved yet");
    near(scroll.target(), 50, "heading one notch down");
    at(100 / 1.5 / 2);
    near(scroll.offset(), 50 * .8024, "halfway through the notch's 66.7 ms");
    at(100 / 1.5);
    near(scroll.offset(), 50, "the notch ends at 66.7 ms");
    // On the framebuffer grid at 2 px a unit, offsets are whole pixels.
    now = 0;
    SmoothScroll snapped = scroll();
    snapped.limit(1000);
    snapped.scrollBy(50);
    at(10);
    double units = snapped.offset(2);
    near(units * 2, Math.rint(units * 2), "snapped to whole pixels");
  }

  /** 500 CSS px would take 333 ms at 1.5 px/ms; WebKit stops at 200 ms. */
  private static void longScrollIsCapped() {
    SmoothScroll scroll = scroll();
    scroll.limit(1000);
    scroll.scrollBy(250);
    at(100);
    near(scroll.offset(), 250 * .8024, "halfway through 200 ms");
    at(200);
    near(scroll.offset(), 250, "done at 200 ms");
  }

  /** A step mid-animation adds to the destination and restarts from where the content is now. */
  private static void retarget() {
    SmoothScroll scroll = scroll();
    scroll.limit(1000);
    scroll.scrollBy(50);
    at(30);
    double there = scroll.offset();
    scroll.scrollBy(50);
    near(scroll.offset(), there, "no jump on retarget");
    near(scroll.target(), 100, "destinations add up");
    double ms = (100 - there) * 2 / 1.5;
    at(30 + ms / 2);
    near(scroll.offset(), there + (100 - there) * .8024, "the new animation runs from where it was");
    at(30 + ms);
    near(scroll.offset(), 100, "ends at the summed destination");
  }

  private static void range() {
    SmoothScroll scroll = scroll();
    scroll.limit(30);
    scroll.scrollBy(50);
    near(scroll.target(), 30, "kept within the content");
    at(1000);
    scroll.scrollBy(10);
    near(scroll.offset(), 30, "a step past the end does nothing");
    scroll.scrollBy(-100);
    near(scroll.target(), 0, "and not above the top");
    scroll.jump(25);
    scroll.limit(10);
    near(scroll.offset(), 10, "shrinking content pulls the offset in at once");
    scroll.limit(-5);
    near(scroll.offset(), 0, "content shorter than its box doesn't scroll");
  }

  private static void wheelPixels() {
    Wheel wheel = new Wheel();
    if (wheel.pixels(-1) != 100) throw new AssertionError("a notch towards you scrolls 100 px down");
    if (wheel.pixels(1) != -100) throw new AssertionError("a notch away scrolls 100 px up");
    // A trackpad's tiny steps: 0.4 px each sends nothing until a whole pixel has built up.
    int a = wheel.pixels(-.004), b = wheel.pixels(-.004), c = wheel.pixels(-.004);
    if (a != 0 || b != 0 || c != 1) throw new AssertionError("fractions carry to whole pixels: " + a + " " + b + " " + c);
    int sum = 0;
    for (int i = 0; i < 100; i++) sum += wheel.pixels(-.123);
    // 100 x 12.3 px = 1230 px, plus the 0.2 px left over from before.
    if (sum != 1230) throw new AssertionError("no pixels are lost: " + sum);
  }

  private static SmoothScroll scroll() {
    now = 0;
    return new SmoothScroll(() -> now);
  }

  private static void at(double ms) {
    now = (long) (ms * 1_000_000);
  }

  private static void near(double actual, double expected, String what) {
    if (Math.abs(actual - expected) > 1e-3 * Math.max(1, Math.abs(expected)))
      throw new AssertionError(what + ": expected " + expected + ", got " + actual);
  }
}
