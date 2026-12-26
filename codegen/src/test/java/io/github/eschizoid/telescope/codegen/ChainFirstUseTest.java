package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What the runtime path reads, with no processor, when a chain is first used for the mappers its
 * pairs would be refused beside: the fields of its own class and of its superclasses, which the JVM
 * has initialised before it, never a class nested in it or an interface it extends, which reading
 * would initialise. With generated code it reads none.
 */
class ChainFirstUseTest {

  private static final String HEAD = """
    package cfu;

    import static io.github.eschizoid.telescope.Telescope.map;

    import io.github.eschizoid.telescope.conversion.Mapper;
    import java.util.concurrent.CountDownLatch;
    import java.util.concurrent.atomic.AtomicReference;

    """;

  private static JavaFileObject source(final String name, final String text) {
    return ProcessorHarness.source("cfu." + name, HEAD + text);
  }

  private static final List<JavaFileObject> PAYMENTS = List.of(
    source("Payment", "public sealed interface Payment permits Card, Cash {}\n"),
    source("Card", "public record Card(String number, String holder) implements Payment {}\n"),
    source("Cash", "public record Cash(int amount) implements Payment {}\n"),
    source("PaymentView", "public sealed interface PaymentView permits CardView, CashView {}\n"),
    source("CardView", "public record CardView(String number, String holder) implements PaymentView {}\n"),
    source("CashView", "public record CashView(int amount) implements PaymentView {}\n")
  );

  /**
   * What {@code cfu.Run.run()} answers for {@code sources} beside the payments, with no processor.
   */
  private static String run(final JavaFileObject... sources) {
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), withPayments(sources));
    assertTrue(plain.success(), plain::errorMessages);
    return ApplyColumns.run(ApplyColumns.loader(plain), "cfu.Run", "run");
  }

  /**
   * What {@code cfu.Run.run()} answers for {@code sources} beside the payments, with the processor.
   */
  private static String runGenerated(final JavaFileObject... sources) {
    final var processed = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of(),
      withPayments(sources)
    );
    assertTrue(processed.success(), processed::errorMessages);
    return ApplyColumns.run(ApplyColumns.loader(processed), "cfu.Run", "run");
  }

  private static JavaFileObject[] withPayments(final JavaFileObject... sources) {
    final var all = new ArrayList<>(PAYMENTS);
    all.addAll(List.of(sources));
    return all.toArray(JavaFileObject[]::new);
  }

  @Test
  @DisplayName(
    "a chain first used while another thread initialises a class nested in its class through it converts on" +
      " both threads"
  )
  void usedWhileANestedClassInitialises() {
    assertEquals(
      "CardView[number=4242, holder=ann] | CashView[amount=3]",
      run(
        source(
          "Gate",
          """
          public final class Gate {
            private Gate() {}

            static final CountDownLatch IN_CARDS = new CountDownLatch(1);
            static final AtomicReference<String> FROM_CARDS = new AtomicReference<>();

            static void pause() {
              try {
                Thread.sleep(300);
              } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
              }
            }
          }
          """
        ),
        source(
          "Mappers",
          """
          public final class Mappers {
            private Mappers() {}

            static final Mapper<Payment, PaymentView> VIEW = map(Payment.class).to(PaymentView.class);

            static final class Cards {
              private Cards() {}

              static {
                Gate.IN_CARDS.countDown();
                Gate.pause();
                try {
                  Gate.FROM_CARDS.set(String.valueOf(VIEW.map(new Cash(3))));
                } catch (final RuntimeException refused) {
                  Gate.FROM_CARDS.set(refused.getMessage());
                }
              }

              static final Mapper<Card, CardView> CARD = map(Card.class).to(CardView.class)
                .set(CardView::holder).from(Card::holder, String::toUpperCase);
            }
          }
          """
        ),
        source(
          "Run",
          """
          public final class Run {
            private Run() {}

            public static String run() {
              final var answers = new String[1];
              final var cards = new Thread(() -> Mappers.Cards.CARD.toString());
              final var view = new Thread(() -> {
                try {
                  Gate.IN_CARDS.await();
                  answers[0] = String.valueOf(Mappers.VIEW.map(new Card("4242", "ann")));
                } catch (final InterruptedException e) {
                  Thread.currentThread().interrupt();
                } catch (final RuntimeException refused) {
                  answers[0] = refused.getMessage();
                }
              });
              cards.setDaemon(true);
              view.setDaemon(true);
              view.start();
              cards.start();
              try {
                cards.join(10_000);
                view.join(10_000);
              } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
              }
              if (cards.isAlive() || view.isAlive()) return "both threads still wait after ten seconds";
              return answers[0] + " | " + Gate.FROM_CARDS.get();
            }
          }
          """
        )
      )
    );
  }

  @Test
  @DisplayName(
    "a chain used before a mapper of its class beside it is set is refused that once, naming the mapper, and" +
      " converts once it is set"
  )
  void usedBeforeAMapperBesideItIsSet() {
    assertEquals(
      "Early.VIEW: used before CARD is set | CardView[number=4242, holder=ann]",
      run(
        source(
          "Early",
          """
          public final class Early {
            private Early() {}

            static final Mapper<Payment, PaymentView> VIEW = map(Payment.class).to(PaymentView.class);
            static final String FIRST;

            static {
              String first;
              try {
                first = String.valueOf(VIEW.map(new Card("4242", "ann")));
              } catch (final RuntimeException refused) {
                first = refused.getMessage();
              }
              FIRST = first;
            }

            static final Mapper<Card, CardView> CARD = map(Card.class).to(CardView.class);
          }
          """
        ),
        source(
          "Run",
          """
          public final class Run {
            private Run() {}

            public static String run() {
              return Early.FIRST + " | " + Early.VIEW.map(new Card("4242", "ann"));
            }
          }
          """
        )
      )
    );
  }

  @Test
  @DisplayName(
    "a chain first used in its class's static block while another thread initialises an interface the class" +
      " extends, which uses the chain too, converts on both threads, on both paths"
  )
  void usedWhileAParentInterfaceInitialises() {
    final var sources = new JavaFileObject[] {
      source(
        "Gate",
        """
        public final class Gate {
          private Gate() {}

          static final CountDownLatch IN_PARENT = new CountDownLatch(1);
          static final AtomicReference<String> FROM_PARENT = new AtomicReference<>();
          static final AtomicReference<String> FROM_MAPPERS = new AtomicReference<>();

          static String parent() {
            IN_PARENT.countDown();
            try {
              Thread.sleep(300);
            } catch (final InterruptedException e) {
              Thread.currentThread().interrupt();
            }
            try {
              FROM_PARENT.set(String.valueOf(Mappers.VIEW.map(new Cash(3))));
            } catch (final RuntimeException refused) {
              FROM_PARENT.set(refused.getMessage());
            }
            return "parent";
          }
        }
        """
      ),
      source(
        "Parent",
        """
        public interface Parent {
          String NAME = Gate.parent();
          Mapper<Cash, CashView> CASH = map(Cash.class).to(CashView.class);
        }
        """
      ),
      source(
        "Mappers",
        """
        public final class Mappers implements Parent {
          private Mappers() {}

          static final Mapper<Payment, PaymentView> VIEW = map(Payment.class).to(PaymentView.class);

          static {
            try {
              Gate.IN_PARENT.await();
              Gate.FROM_MAPPERS.set(String.valueOf(VIEW.map(new Card("4242", "ann"))));
            } catch (final InterruptedException e) {
              Thread.currentThread().interrupt();
            } catch (final RuntimeException refused) {
              Gate.FROM_MAPPERS.set(refused.getMessage());
            }
          }
        }
        """
      ),
      source(
        "Run",
        """
        public final class Run {
          private Run() {}

          public static String run() {
            final var parent = new Thread(() -> Parent.NAME.length());
            final var mappers = new Thread(() -> Mappers.VIEW.toString());
            parent.setDaemon(true);
            mappers.setDaemon(true);
            mappers.start();
            parent.start();
            try {
              parent.join(10_000);
              mappers.join(10_000);
            } catch (final InterruptedException e) {
              Thread.currentThread().interrupt();
            }
            if (parent.isAlive() || mappers.isAlive()) return "both threads still wait after ten seconds";
            return Gate.FROM_MAPPERS.get() + " | " + Gate.FROM_PARENT.get();
          }
        }
        """
      ),
    };
    final var owed = "CardView[number=4242, holder=ann] | CashView[amount=3]";
    assertEquals(List.of(owed, owed), List.of(run(sources), runGenerated(sources)));
  }
}
