package io.github.eschizoid.telescope.codegen;

import com.sun.source.tree.ArrayAccessTree;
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
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;
import io.github.eschizoid.telescope.internal.pairing.ChainRules;
import io.github.eschizoid.telescope.internal.pairing.ChainWording;
import io.github.eschizoid.telescope.internal.pairing.GeneratedNames;
import io.github.eschizoid.telescope.internal.pairing.IgnoringRules;
import io.github.eschizoid.telescope.internal.pairing.KindRules;
import io.github.eschizoid.telescope.internal.pairing.KindWording;
import io.github.eschizoid.telescope.internal.pairing.PairWalk;
import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import io.github.eschizoid.telescope.internal.pairing.Property;
import io.github.eschizoid.telescope.internal.pairing.PropertyNames;
import io.github.eschizoid.telescope.internal.pairing.ReadsAll;
import io.github.eschizoid.telescope.internal.pairing.RefusalLayout;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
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
 * Reads the words of a {@code map(...).to(...)} or {@code mapStrict(...).to(...)} chain a static
 * final field holds into the configuration the emitter takes for its pair. A word the generated
 * code cannot express is refused by name, on the word.
 *
 * <p>The words are read during a processing round, when the class can still be written. The tree
 * API resolves a method reference there by attributing the expression on demand, so a word names
 * the accessor or method its reference resolves to rather than one guessed from its text. Every
 * chain the reader accepts holds only class literals, method references, literals and other fields,
 * so nothing it attributes is a lambda or class body the compiler attributes again later.
 *
 * <p>A converter, a supplier, a default and a constant are each compiled as a small class the
 * reader writes beside the generated class: a {@code MapperCode} for a conversion, a {@code
 * Supplier} for a value the target is filled with. The generated class converts through such a
 * class as it converts through a class a word names, so every check the emitter makes on a
 * conversion or a supplier applies to the word unchanged.
 */
final class ChainReader {

  static final String TELESCOPE_FQN = "io.github.eschizoid.telescope.Telescope";

  /** The name of the source a generated class's {@code forward} is handed. */
  static final String SOURCE = "s";

  /** What the reader found for a field. */
  sealed interface Result permits Parsed, Refused, Mistakes {}

  /**
   * The configuration a field's chain declares. {@code classes} are the classes to write beside the
   * generated class, none for a chain; {@code awaits} the classes, written by this compilation,
   * that must exist before the generated class is planned. {@code computedFrom} holds, by target
   * property, the expression the word filling it writes, which reads the source as {@link #SOURCE},
   * the source a generated {@code forward} is handed. {@code rowKinds} are the kinds of the chain's
   * words, in order, and {@code rowAccessors} the accessor methods each names, as {@code
   * source>target}; the generated provider records both.
   */
  record Parsed(
    TypeElement source,
    TypeElement target,
    Map<String, String> renames,
    Map<String, List<String>> fanouts,
    Map<String, String> viaMappers,
    Map<String, String> computedFrom,
    List<String> rowKinds,
    List<String> rowAccessors,
    List<GeneratedClass> classes,
    Set<String> awaits,
    List<SourcePath> sourcePaths,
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
    // fills: the generated class passes what the mapper makes through it. Empty for every other
    // field.
    Map<String, String> throughDefaults,
    // For a chain, the chain field of this compilation, as Carrier#FIELD, whose mapper converts
    // a source property as a pair below this one, by the property. Empty for every other field.
    Map<String, String> ownLanes,
    // For a chain, each from whose value names the entity its target property refers to, which
    // the generated class makes the reference from. Empty for every other field.
    List<FromReference> fromReferences,
    // For a chain, the mapper fields its each words name, each as Carrier#FIELD by the carrier's
    // qualified name. Empty for every other field.
    List<String> eachNamed,
    // For a mapStrict(...) chain, what it insists is read: whether it is one, what its words
    // read,
    // the chains it hands the whole source to, which read for it, and what its ignoring names.
    MapAll mapAll
  ) implements Result {}

  /**
   * A {@code from} whose value names the entity target property {@code property} refers to: the
   * name of its last step, and the type of the value it gives, an identifier or a value carrying
   * one. Its method calls {@link #referMethod} on the value, which the generated class declares.
   */
  record FromReference(String property, String read, TypeMirror type) {}

  /**
   * The method of a chain's generated class that makes the reference target property {@code
   * property} names.
   */
  static String referMethod(final String property) {
    return "__refer_" + property;
  }

  /**
   * A word reading the source through a path into the target property {@code target}: the
   * properties the path steps through from the source, in order, and the method each is read by.
   * {@code order} is the word's place among the chain's words.
   */
  record SourcePath(String target, List<String> properties, List<String> methods, int order) {
    /** The properties the path steps through, joined with dots, as the shared spec names it. */
    String name() {
      return String.join(".", properties);
    }
  }

  /**
   * A word calling a service: the service's class and the word as it is written, as {@code
   * set(OrderLine::getUnitPrice).fromService(Catalog::price)}, in the words the runtime path names
   * it by.
   */
  record ServiceUse(TypeElement service, String row, String explain, TypeElement referenced) {
    /** A word's call on {@code service}, which makes no reference. */
    ServiceUse(final TypeElement service, final String row, final String explain) {
      this(service, row, explain, null);
    }
  }

  /**
   * The name of the parameter the methods of a generated class take {@code service} by, the same in
   * every generated class, so a generated class hands a generated class it calls the services that
   * one takes by name.
   */
  static String serviceVariable(final TypeElement service, final Elements elements) {
    return "__svc_" + elements.getBinaryName(service).toString().replace('.', '_').replace('$', '_');
  }

  /** A class the reader writes beside the generated class, by qualified name, with its source. */
  record GeneratedClass(String qualifiedName, String source, String service) {
    GeneratedClass(final String qualifiedName, final String source) {
      this(qualifiedName, source, null);
    }
  }

  /**
   * A word, or the field, the reader refuses, with the tree to report it on (null for the field). A
   * null message is a call javac cannot resolve, which javac reports itself.
   */
  record Refused(Tree at, String message) implements Result {
    static Refused javacReports(final Tree at) {
      return new Refused(at, null);
    }
  }

  /**
   * The words of a chain refused each on its own, in the order written, each refusal on its word.
   * {@code checked} is the chain read with each refused word standing for writing the target
   * property it names and nothing more, which the checks of the whole chain run over; null where a
   * refused word writes a property that is not known, or where javac cannot type a word, so the
   * property the chain leaves unfilled may be the one a word meant. {@code readsKnown} is whether
   * what every refused word reads of the source is known, which a {@code mapStrict} needs before it
   * says what nothing reads.
   */
  record Mistakes(List<Refused> refused, Parsed checked, boolean readsKnown) implements Result {}

  private final ProcessingEnvironment env;
  private final Trees trees;

  ChainReader(final ProcessingEnvironment env, final Trees trees) {
    this.env = env;
    this.trees = trees;
  }

  /**
   * What writes a property of a chain's target, by its class and the property: the parameter of the
   * setter, constructor or builder member the class is built through, or null where none is known.
   * A chain refuses a null for a property it writes as a primitive.
   */
  private BiFunction<TypeElement, String, TypeMirror> writers;

  /** This reader, reading what writes a property of a chain's target through {@code writers}. */
  ChainReader writtenBy(final BiFunction<TypeElement, String, TypeMirror> writers) {
    this.writers = writers;
    return this;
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
   * The class among {@code type} and the classes around it that generated code cannot name: a
   * private one, a local one or an anonymous one; null where every one can be named.
   */
  static TypeElement unnamed(final TypeElement type) {
    for (Element at = type; at instanceof TypeElement each; at = each.getEnclosingElement()) {
      if (
        each.getModifiers().contains(Modifier.PRIVATE) ||
        each.getNestingKind() == NestingKind.LOCAL ||
        each.getNestingKind() == NestingKind.ANONYMOUS
      ) return each;
    }
    return null;
  }

  /**
   * Why generated code cannot name {@code unnamed}, a class {@link #unnamed} gives, as a note says
   * it: {@code private}, a local class, or an anonymous one.
   */
  static String unnamedWhy(final TypeElement unnamed) {
    return switch (unnamed.getNestingKind()) {
      case LOCAL -> "a local class, which generated code cannot name";
      case ANONYMOUS -> "an anonymous class, which generated code cannot name";
      default -> "private, which generated code cannot name";
    };
  }

  /** What lets generated code name {@code unnamed}, a class {@link #unnamed} gives. */
  static String unnamedFix(final TypeElement unnamed) {
    return unnamed.getNestingKind() == NestingKind.MEMBER
      ? "Make " + unnamed.getSimpleName() + " package-private"
      : "Declare " + unnamed.getSimpleName() + " as a member of a class, or in a file of its own";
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
   * What keeps a chain from being read: a type the compilation does not have, which {@code
   * declaring} names as a supertype, where {@code property} is null, or as the type of its property
   * or method {@code property}. {@code awaited} where a source of this compilation names it: javac
   * enters the sources again each round, so a later round may supply the type. A class file's
   * missing type stays missing for the whole compilation once javac has read the class, whatever a
   * later round writes.
   */
  record Unread(TypeElement declaring, String property, TypeMirror missing, boolean awaited) {}

  /** Whether a field is read in this round, waits for a later one, or is never read. */
  enum Ready {
    NOW,
    LATER,
    NEVER,
  }

  /**
   * What keeps a {@code map} chain or an {@code apply} chain declared in {@code outermost}, a
   * top-level class, or in a class nested in it, from being read ({@link #unread}), one a later
   * round may supply first, or null where nothing does. Reading one field's words can type the
   * initializers of the others in its class, and javac keeps an error it reports then, so the
   * fields of such a class are read together, once nothing they reach is missing.
   */
  Unread classUnread(final TypeElement outermost) {
    final var pending = new ArrayList<TypeElement>(List.of(outermost));
    Unread lacking = null;
    while (!pending.isEmpty()) {
      final var type = pending.removeLast();
      pending.addAll(ElementFilter.typesIn(type.getEnclosedElements()));
      for (final var declared : ElementFilter.fieldsIn(type.getEnclosedElements())) {
        if (!(trees.getTree(declared) instanceof VariableTree tree)) continue;
        if (chainSides(declared).isEmpty() && applySides(tree.getInitializer()) == null) continue;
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
   * depth, of a class enclosing the field, whose inherited member types the words may name; of a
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
   * while typing a word against it even after the supertype is written.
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
   * {@link PairWalk} with no {@code rows}, which follows same-named properties, containers and
   * optionals; a property a word pairs under another name is reached by the referenced method's
   * return instead. Each property's type is checked before the walk decides where the property
   * leads, and the walk stops at the first that keeps it: deciding a pair makes type checks on the
   * class's erasure, which javac keeps from one round into the next, so a subtype check made on it
   * once the supertype exists would still fail. The walk visits each pair once, so it ends on a
   * recursive type.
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
        new PairWalk.Decisions<>() {
          @Override
          public boolean ownMapper(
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

  /** The initializer of {@code field} when it is a mapper-factory call, else null. */
  MethodInvocationTree initializerCall(final VariableElement field) {
    return trees.getTree(field) instanceof VariableTree variable &&
      variable.getInitializer() instanceof MethodInvocationTree call
      ? call
      : null;
  }

  /**
   * The one argument of {@code field}'s initialising call, after the first two, that is a call
   * whose first argument reads {@code property} of the class the call's first argument names as a
   * literal, or null where none does or several do. The last call of a chain names no such class,
   * so it finds none.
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
   * The class a type name written as {@code name} names in {@code unit} inside {@code enclosing},
   * looked up as Java looks it up, or null where that is not certain.
   */
  TypeElement scopedType(final CompilationUnitTree unit, final ExpressionTree name, final TypeElement enclosing) {
    if (!(name instanceof IdentifierTree) && !(name instanceof MemberSelectTree)) return null;
    return ScopedTypes.resolve(env.getElementUtils(), unit, name.toString(), enclosing);
  }

  // ---------------------------------------------------------------- chains

  /** The class of every mapper a step may name. */
  private static final String MAPPER_CLASS = "io.github.eschizoid.telescope.conversion.Mapper";

  /** The classes a field declared as a mapper is declared as. */
  private static final Set<String> MAPPER_TYPES = Set.of(
    "io.github.eschizoid.telescope.conversion.Mapper",
    "io.github.eschizoid.telescope.conversion.Updater",
    "io.github.eschizoid.telescope.MapChain"
  );

  /** The words of a chain after {@code to(...)}. */
  private static final Set<String> CHAIN_WORDS = Set.of(
    "set",
    "from",
    "fromService",
    "to",
    "orElse",
    "each",
    "ignoring"
  );

  /**
   * A field's initializer read as a chain by the names written: {@code start} is {@code
   * map(Source.class)}, {@code to} is {@code to(Target.class)}, and {@code words} are the calls
   * after them, in order.
   */
  record Chain(MethodInvocationTree start, MethodInvocationTree to, List<MethodInvocationTree> words) {}

  /**
   * What a {@code mapStrict(...)} chain insists is read, as the processor reads its words: whether
   * the chain is one, the paths its words read, the chains it hands the whole source to, which read
   * for it, and what its {@code ignoring} names.
   */
  record MapAll(
    boolean all,
    List<ReadsAll.Path<TypeMirror>> paths,
    List<Handed> wholeFrom,
    List<IgnoringRules.Named<TypeMirror>> excepted,
    List<String> notes,
    List<String> blind
  ) {}

  /**
   * A mapper a chain hands its whole source to, {@code field}, and the case of a sealed source it
   * is handed, or null where it is handed the source itself.
   */
  record Handed(VariableElement field, TypeMirror narrowed) {}

  /**
   * The refusals of the steps of the {@code from}s of the chain {@code field} holds, named {@code
   * label}, that name a method their class does not have, in the order written, read from the names
   * written in {@code unit} before anything attributes the chain, which would have javac report the
   * name first; empty where every step names one, or where a class is not certain.
   */
  List<Refused> unknownSteps(final VariableElement field, final String label) {
    final var path = trees.getPath(field);
    if (path == null || !(path.getLeaf() instanceof VariableTree variable)) return List.of();
    final var chain = chainOf(variable.getInitializer());
    if (chain == null) return List.of();
    final var refused = new ArrayList<Refused>();
    for (final var word : chain.words()) {
      if (!selectedName(word).equals("from")) continue;
      final var args = word.getArguments().stream().map(ChainReader::unwrappedArgument).toList();
      refused.addAll(unknownStep(path.getCompilationUnit(), field, label, args));
    }
    return List.copyOf(refused);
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
   * The refusals of the steps of {@code args}, method references of a {@code from} of the chain
   * {@code field} holds in {@code unit}, named {@code label}, that name a method their class,
   * resolved by the names in scope, does not have, in the order written. Each step names its own
   * class, so one unknown step leaves the classes of the others certain; the steps after one whose
   * class is not certain are not judged.
   */
  private List<Refused> unknownStep(
    final CompilationUnitTree unit,
    final VariableElement field,
    final String label,
    final List<? extends ExpressionTree> args
  ) {
    if (!args.stream().allMatch(MemberReferenceTree.class::isInstance)) return List.of();
    final var written = args.stream().map(Object::toString).toList();
    final var refused = new ArrayList<Refused>();
    for (var i = 0; i < args.size(); i++) {
      final var reference = (MemberReferenceTree) args.get(i);
      if (reference.getMode() != MemberReferenceTree.ReferenceMode.INVOKE) break;
      final var owner = ScopedTypes.resolve(
        env.getElementUtils(),
        unit,
        reference.getQualifierExpression().toString(),
        (TypeElement) field.getEnclosingElement()
      );
      // A class Lombok fills in may lack a method Lombok has yet to add.
      if (owner == null || lombokFilled(owner)) break;
      final var name = reference.getName().toString();
      final var named = ElementFilter.methodsIn(env.getElementUtils().getAllMembers(owner))
        .stream()
        .anyMatch(method -> method.getSimpleName().contentEquals(name));
      if (!named) refused.add(new Refused(reference, unknownStep(owner, name, written, i, label)));
    }
    return refused;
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
    return (selectedName(root).equals("map") || selectedName(root).equals("mapStrict")) &&
      root.getArguments().size() == 1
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
   * changes what it makes: an {@code ignoring} only says what a {@code mapStrict} leaves unread.
   */
  static boolean chainWordless(final Trees trees, final VariableElement field) {
    if (!(trees.getTree(field) instanceof VariableTree variable)) return false;
    final var chain = chainOf(variable.getInitializer());
    return (
      chain != null &&
      chain
        .words()
        .stream()
        .allMatch(word -> selectedName(word).equals("ignoring"))
    );
  }

  /**
   * Why the initializer of {@code field}, declared as a mapper, starts a chain at {@code map(...)}
   * this reader cannot compile, or null where it starts none, is one it compiles, or holds a word
   * no chain has.
   */
  static String unreadableChain(final Trees trees, final VariableElement field) {
    if (!mapperTyped(field) || !(trees.getTree(field) instanceof VariableTree variable)) return null;
    final var calls = mapRooted(variable.getInitializer());
    if (calls == null || chainOf(variable.getInitializer()) != null) return null;
    if (calls.size() < 2 || !selectedName(calls.get(1)).equals("to")) return "map(...) has no to(...) after it";
    // A word no chain has is a method javac cannot find, which javac reports itself.
    for (final var word : calls.subList(2, calls.size())) if (!CHAIN_WORDS.contains(selectedName(word))) return null;
    return "its value is not written here as map(...).to(...)";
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
   * The words of a chain, read into the configuration the class is emitted from: a {@code set}
   * reading one property as a pass-through, a path as a source path, a method of the source as a
   * computed value, a {@code fromService} as a service call and an {@code each} as the conversion
   * of each element through the generated class of the field it names.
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
    final var rows = new Rows(unit, source, target, pkg, chainSimpleName(field), fieldName);
    rows.chain = new ArrayList<>();
    rows.chainField = field;
    rows.readsAll = selectedName(chain.start()).equals("mapStrict");
    // A step naming a method its class lacks is refused from the names written, before anything
    // attributes the chain, which would have javac report it first.
    final var unknown = new ArrayList<Refused>();
    for (final var word : chain.words()) {
      if (!selectedName(word).equals("from")) continue;
      unknown.addAll(unknownStep(unit, field, fieldName, word.getArguments().stream().map(Rows::unwrapped).toList()));
    }
    if (!unknown.isEmpty()) return new Mistakes(List.copyOf(unknown), null, false);
    final var props = new MirrorProps(env.getTypeUtils(), env.getElementUtils());
    final var filled = new ArrayList<String>();
    final var kinds = new ArrayList<String>();
    final var words = new ArrayList<MethodInvocationTree>();
    for (final var word : chain.words()) {
      if (!selectedName(word).equals("ignoring")) {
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
    // A property more than one word fills is one refusal, which follows the words' own, as the
    // running program finds it: the first word filling it is read as any other, so the property
    // counts as written, and the words filling it again are not read.
    final var twice = new ChainRules<>(props).everyFilledTwice(fieldName, target.asType(), filled, kinds);
    final var filledOnce = new HashSet<String>();
    // A refused word does not stop the reading: the words after it are read as well, and the
    // refused word stands for writing the target property it names.
    final var mistakes = new ArrayList<Refused>();
    var writesKnown = true;
    var readsKnown = true;
    for (var i = 0; i < words.size(); i++) {
      final var word = words.get(i);
      final var fills = twice.isEmpty() ? null : propertyNamed(unit, word.getArguments().getFirst(), target);
      if (fills != null && twice.containsKey(fills) && !filledOnce.add(fills)) {
        MethodInvocationTree again = null;
        if (!selectedName(word).equals("each")) {
          again = words.get(++i);
          if (i + 1 < words.size() && selectedName(words.get(i + 1)).equals("orElse")) i++;
        }
        readsKnown &= readsKnown(unit, word, again);
        continue;
      }
      final var rowsBefore = rows.chain.size();
      final Refused refused;
      MethodInvocationTree filler = null;
      if (selectedName(word).equals("each")) refused = rows.chainEach(word, props);
      else {
        filler = words.get(++i);
        final var notAProperty = notAProperty(unit, word, filler, source, target, props, fieldName);
        if (notAProperty != null) {
          mistakes.add(notAProperty);
          if (i + 1 < words.size() && selectedName(words.get(i + 1)).equals("orElse")) i++;
          // Either the property written is no property, or the step read is none: what was meant
          // is not known.
          if (isProperty(props, target, propertyNamed(unit, word.getArguments().getFirst(), target))) {
            rows.standsFor(word);
          } else writesKnown = false;
          readsKnown = false;
          continue;
        }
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
          case "fromService" -> rows.chainUsing(filler, word.getArguments().getFirst(), orElse);
          case "to" -> orElse == null
            ? rows.chainTo(filler, word.getArguments().getFirst())
            : Refused.javacReports(orElse);
          default -> Refused.javacReports(filler);
        };
      }
      if (refused == null) continue;
      mistakes.add(refused);
      rows.chain.subList(rowsBefore, rows.chain.size()).clear();
      if (refused.message() == null) writesKnown = false;
      else if (isProperty(props, target, propertyNamed(unit, word.getArguments().getFirst(), target))) {
        rows.standsFor(word);
      } else writesKnown = false;
      readsKnown &= refused.message() != null && readsKnown(unit, word, filler);
    }
    for (final var refusal : twice.values()) mistakes.add(new Refused(chain.to(), refusal));
    if (mistakes.isEmpty()) {
      rows.readsOf(words, props);
      return rows.parsed();
    }
    // A refused word may be one whose reads cannot be followed; the refusals stand either way.
    try {
      rows.readsOf(words, props);
    } catch (final RuntimeException unfollowed) {
      readsKnown = false;
    }
    return new Mistakes(List.copyOf(mistakes), writesKnown ? rows.parsed() : null, readsKnown);
  }

  /**
   * Whether what the refused {@code word}, filled by {@code filler} (null for an {@code each}),
   * reads of the source is known from its words alone: an {@code each} reads the property of its
   * name, a {@code to} reads nothing, and a {@code from} whose every step is a method reference
   * javac resolves reads what its steps name. A lambda, a mapper and a service may read anything.
   */
  private boolean readsKnown(
    final CompilationUnitTree unit,
    final MethodInvocationTree word,
    final MethodInvocationTree filler
  ) {
    if (filler == null) return selectedName(word).equals("each");
    return switch (selectedName(filler)) {
      case "to" -> true;
      case "from" -> filler
        .getArguments()
        .stream()
        .map(Rows::unwrapped)
        .allMatch(arg -> arg instanceof MemberReferenceTree && elementAt(unit, arg) instanceof ExecutableElement);
      default -> false;
    };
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
   * is known, else null.
   */
  record Nameless(String parameter, String type) {}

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
    final var found = new Nameless[1];
    new TreeScanner<Void, Void>() {
      @Override
      public Void visitLambdaExpression(final LambdaExpressionTree lambda, final Void unused) {
        // A lambda of the chain itself: its one parameter is the source.
        if (found[0] == null && lambda.getParameters().size() == 1) {
          final var bound = new HashMap<String, TypeMirror>();
          bound.put(lambda.getParameters().getFirst().getName().toString(), source.asType());
          new Walk(unit, enclosing, bound, found).scan(lambda.getBody(), null);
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
    // The receivers of the calls whose arguments the walk is inside, innermost last: a lambda
    // handed to a static method inside them takes its type from the nearest.
    private final ArrayDeque<ExpressionTree> receivers = new ArrayDeque<>();

    Walk(
      final CompilationUnitTree unit,
      final TypeElement enclosing,
      final Map<String, TypeMirror> bound,
      final Nameless[] found
    ) {
      this.unit = unit;
      this.enclosing = enclosing;
      this.bound = bound;
      this.found = found;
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
        found[0] = new Nameless(lambda.getParameters().getFirst().getName().toString(), null);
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
        found[0] = new Nameless(lambda.getParameters().getFirst().getName().toString(), name);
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
   * Telescope.mapStrict}, however the call is written: a class's own method of that name starts no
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
      return new Refused(
        null,
        field.getEnclosingElement().getSimpleName() +
          "." +
          field.getSimpleName() +
          ": its source is not in this compilation"
      );
    }
    final var unit = trees.getPath(field).getCompilationUnit();
    final var fieldName = field.getEnclosingElement().getSimpleName() + "." + field.getSimpleName();
    final var chain = chainOf(variable.getInitializer());
    if (chain != null) return readChain(unit, field, chain, fieldName);
    return new Refused(
      variable.getInitializer() == null ? variable : variable.getInitializer(),
      fieldName + " must be initialised by a map(...).to(...) chain written in place"
    );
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

  /** The words of one chain, accumulated into the pair's configuration. */
  private final class Rows {

    private final CompilationUnitTree unit;
    private final TypeElement source;
    private final TypeElement target;
    private final String pkg;
    private final String generatedName;
    private final Map<String, String> renames = new LinkedHashMap<>();
    private final Map<String, List<String>> fanouts = new LinkedHashMap<>();
    private final Map<String, String> viaMappers = new LinkedHashMap<>();
    private final Map<String, String> computedFrom = new LinkedHashMap<>();
    private final Set<String> targetsWritten = new LinkedHashSet<>();

    /** The word that first wrote each target property, for a refusal to be reported at. */
    private final Map<String, Tree> writtenAt = new LinkedHashMap<>();

    /** Records that {@code row} writes target property {@code property}; false where one did. */
    private boolean writes(final Tree row, final String property) {
      writtenAt.putIfAbsent(property, row);
      return targetsWritten.add(property);
    }

    private final List<String> rowKinds = new ArrayList<>();
    private final List<String> rowAccessors = new ArrayList<>();
    private final List<GeneratedClass> classes = new ArrayList<>();
    private final Set<String> awaits = new LinkedHashSet<>();
    private final List<SourcePath> sourcePaths = new ArrayList<>();
    private final List<ServiceUse> services = new ArrayList<>();

    /** How many words have been read, which is the place of the word being read. */
    private int order;

    /** The field the words are read from, as {@code Carrier.FIELD}, which a refusal names. */
    private final String fieldName;

    Rows(
      final CompilationUnitTree unit,
      final TypeElement source,
      final TypeElement target,
      final String pkg,
      final String generatedName,
      final String fieldName
    ) {
      this.unit = unit;
      this.source = source;
      this.target = target;
      this.pkg = pkg;
      this.generatedName = generatedName;
      this.fieldName = fieldName;
    }

    /** A chain's words as the shared pair walk reads them. */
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

    /**
     * Whether the chain is a {@code mapStrict(...)}, which insists every source property is read.
     */
    private boolean readsAll;

    /** What the chain's words read, for a {@code mapStrict}. */
    private final List<ReadsAll.Path<TypeMirror>> readPaths = new ArrayList<>();

    /** The chains a {@code from(MAPPER)} hands the whole source to, which read for this one. */
    private final List<Handed> wholeFrom = new ArrayList<>();

    /** What the chain's {@code ignoring} words name. */
    private final List<IgnoringRules.Named<TypeMirror>> excepted = new ArrayList<>();

    /** The notes of what the chain's words count read without the build seeing the read. */
    private final List<String> readNotes = new ArrayList<>();

    /** The methods the chain's words hand the whole source to, whose reads nobody sees. */
    private final List<String> readBlind = new ArrayList<>();

    /** Reads the properties an {@code ignoring} {@code word} names, each a method reference. */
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
          new IgnoringRules.Named<>(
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
        if (selectedName(filler).equals("fromService")) {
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
        // The mapper of each case reads under the case it takes.
        if (boundToKinds(filler)) {
          for (final var arg : args) {
            if (
              elementAt(unit, arg) instanceof VariableElement named &&
              named.asType() instanceof DeclaredType mapperType &&
              mapperType.getTypeArguments().size() == 2
            ) {
              final var whole = new Handed(named, env.getTypeUtils().erasure(mapperType.getTypeArguments().getFirst()));
              if (!wholeFrom.contains(whole)) wholeFrom.add(whole);
            }
          }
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

    /**
     * Whether {@code type} is a class of the application, whose properties a mapStrict asks about.
     */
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
     * The target properties a chain's {@code from} or {@code fromService} fills, each with its word
     * as a failure names it, as {@code set(CalendarEvent::start)}.
     */
    private final Map<String, String> places = new HashMap<>();

    /**
     * {@code computedFrom}, each value a chain's word computes wrapped so its failure says where it
     * happened, as the runtime path's does: an expression still, so it reads what the generated
     * class's method has in scope.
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
            generatedName +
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
          .append(generatedName)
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
     * The generated class a word naming {@code mapperField}, a chain, converts through, by its
     * qualified name. The words of a field compiled apart are not in sight, so it is the class the
     * marker its compilation left names for that very field, which {@link #namesApart} has found on
     * the class path.
     */
    private String generatedOf(
      final VariableElement mapperField,
      final DeclaredType mapperSource,
      final DeclaredType mapperTarget
    ) {
      final var owner = (TypeElement) mapperField.getEnclosingElement();
      if (trees.getTree(mapperField) == null) {
        final var generated = markedClass(mapperField);
        apartCalls.putIfAbsent(generated, owner.getSimpleName() + "." + mapperField.getSimpleName());
        return generated;
      }
      final var ownerPkg = env.getElementUtils().getPackageOf(owner).getQualifiedName().toString();
      return (ownerPkg.isEmpty() ? "" : ownerPkg + ".") + chainSimpleName(mapperField);
    }

    /**
     * The generated class written for {@code mapperField}, a chain compiled apart: the class its
     * name rule gives, where it is on the class path and holds the constant {@link #MAPPER_FIELD}
     * naming that very field, else null. A class of the same name written for another field, as one
     * of a nested class of the same simple name, is never taken for it; an older-form field, whose
     * generated class holds no such constant, runs on the runtime path.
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
     * Whether {@code mapperField} has no generated class, which leaves this chain on the runtime
     * path: a field in sight whose initializer is no chain, or one compiled apart with no class its
     * marker names for it on the class path. The field is kept for the note on this chain.
     */
    private boolean namesApart(
      final VariableElement mapperField,
      final DeclaredType mapperSource,
      final DeclaredType mapperTarget
    ) {
      final var tree = trees.getTree(mapperField);
      final var generated =
        tree == null
          ? markedClass(mapperField) != null
          : tree instanceof VariableTree named && chainOf(named.getInitializer()) != null;
      if (generated) return false;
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
        final var type = unnamed((TypeElement) side.asElement());
        if (type != null) {
          if (nestedThrough == null) nestedThrough = type;
          return true;
        }
      }
      final var hidden = hiddenIn(
        mapperField,
        (TypeElement) mapperSource.asElement(),
        (TypeElement) mapperTarget.asElement()
      );
      if (hidden != null) {
        if (nestedThrough == null) nestedThrough = hidden;
        return true;
      }
      // A chain whose own words name such a chain, at any depth, is left to the runtime path too,
      // and has no generated class either.
      final var through = nestedNamed(mapperField, new HashSet<>());
      if (through == null) return false;
      if (nestedThrough == null) nestedThrough = through;
      return true;
    }

    /**
     * The nested class a mapper the words of the chain {@code chainField} name maps, or one the
     * words of such a mapper's chain name, at any depth; null where there is none. The words are
     * read by name, as their declaring class resolves them, attributing nothing; a lambda's body is
     * not read, since it calls a mapper as it runs.
     */
    private TypeElement nestedNamed(final VariableElement chainField, final Set<VariableElement> seen) {
      if (!seen.add(chainField) || !(trees.getTree(chainField) instanceof VariableTree tree)) return null;
      final var chain = chainOf(tree.getInitializer());
      if (chain == null) return null;
      final var owner = (TypeElement) chainField.getEnclosingElement();
      final var path = trees.getPath(chainField);
      final var fieldUnit = path == null ? null : path.getCompilationUnit();
      for (final var word : chain.words()) {
        for (final var arg : word.getArguments()) {
          final var named = namedField(fieldUnit, owner, arg);
          if (
            named == null ||
            !(named.asType() instanceof DeclaredType declared) ||
            declared.getTypeArguments().size() != 2
          ) continue;
          for (final var side : declared.getTypeArguments()) {
            if (
              side instanceof DeclaredType sideType &&
              sideType.asElement() instanceof TypeElement type &&
              unnamed(type) != null
            ) return unnamed(type);
          }
          if (
            declared.getTypeArguments().get(0) instanceof DeclaredType from &&
            declared.getTypeArguments().get(1) instanceof DeclaredType to
          ) {
            final var hidden = hiddenIn(named, (TypeElement) from.asElement(), (TypeElement) to.asElement());
            if (hidden != null) return hidden;
          }
          final var deeper = nestedNamed(named, seen);
          if (deeper != null) return deeper;
        }
      }
      return null;
    }

    /**
     * The class the chain {@code chainField}, from {@code source} into {@code target}, cannot name
     * or make, where a side of it is a nested class, which leaves that chain on the runtime path;
     * null where it can, or both sides are top-level classes.
     */
    private TypeElement hiddenIn(final VariableElement chainField, final TypeElement source, final TypeElement target) {
      if (
        !(trees.getTree(chainField) instanceof VariableTree tree) ||
        chainOf(tree.getInitializer()) == null ||
        (source.getNestingKind() == NestingKind.TOP_LEVEL && target.getNestingKind() == NestingKind.TOP_LEVEL)
      ) return null;
      final var pkg = env.getElementUtils().getPackageOf(chainField).getQualifiedName().toString();
      final var hidden = Nameable.hidden(env, source, target, pkg);
      return hidden == null ? null : hidden.type();
    }

    /**
     * The static field {@code arg} names, as {@code PLACED} or {@code Payloads.PLACED}, read by
     * name from {@code owner} and the classes around it, or null where it names none.
     */
    private VariableElement namedField(final CompilationUnitTree fieldUnit, final TypeElement owner, final Tree arg) {
      final String name;
      final List<TypeElement> holders = new ArrayList<>();
      if (arg instanceof IdentifierTree identifier) {
        name = identifier.getName().toString();
        for (Element at = owner; at instanceof TypeElement type; at = type.getEnclosingElement()) holders.add(type);
      } else if (arg instanceof MemberSelectTree select && fieldUnit != null) {
        name = select.getIdentifier().toString();
        final var holder = typeByName(fieldUnit, select.getExpression().toString(), owner);
        if (holder != null) holders.add(holder);
      } else {
        return null;
      }
      for (final var holder : holders) {
        for (final var field : ElementFilter.fieldsIn(holder.getEnclosedElements())) {
          if (field.getSimpleName().contentEquals(name) && field.getModifiers().contains(Modifier.STATIC)) return field;
        }
      }
      return null;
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
      final var fieldStep = fieldStep(args, tgtArg);
      if (fieldStep != null) return fieldStep;
      final var mistake = stepMistake(args, orElse, tgtArg);
      if (mistake != null) return mistake;
      final var tgtMethod = methodName(tgtArg);
      final var lambdaLast = args.getLast() instanceof LambdaExpressionTree;
      if (boundToKinds(word)) return chainKinds(word, tgtArg, args, orElse);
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
            ChainWording.lambdaAmongSteps(fieldName, shown, stepsOf(args, tgtArg), simple(source))
          );
        }
        // A lambda Java checked against the property came through an overload whose last
        // parameter is a Computed; one with a typed parameter binds the overload that checks
        // nothing.
        if (lambdaLast && !boundToComputed(word)) {
          return new Refused(args.getLast(), ChainWording.lambdaTyped(fieldName, shown, simple(source)));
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
     * The refusal of a step of {@code args} after the first that is a field holding no mapper, as a
     * {@code Function}, which javac refuses with a page of overloads: a step is a method reference,
     * and the method of a field whose class has one to call is offered; null where none is.
     */
    private Refused fieldStep(final List<? extends ExpressionTree> args, final ExpressionTree tgtArg) {
      final var types = env.getTypeUtils();
      final var mapperClass = env.getElementUtils().getTypeElement(MAPPER_CLASS);
      for (var i = 1; i < args.size(); i++) {
        final var arg = args.get(i);
        if (!(arg instanceof IdentifierTree || arg instanceof MemberSelectTree)) continue;
        if (!(elementAt(unit, arg) instanceof VariableElement held) || held.getKind() != ElementKind.FIELD) continue;
        if (!(held.asType() instanceof DeclaredType declared) || mapperTyped(held)) continue;
        if (
          mapperClass != null && types.isAssignable(types.erasure(declared), types.erasure(mapperClass.asType()))
        ) continue;
        final var written = args.stream().map(Object::toString).toList();
        final var head = "." + ChainWording.setWord(simple(target), methodOf(tgtArg)) + ".from(";
        final var method = onlyMethod((TypeElement) declared.asElement());
        final var unknown = new ArrayList<>(written);
        unknown.set(i, ChainWording.UNKNOWN);
        return new Refused(
          arg,
          ChainWording.stepIsAField(
            fieldName,
            filledName(tgtArg),
            "from(" + String.join(", ", written) + ")",
            arg.toString(),
            declared.asElement().getSimpleName().toString(),
            simple(source),
            head + String.join(", ", written) + ")",
            method == null || i != args.size() - 1 ? null : lambdaThrough(args, arg + "." + method, head),
            head + String.join(", ", unknown) + ")"
          )
        );
      }
      return null;
    }

    /**
     * The word {@code head} closed by one lambda from the source that reads what the steps of
     * {@code args} before the last read, each a method of what the step before gives that takes
     * nothing, and hands it to {@code call}, as {@code o -> UP.apply(o.getNumber())}; null where a
     * step is another kind of method reference.
     */
    private String lambdaThrough(final List<? extends ExpressionTree> args, final String call, final String head) {
      final var parameter = Character.toLowerCase(simple(source).charAt(0)) + "";
      final var read = new StringBuilder(parameter);
      for (final var step : args.subList(0, args.size() - 1)) {
        if (!(step instanceof MemberReferenceTree reference)) return null;
        if (reference.getMode() != MemberReferenceTree.ReferenceMode.INVOKE) return null;
        if (!(elementAt(unit, reference.getQualifierExpression()) instanceof TypeElement)) return null;
        if (
          !(elementAt(unit, reference) instanceof ExecutableElement method) ||
          method.getModifiers().contains(Modifier.STATIC) ||
          !method.getParameters().isEmpty()
        ) return null;
        read.append('.').append(reference.getName()).append("()");
      }
      return head + parameter + " -> " + call + "(" + read + "))";
    }

    /**
     * The one abstract method of {@code type}, a functional interface, by name, as {@code apply};
     * null where {@code type} is no interface or has another number of them.
     */
    private String onlyMethod(final TypeElement type) {
      if (type.getKind() != ElementKind.INTERFACE) return null;
      String only = null;
      for (final var method : ElementFilter.methodsIn(env.getElementUtils().getAllMembers(type))) {
        if (!method.getModifiers().contains(Modifier.ABSTRACT)) continue;
        if (((TypeElement) method.getEnclosingElement()).getQualifiedName().contentEquals("java.lang.Object")) continue;
        if (only != null) return null;
        only = method.getSimpleName().toString();
      }
      return only;
    }

    /**
     * The refusal of a {@code fromService} naming {@code function}, a method reference to a method
     * of a class every form of which takes one value, none of them the class the mapper maps, which
     * javac refuses with a page of overloads; null where a form takes it, takes nothing, or the
     * processor is not sure, as for a static, generic or varargs method.
     */
    private Refused serviceMistake(final ExpressionTree function, final ExpressionTree tgtArg) {
      if (!(function instanceof MemberReferenceTree reference) || chainField == null) return null;
      if (reference.getMode() != MemberReferenceTree.ReferenceMode.INVOKE) return null;
      final var owner = ScopedTypes.resolve(
        env.getElementUtils(),
        unit,
        reference.getQualifierExpression().toString(),
        (TypeElement) chainField.getEnclosingElement()
      );
      if (owner == null) return null;
      final var types = env.getTypeUtils();
      final var name = reference.getName().toString();
      final var head = "." + ChainWording.setWord(simple(target), methodOf(tgtArg));
      // A static method taking what the mapper maps is a step of from(...), not a service's method.
      var statics = 0;
      var named = 0;
      var takesSource = false;
      for (final var method : ElementFilter.methodsIn(env.getElementUtils().getAllMembers(owner))) {
        if (!method.getSimpleName().contentEquals(name)) continue;
        named++;
        if (!method.getModifiers().contains(Modifier.STATIC)) continue;
        statics++;
        if (
          method.getParameters().size() == 1 &&
          types.isAssignable(types.erasure(source.asType()), types.erasure(method.getParameters().getFirst().asType()))
        ) takesSource = true;
      }
      if (named > 0 && statics == named && takesSource) return new Refused(
        function,
        ChainWording.serviceStatic(fieldName, filledName(tgtArg), function.toString(), simple(source), head)
      );
      final var takes = new ArrayList<String>();
      for (final var method : ElementFilter.methodsIn(env.getElementUtils().getAllMembers(owner))) {
        if (!method.getSimpleName().contentEquals(name)) continue;
        if (
          method.getModifiers().contains(Modifier.STATIC) ||
          method.isVarArgs() ||
          !method.getTypeParameters().isEmpty() ||
          method.getParameters().isEmpty()
        ) return null;
        if (method.getParameters().size() != 1) continue;
        final var taken = method.getParameters().getFirst().asType();
        if (!(taken instanceof DeclaredType declared)) return null;
        if (types.isAssignable(types.erasure(source.asType()), types.erasure(taken))) return null;
        final var shown = declared.asElement().getSimpleName().toString();
        if (!takes.contains(shown)) takes.add(shown);
      }
      if (takes.isEmpty()) return null;
      return new Refused(
        function,
        ChainWording.serviceNotTaking(
          fieldName,
          filledName(tgtArg),
          function.toString(),
          owner.getSimpleName().toString(),
          takes,
          simple(source),
          head + ".fromService(" + function + ")",
          head
        )
      );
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
          final var read = new ReadsAll<>(new MirrorProps(types, env.getElementUtils())).readerOf(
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
              read == null ? null : head + simple(source) + "::" + read + ")",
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
      final var valueText = into != null ? intoPrimitive(filled, t, sentPlace(args, t), into) : filled;
      if (!writes(word, t.property())) {
        return new Refused(word, PairingMessages.duplicateTargetRow(simple(source), simple(target), t.property()));
      }
      computedFrom.put(t.property(), valueText);
      places.put(t.property(), ChainWording.setWord(simple(target), t.method()));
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
              sentPlace(args, t) +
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
          ChainWording.mapperNotAField(
            fieldName,
            "set(" + simple(target) + "::" + t.method() + ").from(" + ChainWording.UNKNOWN + ")",
            simple(source),
            heldName(t.type())
          )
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
      if (!writes(word, t.property())) {
        return new Refused(word, PairingMessages.duplicateTargetRow(simple(source), simple(target), t.property()));
      }
      computedFrom.put(t.property(), valueText);
      rowKinds.add("From");
      rowAccessors.add(">" + t.method() + mark);
      chain.add(new PairWalk.KeyedRow<>(source.asType(), target.asType(), PairWalk.RowKind.KEEP, null, t.method()));
      return null;
    }

    /**
     * Whether javac bound the {@code from} call {@code word} to the overload taking two or more
     * mappers, one for each case of a sealed source.
     */
    private boolean boundToKinds(final MethodInvocationTree word) {
      return (
        elementAt(unit, word.getMethodSelect()) instanceof ExecutableElement chosen &&
        chosen.isVarArgs() &&
        chosen.getParameters().size() == 3 &&
        env.getTypeUtils().erasure(chosen.getParameters().getFirst().asType()).toString().equals(MAPPER_CLASS)
      );
    }

    /**
     * A chain's {@code from(FIRST, SECOND, ...)}: the target property is what the generated mapper
     * of the field taking the source's case makes of it, in a {@code switch} over the cases each
     * field takes, each called directly, its services handed on. The shared rule refuses mappers
     * that do not take each case exactly once.
     */
    private Refused chainKinds(
      final MethodInvocationTree word,
      final ExpressionTree tgtArg,
      final List<? extends ExpressionTree> args,
      final MethodInvocationTree orElse
    ) {
      final var helper = orElse == null ? null : orElseHelper(orElse, tgtArg);
      if (helper instanceof Refused refused) return refused;
      final var tgt = accessor(tgtArg, target);
      if (tgt instanceof Refused refused) return refused;
      final var t = (Accessor) tgt;
      final var types = env.getTypeUtils();
      final var fields = new ArrayList<VariableElement>(args.size());
      final var sources = new ArrayList<DeclaredType>(args.size());
      final var targets = new ArrayList<DeclaredType>(args.size());
      final var written = "set(" + simple(target) + "::" + t.method() + ").from(...)";
      for (final var mapperArg : args) {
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
            ChainWording.mapperNotAField(fieldName, written, simple(source), heldName(t.type()))
          );
        }
        final var later = declaredLater(word, mapperField, written);
        if (later != null) return later;
        fields.add(mapperField);
        sources.add(mapperSource);
        targets.add(mapperTarget);
      }
      final var props = new MirrorProps(types, env.getElementUtils());
      final var takers = new ArrayList<KindRules.Taker<TypeMirror>>(fields.size());
      final var names = new ArrayList<String>(fields.size());
      for (var i = 0; i < fields.size(); i++) {
        final var name = takerName(fields.get(i));
        names.add(name);
        takers.add(
          new KindRules.Taker<>(
            name,
            fields.get(i),
            types.erasure(sources.get(i)),
            types.erasure(targets.get(i)),
            sources.get(i)
          )
        );
      }
      final var refusal = new KindRules<>(props).refusal(
        new KindRules.Word<>(
          fieldName,
          types.erasure(source.asType()),
          types.erasure(target.asType()),
          t.property(),
          t.type(),
          "." + ChainWording.setWord(simple(target), t.method()) + ".from(" + String.join(", ", names) + ")"
        ),
        takers
      );
      if (refusal != null) return new Refused(word, refusal);
      final var mark = orElse == null ? "" : "?";
      var apart = false;
      for (var i = 0; i < fields.size(); i++) {
        apart |= namesNestedChain(fields.get(i), sources.get(i), targets.get(i));
        apart |= namesApart(fields.get(i), sources.get(i), targets.get(i));
      }
      // The generated switch names each case the mappers take, which its package must reach.
      for (var i = 0; !apart && i < fields.size(); i++) {
        if (accessible(sources.get(i))) continue;
        final var unnamed = (TypeElement) sources.get(i).asElement();
        return new Refused(
          word,
          KindWording.caseUnreachable(
            fieldName,
            t.property(),
            simple(unnamed),
            env.getElementUtils().getPackageOf(unnamed).getQualifiedName().toString(),
            pkg
          )
        );
      }
      if (!writes(word, t.property())) {
        return new Refused(word, PairingMessages.duplicateTargetRow(simple(source), simple(target), t.property()));
      }
      rowKinds.add("Kinds");
      rowAccessors.add(">" + t.method() + mark);
      chain.add(new PairWalk.KeyedRow<>(source.asType(), target.asType(), PairWalk.RowKind.KEEP, null, t.method()));
      // A mapper with no generated class leaves the chain on the runtime path.
      if (apart) return null;
      // One case each: a plain switch over the classes the mappers take, each into its mapper's
      // generated class.
      final var cases = new StringBuilder("switch (" + SOURCE + ") {");
      for (var i = 0; i < fields.size(); i++) {
        final var via = generatedOf(fields.get(i), sources.get(i), targets.get(i));
        if (env.getElementUtils().getTypeElement(via) == null) awaits.add(via);
        final var variable = "__case" + i;
        cases
          .append(" case ")
          .append(caseType((TypeElement) sources.get(i).asElement()))
          .append(' ')
          .append(variable)
          .append(" -> ")
          .append(via)
          .append(".forward(")
          .append(variable)
          .append(");");
      }
      // A case the source gained after this class was compiled is refused as the runtime path
      // refuses it.
      cases
        .append(" default -> throw io.github.eschizoid.telescope.ChainValues.noMapperTakes(\"")
        .append(fieldName)
        .append("\", \"")
        .append(t.property())
        .append("\", ")
        .append(SOURCE)
        .append(
          names
            .stream()
            .map(each -> ", \"" + each + "\"")
            .reduce("", String::concat)
        )
        .append("); }");
      final var filled = defaultedOr("(" + cases + ")", (String) helper);
      final var into = writtenPrimitive(t);
      computedFrom.put(t.property(), into != null ? intoPrimitive(filled, t, t.property(), into) : filled);
      return null;
    }

    /**
     * How a word of this chain names {@code mapperField}: by the field alone where the chain's
     * class declares it, as {@code PLACED}, else by its class and the field, as {@code
     * Payloads.PLACED}.
     */
    private String takerName(final VariableElement mapperField) {
      final var owner = mapperField.getEnclosingElement();
      return chainField != null && owner.equals(chainField.getEnclosingElement())
        ? mapperField.getSimpleName().toString()
        : owner.getSimpleName() + "." + mapperField.getSimpleName();
    }

    /**
     * {@code type} as a {@code case} names it, in full, its type parameters each {@code ?}: a
     * pattern of a generic class matches every value of it.
     */
    private static String caseType(final TypeElement type) {
      final var parameters = type.getTypeParameters().size();
      return (
        type.getQualifiedName() +
        (parameters == 0 ? "" : "<" + String.join(", ", Collections.nCopies(parameters, "?")) + ">")
      );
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
      if (mapperField.equals(chainField)) return new Refused(at, ChainWording.mapperDeclaredLater(fieldName, word));
      final var owner = (TypeElement) mapperField.getEnclosingElement();
      return new Refused(
        at,
        ChainWording.mapperDeclaredBelow(fieldName, word, owner.getSimpleName() + "." + mapperField.getSimpleName())
      );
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
            ChainWording.receiverUnreachable(fieldName, shownStep, written, receiver, "is no static final field")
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
            "is no static final field the generated mapper can reach"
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

    /** The field holding the chain whose words are read. */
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
     * Records that the refused {@code word} writes the target property its first argument names, so
     * the checks of the whole chain count that property written and nothing read for it.
     */
    void standsFor(final MethodInvocationTree word) {
      chain.add(
        new PairWalk.KeyedRow<>(
          source.asType(),
          target.asType(),
          PairWalk.RowKind.KEEP,
          null,
          methodName(word.getArguments().getFirst())
        )
      );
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
      if (!writes(word, t.property())) {
        return new Refused(word, PairingMessages.duplicateTargetRow(simple(source), simple(target), t.property()));
      }
      computedFrom.put(t.property(), (String) value);
      rowKinds.add("To");
      rowAccessors.add(">" + methodName(tgtArg));
      chain.add(
        new PairWalk.KeyedRow<>(source.asType(), target.asType(), PairWalk.RowKind.KEEP, null, methodName(tgtArg))
      );
      return null;
    }

    /**
     * A chain's {@code from(step, MAPPER)}: the target property {@code tgtArg} names is what the
     * generated class of the field {@code MAPPER} names makes of the source property {@code
     * stepArg} reads. A chain of this compilation whose pair is exactly the two properties' types
     * is converted through as that pair's own generated class, by its name; any other field's
     * generated class as a {@code via}.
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
          ChainWording.mapperNotAField(
            fieldName,
            "set(" + simple(target) + "::" + t.method() + ").from(" + stepArg + ", " + ChainWording.UNKNOWN + ")",
            heldName(s.type()),
            heldName(t.type())
          )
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
      // A mapper of the values inside two generic objects given type arguments that differ
      // converts each of them, the rest by name, as a pair below planned in the mapper's lane.
      final var inside =
        !elements &&
        trees.getTree(mapperField) instanceof VariableTree held &&
        chainOf(held.getInitializer()) != null &&
        new ChainRules<>(props).convertsInside(
          source.asType(),
          target.asType(),
          s.property(),
          t.property(),
          mapperSource
        );
      if (elements) {
        final var refused = eachRefused(word, s, t, mapperField, mapperSource, mapperTarget, props);
        if (refused != null) return refused;
      } else if (inside) {
        final var misfit = new ChainRules<>(props).insideRefusal(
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
        inside ||
        (mapperSource.asElement().getKind() != ElementKind.ENUM &&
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
              // Values given type arguments, or typed by a type variable, are converted
              // through
              // the mapper's own class, which takes the variable's bound.
              !(s.type() instanceof TypeVariable) &&
              !(s.type() instanceof DeclaredType given && !given.getTypeArguments().isEmpty()) &&
              !(t.type() instanceof DeclaredType held && !held.getTypeArguments().isEmpty())));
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
        mapperTarget,
        mapperField.getEnclosingElement().getSimpleName() + "." + mapperField.getSimpleName()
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
      if (!writes(word, t.property())) {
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
      if (!writes(word, t.property())) {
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
      rowKinds.add("From");
      rowAccessors.add(s.method() + ">" + t.method() + mark);
      chain.add(
        new PairWalk.KeyedRow<>(source.asType(), target.asType(), PairWalk.RowKind.CONVERTING, s.method(), t.method())
      );
      return null;
    }

    /**
     * A chain's {@code fromService(...)}, filling the target property {@code tgtArg} names with
     * what a method of a bean makes of the source, or gives.
     */
    Refused chainUsing(
      final MethodInvocationTree word,
      final ExpressionTree tgtArg,
      final MethodInvocationTree orElse
    ) {
      order++;
      final var function = word.getArguments().getFirst();
      if (function instanceof LambdaExpressionTree lambda) return lambdaGiven("fromService", tgtArg, lambda);
      final var mistake = serviceMistake(function, tgtArg);
      if (mistake != null) return mistake;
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
        "set(" + accessorName(tgtArg) + ").fromService(" + s.name() + ")"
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
     * generated class of the field {@code MAPPER} names makes of the elements of the source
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
          ChainWording.mapperNotAField(
            fieldName,
            "each(" + tgtArg + ", " + ChainWording.UNKNOWN + ")",
            heldName(namedProperty(source, t.property())),
            heldName(t.type())
          )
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
      // pair's own generated class, which the elements convert through as a nested pair, by its
      // name. That
      // needs no member of the generated class, so it holds when both generated classes are written
      // in one round, the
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
      final var shown = word.equals("fromService")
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
     * Records the word just read under the kind and accessors the generated provider names a
     * chain's words by, in place of those it was first recorded with: the runtime finds the
     * generated class by the words' kinds and accessors, which it reads without deciding what each
     * word stands for.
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
     * t}: refused where it is null, named by {@code field}, as the runtime path refuses it.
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
     * reference: the parameter of the setter, constructor or builder member the target is built
     * through, whatever its getter gives, as the runtime path decides it; the property's own type
     * for a record or where no such member is known.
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
     * Where the value {@code args}, the steps of a {@code from}, give was sent, as a refusal of it
     * names it: the source properties they read, joined by dots while each is a property of what
     * the one before gave, as {@code addr.country}; the target property {@code t} where the first
     * reads none, as the runtime path names it.
     */
    private String sentPlace(final List<? extends ExpressionTree> args, final Accessor t) {
      final var types = env.getTypeUtils();
      final var props = new MirrorProps(types, env.getElementUtils());
      final var names = new ArrayList<String>(args.size());
      TypeMirror receiver = types.erasure(source.asType());
      for (final var arg : args) {
        if (
          receiver == null ||
          !(arg instanceof MemberReferenceTree reference) ||
          !(trees.getElement(TreePath.getPath(unit, arg)) instanceof ExecutableElement method)
        ) break;
        final var called = methodName(arg);
        final var owner = types.asElement(receiver);
        final var name =
          owner != null && owner.getKind() == ElementKind.RECORD ? called : PropertyNames.property(called);
        if (
          props
            .properties(receiver)
            .stream()
            .noneMatch(p -> p.name().equals(name))
        ) break;
        names.add(name);
        receiver = referenceGives(reference, method, receiver);
      }
      return names.isEmpty() ? t.property() : String.join(".", names);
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
        renames,
        fanouts,
        viaMappers,
        placed(computedFrom),
        rowKinds,
        rowAccessors,
        classes,
        awaits,
        sourcePaths,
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

    /**
     * What a {@code service(...)} argument calls, as the generated class writes it: the Java
     * expression, on the service's parameter and on {@code argument} where the function takes a
     * value after the service, the service's class, what the function gives, what it takes after
     * the service, and how a message names it, as the runtime path names the function.
     */
    private record Served(String expression, TypeElement service, TypeMirror gives, TypeMirror takes, String name) {}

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
        return new Refused(at, "the service this step calls is not a class the generated mapper can take");
      }
      if (!reachable(service, service)) return new Refused(at, unreachable(service, "class"));
      final var variable = serviceVariable(service, env.getElementUtils());
      final var gives = bound(typeArguments.getLast());
      final var takes = arity == 1 ? bound(typeArguments.get(1)) : null;
      final var after = arity == 1 ? argument : "";
      if (
        (function instanceof IdentifierTree || function instanceof MemberSelectTree) &&
        elementAt(unit, function) instanceof VariableElement held &&
        held.getKind() == ElementKind.FIELD
      ) {
        if (!held.getModifiers().contains(Modifier.STATIC) || !held.getModifiers().contains(Modifier.FINAL)) {
          return new Refused(
            function,
            "a service function is one the generated mapper can name: a method reference" +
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
          "a service function is written as a method reference (Catalog::price), or a static" +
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
        "a service function is an instance method of the service (Catalog::price), a" +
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

    /**
     * The simple name of the class {@code type} holds where it is a list, a set or an {@code
     * Optional}, or of a map's values, else of {@code type} itself; null where it names none.
     */
    private String heldName(final TypeMirror type) {
      if (!(type instanceof DeclaredType declared)) return null;
      final var arguments = declared.getTypeArguments();
      final var held = arguments.isEmpty() ? declared : arguments.getLast();
      return held instanceof DeclaredType named ? named.asElement().getSimpleName().toString() : null;
    }

    /** The type of the property {@code name} of {@code owner}, or null where it has none. */
    private TypeMirror namedProperty(final TypeElement owner, final String name) {
      for (final var property : new MirrorProps(env.getTypeUtils(), env.getElementUtils()).properties(owner.asType()))
        if (property.name().equals(name)) return property.member();
      return null;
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
     * The target property {@code tgtArg} names, filled with what the service call {@code s} makes
     * of the source, or gives where {@code supplier}, which {@code fnArg} wrote and a refusal of it
     * is reported on; {@code rowText} is how a refusal of a call made without the service names the
     * word.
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
      if (!writes(row, t.property())) {
        return new Refused(row, PairingMessages.duplicateTargetRow(simple(source), simple(target), t.property()));
      }
      computedFrom.put(t.property(), value);
      places.put(t.property(), ChainWording.setWord(simple(target), t.method()));
      rowKinds.add(supplier ? "Compute" : "ComputeFromSource");
      rowAccessors.add(">");
      services.add(
        new ServiceUse(s.service(), rowText, simple(target) + "." + t.property() + ": computed by " + callOf(s))
      );
      return null;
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
      sourcePaths.add(written);
      rowKinds.add("FromTelescopeTo");
      rowAccessors.add(named + ">" + t.method());
      return null;
    }

    /** The source path {@code hops} step through into {@code target}, at this word's place. */
    private SourcePath sourcePathOf(final String target, final List<?> hops) {
      final var properties = new ArrayList<String>();
      final var methods = new ArrayList<String>();
      for (final var hop : hops) {
        properties.add(((Accessor) hop).property());
        methods.add(((Accessor) hop).method());
      }
      return new SourcePath(target, List.copyOf(properties), List.copyOf(methods), order);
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
            "an inline lambda in a path can't be compiled into the generated mapper; name the property with a" +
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

    /** The simple name of the class {@code type} erases to. */
    private String simpleNameOf(final TypeMirror type) {
      final var element = env.getTypeUtils().asElement(type);
      return element == null ? type.toString() : element.getSimpleName().toString();
    }

    /**
     * A {@code from} word of one step filling a target property with what a method makes of the
     * source, written into the generated class as a direct call on {@link #SOURCE}: {@code
     * Names.full(s)} for a static method, {@code s.initials()} for a method of the source or of a
     * type it extends, a constructor call, a call on a {@code static final} field, or {@code apply}
     * on a {@code static final} field holding the function. The word names no source property, so
     * it records no write of one, and the target property it fills counts as written.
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
      if (!writes(row, t.property())) {
        return new Refused(row, PairingMessages.duplicateTargetRow(simple(source), simple(target), t.property()));
      }
      computedFrom.put(t.property(), value);
      places.put(t.property(), ChainWording.setWord(simple(target), t.method()));
      rowKinds.add("ComputeFromSource");
      rowAccessors.add(">");
      return null;
    }

    /**
     * The expression a {@code from} word of one step reads its value with when its step is a {@code
     * static final} field: a call of that field's {@code apply} on {@link #SOURCE}, with what it
     * gives. The refusal where the field is not static and final, the generated class cannot reach
     * it, its function does not take the source, or it gives a value the target's property does not
     * hold; null where {@code arg} names no field.
     */
    private Object heldFunction(final ExpressionTree arg, final Accessor into) {
      if (!(arg instanceof IdentifierTree || arg instanceof MemberSelectTree)) return null;
      if (!(elementAt(unit, arg) instanceof VariableElement held) || held.getKind() != ElementKind.FIELD) return null;
      if (!held.getModifiers().contains(Modifier.STATIC) || !held.getModifiers().contains(Modifier.FINAL)) {
        return new Refused(
          arg,
          "a computed value comes from a function the generated mapper can name: a method" +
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
     * Records that {@code src} is written into {@code tgt}, refusing a second write into one
     * target, a source property the shared spec refuses to claim twice, and a source written into
     * two targets through different conversions.
     */
    private Refused write(final Tree row, final String src, final String tgt, final Object conversion) {
      if (!writes(row, tgt)) {
        return new Refused(row, PairingMessages.duplicateTargetRow(simple(source), simple(target), tgt));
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
          "one source property is written into several targets through one conversion;" +
            " property '" +
            src +
            "' is converted differently for '" +
            tgt +
            "', which the generated mapper has no form for yet"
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

    /** The accessor a word's argument names on {@code side}, or the refusal. */
    private Object accessor(final ExpressionTree arg, final TypeElement side) {
      return accessor(arg, side, (DeclaredType) side.asType());
    }

    /**
     * The accessor a word's argument names on {@code side}, read as a member of {@code as}, the
     * type {@code side} is given where the word reads it; or the refusal.
     */
    private Object accessor(final ExpressionTree arg, final TypeElement side, final DeclaredType as) {
      if (!(arg instanceof MemberReferenceTree)) {
        return new Refused(
          arg,
          "an accessor is written as a method reference (User::email); a telescope" +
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
            "this step names " +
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
          "this step reads " +
            declaring.getSimpleName() +
            "::" +
            accessor.getSimpleName() +
            ", which is not a property of " +
            side.getSimpleName()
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
            "; a step names a record component, or a bean's getX() or isX()"
        );
      }
      // Read as a member of a class the compilation does not have yet, as one a later round writes,
      // the accessor has no method type; the word is read again once the class exists.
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
          "a converter or supplier is written as a method reference" +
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
            " has a receiver the generated class cannot name; reference a static method, an unbound" +
            " instance method, a constructor, or a method of a static final field"
        );
      }
      if (!reachable(method, owner)) return new Refused(arg, unreachable(owner, method.getSimpleName()));
      return new Call(text, method);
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

    /**
     * Whether code in the generated class's package can name {@code member} of {@code owner}:
     * neither it nor any class enclosing it is private, and each is public or in that package.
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
        " cannot be called from the generated class in package '" +
        pkg +
        "'; make it public, or move it into that package"
      );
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
   * A property a word's method reference reads: its name, its type, boxed where the accessor
   * returns a primitive, which {@code primitive} says, the accessor's name, and the reference
   * itself.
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
