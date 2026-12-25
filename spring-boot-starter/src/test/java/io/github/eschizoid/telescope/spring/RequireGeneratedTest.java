package io.github.eschizoid.telescope.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.codegen.BridgeProcessor;
import io.github.eschizoid.telescope.codegen.ProcessorHarness;
import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.BridgeRegistry;
import io.github.eschizoid.telescope.conversion.Mapper;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import javax.annotation.processing.Processor;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.beans.factory.NoUniqueBeanDefinitionException;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.boot.diagnostics.FailureAnalyzer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.ResolvableType;
import org.springframework.core.env.Environment;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.support.SpringFactoriesLoader;
import org.springframework.core.io.support.SpringFactoriesLoader.ArgumentResolver;

/**
 * The starter's side of which path a mapper field runs. With the {@code
 * telescope.require-generated} system property set, a context initialises every class the processor
 * recorded before any singleton, so a field whose provider is missing fails startup with no bean
 * touching it, and a bean initialising an uncompiled {@code @Bridge} field fails startup naming it.
 * An injection point asking for a mapper no bean has the type of is explained by naming
 * {@code @Bridge}, or every field of the pair declared as another mapper type; two beans of the
 * type, a bean whose qualifier does not match, and a bean of the type in a parent context are left
 * to Spring Boot's own report. Each model is compiled into a loader of its own, so its classes are
 * initialised in each test afresh.
 */
class RequireGeneratedTest {

  private static final List<JavaFileObject> UNPROCESSED = List.of(
    ProcessorHarness.source("ns.Item", "package ns; public record Item(String name) {}"),
    ProcessorHarness.source("ns.ItemDto", "package ns; public record ItemDto(String name) {}"),
    ProcessorHarness.source(
      "ns.Mappers",
      """
      package ns;
      import io.github.eschizoid.telescope.Telescope;
      import io.github.eschizoid.telescope.annotations.Bridge;
      import io.github.eschizoid.telescope.conversion.Mapper;
      public final class Mappers {
        private Mappers() {}
        @Bridge
        public static final Mapper<Item, ItemDto> DTO = Telescope.mapperForward(Item.class, ItemDto.class);
      }
      """
    ),
    ProcessorHarness.source(
      "ns.Uses",
      """
      package ns;
      public class Uses {
        public final Object mapper = Mappers.DTO;
      }
      """
    ),
    ProcessorHarness.source(
      "ns.Injects",
      """
      package ns;
      import io.github.eschizoid.telescope.conversion.Mapper;
      public class Injects {
        public Injects(final Mapper<Item, ItemDto> dto) {}
      }
      """
    ),
    ProcessorHarness.source(
      "ns.InjectsQualified",
      """
      package ns;
      import io.github.eschizoid.telescope.conversion.Mapper;
      import org.springframework.beans.factory.annotation.Qualifier;
      public class InjectsQualified {
        public InjectsQualified(@Qualifier("nope") final Mapper<Item, ItemDto> dto) {}
      }
      """
    ),
    ProcessorHarness.source(
      "ns.TwoMappers",
      """
      package ns;
      import static io.github.eschizoid.telescope.Telescope.map;
      import io.github.eschizoid.telescope.conversion.Mapper;
      import org.springframework.context.annotation.Bean;
      public class TwoMappers {
        @Bean
        public Mapper<Item, ItemDto> first() { return map(Item.class).to(ItemDto.class); }
        @Bean
        public Mapper<Item, ItemDto> second() { return map(Item.class).to(ItemDto.class); }
      }
      """
    ),
    ProcessorHarness.source(
      "ns.OneMapper",
      """
      package ns;
      import static io.github.eschizoid.telescope.Telescope.map;
      import io.github.eschizoid.telescope.conversion.Mapper;
      import org.springframework.context.annotation.Bean;
      public class OneMapper {
        @Bean
        public Mapper<Item, ItemDto> dto() { return map(Item.class).to(ItemDto.class); }
      }
      """
    ),
    ProcessorHarness.source(
      "ns.InjectsUpdater",
      """
      package ns;
      import io.github.eschizoid.telescope.conversion.Updater;
      public class InjectsUpdater {
        public InjectsUpdater(final Updater<ItemDto, Item> changes) {}
      }
      """
    ),
    ProcessorHarness.source(
      "ns.InjectsText",
      """
      package ns;
      public class InjectsText {
        public InjectsText(final CharSequence text) {}
      }
      """
    )
  );

  private static final List<JavaFileObject> PROCESSED = List.of(
    ProcessorHarness.source("nr.Coin", "package nr; public record Coin(String name) {}"),
    ProcessorHarness.source("nr.CoinDto", "package nr; public record CoinDto(String name) {}"),
    ProcessorHarness.source(
      "nr.Coins",
      """
      package nr;
      import io.github.eschizoid.telescope.Telescope;
      import io.github.eschizoid.telescope.annotations.Bridge;
      import io.github.eschizoid.telescope.conversion.TwoWayMapper;
      public final class Coins {
        private Coins() {}
        @Bridge
        public static final TwoWayMapper<Coin, CoinDto> COIN = Telescope.mapper(Coin.class, CoinDto.class);
      }
      """
    ),
    ProcessorHarness.source(
      "nr.WantsMapper",
      """
      package nr;
      import io.github.eschizoid.telescope.conversion.TwoWayMapper;
      public class WantsMapper {
        public WantsMapper(final TwoWayMapper<Coin, CoinDto> coins) {}
      }
      """
    ),
    ProcessorHarness.source(
      "nr.WantsQualifiedMapper",
      """
      package nr;
      import io.github.eschizoid.telescope.conversion.Mapper;
      import org.springframework.beans.factory.annotation.Qualifier;
      public class WantsQualifiedMapper {
        public WantsQualifiedMapper(@Qualifier("nope") final Mapper<Coin, CoinDto> coins) {}
      }
      """
    ),
    ProcessorHarness.source(
      "nr.CoinMapperBean",
      """
      package nr;
      import static io.github.eschizoid.telescope.Telescope.map;
      import io.github.eschizoid.telescope.conversion.Mapper;
      import org.springframework.context.annotation.Bean;
      public class CoinMapperBean {
        @Bean
        public Mapper<Coin, CoinDto> coins() { return map(Coin.class).to(CoinDto.class); }
      }
      """
    ),
    ProcessorHarness.source(
      "nr.WantsForward",
      """
      package nr;
      import io.github.eschizoid.telescope.conversion.Mapper;
      public class WantsForward {
        public WantsForward(final Mapper<Coin, CoinDto> coins) {}
      }
      """
    )
  );

  // An updater of one pair, two updaters of another declared in two classes, and a bean asking for
  // a forward mapper of each pair.
  private static final List<JavaFileObject> CHAINS = List.of(
    ProcessorHarness.source(
      "nu.Shelf",
      """
      package nu;
      public class Shelf {
        private String name;
        public String getName() { return name; }
        public void setName(final String v) { name = v; }
      }
      """
    ),
    ProcessorHarness.source("nu.Rename", "package nu; public record Rename(String name) {}"),
    ProcessorHarness.source("nu.Restock", "package nu; public record Restock(String name) {}"),
    ProcessorHarness.source(
      "nu.Shelves",
      """
      package nu;
      import static io.github.eschizoid.telescope.Telescope.apply;
      import io.github.eschizoid.telescope.conversion.Updater;
      public interface Shelves {
        Updater<Rename, Shelf> RENAME = apply(Rename.class).to(Shelf.class);
        Updater<Restock, Shelf> RESTOCK = apply(Restock.class).to(Shelf.class);
      }
      """
    ),
    ProcessorHarness.source(
      "nu.MoreShelves",
      """
      package nu;
      import static io.github.eschizoid.telescope.Telescope.apply;
      import io.github.eschizoid.telescope.conversion.Updater;
      public interface MoreShelves {
        Updater<Restock, Shelf> RESTOCK = apply(Restock.class).to(Shelf.class);
      }
      """
    ),
    ProcessorHarness.source(
      "nu.WantsRename",
      """
      package nu;
      import io.github.eschizoid.telescope.conversion.Mapper;
      public class WantsRename {
        public WantsRename(final Mapper<Rename, Shelf> shelves) {}
      }
      """
    ),
    ProcessorHarness.source(
      "nu.WantsRestock",
      """
      package nu;
      import io.github.eschizoid.telescope.conversion.Mapper;
      public class WantsRestock {
        public WantsRestock(final Mapper<Restock, Shelf> shelves) {}
      }
      """
    )
  );

  // Two mappers of one class and a private updater of another, compiled with the processor; one
  // copy keeps the providers' registration, so every chain runs generated code, and another loses
  // it, so the mappers have none, while the private updater finds its code by its class's name.
  private static final List<JavaFileObject> COINS = List.of(
    ProcessorHarness.source("nk.Coin", "package nk; public record Coin(String name) {}"),
    ProcessorHarness.source("nk.CoinDto", "package nk; public record CoinDto(String name) {}"),
    ProcessorHarness.source("nk.Tag", "package nk; public record Tag(String name) {}"),
    ProcessorHarness.source(
      "nk.Purse",
      """
      package nk;
      public class Purse {
        private String name;
        public String getName() { return name; }
        public void setName(final String v) { name = v; }
      }
      """
    ),
    ProcessorHarness.source(
      "nk.Coins",
      """
      package nk;
      import static io.github.eschizoid.telescope.Telescope.map;
      import io.github.eschizoid.telescope.conversion.Mapper;
      public interface Coins {
        Mapper<Coin, CoinDto> COIN = map(Coin.class).to(CoinDto.class);
        Mapper<Coin, Tag> TAG = map(Coin.class).to(Tag.class);
      }
      """
    ),
    ProcessorHarness.source(
      "nk.Purses",
      """
      package nk;
      import static io.github.eschizoid.telescope.Telescope.apply;
      import io.github.eschizoid.telescope.conversion.Updater;
      public final class Purses {
        private Purses() {}
        private static final Updater<Tag, Purse> RENAME = apply(Tag.class).to(Purse.class);
        public static Purse rename(final Purse purse, final Tag tag) { return RENAME.update(purse, tag); }
      }
      """
    )
  );

  // A mapper held by a private field, whose generated code no provider names.
  private static final List<JavaFileObject> HIDDEN = List.of(
    ProcessorHarness.source("np.Coin", "package np; public record Coin(String name) {}"),
    ProcessorHarness.source("np.CoinDto", "package np; public record CoinDto(String name) {}"),
    ProcessorHarness.source(
      "np.Hidden",
      """
      package np;
      import static io.github.eschizoid.telescope.Telescope.map;
      import io.github.eschizoid.telescope.conversion.Mapper;
      public final class Hidden {
        private Hidden() {}
        private static final Mapper<Coin, CoinDto> COIN = map(Coin.class).to(CoinDto.class);
        public static CoinDto view(final Coin coin) { return COIN.map(coin); }
      }
      """
    )
  );

  private static final String COINS_PROVIDER = """
    package nm;
    import io.github.eschizoid.telescope.conversion.BridgeProvider;
    import io.github.eschizoid.telescope.conversion.TYPE;
    public final class NAMEProvider implements BridgeProvider {
      public Class<?> sourceType() { return Coin.class; }
      public Class<?> targetType() { return CoinDto.class; }
      public Class<?> declaringType() { return NAME.class; }
      public String fieldName() { return "COIN"; }
      public Class<?> fieldType() { return TYPE.class; }
      public Object bridge() { return "no bridge"; }
    }
    """;

  // Two fields of one pair, recorded by hand-written providers as two compilations would record
  // them, the second listed first.
  private static final List<JavaFileObject> TWO_FIELDS = List.of(
    ProcessorHarness.source("nm.Coin", "package nm; public record Coin(String name) {}"),
    ProcessorHarness.source("nm.CoinDto", "package nm; public record CoinDto(String name) {}"),
    ProcessorHarness.source("nm.FirstCoins", "package nm; public final class FirstCoins {}"),
    ProcessorHarness.source("nm.SecondCoins", "package nm; public final class SecondCoins {}"),
    ProcessorHarness.source(
      "nm.FirstCoinsProvider",
      COINS_PROVIDER.replace("NAME", "FirstCoins").replace("TYPE", "Mapper")
    ),
    ProcessorHarness.source(
      "nm.SecondCoinsProvider",
      COINS_PROVIDER.replace("NAME", "SecondCoins").replace("TYPE", "Updater")
    ),
    ProcessorHarness.source(
      "nm.WantsMapper",
      """
      package nm;
      import io.github.eschizoid.telescope.conversion.TwoWayMapper;
      public class WantsMapper {
        public WantsMapper(final TwoWayMapper<Coin, CoinDto> coins) {}
      }
      """
    )
  );

  // A third field of the pair, declared as the same type as the first, so naming a type no longer
  // picks one bean.
  private static final List<JavaFileObject> THREE_FIELDS = Stream.concat(
    TWO_FIELDS.stream(),
    Stream.of(
      ProcessorHarness.source("nm.ThirdCoins", "package nm; public final class ThirdCoins {}"),
      ProcessorHarness.source(
        "nm.ThirdCoinsProvider",
        COINS_PROVIDER.replace("NAME", "ThirdCoins").replace("TYPE", "Mapper")
      )
    )
  ).toList();

  private static Path unprocessed;
  private static Path twoFields;
  private static Path threeFields;
  private static Path processed;
  private static Path unregistered;
  private static Path chains;
  private static Path generated;
  private static Path ungenerated;
  private static Path hidden;

  @BeforeAll
  static void compile() throws IOException {
    unprocessed = compiled(UNPROCESSED, List.of());
    processed = compiled(PROCESSED, List.of(new BridgeProcessor()));
    chains = compiled(CHAINS, List.of(new BridgeProcessor()));
    unregistered = compiled(PROCESSED, List.of(new BridgeProcessor()));
    Files.delete(unregistered.resolve("META-INF/services/" + BridgeProvider.class.getName()));
    generated = compiled(COINS, List.of(new BridgeProcessor()));
    ungenerated = compiled(COINS, List.of(new BridgeProcessor()));
    hidden = compiled(HIDDEN, List.of(new BridgeProcessor()));
    Files.delete(ungenerated.resolve("META-INF/services/" + BridgeProvider.class.getName()));
    twoFields = compiled(TWO_FIELDS, List.of());
    final var services = twoFields.resolve("META-INF/services/" + BridgeProvider.class.getName());
    Files.createDirectories(services.getParent());
    Files.writeString(services, "nm.SecondCoinsProvider\nnm.FirstCoinsProvider\n");
    threeFields = compiled(THREE_FIELDS, List.of());
    final var three = threeFields.resolve("META-INF/services/" + BridgeProvider.class.getName());
    Files.createDirectories(three.getParent());
    Files.writeString(three, "nm.ThirdCoinsProvider\nnm.SecondCoinsProvider\nnm.FirstCoinsProvider\n");
  }

  /**
   * A directory holding {@code sources} compiled with {@code processors}, classes and resources.
   */
  private static Path compiled(final List<JavaFileObject> sources, final List<Processor> processors)
    throws IOException {
    final var compilation = ProcessorHarness.compileFully(
      processors,
      List.of(),
      sources.toArray(JavaFileObject[]::new)
    );
    assertTrue(compilation.success(), compilation::errorMessages);
    final var dir = Files.createTempDirectory("require-generated");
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

  @AfterEach
  void clear() {
    System.clearProperty(BridgeRegistry.REQUIRE_GENERATED);
  }

  private static URLClassLoader loader(final Path dir) throws IOException {
    return new URLClassLoader(new URL[] { dir.toUri().toURL() }, RequireGeneratedTest.class.getClassLoader());
  }

  private static ApplicationContextRunner runner(final ClassLoader loader) {
    return new ApplicationContextRunner()
      .withClassLoader(loader)
      .withConfiguration(AutoConfigurations.of(TelescopeAutoConfiguration.class));
  }

  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static ApplicationContextRunner runner(final ClassLoader loader, final String bean) throws Exception {
    return runner(loader).withBean((Class) loader.loadClass(bean));
  }

  @Test
  @DisplayName("required, a field whose provider is missing fails startup with no bean touching its class")
  void requiredInitialisesTheRecordedClasses() throws Exception {
    System.setProperty(BridgeRegistry.REQUIRE_GENERATED, "true");
    try (final var loader = loader(unregistered)) {
      runner(loader).run(context -> {
        final var failure = context.getStartupFailure();
        assertNotNull(failure, "the context started");
        assertTrue(
          messages(failure).contains(
            "telescope.require-generated is set, and the @Bridge field nr.Coins.COIN (Coin → CoinDto) would run on" +
              " the runtime path: telescope-codegen generated nr.CoinToCoinDtoBridge from its rows, but" +
              " ServiceLoader finds no provider for it. Keep" +
              " META-INF/services/io.github.eschizoid.telescope.conversion.BridgeProvider in the jar and in the" +
              " native image, and in a named module declare nr.CoinToCoinDtoBridgeProvider in its provides" +
              " directive."
          ),
          () -> messages(failure)
        );
      });
    }
  }

  @Test
  @DisplayName("required, an application whose chains all run generated code starts, a private updater's included")
  void requiredAllGeneratedStarts() throws Exception {
    System.setProperty(BridgeRegistry.REQUIRE_GENERATED, "true");
    try (final var loader = loader(generated)) {
      application(loader, "nk").run(context -> assertNull(context.getStartupFailure()));
    }
  }

  @Test
  @DisplayName(
    "required, the application's chains with no generated code fail startup together, in the words their first map" +
      " uses, and a private updater that finds its code passes"
  )
  void requiredRefusesTheChainsWithNoGeneratedCode() throws Exception {
    System.setProperty(BridgeRegistry.REQUIRE_GENERATED, "true");
    final var coin = firstMapRefusal(ungenerated, "nk.Coins", "COIN", "nk.Coin");
    final var tag = firstMapRefusal(ungenerated, "nk.Coins", "TAG", "nk.Coin");
    try (final var loader = loader(ungenerated)) {
      application(loader, "nk").run(context -> {
        final var lines = refusalLines(context.getStartupFailure(), "nk.Coins.COIN (");
        assertEquals(2, lines.size(), lines::toString);
        final var coinLine = lines
          .stream()
          .filter(line -> line.contains("nk.Coins.COIN (Coin → CoinDto)"))
          .findFirst();
        final var tagLine = lines
          .stream()
          .filter(line -> line.contains("nk.Coins.TAG (Coin → Tag)"))
          .findFirst();
        assertTrue(coinLine.isPresent() && coin.endsWith(coinLine.get()), () -> lines + " against " + coin);
        assertTrue(tagLine.isPresent() && tag.endsWith(tagLine.get()), () -> lines + " against " + tag);
        assertTrue(coinLine.get().startsWith("telescope.require-generated is set, and the mapper "), coinLine::get);
      });
    }
  }

  @Test
  @DisplayName("required, a mapper held by a private field fails startup saying the field must not be private")
  void requiredRefusesAPrivateMapper() throws Exception {
    System.setProperty(BridgeRegistry.REQUIRE_GENERATED, "true");
    final var first = firstMapRefusal(hidden, "np.Hidden", "COIN", "np.Coin");
    try (final var loader = loader(hidden)) {
      application(loader, "np").run(context -> {
        final var lines = refusalLines(context.getStartupFailure(), "np.Hidden.COIN (");
        assertEquals(
          List.of(
            "telescope.require-generated is set, and the mapper np.Hidden.COIN (Coin → CoinDto) has no generated" +
              " code: the field is private, and the code telescope-codegen generates finds a mapper by a field it" +
              " can read. Declare the field package-private or wider."
          ),
          lines
        );
        assertTrue(first.endsWith(lines.getFirst()), first);
      });
    }
  }

  @Test
  @DisplayName("not required, the application's chains with no generated code start")
  void notRequiredTheChainsStart() throws Exception {
    try (final var loader = loader(ungenerated)) {
      application(loader, "nk").run(context -> assertNull(context.getStartupFailure()));
    }
  }

  /** A context of the starter whose application lives in the package {@code root}. */
  private static ApplicationContextRunner application(final ClassLoader loader, final String root) {
    return runner(loader).withInitializer(context ->
      AutoConfigurationPackages.register((BeanDefinitionRegistry) context, root)
    );
  }

  /** The lines of the exception among {@code failure}'s causes whose message holds {@code mark}. */
  private static List<String> refusalLines(final Throwable failure, final String mark) {
    assertNotNull(failure, "the context started");
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause.getMessage() != null && cause.getMessage().contains(mark)) return cause.getMessage().lines().toList();
    }
    throw new AssertionError(messages(failure));
  }

  /**
   * What the first {@code map} of the chain in {@code owner}'s field {@code field}, compiled into
   * {@code dir}, is refused with in a loader of its own while generated code is required, mapping
   * an instance of {@code source} made of one string.
   */
  @SuppressWarnings("unchecked")
  private static String firstMapRefusal(final Path dir, final String owner, final String field, final String source)
    throws Exception {
    try (final var loader = loader(dir)) {
      final var held = loader.loadClass(owner).getDeclaredField(field);
      held.setAccessible(true);
      final var mapper = (Mapper<Object, Object>) held.get(null);
      final var value = loader.loadClass(source).getConstructors()[0].newInstance("penny");
      try {
        mapper.map(value);
      } catch (final IllegalStateException refused) {
        return refused.getMessage();
      }
    }
    throw new AssertionError(field + " mapped with no generated code");
  }

  @Test
  @DisplayName("not required, the same context starts and initialises no recorded class")
  void notRequiredTheContextStarts() throws Exception {
    try (final var loader = loader(unregistered)) {
      runner(loader).run(context -> assertNull(context.getStartupFailure()));
    }
  }

  @Test
  @DisplayName("required, a bean initialising an uncompiled @Bridge field fails startup naming it")
  void requiredRefusesTheFieldABeanInitialises() throws Exception {
    System.setProperty(BridgeRegistry.REQUIRE_GENERATED, "true");
    try (final var loader = loader(unprocessed)) {
      runner(loader, "ns.Uses").run(context -> {
        final var failure = context.getStartupFailure();
        assertNotNull(failure, "the context started");
        assertTrue(
          messages(failure).contains(
            "telescope.require-generated is set, and the @Bridge field ns.Mappers.DTO (Item → ItemDto) would run" +
              " on the runtime path: telescope-codegen did not compile ns.Mappers, so no bridge was generated from" +
              " its rows. Put telescope-codegen on the annotation processor path of the module that compiles it."
          ),
          () -> messages(failure)
        );
      });
    }
  }

  @Test
  @DisplayName("not required, a bean initialising an uncompiled @Bridge field starts on the runtime path")
  void notRequiredTheFieldRunsOnTheRuntimePath() throws Exception {
    try (final var loader = loader(unprocessed)) {
      runner(loader, "ns.Uses").run(context -> assertNull(context.getStartupFailure()));
    }
  }

  @Test
  @DisplayName("a mapper no bean has the type of is explained by naming @Bridge and the processor")
  void aMissingMapperBeanIsExplained() throws Exception {
    try (final var loader = loader(unprocessed)) {
      final var factory = new AtomicReference<BeanFactory>();
      runner(loader, "ns.Injects")
        .withInitializer(context -> factory.set(context.getBeanFactory()))
        .run(context -> {
          final var analysis = analysis(context.getStartupFailure(), factory.get());
          assertEquals(
            "Parameter 0 of constructor in ns.Injects required a bean of type" +
              " 'io.github.eschizoid.telescope.conversion.Mapper<ns.Item, ns.ItemDto>' that could not be" +
              " found.\n\ntelescope registers a bean for each mapper telescope-codegen compiled, and none was" +
              " registered for Item → ItemDto.",
            analysis.getDescription()
          );
          assertEquals(
            "Declare the mapper as a static final field initialised by map(Item.class).to(ItemDto.class), or in the" +
              " older form mark the field holding it with @Bridge, and put telescope-codegen on the annotation" +
              " processor path of the module that compiles it.",
            analysis.getAction()
          );
        });
    }
  }

  @Test
  @DisplayName("an updater no bean has the type of is explained by naming apply and the processor")
  void aMissingUpdaterBeanIsExplained() throws Exception {
    try (final var loader = loader(unprocessed)) {
      final var factory = new AtomicReference<BeanFactory>();
      runner(loader, "ns.InjectsUpdater")
        .withInitializer(context -> factory.set(context.getBeanFactory()))
        .run(context -> {
          final var analysis = analysis(context.getStartupFailure(), factory.get());
          assertEquals(
            "Parameter 0 of constructor in ns.InjectsUpdater required a bean of type" +
              " 'io.github.eschizoid.telescope.conversion.Updater<ns.ItemDto, ns.Item>' that could not be" +
              " found.\n\ntelescope registers a bean for each updater telescope-codegen compiled, and none was" +
              " registered for ItemDto → Item.",
            analysis.getDescription()
          );
          assertEquals(
            "Declare the updater as a static final field initialised by apply(ItemDto.class).to(Item.class), and" +
              " put telescope-codegen on the annotation processor path of the module that compiles it.",
            analysis.getAction()
          );
        });
    }
  }

  @Test
  @DisplayName("a mapper type a @Bridge field of the pair is not declared as names the field and its type")
  void aFieldOfAnotherTypeIsNamed() throws Exception {
    try (final var loader = loader(processed)) {
      final var factory = new AtomicReference<BeanFactory>();
      runner(loader, "nr.WantsForward")
        .withInitializer(context -> factory.set(context.getBeanFactory()))
        .run(context -> {
          final var analysis = analysis(context.getStartupFailure(), factory.get());
          assertEquals(
            "Parameter 0 of constructor in nr.WantsForward required a bean of type" +
              " 'io.github.eschizoid.telescope.conversion.Mapper<nr.Coin, nr.CoinDto>' that could not be" +
              " found.\n\nThe @Bridge field nr.Coins.COIN converts Coin → CoinDto, and its bean is of type" +
              " TwoWayMapper<Coin, CoinDto>.",
            analysis.getDescription()
          );
          assertEquals(
            "Inject TwoWayMapper<Coin, CoinDto>, or declare nr.Coins.COIN as a Mapper<Coin, CoinDto>.",
            analysis.getAction()
          );
        });
    }
  }

  @Test
  @DisplayName("a forward mapper asked of a pair an updater changes names the updater and its type")
  void anUpdaterOfThePairIsNamed() throws Exception {
    try (final var loader = loader(chains)) {
      final var factory = new AtomicReference<BeanFactory>();
      runner(loader, "nu.WantsRename")
        .withInitializer(context -> factory.set(context.getBeanFactory()))
        .run(context -> {
          final var analysis = analysis(context.getStartupFailure(), factory.get());
          assertEquals(
            "Parameter 0 of constructor in nu.WantsRename required a bean of type" +
              " 'io.github.eschizoid.telescope.conversion.Mapper<nu.Rename, nu.Shelf>' that could not be" +
              " found.\n\nThe mapper nu.Shelves.RENAME converts Rename → Shelf, and its bean is of type" +
              " Updater<Rename, Shelf>.",
            analysis.getDescription()
          );
          assertEquals("Inject Updater<Rename, Shelf>.", analysis.getAction());
        });
    }
  }

  @Test
  @DisplayName("a forward mapper asked of a pair two updaters change names both, picked by bean name")
  void severalUpdatersOfThePairAreNamedTogether() throws Exception {
    try (final var loader = loader(chains)) {
      final var factory = new AtomicReference<BeanFactory>();
      runner(loader, "nu.WantsRestock")
        .withInitializer(context -> factory.set(context.getBeanFactory()))
        .run(context -> {
          final var analysis = analysis(context.getStartupFailure(), factory.get());
          assertEquals(
            "Parameter 0 of constructor in nu.WantsRestock required a bean of type" +
              " 'io.github.eschizoid.telescope.conversion.Mapper<nu.Restock, nu.Shelf>' that could not be" +
              " found.\n\nThe mappers MoreShelves.RESTOCK (Updater<Restock, Shelf>) and Shelves.RESTOCK" +
              " (Updater<Restock, Shelf>) convert Restock → Shelf, and none is a Mapper<Restock, Shelf>.",
            analysis.getDescription()
          );
          assertEquals(
            "Inject the type of one of them with @Qualifier and its bean name, as @Qualifier(\"MoreShelves.RESTOCK\").",
            analysis.getAction()
          );
        });
    }
  }

  @Test
  @DisplayName("a @Bridge field declared as the asked type is not named, and the default report is given")
  void aFieldOfTheAskedTypeIsNotNamed() throws Exception {
    try (final var loader = loader(processed)) {
      final var factory = new AtomicReference<BeanFactory>();
      new ApplicationContextRunner()
        .withClassLoader(loader)
        .withBean(loader.loadClass("nr.WantsMapper"))
        .withInitializer(context -> factory.set(context.getBeanFactory()))
        .run(context -> {
          final var analysis = analysis(context.getStartupFailure(), factory.get());
          assertEquals(
            "Parameter 0 of constructor in nr.WantsMapper required a bean of type" +
              " 'io.github.eschizoid.telescope.conversion.TwoWayMapper<nr.Coin, nr.CoinDto>' that could not be" +
              " found.\n\ntelescope registers a bean for each mapper field marked @Bridge that telescope-codegen" +
              " compiled, and none was registered for Coin → CoinDto.",
            analysis.getDescription()
          );
        });
    }
  }

  @Test
  @DisplayName("several @Bridge fields of the pair of other types are named together, by bean name")
  void severalFieldsAreNamedTogether() throws Exception {
    try (final var loader = loader(twoFields)) {
      final var factory = new AtomicReference<BeanFactory>();
      new ApplicationContextRunner()
        .withClassLoader(loader)
        .withBean(loader.loadClass("nm.WantsMapper"))
        .withInitializer(context -> factory.set(context.getBeanFactory()))
        .run(context -> {
          final var analysis = analysis(context.getStartupFailure(), factory.get());
          assertEquals(
            "Parameter 0 of constructor in nm.WantsMapper required a bean of type" +
              " 'io.github.eschizoid.telescope.conversion.TwoWayMapper<nm.Coin, nm.CoinDto>' that could not be" +
              " found.\n\nThe @Bridge fields FirstCoins.COIN (Mapper<Coin, CoinDto>) and" +
              " SecondCoins.COIN (Updater<Coin, CoinDto>) convert Coin → CoinDto, and none is a" +
              " TwoWayMapper<Coin, CoinDto>.",
            analysis.getDescription()
          );
          assertEquals(
            "Inject the type of one of them, or declare one of them as a TwoWayMapper<Coin, CoinDto>.",
            analysis.getAction()
          );
        });
    }
  }

  @Test
  @DisplayName("three fields, two of one type, are listed and picked by bean name with @Qualifier")
  void fieldsSharingATypeArePickedByBeanName() throws Exception {
    try (final var loader = loader(threeFields)) {
      final var factory = new AtomicReference<BeanFactory>();
      new ApplicationContextRunner()
        .withClassLoader(loader)
        .withBean(loader.loadClass("nm.WantsMapper"))
        .withInitializer(context -> factory.set(context.getBeanFactory()))
        .run(context -> {
          final var analysis = analysis(context.getStartupFailure(), factory.get());
          assertEquals(
            "Parameter 0 of constructor in nm.WantsMapper required a bean of type" +
              " 'io.github.eschizoid.telescope.conversion.TwoWayMapper<nm.Coin, nm.CoinDto>' that could not be" +
              " found.\n\nThe @Bridge fields FirstCoins.COIN (Mapper<Coin, CoinDto>), SecondCoins.COIN" +
              " (Updater<Coin, CoinDto>) and ThirdCoins.COIN (Mapper<Coin, CoinDto>) convert Coin →" +
              " CoinDto, and none is a TwoWayMapper<Coin, CoinDto>.",
            analysis.getDescription()
          );
          assertEquals(
            "Inject the type of one of them with @Qualifier and its bean name, as" +
              " @Qualifier(\"FirstCoins.COIN\"), or declare one of them as a TwoWayMapper<Coin, CoinDto>.",
            analysis.getAction()
          );
        });
    }
  }

  @Test
  @DisplayName("a parent context's bean of the asked type leaves an unmatched qualifier to Spring Boot")
  void aParentsBeanLeavesTheFailureToSpringBoot() throws Exception {
    try (final var loader = loader(processed); final var parent = new AnnotationConfigApplicationContext()) {
      parent.setClassLoader(loader);
      parent.register(loader.loadClass("nr.CoinMapperBean"));
      parent.refresh();
      final var factory = new AtomicReference<BeanFactory>();
      new ApplicationContextRunner()
        .withClassLoader(loader)
        .withParent(parent)
        .withBean(loader.loadClass("nr.WantsQualifiedMapper"))
        .withInitializer(context -> factory.set(context.getBeanFactory()))
        .run(context -> {
          assertNotNull(context.getStartupFailure(), "the context started");
          assertNull(new MissingMapperBeanAnalyzer(factory.get()).analyze(context.getStartupFailure()));
        });
    }
  }

  @Test
  @DisplayName("a missing mapper bean is left to Spring Boot when an ancestor holds a bean of the asked type")
  void anAncestorsBeanLeavesTheFailureToSpringBoot() {
    final var asked = ResolvableType.forClassWithGenerics(Mapper.class, String.class, Integer.class);
    final var missing = new NoSuchBeanDefinitionException(asked, "not an autowire candidate");
    final var parent = new DefaultListableBeanFactory();
    final var definition = new RootBeanDefinition(Mapper.class);
    definition.setTargetType(asked);
    parent.registerBeanDefinition("mapper", definition);
    assertNull(new MissingMapperBeanAnalyzer(new DefaultListableBeanFactory(parent)).analyze(missing));
  }

  @Test
  @DisplayName("two beans of the asked mapper type are left to Spring Boot's ambiguity report")
  void twoBeansOfTheTypeAreLeftToSpringBoot() throws Exception {
    try (final var loader = loader(unprocessed)) {
      final var factory = new AtomicReference<BeanFactory>();
      runner(loader, "ns.Injects")
        .withUserConfiguration(loader.loadClass("ns.TwoMappers"))
        .withInitializer(context -> factory.set(context.getBeanFactory()))
        .run(context -> {
          final var analysis = analysis(context.getStartupFailure(), factory.get());
          assertFalse(analysis.getDescription().contains("@Bridge"), analysis::getDescription);
          assertTrue(analysis.getDescription().contains("but 2 were found"), analysis::getDescription);
        });
    }
  }

  @Test
  @DisplayName("a bean of the asked mapper type whose qualifier does not match is left to Spring Boot's report")
  void aWrongQualifierIsLeftToSpringBoot() throws Exception {
    try (final var loader = loader(unprocessed)) {
      final var factory = new AtomicReference<BeanFactory>();
      runner(loader, "ns.InjectsQualified")
        .withUserConfiguration(loader.loadClass("ns.OneMapper"))
        .withInitializer(context -> factory.set(context.getBeanFactory()))
        .run(context -> {
          final var analysis = analysis(context.getStartupFailure(), factory.get());
          assertFalse(analysis.getDescription().contains("@Bridge"), analysis::getDescription);
          assertTrue(analysis.getDescription().contains("that could not be found"), analysis::getDescription);
        });
    }
  }

  @Test
  @DisplayName("a missing mapper bean is left to Spring Boot when the context holds a bean of the asked type")
  void aBeanOfTheAskedTypeLeavesTheFailureToSpringBoot() {
    final var asked = ResolvableType.forClassWithGenerics(Mapper.class, String.class, Integer.class);
    final var missing = new NoSuchBeanDefinitionException(asked, "not an autowire candidate");
    final var empty = new DefaultListableBeanFactory();
    assertNotNull(new MissingMapperBeanAnalyzer(empty).analyze(missing));
    final var holding = new DefaultListableBeanFactory();
    final var definition = new RootBeanDefinition(Mapper.class);
    definition.setTargetType(asked);
    holding.registerBeanDefinition("mapper", definition);
    assertNull(new MissingMapperBeanAnalyzer(holding).analyze(missing));
  }

  @Test
  @DisplayName("two beans of the asked mapper type are left to Spring Boot even when the context held none")
  void aNoUniqueFailureIsLeftToSpringBoot() {
    final var asked = ResolvableType.forClassWithGenerics(Mapper.class, String.class, Integer.class);
    final var ambiguous = new NoUniqueBeanDefinitionException(asked, "first", "second");
    assertNull(new MissingMapperBeanAnalyzer(new DefaultListableBeanFactory()).analyze(ambiguous));
  }

  @Test
  @DisplayName("a missing bean of any other type is left to Spring Boot's own analysis")
  void anotherMissingBeanIsLeftAlone() throws Exception {
    try (final var loader = loader(unprocessed)) {
      final var factory = new AtomicReference<BeanFactory>();
      runner(loader, "ns.InjectsText")
        .withInitializer(context -> factory.set(context.getBeanFactory()))
        .run(context -> {
          assertNotNull(context.getStartupFailure());
          assertNull(new MissingMapperBeanAnalyzer(factory.get()).analyze(context.getStartupFailure()));
        });
    }
  }

  @Test
  @DisplayName("the analyzer is registered for Spring Boot's failure analysis, ahead of its own")
  void theAnalyzerIsRegistered() {
    assertTrue(analyzers(new DefaultListableBeanFactory()).getFirst() instanceof MissingMapperBeanAnalyzer);
  }

  /** The failure analyzers Spring Boot's failure analysis builds, in its order. */
  private static List<FailureAnalyzer> analyzers(final BeanFactory beanFactory) {
    final var arguments = ArgumentResolver.of(BeanFactory.class, beanFactory).and(
      Environment.class,
      new StandardEnvironment()
    );
    return SpringFactoriesLoader.forDefaultResourceLocation(RequireGeneratedTest.class.getClassLoader()).load(
      FailureAnalyzer.class,
      arguments
    );
  }

  /** The analysis Spring Boot's failure analysis reports for {@code failure}: the first given. */
  private static FailureAnalysis analysis(final Throwable failure, final BeanFactory beanFactory) {
    assertNotNull(failure, "the context started");
    for (final var analyzer : analyzers(beanFactory)) {
      final var analysis = analyzer.analyze(failure);
      if (analysis != null) return analysis;
    }
    throw new AssertionError("no analyzer explained " + failure);
  }

  private static String messages(final Throwable failure) {
    final var all = new StringBuilder();
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) all
      .append(cause.getMessage())
      .append('\n');
    return all.toString();
  }
}
