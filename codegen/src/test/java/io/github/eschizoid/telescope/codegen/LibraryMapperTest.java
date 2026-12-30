package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.annotation.processing.Processor;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Two modules compiled one after the other: a library declaring mappers and updaters, one of each
 * calling a bean, and an application whose words name them, {@code each}, {@code from(NAME)} and
 * {@code from(step, NAME)}, by a static import or by their class, compiled against the library's
 * jar, once with the library's generated classes in it and once without.
 */
class LibraryMapperTest {

  @TempDir
  Path dir;

  private static final String RUN =
    "CartView[number=c1, items=[ItemView[sku=a, label=A]], first=ItemView[sku=f, label=F]]" +
    " | CartView[number=c1, items=[ItemView[sku=a, label=priced a]], first=ItemView[sku=f, label=priced f]]" +
    " | Receipt[number=o1, head=ItemView[sku=o1, label=o1]]" +
    " | [x:X, null:N]" +
    " | [x:X:price of X, null:N:price of N]" +
    " | ItemView[sku=h, label=H]" +
    " | ItemView[sku=p, label=priced p]" +
    " | CartView[number=c1, items=[ItemView[sku=a, label=A]], first=ItemView[sku=f, label=F]]" +
    " | x:L:price of L x:M:price of L" +
    " | Accepted[value=CartView[number=c1, items=[ItemView[sku=a, label=priced a]], first=ItemView[sku=f," +
    " label=priced f]]]";

  @Test
  @DisplayName("words naming a library's mappers compile and call the classes generated for them")
  void aLibraryWithItsGeneratedClasses() throws Exception {
    final var library = jar("library", compiled(List.of(new MapperProcessor()), List.of(), LIBRARY));
    final var application = compiled(List.of(new MapperProcessor()), classPath(library), APPLICATION);
    final var app = jar("app", application);
    assertEquals(RUN, run(library, app));
    assertEquals("[App_EACH, App_PRICED, App_WHOLE]", generated(application).toString());
    assertTrue(
      notes(application).contains(
        "App.NESTED: no code is generated for this mapper, since lm.l.Out.In.IT is declared in a nested class, and" +
          " telescope-codegen generates no code for its mappers, so it works out each conversion as it runs, which" +
          " is slower\n  \n      Declare In in a file of its own"
      ),
      () -> notes(application).toString()
    );
    assertTrue(
      application.generated().get("lm.a.App_PRICED").contains("lm.l.Lib_PRICED.forward(__fs_first, __svc_lm_l_Prices)"),
      () -> application.generated().get("lm.a.App_PRICED")
    );
  }

  @Test
  @DisplayName("words naming the mappers of a library compiled without the processor compile and run as they run")
  void aLibraryWithoutGeneratedClasses() throws Exception {
    final var library = jar("library", compiled(List.of(), List.of(), LIBRARY));
    final var application = compiled(List.of(new MapperProcessor()), classPath(library), APPLICATION);
    final var app = jar("app", application);
    assertEquals(RUN, run(library, app));
    assertEquals("[]", generated(application).toString());
    assertTrue(application
      .diagnostics()
      .stream()
      .filter(d -> d.getKind() == Diagnostic.Kind.NOTE)
      .anyMatch(d ->
        d.getMessage(null).startsWith("App.PRICED: no code is generated for this mapper, since lm.l.Lib.PRICED")
      ), () -> application.diagnostics().toString());
  }

  @Test
  @DisplayName(
    "a word naming a library's mapper that calls a bean its code cannot name is refused, saying to make it public"
  )
  void aBeanTheGeneratedCodeCannotName() throws Exception {
    final var library = jar("library", compiled(List.of(new MapperProcessor()), List.of(), LIBRARY));
    final var application = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      classPath(library),
      source(
        "lm.a.Hidden",
        """
        package lm.a;

        import static io.github.eschizoid.telescope.Telescope.map;

        import io.github.eschizoid.telescope.conversion.Mapper;
        import lm.l.Lib;

        public interface Hidden {
          Mapper<Cart, CartView> HIDDEN = map(Cart.class).to(CartView.class).each(CartView::items, Lib.SECRET);
        }
        """
      ),
      APPLICATION.get(0),
      APPLICATION.get(1)
    );
    assertTrue(
      application
        .diagnostics()
        .stream()
        .anyMatch(
          d ->
            d.getKind() == Diagnostic.Kind.ERROR &&
            d
              .getMessage(null)
              .equals(
                "Hidden.HIDDEN: calls the bean Secrets, which is not public, so the code generated in lm.a cannot name it\n" +
                  "  \n" +
                  "      Make Secrets public"
              )
        ),
      application::errorMessages
    );
  }

  /** The notes of {@code compilation}. */
  private static List<String> notes(final ProcessorHarness.Compilation compilation) {
    return compilation
      .diagnostics()
      .stream()
      .filter(d -> d.getKind() == Diagnostic.Kind.NOTE)
      .map(d -> d.getMessage(null))
      .toList();
  }

  /** The application's generated mappers, by simple name, leaving out providers. */
  private static TreeSet<String> generated(final ProcessorHarness.Compilation compilation) {
    final var names = new TreeSet<String>();
    for (final var name : compilation.generated().keySet()) {
      if (name.startsWith("lm.a.App_") && !name.endsWith("Provider")) names.add(name.substring("lm.a.".length()));
    }
    return names;
  }

  private static ProcessorHarness.Compilation compiled(
    final List<? extends Processor> processors,
    final List<String> options,
    final List<JavaFileObject> sources
  ) {
    final var compilation = ProcessorHarness.compileFully(processors, options, sources.toArray(JavaFileObject[]::new));
    assertTrue(compilation.success(), compilation::errorMessages);
    return compilation;
  }

  /** The compiling JVM's own class path followed by {@code jar}. */
  private static List<String> classPath(final Path jar) {
    return List.of("-classpath", System.getProperty("java.class.path") + File.pathSeparator + jar);
  }

  /** What {@code lm.a.App.run()} answers, loaded from the two jars. */
  private static String run(final Path library, final Path app) throws Exception {
    try (
      final var loader = new URLClassLoader(
        new URL[] { library.toUri().toURL(), app.toUri().toURL() },
        LibraryMapperTest.class.getClassLoader()
      )
    ) {
      return (String) loader.loadClass("lm.a.App").getMethod("run").invoke(null);
    }
  }

  /** {@code compilation}'s classes and resources, written into a jar named {@code name}. */
  private Path jar(final String name, final ProcessorHarness.Compilation compilation) throws IOException {
    final var jar = dir.resolve(name + ".jar");
    try (final var out = new JarOutputStream(Files.newOutputStream(jar))) {
      for (final var entry : compilation.classes().entrySet()) {
        out.putNextEntry(new JarEntry(entry.getKey().replace('.', '/') + ".class"));
        out.write(entry.getValue());
        out.closeEntry();
      }
      for (final var entry : compilation.resources().entrySet()) {
        out.putNextEntry(new JarEntry(entry.getKey()));
        out.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
        out.closeEntry();
      }
    }
    return jar;
  }

  private static JavaFileObject source(final String fqcn, final String code) {
    return ProcessorHarness.source(fqcn, code);
  }

  private static final List<JavaFileObject> LIBRARY = List.of(
    source(
      "lm.l.In",
      """
      package lm.l;

      import static io.github.eschizoid.telescope.Telescope.map;

      import io.github.eschizoid.telescope.conversion.Mapper;

      public interface In {
        Mapper<Item, ItemView> IT = map(Item.class).to(ItemView.class).set(ItemView::label).from(Item::sku);
      }
      """
    ),
    source(
      "lm.l.Out",
      """
      package lm.l;

      import static io.github.eschizoid.telescope.Telescope.map;

      import io.github.eschizoid.telescope.conversion.Mapper;

      public interface Out {
        interface In {
          Mapper<Item, ItemView> IT = map(Item.class).to(ItemView.class);
        }
      }
      """
    ),
    source(
      "lm.l.Secrets",
      """
      package lm.l;

      class Secrets {
        public String label(final Item item) { return "secret " + item.sku(); }
      }
      """
    ),
    source("lm.l.Item", "package lm.l;\n\npublic record Item(String sku, String label) {}\n"),
    source("lm.l.ItemView", "package lm.l;\n\npublic record ItemView(String sku, String label) {}\n"),
    source("lm.l.Order", "package lm.l;\n\npublic record Order(String number) {}\n"),
    source("lm.l.ItemChange", "package lm.l;\n\npublic record ItemChange(String sku, String label) {}\n"),
    source(
      "lm.l.Prices",
      """
      package lm.l;

      public class Prices {
        public String label(final Item item) { return "priced " + item.sku(); }
        public String priceOf(final ItemChange change) { return "price of " + change.label(); }
      }
      """
    ),
    source(
      "lm.l.MutableItem",
      """
      package lm.l;

      public class MutableItem {
        private String sku;
        private String label;
        private String price;

        public String getSku() { return sku; }
        public void setSku(final String sku) { this.sku = sku; }
        public String getLabel() { return label; }
        public void setLabel(final String label) { this.label = label; }
        public String getPrice() { return price; }
        public void setPrice(final String price) { this.price = price; }
        @Override public String toString() { return sku + ":" + label + (price == null ? "" : ":" + price); }
      }
      """
    ),
    source(
      "lm.l.Lib",
      """
      package lm.l;

      import static io.github.eschizoid.telescope.Telescope.apply;
      import static io.github.eschizoid.telescope.Telescope.map;

      import io.github.eschizoid.telescope.conversion.Mapper;
      import io.github.eschizoid.telescope.conversion.Updater;

      public interface Lib {
        Mapper<Item, ItemView> ITEM = map(Item.class).to(ItemView.class);
        Mapper<Item, ItemView> PRICED = map(Item.class).to(ItemView.class).set(ItemView::label).fromService(Prices::label);
        Mapper<Item, ItemView> SECRET = map(Item.class).to(ItemView.class).set(ItemView::label).fromService(Secrets::label);
        Mapper<Order, ItemView> FIRST = map(Order.class)
          .to(ItemView.class)
          .set(ItemView::sku).from(Order::number)
          .set(ItemView::label).from(Order::number);
        Updater<ItemChange, MutableItem> ITEM_CHANGE = apply(ItemChange.class)
          .to(MutableItem.class)
          .matching(MutableItem::getSku)
          .protect(MutableItem::getPrice);
        Updater<ItemChange, MutableItem> ITEM_CHANGE_PRICED = apply(ItemChange.class)
          .to(MutableItem.class)
          .matching(MutableItem::getSku)
          .set(MutableItem::getPrice).fromService(Prices::priceOf);
        Updater<ItemChange, MutableItem> ITEM_ONCE = apply(ItemChange.class)
          .to(MutableItem.class)
          .setOnce(MutableItem::getPrice).fromService(Prices::priceOf);
      }
      """
    )
  );

  private static final List<JavaFileObject> APPLICATION = List.of(
    source(
      "lm.a.Cart",
      "package lm.a;\n\nimport java.util.List;\nimport lm.l.Item;\n\npublic record Cart(String number, List<Item> items, Item first) {}\n"
    ),
    source(
      "lm.a.CartView",
      "package lm.a;\n\nimport java.util.List;\nimport lm.l.ItemView;\n\n" +
        "public record CartView(String number, List<ItemView> items, ItemView first) {}\n"
    ),
    source(
      "lm.a.Receipt",
      "package lm.a;\n\nimport lm.l.ItemView;\n\npublic record Receipt(String number, ItemView head) {}\n"
    ),
    source(
      "lm.a.BasketChange",
      "package lm.a;\n\nimport java.util.List;\nimport lm.l.ItemChange;\n\npublic record BasketChange(List<ItemChange> items) {}\n"
    ),
    source(
      "lm.a.Basket",
      """
      package lm.a;

      import java.util.List;
      import lm.l.MutableItem;

      public class Basket {
        private List<MutableItem> items;

        public List<MutableItem> getItems() { return items; }
        public void setItems(final List<MutableItem> items) { this.items = items; }
      }
      """
    ),
    source(
      "lm.a.HolderChange",
      "package lm.a;\n\nimport lm.l.ItemChange;\n\npublic record HolderChange(ItemChange item) {}\n"
    ),
    source(
      "lm.a.Holder",
      """
      package lm.a;

      import lm.l.MutableItem;

      public class Holder {
        private MutableItem item;

        public MutableItem getItem() { return item; }
        public void setItem(final MutableItem item) { this.item = item; }
      }
      """
    ),
    source("lm.a.ShelfChange", "package lm.a;\n\nimport lm.l.Item;\n\npublic record ShelfChange(Item first) {}\n"),
    source(
      "lm.a.Shelf",
      """
      package lm.a;

      import lm.l.ItemView;

      public class Shelf {
        private ItemView head;

        public ItemView getHead() { return head; }
        public void setHead(final ItemView head) { this.head = head; }
      }
      """
    ),
    source(
      "lm.a.App",
      """
      package lm.a;

      import static io.github.eschizoid.telescope.Telescope.apply;
      import static io.github.eschizoid.telescope.Telescope.map;
      import static lm.l.Lib.ITEM;

      import io.github.eschizoid.telescope.conversion.Mapper;
      import io.github.eschizoid.telescope.conversion.Updater;
      import java.util.ArrayList;
      import java.util.List;
      import lm.l.Item;
      import lm.l.ItemChange;
      import lm.l.Lib;
      import lm.l.MutableItem;
      import lm.l.Order;
      import lm.l.Out;
      import lm.l.Prices;

      public interface App {
        Mapper<Cart, CartView> EACH = map(Cart.class)
          .to(CartView.class)
          .each(CartView::items, ITEM)
          .set(CartView::first).from(Cart::first, Lib.ITEM);
        Mapper<Cart, CartView> PRICED = map(Cart.class)
          .to(CartView.class)
          .each(CartView::items, Lib.PRICED)
          .set(CartView::first).from(Cart::first, Lib.PRICED);
        Mapper<Order, Receipt> WHOLE = map(Order.class).to(Receipt.class).set(Receipt::head).from(Lib.FIRST);
        Mapper<Cart, CartView> NESTED = map(Cart.class)
          .to(CartView.class)
          .each(CartView::items, Out.In.IT)
          .set(CartView::first).from(Cart::first, Out.In.IT);
        Updater<BasketChange, Basket> BASKET = apply(BasketChange.class)
          .to(Basket.class)
          .each(Basket::getItems, Lib.ITEM_CHANGE);
        Updater<BasketChange, Basket> BASKET_PRICED = apply(BasketChange.class)
          .to(Basket.class)
          .each(Basket::getItems, Lib.ITEM_CHANGE_PRICED);
        Updater<ShelfChange, Shelf> SHELF = apply(ShelfChange.class)
          .to(Shelf.class)
          .set(Shelf::getHead).from(ShelfChange::first, Lib.ITEM);
        Updater<ShelfChange, Shelf> SHELF_PRICED = apply(ShelfChange.class)
          .to(Shelf.class)
          .set(Shelf::getHead).from(ShelfChange::first, Lib.PRICED);
        Updater<HolderChange, Holder> HOLDER = apply(HolderChange.class)
          .to(Holder.class)
          .set(Holder::getItem).from(HolderChange::item, Lib.ITEM_ONCE);

        static Basket basket() {
          final var held = new MutableItem();
          held.setSku("x");
          held.setLabel("old");
          final var basket = new Basket();
          basket.setItems(new ArrayList<>(List.of(held)));
          return basket;
        }

        static String run() {
          final var prices = new Prices();
          final var cart = new Cart("c1", List.of(new Item("a", "A")), new Item("f", "F"));
          final var change = new BasketChange(List.of(new ItemChange("x", "X"), new ItemChange(null, "N")));
          final var basket = basket();
          BASKET.replace(basket, change);
          final var priced = basket();
          BASKET_PRICED.with(prices).replace(priced, change);
          final var shelf = new Shelf();
          SHELF.update(shelf, new ShelfChange(new Item("h", "H")));
          final var pricedShelf = new Shelf();
          SHELF_PRICED.with(prices).update(pricedShelf, new ShelfChange(new Item("p", "P")));
          final var holder = new Holder();
          HOLDER.with(prices).update(holder, new HolderChange(new ItemChange("x", "L")));
          final var made = String.valueOf(holder.getItem());
          HOLDER.with(prices).update(holder, new HolderChange(new ItemChange(null, "M")));
          return String.join(
            " | ",
            String.valueOf(EACH.map(cart)),
            String.valueOf(PRICED.with(prices).map(cart)),
            String.valueOf(WHOLE.map(new Order("o1"))),
            String.valueOf(basket.getItems()),
            String.valueOf(priced.getItems()),
            String.valueOf(shelf.getHead()),
            String.valueOf(pricedShelf.getHead()),
            String.valueOf(NESTED.map(cart)),
            made + " " + holder.getItem(),
            String.valueOf(PRICED.with(prices).check(cart))
          );
        }
      }
      """
    )
  );
}
