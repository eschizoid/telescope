package io.github.eschizoid.telescope.internal.pairing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.internal.Beans;
import java.lang.reflect.Type;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The rules of a {@code map(...).to(...)} chain, decided over the reflection world: what a chain
 * refuses, and which case of a sealed target each case of a sealed source becomes.
 */
class ChainRulesTest {

  private static final ChainRules<Type> RULES = new ChainRules<>(new ReflectionProps());

  record Line(String sku, int quantity) {}

  record Order(String number, List<Line> lines, Pay pay) {}

  record PickLine(String sku, int quantity) {}

  record Boxed(String sku, String bin) {}

  record PickList(String number, List<PickLine> lines) {}

  record BoxList(String number, List<Boxed> lines) {}

  record Gift(String number, String note) {}

  sealed interface Pay permits Card, Cash {}

  record Card(String last4, String token) implements Pay {}

  record Cash(String currency) implements Pay {}

  sealed interface Shown permits CardShown, CashShown {}

  record CardShown(String last4) implements Shown {}

  record CashShown(String currency) implements Shown {}

  sealed interface Twice permits Masked, Plain {}

  record Masked(String last4) implements Twice {}

  record Plain(String last4) implements Twice {}

  sealed interface Elsewhere permits Iban {}

  record Iban(String iban) implements Elsewhere {}

  record Receipt(String number, Shown pay) {}

  record Ambiguous(String number, Twice pay) {}

  /** A bean whose total is derived from its other state: no member writes it. */
  public static final class Summary {

    private String number;

    public String getNumber() {
      return number;
    }

    public void setNumber(final String number) {
      this.number = number;
    }

    public int getTotal() {
      return number == null ? 0 : number.length();
    }
  }

  private static ChainRules.Checked<Type> check(
    final Class<?> source,
    final Class<?> target,
    final List<PairWalk.KeyedRow<Type>> rows
  ) {
    return RULES.check("Mappers.X", source, target, rows, (owner, property) ->
      Beans.noWriteMember((Class<?>) owner, property)
    );
  }

  @Test
  @DisplayName("properties of one name fill a target at every depth, a sealed pair included")
  void namesakesFill() {
    assertNull(check(Order.class, PickList.class, List.of()).refusal());
    final var checked = check(Order.class, Receipt.class, List.of());
    assertNull(checked.refusal());
    assertEquals(
      List.of(
        new PairWalk.Pair<Type>(Card.class, CardShown.class),
        new PairWalk.Pair<Type>(Cash.class, CashShown.class)
      ),
      checked.casePairs()
    );
  }

  @Test
  @DisplayName("a target property nothing fills at the chain's own pair is refused, offering set")
  void unfilledAtTop() {
    assertEquals(
      "Mappers.X cannot fill note: Order has no note\n" +
        "\n" +
        "  FIELD  TYPE    COMES FROM\n" +
        "  note   String  nothing: Order has no note\n" +
        "\n" +
        "  WRITE  .set(Gift::note).from(…)\n" +
        "         the property of Order that holds it\n" +
        "  OR     .set(Gift::note).to(null)\n" +
        "         left empty on purpose",
      check(Order.class, Gift.class, List.of()).refusal()
    );
  }

  @Test
  @DisplayName("a word of the chain filling the target property leaves nothing to refuse")
  void filledByAWord() {
    assertNull(
      check(
        Order.class,
        Gift.class,
        List.of(new PairWalk.KeyedRow<>(Order.class, Gift.class, PairWalk.RowKind.KEEP, null, "note"))
      ).refusal()
    );
  }

  @Test
  @DisplayName(
    "a target property nothing fills below the chain's own pair is refused, offering a mapper named on the list"
  )
  void unfilledBelow() {
    assertEquals(
      "Mappers.X cannot fill lines.bin: Line has no bin\n" +
        "\n" +
        "  FIELD      TYPE    COMES FROM\n" +
        "  lines.bin  String  nothing: Line has no bin\n" +
        "\n" +
        "  WRITE  .each(BoxList::lines, …)\n" +
        "         a mapper of Line to Boxed that sets bin\n" +
        "  OR     String bin\n" +
        "         in Line\n" +
        "  OR     take bin out of Boxed",
      check(Order.class, BoxList.class, List.of()).refusal()
    );
  }

  @Test
  @DisplayName("a getter no member writes is derived, and is not refused")
  void derivedIsNotRefused() {
    assertNull(check(Order.class, Summary.class, List.of()).refusal());
  }

  @Test
  @DisplayName("an each converting the elements leaves the pair below it to the mapper it names")
  void eachStandsForThePairBelow() {
    assertNull(
      check(
        Order.class,
        BoxList.class,
        List.of(new PairWalk.KeyedRow<>(Order.class, BoxList.class, PairWalk.RowKind.CONVERTING, "lines", "lines"))
      ).refusal()
    );
  }

  @Test
  @DisplayName("a source case that has every property of two target cases is refused")
  void ambiguousCase() {
    assertEquals(
      "Mappers.X cannot choose a case for Card: it has every property of Masked and of Plain\n" +
        "\n" +
        "  Card    last4, token\n" +
        "  Masked  last4\n" +
        "  Plain   last4\n" +
        "\n" +
        "  WRITE  static Twice twice(Pay pay)\n" +
        "         a method of yours that switches on Pay, named in from(…)\n" +
        "  OR     a property in Plain that Card lacks",
      check(Order.class, Ambiguous.class, List.of()).refusal()
    );
  }

  @Test
  @DisplayName("a source case no target case can take is refused")
  void unpairedCase() {
    assertEquals(
      "Mappers.X cannot map Card: no case of Elsewhere takes it\n" +
        "\n" +
        "  Card  last4, token\n" +
        "  Iban  iban          Card has no iban\n" +
        "\n" +
        "  WRITE  String iban\n" +
        "         in Card\n" +
        "  OR     take iban out of Iban\n" +
        "  OR     static Elsewhere elsewhere(Pay pay)\n" +
        "         a method of yours that switches on Pay, named in from(…)",
      RULES.casePairs("Mappers.X", Pay.class, Elsewhere.class)
    );
  }

  @Test
  @DisplayName("two words filling one property are refused, naming it once")
  void filledTwice() {
    assertNull(RULES.filledTwice("Mappers.X", Gift.class, List.of("number", "note"), List.of("from", "to")));
    assertEquals(
      "Mappers.X fills note twice\n" +
        "\n" +
        "  FIELD  COMES FROM\n" +
        "  note   .set(Gift::note).from(…)\n" +
        "  note   .set(Gift::note).to(…)\n" +
        "\n" +
        "  WRITE  one of the two",
      RULES.filledTwice(
        "Mappers.X",
        Gift.class,
        List.of("note", "number", "note"),
        List.of("from", "fromService", "to")
      )
    );
    assertEquals(
      "Mappers.X fills number twice\n" +
        "\n" +
        "    .set(Summary::getNumber).from(…)\n" +
        "    .each(Summary::getNumber, …)\n" +
        "\n" +
        "    Write  one of the two",
      RULES.filledTwice("Mappers.X", Summary.class, List.of("number", "number"), List.of("from", "each"))
    );
  }

  @Test
  @DisplayName(
    "an each is refused where the source has no collection of the name, or the mapper converts other elements"
  )
  void eachRefusals() {
    assertNull(RULES.eachRefusal("Mappers.X", Order.class, PickList.class, "lines", Line.class, PickLine.class));
    assertEquals(
      "Mappers.X cannot fill note: Order has no note\n" +
        "\n" +
        "  FIELD  TYPE    COMES FROM\n" +
        "  note   String  nothing: Order has no note\n" +
        "\n" +
        "  WRITE  … note\n" +
        "         in Order",
      RULES.eachRefusal("Mappers.X", Order.class, Gift.class, "note", Line.class, PickLine.class)
    );
    assertEquals(
      "Mappers.X cannot convert lines: the mapper each names takes PickLine, and Order.lines is a List<Line>\n" +
        "\n" +
        "    Order.lines  List<Line>\n" +
        "\n" +
        "    Write  .each(…, …)  a mapper that takes what Order.lines holds",
      RULES.eachRefusal("Mappers.X", Order.class, PickList.class, "lines", PickLine.class, PickLine.class)
    );
    assertEquals(
      "Mappers.X cannot convert lines: the mapper each names makes Line, and PickList.lines is a List<PickLine>\n" +
        "\n" +
        "    PickList.lines  List<PickLine>\n" +
        "\n" +
        "    Write  .each(…, …)  a mapper that makes what PickList.lines holds",
      RULES.eachRefusal("Mappers.X", Order.class, PickList.class, "lines", Line.class, Line.class)
    );
  }

  @Test
  @DisplayName("an each's elements are the pair its mapper declares only where both are exactly its classes")
  void elementsArePair() {
    assertTrue(RULES.elementsArePair(Order.class, PickList.class, "lines", Line.class, PickLine.class));
    assertFalse(RULES.elementsArePair(Order.class, PickList.class, "lines", Line.class, Boxed.class));
    assertFalse(RULES.elementsArePair(Order.class, Gift.class, "number", Line.class, PickLine.class));
  }

  /** The type of the property {@code name} of {@code owner}, as the chain reads it. */
  private static Type typeOf(final Class<?> owner, final String name) {
    for (final var property : new ReflectionProps().properties(owner)) {
      if (property.name().equals(name)) return property.member();
    }
    throw new IllegalArgumentException(name);
  }

  @SuppressWarnings("rawtypes")
  record Raw(List items) {}

  @Test
  @DisplayName(
    "a mapper named after a step converts each element where it takes an element, and the whole where it takes it"
  )
  void aMapperConvertsEachElementOrTheWhole() {
    final var lines = typeOf(Order.class, "lines");
    assertTrue(RULES.convertsElements(lines, Line.class), "a mapper of a line converts each line");
    assertFalse(RULES.convertsElements(lines, Object.class), "a mapper of Object takes the list whole");
    assertFalse(RULES.convertsElements(lines, List.class), "a mapper of a list takes the list whole");
    assertFalse(RULES.convertsElements(typeOf(Order.class, "number"), Line.class), "a value is no container");
    assertEquals(
      "M.X cannot use the mapper in from(...) for items: it takes a Line, and Raw.items is a List\n" +
        "\n" +
        "  WRITE  .from(…, …)\n" +
        "         a mapper that takes a List",
      RULES.wholeRefusal("M.X", Raw.class, PickList.class, "items", "lines", Line.class, PickLine.class)
    );
    // A mapper making List says nothing of what the list holds, whatever it takes.
    assertEquals(
      "M.X cannot check PickList.lines: a mapper of Object to List cannot say that it gives a List<PickLine>\n" +
        "\n" +
        "    PickList.lines  List<PickLine>\n" +
        "\n" +
        "    Write  .set(PickList::lines).from(s -> MAPPER.map(s.lines()))  a lambda, which Java checks against the List<PickLine>",
      RULES.wholeRefusal("M.X", Order.class, PickList.class, "lines", "lines", Object.class, List.class, "MAPPER")
    );
  }
}
