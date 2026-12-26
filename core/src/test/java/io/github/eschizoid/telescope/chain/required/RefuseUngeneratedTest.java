package io.github.eschizoid.telescope.chain.required;

import static io.github.eschizoid.telescope.Telescope.map;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.BridgeRegistry;
import io.github.eschizoid.telescope.conversion.Mapper;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/**
 * What the startup check both starters run says, with generated code required: a chain whose code
 * is generated passes, and one held in a nested class, which the processor generates no code for,
 * or by a private field, which no generated provider names, is refused together with the others, a
 * line each, in the words its first {@code map} ends with.
 */
class RefuseUngeneratedTest {

  private static final boolean IN_IMAGE = System.getProperty("org.graalvm.nativeimage.imagecode") != null;

  /** A chain in a nested class, which runs on the runtime path. */
  interface Nested {
    Mapper<Coin, CoinDto> COIN = map(Coin.class).to(CoinDto.class);
  }

  @Test
  @DisplayName("required, a chain with generated code passes, and the others are refused together, a line each")
  void refusesTogether() throws Throwable {
    assumeFalse(IN_IMAGE, "inside a native image the fields of a class are not read");
    required(() -> {
      Telescope.refuseUngenerated(List.of(GeneratedCoins.class.getName()), getClass().getClassLoader());
      final var refused = assertThrows(IllegalStateException.class, () ->
        Telescope.refuseUngenerated(
          List.of(GeneratedCoins.class.getName(), Nested.class.getName(), HiddenCoins.class.getName()),
          getClass().getClassLoader()
        )
      );
      final var lines = refused.getMessage().lines().toList();
      assertEquals(2, lines.size(), refused::getMessage);
      final var nested = assertThrows(IllegalStateException.class, () -> Nested.COIN.map(new Coin("penny")));
      final var hidden = assertThrows(IllegalStateException.class, () -> HiddenCoins.view(new Coin("penny")));
      assertTrue(nested.getMessage().endsWith(lines.get(0)), () -> lines.get(0) + " against " + nested.getMessage());
      assertTrue(hidden.getMessage().endsWith(lines.get(1)), () -> lines.get(1) + " against " + hidden.getMessage());
      assertEquals(
        "telescope.require-generated is set, and the mapper " +
          HiddenCoins.class.getName() +
          ".COIN (Coin → CoinDto) has no generated code: the field is private, and the code telescope-codegen" +
          " generates finds a mapper by a field it can read. Declare the field package-private or wider.",
        lines.get(1)
      );
    });
  }

  @Test
  @DisplayName(
    "required, a chain whose own pair is two sealed interfaces is refused for that, in its first map's words"
  )
  void refusesASealedRootForWhatItIs() throws Throwable {
    assumeFalse(IN_IMAGE, "inside a native image the fields of a class are not read");
    required(() -> {
      final var refused = assertThrows(IllegalStateException.class, () ->
        Telescope.refuseUngenerated(List.of(Payments.class.getName()), getClass().getClassLoader())
      );
      final var first = assertThrows(IllegalStateException.class, () -> Payments.VIEW.map(new Card("4242")));
      assertEquals(
        "telescope.require-generated is set, and the mapper " +
          Payments.class.getName() +
          ".VIEW (Pay → PayView) has no generated code: telescope-codegen compiled " +
          Payments.class.getName() +
          ", and a mapper whose own pair is two sealed interfaces converts at run time.",
        refused.getMessage()
      );
      assertTrue(first.getMessage().endsWith(refused.getMessage()), first::getMessage);
    });
  }

  @Test
  @DisplayName("not required, nothing is refused")
  void notRequiredNothing() {
    assertDoesNotThrow(() ->
      Telescope.refuseUngenerated(List.of(Nested.class.getName(), HiddenCoins.class.getName()), null)
    );
  }

  /** Runs {@code body} with generated code required, putting the property back after. */
  private static void required(final Executable body) throws Throwable {
    final var previous = System.getProperty(BridgeRegistry.REQUIRE_GENERATED);
    System.setProperty(BridgeRegistry.REQUIRE_GENERATED, "true");
    try {
      body.execute();
    } finally {
      if (previous == null) System.clearProperty(BridgeRegistry.REQUIRE_GENERATED);
      else System.setProperty(BridgeRegistry.REQUIRE_GENERATED, previous);
    }
  }
}
