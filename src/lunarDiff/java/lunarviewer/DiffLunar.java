package lunarviewer;

import java.io.*;
import java.lang.reflect.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/**
 * The installed Lunar Client, loaded in its own class loader: the newest 1.8 bake (Lunar's classes remapped onto
 * 1.8.9, Minecraft's classes with Lunar's mixins applied, keyed by dotted class name), then {@code lunar.jar} and the
 * libraries Lunar's launcher supplies. Its parent is the platform loader, so nothing of the mod's classpath leaks in;
 * the harness talks to it through reflection with JDK types only.
 */
final class DiffLunar extends ClassLoader {
  static { registerAsParallelCapable(); }

  final Path bake, jar;
  private final ZipFile bakeZip, lunarJar;
  private final URLClassLoader libraries;

  private DiffLunar(Path bake, Path jar, List<Path> libs) throws IOException {
    super("lunar", ClassLoader.getPlatformClassLoader());
    this.bake = bake;
    this.jar = jar;
    bakeZip = new ZipFile(bake.toFile());
    lunarJar = new ZipFile(jar.toFile());
    URL[] urls = new URL[libs.size()];
    for (int i = 0; i < urls.length; i++) urls[i] = libs.get(i).toUri().toURL();
    libraries = new URLClassLoader(urls, null);
  }

  /** Lunar's multiver folder, or empty when Lunar Client isn't installed. */
  static Optional<Path> home() {
    Path p = Paths.get(System.getProperty("user.home"), ".lunarclient", "offline", "multiver");
    return Files.isRegularFile(p.resolve("lunar.jar")) ? Optional.of(p) : Optional.empty();
  }

  /** Loads the installed Lunar, or empty (with the reason printed) when it or its 1.8 bake is missing. */
  static Optional<DiffLunar> open() throws IOException {
    Optional<Path> home = home();
    if (home.isEmpty()) {
      System.out.println("lunarDiff: Lunar Client isn't installed (~/.lunarclient); skipped");
      return Optional.empty();
    }
    Path bake = newestBake(home.get().resolve("cache"));
    if (bake == null) {
      System.out.println("lunarDiff: no 1.8 bake under ~/.lunarclient/offline/multiver/cache (launch Lunar 1.8 once); skipped");
      return Optional.empty();
    }
    List<Path> libs = new ArrayList<>();
    // Lunar's own runtime jars beside lunar.jar (Ichor, its loader API), then the launcher-supplied libraries.
    try (DirectoryStream<Path> d = Files.newDirectoryStream(home.get(), "{common,genesis,legacy}-*.jar")) {
      for (Path p : d) libs.add(p);
    }
    for (String p : System.getProperty("lunarDiff.libs", "").split(File.pathSeparator))
      if (!p.isEmpty()) libs.add(Paths.get(p));
    DiffLunar l = new DiffLunar(bake, home.get().resolve("lunar.jar"), libs);
    DiffHooks.lunar = l;
    l.boot();
    return Optional.of(l);
  }

  /**
   * Registers Lunar's own 1.8 platform factory ({@code legacy.a}, what its 1.8 entry point installs) with its service
   * registry ({@code c.b}), without enabling it (which would start the client): the math calls it for vectors and positions.
   */
  private void boot() {
    Object platform = create(constructor(type("com.moonsworth.lunar.legacy.a")));
    setStatic(type("com.moonsworth.lunar.c.b"), "jO", platform);
    // Its version comes from the Ichor pipeline, absent here: 1.8 (p.b.kfy) directly.
    Class<?> versions = type("com.moonsworth.lunar.p.b");
    call(method(versions, "ao", java.nio.file.Path.class), null, (Object) null); // reads versions.conf, as enable() does
    set(platform, "ivm", getStatic(versions, "kfy"));
    // Lunar's headless (test) mode, then 1.8's version ordinal (versions.conf: v1_8 is 1; headless mode says 0, 1.7).
    try {
      org.junit.LunarDiffBoot.initialize(this, "com.moonsworth.lunar.client.util.aQ");
      Field version = type("util.aQ").getDeclaredField("MC_VERSION");
      unsafe.putInt(unsafe.staticFieldBase(version), unsafe.staticFieldOffset(version), 1);
      if (version.getInt(null) != 1) throw new IllegalStateException("Couldn't set Lunar's version to 1.8");
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  /** The newest bake for 1.8 (the one holding Lunar's {@code v1_8} classes). */
  private static Path newestBake(Path cache) throws IOException {
    if (!Files.isDirectory(cache)) return null;
    List<Path> bakes = new ArrayList<>();
    try (DirectoryStream<Path> a = Files.newDirectoryStream(cache)) {
      for (Path x : a)
        if (Files.isDirectory(x))
          try (DirectoryStream<Path> b = Files.newDirectoryStream(x)) {
            for (Path y : b) if (Files.isRegularFile(y.resolve("bake.zip"))) bakes.add(y.resolve("bake.zip"));
          }
    }
    bakes.sort(Comparator.comparing((Path p) -> p.toFile().lastModified()).reversed());
    for (Path p : bakes)
      try (ZipFile z = new ZipFile(p.toFile())) {
        if (z.getEntry("com.moonsworth.lunar.v1_8.optifine.mixin.a") != null
            || z.stream().anyMatch(e -> e.getName().startsWith("com.moonsworth.lunar.v1_8.")))
          return p;
      }
    return null;
  }

  /** Harness classes Lunar's code is redirected to; they come from the harness's own loader. */
  private static final Set<String> SHARED = Set.of("lunarviewer.DiffHooks", "lunarviewer.GlRecorder");

  @Override
  protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
    // The fake GL (src/lunarDiff/java/org/lwjgl) is shared too, so both sides draw into one recorder.
    // Lunar's own relocated LWJGL 3 (org.lwjgl.actually3) stays Lunar's.
    if (SHARED.contains(name) || name.startsWith("org.lwjgl.") && !name.startsWith("org.lwjgl.actually3."))
      return DiffLunar.class.getClassLoader().loadClass(name);
    return super.loadClass(name, resolve);
  }

  @Override
  protected Class<?> findClass(String name) throws ClassNotFoundException {
    byte[] bytes = read(name);
    if (bytes == null) throw new ClassNotFoundException(name);
    if (name.startsWith("com.moonsworth.")) bytes = DiffRedirect.rewrite(bytes);
    else if (name.startsWith("net.minecraft.")) bytes = DiffRedirect.rewriteMinecraft(bytes);
    return defineClass(name, bytes, 0, bytes.length);
  }

  private byte[] read(String name) {
    try {
      ZipEntry e = bakeZip.getEntry(name);
      if (e != null) return bakeZip.getInputStream(e).readAllBytes();
      e = lunarJar.getEntry(name.replace('.', '/') + ".class");
      if (e != null) return lunarJar.getInputStream(e).readAllBytes();
      try (InputStream in = libraries.getResourceAsStream(name.replace('.', '/') + ".class")) {
        return in == null ? null : in.readAllBytes();
      }
    } catch (IOException ex) {
      throw new UncheckedIOException(ex);
    }
  }

  @Override
  protected URL findResource(String name) {
    if (lunarJar.getEntry(name) != null)
      try {
        return new URL("jar:" + jar.toUri() + "!/" + name);
      } catch (MalformedURLException e) {
        return null;
      }
    return libraries.getResource(name);
  }

  // Reflection helpers. Lunar's names are obfuscated and its members often package-private.

  Class<?> type(String name) {
    try {
      return Class.forName(name.startsWith("com.") || name.startsWith("org.") || name.startsWith("net.") || name.startsWith("javax.") || name.startsWith("it.")
          ? name : "com.moonsworth.lunar.client." + name, true, this);
    } catch (ClassNotFoundException e) {
      throw new IllegalStateException("Lunar class missing: " + name, e);
    }
  }

  /** The static or instance method {@code name} of {@code owner} taking exactly {@code params}. */
  static Method method(Class<?> owner, String name, Class<?>... params) {
    for (Class<?> c = owner; c != null; c = c.getSuperclass())
      try {
        Method m = c.getDeclaredMethod(name, params);
        m.setAccessible(true);
        return m;
      } catch (NoSuchMethodException ignored) {
      }
    throw new IllegalStateException("No " + owner.getName() + "." + name + Arrays.toString(params));
  }

  static Object call(Method m, Object self, Object... args) {
    try {
      return m.invoke(self, args);
    } catch (InvocationTargetException e) {
      Throwable t = e.getCause();
      if (t instanceof RuntimeException r) throw r;
      if (t instanceof Error r) throw r;
      throw new RuntimeException(t);
    } catch (IllegalAccessException e) {
      throw new IllegalStateException(e);
    }
  }

  static Object get(Object self, String field) {
    try {
      for (Class<?> c = self.getClass(); c != null; c = c.getSuperclass())
        try {
          Field f = c.getDeclaredField(field);
          f.setAccessible(true);
          return f.get(self);
        } catch (NoSuchFieldException ignored) {
        }
      throw new IllegalStateException("No field " + field + " on " + self.getClass().getName());
    } catch (IllegalAccessException e) {
      throw new IllegalStateException(e);
    }
  }

  static void set(Object self, String field, Object value) {
    try {
      for (Class<?> c = self.getClass(); c != null; c = c.getSuperclass())
        try {
          Field f = c.getDeclaredField(field);
          f.setAccessible(true);
          f.set(self, value);
          return;
        } catch (NoSuchFieldException ignored) {
        }
      throw new IllegalStateException("No field " + field + " on " + self.getClass().getName());
    } catch (IllegalAccessException e) {
      throw new IllegalStateException(e);
    }
  }

  static Object getStatic(Class<?> owner, String field) {
    try {
      Field f = owner.getDeclaredField(field);
      f.setAccessible(true);
      return f.get(null);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  static void setStatic(Class<?> owner, String field, Object value) {
    try {
      Field f = owner.getDeclaredField(field);
      f.setAccessible(true);
      f.set(null, value);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  private static final sun.misc.Unsafe unsafe;
  static {
    try {
      Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
      f.setAccessible(true);
      unsafe = (sun.misc.Unsafe) f.get(null);
    } catch (ReflectiveOperationException e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  /** An instance made without running its constructor, for Lunar objects whose constructors reach the live client. */
  static Object allocate(Class<?> type) {
    try {
      return unsafe.allocateInstance(type);
    } catch (InstantiationException e) {
      throw new IllegalStateException(e);
    }
  }

  static Constructor<?> constructor(Class<?> owner, Class<?>... params) {
    try {
      Constructor<?> c = owner.getDeclaredConstructor(params);
      c.setAccessible(true);
      return c;
    } catch (NoSuchMethodException e) {
      throw new IllegalStateException("No constructor " + owner.getName() + Arrays.toString(params));
    }
  }

  static Object create(Constructor<?> c, Object... args) {
    try {
      return c.newInstance(args);
    } catch (InvocationTargetException e) {
      Throwable t = e.getCause();
      if (t instanceof RuntimeException r) throw r;
      if (t instanceof Error r) throw r;
      throw new RuntimeException(t);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }
}
