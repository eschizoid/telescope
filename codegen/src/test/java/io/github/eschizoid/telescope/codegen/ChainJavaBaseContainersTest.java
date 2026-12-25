package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.loadedApart;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.sourcesOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Every public container class {@code java.base} ships, read from the running image as a target a
 * chain builds: {@code map(S.class).to(T.class)} over records holding the family's interface on the
 * source and the class on the target, a map of objects for a {@code Properties}. Both paths build
 * it, as that class, holding what was sent, or both refuse it, naming it. Two classes of the
 * model's stand beside them: a subclass of {@code Properties} and an abstract subclass of {@code
 * ArrayList}.
 */
class ChainJavaBaseContainersTest {

  private static final String REFUSED = "refused: ";

  /** A {@code Properties} target, whose source is a map of objects. */
  private static final String PROPERTIES = "Properties";

  /** What each kind of source holds, as the container built from it shows it. */
  private static final Map<String, String> SENT = Map.of(
    "List",
    "[A, B]",
    "Set",
    "[A]",
    "Map",
    "{A=B}",
    PROPERTIES,
    "{k=v}"
  );

  /** A family: its interface and the property its source holds. */
  private record Family(String label, Class<?> iface, String sourceField) {}

  /** The one element every family holds: an enum fits every bound, the sorted ones included. */
  private static final String[] ENUM = { "$.En", "public enum En { A, B }" };

  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static Object constant(final Map<String, Class<?>> classes, final String q, final String name) {
    return Enum.valueOf((Class<Enum>) classes.get(q + ".En"), name);
  }

  /**
   * A model class standing beside the platform's: its binary name below {@code $}, source and
   * family.
   */
  private record Model(String name, String source, String family) {}

  private static final List<Model> MODELS = List.of(
    new Model(
      "MyProps",
      "@SuppressWarnings(\"serial\") public class MyProps extends java.util.Properties { public MyProps() {} }",
      "Map"
    ),
    new Model(
      "AbstractList2",
      "@SuppressWarnings(\"serial\") public abstract class AbstractList2<E> extends java.util.ArrayList<E> {" +
        " protected AbstractList2() {} }",
      "List"
    )
  );

  /** Every public container class of {@code java.util} and {@code java.util.concurrent}. */
  private static List<Class<?>> javaBaseContainers() throws IOException {
    final var jrt = FileSystems.getFileSystem(URI.create("jrt:/"));
    final var out = new ArrayList<Class<?>>();
    for (final var pkg : List.of("java.util", "java.util.concurrent")) {
      final Path root = jrt.getPath("/modules/java.base/" + pkg.replace('.', '/'));
      assertTrue(Files.isDirectory(root), () -> "the enumeration is pointed at a root that is not there: " + root);
      final var before = out.size();
      try (Stream<Path> files = Files.list(root)) {
        files
          .map(p -> p.getFileName().toString())
          .filter(n -> n.endsWith(".class") && !n.contains("$"))
          .sorted()
          .forEach(n -> {
            try {
              final var c = Class.forName(pkg + "." + n.substring(0, n.length() - ".class".length()));
              if (
                Modifier.isPublic(c.getModifiers()) &&
                (Collection.class.isAssignableFrom(c) || Map.class.isAssignableFrom(c))
              ) {
                out.add(c);
              }
            } catch (final ClassNotFoundException | LinkageError e) {
              // A class the running image does not expose is no part of the corpus.
            }
          });
      }
      assertTrue(out.size() > before, () -> "no container came from " + root);
    }
    return out;
  }

  /** {@code c} as a property type: its type variables each given {@code En}. */
  private static String declared(final Class<?> c) {
    final var arity = c.getTypeParameters().length;
    if (arity == 0) return c.getCanonicalName();
    return c.getCanonicalName() + "<" + String.join(", ", Collections.nCopies(arity, "En")) + ">";
  }

  @Test
  @DisplayName("every public java.base container is built by both paths as itself, or refused by both by name")
  void everyJavaBaseContainerIsBuiltOrRefusedAlike() throws IOException, ReflectiveOperationException {
    final var platform = javaBaseContainers();
    final var families = List.of(
      new Family("List", List.class, "java.util.List<En>"),
      new Family("Set", Set.class, "java.util.Set<En>"),
      new Family("Map", Map.class, "java.util.Map<En, En>")
    );
    final var failures = new ArrayList<String>();
    var checked = 0;
    for (final var family : families) {
      final var q = PACKAGE + ".cjb" + family.label().toLowerCase(Locale.ROOT);
      final var targets = new LinkedHashMap<String, String>();
      final var names = new LinkedHashMap<String, String>();
      final var kinds = new LinkedHashMap<String, String>();
      var index = 0;
      for (final var c : platform) {
        if (!family.iface().isAssignableFrom(c)) continue;
        targets.put("t" + index, declared(c));
        kinds.put("t" + index, Properties.class.isAssignableFrom(c) ? PROPERTIES : family.label());
        names.put("t" + index++, c.getSimpleName());
      }
      final var extra = new ArrayList<String>(List.of(ENUM));
      for (final var model : MODELS) {
        if (!model.family().equals(family.label())) continue;
        extra.add("$." + model.name());
        extra.add(model.source());
        targets.put("t" + index, model.source().contains("<E>") ? "$." + model.name() + "<En>" : "$." + model.name());
        kinds.put("t" + index, model.source().contains("Properties") ? PROPERTIES : family.label());
        names.put("t" + index++, model.name());
      }
      final var files = new ArrayList<String>(extra);
      for (final var target : targets.entrySet()) {
        final var p = "$." + target.getKey();
        files.addAll(
          List.of(
            p + ".S",
            "import $.En;\npublic record S(" +
              (kinds.get(target.getKey()).equals(PROPERTIES) ? "java.util.Map<Object, Object>" : family.sourceField()) +
              " items) {}",
            p + ".T",
            "import $.En;\npublic record T(" + target.getValue() + " items) {}",
            p + ".M",
            "import static io.github.eschizoid.telescope.Telescope.map;\n" +
              "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
              "public interface M {\n  Mapper<S, T> R = map(S.class).to(T.class);\n}\n"
          )
        );
      }
      final var answers = bothPaths(q, files.toArray(String[]::new), kinds);
      for (final var target : targets.keySet()) {
        checked++;
        final var generated = answers.get(0).get(target);
        final var runtime = answers.get(1).get(target);
        final var name = names.get(target);
        // A refusal is a value: an exception naming the class, never a linkage error the JVM throws
        // where the class could not be made.
        final var held = generated.startsWith(REFUSED)
          ? runtime.startsWith(REFUSED) &&
            runtime.contains("Exception: ") &&
            generated.contains(name) &&
            runtime.contains(name)
          : generated.equals(runtime) && generated.startsWith(SENT.get(kinds.get(target)) + " in ");
        if (!held) failures.add(family.label() + " " + targets.get(target) + ": [" + generated + ", " + runtime + "]");
      }
    }
    final var total = checked;
    assertTrue(total > 20, () -> "only " + total + " containers were checked");
    assertTrue(failures.isEmpty(), () -> failures.size() + " container(s) failed:\n  " + String.join("\n  ", failures));
  }

  /**
   * What each target package's chain makes of a source over {@code files} compiled with the
   * processor and without it: the generated answers first. A package the processor refuses answers
   * with its error; the others are compiled again without it, so one refusal does not hide the
   * rest.
   */
  private static List<Map<String, String>> bothPaths(
    final String q,
    final String[] files,
    final Map<String, String> kinds
  ) throws ReflectiveOperationException {
    final var targets = kinds.keySet();
    final var processed = ProcessorHarness.compileFully(List.of(new BridgeProcessor()), List.of(), sourcesOf(q, files));
    final var generated = new LinkedHashMap<String, String>();
    for (final var error : processed.errors()) {
      final var uri = String.valueOf(error.getSource() == null ? "" : error.getSource().toUri());
      for (final var target : targets) {
        if (uri.contains("/" + target + "/") && !generated.containsKey(target)) generated.put(
          target,
          REFUSED + error.getMessage(Locale.ROOT).lines().findFirst().orElse("")
        );
      }
    }
    final var accepted = new LinkedHashSet<>(targets);
    accepted.removeAll(generated.keySet());
    final var kept = new ArrayList<String>();
    for (var i = 0; i < files.length; i += 2) {
      final var name = files[i];
      final var pkg =
        name
          .chars()
          .filter(ch -> ch == '.')
          .count() >
        1
          ? name.substring(2, name.lastIndexOf('.'))
          : null;
      if (pkg == null || accepted.contains(pkg)) {
        kept.add(files[i]);
        kept.add(files[i + 1]);
      }
    }
    if (!accepted.isEmpty()) {
      final var again = generated.isEmpty()
        ? processed
        : ProcessorHarness.compileFully(
            List.of(new BridgeProcessor()),
            List.of(),
            sourcesOf(q, kept.toArray(String[]::new))
          );
      assertTrue(again.success(), again::errorMessages);
      final var classes = loadedApart(again);
      for (final var target : accepted) generated.put(target, answer(classes, q, target, kinds.get(target)));
    }
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), sourcesOf(q + "r", files));
    assertTrue(plain.success(), plain::errorMessages);
    final var classes = loadedApart(plain);
    final var runtime = new LinkedHashMap<String, String>();
    for (final var target : targets) runtime.put(target, answer(classes, q + "r", target, kinds.get(target)));
    return List.of(generated, runtime);
  }

  /**
   * The target {@code q.target.M.R} makes of a source holding the family's element, or its refusal.
   */
  @SuppressWarnings("unchecked")
  private static String answer(
    final Map<String, Class<?>> classes,
    final String q,
    final String target,
    final String family
  ) {
    try {
      final Object input = switch (family) {
        case "List" -> new ArrayList<>(List.of(constant(classes, q, "A"), constant(classes, q, "B")));
        case "Set" -> new LinkedHashSet<>(List.of(constant(classes, q, "A")));
        case PROPERTIES -> new LinkedHashMap<>(Map.of("k", "v"));
        default -> {
          final var map = new LinkedHashMap<Object, Object>();
          map.put(constant(classes, q, "A"), constant(classes, q, "B"));
          yield map;
        }
      };
      final var source = classes.get(q + "." + target + ".S").getConstructors()[0].newInstance(input);
      final var out = ((Mapper<Object, Object>) classes.get(q + "." + target + ".M").getField("R").get(null)).map(
        source
      );
      final var items = out.getClass().getMethod("items").invoke(out);
      final var declared = out.getClass().getRecordComponents()[0].getType();
      final var as = declared.isInstance(items) ? "" : "built as another class ";
      return as + items + " in " + (declared == items.getClass() ? "the declared class" : "a subclass of it");
    } catch (final ReflectiveOperationException | RuntimeException | LinkageError e) {
      Throwable cause = e;
      while (
        (cause instanceof InvocationTargetException || cause instanceof ExceptionInInitializerError) &&
        cause.getCause() != null
      ) {
        cause = cause.getCause();
      }
      return REFUSED + cause.getClass().getSimpleName() + ": " + cause.getMessage();
    }
  }
}
