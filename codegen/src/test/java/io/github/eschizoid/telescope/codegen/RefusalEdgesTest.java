package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The edges of a refused value's sentence, on the generated and the runtime path: a service handed
 * the whole object that refuses naming no field has refused the whole, a {@code fromMap} mapper's
 * {@code check} answers its refusal, {@code trace} gives every refused value a row, and a detail is
 * one line.
 */
class RefusalEdgesTest {

  private static final String MODEL = """
    re.LineIn
    public record LineIn(String sku, String quantity) {}
    re.LineOut
    public record LineOut(String sku, int quantity, java.math.BigDecimal price) {}
    re.Ord
    public record Ord(java.util.List<LineIn> lines, java.util.Map<String, String> counts, String coupon) {}
    re.OrdOut
    public record OrdOut(java.util.List<LineOut> lines, java.util.Map<String, Integer> counts, java.math.BigDecimal price) {}
    re.Pricing
    import io.github.eschizoid.telescope.conversion.RefusedValueException;
    public class Pricing {
      public java.math.BigDecimal price(final Ord order) {
        switch (order.coupon()) {
          case "WHOLE" -> throw new RefusedValueException("the order cannot be priced");
          case "FIELD" -> throw new RefusedValueException("coupon", "no coupon of that name");
          case "LINES" -> throw new RefusedValueException("coupon", "no coupon of that name\\nask for a new one");
          default -> { return java.math.BigDecimal.TEN; }
        }
      }
      public java.math.BigDecimal line(final LineIn line) {
        if (line.sku().equals("GONE")) throw new RefusedValueException("this line cannot be priced");
        return java.math.BigDecimal.ONE;
      }
    }
    re.Person
    public record Person(String name, int age) {}
    re.Seat
    public class Seat {
      private Long id; private String plan;
      public Seat() {}
      public Seat(final Long id, final String plan) { this.id = id; this.plan = plan; }
      public Long getId() { return id; } public void setId(final Long v) { id = v; }
      public String getPlan() { return plan; } public void setPlan(final String v) { plan = v; }
    }
    re.Account
    public class Account {
      private String plan; private java.util.List<Seat> seats = new java.util.ArrayList<>();
      public String getPlan() { return plan; } public void setPlan(final String v) { plan = v; }
      public java.util.List<Seat> getSeats() { return seats; } public void setSeats(final java.util.List<Seat> v) { seats = v; }
    }
    re.SeatChange
    public record SeatChange(Long id, String plan) {}
    re.AccountChange
    public record AccountChange(String plan, java.util.List<SeatChange> seats) {}
    re.Plans
    import io.github.eschizoid.telescope.conversion.RefusedValueException;
    public class Plans {
      public String plan(final AccountChange change) {
        if (change.plan().equals("gold")) throw new RefusedValueException("no plan fits this account");
        if (change.plan().equals("named")) throw new RefusedValueException("plan", "not a plan we sell");
        return change.plan();
      }
      public String seat(final SeatChange change) {
        if (change.plan().equals("gold")) throw new RefusedValueException("this seat cannot be planned");
        return change.plan();
      }
    }
    re.Mappers
    import static io.github.eschizoid.telescope.Telescope.apply;
    import static io.github.eschizoid.telescope.Telescope.map;
    import io.github.eschizoid.telescope.conversion.*;
    public interface Mappers {
      Mapper<LineIn, LineOut> LINE = map(LineIn.class).to(LineOut.class).set(LineOut::price).fromService(Pricing::line);
      Mapper<Ord, OrdOut> ORDER = map(Ord.class).to(OrdOut.class).each(OrdOut::lines, LINE).set(OrdOut::price).fromService(Pricing::price);
      Updater<SeatChange, Seat> SEAT = apply(SeatChange.class).to(Seat.class).matching(Seat::getId)
        .set(Seat::getPlan).fromService(Plans::seat).ignoring(SeatChange::plan);
      Updater<AccountChange, Account> ACCOUNT = apply(AccountChange.class).to(Account.class).each(Account::getSeats, SEAT)
        .set(Account::getPlan).fromService(Plans::plan).ignoring(AccountChange::plan);
    }
    re.Run
    import static io.github.eschizoid.telescope.mapping.MapExtractStep.required;
    import io.github.eschizoid.telescope.Telescope;
    import io.github.eschizoid.telescope.conversion.*;
    import java.util.*;
    public final class Run {
      static final Mapper<Ord, OrdOut> ORDER = Mappers.ORDER.with(new Pricing());
      static final Updater<AccountChange, Account> ACCOUNT = Mappers.ACCOUNT.with(new Plans());
      static String said(final Runnable run) {
        try {
          run.run();
          return "accepted";
        } catch (RefusedValueException e) {
          return e.getDetail() + " | " + e.getMessage().replace("\\n", "/") + " | " + e.problems();
        } catch (RuntimeException e) {
          return e.getClass().getSimpleName() + ": " + e.getMessage();
        }
      }
      static Ord ord(final String coupon, final LineIn... lines) {
        return new Ord(List.of(lines), Map.of(), coupon);
      }
      static void change(final AccountChange sent) {
        final var account = new Account();
        account.getSeats().add(new Seat(1L, "basic"));
        account.getSeats().add(new Seat(2L, "basic"));
        ACCOUNT.update(account, sent);
      }
      public static String whole() {
        final var ok = new LineIn("CUP-1", "1");
        return String.join("\\n",
          said(() -> ORDER.map(ord("WHOLE", ok))),
          said(() -> ORDER.check(ord("WHOLE", ok)).orElseThrow()),
          said(() -> ORDER.check(ord("NONE", ok, new LineIn("GONE", "1"))).orElseThrow()),
          said(() -> ORDER.map(ord("NONE", ok, new LineIn("GONE", "1")))),
          said(() -> ORDER.check(ord("FIELD", ok)).orElseThrow()),
          said(() -> change(new AccountChange("gold", List.of()))),
          said(() -> change(new AccountChange("named", List.of()))),
          said(() -> change(new AccountChange("basic", List.of(new SeatChange(1L, "basic"), new SeatChange(2L, "gold"))))));
      }
      public static String fromMap() {
        final var person = Telescope.fromMap(Person.class);
        final var named = Telescope.fromMap(Person.class, required("name", Person::name, v -> (String) v), required("age", Person::age, v -> (Integer) v));
        return String.join("\\n",
          String.valueOf(person.check(Map.of("name", "Ann", "age", "old"))),
          String.valueOf(person.checkEach(List.of(Map.of("name", "Ann", "age", 3), Map.of("name", "Bo", "age", "old")))),
          String.valueOf(named.check(Map.of())));
      }
      public static String traced() {
        final var counts = new LinkedHashMap<String, String>();
        counts.put("k", "1");
        counts.put("a.b[c]", "x");
        counts.put("x]", "y");
        final var sent = new Ord(List.of(new LineIn("CUP-1", "two")), counts, "NONE");
        final var rows = new ArrayList<String>();
        for (final var line : ORDER.trace(sent).toString().split("\\n")) if (line.contains("could not") || line.startsWith("\\u2717")) rows.add(line.strip());
        return String.join("\\n", rows);
      }
      public static String oneLine() {
        return said(() -> ORDER.map(ord("LINES", new LineIn("CUP-1", "1"))));
      }
    }
    """;

  @Test
  @DisplayName(
    "a service handed the whole object that refuses naming no field has refused the whole: no place, or the element's"
  )
  void wholeHasNoPlace() {
    assertEquals(
      String.join(
        "\n",
        "the order cannot be priced | Mappers.ORDER could not make an OrdOut: the order cannot be priced" +
          " | [the order cannot be priced]",
        "the order cannot be priced | the order cannot be priced | [the order cannot be priced]",
        "lines[1] was refused, this line cannot be priced | lines[1] was refused, this line cannot be priced" +
          " | [lines[1] was refused, this line cannot be priced]",
        "lines[1] was refused, this line cannot be priced" +
          " | Mappers.ORDER could not make an OrdOut: lines[1] was refused, this line cannot be priced" +
          " | [lines[1] was refused, this line cannot be priced]",
        "coupon was refused, no coupon of that name | coupon was refused, no coupon of that name" +
          " | [coupon was refused, no coupon of that name]",
        "no plan fits this account | Mappers.ACCOUNT could not change the Account: no plan fits this account" +
          " | [no plan fits this account]",
        "plan is not a plan we sell | Mappers.ACCOUNT could not change the Account: plan is not a plan we sell" +
          " | [plan is not a plan we sell]",
        "seats[1] was refused, this seat cannot be planned" +
          " | Mappers.ACCOUNT could not change the Account: seats[1] was refused, this seat cannot be planned" +
          " | [seats[1] was refused, this seat cannot be planned]"
      ),
      bothPaths("whole")
    );
  }

  @Test
  @DisplayName("check and checkEach of a fromMap mapper answer every value it refuses, a key it lacks included")
  void fromMapIsChecked() {
    assertEquals(
      String.join(
        "\n",
        "age is not a number",
        "[1].age is not a number",
        "2 values are wrong",
        "",
        "  FIELD  REASON",
        "  name   missing",
        "  age    missing"
      ),
      bothPaths("fromMap")
    );
  }

  @Test
  @DisplayName("trace gives every refused value a row, a map's key holding a dot or brackets included")
  void everyRefusalHasARow() {
    final var traced = bothPaths("traced");
    assertEquals(
      "Mappers.ORDER could not make an OrdOut: 3 values are wrong",
      traced.lines().findFirst().orElseThrow()
    );
    assertEquals(
      3,
      traced
        .lines()
        .filter(line -> line.startsWith("✗"))
        .count(),
      traced
    );
    for (final var place : new String[] { "lines[0].quantity", "counts[a.b[c]]", "counts[x]]" })
      assertEquals(
        1,
        traced
          .lines()
          .filter(line -> line.startsWith("✗ " + place + " "))
          .count(),
        place + " in\n" + traced
      );
  }

  @Test
  @DisplayName("a reason holding a line break is one line in the detail, and kept in the message")
  void detailIsOneLine() {
    assertEquals(
      "coupon was refused, no coupon of that name ask for a new one" +
        " | Mappers.ORDER could not make an OrdOut: coupon was refused, no coupon of that name/ask for a new one" +
        " | [coupon was refused, no coupon of that name\nask for a new one]",
      bothPaths("oneLine")
    );
  }

  /**
   * What static method {@code method} of {@code re.Run} gives, the same on the runtime and
   * generated path.
   */
  private static String bothPaths(final String method) {
    final var sources = new ArrayList<JavaFileObject>();
    final var lines = MODEL.split("\n");
    var i = 0;
    while (i < lines.length) {
      final var name = lines[i++];
      final var body = new StringBuilder("package re;\n");
      while (i < lines.length && !lines[i].matches("re\\.\\w+")) body.append(lines[i++]).append('\n');
      sources.add(ProcessorHarness.source(name, body.toString()));
    }
    final var columns = new ApplyColumns(sources.toArray(JavaFileObject[]::new));
    final var runtime = ApplyColumns.run(columns.runtime, "re.Run", method);
    assertEquals(runtime, ApplyColumns.run(columns.generated, "re.Run", method), "both paths say one sentence");
    return runtime;
  }
}
