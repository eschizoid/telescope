package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;
import javax.annotation.processing.Processor;
import javax.tools.Diagnostic;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * What {@code explain()} says of an updater changing its elements through one with no {@code
 * matching}, against what {@code update} does with them, shape by shape, with the processor and
 * without it: a list and a set refuse whatever is sent, a map finds each element by its key, and a
 * single nested object needs none. An {@code Optional} and a list into a map are refused when the
 * updater is built, so nothing is said of them.
 */
class EachUpdateTest {

  private static int compilations;

  private static final String TYPES = """
    package PKG;
    import java.util.*;
    public class Item {
      private String sku; private Integer quantity;
      public Item() {}
      public Item(String s, Integer q) { sku = s; quantity = q; }
      public String getSku() { return sku; } public void setSku(String v) { sku = v; }
      public Integer getQuantity() { return quantity; } public void setQuantity(Integer v) { quantity = v; }
      @Override public String toString() { return sku + "x" + quantity; }
    }
    """;

  private static final String ORDER = """
    package PKG;
    import java.util.*;
    public class Order {
      private List<Item> items = new ArrayList<>();
      private Set<Item> tags = new LinkedHashSet<>();
      private Map<String, Item> byKey = new LinkedHashMap<>();
      private Item main;
      private Optional<Item> maybe = Optional.empty();
      private Map<String, Item> fromList = new LinkedHashMap<>();
      public List<Item> getItems() { return items; } public void setItems(List<Item> v) { items = v; }
      public Set<Item> getTags() { return tags; } public void setTags(Set<Item> v) { tags = v; }
      public Map<String, Item> getByKey() { return byKey; } public void setByKey(Map<String, Item> v) { byKey = v; }
      public Item getMain() { return main; } public void setMain(Item v) { main = v; }
      public Optional<Item> getMaybe() { return maybe; } public void setMaybe(Optional<Item> v) { maybe = v; }
      public Map<String, Item> getFromList() { return fromList; }
      public void setFromList(Map<String, Item> v) { fromList = v; }
    }
    """;

  private static final String SENT = """
    package PKG;
    public record ItemChange(String sku, Integer quantity) {}
    """;

  /**
   * The updater of one shape: {@code sent} names the sent class, {@code word} is the word changing
   * the held property, {@code held} a statement giving the order one element, and {@code change}
   * the value sent.
   */
  private static String model(final String sent, final String word, final String held, final String change) {
    return """
    package PKG;
    import static io.github.eschizoid.telescope.Telescope.apply;
    import io.github.eschizoid.telescope.conversion.Updater;
    import java.util.*;
    public interface M {
      Updater<ItemChange, Item> ITEM_U = apply(ItemChange.class).to(Item.class);
      Updater<SENT, Order> X = apply(SENT.class).to(Order.class)WORD;
      static String explained() { return X.explain().toString(); }
      static String updated() {
        final var o = new Order();
        HELD
        try {
          X.update(o, CHANGE);
          return "updated";
        } catch (final IllegalStateException e) {
          return "refused: " + e.getMessage().lines().findFirst().orElse("");
        }
      }
    }
    """.replace("SENT", sent)
      .replace("WORD", word)
      .replace("HELD", held)
      .replace("CHANGE", change);
  }

  private static ProcessorHarness.Compilation compile(
    final String pkg,
    final String record,
    final String model,
    final boolean processed
  ) {
    final List<Processor> processors = processed ? List.of(new MapperProcessor()) : List.of();
    return ProcessorHarness.compileFully(
      processors,
      List.of("-parameters"),
      ProcessorHarness.source(pkg + ".Item", TYPES.replace("PKG", pkg)),
      ProcessorHarness.source(pkg + ".Order", ORDER.replace("PKG", pkg)),
      ProcessorHarness.source(pkg + ".ItemChange", SENT.replace("PKG", pkg)),
      ProcessorHarness.source(pkg + ".M", model.replace("PKG", pkg) + "\n" + record + "\n")
    );
  }

  private static ClassLoader load(final ProcessorHarness.Compilation compiled) throws IOException {
    final var dir = Files.createTempDirectory("each-update");
    for (final var e : compiled.classes().entrySet()) {
      final var file = dir.resolve(e.getKey().replace('.', '/') + ".class");
      Files.createDirectories(file.getParent());
      Files.write(file, e.getValue());
    }
    for (final var e : compiled.resources().entrySet()) {
      final var file = dir.resolve(e.getKey());
      Files.createDirectories(file.getParent());
      Files.writeString(file, e.getValue());
    }
    return new URLClassLoader(new URL[] { dir.toUri().toURL() }, EachUpdateTest.class.getClassLoader());
  }

  @ParameterizedTest(name = "{0}, processed: {5}")
  @CsvSource(
    delimiter = '|',
    value = {
      "a list | record ListChanges(List<ItemChange> items) {} | ListChanges | .each(Order::getItems, ITEM_U) | o.getItems().add(new Item(\"A\", 1)); | new ListChanges(List.of(new ItemChange(\"A\", 2))) | false",
      "a list | record ListChanges(List<ItemChange> items) {} | ListChanges | .each(Order::getItems, ITEM_U) | o.getItems().add(new Item(\"A\", 1)); | new ListChanges(List.of(new ItemChange(\"A\", 2))) | true",
      "a set | record SetChanges(Set<ItemChange> tags) {} | SetChanges | .each(Order::getTags, ITEM_U) | o.getTags().add(new Item(\"A\", 1)); | new SetChanges(Set.of(new ItemChange(\"A\", 2))) | false",
      "a set | record SetChanges(Set<ItemChange> tags) {} | SetChanges | .each(Order::getTags, ITEM_U) | o.getTags().add(new Item(\"A\", 1)); | new SetChanges(Set.of(new ItemChange(\"A\", 2))) | true",
      "a map | record MapChanges(Map<String, ItemChange> byKey) {} | MapChanges | .each(Order::getByKey, ITEM_U) | o.getByKey().put(\"k\", new Item(\"A\", 1)); | new MapChanges(Map.of(\"k\", new ItemChange(\"A\", 2))) | false",
      "a map | record MapChanges(Map<String, ItemChange> byKey) {} | MapChanges | .each(Order::getByKey, ITEM_U) | o.getByKey().put(\"k\", new Item(\"A\", 1)); | new MapChanges(Map.of(\"k\", new ItemChange(\"A\", 2))) | true",
      "a nested object | record MainChanges(ItemChange main) {} | MainChanges | .set(Order::getMain).from(MainChanges::main, ITEM_U) | o.setMain(new Item(\"A\", 1)); | new MainChanges(new ItemChange(\"A\", 2)) | false",
      "a nested object | record MainChanges(ItemChange main) {} | MainChanges | .set(Order::getMain).from(MainChanges::main, ITEM_U) | o.setMain(new Item(\"A\", 1)); | new MainChanges(new ItemChange(\"A\", 2)) | true",
    }
  )
  @DisplayName("explain() says update refuses what an each sends exactly where update refuses it")
  void explainSaysWhatUpdateDoes(
    final String shape,
    final String record,
    final String sent,
    final String word,
    final String held,
    final String change,
    final boolean processed
  ) throws Exception {
    final var pkg = "eu" + ++compilations;
    final var compiled = compile(pkg, record, model(sent, word, held, change), processed);
    assertTrue(compiled.success(), () -> compiled.diagnostics().toString());
    final var m = load(compiled).loadClass(pkg + ".M");
    final var explained = (String) m.getMethod("explained").invoke(null);
    final var updated = (String) m.getMethod("updated").invoke(null);
    final var says = explained.contains("update cannot tell which held element each one sent is");
    assertEquals(updated.startsWith("refused"), says, shape + ": " + updated + "\n" + explained);
    if (says) assertTrue(updated.contains("has no matching"), updated);
    // The processor notes what update will refuse, which replace writes anew, where explain() says
    // it.
    if (processed) {
      final var noted = compiled
        .diagnostics()
        .stream()
        .anyMatch(
          d ->
            d.getKind() == Diagnostic.Kind.NOTE &&
            d.getMessage(Locale.ROOT).startsWith("M.X: update will refuse Order.")
        );
      assertEquals(says, noted, () -> shape + ": " + compiled.diagnostics());
    }
  }

  @ParameterizedTest(name = "processed: {0}")
  @CsvSource({ "false", "true" })
  @DisplayName("an updater for replace alone changes a list through one with no matching, which the build only notes")
  void replaceAloneIsAllowed(final boolean processed) throws Exception {
    final var pkg = "eu" + ++compilations;
    final var model = model(
      "ListChanges",
      ".each(Order::getItems, ITEM_U)",
      "o.getItems().add(new Item(\"A\", 1));",
      "new ListChanges(List.of(new ItemChange(\"B\", 2)))"
    ).replace(
      "static String explained()",
      "static String replaced() {\n" +
        "    final var o = new Order();\n" +
        "    o.getItems().add(new Item(\"A\", 1));\n" +
        "    return String.valueOf(X.replace(o, new ListChanges(List.of(new ItemChange(\"B\", 2)))).getItems());\n" +
        "  }\n" +
        "  static String explained()"
    );
    final var compiled = compile(pkg, "record ListChanges(List<ItemChange> items) {}", model, processed);
    assertTrue(compiled.success(), () -> compiled.diagnostics().toString());
    if (processed) {
      final var notes = compiled
        .diagnostics()
        .stream()
        .filter(d -> d.getKind() == Diagnostic.Kind.NOTE && d.getMessage(Locale.ROOT).startsWith("M.X: "))
        .map(d -> d.getMessage(Locale.ROOT).replace("\n  ", "\n"))
        .toList();
      assertEquals(
        List.of(
          """
          M.X: update will refuse Order.items whenever an element is sent: M.ITEM_U has no matching(...), so nothing \
          says which held Item a sent ItemChange means

              Write  .matching(…)                in M.ITEM_U, the property that tells two of them apart
              or     replace in place of update  it writes every element anew"""
        ),
        notes
      );
    }
    assertEquals("[Bx2]", load(compiled).loadClass(pkg + ".M").getMethod("replaced").invoke(null));
  }

  @ParameterizedTest(name = "{0}, processed: {5}")
  @CsvSource(
    delimiter = '|',
    value = {
      "an Optional | record MaybeChanges(Optional<ItemChange> maybe) {} | MaybeChanges | .set(Order::getMaybe).from(MaybeChanges::maybe, ITEM_U) | | | false",
      "an Optional | record MaybeChanges(Optional<ItemChange> maybe) {} | MaybeChanges | .set(Order::getMaybe).from(MaybeChanges::maybe, ITEM_U) | | | true",
      "a list into a map | record FromListChanges(List<ItemChange> fromList) {} | FromListChanges | .each(Order::getFromList, ITEM_U) | | | false",
      "a list into a map | record FromListChanges(List<ItemChange> fromList) {} | FromListChanges | .each(Order::getFromList, ITEM_U) | | | true",
    }
  )
  @DisplayName("an Optional and a list into a map are refused when the updater is built, so nothing is said of them")
  void refusedWhenBuilt(
    final String shape,
    final String record,
    final String sent,
    final String word,
    final String held,
    final String change,
    final boolean processed
  ) throws Exception {
    final var pkg = "eu" + ++compilations;
    final var compiled = compile(pkg, record, model(sent, word, "", "null"), processed);
    if (processed) {
      assertFalse(compiled.success(), shape + " compiles");
      assertTrue(compiled.diagnostics().toString().contains("cannot change"), compiled.diagnostics()::toString);
      return;
    }
    assertTrue(compiled.success(), () -> compiled.diagnostics().toString());
    final var m = load(compiled).loadClass(pkg + ".M");
    // The updater is refused where it is first built: initialising its class, or its first call.
    final var thrown = assertThrows(Throwable.class, () -> m.getMethod("explained").invoke(null));
    var cause = thrown;
    while (
      (cause instanceof InvocationTargetException || cause instanceof ExceptionInInitializerError) &&
      cause.getCause() != null
    ) cause = cause.getCause();
    assertTrue(cause.getMessage().contains("cannot change"), cause::toString);
  }
}
