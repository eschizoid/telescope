package io.github.eschizoid.telescope.internal;

/**
 * One-time detection of whether the substrate is executing inside a GraalVM native image, read once
 * at class-init and folded by the JIT into a constant.
 *
 * <p>The runtime accessor builders in {@link Records} / {@link Beans} default to {@link
 * java.lang.invoke.LambdaMetafactory}, which synthesizes a class per accessor — the fastest JVM
 * dispatch shape, but native-image's closed world forbids defining a class at run time. When {@link
 * #IN_IMAGE} is true those builders take the class-definition-free {@link
 * java.lang.invoke.MethodHandle} closure path instead (the same shape {@code Records.buildCtorFn}
 * already uses for the canonical constructor). The check is a JDK system property, so this carries
 * no dependency on {@code org.graalvm.nativeimage}: {@code org.graalvm.nativeimage.imagecode} is
 * set to {@code buildtime} / {@code runtime} inside an image and absent on a stock JVM.
 */
public final class NativeImage {

  /** True when running inside a GraalVM native image (build-time analysis or the final binary). */
  public static final boolean IN_IMAGE = System.getProperty("org.graalvm.nativeimage.imagecode") != null;

  private NativeImage() {}

  /**
   * Refuses {@code type} inside an image where it shows no constructor, method or field, as a class
   * the image did not register for reflection shows: every class javac compiles declares a
   * constructor, so such a class would read as one with no properties. A class of the JDK, an
   * interface, an array and a primitive are let through.
   *
   * @throws IllegalStateException naming the class and the registration that lets it be read
   */
  public static void requireRegistered(final Class<?> type) {
    if (!readable(type)) throw new IllegalStateException(unregistered(type.getName()));
  }

  /**
   * Whether the members of {@code type} can be read: always outside an image, and inside one unless
   * it shows no constructor, method or field, as {@link #requireRegistered} refuses.
   */
  public static boolean readable(final Class<?> type) {
    if (!IN_IMAGE || type.isInterface() || type.isArray() || type.isPrimitive()) return true;
    final var module = type.getModule();
    if (module.isNamed() && (module.getName().startsWith("java.") || module.getName().startsWith("jdk."))) return true;
    return (
      type.getDeclaredConstructors().length > 0 ||
      type.getDeclaredMethods().length > 0 ||
      type.getDeclaredFields().length > 0
    );
  }

  /** Why the class {@code name} cannot be read in an image, and the registration that lets it. */
  static String unregistered(final String name) {
    return (
      "Cannot read " +
      name +
      " in a native image: it shows no member, as a class not registered for reflection shows, so its" +
      " properties cannot be read and it cannot be built. Register " +
      name +
      " for reflection, in a META-INF/native-image reflect-config.json holding [{\"name\": \"" +
      name +
      "\", \"allDeclaredConstructors\": true, \"allDeclaredMethods\": true, \"allDeclaredFields\": true}]." +
      " telescope-codegen writes this for every class the chains and updaters it compiles open or name."
    );
  }
}
