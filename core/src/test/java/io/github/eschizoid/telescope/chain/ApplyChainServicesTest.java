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
    return (thrown.getClass().getSimpleName() + ": " + thrown.getMessage()).replace(
      "apply(Sent.class).to(Held.class)",
      field
    );
  }

  @Test
  @DisplayName("with(...) refuses a null, a value nothing calls, two values for one service and a missing one")
  void withRefusesByName() {
    assertEquals(
      String.join(
        "\n",
        "IllegalArgumentException: Mappers.PRICED.with(...) was handed null in place 1",
        "  Hand it what it calls: a Catalog and a Stamps",
        "IllegalArgumentException: Mappers.PRICED.with(...) was handed a String, which nothing in it calls",
        "  Hand it what it calls: a Catalog and a Stamps",
        "IllegalArgumentException: Mappers.PRICED.with(...) was handed two values for its Catalog, a Catalog and a" +
          " Catalog.",
        "IllegalArgumentException: Mappers.PRICED.with(...) was handed no Stamps, which" +
          " set(Held::getStamp).fromService(Stamps::next) calls."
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
        "IllegalStateException: Mappers.PRICED cannot run: it was handed no Catalog, which" +
        " set(Held::getPrice).fromService(Catalog::price) calls\n" +
        "\n" +
        "    Write  Mappers.PRICED.with(catalog, stamps)  for code no container runs\n" +
        "    or     inject the Updater<Sent, Held> bean   the container hands it over"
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
        "IllegalArgumentException: Mappers.PLAIN.with(...) was handed null in place 1",
        "  Nothing in it calls a bean: take out the with(...)",
        "IllegalArgumentException: Mappers.PLAIN.with(...) was handed a Catalog, which nothing in it calls",
        "  Nothing in it calls a bean: take out the with(...)",
        "IllegalArgumentException: Mapper<Sent, Shown>.with(...) was handed a Catalog, which nothing in it calls",
        "  Nothing in it calls a bean: take out the with(...)"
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
