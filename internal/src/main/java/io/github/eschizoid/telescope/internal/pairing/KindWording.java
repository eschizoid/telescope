package io.github.eschizoid.telescope.internal.pairing;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The words a refusal of {@code from(FIRST, SECOND, ...)}, a sealed source handed to the mapper of
 * each case, reads in, laid out by {@link RefusalLayout}, the same on the runtime path and the
 * processor. Each first line names the mapper field and the property, and where a case is at fault,
 * the case.
 */
public final class KindWording {

  private KindWording() {}

  private static final String UNKNOWN = RefusalLayout.UNKNOWN;

  /** The sealed {@code source} of the chain {@code field}, which no mapper of its cases takes. */
  static String notSealed(
    final String field,
    final String property,
    final String source,
    final boolean isInterface,
    final String setWord
  ) {
    return RefusalLayout.of(
      field + " cannot fill " + property + " by kind: " + source + " is not sealed, so its kinds are not known"
    )
      .write(
        "sealed " + (isInterface ? "interface " : "class ") + source + " permits " + UNKNOWN,
        "the classes " + ChainWording.withArticle(source) + " can be"
      )
      .write(
        setWord + ".from(" + UNKNOWN + ")",
        "a static method of yours taking " + ChainWording.withArticle(source) + ", which switches on it"
      )
      .text();
  }

  /** The mapper {@code name}, which the word filling {@code property} names twice. */
  static String namedTwice(final String field, final String name, final String property, final String once) {
    return RefusalLayout.of(field + " cannot fill " + property + ": from(...) names " + name + " twice")
      .write(once, "each mapper once")
      .text();
  }

  /** The mapper {@code name}, which takes {@code taken}, a class that is no {@code source}. */
  static String noCase(
    final String field,
    final String name,
    final String property,
    final String taken,
    final String source,
    final List<String> cases
  ) {
    return RefusalLayout.of(
      field +
        " cannot fill " +
        property +
        " with " +
        name +
        ": it takes " +
        ChainWording.withArticle(taken) +
        ", which is no " +
        source
    )
      .side(source, String.join(", ", cases))
      .side(name, "takes " + ChainWording.withArticle(taken))
      .write("Mapper<" + UNKNOWN + ", " + UNKNOWN + "> " + name, "a mapper of a case of " + source)
      .text();
  }

  /** The mapper {@code name}, which takes {@code taken}, a class below the case {@code whole}. */
  static String partOfCase(
    final String field,
    final String name,
    final String property,
    final String taken,
    final String whole,
    final String source,
    final List<String> cases
  ) {
    return RefusalLayout.of(
      field +
        " cannot fill " +
        property +
        " with " +
        name +
        ": it takes " +
        ChainWording.withArticle(taken) +
        ", which is only some " +
        whole
    )
      .side(source, String.join(", ", cases))
      .side(name, "takes " + taken + ", a class below " + whole)
      .write(
        "Mapper<" + whole + ", " + UNKNOWN + "> " + name,
        "a mapper of the whole case, which takes every class below it"
      )
      .text();
  }

  /** The mapper {@code name}, which takes the generic case {@code raw} as {@code typed}. */
  static String typedCase(
    final String field,
    final String name,
    final String property,
    final String typed,
    final String raw,
    final String source
  ) {
    return RefusalLayout.of(
      field +
        " cannot fill " +
        property +
        " with " +
        name +
        ": it takes only " +
        ChainWording.withArticle(typed) +
        ", and " +
        ChainWording.withArticle(source) +
        " may be any " +
        raw
    )
      .write("Mapper<" + raw + "<?>, " + UNKNOWN + "> " + name, "a mapper of every " + raw)
      .text();
  }

  /**
   * The mapper {@code name}, which makes a {@code made}, where {@code property} holds a {@code
   * held}.
   */
  static String misfit(
    final String field,
    final String name,
    final String target,
    final String property,
    final String made,
    final String held
  ) {
    return RefusalLayout.of(
      field +
        " cannot fill " +
        property +
        " with " +
        name +
        ": it makes " +
        ChainWording.withArticle(made) +
        ", and " +
        target +
        "." +
        property +
        " is " +
        ChainWording.withArticle(held)
    )
      .write("Mapper<" + UNKNOWN + ", " + UNKNOWN + "> " + name, "a mapper making " + ChainWording.withArticle(held))
      .text();
  }

  /**
   * The cases {@code missing} of {@code source}, whose cases are {@code cases}, which none of the
   * mappers {@code names} takes, for the word {@code written} filling {@code property} of {@code
   * target}, a {@code held}: each needs a mapper of its own in the word.
   */
  static String missing(
    final String field,
    final String target,
    final String property,
    final String written,
    final String source,
    final List<String> cases,
    final List<String> missing,
    final List<String> names,
    final String held
  ) {
    final var each = new ArrayList<String>(missing.size());
    for (final var name : missing) each.add(ChainWording.withArticle(name));
    final var layout = RefusalLayout.of(
      field +
        " cannot fill " +
        property +
        " for " +
        orList(each) +
        ": none of " +
        andList(names) +
        " takes " +
        (missing.size() == 1 ? "one" : "them")
    ).side(source, String.join(", ", cases));
    for (final var name : missing) layout.side(name, "no mapper takes it");
    final var fields = new ArrayList<String>(missing.size());
    for (final var name : missing) fields.add(constant(name));
    final var all = new ArrayList<>(names);
    all.addAll(fields);
    final var head = written.contains(".from(") ? written.substring(0, written.indexOf(".from(")) : written;
    layout.write(head + ".from(" + String.join(", ", all) + ")", "");
    for (var i = 0; i < missing.size(); i++) {
      layout.with(
        "Mapper<" +
          missing.get(i) +
          ", " +
          UNKNOWN +
          "> " +
          fields.get(i) +
          " = map(" +
          missing.get(i) +
          ".class).to(" +
          UNKNOWN +
          ".class);",
        UNKNOWN + " a class that is " + ChainWording.withArticle(held)
      );
    }
    return layout.text();
  }

  /**
   * The case {@code caseName}, which the mappers {@code names} each take, as the class each maps,
   * {@code taken}, says; {@code lines} the word written without each.
   */
  static String twoTake(
    final String field,
    final String property,
    final String caseName,
    final List<String> names,
    final List<String> taken,
    final List<String> lines
  ) {
    final var layout = RefusalLayout.of(
      field +
        " cannot fill " +
        property +
        " for " +
        ChainWording.withArticle(caseName) +
        ": " +
        andList(names) +
        (names.size() == 2 ? " both" : " all") +
        " take one"
    );
    for (var i = 0; i < names.size(); i++) layout.side(names.get(i), "takes " + ChainWording.withArticle(taken.get(i)));
    for (var i = 0; i < names.size(); i++) layout.write(lines.get(i), "without " + names.get(i));
    return layout.text();
  }

  /**
   * The case {@code caseName} of the sealed source, which the word filling {@code property} of the
   * chain {@code field} meets at run time and none of its mappers, {@code mappers}, takes: the
   * source gained it after the mapper was compiled.
   */
  public static String unknownCase(
    final String field,
    final String property,
    final String caseName,
    final List<String> mappers
  ) {
    return RefusalLayout.of(
      field +
        " cannot fill " +
        property +
        " for " +
        ChainWording.withArticle(caseName) +
        ": none of " +
        andList(mappers) +
        " takes one"
    )
      .then(
        "Compile " +
          field.substring(0, Math.max(0, field.lastIndexOf('.'))) +
          " again; the build names the line to write"
      )
      .text();
  }

  /**
   * The case {@code caseName}, of the package {@code casePackage}, which the code generated for the
   * chain {@code field} in the package {@code generated} cannot name, since it is not public there.
   * The runtime path names no class and maps it.
   */
  public static String caseUnreachable(
    final String field,
    final String property,
    final String caseName,
    final String casePackage,
    final String generated
  ) {
    final var self = field.contains(".") ? field.substring(field.lastIndexOf('.') + 1) : field;
    return RefusalLayout.of(
      field +
        " cannot fill " +
        property +
        ": " +
        caseName +
        " is not public, and the code generated for " +
        self +
        " in " +
        (generated.isEmpty() ? "the unnamed package" : generated) +
        " names it"
    )
      .write("public", "on " + caseName)
      .write(self + " in a class of " + casePackage, "where " + caseName + " can be named")
      .text();
  }

  /** {@code name} as a constant is named: {@code OrderPlaced} as {@code ORDER_PLACED}. */
  static String constant(final String name) {
    return name.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toUpperCase(Locale.ROOT);
  }

  private static String andList(final List<String> names) {
    if (names.size() == 1) return names.getFirst();
    return String.join(", ", names.subList(0, names.size() - 1)) + " and " + names.getLast();
  }

  private static String orList(final List<String> names) {
    if (names.size() == 1) return names.getFirst();
    return String.join(", ", names.subList(0, names.size() - 1)) + " or " + names.getLast();
  }
}
