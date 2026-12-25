package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.lang.module.ModuleFinder;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Chains on the runtime path inside a named application module, beside telescope's own modules as a
 * module path loads them. A chain reads the application's records and beans through accessors it
 * builds, and reads each word's method reference back through the class that wrote it, so the
 * application's package must be open to the module building them; opened, every chain converts, and
 * closed, the first conversion says which {@code opens} to add, and to which module.
 */
class ChainModulePathTest {

  private static final String MAIN = """
    package demo;

    import static io.github.eschizoid.telescope.Telescope.map;

    import java.util.ArrayList;
    import java.util.List;
    import java.util.function.Supplier;

    public final class Main {

      private Main() {}

      public static List<String> run() {
        final var out = new ArrayList<String>();
        final var outer = new Outer(new Inner("Austin"), "ada");
        attempt(out, "records", () -> map(Outer.class).to(OuterView.class).map(outer));
        attempt(out, "a word", () ->
          map(Outer.class).to(OuterView.class).set(OuterView::name).from(Outer::name, String::toUpperCase).map(outer)
        );
        attempt(out, "a record into a bean", () -> describe(map(Outer.class).to(Person.class).map(outer)));
        attempt(out, "a bean into a record", () -> {
          final var person = new Person();
          person.setName("cy");
          person.setInner(new Inner("Oslo"));
          return map(Person.class).to(Outer.class).map(person);
        });
        attempt(out, "a record into a bean built by its builder", () -> {
          final var card = map(Outer.class).to(Card.class).map(outer);
          return "Card[" + card.getName() + ", " + card.getInner() + "]";
        });
        attempt(out, "a record holding one that is not public", () ->
          map(Wrapper.class).to(WrapperView.class).map(new Wrapper(new Hidden("x"), "w"))
        );
        return out;
      }

      private static String describe(final Person person) {
        return "Person[" + person.getName() + ", " + person.getInner() + "]";
      }

      private static void attempt(final List<String> out, final String name, final Supplier<Object> run) {
        try {
          out.add(name + ": " + run.get());
        } catch (final RuntimeException | LinkageError e) {
          final var chain = new StringBuilder(name).append(" FAILED: ").append(e);
          for (var cause = e.getCause(); cause != null; cause = cause.getCause()) chain.append(" <- ").append(cause);
          out.add(chain.toString());
        }
      }
    }
    """;

  private static final String PERSON = """
    package demo;

    public class Person {
      private String name;
      private Inner inner;

      public Person() {}

      public String getName() { return name; }

      public void setName(final String name) { this.name = name; }

      public Inner getInner() { return inner; }

      public void setInner(final Inner inner) { this.inner = inner; }
    }
    """;

  private static final String CARD = """
    package demo;

    public final class Card {
      private final String name;
      private final Inner inner;

      private Card(final String name, final Inner inner) {
        this.name = name;
        this.inner = inner;
      }

      public String getName() { return name; }

      public Inner getInner() { return inner; }

      public static Builder builder() { return new Builder(); }

      public static final class Builder {
        private String name;
        private Inner inner;

        public Builder name(final String name) { this.name = name; return this; }

        public Builder inner(final Inner inner) { this.inner = inner; return this; }

        public Card build() { return new Card(name, inner); }
      }
    }
    """;

  private static ProcessorHarness.Compilation compileApp(final String directives) {
    return ProcessorHarness.compileFully(
      List.of(),
      List.of("--module-path", ModuleLayers.modulePath()),
      ProcessorHarness.source(
        "module-info",
        "module app {\n  requires io.github.eschizoid.telescope;\n  exports demo;\n" + directives + "}\n"
      ),
      ProcessorHarness.source("demo.Inner", "package demo;\npublic record Inner(String city) {}\n"),
      ProcessorHarness.source("demo.Outer", "package demo;\npublic record Outer(Inner inner, String name) {}\n"),
      ProcessorHarness.source(
        "demo.OuterView",
        "package demo;\npublic record OuterView(Inner inner, String name) {}\n"
      ),
      ProcessorHarness.source("demo.Person", PERSON),
      ProcessorHarness.source("demo.Card", CARD),
      ProcessorHarness.source("demo.Hidden", "package demo;\nrecord Hidden(String label) {}\n"),
      ProcessorHarness.source("demo.Wrapper", "package demo;\npublic record Wrapper(Hidden hidden, String name) {}\n"),
      ProcessorHarness.source(
        "demo.WrapperView",
        "package demo;\npublic record WrapperView(Hidden hidden, String name) {}\n"
      ),
      ProcessorHarness.source("demo.Main", MAIN)
    );
  }

  @SuppressWarnings("unchecked")
  private static List<String> runApp(final String directives) throws Exception {
    final var compilation = compileApp(directives);
    assertTrue(compilation.success(), compilation::errorMessages);
    final var layer = layer(compilation);
    try {
      return (List<String>) layer.findLoader("app").loadClass("demo.Main").getMethod("run").invoke(null);
    } catch (final InvocationTargetException e) {
      throw new AssertionError("the application threw outside a conversion", e.getCause());
    }
  }

  /**
   * A layer holding the application module and every telescope module it requires, over the
   * platform's loader, as a module path application loads them. Over the loader of this test, whose
   * class path holds telescope's classes too, a service a module looks up would also be found
   * there, as a class of the other loader.
   */
  private static ModuleLayer layer(final ProcessorHarness.Compilation compilation) throws IOException {
    final var dir = Files.createTempDirectory("chain-module-layer");
    for (final var entry : compilation.classes().entrySet()) {
      final var file = dir.resolve(entry.getKey().replace('.', '/') + ".class");
      Files.createDirectories(file.getParent());
      Files.write(file, entry.getValue());
    }
    final var entries = new ArrayList<Path>();
    entries.add(dir);
    for (final var entry : ModuleLayers.modulePath().split(File.pathSeparator)) entries.add(Path.of(entry));
    final var configuration = ModuleLayer.boot()
      .configuration()
      .resolve(ModuleFinder.of(entries.toArray(Path[]::new)), ModuleFinder.of(), Set.of("app"));
    return ModuleLayer.boot().defineModulesWithOneLoader(configuration, ClassLoader.getPlatformClassLoader());
  }

  @Test
  @DisplayName("chains in an application module that opens its package convert its records and beans, nested")
  void anOpenedModuleConverts() throws Exception {
    assertEquals(
      List.of(
        "records: OuterView[inner=Inner[city=Austin], name=ada]",
        "a word: OuterView[inner=Inner[city=Austin], name=ADA]",
        "a record into a bean: Person[ada, Inner[city=Austin]]",
        "a bean into a record: Outer[inner=Inner[city=Oslo], name=cy]",
        "a record into a bean built by its builder: Card[ada, Inner[city=Austin]]",
        "a record holding one that is not public: WrapperView[hidden=Hidden[label=x], name=w]"
      ),
      runApp("  opens demo;\n")
    );
  }

  @Test
  @DisplayName("chains in an application module that opens its package only to the module building accessors convert")
  void aModuleOpenedToTelescopeConverts() throws Exception {
    final var results = runApp("  opens demo to io.github.eschizoid.telescope.internal;\n");
    assertTrue(results.stream().noneMatch(r -> r.contains("FAILED")), () -> String.join("\n", results));
  }

  @Test
  @DisplayName("a chain in an application module that does not open its package is told which opens to add")
  void anUnopenedModuleIsToldWhatToOpen() throws Exception {
    final var results = runApp("");
    final var opens =
      "Add 'opens demo to io.github.eschizoid.telescope.internal;' (or an unqualified 'opens demo;') to the" +
      " module-info.java of module app";
    for (final var result : List.of(results.get(0), results.get(1))) {
      assertTrue(result.contains(" FAILED") && result.contains(opens), result);
    }
  }
}
