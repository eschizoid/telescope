package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.Telescope.Accessor;
import io.github.eschizoid.telescope.conversion.Checks;
import io.github.eschizoid.telescope.conversion.ContainerCopy;
import io.github.eschizoid.telescope.conversion.Explanation;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.internal.LambdaIntrospection;
import io.github.eschizoid.telescope.internal.NativeImage;
import io.github.eschizoid.telescope.internal.pairing.ApplyRules;
import io.github.eschizoid.telescope.internal.pairing.ChainRules;
import io.github.eschizoid.telescope.internal.pairing.ChainWording;
import io.github.eschizoid.telescope.internal.pairing.PairDecision;
import io.github.eschizoid.telescope.internal.pairing.PairWalk;
import io.github.eschizoid.telescope.internal.pairing.PairingRules;
import io.github.eschizoid.telescope.internal.pairing.Property;
import io.github.eschizoid.telescope.internal.pairing.PropertyNames;
import io.github.eschizoid.telescope.internal.pairing.ReadsAll;
import io.github.eschizoid.telescope.internal.pairing.ReflectionProps;
import java.io.Serializable;
import java.lang.invoke.MethodType;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * What {@code explain()} says of a mapper of {@link MapChain} and an updater of {@link ApplyChain}:
 * one line for each property of what it makes or changes, in the order its class declares them,
 * keyed by the property, each the word as written, or {@code by name} and the conversion, with an
 * object mapped by name shown property by property below its line and a mapper a word names below
 * that word. The generated path and the runtime path both ask the chain for its words, so both say
 * the same but for how the mapper runs.
 */
final class Explaining {

  private Explaining() {}

  /**
   * How a mapper runs, as the first line of what it says ends: {@code generated code, } and the
   * class, or {@code at run time: } and why.
   */
  record Runs(boolean generated, String text) {
    static Runs generated(final String className) {
      return new Runs(true, "generated code, " + className);
    }

    static Runs runtime(final String why) {
      return new Runs(false, "at run time: " + why);
    }
  }

  private static final ReflectionProps PROPS = new ReflectionProps();
  private static final PairingRules<Type> PAIRING = new PairingRules<>(PROPS);
  private static final ChainRules<Type> CHAIN_RULES = new ChainRules<>(PROPS);
  private static final ReadsAll<Type> READS = new ReadsAll<>(PROPS);

  /** What separates a line's key from its text, and a header's parts. */
  private static final String GAP = "  ";

  /**
   * A line keyed by a property, and the blocks shown below it; a line of no key, as a case of a
   * sealed interface, shows its text alone, and what is below it two columns right. {@code head} is
   * what fills the property, as a trace names it: {@code by name}, or the head of the word, as
   * {@code set(Receipt::day)}; null for a line saying something of the whole mapper, as {@code not
   * read}, or naming a case. {@code steps} are the steps of a {@code from} filling it, as written,
   * so a trace can say which gave null; empty for any other line.
   */
  record Line(String key, String text, List<Block> below, String head, List<String> steps) {
    Line(final String key, final String text, final List<Block> below) {
      this(key, text, below, null, List.of());
    }

    Line(final String key, final String text, final List<Block> below, final String head) {
      this(key, text, below, head, List.of());
    }
  }

  /**
   * What is shown below a line, or a whole mapper: a first line where it names a mapper, a pair or
   * a case, or none where it is an object mapped by name, then its lines two columns right of that
   * first line, or at its own column where it has none. {@code raw} holds the lines of a mapper of
   * the older factories, as its report says them, in place of both. {@code pair} names the pair or
   * the mapper the block is of, so a block met again below itself, which says so alone, is walked
   * as the one above it; null where nothing meets it again.
   */
  record Block(String header, List<Line> lines, List<String> raw, String pair) {
    Block(final String header, final List<Line> lines) {
      this(header, lines, List.of(), null);
    }

    Block(final String header, final List<Line> lines, final String pair) {
      this(header, lines, List.of(), pair);
    }

    /** The block saying {@code text} alone: {@code pair}, a pair or a mapper met again below itself. */
    static Block alone(final String text, final String pair) {
      return new Block(text, List.of(), List.of(), pair);
    }
  }

  /**
   * The mappers and updaters being said, so one naming itself, at any depth, is named once, and
   * whether the outermost is bound to the services its words call, which every mapper it names is
   * bound to with it.
   */
  private static final class Context {

    private final Set<Object> named = Collections.newSetFromMap(new IdentityHashMap<>());
    private final boolean bound;

    Context(final boolean bound) {
      this.bound = bound;
    }
  }

  // ---------------------------------------------------------------- map

  /** The lines of a mapper or an updater, and the places of its source no line reads. */
  private record Said(String text, List<String> unread) {}

  /** What {@code explain()} gives: an explanation this class alone makes. */
  static final class Explained extends Explanation {

    Explained(
      final boolean generated,
      final Supplier<String> text,
      final Supplier<List<String>> unread,
      final Function<Checks.Recording, Checks.Rows> tracer
    ) {
      super(generated, text, unread, tracer);
    }
  }

  /**
   * {@code said}, asked once, the first time either part is needed, and traced by {@code tracer},
   * or by nothing where it is null.
   */
  private static Explanation explanation(
    final boolean generated,
    final Supplier<Said> said,
    final Function<Checks.Recording, Checks.Rows> tracer
  ) {
    final var once = new Supplier<Said>() {
      private volatile Said known;

      @Override
      public Said get() {
        var found = known;
        if (found == null) {
          found = said.get();
          known = found;
        }
        return found;
      }
    };
    return new Explained(generated, () -> once.get().text(), () -> once.get().unread(), tracer);
  }

  /**
   * The property of a class a word names that the owner holding it points back at itself, as
   * {@code @OneToMany(mappedBy)} on the owner's collection says: {@code owner}'s {@code collection}
   * sets {@code property} of each element it makes.
   */
  private record Back(Class<?> owner, String collection, String property) {
    /** The line of the property, saying who sets it. */
    Line line() {
      return new Line(
        property,
        "set by " + owner.getSimpleName() + "." + collection + ", to the " + owner.getSimpleName() + " holding it",
        List.of()
      );
    }
  }

  /** What the source's places no line reads come to: certain, or unseen, and by whom. */
  private record Unread(List<String> certain, List<String> unseen, List<String> readers) {
    static final Unread NONE = new Unread(List.of(), List.of(), List.of());

    /** The lines saying it: {@code not read}, and {@code not seen} with who may read those. */
    void lines(final List<Line> lines) {
      if (!certain.isEmpty()) lines.add(new Line("not read", String.join(", ", certain), List.of()));
      if (unseen.isEmpty()) return;
      final var who =
        readers.size() == 1
          ? readers.getFirst()
          : String.join(", ", readers.subList(0, readers.size() - 1)) + " or " + readers.getLast();
      lines.add(new Line("not seen", String.join(", ", unseen) + ", which " + who + " may read", List.of()));
    }
  }

  /** What {@code chain} says, {@code bound} where the copy asked is bound to its services. */
  static Explanation of(final MapChain<?, ?> chain, final boolean bound) {
    return explanation(chain.runs().generated(), () -> {
      final var context = new Context(bound);
      context.named.add(chain);
      final var unread = new ArrayList<String>();
      final var lines = new ArrayList<String>();
      lines.addAll(block(root(chain, context, unread), 0));
      final var source = chain.source().getSimpleName() + ".";
      final var places = new ArrayList<String>(unread.size());
      for (final var place : unread) places.add(place.startsWith(source) ? place.substring(source.length()) : place);
      return new Said(String.join("\n", lines), places);
    }, recording -> trace(chain, bound, recording));
  }

  /** The tree of {@code chain}'s lines, {@code unread} taking the places nothing reads. */
  private static Block root(final MapChain<?, ?> chain, final Context context, final List<String> unread) {
    return new Block(header(chain), mapLines(chain, context, unread, null), named(chain));
  }

  /** The first line of what {@code chain} says: its name, its pair and how it runs. */
  private static String header(final MapChain<?, ?> chain) {
    return chain.label() + GAP + pair(chain.source(), chain.target()) + GAP + chain.runs().text();
  }

  /**
   * The lines of {@code chain}, below its first, {@code unread} taking the places nothing reads.
   */
  private static List<Line> mapLines(
    final MapChain<?, ?> chain,
    final Context context,
    final List<String> unread,
    final Back back
  ) {
    final var source = chain.source();
    final var target = chain.target();
    if (target.isEnum() && source.isEnum()) return constantLines(chain, context);
    final var pairs = new HashSet<String>();
    pairs.add(key(source, target));
    final var lines = new ArrayList<Line>();
    if (PAIRING.decidePair(source, target, "", true) instanceof PairDecision.DispatchCases<Type>) {
      pairs.clear();
      lines.addAll(cases(source, target, pairs));
    } else {
      final var words = new LinkedHashMap<String, ChainWord>();
      final var claimed = new HashSet<String>();
      final var read = new HashSet<String>();
      for (final var word : chain.words()) {
        if (word instanceof ChainWord.Constants || word.target() == null) continue;
        final var property = property(word.target(), target);
        words.put(property, word);
        claimed.add(property);
        if (word instanceof ChainWord.Through through && through.step() != null) {
          read.add(property(through.step(), source));
        }
        if (word instanceof ChainWord.EachOf) read.add(property);
      }
      final var byName = matched(source, target, read, claimed);
      final var sourceProperties = byName(source);
      for (final var property : declared(target)) {
        final var word = words.get(property.name());
        if (word != null) {
          lines.add(
            new Line(
              property.name(),
              mapWord(word, chain, context),
              belowWord(word, target, context),
              traceHead(word, target, chain.caller()),
              steps(word, chain)
            )
          );
        } else if (byName.contains(property.name())) {
          lines.add(byNameLine(source, sourceProperties.get(property.name()), target, property, pairs));
        } else if (back != null && property.name().equals(back.property())) lines.add(back.line());
      }
    }
    final var notRead = notRead(chain);
    unread.addAll(notRead.certain());
    notRead.lines(lines);
    return lines;
  }

  /**
   * The lines of a chain mapping one enum into another: each target constant a source constant
   * becomes, in the order the target declares them, the word naming it or {@code by name}.
   */
  private static List<Line> constantLines(final MapChain<?, ?> chain, final Context context) {
    final var named = new LinkedHashMap<String, ChainWord.Constants>();
    final var words = new ArrayList<ChainRules.ConstantWord>();
    for (final var word : chain.words()) {
      if (!(word instanceof ChainWord.Constants constants)) continue;
      final var sources = new ArrayList<String>(constants.sources().size());
      for (final var each : constants.sources()) sources.add(((Enum<?>) each).name());
      named.put(((Enum<?>) constants.constant()).name(), constants);
      words.add(new ChainRules.ConstantWord(((Enum<?>) constants.constant()).name(), sources));
    }
    final var table = CHAIN_RULES.constantTable(chain.source(), words);
    final var renamed = new HashSet<String>();
    for (final var word : words) renamed.addAll(word.sources());
    final var lines = new ArrayList<Line>();
    for (final var constant : chain.target().getEnumConstants()) {
      final var name = ((Enum<?>) constant).name();
      final var word = named.get(name);
      // The source constant of the target's name becomes it too, unless a word sends it elsewhere.
      final var byName = name.equals(table.get(name)) && !renamed.contains(name);
      if (word != null) {
        final var also = byName ? ", and " + chain.source().getSimpleName() + "." + name + " by name" : "";
        lines.add(new Line(name, mapWord(word, chain, context) + also, List.of()));
      } else if (table.containsValue(name)) lines.add(new Line(name, "by name", List.of()));
    }
    return lines;
  }

  /**
   * The source places {@code chain} leaves unread, each as {@code Order.internalNote}: on a {@code
   * mapAll}, those its {@code except} names, certainly; on a plain {@code map}, those no word and
   * no pair of one name reads, certainly where every read is seen, and otherwise unseen, beside the
   * methods handed the whole source and the lambdas whose reads nobody sees. The processor sees a
   * lambda's reads, which the running program cannot.
   */
  private static Unread notRead(final MapChain<?, ?> chain) {
    if (chain.source().isEnum() || chain.target().isEnum()) return Unread.NONE;
    final List<String> places;
    final var readers = new ArrayList<String>();
    final var generated = chain.generatedUnread();
    if (generated != null) {
      places = generated;
      readers.addAll(chain.generatedUnseen());
    } else {
      try {
        final var lambdas = new boolean[1];
        final var reads = chain.reads(lambdas);
        places = READS.unread(chain.source(), reads, chain.readsAll() ? chain.exceptNamed() : List.of());
        readers.addAll(reads.blind());
        if (lambdas[0]) readers.add("a lambda");
      } catch (final RuntimeException unreadable) {
        // A shape the walk cannot read says nothing of what is unread, rather than stop explain().
        return Unread.NONE;
      }
    }
    if (chain.readsAll() || readers.isEmpty()) return new Unread(places, List.of(), List.of());
    return new Unread(List.of(), places, readers);
  }

  /**
   * The text of {@code word} of {@code chain}, as written, a lambda's as the generated code holds
   * it.
   */
  private static String mapWord(final ChainWord word, final MapChain<?, ?> chain, final Context context) {
    if (word instanceof ChainWord.FromSource from && from.steps().stream().anyMatch(LambdaIntrospection::isLambda)) {
      final var steps = new ArrayList<String>(from.steps().size());
      for (var i = 0; i < from.steps().size(); i++) {
        final var step = from.steps().get(i);
        final var text = LambdaIntrospection.isLambda(step) ? chain.lambdaText(from, i) : null;
        steps.add(text != null ? text : reference(step, chain.caller()));
      }
      return (
        head(word, chain.target()) +
        ".from(" +
        String.join(", ", steps) +
        ")" +
        orElse(from.orElse(), chain.caller(), given(chain, word))
      );
    }
    return text(word, chain.target(), chain.source(), chain.caller(), context.bound, given(chain, word));
  }

  /**
   * What the generated code of {@code chain} holds of the value {@code word}'s {@code to} or {@code
   * orElse} was given, as the source writes it, or null.
   */
  private static String given(final MapChain<?, ?> chain, final ChainWord word) {
    if (word.target() == null) return null;
    final var accessor = LambdaIntrospection.methodNameOf(word.target());
    return chain.valueText((word instanceof ChainWord.Fixed ? "to:" : "orElse:") + accessor);
  }

  // ---------------------------------------------------------------- apply

  /** What {@code chain} says. */
  static Explanation of(final ApplyChain<?, ?> chain) {
    return explanation(chain.built().runs().generated(), () -> {
      final var context = new Context(chain.values() != null);
      context.named.add(chain);
      final var unread = new ArrayList<String>();
      final var lines = new ArrayList<String>();
      lines.addAll(block(new Block(header(chain), applyLines(chain, context, unread, null)), 0));
      return new Said(String.join("\n", lines), unread);
    }, null);
  }

  /** The first line of what {@code chain} says: its name, its pair and how it runs. */
  private static String header(final ApplyChain<?, ?> chain) {
    final var built = chain.built();
    return built.name() + GAP + pair(chain.sourceClass(), chain.targetClass()) + GAP + built.runs().text();
  }

  /** The lines of {@code chain}, below its first, {@code unread} taking what its except names. */
  private static List<Line> applyLines(
    final ApplyChain<?, ?> chain,
    final Context context,
    final List<String> unread,
    final Back back
  ) {
    final var plan = chain.plan();
    final var pairs = new HashSet<String>();
    pairs.add(plan.rules().held() + ">" + plan.rules().sent());
    final var lines = planLines(plan.rules(), plan, chain, context, pairs, back);
    final var excepted = new ArrayList<String>();
    for (final var word : chain.words()) {
      if (!(word instanceof ChainWord.Except except)) continue;
      for (final var accessor : except.properties()) {
        final Class<?> owner = LambdaIntrospection.receiverClassOf(accessor);
        final var property = Applying.propertyOf(accessor, owner);
        excepted.add(owner.getSimpleName() + "." + property);
        unread.add(owner == chain.sourceClass() ? property : owner.getSimpleName() + "." + property);
      }
    }
    if (!excepted.isEmpty()) {
      final var at =
        lines.size() > 0 && lines.getLast().key().equals("never written") ? lines.size() - 1 : lines.size();
      lines.add(at, new Line("not read", String.join(", ", excepted), List.of()));
    }
    return lines;
  }

  /**
   * The lines of {@code steps}, the plan of one pair of {@code chain}'s: each held property a step
   * writes, or at the chain's own pair a {@code protect} names, its {@code matching} key, or the
   * back-reference {@code back} names, which an owner naming the chain sets; then those nothing
   * writes. {@code back} is null below the chain's own pair, and where no owner names it.
   */
  private static List<Line> planLines(
    final ApplyRules.Plan<Type> steps,
    final Applying.Plan plan,
    final ApplyChain<?, ?> chain,
    final Context context,
    final Set<String> pairs,
    final Back back
  ) {
    final var top = steps == plan.rules();
    final var held = (Class<?>) PROPS.erasure(steps.held());
    final var sent = (Class<?>) PROPS.erasure(steps.sent());
    final var byProperty = new HashMap<String, ApplyRules.Step<Type>>();
    for (final var step : steps.steps()) byProperty.put(step.property(), step);
    final var protects = new HashMap<String, String>();
    ChainWord.Matching matching = null;
    for (final var word : chain.words()) {
      if (word instanceof ChainWord.Matching keyed) matching = keyed;
      if (!top || !(word instanceof ChainWord.Protect protect)) continue;
      for (final var accessor : protect.properties()) {
        protects.put(
          Applying.propertyOf(accessor, held),
          "protect(" + held.getSimpleName() + "::" + ApplyChain.nameOf(accessor) + ")"
        );
      }
    }
    final var lines = new ArrayList<Line>();
    final var never = new ArrayList<String>();
    final var sentProperties = byName(sent);
    for (final var property : declared(held)) {
      final var name = property.name();
      final var step = byProperty.get(name);
      if (step != null) {
        lines.add(stepLine(step, property, sentProperties, held, steps, plan, chain, matching, context, pairs));
      } else if (protects.containsKey(name)) {
        lines.add(new Line(name, protects.get(name), List.of()));
      } else if (top && matching != null && name.equals(steps.keyHeld())) {
        // A key no change writes, as a generated identifier, still finds the element.
        lines.add(new Line(name, matchingText(matching, held, sent), List.of()));
      } else if (top && back != null && name.equals(back.property())) lines.add(back.line());
      else never.add(name);
    }
    if (!never.isEmpty()) lines.add(new Line("never written", String.join(", ", never), List.of()));
    return lines;
  }

  /** The line of {@code step}, writing held property {@code property} of {@code held}. */
  private static Line stepLine(
    final ApplyRules.Step<Type> step,
    final Property<Type> property,
    final Map<String, Property<Type>> sentProperties,
    final Class<?> held,
    final ApplyRules.Plan<Type> steps,
    final Applying.Plan plan,
    final ApplyChain<?, ?> chain,
    final ChainWord.Matching matching,
    final Context context,
    final Set<String> pairs
  ) {
    final var name = property.name();
    final var sent = (Class<?>) PROPS.erasure(steps.sent());
    return switch (step) {
      case ApplyRules.Copy<Type> copy -> new Line(
        name,
        copy.key() && matching != null
          ? matchingText(matching, held, sent)
          : "by name" + converted(sentProperties.get(copy.sent()), property),
        List.of()
      );
      case ApplyRules.Nested<Type> nested -> new Line(
        name,
        "by name" + converted(sentProperties.get(nested.sent()), property),
        nestedPlan(nested.pair(), steps, plan, chain, context, pairs)
      );
      case ApplyRules.Values<Type> values -> new Line(
        name,
        "by name" + converted(sentProperties.get(values.sent()), property),
        List.of()
      );
      case ApplyRules.Entries<Type> entries -> new Line(
        name,
        "by name" + converted(sentProperties.get(entries.sent()), property),
        nestedPlan(entries.pair(), steps, plan, chain, context, pairs)
      );
      case ApplyRules.Refer<Type> refer -> new Line(name, referText(held, refer, context.bound), List.of());
      case ApplyRules.Worded<Type> worded -> {
        final var word = plan.words().get(worded.word());
        final var text = text(word, held, sent, chain.caller(), context.bound, null);
        yield new Line(
          name,
          worded.key() && matching != null ? matchingText(matching, held, sent) + ", " + text : text,
          belowWord(word, held, context)
        );
      }
      case ApplyRules.Defaulted<Type> defaulted -> stepLine(
        defaulted.otherwise(),
        property,
        sentProperties,
        held,
        steps,
        plan,
        chain,
        matching,
        context,
        pairs
      );
      case ApplyRules.Each<Type> each -> eachLine(name, plan.words().get(each.word()), held, sent, chain, context);
      case ApplyRules.EachValue<Type> each -> eachLine(name, plan.words().get(each.word()), held, sent, chain, context);
    };
  }

  /**
   * The text of {@code refer}, a reference to an entity written into a property of {@code held}:
   * what it refers to and by which identifier, the service it is made through, and whether one is
   * bound, as {@code by name, a reference to Product by id through EntityManager, no EntityManager
   * bound}.
   */
  private static String referText(final Class<?> held, final ApplyRules.Refer<Type> refer, final boolean bound) {
    final var resolver = ContainerCopy.reference(held, refer.property()).resolver().getSimpleName();
    return (
      "by name, a reference to " +
      PROPS.simpleName(refer.reference().entity()) +
      " by " +
      refer.reference().identifier() +
      " through " +
      resolver +
      ", " +
      (bound ? "" : "no ") +
      resolver +
      " bound"
    );
  }

  /** The line of the {@code each} {@code word} writing held property {@code name}. */
  private static Line eachLine(
    final String name,
    final ChainWord word,
    final Class<?> held,
    final Class<?> sent,
    final ApplyChain<?, ?> chain,
    final Context context
  ) {
    return new Line(name, text(word, held, sent, chain.caller(), context.bound, null), belowWord(word, held, context));
  }

  /** The block of the plan of the nested pair {@code pair}, below the property writing it. */
  private static List<Block> nestedPlan(
    final String pair,
    final ApplyRules.Plan<Type> steps,
    final Applying.Plan plan,
    final ApplyChain<?, ?> chain,
    final Context context,
    final Set<String> pairs
  ) {
    final var nested = steps.pairs().get(pair);
    if (nested == null) return List.of();
    final var held = (Class<?>) PROPS.erasure(nested.held());
    final var sent = (Class<?>) PROPS.erasure(nested.sent());
    final var key = nested.held() + ">" + nested.sent();
    if (!pairs.add(key)) return List.of(Block.alone(pair(sent, held) + GAP + "as above", null));
    try {
      return List.of(new Block(null, planLines(nested, plan, chain, context, pairs, null)));
    } finally {
      pairs.remove(key);
    }
  }

  /** {@code matching(Held::key)}, and the {@code from} naming the sent key after it. */
  private static String matchingText(final ChainWord.Matching matching, final Class<?> held, final Class<?> sent) {
    return (
      "matching(" +
      held.getSimpleName() +
      "::" +
      ApplyChain.nameOf(matching.held()) +
      ")" +
      (matching.sent() == null ? "" : ".from(" + sent.getSimpleName() + "::" + ApplyChain.nameOf(matching.sent()) + ")")
    );
  }

  // ---------------------------------------------------------------- by name

  /**
   * The line of target property {@code written} of {@code target}, filled by name from {@code read}
   * of {@code source}: {@code by name}, the conversion where the two types differ, and an object
   * mapped by name shown below, property by property.
   */
  private static Line byNameLine(
    final Class<?> source,
    final Property<Type> read,
    final Class<?> target,
    final Property<Type> written,
    final Set<String> pairs
  ) {
    final var paired = PAIRING.pairedTypes(
      read.member(),
      written.member(),
      read.declared(),
      written.declared(),
      source,
      target
    );
    final var decision = PAIRING.decidePair(paired.source(), paired.target(), read.name(), true);
    final var below = new ArrayList<Block>();
    nested(decision, paired.source(), paired.target(), pairs, below);
    return new Line(written.name(), "by name" + converted(read, written), below, "by name");
  }

  /**
   * {@code , S → T} where the types of {@code read} and {@code written} read apart, else nothing.
   */
  private static String converted(final Property<Type> read, final Property<Type> written) {
    if (read == null) return "";
    final var from = typeText(read.member());
    final var to = typeText(written.member());
    // A primitive and its box hold the same value: no conversion between them is shown.
    if (from.equals(to) || boxed(read.member()).equals(boxed(written.member()))) return "";
    return ", " + from + " → " + to;
  }

  /** {@code type}, a primitive as its box. */
  private static Type boxed(final Type type) {
    return type instanceof Class<?> primitive && primitive.isPrimitive()
      ? MethodType.methodType(primitive).wrap().returnType()
      : type;
  }

  /**
   * Adds to {@code below} the lines of the pairs of objects {@code decision}, the pairing of {@code
   * source} and {@code target}, leads to: an object's properties, a sealed interface's cases, the
   * elements of a container, and an {@code Optional}'s value.
   */
  private static void nested(
    final PairDecision<Type> decision,
    final Type source,
    final Type target,
    final Set<String> pairs,
    final List<Block> below
  ) {
    switch (decision) {
      case PairDecision.RecursePair<Type> __ -> pairBelow(PROPS.rawType(source), PROPS.rawType(target), pairs, below);
      case PairDecision.DispatchCases<Type> __ -> below.add(
        new Block(null, cases(PROPS.rawType(source), PROPS.rawType(target), pairs))
      );
      case PairDecision.OptionalToNullable<Type> d -> nested(
        PAIRING.decidePair(d.elementSrc(), d.elementTgt(), "", true),
        d.elementSrc(),
        d.elementTgt(),
        pairs,
        below
      );
      case PairDecision.NullableToOptional<Type> d -> nested(
        PAIRING.decidePair(d.elementSrc(), d.elementTgt(), "", true),
        d.elementSrc(),
        d.elementTgt(),
        pairs,
        below
      );
      case PairDecision.LiftContainer<Type> d -> nested(
        PAIRING.decidePair(d.src().elementType(), d.tgt().elementType(), "", true),
        d.src().elementType(),
        d.tgt().elementType(),
        pairs,
        below
      );
      default -> {
        // A value converts whole: nothing is mapped below it.
      }
    }
  }

  /**
   * Adds to {@code below} the block of the pair of {@code source} and {@code target}, mapped by
   * name; a pair met again below itself is named once, as above.
   */
  private static void pairBelow(
    final Type source,
    final Type target,
    final Set<String> pairs,
    final List<Block> below
  ) {
    final var key = key(source, target);
    if (!pairs.add(key)) {
      below.add(Block.alone(pair(source, target) + GAP + "as above", key));
      return;
    }
    try {
      final var byName = matched(source, target, Set.of(), Set.of());
      final var sourceProperties = byName(source);
      final var lines = new ArrayList<Line>();
      for (final var property : declared(target)) {
        if (!byName.contains(property.name())) continue;
        lines.add(
          byNameLine((Class<?>) source, sourceProperties.get(property.name()), (Class<?>) target, property, pairs)
        );
      }
      below.add(new Block(null, lines, key));
    } finally {
      pairs.remove(key);
    }
  }

  /**
   * The lines of the cases of the sealed {@code source} and the cases of the sealed {@code target}
   * they become, each named, with its properties below it, mapped by name; a pair met again below
   * itself is named once, as above.
   */
  private static List<Line> cases(final Type source, final Type target, final Set<String> pairs) {
    final var key = key(source, target);
    if (!pairs.add(key)) return List.of(new Line(null, pair(source, target) + GAP + "as above", List.of()));
    try {
      if (!(CHAIN_RULES.casePairs("", source, target) instanceof List<?> cases)) return List.of();
      final var lines = new ArrayList<Line>();
      for (final var each : cases) {
        final var cased = (PairWalk.Pair<?>) each;
        final var from = (Type) cased.source();
        final var to = (Type) cased.target();
        final var below = new ArrayList<Block>();
        if (pairs.contains(key(from, to))) {
          lines.add(new Line(null, pair(from, to) + GAP + "as above", List.of()));
          continue;
        }
        pairBelow(from, to, pairs, below);
        lines.add(new Line(null, pair(from, to), below));
      }
      return lines;
    } finally {
      pairs.remove(key);
    }
  }

  /**
   * The properties of {@code target} filled by name from {@code source}: those of one name, less
   * the targets {@code claimed} and the sources {@code read} by a word of their own.
   */
  private static Set<String> matched(
    final Type source,
    final Type target,
    final Set<String> read,
    final Set<String> claimed
  ) {
    final var sources = new ArrayList<String>();
    for (final var property : PROPS.properties(source)) sources.add(property.name());
    final var targets = new ArrayList<String>();
    for (final var property : PROPS.properties(target)) targets.add(property.name());
    return new HashSet<>(PairingRules.matchFields(sources, targets, read, claimed).matched());
  }

  // ---------------------------------------------------------------- words

  /**
   * The text of {@code word}, a word filling a property of {@code target} from a {@code source}, as
   * written: method references by their class, a mapper by its field, a value given to {@code to}
   * or {@code orElse} as Java writes a string, a character or an enum constant, and by its {@code
   * toString()} otherwise.
   */
  private static String text(
    final ChainWord word,
    final Class<?> target,
    final Class<?> source,
    final Class<?> caller,
    final boolean bound,
    final String given
  ) {
    return switch (word) {
      case ChainWord.Once once -> "setOnce" +
      text(once.word(), target, source, caller, bound, given).substring("set".length());
      case ChainWord.FromSource from -> {
        final var steps = new ArrayList<String>(from.steps().size());
        for (final var step : from.steps()) steps.add(reference(step, caller));
        yield head(word, target) + ".from(" + String.join(", ", steps) + ")" + orElse(from.orElse(), caller, given);
      }
      case ChainWord.Using using -> head(word, target) +
      ".using(" +
      reference(using.method(), caller) +
      ")" +
      orElse(using.orElse(), caller, given) +
      boundText(using, bound);
      case ChainWord.Fixed fixed -> head(word, target) + ".to(" + (given != null ? given : value(fixed.value())) + ")";
      case ChainWord.Through through -> head(word, target) +
      ".from(" +
      (through.step() == null ? "" : reference(through.step(), caller) + ", ") +
      mapperName(through.mapper(), caller) +
      ")" +
      orElse(through.orElse(), caller, given);
      case ChainWord.Updating updating -> head(word, target) +
      ".from(" +
      reference(updating.step(), caller) +
      ", " +
      mapperName(updating.updater(), caller) +
      ")" +
      orElse(updating.orElse(), caller, given);
      case ChainWord.EachOf each -> "each(" +
      target.getSimpleName() +
      "::" +
      LambdaIntrospection.methodNameOf(each.target()) +
      ", " +
      mapperName(each.named(), caller) +
      ")";
      case ChainWord.EachEdit each -> "each(" +
      target.getSimpleName() +
      "::" +
      LambdaIntrospection.methodNameOf(each.target()) +
      ", " +
      mapperName(each.mapper(), caller) +
      ")";
      case ChainWord.Constants constants -> {
        final var sources = new ArrayList<String>(constants.sources().size());
        for (final var each : constants.sources()) sources.add(value(each));
        yield "set(" + value(constants.constant()) + ").from(" + String.join(", ", sources) + ")";
      }
      case ChainWord.Matching matching -> matchingText(matching, target, source);
      case ChainWord.Protect __ -> "protect";
      case ChainWord.Except __ -> "except";
    };
  }

  /**
   * What fills a property {@code word} fills, as a trace names it: {@code set(Target::accessor)},
   * or the {@code each} itself, its mapper named.
   */
  private static String traceHead(final ChainWord word, final Class<?> target, final Class<?> caller) {
    return word instanceof ChainWord.EachOf || word instanceof ChainWord.EachEdit
      ? text(word, target, null, caller, false, null)
      : head(word, target);
  }

  /**
   * {@code set(Target::accessor)}, the head of {@code word}, as a failure in it names its place.
   */
  private static String head(final ChainWord word, final Class<?> target) {
    return ChainWording.setWord(target.getSimpleName(), LambdaIntrospection.methodNameOf(word.target()));
  }

  /**
   * Whether the bean {@code using} calls is bound, as {@code , Catalog bound} or {@code , no
   * Catalog bound}: the field's own mapper is bound to none, and the copy a container injects, or
   * {@code with} makes, to one.
   */
  private static String boundText(final ChainWord.Using using, final boolean bound) {
    final var service = LambdaIntrospection.serviceOf(using.method()).service().getSimpleName();
    return ", " + (bound ? "" : "no ") + service + " bound";
  }

  /**
   * {@code .orElse(...)} for {@code given}, or nothing: a supplier as written, and a value as the
   * generated code holds its text, {@code written}, else as {@link #value} says it.
   */
  private static String orElse(final ChainWord.Default given, final Class<?> caller, final String written) {
    if (given == null) return "";
    if (given.supplier() != null) return ".orElse(" + reference(given.supplier(), caller) + ")";
    return ".orElse(" + (written != null ? written : value(given.value())) + ")";
  }

  /**
   * The method reference {@code function} as written: {@code Owner::method}, a bound receiver by
   * the constant holding it where the class starting the chain declares one, and {@code a lambda}
   * for a lambda, whose text the running program does not hold.
   */
  private static String reference(final Serializable function, final Class<?> caller) {
    if (LambdaIntrospection.isLambda(function)) return "a lambda";
    final var method = LambdaIntrospection.methodNameOf(function);
    final var receiver = LambdaIntrospection.boundReceiverOf(function);
    if (receiver != null) {
      // The constant holding the receiver is named where the class starting the chain holds it;
      // elsewhere the running program has no name for it, only its class.
      final var field = constantHolding(receiver, caller);
      return field != null ? field + "::" + method : method + " of a " + receiver.getClass().getSimpleName();
    }
    final var gives = LambdaIntrospection.givesOf(function);
    if (gives != null) return gives.name();
    return LambdaIntrospection.receiverClassOf(function).getSimpleName() + "::" + method;
  }

  /** The name of the static field of {@code caller} holding {@code value}, or null. */
  private static String constantHolding(final Object value, final Class<?> caller) {
    if (caller == null || NativeImage.IN_IMAGE) return null;
    try {
      for (final var field : caller.getDeclaredFields()) {
        if (!Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) continue;
        if (!field.canAccess(null) && !field.trySetAccessible()) continue;
        if (field.get(null) == value) return field.getName();
      }
    } catch (final IllegalAccessException | SecurityException | LinkageError e) {
      return null;
    }
    return null;
  }

  /** How a word names the mapper or updater {@code named}: by the field holding it. */
  private static String mapperName(final Object named, final Class<?> caller) {
    return switch (named) {
      case null -> "null";
      case MapChain<?, ?> chain -> chain.label();
      case ApplyChain<?, ?> chain -> chain.built().name();
      case Mapper<?, ?> mapper -> {
        final var field = constantHolding(mapper, caller);
        yield field != null
          ? caller.getSimpleName() + "." + field
          : "the mapper of " + mapper.sourceClass().getSimpleName() + " to " + mapper.targetClass().getSimpleName();
      }
      default -> String.valueOf(named);
    };
  }

  /**
   * A value given to {@code to} or {@code orElse}, as the running program may say it: a number, a
   * boolean and an enum constant as Java writes them, and anything else by its class alone, as
   * {@code a String}, since a text may be a secret the log would carry.
   */
  private static String value(final Object value) {
    return switch (value) {
      case null -> "null";
      case Number number -> String.valueOf(number);
      case Boolean flag -> String.valueOf(flag);
      case Enum<?> constant -> constant.getDeclaringClass().getSimpleName() + "." + constant.name();
      default -> "a " + value.getClass().getSimpleName();
    };
  }

  /**
   * The lines the mapper or updater a word of a chain making or changing an {@code owner} names
   * says, below that word, or none.
   */
  private static List<Block> belowWord(final ChainWord word, final Class<?> owner, final Context context) {
    return switch (word) {
      case ChainWord.Once once -> belowWord(once.word(), owner, context);
      case ChainWord.Through through -> namedLines(through.mapper(), context, null);
      case ChainWord.Updating updating -> namedLines(updating.updater(), context, null);
      case ChainWord.EachOf each -> namedLines(each.named(), context, back(owner, each.target()));
      case ChainWord.EachEdit each -> namedLines(each.mapper(), context, back(owner, each.target()));
      default -> List.of();
    };
  }

  /**
   * The back-reference the collection {@code target} of {@code owner} sets on each element it
   * makes, as its {@code mappedBy} names it, or null.
   */
  private static Back back(final Class<?> owner, final Accessor<?, ?> target) {
    final var collection = property(target, owner);
    final var property = Applying.FACTS.mappedBy(owner, collection);
    return property == null ? null : new Back(owner, collection, property);
  }

  /**
   * What {@code named}, a mapper or an updater a word names, says; {@code back} is the property an
   * owner naming it sets, or null.
   */
  private static List<Block> namedLines(final Object named, final Context context, final Back back) {
    if (named == null) return List.of();
    if (!context.named.add(named)) return List.of(
      Block.alone(mapperName(named, null) + GAP + "as above", named(named))
    );
    try {
      return switch (named) {
        case MapChain<?, ?> chain -> List.of(
          new Block(header(chain), mapLines(chain, context, new ArrayList<>(), back), named(chain))
        );
        case ApplyChain<?, ?> chain -> List.of(
          new Block(header(chain), applyLines(chain, context, new ArrayList<>(), back))
        );
        case Mapper<?, ?> mapper -> List.of(
          new Block(null, List.of(), mapper.explain().toString().lines().toList(), null)
        );
        default -> List.of();
      };
    } finally {
      context.named.remove(named);
    }
  }

  /** The name a block of {@code named}, a mapper or an updater, goes by when met again. */
  private static String named(final Object named) {
    return "named:" + mapperName(named, null);
  }

  /** The steps of {@code word}, where it is a {@code from}, as written; empty for any other. */
  private static List<String> steps(final ChainWord word, final MapChain<?, ?> chain) {
    if (!(word instanceof ChainWord.FromSource from)) return List.of();
    final var steps = new ArrayList<String>(from.steps().size());
    for (var i = 0; i < from.steps().size(); i++) {
      final var step = from.steps().get(i);
      final var text = LambdaIntrospection.isLambda(step) ? chain.lambdaText(from, i) : null;
      steps.add(text != null ? text : reference(step, chain.caller()));
    }
    return steps;
  }

  // ---------------------------------------------------------------- trace

  /** The most levels of objects within objects a trace walks into. */
  private static final int DEPTH = 5;

  /** The most elements of one container a trace walks into. */
  private static final int POSITIONS = 10;

  /**
   * What a trace of {@code chain} shows of {@code recording}: the lines {@code explain()} gives, in
   * its order and with its names, each place of what was made beside what it gave, its problem, or
   * where its null came from; an object mapped by name property by property, and a container
   * element by element.
   */
  static Checks.Rows trace(final MapChain<?, ?> chain, final boolean bound, final Checks.Recording recording) {
    final var header = chain.label() + GAP + pair(chain.source(), chain.target());
    final var rows = new ArrayList<Checks.Row>();
    if (recording.paths().isEmpty() && recording.result() == null && recording.escaped() == null) {
      rows.add(new Checks.Row(Checks.Mark.EMPTY, "", "", "null"));
      return new Checks.Rows(header, rows);
    }
    final var context = new Context(bound);
    context.named.add(chain);
    new Walk(recording, rows).block(root(chain, context, new ArrayList<>()), "", 0);
    if (chain.target().isEnum() && recording.result() != CheckPlaces.REFUSED && recording.escaped() == null) {
      rows.add(new Checks.Row(Checks.Mark.FILLED, "", "", Checks.shown(recording.result())));
    }
    if (recording.escaped() != null) rows.add(
      new Checks.Row(Checks.Mark.FAILED, "", "", thrown(recording.escaped()))
    );
    return new Checks.Rows(header, rows);
  }

  /** The walk of a trace through the tree of a chain's lines, beside what was recorded. */
  private static final class Walk {

    private final Checks.Recording recording;
    private final List<Checks.Row> rows;
    // The blocks walked into, by the pair or mapper each is of, for a block met again below itself.
    private final Map<String, List<Line>> above = new HashMap<>();
    private final Set<String> done = new HashSet<>();

    Walk(final Checks.Recording recording, final List<Checks.Row> rows) {
      this.recording = recording;
      this.rows = rows;
    }

    /** The lines of {@code block}, each place below {@code prefix}, {@code depth} levels down. */
    void block(final Block block, final String prefix, final int depth) {
      final var again = block.lines().isEmpty() && block.pair() != null ? above.get(block.pair()) : null;
      final var lines = again != null ? again : block.lines();
      final var entered = block.pair() != null && !above.containsKey(block.pair());
      if (entered) above.put(block.pair(), lines);
      try {
        for (final var line : lines) {
          if (line.key() == null) {
            for (final var below : line.below()) block(below, prefix, depth);
          } else if (line.head() == null) {
            // What the whole mapper leaves unread is said once, of the mapper traced.
            if (depth == 0) rows.add(new Checks.Row(Checks.Mark.EMPTY, line.key(), "", line.text()));
          } else place(line, prefix + line.key(), depth);
        }
      } finally {
        if (entered) above.remove(block.pair());
      }
    }

    /**
     * The place {@code path} {@code line} fills: what it gave, or, for an object the tree shows
     * below the line, each of its places, element by element of a container.
     */
    private void place(final Line line, final String path, final int depth) {
      final var nested = new ArrayList<Block>();
      for (final var below : line.below()) {
        if (!below.lines().isEmpty() || below.pair() != null && above.containsKey(below.pair())) nested.add(below);
      }
      final var elements = elements(path);
      var left = elements.size() - POSITIONS;
      for (var i = 0; i < Math.min(elements.size(), POSITIONS); i++) {
        final var element = elements.get(i);
        final var seen = recording.at(element);
        final var deeper = deeper(element);
        if (nested.isEmpty() || deeper == 0 || seen != null && seen.failed()) {
          if (seen != null && done.add(element)) rows.add(row(element, line, seen));
          if (nested.isEmpty() || deeper == 0) continue;
        }
        if (depth + 1 >= DEPTH) {
          rows.add(new Checks.Row(Checks.Mark.EMPTY, element, line.head(), "… " + deeper + " more"));
          continue;
        }
        for (final var block : nested) block(block, element + ".", depth + 1);
      }
      if (left > 0) rows.add(new Checks.Row(Checks.Mark.EMPTY, path + "[…]", line.head(), "… " + left + " more"));
    }

    /**
     * The places {@code path} stands for: itself, or each element of the container it is, as {@code
     * lines[0]} or {@code grid[0][1]}, in the order they were seen.
     */
    private List<String> elements(final String path) {
      final var found = new LinkedHashSet<String>();
      for (final var each : recording.paths()) {
        if (each.equals(path)) found.add(path);
        else if (each.startsWith(path + "[")) {
          var end = path.length();
          while (end < each.length() && each.charAt(end) == '[') {
            final var close = each.indexOf(']', end);
            if (close < 0) break;
            end = close + 1;
          }
          found.add(each.substring(0, end));
        }
      }
      final var elements = new ArrayList<String>();
      for (final var each : found) {
        var outer = false;
        for (final var other : found) outer |= other.length() > each.length() && other.startsWith(each + "[");
        // A container holding elements is shown by them, unless it failed itself.
        final var seen = recording.at(each);
        if (!outer || seen != null && seen.failed()) elements.add(each);
      }
      return elements;
    }

    /** How many places were recorded below {@code path}. */
    private int deeper(final String path) {
      var count = 0;
      for (final var each : recording.paths()) if (each.startsWith(path + ".")) count++;
      return count;
    }
  }

  /** The row of {@code path}, which {@code line} fills, beside what {@code seen} holds. */
  private static Checks.Row row(final String path, final Line line, final Checks.Seen seen) {
    final var head = line.head();
    if (seen.failed()) return new Checks.Row(Checks.Mark.FAILED, path, head, problem(seen));
    final var steps = line.steps();
    if (seen.nullStep() >= 0 && seen.nullStep() < steps.size()) {
      final var from = steps.get(seen.nullStep()) + " gave null";
      return seen.value() == null
        ? new Checks.Row(Checks.Mark.EMPTY, path, head, from)
        : new Checks.Row(Checks.Mark.FILLED, path, head, from + ", so orElse: " + Checks.shown(seen.value()));
    }
    if (!seen.given()) return new Checks.Row(Checks.Mark.FAILED, path, head, "not made");
    return seen.value() == null
      ? new Checks.Row(Checks.Mark.EMPTY, path, head, "null")
      : new Checks.Row(Checks.Mark.FILLED, path, head, Checks.shown(seen.value()));
  }

  /**
   * What {@code seen} refused, or what failed there: the value handed, then the failure, or the
   * reasons a value was refused.
   */
  private static String problem(final Checks.Seen seen) {
    final var handed = seen.handed() ? Checks.shown(seen.input()) + ": " : "";
    final var failure = seen.failure();
    if (failure != null && (seen.bug() || seen.reasons().isEmpty() || !(failure instanceof RefusedValueException))) {
      return handed + thrown(failure);
    }
    return handed + String.join("; ", seen.reasons());
  }

  /** {@code failure} as a trace shows it: its class, and its message cut as a value's text is. */
  private static String thrown(final RuntimeException failure) {
    final var message = failure.getMessage();
    return failure.getClass().getSimpleName() + (message == null ? "" : ": " + Checks.cut(message));
  }

  // ---------------------------------------------------------------- layout

  /**
   * {@code lines} as text, each indented by {@code indent}, its key padded to the widest of them
   * and its text after; what a line shows below it starts two columns right of the texts.
   */
  private static List<String> render(final List<Line> lines, final int indent) {
    var width = 0;
    for (final var line : lines) if (line.key() != null) width = Math.max(width, line.key().length());
    final var pad = " ".repeat(indent);
    final var under = " ".repeat(indent + width + GAP.length() + 2);
    final var out = new ArrayList<String>();
    for (final var line : lines) {
      if (line.key() == null) {
        out.add(pad + line.text());
        for (final var below : line.below()) out.addAll(block(below, indent + GAP.length()));
        continue;
      }
      out.add(pad + line.key() + " ".repeat(width - line.key().length()) + GAP + line.text());
      for (final var below : line.below()) out.addAll(block(below, under.length()));
    }
    return out;
  }

  /**
   * {@code block} as text, at column {@code column}: its first line there, and its lines two
   * columns right of it, or there where it has no first line.
   */
  private static List<String> block(final Block block, final int column) {
    final var pad = " ".repeat(column);
    final var out = new ArrayList<String>();
    for (final var raw : block.raw()) out.add(pad + raw);
    if (block.header() == null) {
      out.addAll(render(block.lines(), column));
      return out;
    }
    out.add(pad + block.header());
    out.addAll(render(block.lines(), column + GAP.length()));
    return out;
  }

  /** {@code Source → Target}, by simple names. */
  private static String pair(final Type source, final Type target) {
    return PROPS.simpleName(source) + " → " + PROPS.simpleName(target);
  }

  /** The key of a pair of classes, for a walk telling the pairs it is in. */
  private static String key(final Type source, final Type target) {
    return PROPS.typeName(PROPS.rawType(source)) + ">" + PROPS.typeName(PROPS.rawType(target));
  }

  /** The property {@code accessor} names on {@code owner}: a record component as written. */
  private static String property(final Accessor<?, ?> accessor, final Class<?> owner) {
    final var method = LambdaIntrospection.methodNameOf(accessor);
    return owner.isRecord() ? method : PropertyNames.property(method);
  }

  /** The properties of {@code type}, by name. */
  private static Map<String, Property<Type>> byName(final Type type) {
    final var named = new HashMap<String, Property<Type>>();
    for (final var property : PROPS.properties(type)) named.put(property.name(), property);
    return named;
  }

  /**
   * The properties of {@code type} in the order its class declares them: a record's components as
   * they are, a bean's by the fields of their names, a superclass's first, and a property with no
   * field of its name after them all.
   */
  private static List<Property<Type>> declared(final Type type) {
    final var properties = new ArrayList<>(PROPS.properties(type));
    final var raw = (Class<?>) PROPS.rawType(type);
    if (raw.isRecord()) return properties;
    final var order = new HashMap<String, Integer>();
    final var classes = new ArrayList<Class<?>>();
    for (var each = raw; each != null && each != Object.class; each = each.getSuperclass()) classes.addFirst(each);
    try {
      for (final var each : classes) {
        for (final var field : each.getDeclaredFields()) {
          if (!Modifier.isStatic(field.getModifiers())) order.putIfAbsent(field.getName(), order.size());
        }
      }
    } catch (final SecurityException | LinkageError e) {
      return properties;
    }
    properties.sort((a, b) ->
      Integer.compare(order.getOrDefault(a.name(), Integer.MAX_VALUE), order.getOrDefault(b.name(), Integer.MAX_VALUE))
    );
    return properties;
  }

  /** {@code type} as a line shows it: simple names, type arguments included. */
  private static String typeText(final Type type) {
    return switch (type) {
      case Class<?> c when c.isArray() -> typeText(c.getComponentType()) + "[]";
      case Class<?> c -> c.getSimpleName();
      case ParameterizedType p -> {
        final var arguments = new ArrayList<String>();
        for (final var argument : p.getActualTypeArguments()) arguments.add(typeText(argument));
        yield typeText(p.getRawType()) + "<" + String.join(", ", arguments) + ">";
      }
      case GenericArrayType a -> typeText(a.getGenericComponentType()) + "[]";
      case WildcardType w when w.getLowerBounds().length > 0 -> "? super " + typeText(w.getLowerBounds()[0]);
      case WildcardType w when w.getUpperBounds().length > 0 && w.getUpperBounds()[0] != Object.class -> "? extends " +
      typeText(w.getUpperBounds()[0]);
      case WildcardType __ -> "?";
      case TypeVariable<?> v -> v.getName();
      default -> type.getTypeName();
    };
  }
}
