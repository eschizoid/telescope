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
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.RecordComponentElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;

/**
 * What a lambda of a {@code mapAll} chain reads of its source, worked out by following each value
 * that flows from its parameter: a property called on it is read through, a value the lambda hands
 * on, compares with something other than null or turns into text is read whole, a comparison with
 * null reads nothing, and {@code Objects.requireNonNull}, a cast, parentheses, a pattern and the
 * JDK's stream and {@code Optional} methods whose function takes an element hand the value on. What
 * it does not follow it counts as read whole, and notes, where the value holds a class of the
 * application.
 */
final class LambdaReads {

  /**
   * A value of the lambda that flows from its parameter: the place it stands at, as properties from
   * the source, and its type; {@code wraps} where the value is a stream or an {@code Optional}
   * whose elements stand at that place.
   */
  private record Flow(List<ReadsAll.Hop<TypeMirror>> hops, TypeMirror type, boolean wraps) {
    Flow element(final TypeMirror element) {
      return new Flow(hops, element, false);
    }
  }

  private static final Set<String> ELEMENT_FUNCTIONS = Set.of(
    "map",
    "flatMap",
    "filter",
    "forEach",
    "forEachOrdered",
    "anyMatch",
    "allMatch",
    "noneMatch",
    "peek",
    "mapToInt",
    "mapToLong",
    "mapToDouble",
    "mapToObj",
    "takeWhile",
    "dropWhile",
    "ifPresent",
    "ifPresentOrElse"
  );
  private static final Set<String> KEEP_ELEMENTS = Set.of(
    "toList",
    "sorted",
    "distinct",
    "limit",
    "skip",
    "findFirst",
    "findAny",
    "or",
    "stream",
    "unordered",
    "parallel",
    "sequential",
    "boxed",
    "min",
    "max",
    "iterator",
    "spliterator"
  );
  private static final Set<String> UNWRAP = Set.of(
    "next",
    "get",
    "orElseThrow",
    "orElse",
    "orElseGet",
    "getFirst",
    "getLast"
  );
  private static final Set<String> READ_NOTHING = Set.of("isPresent", "isEmpty", "count", "size", "hashCode");

  private final ProcessingEnvironment env;
  private final Trees trees;
  private final CompilationUnitTree unit;
  private final PropertySystem<TypeMirror> props;
  private final ReadsAll<TypeMirror> reads;
  private final String field;
  private final String word;
  private final TypeMirror source;
  private final BiFunction<VariableElement, String, String> mapperNote;
  private final Consumer<VariableElement> handedWhole;
  private final List<ReadsAll.Path<TypeMirror>> paths = new ArrayList<>();
  private final Set<String> notes = new LinkedHashSet<>();
  private final Set<String> blind = new LinkedHashSet<>();
  private final Map<String, Flow> bound = new HashMap<>();

  /**
   * @param mapperNote the note for a mapper field a lambda hands the place of a value to, or null
   *     where none
   * @param handedWhole takes a mapper field a lambda hands the source, or a case of it, which reads
   *     for this chain what it reads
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
    final Consumer<VariableElement> handedWhole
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
    bound.put(lambda.getParameters().getFirst().getName().toString(), new Flow(List.of(), source, false));
    final var result = eval(body);
    // The source itself given as the value reads every property of it.
    if (result != null && result.hops().isEmpty()) paths.add(new ReadsAll.Path<>(List.of(), word));
    else use(result, null);
    return new ReadsAll.Reads<>(List.copyOf(paths), Map.of(), Set.of(), List.copyOf(notes), List.copyOf(blind));
  }

  /**
   * Counts {@code flow} read whole, noting {@code why} where it holds a class of the application.
   */
  private void use(final Flow flow, final String why) {
    if (flow == null || flow.hops().isEmpty()) return;
    if (reads.inside(flow.type()) == null) {
      // A value holding no class of the application, as a map's key read where the map stands,
      // reads its place through: what else the place holds is still asked about.
      final var hops = new ArrayList<>(flow.hops());
      hops.add(new ReadsAll.Hop<>(flow.hops().getLast().owner(), ReadsAll.THROUGH_ONLY));
      paths.add(new ReadsAll.Path<>(List.copyOf(hops), word));
      return;
    }
    paths.add(new ReadsAll.Path<>(flow.hops(), word));
    if (why != null && application(flow.type())) notes.add(ChainWording.readWholeBecause(field, place(flow), why));
  }

  /** The value {@code tree} evaluates to, where it flows from the parameter; else null. */
  private Flow eval(final ExpressionTree tree) {
    return switch (tree) {
      case null -> null;
      case IdentifierTree identifier -> bound.get(identifier.getName().toString());
      case ParenthesizedTree parenthesized -> eval(parenthesized.getExpression());
      case TypeCastTree cast -> eval(cast.getExpression());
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
        use(eval(unary.getExpression()), null);
        yield null;
      }
      case ConditionalExpressionTree conditional -> {
        // A condition reads its value, as an operator's operand does.
        use(eval(conditional.getCondition()), null);
        final var yes = eval(conditional.getTrueExpression());
        final var no = eval(conditional.getFalseExpression());
        if (yes == null) yield no;
        if (no != null && !no.hops().equals(yes.hops())) use(no, null);
        yield yes;
      }
      case InstanceOfTree instance -> {
        final var value = eval(instance.getExpression());
        if (instance.getPattern() != null) bind(instance.getPattern(), value);
        yield null;
      }
      case SwitchExpressionTree switched -> switched(switched);
      case ArrayAccessTree access -> {
        final var array = eval(access.getExpression());
        eval(access.getIndex());
        yield array == null || array.type().getKind() != TypeKind.ARRAY
          ? null
          : array.element(((ArrayType) array.type()).getComponentType());
      }
      case NewClassTree created -> {
        for (final var argument : created.getArguments())
          use(eval(argument), "a lambda builds a " + created.getIdentifier() + " of it");
        yield null;
      }
      case LambdaExpressionTree nested -> {
        if (nested.getBody() instanceof ExpressionTree body) use(eval(body), null);
        else unfollowed(nested.getBody());
        yield null;
      }
      default -> {
        unfollowed(tree);
        yield null;
      }
    };
  }

  /** Counts every value of the parameter {@code tree} names read whole, noting it. */
  private void unfollowed(final Tree tree) {
    new TreeScanner<Void, Void>() {
      @Override
      public Void visitIdentifier(final IdentifierTree identifier, final Void unused) {
        use(bound.get(identifier.getName().toString()), "a lambda uses it in a way mapAll does not follow");
        return null;
      }
    }
      .scan(tree, null);
  }

  /** A comparison with null reads nothing; any other operator reads its operands whole. */
  private Flow binary(final BinaryTree binary) {
    final var left = eval(binary.getLeftOperand());
    final var right = eval(binary.getRightOperand());
    final var kind = binary.getKind();
    if (kind == Tree.Kind.EQUAL_TO || kind == Tree.Kind.NOT_EQUAL_TO) {
      if (isNull(binary.getLeftOperand()) || isNull(binary.getRightOperand())) return null;
      use(left, "a lambda compares it");
      use(right, "a lambda compares it");
      return null;
    }
    final var why = kind == Tree.Kind.PLUS ? "a lambda turns it into text" : null;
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
    if (on != null && !on.wraps() && jdk(on.type())) {
      // A value of the JDK: a method the walk understands follows what it holds; any other reads it
      // whole, and says so where it holds a class of the application.
      final var held = held(on, name, arguments, call);
      if (held != UNDERSTOOD_NOTHING) return held;
      unseen(on, called(method, name));
      for (final var argument : arguments) use(eval(argument), null);
      return null;
    }
    if (on != null && !on.wraps()) {
      final var property = arguments.isEmpty() ? reads.propertyRead(on.type(), name) : null;
      if (property != null) {
        final var hops = new ArrayList<>(on.hops());
        hops.add(new ReadsAll.Hop<>(env.getTypeUtils().erasure(on.type()), property));
        return new Flow(List.copyOf(hops), typeOf(call), false);
      }
      if (on.hops().isEmpty()) {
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
        final var handed = eval(arguments.getFirst());
        for (final var argument : arguments.subList(1, arguments.size())) use(eval(argument), null);
        return handed;
      }
      if (HOLDING.contains(owner + "." + name) && arguments.size() == 1) {
        // A holder of the JDK made of one value, or of an array's elements, holds it at its place.
        final var handed = eval(arguments.getFirst());
        if (handed == null) return null;
        if (handed.type().getKind() == TypeKind.ARRAY && !name.equals("ofNullable")) {
          return new Flow(handed.hops(), ((ArrayType) handed.type()).getComponentType(), true);
        }
        return new Flow(handed.hops(), handed.type(), true);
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
        if (handed.hops().isEmpty()) {
          handedWhole.accept(mapper);
          continue;
        }
        use(handed, null);
        final var note = mapperNote.apply(mapper, place(handed));
        if (note != null) notes.add(note);
        continue;
      }
      if (handed != null && handed.hops().isEmpty()) handedWhole(method, name);
      use(handed, method == null ? null : called(method, name) + " takes it whole");
    }
    return null;
  }

  /**
   * A call named {@code name} on {@code on}, a stream or an {@code Optional} of elements at its
   * place.
   */
  private Flow wrapped(
    final Flow on,
    final String name,
    final List<? extends ExpressionTree> arguments,
    final MethodInvocationTree call
  ) {
    if (ELEMENT_FUNCTIONS.contains(name) && !arguments.isEmpty()) {
      final var given = apply(arguments.getFirst(), on.element(on.type()));
      for (final var rest : arguments.subList(1, arguments.size())) use(eval(rest), null);
      if (name.startsWith("map") || name.equals("flatMap")) return given == null
        ? null
        : new Flow(given.hops(), given.type(), true);
      return name.equals("filter") || name.equals("peek") || name.equals("takeWhile") || name.equals("dropWhile")
        ? on
        : null;
    }
    if (KEEP_ELEMENTS.contains(name)) {
      for (final var argument : arguments) eval(argument);
      return on;
    }
    if (UNWRAP.contains(name)) {
      for (final var argument : arguments) use(eval(argument), null);
      return on.element(on.type());
    }
    if (READ_NOTHING.contains(name)) {
      sized(on);
      return null;
    }
    // Any other method on a stream's or an Optional's elements reads them whole, unseen.
    unseen(on.element(on.type()), "Stream." + name);
    for (final var argument : arguments) unfollowed(argument);
    return null;
  }

  /**
   * Applies the function {@code function} to {@code element}: a lambda's parameter bound to it, or
   * a method reference read as a step; the value it gives, where that flows from the parameter.
   */
  private Flow apply(final ExpressionTree function, final Flow element) {
    if (function instanceof LambdaExpressionTree lambda && lambda.getParameters().size() == 1) {
      bound.put(lambda.getParameters().getFirst().getName().toString(), element);
      if (lambda.getBody() instanceof ExpressionTree body) return eval(body);
      unfollowed(lambda.getBody());
      return null;
    }
    if (function instanceof MemberReferenceTree reference) {
      final var method =
        trees.getElement(TreePath.getPath(unit, reference)) instanceof ExecutableElement executable ? executable : null;
      if (method != null && !method.getModifiers().contains(Modifier.STATIC) && method.getParameters().isEmpty()) {
        final var property = reads.propertyRead(element.type(), method.getSimpleName().toString());
        if (property != null) {
          final var hops = new ArrayList<>(element.hops());
          hops.add(new ReadsAll.Hop<>(env.getTypeUtils().erasure(element.type()), property));
          return new Flow(List.copyOf(hops), method.getReturnType(), false);
        }
      }
      use(element, method == null ? null : called(method, method.getSimpleName().toString()) + " takes it whole");
      return null;
    }
    eval(function);
    use(element, "a lambda hands it to a function mapAll does not follow");
    return null;
  }

  /** Binds the variables {@code pattern} declares to what it matches of {@code value}. */
  private void bind(final Tree pattern, final Flow value) {
    switch (pattern) {
      case BindingPatternTree binding -> {
        if (value == null) return;
        // The variable holds the value as the pattern's type, a case of a sealed type included.
        final var type = trees.getTypeMirror(TreePath.getPath(unit, binding.getVariable().getType()));
        bound.put(
          binding.getVariable().getName().toString(),
          new Flow(value.hops(), type == null || type.getKind() == TypeKind.ERROR ? value.type() : type, false)
        );
      }
      case DeconstructionPatternTree deconstruction -> {
        final var type = trees.getTypeMirror(TreePath.getPath(unit, deconstruction.getDeconstructor()));
        final var record = type == null ? null : env.getTypeUtils().asElement(type);
        final var components =
          record instanceof TypeElement element ? element.getRecordComponents() : List.<RecordComponentElement>of();
        final var nested = deconstruction.getNestedPatterns();
        for (var i = 0; i < nested.size(); i++) {
          if (value == null || i >= components.size()) {
            bind(nested.get(i), null);
            continue;
          }
          final var hops = new ArrayList<>(value.hops());
          hops.add(new ReadsAll.Hop<>(env.getTypeUtils().erasure(type), components.get(i).getSimpleName().toString()));
          bind(nested.get(i), new Flow(List.copyOf(hops), components.get(i).asType(), false));
        }
      }
      default -> {
      }
    }
  }

  /** A switch expression: each case's patterns bound to the selector, each body evaluated. */
  private Flow switched(final SwitchExpressionTree switched) {
    final var selector = eval(switched.getExpression());
    Flow given = null;
    var compared = false;
    for (final CaseTree each : switched.getCases()) {
      for (final var label : each.getLabels()) {
        if (label instanceof PatternCaseLabelTree patterned) bind(patterned.getPattern(), selector);
        else if (!(label instanceof DefaultCaseLabelTree)) compared = true;
      }
      if (each.getBody() instanceof ExpressionTree body) {
        final var value = eval(body);
        if (given == null) given = value;
        else use(value, null);
      } else if (each.getBody() != null) {
        unfollowed(each.getBody());
      }
    }
    // A case of a constant compares the selector with it, which reads the selector whole.
    if (compared) use(selector, null);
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
      FieldRows.mapperTyped(variable)
      ? variable
      : null;
  }

  private TypeMirror typeOf(final ExpressionTree tree) {
    final var type = trees.getTypeMirror(TreePath.getPath(unit, tree));
    return type == null ? env.getTypeUtils().getNoType(TypeKind.NONE) : type;
  }

  /**
   * The element type of {@code type} where it is a collection or an {@code Optional}; else null.
   */
  private TypeMirror elementOf(final TypeMirror type) {
    return type == null ? null : reads.elementOf(type);
  }

  /** What {@link #held} answers for a method of a holder the walk does not understand. */
  private static final Flow UNDERSTOOD_NOTHING = new Flow(List.of(), null, false);

  /**
   * The static methods of the JDK that make a holder of their one argument, or of an array's
   * elements.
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
   * place; or a stream or a collection of its elements; else {@link #UNDERSTOOD_NOTHING}.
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
      // A holder's size reads the holder alone; the length of a text read where a map stands reads
      // the text.
      if (element != null) sized(on);
      else use(on, null);
      return null;
    }
    if (element != null && optional(type)) return wrapped(new Flow(on.hops(), element, true), name, arguments, call);
    final var handedOn = arguments.isEmpty() ? reads.elementStep(type, name) : null;
    if (handedOn != null) return on.element(handedOn);
    if (element == null) return UNDERSTOOD_NOTHING;
    switch (name) {
      case "stream", "parallelStream", "iterator" -> {
        return arguments.isEmpty() ? new Flow(on.hops(), element, true) : UNDERSTOOD_NOTHING;
      }
      case "values", "keySet", "entrySet" -> {
        final var collection = elementOf(typeOf(call));
        return arguments.isEmpty() && collection != null ? new Flow(on.hops(), collection, true) : UNDERSTOOD_NOTHING;
      }
      case "get", "getOrDefault", "remove" -> {
        // A list's element at an index, a map's value at a key: the rest is a key or a default.
        if (arguments.isEmpty()) return UNDERSTOOD_NOTHING;
        for (final var argument : arguments) use(eval(argument), null);
        return on.element(element);
      }
      case "forEach" -> {
        if (arguments.size() != 1) return UNDERSTOOD_NOTHING;
        apply(arguments.getFirst(), on.element(element));
        return null;
      }
      default -> {
        return UNDERSTOOD_NOTHING;
      }
    }
  }

  /** Counts the container {@code flow} stands at read for its size alone, none of its elements. */
  private void sized(final Flow flow) {
    if (flow == null || flow.hops().isEmpty()) return;
    final var hops = new ArrayList<>(flow.hops());
    hops.add(new ReadsAll.Hop<>(flow.hops().getLast().owner(), ReadsAll.SIZE));
    paths.add(new ReadsAll.Path<>(List.copyOf(hops), word));
  }

  /**
   * Counts {@code flow} read whole where {@code method}, which the walk does not understand, takes
   * it, noting that telescope cannot see what it reads where the value holds a class of the
   * application.
   */
  private void unseen(final Flow flow, final String method) {
    if (flow == null) return;
    if (flow.hops().isEmpty()) {
      if (flow.wraps()) handedWhole(null, method);
      return;
    }
    final var inside = reads.inside(flow.type());
    if (inside == null) {
      use(flow, null);
      return;
    }
    paths.add(new ReadsAll.Path<>(flow.hops(), word));
    notes.add(ChainWording.unseenRead(field, place(flow), method, inside));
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

  /**
   * Whether {@code type} holds a class of the application, whose properties a mapAll asks about.
   */
  private boolean application(final TypeMirror type) {
    return type != null && reads.inside(type) != null;
  }

  /** The place {@code flow} stands at, written from the source's simple name. */
  private String place(final Flow flow) {
    final var place = new StringBuilder(env.getTypeUtils().asElement(source).getSimpleName());
    for (final var hop : flow.hops()) place.append('.').append(hop.property());
    return place.toString();
  }

  private static String called(final ExecutableElement method, final String name) {
    return method == null ? name : method.getEnclosingElement().getSimpleName() + "." + name;
  }
}
