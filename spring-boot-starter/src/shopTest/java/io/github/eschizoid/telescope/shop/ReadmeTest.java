package io.github.eschizoid.telescope.shop;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.codegen.BridgeProcessor;
import io.github.eschizoid.telescope.codegen.ProcessorHarness;
import io.github.eschizoid.telescope.conversion.Mapper;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.annotation.processing.Processor;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The README held to the shop: each Java block is the shop's code, line for line, the two-column
 * block of classes is the shop's classes, each error the README shows is the one the processor
 * reports for the change the README describes, and the telescope column of the MapStruct table is
 * the shop's words.
 */
class ReadmeTest {

  static final Path ROOT = Path.of(System.getProperty("user.dir")).getParent();

  static final Path SHOP = ROOT.resolve("spring-boot-starter/src/shop/java/io/github/eschizoid/telescope/shop");

  static final Path TESTS = ROOT.resolve("spring-boot-starter/src/shopTest/java/io/github/eschizoid/telescope/shop");

  /** The processors the build runs; a processor instance serves one compilation. */
  static List<Processor> processors() {
    return List.of(new BridgeProcessor());
  }

  /** The words before each Java block that shows part of the mapper interface. */
  private static final List<String> MAPPER_BLOCKS = List.of(
    "stores an order, and the customer gets a receipt",
    "a mapper needs no words at all",
    "you say where each one goes"
  );

  /** The words before the block that changes an order. */
  private static final String CHANGES = "writes only what was sent:";

  private static String readme() throws IOException {
    return Files.readString(ROOT.resolve("README.md"));
  }

  private static String source(final String name) throws IOException {
    return Files.readString(SHOP.resolve(name + ".java"));
  }

  @Test
  @DisplayName("each mapper block is the shop's mapper interface in order, and every line of it is in one of them")
  void mapperBlocksAreTheShopsMappers() throws IOException {
    final var readme = readme();
    final var mappers = source("OrderMappers");
    final var shown = new StringBuilder();
    for (final var marker : MAPPER_BLOCKS) {
      final var block = fenceAfter(readme, marker);
      assertInOrder(block.lines().toList(), squashed(mappers), "the block after '" + marker + "'");
      shown.append(squashed(block));
    }
    shown.append(squashed(fenceAfter(readme, CHANGES)));
    for (final var line : ownLines(mappers)) {
      assertThat(shown.toString()).as("the README shows no line of OrderMappers: %s", line).contains(squashed(line));
    }
  }

  @Test
  @DisplayName("the block with every word is the shop's shipping mapper, line for line in both directions")
  void everyWordBlockIsTheShopsShippingMapper() throws IOException {
    final var readme = readme();
    final var block = fenceAfter(readme, "One mapper, and each line says one thing");
    final var mappers = source("ShippingMappers");
    assertInOrder(block.lines().toList(), squashed(mappers), "the block with every word");
    final var own = ownLines(mappers);
    assertInOrder(own.subList(1, own.size()), squashed(block), "ShippingMappers");
    assertThat(readme.replaceAll("\\s+", " ")).contains(
      "A handful of words write any mapper: `map`, `to`, `set`, `from`, `using`, `each` and `orElse`."
    );
  }

  @Test
  @DisplayName(
    "the block that changes an order is the shop's two records and two updaters, and the call the picture runs"
  )
  void changesBlockIsTheShopsUpdaters() throws IOException {
    final var parts = fenceAfter(readme(), CHANGES).split("\n\n");
    assertThat(parts).hasSize(4);
    final var records = parts[0].lines().toList();
    assertThat(records).hasSize(2);
    assertThat(squashed(records.getFirst())).isEqualTo(squashed(source("OrderChanges")));
    assertThat(squashed(records.getLast())).isEqualTo(squashed(source("ItemChange")));
    final var mappers = squashed(source("OrderMappers"));
    assertThat(mappers).contains(squashed(parts[1]), squashed(parts[2]));
    final var test = Files.readString(TESTS.resolve("ChangingAnOrderTest.java"));
    assertThat(squashed(test)).contains(squashed("OrderMappers." + parts[3].strip()));
  }

  @Test
  @DisplayName("the first call is the one a test runs, on one order and on a stream of them")
  void firstCallIsTheOneATestRuns() throws IOException {
    final var readme = readme();
    final var test = squashed(Files.readString(TESTS.resolve("ChangingAnOrderTest.java")));
    for (final var line : List.of(
      "Receipt receipt = OrderMappers.RECEIPT.map(order);",
      "List<Receipt> receipts = orders.stream().map(OrderMappers.RECEIPT).toList();"
    )) {
      assertThat(readme).contains(line);
      assertThat(test).contains(squashed(line));
    }
  }

  @Test
  @DisplayName("the service block is the shop's service, line for line in both directions")
  void serviceBlockIsTheShopsService() throws IOException {
    final var block = fenceAfter(readme(), "your service says what it does");
    final var service = source("Checkouts");
    assertInOrder(block.lines().toList(), squashed(service), "the service block");
    assertInOrder(ownLines(service), squashed(block), "Checkouts");
  }

  @Test
  @DisplayName(
    "the two-column block shows the order's fields on the left and the receipt and the pick list on the right, as" +
      " the shop declares them"
  )
  void classBlockIsTheShopsClasses() throws IOException {
    final var readme = readme();
    final var start = readme.indexOf("```java\nclass Order {");
    assertThat(start).as("the README has no two-column block").isNotNegative();
    final var block = readme.substring(start + "```java\n".length(), readme.indexOf("\n```", start));
    final var lines = block.lines().toList();
    final var column = lines.getFirst().indexOf("record Receipt(");
    final var left = new ArrayList<String>();
    final var right = new ArrayList<String>();
    for (final var line : lines) {
      left.add(line.substring(0, Math.min(column, line.length())));
      right.add(line.length() > column ? line.substring(column) : "");
    }
    final var order = source("Order");
    assertInOrder(left, squashed(order), "the left column");
    final var fields = squashed(String.join("\n", left));
    for (final var line : ownLines(order)) {
      if (FIELD.matcher(line).matches()) assertThat(fields)
        .as("the left column has no field %s", line)
        .contains(squashed(line));
    }
    final var records = squashed(source("Receipt")) + squashed(source("PickList")) + squashed(source("Picked"));
    assertThat(squashed(String.join("\n", right))).isEqualTo(records);
  }

  @Test
  @DisplayName("a giftNote added to the receipt fails the build with the error the README shows")
  void aNewReceiptPropertyStopsTheBuild() throws IOException {
    assertThat(errors("", UnaryOperator.identity())).isEmpty();
    final var shown = textFenceAfter(readme(), "someone adds `giftNote` to the receipt");
    assertThat(
      errors("Receipt", receipt ->
        replaceOnce(receipt, "  BigDecimal total\n", "  BigDecimal total,\n  String giftNote\n")
      )
    ).containsExactly(shown);
  }

  @Test
  @DisplayName("a status nobody maps fails the build with the error the README shows")
  void aNewStatusStopsTheBuild() throws IOException {
    final var readme = readme();
    assertThat(readme.replaceAll("\\s+", " ")).contains("someone adds `REFUNDED` to `Status`");
    final var shown = textFenceAfter(readme, "nobody maps it, the build stops");
    assertThat(
      errors("Status", status -> replaceOnce(status, "  DELETED,\n", "  DELETED,\n  REFUNDED,\n"))
    ).containsExactly(shown);
  }

  @Test
  @DisplayName("each telescope word in the MapStruct table is one the shop's mappers write")
  void mapStructTableUsesTheShopsWords() throws IOException {
    final var readme = readme();
    final var section = readme.substring(readme.indexOf("## Coming from MapStruct"));
    final var table = section.substring(0, section.indexOf("\n\n", section.indexOf("\n|")));
    final var mappers = squashed(source("OrderMappers")) + squashed(source("ShippingMappers"));
    var words = 0;
    for (final var row : table.lines().toList()) {
      final var cells = row.split("\\|");
      if (cells.length < 3) continue;
      final var telescope = cells[2].strip();
      if (!telescope.startsWith("`.")) continue;
      words++;
      assertThat(mappers).as("the shop's mappers have no %s", telescope).contains(squashed(telescope.replace("`", "")));
    }
    assertThat(words).isEqualTo(7);
  }

  @Test
  @DisplayName("two payment cases the build cannot tell apart stop it, as the README says")
  void indistinctPaymentCasesStopTheBuild() throws IOException {
    assertThat(readme().replaceAll("\\s+", " ")).contains(
      "Two payment cases it cannot tell apart stop the build too.** Give `Card` an `email` and it fits both `CardView`" +
        " and `PayPalView`, so the build asks you to choose."
    );
    assertThat(
      errors("Card", card -> replaceOnce(card, "record Card(String last4)", "record Card(String last4, String email)"))
    ).anySatisfy(error -> assertThat(error).contains("Card of Payment could become CardView or PayPalView"));
  }

  @Test
  @DisplayName("a mapper another one needs but does not name stops the build, which shows the line to write")
  void anUnnamedMapperStopsTheBuildWithTheLineToWrite() throws IOException {
    assertThat(readme().replaceAll("\\s+", " ")).contains(
      "**Nested values map by their names unless you name a mapper for them.**",
      "Leave `each(...)` out, and the build stops and shows you the line to write."
    );
    assertThat(errors("OrderMappers", mappers -> replaceOnce(mappers, ".each(Order::getItems, ITEM)", ""))).anySatisfy(
      error -> assertThat(error).contains("each(Order::getItems, ITEM)")
    );
  }

  @Test
  @DisplayName("the block that hands a mapper its objects is the test that does so without Spring")
  void handedObjectsBlockIsTheTestWithoutSpring() throws IOException {
    final var readme = readme();
    final var block = fenceAfter(readme, "as in a test, you do it yourself");
    final var test = squashed(Files.readString(TESTS.resolve("WithoutSpringTest.java")));
    assertInOrder(block.lines().toList(), test, "the test without Spring");
    assertThat(test).contains(squashed("OrderMappers.ORDER.with(new Catalog(), new Pricing())"));
    final var types = fenceAfter(readme, "record PickList(String number").lines().toList();
    assertThat(types).hasSize(3);
    assertThat(squashed(types.get(1))).isEqualTo(squashed(source("CartItem")));
    assertThat(squashed(types.getFirst())).isEqualTo(squashed(source("Checkout")));
    final var item = squashed(source("Item"));
    for (final var field : List.of("String sku;", "int quantity;", "BigDecimal price;")) {
      assertThat(types.getLast()).contains(field);
      assertThat(item).contains(squashed(field));
    }
  }

  @Test
  @DisplayName("the typed path the README shows underneath its mappers is the one a test runs")
  void underneathBlockIsARunPath() throws IOException {
    final var block = fenceAfter(readme(), "reaches every value at its end, through lists too");
    final var test = Files.readString(TESTS.resolve("EmailsTest.java"));
    assertInOrder(block.lines().toList(), squashed(test), "the typed path");
    assertThat(squashed(block)).contains(
      squashed("traverse(Company::departments, Department::teams, Team::users, User::email)")
    );
  }

  @Test
  @DisplayName("Gradle writes the generated mappers where the README says")
  void generatedCodeLandsWhereTheReadmeSays() throws IOException {
    assertThat(readme().replaceAll("\\s+", " ")).contains(
      "Gradle writes it under `build/generated/sources/annotationProcessor`"
    );
    assertThat(
      Path.of(System.getProperty("user.dir")).resolve(
        "build/generated/sources/annotationProcessor/java/shop/io/github/eschizoid/telescope/shop/OrderMappers_RECEIPT.java"
      )
    ).exists();
  }

  @Test
  @DisplayName("without the processor a mapper still runs, and logs a warning naming its field with its package")
  void withoutTheProcessorAMapperWarnsNamingItsField() throws Exception {
    assertThat(readme().replaceAll("\\s+", " ")).contains(
      "Without the processor the mappers still run, at 1.1 to 1.8 times MapStruct's time, and nothing is checked until" +
        " one is first used." +
        " Each logs a warning with its full name"
    );
    final var messages = warningsWithoutTheProcessor();
    assertThat(messages).anySatisfy(message ->
      assertThat(message).startsWith("The mapper plain.OrderMappers.RECEIPT (Order → Receipt) has no generated code")
    );
  }

  /**
   * What the shop's mappers log when they run with no processor: the shop compiled without it into
   * a package of its own, so the processed classes on this class path do not stand in for these,
   * and the receipt mapper run once.
   */
  static List<String> warningsWithoutTheProcessor() throws Exception {
    final var sources = new ArrayList<JavaFileObject>();
    try (Stream<Path> files = Files.list(SHOP)) {
      for (final var file : files.filter(Files::isRegularFile).sorted().toList()) {
        final var name = file.getFileName().toString().replace(".java", "");
        if (name.equals("Checkouts")) continue;
        // In a package of its own, so the processed classes on this class path do not stand in for
        // these, with the interface public, so this test can read its field.
        final var text = Files.readString(file)
          .replace("package io.github.eschizoid.telescope.shop;", "package plain;")
          .replace("\ninterface OrderMappers {", "\npublic interface OrderMappers {");
        sources.add(ProcessorHarness.source("plain." + name, text));
      }
    }
    final var compiled = ProcessorHarness.compileFully(List.of(), List.of(), sources.toArray(JavaFileObject[]::new));
    assertThat(compiled.success()).as(compiled.errorMessages()).isTrue();
    final var dir = Files.createTempDirectory("unprocessed-shop");
    for (final var e : compiled.classes().entrySet()) {
      final var file = dir.resolve(e.getKey().replace('.', '/') + ".class");
      Files.createDirectories(file.getParent());
      Files.write(file, e.getValue());
    }
    final var messages = new ArrayList<String>();
    final var handler = new Handler() {
      @Override
      public void publish(final LogRecord record) {
        messages.add(new SimpleFormatter().formatMessage(record));
      }

      @Override
      public void flush() {}

      @Override
      public void close() {}
    };
    final var logger = Logger.getLogger("io.github.eschizoid.telescope");
    logger.addHandler(handler);
    try (final var loader = new URLClassLoader(new URL[] { dir.toUri().toURL() }, ReadmeTest.class.getClassLoader())) {
      final var receipt = (Mapper<?, ?>) loader.loadClass("plain.OrderMappers").getField("RECEIPT").get(null);
      assertThat(receipt.map(null)).isNull();
    } finally {
      logger.removeHandler(handler);
    }
    return messages;
  }

  /** A model for the conversions both forms generate: flat, nested, and every container. */
  private static final List<JavaFileObject> SHAPES = List.of(
    ProcessorHarness.source(
      "eq.Flat",
      "package eq; public record Flat(String a, int b, long c, double d, boolean e) {}"
    ),
    ProcessorHarness.source(
      "eq.FlatView",
      "package eq; public record FlatView(String a, int b, long c, double d, boolean e) {}"
    ),
    ProcessorHarness.source("eq.Member", "package eq; public record Member(String name, int age) {}"),
    ProcessorHarness.source("eq.MemberView", "package eq; public record MemberView(String name, int age) {}"),
    ProcessorHarness.source(
      "eq.Team",
      """
      package eq;
      import java.util.*;
      public record Team(String name, Member lead, List<Member> members, Set<Member> set, Map<String, Member> byName,
          Optional<Member> deputy) {}
      """
    ),
    ProcessorHarness.source(
      "eq.TeamView",
      """
      package eq;
      import java.util.*;
      public record TeamView(String name, MemberView lead, List<MemberView> members, Set<MemberView> set,
          Map<String, MemberView> byName, Optional<MemberView> deputy) {}
      """
    ),
    ProcessorHarness.source(
      "eq.BridgeMappers",
      """
      package eq;
      import static io.github.eschizoid.telescope.Telescope.mapperForward;
      import io.github.eschizoid.telescope.annotations.Bridge;
      import io.github.eschizoid.telescope.conversion.Mapper;
      public final class BridgeMappers {
        private BridgeMappers() {}
        @Bridge public static final Mapper<Flat, FlatView> FLAT = mapperForward(Flat.class, FlatView.class);
        @Bridge public static final Mapper<Team, TeamView> TEAM = mapperForward(Team.class, TeamView.class);
      }
      """
    ),
    ProcessorHarness.source(
      "eq.ChainMappers",
      """
      package eq;
      import static io.github.eschizoid.telescope.Telescope.map;
      import io.github.eschizoid.telescope.conversion.Mapper;
      public interface ChainMappers {
        Mapper<Flat, FlatView> FLAT = map(Flat.class).to(FlatView.class);
        Mapper<Team, TeamView> TEAM = map(Team.class).to(TeamView.class);
      }
      """
    )
  );

  @Test
  @DisplayName(
    "a chain generates the same forward conversion, statement for statement, as the @Bridge field the benchmarks" +
      " measure, with catches that name where a refused value was sent"
  )
  void aChainGeneratesTheBridgesCode() throws IOException {
    assertThat(readme().replaceAll("\\s+", " ")).contains(
      "The generated code takes 0.91 to 1.14 times MapStruct's time in [the" +
        " benchmarks](docs/perf-mapstruct-comparison.md): faster on a set of 100, slower on a flat record, and the same" +
        " memory."
    );
    final var compiled = ProcessorHarness.compileFully(processors(), List.of(), SHAPES.toArray(JavaFileObject[]::new));
    assertThat(compiled.success()).as(compiled.errorMessages()).isTrue();
    final var names = Map.of(
      "FlatToFlatViewBridge",
      "ChainMappers_FLAT",
      "TeamToTeamViewBridge",
      "ChainMappers_TEAM",
      "MemberToMemberViewBridge",
      "ChainMappers_TEAM_MemberToMemberView"
    );
    for (final var name : names.entrySet()) {
      final var bridge = compiled.generated().get("eq." + name.getKey());
      final var chain = compiled.generated().get("eq." + name.getValue());
      assertThat(bridge).as("%s in %s", name.getKey(), compiled.generated().keySet()).isNotNull();
      assertThat(chain).as("%s in %s", name.getValue(), compiled.generated().keySet()).isNotNull();
      var renamed = bridge;
      for (final var other : names.entrySet()) renamed = renamed.replace(other.getKey(), other.getValue());
      final var placed = conversion(chain);
      assertThat(placed.stream().map(ReadmeTest::withoutPlaces).toList()).isEqualTo(conversion(renamed));
      if (name.getValue().equals("ChainMappers_TEAM")) assertThat(String.join("\n", placed)).contains(
        "ContainerCopy.under(__refusedValue, \"lead\")",
        "ContainerCopy.refusedAt(__refusedValue, __index)",
        "ContainerCopy.refusedAt(__refusedValue, e.getKey())"
      );
    }
    // The containers convert in helpers of their own, which the comparison covers too.
    assertThat(conversion(compiled.generated().get("eq.ChainMappers_TEAM"))).hasSizeGreaterThan(1);
  }

  /** A refusal a catch names on its way out: under the property, or at the element's position. */
  private static final String REFUSED = "io\\.github\\.eschizoid\\.telescope\\.conversion\\.RefusedValueException";

  private static final String COPY = "io\\.github\\.eschizoid\\.telescope\\.conversion\\.ContainerCopy";

  /** The catch a chain adds for its refusal of a null into a primitive, under the property. */
  private static final String NEEDED_UNDER =
    "(?:\\s*catch \\(final java\\.lang\\.IllegalArgumentException __needed\\) \\{ throw " +
    COPY +
    "\\.under\\(__needed, \"\\w+\"\\);\\s*\\})?";

  /** The same catch in an element loop, at the element's position. */
  private static final String NEEDED_AT =
    "(?: catch \\(final java\\.lang\\.IllegalArgumentException __needed\\) \\{\n *throw " +
    COPY +
    "\\.at\\(__needed, [^\n]*\\);\n *\\})?";

  /**
   * {@code method}, generated code of a chain, without the catches that name where a refused value
   * was sent: a property's conversion caught in a switch that yields it, and an element's in the
   * loop converting it. A catch costs nothing until something is thrown.
   */
  private static String withoutPlaces(final String method) {
    return method
      .replaceAll(
        "switch \\(0\\) \\{ default -> \\{ try \\{ yield ([^\n]*?);\\s*\\} catch \\(final " +
          REFUSED +
          " __refusedValue\\) \\{ throw " +
          COPY +
          "\\.under\\(__refusedValue, \"\\w+\"\\);\\s*\\}" +
          NEEDED_UNDER +
          " \\} \\}",
        "$1"
      )
      .replaceAll("(?m)^ *var __index = 0;\n", "")
      .replaceAll(
        "for \\(final var (\\w+) : ([^\n]*)\\) \\{\n *try \\{\n *([^\n]*);\n *\\} catch \\(final " +
          REFUSED +
          " __refusedValue\\) \\{\n *throw " +
          COPY +
          "\\.refusedAt\\(__refusedValue, [^\n]*\\);\n *\\}" +
          NEEDED_AT +
          "\n(?: *__index\\+\\+;\n)? *\\}",
        "for (final var $1 : $2) $3;"
      );
  }

  /** The static forward method of a generated class and the helpers it calls, in order. */
  private static List<String> conversion(final String generated) {
    final var methods = new ArrayList<String>();
    final var start = Pattern.compile(
      "(?m)^  (public|private) static [^=\\n]* (forward|__fwd_\\w*|__forward\\w*)\\(final [^\\n]*\\{$"
    ).matcher(generated);
    while (start.find()) {
      final var end = generated.indexOf("\n  }\n", start.start());
      methods.add(generated.substring(start.start(), end + 4));
    }
    assertThat(methods).as("no forward method in:\n%s", generated).isNotEmpty();
    return methods;
  }

  /**
   * The errors the processor reports for the shop's model, with {@code change} applied to the
   * source of the class {@code changed}. The service, which needs Lombok, is left out; no mapper
   * reads it.
   */
  private static List<String> errors(final String changed, final UnaryOperator<String> change) throws IOException {
    return diagnostics(Map.of(changed, change), List.of(), Diagnostic.Kind.ERROR);
  }

  /**
   * The diagnostics of {@code kind} the processor reports for the shop's model, with each change
   * applied to the source of the class it is keyed by, and {@code extra} sources compiled beside
   * it, each as the processor wrote it: javac indents every line after the first by two spaces of
   * its own, which is taken off. The service, which needs Lombok, is left out; no mapper reads it.
   */
  static List<String> diagnostics(
    final Map<String, UnaryOperator<String>> changes,
    final List<JavaFileObject> extra,
    final Diagnostic.Kind kind
  ) throws IOException {
    final var sources = new ArrayList<JavaFileObject>(extra);
    try (Stream<Path> files = Files.list(SHOP)) {
      for (final var file : files.filter(Files::isRegularFile).sorted().toList()) {
        final var name = file.getFileName().toString().replace(".java", "");
        if (name.equals("Checkouts")) continue;
        var text = Files.readString(file);
        if (changes.containsKey(name)) text = changes.get(name).apply(text);
        sources.add(ProcessorHarness.source("io.github.eschizoid.telescope.shop." + name, text));
      }
    }
    final var compiled = ProcessorHarness.compileFully(processors(), List.of(), sources.toArray(JavaFileObject[]::new));
    return compiled
      .diagnostics()
      .stream()
      .filter(d -> d.getKind() == kind)
      .map(d -> d.getMessage(Locale.ROOT).replace("\n  ", "\n"))
      .toList();
  }

  static String replaceOnce(final String text, final String target, final String replacement) {
    assertThat(text.split(Pattern.quote(target), -1)).as("one '%s' in the shop's source", target).hasSize(2);
    return text.replace(target, replacement);
  }

  private static final Pattern FIELD = Pattern.compile("[A-Z][\\w<>, ]* \\w+;( //.*)?");

  /**
   * Each of {@code lines}, squashed, is in {@code text} after the one before it; an ellipsis in a
   * line stands for code it leaves out.
   */
  static void assertInOrder(final List<String> lines, final String text, final String what) {
    var at = 0;
    for (final var line : lines) {
      for (final var code : squashed(line).split("…")) {
        if (code.isEmpty() || code.chars().allMatch(c -> c == '}')) continue;
        final var found = text.indexOf(code, at);
        assertThat(found)
          .as("%s shows what the shop does not, or out of order: %s", what, line.strip())
          .isNotNegative();
        at = found + code.length();
      }
    }
  }

  /**
   * The code lines of a source: not blank, a comment, an import, the package or a closing brace.
   */
  static List<String> ownLines(final String source) {
    final var own = new ArrayList<String>();
    for (final var line : source.lines().toList()) {
      final var code = line.strip();
      if (
        !(code.isEmpty() ||
          code.startsWith("/*") ||
          code.startsWith("*") ||
          code.startsWith("//") ||
          code.startsWith("import ") ||
          code.startsWith("package ") ||
          code.equals("}") ||
          code.equals(");"))
      ) own.add(code);
    }
    return own;
  }

  /** The body of the first Java fence after {@code marker}, wherever the prose wraps it. */
  static String fenceAfter(final String readme, final String marker) {
    final var said = Pattern.compile(Pattern.quote(marker).replace(" ", "\\E\\s+\\Q")).matcher(readme);
    assertThat(said.find()).as("the README no longer says: %s", marker).isTrue();
    final var start = readme.indexOf("```java\n", said.end()) + "```java\n".length();
    return readme.substring(start, readme.indexOf("\n```", start));
  }

  /**
   * The body of the first fence of any language after {@code marker}, wherever the prose wraps it.
   */
  static String textFenceAfter(final String readme, final String marker) {
    final var said = Pattern.compile(Pattern.quote(marker).replace(" ", "\\E\\s+\\Q")).matcher(readme);
    assertThat(said.find()).as("the README no longer says: %s", marker).isTrue();
    final var start = readme.indexOf('\n', readme.indexOf("```", said.end())) + 1;
    return readme.substring(start, readme.indexOf("\n```", start));
  }

  /**
   * {@code code} with its comments, imports, package and {@code final} modifiers taken out, and
   * then every space, a trailing comma before a closing bracket and a comma that ends it, so a line
   * the README writes as one reads as the source's over several, however the formatter broke it.
   */
  static String squashed(final String code) {
    return code
      .replaceAll("(?s)/\\*.*?\\*/", "")
      .replaceAll("//[^\\n]*", "")
      .replaceAll("(?m)^\\s*(import|package) [^\\n]*$", "")
      .replace("final ", "")
      .replaceAll("\\s+", "")
      .replaceAll(",([})])", "$1")
      .replaceAll(",$", "");
  }
}
