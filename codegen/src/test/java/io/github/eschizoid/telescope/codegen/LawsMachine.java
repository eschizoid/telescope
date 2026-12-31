package io.github.eschizoid.telescope.codegen;

import io.github.eschizoid.telescope.codegen.LawsInterpreter.Refused;
import io.github.eschizoid.telescope.codegen.LawsModel.ApplyModel;
import io.github.eschizoid.telescope.codegen.LawsModel.Cls;
import io.github.eschizoid.telescope.codegen.LawsModel.Kinds;
import io.github.eschizoid.telescope.codegen.LawsModel.ListOf;
import io.github.eschizoid.telescope.codegen.LawsModel.MapModel;
import io.github.eschizoid.telescope.codegen.LawsModel.MapOf;
import io.github.eschizoid.telescope.codegen.LawsModel.Named;
import io.github.eschizoid.telescope.codegen.LawsModel.Obj;
import io.github.eschizoid.telescope.codegen.LawsModel.Opt;
import io.github.eschizoid.telescope.codegen.LawsModel.Rename;
import io.github.eschizoid.telescope.codegen.LawsModel.Scalar;
import io.github.eschizoid.telescope.codegen.LawsModel.SetOf;
import io.github.eschizoid.telescope.codegen.LawsModel.Step;
import io.github.eschizoid.telescope.codegen.LawsModel.Ty;
import io.github.eschizoid.telescope.codegen.LawsValues.Bridge;
import io.github.eschizoid.telescope.codegen.LawsValues.EnumV;
import io.github.eschizoid.telescope.codegen.LawsValues.ObjV;
import io.github.eschizoid.telescope.codegen.LawsValues.SetV;
import io.github.eschizoid.telescope.conversion.Checked;
import io.github.eschizoid.telescope.conversion.Checks;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Problem;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.conversion.Updater;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;

/**
 * The machine that tries to break the laws of {@code docs/laws.md}. For each seed it invents models
 * of {@code map} and {@code apply}, compiles them once with no processor and once with the
 * telescope processor, runs invented values through both columns, and holds every run to the
 * interpreter and to the other column. A broken law is a {@link Find}: shrunk over its value, and
 * printed with the model's source, its seed and a Java statement building the value, ready to
 * become a test.
 */
final class LawsMachine {

  /** A broken law, with everything needed to see it again. */
  record Find(String law, long seed, String pkg, String detail, String source) {
    @Override
    public String toString() {
      return "LAW " + law + "  (seed " + seed + ", model " + pkg + ")\n" + detail + "\n---- model\n" + source;
    }
  }

  /** The law each name stands for, as {@code docs/laws.md} writes it. */
  static final Map<String, String> LAWS = Map.ofEntries(
    Map.entry("map.rule", "what is built holds, for each property, what its rule says"),
    Map.entry("map.paths", "the runtime path and the generated code give the same answer or the same refusal"),
    Map.entry("map.paths.first", "where a value holds two things to refuse, both paths name the same one"),
    Map.entry("map.place", "a refused value is named where it was sent, by map and by check, on both paths"),
    Map.entry("map.source", "the source is unchanged"),
    Map.entry("map.null", "null gives null"),
    Map.entry("map.twice", "mapping twice gives equal results"),
    Map.entry("map.fault", "a step or a bean that fails reaches the caller as itself, and leaves no trace"),
    Map.entry(
      "map.check",
      "check accepts exactly where map succeeds, with an equal object, and refuses where map refuses, first with" +
        " the value map refuses"
    ),
    Map.entry(
      "map.trace",
      "trace marks a field failed exactly where check refuses, and each field it marks filled holds the value it" +
        " shows"
    ),
    Map.entry(
      "map.processor",
      "the processor refuses a model only where the runtime path refuses it, in the same words"
    ),
    Map.entry(
      "apply.processor",
      "the processor refuses an updater only where the runtime path refuses it, in the same words"
    ),
    Map.entry("apply.rule", "update and replace write what their rules say"),
    Map.entry(
      "apply.paths",
      "both paths leave the same object, refuse in the same words, and call setters and beans in one order"
    ),
    Map.entry("apply.same", "update and replace return the object they were given"),
    Map.entry("apply.nothing", "update with nothing sent changes nothing"),
    Map.entry("apply.twice", "the same change twice is the change once"),
    Map.entry("apply.atomic", "a refused change leaves the object exactly as it was"),
    Map.entry("apply.identity", "the held object's containers and nested objects stay the same instances"),
    Map.entry("apply.fault", "a failure anywhere but a setter leaves the object exactly as it was")
  );

  /** Laws not held in the build, each with the find that breaks it. */
  private final Map<String, String> known;

  private final List<Find> finds = new ArrayList<>();
  private final Set<String> seen = new HashSet<>();

  /** How many values each model is run with. */
  private final int values;

  LawsMachine(final int values, final Map<String, String> known) {
    this.values = values;
    this.known = known;
  }

  List<Find> finds() {
    return finds;
  }

  /** The finds of a law the build holds. */
  List<Find> broken() {
    return finds
      .stream()
      .filter(f -> !known.containsKey(f.law()))
      .toList();
  }

  // ---- one seed ---------------------------------------------------------------------------

  /**
   * Invents {@code maps} models of map and {@code applies} of apply from {@code seed}, and runs
   * them.
   */
  void run(final long seed, final int maps, final int applies) {
    final var tag = "law" + Long.toUnsignedString(seed, 36);
    final var mapModels = new ArrayList<MapModel>();
    final var applyModels = new ArrayList<ApplyModel>();
    final var sources = new LinkedHashMap<String, List<JavaFileObject>>();
    for (var i = 0; i < maps; i++) {
      final var m = new LawsGenerator(seed * 31 + i, tag + "m" + i).mapModel();
      mapModels.add(m);
      sources.put(m.pkg(), LawsModel.sources(m));
    }
    for (var i = 0; i < applies; i++) {
      final var m = new LawsGenerator(seed * 31 + 1000 + i, tag + "a" + i).applyModel();
      applyModels.add(m);
      sources.put(m.pkg(), LawsModel.sources(m));
    }
    dump(sources);
    final var columns = compile(seed, sources);
    if (columns == null) return;
    for (var i = 0; i < mapModels.size(); i++) {
      final var m = mapModels.get(i);
      final var refused = columns.refused.get(m.pkg());
      checkMap(
        seed,
        m,
        LawsModel.text(sources.get(m.pkg())),
        columns,
        refused,
        new LawsGenerator(seed * 77 + i, m.pkg())
      );
    }
    for (var i = 0; i < applyModels.size(); i++) {
      final var m = applyModels.get(i);
      final var refused = columns.refused.get(m.pkg());
      checkApply(
        seed,
        m,
        LawsModel.text(sources.get(m.pkg())),
        columns,
        refused,
        new LawsGenerator(seed * 79 + i, m.pkg())
      );
    }
  }

  /**
   * Writes every model's sources under the directory {@code telescope.laws.dump} names, where it is
   * set.
   */
  private static void dump(final Map<String, List<JavaFileObject>> sources) {
    final var dir = System.getProperty("telescope.laws.dump");
    if (dir == null) return;
    try {
      for (final var file : sources.values().stream().flatMap(List::stream).toList()) {
        final var path = Path.of(dir, file.getName());
        Files.createDirectories(path.getParent());
        Files.writeString(path, file.getCharContent(true));
      }
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** The two columns of one seed, and what the processor refused, by model. */
  private record Columns(ClassLoader runtime, ClassLoader generated, Map<String, String> refused) {}

  private static final Pattern PACKAGE = Pattern.compile("/(law[0-9a-z]+[ma][0-9]+)/");

  private Columns compile(final long seed, final Map<String, List<JavaFileObject>> sources) {
    final var all = sources.values().stream().flatMap(List::stream).toArray(JavaFileObject[]::new);
    // Parameter names, so a bean built by its constructor is matched by them on both paths.
    final var options = List.of("-Xmaxerrs", "10000", "-Xlint:none", "-parameters");
    final var plain = ProcessorHarness.compileFully(List.of(), options, all);
    if (!plain.success()) throw new IllegalStateException(
      "seed " + seed + ": an invented model does not compile:\n" + plain.errorMessages()
    );
    final var runtime = ApplyColumns.loader(plain);
    final var refused = new HashMap<String, String>();
    for (var round = 0; round < 4; round++) {
      final var kept = sources
        .entrySet()
        .stream()
        .filter(e -> !refused.containsKey(e.getKey()))
        .flatMap(e -> e.getValue().stream())
        .toArray(JavaFileObject[]::new);
      final var processed = ProcessorHarness.compileFully(List.of(new MapperProcessor()), options, kept);
      if (processed.success()) return new Columns(runtime, ApplyColumns.loader(processed), refused);
      var named = false;
      for (final var d : processed.diagnostics()) {
        if (d.getKind() != Diagnostic.Kind.ERROR || d.getSource() == null) continue;
        final var matched = PACKAGE.matcher(d.getSource().getName());
        if (!matched.find()) continue;
        refused.merge(matched.group(1), d.getMessage(Locale.ROOT), (a, b) -> a);
        named = true;
      }
      if (!named) throw new IllegalStateException(
        "seed " + seed + ": the processor fails on no model:\n" + processed.errorMessages()
      );
    }
    throw new IllegalStateException("seed " + seed + ": the processor keeps refusing models");
  }

  // ---- map --------------------------------------------------------------------------------

  /** What one run of a mapper gave, read as values. */
  private record Run(String result, String before, String after, int calls, LawsFaults.Fault fault, Throwable caught) {
    boolean refused() {
      return result.startsWith("!");
    }
  }

  private static Run runMap(final ClassLoader column, final MapModel m, final ObjV source, final int fault) {
    final var bridge = new Bridge(m.classes(), column, m.pkg());
    LawsFaults.stop();
    final var built = source == null ? null : bridge.build(source, new Obj(m.source()));
    final var before = LawsValues.show(bridge.read(built, new Obj(m.source())));
    String result;
    Throwable caught = null;
    try {
      @SuppressWarnings("unchecked")
      var mapper = (Mapper<Object, Object>) field(column, m.pkg(), "MAP");
      if (m.usesBean()) mapper = mapper.with(bridge.type("Labels").getConstructor().newInstance());
      LawsFaults.start(fault);
      final var made = mapper.map(built);
      LawsFaults.stop();
      result = LawsValues.show(bridge.read(made, new Obj(m.target())));
    } catch (final Throwable e) {
      LawsFaults.stop();
      caught = e;
      result = "!" + describe(e);
    }
    final var after = LawsValues.show(bridge.read(built, new Obj(m.source())));
    return new Run(result, before, after, LawsFaults.calls(), LawsFaults.thrown(), caught);
  }

  /**
   * What {@code check} gave for {@code source}, read as {@link #runMap} reads {@code map}: the
   * object accepted, {@code ?} and the first problem for a refusal, or what was thrown.
   */
  private static String runCheck(final ClassLoader column, final MapModel m, final ObjV source) {
    final var bridge = new Bridge(m.classes(), column, m.pkg());
    LawsFaults.stop();
    final var built = source == null ? null : bridge.build(source, new Obj(m.source()));
    try {
      @SuppressWarnings("unchecked")
      var mapper = (Mapper<Object, Object>) field(column, m.pkg(), "MAP");
      if (m.usesBean()) mapper = mapper.with(bridge.type("Labels").getConstructor().newInstance());
      return switch (mapper.check(built)) {
        case Checked.Accepted<Object>(var made) -> LawsValues.show(bridge.read(made, new Obj(m.target())));
        case Checked.Refused<Object>(var problems) -> "?" + problems.getFirst();
      };
    } catch (final Throwable e) {
      return "!" + describe(e);
    }
  }

  /**
   * The fields of every problem {@code check} gives for {@code source}, or null where it accepts it
   * or throws.
   */
  private static List<String> checkFields(final ClassLoader column, final MapModel m, final ObjV source) {
    final var bridge = new Bridge(m.classes(), column, m.pkg());
    LawsFaults.stop();
    final var built = bridge.build(source, new Obj(m.source()));
    try {
      @SuppressWarnings("unchecked")
      var mapper = (Mapper<Object, Object>) field(column, m.pkg(), "MAP");
      if (m.usesBean()) mapper = mapper.with(bridge.type("Labels").getConstructor().newInstance());
      return mapper.check(built) instanceof Checked.Refused<Object>(var problems)
        ? problems.stream().map(Problem::field).toList()
        : null;
    } catch (final Throwable e) {
      return null;
    }
  }

  /**
   * The place {@code result}, what {@code map} gave, names for the value it refused, the text
   * between what it could not make and the {@code is} or {@code was refused,} before the reason;
   * null where it names none.
   */
  private static String refusedPlace(final String result) {
    final var line = result.lines().findFirst().orElse("");
    final var made = line.indexOf(" could not make ");
    final var at = made < 0 ? -1 : line.indexOf(": ", made);
    return at < 0 ? null : placeOf(line.substring(at + 2));
  }

  /**
   * The place {@code sentence}, a refused value in its sentence, names: the text before its {@code
   * is} or {@code was refused,}; null where it has neither.
   */
  private static String placeOf(final String sentence) {
    final var matcher = Pattern.compile("^(\\S+) (is|was refused,) ").matcher(sentence);
    return matcher.find() ? matcher.group(1) : null;
  }

  /**
   * What is false in the trace of {@code source}, or null: a field marked failed where {@code
   * check} accepts, none where it refuses, or a field marked filled whose value is not the one the
   * object {@code check} made holds there. The value is compared as the trace shows it; a place in
   * a set, whose order the trace and the object need not share, is not compared.
   */
  private static String traceWrong(final ClassLoader column, final MapModel m, final ObjV source) {
    if (source == null) return null;
    final var bridge = new Bridge(m.classes(), column, m.pkg());
    LawsFaults.stop();
    final var built = bridge.build(source, new Obj(m.source()));
    final Mapper<Object, Object> mapper;
    final Checked<Object> checked;
    try {
      @SuppressWarnings("unchecked")
      var found = (Mapper<Object, Object>) field(column, m.pkg(), "MAP");
      if (m.usesBean()) found = found.with(bridge.type("Labels").getConstructor().newInstance());
      mapper = found;
      checked = mapper.check(built);
    } catch (final Throwable e) {
      // What check throws, map.check judges.
      return null;
    }
    final String text;
    try {
      text = mapper.trace(built).toString();
    } catch (final Throwable e) {
      return "threw " + describe(e);
    }
    final var lines = text.lines().toList();
    var header = -1;
    for (var i = 0; i < lines.size(); i++) if (lines.get(i).startsWith("  FIELD ")) header = i;
    if (header < 0) return "no table:\n" + text;
    final var valueAt = lines.get(header).indexOf("VALUE");
    final var fromAt = lines.get(header).indexOf("COMES FROM");
    var failed = false;
    for (final var line : lines.subList(header + 1, lines.size())) {
      if (line.startsWith("✗")) failed = true;
      if (!line.startsWith("✓") || line.length() <= valueAt) continue;
      final var path = line.substring(2, valueAt).trim();
      final var shown = line.substring(valueAt, Math.min(fromAt, line.length())).trim();
      if (!(checked instanceof Checked.Accepted<Object>(var made))) continue;
      final var at = at(made, path);
      // Only a value whose text is its content is compared: an object's may name its identity.
      final var plain =
        at == null ||
        at instanceof CharSequence ||
        at instanceof Number ||
        at instanceof Boolean ||
        at instanceof Character ||
        at instanceof Enum<?>;
      if (at == UNREAD || !plain) continue;
      if (!Checks.shown(at).equals(shown)) return (
        path + " shows " + shown + " but holds " + Checks.shown(at) + ":\n" + text
      );
    }
    if (checked instanceof Checked.Accepted<Object> && failed) return "a field failed where check accepts:\n" + text;
    if (checked instanceof Checked.Refused<Object> && !failed) return "no field failed where check refuses:\n" + text;
    // A value check refuses is marked failed where the trace shows its place.
    if (checked instanceof Checked.Refused<Object>(var problems)) {
      for (final var problem : problems) {
        if (problem.field() == null) continue;
        final var place = m.source() + "." + problem.field();
        var shown = false;
        var marked = false;
        for (final var line : lines.subList(header + 1, lines.size())) {
          if (line.length() <= fromAt) continue;
          final var from = line.substring(fromAt);
          final var at =
            from.startsWith(place) &&
            (from.length() == place.length() || " ,:".indexOf(from.charAt(place.length())) >= 0);
          shown |= at;
          marked |= at && line.startsWith("✗");
        }
        if (shown && !marked) return problem + " is refused, and its place is not marked failed:\n" + text;
      }
    }
    return null;
  }

  /** A place {@link #at} does not read: one in a set, or one it cannot reach. */
  private static final Object UNREAD = new Object();

  /**
   * What {@code object} holds at {@code path}, as {@code lines[0].sku}: each property by its
   * accessor, each position of a list or a map by its index or key, an {@code Optional} stepped
   * through by its value, and held as it is at the end; {@link #UNREAD} for a place in a set, or
   * one it cannot reach.
   */
  private static Object at(final Object object, final String path) {
    Object at = object;
    final var parts = Pattern.compile("\\.|(?=\\[)").split(path);
    for (final var part : parts) {
      if (part.isEmpty()) continue;
      if (at instanceof Optional<?> optional) at = optional.orElse(null);
      if (at == null) return UNREAD;
      if (part.startsWith("[")) {
        final var position = part.substring(1, part.length() - 1);
        switch (at) {
          case List<?> list -> {
            final var index = Integer.parseInt(position);
            if (index >= list.size()) return UNREAD;
            at = list.get(index);
          }
          case Map<?, ?> map -> {
            Object found = UNREAD;
            for (final var entry : map.entrySet())
              if (String.valueOf(entry.getKey()).equals(position)) found = entry.getValue();
            if (found == UNREAD) return UNREAD;
            at = found;
          }
          default -> {
            return UNREAD;
          }
        }
        continue;
      }
      at = property(at, part);
      if (at == UNREAD) return UNREAD;
    }
    return at;
  }

  /** The property {@code name} of {@code owner}, by its accessor, or {@link #UNREAD}. */
  private static Object property(final Object owner, final String name) {
    final var cap = Character.toUpperCase(name.charAt(0)) + name.substring(1);
    for (final var method : List.of(name, "get" + cap, "is" + cap)) {
      try {
        final var accessor = owner.getClass().getMethod(method);
        accessor.setAccessible(true);
        return accessor.invoke(owner);
      } catch (final ReflectiveOperationException | RuntimeException e) {
        // The next form of the accessor, or none.
      }
    }
    return UNREAD;
  }

  /**
   * Whether {@code checked}, what {@code check} gave, is what {@code mapped}, what {@code map}
   * gave, says it must be: the same object, the same failure, or a refusal whose first problem is
   * the value {@code map} refused.
   */
  private static boolean checkAgrees(final Run mapped, final String checked, final Map<String, String> readFrom) {
    if (!mapped.refused()) return checked.equals(mapped.result());
    if (checked.equals(mapped.result())) return true;
    if (!checked.startsWith("?")) return false;
    final var first = checked.substring(1);
    final var caught = mapped.caught();
    if (caught instanceof RefusedValueException refused) return first.equals(refused.problems().getFirst().toString());
    final var message = caught == null ? null : caught.getMessage();
    if (!(caught instanceof IllegalArgumentException) || message == null) return false;
    final var sentField = placeOf(first);
    if (sentField == null) return false;
    final var field = sentField.replaceAll("\\[[^]]*]", "");
    // map names the target property it fills and check the source property a word reads it from,
    // where the two differ.
    final var line = message.lines().findFirst().orElse("");
    final var made = line.indexOf(" could not make ");
    final var at = made < 0 ? -1 : line.indexOf(": ", made);
    final var named =
      at >= 0
        ? // map names the place it refused after what it could not make, the reason after it.
          Objects.requireNonNullElse(placeOf(line.substring(at + 2)), "")
        : !message.startsWith("'")
          ? // A null refused for a primitive names its place before its reason.
            Objects.requireNonNullElse(placeOf(message), "")
          : // A refusal of text names the property holding it, and the position of an element
            // after
            // it.
            message.substring(1, message.indexOf('\'', 1));
    if (named.isEmpty()) return false;
    final var target = named.replaceAll("\\[[^]]*]", "");
    final var last = target.substring(target.lastIndexOf('.') + 1);
    final var source = readFrom.get(last);
    return (
      names(field, target) ||
      (source != null && names(field, target.substring(0, target.length() - last.length()) + source))
    );
  }

  /**
   * {@code result} with the chain a refused value is led by taken out: inside a native image the
   * runtime path names a chain by its words, as {@code map(S.class).to(T.class)}, where the
   * generated code names it by its field.
   */
  private static String unled(final String result) {
    return result.replaceAll(
      "[\\w$.]+(?:\\([\\w$.]+\\.class\\)\\.to\\([\\w$.]+\\.class\\))? could not (make|change) ",
      "could not $1 "
    );
  }

  /** Whether {@code field}, positions taken out, is {@code property} or ends in it at a dot. */
  private static boolean names(final String field, final String property) {
    return field.equals(property) || field.endsWith("." + property);
  }

  /**
   * The source property each target property a word fills reads from, where it has another name.
   */
  private static Map<String, String> readFrom(final MapModel m) {
    final var read = new HashMap<String, String>();
    for (final var word : m.words()) {
      switch (word) {
        case Rename rename -> read.put(rename.target(), rename.source());
        case Step step -> read.put(step.target(), step.source());
        case Named named -> read.put(named.target(), named.source());
        case Kinds kinds -> read.put(kinds.target(), kinds.source());
        default -> {
        }
      }
    }
    return read;
  }

  private void checkMap(
    final long seed,
    final MapModel m,
    final String source,
    final Columns columns,
    final String refusedAtCompile,
    final LawsGenerator invent
  ) {
    if (refusedAtCompile != null) {
      final var rt = runMap(columns.runtime(), m, invent.mapValue(m), 0);
      final var detail =
        "the processor refuses:\n  " + refusedAtCompile + "\nthe runtime path gives:\n  " + rt.result();
      if (!sameRefusal(refusedAtCompile, rt.result())) find("map.processor", seed, m.pkg(), source, detail);
      else find("map.rule", seed, m.pkg(), source, "both paths refuse a model the rules accept:\n" + detail);
      return;
    }
    for (final var column : List.of(columns.runtime(), columns.generated())) {
      final var nil = runMap(column, m, null, 0);
      if (!nil.result().equals("null")) find("map.null", seed, m.pkg(), source, "map(null) gives " + nil.result());
    }
    for (var v = 0; v < values; v++) {
      final var value = invent.mapValue(m);
      final Predicate<ObjV> broken = x -> !mapLawsHold(seed, m, source, columns, x, false);
      if (broken.test(value)) mapLawsHold(seed, m, source, columns, shrink(value, broken), true);
    }
  }

  /**
   * Whether every law of map holds for {@code value}; where {@code report}, each broken one is a
   * find.
   */
  private boolean mapLawsHold(
    final long seed,
    final MapModel m,
    final String source,
    final Columns columns,
    final ObjV value,
    final boolean report
  ) {
    String expected;
    String place = null;
    try {
      expected = LawsValues.show(LawsInterpreter.map(m, value));
    } catch (final Refused e) {
      expected = "!refused: " + e.getMessage();
      place = e.place();
    }
    final var rt = runMap(columns.runtime(), m, value, 0);
    final var gen = runMap(columns.generated(), m, value, 0);
    final var shown =
      "value: " +
      LawsValues.show(value) +
      "\n" +
      javaOf(m.classes(), value, new Obj(m.source())) +
      "\nexpected:  " +
      expected +
      "\nruntime:   " +
      rt.result() +
      "\ngenerated: " +
      gen.result();
    var holds = true;
    for (final var run : List.of(rt, gen)) {
      final var agrees = expected.startsWith("!") ? run.refused() : run.result().equals(expected);
      if (!agrees) holds &= fail(report, "map.rule", seed, m.pkg(), source, shown);
      if (!run.before().equals(run.after())) holds &= fail(
        report,
        "map.source",
        seed,
        m.pkg(),
        source,
        shown + "\nsource before: " + run.before() + "\nsource after:  " + run.after()
      );
    }
    final var readFrom = readFrom(m);
    for (final var run : List.of(rt, gen)) {
      final var checked = runCheck(run == rt ? columns.runtime() : columns.generated(), m, value);
      if (!checkAgrees(run, checked, readFrom)) holds &= fail(
        report,
        "map.check",
        seed,
        m.pkg(),
        source,
        shown + "\n" + (run == rt ? "runtime" : "generated") + " check: " + checked
      );
    }
    if (place != null) for (final var run : List.of(rt, gen)) {
      final var fields = checkFields(run == rt ? columns.runtime() : columns.generated(), m, value);
      final var named = refusedPlace(run.result());
      if (fields == null || !fields.contains(place) || named == null || !fields.contains(named)) holds &= fail(
        report,
        "map.place",
        seed,
        m.pkg(),
        source,
        shown +
          "\nsent at:   " +
          place +
          "\n" +
          (run == rt ? "runtime" : "generated") +
          " map names " +
          named +
          ", check names " +
          fields
      );
    }
    for (final var column : List.of(columns.runtime(), columns.generated())) {
      final var wrong = traceWrong(column, m, value);
      if (wrong != null) holds &= fail(
        report,
        "map.trace",
        seed,
        m.pkg(),
        source,
        shown + "\n" + (column == columns.runtime() ? "runtime" : "generated") + " trace: " + wrong
      );
    }
    if (!unled(rt.result()).equals(unled(gen.result()))) {
      // Two refusals of one value naming different properties break a law of their own.
      final var law = rt.refused() && gen.refused() && expected.startsWith("!") ? "map.paths.first" : "map.paths";
      holds &= fail(report, law, seed, m.pkg(), source, shown);
    }
    for (final var column : List.of(columns.runtime(), columns.generated())) {
      final var first = column == columns.runtime() ? rt : gen;
      final var again = runMap(column, m, value, 0);
      if (!again.result().equals(first.result())) holds &= fail(
        report,
        "map.twice",
        seed,
        m.pkg(),
        source,
        shown + "\nagain: " + again.result()
      );
      for (final var n : positions(first.calls())) {
        final var faulted = runMap(column, m, value, n);
        final var thrown = faulted.fault();
        if (thrown == null) continue;
        final var asItself = !(thrown.kind.equals("step") || thrown.kind.equals("bean")) || faulted.caught() == thrown;
        final var after = runMap(column, m, value, 0);
        if (!faulted.refused() || !asItself || !after.result().equals(first.result())) {
          holds &= fail(
            report,
            "map.fault",
            seed,
            m.pkg(),
            source,
            shown +
              "\n" +
              (column == columns.runtime() ? "runtime" : "generated") +
              ", " +
              thrown.getMessage() +
              " (call " +
              n +
              "): gives " +
              faulted.result() +
              ", then " +
              after.result()
          );
        }
      }
    }
    return holds;
  }

  // ---- apply ------------------------------------------------------------------------------

  /** What one run of an updater gave. */
  private record Applied(
    String result,
    String before,
    String after,
    List<String> order,
    LawsFaults.Fault fault,
    int calls,
    String identity
  ) {
    boolean refused() {
      return result.startsWith("!");
    }
  }

  private static Applied runApply(
    final ClassLoader column,
    final ApplyModel m,
    final ObjV held,
    final ObjV sent,
    final boolean replace,
    final int fault,
    final boolean twice
  ) {
    final var bridge = new Bridge(m.classes(), column, m.pkg());
    final var heldTy = new Obj(m.held());
    LawsFaults.stop();
    final var h = bridge.build(held, heldTy);
    final var s = bridge.build(sent, new Obj(m.sent()));
    final var before = LawsValues.show(bridge.read(h, heldTy));
    final var parts = parts(bridge, m.cls(m.held()), h);
    // A view of the lines is a new instance at each read; the list behind it is not in sight.
    if (m.linesView()) parts.remove(m.lines());
    // A default is a new object, given where nothing is sent.
    for (final var defaulted : m.defaulted()) parts.remove(defaulted);
    String result;
    var identity = "";
    try {
      @SuppressWarnings("unchecked")
      var updater = (Updater<Object, Object>) field(column, m.pkg(), "U");
      if (m.bean() != null) updater = updater.with(bridge.type("Notes").getConstructor().newInstance());
      LawsFaults.start(fault);
      var back = replace ? updater.replace(h, s) : updater.update(h, s);
      if (twice) back = updater.update(h, s);
      LawsFaults.stop();
      result = (back == h ? "" : "A COPY: ") + LawsValues.show(bridge.read(h, heldTy));
      final var now = parts(bridge, m.cls(m.held()), h);
      for (final var e : parts.entrySet()) {
        final var was = e.getValue();
        final var is = now.get(e.getKey());
        if (is != null && is != was) identity += e.getKey() + " is a new " + is.getClass().getSimpleName() + "; ";
      }
    } catch (final Throwable e) {
      LawsFaults.stop();
      result = "!" + describe(e);
    }
    final var after = LawsValues.show(bridge.read(h, heldTy));
    return new Applied(result, before, after, LawsFaults.order(), LawsFaults.thrown(), LawsFaults.calls(), identity);
  }

  /**
   * The containers and nested objects {@code h} holds, by property, to tell whether they are kept.
   */
  private static Map<String, Object> parts(final Bridge bridge, final Cls cls, final Object h) {
    final var parts = new LinkedHashMap<String, Object>();
    for (final var p : cls.props()) {
      if (p.ty() instanceof Scalar) continue;
      final var v = bridge.get(h, cls, p.name());
      if (v != null) parts.put(p.name(), v);
    }
    return parts;
  }

  private void checkApply(
    final long seed,
    final ApplyModel m,
    final String source,
    final Columns columns,
    final String refusedAtCompile,
    final LawsGenerator invent
  ) {
    if (m.refusedTwin()) {
      // A renamed object whose twin by name is refused is refused too, on both paths alike.
      final var held = invent.heldValue(m);
      final var rt = runApply(columns.runtime(), m, held, LawsGenerator.nothing(m), false, 0, false);
      if (refusedAtCompile == null || !sameRefusal(refusedAtCompile, rt.result())) find(
        "apply.rule",
        seed,
        m.pkg(),
        source,
        "a renamed object whose twin by name is refused is not refused alike:\n  processor: " +
          refusedAtCompile +
          "\n  runtime path: " +
          rt.result()
      );
      return;
    }
    if (refusedAtCompile != null) {
      final var held = invent.heldValue(m);
      final var rt = runApply(columns.runtime(), m, held, LawsGenerator.nothing(m), false, 0, false);
      final var detail =
        "the processor refuses:\n  " + refusedAtCompile + "\nthe runtime path gives:\n  " + rt.result();
      if (!sameRefusal(refusedAtCompile, rt.result())) find("apply.processor", seed, m.pkg(), source, detail);
      else find("apply.rule", seed, m.pkg(), source, "both paths refuse a model the rules accept:\n" + detail);
      return;
    }
    for (var v = 0; v < values; v++) {
      final var held = invent.heldValue(m);
      final var nothing = runApply(columns.runtime(), m, held, LawsGenerator.nothing(m), false, 0, false);
      final var nothingGen = runApply(columns.generated(), m, held, LawsGenerator.nothing(m), false, 0, false);
      for (final var run : List.of(nothing, nothingGen)) {
        if (!run.result().equals(run.before())) find(
          "apply.nothing",
          seed,
          m.pkg(),
          source,
          "held: " + run.before() + "\nafter update(held, nothing): " + run.result()
        );
      }
      final var sent = invent.sentValue(m, held);
      for (final var replace : List.of(false, true)) {
        final Predicate<ObjV> broken = x -> !applyLawsHold(seed, m, source, columns, held, x, replace, false);
        if (broken.test(sent)) applyLawsHold(seed, m, source, columns, held, shrink(sent, broken), replace, true);
      }
    }
  }

  private boolean applyLawsHold(
    final long seed,
    final ApplyModel m,
    final String source,
    final Columns columns,
    final ObjV held,
    final ObjV sent,
    final boolean replace,
    final boolean report
  ) {
    String expected;
    try {
      expected = LawsValues.show(LawsInterpreter.apply(m, held, sent, replace));
    } catch (final Refused e) {
      expected = "!refused: " + e.getMessage();
    }
    final var op = replace ? "replace" : "update";
    final var rt = runApply(columns.runtime(), m, held, sent, replace, 0, false);
    final var gen = runApply(columns.generated(), m, held, sent, replace, 0, false);
    final var shown =
      op +
      "\nheld: " +
      LawsValues.show(held) +
      "\nsent: " +
      LawsValues.show(sent) +
      "\n" +
      javaOf(m.classes(), held, new Obj(m.held())) +
      "\n" +
      javaOf(m.classes(), sent, new Obj(m.sent())) +
      "\nexpected:  " +
      expected +
      "\nruntime:   " +
      rt.result() +
      "\ngenerated: " +
      gen.result();
    var holds = true;
    for (final var run : List.of(rt, gen)) {
      final var agrees = expected.startsWith("!") ? run.refused() : run.result().equals(expected);
      if (!agrees) holds &= fail(report, "apply.rule", seed, m.pkg(), source, shown);
      if (run.result().startsWith("A COPY")) holds &= fail(report, "apply.same", seed, m.pkg(), source, shown);
      if (run.refused() && !run.before().equals(run.after())) {
        holds &= fail(report, "apply.atomic", seed, m.pkg(), source, shown + "\nleft: " + run.after());
      }
      if (!run.identity().isEmpty()) holds &= fail(
        report,
        "apply.identity",
        seed,
        m.pkg(),
        source,
        shown + "\n" + run.identity()
      );
    }
    if (!unled(rt.result()).equals(unled(gen.result())) || (!rt.refused() && !rt.order().equals(gen.order()))) {
      holds &= fail(
        report,
        "apply.paths",
        seed,
        m.pkg(),
        source,
        shown + "\nruntime order:   " + rt.order() + "\ngenerated order: " + gen.order()
      );
    }
    final var keyless = sent.props
      .values()
      .stream()
      .anyMatch(
        v ->
          v instanceof List<?> l &&
          l.stream().anyMatch(e -> e instanceof ObjV o && o.cls.equals("LnX") && o.get("id") == null)
      );
    for (final var column : List.of(columns.runtime(), columns.generated())) {
      final var first = column == columns.runtime() ? rt : gen;
      if (!replace && !first.refused() && !keyless) {
        final var twice = runApply(column, m, held, sent, false, 0, true);
        if (!twice.result().equals(first.result())) holds &= fail(
          report,
          "apply.twice",
          seed,
          m.pkg(),
          source,
          shown + "\ntwice: " + twice.result()
        );
      }
      for (final var n : positions(first.calls())) {
        final var faulted = runApply(column, m, held, sent, replace, n, false);
        final var thrown = faulted.fault();
        if (thrown == null) continue;
        final var unchanged = thrown.kind.equals("set") || faulted.after().equals(faulted.before());
        if (!faulted.refused() || !unchanged) {
          holds &= fail(
            report,
            "apply.fault",
            seed,
            m.pkg(),
            source,
            shown +
              "\n" +
              (column == columns.runtime() ? "runtime" : "generated") +
              ", " +
              thrown.getMessage() +
              " (call " +
              n +
              "): gives " +
              faulted.result() +
              "\nleft: " +
              faulted.after()
          );
        }
      }
    }
    return holds;
  }

  /**
   * Whether the runtime path's {@code result} is the refusal the processor reported, words and all.
   * On the accessor substrate a native image uses, the runtime path cannot read the field holding a
   * chain and names the chain by its words where the processor names its field, so there the chains
   * a refusal is led by are left out of both.
   */
  private static boolean sameRefusal(final String atCompile, final String result) {
    final var words = atCompile.replaceAll("\\s+", " ").trim();
    final var given = result.replaceAll("\\s+", " ").trim();
    if (ChainColumn.IMAGE) {
      return ChainColumn.unled(given).equals(ChainColumn.unled("!IllegalStateException: " + words));
    }
    return given.equals("!IllegalStateException: " + words);
  }

  // ---- finds, shrinking and Java ----------------------------------------------------------

  private boolean fail(
    final boolean report,
    final String law,
    final long seed,
    final String pkg,
    final String source,
    final String detail
  ) {
    if (report) find(law, seed, pkg, source, detail);
    return false;
  }

  private void find(final String law, final long seed, final String pkg, final String source, final String detail) {
    if (seen.add(law + " " + pkg)) finds.add(new Find(law, seed, pkg, detail, source));
  }

  /** Up to three calls to fail at, spread over the {@code calls} a clean run made. */
  private static List<Integer> positions(final int calls) {
    if (calls == 0) return List.of();
    final var out = new ArrayList<Integer>();
    for (final var n : List.of(1, (calls + 1) / 2, calls)) if (!out.contains(n)) out.add(n);
    return out;
  }

  /**
   * The smallest value found that still breaks a law: properties set to null, elements left out.
   */
  static ObjV shrink(final ObjV value, final Predicate<ObjV> broken) {
    var smallest = value;
    var tries = 0;
    var progress = true;
    while (progress && tries < 80) {
      progress = false;
      for (final var candidate : smaller(smallest)) {
        if (++tries > 80) break;
        if (broken.test(candidate)) {
          smallest = candidate;
          progress = true;
          break;
        }
      }
    }
    return smallest;
  }

  /** Each value one step smaller than {@code value}. */
  private static List<ObjV> smaller(final ObjV value) {
    final var out = new ArrayList<ObjV>();
    for (final var key : value.props.keySet()) {
      final var v = value.get(key);
      if (v == null) continue;
      // A number becomes 0 rather than null, which a primitive cannot hold.
      final var nulled = (ObjV) LawsValues.copy(value);
      nulled.put(key, v instanceof Integer ? (Object) 0 : null);
      if (v.equals(0)) continue;
      out.add(nulled);
      if (v instanceof List<?> l) {
        for (var i = 0; i < l.size(); i++) {
          final var fewer = (ObjV) LawsValues.copy(value);
          ((List<?>) fewer.get(key)).remove(i);
          out.add(fewer);
        }
      }
      if (v instanceof Map<?, ?> mp) {
        for (final var k : mp.keySet()) {
          final var fewer = (ObjV) LawsValues.copy(value);
          ((Map<?, ?>) fewer.get(key)).remove(k);
          out.add(fewer);
        }
      }
    }
    return out;
  }

  /** Java statements building {@code value}, the last naming it {@code value}. */
  static String javaOf(final Map<String, Cls> classes, final Object value, final Ty ty) {
    final var lines = new ArrayList<String>();
    final var name = new JavaOf(classes, lines).of(value, ty);
    return String.join("\n", lines) + (lines.isEmpty() ? "" : "\n") + "var value = " + name + ";";
  }

  private static final class JavaOf {

    private final Map<String, Cls> classes;
    private final List<String> lines;
    private final IdentityHashMap<Object, String> named = new IdentityHashMap<>();

    JavaOf(final Map<String, Cls> classes, final List<String> lines) {
      this.classes = classes;
      this.lines = lines;
    }

    String of(final Object v, final Ty ty) {
      if (v == null) return "null";
      return switch (ty) {
        case Scalar s -> switch (v) {
          case String t -> "\"" + t + "\"";
          case Long l -> l + "L";
          case EnumV e -> s.java + "." + e.name();
          default -> v.toString();
        };
        case Obj o -> object((ObjV) v, classes.getOrDefault(o.cls(), classes.get(((ObjV) v).cls)));
        case ListOf l -> "new ArrayList<>(Arrays.asList(" + all((List<?>) v, l.element()) + "))";
        case SetOf s -> "new LinkedHashSet<>(Arrays.asList(" + all(((SetV) v).elements(), s.element()) + "))";
        case MapOf mp -> {
          final var name = "m" + lines.size();
          lines.add("var " + name + " = new LinkedHashMap<String, " + LawsModel.boxed(mp.value()) + ">();");
          for (final var e : ((Map<?, ?>) v).entrySet())
            lines.add(name + ".put(\"" + e.getKey() + "\", " + of(e.getValue(), mp.value()) + ");");
          yield name;
        }
        case Opt op -> ((Optional<?>) v).map(x -> "Optional.of(" + of(x, op.element()) + ")").orElse(
          "Optional.empty()"
        );
      };
    }

    private String all(final List<?> values, final Ty element) {
      final var out = new ArrayList<String>();
      for (final var e : values) out.add(of(e, element));
      return String.join(", ", out);
    }

    private String object(final ObjV v, final Cls cls) {
      final var done = named.get(v);
      if (done != null) return done;
      final var name = cls.name().toLowerCase(Locale.ROOT) + lines.size();
      if (cls.record()) {
        final var args = new ArrayList<String>();
        for (final var p : cls.props()) args.add(of(v.get(p.name()), p.ty()));
        lines.add("var " + name + " = new " + cls.name() + "(" + String.join(", ", args) + ");");
        named.put(v, name);
        return name;
      }
      lines.add("var " + name + " = new " + cls.name() + "();");
      named.put(v, name);
      for (final var p : cls.props())
        lines.add(name + ".set" + LawsModel.cap(p.name()) + "(" + of(v.get(p.name()), p.ty()) + ");");
      return name;
    }
  }

  private static Object field(final ClassLoader column, final String pkg, final String field) {
    try {
      return Class.forName(pkg + "." + LawsModel.mappers(pkg), true, column).getField(field).get(null);
    } catch (final ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  /**
   * An exception as a find shows it: its class and message, and the cause a reflective call wraps.
   */
  private static String describe(final Throwable e) {
    var t = e;
    while (t instanceof ExceptionInInitializerError && t.getCause() != null) t = t.getCause();
    return t.getClass().getSimpleName() + ": " + t.getMessage();
  }
}
