package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.loadedApart;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import io.github.eschizoid.telescope.codegen.ProcessorHarness.Compilation;
import io.github.eschizoid.telescope.conversion.Mapper;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.Processor;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedAnnotationTypes;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.TypeElement;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.opentest4j.AssertionFailedError;

/**
 * Chains that reach a class another processor writes in the first round only through a hand-written
 * class extending it. The telescope processor owes reading what such a class inherits once the
 * written class exists, as it does for a {@code @Bridge} field, so each chain compiles with every
 * processor a build finds and its generated mapper converts as the runtime path does, over the
 * properties the classes inherit. A supertype nothing writes, or one written only in the final
 * round, is javac's error alone, and a class file whose supertype is missing from the class path is
 * refused on the chain that reaches it, naming the supertype. Every case names its classes with a
 * prefix of its own.
 *
 * <p>The processor reads a chain before such a supertype exists, so most cases here are finds: each
 * goes through {@link #assertFind}, which holds it to failing as it fails today and fails the test
 * once it answers as the rule says.
 */
class ChainWrittenSupertypeTest {

  private static final String PACKAGE = "io.github.eschizoid.telescope.codegen";

  private static final String IMPORTS = """
    package io.github.eschizoid.telescope.codegen;
    import static io.github.eschizoid.telescope.Telescope.map;
    import io.github.eschizoid.telescope.conversion.Mapper;
    """;

  /** The find of every case reading a chain before the supertype a later round writes exists. */
  private static final String READ_TOO_EARLY =
    "the processor reads the chain before the supertype another processor writes exists";

  @Test
  @DisplayName("a step through a getter of a class another processor writes converts")
  void aStepThroughAWrittenClass() {
    assertFind(READ_TOO_EARLY, "CwPathBase::getName does not take what CwPathSquad::lead gives", () -> {
      final var answers = bothPaths(
        Map.of(PACKAGE + ".CwPathPerson", "package " + PACKAGE + "; public class CwPathPerson extends CwPathBase {}"),
        "CwPathMappers",
        namedBean("CwPathBase"),
        ProcessorHarness.source(
          PACKAGE + ".CwPathMappers",
          IMPORTS +
            """
            class CwPathLead extends CwPathPerson {}
            record CwPathSquad(CwPathLead lead) {}
            record CwPathSquadDto(String leadName) {}
            public final class CwPathMappers {
              static final Mapper<CwPathSquad, CwPathSquadDto> M = map(CwPathSquad.class).to(CwPathSquadDto.class)
                .set(CwPathSquadDto::leadName).from(CwPathSquad::lead, CwPathBase::getName);
              static CwPathSquad sample() {
                final CwPathLead lead = new CwPathLead();
                lead.setName("Ada");
                return new CwPathSquad(lead);
              }
            }
            """
        )
      );
      assertEquals(List.of("CwPathSquadDto[leadName=Ada]", "CwPathSquadDto[leadName=Ada]"), answers);
    });
  }

  @Test
  @DisplayName("a step whose method a class inherits from a class another processor writes converts")
  void aStepInheritedFromAWrittenClass() {
    assertFind(READ_TOO_EARLY, "CwConvCase has no method upper", () -> {
      final var answers = bothPaths(
        Map.of(
          PACKAGE + ".CwConvTexts",
          "package " +
            PACKAGE +
            "; public class CwConvTexts { public static String upper(String s) { return s.toUpperCase(); } }"
        ),
        "CwConvMappers",
        ProcessorHarness.source(
          PACKAGE + ".CwConvMappers",
          IMPORTS +
            """
            class CwConvCase extends CwConvTexts {}
            record CwConvOrder(String name) {}
            record CwConvOrderDto(String name) {}
            public final class CwConvMappers {
              static final Mapper<CwConvOrder, CwConvOrderDto> M = map(CwConvOrder.class).to(CwConvOrderDto.class)
                .set(CwConvOrderDto::name).from(CwConvOrder::name, CwConvCase::upper);
              static CwConvOrder sample() { return new CwConvOrder("ada"); }
            }
            """
        )
      );
      assertEquals(List.of("CwConvOrderDto[name=ADA]", "CwConvOrderDto[name=ADA]"), answers);
    });
  }

  /**
   * The member type the holder inherits shares its simple name with a class of the package, which
   * the member type hides; looked up before the written class exists, the name finds the package's
   * class, which answers {@code hidden}.
   */
  @Test
  @DisplayName("a holder inheriting a member type through a class another processor writes converts through it")
  void aMemberTypeInheritedThroughAWrittenClass() {
    assertFind(READ_TOO_EARLY + ", and calls the package's class of the name", "name=hidden", () -> {
      final var answers = bothPaths(
        Map.of(
          PACKAGE + ".CwMemberHolder",
          "package " + PACKAGE + "; public class CwMemberHolder extends CwMemberBase {}"
        ),
        "CwMemberMappers",
        ProcessorHarness.source(
          PACKAGE + ".CwMemberMappers",
          IMPORTS +
            """
            class CwMemberBase {
              static final class CwMemberTexts {
                static String upper(String s) { return s.toUpperCase(); }
              }
            }
            final class CwMemberTexts {
              static String upper(String s) { return "hidden"; }
            }
            record CwMemberOrder(String name) {}
            record CwMemberOrderDto(String name) {}
            public final class CwMemberMappers extends CwMemberHolder {
              static final Mapper<CwMemberOrder, CwMemberOrderDto> M = map(CwMemberOrder.class).to(CwMemberOrderDto.class)
                .set(CwMemberOrderDto::name).from(CwMemberOrder::name, CwMemberTexts::upper);
              static CwMemberOrder sample() { return new CwMemberOrder("ada"); }
            }
            """
        )
      );
      assertEquals(List.of("CwMemberOrderDto[name=ADA]", "CwMemberOrderDto[name=ADA]"), answers);
    });
  }

  @Test
  @DisplayName("a source, a nested source, list elements and a nested target bean extending a written class convert")
  void classesExtendingAWrittenClassPairWhatTheyInherit() {
    assertFind(READ_TOO_EARLY, "nothing fills CwLitLeadDto.name from CwLitLead", () -> {
      final var answers = bothPaths(
        Map.of(PACKAGE + ".CwLitPerson", "package " + PACKAGE + "; public class CwLitPerson extends CwLitBase {}"),
        "CwLitMappers",
        namedBean("CwLitBase"),
        ProcessorHarness.source(
          PACKAGE + ".CwLitMappers",
          IMPORTS +
            """
            import java.util.List;
            class CwLitLead extends CwLitPerson {}
            class CwLitLeadOut extends CwLitPerson {}
            record CwLitLeadDto(String name) {}
            record CwLitLeadIn(String name) {}
            record CwLitSquad(CwLitLead lead, List<CwLitLead> all, CwLitLeadIn chief) {}
            record CwLitSquadDto(CwLitLeadDto lead, List<CwLitLeadDto> all, CwLitLeadOut chief) {}
            public final class CwLitMappers {
              static final Mapper<CwLitSquad, CwLitSquadDto> M = map(CwLitSquad.class).to(CwLitSquadDto.class);
              static CwLitSquad sample() {
                final CwLitLead lead = new CwLitLead();
                lead.setName("Ada");
                return new CwLitSquad(lead, List.of(lead), new CwLitLeadIn("Bo"));
              }
            }
            """
        )
      );
      final var owed = "CwLitSquadDto[lead=CwLitLeadDto[name=Ada], all=[CwLitLeadDto[name=Ada]], chief=CwLitBase[Bo]]";
      assertEquals(List.of(owed, owed), answers);
    });
  }

  @Test
  @DisplayName("a chain naming another whose pair reaches a class extending a written class converts through it")
  void aNamedMapperReachingAWrittenClass() {
    assertFind(READ_TOO_EARLY, "CwNbLead has no method getName", () -> {
      final var answers = bothPaths(
        Map.of(PACKAGE + ".CwNbPerson", "package " + PACKAGE + "; public class CwNbPerson extends CwNbBase {}"),
        "CwNbTeamMappers",
        namedBean("CwNbBase"),
        ProcessorHarness.source(
          PACKAGE + ".CwNbLead",
          "package " + PACKAGE + "; public class CwNbLead extends CwNbPerson {}"
        ),
        ProcessorHarness.source(
          PACKAGE + ".CwNbLeadDto",
          "package " + PACKAGE + "; public record CwNbLeadDto(String name) {}"
        ),
        ProcessorHarness.source(
          PACKAGE + ".CwNbLeadMappers",
          IMPORTS +
            """
            public final class CwNbLeadMappers {
              static final Mapper<CwNbLead, CwNbLeadDto> M = map(CwNbLead.class).to(CwNbLeadDto.class)
                .set(CwNbLeadDto::name).from(CwNbLead::getName, String::toUpperCase);
            }
            """
        ),
        ProcessorHarness.source(
          PACKAGE + ".CwNbTeamMappers",
          IMPORTS +
            """
            record CwNbTeam(CwNbLead lead) {}
            record CwNbTeamDto(CwNbLeadDto lead) {}
            public final class CwNbTeamMappers {
              static final Mapper<CwNbTeam, CwNbTeamDto> M = map(CwNbTeam.class).to(CwNbTeamDto.class)
                .set(CwNbTeamDto::lead).from(CwNbTeam::lead, CwNbLeadMappers.M);
              static CwNbTeam sample() {
                final CwNbLead lead = new CwNbLead();
                lead.setName("Ada");
                return new CwNbTeam(lead);
              }
            }
            """
        )
      );
      assertEquals(
        List.of("CwNbTeamDto[lead=CwNbLeadDto[name=ADA]]", "CwNbTeamDto[lead=CwNbLeadDto[name=ADA]]"),
        answers
      );
    });
  }

  @Test
  @DisplayName("a chain beside one reaching a class extending a written class converts, as that one does")
  void aChainBesideADeferredOne() {
    assertFind(READ_TOO_EARLY, "CwSibBase::getName does not take what CwSibSquad::lead gives", () -> {
      final var answers = bothPaths(
        Map.of(PACKAGE + ".CwSibPerson", "package " + PACKAGE + "; public class CwSibPerson extends CwSibBase {}"),
        "CwSibMappers",
        namedBean("CwSibBase"),
        ProcessorHarness.source(
          PACKAGE + ".CwSibMappers",
          IMPORTS +
            """
            record CwSibPlain(String name) {}
            record CwSibPlainDto(String name) {}
            class CwSibLead extends CwSibPerson {}
            record CwSibSquad(CwSibLead lead) {}
            record CwSibSquadDto(String leadName) {}
            public final class CwSibMappers {
              static final Mapper<CwSibPlain, CwSibPlainDto> PLAIN = map(CwSibPlain.class).to(CwSibPlainDto.class);
              static final Mapper<CwSibSquad, CwSibSquadDto> M = map(CwSibSquad.class).to(CwSibSquadDto.class)
                .set(CwSibSquadDto::leadName).from(CwSibSquad::lead, CwSibBase::getName);
              static CwSibSquad sample() {
                final CwSibLead lead = new CwSibLead();
                lead.setName("Ada");
                return new CwSibSquad(lead);
              }
            }
            """
        )
      );
      assertEquals(List.of("CwSibSquadDto[leadName=Ada]", "CwSibSquadDto[leadName=Ada]"), answers);
    });
  }

  @Test
  @DisplayName("a holder extending a class nothing writes reports only javac's own errors")
  void aMissingSupertypeOfTheHolderIsJavacsErrorAlone() {
    assertOnlyJavacErrors(
      ProcessorHarness.source(
        PACKAGE + ".CwTypoMappers",
        IMPORTS +
          """
          record CwTypoOrder(String name) {}
          record CwTypoOrderDto(String name) {}
          final class CwTypoMappers extends CwTypoHolderTypo {
            static final Mapper<CwTypoOrder, CwTypoOrderDto> M = map(CwTypoOrder.class).to(CwTypoOrderDto.class)
              .set(CwTypoOrderDto::name).from(CwTypoOrder::name, String::toUpperCase);
          }
          """
      )
    );
  }

  @Test
  @DisplayName("a mapped class extending a class nothing writes reports only javac's own errors")
  void aMissingSupertypeOfAMappedClassIsJavacsErrorAlone() {
    assertFind(
      "the processor adds a refusal of its own beside javac's error",
      "CwMissBase::getName does not take what CwMissSquad::lead gives",
      () ->
        assertOnlyJavacErrors(
          namedBean("CwMissBase"),
          ProcessorHarness.source(
            PACKAGE + ".CwMissMappers",
            IMPORTS +
              """
              class CwMissLead extends CwMissBsae {}
              record CwMissSquad(CwMissLead lead) {}
              record CwMissSquadDto(String leadName) {}
              final class CwMissMappers {
                static final Mapper<CwMissSquad, CwMissSquadDto> M = map(CwMissSquad.class).to(CwMissSquadDto.class)
                  .set(CwMissSquadDto::leadName).from(CwMissSquad::lead, CwMissBase::getName);
              }
              """
          )
        )
    );
  }

  @Test
  @DisplayName("a supertype another processor writes only in the final round is reported by javac alone")
  void aSupertypeWrittenInTheFinalRound() {
    final var processors = new ArrayList<Processor>();
    ServiceLoader.load(Processor.class, ChainWrittenSupertypeTest.class.getClassLoader()).forEach(processors::add);
    processors.add(
      new WritesInTheFinalRound(
        Map.of(PACKAGE + ".CwLastPerson", "package " + PACKAGE + "; public class CwLastPerson extends CwLastBase {}")
      )
    );
    final var compilation = ProcessorHarness.compileFully(
      processors,
      List.of(),
      namedBean("CwLastBase"),
      ProcessorHarness.source(
        PACKAGE + ".CwLastMappers",
        IMPORTS +
          """
          class CwLastLead extends CwLastPerson {}
          record CwLastLeadDto(String name) {}
          public final class CwLastMappers {
            static final Mapper<CwLastLead, CwLastLeadDto> M = map(CwLastLead.class).to(CwLastLeadDto.class);
          }
          """
      )
    );
    assertFind(READ_TOO_EARLY + ", and refuses it", "nothing fills CwLastLeadDto.name", () ->
      assertEquals(List.of("4: cannot find symbol\n  symbol: class CwLastPerson"), errors(compilation))
    );
  }

  @Test
  @DisplayName("a class file whose supertype is not on the class path is refused on the chain that reaches it")
  void aClassFileWithAMissingSupertype() throws IOException {
    final var classPath = List.of(
      "-classpath",
      libraryWithoutItsBase("cwcp") + File.pathSeparator + System.getProperty("java.class.path")
    );
    for (final var holder : List.of(
      """
      record CwCpLeadDto(String name) {}
      public final class CwCpMappers {
        static final Mapper<cwcp.Lead, CwCpLeadDto> M = map(cwcp.Lead.class).to(CwCpLeadDto.class);
      }
      """,
      """
      record CwCpLeadDto(String name) {}
      record CwCpSquad(cwcp.Lead lead) {}
      record CwCpSquadDto(CwCpLeadDto lead) {}
      public final class CwCpMappers {
        static final Mapper<CwCpSquad, CwCpSquadDto> M = map(CwCpSquad.class).to(CwCpSquadDto.class);
      }
      """
    )) {
      final var compilation = compile(
        Map.of(),
        true,
        classPath,
        ProcessorHarness.source(PACKAGE + ".CwCpMappers", IMPORTS + holder)
      );
      final var found = errors(compilation);
      assertFind(
        "the processor refuses the chain as filling nothing, not for the supertype it cannot read",
        "nothing fills CwCpLeadDto.name from Lead",
        () ->
          assertTrue(
            found.size() == 1 && found.getFirst().contains("CwCpMappers.M") && found.getFirst().contains("cwcp.Base"),
            found::toString
          )
      );
    }
  }

  /**
   * {@code owed}, the assertion of what the rule says, still failing with a message holding {@code
   * signature}, the mark of the find; the test fails once {@code owed} holds, so the find is taken
   * out when it is fixed.
   */
  private static void assertFind(final String find, final String signature, final Executable owed) {
    try {
      owed.execute();
    } catch (final AssertionFailedError e) {
      assertTrue(
        String.valueOf(e.getMessage()).contains(signature),
        () -> find + ": fails otherwise now: " + e.getMessage()
      );
      return;
    } catch (final Throwable e) {
      throw new AssertionError(find + ": fails otherwise now", e);
    }
    fail(find + ": answers as the rule says now; take the find out");
  }

  /**
   * {@code sources} compiled after a processor writing {@code written}, once with every processor a
   * build finds and once with none other, and what {@code mappers.M} converts {@code
   * mappers.sample()} to on each, the generated path first; the generated path owes a class
   * generated for the chain.
   */
  private static List<String> bothPaths(
    final Map<String, String> written,
    final String mappers,
    final JavaFileObject... sources
  ) throws ReflectiveOperationException {
    final var generated = compile(written, true, List.of(), sources);
    final var plain = compile(written, false, List.of(), sources);
    assertTrue(generated.success(), generated::errorMessages);
    assertTrue(plain.success(), plain::errorMessages);
    assertTrue(
      generated
        .generated()
        .keySet()
        .stream()
        .anyMatch(name -> name.endsWith(mappers + "_M")),
      () -> "no mapper was generated for " + mappers + ".M: " + generated.generated().keySet()
    );
    return List.of(sample(generated, mappers), sample(plain, mappers));
  }

  @SuppressWarnings("unchecked")
  private static String sample(final Compilation compilation, final String mappers)
    throws ReflectiveOperationException {
    final var classes = loadedApart(compilation);
    final var holder = classes.get(PACKAGE + "." + mappers);
    final var sample = holder.getDeclaredMethod("sample");
    sample.setAccessible(true);
    final var field = holder.getDeclaredField("M");
    field.setAccessible(true);
    return String.valueOf(((Mapper<Object, Object>) field.get(null)).map(sample.invoke(null)));
  }

  /**
   * Asserts {@code sources} compiled with every processor fail with exactly the errors javac
   * reports with no processor, with no warning about a file written in the last round.
   */
  private static void assertOnlyJavacErrors(final JavaFileObject... sources) {
    final var withProcessors = compile(Map.of(), true, List.of(), sources);
    final var javacAlone = ProcessorHarness.compileFully(List.of(), List.of(), sources);
    assertFalse(javacAlone.success(), "the sources compile without any processor");
    assertEquals(errors(javacAlone), errors(withProcessors));
    assertTrue(
      withProcessors
        .diagnostics()
        .stream()
        .noneMatch(d -> d.getMessage(Locale.ROOT).contains("created in the last round")),
      withProcessors::errorMessages
    );
  }

  private static List<String> errors(final Compilation compilation) {
    return compilation
      .diagnostics()
      .stream()
      .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
      .map(d -> d.getLineNumber() + ": " + d.getMessage(Locale.ROOT))
      .toList();
  }

  /**
   * {@code sources} compiled with {@code options} after a processor writing {@code written}, with
   * every processor a build finds where {@code processors}.
   */
  private static Compilation compile(
    final Map<String, String> written,
    final boolean processors,
    final List<String> options,
    final JavaFileObject... sources
  ) {
    final var all = new ArrayList<Processor>();
    all.add(new WritesInTheFirstRound(written));
    if (processors) {
      ServiceLoader.load(Processor.class, ChainWrittenSupertypeTest.class.getClassLoader()).forEach(all::add);
    }
    return ProcessorHarness.compileFully(all, options, sources);
  }

  /** A public bean named {@code simpleName} with a {@code name} property. */
  private static JavaFileObject namedBean(final String simpleName) {
    return ProcessorHarness.source(
      PACKAGE + "." + simpleName,
      "package " +
        PACKAGE +
        ";\npublic class " +
        simpleName +
        " {\n  private String name;\n  public String getName() { return name; }\n" +
        "  public void setName(String v) { name = v; }\n  public String toString() { return \"" +
        simpleName +
        "[\" + name + \"]\"; }\n}\n"
    );
  }

  /**
   * A directory of class files holding {@code library}{@code .Lead}, which extends {@code
   * library}{@code .Base}, a bean with a name, without the class file of {@code Base}.
   */
  private static Path libraryWithoutItsBase(final String library) throws IOException {
    final var sources = Files.createTempDirectory(library + "-src");
    final var classes = Files.createTempDirectory(library + "-classes");
    final var base = sources.resolve("Base.java");
    final var lead = sources.resolve("Lead.java");
    Files.writeString(
      base,
      "package " +
        library +
        "; public class Base { private String name; public String getName() { return name; }" +
        " public void setName(String v) { name = v; } }"
    );
    Files.writeString(lead, "package " + library + "; public class Lead extends Base {}");
    assertEquals(
      0,
      ToolProvider.getSystemJavaCompiler().run(
        null,
        null,
        null,
        "-d",
        classes.toString(),
        base.toString(),
        lead.toString()
      )
    );
    Files.delete(classes.resolve(library).resolve("Base.class"));
    return classes;
  }

  /**
   * Writes classes, by binary name, in the final round only, as another processor on the path may.
   */
  @SupportedAnnotationTypes("*")
  private static final class WritesInTheFinalRound extends AbstractProcessor {

    private final Map<String, String> sources;

    WritesInTheFinalRound(final Map<String, String> sources) {
      this.sources = sources;
    }

    @Override
    public SourceVersion getSupportedSourceVersion() {
      return SourceVersion.latestSupported();
    }

    @Override
    public boolean process(final Set<? extends TypeElement> annotations, final RoundEnvironment env) {
      if (!env.processingOver()) return false;
      for (final var source : sources.entrySet()) {
        try (Writer out = processingEnv.getFiler().createSourceFile(source.getKey()).openWriter()) {
          out.write(source.getValue());
        } catch (final IOException e) {
          throw new UncheckedIOException(e);
        }
      }
      return false;
    }
  }
}
