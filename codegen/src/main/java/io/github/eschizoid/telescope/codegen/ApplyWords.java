package io.github.eschizoid.telescope.codegen;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.Trees;
import io.github.eschizoid.telescope.internal.pairing.ApplyRules;
import io.github.eschizoid.telescope.internal.pairing.ApplyWording;
import io.github.eschizoid.telescope.internal.pairing.ChainWording;
import io.github.eschizoid.telescope.internal.pairing.IgnoringRules;
import io.github.eschizoid.telescope.internal.pairing.PropertyNames;
import io.github.eschizoid.telescope.internal.pairing.RefusalLayout;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.PrimitiveType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Types;

/**
 * Reads the initializer of a field declared as a mapper and written as {@code
 * apply(Sent.class).to(Held.class)} followed by its words, into what {@link ApplyEmitter} writes
 * the field's code from. The words are first recognised by the names written, attributing nothing,
 * so a class Lombok has yet to fill in is not typed early; {@link #read} attributes the method
 * references once the classes are complete.
 *
 * <p>A word the runtime path refuses is refused here in the same words, as an error on the field; a
 * word this reader cannot write as code, such as {@code from(step, MAPPER)}, leaves the field to
 * the runtime path with a warning saying why.
 */
final class ApplyWords {

  private static final String TELESCOPE_FQN = ChainReader.TELESCOPE_FQN;
  private static final String UPDATER_FQN = "io.github.eschizoid.telescope.conversion.Updater";
  private static final Set<String> WORDS = Set.of(
    "set",
    "from",
    "fromService",
    "to",
    "orElse",
    "each",
    "matching",
    "protect",
    "ignoring",
    "setOnce"
  );

  /** One step of a {@code from}: how the code calls it on the value before it. */
  record Step(Kind kind, String owner, String method, TypeMirror returns) {
    enum Kind {
      /** A property or method of the value: {@code value.method()}. */
      INSTANCE,
      /** A static method taking the value: {@code Owner.method(value)}. */
      STATIC,
      /** A method of a constant taking the value: {@code Owner.CONSTANT.method(value)}. */
      BOUND,
    }
  }

  /** One {@code set} or {@code each} word, as the emitter writes it. */
  record Word(
    ApplyRules.Kind kind,
    String property,
    String written,
    String reads,
    List<Step> steps,
    String orElse,
    TypeElement service,
    String serviceMethod,
    boolean takesSent,
    String value,
    VariableElement element,
    TypeElement elementSent,
    TypeElement elementHeld,
    boolean elementKeyed,
    boolean once,
    String filler
  ) {}

  /** A value a word holds that the code reads from the field, the first time it needs it. */
  record Given(String accessor, TypeMirror type) {}

  /**
   * A word the reader refuses, with the tree to report it on, or null to report it on the field.
   */
  record Mistake(Tree at, String message) {}

  /**
   * What the reader made of a field: the words, or why it writes no code for it. {@code errors} are
   * the words it refuses, each on its own, in the order written; {@code checkable} is whether what
   * each refused word writes and reads is known, so the checks of the whole updater can run over
   * its words: a word refused only for its {@code orElse} or a step's receiver still writes and
   * reads what it names.
   */
  record Read(
    VariableElement field,
    TypeElement declaring,
    String label,
    TypeElement sent,
    TypeElement held,
    List<Word> words,
    List<ApplyRules.Protect> protects,
    List<IgnoringRules.Named<TypeMirror>> excepts,
    String keyHeld,
    String keySent,
    List<String> kinds,
    List<Given> givens,
    List<Mistake> errors,
    boolean checkable,
    String runtime
  ) {}

  private final ProcessingEnvironment env;
  private final Trees trees;

  ApplyWords(final ProcessingEnvironment env, final Trees trees) {
    this.env = env;
    this.trees = trees;
  }

  // ---------------------------------------------------------------- recognised by name

  /**
   * The calls of {@code init} from the innermost out, when it is a chain rooted at a call named
   * {@code apply} taking one argument followed by {@code to}; otherwise null.
   */
  static List<MethodInvocationTree> calls(final ExpressionTree init) {
    final var calls = new ArrayList<MethodInvocationTree>();
    ExpressionTree at = unwrapped(init);
    while (at instanceof MethodInvocationTree call) {
      calls.addFirst(call);
      at = call.getMethodSelect() instanceof MemberSelectTree select ? select.getExpression() : null;
    }
    if (calls.size() < 2) return null;
    if (!name(calls.getFirst()).equals("apply") || calls.getFirst().getArguments().size() != 1) return null;
    if (!name(calls.get(1)).equals("to") || calls.get(1).getArguments().size() != 1) return null;
    return calls;
  }

  private static ExpressionTree unwrapped(final ExpressionTree init) {
    ExpressionTree at = init;
    while (true) {
      if (at instanceof ParenthesizedTree parenthesized) at = parenthesized.getExpression();
      else if (at instanceof TypeCastTree cast) at = cast.getExpression();
      else return at;
    }
  }

  /**
   * The properties of {@code sent} the {@code ignoring} of the chain initialising {@code element}
   * names: what that updater leaves unread on purpose.
   */
  Set<String> excepted(final VariableElement element, final TypeElement sent) {
    final var names = new HashSet<String>();
    if (!(trees.getTree(element) instanceof VariableTree variable)) return names;
    final var unit = trees.getPath(element).getCompilationUnit();
    final var calls = calls(variable.getInitializer());
    if (calls == null) return names;
    for (final var call : calls) {
      if (!name(call).equals("ignoring")) continue;
      for (final var arg : call.getArguments()) {
        if (!(method(unit, arg) instanceof ExecutableElement method)) continue;
        if (!(types().asElement(qualifierType(unit, arg)) instanceof TypeElement owner)) continue;
        if (owner.equals(sent)) names.add(property(method, owner));
      }
    }
    return names;
  }

  /** The name a call selects. */
  static String name(final MethodInvocationTree call) {
    final var select = call.getMethodSelect();
    if (select instanceof MemberSelectTree member) return member.getIdentifier().toString();
    return select instanceof IdentifierTree named ? named.getName().toString() : "";
  }

  /**
   * Whether {@code field}, declared as a mapper, is initialised by an {@code apply(...).to(...)}
   * chain started at {@code Telescope.apply}, judged by the names written: the start qualified by
   * {@code Telescope}, or a static import of it with no method of that name in the enclosing
   * classes.
   */
  static boolean applyField(final Trees trees, final VariableElement field) {
    if (!ChainReader.mapperTyped(field)) return false;
    final var path = trees.getPath(field);
    if (path == null || !(path.getLeaf() instanceof VariableTree variable)) return false;
    final var calls = calls(variable.getInitializer());
    if (calls == null) return false;
    if (ChainReader.startsAtTelescope(path.getCompilationUnit(), field, calls.getFirst())) return true;
    // Any other way of writing the call, javac's resolution decides.
    return (
      trees.getElement(new TreePath(path, calls.getFirst())) instanceof ExecutableElement start &&
      ((TypeElement) start.getEnclosingElement()).getQualifiedName().contentEquals(TELESCOPE_FQN)
    );
  }

  /**
   * Whether the initializer of {@code field}, any chain of calls, has an {@code each} naming a
   * field initialised by an {@code apply(...).to(...)} chain, read by the names written.
   */
  boolean namesApply(final VariableElement field) {
    return !appliesNamed(field).isEmpty();
  }

  /**
   * The fields initialised by an {@code apply(...).to(...)} chain that an {@code each} of the
   * initializer of {@code field}, any chain of calls, names, read by the names written.
   */
  List<VariableElement> appliesNamed(final VariableElement field) {
    final var found = new ArrayList<VariableElement>();
    if (!(trees.getTree(field) instanceof VariableTree variable)) return found;
    ExpressionTree at = unwrapped(variable.getInitializer());
    while (at instanceof MethodInvocationTree call) {
      if (name(call).equals("each") && call.getArguments().size() == 2) {
        final var named = fieldNamed(field, call.getArguments().get(1));
        if (named != null && applyField(trees, named)) found.add(named);
      }
      at = call.getMethodSelect() instanceof MemberSelectTree select ? select.getExpression() : null;
    }
    return found;
  }

  /** The two classes the chain names, read by their names, or null where one cannot be read. */
  TypeElement[] sides(final VariableElement field) {
    if (!(trees.getTree(field) instanceof VariableTree variable)) return null;
    final var calls = calls(variable.getInitializer());
    if (calls == null) return null;
    final var unit = trees.getPath(field).getCompilationUnit();
    final var rows = new ChainReader(env, trees);
    final var enclosing = (TypeElement) field.getEnclosingElement();
    final var sent = rows.classLiteralByName(unit, calls.getFirst().getArguments().getFirst(), enclosing);
    final var held = rows.classLiteralByName(unit, calls.get(1).getArguments().getFirst(), enclosing);
    return sent == null || held == null ? null : new TypeElement[] { sent, held };
  }

  /**
   * The fields {@code each} and {@code from(step, NAME)} name in the chain of {@code field}, read
   * by their names: a field of the enclosing classes, or one qualified by a class of the same
   * compilation unit's package.
   */
  List<VariableElement> eachFields(final VariableElement field) {
    final var found = new ArrayList<VariableElement>();
    if (
      !(trees.getTree(field) instanceof VariableTree variable) || calls(variable.getInitializer()) == null
    ) return found;
    for (final var call : calls(variable.getInitializer())) {
      if (!(name(call).equals("each") || name(call).equals("from")) || call.getArguments().size() != 2) continue;
      final var named = fieldNamed(field, call.getArguments().get(1));
      if (named != null) found.add(named);
    }
    return found;
  }

  /** Whether {@code field} is declared as an {@code Updater}. */
  static boolean updaterTyped(final VariableElement field) {
    return (
      field.asType() instanceof DeclaredType declared &&
      ((TypeElement) declared.asElement()).getQualifiedName().contentEquals(UPDATER_FQN)
    );
  }

  private VariableElement fieldNamed(final VariableElement from, final ExpressionTree tree) {
    final String simple;
    TypeElement owner = null;
    if (tree instanceof IdentifierTree identifier) simple = identifier.getName().toString();
    else if (tree instanceof MemberSelectTree select) {
      simple = select.getIdentifier().toString();
      final var unit = trees.getPath(from).getCompilationUnit();
      owner = new ChainReader(env, trees).typeByName(
        unit,
        select.getExpression().toString(),
        (TypeElement) from.getEnclosingElement()
      );
      if (owner == null) return null;
    } else return null;
    for (
      Element at = owner != null ? owner : from.getEnclosingElement();
      at instanceof TypeElement type;
      at = type.getEnclosingElement()
    ) {
      for (final var candidate : ElementFilter.fieldsIn(type.getEnclosedElements())) {
        if (candidate.getSimpleName().contentEquals(simple)) return candidate;
      }
      if (owner != null) break;
    }
    return null;
  }

  // ---------------------------------------------------------------- read, attributing

  /**
   * The chain of {@code field} read whole, its method references attributed: what the emitter
   * writes from, or the error or the reason to leave it to the runtime path.
   *
   * @param applyFields the fields of this compilation initialised by an {@code apply} chain
   */
  Read read(final VariableElement field, final Set<String> applyFields) {
    final var declaring = (TypeElement) field.getEnclosingElement();
    final var label = declaring.getSimpleName() + "." + field.getSimpleName();
    final var variable = (VariableTree) trees.getTree(field);
    final var unit = trees.getPath(field).getCompilationUnit();
    final var calls = calls(variable.getInitializer());
    final var sent = classLiteral(unit, calls.getFirst().getArguments().getFirst());
    final var held = classLiteral(unit, calls.get(1).getArguments().getFirst());
    final var words = new ArrayList<Word>();
    final var protects = new ArrayList<ApplyRules.Protect>();
    final var excepts = new ArrayList<IgnoringRules.Named<TypeMirror>>();
    final var kinds = new ArrayList<String>();
    final var givens = new ArrayList<Given>();
    final var errors = new ArrayList<Mistake>();
    // Whether what every refused word writes and reads is known.
    var checkable = true;
    String runtime = null;
    String keyHeld = null;
    String keySent = null;
    if (sent == null || held == null) return refused(
      field,
      declaring,
      label,
      RefusalLayout.of(label + " cannot read its classes: apply(...) and to(...) take class literals")
        .write("apply(" + RefusalLayout.UNKNOWN + ".class).to(" + RefusalLayout.UNKNOWN + ".class)", "")
        .text()
    );
    final var heldName = held.getSimpleName().toString();
    final var rest = calls.subList(2, calls.size());
    for (var i = 0; i < rest.size(); i++) {
      final var call = rest.get(i);
      final var word = name(call);
      if (!WORDS.contains(word)) {
        return leave(field, declaring, label, sent, held, word + "(...) is not a word of apply(...).to(...)");
      }
      switch (word) {
        case "protect" -> {
          for (final var arg : call.getArguments()) {
            if (arg instanceof LambdaExpressionTree) {
              errors.add(
                new Mistake(arg, ChainWording.lambdaGiven(label, "protect", heldName, "protect(" + heldName + "::...)"))
              );
              checkable = false;
              continue;
            }
            final var method = method(unit, arg);
            protects.add(
              new ApplyRules.Protect(
                method == null ? null : property(method, held),
                heldName + "::" + (arg instanceof MemberReferenceTree ref ? ref.getName() : arg)
              )
            );
          }
          kinds.add("Protect" + call.getArguments().size());
        }
        case "ignoring" -> {
          final var sentName = sent.getSimpleName().toString();
          for (final var arg : call.getArguments()) {
            if (!(arg instanceof MemberReferenceTree ref)) {
              errors.add(
                new Mistake(
                  arg,
                  ChainWording.lambdaGiven(label, "ignoring", sentName, "ignoring(" + sentName + "::...)")
                )
              );
              checkable = false;
              continue;
            }
            final var method = method(unit, arg);
            if (!(types().asElement(qualifierType(unit, arg)) instanceof TypeElement owner) || method == null) {
              return leave(
                field,
                declaring,
                label,
                sent,
                held,
                "ignoring(...) names a method javac cannot resolve yet"
              );
            }
            excepts.add(
              new IgnoringRules.Named<>(
                owner.asType(),
                property(method, owner),
                owner.getSimpleName() + "::" + ref.getName()
              )
            );
          }
          kinds.add("Except" + call.getArguments().size());
        }
        case "matching" -> {
          if (keyHeld != null) {
            errors.add(new Mistake(call, ApplyWording.matchingTwice(label)));
            checkable = false;
          }
          final var method = method(unit, call.getArguments().getFirst());
          keyHeld = method == null ? null : property(method, held);
          if (i + 1 < rest.size() && name(rest.get(i + 1)).equals("from")) {
            final var sentMethod = method(unit, rest.get(++i).getArguments().getFirst());
            keySent = sentMethod == null ? null : property(sentMethod, sent);
            kinds.add("Matching>");
          } else kinds.add("Matching");
        }
        case "each" -> {
          final var target = method(unit, call.getArguments().getFirst());
          final var named = fieldNamed(field, call.getArguments().get(1));
          if (target == null) return refused(
            field,
            declaring,
            label,
            RefusalLayout.of(label + " cannot read the collection each names: it takes a method reference")
              .write(
                ".each(" + RefusalLayout.UNKNOWN + ", " + RefusalLayout.UNKNOWN + ")",
                "a method reference, then an updater"
              )
              .text()
          );
          if (field.equals(named)) return refused(
            field,
            declaring,
            label,
            ApplyWording.usesItself(
              label,
              "each(" + heldName + "::" + target.getSimpleName() + ", " + RefusalLayout.UNKNOWN + ")",
              property(target, held),
              sent.getSimpleName().toString(),
              kind(propertyType(held, property(target, held)))
            )
          );
          if (declaredAfter(field, named)) return refused(
            field,
            declaring,
            label,
            ApplyWording.updaterDeclaredBelow(
              label,
              declaring.getSimpleName() + "." + named.getSimpleName(),
              declaring.getSimpleName().toString()
            )
          );
          if (named == null || !applyFields.contains(key(named))) {
            return leave(
              field,
              declaring,
              label,
              sent,
              held,
              notDeclared(call.getArguments().get(1), named, "each(...)")
            );
          }
          final var pair = (DeclaredType) named.asType();
          final var elementSent = (TypeElement) ((DeclaredType) pair.getTypeArguments().get(0)).asElement();
          final var elementHeld = (TypeElement) ((DeclaredType) pair.getTypeArguments().get(1)).asElement();
          words.add(
            new Word(
              ApplyRules.Kind.EACH,
              property(target, held),
              heldName + "::" + target.getSimpleName(),
              null,
              List.of(),
              null,
              null,
              null,
              false,
              null,
              named,
              elementSent,
              elementHeld,
              keyed(named),
              false,
              null
            )
          );
          kinds.add("Each");
        }
        case "set", "setOnce" -> {
          // A setOnce's word writes only an object a change makes.
          final var once = word.equals("setOnce");
          final var targetArg = call.getArguments().getFirst();
          if (targetArg instanceof LambdaExpressionTree) {
            errors.add(
              new Mistake(targetArg, ChainWording.lambdaGiven(label, "set", heldName, "set(" + heldName + "::...)"))
            );
            checkable = false;
            i++;
            continue;
          }
          final var target = method(unit, targetArg);
          if (target == null || i + 1 >= rest.size()) return refused(
            field,
            declaring,
            label,
            RefusalLayout.of(label + " cannot read the property set names: it takes a method reference")
              .write(".set(" + RefusalLayout.UNKNOWN + ")", "a method reference")
              .text()
          );
          final var property = property(target, held);
          final var written = heldName + "::" + target.getSimpleName();
          final var filler = rest.get(++i);
          final MethodInvocationTree orElse =
            i + 1 < rest.size() && name(rest.get(i + 1)).equals("orElse") ? rest.get(++i) : null;
          final var type = propertyType(held, property);
          switch (name(filler)) {
            case "from" -> {
              final var args = filler.getArguments();
              final var updater = args.size() == 2 ? fieldNamed(field, args.get(1)) : null;
              if (updater != null && updaterTyped(updater)) {
                // from(step, UPDATER): the nested object held is changed, or made, by the updater.
                if (field.equals(updater)) return refused(
                  field,
                  declaring,
                  label,
                  ApplyWording.usesItself(
                    label,
                    "set(" + written + ").from(" + args.getFirst() + ", " + RefusalLayout.UNKNOWN + ")",
                    args.getFirst() instanceof MemberReferenceTree ref
                      ? property(ref.getName().toString(), sent)
                      : "...",
                    sent.getSimpleName().toString(),
                    "object"
                  )
                );
                if (declaredAfter(field, updater)) return refused(
                  field,
                  declaring,
                  label,
                  ApplyWording.updaterDeclaredBelow(
                    label,
                    declaring.getSimpleName() + "." + updater.getSimpleName(),
                    declaring.getSimpleName().toString()
                  )
                );
                if (!applyFields.contains(key(updater))) return leave(
                  field,
                  declaring,
                  label,
                  sent,
                  held,
                  notDeclared(args.get(1), updater, "from(...)")
                );
                if (args.getFirst() instanceof LambdaExpressionTree) {
                  errors.add(
                    new Mistake(
                      args.getFirst(),
                      ChainWording.lambdaGiven(
                        label,
                        "from",
                        written,
                        "set(" + written + ").from(" + sent.getSimpleName() + "::…, …)"
                      )
                    )
                  );
                  checkable = false;
                  continue;
                }
                final var step = step(unit, args.getFirst(), label, written, errors);
                if (step == null) return leave(
                  field,
                  declaring,
                  label,
                  sent,
                  held,
                  "a step of from(...) for " + written + " is a method the generated code cannot call"
                );
                String reads = null;
                if (step.kind() == Step.Kind.INSTANCE && isProperty(sent, property(step.method(), sent))) {
                  reads = property(step.method(), sent);
                }
                final var fallback =
                  orElse == null ? null : fallback(unit, orElse, label, written, property, type, givens, errors);
                if (orElse != null && fallback == null && errors.isEmpty()) {
                  return leave(
                    field,
                    declaring,
                    label,
                    sent,
                    held,
                    "the orElse of " + written + " is a value the generated code cannot read"
                  );
                }
                final var pair = (DeclaredType) updater.asType();
                if (
                  !(pair.getTypeArguments().get(0) instanceof DeclaredType elementSent) ||
                  !(pair.getTypeArguments().get(1) instanceof DeclaredType elementHeld)
                ) return leave(
                  field,
                  declaring,
                  label,
                  sent,
                  held,
                  "from names " + args.get(1) + ", whose type names no class it changes"
                );
                // An updater named after a step giving several changes each element, as an each
                // of the sent property's name does.
                final var sentType = reads == null ? null : propertyType(sent, reads);
                final var elements = new ApplyRules<>(
                  new MirrorProps(types(), env.getElementUtils()),
                  null
                ).updatesElements(sentType, type, elementSent);
                words.add(
                  new Word(
                    elements ? ApplyRules.Kind.EACH : ApplyRules.Kind.UPDATER,
                    property,
                    written,
                    reads,
                    List.of(step),
                    fallback,
                    null,
                    null,
                    false,
                    null,
                    updater,
                    (TypeElement) elementSent.asElement(),
                    (TypeElement) elementHeld.asElement(),
                    keyed(updater),
                    once,
                    written(filler)
                  )
                );
                kinds.add((once ? "Once" : "") + "Updating" + (orElse == null ? "" : "?"));
                continue;
              }
              if (
                args.size() == 2 &&
                !(args.get(1) instanceof MemberReferenceTree || args.get(1) instanceof LambdaExpressionTree)
              ) {
                return leave(
                  field,
                  declaring,
                  label,
                  sent,
                  held,
                  "from(step, MAPPER) converts through a mapper the generated code does not call"
                );
              }
              final var steps = new ArrayList<Step>();
              String reads = null;
              for (var s = 0; s < args.size(); s++) {
                final var arg = args.get(s);
                if (arg instanceof LambdaExpressionTree) {
                  errors.add(
                    new Mistake(
                      arg,
                      ChainWording.lambdaGiven(
                        label,
                        "from",
                        written,
                        "set(" + written + ").from(" + sent.getSimpleName() + "::…, …)"
                      )
                    )
                  );
                  checkable = false;
                  break;
                }
                final var step = step(unit, arg, label, written, errors);
                if (step == null) return leave(
                  field,
                  declaring,
                  label,
                  sent,
                  held,
                  "a step of from(...) for " + written + " is a method the generated code cannot call"
                );
                if (s == 0 && step.kind() == Step.Kind.INSTANCE) {
                  final var read = property(step.method(), sent);
                  if (isProperty(sent, read)) reads = read;
                }
                steps.add(step);
              }
              final var fallback =
                orElse == null ? null : fallback(unit, orElse, label, written, property, type, givens, errors);
              if (orElse != null && fallback == null && errors.isEmpty()) {
                return leave(
                  field,
                  declaring,
                  label,
                  sent,
                  held,
                  "the orElse of " + written + " is a value the generated code cannot read"
                );
              }
              words.add(
                new Word(
                  ApplyRules.Kind.FROM,
                  property,
                  written,
                  reads,
                  List.copyOf(steps),
                  fallback,
                  null,
                  null,
                  false,
                  null,
                  null,
                  null,
                  null,
                  false,
                  once,
                  written(filler)
                )
              );
              kinds.add((once ? "Once" : "") + "From" + (orElse == null ? "" : "?"));
            }
            case "fromService" -> {
              final var arg = filler.getArguments().getFirst();
              if (arg instanceof LambdaExpressionTree) {
                errors.add(
                  new Mistake(
                    arg,
                    ChainWording.lambdaGiven(label, "fromService", written, "set(" + written + ").fromService(…)")
                  )
                );
                checkable = false;
                continue;
              }
              final var method = method(unit, arg);
              // A static method taking what a change sends is a step of from(...), not a service's.
              if (
                method != null &&
                method.getModifiers().contains(Modifier.STATIC) &&
                method.getParameters().size() == 1 &&
                types().isAssignable(
                  types().erasure(sent.asType()),
                  types().erasure(method.getParameters().getFirst().asType())
                )
              ) {
                errors.add(
                  new Mistake(
                    arg,
                    ApplyWording.serviceStatic(
                      label,
                      property,
                      arg.toString(),
                      sent.getSimpleName().toString(),
                      (once ? ".setOnce(" : ".set(") + written + ")"
                    )
                  )
                );
                checkable = false;
                continue;
              }
              if (method == null || method.getModifiers().contains(Modifier.STATIC)) {
                return leave(
                  field,
                  declaring,
                  label,
                  sent,
                  held,
                  "fromService(...) for " + written + " names no method of a service"
                );
              }
              final var service = (TypeElement) ((DeclaredType) types().erasure(qualifierType(unit, arg))).asElement();
              final var fallback =
                orElse == null ? null : fallback(unit, orElse, label, written, property, type, givens, errors);
              if (orElse != null && fallback == null && errors.isEmpty()) {
                return leave(
                  field,
                  declaring,
                  label,
                  sent,
                  held,
                  "the orElse of " + written + " is a value the generated code cannot read"
                );
              }
              words.add(
                new Word(
                  ApplyRules.Kind.USING,
                  property,
                  written,
                  null,
                  List.of(),
                  fallback,
                  service,
                  method.getSimpleName().toString(),
                  !method.getParameters().isEmpty(),
                  null,
                  null,
                  null,
                  null,
                  false,
                  once,
                  written(filler)
                )
              );
              kinds.add((once ? "Once" : "") + "Using" + (orElse == null ? "" : "?"));
            }
            case "to" -> {
              final var arg = filler.getArguments().getFirst();
              final var empty = arg instanceof LiteralTree literal && literal.getKind() == Tree.Kind.NULL_LITERAL;
              // setOnce(x).to(null) leaves a new object's property empty on purpose; on every
              // change it would clear what is held.
              if (empty && !once) {
                errors.add(new Mistake(filler, ApplyWording.toNull(label, written, heldName, property)));
                // Taken out, the property is changed by name; kept as setOnce, it is not.
                checkable = false;
                continue;
              }
              final var value = empty
                ? "null"
                : value(unit, arg, property, type, givens, target.getSimpleName().toString());
              if (value == null) return leave(
                field,
                declaring,
                label,
                sent,
                held,
                "the value to(...) gives " + written + " is one the generated code cannot read"
              );
              words.add(
                new Word(
                  ApplyRules.Kind.TO,
                  property,
                  written,
                  null,
                  List.of(),
                  null,
                  null,
                  null,
                  false,
                  value,
                  null,
                  null,
                  null,
                  false,
                  once,
                  written(filler)
                )
              );
              kinds.add((once ? "Once" : "") + "To");
            }
            default -> {
              return refused(
                field,
                declaring,
                label,
                RefusalLayout.of(label + " cannot read set(...): from(...), fromService(...) or to(...) comes next")
                  .write(
                    ".set(" + RefusalLayout.UNKNOWN + ").from(" + RefusalLayout.UNKNOWN + ")",
                    "or .fromService(…), or .to(…)"
                  )
                  .text()
              );
            }
          }
        }
        default -> {
          return refused(
            field,
            declaring,
            label,
            label + " cannot read " + word + "(...) here: it comes right after " + placeOf(word)
          );
        }
      }
    }
    if (field.getModifiers().contains(Modifier.PRIVATE) && !givens.isEmpty()) {
      runtime = "a value it gives is read from the field, and the generated code cannot read a private field";
    }
    return new Read(
      field,
      declaring,
      label,
      sent,
      held,
      List.copyOf(words),
      List.copyOf(protects),
      List.copyOf(excepts),
      keyHeld,
      keySent,
      List.copyOf(kinds),
      List.copyOf(givens),
      List.copyOf(errors),
      checkable,
      runtime
    );
  }

  /**
   * Why the updater {@code named}, written as {@code written} in {@code word}, has no code this
   * compilation writes: compiled before this build, or initialised otherwise than by {@code
   * apply(...).to(...)}.
   */
  private String notDeclared(final ExpressionTree written, final VariableElement named, final String word) {
    final var compiledBefore = named != null && trees.getTree(named) == null;
    return (
      written +
      ", which " +
      word +
      " names, " +
      (compiledBefore ? "was compiled before this build" : "is not initialised by apply(...).to(...) in this build")
    );
  }

  /** Where a word that follows another comes in a chain, as a refusal says it. */
  private static String placeOf(final String word) {
    return switch (word) {
      case "from" -> "set(...), setOnce(...) or matching(...)";
      case "orElse" -> "from(...) or fromService(...)";
      default -> "set(...) or setOnce(...)";
    };
  }

  /**
   * {@code call}, a word filling a {@code set}, as written: {@code fromService(Catalog::price)}.
   */
  private static String written(final MethodInvocationTree call) {
    final var args = new ArrayList<String>();
    for (final var arg : call.getArguments()) args.add(arg.toString());
    return name(call) + "(" + String.join(", ", args) + ")";
  }

  /** The kind of container {@code type} is, as a sentence names it: a list, a set or a map. */
  private String kind(final TypeMirror type) {
    if (type == null) return "collection";
    final var erased = types().erasure(type);
    for (final var kind : List.of("Map", "Set", "List")) {
      final var known = env.getElementUtils().getTypeElement("java.util." + kind);
      if (known != null && types().isAssignable(erased, types().erasure(known.asType()))) return kind.toLowerCase(
        Locale.ROOT
      );
    }
    return "collection";
  }

  /** The key of {@code field}: the binary name of its class, {@code #} and its name. */
  private String key(final VariableElement field) {
    return env.getElementUtils().getBinaryName((TypeElement) field.getEnclosingElement()) + "#" + field.getSimpleName();
  }

  /** Whether the chain of {@code field} has a {@code matching}, judged by the names written. */
  boolean keyed(final VariableElement field) {
    if (
      !(trees.getTree(field) instanceof VariableTree variable) || calls(variable.getInitializer()) == null
    ) return false;
    for (final var call : calls(variable.getInitializer())) if (name(call).equals("matching")) return true;
    return false;
  }

  private Read refused(final VariableElement field, final TypeElement declaring, final String label, final String why) {
    return new Read(
      field,
      declaring,
      label,
      null,
      null,
      List.of(),
      List.of(),
      List.of(),
      null,
      null,
      List.of(),
      List.of(),
      List.of(new Mistake(null, why)),
      false,
      null
    );
  }

  private Read leave(
    final VariableElement field,
    final TypeElement declaring,
    final String label,
    final TypeElement sent,
    final TypeElement held,
    final String why
  ) {
    return new Read(
      field,
      declaring,
      label,
      sent,
      held,
      List.of(),
      List.of(),
      List.of(),
      null,
      null,
      List.of(),
      List.of(),
      List.of(),
      false,
      why
    );
  }

  /** How {@code arg}, a step of a {@code from}, is called; null where the code cannot call it. */
  private Step step(
    final CompilationUnitTree unit,
    final ExpressionTree arg,
    final String label,
    final String written,
    final List<Mistake> errors
  ) {
    if (!(arg instanceof MemberReferenceTree reference)) return null;
    final var method = method(unit, arg);
    if (method == null) return null;
    final var owner = (TypeElement) method.getEnclosingElement();
    if (method.getModifiers().contains(Modifier.STATIC)) {
      return reachable(owner) && !method.getModifiers().contains(Modifier.PRIVATE)
        ? new Step(
            Step.Kind.STATIC,
            owner.getQualifiedName().toString(),
            method.getSimpleName().toString(),
            method.getReturnType()
          )
        : null;
    }
    final var qualifier = elementAt(unit, reference.getQualifierExpression());
    if (qualifier instanceof TypeElement) {
      return new Step(
        Step.Kind.INSTANCE,
        owner.getQualifiedName().toString(),
        method.getSimpleName().toString(),
        method.getReturnType()
      );
    }
    if (
      qualifier instanceof VariableElement constant &&
      constant.getKind() == ElementKind.FIELD &&
      constant.getModifiers().contains(Modifier.STATIC) &&
      constant.getModifiers().contains(Modifier.FINAL) &&
      !constant.getModifiers().contains(Modifier.PRIVATE)
    ) {
      final var format = env.getElementUtils().getTypeElement("java.text.Format");
      if (format != null && types().isAssignable(constant.asType(), format.asType())) {
        errors.add(
          new Mistake(
            arg,
            ChainWording.formatReceiver(
              label,
              method.getSimpleName().toString(),
              written,
              types().asElement(constant.asType()).getSimpleName().toString()
            )
          )
        );
      }
      final var holder = (TypeElement) constant.getEnclosingElement();
      return new Step(
        Step.Kind.BOUND,
        holder.getQualifiedName() + "." + constant.getSimpleName(),
        method.getSimpleName().toString(),
        method.getReturnType()
      );
    }
    return null;
  }

  /**
   * The expression an {@code orElse} gives: a value as {@link #value} writes it, or the call of a
   * supplier; null where the code cannot write it.
   */
  private String fallback(
    final CompilationUnitTree unit,
    final MethodInvocationTree orElse,
    final String label,
    final String written,
    final String property,
    final TypeMirror type,
    final List<Given> givens,
    final List<Mistake> errors
  ) {
    final var arg = orElse.getArguments().getFirst();
    if (arg instanceof LiteralTree literal && literal.getKind() == Tree.Kind.NULL_LITERAL) {
      errors.add(new Mistake(arg, ChainWording.orElseNull(label, written)));
      return null;
    }
    if (arg instanceof LambdaExpressionTree) {
      errors.add(
        new Mistake(arg, ChainWording.lambdaGiven(label, "orElse", written, "orElse(…), a method taking nothing"))
      );
      return null;
    }
    if (arg instanceof MemberReferenceTree reference) {
      final var method = method(unit, arg);
      if (method == null) return null;
      final var owner = (TypeElement) method.getEnclosingElement();
      if (reference.getMode() == MemberReferenceTree.ReferenceMode.NEW) return "new " + owner.getQualifiedName() + "()";
      if (method.getModifiers().contains(Modifier.STATIC)) return (
        owner.getQualifiedName() + "." + method.getSimpleName() + "()"
      );
      final var qualifier = elementAt(unit, reference.getQualifierExpression());
      if (
        qualifier instanceof VariableElement constant &&
        constant.getModifiers().contains(Modifier.STATIC) &&
        constant.getModifiers().contains(Modifier.FINAL) &&
        !constant.getModifiers().contains(Modifier.PRIVATE)
      ) {
        return (
          ((TypeElement) constant.getEnclosingElement()).getQualifiedName() +
          "." +
          constant.getSimpleName() +
          "." +
          method.getSimpleName() +
          "()"
        );
      }
      return null;
    }
    final var target = methodNameOf(written);
    return value(unit, arg, property, type, givens, target);
  }

  /**
   * The expression a value given to {@code to} or {@code orElse} is written as: a literal or a
   * negated literal as written, a {@code static final} field or an enum constant by its name, and
   * any other expression read once from the field through {@code ApplyChain.given}, into a holder
   * the JVM initialises on first use.
   */
  private String value(
    final CompilationUnitTree unit,
    final ExpressionTree arg,
    final String property,
    final TypeMirror type,
    final List<Given> givens,
    final String accessor
  ) {
    if (arg instanceof LiteralTree) return arg.toString();
    if (arg instanceof UnaryTree unary && unary.getExpression() instanceof LiteralTree) return arg.toString();
    if (arg instanceof IdentifierTree || arg instanceof MemberSelectTree) {
      final var element = elementAt(unit, arg);
      if (
        element instanceof VariableElement constant &&
        (constant.getKind() == ElementKind.ENUM_CONSTANT ||
          (constant.getModifiers().contains(Modifier.STATIC) && constant.getModifiers().contains(Modifier.FINAL))) &&
        !constant.getModifiers().contains(Modifier.PRIVATE) &&
        constant.getEnclosingElement() instanceof TypeElement holder &&
        reachable(holder)
      ) {
        return holder.getQualifiedName() + "." + constant.getSimpleName();
      }
    }
    if (type == null) return null;
    givens.add(new Given(accessor, type));
    return "Given." + constantName(property);
  }

  /** The name the holder of given values gives the value of {@code property}. */
  static String constantName(final String property) {
    return property.replaceAll("(?<=[a-z0-9])(?=[A-Z])", "_").toUpperCase(Locale.ROOT);
  }

  private static String methodNameOf(final String written) {
    return written.substring(written.indexOf("::") + 2);
  }

  private TypeElement classLiteral(final CompilationUnitTree unit, final ExpressionTree arg) {
    if (!(arg instanceof MemberSelectTree select) || !select.getIdentifier().contentEquals("class")) return null;
    return elementAt(unit, select.getExpression()) instanceof TypeElement type ? type : null;
  }

  private ExecutableElement method(final CompilationUnitTree unit, final ExpressionTree arg) {
    if (!(arg instanceof MemberReferenceTree)) return null;
    return elementAt(unit, arg) instanceof ExecutableElement method ? method : null;
  }

  private TypeMirror qualifierType(final CompilationUnitTree unit, final ExpressionTree arg) {
    final var reference = (MemberReferenceTree) arg;
    return trees.getTypeMirror(TreePath.getPath(unit, reference.getQualifierExpression()));
  }

  private Element elementAt(final CompilationUnitTree unit, final Tree tree) {
    final var path = TreePath.getPath(unit, tree);
    return path == null ? null : trees.getElement(path);
  }

  private boolean reachable(final TypeElement type) {
    for (Element at = type; at instanceof TypeElement each; at = each.getEnclosingElement()) {
      if (each.getModifiers().contains(Modifier.PRIVATE)) return false;
    }
    return true;
  }

  /** The property {@code method} names on {@code owner}. */
  private static String property(final ExecutableElement method, final TypeElement owner) {
    return property(method.getSimpleName().toString(), owner);
  }

  private static String property(final String method, final TypeElement owner) {
    return owner.getKind() == ElementKind.RECORD ? method : PropertyNames.property(method);
  }

  private boolean isProperty(final TypeElement owner, final String name) {
    for (final var property : new MirrorProps(types(), env.getElementUtils()).properties(owner.asType())) {
      if (property.name().equals(name)) return true;
    }
    return false;
  }

  private TypeMirror propertyType(final TypeElement owner, final String name) {
    for (final var property : new MirrorProps(types(), env.getElementUtils()).properties(owner.asType())) {
      if (property.name().equals(name)) {
        final var type = property.member();
        return type.getKind().isPrimitive() ? types().boxedClass((PrimitiveType) type).asType() : type;
      }
    }
    return null;
  }

  private Types types() {
    return env.getTypeUtils();
  }

  /** Whether {@code type} is primitive. */
  static boolean primitive(final TypeMirror type) {
    return type.getKind().isPrimitive() && type.getKind() != TypeKind.VOID;
  }

  /**
   * Whether {@code named} is a field of the class declaring {@code field}, declared after it, which
   * holds null while {@code field} is initialised.
   */
  private static boolean declaredAfter(final VariableElement field, final VariableElement named) {
    if (named == null || !named.getEnclosingElement().equals(field.getEnclosingElement())) return false;
    final var members = field.getEnclosingElement().getEnclosedElements();
    return members.indexOf(named) > members.indexOf(field);
  }
}
