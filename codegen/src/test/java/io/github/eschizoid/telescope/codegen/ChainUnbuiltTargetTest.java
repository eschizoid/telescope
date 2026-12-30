package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.loadedApart;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.sourcesOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A class a chain has to build and cannot: a class of the JDK, which no one can give a way to be
 * built, and a class whose builder has no method for a property. Each is refused alike by the
 * processor and by the runtime path, with lines that work, and the first of them, written in, makes
 * the chain convert on both paths.
 */
class ChainUnbuiltTargetTest {

  /** The models: a target holding a {@code java.net.URL} its source holds as a record. */
  private static final String[] URL_MODELS = {
    "$.Ref",
    "public record Ref(String protocol, String host) {}",
    "$.Src",
    "public record Src(String name, Ref link) {}",
    "$.Tgt",
    "public record Tgt(String name, java.net.URL link) {}",
    "$.Links",
    "public class Links {\n" +
    "  public static java.net.URL url(final Ref r) {\n" +
    "    try {\n" +
    "      return java.net.URI.create(r.protocol() + \"://\" + r.host()).toURL();\n" +
    "    } catch (final java.net.MalformedURLException e) {\n" +
    "      throw new IllegalArgumentException(e);\n" +
    "    }\n" +
    "  }\n" +
    "}",
  };

  private static final String URL_REFUSED =
    "M.R cannot make a URL for Tgt.link: telescope builds no class of the JDK from the properties of another\n" +
    "\n" +
    "    Src.link  Ref\n" +
    "    Tgt.link  URL\n" +
    "\n" +
    "    Write  .set(Tgt::link).from(Src::link, …)  a step of yours that makes the URL";

  @Test
  @DisplayName("a JDK class nothing can build is refused alike on both paths, told to make it in a step, which works")
  void aJdkClassIsMadeInAStep() throws ReflectiveOperationException {
    final var refused = holder("map(Src.class).to(Tgt.class)");
    assertEquals(List.of(URL_REFUSED, URL_REFUSED), refusals(PACKAGE + ".cutu0", join(URL_MODELS, refused)));
    final var stepped = holder("map(Src.class).to(Tgt.class).set(Tgt::link).from(Src::link, Links::url)");
    for (final var answer : converted(PACKAGE + ".cutu1", join(URL_MODELS, stepped), "Ref")) {
      assertEquals("Tgt[name=n, link=http://h]", answer);
    }
  }

  /** The models: a target built through a builder with no method for {@code z}, held below. */
  private static final String[] BUILDER_MODELS = {
    "$.N",
    "public record N(String z) {}",
    "$.Src",
    "public record Src(N v) {}",
    "$.Built",
    "public class Built {\n" +
    "  String z;\n" +
    "  Built() {}\n" +
    "  public String getZ() { return z; }\n" +
    "  public static B builder() { return new B(); }\n" +
    "  public static class B { public Built build() { return new Built(); } }\n" +
    "}",
    "$.Tgt",
    "public record Tgt(Built v) {}",
  };

  private static final String BUILDER_REFUSED =
    "M.R cannot build Built: its builder has no method for z\n" +
    "\n" +
    "    B  has no z\n" +
    "\n" +
    "    Write  public B z(… z)  in B\n" +
    "    or     …                a constructor of every property of Built, or setters";

  @Test
  @DisplayName("a builder with no method for a property is refused alike on both paths, told to add the method")
  void aBuilderIsToldToAddTheMethod() throws ReflectiveOperationException {
    assertEquals(
      List.of(BUILDER_REFUSED, BUILDER_REFUSED),
      refusals(PACKAGE + ".cutb0", join(BUILDER_MODELS, holder("map(Src.class).to(Tgt.class)")))
    );
  }

  /** The class {@code M} holding the chain {@code chain} as its field {@code R}. */
  private static String[] holder(final String chain) {
    return new String[] {
      "$.M",
      "import static io.github.eschizoid.telescope.Telescope.map;\n" +
      "public class M {\n" +
      "  public static final io.github.eschizoid.telescope.conversion.Mapper<Src, Tgt> R = " +
      chain +
      ";\n" +
      "}",
    };
  }

  private static String[] join(final String[] first, final String[] second) {
    final var out = new String[first.length + second.length];
    System.arraycopy(first, 0, out, 0, first.length);
    System.arraycopy(second, 0, out, first.length, second.length);
    return out;
  }

  /**
   * What the processor refuses the chain with, in {@code q}, and what the runtime path refuses it
   * with on first use, in a package of its own.
   */
  @SuppressWarnings("unchecked")
  private static List<String> refusals(final String q, final String[] files) throws ReflectiveOperationException {
    final var processed = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of("-parameters"),
      sourcesOf(q, files)
    );
    assertFalse(processed.success(), "the processor took the chain");
    final var generated = processed.errors().getFirst().getMessage(Locale.ROOT).replace(q + ".", "");
    final var plain = ProcessorHarness.compileFully(List.of(), List.of("-parameters"), sourcesOf(q + "r", files));
    assertTrue(plain.success(), plain::errorMessages);
    final var classes = loadedApart(plain);
    String runtime = null;
    try {
      final var mapper = (Mapper<Object, Object>) classes.get(q + "r.M").getField("R").get(null);
      final var src = classes.get(q + "r.Src").getConstructors()[0];
      mapper.map(src.newInstance(new Object[src.getParameterCount()]));
    } catch (final ExceptionInInitializerError e) {
      runtime = e.getCause().getMessage();
    } catch (final RuntimeException e) {
      runtime = e.getMessage();
    }
    return List.of(generated, String.valueOf(runtime).replace(q + "r.", ""));
  }

  /**
   * What the chain makes of {@code Src("n", Ref("http", "h"))} on both paths, the generated first,
   * in {@code q}; {@code ref} is the class the source's link is.
   */
  @SuppressWarnings("unchecked")
  private static List<String> converted(final String q, final String[] files, final String ref)
    throws ReflectiveOperationException {
    final var processed = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of("-parameters"),
      sourcesOf(q, files)
    );
    assertTrue(processed.success(), processed::errorMessages);
    final var plain = ProcessorHarness.compileFully(List.of(), List.of("-parameters"), sourcesOf(q + "r", files));
    assertTrue(plain.success(), plain::errorMessages);
    final var answers = new java.util.ArrayList<String>();
    for (final var compiled : List.of(processed, plain)) {
      final var classes = loadedApart(compiled);
      final var p = compiled == processed ? q : q + "r";
      final var link = classes.get(p + "." + ref).getConstructors()[0].newInstance("http", "h");
      final var input = classes.get(p + ".Src").getConstructors()[0].newInstance("n", link);
      final var mapper = (Mapper<Object, Object>) classes.get(p + ".M").getField("R").get(null);
      answers.add(String.valueOf(mapper.map(input)));
    }
    return answers;
  }
}
