package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.codegen.ProcessorHarness.Compilation;
import io.github.eschizoid.telescope.conversion.BridgeFn;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.lang.invoke.MethodHandles;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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

/**
 * {@code @Bridge} fields that reach a class another processor writes in the first round only
 * through a hand-written class extending it: each compiles with every telescope processor on the
 * path, and the bridge it generates converts a value as the hand-written classes say. Every case
 * names its classes with a prefix of its own, because one loader holds them all.
 */
class WrittenSupertypeRowsTest {

  private static final String PACKAGE = "io.github.eschizoid.telescope.codegen";

  private static final String CLASS_PATH = System.getProperty("java.class.path");

  private static final String IMPORTS = """
    package io.github.eschizoid.telescope.codegen;
    import static io.github.eschizoid.telescope.Telescope.path;
    import static io.github.eschizoid.telescope.mapping.Mapping.*;
    import io.github.eschizoid.telescope.Telescope;
    import io.github.eschizoid.telescope.annotations.Bridge;
    import io.github.eschizoid.telescope.conversion.*;
    """;

  @Test
  @DisplayName("a path through a class extending a class another processor writes compiles and converts")
  void pathThroughAClassExtendingAWrittenClass() throws ReflectiveOperationException {
    final var compilation = compileWritingFirst(
      Map.of(PACKAGE + ".GsPathPerson", "package " + PACKAGE + "; public class GsPathPerson extends GsPathBase {}"),
      namedBean("GsPathBase"),
      ProcessorHarness.source(
        PACKAGE + ".GsPathMappers",
        IMPORTS +
          """
          class GsPathLead extends GsPathPerson {}
          record GsPathSquad(GsPathLead lead) {}
          record GsPathSquadDto(String leadName) {}
          public final class GsPathMappers {
            @Bridge
            static final Mapper<GsPathSquad, GsPathSquadDto> M = Telescope.mapperForward(
              GsPathSquad.class, GsPathSquadDto.class,
              to(path(GsPathSquad::lead, GsPathBase::getName), GsPathSquadDto::leadName));
            static GsPathSquad sample() {
              final GsPathLead lead = new GsPathLead();
              lead.setName("Ada");
              return new GsPathSquad(lead);
            }
          }
          """
      )
    );
    assertEquals(
      "GsPathSquadDto[leadName=Ada]",
      forwardSample(compilation, "GsPathMappers", "GsPathSquad", "GsPathSquadDto")
    );
  }

  @Test
  @DisplayName("a converter whose method a class inherits from a class another processor writes compiles and converts")
  void converterInheritedFromAWrittenClass() throws ReflectiveOperationException {
    final var compilation = compileWritingFirst(
      Map.of(
        PACKAGE + ".GsConvTexts",
        "package " +
          PACKAGE +
          "; public class GsConvTexts { public static String upper(String s) { return s.toUpperCase(); } }"
      ),
      ProcessorHarness.source(
        PACKAGE + ".GsConvMappers",
        IMPORTS +
          """
          class GsConvCase extends GsConvTexts {}
          record GsConvOrder(String name) {}
          record GsConvOrderDto(String name) {}
          public final class GsConvMappers {
            @Bridge
            static final Mapper<GsConvOrder, GsConvOrderDto> M = Telescope.mapperForward(
              GsConvOrder.class, GsConvOrderDto.class,
              toOneWay(GsConvOrder::name, GsConvOrderDto::name, GsConvCase::upper));
            static GsConvOrder sample() { return new GsConvOrder("ada"); }
          }
          """
      )
    );
    assertEquals(
      "GsConvOrderDto[name=ADA]",
      forwardSample(compilation, "GsConvMappers", "GsConvOrder", "GsConvOrderDto")
    );
  }

  /**
   * The member type the mapper class inherits shares its simple name with a class of the package,
   * which the member type hides; looked up before the written class exists, the name finds the
   * package's class.
   */
  @Test
  @DisplayName("a mapper class inheriting a member type through a class another processor writes compiles and converts")
  void memberTypeInheritedThroughAWrittenClass() throws ReflectiveOperationException {
    final var compilation = compileWritingFirst(
      Map.of(
        PACKAGE + ".GsMemberHolder",
        "package " + PACKAGE + "; public class GsMemberHolder extends GsMemberBase {}"
      ),
      ProcessorHarness.source(
        PACKAGE + ".GsMemberMappers",
        IMPORTS +
          """
          class GsMemberBase {
            static final class GsMemberTexts {
              static String upper(String s) { return s.toUpperCase(); }
            }
          }
          final class GsMemberTexts {
            static String upper(String s) { return "hidden"; }
          }
          record GsMemberOrder(String name) {}
          record GsMemberOrderDto(String name) {}
          public final class GsMemberMappers extends GsMemberHolder {
            @Bridge
            static final Mapper<GsMemberOrder, GsMemberOrderDto> M = Telescope.mapperForward(
              GsMemberOrder.class, GsMemberOrderDto.class,
              toOneWay(GsMemberOrder::name, GsMemberOrderDto::name, GsMemberTexts::upper));
            static GsMemberOrder sample() { return new GsMemberOrder("ada"); }
          }
          """
      )
    );
    assertEquals(
      "GsMemberOrderDto[name=ADA]",
      forwardSample(compilation, "GsMemberMappers", "GsMemberOrder", "GsMemberOrderDto")
    );
  }

  @Test
  @DisplayName("a source extending a class another processor writes pairs the properties it inherits")
  void sourceExtendingAWrittenClass() throws ReflectiveOperationException {
    final var compilation = compileWritingFirst(
      Map.of(PACKAGE + ".GsLitPerson", "package " + PACKAGE + "; public class GsLitPerson extends GsLitBase {}"),
      namedBean("GsLitBase"),
      ProcessorHarness.source(
        PACKAGE + ".GsLitMappers",
        IMPORTS +
          """
          class GsLitLead extends GsLitPerson {}
          record GsLitLeadDto(String name) {}
          public final class GsLitMappers {
            @Bridge
            static final Mapper<GsLitLead, GsLitLeadDto> M = Telescope.mapperForward(
              GsLitLead.class, GsLitLeadDto.class);
            static GsLitLead sample() {
              final GsLitLead lead = new GsLitLead();
              lead.setName("Ada");
              return lead;
            }
          }
          """
      )
    );
    assertEquals("GsLitLeadDto[name=Ada]", forwardSample(compilation, "GsLitMappers", "GsLitLead", "GsLitLeadDto"));
  }

  @Test
  @DisplayName("a nested pair of a class extending a class another processor writes pairs the properties it inherits")
  void nestedPairOfAClassExtendingAWrittenClass() throws ReflectiveOperationException {
    final var compilation = compileWritingFirst(
      Map.of(PACKAGE + ".GsNestPerson", "package " + PACKAGE + "; public class GsNestPerson extends GsNestBase {}"),
      namedBean("GsNestBase"),
      ProcessorHarness.source(
        PACKAGE + ".GsNestMappers",
        IMPORTS +
          """
          class GsNestLead extends GsNestPerson {}
          record GsNestLeadDto(String name) {}
          record GsNestSquad(GsNestLead lead) {}
          record GsNestSquadDto(GsNestLeadDto lead) {}
          public final class GsNestMappers {
            @Bridge
            static final Mapper<GsNestSquad, GsNestSquadDto> M = Telescope.mapperForward(
              GsNestSquad.class, GsNestSquadDto.class);
            static GsNestSquad sample() {
              final GsNestLead lead = new GsNestLead();
              lead.setName("Ada");
              return new GsNestSquad(lead);
            }
          }
          """
      )
    );
    assertEquals(
      "GsNestSquadDto[lead=GsNestLeadDto[name=Ada]]",
      forwardSample(compilation, "GsNestMappers", "GsNestSquad", "GsNestSquadDto")
    );
  }

  @Test
  @DisplayName(
    "the elements of a list of a class extending a class another processor writes pair the properties they inherit"
  )
  void listElementsOfAClassExtendingAWrittenClass() throws ReflectiveOperationException {
    final var compilation = compileWritingFirst(
      Map.of(PACKAGE + ".GsElemPerson", "package " + PACKAGE + "; public class GsElemPerson extends GsElemBase {}"),
      namedBean("GsElemBase"),
      ProcessorHarness.source(
        PACKAGE + ".GsElemMappers",
        IMPORTS +
          """
          import java.util.List;
          class GsElemLead extends GsElemPerson {}
          record GsElemLeadDto(String name) {}
          record GsElemSquad(List<GsElemLead> leads) {}
          record GsElemSquadDto(List<GsElemLeadDto> leads) {}
          public final class GsElemMappers {
            @Bridge
            static final Mapper<GsElemSquad, GsElemSquadDto> M = Telescope.mapperForward(
              GsElemSquad.class, GsElemSquadDto.class);
            static GsElemSquad sample() {
              final GsElemLead lead = new GsElemLead();
              lead.setName("Ada");
              return new GsElemSquad(List.of(lead));
            }
          }
          """
      )
    );
    assertEquals(
      "GsElemSquadDto[leads=[GsElemLeadDto[name=Ada]]]",
      forwardSample(compilation, "GsElemMappers", "GsElemSquad", "GsElemSquadDto")
    );
  }

  @Test
  @DisplayName(
    "a nested target bean extending a class another processor writes is filled through the setters it inherits"
  )
  void nestedTargetBeanExtendingAWrittenClass() throws ReflectiveOperationException {
    final var compilation = compileWritingFirst(
      Map.of(PACKAGE + ".GsOutPerson", "package " + PACKAGE + "; public class GsOutPerson extends GsOutBase {}"),
      namedBean("GsOutBase"),
      ProcessorHarness.source(
        PACKAGE + ".GsOutMappers",
        IMPORTS +
          """
          record GsOutLead(String name) {}
          class GsOutLeadOut extends GsOutPerson {}
          record GsOutSquad(GsOutLead lead) {}
          record GsOutSquadDto(GsOutLeadOut lead) {}
          public final class GsOutMappers {
            @Bridge
            static final Mapper<GsOutSquad, GsOutSquadDto> M = Telescope.mapperForward(
              GsOutSquad.class, GsOutSquadDto.class);
            static GsOutSquad sample() { return new GsOutSquad(new GsOutLead("Ada")); }
          }
          """
      )
    );
    assertEquals(
      "GsOutSquadDto[lead=GsOutBase[Ada]]",
      forwardSample(compilation, "GsOutMappers", "GsOutSquad", "GsOutSquadDto")
    );
  }

  /**
   * Two fields: one whose own rows reach the class extending the written one, and one whose pair
   * reaches the first one's pair through a property.
   */
  @Test
  @DisplayName("a field whose pair reaches another field's pair through a class extending a written class converts")
  void neighbourReachingAPairThroughAWrittenClass() throws ReflectiveOperationException {
    final var compilation = compileWritingFirst(
      Map.of(PACKAGE + ".GsNbPerson", "package " + PACKAGE + "; public class GsNbPerson extends GsNbBase {}"),
      namedBean("GsNbBase"),
      ProcessorHarness.source(
        PACKAGE + ".GsNbLeadMappers",
        IMPORTS +
          """
          class GsNbLead extends GsNbPerson {}
          record GsNbLeadDto(String name) {}
          public final class GsNbLeadMappers {
            @Bridge
            static final Mapper<GsNbLead, GsNbLeadDto> M = Telescope.mapperForward(
              GsNbLead.class, GsNbLeadDto.class,
              toOneWay(GsNbLead::getName, GsNbLeadDto::name, String::toUpperCase));
          }
          """
      ),
      ProcessorHarness.source(
        PACKAGE + ".GsNbTeamMappers",
        IMPORTS +
          """
          record GsNbTeam(GsNbLead lead) {}
          record GsNbTeamDto(GsNbLeadDto lead) {}
          public final class GsNbTeamMappers {
            @Bridge
            static final Mapper<GsNbTeam, GsNbTeamDto> M = Telescope.mapperForward(
              GsNbTeam.class, GsNbTeamDto.class);
            static GsNbTeam sample() {
              final GsNbLead lead = new GsNbLead();
              lead.setName("Ada");
              return new GsNbTeam(lead);
            }
          }
          """
      )
    );
    assertEquals(
      "GsNbTeamDto[lead=GsNbLeadDto[name=ADA]]",
      forwardSample(compilation, "GsNbTeamMappers", "GsNbTeam", "GsNbTeamDto")
    );
  }

  @Test
  @DisplayName("a mapper class extending a class nothing writes reports only javac's own errors")
  void mapperClassExtendingAMissingClass() {
    assertOnlyJavacErrors(
      ProcessorHarness.source(
        PACKAGE + ".GsTypoMappers",
        IMPORTS +
          """
          record GsTypoOrder(String name) {}
          record GsTypoOrderDto(String name) {}
          final class GsTypoMappers extends GsTypoHolderTypo {
            @Bridge
            static final Mapper<GsTypoOrder, GsTypoOrderDto> M = Telescope.mapperForward(
              GsTypoOrder.class, GsTypoOrderDto.class,
              toOneWay(GsTypoOrder::name, GsTypoOrderDto::name, String::toUpperCase));
          }
          """
      )
    );
  }

  @Test
  @DisplayName("a mapped class extending a class nothing writes reports only javac's own errors")
  void mappedClassExtendingAMissingClass() {
    assertOnlyJavacErrors(
      namedBean("GsMissBase"),
      ProcessorHarness.source(
        PACKAGE + ".GsMissMappers",
        IMPORTS +
          """
          class GsMissLead extends GsMissBsae {}
          record GsMissSquad(GsMissLead lead) {}
          record GsMissSquadDto(String leadName) {}
          final class GsMissMappers {
            @Bridge
            static final Mapper<GsMissSquad, GsMissSquadDto> M = Telescope.mapperForward(
              GsMissSquad.class, GsMissSquadDto.class,
              to(path(GsMissSquad::lead, GsMissBase::getName), GsMissSquadDto::leadName));
          }
          """
      )
    );
  }

  @Test
  @DisplayName("a class file whose supertype is not on the class path is reported on the field that reaches it")
  void classFileWithAMissingSupertype() throws IOException {
    final var classPath = List.of("-classpath", libraryWithoutItsBase("gscp") + File.pathSeparator + CLASS_PATH);
    final var direct = compile(
      Map.of(),
      List.of(),
      classPath,
      ProcessorHarness.source(
        PACKAGE + ".GsCpMappers",
        IMPORTS +
          """
          record GsCpLeadDto(String name) {}
          public final class GsCpMappers {
            @Bridge
            static final Mapper<gscp.Lead, GsCpLeadDto> M = Telescope.mapperForward(
              gscp.Lead.class, GsCpLeadDto.class);
          }
          """
      )
    );
    assertEquals(List.of(notOnTheClassPath(10, "GsCpMappers", "gscp")), errors(direct));
    final var nested = compile(
      Map.of(),
      List.of(),
      classPath,
      ProcessorHarness.source(
        PACKAGE + ".GsCpNestMappers",
        IMPORTS +
          """
          record GsCpNestLeadDto(String name) {}
          record GsCpNestSquad(gscp.Lead lead) {}
          record GsCpNestSquadDto(GsCpNestLeadDto lead) {}
          public final class GsCpNestMappers {
            @Bridge
            static final Mapper<GsCpNestSquad, GsCpNestSquadDto> M = Telescope.mapperForward(
              GsCpNestSquad.class, GsCpNestSquadDto.class);
          }
          """
      )
    );
    assertEquals(List.of(notOnTheClassPath(12, "GsCpNestMappers", "gscp")), errors(nested));
  }

  @Test
  @DisplayName("a supertype another processor writes only in the final round is reported by javac alone")
  void supertypeWrittenInTheFinalRound() {
    final var compilation = compile(
      Map.of(),
      List.of(
        new WritesInTheFinalRound(
          Map.of(PACKAGE + ".GsLastPerson", "package " + PACKAGE + "; public class GsLastPerson extends GsLastBase {}")
        )
      ),
      List.of(),
      namedBean("GsLastBase"),
      ProcessorHarness.source(
        PACKAGE + ".GsLastMappers",
        IMPORTS +
          """
          class GsLastLead extends GsLastPerson {}
          record GsLastLeadDto(String name) {}
          public final class GsLastMappers {
            @Bridge
            static final Mapper<GsLastLead, GsLastLeadDto> M = Telescope.mapperForward(
              GsLastLead.class, GsLastLeadDto.class);
          }
          """
      )
    );
    assertEquals(List.of("7: cannot find symbol\n  symbol: class GsLastPerson"), errors(compilation));
  }

  /**
   * The error on the field {@code M} of {@code mappers}, on {@code line}, naming {@code library}'s
   * missing base.
   */
  private static String notOnTheClassPath(final int line, final String mappers, final String library) {
    return (
      line +
      ": @Bridge field " +
      mappers +
      ".M reaches " +
      library +
      ".Lead, whose supertype " +
      library +
      ".Base is not on the class path, so the processor cannot read what " +
      library +
      ".Lead inherits and generates no bridge; put " +
      library +
      ".Base on the class path"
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
    final var compiled = ToolProvider.getSystemJavaCompiler().run(
      null,
      null,
      null,
      "-d",
      classes.toString(),
      base.toString(),
      lead.toString()
    );
    assertEquals(0, compiled);
    Files.delete(classes.resolve(library).resolve("Base.class"));
    return classes;
  }

  /**
   * One field reaching nothing incomplete, in a class of its own and over a type that refers to
   * itself, and one reaching a class whose supertype another processor writes in the first round,
   * with a navigator on the first's source, which hops through its bridge, and a class naming both
   * bridges in a method signature.
   */
  @Test
  @DisplayName("a field reaching nothing incomplete is written in its first round, and a deferred one a round later")
  void roundsTheBridgesAreWrittenIn() throws ReflectiveOperationException {
    final var rounds = new FirstRoundSeen(
      List.of(PACKAGE + ".GsRndPlainToGsRndPlainDtoBridge", PACKAGE + ".GsRndSquadToGsRndSquadDtoBridge")
    );
    final var compilation = compile(
      Map.of(PACKAGE + ".GsRndPerson", "package " + PACKAGE + "; public class GsRndPerson extends GsRndBase {}"),
      List.of(rounds),
      namedBean("GsRndBase"),
      ProcessorHarness.source(
        PACKAGE + ".GsRndPlainMappers",
        IMPORTS +
          """
          import io.github.eschizoid.telescope.annotations.Focus;
          @Focus
          record GsRndPlain(String name, GsRndPlain next) {}
          record GsRndPlainDto(String name, GsRndPlainDto next) {}
          final class GsRndSignature {
            static Object of(final GsRndPlainToGsRndPlainDtoBridge plain, final GsRndSquadToGsRndSquadDtoBridge squad) {
              return GsRndPlainTelescope.of().asGsRndPlainDto();
            }
          }
          public final class GsRndPlainMappers {
            @Bridge
            static final Mapper<GsRndPlain, GsRndPlainDto> PLAIN = Telescope.mapperForward(
              GsRndPlain.class, GsRndPlainDto.class);
          }
          """
      ),
      ProcessorHarness.source(
        PACKAGE + ".GsRndMappers",
        IMPORTS +
          """
          class GsRndLead extends GsRndPerson {}
          record GsRndSquad(GsRndLead lead) {}
          record GsRndSquadDto(String leadName) {}
          public final class GsRndMappers {
            @Bridge
            static final Mapper<GsRndSquad, GsRndSquadDto> M = Telescope.mapperForward(
              GsRndSquad.class, GsRndSquadDto.class,
              to(path(GsRndSquad::lead, GsRndBase::getName), GsRndSquadDto::leadName));
            static GsRndSquad sample() {
              final GsRndLead lead = new GsRndLead();
              lead.setName("Ada");
              return new GsRndSquad(lead);
            }
          }
          """
      )
    );
    assertTrue(compilation.success(), compilation::errorMessages);
    assertTrue(
      compilation.generated().get(PACKAGE + ".GsRndPlainTelescope").contains("GsRndPlainToGsRndPlainDtoBridge.BRIDGE"),
      () -> compilation.generated().get(PACKAGE + ".GsRndPlainTelescope")
    );
    // A class written in round n is first seen by a processor in round n + 1.
    assertEquals(
      Map.of(PACKAGE + ".GsRndPlainToGsRndPlainDtoBridge", 2, PACKAGE + ".GsRndSquadToGsRndSquadDtoBridge", 3),
      rounds.firstSeen()
    );
    assertEquals(
      "GsRndSquadDto[leadName=Ada]",
      forwardSample(compilation, "GsRndMappers", "GsRndSquad", "GsRndSquadDto")
    );
  }

  @Test
  @DisplayName(
    "a field beside one reaching a class extending a class another processor writes converts, as that one does"
  )
  void fieldBesideADeferredOne() throws ReflectiveOperationException {
    final var compilation = compileWritingFirst(
      Map.of(PACKAGE + ".GsSibPerson", "package " + PACKAGE + "; public class GsSibPerson extends GsSibBase {}"),
      namedBean("GsSibBase"),
      ProcessorHarness.source(
        PACKAGE + ".GsSibMappers",
        IMPORTS +
          """
          record GsSibPlain(String name) {}
          record GsSibPlainDto(String name) {}
          class GsSibLead extends GsSibPerson {}
          record GsSibSquad(GsSibLead lead) {}
          record GsSibSquadDto(String leadName) {}
          public final class GsSibMappers {
            @Bridge
            static final Mapper<GsSibPlain, GsSibPlainDto> PLAIN = Telescope.mapperForward(
              GsSibPlain.class, GsSibPlainDto.class);
            @Bridge
            static final Mapper<GsSibSquad, GsSibSquadDto> M = Telescope.mapperForward(
              GsSibSquad.class, GsSibSquadDto.class,
              to(path(GsSibSquad::lead, GsSibBase::getName), GsSibSquadDto::leadName));
            static GsSibSquad sample() {
              final GsSibLead lead = new GsSibLead();
              lead.setName("Ada");
              return new GsSibSquad(lead);
            }
          }
          """
      )
    );
    assertEquals(
      "GsSibSquadDto[leadName=Ada]",
      forwardSample(compilation, "GsSibMappers", "GsSibSquad", "GsSibSquadDto")
    );
    assertTrue(compilation.generated().containsKey(PACKAGE + ".GsSibPlainToGsSibPlainDtoBridge"));
  }

  /**
   * Asserts {@code sources} compiled with every telescope processor fail with errors javac reports
   * with no processor, and with no warning about a file written in the last round. javac stops at
   * the symbols it cannot resolve while processors run, so it may report fewer errors with them.
   */
  private static void assertOnlyJavacErrors(final JavaFileObject... sources) {
    final var withProcessors = compileWritingFirst(Map.of(), sources);
    final var javacAlone = ProcessorHarness.compileFully(List.of(), List.of(), sources);
    assertFalse(javacAlone.success(), "the sources compile without any processor");
    assertFalse(withProcessors.success(), "the sources compile with the processors");
    assertTrue(
      errors(javacAlone).containsAll(errors(withProcessors)),
      () -> errors(withProcessors) + " beside javac's own " + errors(javacAlone)
    );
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

  /** Records the round in which each of the named classes is first seen, counting from 1. */
  @SupportedAnnotationTypes("*")
  private static final class FirstRoundSeen extends AbstractProcessor {

    private final List<String> names;
    private final Map<String, Integer> firstSeen = new LinkedHashMap<>();
    private int round;

    FirstRoundSeen(final List<String> names) {
      this.names = names;
    }

    Map<String, Integer> firstSeen() {
      return firstSeen;
    }

    @Override
    public SourceVersion getSupportedSourceVersion() {
      return SourceVersion.latestSupported();
    }

    @Override
    public boolean process(final Set<? extends TypeElement> annotations, final RoundEnvironment env) {
      round++;
      for (final var name : names) {
        if (!firstSeen.containsKey(name) && processingEnv.getElementUtils().getTypeElement(name) != null) {
          firstSeen.put(name, round);
        }
      }
      return false;
    }
  }

  /**
   * A public bean named {@code simpleName} with a {@code name} property, which a written class
   * extends.
   */
  private static JavaFileObject namedBean(final String simpleName) {
    return ProcessorHarness.source(
      PACKAGE + "." + simpleName,
      "package " +
        PACKAGE +
        ";\n" +
        "public class " +
        simpleName +
        " {\n" +
        "  private String name;\n" +
        "  public String getName() { return name; }\n" +
        "  public void setName(String v) { name = v; }\n" +
        "  public String toString() { return \"" +
        simpleName +
        "[\" + name + \"]\"; }\n" +
        "}\n"
    );
  }

  /**
   * {@code sources} compiled with every processor a build finds, after one writing {@code written}.
   */
  private static Compilation compileWritingFirst(final Map<String, String> written, final JavaFileObject... sources) {
    return compile(written, List.of(), sources);
  }

  /**
   * {@code sources} compiled with every processor a build finds, after one writing {@code written}
   * and before {@code after}.
   */
  private static Compilation compile(
    final Map<String, String> written,
    final List<Processor> after,
    final JavaFileObject... sources
  ) {
    return compile(written, after, List.of(), sources);
  }

  /**
   * {@code sources} compiled with {@code options}, with every processor a build finds, after one
   * writing {@code written} and before {@code after}.
   */
  private static Compilation compile(
    final Map<String, String> written,
    final List<Processor> after,
    final List<String> options,
    final JavaFileObject... sources
  ) {
    final var processors = new ArrayList<Processor>();
    processors.add(new WritesInTheFirstRound(written));
    ServiceLoader.load(Processor.class, WrittenSupertypeRowsTest.class.getClassLoader()).forEach(processors::add);
    processors.addAll(after);
    return ProcessorHarness.compileFully(processors, options, sources);
  }

  /**
   * What the generated bridge of {@code source} to {@code target} converts the {@code sample()} of
   * {@code mappers} to, as text.
   */
  private static String forwardSample(
    final Compilation compilation,
    final String mappers,
    final String source,
    final String target
  ) throws ReflectiveOperationException {
    assertTrue(compilation.success(), compilation::errorMessages);
    final var bridgeName = PACKAGE + "." + source + "To" + target + "Bridge";
    assertTrue(compilation.generated().containsKey(bridgeName), () -> "no " + bridgeName + " was generated");
    final var classes = compilation.define(MethodHandles.lookup());
    final var sample = classes.get(PACKAGE + "." + mappers).getDeclaredMethod("sample").invoke(null);
    @SuppressWarnings("unchecked")
    final var bridge = (BridgeFn<Object, Object>) classes.get(bridgeName).getField("BRIDGE_FN").get(null);
    return bridge.forward(sample).toString();
  }
}
