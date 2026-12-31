package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.Explaining.Block;
import io.github.eschizoid.telescope.Explaining.Comes;
import io.github.eschizoid.telescope.Explaining.Field;
import io.github.eschizoid.telescope.Explaining.Kind;
import io.github.eschizoid.telescope.Explaining.Line;
import io.github.eschizoid.telescope.conversion.Problem;
import io.github.eschizoid.telescope.internal.pairing.CheckWording;
import io.github.eschizoid.telescope.internal.pairing.Columns;
import java.util.ArrayList;
import java.util.List;

/**
 * The text of {@code explain()} and of a trace: a first line in words, a blank line, then a table,
 * a line of column names in capitals and a row for each field saying in words where its value comes
 * from, laid out by {@link Columns}; {@code explain()} closes it with what is not used, not seen or
 * not changed, and how the mapper runs.
 */
final class Tables {

  private Tables() {}

  /** What the table of a mapper or an updater says, besides its rows. */
  record About(String first, String heading, boolean generated, boolean changes, String runs) {}

  // ---------------------------------------------------------------- explain

  /** The text of {@code explain()}: {@code about}, then a row for each of {@code lines}. */
  static String explain(final About about, final List<Line> lines) {
    final var rows = new ArrayList<Columns.Row>();
    final var closing = new ArrayList<Columns.Row>();
    rows.add(Columns.Row.of(Columns.Mark.NONE, lines.isEmpty() ? "FIELD" : heading(lines), about.heading()));
    rows(lines, 0, about, rows, closing);
    closing.add(Columns.Row.of(Columns.Mark.NONE, "RUNS AS", about.runs()));
    final var all = new ArrayList<>(rows);
    all.addAll(closing);
    final var laid = Columns.lay(all, 2, false);
    final var out = new ArrayList<String>();
    out.add(about.first());
    out.add("");
    out.addAll(laid.subList(0, rows.size()));
    out.add("");
    out.addAll(laid.subList(rows.size(), laid.size()));
    return String.join("\n", out);
  }

  /** {@code CONSTANT} for the lines of an enum mapper, {@code FIELD} for any other. */
  private static String heading(final List<Line> lines) {
    for (final var line : lines) {
      if (line.comes() != null && line.comes().kind() == Kind.CONSTANT) return "CONSTANT";
    }
    return "FIELD";
  }

  /**
   * Adds the rows of {@code lines}, {@code depth} levels below the mapper, to {@code rows}, and
   * what closes the table to {@code closing}: what maps by name is opened below its row, a named
   * mapper is named and not opened.
   */
  private static void rows(
    final List<Line> lines,
    final int depth,
    final About about,
    final List<Columns.Row> rows,
    final List<Columns.Row> closing
  ) {
    final var in = "  ".repeat(depth);
    for (final var line : lines) {
      final var comes = line.comes();
      if (line.key() == null) {
        if (comes != null) rows.add(Columns.Row.of(Columns.Mark.NONE, in + comes.value(), caseText(comes)));
        for (final var below : line.below()) rows(below.lines(), depth + 1, about, rows, closing);
        continue;
      }
      if (comes == null) continue;
      switch (comes.kind()) {
        case NOT_READ -> {
          if (depth == 0) closing.add(
            Columns.Row.of(
              Columns.Mark.NONE,
              "on purpose".equals(comes.note()) ? "IGNORED" : "NOT USED",
              String.join(", ", comes.reads())
            )
          );
        }
        case NOT_SEEN -> {
          if (depth == 0) closing.add(
            Columns.Row.of(
              Columns.Mark.NONE,
              "NOT SEEN",
              String.join(", ", comes.reads()) + ", which " + either(comes.steps()) + " may use"
            )
          );
        }
        case NEVER_WRITTEN -> {
          if (depth == 0) closing.add(
            Columns.Row.of(Columns.Mark.NONE, "NOT CHANGED", String.join(", ", comes.reads()))
          );
        }
        default -> {
          rows.add(Columns.Row.of(Columns.Mark.NONE, in + line.key(), words(comes, about, line.key())));
          for (final Block below : line.below()) {
            // What maps by name is opened; a named mapper, a report and a pair met again are not.
            if (below.header() == null && below.raw().isEmpty() && !below.lines().isEmpty()) rows(
              below.lines(),
              depth + 1,
              about,
              rows,
              closing
            );
          }
        }
      }
    }
  }

  /** Whether {@code comes}, an {@code each}, changes a collection {@code update} refuses. */
  private static boolean unmatched(final Comes comes) {
    return comes.note() != null && comes.note().startsWith(Explaining.UNMATCHED);
  }

  /** Where the value of {@code field} comes from, in words, as {@code explain()} says it. */
  static String words(final Comes comes, final About about, final String field) {
    final var text = switch (comes.kind()) {
      case BY_NAME -> place(comes) + note(comes) + (about.changes() ? ", if sent" : "");
      case FROM -> fromWords(comes, about) + orElse(comes);
      case BEAN -> comes.bean() +
      ", asked " +
      (comes.once()
        ? "for a new one only"
        : comes.reads().isEmpty() && about.changes()
          ? "at every change"
          : "for each " + comes.source()) +
      orElse(comes) +
      note(comes);
      case FIXED -> "always " + (comes.value() != null ? comes.value() : "a fixed text");
      case LEFT_EMPTY -> "nothing, left empty on purpose";
      case MAPPED -> (comes.reads().isEmpty() ? "the whole " + comes.source() : place(comes)) +
      ", by " +
      comes.mapper() +
      orElse(comes) +
      note(comes);
      case INSIDE -> place(comes) + ", " + comes.note() + " by " + comes.mapper() + orElse(comes);
      case EACH -> place(comes) +
      ", each one by " +
      comes.mapper() +
      (!about.changes()
        ? ""
        : unmatched(comes)
          ? "; " +
            comes.mapper() +
            " has no matching(...), so update refuses this " +
            comes.note().substring(Explaining.UNMATCHED.length()) +
            " and replace writes every " +
            (field.endsWith("s") ? field.substring(0, field.length() - 1) : "element") +
            " anew"
          : "; " + field + " not sent stay on update") +
      (unmatched(comes) ? "" : note(comes));
      case REFERENCE -> place(comes) +
      ", as " +
      article(comes.value()) +
      " by its " +
      comes.mapper() +
      ", made by " +
      comes.bean() +
      " with no query" +
      note(comes);
      case MATCHING -> "finds the element: " +
      place(comes) +
      "; " +
      article(comes.source()) +
      " without one makes a new one";
      case PROTECTED -> "nothing, protected";
      case SET_BY -> "the " +
      comes.setBy().substring(0, comes.setBy().indexOf('.')) +
      " holding it, set by " +
      comes.setBy();
      case CONSTANT -> {
        final var named = new ArrayList<String>(comes.reads().size());
        for (final var each : comes.reads()) named.add(comes.source() + "." + each);
        yield and(named);
      }
      case CASE -> caseText(comes);
      case NOT_READ, NOT_SEEN, NEVER_WRITTEN -> String.join(", ", comes.reads());
    };
    if (!comes.once() || comes.kind() == Kind.BEAN) return text;
    // A value sent for a held element that differs from the one it holds is refused.
    final var refused = comes.kind() == Kind.FROM || comes.kind() == Kind.BY_NAME;
    return text + ", for a new one only" + (refused ? "; another value for a held one is refused" : "");
  }

  /** The words of a {@code from}: the place it reads and the methods after it. */
  private static String fromWords(final Comes comes, final About about) {
    if (comes.steps().contains(Explaining.LAMBDA)) {
      return about.generated() && !comes.reads().isEmpty()
        ? place(comes) + ", then by a lambda"
        : about.generated()
          ? "a lambda"
          : "a lambda, which cannot be seen into at run time";
    }
    if (comes.reads().isEmpty()) {
      final var steps = comes.steps();
      final var first = steps.getFirst().replace("::", ".") + ", handed the whole " + comes.source();
      return steps.size() == 1 ? first : first + ", then " + String.join(", then ", steps.subList(1, steps.size()));
    }
    if (comes.steps().isEmpty()) return place(comes);
    return place(comes) + ", " + comes.note() + " " + String.join(", then ", comes.steps());
  }

  /** {@code , or ... if missing}, for an {@code orElse}; nothing where there is none. */
  private static String orElse(final Comes comes) {
    if (comes.orElse() == null) return "";
    return ", or " + (comes.orElse().equals(Explaining.A_DEFAULT) ? "a default" : comes.orElse()) + " if missing";
  }

  /** The note of a field filled by name, or of a bean, after a comma; nothing where it has none. */
  private static String note(final Comes comes) {
    final var note = comes.note();
    if (note == null || note.isEmpty()) return "";
    return note.startsWith(";") ? note : ", " + note;
  }

  /** The words of a case of a sealed interface: the source case it is made of. */
  private static String caseText(final Comes comes) {
    return comes.reads().isEmpty()
      ? ""
      : article(comes.reads().getFirst()) + (comes.note() == null ? "" : ", " + comes.note());
  }

  /** The source place {@code comes} reads, as {@code Order.customer.name}. */
  private static String place(final Comes comes) {
    final var path = String.join(".", comes.reads());
    if (comes.source() == null) return path;
    return path.isEmpty() ? comes.source() : comes.source() + "." + path;
  }

  // ---------------------------------------------------------------- trace

  /**
   * The text of a trace of {@code label}, a mapper of {@code source} to {@code target}, which saw
   * {@code fields} and refused {@code problems}; coloured where {@code colour}.
   */
  static String trace(
    final String label,
    final Class<?> source,
    final Class<?> target,
    final List<Problem> problems,
    final List<Field> fields,
    final boolean colour
  ) {
    if (fields.isEmpty()) return label + " was handed null, and gives null";
    Field failed = null;
    for (final var field : fields) if (failed == null && field.mark() == Columns.Mark.FAILED) failed = field;
    final var made = target.getSimpleName();
    final String first;
    if (problems.size() == 1) first = label + " could not make " + article(made) + ": " + problems.getFirst();
    else if (problems.size() > 1) first =
      label + " could not make " + article(made) + ": " + CheckWording.wrongCount(problems.size());
    else if (failed != null) first =
      label +
      " could not make " +
      article(made) +
      ": " +
      (failed.path().isEmpty() ? failed.reason() : failed.path() + " (" + failed.reason() + ")");
    else first = label + " made " + article(made);
    final var rows = new ArrayList<Columns.Row>(fields.size() + 1);
    if (target.isEnum() && source.isEnum()) {
      rows.add(Columns.Row.of(Columns.Mark.NONE, "CONSTANT", "COMES FROM"));
      for (final var field : fields) {
        final var given = field.place() == null ? "" : field.place();
        rows.add(
          field.mark() == Columns.Mark.FAILED
            ? new Columns.Row(
                field.mark(),
                List.of("-", given.isEmpty() ? field.reason() : given + ", " + field.reason()),
                1
              )
            : new Columns.Row(field.mark(), List.of(field.path(), given), 0)
        );
      }
      return first + "\n\n" + String.join("\n", Columns.lay(rows, 2, colour));
    }
    rows.add(Columns.Row.of(Columns.Mark.NONE, "FIELD", "VALUE", "COMES FROM"));
    for (final var field : fields) rows.add(row(field));
    return first + "\n\n" + String.join("\n", Columns.lay(rows, 2, colour));
  }

  /** The row of {@code field}: its path, the value it holds, and where it came from. */
  private static Columns.Row row(final Field field) {
    final var comes = field.comes();
    final var place = field.place();
    final String from = switch (field.mark()) {
      case FAILED -> place == null
        ? field.reason()
        : field.input() == null
          ? CheckWording.said(place, field.reason())
          : field.input().equals("null")
            ? place +
              " is " +
              (field.reason().equals(CheckWording.missing()) ? "missing" : "missing, " + field.reason())
            : place + " is " + field.input() + ", " + field.reason();
      case EMPTY -> field.reason() != null
        ? (comes == null ? "" : traced(comes, place) + ", ") + "not made: " + field.reason() + " was refused"
        : comes != null && comes.kind() == Kind.LEFT_EMPTY
          ? "nothing, left empty on purpose"
          : field.missing() != null
            ? field.missing() + " is missing"
            : place != null
              ? place + " is missing"
              : "nothing";
      case FILLED -> field.missing() != null
        ? field.missing() + " is missing, so the default"
        : comes == null
          ? ""
          : traced(comes, place);
      case NONE -> field.reason() == null ? "" : field.reason();
    };
    final var value = field.mark() == Columns.Mark.FILLED ? field.value() : "-";
    return new Columns.Row(
      field.mark(),
      List.of(field.path(), value, from),
      field.mark() == Columns.Mark.FILLED ? 1 : 2
    );
  }

  /** Where a filled field's value came from, its value in the column before. */
  private static String traced(final Comes comes, final String place) {
    return switch (comes.kind()) {
      case FIXED -> "always";
      case BEAN -> comes.bean();
      case FROM -> place == null
        ? comes.steps().contains(Explaining.LAMBDA)
          ? "a lambda"
          : comes.steps().getFirst().replace("::", ".") + ", handed the whole " + comes.source()
        : comes.steps().isEmpty()
          ? place
          : comes.steps().contains(Explaining.LAMBDA)
            ? place + ", then by a lambda"
            : place + ", " + comes.note() + " " + String.join(", then ", comes.steps());
      case MAPPED -> (place == null ? "the whole " + comes.source() : place) + ", by " + comes.mapper();
      case EACH, INSIDE -> (place == null ? "" : place + ", ") + "by " + comes.mapper();
      case CONSTANT -> "";
      default -> place != null ? place : "";
    };
  }

  // ---------------------------------------------------------------- words

  /**
   * {@code name} after {@code a} or {@code an}, as its first letter is said: by the letter's name
   * where the name is one letter, or its second letter is a capital or a digit, as {@code an S} or
   * {@code an XML}; as the start of a word otherwise, as {@code an Order}.
   */
  static String article(final String name) {
    final var first = Character.toUpperCase(name.charAt(0));
    final var spelled =
      name.length() == 1 || Character.isUpperCase(name.charAt(1)) || Character.isDigit(name.charAt(1));
    // A word starting with U and two consonants is said with a vowel, as an Unbound or an Update;
    // with one consonant and a vowel, as a User or a Unit.
    final var vowelU =
      first == 'U' &&
      name.length() > 2 &&
      "aeiou".indexOf(Character.toLowerCase(name.charAt(1))) < 0 &&
      "aeiou".indexOf(Character.toLowerCase(name.charAt(2))) < 0;
    return ((spelled ? "AEFHILMNORSX" : "AEIO").indexOf(first) >= 0 || (!spelled && vowelU) ? "an " : "a ") + name;
  }

  /** {@code names} joined as a sentence joins them: {@code a, b and c}. */
  private static String and(final List<String> names) {
    if (names.size() < 2) return String.join("", names);
    return String.join(", ", names.subList(0, names.size() - 1)) + " and " + names.getLast();
  }

  /** {@code names} joined as a sentence offers them: {@code a, b or c}. */
  private static String either(final List<String> names) {
    final var shown = new ArrayList<String>(names.size());
    for (final var name : names) shown.add(name.replace("::", "."));
    if (shown.size() < 2) return String.join("", shown);
    return String.join(", ", shown.subList(0, shown.size() - 1)) + " or " + shown.getLast();
  }
}
