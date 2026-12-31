package io.github.eschizoid.telescope.codegen;

import java.util.HashSet;
import java.util.Set;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.NestingKind;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.type.WildcardType;
import javax.lang.model.util.ElementFilter;

/**
 * Whether the class generated for a chain, in the package of the class declaring it, can name and
 * call everything it writes, asked once over the chain's whole walk before a line is written: each
 * class it reads or builds, at every depth, through properties, containers, type arguments and the
 * cases of sealed types. A class it reads must be one it can name; a class it builds must also be
 * one it can make: not an inner class, which needs an instance of the class around it, and with a
 * constructor or a {@code builder()} it can call. The first class that fails is the answer.
 */
final class Nameable {

  /** A class the generated class cannot name or make, why, and what helps. */
  record Hidden(TypeElement type, String why, String fix) {}

  private final ProcessingEnvironment env;
  private final String pkg;
  private final Set<String> seen = new HashSet<>();

  private Nameable(final ProcessingEnvironment env, final String pkg) {
    this.env = env;
    this.pkg = pkg;
  }

  /**
   * The first class a chain from {@code source} into {@code target}, whose class is generated in
   * {@code pkg}, reads or builds and cannot name or make; null where there is none.
   */
  static Hidden hidden(
    final ProcessingEnvironment env,
    final TypeElement source,
    final TypeElement target,
    final String pkg
  ) {
    final var walk = new Nameable(env, pkg);
    final var read = walk.visit(source.asType(), false, true);
    return read != null ? read : walk.visit(target.asType(), true, true);
  }

  /**
   * As {@link #hidden}, for an updater from {@code sent} into {@code held}: the generated class
   * reads the whole sent class, and names the held class and each held property a sent property of
   * its name is written into. A held property no sent one names is never written, so what its type
   * is matters not.
   */
  static Hidden hiddenInUpdate(
    final ProcessingEnvironment env,
    final TypeElement sent,
    final TypeElement held,
    final String pkg
  ) {
    final var walk = new Nameable(env, pkg);
    final var read = walk.visit(sent.asType(), false, true);
    if (read != null) return read;
    final var unnamed = walk.unnamed(held);
    if (unnamed != null) return unnamed;
    final var shadowed = walk.shadowed(held);
    if (shadowed != null) return shadowed;
    final var props = new MirrorProps(env.getTypeUtils(), env.getElementUtils());
    final var names = new HashSet<String>();
    for (final var property : props.properties(sent.asType())) names.add(property.name());
    for (final var property : props.properties(held.asType())) {
      if (!names.contains(property.name())) continue;
      final var written = walk.visit(property.member(), false, false);
      if (written != null) return written;
    }
    return null;
  }

  /**
   * The first class {@code type}, read or, where {@code built}, built, holds that the generated
   * class cannot name or make; {@code root} for a side of the chain itself, which the generated
   * class names raw.
   */
  private Hidden visit(final TypeMirror type, final boolean built, final boolean root) {
    if (type instanceof ArrayType array) return visit(array.getComponentType(), built, false);
    if (type instanceof WildcardType wildcard) {
      final var bound = wildcard.getExtendsBound() != null ? wildcard.getExtendsBound() : wildcard.getSuperBound();
      return bound == null ? null : visit(bound, built, false);
    }
    if (!(type instanceof DeclaredType declared) || !(declared.asElement() instanceof TypeElement element)) return null;
    // An inner class of a generic class is written with that class's type variable, which the
    // generated class has none of.
    if (!root) {
      for (
        var around = declared.getEnclosingType();
        around instanceof DeclaredType outer;
        around = outer.getEnclosingType()
      ) {
        if (outer.getTypeArguments().stream().anyMatch(TypeVariable.class::isInstance)) return new Hidden(
          element,
          "an inner class of the generic " + outer.asElement().getSimpleName(),
          "Make " + element.getSimpleName() + " static"
        );
      }
    }
    for (final var argument : declared.getTypeArguments()) {
      final var hidden = visit(argument, built, false);
      if (hidden != null) return hidden;
    }
    final var name = element.getQualifiedName().toString();
    if (jdk(name) || !seen.add(name + (built ? "+" : ""))) return null;
    final var unnamed = unnamed(element);
    if (unnamed != null) return unnamed;
    final var shadowed = shadowed(element);
    if (shadowed != null) return shadowed;
    if (built) {
      final var unmade = unmade(element);
      if (unmade != null) return unmade;
    }
    for (final var each : element.getPermittedSubclasses()) {
      final var hidden = visit(each, built, false);
      if (hidden != null) return hidden;
    }
    if (element.getKind() == ElementKind.ENUM) return null;
    for (final var property : new MirrorProps(env.getTypeUtils(), env.getElementUtils()).properties(declared)) {
      final var hidden = visit(property.member(), built, false);
      if (hidden != null) return hidden;
    }
    return null;
  }

  /**
   * Why {@code element}, or a class around it, cannot be named from the generated class, or null.
   */
  private Hidden unnamed(final TypeElement element) {
    for (Element at = element; at instanceof TypeElement each; at = each.getEnclosingElement()) {
      final var simple = each.getSimpleName().toString();
      if (each.getNestingKind() == NestingKind.LOCAL || each.getNestingKind() == NestingKind.ANONYMOUS) {
        return new Hidden(
          each,
          "a local class",
          "Declare " + simple + " as a member of a class, or in a file of its own"
        );
      }
      if (each.getModifiers().contains(Modifier.PRIVATE)) {
        return new Hidden(each, "private", "Make " + simple + " package-private");
      }
      if (!each.getModifiers().contains(Modifier.PUBLIC) && !samePackage(each) && !inInterface(each)) {
        return new Hidden(
          each,
          (each.getModifiers().contains(Modifier.PROTECTED) ? "protected" : "not public") +
            " outside the package " +
            shownPackage(),
          "Make " + simple + " public"
        );
      }
    }
    return null;
  }

  /**
   * Why the generated class cannot make {@code element}, a class it builds, or null: an inner class
   * needs an instance of the class around it, and a class needs a constructor or a {@code
   * builder()} the generated class can call.
   */
  private Hidden unmade(final TypeElement element) {
    final var simple = element.getSimpleName().toString();
    if (
      element.getKind() == ElementKind.CLASS &&
      element.getNestingKind() == NestingKind.MEMBER &&
      !element.getModifiers().contains(Modifier.STATIC)
    ) {
      return new Hidden(
        element,
        "an inner class, which needs an instance of the class around it",
        "Make " + simple + " static"
      );
    }
    if (
      element.getKind() == ElementKind.INTERFACE ||
      element.getKind() == ElementKind.ENUM ||
      element.getModifiers().contains(Modifier.ABSTRACT)
    ) return null;
    for (final var constructor : ElementFilter.constructorsIn(element.getEnclosedElements())) {
      if (callable(constructor)) return null;
    }
    for (final var method : ElementFilter.methodsIn(element.getEnclosedElements())) {
      if (
        method.getSimpleName().contentEquals("builder") &&
        method.getModifiers().contains(Modifier.STATIC) &&
        method.getParameters().isEmpty() &&
        callable(method)
      ) return null;
    }
    return new Hidden(
      element,
      "built by no constructor the generated class can call",
      "Make a constructor of " + simple + " public"
    );
  }

  /**
   * Why the generated class cannot write {@code element} by its full name, or null: a class of the
   * generated class's package named as the first part of that name, as a class {@code shop} in
   * package {@code shop}, takes the name before the package does.
   */
  private Hidden shadowed(final TypeElement element) {
    final var full = element.getQualifiedName().toString();
    final var dot = full.indexOf('.');
    if (dot < 0) return null;
    final var first = full.substring(0, dot);
    final var taking = env.getElementUtils().getTypeElement(pkg.isEmpty() ? first : pkg + "." + first);
    if (taking == null || taking.getQualifiedName().contentEquals(full.substring(0, dot))) return null;
    return new Hidden(
      element,
      "named in full through " +
        first +
        ", which the class " +
        taking.getQualifiedName() +
        " takes in " +
        shownPackage(),
      "Rename the class " + taking.getSimpleName()
    );
  }

  /** Whether the generated class can call {@code executable}. */
  private boolean callable(final ExecutableElement executable) {
    final var modifiers = executable.getModifiers();
    if (modifiers.contains(Modifier.PUBLIC)) return true;
    return !modifiers.contains(Modifier.PRIVATE) && samePackage(executable);
  }

  private boolean samePackage(final Element element) {
    return env.getElementUtils().getPackageOf(element).getQualifiedName().contentEquals(pkg);
  }

  /** Whether {@code element} is a member of an interface, which makes it public. */
  private static boolean inInterface(final TypeElement element) {
    return (element.getNestingKind() == NestingKind.MEMBER && element.getEnclosingElement().getKind().isInterface());
  }

  private String shownPackage() {
    return pkg.isEmpty() ? "the unnamed package" : pkg;
  }

  private static boolean jdk(final String name) {
    return name.startsWith("java.") || name.startsWith("javax.") || name.startsWith("jdk.") || name.startsWith("sun.");
  }
}
