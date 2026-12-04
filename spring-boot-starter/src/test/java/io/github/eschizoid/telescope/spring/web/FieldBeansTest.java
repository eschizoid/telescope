package io.github.eschizoid.telescope.spring.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.eschizoid.telescope.codegen.BridgeProcessor;
import io.github.eschizoid.telescope.codegen.ProcessorHarness;
import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.spring.TelescopeBridgeFields;
import io.github.eschizoid.telescope.spring.TelescopeMapperRegistry;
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
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.aot.ApplicationContextAotGenerator;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.ResolvableType;
import org.springframework.http.MediaType;
import org.springframework.javapoet.ClassName;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Pins the beans the starter registers for {@code @Bridge} fields: one per field, of the field's
 * own type and named after it. A field whose rows call a service is bound to the context's bean of
 * each service, and a service with no bean, or two with none primary, fails startup naming the
 * field, the row and the service; any other field's bean is the field's own value, built only when
 * something injects it; a private field has none; a {@code Mapper} field's bean joins the registry;
 * a bean of the same type the application declares stands beside the field's; and a mapped endpoint
 * converts through the field's bean. The model is compiled with the processor into a loader of its
 * own, so no other test's context sees its fields.
 */
class FieldBeansTest {

  private static final String SHOP = """
    package fx;

    import static io.github.eschizoid.telescope.Telescope.edits;
    import static io.github.eschizoid.telescope.Telescope.mapper;
    import static io.github.eschizoid.telescope.Telescope.mapperForward;
    import static io.github.eschizoid.telescope.mapping.Mapping.compute;
    import static io.github.eschizoid.telescope.mapping.Mapping.service;
    import static io.github.eschizoid.telescope.mapping.Mapping.toOrElseGet;

    import io.github.eschizoid.telescope.annotations.Bridge;
    import io.github.eschizoid.telescope.conversion.EditMapper;
    import io.github.eschizoid.telescope.conversion.ForwardMapper;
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
      public static final ForwardMapper<Line, LineView> VIEW = mapperForward(
        Line.class,
        LineView.class,
        compute(LineView::label, service(Labels::label))
      );

      @Bridge
      public static final Mapper<Tag, TagDto> TAG = mapper(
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
      import io.github.eschizoid.telescope.spring.web.TelescopeGetMapping;
      import org.springframework.web.bind.annotation.PathVariable;
      import org.springframework.web.bind.annotation.RestController;

      @RestController
      public class LineApi {
        private final EditMapper<LineChanges, Line> lines;

        public LineApi(final EditMapper<LineChanges, Line> lines) {
          this.lines = lines;
        }

        @TelescopeGetMapping(value = "/lines/{sku}", to = LineView.class)
        public Line line(@PathVariable("sku") final String sku) {
          return lines.forward(new LineChanges(sku));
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
      import io.github.eschizoid.telescope.conversion.ForwardMapper;
      final class Ms {
        private Ms() {}
        @Bridge
        static final ForwardMapper<D, DDto> PLAIN = mapperForward(D.class, DDto.class);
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
      import io.github.eschizoid.telescope.conversion.ForwardMapper;
      public final class Mappers {
        private Mappers() {}
        @Bridge
        public static final ForwardMapper<Item, ItemDto> DTO = mapperForward(Item.class, ItemDto.class);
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
      import io.github.eschizoid.telescope.conversion.ForwardMapper;
      public final class Mappers {
        private Mappers() {}
        @Bridge
        public static final ForwardMapper<Item, ItemDto> DTO = mapperForward(Item.class, ItemDto.class);
      }
      """
    ),
    ProcessorHarness.source(
      "fx.NoteUser",
      """
      package fx;
      import io.github.eschizoid.telescope.conversion.ForwardMapper;
      public class NoteUser {
        public NoteUser(final ForwardMapper<Note, NoteDto> notes) {}
      }
      """
    ),
    ProcessorHarness.source("fx.MemoDto", "package fx; public record MemoDto(String text) {}"),
    ProcessorHarness.source("fx.Tip", "package fx; public record Tip(String text) {}"),
    ProcessorHarness.source("fx.TipDto", "package fx; public record TipDto(String text) {}"),
    ProcessorHarness.source(
      "fx.Notes",
      """
      package fx;
      import static io.github.eschizoid.telescope.Telescope.mapper;
      import static io.github.eschizoid.telescope.Telescope.mapperForward;
      import static io.github.eschizoid.telescope.mapping.Mapping.constant;
      import io.github.eschizoid.telescope.annotations.Bridge;
      import io.github.eschizoid.telescope.conversion.ForwardMapper;
      import io.github.eschizoid.telescope.conversion.Mapper;
      public final class Notes {
        private Notes() {}
        @Bridge
        public static final ForwardMapper<Note, NoteDto> NOTE = mapperForward(
          Note.class, NoteDto.class, constant(NoteDto::label, "service(none)"));
        @Bridge
        public static final Mapper<Memo, MemoDto> MEMO = mapper(Memo.class, MemoDto.class);
        @Bridge
        private static final ForwardMapper<Tip, TipDto> TIP = mapperForward(Tip.class, TipDto.class);
        public static TipDto tip(final Tip tip) { return TIP.forward(tip); }
      }
      """
    ),
    ProcessorHarness.source(
      "fx.LineIntake",
      """
      package fx;
      import io.github.eschizoid.telescope.spring.web.TelescopeRequestBody;
      import org.springframework.web.bind.annotation.PostMapping;
      import org.springframework.web.bind.annotation.RestController;
      @RestController
      public class LineIntake {
        @PostMapping("/lines")
        public int add(@TelescopeRequestBody(from = LineChanges.class) final Line line) {
          return line.getPrice();
        }
      }
      """
    )
  );

  /**
   * Two fields for one pair, as two compilations that never saw each other would record them: each
   * provider is written by hand, and an endpoint maps the pair.
   */
  private static final List<JavaFileObject> TWO_FIELDS = List.of(
    ProcessorHarness.source("fq.Coin", "package fq; public record Coin(String id) {}"),
    ProcessorHarness.source("fq.CoinDto", "package fq; public record CoinDto(String id) {}"),
    ProcessorHarness.source("fq.FirstCoins", "package fq; public final class FirstCoins {}"),
    ProcessorHarness.source("fq.SecondCoins", "package fq; public final class SecondCoins {}"),
    ProcessorHarness.source("fq.FirstCoinsProvider", provider("FirstCoins")),
    ProcessorHarness.source("fq.SecondCoinsProvider", provider("SecondCoins")),
    ProcessorHarness.source(
      "fq.CoinApi",
      """
      package fq;
      import io.github.eschizoid.telescope.spring.web.TelescopeGetMapping;
      import org.springframework.web.bind.annotation.RestController;
      @RestController
      public class CoinApi {
        @TelescopeGetMapping(value = "/coin", to = CoinDto.class)
        public Coin coin() {
          return new Coin("c");
        }
      }
      """
    )
  );

  private static String provider(final String declaring) {
    return """
    package fq;
    import io.github.eschizoid.telescope.conversion.BridgeProvider;
    import io.github.eschizoid.telescope.conversion.ForwardMapper;
    public final class DECLARINGProvider implements BridgeProvider {
      public Class<?> sourceType() { return Coin.class; }
      public Class<?> targetType() { return CoinDto.class; }
      public Class<?> declaringType() { return DECLARING.class; }
      public String fieldName() { return "COIN"; }
      public Class<?> fieldType() { return ForwardMapper.class; }
      public Object bridge() { return "no bridge"; }
    }
    """.replace("DECLARING", declaring);
  }

  private static Path modelDir;
  private static ClassLoader loader;
  private static ClassLoader twoFields;

  @BeforeAll
  static void compile() throws IOException {
    modelDir = compiled(MODEL, "");
    loader = loaderOf(modelDir);
    twoFields = loaderOf(compiled(TWO_FIELDS, "fq.FirstCoinsProvider\nfq.SecondCoinsProvider\n"));
  }

  /**
   * A directory holding {@code sources} compiled with the processor, whose provider list is the one
   * the processor wrote, else {@code providers}.
   */
  private static Path compiled(final List<JavaFileObject> sources, final String providers) throws IOException {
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
    if (!providers.isEmpty()) {
      final var file = dir.resolve("META-INF/services/" + BridgeProvider.class.getName());
      Files.createDirectories(file.getParent());
      Files.writeString(file, providers);
    }
    return dir;
  }

  private static ClassLoader loaderOf(final Path dir) throws IOException {
    return new URLClassLoader(new URL[] { dir.toUri().toURL() }, FieldBeansTest.class.getClassLoader());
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
      assertNotNull(context.getBean("Shop.VIEW", ForwardMapper.class));
      final var tags = context.getBean(TelescopeMapperRegistry.class).get(type("Tag"), type("TagDto"));
      assertEquals(
        "TagDto[name=untagged]",
        String.valueOf(
          ((Mapper<Object, Object>) tags).forward(type("Tag").getConstructors()[0].newInstance((Object) null))
        )
      );
    });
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
      final var type = ResolvableType.forClassWithGenerics(ForwardMapper.class, type("Note"), type("NoteDto"));
      assertSame(field("Notes", "NOTE"), context.getBeanProvider(type).getObject());
      assertTrue(factory.containsSingleton("Notes.NOTE"));
    });
  }

  @Test
  @DisplayName("a Mapper field calling no service joins the registry as its own value")
  void mapperFieldCallingNoServiceJoinsTheRegistry() {
    runner("catalog:Catalog", "labels:Labels").run(context -> {
      assertTrue(context.getStartupFailure() == null, () -> String.valueOf(context.getStartupFailure()));
      assertSame(
        field("Notes", "MEMO"),
        context.getBean(TelescopeMapperRegistry.class).get(type("Memo"), type("MemoDto"))
      );
    });
  }

  @Test
  @DisplayName("a private field has no bean")
  void privateFieldHasNoBean() {
    runner("catalog:Catalog", "labels:Labels").run(context -> {
      assertTrue(context.getStartupFailure() == null, () -> String.valueOf(context.getStartupFailure()));
      assertFalse(context.containsBean("Notes.TIP"));
      final var type = ResolvableType.forClassWithGenerics(ForwardMapper.class, type("Tip"), type("TipDto"));
      assertEquals(0, context.getBeanNamesForType(type).length);
    });
  }

  @Test
  @DisplayName(
    "a bean of a field's type the application declares stands beside the field's: an unqualified injection point" +
      " fails naming both, and the field's name picks the field's"
  )
  void applicationBeanOfTheSameTypeStandsBeside() {
    final var type = ResolvableType.forClassWithGenerics(ForwardMapper.class, type("Note"), type("NoteDto"));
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
  @DisplayName("two fields compiled apart for one pair fail startup where an endpoint maps the pair, naming both")
  void twoFieldsForOnePairAreRefused() {
    WebMvcTestSupport.runner()
      .withClassLoader(twoFields)
      .withUserConfiguration(load(twoFields, "fq.CoinApi"))
      .run(context -> {
        final var failure = context.getStartupFailure();
        assertNotNull(failure);
        assertTrue(
          causes(failure).contains(
            "CoinApi#coin: Two @Bridge fields declare Coin -> CoinDto, fq.FirstCoins.COIN and fq.SecondCoins.COIN, so" +
              " the endpoint cannot tell which maps it."
          ),
          () -> causes(failure)
        );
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
        System.getProperty("java.class.path") + File.pathSeparator + modelDir,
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
  @DisplayName(
    "a Mapper bean the application declares for a Mapper field's pair fails the registry, naming both beans and the" +
      " field's"
  )
  void applicationMapperForAFieldsPairFailsTheRegistry() {
    final var type = ResolvableType.forClassWithGenerics(Mapper.class, type("Memo"), type("MemoDto"));
    runner("catalog:Catalog", "labels:Labels")
      .withInitializer(context -> own(context, "ownMemo", type, field("Notes", "MEMO")))
      .run(context -> {
        final var failure = context.getStartupFailure();
        assertNotNull(failure);
        final var message = causes(failure);
        assertTrue(message.contains("Duplicate Mapper for type pair fx.Memo -> fx.MemoDto, the beans "), message);
        assertTrue(
          message.contains("the beans ownMemo and Notes.MEMO.") ||
            message.contains("the beans Notes.MEMO and ownMemo."),
          message
        );
        assertTrue(
          message.contains(
            "A @Bridge field's mapper is a bean of its own, named after the field, so a bean of your own that returns" +
              " the field is a second Mapper for the pair: remove it and inject the field's bean."
          ),
          message
        );
      });
  }

  @Test
  @DisplayName("a mapped endpoint converts through the bound bean of the field declaring its pair")
  void endpointUsesTheBoundBean() {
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
  @DisplayName("a request body whose pair an edit mapper field with services declares converts through its bean")
  void requestBodyThroughAnEditMapperField() {
    runner("catalog:Catalog", "labels:Labels")
      .withUserConfiguration(type("LineIntake"))
      .run(context -> {
        assertTrue(context.getStartupFailure() == null, () -> causes(context.getStartupFailure()));
        MockMvcBuilders.webAppContextSetup(context.getSourceApplicationContext())
          .build()
          .perform(post("/lines").contentType(MediaType.APPLICATION_JSON).content("{\"sku\":\"abcd\"}"))
          .andExpect(status().isOk())
          .andExpect(content().string("40"));
      });
  }

  @Test
  @DisplayName("a service with no bean fails startup naming the field, the row and the service")
  void missingServiceFailsStartup() {
    runner("labels:Labels").run(context -> {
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
    runner("catalog:Catalog", "spare:Catalog", "labels:Labels").run(context -> {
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

  private static Class<?> load(final ClassLoader from, final String name) {
    try {
      return from.loadClass(name);
    } catch (final ClassNotFoundException e) {
      throw new IllegalStateException(e);
    }
  }

  private static String causes(final Throwable failure) {
    final var out = new StringBuilder();
    for (Throwable at = failure; at != null; at = at.getCause()) out.append(at.getMessage()).append('\n');
    return out.toString();
  }
}
