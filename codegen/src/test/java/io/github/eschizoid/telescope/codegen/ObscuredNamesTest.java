package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.source.tree.VariableTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.annotation.processing.Processor;
import javax.lang.model.SourceVersion;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * A model whose package is named like a variable of the code generated for it still compiles: a
 * local, a parameter or a field of generated code hides a package of its name wherever that code
 * names a class by its full name. The names are read from what the processors generate for each
 * model, so a variable is covered the day an emitter first writes it.
 */
class ObscuredNamesTest {

  private static final Pattern SHOP = Pattern.compile("\\bshop\\b");

  /**
   * A model, the processors it is compiled with, and its sources, all in the package {@code shop}.
   */
  private record Model(String name, Supplier<List<Processor>> processors, List<JavaFileObject> sources) {
    @Override
    public String toString() {
      return name;
    }
  }

  static Stream<Arguments> models() {
    return Stream.of(chains(), applied(), navigated()).map(Arguments::of);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("models")
  @DisplayName("a model in a package named after any variable of its generated code compiles")
  void packagesNamedLikeVariables(final Model model) {
    final var compiled = ProcessorHarness.compileFully(
      model.processors().get(),
      List.of(),
      model.sources().toArray(JavaFileObject[]::new)
    );
    assertTrue(compiled.success(), () -> model + " compiles in shop: " + compiled.errorMessages());
    final var names = variables(compiled.generated());
    assertTrue(!names.isEmpty(), () -> model + " generates code with variables");
    final var broken = new TreeMap<String, String>();
    for (final var name : names) {
      final var renamed = model
        .sources()
        .stream()
        .map(source -> renamed(source, name))
        .toArray(JavaFileObject[]::new);
      final var again = ProcessorHarness.compileFully(model.processors().get(), List.of(), renamed);
      if (!again.success()) broken.put(name, firstError(again));
    }
    assertTrue(broken.isEmpty(), () -> model + ", of " + names.size() + " names, breaks in packages " + broken);
  }

  /** Every name a variable of {@code generated} is declared by: fields, parameters, locals. */
  private static TreeSet<String> variables(final Map<String, String> generated) {
    final var compiler = ToolProvider.getSystemJavaCompiler();
    final var files = generated
      .entrySet()
      .stream()
      .map(entry -> (JavaFileObject) new Text(entry.getKey(), entry.getValue()))
      .toList();
    final var task = (JavacTask) compiler.getTask(null, null, null, List.of("-proc:none"), null, files);
    final var names = new TreeSet<String>();
    try {
      for (final var unit : task.parse()) {
        new TreeScanner<Void, Void>() {
          @Override
          public Void visitVariable(final VariableTree variable, final Void unused) {
            final var name = variable.getName().toString();
            if (SourceVersion.isName(name) && !name.equals("_")) names.add(name);
            return super.visitVariable(variable, unused);
          }
        }
          .scan(unit, null);
      }
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
    return names;
  }

  private static JavaFileObject renamed(final JavaFileObject source, final String name) {
    try {
      final var text = source.getCharContent(true).toString();
      final var binary = source.getName().replaceFirst("^/", "").replace(".java", "").replace('/', '.');
      return ProcessorHarness.source(SHOP.matcher(binary).replaceAll(name), SHOP.matcher(text).replaceAll(name));
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static String firstError(final ProcessorHarness.Compilation compiled) {
    return compiled
      .diagnostics()
      .stream()
      .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
      .map(d -> d.getMessage(null).lines().findFirst().orElse(""))
      .findFirst()
      .orElse("");
  }

  /** The text of a generated source, to be parsed. */
  private static final class Text extends SimpleJavaFileObject {

    private final String text;

    Text(final String name, final String text) {
      super(URI.create("string:///" + name.replace('.', '/') + Kind.SOURCE.extension), Kind.SOURCE);
      this.text = text;
    }

    @Override
    public CharSequence getCharContent(final boolean ignoreEncodingErrors) {
      return text;
    }
  }

  /** The shop of the map chains, with a static step and a mapper that converts its lines. */
  private static Model chains() {
    final var sources = new ArrayList<>(MapChainProcessorTest.SHOP);
    sources.add(ProcessorHarness.source("shop.OrderMappers", MapChainProcessorTest.MAPPERS));
    sources.add(
      ProcessorHarness.source(
        "shop.Names",
        "package shop;\npublic final class Names {\n  public static String shout(String name) { return name.toUpperCase(); }\n}\n"
      )
    );
    sources.add(
      ProcessorHarness.source(
        "shop.MoreMappers",
        """
        package shop;

        import static io.github.eschizoid.telescope.Telescope.map;

        import io.github.eschizoid.telescope.conversion.Mapper;

        public interface MoreMappers {
          Mapper<Order, Receipt> SHOUTED = map(Order.class).to(Receipt.class)
              .set(Receipt::customerName).from(Order::getCustomer, Customer::name, Names::shout)
              .set(Receipt::total).from(Order::total);
        }
        """
      )
    );
    return new Model("map chains", () -> List.of(new BridgeProcessor()), sources);
  }

  /** The shop of plain beans an order's changes are applied to. */
  private static Model applied() {
    return new Model("apply", () -> List.of(new BridgeProcessor()), List.of(ApplyModels.shop("")));
  }

  /** A record and a bean with navigators, the record bridged to a view. */
  private static Model navigated() {
    return new Model(
      "navigators",
      () -> List.of(new FocusProcessor(), new BeanFocusProcessor(), new BridgeProcessor()),
      List.of(
        ProcessorHarness.source(
          "shop.Address",
          "package shop;\nimport io.github.eschizoid.telescope.annotations.Focus;\n@Focus public record Address(String city, String zip) {}\n"
        ),
        ProcessorHarness.source(
          "shop.AddressView",
          "package shop;\npublic record AddressView(String city, String zip) {}\n"
        ),
        ProcessorHarness.source(
          "shop.Customer",
          """
          package shop;
          import io.github.eschizoid.telescope.annotations.Bridge;
          import io.github.eschizoid.telescope.annotations.Focus;
          import java.util.List;
          @Focus @Bridge(CustomerView.class)
          public record Customer(String name, Address address, List<Address> previous) {}
          """
        ),
        ProcessorHarness.source(
          "shop.CustomerView",
          "package shop;\nimport java.util.List;\npublic record CustomerView(String name, AddressView address, List<AddressView> previous) {}\n"
        ),
        ProcessorHarness.source(
          "shop.Account",
          """
          package shop;
          import io.github.eschizoid.telescope.annotations.BeanFocus;
          @BeanFocus
          public class Account {
            private String owner;
            private Address address;
            public String getOwner() { return owner; }
            public void setOwner(String owner) { this.owner = owner; }
            public Address getAddress() { return address; }
            public void setAddress(Address address) { this.address = address; }
          }
          """
        )
      )
    );
  }
}
