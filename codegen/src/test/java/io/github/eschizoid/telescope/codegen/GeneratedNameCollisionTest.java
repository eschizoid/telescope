package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ProcessorHarness.source;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.codegen.ProcessorHarness.Compilation;
import java.util.List;
import javax.annotation.processing.Processor;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Three shapes where a name chosen for a generated artifact clashes with something else, and the
 * clash used to reach the author only as a javac error inside a file they never wrote — or, for the
 * bridge case, as a Filer failure attributed to a file carrying no annotation at all.
 *
 * <p>Each case asserts two things: the targeted diagnostic is present, and the raw downstream error
 * is not. The second half is what pins the improvement — a processor that reported the cause and
 * emitted the broken artifact anyway would satisfy the first assertion alone.
 *
 * <p>These compile through the full pipeline, and for one of them that is load-bearing rather than
 * tidy. {@code -proc:only} completes declarations — so it resolves the types in a signature — and
 * stops before method bodies and field initializers. A holder taking the navigator's own name is a
 * duplicate class and is caught at Enter either way; a holder shadowing the navigated type's name
 * still resolves to a legal type in every signature, and breaks only inside the initializer, where
 * processing-only never looks.
 */
class GeneratedNameCollisionTest {

  /**
   * Runs the full pipeline, not {@code -proc:only}. Retargeting this at the processing-only harness
   * would leave {@link #holderStepsAsideFromTheSourceTypeName()} passing while testing nothing: the
   * shadowed name resolves in every signature and fails only inside a field initializer, which
   * processing-only never attributes.
   */
  private static Compilation compile(final Processor processor, final JavaFileObject... sources) {
    return ProcessorHarness.compileFully(List.of(processor), List.of(), sources);
  }

  @Test
  @DisplayName("a component named after a navigator method is reported, and no navigator is emitted")
  void componentCollidingWithNavigatorMethodIsReported() {
    final var compilation = compile(
      new FocusProcessor(),
      source(
        "demo.F",
        """
        package demo;
        import io.github.eschizoid.telescope.annotations.Focus;
        @Focus public record F(String get, String of, String explain, String read) {}
        """
      )
    );

    assertFalse(compilation.success(), "a component named after a navigator method must not compile");
    assertTrue(
      compilation.hasError("collides with the generated navigator's own"),
      () -> "expected the collision named at the record; saw " + compilation.errorMessages()
    );
    assertFalse(
      compilation.hasError("is already defined in class"),
      () ->
        "the duplicate-method error inside the generated file must not be what the author sees;" +
        " saw " +
        compilation.errorMessages()
    );
    assertTrue(
      compilation.generated().isEmpty(),
      () -> "no artifact should be emitted for a rejected record; saw " + compilation.generated().keySet()
    );
    // `read` takes a source argument on the navigator, so it overloads rather than clashing and is
    // absent from the reserved set.
    assertFalse(compilation.errorMessages().contains("'read'"), compilation::errorMessages);
  }

  @Test
  @DisplayName("a generic POJO is rejected before either artifact is written")
  void genericPojoEmitsNeitherArtifact() {
    final var compilation = compile(
      new BeanFocusProcessor(),
      source(
        "demo.BoxBean",
        """
        package demo;
        import io.github.eschizoid.telescope.annotations.BeanFocus;
        @BeanFocus public class BoxBean<T> {
          private T value;
          public BoxBean() {}
          public T getValue() { return value; }
          public void setValue(final T value) { this.value = value; }
        }
        """
      )
    );

    assertFalse(compilation.success(), "a generic @BeanFocus class must not compile");
    assertTrue(
      compilation.hasError("cannot emit metadata constant"),
      () -> "expected the un-emittable-property diagnostic; saw " + compilation.errorMessages()
    );
    assertFalse(
      compilation.hasError("cannot find symbol"),
      () -> "the navigator referencing the type variable must not be emitted; saw " + compilation.errorMessages()
    );
    assertTrue(
      compilation.generated().isEmpty(),
      () -> "the holder is rejected and the navigator must go with it; saw " + compilation.generated().keySet()
    );
  }

  @Test
  @DisplayName("a generic record is rejected before either artifact is written")
  void genericRecordEmitsNeitherArtifact() {
    final var compilation = compile(
      new FocusProcessor(),
      source(
        "demo.Box",
        """
        package demo;
        import io.github.eschizoid.telescope.annotations.Focus;
        @Focus public record Box<T>(T item, String tag) {}
        """
      )
    );

    assertFalse(compilation.success(), "a generic @Focus record must not compile");
    assertTrue(
      compilation.hasError("cannot emit metadata constant"),
      () -> "expected the un-emittable-component diagnostic; saw " + compilation.errorMessages()
    );
    assertFalse(
      compilation.hasError("cannot find symbol"),
      () -> "the navigator referencing the type variable must not be emitted; saw " + compilation.errorMessages()
    );
    assertTrue(
      compilation.generated().isEmpty(),
      () -> "the holder is rejected and the navigator must go with it; saw " + compilation.generated().keySet()
    );
  }

  @Test
  @DisplayName("per-field holder names differ under case folding, not only under comparison")
  void holderNamesSurviveCaseFolding() {
    // Each holder is emitted as a nested class, so it becomes a class file of its own. Two whose
    // names differ only in case overwrite each other on a case-insensitive filesystem while javac
    // reports success, so the names have to differ before the component name does. Property names
    // really can differ only in case: decapitalisation keeps a leading acronym, so getUrl and
    // getURL yield url and URL.
    //
    // The assertion is on the names rather than on two files existing, because the case-folding
    // behaviour belongs to the filesystem: on a case-sensitive one no two names can collide and a
    // file-counting test would hold no matter what was emitted. Distinct-after-folding is the
    // property that decides the outcome on every filesystem.
    final var compilation = compile(
      new FocusProcessor(),
      source(
        "demo.CaseRec",
        """
        package demo;
        import io.github.eschizoid.telescope.annotations.Focus;
        @Focus
        public record CaseRec(String x, String X) {}
        """
      )
    );

    assertTrue(compilation.success(), () -> "both components are legal Java: " + compilation.errorMessages());
    final var navigator = compilation.generated().get("demo.CaseRecTelescope");
    assertNotNull(navigator);
    final var holders = java.util.regex.Pattern.compile("private static final class (\\S+) \\{")
      .matcher(navigator)
      .results()
      .map(m -> m.group(1))
      .toList();
    assertEquals(2, holders.size(), () -> "one holder per component: " + holders);
    assertEquals(
      2,
      holders
        .stream()
        .map(h -> h.toLowerCase(java.util.Locale.ROOT))
        .distinct()
        .count(),
      () -> "these collapse to one class file on a case-insensitive filesystem: " + holders
    );
  }

  @Test
  @DisplayName("a holder steps aside when its name would be the navigator's own")
  void holderStepsAsideFromTheNavigatorName() {
    // A member class may not carry its enclosing class's simple name (JLS 8.1), and the navigator
    // for Optic_0_x is Optic_0_xTelescope — which is what the holder for a component named
    // xTelescope at index 0 would otherwise be called.
    final var compilation = compile(
      new FocusProcessor(),
      source(
        "demo.Optic_0_x",
        """
        package demo;
        import io.github.eschizoid.telescope.annotations.Focus;
        @Focus
        public record Optic_0_x(String xTelescope, int other) {}
        """
      )
    );

    assertTrue(
      compilation.success(),
      () -> "the holder must not take the navigator's own name: " + compilation.errorMessages()
    );
  }

  @Test
  @DisplayName("a holder steps aside when its name would be the navigated type's own")
  void holderStepsAsideFromTheSourceTypeName() {
    // A holder is a member type, so its simple name shadows a top-level type of the same name
    // throughout the navigator — including inside sibling holders, which spell the navigated type
    // by simple name.
    final var compilation = compile(
      new FocusProcessor(),
      source(
        "demo.Optic_0_thing",
        """
        package demo;
        import io.github.eschizoid.telescope.annotations.Focus;
        @Focus
        public record Optic_0_thing(String thing, int other) {}
        """
      )
    );

    assertTrue(
      compilation.success(),
      () -> "the navigated type must stay reachable from every holder: " + compilation.errorMessages()
    );
  }
}
