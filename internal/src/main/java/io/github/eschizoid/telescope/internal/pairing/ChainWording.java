package io.github.eschizoid.telescope.internal.pairing;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * The words a refusal of a mapper declared as a chain, {@code map(Source.class).to(Target.class)},
 * reads in: the first line names the field holding the chain, as {@code OrderMappers.RECEIPT}, and
 * says what is wrong, and the second, indented, says what to write. The runtime path and the
 * processor both refuse in these words.
 */
public final class ChainWording {

  private ChainWording() {}

  /** What a line to write holds where the reader has to choose a method, a name or a value. */
  public static final String UNKNOWN = RefusalLayout.UNKNOWN;

  /**
   * The head of the word filling property {@code accessor} of {@code target}, as {@code
   * set(Receipt::day)}: what a failure in that word names as its place, after the mapper, and what
   * {@code explain()} and {@code trace} key the word's line by.
   */
  public static String setWord(final String target, final String accessor) {
    return "set(" + target + "::" + accessor + ")";
  }

  /**
   * Where a failure of the word {@code word} of the mapper {@code field} happened, as {@code in
   * Mappers.RECEIPT, set(Receipt::day)}.
   */
  public static String place(final String field, final String word) {
    return "in " + field + ", " + word;
  }

  /**
   * A target property of {@code target} nothing fills from {@code source}, declared as {@code
   * declared}. At the chain's own pair ({@code top}) a {@code set} can fill it; below it only the
   * classes can change.
   */
  public static String unfilled(
    final String field,
    final String source,
    final String target,
    final String property,
    final String accessor,
    final String declared,
    final boolean top
  ) {
    final var layout = RefusalLayout.of(field + " cannot fill " + property + ": " + source + " has no " + property)
      .side(source, "has no " + property)
      .side(target + "." + property, declared);
    if (top) return layout
      .write(
        "." + setWord(target, accessor) + ".from(" + RefusalLayout.UNKNOWN + ")",
        "the property of " + source + " that holds it"
      )
      .write("." + setWord(target, accessor) + ".to(null)", "left empty on purpose")
      .text();
    return layout
      .write(declared + " " + property, "in " + source)
      .write("take " + property + " out of " + target, "")
      .text();
  }

  /**
   * An {@code each} of the mapper {@code field}, written {@code each}, filling a collection of
   * {@code owner} whose elements of {@code element} point back at it through {@code back}, where
   * {@code mapper}, the mapper of one element, would write {@code back} from {@code sent}'s
   * property of its name; {@code except}, where the mapper takes one, is the {@code except} naming
   * it there.
   */
  public static String backReferenceSent(
    final String field,
    final String each,
    final String mapper,
    final String owner,
    final String element,
    final String back,
    final String sent,
    final String except
  ) {
    return (
      field +
      ": " +
      each +
      " points each " +
      element +
      " at its " +
      owner +
      ", and " +
      mapper +
      " would write " +
      element +
      "." +
      back +
      " from " +
      sent +
      "." +
      back +
      "\n  Take " +
      back +
      " out of " +
      sent +
      (except == null ? "" : ", or name it in " + except + " in " + mapper)
    );
  }

  /**
   * A note: {@code source.property}, sent under the name of {@code target.property}, which the
   * persistence mapping generates, is not written; at the chain's own pair, where {@code read} is
   * the source's accessor, a {@code set} writes it.
   */
  public static String generatedNotWritten(
    final String field,
    final String source,
    final String target,
    final String property,
    final String accessor,
    final String read
  ) {
    return (
      field +
      ": " +
      source +
      "." +
      property +
      " is not written into " +
      target +
      "." +
      property +
      ", which the persistence mapping fills" +
      (read == null ? "" : "\n  set(" + target + "::" + accessor + ").from(" + source + "::" + read + ") writes it")
    );
  }

  /**
   * A note: {@code target.property}, the back-reference an {@code owner}'s collection names, stays
   * null where the chain builds a {@code target} on its own.
   */
  public static String backReferenceUnfilled(
    final String field,
    final String target,
    final String property,
    final String owner
  ) {
    return (
      field +
      ": " +
      target +
      "." +
      property +
      " stays null unless " +
      ApplyWording.article(owner) +
      "'s each adds the " +
      target
    );
  }

  /**
   * A target property nothing fills from an interface source: its name, the accessor a chain names
   * it by, and the interface's getter that reads it, or null where the interface has none.
   */
  public record InterfaceRead(String property, String accessor, String getter) {}

  /**
   * Target properties of {@code target}, {@code unread}, nothing fills from the interface {@code
   * source}, at least one of which a getter of the interface reads: a chain does not match an
   * interface's properties by name. At the chain's own pair ({@code top}) a {@code set} per
   * property fills them; below it a mapper of the two types that sets them.
   */
  public static String interfaceUnread(
    final String field,
    final String source,
    final String target,
    final List<InterfaceRead> unread,
    final boolean top
  ) {
    final var names = new ArrayList<String>();
    for (final var each : unread) names.add(target + "." + each.property());
    final var out = new StringBuilder(field)
      .append(": a mapper does not match the properties of an interface by name yet, so nothing fills ")
      .append(listed(names))
      .append(" from ")
      .append(source);
    out.append(
      top
        ? "\n  Write each of them:"
        : "\n  Declare a mapper of " + source + " to " + target + " that writes each of them, and name it here:"
    );
    for (final var each : unread) {
      out
        .append("\n    set(")
        .append(target)
        .append("::")
        .append(each.accessor())
        .append(").from(")
        .append(each.getter() == null ? "..." : source + "::" + each.getter())
        .append(")");
    }
    return out.toString();
  }

  /**
   * A case of the sealed {@code source} that no case of the sealed {@code target} has only
   * properties of.
   */
  public static String caseUnpaired(
    final String field,
    final String source,
    final String target,
    final String sourceCase
  ) {
    return (
      field +
      ": no case of " +
      target +
      " can take " +
      sourceCase +
      " of " +
      source +
      ", since each has a property " +
      sourceCase +
      " lacks" +
      "\n  Give one case of " +
      target +
      " only properties " +
      sourceCase +
      " has"
    );
  }

  /**
   * A case of the sealed {@code source} that has every property of several cases of {@code target},
   * {@code candidates}, the first of which is the one with the most properties: each of the others
   * needs a property the source case lacks.
   */
  public static String caseAmbiguous(
    final String field,
    final String source,
    final String target,
    final String sourceCase,
    final List<String> candidates
  ) {
    final var others = candidates.subList(1, candidates.size());
    return (
      field +
      ": " +
      sourceCase +
      " of " +
      source +
      " could become " +
      String.join(" or ", candidates) +
      " of " +
      target +
      ", since " +
      sourceCase +
      " has every property of each" +
      "\n  Give " +
      String.join(" and ", others) +
      " a property " +
      sourceCase +
      " lacks, so " +
      sourceCase +
      " becomes " +
      candidates.getFirst()
    );
  }

  /**
   * The refusal of the chain {@code field} between two sealed interfaces, whose case {@code
   * sourceCase} of {@code sourceRoot} becomes {@code targetCase} by name, where {@code others},
   * each a mapper of that pair with words of its own, map it too: the words would not run.
   */
  public static String caseMappedElsewhere(
    final String field,
    final String sourceCase,
    final String sourceRoot,
    final String targetCase,
    final List<String> others
  ) {
    final var named = String.join(" and ", others);
    return (
      field +
      ": " +
      field +
      " maps " +
      sourceCase +
      " of " +
      sourceRoot +
      " to " +
      targetCase +
      " by name, and " +
      named +
      " maps " +
      sourceCase +
      " too, with words " +
      field +
      " does not run\n  Write a method whose switch hands each case of " +
      sourceRoot +
      " to its own mapper, " +
      others.getFirst() +
      " for " +
      sourceCase +
      ", or take the words off " +
      named
    );
  }

  /**
   * A property {@code property} the chain {@code field} maps from {@code from} to {@code to} by
   * name, or {@code ?} where no one property is known, a pair the mappers {@code others} map too,
   * which the chain does not name. {@code words} are the words naming each mapper a field holds;
   * {@code byNameDeclaration}, where not null, declares a mapper of the pair that maps it by name,
   * which {@code byNameWord} names; {@code later} are the mappers the words name that are declared
   * after the chain, and so are not yet set when it is; {@code sides} the property on each side,
   * each a place and its declared type, or none. Where {@code wayBack} is not null, the pair is on
   * a cycle through the chain's own pair: each word comes with the word leaving the way back empty
   * in the mapper it names, and the lambda naming it where the data never leads back.
   */
  public static String otherMapper(
    final String field,
    final String property,
    final String from,
    final String to,
    final List<List<String>> sides,
    final List<String> others,
    final List<String> words,
    final String byNameDeclaration,
    final String byNameWord,
    final List<String> later,
    final WayBack wayBack
  ) {
    final var chain = field.substring(field.lastIndexOf('.') + 1);
    final var them = others.size() == 1 ? "it" : "them";
    final var head = property.equals("?")
      ? field +
        " cannot choose how to map " +
        from +
        " to " +
        to +
        ": " +
        listed(others) +
        (others.size() == 1 ? " also maps" : " also map") +
        " them, and " +
        chain +
        " does not name " +
        them
      : field +
        " cannot choose how to fill " +
        property +
        ": " +
        listed(others) +
        (others.size() == 1 ? " also maps " : " also map ") +
        from +
        " to " +
        to +
        ", and " +
        chain +
        " does not name " +
        them;
    final var layout = RefusalLayout.of(head);
    for (final var side : sides) layout.side(side.toArray(String[]::new));
    for (final var name : later)
      layout.side(name, "declared after " + chain + ": move it above, as " + chain + " holds it when declared");
    if (words.isEmpty()) return layout
      .write(".set(" + UNKNOWN + ").from(" + UNKNOWN + ", " + UNKNOWN + ")", "a mapper of " + from + " to " + to)
      .text();
    for (var i = 0; i < words.size(); i++) {
      if (wayBack == null) {
        layout.write("." + words.get(i), words.size() == 1 ? "" : "through " + others.get(i));
        continue;
      }
      layout
        .write("." + words.get(i), "")
        .with("." + wayBack.leaveEmpty(), "in " + others.get(i) + ", so it leads back no more");
      final var lambda = wayBack.lambda().apply(others.get(i));
      if (lambda != null) layout.write("." + lambda, "where the data never leads back");
    }
    if (byNameDeclaration != null) layout
      .write("." + byNameWord, "a second mapper that only matches names")
      .with(byNameDeclaration, "");
    return layout.text();
  }

  /**
   * The way back of a pair on a cycle through a chain's own pair: {@code leaveEmpty}, the word that
   * leaves it empty in a mapper of the pair, which is right for any data; and {@code lambda}, the
   * word naming a mapper, by its label, in a lambda, right where the data never leads back, or
   * giving null where there is none.
   */
  public record WayBack(String leaveEmpty, Function<String, String> lambda) {}

  /**
   * {@code message}, a refusal of the rows a chain stands for, led by the field holding it and in
   * the chain's words: a sentence naming a row or an annotation a chain does not write is left out,
   * and the chain's own words are offered instead.
   */
  public static String inChainWords(final String field, final String message) {
    return inChainWords(field, message, null);
  }

  /**
   * {@code message} in the chain's words, as {@link #inChainWords(String, String)}, where a refusal
   * of a property's two types names the classes and types {@code at} holds, or none where it is
   * null.
   */
  public static String inChainWords(final String field, final String message, final TypesAt at) {
    final var unled = BRIDGE_LEAD.matcher(message).replaceFirst("");
    final var narrowed = NARROWING.matcher(unled);
    if (narrowed.lookingAt()) return narrowing(field, narrowed.group(1), narrowed.group(2), narrowed.group(3), at);
    final var unformatted = TEXT_NEEDS_FORMAT.matcher(unled);
    if (unformatted.lookingAt()) return textNeedsFormat(
      field,
      unformatted.group(1),
      unformatted.group(2),
      unformatted.group(3),
      at
    );
    final var mismatched = SHAPES_DIFFER.matcher(unled);
    if (mismatched.lookingAt()) return noRuleConverts(
      field,
      mismatched.group(1),
      mismatched.group(2),
      mismatched.group(3),
      at
    );
    final var abstractTarget = ABSTRACT_TARGET.matcher(unled);
    if (abstractTarget.lookingAt()) return cannotMake(field, simple(abstractTarget.group(1)), "abstract");
    final var interfaceTarget = INTERFACE_TARGET.matcher(unled);
    if (interfaceTarget.lookingAt()) return cannotMake(field, simple(interfaceTarget.group(1)), "an interface");
    final var abstractNested = ABSTRACT_NESTED.matcher(unled);
    if (abstractNested.lookingAt()) return cannotMake(field, simple(abstractNested.group(1)), "abstract");
    final var unbridgedCase = UNBRIDGED_CASE.matcher(unled);
    if (unbridgedCase.lookingAt()) return caseUnconverted(
      field,
      unbridgedCase.group(1),
      simple(unbridgedCase.group(2))
    );
    final var unbuildable = NO_STRATEGY.matcher(unled);
    if (unbuildable.lookingAt()) return cannotBuild(field, simple(unbuildable.group(1)));
    final var named = named(field, unled);
    final var sentences = named.split("(?<=\\.) ");
    // A message whose first sentence names a row is not one this knows how to reword: it comes
    // through as it is, rather than losing its first line.
    if (namesARow(sentences[0])) return named;
    final var kept = new StringBuilder(sentences[0]);
    var dropped = false;
    for (var i = 1; i < sentences.length; i++) {
      if (namesARow(sentences[i])) dropped = true;
      else kept.append(' ').append(sentences[i]);
    }
    if (!dropped) return named;
    return kept + "\n  Fill the property with set(...).from(...) or set(...).using(...), or give both sides one type";
  }

  /**
   * The start of {@link PairingMessages#narrowing}: the property, the type it is read as and the
   * type it would be written as.
   */
  private static final Pattern NARROWING = Pattern.compile(
    "Component '([^']+)' would narrow (\\S+) to (\\S+), which can lose the value"
  );

  /**
   * The start of {@link PairingMessages#textNeedsFormat}: the property, the type it is read as and
   * the type it would be written as, one of them text and the other a date or time.
   */
  private static final Pattern TEXT_NEEDS_FORMAT = Pattern.compile(
    "Component '([^']+)' pairs (\\S+) with (\\S+), and text converts to and from a date or time only in a format"
  );

  /**
   * The start of the refusal of a property whose two types are of different shapes: the property,
   * the type it is read as and the type it would be written as.
   */
  private static final Pattern SHAPES_DIFFER = Pattern.compile(
    "component '([^']+)' has incompatible source/target shapes \u2014 (.+?) vs (.+?)\\. Shapes must match"
  );

  /** The start of the processor's refusal of an abstract class to build. */
  private static final Pattern ABSTRACT_TARGET = Pattern.compile(
    "@Bridge target (\\S+) is abstract, so the rebuild has no constructor to call"
  );

  /** The start of the processor's refusal of an interface to build that is not sealed. */
  private static final Pattern INTERFACE_TARGET = Pattern.compile(
    "@Bridge target (\\S+) is an interface with no permits"
  );

  /** The start of the processor's refusal of a class it finds no way to build. */
  private static final Pattern NO_STRATEGY = Pattern.compile("@Bridge: (\\S+) has no usable construction strategy");

  /** The processor's refusal of a nested pair whose target is abstract. */
  private static final Pattern ABSTRACT_NESTED = Pattern.compile(
    "@Bridge field \"\\w+\" needs a sub-bridge for (\\S+), which is abstract"
  );

  /** The processor's refusal of a case of a sealed source that has no bridge of its own. */
  private static final Pattern UNBRIDGED_CASE = Pattern.compile(
    "Subtype (\\w+) of (?:@Bridge )?sealed ([\\w.$]+)[^.]*? must itself be @Bridge-annotated"
  );

  /**
   * The case {@code caseName} of the sealed {@code sealed} the chain {@code field} converts, which
   * converts into a case of the target only by its property names, since a chain names no mapper
   * for a case.
   */
  private static String caseUnconverted(final String field, final String caseName, final String sealed) {
    return (
      field +
      ": " +
      caseName +
      ", a case of the sealed " +
      sealed +
      ", converts into a case of the target only by its property names, and a chain names no mapper" +
      " for a case\n  Convert the property holding " +
      sealed +
      " with a step, set(...).from(..., step)"
    );
  }

  /**
   * Where a property's two types met, for a refusal of them: the property {@code read} of the class
   * {@code source}, read by its method {@code reader} and declared as {@code sourceType}, written
   * as the property {@code written} of {@code target}, which the chain names by {@code writer} and
   * which is declared as {@code targetType}. {@code top} where the two classes are the chain's own,
   * so a word of it can fill the property; {@code element} where the refused types are what the two
   * containers hold.
   */
  public record TypesAt(
    String source,
    String read,
    String target,
    String written,
    String sourceType,
    String targetType,
    String reader,
    String writer,
    boolean top,
    boolean element
  ) {}

  /**
   * The refusal of the types of a property, {@code head} its first line, laid out with the sides
   * {@code at} names where it is known, and the line to write: at the chain's own pair a step in
   * {@code from}, {@code step}, or a method {@code note} describes where {@code step} is null;
   * below it, one type on both sides.
   */
  private static String typesRefused(final String head, final TypesAt at, final String step, final String note) {
    final var unknown = RefusalLayout.UNKNOWN;
    final var layout = RefusalLayout.of(head);
    if (at == null) return layout.write(".set(" + unknown + ").from(" + unknown + ", " + unknown + ")", note).text();
    layout.side(at.source() + "." + at.read(), at.sourceType()).side(at.target() + "." + at.written(), at.targetType());
    if (!at.top()) return layout.write(at.sourceType() + " " + at.written(), "in " + at.target()).text();
    final var written = step == null || at.element() ? unknown : step;
    return layout
      .write(
        "." + setWord(at.target(), at.writer()) + ".from(" + at.source() + "::" + at.reader() + ", " + written + ")",
        at.element() ? "a method of yours that makes the " + at.targetType() : note
      )
      .text();
  }

  /**
   * The property a refusal of its types names in its first line: the one written, where {@code at}
   * is known, else {@code property}, the one read, without the {@code [*]} of its elements.
   */
  private static String filledAt(final String property, final TypesAt at) {
    return at != null ? at.written() : property.replace("[*]", "");
  }

  /**
   * A property read as {@code from} and written as {@code to}, two types no built-in rule turns one
   * into the other, met where {@code at} says, or at a place not known where it is null.
   */
  public static String noRuleConverts(
    final String field,
    final String property,
    final String from,
    final String to,
    final TypesAt at
  ) {
    return typesRefused(
      field +
        " cannot fill " +
        filledAt(property, at) +
        ": nothing turns " +
        withArticle(simple(from)) +
        " into " +
        withArticle(simple(to)),
      at,
      null,
      "a method of yours that takes " + withArticle(simple(from))
    );
  }

  /**
   * The class {@code type} the chain {@code field} builds, which is {@code what}, {@code abstract}
   * or {@code an interface}, so nothing can make one.
   */
  public static String cannotMake(final String field, final String type, final String what) {
    return (
      field +
      ": " +
      type +
      " is " +
      what +
      ", so the mapper cannot make one" +
      "\n  Map to a class the mapper can build: a record, a class with a builder or a constructor taking every" +
      " field, or a class with setters" +
      (what.equals("an interface") ? "; or seal " + type + ", so each case maps to a case" : "")
    );
  }

  /**
   * The class {@code type} the chain {@code field} builds, which has no record constructor, no
   * builder, no constructor whose parameters are named after its fields and no setters.
   */
  public static String cannotBuild(final String field, final String type) {
    return (
      field +
      ": the mapper cannot build " +
      type +
      ", which has no builder, no constructor whose parameters are named after its fields, and no setters" +
      "\n  Give " +
      type +
      " one of them"
    );
  }

  /**
   * A number read as {@code from} that would be written into {@code property} as {@code to}, which
   * does not hold every value of {@code from}, met where {@code at} says, or at a place not known
   * where it is null.
   */
  public static String narrowing(
    final String field,
    final String property,
    final String from,
    final String to,
    final TypesAt at
  ) {
    final var exact = from.equals("long") && to.equals("int");
    return typesRefused(
      field +
        " cannot fill " +
        filledAt(property, at) +
        ": " +
        withArticle(simple(from)) +
        " may not fit " +
        withArticle(simple(to)),
      at,
      exact ? "Math::toIntExact" : null,
      exact ? "throws when it does not fit" : "a method that says what happens when it does not fit"
    );
  }

  /**
   * A property read as {@code from} and written as {@code to}, one of them text and the other a
   * date or time, whose text has no one format, met where {@code at} says, or at a place not known
   * where it is null.
   */
  public static String textNeedsFormat(
    final String field,
    final String property,
    final String from,
    final String to,
    final TypesAt at
  ) {
    final var head =
      field +
      " cannot fill " +
      filledAt(property, at) +
      ": " +
      withArticle(simple(from)) +
      " needs a format to become " +
      withArticle(simple(to));
    return from.equals("java.lang.String")
      ? typesRefused(head, at, null, "a method that reads your format, as " + simple(to) + "::parse")
      : typesRefused(head, at, RefusalLayout.UNKNOWN + "::format", "a DateTimeFormatter constant of yours");
  }

  /**
   * {@code name}, and each type it names, by its simple name: without its package, and a nested
   * class's binary name without the classes holding it, as a class's simple name reads.
   */
  private static String simple(final String name) {
    return name.replaceAll("\\b(?:[a-z_$][\\w$]*\\.)+", "").replaceAll("\\b(?:[A-Za-z_]\\w*\\$)+(?=[A-Za-z_])", "");
  }

  /**
   * {@code noun}, a type's simple name, led by {@code a} or {@code an} as it is said: {@code an
   * Item}, {@code a UUID}, {@code a User}, {@code an Unknown}, {@code an HTTPHeader}.
   */
  public static String withArticle(final String noun) {
    return (vowelSound(noun) ? "an " : "a ") + noun;
  }

  private static boolean vowelSound(final String noun) {
    final var first = noun.charAt(0);
    final var second = noun.length() > 1 ? noun.charAt(1) : ' ';
    // An acronym, or a name of one capital letter, is said letter by letter: an HTTPHeader, an
    // SQLDate, a UUID, a URL, an S.
    if (Character.isUpperCase(first) && (noun.length() == 1 || Character.isUpperCase(second))) {
      return "AEFHILMNORSX".indexOf(first) >= 0;
    }
    final var lower = noun.toLowerCase(Locale.ROOT);
    if (first == 'U' || first == 'u') return lower.startsWith("un") && !lower.startsWith("uni");
    if (lower.startsWith("eu") || lower.startsWith("one")) return false;
    return "aeio".indexOf(Character.toLowerCase(first)) >= 0;
  }

  /**
   * The lead the processor gives a refusal of a {@code @Bridge} pair, as {@code @Bridge A -> B: }.
   */
  private static final Pattern BRIDGE_LEAD = Pattern.compile("^(?:@Bridge [\\w$.]+ -> [\\w$.]+|Deep map): ");

  /** Whether {@code sentence} offers a row or an annotation a chain does not write. */
  private static boolean namesARow(final String sentence) {
    return (
      sentence.contains("@Bridge") ||
      sentence.contains("via(") ||
      sentence.contains("Mapping.") ||
      sentence.contains(" to(src") ||
      sentence.contains(" row")
    );
  }

  /** Two words of a chain filling one target property, declared as {@code declared}. */
  public static String filledTwice(
    final String field,
    final String target,
    final String property,
    final String declared
  ) {
    return RefusalLayout.of(field + " fills " + property + " twice")
      .side(target + "." + property, declared, "filled by two words")
      .write("one of the two", "")
      .text();
  }

  /**
   * An {@code each} filling {@code target}'s collection from a source collection of its name that
   * {@code source} lacks.
   */
  public static String eachUnread(final String field, final String source, final String target, final String property) {
    return (
      field +
      ": each fills " +
      target +
      "." +
      property +
      " from " +
      source +
      "." +
      property +
      ", which " +
      source +
      " does not have" +
      "\n  Add " +
      property +
      " to " +
      source
    );
  }

  /**
   * An {@code each} whose property {@code property} of {@code owner}, of type {@code type}, does
   * not hold what {@code mapper} {@code verb}s ({@code takes} or {@code makes}): {@code element}.
   */
  public static String eachMisfit(
    final String field,
    final String owner,
    final String property,
    final String type,
    final String verb,
    final String element
  ) {
    return eachMisfit(field, "each", owner, property, type, verb, element);
  }

  /**
   * {@code word} converting each element of {@code read}, of {@code gives}, into {@code written},
   * of {@code holds}, where the two containers are of kinds neither makes of the other, or, where
   * {@code kinds} holds, two maps of different keys.
   */
  public static String eachShapes(
    final String field,
    final String word,
    final String read,
    final String gives,
    final String written,
    final String holds,
    final boolean kinds
  ) {
    return (
      field +
      ": " +
      word +
      " converts each element of " +
      read +
      ", " +
      gives +
      ", into " +
      written +
      ", " +
      holds +
      (kinds ? ", and the two maps have keys of different types" : ", and the one container is not made of the other") +
      "\n  Give both sides " +
      (kinds ? "one key type" : "containers of one kind, or a list and a set")
    );
  }

  /**
   * {@code word} converting each element of {@code read}, of {@code gives}, into {@code written},
   * of {@code holds}, where an element is a wildcard or a type variable, of no class a mapper takes
   * or makes.
   */
  public static String eachUnnamed(
    final String field,
    final String word,
    final String read,
    final String gives,
    final String written,
    final String holds
  ) {
    return (
      field +
      ": " +
      word +
      " converts each element of " +
      read +
      ", " +
      gives +
      ", into " +
      written +
      ", " +
      holds +
      ", and an element of no class of its own is not what a mapper of one class takes or makes" +
      "\n  Give the elements of both a class"
    );
  }

  /**
   * {@code word} filling {@code place}, of {@code holds}, through a mapper of {@code taken} to
   * {@code made}, a class that gives the held class other type arguments, as {@code madeAs}.
   */
  public static String otherArguments(
    final String field,
    final String word,
    final String place,
    final String holds,
    final String taken,
    final String made,
    final String madeAs
  ) {
    return (
      field +
      ": " +
      word +
      " fills " +
      place +
      ", " +
      holds +
      ", through a mapper of " +
      taken +
      " to " +
      made +
      ", which is a " +
      madeAs +
      "\n  Name a mapper that makes " +
      holds
    );
  }

  /**
   * {@code word} converting a value of {@code gives} into {@code place}, of {@code holds}, through
   * a mapper of {@code taken} to {@code made}, whose classes do not say the type arguments {@code
   * holds} gives; {@code step} is the word calling the mapper's {@code map} in a lambda, or null
   * where the two sides' arguments differ.
   */
  public static String unvouched(
    final String field,
    final String word,
    final String place,
    final String gives,
    final String holds,
    final String taken,
    final String made,
    final String step
  ) {
    return (
      field +
      ": " +
      word +
      " converts " +
      gives +
      " into " +
      place +
      ", " +
      holds +
      ", through a mapper of " +
      taken +
      " to " +
      made +
      ", whose classes do not say the type arguments of " +
      holds +
      (step == null
        ? "\n  Give both sides the same type arguments, or name a mapper of a class that is not generic"
        : "\n  Call it in a lambda, whose result Java checks against the property: " + step)
    );
  }

  /**
   * A {@code from(step, MAPPER)} whose property {@code property} of {@code owner}, of type {@code
   * type}, is not what the mapper {@code verb}s ({@code takes} or {@code makes}): {@code element}.
   */
  public static String throughMisfit(
    final String field,
    final String owner,
    final String property,
    final String type,
    final String verb,
    final String element
  ) {
    return (
      field +
      ": from converts " +
      owner +
      "." +
      property +
      ", " +
      type +
      ", through a mapper that " +
      verb +
      " " +
      element +
      "\n  Name a mapper that " +
      verb +
      " " +
      type
    );
  }

  /**
   * As {@link #eachMisfit(String, String, String, String, String, String)}, for the word {@code
   * word} converting each element, {@code each} or {@code from}.
   */
  public static String eachMisfit(
    final String field,
    final String word,
    final String owner,
    final String property,
    final String type,
    final String verb,
    final String element
  ) {
    return (
      field +
      ": " +
      word +
      " converts " +
      owner +
      "." +
      property +
      ", " +
      type +
      ", through a mapper that " +
      verb +
      " " +
      element +
      "\n  Name a mapper that " +
      verb +
      " the elements of " +
      owner +
      "." +
      property
    );
  }

  /**
   * A {@code from} whose last step is a lambda with a typed parameter, which Java checked against
   * no property: the overload taking a lambda it checks is chosen only for one whose parameter is
   * not typed.
   */
  public static String lambdaTyped(final String field, final String word) {
    return (
      field +
      ": " +
      word +
      " ends in a lambda whose parameter is typed, so Java does not check what it gives against the" +
      " property\n  Leave the type out, as from(a -> ...), or name a method"
    );
  }

  /**
   * A {@code from} given a lambda the generated mapper cannot name the type of: it gives a private
   * class, an anonymous one, or a type only a wildcard stands for.
   */
  public static String lambdaUnreachable(final String field, final String word) {
    return (
      field +
      ": " +
      word +
      " is given a lambda taking or giving a type the generated mapper cannot name: a private class, an anonymous" +
      " one, or one only a wildcard stands for\n  Name a method of a type it can reach, or make the type public"
    );
  }

  /**
   * A {@code from} whose steps mix a lambda with other steps: a {@code from} is one lambda, or
   * method references. {@code steps} is the developer's line written as method references where the
   * processor can derive it from the lambda's body, or null.
   */
  public static String lambdaAmongSteps(final String field, final String word, final String steps) {
    return (
      field +
      ": " +
      word +
      " mixes a lambda with other steps, and a from is one lambda, or method references\n  " +
      (steps == null
        ? "Write it as one lambda from the source, as from(a -> ...), or as method references, as" +
          " from(Source::getX, X::getY), which skip a null between steps"
        : "Write it as method references, which skip a null between steps: " +
          steps +
          ", or as one lambda from the source, as from(a -> ...)")
    );
  }

  /**
   * A {@code from} given a lambda with a block body: a step is one expression, and anything longer
   * belongs in a method the chain names.
   */
  public static String lambdaBlock(final String field, final String word) {
    return (
      field +
      ": " +
      word +
      " is given a lambda with a block body, and a step of from is one expression\n  Move it to a method and" +
      " name it: from(Owner::method)"
    );
  }

  /** A function a {@code from} or {@code using} is given as a lambda. */
  public static String lambdaGiven(final String field, final String word, final String target, final String example) {
    return (
      field +
      ": " +
      word +
      " for " +
      target +
      " is given a lambda, which the generated mapper cannot call and a native image cannot read" +
      (word.equals("from") ? "\n  Write each step as a method reference: " : "\n  Write it as a method reference: ") +
      example
    );
  }

  /**
   * A word naming {@code method}, a method of {@code owner} that is no property of it: neither a
   * record component nor a {@code getX()} or {@code isX()}. {@code verb} says what the word does
   * with it, as {@code set}; {@code write} is the word with {@code …} for the property, as {@code
   * .set(Receipt::…)}. {@code properties} are those {@code owner} has, in the order a record
   * declares them where {@code declared}, else sorted here, since a bean's getters have no order
   * both paths read alike.
   */
  public static String notAProperty(
    final String field,
    final String verb,
    final String method,
    final String owner,
    final List<String> properties,
    final boolean declared,
    final String write
  ) {
    final var listed = new ArrayList<>(properties);
    if (!declared) listed.sort(null);
    final var layout = RefusalLayout.of(field + " cannot " + verb + " " + method + ": it is no property of " + owner);
    if (listed.isEmpty()) return layout.side(owner, "has no properties").text();
    return layout.side(owner, String.join(", ", listed)).write(write, "one of those").text();
  }

  /**
   * An {@code orElse(null)} for the target property {@code target} names, as {@code Receipt::shop}.
   */
  public static String orElseNull(final String field, final String target) {
    return (
      field +
      ": orElse(null) for " +
      target +
      " fills nothing, since the property is null already when nothing else fills it" +
      "\n  Leave orElse out, or give it a value"
    );
  }

  /**
   * {@code written}, the supplier an {@code orElse} for {@code target} is given, which is not a
   * method reference written in place: a field or a call, which may give a lambda.
   */
  public static String supplierUnwritten(final String field, final String written, final String target) {
    return (
      field +
      ": orElse(" +
      written +
      ") for " +
      target +
      " is given a supplier that is no method reference, and may be a lambda, which a native image cannot read" +
      "\n  Write the supplier in place as a method reference taking nothing, as orElse(Owner::method)"
    );
  }

  /**
   * {@code written}, the argument of {@code word} for the property {@code target} names, a value
   * made where the mapper is declared, which the generated mapper reads from the field holding the
   * chain, {@code holder}; that field is private, so it cannot.
   */
  public static String valueUnreadable(
    final String field,
    final String word,
    final String written,
    final String target,
    final String holder
  ) {
    return (
      field +
      ": " +
      word +
      "(" +
      written +
      ") for " +
      target +
      " is made where the mapper is declared, and the generated mapper reads it from " +
      holder +
      ", which is private" +
      "\n  Make " +
      holder +
      " package-private, or hold the value in a static final field and write " +
      word +
      "(VALUE)"
    );
  }

  /**
   * The step {@code step} of a {@code from} for {@code target}, a method of {@code receiver}, which
   * the generated mapper cannot call on the same object: {@code why} says why, as that it is not
   * {@code static final}.
   */
  public static String receiverUnreachable(
    final String field,
    final String step,
    final String target,
    final String receiver,
    final String why
  ) {
    return (
      field +
      ": from for " +
      target +
      " calls " +
      step +
      ", a method of " +
      receiver +
      ", which " +
      why +
      "\n  Hold " +
      receiver +
      " in a static final field the generated mapper can reach, or call a static method"
    );
  }

  /**
   * The step {@code step} of a {@code from} for {@code target}, a method of a {@code
   * java.text.Format}, {@code type}, which keeps state while it formats.
   */
  public static String formatReceiver(final String field, final String step, final String target, final String type) {
    return (
      field +
      ": from for " +
      target +
      " calls " +
      step +
      ", a method of a " +
      type +
      ", which keeps state while it formats and is not safe across threads" +
      "\n  Use a formatter that is, as java.time.format.DateTimeFormatter, or a static method that makes a " +
      type +
      " for each call"
    );
  }

  /**
   * The method {@code method} a word for {@code target} calls, which the generated mapper in the
   * package {@code pkg} cannot reach.
   */
  public static String methodUnreachable(
    final String field,
    final String method,
    final String target,
    final String pkg
  ) {
    return (
      field +
      ": the word for " +
      target +
      " calls " +
      method +
      ", which the generated mapper in package '" +
      pkg +
      "' cannot reach" +
      "\n  Make it public, or move it into that package"
    );
  }

  /**
   * The mapper {@code other} that the chain {@code field} names, which was not generated: {@code
   * other} is refused, or an error reported first ended the compilation's rounds.
   */
  public static String namedMapperUngenerated(final String field, final String other) {
    return (
      field +
      ": the mapper of " +
      other +
      ", which this mapper names, was not generated" +
      "\n  Correct the error reported first"
    );
  }

  /**
   * Constants of the enum {@code source}, {@code missing}, that neither a constant of the enum
   * {@code target}, whose constants are {@code constants}, of the same name nor a {@code
   * set(...).from(...)} sends anywhere.
   */
  public static String constantsUnsaid(
    final String field,
    final String source,
    final String target,
    final List<String> missing,
    final List<String> constants
  ) {
    final var led = new ArrayList<String>(missing.size());
    for (final var constant : missing) led.add(source + "." + constant);
    return RefusalLayout.of(
      field + " cannot map " + qualified(source, missing) + ": " + target + " has no " + listedOr(missing)
    )
      .side(String.join(", ", led))
      .side(target, String.join(", ", constants))
      .write(
        "." + constantWord(source, target, missing),
        "the constant " + (missing.size() == 1 ? "it becomes" : "each becomes")
      )
      .write("add " + listed(missing) + " to " + target, "")
      .text();
  }

  /** A constant of the enum {@code source} that the {@code from}s of a chain name twice. */
  public static String constantTwice(final String field, final String source, final String constant) {
    return (
      field +
      ": " +
      source +
      "." +
      constant +
      " is named twice" +
      "\n  Name " +
      source +
      "." +
      constant +
      " once, in the from(...) of the constant it becomes"
    );
  }

  /** A {@code set(constant)} on a chain building {@code target}, which is no enum. */
  public static String constantOffEnum(final String field, final String target) {
    return (
      field +
      ": set(...) takes a constant only where the target is an enum, and " +
      target +
      " is not one" +
      "\n  Fill a property of " +
      target +
      " with set(" +
      target +
      "::...).from(...)"
    );
  }

  /**
   * A {@code set(constant).from(...)} on a chain reading {@code source}, which is no enum, into the
   * enum {@code target}.
   */
  public static String constantFromNonEnum(final String field, final String source, final String target) {
    return (
      field +
      ": from(...) takes constants of an enum, and " +
      source +
      " is not one" +
      "\n  Map an enum to " +
      target +
      ", as map(SomeEnum.class).to(" +
      target +
      ".class)"
    );
  }

  /**
   * {@code written}, a {@code set(Target::x)} or {@code each(Target::x, ...)}, on a chain whose
   * target, {@code target}, is an enum with no property to fill.
   */
  public static String propertyOnEnum(
    final String field,
    final String source,
    final String target,
    final String written
  ) {
    return (
      field +
      ": " +
      target +
      " is an enum, so " +
      written +
      " has no property to fill" +
      "\n  Say what a constant becomes with set(" +
      target +
      ".CONSTANT).from(" +
      source +
      ".CONSTANT)"
    );
  }

  /**
   * {@code written}, the argument of a chain's {@code word} as written, which names no constant of
   * the enum {@code owner} itself, as a variable or a method call does; {@code example} is one of
   * its constants.
   */
  public static String notAConstant(
    final String field,
    final String word,
    final String written,
    final String owner,
    final String example
  ) {
    return (
      field +
      ": " +
      word +
      "(" +
      written +
      ") names no constant of " +
      owner +
      " as written, so the generated switch cannot name it" +
      "\n  Write the constant itself, as " +
      word +
      "(" +
      owner +
      "." +
      example +
      ")"
    );
  }

  /**
   * A constant of the enum {@code source}, {@code constant}, that the mapper generated from the
   * chain {@code field} names does not know: the enum gained it after the mapper was generated.
   */
  public static String constantAfterGeneration(final String field, final String source, final String constant) {
    final var compiled = field.substring(0, field.lastIndexOf('.'));
    return (
      field +
      ": " +
      source +
      "." +
      constant +
      " came after this mapper was generated, so nothing says what it becomes" +
      "\n  Compile " +
      compiled +
      " again, so the build says what " +
      constant +
      " becomes"
    );
  }

  /**
   * The enum {@code from} converted by name to the enum {@code to}, whose constants are {@code
   * constants}, where the constants {@code missing} have no counterpart. {@code word} is the word
   * naming a mapper for it, as {@code set(OrderView::status).from(Order::getStatus, STATUS)}, or
   * null where no mapper can be named there; {@code where} then says what holds the enums, as
   * {@code an Optional}. {@code mapperField} is the name offered for the mapper to declare.
   */
  public static String enumUnsaid(
    final String field,
    final String from,
    final String to,
    final List<String> missing,
    final List<String> constants,
    final String mapperField,
    final String word,
    final String where
  ) {
    final var layout = RefusalLayout.of(
      field + " cannot map " + qualified(from, missing) + ": " + to + " has no " + listedOr(missing)
    );
    final var led = new ArrayList<String>(missing.size());
    for (final var constant : missing) led.add(from + "." + constant);
    if (word == null) layout.side(String.join(", ", led), "in " + where);
    else layout.side(String.join(", ", led));
    layout.side(to, String.join(", ", constants));
    if (word == null) return layout.write("add " + listed(missing) + " to " + to, "").text();
    return layout
      .write("." + word, "")
      .with(
        "Mapper<" +
          from +
          ", " +
          to +
          "> " +
          mapperField +
          " = map(" +
          from +
          ".class).to(" +
          to +
          ".class)." +
          constantWord(from, to, missing),
        "the constant " + (missing.size() == 1 ? "it becomes" : "each becomes")
      )
      .write("add " + listed(missing) + " to " + to, "")
      .text();
  }

  /**
   * The map property {@code property} of {@code source} keyed by {@code from}, filling one of
   * {@code target} keyed by {@code to}: a chain carries a map's keys across unchanged.
   */
  public static String keysDiffer(
    final String field,
    final String source,
    final String target,
    final String property,
    final String from,
    final String to
  ) {
    return (
      field +
      ": " +
      source +
      "." +
      property +
      " is keyed by " +
      from +
      " and " +
      target +
      "." +
      property +
      " by " +
      to +
      ", and a mapper carries the keys of a map across unchanged" +
      "\n  Key both maps by one type"
    );
  }

  /**
   * The refusal of the property {@code property} of {@code sourceOwner}, mapping {@code from} to
   * {@code to} by name below the chain {@code chain}'s own pair, a pair the mappers {@code others}
   * map too, with what to write in the order it stands in: {@code moved}, a mapper of the chain's
   * class declared after it, moved above it, or null; {@code declaration}, a mapper of the pair
   * holding the property, declared above the chain and below {@code after}, the mapper it names
   * where the chain's class declares it, or null; and the words {@code fromChain} naming {@code
   * holder} in the chain where its own pair holds that pair, or, where none can, where to name it.
   */
  public static String otherMapperBelow(
    final String field,
    final String sourceOwner,
    final String property,
    final String from,
    final String to,
    final List<String> others,
    final String chain,
    final String moved,
    final String after,
    final String declaration,
    final String holder,
    final List<String> fromChain
  ) {
    final var out = new StringBuilder(field)
      .append(": ")
      .append(sourceOwner)
      .append('.')
      .append(property)
      .append(" maps ")
      .append(from)
      .append(" to ")
      .append(to)
      .append(" by name, and ")
      .append(listed(others))
      .append(others.size() == 1 ? " maps" : " map")
      .append(" them too, which this mapper does not name");
    if (moved != null) out.append("\n  Move ").append(moved).append(" above ").append(chain);
    out.append("\n  Declare above ").append(chain);
    if (after != null) out.append(", below ").append(after);
    out.append(": ").append(declaration);
    if (fromChain.isEmpty()) {
      out
        .append("\n  Then name ")
        .append(holder)
        .append(" where ")
        .append(chain)
        .append(" reaches ")
        .append(sourceOwner)
        .append(", through a mapper of each pair between");
    } else {
      out.append("\n  Then write in ").append(chain).append(": ").append(String.join(".", fromChain));
    }
    return out.toString();
  }

  /**
   * The refusal of property {@code property}, of class {@code held} on both sides, copied as it is
   * by name though {@code mapper} maps that class to itself, with the word naming the mapper,
   * {@code named}, and the one copying it, {@code copy}, where the chain's own words reach it; the
   * elements of containers held in containers through a lambda where {@code inLambda}; else where
   * to name it.
   */
  public static String copiedThoughMapped(
    final String field,
    final String property,
    final String mapper,
    final String held,
    final String named,
    final String copy,
    final boolean inLambda
  ) {
    final var out = new StringBuilder(field)
      .append(": ")
      .append(property)
      .append(" is copied as it is, though ")
      .append(mapper)
      .append(" maps ")
      .append(held)
      .append(" to ")
      .append(held);
    if (named != null) {
      out.append("\n  Write ").append(named).append(", or ").append(copy).append(" to copy it");
    } else if (inLambda) {
      out
        .append("\n  Convert its elements through ")
        .append(mapper)
        .append(" in a lambda, or write ")
        .append(copy)
        .append(" to copy it");
    } else {
      out
        .append("\n  Name ")
        .append(mapper)
        .append(" for it in a mapper of the pair holding it, or copy it there with a word of its own");
    }
    return out.toString();
  }

  /**
   * The name a refusal offers for a mapper of the enum {@code simpleName}: its words in capitals,
   * joined by underscores, as {@code ORDER_STATUS} for {@code OrderStatus}.
   */
  public static String mapperFieldFor(final String simpleName) {
    final var named = new StringBuilder();
    for (var i = 0; i < simpleName.length(); i++) {
      final var c = simpleName.charAt(i);
      if (i > 0 && Character.isUpperCase(c) && !Character.isUpperCase(simpleName.charAt(i - 1))) named.append('_');
      named.append(Character.toUpperCase(c));
    }
    return named.toString();
  }

  /** {@code set(Target.…).from(Source.A, Source.B)}, the word sending {@code missing} somewhere. */
  private static String constantWord(final String source, final String target, final List<String> missing) {
    final var named = new StringBuilder();
    for (final var constant : missing) {
      if (!named.isEmpty()) named.append(", ");
      named.append(source).append('.').append(constant);
    }
    return "set(" + target + "." + UNKNOWN + ").from(" + named + ")";
  }

  /** {@code constants} each led by {@code owner}, as {@code Status.A, Status.B and Status.C}. */
  private static String qualified(final String owner, final List<String> constants) {
    final var led = new ArrayList<String>(constants.size());
    for (final var constant : constants) led.add(owner + "." + constant);
    return listed(led);
  }

  /** {@code names} as a sentence lists them, as {@code A, B and C}. */
  private static String listed(final List<String> names) {
    if (names.size() == 1) return names.getFirst();
    return String.join(", ", names.subList(0, names.size() - 1)) + " and " + names.getLast();
  }

  /** {@code message}, a refusal made where the chain was built, led by the field holding it. */
  public static String named(final String field, final String message) {
    // A refusal of another chain this one names is led by that chain's field already.
    return ledBy(field, message) || LED_BY_FIELD.matcher(message).lookingAt() ? message : field + ": " + message;
  }

  /**
   * Whether {@code message} is a refusal of the mapper {@code field} names, led by it: as {@code
   * OrderMappers.RECEIPT: }, or as {@code OrderMappers.RECEIPT cannot fill}, a first line that says
   * what the mapper cannot do.
   */
  public static boolean ledBy(final String field, final String message) {
    return (
      message.startsWith(field + ": ") ||
      (message.startsWith(field + " ") &&
        SAYS_WHAT.matcher(message).region(field.length() + 1, message.length()).lookingAt())
    );
  }

  /** How a first line goes on after the mapper it names: with what the mapper cannot do. */
  private static final Pattern SAYS_WHAT = Pattern.compile("(?:cannot|fills|does not) ");

  /**
   * The start of a refusal led by the field holding a chain, as {@code OrderMappers.STATUS: } or
   * {@code OrderMappers.STATUS cannot }.
   */
  private static final Pattern LED_BY_FIELD = Pattern.compile("[\\w$]+\\.[\\w$]+(?:: | (?:cannot|fills|does not) )");

  /**
   * The method reference a chain names the property {@code property} of a record ({@code record})
   * or bean by, as written after {@code ::}.
   */
  public static String accessor(final String property, final boolean record, final boolean primitiveBoolean) {
    if (record) return property;
    return (primitiveBoolean ? "is" : "get") + Character.toUpperCase(property.charAt(0)) + property.substring(1);
  }

  /**
   * A word of the chain {@code field} writing {@code property}, the version the persistence
   * provider increments, as {@code written} names it.
   */
  public static String versionWritten(final String field, final String written, final String property) {
    return (
      field +
      ": set(" +
      written +
      ") writes " +
      property +
      ", the version the persistence provider writes" +
      "\n  Take the word out: the provider gives a new object its first version"
    );
  }

  /**
   * A word of the chain {@code field} handed null for the mapper it names: a mapper field holds
   * null until its class has set it, so one declared after {@code field}, {@code field} itself, or
   * one of a class whose initialisation started {@code field}'s class is null when the word is
   * written.
   */
  public static String mapperDeclaredLater(final String field, final String word) {
    // A chain no field is known to hold is named by its words, map(A.class).to(B.class), whose last
    // dot is no class's: the sentence then names the class declaring it.
    final var unheld = field.contains("(");
    final var owner = unheld ? "the class declaring it" : field.substring(0, field.lastIndexOf('.'));
    return (
      field +
      ": " +
      word +
      " is handed null for its mapper, which a mapper field holds until its class has set it: one declared" +
      " after " +
      field +
      ", " +
      field +
      " itself, or one of a class whose initialisation started " +
      (unheld ? "the initialisation of " + owner : owner + "'s") +
      "\n  Declare the mapper it names above " +
      field +
      ", or in a class that does not use " +
      owner
    );
  }

  /**
   * A {@code from} whose last step's reference does not fix the type it gives, a type variable of
   * the method or of a class used raw, into property {@code property}, a {@code holds}: neither
   * path can check what the property is handed.
   */
  public static String fromUnknown(
    final String field,
    final String word,
    final String property,
    final String holds,
    final String proposal
  ) {
    return (
      field +
      ": " +
      word +
      " ends in a step whose method reference does not say the type it gives, so the mapper cannot check that" +
      " the " +
      property +
      " property, " +
      ApplyWording.article(holds) +
      ", takes it\n  " +
      proposal
    );
  }

  /**
   * A {@code from} whose value, of {@code gives}, converts into the target property, of {@code
   * holds}, by no rule a property of the same name takes; {@code proposal} says what to write.
   */
  public static String fromUnconverted(
    final String field,
    final String word,
    final String gives,
    final String property,
    final String holds,
    final String proposal
  ) {
    return (
      field +
      ": " +
      word +
      " gives " +
      ApplyWording.article(gives) +
      ", which the " +
      property +
      " property, " +
      ApplyWording.article(holds) +
      ", takes by no conversion a property of its name would\n  " +
      proposal
    );
  }

  /**
   * An {@code except} of the mapper {@code field} naming {@code written}, no property of {@code
   * owner}.
   */
  public static String exceptNoProperty(final String field, final String written, final String owner) {
    return (
      field +
      ": except(" +
      written +
      ") names no property of " +
      owner +
      "\n  Name a property of " +
      owner +
      ": a record component, or a getter"
    );
  }

  /**
   * An {@code except} of the mapper {@code field} naming {@code written}, a property of {@code
   * owner}, a class the mapper's source {@code source} does not reach through its properties.
   */
  public static String exceptUnreached(
    final String field,
    final String written,
    final String owner,
    final String source
  ) {
    return (
      field +
      ": except(" +
      written +
      ") names a property of " +
      owner +
      ", a class " +
      source +
      " does not reach through its properties\n  Name a property of " +
      source +
      ", or of a class one of its properties holds"
    );
  }

  /**
   * An {@code except} of the mapper {@code field} naming {@code written}, a property the mapper
   * reads by name, writing it into {@code into}: a property is read, or named as not read on
   * purpose, and not both.
   */
  public static String exceptReadByName(final String field, final String written, final String into) {
    return (
      field +
      ": except(" +
      written +
      ") names a property the mapper reads by name, into " +
      into +
      "\n  Take it out of except, or out of what is sent"
    );
  }

  /** An {@code except} of the mapper {@code field} naming {@code written} twice. */
  public static String exceptTwice(final String field, final String written) {
    return field + ": except names " + written + " twice\n  Name it once";
  }

  /**
   * An {@code except} of the mapper {@code field} naming {@code written}, a property the mapper
   * reads, at {@code word}: a property is read, or named as not read on purpose, and not both.
   */
  public static String exceptRead(final String field, final String written, final String word) {
    return (
      field +
      ": except(" +
      written +
      ") names a property the mapper reads, at " +
      word +
      "\n  Take it out of except, or out of that word"
    );
  }

  /**
   * The {@code mapAll} mapper {@code field}, whose source is {@code source}, reading none of the
   * properties {@code unread}, as {@code Signup.captchaToken}, whose accessors are {@code
   * accessors}, as {@code Signup::captchaToken}.
   */
  public static String unreadByAll(
    final String field,
    final String source,
    final List<String> unread,
    final List<String> accessors
  ) {
    return (
      field +
      ": mapAll reads every property of " +
      source +
      " and of what it reaches, and no word reads " +
      listed(unread) +
      "\n  Read " +
      (unread.size() == 1 ? "it" : "each") +
      " in a word, or say it is not read on purpose: " +
      excepts(accessors)
    );
  }

  /** {@code accessors} as {@code except} calls, six to a call, the most one call takes. */
  private static String excepts(final List<String> accessors) {
    final var calls = new ArrayList<String>();
    for (var i = 0; i < accessors.size(); i += 6) {
      calls.add("except(" + String.join(", ", accessors.subList(i, Math.min(i + 6, accessors.size()))) + ")");
    }
    return String.join(".", calls);
  }

  /**
   * The {@code mapAll} mapper {@code field}, run without the processor, which cannot see what its
   * lambdas read and so checks no property for being read, only what its {@code except} names.
   */
  public static String lambdaReadsUnseen(final String field) {
    return (
      field +
      ": without telescope-codegen, what a lambda reads is not known, so this mapAll checks no property for being" +
      " read; compile it with telescope-codegen on the annotation processor path to check them"
    );
  }

  /**
   * The note that the {@code mapAll} mapper {@code field} counts {@code property}, written {@code
   * Owner.name}, as read with everything below it, since the static method {@code method}, written
   * {@code Class.name}, takes it whole.
   */
  public static String readWhole(final String field, final String property, final String method) {
    return (
      field +
      ": mapAll counts " +
      property +
      " as read, every property below it included, since " +
      method +
      " takes it whole"
    );
  }

  /**
   * The note that the {@code mapAll} mapper {@code field} counts {@code place}, written {@code
   * Source.property...}, as read with everything below it, for {@code reason}, a clause, as {@code
   * "Texts.door takes it whole"} or {@code "a lambda turns it into text"}.
   */
  public static String readWholeBecause(final String field, final String place, final String reason) {
    return field + ": mapAll counts " + place + " as read, every property below it included, since " + reason;
  }

  /**
   * The note that a {@code mapAll} cannot see {@code member} of {@code owner}: a public field, as
   * {@code secret}, or a method of no getter's name, as {@code secret()}.
   */
  public static String unseenReader(final String owner, final String member) {
    return (
      "mapAll does not ask about " +
      owner +
      "." +
      member +
      (member.endsWith("()") ? ", a method that is none of its properties" : ", a public field") +
      ", since only a record component, or a class's getter, is a property"
    );
  }

  /**
   * The note that a {@code mapAll} cannot see what the class of the JDK {@code holder}, at {@code
   * place}, holds of the application's class {@code inside}.
   */
  public static String unseenHolder(final String place, final String holder, final String inside) {
    return (
      "telescope cannot see what " +
      holder +
      " at " +
      place +
      " holds of " +
      inside +
      ", so mapAll does not ask about it"
    );
  }

  /**
   * The note that a {@code mapAll} counts {@code place}, written {@code Source.property...}, read
   * whole, since {@code method} takes it and telescope cannot see what it reads of {@code inside}.
   */
  public static String unseenRead(final String field, final String place, final String method, final String inside) {
    return (
      field +
      ": telescope cannot see what " +
      method +
      " reads of " +
      inside +
      ", so mapAll counts " +
      place +
      " as read whole"
    );
  }

  /**
   * The note that a {@code mapAll} counts {@code place} read because a lambda only compares it, and
   * asks nothing about the properties of {@code type} it holds, which {@code readers} name.
   */
  public static String comparedOnly(final String place, final String type, final List<String> readers) {
    return (
      "mapAll counts " +
      place +
      " read, since a lambda only compares it, and does not ask about the properties of " +
      type +
      " there\n  Read them in a word, or say they are not read on purpose: except(" +
      String.join(", ", readers) +
      ")"
    );
  }

  /**
   * The note that the mapper {@code label} runs on the runtime path, since the lambda parameter
   * {@code parameter} has no type Java can name, and, for a {@code mapAll}, that what the lambda
   * reads is not seen; written with its type, {@code type} where it is known, the mapper is
   * generated.
   */
  public static String namelessParameter(
    final String label,
    final String parameter,
    final String type,
    final boolean all
  ) {
    return (
      label +
      ": " +
      parameter +
      " has no type Java can name here, so no code is generated for this mapper and it works out each" +
      " conversion as it runs" +
      (all ? ", and mapAll cannot see what the lambda reads" : "") +
      "\n  " +
      (type == null ? "Write the type of " + parameter + " before it" : "Write (" + type + " " + parameter + ") ->") +
      " and telescope generates this mapper"
    );
  }

  /**
   * The note that the {@code mapAll} mapper {@code field} maps {@code type} into itself, which
   * copies every property by name, so a property {@code type} gains is copied and never asked
   * about.
   */
  public static String sameClass(final String field, final String type) {
    return (
      field +
      ": mapAll from " +
      type +
      " to " +
      type +
      " copies every property by name, so it cannot notice one " +
      type +
      " gains\n  To be asked about each new property, map into a class of its own"
    );
  }

  /**
   * The note that a lambda of the {@code mapAll} mapper {@code field} casts what {@code place}
   * holds, of a type naming no class of the application, to {@code inside}, whose properties
   * nothing asks about.
   */
  public static String unseenCast(final String field, final String place, final String inside) {
    return (
      field +
      ": a lambda casts what " +
      place +
      " holds to " +
      inside +
      ", which its type does not name, so mapAll does not ask about the properties of " +
      inside +
      " there"
    );
  }

  /**
   * The note that a {@code mapAll} cannot see what the raw {@code holder} at {@code place} holds.
   */
  public static String unseenRaw(final String place, final String holder) {
    return "telescope cannot see what the raw " + holder + " at " + place + " holds, so mapAll does not ask about it";
  }

  /** The note that {@code place} holds an abstract class or an open interface, {@code type}. */
  public static String openType(final String place, final String type) {
    return (
      "telescope cannot see every subclass of " +
      type +
      " at " +
      place +
      ", so mapAll asks only about the properties of " +
      type
    );
  }

  /**
   * The note that a {@code mapAll} cannot follow the type variable {@code variable} at {@code
   * place}.
   */
  public static String unseenVariable(final String place, final String variable) {
    return "mapAll does not ask about what " + place + " holds, a " + variable + " no class gives a type";
  }

  /**
   * The note that a {@code mapAll} does not ask about the keys, of class {@code keys}, of the map
   * at {@code place}.
   */
  public static String unseenKeys(final String place, final String keys) {
    return "mapAll does not ask about the keys of " + place + ", each of class " + keys;
  }

  /**
   * The note that the {@code mapAll} mapper {@code field} hands {@code place} to {@code mapper}, a
   * plain {@code map}, which reads only what its words name.
   */
  public static String plainMapperHanded(final String field, final String place, final String mapper) {
    return (
      field +
      ": mapAll counts " +
      place +
      " as read by " +
      mapper +
      ", a map(...) mapper, which reads only what its words name; write " +
      mapper +
      " with mapAll to have it ask about the rest"
    );
  }

  /**
   * The note that the {@code mapAll} mapper {@code field} hands its whole source, {@code source},
   * to {@code mapper}, which is no chain, and so counts every property read.
   */
  public static String wholeToMapper(final String field, final String source, final String mapper) {
    return (
      field +
      ": mapAll counts every property of " +
      source +
      " as read, since it hands the whole source to " +
      mapper +
      ", whose reads it cannot see"
    );
  }

  /**
   * Why a {@code mapAll} cannot see what the methods {@code methods}, as {@code Messages.payload},
   * read: each is handed the whole {@code source}; and the ways out, a {@code switch} handing each
   * case to its mapper among them where the source is {@code sealed}.
   */
  public static String handedWhole(final List<String> methods, final String source, final boolean sealed) {
    return (
      listed(methods) +
      (methods.size() == 1 ? " is" : " are") +
      " handed the whole " +
      source +
      ", so telescope cannot see what " +
      (methods.size() == 1 ? "it reads" : "they read") +
      ": read those properties in words" +
      (sealed ? ", hand each case to its mapper in a switch," : "") +
      " or name them in except"
    );
  }

  /**
   * The step {@code step} of a {@code from} of the mapper {@code field}, filling {@code property},
   * which takes {@code taken} and is handed {@code given}, both simple names: what the mapper reads
   * where it is the first step, else what the step before it gives. {@code word} is the word as
   * written, as {@code .set(Receipt::customerName).from(Customer::getName)}; {@code write} the word
   * to write instead, holding {@code …} where {@code note} says what goes there.
   */
  public static String stepNotTaking(
    final String field,
    final String property,
    final String step,
    final String taken,
    final String given,
    final String word,
    final String write,
    final String note
  ) {
    return RefusalLayout.of(
      field +
        " cannot read " +
        property +
        ": " +
        step +
        " takes " +
        withArticle(taken) +
        ", and is handed " +
        withArticle(given)
    )
      .side(word)
      .write(write, note)
      .text();
  }

  /**
   * What goes where the word to write for a step that takes {@code taken} holds {@code …}, where
   * the class of the value given, {@code given}, holds one as several properties, {@code
   * properties}.
   */
  public static String stepAmong(final String taken, final String given, final List<String> properties) {
    return "the property of " + given + " that holds " + withArticle(taken) + ": " + listedOr(properties);
  }

  /**
   * What goes where the word to write for a step that takes {@code taken} holds {@code …}, where
   * nothing of {@code given} is one.
   */
  public static String stepFromNothing(final String taken, final String given) {
    return "a step that turns " + withArticle(given) + " into " + withArticle(taken);
  }

  /** {@code names} as a sentence offers them, as {@code A, B or C}. */
  private static String listedOr(final List<String> names) {
    if (names.size() == 1) return names.getFirst();
    return String.join(", ", names.subList(0, names.size() - 1)) + " or " + names.getLast();
  }

  /**
   * The first step {@code step} of a {@code from} of the mapper {@code field}, filling {@code
   * property}, which reads {@code target}, the class the mapper fills, where a {@code from} reads
   * {@code source}. {@code word} is the word as written; {@code write} the word to write, or null
   * where none is sure.
   */
  public static String stepReadsTarget(
    final String field,
    final String property,
    final String step,
    final String target,
    final String source,
    final String word,
    final String write,
    final String writeUnsure
  ) {
    final var layout = RefusalLayout.of(
      field +
        " cannot read " +
        property +
        ": " +
        step +
        " reads " +
        withArticle(target) +
        ", the class the mapper fills"
    ).side(word);
    return write != null ? layout.write(write, "").text() : layout.write(writeUnsure, "a method of " + source).text();
  }

  /**
   * The step {@code written} of a {@code from} of the mapper {@code field}, naming a method its
   * class {@code owner} does not have; {@code line} is the line to write where one property of that
   * class is near the name, else null, and {@code properties} the class's properties.
   */
  public static String stepUnknown(
    final String field,
    final String written,
    final String owner,
    final String method,
    final String line,
    final List<String> properties
  ) {
    return (
      field +
      ": " +
      owner +
      " has no method " +
      method +
      ", which " +
      written +
      " names\n  " +
      (line != null
        ? "Write " + line
        : properties.isEmpty()
          ? "Name a method of " + owner
          : "Name one of its properties: " + String.join(", ", properties))
    );
  }

  /**
   * The {@code orElse} {@code written} of the mapper {@code field}, giving {@code given}, which the
   * property {@code property} of {@code target}, declared as {@code type}, cannot hold.
   */
  public static String orElseNotHeld(
    final String field,
    final String written,
    final String given,
    final String target,
    final String property,
    final String type
  ) {
    return RefusalLayout.of(field + " cannot use " + written + " for " + property + ": it is " + withArticle(type))
      .side(target + "." + property, type)
      .side(written, given)
      .write(".orElse(" + UNKNOWN + ")", withArticle(type))
      .text();
  }

  /** {@code name}, a type's name, and each type it names, without its package. */
  public static String simpleNames(final String name) {
    return simple(name);
  }

  /**
   * The {@code except} of the mapper {@code field}, a plain {@code map}, which reads what it likes.
   */
  public static String exceptOffMapAll(final String field) {
    return (
      field +
      ": except is a word of mapAll(...), which insists every property of the source is read\n  Write" +
      " mapAll(...) in place of map(...), or take the except out"
    );
  }
}
