package io.github.eschizoid.telescope.codegen;

import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.BindingPatternTree;
import com.sun.source.tree.CaseTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.DeconstructionPatternTree;
import com.sun.source.tree.DefaultCaseLabelTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.InstanceOfTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.PatternCaseLabelTree;
import com.sun.source.tree.SwitchExpressionTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;
import io.github.eschizoid.telescope.internal.pairing.ChainWording;
import io.github.eschizoid.telescope.internal.pairing.PropertySystem;
import io.github.eschizoid.telescope.internal.pairing.ReadsAll;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.RecordComponentElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;

/**
 * What a lambda of a {@code mapStrict} chain reads of its source, worked out by following each
 * value that flows from its parameter. A value stands for one place or several, as a conditional,
 * an {@code orElse} or a {@code switch} gives one of two, and a read counts at each of them. A
 * property called on a value reads it through; a value the lambda hands on, compares with something
 * other than null, tests in a predicate, sorts by or turns into text is read; a comparison with
 * null reads nothing; and {@code Objects.requireNonNull}, a cast, parentheses, a pattern and the
 * JDK's stream, {@code Optional} and collection methods the walk understands hand the value on, a
 * pattern naming a case of a sealed type to the place under that case, a map's key to a place of
 * its own. What it does not follow it counts as read whole, and notes where the value holds a class
 * of the application.
 */
final class LambdaReads {

  /**
   * A value of the lambda that flows from its parameter: the places it may stand at, each as the
   * properties from the source, and its type; {@code wraps} where the value is a stream, an {@code
   * Optional} or an iterator whose elements stand at those places.
   */
  private record Flow(List<List<ReadsAll.Hop<TypeMirror>>> places, TypeMirror type, boolean wraps) {
    /** A value at one place. */
    static Flow at(final List<ReadsAll.Hop<TypeMirror>> hops, final TypeMirror type, final boolean wraps) {
      return new Flow(List.of(hops), type, wraps);
    }

    Flow element(final TypeMirror element) {
      return new Flow(places, element, false);
    }

    Flow wrapping(final TypeMirror element) {
      return new Flow(places, element, true);
    }

    /** This value one step further at each of its places. */
    Flow then(final ReadsAll.Hop<TypeMirror> hop, final TypeMirror type) {
      final var further = new ArrayList<List<ReadsAll.Hop<TypeMirror>>>();
      for (final var place : places) {
        final var hops = new ArrayList<>(place);
        hops.add(hop);
        further.add(List.copyOf(hops));
      }
      return new Flow(List.copyOf(further), type, false);
    }

    /** Whether the value is the source itself, at one of its places. */
    boolean source() {
      return places.stream().anyMatch(List::isEmpty);
    }

    /**
     * Either of {@code a} and {@code b}, where both flow from the parameter, at the places of both.
     */
    static Flow either(final Flow a, final Flow b) {
      if (a == null) return b;
      if (b == null) return a;
      final var places = new ArrayList<>(a.places);
      for (final var place : b.places) if (!places.contains(place)) places.add(place);
      return new Flow(List.copyOf(places), a.type, a.wraps && b.wraps);
    }
  }

  private static final Set<String> MAPPING = Set.of(
    "map",
    "flatMap",
    "mapToInt",
    "mapToLong",
    "mapToDouble",
    "mapToObj"
  );
  private static final Set<String> TESTING = Set.of(
    "filter",
    "anyMatch",
    "allMatch",
    "noneMatch",
    "takeWhile",
    "dropWhile",
    "peek",
    "forEach",
    "forEachOrdered",
    "ifPresent",
    "ifPresentOrElse"
  );
  private static final Set<String> KEEP_ELEMENTS = Set.of(
    "toList",
    "distinct",
    "limit",
    "skip",
    "findFirst",
    "findAny",
    "stream",
    "unordered",
    "parallel",
    "sequential",
    "boxed",
    "iterator",
    "spliterator"
  );
  private static final Set<String> SORTING = Set.of("sorted", "min", "max");
  private static final Set<String> UNWRAP = Set.of("next", "get", "orElseThrow", "getFirst", "getLast");
  private static final Set<String> READ_NOTHING = Set.of("isPresent", "isEmpty", "count", "size", "hashCode");

  /** The property of a hop to a map's key, which is a place apart from the map's values. */
  static final String KEY = "[key]";

  private final ProcessingEnvironment env;
  private final Trees trees;
  private final CompilationUnitTree unit;
  private final PropertySystem<TypeMirror> props;
  private final ReadsAll<TypeMirror> reads;
  private final String field;
  private final String word;
  private final TypeMirror source;
  private final BiFunction<VariableElement, String, String> mapperNote;
  private final BiConsumer<VariableElement, TypeMirror> handedWhole;
  private final List<ReadsAll.Path<TypeMirror>> paths = new ArrayList<>();
  private final Set<String> notes = new LinkedHashSet<>();
  private final Set<String> blind = new LinkedHashSet<>();
  private final Map<String, Flow> bound = new HashMap<>();

  /**
   * @param mapperNote the note for a mapper field a lambda hands the place of a value to, or null
   *     where none
   * @param handedWhole takes a mapper field a lambda hands the source, or a case of it, with that
   *     case or null, which reads for this chain what it reads
   */
  LambdaReads(
    final ProcessingEnvironment env,
    final Trees trees,
    final CompilationUnitTree unit,
    final PropertySystem<TypeMirror> props,
    final String field,
    final String word,
    final TypeMirror source,
    final BiFunction<VariableElement, String, String> mapperNote,
    final BiConsumer<VariableElement, TypeMirror> handedWhole
  ) {
    this.env = env;
    this.trees = trees;
    this.unit = unit;
    this.props = props;
    this.reads = new ReadsAll<>(props);
    this.field = field;
    this.word = word;
    this.source = env.getTypeUtils().erasure(source);
    this.mapperNote = mapperNote;
    this.handedWhole = handedWhole;
  }

  /** What {@code lambda}, of one parameter and one expression, reads. */
  ReadsAll.Reads<TypeMirror> of(final LambdaExpressionTree lambda) {
    if (lambda.getParameters().size() != 1 || !(lambda.getBody() instanceof ExpressionTree body)) {
      return ReadsAll.Reads.none();
    }
    bound.put(lambda.getParameters().getFirst().getName().toString(), Flow.at(List.of(), source, false));
    final var result = eval(body);
    // The source itself given as the value reads every property of it.
    if (result != null && result.source()) paths.add(new ReadsAll.Path<>(List.of(), word));
    given(result);
    return new ReadsAll.Reads<>(List.copyOf(paths), Map.of(), Set.of(), List.copyOf(notes), List.copyOf(blind));
  }

  /**
   * Counts {@code flow}, the value the lambda gives to the target, read whole at each of its
   * places; the target holds it, so nothing is noted.
   */
  private void given(final Flow flow) {
    record(flow, null);
  }

  /**
   * Counts {@code flow} read whole at each of its places, noting {@code why} where it holds a class
   * of the application; the source itself counts nothing here.
   */
  private void use(final Flow flow, final String why) {
    record(flow, Objects.requireNonNull(why));
  }

  /**
   * Counts the value {@code flow} is compared, tested or looked up by: a comparison takes nothing
   * of it into the target, so the place counts as read and none of the properties of what it holds.
   */
  private void compares(final Flow flow) {
    if (flow == null) return;
    for (final var place : flow.places()) {
      if (place.isEmpty()) continue;
      final var hops = new ArrayList<>(place);
      hops.add(new ReadsAll.Hop<>(place.getLast().owner(), ReadsAll.COMPARED));
      paths.add(new ReadsAll.Path<>(List.copyOf(hops), word));
    }
  }

  private void record(final Flow flow, final String why) {
    if (flow == null) return;
    final var leaf = reads.inside(flow.type()) == null;
    for (final var place : flow.places()) {
      if (place.isEmpty()) continue;
      if (leaf) {
        // A value holding no class of the application, as a map's key's text, reads its place
        // through: what else the place holds is still asked about.
        final var hops = new ArrayList<>(place);
        hops.add(new ReadsAll.Hop<>(place.getLast().owner(), ReadsAll.THROUGH_ONLY));
        paths.add(new ReadsAll.Path<>(List.copyOf(hops), word));
      } else {
        paths.add(new ReadsAll.Path<>(place, word));
      }
    }
    if (why != null && !leaf && !flow.source()) notes.add(ChainWording.readWholeBecause(field, place(flow), why));
  }

  /** The value {@code tree} evaluates to, where it flows from the parameter; else null. */
  private Flow eval(final ExpressionTree tree) {
    return switch (tree) {
      case null -> null;
      case IdentifierTree identifier -> bound.get(identifier.getName().toString());
      case ParenthesizedTree parenthesized -> eval(parenthesized.getExpression());
      case TypeCastTree cast -> cast(cast);
      case LiteralTree __ -> null;
      case MethodInvocationTree call -> call(call);
      case MemberSelectTree select -> {
        final var owner = eval(select.getExpression());
        if (
          owner != null && owner.type().getKind() == TypeKind.ARRAY && select.getIdentifier().contentEquals("length")
        ) {
          sized(owner);
        } else {
          use(owner, "a lambda reads its field " + select.getIdentifier());
        }
        yield null;
      }
      case BinaryTree binary -> binary(binary);
      case UnaryTree unary -> {
        if (unary.getKind() == Tree.Kind.LOGICAL_COMPLEMENT) compares(eval(unary.getExpression()));
        else use(eval(unary.getExpression()), "a lambda computes with it");
        yield null;
      }
      case ConditionalExpressionTree conditional -> {
        // A condition reads its value; the expression is either branch, at the places of both.
        compares(eval(conditional.getCondition()));
        yield Flow.either(eval(conditional.getTrueExpression()), eval(conditional.getFalseExpression()));
      }
      case InstanceOfTree instance -> {
        final var value = eval(instance.getExpression());
        if (instance.getPattern() != null) bind(instance.getPattern(), value);
        yield null;
      }
      case SwitchExpressionTree switched -> switched(switched);
      case ArrayAccessTree access -> {
        final var array = eval(access.getExpression());
        compares(eval(access.getIndex()));
        yield array == null || array.type().getKind() != TypeKind.ARRAY
          ? null
          : array.element(((ArrayType) array.type()).getComponentType());
      }
      case NewClassTree created -> {
        for (final var argument : created.getArguments()) {
          use(eval(argument), "a lambda builds a " + created.getIdentifier() + " of it");
        }
        yield null;
      }
      case LambdaExpressionTree nested -> {
        // A lambda stands for the value it gives; what it is handed to decides what that reads.
        if (nested.getBody() instanceof ExpressionTree body) yield eval(body);
        unfollowed(nested.getBody());
        yield null;
      }
      default -> {
        unfollowed(tree);
        yield null;
      }
    };
  }

  /**
   * A cast: to a case of a sealed or open type, the value under that case's place; from a type
   * holding no class of the application to one, a value whose class nothing asks about, noted.
   */
  private Flow cast(final TypeCastTree cast) {
    final var value = eval(cast.getExpression());
    if (value == null) return null;
    final var type = trees.getTypeMirror(TreePath.getPath(unit, cast.getType()));
    if (type == null || type.getKind() == TypeKind.ERROR) return value;
    return narrowed(value, type);
  }

  /**
   * {@code value} as {@code type}, under the place of that case where {@code type} is one of its
   * type; where its type names no class of the application and {@code type} does, as an {@code
   * Object} cast or matched to one, noted, since nothing asks about that class there.
   */
  private Flow narrowed(final Flow value, final TypeMirror type) {
    final var inside = reads.inside(type);
    if (inside != null && reads.inside(value.type()) == null && !value.source()) {
      notes.add(ChainWording.unseenCast(field, place(value), inside));
      return new Flow(value.places(), type, false);
    }
    final var types = env.getTypeUtils();
    final var from = types.erasure(value.type());
    final var to = types.erasure(type);
    if (types.isSameType(from, to) || !types.isSubtype(to, from) || reads.inside(to) == null) {
      return new Flow(value.places(), type, value.wraps());
    }
    final var name = types.asElement(to).getSimpleName();
    return value.then(new ReadsAll.Hop<>(to, "[" + name + "]"), type);
  }

  /** Counts every value of the parameter {@code tree} names read whole, noting it. */
  private void unfollowed(final Tree tree) {
    new TreeScanner<Void, Void>() {
      @Override
      public Void visitIdentifier(final IdentifierTree identifier, final Void unused) {
        use(bound.get(identifier.getName().toString()), "a lambda uses it in a way mapStrict does not follow");
        return null;
      }
    }
      .scan(tree, null);
  }

  /**
   * A comparison with null reads nothing; any other comparison, or a logical operator, compares its
   * operands; text joining and arithmetic read them.
   */
  private Flow binary(final BinaryTree binary) {
    final var left = eval(binary.getLeftOperand());
    final var right = eval(binary.getRightOperand());
    final var kind = binary.getKind();
    if (
      kind == Tree.Kind.EQUAL_TO ||
      kind == Tree.Kind.NOT_EQUAL_TO ||
      kind == Tree.Kind.LESS_THAN ||
      kind == Tree.Kind.LESS_THAN_EQUAL ||
      kind == Tree.Kind.GREATER_THAN ||
      kind == Tree.Kind.GREATER_THAN_EQUAL ||
      kind == Tree.Kind.CONDITIONAL_AND ||
      kind == Tree.Kind.CONDITIONAL_OR
    ) {
      // Whether a value is null reads nothing of it.
      if (isNull(binary.getLeftOperand()) || isNull(binary.getRightOperand())) return null;
      compares(left);
      compares(right);
      return null;
    }
    final var why = kind == Tree.Kind.PLUS ? "a lambda turns it into text" : "a lambda computes with it";
    use(left, why);
    use(right, why);
    return null;
  }

  private static boolean isNull(final ExpressionTree tree) {
    return tree instanceof LiteralTree literal && literal.getKind() == Tree.Kind.NULL_LITERAL;
  }

  /** A call: a property of a value read through, an element function followed, else read whole. */
  private Flow call(final MethodInvocationTree call) {
    final var method =
      trees.getElement(TreePath.getPath(unit, call)) instanceof ExecutableElement executable ? executable : null;
    final var name =
      method != null
        ? method.getSimpleName().toString()
        : call.getMethodSelect() instanceof MemberSelectTree select
          ? select.getIdentifier().toString()
          : call.getMethodSelect() instanceof IdentifierTree identifier
            ? identifier.getName().toString()
            : "";
    final var receiver = call.getMethodSelect() instanceof MemberSelectTree select ? select.getExpression() : null;
    final var on = receiver == null ? null : eval(receiver);
    final var arguments = call.getArguments();
    if (on != null && !on.wraps() && comparing(name, arguments.size())) {
      compares(on);
      for (final var argument : arguments) compares(eval(argument));
      return null;
    }
    if (on != null && !on.wraps() && jdk(on.type())) {
      // A value of the JDK: a method the walk understands follows what it holds; any other reads it
      // whole, and says so where it holds a class of the application.
      final var held = held(on, name, arguments, call);
      if (held != UNDERSTOOD_NOTHING) return held;
      unseen(on, called(method, name));
      for (final var argument : arguments) unseen(eval(argument), called(method, name));
      return null;
    }
    if (on != null && !on.wraps()) {
      final var property = arguments.isEmpty() ? reads.propertyRead(on.type(), name) : null;
      if (property != null) {
        return on.then(new ReadsAll.Hop<>(env.getTypeUtils().erasure(on.type()), property), typeOf(call));
      }
      if (on.source()) {
        // The whole source handed to a method reads nothing of it, as a from naming the method
        // does, and what the method reads nobody sees.
        handedWhole(method, name);
        for (final var argument : arguments) use(eval(argument), called(method, name));
        return null;
      }
      use(on, "a lambda calls " + called(method, name) + " on it");
      for (final var argument : arguments) use(eval(argument), called(method, name) + " takes it whole");
      return null;
    }
    if (on != null) return wrapped(on, name, arguments, call);
    if (method != null && method.getModifiers().contains(Modifier.STATIC)) {
      final var owner = ((TypeElement) method.getEnclosingElement()).getQualifiedName().toString();
      if (owner.equals("java.util.Objects") && name.startsWith("requireNonNull") && !arguments.isEmpty()) {
        // The value, or the default given beside it: either, at the places of both.
        final var handed = eval(arguments.getFirst());
        if (name.equals("requireNonNullElse") && arguments.size() == 2) {
          return Flow.either(handed, eval(arguments.get(1)));
        }
        if (name.equals("requireNonNullElseGet") && arguments.size() == 2) {
          return Flow.either(handed, supplied(arguments.get(1)));
        }
        for (final var argument : arguments.subList(1, arguments.size())) {
          use(eval(argument), called(method, name) + " takes it whole");
        }
        return handed;
      }
      if (owner.equals("java.util.Objects") && (name.equals("equals") || name.equals("hash"))) {
        for (final var argument : arguments) compares(eval(argument));
        return null;
      }
      if (HOLDING.contains(owner + "." + name) && !arguments.isEmpty()) {
        // A holder of the JDK made of values, or of an array's elements, holds them at their
        // places.
        Flow held = null;
        for (final var argument : arguments) {
          final var handed = eval(argument);
          if (handed == null) continue;
          final var element =
            handed.type().getKind() == TypeKind.ARRAY && !name.equals("ofNullable") && arguments.size() == 1
              ? handed.element(((ArrayType) handed.type()).getComponentType())
              : handed;
          held = Flow.either(held, element);
        }
        return held == null ? null : held.wrapping(held.type());
      }
      if (owner.equals("java.util.stream.Stream") && name.equals("concat") && arguments.size() == 2) {
        return Flow.either(eval(arguments.get(0)), eval(arguments.get(1)));
      }
      if (jdk(method.getEnclosingElement().asType())) {
        // Any other method of the JDK handed a tracked value reads it whole, unseen.
        for (final var argument : arguments) unseen(eval(argument), called(method, name));
        return null;
      }
    }
    final var mapper = receiver == null ? null : mapperField(receiver);
    for (final var argument : arguments) {
      final var handed = eval(argument);
      if (mapper != null && handed != null) {
        // A mapper reads what it is handed, as a from naming it does: a property whole, and the
        // source, or a case of it, as the mapper reads it.
        for (final var place : handed.places()) {
          if (place.isEmpty()) handedWhole.accept(mapper, null);
          else if (place.size() == 1 && place.getFirst().property().startsWith("[")) {
            handedWhole.accept(mapper, place.getFirst().owner());
          } else {
            // The mapper reads it, and says what it cannot see of it.
            given(Flow.at(place, handed.type(), false));
            final var note = mapperNote.apply(mapper, place(Flow.at(place, handed.type(), false)));
            if (note != null) notes.add(note);
          }
        }
        continue;
      }
      if (handed != null && handed.source()) handedWhole(method, name);
      use(handed, called(method, name) + " takes it whole");
    }
    return null;
  }

  /**
   * A call named {@code name} on {@code on}, a stream, an {@code Optional} or an iterator of
   * elements at its places.
   */
  private Flow wrapped(
    final Flow on,
    final String name,
    final List<? extends ExpressionTree> arguments,
    final MethodInvocationTree call
  ) {
    final var element = on.element(on.type());
    if (MAPPING.contains(name) && arguments.size() == 1) {
      final var given = apply(arguments.getFirst(), element);
      if (given == null) return null;
      return given.wraps() ? given : given.wrapping(given.type());
    }
    if (TESTING.contains(name) && !arguments.isEmpty()) {
      // What a predicate or an action reads of an element is read, wherever it happens.
      compares(apply(arguments.getFirst(), element));
      for (final var rest : arguments.subList(1, arguments.size())) compares(eval(rest));
      return name.equals("filter") || name.equals("peek") || name.equals("takeWhile") || name.equals("dropWhile")
        ? on
        : null;
    }
    if (SORTING.contains(name)) {
      // With no comparator, the elements are compared in their natural order.
      if (arguments.isEmpty()) compares(element);
      for (final var argument : arguments) compared(argument, element);
      return name.equals("sorted") ? on : element.wrapping(on.type());
    }
    if (KEEP_ELEMENTS.contains(name)) {
      // distinct compares the elements; a bound, as limit's, is compared with a count.
      if (name.equals("distinct")) compares(element);
      for (final var argument : arguments) compares(eval(argument));
      return on;
    }
    if (name.equals("orElse") && arguments.size() == 1) return Flow.either(element, eval(arguments.getFirst()));
    if (name.equals("orElseGet") && arguments.size() == 1) return Flow.either(element, supplied(arguments.getFirst()));
    if (name.equals("or") && arguments.size() == 1) {
      final var other = supplied(arguments.getFirst());
      return other == null ? on : Flow.either(on, other.wraps() ? other : other.wrapping(other.type()));
    }
    if (UNWRAP.contains(name)) {
      for (final var argument : arguments) use(eval(argument), "Stream." + name + " takes it whole");
      return element;
    }
    if (READ_NOTHING.contains(name)) {
      sized(on);
      return null;
    }
    // Any other method on a stream's or an Optional's elements reads them whole, unseen.
    unseen(element, "Stream." + name);
    for (final var argument : arguments) unfollowed(argument);
    return null;
  }

  /**
   * What a comparator, {@code comparator}, compares of {@code element}: each key it extracts,
   * through the JDK's {@code Comparator} factories and its own two-parameter lambdas, or the
   * element itself where it compares in natural order or the walk cannot see how.
   */
  private void compared(final ExpressionTree comparator, final Flow element) {
    switch (comparator) {
      case MethodInvocationTree call -> {
        final var select = call.getMethodSelect() instanceof MemberSelectTree member ? member : null;
        final var name =
          select != null
            ? select.getIdentifier().toString()
            : call.getMethodSelect() instanceof IdentifierTree identifier
              ? identifier.getName().toString()
              : "";
        // A comparator a call is made on, as comparing(...).thenComparing(...), compares too.
        if (select != null && !isTypeName(select.getExpression())) compared(select.getExpression(), element);
        final var arguments = call.getArguments();
        switch (name) {
          case "naturalOrder", "reverseOrder" -> compares(element);
          case "comparingByKey", "comparingByValue" -> {
            final var side =
              element == null ? null : heldStep(element, name.equals("comparingByKey") ? "getKey" : "getValue");
            if (arguments.isEmpty()) compares(side);
            else for (final var argument : arguments) compared(argument, side);
          }
          case
            "comparing",
            "comparingInt",
            "comparingLong",
            "comparingDouble",
            "thenComparing",
            "thenComparingInt",
            "thenComparingLong",
            "thenComparingDouble" -> {
            if (arguments.isEmpty()) return;
            final var first = arguments.getFirst();
            if (!extractsKey(first)) {
              compared(first, element);
              return;
            }
            final var key = apply(first, element);
            if (arguments.size() == 2) compared(arguments.get(1), key);
            else compares(key);
          }
          default -> {
            // A comparator made by a method the walk does not know compares the element unseen.
            if (arguments.isEmpty() && !name.equals("reversed")) compares(element);
            for (final var argument : arguments) compared(argument, element);
          }
        }
      }
      case LambdaExpressionTree lambda when lambda.getParameters().size() == 2 -> {
        final var first = lambda.getParameters().get(0).getName().toString();
        final var second = lambda.getParameters().get(1).getName().toString();
        final var before = new HashMap<>(bound);
        bound.put(first, element);
        bound.put(second, element);
        if (lambda.getBody() instanceof ExpressionTree body) compares(eval(body));
        else unfollowed(lambda.getBody());
        bound.clear();
        bound.putAll(before);
      }
      case MemberReferenceTree reference -> {
        // A method reference used as a comparator, as Money::compareTo, compares the element.
        if (reference.getName().contentEquals("compareTo") || reference.getName().contentEquals("compare")) {
          compares(element);
        } else {
          compares(apply(reference, element));
        }
      }
      // A comparator held elsewhere, as a constant, compares the element in a way nobody sees.
      default -> {
        if (!isTypeName(comparator)) compares(element);
      }
    }
  }

  /**
   * Whether {@code function}, an argument of a comparator factory, extracts a key from an element.
   */
  private boolean extractsKey(final ExpressionTree function) {
    if (function instanceof LambdaExpressionTree lambda) return lambda.getParameters().size() == 1;
    if (function instanceof MemberReferenceTree reference) {
      return !(reference.getName().contentEquals("compareTo") || reference.getName().contentEquals("compare"));
    }
    return false;
  }

  /** Whether {@code tree} names a type, as {@code Comparator} in {@code Comparator.comparing}. */
  private boolean isTypeName(final ExpressionTree tree) {
    final var element = trees.getElement(TreePath.getPath(unit, tree));
    return element instanceof TypeElement || element instanceof PackageElement;
  }

  /** Whether a call of {@code name} with {@code arity} arguments compares its receiver. */
  private static boolean comparing(final String name, final int arity) {
    return (
      ((name.equals("equals") || name.equals("compareTo")) && arity == 1) || (name.equals("hashCode") && arity == 0)
    );
  }

  /** What a supplier, a lambda of no parameter or a method reference on a value, gives. */
  private Flow supplied(final ExpressionTree supplier) {
    if (supplier instanceof LambdaExpressionTree lambda && lambda.getParameters().isEmpty()) {
      if (lambda.getBody() instanceof ExpressionTree body) return eval(body);
      unfollowed(lambda.getBody());
      return null;
    }
    if (supplier instanceof MemberReferenceTree reference) {
      final var on = eval(reference.getQualifierExpression());
      if (on == null) return null;
      final var property = reads.propertyRead(on.type(), reference.getName().toString());
      if (property != null) {
        final var method =
          trees.getElement(TreePath.getPath(unit, reference)) instanceof ExecutableElement executable
            ? executable.getReturnType()
            : on.type();
        return on.then(new ReadsAll.Hop<>(env.getTypeUtils().erasure(on.type()), property), method);
      }
      use(on, "a lambda calls " + reference.getName() + " on it");
      return null;
    }
    return eval(supplier);
  }

  /**
   * Applies the function {@code function} to {@code element}: a lambda's parameter bound to it, or
   * a method reference read as a step; the value it gives, where that flows from the parameter.
   */
  private Flow apply(final ExpressionTree function, final Flow element) {
    if (function instanceof LambdaExpressionTree lambda && lambda.getParameters().size() == 1) {
      final var name = lambda.getParameters().getFirst().getName().toString();
      final var before = bound.get(name);
      bound.put(name, element);
      try {
        if (lambda.getBody() instanceof ExpressionTree body) return eval(body);
        unfollowed(lambda.getBody());
        return null;
      } finally {
        // A name another lambda binds stands for its own value again.
        if (before == null) bound.remove(name);
        else bound.put(name, before);
      }
    }
    if (function instanceof MemberReferenceTree reference) {
      final var method =
        trees.getElement(TreePath.getPath(unit, reference)) instanceof ExecutableElement executable ? executable : null;
      if (method == null) {
        use(element, "a lambda hands it to a function mapStrict does not follow");
        return null;
      }
      final var methodName = method.getSimpleName().toString();
      final var owner = ((TypeElement) method.getEnclosingElement()).getQualifiedName().toString();
      if (owner.equals("java.util.Objects") && (methodName.equals("nonNull") || methodName.equals("isNull"))) {
        // Whether a value is null reads nothing of it.
        return null;
      }
      if (!method.getModifiers().contains(Modifier.STATIC) && method.getParameters().isEmpty()) {
        final var property = reads.propertyRead(element.type(), methodName);
        if (property != null) {
          return element.then(
            new ReadsAll.Hop<>(env.getTypeUtils().erasure(element.type()), property),
            method.getReturnType()
          );
        }
        if (jdk(element.type())) {
          final var held = heldStep(element, methodName);
          if (held != null) return held;
        }
      }
      use(element, called(method, methodName) + " takes it whole");
      return null;
    }
    use(eval(function), "a lambda hands it to a function mapStrict does not follow");
    use(element, "a lambda hands it to a function mapStrict does not follow");
    return null;
  }

  /**
   * What the method {@code name}, taking nothing, of a holder of the JDK gives where the walk
   * understands it: a stream or an iterator of its elements, or an element it hands on, a map
   * entry's key at a place of its own; else null.
   */
  private Flow heldStep(final Flow on, final String name) {
    final var type = on.type();
    final var element = elementOf(type);
    if (element != null && (name.equals("stream") || name.equals("iterator") || name.equals("parallelStream"))) {
      return on.wrapping(element);
    }
    final var handedOn = reads.elementStep(type, name);
    if (handedOn == null) return null;
    if (name.equals("getKey")) return on.then(new ReadsAll.Hop<>(env.getTypeUtils().erasure(handedOn), KEY), handedOn);
    return on.element(handedOn);
  }

  /** Binds the variables {@code pattern} declares to what it matches of {@code value}. */
  private void bind(final Tree pattern, final Flow value) {
    switch (pattern) {
      case BindingPatternTree binding -> {
        if (value == null) return;
        // The variable holds the value as the pattern's type, under the place of the case it names.
        final var type = trees.getTypeMirror(TreePath.getPath(unit, binding.getVariable().getType()));
        bound.put(
          binding.getVariable().getName().toString(),
          type == null || type.getKind() == TypeKind.ERROR ? value : narrowed(value, type)
        );
      }
      case DeconstructionPatternTree deconstruction -> {
        final var type = trees.getTypeMirror(TreePath.getPath(unit, deconstruction.getDeconstructor()));
        final var record = type == null ? null : env.getTypeUtils().asElement(type);
        final var components =
          record instanceof TypeElement element ? element.getRecordComponents() : List.<RecordComponentElement>of();
        final var nested = deconstruction.getNestedPatterns();
        final var matched = value == null || type == null ? null : narrowed(value, type);
        for (var i = 0; i < nested.size(); i++) {
          if (matched == null || i >= components.size()) {
            bind(nested.get(i), null);
            continue;
          }
          bind(
            nested.get(i),
            matched.then(
              new ReadsAll.Hop<>(env.getTypeUtils().erasure(type), components.get(i).getSimpleName().toString()),
              components.get(i).asType()
            )
          );
        }
      }
      default -> {
      }
    }
  }

  /**
   * A switch expression: each case's patterns bound to the selector, the value any case gives, at
   * the places of all of them.
   */
  private Flow switched(final SwitchExpressionTree switched) {
    final var selector = eval(switched.getExpression());
    Flow given = null;
    var compared = false;
    for (final CaseTree each : switched.getCases()) {
      for (final var label : each.getLabels()) {
        if (label instanceof PatternCaseLabelTree patterned) bind(patterned.getPattern(), selector);
        else if (!(label instanceof DefaultCaseLabelTree)) compared = true;
      }
      if (each.getBody() instanceof ExpressionTree body) given = Flow.either(given, eval(body));
      else if (each.getBody() != null) unfollowed(each.getBody());
    }
    // A case of a constant compares the selector with it.
    if (compared) compares(selector);
    return given;
  }

  /**
   * Records that {@code method}, named {@code name}, is handed the whole source, whose reads nobody
   * sees; a method of the JDK, as {@code getClass}, reads no property of it.
   */
  private void handedWhole(final ExecutableElement method, final String name) {
    if (method == null) return;
    final var owner = (TypeElement) method.getEnclosingElement();
    final var pkg = env.getElementUtils().getPackageOf(owner).getQualifiedName().toString();
    if (pkg.equals("java") || pkg.startsWith("java.") || pkg.startsWith("javax.")) return;
    blind.add(called(method, name));
  }

  /** The mapper field {@code receiver} names, where a call on it maps what it is handed. */
  private VariableElement mapperField(final ExpressionTree receiver) {
    return trees.getElement(TreePath.getPath(unit, receiver)) instanceof VariableElement variable &&
      variable.getKind() == ElementKind.FIELD &&
      ChainReader.mapperTyped(variable)
      ? variable
      : null;
  }

  private TypeMirror typeOf(final ExpressionTree tree) {
    final var type = trees.getTypeMirror(TreePath.getPath(unit, tree));
    return type == null ? env.getTypeUtils().getNoType(TypeKind.NONE) : type;
  }

  /** The element type of {@code type} where it is a holder of one, or a map's value; else null. */
  private TypeMirror elementOf(final TypeMirror type) {
    return type == null ? null : reads.elementOf(type);
  }

  /** What {@link #held} answers for a method of a holder the walk does not understand. */
  private static final Flow UNDERSTOOD_NOTHING = new Flow(List.of(), null, false);

  /**
   * The static methods of the JDK that make a holder of their arguments, or of an array's elements.
   */
  private static final Set<String> HOLDING = Set.of(
    "java.util.Optional.of",
    "java.util.Optional.ofNullable",
    "java.util.stream.Stream.of",
    "java.util.List.of",
    "java.util.Set.of",
    "java.util.Arrays.stream",
    "java.util.Arrays.asList"
  );

  /** The methods taking nothing that read a container and none of its elements. */
  private static final Set<String> SIZES = Set.of("size", "isEmpty", "length", "isPresent", "count");

  /**
   * What the method {@code name} of {@code on}, a value of the JDK, gives where the walk
   * understands it: its size, which reads the container alone; an element it hands on, at the same
   * places, a key at a place of its own; or a stream or a collection of its elements; else {@link
   * #UNDERSTOOD_NOTHING}.
   */
  private Flow held(
    final Flow on,
    final String name,
    final List<? extends ExpressionTree> arguments,
    final MethodInvocationTree call
  ) {
    final var type = on.type();
    final var element = elementOf(type);
    if (SIZES.contains(name) && arguments.isEmpty()) {
      // A holder's size reads the holder alone; the length of a text reads the text.
      if (element != null) sized(on);
      else compares(on);
      return null;
    }
    if (element != null && optional(type)) return wrapped(on.wrapping(element), name, arguments, call);
    if (arguments.isEmpty()) {
      final var step = heldStep(on, name);
      if (step != null) return step;
    }
    if (element == null) return UNDERSTOOD_NOTHING;
    switch (name) {
      case "values" -> {
        final var collection = elementOf(typeOf(call));
        return arguments.isEmpty() && collection != null ? on.wrapping(collection) : UNDERSTOOD_NOTHING;
      }
      case "entrySet" -> {
        final var collection = elementOf(typeOf(call));
        return arguments.isEmpty() && collection != null ? on.wrapping(collection) : UNDERSTOOD_NOTHING;
      }
      case "keySet" -> {
        final var keys = elementOf(typeOf(call));
        if (!arguments.isEmpty() || keys == null) return UNDERSTOOD_NOTHING;
        return on.then(new ReadsAll.Hop<>(env.getTypeUtils().erasure(keys), KEY), keys).wrapping(keys);
      }
      case "get", "remove" -> {
        // A list's element at an index, a map's value at a key: an index or a key is compared.
        if (arguments.isEmpty()) return UNDERSTOOD_NOTHING;
        for (final var argument : arguments) compares(eval(argument));
        return on.element(element);
      }
      case "contains", "containsValue", "indexOf", "lastIndexOf" -> {
        // Each element is compared with the value looked for.
        if (arguments.size() != 1) return UNDERSTOOD_NOTHING;
        compares(on.element(element));
        compares(eval(arguments.getFirst()));
        return null;
      }
      case "containsKey" -> {
        if (arguments.size() != 1) return UNDERSTOOD_NOTHING;
        compares(eval(arguments.getFirst()));
        return null;
      }
      case "getOrDefault" -> {
        // The value at the key, or the default given beside it: either, at the places of both.
        if (arguments.size() != 2) return UNDERSTOOD_NOTHING;
        compares(eval(arguments.getFirst()));
        return Flow.either(on.element(element), eval(arguments.get(1)));
      }
      case "forEach" -> {
        if (arguments.size() != 1) return UNDERSTOOD_NOTHING;
        compares(apply(arguments.getFirst(), on.element(element)));
        return null;
      }
      default -> {
        return UNDERSTOOD_NOTHING;
      }
    }
  }

  /** Counts the container {@code flow} stands at read for its size alone, none of its elements. */
  private void sized(final Flow flow) {
    if (flow == null) return;
    for (final var place : flow.places()) {
      if (place.isEmpty()) continue;
      final var hops = new ArrayList<>(place);
      hops.add(new ReadsAll.Hop<>(place.getLast().owner(), ReadsAll.SIZE));
      paths.add(new ReadsAll.Path<>(List.copyOf(hops), word));
    }
  }

  /**
   * Counts {@code flow} read whole where {@code method}, which the walk does not understand, takes
   * it, noting that telescope cannot see what it reads where the value holds a class of the
   * application.
   */
  private void unseen(final Flow flow, final String method) {
    if (flow == null) return;
    final var inside = reads.inside(flow.type());
    if (inside == null) {
      use(flow, method + " takes it whole");
      return;
    }
    var any = false;
    for (final var place : flow.places()) {
      if (place.isEmpty()) continue;
      paths.add(new ReadsAll.Path<>(place, word));
      any = true;
    }
    if (any) notes.add(ChainWording.unseenRead(field, place(flow), method, inside));
  }

  /** Whether {@code type} is a class of the JDK. */
  private boolean jdk(final TypeMirror type) {
    if (!(type instanceof DeclaredType declared) || !(declared.asElement() instanceof TypeElement element)) {
      return type.getKind() == TypeKind.ARRAY;
    }
    final var name = env.getElementUtils().getPackageOf(element).getQualifiedName().toString();
    return name.equals("java") || name.startsWith("java.") || name.startsWith("javax.") || name.startsWith("jdk.");
  }

  private boolean optional(final TypeMirror type) {
    return props.isSubtypeOf(props.rawType(type), PropertySystem.WellKnown.OPTIONAL);
  }

  /** The places {@code flow} stands at, each written from the source's simple name. */
  private String place(final Flow flow) {
    final var written = new ArrayList<String>();
    for (final var hops : flow.places()) {
      if (hops.isEmpty()) continue;
      final var place = new StringBuilder(env.getTypeUtils().asElement(source).getSimpleName());
      for (final var hop : hops) {
        if (hop.property().startsWith("[")) place.append(hop.property());
        else place.append('.').append(hop.property());
      }
      written.add(place.toString());
    }
    return String.join(" and ", written);
  }

  private static String called(final ExecutableElement method, final String name) {
    return method == null ? name : method.getEnclosingElement().getSimpleName() + "." + name;
  }
}
