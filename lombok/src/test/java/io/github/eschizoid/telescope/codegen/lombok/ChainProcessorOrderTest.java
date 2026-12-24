package io.github.eschizoid.telescope.codegen.lombok;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Stream;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The chains of a module whose only annotations are Lombok's, compiled by real javac with Lombok
 * loaded from the processor path, before telescope and after it. Lombok's processor claims its own
 * annotations, so with Lombok first javac calls telescope's, offered every type, first in a later
 * round whose roots are none of the module's classes; each chain still gets its mapper.
 */
class ChainProcessorOrderTest {

  private static final Map<String, String> SHOP = Map.of(
    "Shop",
    """
    package shop;

    import java.math.BigDecimal;
    import java.util.List;
    import lombok.Data;
    import lombok.Getter;
    import lombok.Setter;

    @Getter @Setter class Order { private String number; private Customer customer; private List<Item> items; BigDecimal total() { return BigDecimal.TEN; } }
    @Getter @Setter class Customer { private String name; }
    @Getter @Setter class Item { private String sku; private int quantity; private BigDecimal price; }
    @Data class Checkout { private String number; private Customer customer; private List<CartItem> items; }
    @Data class CartItem { private String sku; private int quantity; }
    @Data class Receipt { private String number; private String customerName; private BigDecimal total; }
    class Catalog { BigDecimal price(final CartItem item) { return BigDecimal.ONE; } }
    """,
    "OrderMappers",
    """
    package shop;

    import static io.github.eschizoid.telescope.Telescope.map;

    import io.github.eschizoid.telescope.conversion.ForwardMapper;

    interface OrderMappers {
      ForwardMapper<CartItem, Item> ITEM = map(CartItem.class).to(Item.class).set(Item::getPrice).using(Catalog::price);
      ForwardMapper<Checkout, Order> ORDER = map(Checkout.class).to(Order.class).each(Order::getItems, ITEM);
      ForwardMapper<Order, Receipt> RECEIPT = map(Order.class).to(Receipt.class)
        .set(Receipt::getCustomerName).from(Order::getCustomer, Customer::getName)
        .set(Receipt::getTotal).from(Order::total);
    }
    """
  );

  @ParameterizedTest(name = "Lombok first: {0}")
  @ValueSource(booleans = { true, false })
  @DisplayName(
    "every chain of a module with only Lombok's annotations gets its mapper, whichever processor comes first"
  )
  void everyChainIsGenerated(final boolean lombokFirst, @TempDir final Path dir) throws IOException {
    final var generated = compile(dir, SHOP, null, lombokFirst);
    assertEquals(
      List.of("shop/OrderMappers_ITEM.java", "shop/OrderMappers_ORDER.java", "shop/OrderMappers_RECEIPT.java"),
      bridges(generated)
    );
  }

  @ParameterizedTest(name = "Lombok first: {0}")
  @ValueSource(booleans = { true, false })
  @DisplayName("a chain of enums beside a chain of Lombok classes in one interface gets its mapper, either way round")
  void enumChainBesideLombokChain(final boolean lombokFirst, @TempDir final Path dir) throws IOException {
    final var generated = compile(
      dir,
      Map.of(
        "Shop",
        """
        package shop;

        import lombok.Getter;
        import lombok.Value;

        @Getter class Order { private String number; private Status status; }
        @Value class OrderView { String number; StatusView status; }
        enum Status { NEW, PAID, ARCHIVED, DELETED }
        enum StatusView { NEW, PAID, CLOSED }
        """,
        "OrderMappers",
        """
        package shop;

        import static io.github.eschizoid.telescope.Telescope.map;

        import io.github.eschizoid.telescope.conversion.ForwardMapper;

        interface OrderMappers {
          ForwardMapper<Status, StatusView> STATUS = map(Status.class).to(StatusView.class)
            .set(StatusView.CLOSED).from(Status.ARCHIVED, Status.DELETED);
          ForwardMapper<Order, OrderView> VIEW = map(Order.class).to(OrderView.class)
            .set(OrderView::getStatus).from(Order::getStatus, STATUS);
        }
        """
      ),
      null,
      lombokFirst
    );
    assertEquals(List.of("shop/OrderMappers_STATUS.java", "shop/OrderMappers_VIEW.java"), bridges(generated));
  }

  @ParameterizedTest(name = "Lombok first: {0}")
  @ValueSource(booleans = { true, false })
  @DisplayName("a chain javac reads from the source path without being asked to compile it gets no mapper here")
  void sourcePathChainIsLeftAlone(final boolean lombokFirst, @TempDir final Path dir) throws IOException {
    final var library = dir.resolve("library/lib");
    Files.createDirectories(library);
    Files.writeString(library.resolve("Src.java"), "package lib; public record Src(String name) {}");
    Files.writeString(library.resolve("View.java"), "package lib; public record View(String name) {}");
    Files.writeString(
      library.resolve("LibMappers.java"),
      """
      package lib;
      import static io.github.eschizoid.telescope.Telescope.map;
      import io.github.eschizoid.telescope.conversion.ForwardMapper;
      public interface LibMappers {
        ForwardMapper<Src, View> VIEW = map(Src.class).to(View.class);
      }
      """
    );
    final var generated = compile(
      dir,
      Map.of(
        "App",
        "package app;\n@lombok.Data class App { private String name; Object view = lib.LibMappers.VIEW; }\n"
      ),
      dir.resolve("library"),
      lombokFirst
    );
    assertEquals(List.of(), bridges(generated));
  }

  /**
   * The classes generated for chains under {@code generated}, as paths relative to it, in order.
   */
  private static List<String> bridges(final Path generated) throws IOException {
    try (Stream<Path> files = Files.walk(generated)) {
      return new ArrayList<>(
        files
          .filter(file -> file.getFileName().toString().matches("[A-Za-z0-9]+_[A-Z0-9_]+\\.java"))
          .map(file -> generated.relativize(file).toString().replace(File.separatorChar, '/'))
          .collect(TreeSet::new, TreeSet::add, TreeSet::addAll)
      );
    }
  }

  /**
   * Compiles {@code sources}, each named by its simple name in the package its code declares, with
   * the processor path of this module's tests in the order {@code lombokFirst} gives, and returns
   * the directory generated sources were written to.
   */
  private static Path compile(
    final Path dir,
    final Map<String, String> sources,
    final Path sourcePath,
    final boolean lombokFirst
  ) throws IOException {
    final var files = new ArrayList<File>();
    for (final var source : sources.entrySet()) {
      final var pkg = source
        .getValue()
        .lines()
        .filter(line -> line.startsWith("package "))
        .findFirst()
        .orElseThrow();
      final var path = dir.resolve(
        "src/" + pkg.substring(8, pkg.indexOf(';')).replace('.', '/') + "/" + source.getKey() + ".java"
      );
      Files.createDirectories(path.getParent());
      Files.writeString(path, source.getValue());
      files.add(path.toFile());
    }
    final var generated = Files.createDirectories(dir.resolve("generated"));
    final var classes = Files.createDirectories(dir.resolve("classes"));
    final var processorPath = ordered(System.getProperty("telescope.test.processorPath"), lombokFirst);
    final var compiler = ToolProvider.getSystemJavaCompiler();
    final var diagnostics = new DiagnosticCollector<JavaFileObject>();
    try (
      final var standard = compiler.getStandardFileManager(diagnostics, null, null);
      final var processorLoader = isolatedLoader(processorPath);
      final var manager = new ForwardingJavaFileManager<StandardJavaFileManager>(standard) {
        @Override
        public ClassLoader getClassLoader(final Location location) {
          return location == StandardLocation.ANNOTATION_PROCESSOR_PATH
            ? processorLoader
            : super.getClassLoader(location);
        }
      }
    ) {
      final var options = new ArrayList<>(
        List.of(
          "-proc:full",
          "-processorpath",
          processorPath,
          "-classpath",
          System.getProperty("java.class.path"),
          "-s",
          generated.toString(),
          "-d",
          classes.toString()
        )
      );
      if (sourcePath != null) options.addAll(List.of("-sourcepath", sourcePath.toString()));
      final var ok = compiler
        .getTask(null, manager, diagnostics, options, null, standard.getJavaFileObjectsFromFiles(files))
        .call();
      final var errors = new ArrayList<String>();
      for (final var d : diagnostics.getDiagnostics()) {
        if (d.getKind() == Diagnostic.Kind.ERROR) errors.add(d.getMessage(Locale.ROOT));
      }
      assertTrue(ok, () -> "compilation failed: " + errors);
    }
    return generated;
  }

  /** The processor path with Lombok first or last, and without telescope-lombok's own processor. */
  private static String ordered(final String processorPath, final boolean lombokFirst) {
    assertNotNull(processorPath, "the build passes the processor path as telescope.test.processorPath");
    final var telescope = new ArrayList<String>();
    final var lombok = new ArrayList<String>();
    for (final var entry : processorPath.split(File.pathSeparator)) {
      final var name = new File(entry).getName();
      if (name.startsWith("telescope-lombok")) continue;
      if (name.startsWith("lombok")) lombok.add(entry);
      else telescope.add(entry);
    }
    final var all = new ArrayList<String>(lombokFirst ? lombok : telescope);
    all.addAll(lombokFirst ? telescope : lombok);
    return String.join(File.pathSeparator, all);
  }

  /** A class loader over {@code path} that delegates only to the platform class loader. */
  private static URLClassLoader isolatedLoader(final String path) throws IOException {
    final var urls = new ArrayList<URL>();
    for (final var entry : path.split(File.pathSeparator)) urls.add(new File(entry).toURI().toURL());
    return new URLClassLoader(urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader());
  }
}
