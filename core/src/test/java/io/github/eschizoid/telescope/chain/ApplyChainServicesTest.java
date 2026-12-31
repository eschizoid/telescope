package io.github.eschizoid.telescope.chain;

import static io.github.eschizoid.telescope.Telescope.apply;
import static io.github.eschizoid.telescope.Telescope.map;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Binding the services of an {@code apply} chain on the runtime path: {@code with(...)} refuses
 * each value it cannot place by name, and a mapper calling no service refuses any value.
 */
class ApplyChainServicesTest {

  public record Sent(String name) {}

  public static final class Held {

    private String name;
    private String price;
    private String stamp;

    public String getName() {
      return name;
    }

    public void setName(final String name) {
      this.name = name;
    }

    public String getPrice() {
      return price;
    }

    public void setPrice(final String price) {
      this.price = price;
    }

    public String getStamp() {
      return stamp;
    }

    public void setStamp(final String stamp) {
      this.stamp = stamp;
    }
  }

  public static final class Catalog {

    public String price(final Sent sent) {
      return "$" + sent.name();
    }
  }

  public static final class Stamps {

    public String next() {
      return "s-1";
    }
  }

  public record Shown(String name) {}

  interface Mappers {
    Updater<Sent, Held> PRICED = apply(Sent.class)
      .to(Held.class)
      .set(Held::getPrice)
      .fromService(Catalog::price)
      .set(Held::getStamp)
      .fromService(Stamps::next);

    Updater<Sent, Held> PLAIN = apply(Sent.class).to(Held.class).protect(Held::getPrice, Held::getStamp);

    Mapper<Sent, Shown> SHOWN = map(Sent.class).to(Shown.class);
  }

  /**
   * What {@code call} is refused with, an updater named as {@code field}. The runtime path names an
   * updater by its field where it finds one, which a native image's accessors do not, and by its
   * words, {@code apply(Sent.class).to(Held.class)}, otherwise.
   */
  private static String refusal(final String field, final Runnable call) {
    final var thrown = assertThrows(RuntimeException.class, call::run);
    // Inside a native image a chain no processor compiled is named by its words, and a text
    // naming the field alone says "it".
    final var message = thrown.getClass().getSimpleName() + ": " + thrown.getMessage();
    for (final var words : List.of("apply(Sent.class).to(Held.class)", "map(Sent.class).to(Shown.class)")) {
      if (message.contains(words)) return message
        .replace(words, field)
        .replace(" it calls", " " + field.substring(field.lastIndexOf('.') + 1) + " calls");
    }
    return message;
  }

  @Test
  @DisplayName("with(...) refuses a null, a value nothing calls, two values for one service and a missing one")
  void withRefusesByName() {
    assertEquals(
      String.join(
        "\n",
        "IllegalArgumentException: Mappers.PRICED.with(...) got null as its first value, and takes a Catalog and a" +
          " Stamps",
        "IllegalArgumentException: Mappers.PRICED.with(...) takes a Catalog and a Stamps, and got a String",
        "IllegalArgumentException: Mappers.PRICED.with(...) got two Catalog, and takes one",
        "IllegalArgumentException: Mappers.PRICED.with(...) also needs a Stamps:" +
          " set(Held::getStamp).fromService(Stamps::next) calls it",
        "",
        "  WRITE  Mappers.PRICED.with(catalog, stamps)"
      ),
      String.join(
        "\n",
        refusal("Mappers.PRICED", () -> Mappers.PRICED.with((Object) null)),
        refusal("Mappers.PRICED", () -> Mappers.PRICED.with(new Catalog(), "x")),
        refusal("Mappers.PRICED", () -> Mappers.PRICED.with(new Catalog(), new Catalog(), new Stamps())),
        refusal("Mappers.PRICED", () -> Mappers.PRICED.with(new Catalog()))
      )
    );
  }

  @Test
  @DisplayName("an unbound updater is refused before anything is written; a bound copy writes through its services")
  void boundCopyWrites() {
    assertEquals(List.of(Catalog.class, Stamps.class), Mappers.PRICED.services());
    final var held = new Held();
    assertEquals(
      (
        "IllegalStateException: Mappers.PRICED cannot run without a Catalog:" +
        " set(Held::getPrice).fromService(Catalog::price) calls it\n" +
        "\n" +
        "  WRITE  inject Updater<Sent, Held>\n" +
        "         with Spring or Quarkus, which give it its services\n" +
        "  OR     Mappers.PRICED.with(catalog, stamps)\n" +
        "         anywhere else, as in a test: PRICED calls a Catalog and a Stamps"
      ).replaceAll(" {3,}", "   "),
      // Inside a native image the updater is named by its words, which lays its columns out
      // wider.
      refusal("Mappers.PRICED", () -> Mappers.PRICED.update(held, new Sent("tea"))).replaceAll(" {3,}", "   ")
    );
    assertEquals(null, held.getName());
    final var bound = Mappers.PRICED.with(new Stamps(), new Catalog());
    assertSame(held, bound.update(held, new Sent("tea")));
    assertEquals("tea", held.getName());
    assertEquals("$tea", held.getPrice());
    assertEquals("s-1", held.getStamp());
  }

  @Test
  @DisplayName("an updater or a mapper calling no service refuses whatever with(...) is handed")
  void noServicesRefuseAny() {
    assertEquals(
      String.join(
        "\n",
        "IllegalArgumentException: Mappers.PLAIN.with(...) got null as its first value, and takes nothing: PLAIN" +
          " calls no service",
        "",
        "  WRITE  Mappers.PLAIN\n" + "         without with(...)",
        "IllegalArgumentException: Mappers.PLAIN.with(...) takes nothing: PLAIN calls no service",
        "",
        "  WRITE  Mappers.PLAIN\n" + "         without with(...)",
        "IllegalArgumentException: Mappers.SHOWN.with(...) takes nothing: SHOWN calls no service",
        "",
        "  WRITE  Mappers.SHOWN\n" + "         without with(...)"
      ),
      String.join(
        "\n",
        refusal("Mappers.PLAIN", () -> Mappers.PLAIN.with((Object) null)),
        refusal("Mappers.PLAIN", () -> Mappers.PLAIN.with(new Catalog())),
        refusal("Mappers.SHOWN", () -> Mappers.SHOWN.with(new Catalog()))
      )
    );
    assertSame(Mappers.PLAIN, Mappers.PLAIN.with());
  }
}
