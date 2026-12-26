package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.tools.JavaFileObject;
import org.hibernate.Hibernate;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.BootstrapServiceRegistryBuilder;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;

/**
 * A matrix of {@code map(...).to(...)} building entities, run on both paths over Hibernate and H2:
 * the owner, with no word or with a word ({@code from} steps, a lambda, {@code fromService}, {@code
 * to}, two words), by the way its elements are reached (by name, an {@code each} naming a mapper or
 * an updater, a {@code from} naming a mapper), by the container holding them (a list, a set, a map
 * of lists, a single one, one inside a generic class, the cases of a sealed type, a subclass of the
 * declared class, an entity holding its own kind). For each cell, on each path: the generated code
 * compiles, each element pointing back at its owner points at the very object returned, each
 * reference is a proxy made by {@code getReference}, mapping 3 elements and 30 prepares the same
 * number of statements, and a refused identifier is named by where it was sent. A cell that cannot
 * be written says why.
 */
final class MapEntityMatrix {

  private MapEntityMatrix() {}

  /** What the owner's mapper says of one of its own properties. */
  enum Word {
    NONE,
    FROM,
    LAMBDA,
    USING,
    TO,
    TWO,
  }

  /** How the owner's mapper reaches its elements. */
  enum Way {
    BY_NAME,
    EACH_MAPPER,
    EACH_UPDATER,
    FROM_NAMED,
  }

  /** What holds the elements. */
  enum Container {
    LIST,
    SET,
    MAP_OF_LISTS,
    SINGLE,
    PAGE,
    SEALED,
    SUBCLASS,
    SELF,
  }

  /** One cell of a container's batch. */
  record Cell(int index, Container container, Word word, Way way) {
    String label() {
      return container + " " + word + " " + way;
    }
  }

  /** What a container's batch found: the failures by cell and path, and the cells not written. */
  record Outcome(int cells, Map<String, String> unwritten, List<String> failures, int redCells) {}

  /** Why a {@code from} naming a mapper reaches no collection's elements. */
  private static final String FROM_ONE =
    "from(step, MAPPER) converts the one value its step reads, and javac refuses a mapper of one" +
    " element for a collection, whose elements go through each";

  /**
   * Why a cell of {@code container} reached {@code way} cannot be written, or null where it can.
   */
  static String unwritten(final Container container, final Way way) {
    return switch (container) {
      case PAGE -> "a generic class pairs only with the same type arguments, so a Page<NewLine> to a Page<Line>" +
      " is refused when the mapper is built, and no word names a mapper for what a Page<T> holds";
      case SINGLE -> way == Way.EACH_MAPPER || way == Way.EACH_UPDATER
        ? "each fills a collection, and a single line is none"
        : null;
      case SUBCLASS -> switch (way) {
        case BY_NAME -> "by name the declared class is built, a Base, which holds no product";
        case FROM_NAMED -> FROM_ONE;
        case EACH_UPDATER -> "each takes an updater of the collection's declared element, and this updater builds a" +
        " subclass of it";
        case EACH_MAPPER -> null;
      };
      case SEALED -> switch (way) {
        case EACH_UPDATER -> "an updater changes a bean it is handed, and a case here is a record";
        case FROM_NAMED -> FROM_ONE;
        default -> null;
      };
      case MAP_OF_LISTS -> way == Way.BY_NAME
        ? null
        : way == Way.FROM_NAMED
          ? FROM_ONE
          : "each fills a collection of elements, and the values of this map are lists";
      case LIST, SET -> way == Way.FROM_NAMED ? FROM_ONE : null;
      case SELF -> switch (way) {
        case FROM_NAMED -> FROM_ONE;
        case EACH_UPDATER -> "an updater of a category changes its children as matched elements, through an each" +
        " naming an updater of their own class, and one field cannot name itself in its initializer";
        default -> null;
      };
    };
  }

  /** Runs every cell of {@code container} and fails naming each one that does not hold. */
  static void assertCells(final Container container) {
    final var outcome = run(container);
    System.out.println(
      "map entity matrix, " +
        container +
        ": " +
        outcome.cells() +
        " cells, " +
        outcome.redCells() +
        " red, " +
        outcome.unwritten().size() +
        " not written" +
        (outcome.unwritten().isEmpty() ? "" : "\n  " + String.join("\n  ", outcome.unwritten().keySet()))
    );
    assertTrue(
      outcome.failures().isEmpty(),
      () ->
        outcome.failures().size() +
        " failures in " +
        outcome.redCells() +
        " cells:\n" +
        String.join("\n", outcome.failures())
    );
  }

  /** Every cell of {@code container}, compiled and run on both paths. */
  static Outcome run(final Container container) {
    final var cells = new ArrayList<Cell>();
    final var unwritten = new LinkedHashMap<String, String>();
    var index = 0;
    for (final var word : Word.values()) {
      for (final var way : Way.values()) {
        final var why = unwritten(container, way);
        if (why != null) {
          unwritten.putIfAbsent(container + " " + way, why);
          continue;
        }
        cells.add(new Cell(index++, container, word, way));
      }
    }
    final var failures = new ArrayList<String>();
    final var red = new HashSet<Integer>();
    if (cells.isEmpty()) return new Outcome(0, unwritten, failures, 0);
    final var pkg = "mx" + container.name().toLowerCase().replace("_", "");
    final var compiled = new ArrayList<Cell>();
    final var together = sources(pkg, cells);
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), together.toArray(JavaFileObject[]::new));
    final var processed = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of(),
      together.toArray(JavaFileObject[]::new)
    );
    ProcessorHarness.Compilation runtimeColumn = plain;
    ProcessorHarness.Compilation generatedColumn = processed;
    if (plain.success() && processed.success()) compiled.addAll(cells);
    else {
      // Each cell on its own, to name the ones that do not compile.
      final var fine = new ArrayList<Cell>();
      for (final var cell : cells) {
        final var alone = sources(pkg, List.of(cell)).toArray(JavaFileObject[]::new);
        final var p = ProcessorHarness.compileFully(List.of(), List.of(), alone);
        final var g = ProcessorHarness.compileFully(List.of(new BridgeProcessor()), List.of(), alone);
        if (!p.success()) {
          failures.add(cell.label() + ": does not compile: " + first(p.errorMessages()));
          red.add(cell.index());
        } else if (!g.success()) {
          failures.add(cell.label() + ", generated: does not compile: " + first(g.errorMessages()));
          red.add(cell.index());
        } else fine.add(cell);
      }
      if (fine.isEmpty()) return new Outcome(cells.size(), unwritten, failures, red.size());
      final var rest = sources(pkg, fine).toArray(JavaFileObject[]::new);
      runtimeColumn = ProcessorHarness.compileFully(List.of(), List.of(), rest);
      generatedColumn = ProcessorHarness.compileFully(List.of(new BridgeProcessor()), List.of(), rest);
      assertTrue(runtimeColumn.success() && generatedColumn.success(), "the cells that compile alone compile together");
      compiled.addAll(fine);
    }
    for (final var column : List.of(Map.entry("runtime", runtimeColumn), Map.entry("generated", generatedColumn))) {
      try (final var loader = load(column.getValue())) {
        try (final var sessions = sessions(loader, pkg + column.getKey(), pkg, compiled)) {
          seed(loader, sessions, pkg);
          for (final var cell : compiled) {
            final var found = check(loader, sessions, pkg, cell);
            for (final var failure : found) failures.add(cell.label() + ", " + column.getKey() + ": " + failure);
            if (!found.isEmpty()) red.add(cell.index());
          }
        }
      } catch (final IOException | ReflectiveOperationException e) {
        throw new IllegalStateException(e);
      }
    }
    return new Outcome(cells.size(), unwritten, failures, red.size());
  }

  /** The first error of {@code messages}, which may hold notes before it. */
  private static String first(final String messages) {
    final var lines = messages.strip().split("\n");
    var line = lines[0];
    for (final var candidate : lines) {
      if (candidate.contains("ERROR")) {
        line = candidate;
        break;
      }
    }
    return line.length() > 400 ? line.substring(0, 400) : line;
  }

  // ---- checks ---------------------------------------------------------------------------------

  /** What does not hold for {@code cell} in the column {@code loader} loads. */
  @SuppressWarnings("unchecked")
  private static List<String> check(
    final ClassLoader loader,
    final SessionFactory sessions,
    final String pkg,
    final Cell cell
  ) throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    final var mappers = loader.loadClass(pkg + ".Mappers" + cell.index());
    final Mapper<Object, Object> mapper;
    try {
      mapper = (Mapper<Object, Object>) mappers.getField("MAPPER").get(null);
    } catch (final ExceptionInInitializerError e) {
      return List.of("the mapper is refused: " + e.getCause());
    }
    final var notes = loader.loadClass(pkg + ".Notes").getConstructor().newInstance();
    final var filled = mappers.getField("FILLED").getBoolean(null);
    final var counted = mappers.getField("COUNTED").getBoolean(null);
    final var place = (String) mappers.getField("PLACE").get(null);
    final var statements = new LinkedHashMap<Integer, Long>();
    for (final var count : counted ? List.of(3, 30) : List.of(1)) {
      final var failed = sessions.fromSession(session -> {
        final var bound = cell.word() == Word.USING ? bind(mapper, notes, session) : bind(mapper, session);
        if (bound instanceof String refusal) return List.of(refusal);
        final var source = invoke(mappers, "source", count, false);
        sessions.getStatistics().clear();
        final Object built;
        try {
          built = ((Mapper<Object, Object>) bound).map(source);
        } catch (final RuntimeException e) {
          return List.of(count + " elements: map threw " + e);
        }
        statements.put(count, sessions.getStatistics().getPrepareStatementCount());
        final var problems = new ArrayList<String>();
        final var elements = (List<Object>) invoke(mappers, "elements", built);
        if (elements.size() != count) problems.add(count + " elements sent, " + elements.size() + " built");
        for (final var element : elements) {
          final var owner = invoke(mappers, "owner", element);
          if (filled && owner != built) {
            problems.add(
              "an element points back at " + (owner == null ? "nothing" : "another object") + ", not the one returned"
            );
            break;
          }
        }
        for (final var element : elements) {
          final var product = invoke(mappers, "product", element);
          if (product == null) {
            problems.add("an element holds no product");
            break;
          }
          if (Hibernate.isInitialized(product) || !session.contains(product)) {
            problems.add(
              "an element's product is not a reference made by getReference: " + product.getClass().getName()
            );
            break;
          }
        }
        return problems;
      });
      failures.addAll(failed);
    }
    if (counted && statements.size() == 2 && !statements.get(3).equals(statements.get(30))) {
      failures.add("3 elements prepare " + statements.get(3) + " statements and 30 prepare " + statements.get(30));
    }
    final var refusal = sessions.fromSession(session -> {
      final var bound = cell.word() == Word.USING ? bind(mapper, notes, session) : bind(mapper, session);
      if (bound instanceof String) return null;
      try {
        ((Mapper<Object, Object>) bound).map(invoke(mappers, "source", counted ? 3 : 1, true));
        return "an identifier naming no product is not refused";
      } catch (final RefusedValueException e) {
        return place.equals(e.getField()) ? null : "a refused identifier is named " + e.getField() + ", not " + place;
      } catch (final RuntimeException e) {
        return "an identifier naming no product throws " + e;
      }
    });
    if (refusal != null) failures.add(refusal);
    return failures;
  }

  /** {@code mapper} bound to {@code services}, or why it refuses them. */
  private static Object bind(final Mapper<Object, Object> mapper, final Object... services) {
    try {
      return mapper.with(services);
    } catch (final RuntimeException e) {
      return "binding the mapper to its services throws " + e;
    }
  }

  private static Object invoke(final Class<?> type, final String name, final Object... arguments) {
    for (final var method : type.getMethods()) {
      if (!method.getName().equals(name) || method.getParameterCount() != arguments.length) continue;
      try {
        return method.invoke(null, arguments);
      } catch (final InvocationTargetException e) {
        if (e.getCause() instanceof RuntimeException runtime) throw runtime;
        throw new IllegalStateException(e.getCause());
      } catch (final IllegalAccessException e) {
        throw new IllegalStateException(e);
      }
    }
    throw new IllegalStateException(type.getName() + " has no " + name);
  }

  // ---- Hibernate ------------------------------------------------------------------------------

  private static SessionFactory sessions(
    final ClassLoader loader,
    final String name,
    final String pkg,
    final List<Cell> cells
  ) throws ClassNotFoundException {
    final var bootstrap = new BootstrapServiceRegistryBuilder().applyClassLoader(loader).build();
    final var registry = new StandardServiceRegistryBuilder(bootstrap)
      .applySetting("hibernate.connection.url", "jdbc:h2:mem:" + name + ";DB_CLOSE_DELAY=-1")
      .applySetting("hibernate.hbm2ddl.auto", "create-drop")
      .applySetting("hibernate.generate_statistics", "true")
      .build();
    final var sources = new MetadataSources(registry).addAnnotatedClass(loader.loadClass(pkg + ".Product"));
    for (final var cell : cells) {
      for (final var entity : entities(cell)) sources.addAnnotatedClass(loader.loadClass(pkg + "." + entity));
    }
    return sources.buildMetadata().buildSessionFactory();
  }

  /** The entity classes of {@code cell} beside the product. */
  private static List<String> entities(final Cell cell) {
    final var i = cell.index();
    return switch (cell.container()) {
      case LIST, SET -> List.of("Owner" + i, "Line" + i);
      case SELF -> List.of("Category" + i);
      default -> List.of();
    };
  }

  /** Writes products 1, 2 and 3. */
  private static void seed(final ClassLoader loader, final SessionFactory sessions, final String pkg) {
    sessions.inTransaction(session -> {
      try {
        final var product = loader.loadClass(pkg + ".Product");
        for (var id = 1L; id <= 3; id++) {
          final var made = product.getConstructor().newInstance();
          product.getMethod("setId", Long.class).invoke(made, id);
          session.persist(made);
        }
      } catch (final ReflectiveOperationException e) {
        throw new IllegalStateException(e);
      }
    });
  }

  private static URLClassLoader load(final ProcessorHarness.Compilation compilation) throws IOException {
    final var dir = Files.createTempDirectory("map-entity-matrix");
    for (final var e : compilation.classes().entrySet()) {
      write(dir.resolve(e.getKey().replace('.', '/') + ".class"), e.getValue());
    }
    for (final var e : compilation.resources().entrySet()) write(dir.resolve(e.getKey()), e.getValue().getBytes());
    return new URLClassLoader(new URL[] { dir.toUri().toURL() }, MapEntityMatrix.class.getClassLoader());
  }

  private static void write(final Path file, final byte[] bytes) {
    try {
      Files.createDirectories(file.getParent());
      Files.write(file, bytes);
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  // ---- sources --------------------------------------------------------------------------------

  /** The sources of {@code cells}, with the product and the bean every batch shares. */
  static List<JavaFileObject> sources(final String pkg, final List<Cell> cells) {
    final var out = new ArrayList<JavaFileObject>();
    out.add(
      source(
        pkg,
        "Product",
        """
        @jakarta.persistence.Entity
        public class Product {
          @jakarta.persistence.Id private Long id;
          public Long getId() { return id; }
          public void setId(Long id) { this.id = id; }
        }
        """
      )
    );
    out.add(source(pkg, "Notes", "public class Notes { public String note(Object sent) { return \"noted\"; } }"));
    for (final var cell : cells) out.addAll(cellSources(pkg, cell));
    return out;
  }

  private static JavaFileObject source(final String pkg, final String name, final String body) {
    return ProcessorHarness.source(pkg + "." + name, "package " + pkg + ";\n\n" + body);
  }

  /** A bean's private field, its getter and its setter. */
  private static String property(final String type, final String name, final String annotations, final String init) {
    final var cap = Character.toUpperCase(name.charAt(0)) + name.substring(1);
    return (
      "  " +
      annotations +
      "private " +
      type +
      " " +
      name +
      (init == null ? "" : " = " + init) +
      ";\n  public " +
      type +
      " get" +
      cap +
      "() { return " +
      name +
      "; }\n  public void set" +
      cap +
      "(" +
      type +
      " v) { this." +
      name +
      " = v; }\n"
    );
  }

  private static String entityId() {
    return property("Long", "id", "@jakarta.persistence.Id @jakarta.persistence.GeneratedValue ", null);
  }

  private static String noteAndCode() {
    return property("String", "note", "", null) + property("String", "code", "", null);
  }

  /** The word {@code word} on the owner {@code owner} built from {@code sent}. */
  private static String word(final Word word, final String owner, final String sent) {
    return switch (word) {
      case NONE -> "";
      case FROM -> "\n      .set(" + owner + "::getNote).from(" + sent + "::note, String::trim)";
      case LAMBDA -> "\n      .set(" + owner + "::getNote).from(s -> s.note().trim())";
      case USING -> "\n      .set(" + owner + "::getNote).fromService(Notes::note)";
      case TO -> "\n      .set(" + owner + "::getNote).to(\"fixed\")";
      case TWO -> "\n      .set(" +
      owner +
      "::getNote).from(" +
      sent +
      "::note, String::trim)" +
      "\n      .set(" +
      owner +
      "::getCode).to(\"c\")";
    };
  }

  private static final String IMPORTS =
    "import static io.github.eschizoid.telescope.Telescope.apply;\n" +
    "import static io.github.eschizoid.telescope.Telescope.map;\n" +
    "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
    "import io.github.eschizoid.telescope.conversion.Updater;\n" +
    "import java.util.*;\n\n";

  /** A plain line holding a product by reference, and the line sent for it. */
  private static List<String[]> plainLine(final int i) {
    return List.of(
      new String[] {
        "Line" + i,
        "public class Line" +
        i +
        " {\n" +
        property("String", "sku", "", null) +
        property("Product", "product", "@jakarta.persistence.ManyToOne ", null) +
        "}\n",
      },
      new String[] { "NewLine" + i, "public record NewLine" + i + "(String sku, Long product) {}\n" }
    );
  }

  /**
   * The lines sent: {@code count} of them, the one at index 1 naming no product where {@code bad}.
   */
  private static String linesSent(final int i) {
    return (
      "  static List<NewLine" +
      i +
      "> lines(int count, boolean bad) {\n" +
      "    final var lines = new ArrayList<NewLine" +
      i +
      ">();\n" +
      "    for (var k = 0; k < count; k++) lines.add(new NewLine" +
      i +
      "(\"s\" + k, bad && k == 1 ? 999L : 1L + k % 3));\n" +
      "    return lines;\n  }\n"
    );
  }

  private static List<JavaFileObject> cellSources(final String pkg, final Cell cell) {
    final var i = cell.index();
    final var files = new ArrayList<String[]>();
    final var owner = cell.container() == Container.SELF ? "Category" + i : "Owner" + i;
    final var sent = cell.container() == Container.SELF ? "NewCategory" + i : "NewOwner" + i;
    final var mappers = new StringBuilder(IMPORTS).append("public interface Mappers").append(i).append(" {\n");
    final String filled;
    final String counted;
    final String place;
    final String elements;
    final String elementOwner;
    final String elementProduct;
    final String sourceMade;
    String element = null;
    String elementSent = null;
    String elementProperty = null;
    switch (cell.container()) {
      case LIST, SET -> {
        final var set = cell.container() == Container.SET;
        files.add(
          new String[] {
            owner,
            "@jakarta.persistence.Entity\npublic class " +
            owner +
            " {\n" +
            entityId() +
            noteAndCode() +
            property(
              (set ? "Set" : "List") + "<Line" + i + ">",
              "lines",
              "@jakarta.persistence.OneToMany(mappedBy = \"owner\", cascade = jakarta.persistence.CascadeType.ALL) ",
              set ? "new LinkedHashSet<>()" : "new ArrayList<>()"
            ) +
            "}\n",
          }
        );
        files.add(
          new String[] {
            "Line" + i,
            "@jakarta.persistence.Entity\npublic class Line" +
            i +
            " {\n" +
            entityId() +
            property("String", "sku", "", null) +
            property(owner, "owner", "@jakarta.persistence.ManyToOne ", null) +
            property("Product", "product", "@jakarta.persistence.ManyToOne ", null) +
            "}\n",
          }
        );
        files.add(new String[] { "NewLine" + i, "public record NewLine" + i + "(String sku, Long product) {}\n" });
        files.add(
          new String[] {
            sent,
            "public record " + sent + "(String note, String code, List<NewLine" + i + "> lines) {}\n",
          }
        );
        filled = "true";
        counted = "true";
        place = "lines[1].product";
        elements = "new ArrayList<Object>(o.getLines())";
        elementOwner = "((Line" + i + ") e).getOwner()";
        elementProduct = "((Line" + i + ") e).getProduct()";
        sourceMade = "new " + sent + "(\" note \", \"code\", lines(count, bad))";
        element = "Line" + i;
        elementSent = "NewLine" + i;
        elementProperty = "Lines";
      }
      case MAP_OF_LISTS -> {
        files.addAll(plainLine(i));
        files.add(
          new String[] {
            owner,
            "public class " +
            owner +
            " {\n" +
            noteAndCode() +
            property("Map<String, List<Line" + i + ">>", "lines", "", "new LinkedHashMap<>()") +
            "}\n",
          }
        );
        files.add(
          new String[] {
            sent,
            "public record " + sent + "(String note, String code, Map<String, List<NewLine" + i + ">> lines) {}\n",
          }
        );
        filled = "false";
        counted = "true";
        place = "lines[A][1].product";
        elements = "o.getLines().values().stream().flatMap(List::stream).map(x -> (Object) x).toList()";
        elementOwner = "null";
        elementProduct = "((Line" + i + ") e).getProduct()";
        sourceMade = "new " + sent + "(\" note \", \"code\", Map.of(\"A\", lines(count, bad)))";
        element = "Line" + i;
        elementSent = "NewLine" + i;
        elementProperty = "Lines";
      }
      case SINGLE -> {
        files.addAll(plainLine(i));
        files.add(
          new String[] {
            owner,
            "public class " + owner + " {\n" + noteAndCode() + property("Line" + i, "line", "", null) + "}\n",
          }
        );
        files.add(
          new String[] { sent, "public record " + sent + "(String note, String code, NewLine" + i + " line) {}\n" }
        );
        filled = "false";
        counted = "false";
        place = "line.product";
        elements = "List.<Object>of(o.getLine())";
        elementOwner = "null";
        elementProduct = "((Line" + i + ") e).getProduct()";
        sourceMade = "new " + sent + "(\" note \", \"code\", new NewLine" + i + "(\"s\", bad ? 999L : 1L))";
        element = "Line" + i;
        elementSent = "NewLine" + i;
        elementProperty = "Line";
      }
      case SEALED -> {
        files.addAll(plainLine(i));
        files.add(new String[] { "Pick" + i, "public sealed interface Pick" + i + " permits One" + i + " {}\n" });
        files.add(
          new String[] { "One" + i, "public record One" + i + "(Line" + i + " line) implements Pick" + i + " {}\n" }
        );
        files.add(
          new String[] { "NewPick" + i, "public sealed interface NewPick" + i + " permits NewOne" + i + " {}\n" }
        );
        files.add(
          new String[] {
            "NewOne" + i,
            "public record NewOne" + i + "(NewLine" + i + " line) implements NewPick" + i + " {}\n",
          }
        );
        files.add(
          new String[] {
            owner,
            "public class " +
            owner +
            " {\n" +
            noteAndCode() +
            property("List<Pick" + i + ">", "picks", "", "new ArrayList<>()") +
            "}\n",
          }
        );
        files.add(
          new String[] {
            sent,
            "public record " + sent + "(String note, String code, List<NewPick" + i + "> picks) {}\n",
          }
        );
        filled = "false";
        counted = "true";
        place = "picks[1].line.product";
        elements = "o.getPicks().stream().map(p -> (Object) ((One" + i + ") p).line()).toList()";
        elementOwner = "null";
        elementProduct = "((Line" + i + ") e).getProduct()";
        sourceMade =
          "new " +
          sent +
          "(\" note \", \"code\", lines(count, bad).stream().<NewPick" +
          i +
          ">map(NewOne" +
          i +
          "::new).toList())";
        element = "Pick" + i;
        elementSent = "NewPick" + i;
        elementProperty = "Picks";
      }
      case SUBCLASS -> {
        files.add(
          new String[] { "Base" + i, "public class Base" + i + " {\n" + property("String", "sku", "", null) + "}\n" }
        );
        files.add(
          new String[] {
            "Line" + i,
            "public class Line" +
            i +
            " extends Base" +
            i +
            " {\n" +
            property("Product", "product", "@jakarta.persistence.ManyToOne ", null) +
            "}\n",
          }
        );
        files.add(new String[] { "NewLine" + i, "public record NewLine" + i + "(String sku, Long product) {}\n" });
        files.add(
          new String[] {
            owner,
            "public class " +
            owner +
            " {\n" +
            noteAndCode() +
            property("List<Base" + i + ">", "lines", "", "new ArrayList<>()") +
            "}\n",
          }
        );
        files.add(
          new String[] {
            sent,
            "public record " + sent + "(String note, String code, List<NewLine" + i + "> lines) {}\n",
          }
        );
        filled = "false";
        counted = "true";
        place = "lines[1].product";
        elements = "new ArrayList<Object>(o.getLines())";
        elementOwner = "null";
        elementProduct = "((Line" + i + ") e).getProduct()";
        sourceMade = "new " + sent + "(\" note \", \"code\", lines(count, bad))";
        element = "Line" + i;
        elementSent = "NewLine" + i;
        elementProperty = "Lines";
      }
      case SELF -> {
        files.add(
          new String[] {
            owner,
            "@jakarta.persistence.Entity\npublic class " +
            owner +
            " {\n" +
            entityId() +
            noteAndCode() +
            property("String", "sku", "", null) +
            property("Product", "product", "@jakarta.persistence.ManyToOne ", null) +
            property(owner, "parent", "@jakarta.persistence.ManyToOne ", null) +
            property(
              "List<" + owner + ">",
              "children",
              "@jakarta.persistence.OneToMany(mappedBy = \"parent\", cascade = jakarta.persistence.CascadeType.ALL) ",
              "new ArrayList<>()"
            ) +
            "}\n",
          }
        );
        files.add(
          new String[] {
            sent,
            "public record " +
            sent +
            "(String note, String code, String sku, Long product, List<" +
            sent +
            "> children) {}\n",
          }
        );
        filled = "true";
        counted = "true";
        place = "children[1].product";
        elements = "new ArrayList<Object>(o.getChildren())";
        elementOwner = "((" + owner + ") e).getParent()";
        elementProduct = "((" + owner + ") e).getProduct()";
        sourceMade =
          "new " +
          sent +
          "(\" note \", \"code\", \"root\", 1L, lines(count, bad).stream().map(l -> new " +
          sent +
          "(\" n \", \"c\", l.sku(), l.product(), List.of())).toList())";
        element = owner;
        elementSent = sent;
        elementProperty = "Children";
        files.add(new String[] { "NewLine" + i, "public record NewLine" + i + "(String sku, Long product) {}\n" });
      }
      default -> throw new IllegalArgumentException(cell.container().toString());
    }
    // The element's own mapper or updater, where the way names one.
    switch (cell.way()) {
      case EACH_MAPPER, FROM_NAMED -> mappers
        .append("  Mapper<")
        .append(elementSent)
        .append(", ")
        .append(element)
        .append("> ELEMENT = map(")
        .append(elementSent)
        .append(".class).to(")
        .append(element)
        .append(".class);\n");
      case EACH_UPDATER -> mappers
        .append("  Updater<")
        .append(elementSent)
        .append(", ")
        .append(element)
        .append("> ELEMENT = apply(")
        .append(elementSent)
        .append(".class).to(")
        .append(element)
        .append(".class);\n");
      case BY_NAME -> {
      }
    }
    final var lower = Character.toLowerCase(elementProperty.charAt(0)) + elementProperty.substring(1);
    final var reach = switch (cell.way()) {
      case BY_NAME -> "";
      case EACH_MAPPER, EACH_UPDATER -> "\n      .each(" + owner + "::get" + elementProperty + ", ELEMENT)";
      case FROM_NAMED -> "\n      .set(" +
      owner +
      "::get" +
      elementProperty +
      ").from(" +
      sent +
      "::" +
      lower +
      ", ELEMENT)";
    };
    mappers
      .append("  Mapper<")
      .append(sent)
      .append(", ")
      .append(owner)
      .append("> MAPPER = map(")
      .append(sent)
      .append(".class).to(")
      .append(owner)
      .append(".class)")
      .append(word(cell.word(), owner, sent))
      .append(reach)
      .append(";\n");
    mappers.append("  boolean FILLED = ").append(filled).append(";\n");
    mappers.append("  boolean COUNTED = ").append(counted).append(";\n");
    mappers.append("  String PLACE = \"").append(place).append("\";\n");
    mappers.append(linesSent(i));
    mappers.append("  static Object source(int count, boolean bad) { return ").append(sourceMade).append("; }\n");
    mappers
      .append("  static List<Object> elements(Object built) { final var o = (")
      .append(owner)
      .append(") built; return ")
      .append(elements)
      .append("; }\n");
    mappers.append("  static Object owner(Object e) { return ").append(elementOwner).append("; }\n");
    mappers.append("  static Object product(Object e) { return ").append(elementProduct).append("; }\n");
    mappers.append("}\n");
    files.add(new String[] { "Mappers" + i, mappers.toString() });
    final var out = new ArrayList<JavaFileObject>();
    for (final var file : files) {
      final var body = file[0].startsWith("Mappers") ? file[1] : "import java.util.*;\n\n" + file[1];
      out.add(source(pkg, file[0], body));
    }
    return out;
  }
}
