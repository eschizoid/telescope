package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Whatever shape a {@code mapStrict} reads its source in, a property any class it reaches gains is
 * never passed over in silence: for each case, each class reachable from the source gains a
 * property in turn, and each time the build refuses the mapper or notes why it cannot see.
 */
class MapStrictGainsTest {

  private static final String HEADER = """
    import static io.github.eschizoid.telescope.Telescope.*;
    import io.github.eschizoid.telescope.conversion.*;
    import java.util.*;
    import java.time.*;
    import java.math.*;
    import java.util.function.*;
    import java.util.stream.*;
    """;

  private static final Pattern CASE = Pattern.compile("^//CASE (\\S+)$", Pattern.MULTILINE);
  private static final Pattern RECORD = Pattern.compile(
    "\\brecord (\\w+)(<[^(]*>)?\\(([^{]*)\\) *(implements [^{]*)?\\{"
  );

  static Stream<String> cases() {
    return cases(read()).keySet().stream();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("cases")
  @DisplayName("each class the source reaches gains a property, and the build says something each time")
  void everyGainIsSaid(final String id) {
    final var files = files(cases(read()).get(id));
    for (final var gaining : reachable(files)) {
      final var sources = new ArrayList<JavaFileObject>();
      for (final var file : files.entrySet()) {
        var text = file.getValue();
        if (file.getKey().equals(gaining)) {
          final var record = RECORD.matcher(text);
          assertTrue(record.find(), () -> gaining + " is a record");
          final var components = record.group(3);
          text =
            text.substring(0, record.start(3)) +
            (components.isBlank() ? "" : components + ", ") +
            "String zz" +
            text.substring(record.end(3));
        }
        sources.add(ProcessorHarness.source("m." + file.getKey(), "package m;\n" + HEADER + text));
      }
      final var compiled = ProcessorHarness.compileFully(
        List.of(new BridgeProcessor()),
        List.of(),
        sources.toArray(JavaFileObject[]::new)
      );
      // The gained property is said: a refusal names it, or a refusal or a note names the class
      // gaining it, or a place, or an ignoring, whose value holds that class.
      final var said = compiled
        .diagnostics()
        .stream()
        .map(d -> d.getKind() + " " + d.getMessage(Locale.ROOT))
        .filter(
          message ->
            (message.startsWith("ERROR") && message.contains("zz")) ||
            ((message.startsWith("ERROR") ||
                (message.startsWith("NOTE") && (message.contains("mapStrict") || message.contains("telescope")))) &&
              (message.contains(gaining) || holds(files, message, gaining)))
        )
        .toList();
      assertTrue(
        !said.isEmpty(),
        () -> id + ": " + gaining + " gains zz and nothing says so: " + compiled.diagnostics()
      );
    }
  }

  static Stream<Arguments> places() {
    return Stream.of(
      Arguments.of("P1", "S.p[Cash].reference  not used"),
      Arguments.of("P2", "S.ps[Cash].reference  not used"),
      Arguments.of("X7", "Pay[Cash].note  not used"),
      Arguments.of("K1", "S.m.id  not used"),
      Arguments.of("H1", "S.work.hidden")
    );
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("places")
  @DisplayName("a place read under one case, under a map's key or as one of two values is not read under another")
  void placesOfTheirOwn(final String id, final String refusal) {
    final var sources = new ArrayList<JavaFileObject>();
    for (final var file : files(cases(read()).get(id)).entrySet()) {
      sources.add(ProcessorHarness.source("m." + file.getKey(), "package m;\n" + HEADER + file.getValue()));
    }
    final var compiled = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of(),
      sources.toArray(JavaFileObject[]::new)
    );
    assertTrue(
      compiled
        .diagnostics()
        .stream()
        .anyMatch(d -> d.getKind() == Diagnostic.Kind.ERROR && d.getMessage(Locale.ROOT).contains(refusal)),
      () -> id + ": " + compiled.diagnostics()
    );
  }

  static Stream<Arguments> comparisons() {
    return Stream.of(
      Arguments.of("C1", "NOTE", "mapStrict counts S.txs.amount read, since a lambda only compares it"),
      Arguments.of("C1b", "NOTE", "mapStrict counts S.txs.amount read, since a lambda only compares it"),
      Arguments.of("C3", "NOTE", "mapStrict counts S.key read, since a lambda only compares it"),
      Arguments.of("C4", "NOTE", "mapStrict counts S.main read, since a lambda only compares it"),
      Arguments.of("C5", "NOTE", "mapStrict counts S.m read, since a lambda only compares it"),
      Arguments.of("C10", "NOTE", "mapStrict counts S.txs.amount read, since a lambda only compares it"),
      Arguments.of("C2", "NOTE", "since F.get takes it whole"),
      Arguments.of("D1", "ERROR", "S.txs.amount.currency  not used"),
      Arguments.of("D1nosort", "ERROR", "S.txs.amount.currency  not used"),
      Arguments.of("D4", "ERROR", "S.main.amount  not used")
    );
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("comparisons")
  @DisplayName(
    "a value only compared counts as read and its properties are noted, and one also read into is asked about"
  )
  void comparisonsReadNothingOfAValue(final String id, final String kind, final String words) {
    final var compiled = compiled(id);
    assertTrue(
      compiled
        .diagnostics()
        .stream()
        .anyMatch(d -> d.getKind().name().equals(kind) && d.getMessage(Locale.ROOT).contains(words)),
      () -> id + ": " + compiled.diagnostics()
    );
  }

  static Stream<String> fullReads() {
    return Stream.of("Y1", "Y2", "F1");
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("fullReads")
  @DisplayName("what a predicate reads is read, so a chain reading every property through one says nothing")
  void predicatesRead(final String id) {
    final var compiled = compiled(id);
    final var said = compiled
      .diagnostics()
      .stream()
      .filter(
        d ->
          d.getKind() == Diagnostic.Kind.ERROR ||
          (d.getKind() == Diagnostic.Kind.NOTE && d.getMessage(Locale.ROOT).contains("mapStrict"))
      )
      .toList();
    assertTrue(said.isEmpty(), () -> id + ": " + said);
  }

  private static ProcessorHarness.Compilation compiled(final String id) {
    final var sources = new ArrayList<JavaFileObject>();
    for (final var file : files(cases(read()).get(id)).entrySet()) {
      sources.add(ProcessorHarness.source("m." + file.getKey(), "package m;\n" + HEADER + file.getValue()));
    }
    return ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of(),
      sources.toArray(JavaFileObject[]::new)
    );
  }

  private static final Pattern PLACE = Pattern.compile("\\b([A-Z]\\w*)((?:\\.[a-z]\\w*|\\[\\w+\\])+)");
  private static final Pattern READER = Pattern.compile("\\b([A-Z]\\w*)::(\\w+)");

  /**
   * Whether {@code message} names a place, as {@code S.main.amount}, or a property in an ignoring,
   * as {@code Tx::amount}, whose value holds {@code gaining} or reaches it.
   */
  private static boolean holds(final Map<String, String> files, final String message, final String gaining) {
    final var places = new ArrayList<List<String>>();
    final var place = PLACE.matcher(message);
    while (place.find()) {
      final var hops = new ArrayList<String>();
      hops.add(place.group(1));
      for (final var hop : place.group(2).split("(?=[.\\[])")) if (!hop.isEmpty()) hops.add(hop);
      places.add(hops);
    }
    final var reader = READER.matcher(message);
    while (reader.find()) places.add(List.of(reader.group(1), "." + reader.group(2)));
    for (final var hops : places) {
      var at = List.of(hops.getFirst());
      for (final var hop : hops.subList(1, hops.size())) {
        final var next = new ArrayList<String>();
        for (final var owner : at) {
          if (hop.startsWith("[")) next.add(hop.substring(1, hop.length() - 1));
          else next.addAll(componentClasses(files, owner, hop.substring(1)));
        }
        at = next;
      }
      for (final var each : at) if (reachable(files, each).contains(gaining)) return true;
    }
    return false;
  }

  /** The records named in the type of the component {@code name} of the record {@code owner}. */
  private static List<String> componentClasses(final Map<String, String> files, final String owner, final String name) {
    final var components = components(files).get(owner);
    final var found = new ArrayList<String>();
    if (components == null) return found;
    for (final var component : components.split(",(?![^<]*>)")) {
      final var words = component.strip().split("\\s+");
      if (words.length < 2 || !words[words.length - 1].equals(name)) continue;
      for (final var other : components(files).keySet()) {
        if (Pattern.compile("\\b" + other + "\\b").matcher(component).find()) found.add(other);
      }
    }
    return found;
  }

  private static Map<String, String> components(final Map<String, String> files) {
    final var components = new LinkedHashMap<String, String>();
    for (final var file : files.entrySet()) {
      final var record = RECORD.matcher(file.getValue());
      if (record.find()) components.put(record.group(1), record.group(3));
    }
    return components;
  }

  /** The records the source {@code S} reaches through its components, at any depth, by name. */
  private static List<String> reachable(final Map<String, String> files) {
    return reachable(files, "S");
  }

  /** The records {@code from} reaches through its components and sealed cases, itself included. */
  private static List<String> reachable(final Map<String, String> files, final String from) {
    final var components = components(files);
    final var interfaces = new LinkedHashMap<String, String>();
    for (final var file : files.values()) {
      final var permits = Pattern.compile("interface (\\w+)\\b[^{]*permits ([^{]*)\\{").matcher(file);
      while (permits.find()) interfaces.put(permits.group(1), permits.group(2));
    }
    final var named = new ArrayList<String>(components.keySet());
    named.addAll(interfaces.keySet());
    final var reached = new ArrayList<String>();
    final var seen = new HashSet<String>();
    final var queue = new ArrayDeque<String>();
    queue.add(from);
    while (!queue.isEmpty()) {
      final var name = queue.poll();
      if (!seen.add(name)) continue;
      // A sealed interface's cases are reached through it.
      if (interfaces.containsKey(name)) for (final var each : interfaces.get(name).split(",")) queue.add(each.strip());
      if (!components.containsKey(name)) continue;
      reached.add(name);
      for (final var other : named) {
        if (Pattern.compile("\\b" + other + "\\b").matcher(components.get(name)).find()) queue.add(other);
      }
    }
    return reached;
  }

  /** The files of a case, each by its class's simple name. */
  private static Map<String, String> files(final String text) {
    final var files = new LinkedHashMap<String, String>();
    for (final var section : text.split("(?m)^//FILE +")) {
      if (section.isBlank()) continue;
      final var newline = section.indexOf('\n');
      final var path = section.substring(0, newline).strip();
      files.put(
        path.substring(path.lastIndexOf('/') + 1, path.length() - ".java".length()),
        section.substring(newline + 1)
      );
    }
    return files;
  }

  private static Map<String, String> cases(final String file) {
    final var cases = new LinkedHashMap<String, String>();
    final var matcher = CASE.matcher(file);
    String id = null;
    var start = 0;
    while (matcher.find()) {
      if (id != null) cases.put(id, file.substring(start, matcher.start()));
      id = matcher.group(1);
      start = matcher.end();
    }
    if (id != null) cases.put(id, file.substring(start));
    return cases;
  }

  private static String read() {
    try (final var in = MapStrictGainsTest.class.getResourceAsStream("/mapstrict/gains.txt")) {
      assertTrue(in != null, "the gains file is on the test class path");
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
