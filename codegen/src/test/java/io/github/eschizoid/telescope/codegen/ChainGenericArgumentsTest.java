package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.bothColumns;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A property holding a generic class of the application whose type arguments differ on the two
 * sides, as a {@code Page<Order>} filling a {@code Page<OrderView>}: converted property by property
 * with each side's arguments put in, through a mapper a {@code from} names for the values inside,
 * or refused by name. Each case is compiled with the processor and without it, and both paths owe
 * the same answer.
 */
class ChainGenericArgumentsTest {

  /** The models every case compiles: an order holds a property its view leaves out. */
  private static final String[] MODELS = {
    "$.Order",
    "public record Order(String sku, String quantity, String secret) {}",
    "$.OrderView",
    "public record OrderView(String sku, int quantity) {}",
    "$.Page",
    "public record Page<T>(java.util.List<T> items, int number, long total) {}",
    "$.PageDto",
    "public record PageDto<T>(java.util.List<T> items, int number, long total) {}",
    "$.Search",
    "public record Search(String query, Page<Order> results) {}",
    "$.SearchView",
    "public record SearchView(String query, Page<OrderView> results) {}",
    "$.SearchDto",
    "public record SearchDto(String query, PageDto<OrderView> results) {}",
    "$.Many",
    "public record Many(java.util.List<Page<Order>> list, java.util.Optional<Page<Order>> one," +
    " java.util.Map<String, Page<Order>> byKey) {}",
    "$.ManyView",
    "public record ManyView(java.util.List<Page<OrderView>> list, java.util.Optional<Page<OrderView>> one," +
    " java.util.Map<String, Page<OrderView>> byKey) {}",
    "$.Up",
    "public final class Up { public static String up(final String s) { return s == null ? null : s.toUpperCase(); } }",
    "$.Skus",
    "public class Skus { public String label(final Order order) { return \"#\" + order.sku(); } }",
    "$.Samples",
    "public final class Samples {\n" +
    "  public static Page<Order> page(final String second) {\n" +
    "    return new Page<>(java.util.List.of(new Order(\"a\", \"2\", \"s\"), new Order(\"b\", second, \"t\")), 1, 9L);\n" +
    "  }\n" +
    "  public static Search search() { return new Search(\"q\", page(\"3\")); }\n" +
    "}",
  };

  /** What a page of the two sample orders becomes, each order by its names. */
  private static final String VIEWS =
    "items=[OrderView[sku=a, quantity=2], OrderView[sku=b, quantity=3]], number=1, total=9";

  /** An interface {@code M} holding {@code fields}, each a mapper written in place. */
  private static String[] holder(final String... fields) {
    return new String[] {
      "$.M",
      "import static io.github.eschizoid.telescope.Telescope.map;\n" +
      "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
      "public interface M {\n" +
      String.join("", fields) +
      "}\n",
    };
  }

  /** A class {@code Runs} whose {@code run()} returns {@code body}, one line per value it says. */
  private static String[] runs(final String body) {
    return new String[] {
      "$.Runs",
      "public final class Runs {\n" +
      "  static String say(final java.util.function.Supplier<?> made) {\n" +
      "    try {\n" +
      "      return String.valueOf(made.get());\n" +
      "    } catch (final RuntimeException e) {\n" +
      "      return \"refused: \" + String.valueOf(e.getMessage()).lines().findFirst().orElse(\"\");\n" +
      "    }\n" +
      "  }\n" +
      "  public static String run() {\n" +
      "    return String.join(\"\\n\", " +
      body +
      ");\n" +
      "  }\n" +
      "}\n",
    };
  }

  /** What {@code Runs.run()} returns on each path, the generated one first. */
  private static List<String> answers(final String name, final String[] holder, final String[] runs)
    throws ReflectiveOperationException {
    return bothColumns(PACKAGE + ".cga" + name, join(MODELS, holder, runs), ChainGenericArgumentsTest::run);
  }

  private static String run(final Map<String, Class<?>> classes, final String q) {
    try {
      return String.valueOf(classes.get(q + ".Runs").getMethod("run").invoke(null));
    } catch (final InvocationTargetException e) {
      return "refused: " + String.valueOf(e.getCause().getMessage()).lines().findFirst().orElse("");
    } catch (final ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  /** {@code owed} on both paths. */
  private static List<String> both(final String owed) {
    return List.of(owed, owed);
  }

  @Test
  @DisplayName(
    "a page of orders fills a page of views, another generic record of views, and pages in a list, an Optional" +
      " and a map, each order by its names"
  )
  void pagesConvertByName() throws ReflectiveOperationException {
    assertEquals(
      both(
        "SearchView[query=q, results=Page[" +
          VIEWS +
          "]]\n" +
          "SearchDto[query=q, results=PageDto[" +
          VIEWS +
          "]]\n" +
          "ManyView[list=[Page[" +
          VIEWS +
          "]], one=Optional[Page[" +
          VIEWS +
          "]], byKey={k=Page[" +
          VIEWS +
          "]}]"
      ),
      answers(
        "byName",
        holder(
          "  Mapper<Search, SearchView> SEARCH = map(Search.class).to(SearchView.class);\n",
          "  Mapper<Search, SearchDto> SEARCH_DTO = map(Search.class).to(SearchDto.class);\n",
          "  Mapper<Many, ManyView> MANY = map(Many.class).to(ManyView.class);\n"
        ),
        runs(
          "say(() -> M.SEARCH.map(Samples.search())), say(() -> M.SEARCH_DTO.map(Samples.search())), " +
            "say(() -> M.MANY.map(new Many(java.util.List.of(Samples.page(\"3\")), " +
            "java.util.Optional.of(Samples.page(\"3\")), java.util.Map.of(\"k\", Samples.page(\"3\")))))"
        )
      )
    );
  }

  @Test
  @DisplayName("a mapper a from names converts each order inside the page, its own words included")
  void namedMapperConvertsEachValueInside() throws ReflectiveOperationException {
    assertEquals(
      both(
        "SearchView[query=q, results=Page[items=[OrderView[sku=A, quantity=2], OrderView[sku=B, quantity=3]]," +
          " number=1, total=9]]"
      ),
      answers(
        "named",
        holder(
          "  Mapper<Order, OrderView> VIEW = map(Order.class).to(OrderView.class)" +
            ".set(OrderView::sku).from(Order::sku, Up::up);\n",
          "  Mapper<Search, SearchView> SEARCH = map(Search.class).to(SearchView.class)" +
            ".set(SearchView::results).from(Search::results, VIEW);\n"
        ),
        runs("say(() -> M.SEARCH.map(Samples.search()))")
      )
    );
  }

  @Test
  @DisplayName("explain says the mapper a from names converts each order of the page")
  void explainSaysEachValueInsideByTheMapper() throws ReflectiveOperationException {
    final var answers = answers(
      "explained",
      holder(
        "  Mapper<Order, OrderView> VIEW = map(Order.class).to(OrderView.class)" +
          ".set(OrderView::sku).from(Order::sku, Up::up);\n",
        "  Mapper<Search, SearchView> SEARCH = map(Search.class).to(SearchView.class)" +
          ".set(SearchView::results).from(Search::results, VIEW);\n"
      ),
      runs("M.SEARCH.explain().toString()")
    );
    for (final var answer : answers) {
      assertTrue(answer.contains("  results  Search.results, a Page<Order>; each Order by VIEW\n"), answer);
    }
  }

  @Test
  @DisplayName("mapStrict counts what is read inside the page, and refuses the order's property no view reads")
  void strictReadsInsideThePage() throws ReflectiveOperationException {
    assertEquals(
      both("refused: M.SEARCH does not use secret: mapStrict(...) uses everything of Search"),
      answers(
        "strict",
        new String[] {
          "$.M",
          "import static io.github.eschizoid.telescope.Telescope.mapStrict;\n" +
          "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
          "public interface M {\n" +
          "  Mapper<Search, SearchView> SEARCH = mapStrict(Search.class).to(SearchView.class);\n" +
          "}\n",
        },
        runs("say(() -> M.SEARCH.map(Samples.search()))")
      )
    );
  }

  @Test
  @DisplayName("the service a mapper named for the orders inside calls is asked for through the outer mapper")
  void serviceOfTheNamedMapperComesAlong() throws ReflectiveOperationException {
    final var answers = answers(
      "service",
      holder(
        "  Mapper<Order, OrderView> LABEL = map(Order.class).to(OrderView.class)" +
          ".set(OrderView::sku).fromService(Skus::label);\n",
        "  Mapper<Search, SearchView> SEARCH = map(Search.class).to(SearchView.class)" +
          ".set(SearchView::results).from(Search::results, LABEL);\n"
      ),
      runs("say(() -> M.SEARCH.with(new Skus()).map(Samples.search())), say(() -> M.SEARCH.map(Samples.search()))")
    );
    assertEquals(answers.get(0), answers.get(1));
    final var lines = answers.getFirst().lines().toList();
    assertEquals(
      "SearchView[query=q, results=Page[items=[OrderView[sku=#a, quantity=2], OrderView[sku=#b, quantity=3]]," +
        " number=1, total=9]]",
      lines.get(0)
    );
    assertTrue(lines.get(1).startsWith("refused: ") && lines.get(1).contains("Skus"), lines.get(1));
  }

  @Test
  @DisplayName("check names a value refused inside the page by its place, results.items[1].quantity")
  void checkNamesTheValueInsideThePage() throws ReflectiveOperationException {
    final var answers = answers(
      "check",
      holder("  Mapper<Search, SearchView> SEARCH = map(Search.class).to(SearchView.class);\n"),
      runs(
        "say(() -> switch (M.SEARCH.check(new Search(\"q\", Samples.page(\"x\")))) {\n" +
          "      case io.github.eschizoid.telescope.conversion.Checked.Accepted<?> a -> \"accepted\";\n" +
          "      case io.github.eschizoid.telescope.conversion.Checked.Refused<?> r -> r.problems().toString();\n" +
          "    })"
      )
    );
    assertEquals(answers.get(0), answers.get(1));
    assertTrue(answers.getFirst().contains("results.items[1].quantity"), answers.getFirst());
    assertFalse(answers.getFirst().contains("results.items[0]"), answers.getFirst());
  }

  @Test
  @DisplayName(
    "a mapper of the orders declared beside and not named stops the build, and the line it offers compiles and" +
      " converts through it"
  )
  void siblingMapperIsOfferedAndTheLineCompiles() throws ReflectiveOperationException {
    final var view =
      "  Mapper<Order, OrderView> VIEW = map(Order.class).to(OrderView.class)" +
      ".set(OrderView::sku).from(Order::sku, Up::up);\n";
    final var refused = answers(
      "sibling",
      holder(view, "  Mapper<Search, SearchView> SEARCH = map(Search.class).to(SearchView.class);\n"),
      runs("say(() -> M.SEARCH.map(Samples.search()))")
    );
    assertEquals(
      both(
        "refused: M.SEARCH cannot choose how to fill results: M.VIEW also maps Order to OrderView, and SEARCH" +
          " does not name it"
      ),
      refused
    );
    final var offered = ".set(SearchView::results).from(Search::results, VIEW)";
    assertEquals(
      both(
        "SearchView[query=q, results=Page[items=[OrderView[sku=A, quantity=2], OrderView[sku=B, quantity=3]]," +
          " number=1, total=9]]"
      ),
      answers(
        "offered",
        holder(view, "  Mapper<Search, SearchView> SEARCH = map(Search.class).to(SearchView.class)" + offered + ";\n"),
        runs("say(() -> M.SEARCH.map(Samples.search()))")
      )
    );
  }

  @Test
  @DisplayName("a mapper of another class named for the page is refused in the words a list's is")
  void mapperOfAnotherPairIsRefused() throws ReflectiveOperationException {
    assertEquals(
      both(
        "refused: M.SEARCH cannot convert results: the mapper from names takes Skus, and Search.results is a" +
          " Page<Order>"
      ),
      answers(
        "other",
        holder(
          "  Mapper<Skus, OrderView> OTHER = map(Skus.class).to(OrderView.class)" +
            ".set(OrderView::sku).to(\"x\").set(OrderView::quantity).to(1);\n",
          "  Mapper<Search, SearchView> SEARCH = map(Search.class).to(SearchView.class)" +
            ".set(SearchView::results).from(Search::results, OTHER);\n"
        ),
        runs("say(() -> M.SEARCH.map(Samples.search()))")
      )
    );
  }

  @Test
  @DisplayName(
    "a raw page is refused for saying nothing of what it holds, and a mapper of raw pages is neither offered nor" +
      " chosen"
  )
  void rawPageIsRefusedAndARawMapperIsNotOffered() throws ReflectiveOperationException {
    final var raw = new String[] {
      "$.RawSearch",
      "@SuppressWarnings(\"rawtypes\") public record RawSearch(String query, Page results) {}",
    };
    final var rawMapper =
      "  @SuppressWarnings(\"rawtypes\") Mapper<Page, Page> RAW = map(Page.class).to(Page.class);\n";
    assertEquals(
      both("refused: M.SEARCH cannot fill results: RawSearch.results is a Page that does not say what it holds"),
      bothColumns(
        PACKAGE + ".cgaraw",
        join(
          MODELS,
          raw,
          holder(rawMapper, "  Mapper<RawSearch, SearchView> SEARCH = map(RawSearch.class).to(SearchView.class);\n"),
          runs("say(() -> M.SEARCH.map(new RawSearch(\"q\", Samples.page(\"3\"))))")
        ),
        ChainGenericArgumentsTest::run
      )
    );
    assertEquals(
      both("SearchView[query=q, results=Page[" + VIEWS + "]]"),
      answers(
        "rawBeside",
        holder(rawMapper, "  Mapper<Search, SearchView> SEARCH = map(Search.class).to(SearchView.class);\n"),
        runs("say(() -> M.SEARCH.map(Samples.search()))")
      )
    );
  }

  /** {@code more} beside the models every case compiles, with {@code holder} and {@code runs}. */
  private static List<String> answers(
    final String name,
    final String[] more,
    final String[] holder,
    final String[] runs
  ) throws ReflectiveOperationException {
    return bothColumns(PACKAGE + ".cga" + name, join(MODELS, more, holder, runs), ChainGenericArgumentsTest::run);
  }

  /**
   * A mapper of the orders that writes each sku in capitals, so an order it converts shows it ran.
   */
  private static final String VIEW =
    "  Mapper<Order, OrderView> VIEW = map(Order.class).to(OrderView.class)" +
    ".set(OrderView::sku).from(Order::sku, Up::up);\n";

  @Test
  @DisplayName(
    "a mapper a from names converts only the orders the page's type arguments type, and an order the page" +
      " holds as itself, or through a class of its own, maps by name"
  )
  void namedMapperConvertsOnlyWhereTheArgumentsType() throws ReflectiveOperationException {
    assertEquals(
      both(
        "Shown[results=Shelf[items=[OrderView[sku=A, quantity=2], OrderView[sku=B, quantity=3]]," +
          " best=OrderView[sku=a, quantity=2], box=BoxView[in=OrderView[sku=b, quantity=3]]]]"
      ),
      answers(
        "typed",
        new String[] {
          "$.Box",
          "public record Box(Order in) {}",
          "$.BoxView",
          "public record BoxView(OrderView in) {}",
          "$.Shelf",
          "public record Shelf<T>(java.util.List<T> items, Order best, Box box) {}",
          "$.ShelfDto",
          "public record ShelfDto<T>(java.util.List<T> items, OrderView best, BoxView box) {}",
          "$.Stock",
          "public record Stock(Shelf<Order> results) {}",
          "$.Shown",
          "public record Shown(ShelfDto<OrderView> results) {}",
        },
        holder(
          VIEW,
          "  Mapper<Stock, Shown> SEARCH = map(Stock.class).to(Shown.class).set(Shown::results).from(Stock::results, VIEW);\n"
        ),
        runs(
          "say(() -> M.SEARCH.map(new Stock(new Shelf<>(Samples.page(\"3\").items(), new Order(\"a\", \"2\", \"s\")," +
            " new Box(new Order(\"b\", \"3\", \"t\"))))).toString().replace(\"ShelfDto\", \"Shelf\"))"
        )
      )
    );
  }

  @Test
  @DisplayName(
    "of two pages a mapper of their orders is declared beside, the one no word names is offered, and each line" +
      " offered leads to the next until both convert"
  )
  void eachUnnamedPageIsOfferedInTurn() throws ReflectiveOperationException {
    final var more = new String[] {
      "$.Two",
      "public record Two(Page<Order> results, Page<Order> other) {}",
      "$.TwoView",
      "public record TwoView(PageDto<OrderView> results, PageDto<OrderView> other) {}",
    };
    final var run = runs("say(() -> M.SEARCH.map(new Two(Samples.page(\"3\"), Samples.page(\"3\"))))");
    final var none = "  Mapper<Two, TwoView> SEARCH = map(Two.class).to(TwoView.class)";
    assertEquals(
      both(
        "refused: M.SEARCH cannot choose how to fill results: M.VIEW also maps Order to OrderView, and SEARCH" +
          " does not name it"
      ),
      answers("twoNone", more, holder(VIEW, none + ";\n"), run)
    );
    final var results = ".set(TwoView::results).from(Two::results, VIEW)";
    assertEquals(
      both(
        "refused: M.SEARCH cannot choose how to fill other: M.VIEW also maps Order to OrderView, and SEARCH" +
          " does not name it"
      ),
      answers("twoResults", more, holder(VIEW, none + results + ";\n"), run)
    );
    final var capitals =
      "PageDto[items=[OrderView[sku=A, quantity=2], OrderView[sku=B, quantity=3]], number=1, total=9]";
    assertEquals(
      both("TwoView[results=" + capitals + ", other=" + capitals + "]"),
      answers("twoBoth", more, holder(VIEW, none + results + ".set(TwoView::other).from(Two::other, VIEW);\n"), run)
    );
  }

  @Test
  @DisplayName(
    "a mapper fits where one page of orders becomes pages of two classes, only one of them the mapper's, in one" +
      " generic object"
  )
  void oneSourceTypeBecomingTwoTargetsIsWalkedTwice() throws ReflectiveOperationException {
    assertEquals(
      both(
        "Pair[plain=Page[items=[Plain[sku=a], Plain[sku=b]], number=1, total=9], viewed=Page[items=[OrderView[" +
          "sku=A, quantity=2], OrderView[sku=B, quantity=3]], number=1, total=9]]"
      ),
      answers(
        "twice",
        new String[] {
          "$.Plain",
          "public record Plain(String sku) {}",
          "$.Pair",
          "public record Pair<A, B>(Page<A> plain, Page<B> viewed) {}",
          "$.Held",
          "public record Held(Pair<Order, Order> pair) {}",
          "$.HeldView",
          "public record HeldView(Pair<Plain, OrderView> pair) {}",
        },
        holder(
          VIEW,
          "  Mapper<Held, HeldView> SEARCH = map(Held.class).to(HeldView.class)" +
            ".set(HeldView::pair).from(Held::pair, VIEW);\n"
        ),
        runs("say(() -> M.SEARCH.map(new Held(new Pair<>(Samples.page(\"3\"), Samples.page(\"3\")))).pair())")
      )
    );
  }
}
