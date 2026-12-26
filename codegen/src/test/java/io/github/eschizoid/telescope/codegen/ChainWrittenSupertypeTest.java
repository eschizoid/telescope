package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.loadedApart;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

/**
 * Chains that reach a class another processor writes in the first round only through a hand-written
 * class extending it. The telescope processor reads such a chain once the written class exists, a
 * round later, as it does a {@code @Bridge} field, so each chain compiles with every processor a
 * build finds and its generated mapper converts as the runtime path does, over the properties the
 * classes inherit. A supertype nothing writes, or one written only in the final round, is javac's
 * error alone, and a class file whose supertype is missing from the class path is refused on the
 * chain that reaches it, naming the supertype. Every case names its classes with a prefix of its
 * own.
 *
 * <p>The cases of a sealed type a chain meets, and the builder that decides how a class is written,
 * count as classes the chain reaches. An {@code apply} chain waits by the same rule, and so does a
 * chain pairing a property whose type is the written class itself; one typed by a class nothing
 * writes is refused by name in the final round. A class file's missing supertype stays missing, so
 * it keeps a chain from being generated only where the chain reads what the class inherits: one
 * passed across unchanged is generated as any other.
 */
class ChainWrittenSupertypeTest {

  private static final String PACKAGE = "io.github.eschizoid.telescope.codegen";

  private static final String IMPORTS = """
    package io.github.eschizoid.telescope.codegen;
    import static io.github.eschizoid.telescope.Telescope.map;
    import io.github.eschizoid.telescope.conversion.Mapper;
    """;

  private static final String APPLY_IMPORTS = """
    package io.github.eschizoid.telescope.codegen;
    import static io.github.eschizoid.telescope.Telescope.apply;
    import io.github.eschizoid.telescope.conversion.Updater;
    """;

  @Test
  @DisplayName("a step through a getter of a class another processor writes converts")
  void aStepThroughAWrittenClass() throws Exception {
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
  }

  @Test
  @DisplayName("a step whose method a class inherits from a class another processor writes converts")
  void aStepInheritedFromAWrittenClass() throws Exception {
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
  }

  /**
   * The member type the holder inherits shares its simple name with a class of the package, which
   * the member type hides; looked up before the written class exists, the name finds the package's
   * class, which answers {@code hidden}.
   */
  @Test
  @DisplayName("a holder inheriting a member type through a class another processor writes converts through it")
  void aMemberTypeInheritedThroughAWrittenClass() throws Exception {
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
  }

  @Test
  @DisplayName("a source, a nested source, list elements and a nested target bean extending a written class convert")
  void classesExtendingAWrittenClassPairWhatTheyInherit() throws Exception {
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
  }

  @Test
  @DisplayName("a chain naming another whose pair reaches a class extending a written class converts through it")
  void aNamedMapperReachingAWrittenClass() throws Exception {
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
  }

  @Test
  @DisplayName("a chain beside one reaching a class extending a written class converts, as that one does")
  void aChainBesideADeferredOne() throws Exception {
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
  }

  @Test
  @DisplayName("a holder extending a class nothing writes reports only javac's own errors")
  void aMissingSupertypeOfTheHolderIsJavacsErrorAlone() throws Exception {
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
  void aMissingSupertypeOfAMappedClassIsJavacsErrorAlone() throws Exception {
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
    );
  }

  @Test
  @DisplayName("a supertype another processor writes only in the final round is reported by javac alone")
  void aSupertypeWrittenInTheFinalRound() throws Exception {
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
    assertEquals(List.of("4: cannot find symbol\n  symbol: class CwLastPerson"), errors(compilation));
  }

  @Test
  @DisplayName("a class file whose supertype is not on the class path is refused on the chain that reaches it")
  void aClassFileWithAMissingSupertype() throws Exception {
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
      assertTrue(
        found.size() == 1 && found.getFirst().contains("CwCpMappers.M") && found.getFirst().contains("cwcp.Base"),
        found::toString
      );
    }
  }

  @Test
  @DisplayName("a class file whose interface is not on the class path, passed across unchanged, is generated")
  void aClassFileWithAMissingInterfacePassedAcross() throws Exception {
    final var compilation = compile(
      Map.of(),
      true,
      List.of(
        "-classpath",
        libraryWithoutItsInterface("cwli") + File.pathSeparator + System.getProperty("java.class.path")
      ),
      ProcessorHarness.source(
        PACKAGE + ".CwLiMappers",
        IMPORTS +
          """
          import java.util.List;
          record CwLiOrder(cwli.Money price, List<cwli.Money> paid, String name) {}
          record CwLiOrderDto(cwli.Money price, List<cwli.Money> paid, String name) {}
          public final class CwLiMappers {
            static final Mapper<CwLiOrder, CwLiOrderDto> M = map(CwLiOrder.class).to(CwLiOrderDto.class);
          }
          """
      )
    );
    assertTrue(compilation.success(), compilation::errorMessages);
    assertTrue(
      compilation
        .generated()
        .keySet()
        .stream()
        .anyMatch(name -> name.endsWith("CwLiMappers_M")),
      () -> "no mapper was generated: " + compilation.generated().keySet()
    );
  }

  @Test
  @DisplayName("an apply chain whose sent class extends a class another processor writes changes what it inherits")
  void anApplyChainReachingAWrittenClass() throws Exception {
    final var answers = bothRuns(
      Map.of(PACKAGE + ".CwApPerson", "package " + PACKAGE + "; public class CwApPerson extends CwApBase {}"),
      "CwApMappers",
      namedBean("CwApBase"),
      ProcessorHarness.source(
        PACKAGE + ".CwApMappers",
        APPLY_IMPORTS +
          """
          class CwApSent extends CwApPerson {}
          class CwApHeld {
            private String name;
            public String getName() { return name; }
            public void setName(String v) { name = v; }
          }
          public final class CwApMappers {
            static final Updater<CwApSent, CwApHeld> M = apply(CwApSent.class).to(CwApHeld.class);
            static String run() {
              final CwApSent sent = new CwApSent();
              sent.setName("Ada");
              return M.update(new CwApHeld(), sent).getName();
            }
          }
          """
      )
    );
    assertEquals(List.of("Ada", "Ada"), answers);
  }

  @Test
  @DisplayName("an apply chain whose step a class inherits from a class another processor writes converts")
  void anApplyStepInheritedFromAWrittenClass() throws Exception {
    final var answers = bothRuns(
      Map.of(
        PACKAGE + ".CwAsTexts",
        "package " +
          PACKAGE +
          "; public class CwAsTexts { public static String upper(String s) { return s.toUpperCase(); } }"
      ),
      "CwAsMappers",
      ProcessorHarness.source(
        PACKAGE + ".CwAsMappers",
        APPLY_IMPORTS +
          """
          class CwAsCase extends CwAsTexts {}
          record CwAsSent(String name) {}
          class CwAsHeld {
            private String name;
            public String getName() { return name; }
            public void setName(String v) { name = v; }
          }
          public final class CwAsMappers {
            static final Updater<CwAsSent, CwAsHeld> M = apply(CwAsSent.class).to(CwAsHeld.class)
              .set(CwAsHeld::getName).from(CwAsSent::name, CwAsCase::upper);
            static String run() { return M.update(new CwAsHeld(), new CwAsSent("ada")).getName(); }
          }
          """
      )
    );
    assertEquals(List.of("ADA", "ADA"), answers);
  }

  @Test
  @DisplayName(
    "a property typed by a class another processor writes, or by a supertype's argument naming one, converts"
  )
  void aPropertyTypedByAWrittenClass() throws Exception {
    final var written = Map.of(
      PACKAGE + ".CwPtPerson",
      "package " + PACKAGE + "; public class CwPtPerson extends CwPtBase {}"
    );
    final var squad = bothRuns(
      written,
      "CwPtMappers",
      namedBean("CwPtBase"),
      ProcessorHarness.source(
        PACKAGE + ".CwPtMappers",
        IMPORTS +
          """
          record CwPtSquad(CwPtPerson lead) {}
          record CwPtLeadDto(String name) {}
          record CwPtSquadDto(CwPtLeadDto lead) {}
          public final class CwPtMappers {
            static final Mapper<CwPtSquad, CwPtSquadDto> M = map(CwPtSquad.class).to(CwPtSquadDto.class);
            static String run() {
              final CwPtPerson lead = new CwPtPerson();
              lead.setName("Ada");
              return String.valueOf(M.map(new CwPtSquad(lead)));
            }
          }
          """
      )
    );
    assertEquals(
      List.of("CwPtSquadDto[lead=CwPtLeadDto[name=Ada]]", "CwPtSquadDto[lead=CwPtLeadDto[name=Ada]]"),
      squad
    );
    final var held = bothRuns(
      written,
      "CwPtHeldMappers",
      namedBean("CwPtBase"),
      ProcessorHarness.source(
        PACKAGE + ".CwPtHeldMappers",
        IMPORTS +
          """
          class CwPtHolder<X> {
            private X lead;
            public X getLead() { return lead; }
            public void setLead(X v) { lead = v; }
          }
          class CwPtTeam extends CwPtHolder<CwPtPerson> {}
          record CwPtMember(String name) {}
          record CwPtTeamDto(CwPtMember lead) {}
          public final class CwPtHeldMappers {
            static final Mapper<CwPtTeam, CwPtTeamDto> M = map(CwPtTeam.class).to(CwPtTeamDto.class);
            static String run() {
              final CwPtPerson lead = new CwPtPerson();
              lead.setName("Bo");
              final CwPtTeam team = new CwPtTeam();
              team.setLead(lead);
              return String.valueOf(M.map(team));
            }
          }
          """
      )
    );
    assertEquals(List.of("CwPtTeamDto[lead=CwPtMember[name=Bo]]", "CwPtTeamDto[lead=CwPtMember[name=Bo]]"), held);
  }

  @Test
  @DisplayName("a property typed by a class nothing writes is refused on the chain, naming the class")
  void aPropertyTypedByAClassNothingWrites() {
    final var compilation = compile(
      Map.of(),
      true,
      List.of(),
      ProcessorHarness.source(
        PACKAGE + ".CwGoneMappers",
        IMPORTS +
          """
          record CwGoneSquad(CwGoneLead lead) {}
          record CwGoneLeadDto(String name) {}
          record CwGoneSquadDto(CwGoneLeadDto lead) {}
          final class CwGoneMappers {
            static final Mapper<CwGoneSquad, CwGoneSquadDto> M = map(CwGoneSquad.class).to(CwGoneSquadDto.class);
          }
          """
      )
    );
    final var found = errors(compilation);
    assertTrue(
      found
        .stream()
        .anyMatch(error -> error.contains("CwGoneMappers.M reaches") && error.contains("whose lead is a CwGoneLead")),
      found::toString
    );
    assertTrue(
      compilation
        .diagnostics()
        .stream()
        .noneMatch(d -> d.getMessage(Locale.ROOT).contains("created in the last round")),
      compilation::errorMessages
    );
  }

  @Test
  @DisplayName("a case of a sealed target extending a class another processor writes is filled with what it inherits")
  void aSealedTargetCaseExtendingAWrittenClass() throws Exception {
    final var answers = bothRuns(
      Map.of(PACKAGE + ".CwScPerson", "package " + PACKAGE + "; public class CwScPerson extends CwScBase {}"),
      "CwScMappers",
      namedBean("CwScBase"),
      ProcessorHarness.source(
        PACKAGE + ".CwScMappers",
        IMPORTS +
          """
          sealed interface CwScShape permits CwScPart {}
          record CwScPart(String name, int age) implements CwScShape {}
          sealed interface CwScView permits CwScLead {}
          final class CwScLead extends CwScPerson implements CwScView {
            private int age;
            public int getAge() { return age; }
            public void setAge(int v) { age = v; }
            public String toString() { return "Lead " + getName() + " " + age; }
          }
          record CwScSource(CwScShape shape) {}
          record CwScTarget(CwScView shape) {}
          public final class CwScMappers {
            static final Mapper<CwScSource, CwScTarget> M = map(CwScSource.class).to(CwScTarget.class);
            static String run() { return String.valueOf(M.map(new CwScSource(new CwScPart("Ada", 3)))); }
          }
          """
      )
    );
    assertEquals(List.of("CwScTarget[shape=Lead Ada 3]", "CwScTarget[shape=Lead Ada 3]"), answers);
  }

  @Test
  @DisplayName("a bean below a case of a sealed target, extending a class another processor writes, converts")
  void aBeanBelowASealedCaseExtendingAWrittenClass() throws Exception {
    final var answers = bothRuns(
      Map.of(PACKAGE + ".CwSbPerson", "package " + PACKAGE + "; public class CwSbPerson extends CwSbBase {}"),
      "CwSbMappers",
      namedBean("CwSbBase"),
      ProcessorHarness.source(
        PACKAGE + ".CwSbMappers",
        IMPORTS +
          """
          record CwSbMember(String name) {}
          sealed interface CwSbShape permits CwSbPart {}
          record CwSbPart(CwSbMember member) implements CwSbShape {}
          class CwSbLead extends CwSbPerson {
            public String toString() { return "Lead " + getName(); }
          }
          sealed interface CwSbView permits CwSbPartView {}
          record CwSbPartView(CwSbLead member) implements CwSbView {}
          record CwSbSource(CwSbShape shape) {}
          record CwSbTarget(CwSbView shape) {}
          public final class CwSbMappers {
            static final Mapper<CwSbSource, CwSbTarget> M = map(CwSbSource.class).to(CwSbTarget.class);
            static String run() {
              return String.valueOf(M.map(new CwSbSource(new CwSbPart(new CwSbMember("Ada")))));
            }
          }
          """
      )
    );
    assertEquals(
      List.of("CwSbTarget[shape=CwSbPartView[member=Lead Ada]]", "CwSbTarget[shape=CwSbPartView[member=Lead Ada]]"),
      answers
    );
  }

  @Test
  @DisplayName(
    "a case of a sealed source extending a class another processor writes, fitting two target cases, is refused on both" +
      " paths"
  )
  void aSealedSourceCaseExtendingAWrittenClassFitsTwoCases() throws Exception {
    final var written = Map.of(
      PACKAGE + ".CwSsPerson",
      "package " + PACKAGE + "; public class CwSsPerson extends CwSsBase {}"
    );
    final var sources = new JavaFileObject[] {
      namedBean("CwSsBase"),
      ProcessorHarness.source(
        PACKAGE + ".CwSsMappers",
        IMPORTS +
          """
          sealed interface CwSsShape permits CwSsLead {}
          final class CwSsLead extends CwSsPerson implements CwSsShape {
            private int age;
            public int getAge() { return age; }
            public void setAge(int v) { age = v; }
          }
          sealed interface CwSsView permits CwSsPart, CwSsFull {}
          record CwSsPart(int age) implements CwSsView {}
          record CwSsFull(String name, int age) implements CwSsView {}
          record CwSsSource(CwSsShape shape) {}
          record CwSsTarget(CwSsView shape) {}
          public final class CwSsMappers {
            static String run() {
              try {
                return String.valueOf(map(CwSsSource.class).to(CwSsTarget.class).map(new CwSsSource(new CwSsLead())));
              } catch (IllegalStateException e) {
                return e.getMessage();
              }
            }
          }
          final class CwSsChains {
            static final Mapper<CwSsSource, CwSsTarget> M = map(CwSsSource.class).to(CwSsTarget.class);
          }
          """
      ),
    };
    final var refusal = "cannot choose a case for CwSsLead: it fits both CwSsFull and CwSsPart";
    final var generated = compile(written, true, List.of(), sources);
    assertTrue(
      errors(generated)
        .stream()
        .anyMatch(error -> error.contains(refusal)),
      generated::errorMessages
    );
    final var plain = compile(written, false, List.of(), sources);
    assertTrue(plain.success(), plain::errorMessages);
    final var run = loadedApart(plain).get(PACKAGE + ".CwSsMappers").getDeclaredMethod("run");
    run.setAccessible(true);
    final var answer = String.valueOf(run.invoke(null));
    assertTrue(answer.contains(refusal), answer);
  }

  @Test
  @DisplayName("a class whose builder extends a class another processor writes is written through the builder")
  void aBuilderExtendingAWrittenClass() throws Exception {
    final var answers = bothRuns(
      Map.of(
        PACKAGE + ".CwBdNames",
        "package " +
          PACKAGE +
          "; public class CwBdNames { protected String nm; public CwBdNames name(String v) { nm = v; return this; } }"
      ),
      "CwBdMappers",
      ProcessorHarness.source(
        PACKAGE + ".CwBdMappers",
        IMPORTS +
          """
          class CwBdTicket {
            private String name;
            private int age;
            public CwBdTicket() {}
            public String getName() { return name; }
            public void setName(String v) { name = v; }
            public int getAge() { return age; }
            public void setAge(int v) { age = v; }
            public static Builder builder() { return new Builder(); }
            public String toString() { return "Ticket " + name + " " + age; }
            public static class Builder extends CwBdNames {
              private int a;
              public Builder age(int v) { a = v; return this; }
              public CwBdTicket build() {
                final CwBdTicket t = new CwBdTicket();
                t.setName(nm == null ? "none" : nm.toUpperCase());
                t.setAge(a);
                return t;
              }
            }
          }
          record CwBdOrder(String name, int age) {}
          public final class CwBdMappers {
            static final Mapper<CwBdOrder, CwBdTicket> M = map(CwBdOrder.class).to(CwBdTicket.class);
            static String run() { return String.valueOf(M.map(new CwBdOrder("x", 2))); }
          }
          """
      )
    );
    assertEquals(List.of("Ticket X 2", "Ticket X 2"), answers);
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
    final var compiled = compiledBoth(written, mappers, sources);
    return List.of(sample(compiled.getFirst(), mappers), sample(compiled.getLast(), mappers));
  }

  /**
   * {@code sources} compiled as {@link #bothPaths} compiles them, and what {@code mappers.run()}
   * answers on each path, the generated path first.
   */
  private static List<String> bothRuns(
    final Map<String, String> written,
    final String mappers,
    final JavaFileObject... sources
  ) throws ReflectiveOperationException {
    final var answers = new ArrayList<String>();
    for (final var compilation : compiledBoth(written, mappers, sources)) {
      final var run = loadedApart(compilation).get(PACKAGE + "." + mappers).getDeclaredMethod("run");
      run.setAccessible(true);
      answers.add(String.valueOf(run.invoke(null)));
    }
    return answers;
  }

  /**
   * {@code sources} compiled after a processor writing {@code written}, with every processor a
   * build finds and then with none other, each owed to succeed, the first owed a class generated
   * for {@code mappers.M}.
   */
  private static List<Compilation> compiledBoth(
    final Map<String, String> written,
    final String mappers,
    final JavaFileObject... sources
  ) {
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
    return List.of(generated, plain);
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
   * Asserts {@code sources} compiled with every processor fail with errors javac reports with no
   * processor and none of a processor's own, with no warning about a file written in the last
   * round. javac stops after processing where a round reported an error, so it may report fewer of
   * its errors than it does with no processor, never others.
   */
  private static void assertOnlyJavacErrors(final JavaFileObject... sources) {
    final var withProcessors = compile(Map.of(), true, List.of(), sources);
    final var javacAlone = ProcessorHarness.compileFully(List.of(), List.of(), sources);
    assertFalse(javacAlone.success(), "the sources compile without any processor");
    final var own = errors(withProcessors);
    assertTrue(
      !own.isEmpty() && errors(javacAlone).containsAll(own),
      () -> "with the processors: " + own + "; javac alone: " + errors(javacAlone)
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
   * A directory of class files holding {@code library}{@code .Money}, which implements {@code
   * library}{@code .Opt}, without the class file of {@code Opt}.
   */
  private static Path libraryWithoutItsInterface(final String library) throws IOException {
    final var sources = Files.createTempDirectory(library + "-src");
    final var classes = Files.createTempDirectory(library + "-classes");
    final var opt = sources.resolve("Opt.java");
    final var money = sources.resolve("Money.java");
    Files.writeString(
      opt,
      "package " + library + "; public interface Opt { default String currency() { return \"EUR\"; } }"
    );
    Files.writeString(
      money,
      "package " + library + "; public class Money implements Opt { public String amount() { return \"5\"; } }"
    );
    assertEquals(
      0,
      ToolProvider.getSystemJavaCompiler().run(
        null,
        null,
        null,
        "-d",
        classes.toString(),
        opt.toString(),
        money.toString()
      )
    );
    Files.delete(classes.resolve(library).resolve("Opt.class"));
    return classes;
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
