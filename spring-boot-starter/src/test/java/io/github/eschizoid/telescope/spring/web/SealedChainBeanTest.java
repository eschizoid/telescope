package io.github.eschizoid.telescope.spring.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.codegen.BridgeProcessor;
import io.github.eschizoid.telescope.codegen.ProcessorHarness;
import io.github.eschizoid.telescope.conversion.Mapper;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.util.List;
import javax.annotation.processing.Processor;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A field holding a {@code map(...).to(...)} chain between two sealed interfaces is a bean of its
 * generic type, as any chain's field is, and runs the class the processor generated for it. The
 * model is compiled with the processor into a loader of its own.
 */
class SealedChainBeanTest {

  private static final List<JavaFileObject> MODEL = List.of(
    ProcessorHarness.source("sc.Payment", "package sc; public sealed interface Payment permits Card, Cash {}"),
    ProcessorHarness.source("sc.Card", "package sc; public record Card(String number) implements Payment {}"),
    ProcessorHarness.source("sc.Cash", "package sc; public record Cash(int amount) implements Payment {}"),
    ProcessorHarness.source(
      "sc.PaymentView",
      "package sc; public sealed interface PaymentView permits CardView, CashView {}"
    ),
    ProcessorHarness.source(
      "sc.CardView",
      "package sc; public record CardView(String number) implements PaymentView {}"
    ),
    ProcessorHarness.source("sc.CashView", "package sc; public record CashView(int amount) implements PaymentView {}"),
    ProcessorHarness.source(
      "sc.PaymentMappers",
      """
      package sc;

      import static io.github.eschizoid.telescope.Telescope.map;

      import io.github.eschizoid.telescope.conversion.Mapper;

      public interface PaymentMappers {
        Mapper<Payment, PaymentView> VIEW = map(Payment.class).to(PaymentView.class);
      }
      """
    ),
    ProcessorHarness.source(
      "sc.Checkout",
      """
      package sc;

      import io.github.eschizoid.telescope.conversion.Mapper;

      public class Checkout {
        public final Mapper<Payment, PaymentView> view;

        public Checkout(final Mapper<Payment, PaymentView> view) {
          this.view = view;
        }
      }
      """
    )
  );

  private static ClassLoader loader;

  @BeforeAll
  static void compile() throws IOException {
    final var compilation = ProcessorHarness.compileFully(
      List.<Processor>of(new BridgeProcessor()),
      List.of(),
      MODEL.toArray(JavaFileObject[]::new)
    );
    assertTrue(compilation.success(), () -> compilation.diagnostics().toString());
    final var dir = Files.createTempDirectory("sealed-chain-bean");
    for (final var e : compilation.classes().entrySet()) {
      final var file = dir.resolve(e.getKey().replace('.', '/') + ".class");
      Files.createDirectories(file.getParent());
      Files.write(file, e.getValue());
    }
    for (final var e : compilation.resources().entrySet()) {
      final var file = dir.resolve(e.getKey());
      Files.createDirectories(file.getParent());
      Files.writeString(file, e.getValue());
    }
    loader = new URLClassLoader(new URL[] { dir.toUri().toURL() }, SealedChainBeanTest.class.getClassLoader());
  }

  @Test
  @DisplayName("a chain between two sealed interfaces is injected by its type and runs its generated class")
  @SuppressWarnings("unchecked")
  void injectedAndGenerated() throws ClassNotFoundException {
    final var checkout = loader.loadClass("sc.Checkout");
    WebMvcTestSupport.runner()
      .withClassLoader(loader)
      .withUserConfiguration(checkout)
      .run(context -> {
        assertNull(context.getStartupFailure());
        final var view = (Mapper<Object, Object>) checkout.getField("view").get(context.getBean(checkout));
        final var card = loader.loadClass("sc.Card").getConstructor(String.class).newInstance("4242");
        assertEquals("CardView[number=4242]", String.valueOf(view.map(card)));
        final var explained = view.explain().toString();
        assertTrue(explained.lines().anyMatch(line -> line.strip().matches("RUNS AS +generated code")), explained);
      });
  }
}
