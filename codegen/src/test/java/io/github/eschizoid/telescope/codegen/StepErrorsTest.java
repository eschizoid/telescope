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
 * A mistake among the steps of a {@code from}, which javac answers with a page of overloads, is
 * one error that says what to write, and the whole of what the compilation reports; steps that fit
 * are left alone.
 */
class StepErrorsTest {

  private static final String HEAD = """
    package s;

    import static io.github.eschizoid.telescope.Telescope.map;

    import io.github.eschizoid.telescope.conversion.Mapper;
    import java.util.*;

    """;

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
      ProcessorHarness.source("s.ExportRow", HEAD + "public record ExportRow(String number, String zip, String email) {}\n"),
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
        "M.EXPORT: Address::zip does not take what Customer::contact gives, a Contact\n" +
          "  Write from(Customer::contact, Contact::address, Address::zip)"
      ),
      Arguments.of(
        "a forgotten step, two properties leading to it",
        ".set(ExportRow::zip).from(Customer::route, Address::zip)",
        "M.EXPORT: Address::zip does not take what Customer::route gives, a Route\n" +
          "  Address::zip takes an Address, which Route holds as billing and shipping: write the step for the one you" +
          " mean before it"
      ),
      Arguments.of(
        "a step of the wrong type",
        ".set(ExportRow::zip).from(Customer::contact, Contact::email, Address::zip)",
        "M.EXPORT: Address::zip does not take what Contact::email gives, a String\n" +
          "  Address::zip takes an Address: write the step that turns a String into one before it"
      ),
      Arguments.of(
        "a first step of the target",
        ".set(ExportRow::zip).from(ExportRow::number)",
        "M.EXPORT: from(ExportRow::number) reads ExportRow, the class the mapper fills; a from reads Customer\n" +
          "  Write from(Customer::number)"
      ),
      Arguments.of(
        "a first step that does not take the source",
        ".set(ExportRow::zip).from(Contact::email)",
        "M.EXPORT: Contact::email does not take what the mapper reads, a Customer\n" +
          "  Write from(Customer::contact, Contact::email)"
      ),
      Arguments.of(
        "a method its class does not have, a property near the name",
        ".set(ExportRow::zip).from(Customer::contakt, Contact::address, Address::zip)",
        "M.EXPORT: Customer has no method contakt, which Customer::contakt names\n" +
          "  Write from(Customer::contact, Contact::address, Address::zip)"
      ),
      Arguments.of(
        "a method its class does not have, no property near the name",
        ".set(ExportRow::zip).from(Customer::postcode)",
        "M.EXPORT: Customer has no method postcode, which Customer::postcode names\n" +
          "  Name one of its properties: number, contact, route, visits"
      ),
      Arguments.of(
        "an orElse the property cannot hold",
        ".set(ExportRow::zip).from(Customer::contact, Contact::address, Address::zip).orElse(5)",
        "M.EXPORT: orElse(5) gives an int, which the zip property, a String, cannot hold\n  Give orElse a String"
      )
    );
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("mistakes")
  @DisplayName("a mistake among the steps is one error, and all the compilation reports")
  void oneError(final String mistake, final String words, final String error) {
    final var compiled = ProcessorHarness.compileFully(List.of(new BridgeProcessor()), List.of(), export(words));
    final var reported = compiled
      .diagnostics()
      .stream()
      .filter(d -> d.getKind() == Diagnostic.Kind.ERROR || d.getKind() == Diagnostic.Kind.WARNING)
      .map(d -> d.getMessage(Locale.ROOT).replace("\n    ", "\n  "))
      .toList();
    assertEquals(List.of(error), reported, mistake);
  }

  @Test
  @DisplayName("steps that fit, a static method among them, compile as they did")
  void stepsThatFit() {
    final var compiled = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of(),
      export(
        ".set(ExportRow::zip).from(Customer::contact, Contact::address, Address::zip)\n" +
          "    .set(ExportRow::number).from(Customer::number, String::valueOf)"
      )
    );
    assertTrue(compiled.success(), compiled::errorMessages);
  }
}
