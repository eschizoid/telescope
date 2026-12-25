package io.github.eschizoid.telescope.codegen;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The words of the older form a refusal of a chain must not hold: the rows of {@code
 * Telescope.mapper} and {@code mapperForward} by name, {@code Mapping.}, {@code @Bridge}, and the
 * words "row" and "strategy". A chain says the same with {@code map}, {@code set}, {@code from},
 * {@code to}, {@code orElse}, {@code each} and {@code using}, and builds each class the one way it
 * can, so a remedy in those older words names something its reader cannot write.
 */
final class ChainRefusalWords {

  /**
   * A row factory written as a call, not as a word of a chain: {@code to(} that no {@code .}
   * precedes, since {@code set(T::x).to(null)} and {@code map(A.class).to(B.class)} are chains.
   */
  private static final Pattern OLDER = Pattern.compile(
    "Mapping\\.\\w+|@Bridge|(?<![.\\w])(?:via|to|compute|constant|drop|keep|toOrElse|toOrElseGet|toOneWay|when|" +
      "zip|cases|writeBean|writeBeans|enumTo|backReference|extract)\\(|\\bmapperForward\\b|Telescope\\.mapper\\b|" +
      "\\brows?\\b|\\bstrateg(?:y|ies)\\b"
  );

  private ChainRefusalWords() {}

  /** Each older word {@code text} holds, with a few words around it; empty where it holds none. */
  static List<String> in(final String text) {
    final var found = new ArrayList<String>();
    final var matcher = OLDER.matcher(text);
    while (matcher.find()) {
      final var from = Math.max(0, matcher.start() - 40);
      final var to = Math.min(text.length(), matcher.end() + 20);
      found.add("'" + matcher.group() + "' in \"" + text.substring(from, to).replace('\n', ' ') + "\"");
    }
    return found;
  }
}
