package io.github.eschizoid.telescope.spring.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.eschizoid.telescope.codegen.BridgeProcessor;
import io.github.eschizoid.telescope.codegen.ProcessorHarness;
import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.spring.TelescopeBridgeFields;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import javax.annotation.processing.Processor;
import javax.tools.JavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.aot.generate.DefaultGenerationContext;
import org.springframework.aot.generate.GeneratedFiles;
import org.springframework.aot.generate.InMemoryGeneratedFiles;
import org.springframework.aot.generate.NameGenerator;
import org.springframework.beans.factory.NoUniqueBeanDefinitionException;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.aot.ApplicationContextAotGenerator;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.ResolvableType;
import org.springframework.javapoet.ClassName;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Pins the beans the starter registers for {@code @Bridge} fields: one per field, of the field's
 * own type and named after it. A field whose rows call a service is bound to the context's bean of
 * each service, and a service with no bean, or two with none primary, fails startup naming the
 * field, the row and the service; a library's field, outside the application's auto-configuration
 * packages, fails so only where a bean built at startup injects it, and nothing where nothing does;
 * any other field's bean is the field's own value, built only when something injects it, a {@code
 * Mapper} field's too; a private field has none; two fields of one pair are two beans, each
 * injected by its name; a bean of the same type the application declares stands beside the field's;
 * and a controller that injects the field's bean converts through it bound. The model is compiled
 * with the processor into a loader of its own, so no other test's context sees its fields.
 */
class FieldBeansTest {

  private static final String SHOP = """
    package fx;

    import static io.github.eschizoid.telescope.Telescope.edits;
    import static io.github.eschizoid.telescope.Telescope.mapperForward;
    import static io.github.eschizoid.telescope.Telescope.mapperForward;
    import static io.github.eschizoid.telescope.mapping.Mapping.compute;
    import static io.github.eschizoid.telescope.mapping.Mapping.service;
    import static io.github.eschizoid.telescope.mapping.Mapping.toOrElseGet;

    import io.github.eschizoid.telescope.annotations.Bridge;
    import io.github.eschizoid.telescope.conversion.EditMapper;
    import io.github.eschizoid.telescope.conversion.Mapper;
    import io.github.eschizoid.telescope.conversion.Mapper;

    public final class Shop {
      private Shop() {}

      @Bridge
      public static final EditMapper<LineChanges, Line> LINE = edits(
        LineChanges.class,
        Line.class,
        compute(Line::getPrice, service(Catalog::price))
      );

      @Bridge
      public static final Mapper<Line, LineView> VIEW = mapperForward(
        Line.class,
        LineView.class,
        compute(LineView::label, service(Labels::label))
      );

      @Bridge
      public static final Mapper<Tag, TagDto> TAG = mapperForward(
        Tag.class,
        TagDto.class,
        toOrElseGet(Tag::name, TagDto::name, service(Labels::fallback))
      );
    }
    """;

  private static final List<JavaFileObject> MODEL = List.of(
    ProcessorHarness.source(
      "fx.Line",
      """
      package fx;
      public class Line {
        private String sku;
        private int price;
        public String getSku() { return sku; }
        public void setSku(final String v) { sku = v; }
        public int getPrice() { return price; }
        public void setPrice(final int v) { price = v; }
      }
      """
    ),
    ProcessorHarness.source("fx.LineChanges", "package fx; public record LineChanges(String sku) {}"),
    ProcessorHarness.source(
      "fx.LineView",
      "package fx; public record LineView(String sku, int price, String label) {}"
    ),
    ProcessorHarness.source("fx.Tag", "package fx; public record Tag(String name) {}"),
    ProcessorHarness.source("fx.TagDto", "package fx; public record TagDto(String name) {}"),
    ProcessorHarness.source(
      "fx.Catalog",
      """
      package fx;
      public class Catalog {
        public int price(final LineChanges line) { return line.sku().length() * 10; }
      }
      """
    ),
    ProcessorHarness.source(
      "fx.Labels",
      """
      package fx;
      public class Labels {
        public String label(final Line line) { return "L-" + line.getSku(); }
        public String fallback() { return "untagged"; }
      }
      """
    ),
    ProcessorHarness.source(
      "fx.LineApi",
      """
      package fx;

      import io.github.eschizoid.telescope.conversion.EditMapper;
      import io.github.eschizoid.telescope.conversion.Mapper;
      import org.springframework.web.bind.annotation.GetMapping;
      import org.springframework.web.bind.annotation.PathVariable;
      import org.springframework.web.bind.annotation.RestController;

      @RestController
      public class LineApi {
        private final EditMapper<LineChanges, Line> lines;
        private final Mapper<Line, LineView> view;

        public LineApi(final EditMapper<LineChanges, Line> lines, final Mapper<Line, LineView> view) {
          this.lines = lines;
          this.view = view;
        }

        @GetMapping("/lines/{sku}")
        public LineView line(@PathVariable("sku") final String sku) {
          return view.map(lines.forward(new LineChanges(sku)));
        }
      }
      """
    ),
    ProcessorHarness.source("fx.Shop", SHOP),
    ProcessorHarness.source(
      "fx.Order",
      """
      package fx;
      import java.util.ArrayList;
      import java.util.List;
      public class Order {
        private String note;
        private List<Line> lines = new ArrayList<>();
        public String getNote() { return note; }
        public void setNote(final String v) { note = v; }
        public List<Line> getLines() { return lines; }
        public void setLines(final List<Line> v) { lines = v; }
      }
      """
    ),
    ProcessorHarness.source(
      "fx.OrderChanges",
      "package fx; public record OrderChanges(String note, java.util.List<LineChanges> lines) {}"
    ),
    ProcessorHarness.source(
      "fx.Orders",
      """
      package fx;
      import static io.github.eschizoid.telescope.Telescope.edits;
      import static io.github.eschizoid.telescope.mapping.Mapping.via;
      import io.github.eschizoid.telescope.annotations.Bridge;
      import io.github.eschizoid.telescope.conversion.EditMapper;
      public final class Orders {
        private Orders() {}
        @Bridge
        public static final EditMapper<OrderChanges, Order> EDITS = edits(
          OrderChanges.class, Order.class, via(OrderChanges::lines, Order::getLines, Shop.LINE));
      }
      """
    ),
    ProcessorHarness.source("fx.Note", "package fx; public record Note(String text) {}"),
    ProcessorHarness.source("fx.NoteDto", "package fx; public record NoteDto(String text, String label) {}"),
    ProcessorHarness.source("fx.Memo", "package fx; public record Memo(String text) {}"),
    ProcessorHarness.source("pd.D", "package pd; public record D(String name) {}"),
    ProcessorHarness.source("pd.DDto", "package pd; public record DDto(String name) {}"),
    ProcessorHarness.source(
      "pd.Ms",
      """
      package pd;
      import static io.github.eschizoid.telescope.Telescope.mapperForward;
      import io.github.eschizoid.telescope.annotations.Bridge;
      import io.github.eschizoid.telescope.conversion.Mapper;
      final class Ms {
        private Ms() {}
        @Bridge
        static final Mapper<D, DDto> PLAIN = mapperForward(D.class, DDto.class);
      }
      """
    ),
    ProcessorHarness.source("pa.Item", "package pa; public record Item(String name) {}"),
    ProcessorHarness.source("pa.ItemDto", "package pa; public record ItemDto(String name) {}"),
    ProcessorHarness.source(
      "pa.Mappers",
      """
      package pa;
      import static io.github.eschizoid.telescope.Telescope.mapperForward;
      import io.github.eschizoid.telescope.annotations.Bridge;
      import io.github.eschizoid.telescope.conversion.Mapper;
      public final class Mappers {
        private Mappers() {}
        @Bridge
        public static final Mapper<Item, ItemDto> DTO = mapperForward(Item.class, ItemDto.class);
      }
      """
    ),
    ProcessorHarness.source("pb.Item", "package pb; public record Item(String name) {}"),
    ProcessorHarness.source("pb.ItemDto", "package pb; public record ItemDto(String name) {}"),
    ProcessorHarness.source(
      "pb.Mappers",
      """
      package pb;
      import static io.github.eschizoid.telescope.Telescope.mapperForward;
      import io.github.eschizoid.telescope.annotations.Bridge;
      import io.github.eschizoid.telescope.conversion.Mapper;
      public final class Mappers {
        private Mappers() {}
        @Bridge
        public static final Mapper<Item, ItemDto> DTO = mapperForward(Item.class, ItemDto.class);
      }
      """
    ),
    ProcessorHarness.source(
      "fx.NoteUser",
      """
      package fx;
      import io.github.eschizoid.telescope.conversion.Mapper;
      public class NoteUser {
        public NoteUser(final Mapper<Note, NoteDto> notes) {}
      }
      """
    ),
    ProcessorHarness.source("fx.MemoDto", "package fx; public record MemoDto(String text) {}"),
    ProcessorHarness.source(
      "rc.Sale",
      "package rc; public record Sale(String number, String shopNote, String binNote) {}"
    ),
    ProcessorHarness.source("rc.Receipt", "package rc; public record Receipt(String number, String note) {}"),
    ProcessorHarness.source(
      "rc.shop.ShopMappers",
      """
      package rc.shop;
      import static io.github.eschizoid.telescope.Telescope.map;
      import io.github.eschizoid.telescope.conversion.Mapper;
      import rc.Receipt;
      import rc.Sale;
      public interface ShopMappers {
        Mapper<Sale, Receipt> RECEIPT = map(Sale.class).to(Receipt.class).set(Receipt::note).from(Sale::shopNote);
      }
      """
    ),
    ProcessorHarness.source(
      "rc.Clerks",
      """
      package rc;
      import io.github.eschizoid.telescope.conversion.Mapper;
      import org.springframework.beans.factory.annotation.Qualifier;
      public class Clerks {
        public final Mapper<Sale, Receipt> shop;
        public final Mapper<Sale, Receipt> warehouse;
        public Clerks(
          @Qualifier("ShopMappers.RECEIPT") final Mapper<Sale, Receipt> shop,
          @Qualifier("WarehouseMappers.RECEIPT") final Mapper<Sale, Receipt> warehouse
        ) {
          this.shop = shop;
          this.warehouse = warehouse;
        }
      }
      """
    ),
    ProcessorHarness.source(
      "rc.Clerk",
      """
      package rc;
      import io.github.eschizoid.telescope.conversion.Mapper;
      public class Clerk {
        public Clerk(final Mapper<Sale, Receipt> receipts) {}
      }
      """
    ),
    ProcessorHarness.source("fx.Slip", "package fx; public record Slip(String text, String name) {}"),
    ProcessorHarness.source(
      "fx.Slips",
      """
      package fx;
      import static io.github.eschizoid.telescope.mapping.MergeStep.auto;
      import io.github.eschizoid.telescope.Sources;
      import io.github.eschizoid.telescope.Telescope;
      import io.github.eschizoid.telescope.annotations.Bridge;
      import io.github.eschizoid.telescope.conversion.Mapper;
      import io.github.eschizoid.telescope.conversion.Mapper;
      public final class Slips {
        private Slips() {}
        @Bridge
        public static final Mapper<Sources, Slip> SLIP = Telescope.merge(Slip.class, auto(Note.class), auto(Tag.class));
      }
      """
    ),
    ProcessorHarness.source("fx.Tip", "package fx; public record Tip(String text) {}"),
    ProcessorHarness.source("fx.TipDto", "package fx; public record TipDto(String text) {}"),
    ProcessorHarness.source(
      "fx.Notes",
      """
      package fx;
      import static io.github.eschizoid.telescope.Telescope.mapperForward;
      import static io.github.eschizoid.telescope.Telescope.mapperForward;
      import static io.github.eschizoid.telescope.mapping.Mapping.constant;
      import io.github.eschizoid.telescope.annotations.Bridge;
      import io.github.eschizoid.telescope.conversion.Mapper;
      import io.github.eschizoid.telescope.conversion.Mapper;
      public final class Notes {
        private Notes() {}
        @Bridge
        public static final Mapper<Note, NoteDto> NOTE = mapperForward(
          Note.class, NoteDto.class, constant(NoteDto::label, "service(none)"));
        @Bridge
        public static final Mapper<Memo, MemoDto> MEMO = mapperForward(Memo.class, MemoDto.class);
        @Bridge
        private static final Mapper<Tip, TipDto> TIP = mapperForward(Tip.class, TipDto.class);
        public static TipDto tip(final Tip tip) { return TIP.map(tip); }
      }
      """
    )
  );

  /**
   * The warehouse's receipt, a second mapper of the shop's pair, as the warehouse's own module
   * declares it, compiled apart from the shop's.
   */
  private static final List<JavaFileObject> WAREHOUSE = List.of(
    ProcessorHarness.source(
      "rc.Sale",
      "package rc; public record Sale(String number, String shopNote, String binNote) {}"
    ),
    ProcessorHarness.source("rc.Receipt", "package rc; public record Receipt(String number, String note) {}"),
    ProcessorHarness.source(
      "rc.warehouse.WarehouseMappers",
      """
      package rc.warehouse;
      import static io.github.eschizoid.telescope.Telescope.map;
      import io.github.eschizoid.telescope.conversion.Mapper;
      import rc.Receipt;
      import rc.Sale;
      public interface WarehouseMappers {
        Mapper<Sale, Receipt> RECEIPT = map(Sale.class).to(Receipt.class).set(Receipt::note).from(Sale::binNote);
      }
      """
    )
  );

  private static Path modelDir;
  private static Path warehouseDir;
  private static ClassLoader loader;

  @BeforeAll
  static void compile() throws IOException {
    modelDir = compiled(MODEL);
    warehouseDir = compiled(WAREHOUSE);
    loader = new URLClassLoader(
      new URL[] { modelDir.toUri().toURL(), warehouseDir.toUri().toURL() },
      FieldBeansTest.class.getClassLoader()
    );
  }

  /** A directory holding {@code sources} compiled with the processor. */
  private static Path compiled(final List<JavaFileObject> sources) throws IOException {
    final var compilation = ProcessorHarness.compileFully(
      List.<Processor>of(new BridgeProcessor()),
      List.of(),
      sources.toArray(JavaFileObject[]::new)
    );
    assertTrue(compilation.success(), () -> compilation.diagnostics().toString());
    final var dir = Files.createTempDirectory("field-beans");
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
    return dir;
  }

  private static Class<?> type(final String name) {
    try {
      return loader.loadClass(name.contains(".") ? name : "fx." + name);
    } catch (final ClassNotFoundException e) {
      throw new IllegalStateException(e);
    }
  }

  private static Object field(final String owner, final String name) {
    try {
      final var declaring = type(owner);
      final var field = declaring.getDeclaredField(name);
      field.setAccessible(true);
      return field.get(null);
    } catch (final ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  private static Object make(final String name) {
    try {
      return type(name).getConstructor().newInstance();
    } catch (final ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  /**
   * Records {@code root} as {@code context}'s auto-configuration package, as an application does.
   */
  private static void applicationIn(final ConfigurableApplicationContext context, final String root) {
    AutoConfigurationPackages.register((BeanDefinitionRegistry) context, root);
  }

  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static WebApplicationContextRunner runner(final String... services) {
    var runner = WebMvcTestSupport.runner().withClassLoader(loader);
    for (final var service : services) {
      final var name = service.contains(":") ? service.substring(0, service.indexOf(':')) : service;
      final var bean = service.contains(":") ? service.substring(service.indexOf(':') + 1) : service;
      runner = runner.withBean(name, (Class) type(bean), () -> make(bean));
    }
    return runner;
  }

  @Test
  @DisplayName(
    "each field calling a service is a bean of its own type, named after it and bound to the context's beans"
  )
  @SuppressWarnings("unchecked")
  void fieldBeansAreBound() {
    runner("catalog:Catalog", "labels:Labels").run(context -> {
      assertTrue(context.getStartupFailure() == null, () -> String.valueOf(context.getStartupFailure()));
      final var edits = (EditMapper<Object, Object>) context
        .getBeanProvider(ResolvableType.forClassWithGenerics(EditMapper.class, type("LineChanges"), type("Line")))
        .getObject();
      final var line = edits.forward(type("LineChanges").getConstructors()[0].newInstance("abc"));
      assertEquals(30, type("Line").getMethod("getPrice").invoke(line));
      assertNotNull(context.getBean("Shop.LINE"));
      assertNotNull(context.getBean("Shop.VIEW", Mapper.class));
      final var tags = context.getBean("Shop.TAG", Mapper.class);
      assertEquals(
        "TagDto[name=untagged]",
        String.valueOf(((Mapper<Object, Object>) tags).map(type("Tag").getConstructors()[0].newInstance((Object) null)))
      );
    });
  }

  @Test
  @DisplayName(
    "startup logs one line per field's bean, by its bean name, with its pair, a merge field's as merged sources, and" +
      " the services it is bound to"
  )
  void eachBeanIsLogged() {
    final var logged = new ArrayList<String>();
    final var handler = new Handler() {
      @Override
      public void publish(final LogRecord entry) {
        if (entry.getLevel() == Level.INFO) logged.add(entry.getMessage());
      }

      @Override
      public void flush() {}

      @Override
      public void close() {}
    };
    final var logger = Logger.getLogger(TelescopeBridgeFields.class.getName());
    logger.addHandler(handler);
    try {
      runner("catalog:Catalog", "labels:Labels").run(context ->
        assertTrue(context.getStartupFailure() == null, () -> String.valueOf(context.getStartupFailure()))
      );
    } finally {
      logger.removeHandler(handler);
    }
    assertEquals(1, logged.size(), logged::toString);
    final var lines = logged.getFirst().lines().toList();
    assertEquals("Mapper beans:", lines.getFirst());
    assertTrue(lines.contains("  Shop.LINE (LineChanges → Line), bound to Catalog"), lines::toString);
    assertTrue(lines.contains("  Notes.NOTE (Note → NoteDto)"), lines::toString);
    assertTrue(lines.contains("  Slips.SLIP (merged sources → Slip)"), lines::toString);
    assertTrue(lines.contains("  pa.Mappers.DTO (Item → ItemDto)"), lines::toString);
    assertTrue(lines.contains("  pb.Mappers.DTO (Item → ItemDto)"), lines::toString);
    assertFalse(logged.getFirst().contains("Notes.TIP"), lines::toString);
  }

  @Test
  @DisplayName(
    "a field calling no service is a bean of its own type holding the field's value, built only when injected"
  )
  void fieldCallingNoServiceIsALazyBean() {
    runner("catalog:Catalog", "labels:Labels").run(context -> {
      assertTrue(context.getStartupFailure() == null, () -> String.valueOf(context.getStartupFailure()));
      final var factory = context.getBeanFactory();
      assertTrue(factory.getBeanDefinition("Notes.NOTE").isLazyInit());
      assertFalse(factory.containsSingleton("Notes.NOTE"));
      assertFalse(factory.getBeanDefinition("Shop.LINE").isLazyInit());
      final var type = ResolvableType.forClassWithGenerics(Mapper.class, type("Note"), type("NoteDto"));
      assertSame(field("Notes", "NOTE"), context.getBeanProvider(type).getObject());
      assertTrue(factory.containsSingleton("Notes.NOTE"));
      assertTrue(factory.getBeanDefinition("Notes.MEMO").isLazyInit());
      assertFalse(factory.containsSingleton("Notes.MEMO"));
    });
  }

  /** Every {@code Mapper} bean, taken the way the starter guide's publisher takes them. */
  public static final class AllForward {

    final List<Mapper<?, ?>> all;

    public AllForward(final List<Mapper<?, ?>> all) {
      this.all = all;
    }
  }

  @Test
  @DisplayName("a List<Mapper<?, ?>> injection point receives the field beans of that type")
  void fieldBeansJoinAListOfTheirType() {
    runner("catalog:Catalog", "labels:Labels")
      .withBean(AllForward.class)
      .run(context -> {
        assertTrue(context.getStartupFailure() == null, () -> causes(context.getStartupFailure()));
        final var all = context.getBean(AllForward.class).all;
        assertTrue(all.contains(field("Notes", "NOTE")), all::toString);
        assertTrue(all.contains(field("pd.Ms", "PLAIN")), all::toString);
      });
  }

  @Test
  @DisplayName("a private field has no bean")
  void privateFieldHasNoBean() {
    runner("catalog:Catalog", "labels:Labels").run(context -> {
      assertTrue(context.getStartupFailure() == null, () -> String.valueOf(context.getStartupFailure()));
      assertFalse(context.containsBean("Notes.TIP"));
      final var type = ResolvableType.forClassWithGenerics(Mapper.class, type("Tip"), type("TipDto"));
      assertEquals(0, context.getBeanNamesForType(type).length);
    });
  }

  @Test
  @DisplayName(
    "a bean of a field's type the application declares stands beside the field's: an unqualified injection point" +
      " fails naming both, and the field's name picks the field's"
  )
  void applicationBeanOfTheSameTypeStandsBeside() {
    final var type = ResolvableType.forClassWithGenerics(Mapper.class, type("Note"), type("NoteDto"));
    runner("catalog:Catalog", "labels:Labels")
      .withInitializer(context -> own(context, "ownNote", type, field("Notes", "NOTE")))
      .run(context -> {
        assertTrue(context.getStartupFailure() == null, () -> String.valueOf(context.getStartupFailure()));
        assertEquals(Set.of("Notes.NOTE", "ownNote"), Set.of(context.getBeanNamesForType(type)));
        assertSame(field("Notes", "NOTE"), context.getBean("Notes.NOTE"));
      });
    runner("catalog:Catalog", "labels:Labels")
      .withUserConfiguration(type("NoteUser"))
      .withInitializer(context -> own(context, "ownNote", type, field("Notes", "NOTE")))
      .run(context -> {
        final var failure = context.getStartupFailure();
        assertNotNull(failure);
        NoUniqueBeanDefinitionException unique = null;
        for (Throwable at = failure; at != null; at = at.getCause()) if (
          at instanceof NoUniqueBeanDefinitionException found
        ) unique = found;
        assertNotNull(unique, () -> causes(failure));
        assertEquals(Set.of("Notes.NOTE", "ownNote"), Set.copyOf(unique.getBeanNamesFound()));
      });
  }

  @Test
  @DisplayName(
    "two classes of one simple name in two packages start, each field's bean named by its class's binary name"
  )
  void sameSimpleNamesAreNamedInFull() {
    runner("catalog:Catalog", "labels:Labels").run(context -> {
      assertTrue(context.getStartupFailure() == null, () -> causes(context.getStartupFailure()));
      assertSame(field("pa.Mappers", "DTO"), context.getBean("pa.Mappers.DTO"));
      assertSame(field("pb.Mappers", "DTO"), context.getBean("pb.Mappers.DTO"));
      assertFalse(context.containsBean("Mappers.DTO"));
      // The binary name is an alias of a bean named by its class's simple name.
      assertSame(context.getBean("Notes.NOTE"), context.getBean("fx.Notes.NOTE"));
    });
  }

  @Test
  @DisplayName(
    "a field of the application's auto-configuration package keeps its short name beside a library's field of the" +
      " same name, which takes its binary name"
  )
  void theApplicationKeepsItsShortName() {
    runner("catalog:Catalog", "labels:Labels")
      .withInitializer(context -> applicationIn(context, "pa"))
      .run(context -> {
        assertTrue(context.getStartupFailure() == null, () -> causes(context.getStartupFailure()));
        assertSame(field("pa.Mappers", "DTO"), context.getBean("Mappers.DTO"));
        assertSame(field("pa.Mappers", "DTO"), context.getBean("pa.Mappers.DTO"));
        assertSame(field("pb.Mappers", "DTO"), context.getBean("pb.Mappers.DTO"));
        assertSame(context.getBean("Notes.NOTE"), context.getBean("fx.Notes.NOTE"));
      });
  }

  @Test
  @DisplayName(
    "Spring AOT writes code for every field's bean that compiles and runs, a field of a package-private class and a" +
      " field calling a service included"
  )
  @SuppressWarnings("unchecked")
  void aotWritesTheFieldBeans() throws Exception {
    final var context = new GenericApplicationContext();
    context.setClassLoader(loader);
    context.registerBean(TelescopeBridgeFields.class);
    context.registerBeanDefinition("catalog", new RootBeanDefinition(type("Catalog")));
    context.registerBeanDefinition("labels", new RootBeanDefinition(type("Labels")));
    final var files = new InMemoryGeneratedFiles();
    final var generation = new DefaultGenerationContext(new NameGenerator(ClassName.get("fx", "Aot")), files);
    final var initializer = new ApplicationContextAotGenerator().processAheadOfTime(context, generation);
    generation.writeGeneratedContent();
    final var sources = Files.createTempDirectory("aot-sources");
    final var arguments = new ArrayList<String>();
    final var classes = Files.createTempDirectory("aot-classes");
    arguments.addAll(
      List.of(
        "-d",
        classes.toString(),
        "-cp",
        System.getProperty("java.class.path") + File.pathSeparator + modelDir + File.pathSeparator + warehouseDir,
        "-proc:none"
      )
    );
    for (final var generated : files.getGeneratedFiles(GeneratedFiles.Kind.SOURCE).entrySet()) {
      final var file = sources.resolve(generated.getKey());
      Files.createDirectories(file.getParent());
      try (final var in = generated.getValue().getInputStream()) {
        Files.write(file, in.readAllBytes());
      }
      arguments.add(file.toString());
    }
    final var errors = new ByteArrayOutputStream();
    final var status = ToolProvider.getSystemJavaCompiler().run(null, null, errors, arguments.toArray(String[]::new));
    assertEquals(0, status, errors::toString);
    try (
      final var aot = new URLClassLoader(new URL[] { classes.toUri().toURL() }, loader);
      final var running = new GenericApplicationContext()
    ) {
      running.setClassLoader(aot);
      (
        (ApplicationContextInitializer<GenericApplicationContext>) aot
          .loadClass(initializer.reflectionName())
          .getConstructor()
          .newInstance()
      ).initialize(running);
      running.refresh();
      assertSame(field("pd.Ms", "PLAIN"), running.getBean("Ms.PLAIN"));
      assertSame(running.getBean("Notes.NOTE"), running.getBean("fx.Notes.NOTE"));
      final var edits = (EditMapper<Object, Object>) running.getBean("Shop.LINE");
      final var line = edits.forward(type("LineChanges").getConstructors()[0].newInstance("abc"));
      assertEquals(30, type("Line").getMethod("getPrice").invoke(line));
    }
  }

  @Test
  @DisplayName("a controller injecting the beans of two fields calling services converts through both, bound")
  void controllerUsesTheBoundBeans() {
    runner("catalog:Catalog", "labels:Labels")
      .withUserConfiguration(type("LineApi"))
      .run(context ->
        MockMvcBuilders.webAppContextSetup(context.getSourceApplicationContext())
          .build()
          .perform(get("/lines/abcd"))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.price").value(40))
          .andExpect(jsonPath("$.label").value("L-abcd"))
      );
  }

  @Test
  @DisplayName(
    "a library's field calling a service is built only when injected, so one nothing injects fails nothing though" +
      " its service has no bean"
  )
  void libraryFieldNothingInjectsNeedsNoService() {
    runner("labels:Labels")
      .withInitializer(context -> applicationIn(context, "app"))
      .run(context -> {
        assertTrue(context.getStartupFailure() == null, () -> causes(context.getStartupFailure()));
        final var factory = context.getBeanFactory();
        assertTrue(factory.getBeanDefinition("Shop.LINE").isLazyInit());
        assertFalse(factory.containsSingleton("Shop.LINE"));
        assertTrue(factory.containsSingleton("labels"));
      });
  }

  @Test
  @DisplayName(
    "a field whose service has no bean fails startup though nothing injects it, in the application's packages or" +
      " where no packages are known"
  )
  void ownFieldFailsStartupUninjected() {
    runner("labels:Labels").run(context -> assertTrue(causes(context.getStartupFailure()).contains("Shop.LINE")));
    runner("labels:Labels")
      .withInitializer(context -> applicationIn(context, "fx"))
      .run(context -> assertTrue(causes(context.getStartupFailure()).contains("Shop.LINE")));
  }

  @Test
  @DisplayName(
    "a library's field whose service has no bean fails startup naming the field, the row and the service, where a" +
      " controller injects it"
  )
  void missingServiceFailsStartup() {
    runner("labels:Labels")
      .withInitializer(context -> applicationIn(context, "app"))
      .withUserConfiguration(type("LineApi"))
      .run(context -> {
        final var failure = context.getStartupFailure();
        assertNotNull(failure);
        assertTrue(
          causes(failure).contains(
            "The bean of the @Bridge field Shop.LINE needs a bean of fx.Catalog for compute(Line::getPrice," +
              " service(Catalog::price)), and the application declares none. Declare one."
          ),
          () -> causes(failure)
        );
      });
  }

  @Test
  @DisplayName("two beans of a service with none primary fail startup naming both")
  void ambiguousServiceFailsStartup() {
    runner("catalog:Catalog", "spare:Catalog", "labels:Labels")
      .withUserConfiguration(type("LineApi"))
      .run(context -> {
        final var failure = context.getStartupFailure();
        assertNotNull(failure);
        assertTrue(
          causes(failure).contains(
            "The bean of the @Bridge field Shop.LINE needs one bean of fx.Catalog for compute(Line::getPrice," +
              " service(Catalog::price)), and the application declares 2, catalog and spare, with none primary."
          ),
          () -> causes(failure)
        );
      });
  }

  @Test
  @DisplayName(
    "two fields of one pair are two beans, each injected by its name, and an unqualified injection point is" +
      " the container's own ambiguity, naming both"
  )
  void twoFieldsOfOnePairAreTwoBeans() {
    runner("catalog:Catalog", "labels:Labels")
      .withUserConfiguration(type("rc.Clerks"))
      .run(context -> {
        assertTrue(context.getStartupFailure() == null, () -> causes(context.getStartupFailure()));
        final var clerks = context.getBean(type("rc.Clerks"));
        final var sale = type("rc.Sale").getConstructors()[0].newInstance("S-1", "gift wrap", "bin 7");
        assertEquals("Receipt[number=S-1, note=gift wrap]", String.valueOf(forward(clerks, "shop", sale)));
        assertEquals("Receipt[number=S-1, note=bin 7]", String.valueOf(forward(clerks, "warehouse", sale)));
      });
    runner("catalog:Catalog", "labels:Labels")
      .withUserConfiguration(type("rc.Clerk"))
      .run(context -> {
        final var failure = context.getStartupFailure();
        assertNotNull(failure);
        NoUniqueBeanDefinitionException unique = null;
        for (Throwable at = failure; at != null; at = at.getCause()) if (
          at instanceof NoUniqueBeanDefinitionException found
        ) unique = found;
        assertNotNull(unique, () -> causes(failure));
        assertEquals(Set.of("ShopMappers.RECEIPT", "WarehouseMappers.RECEIPT"), Set.copyOf(unique.getBeanNamesFound()));
      });
  }

  /** What the mapper in {@code holder}'s field {@code name} gives for {@code source}. */
  @SuppressWarnings("unchecked")
  private static Object forward(final Object holder, final String name, final Object source)
    throws ReflectiveOperationException {
    return ((Mapper<Object, Object>) holder.getClass().getField(name).get(holder)).map(source);
  }

  /**
   * Registers, as the application would, a bean named {@code name} of {@code type} holding {@code
   * value}.
   */
  private static void own(
    final ConfigurableApplicationContext context,
    final String name,
    final ResolvableType type,
    final Object value
  ) {
    final var definition = new RootBeanDefinition();
    definition.setTargetType(type);
    definition.setInstanceSupplier(() -> value);
    ((BeanDefinitionRegistry) context).registerBeanDefinition(name, definition);
  }

  private static String causes(final Throwable failure) {
    final var out = new StringBuilder();
    for (Throwable at = failure; at != null; at = at.getCause()) out.append(at.getMessage()).append('\n');
    return out.toString();
  }
}
