package io.github.eschizoid.telescope.codegen;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.internal.pairing.ValueRefused;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.annotation.processing.Processor;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;

/**
 * A cell of the cross-path corpus said as a {@code map(...).to(...)} chain and run on both paths.
 *
 * <p>The cell's own description gives its declarations, its input and what it owes forward. {@link
 * ChainForm} writes the declarations again as chains; the chain is compiled once without the
 * processor, which leaves the runtime path, and once with it, whose generated mapper is called
 * directly. Both answers are held to what the cell owes, never to what the older form gives, since
 * the two forms share one engine and a defect in it would agree with itself.
 */
final class ChainColumn {

  /** The input of a cell, made from the classes of one column's compilation. */
  @FunctionalInterface
  interface Input {
    Object of(Map<String, Class<?>> classes, String prefix) throws ReflectiveOperationException;
  }

  /** How a cell renders what a conversion gave, in the words its owed value is written in. */
  @FunctionalInterface
  interface Render {
    String of(Object value, String prefix) throws ReflectiveOperationException;
  }

  /**
   * One cell: its family and name, its sources for a prefix, the root pair's simple names for a
   * prefix, its input and rendering, what it owes forward for a prefix, and whether that is a
   * refusal; with the processors its compilations also need.
   */
  record Cell(
    String family,
    String name,
    Function<String, List<JavaFileObject>> sources,
    Function<String, String> rootSource,
    Function<String, String> rootTarget,
    Input input,
    Render render,
    Function<String, String> owed,
    boolean owesRefusal,
    Supplier<List<Processor>> generators,
    List<String> options
  ) {
    String key() {
      return family + ": " + name;
    }
  }

  /** What the chain column made of a cell. */
  enum Verdict {
    /** Both paths give what the cell owes, a refusal where it owes one. */
    HELD,
    /** A path gives something else. */
    DIFFERS,
    /**
     * Both paths refuse a target property nothing fills, which the older form left at its default.
     */
    AWAITS_NULL,
    /** The cell cannot be said as a chain. */
    UNSAYABLE,
  }

  record Outcome(
    Cell cell,
    Verdict verdict,
    String generated,
    String runtime,
    String owed,
    String note,
    String chain,
    String fingerprint,
    String spoken
  ) {
    String line() {
      return (
        verdict +
        " | " +
        cell.key() +
        " | owed " +
        owed +
        " | generated " +
        generated +
        " | runtime " +
        runtime +
        (note == null ? "" : " | " + note) +
        " | chain " +
        chain +
        " | fingerprint " +
        fingerprint
      );
    }
  }

  static final String REFUSED = "refused: ";

  /** How a cell writes a failure while converting, followed by words the failure contains. */
  static final String FAILS = "fails: ";

  /**
   * What a compilation error of a chain says about the chain, by the words javac uses: the kind and
   * the reason a cell lists.
   */
  private static final List<Map.Entry<Pattern, String>> COMPILE_ERRORS = List.of(
    Map.entry(
      Pattern.compile("no suitable method found for set\\("),
      "GAP: a mapper below the chain's own pair is named only by a chain of the pair holding it, which would" +
        " have to be declared for every pair between"
    ),
    Map.entry(
      Pattern.compile("inference variable \\w+ has incompatible bounds|cannot infer type-variable"),
      "GAP: javac cannot type a step through a generic class used raw, and from takes no type witness the older" +
        " row was given"
    ),
    Map.entry(
      Pattern.compile("no suitable method found for from\\("),
      "RIGHT_REFUSAL: javac refuses a step whose parameter does not take the value, which the older row cast at" +
        " run time"
    )
  );

  /**
   * The refusal of a pair below the chain's own another mapper maps: the chain, a mapper to move
   * above it, the mapper to declare, and the words naming it in the chain.
   */
  private static final Pattern BELOW = Pattern.compile(
    "(\\w+)\\.(\\w+) cannot choose how to [^\\n]*?(\\n\\s*\\w+ {2,}declared after \\w+[^\\n]*)?\\n\\s*Write +" +
      "(Mapper<[^\\n]+?)(?: {2,}above [^\\n]*)?(?:\\n\\s*and +\\.([^\\n]+?)(?: {2,}in \\w+)?)?(?=\\n|$)"
  );

  /**
   * The refusal of a pair on a cycle: the chain, the word naming the mapper of the pair, the word
   * leaving the way back empty in that mapper, and the mapper.
   */
  private static final Pattern WAY_BACK = Pattern.compile(
    "(\\w+)\\.(\\w+) cannot choose how to [^\\n]*? does not name (?:it|them)[\\s\\S]*?\\n\\s*Write +\\.([^\\n]+?)" +
      "(?: {2,}[^\\n]*)?\\n\\s*with +\\.([^\\n]+?) {2,}in ([\\w.$]+), so it leads back[\\s\\S]*"
  );

  /** A side of a refusal naming a mapper declared after the chain, and the chain. */
  private static final Pattern MOVE_BEFORE = Pattern.compile("\\n\\s*(\\w+) {2,}declared after (\\w+)");

  /**
   * The refusal of a pair another mapper maps, which the chain does not name: the chain, and the
   * word.
   */
  private static final Pattern UNNAMED = Pattern.compile(
    "(\\w+)\\.(\\w+) cannot choose how to [^\\n]*? does not name (?:it|them)[\\s\\S]*?\\n\\s*Write +\\.([^\\n]+?)" +
      "(?: {2,}[^\\n]*)?(?=\\n|$)"
  );

  private ChainColumn() {}

  /**
   * {@code cell} said as a chain and run on both paths, its classes led by {@code generatedPrefix}
   * where the processor runs and by {@code runtimePrefix} where it does not.
   */
  static Outcome run(
    final Cell cell,
    final String generatedPrefix,
    final String runtimePrefix,
    final MethodHandles.Lookup lookup
  ) {
    var said = ChainForm.of(
      cell.sources().apply(generatedPrefix),
      cell.rootSource().apply(generatedPrefix),
      cell.rootTarget().apply(generatedPrefix)
    );
    final var owed = cell.owed().apply(generatedPrefix);
    SPOKEN.get().setLength(0);
    if (!said.said()) {
      return new Outcome(cell, Verdict.UNSAYABLE, "-", "-", owed, said.unsayable().toString(), "", "", "");
    }
    // A mapper the chain does not name below it is refused with the word naming it, which the
    // older form's nested bridge stood for: the word is added, as its author would.
    final var named = new ArrayList<String>();
    ProcessorHarness.Compilation processed = null;
    for (var round = 0; round < 6; round++) {
      final var processors = new ArrayList<Processor>(cell.generators().get());
      processors.add(new BridgeProcessor());
      processed = ProcessorHarness.compileFully(
        processors,
        cell.options(),
        said.sources().toArray(JavaFileObject[]::new)
      );
      if (processed.success()) break;
      heard(processed);
      final var below = BELOW.matcher(processed.errorMessages());
      if (below.find()) {
        // A mapper below the chain's own pair is declared before the chain and named in it, as the
        // refusal says. A cell's other mappers are fields of other classes, which nothing moves.
        if (below.group(3) != null) break;
        final var chain = below.group(1) + "." + below.group(2);
        var declared = said.declare(chain, below.group(4).strip());
        if (declared == null) break;
        named.add(below.group(4).strip());
        if (below.group(5) != null) {
          declared = declared.with(chain, "\n    ." + below.group(5).strip());
          if (declared == null) break;
          named.add(below.group(5).strip());
        }
        said = declared;
        continue;
      }
      // On a cycle the way back is left empty in the mapper of the pair the refusal names, which
      // the chain then names, that mapper moved before the chain where the refusal says so.
      final var back = wayBack(processed, said);
      if (back != null) {
        final var mapper = back.group(5).contains(".") ? back.group(5) : back.group(1) + "." + back.group(5);
        final var emptying = back.group(4).strip();
        // A property the mapper fills with a word of its own is not left empty there as well; the
        // chain names the mapper still, as the refusal's first word says.
        var next = said.writes(mapper, emptying.substring(0, emptying.indexOf(')') + 1))
          ? said
          : said.with(mapper, "\n    ." + emptying);
        if (next != null) next = next.with(back.group(1) + "." + back.group(2), "\n    ." + back.group(3).strip());
        final var move = MOVE_BEFORE.matcher(back.group());
        if (next != null && move.find()) next = next.moveBefore(back.group(1), move.group(1), move.group(2));
        if (next == null) break;
        named.add(back.group(3).strip());
        said = next;
        continue;
      }
      final var m = UNNAMED.matcher(processed.errorMessages());
      if (!m.find()) break;
      final var next = said.with(m.group(1) + "." + m.group(2), "\n    ." + m.group(3).strip());
      if (next == null) break;
      named.add(m.group(3).strip());
      said = next;
    }
    final var runtimeSaid = respell(said, generatedPrefix, runtimePrefix);
    final var plain = ProcessorHarness.compileFully(
      cell.generators().get(),
      cell.options(),
      runtimeSaid.sources().toArray(JavaFileObject[]::new)
    );
    final var note = named.isEmpty() ? null : "named " + String.join(", ", named);
    if (!plain.success()) {
      return new Outcome(
        cell,
        Verdict.UNSAYABLE,
        "-",
        "-",
        owed,
        unprefixed(compileError(firstError(plain)), runtimePrefix),
        unprefixed(said.chain(), generatedPrefix),
        fingerprint(said, generatedPrefix, owed),
        SPOKEN.get().toString()
      );
    }
    WHOLE.remove();
    final var generated = generatedAnswer(cell, processed, said, generatedPrefix, lookup);
    final var generatedWhole = processed.success() ? WHOLE.get() : wholeError(processed);
    WHOLE.remove();
    final var runtime = runtimeAnswer(cell, plain, runtimeSaid, runtimePrefix, lookup).replace(
      runtimePrefix,
      generatedPrefix
    );
    final Verdict verdict;
    String refusal = null;
    if (owed.startsWith(FAILS)) {
      // A failure while converting is the engine's, which the chain shares, so it owes the words.
      final var fragment = owed.substring(FAILS.length());
      verdict =
        generated.startsWith(REFUSED) &&
        generated.contains(fragment) &&
        runtime.startsWith(REFUSED) &&
        runtime.contains(fragment)
          ? Verdict.HELD
          : Verdict.DIFFERS;
    } else if (cell.owesRefusal()) {
      // A refusal of the older form is worded in its rows and the chain's in its words, so the
      // older words are not owed; that the chain refuses for the cell's own reason is.
      final var runtimeWhole =
        WHOLE.get() == null
          ? null
          : WHOLE.get()
              .replace(runtimePrefix, generatedPrefix)
              .replace(runtimePrefix.toUpperCase(Locale.ROOT), generatedPrefix.toUpperCase(Locale.ROOT));
      refusal = notItsOwn(
        cell,
        generated,
        runtime,
        generatedWhole,
        runtimeWhole,
        generatedPrefix,
        javacRefused(processed)
      );
      verdict = refusal == null ? Verdict.HELD : Verdict.DIFFERS;
    } else if (generated.equals(owed) && runtime.equals(owed)) {
      verdict = Verdict.HELD;
    } else if (unfilled(generated) && unfilled(runtime)) {
      verdict = Verdict.AWAITS_NULL;
    } else {
      verdict = Verdict.DIFFERS;
    }
    return new Outcome(
      cell,
      verdict,
      unprefixed(generated, generatedPrefix),
      unprefixed(runtime, generatedPrefix),
      unprefixed(owed, generatedPrefix),
      note == null && refusal == null
        ? null
        : unprefixed(String.join("; ", Stream.of(note, refusal).filter(Objects::nonNull).toList()), generatedPrefix),
      unprefixed(said.chain(), generatedPrefix),
      fingerprint(said, generatedPrefix, owed),
      SPOKEN.get().toString()
    );
  }

  /**
   * Whether the column runs on the accessor substrate a native image uses, where the runtime path
   * cannot read the fields of a class, so a chain no generated provider answers for is named by its
   * words, {@code map(Order.class).to(Receipt.class)}, where the processor names its field.
   */
  static final boolean IMAGE = System.getProperty("org.graalvm.nativeimage.imagecode") != null;

  /**
   * How a refusal names the chain it refuses, once for each chain it passes through on the way: by
   * the field holding it, {@code OrderMappers.RECEIPT: }, or by its words where no field is known;
   * or, once, before what the chain cannot do, {@code OrderMappers.RECEIPT cannot fill}.
   */
  private static final String LEAD =
    "(?:(?:[A-Za-z_$][\\w$]*\\.[A-Za-z_$][\\w$]*|(?:map|apply)\\([\\w$.]+\\.class\\)\\.to\\([\\w$.]+\\.class\\))(?:: | (?=(?:cannot|fills|does not|could not) )))+";

  private static final Pattern FIELD_LED = Pattern.compile("^" + LEAD);

  private static final Pattern LEADS = Pattern.compile(LEAD);

  /** How a value telescope cannot convert is named: {@code 'paid' got "yes", not a boolean}. */
  private static final Pattern VALUE_REFUSED = Pattern.compile(
    "^'[^']+' got |^property '[^']+' of \\S+ is fixed to |^\\S+ keeps its (?:elements|keys) in order, and |" +
      "^\\S+ declares no public constructor taking a Comparator|^[\\w$.<>]+ → [\\w$.<>]+: "
  );

  /** The exception class a refusal on conversion or on first use is led by. */
  private static final Pattern THROWN = Pattern.compile("^([A-Z][\\w$]*(?:Exception|Error|Refused)): ");

  /** The exceptions telescope refuses with; anything else thrown is not a refusal of its own. */
  private static final Set<String> OWN_EXCEPTIONS = Set.of(
    "IllegalStateException",
    "IllegalArgumentException",
    "ValueRefused",
    "ClassCastException"
  );

  /**
   * Why two refusals of a cell that owes one are not its own refusal, or null where they are: each
   * path refuses in telescope's words, led by the chain it refuses or by the engine's {@code Deep
   * map}, or as a refused value, never in javac's words or as an exception of the JDK; both paths
   * give one reason, unless {@link ChainColumnRegisters#WORDS_DIFFER} says why the two rightly
   * differ for this cell; and that reason is the text {@link ChainColumnRefusals} pins for the
   * cell, the generated path's where the two differ.
   */
  private static String notItsOwn(
    final Cell cell,
    final String generated,
    final String runtime,
    final String generatedWhole,
    final String runtimeWhole,
    final String prefix,
    final boolean javac
  ) {
    if (!generated.startsWith(REFUSED) || !runtime.startsWith(REFUSED)) return "a path converts";
    if (javac) return "javac refuses the generated mapper, in javac's words";
    for (final var answer : List.of(generated, runtime)) {
      if (!own(answer)) return "not telescope's words: " + answer;
    }
    final var differ = ChainColumnRegisters.WORDS_DIFFER.containsKey(cell.key());
    final var same = reason(generated).equals(reason(runtime));
    if (!same && !differ) return "the paths give different reasons";
    if (same && differ) return "registered as giving different reasons, yet both give one";
    // The whole text, the chain's name and every line after the first included, is what is pinned.
    // The image substrate names the chain by its words, so there only the rest has to agree.
    // A prefix is written in a field's name in capitals too, as in EN50018_EA.
    final var upper = prefix.toUpperCase(Locale.ROOT);
    final var text = generatedWhole == null ? "" : generatedWhole.replace(prefix, "$").replace(upper, "$");
    final var other = runtimeWhole == null ? "" : runtimeWhole.replace(prefix, "$").replace(upper, "$");
    if (!differ && !(IMAGE ? unled(text).equals(unled(other)) : text.equals(other))) {
      return (
        "the paths' whole texts differ: " +
        ChainColumnRefusals.oneLine(text) +
        " | " +
        ChainColumnRefusals.oneLine(other)
      );
    }
    return ChainColumnRefusals.differs(cell.key(), text);
  }

  /**
   * Whether the compilation with the processor failed on an error of javac's, not the processor's.
   */
  private static boolean javacRefused(final ProcessorHarness.Compilation processed) {
    if (processed.success()) return false;
    for (final var d : processed.diagnostics()) {
      if (d.getKind() == Diagnostic.Kind.ERROR) return !"compiler.err.proc.messager".equals(d.getCode());
    }
    return false;
  }

  /** Whether {@code answer}, a refusal, is in telescope's words. */
  private static boolean own(final String answer) {
    final var text = answer.substring(REFUSED.length());
    final var thrown = THROWN.matcher(text);
    if (!thrown.find()) {
      return FIELD_LED.matcher(text).find() || text.startsWith("Deep map") || VALUE_REFUSED.matcher(text).find();
    }
    final var kind = thrown.group(1);
    final var message = text.substring(thrown.end());
    if (!OWN_EXCEPTIONS.contains(kind)) return false;
    if (kind.equals("ValueRefused") || message.startsWith("Deep map")) return true;
    if (kind.equals("ClassCastException")) return VALUE_REFUSED.matcher(message).find();
    return FIELD_LED.matcher(message).find() || VALUE_REFUSED.matcher(message).find();
  }

  /** {@code answer}, a refusal, as its reason: no exception class and no chain leading it. */
  private static String reason(final String answer) {
    var text = answer.substring(REFUSED.length());
    final var thrown = THROWN.matcher(text);
    if (thrown.find()) text = text.substring(thrown.end());
    final var field = FIELD_LED.matcher(text);
    return field.find() ? text.substring(field.end()) : text;
  }

  /**
   * {@code text} with every chain a refusal is led by taken out, as the image substrate names them
   * otherwise.
   */
  static String unled(final String text) {
    return LEADS.matcher(text).replaceAll("");
  }

  /**
   * The whole text of every refusal telescope gave a cell's chain while the column ran it: what the
   * processor reported in each round, and what each path threw.
   */
  private static final ThreadLocal<StringBuilder> SPOKEN = ThreadLocal.withInitial(StringBuilder::new);

  /** Adds the refusals the processor reported in {@code compilation}, not javac's own errors. */
  private static void heard(final ProcessorHarness.Compilation compilation) {
    for (final var d : compilation.diagnostics()) {
      if (d.getKind() == Diagnostic.Kind.ERROR && "compiler.err.proc.messager".equals(d.getCode())) {
        SPOKEN.get().append(d.getMessage(Locale.ROOT)).append('\n');
      }
    }
  }

  /**
   * The refusal of a pair on a cycle that leaves its way back empty, matched by {@link #WAY_BACK}:
   * the one refusing the cell's own chain where there is one, since the data is converted from its
   * pair and the way back leads to it, and otherwise the first; null where none is refused so.
   */
  private static Matcher wayBack(final ProcessorHarness.Compilation processed, final ChainForm.Said said) {
    final var own = said.holder().substring(said.holder().lastIndexOf('.') + 1) + "." + said.field();
    Matcher first = null;
    for (final var error : processed.errors()) {
      final var matched = WAY_BACK.matcher(error.getMessage(Locale.ROOT) + "\n");
      if (!matched.find()) continue;
      if ((matched.group(1) + "." + matched.group(2)).equals(own)) return matched;
      if (first == null) first = matched;
    }
    return first;
  }

  /**
   * {@code text} with {@code prefix} written as {@code $}, so an answer reads alike in every cell.
   */
  private static String unprefixed(final String text, final String prefix) {
    return text.replace(prefix, "$").replace('\n', ' ');
  }

  /**
   * What a cell is as a chain, whatever its name: its sources and what it owes, with its prefix
   * written as {@code $}. Two cells of one fingerprint hold the chain column to the same thing.
   */
  private static String fingerprint(final ChainForm.Said said, final String prefix, final String owed) {
    final var all = new StringBuilder(unprefixed(owed, prefix));
    said
      .sources()
      .stream()
      .map(source -> unprefixed(ChainForm.text(source), prefix).replaceAll("\\s+", " "))
      .sorted()
      .forEach(all::append);
    return Integer.toHexString(all.toString().hashCode());
  }

  /** What {@code error}, javac's first on a chain, says the cell is. */
  private static String compileError(final String error) {
    for (final var known : COMPILE_ERRORS) if (known.getKey().matcher(error).find()) return known.getValue();
    return "GAP: the chain does not compile: " + error;
  }

  private static boolean unfilled(final String answer) {
    return answer.startsWith(REFUSED) && NOTHING_FILLS.matcher(answer).find();
  }

  /**
   * How a refusal of a target property nothing fills says so: {@code cannot fill giftNote: Order
   * has no giftNote}.
   */
  private static final Pattern NOTHING_FILLS = Pattern.compile(" cannot fill ([\\w$]+): [\\w$.]+ has no \\1\\b");

  /** {@code said} with every {@code from} prefix written as {@code to}, for the runtime column. */
  private static ChainForm.Said respell(final ChainForm.Said said, final String from, final String to) {
    final var pattern = Pattern.compile("\\b" + Pattern.quote(from) + "(?=[A-Z_])");
    final var sources = new ArrayList<JavaFileObject>();
    for (final var source : said.sources()) {
      sources.add(
        ProcessorHarness.source(
          pattern.matcher(ChainForm.binaryName(source)).replaceAll(to),
          pattern.matcher(ChainForm.text(source)).replaceAll(to)
        )
      );
    }
    return new ChainForm.Said(sources, pattern.matcher(said.holder()).replaceAll(to), said.field(), null);
  }

  private static String generatedAnswer(
    final Cell cell,
    final ProcessorHarness.Compilation processed,
    final ChainForm.Said said,
    final String prefix,
    final MethodHandles.Lookup lookup
  ) {
    if (!processed.success()) return REFUSED + firstError(processed);
    final var generatedWarnings = processed.warningsInGenerated();
    try {
      // A loader of their own, holding the provider files the processor wrote, which a generated
      // mapper of a chain with a lambda step is found through when its chain hands it the lambdas.
      final var classes = CrossPathCorpusTest.loadedApart(processed);
      final var bridge = classes.get(said.holder() + "_" + said.field());
      if (bridge == null) {
        return REFUSED + "no generated mapper " + said.holder() + "_" + said.field() + " among " + classes.keySet();
      }
      final var input = cell.input().of(classes, prefix);
      for (final var method : bridge.getMethods()) {
        if (!method.getName().equals("forward") || !Modifier.isStatic(method.getModifiers())) continue;
        if (method.getParameterCount() != 1) continue;
        final var label = said.holder().substring(said.holder().lastIndexOf('.') + 1) + "." + said.field();
        final var value = attempt(
          () -> {
            try {
              return method.invoke(null, input);
            } catch (final InvocationTargetException thrown) {
              // A refused value is worded by the chain's map, which the generated code runs
              // under.
              if (thrown.getCause() instanceof IllegalArgumentException refused) {
                final var worded = ValueRefused.worded(refused, label, method.getReturnType());
                if (worded != null) throw new InvocationTargetException(worded);
              }
              throw thrown;
            }
          },
          cell,
          prefix
        );
        return generatedWarnings.isEmpty() ? value : value + " (generated code warns: " + generatedWarnings + ")";
      }
      return REFUSED + "no static forward on " + bridge.getName();
    } catch (final ReflectiveOperationException | RuntimeException | LinkageError e) {
      return REFUSED + describe(e);
    }
  }

  @SuppressWarnings("unchecked")
  private static String runtimeAnswer(
    final Cell cell,
    final ProcessorHarness.Compilation plain,
    final ChainForm.Said said,
    final String prefix,
    final MethodHandles.Lookup lookup
  ) {
    try {
      final var classes = plain.define(lookup);
      final var input = cell.input().of(classes, prefix);
      return attempt(
        () -> ((Mapper<Object, Object>) classes.get(said.holder()).getField(said.field()).get(null)).map(input),
        cell,
        prefix
      );
    } catch (final ReflectiveOperationException | RuntimeException | LinkageError e) {
      return REFUSED + describe(e);
    }
  }

  @FunctionalInterface
  private interface Attempt {
    Object get() throws ReflectiveOperationException;
  }

  private static String attempt(final Attempt attempt, final Cell cell, final String prefix) {
    final Object value;
    try {
      value = attempt.get();
    } catch (final ReflectiveOperationException | RuntimeException | LinkageError | StackOverflowError e) {
      return REFUSED + describe(e);
    }
    try {
      return cell.render().of(value, prefix);
    } catch (final ReflectiveOperationException | RuntimeException e) {
      return "unrenderable: " + describe(e);
    }
  }

  private static String describe(final Throwable thrown) {
    Throwable cause = thrown;
    while (
      (cause instanceof InvocationTargetException || cause instanceof ExceptionInInitializerError) &&
      cause.getCause() != null
    ) {
      cause = cause.getCause();
    }
    final var message = cause.getMessage();
    if (message != null) SPOKEN.get().append(message).append('\n');
    WHOLE.set(message);
    return cause.getClass().getSimpleName() + (message == null ? "" : ": " + message.lines().findFirst().orElse(""));
  }

  /** The whole text of the last refusal {@link #describe} read, every line of it. */
  private static final ThreadLocal<String> WHOLE = new ThreadLocal<>();

  /**
   * The whole text of the first error {@code compilation} reports, or null where it reports none.
   */
  private static String wholeError(final ProcessorHarness.Compilation compilation) {
    for (final var d : compilation.diagnostics()) {
      // javac indents every line of a diagnostic after the first by two spaces of its own.
      if (d.getKind() == Diagnostic.Kind.ERROR) return d.getMessage(Locale.ROOT).replace("\n  ", "\n");
    }
    return null;
  }

  private static String firstError(final ProcessorHarness.Compilation compilation) {
    for (final var d : compilation.diagnostics()) {
      if (d.getKind() == Diagnostic.Kind.ERROR) return d.getMessage(Locale.ROOT).lines().findFirst().orElse("");
    }
    return "no error reported";
  }
}
