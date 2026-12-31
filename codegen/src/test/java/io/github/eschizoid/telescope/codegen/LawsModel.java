package io.github.eschizoid.telescope.codegen;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import javax.tools.JavaFileObject;

/**
 * The models the law machine invents, as data, and the Java source each one is compiled from. A
 * model is a package of classes, the enums {@code Color} and {@code Hue}, a class of steps and a
 * bean, and an interface {@code M} holding the mappers: {@code MAP}, a chain of {@code
 * map(...).to(...)}, or {@code U}, a chain of {@code apply(...).to(...)}. Every getter, setter,
 * accessor, step and bean method of a model calls {@link LawsFaults#tick}, which counts the call
 * and throws where a fault is armed.
 */
final class LawsModel {

  private LawsModel() {}

  /** The type of a property. */
  sealed interface Ty permits Scalar, Obj, ListOf, SetOf, MapOf, Opt {}

  /** A type holding no property of its own. */
  enum Scalar implements Ty {
    STRING("String"),
    INTEGER("Integer"),
    INT("int"),
    LONG("Long"),
    BOOLEAN("Boolean"),
    COLOR("Color"),
    HUE("Hue");

    final String java;

    Scalar(final String java) {
      this.java = java;
    }
  }

  /** A class of the model, by name. */
  record Obj(String cls) implements Ty {}

  record ListOf(Ty element) implements Ty {}

  record SetOf(Ty element) implements Ty {}

  /** A map keyed by text. */
  record MapOf(Ty value) implements Ty {}

  record Opt(Ty element) implements Ty {}

  /** A property of a class. */
  record Prop(String name, Ty ty) {}

  /**
   * A class: a record; a bean with a constructor of no arguments, getters and setters; or, where
   * {@code ctor}, a bean of final fields and getters built by one constructor taking its properties
   * in the reverse of the order it declares them.
   */
  record Cls(String name, boolean record, boolean ctor, List<Prop> props) {
    Cls(final String name, final boolean record, final List<Prop> props) {
      this(name, record, false, props);
    }

    Prop prop(final String name) {
      for (final var p : props) if (p.name().equals(name)) return p;
      throw new IllegalArgumentException(this.name + " has no " + name);
    }

    boolean has(final String name) {
      return props.stream().anyMatch(p -> p.name().equals(name));
    }
  }

  /** A word of a {@code map} chain at the root pair. */
  sealed interface Word permits Rename, Step, Path, Fixed, Using, Lambda, Named, Each, Kinds {
    /** The target property the word fills. */
    String target();
  }

  /**
   * {@code set(T::target).from(S::source)}, with an {@code orElse} where {@code orElse} is not
   * null.
   */
  record Rename(String target, String source, String orElse) implements Word {}

  /** {@code set(T::target).from(S::source, Fns::fn)}. */
  record Step(String target, String source, String fn, String orElse) implements Word {}

  /** {@code set(T::target).from(S::source, Inner::inner)}. */
  record Path(String target, String source, String innerCls, String inner, String orElse) implements Word {}

  /** {@code set(T::target).to(literal)}. */
  record Fixed(String target, String literal) implements Word {}

  /** {@code set(T::target).fromService(Labels::label)}. */
  record Using(String target) implements Word {}

  /** {@code set(T::target).from(s -> Fns.join(s.a(), s.b()))}. */
  record Lambda(String target, String a, String b) implements Word {}

  /** {@code set(T::target).from(S::source, M.mapper)}. */
  record Named(String target, String source, String mapper) implements Word {}

  /**
   * {@code each(T::target, M.mapper)}, or {@code set(T::target).from(S::source, M.mapper)} where
   * the source property has another name: the same each, its source renamed.
   */
  record Each(String target, String source, String mapper) implements Word {}

  /**
   * {@code set(T::target).from(S::source, KIND)}, where {@code KIND} maps the sealed {@code Ki},
   * whose cases are {@code KiA} and {@code KiB}, into {@code KiH}, whose {@code v} it fills by
   * {@code from(KI_A, KI_B)}: each case into its own case of the sealed {@code KiV} by name. Where
   * {@code nested}, each case is declared inside its sealed interface, as events usually are.
   */
  record Kinds(String target, String source, boolean nested) implements Word {}

  /** The case of {@code KiV} the case {@code from} of {@code Ki} goes to. */
  static String kindOf(final String from) {
    return from + "V";
  }

  /**
   * A mapper of {@code map(...).to(...)} held by a field of {@code M}, with no word: its pair maps
   * by name.
   */
  record Inner(String field, String source, String target) {}

  /** A model of {@code map(S.class).to(T.class)}. */
  record MapModel(
    String pkg,
    Map<String, Cls> classes,
    String source,
    String target,
    List<Word> words,
    List<Inner> inners,
    Map<String, String> flavors
  ) {
    Cls cls(final String name) {
      return classes.get(name);
    }

    boolean usesBean() {
      return words.stream().anyMatch(w -> w instanceof Using);
    }
  }

  /**
   * A model of {@code apply(X.class).to(H.class)}: {@code renames} maps a held property to the sent
   * one of another name it is written from; {@code lines}, where not null, is the held property of
   * elements an updater with a {@code matching} on {@code id} changes; {@code updaters} maps a held
   * nested object or map of objects to the updater of {@code M} it is written through: {@code
   * INNER}, {@code apply(NX.class).to(N.class)}, or {@code SAME}, {@code apply(NB.class)
   * .to(NB.class)}, a pair of one class whose word upper-cases {@code a}. Where {@code self} is not
   * null, H holds an H and X an X under {@code next}, and the held {@code id}, never sent, is what
   * a new H made below needs: {@code self} is the literal {@code setOnce(H::getId).to(...)} writes,
   * or {@code protect} where the protect of {@code id} keeps what a new H holds.
   */
  record ApplyModel(
    String pkg,
    Map<String, Cls> classes,
    String sent,
    String held,
    List<String> protect,
    Map<String, String> renames,
    String lines,
    boolean linesView,
    Set<String> defaulted,
    boolean refusedTwin,
    Map<String, String> updaters,
    String self,
    String bean
  ) {
    Cls cls(final String name) {
      return classes.get(name);
    }

    /** The sent property {@code heldProp} is written from. */
    String sentOf(final String heldProp) {
      return renames.getOrDefault(heldProp, heldProp);
    }
  }

  // ---- Java source --------------------------------------------------------------------------

  static String java(final Ty ty) {
    return switch (ty) {
      case Scalar s -> s.java;
      case Obj o -> o.cls();
      case ListOf l -> "List<" + boxed(l.element()) + ">";
      case SetOf s -> "Set<" + boxed(s.element()) + ">";
      case MapOf m -> "Map<String, " + boxed(m.value()) + ">";
      case Opt o -> "Optional<" + boxed(o.element()) + ">";
    };
  }

  static String boxed(final Ty ty) {
    return ty == Scalar.INT ? "Integer" : java(ty);
  }

  static String cap(final String name) {
    return Character.toUpperCase(name.charAt(0)) + name.substring(1);
  }

  /** The method reference reading {@code prop} of {@code cls}, as a chain names it. */
  static String ref(final Cls cls, final String prop) {
    return cls.name() + "::" + (cls.record() ? prop : "get" + cap(prop));
  }

  /** The call reading {@code prop} on {@code var}, of class {@code cls}. */
  static String read(final Cls cls, final String var, final String prop) {
    return var + "." + (cls.record() ? prop : "get" + cap(prop)) + "()";
  }

  private static final String HEAD =
    "import static io.github.eschizoid.telescope.Telescope.*;\n" +
    "import io.github.eschizoid.telescope.codegen.LawsFaults;\n" +
    "import io.github.eschizoid.telescope.conversion.*;\n" +
    "import java.util.*;\n\n";

  private static JavaFileObject file(final String pkg, final String name, final String body) {
    return ProcessorHarness.source(pkg + "." + name, "package " + pkg + ";\n\n" + HEAD + body);
  }

  /** The source of one class, its accessors counting their calls. */
  static String classSource(final Cls cls) {
    final var out = new StringBuilder();
    if (cls.record()) {
      out.append("public record ").append(cls.name()).append("(");
      out.append(
        cls
          .props()
          .stream()
          .map(p -> java(p.ty()) + " " + p.name())
          .collect(Collectors.joining(", "))
      );
      out.append(") {\n");
      for (final var p : cls.props()) {
        out
          .append("  @Override public ")
          .append(java(p.ty()))
          .append(" ")
          .append(p.name())
          .append("() { LawsFaults.tick(\"get\", \"")
          .append(cls.name())
          .append(".")
          .append(p.name())
          .append("\"); return ")
          .append(p.name())
          .append("; }\n");
      }
      return out.append("}\n").toString();
    }
    out.append("public class ").append(cls.name()).append(" {\n");
    if (cls.ctor()) {
      for (final var p : cls.props())
        out.append("  private final ").append(java(p.ty())).append(" ").append(p.name()).append(";\n");
      final var reversed = new ArrayList<>(cls.props());
      Collections.reverse(reversed);
      out
        .append("  public ")
        .append(cls.name())
        .append("(")
        .append(
          reversed
            .stream()
            .map(p -> "final " + java(p.ty()) + " " + p.name())
            .collect(Collectors.joining(", "))
        )
        .append(") {");
      for (final var p : cls.props()) out.append(" this.").append(p.name()).append(" = ").append(p.name()).append(";");
      out.append(" }\n");
      for (final var p : cls.props()) {
        out
          .append("  public ")
          .append(java(p.ty()))
          .append(" get")
          .append(cap(p.name()))
          .append("() { LawsFaults.tick(\"get\", \"")
          .append(cls.name())
          .append(".")
          .append(p.name())
          .append("\"); return ")
          .append(p.name())
          .append("; }\n");
      }
      return out.append("}\n").toString();
    }
    for (final var p : cls.props())
      out.append("  private ").append(java(p.ty())).append(" ").append(p.name()).append(";\n");
    out.append("  public ").append(cls.name()).append("() {}\n");
    for (final var p : cls.props()) {
      final var t = java(p.ty());
      final var at = cls.name() + "." + p.name();
      out
        .append("  public ")
        .append(t)
        .append(" get")
        .append(cap(p.name()))
        .append("() { LawsFaults.tick(\"get\", \"")
        .append(at)
        .append("\"); return ")
        .append(p.name())
        .append("; }\n");
      out
        .append("  public void set")
        .append(cap(p.name()))
        .append("(final ")
        .append(t)
        .append(" v) { LawsFaults.tick(\"set\", \"")
        .append(at)
        .append("\"); this.")
        .append(p.name())
        .append(" = v; }\n");
    }
    return out.append("}\n").toString();
  }

  private static final String COLOR_ENUM = "public enum Color { RED, GREEN, BLUE }\n";
  private static final String HUE_ENUM = "public enum Hue { RED, GREEN, BLUE, GOLD }\n";
  private static final String FNS =
    "public final class Fns {\n" +
    "  private Fns() {}\n" +
    "  public static String upper(final String s) { LawsFaults.tick(\"step\", \"upper\"); return s.toUpperCase(Locale.ROOT); }\n" +
    "  public static Integer twice(final Integer i) { LawsFaults.tick(\"step\", \"twice\"); return i * 2; }\n" +
    "  public static Integer len(final String s) { LawsFaults.tick(\"step\", \"len\"); return s.length(); }\n" +
    "  public static String join(final Object a, final Object b) { LawsFaults.tick(\"step\", \"join\"); return a + \"+\" + b; }\n" +
    "}\n";

  /** The sources of a model of {@code map}. */
  static List<JavaFileObject> sources(final MapModel m) {
    final var files = common(m.pkg(), m.classes());
    final var s = m.cls(m.source());
    final var t = m.cls(m.target());
    files.add(
      file(
        m.pkg(),
        "Labels",
        "public class Labels {\n  public Labels() {}\n  public String label(final " +
          s.name() +
          " s) { LawsFaults.tick(\"bean\", \"label\"); return \"L\"; }\n}\n"
      )
    );
    final var body = new StringBuilder("public interface " + mappers(m.pkg()) + " {\n");
    if (m.words().stream().anyMatch(Kinds.class::isInstance)) body.append(kindMappers(m));
    for (final var inner : m.inners()) {
      body
        .append("  Mapper<")
        .append(inner.source())
        .append(", ")
        .append(inner.target())
        .append("> ")
        .append(inner.field())
        .append(" = map(")
        .append(inner.source())
        .append(".class).to(")
        .append(inner.target())
        .append(".class);\n");
    }
    body.append("  Mapper<").append(s.name()).append(", ").append(t.name()).append("> MAP = map(");
    body.append(s.name()).append(".class).to(").append(t.name()).append(".class)");
    for (final var w : m.words()) body.append("\n    ").append(word(m, w));
    body.append(";\n}\n");
    files.add(file(m.pkg(), mappers(m.pkg()), body.toString()));
    if (m.words().stream().anyMatch(Kinds.class::isInstance)) kindSources(m.pkg(), files, m);
    return files;
  }

  /**
   * The interface holding a model's mappers: {@code M} in every model, so every compilation holds
   * chains of one class and field name in several packages.
   */
  static String mappers(final String pkg) {
    return "M";
  }

  private static String word(final MapModel m, final Word w) {
    final var s = m.cls(m.source());
    final var t = m.cls(m.target());
    final var set = ".set(" + ref(t, w.target()) + ")";
    return switch (w) {
      case Rename r -> set + ".from(" + ref(s, r.source()) + ")" + orElse(r.orElse());
      case Step st -> set + ".from(" + ref(s, st.source()) + ", Fns::" + st.fn() + ")" + orElse(st.orElse());
      case Path p -> set +
      ".from(" +
      ref(s, p.source()) +
      ", " +
      ref(m.cls(p.innerCls()), p.inner()) +
      ")" +
      orElse(p.orElse());
      case Fixed f -> set + ".to(" + f.literal() + ")";
      case Using u -> set + ".fromService(Labels::label)";
      case Lambda l -> set + ".from(s -> Fns.join(" + read(s, "s", l.a()) + ", " + read(s, "s", l.b()) + "))";
      case Named n -> set + ".from(" + ref(s, n.source()) + ", " + n.mapper() + ")";
      case Each e -> e.source().equals(e.target())
        ? ".each(" + ref(t, e.target()) + ", " + e.mapper() + ")"
        : set + ".from(" + ref(s, e.source()) + ", " + e.mapper() + ")";
      case Kinds k -> set + ".from(" + ref(s, k.source()) + ", KIND)";
    };
  }

  /**
   * The mappers of a {@link Kinds} word: one for each case of {@code Ki}, and {@code KIND} handing
   * each case to its own.
   */
  private static String kindMappers(final MapModel m) {
    final var holder = m.cls("KiH");
    return (
      "  Mapper<KiA, KiAV> KI_A = map(KiA.class).to(KiAV.class);\n" +
      "  Mapper<KiB, KiBV> KI_B = map(KiB.class).to(KiBV.class);\n" +
      "  Mapper<Ki, KiH> KIND = map(Ki.class).to(KiH.class).set(" +
      ref(holder, "v") +
      ").from(KI_A, KI_B);\n"
    );
  }

  /**
   * {@code files} with the sealed interfaces of a {@link Kinds} word, and each of its cases
   * declared as one of them.
   */
  private static void kindSources(final String pkg, final List<JavaFileObject> files, final MapModel m) {
    if (
      m
        .words()
        .stream()
        .anyMatch(w -> w instanceof Kinds k && k.nested())
    ) {
      nestedKinds(pkg, files, m);
      return;
    }
    files.add(file(pkg, "Ki", "public sealed interface Ki permits KiA, KiB {}\n"));
    files.add(file(pkg, "KiV", "public sealed interface KiV permits KiAV, KiBV {}\n"));
    for (final var each : List.of("KiA", "KiB", "KiAV", "KiBV")) {
      final var cls = m.cls(each);
      files.removeIf(f -> f.getName().endsWith("/" + each + ".java"));
      final var text = classSource(cls);
      final var head = text.indexOf(" {\n");
      final var iface = each.endsWith("V") ? "KiV" : "Ki";
      final var declared = cls.record()
        ? text.substring(0, head) + " implements " + iface + text.substring(head)
        : text.replaceFirst(
            "public class " + each + " \\{",
            "public final class " + each + " implements " + iface + " {"
          );
      files.add(file(pkg, each, declared));
    }
  }

  /**
   * {@code files} with each case of a {@link Kinds} word declared inside its sealed interface, and
   * every file importing the cases by name.
   */
  private static void nestedKinds(final String pkg, final List<JavaFileObject> files, final MapModel m) {
    for (final var iface : List.of("Ki", "KiV")) {
      final var body = new StringBuilder("public sealed interface " + iface + " {\n");
      for (final var each : iface.equals("Ki") ? List.of("KiA", "KiB") : List.of("KiAV", "KiBV")) {
        files.removeIf(f -> f.getName().endsWith("/" + each + ".java"));
        body.append(
          declaredAs(m.cls(each), iface).replace("public class ", "final class ").replace("public record ", "record ")
        );
      }
      files.add(file(pkg, iface, body.append("}\n").toString()));
    }
    final var imports =
      "import " +
      pkg +
      ".Ki.KiA;\nimport " +
      pkg +
      ".Ki.KiB;\nimport " +
      pkg +
      ".KiV.KiAV;\nimport " +
      pkg +
      ".KiV.KiBV;\n";
    final var imported = new ArrayList<JavaFileObject>(files.size());
    for (final var f : files) {
      try {
        final var text = f.getCharContent(true).toString();
        final var at = text.indexOf("\n\n") + 2;
        final var name = f.getName().substring(1, f.getName().length() - ".java".length()).replace('/', '.');
        imported.add(ProcessorHarness.source(name, text.substring(0, at) + imports + text.substring(at)));
      } catch (final IOException e) {
        throw new IllegalStateException(e);
      }
    }
    files.clear();
    files.addAll(imported);
  }

  /** The source of {@code cls}, declared as a case of the sealed {@code iface}. */
  private static String declaredAs(final Cls cls, final String iface) {
    final var text = classSource(cls);
    final var head = text.indexOf(" {\n");
    return cls.record()
      ? text.substring(0, head) + " implements " + iface + text.substring(head)
      : text.replaceFirst(
          "public class " + cls.name() + " \\{",
          "public final class " + cls.name() + " implements " + iface + " {"
        );
  }

  private static String orElse(final String literal) {
    return literal == null ? "" : ".orElse(" + literal + ")";
  }

  /** The sources of a model of {@code apply}. */
  static List<JavaFileObject> sources(final ApplyModel m) {
    final var files = common(m.pkg(), m.classes());
    if (m.linesView()) {
      // The held class hands out a view of its lines, beside a setter, an adder and a remover.
      final var h = m.cls(m.held());
      final var text = classSource(h)
        .replace(
          "\"get\", \"H." + m.lines() + "\"); return " + m.lines() + "; }",
          "\"get\", \"H." +
            m.lines() +
            "\"); return " +
            m.lines() +
            " == null ? null : Collections.unmodifiableList(" +
            m.lines() +
            "); }"
        )
        .replace(
          "\n}\n",
          "\n  public void addLine(final Ln ln) { LawsFaults.tick(\"set\", \"H.addLine\"); if (" +
            m.lines() +
            " == null) " +
            m.lines() +
            " = new ArrayList<>(); " +
            m.lines() +
            ".add(ln); }\n  public void removeLine(final Ln ln) { LawsFaults.tick(\"set\", \"H.removeLine\"); " +
            m.lines() +
            ".remove(ln); }\n}\n"
        );
      files.removeIf(f -> f.getName().endsWith("/H.java"));
      files.add(file(m.pkg(), "H", text));
    }
    final var x = m.cls(m.sent());
    final var h = m.cls(m.held());
    // A bean that answers null, which an update leaves as not sent and a replace writes.
    if (m.bean() != null) files.add(
      file(
        m.pkg(),
        "Notes",
        "public class Notes {\n  public Notes() {}\n  public String note(final " +
          x.name() +
          " x) { LawsFaults.tick(\"bean\", \"note\"); return null; }\n}\n"
      )
    );
    final var body = new StringBuilder("public interface " + mappers(m.pkg()) + " {\n");
    if (m.lines() != null) {
      body.append("  Updater<LnX, Ln> LINE = apply(LnX.class).to(Ln.class).matching(Ln::getId);\n");
    }
    if (m.updaters().containsValue("INNER")) body.append("  Updater<NX, N> INNER = apply(NX.class).to(N.class);\n");
    if (m.updaters().containsValue("SAME")) body.append(
      "  Updater<NB, NB> SAME = apply(NB.class).to(NB.class).set(NB::getA).from(NB::getA, Fns::upper);\n"
    );
    body.append("  Updater<").append(x.name()).append(", ").append(h.name()).append("> U = apply(");
    body.append(x.name()).append(".class).to(").append(h.name()).append(".class)");
    for (final var rename : m.renames().entrySet()) {
      if (rename.getKey().equals(m.lines())) continue;
      body
        .append("\n    .set(")
        .append(ref(h, rename.getKey()))
        .append(").from(")
        .append(ref(x, rename.getValue()))
        .append(")");
      // A renamed object given a default: a new one, built where nothing is sent.
      if (m.defaulted().contains(rename.getKey())) body.append(".orElse(NB::new)");
    }
    if (m.lines() != null && m.sentOf(m.lines()).equals(m.lines())) body
      .append("\n    .each(")
      .append(ref(h, m.lines()))
      .append(", LINE)");
    else if (m.lines() != null) body
      .append("\n    .set(")
      .append(ref(h, m.lines()))
      .append(").from(")
      .append(ref(x, m.sentOf(m.lines())))
      .append(", LINE)");
    if (m.bean() != null) body.append("\n    .set(").append(ref(h, m.bean())).append(").fromService(Notes::note)");
    if (m.self() != null && !m.self().equals("protect")) body
      .append("\n    .setOnce(")
      .append(ref(h, "id"))
      .append(").to(")
      .append(m.self())
      .append(")");
    for (final var updated : m.updaters().entrySet()) {
      if (h.prop(updated.getKey()).ty() instanceof MapOf) body
        .append("\n    .each(")
        .append(ref(h, updated.getKey()))
        .append(", ")
        .append(updated.getValue())
        .append(")");
      else body
        .append("\n    .set(")
        .append(ref(h, updated.getKey()))
        .append(").from(")
        .append(ref(x, updated.getKey()))
        .append(", ")
        .append(updated.getValue())
        .append(")");
    }
    if (!m.protect().isEmpty()) {
      body
        .append("\n    .protect(")
        .append(
          m
            .protect()
            .stream()
            .map(p -> ref(h, p))
            .collect(Collectors.joining(", "))
        )
        .append(")");
    }
    body.append(";\n}\n");
    files.add(file(m.pkg(), mappers(m.pkg()), body.toString()));
    return files;
  }

  private static List<JavaFileObject> common(final String pkg, final Map<String, Cls> classes) {
    final var files = new ArrayList<JavaFileObject>();
    files.add(file(pkg, "Color", COLOR_ENUM));
    files.add(file(pkg, "Hue", HUE_ENUM));
    files.add(file(pkg, "Fns", FNS));
    for (final var cls : classes.values()) files.add(file(pkg, cls.name(), classSource(cls)));
    return files;
  }

  /** The whole source of a model, as one text to print with a failure. */
  static String text(final List<JavaFileObject> files) {
    final var out = new StringBuilder();
    for (final var f : files) {
      try {
        out.append("// ").append(f.getName().substring(1)).append("\n").append(f.getCharContent(true)).append("\n");
      } catch (final IOException e) {
        throw new IllegalStateException(e);
      }
    }
    return out.toString();
  }

  /** A fresh, ordered map of classes. */
  static Map<String, Cls> classes(final Cls... cls) {
    final var map = new LinkedHashMap<String, Cls>();
    for (final var c : cls) map.put(c.name(), c);
    return map;
  }
}
