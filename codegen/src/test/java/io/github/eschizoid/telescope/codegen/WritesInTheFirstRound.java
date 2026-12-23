package io.github.eschizoid.telescope.codegen;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.util.Map;
import java.util.Set;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedAnnotationTypes;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.TypeElement;

/** Writes classes in the first round, by binary name, as another processor on the path may. */
@SupportedAnnotationTypes("*")
final class WritesInTheFirstRound extends AbstractProcessor {

  private final Map<String, String> sources;
  private boolean written;

  WritesInTheFirstRound(final Map<String, String> sources) {
    this.sources = sources;
  }

  @Override
  public SourceVersion getSupportedSourceVersion() {
    return SourceVersion.latestSupported();
  }

  @Override
  public boolean process(final Set<? extends TypeElement> annotations, final RoundEnvironment round) {
    if (written) return false;
    written = true;
    for (final var source : sources.entrySet()) {
      try (Writer out = processingEnv.getFiler().createSourceFile(source.getKey()).openWriter()) {
        out.write(source.getValue());
      } catch (final IOException e) {
        throw new UncheckedIOException(e);
      }
    }
    return false;
  }
}
