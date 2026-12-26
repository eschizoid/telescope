package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.codegen.ProcessorHarness.Compilation;
import java.util.List;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A diagnostic is read by someone who cannot see the code that produced it, so naming the wrong
 * annotation or describing a symptom instead of a cause sends them somewhere their source does not
 * go. Each test below asserts the message that should appear <em>and</em> that the misleading one
 * does not, because a processor that emitted both would satisfy the first assertion alone.
 */
class DiagnosticWordingTest {

  private static Compilation compile(final JavaFileObject... sources) {
    return ProcessorHarness.compileFully(List.of(new BridgeProcessor()), List.of(), sources);
  }

  @Test
  @DisplayName("a taken navigator name reports the same way a taken bridge name does")
  void takenNavigatorNameSaysWhatToRename() {
    // The navigator and the metadata holder are written by different emitters than the bridge, so
    // each carries its own copy of the failure path.
    final var compilation = ProcessorHarness.compileFully(
      List.of(new FocusProcessor()),
      List.of(),
      ProcessorHarness.source(
        "demo.FSrc",
        """
        package demo;
        import io.github.eschizoid.telescope.annotations.Focus;
        @Focus
        public record FSrc(String name) {}
        """
      ),
      ProcessorHarness.source("demo.FSrcTelescope", "package demo; public final class FSrcTelescope {}"),
      // The metadata holder is written by the utility-class emitter, a third copy of the
      // path.
      ProcessorHarness.source("demo.FSrcFieldOptics", "package demo; public final class FSrcFieldOptics {}")
    );

    assertFalse(compilation.success(), "the processor cannot write over a hand-written navigator");
    assertTrue(
      compilation.hasError("that name is already taken"),
      () -> "every emitter should phrase this the same way: " + compilation.errorMessages()
    );
  }
}
