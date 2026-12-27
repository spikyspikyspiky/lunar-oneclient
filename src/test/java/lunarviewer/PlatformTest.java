package lunarviewer;

import java.nio.file.Path;

/** The OS-specific values the mod sends and the files it reads, for Windows, macOS and Linux system properties. */
public final class PlatformTest {
  private static void check(boolean value, String message) {
    if (!value) throw new AssertionError(message);
  }

  public static void main(String[] args) {
    check(LaunchApi.launcherOs("Windows 11").equals("win32") && LaunchApi.launcherOs("Windows 10").equals("win32")
        && LaunchApi.launcherOs("Mac OS X").equals("darwin") && LaunchApi.launcherOs("Linux").equals("linux"), "launcher os");
    check(LaunchApi.launcherArch("amd64").equals("x64") && LaunchApi.launcherArch("x86_64").equals("x64")
        && LaunchApi.launcherArch("aarch64").equals("arm64"), "launcher arch");
    check(LauncherVersion.download("Windows 11").endsWith("os=windows") && LauncherVersion.download("Mac OS X").endsWith("os=macos")
        && LauncherVersion.download("Linux").endsWith("os=linux"), "release feed os");
    var windows = LauncherVersion.installFiles("Windows 11", "C:\\Users\\Player", "C:\\Users\\Player\\AppData\\Local");
    check(windows.size() == 1 && windows.get(0).endsWith(Path.of("Programs", "lunarclient", "resources", "app.asar")), "windows install");
    check(LauncherVersion.installFiles("Windows 11", "C:\\Users\\Player", null).isEmpty(), "windows without LOCALAPPDATA");
    check(LauncherVersion.installFiles("Mac OS X", "/Users/p", null).get(1).equals(Path.of("/Users/p/Applications/Lunar Client.app/Contents/Info.plist")),
        "mac user install");
    var feed = LauncherVersion.Feed.parse("3.8.4 1000\n");
    check(feed != null && feed.version().equals("3.8.4-ow") && feed.fresh(1000 + LauncherVersion.FEED_TTL_MS - 1)
        && !feed.fresh(1000 + LauncherVersion.FEED_TTL_MS) && !feed.fresh(999), "release feed cache: daily, not from the future");
    check(LauncherVersion.Feed.parse("x 1") == null && LauncherVersion.Feed.parse("3.8.4-ow") == null, "malformed release feed cache");
    System.out.println("PlatformTest passed: launcher os/arch, release feed (and its daily cache) and install paths on Windows, macOS and Linux");
  }
}
