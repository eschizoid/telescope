package io.github.eschizoid.telescope.codegen;

import io.github.eschizoid.telescope.internal.pairing.PairingRules;
import io.github.eschizoid.telescope.internal.pairing.Property;
import io.github.eschizoid.telescope.internal.pairing.PropertyNames;
import io.github.eschizoid.telescope.internal.pairing.PropertySystem;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.ExecutableType;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.PrimitiveType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.type.WildcardType;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;

/**
 * The {@code javax.lang.model} world's {@link PropertySystem}: type handles are {@link TypeMirror},
 * class handles are non-parameterized declared types (or primitives, matching the reflection
 * world's {@code Class} handles). {@link #copyAllocability} decides an interface or abstract class
 * through the shared allocation table, as the reflection world does, and reports {@code UNKNOWN}
 * for a concrete class, whose constructor compile time does not probe; how that uncertainty
 * resolves is the shared rules' policy, not this adapter's.
 */
final class MirrorProps implements PropertySystem<TypeMirror> {

  private final Types types;
  private final Elements elements;

  MirrorProps(final Types types, final Elements elements) {
    this.types = types;
    this.elements = elements;
  }

  /** The type {@code Object}. */
  TypeMirror objectType() {
    return elements.getTypeElement("java.lang.Object").asType();
  }

  @Override
  public boolean sameType(final TypeMirror a, final TypeMirror b) {
    return sameType(types, a, b);
  }

  /**
   * Type identity as {@link PropertySystem#sameType} defines it. {@link Types#isSameType} answers
   * false whenever either argument is a wildcard, a wildcard and itself included, so a wildcard is
   * compared here by its bounds and everything else is left to it.
   */
  static boolean sameType(final Types types, final TypeMirror a, final TypeMirror b) {
    if (a instanceof WildcardType wa && b instanceof WildcardType wb) {
      return (
        sameBound(types, writtenUpperBound(wa), writtenUpperBound(wb)) &&
        sameBound(types, wa.getSuperBound(), wb.getSuperBound())
      );
    }
    return types.isSameType(a, b);
  }

  /**
   * A wildcard's upper bound, or null where it bounds nothing narrower than {@code Object}: {@code
   * ?} and {@code ? extends Object} admit the same types.
   */
  private static TypeMirror writtenUpperBound(final WildcardType wildcard) {
    final var bound = wildcard.getExtendsBound();
    final var isObject =
      bound instanceof DeclaredType declared &&
      ((TypeElement) declared.asElement()).getQualifiedName().contentEquals("java.lang.Object");
    return isObject ? null : bound;
  }

  private static boolean sameBound(final Types types, final TypeMirror a, final TypeMirror b) {
    return a == null ? b == null : b != null && sameType(types, a, b);
  }

  @Override
  public boolean isAssignable(final TypeMirror from, final TypeMirror to) {
    return types.isAssignable(from, to);
  }

  @Override
  public boolean isWildcard(final TypeMirror t) {
    return t.getKind() == TypeKind.WILDCARD;
  }

  @Override
  public TypeMirror enclosingType(final TypeMirror t) {
    if (!(t instanceof DeclaredType declared)) return null;
    final var enclosing = declared.getEnclosingType();
    return enclosing instanceof DeclaredType ? enclosing : null;
  }

  @Override
  public TypeMirror componentType(final TypeMirror t) {
    return t instanceof ArrayType array ? array.getComponentType() : null;
  }

  @Override
  public TypeMirror upperBound(final TypeMirror t) {
    if (!(t instanceof WildcardType wildcard) || wildcard.getExtendsBound() == null) return null;
    final var upper = wildcard.getExtendsBound();
    return types.erasure(upper).toString().equals("java.lang.Object") ? null : upper;
  }

  @Override
  public TypeMirror lowerBound(final TypeMirror t) {
    return t instanceof WildcardType wildcard ? wildcard.getSuperBound() : null;
  }

  @Override
  public boolean isClassType(final TypeMirror t) {
    // Arrays count: in the reflection world an array is a Class instance, and the container-view
    // map-key gate relies on the two worlds agreeing.
    if (t.getKind().isPrimitive() || t.getKind() == TypeKind.ARRAY) return true;
    return t instanceof DeclaredType dt && dt.getTypeArguments().isEmpty();
  }

  @Override
  public boolean isPrimitive(final TypeMirror t) {
    return t.getKind().isPrimitive();
  }

  @Override
  public TypeMirror boxed(final TypeMirror t) {
    return t instanceof PrimitiveType pt ? types.boxedClass(pt).asType() : t;
  }

  @Override
  public boolean isRecordType(final TypeMirror t) {
    return t instanceof DeclaredType dt && dt.asElement().getKind() == ElementKind.RECORD;
  }

  @Override
  public boolean isArrayType(final TypeMirror t) {
    return t.getKind() == TypeKind.ARRAY;
  }

  @Override
  public boolean isEnumType(final TypeMirror t) {
    return t instanceof DeclaredType dt && dt.asElement().getKind() == ElementKind.ENUM;
  }

  @Override
  public List<String> enumConstants(final TypeMirror t) {
    if (!isEnumType(t)) return List.of();
    return ((DeclaredType) t).asElement()
      .getEnclosedElements()
      .stream()
      .filter(e -> e.getKind() == ElementKind.ENUM_CONSTANT)
      .map(e -> e.getSimpleName().toString())
      .toList();
  }

  @Override
  public boolean isInterfaceType(final TypeMirror t) {
    return t instanceof DeclaredType dt && dt.asElement().getKind().isInterface();
  }

  @Override
  public String interfaceGetter(final TypeMirror t, final String property) {
    if (!(t instanceof DeclaredType dt) || !dt.asElement().getKind().isInterface() || property.isEmpty()) return null;
    final var capitalised = Character.toUpperCase(property.charAt(0)) + property.substring(1);
    for (final var name : List.of("get" + capitalised, "is" + capitalised, property)) {
      for (final var method : ElementFilter.methodsIn(elements.getAllMembers((TypeElement) dt.asElement()))) {
        if (
          method.getSimpleName().contentEquals(name) &&
          method.getParameters().isEmpty() &&
          method.getReturnType().getKind() != TypeKind.VOID &&
          !method.getModifiers().contains(Modifier.STATIC) &&
          !method.getModifiers().contains(Modifier.PRIVATE)
        ) return name;
      }
    }
    return null;
  }

  @Override
  public boolean mapsEach(final TypeMirror t, final TypeMirror into) {
    final var owner = elementOf(types.erasure(t));
    final var made = elementOf(types.erasure(into));
    if (owner == null || made == null) return false;
    for (final var method : ElementFilter.methodsIn(elements.getAllMembers(owner))) {
      if (
        method.getSimpleName().contentEquals("map") &&
        method.getModifiers().contains(Modifier.PUBLIC) &&
        !method.getModifiers().contains(Modifier.STATIC) &&
        method.getParameters().size() == 1 &&
        types.erasure(method.getParameters().getFirst().asType()).toString().equals("java.util.function.Function") &&
        types.isAssignable(types.erasure(method.getReturnType()), types.erasure(made.asType()))
      ) return true;
    }
    return false;
  }

  @Override
  public boolean isSealedInterfaceType(final TypeMirror t) {
    final var element = elementOf(types.erasure(t));
    return element != null && element.getKind().isInterface() && element.getModifiers().contains(Modifier.SEALED);
  }

  @Override
  public boolean isSealedType(final TypeMirror t) {
    final var element = elementOf(types.erasure(t));
    return element != null && element.getModifiers().contains(Modifier.SEALED);
  }

  @Override
  public boolean isExtendable(final TypeMirror t) {
    final var element = elementOf(types.erasure(t));
    return element != null && element.getKind() != ElementKind.ENUM && !element.getModifiers().contains(Modifier.FINAL);
  }

  @Override
  public boolean isAbstractType(final TypeMirror t) {
    final var element = elementOf(types.erasure(t));
    return element != null && (element.getKind().isInterface() || element.getModifiers().contains(Modifier.ABSTRACT));
  }

  @Override
  public boolean isImplementedBy(final TypeMirror t, final String className) {
    final var impl = elements.getTypeElement(className.replace('$', '.'));
    return impl != null && types.isAssignable(types.erasure(impl.asType()), types.erasure(t));
  }

  @Override
  public Access noArgConstructorAccess(final TypeMirror t) {
    final var element = elementOf(types.erasure(t));
    if (element == null || isAbstractType(t)) return Access.NONE;
    for (final var ctor : ElementFilter.constructorsIn(element.getEnclosedElements())) {
      if (!ctor.getParameters().isEmpty()) continue;
      final var modifiers = ctor.getModifiers();
      if (modifiers.contains(Modifier.PUBLIC)) return Access.PUBLIC;
      return modifiers.contains(Modifier.PRIVATE) ? Access.PRIVATE : Access.PACKAGE;
    }
    return Access.NONE;
  }

  @Override
  public TypeMirror typeNamed(final String binaryName) {
    final var element = elements.getTypeElement(binaryName.replace('$', '.'));
    return element == null ? null : element.asType();
  }

  @Override
  public boolean hasPublicConstructorAccepting(final TypeMirror t, final TypeMirror argument) {
    final var element = elementOf(types.erasure(t));
    if (element == null) return false;
    for (final var ctor : ElementFilter.constructorsIn(element.getEnclosedElements())) {
      if (!ctor.getModifiers().contains(Modifier.PUBLIC) || ctor.getParameters().size() != 1) continue;
      if (types.isAssignable(types.erasure(argument), types.erasure(ctor.getParameters().getFirst().asType()))) {
        return true;
      }
    }
    return false;
  }

  @Override
  public String packageName(final TypeMirror t) {
    final var element = elementOf(types.erasure(t));
    return element == null ? "" : elements.getPackageOf(element).getQualifiedName().toString();
  }

  @Override
  public boolean isSubtypeOf(final TypeMirror t, final WellKnown wellKnown) {
    final var target = elements.getTypeElement(fqnOf(wellKnown));
    if (target == null) return false;
    if (t.getKind().isPrimitive()) return false;
    return types.isAssignable(types.erasure(t), types.erasure(target.asType()));
  }

  @Override
  public boolean mentionsTypeVariable(final TypeMirror t) {
    return typeVariableIn(t);
  }

  /** {@link PropertySystem#mentionsTypeVariable}, for callers that hold no adapter. */
  static boolean typeVariableIn(final TypeMirror t) {
    if (t == null) return false;
    if (t instanceof TypeVariable) return true;
    if (t instanceof ArrayType array) return typeVariableIn(array.getComponentType());
    if (t instanceof WildcardType wildcard) {
      return typeVariableIn(wildcard.getExtendsBound()) || typeVariableIn(wildcard.getSuperBound());
    }
    if (!(t instanceof DeclaredType declared)) return false;
    if (typeVariableIn(declared.getEnclosingType())) return true;
    return declared.getTypeArguments().stream().anyMatch(MirrorProps::typeVariableIn);
  }

  @Override
  public List<TypeMirror> typeArguments(final TypeMirror t) {
    return t instanceof DeclaredType dt ? List.copyOf(dt.getTypeArguments()) : List.of();
  }

  @Override
  public List<TypeMirror> typeArgumentsAs(final TypeMirror t, final WellKnown supertype) {
    final var target = elements.getTypeElement(fqnOf(supertype));
    if (target == null || !(t instanceof DeclaredType dt)) return List.of();
    if (dt.asElement().equals(target)) return List.copyOf(dt.getTypeArguments());
    for (final var parent : types.directSupertypes(t)) {
      if (isSubtypeOf(parent, supertype)) return typeArgumentsAs(parent, supertype);
    }
    return List.of();
  }

  @Override
  public TypeMirror rawType(final TypeMirror t) {
    return types.erasure(t);
  }

  @Override
  public TypeMirror erasure(final TypeMirror t) {
    return types.erasure(t);
  }

  @Override
  public boolean isTypeVariable(final TypeMirror t) {
    return t instanceof TypeVariable;
  }

  @Override
  public List<TypeMirror> typeParameters(final TypeMirror t) {
    final var element = elementOf(types.erasure(t));
    if (element == null) return List.of();
    return element.getTypeParameters().stream().map(Element::asType).toList();
  }

  @Override
  public List<TypeMirror> typeParametersInUse(final TypeMirror t) {
    final var element = elementOf(types.erasure(t));
    if (element == null || element.getTypeParameters().isEmpty()) return List.of();
    final var self = (DeclaredType) element.asType();
    final var members = new ArrayList<TypeMirror>();
    if (element.getKind() == ElementKind.RECORD) {
      for (final var component : element.getRecordComponents()) members.add(component.asType());
    } else {
      for (final var method : ElementFilter.methodsIn(elements.getAllMembers(element))) {
        if (
          !method.getModifiers().contains(Modifier.PUBLIC) || method.getModifiers().contains(Modifier.STATIC)
        ) continue;
        if (((TypeElement) method.getEnclosingElement()).getQualifiedName().contentEquals("java.lang.Object")) continue;
        final var member = (ExecutableType) types.asMemberOf(self, method);
        if (member.getParameterTypes().isEmpty() && member.getReturnType().getKind() != TypeKind.VOID) {
          members.add(member.getReturnType());
        } else if (member.getParameterTypes().size() == 1) {
          members.add(member.getParameterTypes().getFirst());
        }
      }
    }
    return element
      .getTypeParameters()
      .stream()
      .map(Element::asType)
      .filter(variable -> members.stream().anyMatch(member -> mentionsVariable(member, variable)))
      .toList();
  }

  /** Whether {@code type} names {@code variable} anywhere inside it. */
  static boolean mentionsVariable(final TypeMirror type, final TypeMirror variable) {
    return switch (type) {
      case TypeVariable named -> named.asElement().equals(((TypeVariable) variable).asElement());
      case ArrayType array -> mentionsVariable(array.getComponentType(), variable);
      case WildcardType wildcard -> ((wildcard.getExtendsBound() != null &&
          mentionsVariable(wildcard.getExtendsBound(), variable)) ||
        (wildcard.getSuperBound() != null && mentionsVariable(wildcard.getSuperBound(), variable)));
      case DeclaredType declared -> (declared
          .getTypeArguments()
          .stream()
          .anyMatch(argument -> mentionsVariable(argument, variable)) ||
        mentionsVariable(declared.getEnclosingType(), variable));
      default -> false;
    };
  }

  @Override
  public List<TypeMirror> upperBounds(final TypeMirror t) {
    if (!(t instanceof TypeVariable variable)) return List.of();
    final var upper = variable.getUpperBound();
    return upper instanceof IntersectionType intersection ? List.copyOf(intersection.getBounds()) : List.of(upper);
  }

  @Override
  public List<TypeMirror> permittedSubclasses(final TypeMirror t) {
    final var element = elementOf(types.erasure(t));
    if (element == null) return List.of();
    return element.getPermittedSubclasses().stream().map(types::erasure).toList();
  }

  @Override
  public List<TypeMirror> declaredArgumentsAs(final TypeMirror t, final TypeMirror supertype) {
    final var element = elementOf(types.erasure(t));
    final var target = elementOf(types.erasure(supertype));
    if (element == null || target == null) return List.of();
    return argumentsGivenTo((DeclaredType) element.asType(), target);
  }

  /** The arguments {@code type}, or the supertype it reaches {@code target} through, gives it. */
  private List<TypeMirror> argumentsGivenTo(final DeclaredType type, final TypeElement target) {
    if (type.asElement().equals(target)) return List.copyOf(type.getTypeArguments());
    final var erasedTarget = types.erasure(target.asType());
    for (final var parent : types.directSupertypes(type)) {
      if (types.isSubtype(types.erasure(parent), erasedTarget)) return argumentsGivenTo((DeclaredType) parent, target);
    }
    return List.of();
  }

  @Override
  public TypeMirror substitute(
    final TypeMirror type,
    final List<TypeMirror> variables,
    final List<TypeMirror> replacements
  ) {
    if (type == null) return null;
    return switch (type) {
      case TypeVariable variable -> {
        for (int i = 0; i < variables.size() && i < replacements.size(); i++) {
          if (types.isSameType(variable, variables.get(i))) yield replacements.get(i);
        }
        yield variable;
      }
      case ArrayType array -> types.getArrayType(substitute(array.getComponentType(), variables, replacements));
      case WildcardType wildcard -> types.getWildcardType(
        substitute(wildcard.getExtendsBound(), variables, replacements),
        substitute(wildcard.getSuperBound(), variables, replacements)
      );
      case DeclaredType declared -> {
        final var element = (TypeElement) declared.asElement();
        final var arguments = declared
          .getTypeArguments()
          .stream()
          .map(argument -> substitute(argument, variables, replacements))
          .toArray(TypeMirror[]::new);
        yield declared.getEnclosingType() instanceof DeclaredType enclosing
          ? types.getDeclaredType((DeclaredType) substitute(enclosing, variables, replacements), element, arguments)
          : types.getDeclaredType(element, arguments);
      }
      default -> type;
    };
  }

  @Override
  public Allocability copyAllocability(final TypeMirror src, final TypeMirror tgt) {
    final var srcAnswer = copyAllocability(src);
    final var tgtAnswer = copyAllocability(tgt);
    if (srcAnswer == Allocability.NOT_ALLOCABLE || tgtAnswer == Allocability.NOT_ALLOCABLE) {
      return Allocability.NOT_ALLOCABLE;
    }
    return srcAnswer == Allocability.ALLOCABLE && tgtAnswer == Allocability.ALLOCABLE
      ? Allocability.ALLOCABLE
      : Allocability.UNKNOWN;
  }

  /**
   * One side's answer. An interface or abstract class is decided here, exactly as the reflection
   * world decides it: through the default implementation the shared table names for it, or not at
   * all. A concrete class is left unknown, because whether its constructor can be reached is a
   * question the generated code's own allocation checks answer.
   */
  private Allocability copyAllocability(final TypeMirror side) {
    // A copy pairs two classes the spec has already found to be collections or maps.
    final var element = ((DeclaredType) side).asElement();
    final var abstractType = element.getKind().isInterface() || element.getModifiers().contains(Modifier.ABSTRACT);
    if (!abstractType) return Allocability.UNKNOWN;
    return new PairingRules<TypeMirror>(this).hasDefaultImplementation(side)
      ? Allocability.ALLOCABLE
      : Allocability.NOT_ALLOCABLE;
  }

  @Override
  public List<TypeMirror> supertypes(final TypeMirror t) {
    final var element = elementOf(types.erasure(t));
    if (element == null) return List.of();
    final var supertypes = new ArrayList<TypeMirror>();
    if (element.getSuperclass().getKind() == TypeKind.DECLARED) supertypes.add(element.getSuperclass());
    supertypes.addAll(element.getInterfaces());
    return supertypes;
  }

  @Override
  public String simpleName(final TypeMirror t) {
    // An array is named as the runtime names it, by its component's simple name.
    if (t instanceof ArrayType array) return simpleName(array.getComponentType()) + "[]";
    final var element = elementOf(types.erasure(t));
    return element == null ? t.toString() : element.getSimpleName().toString();
  }

  @Override
  public List<Property<TypeMirror>> properties(final TypeMirror t) {
    final var element = elementOf(types.erasure(t));
    if (element == null || element.getKind().isInterface()) return List.of();
    final var members = propertyTypes((DeclaredType) element.asType(), element);
    final var declared = propertyTypes(null, element);
    final var properties = new ArrayList<Property<TypeMirror>>(members.size());
    final var readers = element.getKind() == ElementKind.RECORD ? Map.<String, String>of() : readerNames(element);
    for (final var entry : members.entrySet()) {
      properties.add(
        new Property<>(
          entry.getKey(),
          entry.getValue(),
          declared.get(entry.getKey()),
          readers.getOrDefault(entry.getKey(), entry.getKey())
        )
      );
    }
    return properties;
  }

  /**
   * The getter's name for each bean property of {@code element}, the first found as the runtime
   * finds it.
   */
  private Map<String, String> readerNames(final TypeElement element) {
    final var readers = new LinkedHashMap<String, String>();
    for (final var method : ElementFilter.methodsIn(elements.getAllMembers(element))) {
      if (!method.getParameters().isEmpty() || method.getModifiers().contains(Modifier.STATIC)) continue;
      final var name = method.getSimpleName().toString();
      final var afterGet = PropertyNames.afterGet(name);
      if (afterGet != null && method.getReturnType().getKind() != TypeKind.VOID) readers.put(afterGet, name);
    }
    for (final var method : ElementFilter.methodsIn(elements.getAllMembers(element))) {
      if (!method.getParameters().isEmpty() || method.getModifiers().contains(Modifier.STATIC)) continue;
      final var name = method.getSimpleName().toString();
      final var afterIs = PropertyNames.afterIs(name);
      if (afterIs != null && booleanReturn(method)) readers.putIfAbsent(afterIs, name);
    }
    return readers;
  }

  @Override
  public List<Property<TypeMirror>> interfaceReaders(final TypeMirror t) {
    final var element = elementOf(types.erasure(t));
    if (element == null || !element.getKind().isInterface()) return List.of();
    final var readers = new ArrayList<Property<TypeMirror>>();
    for (final var method : ElementFilter.methodsIn(elements.getAllMembers(element))) {
      if (!method.getModifiers().contains(Modifier.ABSTRACT) || !method.getParameters().isEmpty()) continue;
      if (method.getReturnType().getKind() == TypeKind.VOID) continue;
      if (!((TypeElement) method.getEnclosingElement()).getKind().isInterface()) continue;
      final var name = method.getSimpleName().toString();
      final var type =
        t instanceof DeclaredType declared
          ? ((ExecutableType) types.asMemberOf(declared, method)).getReturnType()
          : method.getReturnType();
      readers.add(
        new Property<>(PropertyNames.readerProperty(name, booleanReturn(method)), type, method.getReturnType(), name)
      );
    }
    return readers;
  }

  @Override
  public List<String> unseenReaders(final TypeMirror t) {
    final var element = elementOf(types.erasure(t));
    if (element == null || element.getKind().isInterface()) return List.of();
    final var unseen = new ArrayList<String>();
    for (final var field : ElementFilter.fieldsIn(elements.getAllMembers(element))) {
      if (field.getModifiers().contains(Modifier.STATIC) || !field.getModifiers().contains(Modifier.PUBLIC)) continue;
      unseen.add(field.getSimpleName().toString());
    }
    // A record's properties are its components, so any other method of its, a getX among them,
    // is unseen; a class's getters are its properties.
    final var record = element.getKind() == ElementKind.RECORD;
    final var components = new HashSet<String>();
    for (final var component : element.getRecordComponents()) components.add(component.getSimpleName().toString());
    for (final var method : ElementFilter.methodsIn(elements.getAllMembers(element))) {
      if (!method.getModifiers().contains(Modifier.PUBLIC) || method.getModifiers().contains(Modifier.STATIC)) continue;
      if (!method.getParameters().isEmpty() || method.getReturnType().getKind() == TypeKind.VOID) continue;
      final var owner = (TypeElement) method.getEnclosingElement();
      if (elements.getPackageOf(owner).getQualifiedName().toString().startsWith("java.")) continue;
      final var name = method.getSimpleName().toString();
      // Object's own, which a record declares again, read no property.
      if (name.equals("toString") || name.equals("hashCode")) continue;
      // A record's method named as a getter looks like data it does not hold; any other computes.
      final var getterNamed = PropertyNames.afterGet(name) != null || PropertyNames.afterIs(name) != null;
      if (record ? components.contains(name) || !getterNamed : getterNamed) continue;
      unseen.add(name + "()");
    }
    return unseen;
  }

  /**
   * The properties of a record (components, in declaration order) or a bean (public zero-arg {@code
   * getX} / {@code isX} getters, skipping those declared in a platform module and the {@code class}
   * pseudo-property, as the runtime's getter scan does), each typed as a member of {@code
   * declared}, or as its accessor declares it when {@code declared} is null.
   */
  Map<String, TypeMirror> propertyTypes(final DeclaredType declared, final TypeElement element) {
    final var result = new LinkedHashMap<String, TypeMirror>();
    if (element.getKind() == ElementKind.RECORD) {
      for (final var component : element.getRecordComponents()) {
        final var accessor = component.getAccessor();
        final var memberType =
          declared == null
            ? accessor.getReturnType()
            : ((ExecutableType) types.asMemberOf(declared, accessor)).getReturnType();
        result.put(component.getSimpleName().toString(), memberType);
      }
      return result;
    }
    for (final var member : elements.getAllMembers(element)) {
      if (!(member instanceof ExecutableElement method)) continue;
      if (!method.getParameters().isEmpty()) continue;
      if (!method.getModifiers().contains(Modifier.PUBLIC) || method.getModifiers().contains(Modifier.STATIC)) continue;
      final var declaringType = (TypeElement) method.getEnclosingElement();
      // Skip platform supertypes by MODULE name, exactly like the runtime getter scan — a package
      // prefix would miss javax.* packages living inside java.* modules (java.sql, java.naming, …).
      final var declaringModule = elements.getModuleOf(declaringType);
      if (declaringModule != null && !declaringModule.isUnnamed()) {
        final var moduleName = declaringModule.getQualifiedName().toString();
        if (moduleName.startsWith("java.") || moduleName.startsWith("jdk.")) continue;
      }
      final var rawName = method.getSimpleName().toString();
      final var afterGet = PropertyNames.afterGet(rawName);
      final var afterIs = PropertyNames.afterIs(rawName);
      final String prop;
      if (afterGet != null && method.getReturnType().getKind() != TypeKind.VOID) prop = afterGet;
      else if (afterIs != null && booleanReturn(method)) prop = afterIs;
      else continue;
      if ("class".equals(prop) || result.containsKey(prop)) continue;
      final var memberType =
        declared == null
          ? method.getReturnType()
          : ((ExecutableType) types.asMemberOf(declared, method)).getReturnType();
      result.put(prop, memberType);
    }
    return result;
  }

  private static boolean booleanReturn(final ExecutableElement method) {
    final var rt = method.getReturnType();
    return rt.getKind() == TypeKind.BOOLEAN || "java.lang.Boolean".equals(rt.toString());
  }

  /**
   * {@code t} spelled as {@code Type#getTypeName} spells the reflected type: a class by its binary
   * name, a nested one joined to its enclosing class by {@code $}; type arguments separated by a
   * comma and a space; a member of a class whose enclosing types give arguments at any level after
   * its enclosing type, so spelled, and a {@code $}; an array as its component and {@code []}; a
   * primitive by its keyword; a variable by its name; and a wildcard as {@code ?}, {@code ? extends
   * B} or {@code ? super B}, where a bound of {@code Object} reads as {@code ?}. Type-use
   * annotations, which a reflected type's name never carries, are left out. A type of any other
   * kind is spelled as the compiler spells it.
   */
  @Override
  public String typeName(final TypeMirror t) {
    return switch (t) {
      case PrimitiveType primitive -> primitive.getKind().name().toLowerCase(Locale.ROOT);
      case ArrayType array -> typeName(array.getComponentType()) + "[]";
      case TypeVariable variable -> variable.asElement().getSimpleName().toString();
      case WildcardType wildcard -> {
        if (wildcard.getSuperBound() != null) yield "? super " + typeName(wildcard.getSuperBound());
        final var upper = writtenUpperBound(wildcard);
        yield upper == null ? "?" : "? extends " + typeName(upper);
      }
      case DeclaredType declared -> {
        final var element = (TypeElement) declared.asElement();
        final var enclosing = declared.getEnclosingType();
        final var owner =
          enclosing instanceof DeclaredType outer && givesArguments(outer)
            ? typeName(outer) + "$" + element.getSimpleName()
            : elements.getBinaryName(element).toString();
        final var arguments = declared.getTypeArguments();
        yield arguments.isEmpty()
          ? owner
          : owner + "<" + String.join(", ", arguments.stream().map(this::typeName).toList()) + ">";
      }
      default -> t.toString();
    };
  }

  /** Whether {@code type}, or a type it is a member of at any level, is given type arguments. */
  private static boolean givesArguments(final DeclaredType type) {
    for (TypeMirror level = type; level instanceof DeclaredType declared; level = declared.getEnclosingType()) {
      if (!declared.getTypeArguments().isEmpty()) return true;
    }
    return false;
  }

  @Override
  public String sourceName(final TypeMirror t) {
    final var element = elementOf(types.erasure(t));
    return element == null ? t.toString() : element.getQualifiedName().toString();
  }

  @Override
  public TypeMirror comparatorParameter(final TypeMirror impl, final List<TypeMirror> arguments) {
    final var implEl = elementOf(types.erasure(impl));
    final var comparator = elements.getTypeElement("java.util.Comparator");
    if (implEl == null || comparator == null) return null;
    final var parameters = implEl.getTypeParameters();
    final var substitutes = !parameters.isEmpty() && !arguments.isEmpty();
    if (substitutes && parameters.size() != arguments.size()) return null;
    final var owner = !substitutes
      ? (DeclaredType) implEl.asType()
      : types.getDeclaredType(implEl, arguments.toArray(TypeMirror[]::new));
    for (final var ctor : ElementFilter.constructorsIn(implEl.getEnclosedElements())) {
      if (!ctor.getModifiers().contains(Modifier.PUBLIC) || ctor.getParameters().size() != 1) continue;
      final var declared = ctor.getParameters().getFirst().asType();
      if (!types.isSameType(types.erasure(declared), types.erasure(comparator.asType()))) continue;
      return ((ExecutableType) types.asMemberOf(owner, ctor)).getParameterTypes().getFirst();
    }
    return null;
  }

  /** The {@link TypeElement} of a declared type handle, or {@code null}. */
  TypeElement elementOf(final TypeMirror t) {
    return t instanceof DeclaredType dt && dt.asElement() instanceof TypeElement te ? te : null;
  }

  private static String fqnOf(final WellKnown wellKnown) {
    return switch (wellKnown) {
      case COLLECTION -> "java.util.Collection";
      case LIST -> "java.util.List";
      case SET -> "java.util.Set";
      case SORTED_SET -> "java.util.SortedSet";
      case QUEUE -> "java.util.Queue";
      case DEQUE -> "java.util.Deque";
      case MAP -> "java.util.Map";
      case SORTED_MAP -> "java.util.SortedMap";
      case OPTIONAL -> "java.util.Optional";
      case CHAR_SEQUENCE -> "java.lang.CharSequence";
      case NUMBER -> "java.lang.Number";
      case TEMPORAL -> "java.time.temporal.Temporal";
      case UUID -> "java.util.UUID";
      case BOOLEAN_WRAPPER -> "java.lang.Boolean";
      case CHARACTER_WRAPPER -> "java.lang.Character";
      case COMPARABLE -> "java.lang.Comparable";
      case ITERABLE -> "java.lang.Iterable";
      case ITERATOR -> "java.util.Iterator";
      case MAP_ENTRY -> "java.util.Map.Entry";
      case STREAM -> "java.util.stream.Stream";
    };
  }
}
