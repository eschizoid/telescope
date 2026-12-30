package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.holder;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.sourcesOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Every way a bean target offers to be built, and which one a chain takes where it offers several:
 * a builder before a constructor taking every property, before setters, and passed over where it
 * cannot carry a property, for want of a member or of a member taking its type. Each case is a
 * chain {@code map(Src.class).to(Tgt.class)} compiled with the processor and without it, and both
 * paths owe the same target, or both refuse. Where only one path can do the work, by the limits
 * written down for the two paths, the case says which.
 */
class ChainBeanRoutesTest {

  private static final String REFUSED = "refused";

  /** A target's body: {@code %1$s} is the property's type. */
  private record Route(String name, String body) {}

  private static final List<Route> ROUTES = List.of(
    new Route(
      "setters",
      "private %1$s p; public %1$s getP() { return p; } public void setP(%1$s p) { this.p = p; } public Tgt() {}"
    ),
    new Route(
      "builder",
      "private final %1$s p; private Tgt(%1$s p) { this.p = p; } public %1$s getP() { return p; }" +
        " public static Builder builder() { return new Builder(); }" +
        " public static final class Builder { private %1$s p;" +
        " public Builder p(%1$s p) { this.p = p; return this; } public Tgt build() { return new Tgt(p); } }"
    ),
    new Route("fields", "private %1$s p; public %1$s getP() { return p; } public Tgt() {}"),
    new Route(
      "protected-setters",
      "private %1$s p; public %1$s getP() { return p; } public void setP(%1$s p) { this.p = p; } protected Tgt() {}"
    ),
    new Route(
      "private-setters",
      "private %1$s p; public %1$s getP() { return p; } public void setP(%1$s p) { this.p = p; } private Tgt() {}"
    ),
    new Route(
      "memberless-builder",
      "private %1$s p; private Tgt(%1$s p) { this.p = p; } public %1$s getP() { return p; }" +
        " public static Builder builder() { return new Builder(); }" +
        " public static final class Builder { public Tgt build() { return new Tgt(null); } }"
    ),
    new Route(
      "memberless-builder-final",
      "private final %1$s p; private Tgt(%1$s p) { this.p = p; } public %1$s getP() { return p; }" +
        " public static Builder builder() { return new Builder(); }" +
        " public static final class Builder { public Tgt build() { return new Tgt(null); } }"
    ),
    new Route(
      "constructor",
      "private final %1$s p; public Tgt(%1$s p) { this.p = p; } public %1$s getP() { return p; }"
    )
  );

  /** The property: its type on each side, and the rendering both paths owe. */
  private record Shape(String name, String srcType, String tgtType, String rendered) {}

  private static final List<Shape> SHAPES = List.of(
    new Shape("scalar", "String", "String", "hello"),
    new Shape("record", "Leaf", "LeafDto", "LeafDto[v=x]"),
    new Shape("list", "java.util.List<Leaf>", "java.util.List<LeafDto>", "[LeafDto[v=x]]")
  );

  /**
   * What each route owes, both paths alike, unless {@link #RUNTIME_ONLY} says otherwise: the
   * rendering, or {@link #REFUSED} and words both refusals hold.
   */
  private static final Map<String, String> OWED = Map.of(
    "setters",
    "",
    "builder",
    "",
    "fields",
    REFUSED + ": it has no setter, no builder and no constructor that takes its properties",
    "protected-setters",
    "",
    "private-setters",
    REFUSED,
    "memberless-builder",
    REFUSED + ": its builder has no method for p",
    "memberless-builder-final",
    REFUSED + ": its builder has no method for p",
    "constructor",
    ""
  );

  /**
   * Routes only the runtime path takes, by the limits both paths keep, and what it gives: a private
   * constructor, which the runtime calls through a private lookup and the generated class in
   * another file cannot, and which builds the value. The generated path refuses it.
   */
  private static final Map<String, Boolean> RUNTIME_ONLY = Map.of("private-setters", true);

  @Test
  @DisplayName("every way a bean target offers to be built is taken alike by both paths, or refused by both")
  void everyRouteIsTakenAlikeByBothPaths() throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    var index = 0;
    for (final var route : ROUTES) {
      for (final var shape : SHAPES) {
        final var cell = route.name() + "/" + shape.name();
        final var answers = bothPaths(PACKAGE + ".cbr" + index++, files(route.body(), shape), List.of("-parameters"));
        final var owed = OWED.get(route.name());
        final var keeps = RUNTIME_ONLY.get(route.name());
        final boolean held;
        if (keeps != null) {
          held = answers.get(0).startsWith(REFUSED) && answers.get(1).equals(keeps ? shape.rendered() : "null");
        } else if (owed.startsWith(REFUSED)) {
          final var words = owed.substring((REFUSED + ": ").length());
          held = answers.stream().allMatch(a -> a.startsWith(REFUSED) && a.contains(words));
        } else {
          held = answers.equals(List.of(shape.rendered(), shape.rendered()));
        }
        if (!held) failures.add(cell + ": " + answers);
      }
    }
    assertTrue(failures.isEmpty(), () -> failures.size() + " cell(s) failed:\n  " + String.join("\n  ", failures));
  }

  /** A target offering several ways to be built, each tagging the value, and the tag both owe. */
  private record Offer(String name, String body, String tag) {}

  private static final String TAGGING_BUILDER =
    " private Tgt(String p, boolean built) { this.p = p; }" +
    " public static Builder builder() { return new Builder(); }" +
    " public static final class Builder { private String p;" +
    " public Builder p(String p) { this.p = p; return this; }" +
    " public Tgt build() { return new Tgt(p + \"[builder]\", true); } }";

  private static final String TAGGING_CTOR = " public Tgt(String p) { this.p = p + \"[ctor]\"; }";

  private static final String TAGGING_SETTERS =
    " public Tgt() {} public void setP(String p) { this.p = p + \"[setters]\"; }";

  private static final String VARARGS_BUILDER =
    " private Tgt(String p, boolean built) { this.p = p; }" +
    " public static Builder builder() { return new Builder(); }" +
    " public static final class Builder { private String p;" +
    " public Builder p(String... p) { this.p = String.join(\",\", p); return this; }" +
    " public Tgt build() { return new Tgt(p + \"[builder]\", true); } }";

  private static final String MEMBERLESS_BUILDER =
    " private Tgt(String p, boolean built) { this.p = p; }" +
    " public static Builder builder() { return new Builder(); }" +
    " public static final class Builder { public Tgt build() { return new Tgt(\"[builder]\", true); } }";

  private static final List<Offer> OFFERS = List.of(
    new Offer("builder, constructor and setters", TAGGING_BUILDER + TAGGING_CTOR + TAGGING_SETTERS, "[builder]"),
    new Offer("builder and setters", TAGGING_BUILDER + TAGGING_SETTERS, "[builder]"),
    new Offer("builder and constructor", TAGGING_BUILDER + TAGGING_CTOR, "[builder]"),
    new Offer("constructor and setters", TAGGING_CTOR + TAGGING_SETTERS, "[ctor]"),
    new Offer("setters", TAGGING_SETTERS, "[setters]"),
    new Offer("a builder whose member takes another type, and setters", VARARGS_BUILDER + TAGGING_SETTERS, "[setters]"),
    new Offer(
      "a builder with no member for the property, and a constructor",
      MEMBERLESS_BUILDER + TAGGING_CTOR,
      "[ctor]"
    )
  );

  @Test
  @DisplayName("a target offering several ways to be built is built the same way by both paths")
  void bothPathsTakeTheSameWayWhereSeveralAreOffered() throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    var index = 0;
    for (final var offer : OFFERS) {
      final var body = "private String p; public String getP() { return p; }" + offer.body();
      final var answers = bothPaths(PACKAGE + ".cbo" + index++, files(body, SHAPES.getFirst()), List.of("-parameters"));
      final var owed = "hello" + offer.tag();
      if (!answers.equals(List.of(owed, owed))) failures.add(offer.name() + ": " + answers + ", owed " + owed);
    }
    assertTrue(failures.isEmpty(), () -> failures.size() + " offer(s) failed:\n  " + String.join("\n  ", failures));
  }

  @Test
  @DisplayName("a constructor whose names only -g keeps builds on both paths, and with no names on the generated alone")
  void aConstructorWhoseNamesOnlyTheDebugInfoKeeps() throws ReflectiveOperationException {
    final var body = ROUTES.getLast().body();
    for (final var shape : SHAPES) {
      final var answers = bothPaths(PACKAGE + ".cbg" + shape.name(), files(body, shape), List.of("-g"));
      assertEquals(List.of(shape.rendered(), shape.rendered()), answers, shape.name());
    }
    final var none = bothPaths(PACKAGE + ".cbgnone", files(body, SHAPES.getFirst()), List.of("-g:none"));
    assertEquals("hello", none.get(0), none::toString);
    assertTrue(none.get(1).startsWith(REFUSED) && none.get(1).contains("javac -parameters or -g"), none::toString);
  }

  @Test
  @DisplayName("a builder with no member for a final field given its value where declared is refused on both paths")
  void aFinalGivenItsValueInPlaceIsRefusedWhereTheSourceFillsIt() throws ReflectiveOperationException {
    // The source has a kind, so the mapper writes it, and no member of the builder takes it: the
    // value would be dropped, whatever the field is given where it is declared.
    final String[] files = join(
      new String[] {
        "$.Src",
        "public record Src(int i, String kind) {}",
        "$.Tgt",
        "public class Tgt { private final int i; private final String kind = \"K\"; private Tgt(int i) { this.i = i; }" +
        " public int getI() { return i; } public String getKind() { return kind; }" +
        " public static Builder builder() { return new Builder(); }" +
        " public static final class Builder { private int i; public Builder i(int i) { this.i = i; return this; }" +
        " public Tgt build() { return new Tgt(i); } }" +
        " public String toString() { return i + \",\" + kind; } }",
      },
      holder("M", "  Mapper<Src, Tgt> R = map(Src.class).to(Tgt.class);\n")
    );
    final var q = PACKAGE + ".cbk";
    final var processed = ProcessorHarness.compileFully(List.of(new MapperProcessor()), List.of(), sourcesOf(q, files));
    assertFalse(processed.success(), "the processor took the builder");
    assertTrue(
      processed.errorMessages().contains("M.R cannot build Tgt: its builder has no method for kind"),
      processed::errorMessages
    );
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), sourcesOf(q + "r", files));
    assertTrue(plain.success(), plain::errorMessages);
    final var loader = new CompiledLoader(plain);
    final var source = loader.loadClass(q + "r.Src").getConstructors()[0].newInstance(7, "sent");
    final var thrown = assertThrows(Throwable.class, () -> {
      @SuppressWarnings("unchecked")
      final var mapper = (Mapper<Object, Object>) loader.loadClass(q + "r.M").getField("R").get(null);
      mapper.map(source);
    });
    final var refused = thrown instanceof ExceptionInInitializerError e && e.getCause() != null ? e.getCause() : thrown;
    assertTrue(
      String.valueOf(refused.getMessage()).startsWith("M.R cannot build Tgt: its builder has no method for kind"),
      refused::getMessage
    );
  }

  private static String[] files(final String body, final Shape shape) {
    return join(
      new String[] {
        "$.Leaf",
        "public record Leaf(String v) {}",
        "$.LeafDto",
        "public record LeafDto(String v) {}",
        "$.Src",
        "public record Src(" + shape.srcType() + " p) {}",
        "$.Tgt",
        "public class Tgt { " + body.formatted(shape.tgtType()) + " }",
      },
      holder("M", "  Mapper<Src, Tgt> R = map(Src.class).to(Tgt.class);\n")
    );
  }

  /**
   * What {@code M.R} makes of a {@code Src} over each compilation, with the processor first: the
   * target's {@code p}, or {@link #REFUSED} with the first line of what refused it. Each
   * compilation is loaded by a loader that serves its class files and resources, as a class-path
   * directory does, so the runtime path can read the names {@code -g} keeps.
   */
  private static List<String> bothPaths(final String q, final String[] files, final List<String> options)
    throws ReflectiveOperationException {
    final var processed = ProcessorHarness.compileFully(List.of(new MapperProcessor()), options, sourcesOf(q, files));
    final var plain = ProcessorHarness.compileFully(List.of(), options, sourcesOf(q + "r", files));
    assertTrue(plain.success(), plain::errorMessages);
    final var generated = processed.success()
      ? answer(new CompiledLoader(processed), q)
      : REFUSED + ": " + processed.errors().getFirst().getMessage(Locale.ROOT).lines().findFirst().orElse("");
    return List.of(generated, answer(new CompiledLoader(plain), q + "r"));
  }

  @SuppressWarnings("unchecked")
  private static String answer(final ClassLoader loader, final String q) throws ReflectiveOperationException {
    final var tgt = loader.loadClass(q + ".Tgt");
    final var src = loader.loadClass(q + ".Src");
    final var type = src.getRecordComponents()[0].getType();
    final Object p;
    if (type == String.class) {
      p = "hello";
    } else {
      final var leaf = loader.loadClass(q + ".Leaf").getConstructors()[0].newInstance("x");
      p = type == List.class ? List.of(leaf) : leaf;
    }
    try {
      final var mapper = (Mapper<Object, Object>) loader.loadClass(q + ".M").getField("R").get(null);
      return String.valueOf(tgt.getMethod("getP").invoke(mapper.map(src.getConstructors()[0].newInstance(p))));
    } catch (final InvocationTargetException | RuntimeException | ExceptionInInitializerError e) {
      Throwable cause = e;
      while (
        (cause instanceof InvocationTargetException || cause instanceof ExceptionInInitializerError) &&
        cause.getCause() != null
      ) {
        cause = cause.getCause();
      }
      return REFUSED + ": " + String.valueOf(cause.getMessage()).lines().findFirst().orElse("");
    }
  }

  /** Defines a compilation's classes and serves its class files and resources by name. */
  private static final class CompiledLoader extends ClassLoader {

    private final Map<String, byte[]> classes;
    private final Map<String, String> resources;

    CompiledLoader(final ProcessorHarness.Compilation compilation) {
      super(ChainBeanRoutesTest.class.getClassLoader());
      this.classes = Map.copyOf(compilation.classes());
      this.resources = Map.copyOf(compilation.resources());
    }

    @Override
    protected Class<?> findClass(final String name) throws ClassNotFoundException {
      final var bytes = classes.get(name);
      if (bytes == null) throw new ClassNotFoundException(name);
      return defineClass(name, bytes, 0, bytes.length);
    }

    @Override
    protected URL findResource(final String name) {
      final byte[] bytes;
      if (name.endsWith(".class")) {
        bytes = classes.get(name.substring(0, name.length() - ".class".length()).replace('/', '.'));
      } else {
        final var text = resources.get(name);
        bytes = text == null ? null : text.getBytes(StandardCharsets.UTF_8);
      }
      if (bytes == null) return null;
      try {
        return URL.of(
          URI.create("mem:/" + name),
          new URLStreamHandler() {
            @Override
            protected URLConnection openConnection(final URL url) {
              return new URLConnection(url) {
                @Override
                public void connect() {}

                @Override
                public InputStream getInputStream() {
                  return new ByteArrayInputStream(bytes);
                }
              };
            }
          }
        );
      } catch (final IOException e) {
        throw new IllegalStateException(e);
      }
    }

    @Override
    protected Enumeration<URL> findResources(final String name) {
      final var url = findResource(name);
      return url == null ? Collections.emptyEnumeration() : Collections.enumeration(List.of(url));
    }
  }
}
