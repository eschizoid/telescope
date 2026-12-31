package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Every kind of property a change writes, through every word that writes it, run on both paths and
 * held to an answer the test works out itself. A row is a kind of held property; a column is a
 * word; each cell runs {@code update} and {@code replace} on a property held null, held full and
 * held in a container that cannot change, with the value sent and with null sent. The answer of
 * each run comes from {@link #expected}, a plain rule over what was held, what was sent and which
 * word writes it, and the strings a row gives for its values; telescope computes none of it. A cell
 * the shared rules refuse is refused in the words the row pins, by the runtime path as the updater
 * is first used and by the processor as a compile error on the field.
 */
class ApplyMatrixTest {

  /** What a row's property is, which decides what each word does to it. */
  private enum Kind {
    /** A primitive: a null sent cannot be written. */
    PRIMITIVE,
    /** A value handed across: a wrapper, a string, an enum, an {@code Optional}, a record. */
    VALUE,
    /** An object changed property by property. */
    NESTED,
    /** A collection or map of values. */
    VALUES,
    /** A collection of objects an updater with a {@code matching} changes. */
    MATCHED,
  }

  /**
   * A kind of held property, as source: its type, its type boxed, what a change sends for it by
   * name, the values held full and held fixed, what is sent by name and through a word, and the
   * values {@code to} and {@code orElse} give. Then the answers, as the cells print them: the
   * property held null, full and fixed, the value a word writes, the values of {@code to} and
   * {@code orElse}, the property after a write by name for each of the three held states, and after
   * a {@code replace} sending null by name, or the refusal of a write by name.
   */
  private record Row(
    String name,
    Kind kind,
    String held,
    String boxed,
    String byName,
    String full,
    String fixed,
    String sentByName,
    String sentWord,
    String to,
    String orElse,
    List<String> shown,
    String word,
    String toShown,
    String orElseShown,
    List<String> written,
    List<String> cleared,
    String refused
  ) {
    /** How the property looks held null, full and fixed, before a run. */
    String held(final String holding) {
      return shown.get(HOLDINGS.indexOf(holding));
    }
  }

  private static final List<String> HOLDINGS = List.of("null", "full", "fixed");

  /**
   * What an {@code update} by name leaves in a map row, held null, full and fixed: a map sent
   * merges by key, so the entries not sent stay, and a key sent with null changes nothing. Where a
   * row is not here, an update writes what a replace does.
   */
  private static final Map<String, List<String>> MERGED = Map.of(
    "map",
    List.of("LinkedHashMap{k2=z}", "HashMap{k=v, k2=z}", "LinkedHashMap{k=v, k2=z}"),
    "mapNull",
    List.of("LinkedHashMap{k2=z}", "HashMap{k=v, k2=z}", "LinkedHashMap{k=v, k2=z}"),
    "sortedMap",
    List.of("TreeMap{k2=z}", "TreeMap{k=v, k2=z}", "TreeMap{k=v, k2=z}")
  );

  private static Row scalar(
    final String name,
    final Kind kind,
    final String held,
    final String boxed,
    final String byName,
    final String full,
    final String sent,
    final String to,
    final String orElse,
    final String nullShown,
    final String fullShown,
    final String sentShown,
    final String toShown,
    final String orElseShown
  ) {
    return new Row(
      name,
      kind,
      held,
      boxed,
      byName,
      full,
      full,
      sent,
      sent,
      to,
      orElse,
      List.of(nullShown, fullShown, fullShown),
      sentShown,
      toShown,
      orElseShown,
      List.of(sentShown, sentShown, sentShown),
      List.of("null", "null", "null"),
      null
    );
  }

  private static final List<Row> ROWS = List.of(
    scalar("int", Kind.PRIMITIVE, "int", "Integer", "Integer", "1", "9", "7", "5", "0", "1", "9", "7", "5"),
    scalar("long", Kind.PRIMITIVE, "long", "Long", "Long", "1L", "9L", "7L", "5L", "0", "1", "9", "7", "5"),
    scalar(
      "boolean",
      Kind.PRIMITIVE,
      "boolean",
      "Boolean",
      "Boolean",
      "true",
      "false",
      "false",
      "false",
      "false",
      "true",
      "false",
      "false",
      "false"
    ),
    scalar("wrapper", Kind.VALUE, "Integer", "Integer", "Integer", "1", "9", "7", "5", "null", "1", "9", "7", "5"),
    scalar(
      "string",
      Kind.VALUE,
      "String",
      "String",
      "String",
      "\"a\"",
      "\"z\"",
      "\"t\"",
      "\"d\"",
      "null",
      "a",
      "z",
      "t",
      "d"
    ),
    scalar(
      "enum",
      Kind.VALUE,
      "Color",
      "Color",
      "Color",
      "Color.RED",
      "Color.BLUE",
      "Color.GREEN",
      "Color.GREEN",
      "null",
      "RED",
      "BLUE",
      "GREEN",
      "GREEN"
    ),
    new Row(
      "nested",
      Kind.NESTED,
      "N",
      "N",
      "NE",
      "new N(\"a\")",
      "new N(\"a\")",
      "new NE(\"z\")",
      "new N(\"z\")",
      "Consts.N_T",
      "Consts.N_D",
      List.of("null", "N(a)", "N(a)"),
      "N(z)",
      "N(t)",
      "N(d)",
      List.of("N(z)", "N(z)", "N(z)"),
      List.of("null", "null", "null"),
      null
    ),
    scalar(
      "optional",
      Kind.VALUE,
      "Optional<String>",
      "Optional<String>",
      "Optional<String>",
      "Optional.of(\"a\")",
      "Optional.of(\"z\")",
      "Consts.OPT_T",
      "Consts.OPT_D",
      "null",
      "Optional[a]",
      "Optional[z]",
      "Optional[t]",
      "Optional[d]"
    ),
    // A by-name write puts the values into a container of the kind held where it is the JDK's
    // own, the comparator kept; any other gives way to the declared type's: List to
    // ArrayList,
    // Set to LinkedHashSet, SortedSet to TreeSet, Map to LinkedHashMap, Queue to ArrayDeque.
    values(
      "list",
      "List<String>",
      "List<String>",
      "new ArrayList<>(List.of(\"a\"))",
      "List.of(\"a\")",
      "List.of(\"z\")",
      "List.of(\"z\")",
      "Consts.LIST_T",
      "Consts.LIST_D",
      List.of("null", "ArrayList[a]", "List12[a]"),
      "List12[z]",
      "List12[t]",
      "List12[d]",
      List.of("ArrayList[z]", "ArrayList[z]", "ArrayList[z]"),
      List.of("null", "ArrayList[]", "ArrayList[]")
    ),
    values(
      "listNull",
      "List<String>",
      "List<String>",
      "new ArrayList<>(List.of(\"a\"))",
      "List.of(\"a\")",
      "Arrays.asList(\"z\", null)",
      "Arrays.asList(\"z\", null)",
      "Consts.LIST_T",
      "Consts.LIST_D",
      List.of("null", "ArrayList[a]", "List12[a]"),
      "ArrayList[z, null]",
      "List12[t]",
      "List12[d]",
      List.of("ArrayList[z, null]", "ArrayList[z, null]", "ArrayList[z, null]"),
      List.of("null", "ArrayList[]", "ArrayList[]")
    ),
    values(
      "bag",
      "List<String>",
      "List<String>",
      "new Bag<>(List.of(\"a\"))",
      "new Bag<>(List.of(\"a\"))",
      "List.of(\"z\")",
      "List.of(\"z\")",
      "Consts.LIST_T",
      "Consts.LIST_D",
      List.of("null", "Bag[a]", "Bag[a]"),
      "List12[z]",
      "List12[t]",
      "List12[d]",
      List.of("ArrayList[z]", "ArrayList[z]", "ArrayList[z]"),
      List.of("null", "ArrayList[]", "ArrayList[]")
    ),
    values(
      "collection",
      "Collection<String>",
      "Collection<String>",
      "new ArrayList<>(List.of(\"a\"))",
      "List.of(\"a\")",
      "List.of(\"z\")",
      "List.of(\"z\")",
      "Consts.LIST_T",
      "Consts.LIST_D",
      List.of("null", "ArrayList[a]", "List12[a]"),
      "List12[z]",
      "List12[t]",
      "List12[d]",
      List.of("ArrayList[z]", "ArrayList[z]", "ArrayList[z]"),
      List.of("null", "ArrayList[]", "ArrayList[]")
    ),
    values(
      "queue",
      "Queue<String>",
      "Queue<String>",
      "new ArrayDeque<>(List.of(\"a\"))",
      "new PriorityQueue<>(List.of(\"a\"))",
      "new ArrayDeque<>(List.of(\"z\"))",
      "new ArrayDeque<>(List.of(\"z\"))",
      "Consts.QUEUE_T",
      "Consts.QUEUE_D",
      List.of("null", "ArrayDeque[a]", "PriorityQueue[a]"),
      "ArrayDeque[z]",
      "ArrayDeque[t]",
      "ArrayDeque[d]",
      List.of("ArrayDeque[z]", "ArrayDeque[z]", "PriorityQueue[z]"),
      List.of("null", "ArrayDeque[]", "PriorityQueue[]")
    ),
    values(
      "deque",
      "Deque<String>",
      "Deque<String>",
      "new LinkedList<>(List.of(\"a\"))",
      "new LinkedList<>(List.of(\"a\"))",
      "new ArrayDeque<>(List.of(\"z\"))",
      "new ArrayDeque<>(List.of(\"z\"))",
      "Consts.QUEUE_T",
      "Consts.QUEUE_D",
      List.of("null", "LinkedList[a]", "LinkedList[a]"),
      "ArrayDeque[z]",
      "ArrayDeque[t]",
      "ArrayDeque[d]",
      List.of("ArrayDeque[z]", "LinkedList[z]", "LinkedList[z]"),
      List.of("null", "LinkedList[]", "LinkedList[]")
    ),
    values(
      "set",
      "Set<String>",
      "Set<String>",
      "new HashSet<>(List.of(\"a\"))",
      "Set.of(\"a\")",
      "Set.of(\"z\")",
      "Set.of(\"z\")",
      "Consts.SET_T",
      "Consts.SET_D",
      List.of("null", "HashSet[a]", "Set12[a]"),
      "Set12[z]",
      "Set12[t]",
      "Set12[d]",
      List.of("LinkedHashSet[z]", "HashSet[z]", "LinkedHashSet[z]"),
      List.of("null", "HashSet[]", "LinkedHashSet[]")
    ),
    values(
      "sorted",
      "SortedSet<String>",
      "SortedSet<String>",
      "Make.reversed(\"a\", \"b\")",
      "Collections.unmodifiableSortedSet(Make.reversed(\"a\", \"b\"))",
      "new TreeSet<>(List.of(\"x\", \"y\"))",
      "new TreeSet<>(List.of(\"x\", \"y\"))",
      "Consts.SORTED_T",
      "Consts.SORTED_D",
      List.of("null", "TreeSet[b, a]", "UnmodifiableSortedSet[b, a]"),
      "TreeSet[x, y]",
      "TreeSet[u, t]",
      "TreeSet[e, d]",
      List.of("TreeSet[x, y]", "TreeSet[y, x]", "TreeSet[y, x]"),
      List.of("null", "TreeSet[]", "TreeSet[]")
    ),
    values(
      "navigable",
      "NavigableSet<String>",
      "NavigableSet<String>",
      "Make.reversed(\"a\", \"b\")",
      "Collections.unmodifiableNavigableSet(Make.reversed(\"a\", \"b\"))",
      "new TreeSet<>(List.of(\"x\", \"y\"))",
      "new TreeSet<>(List.of(\"x\", \"y\"))",
      "Consts.SORTED_T",
      "Consts.SORTED_D",
      List.of("null", "TreeSet[b, a]", "UnmodifiableNavigableSet[b, a]"),
      "TreeSet[x, y]",
      "TreeSet[u, t]",
      "TreeSet[e, d]",
      List.of("TreeSet[x, y]", "TreeSet[y, x]", "TreeSet[y, x]"),
      List.of("null", "TreeSet[]", "TreeSet[]")
    ),
    new Row(
      "sortedNull",
      Kind.VALUES,
      "SortedSet<String>",
      "SortedSet<String>",
      "Set<String>",
      "Make.reversed(\"a\", \"b\")",
      "Collections.unmodifiableSortedSet(Make.reversed(\"a\", \"b\"))",
      "new HashSet<>(Arrays.asList(\"x\", null))",
      "new TreeSet<>(List.of(\"x\", \"y\"))",
      "Consts.SORTED_T",
      "Consts.SORTED_D",
      List.of("null", "TreeSet[b, a]", "UnmodifiableSortedSet[b, a]"),
      "TreeSet[x, y]",
      "TreeSet[u, t]",
      "TreeSet[e, d]",
      // A sorted set holds no null: the write by name is refused, naming the kind held.
      List.of("!a TreeSet", "!a TreeSet", "!an UnmodifiableSortedSet"),
      List.of("null", "TreeSet[]", "TreeSet[]"),
      null
    ),
    values(
      "map",
      "Map<String, String>",
      "Map<String, String>",
      "new HashMap<>(Map.of(\"k\", \"v\"))",
      "Map.of(\"k\", \"v\")",
      "Map.of(\"k2\", \"z\")",
      "Map.of(\"k2\", \"z\")",
      "Consts.MAP_T",
      "Consts.MAP_D",
      List.of("null", "HashMap{k=v}", "Map1{k=v}"),
      "Map1{k2=z}",
      "Map1{t=t}",
      "Map1{d=d}",
      List.of("LinkedHashMap{k2=z}", "HashMap{k2=z}", "LinkedHashMap{k2=z}"),
      List.of("null", "HashMap{}", "LinkedHashMap{}")
    ),
    values(
      "mapNull",
      "Map<String, String>",
      "Map<String, String>",
      "new HashMap<>(Map.of(\"k\", \"v\"))",
      "Map.of(\"k\", \"v\")",
      "Make.withNull()",
      "Make.withNull()",
      "Consts.MAP_T",
      "Consts.MAP_D",
      List.of("null", "HashMap{k=v}", "Map1{k=v}"),
      "HashMap{k=null, k2=z}",
      "Map1{t=t}",
      "Map1{d=d}",
      List.of("LinkedHashMap{k=null, k2=z}", "HashMap{k=null, k2=z}", "LinkedHashMap{k=null, k2=z}"),
      List.of("null", "HashMap{}", "LinkedHashMap{}")
    ),
    new Row(
      "nestedMap",
      Kind.VALUES,
      "Map<String, N>",
      "Map<String, N>",
      "Map<String, NE>",
      "new HashMap<>(Map.of(\"k\", new N(\"a\")))",
      "Map.of(\"k\", new N(\"a\"))",
      "Make.nestedEdits()",
      "Map.of(\"k2\", new N(\"z\"))",
      "Consts.NMAP_T",
      "Consts.NMAP_D",
      List.of("null", "HashMap{k=N(a)}", "Map1{k=N(a)}"),
      "Map1{k2=N(z)}",
      "Map1{t=N(t)}",
      "Map1{d=N(d)}",
      List.of("LinkedHashMap{k=N(y), k2=N(z)}", "HashMap{k=N(y), k2=N(z)}", "LinkedHashMap{k=N(y), k2=N(z)}"),
      List.of("null", "HashMap{}", "LinkedHashMap{}"),
      null
    ),
    values(
      "sortedMap",
      "SortedMap<String, String>",
      "SortedMap<String, String>",
      "Make.reversedMap(\"k\", \"v\")",
      "Collections.unmodifiableSortedMap(Make.reversedMap(\"k\", \"v\"))",
      "new TreeMap<>(Map.of(\"k2\", \"z\"))",
      "new TreeMap<>(Map.of(\"k2\", \"z\"))",
      "Consts.SORTED_MAP_T",
      "Consts.SORTED_MAP_D",
      List.of("null", "TreeMap{k=v}", "UnmodifiableSortedMap{k=v}"),
      "TreeMap{k2=z}",
      "TreeMap{t=t}",
      "TreeMap{d=d}",
      List.of("TreeMap{k2=z}", "TreeMap{k2=z}", "TreeMap{k2=z}"),
      List.of("null", "TreeMap{}", "TreeMap{}")
    ),
    sentByName(
      scalar("widen", Kind.PRIMITIVE, "long", "Long", "Integer", "1L", "9L", "7L", "5L", "0", "1", "9", "7", "5"),
      "9"
    ),
    refused(
      sentByName(
        scalar("mismatch", Kind.PRIMITIVE, "int", "Integer", "Money", "1", "9", "7", "5", "0", "1", "9", "7", "5"),
        "new Money(\"9\")"
      ),
      "MMismatchByName.U cannot write H.v: S.v is a Money, and H.v is an int\n" +
        "\n" +
        "  FIELD  TYPE  CHANGED BY\n" +
        "  v      int   S.v, a Money\n" +
        "\n" +
        "  WRITE  .set(H::getV).from(S::v, …)\n" +
        "         a static method of yours that takes a Money and gives an Integer\n" +
        "  OR     take v out of S"
    ),
    refused(
      scalar(
        "record",
        Kind.VALUE,
        "Money",
        "Money",
        "Money",
        "new Money(\"a\")",
        "new Money(\"z\")",
        "Consts.MONEY_T",
        "Consts.MONEY_D",
        "null",
        "Money[c=a]",
        "Money[c=z]",
        "Money[c=t]",
        "Money[c=d]"
      ),
      "MRecordByName.U cannot change H.v: Money is a record\n" +
        "\n" +
        "  WRITE  .set(H::getV).from(S::v)\n" +
        "         puts the Money that was sent in its place\n" +
        "  OR     take v out of S"
    ),
    // A matched element is changed in place, a new one added, and a replace removes one not
    // sent;
    // a sent key nothing held has is refused.
    new Row(
      "matchedList",
      Kind.MATCHED,
      "List<L>",
      "List<L>",
      "List<LE>",
      "new ArrayList<>(List.of(new L(1L, \"a\"), new L(2L, \"b\")))",
      "List.of(new L(1L, \"a\"), new L(2L, \"b\"))",
      "List.of(new LE(2L, \"z\"), new LE(null, \"n\"))",
      "List.of(new L(5L, \"w\"))",
      "Consts.MLIST_T",
      "Consts.MLIST_D",
      List.of("null", "ArrayList[1:a, 2:b]", "List12[1:a, 2:b]"),
      "List12[5:w]",
      "List12[7:t]",
      "List12[8:d]",
      List.of("!", "ArrayList[1:a, 2:z, null:n]", "ArrayList[1:a, 2:z, null:n]"),
      List.of("null", "ArrayList[]", "ArrayList[]"),
      null
    ),
    new Row(
      "matchedSet",
      Kind.MATCHED,
      "Set<L>",
      "Set<L>",
      "Set<LE>",
      "new LinkedHashSet<>(List.of(new L(1L, \"a\"), new L(2L, \"b\")))",
      "Set.of(new L(1L, \"a\"), new L(2L, \"b\"))",
      "new LinkedHashSet<>(List.of(new LE(2L, \"z\"), new LE(null, \"n\")))",
      "Set.of(new L(5L, \"w\"))",
      "Consts.MSET_T",
      "Consts.MSET_D",
      List.of("null", "LinkedHashSet[1:a, 2:b]", "Set12[1:a, 2:b]"),
      "Set12[5:w]",
      "Set12[7:t]",
      "Set12[8:d]",
      List.of("!", "LinkedHashSet[1:a, 2:z, null:n]", "LinkedHashSet[1:a, 2:z, null:n]"),
      List.of("null", "LinkedHashSet[]", "LinkedHashSet[]"),
      null
    )
  );

  private static Row values(
    final String name,
    final String held,
    final String byName,
    final String full,
    final String fixed,
    final String sentByName,
    final String sentWord,
    final String to,
    final String orElse,
    final List<String> shown,
    final String word,
    final String toShown,
    final String orElseShown,
    final List<String> written,
    final List<String> cleared
  ) {
    return new Row(
      name,
      Kind.VALUES,
      held,
      held,
      byName,
      full,
      fixed,
      sentByName,
      sentWord,
      to,
      orElse,
      shown,
      word,
      toShown,
      orElseShown,
      written,
      cleared,
      null
    );
  }

  /** {@code row}, sending {@code sent} by name, of the type a by-name write takes. */
  private static Row sentByName(final Row row, final String sent) {
    return new Row(
      row.name(),
      row.kind(),
      row.held(),
      row.boxed(),
      row.byName(),
      row.full(),
      row.fixed(),
      sent,
      row.sentWord(),
      row.to(),
      row.orElse(),
      row.shown(),
      row.word(),
      row.toShown(),
      row.orElseShown(),
      row.written(),
      row.cleared(),
      row.refused()
    );
  }

  private static Row refused(final Row row, final String refusal) {
    return new Row(
      row.name(),
      row.kind(),
      row.held(),
      row.boxed(),
      row.byName(),
      row.full(),
      row.fixed(),
      row.sentByName(),
      row.sentWord(),
      row.to(),
      row.orElse(),
      row.shown(),
      row.word(),
      row.toShown(),
      row.orElseShown(),
      row.written(),
      row.cleared(),
      refusal
    );
  }

  /**
   * What a from of one sent property alone writes, sending the word's value where it differs from
   * the value sent by name, held null, full and fixed, on update and then on replace.
   */
  private static final Map<String, List<String>> FROM_ALONE = Map.of(
    "matchedList",
    List.of("ArrayList[5:w]", "ArrayList[5:w]", "ArrayList[5:w]", "ArrayList[5:w]", "ArrayList[5:w]", "ArrayList[5:w]"),
    "matchedSet",
    List.of(
      "LinkedHashSet[5:w]",
      "LinkedHashSet[5:w]",
      "LinkedHashSet[5:w]",
      "LinkedHashSet[5:w]",
      "LinkedHashSet[5:w]",
      "LinkedHashSet[5:w]"
    ),
    "nestedMap",
    List.of(
      "LinkedHashMap{k2=N(z)}",
      "HashMap{k=N(a), k2=N(z)}",
      "LinkedHashMap{k=N(a), k2=N(z)}",
      "LinkedHashMap{k2=N(z)}",
      "HashMap{k2=N(z)}",
      "LinkedHashMap{k2=N(z)}"
    ),
    "sortedNull",
    List.of("TreeSet[x, y]", "TreeSet[y, x]", "TreeSet[y, x]", "TreeSet[x, y]", "TreeSet[y, x]", "TreeSet[y, x]")
  );

  /** The words a column writes the property with. */
  private static final List<String> COLUMNS = List.of(
    "byName",
    "from",
    "fromStep",
    "fromService",
    "to",
    "orElse",
    "setOnce",
    "updater"
  );

  /**
   * The rows the column of an updater of the objects held runs on: a nested object, written by
   * {@code from(step, UPDATER)}, and a map of objects, written by {@code each(map, UPDATER)}.
   */
  private static final List<String> UPDATER_ROWS = List.of("nested", "nestedMap");

  /** Whether the matrix has a cell of {@code row} and {@code column}. */
  private static boolean takes(final Row row, final String column) {
    return !column.equals("updater") || UPDATER_ROWS.contains(row.name());
  }

  /**
   * What run {@code update} or replace of the cell of {@code row} and {@code column} prints, the
   * property held as {@code holding} and the value sent where {@code sending}: the rule of each
   * word, from the guide, over the row's values.
   */
  static String expected(
    final Row row,
    final String column,
    final boolean update,
    final String holding,
    final boolean sending
  ) {
    final var held = row.held(holding);
    final var at = HOLDINGS.indexOf(holding);
    final var cell = "M" + cell(row, column) + ".U";
    // A from of one sent property alone changes a collection or a map as that property would by
    // name; where it sends the value a change by name sends, the answer is the answer by name, and
    // elsewhere what the rules of values give for the value the word sends, held null, full and
    // fixed, on update and then on replace.
    // With an orElse, what is sent merges as without it; the default counts where nothing is.
    if (column.equals("orElse") && (row.kind() == Kind.VALUES || row.kind() == Kind.MATCHED) && sending) {
      return expected(row, "from", update, holding, true);
    }
    if (column.equals("from") && (row.kind() == Kind.VALUES || row.kind() == Kind.MATCHED)) {
      if (row.sentWord().equals(row.sentByName())) return expected(row, "byName", update, holding, sending);
      if (!sending) return ok(update ? held : row.cleared().get(at));
      return ok(FROM_ALONE.get(row.name()).get((update ? 0 : 3) + at));
    }
    return switch (column) {
      case "byName" -> {
        if (!sending) {
          if (update) yield ok(held);
          if (row.kind() == Kind.PRIMITIVE) yield nullSent(cell, "v", held);
          yield ok(row.cleared().get(at));
        }
        final var written =
          update && MERGED.containsKey(row.name()) ? MERGED.get(row.name()).get(at) : row.written().get(at);
        // An element of a list is named by its index, one of a set by the set alone.
        if (written.equals("!")) yield "RefusedValueException: " +
        cell +
        " could not change the H: v" +
        (row.byName().contains("Set<") ? "" : "[0]") +
        ".id is unknown | " +
        held;
        if (written.startsWith("!")) yield "RefusedValueException: " +
        cell +
        " could not change the H: v is not what v can hold | " +
        held;
        // A replace removes the held element no sent one matches.
        yield ok(row.kind() == Kind.MATCHED && !update ? written.replace("1:a, ", "") : written);
      }
      case "from", "fromStep" -> {
        if (sending) yield ok(row.word());
        if (update) yield ok(held);
        yield row.kind() == Kind.PRIMITIVE ? nullSent(cell, "w", held) : ok("null");
      }
      // A fromService and a to write on every change, update and replace alike, but an update never
      // writes a null, whoever gives it.
      case "fromService" -> {
        if (sending) yield ok(row.word());
        if (update) yield ok(held);
        yield row.kind() == Kind.PRIMITIVE
          ? "IllegalStateException: " +
            cell +
            " cannot write H.v: B::v gave null for " +
            article(row.held()) +
            "; nothing was written | " +
            held
          : ok("null");
      }
      case "to" -> ok(row.toShown());
      // A setOnce writes only an object a change makes, never the held one.
      case "setOnce" -> ok(held);
      // An updater of the objects held, giving each every property, changes them as by name.
      case "updater" -> expected(row, "byName", update, holding, sending).replace(
        "M" + cell(row, "byName") + ".U could not",
        cell + " could not"
      );
      case "orElse" -> sending ? ok(row.word()) : update ? ok(held) : ok(row.orElseShown());
      default -> throw new IllegalArgumentException(column);
    };
  }

  private static String ok(final String shown) {
    return "ok " + shown;
  }

  private static String nullSent(final String cell, final String field, final String held) {
    return "RefusedValueException: " + cell + " could not change the H: " + field + " is missing | " + held;
  }

  private static String article(final String type) {
    return ("aeiou".indexOf(type.charAt(0)) >= 0 ? "an " : "a ") + type;
  }

  /** Every run of the cell of {@code row} and {@code column}, as its {@code cells} prints them. */
  static String expectedCell(final Row row, final String column) {
    if (column.equals("byName") && row.refused() != null) return "REFUSED " + row.refused();
    final var out = new StringBuilder();
    for (final var update : new boolean[] { true, false }) {
      for (final var holding : HOLDINGS) {
        for (final var sending : new boolean[] { true, false }) {
          out
            .append(update ? "update " : "replace ")
            .append(holding)
            .append(sending ? " sent: " : " null: ")
            .append(expected(row, column, update, holding, sending))
            .append('\n');
        }
      }
    }
    return out.toString();
  }

  private static final String IMPORTS = """
    package matrix;

    import static io.github.eschizoid.telescope.Telescope.apply;

    import io.github.eschizoid.telescope.conversion.Updater;
    import java.util.*;

    """;

  /** The classes every cell shares: the enum, the nested class, the matched element, the values. */
  private static List<JavaFileObject> shared() {
    return List.of(
      ProcessorHarness.source("matrix.Color", "package matrix;\n\npublic enum Color { RED, GREEN, BLUE }\n"),
      ProcessorHarness.source(
        "matrix.N",
        """
        package matrix;

        public class N {
          private String a;
          public N() {}
          public N(String a) { this.a = a; }
          public String getA() { return a; }
          public void setA(String a) { this.a = a; }
          @Override public String toString() { return "N(" + a + ")"; }
        }
        """
      ),
      ProcessorHarness.source("matrix.NE", "package matrix;\n\npublic record NE(String a) {}\n"),
      ProcessorHarness.source("matrix.Money", "package matrix;\n\npublic record Money(String c) {}\n"),
      ProcessorHarness.source(
        "matrix.L",
        """
        package matrix;

        public class L {
          private Long id;
          private String s;
          public L() {}
          public L(Long id, String s) { this.id = id; this.s = s; }
          public Long getId() { return id; }
          public void setId(Long id) { this.id = id; }
          public String getS() { return s; }
          public void setS(String s) { this.s = s; }
          @Override public String toString() { return id + ":" + s; }
        }
        """
      ),
      ProcessorHarness.source("matrix.LE", "package matrix;\n\npublic record LE(Long id, String s) {}\n"),
      ProcessorHarness.source(
        "matrix.Bag",
        """
        package matrix;

        import java.util.*;

        /** A list of the application's own, which takes every write; telescope does not know it does. */
        public class Bag<E> extends AbstractList<E> {
          private final List<E> items;
          public Bag(Collection<E> items) { this.items = new ArrayList<>(items); }
          @Override public E get(int index) { return items.get(index); }
          @Override public int size() { return items.size(); }
          @Override public void add(int index, E element) { items.add(index, element); }
          @Override public E set(int index, E element) { return items.set(index, element); }
          @Override public E remove(int index) { return items.remove(index); }
        }
        """
      ),
      ProcessorHarness.source(
        "matrix.Elems",
        IMPORTS +
          "public interface Elems {\n  Updater<LE, L> ELEM = apply(LE.class).to(L.class).matching(L::getId);\n" +
          "  Updater<NE, N> NESTED = apply(NE.class).to(N.class);\n}\n"
      ),
      ProcessorHarness.source(
        "matrix.Make",
        """
        package matrix;

        import java.util.*;

        public final class Make {
          private Make() {}
          public static TreeSet<String> reversed(String... values) {
            final var set = new TreeSet<String>(Comparator.reverseOrder());
            set.addAll(List.of(values));
            return set;
          }
          /** A map sending k2 and, with null, k. */
          public static Map<String, String> withNull() {
            final var map = new HashMap<String, String>();
            map.put("k2", "z");
            map.put("k", null);
            return map;
          }
          public static Map<String, NE> nestedEdits() {
            final var map = new LinkedHashMap<String, NE>();
            map.put("k", new NE("y"));
            map.put("k2", new NE("z"));
            return map;
          }
          public static TreeMap<String, String> reversedMap(String key, String value) {
            final var map = new TreeMap<String, String>(Comparator.reverseOrder());
            map.put(key, value);
            return map;
          }
          /** A value as a cell prints it: the container's class, and a set's elements in order. */
          public static String show(Object value) {
            if (value == null) return "null";
            if (value instanceof SortedSet<?> sorted) return sorted.getClass().getSimpleName() + sorted;
            if (value instanceof Set<?> set) {
              final var shown = new ArrayList<String>();
              for (final var each : set) shown.add(String.valueOf(each));
              Collections.sort(shown);
              return set.getClass().getSimpleName() + shown;
            }
            if (value instanceof Collection<?> || value instanceof Map<?, ?>) {
              final var text = value instanceof Map<?, ?> map ? new TreeMap<>(map).toString() : value.toString();
              return value.getClass().getSimpleName() + text;
            }
            return String.valueOf(value);
          }
        }
        """
      ),
      ProcessorHarness.source(
        "matrix.Consts",
        """
        package matrix;

        import java.util.*;

        public final class Consts {
          private Consts() {}
          public static final N N_T = new N("t");
          public static final N N_D = new N("d");
          public static final Money MONEY_T = new Money("t");
          public static final Money MONEY_D = new Money("d");
          public static final Optional<String> OPT_T = Optional.of("t");
          public static final Optional<String> OPT_D = Optional.of("d");
          public static final List<String> LIST_T = List.of("t");
          public static final List<String> LIST_D = List.of("d");
          public static final ArrayDeque<String> QUEUE_T = new ArrayDeque<>(List.of("t"));
          public static final ArrayDeque<String> QUEUE_D = new ArrayDeque<>(List.of("d"));
          public static final Set<String> SET_T = Set.of("t");
          public static final Set<String> SET_D = Set.of("d");
          public static final TreeSet<String> SORTED_T = Make.reversed("t", "u");
          public static final TreeSet<String> SORTED_D = Make.reversed("d", "e");
          public static final Map<String, String> MAP_T = Map.of("t", "t");
          public static final Map<String, String> MAP_D = Map.of("d", "d");
          public static final Map<String, N> NMAP_T = Map.of("t", new N("t"));
          public static final Map<String, N> NMAP_D = Map.of("d", new N("d"));
          public static final TreeMap<String, String> SORTED_MAP_T = new TreeMap<>(Map.of("t", "t"));
          public static final TreeMap<String, String> SORTED_MAP_D = new TreeMap<>(Map.of("d", "d"));
          public static final List<L> MLIST_T = List.of(new L(7L, "t"));
          public static final List<L> MLIST_D = List.of(new L(8L, "d"));
          public static final Set<L> MSET_T = Set.of(new L(7L, "t"));
          public static final Set<L> MSET_D = Set.of(new L(8L, "d"));
        }
        """
      )
    );
  }

  /** The name of the cell of {@code row} and {@code column}. */
  private static String cell(final Row row, final String column) {
    return capitalized(row.name()) + capitalized(column);
  }

  /** The held class, the sent record, the bean, the step and the runner of one cell. */
  private static JavaFileObject declaration(final Row row, final String column) {
    final var name = "D" + cell(row, column);
    final var byName = column.equals("byName") || column.equals("updater");
    final var sentType = byName ? row.byName() : row.boxed();
    final var sentValue = byName ? row.sentByName() : row.sentWord();
    final var property = byName ? "v" : "w";
    final var bean = column.equals("fromService") || column.equals("setOnce");
    final var sends = !column.equals("to") && !bean;
    final var sentFields = "Long id" + (sends ? ", " + sentType + " " + property : "");
    final var made = sends
      ? "new S(1L, sending ? " + sentValue + " : null)"
      : bean
        ? "new S(sending ? 1L : null)"
        : "new S(1L)";
    final var updater = bean ? "M" + cell(row, column) + ".U.with(new B())" : "M" + cell(row, column) + ".U";
    final var text =
      IMPORTS +
      "public final class " +
      name +
      " {\n" +
      "  private " +
      name +
      "() {}\n\n" +
      "  public static class H {\n" +
      "    private Long id;\n" +
      "    private " +
      row.held() +
      " v;\n" +
      "    public Long getId() { return id; }\n" +
      "    public void setId(Long id) { this.id = id; }\n" +
      "    public " +
      row.held() +
      " getV() { return v; }\n" +
      "    public void setV(" +
      row.held() +
      " v) { this.v = v; }\n" +
      "  }\n\n" +
      "  public record S(" +
      sentFields +
      ") {}\n\n" +
      "  public static class B {\n" +
      "    public " +
      row.boxed() +
      " v(S s) { return s.id() != null ? " +
      row.sentWord() +
      " : null; }\n" +
      "  }\n\n" +
      "  public static " +
      row.boxed() +
      " same(" +
      row.boxed() +
      " value) { return value; }\n\n" +
      "  public static String cells() {\n" +
      "    final Updater<S, H> u;\n" +
      "    try {\n" +
      "      u = " +
      updater +
      ";\n" +
      "      u.explain();\n" +
      "    } catch (RuntimeException refused) {\n" +
      "      return \"REFUSED \" + refused.getMessage();\n" +
      "    }\n" +
      "    final var out = new StringBuilder();\n" +
      "    for (final var update : new boolean[] { true, false }) {\n" +
      "      for (final var holding : List.of(\"null\", \"full\", \"fixed\")) {\n" +
      "        for (final var sending : new boolean[] { true, false }) {\n" +
      "          final var h = new H();\n" +
      "          h.setId(1L);\n" +
      "          if (holding.equals(\"full\")) h.setV(" +
      row.full() +
      ");\n" +
      "          if (holding.equals(\"fixed\")) h.setV(" +
      row.fixed() +
      ");\n" +
      "          final var s = " +
      made +
      ";\n" +
      "          out.append(update ? \"update \" : \"replace \").append(holding).append(sending ? \" sent: \" : \" null: \");\n" +
      "          try {\n" +
      "            if (update) u.update(h, s);\n" +
      "            else u.replace(h, s);\n" +
      "            out.append(\"ok \");\n" +
      "          } catch (RuntimeException e) {\n" +
      "            out.append(e.getClass().getSimpleName()).append(\": \").append(e.getMessage()).append(\" | \");\n" +
      "          }\n" +
      "          out.append(Make.show(h.getV())).append('\\n');\n" +
      "        }\n" +
      "      }\n" +
      "    }\n" +
      "    return out.toString();\n" +
      "  }\n" +
      "}\n";
    return ProcessorHarness.source("matrix." + name, text);
  }

  /** The interface holding the cell's updater. */
  private static JavaFileObject mapper(final Row row, final String column) {
    final var name = "D" + cell(row, column);
    final var words = switch (column) {
      case "byName" -> row.kind() == Kind.MATCHED ? "\n      .each(" + name + ".H::getV, Elems.ELEM)" : "";
      case "from" -> "\n      .set(" + name + ".H::getV).from(" + name + ".S::w)";
      case "fromStep" -> "\n      .set(" + name + ".H::getV).from(" + name + ".S::w, " + name + "::same)";
      case "fromService" -> "\n      .set(" + name + ".H::getV).fromService(" + name + ".B::v)";
      case "setOnce" -> "\n      .setOnce(" + name + ".H::getV).fromService(" + name + ".B::v)";
      case "to" -> "\n      .set(" + name + ".H::getV).to(" + row.to() + ")";
      case "orElse" -> "\n      .set(" + name + ".H::getV).from(" + name + ".S::w).orElse(" + row.orElse() + ")";
      case "updater" -> row.kind() == Kind.NESTED
        ? "\n      .set(" + name + ".H::getV).from(" + name + ".S::v, Elems.NESTED)"
        : "\n      .each(" + name + ".H::getV, Elems.NESTED)";
      default -> throw new IllegalArgumentException(column);
    };
    final var text =
      IMPORTS +
      "public interface M" +
      cell(row, column) +
      " {\n" +
      "  Updater<" +
      name +
      ".S, " +
      name +
      ".H> U = apply(" +
      name +
      ".S.class)\n      .to(" +
      name +
      ".H.class)\n      .matching(" +
      name +
      ".H::getId)" +
      words +
      ";\n}\n";
    return ProcessorHarness.source("matrix.M" + cell(row, column), text);
  }

  private static JavaFileObject[] sources(final List<String> cells) {
    final var sources = new ArrayList<>(shared());
    for (final var row : ROWS) {
      for (final var column : COLUMNS) {
        if (!takes(row, column) || !cells.contains(cell(row, column))) continue;
        sources.add(declaration(row, column));
        sources.add(mapper(row, column));
      }
    }
    return sources.toArray(JavaFileObject[]::new);
  }

  private static String capitalized(final String text) {
    return Character.toUpperCase(text.charAt(0)) + text.substring(1);
  }

  @Test
  @DisplayName(
    "every kind of property, through every word, on update and replace, held null, full and fixed, gives the answer its rule gives, on both paths"
  )
  void matrix() {
    final var all = new ArrayList<String>();
    final var rows = new LinkedHashMap<String, Row>();
    final var columns = new LinkedHashMap<String, String>();
    for (final var row : ROWS) {
      for (final var column : COLUMNS) {
        if (!takes(row, column)) continue;
        all.add(cell(row, column));
        rows.put(cell(row, column), row);
        columns.put(cell(row, column), column);
      }
    }

    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), sources(all));
    assertTrue(plain.success(), () -> "the cells compile without the processor: " + plain.errorMessages());
    final var runtimeLoader = ApplyColumns.loader(plain);
    final var wrong = new ArrayList<String>();
    final var refusedAtRun = new TreeMap<String, String>();
    for (final var name : all) {
      final var expected = expectedCell(rows.get(name), columns.get(name));
      final var runtime = ApplyColumns.run(runtimeLoader, "matrix.D" + name, "cells");
      if (runtime.startsWith("REFUSED ")) refusedAtRun.put(name, runtime.substring("REFUSED ".length()));
      if (!runtime.equals(expected)) wrong.add(
        name + " on the runtime path\n  expected:\n" + expected + "  got:\n" + runtime
      );
    }

    // The processor refuses, as compile errors on the fields, the cells the runtime path refuses.
    final var processed = ProcessorHarness.compileFully(List.of(new MapperProcessor()), List.of(), sources(all));
    final var refusedAtCompile = new TreeMap<String, String>();
    for (final var diagnostic : processed.diagnostics()) {
      if (diagnostic.getKind() != Diagnostic.Kind.ERROR) continue;
      final var message = diagnostic.getMessage(null).replace("\n  ", "\n");
      final var label = message.substring(0, message.indexOf(' '));
      assertTrue(label.startsWith("M") && label.endsWith(".U"), () -> "an error on a cell's field: " + message);
      refusedAtCompile.put(label.substring(1, label.length() - 2), message);
    }
    assertEquals(refusedAtRun, refusedAtCompile, "the cells refused, and the words refusing them");

    final var accepted = new ArrayList<String>(all);
    accepted.removeAll(refusedAtRun.keySet());
    final var generatedColumn = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      sources(accepted)
    );
    assertTrue(
      generatedColumn.success(),
      () -> "the accepted cells compile with the processor: " + generatedColumn.errorMessages()
    );
    final var generatedLoader = ApplyColumns.loader(generatedColumn);
    for (final var name : accepted) {
      assertTrue(
        generatedColumn.generated().containsKey("matrix.M" + name + "_U"),
        () -> "code is generated for " + name
      );
      final var expected = expectedCell(rows.get(name), columns.get(name));
      final var generated = ApplyColumns.run(generatedLoader, "matrix.D" + name, "cells");
      if (!generated.equals(expected)) wrong.add(
        name + " in the generated code\n  expected:\n" + expected + "  got:\n" + generated
      );
    }
    assertTrue(wrong.isEmpty(), () -> String.join("\n", wrong));

    // The size of the matrix: 27 rows by 7 words, and the two rows of objects by an updater of
    // them, each accepted cell run 12 times on each path.
    assertEquals(191, all.size());
    assertEquals(List.of("MismatchByName", "RecordByName"), List.copyOf(refusedAtRun.keySet()));
    assertEquals(189, accepted.size());
  }

  private static final String STRUCTURES = """
    package structures;

    import static io.github.eschizoid.telescope.Telescope.apply;

    import io.github.eschizoid.telescope.conversion.Updater;
    import java.util.*;
    import structures.Structures.*;

    public class Structures {
      public static final List<String> LOG = new ArrayList<>();

      /** Two properties of one nested pair, and a type that contains itself. */
      public static class Ad {
        private String street;
        private int floor = 1;
        public String getStreet() { return street; }
        public void setStreet(String v) { street = v; }
        public int getFloor() { return floor; }
        public void setFloor(int v) { floor = v; }
      }
      public static class Node {
        private int n = 1;
        private Node next;
        public Node() {}
        Node(Node next) { this.next = next; }
        public int getN() { return n; }
        public void setN(int v) { n = v; }
        public Node getNext() { return next; }
        public void setNext(Node v) { next = v; }
        public String toString() { return n + (next == null ? "" : ">" + next); }
      }
      public static class Home {
        private Ad billing = new Ad();
        private Ad shipping = new Ad();
        private Node node = new Node(new Node(new Node()));
        public Ad getBilling() { return billing; }
        public void setBilling(Ad v) { billing = v; }
        public Ad getShipping() { return shipping; }
        public void setShipping(Ad v) { shipping = v; }
        public Node getNode() { return node; }
        public void setNode(Node v) { node = v; }
        public String toString() { return billing.floor + "/" + shipping.floor + " " + node; }
      }
      public record AdEdit(String street, Integer floor) {}
      public record NodeEdit(Integer n, NodeEdit next) {}
      public record HomeEdit(AdEdit billing, AdEdit shipping, NodeEdit node) {}

      /** A nested object whose getter gives a copy. */
      public static class City {
        private String name;
        public City() {}
        City(String name) { this.name = name; }
        public String getName() { return name; }
        public void setName(String v) { name = v; }
      }
      public static class Copied {
        private City city = new City("Rome");
        public City getCity() { return new City(city.name); }
        public void setCity(City v) { city = new City(v.name); }
        public String toString() { return city.name; }
      }
      public record CityEdit(String name) {}
      public record CopiedEdit(CityEdit city) {}

      /** The order a change writes properties in and asks beans in. */
      public static class Bean {
        public String z(LineEdit s) { LOG.add("ask z"); return "z"; }
        public String a(LineEdit s) { LOG.add("ask a"); return "a"; }
        public String m(LineEdit s) { LOG.add("ask m"); return "m"; }
      }
      public static class Line {
        private Long id;
        public Long getId() { return id; }
        public void setId(Long v) { id = v; }
        public String getZulu() { return ""; }
        public void setZulu(String s) { LOG.add("set zulu"); }
        public String getAlpha() { return ""; }
        public void setAlpha(String s) { LOG.add("set alpha"); }
        public String getMike() { return ""; }
        public void setMike(String s) { LOG.add("set mike"); }
        public Integer getOne() { return 0; }
        public void setOne(Integer i) { LOG.add("set one"); }
        public Integer getTwo() { return 0; }
        public void setTwo(Integer i) { LOG.add("set two"); }
      }
      public record LineEdit(Long id, Integer two, Integer one) {}
      public static class Sheet {
        private List<Line> lines = new ArrayList<>();
        public List<Line> getLines() { return lines; }
        public void setLines(List<Line> v) { lines = v; }
      }
      public record SheetEdit(List<LineEdit> lines) {}

      /** A list of another library, which takes no write, and a JDK list's subclass refusing some. */
      public static final class Fixed<E> extends AbstractList<E> {
        private final Object[] items;
        @SafeVarargs Fixed(E... items) { this.items = items; }
        @SuppressWarnings("unchecked") public E get(int i) { return (E) items[i]; }
        public int size() { return items.length; }
      }
      public static class Strict<E> extends ArrayList<E> {
        Strict(Collection<E> c) { super(c); }
        public boolean add(E e) { if (size() >= 2) throw new IllegalStateException("full"); return super.add(e); }
        public boolean addAll(Collection<? extends E> c) { for (final var e : c) add(e); return true; }
      }
      public static class Tagged {
        private List<String> tags;
        public List<String> getTags() { return tags; }
        public void setTags(List<String> v) { tags = v; }
        public String toString() { return tags.getClass().getSimpleName() + tags; }
      }
      public record TaggedEdit(List<String> tags) {}

      /** Sets telling their elements apart by the elements themselves, and a getter copying the elements. */
      public static class Spot implements Comparable<Spot> {
        private Long id;
        private Integer pos;
        public Spot() {}
        Spot(Long id, Integer pos) { this.id = id; this.pos = pos; }
        public Long getId() { return id; }
        public void setId(Long v) { id = v; }
        public Integer getPos() { return pos; }
        public void setPos(Integer v) { pos = v; }
        public int compareTo(Spot other) { return pos.compareTo(other.pos); }
        public String toString() { return id + "@" + pos; }
      }
      public record SpotEdit(Long id, Integer pos) {}
      public static class Ranked {
        private SortedSet<Spot> spots = new TreeSet<>(List.of(new Spot(1L, 1), new Spot(2L, 5)));
        public SortedSet<Spot> getSpots() { return spots; }
        public void setSpots(SortedSet<Spot> v) { spots = v; }
        public String toString() { return "" + spots; }
      }
      public static class Viewed {
        private SortedSet<Spot> spots = new TreeSet<>(List.of(new Spot(1L, 1), new Spot(2L, 5)));
        public SortedSet<Spot> getSpots() { return Collections.unmodifiableSortedSet(spots); }
        public void setSpots(SortedSet<Spot> v) { spots = new TreeSet<>(v); }
        public String toString() { return "" + spots; }
      }
      public record SpotsEdit(List<SpotEdit> spots) {}
      public static class Coded {
        private Long id;
        private String sku;
        public Coded() {}
        Coded(Long id, String sku) { this.id = id; this.sku = sku; }
        public Long getId() { return id; }
        public void setId(Long v) { id = v; }
        public String getSku() { return sku; }
        public void setSku(String v) { sku = v; }
        public boolean equals(Object o) { return o instanceof Coded c && Objects.equals(sku, c.sku); }
        public int hashCode() { return Objects.hashCode(sku); }
        public String toString() { return id + ":" + sku; }
      }
      public record CodedEdit(Long id, String sku) {}
      public static class Bin {
        private Set<Coded> codes = new LinkedHashSet<>(List.of(new Coded(1L, "A"), new Coded(2L, "B")));
        public Set<Coded> getCodes() { return codes; }
        public void setCodes(Set<Coded> v) { codes = v; }
        public String toString() { return "" + codes; }
      }
      public record BinEdit(List<CodedEdit> codes) {}
      public static class Deep {
        private List<Spot> spots = List.of(new Spot(1L, 1));
        public List<Spot> getSpots() {
          final var copies = new ArrayList<Spot>();
          for (final var spot : spots) copies.add(new Spot(spot.id, spot.pos));
          return copies;
        }
        public void setSpots(List<Spot> v) { spots = v; }
        public String toString() { return "" + spots; }
      }

      /** Lines equal by id and of one hash, as entities are usually written, in a set and a sorted set. */
      public static class IdLine {
        private Long id;
        private int quantity;
        public IdLine() {}
        IdLine(Long id, int quantity) { this.id = id; this.quantity = quantity; }
        public Long getId() { return id; }
        public void setId(Long v) { id = v; }
        public int getQuantity() { return quantity; }
        public void setQuantity(int v) { quantity = v; }
        public boolean equals(Object o) { return o instanceof IdLine l && id != null && id.equals(l.id); }
        public int hashCode() { return 31; }
        public String toString() { return id + "x" + quantity; }
      }
      public record IdLineEdit(Long id, Integer quantity) {}
      public static class Pack {
        private Set<IdLine> lines = new LinkedHashSet<>();
        private SortedSet<IdLine> sorted = new TreeSet<>(Comparator.comparing(IdLine::getId));
        Pack() {
          for (long i = 1; i <= 3; i++) {
            lines.add(new IdLine(i, 1));
            sorted.add(new IdLine(i, 1));
          }
        }
        public Set<IdLine> getLines() { return lines; }
        public void setLines(Set<IdLine> v) { lines = v; }
        public SortedSet<IdLine> getSorted() { return sorted; }
        public void setSorted(SortedSet<IdLine> v) { sorted = v; }
        public String toString() { return lines + " " + sorted; }
      }
      public record PackEdit(List<IdLineEdit> lines, List<IdLineEdit> sorted) {}

      /** A map of objects of two properties, changed key by key. */
      public static class Place {
        private String street;
        private String city;
        public Place() {}
        Place(String street, String city) { this.street = street; this.city = city; }
        public String getStreet() { return street; }
        public void setStreet(String v) { street = v; }
        public String getCity() { return city; }
        public void setCity(String v) { city = v; }
        public String toString() { return street + "/" + city; }
      }
      public static class Person {
        private Map<String, Place> homes = new HashMap<>(Map.of("home", new Place("Main", "Rome")));
        public Map<String, Place> getHomes() { return homes; }
        public void setHomes(Map<String, Place> v) { homes = v; }
        public String toString() { return "" + new TreeMap<>(homes); }
      }
      public record PlaceEdit(String street, String city) {}
      public record PersonEdit(Map<String, PlaceEdit> homes) {}

      static String run(Runnable change, Object held) {
        try {
          change.run();
          return "ok " + held;
        } catch (RuntimeException e) {
          return e.getMessage() + " | " + held;
        }
      }

      public static String paths() {
        final var ok = new AdEdit("x", 2);
        final var nodes = new NodeEdit(1, new NodeEdit(1, new NodeEdit(1, null)));
        final var home = new Home();
        return (
          run(() -> HomeMappers.HOME.replace(home, new HomeEdit(ok, new AdEdit("y", null), nodes)), home) +
          "\\n" +
          run(
            () -> HomeMappers.HOME.replace(home, new HomeEdit(ok, ok, new NodeEdit(1, new NodeEdit(1, new NodeEdit(null, null))))),
            home
          ) +
          "\\n" +
          run(() -> HomeMappers.HOME.replace(home, new HomeEdit(ok, new AdEdit("y", 3), new NodeEdit(4, new NodeEdit(5, null)))), home)
        );
      }

      public static String copied() {
        final var updated = new Copied();
        HomeMappers.COPIED.update(updated, new CopiedEdit(new CityEdit("Oslo")));
        final var replaced = new Copied();
        HomeMappers.COPIED.replace(replaced, new CopiedEdit(new CityEdit("Bern")));
        return updated + " " + replaced;
      }

      public static String order() {
        LOG.clear();
        final var sheet = new Sheet();
        final var line = new Line();
        line.setId(1L);
        sheet.getLines().add(line);
        LOG.clear();
        HomeMappers.SHEET.with(new Bean()).replace(sheet, new SheetEdit(List.of(new LineEdit(1L, 2, 1))));
        return LOG.toString();
      }

      public static String selfDeciding() {
        final var moved = new Ranked();
        final var away = new Ranked();
        final var viewed = new Viewed();
        final var coded = new Bin();
        final var clash = new Bin();
        final var deep = new Deep();
        final var added = new Ranked();
        return (
          run(() -> HomeMappers.RANKED.update(moved, new SpotsEdit(List.of(new SpotEdit(1L, 3), new SpotEdit(null, 3)))), moved) +
          "\\n" +
          run(() -> HomeMappers.RANKED.update(away, new SpotsEdit(List.of(new SpotEdit(1L, 3), new SpotEdit(null, 1)))), away) +
          "\\n" +
          run(() -> HomeMappers.VIEWED.update(viewed, new SpotsEdit(List.of(new SpotEdit(1L, 3), new SpotEdit(null, 3)))), viewed) +
          "\\n" +
          run(() -> HomeMappers.BIN.update(coded, new BinEdit(List.of(new CodedEdit(1L, "C"), new CodedEdit(null, "D")))), coded) +
          "\\n" +
          run(() -> HomeMappers.BIN.update(clash, new BinEdit(List.of(new CodedEdit(1L, "B")))), clash) +
          "\\n" +
          run(() -> HomeMappers.DEEP.update(deep, new SpotsEdit(List.of(new SpotEdit(1L, 9)))), deep) +
          "\\n" +
          run(() -> HomeMappers.RANKED.update(added, new SpotsEdit(List.of(new SpotEdit(null, 3)))), added)
        );
      }

      public static String byId() {
        final var pen = List.of(new IdLineEdit(2L, 9));
        final var both = List.of(new IdLineEdit(2L, 9), new IdLineEdit(null, 5));
        final var quantity = new Pack();
        final var added = new Pack();
        final var sorted = new Pack();
        final var replaced = new Pack();
        return (
          run(() -> HomeMappers.PACK.update(quantity, new PackEdit(pen, null)), quantity) +
          "\\n" +
          run(() -> HomeMappers.PACK.update(added, new PackEdit(both, null)), added) +
          "\\n" +
          run(() -> HomeMappers.PACK.update(sorted, new PackEdit(null, pen)), sorted) +
          "\\n" +
          run(() -> HomeMappers.PACK.replace(replaced, new PackEdit(both, pen)), replaced)
        );
      }

      public static String homes() {
        final var updated = new Person();
        final var home = updated.getHomes().get("home");
        final var replaced = new Person();
        return (
          run(
            () -> HomeMappers.PERSON.update(updated, new PersonEdit(Map.of("home", new PlaceEdit(null, "Oslo"), "work", new PlaceEdit("Dock", "Bergen")))),
            updated
          ) +
          " " +
          (updated.getHomes().get("home") == home) +
          "\\n" +
          run(() -> HomeMappers.PERSON.replace(replaced, new PersonEdit(Map.of("work", new PlaceEdit("Side", "Oslo")))), replaced)
        );
      }

      public static String containers() {
        final var library = new Tagged();
        library.setTags(new Fixed<>("a", "b"));
        final var strict = new Tagged();
        strict.setTags(new Strict<>(List.of("a", "b")));
        return (
          run(() -> HomeMappers.TAGGED.update(library, new TaggedEdit(List.of("x"))), library) +
          " " +
          run(() -> HomeMappers.TAGGED.update(strict, new TaggedEdit(List.of("x", "y", "z"))), strict)
        );
      }
    }

    interface HomeMappers {
      Updater<HomeEdit, Home> HOME = apply(HomeEdit.class).to(Home.class);
      Updater<CopiedEdit, Copied> COPIED = apply(CopiedEdit.class).to(Copied.class);
      Updater<LineEdit, Line> LINE = apply(LineEdit.class).to(Line.class)
        .matching(Line::getId)
        .set(Line::getZulu).fromService(Bean::z)
        .set(Line::getAlpha).fromService(Bean::a)
        .set(Line::getMike).fromService(Bean::m);
      Updater<SheetEdit, Sheet> SHEET = apply(SheetEdit.class).to(Sheet.class).each(Sheet::getLines, LINE);
      Updater<TaggedEdit, Tagged> TAGGED = apply(TaggedEdit.class).to(Tagged.class);
      Updater<PersonEdit, Person> PERSON = apply(PersonEdit.class).to(Person.class);
      Updater<SpotEdit, Spot> SPOT = apply(SpotEdit.class).to(Spot.class).matching(Spot::getId);
      Updater<SpotsEdit, Ranked> RANKED = apply(SpotsEdit.class).to(Ranked.class).each(Ranked::getSpots, SPOT);
      Updater<SpotsEdit, Viewed> VIEWED = apply(SpotsEdit.class).to(Viewed.class).each(Viewed::getSpots, SPOT);
      Updater<SpotsEdit, Deep> DEEP = apply(SpotsEdit.class).to(Deep.class).each(Deep::getSpots, SPOT);
      Updater<CodedEdit, Coded> CODED = apply(CodedEdit.class).to(Coded.class).matching(Coded::getId);
      Updater<BinEdit, Bin> BIN = apply(BinEdit.class).to(Bin.class).each(Bin::getCodes, CODED);
      Updater<IdLineEdit, IdLine> ID_LINE = apply(IdLineEdit.class).to(IdLine.class).matching(IdLine::getId);
      Updater<PackEdit, Pack> PACK = apply(PackEdit.class).to(Pack.class)
        .each(Pack::getLines, ID_LINE)
        .each(Pack::getSorted, ID_LINE);
    }
    """;

  @Test
  @DisplayName(
    "two properties of one nested pair, a type that contains itself, a getter giving a copy, the order of writes and bean calls, and containers telescope does not know, on both paths"
  )
  void structures() {
    final var columns = new ApplyColumns(ProcessorHarness.source("structures.Structures", STRUCTURES));
    for (final var name : List.of(
      "HOME",
      "COPIED",
      "LINE",
      "SHEET",
      "TAGGED",
      "PERSON",
      "SPOT",
      "RANKED",
      "VIEWED",
      "DEEP",
      "CODED",
      "BIN",
      "ID_LINE",
      "PACK"
    )) {
      assertTrue(columns.processed.generated().containsKey("structures.HomeMappers_" + name), name);
    }
    for (final var loader : List.of(columns.runtime, columns.generated)) {
      // A refused value names the field of the value sent, at every depth, and the class holding
      // it.
      assertEquals(
        "HomeMappers.HOME could not change the Home: shipping.floor is missing | 1/1 1>1>1\n" +
          "HomeMappers.HOME could not change the Home: node.next.next.n is missing | 1/1 1>1>1\n" +
          "ok 2/3 4>5",
        ApplyColumns.run(loader, "structures.Structures", "paths")
      );
      // A map of objects is changed key by key: the object held under a key sent keeps what was not
      // sent, as the street, and stays the same object; a replace holds the keys sent alone.
      assertEquals(
        "ok {home=Main/Oslo, work=Dock/Bergen} true\nok {work=Side/Oslo}",
        ApplyColumns.run(loader, "structures.Structures", "homes")
      );
      // The change written into a copy goes back through the setter.
      assertEquals("Oslo Bern", ApplyColumns.run(loader, "structures.Structures", "copied"));
      // Beans are asked as the change is worked out, then the setters called, both in the
      // alphabetical order of the held properties; the matched line keeps its key.
      assertEquals(
        "[ask a, ask m, ask z, set alpha, set mike, set one, set two, set zulu]",
        ApplyColumns.run(loader, "structures.Structures", "order")
      );
      // A list of a class telescope does not know, a JDK list's subclass included, is replaced
      // through the setter by one of the declared type's kind.
      assertEquals(
        "ok ArrayList[x] ok ArrayList[x, y, z]",
        ApplyColumns.run(loader, "structures.Structures", "containers")
      );
      // A set telling its elements apart by the elements themselves: the writes into its matched
      // elements are made first, and the set asked what it makes of them; it takes its elements
      // again where an order or a hash moved, and a clash is put back and refused.
      assertEquals(
        "HomeMappers.RANKED could not change the Ranked: spots is not kept apart in spots: a new element equals one it holds | [1@1, 2@5]\n" +
          "ok [null@1, 1@3, 2@5]\n" +
          "HomeMappers.VIEWED could not change the Viewed: spots is not kept apart in spots: a new element equals one it holds | [1@1, 2@5]\n" +
          "ok [1:C, 2:B, null:D]\n" +
          "HomeMappers.BIN could not change the Bin: codes is not kept apart in codes: this change makes two of its elements one | [1:A, 2:B]\n" +
          "HomeMappers.DEEP cannot write into Deep.spots: its getter gives copies of the elements; nothing was written\n" +
          "\n" +
          "  WRITE  …\n" +
          "         a getter that gives the elements themselves | [1@1]\n" +
          "ok [1@1, null@3, 2@5]",
        ApplyColumns.run(loader, "structures.Structures", "selfDeciding")
      );
      // Equality by id and one hash for all: a quantity changes, a line is added, and a replace
      // removes what was not sent, with the set left as it is.
      assertEquals(
        "ok [1x1, 2x9, 3x1] [1x1, 2x1, 3x1]\n" +
          "ok [1x1, 2x9, 3x1, nullx5] [1x1, 2x1, 3x1]\n" +
          "ok [1x1, 2x1, 3x1] [1x1, 2x9, 3x1]\n" +
          "ok [2x9, nullx5] [2x9]",
        ApplyColumns.run(loader, "structures.Structures", "byId")
      );
    }
  }
}
