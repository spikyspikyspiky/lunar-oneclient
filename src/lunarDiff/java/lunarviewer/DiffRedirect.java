package lunarviewer;

import java.util.Map;
import org.objectweb.asm.*;

/**
 * Rewrites call sites in Lunar's classes as they are defined, to {@link DiffHooks}: the client clock, unseeded random
 * draws and thread starts. Everything else is Lunar's bytecode as shipped.
 */
final class DiffRedirect {
  private DiffRedirect() {}

  private static final String HOOKS = "lunarviewer/DiffHooks";

  /**
   * OptiFine's shader switch (in the bake's Minecraft classes, which OptiFine patches): off, as in the user's Lunar.
   * Asking OptiFine starts its shader system, which needs the live client. The only call rewritten outside Lunar's own
   * classes.
   */
  private static final Map.Entry<String, String[]> SHADERS = Map.entry("Config.isShaders()Z", new String[] {"noShaders", "()Z"});

  /** A cloak's texture (through the asset system): the comparison's own, when set; also read by the bake's LayerCape. */
  private static final Map.Entry<String, String[]> CLOAK_TEXTURE = Map.entry("com/moonsworth/lunar/client/e/e/a/c.tW()Lcom/moonsworth/lunar/c/C/B;",
      new String[] {"cloakTexture", "(Ljava/lang/Object;)Ljava/lang/Object;", "com/moonsworth/lunar/c/C/B"});

  /** owner.name+descriptor of a call → {hook name, hook descriptor}; instance calls get the receiver as first argument. */
  private static final Map<String, String[]> CALLS = Map.ofEntries(
      Map.entry("com/moonsworth/lunar/client/util/aQ.ctQ()J", new String[] {"millis", "()J"}),
      Map.entry("java/lang/Math.random()D", new String[] {"random", "()D"}),
      Map.entry("java/lang/Thread.start()V", new String[] {"start", "(Ljava/lang/Thread;)V"}),
      // A cosmetic's baked animations by resource (e.c.a.d.N, through the asset system): the comparison's own.
      Map.entry("com/moonsworth/lunar/client/e/c/a/d.N(Lcom/moonsworth/lunar/c/C/B;)Lcom/moonsworth/lunar/client/e/d/c/a/b;",
          new String[] {"animations", "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", "com/moonsworth/lunar/client/e/d/c/a/b"}),
      random("nextFloat", "()F", "F"),
      random("nextDouble", "()D", "D"),
      random("nextInt", "(I)I", "I"),
      random("nextInt", "(II)I", "I"),
      random("nextDouble", "(DD)D", "D"),
      random("nextBoolean", "()Z", "Z"),
      // An attachment's renderer (e.e.b.b.f; a legacy one comes through the asset system): the comparison's own, when set.
      Map.entry("com/moonsworth/lunar/client/e/e/b/b.f(Lcom/moonsworth/lunar/client/v/b/d;)Lcom/moonsworth/lunar/client/e/e/b/a;",
          new String[] {"renderer", "(Ljava/lang/Object;)Ljava/lang/Object;", "com/moonsworth/lunar/client/e/e/b/a"}),
      // A legacy cosmetic's loaded OBJ model (e.e.b.e.Ei, through the asset system): a stand-in, as only its presence is read.
      Map.entry("com/moonsworth/lunar/client/e/e/b/e.Ei()Ljava/util/Optional;", new String[] {"legacyModel", "(Ljava/lang/Object;)Ljava/util/Optional;"}),
      // Whether a player's skin has hat-layer pixels (j.e.aG.b.e, reading its skin image): the scenario's.
      Map.entry("com/moonsworth/lunar/client/j/e/aG/b.e(Lcom/moonsworth/lunar/c/f/h/g/c/g;)Z", new String[] {"hatPixels", "(Ljava/lang/Object;)Z"}),
      // The cloth cloak's wearer's cloak (v.b.b.e.A, through the cosmetics service) and a cloak's texture (e.e.a.c.tW,
      // through the asset system): the comparison's own (DiffCloak), when set. (Its v.b.b.e.a(m, g), the emote
      // attachment and renderCloak check, runs as shipped.)
      Map.entry("com/moonsworth/lunar/client/v/b/b/e.A(Lcom/moonsworth/lunar/c/f/h/g/c/g;)Lcom/moonsworth/lunar/client/e/e/a/c;",
          new String[] {"cloak", "(Ljava/lang/Object;)Ljava/lang/Object;", "com/moonsworth/lunar/client/e/e/a/c"}),
      CLOAK_TEXTURE,
      // Lunar's first-person cosmetic draw (v.b.c.c.a, through the GEK renderer): recorded instead (DiffDraw).
      Map.entry("com/moonsworth/lunar/client/v/b/c/c.a(Lcom/moonsworth/lunar/c/f/h/m;Lcom/moonsworth/lunar/c/f/g/c;Lcom/moonsworth/lunar/c/f/c/c;Lcom/moonsworth/lunar/client/e/f/b;Lcom/moonsworth/lunar/client/e/e/a;Lcom/moonsworth/lunar/client/e/e/b/d;Lcom/moonsworth/lunar/client/e/c/a/g;Z)V",
          new String[] {"firstPersonDraw", "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Z)V"}),
      // Whether a worn cosmetic's assets have loaded (e.e.a.cub, through the asset system), which Lunar's cosmetics holder
      // asks before listing it (e.f.a$a): loaded, while DiffDraw runs.
      Map.entry("com/moonsworth/lunar/client/e/e/a.cub()Z", new String[] {"loaded", "(Ljava/lang/Object;)Z"}),
      // The Locker's card renderer (ui.osr.e.c.a): its dummy player (ui.osr.e.c.c.coX, built from the live session), the
      // card's render item (ui.osr.e.a.b.b, through the cosmetics service and asset system) and its draw (ui.osr.e.a.b.c):
      // the comparison's own item, and the draw recorded (DiffUi).
      Map.entry("com/moonsworth/lunar/client/ui/osr/e/c/c.coX()Lcom/moonsworth/lunar/c/f/g/c;",
          new String[] {"dummy", "()Ljava/lang/Object;", "com/moonsworth/lunar/c/f/g/c"}),
      Map.entry("com/moonsworth/lunar/client/ui/osr/e/a/b.b(Lcom/moonsworth/lunar/c/f/g/a;F)Lcom/moonsworth/lunar/client/E/a;",
          new String[] {"cardItem", "(Ljava/lang/Object;Ljava/lang/Object;F)Ljava/lang/Object;", "com/moonsworth/lunar/client/E/a"}),
      Map.entry("com/moonsworth/lunar/client/ui/osr/e/a/b.c(Lcom/moonsworth/lunar/c/f/h/m;Lcom/moonsworth/lunar/client/E/a;)V",
          new String[] {"cardDraw", "(Ljava/lang/Object;Ljava/lang/Object;)V"}),
      SHADERS);


  /**
   * Calls dropped in one caller (caller class → owner.name+descriptor): their arguments are popped and null (or 0)
   * pushed. Only for plumbing beside what's compared: the cosmetic placement path ({@code u.h.i}) builds an animation
   * frame and its render context, and the legacy path ({@code e.e.b.e}) its texture and armour check, which the placement
   * matrix doesn't read (see {@link DiffPlacement}).
   */
  private static final Map<String, java.util.Set<String>> DROPPED = Map.of(
      "com/moonsworth/lunar/client/u/h/i", java.util.Set.of(
          "com/moonsworth/lunar/client/u/h/i.r(Lcom/moonsworth/lunar/c/f/h/g/c/g;)Lcom/moonsworth/lunar/client/v/b/c/b;",
          "com/moonsworth/lunar/client/e/e/b/d.a(Lcom/moonsworth/lunar/c/f/g/a;Lcom/moonsworth/lunar/client/e/e/a;Lcom/moonsworth/lunar/client/e/f/b;Lcom/moonsworth/lunar/c/f/c/c;FZZLcom/moonsworth/lunar/client/v/b/c/b;)Lcom/moonsworth/lunar/client/e/d/g/d;",
          "com/moonsworth/lunar/client/e/d/g/d.Cw()Lcom/moonsworth/lunar/client/e/d/g/c;",
          "com/moonsworth/lunar/client/e/d/g/c.a(Lcom/moonsworth/lunar/client/e/c/a/d;Lcom/moonsworth/lunar/client/e/d/a/c;Lcom/moonsworth/lunar/client/e/d/g/d;Z)Lcom/moonsworth/lunar/client/e/d/g/a$d;"),
      // the legacy path's texture (through the texture manager) and its hidden-by-armour check (through Lunar's modules;
      // a draw-or-not decision, not placement).
      // the static cloak's call into a client feature beside its draw (u.h.k.b, through the live client).
      "com/moonsworth/lunar/legacy/wrapper/util/h", java.util.Set.of("com/moonsworth/lunar/client/util/aQ.ctH()Lcom/moonsworth/lunar/client/a;",
          "com/moonsworth/lunar/client/a.qq()Lcom/moonsworth/lunar/client/u/h/k/b;",
          "com/moonsworth/lunar/client/v/b/a/a/g.caX()Lcom/moonsworth/lunar/client/v/b/a/a/g$a;",
          "com/moonsworth/lunar/client/u/h/k/b.a(Lcom/moonsworth/lunar/client/v/b/a/a/g$a;Ljava/util/function/Consumer;Ljava/util/UUID;Lcom/moonsworth/lunar/c/C/B;)V"),
      // the card renderer's cloth-preview switch (v.b.a.a.c.gH, W: the cloth simulation's GUI mode).
      "com/moonsworth/lunar/client/ui/osr/e/c/a", java.util.Set.of("com/moonsworth/lunar/client/v/b/a/a/c.gH(Z)V",
          "com/moonsworth/lunar/client/v/b/a/a/c.W(FF)V"),
      "com/moonsworth/lunar/client/ui/osr/e/c/c", java.util.Set.of("com/moonsworth/lunar/client/v/b/a/a/c.gH(Z)V",
          "com/moonsworth/lunar/client/v/b/a/a/c.W(FF)V"),
      "com/moonsworth/lunar/client/e/e/b/e", java.util.Set.of("com/moonsworth/lunar/client/e/e/a.tW()Lcom/moonsworth/lunar/c/C/B;",
          "com/moonsworth/lunar/client/e/e/b/e.a(Lcom/moonsworth/lunar/client/e/e/a;Lcom/moonsworth/lunar/c/f/h/g/c/g;)Z"));

  /** Random draws through either static type (a {@code ThreadLocalRandom} or a {@code Random}). */
  private static Map.Entry<String, String[]> random(String name, String desc, String ret) {
    return Map.entry(name + desc, new String[] {name, "(Ljava/util/Random;" + desc.substring(1)});
  }

  static byte[] rewrite(byte[] bytes) {
    return rewrite(bytes, CALLS);
  }

  /** For the bake's Minecraft classes: OptiFine's shader switch, and a cloak's texture (Lunar's LayerCape mixin). */
  static byte[] rewriteMinecraft(byte[] bytes) {
    return rewrite(bytes, Map.ofEntries(SHADERS, CLOAK_TEXTURE));
  }

  private static byte[] rewrite(byte[] bytes, Map<String, String[]> calls) {
    ClassReader reader = new ClassReader(bytes);
    ClassWriter writer = new ClassWriter(0);
    boolean[] changed = {false};
    java.util.Set<String> dropped = DROPPED.getOrDefault(reader.getClassName(), java.util.Set.of());
    reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
      @Override
      public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
        // Thread starts are only dropped in static initialisers (Lunar's cloth thread).
        boolean clinit = name.equals("<clinit>");
        return new MethodVisitor(Opcodes.ASM9, super.visitMethod(access, name, desc, signature, exceptions)) {
          @Override
          public void visitMethodInsn(int op, String owner, String n, String d, boolean itf) {
            if (dropped.contains(owner + "." + n + d)) {
              changed[0] = true;
              Type[] args = Type.getArgumentTypes(d);
              for (int i = args.length - 1; i >= 0; i--) super.visitInsn(args[i].getSize() == 2 ? Opcodes.POP2 : Opcodes.POP);
              if (op != Opcodes.INVOKESTATIC) super.visitInsn(Opcodes.POP);
              Type ret = Type.getReturnType(d);
              switch (ret.getSort()) {
                case Type.VOID -> {}
                case Type.OBJECT, Type.ARRAY -> super.visitInsn(Opcodes.ACONST_NULL);
                case Type.LONG -> super.visitInsn(Opcodes.LCONST_0);
                case Type.FLOAT -> super.visitInsn(Opcodes.FCONST_0);
                case Type.DOUBLE -> super.visitInsn(Opcodes.DCONST_0);
                default -> super.visitInsn(Opcodes.ICONST_0);
              }
              return;
            }
            String[] hook = calls.get(owner + "." + n + d);
            if (hook == null && (owner.equals("java/util/concurrent/ThreadLocalRandom") || owner.equals("java/util/Random"))
                && op == Opcodes.INVOKEVIRTUAL)
              hook = calls.get(n + d);
            if (hook != null && (!n.equals("start") || clinit)) {
              changed[0] = true;
              super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, hook[0], hook[1], false);
              if (hook.length > 2) super.visitTypeInsn(Opcodes.CHECKCAST, hook[2]);
              return;
            }
            super.visitMethodInsn(op, owner, n, d, itf);
          }
        };
      }
    }, 0);
    return changed[0] ? writer.toByteArray() : bytes;
  }
}
