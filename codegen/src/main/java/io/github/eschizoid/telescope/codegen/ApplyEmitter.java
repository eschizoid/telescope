package io.github.eschizoid.telescope.codegen;

import com.sun.source.util.Trees;
import io.github.eschizoid.telescope.internal.pairing.ApplyRules;
import io.github.eschizoid.telescope.internal.pairing.ApplyWording;
import io.github.eschizoid.telescope.internal.pairing.CheckWording;
import io.github.eschizoid.telescope.internal.pairing.EntityFacts;
import io.github.eschizoid.telescope.internal.pairing.GeneratedNames;
import io.github.eschizoid.telescope.internal.pairing.PropertyNames;
import io.github.eschizoid.telescope.internal.pairing.ReferenceShapes;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import javax.annotation.processing.FilerException;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.ExecutableType;
import javax.lang.model.type.PrimitiveType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.tools.Diagnostic;

/**
 * Writes the code of each field declared as a mapper and initialised by an {@code
 * apply(Sent.class).to(Held.class)} chain: a class {@code <Declaring>_<FIELD>} in the package of
 * the class declaring the field, whose static methods call the setters directly, and a provider
 * registering it, so a container finds the field. Each chain is checked by the shared {@link
 * ApplyRules}, as the runtime path checks it, and refused at compile time in the same words.
 *
 * <p>A chain over classes Lombok fills in waits for the final round, as do the chains naming it in
 * an {@code each}. A chain the processor's {@link Readiness} holds back, as one reaching a class
 * whose supertype a later round writes, waits for the round it names, or is never written; every
 * other chain is written in the round it is found.
 */
final class ApplyEmitter {

  private final ProcessingEnvironment env;
  private final Predicate<TypeElement> lombok;
  private final Readiness readiness;
  private final Set<String> providers;
  // By the field's key, as key(...) writes it: javac enters every class again each round, so an
  // element read in one round is not the element of the same field in the next.
  private final Map<String, Analysis> analysed = new HashMap<>();
  private final Set<String> pending = new LinkedHashSet<>();
  private final Map<String, String[]> written = new HashMap<>();
  private Trees trees;

  /** What a field's chain came to: what the emitter writes, its class and what it takes. */
  private record Analysis(
    ApplyWords.Read read,
    ApplyRules.Plan<TypeMirror> plan,
    String pkg,
    String simple,
    List<Service> services,
    List<Need> needs
  ) {
    String qualified() {
      return (pkg.isEmpty() ? "" : pkg + ".") + simple;
    }
  }

  /** A service the code takes: its class and the name it is passed by. */
  private record Service(TypeElement type, String variable) {}

  /** A need the generated {@code needs()} lists, as {@code ServiceNeeds.Need} holds it. */
  private record Need(TypeElement service, String row, String in, String explain, TypeElement referenced) {}

  /**
   * @param lombok whether a class carries an annotation Lombok fills it in for
   * @param readiness whether a field's chain is read in a round, by the classes it reaches
   * @param providers where the qualified names of the providers written are added, for the
   *     processor's {@code ServiceLoader} registration
   * @param metadata where each chain read is recorded, for the native-image metadata
   */
  ApplyEmitter(
    final ProcessingEnvironment env,
    final Predicate<TypeElement> lombok,
    final Readiness readiness,
    final Set<String> providers,
    final Recorder recorder,
    final ImageMetadata metadata
  ) {
    this.env = env;
    this.lombok = lombok;
    this.readiness = readiness;
    this.providers = providers;
    this.recorder = recorder;
    this.metadata = metadata;
  }

  /**
   * Records that the provider of a field's code was written, by the field's class, its name, the
   * binary names of its two classes and of the provider, which a native image reads in place of the
   * fields it does not read.
   */
  @FunctionalInterface
  interface Recorder {
    void record(TypeElement carrier, String field, String source, String target, String provider);
  }

  private final Recorder recorder;
  private final ImageMetadata metadata;

  /**
   * Whether the chain of a field is read in a round, the final one where {@code last}, by what the
   * classes it reaches let the processor read; refusing one never read is its own.
   */
  @FunctionalInterface
  interface Readiness {
    ChainReader.Ready of(VariableElement field, boolean last);
  }

  /** Takes {@code field}, initialised by an {@code apply} chain, to be written once it is ready. */
  void collect(final Trees trees, final VariableElement field) {
    this.trees = trees;
    if (!analysed.containsKey(keyOf(field))) pending.add(keyOf(field));
    namedBy(new ApplyWords(env, trees).eachFields(field));
  }

  /**
   * Records that a chain of this compilation names {@code fields}, so a {@code setOnce} in one with
   * no {@code matching} runs where that chain makes an object, and draws no note.
   */
  void namedBy(final List<VariableElement> fields) {
    for (final var field : fields) named.add(keyOf(field));
  }

  /**
   * The notes on a {@code setOnce} in an updater with no {@code matching}, by the field's key, each
   * written at the end unless a chain of this compilation names the field.
   */
  private final Map<String, List<String>> notes = new LinkedHashMap<>();

  private final Set<String> named = new HashSet<>();

  /** Whether {@code field} is one this emitter takes. */
  boolean takes(final VariableElement field) {
    return pending.contains(keyOf(field)) || analysed.containsKey(keyOf(field));
  }

  /**
   * Writes every chain taken that is ready, and in the final round the notes no chain of the
   * compilation answered.
   */
  void round(final boolean last) {
    if (!pending.isEmpty()) analyseReady(last);
    if (!last) return;
    // A note, never a warning: a -Werror build stays green.
    for (final var entry : notes.entrySet()) {
      if (named.contains(entry.getKey())) continue;
      final var field = fieldOf(entry.getKey());
      for (final var note : entry.getValue()) env.getMessager().printMessage(Diagnostic.Kind.NOTE, note, field);
    }
    notes.clear();
  }

  /**
   * Writes every chain taken that is ready: in the final round all of them the processor reads,
   * before it those it reads now over no class Lombok fills in, nor naming a chain that waits.
   */
  private void analyseReady(final boolean last) {
    final var words = new ApplyWords(env, trees);
    final var current = new ArrayList<VariableElement>();
    for (final var key : List.copyOf(pending)) {
      final var field = fieldOf(key);
      if (field == null || trees.getTree(field) == null) pending.remove(key);
      else current.add(field);
    }
    final var waiting = new HashSet<String>();
    for (final var field : List.copyOf(current)) {
      switch (readiness.of(field, last)) {
        case LATER -> waiting.add(keyOf(field));
        case NEVER -> {
          pending.remove(keyOf(field));
          current.remove(field);
        }
        case NOW -> {
        }
      }
    }
    if (!last) {
      for (final var field : current) if (lombokReached(words, field)) waiting.add(keyOf(field));
      var grew = true;
      while (grew) {
        grew = false;
        for (final var field : current) {
          if (waiting.contains(keyOf(field))) continue;
          for (final var named : words.eachFields(field)) {
            if (waiting.contains(keyOf(named))) {
              waiting.add(keyOf(field));
              grew = true;
              break;
            }
          }
        }
      }
    }
    final var ready = new ArrayList<VariableElement>();
    for (final var field : current) if (!waiting.contains(keyOf(field))) ready.add(field);
    for (final var field : ready) pending.remove(keyOf(field));
    final var all = new HashSet<String>(pending);
    for (final var field : ready) all.add(keyOf(field));
    all.addAll(analysed.keySet());
    for (final var field : ordered(words, ready)) analyse(words, field, all);
  }

  /** {@code fields}, each after the fields its {@code each} words name. */
  private List<VariableElement> ordered(final ApplyWords words, final List<VariableElement> fields) {
    final var out = new ArrayList<VariableElement>();
    final var seen = new HashSet<VariableElement>();
    for (final var field : fields) visit(words, field, fields, seen, out);
    return out;
  }

  private void visit(
    final ApplyWords words,
    final VariableElement field,
    final List<VariableElement> fields,
    final Set<VariableElement> seen,
    final List<VariableElement> out
  ) {
    if (!seen.add(field)) return;
    for (final var named : words.eachFields(field)) if (fields.contains(named)) visit(words, named, fields, seen, out);
    out.add(field);
  }

  /**
   * Whether the chain of {@code field} reaches a class Lombok fills in, read by the fields
   * declared.
   */
  private boolean lombokReached(final ApplyWords words, final VariableElement field) {
    final var sides = words.sides(field);
    if (sides == null) return false;
    final var queue = new ArrayList<TypeElement>(List.of(sides));
    final var seen = new HashSet<TypeElement>();
    while (!queue.isEmpty()) {
      final var type = queue.removeLast();
      if (!seen.add(type)) continue;
      if (lombok.test(type)) return true;
      for (final var declared : ElementFilter.fieldsIn(type.getEnclosedElements())) {
        if (declared.getModifiers().contains(Modifier.STATIC)) continue;
        collectTypes(declared.asType(), queue);
      }
    }
    return false;
  }

  private void collectTypes(final TypeMirror type, final List<TypeElement> into) {
    if (!(type instanceof DeclaredType declared)) return;
    final var element = (TypeElement) declared.asElement();
    final var name = element.getQualifiedName().toString();
    if (!name.startsWith("java.") && !name.startsWith("javax.")) into.add(element);
    for (final var argument : declared.getTypeArguments()) collectTypes(argument, into);
  }

  // ---------------------------------------------------------------- analysis

  /** The key of {@code field}: the binary name of its class, {@code #} and its name. */
  private String keyOf(final VariableElement field) {
    return env.getElementUtils().getBinaryName((TypeElement) field.getEnclosingElement()) + "#" + field.getSimpleName();
  }

  /** The field {@code key} names, as this round's elements hold it, or null. */
  private VariableElement fieldOf(final String key) {
    final var at = key.indexOf('#');
    final var type = env.getElementUtils().getTypeElement(key.substring(0, at).replace('$', '.'));
    if (type == null) return null;
    for (final var field : ElementFilter.fieldsIn(type.getEnclosedElements())) {
      if (field.getSimpleName().contentEquals(key.substring(at + 1))) return field;
    }
    return null;
  }

  private void analyse(final ApplyWords words, final VariableElement field, final Set<String> applyFields) {
    final var read = words.read(field, applyFields);
    // Each refused word is reported on its own; the checks of the whole updater then run over the
    // other words where what the refused ones write and read is known.
    final var mistaken = !read.errors().isEmpty();
    for (final var mistake : read.errors()) {
      if (mistake.at() == null) error(field, mistake.message());
      else trees.printMessage(
        Diagnostic.Kind.ERROR,
        mistake.message(),
        mistake.at(),
        trees.getPath(field).getCompilationUnit()
      );
    }
    if (mistaken && !read.checkable()) return;
    if (!mistaken) {
      final var readFrom = new HashMap<String, String>();
      for (final var word : read.words()) {
        if (word.reads() != null && !word.reads().equals(word.property())) readFrom.put(word.property(), word.reads());
        if (word.elementSent() != null && word.elementHeld() != null) {
          metadata.pair(word.elementSent().asType(), word.elementHeld().asType(), Map.of());
        }
      }
      metadata.chain(field, read.sent().asType(), read.held().asType(), readFrom);
      metadata.held(read.held().asType());
      if (read.runtime() != null) {
        warn(field, read.label() + " is not checked at compile time, and runs slower: " + read.runtime());
        return;
      }
    }
    if (field.getEnclosingElement().getEnclosingElement().getKind() != ElementKind.PACKAGE) return;
    final var props = new MirrorProps(env.getTypeUtils(), env.getElementUtils());
    final var facts = new MirrorFacts(props);
    final var ruleWords = new ArrayList<ApplyRules.Word<TypeMirror>>();
    final var reader = new ApplyWords(env, trees);
    for (final var word : read.words()) {
      ruleWords.add(
        new ApplyRules.Word<>(
          word.kind(),
          word.property(),
          word.written(),
          word.reads(),
          word.elementSent() == null ? null : word.elementSent().asType(),
          word.elementHeld() == null ? null : word.elementHeld().asType(),
          word.elementKeyed(),
          word.element() != null
            ? label(word.element())
            : word.service() != null
              ? word.service().getSimpleName() + "::" + word.serviceMethod()
              : null,
          word.element() == null ? Set.of() : reader.excepted(word.element(), word.elementSent()),
          word.kind() == ApplyRules.Kind.FROM && word.steps().size() == 1 && word.orElse() == null,
          (word.kind() == ApplyRules.Kind.EACH || (word.kind() == ApplyRules.Kind.FROM && word.steps().size() == 1)) &&
            word.orElse() != null,
          word.once(),
          word.element() != null && !word.elementKeyed() && analysed.containsKey(keyOf(word.element()))
            ? analysed.get(keyOf(word.element())).plan().incomplete()
            : List.of()
        )
      );
    }
    final var checked = new ApplyRules<>(props, facts).check(
      new ApplyRules.Declared<>(
        read.label(),
        read.sent().asType(),
        read.held().asType(),
        ruleWords,
        read.protects(),
        read.keyHeld(),
        read.keySent(),
        read.excepts()
      )
    );
    if (checked.refusal() != null) {
      for (final var refusal : checked.refusals()) error(field, refusal);
      return;
    }
    if (mistaken) return;
    for (final var note : checked.notes()) env.getMessager().printMessage(Diagnostic.Kind.NOTE, note, field);
    // A class that contains itself makes an object of the own pair below it, which a setOnce
    // writes.
    final var ownBelow = checked
      .plan()
      .pairs()
      .containsKey(new ApplyRules<>(props, facts).pairKey(read.sent().asType(), read.held().asType()));
    if (read.keyHeld() == null && !ownBelow) {
      for (final var word : read.words()) {
        if (word.once()) notes
          .computeIfAbsent(keyOf(field), __ -> new ArrayList<>())
          .add(
            ApplyWording.onceUnmatched(
              read.label(),
              word.written(),
              read.held().getSimpleName().toString(),
              word.property(),
              word.filler() == null || word.filler().equals("to(null)")
                ? null
                : ".set(" + word.written() + ")." + word.filler(),
              ".setOnce(" + word.written() + ")." + word.filler()
            )
          );
      }
    }
    final var pkg = env.getElementUtils().getPackageOf(read.declaring()).getQualifiedName().toString();
    final var declaring = new ArrayList<String>();
    for (Element type = read.declaring(); type instanceof TypeElement each; type = type.getEnclosingElement()) {
      declaring.addFirst(each.getSimpleName().toString());
    }
    final var simple = GeneratedNames.simple(declaring, read.field().getSimpleName().toString());
    for (final var word : read.words()) {
      if (word.element() != null && !analysed.containsKey(keyOf(word.element()))) {
        warn(
          field,
          read.label() +
            " runs slower: " +
            label(word.element()) +
            ", which it names, has no generated code, so " +
            read.label() +
            " works out each change as it runs"
        );
        return;
      }
    }
    final var other = written.putIfAbsent(GeneratedNames.clashKey(pkg, simple), new String[] { read.label(), simple });
    if (other != null) {
      error(field, ApplyWording.generatedTwice(read.label(), simple, other[0], other[1]));
      return;
    }
    final var services = new ArrayList<Service>();
    final var needs = new ArrayList<Need>();
    for (final var word : read.words()) {
      if (word.kind() != ApplyRules.Kind.USING) continue;
      addService(services, word.service());
      final var called = word.service().getSimpleName() + "::" + word.serviceMethod();
      needs.add(
        new Need(
          word.service(),
          (word.once() ? "setOnce(" : "set(") + word.written() + ").fromService(" + called + ")",
          null,
          read.held().getSimpleName() + "." + word.property() + ": computed by " + called,
          null
        )
      );
    }
    references(checked.plan(), services, needs);
    for (final var pair : checked.plan().pairs().values()) references(pair, services, needs);
    for (final var word : read.words()) {
      if (word.element() == null) continue;
      final var element = analysed.get(keyOf(word.element()));
      for (final var service : element.services()) addService(services, current(service.type()));
      for (final var need : element.needs()) {
        needs.add(
          new Need(
            current(need.service()),
            need.row(),
            need.in() == null ? label(word.element()) : need.in(),
            need.explain(),
            need.referenced() == null ? null : current(need.referenced())
          )
        );
      }
    }
    final var analysis = new Analysis(read, checked.plan(), pkg, simple, List.copyOf(services), List.copyOf(needs));
    analysed.put(keyOf(field), analysis);
    write(analysis);
  }

  private void references(
    final ApplyRules.Plan<TypeMirror> plan,
    final List<Service> services,
    final List<Need> needs
  ) {
    for (final var each : plan.steps()) {
      final var step = each instanceof ApplyRules.Defaulted<TypeMirror> defaulted ? defaulted.step() : each;
      if (!(step instanceof ApplyRules.Refer<TypeMirror> refer)) continue;
      final var owner = asElement(plan.held());
      final var reference = links().reference(owner, refer.property());
      addService(services, reference.resolver());
      final var names = new ReferenceShapes.Names(
        owner.getSimpleName().toString(),
        refer.property(),
        asElement(plan.sent()).getSimpleName().toString(),
        refer.sent(),
        reference.entity().getSimpleName().toString()
      );
      needs.add(
        new Need(
          reference.resolver(),
          ReferenceShapes.row(names, reference.identifier()),
          null,
          ReferenceShapes.explain(names, reference.identifier(), null),
          reference.entity()
        )
      );
    }
  }

  /** {@code type} as this round's elements hold it. */
  private TypeElement current(final TypeElement type) {
    final var found = env.getElementUtils().getTypeElement(type.getQualifiedName());
    return found != null ? found : type;
  }

  private void addService(final List<Service> services, final TypeElement type) {
    for (final var service : services) if (service.type().equals(type)) return;
    var variable = decapitalized(type.getSimpleName().toString());
    // The names the code declares itself: its parameters, and its locals, all v and a number.
    final var taken = new HashSet<String>(Set.of("held", "sent", "made", "writes"));
    for (final var service : services) taken.add(service.variable());
    while (taken.contains(variable) || SourceVersion.isKeyword(variable) || variable.matches("v[0-9]+")) variable =
      variable + "Service";
    services.add(new Service(type, variable));
  }

  /** {@code need} as the generated {@code needs()} lists it, written as Java. */
  private String need(final Need need) {
    return (
      "\n        new ServiceNeeds.Need(" +
      name(need.service()) +
      ".class, \"" +
      escape(need.row()) +
      "\", " +
      (need.in() == null ? "null" : "\"" + escape(need.in()) + "\"") +
      ", \"" +
      escape(need.explain()) +
      "\"" +
      (need.referenced() == null ? "" : ", " + name(need.referenced()) + ".class") +
      ")"
    );
  }

  // ---------------------------------------------------------------- writing

  private String genPkg;

  private void write(final Analysis analysis) {
    genPkg = analysis.pkg();
    final var read = analysis.read();
    final var out = new Source();
    if (!analysis.pkg().isEmpty()) out.line("package " + analysis.pkg() + ";").blank();
    final var body = new Source();
    final var keys = new Source();
    final var services = params(analysis.services());
    final var args = args(analysis.services());
    final var held = name(read.held());
    final var sent = name(read.sent());
    body.line("  private " + analysis.simple() + "() {}").blank();
    body.line(
      "  /** A new {@code " +
        read.held().getSimpleName() +
        "} built whole from {@code sent}; null for a null {@code sent}. */"
    );
    body.line("  public static " + held + " forward(final " + sent + " sent" + services + ") {");
    body.line("    if (sent == null) return null;");
    body.line("    return build(sent" + args + ", new Writes());");
    body.line("  }").blank();
    final var pairs = new Pairs(analysis, keys);
    final var direct = pairs.top();
    body.line("  /** Writes into {@code held} only what {@code sent} sends, and returns {@code held}. */");
    body.line(
      "  public static " + held + " update(final " + held + " held, final " + sent + " sent" + services + ") {"
    );
    if (direct.copiesOnly()) direct.directChange(body, true);
    else {
      body.line("    Changes.change(writes -> prepareUpdate(held, sent" + args + ", writes));");
      body.line("    return held;");
    }
    body.line("  }").blank();
    body.line("  /** Writes everything {@code sent} sends into {@code held}, and returns {@code held}. */");
    body.line(
      "  public static " + held + " replace(final " + held + " held, final " + sent + " sent" + services + ") {"
    );
    if (direct.copiesOnly()) direct.directChange(body, false);
    else {
      body.line("    Changes.change(writes -> prepareReplace(held, sent" + args + ", writes));");
      body.line("    return held;");
    }
    body.line("  }").blank();
    pairs.emit(body);
    final var plan = analysis.plan();
    body.line("  /** The key {@code sent} names, or null where it names none. */");
    body.line("  public static Object key(final " + sent + " sent) {");
    // A sent key of another type is converted into the held key's, as map converts it.
    final var sentKey = plan.keyHeld() == null ? null : read(read.sent(), "sent", plan.keySent());
    body.line(
      "    return " +
        (plan.keyHeld() == null
          ? "null"
          : "Matching.named(" +
            (plan.keyConverts() == null
              ? sentKey
              : pairs.converter(plan.keyConverts(), propertyType(read.held(), plan.keyHeld()), plan.keyHeld()) +
                ".apply(" +
                sentKey +
                ")") +
            ", " +
            plan.zeroIsNone() +
            ")") +
        ";"
    );
    body.line("  }").blank();
    body.line("  /** The key {@code held} has. */");
    body.line("  public static Object heldKey(final " + held + " held) {");
    body.line(
      "    return " +
        (plan.keyHeld() == null
          ? "null"
          : "Matching.named(held." + getter(read.held(), plan.keyHeld()) + "(), " + plan.zeroIsNone() + ")") +
        ";"
    );
    body.line("  }").blank();
    code(body, analysis);
    if (!read.givens().isEmpty()) {
      body
        .blank()
        .line("  /** The values the mapper's words give, read from its field the first time one is needed. */");
      body.line("  private static final class Given {").blank();
      for (final var given : read.givens()) {
        final var type = env.getTypeUtils().erasure(given.type()).toString();
        body.line(
          "    static final " +
            type +
            " " +
            ApplyWords.constantName(PropertyNames.property(given.accessor())) +
            " = (" +
            type +
            ") ApplyChain.given(" +
            name(read.declaring()) +
            "." +
            read.field().getSimpleName() +
            ", \"" +
            given.accessor() +
            "\");"
        );
      }
      body.line("  }");
    }
    final var text = body.toString() + keys;
    final var imports = new ArrayList<String>();
    if (text.contains("ApplyChain.")) imports.add("io.github.eschizoid.telescope.ApplyChain");
    if (text.contains("ChainValues.")) imports.add("io.github.eschizoid.telescope.ChainValues");
    imports.add("io.github.eschizoid.telescope.conversion.ApplyCode");
    imports.add("io.github.eschizoid.telescope.conversion.Changes");
    if (text.contains("ContainerCopy.")) imports.add("io.github.eschizoid.telescope.conversion.ContainerCopy");
    if (text.contains("Matching.")) imports.add("io.github.eschizoid.telescope.conversion.Matching");
    if (text.contains("RefusedValueException")) imports.add(
      "io.github.eschizoid.telescope.conversion.RefusedValueException"
    );
    imports.add("io.github.eschizoid.telescope.conversion.ServiceNeeds");
    imports.add("io.github.eschizoid.telescope.conversion.Writes");
    imports.add("java.util.List");
    if (text.contains("Function<Object, Object>")) imports.add("java.util.function.Function");
    for (final var imported : imports) out.line("import " + imported + ";");
    out.blank();
    out.line("/**");
    out.line(
      " * The code telescope-codegen generated for {@code " +
        read.label() +
        "}, which changes " +
        article(read.held().getSimpleName().toString())
    );
    out.line(" * from " + article(read.sent().getSimpleName().toString()) + ".");
    out.line(" */");
    // A converted value is cast to the generic type of the property it is written into.
    if (text.contains("CONVERT_")) out.line("@SuppressWarnings(\"unchecked\")");
    out.line("public final class " + analysis.simple() + " {").blank();
    if (keys.length() > 0) out.raw(keys.toString()).blank();
    out.raw(body.toString());
    out.line("}");
    writeFile(analysis.qualified(), out.toString(), read.field());
    writeProvider(analysis);
  }

  /**
   * Whether a change of {@code analysis}'s own pair copies sent properties only, through no
   * service, so working it out a second time reads and converts the same values again and asks no
   * bean twice; where {@code keyed}, the pair may have a key, which an element's change checks.
   */
  private static boolean copiesOnly(final Analysis analysis, final boolean keyed) {
    final var plan = analysis.plan();
    if (!analysis.services().isEmpty() || plan.steps().isEmpty()) return false;
    if (!keyed && plan.keyHeld() != null) return false;
    for (final var step : plan.steps()) {
      if (!(step instanceof ApplyRules.Copy<TypeMirror> copy) || (!keyed && copy.key())) return false;
    }
    return true;
  }

  /** The {@code ApplyCode} the mapper runs, as a constant of the class. */
  private void code(final Source body, final Analysis analysis) {
    final var read = analysis.read();
    final var held = name(read.held());
    final var sent = name(read.sent());
    final var cast = new StringBuilder();
    for (var i = 0; i < analysis.services().size(); i++) {
      cast.append(", (").append(name(analysis.services().get(i).type())).append(") services[").append(i).append("]");
    }
    body.line("  /** What the mapper runs, which its provider hands to it. */");
    body.line("  public static final ApplyCode<" + sent + ", " + held + "> CODE = new Code();").blank();
    body.line("  private static final class Code implements ApplyCode<" + sent + ", " + held + "> {").blank();
    body.line("    @Override");
    body.line("    public String field() {");
    body.line(
      "      return \"" +
        env.getElementUtils().getBinaryName(read.declaring()) +
        "#" +
        read.field().getSimpleName() +
        "\";"
    );
    body.line("    }").blank();
    body.line("    @Override");
    body.line("    public List<String> words() {");
    body.line("      return List.of(" + quoted(read.kinds()) + ");");
    body.line("    }").blank();
    body.line("    @Override");
    body.line("    public List<ServiceNeeds.Need> needs() {");
    final var needs = new ArrayList<String>();
    for (final var need : analysis.needs()) needs.add(need(need));
    body.line("      return List.of(" + String.join(",", needs) + (needs.isEmpty() ? "" : "\n      ") + ");");
    body.line("    }").blank();
    body.line("    @Override");
    body.line("    public " + held + " forward(final " + sent + " sent, final Object[] services) {");
    body.line("      return " + analysis.simple() + ".forward(sent" + cast + ");");
    body.line("    }").blank();
    body.line("    @Override");
    body.line(
      "    public void prepare(final " +
        held +
        " held, final " +
        sent +
        " sent, final boolean update, final Object[] services, final Writes writes) {"
    );
    body.line("      if (update) prepareUpdate(held, sent" + cast + ", writes);");
    body.line("      else prepareReplace(held, sent" + cast + ", writes);");
    body.line("    }").blank();
    if (copiesOnly(analysis, false)) {
      body.line("    @Override");
      body.line(
        "    public void change(final " +
          held +
          " held, final " +
          sent +
          " sent, final boolean update, final Object[] services) {"
      );
      body.line("      if (update) " + analysis.simple() + ".update(held, sent);");
      body.line("      else " + analysis.simple() + ".replace(held, sent);");
      body.line("    }").blank();
    }
    body.line("    @Override");
    body.line("    public boolean keyed() {");
    body.line("      return " + (analysis.plan().keyHeld() != null) + ";");
    body.line("    }").blank();
    body.line("    @Override");
    body.line("    public Object key(final " + sent + " sent) {");
    body.line("      return " + analysis.simple() + ".key(sent);");
    body.line("    }").blank();
    body.line("    @Override");
    body.line("    public boolean nothing(final " + sent + " sent) {");
    body.line("      return " + analysis.simple() + ".nothing(sent, " + NEW_SEEN + ");");
    body.line("    }").blank();
    body.line("    @Override");
    body.line("    public Object heldKey(final " + held + " held) {");
    body.line("      return " + analysis.simple() + ".heldKey(held);");
    body.line("    }");
    body.line("  }");
  }

  /**
   * The methods of the mapper's own pair, and of every pair of nested objects its plan reaches, one
   * set per pair, so a recursive type calls the methods it is in. No local, parameter or member the
   * code declares is named after anything of the application's: locals are numbered, and a
   * service's variable never takes a name the code uses.
   */
  private final class Pairs {

    private final Analysis analysis;
    private final Source keys;
    private final Map<String, Integer> numbers = new LinkedHashMap<>();
    private final Map<String, String[]> paths = new LinkedHashMap<>();
    private final List<String> order = new ArrayList<>();
    private int matchings;

    Pairs(final Analysis analysis, final Source keys) {
      this.analysis = analysis;
      this.keys = keys;
    }

    /** The mapper's own pair. */
    Pair top() {
      final var read = analysis.read();
      return new Pair(
        this,
        analysis.plan(),
        "",
        read.held().getSimpleName().toString(),
        read.sent().getSimpleName().toString()
      );
    }

    /** Writes every pair's methods into {@code out}: the mapper's own first. */
    void emit(final Source out) {
      final var top = analysis.plan();
      top().emit(out, true);
      for (var i = 0; i < order.size(); i++) {
        final var key = order.get(i);
        final var at = paths.get(key);
        new Pair(this, top.pairs().get(key), String.valueOf(numbers.get(key)), at[0], at[1]).emit(out, false);
      }
    }

    /** The number of {@code pair}'s methods, given the first time a property reaches it. */
    String number(final String pair, final String heldPath, final String sentPath) {
      if (!numbers.containsKey(pair)) {
        numbers.put(pair, numbers.size() + 1);
        paths.put(pair, new String[] { heldPath, sentPath });
        order.add(pair);
      }
      return String.valueOf(numbers.get(pair));
    }

    String matching() {
      return "MATCHING_" + ++matchings;
    }

    /**
     * The constant converting a value of {@code gives} into held property {@code property}, of
     * {@code holds}, by the built-in conversions of {@code map}, declared the first time it is
     * needed.
     */
    String converter(final TypeMirror gives, final TypeMirror holds, final String property) {
      final var key = gives + ">" + holds + "#" + property;
      final var known = converters.get(key);
      if (known != null) return known;
      final var constant = "CONVERT_" + (converters.size() + 1);
      converters.put(key, constant);
      keys.line(
        "  private static final Function<Object, Object> " +
          constant +
          " = ChainValues.applying(" +
          typeExpression(gives) +
          ", " +
          typeExpression(holds) +
          ", \"" +
          escape(property) +
          "\");"
      );
      return constant;
    }

    private final Map<String, String> converters = new LinkedHashMap<>();
  }

  /**
   * The expression naming the full type {@code type} at run time: a class literal, or {@code
   * ChainValues.type} over the class and its arguments.
   */
  private String typeExpression(final TypeMirror type) {
    final var types = env.getTypeUtils();
    if (!(type instanceof DeclaredType declared) || declared.getTypeArguments().isEmpty()) {
      return (type.getKind().isPrimitive() ? type.toString() : name(asElement(type))) + ".class";
    }
    final var arguments = new ArrayList<String>();
    for (final var argument : declared.getTypeArguments()) arguments.add(typeExpression(argument));
    return "ChainValues.type(" + name(asElement(types.erasure(type))) + ".class, " + String.join(", ", arguments) + ")";
  }

  /**
   * The type {@code type}, boxed where it is primitive, as the generated code writes a cast to it.
   */
  private String boxedText(final TypeMirror type) {
    final var types = env.getTypeUtils();
    if (type.getKind().isPrimitive()) return name(types.boxedClass((PrimitiveType) type));
    if (!(type instanceof DeclaredType declared) || declared.getTypeArguments().isEmpty()) {
      return name(asElement(type));
    }
    final var arguments = new ArrayList<String>();
    for (final var argument : declared.getTypeArguments()) arguments.add(boxedText(argument));
    return name(asElement(types.erasure(type))) + "<" + String.join(", ", arguments) + ">";
  }

  /** A new set of the objects a sent object's test for nothing has met, by identity. */
  private static final String NEW_SEEN = "java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>())";

  /** One pair's methods. */
  private final class Pair {

    private final Pairs pairs;
    private final Analysis analysis;
    private final ApplyRules.Plan<TypeMirror> plan;
    private final String suffix;
    private final String heldPath;
    private final String sentPath;
    private final TypeElement held;
    private final TypeElement sent;
    private int locals;

    Pair(
      final Pairs pairs,
      final ApplyRules.Plan<TypeMirror> plan,
      final String suffix,
      final String heldPath,
      final String sentPath
    ) {
      this.pairs = pairs;
      this.analysis = pairs.analysis;
      this.plan = plan;
      this.suffix = suffix;
      this.heldPath = heldPath;
      this.sentPath = sentPath;
      this.held = asElement(plan.held());
      this.sent = asElement(plan.sent());
    }

    /** Whether this is the mapper's own pair, whose new objects are elements a change makes. */
    private boolean element() {
      return suffix.isEmpty();
    }

    /**
     * The write of {@code value} into {@code property} of {@code held}, which remembers the value
     * it replaces, so a set's refusal made after it can put that value back.
     */
    private String setTo(final String property, final String value) {
      // A static method of the setter's name taking the object and the value makes the setter's
      // unbound reference ambiguous; the write is then made through references bound to held.
      if (staticNamesake(setter(property))) return (
        "writes.set(held::" + getter(held, property) + ", held::" + setter(property) + ", " + value + ");"
      );
      return (
        "writes.set(held, " +
        value +
        ", " +
        name(held) +
        "::" +
        setter(property) +
        ", held." +
        getter(held, property) +
        "());"
      );
    }

    /** Whether the held class has a static method named {@code method} taking two arguments. */
    private boolean staticNamesake(final String method) {
      for (final var member : ElementFilter.methodsIn(env.getElementUtils().getAllMembers(held))) {
        if (
          member.getModifiers().contains(Modifier.STATIC) &&
          member.getSimpleName().contentEquals(method) &&
          member.getParameters().size() == 2
        ) return true;
      }
      return false;
    }

    /**
     * Whether a change of this pair can be made with the values it works out held in locals: it
     * copies sent properties only, by no key and through no service, so working it out a second
     * time reads and converts the same values again and asks no bean twice.
     */
    boolean copiesOnly() {
      return ApplyEmitter.copiesOnly(analysis, false);
    }

    /**
     * The body of an {@code update}, or a {@code replace}, of a pair that {@link #copiesOnly},
     * which works the change out as {@code prepare} does, in the same order and refusing in the
     * same words, but holds what it works out in locals rather than in a list of writes, and a list
     * of refusals only from the first; the setters are called once nothing was refused, as the
     * writes are made.
     */
    void directChange(final Source out, final boolean update) {
      locals = 0;
      final var refused = fresh();
      final var writes = new ArrayList<String>();
      out.line("    List<RefusedValueException> " + refused + " = null;");
      for (final var step : plan.steps()) {
        final var copy = (ApplyRules.Copy<TypeMirror>) step;
        final var property = copy.property();
        final var value = fresh();
        // Each local takes the type of what it will hold from an expression never evaluated, so no
        // type a package of the application's cannot name is written.
        out.line("    var " + value + " = true ? null : " + sentRead(copy.sent()) + ";");
        final String written;
        final String converting;
        if (copy.converts() != null) {
          final var converted = fresh();
          // The type is the conversion's cast; the value with a null sent, an empty one, comes
          // later.
          out.line("    var " + converted + " = true ? null : " + converted(copy, value) + ";");
          converting = converted + " = " + copied(copy, value, update) + "; ";
          written = converted;
        } else {
          converting = "";
          written = copied(copy, value, update);
        }
        final var read = "held." + getter(held, property) + "();";
        final var one = fresh();
        out.line("    try {");
        out.line("      " + value + " = " + sentRead(copy.sent()) + ";");
        if (update) out.line("      if (" + value + " != null) { " + converting + read + " }");
        else {
          if (copy.primitive()) refuseNull(out, copy, value);
          out.line("      " + converting + read);
        }
        out.line("    } catch (final RefusedValueException " + one + ") {");
        out.line(
          "      " +
            refused +
            " = Changes.refused(" +
            refused +
            ", Changes.placed(" +
            one +
            ", " +
            placeLiteral(placeOf(step)) +
            "));"
        );
        out.line("    } catch (final RuntimeException " + one + ") {");
        out.line("      throw Changes.failed(" + refused + ", " + one + ");");
        out.line("    }");
        final var write = "held." + setter(property) + "(" + written + ");";
        writes.add("    " + (update ? "if (" + value + " != null) " : "") + write);
      }
      refuse(out, refused);
      for (final var write : writes) out.line(write);
      out.line("    return held;");
    }

    /** A local not yet declared in the method being written. */
    private String fresh() {
      return "v" + ++locals;
    }

    void emit(final Source out, final boolean top) {
      final var services = params(analysis.services());
      final var heldName = name(held);
      final var sentName = name(sent);
      locals = 0;
      out.line(
        "  private static " +
          heldName +
          " build" +
          suffix +
          "(final " +
          sentName +
          " sent" +
          services +
          ", final Writes writes) {"
      );
      if (new MirrorFacts(new MirrorProps(env.getTypeUtils(), env.getElementUtils())).buildable(held.asType())) {
        out.line("    final var made = new " + heldName + "();");
        final var refused = fresh();
        out.line("    List<RefusedValueException> " + refused + " = null;");
        for (final var step : plan.steps()) collected(out, refused, placeOf(step), () -> build(out, step));
        refuse(out, refused);
        out.line("    return made;");
      } else {
        // Only an updater with no matching holds such a class, and no change asks it to make one.
        out.line(
          "    throw new IllegalStateException(\"" + escape(heldName + " has no constructor a change can call") + "\");"
        );
      }
      out.line("  }").blank();
      nothingMethod(out);
      prepareMethod(out, top, true);
      prepareMethod(out, top, false);
      if (top && ApplyEmitter.copiesOnly(analysis, true)) {
        out.line("  /** How many values {@code checkUpdate} and {@code checkReplace} store for one element. */");
        out.line("  public static final int SLOTS = " + slots() + ";").blank();
        checkMethod(out, true);
        writeMethod(out, true);
        checkMethod(out, false);
        writeMethod(out, false);
      }
    }

    /**
     * Whether a sent object sends nothing: each of its properties null, or an object of a nested
     * pair that sends nothing itself, at every depth; an object met again is something.
     */
    private void nothingMethod(final Source out) {
      final var nested = new HashMap<String, String>();
      final var updaters = new HashMap<String, String>();
      for (final var step : plan.steps()) {
        final var seen = step instanceof ApplyRules.Defaulted<TypeMirror> defaulted ? defaulted.step() : step;
        if (seen instanceof ApplyRules.Nested<TypeMirror> n) nested.put(n.sent(), nestedSuffix(n));
        if (seen instanceof ApplyRules.Worded<TypeMirror> w) {
          final var word = analysis.read().words().get(w.word());
          if (word.kind() == ApplyRules.Kind.UPDATER && word.reads() != null) updaters.put(
            word.reads(),
            analysed.get(keyOf(word.element())).simple()
          );
        }
      }
      out.line("  /** Whether {@code sent} sends nothing, at every depth. */");
      out.line(
        "  private static boolean nothing" +
          suffix +
          "(final " +
          name(sent) +
          " sent, final java.util.Set<Object> seen) {"
      );
      out.line("    if (!seen.add(sent)) return false;");
      for (final var each : new MirrorProps(env.getTypeUtils(), env.getElementUtils()).properties(sent.asType())) {
        final var value = fresh();
        out.line("    final var " + value + " = " + sentRead(each.name()) + ";");
        final var child = nested.get(each.name());
        final var updater = updaters.get(each.name());
        if (child != null) out.line(
          "    if (" + value + " != null && !nothing" + child + "(" + value + ", seen)) return false;"
        );
        else if (updater != null) out.line(
          "    if (" + value + " != null && !" + updater + ".CODE.nothing(" + value + ")) return false;"
        );
        else out.line("    if (" + value + " != null) return false;");
      }
      out.line("    return true;");
      out.line("  }").blank();
    }

    /** The method name of the nested pair {@code step} reaches, numbered the first time. */
    private String nestedSuffix(final ApplyRules.Nested<TypeMirror> step) {
      return pairNumber(step.pair());
    }

    /**
     * The method name of nested pair {@code pair}, numbered the first time a property reaches it.
     */
    private String pairNumber(final String pair) {
      // A pair's refusals name its own classes; the property reaching it prefixes a refused field.
      final var plan = analysis.plan().pairs().get(pair);
      return pairs.number(
        pair,
        asElement(plan.held()).getSimpleName().toString(),
        asElement(plan.sent()).getSimpleName().toString()
      );
    }

    /** The read of sent property {@code property}, boxed, so a null test reads it. */
    private String sentRead(final String property) {
      return "Changes.box(" + read(sent, "sent", property) + ")";
    }

    private String sentField(final String property) {
      return field(sentPath + "." + property);
    }

    /** The value a copy writes of {@code local}: itself, or widened. */
    private String converted(final ApplyRules.Copy<TypeMirror> copy, final String local) {
      if (copy.converts() != null) {
        final var applied = pairs.converter(copy.converts(), copy.type(), copy.property()) + ".apply(" + local + ")";
        // A primitive holds no null, which an empty Optional converts to.
        return (
          "(" +
          boxedText(copy.type()) +
          ") " +
          (copy.primitive()
            ? "Changes.needed(" +
              applied +
              ", \"" +
              escape(sentField(copy.sent())) +
              "\", \"" +
              escape(CheckWording.missing()) +
              "\")"
            : applied)
        );
      }
      return copy.widen() == null
        ? local
        : local + "." + copy.widen().toLowerCase().replace("integer", "int") + "Value()";
    }

    /** What a copy writes for a null sent where it writes one: the empty value of a conversion. */
    private String nullOf(final ApplyRules.Copy<TypeMirror> copy) {
      return copy.converts() == null ? "null" : emptyValue(copy.type());
    }

    private void build(final Source out, final ApplyRules.Step<TypeMirror> step) {
      final var property = step.property();
      final var write = "made." + setter(property);
      switch (step) {
        case ApplyRules.Copy<TypeMirror> copy -> {
          final var value = fresh();
          out.line("    final var " + value + " = " + sentRead(copy.sent()) + ";");
          if (copy.primitive() && !(element() && !copy.key())) out.line(
            "    if (" + value + " != null) " + write + "(" + converted(copy, value) + ");"
          );
          else if (copy.primitive()) {
            // A new element is complete: a null sent for a primitive is refused, its key aside.
            out.line("    if (" + value + " == null) {");
            out.line("      throw new RefusedValueException(");
            out.line("        \"" + escape(sentField(copy.sent())) + "\",");
            out.line("        \"" + escape(CheckWording.missing()) + "\"");
            out.line("      );");
            out.line("    }");
            out.line("    " + write + "(" + converted(copy, value) + ");");
          } else if (copy.widen() == null && copy.converts() == null) out.line("    " + write + "(" + value + ");");
          else out.line(
            "    " + write + "(" + value + " == null ? " + nullOf(copy) + " : " + converted(copy, value) + ");"
          );
        }
        case ApplyRules.Nested<TypeMirror> nested -> {
          final var number = nestedSuffix(nested);
          final var value = fresh();
          out.line("    final var " + value + " = " + sentRead(nested.sent()) + ";");
          out.line("    if (" + value + " == null) " + write + "(null);");
          out.line("    else {");
          out.line("      writes.enter(" + value + ", \"" + escape(sentField(nested.sent())) + "\");");
          out.line("      try {");
          out.line("        " + write + "(build" + number + "(" + value + args(analysis.services()) + ", writes));");
          final var refused = fresh();
          out.line("      } catch (final RefusedValueException " + refused + ") {");
          out.line("        throw Changes.under(" + refused + ", \"" + nested.sent() + "\");");
          out.line("      } finally {");
          out.line("        writes.leave(" + value + ");");
          out.line("      }");
          out.line("    }");
        }
        case ApplyRules.Values<TypeMirror> values -> out.line(
          "    Changes.valuesBuilt(made, " +
            accessors(property) +
            ", " +
            adderOf(values.property()) +
            ", " +
            valuesRead(values) +
            ", " +
            declared(values.type()) +
            ", " +
            messages(property) +
            ", \"" +
            escape(sentField(values.sent())) +
            "\");"
        );
        case ApplyRules.Entries<TypeMirror> entries -> {
          final var number = pairNumber(entries.pair());
          final var value = fresh();
          out.line(
            "    Changes.entriesBuilt(made, " +
              accessors(property) +
              ", " +
              read(sent, "sent", entries.sent()) +
              ", " +
              declared(entries.type()) +
              ", " +
              value +
              " -> build" +
              number +
              "(" +
              value +
              args(analysis.services()) +
              ", writes), " +
              messages(property) +
              ", \"" +
              escape(sentField(entries.sent())) +
              "\");"
          );
        }
        case ApplyRules.Refer<TypeMirror> refer -> {
          final var value = fresh();
          out.line("    final var " + value + " = " + sentRead(refer.sent()) + ";");
          out.line("    " + write + "(" + referred(refer, value) + ");");
        }
        case ApplyRules.EachValue<TypeMirror> each -> {
          final var element = elementOf(each.word());
          final var value = fresh();
          out.line(
            "    Changes.entriesBuilt(made, " +
              accessors(property) +
              ", " +
              read(sent, "sent", each.sent()) +
              ", " +
              declared(each.type()) +
              ", " +
              value +
              " -> " +
              element.simple() +
              ".forward(" +
              value +
              elementArgs(element) +
              "), " +
              messages(property) +
              ", \"" +
              escape(sentField(each.sent())) +
              "\");"
          );
        }
        case ApplyRules.Worded<TypeMirror> worded -> worded(out, worded, null);
        case ApplyRules.Defaulted<TypeMirror> defaulted -> {
          out.line("    if (" + sentRead(defaulted.sent()) + " == null) {");
          build(out, defaulted.otherwise());
          out.line("    } else {");
          build(out, defaulted.step());
          out.line("    }");
        }
        case ApplyRules.Each<TypeMirror> each -> {
          final var element = element(each);
          final var made = fresh();
          final var added = fresh();
          out.line(
            "    final var " +
              made +
              " = " +
              matching(each) +
              ".all(" +
              sentRead(each.sent()) +
              ").build(" +
              added +
              " -> " +
              element.simple() +
              ".forward(" +
              added +
              elementArgs(element) +
              "));"
          );
          out.line(
            "    Changes.elementsBuilt(made, " +
              accessors(property) +
              ", " +
              adder(each) +
              ", " +
              pointBack(each) +
              ", " +
              made +
              ", " +
              declared(propertyType(held, property)) +
              ", \"" +
              property +
              "\", " +
              messages(property) +
              ");"
          );
        }
      }
    }

    /** The getter and the setter, or null, of {@code property}, as method references. */
    private String accessors(final String property) {
      return (
        name(held) +
        "::" +
        getter(held, property) +
        ", " +
        (hasSetter(held, property) ? name(held) + "::" + setter(property) : "null")
      );
    }

    /** The field, the path and the setter a refusal of a container names. */
    private String messages(final String property) {
      return (
        "\"" +
        escape(analysis.read().label()) +
        "\", \"" +
        escape(heldPath + "." + property) +
        "\", \"" +
        setter(property) +
        "\""
      );
    }

    /** The read of the sent container {@code values} writes, converted where it converts. */
    private String valuesRead(final ApplyRules.Values<TypeMirror> values) {
      final var read = read(sent, "sent", values.sent());
      return values.converts() == null
        ? read
        : pairs.converter(values.converts(), values.type(), values.property()) + ".apply(" + read + ")";
    }

    /** The class literal of the erasure of {@code type}. */
    private String declared(final TypeMirror type) {
      return name(asElement(type)) + ".class";
    }

    private String elementArgs(final Analysis element) {
      final var out = new StringBuilder();
      for (final var service : element.services()) out.append(", ").append(serviceVariable(current(service.type())));
      return out.toString();
    }

    /** The prepare method of this pair for an update, or a replace, written into {@code out}. */
    private void prepareMethod(final Source out, final boolean top, final boolean update) {
      locals = 0;
      final var services = params(analysis.services());
      final var verb = update ? "Update" : "Replace";
      out.line(
        "  /** Works out " +
          (update ? "an update" : "a replace") +
          " of {@code held} from {@code sent}, refusing or adding each write to {@code writes}. */"
      );
      out.line(
        "  " +
          (top ? "public static" : "private static") +
          " void prepare" +
          verb +
          suffix +
          "(final " +
          name(held) +
          " held, final " +
          name(sent) +
          " sent" +
          services +
          ", final Writes writes) {"
      );
      // Every write is worked out, each after a refused one too, so every bean is asked; then every
      // value refused is thrown together, in the order of the properties.
      final var refused = fresh();
      out.line("    List<RefusedValueException> " + refused + " = null;");
      if (top) keyChecked(out);
      for (final var step : plan.steps()) collected(out, refused, placeOf(step), () -> prepare(out, step, update));
      refuse(out, refused);
      out.line("  }").blank();
    }

    /**
     * The lines refusing a change sent for another object than the one changed, where the pair has
     * a key: nothing below it is worked out then.
     */
    private void keyChecked(final Source out) {
      if (plan.keyHeld() != null) {
        final var key = fresh();
        final var holds = fresh();
        if (plan.keyConverts() == null) out.line("    final var " + key + " = key(sent);");
        else {
          // A key that does not convert is refused as the key sent.
          final var refusedKey = fresh();
          out.line("    final Object " + key + ";");
          out.line("    try {");
          out.line("      " + key + " = key(sent);");
          out.line("    } catch (final RefusedValueException " + refusedKey + ") {");
          out.line("      throw Changes.placed(" + refusedKey + ", \"" + escape(plan.keySent()) + "\");");
          out.line("    }");
        }
        out.line("    final var " + holds + " = heldKey(held);");
        // A change sent for another object answers alone: nothing below it is worked out.
        out.line("    if (" + key + " != null && !" + key + ".equals(" + holds + ")) {");
        out.line("      throw new RefusedValueException(");
        out.line("        \"" + plan.keySent() + "\",");
        out.line("        \"" + escape(ApplyWording.keyDiffers(plan.keySent())) + "\"");
        out.line("      );");
        out.line("    }");
      }
    }

    /**
     * The method checking an {@code update}, or a {@code replace}, of this pair as {@code prepare}
     * works it out, gathering no write: every value read and converted, every getter called and
     * every refusal made in the same order, and each value it would write stored, in the order of
     * its copies, from {@code at} on; it answers whether the change writes anything.
     */
    private void checkMethod(final Source out, final boolean update) {
      locals = 0;
      final var verb = update ? "Update" : "Replace";
      out.line(
        "  /** Checks " +
          (update ? "an update" : "a replace") +
          " of {@code held} from {@code sent} as {@code prepare" +
          verb +
          "} works it out, storing what it would write: whether it writes anything. */"
      );
      out.line(
        "  public static boolean check" +
          verb +
          "(final " +
          name(held) +
          " held, final " +
          name(sent) +
          " sent, final Object[] values, final int at) {"
      );
      final var refused = fresh();
      final var writes = fresh();
      out.line("    List<RefusedValueException> " + refused + " = null;");
      out.line("    var " + writes + " = false;");
      keyChecked(out);
      var slot = 0;
      for (final var step : plan.steps()) {
        final var copy = (ApplyRules.Copy<TypeMirror>) step;
        final var at = copy.key() ? -1 : slot++;
        collected(out, refused, placeOf(step), () -> checked(out, copy, update, writes, at));
      }
      refuse(out, refused);
      out.line("    return " + writes + ";");
      out.line("  }").blank();
    }

    /** How many values the check of this pair stores: one for each copy but the key's. */
    private int slots() {
      var slots = 0;
      for (final var step : plan.steps()) if (!((ApplyRules.Copy<TypeMirror>) step).key()) slots++;
      return slots;
    }

    /**
     * The lines checking one copy: the value read, refused where a replace sends a null for a
     * primitive, converted where it converts, and stored at slot {@code slot}, then the getter
     * called, where prepare writes it.
     */
    private void checked(
      final Source out,
      final ApplyRules.Copy<TypeMirror> copy,
      final boolean update,
      final String writes,
      final int slot
    ) {
      if (copy.key()) return;
      final var value = fresh();
      out.line("    final var " + value + " = " + sentRead(copy.sent()) + ";");
      final var read = "held." + getter(held, copy.property()) + "();";
      final var stored =
        "values[at + " + slot + "] = " + (copy.converts() != null ? copied(copy, value, update) : value) + ";";
      if (update) {
        out.line("    if (" + value + " != null) { " + stored + " " + read + " " + writes + " = true; }");
        out.line("    else values[at + " + slot + "] = Matching.UNSENT;");
        return;
      }
      if (copy.primitive()) refuseNull(out, copy, value);
      out.line("    " + stored);
      out.line("    " + read);
      out.line("    " + writes + " = true;");
    }

    /**
     * The method writing an {@code update}, or a {@code replace}, of this pair that {@code check}
     * checked: each value it stored set, as prepare writes it, reading nothing sent again.
     */
    private void writeMethod(final Source out, final boolean update) {
      locals = 0;
      final var verb = update ? "Update" : "Replace";
      out.line(
        "  /** Writes " +
          (update ? "an update" : "a replace") +
          " of {@code held} that {@code check" +
          verb +
          "} checked, from the values it stored. */"
      );
      out.line(
        "  public static void write" +
          verb +
          "(final " +
          name(held) +
          " held, final " +
          name(sent) +
          " sent, final Object[] values, final int at) {"
      );
      var slot = 0;
      for (final var step : plan.steps()) {
        final var copy = (ApplyRules.Copy<TypeMirror>) step;
        if (copy.key()) continue;
        final var stored = fresh();
        final var value = fresh();
        out.line("    final var " + stored + " = values[at + " + slot++ + "];");
        // The value takes its type from what check stored it as, read off sent in an expression
        // never evaluated, so no type a package of the application's cannot name is written.
        final var raw = sentRead(copy.sent());
        final var type = copy.converts() != null ? converted(copy, raw) : raw;
        final var write =
          (update ? "if (" + stored + " != Matching.UNSENT) " : "") +
          "{ final var " +
          value +
          " = Changes.stored(" +
          stored +
          ", true ? null : " +
          type +
          "); held." +
          setter(copy.property()) +
          "(" +
          (copy.converts() != null ? value : copied(copy, value, update)) +
          "); }";
        out.line("    " + write);
      }
      out.line("  }").blank();
    }

    /** The value a copy writes of {@code value}, read from what was sent, as prepare writes it. */
    private String copied(final ApplyRules.Copy<TypeMirror> copy, final String value, final boolean update) {
      if (update || copy.primitive() || (copy.widen() == null && copy.converts() == null)) {
        return converted(copy, value);
      }
      return value + " == null ? " + nullOf(copy) + " : " + converted(copy, value);
    }

    /** The lines refusing a null for a primitive, as a replace refuses it. */
    private void refuseNull(final Source out, final ApplyRules.Copy<TypeMirror> copy, final String value) {
      out.line("    if (" + value + " == null) {");
      out.line("      throw new RefusedValueException(");
      out.line("        \"" + escape(sentField(copy.sent())) + "\",");
      out.line("        \"" + escape(CheckWording.missing()) + "\"");
      out.line("      );");
      out.line("    }");
    }

    /**
     * The line throwing the values {@code refused} holds, ordered as a record sent declares its
     * components; a bean's keep the order they are worked out in.
     */
    private void refuse(final Source out, final String refused) {
      if (sent.getKind() != ElementKind.RECORD) {
        out.line("    Changes.refuse(" + refused + ");");
        return;
      }
      final var names = new ArrayList<String>();
      for (final var component : sent.getRecordComponents())
        names.add("\"" + escape(component.getSimpleName().toString()) + "\"");
      out.line(
        "    if (" + refused + " != null) Changes.refuse(" + refused + ", List.of(" + String.join(", ", names) + "));"
      );
    }

    /**
     * The place a refusal of {@code step} names where it names none: the sent property it reads,
     * else the held property it writes. A {@code fromService} reads no property: what its service
     * refuses with no field is the whole object, which the levels around name, so it has none.
     */
    private String placeOf(final ApplyRules.Step<TypeMirror> step) {
      return switch (step) {
        case ApplyRules.Copy<TypeMirror> copy -> copy.sent();
        case ApplyRules.Nested<TypeMirror> nested -> nested.sent();
        case ApplyRules.Values<TypeMirror> values -> values.sent();
        case ApplyRules.Entries<TypeMirror> entries -> entries.sent();
        case ApplyRules.Refer<TypeMirror> refer -> refer.sent();
        case ApplyRules.Each<TypeMirror> each -> each.sent();
        case ApplyRules.EachValue<TypeMirror> each -> each.sent();
        case ApplyRules.Defaulted<TypeMirror> defaulted -> defaulted.sent();
        case ApplyRules.Worded<TypeMirror> worded -> {
          final var word = analysis.read().words().get(worded.word());
          if (word.service() != null) yield null;
          yield word.reads() != null ? word.reads() : worded.property();
        }
      };
    }

    /** {@code place} as a literal of the generated code: a quoted string, or {@code null}. */
    private static String placeLiteral(final String place) {
      return place == null ? "null" : "\"" + escape(place) + "\"";
    }

    /**
     * The lines {@code step} writes, inside a block that adds a value they refuse to the list
     * {@code refused} names, so the steps after them are worked out too.
     */
    private void collected(final Source out, final String refused, final String place, final Runnable step) {
      final var one = fresh();
      out.line("    try {");
      step.run();
      out.line("    } catch (final RefusedValueException " + one + ") {");
      out.line(
        "      " +
          refused +
          " = Changes.refused(" +
          refused +
          ", Changes.placed(" +
          one +
          ", " +
          placeLiteral(place) +
          "));"
      );
      // A failure after a refusal does not hide it.
      out.line("    } catch (final RuntimeException " + one + ") {");
      out.line("      throw Changes.failed(" + refused + ", " + one + ");");
      out.line("    }");
    }

    /** The lines working out one step's write, which they add to {@code writes}. */
    private void prepare(final Source out, final ApplyRules.Step<TypeMirror> step, final boolean update) {
      final var property = step.property();
      final var set = "held." + setter(property);
      switch (step) {
        case ApplyRules.Copy<TypeMirror> copy -> {
          if (copy.key()) return;
          final var value = fresh();
          out.line("    final var " + value + " = " + sentRead(copy.sent()) + ";");
          if (update) {
            out.line("    if (" + value + " != null) " + setTo(property, converted(copy, value)));
            return;
          }
          if (copy.primitive()) {
            out.line("    if (" + value + " == null) {");
            out.line("      throw new RefusedValueException(");
            out.line("        \"" + escape(sentField(copy.sent())) + "\",");
            out.line("        \"" + escape(CheckWording.missing()) + "\"");
            out.line("      );");
            out.line("    }");
            out.line("    " + setTo(property, converted(copy, value)));
          } else if (copy.widen() == null && copy.converts() == null) out.line("    " + setTo(property, value));
          else out.line(
            "    " + setTo(property, value + " == null ? " + nullOf(copy) + " : " + converted(copy, value))
          );
        }
        case ApplyRules.Nested<TypeMirror> nested -> {
          final var number = nestedSuffix(nested);
          final var args = args(analysis.services());
          final var value = fresh();
          final var at = fresh();
          final var built = fresh();
          out.line("    final var " + value + " = " + sentRead(nested.sent()) + ";");
          if (update) out.line("    if (" + value + " != null) {");
          else {
            out.line("    if (" + value + " == null) " + setTo(property, "null"));
            out.line("    else {");
          }
          final var refused = fresh();
          out.line("      writes.enter(" + value + ", \"" + escape(sentField(nested.sent())) + "\");");
          out.line("      try {");
          out.line("        final var " + at + " = held." + getter(held, property) + "();");
          out.line("        if (" + at + " != null) {");
          out.line(
            "          prepare" +
              (update ? "Update" : "Replace") +
              number +
              "(" +
              at +
              ", " +
              value +
              args +
              ", writes);"
          );
          out.line("          // A getter giving a new object each time took the change into a copy: write it back.");
          out.line("          if (held." + getter(held, property) + "() != " + at + ") " + setTo(property, at));
          out.line(
            update
              ? "        } else if (!nothing" + number + "(" + value + ", " + NEW_SEEN + ")) {"
              : "        } else {"
          );
          out.line("          final var " + built + " = build" + number + "(" + value + args + ", writes);");
          out.line("          " + setTo(property, built));
          out.line("        }");
          out.line("      } catch (final RefusedValueException " + refused + ") {");
          out.line("        throw Changes.under(" + refused + ", \"" + nested.sent() + "\");");
          out.line("      } finally {");
          out.line("        writes.leave(" + value + ");");
          out.line("      }");
          out.line("    }");
        }
        case ApplyRules.Values<TypeMirror> values -> out.line(
          "    Changes.values(held, " +
            accessors(property) +
            ", " +
            adderOf(values.property()) +
            ", " +
            removerOf(values.property()) +
            ", " +
            valuesRead(values) +
            ", " +
            update +
            ", " +
            declared(values.type()) +
            ", " +
            messages(property) +
            ", \"" +
            escape(sentField(values.sent())) +
            "\", writes);"
        );
        case ApplyRules.Entries<TypeMirror> entries -> {
          final var number = pairNumber(entries.pair());
          final var at = fresh();
          final var value = fresh();
          final var into = fresh();
          final var made = fresh();
          final var args = args(analysis.services());
          out.line(
            "    Changes.entries(held, " +
              accessors(property) +
              ", " +
              read(sent, "sent", entries.sent()) +
              ", " +
              update +
              ", " +
              declared(entries.type()) +
              ", (" +
              at +
              ", " +
              value +
              ", " +
              into +
              ") -> prepare" +
              (update ? "Update" : "Replace") +
              number +
              "(" +
              at +
              ", " +
              value +
              args +
              ", " +
              into +
              "), " +
              made +
              " -> " +
              (update ? "nothing" + number + "(" + made + ", " + NEW_SEEN + ") ? null : " : "") +
              "build" +
              number +
              "(" +
              made +
              args +
              ", writes), " +
              messages(property) +
              ", \"" +
              escape(sentField(entries.sent())) +
              "\", writes);"
          );
        }
        case ApplyRules.Refer<TypeMirror> refer -> {
          final var reference = links().reference(held, refer.property());
          final var resolver = serviceVariable(reference.resolver());
          final var entity = name(reference.entity());
          final var value = fresh();
          final var id = fresh();
          final var made = fresh();
          final var identifier =
            refer.carried() == null ? value : value + " == null ? null : " + identifier(refer, value);
          out.line("    final var " + value + " = " + sentRead(refer.sent()) + ";");
          final var indent = update ? "      " : "    ";
          if (update) out.line("    if (" + value + " != null) {");
          out.line(indent + "final var " + id + " = " + identifier + ";");
          out.line(
            indent +
              "ContainerCopy.requireReference(" +
              resolver +
              ", " +
              entity +
              ".class, " +
              id +
              ", \"" +
              escape(sentField(refer.sent())) +
              "\");"
          );
          out.line(
            indent +
              "final var " +
              made +
              " = (" +
              entity +
              ") ContainerCopy.referenceTo(" +
              resolver +
              ", " +
              entity +
              ".class, " +
              id +
              ");"
          );
          out.line(indent + setTo(property, made));
          if (update) out.line("    }");
        }
        case ApplyRules.EachValue<TypeMirror> each -> {
          final var element = elementOf(each.word());
          final var args = elementArgs(element);
          final var at = fresh();
          final var value = fresh();
          final var into = fresh();
          final var made = fresh();
          out.line(
            "    Changes.entries(held, " +
              accessors(property) +
              ", " +
              read(sent, "sent", each.sent()) +
              ", " +
              update +
              ", " +
              declared(each.type()) +
              ", (" +
              at +
              ", " +
              value +
              ", " +
              into +
              ") -> " +
              element.simple() +
              ".prepare" +
              (update ? "Update" : "Replace") +
              "(" +
              at +
              ", " +
              value +
              args +
              ", " +
              into +
              "), " +
              made +
              " -> " +
              (update ? element.simple() + ".CODE.nothing(" + made + ") ? null : " : "") +
              element.simple() +
              ".forward(" +
              made +
              args +
              "), " +
              messages(property) +
              ", \"" +
              escape(sentField(each.sent())) +
              "\", writes);"
          );
        }
        case ApplyRules.Worded<TypeMirror> worded -> worded(out, worded, update);
        case ApplyRules.Defaulted<TypeMirror> defaulted -> {
          out.line("    if (" + sentRead(defaulted.sent()) + " == null) {");
          prepare(out, defaulted.otherwise(), update);
          out.line("    } else {");
          prepare(out, defaulted.step(), update);
          out.line("    }");
        }
        case ApplyRules.Each<TypeMirror> each -> {
          final var element = element(each);
          final var verb = update ? "Update" : "Replace";
          final var matched = fresh();
          final var heldOne = fresh();
          final var sentOne = fresh();
          final var into = fresh();
          final var made = fresh();
          final var added = fresh();
          final var sending = fresh();
          final var elementArgs = elementArgs(element);
          // On update, a null or empty collection is not sent: it is left as it is and its getter
          // not called.
          out.line("    final var " + sending + " = " + sentRead(each.sent()) + ";");
          out.line("    if (" + (update ? sending + " != null && !" + sending + ".isEmpty()" : "true") + ") {");
          out.line(
            "    final var " +
              matched +
              " = " +
              matching(each) +
              "." +
              (update ? "update" : "replace") +
              "(held." +
              getter(held, property) +
              "(), " +
              (update ? sending + ", " + element.simple() + ".CODE" : sending) +
              ");"
          );
          // An element whose change copies only is checked first and written by one write for them
          // all.
          final var apart = ApplyEmitter.copiesOnly(element, true)
            ? element.simple() +
              "::check" +
              verb +
              ", " +
              element.simple() +
              "::write" +
              verb +
              ", " +
              element.simple() +
              ".SLOTS, "
            : "";
          out.line(
            "    " +
              matched +
              ".prepare((" +
              heldOne +
              ", " +
              sentOne +
              ", " +
              into +
              ") -> " +
              element.simple() +
              ".prepare" +
              verb +
              "(" +
              heldOne +
              ", " +
              sentOne +
              elementArgs +
              ", " +
              into +
              "), " +
              apart +
              "writes);"
          );
          out.line(
            "    final var " +
              made +
              " = " +
              matched +
              ".build(" +
              added +
              " -> " +
              element.simple() +
              ".forward(" +
              added +
              elementArgs +
              "));"
          );
          out.line(
            "    Changes.elements(held, " +
              accessors(property) +
              ", " +
              adder(each) +
              ", " +
              remover(each) +
              ", " +
              pointBack(each) +
              ", " +
              pointsAt(each) +
              ", " +
              matched +
              ", " +
              made +
              ", " +
              declared(propertyType(held, property)) +
              ", \"" +
              property +
              "\", " +
              messages(property) +
              ", writes);"
          );
          out.line("    }");
        }
      }
    }

    /**
     * The lines of a word: for a new object ({@code update} null) writing into {@code made}, else
     * adding the write into {@code held} to {@code writes}. An update writes a {@code from} where
     * its first step gives a value, and a {@code fromService} and a {@code to} as a replace does; a
     * change and a new element refuse a null for a primitive they must write, which another new
     * object leaves at its default; and a word writing the key a {@code matching} names, or after
     * {@code setOnce}, writes a new object alone.
     */
    private void worded(final Source out, final ApplyRules.Worded<TypeMirror> worded, final Boolean update) {
      final var word = analysis.read().words().get(worded.word());
      final var property = worded.property();
      final var type = propertyType(held, property);
      final var primitive = ApplyWords.primitive(type);
      final var building = update == null;
      if (!building && (worded.key() || (worded.once() && word.kind() != ApplyRules.Kind.FROM))) return;
      final var write = building ? "made." + setter(property) : "held." + setter(property);
      final String value;
      String first = null;
      var indent = "    ";
      switch (word.kind()) {
        case FROM -> {
          final var steps = word.steps();
          var at = fresh();
          out.line(indent + "final var " + at + " = Changes.box(" + call(steps.getFirst(), "sent") + ");");
          first = at;
          if (!building && update) {
            out.line(indent + "if (" + at + " != null) {");
            indent = "      ";
          }
          // A step after the sent property that cannot read what was sent refuses the change, as
          // the
          // runtime path's steps do, through the same helper.
          for (var i = 1; i < steps.size(); i++) {
            final var step = steps.get(i);
            final var next = fresh();
            final var place = escape(stepsRead(word, i, property));
            // A lambda's parameter takes the type of what it is handed, which this package may not
            // be able to name; the step is then called in place, refusing as the helper refuses.
            final var read = nameable(steps.get(i - 1).returns())
              ? "ChainValues.read(" +
                at +
                ", __v -> " +
                call(step, "__v") +
                ", \"" +
                place +
                "\", " +
                classLiteral(step.returns()) +
                ")"
              : "switch (0) { default -> { try { yield " +
                call(step, at) +
                "; } catch (final IllegalArgumentException | java.time.DateTimeException __failure) { throw" +
                " ChainValues.stepRefused(__failure, \"" +
                place +
                "\", " +
                classLiteral(step.returns()) +
                "); } } }";
            out.line(indent + "final var " + next + " = " + at + " == null ? null : " + read + ";");
            at = next;
          }
          if (word.orElse() != null) {
            final var or = fresh();
            out.line(
              indent + "final var " + or + " = " + at + " != null ? " + at + " : Changes.box(" + word.orElse() + ");"
            );
            at = or;
          }
          value = at;
        }
        case USING -> {
          final var service = serviceVariable(word.service());
          var at = fresh();
          out.line(
            indent +
              "final var " +
              at +
              " = Changes.box(" +
              service +
              "." +
              word.serviceMethod() +
              "(" +
              (word.takesSent() ? "sent" : "") +
              "));"
          );
          if (word.orElse() != null) {
            final var or = fresh();
            out.line(
              indent + "final var " + or + " = " + at + " != null ? " + at + " : Changes.box(" + word.orElse() + ");"
            );
            at = or;
          }
          value = at;
        }
        case TO -> {
          // to(null) writes the empty value: null, a primitive's default or an empty optional.
          final var given = word.value().equals("null") ? emptyValue(type) : word.value();
          out.line(indent + (building ? write + "(" + given + ");" : setTo(property, given)));
          return;
        }
        case UPDATER -> {
          updating(out, word, property, update);
          return;
        }
        case EACH -> throw new IllegalStateException("each is no set word");
        default -> throw new IllegalStateException("no word " + word.kind());
      }
      if (building) {
        // A new element is complete: a null for a primitive is refused, its key aside.
        if (primitive && (!element() || worded.key())) out.line(
          indent + "if (" + value + " != null) " + write + "(" + value + ");"
        );
        else {
          if (primitive) refuseNull(out, indent, word, property, type, value);
          out.line(indent + write + "(" + value + ");");
        }
        return;
      }
      // A setOnce writes a property when the element is made. Sent again for a held one, the same
      // value is fine and another is refused, before anything is written.
      if (worded.once()) {
        out.line(
          indent +
            "if (" +
            first +
            " != null && !Changes.same(" +
            value +
            ", held." +
            getter(held, property) +
            "())) throw new RefusedValueException(\"" +
            escape(word.reads() != null ? word.reads() : property) +
            "\", \"" +
            escape(ApplyWording.onlyNew(property)) +
            "\");"
        );
        if (update) out.line("    }");
        return;
      }
      // An update never writes a null: a null is not sent, whoever gives it.
      if (update) {
        out.line(indent + "if (" + value + " != null) " + setTo(property, value));
        if (word.kind() == ApplyRules.Kind.FROM) out.line("    }");
        return;
      }
      if (primitive) refuseNull(out, indent, word, property, type, value);
      out.line(indent + setTo(property, value));
    }

    /**
     * The lines of a {@code set(...).from(step, UPDATER)}: for a new object ({@code update} null)
     * one the updater makes, else the change of the nested object held through the updater, or one
     * it makes where none is held. Where the step gives null, an update writes nothing and a
     * replace writes the {@code orElse}, else null. A refusal names the field sent.
     */
    private void updating(final Source out, final ApplyWords.Word word, final String property, final Boolean update) {
      final var element = analysed.get(keyOf(word.element()));
      final var args = elementArgs(element);
      final var under = escape(word.reads() != null ? word.reads() : property);
      final var fallback = word.orElse() == null ? "null" : word.orElse();
      final var value = fresh();
      final var refused = fresh();
      out.line("    final var " + value + " = " + call(word.steps().getFirst(), "sent") + ";");
      if (update == null) {
        if (word.orElse() != null) out.line(
          "    if (" + value + " == null) made." + setter(property) + "(" + fallback + ");"
        );
        out.line("    if (" + value + " != null) {");
        out.line("      writes.enter(" + value + ", \"" + under + "\");");
        out.line("      try {");
        out.line("        made." + setter(property) + "(" + element.simple() + ".forward(" + value + args + "));");
        out.line("      } catch (final RefusedValueException " + refused + ") {");
        out.line("        throw Changes.under(" + refused + ", \"" + under + "\");");
        out.line("      } finally {");
        out.line("        writes.leave(" + value + ");");
        out.line("      }");
        out.line("    }");
        return;
      }
      final var at = fresh();
      final var made = fresh();
      if (update) out.line("    if (" + value + " != null) {");
      else {
        out.line("    if (" + value + " == null) " + setTo(property, fallback));
        out.line("    else {");
      }
      out.line("      writes.enter(" + value + ", \"" + under + "\");");
      out.line("      try {");
      out.line("        final var " + at + " = held." + getter(held, property) + "();");
      out.line("        if (" + at + " != null) {");
      out.line(
        "          " +
          element.simple() +
          ".prepare" +
          (update ? "Update" : "Replace") +
          "(" +
          at +
          ", " +
          value +
          args +
          ", writes);"
      );
      out.line("          // A getter giving a new object each time took the change into a copy: write it back.");
      out.line("          if (held." + getter(held, property) + "() != " + at + ") " + setTo(property, at));
      out.line(
        update ? "        } else if (!" + element.simple() + ".CODE.nothing(" + value + ")) {" : "        } else {"
      );
      out.line("          final var " + made + " = " + element.simple() + ".forward(" + value + args + ");");
      out.line("          " + setTo(property, made));
      out.line("        }");
      out.line("      } catch (final RefusedValueException " + refused + ") {");
      out.line("        throw Changes.under(" + refused + ", \"" + under + "\");");
      out.line("      } finally {");
      out.line("        writes.leave(" + value + ");");
      out.line("      }");
      out.line("    }");
    }

    /**
     * The line refusing a null {@code value} a word gives for primitive {@code property}: a value
     * sent, refused as a replace refuses it, or a service's answer.
     */
    private void refuseNull(
      final Source out,
      final String indent,
      final ApplyWords.Word word,
      final String property,
      final TypeMirror type,
      final String value
    ) {
      final var path = heldPath + "." + property;
      if (word.kind() == ApplyRules.Kind.FROM) {
        out.line(
          indent +
            "if (" +
            value +
            " == null) throw new RefusedValueException(\"" +
            escape(word.reads() != null ? word.reads() : property) +
            "\", \"" +
            escape(CheckWording.missing()) +
            "\");"
        );
        return;
      }
      out.line(
        indent +
          "if (" +
          value +
          " == null) throw new IllegalStateException(\"" +
          escape(
            ApplyWording.nullFromBean(
              analysis.read().label(),
              word.service().getSimpleName() + "::" + word.serviceMethod(),
              path,
              type.toString()
            )
          ) +
          "\");"
      );
    }

    private String serviceVariable(final TypeElement service) {
      for (final var each : analysis.services()) if (each.type().equals(service)) return each.variable();
      throw new IllegalStateException("no service " + service);
    }

    /** The class literal of {@code type}'s erasure, a primitive's or an array's own. */
    private String classLiteral(final TypeMirror type) {
      final var erased = env.getTypeUtils().erasure(type);
      if (erased.getKind().isPrimitive() || erased.getKind() == TypeKind.ARRAY) return erased + ".class";
      final var element = asElement(erased);
      if (nameableHere(element)) return name(element) + ".class";
      // A class the generated package cannot name is worded as the refusal words its family: a
      // number as Number, anything else as Object, which words a class of the application alike.
      final var number = env.getElementUtils().getTypeElement("java.lang.Number").asType();
      return env.getTypeUtils().isSubtype(erased, number) ? "Number.class" : "Object.class";
    }

    /** Whether the generated class's package can name the class {@code type} erases to. */
    private boolean nameable(final TypeMirror type) {
      final var erased = env.getTypeUtils().erasure(type);
      if (erased.getKind().isPrimitive()) return true;
      if (erased.getKind() == TypeKind.ARRAY) return nameable(((ArrayType) erased).getComponentType());
      return erased.getKind() != TypeKind.DECLARED || nameableHere(asElement(erased));
    }

    /**
     * Whether the generated class's package can name {@code type}: no class it is nested in is
     * private, and each that is not public is of that package.
     */
    private boolean nameableHere(final TypeElement type) {
      for (Element el = type; el instanceof TypeElement enclosing; el = enclosing.getEnclosingElement()) {
        final var modifiers = enclosing.getModifiers();
        if (modifiers.contains(Modifier.PRIVATE)) return false;
        if (modifiers.contains(Modifier.PUBLIC)) continue;
        if (!env.getElementUtils().getPackageOf(enclosing).getQualifiedName().contentEquals(genPkg)) return false;
      }
      return true;
    }

    /**
     * The sent property the first {@code k} steps of {@code word} read, joined by dots while each
     * is a property of what the one before gave, or {@code property} where the first is none: the
     * place of a value step {@code k} refuses, as the runtime path names it.
     */
    private String stepsRead(final ApplyWords.Word word, final int k, final String property) {
      if (word.reads() == null) return property;
      final var names = new ArrayList<String>();
      names.add(word.reads());
      final var steps = word.steps();
      for (var j = 1; j < k; j++) {
        final var step = steps.get(j);
        final var before = env.getTypeUtils().erasure(steps.get(j - 1).returns());
        if (step.kind() != ApplyWords.Step.Kind.INSTANCE || before.getKind() != TypeKind.DECLARED) break;
        final var owner = asElement(before);
        final String name;
        if (owner.getKind() == ElementKind.RECORD) {
          name = step.method();
          if (
            ElementFilter.recordComponentsIn(owner.getEnclosedElements())
              .stream()
              .noneMatch(c -> c.getSimpleName().contentEquals(name))
          ) break;
        } else {
          name = PropertyNames.property(step.method());
          if (name.equals(step.method())) break;
        }
        names.add(name);
      }
      return String.join(".", names);
    }

    /** The call of one step of a {@code from} on {@code value}. */
    private String call(final ApplyWords.Step step, final String value) {
      return switch (step.kind()) {
        case INSTANCE -> value + "." + step.method() + "()";
        case STATIC -> step.owner() + "." + step.method() + "(" + value + ")";
        case BOUND -> step.owner() + "." + step.method() + "(" + value + ")";
      };
    }

    private String referred(final ApplyRules.Refer<TypeMirror> refer, final String local) {
      final var reference = links().reference(held, refer.property());
      final var resolver = serviceVariable(reference.resolver());
      final var identifier = identifier(refer, local);
      // A new object's reference is checked as a map's is: with the references of the call where
      // they are checked together, else at once, and refused naming the property it was sent as.
      return (
        local +
        " == null ? null : (" +
        name(reference.entity()) +
        ") ContainerCopy.located(" +
        identifier +
        ", __id -> ContainerCopy.resolve(" +
        resolver +
        ", " +
        name(reference.entity()) +
        ".class, __id), \"" +
        escape(sentField(refer.sent())) +
        "\")"
      );
    }

    /**
     * The identifier a reference is made by: the sent value, or the property of it carrying it,
     * refused where a value carrying it carries none.
     */
    private String identifier(final ApplyRules.Refer<TypeMirror> refer, final String local) {
      if (refer.carried() == null) return local;
      final var entity = name(links().reference(held, refer.property()).entity());
      return (
        "ContainerCopy.carried(" +
        local +
        ", " +
        local +
        "." +
        readMethod(asElement(propertyType(sent, refer.sent())), refer.carried()) +
        "(), " +
        entity +
        ".class, \"" +
        escape(sentField(refer.sent()) + "." + refer.carried()) +
        "\")"
      );
    }

    private Analysis element(final ApplyRules.Each<TypeMirror> each) {
      return elementOf(each.word());
    }

    /** The analysis of the updater the word at {@code word} names. */
    private Analysis elementOf(final int word) {
      return analysed.get(keyOf(analysis.read().words().get(word).element()));
    }

    /** A new constant matching the elements of {@code each}. */
    private String matching(final ApplyRules.Each<TypeMirror> each) {
      final var constant = pairs.matching();
      final var keys = pairs.keys;
      final var element = element(each);
      final var word = analysis.read().words().get(each.word());
      final var elementHeld = name(word.elementHeld());
      final var elementSent = name(word.elementSent());
      final var label = analysis.read().label();
      final var plan = element.plan();
      if (plan.keyHeld() != null) {
        keys.line(
          "  private static final Matching.Key<" +
            elementHeld +
            ", " +
            elementSent +
            "> " +
            constant +
            " = Matching.key("
        );
        keys.line("    \"" + escape(label) + "\",");
        keys.line("    \"" + heldPath + "." + each.property() + "\",");
        keys.line("    \"" + sentPath + "." + each.sent() + "\",");
        keys.line("    \"" + word.elementSent().getSimpleName() + "\",");
        keys.line("    \"" + word.elementHeld().getSimpleName() + "\",");
        keys.line("    \"" + plan.keyHeld() + "\",");
        keys.line("    \"" + plan.keySent() + "\",");
        keys.line("    " + element.simple() + "::heldKey,");
        keys.line("    " + element.simple() + "::key,");
        keys.line("    false");
        keys.line("  );");
      } else {
        final var mapper = label(word.element());
        keys.line(
          "  private static final Matching.Key<" +
            elementHeld +
            ", " +
            elementSent +
            "> " +
            constant +
            " = Matching.unkeyed("
        );
        keys.line("    \"" + escape(label) + "\",");
        keys.line("    \"" + heldPath + "." + each.property() + "\",");
        keys.line("    \"" + sentPath + "." + each.sent() + "\",");
        keys.line("    \"" + word.elementSent().getSimpleName() + "\",");
        keys.line("    \"" + word.elementHeld().getSimpleName() + "\",");
        // The word as written: an each, or a from(step, UPDATER) changing each element.
        final var written =
          word.reads() == null
            ? "each(" + word.written() + ", " + mapper + ")"
            : "set(" +
              word.written() +
              ").from(" +
              analysis.read().sent().getSimpleName() +
              "::" +
              word.steps().getFirst().method() +
              ", " +
              mapper +
              ")";
        keys.line("    \"" + written + "\",");
        keys.line("    \"" + mapper + "\",");
        final var props = new MirrorProps(env.getTypeUtils(), env.getElementUtils());
        final var line = new ApplyRules<>(props, new MirrorFacts(props)).matchingLine(word.elementHeld().asType());
        keys.line("    " + (line == null ? "null" : "\"" + escape(line) + "\""));
        keys.line("  );");
      }
      return constant;
    }

    /**
     * The class's adder of the collection {@code property}, as a lambda taking the owner and a
     * value, or null: a list or set of values changes through it, as the elements of an {@code
     * each} do.
     */
    private String adderOf(final String property) {
      final var members = links().membersOf(held, property);
      return members.adder() == null
        ? "null"
        : "(__o, __v) -> __o." + members.adder().getSimpleName() + "(" + elementCast(property) + "__v)";
    }

    /**
     * The class's remover of the collection {@code property}, as {@link #adderOf} writes it, or
     * null.
     */
    private String removerOf(final String property) {
      final var members = links().membersOf(held, property);
      return members.remover() == null
        ? "null"
        : "(__o, __v) -> __o." + members.remover().getSimpleName() + "(" + elementCast(property) + "__v)";
    }

    /** The cast of a value to the element type the collection {@code property} declares. */
    private String elementCast(final String property) {
      final var element = links().elementOf(held, property);
      return element == null ? "" : "(" + element + ") ";
    }

    /**
     * The empty value of {@code type} as source: a primitive's default, an empty optional, else
     * null.
     */
    private String emptyValue(final TypeMirror type) {
      return switch (type.getKind()) {
        case BOOLEAN -> "false";
        case CHAR -> "'\\0'";
        case LONG -> "0L";
        case FLOAT -> "0f";
        case DOUBLE -> "0d";
        case BYTE -> "(byte) 0";
        case SHORT -> "(short) 0";
        case INT -> "0";
        default -> switch (env.getTypeUtils().erasure(type).toString()) {
          case "java.util.Optional" -> "java.util.Optional.empty()";
          case "java.util.OptionalInt" -> "java.util.OptionalInt.empty()";
          case "java.util.OptionalLong" -> "java.util.OptionalLong.empty()";
          case "java.util.OptionalDouble" -> "java.util.OptionalDouble.empty()";
          default -> "null";
        };
      };
    }

    /** The class's adder of collection {@code each} as a method reference, or null. */
    private String adder(final ApplyRules.Each<TypeMirror> each) {
      final var members = links().membersOf(held, each.property());
      return members.adder() == null ? "null" : name(held) + "::" + members.adder().getSimpleName();
    }

    /** The class's remover of collection {@code each} as a method reference, or null. */
    private String remover(final ApplyRules.Each<TypeMirror> each) {
      final var members = links().membersOf(held, each.property());
      return members.remover() == null ? "null" : name(held) + "::" + members.remover().getSimpleName();
    }

    /** The setter of the elements' back-reference as a method reference, or null. */
    private String pointBack(final ApplyRules.Each<TypeMirror> each) {
      final var back = each.backReference();
      final var element = analysis.read().words().get(each.word()).elementHeld();
      return back == null ? "null" : name(element) + "::" + setter(back);
    }

    /** The getter of the elements' back-reference as a method reference, or null. */
    private String pointsAt(final ApplyRules.Each<TypeMirror> each) {
      final var back = each.backReference();
      final var element = analysis.read().words().get(each.word()).elementHeld();
      return back == null || !links().getterOf(element, back) ? "null" : name(element) + "::" + getter(element, back);
    }
  }

  private void writeProvider(final Analysis analysis) {
    final var read = analysis.read();
    final var provider = analysis.simple() + "Provider";
    final var held = name(read.held());
    final var sent = name(read.sent());
    final var out = new Source();
    if (!analysis.pkg().isEmpty()) out.line("package " + analysis.pkg() + ";").blank();
    out.line("import io.github.eschizoid.telescope.conversion.MapperProvider;");
    out.line("import io.github.eschizoid.telescope.conversion.Updater;");
    out.line("import java.util.List;").blank();
    out.line(
      "/** Registers {@link " +
        analysis.simple() +
        "}, the code of {@code " +
        read.label() +
        "}, so a container finds the field. */"
    );
    out.line("public final class " + provider + " implements MapperProvider {").blank();
    out.line("  /** Called by {@code ServiceLoader}. */");
    out.line("  public " + provider + "() {}").blank();
    final var readable = !read.field().getModifiers().contains(Modifier.PRIVATE);
    method(out, "Class<?>", "sourceType", sent + ".class");
    method(out, "Class<?>", "targetType", held + ".class");
    method(out, "Object", "code", analysis.simple() + ".CODE");
    method(out, "Class<?>", "declaringType", name(read.declaring()) + ".class");
    method(out, "String", "fieldName", readable ? "\"" + read.field().getSimpleName() + "\"" : "null");
    method(out, "Class<?>", "fieldType", readable ? "Updater.class" : "null");
    method(out, "boolean", "chain", "true");
    method(out, "boolean", "apply", "true");
    method(out, "List<String>", "rowKinds", "List.of(" + quoted(read.kinds()) + ")");
    final var classes = new ArrayList<String>();
    for (final var service : analysis.services()) classes.add(name(service.type()) + ".class");
    method(out, "List<Class<?>>", "services", "List.of(" + String.join(", ", classes) + ")");
    method(out, "Object", "field", readable ? name(read.declaring()) + "." + read.field().getSimpleName() : "null");
    out.line("}");
    final var qualified = (analysis.pkg().isEmpty() ? "" : analysis.pkg() + ".") + provider;
    writeFile(qualified, out.toString(), read.field());
    providers.add(qualified);
    final var elements = env.getElementUtils();
    recorder.record(
      read.declaring(),
      read.field().getSimpleName().toString(),
      elements.getBinaryName(read.sent()).toString(),
      elements.getBinaryName(read.held()).toString(),
      qualified
    );
  }

  private static void method(final Source out, final String type, final String name, final String value) {
    out.line("  @Override");
    out.line("  public " + type + " " + name + "() {");
    out.line("    return " + value + ";");
    out.line("  }").blank();
  }

  private void writeFile(final String qualified, final String text, final Element origin) {
    try {
      final var file = env.getFiler().createSourceFile(qualified, origin);
      try (final var out = new PrintWriter(file.openWriter())) {
        out.print(text);
      }
    } catch (final FilerException e) {
      error(origin, "Cannot generate " + qualified + ": that name is already taken in this compilation");
    } catch (final IOException e) {
      error(origin, "Failed to write " + qualified + ": " + e.getMessage());
    }
  }

  // ---------------------------------------------------------------- names and facts

  private String label(final VariableElement field) {
    return field.getEnclosingElement().getSimpleName() + "." + field.getSimpleName();
  }

  private String params(final List<Service> services) {
    final var out = new StringBuilder();
    for (final var service : services)
      out.append(", final ").append(name(service.type())).append(' ').append(service.variable());
    return out.toString();
  }

  private static String args(final List<Service> services) {
    final var out = new StringBuilder();
    for (final var service : services) out.append(", ").append(service.variable());
    return out.toString();
  }

  /**
   * The simple names the generated classes import, which a class of the package would lose to them.
   */
  private static final Set<String> IMPORTED = Set.of(
    "ApplyChain",
    "ApplyCode",
    "MapperProvider",
    "ChainValues",
    "Changes",
    "ContainerCopy",
    "Function",
    "List",
    "Matching",
    "RefusedValueException",
    "ServiceNeeds",
    "Updater",
    "Writes"
  );

  /**
   * How the generated code names {@code type}: by its simple name in its own package and in {@code
   * java.lang}, and in full where a class it imports takes the simple name of the outermost class.
   */
  private String name(final TypeElement type) {
    final var pkg = env.getElementUtils().getPackageOf(type).getQualifiedName().toString();
    final var qualified = type.getQualifiedName().toString();
    var outer = type;
    while (outer.getEnclosingElement() instanceof TypeElement enclosing) outer = enclosing;
    if (IMPORTED.contains(outer.getSimpleName().toString())) return qualified;
    if (pkg.equals(genPkg) && !pkg.isEmpty()) return qualified.substring(pkg.length() + 1);
    if (pkg.equals("java.lang")) return qualified.substring(10);
    return qualified;
  }

  private TypeElement asElement(final TypeMirror type) {
    return (TypeElement) env.getTypeUtils().asElement(env.getTypeUtils().erasure(type));
  }

  /**
   * The read of {@code property} of {@code owner} from {@code value}: a component, or a getter
   * call.
   */
  private String read(final TypeElement owner, final String value, final String property) {
    return value + "." + readMethod(owner, property) + "()";
  }

  private String readMethod(final TypeElement owner, final String property) {
    return owner.getKind() == ElementKind.RECORD ? property : getter(owner, property);
  }

  private String getter(final TypeElement owner, final String property) {
    final var cap = capitalized(property);
    for (final var method : ElementFilter.methodsIn(env.getElementUtils().getAllMembers(owner))) {
      if (method.getParameters().isEmpty() && method.getSimpleName().contentEquals("is" + cap)) return "is" + cap;
    }
    return "get" + cap;
  }

  private static String setter(final String property) {
    return "set" + capitalized(property);
  }

  private boolean hasSetter(final TypeElement owner, final String property) {
    return new MirrorFacts(new MirrorProps(env.getTypeUtils(), env.getElementUtils())).setter(owner.asType(), property);
  }

  private TypeMirror propertyType(final TypeElement owner, final String property) {
    for (final var each : new MirrorProps(env.getTypeUtils(), env.getElementUtils()).properties(owner.asType())) {
      if (each.name().equals(property)) return each.member();
    }
    return env.getTypeUtils().getNoType(TypeKind.NONE);
  }

  private MirrorLinks links() {
    return new MirrorLinks(
      env.getElementUtils(),
      env.getTypeUtils(),
      new MirrorProps(env.getTypeUtils(), env.getElementUtils())
    );
  }

  /** The field a refused value names for {@code sentPath}, the path less the sent class's name. */
  private static String field(final String sentPath) {
    final var dot = sentPath.indexOf('.');
    return dot < 0 ? sentPath : sentPath.substring(dot + 1);
  }

  private static String capitalized(final String text) {
    return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
  }

  private static String decapitalized(final String text) {
    return text.isEmpty() ? text : Character.toLowerCase(text.charAt(0)) + text.substring(1);
  }

  private static String article(final String type) {
    return ("aeiou".indexOf(Character.toLowerCase(type.charAt(0))) >= 0 ? "an {@code " : "a {@code ") + type + "}";
  }

  private static String quoted(final List<String> values) {
    final var out = new ArrayList<String>();
    for (final var value : values) out.add("\"" + escape(value) + "\"");
    return String.join(", ", out);
  }

  private static String escape(final String text) {
    return text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
  }

  private void error(final Element on, final String message) {
    env.getMessager().printMessage(Diagnostic.Kind.ERROR, message, on);
  }

  private void warn(final Element on, final String message) {
    env.getMessager().printMessage(Diagnostic.Kind.WARNING, message, on);
  }

  /** What the compile-time world knows of a held class, as the runtime path's facts answer. */
  private final class MirrorFacts implements ApplyRules.Facts<TypeMirror> {

    private final MirrorProps props;

    MirrorFacts(final MirrorProps props) {
      this.props = props;
    }

    @Override
    public boolean setter(final TypeMirror owner, final String property) {
      final var type = asElement(owner);
      if (type.getKind() == ElementKind.RECORD) return false;
      TypeMirror read = null;
      for (final var each : props.properties(type.asType())) if (each.name().equals(property)) read = each.member();
      if (read == null) return false;
      final var types = env.getTypeUtils();
      for (final var method : ElementFilter.methodsIn(env.getElementUtils().getAllMembers(type))) {
        if (
          method.getModifiers().contains(Modifier.PUBLIC) &&
          !method.getModifiers().contains(Modifier.STATIC) &&
          method.getParameters().size() == 1 &&
          method.getSimpleName().contentEquals("set" + capitalized(property)) &&
          types.isAssignable(
            read,
            ((ExecutableType) types.asMemberOf((DeclaredType) type.asType(), method)).getParameterTypes().getFirst()
          )
        ) {
          return true;
        }
      }
      return false;
    }

    @Override
    public boolean ownEquals(final TypeMirror type) {
      if (type.getKind().isPrimitive()) return true;
      if (type.getKind() != TypeKind.DECLARED) return false;
      final var element = (TypeElement) ((DeclaredType) type).asElement();
      for (final var member : ElementFilter.methodsIn(env.getElementUtils().getAllMembers(element))) {
        if (
          member.getSimpleName().contentEquals("equals") &&
          member.getParameters().size() == 1 &&
          member.getParameters().getFirst().asType().toString().equals("java.lang.Object") &&
          !((TypeElement) member.getEnclosingElement()).getQualifiedName().contentEquals("java.lang.Object")
        ) return true;
      }
      return false;
    }

    @Override
    public boolean buildable(final TypeMirror owner) {
      final var type = asElement(owner);
      if (type.getModifiers().contains(Modifier.ABSTRACT) || type.getKind() != ElementKind.CLASS) return false;
      for (final ExecutableElement ctor : ElementFilter.constructorsIn(type.getEnclosedElements())) {
        if (ctor.getParameters().isEmpty() && !ctor.getModifiers().contains(Modifier.PRIVATE)) return true;
      }
      return false;
    }

    @Override
    public boolean generated(final TypeMirror owner, final String property) {
      return links().generated(asElement(owner)).contains(property);
    }

    @Override
    public boolean version(final TypeMirror owner, final String property) {
      return links().versionNamed(asElement(owner), property);
    }

    @Override
    public EntityFacts.Reference<TypeMirror> reference(final TypeMirror owner, final String property) {
      final var reference = links().reference(asElement(owner), property);
      return reference == null
        ? null
        : new EntityFacts.Reference<>(reference.entity().asType(), reference.identifier(), reference.identifierType());
    }

    @Override
    public String mappedBy(final TypeMirror owner, final String collection) {
      return links().backReference(asElement(owner), collection);
    }

    @Override
    public String accessor(final TypeMirror owner, final String property) {
      final var type = asElement(owner);
      return type.getKind() == ElementKind.RECORD ? property : getter(type, property);
    }

    @Override
    public boolean setterTakes(final TypeMirror element, final String property, final TypeMirror owner) {
      return links().setterTakes(asElement(element), property, asElement(owner));
    }

    @Override
    public boolean adder(final TypeMirror owner, final String collection) {
      return links().membersOf(asElement(owner), collection).adder() != null;
    }

    @Override
    public boolean remover(final TypeMirror owner, final String collection) {
      return links().membersOf(asElement(owner), collection).remover() != null;
    }
  }

  /** Lines of source, two spaces to a level. */
  private static final class Source {

    private final StringBuilder text = new StringBuilder();

    Source line(final String line) {
      text.append(line).append('\n');
      return this;
    }

    Source raw(final String raw) {
      text.append(raw);
      return this;
    }

    Source blank() {
      text.append('\n');
      return this;
    }

    int length() {
      return text.length();
    }

    @Override
    public String toString() {
      return text.toString();
    }
  }
}
