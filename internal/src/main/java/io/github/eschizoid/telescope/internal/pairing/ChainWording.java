package io.github.eschizoid.telescope.internal.pairing;

import java.util.List;

/**
 * The words a refusal of a mapper declared as a chain, {@code map(Source.class).to(Target.class)},
 * reads in: the first line names the field holding the chain, as {@code OrderMappers.RECEIPT}, and
 * says what is wrong, and the second, indented, says what to write. The runtime path, the processor
 * and the verifier all refuse in these words.
 */
public final class ChainWording {

  private ChainWording() {}

  /**
   * A target property of {@code target} nothing fills from {@code source}. At the chain's own pair
   * ({@code top}) a {@code set} can fill it; below it only the classes can change.
   */
  public static String unfilled(
    final String field,
    final String source,
    final String target,
    final String property,
    final String accessor,
    final boolean top
  ) {
    return (
      field +
      ": nothing fills " +
      target +
      "." +
      property +
      " from " +
      source +
      "\n  Add " +
      property +
      " to " +
      source +
      (top ? ", or set(" + target + "::" + accessor + ").from(...)" : ", or remove " + property + " from " + target)
    );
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
   * A property of {@code source} that maps {@code from} to {@code to} by name, a pair {@code other}
   * maps too, which the chain does not name; {@code word} is the word that names it, or null where
   * no field holds it.
   */
  public static String otherMapper(
    final String field,
    final String source,
    final String target,
    final String property,
    final String from,
    final String to,
    final String other,
    final String word
  ) {
    return (
      field +
      ": " +
      source +
      "." +
      property +
      " maps " +
      from +
      " to " +
      to +
      " by name, and " +
      other +
      " maps that pair too, which this chain does not name" +
      (word == null
        ? "\n  Name a mapper of " + from + " to " + to + " in this chain"
        : "\n  Write " + word + " to convert it through " + other)
    );
  }

  /** A chain for a pair another mapper field of its class declares already. */
  public static String declaredTwice(final String field, final String other, final String source, final String target) {
    return (
      field +
      ": " +
      other +
      " maps " +
      source +
      " to " +
      target +
      " already, and a class declares one mapper per pair" +
      "\n  Keep one of the two, or declare the other in a class of its own"
    );
  }

  /**
   * {@code message}, a refusal of the rows a chain stands for, led by the field holding it and in
   * the chain's words: a sentence naming a row or an annotation a chain does not write is left out,
   * and the chain's own words are offered instead.
   */
  public static String inChainWords(final String field, final String message) {
    final var named = named(field, message);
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

  /** Two words of a chain filling one target property. */
  public static String filledTwice(
    final String field,
    final String target,
    final String property,
    final String accessor
  ) {
    return (
      field +
      ": " +
      target +
      "." +
      property +
      " is filled twice" +
      "\n  Keep one set(" +
      target +
      "::" +
      accessor +
      ") or each(" +
      target +
      "::" +
      accessor +
      ", ...)"
    );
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
    return (
      field +
      ": each converts " +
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

  /** A function a {@code from} or {@code using} is given as a lambda. */
  public static String lambdaGiven(final String field, final String word, final String target, final String example) {
    return (
      field +
      ": " +
      word +
      " for " +
      target +
      " is given a lambda, which the generated mapper cannot call and a native image cannot read" +
      "\n  Write each step as a method reference: " +
      example
    );
  }

  /** {@code message}, a refusal made where the chain was built, led by the field holding it. */
  public static String named(final String field, final String message) {
    return message.startsWith(field + ": ") ? message : field + ": " + message;
  }

  /**
   * The method reference a chain names the property {@code property} of a record ({@code record})
   * or bean by, as written after {@code ::}.
   */
  public static String accessor(final String property, final boolean record, final boolean primitiveBoolean) {
    if (record) return property;
    return (primitiveBoolean ? "is" : "get") + Character.toUpperCase(property.charAt(0)) + property.substring(1);
  }
}
