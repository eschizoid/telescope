package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.loadedApart;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.sourcesOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A {@code fromService} naming a static method that takes what the mapper maps is refused where the
 * mapper is built, by the processor and on the runtime path in the same words, offering the {@code
 * from} that calls it; and that {@code from} maps.
 */
class StaticServiceTest {

  private static final String[] MODELS = {
    "$.Payment",
    "public record Payment(String number) {}",
    "$.Plain",
    "public record Plain(String last4) {}",
    "$.ItemChange",
    "public record ItemChange(String name) {}",
    "$.Item",
    "public class Item { private String name, price; public Item() {} public String getPrice() { return price; }" +
    " public String getName() { return name; } public void setName(final String name) { this.name = name; }" +
    " public void setPrice(final String price) { this.price = price; } public String toString() { return price; } }",
  };

  private static final String U = """
    import static io.github.eschizoid.telescope.Telescope.*;
    import io.github.eschizoid.telescope.conversion.Updater;
    public class M {
      public static String of(final ItemChange change) { return "#" + change.name(); }
      public static final Updater<ItemChange, Item> U = apply(ItemChange.class).to(Item.class).set(Item::getPrice).%s(M::of);
      public static String run() { return String.valueOf(U.update(new Item(), new ItemChange("tea"))); }
    }
    """;

  private static final String M = """
    import static io.github.eschizoid.telescope.Telescope.*;
    import io.github.eschizoid.telescope.conversion.Mapper;
    public class M {
      public static String last4(final Payment payment) { return payment.number().substring(2); }
      public static final Mapper<Payment, Plain> R = map(Payment.class).to(Plain.class).set(Plain::last4).%s(M::last4);
      public static String run() { return String.valueOf(R.map(new Payment("12345"))); }
    }
    """;

  @Test
  @DisplayName("a fromService naming a static method is refused on both paths, offering the from that calls it")
  void aStaticMethodIsNoService() throws ReflectiveOperationException {
    final var refusal =
      "M.R cannot call M::last4 for last4: it is static, and fromService(...) calls a method of a service\n" +
      "\n" +
      "  WRITE  .set(Plain::last4).from(M::last4)\n" +
      "         calls it with the Payment";
    assertEquals(List.of(refusal, refusal), both(M, "fromService", "sst0"));
    assertEquals(List.of("Plain[last4=345]", "Plain[last4=345]"), both(M, "from", "sst1"));
  }

  @Test
  @DisplayName("an updater's fromService naming a static method is refused on both paths, offering the from")
  void anUpdatersStaticMethodIsNoService() throws ReflectiveOperationException {
    final var refusal =
      "M.U cannot call M::of for price: it is static, and fromService(...) calls a method of a service\n" +
      "\n" +
      "  WRITE  .set(Item::getPrice).from(M::of)\n" +
      "         calls it with the ItemChange";
    assertEquals(List.of(refusal, refusal), both(U, "fromService", "sst2"));
    assertEquals(List.of("#tea", "#tea"), both(U, "from", "sst3"));
  }

  /**
   * What {@code M.run()} of {@code template} gives with {@code word} in its chain, on each path,
   * the generated first.
   */
  private static List<String> both(final String template, final String word, final String q)
    throws ReflectiveOperationException {
    final var files = new ArrayList<>(List.of(MODELS));
    files.add("$.M");
    files.add(template.formatted(word));
    final var out = new ArrayList<String>();
    for (final var processed : List.of(true, false)) {
      final var p = PACKAGE + "." + q + (processed ? "g" : "r");
      final var compilation = ProcessorHarness.compileFully(
        processed ? List.of(new MapperProcessor()) : List.of(),
        List.of("-parameters"),
        sourcesOf(p, files.toArray(String[]::new))
      );
      if (!compilation.success()) {
        assertTrue(processed, compilation::errorMessages);
        out.add(compilation.errors().getFirst().getMessage(Locale.ROOT).replace("\n  ", "\n").replace(p + ".", ""));
        continue;
      }
      String answer;
      try {
        answer = String.valueOf(loadedApart(compilation).get(p + ".M").getMethod("run").invoke(null));
      } catch (final InvocationTargetException e) {
        Throwable cause = e.getCause();
        while (cause instanceof ExceptionInInitializerError && cause.getCause() != null) cause = cause.getCause();
        answer = cause.getMessage();
      }
      assertFalse(answer == null);
      out.add(answer.replace(p + ".", ""));
    }
    return out;
  }
}
