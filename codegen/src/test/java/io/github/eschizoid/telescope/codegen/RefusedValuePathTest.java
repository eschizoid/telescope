package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.annotation.processing.Processor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pins that a generated edit bridge names a value a row refuses as the runtime edit mapper built
 * from the same rows names it: the source property holding it, an element's index in a list, a
 * value's key in a map, a nested pair's property, and no position for an element of a set; and that
 * a row refusing a line once the line before it took the last item is named at that line, each row
 * running once.
 */
class RefusedValuePathTest {

  private static final String MODEL = """
    package rv;

    import static io.github.eschizoid.telescope.Telescope.edits;
    import static io.github.eschizoid.telescope.mapping.Mapping.compute;

    import io.github.eschizoid.telescope.annotations.Bridge;
    import io.github.eschizoid.telescope.conversion.EditMapper;
    import io.github.eschizoid.telescope.conversion.RefusedValueException;
    import java.util.ArrayList;
    import java.util.LinkedHashMap;
    import java.util.LinkedHashSet;
    import java.util.List;
    import java.util.Map;
    import java.util.Set;

    public final class Model {
      private Model() {}

      static final java.util.concurrent.atomic.AtomicInteger STOCK = new java.util.concurrent.atomic.AtomicInteger();
      static final java.util.concurrent.atomic.AtomicInteger CALLS = new java.util.concurrent.atomic.AtomicInteger();

      public static int weigh(final Sent sent) {
        CALLS.incrementAndGet();
        if (sent.code().startsWith("S") && STOCK.getAndDecrement() <= 0) {
          throw new RefusedValueException("code", "out of stock");
        }
        if (sent.code().startsWith("X")) throw new RefusedValueException("code", "no item " + sent.code());
        return sent.code().length();
      }

      @Bridge
      public static final EditMapper<Sent, Kept> ITEM = edits(Sent.class, Kept.class, compute(Kept::weight, Model::weigh));

      @Bridge
      public static final EditMapper<Box, Crate> BOX = edits(Box.class, Crate.class);

      @Bridge
      public static final EditMapper<Shipment, Stored> SHIPMENT = edits(Shipment.class, Stored.class);

      public static final class Runtime {
        private Runtime() {}

        static final EditMapper<Sent, Kept> ITEM = edits(Sent.class, Kept.class, compute(Kept::weight, Model::weigh));

        static final EditMapper<Box, Crate> BOX = edits(Box.class, Crate.class);

        static final EditMapper<Shipment, Stored> SHIPMENT = edits(Shipment.class, Stored.class);
      }

      private static String refused(final EditMapper<Shipment, Stored> mapper, final Shipment shipment) {
        try {
          mapper.forward(shipment);
          return "converted";
        } catch (final RefusedValueException refused) {
          return refused.getMessage();
        }
      }

      /** What each shipment is refused with, through the generated mapper or the runtime one. */
      public static List<String> refusals(final boolean generated) {
        final var mapper = generated ? SHIPMENT : Runtime.SHIPMENT;
        final var fine = new Box("b", new Sent("ok"));
        final var shelves = new LinkedHashMap<String, Sent>();
        shelves.put("s0", new Sent("a"));
        shelves.put("s1", new Sent("X2"));
        final var out = new ArrayList<String>();
        out.add(refused(mapper, new Shipment(List.of(new Sent("a"), new Sent("X1")), Map.of(), Set.of(), fine)));
        out.add(refused(mapper, new Shipment(List.of(), shelves, Set.of(), fine)));
        out.add(refused(mapper, new Shipment(List.of(), Map.of(), Set.of(), new Box("b", new Sent("X3")))));
        out.add(
          refused(mapper, new Shipment(List.of(), Map.of(), new LinkedHashSet<>(List.of(new Sent("X4"))), fine))
        );
        STOCK.set(1);
        CALLS.set(0);
        out.add(refused(mapper, new Shipment(List.of(new Sent("S1"), new Sent("S2")), Map.of(), Set.of(), fine)));
        out.add("calls " + CALLS.get());
        return out;
      }
    }
    """;

  @Test
  @DisplayName("the generated edit bridge names each refused value where it was sent, as the runtime mapper does")
  void bothPathsNameTheRefusalAlike() throws Exception {
    final var compiled = ProcessorHarness.compileFully(
      List.<Processor>of(new BridgeProcessor()),
      List.of(),
      ProcessorHarness.source("rv.Model", MODEL),
      ProcessorHarness.source("rv.Sent", "package rv; public record Sent(String code) {}"),
      ProcessorHarness.source("rv.Kept", "package rv; public record Kept(String code, int weight) {}"),
      ProcessorHarness.source("rv.Box", "package rv; public record Box(String label, Sent inside) {}"),
      ProcessorHarness.source("rv.Crate", "package rv; public record Crate(String label, Kept inside) {}"),
      ProcessorHarness.source(
        "rv.Shipment",
        "package rv; import java.util.*; public record Shipment(List<Sent> items, Map<String, Sent> byShelf," +
          " Set<Sent> spare, Box box) {}"
      ),
      ProcessorHarness.source(
        "rv.Stored",
        "package rv; import java.util.*; public record Stored(List<Kept> items, Map<String, Kept> byShelf," +
          " Set<Kept> spare, Crate box) {}"
      )
    );
    assertTrue(compiled.success(), compiled::errorMessages);
    try (final var loader = load(compiled)) {
      final var refusals = loader.loadClass("rv.Model").getMethod("refusals", boolean.class);
      final var expected = List.of(
        "items[1].code: no item X1",
        "byShelf[s1].code: no item X2",
        "box.inside.code: no item X3",
        "spare.code: no item X4",
        "items[1].code: out of stock",
        "calls 2"
      );
      assertEquals(expected, refusals.invoke(null, false), "runtime");
      assertEquals(expected, refusals.invoke(null, true), "generated");
    }
  }

  private static URLClassLoader load(final ProcessorHarness.Compilation compiled) throws IOException {
    final var dir = Files.createTempDirectory("refused-value-path");
    for (final var e : compiled.classes().entrySet()) {
      write(dir.resolve(e.getKey().replace('.', '/') + ".class"), e.getValue());
    }
    for (final var e : compiled.resources().entrySet()) write(dir.resolve(e.getKey()), e.getValue().getBytes());
    return new URLClassLoader(new URL[] { dir.toUri().toURL() }, RefusedValuePathTest.class.getClassLoader());
  }

  private static void write(final Path file, final byte[] bytes) throws IOException {
    Files.createDirectories(file.getParent());
    Files.write(file, bytes);
  }
}
