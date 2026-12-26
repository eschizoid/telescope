package io.github.eschizoid.telescope.codegen;

import com.sun.source.tree.CompilationUnitTree;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Predicate;
import javax.lang.model.element.Element;
import javax.lang.model.element.NestingKind;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;

/**
 * The class a type name written in a compilation unit names, found in the order Java looks a simple
 * name up, for a tree nothing has typed yet: the member types of each enclosing class, inherited
 * ones included, from the innermost out; then the single-type imports; then the unit's own package;
 * then the on-demand imports and {@code java.lang}. A qualified name is looked up by its first
 * name, then by member types.
 *
 * <p>The answer is null wherever it is not certain: a level holding two classes of the name, a
 * field or a type parameter of the name in scope, which would make the name something other than a
 * class, an enclosing class declared in a method, whose local classes are in scope too, an import
 * naming no class this compilation has, or a module import.
 */
final class ScopedTypes {

  private ScopedTypes() {}

  /**
   * The class {@code name} names in {@code unit} where {@code enclosing} is the innermost class.
   */
  static TypeElement resolve(
    final Elements elements,
    final CompilationUnitTree unit,
    final String name,
    final TypeElement enclosing
  ) {
    if (enclosing == null || name.isEmpty()) return null;
    for (final var imported : unit.getImports()) if (imported.toString().startsWith("import module")) return null;
    final var names = name.split("\\.", -1);
    final var head = names[0];
    for (Element at = enclosing; at instanceof TypeElement type; at = type.getEnclosingElement()) {
      if (type.getNestingKind() == NestingKind.LOCAL || type.getNestingKind() == NestingKind.ANONYMOUS) return null;
      if (incomplete(type)) return null;
      for (final var parameter : type.getTypeParameters())
        if (parameter.getSimpleName().contentEquals(head)) return null;
      if (hasField(elements, type, head)) return null;
    }
    final var first = simple(elements, unit, head, enclosing);
    if (first.uncertain()) return null;
    if (first.type() == null) return names.length == 1 ? null : elements.getTypeElement(name);
    var found = first.type();
    for (var i = 1; i < names.length && found != null; i++) {
      final var members = memberTypes(elements, found, names[i]);
      found = members.size() == 1 ? members.iterator().next() : null;
    }
    return found;
  }

  /** What one simple name names: a class, none, or something not certain. */
  private record Lookup(TypeElement type, boolean uncertain) {
    static final Lookup NONE = new Lookup(null, false);
    static final Lookup UNCERTAIN = new Lookup(null, true);

    /** The one class of {@code found}, none, or uncertain where there are several. */
    static Lookup of(final Set<TypeElement> found) {
      if (found.size() > 1) return UNCERTAIN;
      return found.isEmpty() ? NONE : new Lookup(found.iterator().next(), false);
    }
  }

  private static Lookup simple(
    final Elements elements,
    final CompilationUnitTree unit,
    final String head,
    final TypeElement enclosing
  ) {
    for (Element at = enclosing; at instanceof TypeElement type; at = type.getEnclosingElement()) {
      final var members = Lookup.of(memberTypes(elements, type, head));
      if (members != Lookup.NONE) return members;
    }
    final var single = new LinkedHashSet<TypeElement>();
    final var onDemand = new LinkedHashSet<TypeElement>();
    for (final var imported : unit.getImports()) {
      final var text = imported.getQualifiedIdentifier().toString();
      final var dot = text.lastIndexOf('.');
      if (dot < 0) return Lookup.UNCERTAIN;
      final var owner = text.substring(0, dot);
      final var last = text.substring(dot + 1);
      final var ownerType = elements.getTypeElement(owner);
      if (imported.isStatic()) {
        if (ownerType == null) return Lookup.UNCERTAIN;
        if (!last.equals("*") && !last.equals(head)) continue;
        // A static import of a field of the name makes the name a variable where it is in scope.
        if (hasField(elements, ownerType, head)) return Lookup.UNCERTAIN;
        (last.equals("*") ? onDemand : single).addAll(memberTypes(elements, ownerType, head));
      } else if (last.equals(head)) {
        final var type = elements.getTypeElement(text);
        if (type == null) return Lookup.UNCERTAIN;
        single.add(type);
      } else if (last.equals("*")) {
        if (ownerType != null) onDemand.addAll(memberTypes(elements, ownerType, head));
        else if (elements.getPackageElement(owner) == null) return Lookup.UNCERTAIN;
        else {
          final var member = elements.getTypeElement(owner + "." + head);
          if (member != null) onDemand.add(member);
        }
      }
    }
    final var imported = Lookup.of(single);
    if (imported != Lookup.NONE) return imported;
    final var pkg = unit.getPackageName() == null ? "" : unit.getPackageName().toString();
    final var own = elements.getTypeElement(pkg.isEmpty() ? head : pkg + "." + head);
    if (own != null) return new Lookup(own, false);
    final var lang = elements.getTypeElement("java.lang." + head);
    if (lang != null) onDemand.add(lang);
    return Lookup.of(onDemand);
  }

  /**
   * Whether a supertype of {@code type}, at any depth, is a class the compilation does not have
   * yet, as one a later processing round writes: the members {@code type} inherits are not all
   * known.
   */
  static boolean incomplete(final TypeElement type) {
    return missing(type) != null;
  }

  /**
   * The first supertype of {@code type}, at any depth, that the compilation does not have, with the
   * class declaring it, or null where every one is known ({@link #incomplete}).
   */
  static Missing missing(final TypeElement type) {
    return missing(type, declaring -> true);
  }

  /**
   * The first supertype of {@code type}, at any depth, that the compilation does not have and that
   * a class {@code declaredBy} accepts declares, with that class, or null where there is none.
   */
  static Missing missing(final TypeElement type, final Predicate<TypeElement> declaredBy) {
    final var seen = new HashSet<TypeElement>();
    final var pending = new ArrayDeque<TypeElement>();
    pending.add(type);
    while (!pending.isEmpty()) {
      final var next = pending.poll();
      if (!seen.add(next)) continue;
      final var supertypes = new ArrayList<TypeMirror>(next.getInterfaces());
      supertypes.add(next.getSuperclass());
      for (final var supertype : supertypes) {
        if (supertype.getKind() == TypeKind.ERROR) {
          if (declaredBy.test(next)) return new Missing(next, supertype);
          continue;
        }
        if (supertype instanceof DeclaredType declared && declared.asElement() instanceof TypeElement element) {
          pending.add(element);
        }
      }
    }
    return null;
  }

  /** A supertype the compilation does not have, and the class that declares it. */
  record Missing(TypeElement declaring, TypeMirror supertype) {}

  /** The member types of {@code type} named {@code name}, inherited ones included. */
  private static Set<TypeElement> memberTypes(final Elements elements, final TypeElement type, final String name) {
    final var found = new LinkedHashSet<TypeElement>();
    for (final var member : ElementFilter.typesIn(elements.getAllMembers(type))) {
      if (member.getSimpleName().contentEquals(name)) found.add(member);
    }
    return found;
  }

  /** Whether {@code type} has a field named {@code name}, an inherited one included. */
  private static boolean hasField(final Elements elements, final TypeElement type, final String name) {
    for (final var field : ElementFilter.fieldsIn(elements.getAllMembers(type))) {
      if (field.getSimpleName().contentEquals(name)) return true;
    }
    return false;
  }
}
