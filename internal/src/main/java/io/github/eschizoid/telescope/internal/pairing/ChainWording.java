package io.github.eschizoid.telescope.internal.pairing;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * The words a refusal of a mapper declared as a chain, {@code map(Source.class).to(Target.class)},
 * reads in, laid out by {@link RefusalLayout}: a first line naming the field holding the chain, as
 * {@code OrderMappers.RECEIPT}, what it cannot do and why, then the sides and the lines to write.
 * The runtime path and the processor both refuse in these words.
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
   * declared}, which sits at {@code place} below the chain's own target, as {@code shipTo}, or at
   * the top where it is empty. At the chain's own pair ({@code top}) a {@code set} can fill it.
   * Below it, a mapper named on the line of the chain's own pair {@code outer} holds can, which
   * sets the property at {@code relative} from what it converts, as {@code zip}; or the classes
   * change. {@code outer} is null where that line is not known.
   */
  public static String unfilled(
    final String field,
    final String source,
    final String target,
    final String property,
    final String accessor,
    final String declared,
    final boolean top,
    final String place,
    final Outer outer,
    final String relative
  ) {
    final var filled = (place.isEmpty() ? "" : place + ".") + property;
    final var layout = RefusalLayout.of(field + " cannot fill " + filled + ": " + source + " has no " + property).field(
      filled,
      declared,
      "nothing: " + source + " has no " + property
    );
    if (top) return layout
      .write(
        "." + setWord(target, accessor) + ".from(" + RefusalLayout.UNKNOWN + ")",
        "the property of " + source + " that holds it"
      )
      .write("." + setWord(target, accessor) + ".to(null)", "left empty on purpose")
      .text();
    if (outer != null) layout.write(
      outer.line(),
      "a mapper of " + outer.source() + " to " + outer.target() + " that sets " + relative
    );
    return layout
      .write(declared + " " + property, "in " + source)
      .write("take " + property + " out of " + target, "")
      .text();
  }

  /**
   * An {@code each} of the mapper {@code field}, written {@code each}, filling a collection of
   * {@code owner} whose elements of {@code element} point back at it through {@code back}, where
   * {@code mapper}, the mapper of one element, would write {@code back} from {@code sent}'s
   * property of its name; {@code ignoring}, where the mapper takes one, is the {@code ignoring}
   * naming it there.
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
    final var layout = RefusalLayout.of(
      field +
        " cannot let " +
        mapper +
        " write " +
        element +
        "." +
        back +
        ": " +
        each +
        " points each " +
        element +
        " at its " +
        owner
    )
      .side(sent + "." + back, "sent")
      .write("take " + back + " out of " + sent, "");
    if (except != null) layout.write("." + except, "in " + mapper);
    return layout.text();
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
    final var layout = RefusalLayout.of(
      field +
        ": " +
        source +
        "." +
        property +
        " is not written into " +
        target +
        "." +
        property +
        ", which the persistence mapping fills"
    );
    if (read != null) layout.write(
      "." + setWord(target, accessor) + ".from(" + source + "::" + read + ")",
      "writes it"
    );
    return layout.text();
  }

  /**
   * A note: {@code target.property}, the back-reference an {@code owner}'s collection names, stays
   * null where the chain builds a {@code target} on its own; {@code collection} is the accessor of
   * that collection, as {@code getLines}, or null where none is found.
   */
  public static String backReferenceUnfilled(
    final String field,
    final String target,
    final String property,
    final String owner,
    final String collection
  ) {
    final var self = field.contains("(") ? "this mapper" : field.substring(field.lastIndexOf('.') + 1);
    return (
      field +
      ": " +
      target +
      "." +
      property +
      " is not set by " +
      self +
      " alone. It is set when a mapper of " +
      owner +
      " names " +
      self +
      " in each(" +
      owner +
      "::" +
      (collection == null ? UNKNOWN : collection) +
      ", " +
      (field.contains("(") ? UNKNOWN : field) +
      ")."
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
    for (final var each : unread) names.add(each.property());
    final var layout = RefusalLayout.of(
      field +
        " cannot fill " +
        listed(names) +
        ": " +
        source +
        " is an interface, whose properties are not matched by name"
    );
    var first = true;
    for (final var each : unread) {
      final var line =
        ".set(" +
        target +
        "::" +
        each.accessor() +
        ").from(" +
        (each.getter() == null ? UNKNOWN : source + "::" + each.getter()) +
        ")";
      final var note = top ? "" : "in a mapper of " + source + " to " + target + ", named here";
      if (first) layout.write(line, note);
      else layout.and(line, note);
      first = false;
    }
    return layout.text();
  }

  /** A case of a sealed interface, by its simple name, and the names of its properties in order. */
  public record CaseShape(String name, List<String> properties) {
    public CaseShape {
      properties = List.copyOf(properties);
    }

    /** Its properties, joined by commas, or {@code no properties} where it has none. */
    String listed() {
      return properties.isEmpty() ? "no properties" : String.join(", ", properties);
    }
  }

  /**
   * The case {@code sourceCase} of a sealed interface that no case of the sealed {@code target},
   * {@code targetCases}, has only properties of. {@code missing} holds, for each target case, the
   * properties the source case lacks; {@code declarations} declares those of the target case
   * lacking the fewest, as {@code String payerId}, to add to the source case.
   */
  public static String caseUnpaired(
    final String field,
    final String source,
    final String target,
    final CaseShape sourceCase,
    final List<CaseShape> targetCases,
    final List<List<String>> missing,
    final List<String> declarations,
    final String closest,
    final List<String> lacking
  ) {
    final var layout = RefusalLayout.of(
      field + " cannot map " + sourceCase.name() + ": no case of " + target + " takes it"
    ).side(sourceCase.name(), sourceCase.listed());
    for (var i = 0; i < targetCases.size(); i++) {
      final var each = targetCases.get(i);
      layout.side(each.name(), each.listed(), sourceCase.name() + " has no " + listed(missing.get(i)));
    }
    return layout
      .write(String.join(", ", declarations), "in " + sourceCase.name())
      .write("take " + listed(lacking) + " out of " + closest, "")
      .write(
        switchOn(source, target),
        "a method of yours that switches on " + source + ", named in from(" + UNKNOWN + ")"
      )
      .text();
  }

  /**
   * The head of a method of the reader's that switches on the sealed {@code source} and gives a
   * {@code target}, as {@code static PaymentView paymentView(Payment payment)}.
   */
  private static String switchOn(final String source, final String target) {
    return (
      "static " +
      target +
      " " +
      Character.toLowerCase(target.charAt(0)) +
      target.substring(1) +
      "(" +
      source +
      " " +
      Character.toLowerCase(source.charAt(0)) +
      source.substring(1) +
      ")"
    );
  }

  /**
   * The case {@code sourceCase} of a sealed interface that has every property of several cases of
   * the target, {@code candidates}, the first of which has the most properties: each of the others
   * needs a property the source case lacks for it to become the first.
   */
  public static String caseAmbiguous(
    final String field,
    final String source,
    final String target,
    final CaseShape sourceCase,
    final List<CaseShape> candidates
  ) {
    final var names = new ArrayList<String>(candidates.size());
    for (final var candidate : candidates) names.add(candidate.name());
    final var of = new ArrayList<String>(names.size());
    for (final var name : names) of.add("of " + name);
    final var layout = RefusalLayout.of(
      field + " cannot choose a case for " + sourceCase.name() + ": it has every property " + listed(of)
    ).side(sourceCase.name(), sourceCase.listed());
    for (final var candidate : candidates) layout.side(candidate.name(), candidate.listed());
    final var others = names.subList(1, names.size());
    return layout
      .write(
        switchOn(source, target),
        "a method of yours that switches on " + source + ", named in from(" + UNKNOWN + ")"
      )
      .write(
        "a property " +
          (others.size() == 1 ? "in " : "in each of ") +
          listed(others) +
          " that " +
          sourceCase.name() +
          " lacks",
        ""
      )
      .text();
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
    final var self = field.contains(".") ? field.substring(field.lastIndexOf('.') + 1) : field;
    final var variable = Character.toLowerCase(sourceCase.charAt(0)) + sourceCase.substring(1);
    return RefusalLayout.of(
      field +
        " cannot map " +
        sourceCase +
        ": it would match " +
        sourceCase +
        " to " +
        targetCase +
        " by name and never use " +
        named
    )
      .write(
        "case " + sourceCase + " " + variable + " -> " + others.getFirst() + ".map(" + variable + ");",
        "in a method of yours that switches on " + sourceRoot + ", used in place of " + self
      )
      .write("take the set(...) lines out of " + named, self + " then maps " + sourceCase + " by name")
      .text();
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
    // The source and the target side of one field are that field's row.
    if (sides.size() == 2 && sides.get(0).size() == 2 && sides.get(1).size() == 2) {
      final var read = sides.get(0);
      final var written = sides.get(1);
      layout.field(
        fieldOf(written.get(0)),
        written.get(1),
        read.get(1).equals(written.get(1)) ? read.get(0) : read.get(0) + ", " + withArticle(read.get(1))
      );
    } else for (final var side : sides) layout.side(side.toArray(String[]::new));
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
   * {@code message}, a refusal of the conversion a chain stands for, led by the field holding it
   * and in the chain's words: a sentence naming a form or an annotation a chain does not write is
   * left out, and the chain's own words are offered instead.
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
    return inChainWords(field, message, at, null);
  }

  /**
   * {@code message} in the chain's words, as {@link #inChainWords(String, String, TypesAt)}, where
   * a property the target gives no way to write, filled by name, is offered to {@code ignoring}:
   * {@code ignoringFrom} is what comes before the {@code .ignoring(...)} the refusal offers, empty
   * for a {@code mapStrict} chain and {@code mapStrict(Source.class) … } for a plain {@code map},
   * or null where no {@code ignoring} answers it.
   */
  public static String inChainWords(
    final String field,
    final String message,
    final TypesAt at,
    final String ignoringFrom
  ) {
    return inChainWords(field, message, at, ignoringFrom, Set.of());
  }

  /**
   * As {@link #inChainWords(String, String, TypesAt, String)}, where {@code writtenFrom} holds the
   * source properties, as {@code OrderDto.total}, that fill a property the target can write
   * elsewhere in the chain: an {@code ignoring} of one is refused, so none is offered.
   */
  public static String inChainWords(
    final String field,
    final String message,
    final TypesAt at,
    final String ignoringFrom,
    final Set<String> writtenFrom
  ) {
    return inChainWords(field, message, at, ignoringFrom, writtenFrom, Map.of());
  }

  /**
   * As {@link #inChainWords(String, String, TypesAt, String, Set)}, where {@code readByName} holds,
   * for each target property the chain fills from the source property of its name, as {@code
   * Order.total}, that source property, as {@code OrderDto::total}: a builder with no method for
   * such a property offers the {@code ignoring} of it.
   */
  public static String inChainWords(
    final String field,
    final String message,
    final TypesAt at,
    final String ignoringFrom,
    final Set<String> writtenFrom,
    final Map<String, String> readByName
  ) {
    final var unled = ENGINE_LEAD.matcher(message).replaceFirst("");
    final var unwritable = UNWRITABLE.matcher(unled);
    final var byName = READ_BY_NAME.matcher(unled);
    if (
      ignoringFrom != null &&
      at == null &&
      unwritable.lookingAt() &&
      byName.find() &&
      !writtenFrom.contains(byName.group(1).substring(0, byName.group(1).indexOf("::")) + "." + unwritable.group(1))
    ) {
      final var property = unwritable.group(1);
      final var bean = simple(unwritable.group(2));
      final var setter = "set" + Character.toUpperCase(property.charAt(0)) + property.substring(1);
      return RefusalLayout.of(field + " cannot write " + property + ": " + bean + " has no " + setter)
        .write(ignoringFrom + ".ignoring(" + byName.group(1) + ")", "leaves " + bean + "." + property + " alone")
        .write("public void " + setter + "(" + declaredAs(unled) + " " + property + ")", "in " + bean)
        .text();
    }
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
    final var container = containerRefusal(field, unled, at);
    if (container != null) return container;
    final var unbuilt = BUILDER_CANNOT_CARRY.matcher(unled);
    if (unbuilt.lookingAt()) {
      final var read = READ_BY_NAME.matcher(unled);
      final var missing = List.of(unbuilt.group(3).split(", "));
      var reads = ignoringFrom != null && read.find() ? List.of(read.group(1).split(",")) : null;
      if (ignoringFrom != null && reads == null) {
        final var named = new ArrayList<String>(missing.size());
        for (final var property : missing) {
          final var from = readByName.get(simple(unbuilt.group(1)) + "." + property);
          if (from != null) named.add(from);
        }
        if (named.size() == missing.size()) reads = named;
      }
      return builderCannotCarry(
        field,
        simple(unbuilt.group(1)),
        simple(unbuilt.group(2)),
        missing,
        reads != null && ignorable(reads, missing, writtenFrom) ? reads : null,
        ignoringFrom
      );
    }
    final var unnamedParameters = CONSTRUCTOR_PARAMETERS.matcher(unled);
    if (unnamedParameters.lookingAt()) {
      final var bean = simple(unnamedParameters.group(1));
      return RefusalLayout.of(
        field +
          " cannot build " +
          bean +
          ": its constructor's parameters " +
          unnamedParameters.group(2) +
          " are named after no property"
      )
        .write(UNKNOWN, "every parameter named after a property of " + bean)
        .write(UNKNOWN, "setters or a builder in " + bean)
        .text();
    }
    final var privateOnly = ONLY_PRIVATE_FIELDS.matcher(unled);
    if (privateOnly.lookingAt()) {
      final var bean = simple(privateOnly.group(1));
      return RefusalLayout.of(
        field +
          " cannot make " +
          withArticle(bean) +
          ": it has no setter, no builder and no constructor that takes its properties"
      )
        .write("public " + bean + "(" + UNKNOWN + ")", "its parameters named after its properties")
        .text();
    }
    return named(field, unled);
  }

  /**
   * Why a pair of generic classes given other arguments has no class to build, as the rules say it.
   */
  private static final Pattern UNBUILT = Pattern.compile(
    "and the target (\\S+) is (an? (?:interface|abstract class)), which telescope cannot build(, and the source maps" +
      " each value)?"
  );

  /**
   * The refusal of {@code from}, a generic class given type arguments, that has to become {@code
   * to}, given others, whose class {@code raw} is {@code kind}, an interface or an abstract class,
   * which telescope cannot build: where {@code maps}, the source's class has a {@code map} of its
   * own, which a lambda hands the mapper of what it holds; else a method of the application's.
   */
  private static String unbuiltWithArguments(
    final String field,
    final String filled,
    final String from,
    final String to,
    final String raw,
    final String kind,
    final boolean maps,
    final TypesAt at
  ) {
    final var head =
      field +
      " cannot fill " +
      filled +
      ": " +
      withArticle(from) +
      " has to become " +
      withArticle(to) +
      ", and " +
      raw +
      " is " +
      kind +
      ", which telescope cannot build";
    if (!maps || at == null || !at.top()) return typesRefused(
      head,
      at,
      null,
      "a method of yours that takes " + withArticle(from) + " and gives " + withArticle(to)
    );
    final var open = from.indexOf('<');
    final var held = from.substring(open + 1, from.lastIndexOf('>')).split(",")[0].trim();
    return RefusalLayout.of(head)
      .field(filledAt(at), at.targetType(), comesFromAt(at))
      .write(
        "." + setWord(at.target(), at.writer()) + ".from(s -> s." + at.reader() + "().map(" + UNKNOWN + "))",
        from.substring(0, open) + "'s own map, handed the mapper of " + withArticle(held)
      )
      .text();
  }

  /** Why a pair of generic classes cannot be given its arguments, as the shared rules say it. */
  private static final Pattern UNKNOWN_ARGUMENTS = Pattern.compile(
    "and the (source|target) (\\S+) is given (?:no type arguments|a wildcard) for its (\\S+)"
  );

  /**
   * The refusal of a property whose generic class, on the source side where {@code source}, says
   * nothing of the type its property {@code typed} holds: written raw, or given a wildcard that
   * names no one type.
   */
  private static String unknownArguments(
    final String field,
    final String filled,
    final boolean source,
    final String raw,
    final String typed,
    final TypesAt at
  ) {
    final var with = "with the class its " + typed + " are";
    if (at == null) return RefusalLayout.of(
      field + " cannot fill " + filled + ": " + withArticle(raw) + " does not say what it holds"
    )
      .write(raw + "<" + UNKNOWN + ">", "where " + raw + " is written, " + with)
      .text();
    final var shown = source ? at.sourceType() : at.targetType();
    return RefusalLayout.of(
      field +
        " cannot fill " +
        filledAt(at.written(), at) +
        ": " +
        (source ? at.source() + "." + at.read() : at.target() + "." + at.written()) +
        " is " +
        withArticle(shown) +
        " that does not say what it holds"
    )
      .field(filledAt(at), at.targetType(), comesFromAt(at))
      .write(
        raw + "<" + UNKNOWN + "> " + (source ? at.read() : at.written()),
        "in " + (source ? at.source() : at.target()) + ", " + with
      )
      .text();
  }

  /**
   * The refusal of the chain {@code field} filling {@code filled} where one side names {@code raw},
   * a generic class, with no type arguments, met where {@code at} says or at a place not known
   * where it is null: the class that writes it raw gives it the arguments.
   */
  private static String rawRefusal(final String field, final String filled, final String raw, final TypesAt at) {
    final var given = raw + "<" + UNKNOWN + ">";
    if (at == null) return RefusalLayout.of(
      field +
        " cannot fill " +
        filled +
        ": " +
        raw +
        " is written without <" +
        UNKNOWN +
        ">, so nothing says what it holds"
    )
      .write(given, "where " + raw + " is written")
      .text();
    // The side written raw is the one naming the class without arguments: where both sides name it,
    // the one written without <...>.
    final var bare = raw.replaceAll("<.*", "");
    final var sourceNames = at.sourceType().replaceAll("<.*", "").equals(bare);
    final var targetNames = at.targetType().replaceAll("<.*", "").equals(bare);
    final var sourceRaw = sourceNames && targetNames ? !at.sourceType().contains("<") : sourceNames || !targetNames;
    // The other side, written with its arguments, gives them to the line to write.
    final var other = sourceRaw ? at.targetType() : at.sourceType();
    final var arguments =
      other.replaceAll("<.*", "").equals(bare) && other.contains("<")
        ? other.substring(other.indexOf('<'))
        : "<" + UNKNOWN + ">";
    return RefusalLayout.of(
      field +
        " cannot fill " +
        filled +
        ": " +
        (sourceRaw ? at.source() + "." + at.read() : at.target() + "." + at.written()) +
        " is " +
        withArticle(bare) +
        " without <" +
        UNKNOWN +
        ">, so nothing says what it holds"
    )
      .field(filledAt(at), at.targetType(), comesFromAt(at))
      .write(
        bare + arguments + " " + (sourceRaw ? at.read() : at.written()),
        "in " + (sourceRaw ? at.source() : at.target())
      )
      .text();
  }

  /**
   * {@code message}, a refusal of a container the chain {@code field} makes, in the chain's words,
   * met where {@code at} says or at a place not known where it is null; or null where {@code
   * message} is no refusal of a container this knows.
   */
  private static String containerRefusal(final String field, final String message, final TypesAt at) {
    final var keyless = KEYLESS.matcher(message);
    if (keyless.lookingAt()) {
      final var declared = simple(keyless.group(1));
      final var bare = declared.replaceAll("<.*", "");
      final var held = bare.endsWith("Map") ? "the enum of its keys" : "the enum it holds";
      if (at == null) return RefusalLayout.of(
        field +
          " cannot make " +
          withArticle(bare) +
          ": it is written without <" +
          UNKNOWN +
          ">, so " +
          held +
          " is not known"
      )
        .write(bare + "<" + UNKNOWN + (bare.endsWith("Map") ? ", " + UNKNOWN : "") + ">", "its enum named")
        .text();
      final var arguments = at.sourceType().indexOf('<');
      return RefusalLayout.of(
        field +
          " cannot make " +
          filledAt(at.written(), at) +
          ": " +
          at.target() +
          "." +
          at.written() +
          " is " +
          withArticle(bare) +
          " without <" +
          UNKNOWN +
          ">, so " +
          held +
          " is not known"
      )
        .field(filledAt(at), at.targetType(), comesFromAt(at))
        .write(
          bare +
            (arguments < 0
              ? "<" + UNKNOWN + (bare.endsWith("Map") ? ", " + UNKNOWN : "") + ">"
              : at.sourceType().substring(arguments)) +
            " " +
            at.written(),
          "in " + at.target()
        )
        .text();
    }
    final var unorderedSet = UNORDERED_ELEMENT.matcher(message);
    if (unorderedSet.lookingAt()) return unordered(
      field,
      unorderedSet.group(1),
      simple(unorderedSet.group(3)),
      at,
      "Set"
    );
    final var unorderedMap = UNORDERED_KEY.matcher(message);
    if (unorderedMap.lookingAt()) return unordered(
      field,
      unorderedMap.group(1),
      simple(unorderedMap.group(3)),
      at,
      "Map"
    );
    final var comparatorless = COMPARATORLESS.matcher(message);
    if (comparatorless.lookingAt()) {
      final var impl = simple(comparatorless.group(1));
      final var bare = impl.replaceAll("<.*", "");
      final var layout = RefusalLayout.of(
        field +
          " cannot make " +
          (at == null ? withArticle(bare) : filledAt(at.written(), at)) +
          ": " +
          bare +
          " keeps an order, and has no constructor that takes a Comparator"
      );
      if (at != null) layout.field(filledAt(at), at.targetType(), comesFromAt(at));
      return layout
        .write(
          "public " + bare + "(Comparator<? super " + UNKNOWN + "> order)",
          "in " + bare + ", the class of what it holds"
        )
        .text();
    }
    final var keys = KEYS_DIFFER.matcher(message);
    if (keys.lookingAt()) {
      if (at == null) return RefusalLayout.of(
        field + " cannot fill " + keys.group(1).replace("[*]", "") + ": the two maps have keys of different classes"
      )
        .write(
          ".set(" + UNKNOWN + ").from(" + UNKNOWN + ", " + UNKNOWN + ")",
          "a static method of yours that takes the one map and gives the other"
        )
        .text();
      // Maps a container holds are keyed by the first type argument of what it holds.
      final var targetKeys = at.element()
        ? firstArgument(firstArgument(at.targetType()))
        : firstArgument(at.targetType());
      final var sourceKeys = at.element()
        ? firstArgument(firstArgument(at.sourceType()))
        : firstArgument(at.sourceType());
      return typesLayout(
        field +
          " cannot fill " +
          filledAt(keys.group(1), at) +
          ": " +
          (at.element() ? "the keys of its maps are " : "its keys are ") +
          targetKeys +
          ", and " +
          (at.element() ? "those of " : "the keys of ") +
          at.source() +
          "." +
          at.read() +
          " are " +
          sourceKeys,
        at,
        null,
        "a static method of yours that takes the " + at.sourceType() + " and gives " + withArticle(at.targetType())
      ).text();
    }
    final var unwritable = UNWRITABLE.matcher(message);
    if (unwritable.lookingAt()) {
      final var property = unwritable.group(1);
      final var bean = simple(unwritable.group(2));
      final var setter = "set" + Character.toUpperCase(property.charAt(0)) + property.substring(1);
      final var known = at != null && at.written().equals(property);
      final var layout = RefusalLayout.of(field + " cannot write " + property + ": " + bean + " has no " + setter);
      if (known) layout.field(filledAt(at), at.targetType(), comesFromAt(at));
      return layout
        .write(
          "public void " + setter + "(" + (known ? at.targetType() : declaredAs(message)) + " " + property + ")",
          "in " + bean
        )
        .text();
    }
    final var generic = GENERIC_PAIR.matcher(message);
    if (generic.lookingAt()) {
      final var source = simple(generic.group(2)).replaceAll("<.*", "");
      final var target = simple(generic.group(3)).replaceAll("<.*", "");
      final var why = generic.group(4);
      final var filled = at == null ? generic.group(1).replace("[*]", "") : at.written();
      if (why.endsWith(" is given no type arguments")) return rawRefusal(
        field,
        filled,
        simple(why.substring(4, why.indexOf(" is given"))),
        at
      );
      final var unbuilt = UNBUILT.matcher(why);
      if (unbuilt.matches()) return unbuiltWithArguments(
        field,
        at == null ? filled : filledAt(at.written(), at),
        simple(generic.group(2)),
        simple(generic.group(3)),
        simple(unbuilt.group(1)),
        unbuilt.group(2),
        unbuilt.group(3) != null,
        at
      );
      final var unknown = UNKNOWN_ARGUMENTS.matcher(why);
      if (unknown.matches()) return unknownArguments(
        field,
        filled,
        unknown.group(1).equals("source"),
        simple(unknown.group(2)),
        unknown.group(3),
        at
      );
      final var from = simple(generic.group(2));
      final var to = simple(generic.group(3));
      final var head =
        field +
        " cannot fill " +
        (at == null ? filled : filledAt(at.written(), at)) +
        ": " +
        withArticle(from) +
        " has to become " +
        withArticle(to) +
        ", and telescope does not know how to build " +
        withArticle(target);
      if (at == null) return RefusalLayout.of(head)
        .write(
          ".set(" + UNKNOWN + ").from(" + UNKNOWN + ", " + UNKNOWN + ")",
          "a method of yours that takes the " + from + " and gives " + withArticle(to)
        )
        .text();
      return typesLayout(
        head,
        at,
        null,
        "a method of yours that takes the " + at.sourceType() + " and gives " + withArticle(at.targetType())
      ).text();
    }
    final var outside = CASE_OUTSIDE.matcher(message);
    if (outside.lookingAt()) {
      final var component = simple(outside.group(2));
      final var caseName = simple(outside.group(3));
      final var gives = simple(outside.group(4));
      final var property = at == null ? outside.group(1).replace("[*]", "") : at.written();
      final var raw = component.replaceAll("<.*", "");
      final var layout = RefusalLayout.of(
        field +
          " cannot map " +
          caseName +
          ": " +
          property +
          " is " +
          withArticle(component) +
          ", and " +
          caseName +
          " is " +
          withArticle(raw + gives)
      );
      if (at != null) layout.field(filledAt(at), at.targetType(), comesFromAt(at));
      return layout
        .write(
          caseName + "<T> implements " + raw + "<T>",
          "in " + caseName + ", or " + caseName + " out of the permits"
        )
        .text();
    }
    final var abstractContainer = NO_INSTANCE.matcher(message);
    if (abstractContainer.lookingAt()) {
      final var declared = simple(abstractContainer.group(1));
      final var built = simple(abstractContainer.group(2));
      final var layout = RefusalLayout.of(
        field +
          " cannot make " +
          (at == null ? withArticle(declared) : at.written()) +
          ": " +
          withArticle(declared) +
          " has no instance of its own, and " +
          withArticle(built) +
          " is not one"
      );
      if (at == null) return layout
        .write(UNKNOWN, "a class that is " + withArticle(declared) + ", in its place")
        .text();
      return layout
        .field(filledAt(at), at.targetType(), comesFromAt(at))
        .write(UNKNOWN + " " + at.written(), "in " + at.target() + ", a class that is " + withArticle(declared))
        .text();
    }
    return null;
  }

  /**
   * The first of the type arguments {@code type} is written with, as {@code String} of {@code
   * Map<String, Integer>}; {@code …} where it is written without any.
   */
  private static String firstArgument(final String type) {
    final var open = type.indexOf('<');
    if (open < 0) return UNKNOWN;
    var depth = 0;
    for (var i = open + 1; i < type.length(); i++) {
      final var c = type.charAt(i);
      if (c == '<') depth++;
      else if ((c == '>' && depth-- == 0) || (c == ',' && depth == 0)) return type.substring(open + 1, i).strip();
    }
    return UNKNOWN;
  }

  /**
   * The refusal of a sorted {@code kind}, {@code Set} or {@code Map}, of the property {@code
   * property}, whose element or key {@code type} is not {@code Comparable}.
   */
  private static String unordered(
    final String field,
    final String property,
    final String type,
    final TypesAt at,
    final String kind
  ) {
    final var layout = RefusalLayout.of(
      field +
        " cannot order " +
        (at == null ? property.replace("[*]", "") : at.written()) +
        ": " +
        type +
        " is not Comparable"
    );
    if (at != null) layout.field(filledAt(at), at.targetType(), comesFromAt(at));
    layout.write(type + " implements Comparable<" + type + ">", "in " + type);
    final var arguments = at == null ? -1 : at.targetType().indexOf('<');
    if (arguments < 0) return layout.text();
    return layout.write(kind + at.targetType().substring(arguments) + " " + at.written(), "in " + at.target()).text();
  }

  /** {@link PairingMessages#noKeyClass}: the container declared without its key type. */
  private static final Pattern KEYLESS = Pattern.compile(
    "(?:field '[^']+': )?(?:Deep map: )?(\\S+) is built from the class of its keys, and this declaration names none"
  );

  /** {@link PairingMessages#unorderableSortedElement}: the property, the set and its element. */
  private static final Pattern UNORDERED_ELEMENT = Pattern.compile(
    "component '([^']+)' is a (.+?), a sorted set whose element (\\S+) does not implement Comparable"
  );

  /** {@link PairingMessages#unorderableSortedKey}: the property, the map and its key. */
  private static final Pattern UNORDERED_KEY = Pattern.compile(
    "component '([^']+)' is a (.+?), a sorted map whose key (\\S+) does not implement Comparable"
  );

  /** {@link PairingMessages#noComparatorConstructor}: the class built. */
  private static final Pattern COMPARATORLESS = Pattern.compile(
    "(?:field '[^']+': )?(?:Deep map: )?(\\S+) declares no public constructor taking a Comparator"
  );

  /** {@link PairingMessages#incompatibleMapKeys}: the property. */
  private static final Pattern KEYS_DIFFER = Pattern.compile("component '([^']+)' has incompatible Map key types");

  /**
   * {@link PairingMessages#genericArgumentsDiffer} and {@link
   * PairingMessages#sealedArgumentsDiffer}: the property, the source and target types, and why they
   * do not pair.
   */
  private static final Pattern GENERIC_PAIR = Pattern.compile(
    "component '([^']+)' pairs (.+?) with (.+?), (and the (?:source|target) \\S+ is given (?:no type arguments|a" +
      " wildcard) for its \\S+|and the target \\S+ is an? (?:interface|abstract class), which telescope cannot" +
      " build(?:, and the source maps each value)?|and \\S+ is given no type arguments|and \\S+ declares no type" +
      " variables|and a wildcard among their type arguments names no one type|(?:generic classes|sealed" +
      " interfaces) whose type arguments are not the same, one by one)\\. A (?:generic class|case) converts"
  );

  /**
   * {@link PairingMessages#caseOutsideArguments}: the property, its type, the case and the type
   * arguments the case gives the interface.
   */
  private static final Pattern CASE_OUTSIDE = Pattern.compile(
    "component '([^']+)' is a (.+?), and its case (\\S+) gives the interface the type arguments (.+?), which are" +
      " not the component's"
  );

  /** {@link PairingMessages#builderCannotCarry}: the class, its builder and what it cannot take. */
  private static final Pattern BUILDER_CANNOT_CARRY = Pattern.compile(
    "(?:field '[^']+': )?Cannot write (\\S+): its builder (\\S+) has no member that takes \\[([^\\]]*)\\]"
  );

  /** {@link PairingMessages#constructorParametersNotProperties}: the class and its parameters. */
  private static final Pattern CONSTRUCTOR_PARAMETERS = Pattern.compile(
    "(?:field '[^']+': )?Cannot write (\\S+) through its constructor: the parameters (\\[[^\\]]*\\])"
  );

  /** {@link PairingMessages#onlyPrivateFields}: the class. */
  private static final Pattern ONLY_PRIVATE_FIELDS = Pattern.compile(
    "(?:field '[^']+': )?Cannot write (\\S+): it has a no-arg constructor but no public setters"
  );

  /**
   * A class {@code bean} built through its builder, {@code builder}, which has no member taking the
   * properties {@code missing}, with no constructor or setters to write them instead.
   */
  public static String builderCannotCarry(
    final String field,
    final String bean,
    final String builder,
    final List<String> missing
  ) {
    return builderCannotCarry(field, bean, builder, missing, null, null);
  }

  /**
   * As {@link #builderCannotCarry(String, String, String, List)}, where every property {@code
   * missing} names is filled by name from the source property {@code read} names at its place, as
   * {@code Order::total}, which {@code ignoring} may name so the target's getter is left alone;
   * {@code ignoringFrom} is what comes before that {@code .ignoring(...)}, as {@link
   * #inChainWords(String, String, TypesAt, String)} takes it. Either null offers no {@code
   * ignoring}.
   */
  public static String builderCannotCarry(
    final String field,
    final String bean,
    final String builder,
    final List<String> missing,
    final List<String> read,
    final String ignoringFrom
  ) {
    final var layout = RefusalLayout.of(
      field + " cannot build " + bean + ": its builder has no method for " + String.join(" and ", missing)
    );
    for (final var property : missing) {
      final var line = "public " + builder + " " + property + "(" + UNKNOWN + " " + property + ")";
      if (property.equals(missing.getFirst())) layout.write(line, "in " + builder);
      else layout.and(line, "in " + builder);
    }
    if (read != null && ignoringFrom != null && read.size() == missing.size()) {
      final var places = new ArrayList<String>(missing.size());
      for (final var property : missing) places.add(bean + "." + property);
      layout.write(
        ignoringFrom + ".ignoring(" + String.join(", ", read) + ")",
        "leaves " + String.join(" and ", places) + " alone"
      );
    }
    return layout.write(UNKNOWN, "a constructor of every property of " + bean + ", or setters").text();
  }

  /**
   * Whether an {@code ignoring} of every source property {@code reads} names, as {@code
   * OrderDto::total}, each filling the property of {@code missing} at its place, is taken: none of
   * them, as {@code OrderDto.total}, is among {@code writtenFrom}, which fill a property the target
   * can write elsewhere.
   */
  private static boolean ignorable(
    final List<String> reads,
    final List<String> missing,
    final Set<String> writtenFrom
  ) {
    for (var i = 0; i < reads.size(); i++) {
      final var read = reads.get(i);
      if (writtenFrom.contains(read.substring(0, read.indexOf("::")) + "." + missing.get(i))) return false;
    }
    return true;
  }

  /** The type an unwritable property is declared as, as the engine names it. */
  private static final Pattern DECLARED_AS = Pattern.compile(" It is declared as (.+?)\\.(?= It is read by name| ?$)");

  /**
   * The type {@code message}, a refusal of a property no member writes, declares it as, else {@code
   * …}.
   */
  private static String declaredAs(final String message) {
    final var declared = DECLARED_AS.matcher(message);
    return declared.find() ? declared.group(1) : UNKNOWN;
  }

  /** The source property an unwritable property is read from by name, as the engine names it. */
  private static final Pattern READ_BY_NAME = Pattern.compile(" It is read by name from (\\S+)\\.$");

  /** {@link PairingMessages#beanPropertyUnwritable}, built the one way a chain builds it. */
  private static final Pattern UNWRITABLE = Pattern.compile(
    "(?:[\\w$.<>]+ → [\\w$.<>]+: )?the mapper writes '([^']+)' into (\\S+), and the way it is built writes no '[^']+'" +
      " into it"
  );

  /** {@link PairingMessages#noDefaultImplementation}: the class declared and the class built. */
  private static final Pattern NO_INSTANCE = Pattern.compile(
    "(?:field '[^']+': )?(?:Deep map: )?(\\S+) has no instance of its own, and the class a rebuild builds in its" +
      " place, ([^,]+), is not"
  );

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

  /**
   * The case {@code caseName} of the sealed {@code sealed} the chain {@code field} converts, which
   * converts into a case of the target only by its property names, since a chain names no mapper
   * for a case.
   */
  public static String caseUnconverted(final String field, final String caseName, final String sealed) {
    return RefusalLayout.of(
      field +
        " cannot map " +
        caseName +
        ": it is a case of " +
        sealed +
        ", and nothing here says what " +
        withArticle(sealed) +
        " becomes"
    )
      .write(
        ".set(" + UNKNOWN + ").from(" + UNKNOWN + ", " + UNKNOWN + ")",
        "a method of yours that takes the " + sealed
      )
      .text();
  }

  /**
   * The field {@code at} fills, as {@code explain()} writes it: below its place, as {@code
   * checkout.deliverOn}.
   */
  static String filledAt(final TypesAt at) {
    return (at.place() == null || at.place().isEmpty() ? "" : at.place() + ".") + at.written();
  }

  /**
   * What the field {@code at} fills comes from, as {@code explain()} says it: the source's place,
   * and its type after it where the two sides' types differ, as {@code Shipment.shippedOn, a
   * LocalDate}.
   */
  static String comesFromAt(final TypesAt at) {
    final var place = at.source() + "." + at.read();
    return at.sourceType().equals(at.targetType()) ? place : place + ", " + withArticle(at.sourceType());
  }

  /**
   * Where a property's two types met, for a refusal of them: the property {@code read} of the class
   * {@code source}, read by its method {@code reader} and declared as {@code sourceType}, written
   * as the property {@code written} of {@code target}, which the chain names by {@code writer} and
   * which is declared as {@code targetType}. {@code top} where the two classes are the chain's own,
   * so a word of it can fill the property; {@code element} where the refused types are what the two
   * containers hold. {@code variables}, where either side declares the property as a type variable
   * of its class, says how the two variables differ, as {@code it is the first type of Pair and the
   * second of PairView}; else it is null. {@code place} is where the class {@code target} sits
   * below the chain's own target, as {@code checkout}, empty at the top; {@code outer}, below it,
   * the line of the chain's own pair naming a mapper for what holds it, or null; and {@code cases},
   * where the property read holds a sealed interface and the one written a class, the cases of the
   * interface, else null; {@code intoInterface} where the property written holds an interface of
   * the application that is not sealed.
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
    boolean element,
    String variables,
    String place,
    Outer outer,
    List<String> cases,
    boolean intoInterface
  ) {}

  /**
   * A line of a chain's own pair naming a mapper for one of its properties, {@code line}, as {@code
   * .set(BatchOrder::checkout).from(Batch::checkout, …)} or {@code .each(Order::getItems, …)}, and
   * the classes that mapper converts, {@code source} into {@code target}.
   */
  public record Outer(String line, String source, String target) {}

  /**
   * The refusal of the types of a property, {@code head} its first line, laid out with the sides
   * {@code at} names where it is known, and the line to write: at the chain's own pair a step in
   * {@code from}, {@code step}, or a method {@code note} describes where {@code step} is null;
   * below it, the same line in a mapper of the pair holding the property, named on the line of the
   * chain's own pair where that is known, or, where the two differ in their type variables, the one
   * type on both sides.
   */
  private static RefusalLayout typesLayout(final String head, final TypesAt at, final String step, final String note) {
    final var unknown = RefusalLayout.UNKNOWN;
    final var layout = RefusalLayout.of(head);
    if (at == null) return layout.write(".set(" + unknown + ").from(" + unknown + ", " + unknown + ")", note);
    layout.field(filledAt(at), at.targetType(), comesFromAt(at));
    final var written = step == null || at.element() ? unknown : step;
    final var line =
      "." + setWord(at.target(), at.writer()) + ".from(" + at.source() + "::" + at.reader() + ", " + written + ")";
    final var what = at.element() ? "a method of yours that makes the " + at.targetType() : note;
    if (at.top()) return layout.write(line, what);
    // Two type variables, or a variable and a fixed type, differ in the classes, not in a value.
    if (at.variables() != null) return layout.write(at.sourceType() + " " + at.written(), "in " + at.target());
    final var outer = at.outer();
    if (outer == null) return layout.write(line, "in a mapper of " + at.source() + " to " + at.target() + ": " + what);
    final var same = outer.source().equals(at.source()) && outer.target().equals(at.target());
    return layout
      .write(outer.line(), "a mapper of " + outer.source() + " to " + outer.target())
      .with(line, (same ? "in that mapper: " : "in a mapper of " + at.source() + " to " + at.target() + ": ") + what);
  }

  private static String typesRefused(final String head, final TypesAt at, final String step, final String note) {
    return typesLayout(head, at, step, note).text();
  }

  /**
   * The property a refusal of its types names in its first line: the one written, below the chain's
   * own target by its place, where {@code at} is known, else {@code property}, the one read,
   * without the {@code [*]} of its elements.
   */
  private static String filledAt(final String property, final TypesAt at) {
    if (at == null) return property.replace("[*]", "");
    return at.place().isEmpty() ? at.written() : at.place() + "." + at.written();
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
    final var fromBare = simple(from).replaceAll("<.*", "");
    final var toBare = simple(to).replaceAll("<.*", "");
    if (fromBare.equals(toBare) && simple(from).contains("<") != simple(to).contains("<")) {
      return rawRefusal(field, filledAt(property, at), fromBare, at);
    }
    if (at != null && at.intoInterface()) {
      return typesRefused(
        field +
          " cannot fill " +
          filledAt(property, at) +
          ": " +
          toBare +
          " is an interface, so there is no class to make from " +
          withArticle(simple(from)),
        at,
        null,
        "a method of yours that takes " + withArticle(simple(from)) + " and gives " + withArticle(simple(to))
      );
    }
    if (at != null && at.cases() != null) {
      final var sealed = simple(from).replaceAll("<.*", "");
      final var into = simple(to).replaceAll("<.*", "");
      return typesLayout(
        field +
          " cannot fill " +
          filledAt(property, at) +
          ": " +
          sealed +
          " is a sealed interface, and " +
          into +
          " is one class",
        at,
        null,
        "a method of yours that switches on " + sealed + " and gives " + withArticle(into)
      )
        .write("sealed interface " + into + " permits " + UNKNOWN, "a case of " + into + " " + forEach(at.cases()))
        .text();
    }
    return typesRefused(
      field +
        " cannot fill " +
        filledAt(property, at) +
        ": " +
        (at != null && at.variables() != null
          ? at.variables()
          : "nothing turns " + withArticle(simple(from)) + " into " + withArticle(simple(to))),
      at,
      null,
      "a method of yours that takes " + withArticle(simple(from))
    );
  }

  /** {@code cases} each led by {@code for}, as {@code for Card and for PayPal}. */
  private static String forEach(final List<String> cases) {
    final var each = new ArrayList<String>(cases.size());
    for (final var name : cases) each.add("for " + name);
    return listed(each);
  }

  /**
   * {@code names}, each with its article, the last after {@code or}, as {@code a Card or a PayPal}.
   */
  private static String orOf(final List<String> names) {
    final var each = new ArrayList<String>(names.size());
    for (final var name : names) each.add(withArticle(name));
    if (each.size() == 1) return each.getFirst();
    return String.join(", ", each.subList(0, each.size() - 1)) + " or " + each.getLast();
  }

  /**
   * The field a place names, as {@code explain()} writes it: {@code items} of {@code Order.items};
   * a place led by no class is the field already.
   */
  private static String fieldOf(final String place) {
    final var dot = place.indexOf('.');
    return dot > 0 && Character.isUpperCase(place.charAt(0)) ? place.substring(dot + 1) : place;
  }

  /**
   * The sealed interface {@code sealed}, whose cases are {@code cases}, converted by the chain
   * {@code field} into the class {@code target}, whose property {@code property}, named by {@code
   * accessor} and declared as {@code type}, the case {@code lacking} has not: one class holds no
   * case of its own, so a method of the reader's switches on the cases for that property, or the
   * class becomes a sealed interface of its own.
   */
  public static String sealedIntoClass(
    final String field,
    final String sealed,
    final List<String> cases,
    final String target,
    final String property,
    final String accessor,
    final String type,
    final String lacking
  ) {
    final var holder =
      field.contains(".") && !field.contains("(") ? field.substring(0, field.lastIndexOf('.')) : UNKNOWN;
    return RefusalLayout.of(
      field + " cannot map " + sealed + ": it is a sealed interface, and " + target + " is one class"
    )
      .field(
        property,
        type,
        "nothing: " + withArticle(sealed) + " is " + orOf(cases) + ", and " + lacking + " has no " + property
      )
      .write(
        "." + setWord(target, accessor) + ".from(" + holder + "::" + UNKNOWN + ")",
        "a static method of yours that takes the " + sealed + ", switches on it and gives the " + type
      )
      .write("sealed interface " + target + " permits " + UNKNOWN, "a case of " + target + " " + forEach(cases))
      .text();
  }

  /**
   * The class {@code type} the chain {@code field} builds, which is {@code what}, {@code abstract}
   * or {@code an interface}, so nothing can make one.
   */
  public static String cannotMake(final String field, final String type, final String what) {
    final var layout = RefusalLayout.of(field + " cannot make " + withArticle(type) + ": it is " + what).write(
      UNKNOWN,
      "a record or a class with a builder, a constructor of its fields or setters, in place of " + type
    );
    if (what.equals("an interface")) layout.write(
      "sealed interface " + type + " permits " + UNKNOWN,
      "each case mapped to a case"
    );
    return layout.text();
  }

  /**
   * The JDK class {@code type} the chain {@code field} would make for the property {@code written}
   * of {@code owner} from {@code read} of {@code source}, a {@code sourceType}, as it makes a
   * record or a bean of its own: nobody can give a JDK class a way to be built, so the value is
   * made in a step, written on the chain where {@code top} says the pair is its own, and in a
   * mapper of the pair the chain names otherwise. {@code writer} and {@code reader} are the
   * accessors naming the two properties.
   */
  public static String jdkClassUnmade(
    final String field,
    final String owner,
    final String written,
    final String writer,
    final String source,
    final String read,
    final String reader,
    final String sourceType,
    final String type,
    final boolean top
  ) {
    final var step = ".set(" + owner + "::" + writer + ").from(" + source + "::" + reader + ", " + UNKNOWN + ")";
    return RefusalLayout.of(
      field +
        " cannot make " +
        withArticle(type) +
        " for " +
        owner +
        "." +
        written +
        ": telescope builds no class of the JDK from the properties of another"
    )
      .field(written, type, source + "." + read + ", " + withArticle(sourceType))
      .write(
        step,
        top
          ? "a step of yours that makes the " + type
          : "in the mapper of " +
            source +
            " into " +
            owner +
            " this chain names, a step of yours that makes the " +
            type
      )
      .text();
  }

  /**
   * The class {@code type} the chain {@code field} builds, which has no record constructor, no
   * builder, no constructor whose parameters are named after its fields and no setters.
   */
  public static String cannotBuild(final String field, final String type) {
    return RefusalLayout.of(
      field + " cannot make " + withArticle(type) + ": it has no builder, no constructor of its fields and no setters"
    )
      .write("public " + type + "(" + UNKNOWN + ")", "its parameters named after its fields")
      .text();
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
    if ((from.equals("double") || from.equals("java.lang.Double")) && to.equals("java.math.BigDecimal")) {
      return typesRefused(
        field + " cannot fill " + filledAt(property, at) + ": a double is no exact decimal, and a BigDecimal is one",
        at,
        "BigDecimal::valueOf",
        "the double's shortest decimal; NaN and infinity throw"
      );
    }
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

  /** The lead the engine gives a refusal of a pair, as {@code Deep map A → B: }. */
  private static final Pattern ENGINE_LEAD = Pattern.compile(
    "^Deep map(?: [\\w$.<>?, \\[\\]]+ → [\\w$.<>?, \\[\\]]+)?: "
  );

  /**
   * Two words of a chain filling the property {@code property} of {@code target}, which a chain
   * names by {@code accessor}; {@code kinds} are the two words, as {@code from} or {@code each}.
   */
  public static String filledTwice(
    final String field,
    final String target,
    final String property,
    final String accessor,
    final List<String> kinds
  ) {
    final var layout = RefusalLayout.of(field + " fills " + property + " twice");
    for (final var kind : kinds) {
      layout.field(
        property,
        null,
        kind.equals("each")
          ? ".each(" + target + "::" + accessor + ", " + UNKNOWN + ")"
          : "." + setWord(target, accessor) + "." + kind + "(" + UNKNOWN + ")"
      );
    }
    return layout.write("one of the two", "").text();
  }

  /**
   * An {@code each} filling {@code target}'s collection, declared as {@code declared} or null, from
   * a source collection of its name that {@code source} lacks; {@code taken} is the class the
   * mapper {@code each} names takes.
   */
  public static String eachUnread(
    final String field,
    final String source,
    final String target,
    final String property,
    final String declared,
    final String taken
  ) {
    final var open = declared == null ? -1 : declared.indexOf('<');
    final var single = open > 0 && !declared.substring(open).contains(",");
    return RefusalLayout.of(field + " cannot fill " + property + ": " + source + " has no " + property)
      .field(property, declared, "nothing: " + source + " has no " + property)
      .write((single ? declared.substring(0, open) + "<" + taken + ">" : UNKNOWN) + " " + property, "in " + source)
      .text();
  }

  /**
   * An {@code each} naming the property {@code property} of {@code owner}, of type {@code type},
   * which holds no list, set or map; {@code offer} is the {@code each} of a property that holds
   * what the mapper takes, with what it holds, or null where none does.
   */
  public static String eachOfOne(
    final String field,
    final String owner,
    final String property,
    final String type,
    final Offer offer,
    final String target,
    final String made
  ) {
    final var layout = RefusalLayout.of(
      field +
        " cannot use each for " +
        property +
        ": " +
        owner +
        "." +
        property +
        " is " +
        withArticle(type) +
        ", and each takes a list, a set or a map"
    );
    if (offer != null) return layout.write(offer.line(), offer.note()).text();
    return layout
      .write(
        ".each(" + target + "::" + UNKNOWN + ", " + UNKNOWN + ")",
        "a property of " + target + " that holds " + made
      )
      .text();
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
    return RefusalLayout.of(
      field +
        " cannot convert each element of " +
        read +
        ": " +
        (kinds
          ? "the two maps have keys of different classes"
          : read + " is " + withArticle(kindOf(gives)) + ", and " + written + " is " + withArticle(kindOf(holds)))
    )
      .field(fieldOf(written), holds, read + ", " + withArticle(gives))
      .write(UNKNOWN, kinds ? "one class of keys on both sides" : "a list or a set on both sides, or a map on both")
      .text();
  }

  /** The class of a container {@code type} is written as, without its type arguments. */
  private static String kindOf(final String type) {
    return type.replaceAll("<.*", "");
  }

  /**
   * {@code word} converting each element of {@code read}, of {@code gives}, into {@code written},
   * of {@code holds}, where an element is a wildcard or a type variable, of no class a mapper takes
   * or makes. {@code line}, where not null, is the word that converts each element itself.
   */
  public static String eachUnnamed(
    final String field,
    final String word,
    final String read,
    final String gives,
    final String written,
    final String holds,
    final String line
  ) {
    final var layout = RefusalLayout.of(
      field +
        " cannot use " +
        word +
        " for " +
        read +
        ": its elements are of no class of their own, and a mapper takes a class of yours"
    ).field(fieldOf(written), holds, read + ", " + withArticle(gives));
    if (line == null) return layout.write(UNKNOWN, "a class for the elements of both").text();
    return layout.write(line, "one lambda that makes the whole list").text();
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
    return RefusalLayout.of(
      field +
        " cannot fill " +
        place +
        ": the mapper of " +
        taken +
        " to " +
        made +
        " makes " +
        ApplyWording.article(madeAs) +
        ", and " +
        place +
        " is " +
        ApplyWording.article(holds)
    )
      .write(UNKNOWN, "a mapper that makes " + ApplyWording.article(holds))
      .text();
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
    final var layout = RefusalLayout.of(
      field +
        " cannot check " +
        place +
        ": a mapper of " +
        taken +
        " to " +
        made +
        " cannot say that it gives " +
        withArticle(holds)
    );
    return (
      step == null
        ? layout.write(UNKNOWN, "the same type arguments on both sides, or a mapper of a class that is not generic")
        : layout.write("." + step, "a lambda, which Java checks against the " + holds)
    ).text();
  }

  /**
   * A container {@code read}, of {@code gives}, read into {@code place}, the property {@code
   * property} of {@code target}, holding one {@code holds}; {@code optional} where the container is
   * an {@code Optional}. {@code line} is the lambda that picks the one value, and {@code container}
   * the property declared as the container's kind, or null where there is none to propose.
   */
  public static String severalIntoOne(
    final String field,
    final String read,
    final String gives,
    final String place,
    final String property,
    final String holds,
    final boolean optional,
    final String line,
    final String container,
    final String target
  ) {
    final var layout = RefusalLayout.of(
      field +
        " cannot fill " +
        property +
        ": " +
        read +
        " is " +
        ApplyWording.article(gives) +
        ", and " +
        property +
        " holds one " +
        holds
    )
      .field(fieldOf(place), holds, read + ", " + ApplyWording.article(gives))
      .write(line, optional ? "the mapper of the value, null where it is empty" : "a lambda that picks the one value");
    if (container != null) layout.write(container, "in " + target);
    return layout.text();
  }

  /**
   * A {@code from(step, MAPPER)} filling property {@code property} of {@code owner}, which the
   * owner types by its type variable {@code variable}: whoever names the owner's type arguments may
   * make it narrower than {@code made}, the class the mapper makes.
   */
  public static String variableTarget(
    final String field,
    final String owner,
    final String property,
    final String variable,
    final String made
  ) {
    return RefusalLayout.of(
      field +
        " cannot fill " +
        property +
        ": " +
        owner +
        "." +
        property +
        " is " +
        withArticle(variable) +
        ", and " +
        withArticle(variable) +
        " may be a subclass of the " +
        made +
        " the mapper makes"
    )
      .write(made + " " + property, "in " + owner)
      .text();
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
    return RefusalLayout.of(
      field +
        " cannot use the mapper in from(...) for " +
        property +
        ": it " +
        verb +
        " " +
        withArticle(element) +
        ", and " +
        owner +
        "." +
        property +
        " is " +
        ApplyWording.article(type)
    )
      .write(".from(" + UNKNOWN + ", " + UNKNOWN + ")", "a mapper that " + verb + " " + ApplyWording.article(type))
      .text();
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
    return RefusalLayout.of(
      field +
        " cannot convert " +
        property +
        ": the mapper " +
        word +
        " names " +
        verb +
        " " +
        element +
        ", and " +
        owner +
        "." +
        property +
        " is " +
        ApplyWording.article(type)
    )
      .write(
        "." + word + "(" + UNKNOWN + ", " + UNKNOWN + ")",
        "a mapper that " + verb + " what " + owner + "." + property + " holds"
      )
      .text();
  }

  /**
   * A {@code from} whose last step is a lambda with a typed parameter, which Java checked against
   * no property: the overload taking a lambda it checks is chosen only for one whose parameter is
   * not typed.
   */
  public static String lambdaTyped(final String field, final String word, final String source) {
    return RefusalLayout.of(field + " cannot read the lambda for " + filledBy(word) + ": its parameter has a type")
      .write(
        "." + word.replace(".from(...)", ".from(" + parameterOf(source) + " -> " + UNKNOWN + ")"),
        "the parameter without its type"
      )
      .text();
  }

  /**
   * The property a word written as {@code set(Receipt::getTotal).from(...)} fills, as {@code
   * total}.
   */
  private static String filledBy(final String word) {
    final var head = word.substring(word.indexOf('(') + 1, word.indexOf(')'));
    return head.contains("::") ? propertyOf(head) : head;
  }

  /** The name of a lambda's parameter that holds a {@code source}, as {@code o} for an Order. */
  private static String parameterOf(final String source) {
    return source.isEmpty() ? "s" : String.valueOf(Character.toLowerCase(source.charAt(0)));
  }

  /**
   * A {@code from} given a lambda the generated mapper cannot name the type of: it gives a private
   * class, an anonymous one, or a type only a wildcard stands for.
   */
  public static String lambdaUnreachable(final String field, final String word) {
    return RefusalLayout.of(
      field +
        " cannot use the lambda for " +
        filledBy(word) +
        ": it takes or gives a class the generated mapper cannot name, as a private one"
    )
      .write("." + word.replace("(...)", "(" + UNKNOWN + ")"), "a public method of yours in place of the lambda")
      .write("public", "on that class, where it is private")
      .text();
  }

  /**
   * A {@code from} whose steps mix a lambda with other steps: a {@code from} is one lambda, or
   * method references. {@code steps} is the developer's line written as method references where the
   * processor can derive it from the lambda's body, or null.
   */
  public static String lambdaAmongSteps(
    final String field,
    final String word,
    final String steps,
    final String source
  ) {
    final var layout = RefusalLayout.of(
      field +
        " cannot read from(...) for " +
        filledBy(word) +
        ": a lambda stands alone in from(...), and here other steps stand beside it"
    );
    if (steps != null) layout.write(
      steps.startsWith(".") ? steps : "." + steps,
      "method references, which skip a null"
    );
    return layout
      .write(
        "." + word.replace("(...)", "(" + parameterOf(source) + " -> " + UNKNOWN + ")"),
        "one lambda that takes " + withArticle(source)
      )
      .text();
  }

  /**
   * A {@code from} filling {@code property} given a lambda with a block body: a step is one
   * expression, and anything longer belongs in a method the chain names. {@code word} is the word
   * as written, the body left out; {@code write} the word naming a method in its place, holding
   * {@code …} where {@code note} says what goes there.
   */
  public static String lambdaBlock(
    final String field,
    final String property,
    final String word,
    final String write,
    final String note
  ) {
    return RefusalLayout.of(field + " cannot read the lambda for " + property + ": it has a block body")
      .write(write, note)
      .text();
  }

  /** A function a {@code from} or {@code fromService} is given as a lambda. */
  public static String lambdaGiven(final String field, final String word, final String target, final String example) {
    final var cut = example.indexOf(", a ");
    final var line = cut < 0 ? example : example.substring(0, cut);
    // fromService and ignoring read as code, with their brackets; from, to and orElse read as
    // English too.
    final var named = word.equals("fromService") || word.equals("ignoring") ? word + "(...)" : word;
    return RefusalLayout.of(
      field + " cannot read " + named + " for " + target + ": it takes a method reference, and this is a lambda"
    )
      .write(
        line.startsWith(".") || !Character.isLowerCase(line.charAt(0)) ? line : "." + line,
        cut < 0 ? "" : example.substring(cut + 2)
      )
      .text();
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
   * An {@code orElse(null)} for the target property {@code target} names, as {@code Receipt::shop}:
   * the property is null already where nothing fills it.
   */
  public static String orElseNull(final String field, final String target) {
    return RefusalLayout.of(
      field + " cannot use orElse(null) for " + propertyOf(target) + ": the field is null already when nothing fills it"
    )
      .write(".orElse(" + UNKNOWN + ")", "a value, or no orElse at all")
      .text();
  }

  /** The property {@code target}, as {@code Receipt::getShop}, names: {@code shop}. */
  private static String propertyOf(final String target) {
    return PropertyNames.property(target.substring(target.indexOf("::") + 2));
  }

  /**
   * {@code written}, the supplier an {@code orElse} for {@code target} is given, which is not a
   * method reference written in place: a field or a call, which may give a lambda.
   */
  public static String supplierUnwritten(final String field, final String written, final String target) {
    return RefusalLayout.of(
      field +
        " cannot read orElse(" +
        written +
        ") for " +
        propertyOf(target) +
        ": orElse takes a value or a method reference, written here"
    )
      .write(".orElse(" + UNKNOWN + ")", "the value itself")
      .write(".orElse(" + UNKNOWN + "::" + UNKNOWN + ")", "a method that takes nothing")
      .text();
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
    return RefusalLayout.of(
      field + " cannot read " + word + "(" + written + ") for " + propertyOf(target) + ": " + holder + " is private"
    )
      .write(holder + " without private", "")
      .write("." + word + "(" + UNKNOWN + ")", "a static final field holding the value")
      .text();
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
    return RefusalLayout.of(field + " cannot call " + step + " for " + propertyOf(target) + ": " + receiver + " " + why)
      .write("static final " + UNKNOWN + " " + receiver, "in the class that declares it")
      .write(".set(" + target + ").from(" + UNKNOWN + ")", "a static method of yours in place of " + step)
      .text();
  }

  /**
   * The step {@code step} of a {@code from} for {@code target}, a method of a {@code
   * java.text.Format}, {@code type}, which keeps state while it formats.
   */
  public static String formatReceiver(final String field, final String step, final String target, final String type) {
    return RefusalLayout.of(
      field +
        " cannot call " +
        step +
        " for " +
        propertyOf(target) +
        ": " +
        withArticle(type) +
        " is not safe across threads"
    )
      .write(
        ".set(" + target + ").from(" + UNKNOWN + ")",
        "its steps, the last a static method of yours that makes its own " + type
      )
      .text();
  }

  /**
   * The method {@code method}, as {@code ShippingMappers.unlessBlank}, a word calls, which the
   * generated mapper cannot reach: {@code why} says why, as {@code it is private}. {@code word} is
   * the word as written; {@code declaration} the method declared so the mapper reaches it, and
   * {@code note} what changed in it.
   */
  public static String methodUnreachable(
    final String field,
    final String method,
    final String why,
    final String word,
    final String declaration,
    final String note
  ) {
    return RefusalLayout.of(field + " cannot call " + method + ": " + why).write(declaration, note).text();
  }

  /**
   * The mapper {@code other} that the chain {@code field} names, which was not generated: {@code
   * other} is refused, or an error reported first ended the compilation's rounds.
   */
  public static String namedMapperUngenerated(final String field, final String other) {
    return RefusalLayout.of(field + " cannot use " + other + ": its mapper was not generated")
      .then("The error reported first refuses it, or ended the compilation before it.")
      .text();
  }

  /**
   * The mapper {@code other} the chain {@code field} names, written only in the last round of the
   * compilation because a side of its pair carries a Lombok annotation, whose members no round sees
   * and which this chain's class is planned from.
   */
  public static String namedMapperLastRound(
    final String field,
    final String other,
    final String source,
    final String target
  ) {
    final var mapper = other.contains(".") ? other.substring(other.lastIndexOf('.') + 1) : other;
    final var self = field.contains(".") ? field.substring(field.lastIndexOf('.') + 1) : field;
    return RefusalLayout.of(
      field +
        " cannot use " +
        other +
        " yet: " +
        source +
        " or " +
        target +
        " is a Lombok class, so " +
        mapper +
        "'s code is written after " +
        self +
        "'s"
    )
      .write(".set(" + UNKNOWN + ").from(" + UNKNOWN + ")", "with a method of yours in place of " + other)
      .write(source + " and " + target + " without Lombok annotations", "")
      .text();
  }

  /**
   * The sealed interface {@code source} the chain {@code field} converts, by case, into {@code
   * target}, which is not a sealed interface.
   */
  public static String sealedIntoUnsealed(final String field, final String source, final String target) {
    return RefusalLayout.of(
      field + " cannot map " + source + ": a sealed interface maps case by case, and " + target + " has no cases"
    )
      .write("sealed interface " + target + " permits " + UNKNOWN, "a case of " + target + " for each case")
      .text();
  }

  /**
   * The sealed interface {@code sealed}, the source of the chain {@code field}, which converts case
   * by case, so no word of the chain reaches a property.
   */
  public static String caseWordsUnreached(final String field, final String sealed) {
    final var mapper = field.contains(".") ? field.substring(field.lastIndexOf('.') + 1) : field;
    return RefusalLayout.of(
      field +
        " cannot use set(...): " +
        sealed +
        " is a sealed interface, and " +
        mapper +
        " maps each case by its names"
    )
      .write("map(" + UNKNOWN + ".class).to(" + UNKNOWN + ".class)", "a mapper for the case, with the set(...) lines")
      .text();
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

  /**
   * A constant of the enum {@code source} that the {@code from}s of a chain name twice, on the
   * lines {@code lines}.
   */
  public static String constantTwice(
    final String field,
    final String source,
    final String constant,
    final List<String> lines
  ) {
    final var layout = RefusalLayout.of(field + " maps " + source + "." + constant + " twice");
    for (final var line : lines) layout.side(line);
    return layout.write("one of the two", "").text();
  }

  /** A {@code set(constant)} on a chain building {@code target}, which is no enum. */
  public static String constantOffEnum(final String field, final String target) {
    return RefusalLayout.of(field + " cannot set a constant of " + target + ": it is no enum")
      .write(".set(" + target + "::" + UNKNOWN + ").from(" + UNKNOWN + ")", "a property of " + target)
      .text();
  }

  /**
   * A {@code set(constant).from(...)} on a chain reading {@code source}, which is no enum, into the
   * enum {@code target}.
   */
  public static String constantFromNonEnum(final String field, final String source, final String target) {
    return RefusalLayout.of(field + " cannot read a constant of " + source + ": it is no enum")
      .write("map(" + UNKNOWN + ".class).to(" + target + ".class)", "an enum mapped to " + target)
      .text();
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
    return RefusalLayout.of(field + " cannot fill " + written + ": " + target + " is an enum, with no property")
      .write(".set(" + target + "." + UNKNOWN + ").from(" + source + "." + UNKNOWN + ")", "the constant each becomes")
      .text();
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
    return RefusalLayout.of(
      field + " cannot switch on " + word + "(" + written + "): it names no constant of " + owner + " as written"
    )
      .write("." + word + "(" + owner + "." + example + ")", "the constant itself")
      .text();
  }

  /**
   * A constant of the enum {@code source}, {@code constant}, that the mapper generated from the
   * chain {@code field} names does not know: the enum gained it after the mapper was generated.
   */
  public static String constantAfterGeneration(final String field, final String source, final String constant) {
    final var compiled = field.substring(0, field.lastIndexOf('.'));
    return RefusalLayout.of(
      field + " cannot map " + source + "." + constant + ": it came after the mapper was generated"
    )
      .then("Compile " + compiled + " again, so the build says what " + constant + " becomes.")
      .text();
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
    return RefusalLayout.of(
      field +
        " cannot fill " +
        property +
        ": its keys are " +
        to +
        ", and the keys of " +
        source +
        "." +
        property +
        " are " +
        from
    )
      .write(
        ".set(" + UNKNOWN + ").from(" + UNKNOWN + ", " + UNKNOWN + ")",
        "a static method of yours that takes the map and gives one keyed by " + to
      )
      .text();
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
    final var them = others.size() == 1 ? "it" : "them";
    final var layout = RefusalLayout.of(
      field +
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
        them
    );
    if (moved != null) layout.side(moved, "declared after " + chain + ": move it above");
    final var declared = declaration.endsWith(";") ? declaration.substring(0, declaration.length() - 1) : declaration;
    layout.write(declared, "above " + chain + (after == null ? "" : ", below " + after));
    if (fromChain.isEmpty()) layout.and(
      UNKNOWN,
      holder +
        " named where " +
        chain +
        " reaches " +
        sourceOwner +
        ", through a mapper named for each class on the way"
    );
    else layout.and("." + String.join(".", fromChain), "in " + chain);
    return layout.text();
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
    final var layout = RefusalLayout.of(
      field +
        " cannot choose how to fill " +
        property +
        ": both sides hold " +
        held +
        ", and " +
        mapper +
        " maps " +
        held +
        " to " +
        held
    );
    if (named != null) return layout
      .write(named.startsWith(".") ? named : "." + named, "through " + mapper)
      .write(copy.startsWith(".") ? copy : "." + copy, "the same " + held + ", as it is")
      .text();
    if (inLambda) return layout
      .write(UNKNOWN, "a lambda that converts its elements through " + mapper)
      .write(copy.startsWith(".") ? copy : "." + copy, "the same " + held + ", as it is")
      .text();
    return layout
      .write(UNKNOWN, "a mapper of the class that holds " + property + ", naming " + mapper + " or copying it as it is")
      .text();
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

  /**
   * {@code message}, a refusal made where the chain was built, led by the field holding it and what
   * it cannot do: fill the property the message names, or else be built.
   */
  public static String named(final String field, final String message) {
    // A refusal of another chain this one names is led by that chain's field already.
    if (ledBy(field, message) || LED_BY_FIELD.matcher(message).lookingAt()) return message;
    var said = ENGINE_LEAD.matcher(message).replaceFirst("");
    var head = field + " cannot be built: ";
    final var named = NAMED_PROPERTY.matcher(said);
    if (named.lookingAt()) {
      final var property = named.group(1) != null ? named.group(1) : named.group(2);
      head = field + " cannot fill " + property.replace("[*]", "") + ": ";
      said = (named.group(2) == null ? "" : "it ") + said.substring(named.end());
    }
    return head + said;
  }

  /**
   * A refusal of the engine naming the property it met, as {@code field 'items': } or {@code
   * component 'items' }: the property, and, for a component, that the rest goes on as its sentence.
   */
  private static final Pattern NAMED_PROPERTY = Pattern.compile("(?:field|property) '([^']+)': |component '([^']+)' ");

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
   * {@code OrderMappers.STATUS cannot }, or by a chain named by its words, as {@code
   * map(Order.class).to(Receipt.class) cannot }.
   */
  private static final Pattern LED_BY_FIELD = Pattern.compile(
    "(?:[\\w$]+\\.[\\w$]+|(?:map|apply)\\([\\w$.]+\\.class\\)\\.to\\([\\w$.]+\\.class\\))(?:: | (?:cannot|fills|does not) )"
  );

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
    return RefusalLayout.of(field + " cannot write " + property + ": the persistence provider writes the version")
      .write("take .set(" + written + ") out", "the provider gives a new object its first version")
      .text();
  }

  /**
   * A word of the chain {@code field}, written {@code word}, whose mapper is null: a mapper field
   * holds null until its class has set it, so one declared after {@code field}, {@code field}
   * itself, or one of a class whose initialisation started {@code field}'s class is null when the
   * word is written.
   */
  public static String mapperDeclaredLater(final String field, final String word) {
    final var self = field.contains("(") ? "this mapper" : field.substring(field.lastIndexOf('.') + 1);
    final var owner = field.contains("(") ? "the class declaring it" : field.substring(0, field.lastIndexOf('.'));
    return RefusalLayout.of(
      field +
        " cannot use the mapper in " +
        word.replace("...", UNKNOWN) +
        ": the field that holds it is null when " +
        self +
        " is built"
    )
      .write("that mapper above " + self, "if " + owner + " declares it below " + self)
      .write("that mapper in a class of its own", "if its class and " + owner + " use each other")
      .text();
  }

  /**
   * A word of the chain {@code field}, written {@code word} with {@code ...} for the mapper, naming
   * {@code mapper}, a field its class declares below {@code field}, which is null when {@code
   * field} is built.
   */
  public static String mapperDeclaredBelow(final String field, final String word, final String mapper) {
    final var self = field.substring(field.lastIndexOf('.') + 1);
    final var owner = field.substring(0, field.lastIndexOf('.'));
    final var named = mapper.substring(mapper.lastIndexOf('.') + 1);
    return RefusalLayout.of(
      field +
        " cannot use " +
        mapper +
        ": " +
        named +
        " is declared below " +
        self +
        ", so it is null when " +
        self +
        " is built"
    )
      .write(named + " above " + self, "in " + owner)
      .text();
  }

  /**
   * A {@code from}, written as {@code word}, whose value's type its step {@code step} does not say,
   * a type variable of the method or of a class used raw, or no step where {@code step} is null,
   * into property {@code property}, a {@code holds}: neither path can check what the property is
   * handed. {@code offer} is a line to write in its place; a lambda from the source is the other.
   */
  public static String fromUnknown(
    final String field,
    final String word,
    final String property,
    final String holds,
    final String step,
    final Offer offer
  ) {
    final var from = word.substring(0, word.indexOf(").from(") + ").from(".length());
    return RefusalLayout.of(
      field +
        " cannot check " +
        property +
        ": " +
        (step == null
          ? "its steps are generic, so Java does not say what they give here"
          : step + " is generic, so Java does not say what it gives here") +
        ", and " +
        property +
        " is " +
        ApplyWording.article(holds)
    )
      .write(offer.line(), offer.note())
      .write("." + from + "s -> " + UNKNOWN + ")", "a lambda, which Java checks against the " + holds)
      .text();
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
    final Offer proposal
  ) {
    final var steps = word.substring(word.indexOf(").from(") + ").from(".length(), word.length() - 1);
    final var last = steps.substring(steps.lastIndexOf(", ") + 1).strip();
    return RefusalLayout.of(
      field +
        " cannot fill " +
        property +
        ": " +
        last +
        " gives " +
        ApplyWording.article(gives) +
        ", and " +
        property +
        " is " +
        ApplyWording.article(holds)
    )
      .write(proposal.line(), proposal.note())
      .text();
  }

  /**
   * An {@code ignoring} of the mapper {@code field} naming {@code written}, no property of {@code
   * owner}.
   */
  public static String exceptNoProperty(final String field, final String written, final String owner) {
    return RefusalLayout.of(field + " cannot ignore " + written.replace("::", ".") + ": it is no property of " + owner)
      .write(".ignoring(" + owner + "::" + UNKNOWN + ")", "a record component or a getter")
      .text();
  }

  /**
   * An {@code ignoring} of the mapper {@code field} naming {@code written}, a property of {@code
   * owner}, a class the mapper's source {@code source} does not reach through its properties.
   */
  public static String exceptUnreached(
    final String field,
    final String written,
    final String owner,
    final String source
  ) {
    return RefusalLayout.of(
      field + " cannot ignore " + written.replace("::", ".") + ": " + source + " does not reach " + owner
    )
      .write(".ignoring(" + source + "::" + UNKNOWN + ")", "a property of " + source + " or of a class it holds")
      .text();
  }

  /**
   * An {@code ignoring} of the mapper {@code field} naming {@code written}, a property the mapper
   * reads by name, writing it into {@code into}: a property is read, or named as not read on
   * purpose, and not both.
   */
  public static String exceptReadByName(final String field, final String written, final String into) {
    return RefusalLayout.of(
      field + " cannot ignore " + written.replace("::", ".") + ": it is read by name into " + into
    )
      .write("take " + written + " out of ignoring(...)", "")
      .write("take it out of what is sent", "")
      .text();
  }

  /** An {@code ignoring} of the mapper {@code field} naming {@code written} twice. */
  public static String exceptTwice(final String field, final String written) {
    return RefusalLayout.of(
      field + " cannot ignore " + written.replace("::", ".") + ": ignoring(...) names " + written + " twice"
    )
      .write("one of the two", "")
      .text();
  }

  /**
   * An {@code ignoring} of the mapper {@code field} naming {@code written}, a property the mapper
   * reads, at {@code word}: a property is read, or named as not read on purpose, and not both.
   */
  public static String exceptRead(final String field, final String written, final String word) {
    final var paired = word.equals(ReadsAll.PAIR_OF_ONE_NAME);
    final var place = word.matches("[A-Z][\\w$]*\\.[a-z][\\w$]*");
    final var layout = RefusalLayout.of(
      field +
        " cannot ignore " +
        written.replace("::", ".") +
        ": " +
        (paired ? "a property of its name is filled from it" : place ? word + " is filled from it" : word + " reads it")
    ).write("take " + written + " out of ignoring(...)", "");
    return (paired || place ? layout : layout.write("take it out of " + word, "")).text();
  }

  /**
   * The {@code mapStrict} mapper {@code field}, whose source is {@code source}, reading none of the
   * properties {@code unread}, as {@code Signup.captchaToken}, whose accessors are {@code
   * accessors}, as {@code Signup::captchaToken}.
   */
  public static String unreadByAll(
    final String field,
    final String source,
    final List<String> unread,
    final List<String> accessors
  ) {
    return unreadByAll(field, source, unread, accessors, List.of());
  }

  /**
   * As {@link #unreadByAll(String, String, List, List)}, offering after the {@code ignoring} each
   * of {@code inMappers}, a word to write in the mapper a case goes to, with where it goes.
   */
  public static String unreadByAll(
    final String field,
    final String source,
    final List<String> unread,
    final List<String> accessors,
    final List<List<String>> inMappers
  ) {
    final var names = new ArrayList<String>(unread.size());
    for (final var place : unread) names.add(unreadName(place));
    // Two places of one name are each named by their path.
    if (new HashSet<>(names).size() < names.size()) {
      names.clear();
      names.addAll(unread);
    }
    final var layout = RefusalLayout.of(
      field + " does not use " + listed(names) + ": mapStrict(...) uses everything of " + source
    );
    for (var i = 0; i < unread.size(); i++) layout.side(i == 0 ? "NOT USED" : "", shownPlace(unread.get(i)));
    layout.write("." + excepts(accessors), "not used, on purpose");
    for (final var line : inMappers) layout.write(line.get(0), line.get(1));
    return layout.text();
  }

  /**
   * The unread {@code place} as a developer names it: a property right below a case of the source
   * by that case, as {@code PaymentFailed.gateway} for {@code OrderEvent[PaymentFailed].gateway};
   * any other as it is.
   */
  private static String shownPlace(final String place) {
    final var open = place.indexOf('[');
    final var dot = place.lastIndexOf('.');
    if (open < 0 || dot < 1 || place.charAt(dot - 1) != ']' || place.substring(0, open).contains(".")) return place;
    // Only cases lie between the source and the property, each in brackets, its outer classes in
    // them where two cases read alike.
    if (place.substring(open, dot).replaceAll("\\[[^\\]]*\\]", "").contains(".")) return place;
    return place.substring(place.lastIndexOf('[', dot) + 1, dot - 1) + place.substring(dot);
  }

  /**
   * How a refusal's first line names the unread {@code place}: by its property, as {@code gateway},
   * and the case it belongs to where it sits right below one, as {@code gateway of PaymentFailed}.
   */
  private static String unreadName(final String place) {
    final var dot = place.lastIndexOf('.');
    final var property = place.substring(dot + 1);
    if (dot < 1 || place.charAt(dot - 1) != ']') return property;
    return property + " of " + place.substring(place.lastIndexOf('[', dot) + 1, dot - 1);
  }

  /** {@code accessors} as {@code ignoring} calls, six to a call, the most one call takes. */
  private static String excepts(final List<String> accessors) {
    final var calls = new ArrayList<String>();
    for (var i = 0; i < accessors.size(); i += 6) {
      calls.add("ignoring(" + String.join(", ", accessors.subList(i, Math.min(i + 6, accessors.size()))) + ")");
    }
    return String.join(".", calls);
  }

  /**
   * The {@code mapStrict} mapper {@code field}, run without the processor, which cannot see what
   * its lambdas read and so checks no property for being read, only what its {@code ignoring}
   * names.
   */
  public static String lambdaReadsUnseen(final String field) {
    return (
      field +
      ": without telescope-codegen, what a lambda reads is not known, so this mapStrict checks no property for being" +
      " read; compile it with telescope-codegen on the annotation processor path to check them"
    );
  }

  /**
   * The note that the {@code mapStrict} mapper {@code field} counts {@code property}, written
   * {@code Owner.name}, as read with everything below it, since the static method {@code method},
   * written {@code Class.name}, takes it whole.
   */
  public static String readWhole(final String field, final String property, final String method) {
    return (
      field +
      ": mapStrict counts " +
      property +
      " as read, every property below it included, since " +
      method +
      " takes it whole"
    );
  }

  /**
   * The note that the {@code mapStrict} mapper {@code field} counts {@code place}, written {@code
   * Source.property...}, as read with everything below it, for {@code reason}, a clause, as {@code
   * "Texts.door takes it whole"} or {@code "a lambda turns it into text"}.
   */
  public static String readWholeBecause(final String field, final String place, final String reason) {
    return field + ": mapStrict counts " + place + " as read, every property below it included, since " + reason;
  }

  /**
   * The note that a {@code mapStrict} cannot see {@code member} of {@code owner}: a public field,
   * as {@code secret}, or a method of no getter's name, as {@code secret()}.
   */
  public static String unseenReader(final String owner, final String member) {
    return unchecked(
      owner + "." + member,
      "it is " + (member.endsWith("()") ? "a method" : "a public field") + " and no property"
    );
  }

  /** What a property added later at a place {@code mapStrict} cannot check costs. */
  private static final String UNCHECKED_COST = ". A property added there later will not stop the build.";

  /** The note that {@code mapStrict} cannot check {@code place}, for {@code why}. */
  private static String unchecked(final String place, final String why) {
    return "mapStrict cannot check " + place + ": " + why + UNCHECKED_COST;
  }

  /** {@code method}, written {@code Class.name}, as a method reference, {@code Class::name}. */
  private static String referenced(final String method) {
    final var dot = method.lastIndexOf('.');
    return dot < 0 || method.contains("::") ? method : method.substring(0, dot) + "::" + method.substring(dot + 1);
  }

  /**
   * The note that a {@code mapStrict} cannot see what the class of the JDK {@code holder}, at
   * {@code place}, holds of the application's class {@code inside}.
   */
  public static String unseenHolder(final String place, final String holder, final String inside) {
    return unchecked(
      place,
      "it is " + withArticle(holder) + ", which does not say that it holds " + withArticle(inside)
    );
  }

  /**
   * The note that a {@code mapStrict} counts {@code place}, written {@code Source.property...},
   * read whole, since {@code method} takes it and telescope cannot see what it reads of {@code
   * inside}.
   */
  public static String unseenRead(final String field, final String place, final String method, final String inside) {
    return (field + ": " + unchecked(place, referenced(method) + " does not say what it reads of " + inside));
  }

  /**
   * The note that a {@code mapStrict} counts {@code place} read because a lambda only compares it,
   * and asks nothing about the properties of {@code type} it holds, which {@code readers} name.
   */
  public static String comparedOnly(final String place, final String type, final List<String> readers) {
    return RefusalLayout.of(
      unchecked("the properties of " + type + " at " + place, "a lambda only compares the " + type)
    )
      .write(".ignoring(" + String.join(", ", readers) + ")", "if they are not used on purpose")
      .text();
  }

  /**
   * The note that the mapper {@code label} is not generated, so neither checked at compile time nor
   * as fast, since the lambda parameter {@code parameter} has no type Java can name; written with
   * its type, {@code type} where it is known, the mapper is generated.
   */
  public static String namelessParameter(final String label, final String parameter, final String type) {
    return RefusalLayout.of(
      notGenerated(label, "Java gives ") + parameter + " no type in " + parameter + " -> " + UNKNOWN
    )
      .write(
        "(" + (type == null ? UNKNOWN : type) + " " + parameter + ") ->",
        type == null ? "in that lambda, the class of " + parameter + " where it holds " + UNKNOWN : "in that lambda"
      )
      .text();
  }

  /**
   * The note that the {@code mapStrict} mapper {@code field} maps {@code type} into itself, which
   * copies every property by name, so a property {@code type} gains is copied and never asked
   * about.
   */
  public static String sameClass(final String field, final String type) {
    return RefusalLayout.of(
      field +
        ": mapStrict from " +
        type +
        " to " +
        type +
        " copies every property by name, so it cannot notice one " +
        type +
        " gains"
    )
      .then("To be asked about each new property, map into a class of its own")
      .text();
  }

  /**
   * The note that a lambda of the {@code mapStrict} mapper {@code field} casts what {@code place}
   * holds, of a type naming no class of the application, to {@code inside}, whose properties
   * nothing asks about.
   */
  public static String unseenCast(final String field, final String place, final String inside) {
    return field + ": " + unchecked(place, "a lambda casts it to " + inside + ", which its type does not name");
  }

  /**
   * The note that a {@code mapStrict} cannot see what the raw {@code holder} at {@code place}
   * holds.
   */
  public static String unseenRaw(final String place, final String holder) {
    return unchecked(place, "it is " + withArticle(holder) + " without <" + UNKNOWN + ">");
  }

  /** The note that {@code place} holds an abstract class or an open interface, {@code type}. */
  public static String openType(final String place, final String type) {
    return unchecked(
      "the subclasses of " + type + " at " + place,
      type + " is not sealed, so only its own properties are checked"
    );
  }

  /**
   * The note that a {@code mapStrict} cannot follow the type variable {@code variable} at {@code
   * place}.
   */
  public static String unseenVariable(final String place, final String variable) {
    return unchecked(place, "it is " + withArticle(variable) + ", and no class says what " + variable + " is");
  }

  /**
   * The note that a {@code mapStrict} does not ask about the keys, of class {@code keys}, of the
   * map at {@code place}.
   */
  public static String unseenKeys(final String place, final String keys) {
    return unchecked("the keys of " + place, "they are " + keys + " objects, and only the values are read");
  }

  /**
   * The note that the {@code mapStrict} mapper {@code field} hands {@code place} to {@code mapper},
   * a plain {@code map}, which reads only what its words name.
   */
  public static String plainMapperHanded(final String field, final String place, final String mapper) {
    return (
      field +
      ": mapStrict counts " +
      place +
      " as read by " +
      mapper +
      ", a map(...) mapper, which reads only what its words name; write " +
      mapper +
      " with mapStrict to have it ask about the rest"
    );
  }

  /**
   * The note that the {@code mapStrict} mapper {@code field} hands its whole source, {@code
   * source}, to {@code mapper}, which is no chain, and so counts every property read.
   */
  public static String wholeToMapper(final String field, final String source, final String mapper) {
    return (
      field +
      ": " +
      unchecked(source, "the whole " + source + " goes to " + mapper + ", which does not say what it reads")
    );
  }

  /**
   * Why a {@code mapStrict} cannot see what the methods {@code methods}, as {@code
   * Messages.payload}, read: each is handed the whole {@code source}; and the ways out, a {@code
   * switch} handing each case to its mapper among them where the source is {@code sealed}.
   */
  public static String handedWhole(final List<String> methods, final String source, final boolean sealed) {
    return (
      listed(methods) +
      (methods.size() == 1 ? " is" : " are") +
      " handed the whole " +
      source +
      ", so telescope cannot see what " +
      (methods.size() == 1 ? "it reads" : "they read") +
      ": read those properties" +
      (sealed ? ", hand each case to its mapper in a switch," : ",") +
      " or name them in ignoring(...)"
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
      .write(write, note)
      .text();
  }

  /**
   * A step of a {@code from} of the mapper {@code field}, filling {@code property}, that is the
   * field {@code name}, {@code withArticle(type)} and no mapper, where a step is a method
   * reference. {@code from} is the {@code from} as written, as {@code from(Order::getNumber, UP)},
   * and {@code word} the whole word; {@code lambda} the word as one lambda from {@code source}
   * calling the field, or null where it cannot be written; {@code reference} the word with {@code
   * …} in place of the field.
   */
  public static String stepIsAField(
    final String field,
    final String property,
    final String from,
    final String name,
    final String type,
    final String source,
    final String word,
    final String lambda,
    final String reference
  ) {
    final var layout = RefusalLayout.of(
      field +
        " cannot read " +
        from +
        " for " +
        property +
        ": " +
        name +
        " is " +
        withArticle(type) +
        ", and a step is a method reference"
    );
    if (lambda != null) layout.write(lambda, "one lambda that takes " + withArticle(source));
    return layout.write(reference, "a method reference in place of " + name).text();
  }

  /**
   * A {@code fromService} of the mapper {@code field}, filling {@code property}, naming {@code
   * reference}, a static method taking {@code source}, the class the mapper maps: {@code
   * fromService(...)} calls a method of a service, and {@code from(...)} calls a static one. {@code
   * head} is the word up to its {@code fromService}, as {@code .set(Plain::last4)}.
   */
  public static String serviceStatic(
    final String field,
    final String property,
    final String reference,
    final String source,
    final String head
  ) {
    return RefusalLayout.of(
      field +
        " cannot call " +
        reference +
        " for " +
        property +
        ": it is static, and fromService(...) calls a method of a service"
    )
      .write(head + ".from(" + reference + ")", "calls it with the " + source)
      .text();
  }

  /**
   * A {@code fromService} of the mapper {@code field}, filling {@code property}, naming {@code
   * reference}, a method of {@code service} whose every form takes one of {@code takes} and none
   * the class the mapper maps, {@code source}. {@code word} is the word as written and {@code head}
   * the word up to its {@code fromService}, as {@code .set(Item::getPrice)}.
   */
  public static String serviceNotTaking(
    final String field,
    final String property,
    final String reference,
    final String service,
    final List<String> takes,
    final String source,
    final String word,
    final String head
  ) {
    final var taken = new ArrayList<String>(takes.size());
    for (final var each : takes) taken.add(withArticle(each));
    final var mapper = field.contains(".") ? field.substring(field.lastIndexOf('.') + 1) : field;
    return RefusalLayout.of(
      field +
        " cannot call " +
        reference +
        " for " +
        property +
        ": it takes " +
        listedOr(taken) +
        ", and " +
        mapper +
        " maps " +
        withArticle(source)
    )
      .write(
        head + ".fromService(" + service + "::" + UNKNOWN + ")",
        "a method of " + service + " that takes " + withArticle(source)
      )
      .text();
  }

  /**
   * The word {@code word} of the mapper {@code field}, as {@code each(Order::getItems, …)}, naming
   * a mapper by something other than a static final field holding one; {@code taken} and {@code
   * made} are the classes the mapper is to convert, or null where they are not known.
   */
  public static String mapperNotAField(final String field, final String word, final String taken, final String made) {
    return RefusalLayout.of(field + " cannot use " + word + ": the mapper has to be a static final field")
      .write(
        "." + word,
        taken == null || made == null
          ? "the static final field that holds the mapper"
          : "the field that holds the mapper of " + taken + " to " + made
      )
      .text();
  }

  /**
   * The warning that the mapper {@code label} gets no generated code, so the build checks nothing
   * of it and it runs slower, for {@code reason}.
   */
  public static String notGenerated(final String label, final String reason) {
    return label + " is not checked at compile time, and runs slower: " + reason;
  }

  /**
   * The private field {@code label}, declared as {@code type}, holding a mapper that calls a
   * service: both starters read the field to make its bean.
   */
  public static String privateServiceField(final String label, final String type) {
    final var name = label.substring(label.lastIndexOf('.') + 1);
    return RefusalLayout.of(
      label + " cannot be private: it calls a service, and Spring or Quarkus read the field to make its bean"
    )
      .write("static final " + simple(type) + " " + name, "without private")
      .text();
  }

  /**
   * The mapper {@code label}, whose words name a mapper that, through {@code cycle}, the mappers as
   * {@code Class.FIELD} from {@code label} on, names it back: neither class can be generated before
   * the other.
   */
  public static String mappersUseEachOther(final String label, final List<String> cycle) {
    final var others = new ArrayList<String>(cycle);
    others.remove(label);
    if (others.isEmpty()) others.add(label);
    return RefusalLayout.of(
      label +
        " cannot use " +
        others.getFirst() +
        ": " +
        (others.size() == 1 ? others.getFirst() + " uses " + label : listed(others) + " lead back to " + label) +
        ", and each would have to be generated before the other"
    )
      .write("one of the lines that name them", "with a method of yours in place of the mapper")
      .text();
  }

  /**
   * The mapper {@code label}, whose generated class would be {@code generated}, a name the class
   * {@code existing} already holds in this compilation.
   */
  public static String generatedNameTaken(final String label, final String generated, final String existing) {
    return RefusalLayout.of(
      label +
        " cannot have its code generated: its class would be " +
        generated.substring(generated.lastIndexOf('.') + 1) +
        ", and " +
        existing +
        " exists"
    )
      .write("rename one of the two", "")
      .text();
  }

  /**
   * The mappers {@code first} and {@code second}, whose generated classes would both be {@code
   * generated}, in the package {@code pkg}.
   */
  public static String generatedNameTwice(
    final String first,
    final String second,
    final String pkg,
    final String generated
  ) {
    return RefusalLayout.of(
      first +
        " and " +
        second +
        " cannot both have code generated in package " +
        pkg +
        ": both would be " +
        generated.substring(generated.lastIndexOf('.') + 1)
    )
      .write("one of the two fields in a class of another package", "")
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

  /** A line to write and what goes where it holds {@code …}, or what it does. */
  public record Offer(String line, String note) {}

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
    );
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
    final var layout = RefusalLayout.of(field + " cannot read " + written + ": " + owner + " has no method " + method);
    if (!properties.isEmpty()) layout.side(owner, String.join(", ", properties));
    if (line != null) return layout.write(line.startsWith(".") ? line : "." + line, "").text();
    return layout.write(owner + "::" + UNKNOWN, properties.isEmpty() ? "a method of " + owner : "one of those").text();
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
      .field(property, type, written + ", " + withArticle(given))
      .write(".orElse(" + UNKNOWN + ")", withArticle(type))
      .text();
  }

  /** {@code name}, a type's name, and each type it names, without its package. */
  public static String simpleNames(final String name) {
    return simple(name);
  }

  /**
   * The {@code ignoring} of the mapper {@code field}, a plain {@code map}, which reads what it
   * likes.
   */
  public static String exceptOffMapAll(final String field) {
    return RefusalLayout.of(
      field + " cannot write ignoring(...): only mapStrict(...) knows it, a map(...) never asks about fields not used"
    )
      .write("mapStrict(...) in place of map(...)", "")
      .write("the chain without ignoring(...)", "")
      .text();
  }
}
