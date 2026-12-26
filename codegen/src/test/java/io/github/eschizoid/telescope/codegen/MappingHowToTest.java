package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Every line of {@code docs/mapping.md}'s "how do I…" table, compiled with the processor and
 * without it, each run on both paths and held to one answer; and a renamed property of a type no
 * built-in conversion reaches, refused in the same words by both.
 */
class MappingHowToTest {

  private static final String HEAD = """
    package howto;

    import static io.github.eschizoid.telescope.Telescope.map;
    import static io.github.eschizoid.telescope.Telescope.mapStrict;

    import io.github.eschizoid.telescope.conversion.Mapper;
    import java.time.LocalDate;
    import java.util.*;

    """;

  private static JavaFileObject source(final String name, final String text) {
    return ProcessorHarness.source("howto." + name, HEAD + text);
  }

  private static JavaFileObject[] model() {
    return new JavaFileObject[] {
      source(
        "CustomerRow",
        "public record CustomerRow(String firstName, String lastName, String mobile, String home, List<String> tags," +
          " String countryCode, String city, Integer visits, String note) {}\n"
      ),
      source("Country", "public enum Country { DE, ES }\n"),
      source("PersonName", "public record PersonName(String first, String last) {}\n"),
      source("Address", "public record Address(String city, Country country) {}\n"),
      source("Contact", "public record Contact(String phone) {}\n"),
      source(
        "Customer",
        "public record Customer(PersonName name, String greeting, Contact contact, List<String> tags, Address" +
          " address, long visits) {}\n"
      ),
      source("ExportRow", "public record ExportRow(String fullName, String city) {}\n"),
      source(
        "Texts",
        """
        public final class Texts {
          private Texts() {}
          public static String full(PersonName name) { return name.first() + " " + name.last(); }
          public static String run() {
            final var row = new CustomerRow("Ada", "Lovelace", null, "555", List.of("poetry", "math"), "DE", "Berlin", 3, "met at a fair");
            final var customer = Mappers.CUSTOMER.map(row);
            return customer + " " + Mappers.EXPORT.map(customer);
          }
        }
        """
      ),
      source(
        "Mappers",
        """
        public interface Mappers {
          Mapper<CustomerRow, PersonName> NAME = map(CustomerRow.class).to(PersonName.class)
            .set(PersonName::first).from(CustomerRow::firstName)
            .set(PersonName::last).from(CustomerRow::lastName);

          Mapper<CustomerRow, Address> ADDRESS = map(CustomerRow.class).to(Address.class)
            .set(Address::country).from(CustomerRow::countryCode);

          Mapper<CustomerRow, Contact> CONTACT = map(CustomerRow.class).to(Contact.class)
            .set(Contact::phone).from(r -> r.mobile() != null ? r.mobile() : r.home());

          Mapper<CustomerRow, Customer> CUSTOMER = mapStrict(CustomerRow.class).to(Customer.class)
            .set(Customer::name).from(NAME)
            .set(Customer::greeting).from(r -> "Dear " + r.firstName() + " " + r.lastName())
            .set(Customer::contact).from(CONTACT)
            .set(Customer::tags).from(r -> r.tags().stream().sorted().toList())
            .set(Customer::address).from(ADDRESS)
            .ignoring(CustomerRow::note);

          Mapper<Customer, ExportRow> EXPORT = map(Customer.class).to(ExportRow.class)
            .set(ExportRow::fullName).from(Customer::name, Texts::full)
            .set(ExportRow::city).from(Customer::address, Address::city);
        }
        """
      ),
    };
  }

  private static ApplyColumns columns;

  @BeforeAll
  static void compile() {
    columns = new ApplyColumns(model());
  }

  @Test
  @DisplayName("every line of the guide's table runs, with the same answer on both paths")
  void table() {
    for (final var pair : List.of(
      "Mappers_NAME",
      "Mappers_ADDRESS",
      "Mappers_CONTACT",
      "Mappers_CUSTOMER",
      "Mappers_EXPORT"
    )) {
      assertTrue(
        columns.processed.generated().containsKey("howto." + pair),
        () -> pair + " in " + columns.processed.generated().keySet()
      );
    }
    final var expected =
      "Customer[name=PersonName[first=Ada, last=Lovelace], greeting=Dear Ada Lovelace, contact=Contact[phone=555]," +
      " tags=[math, poetry], address=Address[city=Berlin, country=DE], visits=3]" +
      " ExportRow[fullName=Ada Lovelace, city=Berlin]";
    assertEquals(expected, ApplyColumns.run(columns.runtime, "howto.Texts", "run"));
    assertEquals(expected, ApplyColumns.run(columns.generated, "howto.Texts", "run"));
    // from(NAME) calls the code generated for NAME directly, as from(step, MAPPER) does.
    assertTrue(columns.processed.generated().get("howto.Mappers_CUSTOMER").contains("Mappers_NAME.forward("), () ->
      columns.processed.generated().get("howto.Mappers_CUSTOMER")
    );
  }

  private static JavaFileObject[] badges() {
    return new JavaFileObject[] {
      source("Member", "public record Member(String name) {}\n"),
      source("Badge", "public record Badge(String title) {}\n"),
      source("Card", "public record Card(Badge badge) {}\n"),
      source("Titles", "public final class Titles { public String of(Member m) { return \"Dr \" + m.name(); } }\n"),
      source(
        "Cards",
        """
        public interface Cards {
          Mapper<Member, Badge> BADGE = map(Member.class).to(Badge.class)
            .set(Badge::title).fromService(Titles::of);

          Mapper<Member, Card> CARD = map(Member.class).to(Card.class)
            .set(Card::badge).from(BADGE);

          static String run() {
            final var member = new Member("Ada");
            String unbound;
            try {
              CARD.map(member);
              unbound = "ran";
            } catch (RuntimeException e) {
              unbound = "refused";
            }
            return unbound + " " + CARD.with(new Titles()).map(member);
          }
        }
        """
      ),
    };
  }

  @Test
  @DisplayName("from(MAPPER) brings the beans the mapper asks, on both paths")
  void wholeSourceServices() {
    final var services = new ApplyColumns(badges());
    assertTrue(services.processed.generated().containsKey("howto.Cards_CARD"));
    assertEquals("refused Card[badge=Badge[title=Dr Ada]]", ApplyColumns.run(services.runtime, "howto.Cards", "run"));
    assertEquals("refused Card[badge=Badge[title=Dr Ada]]", ApplyColumns.run(services.generated, "howto.Cards", "run"));
  }

  private static JavaFileObject[] birthday() {
    return new JavaFileObject[] {
      source("Row", "public record Row(String born) {}\n"),
      source("Person", "public record Person(LocalDate birthDate) {}\n"),
      source(
        "Birthdays",
        """
        public interface Birthdays {
          Mapper<Row, Person> PERSON = map(Row.class).to(Person.class)
            .set(Person::birthDate).from(Row::born);

          static String refusal() {
            try {
              PERSON.explain();
              return "none";
            } catch (RuntimeException e) {
              return e.getMessage();
            }
          }
        }
        """
      ),
    };
  }

  @Test
  @DisplayName("a renamed property no built-in conversion reaches is refused, with the step to add, on both paths")
  void unconverted() {
    final var processed = ProcessorHarness.compileFully(List.of(new BridgeProcessor()), List.of(), birthday());
    assertFalse(processed.success());
    final var errors = processed
      .diagnostics()
      .stream()
      .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
      .map(d -> d.getMessage(null).replace("\n  ", "\n"))
      .toList();
    final var birthDate =
      "Birthdays.PERSON cannot fill birthDate: Row::born gives a String, and birthDate is a LocalDate\n" +
      "\n" +
      "    .set(Person::birthDate).from(Row::born)\n" +
      "\n" +
      "    Write  .set(Person::birthDate).from(Row::born, LocalDate::parse)  parses it";
    assertEquals(List.of(birthDate), errors);
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), birthday());
    assertTrue(plain.success(), () -> "compiles without the processor: " + plain.errorMessages());
    assertEquals(birthDate, ApplyColumns.run(ApplyColumns.loader(plain), "howto.Birthdays", "refusal"));
  }

  @Test
  @DisplayName("the anonymizer whose Customer gains a phone is refused in the words the guide quotes, on both paths")
  void anonymizerGainsAProperty() throws IOException {
    var root = Path.of(System.getProperty("user.dir"));
    if (!Files.isDirectory(root.resolve("docs"))) root = root.getParent();
    final var guide = Files.readString(root.resolve("docs/mapping.md")).replace("\n", " ");
    final var start = guide.indexOf("`CustomerMappers.PARTNER ");
    assertTrue(start >= 0, "the guide quotes the anonymizer's refusal");
    final var quoted = guide.substring(start + 1, guide.indexOf('`', start + 1));
    final var sources = new JavaFileObject[] {
      source("Country", "public enum Country { DE, ES }\n"),
      source(
        "Customer",
        "public record Customer(String number, String name, Country country, String email, LocalDate birthDate," +
          " String phone) {}\n"
      ),
      source("PartnerCustomer", "public record PartnerCustomer(String number, String name, Country country) {}\n"),
      source(
        "CustomerMappers",
        """
        public interface CustomerMappers {
          Mapper<Customer, PartnerCustomer> PARTNER = mapStrict(Customer.class).to(PartnerCustomer.class)
            .set(PartnerCustomer::name).to("***")
            .ignoring(Customer::name, Customer::email, Customer::birthDate);

          static String refusal() {
            try {
              PARTNER.explain();
              return "none";
            } catch (RuntimeException e) {
              return e.getMessage();
            }
          }
        }
        """
      ),
    };
    final var processed = ProcessorHarness.compileFully(List.of(new BridgeProcessor()), List.of(), sources);
    assertEquals(
      List.of(quoted),
      processed
        .diagnostics()
        .stream()
        .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
        .map(d -> d.getMessage(null).lines().findFirst().orElse(""))
        .toList()
    );
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), sources);
    assertTrue(plain.success(), () -> "compiles without the processor: " + plain.errorMessages());
    assertEquals(
      quoted,
      ApplyColumns.run(ApplyColumns.loader(plain), "howto.CustomerMappers", "refusal").lines().findFirst().orElse("")
    );
  }

  private static JavaFileObject[] events(final String words) {
    return new JavaFileObject[] {
      source("Event", "public sealed interface Event permits Placed, Shipped { String id(); int count(); }\n"),
      source("Placed", "public record Placed(String id, int count) implements Event {}\n"),
      source("Shipped", "public record Shipped(String id) implements Event { public int count() { return 0; } }\n"),
      source("Message", "public record Message(String id, int count) {}\n"),
      source(
        "Messages",
        """
        public interface Messages {
          Mapper<Event, Message> MESSAGE = map(Event.class).to(Message.class)%s;

          static String run() {
            try {
              return MESSAGE.map(new Placed("p1", 2)) + " " + MESSAGE.map(new Shipped("s1"));
            } catch (RuntimeException e) {
              return e.getMessage();
            }
          }
        }
        """.formatted(words)
      ),
    };
  }

  @Test
  @DisplayName(
    "a sealed source into one record names the words to write, then reads through the interface, on both paths"
  )
  void sealedSourceIntoOneRecord() {
    final var refusal = """
      Messages.MESSAGE cannot fill id and count: Event is an interface, whose properties are not matched by name

          Write  .set(Message::id).from(Event::id)
          and    .set(Message::count).from(Event::count)""";
    final var bare = ProcessorHarness.compileFully(List.of(new BridgeProcessor()), List.of(), events(""));
    assertFalse(bare.success());
    assertTrue(
      bare
        .errors()
        .stream()
        .anyMatch(d -> d.getMessage(null).replace("\n  ", "\n").equals(refusal)),
      bare.errorMessages()
    );
    final var bareRuntime = ProcessorHarness.compileFully(List.of(), List.of(), events(""));
    assertEquals(refusal, ApplyColumns.run(ApplyColumns.loader(bareRuntime), "howto.Messages", "run"));

    final var words = ".set(Message::id).from(Event::id).set(Message::count).from(Event::count)";
    final var processed = ProcessorHarness.compileFully(List.of(new BridgeProcessor()), List.of(), events(words));
    assertTrue(processed.success(), processed.errorMessages());
    assertTrue(processed.generated().containsKey("howto.Messages_MESSAGE"));
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), events(words));
    final var expected = "Message[id=p1, count=2] Message[id=s1, count=0]";
    assertEquals(expected, ApplyColumns.run(ApplyColumns.loader(processed), "howto.Messages", "run"));
    assertEquals(expected, ApplyColumns.run(ApplyColumns.loader(plain), "howto.Messages", "run"));
  }

  private static JavaFileObject[] receipts(final String shop) {
    return new JavaFileObject[] {
      source("Item", "public record Item(String sku, int quantity) {}\n"),
      source("Line", "public record Line(String sku, int quantity) {}\n"),
      source("Order", "public record Order(List<Item> items) {}\n"),
      source("Receipt", "public record Receipt(List<Line> items) {}\n"),
      source(
        "Warehouse",
        "public interface Warehouse {\n  Mapper<Item, Line> LINE = map(Item.class).to(Line.class)" +
          ".set(Line::sku).from(Item::sku, String::strip);\n}\n"
      ),
      source(
        "Returns",
        "public interface Returns {\n  Mapper<Item, Line> LINE = map(Item.class).to(Line.class)" +
          ".set(Line::quantity).to(0);\n}\n"
      ),
      source("Shop", "public interface Shop {\n" + shop + "\n}\n"),
    };
  }

  @Test
  @DisplayName(
    "items another mapper maps too offer every named mapper, and a mapper by name the build takes as written"
  )
  void everyMapperOfThePair() {
    final var refused = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of(),
      receipts("  Mapper<Order, Receipt> RECEIPT = map(Order.class).to(Receipt.class);")
    );
    assertEquals(
      List.of(
        """
        Shop.RECEIPT cannot choose how to fill items: Warehouse.LINE and Returns.LINE also map Item to Line, and \
        RECEIPT does not name them

            Order.items    List<Item>
            Receipt.items  List<Line>

            Write  .each(Receipt::items, Warehouse.LINE)                     through Warehouse.LINE
            or     .each(Receipt::items, Returns.LINE)                       through Returns.LINE
            or     .each(Receipt::items, LINE)                               a second mapper that only matches names
            with   Mapper<Item, Line> LINE = map(Item.class).to(Line.class)"""
      ),
      refused
        .diagnostics()
        .stream()
        .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
        .map(d -> d.getMessage(null).replace("\n  ", "\n"))
        .toList()
    );
    // The two lines the refusal offers last, typed as shown.
    final var shop = """
      Mapper<Item, Line> LINE = map(Item.class).to(Line.class);

      Mapper<Order, Receipt> RECEIPT = map(Order.class).to(Receipt.class)
        .each(Receipt::items, LINE);

      static String run() {
        return RECEIPT.map(new Order(List.of(new Item(" a1 ", 2)))).toString();
      }""";
    final var taken = new ApplyColumns(receipts(shop));
    assertTrue(
      taken.processed.generated().containsKey("howto.Shop_RECEIPT"),
      () -> "" + taken.processed.generated().keySet()
    );
    final var expected = "Receipt[items=[Line[sku= a1 , quantity=2]]]";
    assertEquals(expected, ApplyColumns.run(taken.runtime, "howto.Shop", "run"));
    assertEquals(expected, ApplyColumns.run(taken.generated, "howto.Shop", "run"));
  }
}
