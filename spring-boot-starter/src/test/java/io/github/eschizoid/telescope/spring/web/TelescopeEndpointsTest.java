package io.github.eschizoid.telescope.spring.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.codegen.BridgeProcessor;
import io.github.eschizoid.telescope.codegen.ProcessorHarness;
import io.github.eschizoid.telescope.introspection.EndpointMapper;
import io.github.eschizoid.telescope.introspection.OpticNode;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import javax.annotation.processing.Processor;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;

/**
 * Pins the block the starter logs at startup, naming the mapper each mapped body converts through,
 * and the bean that answers the same from a test: a field's bean, a field's bean bound to a
 * service, a {@code Mapper} field in the registry, a {@code Mapper} bean of the application's own,
 * and a pair no bean maps, which falls back to the same-name mapping. The model is compiled with
 * the processor into a loader of its own, so no other test's context sees its fields.
 */
class TelescopeEndpointsTest {

  private static final List<JavaFileObject> MODEL = List.of(
    ProcessorHarness.source(
      "ep.Order",
      """
      package ep;
      public class Order {
        private String number;
        private int total;
        public String getNumber() { return number; }
        public void setNumber(final String v) { number = v; }
        public int getTotal() { return total; }
        public void setTotal(final int v) { total = v; }
      }
      """
    ),
    ProcessorHarness.source("ep.OrderDto", "package ep; public record OrderDto(String number, int total) {}"),
    ProcessorHarness.source("ep.PlaceOrder", "package ep; public record PlaceOrder(String number, int total) {}"),
    ProcessorHarness.source(
      "ep.Line",
      """
      package ep;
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
    ProcessorHarness.source("ep.LineDto", "package ep; public record LineDto(String sku) {}"),
    ProcessorHarness.source(
      "ep.Catalog",
      "package ep; public class Catalog { public int price(final LineDto line) { return 10; } }"
    ),
    ProcessorHarness.source("ep.Tag", "package ep; public record Tag(String name) {}"),
    ProcessorHarness.source("ep.TagDto", "package ep; public record TagDto(String name) {}"),
    ProcessorHarness.source("ep.Legacy", "package ep; public record Legacy(String name) {}"),
    ProcessorHarness.source("ep.LegacyDto", "package ep; public record LegacyDto(String name) {}"),
    ProcessorHarness.source("ep.Customer", "package ep; public record Customer(String name) {}"),
    ProcessorHarness.source("ep.CustomerDto", "package ep; public record CustomerDto(String name) {}"),
    ProcessorHarness.source(
      "ep.Shop",
      """
      package ep;

      import static io.github.eschizoid.telescope.Telescope.edits;
      import static io.github.eschizoid.telescope.Telescope.mapper;
      import static io.github.eschizoid.telescope.Telescope.mapperForward;
      import static io.github.eschizoid.telescope.mapping.Mapping.compute;
      import static io.github.eschizoid.telescope.mapping.Mapping.service;

      import io.github.eschizoid.telescope.annotations.Bridge;
      import io.github.eschizoid.telescope.conversion.EditMapper;
      import io.github.eschizoid.telescope.conversion.ForwardMapper;
      import io.github.eschizoid.telescope.conversion.Mapper;

      public final class Shop {
        private Shop() {}

        @Bridge
        public static final ForwardMapper<Order, OrderDto> DTO = mapperForward(Order.class, OrderDto.class);

        @Bridge
        public static final EditMapper<PlaceOrder, Order> PLACE = edits(PlaceOrder.class, Order.class);

        @Bridge
        public static final EditMapper<LineDto, Line> LINE = edits(
          LineDto.class,
          Line.class,
          compute(Line::getPrice, service(Catalog::price))
        );

        @Bridge
        public static final Mapper<Tag, TagDto> TAG = mapper(Tag.class, TagDto.class);
      }
      """
    ),
    ProcessorHarness.source(
      "ep.CustomerMappers",
      """
      package ep;

      import io.github.eschizoid.telescope.Telescope;
      import io.github.eschizoid.telescope.conversion.Mapper;
      import org.springframework.context.annotation.Bean;
      import org.springframework.context.annotation.Configuration;

      @Configuration(proxyBeanMethods = false)
      public class CustomerMappers {
        @Bean
        public Mapper<Customer, CustomerDto> customerDto() {
          return Telescope.mapper(Customer.class, CustomerDto.class);
        }
      }
      """
    ),
    ProcessorHarness.source(
      "ep.OrderApi",
      """
      package ep;

      import io.github.eschizoid.telescope.spring.web.TelescopeGetMapping;
      import io.github.eschizoid.telescope.spring.web.TelescopePatchMapping;
      import io.github.eschizoid.telescope.spring.web.TelescopePostMapping;
      import io.github.eschizoid.telescope.spring.web.TelescopeRequestBody;
      import java.util.Map;
      import org.springframework.data.domain.Page;
      import org.springframework.web.bind.annotation.PathVariable;
      import org.springframework.web.bind.annotation.PostMapping;
      import org.springframework.web.bind.annotation.RequestBody;
      import org.springframework.web.bind.annotation.RequestMapping;
      import org.springframework.web.bind.annotation.RestController;

      @RestController
      @RequestMapping("/orders")
      public class OrderApi {
        @TelescopeGetMapping(value = "/{number}", to = OrderDto.class)
        public Order get(@PathVariable("number") final String number) { return new Order(); }

        @TelescopeGetMapping(to = OrderDto.class)
        public Page<Order> list() { return Page.empty(); }

        @TelescopePostMapping(to = OrderDto.class)
        public Order create(@TelescopeRequestBody(from = PlaceOrder.class) final Order order) { return order; }

        @TelescopePatchMapping(value = "/{number}", to = OrderDto.class)
        public Order change(@PathVariable("number") final String number, @RequestBody final Map<String, Object> changes) {
          return new Order();
        }

        @PostMapping("/{number}/lines")
        public int addLine(
          @PathVariable("number") final String number,
          @TelescopeRequestBody(from = LineDto.class) final Line line
        ) {
          return line.getPrice();
        }
      }
      """
    ),
    ProcessorHarness.source(
      "ep.OtherApi",
      """
      package ep;

      import io.github.eschizoid.telescope.spring.web.TelescopeGetMapping;
      import io.github.eschizoid.telescope.spring.web.TelescopeRequestBody;
      import org.springframework.web.bind.annotation.RequestMapping;
      import org.springframework.web.bind.annotation.RestController;

      @RestController
      public class OtherApi implements TagApi {
        @TelescopeGetMapping(value = "/legacy", to = LegacyDto.class)
        public Legacy legacy() { return new Legacy("old"); }

        @Override
        public Tag tag() { return new Tag("t"); }

        @TelescopeGetMapping(value = "/customers", to = CustomerDto.class)
        public Customer customer() { return new Customer("c"); }

        @TelescopeGetMapping(value = "/notes", to = NoteDto.class)
        public Note note() { return new Note("n"); }

        @RequestMapping("/places")
        public int place(@TelescopeRequestBody(from = PlaceOrder.class) final Order order) { return order.getTotal(); }
      }
      """
    ),
    ProcessorHarness.source(
      "ep.TagApi",
      """
      package ep;

      import io.github.eschizoid.telescope.spring.web.TelescopeGetMapping;

      public interface TagApi {
        @TelescopeGetMapping(value = "/tags", to = TagDto.class)
        Tag tag();
      }
      """
    ),
    ProcessorHarness.source("ep.Note", "package ep; public record Note(String text) {}"),
    ProcessorHarness.source("ep.NoteDto", "package ep; public record NoteDto(String text) {}"),
    ProcessorHarness.source("ep.Notes", notes(""))
  );

  /**
   * A class declaring a {@code @Bridge} field for {@code Note -> NoteDto} with {@code rows}. The
   * model compiles it with no rows and the processor; the class the context loads is compiled again
   * with a row and without the processor, so the bridge on the class path was generated from other
   * rows and the field runs on the runtime path.
   */
  private static String notes(final String rows) {
    return """
    package ep;

    import static io.github.eschizoid.telescope.Telescope.mapperForward;
    import static io.github.eschizoid.telescope.mapping.Mapping.to;

    import io.github.eschizoid.telescope.annotations.Bridge;
    import io.github.eschizoid.telescope.conversion.ForwardMapper;

    public final class Notes {
      private Notes() {}

      @Bridge
      public static final ForwardMapper<Note, NoteDto> NOTE = mapperForward(Note.class, NoteDto.classROWS);
    }
    """.replace("ROWS", rows);
  }

  private static final String BLOCK = """
    Mapped bodies and the mapper each converts through:
      GET /customers OtherApi#customer → bean customerDto (Customer → CustomerDto, runtime)
      GET /legacy OtherApi#legacy → same-name mapping (Legacy → LegacyDto, runtime)
      GET /notes OtherApi#note → Notes.NOTE (Note → NoteDto, runtime)
      GET /orders OrderApi#list → Shop.DTO (Order → OrderDto, generated)
      POST /orders OrderApi#create(order) → Shop.PLACE (PlaceOrder → Order, generated)
      POST /orders OrderApi#create → Shop.DTO (Order → OrderDto, generated)
      GET /orders/{number} OrderApi#get → Shop.DTO (Order → OrderDto, generated)
      PATCH /orders/{number} OrderApi#change → Shop.DTO (Order → OrderDto, generated)
      POST /orders/{number}/lines OrderApi#addLine(line) → Shop.LINE (LineDto → Line, generated, bound to Catalog)
      * /places OtherApi#place(order) → Shop.PLACE (PlaceOrder → Order, generated)
      GET /tags OtherApi#tag → Shop.TAG (Tag → TagDto, generated)""";

  private static ClassLoader loader;

  @BeforeAll
  static void compile() throws IOException {
    final var compilation = ProcessorHarness.compileFully(
      List.<Processor>of(new BridgeProcessor()),
      List.of("-parameters"),
      MODEL.toArray(JavaFileObject[]::new)
    );
    assertTrue(compilation.success(), () -> compilation.diagnostics().toString());
    final var dir = Files.createTempDirectory("endpoints");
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
    final var restale = ProcessorHarness.compileFully(
      List.<Processor>of(),
      List.of("-proc:none"),
      ProcessorHarness.source("ep.Note", "package ep; public record Note(String text) {}"),
      ProcessorHarness.source("ep.NoteDto", "package ep; public record NoteDto(String text) {}"),
      ProcessorHarness.source("ep.Notes", notes(", to(Note::text, NoteDto::text)"))
    );
    assertTrue(restale.success(), () -> restale.diagnostics().toString());
    Files.write(dir.resolve("ep/Notes.class"), restale.classes().get("ep.Notes"));
    loader = new URLClassLoader(new URL[] { dir.toUri().toURL() }, TelescopeEndpointsTest.class.getClassLoader());
  }

  private static Class<?> type(final String name) {
    try {
      return loader.loadClass("ep." + name);
    } catch (final ClassNotFoundException e) {
      throw new IllegalStateException(e);
    }
  }

  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static WebApplicationContextRunner runner() {
    return WebMvcTestSupport.runner()
      .withClassLoader(loader)
      .withUserConfiguration(type("OrderApi"), type("OtherApi"), type("CustomerMappers"))
      .withBean("catalog", (Class) type("Catalog"), () -> {
        try {
          return type("Catalog").getConstructor().newInstance();
        } catch (final ReflectiveOperationException e) {
          throw new IllegalStateException(e);
        }
      });
  }

  @Test
  @DisplayName("the endpoints bean lists each mapped body with the mapper it converts through, as the block's lines")
  void listsEachBodyWithItsMapper() {
    runner().run(context -> {
      assertNull(context.getStartupFailure());
      final var endpoints = context.getBean(TelescopeEndpoints.class);
      assertEquals(BLOCK, endpoints.toString());
      final var line = endpoints
        .all()
        .stream()
        .filter(each -> each.direction() == EndpointMapper.Direction.REQUEST)
        .filter(each -> each.paths().equals(List.of("/orders/{number}/lines")))
        .findFirst()
        .orElseThrow();
      assertEquals(
        new EndpointMapper(
          List.of("POST"),
          List.of("/orders/{number}/lines"),
          "OrderApi#addLine",
          "line",
          EndpointMapper.Direction.REQUEST,
          type("LineDto"),
          type("Line"),
          EndpointMapper.Kind.FIELD,
          "Shop.LINE",
          OpticNode.Runs.GENERATED,
          List.of(type("Catalog"))
        ),
        line
      );
    });
  }

  @Test
  @DisplayName("startup logs the block once, at INFO, under the endpoints bean's name")
  void startupLogsTheBlock() {
    final var logged = logged(() -> runner().run(context -> assertNull(context.getStartupFailure())));
    assertEquals(1, logged.size(), () -> String.valueOf(logged));
    assertEquals(Level.INFO, logged.getFirst().getLevel());
    assertEquals(BLOCK, logged.getFirst().getMessage());
  }

  @Test
  @DisplayName("an application with no mapped body logs nothing and lists none")
  void noMappedBodyLogsNothing() {
    final var logged = logged(() ->
      WebMvcTestSupport.runner().run(context -> {
        assertNull(context.getStartupFailure());
        assertEquals(List.of(), context.getBean(TelescopeEndpoints.class).all());
      })
    );
    assertEquals(List.of(), logged);
  }

  // What the endpoints bean's logger records while startup runs.
  private static List<LogRecord> logged(final Runnable startup) {
    final var logger = Logger.getLogger(TelescopeEndpoints.class.getName());
    final var logged = new ArrayList<LogRecord>();
    final var handler = new Handler() {
      @Override
      public void publish(final LogRecord record) {
        logged.add(record);
      }

      @Override
      public void flush() {}

      @Override
      public void close() {}
    };
    logger.addHandler(handler);
    try {
      startup.run();
    } finally {
      logger.removeHandler(handler);
    }
    return logged;
  }
}
