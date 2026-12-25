package io.github.eschizoid.telescope.quarkus.runtime;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.BridgeRegistry;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/**
 * With the {@code telescope.require-generated} system property set on the JVM, refuses startup for
 * every mapper and updater field of the application that has no generated code, naming them all at
 * once in the words their first {@code map} or {@code update} would use. The build lists the
 * classes of the application's index declaring such a field in {@link #CLASSES}. The classes the
 * processor recorded for the older form are initialised first. Without the property it does
 * nothing.
 */
public final class TelescopeRequireGenerated {

  /** The resource the build lists the application's classes declaring a mapper field in. */
  public static final String CLASSES = "META-INF/telescope-quarkus/mapper-field-classes";

  private TelescopeRequireGenerated() {}

  /** Refuses, through {@code loader}, the fields described above, when the property is set. */
  public static void atStartup(final ClassLoader loader) {
    BridgeRegistry.initialiseRecorded(loader);
    if (!Boolean.getBoolean(BridgeRegistry.REQUIRE_GENERATED)) return;
    final var listed = loader.getResource(CLASSES);
    if (listed == null) return;
    try (final var in = listed.openStream()) {
      Telescope.refuseUngenerated(new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList(), loader);
    } catch (final IOException unreadable) {
      throw new UncheckedIOException(unreadable);
    }
  }
}
