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
 * {@code mapStrict(...)}, on both paths: every property of the source, and of every class it
 * reaches through what the words read, is read by a word or named in an {@code ignoring}, so a
 * property the source gains stops the build where the mapper is compiled with the processor, and
 * its first use where it is not.
 */
class MapStrictTest {

  private static final String HEAD = """
    package all;

    import static io.github.eschizoid.telescope.Telescope.map;
    import static io.github.eschizoid.telescope.Telescope.mapStrict;

    import io.github.eschizoid.telescope.conversion.Mapper;
    import java.math.BigDecimal;
    import java.time.*;
    import java.util.*;

    """;

  /**
   * What the processor reports, or what the run returns, and what the runtime path's run returns.
   */
  private record Said(String generated, String runtime) {}

  /**
   * What each path says of {@code model}, its classes, and {@code mappers}, the body of the
   * interface {@code Job}, whose {@code run()} maps {@code sample} through {@code field}. {@code
   * gained}, where not null, is written in place of each {@code /*G*}{@code /} in the model, and
   * {@code ", null"} in place of each in the sample.
   */
  private static Said said(
    final String model,
    final String mappers,
    final String field,
    final String sample,
    final String gained
  ) {
    final var sources = new JavaFileObject[] {
      ProcessorHarness.source("all.Model", HEAD + (gained == null ? model : model.replace("/*G*/", ", " + gained))),
      ProcessorHarness.source(
        "all.Job",
        HEAD +
          "public interface Job {\n" +
          mappers +
          "\n  static String run() {\n    try {\n      return String.valueOf(" +
          field +
          ".map(" +
          (gained == null ? sample : sample.replace("/*G*/", ", null")) +
          "));\n    } catch (RuntimeException e) {\n      return e.getClass().getSimpleName() + \": \" + e.getMessage();\n" +
          "    }\n  }\n}\n"
      ),
    };
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), sources);
    assertTrue(plain.success(), () -> "compiles without the processor: " + plain.errorMessages());
    final var runtime = ApplyColumns.run(ApplyColumns.loader(plain), "all.Job", "run");
    final var processed = ProcessorHarness.compileFully(List.of(new MapperProcessor()), List.of(), sources);
    final var errors = errors(processed);
    if (!errors.isEmpty()) return new Said("error: " + String.join("\nerror: ", errors), runtime);
    return new Said(ApplyColumns.run(ApplyColumns.loader(processed), "all.Job", "run"), runtime);
  }

  /** The errors of {@code compiled}, their continuation lines as the runtime path writes them. */
  private static List<String> errors(final ProcessorHarness.Compilation compiled) {
    final var errors = new ArrayList<String>();
    for (final var d : compiled.diagnostics()) {
      if (d.getKind() == Diagnostic.Kind.ERROR) errors.add(d.getMessage(Locale.ROOT).replace("\n  ", "\n"));
    }
    return errors;
  }

  /** Asserts both paths ran {@code said}'s mapper and saw {@code expected}. */
  private static void ranAlike(final Said said, final String expected) {
    assertEquals(expected, said.generated());
    assertEquals(expected, said.runtime());
  }

  /** Asserts both paths refused {@code said}'s mapper in the words {@code refusal}. */
  private static void refusedAlike(final Said said, final String refusal) {
    assertEquals("error: " + refusal, said.generated());
    assertEquals("IllegalStateException: " + refusal, said.runtime());
  }

  /** A property a mapper reads by a step, a pair of one name, a named mapper and a fixed value. */
  private static final String BANK_MODEL = """
    record StatementLine(String iban, LocalDate bookingDate, BigDecimal amount, String bankRef, LocalDate valueDate/*G*/) {}
    record JournalEntry(String entryId, LocalDate bookingDate, BigDecimal debit, String account, String source) {}
    record Unused(String note) {}
    final class Books { static String account(final String iban) { return iban.startsWith("DE") ? "1200" : "1210"; } }
    """;

  private static final String BANK = """
      Mapper<StatementLine, JournalEntry> ENTRY = mapStrict(StatementLine.class).to(JournalEntry.class)
        .set(JournalEntry::entryId).from(StatementLine::bankRef)
        .set(JournalEntry::debit).from(StatementLine::amount, BigDecimal::negate)
        .set(JournalEntry::account).from(StatementLine::iban, Books::account)
        .set(JournalEntry::source).to("BANK")
        .ignoring(StatementLine::valueDate);
    """;

  private static final String BANK_LINE =
    "new StatementLine(\"DE89\", LocalDate.of(2026, 12, 23), new BigDecimal(\"12.50\"), \"REF-77\", null/*G*/)";

  @Test
  @DisplayName(
    "a bank line gaining a property stops the mapper on both paths, until a word reads it or ignoring names it"
  )
  void bankLineGainsAProperty() {
    ranAlike(
      said(BANK_MODEL, BANK, "ENTRY", BANK_LINE, null),
      "JournalEntry[entryId=REF-77, bookingDate=2026-12-23, debit=-12.50, account=1200, source=BANK]"
    );
    refusedAlike(
      said(BANK_MODEL, BANK, "ENTRY", BANK_LINE, "String purposeCode"),
      "Job.ENTRY does not use purposeCode: mapStrict(...) uses everything of StatementLine\n" +
        "\n" +
        "  NOT USED  StatementLine.purposeCode\n" +
        "\n" +
        "  WRITE  .ignoring(StatementLine::purposeCode)\n" +
        "         not used, on purpose"
    );
    ranAlike(
      said(
        BANK_MODEL,
        BANK.replace("StatementLine::valueDate", "StatementLine::valueDate, StatementLine::purposeCode"),
        "ENTRY",
        BANK_LINE,
        "String purposeCode"
      ),
      "JournalEntry[entryId=REF-77, bookingDate=2026-12-23, debit=-12.50, account=1200, source=BANK]"
    );
  }

  /**
   * An appointment read through its patient, its room handed to a method, its status to a mapper.
   */
  private static final String CLINIC_MODEL = """
    record Patient(String name, String mrn/*P*/) {}
    record Room(String building, int floor) {}
    enum Status { BOOKED, CANCELLED }
    enum EventStatus { TENTATIVE, CANCELLED }
    record Appointment(String id, Patient patient, Room room, Status status/*G*/) {}
    record CalendarEvent(String uid, String title, String location, EventStatus status) {}
    final class Texts { static String door(final Room room) { return room.building() + ", floor " + room.floor(); } }
    """;

  private static final String CLINIC = """
      Mapper<Status, EventStatus> STATUS = map(Status.class).to(EventStatus.class)
        .set(EventStatus.TENTATIVE).from(Status.BOOKED);

      Mapper<Appointment, CalendarEvent> EVENT = mapStrict(Appointment.class).to(CalendarEvent.class)
        .set(CalendarEvent::uid).from(Appointment::id)
        .set(CalendarEvent::title).from(Appointment::patient, Patient::name)
        .set(CalendarEvent::location).from(Appointment::room, Texts::door)
        .set(CalendarEvent::status).from(Appointment::status, STATUS)
        .ignoring(Patient::mrn);
    """;

  private static final String CLINIC_VISIT =
    "new Appointment(\"A-1\", new Patient(\"Ada\", \"MRN9\"/*P*/), new Room(\"East\", 2), Status.BOOKED/*G*/)";

  private static final String EVENT_SEEN =
    "CalendarEvent[uid=A-1, title=Ada, location=East, floor 2, status=TENTATIVE]";

  @Test
  @DisplayName("an appointment, or the patient it reaches, gaining a property stops the mapper on both paths")
  void appointmentGainsAProperty() {
    ranAlike(said(CLINIC_MODEL, CLINIC, "EVENT", CLINIC_VISIT, null), EVENT_SEEN);
    refusedAlike(
      said(CLINIC_MODEL, CLINIC, "EVENT", CLINIC_VISIT, "String notes"),
      "Job.EVENT does not use notes: mapStrict(...) uses everything of Appointment\n" +
        "\n" +
        "  NOT USED  Appointment.notes\n" +
        "\n" +
        "  WRITE  .ignoring(Appointment::notes)\n" +
        "         not used, on purpose"
    );
    refusedAlike(
      said(
        CLINIC_MODEL.replace("/*P*/", ", String phone"),
        CLINIC,
        "EVENT",
        CLINIC_VISIT.replace("/*P*/", ", null"),
        null
      ),
      "Job.EVENT does not use phone: mapStrict(...) uses everything of Appointment\n" +
        "\n" +
        "  NOT USED  Appointment.patient.phone\n" +
        "\n" +
        "  WRITE  .ignoring(Patient::phone)\n" +
        "         not used, on purpose"
    );
  }

  /** The processor's notes about {@code mapStrict} for the clinic's classes and {@code mappers}. */
  private static List<String> notes(final String mappers) {
    final var compiled = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      ProcessorHarness.source("all.Model", HEAD + CLINIC_MODEL),
      ProcessorHarness.source("all.Job", HEAD + "public interface Job {\n" + mappers + "\n}\n")
    );
    assertTrue(compiled.success(), compiled::errorMessages);
    final var notes = new ArrayList<String>();
    for (final var d : compiled.diagnostics()) {
      if (d.getKind() == Diagnostic.Kind.NOTE && d.getMessage(Locale.ROOT).contains("mapStrict")) {
        notes.add(d.getMessage(Locale.ROOT));
      }
    }
    return notes;
  }

  private static final String ROOM_NOTE =
    "Job.EVENT: mapStrict counts Appointment.room as read, every property below it included, since Texts.door takes it whole";

  @Test
  @DisplayName("the processor notes a property a static method takes whole, which counts every property below it read")
  void staticMethodTakingAPropertyIsNoted() {
    assertEquals(List.of(ROOM_NOTE), notes(CLINIC));
  }

  @Test
  @DisplayName("a lambda handing a property to a static method is noted too, once per property and method")
  void lambdaHandingAPropertyIsNoted() {
    final var lambdas = CLINIC.replace(
      ".set(CalendarEvent::title).from(Appointment::patient, Patient::name)",
      ".set(CalendarEvent::title).from(a -> Texts.door(a.room()) + \" \" + a.patient().name())"
    ).replace("from(Appointment::room, Texts::door)", "from(a -> Texts.door(a.room()))");
    assertEquals(List.of(ROOM_NOTE), notes(lambdas));
    assertEquals(
      List.of(),
      notes(
        CLINIC.replace("from(Appointment::room, Texts::door)", "from(a -> a.room().building())").replace(
          "ignoring(Patient::mrn)",
          "ignoring(Patient::mrn, Room::floor)"
        )
      )
    );
  }

  /** A customer flattened into a row, its contact read through to the address. */
  private static final String EXPORT_MODEL = """
    enum Tier { STANDARD, GOLD }
    record PersonName(String first, String last) {}
    record Address(String city, String zip/*A*/) {}
    record Contact(String email, Address address) {}
    record Customer(String number, PersonName name, Contact contact, Tier tier/*G*/) {}
    record ExportRow(String number, String first, String email, String city, String zip) {}
    """;

  private static final String EXPORT = """
      Mapper<Customer, ExportRow> EXPORT = mapStrict(Customer.class).to(ExportRow.class)
        .set(ExportRow::first).from(Customer::name, PersonName::first)
        .set(ExportRow::email).from(Customer::contact, Contact::email)
        .set(ExportRow::city).from(Customer::contact, Contact::address, Address::city)
        .set(ExportRow::zip).from(Customer::contact, Contact::address, Address::zip)
        .ignoring(PersonName::last, Customer::tier);
    """;

  private static final String CUSTOMER =
    "new Customer(\"C-9\", new PersonName(\"Ada\", \"Lovelace\"), new Contact(\"ada@x.example\"," +
    " new Address(\"Berlin\", \"10115\"/*A*/)), Tier.GOLD/*G*/)";

  @Test
  @DisplayName("a customer, or the address it reaches through its contact, gaining a property stops the export")
  void customerGainsAProperty() {
    ranAlike(
      said(EXPORT_MODEL, EXPORT, "EXPORT", CUSTOMER, null),
      "ExportRow[number=C-9, first=Ada, email=ada@x.example, city=Berlin, zip=10115]"
    );
    refusedAlike(
      said(EXPORT_MODEL, EXPORT, "EXPORT", CUSTOMER, "String phone"),
      "Job.EXPORT does not use phone: mapStrict(...) uses everything of Customer\n" +
        "\n" +
        "  NOT USED  Customer.phone\n" +
        "\n" +
        "  WRITE  .ignoring(Customer::phone)\n" +
        "         not used, on purpose"
    );
    refusedAlike(
      said(
        EXPORT_MODEL.replace("/*A*/", ", String country"),
        EXPORT,
        "EXPORT",
        CUSTOMER.replace("/*A*/", ", null"),
        null
      ),
      "Job.EXPORT does not use country: mapStrict(...) uses everything of Customer\n" +
        "\n" +
        "  NOT USED  Customer.contact.address.country\n" +
        "\n" +
        "  WRITE  .ignoring(Address::country)\n" +
        "         not used, on purpose"
    );
  }

  /** A flat row read into a nested customer by the mappers each nested object is filled from. */
  private static final String IMPORT_MODEL = """
    record CustomerRow(String customerNo, String firstName, String lastName, String city/*G*/) {}
    record PersonName(String first, String last) {}
    record Address(String city) {}
    record Customer(String number, PersonName name, Address address) {}
    """;

  private static final String IMPORT = """
      Mapper<CustomerRow, PersonName> NAME = map(CustomerRow.class).to(PersonName.class)
        .set(PersonName::first).from(CustomerRow::firstName)
        .set(PersonName::last).from(CustomerRow::lastName);

      Mapper<CustomerRow, Address> ADDRESS = map(CustomerRow.class).to(Address.class);

      Mapper<CustomerRow, Customer> IMPORT = mapStrict(CustomerRow.class).to(Customer.class)
        .set(Customer::number).from(CustomerRow::customerNo)
        .set(Customer::name).from(NAME)
        .set(Customer::address).from(ADDRESS);
    """;

  private static final String ROW = "new CustomerRow(\"C-9\", \"Ada\", \"Lovelace\", \"Berlin\"/*G*/)";

  @Test
  @DisplayName("a row gaining a property stops the import, whose nested objects read the row through their own mappers")
  void rowGainsAProperty() {
    ranAlike(
      said(IMPORT_MODEL, IMPORT, "IMPORT", ROW, null),
      "Customer[number=C-9, name=PersonName[first=Ada, last=Lovelace], address=Address[city=Berlin]]"
    );
    refusedAlike(
      said(IMPORT_MODEL, IMPORT, "IMPORT", ROW, "String phone"),
      "Job.IMPORT does not use phone: mapStrict(...) uses everything of CustomerRow\n" +
        "\n" +
        "  NOT USED  CustomerRow.phone\n" +
        "\n" +
        "  WRITE  .ignoring(CustomerRow::phone)\n" +
        "         not used, on purpose"
    );
  }

  /** An event read by a step handing a property to a method, the rest not read on purpose. */
  private static final String EVENTS_MODEL = """
    record PaymentFailed(String orderId, Instant at, int attempt/*G*/) {}
    record FailedPayload(boolean retry) {}
    final class Retries { static boolean retry(final int attempt) { return attempt < 3; } }
    """;

  private static final String EVENTS = """
      Mapper<PaymentFailed, FailedPayload> FAILED = mapStrict(PaymentFailed.class).to(FailedPayload.class)
        .set(FailedPayload::retry).from(PaymentFailed::attempt, Retries::retry)
        .ignoring(PaymentFailed::orderId, PaymentFailed::at);
    """;

  private static final String FAILURE = "new PaymentFailed(\"O1\", Instant.EPOCH, 1/*G*/)";

  @Test
  @DisplayName("a failed payment gaining a property stops the mapper of its payload on both paths")
  void eventGainsAProperty() {
    ranAlike(said(EVENTS_MODEL, EVENTS, "FAILED", FAILURE, null), "FailedPayload[retry=true]");
    refusedAlike(
      said(EVENTS_MODEL, EVENTS, "FAILED", FAILURE, "String gateway"),
      "Job.FAILED does not use gateway: mapStrict(...) uses everything of PaymentFailed\n" +
        "\n" +
        "  NOT USED  PaymentFailed.gateway\n" +
        "\n" +
        "  WRITE  .ignoring(PaymentFailed::gateway)\n" +
        "         not used, on purpose"
    );
  }

  @Test
  @DisplayName("a word handing the whole source to a method reads nothing of it")
  void wholeSourceToAMethodReadsNothing() {
    refusedAlike(
      said(
        EVENTS_MODEL +
          "final class Whole { static boolean retry(final PaymentFailed f) { return f.attempt() < 3; } }\n",
        """
          Mapper<PaymentFailed, FailedPayload> FAILED = mapStrict(PaymentFailed.class).to(FailedPayload.class)
            .set(FailedPayload::retry).from(Whole::retry)
            .ignoring(PaymentFailed::orderId, PaymentFailed::at);
        """,
        "FAILED",
        FAILURE,
        null
      ),
      "Job.FAILED does not use attempt: mapStrict(...) uses everything of PaymentFailed\n" +
        "\n" +
        "  NOT USED  PaymentFailed.attempt\n" +
        "\n" +
        "  WRITE  .ignoring(PaymentFailed::attempt)\n" +
        "         not used, on purpose\n" +
        "\n" +
        "  Whole.retry is handed the whole PaymentFailed, so telescope cannot see what it reads: read those properties, or name them in ignoring(...)"
    );
  }

  @Test
  @DisplayName(
    "a property converted by name into another class is read through, each of its own properties asked about"
  )
  void propertyConvertedByNameIsReadThrough() {
    final var model = """
      record Patient(String name, String mrn) {}
      record Card(String name) {}
      record Visit(String id, Patient patient) {}
      record Entry(String id, Card patient) {}
      """;
    final var refusal =
      "Job.ENTRY does not use mrn: mapStrict(...) uses everything of Visit\n" +
      "\n" +
      "  NOT USED  Visit.patient.mrn\n" +
      "\n" +
      "  WRITE  .ignoring(Patient::mrn)\n" +
      "         not used, on purpose";
    final var visit = "new Visit(\"V1\", new Patient(\"Ada\", \"MRN9\"))";
    refusedAlike(
      said(model, "  Mapper<Visit, Entry> ENTRY = mapStrict(Visit.class).to(Entry.class);\n", "ENTRY", visit, null),
      refusal
    );
    ranAlike(
      said(
        model,
        "  Mapper<Visit, Entry> ENTRY = mapStrict(Visit.class).to(Entry.class).ignoring(Patient::mrn);\n",
        "ENTRY",
        visit,
        null
      ),
      "Entry[id=V1, patient=Card[name=Ada]]"
    );
  }

  @Test
  @DisplayName("the processor sees what a lambda reads; the runtime path, which cannot, checks no property and runs")
  void lambdaReads() {
    final var mappers = """
        Mapper<Appointment, CalendarEvent> EVENT = mapStrict(Appointment.class).to(CalendarEvent.class)
          .set(CalendarEvent::uid).from(Appointment::id)
          .set(CalendarEvent::title).from(a -> a.patient().name() + " (" + a.room().building() + ")")
          .set(CalendarEvent::location).from(a -> Texts.door(a.room()))
          .set(CalendarEvent::status).from(Appointment::status, STATUS)
          .ignoring(Patient::mrn);
      """;
    final var clinic = CLINIC.substring(0, CLINIC.indexOf("Mapper<Appointment")) + mappers;
    final var seen = "CalendarEvent[uid=A-1, title=Ada (East), location=East, floor 2, status=TENTATIVE]";
    ranAlike(said(CLINIC_MODEL, clinic, "EVENT", CLINIC_VISIT, null), seen);
    final var gained = said(
      CLINIC_MODEL.replace("/*P*/", ", String phone"),
      clinic,
      "EVENT",
      CLINIC_VISIT.replace("/*P*/", ", null"),
      null
    );
    assertEquals(
      "error: Job.EVENT does not use phone: mapStrict(...) uses everything of Appointment\n" +
        "\n" +
        "  NOT USED  Appointment.patient.phone\n" +
        "\n" +
        "  WRITE  .ignoring(Patient::phone)\n" +
        "         not used, on purpose",
      gained.generated()
    );
    assertEquals(seen, gained.runtime());
  }

  @Test
  @DisplayName("an ignoring naming what it may not is refused alike on both paths")
  void ignoringRefusals() {
    final var cells = List.of(
      List.of(
        BANK.replace("mapStrict(", "map("),
        "Job.ENTRY cannot write ignoring(...): only mapStrict(...) knows it, a map(...) never asks about fields not used\n" +
          "\n" +
          "  WRITE  mapStrict(...) in place of map(...)\n" +
          "  OR     the chain without ignoring(...)"
      ),
      List.of(
        BANK.replace("StatementLine::valueDate", "StatementLine::valueDate, StatementLine::bankRef"),
        "Job.ENTRY cannot ignore StatementLine.bankRef: set(JournalEntry::entryId) reads it\n" +
          "\n" +
          "  WRITE  take StatementLine::bankRef out of ignoring(...)\n" +
          "  OR     take it out of set(JournalEntry::entryId)"
      ),
      List.of(
        BANK.replace("StatementLine::valueDate", "StatementLine::bookingDate"),
        "Job.ENTRY cannot ignore StatementLine.bookingDate: JournalEntry.bookingDate is filled from it\n" +
          "\n" +
          "  WRITE  take StatementLine::bookingDate out of ignoring(...)"
      ),
      List.of(
        BANK.replace("StatementLine::valueDate", "StatementLine::valueDate, StatementLine::valueDate"),
        "Job.ENTRY cannot ignore StatementLine.valueDate: ignoring(...) names StatementLine::valueDate twice\n" +
          "\n" +
          "  WRITE  one of the two"
      ),
      List.of(
        BANK.replace("StatementLine::valueDate", "StatementLine::valueDate, Books::toString"),
        "Job.ENTRY cannot ignore Books.toString: it is no property of Books\n" +
          "\n" +
          "  WRITE  .ignoring(Books::…)\n" +
          "         a record component or a getter"
      ),
      List.of(
        BANK.replace("StatementLine::valueDate", "StatementLine::valueDate, Unused::note"),
        "Job.ENTRY cannot ignore Unused.note: StatementLine does not reach Unused\n" +
          "\n" +
          "  WRITE  .ignoring(StatementLine::…)\n" +
          "         a property of StatementLine or of a class it holds"
      )
    );
    for (final var cell : cells) refusedAlike(said(BANK_MODEL, cell.get(0), "ENTRY", BANK_LINE, null), cell.get(1));
  }
}
