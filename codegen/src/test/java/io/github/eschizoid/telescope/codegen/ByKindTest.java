package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@code from(FIRST, SECOND, ...)} on a chain whose source is sealed, on both paths: each value
 * goes to the mapper of its case, every case is taken by exactly one mapper, and a {@code
 * mapStrict} counts what the chain and each case's mapper read together.
 */
class ByKindTest {

  private static final String HEAD = """
    package all;

    import static io.github.eschizoid.telescope.Telescope.map;
    import static io.github.eschizoid.telescope.Telescope.mapStrict;
    import static java.util.Comparator.comparing;
    import static java.util.stream.Collectors.toMap;

    import io.github.eschizoid.telescope.conversion.Mapper;
    import java.math.BigDecimal;
    import java.time.*;
    import java.util.*;

    """;

  /** The events of an order and the messages a queue takes, as an application has them. */
  static final String EVENTS = """
    record Line(String sku, int quantity, BigDecimal price, boolean digital) {}
    record Actor(String id, String tenant) {}

    sealed interface OrderEvent permits OrderPlaced, OrderShipped, PaymentFailed/*CASE*/ {
      String orderId(); Instant at(); Actor actor();
    }
    record OrderPlaced(String orderId, Instant at, Actor actor, List<Line> lines, String currency, String coupon) implements OrderEvent {}
    record OrderShipped(String orderId, Instant at, Actor actor, String carrier, String tracking, List<Line> lines) implements OrderEvent {}
    record PaymentFailed(String orderId, Instant at, Actor actor, String reason, int attempt, BigDecimal amount/*GATEWAY*/) implements OrderEvent {}
    /*MORE*/
    sealed interface Payload permits PlacedPayload, ShippedPayload, FailedPayload {}
    record LineMsg(String sku, int quantity) {}
    record PlacedPayload(List<LineMsg> lines, String currency, String coupon, BigDecimal total, Map<String, Integer> quantities) implements Payload {}
    record ShippedPayload(String carrier, String tracking, List<LineMsg> physical) implements Payload {}
    record FailedPayload(String reason, int attempt, String amount, boolean retry) implements Payload {}

    record Message(String topic, String key, String type, String tenant, String actorId, long timestamp, int schema,
        String traceId, Payload payload/*REGION*/) {}
    record Trace(String id) {}
    final class Lines {
      static BigDecimal total(List<Line> lines) {
        return lines.stream().map(l -> l.price().multiply(BigDecimal.valueOf(l.quantity()))).reduce(BigDecimal.ZERO, BigDecimal::add);
      }
      static Map<String, Integer> quantities(List<Line> lines) {
        return lines.stream().collect(toMap(Line::sku, Line::quantity, Integer::sum, TreeMap::new));
      }
      static List<LineMsg> physical(List<Line> lines) {
        return lines.stream().filter(l -> !l.digital()).sorted(comparing(Line::sku)).map(l -> new LineMsg(l.sku(), l.quantity())).toList();
      }
    }
    """;

  /**
   * The mappers of the job: one for each payload, and the message handing each event to its own.
   */
  static final String MESSAGES = """
      Mapper<OrderPlaced, PlacedPayload> PLACED = map(OrderPlaced.class).to(PlacedPayload.class)
        .set(PlacedPayload::total).from(OrderPlaced::lines, Lines::total)
        .set(PlacedPayload::quantities).from(OrderPlaced::lines, Lines::quantities);

      Mapper<OrderShipped, ShippedPayload> SHIPPED = map(OrderShipped.class).to(ShippedPayload.class)
        .set(ShippedPayload::physical).from(OrderShipped::lines, Lines::physical);

      Mapper<PaymentFailed, FailedPayload> FAILED = map(PaymentFailed.class).to(FailedPayload.class)
        .set(FailedPayload::retry).from(e -> e.attempt() < 3);

      Mapper<OrderEvent, Message> MESSAGE = mapStrict(OrderEvent.class).to(Message.class)
        .set(Message::topic).to("orders.v2")
        .set(Message::key).from(OrderEvent::orderId)
        .set(Message::type).from(e -> e.getClass().getSimpleName())
        .set(Message::tenant).from(OrderEvent::actor, Actor::tenant)
        .set(Message::actorId).from(OrderEvent::actor, Actor::id).orElse("system")
        .set(Message::timestamp).from(OrderEvent::at, Instant::toEpochMilli)
        .set(Message::schema).to(2)
        .set(Message::traceId).fromService(Trace::id)
        .set(Message::payload).from(PLACED, SHIPPED, FAILED)/*IGNORING*/;
    """;

  /** One event of each kind, mapped through the message, each on its own line. */
  static final String THREE = """
    MESSAGE.with(new Trace("t-1")).map(new OrderPlaced("o-1", Instant.EPOCH, new Actor("u-1", "acme"),
        List.of(new Line("PEN", 2, new BigDecimal("1.50"), false), new Line("EBOOK", 1, new BigDecimal("4.00"), true)),
        "EUR", null)) + "\\n" +
      MESSAGE.with(new Trace("t-2")).map(new OrderShipped("o-2", Instant.EPOCH, null, "DHL", "TR-9",
        List.of(new Line("PEN", 2, new BigDecimal("1.50"), false), new Line("EBOOK", 1, new BigDecimal("4.00"), true)))) + "\\n" +
      MESSAGE.with(new Trace("t-3")).map(new PaymentFailed("o-3", Instant.EPOCH, null, "declined", 1, new BigDecimal("9.99")/*SENT*/))
    """;

  static final String THREE_MADE =
    "Message[topic=orders.v2, key=o-1, type=OrderPlaced, tenant=acme, actorId=u-1, timestamp=0, schema=2, " +
    "traceId=t-1, payload=PlacedPayload[lines=[LineMsg[sku=PEN, quantity=2], LineMsg[sku=EBOOK, quantity=1]], " +
    "currency=EUR, coupon=null, total=7.00, quantities={EBOOK=1, PEN=2}]]\n" +
    "Message[topic=orders.v2, key=o-2, type=OrderShipped, tenant=null, actorId=system, timestamp=0, schema=2, " +
    "traceId=t-2, payload=ShippedPayload[carrier=DHL, tracking=TR-9, physical=[LineMsg[sku=PEN, quantity=2]]]]\n" +
    "Message[topic=orders.v2, key=o-3, type=PaymentFailed, tenant=null, actorId=system, timestamp=0, schema=2, " +
    "traceId=t-3, payload=FailedPayload[reason=declined, attempt=1, amount=9.99, retry=true]]";

  /** What each path gives: the processor's errors or the run's answer, and the runtime run's. */
  record Said(String generated, String runtime) {}

  /**
   * What each path says of {@code model} and {@code mappers}, the body of the interface {@code
   * Job}, whose {@code run()} gives {@code expression} as text, or the exception it throws.
   */
  static Said said(final String model, final String mappers, final String expression, final JavaFileObject... more) {
    final var listed = new ArrayList<>(List.of(sources(model, mappers, expression)));
    listed.addAll(List.of(more));
    final var sources = listed.toArray(JavaFileObject[]::new);
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), sources);
    assertTrue(plain.success(), () -> "compiles without the processor: " + plain.errorMessages());
    final var runtime = ApplyColumns.run(ApplyColumns.loader(plain), "all.Job", "run");
    final var processed = ProcessorHarness.compileFully(List.of(new MapperProcessor()), List.of(), sources);
    final var errors = errors(processed);
    if (!errors.isEmpty()) return new Said("error: " + String.join("\nerror: ", errors), runtime);
    return new Said(ApplyColumns.run(ApplyColumns.loader(processed), "all.Job", "run"), runtime);
  }

  static JavaFileObject[] sources(final String model, final String mappers, final String expression) {
    return new JavaFileObject[] {
      ProcessorHarness.source("all.Model", HEAD + clean(model)),
      ProcessorHarness.source(
        "all.Job",
        HEAD +
          "public interface Job {\n" +
          clean(mappers) +
          "\n  static String run() {\n    try {\n      return String.valueOf(" +
          clean(expression) +
          ");\n    } catch (RuntimeException e) {\n      return e.getClass().getSimpleName() + \": \" + e.getMessage();\n" +
          "    }\n  }\n}\n"
      ),
    };
  }

  /** {@code text} with every place left open, as {@code /*CASE*}{@code /}, taken out. */
  private static String clean(final String text) {
    return text.replaceAll("/\\*[A-Z]+\\*/", "");
  }

  private static List<String> errors(final ProcessorHarness.Compilation compiled) {
    final var errors = new ArrayList<String>();
    for (final var d : compiled.diagnostics()) {
      if (d.getKind() == Diagnostic.Kind.ERROR) errors.add(d.getMessage(Locale.ROOT).replace("\n  ", "\n"));
    }
    return errors;
  }

  private static void ranAlike(final Said said, final String expected) {
    assertEquals(expected, said.generated());
    assertEquals(expected, said.runtime());
  }

  private static void refusedAlike(final Said said, final String refusal) {
    assertEquals("error: " + refusal, said.generated());
    assertEquals("IllegalStateException: " + refusal, said.runtime());
  }

  @Test
  @DisplayName("each event goes to the mapper of its kind, alike on both paths, and no payload mapper names ignoring")
  void eachEventGoesToItsMapper() {
    ranAlike(said(EVENTS, MESSAGES, THREE), THREE_MADE);
  }

  @Test
  @DisplayName("the generated mapper is a plain switch over the cases, each calling the generated code of its mapper")
  void generatedIsASwitch() {
    final var compiled = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      sources(EVENTS, MESSAGES, "1")
    );
    final var generated = compiled.generated().get("all.Job_MESSAGE");
    for (final var expected : List.of(
      "(switch (s) { case all.OrderPlaced __case0 -> all.Job_PLACED.forward(__case0);",
      "case all.OrderShipped __case1 -> all.Job_SHIPPED.forward(__case1);",
      "case all.PaymentFailed __case2 -> all.Job_FAILED.forward(__case2);"
    ))
      assertTrue(generated.contains(expected), generated);
  }

  @Test
  @DisplayName("an event a new kind joins stops both paths, naming the kind, the mappers and the line to write")
  void aFourthEventStopsTheBuild() {
    refusedAlike(
      said(
        EVENTS.replace("/*CASE*/", ", Refunded").replace(
          "/*MORE*/",
          "record Refunded(String orderId, Instant at, Actor actor) implements OrderEvent {}"
        ),
        MESSAGES,
        THREE
      ),
      "Job.MESSAGE cannot fill payload for a Refunded: none of PLACED, SHIPPED and FAILED takes one\n" +
        "\n" +
        "  OrderEvent  OrderPlaced, OrderShipped, PaymentFailed, Refunded\n" +
        "\n" +
        "  WRITE  .set(Message::payload).from(PLACED, SHIPPED, FAILED, REFUNDED)\n" +
        "  WITH   Mapper<Refunded, …> REFUNDED = map(Refunded.class).to(….class);\n" +
        "         … a class that is a Payload"
    );
    // The lines written as the refusal offers them, a class of Payload in place of each …, run.
    ranAlike(
      said(
        EVENTS.replace("/*CASE*/", ", Refunded")
          .replace(
            "/*MORE*/",
            "record Refunded(String orderId, Instant at, Actor actor) implements OrderEvent {}\n" +
              "record RefundedPayload(String orderId) implements Payload {}"
          )
          .replace(
            "permits PlacedPayload, ShippedPayload, FailedPayload",
            "permits PlacedPayload, ShippedPayload, FailedPayload, RefundedPayload"
          ),
        MESSAGES.replace(
          "  Mapper<OrderEvent, Message> MESSAGE",
          "  Mapper<Refunded, RefundedPayload> REFUNDED = map(Refunded.class).to(RefundedPayload.class);\n\n" +
            "  Mapper<OrderEvent, Message> MESSAGE"
        ).replace(
          ".set(Message::payload).from(PLACED, SHIPPED, FAILED)",
          ".set(Message::payload).from(PLACED, SHIPPED, FAILED, REFUNDED)"
        ),
        "MESSAGE.with(new Trace(\"t\")).map(new Refunded(\"o-9\", Instant.EPOCH, null)).payload()"
      ),
      "RefundedPayload[orderId=o-9]"
    );
  }

  @Test
  @DisplayName(
    "PaymentFailed gaining gateway stops the build at MESSAGE, though no payload mapper is strict, until a word reads it or MESSAGE ignores it"
  )
  void aCaseGainingAPropertyStopsTheBuild() {
    final var gained = EVENTS.replace("/*GATEWAY*/", ", String gateway");
    final var sent = THREE.replace("/*SENT*/", ", \"stripe\"");
    final var said = said(gained, MESSAGES, sent);
    assertEquals(
      "error: Job.MESSAGE does not use gateway of PaymentFailed: mapStrict(...) uses everything of OrderEvent\n" +
        "\n" +
        "  NOT USED  PaymentFailed.gateway\n" +
        "\n" +
        "  WRITE  .ignoring(PaymentFailed::gateway)\n" +
        "         not used, on purpose\n" +
        "  OR     .set(FailedPayload::…).from(PaymentFailed::gateway)\n" +
        "         in FAILED: the property that holds it",
      said.generated()
    );
    // The running program cannot see what a lambda reads, so it checks only what ignoring names.
    assertEquals(THREE_MADE, said.runtime());
    ranAlike(said(gained, MESSAGES.replace("/*IGNORING*/", ".ignoring(PaymentFailed::gateway)"), sent), THREE_MADE);
  }

  /** The job's mappers with no lambda, whose reads the running program sees too. */
  private static final String SEEN = MESSAGES.replace(
    ".set(Message::type).from(e -> e.getClass().getSimpleName())",
    ".set(Message::type).to(\"event\")"
  ).replace(".set(FailedPayload::retry).from(e -> e.attempt() < 3)", ".set(FailedPayload::retry).to(true)");

  @Test
  @DisplayName("with no lambda, both paths count what MESSAGE and each case's mapper read, and refuse alike")
  void bothPathsCountWhatTheCaseMappersRead() {
    ranAlike(
      said(
        EVENTS,
        SEEN,
        "MESSAGE.with(new Trace(\"t\")).map(new PaymentFailed(\"o\", Instant.EPOCH, null, \"no\", 4, BigDecimal.ONE)).payload()"
      ),
      "FailedPayload[reason=no, attempt=4, amount=1, retry=true]"
    );
    refusedAlike(
      said(EVENTS.replace("/*GATEWAY*/", ", String gateway"), SEEN, "MESSAGE.explain()"),
      "Job.MESSAGE does not use gateway of PaymentFailed: mapStrict(...) uses everything of OrderEvent\n" +
        "\n" +
        "  NOT USED  PaymentFailed.gateway\n" +
        "\n" +
        "  WRITE  .ignoring(PaymentFailed::gateway)\n" +
        "         not used, on purpose\n" +
        "  OR     .set(FailedPayload::…).from(PaymentFailed::gateway)\n" +
        "         in FAILED: the property that holds it"
    );
  }

  @Test
  @DisplayName("Message gaining region stops both paths, naming region")
  void theMessageGainingAPropertyStopsTheBuild() {
    final var said = said(EVENTS.replace("/*REGION*/", ", String region"), MESSAGES, THREE);
    assertTrue(said.generated().startsWith("error: Job.MESSAGE cannot fill region: "), said.generated());
    assertTrue(said.runtime().startsWith("IllegalStateException: Job.MESSAGE cannot fill region: "), said.runtime());
  }

  @Test
  @DisplayName("a carrier renamed to shipper stops both paths at SHIPPED, naming carrier")
  void aRenamedPropertyStopsTheBuild() {
    final var renamed = EVENTS.replace(
      "String carrier, String tracking, List<Line> lines",
      "String shipper, String tracking, List<Line> lines"
    );
    final var said = said(renamed, MESSAGES, THREE);
    assertTrue(said.generated().startsWith("error: Job.SHIPPED cannot fill carrier: "), said.generated());
    assertTrue(said.runtime().startsWith("IllegalStateException: Job.SHIPPED cannot fill carrier: "), said.runtime());
  }

  @Test
  @DisplayName("carrier and tracking exchanged in the event leave both paths filling each by its name")
  void exchangedPropertiesMapByName() {
    final var exchanged = EVENTS.replace(
      "String carrier, String tracking, List<Line> lines",
      "String tracking, String carrier, List<Line> lines"
    );
    ranAlike(
      said(
        exchanged,
        MESSAGES,
        "MESSAGE.with(new Trace(\"t\")).map(new OrderShipped(\"o\", Instant.EPOCH, null, \"TR-9\", \"DHL\", List.of())).payload()"
      ),
      "ShippedPayload[carrier=DHL, tracking=TR-9, physical=[]]"
    );
  }

  @Test
  @DisplayName("a kind two mappers take is refused on both paths, offering the word without each")
  void aKindTwoMappersTake() {
    final var twice = MESSAGES.replace(
      "  Mapper<OrderEvent, Message> MESSAGE",
      "  Mapper<OrderPlaced, PlacedPayload> AGAIN = map(OrderPlaced.class).to(PlacedPayload.class)\n" +
        "    .set(PlacedPayload::total).from(OrderPlaced::lines, Lines::total).set(PlacedPayload::quantities).to(null);\n\n" +
        "  Mapper<OrderEvent, Message> MESSAGE"
    ).replace("from(PLACED, SHIPPED, FAILED)", "from(PLACED, SHIPPED, FAILED, AGAIN)");
    refusedAlike(
      said(EVENTS, twice, THREE),
      "Job.MESSAGE cannot fill payload for an OrderPlaced: PLACED and AGAIN both take one\n" +
        "\n" +
        "  PLACED  takes an OrderPlaced\n" +
        "  AGAIN   takes an OrderPlaced\n" +
        "\n" +
        "  WRITE  .set(Message::payload).from(SHIPPED, FAILED, AGAIN)\n" +
        "         without PLACED\n" +
        "  OR     .set(Message::payload).from(PLACED, SHIPPED, FAILED)\n" +
        "         without AGAIN"
    );
    // The first line offered, written in place of the word, runs.
    ranAlike(
      said(EVENTS, twice.replace("from(PLACED, SHIPPED, FAILED, AGAIN)", "from(SHIPPED, FAILED, AGAIN)"), THREE),
      THREE_MADE.replace("quantities={EBOOK=1, PEN=2}", "quantities=null")
    );
  }

  @Test
  @DisplayName("a mapper named twice is refused on both paths")
  void aMapperNamedTwice() {
    refusedAlike(
      said(EVENTS, MESSAGES.replace("from(PLACED, SHIPPED, FAILED)", "from(PLACED, SHIPPED, PLACED, FAILED)"), THREE),
      "Job.MESSAGE cannot fill payload: from(...) names PLACED twice\n" +
        "\n" +
        "  WRITE  .set(Message::payload).from(PLACED, SHIPPED, FAILED)\n" +
        "         each mapper once"
    );
  }

  /** Events of an interface that is not sealed, and a sealed one with a non-sealed case. */
  private static final String OPEN = """
    interface Event { String id(); }
    record Created(String id, String name) implements Event {}
    record Deleted(String id) implements Event {}
    record CreatedView(String name) {}
    record DeletedView(String id) {}
    sealed interface Change permits Added, Other {}
    record Added(String id) implements Change {}
    non-sealed interface Other extends Change { String id(); }
    record Special(String id) implements Other {}
    record Renamed(String id) implements Other {}
    record Out(Object view) {}
    record IdView(String id) {}
    """;

  @Test
  @DisplayName("a source that is not sealed is refused on both paths, saying to seal it or to write a method")
  void aSourceNotSealed() {
    refusedAlike(
      said(
        OPEN,
        """
          Mapper<Created, CreatedView> CREATED = map(Created.class).to(CreatedView.class);
          Mapper<Deleted, DeletedView> DELETED = map(Deleted.class).to(DeletedView.class);
          Mapper<Event, Out> OUT = map(Event.class).to(Out.class).set(Out::view).from(CREATED, DELETED);
        """,
        "OUT.map(new Deleted(\"d\"))"
      ),
      "Job.OUT cannot fill view by kind: Event is not sealed, so its kinds are not known\n" +
        "\n" +
        "  WRITE  sealed interface Event permits …\n" +
        "         the classes an Event can be\n" +
        "  OR     .set(Out::view).from(…)\n" +
        "         a static method of yours taking an Event, which switches on it"
    );
  }

  @Test
  @DisplayName("a non-sealed case is taken whole by its own mapper, and refused to a mapper of a class below it")
  void aNonSealedCase() {
    final var whole = """
        Mapper<Added, IdView> ADDED = map(Added.class).to(IdView.class);
        Mapper<Other, IdView> OTHER = map(Other.class).to(IdView.class).set(IdView::id).from(Other::id);
        Mapper<Change, Out> OUT = map(Change.class).to(Out.class).set(Out::view).from(ADDED, OTHER);
      """;
    ranAlike(
      said(OPEN, whole, "OUT.map(new Renamed(\"r\")) + \" \" + OUT.map(new Added(\"a\"))"),
      "Out[view=IdView[id=r]] Out[view=IdView[id=a]]"
    );
    refusedAlike(
      said(
        OPEN,
        whole
          .replace(
            "Mapper<Other, IdView> OTHER = map(Other.class)",
            "Mapper<Special, IdView> OTHER = map(Special.class)"
          )
          .replace("from(Other::id)", "from(Special::id)"),
        "OUT.map(new Added(\"a\"))"
      ),
      "Job.OUT cannot fill view with OTHER: it takes a Special, which is only some Other\n" +
        "\n" +
        "  Change  Added, Other\n" +
        "\n" +
        "  WRITE  Mapper<Other, …> OTHER\n" +
        "         a mapper of the whole case, which takes every class below it"
    );
  }

  /** A sealed type below the source, whose cases one mapper takes. */
  private static final String NESTED = """
    sealed interface Ev permits Opened, Moved { String id(); }
    record Opened(String id, String by) implements Ev {}
    sealed interface Moved extends Ev permits Shelved, Sold {}
    record Shelved(String id, String shelf) implements Moved {}
    record Sold(String id, String buyer/*GAIN*/) implements Moved {}
    sealed interface Body permits OpenedBody, MovedBody {}
    record OpenedBody(String by) implements Body {}
    record MovedBody(String moved) implements Body {}
    record Note(String id, Body body) {}
    """;

  private static final String NESTED_MAPPERS = """
      Mapper<Opened, OpenedBody> OPENED = map(Opened.class).to(OpenedBody.class);
      Mapper<Moved, MovedBody> MOVED = map(Moved.class).to(MovedBody.class).set(MovedBody::moved).from(Moved::id);
      Mapper<Ev, Note> NOTE = mapStrict(Ev.class).to(Note.class).set(Note::id).from(Ev::id).set(Note::body).from(OPENED, MOVED)
        .ignoring(Shelved::shelf, Sold::buyer);
    """;

  @Test
  @DisplayName("a mapper of a sealed type below the source takes each of its cases, and mapStrict counts through it")
  void aSealedTypeBelow() {
    ranAlike(
      said(NESTED, NESTED_MAPPERS, "NOTE.map(new Sold(\"s\", \"Ada\")) + \" \" + NOTE.map(new Opened(\"o\", \"Bo\"))"),
      "Note[id=s, body=MovedBody[moved=s]] Note[id=o, body=OpenedBody[by=Bo]]"
    );
    refusedAlike(
      said(NESTED.replace("/*GAIN*/", ", String price"), NESTED_MAPPERS, "NOTE.map(new Opened(\"o\", \"Bo\"))"),
      "Job.NOTE does not use price of Sold: mapStrict(...) uses everything of Ev\n" +
        "\n" +
        "  NOT USED  Sold.price\n" +
        "\n" +
        "  WRITE  .ignoring(Sold::price)\n" +
        "         not used, on purpose\n" +
        "  OR     .set(MovedBody::…).from(Sold::price)\n" +
        "         in MOVED: the property that holds it"
    );
  }

  @Test
  @DisplayName("explain says the field goes by kind in one row, and a trace opens the mapper that ran")
  void explainAndTrace() {
    final var said = said(
      EVENTS,
      MESSAGES,
      "MESSAGE.explain().toString().lines().filter(l -> l.contains(\"payload\")).toList() + \"\\n\" + " +
        "MESSAGE.with(new Trace(\"t\")).trace(new PaymentFailed(\"o\", Instant.EPOCH, null, \"no\", 4, BigDecimal.ONE)).toString()" +
        ".lines().filter(l -> l.contains(\"payload\")).toList()"
    );
    assertEquals(said.generated(), said.runtime());
    assertTrue(
      said.runtime().startsWith("[  payload    the whole OrderEvent, by its kind: PLACED, SHIPPED or FAILED]"),
      said.runtime()
    );
    assertTrue(said.runtime().contains("payload.reason"), said.runtime());
    assertFalse(said.runtime().contains("payload.total"), said.runtime());
  }

  @Test
  @DisplayName("check gives the refused values of the case's mapper with the places sent, and map words them alike")
  void checkNamesThePlacesOfTheCase() {
    final var model = """
      sealed interface Row permits Count, Skip {}
      record Count(String sku, String quantity) implements Row {}
      record Skip(String sku) implements Row {}
      sealed interface Line permits Counted, Skipped {}
      record Counted(String sku, int quantity) implements Line {}
      record Skipped(String sku) implements Line {}
      record Sheet(Line line) {}
      """;
    final var mappers = """
        Mapper<Count, Counted> COUNT = map(Count.class).to(Counted.class);
        Mapper<Skip, Skipped> SKIP = map(Skip.class).to(Skipped.class);
        Mapper<Row, Sheet> SHEET = map(Row.class).to(Sheet.class).set(Sheet::line).from(COUNT, SKIP);
      """;
    final var said = said(
      model,
      mappers,
      "SHEET.check(new Count(\"PEN\", \"three\")) + \" | \" + SHEET.map(new Skip(\"PEN\"))"
    );
    assertEquals(said.generated(), said.runtime());
    assertTrue(said.runtime().contains("quantity"), said.runtime());
    assertTrue(said.runtime().endsWith("Sheet[line=Skipped[sku=PEN]]"), said.runtime());
  }

  @Test
  @DisplayName("the services of the case mappers come along, and with binds them on both paths")
  void servicesComeAlong() {
    final var model = """
      sealed interface Row permits Count, Skip {}
      record Count(String sku) implements Row {}
      record Skip(String sku) implements Row {}
      sealed interface Line permits Counted, Skipped {}
      record Counted(String sku, String label) implements Line {}
      record Skipped(String sku) implements Line {}
      record Sheet(Line line) {}
      final class Labels { String label(final Count count) { return "L-" + count.sku(); } }
      """;
    final var mappers = """
        Mapper<Count, Counted> COUNT = map(Count.class).to(Counted.class).set(Counted::label).fromService(Labels::label);
        Mapper<Skip, Skipped> SKIP = map(Skip.class).to(Skipped.class);
        Mapper<Row, Sheet> SHEET = map(Row.class).to(Sheet.class).set(Sheet::line).from(COUNT, SKIP);
      """;
    ranAlike(
      said(model, mappers, "SHEET.services() + \" \" + SHEET.with(new Labels()).map(new Count(\"PEN\"))"),
      "[class all.Labels] Sheet[line=Counted[sku=PEN, label=L-PEN]]"
    );
  }

  @Test
  @DisplayName("an orElse after the mappers is taken as after from(MAPPER)")
  void orElseAfterTheMappers() {
    ranAlike(
      said(
        EVENTS,
        MESSAGES.replace(
          "from(PLACED, SHIPPED, FAILED)",
          "from(PLACED, SHIPPED, FAILED).orElse(new FailedPayload(\"none\", 0, \"0\", false))"
        ),
        THREE
      ),
      THREE_MADE
    );
  }

  @Test
  @DisplayName(
    "two cases of one simple name in two classes are two places, and the one nobody reads is named with its class"
  )
  void twoCasesOfOneSimpleName() {
    final var model = """
      sealed interface Ev permits H1.Cr, H2.Cr {}
      final class H1 { record Cr(String x) implements Ev {} }
      final class H2 { record Cr(String x, String y) implements Ev {} }
      record AV(String x) {}
      record BV(String y) {}
      record Out(Object v) {}
      """;
    final var mappers = """
        Mapper<H1.Cr, AV> A = map(H1.Cr.class).to(AV.class);
        Mapper<H2.Cr, BV> B = map(H2.Cr.class).to(BV.class);
        Mapper<Ev, Out> OUT = mapStrict(Ev.class).to(Out.class).set(Out::v).from(A, B)/*IGNORING*/;
      """;
    refusedAlike(
      said(model, mappers, "OUT.map(new H2.Cr(\"a\", \"b\"))"),
      "Job.OUT does not use x of H2.Cr: mapStrict(...) uses everything of Ev\n" +
        "\n" +
        "  NOT USED  H2.Cr.x\n" +
        "\n" +
        "  WRITE  .ignoring(H2.Cr::x)\n" +
        "         not used, on purpose\n" +
        "  OR     .set(BV::…).from(H2.Cr::x)\n" +
        "         in B: the property that holds it"
    );
    // The ignoring the refusal offers, written in MESSAGE, runs.
    ranAlike(
      said(model, mappers.replace("/*IGNORING*/", ".ignoring(H2.Cr::x)"), "OUT.map(new H2.Cr(\"a\", \"b\"))"),
      "Out[v=BV[y=b]]"
    );
  }

  @Test
  @DisplayName(
    "a case the generated code cannot name is refused by the processor, saying what helps, and runs on the runtime path"
  )
  void aCaseTheGeneratedCodeCannotName() {
    final var other = ProcessorHarness.source(
      "other.Cases",
      """
      package other;

      import static io.github.eschizoid.telescope.Telescope.map;

      import io.github.eschizoid.telescope.conversion.Mapper;

      public interface Cases {
        Mapper<Hidden, View> HIDDEN = map(Hidden.class).to(View.class);
        Mapper<Shown, View> SHOWN = map(Shown.class).to(View.class);
      }
      """
    );
    final var model = ProcessorHarness.source(
      "other.Ev",
      """
      package other;

      public sealed interface Ev permits Hidden, Shown {}
      record Hidden(String text) implements Ev {}
      """
    );
    final var shown = ProcessorHarness.source(
      "other.Shown",
      "package other;\n\npublic record Shown(String text) implements Ev {}\n"
    );
    final var view = ProcessorHarness.source("other.View", "package other;\n\npublic record View(String text) {}\n");
    final var said = said(
      "record Out(Object v) {}",
      "  Mapper<other.Ev, Out> OUT = map(other.Ev.class).to(Out.class).set(Out::v).from(other.Cases.HIDDEN, other.Cases.SHOWN);",
      "OUT.map(new other.Shown(\"s\"))",
      other,
      model,
      shown,
      view
    );
    assertEquals(
      "error: Job.OUT cannot fill v: Hidden is not public, and the code generated for OUT in all names it\n" +
        "\n" +
        "  WRITE  public\n" +
        "         on Hidden\n" +
        "  OR     OUT in a class of other\n" +
        "         where Hidden can be named",
      said.generated()
    );
    assertEquals("Out[v=View[text=s]]", said.runtime());
  }

  @Test
  @DisplayName("a trace opens the mapper of the case that ran, where two mappers make one class")
  void traceOpensTheCaseThatRan() {
    final var model = """
      sealed interface Ev permits A, B {}
      record A(String text) implements Ev {}
      record B(String text) implements Ev {}
      record View(String text) {}
      record Out(View v) {}
      """;
    final var mappers = """
        Mapper<A, View> AM = map(A.class).to(View.class);
        Mapper<B, View> BM = map(B.class).to(View.class);
        Mapper<Ev, Out> OUT = map(Ev.class).to(Out.class).set(Out::v).from(AM, BM);
      """;
    final var said = said(model, mappers, "OUT.trace(new B(\"b\")).toString()");
    assertEquals(said.generated(), said.runtime());
    assertTrue(said.runtime().contains("B.text"), said.runtime());
    assertFalse(said.runtime().contains("A.text"), said.runtime());
  }

  /** Events whose records are nested in their sealed interface, as they are usually written. */
  private static final String NESTED_EVENTS = """
    sealed interface OrderEvent {
      String id();
      record Placed(String id, String sku) implements OrderEvent {}
      record Shipped(String id, String carrier) implements OrderEvent {}
    }
    sealed interface Payload {
      record PlacedPayload(String sku) implements Payload {}
      record ShippedPayload(String carrier) implements Payload {}
    }
    record Message(String key, Payload payload) {}
    record Batch(List<OrderEvent> messages) {}
    record BatchView(List<Message> messages) {}
    record Envelope(String id, OrderEvent event) {}
    record EnvelopeView(String id, Message event) {}
    record Holder(Envelope env) {}
    record HolderView(EnvelopeView env) {}
    """;

  private static final String NESTED_MESSAGE = """
    Mapper<OrderEvent.Placed, Payload.PlacedPayload> PLACED = map(OrderEvent.Placed.class).to(Payload.PlacedPayload.class);
    Mapper<OrderEvent.Shipped, Payload.ShippedPayload> SHIPPED = map(OrderEvent.Shipped.class).to(Payload.ShippedPayload.class);
    Mapper<OrderEvent, Message> MESSAGE = map(OrderEvent.class).to(Message.class)
      .set(Message::key).from(OrderEvent::id)
      .set(Message::payload).from(PLACED, SHIPPED);
    """;

  /** Chains naming the message mapper, by each, by from(step, MAPPER), and a third above that. */
  private static String users(final String holder) {
    return (
      "  Mapper<Batch, BatchView> BATCH = map(Batch.class).to(BatchView.class).each(BatchView::messages, " +
      holder +
      "MESSAGE);\n" +
      "  Mapper<Envelope, EnvelopeView> ENVELOPE = map(Envelope.class).to(EnvelopeView.class)\n" +
      "    .set(EnvelopeView::event).from(Envelope::event, " +
      holder +
      "MESSAGE);\n" +
      "  Mapper<Holder, HolderView> HOLDER = map(Holder.class).to(HolderView.class)\n" +
      "    .set(HolderView::env).from(Holder::env, ENVELOPE);\n"
    );
  }

  private static final String NESTED_RUN =
    "BATCH.map(new Batch(List.of(new OrderEvent.Placed(\"o-1\", \"PEN\"), new OrderEvent.Shipped(\"o-2\", \"DHL\")))) + \" \" + " +
    "HOLDER.map(new Holder(new Envelope(\"e\", new OrderEvent.Shipped(\"o-2\", \"DHL\"))))";

  private static final String NESTED_MADE =
    "BatchView[messages=[Message[key=o-1, payload=PlacedPayload[sku=PEN]], Message[key=o-2, payload=ShippedPayload[carrier=DHL]]]] " +
    "HolderView[env=EnvelopeView[id=e, event=Message[key=o-2, payload=ShippedPayload[carrier=DHL]]]]";

  @Test
  @DisplayName(
    "chains naming a message mapper over records nested in their sealed interface run on both paths, whichever is read first"
  )
  void chainsNamingAMapperOfNestedCases() {
    // The users read before the message mapper's class.
    ranAlike(
      said(
        NESTED_EVENTS,
        users("Zzz."),
        NESTED_RUN,
        ProcessorHarness.source("all.Zzz", HEAD + "public interface Zzz {\n" + NESTED_MESSAGE + "}\n")
      ),
      NESTED_MADE
    );
    // The message mapper's class read first.
    ranAlike(
      said(
        NESTED_EVENTS,
        NESTED_MESSAGE,
        "Aaa." + NESTED_RUN.replace("HOLDER.map", "Aaa.HOLDER.map"),
        ProcessorHarness.source("all.Aaa", HEAD + "public interface Aaa {\n" + users("Job.") + "}\n")
      ),
      NESTED_MADE
    );
  }

  @Test
  @DisplayName("from(A::x, M1, M2) does not compile, as before")
  void stepsAndMappersStayRefused() {
    final var compiled = ProcessorHarness.compileFully(
      List.of(),
      List.of(),
      sources(
        EVENTS,
        MESSAGES.replace("from(PLACED, SHIPPED, FAILED)", "from(OrderEvent::orderId, PLACED, SHIPPED)"),
        "1"
      )
    );
    assertFalse(compiled.success());
  }
}
