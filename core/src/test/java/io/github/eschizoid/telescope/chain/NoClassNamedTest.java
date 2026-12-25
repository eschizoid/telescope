package io.github.eschizoid.telescope.chain;

import static io.github.eschizoid.telescope.Telescope.map;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import io.github.eschizoid.telescope.conversion.Checked.Refused;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Problem;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A value refused as a class of the application names no class, whose name a client has no use for.
 */
class NoClassNamedTest {

  record Raw(String u) {}

  record Dee(UUID u) {}

  record Box(Raw raw) {}

  record Boxed(Dee dee) {}

  static final Mapper<Raw, Dee> DEE = map(Raw.class).to(Dee.class).set(Dee::u).from(Raw::u, UUID::fromString);

  static final Mapper<Box, Boxed> BOXED = map(Box.class)
    .to(Boxed.class)
    .set(Boxed::dee)
    .from(b -> DEE.map(b.raw()));

  static final Mapper<Box, Boxed> STEPPED = map(Box.class)
    .to(Boxed.class)
    .set(Boxed::dee)
    .from(Box::raw, NoClassNamedTest::dee);

  static Dee dee(final Raw raw) {
    return DEE.map(raw);
  }

  record Settings(String c) {}

  record Configured(String c) {}

  // A step reading a setting of the application, which is missing: a refused value all the same.
  static String looked(final String c) {
    return c + Integer.parseInt(System.getProperty("telescope.test.missing.setting"));
  }

  static final Mapper<Settings, Configured> LOOKED = map(Settings.class)
    .to(Configured.class)
    .set(Configured::c)
    .from(Settings::c, NoClassNamedTest::looked);

  @Test
  @DisplayName("text wanted is no class a client knows by name either")
  void textWanted() {
    final Refused<?> checked = assertInstanceOf(Refused.class, LOOKED.check(new Settings("x")));
    assertEquals(List.of(new Problem("c", "not a valid value")), checked.problems());
  }

  @Test
  @DisplayName("a value refused as a class of the application names no class, from a lambda or a step")
  void noClassNamed() {
    final Refused<?> checked = assertInstanceOf(Refused.class, BOXED.check(new Box(new Raw("q"))));
    assertEquals(List.of(new Problem("raw", "not a valid value")), checked.problems());
    final Refused<?> stepped = assertInstanceOf(Refused.class, STEPPED.check(new Box(new Raw("q"))));
    assertEquals(checked.problems(), stepped.problems(), "a step says the same");
  }
}
