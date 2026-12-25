package io.github.eschizoid.telescope.codegen;

import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BlockTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TaskEvent;
import com.sun.source.util.TaskListener;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;
import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.internal.pairing.Allocation;
import io.github.eschizoid.telescope.internal.pairing.ApplyWording;
import io.github.eschizoid.telescope.internal.pairing.BeanWriteStrategy;
import io.github.eschizoid.telescope.internal.pairing.ChainRules;
import io.github.eschizoid.telescope.internal.pairing.ChainWording;
import io.github.eschizoid.telescope.internal.pairing.CollectionWrites;
import io.github.eschizoid.telescope.internal.pairing.ContainerAllocation;
import io.github.eschizoid.telescope.internal.pairing.ContainerView;
import io.github.eschizoid.telescope.internal.pairing.EntityFacts;
import io.github.eschizoid.telescope.internal.pairing.FixedFit;
import io.github.eschizoid.telescope.internal.pairing.GeneratedNames;
import io.github.eschizoid.telescope.internal.pairing.GeneratedProperties;
import io.github.eschizoid.telescope.internal.pairing.KeptNames;
import io.github.eschizoid.telescope.internal.pairing.Ordering;
import io.github.eschizoid.telescope.internal.pairing.PairDecision;
import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import io.github.eschizoid.telescope.internal.pairing.PairingRules;
import io.github.eschizoid.telescope.internal.pairing.PropertyNames;
import io.github.eschizoid.telescope.internal.pairing.ReadsAll;
import io.github.eschizoid.telescope.internal.pairing.ReferenceShapes;
import io.github.eschizoid.telescope.internal.pairing.Scalar;
import io.github.eschizoid.telescope.internal.pairing.SetterFit;
import io.github.eschizoid.telescope.internal.pairing.Unpaired;
import io.github.eschizoid.telescope.internal.pairing.VersionChecks;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.annotation.processing.FilerException;
import javax.annotation.processing.ProcessingEnvironment;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedAnnotationTypes;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.ModuleElement;
import javax.lang.model.element.NestingKind;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.TypeParameterElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.ExecutableType;
import javax.lang.model.type.PrimitiveType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.type.WildcardType;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Types;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import javax.tools.StandardLocation;

/**
 * Annotation processor for {@link io.github.eschizoid.telescope.annotations.Bridge}. For each
 * annotated source type (a record or a class), emits a sibling {@code <Source>Bridge} holding a
 * {@code public static final Telescope<Source, Target> BRIDGE}, where {@code Target} is the
 * annotation's {@code value()}.
 *
 * <p>Both sides may be records or POJOs. Each direction reads the opposite side's fields (a record
 * component {@code x()}, or a POJO getter {@code getX()} / {@code isX()}) and rebuilds the near
 * side by an auto-detected strategy: a record via its canonical constructor; a POJO via a static
 * {@code builder()}, then a public constructor whose parameter names match the fields, then a
 * no-arg constructor plus {@code setX} setters. Fields match by name and must form a bijection.
 *
 * <p>Guards (each a compile error): the source must be a top-level record/class; the target must be
 * a top-level record/class; and the two must expose the same field names with a usable strategy.
 *
 * <p><b>Round-deferred emission for Lombok-annotated targets.</b> Lombok installs lazy AST visitors
 * during processor init that patch class declarations on traversal. Those visitors may not have
 * fired by round 1, so a processor that queries {@link
 * javax.lang.model.util.Elements#getAllMembers} for a {@code @Data} class in round 1 may see the
 * un-patched member list (no getters / setters / builder). When this processor detects that the
 * source or target of a {@code @Bridge} pair carries any Lombok-synthesizing annotation (see {@link
 * AbstractTelescopeProcessor#LOMBOK_SYNTHESIZING_ANNOTATIONS}), the pair is held back and emitted
 * only when {@link RoundEnvironment#processingOver} is true — by then Lombok is guaranteed done
 * patching. Pure record/POJO bridges keep the round-1 fast path with zero behavioural change.
 */
// Every type is offered, so a field initialised by a map(...).to(...) chain is found with no
// annotation; the processor claims nothing, so every other processor still sees every annotation.
@SupportedAnnotationTypes("*")
public final class BridgeProcessor extends AbstractTelescopeProcessor {

  /** The shared pairing spec, over the mirror world, consulted for container classification. */
  private PairingRules<TypeMirror> rules;

  /** The shared container allocation rules, over this world's type handles. */
  private ContainerAllocation<TypeMirror> allocation;

  @Override
  public synchronized void init(final ProcessingEnvironment processingEnv) {
    super.init(processingEnv);
    final var props = new MirrorProps(processingEnv.getTypeUtils(), processingEnv.getElementUtils());
    rules = new PairingRules<>(props);
    allocation = new ContainerAllocation<>(props);
    try {
      final var trees = Trees.instance(processingEnv);
      // A class's calls are resolved once javac has attributed it, when each tree carries the
      // method it calls; resolving them during a round would attribute bodies javac attributes
      // again later.
      JavacTask.instance(processingEnv).addTaskListener(
        new TaskListener() {
          @Override
          public void finished(final TaskEvent event) {
            if (event.getKind() == TaskEvent.Kind.ANALYZE && event.getTypeElement() != null) {
              refuseResolvedCalls(trees, event.getTypeElement());
            }
          }
        }
      );
    } catch (final IllegalArgumentException e) {
      // Only javac offers the tree API and its task events; the round's own reading stands alone.
    }
  }

  /**
   * The classes declaring a {@code @Bridge} field whose calls are still to be resolved once javac
   * has attributed them, by qualified name.
   */
  private final Set<String> fieldCarriers = new HashSet<>();

  /**
   * For each top-level class whose {@code @Bridge} fields this round has met, by qualified name,
   * the first class with a supertype the compilation does not have yet that one of them reaches, or
   * empty where none does. Decided once per class each round.
   */
  private final Map<String, Optional<TypeElement>> unwrittenSupertypes = new HashMap<>();

  /**
   * Refuses, in each class declaring a {@code @Bridge} field within {@code analysed}, every call
   * and method reference resolving to a mapper factory the class may not make, other than those the
   * round already refused by name.
   */
  private void refuseResolvedCalls(final Trees trees, final TypeElement analysed) {
    if (fieldCarriers.isEmpty()) return;
    final var rows = new FieldRows(processingEnv, trees).writtenBy(this::writtenParameter);
    for (final var name : List.copyOf(fieldCarriers)) {
      final var carrier = processingEnv.getElementUtils().getTypeElement(name);
      if (carrier == null || !outermost(carrier).equals(outermost(analysed))) continue;
      fieldCarriers.remove(name);
      final var path = trees.getPath(carrier);
      if (path == null) continue;
      final var unit = path.getCompilationUnit();
      for (final var other : rows.unsanctionedResolved(carrier)) {
        final var at = trees.getSourcePositions().getStartPosition(unit, other);
        if (!reportedCalls.add(carrier.getQualifiedName() + "@" + at)) continue;
        trees.printMessage(Diagnostic.Kind.ERROR, unsanctioned(carrier), other, unit);
      }
    }
  }

  private static TypeElement outermost(final TypeElement type) {
    var top = type;
    while (top.getEnclosingElement() instanceof TypeElement enclosing) top = enclosing;
    return top;
  }

  /** The refusal of a mapper {@code carrier}, a class declaring a {@code @Bridge} field, builds. */
  private static String unsanctioned(final TypeElement carrier) {
    return (
      carrier.getSimpleName() +
      " declares a @Bridge field, and the runtime hands a field's bridge to a mapper of its pair this" +
      " class builds, so every mapper the class builds is a static field initialised by" +
      " Telescope.mapper(...), mapperForward(...) or edits(...) written in place, naming its classes as" +
      " literals," +
      " for a pair no @Bridge field of the class declares; build this one in another class"
    );
  }

  /**
   * Public no-arg constructor required by the {@link javax.annotation.processing.Processor} SPI.
   */
  public BridgeProcessor() {
    super();
  }

  private static final String ANNOTATION = "io.github.eschizoid.telescope.annotations.Bridge";
  private static final String BRIDGES_ANNOTATION = "io.github.eschizoid.telescope.annotations.Bridges";
  private static final String BRIDGE_FN_FQN = "io.github.eschizoid.telescope.conversion.BridgeFn";

  // A named field on either side: a record component or a POJO getter-property, with its type.
  private record Field(String name, TypeMirror type) {}

  /**
   * Identity key for a source/target pair. Compared by erasure of the declared types so generic
   * containers like {@code List<Foo>} vs {@code List<Foo>} match across encounters within the same
   * processing run. The lane is the one it is planned in: null for {@code @Bridge} pairs, and for a
   * chain's pair and every pair below it the chain's field, as {@code Carrier#FIELD}, so each chain
   * is planned apart from every other mapper, two chains of one pair included, under names of its
   * own, and no two share a generated class. {@code owned} names the back-reference where a chain's
   * pair is reached as the elements of an owner's collection pointing them back, which the owner
   * fills: such a pair has a bridge apart from the same classes reached any other way, where the
   * back-reference is an ordinary reference.
   */
  private record TypePair(String sourceFq, String targetFq, String lane, String owned) {
    TypePair(final String sourceFq, final String targetFq) {
      this(sourceFq, targetFq, null, null);
    }

    TypePair(final String sourceFq, final String targetFq, final String lane) {
      this(sourceFq, targetFq, lane, null);
    }

    /** The pair of the same classes in the same lane, reached any other way. */
    TypePair plain() {
      return owned == null ? this : new TypePair(sourceFq, targetFq, lane);
    }

    /** Whether the pair is in a chain's lane. */
    boolean chain() {
      return lane != null;
    }
  }

  /** The lane {@link #declaredPairs} keys every chain's pair in, whichever field declares it. */
  private static final String ANY_CHAIN = "";

  /** The lane of the pair being planned, the chain field as {@code Carrier#FIELD}, or null. */
  private String lane;

  /**
   * The back-reference the owner fills where the pair being planned is reached as the elements of
   * its collection, or null.
   */
  private String owned;

  /** Whether the pair being planned is in a chain's lane. */
  private boolean chainLane() {
    return lane != null;
  }

  /** The pair of {@code sourceFq} and {@code targetFq} in the lane being planned. */
  private TypePair lanePair(final String sourceFq, final String targetFq) {
    return new TypePair(sourceFq, targetFq, lane);
  }

  /**
   * The lane of the pair below the source property {@code property} of the pair being planned: the
   * lane of the chain field its words name for it where the pair being planned is a chain's own,
   * since that field's mapper converts it, else the lane being planned.
   */
  private String laneBelow(final String property) {
    if (lane == null || !lane.equals(fieldOrigin)) return lane;
    return ownLanes.getOrDefault(lane, Map.of()).getOrDefault(property, lane);
  }

  /**
   * Whether the chain being planned names a mapper of this compilation for its source property
   * {@code property}, which converts the property whatever its two classes.
   */
  private boolean namedBelow(final String property) {
    return lane != null && lane.equals(fieldOrigin) && ownLanes.getOrDefault(lane, Map.of()).containsKey(property);
  }

  /**
   * What writes {@code property} of {@code to} when a chain builds it: the record component, or the
   * parameter of the constructor, builder member or setter the class is built through, which the
   * runtime path decides a null by; null where the class offers none.
   */
  private TypeMirror writtenParameter(final TypeElement to, final String property) {
    final var rebuild = rebuildFor(to, fieldsOf(to), "AUTO", processingEnv.getElementUtils().getPackageOf(to));
    return switch (rebuild.kind()) {
      case SETTERS -> setterName(to, property) == null ? null : setterChoice(to, property).argument();
      case NONE -> null;
      default -> writeSlotType(to, rebuild, property, null, null);
    };
  }

  /**
   * Whether a chain writes {@code property} of {@code to} as a primitive, and so refuses a null.
   */
  private boolean writesPrimitive(final TypeElement to, final String property) {
    final var parameter = writtenParameter(to, property);
    return parameter != null && parameter.getKind().isPrimitive();
  }

  /**
   * {@code value}, a word's result of a wrapper class written into the primitive {@code property}
   * of {@code owner}, refused where it is null, as the runtime path refuses it: named by the first
   * source property a path reads, or by the level around it.
   */
  private String presentInto(
    final String value,
    final TypeElement owner,
    final String property,
    final TypeMirror primitive
  ) {
    final var field = pathFields.get(property);
    return (
      "io.github.eschizoid.telescope.ChainValues.present(" +
      value +
      ", " +
      literal(owner.getSimpleName() + "." + property) +
      ", " +
      literal(primitive.toString()) +
      ", " +
      (field == null ? "null" : literal(field)) +
      ")"
    );
  }

  /**
   * In a chain's lane, {@code value}, read for {@code property} of {@code owner} with a getter that
   * gives a reference, refused where it is null if what writes it, {@code written}, is a primitive,
   * as the runtime path refuses it; as it is elsewhere, and for a transform's result, which {@link
   * #writtenResult} decides.
   */
  private String boxedIntoPrimitive(
    final String value,
    final TypeMirror gives,
    final TypeMirror written,
    final TypeElement owner,
    final List<Field> fields,
    final String property
  ) {
    if (!chainLane() || gives != null || written == null || !written.getKind().isPrimitive()) return value;
    final var field = fields
      .stream()
      .filter(f -> f.name().equals(property))
      .findFirst()
      .orElse(null);
    if (field == null || field.type().getKind().isPrimitive()) return value;
    return presentInto(value, owner, property, written);
  }

  /** For each target property a path fills, the first source property it reads. */
  private final Map<String, String> pathFields = new HashMap<>();

  /**
   * In a chain's lane, the expression that refuses a null written into {@code property} of {@code
   * owner}, of the primitive type {@code primitive}, read from source property {@code field}, or
   * from a place a level around it names where {@code field} is null, typed as the primitive's
   * wrapper; elsewhere the primitive's default.
   */
  private String nullIntoPrimitive(
    final TypeElement owner,
    final String property,
    final TypeMirror primitive,
    final String field
  ) {
    final var fallback = primitiveDefaultLiteral(primitive.getKind()).orElseThrow();
    if (!chainLane()) return fallback;
    final var boxed = processingEnv.getTypeUtils().boxedClass((PrimitiveType) primitive).getQualifiedName();
    return (
      "io.github.eschizoid.telescope.ChainValues.<" +
      boxed +
      ">needed(" +
      literal(owner.getSimpleName() + "." + property) +
      ", " +
      literal(primitive.toString()) +
      ", " +
      (field == null ? "null" : literal(field)) +
      ")"
    );
  }

  /**
   * For each chain, as {@code Carrier#FIELD}, the lane of the chain field of this compilation its
   * words name for a source property, by the property.
   */
  private final Map<String, Map<String, String>> ownLanes = new HashMap<>();

  // Source FQNs whose @Bridge appears more than once (via @Repeatable). The naming switches to the
  // long form `<Source>To<Target>Bridge` for ALL of their bridges to keep emitted class names
  // unambiguous. Populated in process(), read in generate() / generateSealed().
  private final Set<String> multiTargetSources = new HashSet<>();

  /**
   * The refusal of a {@code writeBeans} default, {@code strategy}, on the pair of {@code source}
   * and {@code target}, where a pair it reaches below the pair rebuilds a bean: the runtime mapper
   * builds every bean it reaches with the default, while the generated bridge hands a nested pair
   * to a bridge of its own, which the default does not reach. Every pair the walked properties lead
   * to is read, whatever plans it: through nested records, the cases of a sealed interface, the
   * elements of a container, and a nested pair a {@code @Bridge} of its own converts, since a
   * mapper given a default walks such a pair too. Null where no such pair is reached.
   */
  private String beanBelowDefault(
    final TypeElement source,
    final TypeElement target,
    final String strategy,
    final List<Field> sourceFields,
    final List<Field> targetFields,
    final Set<String> unwalkedSource,
    final Set<String> unwalkedTarget,
    final Function<String, List<String>> targetsOf
  ) {
    final var visited = new HashSet<String>();
    visited.add(source.getQualifiedName() + "->" + target.getQualifiedName());
    for (final var sf : sourceFields) {
      if (unwalkedSource.contains(sf.name())) continue;
      for (final var name : targetsOf.apply(sf.name())) {
        if (unwalkedTarget.contains(name)) continue;
        final var tf = targetFields
          .stream()
          .filter(f -> f.name().equals(name))
          .findFirst()
          .orElse(null);
        if (tf == null) continue;
        final var reached = beanPairBelow(sf.type(), tf.type(), visited);
        if (reached != null) {
          return (
            "writeBeans(" +
            strategy +
            ") builds every bean the mapper reaches, and the generated bridge builds the nested pair " +
            reached[0].getSimpleName() +
            " -> " +
            reached[1].getSimpleName() +
            " through its own bridge, which the hint does not reach; key the hint to this pair's source or" +
            " target with writeBean(Class, strategy), and give the nested pair its own @Bridge field with its own" +
            " hint"
          );
        }
      }
    }
    return null;
  }

  /**
   * The first pair with a bean side that a value of {@code source} converted into {@code target}
   * reaches, the two themselves included, or null: an array or a container leads to its elements,
   * paired by position, a sealed interface to each of its cases, and a pair of records to each pair
   * of components of one name. {@code visited} holds the pairs already read, which a cycle meets
   * again.
   */
  private TypeElement[] beanPairBelow(final TypeMirror source, final TypeMirror target, final Set<String> visited) {
    if (source instanceof ArrayType sa && target instanceof ArrayType ta) {
      return beanPairBelow(sa.getComponentType(), ta.getComponentType(), visited);
    }
    if (!(source instanceof DeclaredType sd) || !(target instanceof DeclaredType td)) return null;
    final var se = (TypeElement) sd.asElement();
    final var te = (TypeElement) td.asElement();
    if (container(sd) && container(td)) {
      final var sArgs = sd.getTypeArguments();
      final var tArgs = td.getTypeArguments();
      if (sArgs.size() != tArgs.size()) return null;
      for (var i = 0; i < sArgs.size(); i++) {
        final var reached = beanPairBelow(sArgs.get(i), tArgs.get(i), visited);
        if (reached != null) return reached;
      }
      return null;
    }
    if (!se.getPermittedSubclasses().isEmpty() || !te.getPermittedSubclasses().isEmpty()) {
      for (final var sc : casesOf(sd)) {
        for (final var tc : casesOf(td)) {
          final var reached = beanPairBelow(sc, tc, visited);
          if (reached != null) return reached;
        }
      }
      return null;
    }
    if (!isReflectableDeclared(sd) || !isReflectableDeclared(td)) return null;
    if (!visited.add(se.getQualifiedName() + "->" + te.getQualifiedName())) return null;
    if (se.getKind() == ElementKind.CLASS || te.getKind() == ElementKind.CLASS) return new TypeElement[] { se, te };
    final var targetFields = fieldsOf(te);
    for (final var sf : fieldsOf(se)) {
      final var tf = targetFields
        .stream()
        .filter(f -> f.name().equals(sf.name()))
        .findFirst()
        .orElse(null);
      if (tf == null) continue;
      final var reached = beanPairBelow(memberOf(sd, sf.type()), memberOf(td, tf.type()), visited);
      if (reached != null) return reached;
    }
    return null;
  }

  /**
   * Whether {@code type} is a collection, a map or an {@code Optional}, which holds its elements.
   */
  private boolean container(final DeclaredType type) {
    return (
      assignableToRaw(type, "java.util.Collection") ||
      assignableToRaw(type, "java.util.Map") ||
      assignableToRaw(type, "java.util.Optional")
    );
  }

  /** The cases of {@code type}, a sealed class or interface, or {@code type} itself. */
  private List<TypeMirror> casesOf(final DeclaredType type) {
    final var permitted = ((TypeElement) type.asElement()).getPermittedSubclasses();
    return permitted.isEmpty() ? List.of(type) : List.copyOf(permitted);
  }

  /**
   * {@code declared}, the type of a member of {@code owner}, with a variable of the owner's class
   * read as the type {@code owner} gives it, where it gives one.
   */
  private TypeMirror memberOf(final DeclaredType owner, final TypeMirror declared) {
    if (!(declared instanceof TypeVariable variable)) return declared;
    final var parameters = ((TypeElement) owner.asElement()).getTypeParameters();
    final var arguments = owner.getTypeArguments();
    for (var i = 0; i < parameters.size() && i < arguments.size(); i++) {
      if (parameters.get(i).equals(variable.asElement())) return arguments.get(i);
    }
    return declared;
  }

  /**
   * What a pair's bridge is built from: for a {@code @Bridge} field, what its rows say; for a
   * {@code @Bridge} on a class, which has no rows, its write strategy, its leniency and its
   * carrier. One record per pair, so a new setting is a new component rather than another map to
   * clear at the top of each {@link #process(Set, RoundEnvironment)} round.
   *
   * <p>A setting the pair does not use is an empty map or set, {@code AUTO}, or null. {@link
   * #EMPTY} is the value for a pair nothing registered.
   */
  private record BridgeConfig(
    Set<String> drops,
    Map<String, String> renames,
    Map<String, List<String>> renameFanouts,
    Map<String, String> transforms,
    Set<String> forwardOnlyTransforms,
    Map<String, String> viaMappers,
    // How the target is rebuilt on forward, and the source on backward and in patch: AUTO, or a
    // strategy a class-form writeStrategy or a field's writeBean / writeBeans hint names.
    String writeStrategy,
    String sourceWriteStrategy,
    Map<String, String> computes,
    // Per-target-field expression a compute row reading the source fills the field with: a direct
    // call on the forward source, which readForward writes in place of a source read.
    Map<String, String> computedFrom,
    // Per-source-field method name, set when a forward-only converting row names a static method
    // of a top-level class: codegen emits a direct {@code UsingClass.methodName(value)} call
    // instead of instantiating a BridgeFn. The source field also lands in forwardOnlyTransforms
    // whenever this map carries an entry for it.
    Map<String, String> transformMethods,
    // The class declaring the pair, a carrier class or the class holding a @Bridge field, whose
    // package the generated bridge is written into. Null for a @Bridge on the source class, whose
    // bridge takes its package and name from the source.
    String carrierFq,
    // @Bridge(lenient = true), or a field initialised by Telescope.mapperForward: the bijection
    // check is skipped, unmatched target components take their JLS default in the forward
    // direction, and unmatched source components are ignored. The bridge's backward is lossy.
    boolean lenient,
    // The @Bridge field this pair's rows were read from, as declared in the carrier, or null
    // for a @Bridge on a class. A field's bridge is named after the field and registered with
    // its class.
    String declaringField,
    // For a field's bridge, the classes of the rows the runtime builds from the field's call, in
    // order, and the accessors each row names; its provider records both, so a mapper built from
    // other rows is not handed a bridge generated from these.
    List<String> rowKinds,
    List<String> rowAccessors,
    // For a field's bridge, its rows reading the source through a path into a target property, in
    // the order the rows came.
    List<FieldRows.SourcePath> sourcePaths,
    // For a field's bridge, its rows writing a source property into the target through a path, in
    // the order the rows came.
    List<FieldRows.TargetPath> targetPaths,
    // For a field's bridge, its rows reading the source through a path and writing the value into
    // the target through another, in the order the rows came.
    List<FieldRows.PathToPath> pathsToPaths,
    // For a field's bridge, the predicate each when(...) row gates its inner row on: by target
    // property for a constant or compute row, and by the row's place for a path.
    Map<String, FieldRows.Gate> gatedTargets,
    Map<Integer, FieldRows.Gate> gatedPaths,
    // For a field's bridge, the write strategy its writeBean rows name for each class, by
    // qualified name, and the one its writeBeans row names, or null: a path builds an object it
    // steps through by the one its class takes.
    Map<String, String> pathStrategies,
    String pathDefault,
    // For a field's bridge, the property each backReference row names, and the class its getter
    // returns, both by the qualified name of the element class the row is keyed to.
    Map<String, String> backReferences,
    Map<String, String> backReferenceTypes,
    // For a field initialised by Telescope.edits: the bridge converts forward alone, with an into
    // and the sparse writes of an edit mapper, and keeps are the target properties no edit
    // writes.
    boolean edits,
    Set<String> keeps
  ) {
    static final BridgeConfig EMPTY = new BridgeConfig(
      Set.of(),
      Map.of(),
      Map.of(),
      Map.of(),
      Set.of(),
      Map.of(),
      "AUTO",
      "AUTO",
      Map.of(),
      Map.of(),
      Map.of(),
      null,
      false,
      null,
      List.of(),
      List.of(),
      List.of(),
      List.of(),
      List.of(),
      Map.of(),
      Map.of(),
      Map.of(),
      null,
      Map.of(),
      Map.of(),
      false,
      Set.of()
    );

    /**
     * Stands in for the pair a {@code @Bridge} field declares while its rows cannot be read until a
     * later round. It declares the pair and carries the field's class and name, which decide the
     * name its bridge is written under.
     */
    static BridgeConfig placeholder(final TypeElement carrierEl, final String declaringField) {
      return new BridgeConfig(
        Set.of(),
        Map.of(),
        Map.of(),
        Map.of(),
        Set.of(),
        Map.of(),
        "AUTO",
        "AUTO",
        Map.of(),
        Map.of(),
        Map.of(),
        carrierEl.getQualifiedName().toString(),
        false,
        declaringField,
        List.of(),
        List.of(),
        List.of(),
        List.of(),
        List.of(),
        Map.of(),
        Map.of(),
        Map.of(),
        null,
        Map.of(),
        Map.of(),
        false,
        Set.of()
      );
    }
  }

  // One map indexed by TypePair carries every modifier parsed from @Bridge. Replaces ten separate
  // *ByPair fields whose individual clear() calls were a maintenance hazard (forgetting one on a
  // new attribute = cross-round stale state).
  private final Map<TypePair, BridgeConfig> configsByPair = new HashMap<>();

  // Pairs whose source or target carries a Lombok-synthesizing annotation. Their emission waits
  // until processingOver() so Lombok's lazy AST patches have all fired. Top-level deferred pairs
  // carry their full BridgeConfig in deferredConfigs; sub-pairs discovered recursively during the
  // eager drain are added to deferredPairs WITHOUT a deferredConfigs entry (sub-pairs fall back to
  // BridgeConfig.EMPTY at lookup time, same as the auto-recursed case in the eager path).
  private final Set<TypePair> deferredPairs = new LinkedHashSet<>();
  private final Map<TypePair, BridgeConfig> deferredConfigs = new HashMap<>();

  // Sub-pairs that an enclosing lenient @Bridge referenced. A sub-pair carries no BridgeConfig of
  // its own (it falls back to BridgeConfig.EMPTY, which is strict), so without this its bijection
  // check would fail when the nested target has extra fields — even though the lenient parent
  // intends those to default. generate() ORs this into the per-pair lenient flag so leniency
  // propagates to every nested field/container level, matching the runtime mapperForward(...)
  // behaviour. Cleared in processingOver() so a reused processor instance starts clean.
  //
  // Sticky-wins resolution: a sub-bridge class is emitted once per type pair, so if the SAME pair
  // is reached from both a lenient and a strict parent the single emitted sub-bridge is lenient for
  // both. For unmatched nested fields that is the more permissive answer, which is the one the
  // runtime mapper gives at every nested level. For an enum pair below the sub-pair it is not:
  // the lenient sub-bridge converts a target constant with no source counterpart back to null,
  // where the strict parent's runtime mapper refuses the pair. Each strict reference is therefore
  // recorded (strictReferences), and once every parent is known a strict parent of a sub-pair in
  // this set is refused where an enum pair below it converts forward only
  // (refuseStrictReferencesToLenientPairs).
  private final Set<TypePair> lenientPairs = new HashSet<>();

  // Sub-pairs an edit mapper's bridge converts, which write one element into another in place as
  // the edit's own pair does, so a collection of them is merged where a container policy matches
  // its elements. Propagated as leniency is, and cleared with it.
  private final Set<TypePair> editPairs = new HashSet<>();

  // For each pair an edit mapper converts, the @Bridge field of that edit mapper, as its carrier's
  // qualified name and the field: the class whose element pairs convert through their own mappers.
  private final Map<TypePair, String[]> editOwners = new HashMap<>();

  // The owner of the pair being planned, when it is one an edit mapper converts.
  private String[] planningOwner;

  // Whether the pair being planned is an edit mapper's or one of its sub-pairs.
  private boolean planningEdits;

  // For the pair being planned, each source property whose value converts through the edit mapper
  // a @Bridge field declares for its pair, with that field as Class.FIELD.
  private final Map<String, String> elementsThrough = new LinkedHashMap<>();

  // By element pair, the properties of the target's, and of the source's, elements whose type is
  // exactly the class of the owner of a collection a bridge converts them for, where the owner's
  // adder or a declared back-reference sets them: the pointer at the owner, which the element pair
  // asks no counterpart for.
  private final Map<TypePair, Set<String>> pointerTargets = new HashMap<>();
  private final Map<TypePair, Set<String>> pointerSources = new HashMap<>();

  /**
   * The {@code writeBeans} default of each pair a {@code @Bridge} field declares with one. The
   * default reaches every bean the runtime mapper builds, so a nested pair rebuilt through a bean,
   * which the bridge hands to a bridge of its own, is refused rather than built another way.
   */
  private final Map<TypePair, String> writeDefaults = new HashMap<>();

  /**
   * The {@code @Bridge} fields read again next round, as {@code Carrier#FIELD}: their rows name a
   * class this compilation writes, a converter class of their own or another field's bridge, which
   * resolves only once a round has written it.
   */
  private final Set<String> fieldRetries = new LinkedHashSet<>();

  /** The providers of the bridges {@code @Bridge} fields declare, to the class declaring each. */
  private final Map<String, TypeElement> fieldProviders = new LinkedHashMap<>();

  /**
   * The calls refused for a class's {@code @Bridge} fields, as {@code Class@position}, once each.
   */
  private final Set<String> reportedCalls = new HashSet<>();

  /**
   * The references, as a container plan names them, of the generated bridges that convert the
   * elements of a collection, each of which declares the element writes {@code ContainerCopy}
   * takes. A plan naming any other class, a nested helper of its own bridge, hands none.
   */
  private final Set<String> elementBridges = new HashSet<>();

  /**
   * The bridges, by qualified name, of the {@code @Bridge} fields still waiting for the bridges
   * their {@code via} rows call to be written, and those bridges.
   */
  private final Map<String, List<String>> waitingOn = new HashMap<>();

  /**
   * The chain of bridges, by simple name, from {@code own} back to itself through the bridges
   * waiting fields call, or null when there is none.
   */
  private List<String> cycleThrough(final String own) {
    final var path = new ArrayList<String>();
    path.add(own);
    return cycleFrom(own, own, path, new HashSet<>())
      ? path
          .stream()
          .map(n -> n.substring(n.lastIndexOf('.') + 1))
          .toList()
      : null;
  }

  private boolean cycleFrom(final String own, final String at, final List<String> path, final Set<String> visited) {
    for (final var next : waitingOn.getOrDefault(at, List.of())) {
      if (next.equals(own)) {
        path.add(next);
        return true;
      }
      if (!visited.add(next)) continue;
      path.add(next);
      if (cycleFrom(own, next, path, visited)) return true;
      path.removeLast();
    }
    return false;
  }

  /** The {@code @Bridge} fields, as {@code Carrier#FIELD}, whose sides were checked for Lombok. */
  private final Set<String> lombokWaited = new HashSet<>();

  /**
   * The pair of each {@code @Bridge} field whose bridge this compilation writes, by the qualified
   * name of that bridge.
   */
  private final Map<String, TypePair> fieldBridgePairs = new HashMap<>();

  /**
   * The {@code @Bridge} fields of the final round whose rows convert through a bridge no round has
   * written, each with the names of those bridges, refused once every field of the round is read.
   */
  private final Map<VariableElement, List<String>> finalRoundAwaits = new LinkedHashMap<>();

  /** The pairs of the {@code @Bridge} fields no processor read rows from, by their class. */
  private final Map<TypeElement, Set<String>> unreadRows = new LinkedHashMap<>();

  /**
   * The {@code @Bridge} fields a bridge was generated for, as {@code FIELD source -> target
   * provider} lines, by their class.
   */
  private final Map<TypeElement, Set<String>> bridgeFields = new LinkedHashMap<>();

  // Set true around the deferred drain in processingOver() so sub-pair discovery inside
  // generate(...) / generateSealed(...) / planFieldSubBridges(...) / planElementSubBridge(...)
  // doesn't re-defer (we're ALREADY in the final pass — Lombok is patched).
  private boolean inDeferredDrain = false;

  // FQNs of generated <Carrier>BridgeProvider classes. A carrier-form bridge lives in the carrier's
  // package, which the source-keyed runtime probe can't reach — so each is registered as a
  // ServiceLoader provider (written to META-INF/services in processingOver()) for mapperForward's
  // package-agnostic registry. Cleared after the write so a reused instance starts clean.
  private final Set<String> bridgeProviders = new LinkedHashSet<>();

  // The rows calling a service of each pair a @Bridge field declares, and the service of each
  // class a row converts through one, by the class's qualified name.
  private final Map<String, List<FieldRows.ServiceUse>> fieldServiceUses = new HashMap<>();
  private final Map<String, String> fieldLabels = new HashMap<>();

  // The bridges of the private @Bridge fields, by qualified name, whose providers cannot read the
  // field and so name no bean for it.
  private final Set<String> privateFieldBridges = new HashSet<>();
  private final Map<String, String> serviceHelpers = new HashMap<>();

  // The services of each bridge whose rows, or the bridges it calls, call one, by the bridge's
  // qualified name, with the needs its BridgeFn lists; kept across rounds, since a bridge written
  // later may call one written earlier.
  private final Map<String, List<ServiceThreading.Service>> serviceBridges = new HashMap<>();
  private final Map<String, List<ServiceThreading.Need>> serviceBridgeNeeds = new HashMap<>();

  // The bridge of every @Bridge field registered, and every bridge already written, by qualified
  // name: a bridge calling a field's bridge not yet written waits for it, since that bridge's
  // services are known only once it and everything it calls are.
  private final Set<String> fieldBridges = new HashSet<>();
  private final Set<String> writtenBridges = new HashSet<>();

  /**
   * A source file held until the end of the round, when the services each bridge takes are known: a
   * bridge, with the pair it converts, or a field bridge's provider, with the bridge it registers
   * and the field.
   */
  private record PendingWrite(
    String qualifiedName,
    String simpleName,
    String text,
    Element origin,
    TypePair pair,
    String providedBridge,
    String fieldName,
    String fieldType,
    String carrier
  ) {}

  private final List<PendingWrite> pendingWrites = new ArrayList<>();

  /** Where a provider's members naming the field, and the services its rows call, go. */
  private static final String SERVICES_MARK = "  //@@SERVICES@@";

  /** The lines around the class a provider writes for a field whose rows call no service. */
  private static final String FIELD_MAPPER_START = "  //@@FIELD_MAPPER_START@@";

  private static final String FIELD_MAPPER_END = "  //@@FIELD_MAPPER_END@@";

  /**
   * Which pair claimed each generated bridge FQN. Auto-derived names are built from the two simple
   * names, so two pairs emitting into the same package from same-simple-named types land on one FQN
   * — the second write is a FilerException reported against whichever file the Filer was given,
   * which need not be one the author annotated. Holding the first claimant lets the clash be
   * reported against the pair that caused it.
   *
   * <p>The sibling case — pairs in different packages deriving the same simple name — yields
   * distinct FQNs, so nothing collides here; it is resolved where the parent references them, in
   * {@link #subBridgeReference}.
   */
  private final Map<String, TypePair> bridgeNameOwner = new HashMap<>();

  /** The types each type can reach through its properties, by qualified name; see reachableFrom. */
  private final Map<String, Set<String>> reachable = new HashMap<>();

  /**
   * The sub-bridges and nested element classes of the pair being planned that take the active path,
   * by the name the bridge calls them by. Filled while the pair is planned, read while it is
   * emitted.
   */
  private final Set<String> threadedRefs = new HashSet<>();

  /**
   * For a pair of sealed interfaces the processor plans a bridge for because a field or element of
   * another bridge holds it, the source of the first such bridge, which a refusal is reported on.
   */
  private final Map<TypePair, TypeElement> sealedSubPairParents = new HashMap<>();

  /**
   * The expression passed as the active path to a call that takes one, or {@code null} while
   * emitting code that passes none. A guarded bridge's {@code forward} and {@code backward} pass
   * their own path; its {@code patch} passes a fresh one per call.
   */
  private String pathArg;

  /**
   * The bridge being emitted, which a constructor argument names to reach its {@code __erased}
   * helper, and whether one did; reset for each bridge.
   */
  private String erasingBridge;

  private boolean erasedArgumentUsed;

  /**
   * The primitives whose wrapper a result of the bridge being emitted is null-coalesced from
   * through its {@code __orElse} helper; reset for each bridge.
   */
  private final Set<TypeKind> orElseKinds = EnumSet.noneOf(TypeKind.class);

  /**
   * Whether a container loop of the bridge being emitted names where an element is when its
   * conversion refuses a value, through the bridge's {@code __located} helper; reset for each
   * bridge.
   */
  private boolean elementsLocated;

  /**
   * Per source property of the bridge being emitted, the check its transform's {@code forward}
   * argument takes before the call, where the transform takes a class narrower than the property's
   * type variable ({@link #readsByCheck}); reset for each bridge.
   */
  private final Map<String, ArgumentCheck> forwardArguments = new HashMap<>();

  /** The same per source property, for its transform's {@code backward}, which reads the target. */
  private final Map<String, ArgumentCheck> backwardArguments = new HashMap<>();

  /**
   * While {@code patch} is emitted, the setter writes of a property whose result a null skips, by
   * source property: written as a statement of their own, since an expression cannot skip a write.
   * Empty otherwise.
   */
  private Map<String, PatchSplit> patchSplits = Map.of();

  /** While {@code patch} is emitted, whether the source is rebuilt through its setters. */
  private boolean patchSetters;

  /** While {@code patch} is emitted, the source it rebuilds. */
  private TypeElement patchOwner;

  /**
   * A setter write {@code patch} splits: {@code guard} is null where the partial slot is, and then
   * {@code base} is written; otherwise {@code partial}, the converted value of type {@code gives},
   * is written unless it is null.
   */
  private record PatchSplit(String guard, String partial, String base, TypeMirror gives) {}

  @Override
  public boolean process(final Set<? extends TypeElement> annotations, final RoundEnvironment roundEnv) {
    final var anno = processingEnv.getElementUtils().getTypeElement(ANNOTATION);
    if (anno == null) return false;
    final var bridgesAnno = processingEnv.getElementUtils().getTypeElement(BRIDGES_ANNOTATION);
    // multiTargetSources and configsByPair accumulate across rounds. Clearing them at the top of
    // every round would wipe state populated in round 1 (when @Bridge elements are visible) before
    // the processingOver() deferred drain can read it, causing deferred sub-pairs to emit with the
    // wrong class name (short form for a source whose multi-target nature was just forgotten).
    // Cross-compilation leak isn't a risk — JSR-269 creates fresh processor instances per
    // compilation. State is reset at processingOver() after the final drain instead.

    final Deque<TypePair> pending = new ArrayDeque<>();
    final Set<TypePair> seen = new HashSet<>();

    // Collect annotated elements from both @Bridge (single use) and @Bridges (the container that
    // javac wraps multiple @Bridge into when the user declares more than one on the same type).
    unwrittenSupertypes.clear();
    final var elements = new LinkedHashSet<Element>(roundEnv.getElementsAnnotatedWith(anno));
    if (bridgesAnno != null) elements.addAll(roundEnv.getElementsAnnotatedWith(bridgesAnno));
    for (final var retried : fieldRetries) {
      final var at = retried.lastIndexOf('#');
      final var owner = processingEnv.getElementUtils().getTypeElement(retried.substring(0, at));
      if (owner == null) continue;
      for (final var member : owner.getEnclosedElements()) {
        if (member.getKind() == ElementKind.FIELD && member.getSimpleName().contentEquals(retried.substring(at + 1))) {
          elements.add(member);
        }
      }
    }
    fieldRetries.clear();
    final var roots = new ArrayList<Element>(roundEnv.getRootElements());
    if (!called) {
      called = true;
      if (firstRoundMissed(roots)) roots.addAll(sourceTypesHeld());
    }
    chainFieldsOf(roots, elements);
    // A step naming a method its class lacks is refused before anything attributes the chain,
    // which would have javac report the name first.
    Trees stepTrees = null;
    try {
      stepTrees = Trees.instance(processingEnv);
    } catch (final IllegalArgumentException e) {
      // Without the javac tree API no chain is read, and javac reports the name.
    }
    for (final var element : stepTrees == null ? List.<Element>of() : elements) {
      if (element.getKind() != ElementKind.FIELD) continue;
      final var owner = (TypeElement) element.getEnclosingElement();
      final var key = owner.getQualifiedName() + "#" + element.getSimpleName();
      if (!chainFields.contains(key) || refusedSteps.contains(key)) continue;
      final var refused = new FieldRows(processingEnv, stepTrees).unknownSteps(
        (VariableElement) element,
        owner.getSimpleName() + "." + element.getSimpleName()
      );
      if (refused == null) continue;
      refusedSteps.add(key);
      errorAt(stepTrees, (VariableElement) element, refused.at(), refused.message());
    }
    for (final var element : elements) {
      if (
        element.getKind() == ElementKind.FIELD &&
        chainFields.contains(
          ((TypeElement) element.getEnclosingElement()).getQualifiedName() + "#" + element.getSimpleName()
        ) &&
        element.asType() instanceof DeclaredType declared &&
        declared.getTypeArguments().size() == 2 &&
        declared.getTypeArguments().get(0) instanceof DeclaredType from &&
        declared.getTypeArguments().get(1) instanceof DeclaredType to
      ) {
        final var known = declaredPairs.computeIfAbsent(
          new TypePair(
            ((TypeElement) from.asElement()).getQualifiedName().toString(),
            ((TypeElement) to.asElement()).getQualifiedName().toString(),
            ANY_CHAIN
          ),
          __ -> new ArrayList<>()
        );
        final var mapperField = new ChainRules.Declared(
          element.getEnclosingElement().getSimpleName() + "." + element.getSimpleName(),
          element.getSimpleName().toString(),
          processingEnv.getElementUtils().getBinaryName((TypeElement) element.getEnclosingElement()).toString()
        );
        if (!known.contains(mapperField)) known.add(mapperField);
        declaredFields.put(mapperField, (VariableElement) element);
      }
    }

    for (final var element : elements) {
      if (element.getKind() == ElementKind.FIELD) {
        registerFieldBridge((VariableElement) element, roundEnv, pending, seen);
        continue;
      }
      final var kind = element.getKind();
      final var isSealedInterface = kind == ElementKind.INTERFACE && element.getModifiers().contains(Modifier.SEALED);
      if (kind != ElementKind.RECORD && kind != ElementKind.CLASS && !isSealedInterface) {
        error(element, "@Bridge is only supported on records, classes, or sealed interfaces");
        continue;
      }
      if (element.getEnclosingElement().getKind() != ElementKind.PACKAGE) {
        error(element, "@Bridge is only supported on top-level types");
        continue;
      }
      final var bridges = collectBridgeAnnotations(element);
      if (bridges.isEmpty()) continue;

      // Carrier-form detection runs once per element, BEFORE the per-Bridge loop, because the
      // multi-target tracking (multiTargetSources) keys on the SOURCE FQN — and the source of a
      // carrier-anchored Bridge is the `source = ...` attribute, not the element itself. The
      // model-anchored form (the legacy path) treats the element as the source.
      if (bridges.size() > 1) multiTargetSources.add(((TypeElement) element).getQualifiedName().toString());

      for (final var bridgeAm : bridges) {
        // Carrier-form: `@Bridge(source = X.class, target = Y.class)` on a third class. The
        // annotated element is the CARRIER (just a package anchor + name); X is the actual source
        // and Y the actual target. Detect carrier form by checking whether `source = ...` is set
        // to anything other than its `Void.class` default sentinel.
        final var rawSource = rawSourceValueFromMirror(bridgeAm);
        final var rawCarrierTarget = rawCarrierTargetFromMirror(bridgeAm);
        final var carrierForm = rawSource != null && !isVoidSentinel(rawSource);

        final TypeElement carrierEl = carrierForm ? (TypeElement) element : null;
        final TypeMirror sourceMirror;
        final TypeMirror targetMirror;
        if (carrierForm) {
          if (rawSource instanceof String fqn) {
            error(
              element,
              "@Bridge source '" +
                fqn +
                "' is not resolvable from this compilation unit — add the dependency, " +
                "or move the carrier class to a module that sees the source type."
            );
            continue;
          }
          sourceMirror = rawSource instanceof TypeMirror sm ? sm : null;
          if (sourceMirror == null || sourceMirror.getKind() != TypeKind.DECLARED) {
            error(element, "@Bridge source must be a class, record, or sealed-interface type");
            continue;
          }
          if (rawCarrierTarget == null || isVoidSentinel(rawCarrierTarget)) {
            error(
              element,
              "@Bridge: source = ... requires target = ... on the same annotation (carrier form" + " needs both sides)."
            );
            continue;
          }
          if (rawCarrierTarget instanceof String tfqn) {
            error(
              element,
              "@Bridge target '" +
                tfqn +
                "' is not resolvable from this compilation unit — add the dependency, " +
                "or move the carrier class to a module that sees the target type."
            );
            continue;
          }
          targetMirror = rawCarrierTarget instanceof TypeMirror ttm ? ttm : null;
          if (targetMirror == null || targetMirror.getKind() != TypeKind.DECLARED) {
            error(element, "@Bridge target must be a class, record, or sealed-interface type");
            continue;
          }
        } else {
          // Model-anchored form — the legacy path. The annotated element IS the source; the target
          // comes from `value = ...`. If a user set neither `value` NOR `source/target`, surface a
          // precise diagnostic instead of silently accepting an empty annotation.
          final var rawValue = rawTargetValueFromMirror(bridgeAm);
          if (rawValue == null || isVoidSentinel(rawValue)) {
            error(
              element,
              "@Bridge requires either value = TargetClass.class (model-anchored form) or " +
                "source = ... + target = ... (carrier form)."
            );
            continue;
          }
          if (rawValue instanceof String fqn) {
            error(
              element,
              "@Bridge target '" +
                fqn +
                "' is not resolvable from this compilation unit — annotate the other side, " +
                "or add the dependency."
            );
            continue;
          }
          targetMirror = rawValue instanceof TypeMirror tm ? tm : null;
          if (targetMirror == null || targetMirror.getKind() != TypeKind.DECLARED) {
            error(element, "@Bridge value must be a class, record, or sealed-interface type");
            continue;
          }
          sourceMirror = element.asType();
        }
        final var sourceFq = carrierForm
          ? ((TypeElement) ((DeclaredType) sourceMirror).asElement()).getQualifiedName().toString()
          : ((TypeElement) element).getQualifiedName().toString();
        final var targetEl = (TypeElement) ((DeclaredType) targetMirror).asElement();
        if (targetEl.getNestingKind() != NestingKind.TOP_LEVEL) {
          error(element, "@Bridge target must be a top-level type");
          continue;
        }
        // An interface is a declared type, so it reaches here like any other; without this it pairs
        // against an empty component list and is reported as a bijection failure, which describes
        // the symptom and not the cause. Only a sealed one is a target: it names its permits, and
        // each permit is what carries components and a constructor.
        if (targetEl.getKind() == ElementKind.INTERFACE && !targetEl.getModifiers().contains(Modifier.SEALED)) {
          error(
            element,
            "@Bridge target " +
              targetEl.getSimpleName() +
              " is an interface with no permits. A plain interface has no components to pair" +
              " and no constructor to rebuild — name the implementation type instead, or seal" +
              " the interface and give each permit its own @Bridge."
          );
          continue;
        }
        final TypeElement sourceEl = carrierForm
          ? (TypeElement) ((DeclaredType) sourceMirror).asElement()
          : (TypeElement) element;
        if (sourceEl.getNestingKind() != NestingKind.TOP_LEVEL) {
          error(element, "@Bridge source must be a top-level type");
          continue;
        }
        // An abstract class reaches here as an ordinary CLASS, so the kind check above lets it
        // through and the rebuild emits a constructor call javac refuses. Both sides rebuild — the
        // target on forward, the source on backward — so both are checked.
        final var abstractDeclared = firstAbstractSide(sourceEl, targetEl);
        if (abstractDeclared != null) {
          error(
            element,
            "@Bridge " +
              (abstractDeclared == sourceEl ? "source " : "target ") +
              abstractDeclared.getSimpleName() +
              " is abstract, so the rebuild has no constructor to call. Name a concrete" +
              " subtype, or seal it and give each permit its own @Bridge."
          );
          continue;
        }
        final var pair = new TypePair(sourceFq, targetEl.getQualifiedName().toString());
        if (configOf(pair) != null && configOf(pair).declaringField() != null) {
          error(element, declaredTwice(pair, configOf(pair)));
          continue;
        }
        final var rawWriteStrategy = writeStrategyFromMirror(bridgeAm);
        final var writeStrategy = (rawWriteStrategy == null || "AUTO".equals(rawWriteStrategy))
          ? "AUTO"
          : rawWriteStrategy;
        final var lenient = lenientFromMirror(bridgeAm);
        final var builtConfig = new BridgeConfig(
          Set.of(),
          Map.of(),
          Map.of(),
          Map.of(),
          Set.of(),
          Map.of(),
          writeStrategy,
          writeStrategy,
          Map.of(),
          Map.of(),
          Map.of(),
          carrierEl != null ? carrierEl.getQualifiedName().toString() : null,
          lenient,
          null,
          List.of(),
          List.of(),
          List.of(),
          List.of(),
          List.of(),
          Map.of(),
          Map.of(),
          Map.of(),
          null,
          Map.of(),
          Map.of(),
          false,
          Set.of()
        );
        // Defer when source OR target carries a Lombok-synthesizing annotation: Lombok's lazy AST
        // patches may not have fired yet, so member lookups via Elements.getAllMembers would return
        // the un-patched view. processingOver() guarantees Lombok is done patching. For carrier
        // form, the actual source/target classes (NOT the carrier) are what carry the Lombok
        // annotations, so check those.
        final var requiresDeferral =
          !roundEnv.processingOver() && (carriesLombokTrigger(sourceEl) || carriesLombokTrigger(targetEl));
        if (requiresDeferral) {
          deferredPairs.add(pair);
          deferredConfigs.put(pair, builtConfig);
        } else {
          configsByPair.put(pair, builtConfig);
          if (seen.add(pair)) pending.add(pair);
        }
      }
    }
    if (roundEnv.processingOver()) {
      refuseFinalRoundAwaits(roundEnv.errorRaised());
      // A chain whose elements' back-reference stays null is noted, unless an owner's each in this
      // compilation names it, whose collection fills the back-reference.
      for (final var note : elementNotes) {
        if (!namedByEach.contains(note.key())) {
          processingEnv.getMessager().printMessage(Diagnostic.Kind.NOTE, note.text(), note.field());
        }
      }
      elementNotes.clear();
      namedByEach.clear();
    }
    // Drain the eager queue, generating bridges for pure record/POJO pairs. Each generate(...) call
    // may discover sub-pairs and add them to `pending` for recursive emission. The `seen` set
    // guards against re-emission (cycle safety + multiple parent bridges sharing the same
    // sub-pair).
    while (!pending.isEmpty()) {
      final var pair = pending.poll();
      final var sourceEl = processingEnv.getElementUtils().getTypeElement(pair.sourceFq());
      final var targetEl = processingEnv.getElementUtils().getTypeElement(pair.targetFq());
      if (sourceEl == null || targetEl == null) continue;
      lane = pair.lane();
      owned = pair.owned();
      try {
        generate(sourceEl, targetEl, pending, seen);
      } finally {
        lane = null;
        owned = null;
      }
    }
    // Drain deferred pairs on the final round — Lombok's AST patches are guaranteed to have fired
    // by now. Merge the held configs into configsByPair so generate(...) can find them via the
    // existing lookup path. The inDeferredDrain flag tells sub-pair discovery inside generate(...)
    // to skip the Lombok-deferral check (we're already in the final pass).
    if (roundEnv.processingOver() && !deferredPairs.isEmpty()) {
      configsByPair.putAll(deferredConfigs);
      final Deque<TypePair> deferredPending = new ArrayDeque<>(deferredPairs);
      final Set<TypePair> deferredSeen = new HashSet<>(deferredPairs);
      inDeferredDrain = true;
      try {
        while (!deferredPending.isEmpty()) {
          final var pair = deferredPending.poll();
          final var sourceEl = processingEnv.getElementUtils().getTypeElement(pair.sourceFq());
          final var targetEl = processingEnv.getElementUtils().getTypeElement(pair.targetFq());
          if (sourceEl == null || targetEl == null) continue;
          lane = pair.lane();
          owned = pair.owned();
          try {
            generate(sourceEl, targetEl, deferredPending, deferredSeen);
          } finally {
            lane = null;
            owned = null;
          }
        }
      } finally {
        inDeferredDrain = false;
      }
      deferredPairs.clear();
      deferredConfigs.clear();
    }
    applyEmitter().round(roundEnv.processingOver());
    flushWrites(roundEnv.processingOver());
    // Reset accumulated state at the end of processing so a hypothetical second compilation in
    // the same processor instance starts clean. JSR-269 normally creates fresh instances per
    // compilation, but the defensive clear costs nothing.
    if (roundEnv.processingOver()) {
      refuseStrictReferencesToLenientPairs();
      strictReferences.clear();
      writeBridgeServices();
      writeChainsLeft();
      multiTargetSources.clear();
      configsByPair.clear();
      lenientPairs.clear();
      editPairs.clear();
      editOwners.clear();
      pointerTargets.clear();
      pointerSources.clear();
      writeDefaults.clear();
      bridgeProviders.clear();
      bridgeNameOwner.clear();
      reachable.clear();
    }
    // @Bridge stays unclaimed: the verifier reads it too, and javac withholds a claimed annotation
    // from every processor that runs later, whatever order the build lists them in.
    return false;
  }

  /**
   * The fields initialised by a {@code map(...).to(...)} chain among the fields of {@code roots}
   * and of the classes nested in them, added to {@code into}. Only a field declared as a mapper has
   * its initializer read, by the names written, so looking at every class costs one type comparison
   * per field; the start of a chain is then checked to be {@code Telescope.map}, and a class's own
   * {@code map} method is left alone. A chain this processor reads but generates no mapper for is
   * warned on, naming why: one held by a field that is not {@code static final}, one assigned in a
   * static block, and one written in a form it cannot read.
   */
  private void chainFieldsOf(final Collection<? extends Element> roots, final Set<Element> into) {
    Trees trees = null;
    FieldRows rows = null;
    final var pending = new ArrayDeque<Element>(roots);
    while (!pending.isEmpty()) {
      if (!(pending.poll() instanceof TypeElement type)) continue;
      for (final var member : type.getEnclosedElements()) {
        if (member instanceof TypeElement nested) pending.add(nested);
        if (member.getKind() != ElementKind.FIELD || !FieldRows.mapperTyped((VariableElement) member)) continue;
        if (trees == null) {
          try {
            trees = Trees.instance(processingEnv);
          } catch (final IllegalArgumentException e) {
            return;
          }
          rows = new FieldRows(processingEnv, trees).writtenBy(this::writtenParameter);
        }
        final var field = (VariableElement) member;
        final var key = type.getQualifiedName() + "#" + field.getSimpleName();
        final var label = type.getSimpleName() + "." + field.getSimpleName();
        if (ApplyWords.applyField(trees, field)) {
          // A mapper held by a nested class runs on the runtime path, as a chain held by one does.
          if (type.getNestingKind() != NestingKind.TOP_LEVEL) continue;
          final var held =
            field.getModifiers().contains(Modifier.STATIC) && field.getModifiers().contains(Modifier.FINAL);
          if (!held) {
            leaveToRuntime(
              type,
              field,
              Diagnostic.Kind.WARNING,
              label +
                ": a mapper held by a field that is not static final gets no generated code, so it works out each" +
                " change as it runs, which is slower\n  Declare " +
                field.getSimpleName() +
                " static final",
              "it is held by a field that is not static final"
            );
            continue;
          }
          applyEmitter().collect(trees, field);
          continue;
        }
        if (FieldRows.chainField(trees, field) && new ApplyWords(processingEnv, trees).namesApply(field)) {
          applyEmitter().namedBy(new ApplyWords(processingEnv, trees).appliesNamed(field));
          leaveToRuntime(
            type,
            field,
            Diagnostic.Kind.NOTE,
            label +
              ": each names a mapper of apply(...).to(...), so no code is generated for this mapper and it works" +
              " out each conversion as it runs",
            "each names a mapper of apply(...).to(...)"
          );
          continue;
        }
        if (FieldRows.chainField(trees, field)) {
          // A nested class's chain is left to the runtime path without attributing its class,
          // which can hold a body javac would trip over attributing twice.
          if (type.getNestingKind() != NestingKind.TOP_LEVEL) {
            chainFields.add(key);
            into.add(field);
            continue;
          }
          final var nameless = rows.nameless(field);
          if (nameless != null) {
            // Asked for any type of this chain, javac would write the nameless type into the tree.
            leaveToRuntime(
              type,
              field,
              Diagnostic.Kind.NOTE,
              ChainWording.namelessParameter(label, nameless.parameter(), nameless.type(), nameless.all()),
              nameless.parameter() + " has no type Java can name"
            );
            continue;
          }
          if (!rows.telescopeChain(field)) continue;
          final var held =
            field.getModifiers().contains(Modifier.STATIC) && field.getModifiers().contains(Modifier.FINAL);
          if (!held) {
            leaveToRuntime(
              type,
              field,
              Diagnostic.Kind.WARNING,
              label +
                ": a mapper held by a field that is not static final gets no generated code, so it works out each" +
                " conversion as it runs, which is slower\n  Declare " +
                field.getSimpleName() +
                " static final",
              "it is held by a field that is not static final"
            );
            continue;
          }
          chainFields.add(key);
          chainFieldTypes.put(
            key,
            ((TypeElement) ((DeclaredType) field.asType()).asElement()).getQualifiedName().toString()
          );
          into.add(field);
          continue;
        }
        final var why = FieldRows.unreadableChain(trees, field);
        if (why != null) {
          leaveToRuntime(
            type,
            field,
            Diagnostic.Kind.WARNING,
            label +
              ": the processor cannot read this mapper, since " +
              why +
              ", so no code is generated for it" +
              " and it works out each conversion as it runs, which is slower",
            "the processor cannot read it, since " + why
          );
          continue;
        }
        if (field.getModifiers().contains(Modifier.STATIC) && assignedInStaticBlock(trees, type, field)) leaveToRuntime(
          type,
          field,
          Diagnostic.Kind.WARNING,
          label +
            ": the processor reads a mapper written as the field's initializer, and this one is assigned in a static" +
            " block, so no code is generated for it and it works out each conversion as it runs, which is slower" +
            "\n  Write map(...).to(...) as the initializer of " +
            field.getSimpleName(),
          "it is assigned in a static block rather than written as the field's initializer"
        );
      }
    }
  }

  /**
   * Whether a static block of {@code type} assigns {@code field} a chain started at a call named
   * {@code map}.
   */
  private static boolean assignedInStaticBlock(final Trees trees, final TypeElement type, final VariableElement field) {
    final var path = trees.getPath(type);
    if (path == null || !(path.getLeaf() instanceof ClassTree declaration)) return false;
    final var found = new boolean[1];
    for (final var member : declaration.getMembers()) {
      if (!(member instanceof BlockTree block) || !block.isStatic()) continue;
      new TreeScanner<Void, Void>() {
        @Override
        public Void visitAssignment(final AssignmentTree node, final Void unused) {
          final var named =
            node.getVariable() instanceof IdentifierTree identifier
              ? identifier.getName()
              : node.getVariable() instanceof MemberSelectTree select
                ? select.getIdentifier()
                : null;
          if (
            named != null && named.contentEquals(field.getSimpleName()) && FieldRows.startsAtMap(node.getExpression())
          ) {
            found[0] = true;
          }
          return super.visitAssignment(node, unused);
        }
      }
        .scan(block, null);
    }
    return found[0];
  }

  /**
   * Reports {@code message} on {@code field}, a chain this processor generates no mapper for, and
   * records {@code why}, which the runtime path's warning reads instead of saying the processor did
   * not compile the class.
   */
  private void leaveToRuntime(
    final TypeElement type,
    final VariableElement field,
    final Diagnostic.Kind kind,
    final String message,
    final String why
  ) {
    final var key = type.getQualifiedName() + "#" + field.getSimpleName();
    if (!chainWarned.add(key)) return;
    processingEnv.getMessager().printMessage(kind, message, field);
    chainsLeft
      .computeIfAbsent(processingEnv.getElementUtils().getBinaryName(type).toString(), __ -> new ArrayList<>())
      .add(field.getSimpleName() + " " + why);
  }

  /**
   * The chains this processor generated no mapper for, by the binary name of the class holding
   * them, each as the field's name and why; written at the end as the resources the runtime path
   * reads.
   */
  private final Map<String, List<String>> chainsLeft = new LinkedHashMap<>();

  /** Writes {@link #chainsLeft}, one resource per class. */
  private void writeChainsLeft() {
    for (final var entry : chainsLeft.entrySet()) {
      try {
        final var file = processingEnv
          .getFiler()
          .createResource(StandardLocation.CLASS_OUTPUT, "", BridgeProvider.CHAINS_LEFT_PREFIX + entry.getKey());
        try (final var out = new PrintWriter(file.openWriter())) {
          for (final var line : entry.getValue()) out.println(line);
        }
      } catch (final IOException e) {
        // Written already by this compilation; the runtime path then says less.
      }
    }
    chainsLeft.clear();
  }

  /** Whether {@link #process} has been called in this compilation. */
  private boolean called;

  /** Writes the code of the mappers declared by {@code apply(...).to(...)}. */
  private ApplyEmitter applyEmitter;

  private ApplyEmitter applyEmitter() {
    if (applyEmitter == null) applyEmitter = new ApplyEmitter(
      processingEnv,
      this::carriesLombokTrigger,
      bridgeProviders,
      this::recordBridgeField
    );
    return applyEmitter;
  }

  /**
   * Whether the first call of this processor comes after the classes of the first round have gone
   * by: a round with no roots. A processor ahead of this one on the path that claims every
   * annotation of the first round, as Lombok's does where the module holds no other, leaves this
   * one, offered every type, uncalled until a later round, which holds none of the compilation's
   * own classes.
   */
  private static boolean firstRoundMissed(final List<Element> roots) {
    return roots.isEmpty();
  }

  /**
   * Every class the compiler holds from source, in every module, outside the platform's packages:
   * what the first round's roots were, for a first call that comes after them.
   */
  private List<Element> sourceTypesHeld() {
    final Trees trees;
    try {
      trees = Trees.instance(processingEnv);
    } catch (final IllegalArgumentException e) {
      return List.of();
    }
    final var held = new ArrayList<Element>();
    for (final var module : processingEnv.getElementUtils().getAllModuleElements()) {
      final var moduleName = module.getQualifiedName().toString();
      if (moduleName.startsWith("java.") || moduleName.startsWith("jdk.")) continue;
      for (final var member : module.getEnclosedElements()) {
        if (!(member instanceof PackageElement pkg) || platformPackage(pkg.getQualifiedName().toString())) continue;
        for (final var type : pkg.getEnclosedElements()) {
          // The file a class was read from is known without completing the class, which for a
          // class file would read its attributes and could warn of a class missing from the path.
          final var file = processingEnv.getElementUtils().getFileObjectOf(type);
          if (!(file instanceof JavaFileObject read) || read.getKind() != JavaFileObject.Kind.SOURCE) continue;
          if (trees.getPath(type) != null) held.add(type);
        }
      }
    }
    return held;
  }

  /**
   * Whether {@code name} is a package of the platform, which holds no class of this compilation.
   */
  private static boolean platformPackage(final String name) {
    return (
      name.startsWith("java.") ||
      name.startsWith("javax.") ||
      name.startsWith("jdk.") ||
      name.startsWith("sun.") ||
      name.startsWith("com.sun.")
    );
  }

  /** The fields initialised by a chain, as {@code Carrier#FIELD}. */
  private final Set<String> chainFields = new HashSet<>();

  /** The qualified names of the classes generated for chains' fields. */
  private final Set<String> chainBridges = new HashSet<>();

  /** The class each chain's field is declared as, by {@code Carrier#FIELD}. */
  private final Map<String, String> chainFieldTypes = new HashMap<>();

  /** The fields warned on for a chain this processor cannot read, as {@code Carrier#FIELD}. */
  private final Set<String> chainWarned = new HashSet<>();

  /**
   * Notes that the chain {@code field} holds runs on the runtime path, since {@code nested}, its
   * class or a class it maps, is nested and a generated mapper is a top-level class beside its
   * classes. A note rather than a warning: the chain is read, and what it holds is no mistake.
   */
  private void chainLeftToRuntime(final VariableElement field, final TypeElement carrier, final TypeElement nested) {
    leaveToRuntime(
      carrier,
      field,
      Diagnostic.Kind.NOTE,
      carrier.getSimpleName() +
        "." +
        field.getSimpleName() +
        ": no code is generated for this mapper, since " +
        nested.getQualifiedName() +
        " is a nested class, so it works out each conversion as it runs, which is slower\n  Declare " +
        nested.getSimpleName() +
        " in a file of its own",
      nested.getQualifiedName() + " is a nested class"
    );
  }

  /**
   * Leaves the chain {@code field} on the runtime path, since it names {@code apart}, a mapper
   * compiled apart with no generated class on the class path to convert through.
   */
  private void chainLeftToRuntimeApart(
    final VariableElement field,
    final TypeElement carrier,
    final VariableElement apart
  ) {
    final var owner = (TypeElement) apart.getEnclosingElement();
    final var named = owner.getQualifiedName() + "." + apart.getSimpleName();
    // Why the mapper named has no code, as far as its class file tells: telescope-codegen writes
    // none for a field that is not static final, one of a nested class, or one mapping a nested
    // class, wherever it runs.
    TypeElement nestedSide = null;
    if (apart.asType() instanceof DeclaredType type) {
      for (final var side : type.getTypeArguments()) {
        if (
          side instanceof DeclaredType declared &&
          declared.asElement() instanceof TypeElement sideType &&
          sideType.getNestingKind() != NestingKind.TOP_LEVEL &&
          nestedSide == null
        ) nestedSide = sideType;
      }
    }
    final String why;
    final String fix;
    if (!apart.getModifiers().contains(Modifier.STATIC) || !apart.getModifiers().contains(Modifier.FINAL)) {
      why = named + " is not static final, and telescope-codegen generates no code for such a field";
      fix = "Declare " + owner.getSimpleName() + "." + apart.getSimpleName() + " static final";
    } else if (owner.getNestingKind() != NestingKind.TOP_LEVEL) {
      why = named + " is declared in a nested class, and telescope-codegen generates no code for its mappers";
      fix = "Declare " + owner.getSimpleName() + " in a file of its own";
    } else if (nestedSide != null) {
      why =
        named +
        " maps " +
        nestedSide.getQualifiedName() +
        ", a nested class, and telescope-codegen generates no" +
        " code for such a mapper";
      fix = "Declare " + nestedSide.getSimpleName() + " in a file of its own";
    } else {
      why = named + " was compiled without code generated for it";
      fix = "Put telescope-codegen on the annotation processor path where " + owner.getSimpleName() + " is compiled";
    }
    leaveToRuntime(
      carrier,
      field,
      Diagnostic.Kind.NOTE,
      carrier.getSimpleName() +
        "." +
        field.getSimpleName() +
        ": no code is generated for this mapper, since " +
        why +
        ", so it works out each conversion as it runs, which is slower\n  " +
        fix,
      named + " has no generated code"
    );
  }

  /**
   * The mapper fields of this compilation, chains and {@code @Bridge} fields, by the pair each
   * declares, every field of a pair in the order met.
   */
  private final Map<TypePair, List<ChainRules.Declared>> declaredPairs = new HashMap<>();

  /** The field each mapper of {@link #declaredPairs} is. */
  private final Map<ChainRules.Declared, VariableElement> declaredFields = new HashMap<>();

  /**
   * The mappers of {@code others} code in {@code carrier} can name: a private field of its own
   * outermost class, a field with no access modifier or a protected one of its package, or a public
   * field of a class it can reach. A mapper it cannot name is no mapper it maps beside.
   */
  private List<ChainRules.Declared> reachableFrom(final TypeElement carrier, final List<ChainRules.Declared> others) {
    if (others == null) return null;
    final var reachable = new ArrayList<ChainRules.Declared>(others.size());
    for (final var other : others) {
      final var field = declaredFields.get(other);
      if (field == null || reaches(carrier, field)) reachable.add(other);
    }
    return reachable;
  }

  /**
   * {@code others} as a word of the chain {@code chain} names them: a field of the chain's class
   * declared after it by its class and name, since the chain's initializer may not name a field
   * declared after it by its simple name.
   */
  private List<ChainRules.Declared> namedFrom(final VariableElement chain, final List<ChainRules.Declared> others) {
    if (others == null) return null;
    final var members = chain.getEnclosingElement().getEnclosedElements();
    final var at = members.indexOf(chain);
    final var named = new ArrayList<ChainRules.Declared>(others.size());
    for (final var other : others) {
      final var field = declaredFields.get(other);
      final var later =
        field != null && field.getEnclosingElement().equals(chain.getEnclosingElement()) && members.indexOf(field) > at;
      named.add(later ? new ChainRules.Declared(other.label(), other.label(), other.carrier()) : other);
    }
    return named;
  }

  /** Whether code in {@code carrier} can name {@code field}. */
  private boolean reaches(final TypeElement carrier, final Element field) {
    final var elements = processingEnv.getElementUtils();
    final var samePackage = elements.getPackageOf(carrier).equals(elements.getPackageOf(field));
    final var modifiers = field.getModifiers();
    if (modifiers.contains(Modifier.PRIVATE)) return outermost(carrier).equals(outermost(field));
    final var owner = field.getEnclosingElement();
    final var ownerReached =
      !(owner instanceof TypeElement type) || type.getNestingKind() == NestingKind.TOP_LEVEL
        ? owner.getModifiers().contains(Modifier.PUBLIC) || samePackage
        : reaches(carrier, owner);
    if (!ownerReached) return false;
    final var publicMember = modifiers.contains(Modifier.PUBLIC) || (owner.getKind() == ElementKind.INTERFACE);
    return publicMember || samePackage;
  }

  /** The top-level class enclosing {@code element}. */
  private static Element outermost(final Element element) {
    var at = element;
    while (!(at.getEnclosingElement() instanceof PackageElement)) at = at.getEnclosingElement();
    return at;
  }

  /**
   * The mappers of the pair of {@code from} and {@code to} this compilation declares, fields or a
   * class's {@code @Bridge}, or null.
   */
  private List<ChainRules.Declared> otherMapperOf(final Types types, final TypeMirror from, final TypeMirror to) {
    if (
      !(types.asElement(from) instanceof TypeElement source) || !(types.asElement(to) instanceof TypeElement target)
    ) {
      return null;
    }
    return declaredPairs.get(
      new TypePair(source.getQualifiedName().toString(), target.getQualifiedName().toString(), ANY_CHAIN)
    );
  }

  /** Whether {@code cfg} is the configuration of a pair a chain's field declares. */
  private boolean chainOwned(final BridgeConfig cfg) {
    return cfg.declaringField() != null && chainFields.contains(cfg.carrierFq() + "#" + cfg.declaringField());
  }

  /**
   * The case of a sealed target each case of a sealed source becomes where a chain reaches the two,
   * by the source case's qualified name: the cases of each target the shared chain rule pairs it
   * with.
   */
  private final Map<String, List<TypeElement>> chainCases = new HashMap<>();

  /**
   * Reads a {@code @Bridge} field's mapper rows into its pair's configuration, as a carrier-form
   * bridge's, with the field's class as the carrier. A row the bridge cannot express is refused on
   * the row. The converter and supplier classes the rows need are written this round, and the field
   * is read again next round, once they resolve; the pair's name is held for it meanwhile, so a
   * parent reaching the pair this round refers to the bridge the field will write.
   */
  private void registerFieldBridge(
    final VariableElement field,
    final RoundEnvironment roundEnv,
    final Deque<TypePair> pending,
    final Set<TypePair> seen
  ) {
    final var carrier = (TypeElement) field.getEnclosingElement();
    if (refusedSteps.contains(carrier.getQualifiedName() + "#" + field.getSimpleName())) return;
    final var chained = chainFields.contains(carrier.getQualifiedName() + "#" + field.getSimpleName());
    if (carrier.getNestingKind() != NestingKind.TOP_LEVEL) {
      if (chained) chainLeftToRuntime(field, carrier, carrier);
      else error(field, "@Bridge field " + field.getSimpleName() + " must be declared in a top-level class");
      return;
    }
    final var annotations = collectBridgeAnnotations(field);
    if (!chained && (annotations.size() != 1 || !annotations.getFirst().getElementValues().isEmpty())) {
      error(
        field,
        "@Bridge on a field takes no attributes: the rows of the field's mapper call are the whole" + " declaration"
      );
      return;
    }
    final Trees trees;
    try {
      trees = Trees.instance(processingEnv);
    } catch (final IllegalArgumentException e) {
      // A compiler without the javac tree API cannot read the rows. The field's mapper is built on
      // the runtime path from the same rows, so nothing is generated for it, and the class is
      // recorded as compiled so, which explain() on the mapper reports.
      processingEnv
        .getMessager()
        .printMessage(
          Diagnostic.Kind.WARNING,
          "@Bridge field " +
            carrier.getSimpleName() +
            "." +
            field.getSimpleName() +
            ": this compiler has no javac tree API, so the processor cannot read the field's rows" +
            " and generates no bridge; the mapper runs on the runtime path. Compile with javac to" +
            " generate it.",
          field
        );
      recordUnreadRows(carrier, field);
      return;
    }
    final var rows = new FieldRows(processingEnv, trees).writtenBy(this::writtenParameter);
    // A side Lombok fills in may not have its getters in the round the field is first seen, so its
    // accessors would not resolve. The sides are read by name, without attributing the call, and
    // such a field is read a round later, once Lombok has patched the classes of the round before.
    final var key = carrier.getQualifiedName() + "#" + field.getSimpleName();
    final var initializer = rows.initializerCall(field);
    final List<? extends ExpressionTree> sides = chained
      ? rows.chainSides(field)
      : initializer != null && initializer.getArguments().size() >= 2
        ? initializer.getArguments().subList(0, 2)
        : List.of();
    if (!roundEnv.processingOver() && !sides.isEmpty() && lombokWaited.add(key)) {
      final var unit = trees.getPath(field).getCompilationUnit();
      // javac attributes the initializers of a class together, so reading one chain types every
      // other chain of its class too: a chain beside one over classes Lombok fills in waits with
      // it.
      final var waitedOn = new ArrayList<ExpressionTree>(sides);
      if (chained) {
        for (final var other : ElementFilter.fieldsIn(carrier.getEnclosedElements())) {
          if (other != field && chainFields.contains(carrier.getQualifiedName() + "#" + other.getSimpleName())) {
            waitedOn.addAll(rows.chainSides(other));
          }
        }
      }
      for (final var side : waitedOn) {
        final var named = rows.classLiteralByName(unit, side, carrier);
        if (named != null && carriesLombokTrigger(named)) {
          fieldRetries.add(key);
          return;
        }
      }
    }
    // A row naming a navigator a processor has yet to write is read once the navigator exists:
    // typing the row before then would type it against a class that is missing.
    if (!roundEnv.processingOver() && rows.namesUnwrittenNavigator(field, initializer)) {
      fieldRetries.add(key);
      return;
    }
    // A field reaching a class whose supertype a later round writes, or declared in a class with
    // such a field, is read once the supertype exists: read before then, the class lacks every
    // member it inherits through it. A field still waiting in the final round is left unread. Where
    // a class of this compilation's sources declares the missing supertype, javac reports it as not
    // found, a class written in the final round included, since no source entered before then can
    // name one as a supertype; where a class file declares it, javac reports it only where code
    // uses
    // a member it would bring, so the field is refused here.
    final var outermost = outermost(carrier);
    final var reached = unwrittenSupertypes.computeIfAbsent(outermost.getQualifiedName().toString(), unused ->
      Optional.ofNullable(rows.classUnwrittenSupertype(outermost))
    );
    if (reached.isPresent()) {
      if (!roundEnv.processingOver()) fieldRetries.add(key);
      else {
        final var own = rows.unwrittenSupertype(field, initializer);
        final var missing = ScopedTypes.missing(own != null ? own : reached.get());
        if (missing != null && trees.getTree(missing.declaring()) == null) {
          final var declaring = missing.declaring().getQualifiedName();
          processingEnv
            .getMessager()
            .printMessage(
              Diagnostic.Kind.ERROR,
              "@Bridge field " +
                carrier.getSimpleName() +
                "." +
                field.getSimpleName() +
                " reaches " +
                declaring +
                ", whose supertype " +
                missing.supertype() +
                " is not on the class path, so the processor cannot read what " +
                declaring +
                " inherits and generates no bridge; put " +
                missing.supertype() +
                " on the class path",
              field
            );
        }
      }
      return;
    }
    final var read = rows.read(field);
    if (read instanceof FieldRows.Merged merged) {
      fieldCarriers.add(carrier.getQualifiedName().toString());
      var unsanctioned = false;
      for (final var other : rows.unsanctionedCalls(carrier)) {
        unsanctioned = true;
        final var at = trees.getSourcePositions().getStartPosition(trees.getPath(field).getCompilationUnit(), other);
        if (!reportedCalls.add(carrier.getQualifiedName() + "@" + at)) continue;
        errorAt(trees, field, other, unsanctioned(carrier));
      }
      if (!unsanctioned) emitMerge(trees, field, carrier, merged);
      return;
    }
    if (read instanceof FieldRows.Refused refused) {
      // A null message is a row javac cannot type yet. Before the final round it may name a class a
      // later round writes, such as another @Bridge's generated bridge, so the field is read again
      // then; in the final round every such class exists, and javac reports the row on its own.
      if (refused.message() == null) {
        if (!roundEnv.processingOver()) fieldRetries.add(key);
        return;
      }
      if (refused.at() == null) error(field, refused.message());
      else errorAt(trees, field, refused.at(), refused.message());
      return;
    }
    final var parsed = (FieldRows.Parsed) read;
    if (parsed.chain() != null && parsed.constants() == null) {
      final var label = carrier.getSimpleName() + "." + field.getSimpleName();
      final var types = processingEnv.getTypeUtils();
      final var fields = new HashSet<String>();
      for (final var member : ElementFilter.fieldsIn(carrier.getEnclosedElements())) {
        fields.add(member.getSimpleName().toString());
      }
      final var checked = new ChainRules<>(new MirrorProps(types, processingEnv.getElementUtils()))
        .namesTaken(fields::contains)
        .inClass(processingEnv.getElementUtils().getBinaryName(carrier).toString())
        .withEntities(mirrorLinks().entities())
        .check(
          label,
          parsed.source().asType(),
          parsed.target().asType(),
          parsed.chain(),
          (type, property) -> types.asElement(type) instanceof TypeElement owner && noWriteMember(owner, property),
          (from, to) -> namedFrom(field, reachableFrom(carrier, otherMapperOf(types, from, to)))
        );
      if (checked.unnamed().size() > 1) {
        for (final var unnamed : checked.unnamed()) error(field, unnamed);
        return;
      }
      if (checked.refusal() != null) {
        error(field, checked.refusal());
        return;
      }
      for (final var note : checked.notes())
        processingEnv.getMessager().printMessage(Diagnostic.Kind.NOTE, note, field);
      namedByEach.addAll(parsed.eachNamed());
      for (final var note : checked.elementNotes()) {
        elementNotes.add(new ElementNote(field, carrier.getQualifiedName() + "#" + field.getSimpleName(), note));
      }
      final var verdict = mapAllVerdict(label, parsed, checked.byName(), rows);
      if (verdict != null) {
        for (final var note : verdict.notes()) {
          if (notedReads.add(note)) processingEnv.getMessager().printMessage(Diagnostic.Kind.NOTE, note, field);
        }
        if (verdict.refusal() != null) {
          error(field, verdict.refusal());
          return;
        }
      }
      for (final var pair : checked.casePairs()) {
        final var sourceCase = (TypeElement) types.asElement(pair.source());
        final var targetCase = (TypeElement) types.asElement(pair.target());
        final var known = chainCases.computeIfAbsent(sourceCase.getQualifiedName().toString(), __ -> new ArrayList<>());
        if (!known.contains(targetCase)) known.add(targetCase);
      }
    }
    if (parsed.chain() != null) {
      // A generated mapper is a top-level class beside its classes, so a chain mapping a nested
      // class is checked and left to the runtime path, and so is one naming such a chain, which
      // has no generated class to convert through.
      final var nested =
        parsed.source().getNestingKind() != NestingKind.TOP_LEVEL
          ? parsed.source()
          : parsed.target().getNestingKind() != NestingKind.TOP_LEVEL
            ? parsed.target()
            : parsed.nestedThrough();
      if (nested != null) {
        chainLeftToRuntime(field, carrier, nested);
        return;
      }
      if (parsed.apartMapper() != null) {
        chainLeftToRuntimeApart(field, carrier, parsed.apartMapper());
        return;
      }
    }
    // The sides are held to what a @Bridge on a class holds them to, with the same refusals.
    final var call = rows.initializerCall(field);
    if (parsed.source().getNestingKind() != NestingKind.TOP_LEVEL) {
      errorAt(trees, field, call, "@Bridge source must be a top-level type");
      return;
    }
    if (parsed.target().getNestingKind() != NestingKind.TOP_LEVEL) {
      errorAt(trees, field, call, "@Bridge target must be a top-level type");
      return;
    }
    if (
      parsed.target().getKind() == ElementKind.INTERFACE && !parsed.target().getModifiers().contains(Modifier.SEALED)
    ) {
      errorAt(
        trees,
        field,
        call,
        inChainWordsWhere(
          parsed,
          carrier,
          field,
          "@Bridge target " +
            parsed.target().getSimpleName() +
            " is an interface with no permits. A plain interface has no components to pair and no constructor to" +
            " rebuild — name the implementation type instead, or seal the interface and give each permit its own" +
            " @Bridge."
        )
      );
      return;
    }
    // A chain reads its source and never builds one, so only its target needs a constructor; a
    // chain mapping one enum into another builds no instance at all.
    final var abstractSide =
      parsed.constants() != null
        ? null
        : parsed.chain() != null
          ? firstAbstractSide(parsed.target(), parsed.target())
          : firstAbstractSide(parsed.source(), parsed.target());
    if (abstractSide != null) {
      errorAt(
        trees,
        field,
        call,
        inChainWordsWhere(
          parsed,
          carrier,
          field,
          "@Bridge " +
            (abstractSide == parsed.source() ? "source " : "target ") +
            abstractSide.getSimpleName() +
            " is abstract, so the rebuild has no constructor to call. Name a concrete subtype, or seal it and" +
            " give each permit its own @Bridge."
        )
      );
      return;
    }
    final var pair = new TypePair(
      parsed.source().getQualifiedName().toString(),
      parsed.target().getQualifiedName().toString(),
      chained ? FieldRows.chainKey(field) : null
    );
    final var fieldName = field.getSimpleName().toString();
    if (chained) {
      final var pkg = processingEnv.getElementUtils().getPackageOf(carrier).getQualifiedName().toString();
      final var simple = FieldRows.chainSimpleName(field);
      final var label = carrier.getSimpleName() + "." + fieldName;
      final var other = chainClassNames.putIfAbsent(
        GeneratedNames.clashKey(pkg, simple),
        new String[] { label, simple }
      );
      if (other != null && !other[0].equals(label)) {
        error(field, ApplyWording.generatedTwice(label, simple, other[0], other[1]));
        return;
      }
    }
    final var held = configOf(pair);
    if (
      held != null &&
      !(fieldName.equals(held.declaringField()) && carrier.getQualifiedName().contentEquals(held.carrierFq()))
    ) {
      error(field, declaredTwice(pair, held));
      return;
    }
    fieldCarriers.add(carrier.getQualifiedName().toString());
    var refused = false;
    for (final var other : rows.unsanctionedCalls(carrier)) {
      refused = true;
      final var at = trees.getSourcePositions().getStartPosition(trees.getPath(field).getCompilationUnit(), other);
      if (!reportedCalls.add(carrier.getQualifiedName() + "@" + at)) continue;
      errorAt(trees, field, other, unsanctioned(carrier));
    }
    if (refused) return;
    // The pair is held under the field's name while its classes are written.
    configsByPair.putIfAbsent(pair, BridgeConfig.placeholder(carrier, fieldName));
    seen.add(pair);
    final var fieldPackage = processingEnv.getElementUtils().getPackageOf(carrier).getQualifiedName().toString();
    if (chained) chainBridges.add(
      (fieldPackage.isEmpty() ? "" : fieldPackage + ".") + FieldRows.chainSimpleName(field)
    );
    fieldBridges.add(
      (fieldPackage.isEmpty() ? "" : fieldPackage + ".") +
        (chained ? FieldRows.chainSimpleName(field) : FieldRows.bridgeSimpleName(parsed.source(), parsed.target()))
    );
    if (field.getModifiers().contains(Modifier.PRIVATE)) privateFieldBridges.add(
      (fieldPackage.isEmpty() ? "" : fieldPackage + ".") +
        (chained ? FieldRows.chainSimpleName(field) : FieldRows.bridgeSimpleName(parsed.source(), parsed.target()))
    );
    if (!parsed.services().isEmpty()) {
      // The container bean a starter registers for the field reads it from the field's provider.
      if (field.getModifiers().contains(Modifier.PRIVATE)) {
        errorAt(
          trees,
          field,
          call,
          "@Bridge field " +
            fieldName +
            " calls a service, and a telescope starter registers its mapper as a bean read from the field;" +
            " declare the field package-private or wider"
        );
        return;
      }
      // Known from the rows already, so a bridge written in this round that calls this field's
      // bridge, which may be written only in a later one, hands it its services.
      final var carrierPkg = processingEnv.getElementUtils().getPackageOf(carrier).getQualifiedName().toString();
      final var bridge =
        (carrierPkg.isEmpty() ? "" : carrierPkg + ".") +
        (chained ? FieldRows.chainSimpleName(field) : FieldRows.bridgeSimpleName(parsed.source(), parsed.target()));
      fieldServiceUses.put(bridge, parsed.services());
      fieldLabels.put(bridge, carrier.getSimpleName() + "." + fieldName);
    }
    for (final var generated : parsed.classes()) {
      if (generated.service() != null) serviceHelpers.put(generated.qualifiedName(), generated.service());
    }
    if (parsed.apartCalls() != null) {
      for (final var apart : parsed.apartCalls().entrySet()) apartServices(apart.getKey(), apart.getValue());
    }
    var waits = false;
    for (final var generated : parsed.classes()) {
      if (processingEnv.getElementUtils().getTypeElement(generated.qualifiedName()) != null) continue;
      waits = true;
      try {
        final var file = processingEnv.getFiler().createSourceFile(generated.qualifiedName(), field);
        try (final var out = new PrintWriter(file.openWriter())) {
          out.print(generated.source());
        }
      } catch (final FilerException e) {
        // Written by an earlier round; the class resolves from the next one.
      } catch (final IOException e) {
        error(field, "Failed to write " + generated.qualifiedName() + ": " + e.getMessage());
        return;
      }
    }
    for (final var awaited : parsed.awaits()) {
      if (processingEnv.getElementUtils().getTypeElement(awaited) == null) waits = true;
    }
    if (waits) {
      final var carrierPkg = processingEnv.getElementUtils().getPackageOf(carrier).getQualifiedName().toString();
      final var own =
        (carrierPkg.isEmpty() ? "" : carrierPkg + ".") +
        (chained ? FieldRows.chainSimpleName(field) : FieldRows.bridgeSimpleName(parsed.source(), parsed.target()));
      waitingOn.put(own, List.copyOf(parsed.awaits()));
      final var cycle = roundEnv.processingOver() ? cycleThrough(own) : null;
      if (cycle != null) {
        error(
          field,
          "@Bridge field " +
            fieldName +
            " converts through a bridge whose rows convert back through this field's own, " +
            String.join(" -> ", cycle) +
            ": each bridge is written only once the one it calls exists, so neither is; drop the via(...)" +
            " from one of the fields, so that pair converts by its own rows"
        );
        return;
      }
      if (roundEnv.processingOver()) {
        finalRoundAwaits.put(field, List.copyOf(parsed.awaits()));
        return;
      }
      fieldRetries.add(carrier.getQualifiedName() + "#" + fieldName);
      return;
    }
    if (parsed.defaultStrategy() != null) writeDefaults.put(pair, parsed.defaultStrategy());
    final var carrierPackage = processingEnv.getElementUtils().getPackageOf(carrier).getQualifiedName().toString();
    fieldBridgePairs.put(
      (carrierPackage.isEmpty() ? "" : carrierPackage + ".") +
        (chained ? FieldRows.chainSimpleName(field) : FieldRows.bridgeSimpleName(parsed.source(), parsed.target())),
      pair
    );
    final var config = new BridgeConfig(
      parsed.drops(),
      parsed.renames(),
      parsed.fanouts(),
      parsed.transforms(),
      parsed.forwardOnly(),
      parsed.viaMappers(),
      parsed.writeStrategyOf(parsed.target()),
      parsed.writeStrategyOf(parsed.source()),
      parsed.computes(),
      parsed.computedFrom(),
      parsed.transformMethods(),
      carrier.getQualifiedName().toString(),
      !parsed.strict(),
      fieldName,
      List.copyOf(parsed.rowKinds()),
      List.copyOf(parsed.rowAccessors()),
      List.copyOf(parsed.sourcePaths()),
      List.copyOf(parsed.targetPaths()),
      List.copyOf(parsed.pathsToPaths()),
      Map.copyOf(parsed.gatedTargets()),
      Map.copyOf(parsed.gatedPaths()),
      Map.copyOf(parsed.beanStrategies()),
      parsed.defaultStrategy(),
      Map.copyOf(parsed.backReferences()),
      Map.copyOf(parsed.backReferenceTypes()),
      parsed.edits(),
      Set.copyOf(parsed.keeps())
    );
    if (!parsed.chainMethods().isEmpty() || !parsed.throughDefaults().isEmpty() || !parsed.fromReferences().isEmpty()) {
      chainExtras.put(pair, new ChainExtras(parsed.chainMethods(), parsed.throughDefaults(), parsed.fromReferences()));
    }
    if (
      parsed
        .chainMethods()
        .stream()
        .anyMatch(m -> m.contains(" __functions("))
    ) {
      takingFunctions.add(pair.lane() + " " + FieldRows.chainSimpleName(field));
    }
    if (pair.chain()) ownLanes.put(pair.lane(), parsed.ownLanes());
    if (
      !roundEnv.processingOver() && (carriesLombokTrigger(parsed.source()) || carriesLombokTrigger(parsed.target()))
    ) {
      deferredPairs.add(pair);
      deferredConfigs.put(pair, config);
      return;
    }
    if (parsed.constants() != null) enumChains.put(pair, parsed.constants());
    configsByPair.put(pair, config);
    pending.add(pair);
  }

  /** The constant words of each chain mapping one enum into another, by its pair. */
  private final Map<TypePair, List<ChainRules.ConstantWord>> enumChains = new HashMap<>();

  /** A note on the chain {@code field}, held to the final round, and the field's key. */
  private record ElementNote(VariableElement field, String key, String text) {}

  // The element notes of the chains read so far, and the chain fields their each words name.
  private final List<ElementNote> elementNotes = new ArrayList<>();
  private final Set<String> namedByEach = new HashSet<>();

  /**
   * What the generated mapper of a chain declares for its words beyond what a pair's rows give it:
   * the static methods a {@code from} of steps and an {@code orElse} stand for, and the orElse each
   * {@code from(step, MAPPER)} passes the mapper's value through, by target property.
   */
  private record ChainExtras(
    List<String> methods,
    Map<String, String> throughDefaults,
    List<FieldRows.FromReference> references
  ) {}

  /**
   * The chains' classes that take the functions of their lambda steps, each as its chain's lane and
   * its simple name: two chains of one class and field name in two packages share the simple name.
   */
  private final Set<String> takingFunctions = new HashSet<>();

  /** The extras of each chain whose words need any, by its pair. */
  private final Map<TypePair, ChainExtras> chainExtras = new HashMap<>();

  /**
   * Refuses each field of the final round whose rows convert through a bridge no round wrote, by
   * why that bridge is missing. The bridge of a field whose pair has a side carrying a Lombok
   * annotation is written in the final round, and a bridge calling another is written only once
   * that one exists in a processing round, which a file written in the final round never does. Any
   * other bridge a field of this compilation declares is written in a round after that field is
   * read, and javac starts no further round once a round has reported an error, so such a bridge is
   * missing when its field is refused or when an error anywhere in the compilation ended the rounds
   * first. The processor cannot tell those two apart, so the refusal names both. A chain naming a
   * mapper that was not generated is refused only where no error was reported before, {@code
   * errorRaised}, since that error is the one to correct.
   */
  private void refuseFinalRoundAwaits(final boolean errorRaised) {
    final var elements = processingEnv.getElementUtils();
    for (final var entry : finalRoundAwaits.entrySet()) {
      final var unwritten = new ArrayList<String>();
      for (final var bridge : entry.getValue()) {
        final var pair = fieldBridgePairs.get(bridge);
        final var source = pair == null ? null : elements.getTypeElement(pair.sourceFq());
        final var target = pair == null ? null : elements.getTypeElement(pair.targetFq());
        final var lombok =
          (source != null && carriesLombokTrigger(source)) || (target != null && carriesLombokTrigger(target));
        if (!lombok) unwritten.add(bridge);
      }
      final var field = entry.getKey();
      final var label = field.getEnclosingElement().getSimpleName() + "." + field.getSimpleName();
      final var chain = chainFields.contains(
        ((TypeElement) field.getEnclosingElement()).getQualifiedName() + "#" + field.getSimpleName()
      );
      if (chain && !unwritten.isEmpty()) {
        if (!errorRaised) {
          super.error(field, ChainWording.namedMapperUngenerated(label, String.join(", ", unwritten)));
        }
        continue;
      }
      if (unwritten.isEmpty()) {
        error(
          field,
          "@Bridge field " +
            field.getSimpleName() +
            " converts through " +
            String.join(", ", entry.getValue()) +
            ", a bridge written only in the final round because a side of its pair carries a Lombok" +
            " annotation; no processing round sees a bridge written then, and this field's bridge is planned" +
            " from the members of the bridge it calls; declare this field's rows without that via(...), or" +
            " give both pairs Lombok-free sides"
        );
      } else {
        error(
          field,
          "@Bridge field " +
            field.getSimpleName() +
            " converts through " +
            String.join(", ", unwritten) +
            ", the bridge of a @Bridge field no round of this compilation wrote: that field is refused, or" +
            " an error reported elsewhere ended the rounds before the bridge was written; correct the error" +
            " reported first, or declare this field's rows without that via(...)"
        );
      }
    }
    finalRoundAwaits.clear();
  }

  /**
   * Records the pair of {@code field}, read from its declared {@code TwoWayMapper<A, B>} or {@code
   * Mapper<A, B>} type, as one whose rows no processor read. The records are written once, per
   * class, in the final round ({@link #writeUnreadRows}).
   */
  private void recordUnreadRows(final TypeElement carrier, final VariableElement field) {
    if (!(field.asType() instanceof DeclaredType declared) || declared.getTypeArguments().size() != 2) return;
    final var elements = processingEnv.getElementUtils();
    final var names = new ArrayList<String>();
    for (final var argument : declared.getTypeArguments()) {
      if (!(argument instanceof DeclaredType side) || !(side.asElement() instanceof TypeElement type)) return;
      names.add(elements.getBinaryName(type).toString());
    }
    unreadRows.computeIfAbsent(carrier, unused -> new LinkedHashSet<>()).add(names.get(0) + " -> " + names.get(1));
  }

  /**
   * Records that the bridge {@code provider} registers was generated for the {@code @Bridge} field
   * {@code field} of {@code carrier}, converting {@code source} to {@code target}. The records are
   * written once, per class, in the final round ({@link #writeBridgeFields}).
   */
  private void recordBridgeField(
    final TypeElement carrier,
    final String field,
    final String source,
    final String target,
    final String provider
  ) {
    bridgeFields
      .computeIfAbsent(carrier, unused -> new LinkedHashSet<>())
      .add(field + " " + source + " -> " + target + " " + provider);
  }

  /**
   * Writes, for each class recorded by {@link #recordBridgeField}, the resource listing its fields
   * a bridge was generated for. A mapper factory that finds no provider for such a field reads it
   * to say that the registration, not the processor, is missing.
   */
  private void writeBridgeFields() {
    for (final var entry : bridgeFields.entrySet()) {
      final var name = binaryName(entry.getKey());
      try {
        final var file = processingEnv
          .getFiler()
          .createResource(
            StandardLocation.CLASS_OUTPUT,
            "",
            BridgeProvider.BRIDGE_FIELDS_PREFIX + name,
            entry.getKey()
          );
        try (final var out = file.openWriter()) {
          for (final var line : entry.getValue()) out.write(line + "\n");
        }
      } catch (final IOException e) {
        // The record only names why a field runs on the runtime path; the mapper runs without it.
      }
    }
    bridgeFields.clear();
  }

  /**
   * Writes the list of every class whose {@code @Bridge} fields {@link #writeBridgeFields} or
   * {@link #writeUnreadRows} records, which a container initialises at startup when generated code
   * is required, so a field on the runtime path fails startup rather than the first request.
   */
  private void writeRecordedClasses() {
    final var classes = new LinkedHashSet<TypeElement>(bridgeFields.keySet());
    classes.addAll(unreadRows.keySet());
    if (classes.isEmpty()) return;
    try {
      final var file = processingEnv
        .getFiler()
        .createResource(
          StandardLocation.CLASS_OUTPUT,
          "",
          BridgeProvider.BRIDGE_FIELD_CLASSES,
          classes.toArray(TypeElement[]::new)
        );
      try (final var out = file.openWriter()) {
        for (final var type : classes) out.write(binaryName(type) + "\n");
      }
    } catch (final IOException e) {
      // The list only lets a container initialise the classes early; each is checked when it is.
    }
  }

  /** The binary name of {@code type}, as {@link Class#getName()} gives it. */
  private String binaryName(final TypeElement type) {
    return processingEnv.getElementUtils().getBinaryName(type).toString();
  }

  /**
   * Writes, for each class recorded by {@link #recordUnreadRows}, the resource listing the pairs
   * whose rows no processor read, which {@code explain()} on those mappers reports.
   */
  private void writeUnreadRows() {
    for (final var entry : unreadRows.entrySet()) {
      final var name = processingEnv.getElementUtils().getBinaryName(entry.getKey()).toString();
      try {
        final var file = processingEnv
          .getFiler()
          .createResource(StandardLocation.CLASS_OUTPUT, "", BridgeProvider.UNREAD_ROWS_PREFIX + name, entry.getKey());
        try (final var out = file.openWriter()) {
          for (final var pair : entry.getValue()) out.write(pair + "\n");
        }
      } catch (final IOException e) {
        // The record only names why explain() reports the runtime path; the mapper runs without it.
      }
    }
    unreadRows.clear();
  }

  /**
   * The target, among {@code targets}, of a pair whose source is {@code source} and which a
   * {@code @Bridge} field declares, or null.
   */
  private TypeMirror fieldDeclaredTarget(final TypeElement source, final Set<String> targets) {
    final var sourceFq = source.getQualifiedName().toString();
    final var pairs = new ArrayList<TypePair>(configsByPair.keySet());
    pairs.addAll(deferredConfigs.keySet());
    for (final var pair : pairs) {
      final var cfg = configOf(pair);
      if (cfg == null || cfg.declaringField() == null) continue;
      if (!pair.sourceFq().equals(sourceFq) || !targets.contains(pair.targetFq())) continue;
      final var target = processingEnv.getElementUtils().getTypeElement(pair.targetFq());
      if (target != null) return target.asType();
    }
    return null;
  }

  /** Why a pair a {@code @Bridge} field declares cannot be declared again. */
  private static String declaredTwice(final TypePair pair, final BridgeConfig held) {
    final var by =
      held.declaringField() == null
        ? "another @Bridge"
        : "@Bridge field " + held.carrierFq() + "." + held.declaringField();
    return (
      by +
      " already declares " +
      pair.sourceFq() +
      " -> " +
      pair.targetFq() +
      ". A pair has one generated bridge, which converts it wherever it is met; declare it once," +
      " and reach it from other mappers with via(...)"
    );
  }

  /**
   * {@code message} in the words of a chain when {@code parsed} is one, led by the field holding
   * it; otherwise as it is.
   */
  private static String inChainWordsWhere(
    final FieldRows.Parsed parsed,
    final TypeElement carrier,
    final VariableElement field,
    final String message
  ) {
    return parsed.chain() == null
      ? message
      : ChainWording.inChainWords(carrier.getSimpleName() + "." + field.getSimpleName(), message);
  }

  /** Reports {@code message} as an error on {@code at}, a tree in {@code field}'s source. */
  private void errorAt(final Trees trees, final VariableElement field, final Tree at, final String message) {
    trees.printMessage(Diagnostic.Kind.ERROR, message, at, trees.getPath(field).getCompilationUnit());
  }

  /** {@code values} as the arguments of a {@code List.of} call: each one a string literal. */
  private static String quotedList(final List<String> values) {
    return values
      .stream()
      .map(v -> "\"" + escapeJavaString(v) + "\"")
      .collect(Collectors.joining(", "));
  }

  /**
   * Returns {@code true} when a sub-pair discovered during {@link #generate} (or its sealed / field
   * / element variants) must be routed to {@link #deferredPairs} instead of the eager pending
   * queue. Sub-pairs whose source OR target carries a Lombok-synthesizing annotation must wait for
   * {@code processingOver()} so Lombok's AST patches have fired before {@code
   * Elements.getAllMembers} is queried — same rationale as the top-level deferral. When the
   * processor is already inside the deferred drain ({@link #inDeferredDrain} is {@code true}), the
   * check is skipped: we ARE the final pass.
   */
  private boolean shouldDeferSubPair(final TypeElement subSource, final TypeElement subTarget) {
    if (inDeferredDrain) return false;
    return carriesLombokTrigger(subSource) || carriesLombokTrigger(subTarget);
  }

  // Collect all @Bridge annotation mirrors on an element, transparently unwrapping the @Bridges
  // container that javac synthesises when the user declares @Bridge more than once.
  private List<AnnotationMirror> collectBridgeAnnotations(final Element element) {
    final var bridges = new ArrayList<AnnotationMirror>();
    for (final var am : element.getAnnotationMirrors()) {
      final var name = ((TypeElement) am.getAnnotationType().asElement()).getQualifiedName().toString();
      if (name.equals(ANNOTATION)) {
        bridges.add(am);
      } else if (name.equals(BRIDGES_ANNOTATION)) {
        for (final var entry : am.getElementValues().entrySet()) {
          if (entry.getKey().getSimpleName().contentEquals("value")) {
            @SuppressWarnings("unchecked")
            final var list = (List<? extends AnnotationValue>) entry.getValue().getValue();
            for (final var av : list) bridges.add((AnnotationMirror) av.getValue());
          }
        }
      }
    }
    return bridges;
  }

  /**
   * Read the raw {@code value} entry from a {@code @Bridge} annotation mirror. Returns a {@link
   * TypeMirror} when the target class is resolvable from the compilation unit, a {@link String}
   * (the target FQN) when it isn't (the fallback shape javac uses for {@code Class<?>} annotation
   * values it can't bind), or {@code null} when the annotation has no {@code value} attribute.
   * Callers are responsible for dispatching on the returned shape — the String fallback fires when
   * {@code @Bridge(SomeClass.class)} references a type in an unresolvable module.
   */
  private Object rawTargetValueFromMirror(final AnnotationMirror am) {
    for (final var entry : am.getElementValues().entrySet()) {
      if (entry.getKey().getSimpleName().contentEquals("value")) return entry.getValue().getValue();
    }
    return null;
  }

  /**
   * Read the {@code source = ...} carrier-form attribute. Returns the {@code TypeMirror} of the
   * declared source class, {@code null} if the attribute was left at its {@code Void.class} default
   * (i.e. model-anchored form), or a {@code String} FQN when the named class isn't resolvable from
   * this compilation unit (matching {@link #rawTargetValueFromMirror}'s shape so the
   * unresolvable-class diagnostic is uniform).
   */
  private Object rawSourceValueFromMirror(final AnnotationMirror am) {
    for (final var entry : am.getElementValues().entrySet()) {
      if (entry.getKey().getSimpleName().contentEquals("source")) return entry.getValue().getValue();
    }
    return null;
  }

  /**
   * Read the {@code target = ...} carrier-form attribute. Same shape semantics as {@link
   * #rawSourceValueFromMirror}. Paired with {@code source = ...} on a carrier class; ignored when
   * the model-anchored form is in use (the target comes from {@code value = ...} in that case).
   */
  private Object rawCarrierTargetFromMirror(final AnnotationMirror am) {
    for (final var entry : am.getElementValues().entrySet()) {
      if (entry.getKey().getSimpleName().contentEquals("target")) return entry.getValue().getValue();
    }
    return null;
  }

  /**
   * True when the type mirror is the {@code Void.class} sentinel used as the carrier-form default.
   */
  private boolean isVoidSentinel(final Object rawValue) {
    if (!(rawValue instanceof TypeMirror tm)) return false;
    if (tm.getKind() != TypeKind.DECLARED) return false;
    final var el = ((DeclaredType) tm).asElement();
    return el instanceof TypeElement te && te.getQualifiedName().contentEquals("java.lang.Void");
  }

  private boolean lenientFromMirror(final AnnotationMirror am) {
    for (final var entry : am.getElementValues().entrySet()) {
      if (entry.getKey().getSimpleName().contentEquals("lenient")) return (Boolean) entry.getValue().getValue();
    }
    return false;
  }

  // Read writeStrategy from a @Bridge mirror. Returns the enum name (AUTO / CONSTRUCTOR / BUILDER
  // / SETTERS) when explicitly set; null when the user didn't supply a value (treated as AUTO).
  private String writeStrategyFromMirror(final AnnotationMirror am) {
    for (final var entry : am.getElementValues().entrySet()) {
      if (!entry.getKey().getSimpleName().contentEquals("writeStrategy")) continue;
      final var val = entry.getValue().getValue();
      if (val instanceof javax.lang.model.element.VariableElement ve) return ve.getSimpleName().toString();
      return val == null ? null : val.toString();
    }
    return null;
  }

  private static String escapeJavaString(final String s) {
    final var b = new StringBuilder(s.length() + 8);
    for (int i = 0; i < s.length(); i++) {
      final var c = s.charAt(i);
      switch (c) {
        case '\\' -> b.append("\\\\");
        case '"' -> b.append("\\\"");
        case '\n' -> b.append("\\n");
        case '\t' -> b.append("\\t");
        case '\r' -> b.append("\\r");
        default -> b.append(c);
      }
    }
    return b.toString();
  }

  /**
   * The value written into a slot nothing else fills, as source text.
   *
   * <p>Every emission of this reaches an argument position, and a method invocation permits no
   * narrowing — so {@code byte} and {@code short} need the cast that {@code int} and wider do not.
   * The table that gets this right is inherited, and this asks it rather than keeping a second
   * copy, which puts it under the test that pins the original against the runtime's own defaults.
   */
  private static String defaultLiteralFor(final TypeMirror type) {
    return primitiveDefaultLiteral(type.getKind()).orElse("null");
  }

  /**
   * The source text of the default-tree instance the runtime mapper starts a target property of
   * {@code type} at when a constant or a computed value is written into it: a primitive's default,
   * a public record built of the default trees of its components, and null for a class of the
   * platform and for a record that reaches itself through its components, which has no default
   * tree; or null where the runtime builds an instance the generated bridge does not, a bean or a
   * record it cannot call the constructor of. {@code building} holds the records being built, and
   * {@code cyclic} those a component reached again.
   */
  private String defaultTree(final TypeMirror type, final Set<String> building, final Set<String> cyclic) {
    if (type.getKind().isPrimitive()) return defaultLiteralFor(type);
    if (!(type instanceof DeclaredType declared) || !(declared.asElement() instanceof TypeElement element)) {
      return "null";
    }
    final var name = element.getQualifiedName().toString();
    if (element.getKind() == ElementKind.RECORD) {
      if (!element.getTypeParameters().isEmpty() || !element.getModifiers().contains(Modifier.PUBLIC)) return null;
      if (!building.add(name)) {
        cyclic.add(name);
        return "null";
      }
      final var components = new ArrayList<String>();
      for (final var component : element.getRecordComponents()) {
        final var tree = defaultTree(component.asType(), building, cyclic);
        if (tree == null) return null;
        components.add(tree);
      }
      building.remove(name);
      if (cyclic.remove(name)) return "null";
      return "new " + name + "(" + String.join(", ", components) + ")";
    }
    if (element.getKind().isInterface() || name.startsWith("java.") || name.startsWith("javax.")) return "null";
    final var allocatable =
      ElementFilter.constructorsIn(element.getEnclosedElements())
        .stream()
        .anyMatch(c -> c.getParameters().isEmpty() && c.getModifiers().contains(Modifier.PUBLIC)) ||
      ElementFilter.methodsIn(element.getEnclosedElements())
        .stream()
        .anyMatch(
          m ->
            m.getSimpleName().contentEquals("builder") &&
            m.getParameters().isEmpty() &&
            m.getModifiers().contains(Modifier.STATIC) &&
            m.getModifiers().contains(Modifier.PUBLIC)
        );
    return allocatable ? null : "null";
  }

  /** The merges this processor has written a bridge for, by the bridge's qualified name. */
  private final Set<String> mergeBridges = new HashSet<>();

  /**
   * Writes the bridge and the provider of a {@code @Bridge} field initialised by {@code
   * Telescope.merge}, after deciding each component of the target as the runtime merge does: a
   * {@code from} row binds the component it names and an {@code auto} row every component of a name
   * its source has and no row before it binds, of the same type; two rows binding one component, a
   * row naming no component and an {@code auto} match of two types are refused in the runtime's
   * words. A primitive component no row binds is refused too, since the runtime builds the target
   * with a null there, which no constructor of it takes.
   */
  private void emitMerge(
    final Trees trees,
    final VariableElement field,
    final TypeElement carrier,
    final FieldRows.Merged merged
  ) {
    final var target = merged.target();
    final var call = new FieldRows(processingEnv, trees).writtenBy(this::writtenParameter).initializerCall(field);
    if (!target.getTypeParameters().isEmpty()) {
      errorAt(trees, field, call, "a @Bridge merge builds a record that declares no type parameters");
      return;
    }
    final var components = fieldsOf(target);
    final var names = components.stream().map(Field::name).toList();
    final var types = processingEnv.getTypeUtils();
    // Each bound component: the source it reads, and the expression reading it from {@code $}.
    final var bound = new LinkedHashMap<String, MergeSlot>();
    for (final var row : merged.rows()) {
      if (row.read() != null) {
        if (!names.contains(row.written())) {
          errorAt(
            trees,
            field,
            row.at(),
            PairingMessages.mergeNotATarget(row.index(), row.written(), target.getSimpleName().toString(), names)
          );
          return;
        }
        if (bound.containsKey(row.written())) {
          errorAt(trees, field, row.at(), PairingMessages.mergeClaimedTwice(row.index(), row.written()));
          return;
        }
        final var holds = fieldByName(components, row.written()).type();
        final var gives = (
          (ExecutableType) types.asMemberOf((DeclaredType) row.sourceType(), row.read())
        ).getReturnType();
        if (!types.isAssignable(gives, holds)) {
          errorAt(
            trees,
            field,
            row.at(),
            "the merge row at index " +
              row.index() +
              " reads " +
              gives +
              ", which the component '" +
              row.written() +
              "' of " +
              target.getSimpleName() +
              " does not hold"
          );
          return;
        }
        bound.put(row.written(), new MergeSlot(row.source(), "$." + row.read().getSimpleName() + "()"));
        continue;
      }
      for (final var property : fieldsOf(row.source())) {
        if (!names.contains(property.name()) || bound.containsKey(property.name())) continue;
        final var holds = fieldByName(components, property.name()).type();
        if (!types.isSameType(property.type(), holds)) {
          errorAt(
            trees,
            field,
            row.at(),
            PairingMessages.mergeAutoTypesDiffer(
              row.index(),
              row.source().getSimpleName().toString(),
              property.name(),
              reflectedTypeName(property.type()),
              reflectedTypeName(holds)
            )
          );
          return;
        }
        bound.put(property.name(), new MergeSlot(row.source(), readExpr(row.source(), "$", property)));
      }
    }
    for (final var component : components) {
      if (bound.containsKey(component.name()) || !component.type().getKind().isPrimitive()) continue;
      errorAt(
        trees,
        field,
        call,
        "a @Bridge merge writes no row into the primitive component '" +
          component.name() +
          "' of " +
          target.getSimpleName() +
          ", which forward builds " +
          target.getSimpleName() +
          " with null for and which no constructor takes; bind it with from(...) or auto(...)"
      );
      return;
    }
    final var pkg = processingEnv.getElementUtils().getPackageOf(carrier).getQualifiedName().toString();
    final var bridgeName = "SourcesTo" + target.getSimpleName() + "Bridge";
    final var qualifiedBridge = pkg.isEmpty() ? bridgeName : pkg + "." + bridgeName;
    if (!mergeBridges.add(qualifiedBridge)) {
      errorAt(
        trees,
        field,
        call,
        "@Bridge field " +
          carrier.getSimpleName() +
          "." +
          field.getSimpleName() +
          " declares a second merge into " +
          target.getSimpleName() +
          " in package '" +
          pkg +
          "', whose bridge " +
          bridgeName +
          " another field already declares"
      );
      return;
    }
    final var targetFq = target.getQualifiedName().toString();
    // Each source is held as the type its first row gives it; a class the rows give two type
    // arguments would be read as two different types from the one instance the bag holds.
    final var sourceTypes = new LinkedHashMap<TypeElement, TypeMirror>();
    for (final var row : merged.rows()) {
      final var held = sourceTypes.putIfAbsent(row.source(), row.sourceType());
      if (held != null && !types.isSameType(held, row.sourceType())) {
        errorAt(
          trees,
          field,
          row.at(),
          "the merge row at index " +
            row.index() +
            " reads " +
            row.source().getSimpleName() +
            " as " +
            row.sourceType() +
            ", and a row before it as " +
            held +
            "; the bag holds one " +
            row.source().getSimpleName() +
            ", so read it as one type"
        );
        return;
      }
    }
    final var generic = merged
      .sources()
      .stream()
      .anyMatch(source -> !source.getTypeParameters().isEmpty());
    final var parameters = new ArrayList<String>();
    final var parameterOf = new LinkedHashMap<TypeElement, String>();
    for (final var source : merged.sources()) {
      final var simple = source.getSimpleName().toString();
      var name = Character.toLowerCase(simple.charAt(0)) + simple.substring(1);
      if (SourceVersion.isKeyword(name) || name.equals("sources")) name = name + "Source";
      while (parameterOf.containsValue(name)) name = name + parameterOf.size();
      parameterOf.put(source, name);
      parameters.add("final " + declarable(sourceTypes.get(source)) + " " + name);
    }
    writeClass(
      qualifiedBridge,
      bridgeName,
      Set.of(),
      "Generated by telescope-codegen for the @Bridge merge field " +
        carrier.getSimpleName() +
        "." +
        field.getSimpleName() +
        ".",
      field,
      out -> {
        final var fnType =
          "io.github.eschizoid.telescope.conversion.BridgeFn<io.github.eschizoid.telescope.Sources, " + targetFq + ">";
        out.println("  /** One concrete BridgeFn type per @Bridge — monomorphic dispatch site. */");
        out.println("  private static final class Fn implements " + fnType + " {");
        out.println("    @Override");
        out.println("    public " + targetFq + " forward(final io.github.eschizoid.telescope.Sources s) {");
        out.println("      return " + bridgeName + ".forward(s);");
        out.println("    }");
        out.println();
        out.println("    @Override");
        out.println("    public io.github.eschizoid.telescope.Sources backward(final " + targetFq + " t) {");
        out.println("      return " + bridgeName + ".backward(t);");
        out.println("    }");
        out.println("  }");
        out.println();
        out.println("  public static final " + fnType + " BRIDGE_FN = new Fn();");
        out.println(
          "  public static final io.github.eschizoid.telescope.Telescope<io.github.eschizoid.telescope.Sources, " +
            targetFq +
            "> BRIDGE = io.github.eschizoid.telescope.Telescope.bridge(BRIDGE_FN);"
        );
        out.println();
        // A generic source is held as the type its rows give it, which the bag's lookup by class
        // gives only unchecked, and as its raw class where only an auto row names it.
        final var suppression = generic ? "  @SuppressWarnings({ \"rawtypes\", \"unchecked\" })" : null;
        out.println("  /** Builds the target from each source, given in the order the rows first name them. */");
        if (suppression != null) out.println(suppression);
        out.println("  public static " + targetFq + " forward(" + String.join(", ", parameters) + ") {");
        emitMergeBody(out, target, components, bound, source -> parameterOf.get(source), parameterOf, sourceTypes);
        out.println("  }");
        out.println();
        out.println("  /** Builds the target from the sources the bag holds, each looked up by its class. */");
        if (suppression != null) out.println(suppression);
        out.println("  public static " + targetFq + " forward(final io.github.eschizoid.telescope.Sources sources) {");
        out.println("    if (sources == null) return null;");
        emitMergeBody(out, target, components, bound, null, parameterOf, sourceTypes);
        out.println("  }");
        out.println();
        out.println("  /** A merge has no inverse, as on the runtime path. */");
        out.println("  public static io.github.eschizoid.telescope.Sources backward(final " + targetFq + " target) {");
        out.println("    throw io.github.eschizoid.telescope.Telescope.mergeHasNoInverse();");
        out.println("  }");
        out.println();
      }
    );
    emitMergeProvider(field, carrier, target, bridgeName, pkg, merged);
  }

  /** A component a merge binds: the source it reads, and how, with {@code $} for that source. */
  private record MergeSlot(TypeElement source, String read) {}

  /**
   * Writes the body of a merge's {@code forward}: each component in order, from its source, read
   * once, the source fetched where its first component is read and refused there when missing, as
   * the runtime merge fetches and refuses it, and null for a component no row binds. A source is
   * the parameter {@code given} names, or, where {@code given} is null, the bag's entry of its
   * class.
   */
  private void emitMergeBody(
    final PrintWriter out,
    final TypeElement target,
    final List<Field> components,
    final Map<String, MergeSlot> bound,
    final Function<TypeElement, String> given,
    final Map<TypeElement, String> parameterOf,
    final Map<TypeElement, TypeMirror> sourceTypes
  ) {
    final var fetched = new HashSet<TypeElement>();
    final var reads = new LinkedHashMap<String, String>();
    final var args = new ArrayList<String>();
    var index = 0;
    for (final var component : components) {
      final var slot = bound.get(component.name());
      if (slot == null) {
        args.add("null");
        continue;
      }
      final var local = "__src_" + parameterOf.get(slot.source());
      final var sourceFq = slot.source().getQualifiedName().toString();
      final var held = declarable(sourceTypes.get(slot.source()));
      if (fetched.add(slot.source())) {
        final String present;
        if (given == null) {
          out.println("    final " + held + " " + local + " = sources.byClass(" + sourceFq + ".class);");
          present = "sources.classes()";
        } else {
          out.println("    final " + held + " " + local + " = " + given.apply(slot.source()) + ";");
          present =
            "java.util.stream.Stream.of(" +
            String.join(", ", parameterOf.values()) +
            ").filter(java.util.Objects::nonNull).<Class<?>>map(Object::getClass).toList()";
        }
        out.println(
          "    if (" +
            local +
            " == null) throw io.github.eschizoid.telescope.Telescope.mergeSourceMissing(" +
            present +
            ", " +
            sourceFq +
            ".class, \"" +
            component.name() +
            "\");"
        );
      }
      final var read = slot.read().replace("$", local);
      var value = reads.get(read);
      if (value == null) {
        value = "__v" + index++;
        reads.put(read, value);
        out.println("    final " + declarable(component.type()) + " " + value + " = " + read + ";");
      }
      args.add(value);
    }
    out.println("    return new " + target.getQualifiedName() + "(" + String.join(", ", args) + ");");
  }

  /**
   * How {@code java.lang.reflect.Type#toString} writes {@code type}, which the runtime merge's
   * refusal of two types an {@code auto} row matches names: a class as {@code class} or {@code
   * interface} and its binary name, a parameterized type as its raw binary name and its arguments.
   */
  private String reflectedTypeName(final TypeMirror type) {
    if (type.getKind().isPrimitive()) return type.toString();
    if (!(type instanceof DeclaredType declared) || !(declared.asElement() instanceof TypeElement element)) {
      return type.toString();
    }
    final var binary = processingEnv.getElementUtils().getBinaryName(element).toString();
    if (declared.getTypeArguments().isEmpty()) {
      return (element.getKind().isInterface() ? "interface " : "class ") + binary;
    }
    final var arguments = new ArrayList<String>();
    for (final var argument : declared.getTypeArguments()) {
      arguments.add(
        argument instanceof DeclaredType inner && inner.asElement() instanceof TypeElement innerElement
          ? inner.getTypeArguments().isEmpty()
            ? processingEnv.getElementUtils().getBinaryName(innerElement).toString()
            : reflectedTypeName(inner)
          : argument.toString()
      );
    }
    return binary + "<" + String.join(", ", arguments) + ">";
  }

  /**
   * Writes the provider registering a merge's bridge for its field's class, whose mapper's {@code
   * map} calls the bridge's {@code forward} on the bag. The provider of a field other than a
   * private one names the field, as every field provider does, so a starter registers the field as
   * a bean.
   */
  private void emitMergeProvider(
    final VariableElement field,
    final TypeElement carrier,
    final TypeElement target,
    final String bridgeName,
    final String pkg,
    final FieldRows.Merged merged
  ) {
    final var providerName = bridgeName + "Provider";
    final var qualifiedProvider = pkg.isEmpty() ? providerName : pkg + "." + providerName;
    final var t = target.getQualifiedName().toString();
    final var bag = "io.github.eschizoid.telescope.Sources";
    final var mapper = "io.github.eschizoid.telescope.conversion.Mapper";
    try {
      final var file = processingEnv.getFiler().createSourceFile(qualifiedProvider, carrier);
      try (final var out = new PrintWriter(file.openWriter())) {
        if (!pkg.isEmpty()) {
          out.println("package " + pkg + ";");
          out.println();
        }
        out.println("import io.github.eschizoid.telescope.conversion.BridgeProvider;");
        out.println("import java.util.List;");
        out.println();
        out.println(
          "/** Generated by telescope-codegen — registers " + bridgeName + " for runtime @Bridge discovery. */"
        );
        out.println("public final class " + providerName + " implements BridgeProvider {");
        out.println();
        out.println("  @Override");
        out.println("  public Class<?> sourceType() {");
        out.println("    return " + bag + ".class;");
        out.println("  }");
        out.println();
        out.println("  @Override");
        out.println("  public Class<?> targetType() {");
        out.println("    return " + t + ".class;");
        out.println("  }");
        out.println();
        out.println("  @Override");
        out.println("  public Class<?> declaringType() {");
        out.println("    return " + carrier.getQualifiedName() + ".class;");
        out.println("  }");
        out.println();
        out.println("  @Override");
        out.println("  public List<String> rowKinds() {");
        out.println("    return List.of(" + quotedList(merged.rowKinds()) + ");");
        out.println("  }");
        out.println();
        out.println("  @Override");
        out.println("  public List<String> rowAccessors() {");
        out.println("    return List.of(" + quotedList(merged.rowAccessors()) + ");");
        out.println("  }");
        out.println();
        if (!field.getModifiers().contains(Modifier.PRIVATE)) {
          out.println("  @Override");
          out.println("  public String fieldName() {");
          out.println("    return " + ServiceThreading.quoted(field.getSimpleName().toString()) + ";");
          out.println("  }");
          out.println();
          out.println("  @Override");
          out.println("  public Class<?> fieldType() {");
          out.println("    return " + mapper + ".class;");
          out.println("  }");
          out.println();
          // The field may be deprecated, and reading it is the provider's job, not a use to warn
          // of.
          out.println("  @Override");
          out.println("  @SuppressWarnings({ \"deprecation\", \"removal\" })");
          out.println("  public Object field() {");
          out.println("    return " + carrier.getQualifiedName() + "." + field.getSimpleName() + ";");
          out.println("  }");
          out.println();
        }
        out.println("  @Override");
        out.println("  @SuppressWarnings(\"unchecked\")");
        out.println(
          "  public " + mapper + "<?, ?> forwardMapper(final " + mapper + "<?, ?> built, final " + GRANT + " grant) {"
        );
        out.println("    return new FieldMapper((" + mapper + "<" + bag + ", " + t + ">) built, grant);");
        out.println("  }");
        out.println();
        out.println("  /** The mapper the @Bridge field holds: map is one call into " + bridgeName + ". */");
        out.println("  static final class FieldMapper extends " + mapper + "<" + bag + ", " + t + "> {");
        out.println();
        out.println("    FieldMapper(final " + mapper + "<" + bag + ", " + t + "> built, final " + GRANT + " grant) {");
        out.println("      super(built, grant);");
        out.println("    }");
        out.println();
        out.println("    @Override");
        out.println("    public " + t + " map(final " + bag + " sources) {");
        out.println("      return " + bridgeName + ".forward(sources);");
        out.println("    }");
        out.println("  }");
        out.println();
        out.println("  @Override");
        out.println("  public Object bridge() {");
        out.println("    return " + bridgeName + ".BRIDGE;");
        out.println("  }");
        out.println("}");
      }
      bridgeProviders.add(qualifiedProvider);
      fieldProviders.put(qualifiedProvider, carrier);
      recordBridgeField(carrier, field.getSimpleName().toString(), bag, binaryName(target), qualifiedProvider);
    } catch (final IOException e) {
      error(carrier, "Failed to write " + qualifiedProvider + ": " + e.getMessage());
    }
  }

  /**
   * Plans and writes the bridge of the pair of {@code source} and {@code target}. While a bridge a
   * {@code @Bridge} field declares is planned, every refusal is reported in that field's mapper
   * call, which is where its rows are, rather than on a side or in a generated file: on the one row
   * reading the source property a refusal is about where there is one, and on the call otherwise.
   */
  private void generate(
    final TypeElement source,
    final TypeElement target,
    final Deque<TypePair> pending,
    final Set<TypePair> seen
  ) {
    final var cfg = configOf(lanePair(source.getQualifiedName().toString(), target.getQualifiedName().toString()));
    final var previous = fieldOrigin;
    fieldOrigin = cfg == null || cfg.declaringField() == null ? null : cfg.carrierFq() + "#" + cfg.declaringField();
    try {
      generatePair(source, target, pending, seen);
    } finally {
      fieldOrigin = previous;
    }
  }

  /**
   * The {@code @Bridge} field, as {@code Carrier#FIELD}, whose bridge is being planned, or null.
   */
  private String fieldOrigin;

  /** The source property the refusal being reported is about, or null. */
  private String refusedProperty;

  /**
   * Reports {@code message}, a refusal about {@code property} of the source, as {@link #error}
   * does, on the row of a {@code @Bridge} field that reads the property where one row does.
   */
  private void errorOnProperty(final Element element, final String property, final String message) {
    refusedProperty = property;
    try {
      error(element, message);
    } finally {
      refusedProperty = null;
    }
  }

  @Override
  protected void error(final Element element, final String message) {
    final var field = fieldOrigin == null ? null : fieldNamed(fieldOrigin);
    if (field == null) {
      super.error(element, message);
      return;
    }
    final Trees trees;
    try {
      trees = Trees.instance(processingEnv);
    } catch (final IllegalArgumentException e) {
      super.error(field, message);
      return;
    }
    final var rows = new FieldRows(processingEnv, trees).writtenBy(this::writtenParameter);
    final var row = refusedProperty == null ? null : rows.rowReading(field, refusedProperty);
    final var call = row != null ? row : rows.initializerCall(field);
    final var label = field.getEnclosingElement().getSimpleName() + "." + field.getSimpleName();
    final var text = chainFields.contains(fieldOrigin)
      ? ChainWording.inChainWords(label, message)
      : "In the rows of @Bridge field " + label + ": " + message;
    if (call == null) super.error(field, text);
    else errorAt(trees, field, call, text);
  }

  /** The field {@code key}, as {@code Carrier#FIELD}, names in this round, or null. */
  private VariableElement fieldNamed(final String key) {
    final var at = key.lastIndexOf('#');
    final var owner = processingEnv.getElementUtils().getTypeElement(key.substring(0, at));
    if (owner == null) return null;
    for (final var member : owner.getEnclosedElements()) {
      if (member instanceof VariableElement field && member.getSimpleName().contentEquals(key.substring(at + 1))) {
        return field;
      }
    }
    return null;
  }

  private void generatePair(
    final TypeElement source,
    final TypeElement target,
    final Deque<TypePair> pending,
    final Set<TypePair> seen
  ) {
    pathArg = null;
    forwardArguments.clear();
    backwardArguments.clear();
    final var constants = enumChains.get(
      lanePair(source.getQualifiedName().toString(), target.getQualifiedName().toString())
    );
    if (constants != null) {
      generateEnumChain(source, target, constants);
      return;
    }
    // A chain's own pair reads an interface into one class through the getters its words name,
    // a sealed one included; a sealed interface into a sealed interface, and any other interface
    // source, dispatches on its permits.
    if (
      source.getKind() == ElementKind.INTERFACE &&
      ((sealedInterface(source) && sealedInterface(target)) ||
        !chainOwned(
          configsByPair.getOrDefault(
            lanePair(source.getQualifiedName().toString(), target.getQualifiedName().toString()),
            BridgeConfig.EMPTY
          )
        ))
    ) {
      generateSealed(source, target, pending, seen);
      return;
    }
    final var sourceFq = source.getQualifiedName().toString();
    final var targetFq = target.getQualifiedName().toString();
    final var thisPair = lanePair(sourceFq, targetFq);
    final var cfgForEmission = configsByPair.getOrDefault(thisPair, BridgeConfig.EMPTY);
    // The carrier, when @Bridge(source = X.class, target = Y.class) lives on a third class, and
    // null when the annotation sits on the source. A carrier-form bridge is written beside the
    // carrier, which decides what the bridge can reach, and is registered for runtime lookup.
    final var carrierEl =
      cfgForEmission.carrierFq() == null
        ? null
        : processingEnv.getElementUtils().getTypeElement(cfgForEmission.carrierFq());
    final var bridge = bridgeNameOf(source, target);
    final var pkg = bridge.pkg();
    final var bridgeName = bridge.simple();
    final var qualifiedBridge = bridge.qualified();
    if (!claimBridgeName(bridge, source, target)) return;

    final var sourceFields = fieldsOf(source);
    final var targetFields = fieldsOf(target);
    final var cfg = configsByPair.getOrDefault(thisPair, BridgeConfig.EMPTY);
    // At every pair an edit mapper writes, its own or one below it, a property the persistence
    // mapping generates is written by no conversion. Its source namesake is left unread, as a drop
    // leaves it: it is the key a merge by identifier matches a sent element by, read from the
    // source.
    final var drops = new LinkedHashSet<>(cfg.drops());
    final var generatedUnwritten = new ArrayList<String>();
    // A version the source sends under its name, read by no row, is checked against the version a
    // held target holds, by target property the source property sending it.
    final var versionChecks = new LinkedHashMap<String, Field>();
    if (cfg.edits() || editPairs.contains(thisPair)) {
      final var rowWritten = new HashSet<>(cfg.renames().values());
      for (final var extras : cfg.renameFanouts().values()) rowWritten.addAll(extras);
      rowWritten.addAll(cfg.computes().keySet());
      rowWritten.addAll(cfg.computedFrom().keySet());
      final var versions = mirrorLinks().versions(target);
      for (final var sf : sourceFields) {
        final var name = sf.name();
        final var read =
          cfg.renames().containsKey(name) || cfg.transforms().containsKey(name) || cfg.viaMappers().containsKey(name);
        if (read || cfg.drops().contains(name) || hasField(targetFields, name)) continue;
        if (mirrorLinks().versionNamed(target, name)) {
          error(
            source,
            "@Bridge " +
              source.getSimpleName() +
              " -> " +
              target.getSimpleName() +
              ": " +
              VersionChecks.noGetter(
                new VersionChecks.Names(
                  target.getSimpleName().toString(),
                  name,
                  source.getSimpleName().toString(),
                  name
                )
              )
          );
          return;
        }
      }
      for (final var name : GeneratedProperties.unwritten(mirrorLinks().generated(target), rowWritten::contains)) {
        generatedUnwritten.add(name);
        final var read =
          cfg.renames().containsKey(name) || cfg.transforms().containsKey(name) || cfg.viaMappers().containsKey(name);
        if (!hasField(sourceFields, name) || read) continue;
        if (versions.contains(name) && !cfg.drops().contains(name)) {
          final var sent = fieldByName(sourceFields, name);
          final var refusal = mirrorLinks().versionRefusal(target, name, source, name, sent.type());
          if (refusal != null) {
            error(source, "@Bridge " + source.getSimpleName() + " -> " + target.getSimpleName() + ": " + refusal);
            return;
          }
          versionChecks.put(name, sent);
        }
        drops.add(name);
      }
    } else if (thisPair.chain()) {
      // A chain builds what it writes, at every pair, and leaves a property the persistence
      // mapping generates to the provider. Its source namesake is left unread.
      final var rowWritten = new HashSet<>(cfg.renames().values());
      for (final var extras : cfg.renameFanouts().values()) rowWritten.addAll(extras);
      rowWritten.addAll(cfg.computes().keySet());
      rowWritten.addAll(cfg.computedFrom().keySet());
      for (final var name : GeneratedProperties.unwritten(mirrorLinks().generated(target), rowWritten::contains)) {
        generatedUnwritten.add(name);
        final var read =
          cfg.renames().containsKey(name) || cfg.transforms().containsKey(name) || cfg.viaMappers().containsKey(name);
        if (hasField(sourceFields, name) && !read) drops.add(name);
      }
      // Reached through the owner's collection that points its elements back, a back-reference is
      // the owner's to fill, so what the source sends under its name is not read. Reached any other
      // way it is an ordinary reference.
      final var ownerFilled = owned;
      if (ownerFilled != null) {
        for (final var name : List.of(ownerFilled)) {
          final var read =
            cfg.renames().containsKey(name) || cfg.transforms().containsKey(name) || cfg.viaMappers().containsKey(name);
          if (hasField(sourceFields, name) && !read) drops.add(name);
        }
      }
    }
    final var renames = cfg.renames();
    final var renameFanouts = cfg.renameFanouts();
    final var transforms = cfg.transforms();
    final var forwardOnlyTransforms = cfg.forwardOnlyTransforms();
    final var viaMappers = cfg.viaMappers();
    final var writeStrategy = cfg.writeStrategy();
    final var sourceWriteStrategy = cfg.sourceWriteStrategy();
    // The package the bridge is emitted into: beside the carrier for a carrier-form pair, beside
    // the source otherwise. A member the bridge calls, a constructor included, has to be reachable
    // from there.
    final var bridgePackage = processingEnv.getElementUtils().getPackageOf(carrierEl != null ? carrierEl : source);
    // The rung each side's rebuild will stop at, decided once and consulted by both the check
    // below and the emission further down, so the two cannot answer differently.
    final var targetRebuild = rebuildFor(target, targetFields, writeStrategy, bridgePackage);
    final var sourceRebuild = rebuildFor(source, sourceFields, sourceWriteStrategy, bridgePackage);
    final var computes = cfg.computes();
    final var computedFrom = cfg.computedFrom();
    // The when(...) rows: a constant or compute row gated by target property, and a path gated by
    // its place among the rows. A gated row writes forward alone, where its predicate accepts the
    // source, over whatever the property holds without it; backward and patch leave it out.
    final var gatedTargets = cfg.gatedTargets();
    final var gatedPaths = cfg.gatedPaths();
    // Every target property a compute row fills, from a supplier or from the source.
    final var computed = new LinkedHashSet<>(computes.keySet());
    computed.addAll(computedFrom.keySet());
    // The properties the bridge converts by a conversion of its own, drops, or fills without
    // reading the source: a runtime mapper looks below the rest only, when it decides whether the
    // bridge may convert this pair for it.
    final var renamedTo = new HashMap<String, List<String>>();
    for (final var rename : renames.entrySet()) {
      final var filled = new ArrayList<String>();
      filled.add(rename.getValue());
      filled.addAll(renameFanouts.getOrDefault(rename.getKey(), List.of()));
      renamedTo.put(rename.getKey(), filled);
    }
    // Every target property a source property is written into: each rename on it, the first
    // declared first, or the property of its own name where it has none.
    final Function<String, List<String>> targetsOf = name -> renamedTo.getOrDefault(name, List.of(name));
    // A source path reads below its first property and fills its target property itself, so the
    // bridge walks neither.
    final var pathRoots = new LinkedHashSet<>(drops);
    final var pathFilled = new LinkedHashSet<>(computed);
    for (final var path : cfg.sourcePaths()) {
      pathRoots.add(path.properties().getFirst());
      pathFilled.add(path.target());
    }
    for (final var path : cfg.targetPaths()) {
      pathRoots.add(path.source());
      pathFilled.add(path.properties().getFirst());
    }
    for (final var path : cfg.pathsToPaths()) {
      pathRoots.add(path.read().properties().getFirst());
      pathFilled.add(path.written().properties().getFirst());
    }
    final var unwalked = Unwalked.of(pathRoots, transforms.keySet(), viaMappers.keySet(), pathFilled, renamedTo);
    final var unwalkedSource = unwalked.source();
    final var unwalkedTarget = unwalked.target();
    final var writeDefault = writeDefaults.get(thisPair);
    if (writeDefault != null) {
      final var refusal = beanBelowDefault(
        source,
        target,
        writeDefault,
        sourceFields,
        targetFields,
        unwalkedSource,
        unwalkedTarget,
        targetsOf
      );
      if (refusal != null) {
        error(source, refusal);
        return;
      }
    }
    // A pair is lenient if its own config says so, or if an enclosing lenient @Bridge referenced it
    // as a sub-pair (leniency propagates down the nesting).
    final var lenient = cfg.lenient() || lenientPairs.contains(thisPair);
    // An edit mapper's bridge, or the bridge of a pair one converts, writes a target in place.
    final var edits = cfg.edits() || editPairs.contains(thisPair);
    planningEdits = edits;
    planningOwner =
      cfg.edits() && cfg.declaringField() != null
        ? new String[] { cfg.carrierFq(), cfg.declaringField() }
        : editOwners.get(thisPair);
    elementsThrough.clear();
    // What each source path reads at every level, and how a strict bridge rebuilds each object it
    // writes back through.
    // An object a path builds is built through the strategy a writeBean row names for its class,
    // else the writeBeans default, as every bean the runtime mapper builds is.
    final Function<TypeElement, String> pathStrategyOf = level -> {
      final var keyed = cfg.pathStrategies().get(level.getQualifiedName().toString());
      if (keyed != null) return keyed;
      return cfg.pathDefault() != null ? cfg.pathDefault() : "AUTO";
    };
    final var sourcePaths = planSourcePaths(
      source,
      target,
      targetFields,
      cfg.sourcePaths(),
      lenient,
      pathStrategyOf,
      bridgePackage
    );
    if (sourcePaths == null) return;
    // What each target path writes at every level, and how each object below the target is rebuilt
    // when the value is written through it, which forward does on a strict and a lenient bridge.
    final var targetPaths = planTargetPaths(source, target, cfg.targetPaths(), pathStrategyOf, bridgePackage);
    if (targetPaths == null) return;
    // A row with a path on each side reads its value through the one and writes it through the
    // other: forward through the target path on every bridge, and backward through the source path
    // on a strict one. Each side is planned as a path of its own side is, its write helpers named
    // past those of the paths before it.
    final var pathsToPaths = planPathsToPaths(
      source,
      target,
      cfg.pathsToPaths(),
      sourcePaths.size(),
      targetPaths.size(),
      lenient,
      pathStrategyOf,
      bridgePackage
    );
    if (pathsToPaths == null) return;

    // Validate every transform field is a real source field (drops would mask the validation).
    for (final var t : transforms.keySet()) {
      if (sourceFields.stream().noneMatch(f -> f.name().equals(t))) {
        error(
          source,
          "a converting row reads '" +
            t +
            "', which is not a property the bridge reads on " +
            source.getSimpleName() +
            "; its properties are " +
            sourceFields.stream().map(Field::name).collect(Collectors.toSet())
        );
        return;
      }
      // BridgeFn-shape transforms (no `method` qualifier): what the using class's forward and
      // backward actually accept and return must fit the field pair, or the emitted __tx_ call
      // sites reference javac errors inside a generated file the user never wrote. Both
      // directions are checked, and a forward-only row is exempt from the backward half because
      // it emits no backward call.
      //
      // A using class implementing the raw BridgeFn still escapes, and not because its members
      // cannot be resolved -- they can. The block short-circuits before resolution runs when there
      // are no type arguments to read, so nothing reaches the part that would have caught it.
      //
      // The target slot is the one a rename on the same field names, and the same-named one
      // otherwise.
      final var tName = renames.getOrDefault(t, t);
      final var txMethod = cfg.transformMethods().get(t);
      if (txMethod == null || txMethod.isEmpty()) {
        final var usingEl = processingEnv.getElementUtils().getTypeElement(transforms.get(t));
        final var fn = usingEl == null ? null : bridgeFnInstantiation(usingEl.asType());
        if (fn == null) {
          error(source, "a converting row of '" + t + "': " + transforms.get(t) + " does not implement BridgeFn");
          return;
        }
        final var args = fn.getTypeArguments();
        final var sfType = sourceFields
          .stream()
          .filter(f -> f.name().equals(t))
          .findFirst()
          .orElseThrow()
          .type();
        final var tfField = targetFields
          .stream()
          .filter(f -> f.name().equals(tName))
          .findFirst()
          .orElse(null);
        // A class implementing the raw BridgeFn has no type arguments to read, but it still
        // declares the two methods the call sites bind to, and those are what the check compares.
        // Requiring arguments here meant the one shape with nothing to fall back on was also the
        // one shape not checked at all.
        if (tfField != null) {
          final var tfType = tfField.type();
          final var types = processingEnv.getTypeUtils();
          // Assignability models the boxing the source read needs and the unboxing-plus-widening
          // the target write needs, so the declared field types are what to compare — boxing
          // either side first would discard the second.
          //
          // forward reads the source field, hands it to A, and stores B into the target field.
          // backward does the same journey in reverse and so needs the other two conversions: the
          // target field into B, and A into the source field. A pair can satisfy one direction and
          // not the other, and a row that only fits forward still emits a backward unless it is
          // declared forward-only — where the mismatch then lands as a raw javac error inside the
          // generated file rather than as a diagnostic here.
          // Compare against the methods the emitted call sites bind to, falling back to the
          // interface arguments only where the using type exposes no concrete override. A
          // covariant override narrows the return type and Java binds the narrow one, so the
          // interface arguments describe a signature the call site does not use.
          //
          // A property typed by its class's type variable is read and written through the raw
          // class, so the call sites see the erasure of its type, and the check compares that.
          final var sfHeld = heldAs(sfType);
          final var tfHeld = heldAs(tfType);
          final var fwdRes = resolvedFn(usingEl, "forward", sfHeld, bridgePackage);
          final var bwdRes = resolvedFn(usingEl, "backward", tfHeld, bridgePackage);
          // An ambiguous call is one Java refuses outright rather than resolving, so neither a
          // bound member nor the interface's arguments describe what the emitted call site does.
          // Only for a direction that is emitted, though: a forward-only row writes a literal
          // where the backward call would go, so how many backward overloads apply to it is not a
          // question anything asks. Refusing on it turns a build that compiles into one that does
          // not, which is the failure this check exists to prevent rather than cause.
          final var forwardOnly = forwardOnlyTransforms.contains(t);
          final var backwardAmbiguous = bwdRes instanceof Resolution.Ambiguous && !forwardOnly;
          if (fwdRes instanceof Resolution.Ambiguous || backwardAmbiguous) {
            final var forward = fwdRes instanceof Resolution.Ambiguous;
            final var amb = (Resolution.Ambiguous) (forward ? fwdRes : bwdRes);
            error(
              source,
              "a converting row of '" +
                t +
                "': " +
                transforms.get(t) +
                "'s " +
                (forward ? "forward" : "backward") +
                " is ambiguous for " +
                (forward ? sfType : tfType) +
                " between (" +
                amb.a() +
                ") and (" +
                amb.b() +
                "). Java refuses such a call rather than choosing, so leave one overload" +
                " applicable."
            );
            continue;
          }
          final var fwd = fwdRes instanceof Resolution.Bound b ? b.member() : null;
          final var bwd = bwdRes instanceof Resolution.Bound b2 ? b2.member() : null;
          // Neither a resolved member nor a type argument describes this direction, so there is
          // nothing to read: the comparisons below would index an empty argument list. Removing
          // this guard does not widen the check, it throws IndexOutOfBoundsException out of the
          // processor. The shapes that reach it -- an abstract class or an interface
          // raw-implementing BridgeFn, or one leaving a direction abstract -- cannot be
          // instantiated as a transform anyway, so emission refuses them a moment later.
          final var typed = args.size() == 2;
          // One skip served both directions, which is wrong for a row that emits only one of them.
          // A forward-only row never reads the backward slots, so their being unreadable is not a
          // reason to skip it -- and skipping took the forward check along, handing the author the
          // javac error inside a generated file that this check exists to replace.
          if ((fwd == null || (!forwardOnly && bwd == null)) && !typed) continue;
          final var fwdAccepts = fwd == null ? erasedBound(args.get(0)) : fwd.getParameterTypes().getFirst();
          final var fwdGives = fwd == null ? erasedBound(args.get(1)) : fwd.getReturnType();
          // Null only where the guard above let a row through without them, which is exactly where
          // nothing reads them.
          final var bwdAccepts =
            bwd != null ? bwd.getParameterTypes().getFirst() : typed ? erasedBound(args.get(1)) : null;
          final var bwdGives = bwd != null ? bwd.getReturnType() : typed ? erasedBound(args.get(0)) : null;

          // A field is read through its getter and written through whichever member the rebuild
          // picks, and those are different types often enough to matter -- a setter declared wider
          // than its getter takes a value the getter does not name, and a builder method declared
          // narrower refuses one it does. So the read sides compare against what the field is
          // declared as, and the store sides against the member forward and backward will write.
          //
          // Patch writes through the same member and is not checked here. What it stores is a
          // conditional between the converted value and the base's own, whose type is the join of
          // the two rather than either -- and this asks only whether the slot takes the converted
          // value. A slot narrower than the getter takes that and still refuses the join, so patch
          // has shapes this accepts and javac does not.
          //
          // The rebuild is asked rather than modelled. Guessing from the setter alone is what makes
          // this wrong in both directions at once: a target whose rebuild goes through a builder or
          // a name-matched constructor would be judged against a setter nothing calls, and the row
          // accepted on the strength of it emits code that does not compile.
          // Backward is the direction that can have nothing to say: a forward-only row whose
          // transform binds no backward member and carries no type arguments stores a value that
          // does not exist, and the guard above lets the row through because the direction it is
          // about does carry. Asking a slot about that hands a null to the resolver, which is a
          // crash inside the processor rather than a refusal from it. Forward has no such arm --
          // past that guard it always has either a bound member or the arguments it required.
          final var targetSlot = heldAs(writeSlotType(target, targetRebuild, tName, fwdGives, bridgePackage));
          final var sourceSlot =
            bwdGives == null ? null : heldAs(writeSlotType(source, sourceRebuild, t, bwdGives, bridgePackage));
          final var storesInto = targetSlot == null ? tfHeld : targetSlot;
          final var storesBack = sourceSlot == null ? sfHeld : sourceSlot;
          // A result wider than the parameter of the member the property's type chooses is written
          // through that member after a check of its class, as the runtime writes it.
          // A result assignable only by an unchecked conversion, a class used raw, gives no
          // arguments to show it fits those the member fixes, and is refused as one no cast
          // reaches. Its arguments are held to the member the property's type chooses, which every
          // path writes through, whichever overload javac would bind the result to.
          final var forwardChosen = chosenParameter(target, targetRebuild, tName, targetSlot);
          final var backwardChosen = bwdGives == null ? null : chosenParameter(source, sourceRebuild, t, sourceSlot);
          final var forwardStores =
            (types.isAssignable(fwdGives, storesInto) &&
              rules.argumentsFit(fwdGives, storesInto) &&
              (forwardChosen == null || rules.argumentsFit(fwdGives, forwardChosen))) ||
            reachesByCheck(fwdGives, forwardChosen);
          final var backwardStores =
            bwdGives != null &&
            ((types.isAssignable(bwdGives, storesBack) &&
                rules.argumentsFit(bwdGives, storesBack) &&
                (backwardChosen == null || rules.argumentsFit(bwdGives, backwardChosen))) ||
              reachesByCheck(bwdGives, backwardChosen));
          // A property declared with a type variable is handed to a transform taking a class
          // narrower than the variable's bound after a check of its class, as the runtime hands a
          // row typed by the class's type arguments the value it reads.
          final var forwardChecked = readsByCheck(sfType, sfHeld, fwdAccepts);
          final var backwardChecked = !forwardOnly && readsByCheck(tfType, tfHeld, bwdAccepts);
          final var forwardFits = (types.isAssignable(sfHeld, fwdAccepts) || forwardChecked) && forwardStores;
          final var backwardFits =
            forwardOnly || ((types.isAssignable(tfHeld, bwdAccepts) || backwardChecked) && backwardStores);
          if (!forwardFits || !backwardFits) {
            // Name the signature the call site binds to, not the interface's parameterisation.
            // Those differ whenever an overload or an override is what gets bound, and a message
            // reconstructing BridgeFn<A, B> then prints types that all fit each other while the
            // row is refused -- true of the class and useless about the refusal. A raw class has
            // no parameterisation to print at all.
            final var direction = forwardFits ? "backward" : "forward";
            final var accepts = forwardFits ? bwdAccepts : fwdAccepts;
            final var gives = forwardFits ? bwdGives : fwdGives;
            // Where a slot decided the verdict, the message has to name it. Printing only the
            // declared types leaves a refusal that reads as a contradiction -- "does not carry
            // String -> String" -- because the type that actually refused is the member's, and it
            // appears nowhere.
            final var slot = forwardFits ? sourceSlot : targetSlot;
            final var declared = forwardFits ? sfHeld : tfHeld;
            // Named only where the store is what refused. A row can fail on the read alone -- the
            // transform will not take what the getter gives -- and a member that accepts the value
            // perfectly well had no part in that, so printing it points at the wrong thing.
            final var storeRefused = forwardFits ? !backwardStores : !forwardStores;
            final var into =
              !storeRefused || slot == null || types.isSameType(slot, declared)
                ? ""
                : ", and the member it is written through takes " + slot;
            error(
              source,
              "a converting row of '" +
                t +
                "' does not fit " +
                direction +
                ": " +
                transforms.get(t) +
                "'s " +
                direction +
                " resolves to (" +
                accepts +
                ") -> " +
                gives +
                ", which does not carry " +
                (forwardFits
                  ? heldPhrase(tfType, tfHeld) + " -> " + heldPhrase(sfType, sfHeld)
                  : heldPhrase(sfType, sfHeld) + " -> " + heldPhrase(tfType, tfHeld)) +
                into +
                (forwardFits
                  ? ". Convert it with toOneWay(...) in a Telescope.mapperForward(...) mapper if only the forward" +
                    " direction is wanted."
                  : "")
            );
            return;
          }
          if (forwardChecked) forwardArguments.put(t, argumentCheck(fwdAccepts, source, t));
          if (backwardChecked) backwardArguments.put(t, argumentCheck(bwdAccepts, target, tName));
        }
      } else {
        // A static method converting forward only takes what a BridgeFn's forward takes: a
        // property declared with a type variable is handed to a method taking a class narrower
        // than the variable's bound after a check of its class.
        final var sfType = sourceFields
          .stream()
          .filter(f -> f.name().equals(t))
          .findFirst()
          .orElseThrow()
          .type();
        final var accepts = methodParameter(transforms.get(t), txMethod, heldAs(sfType), bridgePackage);
        if (readsByCheck(sfType, heldAs(sfType), accepts)) forwardArguments.put(t, argumentCheck(accepts, source, t));
      }
    }

    // Validate that each via row reads a property of the source. A rename on the same property
    // names the target slot the row's class writes, as it does for a transform.
    for (final var v : viaMappers.keySet()) {
      if (sourceFields.stream().noneMatch(f -> f.name().equals(v))) {
        error(
          source,
          "a via row reads '" +
            v +
            "', which is not a property the bridge reads on " +
            source.getSimpleName() +
            "; its properties are " +
            sourceFields.stream().map(Field::name).collect(Collectors.toSet())
        );
        return;
      }
    }

    // Validate every drop name actually names a source field. A misspelled or non-existent drop
    // is a precise compile error rather than a silent no-op.
    final var sourceNames = sourceFields.stream().map(Field::name).collect(Collectors.toSet());
    for (final var d : drops) {
      if (!sourceNames.contains(d)) {
        error(
          source,
          "drop(...) of '" +
            d +
            "' names no property the bridge reads on " +
            source.getSimpleName() +
            "; its properties are " +
            sourceNames
        );
        return;
      }
    }

    // Validate renames: source side must exist on the source, target side on the target. A renamed
    // source cannot also be a drop (it would be redundant; the user picks one).
    final var targetNames = targetFields.stream().map(Field::name).collect(Collectors.toSet());
    for (final var e : renames.entrySet()) {
      if (!sourceNames.contains(e.getKey())) {
        error(
          source,
          "a row reads '" +
            e.getKey() +
            "', which is not a property the bridge reads on " +
            source.getSimpleName() +
            "; its properties are " +
            sourceNames
        );
        return;
      }
      if (!targetNames.contains(e.getValue())) {
        error(
          source,
          "a row writes '" +
            e.getValue() +
            "', which is not a property the bridge writes on " +
            target.getSimpleName() +
            "; its properties are " +
            targetNames
        );
        return;
      }
    }
    // Every further target a source property is written into must exist on the target side and
    // share the first target's type: forward writes one source value into every one of them. A
    // target written twice is refused by the rows' reader.
    for (final var fanout : renameFanouts.entrySet()) {
      final var srcName = fanout.getKey();
      final var primaryTgt = renames.get(srcName);
      final var primaryType = fieldByName(targetFields, primaryTgt).type();
      for (final var extraTgt : fanout.getValue()) {
        if (!targetNames.contains(extraTgt)) {
          error(
            source,
            "a row writes '" +
              srcName +
              "' into '" +
              extraTgt +
              "', which is not a property the bridge writes on " +
              target.getSimpleName() +
              "; its properties are " +
              targetNames
          );
          return;
        }
        final var extraType = fieldByName(targetFields, extraTgt).type();
        if (!isSameType(primaryType, extraType)) {
          error(
            source,
            "'" +
              srcName +
              "' is written into targets of different types — '" +
              primaryTgt +
              "' is " +
              primaryType +
              ", '" +
              extraTgt +
              "' is " +
              extraType +
              ". Writing one source value into several targets writes the same value into each, so they" +
              " must share one type."
          );
          return;
        }
      }
    }
    final var reverseRenames = new LinkedHashMap<String, String>();
    for (final var e : renames.entrySet()) reverseRenames.put(e.getValue(), e.getKey());
    // Fan-out extras: every extra target reads from the same source as the primary. Adding them to
    // reverseRenames lets readForward emit each extra target's read expression off the same source.
    for (final var fanout : renameFanouts.entrySet()) {
      for (final var extraTgt : fanout.getValue()) reverseRenames.put(extraTgt, fanout.getKey());
    }

    // The target properties a compute row fills. A field's rows write each target property once,
    // which the rows' reader enforces, so a property is filled here by this mechanism alone.
    final var renameTargetNames = new LinkedHashSet<>(renames.values());
    for (final var extras : renameFanouts.values()) renameTargetNames.addAll(extras);

    final var injectedTargetFields = new LinkedHashSet<String>();
    final var parsedConstants = new LinkedHashMap<String, String>();
    for (final var fieldName : computed) {
      if (!targetNames.contains(fieldName)) {
        error(
          source,
          "compute(...) fills '" +
            fieldName +
            "', which is not a property the bridge writes on " +
            target.getSimpleName() +
            "; its properties are " +
            targetNames
        );
        return;
      }
      injectedTargetFields.add(fieldName);
    }
    final var sourceNamesForPaths = sourceFields.stream().map(Field::name).collect(Collectors.toSet());
    for (final var path : sourcePaths) {
      final var filled = path.row().target();
      if (!targetNames.contains(filled)) {
        error(
          source,
          "a row writes the path '" +
            path.row().name() +
            "' into '" +
            filled +
            "', which is not a property the bridge writes on " +
            target.getSimpleName() +
            "; its properties are " +
            targetNames
        );
        return;
      }
      if (!sourceNamesForPaths.contains(path.row().properties().getFirst())) {
        error(
          source,
          "a row reads the path '" +
            path.row().name() +
            "', whose first property is not one the bridge reads on " +
            source.getSimpleName() +
            "; its properties are " +
            sourceNamesForPaths
        );
        return;
      }
      injectedTargetFields.add(filled);
    }
    // The first property of a source path pairs with nothing else when the path is one step long,
    // which reads it as its accessor does, or when the target has no property of its name and no
    // other row reads it; the path then reads it, and a strict bridge rebuilds it backward from the
    // paths through it alone.
    // A target path fills the target property it starts at alone when the source has no property of
    // its name and no other row fills it; forward then builds that property from the paths through
    // it. Its source property is read by the path alone when the target has no property of its name
    // and no other row reads it.
    final var targetPathRoots = new LinkedHashSet<String>();
    final var targetPathSources = new LinkedHashSet<String>();
    for (final var path : targetPaths) {
      final var filled = path.row().properties().getFirst();
      final var from = path.row().source();
      if (!targetNames.contains(filled)) {
        error(
          source,
          "a row writes the path '" +
            path.row().name() +
            "', whose first property is not one the bridge writes on " +
            target.getSimpleName() +
            "; its properties are " +
            targetNames
        );
        return;
      }
      if (!sourceNamesForPaths.contains(from)) {
        error(
          source,
          "a row writes '" +
            from +
            "' through a path, which is not a property the bridge reads on " +
            source.getSimpleName() +
            "; its properties are " +
            sourceNamesForPaths
        );
        return;
      }
      if (
        !sourceNamesForPaths.contains(filled) &&
        !renameTargetNames.contains(filled) &&
        !injectedTargetFields.contains(filled)
      ) {
        targetPathRoots.add(filled);
      }
      if (
        !targetNames.contains(from) &&
        !renames.containsKey(from) &&
        !transforms.containsKey(from) &&
        !viaMappers.containsKey(from)
      ) {
        targetPathSources.add(from);
      }
    }
    // A row with a path on each side reads neither first property for itself: each pairs by name
    // as it would without the row, the target's filled from the paths through it alone where the
    // source has no property of its name and no other row fills it, and the source's read by the
    // path alone where the target has no property of its name and no other row reads it. Each
    // first property is one of its side's, since the rows' reader resolves every step of a path to
    // a property of the class it reads.
    for (final var path : pathsToPaths) {
      final var filled = path.written().row().properties().getFirst();
      if (
        !sourceNamesForPaths.contains(filled) &&
        !renameTargetNames.contains(filled) &&
        !injectedTargetFields.contains(filled)
      ) {
        targetPathRoots.add(filled);
      }
    }
    injectedTargetFields.addAll(targetPathRoots);
    final var pathConsumed = new LinkedHashSet<String>();
    for (final var path : sourcePaths) {
      final var root = path.row().properties().getFirst();
      if (renames.containsKey(root) || transforms.containsKey(root) || viaMappers.containsKey(root)) continue;
      // A path of one step claims its property as the property's accessor does, unless a when(...)
      // gates the row, which then claims nothing.
      final var claims = path.row().properties().size() == 1 && !gatedPaths.containsKey(path.row().order());
      if (claims || !targetNames.contains(root)) pathConsumed.add(root);
    }
    for (final var path : pathsToPaths) {
      final var root = path.read().row().properties().getFirst();
      if (renames.containsKey(root) || transforms.containsKey(root) || viaMappers.containsKey(root)) continue;
      if (!targetNames.contains(root)) pathConsumed.add(root);
    }

    // An edit mapper is strict at its own pair on both sides, with the properties no edit writes
    // counted as filled: those keep rows name, those the persistence mapping generates and the
    // back-reference a collection write sets. A target property a constant or compute row fills
    // takes no source property of its name. The shared rule decides it for both paths.
    final var unedited = new LinkedHashSet<String>(generatedUnwritten);
    if (cfg.edits()) {
      final var links = mirrorLinks();
      final var noEdit = new LinkedHashSet<>(cfg.keeps());
      noEdit.addAll(links.generated(target));
      noEdit.addAll(links.backReferences(target));
      final var pinned = cfg.backReferences().get(target.getQualifiedName().toString());
      if (pinned != null) noEdit.add(pinned);
      final var read = new HashSet<String>(drops);
      read.addAll(renames.keySet());
      read.addAll(transforms.keySet());
      read.addAll(viaMappers.keySet());
      read.addAll(pathConsumed);
      read.addAll(targetPathSources);
      final var claimed = new HashSet<String>(renames.values());
      for (final var extras : renameFanouts.values()) claimed.addAll(extras);
      for (final var name : transforms.keySet()) claimed.add(renames.getOrDefault(name, name));
      for (final var name : viaMappers.keySet()) claimed.add(renames.getOrDefault(name, name));
      claimed.addAll(computed);
      claimed.addAll(parsedConstants.keySet());
      claimed.addAll(cfg.keeps());
      final var editSourceNames = sourceFields.stream().map(Field::name).toList();
      final var match = PairingRules.matchFields(
        editSourceNames,
        targetFields.stream().map(Field::name).toList(),
        read,
        claimed
      );
      final var filled = new HashSet<>(injectedTargetFields);
      filled.addAll(noEdit);
      final var refusals = Unpaired.editRefusals(
        new Unpaired.Sides(
          source.getSimpleName().toString(),
          target.getSimpleName().toString(),
          slotWord(source),
          slotWord(target)
        ),
        editSourceNames,
        match,
        filled,
        Set.of(),
        name -> noWriteMember(target, name),
        name -> noWriteMember(source, name)
      );
      if (!refusals.isEmpty()) {
        error(source, refusals.getFirst());
        return;
      }
      // A property no edit writes is left out of into and the sparse writes; one with a source
      // property of its name still takes it on forward, so a new target carries what was sent.
      unedited.addAll(noEdit);
    }

    // @Bridge(lenient = true): auto-fill the mismatch on both sides so the bijection check below
    // passes naturally without forcing the user to declare a drop or constant for every unmatched
    // field. Source fields with no target counterpart → drops. Target fields with no source
    // counterpart → synthesized JLS-default constants. Same-name matches and declared renames pass
    // through unchanged. Produces a partial-Iso: see @Bridge#lenient javadoc for the round-trip
    // warning. Mutates `drops`, `parsedConstants`, and `injectedTargetFields` so the downstream
    // generation code sees a strict-shape config and needs no further plumbing.
    //
    // A source property left under its own name whose same-named target a rename of another
    // property fills has nowhere to be written. One with a conversion of its own declares a second
    // write into that target, which the runtime refuses as a duplicate row whether or not the
    // mapper is lenient.
    final var kept = new ArrayList<String>();
    for (final var sf : sourceFields) {
      if (
        !drops.contains(sf.name()) &&
        !renames.containsKey(sf.name()) &&
        !pathConsumed.contains(sf.name()) &&
        !targetPathSources.contains(sf.name())
      ) {
        kept.add(sf.name());
      }
    }
    final var taken = KeptNames.taken(kept, renameTargetNames, name -> false);
    for (final var name : taken) {
      if (!transforms.containsKey(name) && !viaMappers.containsKey(name)) continue;
      error(
        source,
        PairingMessages.duplicateTargetRow(source.getSimpleName().toString(), target.getSimpleName().toString(), name)
      );
      return;
    }
    // A kept property a strict bridge refuses is one the source class has a member to write; one it
    // has none for is a derived getter, which the bridge leaves unread as a drop leaves it.
    final var refusedTaken = KeptNames.taken(kept, renameTargetNames, name -> noWriteMember(source, name));
    final var effectiveDrops = new LinkedHashSet<>(drops);
    effectiveDrops.addAll(pathConsumed);
    effectiveDrops.addAll(targetPathSources);
    if (!lenient) {
      for (final var name : taken) if (!refusedTaken.contains(name)) effectiveDrops.add(name);
    }
    if (lenient) {
      final var targetFieldNames = targetFields.stream().map(Field::name).collect(Collectors.toSet());
      // The target properties a chain's words fill: each a computed value, and each a path of
      // steps through properties, which is read as a source path whatever its first step is named.
      final var wordFilled = new HashSet<>(computed);
      for (final var path : sourcePaths) wordFilled.add(path.row().target());
      for (final var sf : sourceFields) {
        if (effectiveDrops.contains(sf.name())) continue;
        final var mappedTarget = renames.getOrDefault(sf.name(), sf.name());
        // A target property a word of a chain fills takes no source property of its name.
        final var filledByWord =
          chainFields.contains(fieldOrigin) && !renames.containsKey(sf.name()) && wordFilled.contains(sf.name());
        if (!targetFieldNames.contains(mappedTarget) || taken.contains(sf.name()) || filledByWord) {
          // A conversion declared on a property the bridge leaves unread would never run.
          final var conversion = transforms.containsKey(sf.name())
            ? "converting row"
            : viaMappers.containsKey(sf.name())
              ? "via row"
              : null;
          if (conversion != null) {
            error(
              source,
              "'" +
                sf.name() +
                "' has a " +
                conversion +
                ", but " +
                target.getSimpleName() +
                " has no property it is written into, so the lenient bridge would leave it unread and" +
                " never run the conversion. Remove the " +
                conversion +
                ", or write it into a property of " +
                target.getSimpleName() +
                "."
            );
            return;
          }
          effectiveDrops.add(sf.name());
        }
      }
      final var sourceMappedTargets = new HashSet<String>();
      for (final var sf : sourceFields) {
        if (effectiveDrops.contains(sf.name())) continue;
        sourceMappedTargets.add(renames.getOrDefault(sf.name(), sf.name()));
        final var extras = renameFanouts.get(sf.name());
        if (extras != null) sourceMappedTargets.addAll(extras);
      }
      for (final var tf : targetFields) {
        final var name = tf.name();
        if (
          injectedTargetFields.contains(name) || renameTargetNames.contains(name) || sourceMappedTargets.contains(name)
        ) continue;
        // At a pair an edit mapper writes, its own or one below it, a derived getter takes no
        // default: it is left out of every write, into, patchInto and the element write included.
        // No row writes a property that reaches this point: one a rename, a path, a constant or a
        // compute row writes is among the targets skipped above.
        if (Unpaired.derivedLeftOut(edits, !lenient, false, () -> noWriteMember(target, name))) continue;
        parsedConstants.put(name, defaultLiteralFor(tf.type()));
        injectedTargetFields.add(name);
      }
    }

    // A pair converting the elements of a collection, with no @Bridge of its own, leaves a pointer
    // at the owner that nothing pairs with at its default, as the runtime mapper leaves a nested
    // pair's, where the owner's adder or a declared back-reference sets it; into leaves it as the
    // element holds it. Every other unpaired property is refused as at any pair.
    final var pointedTargets = new HashSet<String>();
    final var ownConfig = configsByPair.containsKey(thisPair);
    if (!lenient && !ownConfig) {
      for (final var name : pointerTargets.getOrDefault(thisPair, Set.of())) {
        if (
          !hasField(targetFields, name) ||
          injectedTargetFields.contains(name) ||
          renames.containsValue(name) ||
          hasField(sourceFields, name) ||
          noWriteMember(target, name)
        ) {
          continue;
        }
        parsedConstants.put(name, defaultLiteralFor(fieldByName(targetFields, name).type()));
        injectedTargetFields.add(name);
        pointedTargets.add(name);
      }
      for (final var name : pointerSources.getOrDefault(thisPair, Set.of())) {
        if (!hasField(sourceFields, name) || hasField(targetFields, renames.getOrDefault(name, name))) continue;
        if (!noWriteMember(source, name)) effectiveDrops.add(name);
      }
    }

    // A strict bridge refuses a kept property a rename took the target of, as the strict runtime
    // mapper does, by the property's name.
    if (!lenient && !refusedTaken.isEmpty()) {
      error(
        source,
        PairingMessages.noSameNameTarget(
          source.getSimpleName().toString(),
          target.getSimpleName().toString(),
          slotWord(source),
          slotWord(target),
          refusedTaken.getFirst()
        )
      );
      return;
    }
    // A derived getter nothing pairs with is left out: on the source as a drop, unread forward and
    // unwritten backward, and on the target as a property nothing fills.
    final var unwritten = paired(
      source,
      sourceFields,
      effectiveDrops,
      target,
      targetFields,
      renames,
      renameFanouts,
      injectedTargetFields
    );
    if (unwritten == null) return;
    effectiveDrops.addAll(unwritten.sources());

    // The properties the bridge writes a value into, which a setters strategy it is told to take
    // has to have a setter for: on the target, each a kept source property is written into and each
    // a row fills; on the source, which only a mapper that converts backward writes, each kept
    // source property backward reads back from its target and each a source path starts at, which
    // backward writes back through.
    final var writesTarget = new HashSet<>(computed);
    final var writesSource = new HashSet<String>();
    for (final var path : sourcePaths) {
      writesTarget.add(path.row().target());
      if (!lenient && !gatedPaths.containsKey(path.row().order())) writesSource.add(path.row().properties().getFirst());
    }
    for (final var path : targetPaths) writesTarget.add(path.row().properties().getFirst());
    for (final var path : pathsToPaths) {
      writesTarget.add(path.written().row().properties().getFirst());
      if (!lenient && !gatedPaths.containsKey(path.read().row().order())) {
        writesSource.add(path.read().row().properties().getFirst());
      }
    }
    for (final var sf : sourceFields) {
      if (effectiveDrops.contains(sf.name())) continue;
      writesTarget.add(renames.getOrDefault(sf.name(), sf.name()));
      writesTarget.addAll(renameFanouts.getOrDefault(sf.name(), List.of()));
      if (!lenient && !forwardOnlyTransforms.contains(sf.name())) writesSource.add(sf.name());
    }

    // The source properties the bridge reads by name: every one no drop, path, lenient fill or
    // derived getter takes.
    final var nonDroppedSourceFields = effectiveDrops.isEmpty()
      ? sourceFields
      : sourceFields
          .stream()
          .filter(f -> !effectiveDrops.contains(f.name()))
          .toList();
    if (
      !fieldTypesNameable(source, target, nonDroppedSourceFields, targetFields, renames, forwardOnlyTransforms, pkg)
    ) return;
    // The types each pair of properties is planned and read as, decided by the rule the runtime
    // pairs them by, and the casts that reading them through raw classes needs.
    final var ownConversions = new HashSet<>(transforms.keySet());
    ownConversions.addAll(viaMappers.keySet());
    final var viaLifts = viaLifts(source, target, sourceFields, targetFields, renames, viaMappers, bridgePackage);
    if (viaLifts == null) return;
    final var paired = pairedFields(
      source,
      target,
      sourceFields,
      nonDroppedSourceFields,
      targetFields,
      renames,
      ownConversions,
      viaLifts.keySet()
    );
    if (paired == null) return;
    final var viaCasts = viaCalls(
      source,
      target,
      sourceFields,
      targetFields,
      paired,
      renames,
      viaMappers,
      viaLifts,
      sourceRebuild,
      targetRebuild,
      bridgePackage,
      cfg.lenient()
    );
    if (viaCasts == null) return;
    // A property whose backward the bridge never calls is written back as a forward-only
    // transform's is: at its default in backward, and from the base in patch.
    final var unconvertedBack = new HashSet<>(forwardOnlyTransforms);
    unconvertedBack.addAll(viaCasts.uncalledBackwards());

    // Build per-field "read expression" recipes: identity, sub-pair recursion, or container lift.
    // The reads need to know how to convert each source-field-value into the matching target-field-
    // value (and vice versa). Per-field decisions can also enqueue new TypePairs to emit. Plans are
    // keyed by SOURCE field name; the target side is looked up via the rename map.
    planningBridge = qualifiedBridge;
    planningEdit = cfg.edits() || editPairs.contains(thisPair);
    planningReferences = planningEdit || thisPair.chain();
    planningOwnChain = thisPair.chain();
    // An edit mapper and a chain name a refused value by the property it was read from and its
    // position in a list. Only where the references a call makes are checked together, as in an
    // edit mapper and a chain building what may hold one, is each position also recorded on the
    // way in, for a reference refused once the conversion ends; the chain's own pair decides for
    // its lane.
    if (thisPair.chain() && chainOwned(cfg)) laneLocates.put(
      thisPair.lane(),
      EntityFacts.refersBelow(mirrorProps(), mirrorLinks().entities(), target.asType())
    );
    planningLocates = planningEdit || thisPair.chain();
    planningReferencesOpen = planningEdit || (thisPair.chain() && laneLocates.getOrDefault(thisPair.lane(), false));
    planningPinned = cfg.backReferences().get(target.getQualifiedName().toString());
    final var fieldPlans = planFields(
      source,
      target,
      paired.source(),
      paired.target(),
      renames,
      transforms,
      cfg.transformMethods(),
      viaMappers,
      viaLifts,
      pending,
      seen,
      lenient,
      pkg
    );
    if (fieldPlans == null) return;
    // A from whose value names the entity its target property refers to makes the reference as a
    // property of the same name would, through a method of the bridge its own method calls.
    final var referMethods = new ArrayList<String>();
    final var fromExtras = chainExtras.get(thisPair);
    if (fromExtras != null) {
      for (final var reference : fromExtras.references()) {
        final var tf = fieldByName(targetFields, reference.property());
        final var made = planReference(source, target, new Field(reference.read(), reference.type()), tf);
        if (REFUSED_REFERENCE.equals(made)) return;
        if (made == null) continue;
        referMethods.add(
          "  private static " +
            tf.type() +
            " " +
            FieldRows.referMethod(reference.property()) +
            "(final " +
            reference.type() +
            " v) {\n    return " +
            made +
            ".forward(v);\n  }\n"
        );
      }
    }
    final var nested = new LinkedHashMap<>(nestedElements);
    // A pair whose two sides can each reach themselves can be handed an object it is already
    // converting. Its forward and backward carry the path of objects being converted and pass it to
    // the sub-bridges on the same cycle; every other pair is emitted with no trace of it.
    final var guarded = guardsCycles(source, target);
    pathArg = guarded ? "__path" : null;
    erasingBridge = bridgeName;
    erasedArgumentUsed = false;
    orElseKinds.clear();
    elementsLocated = false;

    // readForward is called with TARGET field names (we walk targetFields). Injected targets
    // (constants, computes) take priority — they're forward-only literal/Supplier expressions with
    // no source counterpart. Otherwise reverse-rename to find the matching source field, then use
    // the source name to look up the plan and read the source.
    // Every source read is hoisted into one `final` local per field, and the conversion
    // expression references the local. Several plan shapes substitute their read expression more
    // than once (a null-guard plus the guarded use), which is only sound when
    // the expression is a plain accessor: a defensive-copy getter would copy twice, a lazy-loading
    // proxy would resolve twice, and a volatile-backed getter can legally return null on the
    // second load after a non-null first — turning the emitted null-guard into an NPE. Reading
    // once into a local makes every downstream duplication a local reference. The patch emitter
    // established the idiom with its __pp_ prelude.
    final var forwardLocals = new LinkedHashMap<String, String>();
    final var forwardPaths = new HashMap<String, SourcePathPlan>();
    pathFields.clear();
    for (final var path : sourcePaths) forwardPaths.put(path.row().target(), path);
    // Each gate is tested by a helper of its own, numbered in the order the rows reach it.
    final var gateHelpers = new LinkedHashMap<FieldRows.Gate, Integer>();
    final Function<FieldRows.Gate, String> tested = gate ->
      "__when" + gateHelpers.computeIfAbsent(gate, unused -> gateHelpers.size()) + "(s)";
    // What a target property holds without the row that fills it: the source property it pairs
    // with, converted, or its null value where it pairs with none, which for a constant or a
    // computed value is a default-tree instance of a record, as the runtime mapper starts it.
    final var unfilled = new LinkedHashMap<String, String>();
    for (final var gated : gatedTargets.keySet()) {
      final var srcName = reverseRenames.getOrDefault(gated, gated);
      if (hasField(paired.source(), srcName) && fieldPlans.containsKey(srcName)) continue;
      final var tree = defaultTree(fieldByName(targetFields, gated).type(), new HashSet<>(), new HashSet<>());
      if (tree == null) {
        error(
          source,
          "when(...) gates a row filling '" +
            gated +
            "', which no source property of its name fills, so where the predicate rejects the source" +
            " the runtime mapper fills it with a default-tree instance of " +
            fieldByName(targetFields, gated).type() +
            "; the generated bridge builds that instance only of a public record of records and" +
            " values, so fill '" +
            gated +
            "' without when(...), or give it a source property of its name"
        );
        return;
      }
      unfilled.put(gated, tree);
    }
    final Function<String, String> readPaired = targetName -> {
      final var srcName = reverseRenames.getOrDefault(targetName, targetName);
      pathFields.putIfAbsent(targetName, srcName);
      final var sf = fieldByName(paired.source(), srcName);
      final var local = "__fs_" + srcName;
      forwardLocals.putIfAbsent(
        local,
        declarable(sf.type()) +
          " " +
          local +
          " = " +
          paired.castInto(paired.sourceReads(), srcName, readExpr(source, "s", sf)) +
          ";"
      );
      final var read = local;
      final var plan = fieldPlans.get(srcName);
      // A via row's class is user code with no guaranteed null tolerance — auto-derived
      // sub-bridges open with their own null guard, a user class may not — so the call is
      // null-gated here. Both mentions reference the hoisted local, so nothing is re-read.
      //
      // A primitive local is skipped: it cannot hold null, and `int == null` is not legal Java,
      // so emitting the gate there produces a generated file that does not compile.
      if (plan.userSuppliedBridge() && !sf.type().getKind().isPrimitive()) {
        final var located = located(srcName, plan, read, value ->
          applyForward(srcName, plan, paired.castInto(viaCasts.forwardCasts(), srcName, value))
        );
        return "(" + local + " == null ? null : " + located + ")";
      }
      return paired.castInto(
        paired.forwardCasts(),
        targetName,
        paired.checkedInto(
          paired.forwardChecks(),
          targetName,
          located(srcName, plan, read, value -> applyForward(srcName, plan, value))
        )
      );
    };
    final Function<String, String> readForwardPlain = targetName -> {
      final var path = forwardPaths.get(targetName);
      if (path != null) {
        pathFields.put(targetName, path.row().properties().getFirst());
        final var read = pathRead(path, forwardLocals, paired, sourceFields, source);
        final var gate = gatedPaths.get(path.row().order());
        if (gate == null) return read;
        final var srcName = reverseRenames.getOrDefault(targetName, targetName);
        final var otherwise =
          hasField(paired.source(), srcName) && fieldPlans.containsKey(srcName)
            ? readPaired.apply(targetName)
            : defaultLiteralFor(fieldByName(targetFields, targetName).type());
        return "(" + tested.apply(gate) + " ? " + read + " : " + otherwise + ")";
      }
      if (parsedConstants.containsKey(targetName)) return parsedConstants.get(targetName);
      final var gate = gatedTargets.get(targetName);
      final var filled = computes.containsKey(targetName)
        ? "__cp_" + targetName + ".get()"
        : computedFrom.get(targetName);
      if (filled != null && gate == null) return filled;
      if (filled != null) {
        final var otherwise = unfilled.containsKey(targetName)
          ? unfilled.get(targetName)
          : readPaired.apply(targetName);
        return "(" + tested.apply(gate) + " ? " + filled + " : " + otherwise + ")";
      }
      return readPaired.apply(targetName);
    };
    // Each target path writes its value through the path, over the value of the target property it
    // starts at, in the order the rows came: a source property's, or the value a source path reads
    // for a row with a path on each side.
    final var readThrough = new IdentityHashMap<TargetPathPlan, SourcePathPlan>();
    final var writtenThrough = new IdentityHashMap<SourcePathPlan, TargetPathPlan>();
    final var everyTargetPath = new ArrayList<>(targetPaths);
    final var everySourcePath = new ArrayList<>(sourcePaths);
    for (final var path : pathsToPaths) {
      readThrough.put(path.written(), path.read());
      writtenThrough.put(path.read(), path.written());
      everyTargetPath.add(path.written());
      everySourcePath.add(path.read());
    }
    everyTargetPath.sort(Comparator.comparingInt(path -> path.row().order()));
    everySourcePath.sort(Comparator.comparingInt(path -> path.row().order()));
    final var writtenTargets = new LinkedHashMap<String, List<TargetPathPlan>>();
    for (final var path : everyTargetPath) {
      writtenTargets.computeIfAbsent(path.row().properties().getFirst(), unused -> new ArrayList<>()).add(path);
    }
    final var extras = chainExtras.get(thisPair);
    final var throughDefaults = extras == null ? Map.<String, String>of() : extras.throughDefaults();
    final Function<String, String> readForward = targetName -> {
      final var paths = writtenTargets.get(targetName);
      if (paths == null) {
        final var read = readForwardPlain.apply(targetName);
        final var helper = throughDefaults.get(targetName);
        return helper == null ? read : helper + "(" + read + ")";
      }
      var written = targetPathRoots.contains(targetName)
        ? defaultLiteralFor(fieldByName(targetFields, targetName).type())
        : readForwardPlain.apply(targetName);
      for (final var path : paths) {
        final var from = readThrough.get(path);
        final var value =
          from != null
            ? pathRead(from, forwardLocals, paired, sourceFields, source)
            : rootRead(path.row().source(), forwardLocals, paired, sourceFields, source);
        final var gate = gatedPaths.get(path.row().order());
        // A gated write is made over the property's value so far, held in a local of its own,
        // which
        // stays the value where the predicate rejects the source.
        if (gate != null) {
          final var held = "__gw" + path.row().order();
          forwardLocals.put(
            held,
            declarable(fieldByName(targetFields, targetName).type()) + " " + held + " = " + written + ";"
          );
          written = held;
        }
        final var through =
          path.row().properties().size() == 1 ? value : "__tw" + path.index() + "_1(" + written + ", " + value + ")";
        written = gate == null ? through : "(" + tested.apply(gate) + " ? " + through + " : " + written + ")";
      }
      return written;
    };
    // readBackward is called with SOURCE field names. For drops AND forward-only transforms, emit
    // the type's zero value — both mechanisms have no defined backward and the source slot must be
    // filled with something. Otherwise forward-rename the source name to find the matching target
    // field for the read.
    final var backwardLocals = new LinkedHashMap<String, String>();
    final Function<String, String> readBackwardPlain = sourceName -> {
      if (effectiveDrops.contains(sourceName)) return defaultLiteralFor(fieldByName(sourceFields, sourceName).type());
      if (unconvertedBack.contains(sourceName)) return defaultLiteralFor(fieldByName(sourceFields, sourceName).type());
      final var tgtName = renames.getOrDefault(sourceName, sourceName);
      final var tf = fieldByName(paired.target(), tgtName);
      final var local = "__bt_" + sourceName;
      backwardLocals.putIfAbsent(
        local,
        declarable(tf.type()) +
          " " +
          local +
          " = " +
          paired.castInto(paired.targetReads(), tgtName, readExpr(target, "t", tf)) +
          ";"
      );
      final var plan = fieldPlans.get(sourceName);
      // Same user-bridge null gate as readForward, skipped for a primitive for the same reason.
      if (plan.userSuppliedBridge() && !tf.type().getKind().isPrimitive()) {
        final var handed = paired.castInto(viaCasts.backwardCasts(), sourceName, local);
        return "(" + local + " == null ? null : " + applyBackward(sourceName, plan, handed) + ")";
      }
      return paired.castInto(
        paired.backwardCasts(),
        sourceName,
        paired.checkedInto(paired.backwardChecks(), sourceName, applyBackward(sourceName, plan, local))
      );
    };
    // A strict bridge writes each source path's value back through the path, over the first
    // property's own value, in the order the rows came: a target property's, or the value a target
    // path reads for a row with a path on each side. A lenient bridge's backward is lossy and
    // writes
    // nothing through a path.
    final var writtenPaths = new LinkedHashMap<String, List<SourcePathPlan>>();
    if (!lenient) {
      for (final var path : everySourcePath) {
        if (gatedPaths.containsKey(path.row().order())) continue;
        writtenPaths.computeIfAbsent(path.row().properties().getFirst(), unused -> new ArrayList<>()).add(path);
      }
    }
    // A strict bridge reads a source property a target path fills back through the last such path,
    // a null object on the way read as null. A lenient bridge's backward is lossy and reads nothing
    // through a path.
    final var readTargets = new LinkedHashMap<String, TargetPathPlan>();
    if (!lenient) {
      for (final var path : targetPaths) {
        if (!gatedPaths.containsKey(path.row().order())) readTargets.put(path.row().source(), path);
      }
    }
    final Function<String, String> readBackward = sourceName -> {
      final var readBack = readTargets.get(sourceName);
      final var paths = writtenPaths.get(sourceName);
      if (paths == null) {
        return readBack != null
          ? targetRead(readBack, backwardLocals, "t", "__bt_", paired, targetFields, target)
          : readBackwardPlain.apply(sourceName);
      }
      final var sf = fieldByName(sourceFields, sourceName);
      var written =
        readBack != null
          ? targetRead(readBack, backwardLocals, "t", "__bt_", paired, targetFields, target)
          : pathConsumed.contains(sourceName)
            ? defaultLiteralFor(sf.type())
            : readBackwardPlain.apply(sourceName);
      for (final var path : paths) {
        final var from = writtenThrough.get(path);
        final String value;
        if (from != null) {
          value = targetRead(from, backwardLocals, "t", "__bt_", paired, targetFields, target);
        } else {
          final var filled = fieldByName(targetFields, path.row().target());
          value = "__bp_" + filled.name();
          backwardLocals.putIfAbsent(
            value,
            declarable(filled.type()) + " " + value + " = " + readExpr(target, "t", filled) + ";"
          );
        }
        written =
          path.row().properties().size() == 1 ? value : "__pw" + path.index() + "_1(" + written + ", " + value + ")";
      }
      return written;
    };

    // Pass `source` as the annotation site so write-strategy errors land at the user's @Bridge
    // declaration rather than at `target` (which may be a third-party POJO with no annotation).
    // A transformed field's value is what its transform returns, which the transform check has
    // already held to the member it is written through; every other value has the field's own type.
    final var transformedTargets = new HashSet<String>();
    for (final var t : transforms.keySet()) transformedTargets.addAll(targetsOf.apply(t));
    final var transformedSources = new HashSet<>(transforms.keySet());
    transformedSources.removeAll(forwardOnlyTransforms);
    // What each transform hands the setter it writes through, by the field written: the target's
    // field forward, the source's backward. A transform whose result type this cannot read is left
    // out, and its call binds by that result as it is.
    final var forwardGives = new HashMap<String, TypeMirror>();
    final var backwardGives = new HashMap<String, TypeMirror>();
    // Fields whose value reaches the setter as a reference that may be null although the field's
    // own type is primitive: a via row's result, which the read gates on a null source.
    final var referenceTargets = new HashSet<String>();
    final var referenceSources = new HashSet<String>();
    for (final var entry : fieldPlans.entrySet()) {
      if (!entry.getValue().userSuppliedBridge()) continue;
      final var sourceName = entry.getKey();
      final var targetName = renames.getOrDefault(sourceName, sourceName);
      if (!fieldByName(sourceFields, sourceName).type().getKind().isPrimitive()) {
        referenceTargets.addAll(targetsOf.apply(sourceName));
      }
      final var tf = targetFields
        .stream()
        .filter(f -> f.name().equals(targetName))
        .findFirst()
        .orElse(null);
      if (tf != null && !tf.type().getKind().isPrimitive()) referenceSources.add(sourceName);
    }
    for (final var t : transforms.keySet()) {
      final var usingEl = processingEnv.getElementUtils().getTypeElement(transforms.get(t));
      if (usingEl == null) continue;
      final var targetName = renames.getOrDefault(t, t);
      final var sf = fieldByName(sourceFields, t);
      final var tf = targetFields
        .stream()
        .filter(f -> f.name().equals(targetName))
        .findFirst()
        .orElse(null);
      final var method = cfg.transformMethods().get(t);
      final var qualified = method != null && !method.isEmpty();
      final var forward = transformGives(
        usingEl,
        qualified ? method : "forward",
        heldAs(sf.type()),
        bridgePackage,
        !qualified,
        1
      );
      if (forward != null) for (final var each : targetsOf.apply(t)) forwardGives.put(each, forward);
      if (qualified || forwardOnlyTransforms.contains(t) || tf == null) continue;
      final var backward = transformGives(usingEl, "backward", heldAs(tf.type()), bridgePackage, true, 0);
      if (backward != null) backwardGives.put(t, backward);
    }
    // A via row's result is written as a transform's is: through the member the property's type
    // chooses, after a check of its class where the mapper's method returns a wider type, and only
    // where its type arguments can be shown to fit that member's; any other result is refused by
    // the mapper's name. One whose mapper converts each element of a container is left as it is.
    // A primitive result is written as Java's assignment converts it, and refused by name where no
    // assignment conversion takes it.
    //
    // A method returning a primitive is called behind the null gate of a property of a reference
    // type, so the value the bridge writes is that primitive's wrapper, null for a null property,
    // and it is written as a wrapper result is: the member's default for a record component, a
    // constructor or a builder, and no write through a setter. Patch calls the method only on a
    // value it has tested for null, so what it writes stays the primitive.
    final var gatedForward = new HashMap<String, TypeMirror>();
    final var gatedBackward = new HashMap<String, TypeMirror>();
    // The directions in which a via row's call is unchecked: a result of a generic class used raw
    // written where the class takes type arguments, or a call handed such a value where its
    // parameter gives the class type arguments.
    final var uncheckedVia = new HashSet<String>();
    for (final var v : viaMappers.keySet()) {
      if (viaLifts.containsKey(v) || !hasField(sourceFields, v)) continue;
      final var mapper = processingEnv.getElementUtils().getTypeElement(viaMappers.get(v));
      if (mapper == null) continue;
      final var targetName = renames.getOrDefault(v, v);
      final var tf = targetFields
        .stream()
        .filter(f -> f.name().equals(targetName))
        .findFirst()
        .orElse(null);
      final var handed = heldAs(fieldByName(sourceFields, v).type());
      // The resolver binds no method whose one parameter is its own type variable, which javac
      // infers from the value handed to it; such a method is held to the same rule, as inferred.
      // A method javac binds to the value only through a cast is the one the call reaches.
      final var forward =
        resolvedFn(mapper, "forward", handed, bridgePackage) instanceof Resolution.Bound bound
          ? bound
          : viaCasts.forwardReached().containsKey(v)
            ? new Resolution.Bound(viaCasts.forwardReached().get(v))
            : inferringFn(mapper, "forward", handed, bridgePackage);
      if (forward instanceof Resolution.Bound bound && !bound.member().getReturnType().getKind().isPrimitive()) {
        for (final var written : targetsOf.apply(v)) {
          final var result = viaResult(
            viaSite(v, source, target),
            mapper,
            "forward",
            bound.member(),
            handed,
            target,
            targetRebuild,
            written,
            bridgePackage
          );
          if (result.refusal() != null) {
            error(source, result.refusal());
            return;
          }
          if (result.unchecked()) uncheckedVia.add("forward");
          forwardGives.put(written, result.gives());
          transformedTargets.add(written);
        }
      } else if (forward instanceof Resolution.Bound bound) {
        final var returned = bound.member().getReturnType();
        for (final var written : targetsOf.apply(v)) {
          final var refusal = primitiveResultRefusal(
            source,
            target,
            "target",
            target,
            targetRebuild,
            written,
            returned,
            bridgePackage
          );
          if (refusal != null) {
            error(source, refusal);
            return;
          }
        }
        if (!handed.getKind().isPrimitive()) {
          final var wrapper = boxedResult(returned);
          for (final var written : targetsOf.apply(v)) gatedForward.put(written, wrapper);
        }
      }
      if (tf == null || viaCasts.uncalledBackwards().contains(v)) continue;
      final var given = heldAs(tf.type());
      final var backward =
        resolvedFn(mapper, "backward", given, bridgePackage) instanceof Resolution.Bound bound
          ? bound
          : viaCasts.backwardReached().containsKey(v)
            ? new Resolution.Bound(viaCasts.backwardReached().get(v))
            : inferringFn(mapper, "backward", given, bridgePackage);
      if (backward instanceof Resolution.Bound bound && !bound.member().getReturnType().getKind().isPrimitive()) {
        final var result = viaResult(
          viaSite(v, source, target),
          mapper,
          "backward",
          bound.member(),
          given,
          source,
          sourceRebuild,
          v,
          bridgePackage
        );
        if (result.refusal() != null) {
          error(source, result.refusal());
          return;
        }
        if (result.unchecked()) uncheckedVia.add("backward");
        backwardGives.put(v, result.gives());
        transformedSources.add(v);
      } else if (backward instanceof Resolution.Bound bound) {
        final var returned = bound.member().getReturnType();
        final var refusal = primitiveResultRefusal(
          source,
          target,
          "source",
          source,
          sourceRebuild,
          v,
          returned,
          bridgePackage
        );
        if (refusal != null) {
          error(source, refusal);
          return;
        }
        if (!given.getKind().isPrimitive()) gatedBackward.put(v, boxedResult(returned));
      }
    }
    final var forwardWritten = new HashSet<>(transformedTargets);
    forwardWritten.addAll(gatedForward.keySet());
    final var forwardResults = new HashMap<>(forwardGives);
    forwardResults.putAll(gatedForward);
    // A chain writes a value of the property's type, by a word or from the source property of its
    // name, through a setter that takes a class narrower than the getter's with a cast, as the
    // runtime writer passes the value to that setter and fails as it does where the value is of
    // another class. A property typed with type arguments is a container or an Optional, which the
    // generated mapper rebuilds as its own type, so its setter keeps the refusal.
    if (chainLane()) {
      for (final var filled : targetFields) {
        final var name = filled.name();
        if (
          forwardWritten.contains(name) ||
          setterRefusal(target, name, false) == null ||
          setterRefusal(target, name, true) != null ||
          setterChoice(target, name).fit() != SetterFit.NARROWS ||
          (filled.type() instanceof DeclaredType declared && !declared.getTypeArguments().isEmpty())
        ) {
          continue;
        }
        forwardWritten.add(name);
        forwardResults.put(name, filled.type());
      }
    }
    final var backwardWritten = new HashSet<>(transformedSources);
    backwardWritten.addAll(gatedBackward.keySet());
    final var backwardResults = new HashMap<>(backwardGives);
    backwardResults.putAll(gatedBackward);
    for (final var path : sourcePaths) {
      final var filled = fieldByName(targetFields, path.row().target());
      final var read = pathLeaf(path);
      if (filled.type().getKind().isPrimitive() && !read.getKind().isPrimitive()) {
        forwardWritten.add(filled.name());
        forwardResults.put(filled.name(), read);
      }
    }
    // The type of the value a target path writes, and of the one a source path writes back.
    final Function<TargetPathPlan, TypeMirror> givenForward = path ->
      readThrough.containsKey(path)
        ? pathLeaf(readThrough.get(path))
        : fieldByName(sourceFields, path.row().source()).type();
    final Function<SourcePathPlan, TypeMirror> givenBackward = path ->
      writtenThrough.containsKey(path)
        ? targetLeaf(writtenThrough.get(path), targetFields)
        : fieldByName(targetFields, path.row().target()).type();
    for (final var paths : writtenTargets.entrySet()) {
      final var last = paths.getValue().getLast();
      final var filled = fieldByName(targetFields, paths.getKey());
      final var given = givenForward.apply(last);
      if (
        last.row().properties().size() == 1 && filled.type().getKind().isPrimitive() && !given.getKind().isPrimitive()
      ) {
        forwardWritten.add(filled.name());
        forwardResults.put(filled.name(), given);
      }
    }
    for (final var readBack : readTargets.values()) {
      final var into = fieldByName(sourceFields, readBack.row().source());
      final var read = targetLeaf(readBack, targetFields);
      if (into.type().getKind().isPrimitive() && !read.getKind().isPrimitive()) {
        backwardWritten.add(into.name());
        backwardResults.put(into.name(), read);
      }
    }
    for (final var paths : writtenPaths.entrySet()) {
      final var last = paths.getValue().getLast();
      final var root = fieldByName(sourceFields, paths.getKey());
      final var given = givenBackward.apply(last);
      if (
        last.row().properties().size() == 1 && root.type().getKind().isPrimitive() && !given.getKind().isPrimitive()
      ) {
        backwardWritten.add(root.name());
        backwardResults.put(root.name(), given);
      }
    }
    // A strategy the field's writeBeans default names that builds no side of the pair the mapper
    // builds is refused as the runtime refuses it: the target, and the source where backward
    // rebuilds it.
    final var targetUnbuilt = defaultUnbuilt(cfg, source, target, target, targetFields, targetRebuild);
    if (targetUnbuilt != null) {
      error(source, targetUnbuilt);
      return;
    }
    final var sourceUnbuilt = lenient ? null : defaultUnbuilt(cfg, source, target, source, sourceFields, sourceRebuild);
    if (sourceUnbuilt != null) {
      error(source, sourceUnbuilt);
      return;
    }
    // How each collection either direction writes is tied to its owner, decided once for the
    // rebuilds, into and patchInto, as the runtime mapper decides it.
    final var linked = pairLinks(
      source,
      target,
      sourceFields,
      targetFields,
      renames,
      drops,
      viaMappers,
      cfg,
      lenient,
      targetRebuild,
      sourceRebuild
    );
    if (linked == null) return;
    // A chain converts the properties of one name first and the words after them, as the runtime
    // path does, so of two refusals in one value both paths name the same one.
    wordFilled = chainLane() ? unwalkedTarget : null;
    final String builtForward;
    try {
      builtForward = buildExpr(
        target,
        readForward,
        targetFields,
        writeStrategy,
        source,
        targetRebuild.withAdders(PairLinks.adders(linked.target())),
        pkg,
        forwardWritten,
        forwardResults,
        referenceTargets,
        target,
        writesTarget
      );
    } finally {
      wordFilled = null;
    }
    if (builtForward == null) return;
    // A pair only chains reach is read and never rebuilt: its backward refuses, and it has no
    // patch.
    final var readOnly = chainLane();
    final var builtBackward = readOnly
      ? "{ throw new UnsupportedOperationException(" +
        literal(
          bridgeNameOf(source, target).simple() + " converts forward only: a map(...).to(...) mapper has no backward"
        ) +
        "); }"
      : buildExpr(
          source,
          readBackward,
          sourceFields,
          sourceWriteStrategy,
          source,
          sourceRebuild.withAdders(PairLinks.adders(linked.source())),
          pkg,
          backwardWritten,
          backwardResults,
          referenceSources,
          target,
          writesSource
        );
    if (builtBackward == null) return;
    final var forwardBody = pointingBack(withPrelude(forwardLocals, builtForward), linked.forwardPointBack());
    final var backwardBody = pointingBack(withPrelude(backwardLocals, builtBackward), linked.backwardPointBack());
    // Patch emits a sparse overlay: for each source field, read from `partial` (the user's
    // partially-populated target) when the target's component is non-null, else fall back to the
    // corresponding read on `base`. Primitive target components are always treated as
    // patch-present (matching runtime TwoWayMapper#patch semantics: a boxed primitive is never
    // null).
    //
    // P5-DBL: each reference-type source slot references its partial.field() value twice
    // (null-check + convert call). Calling partial.<getter>() that many times is safe for record
    // accessors but unsafe for bean getters with side effects (lazy-init, audit logging,
    // counters). We avoid double-evaluation by precomputing one local per source field in a
    // prelude block, then referencing the locals in the conditional. The prelude is collected
    // here as patchLocals (declarations) keyed by source field name.
    final var patchLocals = new LinkedHashMap<String, String>();
    final Function<String, String> readPatchPlain = sourceName -> {
      final var sf = fieldByName(sourceFields, sourceName);
      final var baseRead = readExpr(source, "base", sf);
      if (effectiveDrops.contains(sourceName)) return baseRead;
      if (unconvertedBack.contains(sourceName)) return baseRead;
      final var tgtName = renames.getOrDefault(sourceName, sourceName);
      final var tf = fieldByName(paired.target(), tgtName);
      final var plan = fieldPlans.get(sourceName);
      final var partialReadExpr = paired.castInto(paired.targetReads(), tgtName, readExpr(target, "partial", tf));
      // A wrapper result, or a result typed by its method's own variable, written into a
      // primitive property is coalesced on the partial's side alone, through a null-coalesce
      // or a checked unboxing. The base's own value is read as the primitive it is and never
      // boxed. A setter skips a null result, which an expression cannot, so its write is a
      // statement of its own (patchSplits).
      final var gives = transformedSources.contains(sourceName) ? backwardGives.get(sourceName) : null;
      final var unboxed = sf.type().getKind().isPrimitive() && unboxedThroughCheck(gives, sf.type());
      // Primitive target components autobox to non-null wrappers on read — always patch them
      // from a partial that exists. A null partial overlays nothing, so base supplies every
      // slot.
      if (tf.type().getKind().isPrimitive()) {
        final var converted = applyBackward(sourceName, plan, partialReadExpr);
        if (unboxed) return patchUnboxed(sourceName, "partial", converted, baseRead, gives, sf.type());
        return "(partial == null ? " + baseRead + " : " + converted + ")";
      }
      // Reference-type slots: precompute partial.<getter>() once into __pp_<sourceName>.
      final var pLocal = "__pp_" + sourceName;
      patchLocals.put(
        pLocal,
        declarable(tf.type()) + " " + pLocal + " = partial == null ? null : " + partialReadExpr + ";"
      );
      // A non-null partial slot is written WHOLE: every plan routes through applyBackward, so a
      // nested component converts via the sub-bridge's backward rather than a recursive
      // sub-patch. TwoWayMapper#patch documents whole-value writes for nested components, and a
      // sub-patch would both deep-merge and — because its base == null guard returns base —
      // silently drop the partial's value whenever the base slot is null.
      final var partialRead = applyBackward(
        sourceName,
        plan,
        plan.userSuppliedBridge() ? paired.castInto(viaCasts.backwardCasts(), sourceName, pLocal) : pLocal
      );
      final var checkedPartial = paired.checkedInto(paired.backwardChecks(), sourceName, partialRead);
      if (unboxed) {
        return paired.castInto(
          paired.backwardCasts(),
          sourceName,
          patchUnboxed(sourceName, pLocal, checkedPartial, baseRead, gives, sf.type())
        );
      }
      // A toOrElse default is a forward-direction null-coalesce, and its row's backward is the
      // identity: a slot null in both partial and base stays null rather than taking the
      // default
      // on a field the caller never wrote.
      return paired.castInto(
        paired.backwardCasts(),
        sourceName,
        "(" + pLocal + " != null ? " + checkedPartial + " : " + baseRead + ")"
      );
    };
    // Patch writes each non-null value of a path's target property back through the path, over the
    // first property as patch rebuilds it, in the order the rows came. A row with a path on each
    // side takes no part in patch, which overlays target properties, as the runtime mapper's patch
    // does.
    final Function<String, String> readPatch = sourceName -> {
      final var sf = fieldByName(sourceFields, sourceName);
      // A property a target path fills is read back through the path first, as the rebuild
      // reads
      // it, and the source paths through it are written over that, as backward writes them.
      final var readBack = readTargets.get(sourceName);
      String readBackValue = null;
      if (readBack != null) {
        final var leaf = targetRead(readBack, patchLocals, "partial", "__ppt_", paired, targetFields, target);
        final var base = targetPathSources.contains(sourceName)
          ? readExpr(source, "base", sf)
          : readPatchPlain.apply(sourceName);
        readBackValue = "(" + leaf + " != null ? " + leaf + " : " + base + ")";
      }
      final var paths = writtenPaths
        .getOrDefault(sourceName, List.of())
        .stream()
        .filter(path -> !writtenThrough.containsKey(path))
        .toList();
      if (paths.isEmpty()) return readBackValue != null ? readBackValue : readPatchPlain.apply(sourceName);
      var written =
        readBackValue != null
          ? readBackValue
          : pathConsumed.contains(sourceName)
            ? readExpr(source, "base", sf)
            : readPatchPlain.apply(sourceName);
      var step = 0;
      for (final var path : paths) {
        final var filled = fieldByName(targetFields, path.row().target());
        final var local = "__ppt_" + filled.name();
        patchLocals.putIfAbsent(
          local,
          declarable(boxedIfPrimitive(filled.type())) +
            " " +
            local +
            " = partial == null ? null : " +
            readExpr(target, "partial", filled) +
            ";"
        );
        final var current = "__pc_" + sourceName + "_" + step++;
        patchLocals.put(current, declarable(sf.type()) + " " + current + " = " + written + ";");
        final var through =
          path.row().properties().size() == 1 ? local : "__pw" + path.index() + "_1(" + current + ", " + local + ")";
        written = "(" + local + " != null ? " + through + " : " + current + ")";
      }
      return written;
    };
    // The runtime mapper's patch converts each partial slot as a conversion of its own, so each
    // call starts an empty path.
    pathArg = guarded ? FRESH_PATH : null;
    // Patch writes a conditional between the backward result and the base's own value, whose type
    // is the backward result's where the property's type widens to it. Where that result is wider
    // than the setter chosen from the property's type, patch casts to that setter as backward
    // does. A result that reaches the member only through a check is checked as backward checks
    // it, whatever the two join into: the join is a supertype of the property's own type, which a
    // cast to the member's class can always narrow. Every other value is written as it is.
    final var patchCasts = new HashMap<String, TypeMirror>();
    for (final var entry : backwardGives.entrySet()) {
      if (!transformedSources.contains(entry.getKey()) || !hasField(sourceFields, entry.getKey())) continue;
      final var property = fieldByName(sourceFields, entry.getKey()).type();
      final var slot = heldAs(writeSlotType(source, sourceRebuild, entry.getKey(), entry.getValue(), bridgePackage));
      final var parameter = chosenParameter(source, sourceRebuild, entry.getKey(), slot);
      final var assignable = processingEnv.getTypeUtils().isAssignable(heldAs(property), entry.getValue());
      final var setters = sourceRebuild.kind() == Rebuild.Kind.SETTERS;
      if (
        (assignable && setters && castsToChosen(entry.getValue(), parameter)) ||
        reachesByCheck(entry.getValue(), parameter)
      ) {
        patchCasts.put(entry.getKey(), entry.getValue());
      }
    }
    patchSplits = new HashMap<>();
    patchSetters = sourceRebuild.kind() == Rebuild.Kind.SETTERS;
    patchOwner = source;
    final var patchInner = readOnly
      ? "null"
      : buildExpr(
          source,
          readPatch,
          sourceFields,
          sourceWriteStrategy,
          source,
          sourceRebuild.withAdders(PairLinks.adders(linked.source())),
          null,
          patchCasts.keySet(),
          patchCasts,
          Set.of(),
          target,
          writesSource
        );
    patchSplits = Map.of();
    pathArg = guarded ? "__path" : null;
    if (patchInner == null) return;
    // Wrap the inner expression in a block prelude carrying the precomputed locals so the final
    // emitted body has the right shape: { final <type> __pp_X = ...; ... return <inner>; }
    final String patchBody;
    if (patchLocals.isEmpty()) {
      patchBody = patchInner;
    } else {
      final var sb = new StringBuilder("{ ");
      for (final var decl : patchLocals.values()) sb.append("final ").append(decl).append(" ");
      // If the inner expression is already a block (POJO writeStrategy path: "{ ...; return out;
      // }"),
      // strip both braces and inline the body so we don't double-close the outer block. The
      // .trim() on the brace check is a safety net: if any future buildExpr emit path prepends
      // whitespace, the brace detection still recognises the block shape rather than silently
      // falling through to the expression branch and generating non-compiling output.
      final var trimmedInner = patchInner.trim();
      if (trimmedInner.startsWith("{") && trimmedInner.endsWith("}")) {
        final var stripped = trimmedInner.substring(1, trimmedInner.length() - 1).trim();
        sb.append(stripped).append(" }");
        patchBody = sb.toString();
      } else {
        sb.append("return ").append(patchInner).append("; }");
        patchBody = sb.toString();
      }
    }

    // A row writing through a path of the source names no property of it.
    final var hasPathRows = !writtenPaths.isEmpty() || !readTargets.isEmpty();

    final var pathWriters = new ArrayList<String>();
    for (final var paths : writtenPaths.values()) {
      for (final var path : paths) {
        final var written = pathWriters(path, source, givenBackward.apply(path));
        if (written == null) return;
        pathWriters.addAll(written);
      }
    }
    for (final var path : everyTargetPath) {
      final var written = writers(
        "__tw" + path.index(),
        path.row().properties(),
        path.row().methods(),
        path.levels(),
        path.rebuilds(),
        path.levelTypes(),
        path.strategies(),
        givenForward.apply(path),
        source
      );
      if (written == null) return;
      pathWriters.addAll(written);
    }

    // The target properties the bridge writes, which into updates: every one but a derived getter
    // nothing fills. A strict bridge updates a target in place itself where generated code can.
    final var intoNames = new ArrayList<String>();
    for (final var f : targetFields) {
      if (unedited.contains(f.name())) continue;
      if (!unwritten.targets().contains(f.name()) && !pointedTargets.contains(f.name())) intoNames.add(f.name());
    }
    // An edit mapper writes a target path into the objects a target holds, which generated code
    // does not yet do, so such an edit bridge writes nothing in place and its field's mapper runs
    // the runtime path's into and patchInto.
    final var editTargetPaths = cfg.edits() && (!targetPaths.isEmpty() || !pathsToPaths.isEmpty());
    // A collection whose elements convert through a generated bridge, a nested pair's or the one a
    // via row's mapper field declares, is handed that bridge's conversion of one element for the
    // container policy, and the source's container its value was converted from.
    final var intoElements = new LinkedHashMap<String, String>();
    final var intoSent = new LinkedHashMap<String, String>();
    final var writeSent = new LinkedHashMap<String, String>();
    for (final var entry : fieldPlans.entrySet()) {
      // A list converted into a set, or a set into a list, converts its elements through the
      // element bridge its nested class names.
      final var reshaped =
        entry.getValue().kind() == FieldPlan.Kind.RESHAPE ? nestedElements.get(entry.getValue().subBridgeName()) : null;
      final var plan = reshaped == null ? entry.getValue() : reshaped.plan();
      if (plan.kind() != FieldPlan.Kind.LIST && plan.kind() != FieldPlan.Kind.SET && reshaped == null) continue;
      final var elementBridge = elementBridges.contains(plan.subBridgeName())
        ? plan.subBridgeName()
        : viaBridge(viaMappers.get(entry.getKey()));
      if (elementBridge == null) continue;
      final var sourceName = entry.getKey();
      final var targetName = renames.getOrDefault(sourceName, sourceName);
      final var sf = fieldByName(sourceFields, sourceName);
      final var tf = fieldByName(targetFields, targetName);
      intoElements.put(targetName, elementBridge + ".INTO_ELEMENTS");
      intoSent.put(targetName, readExpr(source, "source", sf));
      writeSent.put(targetName, "sent == null ? null : " + readExpr(source, "((" + sourceFq + ") sent)", sf));
    }
    final var intoStatements =
      (lenient && !edits) || editTargetPaths
        ? null
        : intoStatements(
            source,
            target,
            target,
            targetFields,
            intoNames,
            linked.target(),
            linked.targetConstants(),
            true,
            "forward(source)",
            null,
            intoElements,
            intoSent,
            false,
            versionReads(source, versionChecks, "source")
          );
    // The second half of into, and of patchInto for every property patch overlays, over one
    // element: the check before it writes and the write, which a bridge whose pair converts the
    // elements of a collection hands the container policy. None where into or patchInto has none,
    // a write goes through adders, or a row writes through a path.
    final var writesInPlace = !((lenient && !edits) ||
      (hasPathRows && !edits) ||
      editTargetPaths ||
      !PairLinks.adders(linked.target()).isEmpty());
    final var writeConverted = !writesInPlace
      ? null
      : intoStatements(
          source,
          target,
          target,
          targetFields,
          intoNames,
          linked.target(),
          linked.targetConstants(),
          false,
          "produced",
          null,
          intoElements,
          writeSent,
          false,
          Map.of()
        );
    final var checkConverted = !writesInPlace
      ? null
      : intoStatements(
          source,
          target,
          target,
          targetFields,
          intoNames,
          linked.target(),
          linked.targetConstants(),
          false,
          "produced",
          null,
          intoElements,
          writeSent,
          true,
          versionReads(source, versionChecks, "((" + sourceFq + ") sent)", "sent")
        );
    // An edit mapper's patchInto writes what the partial sends, as into writes it: a property whose
    // row reads the partial is sent where that value is not null, and every one is written only
    // where the value forward gives it is not null, a primitive always. A container the partial
    // sends is written whole. Its patch lays the same overlay over a copy of the base.
    List<String> editPatchIntoBuilt = null;
    String editPatchBuilt = null;
    if (cfg.edits() && !editTargetPaths) {
      final var prelude = new ArrayList<String>();
      final var sentByPartial = editSentByPartial(
        source,
        target,
        sourceFields,
        targetFields,
        renames,
        cfg,
        sourcePaths,
        drops,
        prelude
      );
      final var patchFlags = new LinkedHashMap<String, String>();
      final var writes = new CollectionWrites<>(mirrorProps());
      for (var i = 0; i < intoNames.size(); i++) {
        final var name = intoNames.get(i);
        final var field = fieldByName(targetFields, name);
        final var fromPartial = sentByPartial.get(name);
        final var container = linked.target().containsKey(name) || writes.refilledInPlace(field.type());
        final var produced = field.type().getKind().isPrimitive() || container ? null : "__in" + i + " != null";
        patchFlags.put(name, joinedFlag(fromPartial, produced));
      }
      final var statements = intoStatements(
        source,
        target,
        target,
        targetFields,
        intoNames,
        linked.target(),
        linked.targetConstants(),
        true,
        "forward(partial)",
        patchFlags,
        intoElements,
        editSentReads(intoSent, sourceFields, source, renames),
        false,
        versionReads(source, versionChecks, "partial")
      );
      if (statements != null) {
        editPatchIntoBuilt = new ArrayList<>(prelude);
        editPatchIntoBuilt.addAll(statements);
      }
      final var flags = new LinkedHashMap<String, String>();
      final var patchPrelude = new ArrayList<>(prelude);
      for (final var name : intoNames) {
        final var field = fieldByName(targetFields, name);
        final var flag = "__es_" + name;
        final var produced = field.type().getKind().isPrimitive()
          ? null
          : readExpr(target, "__produced", field) + " != null";
        patchPrelude.add(
          "final boolean " + flag + " = __produced != null && " + joinedFlag(sentByPartial.get(name), produced) + ";"
        );
        flags.put(name, flag);
      }
      final var patched = buildExpr(
        target,
        name -> {
          final var field = fieldByName(targetFields, name);
          final var held = readExpr(target, "base", field);
          final var flag = flags.get(name);
          return flag == null ? held : "(" + flag + " ? " + readExpr(target, "__produced", field) + " : " + held + ")";
        },
        targetFields,
        writeStrategy,
        source,
        targetRebuild.withAdders(PairLinks.adders(linked.target())),
        null,
        Set.of(),
        Map.of(),
        Set.of(),
        target,
        writesTarget
      );
      if (patched == null) return;
      final var body = new StringBuilder(
        "{ final " + targetFq + " __produced = partial == null ? null : forward(partial); "
      );
      final var baseChecks = versionStatements(
        target,
        targetFields,
        "base",
        versionReads(source, versionChecks, "partial")
      );
      if (!baseChecks.isEmpty()) body
        .append("if (__produced != null && base != null) { ")
        .append(String.join(" ", baseChecks))
        .append(" } ");
      for (final var line : patchPrelude) body.append(line).append(" ");
      final var trimmed = patched.trim();
      if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
        body.append(trimmed, 1, trimmed.length() - 1).append(" }");
      } else {
        body.append("return ").append(patched).append("; }");
      }
      editPatchBuilt = body.toString().replaceAll("\\s+}$", " }");
    }
    final var editPatchIntoStatements = editPatchIntoBuilt;
    final var editPatchBody = editPatchBuilt;
    // Whether the bridge writes an edit mapper's target itself; its field's mapper runs the runtime
    // path's into, patchInto and patch otherwise.
    final var writesEdits = !cfg.edits()
      ? 0
      : (intoStatements != null ? 1 : 0) + (editPatchIntoStatements != null ? 2 : 0) + (editPatchBody != null ? 4 : 0);

    // Carrier-form bridges live in the carrier's package, unreachable by the source-keyed runtime
    // probe — register a ServiceLoader provider so mapperForward discovers them by (source,
    // target).
    if (carrierEl != null) {
      emitBridgeProvider(
        source,
        target,
        bridgeName,
        pkg,
        cfgForEmission,
        intoNames,
        intoStatements != null,
        cfg.edits() && writesEdits == 7
      );
      emitCarrierMarker(source, target, carrierEl, qualifiedBridge);
    }

    final var imports = new TreeSet<>(importsFor(fieldPlans));
    imports.add("io.github.eschizoid.telescope.Telescope");
    imports.add("io.github.eschizoid.telescope.conversion.BridgeFn");
    writeClass(
      qualifiedBridge,
      bridgeName,
      imports,
      chainOwned(cfg)
        ? "Generated by telescope-codegen for the mapper " +
          cfg.carrierFq().substring(cfg.carrierFq().lastIndexOf('.') + 1) +
          "." +
          cfg.declaringField() +
          "."
        : chainLane()
          ? "Generated by telescope-codegen for types a map(...).to(...) mapper reaches, " +
            source.getSimpleName() +
            " to " +
            target.getSimpleName() +
            "."
          : "Generated by telescope-codegen for @Bridge " +
            source.getSimpleName() +
            (configsByPair.containsKey(thisPair) ? "." : " (auto-generated for nested sub-pair " + targetFq + ")."),
      source,
      out -> {
        // Per converted property: one static instance of the row's BridgeFn class, named
        // `__tx_<sourceField>`. applyForward / applyBackward emit `__tx_<field>.forward(...)` /
        // `.backward(...)` on the converted slot.
        //
        // A row converting through a static method (cfg.transformMethods()) skips the instance:
        // the emitted code calls UsingClass.methodName(...) directly.
        if (!transforms.isEmpty()) {
          boolean anyEmitted = false;
          for (final var e : transforms.entrySet()) {
            if (cfg.transformMethods().containsKey(e.getKey())) continue;
            out.println(
              "  private static final " + e.getValue() + " __tx_" + e.getKey() + " = new " + e.getValue() + "();"
            );
            anyEmitted = true;
          }
          if (anyEmitted) out.println();
        }
        // A constructor argument typed by the target's type variable is passed through this
        // identity, which hands javac the erasure the raw class's constructor takes.
        if (erasedArgumentUsed) {
          out.println("  private static <V> V __erased(final V value) {");
          out.println("    return value;");
          out.println("  }");
          out.println();
        }
        // A conversion result of a primitive's wrapper class written into that primitive, or one
        // it widens to, takes the primitive's default where it is null, read once.
        for (final var kind : orElseKinds) {
          final var primitive = processingEnv.getTypeUtils().getPrimitiveType(kind);
          final var wrapper = processingEnv.getTypeUtils().boxedClass(primitive).getQualifiedName();
          out.println(
            "  private static " +
              primitive +
              " __orElse(final " +
              wrapper +
              " value, final " +
              primitive +
              " fallback) {"
          );
          out.println("    return value == null ? fallback : value;");
          out.println("  }");
          out.println();
        }
        // The static methods a chain's words stand for: a from of steps, called one after
        // another,
        // and an orElse.
        if (extras != null) {
          for (final var method : extras.methods()) {
            out.print(method);
            out.println();
          }
        }
        for (final var method : referMethods) {
          out.print(method);
          out.println();
        }
        // Per computed property: one static instance of the row's Supplier class, named
        // `__cp_<targetField>`. readForward emits `__cp_<field>.get()` for the forward slot.
        if (!computes.isEmpty()) {
          for (final var e : computes.entrySet()) {
            out.println(
              "  private static final " + e.getValue() + " __cp_" + e.getKey() + " = new " + e.getValue() + "();"
            );
          }
          out.println();
        }
        // Static forward / backward methods so child bridges can reference us by
        // `BridgeName.forward(...)` / `.backward(...)` (direct static calls; no method-ref
        // lambda).
        // The Telescope BRIDGE wraps a nested concrete BridgeFn impl whose own forward/backward
        // delegate to these statics — one concrete dispatch type per @Bridge keeps the call site
        // monomorphic and lets the JIT inline the chain BRIDGE.read(s) -> Iso.to -> Fn.forward ->
        // <Bridge>.forward(s). A Telescope.iso(::forward, ::backward) would share one anonymous
        // Iso class body across every bridge, going megamorphic on Function::apply as more
        // bridges
        // are loaded.
        //
        // Each method reads every field into a local of the field's own type, so a field declared
        // as a generic class used raw makes each of them declare a raw local. The record already
        // says the type is raw; the methods only repeat it, so they carry the suppression the
        // record's own declaration needs rather than raising the warning again in a file nobody
        // wrote.
        final var rawFields = Stream.concat(sourceFields.stream(), targetFields.stream()).anyMatch(f ->
          mentionsRawUse(f.type())
        );
        final var namesRaw = rawNameSuppression(List.of(source, target));
        // A sealed interface, record or bean given type arguments converts through a sub-bridge
        // that names it raw, so the value it returns is held as the property's parameterized type
        // unchecked.
        final var bridgedArguments = Stream.concat(sourceFields.stream(), targetFields.stream()).anyMatch(f ->
          givesBridgedArguments(f.type())
        );
        // A member reached through a class the bridge names raw has its type erased, so a read or
        // a write through one whose erasure differs is unchecked.
        final var suppressRaw =
          paired.rawAccess() || bridgedArguments
            ? RAW_SUPPRESSION + "\n"
            : rawFields
              ? RAW_TYPES_SUPPRESSION + "\n"
              : namesRaw;
        // A transform handed a property's value after a check of its class alone takes the type
        // arguments of the class it is cast to unchecked, in the direction that reads the value:
        // forward for the source's, and backward and patch for the target's.
        final var forwardSuppression = uncheckedIn(forwardArguments, suppressRaw, uncheckedVia.contains("forward"));
        final var backwardSuppression = uncheckedIn(backwardArguments, suppressRaw, uncheckedVia.contains("backward"));
        // Null in -> null out, matching the runtime structural Iso. Also lets a null container
        // element (subBridge.forward(null) in the container helpers) pass through as null.
        final var pathAccess = guarded ? pathOverloadAccess(source, pkg) : null;
        // The references an edit or a chain makes are checked together, once its forward has made
        // them all, at every depth: the outermost call opens the check, and a chain's own class
        // may
        // be the outermost, through the mappers its words name included.
        if (
          cfg.edits() ||
          editPairs.contains(thisPair) ||
          referenceUses.containsKey(qualifiedBridge) ||
          (chainOwned(cfg) && EntityFacts.refersBelow(mirrorProps(), mirrorLinks().entities(), target.asType()))
        ) emitReferencingForward(out, forwardSuppression, pathAccess, sourceFq, targetFq, forwardBody);
        else emitDirection(out, forwardSuppression, pathAccess, "forward", sourceFq, targetFq, "s", forwardBody);
        // An edit mapper converts forward alone: its bridge's backward refuses, and it has no
        // patch
        // of the source; a bridge converting along an active path keeps the overload its path
        // methods call.
        // A chain's own bridge is forward-only as well: it has no backward and no patch.
        final var chainOwned = readOnly;
        if (chainOwned) {
          // A chain reads its source and never builds one: its class has no backward.
        } else if (cfg.edits() && pathAccess == null) {
          out.println("  public static " + sourceFq + " backward(final " + targetFq + " t) {");
          out.println(
            "    throw new UnsupportedOperationException(" +
              literal(
                chainOwned
                  ? bridgeName + " converts forward only: a map(...).to(...) mapper has no backward"
                  : PairingMessages.editHasNoBackward(bridgeName)
              ) +
              ");"
          );
          out.println("  }");
          out.println();
        } else emitDirection(out, backwardSuppression, pathAccess, "backward", targetFq, sourceFq, "t", backwardBody);
        // Sparse-overlay patch: read non-null fields of `partial` (a partially-populated target)
        // and apply them onto `base`. Mirrors the runtime TwoWayMapper#patch(base, partial)
        // semantics.
        // Reference target components null-gate to base; primitive components autobox to non-null
        // and are always overlaid; nested components are written whole through the sub-bridge's
        // backward when the partial slot is non-null.
        if (!cfg.edits() && !chainOwned) {
          out.print(backwardSuppression);
          out.println(
            "  public static " + sourceFq + " patch(final " + sourceFq + " base, final " + targetFq + " partial) {"
          );
          // Patch returns a new object whenever base exists, matching the runtime
          // TwoWayMapper#patch: a
          // null partial reads as one whose every slot is null, so the body rebuilds base.
          out.println("    if (base == null) return null;");
          emitMethodBody(out, patchBody);
          out.println("  }");
          out.println();
        }
        if (editPatchIntoStatements != null) emitEditPatchInto(
          out,
          target.getTypeParameters().isEmpty() ? suppressRaw : RAW_SUPPRESSION + "\n",
          sourceFq,
          targetFq,
          editPatchIntoStatements
        );
        if (editPatchBody != null) {
          out.print(forwardSuppression);
          out.println(
            "  public static " + targetFq + " editPatch(final " + targetFq + " base, final " + sourceFq + " partial) {"
          );
          out.println("    if (base == null) return null;");
          emitMethodBody(out, editPatchBody);
          out.println("  }");
          out.println();
        }
        // A generic target is named raw, so each setter call is an unchecked call on a raw type.
        if (intoStatements != null) emitInto(
          out,
          target.getTypeParameters().isEmpty() ? suppressRaw : RAW_SUPPRESSION + "\n",
          sourceFq,
          targetFq,
          intoStatements
        );
        for (final var declaration : linked.declarations()) out.println(declaration);
        if (!linked.declarations().isEmpty()) out.println();
        emitElementConversion(
          out,
          target.getTypeParameters().isEmpty() && source.getTypeParameters().isEmpty()
            ? suppressRaw
            : RAW_SUPPRESSION + "\n",
          new ElementConversion(
            "INTO_ELEMENTS",
            "forward",
            sourceFq,
            targetFq,
            "Converted",
            sentValues(source, target)
          ),
          writeConverted,
          checkConverted
        );
        emitBridgeHandles(
          out,
          namesRaw,
          bridgeName,
          sourceFq,
          targetFq,
          declares(thisPair),
          unwalkedSource,
          unwalkedTarget,
          guarded,
          linked.collections(),
          cfg.edits() || chainOwned,
          writesEdits,
          chainOwned
        );
        for (final var writer : pathWriters) out.print(writer);
        // Each when(...) predicate is tested through a Predicate, as the runtime tests it, and
        // what
        // it throws is reported in the runtime's words.
        for (final var gate : gateHelpers.entrySet()) {
          if (!source.getTypeParameters().isEmpty()) out.println("  @SuppressWarnings({\"rawtypes\", \"unchecked\"})");
          out.println("  private static boolean __when" + gate.getValue() + "(final " + sourceFq + " s) {");
          out.println("    try {");
          out.println("      return " + gate.getKey().test(sourceFq, "s") + ";");
          out.println("    } catch (final Throwable e) {");
          out.println(
            "      throw io.github.eschizoid.telescope.Telescope.whenPredicateThrew(\"" +
              gate.getKey().inner() +
              "\", " +
              (gate.getKey().sourceField() == null ? "null" : "\"" + gate.getKey().sourceField() + "\"") +
              ", e);"
          );
          out.println("    }");
          out.println("  }");
          out.println();
        }
        emitContainerHelpers(out, fieldPlans, paired.source(), paired.target(), renames, pkg);
        emitNestedElements(out, nested, pkg);
        if (elementsLocated) emitLocatedHelper(out);
        if (chainOwned(cfg)) mapperField(out, cfg);
      }
    );
  }

  /**
   * A row reading the source through a path, as the bridge reads and writes it: {@code levels} are
   * the classes the path reads each property on, the source first; {@code reads} the type each
   * property is read as there; and {@code rebuilds}, for a strict bridge, how each object below the
   * source is rebuilt when a value is written back through the path, one per level after the first.
   * {@code index} names the path's write helpers.
   */
  private record SourcePathPlan(
    FieldRows.SourcePath row,
    int index,
    List<TypeElement> levels,
    List<TypeMirror> reads,
    List<Rebuild> rebuilds,
    List<DeclaredType> levelTypes,
    List<String> strategies
  ) {}

  /**
   * The source paths of a pair, each with the classes it steps through, or null once a path is
   * refused: one whose properties cannot be read as the rows named them, or, for a strict bridge,
   * one stepping through a class the bridge cannot build where it is null, which the runtime mapper
   * refuses in the same words when it can build it neither.
   */
  private List<SourcePathPlan> planSourcePaths(
    final TypeElement source,
    final TypeElement target,
    final List<Field> targetFields,
    final List<FieldRows.SourcePath> rows,
    final boolean lenient,
    final Function<TypeElement, String> strategyOf,
    final PackageElement bridgePackage
  ) {
    final var plans = new ArrayList<SourcePathPlan>();
    for (var index = 0; index < rows.size(); index++) {
      final var row = rows.get(index);
      final var planned = steps(source, target, source, row.name(), row.methods(), !lenient, strategyOf, bridgePackage);
      if (planned == null) return null;
      plans.add(
        new SourcePathPlan(
          row,
          index,
          planned.levels(),
          planned.reads(),
          planned.rebuilds(),
          planned.levelTypes(),
          planned.strategies()
        )
      );
    }
    return plans;
  }

  /**
   * A row writing a source property into the target through a path, as the bridge writes and reads
   * it: {@code levels} are the classes the path reads each property on, the target first; {@code
   * reads} the type each property is read as there; and {@code rebuilds} how each object below the
   * target is rebuilt when the value is written through the path, one per level after the first.
   * {@code index} names the path's write helpers.
   */
  private record TargetPathPlan(
    FieldRows.TargetPath row,
    int index,
    List<TypeElement> levels,
    List<TypeMirror> reads,
    List<Rebuild> rebuilds,
    List<DeclaredType> levelTypes,
    List<String> strategies
  ) {}

  /**
   * The target paths of a pair, each with the classes it steps through, or null once a path is
   * refused: one whose properties cannot be read as the rows named them, or one stepping through a
   * class the bridge cannot build where it is null, which forward writes through on every bridge.
   */
  private List<TargetPathPlan> planTargetPaths(
    final TypeElement source,
    final TypeElement target,
    final List<FieldRows.TargetPath> rows,
    final Function<TypeElement, String> strategyOf,
    final PackageElement bridgePackage
  ) {
    final var plans = new ArrayList<TargetPathPlan>();
    for (var index = 0; index < rows.size(); index++) {
      final var row = rows.get(index);
      final var planned = steps(source, target, target, row.name(), row.methods(), true, strategyOf, bridgePackage);
      if (planned == null) return null;
      plans.add(
        new TargetPathPlan(
          row,
          index,
          planned.levels(),
          planned.reads(),
          planned.rebuilds(),
          planned.levelTypes(),
          planned.strategies()
        )
      );
    }
    return plans;
  }

  /**
   * A row with a path on each side, as the bridge reads and writes it: {@code read} the source path
   * forward reads the value through, and backward writes it back through on a strict bridge, and
   * {@code written} the target path forward writes it through, and backward reads it from.
   */
  private record PathToPathPlan(SourcePathPlan read, TargetPathPlan written) {}

  /**
   * The rows of a pair with a path on each side, or null once a path is refused, as {@link
   * #planSourcePaths} and {@link #planTargetPaths} refuse one. The source side of each is numbered
   * after the {@code sourcePathsBefore} source paths, and the target side after the {@code
   * targetPathsBefore} target paths, so their write helpers take names of their own.
   */
  private List<PathToPathPlan> planPathsToPaths(
    final TypeElement source,
    final TypeElement target,
    final List<FieldRows.PathToPath> rows,
    final int sourcePathsBefore,
    final int targetPathsBefore,
    final boolean lenient,
    final Function<TypeElement, String> strategyOf,
    final PackageElement bridgePackage
  ) {
    final var plans = new ArrayList<PathToPathPlan>();
    for (var index = 0; index < rows.size(); index++) {
      final var row = rows.get(index);
      final var read = steps(
        source,
        target,
        source,
        row.read().name(),
        row.read().methods(),
        !lenient,
        strategyOf,
        bridgePackage
      );
      if (read == null) return null;
      final var written = steps(
        source,
        target,
        target,
        row.written().name(),
        row.written().methods(),
        true,
        strategyOf,
        bridgePackage
      );
      if (written == null) return null;
      plans.add(
        new PathToPathPlan(
          new SourcePathPlan(
            row.read(),
            sourcePathsBefore + index,
            read.levels(),
            read.reads(),
            read.rebuilds(),
            read.levelTypes(),
            read.strategies()
          ),
          new TargetPathPlan(
            row.written(),
            targetPathsBefore + index,
            written.levels(),
            written.reads(),
            written.rebuilds(),
            written.levelTypes(),
            written.strategies()
          )
        )
      );
    }
    return plans;
  }

  /**
   * The classes a path steps through, the type each property is read as, their rebuilds, the type
   * each class is given there, and the write strategy each rebuild was asked for.
   */
  private record Steps(
    List<TypeElement> levels,
    List<TypeMirror> reads,
    List<Rebuild> rebuilds,
    List<DeclaredType> levelTypes,
    List<String> strategies
  ) {}

  /**
   * What the path {@code name} reads by {@code methods} from {@code root} steps through, with how
   * each object below {@code root} is rebuilt when {@code writes}, through the strategy {@code
   * strategyOf} names for its class; or null once the path is refused on {@code source}, the pair's
   * own class a refusal is reported on. Each property is read as a member of the type its object is
   * given, so a property a generic class declares with its type variable is read as the type
   * argument the path gives it.
   */
  private Steps steps(
    final TypeElement source,
    final TypeElement target,
    final TypeElement root,
    final String name,
    final List<String> methods,
    final boolean writes,
    final Function<TypeElement, String> strategyOf,
    final PackageElement bridgePackage
  ) {
    final var types = processingEnv.getTypeUtils();
    final var levels = new ArrayList<TypeElement>();
    final var levelTypes = new ArrayList<DeclaredType>();
    final var reads = new ArrayList<TypeMirror>();
    var at = (DeclaredType) root.asType();
    for (var step = 0; step < methods.size(); step++) {
      final var level = (TypeElement) at.asElement();
      levels.add(level);
      levelTypes.add(at);
      final var method = accessorNamed(level, methods.get(step));
      if (method == null) {
        error(source, "the path '" + name + "' reads no property " + methods.get(step) + "() on " + level);
        return null;
      }
      final var read = ((ExecutableType) types.asMemberOf(at, method)).getReturnType();
      reads.add(read);
      if (step + 1 == methods.size()) continue;
      if (!(read instanceof DeclaredType next) || !(next.asElement() instanceof TypeElement)) {
        error(source, "the path '" + name + "' steps through " + read + ", which has no properties to read");
        return null;
      }
      at = next;
    }
    final var rebuilds = new ArrayList<Rebuild>();
    final var strategies = new ArrayList<String>();
    if (writes) {
      for (var levelAt = 1; levelAt < levels.size(); levelAt++) {
        final var level = levels.get(levelAt);
        final var strategy = level.getKind() == ElementKind.RECORD ? "AUTO" : strategyOf.apply(level);
        strategies.add(strategy);
        final var rebuild = rebuildFor(level, fieldsOf(level), strategy, bridgePackage);
        // A setters rebuild of a class that declares a no-argument constructor but no setter for
        // the property the path writes would drop the value, which is refused as the runtime
        // refuses it, before whether the bridge's package can call that constructor.
        if (
          rebuild.kind() == Rebuild.Kind.NONE &&
          "SETTERS".equals(strategy) &&
          ElementFilter.constructorsIn(level.getEnclosedElements())
            .stream()
            .anyMatch(c -> c.getParameters().isEmpty()) &&
          setterName(level, propertyOf(level, methods.get(levelAt))) == null
        ) {
          error(
            source,
            PairingMessages.pathIntermediateUnwritable(
              source.getSimpleName().toString(),
              target.getSimpleName().toString(),
              name,
              level.getSimpleName().toString(),
              propertyOf(level, methods.get(levelAt)),
              strategy
            )
          );
          return null;
        }
        if (rebuild.kind() == Rebuild.Kind.NONE) {
          // A strategy a hint names is held to alone, so the refusal names it.
          error(
            source,
            "AUTO".equals(strategy)
              ? PairingMessages.pathIntermediateUnbuildable(
                  source.getSimpleName().toString(),
                  target.getSimpleName().toString(),
                  name,
                  level.getSimpleName().toString()
                )
              : PairingMessages.pathIntermediateUnbuiltBy(
                  source.getSimpleName().toString(),
                  target.getSimpleName().toString(),
                  name,
                  level.getSimpleName().toString(),
                  strategy
                )
          );
          return null;
        }
        // A rebuild with no member for the property the path writes would drop the value.
        final var written = propertyOf(level, methods.get(levelAt));
        if (!rebuildWrites(level, rebuild, written)) {
          error(
            source,
            PairingMessages.pathIntermediateUnwritable(
              source.getSimpleName().toString(),
              target.getSimpleName().toString(),
              name,
              level.getSimpleName().toString(),
              written,
              "AUTO".equals(strategy) ? null : strategy
            )
          );
          return null;
        }
        rebuilds.add(rebuild);
      }
    }
    return new Steps(
      List.copyOf(levels),
      List.copyOf(reads),
      List.copyOf(rebuilds),
      List.copyOf(levelTypes),
      List.copyOf(strategies)
    );
  }

  /**
   * The property {@code method} reads on {@code type}: a component's name, or a getter's property.
   */
  private static String propertyOf(final TypeElement type, final String method) {
    return type.getKind() == ElementKind.RECORD ? method : PropertyNames.property(method);
  }

  /** Whether {@code rebuild} of {@code type} writes {@code property} into the object it builds. */
  private boolean rebuildWrites(final TypeElement type, final Rebuild rebuild, final String property) {
    return switch (rebuild.kind()) {
      case RECORD -> true;
      case CONSTRUCTOR -> rebuild
        .constructor()
        .getParameters()
        .stream()
        .anyMatch(p -> p.getSimpleName().contentEquals(property));
      case BUILDER -> builderSetter(type, rebuild.builderType(), property) != null;
      case SETTERS -> setterName(type, property) != null;
      case NONE -> false;
    };
  }

  /**
   * The type a target path's value is held as when read back: the first property's own for a path
   * of one step, and otherwise the leaf's, boxed, since a null object on the way reads as null.
   */
  private TypeMirror targetLeaf(final TargetPathPlan path, final List<Field> targetFields) {
    return path.reads().size() == 1
      ? fieldByName(targetFields, path.row().properties().getFirst()).type()
      : boxedIfPrimitive(path.reads().getLast());
  }

  /**
   * The local {@code path}'s value is read into from {@code var}, the target {@code backward} is
   * given or the partial {@code patch} is, after declaring in {@code locals} one local per object
   * the path steps through, each named after {@code prefix} and read once: the first property as
   * every other read of it, a partial's boxed and null where there is no partial, and each one
   * below it null where the one above is null.
   */
  private String targetRead(
    final TargetPathPlan path,
    final LinkedHashMap<String, String> locals,
    final String var,
    final String prefix,
    final PairedFields paired,
    final List<Field> targetFields,
    final TypeElement target
  ) {
    final var properties = path.row().properties();
    final var root = properties.getFirst();
    final var rootLocal = prefix + root;
    final var partial = var.equals("partial");
    if (partial) {
      final var tf = fieldByName(targetFields, root);
      locals.putIfAbsent(
        rootLocal,
        declarable(boxedIfPrimitive(tf.type())) +
          " " +
          rootLocal +
          " = partial == null ? null : " +
          readExpr(target, "partial", tf) +
          ";"
      );
    } else if (hasField(paired.target(), root)) {
      final var tf = fieldByName(paired.target(), root);
      locals.putIfAbsent(
        rootLocal,
        declarable(tf.type()) +
          " " +
          rootLocal +
          " = " +
          paired.castInto(paired.targetReads(), root, readExpr(target, var, tf)) +
          ";"
      );
    } else {
      final var tf = fieldByName(targetFields, root);
      locals.putIfAbsent(rootLocal, declarable(tf.type()) + " " + rootLocal + " = " + readExpr(target, var, tf) + ";");
    }
    var previous = rootLocal;
    for (var step = 1; step < properties.size(); step++) {
      final var local = prefix + String.join("__", properties.subList(0, step + 1));
      locals.putIfAbsent(
        local,
        declarable(boxedIfPrimitive(path.reads().get(step))) +
          " " +
          local +
          " = " +
          previous +
          " == null ? null : " +
          previous +
          "." +
          path.row().methods().get(step) +
          "();"
      );
      previous = local;
    }
    return previous;
  }

  /** The no-argument instance method {@code name} of {@code type}, inherited ones included. */
  private ExecutableElement accessorNamed(final TypeElement type, final String name) {
    for (final var method : ElementFilter.methodsIn(processingEnv.getElementUtils().getAllMembers(type))) {
      if (
        method.getSimpleName().contentEquals(name) &&
        method.getParameters().isEmpty() &&
        !method.getModifiers().contains(Modifier.STATIC)
      ) {
        return method;
      }
    }
    return null;
  }

  /**
   * The type the value {@code path} reads is held as: the first property's own for a path of one
   * step, and otherwise the leaf's, boxed, since a null object on the way reads as null.
   */
  private TypeMirror pathLeaf(final SourcePathPlan path) {
    return path.reads().size() == 1 ? path.reads().getFirst() : boxedIfPrimitive(path.reads().getLast());
  }

  /** {@code type}'s wrapper where it is a primitive, and {@code type} otherwise. */
  private TypeMirror boxedIfPrimitive(final TypeMirror type) {
    return type.getKind().isPrimitive() ? processingEnv.getTypeUtils().boxedClass((PrimitiveType) type).asType() : type;
  }

  /**
   * The local {@code forward} reads {@code path}'s value into, after declaring in {@code locals}
   * one local per object the path steps through, each read once: the first property as every other
   * read of it, and each one below it null where the one above is null.
   */
  private String pathRead(
    final SourcePathPlan path,
    final LinkedHashMap<String, String> locals,
    final PairedFields paired,
    final List<Field> sourceFields,
    final TypeElement source
  ) {
    final var properties = path.row().properties();
    var previous = rootRead(properties.getFirst(), locals, paired, sourceFields, source);
    for (var step = 1; step < properties.size(); step++) {
      final var local = "__fs_" + String.join("__", properties.subList(0, step + 1));
      locals.putIfAbsent(
        local,
        declarable(boxedIfPrimitive(path.reads().get(step))) +
          " " +
          local +
          " = " +
          previous +
          " == null ? null : " +
          previous +
          "." +
          path.row().methods().get(step) +
          "();"
      );
      previous = local;
    }
    return previous;
  }

  /**
   * The local {@code forward} reads source property {@code root} into, declared in {@code locals}
   * as every other read of it is, so the property is read once.
   */
  private String rootRead(
    final String root,
    final LinkedHashMap<String, String> locals,
    final PairedFields paired,
    final List<Field> sourceFields,
    final TypeElement source
  ) {
    final var rootLocal = "__fs_" + root;
    if (hasField(paired.source(), root)) {
      final var sf = fieldByName(paired.source(), root);
      locals.putIfAbsent(
        rootLocal,
        declarable(sf.type()) +
          " " +
          rootLocal +
          " = " +
          paired.castInto(paired.sourceReads(), root, readExpr(source, "s", sf)) +
          ";"
      );
    } else {
      final var sf = fieldByName(sourceFields, root);
      locals.putIfAbsent(rootLocal, declarable(sf.type()) + " " + rootLocal + " = " + readExpr(source, "s", sf) + ";");
    }
    return rootLocal;
  }

  /**
   * The helpers a strict bridge writes {@code path}'s value, of type {@code given}, back through,
   * one per object below the source, as {@link #writers} writes them. Null once a rebuild is
   * refused.
   */
  private List<String> pathWriters(final SourcePathPlan path, final TypeElement source, final TypeMirror given) {
    return writers(
      "__pw" + path.index(),
      path.row().properties(),
      path.row().methods(),
      path.levels(),
      path.rebuilds(),
      path.levelTypes(),
      path.strategies(),
      given,
      source
    );
  }

  /**
   * The helpers named after {@code helper} that write a value of type {@code given} through the
   * path of {@code properties}, read by {@code methods}, one per object below the path's root: each
   * rebuilds its object of {@code levels} through the strategy of {@code rebuilds}, with the next
   * one, or the value at the leaf, in place of the property the path steps through. An object that
   * is null is built when the value is not null, with every other property at its null value, and
   * left null when the value is null. Empty for a path of one step, which writes the property
   * itself. Null once a rebuild is refused, reported on {@code source}.
   */
  private List<String> writers(
    final String helper,
    final List<String> properties,
    final List<String> methods,
    final List<TypeElement> levels,
    final List<Rebuild> rebuilds,
    final List<DeclaredType> levelTypes,
    final List<String> strategies,
    final TypeMirror given,
    final TypeElement source
  ) {
    final var depth = properties.size();
    if (depth == 1) return List.of();
    final var writers = new ArrayList<String>();
    for (var step = 1; step < depth; step++) {
      final var level = levels.get(step);
      // A class given type arguments is held as that type, and rebuilt through its raw class.
      final var levelFq = declarable(levelTypes.get(step)).toString();
      final var rebuild = rebuilds.get(step - 1);
      final var levelFields = fieldsOf(level);
      final var property = properties.get(step);
      final var last = step == depth - 1;
      // A setter takes no null for a primitive, so a property of an object built here is read as
      // its wrapper and left unwritten where there is no object to read it from.
      final var referenceValued = new HashSet<String>();
      if (rebuild.kind() == Rebuild.Kind.SETTERS) {
        for (final var f : levelFields) {
          if (!f.name().equals(property) && f.type().getKind().isPrimitive()) referenceValued.add(f.name());
        }
      }
      final var transformed = new HashSet<String>();
      final var gives = new HashMap<String, TypeMirror>();
      if (last && fieldByName(levelFields, property).type().getKind().isPrimitive() && !given.getKind().isPrimitive()) {
        transformed.add(property);
        gives.put(property, given);
      }
      final Function<String, String> read = name -> {
        if (name.equals(property)) return last ? "v" : "__n";
        final var f = fieldByName(levelFields, name);
        final var value = readExpr(level, "cur", f);
        if (!f.type().getKind().isPrimitive() || referenceValued.contains(name)) {
          return "(cur == null ? null : " + value + ")";
        }
        return "(cur == null ? " + defaultLiteralFor(f.type()) + " : " + value + ")";
      };
      final var body = buildExpr(
        level,
        read,
        levelFields,
        strategies.get(step - 1),
        source,
        rebuild,
        null,
        transformed,
        gives,
        referenceValued,
        null,
        Set.of(property)
      );
      if (body == null) return null;
      final var text = new StringWriter();
      try (var out = new PrintWriter(text)) {
        if (!level.getTypeParameters().isEmpty()) out.println("  @SuppressWarnings({\"rawtypes\", \"unchecked\"})");
        out.println(
          "  private static " +
            levelFq +
            " " +
            helper +
            "_" +
            step +
            "(final " +
            levelFq +
            " cur, final " +
            declarable(given) +
            " v) {"
        );
        if (!given.getKind().isPrimitive()) out.println("    if (cur == null && v == null) return null;");
        if (!last) {
          out.println(
            "    final " +
              declarable(levelTypes.get(step + 1)) +
              " __n = " +
              helper +
              "_" +
              (step + 1) +
              "(cur == null ? null : cur." +
              methods.get(step) +
              "(), v);"
          );
        }
        emitMethodBody(out, body);
        out.println("  }");
        out.println();
      }
      writers.add(text.toString());
    }
    return writers;
  }

  /**
   * The settings of a bridge that decide how fields convert, by kind, that {@code config} gives: a
   * bridge between two sealed interfaces converts no field itself, so none applies to it.
   */
  private static List<String> caseSettings(final BridgeConfig config) {
    final var given = new ArrayList<String>();
    if (!config.drops().isEmpty()) given.add("drop rows");
    if (!config.renames().isEmpty() || !config.renameFanouts().isEmpty()) given.add("renaming rows");
    if (!config.transforms().isEmpty()) given.add("converting rows");
    if (!config.computes().isEmpty() || !config.computedFrom().isEmpty()) given.add("constant and compute rows");
    if (!config.viaMappers().isEmpty()) given.add("via rows");
    if (!"AUTO".equals(config.writeStrategy()) || !"AUTO".equals(config.sourceWriteStrategy())) {
      given.add("write strategy");
    }
    return given;
  }

  // Sealed-source bridge: dispatch on the permits clause and delegate each case to the per-case
  // bridge that the user already declared with @Bridge on the subtype. The emitted forward/backward
  // dispatch through the Match.of(...).when(...).exhaustive() fluent over the sealed permits; no
  // field walking, no rebuild — just one dispatch arm per case. Requires every permit case to be
  // @Bridge-annotated and its target to be a permit of the sealed target.
  private void generateSealed(
    final TypeElement source,
    final TypeElement target,
    final Deque<TypePair> pending,
    final Set<TypePair> seen
  ) {
    if (target.getKind() != ElementKind.INTERFACE || !target.getModifiers().contains(Modifier.SEALED)) {
      error(
        source,
        "@Bridge on a sealed interface requires the target to also be a sealed interface; " +
          target.getQualifiedName() +
          " is not."
      );
      return;
    }
    final var sourcePermits = source.getPermittedSubclasses();
    if (sourcePermits.isEmpty()) {
      error(source, "@Bridge on a sealed interface requires an explicit permits clause.");
      return;
    }
    // A sealed pair with no @Bridge of its own is planned for the bridge whose
    // field holds it, so a refusal is reported there.
    final var ownPair = lanePair(source.getQualifiedName().toString(), target.getQualifiedName().toString());
    final var heldBy = configsByPair.containsKey(ownPair) ? null : sealedSubPairParents.get(ownPair);
    final Element reportOn = heldBy == null ? source : heldBy;
    final var sealedName =
      heldBy == null
        ? "@Bridge sealed " + source.getSimpleName()
        : "sealed " + source.getSimpleName() + ", which @Bridge " + heldBy.getSimpleName() + " converts case by case,";
    final var ownConfig = configsByPair.get(ownPair);
    // A chain whose own pair is sealed decides for its lane, as generate decides for any other, so
    // its cases record each place a reference is sent from where references are checked together.
    if (ownPair.chain() && ownConfig != null && chainOwned(ownConfig)) laneLocates.put(
      ownPair.lane(),
      EntityFacts.refersBelow(mirrorProps(), mirrorLinks().entities(), target.asType())
    );
    final var unapplied = ownConfig == null ? List.<String>of() : caseSettings(ownConfig);
    if (!unapplied.isEmpty()) {
      error(
        source,
        "@Bridge sealed " +
          source.getSimpleName() +
          " converts each case through the case's own @Bridge, which this bridge's " +
          String.join(", ", unapplied) +
          " would not reach. Declare them on the @Bridge of each case they apply to."
      );
      return;
    }
    final var targetPermitsFq = new HashSet<String>();
    for (final var tp : target.getPermittedSubclasses()) {
      if (tp.getKind() == TypeKind.DECLARED) {
        targetPermitsFq.add(((TypeElement) ((DeclaredType) tp).asElement()).getQualifiedName().toString());
      }
    }

    record CaseEntry(TypeElement sourceCase, TypeElement targetCase, String bridgeFq) {}
    final List<CaseEntry> entries = new ArrayList<>();
    for (final var sp : sourcePermits) {
      if (sp.getKind() != TypeKind.DECLARED) continue;
      final var sourceCaseEl = (TypeElement) ((DeclaredType) sp).asElement();
      // Find the @Bridge on this permit case whose target lives in the sealed-target's permits.
      // A case may have multiple @Bridge annotations (one for the sealed-target side, others for
      // unrelated targets); only the one matching the sealed target wires the dispatch switch.
      // A chain's sealed pair never converts a case through a @Bridge class.
      final var caseBridges = chainLane() ? List.<AnnotationMirror>of() : collectBridgeAnnotations(sourceCaseEl);
      TypeMirror caseTarget = null;
      for (final var bridgeAm : caseBridges) {
        final var raw = rawTargetValueFromMirror(bridgeAm);
        if (!(raw instanceof TypeMirror tm) || tm.getKind() != TypeKind.DECLARED) continue;
        final var tEl = (TypeElement) ((DeclaredType) tm).asElement();
        if (targetPermitsFq.contains(tEl.getQualifiedName().toString())) {
          caseTarget = tm;
          break;
        }
      }
      // A case whose pair a @Bridge field declares carries no annotation of its own.
      if (caseTarget == null && !chainLane()) caseTarget = fieldDeclaredTarget(sourceCaseEl, targetPermitsFq);
      // A case a chain reaches becomes the one case of the target whose properties are all its own,
      // where only chains reach the pair: any other mapper reaching it converts it as it does with
      // no chain in the compilation.
      if (caseTarget == null && chainLane()) {
        for (final var chosen : chainCases.getOrDefault(sourceCaseEl.getQualifiedName().toString(), List.of())) {
          if (targetPermitsFq.contains(chosen.getQualifiedName().toString())) caseTarget = chosen.asType();
        }
        if (caseTarget != null && lenientPairs.contains(ownPair)) lenientPairs.add(
          lanePair(
            sourceCaseEl.getQualifiedName().toString(),
            ((TypeElement) ((DeclaredType) caseTarget).asElement()).getQualifiedName().toString()
          )
        );
      }
      if (caseTarget == null) {
        if (caseBridges.isEmpty()) {
          error(
            reportOn,
            "Subtype " + sourceCaseEl.getSimpleName() + " of " + sealedName + " must itself be @Bridge-annotated."
          );
        } else if (caseBridges.size() == 1) {
          // Single @Bridge whose target isn't in the sealed-target permits — name it explicitly.
          final var only = rawTargetValueFromMirror(caseBridges.getFirst());
          if (!(only instanceof DeclaredType decl)) continue;
          final var onlyEl = (TypeElement) decl.asElement();
          error(
            reportOn,
            "Subtype " +
              sourceCaseEl.getSimpleName() +
              "'s @Bridge target " +
              onlyEl.getQualifiedName() +
              " is not a permits of sealed target " +
              target.getQualifiedName() +
              "."
          );
        } else {
          // Multi-target — none of the @Bridge targets matched the sealed-target permits.
          error(
            reportOn,
            "Subtype " +
              sourceCaseEl.getSimpleName() +
              " has multiple @Bridge targets, none of which is a permits of sealed target " +
              target.getQualifiedName() +
              "."
          );
        }
        return;
      }
      final var targetCaseEl = (TypeElement) ((DeclaredType) caseTarget).asElement();
      final var targetCaseFq = targetCaseEl.getQualifiedName().toString();
      final var crossed = rules.caseArgumentsRefusal(
        source.asType(),
        target.asType(),
        sourceCaseEl.asType(),
        targetCaseEl.asType()
      );
      if (crossed != null) {
        error(reportOn, crossed);
        return;
      }
      final var caseBridgeFq = bridgeNameOf(sourceCaseEl, targetCaseEl).qualified();
      entries.add(new CaseEntry(sourceCaseEl, targetCaseEl, caseBridgeFq));
      // Defensively enqueue the per-case pair too — if the user @Bridge'd it (required), it's
      // already in the queue; this is idempotent via `seen`. Route Lombok-touching sub-pairs to
      // deferredPairs so they wait for processingOver() like the top-level deferred pairs.
      final var casePair = lanePair(sourceCaseEl.getQualifiedName().toString(), targetCaseFq);
      if (seen.add(casePair)) {
        if (shouldDeferSubPair(sourceCaseEl, targetCaseEl)) deferredPairs.add(casePair);
        else pending.add(casePair);
      }
    }

    final var sourceFq = source.getQualifiedName().toString();
    final var targetFq = target.getQualifiedName().toString();
    final var bridge = bridgeNameOf(source, target);
    final var bridgeName = bridge.simple();
    final var qualifiedBridge = bridge.qualified();
    if (!claimBridgeName(bridge, source, target)) return;
    // A carrier-form umbrella lives beside its carrier like any carrier-form bridge, so it is
    // registered for the same ServiceLoader lookup.
    if (configsByPair.getOrDefault(lanePair(sourceFq, targetFq), BridgeConfig.EMPTY).carrierFq() != null) {
      emitBridgeProvider(source, target, bridgeName, bridge.pkg(), BridgeConfig.EMPTY, List.of(), false, false);
    }

    writeClass(
      qualifiedBridge,
      bridgeName,
      Set.of(
        "io.github.eschizoid.telescope.Telescope",
        "io.github.eschizoid.telescope.conversion.BridgeFn",
        "io.github.eschizoid.telescope.conversion.Match",
        "java.util.function.Function"
      ),
      "Generated by telescope-codegen for @Bridge sealed " + source.getSimpleName() + ".",
      source,
      out -> {
        // The members below name both roots and every case raw.
        final var named = new ArrayList<TypeElement>(List.of(source, target));
        for (final var e : entries) {
          named.add(e.sourceCase());
          named.add(e.targetCase());
        }
        final var namesRaw = rawNameSuppression(named);
        // A value of a sealed interface converts through the bridge of its own case, and the
        // properties written differ from case to case, so this bridge writes no element in
        // place in either direction.
        emitElementConversion(
          out,
          namesRaw,
          new ElementConversion("INTO_ELEMENTS", "forward", sourceFq, targetFq, "Converted"),
          null,
          null
        );
        // Sealed-dispatch via Match — the dispatch is lattice-routed (Match composes internal
        // Prism instances per permit) and exhaustiveness is verified at class-load time by
        // .exhaustive() reading getPermittedSubclasses(). Belt-and-suspenders: if the processor
        // misses a permit, .exhaustive() throws loudly at class init rather than silently
        // defaulting to the unreachable-throw at first invocation of the orphan case.
        out.print(namesRaw);
        out.println("  private static final Function<" + sourceFq + ", " + targetFq + "> FORWARD =");
        out.println("    Match.<" + sourceFq + ", " + targetFq + ">of(" + sourceFq + ".class)");
        for (final var e : entries) {
          out.println("      .when(" + e.sourceCase().getQualifiedName() + ".class, " + e.bridgeFq() + "::forward)");
        }
        out.println("      .exhaustive();");
        out.println();
        if (chainLane()) {
          emitSealedForward(
            out,
            namesRaw,
            sourceFq,
            targetFq,
            entries.stream().map(CaseEntry::bridgeFq).toList(),
            guardsCycles(source, target),
            entries
              .stream()
              .map(e -> e.sourceCase().getQualifiedName().toString())
              .toList(),
            entries
              .stream()
              .map(e -> guardsCycles(e.sourceCase(), e.targetCase()))
              .toList(),
            pathOverloadAccess(source, bridge.pkg())
          );
          emitBridgeHandles(
            out,
            namesRaw,
            bridgeName,
            sourceFq,
            targetFq,
            declares(ownPair),
            Set.of(),
            Set.of(),
            false,
            false,
            true,
            0,
            true
          );
          return;
        }
        out.print(namesRaw);
        out.println("  private static final Function<" + targetFq + ", " + sourceFq + "> BACKWARD =");
        out.println("    Match.<" + targetFq + ", " + sourceFq + ">of(" + targetFq + ".class)");
        for (final var e : entries) {
          out.println("      .when(" + e.targetCase().getQualifiedName() + ".class, " + e.bridgeFq() + "::backward)");
        }
        out.println("      .exhaustive();");
        out.println();
        out.print(namesRaw);
        out.println("  public static " + targetFq + " forward(final " + sourceFq + " s) {");
        // Null in -> null out, the same contract the field-sequence bridges emit. Match
        // dispatches
        // on the runtime class, which a null does not have, so without this the umbrella reports
        // an
        // unmatched case for a value every other generated bridge passes straight through.
        out.println("    if (s == null) return null;");
        out.println("    return FORWARD.apply(s);");
        out.println("  }");
        out.println();
        out.print(namesRaw);
        out.println("  public static " + sourceFq + " backward(final " + targetFq + " t) {");
        out.println("    if (t == null) return null;");
        out.println("    return BACKWARD.apply(t);");
        out.println("  }");
        out.println();
        // A sealed pair on a cycle passes the active path a parent hands it on to each case's own
        // bridge that takes one, so a reference that closes the cycle through a case converts to
        // null, as it does through any other bridge on the cycle.
        if (guardsCycles(source, target)) {
          final var access = pathOverloadAccess(source, bridge.pkg());
          for (final var direction : List.of("forward", "backward")) {
            final var forward = direction.equals("forward");
            final var inFq = forward ? sourceFq : targetFq;
            out.println(
              "  " +
                access +
                "static " +
                (forward ? targetFq : sourceFq) +
                " " +
                direction +
                "(final " +
                inFq +
                " v, final " +
                PATH_TYPE +
                " __path) {"
            );
            out.println("    if (v == null) return null;");
            for (final var e : entries) {
              final var inCase = (forward ? e.sourceCase() : e.targetCase()).getQualifiedName();
              final var path = guardsCycles(e.sourceCase(), e.targetCase()) ? ", __path" : "";
              out.println(
                "    if (v instanceof " + inCase + " c) return " + e.bridgeFq() + "." + direction + "(c" + path + ");"
              );
            }
            out.println("    return " + (forward ? "FORWARD" : "BACKWARD") + ".apply(v);");
            out.println("  }");
            out.println();
          }
        }
        // Sealed-umbrella patch: when base and partial land on matching cases, the per-case
        // bridge's patch overlays one onto the other.
        //
        // When they don't (base is a CreditCard, partial is a BankTransferEntity), the partial
        // has no defined overlay onto base: switching the concrete case through a full backward
        // conversion would turn "PATCH /payments/123 with a bank-transfer body" into a change of
        // payment type. The partial is ignored instead, and base is rebuilt through its own
        // case's patch with a null partial, so the result is still a new object. A caller who
        // wants the case switch calls backward() explicitly. The switch over base is exhaustive
        // over the sealed permits, which javac checks. An edit mapper's sealed pair has no such
        // overlay of its source: its own operations run on the runtime path, case by case.
        final var edits = ownConfig != null && ownConfig.edits();
        if (edits) {
          emitBridgeHandles(
            out,
            namesRaw,
            bridgeName,
            sourceFq,
            targetFq,
            declares(ownPair),
            Set.of(),
            Set.of(),
            false,
            false,
            true,
            0
          );
          return;
        }
        out.print(namesRaw);
        out.println(
          "  public static " + sourceFq + " patch(final " + sourceFq + " base, final " + targetFq + " partial) {"
        );
        out.println("    if (base == null) return null;");
        for (final var e : entries) {
          final var sCase = e.sourceCase().getQualifiedName();
          final var tCase = e.targetCase().getQualifiedName();
          out.println(
            "    if (base instanceof " +
              sCase +
              " sb && partial instanceof " +
              tCase +
              " tp) return " +
              e.bridgeFq() +
              ".patch(sb, tp);"
          );
        }
        out.println("    return switch (base) {");
        for (final var e : entries) {
          final var sCase = e.sourceCase().getQualifiedName();
          final var tCase = e.targetCase().getQualifiedName();
          out.println("      case " + sCase + " sb -> " + e.bridgeFq() + ".patch(sb, (" + tCase + ") null);");
        }
        out.println("    };");
        out.println("  }");
        out.println();
        emitBridgeHandles(out, namesRaw, bridgeName, sourceFq, targetFq, declares(ownPair), Set.of(), Set.of());
      }
    );
  }

  /**
   * Writes the class of a chain mapping the enum {@code source} into the enum {@code target}, and
   * its provider: a {@code forward} that is one {@code switch}, sending each source constant to the
   * target constant {@code constants} names for it, else to the one of its own name, and null to
   * null. A source constant the enum gained after the class was written reaches no case, and its
   * {@code default} refuses it, naming the constant and the chain.
   */
  private void generateEnumChain(
    final TypeElement source,
    final TypeElement target,
    final List<ChainRules.ConstantWord> constants
  ) {
    final var sourceFq = source.getQualifiedName().toString();
    final var targetFq = target.getQualifiedName().toString();
    final var cfg = configsByPair.get(lanePair(sourceFq, targetFq));
    final var bridge = bridgeNameOf(source, target);
    final var bridgeName = bridge.simple();
    if (!claimBridgeName(bridge, source, target)) return;
    emitBridgeProvider(source, target, bridgeName, bridge.pkg(), cfg, List.of(), false, false);
    final var table = new ChainRules<>(
      new MirrorProps(processingEnv.getTypeUtils(), processingEnv.getElementUtils())
    ).constantTable(source.asType(), constants);
    final var carrier = cfg.carrierFq().substring(cfg.carrierFq().lastIndexOf('.') + 1);
    final var label = carrier + "." + cfg.declaringField();
    // The wording names the constant the switch is handed, which only the running mapper knows.
    final var mark = "\u0000";
    final var parts = ChainWording.constantAfterGeneration(label, source.getSimpleName().toString(), mark).split(
      mark,
      -1
    );
    final var refused = new StringBuilder(literal(parts[0]));
    for (var i = 1; i < parts.length; i++) refused.append(" + s.name() + ").append(literal(parts[i]));
    writeClass(
      bridge.qualified(),
      bridgeName,
      Set.of("io.github.eschizoid.telescope.Telescope", "io.github.eschizoid.telescope.conversion.BridgeFn"),
      "Generated by telescope-codegen for the mapper " + label + ".",
      source,
      out -> {
        mapperField(out, cfg);
        out.println("  public static " + targetFq + " forward(final " + sourceFq + " s) {");
        out.println("    if (s == null) return null;");
        out.println("    return switch (s) {");
        for (final var entry : table.entrySet()) {
          out.println("      case " + entry.getKey() + " -> " + targetFq + "." + entry.getValue() + ";");
        }
        out.println("      default -> throw new IllegalArgumentException(" + refused + ");");
        out.println("    };");
        out.println("  }");
        out.println();
        emitElementConversion(
          out,
          "",
          new ElementConversion("INTO_ELEMENTS", "forward", sourceFq, targetFq, "Converted"),
          null,
          null
        );
        emitBridgeHandles(
          out,
          "",
          bridgeName,
          sourceFq,
          targetFq,
          true,
          Set.of(),
          Set.of(),
          false,
          false,
          true,
          0,
          true
        );
      }
    );
  }

  /**
   * The {@code forward} of a chain's sealed pair, and its path overload where the pair is on a
   * cycle: each case converts through the class of its own case, whose cases are {@code cases},
   * their classes {@code bridges} and whether each takes the path {@code casePaths}.
   */
  private static void emitSealedForward(
    final PrintWriter out,
    final String namesRaw,
    final String sourceFq,
    final String targetFq,
    final List<String> bridges,
    final boolean guarded,
    final List<String> cases,
    final List<Boolean> casePaths,
    final String access
  ) {
    // Each case is called by name, so the services a case's bridge takes are threaded through this
    // one; the Match stays the check, at class load, that every case is dispatched.
    out.print(namesRaw);
    out.println("  public static " + targetFq + " forward(final " + sourceFq + " s) {");
    out.println("    if (s == null) return null;");
    for (var i = 0; i < cases.size(); i++) {
      out.println("    if (s instanceof " + cases.get(i) + " c) return " + bridges.get(i) + ".forward(c);");
    }
    out.println("    return FORWARD.apply(s);");
    out.println("  }");
    out.println();
    if (!guarded) return;
    out.println(
      "  " + access + "static " + targetFq + " forward(final " + sourceFq + " v, final " + PATH_TYPE + " __path) {"
    );
    out.println("    if (v == null) return null;");
    for (var i = 0; i < cases.size(); i++) {
      out.println(
        "    if (v instanceof " +
          cases.get(i) +
          " c) return " +
          bridges.get(i) +
          ".forward(c" +
          (casePaths.get(i) ? ", __path" : "") +
          ");"
      );
    }
    out.println("    return FORWARD.apply(v);");
    out.println("  }");
    out.println();
  }

  /**
   * The {@code Fn} class, {@code BRIDGE_FN} and {@code BRIDGE}, each typed over the two classes as
   * {@code forward} and {@code backward} name them. {@code suppression} is the line each carries,
   * or empty. {@code declared} says a {@code @Bridge} names the pair. The two sets are the
   * properties of each side the bridge does not walk.
   */
  private void emitBridgeHandles(
    final PrintWriter out,
    final String suppression,
    final String bridgeName,
    final String sourceFq,
    final String targetFq,
    final boolean declared,
    final Set<String> unwalkedSource,
    final Set<String> unwalkedTarget
  ) {
    emitBridgeHandles(
      out,
      suppression,
      bridgeName,
      sourceFq,
      targetFq,
      declared,
      unwalkedSource,
      unwalkedTarget,
      false,
      false,
      false,
      0
    );
  }

  /**
   * As above; {@code takesPath} says the bridge has the path-carrying overloads {@link
   * #emitDirection} writes for a pair that can reach itself, which the {@code Fn} then exposes, so
   * a runtime mapper converting the pair on a cycle hands the bridge its own path. {@code
   * patchInto} says the bridge has a {@code patchInto} of its own, which the {@code Fn} exposes.
   */
  private void emitBridgeHandles(
    final PrintWriter out,
    final String suppression,
    final String bridgeName,
    final String sourceFq,
    final String targetFq,
    final boolean declared,
    final Set<String> unwalkedSource,
    final Set<String> unwalkedTarget,
    final boolean takesPath,
    final boolean collections,
    final boolean edits,
    final int writesEdits
  ) {
    emitBridgeHandles(
      out,
      suppression,
      bridgeName,
      sourceFq,
      targetFq,
      declared,
      unwalkedSource,
      unwalkedTarget,
      takesPath,
      collections,
      edits,
      writesEdits,
      false
    );
  }

  /**
   * As above; where {@code forwardOnly}, as for a chain's class, the bridge has no {@code backward}
   * of its own, and the {@code Fn}'s refuses.
   */
  private void emitBridgeHandles(
    final PrintWriter out,
    final String suppression,
    final String bridgeName,
    final String sourceFq,
    final String targetFq,
    final boolean declared,
    final Set<String> unwalkedSource,
    final Set<String> unwalkedTarget,
    final boolean takesPath,
    final boolean collections,
    final boolean edits,
    final int writesEdits,
    final boolean forwardOnly
  ) {
    out.println("  /** One concrete BridgeFn type per @Bridge — monomorphic dispatch site. */");
    out.print(suppression);
    out.println("  private static final class Fn implements BridgeFn<" + sourceFq + ", " + targetFq + "> {");
    out.println("    @Override");
    out.println("    public " + targetFq + " forward(final " + sourceFq + " s) {");
    out.println("      return " + bridgeName + ".forward(s);");
    out.println("    }");
    out.println();
    out.println("    @Override");
    out.println("    public " + sourceFq + " backward(final " + targetFq + " t) {");
    if (forwardOnly) {
      out.println(
        "      throw new UnsupportedOperationException(" +
          literal(bridgeName + " converts forward only: a map(...).to(...) mapper has no backward") +
          ");"
      );
    } else out.println("      return " + bridgeName + ".backward(t);");
    out.println("    }");
    out.println();
    if (forwardOnly && takingFunctions.contains(lane + " " + bridgeName)) {
      out.println("    @Override");
      out.println("    public void withFunctions(final java.util.List<Object> functions) {");
      out.println("      " + bridgeName + ".__functions(functions);");
      out.println("    }");
      out.println();
    }
    if (!edits && !forwardOnly) {
      out.println("    @Override");
      out.println("    public " + sourceFq + " patch(final " + sourceFq + " base, final " + targetFq + " partial) {");
      out.println("      return " + bridgeName + ".patch(base, partial);");
      out.println("    }");
      out.println();
    }
    if (writesEdits != 0) {
      out.println("    @Override");
      out.println("    public int writesEdits() {");
      out.println("      return " + writesEdits + ";");
      out.println("    }");
      out.println();
    }
    if ((writesEdits & 1) != 0) {
      out.println("    @Override");
      out.println(
        "    public " + targetFq + " editInto(final " + targetFq + " target, final " + sourceFq + " source) {"
      );
      out.println("      return " + bridgeName + ".into(target, source);");
      out.println("    }");
      out.println();
    }
    if ((writesEdits & 2) != 0) {
      out.println("    @Override");
      out.println(
        "    public " + targetFq + " editPatchInto(final " + targetFq + " target, final " + sourceFq + " partial) {"
      );
      out.println("      return " + bridgeName + ".editPatchInto(target, partial);");
      out.println("    }");
      out.println();
    }
    if ((writesEdits & 4) != 0) {
      out.println("    @Override");
      out.println(
        "    public " + targetFq + " editPatch(final " + targetFq + " base, final " + sourceFq + " partial) {"
      );
      out.println("      return " + bridgeName + ".editPatch(base, partial);");
      out.println("    }");
      out.println();
    }
    out.println("    @Override");
    out.println("    public io.github.eschizoid.telescope.conversion.ContainerCopy.Elements targetWrite() {");
    out.println("      return " + bridgeName + ".INTO_ELEMENTS;");
    out.println("    }");
    out.println();
    if (collections) {
      out.println("    @Override");
      out.println(
        "    public java.util.List<io.github.eschizoid.telescope.introspection.OpticNode> collectionWrites() {"
      );
      out.println("      return " + bridgeName + ".COLLECTIONS;");
      out.println("    }");
      out.println();
    }
    if (takesPath) {
      out.println("    @Override");
      out.println("    public boolean takesActivePath() {");
      out.println("      return true;");
      out.println("    }");
      out.println();
      out.println("    @Override");
      out.println("    public " + targetFq + " forward(final " + sourceFq + " s, final " + PATH_TYPE + " __path) {");
      out.println("      return " + bridgeName + ".forward(s, __path);");
      out.println("    }");
      out.println();
      if (!forwardOnly) {
        out.println("    @Override");
        out.println("    public " + sourceFq + " backward(final " + targetFq + " t, final " + PATH_TYPE + " __path) {");
        out.println("      return " + bridgeName + ".backward(t, __path);");
        out.println("    }");
        out.println();
      }
    }
    if (declared) {
      out.println("    @Override");
      out.println("    public boolean declaresPair() {");
      out.println("      return true;");
      out.println("    }");
      out.println();
    }
    out.println("    @Override");
    out.println("    public boolean declaresUnwalkedProperties() {");
    out.println("      return true;");
    out.println("    }");
    emitPropertySet(out, "unwalkedSourceProperties", unwalkedSource);
    emitPropertySet(out, "unwalkedTargetProperties", unwalkedTarget);
    out.println("  }");
    out.println();
    emitBridgeFnJavadoc(out);
    out.print(suppression);
    out.println("  public static final BridgeFn<" + sourceFq + ", " + targetFq + "> BRIDGE_FN = new Fn();");
    out.print(suppression);
    out.println(
      "  public static final Telescope<" + sourceFq + ", " + targetFq + "> BRIDGE = Telescope.bridge(BRIDGE_FN);"
    );
  }

  /**
   * An override of the {@code BridgeFn} method {@code name} answering {@code properties}, if any.
   */
  private static void emitPropertySet(final PrintWriter out, final String name, final Set<String> properties) {
    if (properties.isEmpty()) return;
    final var listed = properties
      .stream()
      .map(p -> "\"" + p + "\"")
      .collect(Collectors.joining(", "));
    out.println();
    out.println("    @Override");
    out.println("    public java.util.Set<String> " + name + "() {");
    out.println("      return java.util.Set.of(" + listed + ");");
    out.println("    }");
  }

  /**
   * The {@code rawtypes} suppression line for a member of a bridge that names any of {@code
   * classes}, or empty when none is generic.
   *
   * <p>A bridge names each class raw. A static member cannot name a class's type variables, and a
   * wildcard is no substitute in a public signature: {@code BridgeFn<Src<?>, Dst<?>>} is not
   * assignable to the {@code BridgeFn<Src, Dst>} a caller declares, and a {@code Src<?>} returned
   * by {@code backward} cannot be assigned to the {@code Src<String>} a caller holds. The raw type
   * accepts both, so a raw name is the type every caller can use.
   */
  private static String rawNameSuppression(final List<TypeElement> classes) {
    for (final var c : classes) if (!c.getTypeParameters().isEmpty()) return RAW_TYPES_SUPPRESSION + "\n";
    return "";
  }

  /**
   * Block form of {@code body} preceded by one {@code final} declaration per hoisted read. {@code
   * body} arrives in {@link #buildExpr}'s two shapes: an expression, which gets wrapped in a block
   * returning it, and an existing block (the setters write strategy emits one), whose brace the
   * declarations are spliced behind — wrapping a block would emit {@code return { … };}.
   */
  private static String withPrelude(final LinkedHashMap<String, String> locals, final String body) {
    if (locals.isEmpty()) return body;
    final var sb = new StringBuilder("{ ");
    for (final var decl : locals.values()) sb.append("final ").append(decl).append(" ");
    if (body.startsWith("{")) return sb.append(body.substring(1).trim()).toString();
    return sb.append("return ").append(body).append("; }").toString();
  }

  /**
   * The javadoc above the emitted {@code BRIDGE_FN} constant. Both the plain and the sealed bridge
   * emit it, and it describes what the constant is rather than what it costs: which of the two
   * shapes measures faster is tier-dependent and has not been stable across benchmark runs, so a
   * figure quoted here would be a claim this code cannot keep true. The published comparison is the
   * one place the numbers live.
   */
  private static void emitBridgeFnJavadoc(final PrintWriter out) {
    out.println("  /** Directly-callable form of this bridge: a {@link BridgeFn} over the generated");
    out.println("   * static methods, reached through one interface hop and without lattice composition.");
    out.println("   * {@code BRIDGE} is the composable value for the same conversion — pick by the shape");
    out.println("   * the call site needs. */");
  }

  /**
   * Emit the method body for {@code body} returned from {@link #buildExpr}. {@code body} comes in
   * two shapes: an <em>expression</em> ({@code new Foo(...)}, {@code Foo.builder()...build()}) that
   * needs wrapping with {@code return ... ;}, or a <em>block</em> ({@code { final var out = ...;
   * ... return out; }}) that's already a statement list and just needs the braces stripped.
   */
  private static void emitMethodBody(final PrintWriter out, final String body) {
    if (body.startsWith("{")) {
      // Block form: "{ final var out = ...; ...; return out; }" — emit statements directly.
      // Strip outer braces and split on the existing semicolons + spaces. Indent each line.
      final var inner = body.substring(1, body.length() - 1).trim();
      for (final var stmt : inner.split("(?<=;) ")) {
        if (!stmt.isBlank()) out.println("    " + stmt.trim());
      }
    } else {
      out.println("    return " + body + ";");
    }
  }

  /**
   * Per-field conversion plan. Mirrors the runtime {@code DeepMap.autoIso} dispatch shape so
   * codegen has feature parity:
   *
   * <ul>
   *   <li>{@code IDENTITY} — types match exactly; pass the value through unchanged.
   *   <li>{@code PRIM_WRAPPER} — one side primitive, the other its boxed wrapper; auto box/unbox,
   *       null-coalescing to the primitive's JLS default on the unbox direction.
   *   <li>{@code RECURSE} — scalar sub-pair with both sides reflectable; reference its
   *       forward/backward methods directly.
   *   <li>{@code LIST}, {@code SET}, {@code MAP_VALUES}, {@code OPTIONAL} — same-kind container on
   *       both sides with element types that need a sub-bridge; lift element-wise via stream / map.
   *   <li>{@code OPTIONAL_TO_NULLABLE} — source is {@code Optional<X>}, target is plain (nullable)
   *       {@code Y}; bridge the element and unwrap on forward / wrap on backward.
   *   <li>{@code NULLABLE_TO_OPTIONAL} — mirror direction.
   * </ul>
   *
   * <p>This flat record now carries several components that are live only for a subset of {@link
   * Kind}s (the container-impl and raw-container fields for LIST/SET/MAP_VALUES, the null-default
   * fields for PRIM_WRAPPER, the qualifier for TRANSFORM) — the per-variant validity matrix lives
   * in the field comments, not the type. That is acceptable for this private, single-file plan
   * object, but it is the binding constraint now: do NOT add a further variant-specific component
   * to this flat shape. The next container/variant feature should first convert this to a sealed
   * hierarchy (a Container variant carrying kind/sub/impls/raw, separate PrimWrapper / Recurse /
   * Transform / Identity variants) so the compiler enforces the matrix the comments currently
   * describe.
   */
  private record FieldPlan(
    Kind kind,
    String subBridgeName,
    String qualifierMethod,
    // PRIM_WRAPPER only: the JLS-default literal to coalesce a null read to, per direction, or
    // null
    // when that direction writes the wrapper side (which tolerates null). Mirrors the runtime
    // primitiveWrapperIso's fwdDefault / bwdDefault.
    String fwdNullDefault,
    String bwdNullDefault,
    // LIST/SET/MAP_VALUES only: the fully-qualified name of the concrete collection/map class to
    // allocate for
    // the forward (target) and backward (source) outputs, used by the inline identity-element
    // copy
    // in applyForward/applyBackward. Null for non-container kinds (the element-bridging helper
    // path
    // recomputes its allocation from the field types directly). Mirrors DeepMap's allocation
    // table.
    String fwdContainerImpl,
    String bwdContainerImpl,
    // LIST/SET/MAP_VALUES only: true when at least one side is allocated as a Collection/Map type
    // the adopter wrote rather than a JDK class — a raw subtype (`class ImageUrls extends
    // ArrayList<ImageUrl>`, whose element type lives in the supertype) or a generic one (`class
    // MyList<T> extends ArrayList<T>`). Either is allocated via its no-arg constructor, because
    // subclasses do not inherit the JDK copy ctor, so both route to the self-contained helpers
    // instead of the inline copy-ctor path.
    boolean rawContainer,
    // RECURSE only: true when subBridgeName is the class a via row names rather than an
    // auto-derived sub-bridge. Auto-derived bridges open their forward/backward with a null
    // guard; a user class carries no such guarantee, so the caller emits the guard.
    boolean userSuppliedBridge
  ) {
    enum Kind {
      IDENTITY,
      PRIM_WRAPPER,
      RECURSE,
      LIST,
      SET,
      MAP_VALUES,
      OPTIONAL,
      OPTIONAL_TO_NULLABLE,
      NULLABLE_TO_OPTIONAL,
      TRANSFORM,
      // A container of one declared type on both sides, copied by the runtime's ContainerCopy.of
      // so both paths copy the same way. subBridgeName carries the declared raw type's name.
      COPY,
      // Two different enums converted constant to constant by name. subBridgeName names the
      // nested class whose forward and backward hold the two switches.
      ENUM,
      // Two different scalars a built-in conversion takes between. subBridgeName names the nested
      // class whose forward and backward parse, write as text or widen.
      CONVERT,
      // A list against a set, either way round. subBridgeName names the nested class whose forward
      // and backward each rebuild one container as the other side's kind.
      RESHAPE,
    }

    static FieldPlan identity() {
      return new FieldPlan(Kind.IDENTITY, null, null, null, null, null, null, false, false);
    }

    // Attach the concrete-impl class names for a LIST/SET/MAP_VALUES plan — the classes the inline
    // identity-element copy allocates for the forward (target) and backward (source) outputs.
    FieldPlan withContainerImpls(final String fwdImpl, final String bwdImpl) {
      return new FieldPlan(
        kind,
        subBridgeName,
        qualifierMethod,
        fwdNullDefault,
        bwdNullDefault,
        fwdImpl,
        bwdImpl,
        false,
        userSuppliedBridge
      );
    }

    // An Optional unwrapped into a primitive: the literal an empty one gives, as a null of the same
    // name gives it.
    FieldPlan withForwardDefault(final String literal) {
      return new FieldPlan(
        kind,
        subBridgeName,
        qualifierMethod,
        literal,
        bwdNullDefault,
        fwdContainerImpl,
        bwdContainerImpl,
        false,
        userSuppliedBridge
      );
    }

    FieldPlan asRawContainer() {
      return new FieldPlan(
        kind,
        subBridgeName,
        qualifierMethod,
        fwdNullDefault,
        bwdNullDefault,
        fwdContainerImpl,
        bwdContainerImpl,
        true,
        userSuppliedBridge
      );
    }

    // Primitive ↔ boxed wrapper. The direction that writes the primitive side null-coalesces a null
    // read to that primitive's JLS default; the direction that writes the wrapper passes through
    // (null is a legal wrapper value). Exactly one of the two defaults is non-null for any given
    // pair. Matches the runtime DeepMap.primitiveWrapperIso.
    static FieldPlan primWrapper(final String fwdNullDefault, final String bwdNullDefault) {
      return new FieldPlan(Kind.PRIM_WRAPPER, null, null, fwdNullDefault, bwdNullDefault, null, null, false, false);
    }

    static FieldPlan recurse(final String subBridgeName) {
      return new FieldPlan(
        Kind.RECURSE,
        Objects.requireNonNull(subBridgeName),
        null,
        null,
        null,
        null,
        null,
        false,
        false
      );
    }

    // A RECURSE plan whose bridge is the class a via row names rather than an auto-derived
    // sub-bridge — the caller must null-guard the conversion call.
    static FieldPlan viaBridge(final String subBridgeName) {
      return new FieldPlan(
        Kind.RECURSE,
        Objects.requireNonNull(subBridgeName),
        null,
        null,
        null,
        null,
        null,
        false,
        true
      );
    }

    static FieldPlan copy(final String declaredRawFqn) {
      return new FieldPlan(
        Kind.COPY,
        Objects.requireNonNull(declaredRawFqn),
        null,
        null,
        null,
        null,
        null,
        false,
        false
      );
    }

    static FieldPlan ofKind(final Kind kind, final String subBridgeName) {
      return new FieldPlan(kind, Objects.requireNonNull(subBridgeName), null, null, null, null, null, false, false);
    }

    // Qualifier-dispatch TRANSFORM variant: the `using` class hosts a named static method, NOT a
    // BridgeFn implementor. Codegen emits a direct {@code UsingClass.methodName(value)} call and
    // does not declare a {@code __tx_<field>} singleton instance.
    static FieldPlan ofTransformQualified(final String usingClassFqn, final String method) {
      return new FieldPlan(
        Kind.TRANSFORM,
        Objects.requireNonNull(usingClassFqn),
        Objects.requireNonNull(method),
        null,
        null,
        null,
        null,
        false,
        false
      );
    }
  }

  /**
   * Container shape of a type — mirrors {@code DeepMap.ContainerShape}. {@code null} keyType for
   * non-Map shapes; the keyType on a Map is validated to match across the source/target pair so the
   * lift preserves keys identically.
   */
  private record ContainerShape(FieldPlan.Kind kind, TypeMirror elementType, TypeMirror keyType) {}

  /**
   * The container shape of a type, asked of the shared pairing spec so that what counts as a
   * container is one decision rather than two. That includes a class declaring no type parameters
   * of its own, which the spec views through the supertype that fixes them. {@code null} when the
   * spec gives no view, as for a generic class used raw or a map whose key type the spec cannot
   * compare, and nothing else is asked: a container the spec gives no view is not lifted here.
   *
   * <p>Both sides are needed because a field declared as the general {@code Collection} has named
   * no shape of its own, and the spec settles such a view against the other side of the pair.
   */
  private ContainerShape containerShapeOf(final TypeMirror type, final TypeMirror other) {
    final var view = rules.settledAgainst(rules.containerViewOf(type), rules.containerViewOf(other));
    if (view == null) return null;
    return new ContainerShape(
      switch (view.kind()) {
        case LIST -> FieldPlan.Kind.LIST;
        case SET -> FieldPlan.Kind.SET;
        case MAP_VALUES -> FieldPlan.Kind.MAP_VALUES;
        case OPTIONAL -> FieldPlan.Kind.OPTIONAL;
        // Settled against the other side above, so a view still carrying it here means the spec
        // stopped doing that.
        case COLLECTION -> throw new IllegalStateException(
          "a Collection-declared container reached the plan without taking a shape"
        );
      },
      view.elementType(),
      view.keyType()
    );
  }

  /**
   * The suppression a helper carries when a container it names is, or holds, a generic class used
   * raw: such a type is raw wherever it is written, and a copy between raw containers is unchecked
   * by construction.
   */
  private static final String RAW_SUPPRESSION = "  @SuppressWarnings({\"unchecked\", \"rawtypes\"})";

  /**
   * The suppression a member carries when it names a generic class raw and reads nothing through it
   * unchecked.
   */
  private static final String RAW_TYPES_SUPPRESSION = "  @SuppressWarnings(\"rawtypes\")";

  /**
   * {@code suppression}, the line a bridge's method carries, widened to {@code unchecked} where one
   * of {@code checks} casts to a class given type arguments, or where a {@code via} row's call is
   * unchecked, {@code via}. A line that suppresses anything already suppresses {@code rawtypes}, so
   * a widened one suppresses both.
   */
  private static String uncheckedIn(
    final Map<String, ArgumentCheck> checks,
    final String suppression,
    final boolean via
  ) {
    if (!via && checks.values().stream().noneMatch(ArgumentCheck::unchecked)) return suppression;
    return suppression.isEmpty() ? "  @SuppressWarnings(\"unchecked\")\n" : RAW_SUPPRESSION + "\n";
  }

  /**
   * Whether a type is, or has among its type arguments at any depth, a sealed interface or a record
   * or bean given type arguments, which converts through a sub-bridge that names it raw.
   */
  private boolean givesBridgedArguments(final TypeMirror type) {
    if (!(type instanceof DeclaredType declared)) return false;
    final var bridged = sealedInterface(declared) || isReflectableDeclared(declared);
    if (bridged && !declared.getTypeArguments().isEmpty()) return true;
    return declared.getTypeArguments().stream().anyMatch(this::givesBridgedArguments);
  }

  /** Whether a type is, or has among its type arguments at any depth, a generic class used raw. */
  private static boolean mentionsRawUse(final TypeMirror type) {
    if (usedRaw(type)) return true;
    return (
      type instanceof DeclaredType declared &&
      declared.getTypeArguments().stream().anyMatch(BridgeProcessor::mentionsRawUse)
    );
  }

  /** Whether a declared type is a generic class written without its type arguments. */
  private static boolean usedRaw(final TypeMirror type) {
    return (
      type instanceof DeclaredType declared &&
      declared.getTypeArguments().isEmpty() &&
      !((TypeElement) declared.asElement()).getTypeParameters().isEmpty()
    );
  }

  /**
   * The kind a pair is copied as when the shared spec decides an element-for-element copy, or null
   * when it decides anything else. The spec has already checked that the two sides agree on every
   * kind axis, so the target alone says which kind that is.
   */
  private FieldPlan.Kind copyKindOf(final PairDecision<TypeMirror> decision, final TypeMirror target) {
    if (decision instanceof PairDecision.MapCopy) return FieldPlan.Kind.MAP_VALUES;
    if (!(decision instanceof PairDecision.CollectionCopy)) return null;
    return assignableToRaw(target, "java.util.Set") ? FieldPlan.Kind.SET : FieldPlan.Kind.LIST;
  }

  // The type arguments of `type`'s view as the JDK container `rawFqn` (e.g. the `<ImageUrl>` of the
  // `java.util.List` supertype of `class ImageUrls extends ArrayList<ImageUrl>`). Walks the
  // supertype graph until it finds the declared supertype whose erasure is exactly `rawFqn` and
  // carries concrete type arguments. Returns an empty list when there is no such concrete view
  // (e.g. a raw use of a generic type, where the args are unresolved type variables).
  private List<? extends TypeMirror> containerViewArgs(final TypeMirror type, final String rawFqn) {
    final var types = processingEnv.getTypeUtils();
    final var rawEl = processingEnv.getElementUtils().getTypeElement(rawFqn);
    if (rawEl == null) return List.of();
    final var rawErasure = types.erasure(rawEl.asType());
    final Deque<TypeMirror> queue = new ArrayDeque<>();
    final Set<String> seen = new HashSet<>();
    queue.add(type);
    while (!queue.isEmpty()) {
      final var t = queue.poll();
      if (t instanceof DeclaredType dt && dt.asElement() instanceof TypeElement te) {
        if (!seen.add(te.getQualifiedName().toString())) continue;
        if (types.isSameType(types.erasure(t), rawErasure) && !dt.getTypeArguments().isEmpty()) {
          return dt.getTypeArguments();
        }
      }
      queue.addAll(types.directSupertypes(t));
    }
    return List.of();
  }

  // True when `type`'s erasure is assignable to the raw interface named by `rawFqn`.
  private boolean assignableToRaw(final TypeMirror type, final String rawFqn) {
    final var types = processingEnv.getTypeUtils();
    final var raw = processingEnv.getElementUtils().getTypeElement(rawFqn);
    if (raw == null) return false;
    return types.isAssignable(types.erasure(type), types.erasure(raw.asType()));
  }

  // FQN of a container's declared raw class (e.g. java.util.List, java.util.LinkedList) — the type
  // a
  // helper must declare as its return so the rebuild assigns it to the target field directly.
  private static String containerRawFqn(final TypeMirror container) {
    return ((TypeElement) ((DeclaredType) container).asElement()).getQualifiedName().toString();
  }

  /**
   * Why a container field cannot be emitted, in the words the shared allocation rules refuse it
   * with, which are the words the reflective path refuses the same field with.
   */
  private static String refusedContainerMessage(
    final TypeElement source,
    final TypeElement target,
    final String fieldName,
    final String reason
  ) {
    return (
      "@Bridge " + source.getSimpleName() + " -> " + target.getSimpleName() + ": field '" + fieldName + "': " + reason
    );
  }

  /**
   * Reports a sorted target nothing can order, as the shared rules decide it, and answers whether
   * it did: a set whose converted elements are of a class that is not comparable, or a map whose
   * keys are of one and whose class cannot be handed a comparator. Asked once the element pair has
   * planned, so a pairing refused for another reason keeps that reason.
   */
  private boolean refusesUnorderable(
    final TypeElement source,
    final TypeElement target,
    final Field sf,
    final Field tf,
    final ContainerShape srcShape,
    final ContainerShape tgtShape
  ) {
    final String message;
    if (
      srcShape.kind() == FieldPlan.Kind.SET &&
      rules.unorderableSortedTarget(srcShape.elementType(), tgtShape.elementType(), tf.type())
    ) {
      message = PairingMessages.unorderableSortedElement(
        sf.name(),
        tf.type().toString(),
        tgtShape.elementType().toString()
      );
    } else if (
      srcShape.kind() == FieldPlan.Kind.MAP_VALUES && rules.unorderableSortedKeys(tgtShape.keyType(), tf.type())
    ) {
      message = PairingMessages.unorderableSortedKey(sf.name(), tf.type().toString(), tgtShape.keyType().toString());
    } else {
      return false;
    }
    error(source, "@Bridge " + source.getSimpleName() + " -> " + target.getSimpleName() + ": " + message);
    return true;
  }

  /**
   * Whether this side may be built by handing {@code from}, the other side's value, to a copy
   * constructor, as the shared allocation rules decide it for the reflective path too. The test is
   * directional: a constructor that takes a {@code Collection} accepts any of them, while one
   * narrowed to {@code ArrayList} does not accept a {@code List}, and only the value actually being
   * passed decides which. A side reached through its builder is never copied: the builder is what
   * builds it.
   */
  private boolean copyConstructs(
    final TypeMirror container,
    final FieldPlan.Kind kind,
    final TypeMirror from,
    final String bridgePkg
  ) {
    if (builderAllocExpr(container, kind, bridgePkg) != null) return false;
    return allocation.copiesInPlace(container, family(kind), from, bridgePkg);
  }

  private static boolean isContainerKind(final FieldPlan.Kind kind) {
    return kind == FieldPlan.Kind.LIST || kind == FieldPlan.Kind.SET || kind == FieldPlan.Kind.MAP_VALUES;
  }

  /**
   * The class a container declared as {@code container}, built as {@code kind}, is rebuilt as, by
   * the shared allocation rules the reflective path builds the same field by: the class the shared
   * table names, the family default standing in for an interface or abstract type, or the declared
   * class itself. A declaration the rules refuse answers its own name, which every gate refuses
   * before anything is rendered from it.
   */
  private String concreteImplFqn(final TypeMirror container, final FieldPlan.Kind kind) {
    return allocation.implementationFor(container, family(kind)) instanceof Allocation.Build build
      ? build.implName()
      : ((TypeElement) ((DeclaredType) container).asElement()).getQualifiedName().toString();
  }

  /**
   * The shared rules' answer for a container the bridge, emitted into {@code bridgePkg}, builds.
   */
  private Allocation allocationOf(final TypeMirror container, final FieldPlan.Kind kind, final String bridgePkg) {
    return allocation.allocate(container, family(kind), bridgePkg);
  }

  /** The family a container plan builds, as the shared rules name it. */
  private static ContainerView.Kind family(final FieldPlan.Kind kind) {
    return switch (kind) {
      case LIST -> ContainerView.Kind.LIST;
      case SET -> ContainerView.Kind.SET;
      case MAP_VALUES -> ContainerView.Kind.MAP_VALUES;
      default -> throw new IllegalStateException("not a collection/map kind: " + kind);
    };
  }

  private static String simpleName(final String fqn) {
    final var dot = fqn.lastIndexOf('.');
    return dot < 0 ? fqn : fqn.substring(dot + 1);
  }

  /**
   * Allocation expression for a container that will be filled with {@code src.size()} elements,
   * written through the call the shared allocation rules decide, which is the call the reflective
   * path makes for the same class.
   *
   * <p>An ordering to carry decides first, whatever the call: a sorted container is built from the
   * order its source kept rather than from a size. A comparator that is null is natural ordering,
   * which the no-argument constructor already gives; handing the null over instead would reach a
   * constructor free to reject it.
   *
   * @param typeArgs the emitted type-argument clause, angle brackets included, or empty for a class
   *     that declares no type parameters or is allocated raw; see {@link #typeArgumentClause}
   * @param ordering the constructor argument carrying a sorted container's ordering, empty for
   *     every class that has none to carry
   */
  private String sizedAlloc(
    final TypeMirror container,
    final FieldPlan.Kind kind,
    final String implFqn,
    final String typeArgs,
    final String ordering
  ) {
    if (!ordering.isEmpty()) {
      return (
        ordering + " == null ? new " + implFqn + typeArgs + "() : new " + implFqn + typeArgs + "(" + ordering + ")"
      );
    }
    final var call =
      allocation.implementationFor(container, family(kind)) instanceof Allocation.Build build
        ? build.call()
        : Allocation.Call.NO_ARG;
    return switch (call) {
      // A factory method takes explicit type arguments or none: a diamond is not written there, and
      // leaving them off lets the assignment infer them, as the diamond does for a constructor.
      case TABLE_FACTORY -> implFqn +
      "." +
      (typeArgs.equals("<>") ? "" : typeArgs) +
      "new" +
      simpleName(implFqn) +
      "(src.size())";
      case COUNT -> "new " + implFqn + typeArgs + "(src.size())";
      case TABLE_ARITHMETIC -> "new " + implFqn + typeArgs + "((int) Math.ceil(src.size() / 0.75d))";
      case KEY_CLASS -> "new " + implFqn + typeArgs + "(" + keyClassLiteral(container) + ")";
      case NO_ARG, ORDERING -> "new " + implFqn + typeArgs + "()";
    };
  }

  /**
   * The class literal of a declared map's key type, which a container built from one is handed. The
   * shared rules build such a container only where the declaration names a key type, and every gate
   * asks them before anything is rendered, so a missing one is a broken invariant, reported as the
   * refusal those rules would have made rather than as a null dereference.
   */
  private String keyClassLiteral(final TypeMirror container) {
    final var view = rules.containerViewOf(container);
    if (view == null || view.keyType() == null) {
      throw new IllegalStateException(PairingMessages.noKeyClass(container.toString()));
    }
    return processingEnv.getTypeUtils().erasure(view.keyType()) + ".class";
  }

  /**
   * What follows the class name when {@code implFqn} is allocated: {@code typeArgs} in angle
   * brackets, which is the diamond when it is empty, or nothing at all for a class that declares no
   * type parameters. javac rejects a diamond and an argument list alike on a non-generic class, and
   * a container subtype that fixes its supertype's arguments is one.
   */
  private String typeArgumentClause(final String implFqn, final String typeArgs) {
    final var implEl = processingEnv.getElementUtils().getTypeElement(implFqn);
    return implEl != null && implEl.getTypeParameters().isEmpty() ? "" : "<" + typeArgs + ">";
  }

  /**
   * For each named field pair (source.name has same name on both sides), decide how to convert.
   * Identity links pass the value through unchanged. Recursive links queue a sub-pair for emission
   * and reference its forward/backward methods. Returns {@code null} on a type mismatch that we
   * can't bridge — the caller skips emission for this pair.
   */
  private Map<String, FieldPlan> planFields(
    final TypeElement source,
    final TypeElement target,
    final List<Field> sourceFields,
    final List<Field> targetFields,
    final Map<String, String> renames,
    final Map<String, String> transforms,
    final Map<String, String> transformMethods,
    final Map<String, String> viaMappers,
    final Map<String, ViaLift> viaLifts,
    final Deque<TypePair> pending,
    final Set<TypePair> seen,
    final boolean lenient,
    final String parentPkg
  ) {
    nestedElements.clear();
    builtInNeeded.clear();
    builtInBoxed.clear();
    referenceElements.clear();
    viaElementMethods.clear();
    threadedRefs.clear();
    if (planningBridge != null) referenceUses.remove(planningBridge);
    final var plans = new LinkedHashMap<String, FieldPlan>();
    for (final var sf : sourceFields) {
      // Per-field transform supersedes the type-match logic — the transform IS the contract.
      if (transforms.containsKey(sf.name())) {
        final var method = transformMethods.get(sf.name());
        if (method != null && !method.isEmpty()) {
          // Qualifier-dispatch variant: emit a direct UsingClass.methodName(...) call.
          plans.put(sf.name(), FieldPlan.ofTransformQualified(transforms.get(sf.name()), method));
        } else {
          plans.put(sf.name(), FieldPlan.ofKind(FieldPlan.Kind.TRANSFORM, transforms.get(sf.name())));
        }
        continue;
      }
      // Per-field viaMapper supersedes auto-recursion — the user-supplied bridge class IS the
      // contract. Emit a RECURSE plan whose subBridgeName is the user's class FQN; applyForward /
      // applyBackward already emit `<class>.forward(...)` / `<class>.backward(...)` for RECURSE,
      // so no new dispatch arm is needed.
      // A via row lifted over a container's elements is planned as any other container whose
      // elements convert, with its own element class in place of a sub-bridge.
      final var lift = viaLifts.get(sf.name());
      if (viaMappers.containsKey(sf.name()) && lift == null) {
        plans.put(sf.name(), FieldPlan.viaBridge(viaMappers.get(sf.name())));
        continue;
      }
      final var tf = fieldByName(targetFields, renames.getOrDefault(sf.name(), sf.name()));
      // (0) In an edit mapper and in a chain, a property the persistence mapping makes a
      //     reference to another entity is written as the entity its source names by identifier,
      //     made through the service the reference names, unless the source is a value of the
      //     entity's own class.
      if (planningReferences && lift == null && tf != null) {
        final var reference = planReference(source, target, sf, tf);
        if (REFUSED_REFERENCE.equals(reference)) return null;
        if (reference != null) {
          plans.put(sf.name(), FieldPlan.ofKind(FieldPlan.Kind.CONVERT, reference));
          continue;
        }
      }
      // (1) Same type → identity, unless the shared rules copy it: a container of one declared
      //     type is copied by the runtime's ContainerCopy, the copy the reflective path makes, so
      //     the target never shares the source's container and its elements pass through.
      //     A property a chain's word converts through a mapper the chain names is converted
      //     through it, whatever its two classes.
      if (lift == null && isSameType(sf.type(), tf.type()) && !namedBelow(sf.name())) {
        plans.put(
          sf.name(),
          passesThrough(sf.type(), sf.name()) ? FieldPlan.identity() : FieldPlan.copy(rawName(sf.type()))
        );
        continue;
      }
      // (1b) Primitive ↔ its boxed wrapper (boolean↔Boolean, int↔Integer, …). No sub-bridge is
      //      derived (the primitive isn't a declared type and the wrapper isn't
      // telescope-recursable).
      //      The read auto-boxes when it writes the wrapper side and auto-unboxes when it writes
      // the
      //      primitive side; on the unbox direction a null wrapper null-coalesces to that
      // primitive's
      //      JLS default instead of NPE-ing, mirroring the runtime DeepMap.primitiveWrapperIso.
      //      forward writes the target, backward writes the source — so the default applies to
      //      whichever of those is the primitive (primitiveDefaultLiteral is empty for the
      // wrapper).
      if (isPrimitiveWrapperPair(sf.type(), tf.type())) {
        // A chain refuses a null into a primitive, in the runtime path's words.
        final var fwdNullDefault = tf.type().getKind().isPrimitive()
          ? !chainLane()
            ? nullIntoPrimitive(target, tf.name(), tf.type(), sf.name())
            : writesPrimitive(target, tf.name())
              ? nullIntoPrimitive(target, tf.name(), tf.type(), sf.name())
              : null
          : null;
        final var bwdNullDefault = primitiveDefaultLiteral(sf.type().getKind()).orElse(null);
        plans.put(sf.name(), FieldPlan.primWrapper(fwdNullDefault, bwdNullDefault));
        continue;
      }
      // (1c) Two different enums: constant to constant by name, where the shared spec finds a
      //      counterpart for every constant in each direction the bridge converts.
      if (rules.bothEnums(sf.type(), tf.type())) {
        final var name = planEnum(source, target, sf.name(), sf.type(), tf.type(), lenient);
        if (name == null) return null;
        plans.put(sf.name(), FieldPlan.ofKind(FieldPlan.Kind.ENUM, name));
        continue;
      }
      // (1d) Two different scalars a built-in conversion takes between, converted by a nested
      //      class calling the JDK's own parse, valueOf or widening, or refused in the shared
      //      spec's words. A renamed pair is named as the runtime names it.
      final var component = tf.name().equals(sf.name())
        ? sf.name()
        : PairingMessages.renamedComponent(sf.name(), tf.name());
      fieldComponent = component;
      fieldSource = sf.name();
      fieldTarget = tf.name();
      final var builtIn = lift == null ? rules.builtIn(sf.type(), tf.type(), component, lenient) : null;
      if (builtIn != null) {
        final var name = planBuiltIn(source, target, sf.type(), tf.type(), component, builtIn);
        if (name == null) return null;
        plans.put(sf.name(), FieldPlan.ofKind(FieldPlan.Kind.CONVERT, name));
        continue;
      }
      // (2) Container shape detection — both sides container of the same kind with element types
      //     that need their own sub-bridge. List/Set/Optional/Map values, key-equal Map.
      final var srcShape = containerShapeOf(sf.type(), tf.type());
      final var tgtShape = containerShapeOf(tf.type(), sf.type());
      // (2-reshape) A list against a set: a nested class rebuilds each side as its own kind.
      if (lift == null && srcShape != null && tgtShape != null && reshapes(srcShape.kind(), tgtShape.kind())) {
        final var name = planReshape(
          source,
          target,
          sf.name(),
          sf.type(),
          tf.type(),
          srcShape,
          tgtShape,
          pending,
          seen,
          lenient,
          parentPkg
        );
        if (name == null) return null;
        plans.put(sf.name(), FieldPlan.ofKind(FieldPlan.Kind.RESHAPE, name));
        continue;
      }
      if (srcShape != null && tgtShape != null && srcShape.kind() == tgtShape.kind()) {
        if (srcShape.kind() == FieldPlan.Kind.MAP_VALUES && !isSameType(srcShape.keyType(), tgtShape.keyType())) {
          error(
            source,
            "@Bridge " +
              source.getSimpleName() +
              " -> " +
              target.getSimpleName() +
              ": field '" +
              sf.name() +
              "' has incompatible Map key types — " +
              srcShape.keyType() +
              " vs " +
              tgtShape.keyType() +
              ". Map key types must match exactly; codegen preserves source keys."
          );
          return null;
        }
        final var subPlan =
          lift != null
            ? viaElement(srcShape, tgtShape, lift, viaMappers.get(sf.name()))
            : planElementSubBridge(
                source,
                target,
                sf.name(),
                srcShape.elementType(),
                tgtShape.elementType(),
                srcShape.kind(),
                pending,
                seen,
                lenient,
                parentPkg
              );
        if (subPlan == null) return null;
        if (refusesUnorderable(source, target, sf, tf, srcShape, tgtShape)) return null;
        // Only one of the container routes copy-constructs. The inline copy hands the source
        // container to the output's constructor and is reachable solely when the element type is
        // identity; every other route — the self-contained helper for identity elements, the
        // element-bridging helpers for the rest — allocates no-arg and fills. So the constructor a
        // container must offer depends on the route it takes, and the route depends on its
        // elements. Forward hands the source to the target's constructor and backward does the
        // reverse, so each side is asked about the value it will actually receive.
        if (isContainerKind(subPlan.kind())) {
          // Whatever route the container takes, it allocates a class that has to BE the declared
          // type. That is decided before the route is, so it is asked first.
          final var unassignable = firstUnassignableContainer(sf.type(), tf.type(), subPlan.kind(), parentPkg);
          if (unassignable != null) {
            error(source, refusedContainerMessage(source, target, sf.name(), unassignable));
            return null;
          }
          final var elementIdentity = IDENTITY_ELEMENT_SENTINEL.equals(subPlan.subBridgeName());
          // Which side a copy constructor can build is the shared allocation rules' decision, which
          // the reflective path makes too. A side reached through its builder is not copied, since
          // the builder is what builds it.
          final var inlineCopy =
            elementIdentity &&
            copyConstructs(tf.type(), subPlan.kind(), sf.type(), parentPkg) &&
            copyConstructs(sf.type(), subPlan.kind(), tf.type(), parentPkg);
          if (!inlineCopy) {
            final var badAlloc = firstNonAllocatableContainer(sf.type(), tf.type(), subPlan.kind(), parentPkg);
            if (badAlloc != null) {
              error(source, refusedContainerMessage(source, target, sf.name(), badAlloc));
              return null;
            }
            // Identity elements have no helper of their own, so they take the self-contained one.
            // Bridged elements already route to emitListHelper / emitSetHelper / emitMapHelper,
            // which allocate the same way — they only needed the allocation checked first.
            if (elementIdentity) {
              plans.put(sf.name(), subPlan.asRawContainer());
              continue;
            }
          }
        }
        // Attach the concrete-impl class the inline identity-element copy allocates: the target's
        // class on forward, the source's on backward — so a field typed as a concrete subtype
        // (LinkedList, TreeSet, …) is rebuilt as that class, not the default impl.
        final var withImpls = switch (subPlan.kind()) {
          case LIST, SET, MAP_VALUES -> subPlan.withContainerImpls(
            concreteImplFqn(tf.type(), subPlan.kind()),
            concreteImplFqn(sf.type(), subPlan.kind())
          );
          default -> subPlan;
        };
        plans.put(sf.name(), withImpls);
        continue;
      }
      // (2-copy) A same-kind pair the shared spec copies element for element with no view to lift
      //     through: a generic class used raw against another used raw, or against a side fixing
      //     every argument to Object. Nothing either side holds can be of a type the other does not
      //     admit, so the elements are copied into the class the target allocates.
      final var copyRefusal = rules.copyRefusal(sf.type(), tf.type());
      if (
        copyRefusal != null && rules.decidePair(sf.type(), tf.type(), sf.name()) instanceof PairDecision.Incompatible
      ) {
        // A pair of same-kind containers the shared spec refuses because one side has no class to
        // build, refused in the spec's words, which are the reflective path's.
        error(source, refusedContainerMessage(source, target, sf.name(), copyRefusal));
        return null;
      }
      final var copy = copyKindOf(rules.decidePair(sf.type(), tf.type(), sf.name()), tf.type());
      if (copy != null) {
        // The spec copies an interface only where the allocation table names a default for it, and
        // every default implements the declaration it is named for, so assignability holds by
        // construction. A concrete class it cannot probe, and its constructor is checked here.
        final var badAlloc = firstNonAllocatableContainer(sf.type(), tf.type(), copy, parentPkg);
        if (badAlloc != null) {
          error(source, refusedContainerMessage(source, target, sf.name(), badAlloc));
          return null;
        }
        plans.put(sf.name(), FieldPlan.ofKind(copy, IDENTITY_ELEMENT_SENTINEL).asRawContainer());
        continue;
      }
      // (3) Cross-paradigm Optional↔nullable bridge — one side has Optional<X>, the other has
      //     plain (possibly null) X. Element side must be reflectable to bridge.
      if (srcShape != null && srcShape.kind() == FieldPlan.Kind.OPTIONAL && tgtShape == null) {
        final var subPlan = planElementSubBridge(
          source,
          target,
          sf.name(),
          srcShape.elementType(),
          tf.type(),
          FieldPlan.Kind.OPTIONAL_TO_NULLABLE,
          pending,
          seen,
          lenient,
          parentPkg
        );
        if (subPlan == null) return null;
        // The catch around the conversion names the source property.
        final var primitiveDefault =
          tf.type().getKind().isPrimitive() && (!chainLane() || writesPrimitive(target, tf.name()))
            ? nullIntoPrimitive(target, tf.name(), tf.type(), null)
            : null;
        plans.put(sf.name(), primitiveDefault == null ? subPlan : subPlan.withForwardDefault(primitiveDefault));
        continue;
      }
      if (tgtShape != null && tgtShape.kind() == FieldPlan.Kind.OPTIONAL && srcShape == null) {
        final var subPlan = planElementSubBridge(
          source,
          target,
          sf.name(),
          sf.type(),
          tgtShape.elementType(),
          FieldPlan.Kind.NULLABLE_TO_OPTIONAL,
          pending,
          seen,
          lenient,
          parentPkg
        );
        if (subPlan == null) return null;
        plans.put(sf.name(), subPlan);
        continue;
      }
      // (4) Both sides are scalar reflectable declared types, or two sealed interfaces whose
      //     bridge dispatches on the case → sub-bridge. A pair given type arguments the shared
      //     rules refuse is refused in the rules' words, since its sub-bridge names both raw.
      final var argumentsRefusal = parameterizedRefusal(sf.type(), tf.type(), sf.name());
      if (argumentsRefusal != null) {
        error(source, "@Bridge " + source.getSimpleName() + " -> " + target.getSimpleName() + ": " + argumentsRefusal);
        return null;
      }
      if (
        sf.type() instanceof DeclaredType st &&
        tf.type() instanceof DeclaredType tt &&
        ((isReflectableDeclared(st) && isReflectableDeclared(tt)) || dispatchesCases(st, tt, sf.name()))
      ) {
        final var subSourceEl = (TypeElement) st.asElement();
        final var subTargetEl = (TypeElement) tt.asElement();
        final var subLane = laneBelow(sf.name());
        final var subPair = new TypePair(
          subSourceEl.getQualifiedName().toString(),
          subTargetEl.getQualifiedName().toString(),
          subLane
        );
        final var sealedSub = dispatchesCases(st, tt, sf.name());
        if (sealedSub) sealedSubPairParents.putIfAbsent(subPair, source);
        final var abstractSub = sealedSub
          ? null
          : chainLane()
            ? firstAbstractSide(subTargetEl, subTargetEl)
            : firstAbstractSide(subSourceEl, subTargetEl);
        if (abstractSub != null) {
          error(
            source,
            "@Bridge field \"" +
              sf.name() +
              "\" needs a sub-bridge for " +
              abstractSub.getSimpleName() +
              ", which is abstract and has no constructor to rebuild through. Name a concrete" +
              " type for that field, or convert it through a via(...) row."
          );
          return null;
        }
        if (!lenient) recordStrictReference(subPair, source, target, sf.type(), tf.type(), sf.name());
        // Sub-pairs whose source or target carries a Lombok-synthesizing annotation must wait for
        // processingOver() — same rationale as the top-level deferral. shouldDeferSubPair returns
        // false while inDeferredDrain is true, so the deferred drain itself doesn't re-defer.
        if (seen.add(subPair)) {
          if (shouldDeferSubPair(subSourceEl, subTargetEl)) deferredPairs.add(subPair);
          else pending.add(subPair);
        }
        // Leniency propagates: a lenient parent's nested sub-pair is itself lenient, so its
        // bijection check is skipped and unmatched nested-target fields take JLS defaults.
        if (lenient) lenientPairs.add(subPair);
        if (planningEdits) {
          editPairs.add(subPair);
          if (!noteElementsThrough(source, target, sf.name(), subPair)) return null;
        }
        final var subBridgeName = subBridgeReference(subSourceEl, subTargetEl, parentPkg, subLane, null);
        threadPathTo(source, target, subSourceEl, subTargetEl, subBridgeName);
        plans.put(sf.name(), FieldPlan.recurse(subBridgeName));
        continue;
      }
      errorOnProperty(
        source,
        sf.name(),
        "@Bridge " +
          source.getSimpleName() +
          " -> " +
          target.getSimpleName() +
          ": field '" +
          sf.name() +
          "' has incompatible types (" +
          sf.type() +
          " vs " +
          tf.type() +
          ") and no auto-bridge could be derived. Both sides must be records/classes" +
          " telescope can introspect (or the same type), or matching containers thereof."
      );
      return null;
    }
    return plans;
  }

  /**
   * The element plan for a {@code via} row lifted over a container: a nested element class whose
   * {@code forward} and {@code backward} call the lifted methods on each element that is not null,
   * as a lifted element mapper does on the reflective path.
   */
  private FieldPlan viaElement(
    final ContainerShape srcShape,
    final ContainerShape tgtShape,
    final ViaLift lift,
    final String mapper
  ) {
    final var name = "__Nested" + nestedElements.size();
    nestedElements.put(
      name,
      new NestedElement(srcShape.elementType(), tgtShape.elementType(), FieldPlan.viaBridge(mapper))
    );
    viaElementMethods.put(name, lift);
    return FieldPlan.ofKind(srcShape.kind(), name);
  }

  /**
   * Plan a sub-bridge for a container's element pair or a cross-paradigm Optional↔nullable pair.
   * Same-typed elements (when isSameType holds) still need a {@link FieldPlan} with the container
   * kind, so the lift-code path generates the right traversal — but the sub-bridge reference is
   * unused. Reflectable element pairs queue the sub-pair for emission.
   */
  private FieldPlan planElementSubBridge(
    final TypeElement parentSource,
    final TypeElement parentTarget,
    final String fieldName,
    final TypeMirror srcElement,
    final TypeMirror tgtElement,
    final FieldPlan.Kind kind,
    final Deque<TypePair> pending,
    final Set<TypePair> seen,
    final boolean lenient,
    final String parentPkg
  ) {
    // An element a chain's word converts through a mapper the chain names is converted through
    // it, whatever its two classes.
    if (isSameType(srcElement, tgtElement) && !namedBelow(fieldName)) {
      // Container kind matters (lift), but no sub-bridge — the element passes through. Use a
      // sentinel "IDENTITY" sub-bridge name; the emit code recognises it and skips the sub-call.
      if (passesThrough(srcElement, fieldName)) return FieldPlan.ofKind(kind, IDENTITY_ELEMENT_SENTINEL);
      // An element that is itself a container the shared rules copy gets a nested element class
      // whose forward and backward make the runtime's copy of it.
      final var name = "__Nested" + nestedElements.size();
      nestedElements.put(name, new NestedElement(srcElement, tgtElement, FieldPlan.copy(rawName(srcElement))));
      return FieldPlan.ofKind(kind, name);
    }
    if (rules.bothEnums(srcElement, tgtElement)) {
      final var name = planEnum(parentSource, parentTarget, fieldName, srcElement, tgtElement, lenient);
      return name == null ? null : FieldPlan.ofKind(kind, name);
    }
    final var builtIn = rules.builtIn(srcElement, tgtElement, fieldComponent + "[*]", lenient);
    if (builtIn != null) {
      final var name = planBuiltIn(parentSource, parentTarget, srcElement, tgtElement, fieldComponent + "[*]", builtIn);
      return name == null ? null : FieldPlan.ofKind(kind, name);
    }
    final var innerSrc = containerShapeOf(srcElement, tgtElement);
    final var innerTgt = containerShapeOf(tgtElement, srcElement);
    if (innerSrc != null && innerTgt != null && reshapes(innerSrc.kind(), innerTgt.kind())) {
      final var unnameable = firstUnnameableContainer(srcElement, tgtElement, parentPkg);
      if (unnameable != null) {
        error(parentSource, unnameableContainerMessage(parentSource, parentTarget, fieldName, unnameable, parentPkg));
        return null;
      }
      final var name = planReshape(
        parentSource,
        parentTarget,
        fieldName,
        srcElement,
        tgtElement,
        innerSrc,
        innerTgt,
        pending,
        seen,
        lenient,
        parentPkg
      );
      return name == null ? null : FieldPlan.ofKind(kind, name);
    }
    if (
      innerSrc != null &&
      innerTgt != null &&
      innerSrc.kind() == innerTgt.kind() &&
      innerSrc.kind() != FieldPlan.Kind.OPTIONAL
    ) {
      return planNestedElement(
        parentSource,
        parentTarget,
        fieldName,
        srcElement,
        tgtElement,
        innerSrc,
        innerTgt,
        kind,
        pending,
        seen,
        lenient,
        parentPkg
      );
    }
    // An Optional element against an Optional element gets a nested element class that maps its
    // value through the inner element's conversion, a null or empty Optional passing as it is, as
    // the runtime lifts an Optional at any depth.
    if (
      innerSrc != null &&
      innerTgt != null &&
      innerSrc.kind() == FieldPlan.Kind.OPTIONAL &&
      innerTgt.kind() == FieldPlan.Kind.OPTIONAL
    ) {
      final var inner = planElementSubBridge(
        parentSource,
        parentTarget,
        fieldName,
        innerSrc.elementType(),
        innerTgt.elementType(),
        FieldPlan.Kind.OPTIONAL,
        pending,
        seen,
        lenient,
        parentPkg
      );
      if (inner == null) return null;
      final var name = "__Nested" + nestedElements.size();
      nestedElements.put(name, new NestedElement(srcElement, tgtElement, inner));
      if (threadedRefs.contains(inner.subBridgeName())) threadedRefs.add(name);
      return FieldPlan.ofKind(kind, name);
    }
    // An element pair the shared spec copies element for element, such as a generic class used
    // raw against another, is a nested container with no view to lift through: it gets a nested
    // element class whose helpers copy, as the same pair does when it is a field.
    final var copy = copyKindOf(rules.decidePair(srcElement, tgtElement, fieldName), tgtElement);
    if (copy != null) {
      // Assignable by construction, as for a field; only a concrete class's constructor is open,
      // and whether the nested element class can write each container's name.
      final var unnameable = firstUnnameableContainer(srcElement, tgtElement, parentPkg);
      if (unnameable != null) {
        error(parentSource, unnameableContainerMessage(parentSource, parentTarget, fieldName, unnameable, parentPkg));
        return null;
      }
      final var badAlloc = firstNonAllocatableContainer(srcElement, tgtElement, copy, parentPkg);
      if (badAlloc != null) {
        error(parentSource, refusedContainerMessage(parentSource, parentTarget, fieldName, badAlloc));
        return null;
      }
      final var name = "__Nested" + nestedElements.size();
      nestedElements.put(
        name,
        new NestedElement(srcElement, tgtElement, FieldPlan.ofKind(copy, IDENTITY_ELEMENT_SENTINEL).asRawContainer())
      );
      return FieldPlan.ofKind(kind, name);
    }
    final var argumentsRefusal = parameterizedRefusal(srcElement, tgtElement, fieldName);
    if (argumentsRefusal != null) {
      error(
        parentSource,
        "@Bridge " + parentSource.getSimpleName() + " -> " + parentTarget.getSimpleName() + ": " + argumentsRefusal
      );
      return null;
    }
    if (
      srcElement instanceof DeclaredType sd &&
      tgtElement instanceof DeclaredType td &&
      ((isReflectableDeclared(sd) && isReflectableDeclared(td)) || dispatchesCases(sd, td, fieldName))
    ) {
      final var subSourceEl = (TypeElement) sd.asElement();
      final var subTargetEl = (TypeElement) td.asElement();
      final var subLane = laneBelow(fieldName);
      // A chain's collection whose elements point back at the owner, paired by name: the element
      // pair it reaches leaves the back-reference to the owner, and is planned apart from the same
      // pair reached any other way.
      // The chain's own pair, reached again through its collection, converts as the chain does,
      // its words included, and the owner points it back once it is built.
      final var back =
        chainLane() &&
        Objects.equals(subLane, lane) &&
        !dispatchesCases(sd, td, fieldName) &&
        !declares(
          new TypePair(subSourceEl.getQualifiedName().toString(), subTargetEl.getQualifiedName().toString(), subLane)
        )
          ? mirrorLinks().backReference(parentTarget, fieldName)
          : null;
      final var subPair = new TypePair(
        subSourceEl.getQualifiedName().toString(),
        subTargetEl.getQualifiedName().toString(),
        subLane,
        back
      );
      if (dispatchesCases(sd, td, fieldName)) sealedSubPairParents.putIfAbsent(subPair, parentSource);
      if (!lenient) recordStrictReference(
        subPair.plain(),
        parentSource,
        parentTarget,
        srcElement,
        tgtElement,
        fieldName
      );
      // Container-element sub-pair: same Lombok deferral as the field sub-bridge path above.
      if (seen.add(subPair)) {
        if (shouldDeferSubPair(subSourceEl, subTargetEl)) deferredPairs.add(subPair);
        else pending.add(subPair);
      }
      // Leniency propagates into the element pair too, matching the scalar sub-pair path.
      if (lenient) lenientPairs.add(subPair.plain());
      if (planningEdits) {
        editPairs.add(subPair.plain());
        if (!noteElementsThrough(parentSource, parentTarget, fieldName, subPair.plain())) return null;
      }
      final var subBridgeName = subBridgeReference(subSourceEl, subTargetEl, parentPkg, subLane, back);
      threadPathTo(parentSource, parentTarget, subSourceEl, subTargetEl, subBridgeName);
      if (kind == FieldPlan.Kind.LIST || kind == FieldPlan.Kind.SET) elementBridges.add(subBridgeName);
      return FieldPlan.ofKind(kind, subBridgeName);
    }
    error(
      parentSource,
      "@Bridge " +
        parentSource.getSimpleName() +
        " -> " +
        parentTarget.getSimpleName() +
        ": container field '" +
        fieldName +
        "' element types are incompatible (" +
        srcElement +
        " vs " +
        tgtElement +
        "). Element types must match exactly or both be records/classes telescope can" +
        " introspect."
    );
    return null;
  }

  /** A strict bridge's reference to an auto-derived sub-pair, by field. */
  private record StrictReference(
    TypeElement source,
    TypeElement target,
    TypeMirror srcType,
    TypeMirror tgtType,
    String fieldName
  ) {}

  /** The strict references to each sub-pair, collected across rounds. */
  private final Map<TypePair, List<StrictReference>> strictReferences = new HashMap<>();

  private void recordStrictReference(
    final TypePair subPair,
    final TypeElement source,
    final TypeElement target,
    final TypeMirror srcType,
    final TypeMirror tgtType,
    final String fieldName
  ) {
    strictReferences
      .computeIfAbsent(subPair, __ -> new ArrayList<>())
      .add(new StrictReference(source, target, srcType, tgtType, fieldName));
  }

  /**
   * Refuse each strict bridge that reaches, through an auto-derived sub-pair, an enum pair the
   * sub-bridge converts forward only. A sub-bridge is emitted once per pair, lenient when any
   * parent reaching it is, so a strict parent of a sub-pair a lenient parent also reaches cannot
   * leave the enum pairs below to the sub-bridge. Asked once every parent is known, so the answer
   * does not depend on which parent was processed first. A sub-pair with a {@code @Bridge} of its
   * own is never lenient by reach, and its own declaration decides what lies below it.
   */
  private void refuseStrictReferencesToLenientPairs() {
    for (final var entry : strictReferences.entrySet()) {
      if (!lenientPairs.contains(entry.getKey()) || configsByPair.containsKey(entry.getKey())) continue;
      for (final var reference : entry.getValue()) {
        final var refusal = bothWaysRefusal(
          reference.srcType(),
          reference.tgtType(),
          reference.fieldName(),
          new HashSet<>()
        );
        if (refusal == null) continue;
        error(
          reference.source(),
          "@Bridge " + reference.source().getSimpleName() + " -> " + reference.target().getSimpleName() + ": " + refusal
        );
      }
    }
  }

  /**
   * The refusal a mapper converting both ways makes at or below a pair where one converting forward
   * only does not, or null. The walk follows properties by name, as the runtime mapper recurses,
   * and stops at a record or bean pair with a {@code @Bridge} of its own, whose renames, transforms
   * and drops decide its fields. {@code seen} holds the pairs already walked, so a type that
   * reaches itself is walked once.
   */
  private String bothWaysRefusal(
    final TypeMirror srcType,
    final TypeMirror tgtType,
    final String name,
    final Set<String> seen
  ) {
    final var decision = rules.decidePair(srcType, tgtType, name, false);
    if (decision instanceof PairDecision.Incompatible<TypeMirror> refused) {
      return rules.decidePair(srcType, tgtType, name, true) instanceof PairDecision.Incompatible
        ? null
        : refused.message();
    }
    return switch (decision) {
      case PairDecision.RecursePair<TypeMirror> __ -> {
        final var pair = lanePair(qualifiedName(srcType), qualifiedName(tgtType));
        if (configsByPair.containsKey(pair) || !seen.add(srcType + " -> " + tgtType)) yield null;
        final var targetFields = fieldsOf((TypeElement) ((DeclaredType) tgtType).asElement());
        for (final var sf : fieldsOf((TypeElement) ((DeclaredType) srcType).asElement())) {
          for (final var tf : targetFields) {
            if (!tf.name().equals(sf.name())) continue;
            final var below = bothWaysRefusal(sf.type(), tf.type(), sf.name(), seen);
            if (below != null) yield below;
          }
        }
        yield null;
      }
      case PairDecision.OptionalToNullable<TypeMirror> d -> bothWaysRefusal(
        d.elementSrc(),
        d.elementTgt(),
        name + "[*]",
        seen
      );
      case PairDecision.NullableToOptional<TypeMirror> d -> bothWaysRefusal(
        d.elementSrc(),
        d.elementTgt(),
        name + "[*]",
        seen
      );
      case PairDecision.LiftContainer<TypeMirror> d -> bothWaysRefusal(
        d.src().elementType(),
        d.tgt().elementType(),
        name + "[*]",
        seen
      );
      default -> null;
    };
  }

  /**
   * Plan an enum pair as a nested class converting constant to constant by name, and return the
   * class's name, or null after refusing a pair the shared spec does not convert. A lenient bridge
   * converts forward only as far as the spec is concerned, since its backward is documented as
   * lossy: a target constant with no source counterpart converts back to null.
   */
  private String planEnum(
    final TypeElement source,
    final TypeElement target,
    final String fieldName,
    final TypeMirror srcType,
    final TypeMirror tgtType,
    final boolean lenient
  ) {
    final var decision = rules.decidePair(srcType, tgtType, fieldName, lenient);
    if (!(decision instanceof PairDecision.EnumByName)) {
      final var reason =
        decision instanceof PairDecision.Incompatible<TypeMirror> refused
          ? refused.message()
          : "the shared pairing rules decided " + decision + " for an enum pair";
      error(source, "@Bridge " + source.getSimpleName() + " -> " + target.getSimpleName() + ": " + reason);
      return null;
    }
    final var name = "__Nested" + nestedElements.size();
    nestedElements.put(name, new NestedElement(srcType, tgtType, FieldPlan.ofKind(FieldPlan.Kind.ENUM, name)));
    return name;
  }

  /**
   * Whether a container of kind {@code from} converts into one of kind {@code to}: a list and a
   * set.
   */
  private static boolean reshapes(final FieldPlan.Kind from, final FieldPlan.Kind to) {
    return (
      (from == FieldPlan.Kind.LIST && to == FieldPlan.Kind.SET) ||
      (from == FieldPlan.Kind.SET && to == FieldPlan.Kind.LIST)
    );
  }

  /** What {@link #planReference} answers after refusing the pair. */
  private static final String REFUSED_REFERENCE = "";

  /**
   * Plans property {@code tf} of {@code target}, written from {@code sf} of {@code source}, as a
   * reference to another entity where the persistence mapping makes it one: a nested class whose
   * {@code forward} makes the reference through the service it names, recorded as a service the
   * bridge takes. Returns the class's name, null where the property is no reference or its source
   * is a value of the entity's own class, and {@link #REFUSED_REFERENCE} after refusing it in the
   * shared rule's words.
   */
  private String planReference(final TypeElement source, final TypeElement target, final Field sf, final Field tf) {
    final var decided = mirrorLinks().referenceFrom(
      target,
      tf.name(),
      source,
      sf.name(),
      sf.type(),
      planningPinned,
      planningOwnChain
    );
    if (decided == null) return null;
    if (decided.shape() instanceof ReferenceShapes.Refused refused) {
      error(source, "@Bridge " + source.getSimpleName() + " -> " + target.getSimpleName() + ": " + refused.message());
      return REFUSED_REFERENCE;
    }
    final var reference = decided.reference();
    final var names = decided.names();
    final var shape = decided.shape();
    final var sourceType = sf.type();
    final var resolver = FieldRows.serviceVariable(reference.resolver(), processingEnv.getElementUtils());
    final var row = ReferenceShapes.row(names, reference.identifier());
    String carriedRead = null;
    String refusal = null;
    if (shape instanceof ReferenceShapes.Carried(final var identifier)) {
      final var carrier = decided.carrier();
      carriedRead = readExpr(carrier, "in", fieldByName(fieldsOf(carrier), identifier));
      refusal = PairingMessages.referenceSentWithoutIdentifier(names, carrier.getSimpleName().toString(), identifier);
    }
    final var name = "__Nested" + nestedElements.size();
    nestedElements.put(
      name,
      new NestedElement(sourceType, reference.entity().asType(), FieldPlan.ofKind(FieldPlan.Kind.CONVERT, name))
    );
    referenceElements.put(
      name,
      new ReferenceElement(reference.entity().getQualifiedName().toString(), resolver, carriedRead, refusal, row)
    );
    if (planningBridge != null) referenceUses
      .computeIfAbsent(planningBridge, bridge -> new ArrayList<>())
      .add(
        new FieldRows.ServiceUse(
          reference.resolver(),
          row,
          ReferenceShapes.explain(
            names,
            reference.identifier(),
            decided.carrier() == null || !(shape instanceof ReferenceShapes.Carried)
              ? null
              : decided.carrier().getSimpleName().toString()
          ),
          reference.entity()
        )
      );
    return name;
  }

  /**
   * Plan a pair of scalars the shared spec builds a conversion in for as a nested class whose
   * {@code forward} and {@code backward} convert one value, and return the class's name, or null
   * after refusing a pair the spec refuses. {@code component} is the name a value failure gives.
   */
  private String planBuiltIn(
    final TypeElement source,
    final TypeElement target,
    final TypeMirror srcType,
    final TypeMirror tgtType,
    final String component,
    final PairDecision<TypeMirror> decision
  ) {
    if (decision instanceof PairDecision.Incompatible<TypeMirror> refused) {
      error(source, "@Bridge " + source.getSimpleName() + " -> " + target.getSimpleName() + ": " + refused.message());
      return null;
    }
    final var name = "__Nested" + nestedElements.size();
    nestedElements.put(name, new NestedElement(srcType, tgtType, FieldPlan.ofKind(FieldPlan.Kind.CONVERT, name)));
    builtInComponents.put(name, component);
    if (
      chainLane() &&
      tgtType.getKind().isPrimitive() &&
      !srcType.getKind().isPrimitive() &&
      writesPrimitive(target, fieldTarget)
    ) builtInNeeded.put(name, nullIntoPrimitive(target, fieldTarget, tgtType, fieldSource));
    // A primitive property a chain writes through a wrapper's setter, constructor parameter or
    // builder member is handed the null, as the runtime path hands it.
    if (
      chainLane() &&
      tgtType.getKind().isPrimitive() &&
      !srcType.getKind().isPrimitive() &&
      !writesPrimitive(target, fieldTarget)
    ) builtInBoxed.add(name);
    return name;
  }

  /**
   * The component the property being planned is named by in a refusal of its value, or of an
   * element's: its own name, or the names of both sides where the target's differs, as the runtime
   * names it. Set for each source property before its plan is made.
   */
  private String fieldComponent;

  /** The name each nested class of a built-in conversion gives a value it cannot convert. */
  private final Map<String, String> builtInComponents = new HashMap<>();

  /**
   * What the forward direction of each nested class of a built-in conversion in a chain's lane
   * gives for a null into a primitive: the refusal, by the class's name.
   */
  private final Map<String, String> builtInNeeded = new HashMap<>();

  /**
   * The nested classes of a built-in conversion in a chain's lane whose forward direction gives the
   * primitive's wrapper, and null for a null, for a property written through the wrapper.
   */
  private final Set<String> builtInBoxed = new HashSet<>();

  /** The source and target property being planned, set beside {@link #fieldComponent}. */
  private String fieldSource;

  private String fieldTarget;

  /**
   * Plan a list against a set, either way round, as a nested class whose {@code forward} rebuilds
   * the source as the target's kind and {@code backward} the reverse, each element converted as the
   * element pair is planned. Returns the class's name, or null after refusing the pair.
   */
  private String planReshape(
    final TypeElement source,
    final TypeElement target,
    final String fieldName,
    final TypeMirror srcContainer,
    final TypeMirror tgtContainer,
    final ContainerShape srcShape,
    final ContainerShape tgtShape,
    final Deque<TypePair> pending,
    final Set<TypePair> seen,
    final boolean lenient,
    final String parentPkg
  ) {
    final var decision = rules.decidePair(srcContainer, tgtContainer, fieldName, lenient);
    if (decision instanceof PairDecision.Incompatible<TypeMirror> refused) {
      error(source, "@Bridge " + source.getSimpleName() + " -> " + target.getSimpleName() + ": " + refused.message());
      return null;
    }
    final var element = planElementSubBridge(
      source,
      target,
      fieldName,
      srcShape.elementType(),
      tgtShape.elementType(),
      tgtShape.kind(),
      pending,
      seen,
      lenient,
      parentPkg
    );
    if (element == null) return null;
    for (final var side : List.of(Map.entry(srcContainer, srcShape.kind()), Map.entry(tgtContainer, tgtShape.kind()))) {
      final var unassignable = firstUnassignableContainer(side.getKey(), side.getKey(), side.getValue(), parentPkg);
      if (unassignable != null) {
        error(source, refusedContainerMessage(source, target, fieldName, unassignable));
        return null;
      }
      final var badAlloc = firstNonAllocatableContainer(side.getKey(), side.getKey(), side.getValue(), parentPkg);
      if (badAlloc != null) {
        error(source, refusedContainerMessage(source, target, fieldName, badAlloc));
        return null;
      }
    }
    final var name = "__Nested" + nestedElements.size();
    nestedElements.put(
      name,
      new NestedElement(srcContainer, tgtContainer, FieldPlan.ofKind(FieldPlan.Kind.RESHAPE, element.subBridgeName()))
    );
    // A nested class whose elements take the active path takes it too, to pass it on.
    if (threadedRefs.contains(element.subBridgeName())) threadedRefs.add(name);
    return name;
  }

  /**
   * An element that is itself a container, converted by a generated nested class whose {@code
   * forward} and {@code backward} each rebuild one inner container. The outer helper calls it the
   * way it calls a sub-bridge, so containers nest to any depth without a helper of their own kind.
   */
  private record NestedElement(TypeMirror src, TypeMirror tgt, FieldPlan plan, boolean copied) {
    NestedElement(final TypeMirror src, final TypeMirror tgt, final FieldPlan plan) {
      this(src, tgt, plan, false);
    }
  }

  /** The nested element classes the pair being planned needs, by class name. */
  private final Map<String, NestedElement> nestedElements = new LinkedHashMap<>();

  /**
   * A nested class writing a reference to an entity from the identifier its source sends: the
   * entity's qualified name, the variable the service it is made through is passed by, the read of
   * the identifier from a value carrying it ({@code in} naming the value), null where the source is
   * the identifier, and the refusal of a value carrying none.
   */
  private record ReferenceElement(String entity, String resolver, String carriedRead, String refusal, String row) {}

  /** The nested classes of the pair being planned that write a reference, by name. */
  private final Map<String, ReferenceElement> referenceElements = new HashMap<>();

  /**
   * The services each bridge's references to other entities are made through, by the bridge's
   * qualified name, which its rows' services precede.
   */
  private final Map<String, List<FieldRows.ServiceUse>> referenceUses = new HashMap<>();

  // The target properties a chain's words fill, while the forward rebuild of its pair is written:
  // they are converted after the properties of one name, each group in declared order.
  private Set<String> wordFilled;

  // The target's properties in the order it declares them, while a chain's forward rebuild is
  // written.
  private List<String> declaredNames = List.of();

  // The bridge whose fields are being planned, and whether an edit mapper writes its pair, where
  // a property the persistence mapping makes a reference is written as one.
  private String planningBridge;
  private boolean planningEdit;
  // Whether a property the persistence mapping makes a reference is written as one: in an edit
  // mapper's pairs and in a chain's.
  private boolean planningReferences;
  // Whether a value a nested conversion of the pair being planned refuses is named by its property
  // and position, and for each chain's lane whether its own pair decided so.
  private boolean planningLocates;
  // Whether the references of the conversion being planned may be open, so each position is entered
  // on the way in, for a reference refused once the conversion ends.
  private boolean planningReferencesOpen;
  private final Map<String, Boolean> laneLocates = new HashMap<>();
  // Whether the pair being planned is in a chain's lane, where a back-reference the owner's
  // collection does not fill is an ordinary reference.
  private boolean planningOwnChain;
  // The target property a backReference row names as the back-reference of the pair being planned.
  private String planningPinned;

  /** The methods each nested element class of a lifted {@code via} row calls, by its name. */
  private final Map<String, ViaLift> viaElementMethods = new HashMap<>();

  private FieldPlan planNestedElement(
    final TypeElement parentSource,
    final TypeElement parentTarget,
    final String fieldName,
    final TypeMirror srcElement,
    final TypeMirror tgtElement,
    final ContainerShape innerSrc,
    final ContainerShape innerTgt,
    final FieldPlan.Kind kind,
    final Deque<TypePair> pending,
    final Set<TypePair> seen,
    final boolean lenient,
    final String parentPkg
  ) {
    if (innerSrc.kind() == FieldPlan.Kind.MAP_VALUES && !isSameType(innerSrc.keyType(), innerTgt.keyType())) {
      error(
        parentSource,
        "@Bridge " +
          parentSource.getSimpleName() +
          " -> " +
          parentTarget.getSimpleName() +
          ": container field '" +
          fieldName +
          "' has nested Map key types that differ — " +
          innerSrc.keyType() +
          " vs " +
          innerTgt.keyType() +
          ". Map key types must match exactly; codegen preserves source keys."
      );
      return null;
    }
    final var inner = planElementSubBridge(
      parentSource,
      parentTarget,
      fieldName,
      innerSrc.elementType(),
      innerTgt.elementType(),
      innerSrc.kind(),
      pending,
      seen,
      lenient,
      parentPkg
    );
    if (inner == null) return null;
    final var unassignable = firstUnassignableContainer(srcElement, tgtElement, inner.kind(), parentPkg);
    if (unassignable != null) {
      error(parentSource, refusedContainerMessage(parentSource, parentTarget, fieldName, unassignable));
      return null;
    }
    final var unnameable = firstUnnameableContainer(srcElement, tgtElement, parentPkg);
    if (unnameable != null) {
      error(parentSource, unnameableContainerMessage(parentSource, parentTarget, fieldName, unnameable, parentPkg));
      return null;
    }
    // An inner container whose elements pass through is copied by constructor where each side can
    // be built from the other, as a field is and as the reflective path does at any depth. Every
    // other inner container is filled through a helper, which has to be able to allocate it.
    final var copied =
      IDENTITY_ELEMENT_SENTINEL.equals(inner.subBridgeName()) &&
      copyConstructs(tgtElement, inner.kind(), srcElement, parentPkg) &&
      copyConstructs(srcElement, inner.kind(), tgtElement, parentPkg);
    final var badAlloc = copied ? null : firstNonAllocatableContainer(srcElement, tgtElement, inner.kind(), parentPkg);
    if (badAlloc != null) {
      error(parentSource, refusedContainerMessage(parentSource, parentTarget, fieldName, badAlloc));
      return null;
    }
    final var name = "__Nested" + nestedElements.size();
    nestedElements.put(
      name,
      new NestedElement(
        srcElement,
        tgtElement,
        inner.withContainerImpls(concreteImplFqn(tgtElement, inner.kind()), concreteImplFqn(srcElement, inner.kind())),
        copied
      )
    );
    // A nested element class whose elements take the active path takes it too, to pass it on.
    if (threadedRefs.contains(inner.subBridgeName())) threadedRefs.add(name);
    return FieldPlan.ofKind(kind, name);
  }

  /**
   * One direction of a nested element class that converts each element through {@code method}, a
   * {@code via} row's {@code forward} or {@code backward}: a null element stays null, since the
   * mapper is user code with no promise to take one, and any other is handed over cast to the
   * method's parameter where the element is held as a wider type.
   */
  private void emitViaElementDirection(
    final PrintWriter out,
    final ExecutableElement method,
    final TypeMirror from,
    final TypeMirror to,
    final String mapper
  ) {
    final var types = processingEnv.getTypeUtils();
    final var parameter = parameterOf(method);
    final var handed = types.isSameType(parameter, types.erasure(from)) ? "in" : "(" + parameter + ") in";
    final var direction = method.getSimpleName().toString();
    out.println(
      "    static " +
        heldElement(to) +
        " " +
        direction +
        "(final " +
        heldElement(from) +
        " in) { return in == null ? null : " +
        mapper +
        "." +
        direction +
        "(" +
        handed +
        "); }"
    );
  }

  /**
   * The type an element {@code element} types is held as: a wildcard's upper bound, which is {@code
   * Object} for one bounded from below or not at all, and any other type itself.
   */
  private TypeMirror heldElement(final TypeMirror element) {
    if (!(element instanceof WildcardType wildcard)) return element;
    return wildcard.getExtendsBound() == null ? mirrorProps().objectType() : wildcard.getExtendsBound();
  }

  /** The erasure of the type {@code method}'s one parameter takes. */
  private TypeMirror parameterOf(final ExecutableElement method) {
    return processingEnv.getTypeUtils().erasure(method.getParameters().getFirst().asType());
  }

  /**
   * Writes a nested class's {@code forward}, which makes the reference {@code reference} describes
   * through the registered container policy from what the source sends, and its {@code backward},
   * which a reference does not have.
   */
  private static void emitReference(
    final PrintWriter out,
    final TypeMirror src,
    final TypeMirror tgt,
    final ReferenceElement reference
  ) {
    final var copy = "io.github.eschizoid.telescope.conversion.ContainerCopy";
    out.println("    static " + tgt + " forward(final " + src + " in) {");
    if (reference.carriedRead() == null) {
      out.println(
        "      return (" +
          tgt +
          ") " +
          copy +
          ".resolve(" +
          reference.resolver() +
          ", " +
          reference.entity() +
          ".class, in);"
      );
    } else {
      out.println(
        "      return (" +
          tgt +
          ") " +
          copy +
          ".resolveCarried(" +
          reference.resolver() +
          ", " +
          reference.entity() +
          ".class, in, in == null ? null : " +
          reference.carriedRead() +
          ", " +
          ServiceThreading.quoted(reference.refusal()) +
          ");"
      );
    }
    out.println("    }");
    out.println("    static " + src + " backward(final " + tgt + " in) {");
    out.println(
      "      throw new UnsupportedOperationException(" +
        ServiceThreading.quoted(reference.row() + ", converts forward only") +
        ");"
    );
    out.println("    }");
  }

  /**
   * Writes each nested element class: its {@code forward} rebuilds one inner source container as
   * the target's, and {@code backward} the reverse, through the same helpers a field uses.
   */
  private void emitNestedElements(
    final PrintWriter out,
    final Map<String, NestedElement> nested,
    final String bridgePkg
  ) {
    for (final var entry : nested.entrySet()) {
      final var element = entry.getValue();
      final var plan = element.plan();
      out.println();
      out.println("  private static final class " + entry.getKey() + " {");
      final var reference = referenceElements.get(entry.getKey());
      if (reference != null) {
        emitReference(out, element.src(), element.tgt(), reference);
      } else if (plan.kind() == FieldPlan.Kind.ENUM) {
        emitEnumDirection(out, "forward", element.src(), element.tgt());
        emitEnumDirection(out, "backward", element.tgt(), element.src());
      } else if (plan.kind() == FieldPlan.Kind.CONVERT) {
        final var component = builtInComponents.get(entry.getKey());
        final var needed = builtInNeeded.get(entry.getKey());
        final var boxedNull = builtInBoxed.contains(entry.getKey());
        emitConvertDirection(out, "forward", element.src(), element.tgt(), component, false, needed, boxedNull);
        emitConvertDirection(out, "backward", element.tgt(), element.src(), component, true, null, false);
      } else if (plan.kind() == FieldPlan.Kind.RESHAPE) {
        emitReshapeDirection(out, "forward", element.src(), element.tgt(), plan.subBridgeName(), bridgePkg);
        emitReshapeDirection(out, "backward", element.tgt(), element.src(), plan.subBridgeName(), bridgePkg);
      } else if (plan.kind() == FieldPlan.Kind.COPY) {
        for (final var direction : List.of("forward", "backward")) {
          out.println(
            "    static " +
              element.src() +
              " " +
              direction +
              "(final " +
              element.src() +
              " in) { return " +
              containerCopy("in", plan) +
              "; }"
          );
        }
      } else if (plan.userSuppliedBridge()) {
        final var lift = viaElementMethods.get(entry.getKey());
        emitViaElementDirection(out, lift.forward(), element.src(), element.tgt(), plan.subBridgeName());
        if (lift.backward() != null) {
          emitViaElementDirection(out, lift.backward(), element.tgt(), element.src(), plan.subBridgeName());
        }
      } else if (IDENTITY_ELEMENT_SENTINEL.equals(plan.subBridgeName())) {
        emitNestedDirection(
          out,
          "forward",
          element.src(),
          element.tgt(),
          plan,
          plan.fwdContainerImpl(),
          element.copied(),
          bridgePkg
        );
        emitNestedDirection(
          out,
          "backward",
          element.tgt(),
          element.src(),
          plan,
          plan.bwdContainerImpl(),
          element.copied(),
          bridgePkg
        );
      } else {
        switch (plan.kind()) {
          case LIST -> {
            emitListHelper(out, "forward", element.src(), element.tgt(), plan.subBridgeName(), "forward", bridgePkg);
            emitListHelper(out, "backward", element.tgt(), element.src(), plan.subBridgeName(), "backward", bridgePkg);
          }
          case SET -> {
            emitSetHelper(out, "forward", element.src(), element.tgt(), plan.subBridgeName(), "forward", bridgePkg);
            emitSetHelper(out, "backward", element.tgt(), element.src(), plan.subBridgeName(), "backward", bridgePkg);
          }
          case MAP_VALUES -> {
            emitMapHelper(out, "forward", element.src(), element.tgt(), plan.subBridgeName(), "forward", bridgePkg);
            emitMapHelper(out, "backward", element.tgt(), element.src(), plan.subBridgeName(), "backward", bridgePkg);
          }
          case OPTIONAL -> {
            emitOptionalHelper(out, "forward", element.src(), element.tgt(), plan.subBridgeName());
            emitOptionalHelper(out, "backward", element.tgt(), element.src(), plan.subBridgeName());
          }
          default -> throw new IllegalStateException("a nested element of kind " + plan.kind());
        }
      }
      out.println("  }");
    }
  }

  /**
   * One direction of an Optional element against an Optional element: the value of {@code from}
   * mapped through {@code element}'s {@code direction}, an empty Optional staying empty and a null
   * staying null, as the runtime's Optional lift converts it.
   */
  private void emitOptionalHelper(
    final PrintWriter out,
    final String direction,
    final TypeMirror from,
    final TypeMirror to,
    final String element
  ) {
    // A chain's class converts forward only, so it has nothing to convert back.
    if (chainLane() && "backward".equals(direction)) return;
    out.println();
    out.println(helperSignature(direction, from, to, pathParameter(element)));
    out.println("    return src == null ? null : src.map(" + subFunction(element, direction) + ");");
    out.println("  }");
  }

  /**
   * One direction of an enum pair: a switch sending each constant of {@code from} to the constant
   * of {@code to} with its name, and null to null. A constant with no counterpart, which only the
   * backward direction of a lenient bridge can meet, converts to null. Every other switch ends in a
   * default that throws, which only a constant added to {@code from} after this bridge was
   * generated reaches. Both enums are named by their qualified names, since a type-use annotation
   * on the declared type is part of how that type prints and cannot qualify a constant.
   */
  private void emitEnumDirection(
    final PrintWriter out,
    final String direction,
    final TypeMirror from,
    final TypeMirror to
  ) {
    // A chain's class converts forward only, so it has nothing to convert back.
    if (chainLane() && "backward".equals(direction)) return;
    final var fromName = qualifiedName(from);
    final var toName = qualifiedName(to);
    final var unmatched = new HashSet<>(rules.enumCorrespondence(from, to).missingOnTarget());
    out.println("    static " + toName + " " + direction + "(final " + fromName + " in) {");
    out.println("      if (in == null) return null;");
    out.println("      return switch (in) {");
    for (final var constant : rules.enumConstants(from)) {
      if (!unmatched.contains(constant)) out.println(
        "        case " + constant + " -> " + toName + "." + constant + ";"
      );
    }
    if (unmatched.isEmpty()) {
      out.println(
        "        default -> throw new IllegalArgumentException(\"" +
          fromName +
          " constant \" + in.name() + \" has no counterpart in " +
          toName +
          "; re-run the annotation processor\");"
      );
    } else {
      out.println("        default -> null;");
    }
    out.println("      };");
    out.println("    }");
  }

  /**
   * One direction of a built-in conversion from a value of {@code from} to one of {@code to}: a
   * null converts to null, or to the default of a primitive it is written into; a {@code String} is
   * parsed by the JDK call the runtime makes, and a value it does not name fails with the property
   * and the value in the shared spec's words; a value is written as text by {@code String.valueOf},
   * an enum constant by its name; and a number is widened as Java widens it. The backward direction
   * of a widening, which only a forward-only bridge has, refuses, as the runtime's does. {@code
   * backward} is true for that direction, whose {@code from} is the pair's target. {@code needed},
   * where not null, is what a null gives in place of the primitive's default: a chain's refusal.
   * Where {@code boxedNull}, the direction gives the wrapper of {@code to}, and null for a null.
   */
  private void emitConvertDirection(
    final PrintWriter out,
    final String direction,
    final TypeMirror from,
    final TypeMirror to,
    final String component,
    final boolean backward,
    final String needed,
    final boolean boxedNull
  ) {
    // A chain's class converts forward only, so it has nothing to convert back.
    if (chainLane() && "backward".equals(direction)) return;
    final var in = rules.scalarOf(from);
    final var outScalar = rules.scalarOf(to);
    final var gives = boxedNull
      ? processingEnv.getTypeUtils().boxedClass((PrimitiveType) to).getQualifiedName().toString()
      : scalarTypeName(to);
    out.println("    static " + gives + " " + direction + "(final " + scalarTypeName(from) + " in) {");
    if (backward && in != Scalar.STRING && outScalar != Scalar.STRING) {
      final var props = mirrorProps();
      out.println(
        "      throw new java.lang.UnsupportedOperationException(" +
          literal(PairingMessages.wideningOneWay(component, props.typeName(to), props.typeName(from))) +
          ");"
      );
      out.println("    }");
      return;
    }
    if (!from.getKind().isPrimitive()) {
      out.println(
        "      if (in == null) return " +
          (needed != null ? needed : boxedNull ? "null" : primitiveDefaultLiteral(to.getKind()).orElse("null")) +
          ";"
      );
    }
    if (in == Scalar.STRING) {
      final var failure =
        literal(PairingMessages.notAValueHead(component)) +
        " + in + " +
        literal(
          PairingMessages.notAValueTail(
            PairingMessages.scalarPhrase(
              outScalar,
              to.getKind().isPrimitive(),
              outScalar == Scalar.ENUM ? rules.nameInMessage(to) : null
            )
          )
        );
      if (outScalar == Scalar.BOOLEAN) {
        out.println("      if (in.equalsIgnoreCase(\"true\")) return true;");
        out.println("      if (in.equalsIgnoreCase(\"false\")) return false;");
        out.println("      throw new java.lang.IllegalArgumentException(" + failure + ");");
      } else {
        out.println("      try {");
        out.println("        return " + parseExpression(outScalar, to) + ";");
        out.println("      } catch (final java.lang.IllegalArgumentException e) {");
        out.println("        throw new java.lang.IllegalArgumentException(" + failure + ", e);");
        out.println("      }");
      }
    } else if (outScalar == Scalar.STRING) {
      out.println("      return " + (in == Scalar.ENUM ? "in.name()" : "java.lang.String.valueOf(in)") + ";");
    } else {
      out.println("      return " + wideningExpression(in, outScalar) + ";");
    }
    out.println("    }");
  }

  /**
   * The JDK call that parses the {@code String} {@code in} into {@code scalar}, held as {@code to}.
   */
  private static String parseExpression(final Scalar scalar, final TypeMirror to) {
    return switch (scalar) {
      case BYTE -> "java.lang.Byte.parseByte(in)";
      case SHORT -> "java.lang.Short.parseShort(in)";
      case INT -> "java.lang.Integer.parseInt(in)";
      case LONG -> "java.lang.Long.parseLong(in)";
      case FLOAT -> "java.lang.Float.parseFloat(in)";
      case DOUBLE -> "java.lang.Double.parseDouble(in)";
      case BIG_INTEGER -> "new java.math.BigInteger(in)";
      case BIG_DECIMAL -> "new java.math.BigDecimal(in)";
      case ENUM -> qualifiedName(to) + ".valueOf(in)";
      case BOOLEAN, CHAR, STRING -> throw new IllegalStateException("no built-in parse into " + scalar);
    };
  }

  /** The widening of {@code in}, a value of the number {@code from}, into {@code to}. */
  private static String wideningExpression(final Scalar from, final Scalar to) {
    // A long, or a Long, is handed to valueOf(long) as it is; a cast there is redundant.
    final var asLong = from == Scalar.LONG ? "in" : "(long) in";
    return switch (to) {
      case SHORT, INT, LONG, FLOAT, DOUBLE -> "(" + to.primitive() + ") in";
      case BIG_INTEGER -> "java.math.BigInteger.valueOf(" + asLong + ")";
      case BIG_DECIMAL -> from == Scalar.BIG_INTEGER
        ? "new java.math.BigDecimal(in)"
        : "java.math.BigDecimal.valueOf(" + asLong + ")";
      default -> throw new IllegalStateException("no built-in widening from " + from + " to " + to);
    };
  }

  /**
   * A scalar's type as generated code writes it: a primitive's name, or a class's qualified name.
   */
  private static String scalarTypeName(final TypeMirror type) {
    return type.getKind().isPrimitive() ? type.getKind().name().toLowerCase(Locale.ROOT) : qualifiedName(type);
  }

  /**
   * One direction of a list against a set: a helper rebuilding a {@code from} container as {@code
   * to}'s kind, each element converted through {@code element}, or copied where the elements pass
   * through.
   */
  private void emitReshapeDirection(
    final PrintWriter out,
    final String direction,
    final TypeMirror from,
    final TypeMirror to,
    final String element,
    final String bridgePkg
  ) {
    // A chain's class converts forward only, so it has nothing to convert back.
    if (chainLane() && "backward".equals(direction)) return;
    final var kind = containerShapeOf(to, from).kind();
    if (IDENTITY_ELEMENT_SENTINEL.equals(element)) {
      emitRawContainerHelper(out, direction, from, to, FieldPlan.ofKind(kind, element), direction, bridgePkg);
    } else if (kind == FieldPlan.Kind.SET) {
      emitSetHelper(out, direction, from, to, element, direction, bridgePkg);
    } else {
      emitListHelper(out, direction, from, to, element, direction, bridgePkg);
    }
  }

  /** The qualified name of a declared type's class, without its type-use annotations. */
  private static String qualifiedName(final TypeMirror type) {
    return ((TypeElement) ((DeclaredType) type).asElement()).getQualifiedName().toString();
  }

  /**
   * One direction of a nested element whose inner elements pass through: handed to the output's
   * copy constructor where the pair is copied, as a field's inline copy is, and filled by the
   * self-contained helper otherwise, which an output that keeps an order always is.
   */
  private void emitNestedDirection(
    final PrintWriter out,
    final String direction,
    final TypeMirror from,
    final TypeMirror to,
    final FieldPlan plan,
    final String outputImpl,
    final boolean copied,
    final String bridgePkg
  ) {
    // A chain's class converts forward only, so it has nothing to convert back.
    if (chainLane() && "backward".equals(direction)) return;
    if (!copied || copiesThroughHelper(plan, outputImpl)) {
      emitRawContainerHelper(out, direction, from, to, plan, direction, bridgePkg);
      return;
    }
    out.println();
    out.println(
      "  private static " +
        to +
        " " +
        direction +
        "(final " +
        from +
        " src) { return src == null ? null : new " +
        withDiamond(requireImpl(outputImpl, direction)) +
        "(src); }"
    );
  }

  /** Sentinel sub-bridge name meaning "the element passes through unchanged". */
  private static final String IDENTITY_ELEMENT_SENTINEL = "__IDENTITY__";

  // The concrete-impl class the inline identity-element copy allocates. Non-null for any
  // LIST/SET/MAP_VALUES plan (attached at planning via withContainerImpls); this guard turns a
  // future
  // desync — a container plan reaching emit without its impls — into a loud processor failure
  // rather
  // than emitting `new null<>(...)`.
  private static String requireImpl(final String impl, final String fieldName) {
    return Objects.requireNonNull(impl, "container impl not attached for field '" + fieldName + "'");
  }

  /** The class name an inline copy allocates, with the diamond only where the class is generic. */
  private String withDiamond(final String implFqn) {
    return implFqn + typeArgumentClause(implFqn, "");
  }

  // The BridgeFn<A, B> instantiation in `usingType`'s supertype closure, or null when the class
  // does not implement BridgeFn at all. The erasure comparison finds the interface regardless of
  // how many levels up the hierarchy it sits.
  private DeclaredType bridgeFnInstantiation(final TypeMirror usingType) {
    final var types = processingEnv.getTypeUtils();
    final var fnEl = processingEnv.getElementUtils().getTypeElement(BRIDGE_FN_FQN);
    if (fnEl == null) return null;
    final var erasedFn = types.erasure(fnEl.asType());
    final Deque<TypeMirror> work = new ArrayDeque<>();
    work.add(usingType);
    final var seen = new HashSet<String>();
    while (!work.isEmpty()) {
      final var t = work.poll();
      if (t.getKind() != TypeKind.DECLARED) continue;
      if (!seen.add(t.toString())) continue;
      if (types.isSameType(types.erasure(t), erasedFn)) return (DeclaredType) t;
      work.addAll(types.directSupertypes(t));
    }
    return null;
  }

  /**
   * Whether the generated bridge could call this member. It subclasses nothing, so private is out,
   * protected is out unless the member happens to share the bridge's package, and package-private
   * is in only when it does. Which package that is depends on the pairing's form -- a carrier emits
   * beside the carrier, everything else beside the source -- so the caller supplies it rather than
   * this deriving it.
   */
  private boolean bindableFrom(final ExecutableElement m, final PackageElement callerPackage) {
    final var mods = m.getModifiers();
    if (mods.contains(Modifier.PRIVATE)) return false;
    if (mods.contains(Modifier.PUBLIC)) return true;
    return processingEnv.getElementUtils().getPackageOf(m).equals(callerPackage);
  }

  /**
   * Whether the generated bridge, emitted into {@code bridgePkg}, can name this type. A nested type
   * is named through every type enclosing it, so each of them has to be reachable by the rule
   * {@link #bindableFrom} applies to a member: private is out, public is in, and anything else is
   * in only from its own package. A public class nested in one that is not public is therefore
   * nameable beside it and nowhere else.
   */
  private boolean nameableFrom(final TypeElement type, final String bridgePkg) {
    for (Element el = type; el instanceof TypeElement enclosing; el = enclosing.getEnclosingElement()) {
      final var mods = enclosing.getModifiers();
      if (mods.contains(Modifier.PRIVATE)) return false;
      if (mods.contains(Modifier.PUBLIC)) continue;
      if (!processingEnv.getElementUtils().getPackageOf(enclosing).getQualifiedName().contentEquals(bridgePkg)) {
        return false;
      }
    }
    return true;
  }

  /**
   * The member the emitted call site will actually bind to, as a signature rather than as a name.
   * Asked of a transform's {@code forward} and {@code backward}, and of a target's setters, which
   * are bound the same way: the emission writes a name and Java picks the overload. Four things
   * decide it, and reading the interface's type arguments gets all four wrong.
   *
   * <p>A member inherited from a generic base carries that base's type variables, which mean
   * nothing on their own — {@code asMemberOf} substitutes them for what the subclass fixed them to,
   * so a {@code backward} declared to return {@code T} reads as returning {@code Integer}.
   *
   * <p>Erasure applies only where the emitter writes a raw instantiation, which it does exactly
   * when the using class is generic. Erasing unconditionally discards the parameterisation a
   * non-generic class keeps at the call site, which lets a mismatched {@code List<String>} through
   * to fail inside the generated file.
   *
   * <p>Java resolves a call in phases and stops at the first that yields a candidate: the first
   * admits subtyping and widening primitive conversion, the second adds boxing and unboxing. So an
   * {@code int} binds {@code forward(long)} without {@code forward(Integer)} ever being weighed
   * against it — which is as well, since a primitive and a wrapper are unrelated by subtyping and
   * the question of which is more specific has no answer.
   *
   * <p>Within that phase the most specific parameter wins, which is the rule javac applies at the
   * call site. Where no candidate is more specific than all the others, javac calls the call site
   * ambiguous rather than choosing, and so does this.
   *
   * @param argType what the call site will pass, so inapplicable overloads are discarded first
   * @return what the call site binds, that no overload applies, or that two apply equally
   */
  private Resolution resolvedFn(
    final TypeElement declaringType,
    final String name,
    final TypeMirror argType,
    final PackageElement callerPackage
  ) {
    final var types = processingEnv.getTypeUtils();
    final var owner = (DeclaredType) declaringType.asType();
    final var raw = !declaringType.getTypeParameters().isEmpty();
    final var applicable = new ArrayList<ExecutableType>();
    final var strict = new ArrayList<ExecutableType>();
    for (final var m : ElementFilter.methodsIn(processingEnv.getElementUtils().getAllMembers(declaringType))) {
      if (!m.getSimpleName().contentEquals(name) || m.getParameters().size() != 1) continue;
      if (m.getModifiers().contains(Modifier.ABSTRACT)) continue;
      // getAllMembers includes members the generated bridge is in no position to call. Selecting
      // one says a row fits on the strength of a method javac will not bind, and the overload it
      // does bind is then the one that fails.
      if (!bindableFrom(m, callerPackage)) continue;
      final var seen = (ExecutableType) types.asMemberOf(owner, m);
      final var param = paramOf(seen, raw);
      if (!types.isAssignable(argType, param)) continue;
      applicable.add(seen);
      // Java resolves a call in phases and stops at the first that yields a candidate: the first
      // admits subtyping and primitive widening, the second adds boxing and unboxing. So an int
      // argument binds forward(long) even though forward(Integer) is also applicable, and a check
      // that weighs the two together picks by specificity -- a question neither answers, since a
      // primitive and a wrapper are unrelated by subtyping.
      if (argType.getKind().isPrimitive() == param.getKind().isPrimitive()) strict.add(seen);
    }
    final var phase = strict.isEmpty() ? applicable : strict;
    if (phase.isEmpty()) return new Resolution.None();

    // The most specific candidate is the one whose parameter every other candidate's parameter is
    // not more specific than. Where two are mutually unrelated there is no such candidate, and
    // javac calls the call site ambiguous rather than picking one -- so keeping the first seen
    // makes the verdict depend on declaration order and describes a call that will not compile.
    var best = phase.getFirst();
    for (final var candidate : phase) {
      if (types.isSubtype(types.erasure(paramOf(candidate, raw)), types.erasure(paramOf(best, raw)))) best = candidate;
    }
    final var bestParam = types.erasure(paramOf(best, raw));
    for (final var candidate : phase) {
      final var param = types.erasure(paramOf(candidate, raw));
      if (!types.isSameType(param, bestParam) && !types.isSubtype(bestParam, param)) {
        return new Resolution.Ambiguous(bestParam, param);
      }
    }
    return new Resolution.Bound(raw ? (ExecutableType) types.erasure(best) : best);
  }

  /**
   * The type a transform's call returns for an argument of {@code argument}: the bound overload's
   * return type, or, for a {@code BridgeFn} with none bound, its type argument at {@code
   * fnArgument}. Null where neither says.
   */
  private TypeMirror transformGives(
    final TypeElement usingEl,
    final String name,
    final TypeMirror argument,
    final PackageElement callerPackage,
    final boolean bridgeFn,
    final int fnArgument
  ) {
    if (resolvedFn(usingEl, name, argument, callerPackage) instanceof Resolution.Bound bound) {
      return bound.member().getReturnType();
    }
    if (!bridgeFn) return null;
    final var fn = bridgeFnInstantiation(usingEl.asType());
    if (fn == null || fn.getTypeArguments().size() != 2) return null;
    return erasedBound(fn.getTypeArguments().get(fnArgument));
  }

  private TypeMirror paramOf(final ExecutableType m, final boolean raw) {
    final var param = m.getParameterTypes().getFirst();
    return raw ? processingEnv.getTypeUtils().erasure(param) : param;
  }

  /** What the emitted call site will bind to, or why it will not bind. */
  private sealed interface Resolution {
    /** Exactly one overload is applicable and most specific; this is what the call site binds. */
    record Bound(ExecutableType member) implements Resolution {}

    /** No overload applies, so the interface's own type arguments still describe the direction. */
    record None() implements Resolution {}

    /** Two overloads apply equally. Java refuses such a call, so no fallback describes it. */
    record Ambiguous(TypeMirror a, TypeMirror b) implements Resolution {}
  }

  // A type-variable argument stands for whatever the emitter's raw call site erases it to, so the
  // fit test compares against that bound; every other type passes through unchanged.
  private TypeMirror erasedBound(final TypeMirror t) {
    if (t.getKind() != TypeKind.TYPEVAR) return t;
    return processingEnv.getTypeUtils().erasure(t);
  }

  /**
   * The type the bridge holds a value of {@code type} as: its erasure where it names a type
   * variable, and {@code type} itself otherwise. Every method of a bridge is static, so it can name
   * no type variable, a class's or a method's: a member typed by its class's variable is reached
   * through the raw class and takes and returns the erasure, and a generic method's variable is
   * inferred from what the bridge passes or expects. A member a class with no type parameters
   * declares with a superclass's variable is read as a member of that class first, so its type
   * names the class the variable is fixed to. Null for null.
   */
  private TypeMirror heldAs(final TypeMirror type) {
    if (type == null || !MirrorProps.typeVariableIn(type)) return type;
    return processingEnv.getTypeUtils().erasure(type);
  }

  /**
   * Per source property a {@code via} row converts, the class its {@code forward} and its {@code
   * backward} call cast their argument to, where the call takes the value only through a cast, and
   * the method each calls, where javac binds none to the value as the bridge holds it. {@code
   * uncalledBackwards} are the source properties of a forward-only bridge whose row's {@code
   * backward} cannot take the target's value, which the bridge never calls.
   */
  private record ViaCasts(
    Map<String, String> forwardCasts,
    Map<String, String> backwardCasts,
    Map<String, ExecutableType> forwardReached,
    Map<String, ExecutableType> backwardReached,
    Set<String> uncalledBackwards
  ) {}

  /**
   * A {@code via} row whose mapper converts the elements of a container property rather than the
   * container: the mapper's {@code forward} that takes the source's element, and its {@code
   * backward} that takes the target's; or, with no methods, the refusal of a row whose element
   * method cannot be chosen.
   */
  private record ViaLift(ExecutableElement forward, ExecutableElement backward, String refusal) {}

  /**
   * The casts each {@code via} row's call needs, or null after refusing a row by the property's
   * name. Only a property whose type names a type variable on either side is checked here: the
   * bridge holds it as {@link #reachedAs the type it reaches it as}, which may be wider than the
   * mapper's parameter. Its {@code forward} is handed the source's value and its result is written
   * through the target's member, and {@code backward} the other way round. A value the parameter
   * takes is passed as it is; one the parameter's erasure narrows is cast to that erasure, which
   * checks the class at the call; any other value, or a result the member it is written through
   * cannot take, refuses the row.
   *
   * <p>A {@code forwardOnly} bridge, the bridge of a forward-only mapper, which never calls a row's
   * {@code backward}, asks nothing of the type arguments its {@code backward} takes, as the
   * runtime's forward-only mapper does not. Where they never fit, the bridge writes no call to it,
   * and its own {@code backward} leaves that property as a converted-away one, at its default.
   */
  private ViaCasts viaCalls(
    final TypeElement source,
    final TypeElement target,
    final List<Field> sourceFields,
    final List<Field> targetFields,
    final PairedFields paired,
    final Map<String, String> renames,
    final Map<String, String> viaMappers,
    final Map<String, ViaLift> viaLifts,
    final Rebuild sourceRebuild,
    final Rebuild targetRebuild,
    final PackageElement bridgePackage,
    final boolean forwardOnly
  ) {
    final var forwardCasts = new HashMap<String, String>();
    final var backwardCasts = new HashMap<String, String>();
    final var forwardReached = new HashMap<String, ExecutableType>();
    final var backwardReached = new HashMap<String, ExecutableType>();
    final var uncalledBackwards = new HashSet<String>();
    for (final var entry : viaMappers.entrySet()) {
      final var field = entry.getKey();
      if (viaLifts.containsKey(field)) continue;
      final var tgtName = renames.getOrDefault(field, field);
      if (!hasField(sourceFields, field) || !hasField(targetFields, tgtName)) continue;
      final var sourceOwn = fieldByName(sourceFields, field).type();
      final var targetOwn = fieldByName(targetFields, tgtName).type();
      final var mapper = processingEnv.getElementUtils().getTypeElement(entry.getValue());
      final var site = viaSite(field, source, target);
      final var unfit = viaNeverFits(
        source,
        target,
        field,
        tgtName,
        mapper,
        sourceOwn,
        targetOwn,
        bridgePackage,
        forwardOnly
      );
      if (unfit != null) {
        errorOnProperty(source, field, unfit);
        return null;
      }
      final var uncalled =
        forwardOnly &&
        rules.viaParameterNeverFitting(
          targetOwn,
          viaCandidates(mapper, "backward", bridgePackage)
            .stream()
            .map(m -> m.getParameters().getFirst().asType())
            .toList()
        ) !=
        null;
      if (uncalled) uncalledBackwards.add(field);
      final var sourceHeld = fieldByName(paired.source(), field).type();
      final var targetHeld = fieldByName(paired.target(), tgtName).type();
      final var variable = MirrorProps.typeVariableIn(sourceOwn) || MirrorProps.typeVariableIn(targetOwn);
      // A property no type variable names is handed to the mapper as javac binds it. Where javac
      // binds no method, the value is cast or told apart by its class to reach one, or the row is
      // refused by name.
      // The bridge calls a mapper's methods on its class, so a name it declares only as an
      // instance method is one it cannot call, though javac would bind it on an instance. A chain's
      // class converts forward only, so it calls no backward.
      for (final var name : chainLane() ? List.of("forward") : List.of("forward", "backward")) {
        if (viaCandidates(mapper, name, bridgePackage).isEmpty()) {
          errorOnProperty(source, field, unboundRefusal(site, mapper, name, sourceOwn, sourceHeld, bridgePackage));
          return null;
        }
      }
      if (!variable && bindsAsHeld(mapper, sourceHeld, targetHeld, bridgePackage)) continue;
      final var forward = viaCall(mapper, "forward", sourceOwn, sourceHeld, bridgePackage);
      final var refusal =
        forward == null
          ? unboundRefusal(site, mapper, "forward", sourceOwn, sourceHeld, bridgePackage)
          : viaResultRefusal(site, mapper, "forward", forward, source, target, targetRebuild, tgtName, bridgePackage);
      if (refusal != null) {
        errorOnProperty(source, field, refusal);
        return null;
      }
      if (forward.cast() != null) forwardCasts.put(field, forward.cast());
      if (forward.reached() != null) forwardReached.put(field, forward.reached());
      if (uncalled || chainLane()) continue;
      final var backward = viaCall(mapper, "backward", targetOwn, targetHeld, bridgePackage);
      final var backRefusal =
        backward == null
          ? unboundRefusal(site, mapper, "backward", targetOwn, targetHeld, bridgePackage)
          : viaResultRefusal(site, mapper, "backward", backward, source, target, sourceRebuild, field, bridgePackage);
      if (backRefusal != null) {
        errorOnProperty(source, field, backRefusal);
        return null;
      }
      if (backward.cast() != null) backwardCasts.put(field, backward.cast());
      if (backward.reached() != null) backwardReached.put(field, backward.reached());
    }
    return new ViaCasts(forwardCasts, backwardCasts, forwardReached, backwardReached, Set.copyOf(uncalledBackwards));
  }

  /**
   * Whether javac binds a {@code forward} and a {@code backward} to the values as the bridge holds
   * them.
   */
  private boolean bindsAsHeld(
    final TypeElement mapper,
    final TypeMirror sourceHeld,
    final TypeMirror targetHeld,
    final PackageElement bridgePackage
  ) {
    return (
      resolvedFn(mapper, "forward", sourceHeld, bridgePackage) instanceof Resolution.Bound &&
      resolvedFn(mapper, "backward", targetHeld, bridgePackage) instanceof Resolution.Bound
    );
  }

  /**
   * The {@code via} rows whose mapper converts the elements of a container property, by source
   * property, each with the methods it lifts; see {@link #viaLift}. Null after refusing a row whose
   * element method cannot be chosen. Every row reaching here names a property both sides have and a
   * class that resolves: the rest are refused or retried before a pair is emitted.
   */
  private Map<String, ViaLift> viaLifts(
    final TypeElement source,
    final TypeElement target,
    final List<Field> sourceFields,
    final List<Field> targetFields,
    final Map<String, String> renames,
    final Map<String, String> viaMappers,
    final PackageElement bridgePackage
  ) {
    final var lifts = new HashMap<String, ViaLift>();
    for (final var entry : viaMappers.entrySet()) {
      final var field = entry.getKey();
      final var lift = viaLift(
        viaSite(field, source, target),
        processingEnv.getElementUtils().getTypeElement(entry.getValue()),
        fieldByName(sourceFields, field).type(),
        fieldByName(targetFields, renames.getOrDefault(field, field)).type(),
        bridgePackage
      );
      if (lift == null) continue;
      if (lift.refusal() != null) {
        error(source, lift.refusal());
        return null;
      }
      lifts.put(field, lift);
    }
    return lifts;
  }

  /**
   * How a {@code via} row on a pair of containers converts their elements, or null when its mapper
   * converts the property itself. The two sides must be containers of one kind, List, Set, Optional
   * or a map's values, and the mapper must declare a {@code forward} taking an element of the
   * source's container and a {@code backward} taking an element of the target's: the reflective
   * path lifts a {@code via} row's mapper over a container on the same terms. An element that is a
   * class is the parameter's class; one typed by a variable is one whose bound admits the
   * parameter, unless the parameter takes the container itself. A mapper whose {@code forward} and
   * {@code backward} each have an overload converting the whole property, taking one side's
   * container and giving what the other side's property holds, converts the property as it is and
   * is not lifted. Where more than one method of a name takes the element, the row is refused,
   * since the one an element's class calls for cannot be chosen when the bridge is compiled.
   */
  private ViaLift viaLift(
    final ViaSite site,
    final TypeElement mapper,
    final TypeMirror sourceOwn,
    final TypeMirror targetOwn,
    final PackageElement bridgePackage
  ) {
    final var srcShape = containerShapeOf(sourceOwn, targetOwn);
    final var tgtShape = containerShapeOf(targetOwn, sourceOwn);
    if (srcShape == null || tgtShape == null || srcShape.kind() != tgtShape.kind()) return null;
    if (
      convertsWhole(mapper, "forward", sourceOwn, targetOwn, bridgePackage) &&
      convertsWhole(mapper, "backward", targetOwn, sourceOwn, bridgePackage)
    ) {
      return null;
    }
    final var forwards = elementMethods(mapper, "forward", srcShape.elementType(), sourceOwn, bridgePackage);
    // A chain's class converts forward only, so it lifts no backward.
    if (chainLane()) {
      if (forwards.isEmpty()) return null;
      if (forwards.size() > 1) {
        return new ViaLift(
          null,
          null,
          site.refused(mapper, "forward", PairingMessages.viaSeveralElementOverloads(sourceOwn.toString()))
        );
      }
      return new ViaLift(forwards.getFirst(), null, null);
    }
    final var backwards = elementMethods(mapper, "backward", tgtShape.elementType(), targetOwn, bridgePackage);
    if (forwards.isEmpty() || backwards.isEmpty()) return null;
    if (forwards.size() > 1 || backwards.size() > 1) {
      final var name = forwards.size() > 1 ? "forward" : "backward";
      final var container = forwards.size() > 1 ? sourceOwn : targetOwn;
      return new ViaLift(
        null,
        null,
        site.refused(mapper, name, PairingMessages.viaSeveralElementOverloads(container.toString()))
      );
    }
    return new ViaLift(forwards.getFirst(), backwards.getFirst(), null);
  }

  /**
   * The refusal of a {@code via} row not lifted over its property's elements whose mapper is handed
   * a property no value of which it can take, or null. The source's property is handed to {@code
   * forward} and the target's to {@code backward}; a side is refused when no method of that name
   * can take a value of the property, as the shared spec decides it for the reflective path too,
   * with the same message, a {@code forwardOnly} bridge asking nothing of its {@code backward}'s
   * type arguments.
   */
  private String viaNeverFits(
    final TypeElement source,
    final TypeElement target,
    final String field,
    final String tgtName,
    final TypeElement mapper,
    final TypeMirror sourceOwn,
    final TypeMirror targetOwn,
    final PackageElement bridgePackage,
    final boolean forwardOnly
  ) {
    final var forward = viaSideNeverFits(
      source,
      target,
      "source",
      field,
      mapper,
      "forward",
      sourceOwn,
      bridgePackage,
      true
    );
    if (forward != null) return forward;
    return viaSideNeverFits(
      source,
      target,
      "target",
      tgtName,
      mapper,
      "backward",
      targetOwn,
      bridgePackage,
      !forwardOnly
    );
  }

  /**
   * The refusal of one side of a {@code via} row whose class's methods named {@code name} cannot
   * take {@code property}, a value of {@code own}, or null, and null for a mapper with no such
   * method; the parameters' type arguments are asked of only where the methods are {@code called}.
   * A forward-only bridge's {@code backward} is not called, so its arguments ask nothing; see
   * {@link #viaCalls}. A parameter's class is named as the reflective path names it, a primitive as
   * its wrapper.
   */
  private String viaSideNeverFits(
    final TypeElement source,
    final TypeElement target,
    final String side,
    final String property,
    final TypeElement mapper,
    final String name,
    final TypeMirror own,
    final PackageElement bridgePackage,
    final boolean called
  ) {
    final var takes = viaCandidates(mapper, name, bridgePackage)
      .stream()
      .map(m -> m.getParameters().getFirst().asType())
      .toList();
    return rules.viaNeverFitsRefusal(
      source.getSimpleName().toString(),
      target.getSimpleName().toString(),
      side,
      property,
      own,
      takes,
      called,
      unfit -> simpleNameOf(boxedErasure(unfit))
    );
  }

  /**
   * The simple name of the class {@code type} names, as {@link Class#getSimpleName} gives it: an
   * array's is its component's followed by {@code []}, and a primitive's is its keyword.
   */
  private String simpleNameOf(final TypeMirror type) {
    if (type instanceof ArrayType array) return simpleNameOf(array.getComponentType()) + "[]";
    final var element = processingEnv.getTypeUtils().asElement(type);
    return element == null ? type.toString() : element.getSimpleName().toString();
  }

  /** {@code type}'s wrapper class where it is a primitive, and its erasure otherwise. */
  private TypeMirror boxedErasure(final TypeMirror type) {
    final var types = processingEnv.getTypeUtils();
    return type.getKind().isPrimitive() ? types.boxedClass((PrimitiveType) type).asType() : types.erasure(type);
  }

  /**
   * Whether one object can be an instance of both {@code a} and {@code b}, erased types, as the
   * reflective path decides it: one extends the other; either is sealed and one of its permitted
   * cases can be such an instance; or one is an interface and the other is an interface or a class
   * that is not final, which a subclass can extend to implement it. An enum is final, or sealed
   * when its constants declare bodies, each of which is final. An array or a primitive shares an
   * instance only with a type it extends or is extended by.
   */
  private boolean mayShareInstance(final TypeMirror a, final TypeMirror b) {
    final var types = processingEnv.getTypeUtils();
    if (types.isSubtype(a, b) || types.isSubtype(b, a)) return true;
    if (!(types.asElement(a) instanceof TypeElement aEl) || !(types.asElement(b) instanceof TypeElement bEl)) {
      return false;
    }
    if (aEl.getModifiers().contains(Modifier.SEALED)) {
      return aEl
        .getPermittedSubclasses()
        .stream()
        .anyMatch(c -> mayShareInstance(types.erasure(c), b));
    }
    if (bEl.getModifiers().contains(Modifier.SEALED)) {
      return bEl
        .getPermittedSubclasses()
        .stream()
        .anyMatch(c -> mayShareInstance(a, types.erasure(c)));
    }
    if (aEl.getKind().isInterface()) return extendableByASubclass(bEl);
    return bEl.getKind().isInterface() && extendableByASubclass(aEl);
  }

  /**
   * Whether a subclass of {@code type} can implement another interface: an interface, or a class
   * that is not final.
   */
  private static boolean extendableByASubclass(final TypeElement type) {
    return !type.getModifiers().contains(Modifier.FINAL);
  }

  /**
   * Whether {@code mapper} has a method named {@code name} that converts the whole property: one
   * taking the {@code from} side's container and giving what the {@code to} side's property holds,
   * as javac binds a call handed the container and written into that property. A result typed by
   * the method's own type variable gives whatever the call site infers it as, so it counts whatever
   * the variable's bound.
   */
  private boolean convertsWhole(
    final TypeElement mapper,
    final String name,
    final TypeMirror from,
    final TypeMirror to,
    final PackageElement bridgePackage
  ) {
    final var types = processingEnv.getTypeUtils();
    return viaCandidates(mapper, name, bridgePackage)
      .stream()
      .anyMatch(
        m ->
          types.isAssignable(types.erasure(from), types.erasure(m.getParameters().getFirst().asType())) &&
          (types.isAssignable(types.erasure(m.getReturnType()), types.erasure(to)) ||
            (inferredResult(m) && !MirrorProps.typeVariableIn(from)))
      );
  }

  /**
   * Whether {@code method} returns a type variable. A {@code via} row's methods are static, so such
   * a variable is the method's own, and javac infers it at the call as the property the call
   * writes, intersected with whatever bound the variable declares, so the call binds whatever that
   * bound is.
   */
  private static boolean inferredResult(final ExecutableElement method) {
    return method.getReturnType().getKind() == TypeKind.TYPEVAR;
  }

  /**
   * The static methods of {@code mapper} named {@code name} that take one {@code element}: those
   * taking the element's own class where there are any, and otherwise those taking a class the
   * element is one of. A primitive parameter takes its wrapper's elements, unboxed one at a time, a
   * null left as it is.
   */
  private List<ExecutableElement> elementMethods(
    final TypeElement mapper,
    final String name,
    final TypeMirror element,
    final TypeMirror container,
    final PackageElement bridgePackage
  ) {
    final var types = processingEnv.getTypeUtils();
    final var candidates = viaCandidates(mapper, name, bridgePackage);
    final var exact = candidates
      .stream()
      .filter(m -> elementTaken(element, boxedErasure(m.getParameters().getFirst().asType()), container))
      .toList();
    if (!exact.isEmpty() || element.getKind() == TypeKind.TYPEVAR) return exact;
    final var erasedContainer = types.erasure(container);
    return candidates
      .stream()
      .filter(m -> {
        final var parameter = boxedErasure(m.getParameters().getFirst().asType());
        return types.isAssignable(types.erasure(element), parameter) && !types.isSubtype(erasedContainer, parameter);
      })
      .toList();
  }

  /**
   * Whether a container's {@code element} is what a mapper method taking {@code parameter} reads.
   */
  private boolean elementTaken(final TypeMirror element, final TypeMirror parameter, final TypeMirror container) {
    final var types = processingEnv.getTypeUtils();
    if (element.getKind() != TypeKind.TYPEVAR) return types.isSameType(types.erasure(element), parameter);
    return (
      types.isSubtype(parameter, types.erasure(element)) && !types.isSubtype(types.erasure(container), parameter)
    );
  }

  /**
   * A {@code via} row's call: the class its argument is cast to, or null for none, its result, or
   * null where the call infers it, and the method it calls where javac binds none to the value as
   * the bridge holds it, or null where javac binds that method itself.
   */
  private record ViaCall(String cast, TypeMirror result, ExecutableType reached) {}

  /**
   * How a call to {@code mapper}'s static {@code name} binds a value of {@code own} type the bridge
   * holds as {@code held}, or null where it binds none. javac chooses among the overloads by the
   * held type, which for a variable with a bound is that bound: the overload a method reference
   * typed by the bound binds as well. A variable with no bound is held as {@code Object}, and the
   * overload for {@code Object} need not be the one the value's own class calls for, so there the
   * call binds only when the mapper declares one method of that name. Where javac binds none, the
   * call binds the one method a value of the property can be an instance of the parameter of, as it
   * is where it takes {@code held}, and otherwise through a cast to its parameter's erasure.
   */
  private ViaCall viaCall(
    final TypeElement mapper,
    final String name,
    final TypeMirror own,
    final TypeMirror held,
    final PackageElement bridgePackage
  ) {
    final var types = processingEnv.getTypeUtils();
    final var candidates = viaCandidates(mapper, name, bridgePackage);
    if (!choosesBlind(own, held, candidates.size())) {
      // A generic method's result depends on what the call infers, which is held to the member
      // where the result is written, so no result is given here for one. A method whose one
      // parameter is its own type variable takes the value as it is.
      if (resolvedFn(mapper, name, held, bridgePackage) instanceof Resolution.Bound bound) {
        return new ViaCall(
          null,
          bound.member().getTypeVariables().isEmpty() ? bound.member().getReturnType() : null,
          null
        );
      }
      if (inferringFn(mapper, name, held, bridgePackage) instanceof Resolution.Bound) {
        return new ViaCall(null, null, null);
      }
    }
    final var reached = candidates
      .stream()
      .filter(m -> mayShareInstance(boxedErasure(held), boxedErasure(m.getParameters().getFirst().asType())))
      .toList();
    if (reached.size() != 1) return null;
    final var parameter = parameterOf(reached.getFirst());
    // A parameter the held type is assignable to takes the value as it is; a cast to it would be
    // one javac reports as redundant. A generic method handed the value as it is infers its result,
    // which is held to the member where it is written; one handed it through a cast to its
    // parameter's erasure returns the erasure of its result.
    final var cast = types.isAssignable(types.erasure(held), parameter) ? null : parameter.toString();
    final var generic = !reached.getFirst().getTypeParameters().isEmpty();
    return new ViaCall(
      cast,
      generic && cast == null ? null : types.erasure(reached.getFirst().getReturnType()),
      (ExecutableType) reached.getFirst().asType()
    );
  }

  /**
   * Every static method of {@code mapper} named {@code name} taking one argument the bridge can
   * call.
   */
  private List<ExecutableElement> viaCandidates(
    final TypeElement mapper,
    final String name,
    final PackageElement bridgePackage
  ) {
    return ElementFilter.methodsIn(processingEnv.getElementUtils().getAllMembers(mapper))
      .stream()
      .filter(m -> m.getSimpleName().contentEquals(name) && m.getParameters().size() == 1)
      .filter(m -> m.getModifiers().contains(Modifier.STATIC) && bindableFrom(m, bridgePackage))
      .toList();
  }

  /**
   * Whether javac would choose among {@code candidates} overloads for a value of the variable
   * {@code own} by nothing but {@code Object}, its erasure where it has no bound.
   */
  private boolean choosesBlind(final TypeMirror own, final TypeMirror held, final int candidates) {
    return (
      candidates > 1 &&
      own.getKind() == TypeKind.TYPEVAR &&
      processingEnv
        .getTypeUtils()
        .isSameType(held, processingEnv.getElementUtils().getTypeElement("java.lang.Object").asType())
    );
  }

  /**
   * The refusal of a {@code via} row whose {@code name} binds no method: the class declares no
   * method of that name the bridge can call, or none of them takes the value; see {@link
   * #viaUnbound}.
   */
  private String unboundRefusal(
    final ViaSite site,
    final TypeElement mapper,
    final String name,
    final TypeMirror own,
    final TypeMirror held,
    final PackageElement bridgePackage
  ) {
    if (viaCandidates(mapper, name, bridgePackage).isEmpty()) return site.declaresNo(mapper, name);
    return site.refused(mapper, name, viaUnbound(mapper, name, own, held, bridgePackage));
  }

  /** Why {@link #viaCall} bound no method, for the refusal. */
  private String viaUnbound(
    final TypeElement mapper,
    final String name,
    final TypeMirror own,
    final TypeMirror held,
    final PackageElement bridgePackage
  ) {
    if (choosesBlind(own, held, viaCandidates(mapper, name, bridgePackage).size())) {
      return PairingMessages.viaChoosesBlind(heldPhrase(own, held));
    }
    return PairingMessages.viaTakesNoValue(heldPhrase(own, held));
  }

  /**
   * Why a {@code via} row's call result cannot be written through the member that writes {@code
   * property} of the side {@code name} writes, the target for {@code forward} and the source for
   * {@code backward}, or null when it can. A result a value of which can be an instance of the
   * class the member takes can be written, after a check of its class ({@link #reachesByCheck}). A
   * generic method's result is its erasure here; the row is held to the instantiation its call
   * gives where the result is written ({@link #viaResult}). A result no value of which can be an
   * instance of that class is refused as the reflective path refuses a {@code via} row whose mapper
   * returns that class, with the same message.
   */
  private String viaResultRefusal(
    final ViaSite site,
    final TypeElement mapper,
    final String name,
    final ViaCall call,
    final TypeElement source,
    final TypeElement target,
    final Rebuild rebuild,
    final String property,
    final PackageElement bridgePackage
  ) {
    if (call.result() == null) return null;
    final var forward = name.equals("forward");
    final var owner = forward ? target : source;
    final var stores = heldAs(writeSlotType(owner, rebuild, property, call.result(), bridgePackage));
    final var gives = call.result();
    if (processingEnv.getTypeUtils().isAssignable(gives, stores)) return null;
    // A result a cast can turn into the class the member takes is written after a check of its
    // class, as the runtime writes it.
    if (reachesByCheck(gives, stores)) return null;
    final var returned = boxedErasure(gives);
    final var taken = boxedErasure(stores);
    if (!mayShareInstance(returned, taken)) {
      return PairingMessages.viaResultNeverFits(
        source.getSimpleName().toString(),
        target.getSimpleName().toString(),
        forward ? "target" : "source",
        property,
        simpleNameOf(returned),
        simpleNameOf(taken)
      );
    }
    return site.refused(
      mapper,
      name,
      PairingMessages.viaResultNotTaken(gives.toString(), owner.getSimpleName().toString(), property, stores.toString())
    );
  }

  /**
   * The refusal of a {@code via} row whose method returns {@code returned}, a primitive, into
   * {@code property} of {@code owner}, the {@code side} it writes, where no assignment conversion
   * takes it into the member the property's type chooses; null where one does. A primitive is
   * widened, or boxed to its wrapper and to any class that wrapper is, and nothing else.
   */
  private String primitiveResultRefusal(
    final TypeElement source,
    final TypeElement target,
    final String side,
    final TypeElement owner,
    final Rebuild rebuild,
    final String property,
    final TypeMirror returned,
    final PackageElement bridgePackage
  ) {
    final var slot = heldAs(writeSlotType(owner, rebuild, property, returned, bridgePackage));
    final var chosen = chosenParameter(owner, rebuild, property, slot);
    if (chosen == null || mirrorProps().mentionsTypeVariable(chosen)) return null;
    if (processingEnv.getTypeUtils().isAssignable(returned, chosen)) return null;
    return PairingMessages.viaResultNeverFits(
      source.getSimpleName().toString(),
      target.getSimpleName().toString(),
      side,
      property,
      simpleNameOf(boxedErasure(returned)),
      simpleNameOf(boxedErasure(chosen))
    );
  }

  /**
   * A {@code via} row's call result as the bridge writes it, why it cannot be written, or null
   * where it can, and whether the call is unchecked.
   */
  private record ViaResult(TypeMirror gives, String refusal, boolean unchecked) {
    ViaResult(final TypeMirror gives, final String refusal) {
      this(gives, refusal, false);
    }
  }

  /**
   * How a {@code via} row's {@code name} result is written into {@code property} of {@code owner}:
   * through the member the property's type chooses, as it is or after a check of its class, with
   * type arguments shown to fit the member's. A result typed by the method's own type variables is
   * read with each variable its shape fixes in place, as {@link MethodInstantiation} fixes them,
   * and is refused where no instantiation of them within their bounds fits the member. The result
   * is the declared one where that leaves a variable unfixed, which javac infers at the call.
   */
  private ViaResult viaResult(
    final ViaSite site,
    final TypeElement mapper,
    final String name,
    final ExecutableType member,
    final TypeMirror argument,
    final TypeElement owner,
    final Rebuild rebuild,
    final String property,
    final PackageElement bridgePackage
  ) {
    final var declared = member.getReturnType();
    final var slot = heldAs(writeSlotType(owner, rebuild, property, declared, bridgePackage));
    final var chosen = chosenParameter(owner, rebuild, property, slot);
    if (chosen == null || mirrorProps().mentionsTypeVariable(chosen)) return new ViaResult(declared, null);
    final var generic = !member.getTypeVariables().isEmpty();
    final var types = processingEnv.getTypeUtils();
    final var ownerName = owner.getSimpleName().toString();
    // A call handed a generic class used raw where the parameter gives it type arguments reaches
    // the method through an unchecked conversion, and its result is the erasure of the declared
    // one, written as Java's assignment takes it or refused.
    if (generic && instantiation().erasesResult(member, argument)) {
      final var erased = types.erasure(declared);
      if (types.isAssignable(erased, chosen)) return new ViaResult(erased, null, true);
      return new ViaResult(
        declared,
        site.refused(
          mapper,
          name,
          PairingMessages.viaResultErased(
            declared.toString(),
            argument.toString(),
            erased.toString(),
            ownerName,
            property,
            chosen.toString()
          )
        )
      );
    }
    // Every parameterization of a generic class is a subtype of a class only where the generic
    // class is, so a result of one that is not fits under no instantiation of its variables, and
    // no check of its class is one javac lets the call's result reach.
    if (
      generic &&
      declared.getKind() == TypeKind.DECLARED &&
      mirrorProps().mentionsTypeVariable(declared) &&
      !types.isSubtype(types.erasure(declared), types.erasure(chosen))
    ) {
      return new ViaResult(
        declared,
        site.refused(
          mapper,
          name,
          PairingMessages.viaResultNoInstantiation(declared.toString(), ownerName, property, chosen.toString())
        )
      );
    }
    final var gives = instantiation().result(member, argument, chosen);
    if (gives == null) {
      return new ViaResult(
        declared,
        site.refused(
          mapper,
          name,
          PairingMessages.viaResultNoInstantiation(declared.toString(), ownerName, property, chosen.toString())
        )
      );
    }
    if (mirrorProps().mentionsTypeVariable(gives)) return new ViaResult(declared, null);
    // A call whose result is inferred stays a generic call where it is unboxed into a primitive, so
    // it is written as the declared result, through a check its inference cannot fail. One
    // inferred as the wrapper of a primitive that widens to the member's is written as that
    // wrapper, which the assignment unboxes and widens.
    final var widens = wrapperIntoPrimitive(gives, chosen) && !types.isSameType(types.unboxedType(gives), chosen);
    final var written = generic && chosen.getKind().isPrimitive() && !widens ? declared : gives;
    if (types.isAssignable(gives, chosen) && rules.argumentsFit(gives, chosen)) return new ViaResult(written, null);
    // A result of a generic class used raw, or of a class extending it raw, is written where the
    // class takes type arguments through an unchecked conversion, as Java's assignment writes it.
    if ((usedRaw(gives) || instantiation().reachesOnlyRaw(gives, chosen)) && types.isAssignable(gives, chosen)) {
      return new ViaResult(written, null, true);
    }
    if (reachesByCheck(gives, chosen)) return new ViaResult(written, null);
    if (!generic && !mayShareInstance(boxedErasure(gives), boxedErasure(chosen))) {
      return new ViaResult(
        declared,
        PairingMessages.viaResultNeverFits(
          site.source(),
          site.target(),
          name.equals("forward") ? "target" : "source",
          property,
          simpleNameOf(boxedErasure(gives)),
          simpleNameOf(boxedErasure(chosen))
        )
      );
    }
    final var why = generic
      ? PairingMessages.viaResultNoInstantiation(declared.toString(), ownerName, property, chosen.toString())
      : PairingMessages.viaResultNotTaken(gives.toString(), ownerName, property, chosen.toString());
    return new ViaResult(declared, site.refused(mapper, name, why));
  }

  /** The instantiations of a generic method's type variables its result's shape fixes. */
  private MethodInstantiation instantiation() {
    return new MethodInstantiation(processingEnv.getTypeUtils(), mirrorProps());
  }

  /**
   * The one static method {@code name} of {@code declaringType} the bridge can call whose one
   * parameter is a type variable the method declares and whose bound takes {@code argType}, which
   * javac binds by inferring the variable; of several, the one whose variable's bound is a subtype
   * of every other's, which javac finds most specific; null where there is none or no such one. The
   * bridge calls a {@code via} row's methods on its class, so an instance method is none of them.
   */
  private Resolution.Bound inferringFn(
    final TypeElement declaringType,
    final String name,
    final TypeMirror argType,
    final PackageElement callerPackage
  ) {
    final var types = processingEnv.getTypeUtils();
    final var owner = (DeclaredType) declaringType.asType();
    final var found = new ArrayList<ExecutableType>();
    for (final var m : ElementFilter.methodsIn(processingEnv.getElementUtils().getAllMembers(declaringType))) {
      if (!m.getSimpleName().contentEquals(name) || m.getParameters().size() != 1) continue;
      if (m.getModifiers().contains(Modifier.ABSTRACT) || !bindableFrom(m, callerPackage)) continue;
      if (!m.getModifiers().contains(Modifier.STATIC)) continue;
      final var seen = (ExecutableType) types.asMemberOf(owner, m);
      final var parameter = seen.getParameterTypes().getFirst();
      if (!(parameter instanceof TypeVariable variable) || !seen.getTypeVariables().contains(variable)) continue;
      if (!types.isAssignable(argType, types.erasure(variable.getUpperBound()))) continue;
      found.add(seen);
    }
    final Function<ExecutableType, TypeMirror> bound = m -> types.erasure(m.getParameterTypes().getFirst());
    final var specific = found
      .stream()
      .filter(m -> found.stream().allMatch(other -> other == m || types.isSubtype(bound.apply(m), bound.apply(other))))
      .filter(m ->
        found.stream().noneMatch(other -> other != m && types.isSameType(bound.apply(m), bound.apply(other)))
      )
      .toList();
    return specific.size() == 1 ? new Resolution.Bound(specific.getFirst()) : null;
  }

  /**
   * Where a {@code via} row naming a class converts one property: the property and the pair's
   * simple names. The row is refused in the words the runtime path refuses the same row in.
   */
  private record ViaSite(String field, String source, String target) {
    String refused(final TypeElement mapper, final String name, final String why) {
      return PairingMessages.viaClassRefused(source, target, field, mapper.getQualifiedName().toString(), name, why);
    }

    String declaresNo(final TypeElement mapper, final String name) {
      return PairingMessages.viaClassDeclaresNo(source, target, field, mapper.getQualifiedName().toString(), name);
    }
  }

  /** The site of the {@code via} row converting {@code field}. */
  private static ViaSite viaSite(final String field, final TypeElement source, final TypeElement target) {
    return new ViaSite(field, source.getSimpleName().toString(), target.getSimpleName().toString());
  }

  /** {@code declared}, followed by the type the bridge holds it as where the two differ. */
  private String heldPhrase(final TypeMirror declared, final TypeMirror held) {
    if (processingEnv.getTypeUtils().isSameType(declared, held)) return declared.toString();
    return PairingMessages.heldPhrase(declared.toString(), held.toString());
  }

  /**
   * The forward conversion {@code convert} writes of {@code read}, the local holding source
   * property {@code property}: at a pair an edit mapper or a chain writes, where the conversion is
   * nested, a refusal of a value it throws is named by the property and the position of the element
   * refused, through the same core method the runtime edit mapper names it with; the conversion
   * itself elsewhere.
   */
  private String located(
    final String property,
    final FieldPlan plan,
    final String read,
    final Function<String, String> convert
  ) {
    // A reference to another entity is planned as a conversion of its own, and refuses an
    // identifier naming no entity; a built-in conversion refuses nothing a client can be named for.
    final var nested = switch (plan.kind()) {
      case CONVERT -> plan.userSuppliedBridge() || referenceElements.containsKey(plan.subBridgeName());
      case IDENTITY, PRIM_WRAPPER, COPY, ENUM -> plan.userSuppliedBridge();
      default -> true;
    };
    if (!planningLocates || !nested) return convert.apply(read);
    // Where no reference is checked once the conversion ends, the property is added only as a
    // refusal travels out, in a catch that costs nothing until something is thrown.
    if (!planningReferencesOpen) return (
      "switch (0) { default -> { try { yield " +
      convert.apply(read) +
      "; } catch (final io.github.eschizoid.telescope.conversion.RefusedValueException __refusedValue) { throw" +
      " io.github.eschizoid.telescope.conversion.ContainerCopy.under(__refusedValue, " +
      literal(property) +
      "); }" +
      // A chain's refusal of a null into a primitive is named by the property too.
      (chainLane()
        ? " catch (final java.lang.IllegalArgumentException __needed) { throw" +
          " io.github.eschizoid.telescope.conversion.ContainerCopy.under(__needed, " +
          literal(property) +
          "); }"
        : "") +
      " } }"
    );
    return (
      "io.github.eschizoid.telescope.conversion.ContainerCopy.located(" +
      read +
      ", __v -> " +
      convert.apply("__v") +
      ", " +
      literal(property) +
      ")"
    );
  }

  private String applyForward(final String fieldName, final FieldPlan plan, final String readExpr) {
    // A container the inline copy constructor cannot build correctly routes to its self-contained
    // helper; see copiesThroughHelper.
    final var sub = plan.subBridgeName();
    final var fwdHelper = "__fwd_" + fieldName + "(" + readExpr + (threads(sub) ? ", " + pathArg : "") + ")";
    if (copiesThroughHelper(plan, plan.fwdContainerImpl())) return fwdHelper;
    final boolean elementIdentity = IDENTITY_ELEMENT_SENTINEL.equals(sub);
    final var fwdElement = elementIdentity ? "e -> e" : subFunction(sub, "forward");
    return switch (plan.kind()) {
      case IDENTITY -> readExpr;
      case COPY -> containerCopy(readExpr, plan);
      case PRIM_WRAPPER -> plan.fwdNullDefault() == null
        ? readExpr
        : "(" + readExpr + " == null ? " + plan.fwdNullDefault() + " : " + readExpr + ")";
      case RECURSE, ENUM, CONVERT, RESHAPE -> subCall(sub, "forward", readExpr);
      // LIST/SET/MAP_VALUES: when the element type needs a sub-bridge, delegate to a private static
      // helper emitted alongside this method (see emitContainerHelpers below). The helper inlines a
      // size-presized for-loop, eliminating the Stream + Spliterator + collector overhead at the
      // dispatch site. When the element type is identity (same on both sides), a defensive copy is
      // sufficient and we emit it inline.
      case LIST -> elementIdentity
        ? "(" +
          readExpr +
          " == null ? null : new " +
          withDiamond(requireImpl(plan.fwdContainerImpl(), fieldName)) +
          "(" +
          readExpr +
          "))"
        : fwdHelper;
      case SET -> elementIdentity
        ? "(" +
          readExpr +
          " == null ? null : new " +
          withDiamond(requireImpl(plan.fwdContainerImpl(), fieldName)) +
          "(" +
          readExpr +
          "))"
        : fwdHelper;
      case OPTIONAL -> "(" + readExpr + " == null ? null : " + readExpr + ".map(" + fwdElement + "))";
      case MAP_VALUES -> elementIdentity
        ? "(" +
          readExpr +
          " == null ? null : new " +
          withDiamond(requireImpl(plan.fwdContainerImpl(), fieldName)) +
          "(" +
          readExpr +
          "))"
        : fwdHelper;
      // A null Optional into a primitive gives its default, as an empty one does.
      // A chain's refusal of an empty one is called only where it is empty.
      case OPTIONAL_TO_NULLABLE -> "(" +
      readExpr +
      " == null ? " +
      (plan.fwdNullDefault() == null ? "null" : plan.fwdNullDefault()) +
      " : " +
      readExpr +
      ".map(" +
      fwdElement +
      ")" +
      (plan.fwdNullDefault() != null && chainLane()
        ? ".orElseGet(() -> " + plan.fwdNullDefault() + "))"
        : ".orElse(" + (plan.fwdNullDefault() == null ? "null" : plan.fwdNullDefault()) + "))");
      case NULLABLE_TO_OPTIONAL -> "Optional.ofNullable(" + readExpr + ").map(" + fwdElement + ")";
      // Qualifier dispatch: emit a direct {@code UsingClass.methodName(value)} call. Otherwise
      // dispatch through the {@code __tx_<field>} BridgeFn singleton instance (legacy shape).
      case TRANSFORM -> plan.qualifierMethod() != null
        ? plan.subBridgeName() +
          "." +
          plan.qualifierMethod() +
          "(" +
          checkedArgument(forwardArguments.get(fieldName), readExpr) +
          ")"
        : "__tx_" + fieldName + ".forward(" + checkedArgument(forwardArguments.get(fieldName), readExpr) + ")";
    };
  }

  private String applyBackward(final String fieldName, final FieldPlan plan, final String readExpr) {
    final var sub = plan.subBridgeName();
    final var bwdHelper = "__bwd_" + fieldName + "(" + readExpr + (threads(sub) ? ", " + pathArg : "") + ")";
    if (copiesThroughHelper(plan, plan.bwdContainerImpl())) return bwdHelper;
    final boolean elementIdentity = IDENTITY_ELEMENT_SENTINEL.equals(sub);
    final var bwdElement = elementIdentity ? "e -> e" : subFunction(sub, "backward");
    return switch (plan.kind()) {
      case IDENTITY -> readExpr;
      case COPY -> containerCopy(readExpr, plan);
      case PRIM_WRAPPER -> plan.bwdNullDefault() == null
        ? readExpr
        : "(" + readExpr + " == null ? " + plan.bwdNullDefault() + " : " + readExpr + ")";
      case RECURSE, ENUM, CONVERT, RESHAPE -> subCall(sub, "backward", readExpr);
      case LIST, SET, MAP_VALUES -> elementIdentity
        ? "(" +
          readExpr +
          " == null ? null : new " +
          withDiamond(requireImpl(plan.bwdContainerImpl(), fieldName)) +
          "(" +
          readExpr +
          "))"
        : bwdHelper;
      case OPTIONAL -> "(" + readExpr + " == null ? null : " + readExpr + ".map(" + bwdElement + "))";
      // For the cross-paradigm bridges, forward and backward are mirror images.
      case OPTIONAL_TO_NULLABLE -> "Optional.ofNullable(" + readExpr + ").map(" + bwdElement + ")";
      case NULLABLE_TO_OPTIONAL -> "(" +
      readExpr +
      " == null ? null : " +
      readExpr +
      ".map(" +
      bwdElement +
      ").orElse(null))";
      // A row converting through a class's static method converts back through its static
      // backward, which only a row converting both ways that way has.
      case TRANSFORM -> plan.qualifierMethod() != null
        ? plan.subBridgeName() + ".backward(" + checkedArgument(backwardArguments.get(fieldName), readExpr) + ")"
        : "__tx_" + fieldName + ".backward(" + checkedArgument(backwardArguments.get(fieldName), readExpr) + ")";
    };
  }

  /**
   * Compute the {@code java.util.*} imports a bridge needs based on the kinds of fields in its
   * plan. Container types are not among them: a container helper renders every type fully
   * qualified, so importing them would only reintroduce a simple-name collision. Returned set is
   * fed into {@link AbstractTelescopeProcessor#writeClass(String, String, Set, String, Element,
   * java.util.function.Consumer)} so the emitted file has clean imports instead of FQNs in the
   * body.
   */
  private Set<String> importsFor(final Map<String, FieldPlan> fieldPlans) {
    final var imports = new TreeSet<String>();
    for (final var plan : fieldPlans.values()) {
      switch (plan.kind()) {
        case OPTIONAL_TO_NULLABLE, NULLABLE_TO_OPTIONAL -> imports.add("java.util.Optional");
        default -> {
        }
      }
    }
    return imports;
  }

  /**
   * Emit one private static helper per LIST/SET/MAP_VALUES field whose element type carries a
   * sub-bridge. Each helper inlines a size-presized for-loop with a direct static call to the
   * sub-bridge's forward/backward — no {@code Stream} pipeline allocation, no {@code
   * Function::apply} hop. Mirrors what MapStruct emits for the same shape; closes the deep-tier
   * dispatch gap.
   */
  private void emitContainerHelpers(
    final PrintWriter out,
    final Map<String, FieldPlan> fieldPlans,
    final List<Field> sourceFields,
    final List<Field> targetFields,
    final Map<String, String> renames,
    final String bridgePkg
  ) {
    for (final var entry : fieldPlans.entrySet()) {
      final var fieldName = entry.getKey();
      final var plan = entry.getValue();
      final var srcType = fieldByName(sourceFields, fieldName).type();
      final var tgtType = fieldByName(targetFields, renames.getOrDefault(fieldName, fieldName)).type();
      // Identity elements are normally copied inline, except where copiesThroughHelper says the
      // copy constructor cannot build the output correctly.
      if (plan.rawContainer()) {
        emitRawContainerHelper(out, "__fwd_" + fieldName, srcType, tgtType, plan, "forward", bridgePkg);
        emitRawContainerHelper(out, "__bwd_" + fieldName, tgtType, srcType, plan, "backward", bridgePkg);
        continue;
      }
      if (copiesThroughHelper(plan, plan.fwdContainerImpl())) {
        emitRawContainerHelper(out, "__fwd_" + fieldName, srcType, tgtType, plan, "forward", bridgePkg);
      }
      if (copiesThroughHelper(plan, plan.bwdContainerImpl())) {
        emitRawContainerHelper(out, "__bwd_" + fieldName, tgtType, srcType, plan, "backward", bridgePkg);
      }
      if (IDENTITY_ELEMENT_SENTINEL.equals(plan.subBridgeName())) continue;
      switch (plan.kind()) {
        case LIST -> {
          emitListHelper(out, "__fwd_" + fieldName, srcType, tgtType, plan.subBridgeName(), "forward", bridgePkg);
          emitListHelper(out, "__bwd_" + fieldName, tgtType, srcType, plan.subBridgeName(), "backward", bridgePkg);
        }
        case SET -> {
          emitSetHelper(out, "__fwd_" + fieldName, srcType, tgtType, plan.subBridgeName(), "forward", bridgePkg);
          emitSetHelper(out, "__bwd_" + fieldName, tgtType, srcType, plan.subBridgeName(), "backward", bridgePkg);
        }
        case MAP_VALUES -> {
          emitMapHelper(out, "__fwd_" + fieldName, srcType, tgtType, plan.subBridgeName(), "forward", bridgePkg);
          emitMapHelper(out, "__bwd_" + fieldName, tgtType, srcType, plan.subBridgeName(), "backward", bridgePkg);
        }
        default -> {
        }
      }
    }
  }

  /**
   * Whether one direction of a container field is copied by its self-contained helper rather than
   * by the inline copy constructor, which is right only for a JDK class over elements that pass
   * through unchanged. {@code outputImpl} is the class that direction allocates.
   *
   * <p>A type the adopter wrote does not inherit the JDK copy constructor. A sorted output is the
   * other case: which constructor {@code new TreeSet<>(src)} binds is fixed by the declared type of
   * {@code src}, so a source written as a plain {@code Set} that holds a {@code SortedSet} is
   * copied through the {@code Collection} overload and loses its comparator. The helper reads the
   * comparator from the value. The question is asked per direction, because only an output that
   * keeps an order needs the helper, and the other direction keeps the copy constructor.
   */
  private boolean copiesThroughHelper(final FieldPlan plan, final String outputImpl) {
    if (plan.rawContainer()) return true;
    if (!IDENTITY_ELEMENT_SENTINEL.equals(plan.subBridgeName())) return false;
    if (plan.kind() != FieldPlan.Kind.SET && plan.kind() != FieldPlan.Kind.MAP_VALUES) return false;
    return outputImpl != null && keepsOrder(outputImpl, plan.kind());
  }

  // Emit one direction of a raw Collection/Map subtype container helper. Every type is rendered
  // fully-qualified (no imports needed). The output is filled by addAll/putAll for an identity
  // element, or by an element-bridging loop otherwise.
  private void emitRawContainerHelper(
    final PrintWriter out,
    final String name,
    final TypeMirror srcContainer,
    final TypeMirror tgtContainer,
    final FieldPlan plan,
    final String direction,
    final String bridgePkg
  ) {
    // A chain's class converts forward only, so it has nothing to convert back.
    if (chainLane() && "backward".equals(direction)) return;
    final var identity = IDENTITY_ELEMENT_SENTINEL.equals(plan.subBridgeName());
    final var sub = plan.subBridgeName();
    out.println();
    // A generic class used raw is a raw type wherever it is named, and its elements reach the copy
    // as Object, so the signature and the fill are raw and unchecked by construction. The shared
    // spec copies such a pair only where nothing it holds can be of a type the other side refuses,
    // and the suppression keeps a consumer compiling with -Werror from failing on that.
    if (mentionsRawUse(srcContainer) || mentionsRawUse(tgtContainer)) out.println(RAW_SUPPRESSION);
    out.println(
      "  private static " + tgtContainer + " " + name + "(final " + srcContainer + " src" + pathParameter(sub) + ") {"
    );
    out.println("    if (src == null) return null;");
    emitOrderingPrelude(
      out,
      plan.kind(),
      identity,
      tgtContainer,
      concreteImplFqn(tgtContainer, plan.kind()),
      srcContainer
    );
    out.println(rawOutDeclaration(tgtContainer, plan.kind(), identity, bridgePkg));
    final var element = plan.kind() == FieldPlan.Kind.MAP_VALUES ? "e.getValue()" : "x";
    final var located = identity ? null : locatedComponent(sub);
    emitFill(
      out,
      tgtContainer,
      srcContainer,
      plan.kind(),
      identity ? null : subCall(sub, direction, element),
      plan.kind() == FieldPlan.Kind.MAP_VALUES ? located : indexedComponent(srcContainer, located),
      refusalPositions(direction)
    );
    out.println("    return out;");
    out.println("  }");
  }

  /**
   * Why the first of the two container types that nothing a rebuild can build is an instance of is
   * refused, or null when both have a class to build. That is asked of the shared allocation rules
   * before anything else, because whichever route a container takes it allocates a class that has
   * to be the declared type: an interface or abstract type the table does not name is built as its
   * family default, which has the right shape and need not be that type.
   */
  private String firstUnassignableContainer(
    final TypeMirror srcContainer,
    final TypeMirror tgtContainer,
    final FieldPlan.Kind kind,
    final String bridgePkg
  ) {
    for (final var container : List.of(srcContainer, tgtContainer)) {
      // A declared type nothing allocatable is an instance of may still be reachable through its
      // own builder, which is the route the reflective path takes for exactly this shape. The test
      // is the allocator's own, so a gate never refuses a container the emitter would have built.
      if (builderAllocExpr(container, kind, bridgePkg) != null) continue;
      if (allocation.implementationFor(container, family(kind)) instanceof Allocation.Refuse refuse) {
        return refuse.reason();
      }
    }
    return null;
  }

  /**
   * The declared container's own qualified name when it can be reached through a static {@code
   * builder()}, or null when it cannot.
   *
   * <p>The reflective path binds this pair, so what has to hold is that the builder actually
   * produces the declared type. A {@code build()} returning something else fails its cast on the
   * first conversion, and emitting a call to it would move that failure into generated code.
   */
  private String builderRouteFor(final TypeMirror container, final String bridgePkg) {
    if (container.getKind() != TypeKind.DECLARED) return null;
    final var el = (TypeElement) ((DeclaredType) container).asElement();
    final var factory = staticBuilderMethod(el);
    if (factory == null || factory.getReturnType().getKind() != TypeKind.DECLARED) return null;
    final var builderEl = (TypeElement) ((DeclaredType) factory.getReturnType()).asElement();
    // The call lands in the bridge's package, which need not be the builder's, and a method on a
    // class that package cannot name is inaccessible however public the method itself is.
    if (!nameableFrom(builderEl, bridgePkg)) return null;
    final var types = processingEnv.getTypeUtils();
    // All members, not the declared ones: build() may be inherited from a shared builder base, and
    // it produces the same value wherever it is written.
    for (final var m : ElementFilter.methodsIn(processingEnv.getElementUtils().getAllMembers(builderEl))) {
      if (m.getModifiers().contains(Modifier.STATIC) || !m.getModifiers().contains(Modifier.PUBLIC)) continue;
      if (!m.getParameters().isEmpty() || !m.getSimpleName().contentEquals("build")) continue;
      if (types.isAssignable(types.erasure(m.getReturnType()), types.erasure(container))) {
        return el.getQualifiedName().toString();
      }
    }
    return null;
  }

  /**
   * The first of two containers held inside a field's type whose class the bridge's package cannot
   * name, or null when it can name both. The nested element class writes each container's type as a
   * parameter and a return type, so its erasure has to be nameable whatever the allocation. The
   * allocation then adds nothing to ask: it writes that same class, casts a builder's result to it,
   * or writes a public {@code java.base} default standing in for an interface. A field's own type
   * is asked before any plan is made, which is why this is reached only for the containers inside
   * it.
   */
  private String firstUnnameableContainer(
    final TypeMirror srcContainer,
    final TypeMirror tgtContainer,
    final String bridgePkg
  ) {
    for (final var container : List.of(srcContainer, tgtContainer)) {
      final var hidden = unnameableErasure(container, bridgePkg);
      if (hidden != null) return hidden.getQualifiedName().toString();
    }
    return null;
  }

  private static String unnameableContainerMessage(
    final TypeElement source,
    final TypeElement target,
    final String fieldName,
    final String container,
    final String bridgePkg
  ) {
    return (
      "@Bridge " +
      source.getSimpleName() +
      " -> " +
      target.getSimpleName() +
      ": field '" +
      fieldName +
      "' container type '" +
      container +
      "' cannot be named from " +
      packagePhrase(bridgePkg) +
      ", where the bridge is generated — the helper converting it writes that type. Make it and" +
      " every class enclosing it public, or convert this field through a via(...) row."
    );
  }

  /**
   * Why the first of the two containers the bridge cannot build is refused, or null when it can
   * build both. The shared allocation rules decide, for a rebuild emitted into {@code bridgePkg}:
   * the class they name has to have a no-argument constructor that package can call. A container
   * whose builder makes it needs no constructor of its own, which is the point of hiding one.
   */
  private String firstNonAllocatableContainer(
    final TypeMirror srcContainer,
    final TypeMirror tgtContainer,
    final FieldPlan.Kind kind,
    final String bridgePkg
  ) {
    for (final var container : List.of(srcContainer, tgtContainer)) {
      if (builderAllocExpr(container, kind, bridgePkg) != null) continue;
      if (allocationOf(container, kind, bridgePkg) instanceof Allocation.Refuse refuse) return refuse.reason();
    }
    return null;
  }

  /**
   * The constructor argument that carries a sorted container's ordering across the rebuild, or
   * empty when the shared rules decide the rebuilt container takes none.
   */
  private String orderingArg(
    final FieldPlan.Kind kind,
    final TypeMirror tgtContainer,
    final String implFqn,
    final boolean elementsPreserved
  ) {
    if (!(ordering(kind, tgtContainer, implFqn, elementsPreserved) instanceof Ordering.Carry<TypeMirror>)) return "";
    // A container used raw names no type for the local to be declared over, so the local is a raw
    // comparator, which the constructor the shared rules found takes as it is.
    if (usedRaw(tgtContainer)) return ORDERING_LOCAL;
    // The argument and the local holding it are decided by the same questions, so a rebuild can
    // never name a local the line above it had no type to declare.
    return comparatorTypeArg(kind, tgtContainer) == null ? "" : ORDERING_LOCAL;
  }

  /**
   * How the rebuilt container is told the order its source kept, as the shared rules decide it for
   * the reflective path too.
   */
  private Ordering<TypeMirror> ordering(
    final FieldPlan.Kind kind,
    final TypeMirror tgtContainer,
    final String implFqn,
    final boolean elementsPreserved
  ) {
    final var implEl = processingEnv.getElementUtils().getTypeElement(implFqn);
    if (implEl == null) return new Ordering.None<>();
    final var family = switch (kind) {
      case SET -> ContainerView.Kind.SET;
      case MAP_VALUES -> ContainerView.Kind.MAP_VALUES;
      default -> ContainerView.Kind.LIST;
    };
    return rules.orderingFor(tgtContainer, implEl.asType(), family, elementsPreserved);
  }

  /**
   * The type a comparator over this container would order: a map's key type, a set's element type.
   *
   * <p>Read from the target's view as the plain container rather than from the implementation
   * class, because a generic implementation's own view answers with its type parameter and the
   * field is what fixed that parameter. A container used raw has none to read, and answers null.
   */
  private String comparatorTypeArg(final FieldPlan.Kind kind, final TypeMirror tgtContainer) {
    final var own = comparatorTypeMirror(kind, tgtContainer);
    return own == null ? null : own.toString();
  }

  /** The same type as a mirror, for the two questions asked of a constructor's parameter. */
  private TypeMirror comparatorTypeMirror(final FieldPlan.Kind kind, final TypeMirror tgtContainer) {
    final var iface = kind == FieldPlan.Kind.MAP_VALUES ? "java.util.Map" : "java.util.Set";
    final var args = containerViewArgs(tgtContainer, iface);
    return args.isEmpty() ? null : instantiable(args.getFirst());
  }

  /**
   * The local the comparator is read into, named once so the read and the two uses cannot drift
   * apart. A container's {@code comparator()} is not always a field read — a lazily initialised
   * sorted collection resolves on the call — so the null test and the constructor argument have to
   * be the same read rather than two.
   */
  private static final String ORDERING_LOCAL = "__cmp";

  /** Whether the class being allocated keeps its elements, or a map's keys, in an order. */
  private boolean keepsOrder(final String implFqn, final FieldPlan.Kind kind) {
    final var implEl = processingEnv.getElementUtils().getTypeElement(implFqn);
    if (implEl == null) return false;
    if (kind == FieldPlan.Kind.MAP_VALUES) return assignableToRaw(implEl.asType(), "java.util.SortedMap");
    return kind == FieldPlan.Kind.SET && assignableToRaw(implEl.asType(), "java.util.SortedSet");
  }

  /**
   * The check a rebuild has to make before it loses an order, or empty when it has none to make:
   * the refusal the shared rules decide, raised when the source turns out to be ordered by a
   * comparator. Natural ordering carries over untouched, which is why the test is on the comparator
   * rather than on sortedness.
   *
   * <p>The test is on the value rather than the declared type, because a field declared as a plain
   * {@code Set} can hold a sorted one. That is what the reflective path checks, and the two are
   * meant to accept the same programs.
   */
  private String orderingGuard(
    final FieldPlan.Kind kind,
    final boolean elementsPreserved,
    final TypeMirror tgtContainer,
    final String implFqn
  ) {
    if (!(ordering(kind, tgtContainer, implFqn, elementsPreserved) instanceof Ordering.Refuse<TypeMirror> refuse)) {
      return "";
    }
    final var family = kind == FieldPlan.Kind.MAP_VALUES ? "java.util.SortedMap<?, ?>" : "java.util.SortedSet<?>";
    return (
      "    if (src instanceof " +
      family +
      " __ordered && __ordered.comparator() != null) throw new IllegalStateException(\"" +
      escapeJavaString(refuse.reason()) +
      "\");"
    );
  }

  /**
   * Writes whichever line the ordering needs above the allocation: the refusal where the rebuilt
   * container keeps an order it cannot be told, the comparator read where it can be, and nothing
   * where it keeps none. Every rebuild whose output can keep an order emits through here, so the
   * choice is made once rather than once per call site.
   */
  private void emitOrderingPrelude(
    final PrintWriter out,
    final FieldPlan.Kind kind,
    final boolean elementsPreserved,
    final TypeMirror tgtContainer,
    final String implFqn,
    final TypeMirror srcContainer
  ) {
    final var guard = orderingGuard(kind, elementsPreserved, tgtContainer, implFqn);
    if (!guard.isEmpty()) {
      out.println(guard);
      return;
    }
    final var local = orderingLocal(kind, elementsPreserved, tgtContainer, implFqn, srcContainer);
    if (!local.isEmpty()) out.println(local);
  }

  /**
   * Reads the source's comparator into a local, once, for the allocation below to use twice.
   *
   * <p>The read is a pattern test rather than a call, because the declared source type need not
   * have a {@code comparator()} to call: what decides is the value, and a field written as a plain
   * {@code Map} can hold one that is ordered. The pattern names the type argument the declaration
   * already carries, so the comparator comes back typed for the constructor and nothing is cast.
   *
   * <p>Where either side is a generic class used raw, no pattern can name a type argument: a raw
   * source cannot be tested against a parameterized type, and a raw target has none to give. The
   * local is then a raw comparator, which any comparator constructor accepts.
   */
  private String orderingLocal(
    final FieldPlan.Kind kind,
    final boolean elementsPreserved,
    final TypeMirror tgtContainer,
    final String implFqn,
    final TypeMirror srcContainer
  ) {
    if (orderingArg(kind, tgtContainer, implFqn, elementsPreserved).isEmpty()) return "";
    final var family = kind == FieldPlan.Kind.MAP_VALUES ? "java.util.SortedMap<?, ?>" : "java.util.SortedSet<?>";
    if (usedRaw(tgtContainer) || usedRaw(srcContainer)) {
      // Raw, like a container it orders; the helper writing it suppresses the raw-type warning.
      return (
        "    final java.util.Comparator " +
        ORDERING_LOCAL +
        " = src instanceof " +
        family +
        " __ordered ? __ordered.comparator() : null;"
      );
    }
    final var typeArg = comparatorTypeArg(kind, tgtContainer);
    // Not a behavioural guard: a container with no readable arguments is refused while the pair is
    // paired, before anything asks about ordering. It is here so this answers null exactly where
    // orderingArg answers empty, which is what keeps the local and the argument in step.
    if (typeArg == null) return "";
    final var iface = kind == FieldPlan.Kind.MAP_VALUES ? "java.util.Map" : "java.util.Set";
    if (containerViewArgs(tgtContainer, iface).getFirst() instanceof WildcardType) {
      // The source's elements are a capture of the wildcard, so no pattern names their type and the
      // comparator comes back over that capture. The allocation orders the wildcard's bound, which
      // every captured element is, so the comparator is narrowed to it once, here.
      final var wide = "java.util.Comparator<? super " + typeArg + ">";
      return (
        "    @SuppressWarnings(\"unchecked\")\n    final " +
        wide +
        " " +
        ORDERING_LOCAL +
        " = src instanceof " +
        family +
        " __ordered ? (" +
        wide +
        ") __ordered.comparator() : null;"
      );
    }
    final var pattern =
      kind == FieldPlan.Kind.MAP_VALUES
        ? "java.util.SortedMap<" + typeArg + ", ?>"
        : "java.util.SortedSet<" + typeArg + ">";
    final var read = "src instanceof " + pattern + " __ordered ? __ordered.comparator() : null;";
    final var param = (
      (Ordering.Carry<TypeMirror>) ordering(kind, tgtContainer, implFqn, elementsPreserved)
    ).parameter();
    final var own = comparatorTypeMirror(kind, tgtContainer);
    if (own == null || acceptsWideComparator(param, own)) {
      return "    final java.util.Comparator<? super " + typeArg + "> " + ORDERING_LOCAL + " = " + read;
    }
    // A parameter naming the type exactly cannot hold a comparator over a supertype of it, so the
    // narrowing the constructor asked for is written out. It is sound for the reason the reflective
    // path is sound: the value came off a container ordered by that very type, and that path binds
    // this constructor by erasure and hands the comparator over with no check at all.
    return (
      "    @SuppressWarnings(\"unchecked\")\n    final " +
      param +
      " " +
      ORDERING_LOCAL +
      " = (" +
      param +
      ") (" +
      read.substring(0, read.length() - 1) +
      ");"
    );
  }

  /**
   * Whether a comparator over any supertype of the container's own type fits this parameter. The
   * read produces one of those, since the value is reached through a wildcarded pattern.
   */
  private boolean acceptsWideComparator(final TypeMirror param, final TypeMirror own) {
    final var types = processingEnv.getTypeUtils();
    final var comparator = processingEnv.getElementUtils().getTypeElement("java.util.Comparator");
    if (comparator == null) return true;
    return types.isAssignable(types.getDeclaredType(comparator, types.getWildcardType(null, own)), param);
  }

  /**
   * The allocation expression for a container reached through its own {@code builder()}, or null
   * when there is no such route.
   *
   * <p>One shape covers every builder. A {@code builder()} that takes type parameters infers them
   * from the cast's target; one that does not returns whatever it returns and the cast narrows it.
   *
   * <p>The cast is unchecked by construction: a builder that hands back a wider type is exactly the
   * shape this route exists for. What keeps it honest is the probe, which admits a builder only
   * when its {@code build()} produces the declared type.
   */
  private String builderAllocExpr(final TypeMirror container, final FieldPlan.Kind kind, final String bridgePkg) {
    if (!needsBuilderRoute(container, kind, bridgePkg)) return null;
    // A container allocated by its builder carries whatever ordering build() chose, which nothing
    // here can pass a comparator to. A declared type promising an order would keep the promise only
    // by luck, so the route is not offered and the pairing is refused by name instead.
    if (promisesOrdering(container)) return null;
    final var route = builderRouteFor(container, bridgePkg);
    // Through Object, because two parameterizations of one type are unrelated: a build() declared
    // to return Buildable<Object> cannot be cast straight to Buildable<E>, and the raw type would
    // trade the unchecked warning for a rawtypes one.
    return route == null ? null : "(" + container + ") (Object) " + route + ".builder().build()";
  }

  /**
   * Whether the ordinary allocation is unavailable for this container, which is the only condition
   * under which its builder should be called.
   *
   * <p>A builder is a way to reach a type that cannot be constructed, not a better way to reach one
   * that can. A container the shared allocation rules can allocate is built and sized from the
   * source in one step; routing such a type through its builder instead drops that sizing and
   * adopts whatever {@code build()} chose to return, for a type whose allocation was never in
   * question.
   */
  private boolean needsBuilderRoute(final TypeMirror container, final FieldPlan.Kind kind, final String bridgePkg) {
    return (
      container.getKind() == TypeKind.DECLARED && allocationOf(container, kind, bridgePkg) instanceof Allocation.Refuse
    );
  }

  /**
   * Whether the declared container's type promises an iteration order, which is the contract a
   * comparator carries and an allocation that takes no comparator cannot reproduce.
   */
  private boolean promisesOrdering(final TypeMirror container) {
    final var types = processingEnv.getTypeUtils();
    for (final var fqn : List.of("java.util.SortedSet", "java.util.SortedMap")) {
      final var el = processingEnv.getElementUtils().getTypeElement(fqn);
      if (el != null && types.isAssignable(types.erasure(container), types.erasure(el.asType()))) return true;
    }
    return false;
  }

  /**
   * The declaration of a helper's output container: its own builder where the ordinary allocation
   * is unavailable, and the sized allocation otherwise. All three helpers fill their output the
   * same way, so the route is decided here once and the declaration comes back whole — the
   * suppression the builder cast needs can then never be attached to a different allocation than
   * the one it was decided for.
   */
  private String helperOutDeclaration(
    final TypeMirror tgtContainer,
    final FieldPlan.Kind kind,
    final boolean elementsPreserved,
    final String bridgePkg
  ) {
    final var viaBuilder = builderAllocExpr(tgtContainer, kind, bridgePkg);
    if (viaBuilder != null) return outDeclaration(viaBuilder, true);
    final var implFqn = concreteImplFqn(tgtContainer, kind);
    final var arguments = allocTypeArguments(tgtContainer, kind);
    if (arguments.stream().anyMatch(Objects::isNull)) {
      return rawTypedOutDeclaration(
        tgtContainer,
        sizedAlloc(tgtContainer, kind, implFqn, "", orderingArg(kind, tgtContainer, implFqn, elementsPreserved))
      );
    }
    final var typeArgs = typeArgumentClause(
      implFqn,
      arguments.stream().map(String::valueOf).collect(Collectors.joining(", "))
    );
    return outDeclaration(
      sizedAlloc(tgtContainer, kind, implFqn, typeArgs, orderingArg(kind, tgtContainer, implFqn, elementsPreserved)),
      false
    );
  }

  /**
   * The same decision for the self-contained helper, whose elements pass through rather than being
   * converted one at a time.
   */
  private String rawOutDeclaration(
    final TypeMirror container,
    final FieldPlan.Kind kind,
    final boolean elementsPreserved,
    final String bridgePkg
  ) {
    final var viaBuilder = builderAllocExpr(container, kind, bridgePkg);
    if (viaBuilder != null) return outDeclaration(viaBuilder, true);
    final var implFqn = concreteImplFqn(container, kind);
    if (
      container instanceof DeclaredType declared &&
      !declared.getTypeArguments().isEmpty() &&
      allocTypeArguments(container, kind).stream().anyMatch(Objects::isNull)
    ) {
      return rawTypedOutDeclaration(
        container,
        sizedAlloc(container, kind, implFqn, "", orderingArg(kind, container, implFqn, elementsPreserved))
      );
    }
    return outDeclaration(rawAllocExpr(container, kind, elementsPreserved), false);
  }

  /**
   * The declaration for an output whose type arguments cannot be written after {@code new}: a
   * wildcard standing for a type parameter whose bound names a type variable, as {@code T extends
   * Comparable<T>} does, or that has several bounds. The class is allocated raw into a local
   * declared as the field's own type, which every element the helper adds already fits, and the
   * unchecked conversion that takes is suppressed on that one declaration.
   */
  private static String rawTypedOutDeclaration(final TypeMirror declared, final String alloc) {
    return "    @SuppressWarnings({\"unchecked\", \"rawtypes\"}) final " + declared + " out = " + alloc + ";";
  }

  /**
   * The output container's declaration. Reaching a declared type through its builder means casting
   * what {@code build()} hands back, which is unchecked by construction: the probe admits a builder
   * only when its {@code build()} produces that type, and the compiler cannot see that check. The
   * suppression rides the declaration so a consumer compiling with {@code -Werror} is not failed by
   * code they did not write; every other route allocates its own type and needs none.
   */
  private String outDeclaration(final String alloc, final boolean viaBuilder) {
    final var suppression = viaBuilder ? "@SuppressWarnings(\"unchecked\") " : "";
    return "    " + suppression + "final var out = " + alloc + ";";
  }

  /**
   * The allocation expression for a raw-container output: the target's concrete class (the subtype
   * itself when instantiable, else the interface's default impl), with a diamond only when that
   * class is generic. A non-generic subtype ({@code class ImageUrls extends ArrayList<ImageUrl>})
   * takes no type arguments; the default impl for a generic interface field takes the field's
   * element args.
   *
   * <p>Only the JDK default impls are sized from the source. Java does not inherit constructors, so
   * a subtype declaring nothing but its implicit no-arg one has no sized constructor to call, and a
   * subtype that declares an {@code (int)} constructor gives the argument whatever meaning it chose
   * — a page number reads exactly like a capacity from here. Filling such a subtype through {@code
   * addAll} or {@code putAll} still lets the JDK size it in one step where those methods presize.
   */
  private String rawAllocExpr(final TypeMirror container, final FieldPlan.Kind kind, final boolean elementsPreserved) {
    final var implFqn = concreteImplFqn(container, kind);
    final var implEl = processingEnv.getElementUtils().getTypeElement(implFqn);
    final var generic = implEl != null && !implEl.getTypeParameters().isEmpty();
    if (!generic) {
      // A type that declares no parameters still keeps whatever order its declaration promises, so
      // it is allocated the same way, only without the arguments it has nowhere to put.
      final var ordering = orderingArg(kind, container, implFqn, elementsPreserved);
      return ordering.isEmpty()
        ? "new " + implFqn + "()"
        : ordering + " == null ? new " + implFqn + "() : new " + implFqn + "(" + ordering + ")";
    }
    final var args = allocTypeArguments(container, kind)
      .stream()
      .map(String::valueOf)
      .collect(Collectors.joining(", "));
    return sizedAlloc(
      container,
      kind,
      implFqn,
      "<" + args + ">",
      orderingArg(kind, container, implFqn, elementsPreserved)
    );
  }

  /**
   * The type arguments to write into an allocation, key first where there is one.
   *
   * <p>They are the arguments of the class being allocated. Where that class is the declared type
   * itself, they are the declared type's own, which for a subtype need not be its container view's:
   * {@code class Tagged<Tag, E> extends ArrayList<E>} takes two. Where it is a default
   * implementation standing in for an interface, they come from the container view, which the
   * shared spec answers for every container that reaches here.
   */
  private List<TypeMirror> allocTypeArguments(final TypeMirror container, final FieldPlan.Kind kind) {
    if (
      container instanceof DeclaredType declared &&
      ((TypeElement) declared.asElement()).getQualifiedName().contentEquals(concreteImplFqn(container, kind))
    ) {
      final var arguments = declared.getTypeArguments();
      final var parameters = ((TypeElement) declared.asElement()).getTypeParameters();
      final var instantiated = new ArrayList<TypeMirror>();
      for (int i = 0; i < arguments.size(); i++) instantiated.add(instantiable(arguments.get(i), parameters.get(i)));
      return instantiated;
    }
    final var view = rules.containerViewOf(container);
    // An interface used raw names no element type to write, so its default implementation is
    // allocated with the diamond and holds whatever it is given.
    if (view == null) return List.of();
    return kind == FieldPlan.Kind.MAP_VALUES
      ? List.of(instantiable(view.keyType()), instantiable(view.elementType()))
      : List.of(instantiable(view.elementType()));
  }

  /**
   * A type argument that can be written after {@code new}, which a wildcard cannot. A wildcard is
   * replaced by its upper bound, or {@code Object} where it has none: a container of that type
   * accepts every element the wildcard admits, which is what filling it from the source needs, and
   * it is assignable to the wildcard-typed field it is returned as. A lower bound gives no element
   * type the source's elements are known to be, so it allocates over {@code Object} too.
   */
  private TypeMirror instantiable(final TypeMirror argument) {
    if (!(argument instanceof WildcardType wildcard)) return argument;
    final var upper = wildcard.getExtendsBound();
    return upper != null ? upper : processingEnv.getElementUtils().getTypeElement("java.lang.Object").asType();
  }

  /**
   * The same for an argument of a class's own parameter, which may declare a bound. A wildcard then
   * allocates over its upper bound where that fits the parameter's bound, and over the parameter's
   * bound where it gives none. Null where no type can be written: a parameter with several bounds,
   * one whose bound names a type variable, as {@code T extends Comparable<T>} does, or an upper
   * bound the parameter's bound does not admit.
   */
  private TypeMirror instantiable(final TypeMirror argument, final TypeParameterElement parameter) {
    if (!(argument instanceof WildcardType wildcard)) return argument;
    final var bounds = parameter.getBounds();
    final var bound = bounds.size() == 1 ? bounds.getFirst() : null;
    final var unbounded =
      bound instanceof DeclaredType declared &&
      ((TypeElement) declared.asElement()).getQualifiedName().contentEquals("java.lang.Object");
    if (unbounded) return instantiable(argument);
    if (bound == null || MirrorProps.typeVariableIn(bound)) return null;
    final var upper = wildcard.getExtendsBound();
    if (upper == null) return bound;
    // An upper bound outside the parameter's leaves no type that is both within the bound and
    // assignable to the field, so nothing can be written.
    return processingEnv.getTypeUtils().isAssignable(upper, bound) ? upper : null;
  }

  /**
   * A container helper's signature, taking and returning each side's container exactly as it was
   * declared.
   *
   * <p>The declared type and the container it is viewed as are two different things for a subtype:
   * {@code class Tagged<Tag, E> extends ArrayList<E>} is declared with two arguments and holds
   * elements of its second. Each element is converted through the view, which is where its type is
   * found, and the signature names the declared type, which is the type the field has.
   */
  private static String helperSignature(
    final String name,
    final TypeMirror src,
    final TypeMirror tgt,
    final String pathParameter
  ) {
    return (
      "  private static " +
      declaredContainer(tgt) +
      " " +
      name +
      "(final " +
      declaredContainer(src) +
      " src" +
      pathParameter +
      ") {"
    );
  }

  /** A container type as declared: its raw name and its own type arguments. */
  private static String declaredContainer(final TypeMirror container) {
    final var arguments = ownArguments(container);
    return containerRawFqn(container) + (arguments.isEmpty() ? "" : "<" + arguments + ">");
  }

  /** A container's own type arguments as written, comma-separated, or empty for a raw type. */
  private static String ownArguments(final TypeMirror container) {
    return ((DeclaredType) container).getTypeArguments()
      .stream()
      .map(String::valueOf)
      .collect(Collectors.joining(", "));
  }

  private void emitListHelper(
    final PrintWriter out,
    final String name,
    final TypeMirror srcContainer,
    final TypeMirror tgtContainer,
    final String subBridge,
    final String direction,
    final String bridgePkg
  ) {
    // A chain's class converts forward only, so it has nothing to convert back.
    if (chainLane() && "backward".equals(direction)) return;
    out.println();
    if (
      mentionsRawUse(srcContainer) || mentionsRawUse(tgtContainer) || givesBridgedArguments(srcContainer)
    ) out.println(RAW_SUPPRESSION);
    out.println(helperSignature(name, srcContainer, tgtContainer, pathParameter(subBridge)));
    out.println("    if (src == null) return null;");
    out.println(helperOutDeclaration(tgtContainer, FieldPlan.Kind.LIST, false, bridgePkg));
    final var component = indexedComponent(srcContainer, locatedComponent(subBridge));
    final var refusals = refusalPositions(direction) && indexedComponent(srcContainer, "") != null;
    if (component == null && !refusals) {
      out.println("    for (final var x : src) out.add(" + subCall(subBridge, direction, "x") + ");");
    } else {
      out.println("    var __index = 0;");
      if (refusals) emitReferencesOpen(out, "    ");
      out.println("    for (final var x : src) {");
      if (refusals) emitEntered(out, "      ", "__index");
      out.println("      try {");
      out.println("        out.add(" + subCall(subBridge, direction, "x") + ");");
      emitPositionCatches(out, "      ", component, "__index", refusals);
      out.println("      __index++;");
      out.println("    }");
    }
    out.println("    return out;");
    out.println("  }");
  }

  /**
   * The component a container loop over {@code element}, a nested class of the bridge being
   * planned, names when that element's conversion refuses a value: the built-in conversion's own,
   * found through any container classes between them, or null where the element is converted any
   * other way.
   */
  private String locatedComponent(final String element) {
    final var nested = element == null ? null : nestedElements.get(element);
    if (nested == null) return null;
    return switch (nested.plan().kind()) {
      case CONVERT -> builtInComponents.get(element);
      case LIST, SET, MAP_VALUES, RESHAPE, OPTIONAL -> locatedComponent(nested.plan().subBridgeName());
      default -> null;
    };
  }

  /**
   * {@code component} where {@code container}, the container a loop reads, is a list, whose
   * elements have an index to name, and null otherwise.
   */
  private String indexedComponent(final TypeMirror container, final String component) {
    if (component == null) return null;
    final var types = processingEnv.getTypeUtils();
    final var list = processingEnv.getElementUtils().getTypeElement("java.util.List");
    return types.isSubtype(types.erasure(container), types.erasure(list.asType())) ? component : null;
  }

  /**
   * Closes the {@code try} a container loop converts an element in, with the catch that refuses a
   * value the element's conversion refuses for {@code component} with where the element is, the
   * expression {@code position} gives, as the shared spec writes it.
   */
  private void emitLocatedCatch(
    final PrintWriter out,
    final String indent,
    final String component,
    final String position
  ) {
    emitLocatedCatch(out, indent, component, position, true);
  }

  /**
   * As {@link #emitLocatedCatch(PrintWriter, String, String, String)}, closing the catch where
   * {@code close}.
   */
  private void emitLocatedCatch(
    final PrintWriter out,
    final String indent,
    final String component,
    final String position,
    final boolean close
  ) {
    elementsLocated = true;
    final var marker = "\u0000";
    final var written = PairingMessages.elementPosition(marker);
    final var at = written.indexOf(marker);
    out.println(indent + "} catch (final java.lang.IllegalArgumentException __refused) {");
    out.println(
      indent +
        "  throw __located(__refused, " +
        literal(PairingMessages.notAValueName(component)) +
        ", " +
        literal(written.substring(0, at)) +
        " + " +
        position +
        " + " +
        literal(written.substring(at + marker.length())) +
        ");"
    );
    if (close) out.println(indent + "}");
  }

  /**
   * The bridge's {@code __located} helper: {@code refused} with the element's position after the
   * name it opens with, where it is a refusal of a value read from that name, as {@link
   * PairingMessages#notAValueAt} writes it, keeping its cause; {@code refused} itself otherwise.
   */
  private static void emitLocatedHelper(final PrintWriter out) {
    out.println();
    out.println("  private static java.lang.IllegalArgumentException __located(");
    out.println("    final java.lang.IllegalArgumentException refused,");
    out.println("    final java.lang.String name,");
    out.println("    final java.lang.String position");
    out.println("  ) {");
    out.println("    final var message = refused.getMessage();");
    out.println(
      "    if (message == null || !(message.startsWith(name + \"'\") || message.startsWith(name + \"[\"))) {"
    );
    out.println("      return refused;");
    out.println("    }");
    out.println(
      "    return new java.lang.IllegalArgumentException(name + position + message.substring(name.length())," +
        " refused.getCause());"
    );
    out.println("  }");
  }

  private void emitSetHelper(
    final PrintWriter out,
    final String name,
    final TypeMirror srcContainer,
    final TypeMirror tgtContainer,
    final String subBridge,
    final String direction,
    final String bridgePkg
  ) {
    // A chain's class converts forward only, so it has nothing to convert back.
    if (chainLane() && "backward".equals(direction)) return;
    out.println();
    if (
      mentionsRawUse(srcContainer) || mentionsRawUse(tgtContainer) || givesBridgedArguments(srcContainer)
    ) out.println(RAW_SUPPRESSION);
    out.println(helperSignature(name, srcContainer, tgtContainer, pathParameter(subBridge)));
    out.println("    if (src == null) return null;");
    emitOrderingPrelude(
      out,
      FieldPlan.Kind.SET,
      false,
      tgtContainer,
      concreteImplFqn(tgtContainer, FieldPlan.Kind.SET),
      srcContainer
    );
    out.println(helperOutDeclaration(tgtContainer, FieldPlan.Kind.SET, false, bridgePkg));
    emitFill(
      out,
      tgtContainer,
      srcContainer,
      FieldPlan.Kind.SET,
      subCall(subBridge, direction, "x"),
      indexedComponent(srcContainer, locatedComponent(subBridge)),
      refusalPositions(direction)
    );
    out.println("    return out;");
    out.println("  }");
  }

  /**
   * Fills {@code out} from {@code src}. A collection's elements are each converted by {@code
   * convert}, an expression over {@code x}; a map's values by {@code convert} over {@code
   * e.getValue()}, its keys passing through; and either is copied unchanged when {@code convert} is
   * null. Every helper that fills a set or a map emits through here, so an output that keeps an
   * order is guarded on every route.
   *
   * <p>A sorted output whose elements, or a sorted map whose keys, are not ordered against their
   * own kind can fail on the insert: one that cannot be ordered there raises a cast from inside the
   * container. That cast is turned into the refusal the reflective path gives, word for word,
   * naming the container as declared and the offending element's or key's runtime class. Those
   * ordered against their own kind keep the plain fill, so a cast from inside their own {@code
   * compareTo} propagates as it is, as it does there.
   */
  private void emitFill(
    final PrintWriter out,
    final TypeMirror tgtContainer,
    final TypeMirror srcContainer,
    final FieldPlan.Kind kind,
    final String convert,
    final String component,
    final boolean positions
  ) {
    final var map = kind == FieldPlan.Kind.MAP_VALUES;
    final var refusals = convert != null && positions && (map || indexedComponent(srcContainer, "") != null);
    final var guarded =
      (kind == FieldPlan.Kind.SET || map) &&
      keepsOrder(concreteImplFqn(tgtContainer, kind), kind) &&
      !orderedAgainstItsOwnKind(comparatorTypeMirror(kind, tgtContainer));
    if (!guarded) {
      if (convert == null) {
        out.println(map ? "    out.putAll(src);" : "    out.addAll(src);");
      } else if (component == null && !refusals) {
        out.println(
          map
            ? "    for (final var e : src.entrySet()) out.put(e.getKey(), " + convert + ");"
            : "    for (final var x : src) out.add(" + convert + ");"
        );
      } else if (map) {
        if (refusals) emitReferencesOpen(out, "    ");
        out.println("    for (final var e : src.entrySet()) {");
        if (refusals) emitEntered(out, "      ", "e.getKey()");
        out.println("      try {");
        out.println("        out.put(e.getKey(), " + convert + ");");
        emitPositionCatches(out, "      ", component, "e.getKey()", refusals);
        out.println("    }");
      } else {
        out.println("    var __index = 0;");
        if (refusals) emitReferencesOpen(out, "    ");
        out.println("    for (final var x : src) {");
        if (refusals) emitEntered(out, "      ", "__index");
        out.println("      try {");
        out.println("        out.add(" + convert + ");");
        emitPositionCatches(out, "      ", component, "__index", refusals);
        out.println("      __index++;");
        out.println("    }");
      }
      return;
    }
    final var family = map ? OrderedNouns.MAP : OrderedNouns.SET;
    if (convert != null) {
      emitOrderedInsert(out, tgtContainer, srcContainer, family, "    ", convert, component, refusals);
      return;
    }
    // addAll and putAll keep a sorted container's linear build from a source sorted the same way.
    // Once one has failed, the fill ends in a refusal whatever the source does next: the source is
    // inserted again one at a time, and the first element or key that cannot be ordered is named;
    // a source that does not yield such a one again is refused for the original cast, without a
    // name.
    out.println("    try {");
    out.println(map ? "      out.putAll(src);" : "      out.addAll(src);");
    out.println("    } catch (final ClassCastException __unordered) {");
    out.println("      out.clear();");
    emitOrderedInsert(out, tgtContainer, srcContainer, family, "      ", null, null, false);
    out.println("      throw new IllegalStateException(");
    out.println(
      "        " +
        literal(
          PairingMessages.unorderableInsertHead(binaryNameOf(tgtContainer), map) +
            PairingMessages.unorderableInsertUnnamed(map)
        )
    );
    emitRefusalAdvice(out, family, "        ", "__unordered");
    out.println("    }");
  }

  /** Which of the two sorted families an ordering refusal is about. */
  private enum OrderedNouns {
    SET,
    MAP;

    boolean map() {
      return this == MAP;
    }
  }

  /** The declared container's binary name, which is how the reflective path names it. */
  private String binaryNameOf(final TypeMirror container) {
    final var declared = (TypeElement) ((DeclaredType) container).asElement();
    return processingEnv.getElementUtils().getBinaryName(declared).toString();
  }

  /**
   * The end of an ordering refusal, from the advice through the closing parenthesis, with {@code
   * cause} as the cause. Every refusal of an unorderable element or key ends with these words.
   */
  private static void emitRefusalAdvice(
    final PrintWriter out,
    final OrderedNouns family,
    final String indent,
    final String cause
  ) {
    out.println(indent + "  + " + literal(PairingMessages.unorderableInsertAdvice(family.map())) + ",");
    out.println(indent + cause);
    out.println(indent.substring(2) + ");");
  }

  /** {@code text} as a Java string literal. */
  private static String literal(final String text) {
    return "\"" + escapeJavaString(text) + "\"";
  }

  /**
   * A loop inserting each element of {@code src}, or each entry of a map, into a sorted {@code
   * out}, turning a cast from the insert into the reflective path's refusal. {@code convert} is as
   * for {@link #emitFill}; a converted element or value is converted once into a local and the
   * local is inserted, so a conversion that counts or generates sees each one exactly once, as it
   * does in the unsorted loop.
   */
  private void emitOrderedInsert(
    final PrintWriter out,
    final TypeMirror tgtContainer,
    final TypeMirror srcContainer,
    final OrderedNouns family,
    final String indent,
    final String convert,
    final String component,
    final boolean refusals
  ) {
    final var outRaw = binaryNameOf(tgtContainer);
    final var map = family == OrderedNouns.MAP;
    final var located = convert != null && (component != null || refusals);
    final String ordered;
    if (map) {
      ordered = "__k";
      if (refusals) emitReferencesOpen(out, indent);
      if (usedRaw(srcContainer)) {
        // A map used raw yields its entries as Object. Read through a view naming no types, which
        // a raw map is assignable to without a warning, they come back as entries.
        out.println(indent + "final java.util.Map<?, ?> __entries = src;");
        out.println(indent + "for (final var e : __entries.entrySet()) {");
      } else {
        out.println(indent + "for (final var e : src.entrySet()) {");
      }
      out.println(indent + "  final var __k = e.getKey();");
      if (refusals) emitEntered(out, indent + "  ", "__k");
      if (located) out.println(indent + "  try {");
      out.println(indent + "  final var __v = " + (convert == null ? "e.getValue()" : convert) + ";");
    } else {
      ordered = convert == null ? "x" : "__e";
      if (located) out.println(indent + "var __index = 0;");
      if (refusals) emitReferencesOpen(out, indent);
      out.println(indent + "for (final var x : src) {");
      if (refusals) emitEntered(out, indent + "  ", "__index");
      if (located) out.println(indent + "  try {");
      if (convert != null) out.println(indent + "  final var __e = " + convert + ";");
    }
    out.println(indent + "  try {");
    out.println(indent + (map ? "    out.put(__k, __v);" : "    out.add(" + ordered + ");"));
    out.println(indent + "  } catch (final ClassCastException __cast) {");
    out.println(indent + "    throw new IllegalStateException(");
    out.println(indent + "      " + literal(PairingMessages.unorderableInsertHead(outRaw, map)));
    out.println(indent + "        + " + ordered + ".getClass().getName()");
    // Asked through the class object rather than with instanceof: a value of a final type that is
    // not Comparable makes instanceof a compile error, and casting to Object first is redundant
    // where the value is already Object, as it is in a copy between containers used raw.
    out.println(indent + "        + (Comparable.class.isInstance(" + ordered + ")");
    out.println(indent + "          ? " + literal(PairingMessages.unorderableInsertComparable(true)));
    out.println(indent + "          : " + literal(PairingMessages.unorderableInsertComparable(false)) + ")");
    emitRefusalAdvice(out, family, indent + "      ", "__cast");
    out.println(indent + "  }");
    if (located) {
      emitPositionCatches(out, indent + "  ", component, map ? "__k" : "__index", refusals);
      if (!map) out.println(indent + "  __index++;");
    }
    out.println(indent + "}");
  }

  /**
   * Whether the element loops of a container helper in {@code direction} name the position of an
   * element whose conversion refuses a value: the forward direction of a pair an edit mapper or a
   * chain writes, as the runtime path names it.
   */
  private boolean refusalPositions(final String direction) {
    return planningLocates && "forward".equals(direction);
  }

  /**
   * Closes the {@code try} an element loop converts one element in: a value refused with {@code
   * RefusedValueException} is thrown on at the element's {@code position} where {@code refusals}
   * holds, and a value a built-in conversion refuses for {@code component} is named with it where
   * that is not null.
   */
  private void emitPositionCatches(
    final PrintWriter out,
    final String indent,
    final String component,
    final String position,
    final boolean refusals
  ) {
    final var entered = refusals && planningReferencesOpen;
    if (refusals) {
      out.println(
        indent + "} catch (final io.github.eschizoid.telescope.conversion.RefusedValueException __refusedValue) {"
      );
      out.println(
        indent +
          "  throw io.github.eschizoid.telescope.conversion.ContainerCopy.refusedAt(__refusedValue, " +
          position +
          ");"
      );
      // A chain's refusal of a null into a primitive is named by the element's position too.
      if (component == null && chainLane()) {
        out.println(indent + "} catch (final java.lang.IllegalArgumentException __needed) {");
        out.println(
          indent + "  throw io.github.eschizoid.telescope.conversion.ContainerCopy.at(__needed, " + position + ");"
        );
      }
    }
    if (component != null) emitLocatedCatch(out, indent, component, position, !entered);
    if (entered) {
      out.println(indent + "} finally {");
      out.println(indent + "  if (__made != null) __made.leave();");
      out.println(indent + "}");
    } else if (component == null) out.println(indent + "}");
  }

  /**
   * Writes, before an element loop naming the position of a refused element, the references of the
   * edit converting, which the loop enters each element's position in.
   */
  private void emitReferencesOpen(final PrintWriter out, final String indent) {
    if (!planningReferencesOpen) return;
    out.println(indent + "final var __made = io.github.eschizoid.telescope.conversion.ContainerCopy.referencesOpen();");
  }

  /** Writes, before the {@code try} converting one element, its entry at {@code position}. */
  private void emitEntered(final PrintWriter out, final String indent, final String position) {
    if (!planningReferencesOpen) return;
    out.println(indent + "if (__made != null) __made.enter(" + position + ");");
  }

  /**
   * Whether elements of this type declare themselves comparable with things of their own kind, the
   * reflective path's test for a cast escaping a sorted insert being the element's own fault rather
   * than an ordering problem. Such an element's cast is left to propagate, as it does there.
   *
   * <p>The walk is the reflective path's: the first parameterized {@code Comparable} among the
   * supertypes answers, a type variable in it is read through the arguments passed on the way up,
   * and a raw one is followed like any other type. It starts from the erasure of the declared
   * element type because the reflective path starts from a runtime class, which carries no type
   * arguments; so a variable the class itself leaves open answers false on both.
   *
   * <p>The reflective path asks each element's runtime class and this asks the declared element
   * class. The answers differ only for an element whose runtime class is a proper subclass of the
   * declared one, ordered against its own kind while the declared class is not: the subclass
   * declares {@code Comparable} itself, binds a variable the declared class leaves open, or is what
   * the declared class compares against. The generated code then refuses a cast the reflective path
   * lets through, with that cast as the cause. The other way round cannot happen: a subclass
   * inherits its superclass's declaration, and anything a class can be compared with, its
   * subclasses can be too. A final declared class, a record among them, has no such subclass.
   */
  private boolean orderedAgainstItsOwnKind(final TypeMirror element) {
    if (!(element instanceof DeclaredType)) return false;
    final var comparable = processingEnv.getElementUtils().getTypeElement("java.lang.Comparable");
    if (comparable == null) return false;
    final var types = processingEnv.getTypeUtils();
    final var own = types.erasure(element);
    final Deque<TypeMirror> pending = new ArrayDeque<>(List.of(own));
    while (!pending.isEmpty()) {
      final var type = pending.poll();
      if (type instanceof DeclaredType declared && declared.asElement().equals(comparable)) {
        if (declared.getTypeArguments().isEmpty()) continue;
        final var against = declared.getTypeArguments().getFirst();
        return (
          against instanceof DeclaredType target &&
          target.getTypeArguments().isEmpty() &&
          types.isAssignable(own, types.erasure(target))
        );
      }
      pending.addAll(types.directSupertypes(type));
    }
    return false;
  }

  private void emitMapHelper(
    final PrintWriter out,
    final String name,
    final TypeMirror srcContainer,
    final TypeMirror tgtContainer,
    final String subBridge,
    final String direction,
    final String bridgePkg
  ) {
    // A chain's class converts forward only, so it has nothing to convert back.
    if (chainLane() && "backward".equals(direction)) return;
    out.println();
    if (
      mentionsRawUse(srcContainer) || mentionsRawUse(tgtContainer) || givesBridgedArguments(srcContainer)
    ) out.println(RAW_SUPPRESSION);
    out.println(helperSignature(name, srcContainer, tgtContainer, pathParameter(subBridge)));
    out.println("    if (src == null) return null;");
    emitOrderingPrelude(
      out,
      FieldPlan.Kind.MAP_VALUES,
      true,
      tgtContainer,
      concreteImplFqn(tgtContainer, FieldPlan.Kind.MAP_VALUES),
      srcContainer
    );
    out.println(helperOutDeclaration(tgtContainer, FieldPlan.Kind.MAP_VALUES, true, bridgePkg));
    emitFill(
      out,
      tgtContainer,
      srcContainer,
      FieldPlan.Kind.MAP_VALUES,
      subCall(subBridge, direction, "e.getValue()"),
      locatedComponent(subBridge),
      refusalPositions(direction)
    );
    out.println("    return out;");
    out.println("  }");
  }

  /**
   * The first of the two sides that is an abstract class, or {@code null} when both can be
   * constructed. A rebuild calls a constructor and an abstract class has none to call, so the pair
   * is refused here rather than emitted and left for javac to reject inside a file the author never
   * wrote. An interface is handled separately; this is the class case the kind check lets through.
   */
  private static TypeElement firstAbstractSide(final TypeElement source, final TypeElement target) {
    for (final var el : List.of(source, target)) {
      if (el.getKind() == ElementKind.CLASS && el.getModifiers().contains(Modifier.ABSTRACT)) return el;
    }
    return null;
  }

  /** Where a pair's generated bridge is emitted, and the simple name it is emitted under. */
  private record BridgeName(String pkg, String simple) {
    String qualified() {
      return pkg.isEmpty() ? simple : pkg + "." + simple;
    }

    /** The name as written in a file in {@code fromPkg}: simple there, qualified anywhere else. */
    String referencedFrom(final String fromPkg) {
      return pkg.isEmpty() || pkg.equals(fromPkg) ? simple : qualified();
    }
  }

  /**
   * The configuration a {@code @Bridge} declares for {@code pair}, held back or not, or null when
   * no {@code @Bridge} names it. See {@link #bridgeNameOf}.
   */
  private BridgeConfig configOf(final TypePair pair) {
    final var plain = pair.plain();
    return configsByPair.containsKey(plain) ? configsByPair.get(plain) : deferredConfigs.get(plain);
  }

  /**
   * Whether a {@code @Bridge} names {@code pair}, which its bridge says through {@code
   * declaresPair()} so a runtime mapper can tell it from a bridge derived under the same long name.
   */
  private boolean declares(final TypePair pair) {
    return configOf(pair) != null;
  }

  /** The name of each pair below a chain, decided once, by its pair in its chain's lane. */
  private final Map<TypePair, BridgeName> chainNames = new HashMap<>();

  /**
   * The name of a pair below the chain being planned: after the chain's field and the pair, in the
   * package of the class declaring the field where the generated class can read and build both
   * sides from there, and otherwise in the source's package, with the declaring package in the
   * name, so two chains of one name in two packages never share a class. A name another pair of
   * this compilation holds already, as two classes of one simple name in two packages reached by
   * one chain give, takes the first free number after it.
   */
  private BridgeName pairBelowChainName(final TypeElement source, final TypeElement target) {
    final var elements = processingEnv.getElementUtils();
    final var at = lane.lastIndexOf('#');
    final var carrier = elements.getTypeElement(lane.substring(0, at));
    final var owner = lane.substring(lane.lastIndexOf('.', at) + 1, at);
    final var base =
      FieldRows.chainSimpleName(owner, lane.substring(at + 1)) +
      "_" +
      source.getSimpleName() +
      "To" +
      target.getSimpleName() +
      (owned == null ? "" : "_Owned");
    final var sourcePkg = elements.getPackageOf(source).getQualifiedName().toString();
    final var carrierPkg = carrier == null ? sourcePkg : elements.getPackageOf(carrier).getQualifiedName().toString();
    final String pkg;
    final String simple;
    if (carrierPkg.equals(sourcePkg) || (openFromAnywhere(source) && openFromAnywhere(target))) {
      pkg = carrierPkg;
      simple = base;
    } else {
      pkg = sourcePkg;
      simple = carrierPkg.isEmpty() ? base : carrierPkg.replace('.', '_') + "_" + base;
    }
    var name = new BridgeName(pkg, simple);
    for (var n = 2; taken(name.qualified()); n++) name = new BridgeName(pkg, simple + n);
    return name;
  }

  /** Whether a pair below a chain other than the one being named holds {@code qualified}. */
  private boolean taken(final String qualified) {
    for (final var held : chainNames.values()) if (held.qualified().equals(qualified)) return true;
    return bridgeNameOwner.containsKey(qualified);
  }

  /**
   * Whether code in any package can read and build {@code type}: the class, and each class it
   * extends below {@code Object}, is public, every constructor and method it declares is public or
   * private, and every public one names only public types.
   */
  private boolean openFromAnywhere(final TypeElement type) {
    if (!type.getModifiers().contains(Modifier.PUBLIC)) return false;
    for (final var member : type.getEnclosedElements()) {
      if (!(member instanceof ExecutableElement executable)) continue;
      if (executable.getModifiers().contains(Modifier.PRIVATE)) continue;
      if (!executable.getModifiers().contains(Modifier.PUBLIC)) return false;
      if (!typeOpen(executable.getReturnType())) return false;
      for (final var parameter : executable.getParameters()) if (!typeOpen(parameter.asType())) return false;
    }
    final var superclass = type.getSuperclass();
    if (
      superclass instanceof DeclaredType declared &&
      declared.asElement() instanceof TypeElement parent &&
      !parent.getQualifiedName().toString().startsWith("java.")
    ) {
      return openFromAnywhere(parent);
    }
    return true;
  }

  /** Whether {@code type} names only public classes, its type arguments included. */
  private static boolean typeOpen(final TypeMirror type) {
    if (type instanceof ArrayType array) return typeOpen(array.getComponentType());
    if (!(type instanceof DeclaredType declared)) return true;
    for (Element at = declared.asElement(); at instanceof TypeElement each; at = each.getEnclosingElement()) {
      if (!each.getModifiers().contains(Modifier.PUBLIC)) return false;
    }
    for (final var argument : declared.getTypeArguments()) if (!typeOpen(argument)) return false;
    return true;
  }

  /**
   * The name and package of a pair's bridge. This is the only place either is decided: the bridge
   * is written under it and every other bridge refers to it through it, so a reference cannot name
   * a class nothing writes.
   *
   * <ul>
   *   <li>A pair a carrier declares is {@code <Carrier>Bridge}, beside the carrier.
   *   <li>A pair a {@code @Bridge} field declares is {@code <Source>To<Target>Bridge}, beside the
   *       class declaring the field: one declaration per pair keeps it unique there, and renaming
   *       or moving the field within the package leaves it as it is.
   *   <li>A pair its source declares is {@code <Source>Bridge}, beside the source, unless the
   *       source declares more than one target: the short name can belong to only one pair, so then
   *       every one of them takes the long name.
   *   <li>Any other pair, one reached only as a field or element of another, is {@code
   *       <Source>To<Target>Bridge}, beside the source, so it never takes a short name a declared
   *       pair could own.
   * </ul>
   *
   * <p>Whether a pair is declared is read from the configurations parsed off every {@code @Bridge},
   * including those held back for the final round because Lombok has not finished with a side. It
   * is not read from the drain that reaches the pair: one pair can be reached from more than one
   * drain, and from a round other than the one its annotation was read in.
   */
  private BridgeName bridgeNameOf(final TypeElement source, final TypeElement target) {
    final var elements = processingEnv.getElementUtils();
    final var sourceFq = source.getQualifiedName().toString();
    final var pair = lanePair(sourceFq, target.getQualifiedName().toString());
    final var cfg = configOf(pair);
    if (chainLane()) {
      // A chain's own class is named after the field holding it, beside the field's class; a pair
      // below it is named after that field and the pair, beside the source. No @Bridge class takes
      // either name, and no other chain's class does.
      final var carrier =
        cfg == null || cfg.carrierFq() == null || cfg.declaringField() == null
          ? null
          : elements.getTypeElement(cfg.carrierFq());
      if (carrier != null && owned == null) {
        return new BridgeName(
          elements.getPackageOf(carrier).getQualifiedName().toString(),
          FieldRows.chainSimpleName(carrier.getSimpleName().toString(), cfg.declaringField())
        );
      }
      return chainNames.computeIfAbsent(new TypePair(pair.sourceFq(), pair.targetFq(), lane, owned), unused ->
        pairBelowChainName(source, target)
      );
    }
    final var carrierEl = cfg == null || cfg.carrierFq() == null ? null : elements.getTypeElement(cfg.carrierFq());
    if (carrierEl != null) {
      return new BridgeName(
        elements.getPackageOf(carrierEl).getQualifiedName().toString(),
        cfg.declaringField() == null ? carrierEl.getSimpleName() + "Bridge" : FieldRows.bridgeSimpleName(source, target)
      );
    }
    final var pkg = elements.getPackageOf(source).getQualifiedName().toString();
    if (cfg != null && !multiTargetSources.contains(sourceFq)) {
      return new BridgeName(pkg, source.getSimpleName() + "Bridge");
    }
    return new BridgeName(pkg, source.getSimpleName() + "To" + target.getSimpleName() + "Bridge");
  }

  /**
   * Claims {@code name} for the pair, returning whether the pair's bridge should be written now. It
   * should not when the pair already holds the name, because its bridge has been written: the final
   * round's drain starts with nothing seen, so it can reach a pair an earlier drain wrote. It
   * should not either when another pair holds the name. Auto-derived names are built from the two
   * simple names, so two pairs emitting into one package from same-simple-named types land on one
   * name, and the clash is reported against the pair that caused it rather than left to the Filer.
   */
  private boolean claimBridgeName(final BridgeName name, final TypeElement source, final TypeElement target) {
    final var thisPair = new TypePair(
      source.getQualifiedName().toString(),
      target.getQualifiedName().toString(),
      lane,
      owned
    );
    final var nameOwner = bridgeNameOwner.putIfAbsent(name.qualified(), thisPair);
    if (nameOwner == null) return true;
    if (nameOwner.equals(thisPair)) return false;
    // A clash a @Bridge field takes part in is reported on that field, this pair's first, whichever
    // of the two claimed the name first.
    final var thisField = fieldKeyOf(thisPair);
    final var fieldKey = thisField != null ? thisField : fieldKeyOf(nameOwner);
    final var previous = fieldOrigin;
    fieldOrigin = fieldKey;
    try {
      error(
        source,
        "@Bridge: the generated bridge name " +
          name.qualified() +
          " is claimed by two different type pairs — " +
          nameOwner.sourceFq() +
          " -> " +
          nameOwner.targetFq() +
          " and " +
          thisPair.sourceFq() +
          " -> " +
          thisPair.targetFq() +
          (fieldKey != null
            ? ". A field's bridge is named after its pair's simple names, in its class's package; declare one" +
              " of the two in a class of another package, or rename a type."
            : ". Auto-derived names use the simple names, so types sharing a simple name across" +
              " packages collide. Declare an explicit @Bridge on one of the pairs, or rename a" +
              " type.")
      );
    } finally {
      fieldOrigin = previous;
    }
    return false;
  }

  /** The {@code @Bridge} field declaring {@code pair}, as {@code Carrier#FIELD}, or null. */
  private String fieldKeyOf(final TypePair pair) {
    final var cfg = configOf(pair);
    return cfg == null || cfg.declaringField() == null ? null : cfg.carrierFq() + "#" + cfg.declaringField();
  }

  /**
   * Records that the source property {@code sourceProperty} of the pair of {@code source} and
   * {@code target} being planned converts through the edit mapper a {@code @Bridge} field declares
   * for {@code subPair}, where one does, and refuses one declared where the runtime would not look:
   * outside the class of the owner's edit mapper and the pair's own two classes. Answers whether
   * planning goes on.
   */
  private boolean noteElementsThrough(
    final TypeElement source,
    final TypeElement target,
    final String sourceProperty,
    final TypePair subPair
  ) {
    if (planningOwner != null) editOwners.putIfAbsent(subPair, planningOwner);
    final var sub = configOf(subPair);
    if (sub == null || !sub.edits() || sub.declaringField() == null || sub.carrierFq() == null) return true;
    final var carrier = processingEnv.getElementUtils().getTypeElement(sub.carrierFq());
    if (carrier == null) return true;
    final var element = carrier.getSimpleName() + "." + sub.declaringField();
    final var reached =
      planningOwner == null ||
      sub.carrierFq().equals(planningOwner[0]) ||
      sub.carrierFq().equals(subPair.sourceFq()) ||
      sub.carrierFq().equals(subPair.targetFq());
    if (!reached) {
      final var ownerCarrier = processingEnv.getElementUtils().getTypeElement(planningOwner[0]);
      error(
        source,
        PairingMessages.editElementMapperUnreached(
          source.getSimpleName().toString(),
          target.getSimpleName().toString(),
          sourceProperty,
          (ownerCarrier == null ? planningOwner[0] : ownerCarrier.getSimpleName()) + "." + planningOwner[1],
          element
        )
      );
      return false;
    }
    elementsThrough.putIfAbsent(sourceProperty, element);
    return true;
  }

  /**
   * The reading of each property of {@code source} that has the name of an identifier property of
   * {@code target}, or of one the persistence mapping generates, from a source element held as
   * {@code __s}: what a merge by identifier matches the element by where no conversion writes the
   * identifier, and pairs a sent element with the converted one carrying the identifier where one
   * does.
   */
  private Map<String, String> sentValues(final TypeElement source, final TypeElement target) {
    final var values = new LinkedHashMap<String, String>();
    final var sourceFields = fieldsOf(source);
    final var names = new LinkedHashSet<>(mirrorLinks().identifiers(target));
    names.addAll(mirrorLinks().generated(target));
    for (final var name : names) {
      if (hasField(sourceFields, name)) values.put(name, readExpr(source, "__s", fieldByName(sourceFields, name)));
    }
    return values;
  }

  /**
   * The name a parent bridge in {@code parentPkg} calls a sub-bridge by. Auto-derived names are
   * built from the two simple names, so two sub-pairs whose types share simple names across
   * packages derive the same one, and a parent referencing both by simple name cannot resolve
   * either. Qualifying every sub-bridge outside the parent's own package removes the ambiguity at
   * the reference rather than at the name: the emitted expression names exactly one class, and the
   * file needs no import for it. No generated file imports a generated bridge.
   */
  private String subBridgeReference(final TypeElement subSource, final TypeElement subTarget, final String parentPkg) {
    return bridgeNameOf(subSource, subTarget).referencedFrom(parentPkg);
  }

  /**
   * As {@link #subBridgeReference(TypeElement, TypeElement, String)}, for the pair in {@code
   * subLane}, reached as the elements of a collection whose owner fills {@code subOwned}, or any
   * other way where it is null.
   */
  private String subBridgeReference(
    final TypeElement subSource,
    final TypeElement subTarget,
    final String parentPkg,
    final String subLane,
    final String subOwned
  ) {
    final var previousLane = lane;
    final var previousOwned = owned;
    lane = subLane;
    owned = subOwned;
    try {
      return subBridgeReference(subSource, subTarget, parentPkg);
    } finally {
      lane = previousLane;
      owned = previousOwned;
    }
  }

  /**
   * Emit a {@code <Carrier>BridgeProvider implements BridgeProvider} sibling next to the carrier
   * bridge and record it for the {@code META-INF/services} registration written in {@link
   * #writeBridgeServices()}. This is what makes a carrier-form bridge discoverable at runtime: it
   * lives in the carrier's package, so the source-keyed name probe can't find it, but the provider
   * lets {@code mapperForward} look it up by {@code (source, target)} through {@link
   * java.util.ServiceLoader}. The public class has an implicit no-arg constructor for {@code
   * ServiceLoader}; the source, the target and the carrier are imported and named by their simple
   * names, but for one whose simple name another of the three shares, as a source and a target in
   * two packages may, which is named in full. {@code intoNames} are the target properties the
   * bridge writes, which a field-declared mapper's {@code into} updates; a derived getter the
   * bridge leaves out is not among them. {@code writesInto} says the bridge has an {@code into} of
   * its own, which that mapper's {@code into} then calls, and {@code writesEdits} that an edit
   * mapper's bridge writes each of its operations itself.
   */
  private void emitBridgeProvider(
    final TypeElement source,
    final TypeElement target,
    final String bridgeName,
    final String pkg,
    final BridgeConfig cfg,
    final List<String> intoNames,
    final boolean writesInto,
    final boolean writesEdits
  ) {
    final var providerName = bridgeName + "Provider";
    final var carrier =
      cfg.declaringField() == null ? null : processingEnv.getElementUtils().getTypeElement(cfg.carrierFq());
    final var qualifiedProvider = pkg.isEmpty() ? providerName : pkg + "." + providerName;
    final var imports = new TreeSet<String>();
    imports.add("io.github.eschizoid.telescope.conversion.BridgeProvider");
    final var named = carrier == null ? List.of(source, target) : List.of(source, target, carrier);
    final var sourceRef = providerRef(imports, source, named, pkg);
    final var targetRef = providerRef(imports, target, named, pkg);
    final var carrierRef = carrier == null ? null : providerRef(imports, carrier, named, pkg);
    if (carrier != null) imports.add("java.util.List");
    {
      final var text = new StringWriter();
      try (final var out = new PrintWriter(text)) {
        if (!pkg.isEmpty()) {
          out.println("package " + pkg + ";");
          out.println();
        }
        for (final var imp : imports) out.println("import " + imp + ";");
        out.println();
        out.println(
          "/** Generated by telescope-codegen — registers " + bridgeName + " for runtime @Bridge discovery. */"
        );
        out.println("public final class " + providerName + " implements BridgeProvider {");
        out.println();
        out.println("  @Override");
        out.println("  public Class<?> sourceType() {");
        out.println("    return " + sourceRef + ".class;");
        out.println("  }");
        out.println();
        out.println("  @Override");
        out.println("  public Class<?> targetType() {");
        out.println("    return " + targetRef + ".class;");
        out.println("  }");
        out.println();
        if (carrier != null) {
          out.println("  @Override");
          out.println("  public Class<?> declaringType() {");
          out.println("    return " + carrierRef + ".class;");
          out.println("  }");
          out.println();
          out.println("  @Override");
          out.println("  public List<String> rowKinds() {");
          out.println("    return List.of(" + quotedList(cfg.rowKinds()) + ");");
          out.println("  }");
          out.println();
          out.println("  @Override");
          out.println("  public List<String> rowAccessors() {");
          out.println("    return List.of(" + quotedList(cfg.rowAccessors()) + ");");
          out.println("  }");
          out.println();
          out.println("  @Override");
          out.println("  public List<String> targetProperties() {");
          out.println("    return List.of(" + quotedList(intoNames) + ");");
          out.println("  }");
          out.println();
          if (writesInto) {
            out.println("  @Override");
            out.println("  public boolean writesInto() {");
            out.println("    return true;");
            out.println("  }");
            out.println();
          }
          out.println(FIELD_MAPPER_START);
          emitFieldMapper(out, source, target, bridgeName, cfg, writesInto, writesEdits);
          out.println(FIELD_MAPPER_END);
          out.println(SERVICES_MARK);
        }
        out.println("  @Override");
        out.println("  public Object bridge() {");
        out.println("    return " + bridgeName + ".BRIDGE;");
        out.println("  }");
        out.println("}");
      }
      final var chainType = chainOwned(cfg) ? chainFieldTypes.get(cfg.carrierFq() + "#" + cfg.declaringField()) : null;
      final var fieldType =
        chainType != null
          ? chainType
          : cfg.edits()
            ? FieldRows.EDIT_MAPPER_FQN
            : cfg.lenient()
              ? "io.github.eschizoid.telescope.conversion.Mapper"
              : "io.github.eschizoid.telescope.conversion.TwoWayMapper";
      pendingWrites.add(
        new PendingWrite(
          qualifiedProvider,
          providerName,
          text.toString(),
          source,
          null,
          pkg.isEmpty() ? bridgeName : pkg + "." + bridgeName,
          cfg.declaringField(),
          fieldType,
          carrier == null ? null : carrier.getSimpleName().toString()
        )
      );
      bridgeProviders.add(qualifiedProvider);
      if (carrier != null) {
        fieldProviders.put(qualifiedProvider, carrier);
        recordBridgeField(carrier, cfg.declaringField(), binaryName(source), binaryName(target), qualifiedProvider);
      }
    }
  }

  /**
   * Holds a class this processor writes until the end of the round, as {@link
   * #flushWrites(boolean)} writes it: a bridge whose rows, or the bridges it calls, call a service
   * takes them as parameters, which only every bridge of the round together decides.
   */
  @Override
  protected void writeClass(
    final String qualifiedName,
    final String simpleName,
    final Set<String> imports,
    final String javadoc,
    final Element origin,
    final Consumer<PrintWriter> body
  ) {
    final var dot = qualifiedName.lastIndexOf('.');
    final var pkg = dot < 0 ? "" : qualifiedName.substring(0, dot);
    final var text = new StringWriter();
    try (final var out = new PrintWriter(text)) {
      if (!pkg.isEmpty()) {
        out.println("package " + pkg + ";");
        out.println();
      }
      for (final var imp : new TreeSet<>(imports)) out.println("import " + imp + ";");
      out.println();
      out.println("/** " + javadoc + " */");
      // A chain's class names the classes of its pair and the types of its steps as written, a
      // generic class used raw among them, and casts a value a step gives to a narrower setter.
      if (chainLane()) out.println("@SuppressWarnings({\"unchecked\", \"rawtypes\"})");
      out.println("public final class " + simpleName + " {");
      out.println();
      out.println("  private " + simpleName + "() {}");
      out.println();
      body.accept(out);
      out.println("}");
    }
    pendingWrites.add(
      new PendingWrite(qualifiedName, simpleName, text.toString(), origin, null, null, null, null, null)
    );
  }

  /**
   * Writes every class held this round. The services of each bridge are its own rows', then, in the
   * order its source first names them, those of each bridge it calls, until no bridge gains one; a
   * bridge taking services is threaded by {@link ServiceThreading}, and the provider of a field
   * whose bridge takes services registers them and the field, and writes no class of its own for
   * the field. Before the final round, a bridge calling a field's bridge that is neither written
   * nor written this round is held, with its provider and every bridge calling it, until a later
   * one.
   */
  private void flushWrites(final boolean last) {
    if (pendingWrites.isEmpty()) return;
    final var elements = processingEnv.getElementUtils();
    final var bridges = new LinkedHashMap<String, PendingWrite>();
    for (final var write : pendingWrites) if (write.providedBridge() == null) bridges.put(write.qualifiedName(), write);
    final var held = new HashSet<String>();
    if (!last) {
      final var awaited = new HashSet<>(fieldBridges);
      awaited.removeAll(writtenBridges);
      awaited.removeAll(bridges.keySet());
      var grew = !awaited.isEmpty();
      while (grew) {
        grew = false;
        for (final var bridge : bridges.values()) {
          if (held.contains(bridge.qualifiedName()) || calledBridges(bridge, awaited).isEmpty()) continue;
          held.add(bridge.qualifiedName());
          awaited.add(bridge.qualifiedName());
          grew = true;
        }
      }
      bridges.keySet().removeAll(held);
    }
    final var heldWrites = new ArrayList<PendingWrite>();
    for (final var write : pendingWrites) {
      final var bridge = write.providedBridge() == null ? write.qualifiedName() : write.providedBridge();
      if (held.contains(bridge)) heldWrites.add(write);
    }
    pendingWrites.removeAll(heldWrites);
    // A field's own rows decide its bridge's services first, whether the bridge is written this
    // round or a later one.
    final var own = new HashMap<String, List<ServiceThreading.Service>>();
    final var ownNeeds = new HashMap<String, List<ServiceThreading.Need>>();
    final var serviceUses = new LinkedHashMap<String, List<FieldRows.ServiceUse>>();
    for (final var entry : fieldServiceUses.entrySet())
      serviceUses.put(entry.getKey(), new ArrayList<>(entry.getValue()));
    for (final var entry : referenceUses.entrySet()) {
      serviceUses.computeIfAbsent(entry.getKey(), bridge -> new ArrayList<>()).addAll(entry.getValue());
    }
    for (final var entry : serviceUses.entrySet()) {
      final var services = new ArrayList<ServiceThreading.Service>();
      final var needs = new ArrayList<ServiceThreading.Need>();
      for (final var use : entry.getValue()) {
        final var type = use.service().getQualifiedName().toString();
        final var service = new ServiceThreading.Service(type, FieldRows.serviceVariable(use.service(), elements));
        if (!services.contains(service)) services.add(service);
        needs.add(
          new ServiceThreading.Need(
            type,
            use.row(),
            null,
            use.explain(),
            use.referenced() == null ? null : use.referenced().getQualifiedName().toString()
          )
        );
      }
      own.put(entry.getKey(), List.copyOf(services));
      ownNeeds.put(entry.getKey(), List.copyOf(needs));
      if (!bridges.containsKey(entry.getKey())) {
        serviceBridges.putIfAbsent(entry.getKey(), List.copyOf(services));
        serviceBridgeNeeds.putIfAbsent(entry.getKey(), List.copyOf(needs));
      }
    }
    for (final var bridge : bridges.keySet()) {
      own.putIfAbsent(bridge, List.of());
      ownNeeds.putIfAbsent(bridge, List.of());
      if (!own.get(bridge).isEmpty()) {
        serviceBridges.put(bridge, own.get(bridge));
        serviceBridgeNeeds.put(bridge, ownNeeds.get(bridge));
      }
    }
    var changed = true;
    while (changed) {
      changed = false;
      for (final var bridge : bridges.values()) {
        final var services = new ArrayList<>(own.get(bridge.qualifiedName()));
        final var needs = new ArrayList<>(ownNeeds.get(bridge.qualifiedName()));
        for (final var called : calledBridges(bridge, serviceBridges.keySet())) {
          for (final var service : serviceBridges.get(called)) if (!services.contains(service)) services.add(service);
          final var label = bridgeLabel(called);
          for (final var need : serviceBridgeNeeds.get(called)) {
            needs.add(
              new ServiceThreading.Need(
                need.serviceType(),
                need.row(),
                need.in() == null ? label : need.in(),
                need.explain(),
                need.referenced()
              )
            );
          }
        }
        if (services.isEmpty()) continue;
        if (!services.equals(serviceBridges.get(bridge.qualifiedName()))) {
          serviceBridges.put(bridge.qualifiedName(), List.copyOf(services));
          changed = true;
        }
        serviceBridgeNeeds.put(bridge.qualifiedName(), List.copyOf(needs));
      }
    }
    final var callees = new HashMap<String, ServiceThreading.Callee>();
    for (final var entry : serviceBridges.entrySet()) {
      callees.put(entry.getKey(), new ServiceThreading.Callee(entry.getValue(), null));
    }
    for (final var helper : serviceHelpers.entrySet()) {
      final var service = elements.getTypeElement(helper.getValue());
      if (service == null) continue;
      callees.put(
        helper.getKey(),
        new ServiceThreading.Callee(
          List.of(new ServiceThreading.Service(helper.getValue(), FieldRows.serviceVariable(service, elements))),
          Set.of("apply")
        )
      );
    }
    for (final var write : pendingWrites) {
      var text = write.text();
      if (write.providedBridge() != null) {
        text = providerText(write);
      } else if (serviceBridges.containsKey(write.qualifiedName())) {
        hiddenBean(write);
        final var others = new HashMap<>(callees);
        others.remove(write.qualifiedName());
        others.remove(write.simpleName());
        text = ServiceThreading.thread(
          text,
          write.simpleName(),
          write.qualifiedName(),
          serviceBridges.get(write.qualifiedName()),
          others,
          serviceBridgeNeeds.get(write.qualifiedName())
        );
      }
      try {
        final var file = processingEnv.getFiler().createSourceFile(write.qualifiedName(), write.origin());
        try (final var out = new PrintWriter(file.openWriter())) {
          out.print(text);
        }
      } catch (final IOException e) {
        error(
          write.origin(),
          e instanceof FilerException
            ? "Cannot generate " +
              write.qualifiedName() +
              " — that name is already taken in this compilation. Rename the existing type, or rename the source" +
              " or target so the derived name differs. (" +
              e.getMessage() +
              ")"
            : "Failed to write " + write.qualifiedName() + ": " + e.getMessage()
        );
      }
    }
    writtenBridges.addAll(bridges.keySet());
    pendingWrites.clear();
    pendingWrites.addAll(heldWrites);
  }

  /**
   * The bridges among {@code candidates} that {@code bridge}'s source calls, other than itself, in
   * the order the source first names them, by the simple name it calls one in its own package by or
   * by the qualified name.
   */
  private static List<String> calledBridges(final PendingWrite bridge, final Collection<String> candidates) {
    final var found = new TreeMap<Integer, String>();
    final var text = bridge.text();
    final var dot = bridge.qualifiedName().lastIndexOf('.');
    final var pkg = dot < 0 ? "" : bridge.qualifiedName().substring(0, dot);
    for (final var called : candidates) {
      if (called.equals(bridge.qualifiedName())) continue;
      final var calledDot = called.lastIndexOf('.');
      final var simple = called.substring(calledDot + 1);
      final var samePackage = (calledDot < 0 ? "" : called.substring(0, calledDot)).equals(pkg);
      var at = text.indexOf(called + ".");
      if (samePackage) {
        final var matcher = Pattern.compile("(?<![\\w.])" + Pattern.quote(simple) + "\\.").matcher(text);
        if (matcher.find() && (at < 0 || matcher.start() < at)) at = matcher.start();
      }
      if (at >= 0) found.put(at, called);
    }
    return List.copyOf(found.values());
  }

  /**
   * Registers the services {@code generated}, the generated class of the mapper field {@code label}
   * compiled apart, takes, so a bridge calling it hands them on: the types its static {@code
   * forward} takes after the source, in order. Its needs are read from its own {@code BRIDGE_FN}
   * when the calling bridge's are asked.
   */
  private void apartServices(final String generated, final String label) {
    if (serviceBridges.containsKey(generated)) return;
    final var elements = processingEnv.getElementUtils();
    final var type = elements.getTypeElement(generated);
    if (type == null) return;
    List<? extends VariableElement> widest = List.of();
    for (final var member : type.getEnclosedElements()) {
      if (
        member instanceof ExecutableElement method &&
        method.getSimpleName().contentEquals("forward") &&
        method.getModifiers().contains(Modifier.STATIC) &&
        method.getModifiers().contains(Modifier.PUBLIC) &&
        method.getParameters().size() > widest.size()
      ) widest = method.getParameters();
    }
    final var services = new ArrayList<ServiceThreading.Service>();
    for (var i = 1; i < widest.size(); i++) {
      if (!(widest.get(i).asType() instanceof DeclaredType declared)) return;
      final var service = (TypeElement) declared.asElement();
      services.add(
        new ServiceThreading.Service(
          service.getQualifiedName().toString(),
          FieldRows.serviceVariable(service, elements)
        )
      );
    }
    if (services.isEmpty()) return;
    serviceBridges.put(generated, List.copyOf(services));
    serviceBridgeNeeds.put(generated, List.of(ServiceThreading.Need.everyOf(generated, label)));
    fieldLabels.putIfAbsent(generated, label);
  }

  /**
   * Refuses, on the field it was written for, a bridge taking a bean whose class its package cannot
   * name: one that is not public, declared in another package.
   */
  private void hiddenBean(final PendingWrite write) {
    final var elements = processingEnv.getElementUtils();
    final var dot = write.qualifiedName().lastIndexOf('.');
    final var pkg = dot < 0 ? "" : write.qualifiedName().substring(0, dot);
    for (final var service : serviceBridges.get(write.qualifiedName())) {
      final var type = elements.getTypeElement(service.type());
      if (type == null || type.getModifiers().contains(Modifier.PUBLIC)) continue;
      if (elements.getPackageOf(type).getQualifiedName().contentEquals(pkg)) continue;
      final var label = bridgeLabel(write.qualifiedName());
      error(
        write.origin(),
        (label == null ? write.simpleName() : label) +
          ": calls the bean " +
          type.getSimpleName() +
          ", which is not public, so the code generated in " +
          (pkg.isEmpty() ? "the unnamed package" : pkg) +
          " cannot name it\n  Make " +
          type.getSimpleName() +
          " public"
      );
      return;
    }
  }

  /**
   * Writes the constant naming the field a generated mapper was written for, its class's qualified
   * name and the field's, which a compilation naming the field from apart reads to take this class
   * for that field and for no other.
   */
  private static void mapperField(final PrintWriter out, final BridgeConfig cfg) {
    out.println(
      "  public static final String " +
        FieldRows.MAPPER_FIELD +
        " = \"" +
        cfg.carrierFq() +
        "#" +
        cfg.declaringField() +
        "\";"
    );
    out.println();
  }

  /** How a refusal names the mapper of {@code bridge}: its field, as {@code OrderMappers.LINE}. */
  private String bridgeLabel(final String bridge) {
    if (fieldLabels.containsKey(bridge)) return fieldLabels.get(bridge);
    final var pair = fieldBridgePairs.get(bridge);
    final var config = pair == null ? null : configsByPair.get(pair);
    if (config == null || config.declaringField() == null || config.carrierFq() == null) return null;
    final var carrier = config.carrierFq();
    return carrier.substring(carrier.lastIndexOf('.') + 1) + "." + config.declaringField();
  }

  /**
   * The source of a field bridge's provider: the members naming the field, which a starter
   * registers as a bean, for every field but a private one, which the provider cannot read; and for
   * a field whose bridge takes services, the services, in place of the class the provider writes
   * for the field, since the field's mapper binds the bridge to its services.
   */
  private String providerText(final PendingWrite provider) {
    final var services = serviceBridges.get(provider.providedBridge());
    final var lines = new ArrayList<String>();
    var inFieldMapper = false;
    for (final var line : provider.text().split("\n", -1)) {
      if (line.equals(FIELD_MAPPER_START)) {
        inFieldMapper = services != null;
        continue;
      }
      if (line.equals(FIELD_MAPPER_END)) {
        inFieldMapper = false;
        continue;
      }
      if (inFieldMapper) continue;
      if (!line.equals(SERVICES_MARK)) {
        lines.add(line);
        continue;
      }
      if (privateFieldBridges.contains(provider.providedBridge())) continue;
      lines.add("  @Override");
      lines.add("  public String fieldName() {");
      lines.add("    return " + ServiceThreading.quoted(provider.fieldName()) + ";");
      lines.add("  }");
      lines.add("");
      if (chainBridges.contains(provider.providedBridge())) {
        lines.add("  @Override");
        lines.add("  public boolean chain() {");
        lines.add("    return true;");
        lines.add("  }");
        lines.add("");
      }
      lines.add("  @Override");
      lines.add("  public Class<?> fieldType() {");
      lines.add("    return " + provider.fieldType() + ".class;");
      lines.add("  }");
      lines.add("");
      // The field may be deprecated, and reading it is the provider's job, not a use to warn of.
      lines.add("  @Override");
      lines.add("  @SuppressWarnings({ \"deprecation\", \"removal\" })");
      lines.add("  public Object field() {");
      lines.add("    return " + provider.carrier() + "." + provider.fieldName() + ";");
      lines.add("  }");
      lines.add("");
      if (services == null) continue;
      final var classes = new StringBuilder();
      for (final var service : services) {
        if (!classes.isEmpty()) classes.append(", ");
        classes.append(service.type()).append(".class");
      }
      lines.add("  @Override");
      lines.add("  public List<Class<?>> services() {");
      lines.add("    return List.of(" + classes + ");");
      lines.add("  }");
      lines.add("");
    }
    return String.join("\n", lines);
  }

  /** The capability the class generated for a field passes to the mapper it extends. */
  private static final String GRANT = "io.github.eschizoid.telescope.conversion.BridgeGrant";

  /**
   * Writes, into a field bridge's provider, the class the field's factory call returns and the
   * provider method that builds it. The class takes the state of the mapper the runtime built over
   * the bridge and overrides each direction with one call through the bridge's {@code BRIDGE_FN}
   * constant, so a call through the field resolves to the bridge as a call to {@code BRIDGE_FN}
   * does. Names are written in full, since the source or target may share a simple name with the
   * telescope types. Where {@code writesInto}, {@code into} is one call to the bridge's own {@code
   * into} too. An edit mapper's field takes the class {@link #emitEditFieldMapper} writes, whose
   * operations are each one call into the bridge where {@code writesEdits}.
   */
  private static void emitFieldMapper(
    final PrintWriter out,
    final TypeElement source,
    final TypeElement target,
    final String bridgeName,
    final BridgeConfig cfg,
    final boolean writesInto,
    final boolean writesEdits
  ) {
    final var s = source.getQualifiedName().toString();
    final var t = target.getQualifiedName().toString();
    final var fn = bridgeName + ".BRIDGE_FN";
    if (cfg.edits()) {
      emitEditFieldMapper(out, s, t, bridgeName, writesEdits);
      return;
    }
    final var base = cfg.lenient()
      ? "io.github.eschizoid.telescope.conversion.Mapper"
      : "io.github.eschizoid.telescope.conversion.TwoWayMapper";
    out.println("  @Override");
    out.println("  @SuppressWarnings({ \"unchecked\", \"rawtypes\" })");
    out.println(
      "  public " +
        base +
        "<?, ?> " +
        (cfg.lenient() ? "forwardMapper" : "mapper") +
        "(final " +
        base +
        "<?, ?> built, final " +
        GRANT +
        " grant) {"
    );
    out.println("    return new FieldMapper((" + base + "<" + s + ", " + t + ">) built, grant);");
    out.println("  }");
    out.println();
    out.println("  /** The mapper the @Bridge field holds: each direction is one call into " + bridgeName + ". */");
    out.println("  @SuppressWarnings(\"rawtypes\")");
    out.println("  static final class FieldMapper extends " + base + "<" + s + ", " + t + "> {");
    out.println();
    out.println("    FieldMapper(final " + base + "<" + s + ", " + t + "> built, final " + GRANT + " grant) {");
    out.println("      super(built, grant);");
    out.println("    }");
    out.println();
    out.println("    @Override");
    out.println("    public " + t + (cfg.lenient() ? " map" : " forward") + "(final " + s + " source) {");
    out.println("      return " + fn + ".forward(source);");
    out.println("    }");
    if (!cfg.lenient()) {
      out.println();
      out.println("    @Override");
      out.println("    public " + s + " backward(final " + t + " target) {");
      out.println("      return " + fn + ".backward(target);");
      out.println("    }");
      out.println();
      out.println("    @Override");
      out.println("    public " + s + " patch(final " + s + " base, final " + t + " partial) {");
      out.println("      return " + fn + ".patch(base, partial);");
      out.println("    }");
      if (writesInto) {
        out.println();
        out.println("    @Override");
        out.println("    public " + t + " into(final " + t + " target, final " + s + " source) {");
        // The bridge's into binds each setter on the target class itself, and the runtime into
        // binds it on the class of the object it is handed, so a subclass, whose own setter can
        // take the value instead, is written by the runtime into.
        if (!target.getModifiers().contains(Modifier.FINAL)) {
          out.println(
            "      if (target != null && target.getClass() != " + t + ".class) return super.into(target, source);"
          );
        }
        out.println("      return " + bridgeName + ".into(target, source);");
        out.println("    }");
      }
    }
    out.println("  }");
    out.println();
  }

  /**
   * The class generated for a field initialised by {@code Telescope.edits}: an {@code EditMapper}
   * whose {@code forward} is one call into the bridge, and whose {@code into}, {@code patchInto}
   * and {@code patch} are one call each where {@code writesEdits}; elsewhere they are the runtime
   * path's, which the mapper it extends runs.
   */
  private static void emitEditFieldMapper(
    final PrintWriter out,
    final String s,
    final String t,
    final String bridgeName,
    final boolean writesEdits
  ) {
    final var base = FieldRows.EDIT_MAPPER_FQN;
    out.println("  @Override");
    out.println("  @SuppressWarnings({ \"unchecked\", \"rawtypes\" })");
    out.println("  public " + base + "<?, ?> editMapper(final " + base + "<?, ?> built, final " + GRANT + " grant) {");
    out.println("    return new FieldMapper((" + base + "<" + s + ", " + t + ">) built, grant);");
    out.println("  }");
    out.println();
    out.println(
      "  /** The edit mapper the @Bridge field holds: each operation is one call into " + bridgeName + ". */"
    );
    out.println("  static final class FieldMapper extends " + base + "<" + s + ", " + t + "> {");
    out.println();
    out.println("    FieldMapper(final " + base + "<" + s + ", " + t + "> built, final " + GRANT + " grant) {");
    out.println("      super(built, grant);");
    out.println("    }");
    out.println();
    out.println("    @Override");
    out.println("    public " + t + " forward(final " + s + " source) {");
    // The bridge carries a generated identifier the source sends, which into and patchInto match
    // elements by; forward hands back a new value, so the edit mapper leaves it unset.
    out.println("      return " + bridgeName + ".forward(source);");
    out.println("    }");
    if (writesEdits) {
      out.println();
      out.println("    @Override");
      out.println("    public " + t + " into(final " + t + " target, final " + s + " source) {");
      // The bridge binds each setter on the target class itself, so a subclass, whose own setters
      // can take a value instead, is written by the runtime path.
      out.println(
        "      if (target != null && target.getClass() != " + t + ".class) return super.into(target, source);"
      );
      out.println("      return " + bridgeName + ".into(target, source);");
      out.println("    }");
      out.println();
      out.println("    @Override");
      out.println("    public " + t + " patchInto(final " + t + " target, final " + s + " partial) {");
      out.println(
        "      if (target != null && target.getClass() != " + t + ".class) return super.patchInto(target, partial);"
      );
      out.println("      return " + bridgeName + ".editPatchInto(target, partial);");
      out.println("    }");
      out.println();
      out.println("    @Override");
      out.println("    public " + t + " patch(final " + t + " base, final " + s + " partial) {");
      out.println("      return " + bridgeName + ".editPatch(base, partial);");
      out.println("    }");
    }
    out.println("  }");
    out.println();
  }

  /**
   * The classes the chains of this compilation are generated as, by {@link
   * GeneratedNames#clashKey}, each with the field holding the chain and the class's simple name.
   */
  private final Map<String, String[]> chainClassNames = new HashMap<>();

  /** The markers this compilation wrote, by name. */
  private final Set<String> markersWritten = new HashSet<>();

  /**
   * Write the marker that tells a compilation with the carrier only on its class path that the pair
   * of {@code source} and {@code target} has a bridge of its own ({@link CarrierMarkers}). It holds
   * the bridge's name, which nothing reads; the marker's presence is the answer.
   */
  private void emitCarrierMarker(
    final TypeElement source,
    final TypeElement target,
    final TypeElement carrier,
    final String qualifiedBridge
  ) {
    final var elements = processingEnv.getElementUtils();
    final var name = CarrierMarkers.relativeName(
      elements.getBinaryName(source).toString(),
      elements.getBinaryName(target).toString()
    );
    // Two chains of one pair write one marker, which says only that the pair has a mapper.
    if (!markersWritten.add(name)) return;
    try {
      final var file = processingEnv.getFiler().createResource(StandardLocation.CLASS_OUTPUT, "", name, carrier);
      try (final var out = new PrintWriter(file.openWriter())) {
        out.println(qualifiedBridge);
      }
    } catch (final IOException e) {
      error(carrier, "Failed to write " + name + ": " + e.getMessage());
    }
  }

  /**
   * How a provider in {@code pkg} names {@code type}, one of {@code named}: by its simple name,
   * imported unless it shares {@code pkg} or lives in {@code java.lang}, or in full where another
   * class of {@code named} has the same simple name, since one file cannot import both.
   */
  private String providerRef(
    final TreeSet<String> imports,
    final TypeElement type,
    final List<TypeElement> named,
    final String pkg
  ) {
    final var clash = named
      .stream()
      .anyMatch(
        other ->
          !other.getQualifiedName().contentEquals(type.getQualifiedName()) &&
          other.getSimpleName().contentEquals(type.getSimpleName())
      );
    if (clash) return type.getQualifiedName().toString();
    addTypeImport(imports, type, pkg);
    return type.getSimpleName().toString();
  }

  /**
   * Import {@code type} into {@code imports} unless it shares {@code pkg} or lives in {@code
   * java.lang}.
   */
  private void addTypeImport(final TreeSet<String> imports, final TypeElement type, final String pkg) {
    final var fqn = type.getQualifiedName().toString();
    final var typePkg = processingEnv.getElementUtils().getPackageOf(type).getQualifiedName().toString();
    if (!typePkg.equals(pkg) && !typePkg.equals("java.lang")) imports.add(fqn);
  }

  /**
   * Write the accumulated {@code <Carrier>BridgeProvider} FQNs to {@code
   * META-INF/services/…BridgeProvider} so {@link java.util.ServiceLoader} discovers them on the
   * class path. Written once, in the final round, after every carrier bridge (eager and deferred)
   * has emitted its provider.
   */
  private void writeBridgeServices() {
    reportUndeclaredFieldProviders();
    writeRecordedClasses();
    writeUnreadRows();
    writeBridgeFields();
    if (bridgeProviders.isEmpty()) return;
    final var service = "io.github.eschizoid.telescope.conversion.BridgeProvider";
    try {
      final var file = processingEnv
        .getFiler()
        .createResource(StandardLocation.CLASS_OUTPUT, "", "META-INF/services/" + service);
      try (final var out = new PrintWriter(file.openWriter())) {
        for (final var provider : bridgeProviders) out.println(provider);
      }
    } catch (final IOException e) {
      processingEnv
        .getMessager()
        .printMessage(Diagnostic.Kind.ERROR, "Failed to write bridge ServiceLoader registration: " + e.getMessage());
    }
  }

  /**
   * Warns, per named module, when the module does not provide the bridges its {@code @Bridge}
   * fields declare. A named module ignores {@code META-INF/services}: {@code ServiceLoader} finds a
   * provider in one only through a {@code provides} directive, so without one the field's mapper
   * would run on the runtime path. The line to write lists every provider the module should
   * declare, so it replaces any {@code provides} the module already has for the service.
   */
  private void reportUndeclaredFieldProviders() {
    final var service = "io.github.eschizoid.telescope.conversion.BridgeProvider";
    final var byModule = new LinkedHashMap<ModuleElement, List<String>>();
    for (final var entry : fieldProviders.entrySet()) {
      final var module = processingEnv.getElementUtils().getModuleOf(entry.getValue());
      if (module == null || module.isUnnamed()) continue;
      byModule.computeIfAbsent(module, m -> new ArrayList<>()).add(entry.getKey());
    }
    fieldProviders.clear();
    for (final var entry : byModule.entrySet()) {
      final var declared = new LinkedHashSet<String>();
      for (final var directive : ElementFilter.providesIn(entry.getKey().getDirectives())) {
        if (!directive.getService().getQualifiedName().contentEquals(service)) continue;
        for (final var implementation : directive.getImplementations()) {
          declared.add(implementation.getQualifiedName().toString());
        }
      }
      if (declared.containsAll(entry.getValue())) continue;
      final var all = new LinkedHashSet<>(declared);
      all.addAll(entry.getValue());
      processingEnv
        .getMessager()
        .printMessage(
          Diagnostic.Kind.MANDATORY_WARNING,
          "@Bridge: module " +
            entry.getKey().getQualifiedName() +
            " does not provide the bridges its @Bridge fields declare, and a named module is found by" +
            " its provides directives rather than META-INF/services, so those fields' mappers would run" +
            " on the runtime path. Declare in module-info.java: provides " +
            service +
            " with " +
            String.join(", ", all) +
            ";",
          entry.getKey()
        );
    }
  }

  /**
   * Whether two TypeMirrors refer to the same type by erasure (handles generics + raw equality).
   */
  private boolean isSameType(final TypeMirror a, final TypeMirror b) {
    return MirrorProps.sameType(processingEnv.getTypeUtils(), a, b);
  }

  /** The erased type's qualified name, as a class literal in generated source names it. */
  private String rawName(final TypeMirror type) {
    return processingEnv.getTypeUtils().erasure(type).toString();
  }

  /**
   * The runtime's shallow copy of a same-typed container read once into {@code local}. It is given
   * the declared type, which is what it rebuilds a container whose own class cannot be built as.
   */
  private static String containerCopy(final String local, final FieldPlan plan) {
    return CONTAINER_COPY + ".of(" + local + ", " + plan.subBridgeName() + ".class)";
  }

  /** Named in full, so a type the user declares with the same simple name cannot shadow it. */
  private static final String CONTAINER_COPY = "io.github.eschizoid.telescope.conversion.ContainerCopy";

  /** Named in full, so a type the user declares with the same simple name cannot shadow it. */
  private static final String FIXED_CLASS = "io.github.eschizoid.telescope.conversion.FixedClass";

  /**
   * Whether a value of {@code type}, paired with the same type, is handed across as itself. The
   * shared rules decide, so a container the reflective path copies is copied here too.
   */
  private boolean passesThrough(final TypeMirror type, final String componentName) {
    return rules.decidePair(type, type, componentName) instanceof PairDecision.Identity;
  }

  // True when one of {a, b} is a primitive and the other is exactly its boxed wrapper (boolean ↔
  // Boolean, int ↔ Integer, …). Order-independent. Lets field-bridge planning route such pairs
  // through the PRIM_WRAPPER plan: the box direction passes through, the unbox direction
  // null-defaults a null wrapper to the primitive's JLS default (parity with the runtime
  // primitiveWrapperIso).
  private boolean isPrimitiveWrapperPair(final TypeMirror a, final TypeMirror b) {
    return isBoxedOf(a, b) || isBoxedOf(b, a);
  }

  // True when `prim` is a primitive and `boxed` is exactly its boxed wrapper type.
  private boolean isBoxedOf(final TypeMirror prim, final TypeMirror boxed) {
    if (!prim.getKind().isPrimitive() || !(boxed instanceof DeclaredType)) return false;
    final var types = processingEnv.getTypeUtils();
    return types.isSameType(types.boxedClass((PrimitiveType) prim).asType(), boxed);
  }

  /**
   * Whether the shared decision pairs the two types case by case, as two sealed interfaces: their
   * bridge is the sealed one, dispatching each value to its case's own bridge.
   */
  private boolean dispatchesCases(final DeclaredType source, final DeclaredType target, final String name) {
    return rules.decidePair(source, target, name) instanceof PairDecision.DispatchCases;
  }

  /**
   * The shared rules' refusal of two declared types at least one of which is given type arguments,
   * or null for a pair the rules convert and for one given none. A sub-bridge names both classes
   * raw, so it converts such a pair whatever arguments it is given: the rules decide which
   * arguments two sealed interfaces, records or beans may be given, and refuse the rest.
   */
  private String parameterizedRefusal(final TypeMirror source, final TypeMirror target, final String name) {
    final var props = mirrorProps();
    if (props.typeArguments(source).isEmpty() && props.typeArguments(target).isEmpty()) return null;
    return rules.decidePair(source, target, name) instanceof PairDecision.Incompatible<TypeMirror> refused
      ? refused.message()
      : null;
  }

  /**
   * The notes of what a mapAll counts read without seeing it, each printed once whatever the
   * rounds.
   */
  private final Set<String> notedReads = new HashSet<>();

  /** The chain fields refused for a step naming a method its class lacks, not read again. */
  private final Set<String> refusedSteps = new HashSet<>();

  /**
   * The verdict on the chain {@code label}, as {@code parsed} reads it: for a plain {@code map},
   * the refusal of an {@code except}; for a {@code mapAll}, {@link ReadsAll}'s, over what its words
   * read and {@code byName}, what its pairs of one name read; null for a chain of neither.
   */
  private ReadsAll.Verdict mapAllVerdict(
    final String label,
    final FieldRows.Parsed parsed,
    final ReadsAll.Reads<TypeMirror> byName,
    final FieldRows rows
  ) {
    final var mapAll = parsed.mapAll();
    if (mapAll == null) return null;
    if (!mapAll.all()) {
      return mapAll.excepted().isEmpty() ? null : new ReadsAll.Verdict(ChainWording.exceptOffMapAll(label), List.of());
    }
    final var props = new MirrorProps(processingEnv.getTypeUtils(), processingEnv.getElementUtils());
    var reads = byName.and(new ReadsAll.Reads<>(mapAll.paths(), Map.of(), Set.of(), mapAll.notes(), mapAll.blind()));
    final var seen = new HashSet<String>();
    for (final var whole : mapAll.wholeFrom()) {
      reads = reads.and(chainReads(label, whole.field(), whole.narrowed(), parsed.source(), rows, props, seen));
    }
    return new ReadsAll<>(props)
      .check(label, parsed.source().asType(), reads, mapAll.excepted(), true)
      .into(label, parsed.source().getQualifiedName().toString(), parsed.target().getQualifiedName().toString());
  }

  /**
   * What the mapper {@code field} reads of {@code source}, the class of the chain {@code label}
   * handing it the whole source or a case of it: a chain's reads, its pairs of one name included,
   * where it maps {@code source}, a class {@code source} extends or a case of {@code source}; for a
   * mapper that is no chain, with a note, every property of the case it maps, or of the source;
   * nothing for one read already, as {@code seen} holds them.
   */
  private ReadsAll.Reads<TypeMirror> chainReads(
    final String label,
    final VariableElement field,
    final TypeMirror narrowed,
    final TypeElement source,
    final FieldRows rows,
    final MirrorProps props,
    final Set<String> seen
  ) {
    if (!seen.add(FieldRows.chainKey(field) + (narrowed == null ? "" : "@" + narrowed))) return ReadsAll.Reads.none();
    // A mapper handed a case of the source reads under that case's place.
    final var reads = chainReads(label, field, source, rows, props, seen);
    if (narrowed == null) return reads;
    final var types = processingEnv.getTypeUtils();
    return reads.under(
      new ReadsAll.Hop<>(types.erasure(narrowed), "[" + types.asElement(narrowed).getSimpleName() + "]")
    );
  }

  /**
   * What the mapper {@code field} reads of {@code source}, as {@link #chainReads} with no case
   * says.
   */
  private ReadsAll.Reads<TypeMirror> chainReads(
    final String label,
    final VariableElement field,
    final TypeElement source,
    final FieldRows rows,
    final MirrorProps props,
    final Set<String> seen
  ) {
    final var name = field.getEnclosingElement().getSimpleName() + "." + field.getSimpleName();
    final var types = processingEnv.getTypeUtils();
    final var sourceType = types.erasure(source.asType());
    if (!(rows.read(field) instanceof FieldRows.Parsed named) || named.chain() == null || named.mapAll() == null) {
      final var mapped =
        field.asType() instanceof DeclaredType declared && !declared.getTypeArguments().isEmpty()
          ? types.erasure(declared.getTypeArguments().getFirst())
          : sourceType;
      final var hops =
        types.isSameType(mapped, sourceType) || !types.isAssignable(mapped, sourceType)
          ? List.<ReadsAll.Hop<TypeMirror>>of()
          : List.of(new ReadsAll.Hop<>(mapped, ReadsAll.EVERY));
      return new ReadsAll.Reads<>(
        List.of(new ReadsAll.Path<>(hops, "from(" + field.getSimpleName() + ")")),
        Map.of(),
        Set.of(),
        List.of(ChainWording.wholeToMapper(label, types.asElement(mapped).getSimpleName().toString(), name))
      );
    }
    final var mapped = types.erasure(named.source().asType());
    if (!types.isAssignable(sourceType, mapped) && !types.isAssignable(mapped, sourceType)) {
      return ReadsAll.Reads.none();
    }
    final var checked = new ChainRules<>(props).check(
      FieldRows.chainKey(field),
      named.source().asType(),
      named.target().asType(),
      named.chain(),
      (type, property) -> types.asElement(type) instanceof TypeElement owner && noWriteMember(owner, property)
    );
    var reads = checked
      .byName()
      .and(
        new ReadsAll.Reads<TypeMirror>(named.mapAll().paths(), Map.of(), Set.of(), List.of()).placedIn(" of " + name)
      );
    for (final var whole : named.mapAll().wholeFrom()) {
      reads = reads.and(chainReads(label, whole.field(), whole.narrowed(), source, rows, props, seen));
    }
    return reads;
  }

  /** Whether {@code type} is a sealed interface. */
  private static boolean sealedInterface(final TypeElement type) {
    return type.getKind() == ElementKind.INTERFACE && type.getModifiers().contains(Modifier.SEALED);
  }

  private static boolean sealedInterface(final DeclaredType type) {
    final var element = type.asElement();
    return element.getKind() == ElementKind.INTERFACE && element.getModifiers().contains(Modifier.SEALED);
  }

  /** Whether the declared type is a record/class telescope can recurse into. */
  private boolean isReflectableDeclared(final DeclaredType dt) {
    final var el = dt.asElement();
    if (!(el instanceof TypeElement te)) return false;
    final var kind = te.getKind();
    if (kind != ElementKind.RECORD && kind != ElementKind.CLASS) return false;
    // Filter out boxed scalars / String / common JDK types we don't want to recurse into.
    final var fq = te.getQualifiedName().toString();
    if (
      fq.startsWith("java.lang.") ||
      fq.startsWith("java.time.") ||
      fq.startsWith("java.util.") ||
      fq.startsWith("java.math.")
    ) {
      return false;
    }
    // A user-package subtype of a JDK Collection/Map (e.g. `class ImageUrls extends
    // ArrayList<ImageUrl>`) clears the prefix filter but must NOT be bean-introspected: ArrayList's
    // synthesized `isEmpty()` reads as a property `empty` with no `setEmpty`, producing a
    // misleading "no setter for 'empty'" error. Same-kind container pairs are planned by the
    // container branch before reaching here; this exclusion is the backstop for the pairs that
    // branch can't claim (a kind mismatch like List-subtype vs Set-subtype, a Collection/Map
    // subtype opposite a non-container, or a container the shared spec gives no view), so they
    // fall to the accurate "no auto-bridge could be derived" diagnostic instead of the
    // bean-introspection crash.
    return !assignableToRaw(dt, "java.util.Collection") && !assignableToRaw(dt, "java.util.Map");
  }

  /**
   * The types a bridge can descend into from {@code type}, by qualified name: the record and class
   * types its properties mention, directly or as a type argument at any depth, and the same again
   * from each of those. A type in its own set can reach itself, so a graph of its instances can
   * lead back to an object that is still being converted.
   *
   * <p>The walk reads the declared instance fields as well as the properties a bridge pairs. Lombok
   * adds accessors for fields that are already declared, so the answer is the same before and after
   * its patches have run. The set may name a type no bridge descends into, which only guards a
   * bridge whose guard can never fire; every type a bridge does descend into is in it.
   */
  private Set<String> reachableFrom(final TypeElement type) {
    final var name = type.getQualifiedName().toString();
    final var cached = reachable.get(name);
    if (cached != null) return cached;
    final var found = new HashSet<String>();
    final Deque<TypeElement> pending = new ArrayDeque<>(List.of(type));
    while (!pending.isEmpty()) {
      for (final var next : mentionedTypes(pending.poll())) {
        if (found.add(next.getQualifiedName().toString())) pending.add(next);
      }
    }
    reachable.put(name, found);
    return found;
  }

  /**
   * The record and class types {@code type}'s properties and instance fields mention, and the
   * sealed interfaces, each of which mentions its cases.
   */
  private List<TypeElement> mentionedTypes(final TypeElement type) {
    // A sealed interface holds one of its cases, and has no properties of its own.
    if (type.getKind() == ElementKind.INTERFACE && type.getModifiers().contains(Modifier.SEALED)) {
      final var cases = new ArrayList<TypeElement>();
      for (final var permitted : type.getPermittedSubclasses()) {
        if (permitted instanceof DeclaredType declared) cases.add((TypeElement) declared.asElement());
      }
      return cases;
    }
    final Deque<TypeMirror> pending = new ArrayDeque<>();
    for (final var field : fieldsOf(type)) pending.add(field.type());
    for (var owner = type; owner != null; owner = userSuperclass(owner)) {
      for (final var field : ElementFilter.fieldsIn(owner.getEnclosedElements())) {
        if (!field.getModifiers().contains(Modifier.STATIC)) pending.add(field.asType());
      }
    }
    final var walked = new HashSet<String>();
    final var mentioned = new ArrayList<TypeElement>();
    while (!pending.isEmpty()) {
      final var mirror = pending.poll();
      if (!walked.add(mirror.toString())) continue;
      if (mirror instanceof ArrayType array) {
        pending.add(array.getComponentType());
      } else if (mirror instanceof WildcardType wildcard) {
        if (wildcard.getExtendsBound() != null) pending.add(wildcard.getExtendsBound());
        if (wildcard.getSuperBound() != null) pending.add(wildcard.getSuperBound());
      } else if (mirror instanceof DeclaredType declared) {
        pending.addAll(declared.getTypeArguments());
        if (isReflectableDeclared(declared) || sealedInterface(declared)) {
          mentioned.add((TypeElement) declared.asElement());
        } else if (!isJdkType(declared)) {
          // A container the adopter wrote, such as a class extending ArrayList<Item>, carries its
          // element type in a supertype's arguments.
          pending.addAll(processingEnv.getTypeUtils().directSupertypes(declared));
        }
      }
    }
    return mentioned;
  }

  /** The superclass of {@code type} when it is one the adopter wrote, or {@code null}. */
  private TypeElement userSuperclass(final TypeElement type) {
    if (!(type.getSuperclass() instanceof DeclaredType declared) || isJdkType(declared)) return null;
    return (TypeElement) declared.asElement();
  }

  private static boolean isJdkType(final DeclaredType type) {
    final var name = ((TypeElement) type.asElement()).getQualifiedName().toString();
    return name.startsWith("java.") || name.startsWith("javax.");
  }

  /**
   * Whether the bridge for {@code source} to {@code target} can be handed an object it is already
   * converting, which needs both sides to reach themselves. A bridge that cannot is emitted with no
   * cycle guard at all.
   */
  private boolean guardsCycles(final TypeElement source, final TypeElement target) {
    return (
      reachableFrom(source).contains(source.getQualifiedName().toString()) &&
      reachableFrom(target).contains(target.getQualifiedName().toString())
    );
  }

  /**
   * The properties of each side a generated bridge does not walk, in name order: on the source,
   * those it drops, transforms or converts through a {@code via} row; on the target, those it fills
   * with a constant or a computed value, and those a transformed or {@code via} row's property
   * fills. A converted property fills the target properties {@code renamedTo} lists for it, and the
   * property of its own name where it lists none.
   */
  record Unwalked(Set<String> source, Set<String> target) {
    static Unwalked of(
      final Collection<String> drops,
      final Collection<String> transformed,
      final Collection<String> viaMapped,
      final Collection<String> computes,
      final Map<String, ? extends Collection<String>> renamedTo
    ) {
      final var source = new TreeSet<String>(drops);
      source.addAll(transformed);
      source.addAll(viaMapped);
      final var target = new TreeSet<String>(computes);
      for (final var converted : List.of(transformed, viaMapped)) {
        for (final var name : converted) {
          final var filled = renamedTo.get(name);
          if (filled == null) target.add(name);
          else target.addAll(filled);
        }
      }
      return new Unwalked(source, target);
    }
  }

  /**
   * Whether the bridge this processor generates for the pair of {@code source} and {@code target}
   * takes the active path of a runtime mapper converting the pair on a cycle, which it does where
   * it guards against an object reaching itself ({@link #guardsCycles}).
   */
  boolean takesActivePath(final TypeElement source, final TypeElement target) {
    return guardsCycles(source, target);
  }

  /** Whether {@code a} and {@code b} each reach the other, so they lie on one cycle. */
  private boolean onOneCycle(final TypeElement a, final TypeElement b) {
    return (
      reachableFrom(a).contains(b.getQualifiedName().toString()) &&
      reachableFrom(b).contains(a.getQualifiedName().toString())
    );
  }

  /**
   * Records that the bridge being planned passes its active path to {@code subBridgeName}, when the
   * sub-pair lies on a cycle with the pair being planned. A sub-pair off every cycle the parent is
   * on cannot lead back to it, so it starts a path of its own through its public method, which
   * converts the same way.
   */
  private void threadPathTo(
    final TypeElement parentSource,
    final TypeElement parentTarget,
    final TypeElement subSource,
    final TypeElement subTarget,
    final String subBridgeName
  ) {
    if (
      guardsCycles(parentSource, parentTarget) &&
      onOneCycle(parentSource, subSource) &&
      onOneCycle(parentTarget, subTarget)
    ) {
      threadedRefs.add(subBridgeName);
    }
  }

  /** The generated type of the active path: one identity set per bridge direction. */
  private static final String PATH_TYPE =
    "java.util.IdentityHashMap<Object, java.util.IdentityHashMap<Object, Boolean>>";

  /** An empty active path, which starts a conversion of its own. */
  private static final String FRESH_PATH = "new java.util.IdentityHashMap<>()";

  /**
   * The {@code forward} of a pair an edit mapper writes: the conversion, {@code __forward}, run
   * with the references to other entities it makes, its own and those of every bridge it calls,
   * checked together before it answers, as {@code ContainerCopy.References} describes. A forward
   * called while an outer one converts joins the outer one's references. A bridge on a cycle, whose
   * {@code pathAccess} is not null, opens them in the overload carrying the active path, which
   * every call reaches, as {@link #emitDirection} writes the rest of it.
   */
  private static void emitReferencingForward(
    final PrintWriter out,
    final String suppressRaw,
    final String pathAccess,
    final String inFq,
    final String outFq,
    final String body
  ) {
    final var path = pathAccess != null;
    final var parameters = path ? "final " + inFq + " s, final " + PATH_TYPE + " __path" : "final " + inFq + " s";
    final var arguments = path ? "s, __path" : "s";
    if (path) {
      out.println(
        "  private static final Object __FORWARD_PATH = new io.github.eschizoid.telescope.PathKey(" +
          inFq +
          ".class, " +
          outFq +
          ".class);"
      );
      out.println();
      out.print(suppressRaw);
      out.println("  public static " + outFq + " forward(final " + inFq + " s) {");
      out.println("    return s == null ? null : forward(s, " + FRESH_PATH + ");");
      out.println("  }");
      out.println();
    }
    final var copy = "io.github.eschizoid.telescope.conversion.ContainerCopy";
    out.print(suppressRaw);
    out.println("  " + (path ? pathAccess : "public ") + "static " + outFq + " forward(" + parameters + ") {");
    out.println("    final var __made = " + copy + ".references();");
    out.println("    if (__made == null) return __forward(" + arguments + ");");
    out.println("    try {");
    out.println("      final var __out = __forward(" + arguments + ");");
    out.println("      if (__made.exist()) return __out;");
    out.println("      throw __made.refusal();");
    out.println("    } finally {");
    out.println("      __made.close();");
    out.println("    }");
    out.println("  }");
    out.println();
    out.print(suppressRaw);
    out.println("  private static " + outFq + " __forward(" + parameters + ") {");
    out.println("    if (s == null) return null;");
    if (!path) {
      emitMethodBody(out, body);
      out.println("  }");
      out.println();
      return;
    }
    out.println("    final var __active = __path.computeIfAbsent(__FORWARD_PATH, __k -> " + FRESH_PATH + ");");
    out.println("    if (__active.putIfAbsent(s, Boolean.TRUE) != null) return null;");
    out.println("    try {");
    final var inner = new StringWriter();
    try (var innerOut = new PrintWriter(inner)) {
      emitMethodBody(innerOut, body);
    }
    inner
      .toString()
      .lines()
      .forEach(line -> out.println("  " + line));
    out.println("    } finally {");
    out.println("      __active.remove(s);");
    out.println("    }");
    out.println("  }");
    out.println();
  }

  /**
   * One direction of a bridge, null in giving null out. {@code pathAccess} is {@code null} for a
   * bridge that cannot be handed an object it is already converting, which gets one plain method.
   *
   * <p>Any other bridge gets a public method that starts an empty path and an overload, of access
   * {@code pathAccess}, that carries it: an object already on the path converts to null, which
   * severs the cycle at the reference that closes it, as the runtime mapper does. The path holds
   * only the objects being converted right now, one identity set per bridge direction, so an object
   * reached twice along separate branches converts twice.
   */
  private static void emitDirection(
    final PrintWriter out,
    final String suppressRaw,
    final String pathAccess,
    final String direction,
    final String inFq,
    final String outFq,
    final String in,
    final String body
  ) {
    if (pathAccess == null) {
      out.print(suppressRaw);
      out.println("  public static " + outFq + " " + direction + "(final " + inFq + " " + in + ") {");
      out.println("    if (" + in + " == null) return null;");
      emitMethodBody(out, body);
      out.println("  }");
      out.println();
      return;
    }
    final var token = "__" + direction.toUpperCase(Locale.ROOT) + "_PATH";
    // The token names the pair this direction converts between, so a runtime mapper that hands
    // the bridge its own path finds the objects the bridge enters under that pair; on a path
    // the bridge started itself, the token is only an identity, as a plain object would be.
    out.println(
      "  private static final Object " +
        token +
        " = new io.github.eschizoid.telescope.PathKey(" +
        inFq +
        ".class, " +
        outFq +
        ".class);"
    );
    out.println();
    out.print(suppressRaw);
    out.println("  public static " + outFq + " " + direction + "(final " + inFq + " " + in + ") {");
    out.println("    return " + in + " == null ? null : " + direction + "(" + in + ", " + FRESH_PATH + ");");
    out.println("  }");
    out.println();
    out.print(suppressRaw);
    out.println(
      "  " +
        pathAccess +
        "static " +
        outFq +
        " " +
        direction +
        "(final " +
        inFq +
        " " +
        in +
        ", final " +
        PATH_TYPE +
        " __path) {"
    );
    out.println("    if (" + in + " == null) return null;");
    out.println("    final var __active = __path.computeIfAbsent(" + token + ", __k -> " + FRESH_PATH + ");");
    out.println("    if (__active.putIfAbsent(" + in + ", Boolean.TRUE) != null) return null;");
    out.println("    try {");
    final var inner = new StringWriter();
    try (var innerOut = new PrintWriter(inner)) {
      emitMethodBody(innerOut, body);
    }
    inner
      .toString()
      .lines()
      .forEach(line -> out.println("  " + line));
    out.println("    } finally {");
    out.println("      __active.remove(" + in + ");");
    out.println("    }");
    out.println("  }");
    out.println();
  }

  /**
   * {@code fqn}, the class a {@code via} row names, where it is the bridge a {@code @Bridge} mapper
   * field declares, whose conversions of one element a bridge converting a collection through it
   * hands on; null for a class written by hand, and for a null {@code fqn}.
   */
  private String viaBridge(final String fqn) {
    if (fqn == null) return null;
    if (fieldBridgePairs.containsKey(fqn)) return fqn;
    final var type = processingEnv.getElementUtils().getTypeElement(fqn);
    if (type == null) return null;
    for (final var member : type.getEnclosedElements())
      if (member.getKind() == ElementKind.FIELD && member.getSimpleName().contentEquals("INTO_ELEMENTS")) return fqn;
    return null;
  }

  /**
   * One direction of a bridge's conversion of one element as a container policy writes it in place:
   * the constant holding it, the bridge's method converting one element, the class it converts from
   * and the class it writes, and the suffix of the {@code write} and {@code check} methods it
   * calls.
   */
  private record ElementConversion(
    String constant,
    String convert,
    String fromFq,
    String writtenFq,
    String suffix,
    Map<String, String> sentValues
  ) {
    ElementConversion(
      final String constant,
      final String convert,
      final String fromFq,
      final String writtenFq,
      final String suffix
    ) {
      this(constant, convert, fromFq, writtenFq, suffix, Map.of());
    }
  }

  /**
   * The {@code write<suffix>} and {@code check<suffix>} methods of {@code conversion}, whose bodies
   * are {@code writes} and {@code checks}, and the {@code ContainerCopy.Elements} constant holding
   * the conversion, or the constant alone, holding null, where either is null. {@code write} is
   * {@code into} after its {@code forward}, or {@code patchInto} for every property {@code patch}
   * overlays; {@code check} is what each reads and refuses before it writes. A bridge converting
   * the elements of a collection through this one hands the constant to the container policy, which
   * writes a converted element into the held element it matches.
   */
  private static void emitElementConversion(
    final PrintWriter out,
    final String suppression,
    final ElementConversion conversion,
    final List<String> writes,
    final List<String> checks
  ) {
    final var type = "io.github.eschizoid.telescope.conversion.ContainerCopy.Elements";
    if (writes == null || checks == null) {
      out.println("  /** This pair writes no converted element into an existing one in place this way. */");
      out.println("  public static final " + type + " " + conversion.constant() + " = null;");
      out.println();
      return;
    }
    final var written = conversion.writtenFq();
    out.println("  /**");
    out.println("   * Writes into {@code target} each property this bridge writes, the value {@code produced}");
    out.println("   * holds for it, as {@code into} writes them, and returns {@code target}.");
    out.println("   */");
    out.print(suppression);
    out.println(
      "  public static " +
        written +
        " write" +
        conversion.suffix() +
        "(final " +
        written +
        " target, final " +
        written +
        " produced, final Object sent) {"
    );
    for (final var statement : writes) out.println("    " + statement);
    out.println("  }");
    out.println();
    out.println("  /** Reads and refuses what {@link #write" + conversion.suffix() + "} would, writing nothing. */");
    out.print(suppression);
    out.println(
      "  public static void check" +
        conversion.suffix() +
        "(final " +
        written +
        " target, final " +
        written +
        " produced, final Object sent) {"
    );
    for (final var statement : checks) out.println("    " + statement);
    out.println("  }");
    out.println();
    out.println("  /** The conversion of one element {@code ContainerCopy} takes. */");
    out.print(suppression);
    out.println("  public static final " + type + " " + conversion.constant() + " = new " + type + "() {");
    out.println("    @Override");
    out.println("    public Object convert(final Object sent) {");
    out.println("      return " + conversion.convert() + "((" + conversion.fromFq() + ") sent);");
    out.println("    }");
    out.println();
    out.println("    @Override");
    out.println("    public void check(final Object held, final Object converted, final Object sent) {");
    out.println("      check" + conversion.suffix() + "((" + written + ") held, (" + written + ") converted, sent);");
    out.println("    }");
    out.println();
    out.println("    @Override");
    out.println("    public void write(final Object held, final Object converted, final Object sent) {");
    out.println("      write" + conversion.suffix() + "((" + written + ") held, (" + written + ") converted, sent);");
    out.println("    }");
    if (!conversion.sentValues().isEmpty()) {
      out.println();
      out.println("    @Override");
      out.println("    public Object sentValue(final Object sent, final String property) {");
      out.println("      if (!(sent instanceof " + conversion.fromFq() + " __s)) return null;");
      out.println("      return switch (property) {");
      for (final var value : conversion.sentValues().entrySet()) {
        out.println("        case " + literal(value.getKey()) + " -> " + value.getValue() + ";");
      }
      out.println("        default -> null;");
      out.println("      };");
      out.println("    }");
    }
    out.println("  };");
    out.println();
  }

  /**
   * The static {@code editPatchInto(target, partial)} of an edit mapper's bridge, whose body is
   * {@code statements}: a null partial sends nothing.
   */
  private static void emitEditPatchInto(
    final PrintWriter out,
    final String suppression,
    final String sourceFq,
    final String targetFq,
    final List<String> statements
  ) {
    out.println("  /**");
    out.println("   * Writes into {@code target} what {@code partial} sends, as into writes it, and returns");
    out.println("   * {@code target}: a property whose row reads a value of the partial that is null is not");
    out.println("   * written, and neither is a null value.");
    out.println("   */");
    out.print(suppression);
    out.println(
      "  public static " + targetFq + " editPatchInto(final " + targetFq + " target, final " + sourceFq + " partial) {"
    );
    out.println("    if (target == null) throw new NullPointerException(\"target\");");
    out.println("    if (partial == null) return target;");
    for (final var statement : statements) out.println("    " + statement);
    out.println("  }");
    out.println();
  }

  /**
   * The bridge's {@code into(target, source)}, whose body is {@code statements}: a null target or
   * source is refused by name, as {@code TwoWayMapper.into} refuses it, before anything converts.
   */
  private static void emitInto(
    final PrintWriter out,
    final String suppression,
    final String sourceFq,
    final String targetFq,
    final List<String> statements
  ) {
    out.println("  /**");
    out.println("   * Writes into {@code target} the value {@code forward(source)} gives each property this bridge");
    out.println("   * writes, through the setter the property's type chooses, and returns {@code target}. A");
    out.println("   * container the target holds is refilled in place where it can be changed, and replaced");
    out.println("   * through the setter where it cannot.");
    out.println("   */");
    out.print(suppression);
    out.println(
      "  public static " + targetFq + " into(final " + targetFq + " target, final " + sourceFq + " source) {"
    );
    out.println("    if (target == null) throw new NullPointerException(\"target\");");
    out.println("    if (source == null) throw new NullPointerException(\"source\");");
    for (final var statement : statements) out.println("    " + statement);
    out.println("  }");
    out.println();
  }

  /**
   * The access of a guarded bridge's path-carrying overloads: package-private when every bridge
   * that can call them shares this bridge's package, public otherwise. Those callers are the
   * bridges whose source lies on a cycle with this one's source, each emitted beside its source or
   * beside its carrier.
   */
  private String pathOverloadAccess(final TypeElement source, final String pkg) {
    final var elements = processingEnv.getElementUtils();
    for (final var name : reachableFrom(source)) {
      final var type = elements.getTypeElement(name);
      if (type == null || !onOneCycle(source, type)) continue;
      if (!elements.getPackageOf(type).getQualifiedName().contentEquals(pkg)) return "public ";
    }
    final var configs = new HashMap<TypePair, BridgeConfig>(deferredConfigs);
    configs.putAll(configsByPair);
    for (final var entry : configs.entrySet()) {
      final var carrier = entry.getValue().carrierFq();
      final var other = elements.getTypeElement(entry.getKey().sourceFq());
      if (carrier == null || other == null || !onOneCycle(source, other)) continue;
      final var carrierType = elements.getTypeElement(carrier);
      if (carrierType == null || !elements.getPackageOf(carrierType).getQualifiedName().contentEquals(pkg)) {
        return "public ";
      }
    }
    return "";
  }

  /** Whether a call to {@code ref} from the code being emitted passes the active path. */
  private boolean threads(final String ref) {
    return pathArg != null && threadedRefs.contains(ref);
  }

  /**
   * A call to {@code ref}'s {@code direction} on {@code arg}, passing the active path if it takes
   * one.
   */
  private String subCall(final String ref, final String direction, final String arg) {
    return ref + "." + direction + "(" + arg + (threads(ref) ? ", " + pathArg : "") + ")";
  }

  /** {@code ref}'s {@code direction} as a function, passing the active path if it takes one. */
  private String subFunction(final String ref, final String direction) {
    return threads(ref) ? "__el -> " + subCall(ref, direction, "__el") : ref + "::" + direction;
  }

  /** The extra parameter of a helper whose element conversion takes the active path. */
  private String pathParameter(final String ref) {
    return threads(ref) ? ", final " + PATH_TYPE + " __path" : "";
  }

  // Read field `f` from `var`: `var.f()` for a record, `var.getF()` / `var.isF()` for a POJO.
  private String readExpr(final TypeElement owner, final String var, final Field f) {
    if (owner.getKind() == ElementKind.RECORD) return var + "." + f.name() + "()";
    return var + "." + getterName(owner, f.name(), f.type()) + "()";
  }

  /**
   * Which rung the rebuild of a target will use, with whatever member the choice turned on.
   *
   * <p>The emitted rebuild and the check that a transform fits have to agree about this. A field is
   * read through its getter and written through whichever member the rebuild picks, and those are
   * different types often enough to matter: a setter may be declared wider than the getter, and a
   * builder method may be declared narrower. Deciding it twice lets the check judge a row against a
   * member the emission never writes through, which either refuses a row that would have compiled
   * or accepts one that will not.
   */
  private record Rebuild(
    Kind kind,
    ExecutableElement constructor,
    TypeElement builderType,
    Map<String, ExecutableElement> adders
  ) {
    private Rebuild(final Kind kind, final ExecutableElement constructor, final TypeElement builderType) {
      this(kind, constructor, builderType, Map.of());
    }

    /**
     * This rebuild, filling each collection {@code adders} names through that adder where it is a
     * setters rebuild; any other rebuild takes each collection whole.
     */
    Rebuild withAdders(final Map<String, ExecutableElement> chosen) {
      return kind != Kind.SETTERS || chosen.isEmpty() ? this : new Rebuild(kind, constructor, builderType, chosen);
    }

    private enum Kind {
      RECORD,
      CONSTRUCTOR,
      BUILDER,
      // A no-arg constructor and setters; a collection is filled through the owner's adder, where
      // the rebuild names one.
      SETTERS,
      NONE,
    }
  }

  /**
   * Runs the same ladder the rebuild runs, and stops where it would stop. Consulted before the
   * emission so the check can ask what the emission will do rather than model it.
   *
   * <p>AUTO takes the first strategy in {@link BeanWriteStrategy#AUTO_ORDER} the target offers,
   * which is the order the runtime writer takes, so a bean offering several ways to be built is
   * built the same way by the bridge and by {@code Telescope.mapper}. A forced strategy is tried
   * alone.
   *
   * <p>A constructor counts when the bridge, emitted into {@code bridgePackage}, can call it: a
   * public one, or a package-private or protected one declared in that package. The runtime writer
   * calls any no-arg constructor, and a forced constructor of any access, through a private lookup;
   * a private one is the part of that the generated code cannot reach.
   */
  private Rebuild rebuildFor(
    final TypeElement to,
    final List<Field> toFields,
    final String writeStrategy,
    final PackageElement bridgePackage
  ) {
    if (to.getKind() == ElementKind.RECORD) return new Rebuild(Rebuild.Kind.RECORD, null, null);
    final var auto = "AUTO".equals(writeStrategy);
    final var names = toFields.stream().map(Field::name).toList();
    final var constructor = auto ? nameMatchedConstructor(to, names) : namedConstructor(to, toFields, bridgePackage);
    final var hasNoArgConstructor = hasNoArgConstructorFrom(to, bridgePackage);
    final var builder = staticBuilderMethod(to);
    final var builderType =
      builder != null && builder.getReturnType().getKind() == TypeKind.DECLARED
        ? (TypeElement) ((DeclaredType) builder.getReturnType()).asElement()
        : null;
    final var strategy = switch (writeStrategy) {
      case "CONSTRUCTOR" -> constructor != null ? BeanWriteStrategy.CONSTRUCTOR : null;
      case "BUILDER" -> builderType != null ? BeanWriteStrategy.BUILDER : null;
      case "SETTERS" -> hasNoArgConstructor ? BeanWriteStrategy.SETTERS : null;
      default -> autoBeanStrategy(
        to,
        names,
        name -> toFields.get(names.indexOf(name)).type(),
        hasNoArgConstructor
      ).orElse(null);
    };
    if (strategy == null) return new Rebuild(Rebuild.Kind.NONE, null, null);
    return switch (strategy) {
      case BUILDER -> new Rebuild(Rebuild.Kind.BUILDER, null, builderType);
      case CONSTRUCTOR -> new Rebuild(Rebuild.Kind.CONSTRUCTOR, constructor, null);
      case SETTERS -> new Rebuild(Rebuild.Kind.SETTERS, null, null);
    };
  }

  /**
   * Whether {@code to} declares a no-arg constructor a bridge emitted into {@code bridgePackage}
   * can call.
   */
  private boolean hasNoArgConstructorFrom(final TypeElement to, final PackageElement bridgePackage) {
    for (final var ctor : ElementFilter.constructorsIn(to.getEnclosedElements())) {
      if (ctor.getParameters().isEmpty() && bindableFrom(ctor, bridgePackage)) return true;
    }
    return false;
  }

  /**
   * A constructor taking one parameter per field, every one named after a field, that a bridge
   * emitted into {@code bridgePackage} can call — the constructor a forced {@code CONSTRUCTOR}
   * strategy calls. AUTO asks {@link #nameMatchedConstructor} instead, which requires it to be
   * public and the only constructor of that arity, as the runtime writer does.
   */
  private ExecutableElement namedConstructor(
    final TypeElement to,
    final List<Field> toFields,
    final PackageElement bridgePackage
  ) {
    for (final var ctor : ElementFilter.constructorsIn(to.getEnclosedElements())) {
      if (!bindableFrom(ctor, bridgePackage) || ctor.getParameters().size() != toFields.size()) continue;
      var matched = true;
      for (final var p : ctor.getParameters()) {
        if (!hasField(toFields, p.getSimpleName().toString())) {
          matched = false;
          break;
        }
      }
      if (matched) return ctor;
    }
    return null;
  }

  /**
   * The type of the member a rebuild writes {@code field} through, or {@code null} when the ladder
   * reaches no rung or that rung has no member for it. A null answer leaves the caller with the
   * declared type, which is what it used before there was anything better to ask.
   */
  private TypeMirror writeSlotType(
    final TypeElement to,
    final Rebuild rebuild,
    final String field,
    final TypeMirror stored,
    final PackageElement callerPackage
  ) {
    return switch (rebuild.kind()) {
      case RECORD -> to
        .getRecordComponents()
        .stream()
        .filter(c -> c.getSimpleName().contentEquals(field))
        .<TypeMirror>map(Element::asType)
        .findFirst()
        .orElse(null);
      case CONSTRUCTOR -> rebuild
        .constructor()
        .getParameters()
        .stream()
        .filter(p -> p.getSimpleName().contentEquals(field))
        .<TypeMirror>map(Element::asType)
        .findFirst()
        .orElse(null);
      // The builder method is read as a member of the type builder() returns, so one a generic
      // builder declares with its variable takes the class builder() fixes the variable to.
      case BUILDER -> {
        final var builder = staticBuilderMethod(to);
        final var member = builderSetterMember(to, rebuild.builderType(), field);
        if (member == null || builder == null || !(builder.getReturnType() instanceof DeclaredType made)) {
          yield builderSetterParameter(to, rebuild.builderType(), field);
        }
        yield ((ExecutableType) processingEnv.getTypeUtils().asMemberOf(made, member)).getParameterTypes().getFirst();
      }
      // The emission writes the setter's name and lets Java bind the overload, so the slot is
      // whichever one it binds for the value being stored -- not the first of that name, which
      // makes the answer depend on declaration order while the emitted text does not.
      //
      // The two ways this can fail are different answers. Ambiguous means several bind equally, so
      // taking the first of that name would judge the row against whichever was written first --
      // the order-dependence this resolver was brought in to remove. There is no slot, and the
      // declared type stands.
      //
      // None means nothing binds at all, and there naming the setter is order-independent:
      // whichever
      // one it names, it does not take the value, so the answer is refuse either way. Handing that
      // back to the declared type gives up the refusal in the one case the member is what refuses.
      // A variable-arity setter the property's value spreads into takes one value as its
      // component, which is what the emitted call passes, so the component is the slot.
      //
      // The named setter is read as a member of `to`, so one a superclass declares takes the type
      // `to` fixes the superclass's variable to.
      case SETTERS -> {
        final var choice = setterChoice(to, field);
        if (choice.spreads()) yield choice.argument();
        yield switch (resolvedFn(to, "set" + capitalize(field), stored, callerPackage)) {
          case Resolution.Bound bound -> bound.member().getParameterTypes().getFirst();
          case Resolution.Ambiguous ignored -> null;
          case Resolution.None ignored -> choice.member() == null
            ? null
            : (
                (ExecutableType) processingEnv.getTypeUtils().asMemberOf((DeclaredType) to.asType(), choice.member())
              ).getParameterTypes().getFirst();
        };
      }
      case NONE -> null;
    };
  }

  /**
   * The expression that rebuilds {@code to}, emitted from the rung {@code rebuild} chose.
   *
   * <p>It reads {@code writeStrategy} only to say which rung was asked for when none applied, and,
   * where {@code to} is a side of the pair of {@code annotationSite} and {@code pairTarget}, to
   * refuse a setters strategy asked for with no setter for a property in {@code written}, the
   * properties the bridge writes into {@code to}. The ladder itself, and records always taking
   * their canonical constructor whatever the strategy, are {@link #rebuildFor}'s. {@code
   * pairTarget} is null where {@code to} is an object a path steps through, which the path's plan
   * has already held to its strategy, and {@code written} then holds the one property the path
   * writes into it. Built through setters, a property in no {@code written} that has no setter is
   * left as the constructor leaves it, as the runtime writer leaves it.
   *
   * <p>The choice is made once, by {@link #rebuildFor}, and handed here rather than made again. A
   * transform is checked against the member this will write through, so a second run of the ladder
   * is a second answer that can differ from the one the check was given — and the row would then be
   * judged against a member nothing calls.
   */
  private String buildExpr(
    final TypeElement to,
    final Function<String, String> read,
    final List<Field> toFields,
    final String writeStrategy,
    final TypeElement annotationSite,
    final Rebuild rebuild,
    final String hoistInto,
    final Set<String> transformed,
    final Map<String, TypeMirror> transformGives,
    final Set<String> referenceValued,
    final TypeElement pairTarget,
    final Set<String> written
  ) {
    final var toFq = to.getQualifiedName().toString();
    // A setters strategy the bridge is told to take, rebuilding a side of the pair, with no setter
    // for a property it writes would drop the value. That is refused as the runtime refuses it,
    // before whether the bridge's package can call the no-argument constructor.
    final var heldToSetters =
      pairTarget != null && "SETTERS".equals(writeStrategy) && to.getKind() != ElementKind.RECORD;
    if (
      heldToSetters &&
      rebuild.kind() == Rebuild.Kind.NONE &&
      ElementFilter.constructorsIn(to.getEnclosedElements())
        .stream()
        .anyMatch(c -> c.getParameters().isEmpty())
    ) {
      for (final var f : toFields) {
        if (!written.contains(f.name()) || setterName(to, f.name()) != null) continue;
        error(annotationSite, settersDropMessage(annotationSite, pairTarget, to, f.name(), writeStrategy));
        return null;
      }
    }
    final var names = new ArrayList<String>(toFields.size());
    for (final var f : toFields) names.add(f.name());
    declaredNames = names;
    switch (rebuild.kind()) {
      case RECORD -> {
        final var slots = new ArrayList<CtorSlot>();
        for (final var c : to.getRecordComponents()) {
          final var name = c.getSimpleName().toString();
          final var gives = transformed.contains(name) ? transformGives.get(name) : null;
          final var value = read.apply(name);
          final var held = heldAs(c.asType());
          final var checked = writtenResult(value, gives, held, to, name);
          slots.add(new CtorSlot(name, c.asType(), checked));
        }
        return construct(to, slots, hoistInto);
      }
      case CONSTRUCTOR -> {
        final var slots = new ArrayList<CtorSlot>();
        for (final var pa : rebuild.constructor().getParameters()) {
          final var name = pa.getSimpleName().toString();
          final var gives = transformed.contains(name) ? transformGives.get(name) : null;
          final var value = boxedIntoPrimitive(read.apply(name), gives, pa.asType(), to, toFields, name);
          final var held = heldAs(pa.asType());
          final var checked = writtenResult(value, gives, held, to, name);
          slots.add(new CtorSlot(name, pa.asType(), checked));
        }
        return construct(to, slots, hoistInto);
      }
      case BUILDER -> {
        final var builderType = rebuild.builderType();
        final var sb = new StringBuilder(toFq + ".builder()");
        final var marks = new LinkedHashMap<String, Integer>();
        for (final var f : toFields) {
          marks.put(f.name(), sb.length());
          final var method = builderSetter(to, builderType, f.name());
          // A property no strategy writes (a computed getter, a final field given its value where
          // it is declared) is skipped, as the runtime builder writer skips it. One that only a
          // strategy can set is refused: building without it would drop the value.
          if (method == null && !storedField(to, f.name())) continue;
          if (method == null) {
            error(
              annotationSite,
              "@Bridge: builder " +
                builderType.getQualifiedName() +
                " (target " +
                toFq +
                ") has no method for '" +
                f.name() +
                "'"
            );
            return null;
          }
          final var gives = transformed.contains(f.name()) ? transformGives.get(f.name()) : null;
          final var argument =
            gives == null
              ? boxedIntoPrimitive(
                  read.apply(f.name()),
                  null,
                  writeSlotType(to, rebuild, f.name(), null, null),
                  to,
                  toFields,
                  f.name()
                )
              : resultArgument(
                  read.apply(f.name()),
                  gives,
                  heldAs(writeSlotType(to, rebuild, f.name(), gives, null)),
                  to,
                  f.name()
                );
          sb.append(".").append(method).append("(").append(argument).append(")");
        }
        return wordsLast(sb, marks).append(".build()").toString();
      }
      case SETTERS -> {
        // A collection is filled through the owner's adder, where the rebuild names one, as the
        // runtime writer fills it.
        final var adders = rebuild.adders();
        final var sb = new StringBuilder("{ final var out = new " + toFq + "(); ");
        final var marks = new LinkedHashMap<String, Integer>();
        for (final var f : toFields) {
          marks.put(f.name(), sb.length());
          final var adder = adders.get(f.name());
          if (adder != null) {
            if (!written.contains(f.name())) continue;
            // Through ContainerCopy.add, which into defers while it builds the value it reads from,
            // so each adder runs once per element, on the target.
            sb
              .append(CONTAINER_COPY)
              .append(".add(out, ")
              .append(literal(f.name()))
              .append(", ")
              .append(read.apply(f.name()))
              .append(", ")
              .append(toFq)
              .append("::")
              .append(adder.getSimpleName())
              .append("); ");
            continue;
          }
          // A value of the field's own type is written through the setter, which has to take it;
          // a transformed value only has to fit the member, which the transform check decided.
          final var refusal = setterRefusal(to, f.name(), transformed.contains(f.name()));
          if (refusal != null) {
            // A chain is refused in its own words, which name no annotation.
            error(annotationSite, chainLane() ? refusal : "@Bridge: " + refusal);
            return null;
          }
          final var setter = setterName(to, f.name());
          // A property the bridge writes nothing into, of a side of the pair or of an object a path
          // steps through, is left as the constructor leaves it, as the runtime writer leaves a
          // property its setters strategy has no setter for, whether a hint names the strategy or
          // the shared order takes it.
          if (setter == null && !written.contains(f.name())) continue;
          if (setter == null) {
            error(
              annotationSite,
              onlyPrivateFields(to, toFields)
                ? PairingMessages.onlyPrivateFields(
                    processingEnv.getElementUtils().getBinaryName(to).toString(),
                    to.getSimpleName().toString()
                  )
                : pairTarget != null
                  ? settersDropMessage(annotationSite, pairTarget, to, f.name(), heldToSetters ? writeStrategy : null)
                  : "@Bridge: " + toFq + " has a no-arg constructor but no setter for '" + f.name() + "'"
            );
            return null;
          }
          // Every value is written through the setter chosen from the field's own type, as the
          // runtime writer chooses it. Where that setter has overloads, or the value is a
          // transform's result, it is first assigned to a local of the chosen parameter's type,
          // which binds that method; a cast would type a conditional on its own and unbox a null.
          // A transform's reference result bound for a primitive parameter is skipped when null,
          // as the runtime writer skips a null there.
          //
          // A transform result of a type wider than the chosen reference parameter is cast to it
          // and written through that setter: a runtime row can be typed to return such a type,
          // and the runtime writes it through the setter chosen from the field's type all the
          // same. Any other result the chosen parameter cannot take is passed as it is, and javac
          // binds the overload that takes it; no runtime row can be typed to return it.
          final var choice = setterChoice(to, f.name());
          final var value = read.apply(f.name());
          final var split = patchSplits.get(f.name());
          if (split != null && choice.argument() != null) {
            sb.append(splitWrite(split, setter, choice, to, f.name()));
            continue;
          }
          final var gives = transformed.contains(f.name()) ? transformGives.get(f.name()) : null;
          final var types = processingEnv.getTypeUtils();
          if (
            gives != null &&
            !mirrorProps().mentionsTypeVariable(gives) &&
            choice.argument() != null &&
            types.isAssignable(gives, choice.argument())
          ) {
            final var call = "{ final " + boundArgumentText(to, choice) + " __arg = __tv; out." + setter + "(__arg); }";
            if (choice.argument().getKind().isPrimitive() && !gives.getKind().isPrimitive() && chainLane()) {
              // A chain refuses the null the setter would be skipped for.
              sb.append("{ final ").append(gives).append(" __tv = ");
              sb.append(presentInto(value, to, f.name(), choice.argument())).append("; ").append(call).append(" } ");
            } else if (choice.argument().getKind().isPrimitive() && !gives.getKind().isPrimitive()) {
              sb.append("{ final ").append(gives).append(" __tv = ").append(value).append("; ");
              sb.append("if (__tv != null) ").append(call).append(" } ");
            } else {
              sb
                .append("{ final ")
                .append(gives)
                .append(" __tv = ")
                .append(value)
                .append("; ")
                .append(call)
                .append(" } ");
            }
          } else if (
            !transformed.contains(f.name()) &&
            choice.argument() != null &&
            choice.argument().getKind().isPrimitive() &&
            (!f.type().getKind().isPrimitive() || referenceValued.contains(f.name())) &&
            !mirrorProps().mentionsTypeVariable(f.type())
          ) {
            // A reference value bound for a primitive parameter is skipped when null, as the
            // runtime writer skips it, and otherwise unboxed into the chosen parameter's type; a
            // chain refuses the null.
            sb
              .append("{ final ")
              .append(boxedType(f.type()))
              .append(" __tv = ")
              .append(chainLane() ? presentInto(value, to, f.name(), choice.argument()) : value)
              .append("; if (__tv != null) { final ")
              .append(choice.argumentText())
              .append(" __arg = __tv; out.")
              .append(setter)
              .append("(__arg); } } ");
          } else if (
            choice.argument() != null &&
            choice.argument().getKind().isPrimitive() &&
            (reachesByCheck(gives, choice.argument()) || inferredIntoPrimitive(gives, choice.argument()))
          ) {
            // A result wider than the primitive parameter's wrapper is skipped when null, as the
            // runtime writer skips it, and otherwise checked against the wrapper and unboxed. A
            // result typed by its method's own variable is held as Object, which no instantiation
            // of the variable fails to fit.
            final var wrapper = boxedErasure(choice.argument());
            sb
              .append("{ final ")
              .append(mirrorProps().mentionsTypeVariable(gives) ? "Object" : gives.toString())
              .append(" __tv = ")
              .append(value)
              .append("; if (__tv != null) { final ")
              .append(choice.argumentText())
              .append(" __arg = (")
              .append(wrapper)
              .append(") ")
              .append(FIXED_CLASS)
              .append(".result(__tv, ")
              .append(wrapper)
              .append(".class, ")
              .append(types.erasure(to.asType()))
              .append(".class, ")
              .append(literal(f.name()))
              .append("); out.")
              .append(setter)
              .append("(__arg); } } ");
          } else if (castsToChosen(gives, choice.argument())) {
            // The local's type is the one the call binds the chosen setter by. A parameter with
            // type arguments is reached through a cast javac cannot check, which only this
            // local's declaration suppresses.
            final var bound = boundArgument(to, choice);
            final var boundText = boundArgumentText(to, choice);
            final var narrows = !types.isAssignable(gives, bound);
            final var unchecked = narrows && bound instanceof DeclaredType d && !d.getTypeArguments().isEmpty();
            sb
              .append("{ final ")
              .append(gives)
              .append(" __tv = ")
              .append(value)
              .append("; { ")
              .append(unchecked ? "@SuppressWarnings(\"unchecked\") " : "")
              .append("final ")
              .append(boundText)
              .append(" __arg = ")
              .append(
                narrows
                  ? "(" +
                    boundText +
                    ") " +
                    FIXED_CLASS +
                    ".result(__tv, " +
                    types.erasure(bound) +
                    ".class, " +
                    types.erasure(to.asType()) +
                    ".class, " +
                    literal(f.name()) +
                    ")"
                  : "__tv"
              )
              .append("; out.")
              .append(setter)
              .append("(__arg); } } ");
          } else if (!transformed.contains(f.name()) && choice.argumentType() != null) {
            sb
              .append("{ final ")
              .append(boundArgumentText(to, choice))
              .append(" __arg = ")
              .append(value)
              .append("; out.")
              .append(setter)
              .append("(__arg); } ");
          } else {
            sb.append("out.").append(setter).append("(").append(value).append("); ");
          }
        }
        return wordsLast(sb, marks).append("return out; }").toString();
      }
      case NONE -> {
        final var builderType = writeStrategy == null || "AUTO".equals(writeStrategy) ? usableBuilderType(to) : null;
        if (builderType != null) {
          // A builder passed over for want of a member, with nothing else to build the class by,
          // is refused as the runtime writer refuses it, naming what the builder cannot take.
          final var missing = new ArrayList<String>();
          for (final var f : toFields) {
            if (builderSetterParameter(to, builderType, f.name()) == null) missing.add(f.name());
          }
          error(
            annotationSite,
            PairingMessages.builderCannotCarry(
              processingEnv.getElementUtils().getBinaryName(to).toString(),
              processingEnv.getElementUtils().getBinaryName(builderType).toString(),
              missing,
              to.getSimpleName().toString()
            )
          );
          return null;
        }
        // A no-argument constructor that is neither public nor private is one a chain's generated
        // class, in another package, cannot call: the class is refused for that, not for lacking a
        // way in.
        final var unreachable =
          chainLane() &&
          (writeStrategy == null || "AUTO".equals(writeStrategy)) &&
          ElementFilter.constructorsIn(to.getEnclosedElements())
            .stream()
            .anyMatch(
              c ->
                c.getParameters().isEmpty() &&
                !c.getModifiers().contains(Modifier.PUBLIC) &&
                !c.getModifiers().contains(Modifier.PRIVATE)
            );
        error(
          annotationSite,
          unreachable
            ? PairingMessages.noReachableConstructor(toFq)
            : noStrategyMessage(annotationSite, toFq, writeStrategy)
        );
        return null;
      }
    }
    // A switch statement over an enum is not checked for exhaustiveness, so a rung added later
    // would fall through here and return the value meaning "already reported" -- emitting nothing
    // and saying nothing.
    throw new IllegalStateException("no emission for rebuild rung " + rebuild.kind());
  }

  /**
   * How the collections of one bridge's pair are tied to their owners: {@code target} the links of
   * the target's collections, which forward and {@code into} write, and {@code source} those of the
   * source's, which backward and {@code patchInto} write, by property; the constant each side's
   * writes hand {@code ContainerCopy}, by property; the declarations of those constants; and the
   * constant each direction points the elements of a value it builds back through, or null where it
   * points none.
   */
  private record PairLinks(
    Map<String, MirrorLinks.Link> target,
    Map<String, MirrorLinks.Link> source,
    Map<String, String> targetConstants,
    Map<String, String> sourceConstants,
    List<String> declarations,
    String forwardPointBack,
    String backwardPointBack,
    boolean collections
  ) {
    /** The adder each collection of a side is filled through, by property. */
    static Map<String, ExecutableElement> adders(final Map<String, MirrorLinks.Link> links) {
      final var adders = new LinkedHashMap<String, ExecutableElement>();
      for (final var link : links.values()) if (link.adder() != null) adders.put(link.property(), link.adder());
      return adders;
    }
  }

  /**
   * The {@link PairLinks} of the pair {@code source → target}, as the runtime mapper over the same
   * classes decides them, or null where a refusal was reported: an adder or remover the owner's
   * methods leave undecided, or a {@code backReference} row no collection of the pair takes, that
   * names a property of no owner's type, a property the element's conversion writes, or one with no
   * setter that takes the owner.
   */
  private PairLinks pairLinks(
    final TypeElement source,
    final TypeElement target,
    final List<Field> sourceFields,
    final List<Field> targetFields,
    final Map<String, String> renames,
    final Set<String> drops,
    final Map<String, String> viaMappers,
    final BridgeConfig cfg,
    final boolean lenient,
    final Rebuild targetRebuild,
    final Rebuild sourceRebuild
  ) {
    final var forward = new LinkedHashMap<String, TypeMirror>();
    final var backward = new LinkedHashMap<String, TypeMirror>();
    final var viaTargets = new HashSet<String>();
    for (final var sf : sourceFields) {
      if (drops.contains(sf.name())) continue;
      final var targetName = renames.getOrDefault(sf.name(), sf.name());
      if (!hasField(targetFields, targetName)) continue;
      final var tf = fieldByName(targetFields, targetName);
      forward.put(targetName, sf.type());
      backward.put(sf.name(), tf.type());
      if (viaMappers.containsKey(sf.name())) viaTargets.add(targetName);
    }
    final var links = mirrorLinks();
    final var rows = cfg.backReferences();
    final var rowTypes = cfg.backReferenceTypes();
    final var targetLinks = links.of(target, forward, viaTargets, rows, rowTypes, chainLane());
    final Map<String, MirrorLinks.Link> sourceLinks = lenient
      ? Map.of()
      : links.of(source, backward, viaMappers.keySet(), rows, rowTypes);
    for (final var side : List.of(targetLinks, sourceLinks)) {
      for (final var link : side.values()) {
        if (link.refusal() == null) continue;
        error(source, link.refusal());
        return null;
      }
    }
    // An adder or remover the owner's methods leave undecided is not used, in the runtime mapper's
    // words, once where both directions write the same collection.
    final var warned = new LinkedHashSet<String>();
    for (final var side : List.of(targetLinks, sourceLinks)) {
      for (final var link : side.values()) warned.addAll(link.warnings());
    }
    for (final var warning : warned) processingEnv.getMessager().printMessage(Diagnostic.Kind.WARNING, warning, source);
    for (final var link : targetLinks.values()) {
      final var pointers = pointersAt(target, link);
      if (pointers.isEmpty()) continue;
      pointerTargets
        .computeIfAbsent(
          new TypePair(link.sent().getQualifiedName().toString(), link.element().getQualifiedName().toString()),
          ignored -> new LinkedHashSet<>()
        )
        .addAll(pointers);
    }
    for (final var link : sourceLinks.values()) {
      final var pointers = pointersAt(source, link);
      if (pointers.isEmpty()) continue;
      pointerSources
        .computeIfAbsent(
          new TypePair(link.element().getQualifiedName().toString(), link.sent().getQualifiedName().toString()),
          ignored -> new LinkedHashSet<>()
        )
        .addAll(pointers);
    }
    final var sourceName = source.getSimpleName().toString();
    final var targetName = target.getSimpleName().toString();
    for (final var row : rows.entrySet()) {
      final var owners = new LinkedHashSet<String>();
      var taken = false;
      for (final var entry : List.of(Map.entry(target, targetLinks), Map.entry(source, sourceLinks))) {
        for (final var link : entry.getValue().values()) {
          if (!link.converted() || !link.element().getQualifiedName().contentEquals(row.getKey())) continue;
          owners.add(entry.getKey().getSimpleName().toString());
          if (!entry.getKey().getQualifiedName().contentEquals(rowTypes.get(row.getKey()))) continue;
          taken = true;
          final var element = link.element().getSimpleName().toString();
          final var getter = "get" + capitalize(row.getValue());
          if (links.fills(link.sent(), row.getValue())) {
            error(source, PairingMessages.backReferenceRowFilled(sourceName, targetName, element, getter));
            return null;
          }
          if (!links.setterTakes(link.element(), row.getValue(), entry.getKey())) {
            error(source, PairingMessages.backReferenceRowUnwritable(sourceName, targetName, element, getter));
            return null;
          }
        }
      }
      if (taken) continue;
      final var element = row.getKey().substring(row.getKey().lastIndexOf('.') + 1);
      final var getter = "get" + capitalize(row.getValue());
      final var type = rowTypes.get(row.getKey());
      error(
        source,
        owners.isEmpty()
          ? PairingMessages.backReferenceRowUnused(sourceName, targetName, element, getter)
          : PairingMessages.backReferenceRowNotOwner(
              sourceName,
              targetName,
              element,
              getter,
              type.substring(type.lastIndexOf('.') + 1),
              List.copyOf(owners)
            )
      );
      return null;
    }
    final var declarations = new ArrayList<String>();
    final var targetConstants = constants(target, targetLinks, "INTO_LINKS_", declarations);
    final var sourceConstants = constants(source, sourceLinks, "SOURCE_LINKS_", declarations);
    final var forwardPointBack = pointBack(targetLinks, targetConstants, targetRebuild, "FORWARD_LINKS", declarations);
    final var backwardPointBack = lenient
      ? null
      : pointBack(sourceLinks, sourceConstants, sourceRebuild, "BACKWARD_LINKS", declarations);
    // What explain() reports for each collection, as the runtime mapper over the same rows reports
    // it: once where both directions write the same collection of the same class.
    final var nodes = new LinkedHashSet<String>();
    for (final var side : List.of(Map.entry(target, targetLinks), Map.entry(source, sourceLinks))) {
      for (final var link : side.getValue().values()) nodes.add(collectionNode(side.getKey(), link));
    }
    final var targetFq = processingEnv.getTypeUtils().erasure(target.asType()).toString();
    for (final var through : elementsThrough.entrySet())
      nodes.add(
        "new io.github.eschizoid.telescope.introspection.OpticNode.ElementsThrough(" +
          targetFq +
          ".class, " +
          literal(renames.getOrDefault(through.getKey(), through.getKey())) +
          ", " +
          literal(through.getValue()) +
          ")"
      );
    if (!nodes.isEmpty()) declarations.add(
      "  static final java.util.List<io.github.eschizoid.telescope.introspection.OpticNode> COLLECTIONS =" +
        " java.util.List.of(" +
        String.join(", ", nodes) +
        ");"
    );
    return new PairLinks(
      targetLinks,
      sourceLinks,
      targetConstants,
      sourceConstants,
      declarations,
      forwardPointBack,
      backwardPointBack,
      !nodes.isEmpty()
    );
  }

  /**
   * The expression building the {@code OpticNode.CollectionWrite} {@code explain()} reports for
   * {@code link}, a collection of {@code owner}: with the {@code mappedBy} back-reference only
   * where the runtime's policy answers it, as the runtime mapper reports it.
   */
  private String collectionNode(final TypeElement owner, final MirrorLinks.Link link) {
    final var types = processingEnv.getTypeUtils();
    final var ownerFq = types.erasure(owner.asType()).toString();
    final var head =
      "new io.github.eschizoid.telescope.introspection.OpticNode.CollectionWrite(" +
      ownerFq +
      ".class, " +
      literal(link.property()) +
      ", " +
      types.erasure(link.element().asType()) +
      ".class, " +
      (link.adderSignature() == null ? "null" : literal(link.adderSignature())) +
      ", " +
      (link.removerSignature() == null ? "null" : literal(link.removerSignature())) +
      ", ";
    final var back = link.backReference();
    final var unused = ", " + (link.unused() == null ? "null" : literal(link.unused())) + ")";
    if (back.property() == null) return head + "null, null" + unused;
    final var with = head + literal(back.property()) + ", " + literal(back.source().name()) + unused;
    if (link.mappedBy() == null) return with;
    return (
      "(" +
      literal(link.mappedBy()) +
      ".equals(" +
      CONTAINER_COPY +
      ".backReference(" +
      ownerFq +
      ".class, " +
      literal(link.property()) +
      ")) ? " +
      with +
      " : " +
      head +
      "null, null" +
      unused +
      ")"
    );
  }

  /**
   * Declares in {@code declarations} a {@code ContainerCopy.Links} constant, named {@code prefix}
   * and the property, for each collection of {@code owner} whose elements {@code links} tie to it,
   * and answers the constants by property.
   */
  private Map<String, String> constants(
    final TypeElement owner,
    final Map<String, MirrorLinks.Link> links,
    final String prefix,
    final List<String> declarations
  ) {
    final var constants = new LinkedHashMap<String, String>();
    final var types = processingEnv.getTypeUtils();
    final var ownerFq = types.erasure(owner.asType()).toString();
    for (final var link : links.values()) {
      if (!link.ties()) continue;
      final var name = prefix + link.property().toUpperCase(Locale.ROOT);
      final var elementFq = types.erasure(link.element().asType()).toString();
      final var held = ownerFq + "::" + getterName(owner, link.property(), propertyMember(owner, link.property()));
      final var adder = link.adder() == null ? "null" : ownerFq + "::" + link.adder().getSimpleName();
      final var remover = link.remover() == null ? "null" : ownerFq + "::" + link.remover().getSimpleName();
      final var back = link.backReference().property();
      final String expression;
      if (link.mappedBy() != null) {
        expression =
          CONTAINER_COPY +
          ".<" +
          ownerFq +
          ", " +
          elementFq +
          ">links(" +
          ownerFq +
          ".class, " +
          literal(link.property()) +
          ", " +
          literal(link.mappedBy()) +
          ", " +
          held +
          ", " +
          adder +
          ", " +
          remover +
          ", " +
          backRead(elementFq, link.mappedBy()) +
          ", " +
          backWrite(elementFq, link.mappedBy()) +
          ", null, null)";
      } else {
        expression =
          CONTAINER_COPY +
          ".<" +
          ownerFq +
          ", " +
          elementFq +
          ">links(" +
          held +
          ", " +
          adder +
          ", " +
          remover +
          ", " +
          (back == null ? "null" : backRead(elementFq, back)) +
          ", " +
          (back == null ? "null" : backWrite(elementFq, back)) +
          ")";
      }
      declarations.add("  private static final " + CONTAINER_COPY + ".Links " + name + " = " + expression + ";");
      constants.put(link.property(), name);
    }
    return constants;
  }

  /**
   * Declares the {@code ContainerCopy.Links[]} constant {@code name} a direction points the
   * elements of each value it builds back through: each collection of the side with a
   * back-reference that no adder of the rebuild sets. Null where there is none.
   */
  private static String pointBack(
    final Map<String, MirrorLinks.Link> links,
    final Map<String, String> constants,
    final Rebuild rebuild,
    final String name,
    final List<String> declarations
  ) {
    final var pointed = new ArrayList<String>();
    for (final var link : links.values()) {
      final var points = link.backReference().property() != null;
      final var adderSets = link.adder() != null && rebuild.kind() == Rebuild.Kind.SETTERS;
      if (points && !adderSets) pointed.add(constants.get(link.property()) + ".withoutAdder()");
    }
    if (pointed.isEmpty()) return null;
    declarations.add(
      "  private static final " +
        CONTAINER_COPY +
        ".Links[] " +
        name +
        " = new " +
        CONTAINER_COPY +
        ".Links[] { " +
        String.join(", ", pointed) +
        " };"
    );
    return name;
  }

  private static String backRead(final String elementFq, final String property) {
    return elementFq + "::get" + capitalize(property);
  }

  private static String backWrite(final String elementFq, final String property) {
    return elementFq + "::set" + capitalize(property);
  }

  /**
   * The properties of {@code link}'s converted elements whose type is exactly {@code owner}'s
   * class, where the owner's adder or a declared back-reference points them at the owner; empty
   * otherwise.
   */
  private List<String> pointersAt(final TypeElement owner, final MirrorLinks.Link link) {
    if (!link.converted() || link.sent() == null) return List.of();
    if (link.adder() == null && link.backReference().property() == null) return List.of();
    final var types = processingEnv.getTypeUtils();
    final var ownerType = types.erasure(owner.asType());
    final var found = new ArrayList<String>();
    for (final var property : mirrorProps().properties(link.element().asType())) {
      if (types.isSameType(types.erasure(property.member()), ownerType)) found.add(property.name());
    }
    return found;
  }

  /** The collection links of this processing environment's classes. */
  private MirrorLinks mirrorLinks() {
    return new MirrorLinks(processingEnv.getElementUtils(), processingEnv.getTypeUtils(), mirrorProps());
  }

  /** The type property {@code name} of {@code owner} is declared as, as a member of it. */
  private TypeMirror propertyMember(final TypeElement owner, final String name) {
    for (final var property : mirrorProps().properties(owner.asType())) {
      if (property.name().equals(name)) return property.member();
    }
    return null;
  }

  /**
   * {@code body}, a forward or backward method body, returning its value once {@code ContainerCopy}
   * has pointed the elements of each collection {@code links} names back at it; {@code body} as it
   * is where {@code links} is null.
   */
  private static String pointingBack(final String body, final String links) {
    if (links == null) return body;
    final var call = CONTAINER_COPY + ".pointedBack(";
    if (!body.startsWith("{")) return call + body + ", " + links + ")";
    final var at = body.lastIndexOf("return ");
    final var end = body.lastIndexOf(';');
    return (
      body.substring(0, at) +
      "return " +
      call +
      body.substring(at + "return ".length(), end) +
      ", " +
      links +
      ")" +
      body.substring(end)
    );
  }

  /**
   * The statements of the bridge's {@code into(target, source)}, which update {@code target} in
   * place as {@code TwoWayMapper.into} does, or null where generated code cannot: a property in
   * {@code names} other than a container has no setter that the runtime writer chooses from the
   * property's type and that takes a value of that type without a cast. A record has no setter at
   * all, so it never has an {@code into}. A variable-arity setter is passed the one value, which
   * javac spreads into an array as the runtime writer does.
   *
   * <p>Each property in {@code names}, the ones the bridge writes, takes the value {@code
   * forward(source)} gives it, read back through its getter. Every value is read before the first
   * write, and so is every container the target holds for a container property, so a getter that
   * throws leaves {@code target} as it was; a container property nothing can write is refused by
   * name before the first write too, by {@code ContainerCopy.refuseUnwritable}. A container
   * property is written by {@code ContainerCopy.refill}, which refills the container the target
   * holds where that can be changed and otherwise answers that the setter writes it, the rule
   * {@code CollectionWrites.intoWrite} decides for both paths. {@code links} gives, by property,
   * how each collection's elements are tied to the target, and {@code linkConstants} the constant
   * holding those links, which each container write hands {@code ContainerCopy}: a collection with
   * an adder is filled through it. Where {@code produceAdds} is true, {@code produce} builds its
   * value through those adders, so it is built by {@code ContainerCopy.deferAdders}, which runs no
   * adder on it and hands back what each adder was to be handed. Container properties are written
   * first, those with no setter before those with one, and every other property after them.
   *
   * <p>Every other property is written through the setter the property's type chooses, the rule the
   * runtime writer applies; where the name has overloads the value is first assigned to a local of
   * that setter's parameter type, which binds that method whatever javac would bind for the value's
   * own type. A value of a wrapper class bound for a primitive parameter is skipped when null, as
   * the runtime writer skips it.
   *
   * <p>{@code elementWrites} gives, by property name, the expression of the conversion of a
   * collection's elements where a generated bridge writes them in place, which each container write
   * hands {@code ContainerCopy}, and {@code sentReads} the expression reading the source's
   * container that property was converted from, read once into a local; a property neither names is
   * handed null. Where {@code checkOnly} is true the statements read and check as the write would,
   * before it writes, and write nothing.
   *
   * <p>{@code versionReads} gives, by version property of the target, the expression reading the
   * version the source sends for it; each is compared with the target's first among the checks.
   */
  private List<String> intoStatements(
    final TypeElement source,
    final TypeElement pairTarget,
    final TypeElement target,
    final List<Field> targetFields,
    final List<String> names,
    final Map<String, MirrorLinks.Link> links,
    final Map<String, String> linkConstants,
    final boolean produceAdds,
    final String produce,
    final Map<String, String> sentFlags,
    final Map<String, String> elementWrites,
    final Map<String, String> sentReads,
    final boolean checkOnly,
    final Map<String, String> versionReads
  ) {
    final var reads = new ArrayList<String>();
    final var checks = new ArrayList<>(versionStatements(target, targetFields, "target", versionReads));
    final var unset = new ArrayList<String>();
    final var set = new ArrayList<String>();
    final var others = new ArrayList<String>();
    final var named = String.join(
      ", ",
      literal(source.getSimpleName().toString()),
      literal(pairTarget.getSimpleName().toString())
    );
    final var targetFq = processingEnv.getTypeUtils().erasure(target.asType()).toString();
    final var defers =
      produceAdds && names.stream().anyMatch(name -> links.containsKey(name) && links.get(name).adder() != null);
    if (defers) {
      reads.add(
        "final var __deferred = " + CONTAINER_COPY + ".deferAdders(" + targetFq + ".class, () -> " + produce + ");"
      );
      reads.add("final var __produced = __deferred.value();");
    } else {
      reads.add("final var __produced = " + produce + ";");
    }
    final var writes = new CollectionWrites<>(mirrorProps());
    var index = 0;
    for (final var name : names) {
      final var field = fieldByName(targetFields, name);
      final var link = links.get(name);
      final var adder = link == null ? null : link.adder();
      final var tied = linkConstants.getOrDefault(name, "null");
      final var local = "__in" + index;
      final var held = "__held" + index++;
      final var container = adder != null || writes.refilledInPlace(field.type());
      reads.add(
        adder != null && defers
          ? "final " + field.type() + " " + local + " = __deferred.elements(" + literal(name) + ");"
          : "final var " + local + " = " + readExpr(target, "__produced", field) + ";"
      );
      // patchInto writes a property only where the partial sent it, and refuses by name, before
      // anything is written, a sent one generated code cannot write, as the runtime refuses it.
      final var sent = sentFlags == null ? null : sentFlags.get(name);
      // The operation a container refusal names: patchInto where a property is written only where
      // the partial sent it, into otherwise.
      final var operation = literal(sentFlags == null ? "into" : "patchInto");
      final var choice = setterChoice(target, name);
      final var unwritable =
        (choice.member() == null && !container) ||
        (choice.member() != null && setterRefusal(target, name, false) != null);
      if (unwritable) {
        if (sent == null) return null;
        checks.add(
          "if (" +
            sent +
            ") { throw new IllegalArgumentException(" +
            literal(
              PairingMessages.patchIntoPropertyUnwritable(
                source.getSimpleName().toString(),
                pairTarget.getSimpleName().toString(),
                target.getSimpleName().toString(),
                name
              )
            ) +
            "); }"
        );
        continue;
      }
      final var setterWrite = choice.member() == null ? null : setterWrite(choice, field, local);
      if (!container) {
        others.add(guardedBy(sent, setterWrite));
        continue;
      }
      final var hasSetter = setterWrite != null ? "true" : "false";
      final var elements = elementWrites.getOrDefault(name, "null");
      final var suffix = held.substring("__held".length());
      // What the container policy's check prepares for this property's write, handed back to it.
      final var prepared = "__prepared" + suffix;
      // The source's container this property's value was converted from.
      final var sentRead = sentReads.get(name);
      final var sentLocal = sentRead == null ? "null" : "__sent" + suffix;
      reads.add("final var " + held + " = " + readExpr(target, "target", field) + ";");
      if (sentRead != null) reads.add("final Object " + sentLocal + " = " + sentRead + ";");
      reads.add("Object " + prepared + " = null;");
      checks.add(
        guardedBy(
          sent,
          prepared +
            " = " +
            CONTAINER_COPY +
            ".refuseUnwritable(" +
            operation +
            ", " +
            held +
            ", " +
            local +
            ", " +
            hasSetter +
            ", " +
            tied +
            ", " +
            named +
            ", " +
            literal(target.getSimpleName().toString()) +
            ", " +
            literal(name) +
            ", target, " +
            elements +
            ", " +
            sentLocal +
            ");"
        )
      );
      final var call =
        CONTAINER_COPY +
        ".refill(" +
        operation +
        ", " +
        named +
        ", target, " +
        literal(name) +
        ", " +
        held +
        ", " +
        local +
        ", " +
        hasSetter +
        ", " +
        tied +
        ", " +
        elements +
        ", " +
        sentLocal +
        ", " +
        prepared +
        ")";
      if (setterWrite == null) unset.add(guardedBy(sent, call + ";"));
      else set.add(guardedBy(sent, "if (!" + call + ") { " + setterWrite + " }"));
    }
    final var statements = new ArrayList<>(reads);
    statements.addAll(checks);
    if (checkOnly) return statements;
    statements.addAll(unset);
    statements.addAll(set);
    statements.addAll(others);
    statements.add("return target;");
    return statements;
  }

  /**
   * By version property of the target, the expression reading the version the source sends for it
   * from {@code from}, a source held as that expression, for each of {@code versionChecks}; where
   * {@code nullable} names a variable, the read is null where that variable is.
   */
  private Map<String, String> versionReads(
    final TypeElement source,
    final Map<String, Field> versionChecks,
    final String from,
    final String nullable
  ) {
    final var reads = new LinkedHashMap<String, String>();
    for (final var check : versionChecks.entrySet()) {
      final var read = readExpr(source, from, check.getValue());
      reads.put(check.getKey(), nullable == null ? read : nullable + " == null ? null : " + read);
    }
    return reads;
  }

  /** As {@link #versionReads(TypeElement, Map, String, String)}, from a source that is not null. */
  private Map<String, String> versionReads(
    final TypeElement source,
    final Map<String, Field> versionChecks,
    final String from
  ) {
    return versionReads(source, versionChecks, from, null);
  }

  /**
   * The statements comparing each version {@code versionReads} reads with the one {@code held}, a
   * target held as that variable, holds, through {@code ContainerCopy.checkVersion}, before
   * anything is written; a version the source does not send is not compared.
   */
  private List<String> versionStatements(
    final TypeElement target,
    final List<Field> targetFields,
    final String held,
    final Map<String, String> versionReads
  ) {
    final var statements = new ArrayList<String>();
    for (final var read : versionReads.entrySet()) {
      final var name = read.getKey();
      statements.add(
        "{ final Object __sentVersion = " +
          read.getValue() +
          "; if (__sentVersion != null) " +
          CONTAINER_COPY +
          ".checkVersion(" +
          held +
          ", " +
          literal(name) +
          ", " +
          readExpr(target, held, fieldByName(targetFields, name)) +
          ", __sentVersion); }"
      );
    }
    return statements;
  }

  /** {@code statement}, run only where {@code sent} holds, or always where it is null. */
  private static String guardedBy(final String sent, final String statement) {
    return sent == null ? statement : "if (" + sent + ") { " + statement + " }";
  }

  /** The two conditions joined, either of which may be null for one that always holds. */
  private static String joinedFlag(final String first, final String second) {
    if (first == null) return second == null ? "true" : second;
    return second == null ? first : first + " && " + second;
  }

  /**
   * For an edit mapper, by target property, the condition over {@code partial} under which the
   * partial sends the property: the value its row reads is not null. A property whose row reads a
   * primitive, or reads nothing of the partial, as a {@code compute} or {@code constant} row does,
   * has none. A source path is read into {@code prelude}'s locals once, each null where the object
   * above it is.
   */
  private Map<String, String> editSentByPartial(
    final TypeElement source,
    final TypeElement target,
    final List<Field> sourceFields,
    final List<Field> targetFields,
    final Map<String, String> renames,
    final BridgeConfig cfg,
    final List<SourcePathPlan> sourcePaths,
    final Set<String> drops,
    final List<String> prelude
  ) {
    final var sent = new LinkedHashMap<String, String>();
    for (final var sf : sourceFields) {
      if (drops.contains(sf.name())) continue;
      final var targets = new ArrayList<String>();
      targets.add(renames.getOrDefault(sf.name(), sf.name()));
      targets.addAll(cfg.renameFanouts().getOrDefault(sf.name(), List.of()));
      final var local = "__ps_" + sf.name();
      var read = false;
      for (final var name : targets) {
        if (!hasField(targetFields, name)) continue;
        if (sf.type().getKind().isPrimitive()) {
          sent.put(name, null);
          continue;
        }
        sent.put(name, local + " != null");
        read = true;
      }
      // Each property of the partial is read once, into a local the flags and the writes share.
      if (read) prelude.add(
        "final var " + local + " = partial == null ? null : " + readExpr(source, "partial", sf) + ";"
      );
    }
    for (final var path : sourcePaths) {
      final var methods = path.row().methods();
      var previous = "partial";
      for (var step = 0; step < methods.size(); step++) {
        final var local = "__ep" + path.index() + "_" + step;
        prelude.add(
          "final var " + local + " = " + previous + " == null ? null : " + previous + "." + methods.get(step) + "();"
        );
        previous = local;
      }
      sent.put(path.row().target(), previous + " != null");
    }
    return sent;
  }

  /**
   * The readers of the partial's container each container property of {@code intoSent} was
   * converted from, for an edit mapper's {@code patchInto}: the local {@link #editSentByPartial}
   * read the partial's property into.
   */
  private static Map<String, String> editSentReads(
    final Map<String, String> intoSent,
    final List<Field> sourceFields,
    final TypeElement source,
    final Map<String, String> renames
  ) {
    final var reads = new LinkedHashMap<String, String>();
    for (final var entry : intoSent.entrySet()) {
      String local = null;
      for (final var sf : sourceFields) {
        if (renames.getOrDefault(sf.name(), sf.name()).equals(entry.getKey())) local = "__ps_" + sf.name();
      }
      reads.put(entry.getKey(), local);
    }
    return reads;
  }

  /**
   * The statement writing {@code local}, the value of {@code field}, through the setter {@code
   * choice} names: through a local of the setter's parameter type where the name has overloads, and
   * skipped when null where a wrapper value is bound for a primitive parameter.
   */
  private static String setterWrite(final MirrorSetters.SetterChoice choice, final Field field, final String local) {
    final var setter = choice.member().getSimpleName();
    final var write =
      choice.argumentType() == null
        ? "target." + setter + "(" + local + ");"
        : "{ final " + choice.argumentType() + " __arg = " + local + "; target." + setter + "(__arg); }";
    final var guarded = choice.argument().getKind().isPrimitive() && !field.type().getKind().isPrimitive();
    return guarded ? "if (" + local + " != null) " + write : write;
  }

  /**
   * The parameter of the member the type of {@code field} of {@code to} chooses to write it
   * through: the setter {@link #setterChoice} picks, as a single value is passed to it, for a
   * setters rebuild, and {@code slot}, the member {@link #writeSlotType} names, for any other.
   */
  private TypeMirror chosenParameter(
    final TypeElement to,
    final Rebuild rebuild,
    final String field,
    final TypeMirror slot
  ) {
    if (rebuild.kind() != Rebuild.Kind.SETTERS) return slot;
    final var choice = setterChoice(to, field);
    return choice.member() == null ? null : choice.argument();
  }

  /**
   * Whether a result typed by a type variable its method declares, {@code gives}, is written into a
   * primitive {@code parameter}. The call is then passed where {@code Object} is taken, so javac
   * infers its variables from its argument and their bounds alone, and is checked and unboxed as a
   * result of a wider type is, a null result giving the parameter's default.
   */
  private boolean inferredIntoPrimitive(final TypeMirror gives, final TypeMirror parameter) {
    return (
      gives != null &&
      parameter != null &&
      parameter.getKind().isPrimitive() &&
      !gives.getKind().isPrimitive() &&
      mirrorProps().mentionsTypeVariable(gives)
    );
  }

  /**
   * Whether a conversion result of type {@code gives} is written into the primitive {@code
   * parameter} through the checked unboxing a result of a wider type takes, so that a null result
   * gives the parameter's default: a result typed by its method's own variable ({@link
   * #inferredIntoPrimitive}), or one of the parameter's own wrapper class, which unboxing alone
   * would turn a null into a {@code NullPointerException} for.
   */
  private boolean unboxedThroughCheck(final TypeMirror gives, final TypeMirror parameter) {
    return inferredIntoPrimitive(gives, parameter) || wrapperIntoPrimitive(gives, parameter);
  }

  /**
   * Whether {@code gives} is the wrapper class of a primitive that is {@code parameter}, a
   * primitive, or widens to it, as {@code Short} widens to {@code int}: unboxing it alone turns a
   * null into a {@code NullPointerException}, and no value of it fails a check of its class.
   */
  private boolean wrapperIntoPrimitive(final TypeMirror gives, final TypeMirror parameter) {
    if (gives == null || parameter == null || !parameter.getKind().isPrimitive()) return false;
    if (!(gives instanceof DeclaredType) || mirrorProps().mentionsTypeVariable(gives)) return false;
    final var types = processingEnv.getTypeUtils();
    final PrimitiveType unboxed;
    try {
      unboxed = types.unboxedType(gives);
    } catch (final IllegalArgumentException notAWrapper) {
      return false;
    }
    return types.isAssignable(unboxed, parameter);
  }

  /** The wrapper class of {@code primitive}, the type a null-gated call returning it gives. */
  private TypeMirror boxedResult(final TypeMirror primitive) {
    return processingEnv.getTypeUtils().boxedClass((PrimitiveType) primitive).asType();
  }

  /**
   * {@code value}, a conversion result of type {@code gives}, as it is written into {@code
   * parameter} of {@code property} of {@code owner}: a wrapper into its primitive, or one it widens
   * to, through the bridge's {@code __orElse}, which reads it once and gives the default for a
   * null; a result only a check of its class can show to fit, through {@code FixedClass}; any other
   * as it is.
   */
  private String writtenResult(
    final String value,
    final TypeMirror gives,
    final TypeMirror parameter,
    final TypeElement owner,
    final String property
  ) {
    if (wrapperIntoPrimitive(gives, parameter) && chainLane()) return presentInto(value, owner, property, parameter);
    if (wrapperIntoPrimitive(gives, parameter)) {
      final var kind = processingEnv.getTypeUtils().unboxedType(gives).getKind();
      orElseKinds.add(kind);
      return erasingBridge + ".__orElse(" + value + ", " + primitiveDefaultLiteral(kind).orElseThrow() + ")";
    }
    if (
      reachesByCheck(gives, parameter) || inferredIntoPrimitive(gives, parameter) || targetInferred(gives, parameter)
    ) {
      return checkedResult(value, parameter, owner, property);
    }
    return value;
  }

  /**
   * Whether a result typed by a variable its method declares and no parameter of the method names,
   * {@code gives}, is written into a reference {@code parameter} given no type arguments, other
   * than {@code Object}. Only the call's target then fixes the variable, so the cast javac writes
   * at the call is all the value meets; passed where {@code Object} is taken and checked by {@code
   * FixedClass.result}, a value of another class is refused with the message the runtime gives. A
   * parameter given type arguments keeps javac's cast, since a check of the value's class cannot
   * see them.
   */
  private boolean targetInferred(final TypeMirror gives, final TypeMirror parameter) {
    if (!(gives instanceof TypeVariable variable) || parameter == null || parameter.getKind().isPrimitive()) {
      return false;
    }
    if (!(variable.asElement().getEnclosingElement() instanceof ExecutableElement method)) return false;
    if (
      method
        .getParameters()
        .stream()
        .anyMatch(p -> mirrorProps().mentionsTypeVariable(p.asType()))
    ) return false;
    final var types = processingEnv.getTypeUtils();
    if (mirrorProps().mentionsTypeVariable(parameter) || !types.isSameType(parameter, types.erasure(parameter))) {
      return false;
    }
    final var object = processingEnv.getElementUtils().getTypeElement("java.lang.Object").asType();
    return !types.isSameType(parameter, object);
  }

  /**
   * {@code patch}'s value of {@code property}, a primitive the converted {@code partial} of type
   * {@code gives} is unboxed into: {@code partial} where {@code guard} is not null, its null as the
   * property's default, and the base's own value, {@code base}, otherwise, read as the primitive it
   * is. A setter skips a null result, so its write is split into a statement of its own, and the
   * value returned is not used.
   */
  private String patchUnboxed(
    final String property,
    final String guard,
    final String partial,
    final String base,
    final TypeMirror gives,
    final TypeMirror type
  ) {
    if (patchSetters) {
      patchSplits.put(property, new PatchSplit(guard, partial, base, gives));
      return base;
    }
    return "(" + guard + " != null ? " + writtenResult(partial, gives, type, patchOwner, property) + " : " + base + ")";
  }

  /**
   * The statement writing {@code split} through {@code setter}, whose chosen parameter is a
   * primitive: the base's value where the partial slot is null, and otherwise the converted value,
   * checked against its class where it is typed by its method's own variable, unless it is null.
   */
  private String splitWrite(
    final PatchSplit split,
    final String setter,
    final MirrorSetters.SetterChoice choice,
    final TypeElement owner,
    final String property
  ) {
    final var parameter = choice.argument();
    final var inferred = mirrorProps().mentionsTypeVariable(split.gives());
    final var wrapper = boxedErasure(parameter);
    final var converted = inferred
      ? "(" +
        wrapper +
        ") " +
        FIXED_CLASS +
        ".result(__tv, " +
        wrapper +
        ".class, " +
        processingEnv.getTypeUtils().erasure(owner.asType()) +
        ".class, " +
        literal(property) +
        ")"
      : "__tv";
    return (
      "if (" +
      split.guard() +
      " == null) { final " +
      choice.argumentText() +
      " __arg = " +
      split.base() +
      "; out." +
      setter +
      "(__arg); } else { final " +
      (inferred ? "Object" : split.gives().toString()) +
      " __tv = " +
      split.partial() +
      "; if (__tv != null) { final " +
      choice.argumentText() +
      " __arg = " +
      converted +
      "; out." +
      setter +
      "(__arg); } } "
    );
  }

  /**
   * Whether a conversion result of type {@code gives} reaches the member parameter {@code
   * parameter} only through a check of its class: both name no type variable, the result is a
   * reference the parameter does not take as it is, and an instance of the result's erasure can be
   * one of the parameter's class, its wrapper where it is primitive, which makes a cast between the
   * two legal: the parameter's class is a subtype of the result's erasure, or one of the two is an
   * interface and the other an interface or a class that is not final. The result's type arguments,
   * where it and the parameter are one class given arguments, fit the parameter's ({@link
   * PairingRules#argumentsFit}), since the check sees only the value's class. The result is then
   * written after {@code FixedClass.result} checks it, as the runtime checks it, and refused by
   * name otherwise.
   */
  private boolean reachesByCheck(final TypeMirror gives, final TypeMirror parameter) {
    if (gives == null || parameter == null || gives.getKind().isPrimitive()) return false;
    if (mirrorProps().mentionsTypeVariable(gives) || mirrorProps().mentionsTypeVariable(parameter)) return false;
    final var types = processingEnv.getTypeUtils();
    if (types.isAssignable(gives, parameter)) return false;
    return mayShareInstance(boxedErasure(parameter), types.erasure(gives)) && rules.argumentsFit(gives, parameter);
  }

  /**
   * The check of a value read for a transform: the class the transform takes, as the cast after the
   * check names it, what a call to {@code FixedClass.argument} takes after the value, and whether
   * the cast is unchecked, which it is where that class is given type arguments.
   */
  private record ArgumentCheck(String type, String arguments, boolean unchecked) {}

  /**
   * Whether a value of a property declared as {@code declared}, held as {@code held}, reaches a
   * transform taking {@code accepts} only through a check of its class: the property is declared
   * with a type variable, which the bridge holds as its erasure, and {@code accepts} is a class
   * naming no type variable that the value is not shown to be and that an instance of that erasure
   * can be: a subtype of it, or an interface where the other is an interface or a class that is not
   * final, as a cast between them is legal. The check sees the value's class alone, so the type
   * arguments a class is given are taken as the runtime takes them, unchecked. The value is then
   * handed over after {@code FixedClass.argument} checks it, as the runtime checks it, and refused
   * by name otherwise.
   */
  private boolean readsByCheck(final TypeMirror declared, final TypeMirror held, final TypeMirror accepts) {
    if (declared == null || held == null || accepts == null) return false;
    if (declared.getKind() != TypeKind.TYPEVAR || accepts.getKind().isPrimitive()) return false;
    if (mirrorProps().mentionsTypeVariable(accepts)) return false;
    final var types = processingEnv.getTypeUtils();
    if (types.isAssignable(held, accepts)) return false;
    return mayShareInstance(types.erasure(accepts), types.erasure(held));
  }

  /**
   * The check a value of {@code property} of {@code owner} takes before a transform taking {@code
   * accepts}.
   */
  private ArgumentCheck argumentCheck(final TypeMirror accepts, final TypeElement owner, final String property) {
    final var types = processingEnv.getTypeUtils();
    final var erased = types.erasure(accepts);
    return new ArgumentCheck(
      accepts.toString(),
      erased + ".class, " + types.erasure(owner.asType()) + ".class, " + literal(property),
      !types.isSameType(accepts, erased)
    );
  }

  /**
   * The parameter of the one-argument static method {@code name} of {@code owner} a call handed a
   * value held as {@code held} binds to, or, where none takes it, of the only such method; null
   * where there is neither.
   */
  private TypeMirror methodParameter(
    final String owner,
    final String name,
    final TypeMirror held,
    final PackageElement callerPackage
  ) {
    final var ownerEl = processingEnv.getElementUtils().getTypeElement(owner);
    if (ownerEl == null) return null;
    if (resolvedFn(ownerEl, name, held, callerPackage) instanceof Resolution.Bound bound) {
      return bound.member().getParameterTypes().getFirst();
    }
    final var named = ElementFilter.methodsIn(ownerEl.getEnclosedElements())
      .stream()
      .filter(m -> m.getSimpleName().contentEquals(name) && m.getParameters().size() == 1)
      .filter(m -> m.getModifiers().contains(Modifier.STATIC))
      .toList();
    return named.size() == 1 ? named.getFirst().getParameters().getFirst().asType() : null;
  }

  /** {@code value}, checked as {@code check} says and cast to the class it names, or as it is. */
  private static String checkedArgument(final ArgumentCheck check, final String value) {
    if (check == null) return value;
    return "((" + check.type() + ") " + FIXED_CLASS + ".argument(" + value + ", " + check.arguments() + "))";
  }

  /**
   * {@code value}, a conversion result, checked against the class {@code parameter} takes and cast
   * to it, for property {@code property} of {@code owner}. A primitive parameter takes its wrapper,
   * and a null result its default, as a constructor or builder argument takes it.
   */
  private String checkedResult(
    final String value,
    final TypeMirror parameter,
    final TypeElement owner,
    final String property
  ) {
    final var expected = boxedErasure(parameter);
    final var ownerClass = processingEnv.getTypeUtils().erasure(owner.asType()) + ".class";
    if (parameter.getKind().isPrimitive()) {
      return (
        "((" +
        expected +
        ") " +
        FIXED_CLASS +
        ".resultOr(" +
        value +
        ", " +
        expected +
        ".class, " +
        ownerClass +
        ", " +
        literal(property) +
        ", " +
        defaultLiteralFor(parameter) +
        "))"
      );
    }
    return (
      "((" +
      parameter +
      ") " +
      FIXED_CLASS +
      ".result(" +
      value +
      ", " +
      expected +
      ".class, " +
      ownerClass +
      ", " +
      literal(property) +
      "))"
    );
  }

  /**
   * {@code value}, a conversion result of type {@code gives}, as a call to {@code member} with
   * parameter {@code parameter} takes it: checked against the parameter where only a check reaches
   * it, cast to the parameter where another overload would bind it as it is, and as it is
   * otherwise.
   */
  private String resultArgument(
    final String value,
    final TypeMirror gives,
    final TypeMirror parameter,
    final TypeElement owner,
    final String property
  ) {
    if (gives == null || parameter == null) return value;
    if (reachesByCheck(gives, parameter) || unboxedThroughCheck(gives, parameter) || targetInferred(gives, parameter)) {
      return writtenResult(value, gives, parameter, owner, property);
    }
    final var types = processingEnv.getTypeUtils();
    if (
      !mirrorProps().mentionsTypeVariable(parameter) &&
      !types.isSameType(gives, parameter) &&
      types.isAssignable(gives, parameter)
    ) {
      return "((" + parameter + ") " + value + ")";
    }
    return value;
  }

  /**
   * Whether a transform result of type {@code gives} reaches the chosen setter parameter {@code
   * parameter} only through a cast: both are reference types naming no type variable, the result is
   * not assignable to the parameter, and the parameter's erasure is a proper subtype of the
   * result's, so the cast narrows. A result the parameter takes as it is needs no cast, and a
   * result of a type the parameter's does not reach admits none.
   */
  private boolean castsToChosen(final TypeMirror gives, final TypeMirror parameter) {
    if (gives == null || parameter == null) return false;
    if (gives.getKind().isPrimitive() || parameter.getKind().isPrimitive()) return false;
    if (mirrorProps().mentionsTypeVariable(gives) || mirrorProps().mentionsTypeVariable(parameter)) return false;
    final var types = processingEnv.getTypeUtils();
    if (types.isAssignable(gives, parameter)) return false;
    return types.isSubtype(types.erasure(parameter), types.erasure(gives));
  }

  /**
   * The type a generated call hands the chosen setter of {@code to} its value as, so that javac
   * binds that setter and no other overload. The bridge names a generic class raw, and every member
   * of a raw class takes the erasure of its declared parameter, so there it is that erasure: an
   * inherited {@code setV(T)} that {@code Tgt extends Base<String>} reads as {@code setV(String)}
   * is {@code setV(Object)} on the raw {@code Tgt}, and a {@code String} argument would bind an
   * overload such as {@code setV(CharSequence)} instead. On a class with no type parameters it is
   * the parameter as a member of {@code to}. Where the value spreads into a variable-arity setter,
   * it is the array's component.
   */
  private TypeMirror boundArgument(final TypeElement to, final MirrorSetters.SetterChoice choice) {
    if (to.getTypeParameters().isEmpty() || choice.member() == null) return choice.argument();
    final var declared = processingEnv.getTypeUtils().erasure(choice.member().getParameters().getFirst().asType());
    return choice.spreads() && declared instanceof ArrayType array ? array.getComponentType() : declared;
  }

  /** {@link #boundArgument} as a generated local declares it. */
  private String boundArgumentText(final TypeElement to, final MirrorSetters.SetterChoice choice) {
    return to.getTypeParameters().isEmpty() || choice.member() == null
      ? choice.argumentText()
      : boundArgument(to, choice).toString();
  }

  /**
   * {@code sb} with the text written for each property, from the place {@code marks} records for it
   * to the next, put with those a chain's words fill after the others. The properties are worked
   * out in declared order, since working out one can plan what another reads, and only their
   * statements are put in the order they run in.
   */
  private StringBuilder wordsLast(final StringBuilder sb, final LinkedHashMap<String, Integer> marks) {
    if (wordFilled == null || wordFilled.isEmpty() || marks.isEmpty()) return sb;
    final var names = new ArrayList<>(marks.keySet());
    final var texts = new LinkedHashMap<String, String>();
    for (var i = 0; i < names.size(); i++) {
      final var end = i + 1 < names.size() ? marks.get(names.get(i + 1)) : sb.length();
      texts.put(names.get(i), sb.substring(marks.get(names.get(i)), end));
    }
    final var out = new StringBuilder(sb.substring(0, marks.get(names.getFirst())));
    for (final var name : names) if (!wordFilled.contains(name)) out.append(texts.get(name));
    for (final var name : names) if (wordFilled.contains(name)) out.append(texts.get(name));
    return out;
  }

  /** {@code slots} with those a chain's words fill after the others, or the same list. */
  private List<CtorSlot> wordsLastSlots(final List<CtorSlot> slots) {
    if (wordFilled == null) return slots;
    // In the order the target declares its properties, whatever the constructor's order.
    final var declared = new ArrayList<>(slots);
    declared.sort((a, b) -> Integer.compare(rank(a.name()), rank(b.name())));
    final var reordered = new ArrayList<CtorSlot>(slots.size());
    for (final var slot : declared) if (!wordFilled.contains(slot.name())) reordered.add(slot);
    for (final var slot : declared) if (wordFilled.contains(slot.name())) reordered.add(slot);
    return reordered.equals(slots) ? slots : reordered;
  }

  /** Where property {@code name} stands among the target's declared properties, or after them. */
  private int rank(final String name) {
    final var at = declaredNames.indexOf(name);
    return at < 0 ? Integer.MAX_VALUE : at;
  }

  /** One constructor argument: the parameter it fills, its declared type, and its expression. */
  private record CtorSlot(String name, TypeMirror type, String expr) {}

  /** A method call or an instance creation somewhere in an emitted expression. */
  private static final Pattern CALL_OR_NEW = Pattern.compile("[\\w$]\\s*\\(|\\bnew\\b");

  /**
   * A constructor call over {@code slots}, in parameter order. With a {@code hoistInto} package, an
   * argument that calls a method or creates an instance is first evaluated into a {@code final}
   * local, and the call names the local. Null {@code hoistInto} emits every argument inline.
   *
   * <p>javac emits the {@code new} of a constructor call before the code of its arguments, so an
   * argument that allocates, such as a nested bridge's {@code forward}, allocates after the outer
   * object. Evaluating the arguments first puts the outer allocation last, directly ahead of the
   * constructor that writes its fields.
   *
   * <p>Arguments are evaluated in parameter order either way, which is the order the runtime
   * converts the components in. The locals come first, in parameter order, and then the call, whose
   * remaining arguments run in parameter order after them. So a local is declared only for an
   * argument ahead of every inline one that calls or creates something: once an argument that does
   * has to stay inline, every argument after it stays inline too. A local is declared with the
   * argument's type, or with its erasure where the type names a type variable the static method
   * does not declare; an argument stays inline when the bridge's package cannot name that.
   */
  private String construct(final TypeElement to, final List<CtorSlot> slots, final String hoistInto) {
    final var toFq = to.getQualifiedName().toString();
    final var types = processingEnv.getTypeUtils();
    final var erased = erasedArguments(to, slots);
    final var localTypes = new LinkedHashMap<String, TypeMirror>();
    // Where a chain's words fill some slots, every slot that calls something is evaluated into a
    // local, words last; where one cannot be declared, the slots keep their own order.
    final var ordered = wordsLastSlots(slots);
    if (hoistInto != null && ordered != slots) {
      for (final var slot : ordered) {
        if (!CALL_OR_NEW.matcher(slot.expr()).find()) continue;
        final var local = mirrorProps().mentionsTypeVariable(slot.type()) ? types.erasure(slot.type()) : slot.type();
        if (!writableFrom(local, hoistInto)) {
          localTypes.clear();
          break;
        }
        localTypes.put(slot.name(), local);
      }
    }
    if (hoistInto != null && localTypes.isEmpty()) {
      for (final var slot : slots) {
        if (!CALL_OR_NEW.matcher(slot.expr()).find()) continue;
        final var local = mirrorProps().mentionsTypeVariable(slot.type()) ? types.erasure(slot.type()) : slot.type();
        if (!writableFrom(local, hoistInto)) break;
        localTypes.put(slot.name(), local);
      }
    }
    final var hoisted = localTypes.keySet();
    final var args = slots
      .stream()
      .map(slot ->
        hoisted.contains(slot.name())
          ? "__cv_" + slot.name()
          : erased.contains(slot.name())
            ? erasingBridge + ".<" + types.erasure(slot.type()) + ">__erased(" + slot.expr() + ")"
            : slot.expr()
      )
      .collect(Collectors.joining(", "));
    if (!erased.isEmpty()) erasedArgumentUsed = true;
    final var call = "new " + toFq + "(" + args + ")";
    if (hoisted.isEmpty()) return call;
    final var sb = new StringBuilder("{ ");
    final var exprs = new HashMap<String, String>();
    for (final var slot : slots) exprs.put(slot.name(), slot.expr());
    for (final var local : localTypes.entrySet()) {
      sb.append("final ").append(local.getValue()).append(" __cv_").append(local.getKey()).append(" = ");
      sb.append(exprs.get(local.getKey())).append("; ");
    }
    return sb.append("return ").append(call).append("; }").toString();
  }

  /**
   * The slots of a call to a generic record's canonical constructor whose argument is passed as the
   * erasure of its declared type. The bridge names the record raw, so a component typed by its
   * variable takes the erasure, and an argument of a narrower type binds another constructor of the
   * same arity that takes that type, where the runtime calls the canonical one. Passed as the
   * erasure, the argument binds the canonical constructor alone. Empty where the record has no
   * other constructor of the call's arity. A generic bean with a second constructor of its
   * name-matched constructor's arity is refused before its rebuild is emitted, so a bean has no
   * such call.
   */
  private Set<String> erasedArguments(final TypeElement to, final List<CtorSlot> slots) {
    if (to.getKind() != ElementKind.RECORD || to.getTypeParameters().isEmpty()) return Set.of();
    final var sameArity = ElementFilter.constructorsIn(to.getEnclosedElements())
      .stream()
      .filter(c -> c.getParameters().size() == slots.size())
      .count();
    if (sameArity < 2) return Set.of();
    return slots
      .stream()
      .filter(slot -> mirrorProps().mentionsTypeVariable(slot.type()))
      .map(CtorSlot::name)
      .collect(Collectors.toUnmodifiableSet());
  }

  /**
   * Whether a local of {@code type} can be declared in a static method of a class in {@code
   * bridgePkg}: every class it names, at any depth, is nameable there, and it names no type
   * variable.
   */
  private boolean writableFrom(final TypeMirror type, final String bridgePkg) {
    return switch (type) {
      case final DeclaredType declared -> declared.asElement() instanceof TypeElement element &&
      nameableFrom(element, bridgePkg) &&
      declared
        .getTypeArguments()
        .stream()
        .allMatch(arg -> writableFrom(arg, bridgePkg));
      case final ArrayType array -> writableFrom(array.getComponentType(), bridgePkg);
      case final WildcardType wildcard -> (wildcard.getExtendsBound() == null ||
        writableFrom(wildcard.getExtendsBound(), bridgePkg)) &&
      (wildcard.getSuperBound() == null || writableFrom(wildcard.getSuperBound(), bridgePkg));
      default -> type.getKind().isPrimitive();
    };
  }

  /**
   * Whether {@code type}, with {@code fields}, can be written only through its private fields: it
   * declares a no-argument constructor and no constructor taking arguments, and has no static
   * {@code builder()} and no setter for any property. The runtime writer refuses such a class in
   * the words of {@link PairingMessages#onlyPrivateFields}, before any property is looked at.
   */
  private boolean onlyPrivateFields(final TypeElement type, final List<Field> fields) {
    final var constructors = ElementFilter.constructorsIn(type.getEnclosedElements());
    return (
      constructors.stream().anyMatch(c -> c.getParameters().isEmpty()) &&
      constructors.stream().allMatch(c -> c.getParameters().isEmpty()) &&
      staticBuilderMethod(type) == null &&
      fields.stream().allMatch(f -> setterName(type, f.name()) == null)
    );
  }

  /**
   * The refusal of a setters strategy the bridge of {@code source} and {@code target} rebuilds
   * {@code side} with, which has no setter for {@code property}, in the runtime's words: {@code
   * strategy} is {@code SETTERS} where the bridge is told to take it, and null where the shared
   * order takes it.
   */
  private static String settersDropMessage(
    final TypeElement source,
    final TypeElement target,
    final TypeElement side,
    final String property,
    final String strategy
  ) {
    return PairingMessages.beanPropertyUnwritable(
      source.getSimpleName().toString(),
      target.getSimpleName().toString(),
      side.getSimpleName().toString(),
      property,
      strategy
    );
  }

  /**
   * The refusal of a {@code @Bridge} field's {@code writeBeans} default, in the runtime's words,
   * where the strategy it names for {@code side}, a side of the pair of {@code source} and {@code
   * target} with {@code sideFields}, finds no member to build {@code side} with at all; null where
   * {@code rebuild} reaches a rung, where the pair has no such default, where a {@code writeBean}
   * row names the strategy for {@code side}, and where the member is there and only the bridge's
   * package cannot call it, which the runtime calls through a lookup with private access.
   */
  private static String defaultUnbuilt(
    final BridgeConfig cfg,
    final TypeElement source,
    final TypeElement target,
    final TypeElement side,
    final List<Field> sideFields,
    final Rebuild rebuild
  ) {
    if (rebuild.kind() != Rebuild.Kind.NONE || cfg.declaringField() == null || cfg.pathDefault() == null) return null;
    if (cfg.pathStrategies().containsKey(side.getQualifiedName().toString())) return null;
    final var constructors = ElementFilter.constructorsIn(side.getEnclosedElements());
    // The builder() the ladder takes is public, so no rung for BUILDER means no builder the runtime
    // takes either; a constructor can be there and out of the bridge's reach.
    final var present = switch (cfg.pathDefault()) {
      case "SETTERS" -> constructors.stream().anyMatch(c -> c.getParameters().isEmpty());
      case "CONSTRUCTOR" -> constructors.stream().anyMatch(c -> c.getParameters().size() == sideFields.size());
      default -> false;
    };
    if (present) return null;
    return PairingMessages.beanUnbuiltBy(
      source.getSimpleName().toString(),
      target.getSimpleName().toString(),
      side.getSimpleName().toString(),
      cfg.pathDefault()
    );
  }

  /**
   * Why no rung applied. A forced strategy names the one that was asked for and what to switch to;
   * AUTO ran the whole ladder, so it names what any of them would have needed.
   */
  private static String noStrategyMessage(
    final TypeElement annotationSite,
    final String toFq,
    final String writeStrategy
  ) {
    return switch (writeStrategy) {
      case "CONSTRUCTOR" -> "@Bridge writeStrategy = CONSTRUCTOR on " +
      annotationSite.getQualifiedName() +
      " (target " +
      toFq +
      "): no constructor the bridge's package can call whose parameter names match the" +
      " bridge fields. Switch to AUTO, BUILDER, or SETTERS, or add a name-matched constructor.";
      case "BUILDER" -> "@Bridge writeStrategy = BUILDER on " +
      annotationSite.getQualifiedName() +
      " (target " +
      toFq +
      "): no static builder() method returning a builder class. Switch to AUTO," +
      " CONSTRUCTOR, or SETTERS, or add a builder().";
      case "SETTERS" -> "@Bridge writeStrategy = SETTERS on " +
      annotationSite.getQualifiedName() +
      " (target " +
      toFq +
      "): no no-arg constructor the bridge's package can call. Switch to AUTO," +
      " CONSTRUCTOR, or BUILDER, or add a public no-arg constructor.";
      default -> "@Bridge: " +
      toFq +
      " has no usable construction strategy — needs a record canonical constructor, a" +
      " constructor whose parameter names match the fields, a static builder(), or a" +
      " no-arg constructor with setters";
    };
  }

  // The named fields of a type: record components, or POJO getter-properties (getX/isX), in order.
  // For the bean case, delegates to the inherited beanProperties(...) scan in
  // AbstractTelescopeProcessor — same algorithm, lives in one place. Drops the getter-name field
  // (this processor uses its own getterName(...) resolver below).
  private List<Field> fieldsOf(final TypeElement type) {
    if (type.getKind() == ElementKind.RECORD) {
      return type
        .getRecordComponents()
        .stream()
        .map(c -> new Field(c.getSimpleName().toString(), c.asType()))
        .toList();
    }
    final var byName = new LinkedHashMap<String, Field>();
    for (final var p : beanProperties(type)) byName.put(p.name(), new Field(p.name(), p.type()));
    // The order the runtime walks a bean's properties in: those a field of the same name backs, in
    // the order the class and its superclasses declare the fields, the root class first, then the
    // rest by name. A bean's properties are converted in this order on both paths.
    final var hierarchy = new ArrayDeque<TypeElement>();
    for (TypeElement c = type; c != null; ) {
      if (c.getQualifiedName().contentEquals("java.lang.Object")) break;
      hierarchy.push(c);
      c = c.getSuperclass() instanceof DeclaredType parent ? (TypeElement) parent.asElement() : null;
    }
    final var ordered = new LinkedHashMap<String, Field>();
    for (final var c : hierarchy) {
      for (final var f : ElementFilter.fieldsIn(c.getEnclosedElements())) {
        if (f.getModifiers().contains(Modifier.STATIC)) continue;
        final var name = f.getSimpleName().toString();
        final var property = byName.get(name);
        if (property != null) ordered.putIfAbsent(name, property);
      }
    }
    byName
      .keySet()
      .stream()
      .filter(name -> !ordered.containsKey(name))
      .sorted()
      .forEach(name -> ordered.put(name, byName.get(name)));
    return List.copyOf(ordered.values());
  }

  /**
   * The types a pair's properties are planned and read as, and the casts its reads and writes need.
   *
   * @param source the source's properties, each as the pair reads it
   * @param target the target's properties, each as the pair reads it
   * @param sourceReads per source property, the class a read of it is cast to before it is held as
   *     the type the pair reads it as, where the type the read returns does not convert to that
   * @param targetReads the same per target property
   * @param forwardCasts per target property, the class {@code forward} casts the value it writes
   *     to, where the type it reads is wider than the target's own
   * @param backwardCasts the same per source property, for {@code backward} and {@code patch}
   * @param forwardChecks per target property whose class fixes the variable a value handed across
   *     unchanged is declared with, what {@code FixedClass.checked} takes after the value
   * @param backwardChecks the same per source property, for {@code backward} and {@code patch}
   * @param rawAccess whether any property is read or written through a member of a class the bridge
   *     names raw whose type erasure changes, which javac reports as unchecked
   */
  private record PairedFields(
    List<Field> source,
    List<Field> target,
    Map<String, String> sourceReads,
    Map<String, String> targetReads,
    Map<String, String> forwardCasts,
    Map<String, String> backwardCasts,
    Map<String, String> forwardChecks,
    Map<String, String> backwardChecks,
    boolean rawAccess
  ) {
    /** {@code value}, cast to what {@code casts} names for {@code name}, or as is when nothing. */
    String castInto(final Map<String, String> casts, final String name, final String value) {
      final var cast = casts.get(name);
      return cast == null ? value : "((" + cast + ") " + value + ")";
    }

    /**
     * {@code value}, checked against the class {@code checks} names for {@code name}, or as is when
     * nothing. The check returns the value as the type it is held as, so a cast around it is the
     * one the write needs anyway.
     */
    String checkedInto(final Map<String, String> checks, final String name, final String value) {
      final var arguments = checks.get(name);
      return arguments == null ? value : FIXED_CLASS + ".checked(" + value + ", " + arguments + ")";
    }
  }

  /**
   * Whether {@code sourceType} names a type variable {@code source} declares, or {@code targetType}
   * one {@code target} declares.
   */
  private static boolean namesOwnVariable(
    final TypeElement source,
    final TypeMirror sourceType,
    final TypeElement target,
    final TypeMirror targetType
  ) {
    return Stream.concat(
      source
        .getTypeParameters()
        .stream()
        .map(variable -> MirrorProps.mentionsVariable(sourceType, variable.asType())),
      target
        .getTypeParameters()
        .stream()
        .map(variable -> MirrorProps.mentionsVariable(targetType, variable.asType()))
    ).anyMatch(Boolean::booleanValue);
  }

  /**
   * The types each source property and the target property it pairs with are read as. The shared
   * spec decides whether a pair reads as members of its own classes or as declared ({@link
   * PairingRules#readsAsDeclared}). Read as declared, both are read as the one type the superclass
   * they share declares, with each type variable erased, since no static method of the bridge can
   * name the variable. The target's declared type reads each type variable its class declares as
   * the source class's in the same position ({@link PairingRules#alignedToSource}), so two generic
   * classes passing a variable across convert it unchanged. A pair whose declared types differ
   * keeps them, and is refused in their terms.
   *
   * <p>The bridge names a generic class raw, so every member it reaches on one returns its erased
   * type: a property {@code class Page<X> extends Base<String, X>} fixes to {@code String} reads
   * back as {@code Object}. Such a read is cast to the erasure of the type it is held as. A side
   * that fixes the variable a pair reads as declared, such as {@code class Names extends
   * Base<String>}, is written through a cast to its own erasure where that is narrower than the
   * read.
   *
   * <p>A pair in {@code ownConversions}, which a transform or a {@code via} row converts, is read
   * as neither of these: the conversion takes what the source gives and returns what the target
   * takes, so each side is held as the bridge reaches it ({@link #heldAs}).
   *
   * <p>Null after refusing a pair whose declared types name a variable of one of the two classes
   * and which the shared rules refuse in those terms.
   */
  private PairedFields pairedFields(
    final TypeElement source,
    final TypeElement target,
    final List<Field> everySourceField,
    final List<Field> sourceFields,
    final List<Field> targetFields,
    final Map<String, String> renames,
    final Set<String> ownConversions,
    final Set<String> lifted
  ) {
    final var types = processingEnv.getTypeUtils();
    final var pairedSource = new ArrayList<>(sourceFields);
    final var pairedTarget = new ArrayList<>(targetFields);
    final var sourceReads = new HashMap<String, String>();
    final var targetReads = new HashMap<String, String>();
    final var forwardCasts = new HashMap<String, String>();
    final var backwardCasts = new HashMap<String, String>();
    final var forwardChecks = new HashMap<String, String>();
    final var backwardChecks = new HashMap<String, String>();
    // The methods read and write every property of both sides, a dropped one included, which
    // backward fills with a default and patch copies from base.
    boolean rawAccess = false;
    for (final var f : everySourceField) rawAccess |= !types.isSameType(asReachedThrough(source, f), f.type());
    for (final var f : targetFields) rawAccess |= !types.isSameType(asReachedThrough(target, f), f.type());
    // A setter a generic class inherits with its superclass's variable is reached raw too, and a
    // call to it through the raw class is unchecked, whatever its getter returns.
    for (final var f : everySourceField) rawAccess |= setterReachedRaw(source, f);
    for (final var f : targetFields) rawAccess |= setterReachedRaw(target, f);
    for (int i = 0; i < sourceFields.size(); i++) {
      final var sf = sourceFields.get(i);
      final var tgtName = renames.getOrDefault(sf.name(), sf.name());
      if (!hasField(targetFields, tgtName)) continue;
      final var tf = fieldByName(targetFields, tgtName);
      final var sourceOwn = asReachedThrough(source, sf);
      final var targetOwn = asReachedThrough(target, tf);
      var sourceRead = sf.type();
      var targetRead = tf.type();
      if (ownConversions.contains(sf.name())) {
        // A conversion of the pair's own takes each side as it is, so neither is read as the
        // other's type: each is held as the bridge reaches it.
        sourceRead = lifted.contains(sf.name()) ? withVariablesErased(sf.type()) : heldAs(sf.type());
        targetRead = lifted.contains(sf.name()) ? withVariablesErased(tf.type()) : heldAs(tf.type());
        pairedSource.set(i, new Field(sf.name(), sourceRead));
        pairedTarget.set(pairedTarget.indexOf(tf), new Field(tf.name(), targetRead));
      } else if (rules.readsAsDeclared(sf.type(), tf.type())) {
        final var sourceDeclared = declaredTypeOf(source, sf);
        final var asDeclared = declaredTypeOf(target, tf);
        final var targetDeclared = rules.alignedToSource(asDeclared, source.asType(), target.asType());
        final var same = types.isSameType(sourceDeclared, targetDeclared);
        // A pair naming a type variable of one of the two classes is decided in those terms, the
        // target's read as the source's, as the runtime decides it: one passing a variable into a
        // slot another variable fills, such as A against B, is refused in the shared rules' words.
        if (!same && namesOwnVariable(source, sourceDeclared, target, asDeclared)) {
          final var decision = rules.decidePair(sourceDeclared, targetDeclared, sf.name());
          if (decision instanceof PairDecision.Incompatible<TypeMirror> refused) {
            error(
              source,
              "@Bridge " + source.getSimpleName() + " -> " + target.getSimpleName() + ": " + refused.message()
            );
            return null;
          }
        }
        // A target read across in terms of the source's variables, such as InnerDto<T> against
        // Inner<T>, is planned in those terms, as the runtime decides the pair.
        if (!same && types.isSameType(asDeclared, targetDeclared)) continue;
        sourceRead = withVariablesErased(sourceDeclared);
        targetRead = same ? sourceRead : withVariablesErased(targetDeclared);
        pairedSource.set(i, new Field(sf.name(), sourceRead));
        pairedTarget.set(pairedTarget.indexOf(tf), new Field(tf.name(), targetRead));
        // A value handed across unchanged is written through a cast where the side it lands on is
        // narrower; one the pair converts is written as the conversion returns it.
        if (same && !types.isAssignable(sourceRead, targetOwn)) {
          forwardCasts.put(tf.name(), types.erasure(targetOwn).toString());
        }
        if (same && !types.isAssignable(sourceRead, sourceOwn)) {
          backwardCasts.put(sf.name(), types.erasure(sourceOwn).toString());
        }
        // A value handed across unchanged is checked against the class the side it lands on fixes
        // the variable to, as the runtime checks it; a container that cannot be shown to fit is
        // refused, in either direction. A lenient bridge leaves properties unmatched, and checks
        // the ones it pairs as a strict one does.
        if (same) {
          // Each side as a member of its class, with the variables it passes through kept, so their
          // bounds say what it holds, as the runtime reads it. The declared type says whether the
          // value is copied across or shared, the type the runtime decides it from.
          final var intoTarget = rules.fixedFit(sourceDeclared, sf.type(), tf.type(), sf.name());
          final var intoSource = rules.fixedFit(sourceDeclared, tf.type(), sf.type(), sf.name());
          final var refused =
            intoTarget instanceof FixedFit.Refused<TypeMirror> forward
              ? forward.message()
              : intoSource instanceof FixedFit.Refused<TypeMirror> backward
                ? backward.message()
                : null;
          if (refused != null) {
            error(source, "@Bridge " + source.getSimpleName() + " -> " + target.getSimpleName() + ": " + refused);
            return null;
          }
          if (intoTarget instanceof FixedFit.Check<TypeMirror> check) {
            forwardChecks.put(tf.name(), fixedCheckArguments(check.fixed(), target, tf.name()));
          }
          if (intoSource instanceof FixedFit.Check<TypeMirror> check) {
            backwardChecks.put(sf.name(), fixedCheckArguments(check.fixed(), source, sf.name()));
          }
        }
      }
      if (!types.isAssignable(sourceOwn, sourceRead)) sourceReads.put(sf.name(), types.erasure(sourceRead).toString());
      if (!types.isAssignable(targetOwn, targetRead)) targetReads.put(tf.name(), types.erasure(targetRead).toString());
    }
    return new PairedFields(
      List.copyOf(pairedSource),
      List.copyOf(pairedTarget),
      sourceReads,
      targetReads,
      forwardCasts,
      backwardCasts,
      forwardChecks,
      backwardChecks,
      rawAccess
    );
  }

  /**
   * What a call to {@code FixedClass.checked} takes after the value, for a property {@code name} of
   * {@code owner} whose class fixes the variable to {@code fixed}: both class literals and the
   * property's name.
   */
  private String fixedCheckArguments(final TypeMirror fixed, final TypeElement owner, final String name) {
    final var types = processingEnv.getTypeUtils();
    return types.erasure(fixed) + ".class, " + types.erasure(owner.asType()) + ".class, " + literal(name);
  }

  /**
   * Whether the bridge writes {@code field} of {@code owner} through a setter whose declared
   * parameter names a type variable while it names {@code owner} raw, a call javac reports as
   * unchecked.
   */
  private boolean setterReachedRaw(final TypeElement owner, final Field field) {
    if (owner.getTypeParameters().isEmpty()) return false;
    final var member = setterChoice(owner, field.name()).member();
    return member != null && mirrorProps().mentionsTypeVariable(member.getParameters().getFirst().asType());
  }

  /**
   * The type {@code field} of {@code owner} has where the bridge reaches it. The bridge names a
   * generic class raw, and a member of a raw class has the erasure of its declared type, whatever a
   * superclass's arguments fix it to.
   */
  private TypeMirror asReachedThrough(final TypeElement owner, final Field field) {
    if (owner.getTypeParameters().isEmpty()) return field.type();
    return processingEnv.getTypeUtils().erasure(declaredTypeOf(owner, field));
  }

  /**
   * {@code type} as a local the bridge declares can be typed: each type argument outside the bound
   * its class declares for it, at any depth, an unbounded wildcard instead, which every bound
   * admits. A variable read as its erasure can fall outside its own bound, as {@code Enum} is
   * outside {@code EnumMap}'s {@code K extends Enum<K>}. The pair is still planned as {@code type};
   * only the declaration changes, and the value it holds is the same.
   */
  private TypeMirror declarable(final TypeMirror type) {
    final var types = processingEnv.getTypeUtils();
    if (type instanceof ArrayType array) return types.getArrayType(declarable(array.getComponentType()));
    if (!(type instanceof DeclaredType declared) || declared.getTypeArguments().isEmpty()) return type;
    final var element = (TypeElement) declared.asElement();
    final var arguments = declared
      .getTypeArguments()
      .stream()
      .map(a -> a instanceof WildcardType ? a : declarable(a))
      .toArray(TypeMirror[]::new);
    final var parameters = element.getTypeParameters().stream().<TypeMirror>map(Element::asType).toList();
    final var given = List.of(arguments);
    var changed = false;
    for (int i = 0; i < arguments.length && i < parameters.size(); i++) {
      final var argument = arguments[i];
      if (argument instanceof WildcardType) continue;
      final var outside = element
        .getTypeParameters()
        .get(i)
        .getBounds()
        .stream()
        .anyMatch(bound -> !types.isSubtype(argument, mirrorProps().substitute(bound, parameters, given)));
      if (outside) {
        arguments[i] = types.getWildcardType(null, null);
        changed = true;
      }
    }
    if (!changed && given.equals(declared.getTypeArguments())) return type;
    return types.getDeclaredType(element, arguments);
  }

  /**
   * {@code type} with every type variable in it replaced by the variable's erasure, so {@code T}
   * reads as {@code Object} and {@code List<T>} as {@code List<Object>}. The container keeps its
   * element type, which is what decides that its elements are copied into a fresh container rather
   * than the container passed along; a static method can name the result.
   */
  private TypeMirror withVariablesErased(final TypeMirror type) {
    final var types = processingEnv.getTypeUtils();
    if (type instanceof TypeVariable) return types.erasure(type);
    if (type instanceof ArrayType array) return types.getArrayType(withVariablesErased(array.getComponentType()));
    if (!(type instanceof DeclaredType declared) || declared.getTypeArguments().isEmpty()) return type;
    if (!MirrorProps.typeVariableIn(declared)) return type;
    final var arguments = declared
      .getTypeArguments()
      .stream()
      .map(a ->
        a instanceof WildcardType w
          ? types.getWildcardType(
              w.getExtendsBound() == null ? null : withVariablesErased(w.getExtendsBound()),
              w.getSuperBound() == null ? null : withVariablesErased(w.getSuperBound())
            )
          : withVariablesErased(a)
      )
      .toArray(TypeMirror[]::new);
    return types.getDeclaredType((TypeElement) declared.asElement(), arguments);
  }

  /**
   * The type {@code field} is declared as where it is declared: a record component's own type, or
   * the return type of the getter as its declaring class writes it, before any subclass fixes the
   * declaring class's variables.
   */
  private TypeMirror declaredTypeOf(final TypeElement owner, final Field field) {
    if (owner.getKind() == ElementKind.RECORD) return field.type();
    final var getter = getterName(owner, field.name(), field.type());
    return ElementFilter.methodsIn(processingEnv.getElementUtils().getAllMembers(owner))
      .stream()
      .filter(m -> m.getSimpleName().contentEquals(getter) && m.getParameters().isEmpty())
      .findFirst()
      .orElseThrow()
      .getReturnType();
  }

  private String getterName(final TypeElement pojo, final String field, final TypeMirror type) {
    final var cap = capitalize(field);
    final var isBoolean = type.getKind() == TypeKind.BOOLEAN || "java.lang.Boolean".equals(type.toString());
    for (final var m : ElementFilter.methodsIn(processingEnv.getElementUtils().getAllMembers(pojo))) {
      if (!isPublicInstance(m) || !m.getParameters().isEmpty() || m.getReturnType().getKind() == TypeKind.VOID) {
        continue;
      }
      final var name = m.getSimpleName().toString();
      if (name.equals("get" + cap) || (isBoolean && name.equals("is" + cap))) return name;
    }
    return null;
  }

  /**
   * Whether the bridge, emitted into {@code bridgePkg}, can name the declared type of every field
   * it reads, reporting the first it cannot. Each read is hoisted into a local declared with the
   * field's own type: every source field for {@code forward}, and every target field for {@code
   * backward} and {@code patch} except one a forward-only transform gives them nothing to read. A
   * type the package cannot name makes that local, and with it the generated file, fail to compile
   * whatever the field's plan would have been.
   */
  private boolean fieldTypesNameable(
    final TypeElement source,
    final TypeElement target,
    final List<Field> sourceFields,
    final List<Field> targetFields,
    final Map<String, String> renames,
    final Set<String> forwardOnlyTransforms,
    final String bridgePkg
  ) {
    for (final var sf : sourceFields) {
      final var sides = new ArrayList<TypeMirror>(2);
      sides.add(sf.type());
      if (!forwardOnlyTransforms.contains(sf.name())) {
        sides.add(fieldByName(targetFields, renames.getOrDefault(sf.name(), sf.name())).type());
      }
      for (final var type : sides) {
        final var hidden = unnameableErasure(type, bridgePkg);
        if (hidden == null) continue;
        error(
          source,
          "@Bridge " +
            source.getSimpleName() +
            " -> " +
            target.getSimpleName() +
            ": field '" +
            sf.name() +
            "' is declared as '" +
            type +
            "', and " +
            hidden.getQualifiedName() +
            " cannot be named from " +
            packagePhrase(bridgePkg) +
            ", where the bridge is generated — the bridge reads the field into a local of that type." +
            " Make it and every class enclosing it public, or declare the @Bridge in its package."
        );
        return false;
      }
    }
    return true;
  }

  /**
   * The class {@code type} erases to when the bridge's package cannot name it, or null when it can.
   * An array is named through its component type.
   */
  private TypeElement unnameableErasure(final TypeMirror type, final String bridgePkg) {
    final var erased = processingEnv.getTypeUtils().erasure(type);
    if (erased instanceof ArrayType array) return unnameableErasure(array.getComponentType(), bridgePkg);
    if (!(erased instanceof DeclaredType declared) || !(declared.asElement() instanceof TypeElement element)) {
      return null;
    }
    return nameableFrom(element, bridgePkg) ? null : element;
  }

  private static String packagePhrase(final String pkg) {
    return pkg.isEmpty() ? "the unnamed package" : "package " + pkg;
  }

  /**
   * The derived getters of a pair nothing pairs with, which a strict bridge leaves out, once every
   * other property of the pair has something to pair it with, as the shared spec decides for a
   * strict mapper; null after refusing the first that has not by name: a target property no row
   * writes, no {@code constant} or {@code compute} fills and no source property of its name pairs
   * with, or a source property no row reads or drops and no target property of its name pairs with,
   * where its class has a member to write it.
   */
  private Unwritten paired(
    final TypeElement source,
    final List<Field> sourceFields,
    final Set<String> drops,
    final TypeElement target,
    final List<Field> targetFields,
    final Map<String, String> renames,
    final Map<String, List<String>> renameFanouts,
    final Set<String> injectedTargetFields
  ) {
    final var read = new HashSet<String>(drops);
    read.addAll(renames.keySet());
    final var written = new HashSet<String>(renames.values());
    for (final var extras : renameFanouts.values()) written.addAll(extras);
    final var sourceNames = sourceFields.stream().map(Field::name).toList();
    final var match = PairingRules.matchFields(
      sourceNames,
      targetFields.stream().map(Field::name).toList(),
      read,
      written
    );
    final var refusals = Unpaired.refusals(
      new Unpaired.Sides(
        source.getSimpleName().toString(),
        target.getSimpleName().toString(),
        slotWord(source),
        slotWord(target)
      ),
      sourceNames,
      match,
      injectedTargetFields,
      Set.of(),
      name -> noWriteMember(target, name),
      name -> noWriteMember(source, name)
    );
    if (!refusals.isEmpty()) {
      error(source, refusals.getFirst());
      return null;
    }
    final var sources = new LinkedHashSet<String>();
    for (final var name : match.unmatchedSources()) if (noWriteMember(source, name)) sources.add(name);
    final var targets = new LinkedHashSet<String>();
    for (final var name : match.unmatchedTargets()) {
      if (!injectedTargetFields.contains(name) && noWriteMember(target, name)) targets.add(name);
    }
    return new Unwritten(sources, targets);
  }

  /** The derived getters of each side of a pair that nothing pairs with. */
  private record Unwritten(Set<String> sources, Set<String> targets) {}

  /** Whether bean {@code type} has no member that writes {@code property}, a derived getter. */
  private boolean noWriteMember(final TypeElement type, final String property) {
    return WriteMembers.noWriteMember(processingEnv.getElementUtils(), type, property);
  }

  /**
   * What a property of {@code type} is called in a message: a record's field, a bean's property.
   */
  private static String slotWord(final TypeElement type) {
    return type.getKind() == ElementKind.RECORD ? "field" : "property";
  }

  private static Field fieldByName(final List<Field> fields, final String name) {
    for (final var f : fields) if (f.name().equals(name)) return f;
    throw new IllegalStateException("no field '" + name + "' (bijection should have guaranteed it)");
  }

  private static boolean hasField(final List<Field> fields, final String name) {
    for (final var f : fields) if (f.name().equals(name)) return true;
    return false;
  }
}
