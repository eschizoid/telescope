package io.github.eschizoid.telescope.spring.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.codegen.BridgeProcessor;
import io.github.eschizoid.telescope.codegen.ProcessorHarness;
import io.github.eschizoid.telescope.conversion.Updater;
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
import org.springframework.core.ResolvableType;

/**
 * A mapper of {@code apply(...).to(...)} is a bean of its own generic type, bound to the
 * container's bean of each service its words call, as any other mapper field is. The model is
 * compiled with the processor into a loader of its own.
 */
class UpdaterBeansTest {

  private static final List<JavaFileObject> MODEL = List.of(
    ProcessorHarness.source(
      "uf.LineEdit",
      "package uf; public record LineEdit(Long id, String sku, Integer quantity) {}"
    ),
    ProcessorHarness.source(
      "uf.Line",
      """
      package uf;

      public class Line {
        private Long id;
        private String sku;
        private int quantity;
        private int price;
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getSku() { return sku; }
        public void setSku(String sku) { this.sku = sku; }
        public int getQuantity() { return quantity; }
        public void setQuantity(int quantity) { this.quantity = quantity; }
        public int getPrice() { return price; }
        public void setPrice(int price) { this.price = price; }
      }
      """
    ),
    ProcessorHarness.source(
      "uf.Catalog",
      "package uf; public class Catalog { public Integer price(final LineEdit line) { return 40; } }"
    ),
    ProcessorHarness.source(
      "uf.ShopMappers",
      """
      package uf;

      import static io.github.eschizoid.telescope.Telescope.apply;

      import io.github.eschizoid.telescope.conversion.Updater;

      public interface ShopMappers {
        Updater<LineEdit, Line> LINE_CHANGES = apply(LineEdit.class).to(Line.class).matching(Line::getId).set(Line::getPrice).fromService(Catalog::price);
      }
      """
    )
  );

  private static ClassLoader loader;

  @BeforeAll
  static void compile() throws IOException {
    final var compilation = ProcessorHarness.compileFully(
      List.<Processor>of(new BridgeProcessor()),
      List.of(),
      MODEL.toArray(JavaFileObject[]::new)
    );
    assertTrue(compilation.success(), () -> compilation.diagnostics().toString());
    final var dir = Files.createTempDirectory("updater-beans");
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
    loader = new URLClassLoader(new URL[] { dir.toUri().toURL() }, UpdaterBeansTest.class.getClassLoader());
  }

  @Test
  @DisplayName("the updater is a bean of Updater<LineEdit, Line>, bound to the container's catalog")
  @SuppressWarnings({ "unchecked", "rawtypes" })
  void anUpdaterIsABeanOfItsType() throws Exception {
    final Class catalog = loader.loadClass("uf.Catalog");
    final var edit = loader.loadClass("uf.LineEdit");
    final var line = loader.loadClass("uf.Line");
    WebMvcTestSupport.runner()
      .withClassLoader(loader)
      .withBean("catalog", catalog, () -> {
        try {
          return catalog.getConstructor().newInstance();
        } catch (final ReflectiveOperationException e) {
          throw new IllegalStateException(e);
        }
      })
      .run(context -> {
        assertNull(context.getStartupFailure());
        final var names = context.getBeanNamesForType(ResolvableType.forClassWithGenerics(Updater.class, edit, line));
        assertEquals(List.of("ShopMappers.LINE_CHANGES"), List.of(names));
        final var updater = (Updater<Object, Object>) context.getBean(names[0]);
        final var held = line.getConstructor().newInstance();
        final var sent = edit.getConstructors()[0].newInstance(null, "mug", 2);
        updater.replace(held, sent);
        assertEquals(40, line.getMethod("getPrice").invoke(held));
        assertEquals(2, line.getMethod("getQuantity").invoke(held));
      });
  }
}
