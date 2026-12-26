package io.github.eschizoid.telescope;

import static io.github.eschizoid.telescope.Telescope.map;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** {@link Mapper#andThen(Mapper)}: what the composed mapper makes, and what it needs. */
class MapperAndThenTest {

  public record Ad(String c) {}

  public record AdD(String c) {}

  public record AdE(String c) {}

  /** A service the first mapper's fromService word calls. */
  public static final class Cat {

    public String price(final Ad ad) {
      return "$" + ad.c();
    }
  }

  static final Mapper<Ad, AdD> PRICED = map(Ad.class).to(AdD.class).set(AdD::c).fromService(Cat::price);

  static final Mapper<AdD, AdE> COPY = map(AdD.class).to(AdE.class);

  @Test
  @DisplayName("andThen runs the second mapper on what the first makes")
  void runsTheSecondOnWhatTheFirstMakes() {
    assertEquals(new AdE("$x"), PRICED.with(new Cat()).andThen(COPY).map(new Ad("x")));
  }

  @Test
  @DisplayName("a composed mapper needs the services a chain it holds needs, and with binds it")
  void servicesAreWhatAChainItHoldsNeeds() {
    final var both = PRICED.andThen(COPY);
    assertEquals(List.of(Cat.class), both.services());
    assertEquals(new AdE("$x"), both.with(new Cat()).map(new Ad("x")));
    assertThrows(IllegalStateException.class, () -> both.map(new Ad("x")));
  }
}
