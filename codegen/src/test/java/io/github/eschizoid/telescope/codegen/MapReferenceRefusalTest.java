package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What a mapper of {@code map(...).to(...)} refuses and notes about the references and the
 * generated properties of an entity, with telescope-jpa on the class path: the same refusal on both
 * paths, the runtime path's the first time the mapper is used and the processor's at compile time,
 * and the processor's notes.
 */
class MapReferenceRefusalTest {

  private static final String CUSTOMER = """
    package mr;

    @jakarta.persistence.Entity
    public class Customer {
      @jakarta.persistence.Id @jakarta.persistence.GeneratedValue private Long id;
      public Long getId() { return id; }
      public void setId(Long v) { id = v; }
    }
    """;

  private static final String ORDER = """
    package mr;

    @jakarta.persistence.Entity
    public class Order {
      @jakarta.persistence.Id @jakarta.persistence.GeneratedValue private Long id;
      @jakarta.persistence.ManyToOne private Customer customer;
      private String note;
      public Long getId() { return id; }
      public void setId(Long v) { id = v; }
      public Customer getCustomer() { return customer; }
      public void setCustomer(Customer v) { customer = v; }
      public String getNote() { return note; }
      public void setNote(String v) { note = v; }
    }
    """;

  private static final String ORD = """
    package mr;

    @jakarta.persistence.Entity
    public class Ord {
      @jakarta.persistence.Id @jakarta.persistence.GeneratedValue private Long id;
      @jakarta.persistence.OneToMany(mappedBy = "ord")
      private java.util.List<Line> lines = new java.util.ArrayList<>();
      public Long getId() { return id; }
      public void setId(Long v) { id = v; }
      public java.util.List<Line> getLines() { return lines; }
      public void setLines(java.util.List<Line> v) { lines = v; }
    }
    """;

  private static final String LINE = """
    package mr;

    @jakarta.persistence.Entity
    public class Line {
      @jakarta.persistence.Id @jakarta.persistence.GeneratedValue private Long id;
      @jakarta.persistence.ManyToOne private Ord ord;
      private Integer quantity;
      public Long getId() { return id; }
      public void setId(Long v) { id = v; }
      public Ord getOrd() { return ord; }
      public void setOrd(Ord v) { ord = v; }
      public Integer getQuantity() { return quantity; }
      public void setQuantity(Integer v) { quantity = v; }
    }
    """;

  private static List<JavaFileObject> sources(final String mapper, final String sent) {
    final var sources = new ArrayList<JavaFileObject>();
    sources.add(ProcessorHarness.source("mr.Customer", CUSTOMER));
    sources.add(ProcessorHarness.source("mr.Order", ORDER));
    sources.add(ProcessorHarness.source("mr.Ord", ORD));
    sources.add(ProcessorHarness.source("mr.Line", LINE));
    // A second sent class, SentLine, follows the first after a line of its own reading "---".
    final var parts = sent.split("\n---\n");
    sources.add(ProcessorHarness.source("mr.Sent", "package mr;\n" + parts[0]));
    if (parts.length > 1) sources.add(ProcessorHarness.source("mr.SentLine", "package mr;\n" + parts[1]));
    sources.add(
      ProcessorHarness.source(
        "mr.Mappers",
        "package mr;\n\nimport static io.github.eschizoid.telescope.Telescope.apply;\n" +
          "import static io.github.eschizoid.telescope.Telescope.map;\n\n" +
          "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
          "import io.github.eschizoid.telescope.conversion.Updater;\n\npublic interface Mappers {\n  " +
          mapper +
          "\n}\n"
      )
    );
    sources.add(
      ProcessorHarness.source(
        "mr.Use",
        """
        package mr;

        public final class Use {
          public static String run() {
            try {
              Mappers.M.explain();
              return "accepted";
            } catch (RuntimeException e) {
              return e.getMessage();
            }
          }
        }
        """
      )
    );
    return sources;
  }

  /**
   * The refusal of the field {@code M} among {@code mapper} over {@code sent}, the same on both
   * paths; or {@code accepted} where both accept it.
   */
  private static String refused(final String mapper, final String sent) {
    final var array = sources(mapper, sent).toArray(JavaFileObject[]::new);
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), array);
    assertTrue(plain.success(), plain::errorMessages);
    final var atRuntime = ApplyColumns.run(ApplyColumns.loader(plain), "mr.Use", "run");
    final var processed = ProcessorHarness.compileFully(List.of(new MapperProcessor()), List.of(), array);
    final var errors = new ArrayList<String>();
    for (final var error : processed.errors()) errors.add(error.getMessage(Locale.ROOT).replace("\n  ", "\n"));
    assertEquals(
      atRuntime.equals("accepted") ? List.of() : List.of(atRuntime),
      errors,
      "the processor refuses in the runtime path's words"
    );
    return atRuntime;
  }

  /** The notes the processor gives on compiling {@code mapper} over {@code sent}. */
  private static List<String> notes(final String mapper, final String sent) {
    final var processed = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      sources(mapper, sent).toArray(JavaFileObject[]::new)
    );
    assertTrue(processed.success(), processed::errorMessages);
    final var notes = new ArrayList<String>();
    for (final var diagnostic : processed.diagnostics()) {
      if (diagnostic.getKind() != Diagnostic.Kind.NOTE) continue;
      final var message = diagnostic.getMessage(Locale.ROOT);
      if (message.startsWith("Mappers.M: ")) notes.add(message.replace("\n  ", "\n"));
    }
    return notes;
  }

  @Test
  @DisplayName("a reference sent as neither its identifier nor a value carrying it is refused on both paths")
  void wrongTypeByName() {
    assertEquals(
      """
      Mappers.M cannot find the Customer for Order.customer: Sent.customer is a String, and Customer.id is a Long

        WRITE  Long customer
               in Sent
        OR     .set(Order::getCustomer).from(Sent::customer, …)
               a method of yours that gives the Customer""",
      refused(
        "Mapper<Sent, Order> M = map(Sent.class).to(Order.class);",
        "public record Sent(String customer, String note) {}"
      )
    );
  }

  @Test
  @DisplayName("a from whose value cannot name the entity its property refers to is refused on both paths")
  void wrongTypeThroughFrom() {
    assertEquals(
      """
      Mappers.M cannot find the Customer for Order.customer: set(Order::getCustomer).from(Sent::name) is a String, and Customer.id is a Long

        WRITE  …
               a step that gives the Long id of the Customer""",
      refused(
        "Mapper<Sent, Order> M = map(Sent.class).to(Order.class).set(Order::getCustomer).from(Sent::name);",
        "public record Sent(String name, String note) {}"
      )
    );
  }

  @Test
  @DisplayName("an identifier sent under the generated identifier's name is noted as not written, offering set")
  void sentIdentifierNoted() {
    assertEquals(
      List.of(
        """
        Mappers.M: Sent.id is not written into Order.id, which the persistence mapping fills

          WRITE  .set(Order::getId).from(Sent::id)
                 writes it"""
      ),
      notes(
        "Mapper<Sent, Order> M = map(Sent.class).to(Order.class);",
        "public record Sent(Long id, Long customer, String note) {}"
      )
    );
  }

  @Test
  @DisplayName("an element's back-reference left unsent is noted, unless an owner's each in the compilation names it")
  void backReferenceUnfilledNotedUnlessNamed() {
    final var sent = "public record Sent(Integer quantity, java.util.List<Sent> lines) {}";
    assertEquals(
      List.of(
        "Mappers.M: Line.ord is not set by M alone. It is set when a mapper of Ord names M in each(Ord::getLines," +
          " Mappers.M)."
      ),
      notes("Mapper<Sent, Line> M = map(Sent.class).to(Line.class);", sent)
    );
    assertEquals(
      List.of(),
      notes(
        "Mapper<Sent, Line> M = map(Sent.class).to(Line.class);\n" +
          "  Mapper<Sent, Ord> O = map(Sent.class).to(Ord.class).each(Ord::getLines, M);",
        sent
      )
    );
  }

  @Test
  @DisplayName("an updater an owner's each names may not write the back-reference the owner fills, on both paths")
  void updaterInEachWritingTheBackReferenceRefused() {
    final var sent =
      "public record Sent(java.util.List<SentLine> lines) {}\n---\npublic record SentLine(Long id, Long ord, Integer quantity) {}";
    assertEquals(
      """
      Mappers.M cannot let Mappers.LINE write Line.ord: each(Ord::getLines, Mappers.LINE) points each Line at its Ord

        SentLine.ord  sent

        WRITE  take ord out of SentLine
        OR     .ignoring(SentLine::ord)
               in Mappers.LINE""",
      refused(
        "Updater<SentLine, Line> LINE = apply(SentLine.class).to(Line.class).matching(Line::getId);\n" +
          "  Updater<Sent, Ord> M = apply(Sent.class).to(Ord.class).each(Ord::getLines, LINE);",
        sent
      )
    );
    assertEquals(
      "accepted",
      refused(
        "Updater<SentLine, Line> LINE = apply(SentLine.class).to(Line.class).matching(Line::getId)" +
          ".ignoring(SentLine::ord);\n" +
          "  Updater<Sent, Ord> M = apply(Sent.class).to(Ord.class).each(Ord::getLines, LINE);",
        sent
      )
    );
  }

  @Test
  @DisplayName("a mapper an owner's each names may not write the back-reference the owner fills, on both paths")
  void mapperInEachWritingTheBackReferenceRefused() {
    assertEquals(
      """
      Mappers.M cannot let Mappers.LINE write Line.ord: each(Ord::getLines, Mappers.LINE) points each Line at its Ord

        SentLine.ord  sent

        WRITE  take ord out of SentLine""",
      refused(
        "Mapper<SentLine, Line> LINE = map(SentLine.class).to(Line.class);\n" +
          "  Mapper<Sent, Ord> M = map(Sent.class).to(Ord.class).each(Ord::getLines, LINE);",
        "public record Sent(java.util.List<SentLine> lines) {}\n---\npublic record SentLine(Long ord, Integer quantity) {}"
      )
    );
  }
}
