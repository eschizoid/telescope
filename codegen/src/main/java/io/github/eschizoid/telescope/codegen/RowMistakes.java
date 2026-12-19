package io.github.eschizoid.telescope.codegen;

import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.Tree;
import io.github.eschizoid.telescope.internal.pairing.PropertyNames;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.ExecutableType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.WildcardType;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;

/**
 * Names, in the words of the row, the mistake in a row of a mapper call that javac cannot type. For
 * such a row javac reports overload resolution across every form of the row's factory, which names
 * inference variables rather than the property; this reads the row's method references on their own
 * and says which property, which side or which type is wrong, on the argument that is wrong.
 *
 * <p>Each check answers only where the row is wrong whatever the classes a later processing round
 * writes: every class it reads is one the compilation already has, and a row it cannot read is left
 * to javac.
 */
final class RowMistakes {

  /** The row factories whose first argument reads the source and whose second writes the target. */
  private static final Set<String> SOURCE_THEN_TARGET = Set.of(
    "to",
    "toOneWay",
    "toOrElse",
    "toOrElseGet",
    "toFormatted",
    "toFormattedOneWay",
    "toFormattedNumber",
    "toFormattedNumberOneWay",
    "enumTo",
    "via"
  );

  /** The row factories whose first argument names a property of the target. */
  private static final Set<String> TARGET_FIRST = Set.of("constant", "compute");

  private final Types types;
  private final Elements elements;

  RowMistakes(final Types types, final Elements elements) {
    this.types = types;
    this.elements = elements;
  }

  /** A mistake: the argument to report it on and what it is. */
  record Mistake(Tree at, String message) {}

  /**
   * The mistake in {@code row}, a row of a call converting {@code source} into {@code target}, or
   * null where these checks find none or are not certain of one. {@code classOf} gives the class a
   * method reference's qualifier names, or null where that is not certain.
   *
   * <p>Each mistake is one no typing of the row can mend, read from the row's text and the classes
   * it names alone, so it can be named before javac types the call holding the row: a lambda naming
   * a property, a path whose steps do not chain, a two-way {@code to} given one function, and a
   * two-way {@code to} whose two functions no reading of their overloads fits between the two
   * properties.
   */
  Mistake of(
    final MethodInvocationTree row,
    final TypeElement source,
    final TypeElement target,
    final Function<ExpressionTree, TypeElement> classOf
  ) {
    final var name = selectedName(row);
    final var args = row.getArguments();
    for (var i = 0; i < args.size(); i++) {
      if (!(args.get(i) instanceof LambdaExpressionTree lambda)) continue;
      final var mistake = lambdaAccessor(name, i, lambda, source, target);
      if (mistake != null) return mistake;
    }
    for (final var arg : args) {
      final var mistake = unchained(arg, classOf);
      if (mistake != null) return mistake;
    }
    if (!name.equals("to")) return null;
    if (args.size() == 3) return oneFunction(row, classOf);
    return args.size() == 4 ? functionsUnfit(row, classOf) : null;
  }

  /**
   * The mistake of a lambda written where row {@code name} takes, at argument {@code index}, an
   * accessor of {@code source} or {@code target}, or null where the argument is not an accessor.
   */
  Mistake lambdaAccessor(
    final String name,
    final int index,
    final LambdaExpressionTree lambda,
    final TypeElement source,
    final TypeElement target
  ) {
    final boolean reads;
    if (SOURCE_THEN_TARGET.contains(name) && index < 2) reads = index == 0;
    else if (name.equals("drop")) reads = true;
    else if (name.equals("keep") || (TARGET_FIRST.contains(name) && index == 0)) reads = false;
    else return null;
    final var side = reads ? source : target;
    final var called = calledOnParameter(lambda);
    final var example = side.getSimpleName() + "::" + (called == null ? "property" : called);
    return new Mistake(
      lambda,
      name +
        "(...) names the property it " +
        (reads ? "reads" : "writes") +
        " with a method reference of " +
        side.getSimpleName() +
        ", as " +
        example +
        ": the mapper takes the property's name from the reference, and a lambda carries none"
    );
  }

  /** The method a lambda of one parameter calls on it with no argument, as {@code o -> o.x()}. */
  private static String calledOnParameter(final LambdaExpressionTree lambda) {
    if (lambda.getParameters().size() != 1) return null;
    if (!(lambda.getBody() instanceof MethodInvocationTree call) || !call.getArguments().isEmpty()) return null;
    if (!(call.getMethodSelect() instanceof MemberSelectTree select)) return null;
    if (!(select.getExpression() instanceof IdentifierTree on)) return null;
    if (!on.getName().contentEquals(lambda.getParameters().getFirst().getName())) return null;
    return select.getIdentifier().toString();
  }

  /**
   * The mistake of a {@code path(...)} call in {@code arg} whose steps do not chain: a step reading
   * a property of a class the step before it does not give. Each step's type is read as a member of
   * what the step before it gives, so a step of a generic class gives its type with the arguments
   * the path gave the class; a step whose type is a variable nothing settles ends the check.
   */
  private Mistake unchained(final ExpressionTree arg, final Function<ExpressionTree, TypeElement> classOf) {
    if (!(arg instanceof MethodInvocationTree call) || !selectedName(call).equals("path")) return null;
    TypeMirror gives = null;
    MemberReferenceTree before = null;
    for (final var step : call.getArguments()) {
      if (!(step instanceof MemberReferenceTree reference)) return null;
      final var owner = classOf.apply(reference.getQualifierExpression());
      final var method = owner == null ? null : accessorMethod(owner, reference.getName().toString());
      if (method == null) return null;
      final TypeMirror next;
      if (gives == null) next = method.getReturnType();
      else {
        // A subtype test reads the whole of both classes' supertypes; one a later round writes is
        // missing yet, and the answer would not be certain.
        if (
          gives.getKind() != TypeKind.DECLARED ||
          !(gives instanceof DeclaredType declared) ||
          ScopedTypes.incomplete((TypeElement) declared.asElement()) ||
          ScopedTypes.incomplete(owner)
        ) return null;
        if (!types.isSubtype(types.erasure(gives), types.erasure(owner.asType()))) {
          final var named = types.asElement(gives);
          final var qualify = named != null && named.getSimpleName().equals(owner.getSimpleName());
          return new Mistake(
            reference,
            "path(...) does not chain: " +
              before +
              " gives " +
              shown(gives, qualify) +
              ", so the step after it reads a property of " +
              shown(gives, qualify) +
              ", and " +
              reference +
              " reads one of " +
              (qualify ? owner.getQualifiedName() : owner.getSimpleName())
          );
        }
        next = memberType(declared, method);
      }
      if (next == null || next.getKind() == TypeKind.TYPEVAR || next.getKind() == TypeKind.ERROR) return null;
      gives = next;
      before = reference;
    }
    return null;
  }

  /**
   * What {@code method} returns read as a member of {@code receiver}, its erasure where the member
   * cannot be read that way, or null where the member is not a method's type.
   */
  private TypeMirror memberType(final DeclaredType receiver, final ExecutableElement method) {
    final TypeMirror member;
    try {
      member = types.asMemberOf(receiver, method);
    } catch (final IllegalArgumentException e) {
      return types.erasure(method.getReturnType());
    }
    return member instanceof ExecutableType executable ? executable.getReturnType() : null;
  }

  /**
   * The mistake of a two-way {@code to(src, tgt, fn)} given one function: its third argument is a
   * conversion object or a class of one, and a function written in place is neither.
   */
  private Mistake oneFunction(final MethodInvocationTree row, final Function<ExpressionTree, TypeElement> classOf) {
    final var args = row.getArguments();
    final var fn = args.get(2);
    if (!(fn instanceof MemberReferenceTree) && !(fn instanceof LambdaExpressionTree)) return null;
    final var oneWay = "toOneWay(" + args.get(0) + ", " + args.get(1) + ", " + fn + ")";
    final var sides = sides(row, classOf);
    final var converting =
      sides == null || unsettled(sides.source().gives()) || unsettled(sides.target().gives())
        ? "converting both ways takes two, forward and backward"
        : "converting '" +
          sides.source().property() +
          "' both ways takes two: forward from " +
          shown(sides.source().gives()) +
          " to " +
          shown(sides.target().gives()) +
          ", and backward from " +
          shown(sides.target().gives()) +
          " to " +
          shown(sides.source().gives());
    return new Mistake(
      fn,
      "to(...) is given one function, and " +
        converting +
        ". To convert one way, write " +
        oneWay +
        " in a mapper Telescope.mapperForward or Telescope.edits builds"
    );
  }

  /**
   * The mistake of a two-way {@code to(src, tgt, forward, backward)} whose functions do not convert
   * between the two properties. javac types the row where some form of {@code forward} takes what
   * the source property gives and what {@code backward} gives, and some form of {@code backward}
   * takes what the target property gives and what {@code forward} gives. Where no pair of forms
   * does, the row is written the wrong way round, or a function takes what its property does not
   * give, or the two do not take what the other gives.
   */
  private Mistake functionsUnfit(final MethodInvocationTree row, final Function<ExpressionTree, TypeElement> classOf) {
    final var args = row.getArguments();
    final var sides = sides(row, classOf);
    if (sides == null) return null;
    if (
      !(args.get(2) instanceof MemberReferenceTree forward) || !(args.get(3) instanceof MemberReferenceTree backward)
    ) return null;
    final var forwardForms = forms(forward, classOf);
    final var backwardForms = forms(backward, classOf);
    if (forwardForms == null || backwardForms == null) return null;
    final var x = sides.source().gives();
    final var y = sides.target().gives();
    if (unsettled(x) || unsettled(y)) return null;
    if (pairs(forwardForms, backwardForms, x, y)) return null;
    final var property = sides.source().property();
    if (pairs(backwardForms, forwardForms, x, y)) {
      return new Mistake(
        forward,
        "the functions of to(...) are the wrong way round for '" +
          property +
          "': forward comes first and converts " +
          shown(x) +
          " to " +
          shown(y) +
          ", and backward converts " +
          shown(y) +
          " back to " +
          shown(x) +
          ". Write to(" +
          args.get(0) +
          ", " +
          args.get(1) +
          ", " +
          backward +
          ", " +
          forward +
          ")"
      );
    }
    if (forwardForms.stream().noneMatch(f -> converts(x, f.takes()))) {
      return new Mistake(
        forward,
        "forward " +
          forward +
          " " +
          described(forwardForms) +
          ", so it does not take '" +
          property +
          "', which " +
          args.get(0) +
          " gives as " +
          shown(x)
      );
    }
    if (backwardForms.stream().noneMatch(b -> converts(y, b.takes()))) {
      return new Mistake(
        backward,
        "backward " +
          backward +
          " " +
          described(backwardForms) +
          ", so it does not take '" +
          sides.target().property() +
          "', which " +
          args.get(1) +
          " gives as " +
          shown(y)
      );
    }
    return new Mistake(
      forward,
      "forward " +
        forward +
        " " +
        described(forwardForms) +
        ", and backward " +
        backward +
        " " +
        described(backwardForms) +
        ", so the two do not convert '" +
        property +
        "' between " +
        shown(x) +
        " and " +
        shown(y) +
        ": backward takes what forward gives, and forward takes what backward gives"
    );
  }

  /**
   * Whether some form of {@code forward} and some form of {@code backward} convert between a source
   * property giving {@code x} and a target property giving {@code y}, as javac would type the row.
   */
  private boolean pairs(final List<Form> forward, final List<Form> backward, final TypeMirror x, final TypeMirror y) {
    for (final var f : forward) {
      if (!converts(x, f.takes())) continue;
      for (final var b : backward) {
        if (converts(y, b.takes()) && converts(f.gives(), b.takes()) && converts(b.gives(), f.takes())) return true;
      }
    }
    return false;
  }

  /** Whether a value of {@code from} is handed to a parameter of {@code to}, boxing included. */
  private boolean converts(final TypeMirror from, final TypeMirror to) {
    if (from.getKind() == TypeKind.VOID) return false;
    return types.isAssignable(types.erasure(from), types.erasure(to));
  }

  /** The forms of a function as a message describes them: what each takes and what it gives. */
  private static String described(final List<Form> forms) {
    final var each = new ArrayList<String>();
    for (final var form : forms) each.add("takes " + shown(form.takes()) + " and gives " + shown(form.gives()));
    return String.join(", or ", each);
  }

  /**
   * The two accessors a row starts with, or null where either does not certainly read a property.
   */
  private Sides sides(final MethodInvocationTree row, final Function<ExpressionTree, TypeElement> classOf) {
    final var args = row.getArguments();
    if (
      !(args.get(0) instanceof MemberReferenceTree src) || !(args.get(1) instanceof MemberReferenceTree tgt)
    ) return null;
    final var read = accessor(src, classOf);
    final var written = accessor(tgt, classOf);
    return read == null || written == null ? null : new Sides(read, written);
  }

  private record Sides(Accessor source, Accessor target) {}

  /** A property accessor: the property and the type it gives, primitive where the property is. */
  private record Accessor(String property, TypeMirror gives) {}

  /** The property {@code reference} reads, as {@code Order::total}; or null. */
  private Accessor accessor(final MemberReferenceTree reference, final Function<ExpressionTree, TypeElement> classOf) {
    final var owner = classOf.apply(reference.getQualifierExpression());
    if (owner == null) return null;
    final var name = reference.getName().toString();
    final var method = accessorMethod(owner, name);
    if (method == null) return null;
    final var property = owner.getKind() == ElementKind.RECORD ? name : PropertyNames.property(name);
    return new Accessor(property, method.getReturnType());
  }

  /**
   * The one method of {@code owner} named {@code name} that a reference to it as an accessor binds
   * to: an instance method taking nothing. Null where there is none, or where a static method of
   * the name taking one value, or one taking any number, could be bound instead.
   */
  private ExecutableElement accessorMethod(final TypeElement owner, final String name) {
    if (ScopedTypes.incomplete(owner)) return null;
    ExecutableElement found = null;
    for (final var method : ElementFilter.methodsIn(elements.getAllMembers(owner))) {
      if (!method.getSimpleName().contentEquals(name)) continue;
      final var isStatic = method.getModifiers().contains(Modifier.STATIC);
      final var arity = method.getParameters().size();
      if (method.isVarArgs() || (isStatic && arity == 1)) return null;
      if (isStatic || arity != 0) continue;
      if (found != null || method.getReturnType().getKind() == TypeKind.VOID) return null;
      found = method;
    }
    return found;
  }

  /** One way a method reference converts a value: the type it takes and the type it gives. */
  private record Form(TypeMirror takes, TypeMirror gives) {}

  /**
   * Every way {@code reference} converts one value: a static method or a constructor of one
   * parameter, or an instance method of none called on the value. Null where that is not certain:
   * the qualifier names no class certainly, the name has no such form, or a form of the name is
   * generic, takes a variable number of values, or names a type variable of its class, whose type
   * javac infers from the row. Not certain either is a class with a supertype a later round writes,
   * or one Lombok may add methods or constructors to, it or a class it extends carrying one of the
   * annotations that make Lombok do so.
   */
  private List<Form> forms(final MemberReferenceTree reference, final Function<ExpressionTree, TypeElement> classOf) {
    final var owner = classOf.apply(reference.getQualifierExpression());
    if (owner == null || ScopedTypes.incomplete(owner) || lombokAdds(owner)) return null;
    final var found = new ArrayList<Form>();
    final var name = reference.getName().toString();
    if (name.equals("<init>") || name.equals("new")) {
      if (!owner.getTypeParameters().isEmpty()) return null;
      for (final var constructor : ElementFilter.constructorsIn(owner.getEnclosedElements())) {
        if (constructor.isVarArgs() || !constructor.getTypeParameters().isEmpty()) return null;
        if (constructor.getParameters().size() == 1) found.add(new Form(parameterOf(constructor), owner.asType()));
      }
      return found.isEmpty() || anyUnsettled(found) ? null : found;
    }
    for (final var method : ElementFilter.methodsIn(elements.getAllMembers(owner))) {
      if (!method.getSimpleName().contentEquals(name)) continue;
      if (method.isVarArgs() || !method.getTypeParameters().isEmpty()) return null;
      final var isStatic = method.getModifiers().contains(Modifier.STATIC);
      if (isStatic && method.getParameters().size() == 1) found.add(
        new Form(parameterOf(method), method.getReturnType())
      );
      else if (!isStatic && method.getParameters().isEmpty()) found.add(
        new Form(owner.asType(), method.getReturnType())
      );
    }
    return found.isEmpty() || anyUnsettled(found) ? null : found;
  }

  private static boolean anyUnsettled(final List<Form> forms) {
    for (final var form : forms) if (unsettled(form.takes()) || unsettled(form.gives())) return true;
    return false;
  }

  /**
   * Whether Lombok may add members to {@code type}: it, or a class or interface it extends, carries
   * one of the annotations that make Lombok write methods or constructors, on itself or on a field.
   */
  private static boolean lombokAdds(final TypeElement type) {
    final var seen = new HashSet<TypeElement>();
    final var pending = new ArrayDeque<TypeElement>();
    pending.add(type);
    while (!pending.isEmpty()) {
      final var next = pending.poll();
      if (!seen.add(next)) continue;
      if (lombokAnnotated(next)) return true;
      for (final var field : ElementFilter.fieldsIn(next.getEnclosedElements()))
        if (lombokAnnotated(field)) return true;
      final var supertypes = new ArrayList<TypeMirror>(next.getInterfaces());
      supertypes.add(next.getSuperclass());
      for (final var supertype : supertypes) {
        if (supertype instanceof DeclaredType declared && declared.asElement() instanceof TypeElement element) {
          pending.add(element);
        }
      }
    }
    return false;
  }

  private static boolean lombokAnnotated(final Element element) {
    for (final var mirror : element.getAnnotationMirrors()) {
      final var name = ((TypeElement) mirror.getAnnotationType().asElement()).getQualifiedName().toString();
      if (AbstractTelescopeProcessor.LOMBOK_SYNTHESIZING_ANNOTATIONS.contains(name)) return true;
    }
    return false;
  }

  private static TypeMirror parameterOf(final ExecutableElement method) {
    return method.getParameters().getFirst().asType();
  }

  /**
   * Whether {@code type} is not settled where the row is read: it names a type variable or a class
   * the compilation does not have yet, anywhere in it, or a class whose supertypes include one.
   */
  private static boolean unsettled(final TypeMirror type) {
    return switch (type.getKind()) {
      case TYPEVAR, INTERSECTION, UNION, ERROR -> true;
      case ARRAY -> unsettled(((ArrayType) type).getComponentType());
      case WILDCARD -> {
        final var wildcard = (WildcardType) type;
        yield ((wildcard.getExtendsBound() != null && unsettled(wildcard.getExtendsBound())) ||
          (wildcard.getSuperBound() != null && unsettled(wildcard.getSuperBound())));
      }
      case DECLARED -> {
        final var declared = (DeclaredType) type;
        yield (ScopedTypes.incomplete((TypeElement) declared.asElement()) ||
          declared.getTypeArguments().stream().anyMatch(RowMistakes::unsettled));
      }
      default -> false;
    };
  }

  private static String shown(final TypeMirror type) {
    return shown(type, false);
  }

  /**
   * {@code type} as a message names it: a class by its simple name, or by its qualified one where
   * {@code qualified}, with its arguments. A type that is not settled is named by its class alone,
   * never with a type variable.
   */
  private static String shown(final TypeMirror type, final boolean qualified) {
    if (type instanceof ArrayType array) return shown(array.getComponentType(), qualified) + "[]";
    if (!(type instanceof DeclaredType declared)) return type.toString();
    final var element = (TypeElement) declared.asElement();
    final var name = qualified ? element.getQualifiedName().toString() : element.getSimpleName().toString();
    if (declared.getTypeArguments().isEmpty() || unsettled(type)) return name;
    final var arguments = new ArrayList<String>();
    for (final var argument : declared.getTypeArguments()) arguments.add(shown(argument, false));
    return name + "<" + String.join(", ", arguments) + ">";
  }

  /** The simple name of the method a call selects, whatever qualifies it. */
  private static String selectedName(final MethodInvocationTree call) {
    final var select = call.getMethodSelect();
    if (select instanceof MemberSelectTree member) return member.getIdentifier().toString();
    if (select instanceof IdentifierTree identifier) return identifier.getName().toString();
    return "";
  }
}
