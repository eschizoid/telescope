package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.*;

import io.github.eschizoid.telescope.codegen.ChainColumnFamilies.Column;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import javax.tools.JavaFileObject;

/**
 * The cells of the corpus tests that build their input and judge their answer in their own way,
 * each said as a chain by the column: the same classes, the same input, and the same answer owed.
 */
final class ChainColumnCorpusFamilies {

  private ChainColumnCorpusFamilies() {}

  private static final String HEAD = "package " + PACKAGE + ";\n";

  /**
   * The class-form older pair of {@code Src} holding {@code srcField} and {@code Tgt} holding
   * {@code tgtField}.
   */
  private static List<JavaFileObject> pair(
    final String prefix,
    final String srcField,
    final String tgtField,
    final String srcBody
  ) {
    return List.of(
      source(
        prefix + "Src",
        HEAD +
          "import io.github.eschizoid.telescope.annotations.Bridge;\n@Bridge(" +
          prefix +
          "Tgt.class)\npublic record " +
          prefix +
          "Src(" +
          srcField +
          " items) {" +
          srcBody +
          "}\n"
      ),
      source(prefix + "Tgt", HEAD + "public record " + prefix + "Tgt(" + tgtField + " items) {}\n")
    );
  }

  private static List<JavaFileObject> leaves(final String prefix) {
    return List.of(
      source(prefix + "Leaf", HEAD + "public record " + prefix + "Leaf(String v) {}\n"),
      source(prefix + "LeafDto", HEAD + "public record " + prefix + "LeafDto(String v) {}\n")
    );
  }

  private static List<JavaFileObject> all(final List<JavaFileObject> first, final List<JavaFileObject> second) {
    final var out = new ArrayList<>(first);
    out.addAll(second);
    return out;
  }

  /**
   * What a conversion gave: the target, and the class of the container it holds as {@code items}.
   */
  private static String items(final Object value) throws ReflectiveOperationException {
    return Outcome.of(value, value.getClass().getMethod("items").invoke(value)).toString();
  }

  private static ChainColumn.Cell cell(
    final String name,
    final Function<String, List<JavaFileObject>> sources,
    final ChainColumn.Input input,
    final ChainColumn.Render render,
    final Function<String, String> owed,
    final boolean owesRefusal
  ) {
    return new ChainColumn.Cell(
      "",
      name,
      sources,
      prefix -> prefix + "Src",
      prefix -> prefix + "Tgt",
      input,
      render,
      owed,
      owesRefusal,
      List::of,
      List.of("-parameters")
    );
  }

  private static <R> Column family(
    final String name,
    final String head,
    final List<R> rows,
    final Function<R, ChainColumn.Cell> cell
  ) {
    return new Column(name, head, rows.stream().map(cell).toList());
  }

  /**
   * {@code aSubtypeViewConvertsTheSameWayOnBothPaths}: a container subtype viewed as its interface.
   */
  static Column subtypeViews() {
    return family("SUBTYPE_VIEWS", "Sv", SUBTYPE_VIEWS, shape ->
      cell(
        shape.name(),
        prefix -> {
          final var declaration = shape.declaration().replace("%s", prefix);
          return all(
            all(leaves(prefix), List.of(source(declaration.split(" ")[2].split("<")[0], HEAD + declaration + "\n"))),
            pair(prefix, shape.srcField().replace("%s", prefix), shape.tgtField().replace("%s", prefix), "")
          );
        },
        (classes, prefix) -> {
          final var declared = shape.declaration().replace("%s", prefix).split(" ")[2].split("<")[0];
          final var declaredClass = classes.get(PACKAGE + "." + declared);
          final Object container = shape.put().endsWith("Reversed")
            ? declaredClass.getConstructor(Comparator.class).newInstance(Comparator.reverseOrder())
            : declaredClass.getConstructor().newInstance();
          final var leaf = classes.get(PACKAGE + "." + prefix + "Leaf").getConstructor(String.class).newInstance("x");
          switch (shape.put()) {
            case "put" -> Map.class.getMethod("put", Object.class, Object.class).invoke(container, "k", leaf);
            case "add" -> Collection.class.getMethod("add", Object.class).invoke(container, leaf);
            case "putString" -> Map.class.getMethod("put", Object.class, Object.class).invoke(container, "k", "s");
            case "addReversed" -> {
              Collection.class.getMethod("add", Object.class).invoke(container, "s");
              Collection.class.getMethod("add", Object.class).invoke(container, "t");
            }
            case "putReversed" -> {
              Map.class.getMethod("put", Object.class, Object.class).invoke(container, "j", leaf);
              Map.class.getMethod("put", Object.class, Object.class).invoke(container, "k", leaf);
            }
            default -> Collection.class.getMethod("add", Object.class).invoke(container, "s");
          }
          return classes.get(PACKAGE + "." + prefix + "Src").getConstructors()[0].newInstance(container);
        },
        (value, prefix) -> items(value),
        prefix -> {
          var owed = shape.owed().replace("%s", prefix);
          for (final var declared : List.of("Tagged", "Reordered", "StringMap", "Swapped", "BTag", "FTag", "FTree")) {
            owed = owed.replace(prefix + declared, PACKAGE + "." + prefix + declared);
          }
          return owed;
        },
        shape.owed().startsWith(ChainColumn.REFUSED)
      )
    );
  }

  /** {@code bothPathsAllocateTheSameContainer}: the container class a conversion builds. */
  static Column allocations() {
    return family("ALLOCATIONS", "Al", ALLOCATIONS, row ->
      cell(
        row.name(),
        prefix -> {
          final var files = new ArrayList<>(leaves(prefix));
          for (final var declaration : row.declarations().replace("%s", prefix).split("\n")) {
            if (declaration.isBlank()) continue;
            final var named = Pattern.compile("(?:class|interface|enum) (\\w+)").matcher(declaration);
            if (!named.find()) throw new IllegalStateException(row.name() + " declares nothing it names");
            files.add(source(named.group(1), HEAD + declaration + "\n"));
          }
          files.addAll(
            pair(
              prefix,
              row.srcField().replace("%s", prefix),
              row.tgtField().replace("%s", prefix),
              "\n  public static " +
                prefix +
                "Src sample() { return new " +
                prefix +
                "Src(" +
                row.sample().replace("%s", prefix) +
                "); }\n"
            )
          );
          return files;
        },
        (classes, prefix) -> classes.get(PACKAGE + "." + prefix + "Src").getMethod("sample").invoke(null),
        (value, prefix) -> items(value),
        prefix ->
          row.refused() != null
            ? ChainColumn.REFUSED + row.refused().generatedSays()
            : row.converted().replace("%s", prefix),
        row.refused() != null
      )
    );
  }

  /** {@code containerClassesConvertOrRefuseOnBothPaths}: two container classes no copy takes. */
  static Column containerClasses() {
    return family("CONTAINER_CLASS_PAIRS", "Kc", CONTAINER_CLASS_PAIRS, shape ->
      cell(
        shape.name(),
        prefix ->
          all(
            List.of(
              source(prefix + "Leaf", HEAD + comparableRecord(prefix + "Leaf")),
              source(prefix + "LeafDto", HEAD + comparableRecord(prefix + "LeafDto")),
              source(prefix + "Plain", HEAD + "public record " + prefix + "Plain(String v) {}\n"),
              source(prefix + "SA", HEAD + shape.srcDeclaration().replace("%s", prefix)),
              source(prefix + "TB", HEAD + shape.tgtDeclaration().replace("%s", prefix))
            ),
            pair(prefix, prefix + "SA", prefix + "TB", "")
          ),
        (classes, prefix) -> {
          final var srcDeclaration = shape.srcDeclaration().replace("%s", prefix);
          final var sa = classes.get(PACKAGE + "." + prefix + "SA");
          final var sized = srcDeclaration.contains("final int capacity");
          final var ctor = sized ? sa.getDeclaredConstructor(int.class) : sa.getDeclaredConstructor();
          ctor.setAccessible(true);
          final var input = sized ? ctor.newInstance(VALUES.size()) : ctor.newInstance();
          final var leaf = srcDeclaration.contains(prefix + "Leaf>")
            ? classes.get(PACKAGE + "." + prefix + "Leaf").getConstructor(String.class)
            : srcDeclaration.contains(prefix + "Plain>")
              ? classes.get(PACKAGE + "." + prefix + "Plain").getConstructor(String.class)
              : null;
          final var key = srcDeclaration.contains(prefix + "Plain,")
            ? classes.get(PACKAGE + "." + prefix + "Plain").getConstructor(String.class)
            : null;
          for (final var value : VALUES) {
            final var element = leaf == null ? value : leaf.newInstance(value);
            if (input instanceof Map<?, ?>) {
              final var k = key == null ? value : key.newInstance(value);
              Map.class.getMethod("put", Object.class, Object.class).invoke(input, k, element);
            } else {
              Collection.class.getMethod("add", Object.class).invoke(input, element);
            }
          }
          return classes.get(PACKAGE + "." + prefix + "Src").getConstructors()[0].newInstance(input);
        },
        (value, prefix) -> items(value),
        prefix ->
          shape.refused() != null
            ? ChainColumn.REFUSED + shape.refused().generatedSays()
            : shape.forward().replace("%s", prefix) + " in " + PACKAGE + "." + prefix + "TB",
        shape.refused() != null
      )
    );
  }

  /**
   * {@code aRawSubtypePairsWithAGeneralInterfaceSide}: a raw container subtype beside an interface.
   */
  static Column rawPairings() {
    return family("RAW_PAIRINGS", "Rs", RAW_PAIRINGS, pairing ->
      cell(
        pairing.name(),
        prefix -> List.of(rawSources(prefix, pairing)),
        (classes, prefix) ->
          classes
            .get(PACKAGE + "." + prefix + "Src")
            .getConstructors()[0].newInstance(rawInput(classes, prefix, pairing)),
        (value, prefix) -> {
          final var container = value.getClass().getMethod("items").invoke(value);
          return container.getClass().getName() + " " + container;
        },
        prefix ->
          pairing.allocates().formatted(PACKAGE + "." + prefix) + " " + pairing.rendered().formatted(prefix, prefix),
        false
      )
    );
  }

  /**
   * {@code aRebuildRunsItsConversionsInTheSameOrderOnBothPaths}: the order a rebuild converts in.
   */
  static Column orders() {
    return family("ORDER_ROWS", "Ao", ORDER_ROWS, row ->
      cell(
        row.name(),
        prefix ->
          row
            .declarations()
            .stream()
            .map(declaration -> declaration.formatted(prefix))
            .filter(code -> !declaredName(code).equals(prefix + "Runtime"))
            .map(code -> source(declaredName(code), HEAD + code))
            .toList(),
        (classes, prefix) -> {
          log(classes.get(PACKAGE + "." + prefix + "Log")).setLength(0);
          return classes.get(PACKAGE + "." + prefix + "Src").getMethod("sample").invoke(null);
        },
        (value, prefix) -> {
          final var log = log(Class.forName(PACKAGE + "." + prefix + "Log", true, value.getClass().getClassLoader()));
          return log + " " + shapeOf(() -> value);
        },
        prefix -> chainOrder(row.forward()).formatted(prefix),
        row.forward().startsWith(ChainColumn.REFUSED)
      )
    );
  }

  /**
   * {@code aNarrowerThanPublicMemberBuildsTheSameWayOnBothPaths}: a target built through a member
   * narrower than public. A row naming a write hint stays in the older form, which a chain has no
   * word for.
   */
  static Column constructions() {
    return family("CONSTRUCTIONS", "Ct", CONSTRUCTIONS.stream()
      .filter(row -> row.strategy().equals("AUTO"))
      .toList(), row -> cell(row.name(), prefix -> List.of(source(prefix + "Src", HEAD + "import io.github.eschizoid.telescope.annotations.Bridge;\n@Bridge(" + prefix + "Tgt.class)\npublic record " + prefix + "Src(String name) {}\n"), source(prefix + "Tgt", HEAD + row.target().formatted(prefix))), (classes, prefix) -> classes.get(PACKAGE + "." + prefix + "Src").getConstructors()[0].newInstance("x"), (value, prefix) -> String.valueOf(value), prefix -> row.owed(), row.owed().startsWith(ChainColumn.REFUSED)));
  }

  /**
   * {@code aValueThatDoesNotFitTheFixedClassIsRefusedByNameOnBothPaths}: a value into a property a
   * generic subclass fixes to a class. A row converting backward stays in the older form.
   */
  static Column fixedScalars() {
    return family("FIXED_SCALARS", "Fcw", FIXED_SCALARS.stream().filter(FixedScalar::forward).toList(), row -> {
      String fits;
      try {
        fits = row.owed().apply(Map.of());
      } catch (final RuntimeException refusalNamingClasses) {
        fits = null;
      }
      final var owed = fits == null ? ChainColumn.REFUSED + "the value does not fit the class the target fixes" : fits;
      return cell(
        row.name(),
        prefix -> {
          final var files = new ArrayList<JavaFileObject>();
          files.add(source(prefix + "Base", HEAD + FIXED_SCALAR_BASE.replace("%s", prefix)));
          for (final var other : row.others()) {
            final var named = Pattern.compile("(?:record|enum) (\\w+)").matcher(other.replace("%s", prefix));
            if (!named.find()) throw new IllegalStateException(row.name() + " declares nothing it names");
            files.add(source(named.group(1), HEAD + other.replace("%s", prefix)));
          }
          files.add(
            source(
              prefix + "Src",
              HEAD +
                "@io.github.eschizoid.telescope.annotations.Bridge(" +
                prefix +
                "Tgt.class)\n" +
                row.srcDecl().replace("%s", prefix)
            )
          );
          files.add(source(prefix + "Tgt", HEAD + row.tgtDecl().replace("%s", prefix)));
          return files;
        },
        (classes, prefix) -> {
          final var named = new LinkedHashMap<String, Class<?>>();
          classes.forEach((name, cls) -> {
            if (name.startsWith(PACKAGE + "." + prefix)) named.put(
              name.substring(PACKAGE.length() + 1 + prefix.length()),
              cls
            );
          });
          return fixedSample(named.get("Src"), row.first().apply(named));
        },
        (value, prefix) -> firstHeld(() -> value),
        prefix -> owed,
        fits == null
      );
    });
  }

  /**
   * {@code aPropertyASubclassPassesThroughConvertsTheSameWayOnBothPaths}: properties a generic
   * subclass passes through to its superclass, forward.
   */
  static Column passThrough() {
    return family("PASS_THROUGH", "Ptc", List.of("Ptc"), name ->
      cell(
        "a property a generic subclass passes through to its superclass",
        prefix ->
          List.of(
            source(prefix + "Base", HEAD + PASS_THROUGH_BASE.replace("%s", prefix)),
            source(
              prefix + "Src",
              HEAD +
                "@io.github.eschizoid.telescope.annotations.Bridge(" +
                prefix +
                "Tgt.class)\npublic class " +
                prefix +
                "Src<X> extends " +
                prefix +
                "Base<String, X> {}\n"
            ),
            source(
              prefix + "Tgt",
              HEAD + "public class " + prefix + "Tgt<Y> extends " + prefix + "Base<String, Y> {}\n"
            )
          ),
        (classes, prefix) ->
          passThroughSample(classes.get(PACKAGE + "." + prefix + "Src"), "k", "a", List.of("b", "c")),
        (value, prefix) -> passedThrough(() -> value),
        prefix -> "key=k, first=a, items=[b, c] in a fresh ArrayList",
        false
      )
    );
  }

  /** One generic pair of a value-holding base: its prefix, base, source and target classes. */
  private record ValuePair(String prefix, String base, String src, String tgt) {}

  /**
   * The classes of {@code pair}, the class-form older pair of its source and target, and {@code
   * others}.
   */
  private static List<JavaFileObject> valueSources(final ValuePair pair, final String prefix, final String other) {
    return List.of(
      source(prefix + "Base", HEAD + pair.base().replace("%1$s", prefix).replace("%s", prefix)),
      source(prefix + "Box", HEAD + other.replace("%s", prefix)),
      source(
        prefix + "Src",
        HEAD +
          "@io.github.eschizoid.telescope.annotations.Bridge(" +
          prefix +
          "Tgt.class)\n" +
          pair.src().replace(pair.prefix(), prefix)
      ),
      source(prefix + "Tgt", HEAD + pair.tgt().replace(pair.prefix(), prefix))
    );
  }

  /**
   * {@code aValueGivenArgumentsThatFitConvertsBothWays}: a value a generic subclass gives type
   * arguments that provably fit, forward. Backward stays in the older form.
   */
  static Column valuesThatFit() {
    final var rows = List.of(
      new ValuePair(
        "Fgb",
        ONE_VALUE_BASE,
        "public class FgbSrc<T extends FgbBox<String>> extends FgbBase<T> {}\n",
        "public class FgbTgt extends FgbBase<FgbBox<String>> {}\n"
      ),
      new ValuePair(
        "Fgu",
        ONE_VALUE_BASE,
        "public class FguSrc<X> extends FguBase<X> {}\n",
        "public class FguTgt<Y> extends FguBase<Y> {}\n"
      ),
      new ValuePair(
        "Fwk",
        WILDCARD_LIST_BASE,
        "public class FwkSrc<T extends Integer> extends FwkBase<T> {}\n",
        "public class FwkTgt extends FwkBase<Integer> {}\n"
      ),
      new ValuePair(
        "Fas",
        ARRAY_BASE,
        "public class FasSrc<T extends java.util.List<String>> extends FasBase<T> {}\n",
        "public class FasTgt extends FasBase<java.util.List<String>> {}\n"
      ),
      new ValuePair(
        "Faf",
        ARRAY_BASE,
        "public class FafSrc extends FafBase<java.util.List<String>> {}\n",
        "public class FafTgt extends FafBase<java.util.List<String>> {}\n"
      )
    );
    return family("VALUES_THAT_FIT", "Vf", rows, row -> {
      final var listed = row.base().equals(WILDCARD_LIST_BASE);
      final var arrayed = row.base().equals(ARRAY_BASE);
      return cell(
        row.prefix() + " " + row.src().strip() + " into " + row.tgt().strip(),
        prefix -> valueSources(row, prefix, "public record %sBox<B>(B b) {}\n"),
        (classes, prefix) -> {
          final var box = classes.get(PACKAGE + "." + prefix + "Box").getConstructor(Object.class);
          final Object value = listed
            ? new ArrayList<>(List.of(1))
            : arrayed
              ? new List<?>[] { List.of("a") }
              : box.newInstance("a");
          return holding(classes.get(PACKAGE + "." + prefix + "Src"), value);
        },
        (value, prefix) -> valueHeld(() -> value),
        prefix -> listed ? "v=[1]" : arrayed ? "v=[[a]]" : "v=" + prefix + "Box[b=a]",
        false
      );
    });
  }

  /**
   * {@code aSharedClassWhoseArgumentsAreContainedConverts}: a generic class handed across as the
   * object both sides hold, where the receiving side's arguments contain its own, forward.
   */
  static Column sharedContained() {
    final var rows = List.of(
      new ValuePair(
        "Fsi",
        ONE_VALUE_BASE,
        "public class FsiSrc<T extends FsiBox<Integer>> extends FsiBase<T> {}\n",
        "public class FsiTgt extends FsiBase<FsiBox<Integer>> {}\n"
      ),
      new ValuePair(
        "Fsx",
        ONE_VALUE_BASE,
        "public class FsxSrc<T extends FsxBox<Integer>> extends FsxBase<T> {}\n",
        "public class FsxTgt extends FsxBase<FsxBox<? extends Number>> {}\n"
      ),
      new ValuePair(
        "Fsw",
        ONE_VALUE_BASE,
        "public class FswSrc<T extends Integer> extends FswBase<FswBox<T>> {}\n",
        "public class FswTgt extends FswBase<FswBox<? extends Number>> {}\n"
      )
    );
    final var input = new java.util.concurrent.atomic.AtomicReference<Object>();
    return family("SHARED_CONTAINED", "Sc", rows, row ->
      cell(
        row.prefix() + " " + row.src().strip() + " into " + row.tgt().strip(),
        prefix -> valueSources(row, prefix, LIST_BOX),
        (classes, prefix) -> {
          final var held = classes
            .get(PACKAGE + "." + prefix + "Box")
            .getConstructor(List.class)
            .newInstance(new ArrayList<>(List.of(1)));
          input.set(held);
          return holding(classes.get(PACKAGE + "." + prefix + "Src"), held);
        },
        (value, prefix) -> sharedHeld(value, input.get()),
        prefix -> "v=" + prefix + "Box[items=[1]], the input's own",
        false
      )
    );
  }

  /**
   * {@code owed}, the log of an older-form row's conversions and its value, in the order a chain
   * works them out: a word through a mapper with the properties of one name, before the words
   * through a step, as the laws say. The log entry of the nested pair, {@code c;}, comes first.
   */
  private static String chainOrder(final String owed) {
    final var space = owed.indexOf(' ');
    if (space < 0 || owed.startsWith(ChainColumn.REFUSED)) return owed;
    final var log = owed.substring(0, space);
    if (!log.contains("c;")) return owed;
    return "c;" + log.replace("c;", "") + owed.substring(space);
  }

  private static StringBuilder log(final Class<?> holder) throws ReflectiveOperationException {
    return (StringBuilder) holder.getField("LOG").get(null);
  }
}
