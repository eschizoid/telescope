package io.github.eschizoid.telescope.shop;

import static io.github.eschizoid.telescope.shop.MappingGuideTest.fences;
import static io.github.eschizoid.telescope.shop.ReadmeTest.ROOT;
import static io.github.eschizoid.telescope.shop.ReadmeTest.SHOP;
import static io.github.eschizoid.telescope.shop.ReadmeTest.TESTS;
import static io.github.eschizoid.telescope.shop.ReadmeTest.squashed;
import static io.github.eschizoid.telescope.shop.checking.CustomerMappers.CUSTOMER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.eschizoid.telescope.conversion.Checked;
import io.github.eschizoid.telescope.conversion.Problem;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.shop.checking.CartItem;
import io.github.eschizoid.telescope.shop.checking.Catalog;
import io.github.eschizoid.telescope.shop.checking.Checkout;
import io.github.eschizoid.telescope.shop.checking.CheckoutMappers;
import io.github.eschizoid.telescope.shop.checking.Checkouts;
import io.github.eschizoid.telescope.shop.checking.Customer;
import io.github.eschizoid.telescope.shop.checking.CustomerFile;
import io.github.eschizoid.telescope.shop.checking.CustomerRow;
import io.github.eschizoid.telescope.shop.checking.Orders;
import io.github.eschizoid.telescope.shop.checking.Sheet;
import io.github.eschizoid.telescope.shop.checking.SheetLine;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * docs/checking.md held to the shop: every Java block is code the shop compiles, and each output is
 * what that code gives.
 */
class CheckingGuideTest {

  private static final Path CHECKING = SHOP.resolve("checking");

  private static String page() throws IOException {
    return Files.readString(ROOT.resolve("docs/checking.md"));
  }

  private static String flat(final String text) {
    return text.replaceAll("\\s+", " ").strip();
  }

  private static final List<CustomerRow> ROWS = List.of(
    new CustomerRow("C-1", "Ada", "DE", "1815-12-10", "1500.00"),
    new CustomerRow("C-2", "Bob", "Germany", "31.02.1990", "1.500,00"),
    new CustomerRow("C-3", "Cy", "US", "tomorrow", "200")
  );

  @Test
  @DisplayName("every Java block of the checking guide is code the shop or this test compiles, in order")
  void everyJavaBlockIsCompiled() throws IOException {
    final var sources = new ArrayList<String>();
    for (final var dir : List.of(CHECKING, TESTS)) {
      try (Stream<Path> files = Files.list(dir)) {
        for (final var file : files.filter(Files::isRegularFile).sorted().toList()) {
          sources.add(squashed(Files.readString(file)));
        }
      }
    }
    final var blocks = fences(page(), "java");
    assertThat(blocks).hasSize(3);
    for (final var block : blocks) {
      for (final var part : block.split("\n\\s*\n")) {
        final var code = squashed(part);
        assertThat(sources)
          .as("no source of the shop holds:\n%s", part)
          .anyMatch(source -> source.contains(code));
      }
    }
  }

  @Test
  @DisplayName("the file of rows accepts Ada and tells the clerk every cell of Bob's and Cy's, as the guide shows")
  void theFileOfRows() throws IOException {
    final var file = new CustomerFile();
    file.read(ROWS);
    assertThat(file.accepted()).extracting(Customer::name).containsExactly("Ada");
    final var shown = fences(page(), "text").getFirst().lines().toList();
    final var cells = new ArrayList<String>();
    final var report = new ArrayList<String>();
    for (final var line : shown) {
      final var at = line.lastIndexOf("row ");
      cells.add(flat(line.substring(0, at)));
      report.add(flat(line.substring(at)));
    }
    assertThat(cells).containsExactly(
      "number name country birthDate creditLimit",
      "C-1 Ada DE 1815-12-10 1500.00",
      "C-2 Bob Germany 31.02.1990 1.500,00",
      "C-3 Cy US tomorrow 200"
    );
    assertThat(report).containsExactlyElementsOf(file.report().lines().stream().map(CheckingGuideTest::flat).toList());
  }

  @Test
  @DisplayName("the request answers the 422 the guide shows, every value in the order map meets it")
  void theRequest() throws IOException {
    final var orders = new Orders();
    final var checkouts = new Checkouts(orders, CheckoutMappers.ORDER.with(new Catalog()));
    final var checkout = new Checkout(
      "next friday",
      List.of(new CartItem("BAG-04", 1), new CartItem("BAG-99", 2), new CartItem("CUP-00", 1))
    );
    final var refused = (RefusedValueException) catchThrowable(() -> checkouts.place(checkout));
    assertThat(orders.saved()).isEmpty();
    // The body both starters write for a refusal, which their own tests hold: the message as the
    // detail, and each problem as its field and reason.
    final var errors = new ArrayList<String>();
    for (final var problem : refused.problems()) {
      errors.add("{\"field\": \"" + problem.field() + "\", \"reason\": \"" + problem.reason() + "\"}");
    }
    assertThat(refused.getField()).isNull();
    // A line sent with no quantity is refused too, an int holding nothing.
    final var noQuantity = (RefusedValueException) catchThrowable(() ->
      checkouts.place(new Checkout("2026-12-28", List.of(new CartItem("BAG-04", null))))
    );
    assertThat(noQuantity.problems()).containsExactly(new Problem("items[0].quantity", "a value is needed here"));
    assertThat(flat(page())).contains(
      "A line sent with no `quantity` is refused too, since an `int` cannot hold nothing, with the reason `a value is needed here`."
    );
    final var shown = fences(page(), "text").get(1);
    assertThat(flat(shown)).isEqualTo(
      flat(
        "POST /orders {\"deliverOn\": \"next friday\", \"items\": [{\"sku\": \"BAG-04\", \"quantity\": 1}," +
          " {\"sku\": \"BAG-99\", \"quantity\": 2}, {\"sku\": \"CUP-00\", \"quantity\": 1}]} 422 {\"detail\": \"" +
          refused.getMessage() +
          "\", \"errors\": [" +
          String.join(", ", errors) +
          "]}"
      )
    );
  }

  @Test
  @DisplayName("checkEach names each place after its row's position, and a list inside an object after its own")
  void manyAtOnce() throws IOException {
    final var rows = ROWS;
    final var checked = CUSTOMER.checkEach(rows);
    final var fields = ((Checked.Refused<List<Customer>>) checked).problems().stream().map(Problem::field).toList();
    assertThat(fields).containsExactly("[1].country", "[1].creditLimit", "[1].birthDate", "[2].birthDate");
    assertThat(flat(page())).contains(
      "refused with `[1].country`, `[1].creditLimit`, `[1].birthDate` and `[2].birthDate`"
    );
    assertThatThrownBy(() -> {
      final List<Customer> customers = CUSTOMER.checkEach(rows).orElseThrow();
      assertThat(customers).isEmpty();
    })
      .isInstanceOf(RefusedValueException.class)
      .hasMessage("4 values were refused: [1].country, [1].creditLimit, [1].birthDate, [2].birthDate");
    assertThat(CUSTOMER.checkEach(ROWS.subList(0, 1)).orElseThrow()).extracting(Customer::name).containsExactly("Ada");

    final var sheet = new Sheet(
      List.of(new SheetLine("BAG-04", "3"), new SheetLine("PEN-01", "12"), new SheetLine("CUP-00", "three"))
    );
    assertThat(CheckoutMappers.STOCK.check(sheet)).isEqualTo(
      new Checked.Refused<>(List.of(new Problem("lines[2].quantity", "not a number")))
    );
    assertThat(flat(page())).contains("the quantity `three` is refused with `lines[2].quantity`");
  }

  private static Throwable catchThrowable(final Runnable run) {
    try {
      run.run();
    } catch (final RuntimeException thrown) {
      return thrown;
    }
    throw new AssertionError("nothing was thrown");
  }
}
