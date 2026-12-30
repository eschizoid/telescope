package io.github.eschizoid.telescope.spring.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.codegen.MapperProcessor;
import io.github.eschizoid.telescope.codegen.ProcessorHarness;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.util.List;
import javax.annotation.processing.Processor;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;

/**
 * A {@code map(...).to(...)} mapper asking a bean the application does not declare, or declares
 * twice with none primary, fails startup naming the mapper, the word and the bean, in a mapper's
 * words; a library's mapper, outside the application's auto-configuration packages, fails so where
 * a bean built at startup injects it, and where nothing injects it is never built and fails
 * nothing. The model is compiled with the processor into a loader of its own.
 */
class ChainFieldBeansTest {

  private static final List<JavaFileObject> MODEL = List.of(
    ProcessorHarness.source("cf.Line", "package cf; public record Line(String sku) {}"),
    ProcessorHarness.source("cf.Priced", "package cf; public record Priced(String sku, int price) {}"),
    ProcessorHarness.source(
      "cf.Catalog",
      "package cf; public class Catalog { public int price(final Line line) { return 40; } }"
    ),
    ProcessorHarness.source(
      "cf.ShopMappers",
      """
      package cf;

      import static io.github.eschizoid.telescope.Telescope.map;

      import io.github.eschizoid.telescope.conversion.Mapper;

      public interface ShopMappers {
        Mapper<Line, Priced> PRICED = map(Line.class).to(Priced.class).set(Priced::price).fromService(Catalog::price);
      }
      """
    ),
    ProcessorHarness.source(
      "cf.Pricing",
      """
      package cf;

      import io.github.eschizoid.telescope.conversion.Mapper;

      public class Pricing {
        final Mapper<Line, Priced> priced;

        public Pricing(final Mapper<Line, Priced> priced) {
          this.priced = priced;
        }
      }
      """
    )
  );

  private static ClassLoader loader;

  @BeforeAll
  static void compile() throws IOException {
    final var compilation = ProcessorHarness.compileFully(
      List.<Processor>of(new MapperProcessor()),
      List.of(),
      MODEL.toArray(JavaFileObject[]::new)
    );
    assertTrue(compilation.success(), () -> compilation.diagnostics().toString());
    final var dir = Files.createTempDirectory("chain-field-beans");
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
    loader = new URLClassLoader(new URL[] { dir.toUri().toURL() }, ChainFieldBeansTest.class.getClassLoader());
  }

  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static WebApplicationContextRunner runner(final String... catalogs) throws ClassNotFoundException {
    var runner = WebMvcTestSupport.runner().withClassLoader(loader);
    final Class catalog = loader.loadClass("cf.Catalog");
    for (final var name : catalogs)
      runner = runner.withBean(name, catalog, () -> {
        try {
          return catalog.getConstructor().newInstance();
        } catch (final ReflectiveOperationException e) {
          throw new IllegalStateException(e);
        }
      });
    return runner;
  }

  private static String rootMessage(final Throwable failure) {
    var at = failure;
    while (at.getCause() != null) at = at.getCause();
    return at.getMessage();
  }

  @Test
  @DisplayName(
    "a bean a library's mapper, injected at startup, asks for and the application lacks fails startup in a mapper's words"
  )
  void missingBeanFailsStartup() throws ClassNotFoundException {
    runner()
      .withInitializer(context -> AutoConfigurationPackages.register((BeanDefinitionRegistry) context, "app"))
      .withUserConfiguration(loader.loadClass("cf.Pricing"))
      .run(context -> {
        final var failure = context.getStartupFailure();
        assertNotNull(failure);
        assertEquals(
          """
          The bean ShopMappers.PRICED cannot be made: set(Priced::price).fromService(Catalog::price) of the mapper \
          cf.ShopMappers.PRICED calls a Catalog, and the container holds no bean of cf.Catalog

              Write  a bean of cf.Catalog  in the application: a class the container finds, or a method that makes one""",
          rootMessage(failure)
        );
      });
  }

  @Test
  @DisplayName("two beans the mapper could take, with none primary, fail startup naming both")
  void ambiguousBeansFailStartup() throws ClassNotFoundException {
    runner("catalog", "spare")
      .withUserConfiguration(loader.loadClass("cf.Pricing"))
      .run(context -> {
        final var failure = context.getStartupFailure();
        assertNotNull(failure);
        assertEquals(
          """
          The bean ShopMappers.PRICED cannot be made: set(Priced::price).fromService(Catalog::price) of the mapper \
          cf.ShopMappers.PRICED calls one Catalog, and the container holds 2 beans of cf.Catalog, catalog and spare, and \
          marks none as the one to use

              Write  @Primary                on the one to use
              or     one bean of cf.Catalog  keep one, and take the others out""",
          rootMessage(failure)
        );
      });
  }

  @Test
  @DisplayName(
    "a library's mapper nothing injects is never built, and fails nothing though the bean it asks for is missing"
  )
  void libraryMapperNothingInjectsFailsNothing() throws ClassNotFoundException {
    runner()
      .withInitializer(context -> AutoConfigurationPackages.register((BeanDefinitionRegistry) context, "app"))
      .run(context -> {
        assertNull(context.getStartupFailure());
        assertFalse(context.getBeanFactory().containsSingleton("ShopMappers.PRICED"));
      });
  }

  @Test
  @DisplayName(
    "a mapper of the application's own packages whose bean is missing fails startup though nothing injects it"
  )
  void ownMapperFailsStartupUninjected() throws ClassNotFoundException {
    runner()
      .withInitializer(context -> AutoConfigurationPackages.register((BeanDefinitionRegistry) context, "cf"))
      .run(context -> assertNotNull(context.getStartupFailure()));
  }
}
