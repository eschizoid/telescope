package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import javax.tools.JavaFileObject;

/**
 * The two columns a mapper of {@code apply(...).to(...)} is tested in: its sources compiled with no
 * processor, so every mapper runs on the runtime path, and compiled with the telescope processor,
 * so every mapper runs its generated code. Each column's classes and resources sit in a class
 * loader of their own, so the generated provider is found through its {@code META-INF/services}
 * entry as it is in an application, and each scenario is a static method of the compiled sources
 * returning what it saw as text.
 */
final class ApplyColumns {

  /** The runtime column, compiled with no processor. */
  final ClassLoader runtime;

  /** The generated column, compiled with the telescope processor. */
  final ClassLoader generated;

  /** The generated column's compilation, to read the code it generated. */
  final ProcessorHarness.Compilation processed;

  ApplyColumns(final JavaFileObject... sources) {
    this(List.of(), sources);
  }

  /** The two columns of {@code sources}, compiled with {@code options}. */
  ApplyColumns(final List<String> options, final JavaFileObject... sources) {
    final var plain = ProcessorHarness.compileFully(List.of(), options, sources);
    assertTrue(plain.success(), () -> "compiles without the processor: " + plain.errorMessages());
    processed = ProcessorHarness.compileFully(List.of(new BridgeProcessor()), options, sources);
    assertTrue(processed.success(), () -> "compiles with the processor: " + processed.errorMessages());
    runtime = new Loader(plain);
    generated = new Loader(processed);
  }

  /** What static method {@code method} of class {@code type} returns in {@code column}. */
  static String run(final ClassLoader column, final String type, final String method) {
    try {
      return String.valueOf(Class.forName(type, true, column).getMethod(method).invoke(null));
    } catch (final InvocationTargetException e) {
      throw new IllegalStateException(method + " threw", e.getCause());
    } catch (final ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  /** A class loader of {@code compilation}'s classes and resources alone. */
  static ClassLoader loader(final ProcessorHarness.Compilation compilation) {
    return new Loader(compilation);
  }

  /** A loader of one compilation's classes and resources, delegating everything else up. */
  private static final class Loader extends ClassLoader {

    private final Map<String, byte[]> classes;
    private final Map<String, String> resources;

    Loader(final ProcessorHarness.Compilation compilation) {
      super(ApplyColumns.class.getClassLoader());
      this.classes = compilation.classes();
      this.resources = compilation.resources();
    }

    @Override
    protected Class<?> findClass(final String name) throws ClassNotFoundException {
      final var bytes = classes.get(name);
      if (bytes == null) throw new ClassNotFoundException(name);
      return defineClass(name, bytes, 0, bytes.length);
    }

    @Override
    protected URL findResource(final String name) {
      final var text = resources.get(name);
      if (text == null) return null;
      try {
        return URL.of(
          URI.create("memory:/" + name),
          new URLStreamHandler() {
            @Override
            protected URLConnection openConnection(final URL url) {
              return new URLConnection(url) {
                @Override
                public void connect() {}

                @Override
                public InputStream getInputStream() {
                  return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
                }
              };
            }
          }
        );
      } catch (final IOException e) {
        throw new IllegalStateException(e);
      }
    }

    // A compiled class's file, as a class loader of a directory or a jar serves it, so what reads
    // a lambda's class file reads it here too.
    @Override
    public InputStream getResourceAsStream(final String name) {
      if (name.endsWith(".class")) {
        final var bytes = classes.get(name.substring(0, name.length() - ".class".length()).replace('/', '.'));
        if (bytes != null) return new ByteArrayInputStream(bytes);
      }
      return super.getResourceAsStream(name);
    }

    @Override
    protected Enumeration<URL> findResources(final String name) {
      final var url = findResource(name);
      return url == null ? Collections.emptyEnumeration() : Collections.enumeration(List.of(url));
    }
  }
}
