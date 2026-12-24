package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ProcessorHarness.compileFully;
import static io.github.eschizoid.telescope.codegen.ProcessorHarness.source;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import io.github.eschizoid.telescope.internal.pairing.TextFormats;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Drives {@link MapperVerifierProcessor} through the in-memory harness and asserts the compile-time
 * diagnostics replay the construction-time pairing rejections — same message text, error severity
 * by default, silence wherever the site isn't statically analyzable.
 */
class MapperVerifierProcessorTest {

  @Test
  void containerSubclassArgumentsAreResolvedThroughTheGenericSupertype() {
    final var compilation = verify(
      """
      package demo;
      import java.util.*;
      import io.github.eschizoid.telescope.Telescope;
      class StringMap<V> extends HashMap<String,V> {}
      class Reordered<V,K> extends HashMap<K,V> {}
      class Tagged<Tag,E> extends ArrayList<E> {}
      class Nested<E> extends Tagged<String,List<E>> {}
      record Value(int n) {}
      record ValueDto(int n) {}
      record Src(StringMap<Value> fixed, Reordered<Value,String> reordered, Nested<Value> nested) {}
      record Tgt(HashMap<String,ValueDto> fixed, Map<String,ValueDto> reordered, List<List<ValueDto>> nested) {}
      class Holder { static final Object M = Telescope.mapper(Src.class,Tgt.class); }
      """
    );
    assertTrue(compilation.success(), compilation::errorMessages);
  }

  @Test
  void inheritedMapKeyMismatchHasAFieldDiagnostic() {
    final var compilation = verify(
      """
      package demo;
      import java.util.*;
      import io.github.eschizoid.telescope.Telescope;
      class StringMap<V> extends HashMap<String,V> {}
      record Src(StringMap<Integer> values) {}
      record Tgt(HashMap<Long,Integer> values) {}
      class Holder { static final Object M = Telescope.mapper(Src.class,Tgt.class); }
      """
    );
    assertFalse(compilation.success());
    assertTrue(compilation.hasError("values"), compilation::errorMessages);
    assertTrue(compilation.hasError("key types"), compilation::errorMessages);
  }

  @Test
  @DisplayName("a compute row's function taking another class than the source is reported in the processor's words")
  void aComputeFunctionOffTheSourceIsReported() {
    final var compilation = verify(
      """
      package demo;
      import static io.github.eschizoid.telescope.mapping.Mapping.compute;
      import io.github.eschizoid.telescope.Telescope;
      record Plain(String first) {}
      record Src(String first) {}
      record Tgt(String first, String full) {}
      class Names { static String foreign(Plain p) { return p.first(); } static String full(Src s) { return s.first(); } }
      class Holder {
        static final Object OFF = Telescope.mapper(Src.class, Tgt.class, compute(Tgt::full, Names::foreign));
        static final Object ON = Telescope.mapper(Src.class, Tgt.class, compute(Tgt::full, Names::full));
      }
      """
    );
    assertFalse(compilation.success());
    assertEquals(1, compilation.errorMessages().split("ERROR", -1).length - 1, compilation::errorMessages);
    assertTrue(
      compilation.hasError(
        "Deep map Src → Tgt: compute(...) fills 'full' from Names::foreign, which takes Plain, and the source Src" +
          " is not one. Name a method taking Src, or a method of Src."
      ),
      compilation::errorMessages
    );
  }

  @Test
  @DisplayName(
    "a merge row reading through a static method or another object's method is reported in the merge's words"
  )
  void aMergeReaderThatIsNoAccessorIsReported() {
    final var compilation = verify(
      """
      package demo;
      import static io.github.eschizoid.telescope.mapping.MergeStep.*;
      import io.github.eschizoid.telescope.Telescope;
      record Customer(String id, String name) {}
      record Profile(String id, String name) {}
      class H {
        static final H INSTANCE = new H();
        static String nameOf(Customer c) { return c.name(); }
        String label(Customer c) { return c.name(); }
      }
      class Holder {
        static final Object STATIC = Telescope.merge(Profile.class, from(H::nameOf, Profile::name), auto(Customer.class));
        static final Object BOUND = Telescope.merge(Profile.class, auto(Customer.class), from(H.INSTANCE::label, Profile::name));
        static final Object ACCESSOR = Telescope.merge(Profile.class, from(Customer::name, Profile::name));
      }
      """
    );
    assertFalse(compilation.success());
    assertEquals(2, compilation.errorMessages().split("ERROR", -1).length - 1, compilation::errorMessages);
    assertTrue(
      compilation.hasError(PairingMessages.mergeReaderNotAnAccessor(0, "H::nameOf")),
      compilation::errorMessages
    );
    assertTrue(
      compilation.hasError(PairingMessages.mergeReaderNotAnAccessor(1, "H::label")),
      compilation::errorMessages
    );
  }

  /** A merge's classes, a reader of each kind, and a helper building a row out of place. */
  private static final String MERGE_MODEL = """
    package demo;
    import static io.github.eschizoid.telescope.mapping.MergeStep.*;
    import io.github.eschizoid.telescope.Telescope;
    import io.github.eschizoid.telescope.annotations.UncheckedMapping;
    import io.github.eschizoid.telescope.mapping.MergeStep;
    import java.util.List;
    record Customer(String id, String name) {}
    record Profile(String id, String name) {}
    class H {
      static final H INSTANCE = new H();
      static String nameOf(Customer c) { return c.name(); }
      String label(Customer c) { return c.name(); }
      static MergeStep<Profile> step() { return from(H::nameOf, Profile::name); }
    }
    """;

  @Test
  @DisplayName("a merge row built out of place, or reading through a lambda, is left to the merge when it is built")
  void aMergeRowTheVerifierCannotReadIsLeftToTheMerge() {
    final var compilation = verify(
      MERGE_MODEL +
        """
        class Holder {
          static final MergeStep<Profile> HELD = from(H::nameOf, Profile::name);
          static final Object FIELD = Telescope.merge(Profile.class, HELD);
          static final Object HELPER = Telescope.merge(Profile.class, H.step());
          static final Object LAMBDA = Telescope.merge(Profile.class, from((Customer c) -> c.name(), Profile::name));
        }
        """
    );
    assertTrue(compilation.success(), compilation::errorMessages);
  }

  @Test
  @DisplayName("a merge nested in another call is read, and one under @UncheckedMapping is not")
  void aNestedMergeIsReadAndAnUncheckedOneIsNot() {
    final var compilation = verify(
      MERGE_MODEL +
        """
        class Holder {
          static final Object NESTED = List.of(Telescope.merge(Profile.class, from(H::nameOf, Profile::name)));
          @UncheckedMapping("the rows are checked when the merge is built")
          static final Object UNCHECKED = Telescope.merge(Profile.class, from(H::nameOf, Profile::name));
        }
        """
    );
    assertFalse(compilation.success());
    assertEquals(1, compilation.errorMessages().split("ERROR", -1).length - 1, compilation::errorMessages);
    assertTrue(
      compilation.hasError(PairingMessages.mergeReaderNotAnAccessor(0, "H::nameOf")),
      compilation::errorMessages
    );
  }

  @Test
  @DisplayName("a merge row javac cannot resolve is javac's to report, and the verifier adds nothing")
  void anUnresolvedMergeRowIsJavacs() {
    final var compilation = verify(
      MERGE_MODEL +
        """
        class Holder {
          static final Object M = Telescope.merge(Profile.class, from(Customer::nope, Profile::name));
        }
        """
    );
    assertFalse(compilation.success());
    assertFalse(compilation.errorMessages().contains("Telescope.merge"), compilation::errorMessages);
  }

  @Nested
  @DisplayName("Rows through a getter inherited from an abstract base")
  class InheritedAccessorRows {

    // Sub inherits name and code from an abstract base; it declares nothing of its own.
    private static final String BEANS = """
      abstract class Base {
        private String name;
        private String code;
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getCode() { return code; }
        public void setCode(String code) { this.code = code; }
      }
      class Sub extends Base { public Sub() {} }
      """;

    private ProcessorHarness.Compilation verifyWithBeans(final String rest) {
      return verify(
        """
          package demo;
          import static io.github.eschizoid.telescope.mapping.Mapping.*;
          import io.github.eschizoid.telescope.Telescope;
          import io.github.eschizoid.telescope.mapping.Mapping;
          """ +
          BEANS +
          rest
      );
    }

    @Test
    @DisplayName("a rename row onto an inherited target getter claims the subclass's property")
    void renameOntoAnInheritedTargetGetter() {
      final var compilation = verifyWithBeans(
        """
        record Renamed(String label, String code) {}
        class Holder { static final Object M = Telescope.mapper(Renamed.class, Sub.class, to(Renamed::label, Sub::getName)); }
        """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }

    @Test
    @DisplayName("a rename row from an inherited source getter claims the subclass's property")
    void renameFromAnInheritedSourceGetter() {
      final var compilation = verifyWithBeans(
        """
        record Renamed(String label, String code) {}
        class Holder { static final Object M = Telescope.mapper(Sub.class, Renamed.class, to(Sub::getName, Renamed::label)); }
        """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }

    @Test
    @DisplayName("a drop through an inherited source getter leaves the subclass's property out")
    void dropThroughAnInheritedSourceGetter() {
      final var compilation = verifyWithBeans(
        """
        record Uncoded(String name) {}
        class Holder { static final Object M = Telescope.mapper(Sub.class, Uncoded.class, drop(Sub::getCode)); }
        """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }

    @Test
    @DisplayName("a row typed by a variable whose bound is another variable claims the innermost bound's property")
    void rowTypedByAChainedTypeVariableBound() {
      final var compilation = verifyWithBeans(
        """
        record Renamed(String label, String code) {}
        class Holder {
          static <U extends Sub, T extends U> Object m() {
            return Telescope.mapper(
              Renamed.class, Sub.class, Mapping.<Renamed, T, String>to(Renamed::label, Base::getName));
          }
        }
        """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }

    @Test
    @DisplayName("a second row onto the same inherited target property is still a duplicate")
    void duplicateRowsOntoAnInheritedTargetPropertyStillError() {
      final var compilation = verifyWithBeans(
        """
        record Renamed(String label, String alias, String code) {}
        class Holder {
          static final Object M = Telescope.mapper(
            Renamed.class, Sub.class, to(Renamed::label, Sub::getName), to(Renamed::alias, Sub::getName));
        }
        """
      );
      assertFalse(compilation.success());
      assertTrue(compilation.hasError("duplicate override row for target field 'name'"), compilation::errorMessages);
    }

    @Test
    @DisplayName("a constant row through the abstract base's getter writes a property the target has")
    void constantThroughTheBaseGetterIsAccepted() {
      final var compilation = verifyWithBeans(
        """
        record Coded(String code) {}
        class Holder { static final Object M = Telescope.mapper(Coded.class, Sub.class, constant(Base::getName, "fixed")); }
        """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }

    @Test
    @DisplayName("a compute row through a generic base's getter writes a property the target has")
    void computeThroughAGenericBaseGetterIsAccepted() {
      final var compilation = verifyWithBeans(
        """
        abstract class Named<T> {
          private T label;
          public T getLabel() { return label; }
          public void setLabel(T label) { this.label = label; }
        }
        class Labelled extends Named<String> { public Labelled() {} }
        record Plain(int n) {}
        class Holder {
          static final Object M = Telescope.mapper(Plain.class, Labelled.class, drop(Plain::n),
            compute(Named<String>::getLabel, () -> "made"));
        }
        """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }

    @Test
    @DisplayName("a constant row through a class the target does not extend is refused as construction refuses it")
    void constantThroughAnUnrelatedClassIsRefused() {
      final var compilation = verifyWithBeans(
        """
        class Other { private String name; public String getName() { return name; } public void setName(String n) { name = n; } }
        record Coded(String code) {}
        class Holder { static final Object M = Telescope.mapper(Coded.class, Sub.class, constant(Other::getName, "fixed")); }
        """
      );
      assertFalse(compilation.success());
      assertTrue(
        compilation.hasError(PairingMessages.targetRowOffTarget("Coded", "Sub", "constant", "Other", "name")),
        compilation::errorMessages
      );
    }

    @Test
    @DisplayName("a constant row through an interface the record target implements is accepted")
    void constantThroughAnInterfaceOfARecordTargetIsAccepted() {
      final var compilation = verifyWithBeans(
        """
        interface Named { String name(); }
        record Rec(String code, String name) implements Named {}
        record Coded(String code) {}
        class Holder { static final Object M = Telescope.mapper(Coded.class, Rec.class, constant(Named::name, "fixed")); }
        """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }

    @Test
    @DisplayName("target telescopes rooted at the abstract base are accepted on every row that writes through one")
    void baseRootedTargetTelescopesAreAccepted() {
      final var compilation = verifyWithBeans(
        """
        record Coded(String code, String label) {}
        class Holder {
          static final Object A = Telescope.mapper(Coded.class, Sub.class, drop(Coded::label),
            constant(Telescope.of(Base.class).field(Base::getName), "fixed"));
          static final Object B = Telescope.mapper(Coded.class, Sub.class,
            to(Coded::label, Telescope.of(Base.class).filter(b -> true).field(Base::getName)));
        }
        """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }

    @Test
    @DisplayName(
      "target telescopes rooted at a class the target does not extend are refused as construction refuses them"
    )
    void unrelatedTargetTelescopesAreRefused() {
      final var compilation = verifyWithBeans(
        """
        class Other {
          private String name;
          private java.util.List<String> tags;
          public String getName() { return name; }
          public void setName(String n) { name = n; }
          public java.util.List<String> getTags() { return tags; }
          public void setTags(java.util.List<String> t) { tags = t; }
        }
        record Coded(String code, String label, java.util.List<String> tags) {}
        class Holder {
          static final Object A = Telescope.mapperForward(Coded.class, Sub.class,
            compute(Telescope.of(Other.class).filter(o -> true).field(Other::getName), () -> "made"));
          static final Object B = Telescope.mapperForward(Coded.class, Sub.class,
            to(Coded::label, Telescope.ofBean(Other.class).field(Other::getName)));
          static final Object C = Telescope.mapperForward(Coded.class, Sub.class,
            zip(Telescope.of(Coded.class).each(Coded::tags), Telescope.of(Other.class).each(Other::getTags)));
        }
        """
      );
      assertFalse(compilation.success());
      assertTrue(
        compilation.hasError(PairingMessages.targetRowOffTarget("Coded", "Sub", "compute", "Other", "name")),
        compilation::errorMessages
      );
      assertTrue(
        compilation.hasError(PairingMessages.targetRowOffTarget("Coded", "Sub", "to", "Other", "name")),
        compilation::errorMessages
      );
      assertTrue(
        compilation.hasError(PairingMessages.targetRowOffTarget("Coded", "Sub", "zip", "Other", "tags")),
        compilation::errorMessages
      );
    }

    @Test
    @DisplayName("target telescopes that observe or narrow to the base before its getter are accepted")
    void observedAndNarrowedBaseTelescopesAreAccepted() {
      final var compilation = verifyWithBeans(
        """
        record Coded(String code, String label) {}
        class Holder {
          static final Object A = Telescope.mapperForward(Coded.class, Sub.class,
            constant(Telescope.of(Base.class).observe(b -> {}).field(Base::getName), "fixed"));
          static final Object B = Telescope.mapperForward(Coded.class, Sub.class,
            constant(Telescope.of(Base.class).as(Base.class).field(Base::getName), "fixed"));
          static final Object C = Telescope.mapperForward(Coded.class, Sub.class,
            to(Coded::label, Telescope.of(Base.class).field(Base::getName).observe(v -> {})));
          static final Object D = Telescope.mapperForward(Coded.class, Sub.class,
            constant(Telescope.ofBean(Base.class).fieldByName("name", String.class), "fixed"));
        }
        """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }

    @Test
    @DisplayName("target telescopes construction is certain to refuse are refused as construction refuses them")
    void targetTelescopesConstructionRefusesAreRefused() {
      final var compilation = verifyWithBeans(
        """
        class Other { private String name; public String getName() { return name; } public void setName(String n) { name = n; } }
        record Coded(String code, String label) {}
        class Holder {
          static final Object A = Telescope.mapperForward(Coded.class, Sub.class,
            constant(Telescope.of(Other.class).observe(o -> {}).field(Other::getName), "fixed"));
          static final Object B = Telescope.mapperForward(Coded.class, Sub.class,
            compute(Telescope.of(Other.class).as(Other.class).field(Other::getName), () -> "made"));
          static final Object C = Telescope.mapperForward(Coded.class, Sub.class,
            to(Coded::label, Telescope.ofBean(Other.class).field(Other::getName, (Other o, String v) -> o)));
          static final Object D = Telescope.mapperForward(Coded.class, Sub.class,
            constant(Telescope.of(Other.class), new Other()));
          static final Object E = Telescope.mapperForward(Coded.class, Sub.class,
            compute(Telescope.of(Other.class).<Other>as(o -> o, o -> o).field(Other::getName), () -> "made"));
        }
        """
      );
      assertFalse(compilation.success());
      assertTrue(
        compilation.hasError(PairingMessages.targetPathNotOnTarget("Coded", "Sub", "compute", "Other")),
        compilation::errorMessages
      );
      assertTrue(
        compilation.hasError(PairingMessages.targetRowOffTarget("Coded", "Sub", "constant", "Other", "name")),
        compilation::errorMessages
      );
      assertTrue(
        compilation.hasError(PairingMessages.targetPathNarrowsOffTarget("Coded", "Sub", "compute", "Other")),
        compilation::errorMessages
      );
      assertTrue(
        compilation.hasError(PairingMessages.targetPathNotOnTarget("Coded", "Sub", "to", "Other")),
        compilation::errorMessages
      );
      assertTrue(
        compilation.hasError(PairingMessages.targetPathNotOnTarget("Coded", "Sub", "constant", "Other")),
        compilation::errorMessages
      );
    }

    @Test
    @DisplayName("target telescopes construction accepts or checks on each write are accepted")
    void targetTelescopesConstructionAcceptsAreAccepted() {
      final var compilation = verifyWithBeans(
        """
        record Coded(String code, String label) {}
        class Holder {
          static final Object A = Telescope.mapperForward(Coded.class, Sub.class,
            constant(Telescope.of(Base.class).then(Telescope.of(Base.class).field(Base::getName)), "x"));
          static final Object B = Telescope.mapperForward(Coded.class, Sub.class,
            to(Coded::label, Telescope.ofBean(Base.class).field(Base::getName, (Base b, String v) -> { b.setName(v); return b; })));
          static final Object C = Telescope.mapperForward(Coded.class, Sub.class,
            zip(Telescope.of(Coded.class).field(Coded::label), Telescope.of(Base.class).after(b -> b).field(Base::getName)));
          static final Object D = Telescope.mapperForward(Coded.class, Sub.class,
            constant(Telescope.of(Base.class), (Base) new Sub()));
        }
        """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }

    @Test
    @DisplayName("a target telescope through then(...) is left to construction even on an unrelated root")
    void thenIsLeftToConstruction() {
      final var compilation = verifyWithBeans(
        """
        class Other { private String name; public String getName() { return name; } public void setName(String n) { name = n; } }
        record Coded(String code, String label) {}
        class Holder {
          static final Object M = Telescope.mapperForward(Coded.class, Sub.class,
            constant(Telescope.of(Other.class).then(Telescope.of(Other.class).field(Other::getName)), "x"));
        }
        """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }

    @Test
    @DisplayName("to(telescope, accessor) through the base's getter is accepted")
    void sourceTelescopeOntoTheBaseGetterIsAccepted() {
      final var compilation = verifyWithBeans(
        """
        record Coded(String code, String label) {}
        class Holder {
          static final Object M = Telescope.mapper(Coded.class, Sub.class,
            to(Telescope.of(Coded.class).field(Coded::label), Base::getName));
        }
        """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }
  }

  @Nested
  @DisplayName("Source telescopes rooted at another class than the call's source")
  class SourceTelescopeRoots {

    // The classes and names the runtime's source-path tests build the same rows on, so each report
    // here is the exact text construction refuses the row with.
    private static final String CLASSES = """
      record Twig(String label, String note, Twig child) {}
      record Tree(String label, String note, Twig child) {}
      record TreeDto(String label, String note, TreeDto child) {}
      class SourceRootBase {
        private String label;
        public SourceRootBase() {}
        public String getLabel() { return label; }
        public void setLabel(String label) { this.label = label; }
      }
      abstract class SourceRootAbstractBase {
        private String label;
        public String getLabel() { return label; }
        public void setLabel(String label) { this.label = label; }
      }
      final class SourceRootSub extends SourceRootBase {
        private int n;
        public SourceRootSub() {}
        public int getN() { return n; }
        public void setN(int n) { this.n = n; }
      }
      final class SourceRootAbstractSub extends SourceRootAbstractBase {
        private int n;
        public SourceRootAbstractSub() {}
        public int getN() { return n; }
        public void setN(int n) { this.n = n; }
      }
      class SourceRootOther {
        private String label;
        public SourceRootOther() {}
        public String getLabel() { return label; }
        public void setLabel(String label) { this.label = label; }
      }
      record SourceRootDto(String note, int n) {}
      record SourceRootNoteDto(String note) {}
      interface SourceRootNamed { String getLabel(); }
      enum SourceRootBodied { A { @Override public String toString() { return "a"; } }; public String getLabel() { return "b"; } }
      sealed interface ClosedRoot permits ClosedRootRecord { String getLabel(); }
      record ClosedRootRecord(String label) implements ClosedRoot { public String getLabel() { return label; } }
      sealed interface SubRoot permits SubRootCase { String getLabel(); }
      final class SubRootCase extends SourceRootBase implements SubRoot { public SubRootCase() {} }
      sealed interface OpenRoot permits OpenRootMore { String getLabel(); }
      non-sealed interface OpenRootMore extends OpenRoot {}
      abstract sealed class AbstractNoCase permits AbstractNoCaseFinal { public String getLabel() { return "s"; } }
      final class AbstractNoCaseFinal extends AbstractNoCase { public AbstractNoCaseFinal() {} }
      abstract sealed class SomeSealed permits SomeSealedNamed, SomeSealedPlain { public String getLabel() { return "s"; } }
      final class SomeSealedNamed extends SomeSealed implements SourceRootNamed { public SomeSealedNamed() {} }
      final class SomeSealedPlain extends SomeSealed { public SomeSealedPlain() {} }
      record SourceRootWholeDto(SourceRootBase whole) {}
      record SourceRootOtherDto(SourceRootOther whole) {}
      """;

    private ProcessorHarness.Compilation verifyWithClasses(final String holder) {
      return verify(
        """
          package demo;
          import static io.github.eschizoid.telescope.mapping.Mapping.*;
          import io.github.eschizoid.telescope.Telescope;
          """ +
          CLASSES +
          holder
      );
    }

    @Test
    @DisplayName("every row reading an unrelated record's component is refused as construction refuses it")
    void unrelatedRecordComponentIsRefusedOnEveryRow() {
      final var compilation = verifyWithClasses(
        """
        class Holder {
          static final Object A = Telescope.mapper(Tree.class, TreeDto.class,
            to(Telescope.of(Twig.class).field(Twig::label), Telescope.of(TreeDto.class).field(TreeDto::note)));
          static final Object B = Telescope.mapper(Tree.class, TreeDto.class,
            to(Telescope.of(Twig.class).field(Twig::label), TreeDto::note));
          static final Object C = Telescope.mapper(Tree.class, TreeDto.class,
            zip(Telescope.of(Twig.class).field(Twig::label), Telescope.of(TreeDto.class).field(TreeDto::note)));
          static final Object D = Telescope.mapper(Tree.class, TreeDto.class,
            when(t -> true, to(Telescope.of(Twig.class).field(Twig::label), TreeDto::note)));
          static final Object E = Telescope.mapper(Tree.class, TreeDto.class,
            when(t -> true, zip(Telescope.of(Twig.class).field(Twig::label), Telescope.of(TreeDto.class).field(TreeDto::note))));
        }
        """
      );
      assertFalse(compilation.success());
      final var toReports = compilation
        .diagnostics()
        .stream()
        .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
        .map(d -> d.getMessage(null))
        .filter(m -> m.contains(PairingMessages.sourceRowOffSource("Tree", "TreeDto", "to", "Twig", "label")))
        .count();
      final var zipReports = compilation
        .diagnostics()
        .stream()
        .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
        .map(d -> d.getMessage(null))
        .filter(m -> m.contains(PairingMessages.sourceRowOffSource("Tree", "TreeDto", "zip", "Twig", "label")))
        .count();
      assertEquals(3, toReports, compilation::errorMessages);
      assertEquals(2, zipReports, compilation::errorMessages);
    }

    @Test
    @DisplayName("source telescopes construction is certain to refuse are refused as construction refuses them")
    void sourceTelescopesConstructionRefusesAreRefused() {
      final var compilation = verifyWithClasses(
        """
        class Holder {
          static final Object A = Telescope.mapperForward(SourceRootSub.class, SourceRootDto.class,
            to(Telescope.ofBean(SourceRootOther.class).field(SourceRootOther::getLabel), SourceRootDto::note));
          static final Object B = Telescope.mapperForward(SourceRootBase.class, SourceRootNoteDto.class,
            to(Telescope.ofBean(SourceRootSub.class).field(SourceRootSub::getLabel), SourceRootNoteDto::note));
          static final Object C = Telescope.mapperForward(SourceRootSub.class, SourceRootDto.class,
            to(Telescope.of(Object.class).as(SourceRootOther.class).field(SourceRootOther::getLabel), SourceRootDto::note));
          static final Object D = Telescope.mapperForward(SourceRootSub.class, SourceRootDto.class,
            to(Telescope.ofBean(SourceRootOther.class).field(SourceRootOther::getLabel, (SourceRootOther o, String v) -> o), SourceRootDto::note));
          static final Object E = Telescope.mapperForward(SourceRootBase.class, SourceRootNoteDto.class,
            to(Telescope.ofBean(SourceRootOther.class).<SourceRootOther>as(o -> o, o -> o).field(SourceRootOther::getLabel),
              SourceRootNoteDto::note));
        }
        """
      );
      assertFalse(compilation.success());
      assertTrue(
        compilation.hasError(
          PairingMessages.sourcePathNotOnSource("SourceRootBase", "SourceRootNoteDto", "to", "SourceRootOther")
        ),
        compilation::errorMessages
      );
      assertTrue(
        compilation.hasError(
          PairingMessages.sourceRowOffSource("SourceRootSub", "SourceRootDto", "to", "SourceRootOther", "label")
        ),
        compilation::errorMessages
      );
      assertTrue(
        compilation.hasError(
          PairingMessages.sourceRowOffSource("SourceRootBase", "SourceRootNoteDto", "to", "SourceRootSub", "label")
        ),
        compilation::errorMessages
      );
      assertTrue(
        compilation.hasError(
          PairingMessages.sourcePathNarrowsOffSource("SourceRootSub", "SourceRootDto", "to", "SourceRootOther")
        ),
        compilation::errorMessages
      );
      assertTrue(
        compilation.hasError(
          PairingMessages.sourcePathNotOnSource("SourceRootSub", "SourceRootDto", "to", "SourceRootOther")
        ),
        compilation::errorMessages
      );
    }

    @Test
    @DisplayName("source telescopes construction accepts or checks on each call are accepted")
    void sourceTelescopesConstructionAcceptsAreAccepted() {
      final var compilation = verifyWithClasses(
        """
        class Holder {
          static final Object A = Telescope.mapper(SourceRootSub.class, SourceRootDto.class,
            to(Telescope.ofBean(SourceRootBase.class).field(SourceRootBase::getLabel), SourceRootDto::note));
          static final Object B = Telescope.mapper(SourceRootAbstractSub.class, SourceRootDto.class,
            zip(Telescope.ofBean(SourceRootAbstractBase.class).field(SourceRootAbstractBase::getLabel),
              Telescope.of(SourceRootDto.class).field(SourceRootDto::note)));
          static final Object C = Telescope.mapperForward(SourceRootBase.class, SourceRootNoteDto.class,
            to(Telescope.ofBean(SourceRootBase.class).as(SourceRootSub.class).field(SourceRootSub::getLabel),
              SourceRootNoteDto::note));
          static final Object D = Telescope.mapperForward(SourceRootBase.class, SourceRootNoteDto.class,
            to(Telescope.ofBean(SourceRootSub.class).field(SourceRootSub::getLabel, (SourceRootSub s, String v) -> s), SourceRootNoteDto::note));
          static final Object E = Telescope.mapperForward(SourceRootSub.class, SourceRootDto.class,
            to(Telescope.ofBean(SourceRootOther.class).fieldByName("label", String.class), SourceRootDto::note));
          static final Object F = Telescope.mapperForward(SourceRootSub.class, SourceRootDto.class,
            to(Telescope.of(SourceRootOther.class).then(Telescope.of(SourceRootOther.class).field(SourceRootOther::getLabel)),
              SourceRootDto::note));
          static final Object G = Telescope.mapper(Tree.class, TreeDto.class,
            to(Telescope.of(Tree.class).field(Tree::label), TreeDto::note), to(Tree::note, TreeDto::label));
        }
        """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }

    @Test
    @DisplayName("an interface root on a non-final source class is left to construction's per-call check")
    void interfaceRootOnANonFinalSourceIsAccepted() {
      final var compilation = verifyWithClasses(
        """
        class Holder {
          static final Object A = Telescope.mapperForward(SourceRootBase.class, SourceRootNoteDto.class,
            to(Telescope.ofBean(SourceRootNamed.class).field(SourceRootNamed::getLabel), SourceRootNoteDto::note));
          static final Object B = Telescope.mapperForward(SourceRootBase.class, SourceRootNoteDto.class,
            to(Telescope.ofBean(SourceRootNamed.class).field(SourceRootNamed::getLabel, (SourceRootNamed n, String v) -> n), SourceRootNoteDto::note));
          static final Object C = Telescope.mapperForward(SourceRootBase.class, SourceRootNoteDto.class,
            to(Telescope.ofBean(Object.class).as(SourceRootNamed.class).field(SourceRootNamed::getLabel),
              SourceRootNoteDto::note));
        }
        """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }

    @Test
    @DisplayName("an interface root on a final source class or a record is refused as construction refuses it")
    void interfaceRootOnAFinalSourceIsRefused() {
      final var compilation = verifyWithClasses(
        """
        class Holder {
          static final Object A = Telescope.mapperForward(SourceRootSub.class, SourceRootDto.class,
            to(Telescope.ofBean(SourceRootNamed.class).field(SourceRootNamed::getLabel), SourceRootDto::note));
          static final Object B = Telescope.mapper(Tree.class, TreeDto.class,
            to(Telescope.ofBean(SourceRootNamed.class).field(SourceRootNamed::getLabel, (SourceRootNamed n, String v) -> n), TreeDto::note));
        }
        """
      );
      assertFalse(compilation.success());
      assertTrue(
        compilation.hasError(
          PairingMessages.sourceRowOffSource("SourceRootSub", "SourceRootDto", "to", "SourceRootNamed", "label")
        ),
        compilation::errorMessages
      );
      assertTrue(
        compilation.hasError(PairingMessages.sourcePathNotOnSource("Tree", "TreeDto", "to", "SourceRootNamed")),
        compilation::errorMessages
      );
    }

    @Test
    @DisplayName("a root no permitted case of which can be the source is refused as construction refuses it")
    void sealedRootWithNoCaseIsRefused() {
      final var compilation = verifyWithClasses(
        """
        class Holder {
          static final Object A = Telescope.mapperForward(SourceRootBase.class, SourceRootNoteDto.class,
            to(Telescope.ofBean(ClosedRoot.class).field(ClosedRoot::getLabel, (ClosedRoot r, String v) -> r), SourceRootNoteDto::note));
          static final Object B = Telescope.mapperForward(SourceRootBase.class, SourceRootNoteDto.class,
            to(Telescope.ofBean(ClosedRoot.class).field(ClosedRoot::getLabel), SourceRootNoteDto::note));
        }
        """
      );
      assertFalse(compilation.success());
      assertEquals(2, errorCount(compilation), compilation::errorMessages);
      assertTrue(
        compilation.hasError(
          PairingMessages.sourcePathNotOnSource("SourceRootBase", "SourceRootNoteDto", "to", "ClosedRoot")
        ),
        compilation::errorMessages
      );
      assertTrue(
        compilation.hasError(
          PairingMessages.sourceRowOffSource("SourceRootBase", "SourceRootNoteDto", "to", "ClosedRoot", "label")
        ),
        compilation::errorMessages
      );
    }

    @Test
    @DisplayName("a sealed root with a case the source may be is left to construction's per-call check")
    void sealedRootWithAPossibleCaseIsAccepted() {
      final var compilation = verifyWithClasses(
        """
        class Holder {
          static final Object A = Telescope.mapperForward(SourceRootBase.class, SourceRootNoteDto.class,
            to(Telescope.ofBean(SubRoot.class).field(SubRoot::getLabel, (SubRoot r, String v) -> r), SourceRootNoteDto::note));
          static final Object B = Telescope.mapperForward(SourceRootBase.class, SourceRootNoteDto.class,
            to(Telescope.ofBean(OpenRoot.class).field(OpenRoot::getLabel, (OpenRoot r, String v) -> r), SourceRootNoteDto::note));
        }
        """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }

    @Test
    @DisplayName("a sealed source decides an interface root through its permitted cases, as construction does")
    void sealedSourceDecidesThroughItsCases() {
      final var compilation = verifyWithClasses(
        """
        class Holder {
          static final Object A = Telescope.mapperForward(AbstractNoCase.class, SourceRootNoteDto.class,
            to(Telescope.ofBean(SourceRootNamed.class).field(SourceRootNamed::getLabel), SourceRootNoteDto::note));
          static final Object B = Telescope.mapperForward(SomeSealed.class, SourceRootNoteDto.class,
            to(Telescope.ofBean(SourceRootNamed.class).field(SourceRootNamed::getLabel), SourceRootNoteDto::note));
        }
        """
      );
      assertFalse(compilation.success());
      assertEquals(1, errorCount(compilation), compilation::errorMessages);
      assertTrue(
        compilation.hasError(
          PairingMessages.sourceRowOffSource("AbstractNoCase", "SourceRootNoteDto", "to", "SourceRootNamed", "label")
        ),
        compilation::errorMessages
      );
    }

    @Test
    @DisplayName(
      "a call whose source is an enum is not verified, so construction alone refuses an interface root on it"
    )
    void enumSourceIsLeftToConstruction() {
      final var compilation = verifyWithClasses(
        """
        class Holder {
          static final Object A = Telescope.mapperForward(SourceRootBodied.class, SourceRootNoteDto.class,
            to(Telescope.ofBean(SourceRootNamed.class).field(SourceRootNamed::getLabel, (SourceRootNamed n, String v) -> n), SourceRootNoteDto::note));
        }
        """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }

    @Test
    @DisplayName("a source path that reads the root value is refused only when no source can be its root")
    void rootValuePaths() {
      final var compilation = verifyWithClasses(
        """
        class Holder {
          static final Object A = Telescope.mapperForward(SourceRootSub.class, SourceRootOtherDto.class,
            to(Telescope.ofBean(SourceRootOther.class).filter(o -> true).observe(o -> {}), SourceRootOtherDto::whole));
          static final Object B = Telescope.mapper(SourceRootSub.class, SourceRootWholeDto.class,
            to(Telescope.ofBean(SourceRootBase.class), SourceRootWholeDto::whole));
          static final Object C = Telescope.mapperForward(SourceRootSub.class, SourceRootDto.class,
            to(Telescope.of(Object.class).as(Object.class).as(SourceRootOther.class).field(SourceRootOther::getLabel),
              SourceRootDto::note));
        }
        """
      );
      assertFalse(compilation.success());
      assertEquals(2, errorCount(compilation), compilation::errorMessages);
      assertTrue(
        compilation.hasError(
          PairingMessages.sourcePathNotOnSource("SourceRootSub", "SourceRootOtherDto", "to", "SourceRootOther")
        ),
        compilation::errorMessages
      );
      assertTrue(
        compilation.hasError(
          PairingMessages.sourcePathNarrowsOffSource("SourceRootSub", "SourceRootDto", "to", "SourceRootOther")
        ),
        compilation::errorMessages
      );
    }

    @Test
    @DisplayName("paths the verifier cannot read are left to construction, and the rest of the class is still verified")
    void unreadablePathsAreLeftToConstruction() {
      final var compilation = verifyWithClasses(
        """
        class Paths {
          static Telescope<SourceRootOther, String> other() {
            return Telescope.ofBean(SourceRootOther.class).field(SourceRootOther::getLabel);
          }
          static <T> Telescope<T, T> of(Class<T> type) { return Telescope.ofBean(type); }
        }
        class Holder {
          static final Telescope<SourceRootOther, String> HELD =
            Telescope.ofBean(SourceRootOther.class).field(SourceRootOther::getLabel);
          static final Telescope<SourceRootOther, String> HELD_TARGET =
            Telescope.ofBean(SourceRootOther.class).field(SourceRootOther::getLabel);
          static final Class<SourceRootOther> OTHER = SourceRootOther.class;
          static Telescope<SourceRootOther, String> local() { return Paths.other(); }
          static final Object A = Telescope.mapperForward(SourceRootSub.class, SourceRootDto.class, to(HELD, SourceRootDto::note));
          static final Object B = Telescope.mapperForward(SourceRootSub.class, SourceRootDto.class,
            to(Paths.of(SourceRootOther.class).field(SourceRootOther::getLabel), SourceRootDto::note));
          static final Object C = Telescope.mapperForward(SourceRootSub.class, SourceRootDto.class, to(local(), SourceRootDto::note));
          static final Object D = Telescope.mapperForward(SourceRootDto.class, SourceRootNoteDto.class,
            to(SourceRootDto::note, HELD_TARGET));
          static final Object E = Telescope.mapperForward(SourceRootSub.class, SourceRootDto.class,
            to(Telescope.ofBean(OTHER).field((SourceRootOther o) -> o.getLabel(), (SourceRootOther o, String v) -> o), SourceRootDto::note));
          static final Object F = Telescope.mapperForward(SourceRootSub.class, SourceRootDto.class,
            to(Telescope.ofBean(SourceRootOther.class).field(o -> o.getLabel()), SourceRootDto::note));
          static final Object G = Telescope.mapperForward(SourceRootSub.class, SourceRootDto.class,
            to(Telescope.of(Object.class).as(OTHER).field(SourceRootOther::getLabel), SourceRootDto::note));
          static final Object H = Telescope.mapperForward(SourceRootSub.class, SourceRootOtherDto.class,
            to(Telescope.ofBean(OTHER), SourceRootOtherDto::whole));
          static final Object I = Telescope.mapperForward(SourceRootSub.class, SourceRootDto.class,
            to(Telescope.ofBean(OTHER).as((SourceRootOther o) -> o, (SourceRootOther o) -> o).field(SourceRootOther::getLabel),
              SourceRootDto::note));
          static final Object Z = Telescope.mapperForward(SourceRootSub.class, SourceRootDto.class,
            to(Telescope.ofBean(SourceRootOther.class).field(SourceRootOther::getLabel), SourceRootDto::note));
        }
        """
      );
      // Only the last row, which the verifier can read, is reported: each shape above is passed
      // over
      // without stopping the scan of the class.
      assertFalse(compilation.success());
      assertEquals(1, errorCount(compilation), compilation::errorMessages);
      assertTrue(
        compilation.hasError(
          PairingMessages.sourceRowOffSource("SourceRootSub", "SourceRootDto", "to", "SourceRootOther", "label")
        ),
        compilation::errorMessages
      );
    }
  }

  private static long errorCount(final ProcessorHarness.Compilation compilation) {
    return compilation
      .diagnostics()
      .stream()
      .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
      .count();
  }

  private static ProcessorHarness.Compilation verify(final String code) {
    return verify(List.of(), code);
  }

  private static ProcessorHarness.Compilation verify(final List<String> options, final String code) {
    // Full pipeline (not -proc:only): the verifier scans from a post-ANALYZE task listener, which
    // never fires when compilation stops after the processing rounds.
    return compileFully(List.of(new MapperVerifierProcessor()), options, source("demo.Holder", code));
  }

  @Nested
  @DisplayName("Strict factories — completeness")
  class Completeness {

    @Test
    @DisplayName("an unmatched target field is a compile error with the construction-time message")
    void unmatchedTargetErrors() {
      final var compilation = verify(
        """
        package demo;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.conversion.TwoWayMapper;
        record Src(String a) {}
        record Tgt(String a, String b) {}
        class Holder {
          static final TwoWayMapper<Src, Tgt> M = Telescope.mapper(Src.class, Tgt.class);
        }
        """
      );
      assertFalse(compilation.success(), () -> compilation.errorMessages());
      assertTrue(compilation.hasError("target field 'b' has no same-name source"), () -> compilation.errorMessages());
    }

    @Test
    @DisplayName("an unmatched source field is a compile error with the construction-time message")
    void unmatchedSourceErrors() {
      final var compilation = verify(
        """
        package demo;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.conversion.TwoWayMapper;
        record Src(String a, String extra) {}
        record Tgt(String a) {}
        class Holder {
          static final TwoWayMapper<Src, Tgt> M = Telescope.mapper(Src.class, Tgt.class);
        }
        """
      );
      assertFalse(compilation.success(), () -> compilation.errorMessages());
      assertTrue(compilation.hasError("source field 'extra' has no same-name target"), () ->
        compilation.errorMessages()
      );
    }

    @Test
    @DisplayName(
      "a target field whose same-name source a rename reads is a compile error with the construction-time message"
    )
    void aTargetARenameLeavesErrors() {
      final var compilation = verify(
        """
        package demo;
        import static io.github.eschizoid.telescope.mapping.Mapping.to;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.conversion.TwoWayMapper;
        record Src(String n) {}
        record Tgt(String label, String n) {}
        class Holder {
          static final TwoWayMapper<Src, Tgt> M = Telescope.mapper(Src.class, Tgt.class, to(Src::n, Tgt::label));
        }
        """
      );
      assertFalse(compilation.success(), () -> compilation.errorMessages());
      assertTrue(
        compilation.hasError(PairingMessages.sameNameSourceRead("Src", "Tgt", "field", "field", "n")),
        compilation::errorMessages
      );
    }

    @Test
    @DisplayName("a renamed field, at the mapper's pair or a nested one, is not held to the shape of its namesake")
    void aRenamedFieldIsNotHeldToItsNamesakesShape() {
      final var compilation = verify(
        """
        package demo;
        import static io.github.eschizoid.telescope.mapping.Mapping.constant;
        import static io.github.eschizoid.telescope.mapping.Mapping.to;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.conversion.ForwardMapper;
        import io.github.eschizoid.telescope.conversion.TwoWayMapper;
        record Num(Integer n) {}
        record NumDto(String label, Long n) {}
        record Outer(String id, Num in) {}
        record OuterDto(String id, NumDto in) {}
        class Holder {
          static String show(Integer n) { return "#" + n; }
          static Integer read(String s) { return Integer.valueOf(s.substring(1)); }
          static final TwoWayMapper<Num, NumDto> FLAT =
            Telescope.mapper(Num.class, NumDto.class, to(Num::n, NumDto::label, Holder::show, Holder::read),
              constant(NumDto::n, 5L));
          static final ForwardMapper<Outer, OuterDto> NESTED =
            Telescope.mapperForward(Outer.class, OuterDto.class, to(Num::n, NumDto::label, Holder::show, Holder::read));
        }
        """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }

    @Test
    @DisplayName(
      "a target field whose same-name source a rename reads, at a nested pair with rows, is a compile error with the construction-time message"
    )
    void aTargetANestedRenameLeavesErrors() {
      final var compilation = verify(
        """
        package demo;
        import static io.github.eschizoid.telescope.mapping.Mapping.to;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.conversion.TwoWayMapper;
        record Num(Integer n) {}
        record NumDto(String label, Long n) {}
        record Outer(String id, Num in) {}
        record OuterDto(String id, NumDto in) {}
        class Holder {
          static String show(Integer n) { return "#" + n; }
          static Integer read(String s) { return Integer.valueOf(s.substring(1)); }
          static final TwoWayMapper<Outer, OuterDto> NESTED =
            Telescope.mapper(Outer.class, OuterDto.class, to(Num::n, NumDto::label, Holder::show, Holder::read));
        }
        """
      );
      assertFalse(compilation.success(), () -> compilation.errorMessages());
      assertTrue(
        compilation.hasError(PairingMessages.sameNameSourceRead("Num", "NumDto", "field", "field", "n")),
        compilation::errorMessages
      );
    }

    @Test
    @DisplayName(
      "a target field whose same-name source a rename reads, beside a constant on another field, is a compile error"
    )
    void aTargetARenameLeavesBesideAnUnrelatedConstantErrors() {
      final var compilation = verify(
        """
        package demo;
        import static io.github.eschizoid.telescope.mapping.Mapping.constant;
        import static io.github.eschizoid.telescope.mapping.Mapping.to;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.conversion.TwoWayMapper;
        record Src(String n) {}
        record Tgt(String label, String n, String x) {}
        class Holder {
          static final TwoWayMapper<Src, Tgt> M =
            Telescope.mapper(Src.class, Tgt.class, to(Src::n, Tgt::label), constant(Tgt::x, "k"));
        }
        """
      );
      assertFalse(compilation.success(), () -> compilation.errorMessages());
      assertTrue(
        compilation.hasError(PairingMessages.sameNameSourceRead("Src", "Tgt", "field", "field", "n")),
        compilation::errorMessages
      );
    }

    @Test
    @DisplayName(
      "a target field a nested rename leaves is a compile error beside a constant on the mapper's own target"
    )
    void aNestedRenameBesideAnOwnTargetConstantErrors() {
      final var compilation = verify(
        """
        package demo;
        import static io.github.eschizoid.telescope.mapping.Mapping.constant;
        import static io.github.eschizoid.telescope.mapping.Mapping.to;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.conversion.TwoWayMapper;
        record Src(String n) {}
        record Tgt(String label, String n) {}
        record Out(String id, String k, Src in) {}
        record OutD(String id, String k, Tgt in) {}
        class Holder {
          static final TwoWayMapper<Out, OutD> M =
            Telescope.mapper(Out.class, OutD.class, constant(OutD::k, "c"), to(Src::n, Tgt::label));
        }
        """
      );
      assertFalse(compilation.success(), () -> compilation.errorMessages());
      assertTrue(
        compilation.hasError(PairingMessages.sameNameSourceRead("Src", "Tgt", "field", "field", "n")),
        compilation::errorMessages
      );
    }

    @Test
    @DisplayName("a constant on a path writing the target field a nested rename leaves compiles clean")
    void anOuterPathConstantWritingTheNestedNamesakeCompiles() {
      final var compilation = verify(
        """
        package demo;
        import static io.github.eschizoid.telescope.mapping.Mapping.constant;
        import static io.github.eschizoid.telescope.mapping.Mapping.to;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.conversion.TwoWayMapper;
        record Src(String n) {}
        record Tgt(String label, String n) {}
        record Out(String id, Src in) {}
        record OutD(String id, Tgt in) {}
        class Holder {
          static final TwoWayMapper<Out, OutD> M = Telescope.mapper(Out.class, OutD.class,
            constant(Telescope.of(OutD.class).field(OutD::in).field(Tgt::n), "k"), to(Src::n, Tgt::label));
        }
        """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }

    @Test
    @DisplayName("a complete same-name mapper compiles clean")
    void cleanMapperPasses() {
      final var compilation = verify(
        """
        package demo;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.conversion.TwoWayMapper;
        record Src(String a, Integer n) {}
        record Tgt(String a, Integer n) {}
        class Holder {
          static final TwoWayMapper<Src, Tgt> M = Telescope.mapper(Src.class, Tgt.class);
        }
        """
      );
      assertTrue(compilation.success(), () -> compilation.errorMessages());
    }

    @Test
    @DisplayName("a rename row claims both sides — the renamed pair is not reported unmatched")
    void renameRowClaims() {
      final var compilation = verify(
        """
        package demo;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.conversion.TwoWayMapper;
        import io.github.eschizoid.telescope.mapping.Mapping;
        record Src(String email) {}
        record Tgt(String contactEmail) {}
        class Holder {
          static final TwoWayMapper<Src, Tgt> M = Telescope.mapper(
            Src.class, Tgt.class, Mapping.to(Src::email, Tgt::contactEmail));
        }
        """
      );
      assertTrue(compilation.success(), () -> compilation.errorMessages());
    }

    @Test
    @DisplayName("mapperForward is lenient by contract — unmatched fields are not reported")
    void mapperForwardLenient() {
      final var compilation = verify(
        """
        package demo;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.conversion.ForwardMapper;
        record Src(String a) {}
        record Tgt(String a, String b) {}
        class Holder {
          static final ForwardMapper<Src, Tgt> M = Telescope.mapperForward(Src.class, Tgt.class);
        }
        """
      );
      assertTrue(compilation.success(), () -> compilation.errorMessages());
    }
  }

  @Nested
  @DisplayName("Enum pairs — constant names checked in each direction the mapper converts")
  class EnumPairs {

    @Test
    @DisplayName("two enums with the same constants compile clean under a strict mapper")
    void sameConstantsPass() {
      final var compilation = verify(
        """
        package demo;
        import io.github.eschizoid.telescope.Telescope;
        enum Ea { A, B }
        enum Eb { A, B }
        record Src(Ea status, java.util.List<Ea> history) {}
        record Tgt(Eb status, java.util.List<Eb> history) {}
        class Holder { static final Object M = Telescope.mapper(Src.class, Tgt.class); }
        """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }

    @Test
    @DisplayName("a target constant the source lacks is an error under a strict mapper, naming the constant")
    void supersetTargetErrorsWhenStrict() {
      final var compilation = verify(
        """
        package demo;
        import io.github.eschizoid.telescope.Telescope;
        enum Ea { A, B }
        enum Eb { A, B, C }
        record Src(Ea status) {}
        record Tgt(Eb status) {}
        class Holder { static final Object M = Telescope.mapper(Src.class, Tgt.class); }
        """
      );
      assertFalse(compilation.success(), compilation::errorMessages);
      assertTrue(
        compilation.hasError("demo.Ea has no constant named C, which the backward direction needs"),
        compilation::errorMessages
      );
    }

    @Test
    @DisplayName("enums in an EnumSet are an error, since no rebuild can build an EnumSet")
    void enumSetIsRefused() {
      final var compilation = verify(
        """
        package demo;
        import io.github.eschizoid.telescope.Telescope;
        enum Ea { A, B }
        enum Eb { A, B }
        record Src(java.util.EnumSet<Ea> items) {}
        record Tgt(java.util.EnumSet<Eb> items) {}
        class Holder { static final Object M = Telescope.mapper(Src.class, Tgt.class); }
        """
      );
      assertFalse(compilation.success(), compilation::errorMessages);
      assertTrue(compilation.hasError("java.util.EnumSet has no instance of its own"), compilation::errorMessages);
    }

    @Test
    @DisplayName(
      "a container with no reachable constructor is an error unless it offers the builder construction falls back to"
    )
    void anUnbuildableContainerIsAnErrorWithoutAPublicNoArgBuilder() {
      final var compilation = verify(
        """
        package demo;
        import io.github.eschizoid.telescope.Telescope;
        enum Ea { A, B }
        enum Eb { A, B }
        class Bag<E> extends java.util.ArrayList<E> {
          private Bag() {}
          static String builder(final int n) { return ""; }
        }
        record Src(Bag<Ea> items) {}
        record Tgt(Bag<Eb> items) {}
        class Holder { static final Object M = Telescope.mapper(Src.class, Tgt.class); }
        """
      );
      assertFalse(compilation.success(), compilation::errorMessages);
      assertTrue(
        compilation.hasError("demo.Bag has no no-argument constructor a rebuild can call"),
        compilation::errorMessages
      );
      final var withBuilder = verify(
        """
        package demo;
        import io.github.eschizoid.telescope.Telescope;
        enum Ea { A, B }
        enum Eb { A, B }
        class Bag<E> extends java.util.ArrayList<E> {
          private Bag() {}
          public static Builder builder() { return new Builder(); }
          public static final class Builder {
            public Bag<Object> build() { return new Bag<>(); }
          }
        }
        record Src(Bag<Ea> items) {}
        record Tgt(Bag<Eb> items) {}
        class Holder { static final Object M = Telescope.mapper(Src.class, Tgt.class); }
        """
      );
      assertTrue(withBuilder.success(), withBuilder::errorMessages);
    }

    @Test
    @DisplayName("a target constant the source lacks compiles clean on a mapperForward row")
    void supersetTargetPassesForwardOnly() {
      final var compilation = verify(
        """
        package demo;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.mapping.Mapping;
        enum Ea { A, B }
        enum Eb { A, B, C }
        record Src(Ea status) {}
        record Tgt(Eb status) {}
        class Holder {
          static final Object M = Telescope.mapperForward(Src.class, Tgt.class, Mapping.to(Src::status, Tgt::status));
        }
        """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }

    @Test
    @DisplayName("a source constant the target lacks is an error on a mapperForward row, naming the constant")
    void missingTargetConstantErrorsForwardOnly() {
      final var compilation = verify(
        """
        package demo;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.mapping.Mapping;
        enum Ea { A, B, C }
        enum Eb { A }
        record Src(Ea status) {}
        record Tgt(Eb status) {}
        class Holder {
          static final Object M = Telescope.mapperForward(Src.class, Tgt.class, Mapping.to(Src::status, Tgt::status));
        }
        """
      );
      assertFalse(compilation.success(), compilation::errorMessages);
      assertTrue(compilation.hasError("demo.Eb has no constant named B, C."), compilation::errorMessages);
    }
  }

  @Nested
  @DisplayName("Shape checks — the shared pairing lattice at compile time")
  class ShapeChecks {

    @Test
    @DisplayName("a same-typed to(...) rename over incompatible scalars errors with the 4-arg pointer")
    void incompatibleRenameErrors() {
      final var compilation = verify(
        """
        package demo;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.conversion.TwoWayMapper;
        import io.github.eschizoid.telescope.mapping.Mapping;
        record Src(Integer count) {}
        record Tgt(Boolean label) {}
        class Holder {
          static final TwoWayMapper<Src, Tgt> M = Telescope.mapper(
            Src.class, Tgt.class, Mapping.to(Src::count, Tgt::label));
        }
        """
      );
      assertFalse(compilation.success(), () -> compilation.errorMessages());
      assertTrue(compilation.hasError("incompatible source/target shapes"), () -> compilation.errorMessages());
      assertTrue(compilation.hasError("to(src, tgt, forward, backward)"), () -> compilation.errorMessages());
    }

    @Test
    @DisplayName("an incompatible same-name field inside a NESTED auto-recursed pair errors")
    void nestedIncompatibleErrors() {
      final var compilation = verify(
        """
        package demo;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.conversion.TwoWayMapper;
        record SrcIn(Integer v) {}
        record TgtIn(Boolean v) {}
        record Src(SrcIn in) {}
        record Tgt(TgtIn in) {}
        class Holder {
          static final TwoWayMapper<Src, Tgt> M = Telescope.mapper(Src.class, Tgt.class);
        }
        """
      );
      assertFalse(compilation.success(), () -> compilation.errorMessages());
      assertTrue(compilation.hasError("incompatible source/target shapes"), () -> compilation.errorMessages());
    }

    @Test
    @DisplayName("container elements are shape-checked through the lift — List<Integer> vs List<Boolean>")
    void liftedElementIncompatibleErrors() {
      final var compilation = verify(
        """
        package demo;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.conversion.TwoWayMapper;
        import java.util.List;
        record Src(List<Integer> xs) {}
        record Tgt(List<Boolean> xs) {}
        class Holder {
          static final TwoWayMapper<Src, Tgt> M = Telescope.mapper(Src.class, Tgt.class);
        }
        """
      );
      assertFalse(compilation.success(), () -> compilation.errorMessages());
      assertTrue(compilation.hasError("incompatible source/target shapes"), () -> compilation.errorMessages());
    }

    @Test
    @DisplayName("a 4-arg to(...) carries the user's conversion — no shape error")
    void fourArgTransformPasses() {
      final var compilation = verify(
        """
        package demo;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.conversion.TwoWayMapper;
        import io.github.eschizoid.telescope.mapping.Mapping;
        record Src(Integer count) {}
        record Tgt(String label) {}
        class Holder {
          static final TwoWayMapper<Src, Tgt> M = Telescope.mapper(
            Src.class, Tgt.class,
            Mapping.to(Src::count, Tgt::label, i -> i == null ? null : String.valueOf(i), s -> s == null ? null : Integer.parseInt(s)));
        }
        """
      );
      assertTrue(compilation.success(), () -> compilation.errorMessages());
    }
  }

  @Nested
  @DisplayName("Degradation — never guess, never false-positive")
  class Degradation {

    @Test
    @DisplayName("a dynamic row disables completeness but visible rows are still shape-checked")
    void dynamicRowKeepsVisibleChecks() {
      final var compilation = verify(
        """
        package demo;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.conversion.TwoWayMapper;
        import io.github.eschizoid.telescope.mapping.Mapping;
        record Src(Integer count, String orphan) {}
        record Tgt(Boolean label) {}
        class Holder {
          static Mapping<Src, Tgt> helperRow() { return null; }
          static final TwoWayMapper<Src, Tgt> M = Telescope.mapper(
            Src.class, Tgt.class, Mapping.to(Src::count, Tgt::label), helperRow());
        }
        """
      );
      assertFalse(compilation.success(), () -> compilation.errorMessages());
      assertTrue(compilation.hasError("incompatible source/target shapes"), () -> compilation.errorMessages());
      assertFalse(compilation.hasError("has no same-name"), () -> compilation.errorMessages());
    }

    @Test
    @DisplayName("a non-literal class argument skips the site entirely")
    void nonLiteralClassSkips() {
      final var compilation = verify(
        """
        package demo;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.conversion.TwoWayMapper;
        record Src(String a) {}
        record Tgt(String a, String b) {}
        class Holder {
          static final Class<Src> SRC = Src.class;
          static final TwoWayMapper<Src, Tgt> M = Telescope.mapper(SRC, Tgt.class);
        }
        """
      );
      assertTrue(compilation.success(), () -> compilation.errorMessages());
    }

    @Test
    @DisplayName("@UncheckedMapping on the enclosing field exempts the site")
    void uncheckedMappingSuppresses() {
      final var compilation = verify(
        """
        package demo;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.annotations.UncheckedMapping;
        import io.github.eschizoid.telescope.conversion.TwoWayMapper;
        record Src(String a) {}
        record Tgt(String a, String b) {}
        class Holder {
          @UncheckedMapping("intentionally partial in this test")
          static final TwoWayMapper<Src, Tgt> M = Telescope.mapper(Src.class, Tgt.class);
        }
        """
      );
      assertTrue(compilation.success(), () -> compilation.errorMessages());
    }

    @Test
    @DisplayName("-Atelescope.verify=off disables the verifier")
    void offFlagDisables() {
      final var compilation = verify(
        List.of("-Atelescope.verify=off"),
        """
        package demo;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.conversion.TwoWayMapper;
        record Src(String a) {}
        record Tgt(String a, String b) {}
        class Holder {
          static final TwoWayMapper<Src, Tgt> M = Telescope.mapper(Src.class, Tgt.class);
        }
        """
      );
      assertTrue(compilation.success(), () -> compilation.errorMessages());
    }

    @Test
    @DisplayName("-Atelescope.verify=warn reports a WARNING and the build stays green")
    void warnModeWarns() {
      final var compilation = verify(
        List.of("-Atelescope.verify=warn"),
        """
        package demo;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.conversion.TwoWayMapper;
        record Src(String a) {}
        record Tgt(String a, String b) {}
        class Holder {
          static final TwoWayMapper<Src, Tgt> M = Telescope.mapper(Src.class, Tgt.class);
        }
        """
      );
      assertTrue(compilation.success(), () -> compilation.errorMessages());
      final var warned = compilation
        .diagnostics()
        .stream()
        .anyMatch(
          d ->
            d.getKind() == Diagnostic.Kind.WARNING &&
            d.getMessage(null) != null &&
            d.getMessage(null).contains("has no same-name source")
        );
      assertTrue(warned, "expected the completeness diagnostic at WARNING severity");
    }
  }

  @Nested
  @DisplayName("WriteHint validation")
  class WriteHints {

    @Test
    @DisplayName("writeBean targeting a record errors with the construction-time message")
    void writeBeanOnRecordErrors() {
      final var compilation = verify(
        """
        package demo;
        import static io.github.eschizoid.telescope.mapping.Mapping.SETTERS;
        import static io.github.eschizoid.telescope.mapping.Mapping.writeBean;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.conversion.TwoWayMapper;
        record Src(String a) {}
        record Tgt(String a) {}
        class Holder {
          static final TwoWayMapper<Src, Tgt> M = Telescope.mapper(Src.class, Tgt.class, writeBean(Tgt.class, SETTERS));
        }
        """
      );
      assertFalse(compilation.success(), () -> compilation.errorMessages());
      assertTrue(compilation.hasError("writeBean hint targets a record class"), () -> compilation.errorMessages());
    }
  }

  @Test
  @DisplayName("a when-wrapped constant is permissive exactly like a bare one — no completeness error")
  void whenWrappedConstantIsPermissive() {
    final var compilation = verify(
      """
      package demo;
      import io.github.eschizoid.telescope.Telescope;
      import io.github.eschizoid.telescope.conversion.TwoWayMapper;
      import io.github.eschizoid.telescope.mapping.Mapping;
      record Src(String a) {}
      record Tgt(String a, String extra) {}
      class Holder {
        static final TwoWayMapper<Src, Tgt> M = Telescope.mapper(
          Src.class, Tgt.class, Mapping.when(s -> true, Mapping.constant(Tgt::extra, "x")));
      }
      """
    );
    assertTrue(compilation.success(), () -> compilation.errorMessages());
  }

  @Test
  @DisplayName("a toOneWay row claims its fields — the renamed pair is not reported unmatched")
  void toOneWayRowClaims() {
    final var compilation = verify(
      """
      package demo;
      import io.github.eschizoid.telescope.Telescope;
      import io.github.eschizoid.telescope.conversion.ForwardMapper;
      import io.github.eschizoid.telescope.mapping.Mapping;
      record Src(Integer count) {}
      record Tgt(String label) {}
      class Holder {
        static final ForwardMapper<Src, Tgt> M = Telescope.mapperForward(
          Src.class, Tgt.class, Mapping.toOneWay(Src::count, Tgt::label, i -> String.valueOf(i)));
      }
      """
    );
    assertTrue(compilation.success(), () -> compilation.errorMessages());
  }

  @Test
  @DisplayName("an identical wildcard-bearing field pair is accepted, as the runtime accepts it")
  void wildcardIdentityAccepted() {
    final var compilation = verify(
      """
      package demo;
      import io.github.eschizoid.telescope.Telescope;
      import io.github.eschizoid.telescope.conversion.TwoWayMapper;
      import java.util.List;
      record Src(List<? extends CharSequence> xs) {}
      record Tgt(List<? extends CharSequence> xs) {}
      class Holder {
        static final TwoWayMapper<Src, Tgt> M = Telescope.mapper(Src.class, Tgt.class);
      }
      """
    );
    assertTrue(compilation.success(), () -> compilation.errorMessages());
  }

  @Test
  @DisplayName("a sorted set of a converted element that is not Comparable is reported at compile time")
  void unorderableSortedElementReported() {
    final var compilation = verify(
      """
      package demo;
      import io.github.eschizoid.telescope.Telescope;
      import io.github.eschizoid.telescope.conversion.TwoWayMapper;
      import java.util.SortedSet;
      record Leaf(String v) implements Comparable<Leaf> { public int compareTo(Leaf o) { return v.compareTo(o.v()); } }
      record LeafDto(String v) {}
      record Src(SortedSet<Leaf> xs) {}
      record Tgt(SortedSet<LeafDto> xs) {}
      class Holder {
        static final TwoWayMapper<Src, Tgt> M = Telescope.mapper(Src.class, Tgt.class);
      }
      """
    );
    assertFalse(compilation.success(), "the verifier should report the pair");
    assertTrue(compilation.errorMessages().contains("does not implement Comparable"), () ->
      compilation.errorMessages()
    );
  }

  @Test
  @DisplayName("wildcards with different bounds are reported at compile time, as the runtime refuses them")
  void wildcardBoundsMismatchReported() {
    final var compilation = verify(
      """
      package demo;
      import io.github.eschizoid.telescope.Telescope;
      import io.github.eschizoid.telescope.conversion.TwoWayMapper;
      import java.util.List;
      record Src(List<? super String> xs) {}
      record Tgt(List<? super Integer> xs) {}
      class Holder {
        static final TwoWayMapper<Src, Tgt> M = Telescope.mapper(Src.class, Tgt.class);
      }
      """
    );
    assertFalse(compilation.success(), "the verifier should report the pair");
    assertTrue(compilation.errorMessages().contains("xs"), () -> compilation.errorMessages());
  }

  @Test
  @DisplayName("rows on a generic source class still claim their fields (erasure-matched owners)")
  void genericOwnerRowsClaim() {
    final var compilation = verify(
      """
      package demo;
      import io.github.eschizoid.telescope.Telescope;
      import io.github.eschizoid.telescope.conversion.TwoWayMapper;
      import io.github.eschizoid.telescope.mapping.Mapping;
      record Box<T>(String payload) {}
      record BoxDto(String data) {}
      class Holder {
        @SuppressWarnings("rawtypes")
        static final TwoWayMapper<Box, BoxDto> M = Telescope.mapper(
          Box.class, BoxDto.class, Mapping.<Box, BoxDto, String>to(Box::payload, BoxDto::data));
      }
      """
    );
    assertTrue(compilation.success(), () -> compilation.errorMessages());
  }

  @Test
  @DisplayName("duplicate rows for the same target field error with the construction-time message")
  void duplicateTargetRowErrors() {
    final var compilation = verify(
      """
      package demo;
      import io.github.eschizoid.telescope.Telescope;
      import io.github.eschizoid.telescope.conversion.TwoWayMapper;
      import io.github.eschizoid.telescope.mapping.Mapping;
      record Src(String a, String b) {}
      record Tgt(String x) {}
      class Holder {
        static final TwoWayMapper<Src, Tgt> M = Telescope.mapper(
          Src.class, Tgt.class, Mapping.to(Src::a, Tgt::x), Mapping.to(Src::b, Tgt::x));
      }
      """
    );
    assertFalse(compilation.success(), () -> compilation.errorMessages());
    assertTrue(compilation.hasError("duplicate override row for target field 'x'"), () -> compilation.errorMessages());
    // The duplicate-target error is the only diagnostic — 'b' must not cascade as unmatched-source
    // because the duplicate row still consumes 'b' from the source side.
    final var errors = compilation
      .diagnostics()
      .stream()
      .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
      .count();
    assertEquals(
      1,
      errors,
      () -> "the duplicate must not cascade into unmatched-field errors:\n" + compilation.errorMessages()
    );
  }

  @Test
  @DisplayName("a call site inside a NESTED class is diagnosed exactly once, not once per enclosing type")
  void nestedClassCallSiteDiagnosedOnce() {
    final var compilation = verify(
      """
      package demo;
      import io.github.eschizoid.telescope.Telescope;
      import io.github.eschizoid.telescope.conversion.TwoWayMapper;
      record Src(String a) {}
      record Tgt(String a, String b) {}
      class Holder {
        static class Inner {
          static final TwoWayMapper<Src, Tgt> M = Telescope.mapper(Src.class, Tgt.class);
        }
      }
      """
    );
    assertFalse(compilation.success(), () -> compilation.errorMessages());
    final var errors = compilation
      .diagnostics()
      .stream()
      .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
      .count();
    assertEquals(
      1,
      errors,
      () ->
        "ANALYZE fires per type declaration; the nested subtree must be scanned once:\n" + compilation.errorMessages()
    );
  }

  @Test
  @DisplayName("exactly one diagnostic per problem — no cascade from a single unmatched field")
  void singleDiagnosticPerProblem() {
    final var compilation = verify(
      """
      package demo;
      import io.github.eschizoid.telescope.Telescope;
      import io.github.eschizoid.telescope.conversion.TwoWayMapper;
      record Src(String a) {}
      record Tgt(String a, String b) {}
      class Holder {
        static final TwoWayMapper<Src, Tgt> M = Telescope.mapper(Src.class, Tgt.class);
      }
      """
    );
    final var errors = compilation
      .diagnostics()
      .stream()
      .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
      .count();
    assertEquals(1, errors, () -> compilation.errorMessages());
  }

  @Nested
  @DisplayName("Sealed interfaces and cases rows")
  class SealedCases {

    private static final String SHAPES = """
      sealed interface Shape permits Circle, Square {}
      record Circle(double radius) implements Shape {}
      record Square(double side) implements Shape {}
      sealed interface ShapeDto permits CircleDto, SquareDto {}
      record CircleDto(double radius) implements ShapeDto {}
      record SquareDto(double side) implements ShapeDto {}
      record Plain(double radius) {}
      """;

    private ProcessorHarness.Compilation verifyWithShapes(final String rest) {
      return verify(
        """
          package demo;
          import static io.github.eschizoid.telescope.mapping.Cases.cases;
          import io.github.eschizoid.telescope.Telescope;
          """ +
          SHAPES +
          rest
      );
    }

    @Test
    @DisplayName("a sealed value in a field pairs case by case, so the pair is not reported as incompatible")
    void aSealedFieldIsNotReported() {
      final var compilation = verifyWithShapes(
        """
        record Holder(Shape main) {}
        record HolderDto(ShapeDto main) {}
        class Calls { static final Object M = Telescope.mapper(Holder.class, HolderDto.class); }
        """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }

    @Test
    @DisplayName("rows pairing each case of the call's own sealed pair compile clean")
    void rowsPairingEachCaseCompile() {
      final var compilation = verifyWithShapes(
        """
        class Calls {
          static final Object M = Telescope.mapper(
            Shape.class, ShapeDto.class, cases(Circle.class, CircleDto.class), cases(Square.class, SquareDto.class));
        }
        """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }

    @Test
    @DisplayName("a row naming a class no sealed interface permits is reported in construction's words")
    void aRowNamingNoCaseIsReported() {
      final var compilation = verifyWithShapes(
        """
        class Calls {
          static final Object M = Telescope.mapper(Shape.class, ShapeDto.class, cases(Plain.class, CircleDto.class));
        }
        """
      );
      assertFalse(compilation.success());
      final var owed = PairingMessages.notACase(PairingMessages.caseRow("Plain", "CircleDto"), "Plain");
      assertTrue(compilation.hasError(owed), compilation::errorMessages);
    }

    @Test
    @DisplayName("two rows pairing one case of the call's own sealed pair are reported in construction's words")
    void twoRowsPairingOneCaseAreReported() {
      final var compilation = verifyWithShapes(
        """
        class Calls {
          static final Object M = Telescope.mapper(
            Shape.class, ShapeDto.class, cases(Circle.class, CircleDto.class), cases(Circle.class, SquareDto.class));
        }
        """
      );
      assertFalse(compilation.success());
      assertTrue(
        compilation.hasError(PairingMessages.caseRowPairedTwice("Shape", "ShapeDto", "Circle")),
        compilation::errorMessages
      );
    }

    @Test
    @DisplayName("a row on a mapper whose walk meets no sealed pair is reported in construction's words")
    void aRowNoSealedPairTakesIsReported() {
      final var compilation = verifyWithShapes(
        """
        record Src(String name) {}
        record Tgt(String name) {}
        class Calls {
          static final Object M = Telescope.mapper(Src.class, Tgt.class, cases(Circle.class, CircleDto.class));
        }
        """
      );
      assertFalse(compilation.success());
      final var owed = PairingMessages.caseRowsNeverDispatched(
        "Src",
        "Tgt",
        List.of(PairingMessages.caseRow("Circle", "CircleDto"))
      );
      assertTrue(compilation.hasError(owed), compilation::errorMessages);
    }

    @Test
    @DisplayName("a row a nested sealed pair may take is left to construction")
    void aRowANestedSealedPairMayTakeIsNotReported() {
      final var compilation = verifyWithShapes(
        """
        record Holder(Shape main) {}
        record HolderDto(ShapeDto main) {}
        class Calls {
          static final Object M = Telescope.mapper(
            Holder.class, HolderDto.class, cases(Circle.class, CircleDto.class), cases(Square.class, SquareDto.class));
        }
        """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }
  }

  @Nested
  @DisplayName("Formatted rows")
  class FormattedRows {

    private static final String HEAD = """
      package demo;
      import static io.github.eschizoid.telescope.mapping.Mapping.*;
      import io.github.eschizoid.telescope.Telescope;
      record Src(java.time.LocalDate day, java.math.BigDecimal total) {}
      record Tgt(String day, String total) {}
      """;

    @Test
    @DisplayName("a formatted row claims both of its properties, which would otherwise need a format")
    void aFormattedRowClaimsItsProperties() {
      final var compilation = verify(
        HEAD +
          """
          class Holder {
            static final String DAY = "dd.MM.yyyy";
            static final Object M = Telescope.mapper(Src.class, Tgt.class,
              toFormatted(Src::day, Tgt::day, DAY),
              toFormattedNumber(Src::total, Tgt::total, "#,##0.00"));
          }
          """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }

    @Test
    @DisplayName("a constant pattern the shared spec refuses is reported in construction's words, on each row")
    void aRefusedConstantPatternIsReported() {
      final var compilation = verify(
        HEAD +
          """
          class Holder {
            static final Object M = Telescope.mapper(Src.class, Tgt.class,
              toFormatted(Src::day, Tgt::day, "MM/yyyy"),
              toFormattedNumber(Src::total, Tgt::total, "#.##.0"));
          }
          """
      );
      assertFalse(compilation.success());
      assertEquals(2, compilation.errors().size(), compilation::errorMessages);
      assertTrue(
        compilation.hasError(
          TextFormats.refusal("toFormatted", "day", "java.time.LocalDate", "LocalDate", "MM/yyyy", false)
        ),
        compilation::errorMessages
      );
      assertTrue(
        compilation.hasError(
          TextFormats.refusal("toFormattedNumber", "total", "java.math.BigDecimal", "BigDecimal", "#.##.0", false)
        ),
        compilation::errorMessages
      );
    }

    @Test
    @DisplayName("a formatted row keyed to a pair the mapper never visits is reported in construction's words")
    void aFormattedRowOffTheWalkIsReported() {
      final var compilation = verify(
        HEAD +
          """
          record Other(java.time.LocalDate day) {}
          record OtherDto(String day) {}
          class Holder {
            static final Object M = Telescope.mapper(Src.class, Tgt.class,
              toFormatted(Src::day, Tgt::day, "dd.MM.yyyy"),
              toFormattedNumber(Src::total, Tgt::total, "0.00"),
              toFormatted(Other::day, OtherDto::day, "dd.MM.yyyy"));
          }
          """
      );
      assertFalse(compilation.success());
      assertTrue(compilation.hasError("never visits"), compilation::errorMessages);
      assertTrue(compilation.hasError("Other"), compilation::errorMessages);
    }

    @Test
    @DisplayName("a pattern known only at run time is left to construction")
    void aRuntimePatternIsLeftToConstruction() {
      final var compilation = verify(
        HEAD +
          """
          class Holder {
            static final String DAY = String.valueOf("MM/yyyy");
            static final Object M = Telescope.mapper(Src.class, Tgt.class,
              toFormatted(Src::day, Tgt::day, DAY),
              toFormattedNumber(Src::total, Tgt::total, "0"));
          }
          """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }
  }

  @Nested
  @DisplayName("Telescope.edits — strict on both sides, in the runtime's words")
  class Edits {

    private static final String BEANS = """
      class Line {
        private String sku; private int price;
        public Line() {}
        public String getSku() { return sku; } public void setSku(String v) { sku = v; }
        public int getPrice() { return price; } public void setPrice(int v) { price = v; }
      }
      record LineChanges(String sku) {}
      class Prices { static Integer of(LineChanges l) { return l.sku().length(); } }
      """;

    private ProcessorHarness.Compilation verifyEdits(final String holder) {
      return verify(
        """
          package demo;
          import static io.github.eschizoid.telescope.mapping.Mapping.*;
          import io.github.eschizoid.telescope.Telescope;
          """ +
          BEANS +
          holder
      );
    }

    @Test
    @DisplayName("a target property nothing accounts for is refused, and a keep accounts for it")
    void anUnfilledTargetIsRefusedAndAKeepAccountsForIt() {
      final var refused = verifyEdits(
        "class Holder { static final Object M = Telescope.edits(LineChanges.class, Line.class); }\n"
      );
      assertFalse(refused.success());
      assertTrue(
        refused.hasError(PairingMessages.editUnfilled("LineChanges", "Line", "property", "price", false)),
        refused::errorMessages
      );
      final var kept = verifyEdits(
        "class Holder { static final Object M = Telescope.edits(LineChanges.class, Line.class, keep(Line::getPrice)); }\n"
      );
      assertTrue(kept.success(), kept::errorMessages);
      final var computed = verifyEdits(
        "class Holder { static final Object M =" +
          " Telescope.edits(LineChanges.class, Line.class, compute(Line::getPrice, Prices::of)); }\n"
      );
      assertTrue(computed.success(), computed::errorMessages);
    }

    @Test
    @DisplayName("a source property nothing reads is refused, as a mapper refuses it")
    void anUnreadSourceIsRefused() {
      final var compilation = verify(
        """
        package demo;
        import static io.github.eschizoid.telescope.mapping.Mapping.*;
        import io.github.eschizoid.telescope.Telescope;
        record Changes(String sku, String note) {}
        record Held(String sku) {}
        class Holder { static final Object M = Telescope.edits(Changes.class, Held.class); }
        """
      );
      assertFalse(compilation.success());
      assertTrue(
        compilation.hasError(PairingMessages.noSameNameTarget("Changes", "Held", "field", "field", "note")),
        compilation::errorMessages
      );
    }

    @Test
    @DisplayName("a target getter no member writes, derived from the target's other state, needs no keep")
    void aDerivedTargetGetterNeedsNoKeep() {
      final var compilation = verify(
        """
        package demo;
        import io.github.eschizoid.telescope.Telescope;
        import java.util.List;
        record Changes(List<Integer> amounts) {}
        class Held {
          private List<Integer> amounts;
          public Held() {}
          public List<Integer> getAmounts() { return amounts; }
          public void setAmounts(List<Integer> v) { amounts = v; }
          public Integer getTotal() { return amounts.stream().mapToInt(Integer::intValue).sum(); }
        }
        class Holder { static final Object M = Telescope.edits(Changes.class, Held.class); }
        """
      );
      assertTrue(compilation.success(), compilation::errorMessages);
    }

    @Test
    @DisplayName(
      "an element pair's edit mapper declared where no edit mapper looks is refused for a plain edits call," +
        " naming both fields"
    )
    void anUnreachedElementMapperIsRefused() {
      final var compilation = verify(
        """
        package demo;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.conversion.EditMapper;
        import java.util.List;
        record Item(String sku) {}
        class Held {
          private String sku;
          public Held() {}
          public String getSku() { return sku; }
          public void setSku(String v) { sku = v; }
        }
        record Basket(List<Item> items) {}
        class Cart {
          private List<Held> items;
          public Cart() {}
          public List<Held> getItems() { return items; }
          public void setItems(List<Held> v) { items = v; }
        }
        class Prices {
          static final EditMapper<Item, Held> ITEM = Telescope.edits(Item.class, Held.class);
        }
        class Holder {
          static final EditMapper<Basket, Cart> EDITS = Telescope.edits(Basket.class, Cart.class);
        }
        """
      );
      assertFalse(compilation.success());
      assertTrue(
        compilation.hasError(
          PairingMessages.editElementMapperUnreached("Basket", "Cart", "items", "Holder.EDITS", "Prices.ITEM")
        ),
        compilation::errorMessages
      );
    }

    @Test
    @DisplayName("two edit mappers of an element pair where an edit mapper looks for one are refused by name")
    void twoElementMappersAreRefused() {
      final var compilation = verify(
        """
        package demo;
        import static io.github.eschizoid.telescope.mapping.Mapping.*;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.conversion.EditMapper;
        import java.util.List;
        record Item(String sku) {}
        class Held {
          private String sku;
          public Held() {}
          public String getSku() { return sku; }
          public void setSku(String v) { sku = v; }
        }
        record Basket(List<Item> items) {}
        class Cart {
          private List<Held> items;
          public Cart() {}
          public List<Held> getItems() { return items; }
          public void setItems(List<Held> v) { items = v; }
        }
        class Holder {
          static final EditMapper<Basket, Cart> EDITS = Telescope.edits(Basket.class, Cart.class);
          static final EditMapper<Item, Held> ONE = Telescope.edits(Item.class, Held.class);
          static final EditMapper<Item, Held> TWO = Telescope.edits(Item.class, Held.class);
        }
        """
      );
      assertFalse(compilation.success());
      assertTrue(
        compilation.hasError(
          PairingMessages.editElementMappersAmbiguous("Basket", "Cart", "items", List.of("Holder.ONE", "Holder.TWO"))
        ),
        compilation::errorMessages
      );
    }

    @Test
    @DisplayName("a keep beside a row writing the same property is refused by name")
    void aKeepBesideAWriteIsRefused() {
      final var compilation = verifyEdits(
        "class Holder { static final Object M = Telescope.edits(LineChanges.class, Line.class," +
          " compute(Line::getPrice, Prices::of), keep(Line::getPrice)); }\n"
      );
      assertFalse(compilation.success());
      assertTrue(
        compilation.hasError(PairingMessages.keepBesideWrite("LineChanges", "Line", "price")),
        compilation::errorMessages
      );
      final var keptFirst = verifyEdits(
        "class Holder { static final Object M = Telescope.edits(LineChanges.class, Line.class," +
          " keep(Line::getPrice), compute(Line::getPrice, Prices::of)); }\n"
      );
      assertFalse(keptFirst.success());
      assertTrue(
        keptFirst.hasError(PairingMessages.keepBesideWrite("LineChanges", "Line", "price")),
        keptFirst::errorMessages
      );
    }

    @Test
    @DisplayName("a keep naming several properties keeps each, and is refused at the property another row writes")
    void aKeepNamingSeveralPropertiesKeepsEach() {
      final var kept = verifyEdits(
        "class Holder { static final Object M = Telescope.edits(LineChanges.class, Line.class," +
          " drop(LineChanges::sku), keep(Line::getSku, Line::getPrice)); }\n"
      );
      assertTrue(kept.success(), kept::errorMessages);
      final var beside = verifyEdits(
        "class Holder { static final Object M = Telescope.edits(LineChanges.class, Line.class," +
          " drop(LineChanges::sku), compute(Line::getPrice, Prices::of), keep(Line::getSku, Line::getPrice)); }\n"
      );
      final var message = PairingMessages.keepBesideWrite("LineChanges", "Line", "price");
      assertTrue(beside.hasError(message), beside::errorMessages);
      for (final var refusal : beside.errors()) {
        if (!refusal.getMessage(null).contains(message)) continue;
        assertTrue(
          sourceAt(refusal).startsWith("Line::getPrice", (int) refusal.getStartPosition()),
          beside::errorMessages
        );
      }
    }

    @Test
    @DisplayName("a drop naming several properties drops each, and a property dropped twice is refused by name")
    void aDropNamingSeveralPropertiesDropsEach() {
      final var dropped = verifyWide("drop(Wide::note, Wide::tag, Wide::rest)");
      assertTrue(dropped.success(), dropped::errorMessages);
      final var unread = verifyWide("drop(Wide::note, Wide::tag)");
      assertTrue(
        unread.hasError(PairingMessages.noSameNameTarget("Wide", "Narrow", "field", "field", "rest")),
        unread::errorMessages
      );
      final var twice = verifyWide("drop(Wide::note, Wide::tag, Wide::rest, Wide::tag)");
      assertTrue(twice.hasError(PairingMessages.duplicateSourceRow("Wide", "Narrow", "tag")), twice::errorMessages);
    }

    @Test
    @DisplayName(
      "a keep or drop naming several properties of a class the mapper never reaches is refused as each would be"
    )
    void severalPropertiesOfAnUnreachedClassAreRefusedAsEach() {
      final var several = verifyUnreached("drop(Inner::a, Inner::b)", "keep(Held::getA, Held::getB)");
      final var each = verifyUnreached("drop(Inner::a), drop(Inner::b)", "keep(Held::getA), keep(Held::getB)");
      assertTrue(each.hasError("never visits"), each::errorMessages);
      assertEquals(each.errorMessages(), several.errorMessages());
    }

    /**
     * A mapper and an edit mapper between two records that hold no {@code Inner} or {@code Held}.
     */
    private ProcessorHarness.Compilation verifyUnreached(final String drops, final String keeps) {
      return verify(
        """
          package demo;
          import static io.github.eschizoid.telescope.mapping.Mapping.*;
          import io.github.eschizoid.telescope.Telescope;
          record Inner(String a, String b) {}
          class Held {
            private String a; private String b;
            public Held() {}
            public String getA() { return a; } public void setA(String v) { a = v; }
            public String getB() { return b; } public void setB(String v) { b = v; }
          }
          record Outer(String name) {}
          record OuterDto(String name) {}
          """ +
          "class Holder {\n" +
          "  static final Object DROPS = Telescope.mapper(Outer.class, OuterDto.class, " +
          drops +
          ");\n" +
          "  static final Object KEEPS = Telescope.edits(Outer.class, OuterDto.class, " +
          keeps +
          ");\n}\n"
      );
    }

    /** A mapper from a record of four properties to one of the first, given {@code rows}. */
    private ProcessorHarness.Compilation verifyWide(final String rows) {
      return verify(
        """
          package demo;
          import static io.github.eschizoid.telescope.mapping.Mapping.*;
          import io.github.eschizoid.telescope.Telescope;
          record Wide(String name, String note, String tag, String rest) {}
          record Narrow(String name) {}
          """ +
          "class Holder { static final Object M = Telescope.mapper(Wide.class, Narrow.class, " +
          rows +
          "); }\n"
      );
    }

    /** The text of the source a diagnostic is reported in. */
    private static String sourceAt(final Diagnostic<? extends JavaFileObject> refusal) {
      try {
        return refusal.getSource().getCharContent(true).toString();
      } catch (final IOException e) {
        throw new UncheckedIOException(e);
      }
    }

    @Test
    @DisplayName("keep and a via row naming an edit mapper are refused outside edits, naming the factory")
    void editRowsAreRefusedOutsideEdits() {
      final var compilation = verify(
        """
        package demo;
        import static io.github.eschizoid.telescope.mapping.Mapping.*;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.conversion.EditMapper;
        import java.util.List;
        record Item(String sku) {}
        record ItemDto(String sku) {}
        record Basket(String name, List<Item> items) {}
        record BasketDto(String name, List<ItemDto> items) {}
        class Holder {
          static final EditMapper<Item, ItemDto> ITEM = Telescope.edits(Item.class, ItemDto.class);
          static final Object KEPT = Telescope.mapperForward(Basket.class, BasketDto.class, keep(BasketDto::name));
          static final Object VIA = Telescope.mapper(Basket.class, BasketDto.class,
            via(Basket::items, BasketDto::items, ITEM));
        }
        """
      );
      assertFalse(compilation.success());
      assertTrue(
        compilation.hasError(
          PairingMessages.keepOutsideEdits("Telescope.mapperForward", "Basket", "BasketDto", "name")
        ),
        compilation::errorMessages
      );
      assertTrue(
        compilation.hasError(PairingMessages.viaEditsOutsideEdits("Telescope.mapper", "Basket", "BasketDto", "items")),
        compilation::errorMessages
      );
    }

    /**
     * Hibernate's generator marker, declared by name as the verifier reads it, and a generator it
     * marks. {@code jakarta.persistence} is on the test class path.
     */
    private static final List<JavaFileObject> PERSISTENCE = List.of(
      source(
        "org.hibernate.annotations.IdGeneratorType",
        "package org.hibernate.annotations; public @interface IdGeneratorType { Class<?> value(); }"
      ),
      source(
        "demo.Sequence",
        """
        package demo;
        @org.hibernate.annotations.IdGeneratorType(Object.class)
        public @interface Sequence {}
        """
      )
    );

    private static final String ENTITIES = """
      package demo;
      import static io.github.eschizoid.telescope.mapping.Mapping.*;
      import io.github.eschizoid.telescope.Telescope;
      import jakarta.persistence.*;
      import java.util.ArrayList;
      import java.util.List;
      class Cart {
        @Id @GeneratedValue private Long id;
        @Version private int version;
        @OneToMany(mappedBy = "cart") private List<CartLine> lines = new ArrayList<>();
        public Cart() {}
        public Long getId() { return id; } public void setId(Long v) { id = v; }
        public int getVersion() { return version; } public void setVersion(int v) { version = v; }
        public List<CartLine> getLines() { return lines; } public void setLines(List<CartLine> v) { lines = v; }
      }
      class CartLine {
        private Long id; private String sku; private Cart cart;
        public CartLine() {}
        @Id @Sequence public Long getId() { return id; } public void setId(Long v) { id = v; }
        public String getSku() { return sku; } public void setSku(String v) { sku = v; }
        public Cart getCart() { return cart; } public void setCart(Cart v) { cart = v; }
      }
      record LineChanges(String sku) {}
      record CartChanges(List<LineChanges> lines) {}
      class Holder {
        static final Object CART = Telescope.edits(CartChanges.class, Cart.class);
        static final Object LINE = Telescope.edits(LineChanges.class, CartLine.class);
      }
      """;

    private ProcessorHarness.Compilation verifyEntities(final String entities) {
      return verifyEntities(entities, List.of());
    }

    private ProcessorHarness.Compilation verifyEntities(final String entities, final List<String> options) {
      final var sources = new ArrayList<>(PERSISTENCE);
      sources.add(source("demo.Holder", entities));
      return compileFully(List.of(new MapperVerifierProcessor()), options, sources.toArray(JavaFileObject[]::new));
    }

    @Test
    @DisplayName(
      "without telescope-jpa on the class path, the identifiers, the version and the mappedBy back-reference are" +
        " each refused, as the runtime refuses them"
    )
    void nothingIsDerivedWithoutTheModule() {
      final var withoutTheModule = new ArrayList<String>();
      for (final var entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
        if (!entry.replace(File.separatorChar, '/').contains("/jpa/build/")) withoutTheModule.add(entry);
      }
      final var refused = verifyEntities(
        ENTITIES,
        List.of("-classpath", String.join(File.pathSeparator, withoutTheModule))
      );
      assertFalse(refused.success());
      for (final var refusal : List.of(
        PairingMessages.editUnfilled("CartChanges", "Cart", "property", "id", false),
        PairingMessages.editUnfilled("CartChanges", "Cart", "property", "version", false),
        PairingMessages.editUnfilled("LineChanges", "CartLine", "property", "id", false),
        PairingMessages.editUnfilled("LineChanges", "CartLine", "property", "cart", false)
      )) {
        assertTrue(refused.hasError(refusal), refused::errorMessages);
      }
    }

    @Test
    @DisplayName(
      "with telescope-jpa on the class path, a generated identifier, a version and a mappedBy back-reference need" +
        " no row, and an assigned identifier still does"
    )
    void generatedPropertiesNeedNoRow() {
      final var generated = verifyEntities(ENTITIES);
      assertTrue(generated.success(), generated::errorMessages);
      final var assigned = verifyEntities(ENTITIES.replace("@Id @Sequence ", "@Id "));
      assertFalse(assigned.success());
      assertEquals(1, assigned.errors().size(), assigned::errorMessages);
      assertTrue(
        assigned.hasError(PairingMessages.editUnfilled("LineChanges", "CartLine", "property", "id", false)),
        assigned::errorMessages
      );
    }
  }
}
