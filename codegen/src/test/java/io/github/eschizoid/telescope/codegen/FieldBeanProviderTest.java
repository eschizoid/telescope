package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import javax.annotation.processing.Processor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Pins what the provider of a {@code @Bridge} field records for a starter to register the field as
 * a bean: the field's name, its declared type and its value, for every field the provider can read,
 * whether or not its rows call a service.
 */
class FieldBeanProviderTest {

  @Test
  @DisplayName(
    "the provider of a field whose rows call no service names the field, and the provider of a private field does not"
  )
  void everyReadableFieldIsNamed() {
    final var compilation = ProcessorHarness.compileFully(
      List.<Processor>of(new BridgeProcessor()),
      List.of(),
      ProcessorHarness.source("fb.A", "package fb; public record A(String name) {}"),
      ProcessorHarness.source("fb.B", "package fb; public record B(String name) {}"),
      ProcessorHarness.source("fb.C", "package fb; public record C(String name) {}"),
      ProcessorHarness.source("fb.D", "package fb; public record D(String name) {}"),
      ProcessorHarness.source(
        "fb.Mappers",
        """
        package fb;

        import static io.github.eschizoid.telescope.Telescope.mapper;
        import static io.github.eschizoid.telescope.Telescope.mapperForward;

        import io.github.eschizoid.telescope.annotations.Bridge;
        import io.github.eschizoid.telescope.conversion.Mapper;
        import io.github.eschizoid.telescope.conversion.TwoWayMapper;

        public final class Mappers {
          private Mappers() {}

          @Bridge
          static final TwoWayMapper<A, B> NAMED = mapper(A.class, B.class);

          @Bridge
          private static final Mapper<C, D> HIDDEN = mapperForward(C.class, D.class);

          static D hidden(final C c) {
            return HIDDEN.map(c);
          }
        }
        """
      )
    );
    final var named = compilation.generated().get("fb.AToBBridgeProvider");
    final var hidden = compilation.generated().get("fb.CToDBridgeProvider");
    assertTrue(compilation.success(), () -> compilation.diagnostics() + "\n" + named + "\n" + hidden);
    assertTrue(named.contains("return \"NAMED\";"), named);
    assertTrue(named.contains("return io.github.eschizoid.telescope.conversion.TwoWayMapper.class;"), named);
    assertTrue(named.contains("return Mappers.NAMED;"), named);
    assertFalse(named.contains("services()"), named);
    assertFalse(hidden.contains("fieldName()"), hidden);
    assertFalse(hidden.contains("Mappers.HIDDEN"), hidden);
  }

  @Test
  @DisplayName("the provider of a merge field names the field, as every field provider does")
  void mergeFieldIsNamed() {
    final var compilation = ProcessorHarness.compileFully(
      List.<Processor>of(new BridgeProcessor()),
      List.of(),
      ProcessorHarness.source("fm.Customer", "package fm; public record Customer(String id, String name) {}"),
      ProcessorHarness.source("fm.Audit", "package fm; public record Audit(String by) {}"),
      ProcessorHarness.source("fm.Profile", "package fm; public record Profile(String id, String name, String by) {}"),
      ProcessorHarness.source(
        "fm.Mappers",
        """
        package fm;

        import static io.github.eschizoid.telescope.mapping.MergeStep.auto;
        import static io.github.eschizoid.telescope.mapping.MergeStep.from;

        import io.github.eschizoid.telescope.Sources;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.annotations.Bridge;
        import io.github.eschizoid.telescope.conversion.TwoWayMapper;
        import io.github.eschizoid.telescope.conversion.Mapper;

        public final class Mappers {
          private Mappers() {}

          @Bridge
          static final Mapper<Sources, Profile> PROFILE = Telescope.merge(
            Profile.class,
            auto(Customer.class),
            from(Audit::by, Profile::by)
          );
        }
        """
      )
    );
    final var provider = compilation.generated().get("fm.SourcesToProfileBridgeProvider");
    assertTrue(compilation.success(), () -> compilation.diagnostics() + "\n" + provider);
    assertTrue(provider.contains("return \"PROFILE\";"), provider);
    assertTrue(provider.contains("return io.github.eschizoid.telescope.conversion.Mapper.class;"), provider);
    assertTrue(provider.contains("return fm.Mappers.PROFILE;"), provider);
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = { "@Deprecated", "@Deprecated(forRemoval = true)" })
  @DisplayName("the provider of a deprecated field reads it without a warning, under -Xlint:all -Werror")
  void deprecatedFieldReadsWithoutWarning(final String deprecation) {
    final var compilation = ProcessorHarness.compileFullyWithOnly(
      List.<Processor>of(new BridgeProcessor()),
      List.of("-Xlint:all,-processing", "-Werror"),
      ProcessorHarness.source("fd.A", "package fd; public record A(String name) {}"),
      ProcessorHarness.source("fd.B", "package fd; public record B(String name) {}"),
      ProcessorHarness.source(
        "fd.Mappers",
        """
        package fd;

        import static io.github.eschizoid.telescope.Telescope.mapper;

        import io.github.eschizoid.telescope.annotations.Bridge;
        import io.github.eschizoid.telescope.conversion.TwoWayMapper;

        public final class Mappers {
          private Mappers() {}

          DEPRECATION
          @Bridge
          static final TwoWayMapper<A, B> OLD = mapper(A.class, B.class);
        }
        """.replace("DEPRECATION", deprecation)
      )
    );
    assertTrue(compilation.success(), compilation::errorMessages);
  }
}
