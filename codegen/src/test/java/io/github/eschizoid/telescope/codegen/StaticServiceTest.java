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
  };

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
    assertEquals(List.of(refusal, refusal), both("fromService", "sst0"));
    assertEquals(List.of("Plain[last4=345]", "Plain[last4=345]"), both("from", "sst1"));
  }

  /**
   * What {@code M.run()} gives with {@code word} in its chain, on each path, the generated first.
   */
  private static List<String> both(final String word, final String q) throws ReflectiveOperationException {
    final var files = new ArrayList<>(List.of(MODELS));
    files.add("$.M");
    files.add(M.formatted(word));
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
