package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.Telescope.Accessor;
import io.github.eschizoid.telescope.conversion.Explanation;
import io.github.eschizoid.telescope.conversion.Mapper;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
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
   * A line keyed by a property, and what is shown below it; a line of no key, as a case of a sealed
   * interface, shows its text alone, and what is below it two columns right.
   */
  private record Line(String key, String text, List<String> below) {}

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

  /** {@code said}, asked once, the first time either part is needed. */
  private static Explanation explanation(final boolean generated, final Supplier<Said> said) {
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
    return Explanation.of(generated, () -> once.get().text(), () -> once.get().unread());
  }

  /** What {@code chain} says, {@code bound} where the copy asked is bound to its services. */
  static Explanation of(final MapChain<?, ?> chain, final boolean bound) {
    return explanation(chain.runs().generated(), () -> {
      final var context = new Context(bound);
      context.named.add(chain);
      final var unread = new ArrayList<String>();
      final var lines = new ArrayList<String>();
      lines.add(header(chain));
      lines.addAll(render(mapLines(chain, context, unread), 2));
      final var source = chain.source().getSimpleName() + ".";
      final var places = new ArrayList<String>(unread.size());
      for (final var place : unread) places.add(place.startsWith(source) ? place.substring(source.length()) : place);
      return new Said(String.join("\n", lines), places);
    });
  }

  /** The first line of what {@code chain} says: its name, its pair and how it runs. */
  private static String header(final MapChain<?, ?> chain) {
    return chain.label() + GAP + pair(chain.source(), chain.target()) + GAP + chain.runs().text();
  }

  /**
   * The lines of {@code chain}, below its first, {@code unread} taking the places nothing reads.
   */
  private static List<Line> mapLines(final MapChain<?, ?> chain, final Context context, final List<String> unread) {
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
          lines.add(new Line(property.name(), mapWord(word, chain, context), belowWord(word, context)));
        } else if (byName.contains(property.name())) {
          lines.add(byNameLine(source, sourceProperties.get(property.name()), target, property, pairs));
        }
      }
    }
    final var lambdas = new boolean[1];
    final var notRead = notRead(chain, lambdas);
    unread.addAll(notRead);
    if (!notRead.isEmpty()) {
      final var unless = notRead.size() == 1 ? ", unless a lambda reads it" : ", unless a lambda reads them";
      lines.add(new Line("not read", String.join(", ", notRead) + (lambdas[0] ? unless : ""), List.of()));
    }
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
    final var becomes = new HashSet<>(CHAIN_RULES.constantTable(chain.source(), words).values());
    final var lines = new ArrayList<Line>();
    for (final var constant : chain.target().getEnumConstants()) {
      final var name = ((Enum<?>) constant).name();
      final var word = named.get(name);
      if (word != null) lines.add(new Line(name, mapWord(word, chain, context), List.of()));
      else if (becomes.contains(name)) lines.add(new Line(name, "by name", List.of()));
    }
    return lines;
  }

  /**
   * The source properties {@code chain} leaves unread, each as {@code Order.internalNote}: on a
   * {@code mapAll}, those its {@code except} names; {@code lambdas} is set where a word is a
   * lambda, whose reads the chain cannot see.
   */
  private static List<String> notRead(final MapChain<?, ?> chain, final boolean[] lambdas) {
    if (chain.source().isEnum() || chain.target().isEnum()) return List.of();
    final var generated = chain.generatedUnread();
    if (generated != null) return generated;
    try {
      final var reads = chain.reads(lambdas);
      if (chain.readsAll()) {
        lambdas[0] = false;
        return READS.unread(chain.source(), reads, chain.exceptNamed());
      }
      return READS.unread(chain.source(), reads, List.of());
    } catch (final RuntimeException unreadable) {
      // A shape the walk cannot read lists nothing, rather than stop explain().
      lambdas[0] = false;
      return List.of();
    }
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
        head(word, chain.target()) + ".from(" + String.join(", ", steps) + ")" + orElse(from.orElse(), chain.caller())
      );
    }
    return text(word, chain.target(), chain.source(), chain.caller(), context.bound);
  }

  // ---------------------------------------------------------------- apply

  /** What {@code chain} says. */
  static Explanation of(final ApplyChain<?, ?> chain) {
    return explanation(chain.built().runs().generated(), () -> {
      final var context = new Context(chain.values() != null);
      context.named.add(chain);
      final var unread = new ArrayList<String>();
      final var lines = new ArrayList<String>();
      lines.add(header(chain));
      lines.addAll(render(applyLines(chain, context, unread), 2));
      return new Said(String.join("\n", lines), unread);
    });
  }

  /** The first line of what {@code chain} says: its name, its pair and how it runs. */
  private static String header(final ApplyChain<?, ?> chain) {
    final var built = chain.built();
    return built.name() + GAP + pair(chain.sourceClass(), chain.targetClass()) + GAP + built.runs().text();
  }

  /** The lines of {@code chain}, below its first, {@code unread} taking what its except names. */
  private static List<Line> applyLines(final ApplyChain<?, ?> chain, final Context context, final List<String> unread) {
    final var plan = chain.plan();
    final var pairs = new HashSet<String>();
    pairs.add(plan.rules().held() + ">" + plan.rules().sent());
    final var lines = planLines(plan.rules(), plan, chain, context, pairs, true);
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
   * writes, or at the chain's own pair ({@code top}) a {@code protect} names, then those nothing
   * writes.
   */
  private static List<Line> planLines(
    final ApplyRules.Plan<Type> steps,
    final Applying.Plan plan,
    final ApplyChain<?, ?> chain,
    final Context context,
    final Set<String> pairs,
    final boolean top
  ) {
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
      } else never.add(name);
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
      case ApplyRules.Refer<Type> refer -> new Line(
        name,
        "by name, a reference to " + PROPS.simpleName(refer.reference().entity()),
        List.of()
      );
      case ApplyRules.Worded<Type> worded -> {
        final var word = plan.words().get(worded.word());
        final var text = text(word, held, sent, chain.caller(), context.bound);
        yield new Line(
          name,
          worded.key() && matching != null ? matchingText(matching, held, sent) + ", " + text : text,
          belowWord(word, context)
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

  /** The line of the {@code each} {@code word} writing held property {@code name}. */
  private static Line eachLine(
    final String name,
    final ChainWord word,
    final Class<?> held,
    final Class<?> sent,
    final ApplyChain<?, ?> chain,
    final Context context
  ) {
    return new Line(name, text(word, held, sent, chain.caller(), context.bound), belowWord(word, context));
  }

  /** The lines of the plan of the nested pair {@code pair}, below the property writing it. */
  private static List<String> nestedPlan(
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
    if (!pairs.add(key)) return List.of(pair(sent, held) + GAP + "as above");
    try {
      return render(planLines(nested, plan, chain, context, pairs, false), 0);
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
    final var below = new ArrayList<String>();
    nested(decision, paired.source(), paired.target(), pairs, below);
    return new Line(written.name(), "by name" + converted(read, written), below);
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
    final List<String> below
  ) {
    switch (decision) {
      case PairDecision.RecursePair<Type> __ -> pairBelow(
        PROPS.rawType(source),
        PROPS.rawType(target),
        pairs,
        below,
        0
      );
      case PairDecision.DispatchCases<Type> __ -> below.addAll(
        render(cases(PROPS.rawType(source), PROPS.rawType(target), pairs), 0)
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
   * Adds to {@code below} the lines of the pair of {@code source} and {@code target}, mapped by
   * name, indented by {@code indent}; a pair met again below itself is named once, as above.
   */
  private static void pairBelow(
    final Type source,
    final Type target,
    final Set<String> pairs,
    final List<String> below,
    final int indent
  ) {
    final var key = key(source, target);
    if (!pairs.add(key)) {
      below.add(" ".repeat(indent) + pair(source, target) + GAP + "as above");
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
      below.addAll(render(lines, indent));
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
        final var below = new ArrayList<String>();
        if (pairs.contains(key(from, to))) {
          lines.add(new Line(null, pair(from, to) + GAP + "as above", List.of()));
          continue;
        }
        pairBelow(from, to, pairs, below, 0);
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
    final boolean bound
  ) {
    return switch (word) {
      case ChainWord.Once once -> "setOnce" +
      text(once.word(), target, source, caller, bound).substring("set".length());
      case ChainWord.FromSource from -> {
        final var steps = new ArrayList<String>(from.steps().size());
        for (final var step : from.steps()) steps.add(reference(step, caller));
        yield head(word, target) + ".from(" + String.join(", ", steps) + ")" + orElse(from.orElse(), caller);
      }
      case ChainWord.Using using -> head(word, target) +
      ".using(" +
      reference(using.method(), caller) +
      ")" +
      orElse(using.orElse(), caller) +
      boundText(using, bound);
      case ChainWord.Fixed fixed -> head(word, target) + ".to(" + literal(fixed.value()) + ")";
      case ChainWord.Through through -> head(word, target) +
      ".from(" +
      (through.step() == null ? "" : reference(through.step(), caller) + ", ") +
      mapperName(through.mapper(), caller) +
      ")" +
      orElse(through.orElse(), caller);
      case ChainWord.Updating updating -> head(word, target) +
      ".from(" +
      reference(updating.step(), caller) +
      ", " +
      mapperName(updating.updater(), caller) +
      ")" +
      orElse(updating.orElse(), caller);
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
        for (final var each : constants.sources()) sources.add(literal(each));
        yield "set(" + literal(constants.constant()) + ").from(" + String.join(", ", sources) + ")";
      }
      case ChainWord.Matching matching -> matchingText(matching, target, source);
      case ChainWord.Protect __ -> "protect";
      case ChainWord.Except __ -> "except";
    };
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

  /** {@code .orElse(...)} for {@code given}, or nothing. */
  private static String orElse(final ChainWord.Default given, final Class<?> caller) {
    if (given == null) return "";
    return ".orElse(" + (given.supplier() != null ? reference(given.supplier(), caller) : literal(given.value())) + ")";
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
      final var field = constantHolding(receiver, caller);
      return (field != null ? field : receiver.getClass().getSimpleName()) + "::" + method;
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
   * A value given to {@code to} or {@code orElse}, as Java writes it, else its {@code toString()}.
   */
  private static String literal(final Object value) {
    return switch (value) {
      case null -> "null";
      case String text -> quoted(text, '"');
      case Character character -> quoted(String.valueOf(character), '\'');
      case Enum<?> constant -> constant.getDeclaringClass().getSimpleName() + "." + constant.name();
      default -> String.valueOf(value);
    };
  }

  /** {@code text} between {@code quote}s, escaped as a Java literal. */
  private static String quoted(final String text, final char quote) {
    final var out = new StringBuilder().append(quote);
    for (var i = 0; i < text.length(); i++) {
      final var c = text.charAt(i);
      switch (c) {
        case '\\' -> out.append("\\\\");
        case '\n' -> out.append("\\n");
        case '\t' -> out.append("\\t");
        case '\r' -> out.append("\\r");
        default -> {
          if (c == quote) out.append('\\');
          out.append(c);
        }
      }
    }
    return out.append(quote).toString();
  }

  /** The lines the mapper or updater a word names says, below that word, or none. */
  private static List<String> belowWord(final ChainWord word, final Context context) {
    return switch (word) {
      case ChainWord.Once once -> belowWord(once.word(), context);
      case ChainWord.Through through -> namedLines(through.mapper(), context);
      case ChainWord.Updating updating -> namedLines(updating.updater(), context);
      case ChainWord.EachOf each -> namedLines(each.named(), context);
      case ChainWord.EachEdit each -> namedLines(each.mapper(), context);
      default -> List.of();
    };
  }

  /** What {@code named}, a mapper or an updater a word names, says. */
  private static List<String> namedLines(final Object named, final Context context) {
    if (named == null) return List.of();
    if (!context.named.add(named)) {
      return List.of(mapperName(named, null) + GAP + "as above");
    }
    try {
      final var lines = new ArrayList<String>();
      switch (named) {
        case MapChain<?, ?> chain -> {
          lines.add(header(chain));
          lines.addAll(render(mapLines(chain, context, new ArrayList<>()), 2));
        }
        case ApplyChain<?, ?> chain -> {
          lines.add(header(chain));
          lines.addAll(render(applyLines(chain, context, new ArrayList<>()), 2));
        }
        case Mapper<?, ?> mapper -> lines.addAll(mapper.explain().toString().lines().toList());
        default -> {
          // Nothing else is named by a word.
        }
      }
      return lines;
    } finally {
      context.named.remove(named);
    }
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
        for (final var below : line.below()) out.add(pad + GAP + below);
        continue;
      }
      out.add(pad + line.key() + " ".repeat(width - line.key().length()) + GAP + line.text());
      for (final var below : line.below()) out.add(under + below);
    }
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
