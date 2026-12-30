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
 * handed over, is made, still null, the last round.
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
      "\\b(?:handed across|carried across|handed over|hands? (?:\\S+ )?across|is made|still null|the last round)\\b"
  );

  private ChainRefusalWords() {}

  /**
   * A refusal led by a mapper and a colon, as {@code OrderMappers.RECEIPT: } or {@code
   * map(A.class).to(B.class): }, past what names the exception.
   */
  private static final Pattern COLON_LED = Pattern.compile(
    "(?m)^(?:(?:refused: )?(?:[\\w.$]+(?:Exception|Error): )?)(?:[A-Za-z_$][\\w$]*\\.[A-Za-z_$][\\w$]*|map\\([\\w$.]+" +
      "\\.class\\)\\.to\\([\\w$.]+\\.class\\)): "
  );

  /** Each older word {@code text} holds, with a few words around it; empty where it holds none. */
  static List<String> in(final String text) {
    final var found = new ArrayList<String>();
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
