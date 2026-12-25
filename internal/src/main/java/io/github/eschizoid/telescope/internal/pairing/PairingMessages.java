package io.github.eschizoid.telescope.internal.pairing;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The single source of truth for every diagnostic the shared pairing decisions emit. The runtime
 * throws these strings at mapper construction; the compile-time verifier reports the same strings
 * as compiler errors — byte-identical, so a user who has seen one recognizes the other. Wording
 * changes happen here and nowhere else.
 */
public final class PairingMessages {

  private PairingMessages() {}

  /**
   * The system property that, set to {@code true} on the JVM, refuses a mapper field on the runtime
   * path.
   */
  public static final String REQUIRE_GENERATED = "telescope.require-generated";

  private static final String REQUIRE_GENERATED_REFUSAL = REQUIRE_GENERATED + " is set, and ";

  /**
   * The refusal of {@code subject}, a mapper field on the runtime path while {@link
   * #REQUIRE_GENERATED} is set, saying why and the fix in {@code whyAndFix}.
   */
  public static String requireGeneratedRefusal(final String subject, final String whyAndFix) {
    return REQUIRE_GENERATED_REFUSAL + subject + " would run on the runtime path: " + whyAndFix;
  }

  /**
   * The refusal of {@code subject}, a mapper declared as {@code map(...).to(...)} that has no
   * generated code while {@link #REQUIRE_GENERATED} is set, saying why and the fix in {@code
   * whyAndFix}.
   */
  public static String requireGeneratedChainRefusal(final String subject, final String whyAndFix) {
    return REQUIRE_GENERATED_REFUSAL + subject + " has no generated code: " + whyAndFix;
  }

  /**
   * Whether {@code message} is a refusal {@link #requireGeneratedRefusal} or {@link
   * #requireGeneratedChainRefusal} wrote.
   */
  public static boolean isRequireGeneratedRefusal(final String message) {
    return message != null && message.startsWith(REQUIRE_GENERATED_REFUSAL);
  }

  /** A {@code writeBean} hint targeting a record — the hint can never apply. */
  public static String writeBeanTargetsRecord(final String binaryName) {
    return (
      "writeBean hint targets a record class (" +
      binaryName +
      "). Records are always reconstructed via the canonical constructor; the hint cannot apply. " +
      "Remove the writeBean(...) row, or move it to the bean side of the mapping."
    );
  }

  /**
   * A constructor whose known parameter names are partly properties: binding by name would leave
   * the others without a value, and binding by position could hand one property's value to a
   * parameter named after another.
   */
  public static String constructorParametersNotProperties(final String binaryName, final List<String> unmatched) {
    return (
      "Cannot write " +
      binaryName +
      " through its constructor: the parameters " +
      unmatched +
      " are named after no property, while the others are. Telescope matches a constructor's" +
      " arguments by parameter name when every name is a property, and by position when none is." +
      " Name every parameter after a property, or write the class through setters or a builder."
    );
  }

  /**
   * The words of a chain that convert a property through a step of the reader's, whatever it is.
   */
  private static final String STEP = "set(...).from(..., step)";

  /**
   * The words of a chain converting the property {@code property} names through a step of the
   * reader's: a step on it where it is the pair's own, and a step in a mapper of its own, named by
   * {@code each(...)} or {@code from(step, MAPPER)}, where it is an element's or lies deeper.
   */
  private static String step(final String property) {
    return property.contains("[") || property.contains(".")
      ? "a step in a mapper of its own, named where it is reached by each(...) or from(step, MAPPER)"
      : "a step on '" + property + "', set(...).from(..., step)";
  }

  /**
   * A bean whose only write path is its private fields: a no-arg constructor and no other
   * constructor, no public setter, and no static {@code builder()}. The runtime writer and the
   * {@code @FromJson} processor refuse such a bean in these words.
   */
  public static String onlyPrivateFields(final String binaryName, final String simpleName) {
    return (
      "Cannot write " +
      binaryName +
      ": it has a no-arg constructor but no public setters, no static builder(), and no all-args" +
      " constructor, and telescope does not write private fields. Add public setters, an" +
      " all-args constructor (compiled with -parameters or -g), or a static builder() to " +
      simpleName +
      ", or make it in a step, " +
      STEP +
      "."
    );
  }

  /**
   * A bean whose only strategy is a builder that cannot carry the properties {@code missing}: one
   * it has no member for, or one whose member cannot take the property's value.
   */
  public static String builderCannotCarry(
    final String binaryName,
    final String builderBinaryName,
    final List<String> missing,
    final String simpleName
  ) {
    return (
      "Cannot write " +
      binaryName +
      ": its builder " +
      builderBinaryName +
      " has no member that takes " +
      missing +
      ", and the class offers no constructor or setters to write them instead. Building through" +
      " the builder would drop those values. Add a builder member for each, a public all-args" +
      " constructor (compiled with -parameters or -g), or setters; or make " +
      simpleName +
      " in a step, " +
      STEP +
      "."
    );
  }

  /**
   * A bean no name-based write strategy builds: no builder, no setters, no matching constructor.
   */
  public static String noNameBasedWriteStrategy(final String binaryName, final int properties) {
    return (
      binaryName +
      " cannot be built by name" +
      " — needs a static builder(), a no-arg constructor with setters, or exactly one public" +
      " constructor whose arity matches the property count (" +
      properties +
      "), whose parameter names are known, and whose parameter names line up with the" +
      " getter-derived properties. Primary fix: compile the target class with javac" +
      " -parameters or -g so its constructor arguments can be matched by name; inside a" +
      " native image only -parameters keeps them. Or make it in a step, " +
      STEP +
      "."
    );
  }

  /** Two {@code writeBeans} defaults in one mapper. */
  public static String duplicateWriteBeansDefault() {
    return "Duplicate writeBeans(...) default — at most one default write strategy per mapper.";
  }

  /** Two {@code writeBean} hints for the same target class. */
  public static String duplicateWriteBeanHint(final String binaryName) {
    return (
      "Duplicate writeBean hint for " +
      binaryName +
      ". Each target class may declare at most one writeBean(...) row per mapper."
    );
  }

  /**
   * A bean has no getter for {@code property}, which a row or path names on the class whose binary
   * name is {@code beanClass}.
   */
  public static String noGetter(final String property, final String beanClass) {
    return "No getter for property '" + property + "' on " + beanClass;
  }

  /**
   * A record has no component named {@code component}, which a row or path names on the class whose
   * binary name is {@code recordClass}; {@code known} are its components in declaration order.
   */
  public static String noComponent(final String component, final String recordClass, final List<String> known) {
    return "No field '" + component + "' on " + recordClass + " — known fields: " + known;
  }

  /**
   * One row in a {@link #rowsNeverVisited} refusal, by the raw method names of its accessors. A
   * side given as a telescope path has no accessor and is written {@code <path>}.
   */
  public static String unvisitedRow(final String sourceMethod, final String targetMethod) {
    return (sourceMethod == null ? "<path>" : sourceMethod) + " -> " + (targetMethod == null ? "<path>" : targetMethod);
  }

  /**
   * Two rows keyed to two pairs of sealed interfaces, neither of which extends the other, that both
   * apply to the pair of cases {@code caseSource} and {@code caseTarget} and both claim its
   * property {@code property}. The rows come from {@link #unvisitedRow}; classes are named by
   * binary name.
   */
  public static String interfaceRowsClash(
    final String firstRow,
    final String firstSource,
    final String firstTarget,
    final String secondRow,
    final String secondSource,
    final String secondTarget,
    final String caseSource,
    final String caseTarget,
    final String property
  ) {
    return (
      "Mapping rows " +
      firstRow +
      ", keyed to the sealed interfaces (" +
      firstSource +
      " -> " +
      firstTarget +
      "), and " +
      secondRow +
      ", keyed to (" +
      secondSource +
      " -> " +
      secondTarget +
      "), both apply to the pair (" +
      caseSource +
      " -> " +
      caseTarget +
      ") and both claim its property '" +
      property +
      "', and neither pair of interfaces extends the other, so neither is the more specific. Key a row to the" +
      " pair of cases to say which applies there, or remove one."
    );
  }

  /**
   * A row keyed to two sealed interfaces, which applies to each pair of their cases a mapper
   * converts, where one case of the pair {@code caseSource} and {@code caseTarget} has no property
   * the row names. {@code row} comes from {@link #unvisitedRow}; classes are named by binary name.
   */
  public static String interfaceRowOffCase(
    final String row,
    final String sealedSource,
    final String sealedTarget,
    final String caseSource,
    final String caseTarget,
    final String lacking,
    final String property
  ) {
    return (
      "Mapping row " +
      row +
      " is keyed to the sealed interfaces (" +
      sealedSource +
      " -> " +
      sealedTarget +
      "), so it applies to each pair of their cases the mapper converts, but " +
      lacking +
      " has no property '" +
      property +
      "' for it on the pair (" +
      caseSource +
      " -> " +
      caseTarget +
      "). Give " +
      lacking +
      " the property, or key the row to the pairs of cases that have it."
    );
  }

  /**
   * The rows keyed to one type pair the mapper never visits, as one entry of a {@link
   * #rowsNeverVisited} refusal. Classes are named by binary name; {@code rows} come from {@link
   * #unvisitedRow}.
   */
  public static String unvisitedPair(final String source, final String target, final List<String> rows) {
    return "(" + source + " -> " + target + "): [" + String.join(", ", rows) + "]";
  }

  /**
   * Rows keyed to type pairs the mapper's recursion never reaches, which would otherwise be ignored
   * without a trace. Classes are named by binary name; {@code pairs} come from {@link
   * #unvisitedPair}, in the order the first row of each was given.
   */
  public static String rowsNeverVisited(final String topSource, final String topTarget, final List<String> pairs) {
    return (
      "Mapping rows bound to a type pair the mapper (" +
      topSource +
      " -> " +
      topTarget +
      ") never visits — they would be silently ignored: " +
      String.join("; ", pairs) +
      ". Bind the rows to a type pair this mapper's recursion actually reaches, or remove them."
    );
  }

  /**
   * The name a message gives the class of a value it was handed: the enum's for an enum constant's
   * body, which is anonymous, the binary name for any other class whose simple name is empty, such
   * as an anonymous or a hidden class, and the simple name otherwise.
   */
  public static String className(final Class<?> type) {
    final var parent = type.getSuperclass();
    if (parent != null && parent.isEnum()) return parent.getSimpleName();
    return type.getSimpleName().isEmpty() ? type.getName() : type.getSimpleName();
  }

  /**
   * The refusal of a via row of two method references whose {@code backward} returns {@code takes},
   * a class narrower than what the property holds: the lambda the compiler builds for {@code
   * forward} casts each value to {@code takes}, so it cannot convert every value the property
   * holds. Both paths refuse with these words.
   */
  public static String viaMethodsNarrowed(
    final String source,
    final String target,
    final String property,
    final String takes,
    final String held
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": the via row's backward returns " +
      takes +
      ", so the compiler types its forward as taking only " +
      takes +
      ", and the source's '" +
      property +
      "' holds " +
      held +
      ", which is not one; have backward return " +
      held +
      ", or name the class: via(src, tgt, Hw.class)"
    );
  }

  /**
   * The refusal of a two-way {@code to} row converting {@code property} whose {@code backward},
   * {@code reference}, gives {@code gives}, a class no value of which the source's {@code
   * property}, declared {@code held}, holds: Java types the row by what both functions take and
   * give, which lets {@code backward} be wider than the property, so the row accepts what it can
   * never write back. Both paths refuse with these words.
   */
  public static String backwardGivesUnheld(
    final String source,
    final String target,
    final String property,
    final String reference,
    final String gives,
    final String held
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": the to(...) row converting '" +
      property +
      "' converts it back through " +
      reference +
      ", which gives " +
      gives +
      ", and the source's '" +
      property +
      "' holds " +
      held +
      ", which no " +
      gives +
      " is. Have backward give " +
      held +
      ", or convert '" +
      property +
      "' one way with toOneWay(...) in a Telescope.mapperForward(...) mapper."
    );
  }

  /**
   * A {@code via} row naming a class whose methods named {@code method} cannot convert {@code
   * property}: {@code why} says how, and finishes the sentence that starts with the method's name.
   * Both paths refuse with these words.
   */
  public static String viaClassRefused(
    final String source,
    final String target,
    final String property,
    final String using,
    final String method,
    final String why
  ) {
    return viaClassPrefix(source, target, property) + using + "'s " + method + " " + why;
  }

  /**
   * A {@code via} row naming a class that has no static method named {@code method}, of one
   * parameter, that the code converting the row can call. Both paths refuse with these words.
   */
  public static String viaClassDeclaresNo(
    final String source,
    final String target,
    final String property,
    final String using,
    final String method
  ) {
    return viaClassPrefix(source, target, property) + using + " declares no " + method;
  }

  /**
   * Why a class's methods of one name convert no value of {@code value}: none of them takes it. The
   * end of a {@link #viaClassRefused} sentence.
   */
  public static String viaTakesNoValue(final String value) {
    return "takes no value of " + value;
  }

  /**
   * Why a class's methods of one name convert no value held as {@code value}: there are several,
   * and the class of a value held as {@code Object} is all that could tell them apart. The end of a
   * {@link #viaClassRefused} sentence.
   */
  public static String viaChoosesBlind(final String value) {
    return (
      "has several overloads, and the value is held as " +
      value +
      ", so the overload its class calls for cannot be chosen before the value is seen"
    );
  }

  /**
   * Why a class's methods of one name convert no element of {@code container}: several take an
   * element, and which one an element calls for depends on its class. The end of a {@link
   * #viaClassRefused} sentence.
   */
  public static String viaSeveralElementOverloads(final String container) {
    return (
      "has several overloads that take an element of " +
      container +
      ", so the one an element's class calls for cannot be chosen before the element is seen"
    );
  }

  /**
   * How a refusal of a value of the type named {@code declared} names it: as it is, followed by the
   * class it is held as where the two differ, as they do for a type naming a type variable.
   */
  public static String heldPhrase(final String declared, final String held) {
    return declared.equals(held) ? declared : declared + " (held as its erasure " + held + ")";
  }

  private static String viaClassPrefix(final String source, final String target, final String property) {
    return "Deep map " + source + " → " + target + ": via(...) of '" + property + "': ";
  }

  /**
   * A {@code via} row whose mapper is handed one side's property as it is, though no value of that
   * property can be an instance of the class the mapper converts on that side: the property is not
   * a List, Set, Optional or a map's values the mapper's elements lift over, so every call would
   * fail.
   */
  public static String viaMapperNeverFits(
    final String source,
    final String target,
    final String side,
    final String property,
    final String mapperClass
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": the mapper named for the " +
      side +
      "'s '" +
      property +
      "' is a mapper of " +
      mapperClass +
      ", but it never holds a " +
      mapperClass +
      ", nor is it a List, Set, Optional or map's values of one. Name a mapper of the whole property," +
      " or of the elements of one of those containers."
    );
  }

  /**
   * A {@code via} row whose mapper is handed one side's property as it is, though the parameter its
   * methods take fixes type arguments no value of the property has: {@code propertyType} gives the
   * parameter's class other ones, so every call would pass a value of the wrong type.
   */
  public static String viaMapperArgumentsNeverFit(
    final String source,
    final String target,
    final String side,
    final String property,
    final String propertyType,
    final String parameterType
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": the mapper named for the " +
      side +
      "'s '" +
      property +
      "' is handed it as a " +
      propertyType +
      ", to a mapper of " +
      parameterType +
      ", but a " +
      propertyType +
      " is never one, since it gives that class other type arguments. Name a mapper of the property's" +
      " own type."
    );
  }

  /**
   * A {@code via} row whose mapper's result is written into one side's property, though no value of
   * the class the mapper returns can be an instance of the class the property takes there, the
   * class that side fixes the property's type variable to among them: every write would fail.
   */
  public static String viaResultNeverFits(
    final String source,
    final String target,
    final String side,
    final String property,
    final String resultClass,
    final String takenClass
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": the mapper named for it writes its result, " +
      withArticle(resultClass) +
      ", into the " +
      side +
      "'s '" +
      property +
      "', which takes " +
      takenClass +
      ", and no " +
      resultClass +
      " is " +
      withArticle(takenClass) +
      ". Name a mapper whose result is of the class the property takes."
    );
  }

  /**
   * {@code name}, a class's simple name, which a declared type always has, after the indefinite
   * article its first sound takes in speech: {@code an Order}, {@code a UUID}, {@code an SKU},
   * {@code a Unit}. A name that opens with two capitals opens with an initialism, read letter by
   * letter, so its first letter's name decides: {@code F}, {@code H}, {@code L}, {@code M}, {@code
   * N}, {@code R}, {@code S} and {@code X} open with a vowel sound, and {@code U} with a consonant
   * one. Any other name takes {@code an} before a vowel letter, except where a {@code U} or an
   * {@code O} sounds as in {@code Unit}, {@code User} or {@code One}.
   */
  public static String withArticle(final String name) {
    return (startsWithVowelSound(name) ? "an " : "a ") + name;
  }

  private static boolean startsWithVowelSound(final String name) {
    final var first = name.charAt(0);
    if (name.length() > 1 && Character.isUpperCase(first) && Character.isUpperCase(name.charAt(1))) {
      return "AEFHILMNORSX".indexOf(first) >= 0;
    }
    if ("aeiouAEIOU".indexOf(first) < 0) return false;
    final var lower = name.toLowerCase(Locale.ROOT);
    for (final var consonantSound : CONSONANT_SOUNDING_VOWELS) {
      if (lower.startsWith(consonantSound)) return false;
    }
    return true;
  }

  /** Openings spelled with a vowel and spoken with a consonant: a Unit, a User, a Euro, a One. */
  private static final List<String> CONSONANT_SOUNDING_VOWELS = List.of(
    "uni",
    "use",
    "usu",
    "uti",
    "ura",
    "eu",
    "one",
    "once"
  );

  /**
   * Why a {@code via} row's method cannot convert: it returns {@code returned}, which the member
   * {@code owner} writes {@code property} through, taking {@code taken}, does not take. The end of
   * a {@link #viaClassRefused} sentence.
   */
  public static String viaResultNotTaken(
    final String returned,
    final String owner,
    final String property,
    final String taken
  ) {
    return (
      "returns " +
      returned +
      ", which the member " +
      owner +
      " writes " +
      property +
      " through does not take: it takes " +
      taken
    );
  }

  /**
   * Why a generic {@code via} method cannot convert: it returns {@code declared}, and no
   * instantiation of its type variables within their bounds lets the member {@code owner} writes
   * {@code property} through, taking {@code taken}, take the result. The end of a {@link
   * #viaClassRefused} sentence.
   */
  public static String viaResultNoInstantiation(
    final String declared,
    final String owner,
    final String property,
    final String taken
  ) {
    return (
      "returns " +
      declared +
      ", which no instantiation of its type variables lets the member " +
      owner +
      " writes " +
      property +
      " through take: it takes " +
      taken
    );
  }

  /**
   * Why a generic {@code via} method cannot convert: it is handed a value of {@code raw}, a generic
   * class used raw, where its parameter gives its type variables type arguments, so the call's
   * result is the erasure of {@code declared}, {@code erased}, which the member {@code owner}
   * writes {@code property} through, taking {@code taken}, does not take. The end of a {@link
   * #viaClassRefused} sentence.
   */
  public static String viaResultErased(
    final String declared,
    final String raw,
    final String erased,
    final String owner,
    final String property,
    final String taken
  ) {
    return (
      "returns " +
      declared +
      ", which a call handed a raw " +
      raw +
      " erases to " +
      erased +
      ", and the member " +
      owner +
      " writes " +
      property +
      " through does not take that: it takes " +
      taken
    );
  }

  /** Duplicate override row claiming an already-claimed source field. */
  public static String duplicateSourceRow(final String source, final String target, final String srcField) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": duplicate override row for source field '" +
      srcField +
      "'. Each (source, target) type pair may declare at most one row per source field."
    );
  }

  /**
   * A source property a mapper that converts backward writes into several targets, {@code targets}
   * in the order its rows write them: backward reads each source property back from one target.
   */
  public static String fanOutBothWays(
    final String source,
    final String target,
    final String srcField,
    final List<String> targets
  ) {
    final var named = new ArrayList<String>();
    for (final var each : targets) named.add("'" + each + "'");
    final var listed = String.join(", ", named.subList(0, named.size() - 1)) + " and " + named.getLast();
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": source property '" +
      srcField +
      "' is written into " +
      listed +
      ", and a mapper that converts both ways has no one target to read it back from. Fan it out" +
      " with Telescope.mapperForward(...), one row per target, or write '" +
      srcField +
      "' into one target with a single two-way row and fill the others another way, such as a" +
      " constant or compute row."
    );
  }

  /** A source property one row drops and another writes. */
  public static String droppedAndWritten(final String source, final String target, final String srcField) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": source property '" +
      srcField +
      "' is dropped by one row and written by another. Drop it, or write it, not both."
    );
  }

  /**
   * A {@code compute} row filling {@code tgtField} through {@code reference}, which Java binds as a
   * supplier taking no argument, while {@code sourceForm}, a form of the same name, takes the
   * source. The supplier is rarely the one meant, and nothing in the call says which is.
   */
  public static String computeSupplierHasASourceForm(
    final String source,
    final String target,
    final String tgtField,
    final String reference,
    final String sourceForm
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": compute(...) fills '" +
      tgtField +
      "' from " +
      reference +
      ", which Java binds as a supplier taking no argument, though " +
      sourceForm +
      " takes the source " +
      source +
      ". Hold the one meant in a static final Supplier or FromSource field, or give the form taking the" +
      " source a name of its own."
    );
  }

  /**
   * A {@code compute} row filling {@code tgtField} through {@code reference}, a function that takes
   * {@code takes}, which the source is not an instance of.
   */
  public static String computeFunctionOffSource(
    final String source,
    final String target,
    final String tgtField,
    final String reference,
    final String takes
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": compute(...) fills '" +
      tgtField +
      "' from " +
      reference +
      ", which takes " +
      takes +
      ", and the source " +
      source +
      " is not one. Name a method taking " +
      source +
      ", or a method of " +
      source +
      "."
    );
  }

  /**
   * A source property one row drops while another reads the source path {@code path} through it,
   * which backward writes back.
   */
  public static String droppedAndReadThrough(
    final String source,
    final String target,
    final String srcField,
    final String path
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": source property '" +
      srcField +
      "' is dropped by one row, and another reads the path '" +
      path +
      "' through it. Drop it, or read through it, not both."
    );
  }

  /**
   * A path a mapper writes through that steps through a class no write strategy builds, so a null
   * object of that class on the path cannot be built to take the value.
   */
  public static String pathIntermediateUnbuildable(
    final String source,
    final String target,
    final String path,
    final String intermediate
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": the path '" +
      path +
      "' steps through " +
      intermediate +
      ", which a write through the path builds where it is null, and no write strategy builds it. Give it" +
      " a public no-argument constructor, a public constructor taking its properties or a static builder()."
    );
  }

  /**
   * A path a mapper writes through that steps through a class the write strategy a hint names for
   * it, {@code strategy} ({@code CONSTRUCTOR}, {@code BUILDER} or {@code SETTERS}), does not build.
   */
  public static String pathIntermediateUnbuiltBy(
    final String source,
    final String target,
    final String path,
    final String intermediate,
    final String strategy
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": the path '" +
      path +
      "' steps through " +
      intermediate +
      ", which a write through the path builds where it is null, and writeStrategy = " +
      strategy +
      " for it finds " +
      unbuiltReason(strategy)
    );
  }

  /**
   * A pair a mapper converts whose side {@code bean} the mapper builds, and the write strategy the
   * mapper's {@code writeBeans} default names, {@code strategy} ({@code CONSTRUCTOR}, {@code
   * BUILDER} or {@code SETTERS}), does not build it.
   */
  public static String beanUnbuiltBy(
    final String source,
    final String target,
    final String bean,
    final String strategy
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": the mapper builds " +
      bean +
      ", and writeStrategy = " +
      strategy +
      ", which the mapper's writeBeans default names for it, finds " +
      unbuiltReason(strategy)
    );
  }

  /** What {@code strategy} finds missing on a class it does not build, and what to do instead. */
  private static String unbuiltReason(final String strategy) {
    return switch (strategy) {
      case "CONSTRUCTOR" -> "no public constructor whose parameter names match its properties. Switch to AUTO," +
      " BUILDER, or SETTERS, or add a name-matched constructor.";
      case "BUILDER" -> "no static builder() method returning a builder class. Switch to AUTO, CONSTRUCTOR, or" +
      " SETTERS, or add a builder().";
      default -> "no no-argument constructor a rebuild can call. Switch to AUTO, CONSTRUCTOR, or BUILDER, or add a" +
      " no-argument constructor the mapper's package can call.";
    };
  }

  /**
   * A path a mapper writes through that steps through a class the write strategy it is built
   * through, {@code strategy} as a hint names it or null for the one it takes, writes no {@code
   * property} into, so the value written through the path would be dropped.
   */
  public static String pathIntermediateUnwritable(
    final String source,
    final String target,
    final String path,
    final String intermediate,
    final String property,
    final String strategy
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": the path '" +
      path +
      "' steps through " +
      intermediate +
      ", and " +
      (strategy == null ? "the way it is built" : "writeStrategy = " + strategy + " for it") +
      " writes no '" +
      property +
      "' into it, so a write through the path would drop the value. Give " +
      intermediate +
      " a member that writes '" +
      property +
      (strategy == null ? "'." : "', or name a strategy that writes it.")
    );
  }

  /**
   * A pair a mapper converts whose side {@code bean} is built through {@code strategy} as a hint
   * names it, or, where {@code strategy} is null, through the one the shared order takes for it,
   * and that strategy writes no {@code property} into it although the mapper writes a value there,
   * so the value would be dropped.
   */
  public static String beanPropertyUnwritable(
    final String source,
    final String target,
    final String bean,
    final String property,
    final String strategy
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": the mapper writes '" +
      property +
      "' into " +
      bean +
      ", and " +
      (strategy == null ? "the way it is built" : "writeStrategy = " + strategy + " for it") +
      " writes no '" +
      property +
      "' into it, so the value would be dropped. Give " +
      bean +
      " a member that writes '" +
      property +
      (strategy == null ? "', or make it in a step, " + STEP + "." : "', or name a strategy that writes it.")
    );
  }

  /**
   * A {@code keep} row given to a factory other than {@code Telescope.edits}. Only an edit mapper
   * has operations that leave a target property alone; every other factory fills or defaults it.
   */
  public static String keepOutsideEdits(
    final String factory,
    final String source,
    final String target,
    final String property
  ) {
    return (
      factory +
      "(" +
      source +
      ", " +
      target +
      ", ...) cannot take keep(...) for '" +
      property +
      "': keep says no edit writes a target property, and only Telescope.edits writes into a target it is" +
      " handed. Use Telescope.edits(" +
      source +
      ".class, " +
      target +
      ".class, ...), or drop the row."
    );
  }

  /**
   * A {@code via} row naming an edit mapper, given to a factory other than {@code Telescope.edits}.
   * An edit mapper converts in one direction, which only another edit mapper runs it in.
   */
  public static String viaEditsOutsideEdits(
    final String factory,
    final String source,
    final String target,
    final String property
  ) {
    return (
      factory +
      "(" +
      source +
      ", " +
      target +
      ", ...) cannot convert '" +
      property +
      "' through an EditMapper: an edit mapper has no backward and runs only inside another edit mapper." +
      (factory.equals("Telescope.mapper")
        ? " Name a TwoWayMapper in the via row, or build this mapper with Telescope.edits."
        : " Name a Mapper in the via row, or build this mapper with Telescope.edits.")
    );
  }

  /**
   * A {@code via} row naming a mapper that converts one way, given to {@code Telescope.mapper},
   * which converts both ways.
   */
  public static String viaOneWayInTwoWay(final String source, final String target, final String property) {
    return (
      "Telescope.mapper(" +
      source +
      ", " +
      target +
      ", ...) converts both ways, and the via row for '" +
      property +
      "' names a Mapper, which converts one way. Name a TwoWayMapper in the row, or build this mapper with" +
      " Telescope.mapperForward."
    );
  }

  /**
   * The {@code backward} of a bridge generated for an edit mapper, which converts forward alone.
   */
  public static String editHasNoBackward(final String bridge) {
    return (
      bridge +
      " is the bridge of an edit mapper, which converts in the direction the edit flows and has no backward." +
      " Declare a mapper for the other direction."
    );
  }

  /**
   * The accessor at {@code position} of a {@code keep} or {@code drop} naming several properties,
   * which is a lambda taking {@code taken} rather than a method reference. javac writes one for
   * each accessor when it types their class as two unrelated types at once, such as a class and an
   * interface the class does not implement.
   */
  public static String severalAccessorsNotReferences(final String row, final int position, final String taken) {
    return (
      row +
      "(...) names properties of one class, and its accessor " +
      position +
      " is a lambda taking " +
      taken +
      ", not a method reference. javac writes a lambda for each accessor when they name a class and an" +
      " interface it does not implement; write a " +
      row +
      "(...) row for each class."
    );
  }

  /** A {@code keep} row beside a row of the same edit mapper that writes the same property. */
  public static String keepBesideWrite(final String source, final String target, final String property) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": keep(...) says no edit writes '" +
      property +
      "', and another row writes it. Remove the keep, or the row that writes '" +
      property +
      "'."
    );
  }

  /**
   * An edit mapper's target property that nothing accounts for: no row writes it, no source
   * property of its name fills it, and no {@code keep} names it. {@code namesakeRead} says the
   * source has a property of its name that another row reads or a {@code drop} leaves out.
   */
  public static String editUnfilled(
    final String source,
    final String target,
    final String tgtSlot,
    final String name,
    final boolean namesakeRead
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": an edit writes target " +
      tgtSlot +
      " '" +
      name +
      "', and nothing fills it: no row writes it and " +
      (namesakeRead
        ? "the source " + tgtSlot + " of its name is read by another row or dropped"
        : "the source has no " + tgtSlot + " of its name") +
      ". Add a row that writes '" +
      name +
      "', add it to " +
      source +
      ", or keep it with keep(...) when no edit may change it."
    );
  }

  /**
   * An edit mapper converting a value of a pair through the edit mapper of the pair's own that
   * {@code field} declares, while {@code field} holds none yet: a mapper used while the class
   * declaring {@code field} is still initialising.
   */
  public static String editElementMapperNotBuilt(final String field) {
    return (
      "An edit mapper converts through " +
      field +
      ", the pair's own edit mapper, and " +
      field +
      " holds none yet: a mapper was used while its class was still initialising. Use the mapper once the" +
      " class has initialised, or name the element mapper in a via(...) row."
    );
  }

  /**
   * An edit mapper converting a value of a pair through the edit mapper of the pair's own that
   * {@code field} declares, which cannot be read: a field of a package its module does not open.
   */
  public static String editElementMapperUnreadable(final String field) {
    return (
      "An edit mapper converts through " +
      field +
      ", the pair's own edit mapper, and cannot read the field: its module does not open the" +
      " package to io.github.eschizoid.telescope. Make the field and its class public in an exported" +
      " package, open the package, or name the element mapper in a via(...) row."
    );
  }

  /**
   * The class whose static initialiser builds an edit mapper, listing no field inside a native
   * image: the image was not told to keep its fields, so the edit mappers they declare cannot be
   * found.
   */
  public static String editFieldsNotRegistered(final String owner) {
    return (
      owner +
      " builds an edit mapper, and the native image lists none of its fields, so the edit mappers it" +
      " declares for the pairs below cannot be found. Register the class's fields for reflection, or" +
      " generate its bridges with telescope-codegen."
    );
  }

  /**
   * An edit mapper writing a property by name whose pair has more than one edit mapper of its own
   * among the fields an edit mapper looks in: {@code fields} names each, so which one converts the
   * property is not decided.
   */
  public static String editElementMappersAmbiguous(
    final String source,
    final String target,
    final String property,
    final List<String> fields
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": '" +
      property +
      "' converts through its pair's own edit mapper, and " +
      fields.size() +
      " fields declare one: " +
      String.join(", ", fields) +
      ". Keep one, or name the one to use in a via(...) row."
    );
  }

  /**
   * An edit mapper's {@code @Bridge} field whose property {@code property} converts a pair that
   * {@code element}, an edit mapper declared outside the owner's class and the pair's two classes,
   * is the mapper of: the pair is not converted through it unless a {@code via} row names it.
   */
  public static String editElementMapperUnreached(
    final String source,
    final String target,
    final String property,
    final String owner,
    final String element
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": '" +
      property +
      "' converts a pair " +
      element +
      " is the edit mapper of, and " +
      owner +
      " would not convert through it: an edit mapper converts a pair through its own edit mapper only" +
      " where it is declared in the owner's class or in one of the pair's two classes. Name it in a" +
      " via(...) row, as via(..., " +
      element +
      "), or move it into one of those classes."
    );
  }

  /**
   * An edit mapper's {@code into} or {@code patchInto} given a row whose target path steps through
   * something other than properties, which cannot be written into the objects a target holds.
   */
  public static String editPathNotProperties(final String source, final String target) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": into and patchInto write a target path into the objects the target holds, and a row of this" +
      " mapper writes through a path that steps through something other than properties. Call" +
      " forward(source) or patch(base, partial) for a new " +
      target +
      "."
    );
  }

  /**
   * An edit mapper's {@code patchInto} handed a {@code bean} with no setter that takes {@code
   * property}, a property it writes because the partial sends it or a row fills it. {@code
   * patchInto} updates the object it is given through its setters, as {@code into} does, so it
   * cannot update that property in place.
   */
  public static String patchIntoPropertyUnwritable(
    final String source,
    final String target,
    final String bean,
    final String property
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": patchInto writes '" +
      property +
      "' into the " +
      bean +
      " it is given through a setter, and " +
      bean +
      " has no setter that takes it, so patchInto cannot update it in place. Give " +
      bean +
      " a setter for '" +
      property +
      "', or call patch(base, partial) for a new " +
      bean +
      "."
    );
  }

  /**
   * A mapper's {@code into} handed a {@code bean} with no setter that takes {@code property}, a
   * property the mapper writes. {@code into} updates the object it is given through its setters, so
   * it cannot update that property in place.
   */
  public static String intoPropertyUnwritable(
    final String source,
    final String target,
    final String bean,
    final String property
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": into writes '" +
      property +
      "' into the " +
      bean +
      " it is given through a setter, and " +
      bean +
      " has no setter that takes it, so into cannot update it in place. Give " +
      bean +
      " a setter for '" +
      property +
      "', or call forward(source) for a new " +
      bean +
      "."
    );
  }

  /**
   * A mapper's {@code into} handed a {@code record}, which it cannot update in place: a record's
   * components are fixed once its canonical constructor has run.
   */
  public static String intoRecordTarget(final String source, final String target, final String record) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": into updates the object it is given in place, and " +
      record +
      " is a record, so it cannot: records are immutable. Call forward(source) for a new " +
      record +
      ", or make " +
      record +
      " a bean with a setter for each property the mapper writes."
    );
  }

  /**
   * The refusal of a {@code when(...)} row whose inner row is another {@code when(...)}. Both paths
   * refuse with these words.
   */
  public static String whenNested() {
    return (
      "Mapping.when(...) does not nest. Combine predicates with Predicate#and / Predicate#or " +
      "on a single when(...) row instead of stacking when(when(...))."
    );
  }

  /**
   * The refusal of a {@code when(...)} row whose inner row, of the row class {@code kind}, is not a
   * row it gates: one reading the source property {@code sourceField} into the target property
   * {@code targetField}, either null where the row names none. Both paths refuse with these words.
   */
  public static String whenWrapsOnly(final String kind, final String sourceField, final String targetField) {
    final var alternativeHint = kind.equals("ForwardOnlyTransformTo")
      ? "Mapping.toOneWay(src, tgt, fn) rows cannot be predicate-gated externally — fold the " +
        "predicate into the forward function (return the source value or a default based on the " +
        "predicate)."
      : "For field-level predicate gating on flat accessors, use Mapping.toOrElse(src, tgt, " +
        "defaultValue, predicate) — the source-value predicate applies the default when matched.";
    final var fields =
      sourceField == null && targetField == null
        ? ""
        : " (" +
          (sourceField == null ? "<telescope>" : sourceField) +
          " → " +
          (targetField == null ? "<telescope>" : targetField) +
          ")";
    return (
      "Mapping.when(...) wraps only telescope-based rows: to(srcAcc, targetTelescope), " +
      "to(srcTelescope, tgtAcc), to(srcTelescope, tgtTelescope), zip(srcTelescope, tgtTelescope), " +
      "constant(targetTelescope, value), compute(targetTelescope, supplier). " +
      alternativeHint +
      " Got inner row of kind " +
      kind +
      fields +
      "."
    );
  }

  /**
   * What a {@code when(...)} row's predicate throwing {@code failure} is reported with: the class
   * of the row it gates, {@code inner}, and the source property that row reads, {@code
   * sourceField}, or null where it reads none. Both paths report it in these words.
   */
  public static String whenPredicateThrew(final String inner, final String sourceField, final Throwable failure) {
    final var failureMessage = failure.getMessage();
    return (
      "Mapping.when(...) predicate threw — inner=" +
      inner +
      " (sourceField=" +
      (sourceField == null ? "<telescope>" : sourceField) +
      "). Predicate failure: " +
      className(failure.getClass()) +
      (failureMessage == null ? "" : ": " + failureMessage)
    );
  }

  /** Why the bridge a {@code Telescope.merge} field generates has no way back. */
  public static String mergeForwardOnly() {
    return (
      "A mapper Telescope.merge builds converts one way: the sources it reads cannot be rebuilt from what it" +
      " makes."
    );
  }

  /**
   * The failure of a merge's forward given no source of the class {@code missing}, by its binary
   * and simple names, which the row writing the target property {@code targetField} reads, among
   * the sources of the simple names {@code present}. Both paths fail in these words.
   */
  public static String mergeSourceMissing(
    final String missing,
    final String missingSimple,
    final String targetField,
    final List<String> present
  ) {
    return (
      "Telescope.merge: forward called without a source for class " +
      missing +
      " (required by the row writing target field '" +
      targetField +
      "'). Sources bag contains: " +
      present +
      ". Pass a value of " +
      missingSimple +
      " via Sources.of(...) or Sources.builder().with(...)."
    );
  }

  /**
   * The refusal of the merge row at {@code index} writing {@code tgtName}, which is not a property
   * of {@code target}, whose properties are {@code known}. Both paths refuse with these words.
   */
  public static String mergeNotATarget(
    final int index,
    final String tgtName,
    final String target,
    final List<String> known
  ) {
    return (
      "Telescope.merge: step at index " +
      index +
      " targets '" +
      tgtName +
      "', which is not a settable component/property of " +
      target +
      ". Known fields: " +
      known +
      "."
    );
  }

  /**
   * The refusal of the merge row at {@code index} writing {@code tgtName}, which a row before it
   * writes. Both paths refuse with these words.
   */
  public static String mergeClaimedTwice(final int index, final String tgtName) {
    return (
      "Telescope.merge: step at index " +
      index +
      " writes target field '" +
      tgtName +
      "' which an earlier step already claimed. Each target component may be written by at most one row."
    );
  }

  /**
   * The refusal of the {@code auto(source)} merge row at {@code index}, which matched {@code name}
   * by name between a source property of the type {@code sourceType} and a target property of the
   * type {@code targetType}, each written as {@code java.lang.reflect.Type} writes it. Both paths
   * refuse with these words.
   */
  public static String mergeAutoTypesDiffer(
    final int index,
    final String source,
    final String name,
    final String sourceType,
    final String targetType
  ) {
    return (
      "Telescope.merge: step at index " +
      index +
      " auto(" +
      source +
      ") matched field '" +
      name +
      "' by name but types differ: source=" +
      sourceType +
      ", target=" +
      targetType +
      ". Pre-convert the value into a matching-typed holder record, or rename to break the name match if this row was unintentional."
    );
  }

  /**
   * The refusal of the merge {@code from(...)} row at {@code index} whose reader {@code reference}
   * is not an accessor of a source class, which names no source the merge could look up. Both paths
   * and the verifier refuse with these words.
   */
  public static String mergeReaderNotAnAccessor(final int index, final String reference) {
    return (
      "Telescope.merge: step at index " +
      index +
      " reads through " +
      reference +
      ", which is not an accessor of a source: a from(...) row reads its source through an instance method" +
      " of the source's class taking no argument, the class the merge looks the source up by, and a static" +
      " method or a method of another object names no source. Read it through an accessor of a source" +
      " class, as from(Customer::name, Profile::name); a value computed from a source belongs in an accessor" +
      " of that source, or of a holder record given as one more source."
    );
  }

  /**
   * A mapper's {@code into} handed a {@code bean} whose container {@code property} nothing can
   * write: the bean holds no container for it, or one of class {@code container} that cannot be
   * changed, and has no setter to give it a new one. {@code container} is null where it holds none.
   */
  public static String intoUnwritable(
    final String operation,
    final String source,
    final String target,
    final String bean,
    final String property,
    final String container
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": " +
      operation +
      " writes '" +
      property +
      "' of the " +
      bean +
      " it is given, which holds " +
      (container == null ? "no container for it" : "a " + container + " that cannot be changed") +
      ", and " +
      bean +
      " has no setter for '" +
      property +
      "' to give it a new one, so " +
      operation +
      " cannot update it. Give " +
      bean +
      " a setter for '" +
      property +
      "' or a modifiable container, or call forward(source) for a new " +
      bean +
      "."
    );
  }

  /**
   * The refusal of a container write the registered container policy makes, such as a merge by
   * identifier finding two converted elements with one identifier, for {@code reason}, a sentence
   * the policy writes.
   */
  public static String intoElementsRefused(
    final String operation,
    final String source,
    final String target,
    final String bean,
    final String property,
    final String reason
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": " +
      operation +
      " cannot write '" +
      property +
      "' of the " +
      bean +
      " it is given. " +
      reason
    );
  }

  /**
   * A collection {@code property} of {@code owner} that is written while the owner's methods leave
   * its adder or remover undecided: each of {@code candidates} takes a {@code element}, and none is
   * named for the property or for another collection of the owner.
   *
   * @param noun {@code adder} or {@code remover}
   * @param named the name a method of that kind is named for the property under
   */
  public static String collectionMemberUndecided(
    final String owner,
    final String property,
    final String element,
    final String noun,
    final List<String> candidates,
    final String named
  ) {
    final var one = candidates.size() == 1;
    return (
      owner +
      " writes its collection '" +
      property +
      "' of " +
      element +
      " through the owner's " +
      noun +
      ", and " +
      listed(candidates) +
      (one ? " takes a " : " each take a ") +
      element +
      " with no name telling which collection " +
      (one ? "it belongs" : "they belong") +
      " to. Name the " +
      noun +
      " of '" +
      property +
      "' " +
      named +
      ", or give the other " +
      (one ? "method" : "methods") +
      " a name that starts with neither add nor remove."
    );
  }

  /**
   * The warning of a mapper writing collection {@code property} of {@code owner}, of {@code
   * element}, without an adder or remover because each of {@code candidates} could be it and none
   * is named for the property: the collection is written as one with no such method.
   *
   * @param noun {@code adder} or {@code remover}
   * @param named the name a method of that kind is named for the property under
   */
  public static String collectionMemberUnused(
    final String owner,
    final String property,
    final String element,
    final String noun,
    final List<String> candidates,
    final String named
  ) {
    final var one = candidates.size() == 1;
    return (
      owner +
      " writes its collection '" +
      property +
      "' of " +
      element +
      " without " +
      (noun.equals("adder") ? "an adder" : "a remover") +
      ": " +
      listed(candidates) +
      (one ? " takes a " : " each take a ") +
      element +
      " with no name telling which collection " +
      (one ? "it belongs" : "they belong") +
      " to, so " +
      (one ? "it is not" : "none is") +
      " used. Name the " +
      noun +
      " of '" +
      property +
      "' " +
      named +
      " to have it used, or give the other " +
      (one ? "method" : "methods") +
      " a name that starts with neither add nor remove."
    );
  }

  /**
   * What {@code explain()} adds to the line of {@code property} for {@code candidates} left unused.
   */
  public static String collectionMembersLeftUnused(final String property, final List<String> candidates) {
    return listed(candidates) + " left unused: no name says which belongs to '" + property + "'";
  }

  /**
   * How a mapper writes collection {@code property} of {@code owner}, a collection of {@code
   * element}, as {@code explain()} and the processor's notes say it.
   *
   * @param adder the adder's signature as a member of the owner, as {@code addLine(OrderLine)}, or
   *     null
   * @param remover the remover's signature, as the adder's, or null
   * @param backReference the element's back-reference property, or null
   * @param source where the back-reference was decided from, {@code ROW} or {@code MAPPED_BY}, or
   *     null with it
   * @param unused the methods an undecided choice left unused, as {@link
   *     #collectionMembersLeftUnused} says them, or null
   */
  public static String collectionWritten(
    final String owner,
    final String property,
    final String element,
    final String adder,
    final String remover,
    final String backReference,
    final String source,
    final String unused
  ) {
    final var line = new StringBuilder(owner).append('.').append(property).append(": ");
    if (adder != null) line.append("through ").append(owner).append('.').append(adder);
    else line.append("refilled in place");
    final var back = backReference == null ? null : element + "." + backReference;
    if (adder == null && back != null) {
      line
        .append(", back-reference ")
        .append(back)
        .append("ROW".equals(source) ? " set by backReference" : " set from mappedBy");
      if (remover == null) line.append(" and cleared on removal");
    }
    if (remover != null) line.append(", removed through ").append(owner).append('.').append(remover);
    else if (adder != null && back != null) line.append(", back-reference ").append(back).append(" cleared on removal");
    if (unused != null) line.append("; ").append(unused);
    return line.toString();
  }

  /** A {@code backReference} row whose element class is in no collection the mapper writes. */
  public static String backReferenceRowUnused(
    final String source,
    final String target,
    final String element,
    final String property
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": backReference(" +
      element +
      "::" +
      property +
      ") names an element of no collection the mapper converts. Remove the row, or name the" +
      " element class of a collection whose elements the mapper converts."
    );
  }

  /**
   * A {@code backReference} row whose property is of {@code type}, which is not the class of the
   * owner of any collection of {@code element} the mapper writes, those being {@code owners}.
   */
  public static String backReferenceRowNotOwner(
    final String source,
    final String target,
    final String element,
    final String property,
    final String type,
    final List<String> owners
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": backReference(" +
      element +
      "::" +
      property +
      ") names a property of type " +
      type +
      ", and the collections of " +
      element +
      " the mapper writes are held by " +
      listed(owners) +
      ". A back-reference is a property whose type is exactly its owner's class."
    );
  }

  /** A {@code backReference} row naming a property the conversion of each element writes. */
  public static String backReferenceRowFilled(
    final String source,
    final String target,
    final String element,
    final String property
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": backReference(" +
      element +
      "::" +
      property +
      ") names a property the conversion of each element already writes from the source. Remove" +
      " the row, or drop the property from the element's conversion."
    );
  }

  /** A {@code backReference} row naming a property of the element with no setter for the owner. */
  public static String backReferenceRowUnwritable(
    final String source,
    final String target,
    final String element,
    final String property
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": backReference(" +
      element +
      "::" +
      property +
      ") names a property " +
      element +
      " has no public setter for, so it cannot be pointed at the owner."
    );
  }

  /** Two {@code backReference} rows for one element class. */
  public static String duplicateBackReferenceRow(final String element) {
    return (
      "Duplicate backReference row for " +
      element +
      ". Each element class may declare at most one backReference(...) row per mapper."
    );
  }

  /**
   * {@code ADDERS}, which is no write strategy, named where a strategy is read from configuration
   * under {@code key}.
   */
  public static String addersRemoved(final String key) {
    return (
      key +
      " names ADDERS, which is no write strategy: a collection is written through its owner's adder" +
      " whenever the owner has one, whatever strategy builds the owner. Name BUILDER, CONSTRUCTOR or" +
      " SETTERS, or remove the setting."
    );
  }

  /** {@code names} as {@code a}, {@code a and b} or {@code a, b and c}. */
  private static String listed(final List<String> names) {
    if (names.size() == 1) return names.getFirst();
    return String.join(", ", names.subList(0, names.size() - 1)) + " and " + names.getLast();
  }

  /** Duplicate override row claiming an already-claimed target field. */
  public static String duplicateTargetRow(final String source, final String target, final String tgtField) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": duplicate override row for target field '" +
      tgtField +
      "'. Each (source, target) type pair may declare at most one row per target field."
    );
  }

  /**
   * A row that writes the mapper's target ({@code constant}, {@code compute}, {@code to} or {@code
   * zip}) whose target names a property of a class the mapper's target neither is nor extends. Such
   * a row always writes on the mapper's target, so the property it names is not one the target has.
   */
  public static String targetRowOffTarget(
    final String source,
    final String target,
    final String row,
    final String owner,
    final String tgtField
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": " +
      row +
      " row writes '" +
      tgtField +
      "' of " +
      owner +
      ", which " +
      target +
      " neither is nor extends. Name the property through " +
      target +
      " or a class it extends."
    );
  }

  /**
   * A row whose target path narrows the mapper's target, with {@code as(...)}, to a class the
   * target neither is nor extends. The narrowing never matches the target the mapper builds, so the
   * row would never write.
   */
  public static String targetPathNarrowsOffTarget(
    final String source,
    final String target,
    final String row,
    final String narrowed
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": " +
      row +
      " row's target path narrows to " +
      narrowed +
      ", which " +
      target +
      " neither is nor extends, so it never writes on " +
      target +
      ". Narrow to " +
      target +
      " or a class it extends."
    );
  }

  /**
   * A row whose target path starts at a class the mapper's target neither is, extends, nor is
   * extended by, and that cannot be started again at the target because its first step off the root
   * is not an accessor navigation: the path starts at a lens, reaches its first property through an
   * iso or a bridge, or writes the root value itself. Such a path can never write the target.
   */
  public static String targetPathNotOnTarget(
    final String source,
    final String target,
    final String row,
    final String root
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": " +
      row +
      " row's target path starts at " +
      root +
      ", which " +
      target +
      " neither is nor extends nor is extended by, and cannot be started again at " +
      target +
      " because its first step off the root is not an accessor navigation such as field(...)." +
      " Start the path at " +
      target +
      "."
    );
  }

  /**
   * A {@code constant} row that replaces the mapper's target with its value, through a path started
   * at a supertype or subtype of the target, whose value is not an instance of the target.
   */
  public static String targetValueOffTarget(
    final String source,
    final String target,
    final String row,
    final String valueClass
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": " +
      row +
      " row replaces the whole " +
      target +
      " with a value of class " +
      valueClass +
      ", which is not a " +
      target +
      ". Use a value of class " +
      target +
      "."
    );
  }

  /**
   * A write through a row's target path, started at a supertype or subtype of the mapper's target
   * or at a class that is not known, that returned something other than a target instance or null:
   * a lens setter, iso or bridge that built another class in place of the target it was given.
   */
  public static String targetPathWroteOffTarget(
    final String source,
    final String target,
    final String row,
    final String writtenClass
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": " +
      row +
      " row's target path returned " +
      writtenClass +
      " from a write on " +
      target +
      ", which is not a " +
      target +
      ". A setter or conversion on a path started at another class must return the instance it is given, or another " +
      target +
      "."
    );
  }

  /**
   * A row that reads the mapper's source through a path ({@code to} or {@code zip}) whose first
   * component hop names a property of a class the mapper's source neither is nor extends. A source
   * the mapper is given is not certain to be an instance of that class, and a subclass's property
   * is read only after narrowing to the subclass.
   */
  public static String sourceRowOffSource(
    final String source,
    final String target,
    final String row,
    final String owner,
    final String srcField
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": " +
      row +
      " row reads '" +
      srcField +
      "' of " +
      owner +
      ", which " +
      source +
      " neither is nor extends. Name the property through " +
      source +
      " or a class it extends, and narrow with as(...) first to read a property only a subclass of " +
      source +
      " has."
    );
  }

  /**
   * A row whose source path narrows the mapper's source, with {@code as(...)}, to a class the
   * source neither is, extends, nor is extended by. The narrowing never matches a source the mapper
   * is given, so the row would never read.
   */
  public static String sourcePathNarrowsOffSource(
    final String source,
    final String target,
    final String row,
    final String narrowed
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": " +
      row +
      " row's source path narrows to " +
      narrowed +
      ", which " +
      source +
      " neither is nor extends nor is extended by, so it never reads a " +
      source +
      ". Narrow to " +
      source +
      ", a class it extends, or a subclass of it."
    );
  }

  /**
   * A row whose source path starts at a class the mapper's source neither is, extends, nor is
   * extended by, and that cannot be started again at the source because its first step off the root
   * is not an accessor navigation: the path starts at a lens, reaches its first property through an
   * iso or a bridge, or reads the root value itself. Such a path can never read the source.
   */
  public static String sourcePathNotOnSource(
    final String source,
    final String target,
    final String row,
    final String root
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": " +
      row +
      " row's source path starts at " +
      root +
      ", which " +
      source +
      " neither is nor extends nor is extended by, and cannot be started again at " +
      source +
      " because its first step off the root is not an accessor navigation such as field(...)." +
      " Start the path at " +
      source +
      "."
    );
  }

  /**
   * A row's source path, started at a subtype of the mapper's source or at an interface a source
   * may implement, given a source that is not an instance of that class: the path reads only that
   * class.
   */
  public static String sourcePathGivenOffRoot(
    final String source,
    final String target,
    final String row,
    final String root,
    final String givenClass
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": " +
      row +
      " row's source path starts at " +
      root +
      " and was given a " +
      givenClass +
      ", which is not a " +
      root +
      ". Give the mapper only a " +
      root +
      " here, or start the path at " +
      source +
      "."
    );
  }

  /**
   * A write through a row's source path, started at a supertype of the mapper's source or at a
   * class that is not known, that returned something other than a source instance or null: a lens
   * setter, iso or bridge that built another class in place of the source it was given.
   */
  public static String sourcePathWroteOffSource(
    final String source,
    final String target,
    final String row,
    final String writtenClass
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": " +
      row +
      " row's source path returned " +
      writtenClass +
      " from a write on " +
      source +
      ", which is not a " +
      source +
      ". A setter or conversion on a path started at another class must return the instance it is given, or another " +
      source +
      "."
    );
  }

  /** Strict-bijection failure: a target field has no same-name source and no row. */
  public static String noSameNameSource(
    final String source,
    final String target,
    final String tgtSlot,
    final String srcSlot,
    final String name
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": target " +
      tgtSlot +
      " '" +
      name +
      "' has no same-name source " +
      srcSlot +
      ". Add a rename row to(sourceAccessor, targetAccessor) that maps to '" +
      name +
      "'."
    );
  }

  /**
   * Strict-bijection failure: a target field no row writes, whose same-name source a row renames or
   * drops, so nothing pairs with it by name.
   */
  public static String sameNameSourceRead(
    final String source,
    final String target,
    final String tgtSlot,
    final String srcSlot,
    final String name
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": target " +
      tgtSlot +
      " '" +
      name +
      "' is not paired with the source " +
      srcSlot +
      " of its name, which another row reads or drops. Add a row that writes '" +
      name +
      "'."
    );
  }

  /** Strict-bijection failure: a source field has no same-name target and no row. */
  public static String noSameNameTarget(
    final String source,
    final String target,
    final String srcSlot,
    final String tgtSlot,
    final String name
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": source " +
      srcSlot +
      " '" +
      name +
      "' has no same-name target " +
      tgtSlot +
      ". Add a rename row to(sourceAccessor, targetAccessor) that consumes '" +
      name +
      "'."
    );
  }

  /**
   * Strict-bijection failure: a source field no row at its pair reads, whose same-name target a row
   * reading another field writes, named by a {@code drop} given no target class. Such a drop is
   * keyed to the mapper's own target class, so it applies at no pair whose target is another class;
   * the drop naming the pair's target class applies at the pair.
   *
   * @param dropOwner the simple name of the class the drop's accessor is applied to
   * @param dropMethod the name of the method the drop's accessor reads
   */
  public static String keptFieldDroppedAtTop(
    final String source,
    final String target,
    final String srcSlot,
    final String tgtSlot,
    final String name,
    final String dropOwner,
    final String dropMethod
  ) {
    final var accessor = dropOwner + "::" + dropMethod;
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": source " +
      srcSlot +
      " '" +
      name +
      "' has no same-name target " +
      tgtSlot +
      ". drop(" +
      accessor +
      ") applies only where the mapper's own target is written; use drop(" +
      accessor +
      ", " +
      target +
      ".class) to drop '" +
      name +
      "' here."
    );
  }

  /**
   * Map-valued pair whose key types differ — auto-lifting preserves source keys, so keys must
   * match.
   */
  public static String incompatibleMapKeys(final String componentName, final String srcKey, final String tgtKey) {
    return (
      "Deep map: component '" +
      componentName +
      "' has incompatible Map key types — source " +
      srcKey +
      " vs target " +
      tgtKey +
      ". Key types must match exactly; auto-lifting preserves the source keys."
    );
  }

  /**
   * A generic container used raw, paired with a container that fixes element types other than
   * {@code Object}: nothing says the raw side's elements are of those types.
   */
  public static String unprovableRawElements(final String componentName, final String rawType, final String fixedType) {
    return (
      "Deep map: component '" +
      componentName +
      "' pairs " +
      rawType +
      ", a generic container used raw, with " +
      fixedType +
      ", which fixes its element types. Nothing says the raw side's elements are of those types, so they " +
      "cannot be copied across unconverted. Declare the raw side's type arguments, or convert it with " +
      step(componentName) +
      "."
    );
  }

  /** A sorted set target whose converted element class does not implement {@code Comparable}. */
  public static String unorderableSortedElement(
    final String componentName,
    final String containerType,
    final String elementType
  ) {
    return (
      "Deep map: component '" +
      componentName +
      "' is a " +
      containerType +
      ", a sorted set whose element " +
      elementType +
      " does not implement Comparable. The source's elements are converted to it, so no" +
      " comparator the source carries can order them either. Make " +
      elementType +
      " Comparable, declare the field as a set that keeps no order, or build the set with a comparator in" +
      " " +
      step(componentName) +
      "."
    );
  }

  /**
   * A sorted set whose elements are converted, rebuilt from a source ordered by a comparator, which
   * orders the type being converted away from.
   */
  public static String comparatorAcrossConversion() {
    return (
      "Deep map: a custom sorted-set comparator cannot be reused with changed element types." +
      " Build the set with a comparator of its own in a step, " +
      STEP +
      "."
    );
  }

  /**
   * A sorted container rebuilt from a source ordered by a comparator, where the class built has no
   * public constructor that can be handed that comparator.
   */
  public static String noComparatorConstructor(final String implName) {
    return (
      "Deep map: " +
      implName +
      " declares no public constructor taking a Comparator, so the source's ordering cannot be carried" +
      " into it. Declare one, declare the field as the interface, or build it in a step, " +
      STEP +
      "."
    );
  }

  /**
   * A sorted map target whose key class does not implement {@code Comparable} and whose class
   * cannot be handed the comparator a source might carry.
   */
  public static String unorderableSortedKey(
    final String componentName,
    final String containerType,
    final String keyType
  ) {
    return (
      "Deep map: component '" +
      componentName +
      "' is a " +
      containerType +
      ", a sorted map whose key " +
      keyType +
      " does not implement Comparable, and which cannot be handed the comparator a source carries," +
      " so nothing can order its keys. Make " +
      keyType +
      " Comparable, declare the field as a map that keeps no order, declare a constructor taking a" +
      " Comparator, or build the map with a comparator in " +
      step(componentName) +
      "."
    );
  }

  /**
   * An interface or abstract container type whose family builds a class that is not one of it, so
   * nothing a rebuild can make fits the field.
   */
  public static String noDefaultImplementation(final String declared, final String familyDefault) {
    return (
      "Deep map: " +
      declared +
      " has no instance of its own, and the class a rebuild builds in its place, " +
      familyDefault +
      ", is not a " +
      declared +
      ". Declare the field as a concrete container, or build it in a step, " +
      STEP +
      "."
    );
  }

  /**
   * A container class with no no-argument constructor that the code rebuilding it can call: none at
   * all, a private one, or a package-private or protected one declared in a package the rebuild is
   * not generated into.
   */
  public static String noReachableConstructor(final String declared) {
    return (
      "Deep map: " +
      declared +
      " has no no-argument constructor a rebuild can call. A public one is called from anywhere, and a" +
      " package-private or protected one only by a rebuild generated into its own package. Declare one," +
      " or build it in a step, " +
      STEP +
      "."
    );
  }

  /** A container built from the class of its keys, declared without naming one. */
  public static String noKeyClass(final String declared) {
    return (
      "Deep map: " +
      declared +
      " is built from the class of its keys, and this declaration names none. Declare its key type, or" +
      " build it in a step, " +
      STEP +
      "."
    );
  }

  /**
   * The start of the refusal a sorted container's insert earns, up to the class of the element or
   * key it could not order, which only the value being inserted can name. A renderer that has the
   * value appends its class, {@link #unorderableInsertComparable}, and {@link
   * #unorderableInsertAdvice}; one writing code for a value it does not have writes the same three
   * pieces around the expression that will.
   */
  public static String unorderableInsertHead(final String container, final boolean map) {
    return "Deep map: " + container + (map ? " keeps its keys in order, and " : " keeps its elements in order, and ");
  }

  /** The middle of that refusal, after the class of the value it could not order. */
  public static String unorderableInsertComparable(final boolean comparable) {
    return comparable
      ? " could not be ordered there, though its type implements Comparable"
      : " could not be ordered there, and its type does not implement Comparable";
  }

  /**
   * The middle of that refusal where no value can be named: a bulk insert failed, and inserting the
   * same source one value at a time met nothing that failed.
   */
  public static String unorderableInsertUnnamed(final boolean map) {
    return (
      (map ? "a key" : "an element") +
      " could not be ordered there, which a second pass over the source did not meet again to name"
    );
  }

  /** The end of that refusal: where an ordering could come from instead. */
  public static String unorderableInsertAdvice(final boolean map) {
    return (
      (map ? ". Supply an ordering these keys accept" : ". Supply an ordering these elements accept") +
      " in a step, " +
      STEP +
      ", or declare the target as a " +
      (map ? "map" : "set") +
      " that keeps no order. The cause is the cast itself."
    );
  }

  /**
   * Two enums whose constants do not line up by name in a direction the mapper converts. {@code
   * missingOnTarget} lists the source constants forward has nowhere to send, and {@code
   * missingOnSource} the target constants backward has nowhere to send; the caller passes an empty
   * list for a direction the mapper does not run.
   */
  public static String unmatchedEnumConstants(
    final String componentName,
    final String srcType,
    final String tgtType,
    final List<String> missingOnTarget,
    final List<String> missingOnSource
  ) {
    final var sb = new StringBuilder("Component '")
      .append(componentName)
      .append("' maps enum ")
      .append(srcType)
      .append(" to enum ")
      .append(tgtType)
      .append(" by constant name, but");
    if (!missingOnTarget.isEmpty()) {
      sb.append(" ").append(tgtType).append(" has no constant named ").append(String.join(", ", missingOnTarget));
      if (!missingOnSource.isEmpty()) sb.append(", and");
    }
    if (!missingOnSource.isEmpty()) {
      sb
        .append(" ")
        .append(srcType)
        .append(" has no constant named ")
        .append(String.join(", ", missingOnSource))
        .append(", which the backward direction needs");
    }
    sb.append(". Add the missing constants, or convert the component explicitly");
    if (missingOnTarget.isEmpty()) {
      sb.append(", or map forward only (Telescope.mapperForward, or @Bridge(lenient = true))");
    }
    return sb.append(".").toString();
  }

  /** The row that converts a pair both ways, as a refusal names it. */
  private static final String TWO_WAY_ROW = "to(source, target, forward, backward)";

  /** The row that converts a pair forward only, as a refusal names it. */
  private static final String ONE_WAY_ROW = "toOneWay(source, target, forward)";

  /**
   * A number widened to a type that holds each of its values, on a mapper that also converts back,
   * where the way back would narrow.
   */
  public static String wideningOneWay(final String componentName, final String srcType, final String tgtType) {
    return (
      "Component '" +
      componentName +
      "' widens " +
      srcType +
      " to " +
      tgtType +
      ", which converts forward only: the way back would narrow " +
      tgtType +
      " to " +
      srcType +
      " and can lose the value. Convert it both ways with a " +
      TWO_WAY_ROW +
      " row, or map forward only (Telescope.mapperForward, or @Bridge(lenient = true))."
    );
  }

  /** A number converted to a type that does not hold each of its values. */
  public static String narrowing(final String componentName, final String srcType, final String tgtType) {
    return (
      "Component '" +
      componentName +
      "' would narrow " +
      srcType +
      " to " +
      tgtType +
      ", which can lose the value, so it is not converted without a row. Convert it with a " +
      TWO_WAY_ROW +
      " row, or a " +
      ONE_WAY_ROW +
      " row on a forward-only mapper."
    );
  }

  /**
   * A {@code String} paired with a date or time, whose text has no one format. Where the date or
   * time is the source, {@code formatsSource}, the refusal names the rows that take the pattern;
   * otherwise the rows that take a conversion each way.
   */
  public static String textNeedsFormat(
    final String componentName,
    final String srcType,
    final String tgtType,
    final boolean formatsSource
  ) {
    final var head =
      "Component '" +
      componentName +
      "' pairs " +
      srcType +
      " with " +
      tgtType +
      ", and text converts to and from a date or time only in a format, which nothing here names. ";
    if (formatsSource) {
      return (
        head +
        "Convert it with a toFormatted(source, target, pattern) row, which formats and parses in the" +
        " pattern the text uses, or a toFormattedOneWay(source, target, pattern) row on a forward-only mapper."
      );
    }
    return (
      head +
      "Convert it with a " +
      TWO_WAY_ROW +
      " row that parses and formats in the format the text uses, or a " +
      ONE_WAY_ROW +
      " row on a forward-only mapper."
    );
  }

  /**
   * A value a built-in conversion cannot convert: a {@code String} that is no {@code what}, read
   * from {@code componentName}. {@code what} is the phrase {@link #scalarPhrase} gives, and the
   * message reads {@code 'total' got "12x", not a BigDecimal}. An element of a container is named
   * by the property holding it, and {@link #notAValueAt} adds where in the container it is.
   */
  public static String notAValue(final String componentName, final String value, final String what) {
    return notAValueHead(componentName) + value + notAValueTail(what);
  }

  /** The text {@link #notAValue} puts before the value, which generated code writes as is. */
  public static String notAValueHead(final String componentName) {
    return notAValueName(componentName) + "' got \"";
  }

  /**
   * The component a property paired under two names is named by in a refusal of its value: {@code
   * name → label} for a source's {@code name} written into a target's {@code label}. An element of
   * such a property is named by it too, as {@code 'name → label[1]'}.
   */
  public static String renamedComponent(final String source, final String target) {
    return source + " → " + target;
  }

  /**
   * The text {@link #notAValue} opens with, up to the end of the property's name: {@code 'total}.
   * An element of a container is named by the property holding it.
   */
  public static String notAValueName(final String componentName) {
    final var bracket = componentName.indexOf('[');
    return "'" + (bracket < 0 ? componentName : componentName.substring(0, bracket));
  }

  /**
   * Where an element is in its container, as {@link #notAValueAt} writes it: {@code [1]} for the
   * element at index 1 of a list, {@code [k]} for the value at key {@code k} of a map.
   */
  public static String elementPosition(final Object position) {
    return "[" + position + "]";
  }

  /**
   * {@code message}, a refusal {@link #notAValue} gives for an element of {@code componentName}'s
   * container, with {@code position}, where that element is as {@link #elementPosition} writes it,
   * after the property's name: {@code 'a' got "x", not an Integer} for the element at index 1 reads
   * {@code 'a[1]' got "x", not an Integer}. The position of an element within that element, already
   * there, follows it, so an element of a list of lists reads {@code 'a[1][0]'}. An element of a
   * set or of an {@code Optional} has no position but its value, which the message already shows.
   * Null where {@code message} is no such refusal.
   */
  public static String notAValueAt(final String message, final String componentName, final String position) {
    final var name = notAValueName(componentName);
    if (message == null || !(message.startsWith(name + "'") || message.startsWith(name + "["))) return null;
    return name + position + message.substring(name.length());
  }

  /**
   * A JSON value a binder cannot take into the property at {@code path}, in the words {@link
   * #notAValue} refuses a text value with. {@code got} is the value as the document writes it,
   * {@code 1.5} or {@code "12x"}, or the kind of a structure, {@code an object} or {@code an
   * array}; {@code what} is the property's type with its article, as {@link #scalarPhrase} writes a
   * scalar. The message reads {@code 'lines[1].quantity' got 1.5, not an int, at line 3, column
   * 18}. A path names a nested property after its parent, joined by a dot, and an element by its
   * position as {@link #elementPosition} writes it. An empty path is the document itself. {@code
   * path} names each property by its Java name and {@code jsonPath} by the key it reads; where the
   * two differ, both are given: {@code 'partner.id' (JSON 'partner.partner_id')}.
   */
  public static String jsonNotAValue(
    final String path,
    final String jsonPath,
    final String got,
    final String what,
    final int line,
    final int column
  ) {
    return refusedValue(jsonSubject(path, jsonPath), got, what) + jsonAt(line, column);
  }

  /**
   * A value an untyped map holds that the property at {@code path} does not take, in the words
   * {@link #jsonNotAValue} refuses a JSON value with, less the location a map does not have: {@code
   * 'lines[1].quantity' got 1.5, not an int}. {@code got} is the value as {@link #mapValueShown}
   * shows it, and {@code what} the property's type with its article. An empty path is the value
   * itself.
   */
  public static String mapValueRefused(final String path, final String got, final String what) {
    return refusedValue(path.isEmpty() ? "the value" : "'" + path + "'", got, what);
  }

  /**
   * A value from an untyped map as a refusal shows it: text, any {@code CharSequence}, in double
   * quotes, a character in single quotes, a number, a boolean or an enum constant as it stands, and
   * anything else by its kind: {@code a Map}, {@code a List}, {@code an Instant}.
   */
  public static String mapValueShown(final Object value) {
    return switch (value) {
      case null -> "null";
      case CharSequence text -> "\"" + text + "\"";
      case Character c -> "'" + c + "'";
      case Number n -> String.valueOf(n);
      case Boolean b -> String.valueOf(b);
      case Enum<?> constant -> constant.name();
      case Map<?, ?> map -> "a Map";
      case List<?> list -> "a List";
      case Set<?> set -> "a Set";
      default -> value.getClass().isArray() ? "an array" : withArticle(value.getClass().getSimpleName());
    };
  }

  /**
   * An untyped map with no value for keys its target requires. {@code missing} names each key and
   * the property it fills, {@code "sku" (component 'sku')}, and {@code path} where the map is,
   * empty for the map a binder was handed. A key holding {@code null} counts as missing.
   *
   * @param prefix what refuses, {@code Telescope.fromMap} or a generated binder's method
   */
  public static String mapMissingRequired(
    final String prefix,
    final String path,
    final List<String> missing,
    final String target
  ) {
    return (
      prefix +
      ": " +
      (path.isEmpty() ? "the map" : "the map at '" + path + "'") +
      " carries no value for required " +
      (missing.size() == 1 ? "key " : "keys ") +
      String.join(", ", missing) +
      " of " +
      target
    );
  }

  /** The words every refusal of a value reads in: {@code 'qty' got 1.5, not an int}. */
  private static String refusedValue(final String subject, final String got, final String what) {
    return subject + " got " + got + ", not " + what;
  }

  /**
   * A JSON object with no value for keys its target requires. {@code missing} names each key and
   * the property it fills, {@code "sku" (component 'sku')}, and {@code path} where the object is,
   * empty for the document itself, by Java names and {@code jsonPath} by keys, as {@link
   * #jsonNotAValue} gives them. A key holding {@code null} counts as missing, as it does for an
   * untyped map.
   */
  public static String jsonMissingRequired(
    final String path,
    final String jsonPath,
    final List<String> missing,
    final String target,
    final int line,
    final int column
  ) {
    return (
      "TelescopeJson.fromJson: " +
      (path.isEmpty() ? "the document" : "the object at " + jsonSubject(path, jsonPath)) +
      " carries no value for required " +
      (missing.size() == 1 ? "key " : "keys ") +
      String.join(", ", missing) +
      " of " +
      target +
      jsonAt(line, column)
    );
  }

  /**
   * A property of {@code target} no row names, whose declared type has no reading from JSON. {@code
   * kind} is {@code component} for a record and {@code property} for a bean, and {@code reason}
   * names the innermost type at fault and the remedy.
   */
  public static String jsonUnbindable(
    final String kind,
    final String name,
    final String target,
    final String declared,
    final String reason
  ) {
    return (
      "TelescopeJson.fromJson: " +
      kind +
      " '" +
      name +
      "' of " +
      target +
      " is declared " +
      declared +
      " and no row names it: " +
      reason
    );
  }

  /**
   * Why a JSON binder has no reading for a declared type of the kind {@code kind} {@link
   * MapValueTypes#classify} sorted it into, naming the innermost type at fault and the remedy, or
   * null for a kind it reads. {@code binaryName} is the class's binary name, null where the type
   * names none, and {@code typeName} the type as it is written.
   */
  public static String jsonNoReading(final MapValueTypes.Kind kind, final String binaryName, final String typeName) {
    return switch (kind) {
      case COLLECTION_SUBTYPE -> binaryName +
      " is a collection subtype; declare it as List/Set/Map/Optional, or " +
      JSON_ROW;
      case UNKNOWN_JDK -> binaryName + " can't be read from a JSON value; " + JSON_ROW;
      case NO_BINDER -> binaryName + " is neither a record nor a class with properties to bind; " + JSON_ROW;
      case UNSUPPORTED -> typeName +
      " can't be read from a JSON value (type variable / array / unsupported kind); " +
      JSON_ROW;
      default -> null;
    };
  }

  /**
   * Why a JSON binder cannot read the keys of a map whose key type, written {@code typeName}, is of
   * the kind {@code kind}, or null for a key type it reads from a JSON object's text: a {@code
   * String}, an enum, a JDK value type or a primitive's wrapper.
   */
  public static String jsonNoKeyReading(final MapValueTypes.Kind kind, final String typeName) {
    return switch (kind) {
      case CAST, ENUM, STRING_BUILT, SCALAR -> null;
      default -> "a JSON object's keys are text, and " +
      typeName +
      " is not read from text; declare the key as a String, an enum or a JDK value type, or " +
      JSON_ROW;
    };
  }

  private static final String JSON_ROW = "name it with an extract(key, accessor, converter) row";

  /** A type the binder is asked to build that is neither a record nor a bean it can build. */
  public static String jsonNotBindable(final String type) {
    return (
      "TelescopeJson.fromJson: " +
      type +
      " is neither a record nor a class with properties to bind, so no JSON object can build it"
    );
  }

  /** A row naming a property its class does not have. */
  public static String jsonRowOffTarget(final String name, final String target, final List<String> known) {
    return (
      "TelescopeJson.fromJson: a row names '" +
      name +
      "', which is not a component or property of " +
      target +
      ". Known fields: " +
      known +
      "."
    );
  }

  /** Two rows naming one property. */
  public static String jsonDuplicateRow(final String name, final String target) {
    return "TelescopeJson.fromJson: two rows name '" + name + "' of " + target + "; keep one";
  }

  /** A row naming a property of a class the binder never builds. */
  public static String jsonRowNeverReached(final String name, final String rowClass, final String target) {
    return (
      "TelescopeJson.fromJson: a row names '" +
      name +
      "' of " +
      rowClass +
      ", which " +
      target +
      " never holds, so the row would never be read"
    );
  }

  /**
   * Two properties of one object reading the same key, by its own name, a row, {@code JsonProperty}
   * or {@code JsonAlias}. A streaming binder reads each value once, so the value cannot fill both.
   */
  public static String jsonKeyReadTwice(
    final String key,
    final String first,
    final String second,
    final String target
  ) {
    return (
      "TelescopeJson.fromJson: '" +
      first +
      "' and '" +
      second +
      "' of " +
      target +
      " both read the key \"" +
      key +
      "\", and a JSON value is read once; give one of them another key with @JsonProperty or a row," +
      " or drop the @JsonAlias that names it"
    );
  }

  /**
   * A property whose members name it with different keys through {@code JsonProperty}: a record's
   * constructor parameter and field, or a bean's setter and field. Databind refuses such a property
   * too.
   */
  public static String jsonKeyNamedTwice(
    final String kind,
    final String name,
    final String target,
    final List<String> keys
  ) {
    return (
      "TelescopeJson.fromJson: " +
      kind +
      " '" +
      name +
      "' of " +
      target +
      " is named " +
      "\"" +
      String.join("\" and \"", keys) +
      "\"" +
      " by @JsonProperty on the members it is written through, and a JSON value is read from one" +
      " key; give them one name"
    );
  }

  /**
   * A Jackson annotation on a type the binder builds that the binder does not read. {@code where}
   * names what carries it: {@code the class}, {@code constructor Partner(String)}, {@code property
   * 'id'}.
   */
  public static String jsonAnnotationUnsupported(final String annotation, final String where, final String target) {
    return (
      "TelescopeJson.fromJson: " +
      target +
      " carries @" +
      annotation +
      " on " +
      where +
      ", which JsonBinder does not read; it reads @JsonProperty, @JsonAlias and @JsonIgnore only." +
      " Read " +
      target +
      " with Jackson databind, or remove the annotation"
    );
  }

  /**
   * An enum constant {@code @JsonProperty} or {@code @JsonAlias} gives another name, which a JSON
   * binder reading constants by their exact names would read differently from databind.
   */
  public static String jsonEnumConstantRenamed(final String type, final String constant, final String annotation) {
    return (
      "TelescopeJson.fromJson: constant " +
      constant +
      " of " +
      type +
      " carries @" +
      annotation +
      ", which JsonBinder does not read; it reads an enum constant by its exact name. Read the type" +
      " holding it with Jackson databind, or remove the annotation"
    );
  }

  /**
   * The subject a JSON refusal opens with: the quoted path, with the path by keys after it where
   * the two differ, or the document itself.
   */
  private static String jsonSubject(final String path, final String jsonPath) {
    if (path.isEmpty()) return "the document";
    return "'" + path + "'" + (path.equals(jsonPath) ? "" : " (JSON '" + jsonPath + "')");
  }

  /** Where in a JSON document a message points: {@code , at line 3, column 18}. */
  private static String jsonAt(final int line, final int column) {
    return ", at line " + line + ", column " + column;
  }

  /** The text {@link #notAValue} puts after the value, which generated code writes as is. */
  public static String notAValueTail(final String what) {
    return "\", not " + what;
  }

  /**
   * What text a formatted row reads back has to be, with its article: {@code a LocalDate in the
   * format "dd.MM.yyyy"}, {@code an int in the format "#,##0"}, by {@code type}, the property's
   * type as a message names it.
   */
  public static String formattedPhrase(final String type, final String pattern) {
    return article(type) + type + " in the format \"" + pattern + "\"";
  }

  private static String article(final String noun) {
    return "aeiouAEIOU".indexOf(noun.charAt(0)) >= 0 ? "an " : "a ";
  }

  /**
   * Why a null is refused where it would have to be written into a primitive, {@code property} of
   * type {@code type}: {@code a value is needed here (Item.quantity is an int)}. {@code map} and
   * {@code apply} refuse it in these words, after the place the value was read from.
   *
   * @param property the primitive property, as {@code Item.quantity}
   * @param type the primitive, as {@code int}
   */
  public static String valueNeeded(final String property, final String type) {
    return "a value is needed here (" + property + " is " + article(type) + type + ")";
  }

  /** The head every refusal of a formatted row starts with: the row and the property it formats. */
  private static String formattedRow(final String row, final String property) {
    return "Mapping." + row + "(...) on '" + property + "': ";
  }

  /** A date and time row given a property of a class it does not format. */
  public static String formatNotATemporal(
    final String row,
    final String property,
    final String type,
    final String formatted
  ) {
    return (
      formattedRow(row, property) +
      "it formats " +
      formatted +
      ", and " +
      type +
      " is none of them. Convert it with a " +
      TWO_WAY_ROW +
      " row, or a " +
      ONE_WAY_ROW +
      " row on a forward-only mapper."
    );
  }

  /** A number row given a property of a class it does not format. */
  public static String formatNotANumber(final String row, final String property, final String type) {
    return (
      formattedRow(row, property) +
      "it formats a byte, short, int, long, float or double, their wrappers, BigInteger and BigDecimal, and " +
      type +
      " is none of them. Convert it with a " +
      TWO_WAY_ROW +
      " row, or a " +
      ONE_WAY_ROW +
      " row on a forward-only mapper."
    );
  }

  /**
   * A pattern the JDK does not compile, as a {@code kind} pattern ({@code date and time} or {@code
   * number}), for the reason it gives.
   */
  public static String formatPatternInvalid(
    final String row,
    final String property,
    final String pattern,
    final String kind,
    final String reason
  ) {
    return formattedRow(row, property) + "\"" + pattern + "\" is not a " + kind + " pattern: " + reason + ".";
  }

  /** A date and time pattern naming a field the property's type does not have. */
  public static String formatPatternMissesField(
    final String row,
    final String property,
    final String pattern,
    final String type,
    final String reason
  ) {
    return (
      formattedRow(row, property) +
      "the pattern \"" +
      pattern +
      "\" names a field " +
      article(type) +
      type +
      " does not have (" +
      reason +
      "). Name only the fields of " +
      type +
      "."
    );
  }

  /** An {@code Instant} formatted through a pattern with fields, given no zone to read them in. */
  public static String formatNeedsZone(final String row, final String property, final String pattern) {
    return (
      formattedRow(row, property) +
      "an Instant has a date and a time only in a time zone, and the pattern \"" +
      pattern +
      "\" is given none. Pass the zone: " +
      row +
      "(source, target, pattern, ZoneOffset.UTC)."
    );
  }

  /**
   * A pattern whose text, {@code text} for a sample value, does not read back as a value of the
   * property's type, which a row converting both ways reads on {@code backward} and {@code patch}.
   */
  public static String formatDoesNotReadBack(
    final String row,
    final String property,
    final String pattern,
    final String type,
    final String text,
    final String reason
  ) {
    return (
      formattedRow(row, property) +
      "the text the pattern \"" +
      pattern +
      "\" writes, such as \"" +
      text +
      "\", does not read back as " +
      article(type) +
      type +
      " (" +
      reason +
      "), which backward and patch need. Name every field " +
      article(type) +
      type +
      " is read from, or use " +
      row +
      "OneWay on a forward-only mapper."
    );
  }

  /**
   * A pattern whose text for {@code value}, {@code text}, reads back as {@code back}, another
   * value, which a row converting both ways would write on {@code backward} and {@code patch}.
   */
  public static String formatReadsBackAs(
    final String row,
    final String property,
    final String pattern,
    final String value,
    final String text,
    final String back
  ) {
    return (
      formattedRow(row, property) +
      "the pattern \"" +
      pattern +
      "\" writes " +
      value +
      " as \"" +
      text +
      "\", which reads back as " +
      back +
      ", so backward and patch would write another value than the one formatted. " +
      (TextFormats.formatsNumber(row)
        ? "Write every digit the values hold, without scientific notation, or use "
        : "Write each field in full, such as yyyy for the year and MM for the month, or use ") +
      row +
      "OneWay on a forward-only mapper."
    );
  }

  /**
   * A forward-only formatted row given to a mapper that converts both ways, which it cannot do for
   * {@code property}.
   */
  public static String formatOneWayInMapper(
    final String factory,
    final String source,
    final String target,
    final String row,
    final String property
  ) {
    return (
      factory +
      "(" +
      source +
      ", " +
      target +
      ", ...) cannot accept a Mapping." +
      row +
      "(...) row for '" +
      property +
      "': it formats forward only, and the mapper converts both ways. Use Telescope.mapperForward(" +
      source +
      ", " +
      target +
      ", ...), or Mapping." +
      row.substring(0, row.length() - "OneWay".length()) +
      "(...), which also parses."
    );
  }

  /**
   * What a value converted to {@code scalar} has to be, with its article: {@code an int}, {@code a
   * Long}, {@code a BigDecimal}, {@code a boolean}, or for an enum {@code a constant of Status}, by
   * {@code enumName}, the enum's name in source.
   */
  public static String scalarPhrase(final Scalar scalar, final boolean primitive, final String enumName) {
    final String noun;
    if (scalar == Scalar.ENUM) noun = "constant of " + enumName;
    else if (primitive) noun = scalar.primitive();
    else noun = scalar.className().substring(scalar.className().lastIndexOf('.') + 1);
    return withArticle(noun);
  }

  /** Terminal shape mismatch — no branch of the compatibility lattice applies. */
  public static String incompatibleShapes(final String componentName, final String srcType, final String tgtType) {
    return (
      "Deep map: component '" +
      componentName +
      "' has incompatible source/target shapes — " +
      srcType +
      " vs " +
      tgtType +
      ". Shapes must match: same scalar, both records/beans, or both same-kind container. For " +
      "differing scalar types, add a to(src, tgt, forward, backward) row to supply the conversion."
    );
  }

  /**
   * A bean property whose setter cannot take a value of the type its getter returns, on a path that
   * writes such a value: a mapper filling the property from a source, a lens, a navigator, or a
   * patch.
   */
  public static String setterCannotTake(
    final String owner,
    final String property,
    final String setter,
    final String readType,
    final String writeType
  ) {
    return (
      "Property '" +
      property +
      "' of " +
      owner +
      " is read as " +
      readType +
      ", but its setter " +
      setter +
      " takes " +
      writeType +
      ", so a value of the property's type cannot be written through it. Declare the setter with" +
      " the getter's type, or write the property through a conversion that produces " +
      writeType +
      "."
    );
  }

  /** A bean property with several setters, none of which Java would bind its value to alone. */
  public static String ambiguousSetters(
    final String owner,
    final String property,
    final String readType,
    final List<String> setters
  ) {
    return (
      "Property '" +
      property +
      "' of " +
      owner +
      " has several setters, " +
      String.join(", ", setters) +
      ", and no single one takes its type " +
      readType +
      " more specifically than the rest. Remove the extra setters, or add one that takes " +
      readType +
      "."
    );
  }

  /**
   * One {@code cases} row in a diagnostic, by the simple names of the two cases it pairs, as the
   * row is written at its call site.
   */
  public static String caseRow(final String sourceCase, final String targetCase) {
    return "cases(" + sourceCase + ".class, " + targetCase + ".class)";
  }

  /** A {@code cases} row naming a class no sealed interface permits, so it pairs nothing. */
  public static String notACase(final String row, final String className) {
    return (
      row +
      ": " +
      className +
      " is not a permitted subclass of a sealed interface. A cases row pairs a case of a sealed" +
      " source with a case of the sealed target it converts to."
    );
  }

  /**
   * Two sealed interfaces given type arguments that are not the same, one by one, on both sides. A
   * case converts as its class pairs with the other side's, which passes each type variable across
   * unchanged, so only a pair whose arguments agree holds them on the far side.
   */
  public static String sealedArgumentsDiffer(final String componentName, final String srcType, final String tgtType) {
    return (
      "Deep map: component '" +
      componentName +
      "' pairs " +
      srcType +
      " with " +
      tgtType +
      ", sealed interfaces whose type arguments are not the same, one by one. A case converts as its" +
      " class pairs with the other side's, passing each type variable across unchanged, so it converts" +
      " only between arguments that are the same type. Give both sides the same type arguments, or convert" +
      " it with " +
      step(componentName) +
      "."
    );
  }

  /**
   * A value one side holds as {@code receivingType}, a type given arguments its class fixes, handed
   * across unchanged from a side that holds it as {@code sendingType}, whose arguments cannot be
   * shown to be of those classes. Nothing checks a value's type arguments as it is written, a
   * container's elements included, so the pair is refused while it is planned.
   */
  public static String fixedArgumentsDoNotFit(
    final String componentName,
    final String sendingType,
    final String receivingType
  ) {
    return (
      "Deep map: component '" +
      componentName +
      "' is handed across unchanged from a side that holds it as " +
      sendingType +
      " to a side that holds it as " +
      receivingType +
      ", whose class fixes the type arguments the value must fit. Nothing shows the value handed" +
      " across to have arguments of those classes, and a value's type arguments, a container's" +
      " elements included, are not checked as it is written, so the pair is refused. A value that is" +
      " not copied across, a copied container's elements included, is held by both sides, so its" +
      " arguments have to be the receiving side's own or contained by a wildcard there. Give both" +
      " sides the same type arguments, hold the value through a wildcard such as ? extends, or" +
      " convert it with " +
      step(componentName) +
      "."
    );
  }

  /**
   * A container one side holds as {@code receivingType}, copied across from a side that holds it as
   * {@code sendingType}, whose arguments fit a fresh copy except the one a sorted container orders
   * by. The declared type can hold a sorted set or map, or a priority queue, and a copy of one
   * keeps the comparator the source orders by, which takes only the sending side's type.
   */
  public static String orderedCopyArgumentDiffers(
    final String componentName,
    final String sendingType,
    final String receivingType
  ) {
    return (
      "Deep map: component '" +
      componentName +
      "' is copied across from a side that holds it as " +
      sendingType +
      " to a side that holds it as " +
      receivingType +
      ". The declared type can hold a sorted set or map, or a priority queue, and the copy keeps the" +
      " comparator the source orders it by, which takes only the sending side's element type, or a" +
      " map's key type, so that argument has to be the same on both sides. Give both sides the same" +
      " type argument, declare the container as a class that keeps no comparator, such as HashSet or" +
      " HashMap, hold it through a wildcard such as ? extends on the receiving side, or convert it with" +
      " " +
      step(componentName) +
      "."
    );
  }

  /**
   * A value of class {@code foundClass}, which a conversion of the row's own returned for the
   * property {@code propertyName} of {@code ownerClass}, written through the member the property's
   * type chooses, which takes {@code expectedClass}, a class the value is not of. The conversion is
   * typed wider than that member, so only the value's own class says whether it fits.
   */
  public static String resultClassMismatch(
    final String ownerClass,
    final String propertyName,
    final String foundClass,
    final String expectedClass
  ) {
    return (
      "Deep map: property '" +
      propertyName +
      "' of " +
      ownerClass +
      " is written through the member its type chooses, which takes " +
      expectedClass +
      ", but the value its conversion returned is a " +
      foundClass +
      ". Return a value of the property's type from the conversion."
    );
  }

  /**
   * A value of class {@code foundClass}, read from the property {@code propertyName} of {@code
   * ownerClass}, handed to a conversion of the row's own that takes {@code expectedClass}, a class
   * the value is not of. The property is declared with a type variable, which the class does not
   * fix, and the conversion takes a class narrower than the variable's bound, so only the value's
   * own class says whether it fits.
   */
  public static String argumentClassMismatch(
    final String ownerClass,
    final String propertyName,
    final String foundClass,
    final String expectedClass
  ) {
    return (
      "Deep map: property '" +
      propertyName +
      "' of " +
      ownerClass +
      " is handed to a conversion that takes " +
      expectedClass +
      ", but the value it holds is a " +
      foundClass +
      ". Give the class a type argument the conversion takes, or have the conversion take the" +
      " property's declared type."
    );
  }

  /**
   * A value of class {@code foundClass} written into the property {@code propertyName} of {@code
   * ownerClass}, which fixes the type variable the property is declared with to {@code fixedClass},
   * a class the value is not of. The other side passes the variable through, so only the value's
   * own class says whether it fits.
   */
  public static String fixedClassMismatch(
    final String ownerClass,
    final String propertyName,
    final String foundClass,
    final String fixedClass
  ) {
    return (
      "Deep map: property '" +
      propertyName +
      "' of " +
      ownerClass +
      " is fixed to " +
      fixedClass +
      ", but the value handed across for it is a " +
      foundClass +
      ". The other side passes the type variable through, and the value it holds there is not of the" +
      " class this side fixes. Give both sides the same type argument, or convert it with " +
      step(propertyName) +
      "."
    );
  }

  /**
   * Two records or beans given type arguments that are not the same, one by one, on both sides. The
   * two classes convert as they pair with each other, passing each type variable across unchanged,
   * so only a pair whose arguments agree holds them on the far side.
   */
  public static String genericArgumentsDiffer(final String componentName, final String srcType, final String tgtType) {
    return (
      "Deep map: component '" +
      componentName +
      "' pairs " +
      srcType +
      " with " +
      tgtType +
      ", generic classes whose type arguments are not the same, one by one. A generic class converts as" +
      " it pairs with the other side's, passing each type variable across unchanged, so it converts only" +
      " between arguments that are the same type. Give both sides the same type arguments, or convert it" +
      " with " +
      step(componentName) +
      "."
    );
  }

  /**
   * A case of a sealed interface that gives the interface type arguments other than the ones the
   * component's type gives it, or ones that cannot be told apart from them without binding a type
   * variable inside another type.
   */
  public static String caseOutsideArguments(
    final String componentName,
    final String componentType,
    final String caseName,
    final String caseGives
  ) {
    return (
      "Deep map: component '" +
      componentName +
      "' is a " +
      componentType +
      ", and its case " +
      caseName +
      " gives the interface the type arguments " +
      caseGives +
      ", which are not the component's. A case converts as its class pairs with the other side's, not as" +
      " the component's type arguments read it, so it is refused rather than converted for a type it does" +
      " not hold. Remove the case from the permits clause, or convert it with " +
      step(componentName) +
      "."
    );
  }

  /**
   * Two paired cases of generic sealed interfaces that give the interfaces different type
   * arguments, with the target case's type variables read as the source case's in the order each
   * declares them. A value converted through the pair would hold arguments its interface does not
   * give it.
   */
  public static String caseArgumentsDiffer(
    final String source,
    final String target,
    final String sourceCase,
    final String targetCase,
    final String sourceGives,
    final String targetGives
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": case " +
      sourceCase +
      " gives " +
      source +
      " the type arguments " +
      sourceGives +
      ", and the case " +
      targetCase +
      " it pairs with gives " +
      target +
      " " +
      targetGives +
      ", with " +
      targetCase +
      "'s type variables read as " +
      sourceCase +
      "'s in the order each declares them. A value converted through the pair would not hold the type" +
      " arguments its interface gives it. Pair " +
      sourceCase +
      " with a case that gives the same type arguments."
    );
  }

  /**
   * A case of a sealed source that nothing pairs with a case of the sealed target: it has no
   * {@code @Bridge} to one, and no {@code cases} row names it.
   */
  public static String unpairedCase(final String source, final String target, final String sourceCase) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": case " +
      sourceCase +
      " of " +
      source +
      " pairs with no case of " +
      target +
      ". Give " +
      sourceCase +
      " a @Bridge to a case of " +
      target +
      ", or add a cases(" +
      sourceCase +
      ".class, ...) row naming the case it converts to."
    );
  }

  /**
   * A case with a generated bridge to a case of the sealed target only under the long-form name,
   * whose bridge does not declare its pair, which the runtime does not pair cases through.
   */
  public static String undeclaredCaseBridge(
    final String source,
    final String target,
    final String sourceCase,
    final String targetCase,
    final String bridgeName
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": case " +
      sourceCase +
      " of " +
      source +
      " has a bridge to " +
      targetCase +
      " only as " +
      bridgeName +
      ", which does not declare its pair: the processor derives a bridge under that name for a pair" +
      " another bridge reaches, with that bridge's configuration rather than the case's, and a" +
      " bridge an older processor generated does not say whether it declares one. Give " +
      sourceCase +
      " a @Bridge to " +
      targetCase +
      " or re-run the @Bridge processor, or add a cases(" +
      sourceCase +
      ".class, " +
      targetCase +
      ".class) row."
    );
  }

  /**
   * A case paired through its own bridge whose conversion the mapper walks instead, for {@code
   * reason}, and whose walk then failed with {@code refusal}.
   */
  public static String caseBridgePassedOver(
    final String source,
    final String target,
    final String sourceCase,
    final String targetCase,
    final String reason,
    final String refusal
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": case " +
      sourceCase +
      " pairs with " +
      targetCase +
      " through " +
      sourceCase +
      "'s own @Bridge, but the mapper passes that bridge over because " +
      reason +
      ", and matching " +
      sourceCase +
      " to " +
      targetCase +
      " property by property instead fails: " +
      refusal
    );
  }

  /** A case whose bridges reach more than one case of the sealed target. */
  public static String ambiguousCase(
    final String source,
    final String target,
    final String sourceCase,
    final List<String> targetCases
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": case " +
      sourceCase +
      " has a bridge to more than one case of " +
      target +
      " " +
      targetCases +
      ". Add a cases(" +
      sourceCase +
      ".class, ...) row naming the one it converts to."
    );
  }

  /** Two {@code cases} rows pairing the same case of a sealed source. */
  public static String caseRowPairedTwice(final String source, final String target, final String sourceCase) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": case " +
      sourceCase +
      " is paired by more than one cases(...) row. Each case of " +
      source +
      " pairs with one case of " +
      target +
      "."
    );
  }

  /** A case of the sealed target that no case of the sealed source pairs with. */
  public static String targetCaseUnpaired(final String source, final String target, final String targetCase) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": no case of " +
      source +
      " pairs with case " +
      targetCase +
      " of " +
      target +
      ", which the backward direction needs. Pair a case with it through the case's @Bridge or" +
      " a cases(...) row, or map forward only (Telescope.mapperForward)."
    );
  }

  /** A case of the sealed target that more than one case of the sealed source pairs with. */
  public static String targetCasePairedTwice(
    final String source,
    final String target,
    final String targetCase,
    final List<String> sourceCases
  ) {
    return (
      "Deep map " +
      source +
      " → " +
      target +
      ": cases " +
      sourceCases +
      " of " +
      source +
      " all pair with case " +
      targetCase +
      " of " +
      target +
      ", so the backward direction cannot tell which to build. Pair each with a case of its own," +
      " or map forward only (Telescope.mapperForward)."
    );
  }

  /**
   * {@code cases} rows no sealed pair the mapper converts takes, because no pair it dispatches on
   * has a source permitting the row's first class and a target permitting its second. {@code rows}
   * come from {@link #caseRow}.
   */
  public static String caseRowsNeverDispatched(
    final String topSource,
    final String topTarget,
    final List<String> rows
  ) {
    return (
      "cases(...) rows the mapper (" +
      topSource +
      " → " +
      topTarget +
      ") never dispatches on — they would be silently ignored: " +
      String.join(", ", rows) +
      ". Each row names a case of a sealed source and a case of the sealed target the mapper" +
      " converts it to."
    );
  }

  /** A row's service function called on a copy bound to no service. */
  public static String serviceRowUnbound(final String row) {
    return row + " calls a service, and none is bound. Inject the mapper's bean, or bind one with with(...).";
  }

  /**
   * The refusal of a call on {@code mapper}, which needs {@code service} for {@code row} and is
   * bound to none. {@code in} names the mapper the row belongs to where it is not {@code mapper}
   * itself, and {@code type} is the mapper's declared type, which the container's bean has. Both
   * paths refuse with these words.
   */
  public static String serviceUnbound(
    final String mapper,
    final String type,
    final String service,
    final String row,
    final String in
  ) {
    return (
      mapper +
      " needs a bound " +
      service +
      " for " +
      row +
      (in == null ? "" : " in " + in) +
      ", and none is bound. Inject the " +
      type +
      " bean, or bind one with " +
      (mapper.equals(type) ? "" : mapper + ".") +
      "with(" +
      variable(service) +
      ")."
    );
  }

  /**
   * A reference to an entity whose identifier has several properties, which an edit cannot make
   * from one value.
   */
  public static String referenceComposite(final ReferenceShapes.Names names) {
    return (
      names.owner() +
      "." +
      names.property() +
      " is a reference to " +
      names.entity() +
      ", whose identifier has several properties, and an edit makes a reference from one. Fill " +
      names.owner() +
      "." +
      names.property() +
      " with a word of its own, set(...).from(...)."
    );
  }

  /**
   * A reference whose source neither is the entity's identifier nor carries it, which an edit would
   * otherwise convert into a new entity.
   */
  public static String referenceNotCarried(
    final ReferenceShapes.Names names,
    final String sourceType,
    final String identifier,
    final String identifierType
  ) {
    return (
      names.owner() +
      "." +
      names.property() +
      " is a reference to " +
      names.entity() +
      ", and " +
      names.source() +
      "." +
      names.sourceProperty() +
      ", " +
      article(sourceType) +
      sourceType +
      ", is not its " +
      identifier +
      ", " +
      article(identifierType) +
      identifierType +
      ", and carries no " +
      identifier +
      ". Send the identifier, or fill " +
      names.owner() +
      "." +
      names.property() +
      " with a word of its own, set(...).from(...)."
    );
  }

  /** A reference whose source carries the entity's identifier as a value of another type. */
  public static String referenceIdentifierType(
    final ReferenceShapes.Names names,
    final String sourceType,
    final String identifier,
    final String identifierType,
    final String carriedType
  ) {
    return (
      names.owner() +
      "." +
      names.property() +
      " is a reference to " +
      names.entity() +
      ", whose " +
      identifier +
      " is " +
      article(identifierType) +
      identifierType +
      ", and " +
      names.source() +
      "." +
      names.sourceProperty() +
      ", " +
      article(sourceType) +
      sourceType +
      ", carries its " +
      identifier +
      " as " +
      article(carriedType) +
      carriedType +
      ". Send it as " +
      article(identifierType) +
      identifierType +
      ", or fill " +
      names.owner() +
      "." +
      names.property() +
      " with a word of its own, set(...).from(...)."
    );
  }

  /**
   * A reference whose target is the back-reference {@code collection} sets, as {@code
   * POrder.lines}, or a {@code backReference} row names where it is null: an edit never writes it
   * into an element it is handed, so the identifier sent for it would be lost.
   */
  public static String referenceBackReference(final ReferenceShapes.Names names, final String collection) {
    return (
      names.owner() +
      "." +
      names.property() +
      " is the back-reference " +
      (collection == null ? "a backReference row names" : collection + " sets") +
      "; an edit never writes it into " +
      article(names.owner()) +
      names.owner() +
      " it is handed, so " +
      names.source() +
      "." +
      names.sourceProperty() +
      " would be lost. Drop it, or move the " +
      names.owner() +
      " through " +
      (collection == null ? "the collection that holds it" : collection) +
      "."
    );
  }

  /**
   * A reference sent as a primitive identifier, which is always sent and so cannot leave the
   * reference out.
   */
  public static String referencePrimitive(
    final ReferenceShapes.Names names,
    final String sourceType,
    final String identifierType
  ) {
    return (
      names.owner() +
      "." +
      names.property() +
      " is a reference to " +
      names.entity() +
      ", and " +
      names.source() +
      "." +
      names.sourceProperty() +
      " is " +
      article(sourceType) +
      sourceType +
      ", which is always sent, so it names " +
      article(names.entity()) +
      names.entity() +
      " even where none is meant. Send " +
      article(identifierType) +
      identifierType +
      " so an absent " +
      names.sourceProperty() +
      " is null."
    );
  }

  /**
   * A mapper bound to a service that makes references whose persistence unit does not manage {@code
   * entity}, one of the entities the mapper references.
   */
  public static String referenceUnmanaged(final String mapper, final String entity, final String service) {
    return (
      mapper +
      " references " +
      entity +
      ", which the bound " +
      service +
      "'s persistence unit does not manage. Bind the " +
      service +
      " of the unit that manages " +
      entity +
      "."
    );
  }

  /**
   * Why a reference an edit sends by identifier is refused where the identifier names no entity:
   * {@code no Customer has this id}, which the refusal puts after where it was sent.
   */
  public static String referenceMissing(final String entity) {
    return "no " + entity + " has this id";
  }

  /** A reference sent as a value carrying no identifier, which names no entity that exists. */
  public static String referenceSentWithoutIdentifier(
    final ReferenceShapes.Names names,
    final String sourceType,
    final String identifier
  ) {
    return (
      names.owner() +
      "." +
      names.property() +
      " was sent " +
      article(sourceType) +
      sourceType +
      " with no " +
      identifier +
      ", and a reference names " +
      article(names.entity()) +
      names.entity() +
      " that exists. Send its " +
      identifier +
      ", or leave the property out."
    );
  }

  /** {@code with(...)} handed null as its {@code position}th service, counted from one. */
  public static String serviceWithNull(final String mapper, final int position, final List<String> services) {
    return mapper + ".with(...) was handed null in place " + position + whatItCalls(services);
  }

  /** What a refusal of {@code with(...)} says to do, for a mapper calling {@code services}. */
  private static String whatItCalls(final List<String> services) {
    if (services.isEmpty()) return "\n  Nothing in it calls a bean: take out the with(...)";
    final var articled = new ArrayList<String>(services.size());
    for (final var service : services) articled.add(ApplyWording.article(service));
    return "\n  Hand it what it calls: " + listed(articled);
  }

  /** {@code with(...)} handed a value of {@code given}, which no service of the mapper accepts. */
  public static String serviceWithUnneeded(final String mapper, final String given, final List<String> services) {
    return (
      mapper +
      ".with(...) was handed " +
      ApplyWording.article(given) +
      ", which nothing in it calls" +
      whatItCalls(services)
    );
  }

  /** {@code with(...)} handed two values that are each a {@code service}. */
  public static String serviceWithRepeated(
    final String mapper,
    final String service,
    final String first,
    final String second
  ) {
    return mapper + ".with(...) was handed two values for its " + service + ", a " + first + " and a " + second + ".";
  }

  /** {@code with(...)} handed no {@code service}, which {@code row} needs. */
  public static String serviceWithMissing(
    final String mapper,
    final String service,
    final String row,
    final String in
  ) {
    return (
      mapper + ".with(...) was handed no " + service + ", which " + row + (in == null ? "" : " in " + in) + " calls."
    );
  }

  /**
   * A mapper built from rows reaching the pair {@code source -> target}, whose generated bridge
   * calls {@code service} for {@code row}: the mapper reaching it has no service of its own to hand
   * on, so the pair's mapper is named in a {@code via} row, whose services the mapper then binds.
   */
  public static String serviceBridgeReached(
    final String source,
    final String target,
    final String service,
    final String row
  ) {
    return (
      "The pair " +
      source +
      " -> " +
      target +
      " converts through a generated bridge whose rows call a " +
      service +
      ", for " +
      row +
      ". Name the pair's mapper in a via(...) row, so the mapper reaching the pair takes that service and" +
      " hands it on."
    );
  }

  /**
   * The variable name a message gives a service of the simple name {@code service}: {@code
   * catalog}.
   */
  public static String variable(final String service) {
    return service.isEmpty() ? service : Character.toLowerCase(service.charAt(0)) + service.substring(1);
  }

  private static String typeName(final Class<?> type) {
    return type == null ? "an unresolved type" : type.getSimpleName();
  }

  /**
   * A source property an edit checks against the held entity's version, whose type is not the
   * version's: {@code sourceType}, where the version is {@code versionType}, boxed.
   */
  public static String versionType(final VersionChecks.Names names, final String sourceType, final String versionType) {
    return (
      versionHead(names) +
      ", so it is sent as " +
      article(versionType) +
      versionType +
      ", and it is " +
      article(sourceType) +
      sourceType +
      ". Send it as " +
      article(versionType) +
      versionType +
      ", or drop it."
    );
  }

  /**
   * A source property of primitive type {@code sourceType} an edit would check against the held
   * entity's version: always sent, so an edit sending none would be refused as stale.
   */
  public static String versionPrimitive(
    final VersionChecks.Names names,
    final String sourceType,
    final String versionType
  ) {
    return (
      versionHead(names) +
      ", and " +
      article(sourceType) +
      sourceType +
      " is always sent, so an edit that sends no version would be refused as stale. Send it as " +
      article(versionType) +
      versionType +
      ", so an absent " +
      names.sourceProperty() +
      " is null, or drop it."
    );
  }

  /** A row writing {@code owner}'s version {@code property}, which only the provider writes. */
  public static String versionWrittenByRow(final String owner, final String property) {
    return (
      owner +
      "." +
      property +
      " is the version the persistence provider writes; send it as '" +
      property +
      "' to check it against the held one, or drop the row."
    );
  }

  /**
   * A source property an edit would check against a version whose type the target's class leaves a
   * type variable, so the two cannot be compared.
   */
  public static String versionUnresolved(final VersionChecks.Names names) {
    return (
      versionHead(names) +
      ", whose type " +
      names.owner() +
      " leaves a type variable, so the two cannot be compared. Give the type variable a type argument in " +
      names.owner() +
      "'s superclass, or drop it."
    );
  }

  /**
   * A source property sent for a version its target declares on a field with no getter, so an edit
   * cannot read the version the entity holds.
   */
  public static String versionNoGetter(final VersionChecks.Names names) {
    return (
      versionHead(names) +
      ", and " +
      names.owner() +
      " has no getter for it, so an edit cannot read the version an entity holds. Add a getter, or drop it."
    );
  }

  private static String versionHead(final VersionChecks.Names names) {
    return (
      names.source() +
      "." +
      names.sourceProperty() +
      " is checked against " +
      names.owner() +
      "." +
      names.property() +
      ", the version the persistence provider increments"
    );
  }

  /**
   * An edit made against version {@code sent} of {@code entity}, which holds {@code held} in its
   * version {@code property}: the entity changed after the client read it. {@code identifier} is
   * the entity's identifier as text, or null where it is not known.
   */
  public static String staleVersion(
    final String entity,
    final String identifier,
    final String property,
    final Object held,
    final Object sent
  ) {
    return (
      entity +
      (identifier == null ? "" : " " + identifier) +
      " has changed since the edit read it: " +
      entity +
      "." +
      property +
      " is " +
      held +
      ", and the edit sends " +
      sent +
      ". Read it again and resend the edit."
    );
  }

  /**
   * What a REST client is told of a write refused for breaking a unique constraint on {@code
   * property} of {@code entity}, a class name: {@code number: another order has this number}.
   */
  public static String duplicateDetail(final String entity, final String property) {
    return property + ": another " + words(entity) + " has this " + words(property);
  }

  /**
   * {@code name}, a class or property name, as words: {@code OrderLine} reads {@code order line}.
   */
  private static String words(final String name) {
    return name.replaceAll("(?<=[a-z0-9])(?=[A-Z])", " ").toLowerCase(Locale.ROOT);
  }

  /**
   * What a REST client is told of an edit refused as stale: the kind of entity, as words, and both
   * versions, but neither its identifier nor the name of its version property, which belong to the
   * database and not to the API. {@code entity} is the entity's class name, or null where it is not
   * known.
   */
  public static String staleVersionDetail(final String entity, final Object held, final Object sent) {
    return (
      "The " +
      (entity == null ? "entity" : entity.replaceAll("(?<=[a-z0-9])(?=[A-Z])", " ").toLowerCase(Locale.ROOT)) +
      " has changed since you read it: it is at version " +
      held +
      ", and the edit sends version " +
      sent +
      ". Read it again and resend the edit."
    );
  }
}
