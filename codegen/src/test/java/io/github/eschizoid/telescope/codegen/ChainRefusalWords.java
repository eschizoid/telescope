package io.github.eschizoid.telescope.codegen;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The words of the older form a refusal of a chain must not hold: the rows of {@code
 * Telescope.mapper} and {@code mapperForward} by name, {@code Mapping.}, {@code @Bridge}, and the
 * words "row" and "strategy". A chain says the same with {@code map}, {@code set}, {@code from},
 * {@code to}, {@code orElse}, {@code each} and {@code fromService}, and builds each class the one
 * way it can, so a remedy in those older words names something its reader cannot write. Nor does it
 * hold the older form's voice, {@code Deep map}, {@code component 'x'} or {@code field 'x'}, nor a
 * first line that is the mapper and a colon: a chain's refusal is led by the mapper and what it
 * cannot do. Nor does it hold {@code mapStrict}, {@code fromService} or {@code ignoring} as a bare
 * noun: in a sentence each is code, with its brackets, as {@code ignoring(...)}. Nor the engine's
 * own words, which say how telescope works rather than what to write: handed or carried across,
 * handed over, is made, still null, the last round, a mapper of each pair. Nor a line to write
 * sharing its row with what it is, a label of the older layout ({@code Write}, {@code or}), or a
 * table row missing a cell.
 */
final class ChainRefusalWords {

  /**
   * A row factory written as a call, not as a word of a chain: {@code to(} that no {@code .}
   * precedes, since {@code set(T::x).to(null)} and {@code map(A.class).to(B.class)} are chains.
   */
  private static final Pattern OLDER = Pattern.compile(
    "Mapping\\.\\w+|@Bridge|(?<![.\\w])(?:via|to|compute|constant|drop|keep|toOrElse|toOrElseGet|toOneWay|when|" +
      "zip|cases|writeBean|writeBeans|enumTo|backReference|extract)\\(|\\bmapperForward\\b|Telescope\\.mapper\\b|" +
      "\\brows?\\b|\\bstrateg(?:y|ies)\\b|\\bDeep map\\b|\\bcomponent '|\\bfield '|\\bCannot write\\b|" +
      "(?<![.\\w])(?:mapStrict|fromService|ignoring)\\b(?!\\()|" +
      "\\b(?:handed across|carried across|handed over|hands? (?:\\S+ )?across|is made|still null|the last round|" +
      "(?:of|for) each pair)\\b"
  );

  private ChainRefusalWords() {}

  /**
   * The rows of each table {@code text} holds, led by {@code FIELD}, that have fewer cells than its
   * heading: a cell no value fills, which a refusal leaves out with its column instead.
   */
  private static List<String> emptyCells(final String text) {
    final var found = new ArrayList<String>();
    final var lines = text.split("\n");
    for (var i = 0; i < lines.length; i++) {
      final var heading = lines[i].strip();
      if (!heading.startsWith("FIELD  ")) continue;
      final var columns = heading.split(" {2,}").length;
      for (var j = i + 1; j < lines.length && !lines[j].isBlank(); j++) {
        if (lines[j].strip().split(" {2,}").length < columns) found.add("'" + lines[j].strip() + "' misses a cell");
      }
    }
    return found;
  }

  /**
   * A refusal led by a mapper and a colon, as {@code OrderMappers.RECEIPT: } or {@code
   * map(A.class).to(B.class): }, past what names the exception.
   */
  private static final Pattern COLON_LED = Pattern.compile(
    "(?m)^(?:(?:refused: )?(?:[\\w.$]+(?:Exception|Error): )?)(?:[A-Za-z_$][\\w$]*\\.[A-Za-z_$][\\w$]*|map\\([\\w$.]+" +
      "\\.class\\)\\.to\\([\\w$.]+\\.class\\)): "
  );

  /** A label of the older layout, leading a line to write. */
  private static final Pattern OLD_LABEL = Pattern.compile("(?m)^\\s*(?:Write|or|with|and) {2,}\\S");

  /** A line to write and what it is on one row: a second cell after the line. */
  private static final Pattern SHARED_ROW = Pattern.compile("(?m)^\\s*(?:WRITE|OR|WITH|AND) {2,}\\S.*?\\S {2,}\\S.*$");

  /** Each older word {@code text} holds, with a few words around it; empty where it holds none. */
  static List<String> in(final String text) {
    final var found = new ArrayList<String>();
    for (final var pattern : List.of(OLD_LABEL, SHARED_ROW)) {
      final var layout = pattern.matcher(text);
      while (layout.find()) found.add("'" + layout.group().strip() + "' laid out as the older form");
    }
    found.addAll(emptyCells(text));
    final var led = COLON_LED.matcher(text);
    while (led.find()) {
      found.add(
        "'" + led.group() + "' in \"" + text.substring(led.start(), Math.min(text.length(), led.end() + 40)) + "\""
      );
    }
    final var matcher = OLDER.matcher(text);
    while (matcher.find()) {
      final var from = Math.max(0, matcher.start() - 40);
      final var to = Math.min(text.length(), matcher.end() + 20);
      found.add("'" + matcher.group() + "' in \"" + text.substring(from, to).replace('\n', ' ') + "\"");
    }
    return found;
  }
}
