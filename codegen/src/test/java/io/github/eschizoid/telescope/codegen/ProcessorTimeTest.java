package io.github.eschizoid.telescope.codegen;

import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import javax.annotation.processing.Processor;
import javax.tools.JavaFileObject;
import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordingFile;
import org.junit.jupiter.api.Test;

/**
 * Times the processor over 200 mappers and prints where the time goes; a measurement, not a gate.
 */
class ProcessorTimeTest {

  private static List<JavaFileObject> sources(final String entry) {
    final var head =
      "package p; import static io.github.eschizoid.telescope.Telescope.*; import io.github.eschizoid.telescope.conversion.*; import java.util.*;\n";
    final var sources = new ArrayList<JavaFileObject>();
    for (var i = 0; i < 200; i++) {
      sources.add(
        ProcessorHarness.source(
          "p.S" + i,
          "package p; import java.util.*; public record S" +
            i +
            "(String id, A" +
            i +
            " ad, List<A" +
            i +
            "> ads, Integer n, Long l, String x, String y) {}"
        )
      );
      sources.add(
        ProcessorHarness.source(
          "p.A" + i,
          "package p; public record A" + i + "(String city, String zip, String street) {}"
        )
      );
      sources.add(
        ProcessorHarness.source(
          "p.T" + i,
          "package p; import java.util.*; public record T" +
            i +
            "(String id, String c, List<String> zs, Integer n, Long l, String xy) {}"
        )
      );
      final var except = entry.equals("mapAll") ? ".except(A" + i + "::street)" : "";
      sources.add(
        ProcessorHarness.source(
          "p.M" + i,
          head +
            "public interface M" +
            i +
            " { Mapper<S" +
            i +
            ",T" +
            i +
            "> R = " +
            entry +
            "(S" +
            i +
            ".class).to(T" +
            i +
            ".class)" +
            ".set(T" +
            i +
            "::c).from(a -> a.ad() == null ? null : a.ad().city() + a.ad().zip())" +
            ".set(T" +
            i +
            "::zs).from(a -> a.ads().stream().map(v -> v.zip() + v.city()).toList())" +
            ".set(T" +
            i +
            "::xy).from(a -> a.x() + a.y())" +
            except +
            "; }"
        )
      );
    }
    return sources;
  }

  private static double seconds(final List<? extends Processor> processors, final List<JavaFileObject> sources) {
    final var start = System.nanoTime();
    final var compiled = ProcessorHarness.compileFully(processors, List.of(), sources.toArray(JavaFileObject[]::new));
    final var took = (System.nanoTime() - start) / 1e9;
    if (!compiled.success()) System.out.println("PROCESSOR-TIME compile failed: " + compiled.errorMessages());
    return took;
  }

  @Test
  void time() throws Exception {
    final var entries = new ArrayList<>(List.of("map"));
    try {
      Class.forName("io.github.eschizoid.telescope.Telescope").getMethod("mapAll", Class.class);
      entries.add("mapAll");
    } catch (final NoSuchMethodException e) {
      // This side has no mapAll.
    }
    seconds(List.of(new BridgeProcessor()), sources("map"));
    for (var run = 1; run <= 3; run++) {
      System.out.printf("PROCESSOR-TIME run %d none   %.2fs%n", run, seconds(List.of(), sources("map")));
      for (final var entry : entries) {
        System.out.printf(
          "PROCESSOR-TIME run %d %-6s %.2fs%n",
          run,
          entry,
          seconds(List.of(new BridgeProcessor()), sources(entry))
        );
      }
    }
    for (final var entry : entries) {
      final var file = Files.createTempFile("processor", ".jfr");
      try (final var recording = new Recording()) {
        recording.enable("jdk.ExecutionSample").withPeriod(Duration.ofMillis(10));
        recording.start();
        seconds(List.of(new BridgeProcessor()), sources(entry));
        recording.stop();
        recording.dump(file);
      }
      final Map<String, Integer> top = new HashMap<>();
      final Map<String, Integer> inside = new HashMap<>();
      var total = 0;
      for (final var event : RecordingFile.readAllEvents(file)) {
        if (event.getStackTrace() == null || event.getStackTrace().getFrames().isEmpty()) continue;
        total++;
        final var frames = event.getStackTrace().getFrames();
        final var first = frames.getFirst().getMethod();
        top.merge(first.getType().getName() + "." + first.getName(), 1, Integer::sum);
        final var seen = new HashSet<String>();
        for (final var frame : frames) {
          final var type = frame.getMethod().getType().getName();
          if (!type.startsWith("io.github.eschizoid.telescope")) continue;
          final var name = type.substring(type.lastIndexOf('.') + 1) + "." + frame.getMethod().getName();
          if (seen.add(name)) inside.merge(name, 1, Integer::sum);
        }
      }
      System.out.printf("PROCESSOR-TIME samples %s: %d%n", entry, total);
      final var finalTotal = total;
      top
        .entrySet()
        .stream()
        .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
        .limit(15)
        .forEach(e ->
          System.out.printf(
            "PROCESSOR-TIME %s self %5.1f%% %s%n",
            entry,
            (100.0 * e.getValue()) / finalTotal,
            e.getKey()
          )
        );
      inside
        .entrySet()
        .stream()
        .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
        .limit(25)
        .forEach(e ->
          System.out.printf(
            "PROCESSOR-TIME %s total %5.1f%% %s%n",
            entry,
            (100.0 * e.getValue()) / finalTotal,
            e.getKey()
          )
        );
    }
  }
}
