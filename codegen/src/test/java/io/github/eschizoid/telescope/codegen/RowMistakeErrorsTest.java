package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.codegen.ProcessorHarness.Compilation;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.Processor;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedAnnotationTypes;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.TypeElement;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The common mistakes in a row of a mapper call, each compiled as the row of a {@code @Bridge}
 * field with every telescope processor on the path: the first error is on the row's line and names
 * the property, the side or the type that is wrong. Where javac rejects the row on its own, as it
 * does for a call no processor reads, the start of javac's message is the one the "Reading a
 * compile error" section of {@code docs/type-conversion.md} quotes, so that section fails here when
 * javac's wording changes. Each mistake has its corrected row beside it, which compiles, so the
 * error is the mistake's and not the model's.
 */
class RowMistakeErrorsTest {

  private static final String MODEL = """
    package shop;
    import java.math.BigDecimal;
    record Address(String city) {}
    record Customer(String name, Address address) {}
    record Order(String number, BigDecimal total, Customer customer, String note, int count) {}
    record OrderDto(String number, String total, String customerName, String city, String note, String code) {}
    record Page<T>(java.util.List<T> items) {}
    record Shelf(Page<Address> page) {}
    record ShelfDto(String city) {}
    record Invoice(String number) {}
    record InvoiceDto(String number) {}
    record OrderChanges(String note) {}
    class OrderEntity {
      private String number;
      private String note;
      public String getNumber() { return number; }
      public void setNumber(String v) { number = v; }
      public String getNote() { return note; }
      public void setNote(String v) { note = v; }
    }
    final class Totals {
      static String text(BigDecimal b) { return b == null ? null : b.toPlainString(); }
      static BigDecimal parse(String s) { return s == null ? null : new BigDecimal(s); }
    }
    final class Codes {
      static String text(BigDecimal b) { return b == null ? null : b.toPlainString(); }
      static BigDecimal parse(String s) { return s == null ? null : new BigDecimal(s); }
      static BigDecimal parse(char[] s) { return s == null ? null : new BigDecimal(s); }
      static String text(Object o, int width) { return String.valueOf(o); }
      static String label(int count) { return Integer.toString(count); }
    }
    final class Notes {}
    interface Shapes { record Spot(String city) {} }
    """;

  private static final String HEAD = """
    package shop;
    import static io.github.eschizoid.telescope.Telescope.path;
    import static io.github.eschizoid.telescope.mapping.Mapping.*;
    import io.github.eschizoid.telescope.Telescope;
    import io.github.eschizoid.telescope.annotations.Bridge;
    import io.github.eschizoid.telescope.conversion.*;
    class Mappers {
    """;

  private static final String FORWARD =
    "ForwardMapper<Order, OrderDto> M = Telescope.mapperForward(Order.class, OrderDto.class,";

  private static final String SHELF =
    "ForwardMapper<Shelf, ShelfDto> M = Telescope.mapperForward(Shelf.class, ShelfDto.class,";

  private static final String MAPPER = "Mapper<Order, OrderDto> M = Telescope.mapper(Order.class, OrderDto.class,";

  private static final String EDITS =
    "EditMapper<OrderChanges, OrderEntity> M = Telescope.edits(OrderChanges.class, OrderEntity.class,";

  @Test
  @DisplayName("a row converting a property into one of another type is reported on the row, naming both types")
  void wrongTargetType() {
    final var mistake = bridge(FORWARD, "to(Order::customer, OrderDto::customerName)");
    assertFirstErrorOnRow(mistake, "field 'customer' has incompatible types (shop.Customer vs java.lang.String)");
    assertCompiles(bridge(FORWARD, "to(path(Order::customer, Customer::name), OrderDto::customerName)"));
  }

  @Test
  @DisplayName("a lambda where a row names a property asks for a method reference of the side it reads")
  void lambdaForAnAccessor() {
    final var mistake = bridge(FORWARD, "to(o -> o.number(), OrderDto::note)");
    assertFirstErrorOnRow(
      mistake,
      "to(...) names the property it reads with a method reference of Order, as Order::number"
    );
    assertCompiles(bridge(FORWARD, "to(Order::number, OrderDto::note)"));
  }

  @Test
  @DisplayName("javac's own error for a lambda where a row names a property is the one the docs quote")
  void lambdaForAnAccessorInJavacsWords() {
    final var plain = plain(FORWARD, "to(o -> o.number(), OrderDto::note)");
    assertFirstErrorOnRow(plain, "cannot find symbol");
    assertDocuments("cannot find symbol");
    // The command line names the type by its simple name, and the compiler API by its full one.
    assertTrue(firstError(plain).getMessage(Locale.ROOT).contains("location: variable o of type java.lang.Object"));
    assertDocuments("location: variable o of type Object");
  }

  @Test
  @DisplayName("a row reading a class the mapper does not convert names the class it reads instead")
  void getterOfAnotherSourceClass() {
    final var mistake = bridge(FORWARD, "to(Invoice::number, OrderDto::note)");
    assertFirstErrorOnRow(mistake, "this row reads Invoice::number, which is not a property of Order");
  }

  @Test
  @DisplayName("a row writing a class the mapper does not build names the class it writes instead")
  void getterOfAnotherTargetClass() {
    final var mistake = bridge(FORWARD, "to(Order::note, InvoiceDto::number)");
    assertFirstErrorOnRow(mistake, "this row reads InvoiceDto::number, which is not a property of OrderDto");
  }

  @Test
  @DisplayName("a via row naming a class with no forward is reported on the row, naming the property")
  void viaClassWithoutForwardOrBackward() {
    final var mistake = bridge(FORWARD, "via(Order::note, OrderDto::note, Notes.class)");
    assertFirstErrorOnRow(mistake, "via(...) of 'note': shop.Notes declares no forward");
  }

  @Test
  @DisplayName("a compute function that does not take the source names the property and what it takes")
  void computeFunctionOfTheWrongShape() {
    final var mistake = bridge(FORWARD, "compute(OrderDto::note, Totals::text)");
    assertFirstErrorOnRow(mistake, "compute(...) fills 'note' from Totals::text, which takes BigDecimal");
  }

  @Test
  @DisplayName("a path whose steps do not chain names the step and the class it should read")
  void pathThatDoesNotChain() {
    final var mistake = bridge(FORWARD, "to(path(Order::customer, Address::city), OrderDto::city)");
    assertFirstErrorOnRow(
      mistake,
      "path(...) does not chain: Order::customer gives Customer, so the step after it reads a property of" +
        " Customer, and Address::city reads one of Address"
    );
    assertCompiles(bridge(FORWARD, "to(path(Order::customer, Customer::address, Address::city), OrderDto::city)"));
    assertDocuments("error: " + firstError(mistake).getMessage(Locale.ROOT) + "\n");
  }

  @Test
  @DisplayName("a path through a generic class names the step's type with the arguments the path gives it")
  void pathThroughAGenericClass() {
    final var mistake = bridge(SHELF, "to(path(Shelf::page, Page::items, Address::city), ShelfDto::city)");
    assertFirstErrorOnRow(
      mistake,
      "path(...) does not chain: Page::items gives List<Address>, so the step after it reads a property of" +
        " List<Address>, and Address::city reads one of Address"
    );
  }

  @Test
  @DisplayName("a path through a class another processor writes in the same round compiles")
  void pathThroughAClassAnotherProcessorWrites() {
    final var compilation = compileWritingFirst(
      Map.of("gm.GenPerson", "package gm; public class GenPerson extends m.Base {}"),
      BASE,
      ProcessorHarness.source("gm.Team", "package gm; public record Team(String number, GenPerson lead) {}"),
      ProcessorHarness.source("gm.TeamDto", "package gm; public record TeamDto(String number, String leadName) {}"),
      ProcessorHarness.source(
        "gm.Mappers",
        """
        package gm;
        import static io.github.eschizoid.telescope.Telescope.path;
        import static io.github.eschizoid.telescope.mapping.Mapping.*;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.annotations.Bridge;
        import io.github.eschizoid.telescope.conversion.*;
        import m.Base;
        public final class Mappers {
          @Bridge
          static final ForwardMapper<Team, TeamDto> M = Telescope.mapperForward(Team.class, TeamDto.class,
            to(path(Team::lead, Base::getName), TeamDto::leadName));
        }
        """
      )
    );
    assertTrue(compilation.success(), compilation::errorMessages);
  }

  /** A bean with a name, which the classes another processor writes in these tests extend. */
  private static final JavaFileObject BASE = ProcessorHarness.source(
    "m.Base",
    """
    package m;
    public class Base {
      private String name;
      public String getName() { return name; }
      public void setName(String v) { name = v; }
    }
    """
  );

  @Test
  @DisplayName("a function's class named by a single-type import of a class another processor writes compiles")
  void functionClassImportedFromAWrittenClass() {
    final var compilation = compileWritingFirst(
      Map.of(
        "gm.Texts",
        """
        package gm;
        public final class Texts {
          public static String text(java.math.BigDecimal b) { return null; }
          public static java.math.BigDecimal parse(String s) { return null; }
        }
        """
      ),
      ProcessorHarness.source(
        "k.Model",
        """
        package k;
        import java.math.BigDecimal;
        record Order(BigDecimal total) {}
        record OrderDto(String total) {}
        final class Texts {
          static String text(String s) { return s; }
          static String parse(String s) { return s; }
        }
        """
      ),
      bridgeMappers("to(Order::total, OrderDto::total, Texts::text, Texts::parse)", "import gm.Texts;\n")
    );
    assertTrue(compilation.success(), compilation::errorMessages);
  }

  /**
   * {@code k.Mappers}, a {@code @Bridge} field of {@code Order} to {@code OrderDto} holding {@code
   * row}.
   */
  private static JavaFileObject bridgeMappers(final String row, final String imports) {
    return ProcessorHarness.source(
      "k.Mappers",
      "package k;\n" +
        "import static io.github.eschizoid.telescope.mapping.Mapping.*;\n" +
        "import io.github.eschizoid.telescope.Telescope;\n" +
        "import io.github.eschizoid.telescope.annotations.Bridge;\n" +
        "import io.github.eschizoid.telescope.conversion.*;\n" +
        imports +
        "final class Mappers {\n" +
        "  @Bridge\n" +
        "  static final Mapper<Order, OrderDto> M = Telescope.mapper(Order.class, OrderDto.class,\n" +
        "    " +
        row +
        ");\n" +
        "}\n"
    );
  }

  /**
   * {@code sources} compiled with every processor a build finds, after one writing {@code written}.
   */
  private static Compilation compileWritingFirst(final Map<String, String> written, final JavaFileObject... sources) {
    final var processors = new ArrayList<Processor>();
    processors.add(new WritesInTheFirstRound(written));
    ServiceLoader.load(Processor.class, RowMistakeErrorsTest.class.getClassLoader()).forEach(processors::add);
    return ProcessorHarness.compileFully(processors, List.of(), sources);
  }

  /** Writes classes in the first round, by binary name, as another processor on the path may. */
  @SupportedAnnotationTypes("*")
  private static final class WritesInTheFirstRound extends AbstractProcessor {

    private final Map<String, String> sources;
    private boolean written;

    WritesInTheFirstRound(final Map<String, String> sources) {
      this.sources = sources;
    }

    @Override
    public SourceVersion getSupportedSourceVersion() {
      return SourceVersion.latestSupported();
    }

    @Override
    public boolean process(final Set<? extends TypeElement> annotations, final RoundEnvironment round) {
      if (written) return false;
      written = true;
      for (final var source : sources.entrySet()) {
        try (Writer out = processingEnv.getFiler().createSourceFile(source.getKey()).openWriter()) {
          out.write(source.getValue());
        } catch (final IOException e) {
          throw new UncheckedIOException(e);
        }
      }
      return false;
    }
  }

  @Test
  @DisplayName("two-way functions where a constructor converts back, written the wrong way round, are named")
  void constructorFunctionsSwapped() {
    final var mistake = bridge(FORWARD, "to(Order::total, OrderDto::total, java.math.BigDecimal::new, Totals::text)");
    assertFirstErrorOnRow(
      mistake,
      "the functions of to(...) are the wrong way round for 'total': forward comes first and converts BigDecimal" +
        " to String, and backward converts String back to BigDecimal. Write to(Order::total, OrderDto::total," +
        " Totals::text, java.math.BigDecimal::new)"
    );
    assertCompiles(bridge(FORWARD, "to(Order::total, OrderDto::total, Totals::text, java.math.BigDecimal::new)"));
  }

  @Test
  @DisplayName("a forward function that does not take the source property says what it takes and gives")
  void forwardFunctionOfTheWrongType() {
    final var mistake = bridge(FORWARD, "to(Order::note, OrderDto::total, Totals::text, Totals::parse)");
    assertFirstErrorOnRow(
      mistake,
      "forward Totals::text takes BigDecimal and gives String, so it does not take 'note', which Order::note" +
        " gives as String"
    );
  }

  @Test
  @DisplayName("two-way functions that each take their property but not what the other gives are named")
  void twoWayFunctionsThatDoNotTakeEachOther() {
    final var mistake = bridge(FORWARD, "to(Order::total, OrderDto::total, Totals::text, Integer::valueOf)");
    assertFirstErrorOnRow(
      mistake,
      "forward Totals::text takes BigDecimal and gives String, and backward Integer::valueOf takes String and gives" +
        " Integer, or takes int and gives Integer, so the two do not convert 'total' between BigDecimal and" +
        " String: backward takes what forward gives, and forward takes what backward gives"
    );
  }

  @Test
  @DisplayName("a path step named by a member class's qualified name is named by it")
  void pathStepNamedByAQualifiedName() {
    final var mistake = bridge(FORWARD, "to(path(Order::customer, Shapes.Spot::city), OrderDto::city)");
    assertFirstErrorOnRow(
      mistake,
      "path(...) does not chain: Order::customer gives Customer, so the step after it reads a property of" +
        " Customer, and Shapes.Spot::city reads one of Spot"
    );
  }

  @Test
  @DisplayName("two-way functions of a class Lombok may add overloads to are left to javac")
  void twoWayFunctionsOfALombokClass() {
    final var compilation = compileSources(
      ProcessorHarness.source(
        "lombok.AllArgsConstructor",
        """
        package lombok;
        public @interface AllArgsConstructor { String staticName() default ""; }
        """
      ),
      ProcessorHarness.source(
        "k.Model",
        """
        package k;
        import java.math.BigDecimal;
        record Order(BigDecimal total) {}
        record OrderDto(String total) {}
        @lombok.AllArgsConstructor(staticName = "of")
        final class Texts {
          static String text(BigDecimal b) { return b.toPlainString(); }
          static BigDecimal parse(String s) { return new BigDecimal(s); }
        }
        """
      ),
      ProcessorHarness.source(
        "k.Mappers",
        """
        package k;
        import static io.github.eschizoid.telescope.mapping.Mapping.*;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.annotations.Bridge;
        import io.github.eschizoid.telescope.conversion.*;
        final class Mappers {
          @Bridge
          static final Mapper<Order, OrderDto> M = Telescope.mapper(Order.class, OrderDto.class,
            to(Order::total, OrderDto::total, Texts::parse, Texts::text));
        }
        """
      )
    );
    assertFalse(compilation.success());
    final var first = compilation.errors().getFirst().getMessage(Locale.ROOT);
    assertTrue(first.startsWith("no suitable method found for to("), compilation::errorMessages);
  }

  @Test
  @DisplayName("a path step whose class an on-demand import also has is the class of the file's own package")
  void pathStepShadowingAnOnDemandImport() {
    final var compilation = compileSources(
      ProcessorHarness.source(
        "m.Model",
        """
        package m;
        record Address(String city) {}
        record Customer(String name, Address address) {}
        record Order(Customer customer) {}
        record OrderDto(String city) {}
        """
      ),
      ProcessorHarness.source("q.Address", "package q; public record Address(String city) {}"),
      ProcessorHarness.source(
        "m.ShadowMappers",
        """
        package m;
        import static io.github.eschizoid.telescope.Telescope.path;
        import static io.github.eschizoid.telescope.mapping.Mapping.*;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.annotations.Bridge;
        import io.github.eschizoid.telescope.conversion.*;
        import q.*;
        final class ShadowMappers {
          @Bridge
          static final ForwardMapper<Order, OrderDto> M = Telescope.mapperForward(Order.class, OrderDto.class,
            to(path(Order::customer, Customer::address, Address::city), OrderDto::city));
        }
        """
      )
    );
    assertTrue(compilation.success(), compilation::errorMessages);
  }

  @Test
  @DisplayName("a path step naming a member class the mapper's class inherits reads that class")
  void pathStepNamingAnInheritedMemberClass() {
    final var compilation = compileSources(
      ProcessorHarness.source("m2.Shapes", "package m2; public interface Shapes { record Address(String city) {} }"),
      ProcessorHarness.source("m2.Client", "package m2; public record Client(String name, Shapes.Address address) {}"),
      ProcessorHarness.source("m2.ClientDto", "package m2; public record ClientDto(String name, String city) {}"),
      ProcessorHarness.source("m.Address", "package m; public record Address(String city) {}"),
      ProcessorHarness.source(
        "p.Mappers",
        """
        package p;
        import static io.github.eschizoid.telescope.Telescope.path;
        import static io.github.eschizoid.telescope.mapping.Mapping.*;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.annotations.Bridge;
        import io.github.eschizoid.telescope.conversion.*;
        import m.*;
        import m2.Client;
        import m2.ClientDto;
        public final class Mappers implements m2.Shapes {
          @Bridge
          static final ForwardMapper<Client, ClientDto> M = Telescope.mapperForward(Client.class, ClientDto.class,
            to(path(Client::address, Address::city), ClientDto::city));
        }
        """
      )
    );
    assertTrue(compilation.success(), compilation::errorMessages);
  }

  @Test
  @DisplayName("javac's own error for a path that does not chain is the one the docs quote")
  void pathThatDoesNotChainInJavacsWords() {
    final var plain = plain(FORWARD, "to(path(Order::customer, Address::city), OrderDto::city)");
    assertFirstErrorOnRow(plain, "no suitable method found for path(Order::customer,Address::city)");
    assertDocuments("no suitable method found for path(");
    assertTrue(firstError(plain).getMessage(Locale.ROOT).contains("has incompatible bounds"));
    assertDocuments("has incompatible bounds");
  }

  @Test
  @DisplayName("a row of an edit naming a property of the wrong side says which side it names")
  void editRowOnTheWrongSide() {
    final var mistake = bridge(EDITS, "keep(OrderChanges::note)");
    assertFirstErrorOnRow(
      mistake,
      "this row names OrderChanges::note, a property of the source OrderChanges, where it takes a property of" +
        " the target OrderEntity"
    );
    assertCompiles(bridge(EDITS, "keep(OrderEntity::getNumber)"));
  }

  @Test
  @DisplayName("a two-way to row given one function names the two it takes and the one-way row")
  void twoWayRowGivenOneFunction() {
    final var mistake = bridge(FORWARD, "to(Order::total, OrderDto::total, Totals::text)");
    assertFirstErrorOnRow(
      mistake,
      "to(...) is given one function, and converting 'total' both ways takes two: forward from BigDecimal to" +
        " String, and backward from String to BigDecimal. To convert one way, write toOneWay(Order::total," +
        " OrderDto::total, Totals::text)"
    );
    assertCompiles(bridge(FORWARD, "toOneWay(Order::total, OrderDto::total, Totals::text)"));
  }

  @Test
  @DisplayName("javac's own error for a two-way to row given one function is the one the docs quote")
  void twoWayRowGivenOneFunctionInJavacsWords() {
    final var plain = plain(FORWARD, "to(Order::total, OrderDto::total, Totals::text)");
    assertFirstErrorOnRow(plain, "no suitable method found for to(Order::total,OrderDto::total,Totals::text)");
    assertDocuments("no suitable method found for to(");
    assertTrue(firstError(plain).getMessage(Locale.ROOT).contains("BridgeFn is not a functional interface"));
    assertDocuments("BridgeFn is not a functional interface");
  }

  @Test
  @DisplayName("a call no processor compiles still has the one-function row named, beside javac's error")
  void twoWayRowGivenOneFunctionOnAPlainCall() {
    final var fixture = compile(true, "", FORWARD, "to(Order::total, OrderDto::total, Totals::text)");
    assertFalse(fixture.compilation().success());
    assertTrue(
      fixture
        .compilation()
        .errors()
        .stream()
        .anyMatch(
          d ->
            d.getLineNumber() == fixture.rowLine() &&
            d.getMessage(Locale.ROOT).contains("to(...) is given one function, and converting 'total' both ways")
        ),
      fixture.compilation()::errorMessages
    );
  }

  @Test
  @DisplayName("two-way functions written the wrong way round are named, with the row written the right way")
  void twoWayFunctionsSwapped() {
    final var mistake = bridge(FORWARD, "to(Order::total, OrderDto::total, Totals::parse, Totals::text)");
    assertFirstErrorOnRow(
      mistake,
      "the functions of to(...) are the wrong way round for 'total': forward comes first and converts BigDecimal" +
        " to String, and backward converts String back to BigDecimal. Write to(Order::total, OrderDto::total," +
        " Totals::text, Totals::parse)"
    );
    assertCompiles(bridge(FORWARD, "to(Order::total, OrderDto::total, Totals::text, Totals::parse)"));
  }

  @Test
  @DisplayName("two-way functions with overloads written the wrong way round are named on the row")
  void overloadedTwoWayFunctionsSwapped() {
    final var mistake = bridge(MAPPER, "to(Order::total, OrderDto::total, Codes::parse, Codes::text)");
    assertFirstErrorOnRow(
      mistake,
      "the functions of to(...) are the wrong way round for 'total': forward comes first and converts BigDecimal" +
        " to String, and backward converts String back to BigDecimal. Write to(Order::total, OrderDto::total," +
        " Codes::text, Codes::parse)"
    );
  }

  @Test
  @DisplayName("javac's own error for two-way functions with overloads is on the call, and is the one the docs quote")
  void overloadedTwoWayFunctionsInJavacsWords() {
    final var plain = plain(MAPPER, "to(Order::total, OrderDto::total, Codes::parse, Codes::text)");
    final var first = firstError(plain);
    assertEquals(plain.rowLine() - 1, first.getLineNumber(), plain.compilation()::errorMessages);
    final var message = first.getMessage(Locale.ROOT);
    assertTrue(message.startsWith("incompatible types: cannot infer type-variable(s)"), message);
    assertTrue(message.contains("invalid method reference"), message);
    assertDocuments("incompatible types: cannot infer type-variable(s)");
    assertDocuments("invalid method reference");
  }

  @Test
  @DisplayName("a two-way function that does not take its property says what it takes and gives")
  void twoWayFunctionOfTheWrongType() {
    final var mistake = bridge(FORWARD, "to(Order::note, OrderDto::total, Totals::parse, Totals::text)");
    assertFirstErrorOnRow(
      mistake,
      "backward Totals::text takes BigDecimal and gives String, so it does not take 'total', which" +
        " OrderDto::total gives as String"
    );
  }

  @Test
  @DisplayName("a primitive property is named by its primitive type")
  void primitivePropertyKeepsItsType() {
    final var mistake = bridge(FORWARD, "to(Order::count, OrderDto::code, Codes::label)");
    assertFirstErrorOnRow(
      mistake,
      "converting 'count' both ways takes two: forward from int to String, and backward from String to int"
    );
  }

  @Test
  @DisplayName("javac's own error for two-way functions the wrong way round is the one the docs quote")
  void twoWayFunctionsSwappedInJavacsWords() {
    final var plain = plain(FORWARD, "to(Order::total, OrderDto::total, Totals::parse, Totals::text)");
    assertFirstErrorOnRow(
      plain,
      "no suitable method found for to(Order::total,OrderDto::total,Totals::parse,Totals::text)"
    );
    assertTrue(firstError(plain).getMessage(Locale.ROOT).contains("has incompatible bounds"));
    assertDocuments("has incompatible bounds");
  }

  /**
   * The rows of a {@code @Bridge} field initialised by {@code factory}, compiled as a build does.
   */
  private static Fixture bridge(final String factory, final String row) {
    return compile(true, "  @Bridge\n", factory, row);
  }

  /** The same field without {@code @Bridge}, compiled by javac with no processor. */
  private static Fixture plain(final String factory, final String row) {
    return compile(false, "", factory, row);
  }

  /** A compilation of one row, and the line of {@code Mappers} the row is on. */
  private record Fixture(Compilation compilation, long rowLine) {}

  private static Fixture compile(
    final boolean processors,
    final String annotation,
    final String factory,
    final String row
  ) {
    final var running = new ArrayList<Processor>();
    if (processors) ServiceLoader.load(Processor.class, RowMistakeErrorsTest.class.getClassLoader()).forEach(
      running::add
    );
    final var head = HEAD + annotation + "  static final " + factory + "\n";
    final var compilation = ProcessorHarness.compileFully(
      running,
      List.of(),
      ProcessorHarness.source("shop.Model", MODEL),
      ProcessorHarness.source("shop.Mappers", head + "    " + row + "\n  );\n}\n")
    );
    return new Fixture(compilation, head.split("\n", -1).length);
  }

  /** {@code sources} compiled with every processor a build finds. */
  private static Compilation compileSources(final JavaFileObject... sources) {
    final var running = new ArrayList<Processor>();
    ServiceLoader.load(Processor.class, RowMistakeErrorsTest.class.getClassLoader()).forEach(running::add);
    return ProcessorHarness.compileFully(running, List.of(), sources);
  }

  private static Diagnostic<? extends JavaFileObject> firstError(final Fixture fixture) {
    assertFalse(fixture.compilation().success(), "the mistake compiled");
    return fixture.compilation().errors().getFirst();
  }

  /** Asserts the first error is on the line of the fixture's row and says {@code text}. */
  private static void assertFirstErrorOnRow(final Fixture fixture, final String text) {
    final var first = firstError(fixture);
    assertEquals(fixture.rowLine(), first.getLineNumber(), fixture.compilation()::errorMessages);
    assertTrue(first.getMessage(Locale.ROOT).contains(text), fixture.compilation()::errorMessages);
  }

  private static void assertCompiles(final Fixture fixture) {
    assertTrue(fixture.compilation().success(), fixture.compilation()::errorMessages);
  }

  /** Asserts the "Reading a compile error" section of the conversion docs quotes {@code text}. */
  private static void assertDocuments(final String text) {
    final String docs;
    try {
      docs = Files.readString(Path.of(System.getProperty("user.dir")).getParent().resolve("docs/type-conversion.md"));
    } catch (final IOException e) {
      throw new AssertionError(e);
    }
    final var section = docs.indexOf("## Reading a compile error");
    assertTrue(section >= 0, "docs/type-conversion.md has no \"Reading a compile error\" section");
    assertTrue(docs.indexOf(text, section) >= 0, () -> "the section does not quote: " + text);
  }
}
