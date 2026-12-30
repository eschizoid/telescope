package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * A mistake among the steps of a {@code from}, which javac answers with a page of overloads, is one
 * error that says what to write, and the whole of what the compilation reports; steps that fit are
 * left alone.
 */
class StepErrorsTest {

  private static final String HEAD = """
    package s;

    import static io.github.eschizoid.telescope.Telescope.map;

    import io.github.eschizoid.telescope.conversion.Mapper;
    import java.util.*;

    """;

  /** {@link #HEAD} in a package no generated local variable is named after. */
  private static final String SHOP = HEAD.replace("package s;", "package shop;");

  /** The export's classes, and {@code words} after the chain's {@code to(...)}. */
  private static JavaFileObject[] export(final String words) {
    return new JavaFileObject[] {
      ProcessorHarness.source("s.Address", HEAD + "public record Address(String city, String zip) {}\n"),
      ProcessorHarness.source("s.Contact", HEAD + "public record Contact(String email, Address address) {}\n"),
      ProcessorHarness.source(
        "s.Route",
        HEAD + "public record Route(String number, Address billing, Address shipping) {}\n"
      ),
      ProcessorHarness.source(
        "s.Customer",
        HEAD + "public record Customer(String number, Contact contact, Route route, int visits) {}\n"
      ),
      ProcessorHarness.source(
        "s.ExportRow",
        HEAD + "public record ExportRow(String number, String zip, String email) {}\n"
      ),
      ProcessorHarness.source(
        "s.M",
        HEAD +
          "public interface M {\n  Mapper<Customer, ExportRow> EXPORT = map(Customer.class).to(ExportRow.class)\n" +
          "    .set(ExportRow::email).from(Customer::contact, Contact::email)\n    " +
          words +
          ";\n}\n"
      ),
    };
  }

  static Stream<Arguments> mistakes() {
    return Stream.of(
      Arguments.of(
        "a forgotten step, one property leading to it",
        ".set(ExportRow::zip).from(Customer::contact, Address::zip)",
        "M.EXPORT cannot read zip: Address::zip takes an Address, and is handed a Contact\n" +
          "\n" +
          "    .set(ExportRow::zip).from(Customer::contact, Address::zip)\n" +
          "\n" +
          "    Write  .set(ExportRow::zip).from(Customer::contact, Contact::address, Address::zip)"
      ),
      Arguments.of(
        "a forgotten step, two properties leading to it",
        ".set(ExportRow::zip).from(Customer::route, Address::zip)",
        "M.EXPORT cannot read zip: Address::zip takes an Address, and is handed a Route\n" +
          "\n" +
          "    .set(ExportRow::zip).from(Customer::route, Address::zip)\n" +
          "\n" +
          "    Write  .set(ExportRow::zip).from(Customer::route, Route::…, Address::zip)  the property of Route that" +
          " holds an Address: billing or shipping"
      ),
      Arguments.of(
        "a step of the wrong type",
        ".set(ExportRow::zip).from(Customer::contact, Contact::email, Address::zip)",
        "M.EXPORT cannot read zip: Address::zip takes an Address, and is handed a String\n" +
          "\n" +
          "    .set(ExportRow::zip).from(Customer::contact, Contact::email, Address::zip)\n" +
          "\n" +
          "    Write  .set(ExportRow::zip).from(Customer::contact, Contact::email, …, Address::zip)  a step that turns" +
          " a String into an Address"
      ),
      Arguments.of(
        "a first step of the target",
        ".set(ExportRow::zip).from(ExportRow::number)",
        "M.EXPORT cannot read zip: ExportRow::number reads an ExportRow, the class the mapper fills\n" +
          "\n" +
          "    .set(ExportRow::zip).from(ExportRow::number)\n" +
          "\n" +
          "    Write  .set(ExportRow::zip).from(Customer::number)"
      ),
      Arguments.of(
        "a first step that does not take the source",
        ".set(ExportRow::zip).from(Contact::email)",
        "M.EXPORT cannot read zip: Contact::email takes a Contact, and is handed a Customer\n" +
          "\n" +
          "    .set(ExportRow::zip).from(Contact::email)\n" +
          "\n" +
          "    Write  .set(ExportRow::zip).from(Customer::contact, Contact::email)"
      ),
      Arguments.of(
        "a method its class does not have, a property near the name",
        ".set(ExportRow::zip).from(Customer::contakt, Contact::address, Address::zip)",
        "M.EXPORT cannot read Customer::contakt: Customer has no method contakt\n" +
          "\n" +
          "    Customer  number, contact, route, visits\n" +
          "\n" +
          "    Write  .from(Customer::contact, Contact::address, Address::zip)"
      ),
      Arguments.of(
        "a method its class does not have, no property near the name",
        ".set(ExportRow::zip).from(Customer::postcode)",
        "M.EXPORT cannot read Customer::postcode: Customer has no method postcode\n" +
          "\n" +
          "    Customer  number, contact, route, visits\n" +
          "\n" +
          "    Write  Customer::…  one of those"
      ),
      Arguments.of(
        "an orElse the property cannot hold",
        ".set(ExportRow::zip).from(Customer::contact, Contact::address, Address::zip).orElse(5)",
        "M.EXPORT cannot use orElse(5) for zip: it is a String\n" +
          "\n" +
          "    ExportRow.zip  String\n" +
          "    orElse(5)      int\n" +
          "\n" +
          "    Write  .orElse(…)  a String"
      )
    );
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("mistakes")
  @DisplayName("a mistake among the steps is one error, and all the compilation reports")
  void oneError(final String mistake, final String words, final String error) {
    final var compiled = ProcessorHarness.compileFully(List.of(new MapperProcessor()), List.of(), export(words));
    final var reported = compiled
      .diagnostics()
      .stream()
      .filter(d -> d.getKind() == Diagnostic.Kind.ERROR || d.getKind() == Diagnostic.Kind.WARNING)
      .map(d -> d.getMessage(Locale.ROOT).replace("\n  ", "\n"))
      .toList();
    assertEquals(List.of(error), reported, mistake);
  }

  /**
   * A class whose getter reads {@code number}, a record of the day, and {@code words} on the chain.
   */
  private static JavaFileObject[] day(final String words) {
    return new JavaFileObject[] {
      ProcessorHarness.source(
        "s.Order",
        HEAD +
          "public class Order {\n  private String number;\n  public String getNumber() { return number; }\n" +
          "  public void setNumber(String number) { this.number = number; }\n}\n"
      ),
      ProcessorHarness.source("s.ReceiptDay", HEAD + "public record ReceiptDay(String number, String deliverOn) {}\n"),
      ProcessorHarness.source(
        "s.M",
        HEAD +
          "public interface M {\n  Mapper<Order, ReceiptDay> DAY = map(Order.class).to(ReceiptDay.class)\n    " +
          words +
          ";\n}\n"
      ),
    };
  }

  @Test
  @DisplayName("a first step of the target offers the getter of a class as its source, and the line compiles")
  void aFirstStepOfTheTargetOffersTheGetter() {
    final var refused = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      day(".set(ReceiptDay::deliverOn).from(ReceiptDay::number)")
    );
    final var error = refused.errors().getFirst().getMessage(Locale.ROOT);
    assertEquals(
      "M.DAY cannot read deliverOn: ReceiptDay::number reads a ReceiptDay, the class the mapper fills\n" +
        "\n" +
        "    .set(ReceiptDay::deliverOn).from(ReceiptDay::number)\n" +
        "\n" +
        "    Write  .set(ReceiptDay::deliverOn).from(Order::getNumber)",
      error.replace("\n  ", "\n")
    );
    final var offered = error.substring(error.indexOf("Write  ") + "Write  ".length()).strip();
    final var fixed = ProcessorHarness.compileFully(List.of(new MapperProcessor()), List.of(), day(offered));
    assertTrue(fixed.success(), fixed::errorMessages);
  }

  /**
   * The order and its day, a date this time, with {@code UP} reading one, and {@code words} on the
   * chain.
   */
  private static JavaFileObject[] dated(final String words) {
    return new JavaFileObject[] {
      ProcessorHarness.source(
        "s.Order",
        HEAD +
          "public class Order {\n  private String number;\n  public String getNumber() { return number; }\n" +
          "  public void setNumber(String number) { this.number = number; }\n}\n"
      ),
      ProcessorHarness.source(
        "s.ReceiptDay",
        HEAD + "public record ReceiptDay(String number, java.time.LocalDate deliverOn) {}\n"
      ),
      ProcessorHarness.source(
        "s.M",
        HEAD +
          "public interface M {\n  java.util.function.Function<String, java.time.LocalDate> UP =" +
          " java.time.LocalDate::parse;\n  Mapper<Order, ReceiptDay> DAY = map(Order.class).to(ReceiptDay.class)\n    " +
          words +
          ";\n}\n"
      ),
    };
  }

  @Test
  @DisplayName("a Function given as a step is refused as that, and the lambda offered compiles")
  void aFunctionGivenAsAStep() {
    final var refused = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      dated(".set(ReceiptDay::deliverOn).from(Order::getNumber, UP)")
    );
    assertEquals(1, refused.errors().size(), refused::errorMessages);
    final var error = refused.errors().getFirst().getMessage(Locale.ROOT);
    assertEquals(
      "M.DAY cannot read from(Order::getNumber, UP) for deliverOn: UP is a Function, and a step is a method" +
        " reference\n" +
        "\n" +
        "    .set(ReceiptDay::deliverOn).from(Order::getNumber, UP)\n" +
        "\n" +
        "    Write  .set(ReceiptDay::deliverOn).from(o -> UP.apply(o.getNumber()))  one lambda that takes an Order\n" +
        "    or     .set(ReceiptDay::deliverOn).from(Order::getNumber, …)           a method reference in place of UP",
      error.replace("\n  ", "\n")
    );
    final var fixed = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      dated(".set(ReceiptDay::deliverOn).from(o -> UP.apply(o.getNumber()))")
    );
    assertTrue(fixed.success(), fixed::errorMessages);
  }

  /**
   * A mapper of the cart's items whose price a service of {@code pricing} fills, by {@code words}.
   */
  private static JavaFileObject[] priced(final String pricing, final String words) {
    return new JavaFileObject[] {
      ProcessorHarness.source("s.Checkout", HEAD + "public record Checkout(String number) {}\n"),
      ProcessorHarness.source("s.CartItem", HEAD + "public record CartItem(String sku) {}\n"),
      ProcessorHarness.source("s.Item", HEAD + "public record Item(String sku, java.math.BigDecimal price) {}\n"),
      ProcessorHarness.source("s.Pricing", HEAD + "public class Pricing {\n" + pricing + "}\n"),
      ProcessorHarness.source(
        "s.M",
        HEAD +
          "public interface M {\n  Mapper<CartItem, Item> ITEM = map(CartItem.class).to(Item.class)\n    " +
          words +
          ";\n}\n"
      ),
    };
  }

  @Test
  @DisplayName("a method of a service that takes another class than the source is one error naming both")
  void aServiceMethodOfAnotherClass() {
    final var refused = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      priced(
        "  public java.math.BigDecimal margin(Checkout checkout) { return null; }\n",
        ".set(Item::price).fromService(Pricing::margin)"
      )
    );
    assertEquals(1, refused.errors().size(), refused::errorMessages);
    assertEquals(
      "M.ITEM cannot call Pricing::margin for price: it takes a Checkout, and ITEM maps a CartItem\n" +
        "\n" +
        "    .set(Item::price).fromService(Pricing::margin)\n" +
        "\n" +
        "    Write  .set(Item::price).fromService(Pricing::…)  a method of Pricing that takes a CartItem",
      refused.errors().getFirst().getMessage(Locale.ROOT).replace("\n  ", "\n")
    );
    final var right = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      priced(
        "  public java.math.BigDecimal margin(CartItem item) { return null; }\n",
        ".set(Item::price).fromService(Pricing::margin)"
      )
    );
    assertTrue(right.success(), right::errorMessages);
  }

  @Test
  @DisplayName("steps that fit, a static method among them, compile as they did")
  void stepsThatFit() {
    final var compiled = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      export(
        ".set(ExportRow::zip).from(Customer::contact, Contact::address, Address::zip)\n" +
          "    .set(ExportRow::number).from(Customer::number, String::valueOf)"
      )
    );
    assertTrue(compiled.success(), compiled::errorMessages);
  }

  static Stream<Arguments> wildcards() {
    return Stream.of(
      Arguments.of("List<? extends Ad> l", "S::l, List::getFirst, Ad::zipOf"),
      Arguments.of("List<? extends Ad> l", "S::l, List::getFirst, Objects::toString"),
      Arguments.of("Optional<?> o", "S::o, Optional::get, String::valueOf"),
      Arguments.of("Optional<? extends Number> o", "S::o, Optional::get, String::valueOf"),
      Arguments.of("Map.Entry<String, ? extends Ad> e", "S::e, Map.Entry::getValue, Ad::zipOf"),
      Arguments.of("Bg<?> b", "S::b, Bg::getV, Ad::zipOf"),
      Arguments.of("Bg<? extends Named> b", "S::b, Bg::getV, Ad::zipOf"),
      Arguments.of("Bg<?> b", "S::b, Bg::getA, Ad::firstOf"),
      Arguments.of("Bg<?> b", "S::b, Bg::getL, Ad::sizeOf"),
      Arguments.of("Ib<?> i", "S::i, Ib::getV, Ad::zipOf")
    );
  }

  @ParameterizedTest(name = "{1}")
  @MethodSource("wildcards")
  @DisplayName("a step after one whose value has a wildcard among its type arguments compiles as it did")
  void stepsAfterAWildcard(final String component, final String steps) {
    final var compiled = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      ProcessorHarness.source("shop.Named", SHOP + "public interface Named { String zip(); }\n"),
      ProcessorHarness.source(
        "shop.Ad",
        SHOP +
          "public record Ad(String zip) implements Named {\n" +
          "  public static String zipOf(Ad ad) { return ad.zip(); }\n" +
          "  public static String firstOf(Ad[] ads) { return ads[0].zip(); }\n" +
          "  public static String sizeOf(List<? extends Ad> ads) { return String.valueOf(ads.size()); }\n" +
          "}\n"
      ),
      ProcessorHarness.source(
        "shop.Bg",
        SHOP +
          "public class Bg<T extends Ad> {\n" +
          "  public T getV() { return null; }\n" +
          "  public T[] getA() { return null; }\n" +
          "  public List<T> getL() { return List.of(); }\n" +
          "}\n"
      ),
      ProcessorHarness.source(
        "shop.Ib",
        SHOP + "public class Ib<T extends Ad & Named> { public T getV() { return null; } }\n"
      ),
      ProcessorHarness.source("shop.S", SHOP + "public record S(" + component + ") {}\n"),
      ProcessorHarness.source("shop.T", SHOP + "public record T(String v) {}\n"),
      ProcessorHarness.source(
        "shop.M",
        SHOP + "public interface M {\n  Mapper<S, T> R = map(S.class).to(T.class).set(T::v).from(" + steps + ");\n}\n"
      )
    );
    assertTrue(compiled.success(), compiled::errorMessages);
  }

  @Test
  @DisplayName("a class named by one letter takes the article said with the letter")
  void oneLetterClass() {
    final var compiled = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      ProcessorHarness.source("s.Ad", HEAD + "public record Ad(String zip) {}\n"),
      ProcessorHarness.source("s.S", HEAD + "public record S(String name) {}\n"),
      ProcessorHarness.source("s.T", HEAD + "public record T(String v) {}\n"),
      ProcessorHarness.source(
        "s.M",
        HEAD + "public interface M {\n  Mapper<S, T> R = map(S.class).to(T.class).set(T::v).from(Ad::zip);\n}\n"
      )
    );
    assertTrue(
      compiled.errorMessages().toString().contains("takes an Ad, and is handed an S"),
      compiled::errorMessages
    );
  }
}
