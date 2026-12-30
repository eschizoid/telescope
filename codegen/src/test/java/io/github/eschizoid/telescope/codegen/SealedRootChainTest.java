package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A chain whose own pair is two sealed interfaces, {@code
 * map(Payment.class).to(PaymentView.class)}, runs a class the processor generates for its field,
 * which answers what the runtime path answers: each value converted as the pair of its own case,
 * null as null, a refusal in the same words, and {@code check} and {@code explain()} through the
 * generated class.
 */
class SealedRootChainTest {

  private static final String HEAD = """
    package sroot;

    import static io.github.eschizoid.telescope.Telescope.map;
    import static io.github.eschizoid.telescope.Telescope.mapStrict;

    import io.github.eschizoid.telescope.conversion.Mapper;
    import io.github.eschizoid.telescope.conversion.RefusedValueException;
    import java.util.*;

    """;

  private static JavaFileObject source(final String name, final String text) {
    return ProcessorHarness.source("sroot." + name, HEAD + text);
  }

  private static final String PAYMENTS = """
    public sealed interface Payment permits Card, Cash, Voucher {}
    """;

  /** The classes of one model: the source cases, the target cases and the mappers. */
  private static JavaFileObject[] model(final String mappers, final String... classes) {
    final var files = new ArrayList<JavaFileObject>();
    for (final var text : classes) {
      final var name = text.replaceFirst("(?s)^.*?(?:class|record|interface|enum)\\s+(\\w+).*$", "$1");
      files.add(source(name, text));
    }
    // A Mappers given whole, as one extending an interface, is taken as written.
    files.add(
      source(
        "Mappers",
        mappers.startsWith("public ")
          ? mappers
          : "public final class Mappers {\n  private Mappers() {}\n\n" + mappers + "\n}\n"
      )
    );
    files.add(
      source(
        "Run",
        """
        public final class Run {
          private Run() {}

          static String shown(final Object value) {
            return value == null ? "null" : value.getClass().getSimpleName() + ":" + value;
          }

          public static String run() {
            try {
              final var out = new StringBuilder();
              for (final var sent : Samples.SENT) {
                try {
                  out.append(shown(Mappers.VIEW.map(sent))).append(" | ");
                } catch (final RuntimeException refused) {
                  out.append(refused.getClass().getSimpleName()).append(": ").append(refused.getMessage()).append(" | ");
                }
              }
              out.append(shown(Mappers.VIEW.map(null))).append(" | ");
              try {
                out.append(shown(Mappers.VIEW.check(Samples.SENT.get(0)).orElseThrow()));
              } catch (final RefusedValueException refused) {
                out.append("refused ").append(refused.problems());
              }
              return out.toString();
            } catch (final ExceptionInInitializerError failed) {
              return failed.getCause().getClass().getSimpleName() + ": " + failed.getCause().getMessage();
            } catch (final RuntimeException failed) {
              return failed.getClass().getSimpleName() + ": " + failed.getMessage();
            }
          }

          public static String explained() {
            return Mappers.VIEW.explain().toString();
          }
        }
        """
      )
    );
    return files.toArray(JavaFileObject[]::new);
  }

  /**
   * What the runtime path answers for {@code sources}, which the generated class answers too, or
   * the processor refuses in the runtime path's words; where it generates, {@code explain()} says
   * so.
   */
  private static String both(final JavaFileObject... sources) {
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), sources);
    assertTrue(plain.success(), () -> "compiles without the processor: " + plain.errorMessages());
    final var runtime = ApplyColumns.run(ApplyColumns.loader(plain), "sroot.Run", "run");
    final var processed = ProcessorHarness.compileFully(List.of(new MapperProcessor()), List.of(), sources);
    if (!processed.success()) {
      final var errors = new ArrayList<String>();
      for (final var error : processed.errors()) errors.add(error.getMessage(Locale.ROOT).replace("\n  ", "\n"));
      assertEquals(1, errors.size(), errors::toString);
      assertTrue(
        runtime.contains(errors.get(0)),
        () -> "the processor refuses as the runtime path: " + errors + " / " + runtime
      );
      return "REFUSED " + errors.get(0);
    }
    final var generated = ApplyColumns.loader(processed);
    assertEquals(
      runtime,
      ApplyColumns.run(generated, "sroot.Run", "run"),
      "the generated class answers as the runtime path"
    );
    final var explained = ApplyColumns.run(generated, "sroot.Run", "explained");
    assertTrue(explained.lines().anyMatch(line -> line.strip().matches("RUNS AS +generated code")), explained);
    return runtime;
  }

  private static final String MAPPER =
    "  static final Mapper<Payment, PaymentView> VIEW = map(Payment.class).to(PaymentView.class);";

  @Test
  @DisplayName("records and a bean, each converted as its own pair, null as null")
  void cases() {
    assertEquals(
      "CardView:CardView[number=4242, holder=ann] | CashView:cash 3 | null | CardView:CardView[number=4242, holder=ann]",
      both(
        model(
          MAPPER,
          "public sealed interface Payment permits Card, Cash {}",
          "public record Card(String number, String holder) implements Payment {}",
          "public record Cash(int amount) implements Payment {}",
          "public sealed interface PaymentView permits CardView, CashView {}",
          "public record CardView(String number, String holder) implements PaymentView {}",
          """
          public final class CashView implements PaymentView {
            private int amount;
            public int getAmount() { return amount; }
            public void setAmount(int v) { amount = v; }
            @Override public String toString() { return "cash " + amount; }
          }
          """,
          """
          public final class Samples {
            private Samples() {}
            static final List<Payment> SENT = List.of(new Card("4242", "ann"), new Cash(3));
          }
          """
        )
      )
    );
  }

  @Test
  @DisplayName("a case with a property its target case lacks converts, that property unread, on both paths")
  void caseWithAPropertyLeftUnread() {
    assertEquals(
      "CardView:CardView[number=4242, holder=ann] | CashView:CashView[amount=3] | null | " +
        "CardView:CardView[number=4242, holder=ann]",
      both(
        model(
          MAPPER,
          "public sealed interface Payment permits Card, Cash {}",
          "public record Card(String number, String holder, String note) implements Payment {}",
          "public record Cash(int amount) implements Payment {}",
          "public sealed interface PaymentView permits CardView, CashView {}",
          "public record CardView(String number, String holder) implements PaymentView {}",
          "public record CashView(int amount) implements PaymentView {}",
          """
          public final class Samples {
            private Samples() {}
            static final List<Payment> SENT = List.of(new Card("4242", "ann", "n"), new Cash(3));
          }
          """
        )
      )
    );
  }

  /**
   * The refusal of Mappers.VIEW, which never uses {@code card}, a mapper of Card with a line of its
   * own.
   */
  private static String caseMappedElsewhere(final String card) {
    final var write = "case Card card -> " + card + ".map(card);";
    final var take = "take the set(...) lines out of " + card;
    final var width = Math.max(write.length(), take.length());
    return (
      "Mappers.VIEW cannot map Card: it would match Card to CardView by name and never use " +
      card +
      "\n\n    Write  " +
      write +
      " ".repeat(width - write.length() + 2) +
      "in a method of yours that switches on Payment, used in place of VIEW\n    or     " +
      take +
      " ".repeat(width - take.length() + 2) +
      "VIEW then maps Card by name"
    );
  }

  @Test
  @DisplayName(
    "a case of a case among the target's cases has no property, so every case could become it, refused on both paths"
  )
  void caseOfACase() {
    assertEquals(
      "REFUSED Mappers.VIEW cannot choose a case for Card: it has every property of CardView and of VoucherView\n" +
        "\n" +
        "  Card         number, holder\n" +
        "  CardView     number, holder\n" +
        "  VoucherView  no properties\n" +
        "\n" +
        "  WRITE  static PaymentView paymentView(Payment payment)\n" +
        "         a method of yours that switches on Payment, named in from(…)\n" +
        "  OR     a property in VoucherView that Card lacks",
      both(
        model(
          MAPPER,
          PAYMENTS,
          "public record Card(String number, String holder) implements Payment {}",
          "public record Cash(int amount) implements Payment {}",
          "public sealed interface Voucher extends Payment permits Gift, Promo {}",
          "public record Gift(String code) implements Voucher {}",
          "public record Promo(String code, int off) implements Voucher {}",
          "public sealed interface PaymentView permits CardView, CashView, VoucherView {}",
          "public record CardView(String number, String holder) implements PaymentView {}",
          "public record CashView(int amount) implements PaymentView {}",
          "public sealed interface VoucherView extends PaymentView permits GiftView, PromoView {}",
          "public record GiftView(String code) implements VoucherView {}",
          "public record PromoView(String code, int off) implements VoucherView {}",
          """
          public final class Samples {
            private Samples() {}
            static final List<Payment> SENT = List.of(new Card("4242", "ann"), new Gift("g1"));
          }
          """
        )
      )
    );
  }

  @Test
  @DisplayName(
    "an enum among the permitted classes has no property, so every case could become it, refused on both paths alike"
  )
  void enumAndRecord() {
    assertEquals(
      "REFUSED Mappers.VIEW cannot choose a case for Card: it has every property of CardView and of NoneView\n" +
        "\n" +
        "  Card      number, holder\n" +
        "  CardView  number, holder\n" +
        "  NoneView  no properties\n" +
        "\n" +
        "  WRITE  static PaymentView paymentView(Payment payment)\n" +
        "         a method of yours that switches on Payment, named in from(…)\n" +
        "  OR     a property in NoneView that Card lacks",
      both(
        model(
          MAPPER,
          "public sealed interface Payment permits Card, None {}",
          "public record Card(String number, String holder) implements Payment {}",
          "public enum None implements Payment { NONE }",
          "public sealed interface PaymentView permits CardView, NoneView {}",
          "public record CardView(String number, String holder) implements PaymentView {}",
          "public enum NoneView implements PaymentView { NONE }",
          """
          public final class Samples {
            private Samples() {}
            static final List<Payment> SENT = List.of(new Card("4242", "ann"), None.NONE);
          }
          """
        )
      )
    );
  }

  @Test
  @DisplayName("a case of the source no case of the target takes is refused, on both paths, in one sentence")
  void caseWithNoTarget() {
    final var answer = both(
      model(
        MAPPER,
        "public sealed interface Payment permits Card, Cash {}",
        "public record Card(String number, String holder) implements Payment {}",
        "public record Cash(int amount, String till) implements Payment {}",
        "public sealed interface PaymentView permits CardView {}",
        "public record CardView(String number, String holder) implements PaymentView {}",
        """
        public final class Samples {
          private Samples() {}
          static final List<Payment> SENT = List.of(new Card("4242", "ann"));
        }
        """
      )
    );
    assertTrue(answer.startsWith("REFUSED "), answer);
  }

  @Test
  @DisplayName("mapStrict over a sealed root refuses a case property nothing reads, on both paths")
  void readsEverything() {
    final var answer = both(
      model(
        "  static final Mapper<Payment, PaymentView> VIEW = mapStrict(Payment.class).to(PaymentView.class);",
        "public sealed interface Payment permits Card {}",
        "public record Card(String number, String holder, String note) implements Payment {}",
        "public sealed interface PaymentView permits CardView {}",
        "public record CardView(String number, String holder) implements PaymentView {}",
        """
        public final class Samples {
          private Samples() {}
          static final List<Payment> SENT = List.of(new Card("4242", "ann", "n"));
        }
        """
      )
    );
    assertTrue(answer.startsWith("REFUSED "), answer);
  }

  @Test
  @DisplayName("a word on a sealed root naming a method no getter reads is refused, on both paths alike")
  void wordOnASharedProperty() {
    assertEquals(
      "REFUSED Mappers.VIEW cannot set ref: it is no property of PaymentView\n" +
        "\n" +
        "  PaymentView  has no properties",
      both(
        model(
          "  static final Mapper<Payment, PaymentView> VIEW = map(Payment.class).to(PaymentView.class)\n" +
            "    .set(PaymentView::ref).from(Payment::id);",
          "public sealed interface Payment permits Card, Cash { String id(); }",
          "public record Card(String id, String number) implements Payment {}",
          "public record Cash(String id, int amount) implements Payment {}",
          "public sealed interface PaymentView permits CardView, CashView { String ref(); }",
          "public record CardView(String ref, String number) implements PaymentView {}",
          "public record CashView(String ref, int amount) implements PaymentView {}",
          """
          public final class Samples {
            private Samples() {}
            static final List<Payment> SENT = List.of(new Card("c-1", "4242"), new Cash("c-2", 3));
          }
          """
        )
      )
    );
  }

  @Test
  @DisplayName(
    "a case another mapper of the chain's class maps with words is refused on both paths, naming both and the switch"
  )
  void caseMappedWithWords() {
    assertEquals(
      "REFUSED Mappers.VIEW cannot map Card: it would match Card to CardView by name and never use Mappers.CARD\n" +
        "\n" +
        "  WRITE  case Card card -> Mappers.CARD.map(card);\n" +
        "         in a method of yours that switches on Payment, used in place of VIEW\n" +
        "  OR     take the set(...) lines out of Mappers.CARD\n" +
        "         VIEW then maps Card by name",
      both(
        model(
          "  static final Mapper<Card, CardView> CARD = map(Card.class).to(CardView.class)\n" +
            "    .set(CardView::holder).from(Card::holder, String::toUpperCase);\n" +
            MAPPER,
          "public sealed interface Payment permits Card, Cash {}",
          "public record Card(String number, String holder) implements Payment {}",
          "public record Cash(int amount) implements Payment {}",
          "public sealed interface PaymentView permits CardView, CashView {}",
          "public record CardView(String number, String holder) implements PaymentView {}",
          "public record CashView(int amount) implements PaymentView {}",
          """
          public final class Samples {
            private Samples() {}
            static final List<Payment> SENT = List.of(new Card("4242", "ann"), new Cash(3));
          }
          """
        )
      )
    );
  }

  @Test
  @DisplayName(
    "a case a mapper of a class nested in the chain's maps with words is refused by the processor; the running" +
      " program does not read the nested class, which reading would initialise"
  )
  void caseMappedInANestedClass() {
    processorAlone(
      MAPPER +
        "\n  interface Cards {\n" +
        "    Mapper<Card, CardView> CARD = map(Card.class).to(CardView.class)\n" +
        "      .set(CardView::holder).from(Card::holder, String::toUpperCase);\n" +
        "  }",
      null,
      "Cards.CARD"
    );
  }

  @Test
  @DisplayName("a case a mapper of the chain's superclass maps with words is refused on both paths")
  void caseMappedInASuperclass() {
    assertEquals(
      "REFUSED Mappers.VIEW cannot map Card: it would match Card to CardView by name and never use CardMappers.CARD\n" +
        "\n" +
        "  WRITE  case Card card -> CardMappers.CARD.map(card);\n" +
        "         in a method of yours that switches on Payment, used in place of VIEW\n" +
        "  OR     take the set(...) lines out of CardMappers.CARD\n" +
        "         VIEW then maps Card by name",
      both(
        model(
          "public final class Mappers extends CardMappers {\n  private Mappers() {}\n\n" + MAPPER + "\n}\n",
          """
          public abstract class CardMappers {
            static final Mapper<Card, CardView> CARD = map(Card.class).to(CardView.class)
              .set(CardView::holder).from(Card::holder, String::toUpperCase);
          }
          """,
          "public sealed interface Payment permits Card, Cash {}",
          "public record Card(String number, String holder) implements Payment {}",
          "public record Cash(int amount) implements Payment {}",
          "public sealed interface PaymentView permits CardView, CashView {}",
          "public record CardView(String number, String holder) implements PaymentView {}",
          "public record CashView(int amount) implements PaymentView {}",
          """
          public final class Samples {
            private Samples() {}
            static final List<Payment> SENT = List.of(new Card("4242", "ann"), new Cash(3));
          }
          """
        )
      )
    );
  }

  @Test
  @DisplayName(
    "a case a mapper of an interface the chain's class extends maps with words is refused by the processor; the" +
      " running program does not read the interface, which reading would initialise"
  )
  void caseMappedInAParentInterface() {
    processorAlone(
      "public final class Mappers implements CardMappers {\n  private Mappers() {}\n\n" + MAPPER + "\n}\n",
      """
      public interface CardMappers {
        Mapper<Card, CardView> CARD = map(Card.class).to(CardView.class)
          .set(CardView::holder).from(Card::holder, String::toUpperCase);
      }
      """,
      "CardMappers.CARD"
    );
  }

  @Test
  @DisplayName(
    "a case a mapper of another class maps with words is refused by the processor, which sees it; the running" +
      " program cannot know of it"
  )
  void caseMappedInAnotherClass() {
    processorAlone(
      MAPPER,
      """
      public final class Cards {
        private Cards() {}

        static final Mapper<Card, CardView> CARD = map(Card.class).to(CardView.class)
          .set(CardView::holder).from(Card::holder, String::toUpperCase);
      }
      """,
      "Cards.CARD"
    );
  }

  /**
   * Checks that a card the mapper {@code card} maps with words, declared where the running program
   * does not look, converts by name on the runtime path and is refused by the processor, which sees
   * it.
   */
  private static void processorAlone(final String mappers, final String cards, final String card) {
    final var classes = new ArrayList<String>();
    if (cards != null) classes.add(cards);
    classes.addAll(
      List.of(
        "public sealed interface Payment permits Card, Cash {}",
        "public record Card(String number, String holder) implements Payment {}",
        "public record Cash(int amount) implements Payment {}",
        "public sealed interface PaymentView permits CardView, CashView {}",
        "public record CardView(String number, String holder) implements PaymentView {}",
        "public record CashView(int amount) implements PaymentView {}",
        """
        public final class Samples {
          private Samples() {}
          static final List<Payment> SENT = List.of(new Card("4242", "ann"), new Cash(3));
        }
        """
      )
    );
    final var sources = model(mappers, classes.toArray(String[]::new));
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), sources);
    assertTrue(plain.success(), plain::errorMessages);
    assertEquals(
      "CardView:CardView[number=4242, holder=ann] | CashView:CashView[amount=3] | null | " +
        "CardView:CardView[number=4242, holder=ann]",
      ApplyColumns.run(ApplyColumns.loader(plain), "sroot.Run", "run")
    );
    final var processed = ProcessorHarness.compileFully(List.of(new MapperProcessor()), List.of(), sources);
    final var errors = new ArrayList<String>();
    for (final var error : processed.errors()) errors.add(error.getMessage(Locale.ROOT).replace("\n  ", "\n"));
    assertEquals(List.of(caseMappedElsewhere(card)), errors);
  }

  @Test
  @DisplayName("a case a mapStrict maps whose only word is ignoring converts by name, on both paths, the same thing")
  void caseMappedWithIgnoringAlone() {
    assertEquals(
      "CardView:CardView[number=4242, holder=ann] | CashView:CashView[amount=3] | null | " +
        "CardView:CardView[number=4242, holder=ann]",
      both(
        model(
          "  static final Mapper<Card, CardView> CARD = mapStrict(Card.class).to(CardView.class).ignoring(Card::note);\n" +
            MAPPER,
          "public sealed interface Payment permits Card, Cash {}",
          "public record Card(String number, String holder, String note) implements Payment {}",
          "public record Cash(int amount) implements Payment {}",
          "public sealed interface PaymentView permits CardView, CashView {}",
          "public record CardView(String number, String holder) implements PaymentView {}",
          "public record CashView(int amount) implements PaymentView {}",
          """
          public final class Samples {
            private Samples() {}
            static final List<Payment> SENT = List.of(new Card("4242", "ann", "n"), new Cash(3));
          }
          """
        )
      )
    );
  }

  @Test
  @DisplayName("a case another mapper of the chain's class maps with no words converts by name, the same thing")
  void caseNamedByAMapper() {
    assertEquals(
      "CardView:CardView[number=4242, holder=ann] | CashView:CashView[amount=3] | null | " +
        "CardView:CardView[number=4242, holder=ann]",
      both(
        model(
          "  static final Mapper<Card, CardView> CARD = map(Card.class).to(CardView.class);\n" + MAPPER,
          "public sealed interface Payment permits Card, Cash {}",
          "public record Card(String number, String holder) implements Payment {}",
          "public record Cash(int amount) implements Payment {}",
          "public sealed interface PaymentView permits CardView, CashView {}",
          "public record CardView(String number, String holder) implements PaymentView {}",
          "public record CashView(int amount) implements PaymentView {}",
          """
          public final class Samples {
            private Samples() {}
            static final List<Payment> SENT = List.of(new Card("4242", "ann"), new Cash(3));
          }
          """
        )
      )
    );
  }
}
