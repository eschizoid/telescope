package io.github.eschizoid.telescope.codegen;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.tools.JavaFileObject;

/**
 * A compilation of older-form declarations written again as {@code map(...).to(...)} chains.
 *
 * <p>The older form declares a pair with {@code @Bridge} on its source class, or as a
 * {@code @Bridge} field initialised by {@code Telescope.mapper} or {@code Telescope.mapperForward}
 * with rows. Each such field becomes a field of the same name holding a chain, in the same class,
 * so a row of another field naming it still compiles; a class-form {@code @Bridge} loses its
 * annotation, and the root pair's becomes a field of a class of its own. Rows become words:
 *
 * <ul>
 *   <li>{@code to(a, b)} is {@code set(b).from(a)}, a path in {@code a} its steps, and a converter
 *       one more step: a method reference as it is, a class as its {@code forward} method;
 *   <li>{@code compute(t, f)} is {@code set(t).from(f)}, and {@code service(...)} in it {@code
 *       fromService};
 *   <li>{@code constant(t, v)} is {@code set(t).to(v)}, {@code toOrElse} adds {@code orElse};
 *   <li>{@code via(a, b, M)} is {@code set(b).from(a, M)}, or {@code each(b, M)} on a collection;
 *   <li>{@code drop} and {@code cases} say nothing a chain needs said.
 * </ul>
 *
 * <p>A row with no word makes the compilation one the chain cannot say, with the reason and its
 * kind.
 */
final class ChainForm {

  /** Why a compilation cannot be said as a chain. */
  enum Kind {
    /** The older form has a feature the chain has no word for, by design. */
    OLDER_ONLY,
    /** The chain lacks a word it should have. */
    GAP,
    /** The chain refuses what the older form accepted, as its decision says it should. */
    RIGHT_REFUSAL,
  }

  record Unsayable(Kind kind, String reason) {
    @Override
    public String toString() {
      return kind + ": " + reason;
    }
  }

  /**
   * The chain form: its sources, the binary name of the class holding the root pair's chain and
   * that field's name, or why it cannot be said.
   */
  record Said(List<JavaFileObject> sources, String holder, String field, Unsayable unsayable) {
    boolean said() {
      return unsayable == null;
    }

    /**
     * The sources with {@code declaration}, a mapper written as {@code Mapper<A, B> NAME =
     * map(...)...}, declared in the class of the chain {@code holderField} names, as {@code X.F},
     * right before that chain.
     */
    Said declare(final String holderField, final String declaration) {
      final var dot = holderField.lastIndexOf('.');
      final var marker = "/*chain:" + holderField.substring(0, dot) + "." + holderField.substring(dot + 1) + "*/";
      final var declared =
        "public static final io.github.eschizoid.telescope.conversion." +
        declaration.replaceFirst(" = map\\(", " = io.github.eschizoid.telescope.Telescope.map(") +
        ";\n  ";
      final var out = new ArrayList<JavaFileObject>();
      var changed = false;
      for (final var source : sources) {
        final var code = text(source);
        final var at = code.indexOf(marker);
        final var start = at < 0 ? -1 : code.lastIndexOf("public static final", at);
        if (start < 0) {
          out.add(source);
          continue;
        }
        out.add(
          ProcessorHarness.source(binaryName(source), code.substring(0, start) + declared + code.substring(start))
        );
        changed = true;
      }
      return changed ? new Said(out, holder, field(), null) : null;
    }

    /**
     * Whether the chain {@code holderField} names, as {@code X.F}, holds a word beginning {@code
     * set}, as {@code set(T::p)}, already.
     */
    boolean writes(final String holderField, final String set) {
      final var dot = holderField.lastIndexOf('.');
      final var owner = holderField.substring(0, dot);
      final var declared = "> " + holderField.substring(dot + 1) + " = ";
      for (final var source : sources) {
        final var name = binaryName(source);
        final var code = text(source);
        final var at = code.indexOf(declared);
        if (at < 0 || !name.substring(name.lastIndexOf('.') + 1).equals(owner)) continue;
        return code.substring(at, code.indexOf(";\n", at)).contains(set);
      }
      return false;
    }

    /**
     * The sources with the field {@code moved} of the class {@code owner} declared right before its
     * field {@code before}, or null where the class does not declare both.
     */
    Said moveBefore(final String owner, final String moved, final String before) {
      final var out = new ArrayList<JavaFileObject>();
      var changed = false;
      for (final var source : sources) {
        final var code = text(source);
        final var name = binaryName(source);
        final var from = code.indexOf("> " + moved + " = ");
        if (!name.substring(name.lastIndexOf('.') + 1).equals(owner) || from < 0) {
          out.add(source);
          continue;
        }
        final var start = code.lastIndexOf("public static final", from);
        var end = code.indexOf(";\n", from) + 1;
        while (end < code.length() && Character.isWhitespace(code.charAt(end))) end++;
        final var declaration = code.substring(start, end);
        final var rest = code.substring(0, start) + code.substring(end);
        final var at = rest.indexOf("> " + before + " = ");
        if (at < 0) return null;
        final var to = rest.lastIndexOf("public static final", at);
        out.add(ProcessorHarness.source(name, rest.substring(0, to) + declaration + rest.substring(to)));
        changed = true;
      }
      return changed ? new Said(out, holder, field, null) : null;
    }

    /** The root chain as written, from its {@code map} to its last word. */
    String chain() {
      if (holder == null) return "";
      final var marker = "/*chain:" + holder.substring(holder.lastIndexOf('.') + 1) + "." + field + "*/";
      for (final var source : sources) {
        final var code = text(source);
        final var end = code.indexOf(marker);
        if (end < 0) continue;
        final var start = code.lastIndexOf(".Telescope.map(", end);
        return "map(" + code.substring(start + ".Telescope.map(".length(), end).replaceAll("\\s+", " ");
      }
      return "";
    }

    /**
     * The sources with {@code word} added to the chain {@code holderField} names, as {@code X.F}.
     */
    Said with(final String holderField, final String word) {
      final var dot = holderField.lastIndexOf('.');
      final var simple = holderField.substring(0, dot);
      final var name = holderField.substring(dot + 1);
      final var out = new ArrayList<JavaFileObject>();
      var changed = false;
      for (final var source : sources) {
        final var code = text(source);
        final var marker = "/*chain:" + simple + "." + name + "*/";
        if (code.contains(marker)) {
          out.add(ProcessorHarness.source(binaryName(source), code.replace(marker, word + marker)));
          changed = true;
        } else {
          out.add(source);
        }
      }
      return changed ? new Said(out, holder, field, null) : null;
    }
  }

  private static final Pattern CLASS_BRIDGE = Pattern.compile(
    "@(?:io\\.github\\.eschizoid\\.telescope\\.annotations\\.)?Bridge\\s*\\("
  );
  private static final Pattern DECLARATION = Pattern.compile(
    "^(?:\\s|@[\\w.]+(?:\\([^)]*\\))?|public|final|abstract|sealed|non-sealed|static|strictfp)*" +
      "(record|class|interface|enum)\\s+(\\w+)"
  );
  private static final Pattern FIELD = Pattern.compile(
    "@(?:io\\.github\\.eschizoid\\.telescope\\.annotations\\.)?Bridge\\s+" +
      "((?:(?:public|private|protected|static|final)\\s+)*)(?:[\\w.]+\\.)?(TwoWayMapper|Mapper)\\s*" +
      "<\\s*([\\w.]+(?:<[^>]*>)?)\\s*,\\s*([\\w.]+(?:<[^>]*>)?)\\s*>\\s+(\\w+)\\s*="
  );
  // The older form's types are gone, and its rows are no public type, so an import of one is left
  // out of the chain's source.
  private static final Pattern OLDER_IMPORT = Pattern.compile(
    "import\\s+(?:static\\s+)?io\\.github\\.eschizoid\\.telescope\\.(?:annotations\\.Bridges?|" +
      "conversion\\.TwoWayMapper|mapping\\.Mapping(?:\\.\\*)?)\\s*;\\s*"
  );
  private static final Pattern FACTORY = Pattern.compile(
    "^\\s*(?:io\\.github\\.eschizoid\\.telescope\\.)?Telescope\\s*\\.\\s*(\\w+)\\s*\\("
  );
  private static final Pattern MAPPING_QUALIFIER = Pattern.compile(
    "^(?:io\\.github\\.eschizoid\\.telescope\\.mapping\\.)?(?:Mapping\\.)?"
  );
  private static final Pattern TELESCOPE_PATH = Pattern.compile(
    "^(?:io\\.github\\.eschizoid\\.telescope\\.)?Telescope\\s*\\.\\s*(?:of|ofBean)\\s*\\([^)]*\\)((?:\\s*\\.\\s*field\\s*\\([^()]*\\))+)\\s*$"
  );
  private static final Pattern PATH_CALL = Pattern.compile(
    "^(?:io\\.github\\.eschizoid\\.telescope\\.)?(?:Telescope\\s*\\.\\s*)?(?:(?:io\\.github\\.eschizoid\\.telescope\\.mapping\\.)?Mapping\\s*\\.\\s*)?path\\s*\\("
  );
  private static final Pattern METHOD_REF = Pattern.compile("^[\\w.$]+(?:<[^>]*>)?\\s*::\\s*\\w+$");
  private static final Pattern CLASS_LITERAL = Pattern.compile("^([\\w.$]+)\\s*\\.\\s*class$");
  private static final Pattern LAMBDA = Pattern.compile("^\\(?\\s*[\\w\\s,]*\\)?\\s*->");
  private static final Pattern COLLECTION_TYPE = Pattern.compile(
    "^(?:java\\.util\\.)?(?:List|Set|Collection|ArrayList|LinkedList|LinkedHashSet|HashSet|SortedSet|NavigableSet|" +
      "TreeSet|Deque|ArrayDeque|Queue|Vector)\\s*<"
  );
  private static final Pattern MAP_TYPE = Pattern.compile(
    "^(?:java\\.util\\.)?(?:Map|HashMap|LinkedHashMap|SortedMap|NavigableMap|TreeMap)\\s*<"
  );

  private ChainForm() {}

  /**
   * {@code sources} written as chains, the root pair being {@code rootSource} to {@code
   * rootTarget}.
   */
  static Said of(final List<JavaFileObject> sources, final String rootSource, final String rootTarget) {
    final var codes = new LinkedHashMap<JavaFileObject, String>();
    for (final var source : sources) codes.put(source, text(source));
    final var all = String.join("\n", codes.values());
    for (final var older : List.of("Telescope.fromMap(")) {
      if (all.contains(older) || all.contains("telescope.Telescope." + older.substring(10))) {
        return unsayable(Kind.OLDER_ONLY, older.substring(10, older.length() - 1) + " has no chain form");
      }
    }
    final var out = new ArrayList<JavaFileObject>();
    String holder = null;
    String field = null;
    String rootClassForm = null;
    String pkg = "";
    for (final var e : codes.entrySet()) {
      var code = e.getValue();
      pkg = packageOf(code);
      // Class-form @Bridge annotations: the root pair's says the chain has no words; any other
      // pair converts by its names below the chain.
      final var annotated = annotatedIn(code);
      for (var i = annotated.size() - 1; i >= 0; i--) {
        final var a = annotated.get(i);
        String target = null;
        for (final var arg : arguments(a.arguments())) {
          final var eq = topLevelEquals(arg);
          final var key = eq < 0 ? "value" : arg.substring(0, eq).strip();
          final var value = eq < 0 ? arg.strip() : arg.substring(eq + 1).strip();
          switch (key) {
            case "value", "target" -> {
              final var m = CLASS_LITERAL.matcher(value);
              if (m.matches()) target = simple(m.group(1));
            }
            case "lenient", "source" -> {
              // lenient leaves an unfilled target at its default, which a chain refuses: the
              // outcome says so
            }
            default -> {
              return unsayable(Kind.OLDER_ONLY, "@Bridge(" + key + " = ...) has no word");
            }
          }
        }
        if (a.name().equals(rootSource) && rootTarget.equals(target)) rootClassForm = rootSource;
        code = code.substring(0, a.start()) + code.substring(a.argumentsEnd());
      }
      // Field-form @Bridge fields: each becomes a chain of the same name.
      final var fields = FIELD.matcher(code);
      final var rewritten = new StringBuilder();
      var last = 0;
      var any = false;
      while (fields.find()) {
        final var end = statementEnd(code, fields.end());
        if (end < 0) return unsayable(Kind.GAP, "a @Bridge field the translation cannot read");
        final var initializer = code.substring(fields.end(), end);
        final var s = fields.group(3);
        final var t = fields.group(4);
        final var name = fields.group(5);
        final var factory = FACTORY.matcher(initializer);
        if (!factory.find()) return unsayable(Kind.GAP, "a @Bridge field initialised otherwise than by a factory");
        if (!factory.group(1).equals("mapper") && !factory.group(1).equals("mapperForward")) {
          return unsayable(Kind.OLDER_ONLY, "Telescope." + factory.group(1) + " has no chain form");
        }
        final var close = closing(initializer, factory.end() - 1);
        if (close < 0 || !initializer.substring(close + 1).isBlank()) {
          return unsayable(Kind.OLDER_ONLY, "a mapper field whose factory call is followed by more calls");
        }
        final var args = arguments(initializer.substring(factory.end(), close));
        if (args.size() < 2) return unsayable(Kind.GAP, "a factory call the translation cannot read");
        final var holderSimple = enclosingType(code, fields.start());
        final var words = new StringBuilder();
        final var helpers = new ArrayList<String>();
        final var source = args.get(0).strip();
        final var target = args.get(1).strip();
        final var intoPaths = new ArrayList<PathRow>();
        for (final var row : args.subList(2, args.size())) {
          final var path = pathRow(row.strip());
          if (path != null) {
            if (path.unsayable() != null) return new Said(List.of(), null, null, path.unsayable());
            intoPaths.add(path);
            continue;
          }
          final var said = word(row.strip(), codes.values(), helpers);
          if (said.unsayable() != null) return new Said(List.of(), null, null, said.unsayable());
          words.append(said.word());
        }
        final var nested = nested(s, source, intoPaths, codes.values(), helpers);
        if (nested.unsayable() != null) return new Said(List.of(), null, null, nested.unsayable());
        words.append(nested.word());
        rewritten.append(code, last, fields.start());
        for (final var helper : helpers) rewritten.append(helper).append("\n  ");
        rewritten
          .append("public static final io.github.eschizoid.telescope.conversion.Mapper<")
          .append(s)
          .append(", ")
          .append(t)
          .append("> ")
          .append(name)
          .append(" = io.github.eschizoid.telescope.Telescope.map(")
          .append(source)
          .append(").to(")
          .append(target)
          .append(")")
          .append(words)
          .append("/*chain:")
          .append(holderSimple)
          .append('.')
          .append(name)
          .append("*/;");
        last = end + 1;
        any = true;
        if (simple(stripArguments(s)).equals(rootSource) && simple(stripArguments(t)).equals(rootTarget)) {
          holder = (pkg.isEmpty() ? "" : pkg + ".") + holderSimple;
          field = name;
        }
      }
      if (any) {
        rewritten.append(code.substring(last));
        code = rewritten.toString();
      }
      out.add(ProcessorHarness.source(binaryName(e.getKey()), OLDER_IMPORT.matcher(code).replaceAll("")));
    }
    if (holder == null && rootClassForm != null) {
      final var name = rootSource + "Chain";
      holder = (pkg.isEmpty() ? "" : pkg + ".") + name;
      field = "CHAIN";
      out.add(
        ProcessorHarness.source(
          holder,
          (pkg.isEmpty() ? "" : "package " + pkg + ";\n") +
            "@SuppressWarnings({\"rawtypes\", \"unchecked\"})\n" +
            "public final class " +
            name +
            " {\n  public static final io.github.eschizoid.telescope.conversion.Mapper<" +
            rootSource +
            ", " +
            rootTarget +
            "> CHAIN = io.github.eschizoid.telescope.Telescope.map(" +
            rootSource +
            ".class).to(" +
            rootTarget +
            ".class)/*chain:" +
            name +
            ".CHAIN*/;\n}\n"
        )
      );
    }
    if (holder == null) return unsayable(Kind.GAP, "no older-form declaration of the root pair was found");
    return new Said(out, holder, field, null);
  }

  private record Word(String word, Unsayable unsayable) {}

  private static Word said(final String word) {
    return new Word(word, null);
  }

  private static Word cannot(final Kind kind, final String reason) {
    return new Word(null, new Unsayable(kind, reason));
  }

  private static Said unsayable(final Kind kind, final String reason) {
    return new Said(List.of(), null, null, new Unsayable(kind, reason));
  }

  /** The words saying {@code row}, one row of a field {@code name} in {@code holder}. */
  private static Word word(final String row, final Collection<String> codes, final List<String> helpers) {
    var r = MAPPING_QUALIFIER.matcher(row).replaceFirst("");
    if (r.startsWith("<")) {
      final var close = angleClose(r, 0);
      if (close < 0) return cannot(Kind.GAP, "a row the translation cannot read: " + row);
      r = r.substring(close + 1).strip();
    }
    final var open = r.indexOf('(');
    if (open < 0 || !r.endsWith(")")) return cannot(Kind.GAP, "a row the translation cannot read: " + row);
    final var factory = r.substring(0, open).strip();
    final var close = closing(r, open);
    if (close != r.length() - 1) return cannot(Kind.GAP, "a row the translation cannot read: " + row);
    final var args = arguments(r.substring(open + 1, close)).stream().map(String::strip).toList();
    switch (factory) {
      case "to", "toOneWay" -> {
        if (args.size() < 2 || args.size() > 4) return cannot(Kind.GAP, "a to row of " + args.size() + " arguments");
        final var target = target(args.get(1));
        if (target.unsayable() != null) return target;
        final var steps = steps(args.get(0));
        if (steps.unsayable() != null) return steps;
        var from = steps.word();
        if (args.size() >= 3) {
          final var converter = converter(args.get(2), codes, helpers);
          if (converter.unsayable() != null) return converter;
          from = from + ", " + converter.word();
        }
        if (from.split(",").length > 5) return cannot(Kind.GAP, "more than five steps: " + row);
        return said("\n    .set(" + target.word() + ").from(" + from + ")");
      }
      case "toOrElse", "toOrElseGet" -> {
        if (args.size() != 3) {
          return cannot(Kind.OLDER_ONLY, factory + " with a predicate: no word says when a value counts as missing");
        }
        final var target = target(args.get(1));
        if (target.unsayable() != null) return target;
        final var steps = steps(args.get(0));
        if (steps.unsayable() != null) return steps;
        if (args.get(2).equals("null")) return cannot(Kind.RIGHT_REFUSAL, "orElse(null) is refused");
        return said("\n    .set(" + target.word() + ").from(" + steps.word() + ").orElse(" + args.get(2) + ")");
      }
      case "compute" -> {
        if (args.size() != 2) return cannot(Kind.GAP, "a compute row of " + args.size() + " arguments");
        final var target = target(args.get(0));
        if (target.unsayable() != null) return target;
        final var f = args.get(1);
        final var service = Pattern.compile("^(?:[\\w.]+\\.)?service\\s*\\((.*)\\)$").matcher(f);
        if (service.matches()) return said(
          "\n    .set(" + target.word() + ").fromService(" + service.group(1).strip() + ")"
        );
        if (METHOD_REF.matcher(f).matches() || LAMBDA.matcher(f).find()) {
          return said("\n    .set(" + target.word() + ").from(" + f + ")");
        }
        final var constant = Pattern.compile("^([\\w.$]+)\\.(\\w+)$").matcher(f);
        if (constant.matches()) {
          // A function a constant holds is a method of that constant, which a step may name; a
          // supplier takes no source, and a chain says a value made once with to(...).
          if (suppliesOnly(codes, simple(constant.group(1)), constant.group(2))) {
            return said("\n    .set(" + target.word() + ").from(s -> " + f + ".get())");
          }
          return said("\n    .set(" + target.word() + ").from(" + f + "::apply)");
        }
        return cannot(Kind.GAP, "a compute function given otherwise than as a method reference or a lambda: " + f);
      }
      case "constant" -> {
        if (args.size() != 2) return cannot(Kind.GAP, "a constant row of " + args.size() + " arguments");
        final var target = target(args.get(0));
        if (target.unsayable() != null) return target;
        if (args.get(1).equals("null")) {
          return cannot(Kind.GAP, "constant(t, null): set(t).to(null) is the word to come");
        }
        return said("\n    .set(" + target.word() + ").to(" + args.get(1) + ")");
      }
      case "via" -> {
        if (args.size() != 3) return cannot(Kind.OLDER_ONLY, "a via row of two converters, one per direction");
        final var target = target(args.get(1));
        if (target.unsayable() != null) return target;
        final var steps = steps(args.get(0));
        if (steps.unsayable() != null) return steps;
        final var mapper = args.get(2);
        final var type = propertyType(codes, target.word());
        final var many = type != null && COLLECTION_TYPE.matcher(type).find();
        final var keyed = type != null && MAP_TYPE.matcher(type).find();
        final var classLiteral = CLASS_LITERAL.matcher(mapper);
        if (classLiteral.matches()) {
          final var given = steps.word().contains(",") ? null : propertyType(codes, steps.word());
          final var fromMany =
            given != null &&
            (COLLECTION_TYPE.matcher(given).find() ||
              MAP_TYPE.matcher(given).find() ||
              given.startsWith("java.util.Optional"));
          final var optional = type != null && type.replaceAll("<.*", "").replaceAll(".*\\.", "").equals("Optional");
          if ((many || keyed || optional) && fromMany && !takesWhole(codes, simple(classLiteral.group(1)))) {
            var step = forwardOf(classLiteral.group(1), codes, helpers);
            final var method = step;
            // A source class used raw gives its container's elements as Object: each is cast to the
            // class the via class's method takes, as its author would cast it.
            final var parameter = forwardParameter(codes, simple(classLiteral.group(1)));
            if (rawGeneric(codes, steps.word()) && parameter != null) {
              step = "e -> e == null ? null : " + called(method, "(" + parameter + ") e");
            } else if (!optional) {
              step = "e -> e == null ? null : " + called(method, "e");
            }
            // An element of a wildcard with a bound has no type Java can name in a lambda inside
            // the chain's lambda, so its type is written, as the processor's note says to.
            final var bound = WILDCARD_ELEMENT.matcher(given);
            if (bound.matches() && step.startsWith("e -> ") && !MAP_TYPE.matcher(given).find()) {
              step = "(" + bound.group(1) + " e) -> " + step.substring("e -> ".length());
            }
            return said(
              "\n    .set(" +
                target.word() +
                ").from(s -> " +
                elementwise("s." + accessorOf(steps.word()) + "()", step, type) +
                ")"
            );
          }
          return said(
            "\n    .set(" +
              target.word() +
              ").from(" +
              steps.word() +
              ", " +
              forwardOf(classLiteral.group(1), codes, helpers) +
              ")"
          );
        }
        if (METHOD_REF.matcher(mapper).matches()) {
          return cannot(Kind.OLDER_ONLY, "a via row of a converter method: " + mapper);
        }
        if (many || keyed) {
          final var sourceName = propertyName(steps.word());
          final var targetName = propertyName(target.word());
          if (steps.word().contains(",") || !sourceName.equals(targetName)) {
            return cannot(
              Kind.GAP,
              "each reads the source collection of the target's name, and " + row + " renames it"
            );
          }
          return said("\n    .each(" + target.word() + ", " + mapper + ")");
        }
        if (steps.word().contains(",")) return cannot(Kind.GAP, "from(step, MAPPER) takes one step: " + row);
        return said("\n    .set(" + target.word() + ").from(" + steps.word() + ", " + mapper + ")");
      }
      case "drop", "cases" -> {
        return said("");
      }
      case "keep" -> {
        return cannot(Kind.OLDER_ONLY, "keep belongs to an edit mapper");
      }
      case "when" -> {
        return cannot(
          Kind.OLDER_ONLY,
          "when: a chain has no condition word; a method giving null and orElse say it, a different sentence"
        );
      }
      case "zip" -> {
        return cannot(Kind.OLDER_ONLY, "zip has no word");
      }
      case "backReference" -> {
        return cannot(Kind.OLDER_ONLY, "backReference has no word");
      }
      case "writeBean", "writeBeans", "nullSourceValues", "nullValues", "nullTargetValues" -> {
        return cannot(Kind.OLDER_ONLY, factory + ": a chain has no hint word; it builds each class the one way it can");
      }
      default -> {
        if (factory.startsWith("toFormatted")) return formatted(factory, args, row, codes, helpers);
        return cannot(Kind.OLDER_ONLY, factory + " has no word");
      }
    }
  }

  /** The type the {@code forward} of class {@code type} takes, the first declared, or null. */
  private static String forwardParameter(final Collection<String> codes, final String type) {
    for (final var code : codes) {
      final var declared = Pattern.compile("\\bclass\\s+" + Pattern.quote(type) + "\\b").matcher(code);
      if (!declared.find()) continue;
      final var forward = Pattern.compile("\\bforward\\s*\\(\\s*(?:final\\s+)?([\\w.$]+)\\s+\\w+\\s*\\)").matcher(
        code.substring(declared.end())
      );
      return forward.find() ? forward.group(1) : null;
    }
    return null;
  }

  /**
   * Whether the class the step {@code ref}, {@code Owner::accessor}, reads declares type
   * parameters.
   */
  private static boolean rawGeneric(final Collection<String> codes, final String ref) {
    final var owner = simple(ref.substring(0, ref.indexOf("::")).strip());
    for (final var code : codes) {
      if (Pattern.compile("\\b(?:class|record)\\s+" + Pattern.quote(owner) + "\\s*<").matcher(code).find()) return true;
    }
    return false;
  }

  /** The accessor a source side of one step names, as {@code name} or {@code getName}. */
  private static String accessorOf(final String step) {
    return step.substring(step.lastIndexOf("::") + 2).strip();
  }

  /** {@code step}, a method reference, called on {@code argument}. */
  private static String called(final String step, final String argument) {
    final var at = step.lastIndexOf("::");
    return step.substring(0, at) + "." + step.substring(at + 2) + "(" + argument + ")";
  }

  /** A container whose one type argument is a wildcard with a bound, the bound captured. */
  private static final Pattern WILDCARD_ELEMENT = Pattern.compile("[\\w.$]+<\\?\\s*extends\\s+([\\w.$]+)>");

  /**
   * The expression converting each element of the container {@code read} gives through {@code
   * step}, into the container the target property of type {@code type} holds, null where {@code
   * read} is null: a list, a set keeping its order or its sorting, an optional, or a map's values
   * under the same keys.
   */
  private static String elementwise(final String read, final String step, final String type) {
    final var raw = type.replaceAll("<.*", "").replaceAll(".*\\.", "");
    // The value of a map's entry, through the step, whether a method reference or a lambda over e.
    final var value = step.contains("->")
      ? step.substring(step.indexOf("->") + 2).strip().replaceAll("\\be\\b", "e.getValue()")
      : called(step, "e.getValue()");
    final String converted;
    switch (raw) {
      case "Optional" -> converted = read + ".map(" + step + ")";
      case "Map", "LinkedHashMap", "HashMap" -> converted =
        read +
        ".entrySet().stream().collect(java.util.stream.Collectors.toMap(java.util.Map.Entry::getKey, e -> " +
        value +
        ", (a, b) -> b, java.util.LinkedHashMap::new))";
      case "SortedMap", "NavigableMap", "TreeMap" -> converted =
        read +
        ".entrySet().stream().collect(java.util.stream.Collectors.toMap(java.util.Map.Entry::getKey, e -> " +
        value +
        ", (a, b) -> b, java.util.TreeMap::new))";
      case "Set", "LinkedHashSet" -> converted =
        read +
        ".stream().map(" +
        step +
        ").collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new))";
      case "SortedSet", "NavigableSet", "TreeSet" -> converted =
        read + ".stream().map(" + step + ").collect(java.util.stream.Collectors.toCollection(java.util.TreeSet::new))";
      case "HashSet", "ArrayList", "LinkedList", "ArrayDeque", "Vector" -> converted =
        read +
        ".stream().map(" +
        step +
        ").collect(java.util.stream.Collectors.toCollection(java.util." +
        raw +
        "::new))";
      case "Deque", "Queue" -> converted =
        read +
        ".stream().map(" +
        step +
        ").collect(java.util.stream.Collectors.toCollection(java.util.ArrayDeque::new))";
      default -> converted = read + ".stream().map(" + step + ").toList()";
    }
    return read + " == null ? null : " + converted;
  }

  /**
   * The words a formatted row stands for: a date or time formatted through a {@code
   * DateTimeFormatter} constant declared beside the chain, as a step, and parsed by a lambda
   * through it; a number formatted by a lambda through a {@code DecimalFormat} it makes for each
   * value, since one shared instance is not safe across threads. Parsing a number throws a checked
   * exception, which a lambda of one expression cannot catch.
   */
  private static Word formatted(
    final String factory,
    final List<String> args,
    final String row,
    final Collection<String> codes,
    final List<String> helpers
  ) {
    if (args.size() < 3) return cannot(Kind.GAP, factory + " of " + args.size() + " arguments");
    final var target = target(args.get(1));
    if (target.unsayable() != null) return target;
    final var steps = steps(args.get(0));
    if (steps.unsayable() != null) return steps;
    if (steps.word().contains(",")) return cannot(Kind.GAP, factory + " over a path: " + row);
    final var given = propertyType(codes, steps.word());
    final var held = propertyType(codes, target.word());
    if (given == null || held == null) return cannot(
      Kind.GAP,
      factory + " over properties the translation cannot type"
    );
    final var read = "s." + accessorOf(steps.word()) + "()";
    final var extra = args.size() > 3 ? args.get(3) : null;
    final var declaredType = extra == null ? "" : constantType(codes, extra);
    final var extraType = declaredType.isEmpty() && extra != null ? extra : declaredType;
    if (factory.startsWith("toFormattedNumber")) {
      if (simple(given.replaceAll("<.*", "")).equals("String")) {
        return cannot(
          Kind.GAP,
          factory +
            ": parsing a number by a pattern throws a checked ParseException, which a lambda of one" +
            " expression cannot catch"
        );
      }
      final var format =
        "new java.text.DecimalFormat(" +
        args.get(2) +
        (extraType.contains("Locale") ? ", java.text.DecimalFormatSymbols.getInstance(" + extra + ")" : "") +
        ").format(" +
        read +
        ")";
      final var primitive = Character.isLowerCase(given.charAt(0)) && !given.contains(".");
      return said(
        "\n    .set(" +
          target.word() +
          ").from(s -> " +
          (primitive ? format : read + " == null ? null : " + format) +
          ")"
      );
    }
    final var name = "FORMAT" + helpers.size();
    var formatter = "java.time.format.DateTimeFormatter.ofPattern(" + args.get(2) + ")";
    if (extraType.contains("Zone")) formatter += ".withZone(" + extra + ")";
    else if (extraType.contains("Locale")) formatter += ".withLocale(" + extra + ")";
    else if (extra != null) return cannot(
      Kind.GAP,
      factory + " with an argument the translation cannot type: " + extra
    );
    helpers.add("public static final java.time.format.DateTimeFormatter " + name + " = " + formatter + ";");
    if (simple(held.replaceAll("<.*", "")).equals("String")) {
      return said("\n    .set(" + target.word() + ").from(" + steps.word() + ", " + name + "::format)");
    }
    final var temporal = held.replaceAll("<.*", "");
    return said(
      "\n    .set(" +
        target.word() +
        ").from(s -> " +
        read +
        " == null ? null : " +
        name +
        ".parse(" +
        read +
        ", " +
        temporal +
        "::from))"
    );
  }

  /** The declared type of the constant {@code reference}, {@code Owner.FIELD}, or empty. */
  private static String constantType(final Collection<String> codes, final String reference) {
    final var dot = reference.lastIndexOf('.');
    if (dot < 0) return "";
    final var field = reference.substring(dot + 1);
    for (final var code : codes) {
      final var declared = Pattern.compile(
        "static\\s+final\\s+([\\w.$<>]+)\\s+" + Pattern.quote(field) + "\\s*="
      ).matcher(code);
      if (declared.find()) return declared.group(1);
    }
    return "";
  }

  /**
   * A {@code to} row writing through a path into the target: the target's steps and what {@code
   * from} reads, or why it cannot be said; null for a row of any other shape.
   */
  private record PathRow(List<String> into, String from, Unsayable unsayable) {}

  private static PathRow pathRow(final String row) {
    var r = MAPPING_QUALIFIER.matcher(row).replaceFirst("");
    if (r.startsWith("<")) r = r.substring(angleClose(r, 0) + 1).strip();
    final var open = r.indexOf('(');
    if (open < 0 || closing(r, open) != r.length() - 1) return null;
    final var factory = r.substring(0, open).strip();
    final var args = arguments(r.substring(open + 1, r.length() - 1)).stream().map(String::strip).toList();
    if (args.isEmpty()) return null;
    final String targetSide;
    switch (factory) {
      case "to", "toOneWay", "via", "toOrElse", "toOrElseGet" -> targetSide = args.size() > 1 ? args.get(1) : "";
      case "constant", "compute" -> targetSide = args.get(0);
      default -> {
        return null;
      }
    }
    if (!PATH_CALL.matcher(targetSide).find() && !TELESCOPE_PATH.matcher(targetSide).matches()) return null;
    if (!factory.equals("to") && !factory.equals("toOneWay")) {
      return new PathRow(null, null, new Unsayable(Kind.GAP, factory + " into a nested target path has no word"));
    }
    final var into = steps(targetSide);
    if (into.unsayable() != null) return new PathRow(null, null, into.unsayable());
    final var from = steps(args.get(0));
    if (from.unsayable() != null) return new PathRow(null, null, from.unsayable());
    var read = from.word();
    if (args.size() >= 3) {
      if (!METHOD_REF.matcher(args.get(2)).matches()) {
        return new PathRow(
          null,
          null,
          new Unsayable(Kind.GAP, "a converter into a nested target path: " + args.get(2))
        );
      }
      read = read + ", " + args.get(2);
    }
    return new PathRow(List.of(into.word().split("\\s*,\\s*")), read, null);
  }

  /**
   * The words writing {@code rows} into the target of a chain from {@code sourceType}: a row of one
   * step is {@code set(step).from(...)}, and the rows sharing a first step fill the object it holds
   * through a chain of the source to that object's class, declared before the chain as a helper and
   * named by {@code from(MAPPER)}, which makes a nested target of several source properties.
   */
  private static Word nested(
    final String sourceType,
    final String sourceClass,
    final List<PathRow> rows,
    final Collection<String> codes,
    final List<String> helpers
  ) {
    final var groups = new LinkedHashMap<String, List<PathRow>>();
    for (final var row : rows) groups.computeIfAbsent(row.into().get(0), unused -> new ArrayList<>()).add(row);
    final var words = new StringBuilder();
    for (final var group : groups.entrySet()) {
      final var step = group.getKey();
      final var deeper = group
        .getValue()
        .stream()
        .filter(row -> row.into().size() > 1)
        .toList();
      if (deeper.isEmpty()) {
        for (final var row : group.getValue())
          words.append("\n    .set(").append(step).append(").from(").append(row.from()).append(")");
        continue;
      }
      if (deeper.size() != group.getValue().size()) {
        return cannot(Kind.GAP, "a property written whole and through a path below it");
      }
      final var type = propertyType(codes, step);
      if (type == null) return cannot(Kind.GAP, "a nested target path through a property the translation cannot type");
      final var raw = stripArguments(type);
      if (raw.matches("[A-Z]\\d?")) {
        return cannot(
          Kind.GAP,
          "a nested target path through a property typed by a type variable: no chain of the source can name its class"
        );
      }
      final var inner = nested(
        sourceType,
        sourceClass,
        deeper
          .stream()
          .map(row -> new PathRow(row.into().subList(1, row.into().size()), row.from(), null))
          .toList(),
        codes,
        helpers
      );
      if (inner.unsayable() != null) return inner;
      final var name = "PATH" + helpers.size();
      helpers.add(
        "public static final io.github.eschizoid.telescope.conversion.Mapper<" +
          sourceType +
          ", " +
          raw +
          "> " +
          name +
          " = io.github.eschizoid.telescope.Telescope.map(" +
          sourceClass +
          ").to(" +
          raw +
          ".class)" +
          inner.word() +
          ";"
      );
      words.append("\n    .set(").append(step).append(").from(").append(name).append(")");
    }
    return said(words.toString());
  }

  /** The steps of a source side: a method reference, or a path of them. */
  private static Word steps(final String side) {
    if (METHOD_REF.matcher(side).matches()) return said(side);
    final var path = PATH_CALL.matcher(side);
    if (path.find()) {
      final var close = closing(side, path.end() - 1);
      if (close != side.length() - 1) return cannot(Kind.GAP, "a path the translation cannot read: " + side);
      final var steps = arguments(side.substring(path.end(), close)).stream().map(String::strip).toList();
      for (final var step : steps) {
        if (!METHOD_REF.matcher(step).matches()) return cannot(Kind.GAP, "a path step that is no method reference");
      }
      return said(String.join(", ", steps));
    }
    final var telescope = TELESCOPE_PATH.matcher(side);
    if (telescope.matches()) {
      final var steps = new ArrayList<String>();
      final var field = Pattern.compile("field\\s*\\(([^()]*)\\)").matcher(telescope.group(1));
      while (field.find()) steps.add(field.group(1).strip());
      for (final var step : steps) {
        if (!METHOD_REF.matcher(step).matches()) return cannot(Kind.OLDER_ONLY, "a path by field name");
      }
      return said(String.join(", ", steps));
    }
    if (side.contains("Telescope.of()") || side.matches(".*\\w+Telescope\\s*\\.\\s*of\\s*\\(\\s*\\).*")) {
      return cannot(Kind.OLDER_ONLY, "a generated navigator as a source path: from takes method references");
    }
    if (side.contains("fieldByName")) return cannot(Kind.OLDER_ONLY, "a path by field name");
    return cannot(Kind.GAP, "a source side the translation cannot read: " + side);
  }

  /** The target of a row: one property, as a method reference. */
  private static Word target(final String side) {
    if (METHOD_REF.matcher(side).matches()) return said(side);
    if (PATH_CALL.matcher(side).find() || TELESCOPE_PATH.matcher(side).matches()) {
      return cannot(Kind.GAP, "a nested target path: set names one property of the target");
    }
    if (side.contains("Telescope.of()") || side.matches(".*\\w+Telescope\\s*\\.\\s*of\\s*\\(\\s*\\).*")) {
      return cannot(Kind.OLDER_ONLY, "a generated navigator as a target path");
    }
    return cannot(Kind.GAP, "a target the translation cannot read: " + side);
  }

  /** A converter as a step of {@code from}. */
  private static Word converter(final String converter, final Collection<String> codes, final List<String> helpers) {
    if (METHOD_REF.matcher(converter).matches()) return said(converter);
    final var literal = CLASS_LITERAL.matcher(converter);
    if (literal.matches()) return said(forwardOf(literal.group(1), codes, helpers));
    if (LAMBDA.matcher(converter).find()) {
      return cannot(
        Kind.RIGHT_REFUSAL,
        "a converter written as a lambda: a chain takes a lambda only alone in from, never among steps"
      );
    }
    return cannot(Kind.GAP, "a converter the translation cannot read: " + converter);
  }

  /**
   * The step calling {@code type}'s {@code forward}, as a class a row names: the static method, or
   * the method of a constant made of the class, which a step names in place of an instance.
   */
  private static String forwardOf(final String type, final Collection<String> codes, final List<String> helpers) {
    final var simpleName = simple(type);
    for (final var code : codes) {
      final var declared = Pattern.compile("\\bclass\\s+" + Pattern.quote(simpleName) + "\\b").matcher(code);
      if (!declared.find()) continue;
      final var open = code.indexOf('{', declared.end());
      final var body = open < 0 ? "" : code.substring(open, Math.max(open, closing(code, open)));
      if (Pattern.compile("\\bstatic\\b[^;{(]*\\bforward\\s*\\(").matcher(body).find()) return type + "::forward";
      final var constant = "STEP" + helpers.size();
      helpers.add("public static final " + type + " " + constant + " = new " + type + "();");
      return constant + "::forward";
    }
    return type + "::forward";
  }

  /**
   * Whether the {@code forward} of the via class {@code type} takes a container or a type variable,
   * so it converts the whole value rather than each element.
   */
  private static boolean takesWhole(final Collection<String> codes, final String type) {
    for (final var code : codes) {
      final var declared = Pattern.compile("\\bclass\\s+" + Pattern.quote(type) + "\\b").matcher(code);
      if (!declared.find()) continue;
      final var forward = Pattern.compile(
        "(<[^>(]*>)?\\s*[\\w.$<>?, \\[\\]]+\\s+forward\\s*\\(\\s*(?:final\\s+)?([\\w.$]+)"
      ).matcher(code.substring(declared.end()));
      // Whole only where every forward takes the whole value: one taking an element is the one the
      // older row converts each element through.
      var whole = false;
      while (forward.find()) {
        final var parameter = forward.group(2);
        final var variables = forward.group(1) == null ? "" : forward.group(1);
        final var takesWhole =
          COLLECTION_TYPE.matcher(parameter + "<").find() ||
          MAP_TYPE.matcher(parameter + "<").find() ||
          Pattern.compile("[<,\\s]" + Pattern.quote(parameter) + "\\b").matcher(variables).find() ||
          parameter.equals("Object") ||
          parameter.equals("java.lang.Object");
        if (!takesWhole) return false;
        whole = true;
      }
      return whole;
    }
    return false;
  }

  /** Whether the constant {@code owner.field} holds a supplier rather than a function. */
  private static boolean suppliesOnly(final Collection<String> codes, final String owner, final String field) {
    for (final var code : codes) {
      if (
        !Pattern.compile("\\b(?:class|interface|record|enum)\\s+" + Pattern.quote(owner) + "\\b").matcher(code).find()
      ) continue;
      final var declared = Pattern.compile("([\\w.$<>, ?]+)\\s+" + Pattern.quote(field) + "\\s*=").matcher(code);
      if (!declared.find()) continue;
      final var type = declared.group(1).strip();
      if (type.contains("Supplier")) return true;
      final var typeName = simple(type.replaceAll("<.*", "").replaceAll(".*\\s", ""));
      for (final var other : codes) {
        final var cls = Pattern.compile("\\bclass\\s+" + Pattern.quote(typeName) + "\\b[^{]*").matcher(other);
        if (cls.find()) return cls.group().contains("Supplier");
      }
    }
    return false;
  }

  /** The declared type of the property {@code ref} names, {@code Owner::accessor}, or null. */
  static String propertyType(final Collection<String> codes, final String ref) {
    final var owner = simple(ref.substring(0, ref.indexOf("::")).strip().replaceAll("<.*", ""));
    final var accessor = ref.substring(ref.indexOf("::") + 2).strip();
    for (final var code : codes) {
      final var record = Pattern.compile("\\brecord\\s+" + Pattern.quote(owner) + "\\s*(?:<[^>]*>)?\\s*\\(").matcher(
        code
      );
      if (record.find()) {
        final var close = closing(code, record.end() - 1);
        for (final var component : arguments(code.substring(record.end(), close))) {
          final var c = component.strip().replaceAll("@[\\w.]+(\\([^)]*\\))?\\s*", "");
          final var space = c.lastIndexOf(' ');
          if (space > 0 && c.substring(space + 1).equals(accessor)) return c.substring(0, space).strip();
        }
      }
      final var type = Pattern.compile("\\b(?:class|interface)\\s+" + Pattern.quote(owner) + "\\b").matcher(code);
      if (type.find()) {
        final var getter = Pattern.compile(
          "(?:public|protected|abstract|\\s)\\s*([\\w.$]+(?:<[^;{]*?>)?)\\s+" +
            Pattern.quote(accessor) +
            "\\s*\\(\\s*\\)"
        ).matcher(code.substring(type.end()));
        if (getter.find()) return getter.group(1).strip();
      }
    }
    return null;
  }

  /** The property an accessor reads: {@code getName} and {@code name} both read {@code name}. */
  private static String propertyName(final String ref) {
    var accessor = ref.substring(ref.lastIndexOf("::") + 2).strip();
    for (final var prefix : List.of("get", "is")) {
      if (
        accessor.length() > prefix.length() &&
        accessor.startsWith(prefix) &&
        Character.isUpperCase(accessor.charAt(prefix.length()))
      ) {
        accessor = Character.toLowerCase(accessor.charAt(prefix.length())) + accessor.substring(prefix.length() + 1);
        break;
      }
    }
    return accessor;
  }

  private record Annotated(int start, int argumentsEnd, String arguments, String name) {}

  private static List<Annotated> annotatedIn(final String code) {
    final var found = new ArrayList<Annotated>();
    final var m = CLASS_BRIDGE.matcher(code);
    while (m.find()) {
      final var close = closing(code, m.end() - 1);
      if (close < 0) continue;
      final var declaration = DECLARATION.matcher(code.substring(close + 1));
      if (!declaration.find()) continue;
      found.add(new Annotated(m.start(), close + 1, code.substring(m.end(), close), declaration.group(2)));
    }
    return found;
  }

  /** The simple name of the type whose body holds {@code at}. */
  private static String enclosingType(final String code, final int at) {
    String name = null;
    for (
      final Matcher type = Pattern.compile("\\b(?:class|record|interface|enum)\\s+(\\w+)").matcher(
        code.substring(0, at)
      );
      type.find();

    ) {
      name = type.group(1);
    }
    return name;
  }

  /** The index of the {@code ;} ending the statement that starts at {@code from}, or -1. */
  private static int statementEnd(final String code, final int from) {
    var depth = 0;
    for (var i = from; i < code.length(); i++) {
      final var c = code.charAt(i);
      if (c == '"') {
        i = skipString(code, i);
      } else if (c == '\'') {
        i = skipChar(code, i);
      } else if (c == '(' || c == '{' || c == '[') {
        depth++;
      } else if (c == ')' || c == '}' || c == ']') {
        depth--;
      } else if (c == ';' && depth == 0) {
        return i;
      }
    }
    return -1;
  }

  /** The index of the bracket closing the one at {@code open}, skipping strings, or -1. */
  static int closing(final String code, final int open) {
    var depth = 0;
    for (var i = open; i < code.length(); i++) {
      final var c = code.charAt(i);
      if (c == '"') {
        i = skipString(code, i);
      } else if (c == '\'') {
        i = skipChar(code, i);
      } else if (c == '(' || c == '{' || c == '[') {
        depth++;
      } else if (c == ')' || c == '}' || c == ']') {
        depth--;
        if (depth == 0) return i;
      }
    }
    return -1;
  }

  private static int angleClose(final String code, final int open) {
    var depth = 0;
    for (var i = open; i < code.length(); i++) {
      final var c = code.charAt(i);
      if (c == '<') depth++;
      if (c == '>' && --depth == 0) return i;
    }
    return -1;
  }

  private static int skipString(final String code, final int at) {
    if (code.startsWith("\"\"\"", at)) {
      final var end = code.indexOf("\"\"\"", at + 3);
      return end < 0 ? code.length() : end + 2;
    }
    var i = at + 1;
    while (i < code.length() && code.charAt(i) != '"') {
      if (code.charAt(i) == '\\') i++;
      i++;
    }
    return i;
  }

  private static int skipChar(final String code, final int at) {
    var i = at + 1;
    while (i < code.length() && code.charAt(i) != '\'') {
      if (code.charAt(i) == '\\') i++;
      i++;
    }
    return i;
  }

  /** {@code text} split at the commas outside any nesting, string or type-argument list. */
  static List<String> arguments(final String text) {
    final var out = new ArrayList<String>();
    var depth = 0;
    var from = 0;
    for (var i = 0; i < text.length(); i++) {
      final var c = text.charAt(i);
      if (c == '"') {
        i = skipString(text, i);
      } else if (c == '\'') {
        i = skipChar(text, i);
      } else if (c == '(' || c == '{' || c == '[') {
        depth++;
      } else if (c == ')' || c == '}' || c == ']') {
        depth--;
      } else if (c == '<' && typeArgumentsAt(text, i)) {
        i = angleClose(text, i);
        if (i < 0) break;
      } else if (c == ',' && depth == 0) {
        out.add(text.substring(from, i));
        from = i + 1;
      }
    }
    if (!text.substring(from).isBlank()) out.add(text.substring(from));
    return out;
  }

  /** Whether the {@code <} at {@code i} opens type arguments: right after a type name or a dot. */
  private static boolean typeArgumentsAt(final String text, final int i) {
    var j = i - 1;
    while (j >= 0 && text.charAt(j) == ' ') j--;
    if (j < 0) return true;
    final var before = text.charAt(j);
    if (before == '.' || before == '(' || before == ',') return true;
    if (!Character.isJavaIdentifierPart(before)) return false;
    var k = j;
    while (k >= 0 && Character.isJavaIdentifierPart(text.charAt(k))) k--;
    final var close = angleClose(text, i);
    return Character.isUpperCase(text.charAt(k + 1)) && close > 0 && !text.substring(i + 1, close).contains("(");
  }

  private static int topLevelEquals(final String arg) {
    final var eq = arg.indexOf('=');
    if (eq < 0) return -1;
    return arg.substring(0, eq).strip().matches("\\w+") ? eq : -1;
  }

  private static String stripArguments(final String type) {
    final var lt = type.indexOf('<');
    return lt < 0 ? type : type.substring(0, lt);
  }

  private static String simple(final String name) {
    return name.substring(name.lastIndexOf('.') + 1).strip();
  }

  private static String packageOf(final String code) {
    final var m = Pattern.compile("\\bpackage\\s+([\\w.]+)\\s*;").matcher(code);
    return m.find() ? m.group(1) : "";
  }

  static String binaryName(final JavaFileObject source) {
    final var path = source.toUri().getPath();
    return path.substring(1, path.length() - ".java".length()).replace('/', '.');
  }

  static String text(final JavaFileObject source) {
    try {
      return source.getCharContent(true).toString();
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
