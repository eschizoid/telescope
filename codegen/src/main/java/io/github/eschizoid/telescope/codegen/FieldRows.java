package io.github.eschizoid.telescope.codegen;

import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.PrimitiveTypeTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;
import io.github.eschizoid.telescope.internal.pairing.ChainRules;
import io.github.eschizoid.telescope.internal.pairing.ChainWording;
import io.github.eschizoid.telescope.internal.pairing.ExceptRules;
import io.github.eschizoid.telescope.internal.pairing.GeneratedNames;
import io.github.eschizoid.telescope.internal.pairing.PairWalk;
import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import io.github.eschizoid.telescope.internal.pairing.Property;
import io.github.eschizoid.telescope.internal.pairing.PropertyNames;
import io.github.eschizoid.telescope.internal.pairing.ReadsAll;
import io.github.eschizoid.telescope.internal.pairing.RefusalLayout;
import io.github.eschizoid.telescope.internal.pairing.SourceWrites;
import io.github.eschizoid.telescope.internal.pairing.TextFormats;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.NestingKind;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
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

/**
 * Reads the rows of a {@code @Bridge} field's {@code Telescope.mapper(...)} or {@code
 * Telescope.mapperForward(...)} initializer into the configuration the bridge emitter takes for a
 * pair. A row the generated bridge cannot express is refused by name, on the row.
 *
 * <p>The rows are read during a processing round, when the bridge can still be written. The tree
 * API resolves a method reference there by attributing the expression on demand, so a row names the
 * accessor or method its reference resolves to rather than one guessed from its text. Every
 * initializer the reader accepts holds only class literals, method references, literals and other
 * fields, so nothing it attributes is a lambda or class body the compiler attributes again later.
 *
 * <p>A converter, a supplier, a default and a constant are each compiled as a small class the
 * reader writes beside the bridge: a {@code BridgeFn} for a conversion, a {@code Supplier} for a
 * value the target is filled with. The bridge converts through such a class as it converts through
 * a class a row names, so every check the emitter makes on a conversion or a supplier applies to
 * the row unchanged.
 */
final class FieldRows {

  static final String TELESCOPE_FQN = "io.github.eschizoid.telescope.Telescope";

  /** The name of the source a generated bridge's {@code forward} is handed. */
  static final String SOURCE = "s";

  private static final String MAPPING_FQN = "io.github.eschizoid.telescope.mapping.Mapping";
  private static final Set<String> HINTS = Set.of("writeBean", "writeBeans");
  private static final String BRIDGE_FQN = "io.github.eschizoid.telescope.annotations.Bridge";
  private static final Set<String> FACTORIES = Set.of("mapper", "mapperForward");
  private static final Set<String> DISPATCHING = Set.of("mapper", "mapperForward");
  private static final Set<String> ROW_FACTORIES = Set.of(
    "to",
    "toOneWay",
    "toOrElse",
    "toOrElseGet",
    "toFormatted",
    "toFormattedOneWay",
    "toFormattedNumber",
    "toFormattedNumberOneWay",
    "via",
    "drop",
    "constant",
    "compute",
    "zip",
    "when",
    "writeBean",
    "writeBeans",
    "backReference"
  );

  /** What the reader found for a field. */
  sealed interface Result permits Parsed, Refused {}

  /**
   * The configuration a field's rows declare. {@code classes} are the converter and supplier
   * classes the rows need written; {@code awaits} the classes, written by this compilation, that
   * must exist before the bridge is planned. {@code computedFrom} holds, by target property, the
   * expression a {@code compute} row reading the source fills it with: a direct call on {@link
   * #SOURCE}, the source a generated {@code forward} is handed. {@code rowKinds} are the classes of
   * the rows the runtime builds from the same call, in order, and {@code rowAccessors} the accessor
   * methods each names, as {@code source>target}; the generated provider records both. {@code
   * beanStrategies} are the write strategies {@code writeBean} rows name, by the qualified name of
   * the class each is keyed to, and {@code defaultStrategy} the one a {@code writeBeans} row names,
   * or null. {@code backReferences} are the properties {@code backReference} rows name, by the
   * qualified name of the element class each is keyed to, and {@code backReferenceTypes} the
   * qualified name of the class each one's getter returns.
   */
  record Parsed(
    TypeElement source,
    TypeElement target,
    boolean strict,
    Set<String> drops,
    Map<String, String> renames,
    Map<String, List<String>> fanouts,
    Map<String, String> transforms,
    Map<String, String> transformMethods,
    Set<String> forwardOnly,
    Map<String, String> viaMappers,
    Map<String, String> computes,
    Map<String, String> computedFrom,
    List<String> rowKinds,
    List<String> rowAccessors,
    List<GeneratedClass> classes,
    Set<String> awaits,
    Map<String, String> beanStrategies,
    String defaultStrategy,
    List<SourcePath> sourcePaths,
    List<TargetPath> targetPaths,
    List<PathToPath> pathsToPaths,
    Map<String, Gate> gatedTargets,
    Map<Integer, Gate> gatedPaths,
    Map<String, String> backReferences,
    Map<String, String> backReferenceTypes,
    List<ServiceUse> services,
    // For a field initialised by a map(...).to(...) chain, its words as the shared pair walk
    // reads
    // them; null for every other field.
    List<PairWalk.KeyedRow<TypeMirror>> chain,
    // For a chain mapping one enum into another, its set(constant).from(...) words, in order;
    // null for every other field.
    List<ChainRules.ConstantWord> constants,
    // A nested class a chain this chain names maps, which leaves that chain on the runtime path,
    // and this one with it; null where there is none.
    TypeElement nestedThrough,
    // A mapper field compiled apart whose generated class is not on the class path, which leaves
    // this chain on the runtime path; null where there is none.
    VariableElement apartMapper,
    // The generated classes of mapper fields compiled apart that this chain calls, each with the
    // field as a refusal names it; empty where there is none.
    Map<String, String> apartCalls,
    // For a chain, the static methods its generated mapper declares for its words: a from of
    // steps
    // that are not all properties, and each orElse. Empty for every other field.
    List<String> chainMethods,
    // For a chain, the orElse helper of each from(step, MAPPER) word, by the target property it
    // fills: the bridge passes what the mapper makes through it. Empty for every other field.
    Map<String, String> throughDefaults,
    // For a chain, the chain field of this compilation, as Carrier#FIELD, whose mapper converts
    // a source property as a pair below this one, by the property. Empty for every other field.
    Map<String, String> ownLanes,
    // For a chain, each from whose value names the entity its target property refers to, which
    // the bridge makes the reference from. Empty for every other field.
    List<FromReference> fromReferences,
    // For a chain, the mapper fields its each words name, each as Carrier#FIELD by the carrier's
    // qualified name. Empty for every other field.
    List<String> eachNamed,
    // For a mapAll(...) chain, what it insists is read: whether it is one, what its words read,
    // the chains it hands the whole source to, which read for it, and what its except names.
    MapAll mapAll
  ) implements Result {
    /**
     * How {@code side} is rebuilt: the strategy a {@code writeBean} row keyed to it names, else the
     * {@code writeBeans} default, else {@code AUTO}.
     */
    String writeStrategyOf(final TypeElement side) {
      final var keyed = beanStrategies.get(side.getQualifiedName().toString());
      if (keyed != null) return keyed;
      return defaultStrategy != null ? defaultStrategy : "AUTO";
    }
  }

  /**
   * A {@code from} whose value names the entity target property {@code property} refers to: the
   * name of its last step, and the type of the value it gives, an identifier or a value carrying
   * one. Its method calls {@link #referMethod} on the value, which the bridge declares.
   */
  record FromReference(String property, String read, TypeMirror type) {}

  /**
   * The method of a chain's bridge that makes the reference target property {@code property} names.
   */
  static String referMethod(final String property) {
    return "__refer_" + property;
  }

  /**
   * A row reading the source through a path into the target property {@code target}: the properties
   * the path steps through from the source, in order, and the method each is read by. {@code order}
   * is the row's place among the field's rows.
   */
  record SourcePath(String target, List<String> properties, List<String> methods, int order) {
    /** The properties the path steps through, joined with dots, as the shared spec names it. */
    String name() {
      return String.join(".", properties);
    }
  }

  /**
   * A row writing the source property {@code source} into the target through a path: the properties
   * the path steps through from the target, in order, and the method each is read by. {@code order}
   * is the row's place among the field's rows.
   */
  record TargetPath(String source, List<String> properties, List<String> methods, int order) {
    /** The properties the path steps through, joined with dots, as the shared spec names it. */
    String name() {
      return String.join(".", properties);
    }
  }

  /**
   * A row reading the source through one path and writing the value into the target through
   * another: {@code read} steps through the source, with no target property, and {@code written}
   * through the target, with no source property. Both carry the row's place among the field's rows.
   */
  record PathToPath(SourcePath read, TargetPath written) {}

  /**
   * The predicate a {@code when(...)} row gates its inner row on, and what a failure of it names:
   * {@code predicate} is a {@code Predicate} written as Java, a {@code static final} field holding
   * one when {@code held}, and otherwise a method reference that takes a cast to the type it tests;
   * {@code inner} the class of the row the runtime builds for the inner row, and {@code
   * sourceField} the method name of the source accessor it names, or null. A gated row's target
   * property is the key of {@link Parsed#gatedTargets}, and a gated path's place among the rows the
   * key of {@link Parsed#gatedPaths}.
   */
  record Gate(String predicate, boolean held, String inner, String sourceField, boolean served) {
    Gate(final String predicate, final boolean held, final String inner, final String sourceField) {
      this(predicate, held, inner, sourceField, false);
    }

    /** The Java expression testing {@code value}, of type {@code type}. */
    String test(final String type, final String value) {
      if (served) return "((java.lang.Boolean) " + predicate.replace(SERVED_VALUE, value) + ")";
      return held
        ? predicate + ".test(" + value + ")"
        : "((java.util.function.Predicate<? super " + type + ">) " + predicate + ").test(" + value + ")";
    }
  }

  /** Where the value a service predicate tests stands in its expression. */
  private static final String SERVED_VALUE = "$value$";

  /**
   * A row calling a service: the service's class and the row as it is written, as {@code
   * compute(OrderLine::getUnitPrice, service(Catalog::price))}, in the words the runtime path names
   * it by.
   */
  record ServiceUse(TypeElement service, String row, String explain, TypeElement referenced) {
    /** A row's call on {@code service}, which makes no reference. */
    ServiceUse(final TypeElement service, final String row, final String explain) {
      this(service, row, explain, null);
    }
  }

  /**
   * The name of the parameter the methods of a generated bridge take {@code service} by, the same
   * in every bridge, so a bridge hands a bridge it calls the services that one takes by name.
   */
  static String serviceVariable(final TypeElement service, final Elements elements) {
    return "__svc_" + elements.getBinaryName(service).toString().replace('.', '_').replace('$', '_');
  }

  /** The qualified name of the type a row's service form takes a function of a value as. */
  static final String SERVICE_CALL_FQN = "io.github.eschizoid.telescope.mapping.ServiceCall";

  /** The qualified name of the type a row's service form takes a value asked of a service as. */
  static final String SERVICE_SUPPLIER_FQN = "io.github.eschizoid.telescope.mapping.ServiceSupplier";

  /**
   * Whether parameter {@code index} of the row factory {@code row} takes a value asked of a
   * service.
   */
  static boolean takesSupplier(final ExecutableElement row, final int index) {
    return (
      row.getParameters().get(index).asType() instanceof DeclaredType type &&
      ((TypeElement) type.asElement()).getQualifiedName().contentEquals(SERVICE_SUPPLIER_FQN)
    );
  }

  /** Whether parameter {@code index} of the row factory {@code row} takes a service form. */
  static boolean takesService(final ExecutableElement row, final int index) {
    if (row.getParameters().size() <= index) return false;
    if (!(row.getParameters().get(index).asType() instanceof DeclaredType type)) return false;
    final var name = ((TypeElement) type.asElement()).getQualifiedName();
    return name.contentEquals(SERVICE_CALL_FQN) || name.contentEquals(SERVICE_SUPPLIER_FQN);
  }

  /** The rows a {@code when(...)} row gates, by the class the runtime builds for each. */
  private static final Set<String> GATED = Set.of(
    "TelescopeTo",
    "FromTelescopeTo",
    "TelescopeToTelescope",
    "Constant",
    "Compute",
    "ComputeFromSource"
  );

  /** A class the reader writes beside the bridge, by qualified name, with its source. */
  record GeneratedClass(String qualifiedName, String source, String service) {
    GeneratedClass(final String qualifiedName, final String source) {
      this(qualifiedName, source, null);
    }
  }

  /**
   * A row, or the field, the reader refuses, with the tree to report it on (null for the field). A
   * null message is a call javac cannot resolve, which javac reports itself.
   */
  record Refused(Tree at, String message) implements Result {
    static Refused javacReports(final Tree at) {
      return new Refused(at, null);
    }
  }

  private final ProcessingEnvironment env;
  private final Trees trees;

  FieldRows(final ProcessingEnvironment env, final Trees trees) {
    this.env = env;
    this.trees = trees;
  }

  /**
   * What writes a property of a chain's target, by its class and the property: the parameter of the
   * setter, constructor or builder member the class is built through, or null where none is known.
   * A chain refuses a null for a property it writes as a primitive.
   */
  private BiFunction<TypeElement, String, TypeMirror> writers;

  /** These rows, reading what writes a property of a chain's target through {@code writers}. */
  FieldRows writtenBy(final BiFunction<TypeElement, String, TypeMirror> writers) {
    this.writers = writers;
    return this;
  }

  /**
   * The simple name of the bridge a {@code @Bridge} field declares for {@code source} and {@code
   * target}, written in the package of the field's class: named by the pair, which one declaration
   * per pair keeps unique, so renaming or moving the field leaves it as it is.
   */
  static String bridgeSimpleName(final TypeElement source, final TypeElement target) {
    return source.getSimpleName() + "To" + target.getSimpleName() + "Bridge";
  }

  /**
   * The constant a generated mapper holds naming the field it was written for, as {@code
   * shop.OrderMappers#ORDER}.
   */
  static final String MAPPER_FIELD = "MAPPER_FIELD";

  /**
   * The simple name of the class the chain {@code field} holds is generated as, after the class
   * declaring the field and the field, so two fields of one pair get two classes.
   */
  static String chainSimpleName(final VariableElement field) {
    return chainSimpleName(field.getEnclosingElement().getSimpleName().toString(), field.getSimpleName().toString());
  }

  /**
   * The simple name of the class generated for the chain field {@code field} of {@code declaring}.
   */
  static String chainSimpleName(final String declaring, final String field) {
    return GeneratedNames.simple(List.of(declaring), field);
  }

  /** The chain field {@code field} as {@code Carrier#FIELD}, the key of the pairs below it. */
  static String chainKey(final VariableElement field) {
    return ((TypeElement) field.getEnclosingElement()).getQualifiedName() + "#" + field.getSimpleName();
  }

  /**
   * The simple name of the bridge {@code field} declares, read from the pair its {@code
   * TwoWayMapper<A, B>} or {@code Mapper<A, B>} type names, else from the class literals of its
   * initializer, or null when neither names the pair.
   */
  String bridgeSimpleName(final VariableElement field) {
    if (field.asType() instanceof DeclaredType declared && declared.getTypeArguments().size() == 2) {
      final var source = declared.getTypeArguments().get(0);
      final var target = declared.getTypeArguments().get(1);
      if (
        source instanceof DeclaredType s &&
        s.asElement() instanceof TypeElement sourceType &&
        target instanceof DeclaredType t &&
        t.asElement() instanceof TypeElement targetType
      ) {
        return bridgeSimpleName(sourceType, targetType);
      }
    }
    final var call = initializerCall(field);
    final var path = trees.getPath(field);
    if (call == null || path == null) return null;
    final var pair = literalPair(path.getCompilationUnit(), call, (TypeElement) field.getEnclosingElement());
    return pair == null ? null : bridgeSimpleName(pair.get(0), pair.get(1));
  }

  /** Whether {@code field} is declared as a {@code Mapper}, or a chain, which converts one way. */
  static boolean oneWayField(final VariableElement field) {
    return (
      field.asType() instanceof DeclaredType declared &&
      declared.asElement() instanceof TypeElement type &&
      (type.getQualifiedName().contentEquals("io.github.eschizoid.telescope.conversion.Mapper") ||
        type.getQualifiedName().contentEquals("io.github.eschizoid.telescope.MapChain"))
    );
  }

  /** {@code USER_DTO} as {@code UserDto}, and {@code userDto} as {@code UserDto}. */
  static String camel(final String name) {
    if (!name.equals(name.toUpperCase())) return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    final var out = new StringBuilder();
    for (final var part : name.toLowerCase().split("_")) {
      if (part.isEmpty()) continue;
      out.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
    }
    return out.toString();
  }

  /** Whether {@code element} carries {@code @Bridge}. */
  static boolean annotatedBridge(final Element element) {
    for (final var mirror : element.getAnnotationMirrors()) {
      final var type = (TypeElement) mirror.getAnnotationType().asElement();
      if (type.getQualifiedName().contentEquals(BRIDGE_FQN)) return true;
    }
    return false;
  }

  /** The mapper factory {@code call} invokes, by name, or null when it invokes none. */
  String factoryOf(final CompilationUnitTree unit, final MethodInvocationTree call) {
    if (
      !(elementAt(unit, call.getMethodSelect()) instanceof ExecutableElement method) ||
      !(method.getEnclosingElement() instanceof TypeElement owner) ||
      !owner.getQualifiedName().contentEquals(TELESCOPE_FQN)
    ) {
      return null;
    }
    final var name = method.getSimpleName().toString();
    return FACTORIES.contains(name) ? name : null;
  }

  /** The class a class-literal argument names, or null when the argument is not one. */
  TypeElement classLiteral(final CompilationUnitTree unit, final ExpressionTree arg) {
    if (!(arg instanceof MemberSelectTree select) || !select.getIdentifier().contentEquals("class")) return null;
    final var expr = select.getExpression();
    if (!(expr instanceof IdentifierTree) && !(expr instanceof MemberSelectTree)) return null;
    return elementAt(unit, expr) instanceof TypeElement type ? type : null;
  }

  /**
   * The class a class-literal argument names, resolved by its name as the compilation unit's
   * package, imports and enclosing classes resolve it, for a tree nothing has attributed yet; or
   * null when the argument is not a class literal or the name resolves to no class.
   */
  TypeElement classLiteralByName(
    final CompilationUnitTree unit,
    final ExpressionTree arg,
    final TypeElement enclosing
  ) {
    if (!(arg instanceof MemberSelectTree select) || !select.getIdentifier().contentEquals("class")) return null;
    return typeNamed(unit, select.getExpression().toString(), enclosing);
  }

  /**
   * The class {@code name} resolves to as the compilation unit's package, imports and enclosing
   * classes resolve it, read by name for a tree nothing has attributed yet; or null when it
   * resolves to no class the compilation has.
   */
  TypeElement typeByName(final CompilationUnitTree unit, final String name, final TypeElement enclosing) {
    return typeNamed(unit, name, enclosing);
  }

  private TypeElement typeNamed(final CompilationUnitTree unit, final String name, final TypeElement enclosing) {
    final var elements = env.getElementUtils();
    final var candidates = new ArrayList<String>();
    for (Element at = enclosing; at instanceof TypeElement type; at = type.getEnclosingElement()) {
      candidates.add(type.getQualifiedName() + "." + name);
    }
    final var dot = name.indexOf('.');
    final var head = dot < 0 ? name : name.substring(0, dot);
    final var tail = dot < 0 ? "" : name.substring(dot);
    for (final var imported : unit.getImports()) {
      if (imported.isStatic()) continue;
      final var text = imported.getQualifiedIdentifier().toString();
      if (text.endsWith("." + head)) candidates.add(text + tail);
      else if (text.endsWith(".*")) candidates.add(text.substring(0, text.length() - 1) + name);
    }
    final var pkg = unit.getPackageName() == null ? "" : unit.getPackageName().toString();
    candidates.add(pkg.isEmpty() ? name : pkg + "." + name);
    candidates.add("java.lang." + name);
    candidates.add(name);
    for (final var candidate : candidates) {
      final var type = elements.getTypeElement(candidate);
      if (type != null) return type;
    }
    return null;
  }

  /**
   * Whether {@code initializer}, the call initialising {@code field}, names as the start of a call
   * chain a class whose simple name ends in {@code Telescope} that the compilation does not have
   * yet: a navigator a processor writes in this round. Read by name, so nothing is attributed
   * before the class exists, which would leave the initializer typed against a class that is
   * missing. A field with no such call names none.
   */
  boolean namesUnwrittenNavigator(final VariableElement field, final MethodInvocationTree initializer) {
    final var unit = trees.getPath(field).getCompilationUnit();
    final var enclosing = (TypeElement) field.getEnclosingElement();
    final var missing = new boolean[1];
    new TreeScanner<Void, Void>() {
      @Override
      public Void visitMemberSelect(final MemberSelectTree node, final Void unused) {
        if (node.getExpression() instanceof IdentifierTree named) unwritten(named.getName().toString());
        return super.visitMemberSelect(node, unused);
      }

      private void unwritten(final String name) {
        if (name.endsWith("Telescope") && !name.equals("Telescope") && typeNamed(unit, name, enclosing) == null) {
          missing[0] = true;
        }
      }
    }
      .scan(initializer, null);
    return missing[0];
  }

  /**
   * What keeps a {@code @Bridge} field or a chain from being read: a type the compilation does not
   * have, which {@code declaring} names as a supertype, where {@code property} is null, or as the
   * type of its property or method {@code property}. {@code awaited} where a source of this
   * compilation names it: javac enters the sources again each round, so a later round may supply
   * the type. A class file's missing type stays missing for the whole compilation once javac has
   * read the class, whatever a later round writes.
   */
  record Unread(TypeElement declaring, String property, TypeMirror missing, boolean awaited) {}

  /** Whether a field is read in this round, waits for a later one, or is never read. */
  enum Ready {
    NOW,
    LATER,
    NEVER,
  }

  /**
   * What keeps a {@code @Bridge} field, a {@code map} chain or an {@code apply} chain declared in
   * {@code outermost}, a top-level class, or in a class nested in it, from being read ({@link
   * #unread}), one a later round may supply first, or null where nothing does. Reading one field's
   * rows can type the initializers of the others in its class, and javac keeps an error it reports
   * then, so the fields of such a class are read together, once nothing they reach is missing.
   */
  Unread classUnread(final TypeElement outermost) {
    final var pending = new ArrayList<TypeElement>(List.of(outermost));
    Unread lacking = null;
    while (!pending.isEmpty()) {
      final var type = pending.removeLast();
      pending.addAll(ElementFilter.typesIn(type.getEnclosedElements()));
      for (final var declared : ElementFilter.fieldsIn(type.getEnclosedElements())) {
        if (!(trees.getTree(declared) instanceof VariableTree tree)) continue;
        if (!bridgeAnnotated(tree) && chainSides(declared).isEmpty() && applySides(tree.getInitializer()) == null) {
          continue;
        }
        final var reached = unread(declared, initializerCall(declared));
        if (reached != null && reached.awaited()) return reached;
        if (lacking == null) lacking = reached;
      }
    }
    return lacking;
  }

  /**
   * What keeps {@code initializer}, the call initialising {@code field}, from being read, or null
   * where nothing does. A type a source of this compilation names but the compilation does not have
   * yet, as one a later round writes, keeps it wherever the call reaches it: as a supertype, at any
   * depth, of a class enclosing the field, whose inherited member types the rows may name; of a
   * class the call names as a literal or as a method reference's qualifier, whose inherited
   * properties the mapper pairs and whose inherited methods a converter may call; of a class a
   * referenced method returns, or a type argument of it, whose inherited accessors a path's next
   * step may read; or of a class of a pair the mapper walks below the call's own pair, through
   * properties, containers and the cases of sealed types ({@link #walkReachesUnread}), whose
   * inherited properties that pair's mapper pairs; of a case a sealed type permits, which decides
   * the case a value converts to; of a class nested in a class of a pair, or returned by a static
   * method of it taking nothing, as a builder, whose members decide how the class is written; and
   * as the type of a property the mapper pairs or of a method a reference names. Such a class lacks
   * every member it inherits through the missing supertype, and javac reports an error it meets
   * while typing a row against it even after the supertype is written.
   *
   * <p>A type a class file names stays missing, so it keeps the call only where the mapper reads
   * what depends on it: a supertype of a class whose properties the mapper pairs, or of a method
   * reference's qualifier that lacks the method named, which it may inherit through the missing
   * supertype; and the type of a property the mapper pairs. A class passed across unchanged, or a
   * method its class declares, reads nothing through it.
   *
   * <p>The classes are looked up by name, so nothing is attributed; a name the lookup is not
   * certain of reaches none.
   */
  Unread unread(final VariableElement field, final MethodInvocationTree initializer) {
    final var enclosing = (TypeElement) field.getEnclosingElement();
    for (Element at = enclosing; at instanceof TypeElement type; at = type.getEnclosingElement()) {
      final var awaited = awaitedSupertype(type);
      if (awaited != null) return awaited;
    }
    if (initializer == null) return null;
    final var unit = trees.getPath(field).getCompilationUnit();
    final var reached = new Unread[1];
    new TreeScanner<Void, Void>() {
      @Override
      public Void visitMemberReference(final MemberReferenceTree node, final Void unused) {
        final var named = scopedType(unit, node.getQualifierExpression(), enclosing);
        if (named != null && reached[0] == null) reached[0] = referenceUnread(named, node);
        return super.visitMemberReference(node, unused);
      }

      @Override
      public Void visitMemberSelect(final MemberSelectTree node, final Void unused) {
        if (node.getIdentifier().contentEquals("class")) {
          final var named = scopedType(unit, node.getExpression(), enclosing);
          if (reached[0] == null && named != null) reached[0] = awaitedSupertype(named);
        }
        return super.visitMemberSelect(node, unused);
      }
    }
      .scan(initializer, null);
    if (reached[0] != null) return reached[0];
    final var chain = chainSides(field);
    final var apply = applySides(initializer);
    final List<? extends ExpressionTree> sides =
      chain.size() == 2 ? chain : apply != null ? apply : initializer.getArguments();
    return walkReachesUnread(unit, sides, enclosing);
  }

  /**
   * The class literals {@code apply(...)} and its {@code to(...)} name, where {@code initializer}
   * is an {@code apply} chain, or null.
   */
  private static List<ExpressionTree> applySides(final ExpressionTree initializer) {
    final var calls = initializer == null ? null : ApplyWords.calls(initializer);
    if (calls == null) return null;
    return List.of(calls.get(0).getArguments().getFirst(), calls.get(1).getArguments().getFirst());
  }

  /**
   * What keeps a method reference qualified by {@code named} from being read: a supertype of {@code
   * named} a later round may write, which may bring the method; the type a method of that name
   * returns, where a later round may write it or a supertype of it, whose members a next step may
   * read; or, where {@code named} has no method of that name, a supertype of it that stays missing,
   * through which it may inherit one. Null where none does.
   */
  private Unread referenceUnread(final TypeElement named, final MemberReferenceTree node) {
    final var awaited = awaitedSupertype(named);
    if (awaited != null) return awaited;
    if (node.getMode() == MemberReferenceTree.ReferenceMode.NEW) return null;
    var found = false;
    for (final var method : ElementFilter.methodsIn(env.getElementUtils().getAllMembers(named))) {
      if (!method.getSimpleName().contentEquals(node.getName())) continue;
      found = true;
      final var declaring = (TypeElement) method.getEnclosingElement();
      final var returned = typeUnread(
        method.getReturnType(),
        declaring,
        "method " + method.getSimpleName(),
        fromSource(declaring)
      );
      if (returned != null && returned.awaited()) return returned;
    }
    return found ? null : lackedSupertype(named);
  }

  /**
   * What keeps a mapper from being read on the walk of the pair the first two of {@code args} name
   * as class literals, or null. A class of the pair, or of a pair below it whose properties the
   * mapper pairs, with a supertype that stays missing keeps it; so does a property it pairs whose
   * type, or a type argument of it at any depth, the compilation does not have, or has with a
   * supertype a later round may write ({@link #typeUnread}); so does a case of a sealed type it
   * meets ({@link #cases}), whose every case is walked against every case of the other side, and
   * what decides how a class of a pair is written ({@link #buildUnread}). The walk is the shared
   * {@link PairWalk} with no rows, which follows same-named properties, containers and optionals; a
   * property a row pairs under another name is reached by the referenced method's return instead.
   * Each property's type is checked before the walk decides where the property leads, and the walk
   * stops at the first that keeps it: deciding a pair makes type checks on the class's erasure,
   * which javac keeps from one round into the next, so a subtype check made on it once the
   * supertype exists would still fail. The walk visits each pair once, so it ends on a recursive
   * type.
   */
  private Unread walkReachesUnread(
    final CompilationUnitTree unit,
    final List<? extends ExpressionTree> args,
    final TypeElement enclosing
  ) {
    if (args.size() < 2) return null;
    final var source = literalClass(unit, args.get(0), enclosing);
    final var target = literalClass(unit, args.get(1), enclosing);
    if (source == null || target == null) return null;
    final var lacked = lackedSupertype(source);
    if (lacked != null) return lacked;
    final var lackedTarget = lackedSupertype(target);
    if (lackedTarget != null) return lackedTarget;
    for (final var side : List.of(source, target)) {
      final var building = buildUnread(side);
      if (building != null) return building;
    }
    final var props = new MirrorProps(env.getTypeUtils(), env.getElementUtils());
    try {
      new PairWalk<>(props).walk(
        source.asType(),
        target.asType(),
        List.of(),
        false,
        new PairWalk.Decisions<>() {
          @Override
          public boolean ownBridge(
            final TypeMirror s,
            final TypeMirror t,
            final List<PairWalk.Pair<TypeMirror>> around
          ) {
            for (final var side : List.of(s, t)) {
              if (env.getTypeUtils().asElement(side) instanceof TypeElement type) {
                final var lacking = lackedSupertype(type);
                if (lacking != null) throw new UnreadReached(lacking);
                final var building = buildUnread(type);
                if (building != null) throw new UnreadReached(building);
              }
            }
            return false;
          }

          @Override
          public List<PairWalk.Pair<TypeMirror>> casePairs(final TypeMirror sourceRoot, final TypeMirror targetRoot) {
            final var sourceCases = cases(sourceRoot);
            final var targetCases = cases(targetRoot);
            final var pairs = new ArrayList<PairWalk.Pair<TypeMirror>>();
            for (final var sourceCase : sourceCases) {
              for (final var targetCase : targetCases) pairs.add(new PairWalk.Pair<>(sourceCase, targetCase));
            }
            return pairs;
          }

          @Override
          public void fills(final TypeMirror s, final TypeMirror t, final String sourceName, final String targetName) {
            final var reached = propertyUnread(props, s, sourceName);
            if (reached != null) throw new UnreadReached(reached);
            final var written = propertyUnread(props, t, targetName);
            if (written != null) throw new UnreadReached(written);
          }
        }
      );
    } catch (final UnreadReached reached) {
      return reached.unread;
    }
    return null;
  }

  /**
   * The cases the sealed type {@code root} permits, once each is known to have every supertype a
   * later round may write: which case a value converts to, and what each case inherits, are decided
   * by members a missing supertype would bring. A case with such a supertype ends the walk.
   */
  private List<TypeMirror> cases(final TypeMirror root) {
    final var cases = new ArrayList<TypeMirror>();
    if (!(env.getTypeUtils().asElement(root) instanceof TypeElement sealed)) return cases;
    for (final var permitted : sealed.getPermittedSubclasses()) {
      if (!(env.getTypeUtils().asElement(permitted) instanceof TypeElement type)) continue;
      final var awaited = awaitedSupertype(type);
      if (awaited != null) throw new UnreadReached(awaited);
      cases.add(env.getTypeUtils().erasure(permitted));
    }
    return cases;
  }

  /**
   * What keeps the way {@code type} is written from being decided, or null: a supertype a later
   * round may write of a class nested in it, or of the class a static method of it taking nothing
   * returns, as a builder's. The builder's members decide whether the builder, a constructor or the
   * setters write the class.
   */
  private Unread buildUnread(final TypeElement type) {
    for (final var nested : ElementFilter.typesIn(type.getEnclosedElements())) {
      final var awaited = awaitedSupertype(nested);
      if (awaited != null) return awaited;
    }
    for (final var method : ElementFilter.methodsIn(type.getEnclosedElements())) {
      if (!method.getModifiers().contains(Modifier.STATIC) || !method.getParameters().isEmpty()) continue;
      final var awaited = awaitedIn(method.getReturnType());
      if (awaited != null) return awaited;
    }
    return null;
  }

  /**
   * What keeps the property {@code name} of {@code owner} from being read ({@link #typeUnread}), by
   * its type as a member of {@code owner}, which a supertype's type argument fills in, and as
   * declared; or null.
   */
  private Unread propertyUnread(final MirrorProps props, final TypeMirror owner, final String name) {
    if (!(env.getTypeUtils().asElement(owner) instanceof TypeElement type)) return null;
    for (final var property : props.properties(owner)) {
      if (!property.name().equals(name)) continue;
      final var asMember = typeUnread(property.member(), type, name, fromSource(type));
      return asMember != null ? asMember : typeUnread(property.declared(), type, name, fromSource(type));
    }
    return null;
  }

  /**
   * What keeps {@code type}, the type of {@code owner}'s property or method {@code member}, from
   * being read: the type, or a type argument or component of it at any depth, where the compilation
   * does not have it, awaited where {@code owner} is a source's; or a supertype of its class, or of
   * a type argument's, that a later round may write. Null where nothing does.
   */
  private Unread typeUnread(
    final TypeMirror type,
    final TypeElement owner,
    final String member,
    final boolean ownerFromSource
  ) {
    final var missing = missingIn(type);
    if (missing != null) return new Unread(owner, member, missing, ownerFromSource);
    return awaitedIn(type);
  }

  /**
   * {@code type}, or a type argument, bound or component of it at any depth, of a class the
   * compilation does not have; or null.
   */
  private static TypeMirror missingIn(final TypeMirror type) {
    if (type == null) return null;
    return switch (type.getKind()) {
      case ERROR -> type;
      case ARRAY -> missingIn(((ArrayType) type).getComponentType());
      case WILDCARD -> {
        final var wildcard = (WildcardType) type;
        final var upper = missingIn(wildcard.getExtendsBound());
        yield upper != null ? upper : missingIn(wildcard.getSuperBound());
      }
      case DECLARED -> {
        for (final var argument : ((DeclaredType) type).getTypeArguments()) {
          final var found = missingIn(argument);
          if (found != null) yield found;
        }
        yield null;
      }
      default -> null;
    };
  }

  /**
   * A supertype a later round may write of {@code type}'s class, or of the class of a type argument
   * of it at any depth ({@link #awaitedSupertype}), or null.
   */
  private Unread awaitedIn(final TypeMirror type) {
    if (!(type instanceof DeclaredType declared)) return null;
    final var awaited = awaitedSupertype((TypeElement) declared.asElement());
    if (awaited != null) return awaited;
    for (final var argument : declared.getTypeArguments()) {
      final var found = awaitedIn(argument);
      if (found != null) return found;
    }
    return null;
  }

  /**
   * A supertype of {@code type}, at any depth, that the compilation does not have yet and that a
   * source of it declares, so a later round may write it; or null.
   */
  private Unread awaitedSupertype(final TypeElement type) {
    final var missing = ScopedTypes.missing(type, this::fromSource);
    return missing == null ? null : new Unread(missing.declaring(), null, missing.supertype(), true);
  }

  /**
   * A supertype of {@code type}, at any depth, that a class file declares and the compilation does
   * not have, which stays missing; or null.
   */
  private Unread lackedSupertype(final TypeElement type) {
    final var missing = ScopedTypes.missing(type, declaring -> !fromSource(declaring));
    return missing == null ? null : new Unread(missing.declaring(), null, missing.supertype(), false);
  }

  /** Whether a source of this compilation declares {@code type}, as opposed to a class file. */
  private boolean fromSource(final TypeElement type) {
    return trees.getTree(type) != null;
  }

  /** Ends a pair walk at the first class or property that keeps the mapper from being read. */
  private static final class UnreadReached extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final transient Unread unread;

    private UnreadReached(final Unread unread) {
      super(null, null, false, false);
      this.unread = unread;
    }
  }

  /** The class {@code arg}, written as a class literal, names, or null. */
  private TypeElement literalClass(
    final CompilationUnitTree unit,
    final ExpressionTree arg,
    final TypeElement enclosing
  ) {
    if (!(arg instanceof MemberSelectTree literal) || !literal.getIdentifier().contentEquals("class")) return null;
    return scopedType(unit, literal.getExpression(), enclosing);
  }

  /**
   * The {@code Telescope.mapper} and {@code mapperForward} calls in {@code type}, a class that
   * declares a {@code @Bridge} field, that the class may not make. The runtime hands a field's
   * bridge to a call from the class's static initialiser for the field's pair, so the class makes
   * only calls it can be read to make safely: each one the whole initializer of a static field,
   * naming its classes as literals, for the pair of a {@code @Bridge} field when it is that field,
   * and for a pair no {@code @Bridge} field of the class declares otherwise. Every other call is
   * returned, whatever its arguments: one in a method, a lambda or a block, one passed through a
   * helper, one nested in another call, one naming its classes by a variable. A nested class is its
   * own caller, with a static initialiser of its own, and is left out.
   *
   * <p>The calls are matched by their names and their class literals resolved by name, so nothing
   * outside a field's own initializer is attributed during the round: attributing a class body
   * there, a lambda's or an anonymous class's, leaves state the compiler trips over when it
   * attributes the body again.
   */
  List<MethodInvocationTree> unsanctionedCalls(final TypeElement type) {
    final var path = trees.getPath(type);
    if (path == null || !(path.getLeaf() instanceof ClassTree declaration)) return List.of();
    final var unit = path.getCompilationUnit();
    final var sanctioned = sanctionedCalls(type);
    final var found = new ArrayList<MethodInvocationTree>();
    final var scanner = new TreeScanner<Void, Void>() {
      @Override
      public Void visitMethodInvocation(final MethodInvocationTree node, final Void unused) {
        if (namesFactory(unit, node) && !sanctioned.contains(node)) found.add(node);
        return super.visitMethodInvocation(node, unused);
      }

      @Override
      public Void visitClass(final ClassTree node, final Void unused) {
        return null;
      }
    };
    for (final var member : declaration.getMembers()) {
      if (!(member instanceof ClassTree)) scanner.scan(member, null);
    }
    return found;
  }

  /**
   * The mapper-factory calls {@code type} may make: each one the whole initializer of a static
   * field, naming its classes as literals, for the pair of a {@code @Bridge} field when it is that
   * field, and for a pair no {@code @Bridge} field of the class declares otherwise. A field of an
   * interface is static whether or not it says so.
   */
  Set<Tree> sanctionedCalls(final TypeElement type) {
    final var path = trees.getPath(type);
    if (path == null || !(path.getLeaf() instanceof ClassTree declaration)) return Set.of();
    final var unit = path.getCompilationUnit();
    final var implicitlyStatic = type.getKind().isInterface();
    final var declared = new LinkedHashSet<List<TypeElement>>();
    for (final var member : declaration.getMembers()) {
      if (
        member instanceof VariableTree field &&
        bridgeAnnotated(field) &&
        field.getInitializer() instanceof MethodInvocationTree call
      ) {
        final var pair = literalPair(unit, call, type);
        if (pair != null) declared.add(pair);
      }
    }
    final var sanctioned = new HashSet<Tree>();
    for (final var member : declaration.getMembers()) {
      if (
        !(member instanceof VariableTree field) ||
        !(implicitlyStatic || field.getModifiers().getFlags().contains(Modifier.STATIC)) ||
        !(field.getInitializer() instanceof MethodInvocationTree call) ||
        !namesFactory(unit, call)
      ) {
        continue;
      }
      final var pair = literalPair(unit, call, type);
      if (pair != null && (bridgeAnnotated(field) || !declared.contains(pair))) sanctioned.add(call);
    }
    return sanctioned;
  }

  /**
   * The calls to {@code Telescope.mapper} or {@code mapperForward}, and the method references to
   * either, in {@code type} outside {@link #sanctionedCalls}, found by the method each resolves to.
   * Read once javac has attributed {@code type}, so each tree already carries its symbol and
   * nothing is attributed again; this finds what {@link #unsanctionedCalls} cannot see by name: a
   * factory reached through any receiver expression, or a reference to it called later.
   */
  List<Tree> unsanctionedResolved(final TypeElement type) {
    final var path = trees.getPath(type);
    if (path == null || !(path.getLeaf() instanceof ClassTree declaration)) return List.of();
    final var sanctioned = sanctionedCalls(type);
    final var found = new ArrayList<Tree>();
    final var scanner = new TreePathScanner<Void, Void>() {
      @Override
      public Void visitMethodInvocation(final MethodInvocationTree node, final Void unused) {
        if (!sanctioned.contains(node) && dispatching(trees.getElement(getCurrentPath()))) found.add(node);
        return super.visitMethodInvocation(node, unused);
      }

      @Override
      public Void visitMemberReference(final MemberReferenceTree node, final Void unused) {
        if (dispatching(trees.getElement(getCurrentPath()))) found.add(node);
        return super.visitMemberReference(node, unused);
      }

      @Override
      public Void visitClass(final ClassTree node, final Void unused) {
        return null;
      }
    };
    for (final var member : declaration.getMembers()) {
      if (!(member instanceof ClassTree)) scanner.scan(new TreePath(path, member), null);
    }
    return found;
  }

  /** Whether {@code element} is {@code Telescope.mapper} or {@code Telescope.mapperForward}. */
  private static boolean dispatching(final Element element) {
    return (
      element instanceof ExecutableElement method &&
      DISPATCHING.contains(method.getSimpleName().toString()) &&
      method.getEnclosingElement() instanceof TypeElement owner &&
      owner.getQualifiedName().contentEquals(TELESCOPE_FQN)
    );
  }

  /** The two classes {@code call} names as class literals, resolved by name, or null. */
  private List<TypeElement> literalPair(
    final CompilationUnitTree unit,
    final MethodInvocationTree call,
    final TypeElement enclosing
  ) {
    if (call.getArguments().size() < 2) return null;
    final var source = classLiteralByName(unit, call.getArguments().get(0), enclosing);
    final var target = classLiteralByName(unit, call.getArguments().get(1), enclosing);
    return source == null || target == null ? null : List.of(source, target);
  }

  /** Whether {@code field} carries {@code @Bridge}, read from its annotation's name. */
  private static boolean bridgeAnnotated(final VariableTree field) {
    for (final var annotation : field.getModifiers().getAnnotations()) {
      final var name = annotation.getAnnotationType().toString();
      if (name.equals("Bridge") || name.equals(BRIDGE_FQN)) return true;
    }
    return false;
  }

  /**
   * Whether {@code call} is written as {@code Telescope.mapper(...)} or {@code mapperForward(...)}:
   * qualified by {@code Telescope}, or by its simple name where the unit imports it statically.
   */
  private static boolean namesFactory(final CompilationUnitTree unit, final MethodInvocationTree call) {
    final var select = call.getMethodSelect();
    if (select instanceof MemberSelectTree member) {
      final var qualifier = member.getExpression().toString();
      return (
        DISPATCHING.contains(member.getIdentifier().toString()) &&
        (qualifier.equals("Telescope") || qualifier.equals(TELESCOPE_FQN))
      );
    }
    if (!(select instanceof IdentifierTree name) || !DISPATCHING.contains(name.getName().toString())) return false;
    for (final var imported : unit.getImports()) {
      if (!imported.isStatic()) continue;
      final var text = imported.getQualifiedIdentifier().toString();
      if (text.equals(TELESCOPE_FQN + ".*") || text.equals(TELESCOPE_FQN + "." + name.getName())) return true;
    }
    return false;
  }

  /** The initializer of {@code field} when it is a mapper-factory call, else null. */
  MethodInvocationTree initializerCall(final VariableElement field) {
    return trees.getTree(field) instanceof VariableTree variable &&
      variable.getInitializer() instanceof MethodInvocationTree call
      ? call
      : null;
  }

  /**
   * The one row of {@code field}'s mapper call whose first argument reads {@code property} of the
   * call's source class, or null where none does or several do.
   */
  MethodInvocationTree rowReading(final VariableElement field, final String property) {
    final var call = initializerCall(field);
    if (call == null || call.getArguments().size() < 2) return null;
    final var unit = trees.getPath(field).getCompilationUnit();
    final var source = classLiteral(unit, call.getArguments().getFirst());
    if (source == null) return null;
    final var types = env.getTypeUtils();
    MethodInvocationTree found = null;
    for (final var arg : call.getArguments().subList(2, call.getArguments().size())) {
      if (!(arg instanceof MethodInvocationTree row) || row.getArguments().isEmpty()) continue;
      if (!(row.getArguments().getFirst() instanceof MemberReferenceTree reference)) continue;
      if (!(elementAt(unit, reference) instanceof ExecutableElement accessor)) continue;
      final var declaring = accessor.getEnclosingElement().asType();
      if (!types.isSubtype(types.erasure(source.asType()), types.erasure(declaring))) continue;
      if (!property(accessor.getSimpleName().toString(), source).equals(property)) continue;
      if (found != null) return null;
      found = row;
    }
    return found;
  }

  /**
   * The first row of a mapper call initialising {@code variable} holding a mistake {@link
   * RowMistakes} names, read before anything types the call: javac reports a call it cannot type
   * when it first types it, and the row's own words would then come after its error. Every class
   * the rows name is looked up as Java looks it up, and a name that lookup is not certain of leaves
   * the row to javac.
   */
  private Refused definiteMistake(
    final CompilationUnitTree unit,
    final VariableTree variable,
    final TypeElement enclosing
  ) {
    if (!(variable.getInitializer() instanceof MethodInvocationTree call)) return null;
    if (!DISPATCHING.contains(selectedName(call)) || call.getArguments().size() < 2) return null;
    final Function<ExpressionTree, TypeElement> classOf = name -> scopedType(unit, name, enclosing);
    final var source =
      call.getArguments().get(0) instanceof MemberSelectTree literal && literal.getIdentifier().contentEquals("class")
        ? classOf.apply(literal.getExpression())
        : null;
    final var target =
      call.getArguments().get(1) instanceof MemberSelectTree literal && literal.getIdentifier().contentEquals("class")
        ? classOf.apply(literal.getExpression())
        : null;
    if (source == null || target == null) return null;
    final var mistakes = new RowMistakes(env.getTypeUtils(), env.getElementUtils());
    for (final var arg : call.getArguments().subList(2, call.getArguments().size())) {
      if (!(arg instanceof MethodInvocationTree row)) continue;
      final var mistake = mistakes.of(row, source, target, classOf);
      if (mistake != null) return new Refused(mistake.at(), mistake.message());
    }
    return null;
  }

  /**
   * The class a type name written as {@code name} names in {@code unit} inside {@code enclosing},
   * looked up as Java looks it up, or null where that is not certain.
   */
  TypeElement scopedType(final CompilationUnitTree unit, final ExpressionTree name, final TypeElement enclosing) {
    if (!(name instanceof IdentifierTree) && !(name instanceof MemberSelectTree)) return null;
    return ScopedTypes.resolve(env.getElementUtils(), unit, name.toString(), enclosing);
  }

  // ---------------------------------------------------------------- chains

  /** The classes a field declared as a mapper is declared as. */
  private static final Set<String> MAPPER_TYPES = Set.of(
    "io.github.eschizoid.telescope.conversion.Mapper",
    "io.github.eschizoid.telescope.conversion.Updater",
    "io.github.eschizoid.telescope.conversion.TwoWayMapper",
    "io.github.eschizoid.telescope.MapChain"
  );

  /** The words of a chain after {@code to(...)}. */
  private static final Set<String> CHAIN_WORDS = Set.of("set", "from", "using", "to", "orElse", "each", "except");

  /**
   * A field's initializer read as a chain by the names written: {@code start} is {@code
   * map(Source.class)}, {@code to} is {@code to(Target.class)}, and {@code words} are the calls
   * after them, in order.
   */
  record Chain(MethodInvocationTree start, MethodInvocationTree to, List<MethodInvocationTree> words) {}

  /**
   * What a {@code mapAll(...)} chain insists is read, as the processor reads its words: whether the
   * chain is one, the paths its words read, the chains it hands the whole source to, which read for
   * it, and what its {@code except} names.
   */
  record MapAll(
    boolean all,
    List<ReadsAll.Path<TypeMirror>> paths,
    List<Handed> wholeFrom,
    List<ExceptRules.Named<TypeMirror>> excepted,
    List<String> notes,
    List<String> blind
  ) {}

  /**
   * A mapper a chain hands its whole source to, {@code field}, and the case of a sealed source it
   * is handed, or null where it is handed the source itself.
   */
  record Handed(VariableElement field, TypeMirror narrowed) {}

  /**
   * The refusal of a step of a {@code from} of the chain {@code field} holds, named {@code label},
   * that names a method its class does not have, read from the names written in {@code unit} before
   * anything attributes the chain, which would have javac report the name first; null where every
   * step names one, or where a class is not certain.
   */
  Refused unknownSteps(final VariableElement field, final String label) {
    final var path = trees.getPath(field);
    if (path == null || !(path.getLeaf() instanceof VariableTree variable)) return null;
    final var chain = chainOf(variable.getInitializer());
    if (chain == null) return null;
    for (final var word : chain.words()) {
      if (!selectedName(word).equals("from")) continue;
      final var args = word.getArguments().stream().map(FieldRows::unwrappedArgument).toList();
      final var refused = unknownStep(path.getCompilationUnit(), field, label, args);
      if (refused != null) return refused;
    }
    return null;
  }

  /** Whether {@code type}, or a class it extends, carries an annotation of Lombok's. */
  private boolean lombokFilled(final TypeElement type) {
    for (TypeElement at = type; at != null; ) {
      for (final var annotation : at.getAnnotationMirrors()) {
        final var name = ((TypeElement) annotation.getAnnotationType().asElement()).getQualifiedName().toString();
        if (name.startsWith("lombok.")) return true;
      }
      at = at.getSuperclass() instanceof DeclaredType superclass ? (TypeElement) superclass.asElement() : null;
    }
    return false;
  }

  /** {@code arg} without the parentheses around it. */
  private static ExpressionTree unwrappedArgument(final ExpressionTree arg) {
    var at = arg;
    while (at instanceof ParenthesizedTree parenthesized) at = parenthesized.getExpression();
    return at;
  }

  /**
   * The refusal of the first step of {@code args}, method references of a {@code from} of the chain
   * {@code field} holds in {@code unit}, named {@code label}, that names a method its class,
   * resolved by the names in scope, does not have; null where every step names one, or where a
   * class is not certain.
   */
  private Refused unknownStep(
    final CompilationUnitTree unit,
    final VariableElement field,
    final String label,
    final List<? extends ExpressionTree> args
  ) {
    if (!args.stream().allMatch(MemberReferenceTree.class::isInstance)) return null;
    final var written = args.stream().map(Object::toString).toList();
    for (var i = 0; i < args.size(); i++) {
      final var reference = (MemberReferenceTree) args.get(i);
      if (reference.getMode() != MemberReferenceTree.ReferenceMode.INVOKE) return null;
      final var owner = ScopedTypes.resolve(
        env.getElementUtils(),
        unit,
        reference.getQualifierExpression().toString(),
        (TypeElement) field.getEnclosingElement()
      );
      // A class Lombok fills in may lack a method Lombok has yet to add.
      if (owner == null || lombokFilled(owner)) return null;
      final var name = reference.getName().toString();
      final var named = ElementFilter.methodsIn(env.getElementUtils().getAllMembers(owner))
        .stream()
        .anyMatch(method -> method.getSimpleName().contentEquals(name));
      if (!named) return new Refused(reference, unknownStep(owner, name, written, i, label));
    }
    return null;
  }

  /**
   * The refusal of the step {@code written[at]}, a method {@code owner} lacks: the line with the
   * one property of that class near the name, or the class's properties.
   */
  private String unknownStep(
    final TypeElement owner,
    final String method,
    final List<String> written,
    final int at,
    final String label
  ) {
    final var props = new MirrorProps(env.getTypeUtils(), env.getElementUtils());
    final var readers = new ArrayList<String>();
    for (final var property : props.properties(owner.asType())) readers.add(property.reader());
    if (readers.isEmpty()) for (final var property : props.interfaceReaders(owner.asType()))
      readers.add(property.reader());
    final var near = readers
      .stream()
      .filter(reader -> distance(reader, method) <= 2)
      .toList();
    String line = null;
    if (near.size() == 1) {
      final var fixed = new ArrayList<>(written);
      fixed.set(at, owner.getSimpleName() + "::" + near.getFirst());
      line = "from(" + String.join(", ", fixed) + ")";
    }
    return ChainWording.stepUnknown(label, written.get(at), owner.getSimpleName().toString(), method, line, readers);
  }

  /** The edit distance of {@code a} and {@code b}, case ignored. */
  private static int distance(final String a, final String b) {
    final var x = a.toLowerCase(Locale.ROOT);
    final var y = b.toLowerCase(Locale.ROOT);
    var row = new int[y.length() + 1];
    for (var j = 0; j <= y.length(); j++) row[j] = j;
    for (var i = 1; i <= x.length(); i++) {
      final var next = new int[y.length() + 1];
      next[0] = i;
      for (var j = 1; j <= y.length(); j++) {
        final var swap = x.charAt(i - 1) == y.charAt(j - 1) ? 0 : 1;
        next[j] = Math.min(Math.min(next[j - 1] + 1, row[j] + 1), row[j - 1] + swap);
      }
      row = next;
    }
    return row[y.length()];
  }

  /** Whether {@code field} is declared as a mapper. */
  static boolean mapperTyped(final VariableElement field) {
    return (
      field.asType() instanceof DeclaredType declared &&
      declared.asElement() instanceof TypeElement type &&
      MAPPER_TYPES.contains(type.getQualifiedName().toString())
    );
  }

  /**
   * The calls of {@code init} from the innermost out, when it is a chain of method calls rooted at
   * a call named {@code map} taking one argument; otherwise null.
   */
  private static List<MethodInvocationTree> mapRooted(final ExpressionTree init) {
    final var calls = new ArrayList<MethodInvocationTree>();
    ExpressionTree at = unwrapped(init);
    while (at instanceof MethodInvocationTree call) {
      calls.addFirst(call);
      at = call.getMethodSelect() instanceof MemberSelectTree select ? select.getExpression() : null;
    }
    if (calls.isEmpty()) return null;
    final var root = calls.getFirst();
    return (selectedName(root).equals("map") || selectedName(root).equals("mapAll")) && root.getArguments().size() == 1
      ? calls
      : null;
  }

  /**
   * {@code init} read through parentheses and casts: a chain written as {@code (map(A.class)...)}
   * or {@code (Mapper<A, B>) map(A.class)...} is the chain itself, since javac has checked the
   * cast.
   */
  private static ExpressionTree unwrapped(final ExpressionTree init) {
    ExpressionTree at = init;
    while (true) {
      if (at instanceof ParenthesizedTree parenthesized) at = parenthesized.getExpression();
      else if (at instanceof TypeCastTree cast) at = cast.getExpression();
      else return at;
    }
  }

  /**
   * Whether {@code init} is a chain of calls started at a call named {@code map} taking one
   * argument.
   */
  static boolean startsAtMap(final ExpressionTree init) {
    return mapRooted(init) != null;
  }

  /** {@code init} read as a chain by the names written, or null. */
  static Chain chainOf(final ExpressionTree init) {
    final var calls = mapRooted(init);
    if (calls == null || calls.size() < 2) return null;
    final var to = calls.get(1);
    if (!selectedName(to).equals("to") || to.getArguments().size() != 1) return null;
    final var words = calls.subList(2, calls.size());
    for (final var word : words) if (!CHAIN_WORDS.contains(selectedName(word))) return null;
    return new Chain(calls.getFirst(), to, List.copyOf(words));
  }

  /**
   * Whether {@code field}, declared as a mapper, is initialised by a chain this reader compiles,
   * judged by the names written before anything is attributed. A field of another type is passed
   * over without its tree being read, which keeps looking at every field cheap.
   */
  static boolean chainField(final Trees trees, final VariableElement field) {
    if (!mapperTyped(field)) return false;
    return trees.getTree(field) instanceof VariableTree variable && chainOf(variable.getInitializer()) != null;
  }

  /**
   * Whether the chain {@code field} is initialised by names no word after its {@code to} that
   * changes what it makes: an {@code except} only says what a {@code mapAll} leaves unread.
   */
  static boolean chainWordless(final Trees trees, final VariableElement field) {
    if (!(trees.getTree(field) instanceof VariableTree variable)) return false;
    final var chain = chainOf(variable.getInitializer());
    return (
      chain != null &&
      chain
        .words()
        .stream()
        .allMatch(word -> selectedName(word).equals("except"))
    );
  }

  /**
   * Why the initializer of {@code field}, declared as a mapper, starts a chain at {@code map(...)}
   * this reader cannot compile, or null where it starts none or is one it compiles.
   */
  static String unreadableChain(final Trees trees, final VariableElement field) {
    if (!mapperTyped(field) || !(trees.getTree(field) instanceof VariableTree variable)) return null;
    final var calls = mapRooted(variable.getInitializer());
    if (calls == null || chainOf(variable.getInitializer()) != null) return null;
    if (calls.size() < 2 || !selectedName(calls.get(1)).equals("to")) {
      return "it starts at map(...) with no to(...) after it";
    }
    for (final var word : calls.subList(2, calls.size())) {
      final var name = selectedName(word);
      if (!CHAIN_WORDS.contains(name)) {
        return (
          name + "(...) is not a word of a map(...).to(...) mapper, which takes set, from, using, to, orElse and each"
        );
      }
    }
    return "it is not a map(...).to(...) written in place";
  }

  /**
   * The two class literals a chain initialising {@code field} names, or none where it is no chain.
   */
  List<ExpressionTree> chainSides(final VariableElement field) {
    if (!(trees.getTree(field) instanceof VariableTree variable)) return List.of();
    final var chain = chainOf(variable.getInitializer());
    if (chain == null) return List.of();
    return List.of(chain.start().getArguments().getFirst(), chain.to().getArguments().getFirst());
  }

  /**
   * The qualified name of the class the chain initialising {@code field} is generated as, or null
   * where it is no chain or its classes cannot be read.
   */
  String chainClass(final VariableElement field) {
    final var sides = chainSides(field);
    if (sides.size() != 2) return null;
    final var unit = trees.getPath(field).getCompilationUnit();
    final var source = classLiteral(unit, sides.get(0));
    final var target = classLiteral(unit, sides.get(1));
    if (source == null || target == null) return null;
    final var pkg = env.getElementUtils().getPackageOf(field.getEnclosingElement()).getQualifiedName().toString();
    return (pkg.isEmpty() ? "" : pkg + ".") + chainSimpleName(field);
  }

  /**
   * The words of a chain, read into the configuration the bridge is emitted from, as the rows of
   * {@code Telescope.mapperForward(...)} meaning the same are read: a {@code set} reading one
   * property as a pass-through, a path as a source path, a method of the source as a computed
   * value, a {@code using} as a service call and an {@code each} as the conversion of each element
   * through the generated bridge of the field it names.
   */
  private Result readChain(
    final CompilationUnitTree unit,
    final VariableElement field,
    final Chain chain,
    final String fieldName
  ) {
    if (!startsAtTelescopeMap(unit, chain)) return Refused.javacReports(chain.start());
    final var source = classLiteral(unit, chain.start().getArguments().getFirst());
    final var target = classLiteral(unit, chain.to().getArguments().getFirst());
    if (source == null || target == null) {
      return new Refused(
        chain.start(),
        RefusalLayout.of(fieldName + " cannot read its classes: map(...) and to(...) take class literals")
          .write("map(" + ChainWording.UNKNOWN + ".class).to(" + ChainWording.UNKNOWN + ".class)", "")
          .text()
      );
    }
    final var pkg = env.getElementUtils().getPackageOf(field.getEnclosingElement()).getQualifiedName().toString();
    final var rows = new Rows(unit, source, target, false, pkg, chainSimpleName(field), fieldName);
    rows.chain = new ArrayList<>();
    rows.chainField = field;
    rows.readsAll = selectedName(chain.start()).equals("mapAll");
    // A step naming a method its class lacks is refused from the names written, before anything
    // attributes the chain, which would have javac report it first.
    for (final var word : chain.words()) {
      if (!selectedName(word).equals("from")) continue;
      final var unknown = unknownStep(
        unit,
        field,
        fieldName,
        word.getArguments().stream().map(Rows::unwrapped).toList()
      );
      if (unknown != null) return unknown;
    }
    final var props = new MirrorProps(env.getTypeUtils(), env.getElementUtils());
    final var filled = new ArrayList<String>();
    final var kinds = new ArrayList<String>();
    final var words = new ArrayList<MethodInvocationTree>();
    for (final var word : chain.words()) {
      if (!selectedName(word).equals("except")) {
        words.add(word);
        continue;
      }
      final var refused = rows.except(word, props);
      if (refused != null) return refused;
    }
    // The place of each set(constant) among the words, whose from(...) follows it.
    final var constantAt = new ArrayList<Integer>();
    for (var i = 0; i < words.size(); i++) {
      final var word = words.get(i);
      final var name = selectedName(word);
      if (name.equals("each")) {
        if (word.getArguments().size() != 2) return Refused.javacReports(word);
        final var written = propertyNamed(unit, word.getArguments().getFirst(), target);
        if (written == null) return Refused.javacReports(word);
        filled.add(written);
        kinds.add("each");
        continue;
      }
      if (!name.equals("set") || i + 1 >= words.size() || word.getArguments().size() != 1) {
        return Refused.javacReports(word);
      }
      if (namesConstant(unit, word)) {
        if (!selectedName(words.get(i + 1)).equals("from")) return Refused.javacReports(words.get(i + 1));
        constantAt.add(i++);
        continue;
      }
      final var written = propertyNamed(unit, word.getArguments().getFirst(), target);
      if (written == null) return Refused.javacReports(word);
      filled.add(written);
      kinds.add(selectedName(words.get(i + 1)));
      i++;
      if (i + 1 < words.size() && selectedName(words.get(i + 1)).equals("orElse")) i++;
    }
    if (target.getKind() == ElementKind.ENUM || !constantAt.isEmpty()) {
      final var refused = constantChain(unit, chain, constantAt, rows, props, fieldName);
      if (refused != null) return refused;
      if (rows.constants != null) return rows.parsed();
    }
    // A class nothing can make is the mistake whatever its words name, so it is refused before
    // them, as the runtime path refuses it.
    final var unmade =
      target.getKind() == ElementKind.INTERFACE
        ? (target.getModifiers().contains(Modifier.SEALED) ? null : "an interface")
        : target.getKind() == ElementKind.CLASS && target.getModifiers().contains(Modifier.ABSTRACT)
          ? "abstract"
          : null;
    if (unmade != null) {
      return new Refused(chain.to(), ChainWording.cannotMake(fieldName, target.getSimpleName().toString(), unmade));
    }
    final var twice = new ChainRules<>(props).filledTwice(fieldName, target.asType(), filled, kinds);
    if (twice != null) return new Refused(chain.to(), twice);
    for (var i = 0; i < words.size(); i++) {
      final var word = words.get(i);
      final Refused refused;
      if (selectedName(word).equals("each")) refused = rows.chainEach(word, props);
      else {
        final var filler = words.get(++i);
        final var notAProperty = notAProperty(unit, word, filler, source, target, props, fieldName);
        if (notAProperty != null) return notAProperty;
        final var orElse =
          i + 1 < words.size() && selectedName(words.get(i + 1)).equals("orElse") ? words.get(++i) : null;
        final var written =
          word.getArguments().getFirst() instanceof MemberReferenceTree reference
            ? reference.getName().toString()
            : null;
        if (written != null && selectedName(filler).equals("to") && filler.getArguments().size() == 1) {
          rows.valueText("to:" + written, filler.getArguments().getFirst());
        }
        if (written != null && orElse != null && orElse.getArguments().size() == 1) {
          rows.valueText("orElse:" + written, orElse.getArguments().getFirst());
        }
        refused = switch (selectedName(filler)) {
          case "from" -> rows.chainFrom(filler, word.getArguments().getFirst(), orElse);
          case "using" -> rows.chainUsing(filler, word.getArguments().getFirst(), orElse);
          case "to" -> orElse == null
            ? rows.chainTo(filler, word.getArguments().getFirst())
            : Refused.javacReports(orElse);
          default -> Refused.javacReports(filler);
        };
      }
      if (refused != null) return refused;
    }
    rows.readsOf(words, props);
    return rows.parsed();
  }

  /**
   * The refusal of the {@code set} {@code word} where it names a method of {@code target} that is
   * no property of it, or of its {@code from(step, MAPPER)} {@code filler} where the step is no
   * property of {@code source}; or null.
   */
  private Refused notAProperty(
    final CompilationUnitTree unit,
    final MethodInvocationTree word,
    final MethodInvocationTree filler,
    final TypeElement source,
    final TypeElement target,
    final MirrorProps props,
    final String fieldName
  ) {
    final var written = word.getArguments().getFirst();
    if (!(written instanceof MemberReferenceTree targetRef)) return null;
    if (!isProperty(props, target, propertyNamed(unit, written, target))) {
      return new Refused(
        written,
        ChainWording.notAProperty(
          fieldName,
          "set",
          targetRef.getName().toString(),
          target.getSimpleName().toString(),
          propertyNames(props, target),
          target.getKind() == ElementKind.RECORD,
          ".set(" + target.getSimpleName() + "::" + ChainWording.UNKNOWN + ")"
        )
      );
    }
    final var args = filler.getArguments();
    if (
      !selectedName(filler).equals("from") ||
      args.size() != 2 ||
      args.get(1) instanceof MemberReferenceTree ||
      !(args.getFirst() instanceof MemberReferenceTree step)
    ) {
      return null;
    }
    if (isProperty(props, source, propertyNamed(unit, step, source))) return null;
    return new Refused(
      step,
      ChainWording.notAProperty(
        fieldName,
        "read",
        step.getName().toString(),
        source.getSimpleName().toString(),
        propertyNames(props, source),
        source.getKind() == ElementKind.RECORD,
        ".from(" + source.getSimpleName() + "::" + ChainWording.UNKNOWN + ", " + ChainWording.UNKNOWN + ")"
      )
    );
  }

  /** The names of {@code owner}'s properties. */
  private static List<String> propertyNames(final MirrorProps props, final TypeElement owner) {
    final var names = new ArrayList<String>();
    for (final var property : props.properties(owner.asType())) names.add(property.name());
    return names;
  }

  /** Whether {@code owner} has a property named {@code name}. */
  private static boolean isProperty(final MirrorProps props, final TypeElement owner, final String name) {
    if (name == null) return false;
    for (final var property : props.properties(owner.asType())) if (property.name().equals(name)) return true;
    return false;
  }

  /**
   * Reads the constant words of a chain whose target is an enum, or which names a constant, into
   * {@code rows}, as the runtime path reads them: a word naming a property of an enum target is
   * refused, as is a constant where either side is no enum, a constant not written as one, a source
   * constant named twice, and source constants that nothing sends anywhere. Where the target is an
   * enum and the source is not, with no word, nothing is read and the chain is read as any other.
   */
  private Refused constantChain(
    final CompilationUnitTree unit,
    final Chain chain,
    final List<Integer> constantAt,
    final Rows rows,
    final MirrorProps props,
    final String fieldName
  ) {
    final var source = rows.source;
    final var target = rows.target;
    final var enumTarget = target.getKind() == ElementKind.ENUM;
    final var enumSource = source.getKind() == ElementKind.ENUM;
    final var words = chain.words();
    final var constants = new ArrayList<ChainRules.ConstantWord>();
    for (var i = 0; i < words.size(); i++) {
      final var word = words.get(i);
      if (constantAt.contains(i)) {
        if (!enumTarget) return new Refused(word, ChainWording.constantOffEnum(fieldName, simple(target)));
        if (!enumSource) {
          return new Refused(word, ChainWording.constantFromNonEnum(fieldName, simple(source), simple(target)));
        }
        final var from = words.get(++i);
        final var written = constantNamed(unit, word.getArguments().getFirst(), target);
        if (written == null) return notAConstant(word, "set", word.getArguments().getFirst(), target, fieldName);
        final var sources = new ArrayList<String>(from.getArguments().size());
        for (final var arg : from.getArguments()) {
          final var read = constantNamed(unit, arg, source);
          if (read == null) return notAConstant(from, "from", arg, source, fieldName);
          sources.add(read);
        }
        constants.add(new ChainRules.ConstantWord(written, sources));
        continue;
      }
      final var each = selectedName(word).equals("each");
      if (!each) i++;
      if (!each && i + 1 < words.size() && selectedName(words.get(i + 1)).equals("orElse")) i++;
      if (!enumTarget) continue;
      final var arg = word.getArguments().getFirst();
      final var accessor = arg instanceof MemberReferenceTree reference ? reference.getName().toString() : "...";
      final var written = each
        ? "each(" + simple(target) + "::" + accessor + ", ...)"
        : "set(" + simple(target) + "::" + accessor + ")";
      return new Refused(word, ChainWording.propertyOnEnum(fieldName, simple(source), simple(target), written));
    }
    if (!enumSource) return null;
    final var refusal = new ChainRules<>(props).constantsRefusal(
      fieldName,
      source.asType(),
      target.asType(),
      constants
    );
    if (refusal != null) return new Refused(chain.to(), refusal);
    rows.constantWords(constants);
    return null;
  }

  /**
   * Whether the {@code set} call {@code word} is the one naming a target constant, as javac
   * resolves it: its parameter is the target's type variable, where the other takes an accessor.
   */
  private boolean namesConstant(final CompilationUnitTree unit, final MethodInvocationTree word) {
    return (
      elementAt(unit, word.getMethodSelect()) instanceof ExecutableElement set &&
      set.getParameters().size() == 1 &&
      set.getParameters().getFirst().asType().getKind() == TypeKind.TYPEVAR
    );
  }

  /**
   * The name of the constant of the enum {@code owner} that {@code arg} names as written, as {@code
   * StatusView.CLOSED} or a statically imported {@code CLOSED}; null where it is written another
   * way, as a variable or a method call.
   */
  private String constantNamed(final CompilationUnitTree unit, final ExpressionTree arg, final TypeElement owner) {
    if (!(arg instanceof IdentifierTree || arg instanceof MemberSelectTree)) return null;
    return elementAt(unit, arg) instanceof VariableElement constant &&
      constant.getKind() == ElementKind.ENUM_CONSTANT &&
      constant.getEnclosingElement().equals(owner)
      ? constant.getSimpleName().toString()
      : null;
  }

  /**
   * The refusal of {@code arg}, given to {@code word}, which names no constant of {@code owner}.
   */
  private Refused notAConstant(
    final Tree at,
    final String word,
    final ExpressionTree arg,
    final TypeElement owner,
    final String fieldName
  ) {
    var example = "CONSTANT";
    for (final var member : owner.getEnclosedElements()) {
      if (member.getKind() == ElementKind.ENUM_CONSTANT) {
        example = member.getSimpleName().toString();
        break;
      }
    }
    return new Refused(at, ChainWording.notAConstant(fieldName, word, arg.toString(), simple(owner), example));
  }

  /** Whether {@code chain} starts at {@code Telescope.map}, as javac resolves the call. */
  boolean startsAtTelescopeMap(final CompilationUnitTree unit, final Chain chain) {
    return (
      elementAt(unit, chain.start().getMethodSelect()) instanceof ExecutableElement start &&
      ((TypeElement) start.getEnclosingElement()).getQualifiedName().contentEquals(TELESCOPE_FQN)
    );
  }

  /**
   * A lambda's parameter that would have a type Java cannot name, the type to write for it where it
   * is known, else null, and whether the chain is a {@code mapAll}.
   */
  record Nameless(String parameter, String type, boolean all) {}

  /**
   * The parameter of a lambda, with no type written, inside a lambda of the chain {@code field}
   * holds that would have a type Java cannot name; null where there is none. What gives such a
   * parameter its type is the receiver of the call the lambda is handed to, followed link by link
   * from the chain's source, a parameter this walk has typed, or a static method, by the declared
   * types alone, each captured as javac captures it: a captured type among the receiver's type
   * arguments has no name. Asked for any type in such a chain, javac writes the nameless type into
   * the tree, and compiling the tree again fails.
   */
  Nameless nameless(final VariableElement field) {
    final var path = trees.getPath(field);
    if (path == null || !(path.getLeaf() instanceof VariableTree variable)) return null;
    final var chain = chainOf(variable.getInitializer());
    final var unit = path.getCompilationUnit();
    if (chain == null || !startsAtTelescope(unit, field, chain.start())) return null;
    if (
      chain.start().getArguments().size() != 1 ||
      !(chain.start().getArguments().getFirst() instanceof MemberSelectTree literal) ||
      !literal.getIdentifier().contentEquals("class")
    ) return null;
    final var enclosing = (TypeElement) field.getEnclosingElement();
    final var source = ScopedTypes.resolve(env.getElementUtils(), unit, literal.getExpression().toString(), enclosing);
    if (source == null) return null;
    final var all = selectedName(chain.start()).equals("mapAll");
    final var found = new Nameless[1];
    new TreeScanner<Void, Void>() {
      @Override
      public Void visitLambdaExpression(final LambdaExpressionTree lambda, final Void unused) {
        // A lambda of the chain itself: its one parameter is the source.
        if (found[0] == null && lambda.getParameters().size() == 1) {
          final var bound = new HashMap<String, TypeMirror>();
          bound.put(lambda.getParameters().getFirst().getName().toString(), source.asType());
          new Walk(unit, enclosing, bound, found, all).scan(lambda.getBody(), null);
        }
        return null;
      }
    }
      .scan(variable.getInitializer(), null);
    return found[0];
  }

  /**
   * Follows the lambdas inside a lambda of a chain, typing each parameter from the receiver of the
   * call its lambda is handed to, and records the first that has no type Java can name.
   */
  private final class Walk extends TreeScanner<Void, Void> {

    private final CompilationUnitTree unit;
    private final TypeElement enclosing;
    private final Map<String, TypeMirror> bound;
    private final Nameless[] found;
    private final boolean all;
    // The receivers of the calls whose arguments the walk is inside, innermost last: a lambda
    // handed to a static method inside them takes its type from the nearest.
    private final ArrayDeque<ExpressionTree> receivers = new ArrayDeque<>();

    Walk(
      final CompilationUnitTree unit,
      final TypeElement enclosing,
      final Map<String, TypeMirror> bound,
      final Nameless[] found,
      final boolean all
    ) {
      this.unit = unit;
      this.enclosing = enclosing;
      this.bound = bound;
      this.found = found;
      this.all = all;
    }

    @Override
    public Void visitMethodInvocation(final MethodInvocationTree call, final Void unused) {
      if (found[0] != null) return null;
      scan(call.getMethodSelect(), null);
      final var receiver =
        call.getMethodSelect() instanceof MemberSelectTree select && typeNamed(select.getExpression()) == null
          ? select.getExpression()
          : receivers.peekLast();
      for (final var argument : call.getArguments()) {
        if (found[0] != null) return null;
        if (argument instanceof LambdaExpressionTree lambda) {
          lambda(lambda, receiver);
        } else {
          if (receiver != null) receivers.addLast(receiver);
          scan(argument, null);
          if (receiver != null) receivers.removeLast();
        }
      }
      return null;
    }

    @Override
    public Void visitLambdaExpression(final LambdaExpressionTree lambda, final Void unused) {
      // A lambda handed to no call, as one returned or held: its parameters' types are not known.
      lambda(lambda, null);
      return null;
    }

    /** Types {@code lambda}'s parameters from {@code receiver}, and walks its body. */
    private void lambda(final LambdaExpressionTree lambda, final ExpressionTree receiver) {
      final var type = receiver == null ? null : typeOf(receiver);
      final var implicit = !lambda.getParameters().isEmpty() && lambda.getParameters().getFirst().getType() == null;
      if (implicit && type == carried) {
        found[0] = new Nameless(lambda.getParameters().getFirst().getName().toString(), null, all);
        return;
      }
      if (implicit && type instanceof DeclaredType declared && captured(declared)) {
        final var arguments = declared.getTypeArguments();
        final var name =
          arguments.size() == 1 &&
          arguments.getFirst() instanceof TypeVariable variable &&
          capturedVariable(variable) &&
          variable.getUpperBound() instanceof DeclaredType upper &&
          upper.getTypeArguments().isEmpty()
            ? upper.asElement().getSimpleName().toString()
            : null;
        found[0] = new Nameless(lambda.getParameters().getFirst().getName().toString(), name, all);
        return;
      }
      final var before = new HashMap<>(bound);
      final var parameters = lambda.getParameters();
      for (var i = 0; i < parameters.size(); i++) {
        final var parameter = parameters.get(i);
        TypeMirror given = null;
        if (parameter.getType() != null) {
          final var written = ScopedTypes.resolve(
            env.getElementUtils(),
            unit,
            parameter.getType().toString(),
            enclosing
          );
          if (written != null) given = written.asType();
        } else if (type instanceof DeclaredType declared && declared.getTypeArguments().size() == parameters.size()) {
          // A holder's elements, or a map's key and value, give the parameters their types.
          given = declared.getTypeArguments().get(i);
        }
        if (given != null) bound.put(parameter.getName().toString(), given);
        else bound.remove(parameter.getName().toString());
      }
      final var saved = new ArrayDeque<>(receivers);
      receivers.clear();
      scan(lambda.getBody(), null);
      receivers.clear();
      receivers.addAll(saved);
      bound.clear();
      bound.putAll(before);
    }

    /**
     * The type of {@code tree}, captured, from the declared types of what it reads; {@link
     * #carried} where its type is not known but holds a captured type, as a generic method handed
     * one; null where it is not known.
     */
    private TypeMirror typeOf(final ExpressionTree tree) {
      final var types = env.getTypeUtils();
      return switch (tree) {
        case IdentifierTree identifier -> bound.get(identifier.getName().toString()) instanceof DeclaredType known
          ? types.capture(known)
          : null;
        case ParenthesizedTree parenthesized -> typeOf(parenthesized.getExpression());
        case ConditionalExpressionTree conditional -> {
          final var yes = typeOf(conditional.getTrueExpression());
          final var no = typeOf(conditional.getFalseExpression());
          yield carries(yes) || carries(no) ? carried : null;
        }
        case ArrayAccessTree access -> typeOf(access.getExpression()) instanceof ArrayType array &&
        array.getComponentType() instanceof DeclaredType component
          ? types.capture(component)
          : null;
        case MethodInvocationTree call when call.getMethodSelect() instanceof MemberSelectTree select -> {
          final var owner = typeNamed(select.getExpression());
          final var on = owner != null ? null : typeOf(select.getExpression());
          if (on == carried) yield carried;
          // A captured type's members are its bound's.
          final var declaredOn =
            on instanceof DeclaredType declared
              ? declared
              : on instanceof TypeVariable variable && variable.getUpperBound() instanceof DeclaredType upper
                ? upper
                : null;
          final var holder =
            owner != null
              ? owner
              : declaredOn != null && declaredOn.asElement() instanceof TypeElement type
                ? type
                : null;
          if (holder == null) yield null;
          final var named = ElementFilter.methodsIn(env.getElementUtils().getAllMembers(holder))
            .stream()
            .filter(
              method ->
                method.getSimpleName().contentEquals(select.getIdentifier()) &&
                method.getParameters().size() == call.getArguments().size() &&
                method.getModifiers().contains(Modifier.STATIC) == (owner != null)
            )
            .toList();
          // A generic method's type is inferred: it holds a captured type where what it is handed
          // does,
          // its receiver among them, unless it replaces the elements by what its function gives.
          if (named.size() != 1 || !named.getFirst().getTypeParameters().isEmpty()) {
            final var replaces = REPLACING.contains(select.getIdentifier().toString());
            yield (!replaces && carries(on)) || handedCarries(call, declaredOn) ? carried : null;
          }
          final var method = named.getFirst();
          final TypeMirror result;
          if (owner != null) {
            result = method.getReturnType();
          } else {
            try {
              result = ((ExecutableType) types.asMemberOf(declaredOn, method)).getReturnType();
            } catch (final IllegalArgumentException e) {
              yield null;
            }
          }
          yield switch (result) {
            case DeclaredType declared -> types.capture(declared);
            case TypeVariable variable -> variable;
            case ArrayType array -> array;
            default -> null;
          };
        }
        default -> null;
      };
    }

    /**
     * Whether an argument of {@code call} holds a captured type: a value, a lambda's result with
     * its parameter typed by the elements of {@code on}, or a method reference's declared result.
     */
    private boolean handedCarries(final MethodInvocationTree call, final DeclaredType on) {
      for (final var argument : call.getArguments()) {
        switch (argument) {
          case LambdaExpressionTree lambda when (
            lambda.getParameters().size() == 1 && lambda.getBody() instanceof ExpressionTree body
          ) -> {
            final var name = lambda.getParameters().getFirst().getName().toString();
            final var before = bound.get(name);
            if (on != null && on.getTypeArguments().size() == 1) bound.put(name, on.getTypeArguments().getFirst());
            else bound.remove(name);
            final var carried = carries(typeOf(body));
            if (before == null) bound.remove(name);
            else bound.put(name, before);
            if (carried) return true;
          }
          case MemberReferenceTree reference -> {
            final var owner = typeNamed(reference.getQualifierExpression());
            if (owner == null) continue;
            for (final var method : ElementFilter.methodsIn(env.getElementUtils().getAllMembers(owner))) {
              if (
                method.getSimpleName().contentEquals(reference.getName()) &&
                method.getReturnType() instanceof DeclaredType declared &&
                captured((DeclaredType) env.getTypeUtils().capture(declared))
              ) return true;
            }
          }
          default -> {
            if (carries(typeOf(argument))) return true;
          }
        }
      }
      return false;
    }

    /** Whether {@code type} holds a captured type, which no source can name. */
    private boolean carries(final TypeMirror type) {
      return switch (type) {
        case null -> false;
        case DeclaredType declared -> captured(declared);
        case TypeVariable variable -> capturedVariable(variable);
        case ArrayType array -> carries(array.getComponentType());
        default -> type == carried;
      };
    }

    /**
     * The generic methods whose result's elements are what their function gives, none of the
     * receiver's.
     */
    private static final Set<String> REPLACING = Set.of("map", "flatMap", "mapMulti", "mapToObj");

    /** What {@link #typeOf} gives for a type not known that holds a captured type. */
    private final TypeMirror carried = env.getTypeUtils().getNoType(TypeKind.NONE);

    /**
     * The class {@code tree} names, where it names one and no value the walk has bound; else null.
     */
    private TypeElement typeNamed(final ExpressionTree tree) {
      if (tree instanceof IdentifierTree identifier && bound.containsKey(identifier.getName().toString())) return null;
      if (!(tree instanceof IdentifierTree) && !(tree instanceof MemberSelectTree)) return null;
      return ScopedTypes.resolve(env.getElementUtils(), unit, tree.toString(), enclosing);
    }
  }

  /**
   * Whether a captured type, which no source can name, stands among {@code type}'s type arguments.
   */
  private static boolean captured(final DeclaredType type) {
    for (final var argument : type.getTypeArguments()) {
      if (argument instanceof TypeVariable variable && capturedVariable(variable)) return true;
      if (argument instanceof DeclaredType declared && captured(declared)) return true;
      if (
        argument instanceof ArrayType array &&
        array.getComponentType() instanceof DeclaredType component &&
        captured(component)
      ) {
        return true;
      }
    }
    return false;
  }

  /** Whether {@code variable} is a type javac captured from a wildcard, which has no name. */
  private static boolean capturedVariable(final TypeVariable variable) {
    final var element = variable.asElement();
    return (
      element == null ||
      element.getSimpleName().toString().contains("captured") ||
      !(element.getEnclosingElement() instanceof TypeElement ||
        element.getEnclosingElement() instanceof ExecutableElement)
    );
  }

  /**
   * Whether {@code field}'s initializer is a chain started at {@code Telescope.map} or {@code
   * Telescope.mapAll}, however the call is written: a class's own method of that name starts no
   * chain.
   */
  boolean telescopeChain(final VariableElement field) {
    final var path = trees.getPath(field);
    if (path == null || !(path.getLeaf() instanceof VariableTree variable)) return false;
    final var chain = chainOf(variable.getInitializer());
    if (chain == null) return false;
    // Read by the names written first, attributing nothing: a class Lombok has yet to fill in would
    // have its references resolved against the class without the members Lombok adds.
    if (startsAtTelescope(path.getCompilationUnit(), field, chain.start())) return true;
    // Any other way of writing the call, javac's resolution decides.
    return startsAtTelescopeMap(path.getCompilationUnit(), chain);
  }

  /**
   * Whether {@code start}, a call starting a chain in {@code field}'s initializer, names {@code
   * Telescope}'s method of its name by the names written: qualified by {@code Telescope}, or a
   * static import of it, or of every member, with no method of that name in the enclosing classes.
   */
  static boolean startsAtTelescope(
    final CompilationUnitTree unit,
    final VariableElement field,
    final MethodInvocationTree start
  ) {
    final var name = selectedName(start);
    if (start.getMethodSelect() instanceof MemberSelectTree member) {
      final var qualifier = member.getExpression().toString();
      return qualifier.equals("Telescope") || qualifier.equals(TELESCOPE_FQN);
    }
    for (Element at = field.getEnclosingElement(); at instanceof TypeElement type; at = type.getEnclosingElement()) {
      for (final var method : ElementFilter.methodsIn(type.getEnclosedElements())) {
        if (method.getSimpleName().contentEquals(name)) return false;
      }
    }
    for (final var imported : unit.getImports()) {
      if (!imported.isStatic()) continue;
      final var text = imported.getQualifiedIdentifier().toString();
      if (text.equals(TELESCOPE_FQN + ".*") || text.equals(TELESCOPE_FQN + "." + name)) return true;
    }
    return false;
  }

  /** The property of {@code owner} the method reference {@code arg} names, or null. */
  private String propertyNamed(final CompilationUnitTree unit, final ExpressionTree arg, final TypeElement owner) {
    if (!(arg instanceof MemberReferenceTree) || !(elementAt(unit, arg) instanceof ExecutableElement method)) {
      return null;
    }
    return property(method.getSimpleName().toString(), owner);
  }

  Result read(final VariableElement field) {
    final var fieldTree = trees.getTree(field);
    if (!(fieldTree instanceof VariableTree variable)) {
      return new Refused(null, "@Bridge field " + field.getSimpleName() + ": its source is not in this compilation");
    }
    final var unit = trees.getPath(field).getCompilationUnit();
    final var fieldName = field.getEnclosingElement().getSimpleName() + "." + field.getSimpleName();
    final var chain = chainOf(variable.getInitializer());
    if (!field.getModifiers().contains(Modifier.STATIC) || !field.getModifiers().contains(Modifier.FINAL)) {
      return new Refused(
        variable,
        "@Bridge field " +
          fieldName +
          " must be static final: the generated bridge stands for the one mapper the field holds"
      );
    }
    final var definite = definiteMistake(unit, variable, (TypeElement) field.getEnclosingElement());
    if (definite != null) return definite;
    if (chain != null) return readChain(unit, field, chain, fieldName);
    final var factory = variable.getInitializer() instanceof MethodInvocationTree call ? factoryOf(unit, call) : null;
    if (
      factory == null &&
      variable.getInitializer() instanceof MethodInvocationTree unresolved &&
      namesFactory(unit, unresolved) &&
      elementAt(unit, unresolved.getMethodSelect()) == null
    ) {
      return Refused.javacReports(unresolved);
    }
    if (factory == null) {
      return new Refused(
        variable.getInitializer() == null ? variable : variable.getInitializer(),
        "@Bridge field " +
          fieldName +
          " must be initialised by a Telescope.mapper(...) or Telescope.mapperForward(...)" +
          " call written in place, whose rows the processor compiles into the bridge"
      );
    }
    final var call = (MethodInvocationTree) variable.getInitializer();
    final var strict = factory.equals("mapper");
    final var args = call.getArguments();
    final var source = args.size() < 2 ? null : classLiteral(unit, args.get(0));
    final var target = args.size() < 2 ? null : classLiteral(unit, args.get(1));
    if (source == null || target == null) {
      return new Refused(
        call,
        "@Bridge field " + fieldName + " must name its source and target classes as class literals"
      );
    }
    final var pkg = env.getElementUtils().getPackageOf(field.getEnclosingElement()).getQualifiedName().toString();
    final var bridgeName = bridgeSimpleName(source, target);
    final var rows = new Rows(unit, source, target, strict, pkg, bridgeName, fieldName);
    for (var i = 2; i < args.size(); i++) {
      final var refused = rows.read(args.get(i));
      if (refused != null) return refused;
    }
    final var fannedOut = rows.fanOut();
    if (fannedOut != null) return fannedOut;
    final var offThePair = rows.hintsOffThePair();
    if (offThePair != null) return offThePair;
    return rows.parsed();
  }

  /**
   * A chain of calls started at a generated navigator's {@code of()}: the class the navigator
   * starts at, the {@code of()} call, and each call after it, in order.
   */
  record NavigatorChain(TypeElement root, MethodInvocationTree start, List<MethodInvocationTree> calls) {}

  /**
   * One call of a navigator chain: {@code name}, the method it calls, and, when it reads a property
   * of the class the chain has reached, {@code accessor}, the method reading it, a member of {@code
   * owner} giving {@code read}. A call that reads no property has a null accessor, owner and read,
   * as has every call after it, since what it reaches is not known.
   */
  record NavigatorStep(MethodInvocationTree call, String name, TypeElement owner, String accessor, TypeMirror read) {}

  /**
   * {@code arg} read as a chain started at a generated navigator's {@code of()}, or null when it is
   * not one. Such an {@code of()} is static, takes nothing, and belongs to a class with a {@code
   * get()} giving the {@code Telescope} it navigates; it returns that class given the class it
   * starts at.
   */
  NavigatorChain navigatorChain(final CompilationUnitTree unit, final ExpressionTree arg) {
    final var calls = new ArrayList<MethodInvocationTree>();
    ExpressionTree at = arg;
    while (at instanceof MethodInvocationTree call) {
      calls.addFirst(call);
      at = call.getMethodSelect() instanceof MemberSelectTree select ? select.getExpression() : null;
    }
    if (calls.isEmpty() || !(elementAt(unit, calls.getFirst().getMethodSelect()) instanceof ExecutableElement of)) {
      return null;
    }
    if (
      !of.getSimpleName().contentEquals("of") ||
      !of.getParameters().isEmpty() ||
      !of.getModifiers().contains(Modifier.STATIC) ||
      !navigator((TypeElement) of.getEnclosingElement())
    ) {
      return null;
    }
    if (
      !(trees.getTypeMirror(TreePath.getPath(unit, calls.getFirst())) instanceof DeclaredType given) ||
      given.getTypeArguments().size() != 1 ||
      !(env.getTypeUtils().asElement(given.getTypeArguments().getFirst()) instanceof TypeElement root)
    ) {
      return null;
    }
    return new NavigatorChain(root, calls.getFirst(), List.copyOf(calls.subList(1, calls.size())));
  }

  /**
   * Whether {@code type} declares a {@code get()} giving a {@code Telescope}, as a navigator does.
   * A class declares at most one {@code get()} taking nothing, so the first decides.
   */
  private boolean navigator(final TypeElement type) {
    final var types = env.getTypeUtils();
    for (final var method : ElementFilter.methodsIn(type.getEnclosedElements())) {
      if (method.getSimpleName().contentEquals("get") && method.getParameters().isEmpty()) {
        return types.erasure(method.getReturnType()).toString().equals(TELESCOPE_FQN);
      }
    }
    return false;
  }

  /**
   * Each call of {@code chain} read from {@code from}: a call taking nothing that names a property
   * of the class reached so far reads it, and the property's class is reached next.
   */
  List<NavigatorStep> navigatorSteps(final NavigatorChain chain, final TypeMirror from) {
    final var types = env.getTypeUtils();
    final var steps = new ArrayList<NavigatorStep>();
    var on = from;
    for (final var call : chain.calls()) {
      final var name = selectedName(call);
      final var accessor =
        call.getArguments().isEmpty() && on instanceof DeclaredType declared ? propertyNamed(declared, name) : null;
      if (accessor == null) {
        steps.add(new NavigatorStep(call, name, null, null, null));
        on = null;
        continue;
      }
      final var declared = (DeclaredType) on;
      final var read = ((ExecutableType) types.asMemberOf(declared, accessor)).getReturnType();
      steps.add(
        new NavigatorStep(call, name, (TypeElement) declared.asElement(), accessor.getSimpleName().toString(), read)
      );
      on = read;
    }
    return List.copyOf(steps);
  }

  /** The accessor of the property {@code name} of {@code on}, or null when it has none. */
  private ExecutableElement propertyNamed(final DeclaredType on, final String name) {
    final var side = (TypeElement) on.asElement();
    for (final var method : ElementFilter.methodsIn(env.getElementUtils().getAllMembers(side))) {
      if (!propertyAccessor(method, (TypeElement) method.getEnclosingElement())) continue;
      if (property(method.getSimpleName().toString(), side).equals(name)) return method;
    }
    return null;
  }

  /** The rows of one call, accumulated into the pair's configuration. */
  private final class Rows {

    private final CompilationUnitTree unit;
    private final TypeElement source;
    private final TypeElement target;
    private final boolean strict;
    private final String pkg;
    private final String bridgeName;
    private final Set<String> drops = new LinkedHashSet<>();
    private final Map<String, String> renames = new LinkedHashMap<>();
    private final Map<String, List<String>> fanouts = new LinkedHashMap<>();
    private final Map<String, String> transforms = new LinkedHashMap<>();
    private final Map<String, String> transformMethods = new LinkedHashMap<>();
    private final Set<String> forwardOnly = new LinkedHashSet<>();
    private final Map<String, String> viaMappers = new LinkedHashMap<>();
    private final Map<String, String> computes = new LinkedHashMap<>();
    private final Map<String, String> computedFrom = new LinkedHashMap<>();
    private final Set<String> targetsWritten = new LinkedHashSet<>();

    /** The row that first wrote each target property, for a refusal to be reported at. */
    private final Map<String, Tree> writtenAt = new LinkedHashMap<>();

    /** Records that {@code row} writes target property {@code property}; false where one did. */
    private boolean writes(final Tree row, final String property) {
      writtenAt.putIfAbsent(property, row);
      return targetsWritten.add(property);
    }

    private final SourceWrites sourceWrites;
    private final List<String> rowKinds = new ArrayList<>();
    private final List<String> rowAccessors = new ArrayList<>();
    private final List<GeneratedClass> classes = new ArrayList<>();
    private final Set<String> awaits = new LinkedHashSet<>();
    private final Map<String, String> beanStrategies = new LinkedHashMap<>();
    private String defaultStrategy;
    private final List<SourcePath> sourcePaths = new ArrayList<>();
    private final List<TargetPath> targetPaths = new ArrayList<>();
    private final List<PathToPath> pathsToPaths = new ArrayList<>();
    private final List<ServiceUse> services = new ArrayList<>();

    /** How many rows have been read, which is the place of the row being read. */
    private int order;

    /** Whether the row being read is the inner row of a {@code when(...)}, which claims nothing. */
    private boolean gating;

    /** The target property the last constant or compute row read fills. */
    private String lastFilled;

    private final Map<String, Gate> gatedTargets = new LinkedHashMap<>();
    private final Map<Integer, Gate> gatedPaths = new LinkedHashMap<>();

    /** The classes a path of these rows steps through below its root, by qualified name. */
    private final Set<String> pathIntermediates = new HashSet<>();

    /** The refusal of each writeBean hint keyed to a class other than the pair's, by that class. */
    private final Map<String, Refused> keyedElsewhere = new LinkedHashMap<>();

    /**
     * The refusal of the first writeBean hint keyed to a class neither side of the pair is and no
     * path steps through, or null.
     */
    Refused hintsOffThePair() {
      for (final var keyed : keyedElsewhere.entrySet()) {
        if (!pathIntermediates.contains(keyed.getKey())) return keyed.getValue();
      }
      return null;
    }

    /** Records the classes {@code hops} steps through below its root. */
    private void stepsThrough(final List<?> hops) {
      for (final var hop : hops.subList(0, hops.size() - 1)) {
        if (((Accessor) hop).type() instanceof DeclaredType declared) {
          pathIntermediates.add(((TypeElement) declared.asElement()).getQualifiedName().toString());
        }
      }
    }

    /** The field the rows are read from, as {@code Carrier.FIELD}, which a refusal names. */
    private final String fieldName;

    private final RowMistakes mistakes = new RowMistakes(env.getTypeUtils(), env.getElementUtils());

    Rows(
      final CompilationUnitTree unit,
      final TypeElement source,
      final TypeElement target,
      final boolean strict,
      final String pkg,
      final String bridgeName,
      final String fieldName
    ) {
      this.unit = unit;
      this.source = source;
      this.target = target;
      this.strict = strict;
      this.pkg = pkg;
      this.bridgeName = bridgeName;
      this.fieldName = fieldName;
      this.sourceWrites = new SourceWrites(simple(source), simple(target), strict);
    }

    /** A chain's words as the shared pair walk reads them, or null for rows of a factory call. */
    private List<PairWalk.KeyedRow<TypeMirror>> chain;

    /** The static methods the generated mapper of a chain declares for its words. */
    private final List<String> chainMethods = new ArrayList<>();

    /** Whether javac could not attribute {@code type}, or any type argument of it. */
    private static boolean erroneous(final TypeMirror type) {
      if (
        type.getKind() != TypeKind.DECLARED &&
        type.getKind() != TypeKind.TYPEVAR &&
        !type.getKind().isPrimitive() &&
        type.getKind() != TypeKind.ARRAY &&
        type.getKind() != TypeKind.WILDCARD
      ) return true;
      return type instanceof DeclaredType declared && declared.getTypeArguments().stream().anyMatch(Rows::erroneous);
    }

    /** Whether the chain is a {@code mapAll(...)}, which insists every source property is read. */
    private boolean readsAll;

    /** What the chain's words read, for a {@code mapAll}. */
    private final List<ReadsAll.Path<TypeMirror>> readPaths = new ArrayList<>();

    /** The chains a {@code from(MAPPER)} hands the whole source to, which read for this one. */
    private final List<Handed> wholeFrom = new ArrayList<>();

    /** What the chain's {@code except} words name. */
    private final List<ExceptRules.Named<TypeMirror>> excepted = new ArrayList<>();

    /** The notes of what the chain's words count read without the build seeing the read. */
    private final List<String> readNotes = new ArrayList<>();

    /** The methods the chain's words hand the whole source to, whose reads nobody sees. */
    private final List<String> readBlind = new ArrayList<>();

    /** Reads the properties an {@code except} {@code word} names, each a method reference. */
    private Refused except(final MethodInvocationTree word, final MirrorProps props) {
      for (final var arg : word.getArguments()) {
        if (
          !(arg instanceof MemberReferenceTree reference) ||
          !(trees.getElement(TreePath.getPath(unit, arg)) instanceof ExecutableElement method) ||
          !(trees.getElement(TreePath.getPath(unit, reference.getQualifierExpression())) instanceof TypeElement owner)
        ) {
          return Refused.javacReports(arg);
        }
        final var property = new ReadsAll<>(props).propertyRead(owner.asType(), method.getSimpleName().toString());
        excepted.add(
          new ExceptRules.Named<>(
            owner.asType(),
            property == null ? method.getSimpleName().toString() : property,
            owner.getSimpleName() + "::" + method.getSimpleName()
          )
        );
      }
      return null;
    }

    /** What {@code words}, a chain's after {@code to}, read, as {@link ReadsAll} counts it. */
    private void readsOf(final List<MethodInvocationTree> words, final MirrorProps props) {
      final var reads = new ReadsAll<>(props);
      for (var i = 0; i < words.size(); i++) {
        final var word = words.get(i);
        if (selectedName(word).equals("each")) {
          final var property = propertyNamed(unit, word.getArguments().getFirst(), target);
          if (property != null && reads.propertyRead(source.asType(), property) != null) {
            final var hops = List.of(new ReadsAll.Hop<>(source.asType(), property));
            readPaths.add(new ReadsAll.Path<>(hops, written(word, true)));
            final var held = memberType(props, source.asType(), property);
            if (word.getArguments().size() == 2 && held != null && holdsApplication(held)) {
              notePlainMapper(word.getArguments().get(1), place(hops));
            }
          }
          continue;
        }
        if (!selectedName(word).equals("set") || i + 1 >= words.size()) continue;
        final var filler = words.get(++i);
        if (i + 1 < words.size() && selectedName(words.get(i + 1)).equals("orElse")) i++;
        if (selectedName(filler).equals("using")) {
          // A bean's method taking the source is handed all of it, and reads what nobody sees.
          if (
            filler.getArguments().size() == 1 &&
            elementAt(unit, filler.getArguments().getFirst()) instanceof ExecutableElement method &&
            method.getParameters().size() == 1
          ) {
            final var called = method.getEnclosingElement().getSimpleName() + "." + method.getSimpleName();
            if (!readBlind.contains(called)) readBlind.add(called);
          }
          continue;
        }
        if (!selectedName(filler).equals("from")) continue;
        final var args = filler.getArguments().stream().map(Rows::unwrapped).toList();
        if (args.size() == 1 && args.getFirst() instanceof LambdaExpressionTree lambda) {
          final var read = new LambdaReads(
            env,
            trees,
            unit,
            props,
            fieldName,
            written(word, false),
            source.asType(),
            this::plainMapperNote,
            (handed, narrowed) -> {
              final var whole = new Handed(handed, narrowed);
              if (!wholeFrom.contains(whole)) wholeFrom.add(whole);
            }
          )
            .of(lambda);
          readPaths.addAll(read.paths());
          for (final var method : read.blind()) if (!readBlind.contains(method)) readBlind.add(method);
          for (final var note : read.notes()) if (!readNotes.contains(note)) readNotes.add(note);
          continue;
        }
        if (args.size() == 1 && !(args.getFirst() instanceof MemberReferenceTree)) {
          if (elementAt(unit, args.getFirst()) instanceof VariableElement named) wholeFrom.add(new Handed(named, null));
          continue;
        }
        final var hops = new ArrayList<ReadsAll.Hop<TypeMirror>>();
        TypeMirror receiver = env.getTypeUtils().erasure(source.asType());
        ExpressionTree stopped = null;
        for (final var arg : args) {
          if (
            !(arg instanceof MemberReferenceTree reference) ||
            !(trees.getElement(TreePath.getPath(unit, arg)) instanceof ExecutableElement method) ||
            !(trees.getElement(TreePath.getPath(unit, reference.getQualifierExpression())) instanceof TypeElement)
          ) {
            stopped = arg;
            break;
          }
          if (method.getModifiers().contains(Modifier.STATIC)) {
            final var called = method.getEnclosingElement().getSimpleName() + "." + method.getSimpleName();
            if (hops.isEmpty() && !readBlind.contains(called)) readBlind.add(called);
            if (!hops.isEmpty() && reaches(receiver)) {
              note(
                ChainWording.readWhole(
                  fieldName,
                  place(hops),
                  method.getEnclosingElement().getSimpleName() + "." + method.getSimpleName()
                )
              );
            }
            break;
          }
          final var property = reads.propertyRead(receiver, method.getSimpleName().toString());
          if (property == null) {
            // A holder's method handing on what it holds, as List::getFirst, keeps the place.
            final var element = reads.elementStep(receiver, method.getSimpleName().toString());
            if (element != null) {
              receiver = element;
              continue;
            }
            // Any other method reads the value whole, unseen where it holds a class of the
            // application.
            final var inside = reads.inside(receiver);
            if (!hops.isEmpty() && inside != null) {
              note(
                ChainWording.unseenRead(
                  fieldName,
                  place(hops),
                  method.getEnclosingElement().getSimpleName() + "." + method.getSimpleName(),
                  inside
                )
              );
            }
            break;
          }
          hops.add(new ReadsAll.Hop<>(env.getTypeUtils().erasure(receiver), property));
          receiver = memberType(props, receiver, property);
          if (receiver == null) break;
        }
        if (hops.isEmpty()) continue;
        readPaths.add(new ReadsAll.Path<>(List.copyOf(hops), written(word, false)));
        if (stopped != null && receiver != null && holdsApplication(receiver)) notePlainMapper(stopped, place(hops));
      }
    }

    /** Adds {@code note}, once. */
    private void note(final String note) {
      if (note != null && !readNotes.contains(note)) readNotes.add(note);
    }

    /**
     * Notes that {@code mapper}, where it names a plain {@code map} chain, is handed {@code place}.
     */
    private void notePlainMapper(final ExpressionTree mapper, final String place) {
      if (elementAt(unit, mapper) instanceof VariableElement field) note(plainMapperNote(field, place));
    }

    /**
     * The note that the mapper {@code field}, a plain {@code map(...)} chain, is handed {@code
     * place}, which it reads only as its words name; null for any other mapper.
     */
    private String plainMapperNote(final VariableElement field, final String place) {
      final var chain = trees.getTree(field) instanceof VariableTree tree ? chainOf(tree.getInitializer()) : null;
      if (chain == null || !selectedName(chain.start()).equals("map")) return null;
      return ChainWording.plainMapperHanded(
        fieldName,
        place,
        field.getEnclosingElement().getSimpleName() + "." + field.getSimpleName()
      );
    }

    /**
     * The place {@code hops} read, written from the source's simple name, as {@code
     * S.billing.city}.
     */
    private String place(final List<ReadsAll.Hop<TypeMirror>> hops) {
      final var place = new StringBuilder(source.getSimpleName());
      for (final var hop : hops) place.append('.').append(hop.property());
      return place.toString();
    }

    /**
     * The {@code set} or, where {@code each}, the {@code each} {@code word} as written, its filler
     * left out.
     */
    private String written(final MethodInvocationTree word, final boolean each) {
      final var arg = word.getArguments().getFirst();
      final var accessor =
        simple(target) + "::" + (arg instanceof MemberReferenceTree reference ? reference.getName().toString() : "...");
      return each ? "each(" + accessor + ", ...)" : "set(" + accessor + ")";
    }

    /**
     * Whether {@code type}, or what it holds as a collection, an {@code Optional} or a map's
     * values, is a class of the application.
     */
    private boolean holdsApplication(final TypeMirror type) {
      if (reaches(type)) return true;
      if (!(type instanceof DeclaredType declared)) return false;
      for (final var argument : declared.getTypeArguments()) if (holdsApplication(argument)) return true;
      return false;
    }

    /** Whether {@code type} is a class of the application, whose properties a mapAll asks about. */
    private boolean reaches(final TypeMirror type) {
      if (
        !(env.getTypeUtils().asElement(type) instanceof TypeElement element) || element.getKind() == ElementKind.ENUM
      ) {
        return false;
      }
      final var name = env.getElementUtils().getPackageOf(element).getQualifiedName().toString();
      return !(name.equals("java") || name.startsWith("java.") || name.startsWith("javax.") || name.startsWith("jdk."));
    }

    /**
     * The type of property {@code property} of {@code owner}, an interface's reader included, or
     * null.
     */
    private TypeMirror memberType(final MirrorProps props, final TypeMirror owner, final String property) {
      return new ReadsAll<>(props).memberType(env.getTypeUtils().erasure(owner), property);
    }

    /**
     * The target properties a chain's {@code from} or {@code using} fills, each with its word as a
     * failure names it, as {@code set(CalendarEvent::start)}.
     */
    private final Map<String, String> places = new HashMap<>();

    /**
     * {@code computedFrom}, each value a chain's word computes wrapped so its failure says where it
     * happened, as the runtime path's does: an expression still, so it reads what the bridge's
     * method has in scope.
     */
    private Map<String, String> placed(final Map<String, String> computedFrom) {
      if (chain == null || places.isEmpty()) return computedFrom;
      final var placed = new LinkedHashMap<String, String>();
      for (final var entry : computedFrom.entrySet()) {
        final var place = places.get(entry.getKey());
        placed.put(
          entry.getKey(),
          place == null
            ? entry.getValue()
            : "switch (0) { default -> { try { yield " +
              entry.getValue() +
              "; } catch (final RuntimeException __failure) { throw io.github.eschizoid.telescope.conversion.MappedAt.at(" +
              "__failure, \"" +
              ChainWording.place(fieldName, place) +
              "\"); } } }"
        );
      }
      return placed;
    }

    /**
     * The type of each function a lambda step of the chain is, in the order the chain holds them.
     */
    private final List<String> functions = new ArrayList<>();

    /** The place among all the steps of the chain's from words of each function above. */
    private final List<Integer> functionPlaces = new ArrayList<>();

    /** The source text of each function above, or null where the compiler gives none. */
    private final List<String> functionTexts = new ArrayList<>();

    /**
     * The text the source writes for each value a {@code to} or an {@code orElse} is given, keyed
     * as {@code to:shop}, where it is a literal or a name: what {@code explain()} shows of it.
     */
    private final Map<String, String> valueTexts = new LinkedHashMap<>();

    /**
     * Keeps the text of {@code value}, given to the word {@code key} names, where it may be shown.
     */
    private void valueText(final String key, final ExpressionTree value) {
      final var unwrapped = unwrapped(value);
      if (
        !(unwrapped instanceof LiteralTree) &&
        !(unwrapped instanceof IdentifierTree) &&
        !(unwrapped instanceof MemberSelectTree)
      ) {
        return;
      }
      final var text = sourceText(unwrapped);
      if (text != null) valueTexts.put(key, text);
    }

    /** How many steps the from words read so far hold, as the chain counts them. */
    private int fromSteps;

    /** The place of each lambda step among all the steps of the chain's from words. */
    private final Map<Tree, Integer> stepPlaces = new HashMap<>();

    /** The chain's methods, and the functions its lambda steps are with the method taking them. */
    private List<String> withFunctions(final List<String> methods) {
      if (functions.isEmpty()) return withValueTexts(methods);
      final var all = new ArrayList<>(methods);
      final var taking = new StringBuilder(
        "  @SuppressWarnings(\"unchecked\")\n  static void __functions(final java.util.List<Object> functions) {\n"
      );
      final var chainField =
        ((TypeElement) this.chainField.getEnclosingElement()).getQualifiedName() +
        "." +
        this.chainField.getSimpleName();
      for (var i = 0; i < functions.size(); i++) {
        all.add("  private static " + functions.get(i) + " __fn" + i + ";\n");
        // Filled when the chain is built, which a mapper calling this class directly never asks
        // for: the first call asks it.
        all.add(
          "  private static " +
            functions.get(i) +
            " __fn" +
            i +
            "() {\n    if (__fn" +
            i +
            " == null) io.github.eschizoid.telescope.ChainValues.build(" +
            chainField +
            ");\n    if (__fn" +
            i +
            " == null) throw io.github.eschizoid.telescope.ChainValues.unbuilt(\"" +
            bridgeName +
            "\", \"" +
            fieldName +
            "\");\n    return __fn" +
            i +
            ";\n  }\n"
        );
        taking
          .append("    if (__fn")
          .append(i)
          .append(" != null && __fn")
          .append(i)
          .append(" != functions.get(")
          .append(functionPlaces.get(i))
          .append(")) throw io.github.eschizoid.telescope.ChainValues.handedTwice(\"")
          .append(bridgeName)
          .append("\", \"")
          .append(fieldName)
          .append("\");\n");
        taking
          .append("    __fn")
          .append(i)
          .append(" = (")
          .append(functions.get(i))
          .append(") functions.get(")
          .append(functionPlaces.get(i))
          .append(");\n");
      }
      all.add(taking.append("  }\n").toString());
      // explain() shows each lambda as written, which the running program does not hold.
      final var texts = new StringBuilder(
        "  static String __lambdaText(final int place) {\n    return switch (place) {\n"
      );
      for (var i = 0; i < functions.size(); i++) {
        if (functionTexts.get(i) == null) continue;
        texts
          .append("      case ")
          .append(functionPlaces.get(i))
          .append(" -> \"")
          .append(escaped(functionTexts.get(i)))
          .append("\";\n");
      }
      all.add(texts.append("      default -> null;\n    };\n  }\n").toString());
      return withValueTexts(List.copyOf(all));
    }

    /**
     * {@code methods}, and where the chain gave a {@code to} or an {@code orElse} a literal or a
     * name, the method answering each one's text, which {@code explain()} shows.
     */
    private List<String> withValueTexts(final List<String> methods) {
      if (valueTexts.isEmpty()) return methods;
      final var texts = new StringBuilder(
        "  static String __valueText(final String key) {\n    return switch (key) {\n"
      );
      for (final var entry : valueTexts.entrySet()) {
        texts
          .append("      case \"")
          .append(escaped(entry.getKey()))
          .append("\" -> \"")
          .append(escaped(entry.getValue()))
          .append("\";\n");
      }
      final var all = new ArrayList<>(methods);
      all.add(texts.append("      default -> null;\n    };\n  }\n").toString());
      return List.copyOf(all);
    }

    /**
     * The text of {@code tree} as the source writes it, each line break and the spaces around it
     * one space, or null where the compiler holds no text for it.
     */
    private String sourceText(final Tree tree) {
      final var positions = trees.getSourcePositions();
      final var start = positions.getStartPosition(unit, tree);
      final var end = positions.getEndPosition(unit, tree);
      try {
        final var content = unit.getSourceFile().getCharContent(true);
        if (start < 0 || end <= start || end > content.length()) return null;
        return content.subSequence((int) start, (int) end).toString().replaceAll("\\s*\\R\\s*", " ");
      } catch (final IOException e) {
        return null;
      }
    }

    /** {@code text} escaped to stand between the quotes of a Java string literal. */
    private static String escaped(final String text) {
      final var out = new StringBuilder();
      for (var i = 0; i < text.length(); i++) {
        final var c = text.charAt(i);
        switch (c) {
          case '\\' -> out.append("\\\\");
          case '"' -> out.append("\\\"");
          case '\t' -> out.append("\\t");
          default -> {
            if (c < ' ') out.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
            else out.append(c);
          }
        }
      }
      return out.toString();
    }

    /**
     * The orElse helper of each {@code from(step, MAPPER)} word, by the target property it fills.
     */
    private final Map<String, String> throughDefaults = new LinkedHashMap<>();

    private final List<FromReference> fromReferences = new ArrayList<>();
    private final List<String> eachNamed = new ArrayList<>();

    private final Map<String, String> ownLanes = new LinkedHashMap<>();

    /**
     * The orElse helper the value of the word being read passes through, before a primitive
     * property's default, or null where the word has no orElse.
     */
    private String defaulted;

    /** {@code called}, passed through the word's orElse helper where it has one. */
    private String defaulted(final String called) {
      return defaulted == null ? called : defaulted + "(" + called + ")";
    }

    /** The constant words of a chain mapping one enum into another, or null. */
    private List<ChainRules.ConstantWord> constants;

    /** A nested class a chain these words name maps, or null. */
    private TypeElement nestedThrough;

    /**
     * A mapper field compiled apart these words name, with no generated class in sight, or null.
     */
    private VariableElement apartMapper;

    /** The generated classes of mapper fields compiled apart these words call, with each field. */
    private final Map<String, String> apartCalls = new LinkedHashMap<>();

    /**
     * The generated class a word naming {@code mapperField} converts through, by its qualified
     * name: the field's own class for a chain, the pair's bridge for any other mapper. The rows of
     * a field compiled apart are not in sight, so it is the class the marker its compilation left
     * names for that very field, which {@link #namesApart} has found on the class path.
     */
    private String generatedOf(
      final VariableElement mapperField,
      final DeclaredType mapperSource,
      final DeclaredType mapperTarget
    ) {
      final var tree = trees.getTree(mapperField);
      if (tree == null) {
        final var owner = (TypeElement) mapperField.getEnclosingElement();
        final var generated = markedClass(mapperField);
        apartCalls.putIfAbsent(generated, owner.getSimpleName() + "." + mapperField.getSimpleName());
        return generated;
      }
      final var owner = (TypeElement) mapperField.getEnclosingElement();
      final var ownerPkg = env.getElementUtils().getPackageOf(owner).getQualifiedName().toString();
      final var prefix = ownerPkg.isEmpty() ? "" : ownerPkg + ".";
      return tree instanceof VariableTree named && chainOf(named.getInitializer()) != null
        ? prefix + chainSimpleName(mapperField)
        : prefix + bridgeSimpleName((TypeElement) mapperSource.asElement(), (TypeElement) mapperTarget.asElement());
    }

    /**
     * The generated class written for {@code mapperField}, a chain compiled apart: the class its
     * name rule gives, where it is on the class path and holds the constant {@link #MAPPER_FIELD}
     * naming that very field, else null. A class of the same name written for another field, as one
     * of a nested class of the same simple name, is never taken for it; an older-form field, whose
     * bridge holds no such constant, runs on the runtime path.
     */
    private String markedClass(final VariableElement mapperField) {
      final var owner = (TypeElement) mapperField.getEnclosingElement();
      final var ownerPkg = env.getElementUtils().getPackageOf(owner).getQualifiedName().toString();
      final var generated = (ownerPkg.isEmpty() ? "" : ownerPkg + ".") + chainSimpleName(mapperField);
      final var type = env.getElementUtils().getTypeElement(generated);
      if (type == null) return null;
      final var field = owner.getQualifiedName() + "#" + mapperField.getSimpleName();
      for (final var member : ElementFilter.fieldsIn(type.getEnclosedElements())) {
        if (member.getSimpleName().contentEquals(MAPPER_FIELD) && field.equals(member.getConstantValue())) {
          return generated;
        }
      }
      return null;
    }

    /**
     * Whether {@code mapperField} was compiled apart with no generated class its marker names for
     * it on the class path, which leaves this chain on the runtime path; the field is kept for the
     * note on this chain.
     */
    private boolean namesApart(
      final VariableElement mapperField,
      final DeclaredType mapperSource,
      final DeclaredType mapperTarget
    ) {
      if (trees.getTree(mapperField) != null || markedClass(mapperField) != null) return false;
      if (apartMapper == null) apartMapper = mapperField;
      return true;
    }

    /**
     * Whether {@code mapperField} holds a chain mapping a nested class, which runs on the runtime
     * path with no generated class to convert through; the class is kept for the note on this
     * chain.
     */
    private boolean namesNestedChain(
      final VariableElement mapperField,
      final DeclaredType mapperSource,
      final DeclaredType mapperTarget
    ) {
      if (!(trees.getTree(mapperField) instanceof VariableTree named) || chainOf(named.getInitializer()) == null) {
        return false;
      }
      for (final var side : List.of(mapperSource, mapperTarget)) {
        final var type = (TypeElement) side.asElement();
        if (type.getNestingKind() != NestingKind.TOP_LEVEL) {
          if (nestedThrough == null) nestedThrough = type;
          return true;
        }
      }
      return false;
    }

    /**
     * Takes {@code words}, the constant words of a chain mapping one enum into another, recording
     * each as the generated provider names it: {@code Constant}, and the source constants joined by
     * commas, then {@code >} and the target constant.
     */
    void constantWords(final List<ChainRules.ConstantWord> words) {
      constants = List.copyOf(words);
      for (final var word : words) {
        rowKinds.add("Constant");
        rowAccessors.add(String.join(",", word.sources()) + ">" + word.target());
      }
    }

    /**
     * A chain's {@code from(...)}, filling the target property {@code tgtArg} names, with the
     * {@code orElse} after it or null: one property of the source, read as a pass-through; one
     * method of it, as a computed value; a path of up to five properties, as a source path; and
     * steps that are not all properties as a method of the generated mapper calling each in turn.
     */
    Refused chainFrom(final MethodInvocationTree word, final ExpressionTree tgtArg, final MethodInvocationTree orElse) {
      order++;
      final List<? extends ExpressionTree> args = word.getArguments().stream().map(Rows::unwrapped).toList();
      final var mistake = stepMistake(args, orElse, tgtArg);
      if (mistake != null) return mistake;
      final var tgtMethod = methodName(tgtArg);
      final var lambdaLast = args.getLast() instanceof LambdaExpressionTree;
      if (args.size() == 2 && !(args.get(1) instanceof MemberReferenceTree) && !lambdaLast) {
        if (args.get(0) instanceof LambdaExpressionTree lambda) {
          final var written = accessorName(tgtArg);
          return new Refused(
            lambda,
            ChainWording.lambdaGiven(
              fieldName,
              "from",
              written,
              "set(" + written + ").from(" + simple(source) + "::…, …)"
            )
          );
        }
        return chainThrough(word, tgtArg, args.get(0), args.get(1), orElse);
      }
      if (args.size() == 1 && !(args.getFirst() instanceof MemberReferenceTree) && !lambdaLast) {
        return chainWhole(word, tgtArg, args.getFirst(), orElse);
      }
      if (args.stream().anyMatch(LambdaExpressionTree.class::isInstance)) {
        final var shown = "set(" + simple(target) + "::" + tgtMethod + ").from(...)";
        for (var i = 0; i < args.size(); i++) {
          if (
            args.get(i) instanceof LambdaExpressionTree lambda &&
            lambda.getBodyKind() == LambdaExpressionTree.BodyKind.STATEMENT
          ) {
            final var head = "." + ChainWording.setWord(simple(target), tgtMethod) + ".from(";
            final var written = new ArrayList<String>();
            final var fixed = new ArrayList<String>();
            for (final var arg : args) {
              written.add(arg == lambda ? parameters(lambda) + " -> { ... }" : arg.toString());
              fixed.add(arg == lambda ? ChainWording.UNKNOWN : arg.toString());
            }
            return new Refused(
              lambda,
              ChainWording.lambdaBlock(
                fieldName,
                filledName(tgtArg),
                head + String.join(", ", written) + ")",
                head + String.join(", ", fixed) + ")",
                "a method of yours holding the body" +
                  (i == 0 ? ", taking " + ChainWording.withArticle(simple(source)) : "")
              )
            );
          }
        }
        // A from is one lambda or method references; a lambda among other steps is refused,
        // showing the line as method references where the lambda's body reads as some.
        if (args.size() > 1) {
          return new Refused(
            args.stream().filter(LambdaExpressionTree.class::isInstance).findFirst().orElseThrow(),
            ChainWording.lambdaAmongSteps(fieldName, shown, stepsOf(args, tgtArg))
          );
        }
        // A lambda Java checked against the property came through an overload whose last
        // parameter is a Computed; one with a typed parameter binds the overload that checks
        // nothing.
        if (lambdaLast && !boundToComputed(word)) {
          return new Refused(args.getLast(), ChainWording.lambdaTyped(fieldName, shown));
        }
        // Java checked what a lambda gives against the property; the generated mapper calls the
        // function the chain holds, which the chain hands it when it is built.
        final var helper = orElse == null ? null : orElseHelper(orElse, tgtArg);
        if (helper instanceof Refused refused) return refused;
        for (var i = 0; i < args.size(); i++) stepPlaces.put(args.get(i), fromSteps + i);
        fromSteps += args.size();
        final var steps = new ArrayList<String>(args.size());
        for (final var arg : args) steps.add(methodName(arg));
        final var refused = stepsCalled(word, tgtArg, args, (String) helper, null);
        if (refused != null) return refused;
        recordChainWord("From", String.join(".", steps) + ">" + tgtMethod + (orElse == null ? "" : "?"));
        chain.add(new PairWalk.KeyedRow<>(source.asType(), target.asType(), PairWalk.RowKind.KEEP, null, tgtMethod));
        return null;
      }
      fromSteps += args.size();
      final var helper = orElse == null ? null : orElseHelper(orElse, tgtArg);
      if (helper instanceof Refused refused) return refused;
      final var conversion = boundToComputed(word) ? null : fromConversion(tgtArg, args);
      if (conversion instanceof Refused refused) return refused;
      if (conversion != null) {
        // The value converts as a property of the same name would: the steps are called, and the
        // last one's value converted, in a method of the generated mapper.
        final var steps = new ArrayList<String>(args.size());
        for (final var arg : args) steps.add(methodName(arg));
        final var refused = stepsCalled(word, tgtArg, args, (String) helper, (String) conversion);
        if (refused != null) return refused;
        recordChainWord("From", String.join(".", steps) + ">" + tgtMethod + (orElse == null ? "" : "?"));
        chain.add(new PairWalk.KeyedRow<>(source.asType(), target.asType(), PairWalk.RowKind.KEEP, null, tgtMethod));
        return null;
      }
      final var steps = new ArrayList<String>(args.size());
      for (final var arg : args) steps.add(methodName(arg));
      final var named = String.join(".", steps) + ">" + tgtMethod + (orElse == null ? "" : "?");
      if (args.size() > 1) {
        final var hops = orElse == null ? hops(args, args, source) : null;
        if (hops instanceof Refused refused && refused.message() == null) return refused;
        final Refused refused;
        if (hops instanceof List<?> path) refused = sourcePath(word, args.getFirst(), path, tgtArg);
        else refused = stepsCalled(word, tgtArg, args, (String) helper, null);
        if (refused != null) return refused;
        recordChainWord("From", named);
        chain.add(new PairWalk.KeyedRow<>(source.asType(), target.asType(), PairWalk.RowKind.KEEP, null, tgtMethod));
        return null;
      }
      // One step is a function of the source, whether it reads a property or calls another method,
      // so the source property it reads still fills the target property of its own name.
      final var read = args.getFirst();
      defaulted = (String) helper;
      final var refused = computedFrom(word, List.of(tgtArg, read));
      defaulted = null;
      if (refused != null) return refused;
      recordChainWord("From", named);
      chain.add(new PairWalk.KeyedRow<>(source.asType(), target.asType(), PairWalk.RowKind.KEEP, null, tgtMethod));
      return null;
    }

    /**
     * The refusal of a {@code from} whose steps, method references, javac would refuse with a page
     * of overloads, in one line where the processor is sure of the mistake: a step that does not
     * take what the step before it gives, the line with the forgotten step where one property leads
     * to it; a first step of the class the mapper fills; a method its class does not have; and an
     * {@code orElse} the property cannot hold. Null where the steps fit, or where the processor is
     * not sure, so javac speaks.
     */
    private Refused stepMistake(
      final List<? extends ExpressionTree> args,
      final MethodInvocationTree orElse,
      final ExpressionTree tgtArg
    ) {
      if (args.isEmpty() || !args.stream().allMatch(MemberReferenceTree.class::isInstance)) return null;
      final var types = env.getTypeUtils();
      final var written = args.stream().map(Object::toString).toList();
      TypeMirror given = source.asType();
      for (var i = 0; i < args.size(); i++) {
        final var reference = (MemberReferenceTree) args.get(i);
        if (reference.getMode() != MemberReferenceTree.ReferenceMode.INVOKE) return null;
        // The qualifier is resolved by the names in scope, attributing nothing: attributing the
        // chain would have javac report what it cannot resolve before this refusal does.
        final var owner =
          chainField == null
            ? null
            : ScopedTypes.resolve(
                env.getElementUtils(),
                unit,
                reference.getQualifierExpression().toString(),
                (TypeElement) chainField.getEnclosingElement()
              );
        if (owner == null) return null;
        final var name = reference.getName().toString();
        final var named = ElementFilter.methodsIn(env.getElementUtils().getAllMembers(owner))
          .stream()
          .filter(method -> method.getSimpleName().contentEquals(name))
          .toList();
        if (named.isEmpty()) return null;
        final var gives = stepGives(named, owner, given);
        if (gives == null) return null;
        if (gives.isPresent()) {
          given = gives.get();
          continue;
        }
        final var ownerType = types.erasure(owner.asType());
        if (i == 0 && types.isSameType(ownerType, types.erasure(target.asType()))) {
          final var read = new ReadsAll<>(new MirrorProps(types, env.getElementUtils())).propertyRead(
            source.asType(),
            name
          );
          final var head = "." + ChainWording.setWord(simple(target), methodOf(tgtArg)) + ".from(";
          return new Refused(
            reference,
            ChainWording.stepReadsTarget(
              fieldName,
              filledName(tgtArg),
              written.getFirst(),
              simple(target),
              simple(source),
              head + String.join(", ", written) + ")",
              read == null ? null : head + simple(source) + "::" + name + ")",
              head + simple(source) + "::" + ChainWording.UNKNOWN + ")"
            )
          );
        }
        return new Refused(reference, wrongStep(owner, written, i, plain(given), tgtArg));
      }
      return orElseMistake(orElse, tgtArg);
    }

    /**
     * What the step, any of the methods {@code named} of {@code owner}, gives applied to a value of
     * {@code stepGiven}: the type, empty where none of them takes it, or null where the processor
     * is not sure, as for a generic method, a varargs one, a type left to a variable, or a value
     * whose type has a wildcard among its type arguments.
     */
    private Optional<TypeMirror> stepGives(
      final List<ExecutableElement> named,
      final TypeElement owner,
      final TypeMirror stepGiven
    ) {
      final var types = env.getTypeUtils();
      final var given = plain(stepGiven);
      if (given == null || given.getKind() == TypeKind.VOID) return null;
      final var value = given.getKind().isPrimitive() ? types.boxedClass((PrimitiveType) given).asType() : given;
      TypeMirror gives = null;
      for (final var method : named) {
        if (!method.getTypeParameters().isEmpty() || method.isVarArgs()) return null;
        final TypeMirror result;
        if (!method.getModifiers().contains(Modifier.STATIC) && method.getParameters().isEmpty()) {
          if (!types.isAssignable(types.erasure(value), types.erasure(owner.asType()))) continue;
          result = memberReturn(method, value);
        } else if (method.getModifiers().contains(Modifier.STATIC) && method.getParameters().size() == 1) {
          final var parameter = method.getParameters().getFirst().asType();
          if (mentionsVariable(parameter)) return null;
          if (!types.isAssignable(given, parameter) && !types.isAssignable(value, parameter)) continue;
          result = method.getReturnType();
        } else {
          continue;
        }
        if (result == null || mentionsVariable(result) || result.getKind() == TypeKind.VOID) return null;
        if (gives != null && !types.isSameType(gives, result)) return null;
        gives = result;
      }
      return Optional.ofNullable(gives);
    }

    /**
     * {@code type} where it is a plain type: a primitive, an array of one, or a declared type with
     * no wildcard, type variable or intersection anywhere among its type arguments; else null,
     * since what such a value gives a step, or what a step called on it gives, the processor is not
     * sure of.
     */
    private static TypeMirror plain(final TypeMirror type) {
      return switch (type) {
        case null -> null;
        case ArrayType array -> plain(array.getComponentType()) == null ? null : array;
        case DeclaredType declared -> declared.getKind() == TypeKind.DECLARED &&
        declared
          .getTypeArguments()
          .stream()
          .allMatch(argument -> plain(argument) != null)
          ? declared
          : null;
        default -> type.getKind().isPrimitive() || type.getKind() == TypeKind.VOID ? type : null;
      };
    }

    /** What the instance {@code method} gives called on a value of {@code value}, or null. */
    private TypeMirror memberReturn(final ExecutableElement method, final TypeMirror value) {
      if (!(value instanceof DeclaredType declared)) return method.getReturnType();
      try {
        return ((ExecutableType) env.getTypeUtils().asMemberOf(declared, method)).getReturnType();
      } catch (final IllegalArgumentException e) {
        return null;
      }
    }

    /** Whether {@code type} names a type variable anywhere in it. */
    private static boolean mentionsVariable(final TypeMirror type) {
      return switch (type) {
        case TypeVariable __ -> true;
        case ArrayType array -> mentionsVariable(array.getComponentType());
        case WildcardType wildcard -> (wildcard.getExtendsBound() != null &&
          mentionsVariable(wildcard.getExtendsBound())) ||
        (wildcard.getSuperBound() != null && mentionsVariable(wildcard.getSuperBound()));
        case DeclaredType declared -> declared.getTypeArguments().stream().anyMatch(Rows::mentionsVariable);
        default -> false;
      };
    }

    /**
     * The refusal of the step {@code written[at]}, a method of {@code owner} that takes nothing of
     * {@code given}: the line with the forgotten step where one property of the given value is one
     * the step takes, else what the step takes and what is given.
     */
    private String wrongStep(
      final TypeElement owner,
      final List<String> written,
      final int at,
      final TypeMirror given,
      final ExpressionTree tgtArg
    ) {
      final var types = env.getTypeUtils();
      final var props = new MirrorProps(types, env.getElementUtils());
      final var givenName =
        given instanceof DeclaredType declared ? declared.asElement().getSimpleName().toString() : given.toString();
      final var leading = new ArrayList<Property<TypeMirror>>();
      if (given instanceof DeclaredType) {
        var listed = props.properties(types.erasure(given));
        if (listed.isEmpty()) listed = props.interfaceReaders(types.erasure(given));
        for (final var property : listed) {
          final var member = property.member();
          final var held = member.getKind().isPrimitive() ? types.boxedClass((PrimitiveType) member).asType() : member;
          if (types.isAssignable(types.erasure(held), types.erasure(owner.asType()))) leading.add(property);
        }
      }
      final var taken = owner.getSimpleName().toString();
      final var fixed = new ArrayList<>(written);
      final String note;
      if (leading.size() == 1) {
        fixed.add(at, givenName + "::" + leading.getFirst().reader());
        note = "";
      } else if (leading.size() > 1) {
        fixed.add(at, givenName + "::" + ChainWording.UNKNOWN);
        note = ChainWording.stepAmong(taken, givenName, leading.stream().map(Property::name).toList());
      } else {
        fixed.add(at, ChainWording.UNKNOWN);
        note = ChainWording.stepFromNothing(taken, givenName);
      }
      final var head = "." + ChainWording.setWord(simple(target), methodOf(tgtArg)) + ".from(";
      return ChainWording.stepNotTaking(
        fieldName,
        filledName(tgtArg),
        written.get(at),
        taken,
        givenName,
        head + String.join(", ", written) + ")",
        head + String.join(", ", fixed) + ")",
        note
      );
    }

    /** The parameters of {@code lambda} by name, as {@code order} or {@code (a, b)}. */
    private static String parameters(final LambdaExpressionTree lambda) {
      final var names = lambda
        .getParameters()
        .stream()
        .map(p -> p.getName().toString())
        .toList();
      return names.size() == 1 ? names.getFirst() : "(" + String.join(", ", names) + ")";
    }

    /** The method {@code tgtArg}, a target accessor, names, as written after {@code ::}. */
    private static String methodOf(final ExpressionTree tgtArg) {
      return tgtArg instanceof MemberReferenceTree reference ? reference.getName().toString() : tgtArg.toString();
    }

    /** The property of the target {@code tgtArg} names, or the accessor as written. */
    private String filledName(final ExpressionTree tgtArg) {
      return accessor(tgtArg, target) instanceof Accessor t ? t.property() : methodOf(tgtArg);
    }

    /**
     * The refusal of {@code orElse}, a value the property {@code tgtArg} names cannot hold, as
     * {@code orElse(5)} into text; null for any other.
     */
    private Refused orElseMistake(final MethodInvocationTree orElse, final ExpressionTree tgtArg) {
      if (orElse == null || orElse.getArguments().size() != 1) return null;
      final var arg = orElse.getArguments().getFirst();
      if (arg instanceof LambdaExpressionTree || arg instanceof MemberReferenceTree) return null;
      if (!(accessor(tgtArg, target) instanceof Accessor t)) return null;
      final var types = env.getTypeUtils();
      final var given = trees.getTypeMirror(TreePath.getPath(unit, arg));
      if (given == null || given.getKind() == TypeKind.ERROR || given.getKind() == TypeKind.NULL) return null;
      // A value of an interface, as a Fallback, may be what another orElse takes.
      if (env.getTypeUtils().asElement(given) instanceof TypeElement type && type.getKind().isInterface()) return null;
      final var held = t.type().getKind().isPrimitive()
        ? types.boxedClass((PrimitiveType) t.type()).asType()
        : t.type();
      if (mentionsVariable(held) || types.isAssignable(given, held)) return null;
      final var givenName =
        given instanceof DeclaredType declared ? declared.asElement().getSimpleName().toString() : given.toString();
      return new Refused(
        arg,
        ChainWording.orElseNotHeld(
          fieldName,
          "orElse(" + arg + ")",
          givenName,
          simple(target),
          t.property(),
          ChainWording.simpleNames(t.type().toString())
        )
      );
    }

    /**
     * A {@code from} whose steps are not all properties, filling the target property {@code tgtArg}
     * names: a static method of the generated mapper calling each step on what the one before gave,
     * directly, and giving null where a step gave null, then passing the value through {@code
     * helper}, the word's orElse, where it has one. Where the generated mapper's package cannot
     * name the property's type, no method can return it, so the same calls are written in place as
     * a block giving the value, and a step's value that package cannot name is held in a local
     * whose type is inferred, as Java written there by hand would hold it.
     */
    private Refused stepsCalled(
      final MethodInvocationTree word,
      final ExpressionTree tgtArg,
      final List<? extends ExpressionTree> args,
      final String helper,
      final String conversion
    ) {
      final var tgt = accessor(tgtArg, target);
      if (tgt instanceof Refused refused) return refused;
      final var t = (Accessor) tgt;
      final var written = accessorName(tgtArg);
      final var method = "__from_" + t.property();
      final var body = new StringBuilder();
      // An empty Optional is nothing: with an orElse the method gives null for it, which the orElse
      // answers, so it returns the property's type boxed.
      final var lastGives =
        elementAt(unit, args.getLast()) instanceof ExecutableElement last ? last.getReturnType() : null;
      final var emptyAnswered =
        helper != null &&
        lastGives instanceof DeclaredType gives &&
        ((TypeElement) gives.asElement()).getQualifiedName().contentEquals("java.util.Optional");
      final var returned =
        emptyAnswered && t.type().getKind().isPrimitive()
          ? env.getTypeUtils().boxedClass((PrimitiveType) t.type()).asType()
          : t.type();
      final var inPlace = !accessible(returned);
      final var give = inPlace ? "yield " : "return ";
      var value = SOURCE;
      for (var i = 0; i < args.size(); i++) {
        final var step = chainStep(
          args.get(i),
          value,
          written,
          "." +
            ChainWording.setWord(simple(target), methodOf(tgtArg)) +
            ".from(" +
            String.join(", ", args.stream().map(Object::toString).toList()) +
            ")"
        );
        if (step instanceof Refused refused) return refused;
        final var call = (String) step;
        if (i == args.size() - 1) {
          if (emptyAnswered) {
            body
              .append("    final ")
              .append(localType(lastGives))
              .append(" __last = ")
              .append(call)
              .append(";\n    if (__last == null || __last.isEmpty()) ")
              .append(give)
              .append("null;\n");
            body
              .append("    ")
              .append(give)
              .append(conversion == null ? "__last" : conversion.formatted("__last"))
              .append(";\n");
            break;
          }
          body.append("    ").append(give).append(conversion == null ? call : conversion.formatted(call)).append(";\n");
          break;
        }
        final var local = "__s" + (i + 1);
        body
          .append("    final ")
          .append(localType(stepGives(args.get(i))))
          .append(' ')
          .append(local)
          .append(" = ")
          .append(call)
          .append(";\n")
          .append("    if (")
          .append(local)
          .append(" == null) ")
          .append(give)
          .append("null;\n");
        value = local;
      }
      if (!inPlace) chainMethods.add(
        (conversion == null ? "" : "  @SuppressWarnings(\"unchecked\")\n") +
          "  private static " +
          typeText(returned) +
          " " +
          method +
          "(final " +
          typeText(source.asType()) +
          " " +
          SOURCE +
          ") {\n" +
          body +
          "  }\n"
      );
      final var called = inPlace ? "switch (0) { default -> {\n" + body + "    } }" : method + "(" + SOURCE + ")";
      final var filled = defaultedOr(called, helper);
      final var into = writtenPrimitive(t);
      final var valueText = into != null ? intoPrimitive(filled, t, readField(args.getFirst(), t), into) : filled;
      if (!writes(word, t.property()) || computes.containsKey(t.property())) {
        return new Refused(word, PairingMessages.duplicateTargetRow(simple(source), simple(target), t.property()));
      }
      computedFrom.put(t.property(), valueText);
      places.put(t.property(), ChainWording.setWord(simple(target), t.method()));
      lastFilled = t.property();
      rowKinds.add("ComputeFromSource");
      rowAccessors.add(">");
      return null;
    }

    /**
     * How the value the last of {@code args} gives converts into the target property {@code tgtArg}
     * names, as a property of the same name would: null where it fits as it is, or a step is no
     * method reference; the expression converting it, with {@code %s} where the value goes, through
     * a converter the generated class holds; or the refusal, in the runtime path's words.
     */
    private Object fromConversion(final ExpressionTree tgtArg, final List<? extends ExpressionTree> args) {
      final var tgt = accessor(tgtArg, target);
      if (!(tgt instanceof Accessor t)) return null;
      final var names = new ArrayList<String>(args.size());
      TypeMirror receiver = env.getTypeUtils().erasure(source.asType());
      // The first step of those since which the type of the value is not known.
      String unknown = null;
      for (final var arg : args) {
        if (
          !(arg instanceof MemberReferenceTree reference) ||
          !(trees.getElement(TreePath.getPath(unit, arg)) instanceof ExecutableElement method)
        ) {
          return null;
        }
        names.add(referenceName(arg));
        receiver = referenceGives(reference, method, receiver);
        unknown = receiver != null ? null : unknown != null ? unknown : names.getLast();
      }
      final var written = "set(" + simple(target) + "::" + t.method() + ").from(" + String.join(", ", names) + ")";
      final var props = new MirrorProps(env.getTypeUtils(), env.getElementUtils());
      final var decided = new ChainRules<>(props)
        .withEntities(new MirrorLinks(env.getElementUtils(), env.getTypeUtils(), props).entities())
        .fromValue(
          fieldName,
          written,
          source.asType(),
          args.size(),
          receiver,
          shown(t),
          target.asType(),
          t.property(),
          unknown
        );
      return switch (decided) {
        case ChainRules.Fits __ -> null;
        case ChainRules.Refused refused -> new Refused(args.getLast(), refused.refusal());
        case ChainRules.Refers __ -> {
          fromReferences.add(new FromReference(t.property(), methodName(args.getLast()), receiver));
          // A value naming no entity is refused naming the source property the first step reads.
          final var first = methodName(args.getFirst());
          final var field = source.getKind() == ElementKind.RECORD ? first : PropertyNames.property(first);
          yield ("io.github.eschizoid.telescope.conversion.ContainerCopy.located(%s, __v -> " +
            referMethod(t.property()) +
            "(__v), \"" +
            field +
            "\")");
        }
        case ChainRules.Converts __ -> {
          final var converter = "__cv_" + t.property();
          chainMethods.add(
            "  private static final java.util.function.Function<Object, Object> " +
              converter +
              " = io.github.eschizoid.telescope.ChainValues.converter(" +
              typeExpression(receiver) +
              ", " +
              typeExpression(shown(t)) +
              ", \"" +
              t.property() +
              "\");\n"
          );
          yield "(" + typeText(t.type()) + ") " + converter + ".apply(%s)";
        }
      };
    }

    /**
     * The full type the method reference {@code reference} to {@code method} gives, applied to a
     * value of {@code receiver}, as the runtime path reads it: the class a constructor builds, null
     * where that class is generic; an unbound method's return as a member of {@code receiver}, its
     * declared return where {@code receiver} is a generic class used raw; any other method's
     * declared return. Null where that names a type variable, or {@code receiver} is not known.
     */
    private TypeMirror referenceGives(
      final MemberReferenceTree reference,
      final ExecutableElement method,
      final TypeMirror receiver
    ) {
      if (method.getKind() == ElementKind.CONSTRUCTOR) {
        final var built = (TypeElement) method.getEnclosingElement();
        return built.getTypeParameters().isEmpty() ? built.asType() : null;
      }
      final var unbound =
        !method.getModifiers().contains(Modifier.STATIC) &&
        trees.getElement(TreePath.getPath(unit, reference.getQualifierExpression())) instanceof TypeElement;
      final TypeMirror gives;
      final var boxed =
        receiver instanceof PrimitiveType primitive ? env.getTypeUtils().boxedClass(primitive).asType() : receiver;
      if (!unbound) gives = method.getReturnType();
      else if (!(boxed instanceof DeclaredType applied)) return null;
      else if (
        applied.getTypeArguments().isEmpty() && !((TypeElement) applied.asElement()).getTypeParameters().isEmpty()
      ) gives = method.getReturnType();
      else gives = ((ExecutableType) env.getTypeUtils().asMemberOf(applied, method)).getReturnType();
      return namesTypeVariable(gives) ? null : gives;
    }

    /** Whether {@code type} names a type variable, in itself or in any part of it. */
    private static boolean namesTypeVariable(final TypeMirror type) {
      return switch (type) {
        case TypeVariable __ -> true;
        case ArrayType array -> namesTypeVariable(array.getComponentType());
        case WildcardType wildcard -> (wildcard.getExtendsBound() != null &&
          namesTypeVariable(wildcard.getExtendsBound())) ||
        (wildcard.getSuperBound() != null && namesTypeVariable(wildcard.getSuperBound()));
        case DeclaredType declared -> declared.getTypeArguments().stream().anyMatch(Rows::namesTypeVariable);
        default -> false;
      };
    }

    /**
     * The expression naming the full type {@code type} at run time: a class literal, or {@code
     * ChainValues.type} over the class and its arguments. The type holds no variable and no
     * wildcard, as the chain rules found.
     */
    private String typeExpression(final TypeMirror type) {
      final var types = env.getTypeUtils();
      if (!(type instanceof DeclaredType declared) || declared.getTypeArguments().isEmpty()) {
        return types.erasure(type) + ".class";
      }
      final var arguments = new ArrayList<String>();
      for (final var argument : declared.getTypeArguments()) arguments.add(typeExpression(argument));
      return (
        "io.github.eschizoid.telescope.ChainValues.type(" +
        types.erasure(type) +
        ".class, " +
        String.join(", ", arguments) +
        ")"
      );
    }

    /**
     * How a message names the method reference {@code arg}, as the runtime path names it: an
     * unbound instance method by the class it is applied to, any other by the class declaring it, a
     * constructor as {@code Owner::new}.
     */
    private String referenceName(final ExpressionTree arg) {
      if (!(arg instanceof MemberReferenceTree reference)) return arg.toString();
      final var element = trees.getElement(TreePath.getPath(unit, arg));
      if (!(element instanceof ExecutableElement method)) return reference.getName().toString();
      final var declaring = (TypeElement) method.getEnclosingElement();
      if (method.getKind() == ElementKind.CONSTRUCTOR) return declaring.getSimpleName() + "::new";
      final var qualifier = trees.getTypeMirror(TreePath.getPath(unit, reference.getQualifierExpression()));
      final var unbound =
        !method.getModifiers().contains(Modifier.STATIC) &&
        trees.getElement(TreePath.getPath(unit, reference.getQualifierExpression())) instanceof TypeElement;
      final var owner =
        unbound && qualifier instanceof DeclaredType applied ? (TypeElement) applied.asElement() : declaring;
      return owner.getSimpleName() + "::" + method.getSimpleName();
    }

    /**
     * A chain's {@code from(MAPPER)}: the target property is what the generated mapper of the field
     * {@code mapperArg} names makes of the whole source, called directly, its services handed on.
     */
    private Refused chainWhole(
      final MethodInvocationTree word,
      final ExpressionTree tgtArg,
      final ExpressionTree mapperArg,
      final MethodInvocationTree orElse
    ) {
      final var helper = orElse == null ? null : orElseHelper(orElse, tgtArg);
      if (helper instanceof Refused refused) return refused;
      final var tgt = accessor(tgtArg, target);
      if (tgt instanceof Refused refused) return refused;
      final var t = (Accessor) tgt;
      final var mapper = elementAt(unit, mapperArg);
      if (
        !(mapperArg instanceof IdentifierTree || mapperArg instanceof MemberSelectTree) ||
        !(mapper instanceof VariableElement mapperField) ||
        mapperField.getKind() != ElementKind.FIELD ||
        !mapperField.getModifiers().contains(Modifier.STATIC) ||
        !(mapperField.asType() instanceof DeclaredType mapperType) ||
        mapperType.getTypeArguments().size() != 2 ||
        !(mapperType.getTypeArguments().get(0) instanceof DeclaredType mapperSource) ||
        !(mapperType.getTypeArguments().get(1) instanceof DeclaredType mapperTarget)
      ) {
        return new Refused(
          mapperArg,
          RefusalLayout.of(fieldName + " cannot call the mapper from(...) names: it takes a static final field")
            .write(".from(" + ChainWording.UNKNOWN + ")", "a static final field holding a mapper of the source")
            .text()
        );
      }
      final var later = declaredLater(word, mapperField, "set(" + simple(target) + "::" + t.method() + ").from(...)");
      if (later != null) return later;
      final var mark = orElse == null ? "" : "?";
      final var label = mapperField.getEnclosingElement().getSimpleName() + "." + mapperField.getSimpleName();
      if (
        namesNestedChain(mapperField, mapperSource, mapperTarget) || namesApart(mapperField, mapperSource, mapperTarget)
      ) {
        rowKinds.add("From");
        rowAccessors.add(">" + t.method() + mark);
        chain.add(new PairWalk.KeyedRow<>(source.asType(), target.asType(), PairWalk.RowKind.KEEP, null, t.method()));
        return null;
      }
      final var via = generatedOf(mapperField, mapperSource, mapperTarget);
      if (env.getElementUtils().getTypeElement(via) == null) awaits.add(via);
      final var called = via + ".forward(" + SOURCE + ")";
      final var filled = defaultedOr(called, (String) helper);
      final var into = writtenPrimitive(t);
      final var valueText = into != null ? intoPrimitive(filled, t, t.property(), into) : filled;
      if (!writes(word, t.property()) || computes.containsKey(t.property())) {
        return new Refused(word, PairingMessages.duplicateTargetRow(simple(source), simple(target), t.property()));
      }
      computedFrom.put(t.property(), valueText);
      lastFilled = t.property();
      rowKinds.add("From");
      rowAccessors.add(">" + t.method() + mark);
      chain.add(new PairWalk.KeyedRow<>(source.asType(), target.asType(), PairWalk.RowKind.KEEP, null, t.method()));
      return null;
    }

    /**
     * The refusal of {@code word}, naming {@code mapperField}, where that field is the chain's own
     * field or one its class declares after it, which holds null while the chain's field is
     * initialised, in the runtime path's words; else null.
     */
    private Refused declaredLater(final Tree at, final VariableElement mapperField, final String word) {
      if (chainField == null || !mapperField.getEnclosingElement().equals(chainField.getEnclosingElement())) {
        return null;
      }
      final var members = mapperField.getEnclosingElement().getEnclosedElements();
      if (members.indexOf(mapperField) < members.indexOf(chainField)) return null;
      return new Refused(at, ChainWording.mapperDeclaredLater(fieldName, word));
    }

    /**
     * Whether javac bound the {@code from} call {@code word} to an overload whose last parameter is
     * a {@code MapChain.Computed}, so it checked what the last step gives against the property.
     */
    private boolean boundToComputed(final MethodInvocationTree word) {
      return (
        elementAt(unit, word.getMethodSelect()) instanceof ExecutableElement chosen &&
        !chosen.getParameters().isEmpty() &&
        env
          .getTypeUtils()
          .erasure(chosen.getParameters().getLast().asType())
          .toString()
          .equals("io.github.eschizoid.telescope.MapChain.Computed")
      );
    }

    /**
     * The {@code from} of {@code args}, a lambda among method references, written as method
     * references alone, each lambda replaced by the calls its body makes on its parameter, as
     * {@code set(T::x).from(A::b, B::c, C::d)}; or null where a lambda's body is anything else.
     */
    private String stepsOf(final List<? extends ExpressionTree> args, final ExpressionTree tgtArg) {
      final var steps = new ArrayList<String>();
      for (final var arg : args) {
        if (arg instanceof MemberReferenceTree reference) {
          steps.add(referenceName(reference));
          continue;
        }
        if (!(arg instanceof LambdaExpressionTree lambda) || !(lambda.getBody() instanceof ExpressionTree body)) {
          return null;
        }
        final var calls = new ArrayList<String>();
        ExpressionTree at = body;
        while (at instanceof MethodInvocationTree call && call.getMethodSelect() instanceof MemberSelectTree select) {
          if (!call.getArguments().isEmpty()) return null;
          if (!(elementAt(unit, call.getMethodSelect()) instanceof ExecutableElement method)) return null;
          // A reference to a name the class overloads, as Integer::toString, can be ambiguous to
          // javac.
          if (overloaded(method)) return null;
          calls.addFirst(method.getEnclosingElement().getSimpleName() + "::" + method.getSimpleName());
          at = select.getExpression();
        }
        if (calls.isEmpty() || !(at instanceof IdentifierTree)) return null;
        steps.addAll(calls);
      }
      return "set(" + accessorName(tgtArg) + ").from(" + String.join(", ", steps) + ")";
    }

    /**
     * Whether the class declaring {@code method} has another method of its name, its own or
     * inherited.
     */
    private boolean overloaded(final ExecutableElement method) {
      final var owner = (TypeElement) method.getEnclosingElement();
      return (
        ElementFilter.methodsIn(env.getElementUtils().getAllMembers(owner))
          .stream()
          .filter(each -> each.getSimpleName().contentEquals(method.getSimpleName()))
          .count() >
        1
      );
    }

    /** {@code arg} without the parentheses around it. */
    private static ExpressionTree unwrapped(final ExpressionTree arg) {
      var at = arg;
      while (at instanceof ParenthesizedTree parenthesized) at = parenthesized.getExpression();
      return at;
    }

    /**
     * Whether code in the generated mapper's package can name {@code type}: no type variable, no
     * anonymous or local class, nothing private, and nothing of another package that is not public.
     */
    private boolean reachable(final TypeMirror type) {
      return switch (type) {
        case ArrayType array -> reachable(array.getComponentType());
        case WildcardType wildcard -> (wildcard.getExtendsBound() == null || reachable(wildcard.getExtendsBound())) &&
        (wildcard.getSuperBound() == null || reachable(wildcard.getSuperBound()));
        case DeclaredType declared -> {
          var element = declared.asElement();
          while (element instanceof TypeElement owner) {
            if (owner.getNestingKind() == NestingKind.ANONYMOUS || owner.getNestingKind() == NestingKind.LOCAL) {
              yield false;
            }
            if (owner.getModifiers().contains(Modifier.PRIVATE)) yield false;
            if (
              !owner.getModifiers().contains(Modifier.PUBLIC) &&
              !env.getElementUtils().getPackageOf(owner).getQualifiedName().contentEquals(pkg)
            ) {
              yield false;
            }
            element = owner.getEnclosingElement();
          }
          yield declared.getTypeArguments().stream().allMatch(this::reachable);
        }
        default -> type.getKind().isPrimitive();
      };
    }

    /**
     * Whether code in the generated mapper's package can name the class {@code type} erases to:
     * {@link #reachable} asked of the erasure, so a type variable is asked of its bound.
     */
    private boolean accessible(final TypeMirror type) {
      return type.getKind().isPrimitive() || reachable(env.getTypeUtils().erasure(type));
    }

    /**
     * The type a local of the generated mapper holding a value of {@code type} is declared with:
     * {@link #typeText}, or {@code var} where the generated mapper's package cannot name the class.
     */
    private String localType(final TypeMirror type) {
      return accessible(type) ? typeText(type) : "var";
    }

    /** {@code called}, passed through {@code helper} where it is not null. */
    private static String defaultedOr(final String called, final String helper) {
      return helper == null ? called : helper + "(" + called + ")";
    }

    /**
     * The type the step {@code arg} of a {@code from} gives, as javac inferred it for the function
     * it is: the second type argument of its {@code Accessor}, a wildcard read as its bound.
     */
    private TypeMirror stepGives(final ExpressionTree arg) {
      final var typed = trees.getTypeMirror(TreePath.getPath(unit, arg));
      if (typed instanceof DeclaredType function && function.getTypeArguments().size() == 2) {
        final var gives = function.getTypeArguments().get(1);
        if (gives instanceof WildcardType wildcard) {
          return wildcard.getExtendsBound() != null
            ? wildcard.getExtendsBound()
            : env.getElementUtils().getTypeElement("java.lang.Object").asType();
        }
        return gives;
      }
      return env.getElementUtils().getTypeElement("java.lang.Object").asType();
    }

    /**
     * {@code type} as a generated method declares it: as written where it can, else its erasure.
     */
    private String typeText(final TypeMirror type) {
      final var types = env.getTypeUtils();
      final var declared = type.getKind().isPrimitive() ? types.boxedClass((PrimitiveType) type).asType() : type;
      return (nameable(declared) ? declared : types.erasure(declared)).toString();
    }

    /**
     * The call the step {@code arg} of a {@code from} for {@code written} makes on {@code value},
     * written to be called directly from the generated mapper: an instance method of the value, a
     * static method or a constructor taking it, or a method of a {@code static final} field it can
     * reach. A method of any other receiver, a method of a {@code java.text.Format}, and a method
     * it cannot reach are refused by name.
     */
    private Object chainStep(final ExpressionTree arg, final String value, final String written, final String shown) {
      if (arg instanceof LambdaExpressionTree lambda) {
        final var type = trees.getTypeMirror(TreePath.getPath(unit, lambda));
        if (type == null || erroneous(type)) {
          return Refused.javacReports(arg);
        }
        if (!reachable(type)) {
          return new Refused(lambda, ChainWording.lambdaUnreachable(fieldName, "set(" + written + ").from(...)"));
        }
        final var function = "__fn" + functions.size();
        functions.add(typeText(type));
        functionPlaces.add(stepPlaces.get(lambda));
        functionTexts.add(sourceText(lambda));
        return function + "().apply(" + value + ")";
      }
      if (!(arg instanceof MemberReferenceTree reference)) return Refused.javacReports(arg);
      if (!(trees.getElement(TreePath.getPath(unit, arg)) instanceof ExecutableElement method)) {
        return Refused.javacReports(arg);
      }
      final var qualifier = elementAt(unit, reference.getQualifierExpression());
      final var owner = (TypeElement) method.getEnclosingElement();
      final var shownStep = reference.getQualifierExpression() + "::" + reference.getName();
      final String text;
      if (reference.getMode() == MemberReferenceTree.ReferenceMode.NEW) {
        text =
          "new " + owner.getQualifiedName() + (owner.getTypeParameters().isEmpty() ? "" : "<>") + "(" + value + ")";
      } else if (method.getModifiers().contains(Modifier.STATIC)) {
        text = owner.getQualifiedName() + "." + method.getSimpleName() + "(" + value + ")";
      } else if (qualifier instanceof TypeElement) {
        text = value + "." + method.getSimpleName() + "()";
      } else {
        final var receiver = reference.getQualifierExpression().toString();
        if (
          !(qualifier instanceof VariableElement held) ||
          held.getKind() != ElementKind.FIELD ||
          !held.getModifiers().contains(Modifier.STATIC) ||
          !held.getModifiers().contains(Modifier.FINAL)
        ) {
          return new Refused(
            arg,
            ChainWording.receiverUnreachable(
              fieldName,
              shownStep,
              written,
              receiver,
              "is not a static final field, so the generated mapper cannot call it on the same object"
            )
          );
        }
        final var types = env.getTypeUtils();
        final var format = env.getElementUtils().getTypeElement("java.text.Format");
        if (format != null && types.isSubtype(types.erasure(held.asType()), types.erasure(format.asType()))) {
          return new Refused(
            arg,
            ChainWording.formatReceiver(
              fieldName,
              method.getSimpleName().toString(),
              written,
              types.asElement(held.asType()).getSimpleName().toString()
            )
          );
        }
        final var heldOwner = (TypeElement) held.getEnclosingElement();
        if (!reachable(held, heldOwner)) {
          return new Refused(
            arg,
            ChainWording.receiverUnreachable(
              fieldName,
              shownStep,
              written,
              receiver,
              "the generated mapper in package '" + pkg + "' cannot reach"
            )
          );
        }
        text =
          heldOwner.getQualifiedName() + "." + held.getSimpleName() + "." + method.getSimpleName() + "(" + value + ")";
      }
      if (!reachable(method, owner)) return new Refused(arg, unreachable(method, owner, shown));
      return text;
    }

    /**
     * The refusal of {@code method} of {@code owner}, which a word, shown as {@code shown}, calls,
     * and which the generated mapper in {@code pkg} cannot reach: the method or a class holding it
     * is private, or not public in another package.
     */
    private String unreachable(final ExecutableElement method, final TypeElement owner, final String shown) {
      final var samePackage = env.getElementUtils().getPackageOf(owner).getQualifiedName().contentEquals(pkg);
      final var modifiers = new ArrayList<String>();
      for (final var modifier : method.getModifiers()) {
        if (modifier != Modifier.PRIVATE && modifier != Modifier.PROTECTED) modifiers.add(modifier.toString());
      }
      final String why;
      final String note;
      if (method.getModifiers().contains(Modifier.PRIVATE)) {
        why = "it is private";
        note = samePackage ? "without private" : "public";
      } else if (!method.getModifiers().contains(Modifier.PUBLIC) && !samePackage) {
        why = "it is not public, and the generated mapper is in " + pkg;
        note = "public, or in a class of " + pkg;
      } else {
        var blocking = owner;
        for (Element at = owner; at instanceof TypeElement type; at = at.getEnclosingElement()) {
          if (
            type.getModifiers().contains(Modifier.PRIVATE) ||
            (!type.getModifiers().contains(Modifier.PUBLIC) && !samePackage)
          ) {
            blocking = type;
            break;
          }
        }
        why =
          "it is in " +
          blocking.getSimpleName() +
          ", which is " +
          (blocking.getModifiers().contains(Modifier.PRIVATE) ? "private" : "not public");
        note = "in a class of " + pkg + " the generated mapper can reach";
      }
      if (note.startsWith("public") && !modifiers.contains("public")) modifiers.addFirst("public");
      final var parameters = new ArrayList<String>();
      for (final var parameter : method.getParameters()) {
        parameters.add(ChainWording.simpleNames(parameter.asType().toString()) + " " + parameter.getSimpleName());
      }
      final var declaration =
        String.join(" ", modifiers) +
        (modifiers.isEmpty() ? "" : " ") +
        ChainWording.simpleNames(method.getReturnType().toString()) +
        " " +
        method.getSimpleName() +
        "(" +
        String.join(", ", parameters) +
        ")";
      return ChainWording.methodUnreachable(
        fieldName,
        owner.getSimpleName() + "." + method.getSimpleName(),
        why,
        shown,
        declaration,
        note
      );
    }

    /**
     * The static method of the generated mapper an {@code orElse} for {@code tgtArg} stands for,
     * which gives the value it is handed, or the orElse's value where that is null; or the refusal.
     * A value is written as it is: a literal, an enum constant or a {@code static final} field the
     * generated mapper can reach. A supplier is called directly, and only where the value is null.
     * Where the generated mapper's package cannot name the property's type, the method takes and
     * gives a type variable of its own, which each call infers from the value it is handed, so
     * nothing names the type.
     */
    private Object orElseHelper(final MethodInvocationTree orElse, final ExpressionTree tgtArg) {
      final var tgt = accessor(tgtArg, target);
      if (tgt instanceof Refused refused) return refused;
      final var t = (Accessor) tgt;
      final var written = accessorName(tgtArg);
      final var arg = orElse.getArguments().getFirst();
      if (arg instanceof LambdaExpressionTree lambda) {
        return new Refused(
          lambda,
          ChainWording.lambdaGiven(fieldName, "orElse", written, "orElse(…), a method taking nothing")
        );
      }
      final var supplier =
        elementAt(unit, orElse.getMethodSelect()) instanceof ExecutableElement chosen &&
        chosen.getParameters().size() == 1 &&
        chosen.getParameters().getFirst().asType().getKind() != TypeKind.TYPEVAR;
      final String fallback;
      if (supplier && arg instanceof MemberReferenceTree) {
        final var call = chainSupplier(arg, written);
        if (call instanceof Refused refused) return refused;
        fallback = (String) call;
      } else if (supplier) {
        // A supplier given by a field or a call may be a lambda, which the runtime path refuses.
        return new Refused(arg, ChainWording.supplierUnwritten(fieldName, arg.toString(), written));
      } else {
        final var value = valueText(arg, "orElse", tgtArg);
        if (value instanceof Refused refused) return refused;
        fallback = (String) value;
      }
      final var method = "__orElse_" + t.property();
      if (!accessible(t.type())) {
        chainMethods.add(
          "  @SuppressWarnings(\"unchecked\")\n" +
            "  private static <V> V " +
            method +
            "(final V value) {\n" +
            "    return value != null ? value : (V) (Object) " +
            fallback +
            ";\n" +
            "  }\n"
        );
        return method;
      }
      final var type = typeText(t.type());
      chainMethods.add(
        "  private static " +
          type +
          " " +
          method +
          "(final " +
          type +
          " value) {\n" +
          "    return value != null ? value : " +
          fallback +
          ";\n" +
          "  }\n"
      );
      return method;
    }

    /**
     * The call an {@code orElse} supplier {@code arg} for {@code written} stands for, made
     * directly: a static method or a constructor taking nothing, or a method of a {@code static
     * final} field the generated mapper can reach.
     */
    private Object chainSupplier(final ExpressionTree arg, final String written) {
      if (!(arg instanceof MemberReferenceTree reference)) return Refused.javacReports(arg);
      if (!(trees.getElement(TreePath.getPath(unit, arg)) instanceof ExecutableElement method)) {
        return Refused.javacReports(arg);
      }
      final var qualifier = elementAt(unit, reference.getQualifierExpression());
      final var owner = (TypeElement) method.getEnclosingElement();
      final String text;
      if (reference.getMode() == MemberReferenceTree.ReferenceMode.NEW) {
        text = "new " + owner.getQualifiedName() + (owner.getTypeParameters().isEmpty() ? "" : "<>") + "()";
      } else if (method.getModifiers().contains(Modifier.STATIC)) {
        text = owner.getQualifiedName() + "." + method.getSimpleName() + "()";
      } else if (
        qualifier instanceof VariableElement held &&
        held.getKind() == ElementKind.FIELD &&
        held.getModifiers().contains(Modifier.STATIC) &&
        held.getModifiers().contains(Modifier.FINAL) &&
        reachable(held, (TypeElement) held.getEnclosingElement())
      ) {
        text =
          ((TypeElement) held.getEnclosingElement()).getQualifiedName() +
          "." +
          held.getSimpleName() +
          "." +
          method.getSimpleName() +
          "()";
      } else {
        return new Refused(
          arg,
          ChainWording.receiverUnreachable(
            fieldName,
            reference.getQualifierExpression() + "::" + reference.getName(),
            written,
            reference.getQualifierExpression().toString(),
            "is not a static final field the generated mapper can reach"
          )
        );
      }
      if (!reachable(method, owner)) return new Refused(arg, unreachable(method, owner, ".orElse(" + arg + ")"));
      return text;
    }

    /**
     * The Java source of a value {@code word} gives the property {@code tgtArg} names, as the
     * generated mapper writes it: a literal, an enum constant, or a {@code static final} field it
     * can reach, each the same value the runtime path holds, or else the value read from the
     * mapper, which was made once, where the mapper is declared, so both paths use the one object;
     * or the refusal of an {@code orElse(null)}, and of a value the generated mapper cannot read
     * because the field holding the mapper is private.
     */
    private Object valueText(final ExpressionTree arg, final String word, final ExpressionTree tgtArg) {
      final var written = accessorName(tgtArg);
      if (isNull(arg)) return new Refused(arg, ChainWording.orElseNull(fieldName, written));
      if (arg instanceof LiteralTree literal) return literal.toString();
      if (
        arg instanceof UnaryTree unary &&
        unary.getKind() == Tree.Kind.UNARY_MINUS &&
        unary.getExpression() instanceof LiteralTree
      ) {
        return "(" + unary + ")";
      }
      if (
        arg instanceof TypeCastTree cast &&
        cast.getType() instanceof PrimitiveTypeTree &&
        cast.getExpression() instanceof LiteralTree
      ) {
        return "(" + cast + ")";
      }
      if (
        (arg instanceof IdentifierTree || arg instanceof MemberSelectTree) &&
        elementAt(unit, arg) instanceof VariableElement held
      ) {
        if (held.getKind() == ElementKind.ENUM_CONSTANT) {
          return ((TypeElement) held.getEnclosingElement()).getQualifiedName() + "." + held.getSimpleName();
        }
        if (
          held.getKind() == ElementKind.FIELD &&
          held.getModifiers().contains(Modifier.STATIC) &&
          held.getModifiers().contains(Modifier.FINAL) &&
          reachable(held, (TypeElement) held.getEnclosingElement())
        ) {
          return ((TypeElement) held.getEnclosingElement()).getQualifiedName() + "." + held.getSimpleName();
        }
      }
      return given(arg, word, tgtArg);
    }

    /**
     * The value {@code word} holds for the property {@code tgtArg} names, read from the mapper the
     * chain's field holds the first time the generated mapper needs it; or the refusal where that
     * field is private, which the generated mapper cannot read.
     */
    private Object given(final ExpressionTree arg, final String word, final ExpressionTree tgtArg) {
      final var tgt = accessor(tgtArg, target);
      if (tgt instanceof Refused refused) return refused;
      final var t = (Accessor) tgt;
      if (chainField == null || chainField.getModifiers().contains(Modifier.PRIVATE)) {
        return new Refused(
          arg,
          ChainWording.valueUnreadable(
            fieldName,
            word,
            arg.toString(),
            accessorName(tgtArg),
            chainField == null ? "" : chainField.getSimpleName().toString()
          )
        );
      }
      final var carrier = ((TypeElement) chainField.getEnclosingElement()).getQualifiedName();
      final var type = env
        .getTypeUtils()
        .erasure(
          t.type().getKind().isPrimitive() ? env.getTypeUtils().boxedClass((PrimitiveType) t.type()).asType() : t.type()
        );
      final var held = type.toString();
      givens.add(
        "    static final " +
          held +
          " __" +
          t.property() +
          " = (" +
          held +
          ") io.github.eschizoid.telescope.MapChain.given(" +
          carrier +
          "." +
          chainField.getSimpleName() +
          ", " +
          ServiceThreading.quoted(methodName(tgtArg)) +
          ");"
      );
      return "__Given.__" + t.property();
    }

    /**
     * The static methods of a chain's generated mapper and, last, the class holding the values its
     * words hold, which the JVM initialises the first time the mapper reads one.
     */
    private List<String> withGivens() {
      final var all = new ArrayList<>(chainMethods);
      all.add(
        "  /** The values the words of the chain hold, read from its field once a conversion needs one. */\n" +
          "  private static final class __Given {\n" +
          String.join("\n", givens) +
          "\n  }\n"
      );
      return List.copyOf(all);
    }

    /** The field holding the chain whose words are read, or null for rows of a factory call. */
    private VariableElement chainField;

    /**
     * The fields of the holder class the generated mapper of a chain reads the values its words
     * hold from, one per target property, read from the mapper on first use.
     */
    private final List<String> givens = new ArrayList<>();

    /**
     * What {@code to(null)} writes into a property of type {@code type}: an empty optional for an
     * optional, as a null is everywhere, and null for anything else.
     */
    private String emptyOptional(final TypeMirror type) {
      final var raw = env.getTypeUtils().erasure(type).toString();
      return switch (raw) {
        case "java.util.Optional" -> "java.util.Optional.empty()";
        case "java.util.OptionalInt" -> "java.util.OptionalInt.empty()";
        case "java.util.OptionalLong" -> "java.util.OptionalLong.empty()";
        case "java.util.OptionalDouble" -> "java.util.OptionalDouble.empty()";
        default -> "null";
      };
    }

    /** Whether {@code arg} is the literal {@code null}, cast or in parentheses or not. */
    private static boolean isNull(final ExpressionTree arg) {
      var bare = arg;
      while (bare instanceof TypeCastTree || bare instanceof ParenthesizedTree) {
        bare = bare instanceof TypeCastTree cast ? cast.getExpression() : ((ParenthesizedTree) bare).getExpression();
      }
      return bare instanceof LiteralTree literal && literal.getKind() == Tree.Kind.NULL_LITERAL;
    }

    /**
     * A chain's {@code to(value)}, filling the target property {@code tgtArg} names with the value
     * as the generated mapper writes it.
     */
    Refused chainTo(final MethodInvocationTree word, final ExpressionTree tgtArg) {
      order++;
      final var tgt = accessor(tgtArg, target);
      if (tgt instanceof Refused refused) return refused;
      final var t = (Accessor) tgt;
      // to(null) leaves the property empty on purpose: null, or a primitive's default.
      final var given = word.getArguments().getFirst();
      final var into = writtenPrimitive(t);
      final Object value = isNull(given)
        ? into != null
          ? primitiveDefault(into.getKind())
          : emptyOptional(shown(t))
        : valueText(given, "to", tgtArg);
      if (value instanceof Refused refused) return refused;
      if (!writes(word, t.property()) || computes.containsKey(t.property())) {
        return new Refused(word, PairingMessages.duplicateTargetRow(simple(source), simple(target), t.property()));
      }
      computedFrom.put(t.property(), (String) value);
      lastFilled = t.property();
      rowKinds.add("To");
      rowAccessors.add(">" + methodName(tgtArg));
      chain.add(
        new PairWalk.KeyedRow<>(source.asType(), target.asType(), PairWalk.RowKind.KEEP, null, methodName(tgtArg))
      );
      return null;
    }

    /**
     * A chain's {@code from(step, MAPPER)}: the target property {@code tgtArg} names is what the
     * bridge of the field {@code MAPPER} names makes of the source property {@code stepArg} reads.
     * A chain of this compilation whose pair is exactly the two properties' types is converted
     * through as that pair's own bridge, by its name; any other field's bridge as a {@code via}.
     */
    private Refused chainThrough(
      final MethodInvocationTree word,
      final ExpressionTree tgtArg,
      final ExpressionTree stepArg,
      final ExpressionTree mapperArg,
      final MethodInvocationTree orElse
    ) {
      final var helper = orElse == null ? null : orElseHelper(orElse, tgtArg);
      if (helper instanceof Refused refused) return refused;
      if (helper != null) throughDefaults.put(propertyNamed(unit, tgtArg, target), (String) helper);
      final var mark = orElse == null ? "" : "?";
      final var src = accessor(stepArg, source);
      if (src instanceof Refused refused) return refused;
      final var s = (Accessor) src;
      final var tgt = accessor(tgtArg, target);
      if (tgt instanceof Refused refused) return refused;
      final var t = (Accessor) tgt;
      final var mapper = elementAt(unit, mapperArg);
      if (
        !(mapperArg instanceof IdentifierTree || mapperArg instanceof MemberSelectTree) ||
        !(mapper instanceof VariableElement mapperField) ||
        mapperField.getKind() != ElementKind.FIELD ||
        !mapperField.getModifiers().contains(Modifier.STATIC) ||
        !(mapperField.asType() instanceof DeclaredType mapperType) ||
        mapperType.getTypeArguments().size() != 2 ||
        !(mapperType.getTypeArguments().get(0) instanceof DeclaredType mapperSource) ||
        !(mapperType.getTypeArguments().get(1) instanceof DeclaredType mapperTarget)
      ) {
        return new Refused(
          mapperArg,
          RefusalLayout.of(fieldName + " cannot call the mapper from(step, ...) names: it takes a static final field")
            .write(
              ".from(" + ChainWording.UNKNOWN + ", " + ChainWording.UNKNOWN + ")",
              "a step, then a static final field holding a mapper of its pair"
            )
            .text()
        );
      }
      final var later = declaredLater(
        word,
        mapperField,
        "set(" + simple(target) + "::" + t.method() + ").from(" + simple(source) + "::" + s.method() + ", ...)"
      );
      if (later != null) return later;
      // A mapper named after a step giving several converts each element, as an each of the
      // source property's name does, refused where an each would be.
      final var props = new MirrorProps(env.getTypeUtils(), env.getElementUtils());
      final var elements = new ChainRules<>(props).convertsElements(s.type(), mapperSource);
      if (elements) {
        final var refused = eachRefused(word, s, t, mapperField, mapperSource, mapperTarget, props);
        if (refused != null) return refused;
      } else {
        final var misfit = new ChainRules<>(props).wholeRefusal(
          fieldName,
          source.asType(),
          target.asType(),
          s.property(),
          t.property(),
          mapperSource,
          mapperTarget,
          ChainWording.UNKNOWN
        );
        if (misfit != null) return new Refused(word, misfit);
      }
      // A source property another word converts through another mapper is converted again here.
      final var again =
        written.containsKey(s.property()) && !Objects.equals(conversions.get(s.property()), mapperField);
      if (again && elements) {
        return throughAgainElements(
          word,
          s,
          t,
          mapperField,
          helper == null ? null : (String) helper,
          "From",
          s.method() + ">" + t.method() + mark
        );
      }
      final var refusal = again ? null : write(word, s.property(), t.property(), mapperField);
      if (refusal != null) return refusal;
      if (
        namesNestedChain(mapperField, mapperSource, mapperTarget) || namesApart(mapperField, mapperSource, mapperTarget)
      ) {
        rowKinds.add("From");
        rowAccessors.add(s.method() + ">" + t.method() + mark);
        chain.add(
          new PairWalk.KeyedRow<>(source.asType(), target.asType(), PairWalk.RowKind.CONVERTING, s.method(), t.method())
        );
        return null;
      }
      final var via = generatedOf(mapperField, mapperSource, mapperTarget);
      final var types = env.getTypeUtils();
      // A pair of enums is converted through the class the field names, whose switch says what
      // each constant becomes; converted as a pair below the chain, it would map by name. So is an
      // interface source, read through the methods the field's words name, which a pair below the
      // chain has no words for.
      final var ownPair =
        mapperSource.asElement().getKind() != ElementKind.ENUM &&
        mapperSource.asElement().getKind() != ElementKind.INTERFACE &&
        env.getElementUtils().getTypeElement(via) == null &&
        trees.getTree(mapperField) instanceof VariableTree declared &&
        chainOf(declared.getInitializer()) != null &&
        (elements
          ? new ChainRules<>(props).elementsArePair(
              source.asType(),
              target.asType(),
              s.property(),
              t.property(),
              mapperSource,
              mapperTarget
            )
          : types.isSameType(types.erasure(s.type()), types.erasure(mapperSource)) &&
            types.isSameType(types.erasure(t.type()), types.erasure(mapperTarget)) &&
            // Values given type arguments are converted through the mapper's own class.
            !(s.type() instanceof DeclaredType given && !given.getTypeArguments().isEmpty()) &&
            !(t.type() instanceof DeclaredType held && !held.getTypeArguments().isEmpty()));
      if (again) {
        return throughAgain(word, s, t, via, mapperField, helper == null ? null : (String) helper, mark);
      }
      if (ownPair) ownLanes.putIfAbsent(s.property(), chainKey(mapperField));
      if (!ownPair) {
        viaMappers.putIfAbsent(s.property(), via);
        if (env.getElementUtils().getTypeElement(via) == null) awaits.add(via);
      }
      rowKinds.add("From");
      rowAccessors.add(s.method() + ">" + t.method() + mark);
      chain.add(
        new PairWalk.KeyedRow<>(source.asType(), target.asType(), PairWalk.RowKind.CONVERTING, s.method(), t.method())
      );
      return null;
    }

    /**
     * The refusal of a {@code from(step, MAPPER)} converting each element of the source container
     * {@code s} into the target container {@code t}, as an {@code each} of the source property's
     * name is refused: where the mapper converts no element of either, and where what an element is
     * made from sends the back-reference the container points each element at; or null.
     */
    private Refused eachRefused(
      final MethodInvocationTree word,
      final Accessor s,
      final Accessor t,
      final VariableElement mapperField,
      final DeclaredType mapperSource,
      final DeclaredType mapperTarget,
      final MirrorProps props
    ) {
      final var misfit = new ChainRules<>(props).eachRefusal(
        fieldName,
        "from",
        source.asType(),
        target.asType(),
        s.property(),
        t.property(),
        mapperSource,
        mapperTarget
      );
      if (misfit != null) return new Refused(word, misfit);
      final var mapperLabel = mapperField.getEnclosingElement().getSimpleName() + "." + mapperField.getSimpleName();
      eachNamed.add(
        ((TypeElement) mapperField.getEnclosingElement()).getQualifiedName() + "#" + mapperField.getSimpleName()
      );
      final var sentBack = new ChainRules<>(props)
        .withEntities(new MirrorLinks(env.getElementUtils(), env.getTypeUtils(), props).entities())
        .backReferenceSent(
          fieldName,
          "set(" +
            simple(target) +
            "::" +
            t.method() +
            ").from(" +
            simple(source) +
            "::" +
            s.method() +
            ", " +
            mapperLabel +
            ")",
          target.asType(),
          t.property(),
          mapperSource,
          mapperTarget,
          mapperLabel
        );
      return sentBack == null ? null : new Refused(word, sentBack);
    }

    /**
     * A {@code from(step, MAPPER)} converting each element of a source container another word
     * already converts through another mapper: a static method of the generated mapper reads the
     * container once and converts it through {@code ChainValues.elements}, each element through the
     * mapper {@code mapperField} holds, as the runtime path converts it, and the value fills the
     * target property as a computed one, through the word's orElse where it has one.
     */
    private Refused throughAgainElements(
      final MethodInvocationTree word,
      final Accessor s,
      final Accessor t,
      final VariableElement mapperField,
      final String helper,
      final String kind,
      final String accessors
    ) {
      if (!writes(word, t.property()) || computes.containsKey(t.property())) {
        return new Refused(word, PairingMessages.duplicateTargetRow(simple(source), simple(target), t.property()));
      }
      throughDefaults.remove(t.property());
      final var method = "__through_" + t.property();
      final var owner = ((TypeElement) mapperField.getEnclosingElement()).getQualifiedName();
      chainMethods.add(
        "  private static " +
          typeText(t.type()) +
          " " +
          method +
          "(final " +
          typeText(source.asType()) +
          " " +
          SOURCE +
          ") {\n" +
          "    final " +
          typeText(s.type()) +
          " __v = " +
          SOURCE +
          "." +
          s.method() +
          "();\n" +
          "    try {\n" +
          "      return (" +
          typeText(t.type()) +
          ") io.github.eschizoid.telescope.ChainValues.elements(" +
          typeExpression(s.type()) +
          ", " +
          typeExpression(t.type()) +
          ", \"" +
          s.property() +
          "\", \"" +
          t.property() +
          "\", " +
          owner +
          "." +
          mapperField.getSimpleName() +
          ").apply(__v);\n" +
          "    } catch (final io.github.eschizoid.telescope.conversion.RefusedValueException __refusedValue) {\n" +
          "      throw io.github.eschizoid.telescope.conversion.ContainerCopy.under(__refusedValue, \"" +
          s.property() +
          "\");\n" +
          "    } catch (final java.lang.IllegalArgumentException __needed) {\n" +
          "      throw io.github.eschizoid.telescope.conversion.ContainerCopy.under(__needed, \"" +
          s.property() +
          "\");\n" +
          "    }\n" +
          "  }\n"
      );
      computedFrom.put(t.property(), defaultedOr(method + "(" + SOURCE + ")", helper));
      lastFilled = t.property();
      rowKinds.add(kind);
      rowAccessors.add(accessors);
      chain.add(
        new PairWalk.KeyedRow<>(source.asType(), target.asType(), PairWalk.RowKind.CONVERTING, s.method(), t.method())
      );
      return null;
    }

    /**
     * A {@code from(step, MAPPER)} reading a source property another word already converts through
     * another mapper: a static method of the generated mapper reads the property once and hands it
     * to {@code via}, the class generated for the mapper's field, giving null for null, and the
     * value fills the target property as a computed one, through the word's orElse where it has
     * one.
     */
    private Refused throughAgain(
      final MethodInvocationTree word,
      final Accessor s,
      final Accessor t,
      final String via,
      final VariableElement mapperField,
      final String helper,
      final String mark
    ) {
      if (!writes(word, t.property()) || computes.containsKey(t.property())) {
        return new Refused(word, PairingMessages.duplicateTargetRow(simple(source), simple(target), t.property()));
      }
      throughDefaults.remove(t.property());
      final var method = "__through_" + t.property();
      chainMethods.add(
        "  private static " +
          typeText(t.type()) +
          " " +
          method +
          "(final " +
          typeText(source.asType()) +
          " " +
          SOURCE +
          ") {\n" +
          "    final " +
          typeText(s.type()) +
          " __v = " +
          SOURCE +
          "." +
          s.method() +
          "();\n" +
          "    return __v == null ? null : " +
          via +
          ".forward(__v);\n" +
          "  }\n"
      );
      if (env.getElementUtils().getTypeElement(via) == null && trees.getTree(mapperField) != null) awaits.add(via);
      computedFrom.put(t.property(), defaultedOr(method + "(" + SOURCE + ")", helper));
      lastFilled = t.property();
      rowKinds.add("From");
      rowAccessors.add(s.method() + ">" + t.method() + mark);
      chain.add(
        new PairWalk.KeyedRow<>(source.asType(), target.asType(), PairWalk.RowKind.CONVERTING, s.method(), t.method())
      );
      return null;
    }

    /**
     * A chain's {@code using(...)}, filling the target property {@code tgtArg} names with what a
     * method of a bean makes of the source, or gives.
     */
    Refused chainUsing(
      final MethodInvocationTree word,
      final ExpressionTree tgtArg,
      final MethodInvocationTree orElse
    ) {
      order++;
      final var function = word.getArguments().getFirst();
      if (function instanceof LambdaExpressionTree lambda) return lambdaGiven("using", tgtArg, lambda);
      final var helper = orElse == null ? null : orElseHelper(orElse, tgtArg);
      if (helper instanceof Refused refused) return refused;
      final var typed = trees.getTypeMirror(TreePath.getPath(unit, function));
      if (!(typed instanceof DeclaredType functional) || functional.getTypeArguments().isEmpty()) {
        return Refused.javacReports(function);
      }
      final var supplier = functional.getTypeArguments().size() == 2;
      final var called = servedFunction(function, function, functional.getTypeArguments(), SOURCE, supplier ? 0 : 1);
      if (called instanceof Refused refused) return refused;
      final var s = (Served) called;
      defaulted = (String) helper;
      final var refused = servedFill(
        word,
        tgtArg,
        function,
        s,
        supplier,
        "set(" + accessorName(tgtArg) + ").using(" + s.name() + ")"
      );
      defaulted = null;
      if (refused != null) return refused;
      recordChainWord("Using", ">" + methodName(tgtArg) + (orElse == null ? "" : "?"));
      chain.add(
        new PairWalk.KeyedRow<>(source.asType(), target.asType(), PairWalk.RowKind.KEEP, null, methodName(tgtArg))
      );
      return null;
    }

    /**
     * A chain's {@code each(target, MAPPER)}: the elements of the target collection are what the
     * generated bridge of the field {@code MAPPER} names makes of the elements of the source
     * collection of the same name.
     */
    Refused chainEach(final MethodInvocationTree word, final MirrorProps props) {
      order++;
      final var tgtArg = word.getArguments().get(0);
      final var mapperArg = word.getArguments().get(1);
      final var tgt = accessor(tgtArg, target);
      if (tgt instanceof Refused refused) return refused;
      final var t = (Accessor) tgt;
      final var mapper = elementAt(unit, mapperArg);
      if (
        !(mapperArg instanceof IdentifierTree || mapperArg instanceof MemberSelectTree) ||
        !(mapper instanceof VariableElement mapperField) ||
        mapperField.getKind() != ElementKind.FIELD ||
        !mapperField.getModifiers().contains(Modifier.STATIC) ||
        !(mapperField.asType() instanceof DeclaredType mapperType) ||
        mapperType.getTypeArguments().size() != 2 ||
        !(mapperType.getTypeArguments().get(0) instanceof DeclaredType mapperSource) ||
        !(mapperType.getTypeArguments().get(1) instanceof DeclaredType mapperTarget)
      ) {
        return new Refused(
          mapperArg,
          RefusalLayout.of(fieldName + " cannot call the mapper each names: it takes a static final field")
            .write(
              ".each(" + ChainWording.UNKNOWN + ", " + ChainWording.UNKNOWN + ")",
              "a static final field holding a mapper of its pair"
            )
            .text()
        );
      }
      final var later = declaredLater(word, mapperField, "each(" + simple(target) + "::" + t.method() + ", ...)");
      if (later != null) return later;
      final var misfit = new ChainRules<>(props).eachRefusal(
        fieldName,
        source.asType(),
        target.asType(),
        t.property(),
        mapperSource,
        mapperTarget
      );
      if (misfit != null) return new Refused(word, misfit);
      final var mapperLabel = mapperField.getEnclosingElement().getSimpleName() + "." + mapperField.getSimpleName();
      eachNamed.add(
        ((TypeElement) mapperField.getEnclosingElement()).getQualifiedName() + "#" + mapperField.getSimpleName()
      );
      final var sentBack = new ChainRules<>(props)
        .withEntities(new MirrorLinks(env.getElementUtils(), env.getTypeUtils(), props).entities())
        .backReferenceSent(
          fieldName,
          "each(" + simple(target) + "::" + t.method() + ", " + mapperLabel + ")",
          target.asType(),
          t.property(),
          mapperSource,
          mapperTarget,
          mapperLabel
        );
      if (sentBack != null) return new Refused(word, sentBack);
      // A source collection a word before converts through another mapper is converted again here.
      if (written.containsKey(t.property()) && !Objects.equals(conversions.get(t.property()), mapperField)) {
        for (final var property : props.properties(source.asType())) {
          if (!property.name().equals(t.property())) continue;
          final var method = ChainWording.accessor(
            property.name(),
            source.getKind() == ElementKind.RECORD,
            property.declared().getKind() == TypeKind.BOOLEAN
          );
          final var s = new Accessor(property.name(), property.declared(), false, method, word);
          return throughAgainElements(word, s, t, mapperField, null, "Each", t.property() + ">" + t.method());
        }
      }
      final var refusal = write(word, t.property(), t.property(), mapperField);
      if (refusal != null) return refusal;
      if (
        namesNestedChain(mapperField, mapperSource, mapperTarget) || namesApart(mapperField, mapperSource, mapperTarget)
      ) {
        rowKinds.add("Each");
        rowAccessors.add(t.property() + ">" + t.method());
        chain.add(
          new PairWalk.KeyedRow<>(
            source.asType(),
            target.asType(),
            PairWalk.RowKind.CONVERTING,
            t.property(),
            t.method()
          )
        );
        return null;
      }
      final var via = generatedOf(mapperField, mapperSource, mapperTarget);
      // A chain of this compilation declaring the pair of the two collections' elements is that
      // pair's own bridge, which the elements convert through as a nested pair, by its name. That
      // needs no member of the bridge, so it holds when both bridges are written in one round, the
      // final one included, as for two chains over classes Lombok fills in. Elements of an enum or
      // an interface convert through the field's class instead, which says what each becomes.
      final var ownPair =
        mapperSource.asElement().getKind() != ElementKind.ENUM &&
        mapperSource.asElement().getKind() != ElementKind.INTERFACE &&
        env.getElementUtils().getTypeElement(via) == null &&
        trees.getTree(mapperField) instanceof VariableTree declared &&
        chainOf(declared.getInitializer()) != null &&
        new ChainRules<>(props).elementsArePair(
          source.asType(),
          target.asType(),
          t.property(),
          mapperSource,
          mapperTarget
        );
      if (ownPair) ownLanes.putIfAbsent(t.property(), chainKey(mapperField));
      if (!ownPair) viaMappers.putIfAbsent(t.property(), via);
      if (!ownPair && env.getElementUtils().getTypeElement(via) == null) awaits.add(via);
      rowKinds.add("Each");
      rowAccessors.add(t.property() + ">" + t.method());
      chain.add(
        new PairWalk.KeyedRow<>(source.asType(), target.asType(), PairWalk.RowKind.CONVERTING, t.property(), t.method())
      );
      return null;
    }

    /**
     * The refusal of a lambda given to {@code word}, showing the method references its body amounts
     * to where it is a chain of calls on its parameters.
     */
    private Refused lambdaGiven(final String word, final ExpressionTree tgtArg, final LambdaExpressionTree lambda) {
      final var written = accessorName(tgtArg);
      final var steps = new ArrayList<String>();
      ExpressionTree at = lambda.getBody() instanceof ExpressionTree body ? body : null;
      while (at instanceof MethodInvocationTree call && call.getMethodSelect() instanceof MemberSelectTree select) {
        // A call taking an argument has no method reference of its own to stand for it.
        if (!call.getArguments().isEmpty()) {
          steps.clear();
          break;
        }
        if (elementAt(unit, call.getMethodSelect()) instanceof ExecutableElement method) {
          steps.addFirst(method.getEnclosingElement().getSimpleName() + "::" + method.getSimpleName());
        } else steps.clear();
        at = select.getExpression();
      }
      final var fromParameter = at instanceof IdentifierTree && !steps.isEmpty();
      final var shown = word.equals("using")
        ? fromParameter && steps.size() == 1
          ? steps.getFirst()
          : "Bean::method"
        : fromParameter
          ? String.join(", ", steps)
          : simple(source) + "::…, …";
      return new Refused(
        lambda,
        ChainWording.lambdaGiven(fieldName, word, written, "set(" + written + ")." + word + "(" + shown + ")")
      );
    }

    /**
     * Records the word just read as the generated provider names a chain's words, in place of the
     * row it was read as: the runtime finds the bridge by the words' kinds and accessors, which it
     * reads without deciding what each word stands for.
     */
    private void recordChainWord(final String kind, final String accessors) {
      rowKinds.set(rowKinds.size() - 1, kind);
      rowAccessors.set(rowAccessors.size() - 1, accessors);
    }

    /** The name of the method {@code arg}, a method reference, names. */
    private String methodName(final ExpressionTree arg) {
      return arg instanceof MemberReferenceTree reference ? reference.getName().toString() : "";
    }

    /**
     * {@code filled}, a word's value of a wrapper class, as it is written into the primitive {@code
     * t}: in a chain, refused where it is null, named by {@code field}, as the runtime path refuses
     * it; for other rows, the primitive's default where it is null.
     */
    private String intoPrimitive(final String filled, final Accessor t, final String field, final TypeMirror into) {
      if (chainField == null) {
        return "java.util.Objects.requireNonNullElse(" + filled + ", " + primitiveDefault(into.getKind()) + ")";
      }
      return (
        "io.github.eschizoid.telescope.ChainValues.present(" +
        filled +
        ", " +
        javaLiteral(simple(target) + "." + t.property()) +
        ", " +
        javaLiteral(into.toString()) +
        ", " +
        javaLiteral(field) +
        ")"
      );
    }

    /**
     * The primitive the target property {@code t} is written as, or null where it is written as a
     * reference: for rows of the older forms, the property's own type; in a chain, the parameter of
     * the setter, constructor or builder member the target is built through, whatever its getter
     * gives, as the runtime path decides it.
     */
    private TypeMirror writtenPrimitive(final Accessor t) {
      if (chainField == null || writers == null || target.getKind() == ElementKind.RECORD) {
        return t.primitive() ? shown(t) : null;
      }
      final var parameter = writers.apply(target, t.property());
      if (parameter == null) return t.primitive() ? shown(t) : null;
      return parameter.getKind().isPrimitive() ? parameter : null;
    }

    /**
     * Where a word whose first step is {@code first} reads its value, as a refusal names it: the
     * source property that step reads, or else the target property {@code t}, as the runtime path
     * names it.
     */
    private String readField(final ExpressionTree first, final Accessor t) {
      if (!(first instanceof MemberReferenceTree)) return t.property();
      final var method = methodName(first);
      final var field = source.getKind() == ElementKind.RECORD ? method : PropertyNames.property(method);
      for (final var property : new MirrorProps(env.getTypeUtils(), env.getElementUtils()).properties(
        source.asType()
      )) {
        if (property.name().equals(field)) return field;
      }
      return t.property();
    }

    Parsed parsed() {
      return new Parsed(
        source,
        target,
        strict,
        drops,
        renames,
        fanouts,
        transforms,
        transformMethods,
        forwardOnly,
        viaMappers,
        computes,
        placed(computedFrom),
        rowKinds,
        rowAccessors,
        classes,
        awaits,
        beanStrategies,
        defaultStrategy,
        sourcePaths,
        targetPaths,
        pathsToPaths,
        gatedTargets,
        gatedPaths,
        backReferences,
        backReferenceTypes,
        List.copyOf(services),
        chain == null ? null : List.copyOf(chain),
        constants,
        nestedThrough,
        apartMapper,
        Map.copyOf(apartCalls),
        withFunctions(givens.isEmpty() ? List.copyOf(chainMethods) : withGivens()),
        Map.copyOf(throughDefaults),
        Map.copyOf(ownLanes),
        List.copyOf(fromReferences),
        List.copyOf(eachNamed),
        chain == null
          ? null
          : new MapAll(
              readsAll,
              List.copyOf(readPaths),
              List.copyOf(wholeFrom),
              List.copyOf(excepted),
              List.copyOf(readNotes),
              List.copyOf(readBlind)
            )
      );
    }

    /** The factory these rows were given to, as a refusal names it. */
    private String factory() {
      return strict ? "Telescope.mapper" : "Telescope.mapperForward";
    }

    /** The property each {@code backReference} row names, by its element class. */
    private final Map<String, String> backReferences = new LinkedHashMap<>();

    /** The class each {@code backReference} row's getter returns, by its element class. */
    private final Map<String, String> backReferenceTypes = new LinkedHashMap<>();

    /**
     * A {@code backReference(Element::getOwner)} row: the element class it is keyed to and the
     * property it names. Whether a collection of the pair takes it is decided once the bridge plans
     * its collections.
     */
    private Refused backReference(final MethodInvocationTree row) {
      final var arg = row.getArguments().getFirst();
      if (!(arg instanceof MemberReferenceTree reference)) {
        return new Refused(
          arg,
          "a @Bridge mapper compiles a backReference row whose argument is a getter written as a method" +
            " reference, such as OrderLine::getOrder"
        );
      }
      final var qualifier = trees.getTypeMirror(TreePath.getPath(unit, reference.getQualifierExpression()));
      if (
        !(elementAt(unit, arg) instanceof ExecutableElement getter) ||
        !getter.getParameters().isEmpty() ||
        !(qualifier instanceof DeclaredType declared)
      ) {
        return new Refused(arg, "the processor cannot resolve this accessor");
      }
      final var element = (TypeElement) declared.asElement();
      final var returned = env.getTypeUtils().erasure(getter.getReturnType());
      final var key = element.getQualifiedName().toString();
      if (backReferences.put(key, property(getter.getSimpleName().toString(), element)) != null) {
        return new Refused(row, PairingMessages.duplicateBackReferenceRow(simple(element)));
      }
      backReferenceTypes.put(
        key,
        returned instanceof DeclaredType type ? ((TypeElement) type.asElement()).getQualifiedName().toString() : ""
      );
      rowKinds.add("BackReference");
      return null;
    }

    /** Reads one row, or answers why it cannot be compiled. */
    Refused read(final ExpressionTree arg) {
      order++;
      if (!(arg instanceof MethodInvocationTree row)) {
        return new Refused(
          arg,
          "a @Bridge mapper compiles only rows written in place as a Mapping factory call; a row held in" +
            " a variable or built by a helper method or a loop has no rows the processor can read"
        );
      }
      final var rowElement = elementAt(unit, row.getMethodSelect());
      if (ROW_FACTORIES.contains(selectedName(row))) {
        // A row javac cannot type, an argument it cannot infer included, is javac's own error.
        final var typed = trees.getTypeMirror(TreePath.getPath(unit, row));
        if (rowElement == null || typed == null || typed.getKind() == TypeKind.ERROR) return Refused.javacReports(row);
      }
      if (
        rowElement instanceof ExecutableElement hintExec &&
        hintExec.getEnclosingElement() instanceof TypeElement hintOwner &&
        hintOwner.getQualifiedName().contentEquals(MAPPING_FQN)
      ) {
        if (HINTS.contains(hintExec.getSimpleName().toString())) return hint(row, hintExec.getSimpleName().toString());
        if (hintExec.getSimpleName().contentEquals("backReference")) return backReference(row);
      }
      if (
        !(rowElement instanceof ExecutableElement rowExec) ||
        !(rowExec.getEnclosingElement() instanceof TypeElement rowOwner) ||
        !rowOwner.getQualifiedName().contentEquals(MAPPING_FQN)
      ) {
        return new Refused(
          row,
          row.getMethodSelect() +
            "(...) is not a row a @Bridge mapper compiles; the generated bridge takes the Mapping rows" +
            " to, toOneWay, toOrElse, toOrElseGet, toFormatted, toFormattedOneWay, toFormattedNumber," +
            " toFormattedNumberOneWay, via, drop, constant, compute, when and backReference, and the hints" +
            " writeBean and writeBeans"
        );
      }
      final var rowArgs = row.getArguments();
      final var kind = rowExec.getSimpleName().toString();
      for (var i = 0; i < rowArgs.size(); i++) {
        if (!(rowArgs.get(i) instanceof LambdaExpressionTree lambda)) continue;
        final var mistake = mistakes.lambdaAccessor(kind, i, lambda, source, target);
        if (mistake != null) return new Refused(mistake.at(), mistake.message());
      }
      final var computeForm = kind.equals("compute") ? ComputeForms.computeForm(rowExec) : null;
      if (ComputeForms.FROM_SOURCE_FQN.equals(computeForm) && rowArgs.get(1) instanceof LambdaExpressionTree lambda) {
        return new Refused(
          lambda,
          "an inline lambda can't be compiled into the generated bridge; write the compute row's function as" +
            " a method reference the bridge calls directly, such as a static method taking the source" +
            " (Names::full) or a method of the source (User::initials)"
        );
      }
      for (final var rowArg : rowArgs) {
        if (rowArg instanceof LambdaExpressionTree) {
          return new Refused(
            rowArg,
            "an inline lambda can't be compiled into the generated bridge; write a method reference" +
              " instead, such as String::trim or a static method like Conversions::normalise, so both" +
              " paths call the same code"
          );
        }
      }
      if (kind.equals("compute") && takesService(rowExec, 1)) return servedCompute(row, takesSupplier(rowExec, 1));
      if (kind.equals("toOneWay") && takesService(rowExec, 2)) return servedOneWay(row);
      if (kind.equals("toOrElseGet") && takesService(rowExec, 2)) return servedOrElse(row);
      return switch (kind) {
        case "to" -> switch (rowArgs.size()) {
          case 2 -> pathParameter(rowExec, 0)
            ? pathParameter(rowExec, 1)
              ? pathToPath(row)
              : sourcePath(row)
            : pathParameter(rowExec, 1)
              ? targetPath(row)
              : passThrough(row, row.getArguments());
          case 3 -> twoWay(row);
          default -> converting(row, true);
        };
        case "toOneWay" -> converting(row, false);
        case "toOrElse", "toOrElseGet" -> orElse(row, kind);
        case "when" -> gated(row);
        case "toFormatted", "toFormattedOneWay", "toFormattedNumber", "toFormattedNumberOneWay" -> formatted(row, kind);
        case "via" -> via(row);
        case "drop" -> drop(row, rowExec);
        case "constant" -> filled(row, true);
        case "compute" -> ComputeForms.FROM_SOURCE_FQN.equals(computeForm)
          ? computedFrom(row, rowArgs)
          : filled(row, false);
        default -> new Refused(
          row,
          kind +
            "(...) has no generated form yet, so a @Bridge mapper cannot compile it; build this mapper" +
            " without @Bridge to run it on the runtime path"
        );
      };
    }

    /**
     * What a {@code service(...)} argument calls, as the generated bridge writes it: the Java
     * expression, on the service's parameter and on {@code argument} where the function takes a
     * value after the service, the service's class, what the function gives, what it takes after
     * the service, and how a message names it, as the runtime path names the function.
     */
    private record Served(String expression, TypeElement service, TypeMirror gives, TypeMirror takes, String name) {}

    /**
     * The call {@code arg}, a {@code service(...)} argument, makes, taking {@code arity} values
     * after the service, or the refusal: an argument written otherwise, an inline lambda, and a
     * function the generated bridge cannot call directly.
     */
    private Object served(final ExpressionTree arg, final String argument, final int arity) {
      if (
        !(arg instanceof MethodInvocationTree call) ||
        !(elementAt(unit, call.getMethodSelect()) instanceof ExecutableElement factory) ||
        !factory.getSimpleName().contentEquals("service") ||
        !((TypeElement) factory.getEnclosingElement()).getQualifiedName().contentEquals(MAPPING_FQN)
      ) {
        return new Refused(
          arg,
          "a @Bridge mapper compiles a service row whose function is written in place as service(Catalog::price)," +
            " which the generated bridge calls on the service it is handed"
        );
      }
      final var typed = trees.getTypeMirror(TreePath.getPath(unit, call));
      if (!(typed instanceof DeclaredType wrapper) || wrapper.getTypeArguments().isEmpty()) {
        return Refused.javacReports(call);
      }
      return servedFunction(call.getArguments().getFirst(), call, wrapper.getTypeArguments(), argument, arity);
    }

    /**
     * The call {@code function}, a service function whose functional type takes the service, then
     * {@code arity} values, and gives a value, as {@code typeArguments} name them in that order,
     * makes; or the refusal, at {@code at} where it is about the service's class.
     */
    private Object servedFunction(
      final ExpressionTree function,
      final Tree at,
      final List<? extends TypeMirror> typeArguments,
      final String argument,
      final int arity
    ) {
      final var types = env.getTypeUtils();
      if (!(types.asElement(types.erasure(bound(typeArguments.getFirst()))) instanceof TypeElement service)) {
        return new Refused(at, "the service this row calls is not a class the generated bridge can take");
      }
      if (!reachable(service, service)) return new Refused(at, unreachable(service, "class"));
      final var variable = serviceVariable(service, env.getElementUtils());
      final var gives = bound(typeArguments.getLast());
      final var takes = arity == 1 ? bound(typeArguments.get(1)) : null;
      final var after = arity == 1 ? argument : "";
      if (function instanceof LambdaExpressionTree) {
        return new Refused(
          function,
          "an inline lambda can't be compiled into the generated bridge; write the service function as a method" +
            " reference the bridge calls directly, such as an instance method of the service (Catalog::price), a" +
            " static method taking the service first, or a static final field holding one"
        );
      }
      if (
        (function instanceof IdentifierTree || function instanceof MemberSelectTree) &&
        elementAt(unit, function) instanceof VariableElement held &&
        held.getKind() == ElementKind.FIELD
      ) {
        if (!held.getModifiers().contains(Modifier.STATIC) || !held.getModifiers().contains(Modifier.FINAL)) {
          return new Refused(
            function,
            "a @Bridge mapper calls a service function the generated bridge can name: a method reference" +
              " (Catalog::price), or a static final field holding one; " +
              held.getSimpleName() +
              " is not static and final"
          );
        }
        final var owner = (TypeElement) held.getEnclosingElement();
        if (!reachable(held, owner)) return new Refused(function, unreachable(owner, held.getSimpleName()));
        return new Served(
          owner.getQualifiedName() +
            "." +
            held.getSimpleName() +
            ".apply(" +
            variable +
            (arity == 1 ? ", " + after : "") +
            ")",
          service,
          gives,
          takes,
          heldServiceName(held, service)
        );
      }
      if (!(function instanceof MemberReferenceTree reference)) {
        return new Refused(
          function,
          "a @Bridge mapper compiles a service function written as a method reference (Catalog::price), or a static" +
            " final field holding one; this argument is neither"
        );
      }
      if (!(trees.getElement(TreePath.getPath(unit, function)) instanceof ExecutableElement method)) {
        return new Refused(function, "the processor cannot resolve this method reference");
      }
      final var owner = (TypeElement) method.getEnclosingElement();
      if (!reachable(method, owner)) return new Refused(function, unreachable(owner, method.getSimpleName()));
      final var qualifier = elementAt(unit, reference.getQualifierExpression());
      final var params = method.getParameters().size();
      if (
        reference.getMode() == MemberReferenceTree.ReferenceMode.INVOKE &&
        !method.getModifiers().contains(Modifier.STATIC) &&
        qualifier instanceof TypeElement &&
        params == arity
      ) {
        return new Served(
          variable + "." + method.getSimpleName() + "(" + after + ")",
          service,
          gives,
          takes,
          service.getSimpleName() + "::" + method.getSimpleName()
        );
      }
      if (method.getModifiers().contains(Modifier.STATIC) && params == arity + 1) {
        return new Served(
          owner.getQualifiedName() +
            "." +
            method.getSimpleName() +
            "(" +
            variable +
            (arity == 1 ? ", " + after : "") +
            ")",
          service,
          gives,
          takes,
          owner.getSimpleName() + "::" + method.getSimpleName()
        );
      }
      return new Refused(
        function,
        "a @Bridge mapper calls a service function that is an instance method of the service (Catalog::price), a" +
          " static method taking the service first, or a static final field holding one; this reference is none" +
          " of them"
      );
    }

    /** {@code type}, or the bound a wildcard gives it. */
    private static TypeMirror bound(final TypeMirror type) {
      if (!(type instanceof WildcardType wildcard)) return type;
      if (wildcard.getExtendsBound() != null) return wildcard.getExtendsBound();
      return wildcard.getSuperBound() != null ? wildcard.getSuperBound() : type;
    }

    /**
     * How a message names the service function {@code held} holds, as the runtime path names it
     * from the function: the reference written as the field's initializer in this compilation, "a
     * lambda" for a lambda, and the field otherwise.
     */
    private String heldServiceName(final VariableElement held, final TypeElement service) {
      final var path = trees.getPath(held);
      if (path != null && path.getLeaf() instanceof VariableTree variable) {
        final var initializer = variable.getInitializer();
        if (initializer instanceof LambdaExpressionTree) return "a lambda";
        final var heldUnit = path.getCompilationUnit();
        if (
          initializer instanceof MemberReferenceTree reference &&
          elementAt(heldUnit, reference) instanceof ExecutableElement method
        ) {
          return method.getModifiers().contains(Modifier.STATIC)
            ? method.getEnclosingElement().getSimpleName() + "::" + method.getSimpleName()
            : service.getSimpleName() + "::" + method.getSimpleName();
        }
      }
      return ((TypeElement) held.getEnclosingElement()).getSimpleName() + "." + held.getSimpleName();
    }

    /**
     * The call {@code served} makes as {@code explain()} names it, {@code Catalog.price(LineDto)},
     * as the runtime path names it from the function.
     */
    private String callOf(final Served served) {
      if (!served.name().contains("::")) return served.name();
      final var takes = served.takes() == null ? "" : simpleNameOf(env.getTypeUtils().erasure(served.takes()));
      return served.name().replace("::", ".") + "(" + takes + ")";
    }

    /** An accessor argument as a message names it, {@code OrderLine::getUnitPrice}. */
    private String accessorName(final ExpressionTree arg) {
      if (!(arg instanceof MemberReferenceTree reference)) return arg.toString();
      final var qualifier = trees.getTypeMirror(TreePath.getPath(unit, reference.getQualifierExpression()));
      final var owner = qualifier == null ? null : env.getTypeUtils().asElement(qualifier);
      return (
        (owner == null ? reference.getQualifierExpression().toString() : owner.getSimpleName()) +
        "::" +
        reference.getName()
      );
    }

    /**
     * A {@code compute} row filling a target property with what a service makes of the source, or
     * asks it for where {@code supplier}: written into the bridge as a direct call on the service
     * the bridge is handed.
     */
    private Refused servedCompute(final MethodInvocationTree row, final boolean supplier) {
      final var args = row.getArguments();
      final var called = served(args.get(1), SOURCE, supplier ? 0 : 1);
      if (called instanceof Refused refused) return refused;
      final var s = (Served) called;
      return servedFill(
        row,
        args.get(0),
        args.get(1),
        s,
        supplier,
        "compute(" + accessorName(args.get(0)) + ", service(" + s.name() + "))"
      );
    }

    /**
     * The target property {@code tgtArg} names, filled with what the service call {@code s} makes
     * of the source, or gives where {@code supplier}, which {@code fnArg} wrote and a refusal of it
     * is reported on; {@code rowText} is how the bridge's {@code explain()} names the row.
     */
    private Refused servedFill(
      final Tree row,
      final ExpressionTree tgtArg,
      final ExpressionTree fnArg,
      final Served s,
      final boolean supplier,
      final String rowText
    ) {
      final var args = List.of(tgtArg, fnArg);
      final var tgt = accessor(tgtArg, target);
      if (tgt instanceof Refused refused) return refused;
      final var t = (Accessor) tgt;
      final var types = env.getTypeUtils();
      if (!supplier && !types.isAssignable(types.erasure(source.asType()), types.erasure(s.takes()))) {
        return new Refused(
          args.get(1),
          PairingMessages.computeFunctionOffSource(
            simple(source),
            simple(target),
            t.property(),
            s.name(),
            ComputeForms.shownName(types, types.erasure(s.takes()))
          )
        );
      }
      if (!types.isAssignable(types.erasure(s.gives()), types.erasure(t.type()))) {
        return new Refused(
          args.get(1),
          args.get(1) +
            " gives " +
            s.gives() +
            ", which the " +
            shown(t) +
            " property '" +
            t.property() +
            "' does not hold"
        );
      }
      final var into = writtenPrimitive(t);
      final var value =
        into != null ? intoPrimitive(defaulted(s.expression()), t, t.property(), into) : defaulted(s.expression());
      if (!writes(row, t.property()) || computes.containsKey(t.property())) {
        return new Refused(row, PairingMessages.duplicateTargetRow(simple(source), simple(target), t.property()));
      }
      computedFrom.put(t.property(), value);
      places.put(t.property(), ChainWording.setWord(simple(target), t.method()));
      lastFilled = t.property();
      rowKinds.add(supplier ? "Compute" : "ComputeFromSource");
      rowAccessors.add(">");
      services.add(
        new ServiceUse(s.service(), rowText, simple(target) + "." + t.property() + ": computed by " + callOf(s))
      );
      return null;
    }

    /**
     * A {@code toOneWay} row converting the source property through a function of a service,
     * written as a class beside the bridge whose static {@code apply} takes the value and the
     * service, which the bridge calls with the service it is handed.
     */
    private Refused servedOneWay(final MethodInvocationTree row) {
      final var args = row.getArguments();
      if (strict) {
        return new Refused(
          row,
          "Telescope.mapper(...) cannot accept a Mapping.toOneWay(...) row: it is forward-only and the" +
            " mapper converts both ways. Use Telescope.mapperForward(...)"
        );
      }
      final var src = accessor(args.get(0), source);
      if (src instanceof Refused refused) return refused;
      final var tgt = accessor(args.get(1), target);
      if (tgt instanceof Refused refused) return refused;
      final var s = (Accessor) src;
      final var t = (Accessor) tgt;
      final var called = served(args.get(2), "v", 1);
      if (called instanceof Refused refused) return refused;
      final var c = (Served) called;
      final var types = env.getTypeUtils();
      if (!types.isAssignable(types.erasure(s.type()), types.erasure(c.takes()))) {
        return new Refused(
          args.get(2),
          c.name() +
            " takes " +
            c.takes() +
            ", which the " +
            shown(s) +
            " property '" +
            s.property() +
            "' does not hold"
        );
      }
      if (!types.isAssignable(types.erasure(c.gives()), types.erasure(t.type()))) {
        return new Refused(
          args.get(2),
          args.get(2) +
            " gives " +
            c.gives() +
            ", which the " +
            shown(t) +
            " property '" +
            t.property() +
            "' does not hold"
        );
      }
      final var unnamed = unnameable(s, t);
      if (unnamed != null) return unnamed;
      final var refusal = write(row, s.property(), t.property(), row);
      if (refusal != null) return refusal;
      final var name = bridgeName + camel(s.property()) + "Service";
      transforms.put(s.property(), qualified(name));
      transformMethods.put(s.property(), "apply");
      forwardOnly.add(s.property());
      classes.add(serviceHelper(name, s.type(), t.type(), c.service(), c.expression(), null));
      rowKinds.add("ForwardOnlyTransformTo");
      rowAccessors.add(s.method() + ">" + t.method());
      services.add(
        new ServiceUse(
          c.service(),
          "toOneWay(" + accessorName(args.get(0)) + ", " + accessorName(args.get(1)) + ", service(" + c.name() + "))",
          simple(target) + "." + t.property() + ": converted by " + callOf(c)
        )
      );
      return null;
    }

    /**
     * A {@code toOrElseGet} row whose fallback a service gives: forward writes the service's value
     * where the source value is null and the value itself otherwise, and backward writes the target
     * value back as it is.
     */
    private Refused servedOrElse(final MethodInvocationTree row) {
      final var args = row.getArguments();
      final var src = accessor(args.get(0), source);
      if (src instanceof Refused refused) return refused;
      final var tgt = accessor(args.get(1), target);
      if (tgt instanceof Refused refused) return refused;
      final var s = (Accessor) src;
      final var t = (Accessor) tgt;
      final var called = served(args.get(2), null, 0);
      if (called instanceof Refused refused) return refused;
      final var c = (Served) called;
      final var types = env.getTypeUtils();
      if (!types.isAssignable(types.erasure(c.gives()), types.erasure(t.type()))) {
        return new Refused(
          args.get(2),
          args.get(2) +
            " gives " +
            c.gives() +
            ", which the " +
            shown(t) +
            " property '" +
            t.property() +
            "' does not hold"
        );
      }
      final var refusal = write(row, s.property(), t.property(), row);
      if (refusal != null) return refusal;
      if (transforms.containsKey(s.property())) {
        return new Refused(row, "a @Bridge mapper converts one source property through one row");
      }
      final var unnamed = unnameable(s, t);
      if (unnamed != null) return unnamed;
      final var name = bridgeName + camel(s.property()) + "Service";
      transforms.put(s.property(), qualified(name));
      transformMethods.put(s.property(), "apply");
      classes.add(serviceHelper(name, s.type(), t.type(), c.service(), "v == null ? " + c.expression() + " : v", "v"));
      rowKinds.add("TypedTransformTo");
      rowAccessors.add(s.method() + ">" + t.method());
      services.add(
        new ServiceUse(
          c.service(),
          "toOrElseGet(" +
            accessorName(args.get(0)) +
            ", " +
            accessorName(args.get(1)) +
            ", service(" +
            c.name() +
            "))",
          simple(target) + "." + t.property() + ": defaulted by " + callOf(c)
        )
      );
      return null;
    }

    /**
     * The class a service row's conversion is written as: a static {@code apply} taking the value
     * and the service, which the bridge calls, one taking the value alone, which refuses since a
     * row calling a service needs one, and for a row converting back a static {@code backward}.
     */
    private GeneratedClass serviceHelper(
      final String name,
      final TypeMirror from,
      final TypeMirror to,
      final TypeElement service,
      final String forward,
      final String backward
    ) {
      final var variable = serviceVariable(service, env.getElementUtils());
      final var out = new StringBuilder();
      if (!pkg.isEmpty()) out.append("package ").append(pkg).append(";\n\n");
      out
        .append("/** Generated by telescope-codegen: a conversion a row of ")
        .append(bridgeName)
        .append(" makes through a service. */\n")
        .append("public final class ")
        .append(name)
        .append(" {\n\n  private ")
        .append(name)
        .append("() {}\n\n  /** Refuses: the row converts through a service, which the bridge hands on. */\n")
        .append("  public static ")
        .append(to)
        .append(" apply(final ")
        .append(from)
        .append(" v) {\n    throw new IllegalStateException(\"")
        .append(name)
        .append(" converts through a ")
        .append(service.getSimpleName())
        .append(", and none was handed on\");\n  }\n\n  public static ")
        .append(to)
        .append(" apply(final ")
        .append(from)
        .append(" v, final ")
        .append(service.getQualifiedName())
        .append(" ")
        .append(variable)
        .append(") {\n    return ")
        .append(forward)
        .append(";\n  }\n");
      if (backward != null) {
        out
          .append("\n  public static ")
          .append(from)
          .append(" backward(final ")
          .append(to)
          .append(" v) {\n    return ")
          .append(backward)
          .append(";\n  }\n");
      }
      out.append("}\n");
      return new GeneratedClass(qualified(name), out.toString(), service.getQualifiedName().toString());
    }

    private Refused passThrough(final Tree row, final List<? extends ExpressionTree> args) {
      final var src = accessor(args.get(0), source);
      if (src instanceof Refused refused) return refused;
      final var tgt = accessor(args.get(1), target);
      if (tgt instanceof Refused refused) return refused;
      final var refusal = write(row, ((Accessor) src).property(), ((Accessor) tgt).property(), null);
      if (refusal != null) return refusal;
      rowKinds.add("SameTypedTo");
      rowAccessors.add(((Accessor) src).method() + ">" + ((Accessor) tgt).method());
      return null;
    }

    /**
     * A {@code to(path, accessor)} row: the target property the path's value is written into, and
     * the properties the path steps through from the source.
     */
    private Refused sourcePath(final MethodInvocationTree row) {
      final var args = row.getArguments();
      final var path = steps(args.get(0), source);
      if (path instanceof Refused refused) return refused;
      return sourcePath(row, args.get(0), (List<?>) path, args.get(1));
    }

    /**
     * The target property {@code tgtArg} names, written from the path {@code hops} steps through
     * from the source, which {@code pathArg} wrote; refused at {@code row}.
     */
    private Refused sourcePath(final Tree row, final Tree pathArg, final List<?> hops, final ExpressionTree tgtArg) {
      final var args = List.of(pathArg);
      final var tgt = accessor(tgtArg, target);
      if (tgt instanceof Refused refused) return refused;
      final var t = (Accessor) tgt;
      final var leaf = (Accessor) hops.getLast();
      final var types = env.getTypeUtils();
      // A chain maps the class its property is declared in, used raw, so a property typed by a type
      // variable holds what the variable's bound holds, as the runtime path reads it: the bound
      // with
      // its arguments, or its erasure where the bound names a type variable itself or is several
      // bounds, each of which the runtime path holds the value to.
      final var holds =
        chain != null && t.type() instanceof TypeVariable variable
          ? (variable.getUpperBound() instanceof IntersectionType ||
            MirrorProps.typeVariableIn(variable.getUpperBound())
              ? types.erasure(variable)
              : variable.getUpperBound())
          : t.type();
      if (!types.isAssignable(leaf.type(), holds)) {
        return new Refused(
          args.get(0),
          "the path reads " +
            shown(leaf) +
            ", which the " +
            shown(t) +
            " property '" +
            t.property() +
            "' does not hold; end the path at a property of that type"
        );
      }
      final var written = sourcePathOf(t.property(), hops);
      final var named = written.name();
      if (!writes(row, t.property())) {
        return new Refused(row, PairingMessages.duplicateTargetRow(simple(source), simple(target), t.property()));
      }
      if (!gating) {
        final var claimed = sourceWrites.write(named, t.property());
        if (claimed != null) return new Refused(row, claimed);
        if (sourceWrites.fannedOut(named)) fannedOutAt.putIfAbsent(named, row);
      }
      sourcePaths.add(written);
      stepsThrough(hops);
      rowKinds.add("FromTelescopeTo");
      rowAccessors.add(named + ">" + t.method());
      return null;
    }

    /**
     * A {@code to(accessor, path)} row: the source property written through the path, and the
     * properties the path steps through from the target.
     */
    private Refused targetPath(final MethodInvocationTree row) {
      final var args = row.getArguments();
      final var src = accessor(args.get(0), source);
      if (src instanceof Refused refused) return refused;
      final var s = (Accessor) src;
      final var path = steps(args.get(1), target);
      if (path instanceof Refused refused) return refused;
      final var hops = (List<?>) path;
      final var leaf = (Accessor) hops.getLast();
      final var types = env.getTypeUtils();
      if (!types.isAssignable(s.type(), leaf.type()) || !types.isAssignable(leaf.type(), s.type())) {
        return new Refused(
          args.get(1),
          "the path writes " +
            shown(leaf) +
            ", which is not the " +
            shown(s) +
            " the property '" +
            s.property() +
            "' holds; end the path at a property of that type, which backward reads back into it"
        );
      }
      final var written = targetPathOf(s.property(), hops);
      final var named = written.name();
      if (!gating) {
        final var claimed = sourceWrites.write(s.property(), named);
        if (claimed != null) return new Refused(row, claimed);
        if (sourceWrites.fannedOut(s.property())) fannedOutAt.putIfAbsent(s.property(), row);
      }
      targetPaths.add(written);
      stepsThrough(hops);
      rowKinds.add("TelescopeTo");
      rowAccessors.add(s.method() + ">" + named);
      return null;
    }

    /**
     * A {@code when(predicate, row)} row: the inner row, read as it is read on its own but claiming
     * nothing, gated on the predicate, which forward tests on the source. The runtime refuses a
     * nested {@code when} and any row it does not gate, and so does the reader, in the same words.
     * The predicate is a method reference or a {@code static final} field holding one.
     */
    private Refused gated(final MethodInvocationTree row) {
      final var args = row.getArguments();
      if (
        !(args.get(1) instanceof MethodInvocationTree inner) ||
        !(elementAt(unit, inner.getMethodSelect()) instanceof ExecutableElement innerExec) ||
        !(innerExec.getEnclosingElement() instanceof TypeElement innerOwner) ||
        !innerOwner.getQualifiedName().contentEquals(MAPPING_FQN)
      ) {
        return new Refused(
          args.get(1),
          "a @Bridge mapper compiles a when(...) row whose inner row is written in place as a Mapping factory call"
        );
      }
      final var kind = innerKind(innerExec, inner);
      if (kind.equals("Conditional")) return new Refused(row, PairingMessages.whenNested());
      final var innerArgs = inner.getArguments();
      if (!GATED.contains(kind)) {
        return new Refused(
          row,
          PairingMessages.whenWrapsOnly(
            kind,
            referencedName(innerArgs.get(0)),
            kind.equals("Drop") ? null : referencedName(innerArgs.get(1))
          )
        );
      }
      final var whenExec = (ExecutableElement) elementAt(unit, row.getMethodSelect());
      final Object predicate;
      if (takesService(whenExec, 0)) {
        final var called = served(args.get(0), SERVED_VALUE, 1);
        if (called instanceof Refused refused) return refused;
        final var c = (Served) called;
        predicate = new Gate(c.expression(), false, null, null, true);
        services.add(new ServiceUse(c.service(), "when(service(" + c.name() + "), ...)", "rows gated by " + callOf(c)));
      } else {
        predicate = predicateValue(args.get(0));
      }
      if (predicate instanceof Refused refused) return refused;
      final var sourceField = kind.equals("TelescopeTo") ? referencedName(innerArgs.get(0)) : null;
      // The inner row takes the place of the when(...) row among the rows.
      order--;
      gating = true;
      lastFilled = null;
      final var refused = read(inner);
      gating = false;
      if (refused != null) return refused;
      final var gate = new Gate(
        ((Gate) predicate).predicate(),
        ((Gate) predicate).held(),
        kind,
        sourceField,
        ((Gate) predicate).served()
      );
      if (kind.startsWith("Compute") || kind.equals("Constant")) gatedTargets.put(lastFilled, gate);
      else gatedPaths.put(order, gate);
      // The runtime builds one Conditional row, which names the inner row's flat accessors alone.
      rowKinds.set(rowKinds.size() - 1, "Conditional");
      rowAccessors.set(
        rowAccessors.size() - 1,
        (kind.equals("TelescopeTo") ? sourceField : "") +
          ">" +
          (kind.equals("FromTelescopeTo") ? referencedName(innerArgs.get(1)) : "")
      );
      return null;
    }

    /**
     * The class of the row the runtime builds for {@code row}, a call of the factory {@code exec}.
     */
    private String innerKind(final ExecutableElement exec, final MethodInvocationTree row) {
      final var args = row.getArguments();
      return switch (exec.getSimpleName().toString()) {
        case "to" -> args.size() != 2
          ? "TypedTransformTo"
          : pathParameter(exec, 0)
            ? pathParameter(exec, 1)
              ? "TelescopeToTelescope"
              : "FromTelescopeTo"
            : pathParameter(exec, 1)
              ? "TelescopeTo"
              : "SameTypedTo";
        case "toOneWay" -> "ForwardOnlyTransformTo";
        case "via" -> args.size() == 4 ? "ViaMethods" : classLiteral(unit, args.get(2)) != null ? "ViaClass" : "Via";
        case "drop" -> "Drop";
        case "constant" -> "Constant";
        case "compute" -> ComputeForms.FROM_SOURCE_FQN.equals(ComputeForms.computeForm(exec)) ||
        (takesService(exec, 1) && !takesSupplier(exec, 1))
          ? "ComputeFromSource"
          : "Compute";
        case "zip" -> "TelescopeToTelescope";
        case "when" -> "Conditional";
        default -> "TypedTransformTo";
      };
    }

    /** The name of the method {@code arg} references, or null when it is not a method reference. */
    private static String referencedName(final ExpressionTree arg) {
      return arg instanceof MemberReferenceTree reference ? reference.getName().toString() : null;
    }

    /**
     * The predicate {@code arg} names, as a {@link Gate} carrying only its Java text: a {@code
     * static final} field holding a predicate, or a method reference written with its class in
     * full, which the bridge calls through the same kind of predicate the runtime does; or the
     * refusal.
     */
    private Object predicateValue(final ExpressionTree arg) {
      if (
        (arg instanceof IdentifierTree || arg instanceof MemberSelectTree) &&
        elementAt(unit, arg) instanceof VariableElement held &&
        held.getKind() == ElementKind.FIELD
      ) {
        if (!held.getModifiers().contains(Modifier.STATIC) || !held.getModifiers().contains(Modifier.FINAL)) {
          return new Refused(
            arg,
            "a @Bridge mapper tests a predicate the generated bridge can name: a method reference" +
              " (Orders::shipped), or a static final field holding the predicate; " +
              held.getSimpleName() +
              " is not static and final"
          );
        }
        final var owner = (TypeElement) held.getEnclosingElement();
        if (!reachable(held, owner)) return new Refused(arg, unreachable(owner, held.getSimpleName()));
        return new Gate(owner.getQualifiedName() + "." + held.getSimpleName(), true, null, null);
      }
      if (!(arg instanceof MemberReferenceTree reference)) {
        return new Refused(
          arg,
          "a @Bridge mapper tests a predicate written as a method reference (Orders::shipped, String::isBlank)," +
            " or a static final field holding one; this argument is neither"
        );
      }
      final var checked = call(arg, "v", 1);
      if (checked instanceof Refused refused) return refused;
      final var qualifier = elementAt(unit, reference.getQualifierExpression());
      final String receiver;
      if (qualifier instanceof TypeElement type) {
        receiver = type.getQualifiedName().toString();
      } else {
        // A reference call(...) accepts is on a type or on a static final field.
        final var held = (VariableElement) qualifier;
        receiver = ((TypeElement) held.getEnclosingElement()).getQualifiedName() + "." + held.getSimpleName();
      }
      return new Gate(receiver + "::" + reference.getName(), false, null, null);
    }

    /**
     * A {@code to(path, path)} row: the properties the source path steps through, read into the
     * value the target path writes. Both paths end at a property of one type, since forward writes
     * the value the one reads through the other and backward writes it back. The row claims no
     * source property and no target property, as the runtime mapper's claims none: the first
     * property of each path pairs by name, or not, as it would without the row, and the value is
     * written over it.
     */
    private Refused pathToPath(final MethodInvocationTree row) {
      final var args = row.getArguments();
      final var read = steps(args.get(0), source);
      if (read instanceof Refused refused) return refused;
      final var written = steps(args.get(1), target);
      if (written instanceof Refused refused) return refused;
      final var readHops = (List<?>) read;
      final var writtenHops = (List<?>) written;
      final var from = (Accessor) readHops.getLast();
      final var into = (Accessor) writtenHops.getLast();
      final var types = env.getTypeUtils();
      if (!types.isAssignable(from.type(), into.type()) || !types.isAssignable(into.type(), from.type())) {
        return new Refused(
          args.get(1),
          "the path writes " +
            shown(into) +
            ", which is not the " +
            shown(from) +
            " the source path reads; end both paths at a property of one type, which backward reads back" +
            " across"
        );
      }
      final var readPath = sourcePathOf(null, readHops);
      final var writtenPath = targetPathOf(null, writtenHops);
      pathsToPaths.add(new PathToPath(readPath, writtenPath));
      stepsThrough(readHops);
      stepsThrough(writtenHops);
      rowKinds.add("TelescopeToTelescope");
      rowAccessors.add(readPath.name() + ">" + writtenPath.name());
      return null;
    }

    /** The source path {@code hops} step through into {@code target}, at this row's place. */
    private SourcePath sourcePathOf(final String target, final List<?> hops) {
      final var properties = new ArrayList<String>();
      final var methods = new ArrayList<String>();
      for (final var hop : hops) {
        properties.add(((Accessor) hop).property());
        methods.add(((Accessor) hop).method());
      }
      return new SourcePath(target, List.copyOf(properties), List.copyOf(methods), order);
    }

    /** The target path {@code hops} step through from {@code source}, at this row's place. */
    private TargetPath targetPathOf(final String source, final List<?> hops) {
      final var properties = new ArrayList<String>();
      final var methods = new ArrayList<String>();
      for (final var hop : hops) {
        properties.add(((Accessor) hop).property());
        methods.add(((Accessor) hop).method());
      }
      return new TargetPath(source, List.copyOf(properties), List.copyOf(methods), order);
    }

    /**
     * The properties {@code arg}, a telescope path written in place from {@code Telescope.of} or
     * {@code Telescope.ofBean}, steps through from {@code side}, each the accessor a {@code field}
     * step reads it by; or the refusal of any other expression or step.
     */
    private Object steps(final ExpressionTree arg, final TypeElement side) {
      final var calls = new ArrayList<MethodInvocationTree>();
      ExpressionTree at = arg;
      while (at instanceof MethodInvocationTree call) {
        calls.addFirst(call);
        at = call.getMethodSelect() instanceof MemberSelectTree select ? select.getExpression() : null;
      }
      final var written =
        "a @Bridge mapper compiles a path written in place as Telescope.of(Type.class) or" +
        " Telescope.ofBean(Type.class) followed by field(...) steps, as Telescope.path(...) of" +
        " method references, or as a generated navigator's of() followed by a call per property," +
        " each through a property";
      if (calls.isEmpty() || !(elementAt(unit, calls.getFirst().getMethodSelect()) instanceof ExecutableElement root)) {
        return new Refused(arg, written + "; this argument is not such a path");
      }
      final var navigated = navigatorChain(unit, arg);
      if (navigated != null) return navigatorHops(navigated, side, written);
      final var rootOwner = (TypeElement) root.getEnclosingElement();
      final var rootName = root.getSimpleName().toString();
      final var shorthand = rootOwner.getQualifiedName().contentEquals(TELESCOPE_FQN) && rootName.equals("path");
      final var rooted = shorthand
        ? pathRoot(calls.getFirst())
        : calls.getFirst().getArguments().size() == 1
          ? classLiteral(unit, calls.getFirst().getArguments().getFirst())
          : null;
      if (
        !rootOwner.getQualifiedName().contentEquals(TELESCOPE_FQN) ||
        !(shorthand || rootName.equals("of") || rootName.equals("ofBean")) ||
        rooted == null
      ) {
        return new Refused(arg, written + "; this path starts at " + calls.getFirst().getMethodSelect() + "(...)");
      }
      if (!shorthand && calls.size() < 2) return new Refused(arg, written + "; this argument is not such a path");
      // Each accessor a path(...) call takes is the step a field(...) call would take, in order.
      // The tree a step's refusal is reported on: the field(...) call, or the accessor path(...)
      // takes.
      final var references = new ArrayList<ExpressionTree>();
      final var stepsAt = new ArrayList<Tree>();
      if (shorthand) {
        references.addAll(calls.getFirst().getArguments());
        stepsAt.addAll(calls.getFirst().getArguments());
      }
      final var elsewhere = startedElsewhere(calls.getFirst(), rooted, side);
      if (elsewhere != null) return elsewhere;
      for (final var step : calls.subList(1, calls.size())) {
        final var name = selectedName(step);
        if (!name.equals("field") || step.getArguments().size() != 1) {
          return new Refused(
            step,
            name +
              "(...) in a path has no generated form; " +
              written +
              ", so build this mapper without @Bridge to run it on the runtime path"
          );
        }
        references.add(step.getArguments().getFirst());
        stepsAt.add(step);
      }
      return hops(references, stepsAt, side);
    }

    /**
     * The properties {@code references}, method references written in order, step through from
     * {@code side}, each refused at the tree of {@code stepsAt} at its place; or the refusal.
     */
    private Object hops(
      final List<? extends ExpressionTree> references,
      final List<? extends Tree> stepsAt,
      final TypeElement side
    ) {
      final var hops = new ArrayList<Accessor>();
      var on = (DeclaredType) side.asType();
      TypeMirror reached = on;
      for (var i = 0; i < references.size(); i++) {
        final var reference = references.get(i);
        final var step = stepsAt.get(i);
        if (reference instanceof LambdaExpressionTree) {
          return new Refused(
            reference,
            "an inline lambda in a path can't be compiled into the generated bridge; name the property with a" +
              " method reference, such as Customer::city, so both paths read the same accessor"
          );
        }
        if (on == null) {
          return new Refused(
            step,
            "this step reads a property of " +
              (reached.getKind() == TypeKind.TYPEVAR ? "the type variable " + reached : reached) +
              ", which is not a class with properties"
          );
        }
        final var hop = accessor(reference, (TypeElement) on.asElement(), on);
        if (hop instanceof Refused refused) return refused;
        final var read = (Accessor) hop;
        hops.add(read);
        reached = read.type();
        on = !read.primitive() && read.type() instanceof DeclaredType declared ? declared : null;
      }
      return hops;
    }

    /**
     * The refusal, at {@code first}, of a path started at {@code rooted} where it is read from
     * {@code side}, a class that is not {@code rooted} and does not extend it; or null when it is
     * or does.
     */
    private Refused startedElsewhere(
      final MethodInvocationTree first,
      final TypeElement rooted,
      final TypeElement side
    ) {
      final var types = env.getTypeUtils();
      if (types.isSubtype(types.erasure(side.asType()), types.erasure(rooted.asType()))) return null;
      return new Refused(
        first,
        "this path starts at " +
          rooted.getSimpleName() +
          ", which is not " +
          side.getSimpleName() +
          " or a class it extends; start it at " +
          side.getSimpleName()
      );
    }

    /**
     * The properties {@code chain}, a generated navigator's chain, steps through from {@code side},
     * read as the {@code field(...)} steps it stands for, and a {@code get()} may end the chain.
     * The refusal of a chain started at a class {@code side} is not, of any call that reads no
     * property, and of a chain that reads none.
     */
    private Object navigatorHops(final NavigatorChain chain, final TypeElement side, final String written) {
      final var elsewhere = startedElsewhere(chain.start(), chain.root(), side);
      if (elsewhere != null) return elsewhere;
      final var types = env.getTypeUtils();
      final var hops = new ArrayList<Accessor>();
      final var steps = navigatorSteps(chain, side.asType());
      for (var i = 0; i < steps.size(); i++) {
        final var step = steps.get(i);
        if (i == steps.size() - 1 && step.name().equals("get")) break;
        if (step.accessor() == null) {
          return new Refused(
            step.call(),
            step.name() +
              "(...) in a path has no generated form; " +
              written +
              ", so build this mapper without @Bridge to run it on the runtime path"
          );
        }
        final var read = step.read();
        final var primitive = read.getKind().isPrimitive();
        final var type = primitive ? types.boxedClass((PrimitiveType) read).asType() : read;
        hops.add(new Accessor(step.name(), type, primitive, step.accessor(), step.call()));
      }
      if (hops.isEmpty()) return new Refused(chain.start(), written + "; this navigator steps through no property");
      return hops;
    }

    /**
     * The class a {@code Telescope.path(...)} call starts at: the first type argument of the {@code
     * Telescope<A, Z>} javac gives the call, which is the class the first accessor is applied to
     * where it is written, as the runtime reads it from that accessor's instantiation; or null when
     * javac gives the call no such class.
     */
    private TypeElement pathRoot(final MethodInvocationTree call) {
      final var typed = trees.getTypeMirror(TreePath.getPath(unit, call));
      if (!(typed instanceof DeclaredType telescope) || telescope.getTypeArguments().isEmpty()) return null;
      final var root = env.getTypeUtils().erasure(telescope.getTypeArguments().getFirst());
      return env.getTypeUtils().asElement(root) instanceof TypeElement type ? type : null;
    }

    /** Whether the factory's parameter at {@code index} is a telescope path. */
    private boolean pathParameter(final ExecutableElement factory, final int index) {
      final var parameter = env.getTypeUtils().erasure(factory.getParameters().get(index).asType());
      return (
        env.getTypeUtils().asElement(parameter) instanceof TypeElement type &&
        type.getQualifiedName().contentEquals(TELESCOPE_FQN)
      );
    }

    private Refused converting(final MethodInvocationTree row, final boolean twoWay) {
      final var args = row.getArguments();
      if (args.size() != (twoWay ? 4 : 3)) return new Refused(row, "this form of the row has no generated form yet");
      if (!twoWay && strict) {
        return new Refused(
          row,
          "Telescope.mapper(...) cannot accept a Mapping.toOneWay(...) row: it is forward-only and the" +
            " mapper converts both ways. Use Telescope.mapperForward(...)"
        );
      }
      final var src = accessor(args.get(0), source);
      if (src instanceof Refused refused) return refused;
      final var tgt = accessor(args.get(1), target);
      if (tgt instanceof Refused refused) return refused;
      final var s = (Accessor) src;
      final var t = (Accessor) tgt;
      final var forward = call(args.get(2), "v", 1);
      if (forward instanceof Refused refused) return refused;
      final String backward;
      // A backward certain to give a class the property cannot hold is refused in a mapper that
      // calls it, and not written for one that does not, which converts the row forward only.
      final boolean oneWay;
      if (twoWay) {
        final var back = call(args.get(3), "v", 1);
        if (back instanceof Refused refused) return refused;
        final var unheld = backwardUnheld(args.get(3), ((Call) back).method(), s);
        if (unheld != null && strict) return unheld;
        oneWay = unheld != null;
        backward = oneWay ? null : ((Call) back).expression();
      } else {
        backward = null;
        oneWay = true;
      }
      final var refusal = write(row, s.property(), t.property(), ((Call) forward).method());
      if (refusal != null) return refusal;
      final var forwardMethod = ((Call) forward).method();
      if (
        !twoWay &&
        !transforms.containsKey(s.property()) &&
        forwardMethod.getKind() == ElementKind.METHOD &&
        forwardMethod.getModifiers().contains(Modifier.STATIC) &&
        ((TypeElement) forwardMethod.getEnclosingElement()).getNestingKind() == NestingKind.TOP_LEVEL
      ) {
        // A static method of a top-level class converting forward only is called by name from the
        // bridge, with no generated class between them.
        transforms.put(s.property(), ((TypeElement) forwardMethod.getEnclosingElement()).getQualifiedName().toString());
        transformMethods.put(s.property(), forwardMethod.getSimpleName().toString());
        forwardOnly.add(s.property());
      }
      if (!transforms.containsKey(s.property())) {
        final var from = rowTyped(s);
        final var into = rowTyped(t);
        final var unnamed = unnameable(from, into);
        if (unnamed != null) return unnamed;
        final var gives = converted(args.get(2), forwardMethod, into);
        if (gives instanceof Refused refused) return refused;
        final var name = bridgeName + camel(s.property()) + "Fn";
        transforms.put(s.property(), qualified(name));
        if (oneWay) forwardOnly.add(s.property());
        classes.add(bridgeFn(name, from.type(), (TypeMirror) gives, ((Call) forward).expression(), backward));
      }
      rowKinds.add(twoWay ? "TypedTransformTo" : "ForwardOnlyTransformTo");
      rowAccessors.add(s.method() + ">" + t.method());
      return null;
    }

    /**
     * A formatted row, {@code kind}: the source property written into the target's {@code String}
     * property through a pattern, which must be a string constant, with a zone or a locale held in
     * a {@code static final} field the bridge can name. The shared spec decides the pattern for the
     * property's class as the runtime decides it, and the processor writes the row's conversion as
     * a {@code BridgeFn} class holding the formatter as a constant.
     */
    private Refused formatted(final MethodInvocationTree row, final String kind) {
      final var args = row.getArguments();
      final var src = accessor(args.get(0), source);
      if (src instanceof Refused refused) return refused;
      final var tgt = accessor(args.get(1), target);
      if (tgt instanceof Refused refused) return refused;
      final var s = (Accessor) src;
      final var t = (Accessor) tgt;
      final var oneWay = TextFormats.oneWay(kind);
      if (oneWay && strict) {
        return new Refused(
          row,
          PairingMessages.formatOneWayInMapper("Telescope.mapper", simple(source), simple(target), kind, s.property())
        );
      }
      final var pattern = constantString(args.get(2));
      if (pattern == null) {
        return new Refused(
          args.get(2),
          "a @Bridge mapper takes the pattern of a " +
            kind +
            " row as a string constant, which the processor checks and the generated bridge holds; this" +
            " argument is not one"
        );
      }
      final var number = TextFormats.formatsNumber(kind);
      final String given;
      if (args.size() == 4) {
        given = heldField(args.get(3));
        if (given == null) {
          return new Refused(
            args.get(3),
            "a @Bridge mapper takes the " +
              (number ? "locale" : "zone") +
              " of a " +
              kind +
              " row as a static final field the generated bridge can name, such as " +
              (number ? "Locale.GERMANY" : "ZoneOffset.UTC") +
              "; this argument is not one"
          );
        }
      } else {
        given = null;
      }
      final var types = env.getTypeUtils();
      if (!(s.type() instanceof DeclaredType declared)) {
        return new Refused(
          args.get(0),
          "the type " + s.type() + " this accessor reads is no class a formatted row takes"
        );
      }
      final var typeElement = (TypeElement) declared.asElement();
      final var typeName = env.getElementUtils().getBinaryName(typeElement).toString();
      final var shown = s.primitive() ? types.unboxedType(s.type()).toString() : typeElement.getSimpleName().toString();
      final var refusal = TextFormats.refusal(kind, s.property(), typeName, shown, pattern, !number && given != null);
      if (refusal != null) return new Refused(row, refusal);
      final var refused = write(row, s.property(), t.property(), kind + ":" + pattern + ":" + given);
      if (refused != null) return refused;
      if (!transforms.containsKey(s.property())) {
        final var name = bridgeName + camel(s.property()) + "Fn";
        transforms.put(s.property(), qualified(name));
        if (oneWay) forwardOnly.add(s.property());
        final var failure = PairingMessages.formattedPhrase(shown, pattern);
        classes.add(
          number
            ? numberFn(name, s.type(), typeName, pattern, given, oneWay, t.property(), failure)
            : temporalFn(name, s.type(), typeName, pattern, given, oneWay, t.property(), failure)
        );
      }
      rowKinds.add(oneWay ? "ForwardOnlyTransformTo" : "TypedTransformTo");
      rowAccessors.add(s.method() + ">" + t.method());
      return null;
    }

    /** The value of {@code arg} where it is a string literal or a constant variable; else null. */
    private String constantString(final ExpressionTree arg) {
      if (arg instanceof LiteralTree literal) return literal.getValue() instanceof String text ? text : null;
      if (!(arg instanceof IdentifierTree || arg instanceof MemberSelectTree)) return null;
      return elementAt(unit, arg) instanceof VariableElement variable &&
        variable.getConstantValue() instanceof String text
        ? text
        : null;
    }

    /**
     * The qualified reference to the {@code static final} field {@code arg} names, where the
     * generated bridge can reach it; else null.
     */
    private String heldField(final ExpressionTree arg) {
      if (!(arg instanceof IdentifierTree || arg instanceof MemberSelectTree)) return null;
      if (
        !(elementAt(unit, arg) instanceof VariableElement held) ||
        held.getKind() != ElementKind.FIELD ||
        !held.getModifiers().contains(Modifier.STATIC) ||
        !held.getModifiers().contains(Modifier.FINAL)
      ) {
        return null;
      }
      final var owner = (TypeElement) held.getEnclosingElement();
      return reachable(held, owner) ? owner.getQualifiedName() + "." + held.getSimpleName() : null;
    }

    /** The head of the class the processor writes for a formatted row, through its constant. */
    private StringBuilder formatHead(final String name, final TypeMirror from, final String constant) {
      final var out = new StringBuilder();
      if (!pkg.isEmpty()) out.append("package ").append(pkg).append(";\n\n");
      return out
        .append("/** Generated by telescope-codegen: a formatted row of ")
        .append(bridgeName)
        .append(". */\n")
        .append("public final class ")
        .append(name)
        .append(" implements io.github.eschizoid.telescope.conversion.BridgeFn<")
        .append(from)
        .append(", java.lang.String> {\n\n")
        .append(constant)
        .append("\n");
    }

    /**
     * The opening of the {@code backward} of a formatted row's class, which for a forward-only row
     * refuses, as the class of a {@code toOneWay} row does; true where it continues.
     */
    private static boolean backwardHead(final StringBuilder out, final TypeMirror from, final boolean oneWay) {
      out.append("  @Override\n  public ").append(from).append(" backward(final java.lang.String v) {\n");
      if (oneWay) {
        out.append("    throw new UnsupportedOperationException(\"the row converts forward only\");\n  }\n}\n");
        return false;
      }
      out.append("    if (v == null) return null;\n");
      return true;
    }

    /** The failure of text {@code v} that does not read back, in the spec's words. */
    private static String failure(final String property, final String phrase) {
      return (
        javaLiteral(PairingMessages.notAValueHead(property)) +
        " + v + " +
        javaLiteral(PairingMessages.notAValueTail(phrase))
      );
    }

    private GeneratedClass temporalFn(
      final String name,
      final TypeMirror from,
      final String typeName,
      final String pattern,
      final String zone,
      final boolean oneWay,
      final String property,
      final String phrase
    ) {
      final var constant =
        "  private static final java.time.format.DateTimeFormatter FORMAT =\n" +
        "    java.time.format.DateTimeFormatter.ofPattern(" +
        javaLiteral(pattern) +
        ")" +
        (zone == null ? "" : ".withZone(" + zone + ")") +
        ";\n";
      final var out = formatHead(name, from, constant);
      out
        .append("  @Override\n  public java.lang.String forward(final ")
        .append(from)
        .append(" v) {\n    return v == null ? null : FORMAT.format(v);\n  }\n\n");
      if (backwardHead(out, from, oneWay)) {
        out
          .append("    try {\n      return FORMAT.parse(v, ")
          .append(typeName.replace('$', '.'))
          .append("::from);\n    } catch (final java.time.DateTimeException e) {\n")
          .append("      throw new java.lang.IllegalArgumentException(")
          .append(failure(property, phrase))
          .append(", e);\n    }\n  }\n}\n");
      }
      return new GeneratedClass(qualified(name), out.toString());
    }

    private GeneratedClass numberFn(
      final String name,
      final TypeMirror from,
      final String typeName,
      final String pattern,
      final String locale,
      final boolean oneWay,
      final String property,
      final String phrase
    ) {
      final var constant =
        "  private static final java.text.DecimalFormat FORMAT = format();\n\n" +
        "  private static java.text.DecimalFormat format() {\n" +
        "    final var format = new java.text.DecimalFormat(\n      " +
        javaLiteral(pattern) +
        ",\n      java.text.DecimalFormatSymbols.getInstance(" +
        (locale == null ? "java.util.Locale.getDefault(java.util.Locale.Category.FORMAT)" : locale) +
        ")\n    );\n" +
        "    format.setParseBigDecimal(true);\n" +
        "    return format;\n" +
        "  }\n";
      final var out = formatHead(name, from, constant);
      out
        .append("  @Override\n  public java.lang.String forward(final ")
        .append(from)
        .append(" v) {\n    return v == null ? null : ((java.text.DecimalFormat) FORMAT.clone()).format(v);\n  }\n\n");
      if (backwardHead(out, from, oneWay)) {
        final var scalar = TextFormats.numberOf(typeName);
        final var exact = TextFormats.exactConversion(scalar);
        final var inexact = TextFormats.inexactConversion(scalar);
        out
          .append("    final var position = new java.text.ParsePosition(0);\n")
          .append(
            "    final java.lang.Number parsed = ((java.text.DecimalFormat) FORMAT.clone()).parse(v, position);\n"
          )
          .append("    if (parsed == null || position.getIndex() != v.length()) throw failure(v, null);\n");
        if (inexact != null) {
          out.append("    return parsed.").append(inexact).append("();\n");
        } else {
          out.append("    if (!(parsed instanceof java.math.BigDecimal exact)) throw failure(v, null);\n");
          if (exact == null) {
            out.append("    return exact;\n");
          } else {
            out
              .append("    try {\n      return exact.")
              .append(exact)
              .append(
                "();\n    } catch (final java.lang.ArithmeticException e) {\n      throw failure(v, e);\n    }\n"
              );
          }
        }
        out
          .append("  }\n\n")
          .append("  private static java.lang.IllegalArgumentException failure(\n")
          .append("    final java.lang.String v,\n    final java.lang.Throwable cause\n  ) {\n")
          .append("    return new java.lang.IllegalArgumentException(")
          .append(failure(property, phrase))
          .append(", cause);\n  }\n}\n");
      }
      return new GeneratedClass(qualified(name), out.toString());
    }

    /**
     * {@code side} as the row's converter takes or gives it, where the property's own type names a
     * type variable of its class: javac types a method reference to a member of a class named raw
     * by the erasure, or by the type the row's type arguments give it, and the class the processor
     * writes for the row takes that type, as a {@code BridgeFn} class declared for the row does.
     * Otherwise {@code side} as it is.
     */
    private Accessor rowTyped(final Accessor side) {
      if (nameable(side.type())) return side;
      // A row is read only once javac has attributed it, so its accessor is an Accessor<A, X>.
      final var accessor = (DeclaredType) trees.getTypeMirror(TreePath.getPath(unit, side.at()));
      final var typed = accessor.getTypeArguments().get(1);
      if (typed instanceof WildcardType || !nameable(typed)) return side;
      return new Accessor(side.property(), typed, side.primitive(), side.method(), side.at());
    }

    /**
     * What the class the processor writes for a converting row gives its values as: the property
     * {@code into}'s own class, or a wider class that {@code forward}'s method returns, whose
     * result is written into the property after a check of its class, as the runtime writes it. The
     * refusal where the method returns a class no value of the property can be. Where the return
     * names a type variable, the class Java infers for the row is read in its place, and where
     * neither has a name the written class can use, the property's own.
     */
    private Object converted(final ExpressionTree forward, final ExecutableElement method, final Accessor into) {
      final var types = env.getTypeUtils();
      var gives = declaredResult(method);
      if (gives == null) gives = inferredResult(forward);
      if (gives == null || !nameable(gives) || types.isAssignable(gives, into.type())) return into.type();
      if (types.isSubtype(types.erasure(into.type()), types.erasure(gives))) return gives;
      return new Refused(
        forward,
        forward + " gives " + gives + ", which the " + shown(into) + " property '" + into.property() + "' does not hold"
      );
    }

    /**
     * The refusal of a two-way row whose {@code backward}, a reference to {@code method}, is
     * certain to give a class no value of which can be an instance of the source property {@code
     * from}'s class, in the words the runtime path refuses it with; or null. Java types the row by
     * what both functions take and give, so it lets {@code backward} give a class the property
     * cannot hold. It is certain only for a method of fixed arity whose declared return, or a
     * constructor whose class, is a primitive or a class that declares no type variable, held
     * against a property whose class is no array, by the rule the runtime path decides it with
     * ({@link #mayBeInstance}); the decision never reads the type Java infers for the row.
     */
    private Refused backwardUnheld(final ExpressionTree backward, final ExecutableElement method, final Accessor from) {
      final var types = env.getTypeUtils();
      if (method.isVarArgs()) return null;
      final var constructor = method.getKind() == ElementKind.CONSTRUCTOR;
      final var returned = constructor ? method.getEnclosingElement().asType() : method.getReturnType();
      final TypeMirror gives;
      if (returned.getKind().isPrimitive()) gives = types.boxedClass((PrimitiveType) returned).asType();
      else if (
        returned instanceof DeclaredType declared && ((TypeElement) declared.asElement()).getTypeParameters().isEmpty()
      ) gives = declared;
      else return null;
      final var held = boxedErasure(from.type());
      if (held.getKind() == TypeKind.ARRAY || mayBeInstance(gives, held)) return null;
      final var unbound =
        !constructor &&
        !method.getModifiers().contains(Modifier.STATIC) &&
        backward instanceof MemberReferenceTree reference &&
        elementAt(unit, reference.getQualifierExpression()) instanceof TypeElement;
      // An unbound method is named by the class the row's type hands it, as the runtime path reads
      // it from the reference's instantiation.
      final var taken = unbound ? types.erasure(inferredArgument(backward)) : null;
      return new Refused(
        backward,
        PairingMessages.backwardGivesUnheld(
          simple(source),
          simple(target),
          from.property(),
          ComputeForms.referenceName(types, method, unbound, taken),
          simpleNameOf(gives),
          simpleNameOf(types.erasure(shown(from)))
        )
      );
    }

    /**
     * Whether one object can be an instance of both {@code a} and {@code b}, two erased classes, as
     * the runtime path decides it: one extends the other; either is sealed and one of its permitted
     * cases can be such an instance; or one is an interface and the other is a class neither final
     * nor an enum, which a subclass can extend to implement it.
     */
    private boolean mayBeInstance(final TypeMirror a, final TypeMirror b) {
      final var types = env.getTypeUtils();
      if (types.isSubtype(a, b) || types.isSubtype(b, a)) return true;
      final var aEl = (TypeElement) types.asElement(a);
      final var bEl = (TypeElement) types.asElement(b);
      if (aEl.getModifiers().contains(Modifier.SEALED)) {
        return aEl
          .getPermittedSubclasses()
          .stream()
          .anyMatch(c -> mayBeInstance(types.erasure(c), b));
      }
      if (bEl.getModifiers().contains(Modifier.SEALED)) {
        return bEl
          .getPermittedSubclasses()
          .stream()
          .anyMatch(c -> mayBeInstance(a, types.erasure(c)));
      }
      if (aEl.getKind().isInterface()) return extendable(bEl);
      return bEl.getKind().isInterface() && extendable(aEl);
    }

    /**
     * Whether a type that is not sealed can gain a subclass implementing another interface: an
     * interface or a class neither final nor an enum. A record is final.
     */
    private static boolean extendable(final TypeElement type) {
      return !type.getModifiers().contains(Modifier.FINAL) && type.getKind() != ElementKind.ENUM;
    }

    /**
     * The argument type Java infers for a reference converting one value, which an unbound method
     * is called on. A reference is typed by its functional interface's parameterization, which
     * names no wildcard, so its first type argument is that type.
     */
    private TypeMirror inferredArgument(final ExpressionTree reference) {
      final var function = (DeclaredType) trees.getTypeMirror(TreePath.getPath(unit, reference));
      return function.getTypeArguments().getFirst();
    }

    /**
     * What {@code method} returns, boxed, or the class a constructor builds; null where it names a
     * type variable.
     */
    private TypeMirror declaredResult(final ExecutableElement method) {
      final var types = env.getTypeUtils();
      final var result =
        method.getKind() == ElementKind.CONSTRUCTOR ? method.getEnclosingElement().asType() : method.getReturnType();
      if (result.getKind().isPrimitive()) return types.boxedClass((PrimitiveType) result).asType();
      if (result.getKind() == TypeKind.TYPEVAR || !nameable(result)) return null;
      return result;
    }

    /** The result type Java infers for a reference converting one value, or null. */
    private TypeMirror inferredResult(final ExpressionTree forward) {
      if (!(trees.getTypeMirror(TreePath.getPath(unit, forward)) instanceof DeclaredType function)) return null;
      final var arguments = function.getTypeArguments();
      if (arguments.size() != 2) return null;
      final var gives = arguments.get(1);
      return gives instanceof WildcardType wildcard ? wildcard.getExtendsBound() : gives;
    }

    /**
     * A {@code to} row converting through one {@code BridgeFn}: a class literal, which the bridge
     * builds once through its no-argument constructor, or a {@code static final} field holding one,
     * which a generated class calls.
     */
    private Refused twoWay(final MethodInvocationTree row) {
      final var args = row.getArguments();
      final var src = accessor(args.get(0), source);
      if (src instanceof Refused refused) return refused;
      final var tgt = accessor(args.get(1), target);
      if (tgt instanceof Refused refused) return refused;
      final var s = (Accessor) src;
      final var t = (Accessor) tgt;
      final var conversion = args.get(2);
      final var named = classLiteral(unit, conversion);
      final var element = named != null ? named : elementAt(unit, conversion);
      final String using;
      final GeneratedClass delegate;
      if (named != null) {
        final var unbuildable = unbuildable(named);
        if (unbuildable != null) return new Refused(conversion, unbuildable);
        using = named.getQualifiedName().toString();
        delegate = null;
      } else if (
        (conversion instanceof IdentifierTree || conversion instanceof MemberSelectTree) &&
        element instanceof VariableElement held &&
        held.getKind() == ElementKind.FIELD &&
        held.getModifiers().contains(Modifier.STATIC) &&
        held.getModifiers().contains(Modifier.FINAL)
      ) {
        final var heldOwner = (TypeElement) held.getEnclosingElement();
        if (!reachable(held, heldOwner)) return new Refused(conversion, unreachable(heldOwner, held.getSimpleName()));
        final var unnamed = unnameable(s, t);
        if (unnamed != null) return unnamed;
        final var raw = rawMisfit(held, s, t);
        if (raw != null) return new Refused(conversion, raw);
        final var reference = heldOwner.getQualifiedName() + "." + held.getSimpleName();
        final var name = bridgeName + camel(s.property()) + "Fn";
        using = qualified(name);
        delegate = bridgeFn(name, s.type(), t.type(), reference + ".forward(v)", reference + ".backward(v)");
      } else {
        return new Refused(
          conversion,
          "a @Bridge mapper converts through a BridgeFn the generated bridge can name: pass its class" +
            " (EmailFn.class), or a static final field holding it (Emails.CONVERSION)"
        );
      }
      final var refusal = write(row, s.property(), t.property(), element);
      if (refusal != null) return refusal;
      if (!transforms.containsKey(s.property())) {
        transforms.put(s.property(), using);
        if (delegate != null) classes.add(delegate);
      }
      rowKinds.add("TypedTransformTo");
      rowAccessors.add(s.method() + ">" + t.method());
      return null;
    }

    /**
     * Why a {@code BridgeFn} that {@code held} declares raw cannot convert {@code src} into {@code
     * tgt}, or null when it can: a raw class's {@code forward} and {@code backward} take and give
     * what its type variables erase to, and the class the processor writes calls them with the
     * property's values and returns what they give.
     */
    private String rawMisfit(final VariableElement held, final Accessor src, final Accessor tgt) {
      // A field the row reads a BridgeFn from is typed by a class, never by a variable.
      final var type = (DeclaredType) held.asType();
      if (!type.getTypeArguments().isEmpty()) return null;
      if (((TypeElement) type.asElement()).getTypeParameters().isEmpty()) return null;
      final var types = env.getTypeUtils();
      final var members = ElementFilter.methodsIn(env.getElementUtils().getAllMembers((TypeElement) type.asElement()));
      for (final var direction : List.of("forward", "backward")) {
        final var takes = direction.equals("forward") ? src.type() : tgt.type();
        final var gives = direction.equals("forward") ? tgt.type() : src.type();
        ExecutableType misfit = null;
        var fits = false;
        for (final var method : members) {
          if (!method.getSimpleName().contentEquals(direction) || method.getParameters().size() != 1) continue;
          if (method.getModifiers().contains(Modifier.STATIC)) continue;
          final var erased = (ExecutableType) types.asMemberOf(type, method);
          if (
            types.isAssignable(takes, erased.getParameterTypes().getFirst()) &&
            types.isAssignable(erased.getReturnType(), gives)
          ) {
            fits = true;
          } else if (misfit == null) {
            misfit = erased;
          }
        }
        if (fits || misfit == null) continue;
        return (
          held.getSimpleName() +
          " holds a raw " +
          type.asElement().getSimpleName() +
          ", whose " +
          direction +
          " is (" +
          misfit.getParameterTypes().getFirst() +
          ") -> " +
          misfit.getReturnType() +
          ", which does not carry " +
          takes +
          " -> " +
          gives +
          "; declare the field with its type arguments"
        );
      }
      return null;
    }

    /**
     * A {@code toOrElse} or {@code toOrElseGet} row: forward writes the fallback where the source
     * value is null, or where the row's predicate, tested only on a value that is not null, accepts
     * it, and the value itself otherwise; backward writes the target value back as it is.
     */
    private Refused orElse(final MethodInvocationTree row, final String kind) {
      final var args = row.getArguments();
      final var src = accessor(args.get(0), source);
      if (src instanceof Refused refused) return refused;
      final var tgt = accessor(args.get(1), target);
      if (tgt instanceof Refused refused) return refused;
      final var s = (Accessor) src;
      final var t = (Accessor) tgt;
      final String fallback;
      if (kind.equals("toOrElse")) {
        final var value = constantText(args.get(2), t);
        if (value instanceof Refused refused) return refused;
        fallback = (String) value;
      } else {
        final var supplier = call(args.get(2), null, 0);
        if (supplier instanceof Refused refused) return refused;
        final var refusedType = returnFits(args.get(2), ((Call) supplier).method(), t);
        if (refusedType != null) return refusedType;
        fallback = ((Call) supplier).expression();
      }
      final var refusal = write(row, s.property(), t.property(), row);
      if (refusal != null) return refusal;
      if (transforms.containsKey(s.property())) {
        return new Refused(row, "a @Bridge mapper converts one source property through one row");
      }
      final var unnamed = unnameable(s, t);
      if (unnamed != null) return unnamed;
      final String missing;
      if (args.size() == 4) {
        final var predicate = predicateValue(args.get(3));
        if (predicate instanceof Refused refused) return refused;
        missing = "v == null || " + ((Gate) predicate).test(s.type().toString(), "v");
      } else {
        missing = "v == null";
      }
      final var name = bridgeName + camel(s.property()) + "Fn";
      transforms.put(s.property(), qualified(name));
      classes.add(bridgeFn(name, s.type(), t.type(), missing + " ? " + fallback + " : v", "v"));
      rowKinds.add("TypedTransformTo");
      rowAccessors.add(s.method() + ">" + t.method());
      return null;
    }

    private Refused via(final MethodInvocationTree row) {
      final var args = row.getArguments();
      final var src = accessor(args.get(0), source);
      if (src instanceof Refused refused) return refused;
      final var tgt = accessor(args.get(1), target);
      if (tgt instanceof Refused refused) return refused;
      if (args.size() == 4) return viaMethods(row, (Accessor) src, (Accessor) tgt);
      final var named = classLiteral(unit, args.get(2));
      if (named != null) return viaClass(row, (Accessor) src, (Accessor) tgt, named);
      final var mapper = elementAt(unit, args.get(2));
      if (
        !(args.get(2) instanceof IdentifierTree || args.get(2) instanceof MemberSelectTree) ||
        !(mapper instanceof VariableElement mapperField) ||
        mapperField.getKind() != ElementKind.FIELD ||
        !annotatedBridge(mapperField)
      ) {
        return new Refused(
          args.get(2),
          "via(...) in a @Bridge mapper names another @Bridge mapper field, whose generated bridge the" +
            " generated bridge calls, a class's static forward and backward methods, as Hw::forward," +
            " Hw::backward, or the class itself, as Hw.class"
        );
      }
      final var s = ((Accessor) src).property();
      if (strict && oneWayField(mapperField)) return new Refused(
        args.get(2),
        PairingMessages.viaOneWayInTwoWay(simple(source), simple(target), s)
      );
      final var refusal = write(row, s, ((Accessor) tgt).property(), mapperField);
      if (refusal != null) return refusal;
      final var owner = (TypeElement) mapperField.getEnclosingElement();
      final var ownerPkg = env.getElementUtils().getPackageOf(owner).getQualifiedName().toString();
      final var viaName = bridgeSimpleName(mapperField);
      if (viaName == null) {
        return new Refused(
          args.get(2),
          "via(...) names " +
            owner.getSimpleName() +
            "." +
            mapperField.getSimpleName() +
            ", whose type does not name its pair; declare it as " +
            (strict ? "TwoWayMapper" : "Mapper") +
            "<Source, Target>"
        );
      }
      final var via = (ownerPkg.isEmpty() ? "" : ownerPkg + ".") + viaName;
      if (!viaMappers.containsKey(s)) viaMappers.put(s, via);
      if (env.getElementUtils().getTypeElement(via) == null) {
        if (trees.getTree(mapperField) == null) {
          return new Refused(
            args.get(2),
            "via(...) names " +
              owner.getSimpleName() +
              "." +
              mapperField.getSimpleName() +
              ", whose generated bridge " +
              via +
              " is not on the class path; run the annotation processor where that field is compiled"
          );
        }
        awaits.add(via);
      }
      rowKinds.add("Via");
      rowAccessors.add(((Accessor) src).method() + ">" + ((Accessor) tgt).method());
      return null;
    }

    /**
     * A {@code via} row naming a class written by hand, whose static methods the bridge chooses for
     * the property's types, converting the whole property or each element of a container.
     */
    private Refused viaClass(
      final MethodInvocationTree row,
      final Accessor src,
      final Accessor tgt,
      final TypeElement named
    ) {
      final var refusal = write(row, src.property(), tgt.property(), named);
      if (refusal != null) return refusal;
      if (!viaMappers.containsKey(src.property())) viaMappers.put(src.property(), named.getQualifiedName().toString());
      rowKinds.add("ViaClass");
      rowAccessors.add(src.method() + ">" + tgt.method());
      return null;
    }

    /**
     * A {@code via} row converting through two methods: the static {@code forward} and {@code
     * backward} of one class, which compiles as the row naming that class does, so the bridge calls
     * them on the whole property or on each element of a container, as the class's methods take.
     */
    private Refused viaMethods(final MethodInvocationTree row, final Accessor src, final Accessor tgt) {
      final var args = row.getArguments();
      final var forward = call(args.get(2), "v", 1);
      if (forward instanceof Refused refused) return refused;
      final var backward = call(args.get(3), "v", 1);
      if (backward instanceof Refused refused) return refused;
      final var f = ((Call) forward).method();
      final var b = ((Call) backward).method();
      final var owner = (TypeElement) f.getEnclosingElement();
      if (
        !f.getModifiers().contains(Modifier.STATIC) ||
        !b.getModifiers().contains(Modifier.STATIC) ||
        !f.getSimpleName().contentEquals("forward") ||
        !b.getSimpleName().contentEquals("backward") ||
        !b.getEnclosingElement().equals(owner)
      ) {
        return new Refused(
          f.getSimpleName().contentEquals("forward") && f.getModifiers().contains(Modifier.STATIC)
            ? args.get(3)
            : args.get(2),
          "via(...) with two methods in a @Bridge mapper takes the static forward and backward methods of one" +
            " class, as Hw::forward, Hw::backward, which the generated bridge calls on each value"
        );
      }
      final var narrowed = narrowedBy(src, f, b);
      if (narrowed != null) return new Refused(
        args.get(3),
        "In the rows of @Bridge field " + fieldName + ": " + narrowed
      );
      final var refusal = write(row, src.property(), tgt.property(), owner);
      if (refusal != null) return refusal;
      if (!viaMappers.containsKey(src.property())) viaMappers.put(src.property(), owner.getQualifiedName().toString());
      rowKinds.add("ViaMethods");
      rowAccessors.add(src.method() + ">" + tgt.method());
      return null;
    }

    /**
     * The refusal of a via row of two methods whose {@code backward} returns a class narrower than
     * what {@code src} holds, or null. The compiler types {@code forward} as taking what {@code
     * backward} returns, and the lambda it builds casts each value to that class, so the row is
     * refused where neither the property's elements nor the property are one, in the words the
     * runtime path refuses with. A {@code forward} whose own parameter admits neither is left to
     * the bridge's refusal of a class that never fits.
     */
    private String narrowedBy(final Accessor src, final ExecutableElement forward, final ExecutableElement backward) {
      final var types = env.getTypeUtils();
      final var takes = boxedErasure(backward.getReturnType());
      final var declared = boxedErasure(forward.getParameters().getFirst().asType());
      final var property = boxedErasure(src.type());
      final var element = elementOf(src.type());
      if (element != null && types.isAssignable(element, takes)) return null;
      if (types.isAssignable(property, takes)) return null;
      final var forElement = element != null && types.isAssignable(element, declared);
      if (!forElement && !types.isAssignable(property, declared)) return null;
      return PairingMessages.viaMethodsNarrowed(
        simple(source),
        simple(target),
        src.property(),
        simpleNameOf(takes),
        simpleNameOf(forElement ? element : property)
      );
    }

    /** {@code type}'s wrapper class where it is a primitive, and its erasure otherwise. */
    private TypeMirror boxedErasure(final TypeMirror type) {
      final var types = env.getTypeUtils();
      return type.getKind().isPrimitive() ? types.boxedClass((PrimitiveType) type).asType() : types.erasure(type);
    }

    /**
     * The erased class of the elements of {@code type} when it is a {@code List}, {@code Set} or
     * {@code Optional}, or of its values when it is a {@code Map}, or null.
     */
    private TypeMirror elementOf(final TypeMirror type) {
      if (!(type instanceof DeclaredType declared)) return null;
      final var types = env.getTypeUtils();
      final var elements = env.getElementUtils();
      final var erased = types.erasure(type);
      final int index;
      if (types.isAssignable(erased, types.erasure(elements.getTypeElement("java.util.Map").asType()))) index = 1;
      else if (
        types.isAssignable(erased, types.erasure(elements.getTypeElement("java.util.List").asType())) ||
        types.isAssignable(erased, types.erasure(elements.getTypeElement("java.util.Set").asType())) ||
        types.isAssignable(erased, types.erasure(elements.getTypeElement("java.util.Optional").asType()))
      ) index = 0;
      else return null;
      final var arguments = declared.getTypeArguments();
      if (arguments.size() <= index || !(arguments.get(index) instanceof DeclaredType argument)) return null;
      return types.erasure(argument);
    }

    /** The simple name of the class {@code type} erases to. */
    private String simpleNameOf(final TypeMirror type) {
      final var element = env.getTypeUtils().asElement(type);
      return element == null ? type.toString() : element.getSimpleName().toString();
    }

    /**
     * A {@code drop(Source::property, ...)} row: each source property it names is read by no row,
     * read as a row of its own and refused at its own accessor.
     */
    private Refused drop(final MethodInvocationTree row, final ExecutableElement rowExec) {
      final var args = row.getArguments();
      if (!rowExec.isVarArgs() && args.size() != 1) return new Refused(
        row,
        "drop(...) keyed to a nested pair has no generated form yet"
      );
      for (final var arg : args) {
        final var refused = dropOne(arg, args.size() == 1 ? row : arg);
        if (refused != null) return refused;
      }
      return null;
    }

    /** The {@code drop} of the property {@code arg} names, refused at {@code at}. */
    private Refused dropOne(final ExpressionTree arg, final Tree at) {
      final var src = accessor(arg, source);
      if (src instanceof Refused refused) return refused;
      final var property = ((Accessor) src).property();
      final var claimed = sourceWrites.drop(property);
      if (claimed != null) return new Refused(at, claimed);
      if (!drops.add(property)) {
        return new Refused(
          at,
          "drop(...) of '" + property + "', which this mapper drops already; a property is dropped once"
        );
      }
      rowKinds.add("Drop");
      rowAccessors.add(((Accessor) src).method() + ">");
      return null;
    }

    private Refused filled(final MethodInvocationTree row, final boolean constant) {
      final var args = row.getArguments();
      final var tgt = accessor(args.get(0), target);
      if (tgt instanceof Refused refused) return refused;
      final var t = (Accessor) tgt;
      final String value;
      if (constant) {
        final var text = constantText(args.get(1), t);
        if (text instanceof Refused refused) return refused;
        value = (String) text;
      } else {
        final var held = heldSupplier(args.get(1), t);
        if (held instanceof Refused refused) return refused;
        if (held instanceof String read) {
          value = read;
        } else {
          final var rowExec = (ExecutableElement) elementAt(unit, row.getMethodSelect());
          if (ComputeForms.FRESH_FQN.equals(ComputeForms.computeForm(rowExec))) {
            final var bothForms = ComputeForms.sourceFormRefusal(
              trees,
              env.getTypeUtils(),
              env.getElementUtils(),
              unit,
              args.get(1),
              source,
              target,
              t.property()
            );
            if (bothForms != null) return new Refused(args.get(1), bothForms);
          }
          final var supplier = call(args.get(1), null, 0);
          if (supplier instanceof Refused refused) return refused;
          final var refusedType = returnFits(args.get(1), ((Call) supplier).method(), t);
          if (refusedType != null) return refusedType;
          value = ((Call) supplier).expression();
        }
      }
      if (!writes(row, t.property()) || computes.containsKey(t.property())) {
        return new Refused(row, PairingMessages.duplicateTargetRow(simple(source), simple(target), t.property()));
      }
      final var filledAs = nameable(t.type()) ? t.type() : suppliedType(args.get(1), constant);
      if (filledAs == null || !nameable(filledAs)) return unnameable(t);
      final var name = bridgeName + camel(t.property()) + (constant ? "Constant" : "Compute");
      computes.put(t.property(), qualified(name));
      lastFilled = t.property();
      classes.add(supplier(name, filledAs, value));
      rowKinds.add(constant ? "Constant" : "Compute");
      rowAccessors.add(">");
      return null;
    }

    /**
     * The class a constant or compute row's value is, which the class the processor writes for the
     * row supplies where the property's own type has no name it can use, as a type variable: the
     * value's own type for a constant, and what the supplier gives for a compute row; null for a
     * null constant, which has no class.
     */
    private TypeMirror suppliedType(final ExpressionTree arg, final boolean constant) {
      final var types = env.getTypeUtils();
      final TypeMirror given;
      if (constant) {
        given = trees.getTypeMirror(TreePath.getPath(unit, arg));
      } else if (elementAt(unit, arg) instanceof VariableElement held) {
        // The field holding the supplier, which the row was read through.
        final var get = env
          .getElementUtils()
          .getTypeElement("java.util.function.Supplier")
          .getEnclosedElements()
          .stream()
          .filter(e -> e.getKind() == ElementKind.METHOD && e.getSimpleName().contentEquals("get"))
          .findFirst()
          .orElseThrow();
        given = ((ExecutableType) types.asMemberOf((DeclaredType) held.asType(), get)).getReturnType();
      } else {
        // The method reference the row was read through.
        final var method = (ExecutableElement) elementAt(unit, arg);
        given =
          method.getKind() == ElementKind.CONSTRUCTOR ? method.getEnclosingElement().asType() : method.getReturnType();
      }
      if (given.getKind() == TypeKind.NULL) return null;
      return given.getKind().isPrimitive() ? types.boxedClass((PrimitiveType) given).asType() : given;
    }

    /**
     * The expression a {@code compute} row reads its value with when its supplier is a {@code
     * static final} field, {@code Clock.NOW} or {@code NOW}: a call of that field's {@code get()},
     * which a generated class makes, as the runtime path calls the same instance. The refusal where
     * the field is not static and final, the generated bridge cannot reach it, or its supplier
     * gives a value the target's property does not hold; null where {@code arg} names no field.
     */
    private Object heldSupplier(final ExpressionTree arg, final Accessor into) {
      if (!(arg instanceof IdentifierTree || arg instanceof MemberSelectTree)) return null;
      if (!(elementAt(unit, arg) instanceof VariableElement held) || held.getKind() != ElementKind.FIELD) return null;
      if (!held.getModifiers().contains(Modifier.STATIC) || !held.getModifiers().contains(Modifier.FINAL)) {
        return new Refused(
          arg,
          "a @Bridge mapper computes a value from a supplier the generated bridge can name: a method" +
            " reference (Clock::now), or a static final field holding the supplier; " +
            held.getSimpleName() +
            " is not static and final"
        );
      }
      final var owner = (TypeElement) held.getEnclosingElement();
      if (!reachable(held, owner)) return new Refused(arg, unreachable(owner, held.getSimpleName()));
      final var types = env.getTypeUtils();
      final var get = env
        .getElementUtils()
        .getTypeElement("java.util.function.Supplier")
        .getEnclosedElements()
        .stream()
        .filter(e -> e.getKind() == ElementKind.METHOD && e.getSimpleName().contentEquals("get"))
        .findFirst()
        .orElseThrow();
      final var gives = ((ExecutableType) types.asMemberOf((DeclaredType) held.asType(), get)).getReturnType();
      if (!types.isAssignable(types.erasure(gives), types.erasure(into.type()))) {
        return new Refused(
          arg,
          arg + " gives " + gives + ", which the " + shown(into) + " property '" + into.property() + "' does not hold"
        );
      }
      return owner.getQualifiedName() + "." + held.getSimpleName() + ".get()";
    }

    /**
     * A {@code compute} row filling a target property with what a function makes of the source,
     * written into the bridge as a direct call on {@link #SOURCE}: {@code Names.full(s)} for a
     * static method, {@code s.initials()} for a method of the source or of a type it extends, a
     * constructor call, a call on a {@code static final} field, or {@code apply} on a {@code static
     * final} field holding the function. The row names no source property, so it records no write
     * of one, and the target property it fills counts as written.
     */
    private Refused computedFrom(final Tree row, final List<? extends ExpressionTree> args) {
      final var tgt = accessor(args.get(0), target);
      if (tgt instanceof Refused refused) return refused;
      final var t = (Accessor) tgt;
      final var arg = args.get(1);
      final var held = heldFunction(arg, t);
      if (held instanceof Refused refused) return refused;
      final String called;
      final TypeMirror gives;
      if (held instanceof Held read) {
        called = read.expression();
        gives = read.gives();
      } else {
        final var function = call(arg, SOURCE, 1);
        if (function instanceof Refused refused) return refused;
        final var method = ((Call) function).method();
        final var types = env.getTypeUtils();
        final var functionType = trees.getTypeMirror(TreePath.getPath(unit, arg));
        final var qualifier = elementAt(unit, ((MemberReferenceTree) arg).getQualifierExpression());
        final var unbound =
          ((MemberReferenceTree) arg).getMode() == MemberReferenceTree.ReferenceMode.INVOKE &&
          !method.getModifiers().contains(Modifier.STATIC) &&
          qualifier instanceof TypeElement;
        final var offSource = ComputeForms.offSourceRefusal(
          types,
          functionType,
          method,
          unbound,
          source,
          target,
          t.property()
        );
        if (offSource != null) return new Refused(arg, offSource);
        // A method of a held receiver gives what the receiver's type says it does, which a generic
        // interface such as Function names by a type variable.
        if (method.getKind() == ElementKind.CONSTRUCTOR) {
          gives = method.getEnclosingElement().asType();
        } else if (qualifier instanceof VariableElement receiver) {
          gives = ((ExecutableType) types.asMemberOf((DeclaredType) receiver.asType(), method)).getReturnType();
        } else {
          gives = method.getReturnType();
        }
        if (!types.isAssignable(types.erasure(gives), types.erasure(t.type()))) {
          return new Refused(
            arg,
            arg + " gives " + gives + ", which the " + shown(t) + " property '" + t.property() + "' does not hold"
          );
        }
        called = ((Call) function).expression();
      }
      // A wrapper written into a primitive property takes the primitive's default where it is null,
      // as a conversion's result does on both paths.
      final var into = writtenPrimitive(t);
      final var value =
        into != null && !gives.getKind().isPrimitive()
          ? intoPrimitive(defaulted(called), t, readField(arg, t), into)
          : defaulted(called);
      if (!writes(row, t.property()) || computes.containsKey(t.property())) {
        return new Refused(row, PairingMessages.duplicateTargetRow(simple(source), simple(target), t.property()));
      }
      computedFrom.put(t.property(), value);
      places.put(t.property(), ChainWording.setWord(simple(target), t.method()));
      lastFilled = t.property();
      rowKinds.add("ComputeFromSource");
      rowAccessors.add(">");
      return null;
    }

    /**
     * The expression a {@code compute} row reads its value with when its function is a {@code
     * static final} field: a call of that field's {@code apply} on {@link #SOURCE}, with what it
     * gives. The refusal where the field is not static and final, the generated bridge cannot reach
     * it, its function does not take the source, or it gives a value the target's property does not
     * hold; null where {@code arg} names no field.
     */
    private Object heldFunction(final ExpressionTree arg, final Accessor into) {
      if (!(arg instanceof IdentifierTree || arg instanceof MemberSelectTree)) return null;
      if (!(elementAt(unit, arg) instanceof VariableElement held) || held.getKind() != ElementKind.FIELD) return null;
      if (!held.getModifiers().contains(Modifier.STATIC) || !held.getModifiers().contains(Modifier.FINAL)) {
        return new Refused(
          arg,
          "a @Bridge mapper computes a value from a function the generated bridge can name: a method" +
            " reference (Names::full), or a static final field holding the function; " +
            held.getSimpleName() +
            " is not static and final"
        );
      }
      final var owner = (TypeElement) held.getEnclosingElement();
      if (!reachable(held, owner)) return new Refused(arg, unreachable(owner, held.getSimpleName()));
      final var types = env.getTypeUtils();
      final var apply = env
        .getElementUtils()
        .getTypeElement("java.util.function.Function")
        .getEnclosedElements()
        .stream()
        .filter(e -> e.getKind() == ElementKind.METHOD && e.getSimpleName().contentEquals("apply"))
        .findFirst()
        .orElseThrow();
      final var typed = (ExecutableType) types.asMemberOf((DeclaredType) held.asType(), apply);
      final var takes = types.erasure(typed.getParameterTypes().get(0));
      if (!types.isAssignable(types.erasure(source.asType()), takes)) {
        return new Refused(
          arg,
          PairingMessages.computeFunctionOffSource(
            simple(source),
            simple(target),
            into.property(),
            heldName(held, takes),
            ComputeForms.shownName(types, takes)
          )
        );
      }
      final var gives = typed.getReturnType();
      if (!types.isAssignable(types.erasure(gives), types.erasure(into.type()))) {
        return new Refused(
          arg,
          arg + " gives " + gives + ", which the " + shown(into) + " property '" + into.property() + "' does not hold"
        );
      }
      return new Held(owner.getQualifiedName() + "." + held.getSimpleName() + ".apply(" + SOURCE + ")", gives);
    }

    /**
     * How a message names the function {@code held} holds, as the runtime path names it from the
     * function itself: "a lambda" for a lambda, the reference for a method reference written as the
     * field's initializer in this compilation, where {@code takes} is the class it takes, and the
     * field otherwise.
     */
    private String heldName(final VariableElement held, final TypeMirror takes) {
      final var path = trees.getPath(held);
      if (path != null && path.getLeaf() instanceof VariableTree variable) {
        final var initializer = variable.getInitializer();
        if (initializer instanceof LambdaExpressionTree) return "a lambda";
        final var heldUnit = path.getCompilationUnit();
        if (
          initializer instanceof MemberReferenceTree reference &&
          elementAt(heldUnit, reference) instanceof ExecutableElement method
        ) {
          final var unbound =
            reference.getMode() == MemberReferenceTree.ReferenceMode.INVOKE &&
            !method.getModifiers().contains(Modifier.STATIC) &&
            elementAt(heldUnit, reference.getQualifierExpression()) instanceof TypeElement;
          return ComputeForms.referenceName(env.getTypeUtils(), method, unbound, takes);
        }
      }
      return ((TypeElement) held.getEnclosingElement()).getSimpleName() + "." + held.getSimpleName();
    }

    /**
     * A {@code writeBean} or {@code writeBeans} hint, which decides how the bridge rebuilds a side
     * of its pair, as {@code @Bridge(writeStrategy = ...)} does for both: {@code writeBean} keyed
     * to the source or the target decides that side, and {@code writeBeans} every side no {@code
     * writeBean} names. A {@code writeBean} keyed to any other class, and a {@code writeBeans}
     * default on a pair whose bridge builds a nested bean pair, would reach a pair the bridge does
     * not rebuild itself, which the generated bridge has no form for; the first is refused here,
     * and the second when the nested pair is planned.
     */
    private Refused hint(final MethodInvocationTree row, final String kind) {
      final var args = row.getArguments();
      final var strategy = strategyOf(args.get(args.size() - 1));
      if (strategy == null) {
        return new Refused(
          args.get(args.size() - 1),
          "a @Bridge mapper compiles a write hint whose strategy is a WriteStrategy constant written in place," +
            " such as SETTERS or WriteStrategy.BUILDER"
        );
      }
      if (kind.equals("writeBeans")) {
        if (defaultStrategy != null) return new Refused(row, PairingMessages.duplicateWriteBeansDefault());
        defaultStrategy = strategy;
        rowKinds.add("DefaultWriteHint");
        return null;
      }
      final var keyed = classLiteral(unit, args.get(0));
      if (keyed == null) {
        return new Refused(args.get(0), "a @Bridge mapper compiles a writeBean hint keyed to a class literal");
      }
      final var binary = env.getElementUtils().getBinaryName(keyed).toString();
      if (keyed.getKind() == ElementKind.RECORD) {
        return new Refused(row, PairingMessages.writeBeanTargetsRecord(binary));
      }
      if (!keyed.equals(source) && !keyed.equals(target)) {
        // A class a path steps through is built with the hint too; any other class is a nested
        // pair the bridge does not build itself, which is refused once every row is read.
        keyedElsewhere.putIfAbsent(
          keyed.getQualifiedName().toString(),
          new Refused(
            row,
            "writeBean(" +
              keyed.getSimpleName() +
              ".class, ...) is keyed to a class other than " +
              simple(source) +
              " and " +
              simple(target) +
              ", a nested pair the generated bridge has no hint for yet; give that pair its own @Bridge field" +
              " with its own writeBean row"
          )
        );
      }
      if (beanStrategies.put(keyed.getQualifiedName().toString(), strategy) != null) {
        return new Refused(row, PairingMessages.duplicateWriteBeanHint(binary));
      }
      rowKinds.add("BeanWriteHint");
      return null;
    }

    /**
     * The name of the {@code WriteStrategy} constant {@code arg} names, directly or through the
     * field of the same name {@code Mapping} declares, or null.
     */
    private String strategyOf(final ExpressionTree arg) {
      if (!(arg instanceof IdentifierTree || arg instanceof MemberSelectTree)) return null;
      if (!(elementAt(unit, arg) instanceof VariableElement constant)) return null;
      // javac typed the argument as a WriteStrategy, so an enum constant here is one of its
      // constants, and a field of Mapping is the constant of its name.
      if (constant.getKind() == ElementKind.ENUM_CONSTANT) return constant.getSimpleName().toString();
      final var holder = constant.getEnclosingElement();
      if (
        constant.getKind() == ElementKind.FIELD &&
        holder instanceof TypeElement mapping &&
        mapping.getQualifiedName().contentEquals(MAPPING_FQN)
      ) {
        return constant.getSimpleName().toString();
      }
      return null;
    }

    /**
     * Records that {@code src} is written into {@code tgt}, refusing a second write into one
     * target, a source property the shared spec refuses to claim twice, and a source written into
     * two targets through different conversions.
     */
    private Refused write(final Tree row, final String src, final String tgt, final Object conversion) {
      if (!writes(row, tgt)) {
        return new Refused(row, PairingMessages.duplicateTargetRow(simple(source), simple(target), tgt));
      }
      final var claimed = sourceWrites.write(src, tgt);
      if (claimed != null) return new Refused(row, claimed);
      if (sourceWrites.fannedOut(src)) {
        fannedOutAt.putIfAbsent(src, row);
        return null;
      }
      final var primary = written.get(src);
      if (primary == null) {
        written.put(src, tgt);
        conversions.put(src, conversion);
        if (!src.equals(tgt)) renames.put(src, tgt);
        return null;
      }
      if (!Objects.equals(conversions.get(src), conversion)) {
        return new Refused(
          row,
          "a @Bridge mapper writes one source property into several targets through one conversion;" +
            " property '" +
            src +
            "' is converted differently for '" +
            tgt +
            "', which the generated bridge has no form for yet"
        );
      }
      // The first target written is the rename the fan-out extends, the property's own name
      // included.
      renames.putIfAbsent(src, primary);
      fanouts.computeIfAbsent(src, unused -> new ArrayList<>()).add(tgt);
      return null;
    }

    private final Map<String, String> written = new LinkedHashMap<>();
    private final Map<String, Object> conversions = new LinkedHashMap<>();

    /** The row that wrote each refused fan-out's second target, in the order they were met. */
    private final Map<String, Tree> fannedOutAt = new LinkedHashMap<>();

    /**
     * The refusal of a source property the rows wrote into more than one target of a mapper that
     * converts both ways, reported at the row giving its second target, once every row is read; or
     * null.
     */
    Refused fanOut() {
      final var refusal = sourceWrites.fanOutRefusal();
      return refusal == null ? null : new Refused(fannedOutAt.values().iterator().next(), refusal);
    }

    private String qualified(final String simple) {
      return pkg.isEmpty() ? simple : pkg + "." + simple;
    }

    /** The accessor a row argument names on {@code side}, or the refusal. */
    private Object accessor(final ExpressionTree arg, final TypeElement side) {
      return accessor(arg, side, (DeclaredType) side.asType());
    }

    /**
     * The accessor a row argument names on {@code side}, read as a member of {@code as}, the type
     * {@code side} is given where the row reads it; or the refusal.
     */
    private Object accessor(final ExpressionTree arg, final TypeElement side, final DeclaredType as) {
      if (!(arg instanceof MemberReferenceTree)) {
        return new Refused(
          arg,
          "a @Bridge mapper compiles a row whose accessors are method references (User::email); a telescope" +
            " path or another expression has no generated form yet"
        );
      }
      final var path = TreePath.getPath(unit, arg);
      if (!(trees.getElement(path) instanceof ExecutableElement accessor)) {
        return new Refused(arg, "the processor cannot resolve this accessor");
      }
      final var declaring = (TypeElement) accessor.getEnclosingElement();
      final var types = env.getTypeUtils();
      if (!types.isSubtype(types.erasure(side.asType()), types.erasure(declaring.asType()))) {
        final var other = side.equals(target) ? source : side.equals(source) ? target : null;
        if (other != null && types.isSubtype(types.erasure(other.asType()), types.erasure(declaring.asType()))) {
          return new Refused(
            arg,
            "this row names " +
              declaring.getSimpleName() +
              "::" +
              accessor.getSimpleName() +
              ", a property of the " +
              (other.equals(source) ? "source " : "target ") +
              other.getSimpleName() +
              ", where it takes a property of the " +
              (side.equals(source) ? "source " : "target ") +
              side.getSimpleName()
          );
        }
        return new Refused(
          arg,
          "this row reads " +
            declaring.getSimpleName() +
            "::" +
            accessor.getSimpleName() +
            ", which is not a property of " +
            side.getSimpleName() +
            "; a row keyed to a nested pair has no generated form yet"
        );
      }
      if (!propertyAccessor(accessor, declaring)) {
        return new Refused(
          arg,
          declaring.getSimpleName() +
            "::" +
            accessor.getSimpleName() +
            " is not the accessor of a property of " +
            side.getSimpleName() +
            "; a row names a record component, or a bean's getX() or isX()"
        );
      }
      // Read as a member of a class the compilation does not have yet, as one a later round writes,
      // the accessor has no method type; the row is read again once the class exists.
      if (!(types.asMemberOf(as, accessor) instanceof ExecutableType declared)) return Refused.javacReports(arg);
      final var read = declared.getReturnType();
      final var type = read.getKind().isPrimitive() ? types.boxedClass((PrimitiveType) read).asType() : read;
      final var method = accessor.getSimpleName().toString();
      return new Accessor(property(method, side), type, read.getKind().isPrimitive(), method, arg);
    }

    /**
     * The Java expression calling the method a reference names, on {@code argument} when the
     * reference takes one ({@code arity} 1), or with none ({@code arity} 0); or the refusal.
     */
    private Object call(final ExpressionTree arg, final String argument, final int arity) {
      if (!(arg instanceof MemberReferenceTree reference)) {
        return new Refused(
          arg,
          "a @Bridge mapper compiles a converter or supplier written as a method reference" +
            " (Conversions::trim, String::strip, UserId::new); this argument is not one"
        );
      }
      final var path = TreePath.getPath(unit, arg);
      if (!(trees.getElement(path) instanceof ExecutableElement method)) {
        return new Refused(arg, "the processor cannot resolve this method reference");
      }
      final var qualifier = reference.getQualifierExpression();
      final var qualifierElement = elementAt(unit, qualifier);
      final var params = method.getParameters().size();
      final var owner = (TypeElement) method.getEnclosingElement();
      final String text;
      if (reference.getMode() == MemberReferenceTree.ReferenceMode.NEW) {
        if (params != arity) return new Refused(
          arg,
          "this constructor reference does not take " + arity + " argument(s)"
        );
        final var generic = !owner.getTypeParameters().isEmpty();
        text = "new " + owner.getQualifiedName() + (generic ? "<>" : "") + "(" + (arity == 1 ? argument : "") + ")";
      } else if (method.getModifiers().contains(Modifier.STATIC)) {
        if (params != arity) return new Refused(arg, "this static method does not take " + arity + " argument(s)");
        text = owner.getQualifiedName() + "." + method.getSimpleName() + "(" + (arity == 1 ? argument : "") + ")";
      } else if (qualifierElement instanceof TypeElement) {
        if (arity != 1 || params != 0) {
          return new Refused(arg, "this instance method reference does not convert one value");
        }
        text = argument + "." + method.getSimpleName() + "()";
      } else if (
        qualifierElement instanceof VariableElement held &&
        held.getKind() == ElementKind.FIELD &&
        held.getModifiers().contains(Modifier.STATIC) &&
        held.getModifiers().contains(Modifier.FINAL)
      ) {
        if (params != arity) return new Refused(arg, "this method does not take " + arity + " argument(s)");
        final var heldOwner = (TypeElement) held.getEnclosingElement();
        text =
          heldOwner.getQualifiedName() +
          "." +
          held.getSimpleName() +
          "." +
          method.getSimpleName() +
          "(" +
          (arity == 1 ? argument : "") +
          ")";
        if (!reachable(held, heldOwner)) return new Refused(arg, unreachable(heldOwner, held.getSimpleName()));
      } else {
        return new Refused(
          arg,
          "a method reference on " +
            qualifier +
            " has a receiver the generated bridge cannot name; reference a static method, an unbound" +
            " instance method, a constructor, or a method of a static final field"
        );
      }
      if (!reachable(method, owner)) return new Refused(arg, unreachable(owner, method.getSimpleName()));
      return new Call(text, method);
    }

    /**
     * The Java source of a constant row's value, written into the property {@code into}, or the
     * refusal: a value that is not a literal, a literal cast to a primitive type, or an enum
     * constant, a {@code null} for a primitive property, or a value whose type the property does
     * not hold. A {@code short} or {@code byte} value is written as a cast literal, since Java
     * converts no {@code int} literal to {@code Short} or {@code Byte} in a method's argument.
     */
    private Object constantText(final ExpressionTree arg, final Accessor into) {
      final String text;
      if (arg instanceof LiteralTree literal && literal.getKind() == Tree.Kind.NULL_LITERAL) {
        if (into.primitive()) {
          return new Refused(
            arg,
            "the value null cannot be written into the property '" +
              into.property() +
              "', which holds a primitive; write a value of its type"
          );
        }
        return "null";
      } else if (arg instanceof LiteralTree literal) {
        text = literal.toString();
      } else if (
        arg instanceof UnaryTree unary &&
        unary.getKind() == Tree.Kind.UNARY_MINUS &&
        unary.getExpression() instanceof LiteralTree
      ) {
        text = "(" + unary + ")";
      } else if (
        arg instanceof TypeCastTree cast &&
        cast.getType() instanceof PrimitiveTypeTree &&
        (cast.getExpression() instanceof LiteralTree ||
          (cast.getExpression() instanceof UnaryTree negated &&
            negated.getKind() == Tree.Kind.UNARY_MINUS &&
            negated.getExpression() instanceof LiteralTree))
      ) {
        text = "(" + cast + ")";
      } else if (
        (arg instanceof IdentifierTree || arg instanceof MemberSelectTree) &&
        elementAt(unit, arg) instanceof VariableElement constant &&
        constant.getKind() == ElementKind.ENUM_CONSTANT
      ) {
        text = ((TypeElement) constant.getEnclosingElement()).getQualifiedName() + "." + constant.getSimpleName();
      } else {
        return new Refused(
          arg,
          "a value in a @Bridge mapper must be a literal or an enum constant, which the generated bridge" +
            " writes in place"
        );
      }
      // A property typed by its class's variable holds whatever the variable's bound holds; the
      // class written for the row then supplies the value as its own class.
      final var types = env.getTypeUtils();
      final var holds = nameable(into.type()) ? into.type() : types.erasure(into.type());
      final var valueType = trees.getTypeMirror(TreePath.getPath(unit, arg));
      if (!types.isAssignable(valueType, holds)) {
        return new Refused(
          arg,
          "the value " +
            arg +
            " is " +
            valueType +
            ", which the " +
            shown(into) +
            " property '" +
            into.property() +
            "' does not hold; write it as " +
            withArticle(shown(into)) +
            " value"
        );
      }
      return text;
    }

    /** {@code type} as a refusal names it after "a", or "an" before a vowel: "an int", "a long". */
    private static String withArticle(final TypeMirror type) {
      final var name = type.toString();
      return ("aeiouAEIOU".indexOf(name.charAt(0)) >= 0 ? "an " : "a ") + name;
    }

    /** The type a refusal names {@code into}'s property by: the primitive, where it holds one. */
    private TypeMirror shown(final Accessor into) {
      return into.primitive() ? env.getTypeUtils().unboxedType(into.type()) : into.type();
    }

    /** The refusal of a supplier whose result the property {@code into} does not hold, or null. */
    private Refused returnFits(final ExpressionTree arg, final ExecutableElement method, final Accessor into) {
      final var types = env.getTypeUtils();
      final var gives =
        method.getKind() == ElementKind.CONSTRUCTOR ? method.getEnclosingElement().asType() : method.getReturnType();
      if (types.isAssignable(types.erasure(gives), types.erasure(into.type()))) return null;
      return new Refused(
        arg,
        arg + " gives " + gives + ", which the " + shown(into) + " property '" + into.property() + "' does not hold"
      );
    }

    /**
     * Why a {@code BridgeFn} class a row names cannot be built from the generated bridge, or null
     * when it can: it is top-level, concrete, a {@code BridgeFn}, and has a no-argument constructor
     * the bridge's package can call.
     */
    private String unbuildable(final TypeElement named) {
      final var types = env.getTypeUtils();
      final var bridgeFn = env.getElementUtils().getTypeElement("io.github.eschizoid.telescope.conversion.BridgeFn");
      final var fix = "; declare it as a public top-level class with a public no-argument constructor";
      if (named.getNestingKind() != NestingKind.TOP_LEVEL || !reachable(named, named)) {
        return named.getSimpleName() + " cannot be built from the generated bridge in package '" + pkg + "'" + fix;
      }
      if (named.getKind() != ElementKind.CLASS || named.getModifiers().contains(Modifier.ABSTRACT)) {
        return named.getSimpleName() + " is abstract or not a class, so the generated bridge cannot build it" + fix;
      }
      if (bridgeFn != null && !types.isAssignable(types.erasure(named.asType()), types.erasure(bridgeFn.asType()))) {
        return named.getSimpleName() + " is not a BridgeFn, which a two-way conversion row takes";
      }
      final var constructors = ElementFilter.constructorsIn(named.getEnclosedElements());
      for (final var constructor : constructors) {
        if (constructor.getParameters().isEmpty() && reachable(constructor, named)) return null;
      }
      return named.getSimpleName() + " has no no-argument constructor the generated bridge can call" + fix;
    }

    /**
     * Whether code in the bridge's package can name {@code member} of {@code owner}: neither it nor
     * any class enclosing it is private, and each is public or in that package.
     */
    private boolean reachable(final Element member, final TypeElement owner) {
      final var samePackage = env.getElementUtils().getPackageOf(owner).getQualifiedName().contentEquals(pkg);
      for (Element at = member; at != null && at.getKind() != ElementKind.PACKAGE; at = at.getEnclosingElement()) {
        if (at.getModifiers().contains(Modifier.PRIVATE)) return false;
        if (!at.getModifiers().contains(Modifier.PUBLIC) && !samePackage) return false;
        if (at == owner && owner.getNestingKind() == NestingKind.TOP_LEVEL) break;
      }
      return true;
    }

    private String unreachable(final TypeElement owner, final CharSequence member) {
      return (
        owner.getSimpleName() +
        "." +
        member +
        " cannot be called from the generated bridge in package '" +
        pkg +
        "'; make it public, or move it into that package"
      );
    }

    private GeneratedClass bridgeFn(
      final String name,
      final TypeMirror from,
      final TypeMirror to,
      final String forward,
      final String backward
    ) {
      final var fnType = "io.github.eschizoid.telescope.conversion.BridgeFn<" + from + ", " + to + ">";
      final var out = new StringBuilder();
      if (!pkg.isEmpty()) out.append("package ").append(pkg).append(";\n\n");
      out
        .append("/** Generated by telescope-codegen: a conversion a row of ")
        .append(bridgeName)
        .append(" names. */\n")
        .append("public final class ")
        .append(name)
        .append(" implements ")
        .append(fnType)
        .append(" {\n\n")
        .append("  @Override\n  public ")
        .append(to)
        .append(" forward(final ")
        .append(from)
        .append(" v) {\n    return ")
        .append(forward)
        .append(";\n  }\n\n")
        .append("  @Override\n  public ")
        .append(from)
        .append(" backward(final ")
        .append(to)
        .append(" v) {\n");
      if (backward == null) {
        out.append("    throw new UnsupportedOperationException(\"the row converts forward only\");\n");
      } else {
        out.append("    return ").append(backward).append(";\n");
      }
      out.append("  }\n}\n");
      return new GeneratedClass(qualified(name), out.toString());
    }

    private GeneratedClass supplier(final String name, final TypeMirror type, final String value) {
      final var out = new StringBuilder();
      if (!pkg.isEmpty()) out.append("package ").append(pkg).append(";\n\n");
      out
        .append("/** Generated by telescope-codegen: a value a row of ")
        .append(bridgeName)
        .append(" fills the target with. */\n")
        .append("public final class ")
        .append(name)
        .append(" implements java.util.function.Supplier<")
        .append(type)
        .append("> {\n\n")
        .append("  @Override\n  public ")
        .append(type)
        .append(" get() {\n    return ")
        .append(value)
        .append(";\n  }\n}\n");
      return new GeneratedClass(qualified(name), out.toString());
    }

    /**
     * The refusal of a row whose conversion the processor writes as a class of its own, when that
     * class cannot name the type of one of {@code sides}, as a type variable of a generic class; or
     * null.
     */
    private Refused unnameable(final Accessor... sides) {
      for (final var side : sides) {
        if (!nameable(side.type())) {
          return new Refused(
            side.at(),
            "the type " +
              side.type() +
              " this accessor reads has no name the class the processor writes for the row's conversion" +
              " can use; convert it with a BridgeFn class, to(src, tgt, ItsFn.class), instead"
          );
        }
      }
      return null;
    }

    /**
     * Whether a class the processor writes can name {@code type}: a primitive, an array of a type
     * it can name, or a declared type whose every type argument it can name, a wildcard argument
     * included where its bound has a name. A type variable has none outside its declaration.
     */
    private boolean nameable(final TypeMirror type) {
      if (type.getKind() == TypeKind.ARRAY) return nameable(((ArrayType) type).getComponentType());
      if (type instanceof WildcardType wildcard) {
        final var bound = wildcard.getExtendsBound() != null ? wildcard.getExtendsBound() : wildcard.getSuperBound();
        return bound == null || nameable(bound);
      }
      if (type instanceof DeclaredType declared) {
        for (final var argument : declared.getTypeArguments()) if (!nameable(argument)) return false;
        return true;
      }
      return type.getKind().isPrimitive();
    }
  }

  /**
   * A property a row's method reference reads: its name, its type, boxed where the accessor returns
   * a primitive, which {@code primitive} says, the accessor's name, and the reference itself.
   */
  private record Accessor(String property, TypeMirror type, boolean primitive, String method, Tree at) {}

  /**
   * Whether {@code accessor} of {@code declaring} reads a property: a record's component accessor,
   * or a bean getter ({@code getX()}, or {@code isX()} returning a boolean) that no class but
   * {@code Object} declares.
   */
  private static boolean propertyAccessor(final ExecutableElement accessor, final TypeElement declaring) {
    if (!accessor.getParameters().isEmpty() || accessor.getModifiers().contains(Modifier.STATIC)) return false;
    if (accessor.getReturnType().getKind() == TypeKind.VOID) return false;
    final var name = accessor.getSimpleName().toString();
    if (declaring.getKind() == ElementKind.RECORD) {
      for (final var component : declaring.getRecordComponents()) {
        if (component.getSimpleName().contentEquals(name)) return true;
      }
      return false;
    }
    if (declaring.getQualifiedName().contentEquals("java.lang.Object")) return false;
    if (name.startsWith("get") && name.length() > 3 && Character.isUpperCase(name.charAt(3))) return true;
    return name.startsWith("is") && name.length() > 2 && Character.isUpperCase(name.charAt(2));
  }

  /** The simple name of the method a call selects, whatever qualifies it. */
  private static String selectedName(final MethodInvocationTree call) {
    final var select = call.getMethodSelect();
    if (select instanceof MemberSelectTree member) return member.getIdentifier().toString();
    return select instanceof IdentifierTree name ? name.getName().toString() : "";
  }

  private record Call(String expression, ExecutableElement method) {}

  /**
   * A function a {@code static final} field holds: the call of its {@code apply}, and what it
   * gives.
   */
  private record Held(String expression, TypeMirror gives) {}

  /**
   * {@code text} as a Java string literal, every character outside printable ASCII written as a
   * unicode escape, so the generated source reads the same in any encoding.
   */
  private static String javaLiteral(final String text) {
    final var out = new StringBuilder("\"");
    for (var i = 0; i < text.length(); i++) {
      final var c = text.charAt(i);
      if (c == '"' || c == '\\') {
        out.append('\\').append(c);
      } else if (c < 0x20) {
        // A unicode escape of a line terminator ends the literal, so a control is written in octal.
        out.append(String.format(Locale.ROOT, "\\%03o", (int) c));
      } else if (c > 0x7e) {
        out.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
      } else {
        out.append(c);
      }
    }
    return out.append('"').toString();
  }

  /** The Java literal of the default value of the primitive {@code kind}. */
  private static String primitiveDefault(final TypeKind kind) {
    return switch (kind) {
      case BOOLEAN -> "false";
      case INT -> "0";
      default -> "(" + kind.name().toLowerCase(Locale.ROOT) + ") 0";
    };
  }

  private static String simple(final TypeElement type) {
    return type.getSimpleName().toString();
  }

  private Element elementAt(final CompilationUnitTree unit, final Tree tree) {
    final var path = TreePath.getPath(unit, tree);
    return path == null ? null : trees.getElement(path);
  }

  /** The property an accessor method reads, named as the runtime names it. */
  private static String property(final String method, final TypeElement side) {
    return side.getKind() == ElementKind.RECORD ? method : PropertyNames.property(method);
  }
}
