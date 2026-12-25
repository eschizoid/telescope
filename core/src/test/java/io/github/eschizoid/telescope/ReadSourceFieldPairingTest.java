package io.github.eschizoid.telescope;

import static io.github.eschizoid.telescope.mapping.Mapping.constant;
import static io.github.eschizoid.telescope.mapping.Mapping.to;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A source field a row reads, a rename, a drop or a path one field hop long, is not paired with the
 * target field of its own name: the row says where the field goes. That target field is left to the
 * other rows, so a strict mapper with no row writing it refuses it by name, at the mapper's own
 * pair and at a nested pair with rows of its own, and a forward-only mapper leaves it unwritten.
 */
class ReadSourceFieldPairingTest {

  record Src(String n) {}

  record Tgt(String label, String n) {}

  record Num(Integer n) {}

  record NumDto(String label, Long n) {}

  record Kept(String id, String n) {}

  record Inner(String v) {}

  record InnerDto(String w) {}

  record Holder(Inner n) {}

  record HolderDto(Inner label, InnerDto n) {}

  record Outer(String id, Num in) {}

  record OuterDto(String id, NumDto in) {}

  record KeptDto(String id, String n) {}

  record KeptOuter(String id, Kept in) {}

  record KeptOuterDto(String id, KeptDto in) {}

  record Wrap(Inner n) {}

  record Spare(String n) {}

  record SpareDto(String label, String n, String x) {}

  record SrcOuter(String id, Src in) {}

  record TgtOuter(String id, Tgt in) {}

  record WrapDto(String label, Inner n) {}

  private static String show(final Integer n) {
    return "#" + n;
  }

  private static Integer read(final String label) {
    return Integer.valueOf(label.substring(1));
  }

  @Test
  @DisplayName("a forward-only mapper leaves the target field a rename leaves unwritten")
  void aForwardOnlyMapperLeavesTheTargetUnwritten() {
    final var mapper = Telescope.mapperForward(Src.class, Tgt.class, to(Src::n, Tgt::label));
    assertEquals(new Tgt("v", null), mapper.map(new Src("v")));
  }

  @Test
  @DisplayName("a renamed field is not held to the shape of the target field of its own name")
  void aRenamedFieldIsNotHeldToTheShapeOfItsNamesake() {
    final var mapper = Telescope.mapperForward(
      Num.class,
      NumDto.class,
      to(Num::n, NumDto::label, ReadSourceFieldPairingTest::show, ReadSourceFieldPairingTest::read),
      constant(NumDto::n, 5L)
    );
    assertEquals(new NumDto("#7", 5L), mapper.map(new Num(7)));
  }

  @Test
  @DisplayName("a renamed field of a nested pair is not held to the shape of the target field of its own name")
  void aNestedRenameIsNotHeldToTheShapeOfItsNamesake() {
    final var mapper = Telescope.mapperForward(
      Outer.class,
      OuterDto.class,
      to(Num::n, NumDto::label, ReadSourceFieldPairingTest::show, ReadSourceFieldPairingTest::read)
    );
    assertEquals(new OuterDto("i", new NumDto("#7", null)), mapper.map(new Outer("i", new Num(7))));
  }

  @Test
  @DisplayName("a path one field hop long reads its field as an accessor does, so the field is not paired by name")
  void aOneHopPathIsNotPairedByName() {
    final var mapper = Telescope.mapperForward(
      Src.class,
      Tgt.class,
      to(Telescope.of(Src.class).field(Src::n), Tgt::label)
    );
    assertEquals(new Tgt("v", null), mapper.map(new Src("v")));
  }

  @Test
  @DisplayName("a constant on a path from the pair above writes the target field a nested rename leaves")
  void anOuterPathConstantWritesTheNestedNamesake() {
    final var mapper = Telescope.mapperForward(
      SrcOuter.class,
      TgtOuter.class,
      constant(Telescope.of(TgtOuter.class).field(TgtOuter::in).field(Tgt::n), "k"),
      to(Src::n, Tgt::label)
    );
    assertEquals(new TgtOuter("i", new Tgt("v", "k")), mapper.map(new SrcOuter("i", new Src("v"))));
  }

  @Test
  @DisplayName("a path reading below a field leaves the field to pair by name")
  void aLongerPathLeavesItsFirstFieldToPairByName() {
    final var mapper = Telescope.mapperForward(
      Wrap.class,
      WrapDto.class,
      to(Telescope.of(Wrap.class).field(Wrap::n).field(Inner::v), WrapDto::label)
    );
    assertEquals(new WrapDto("x", new Inner("x")), mapper.map(new Wrap(new Inner("x"))));
  }

  @Test
  @DisplayName("a row keyed to the pair only a renamed field's namesake leads to is refused as never visited")
  void aRowKeyedToAPairOnlyTheNamesakeReachesIsNeverVisited() {
    final var refused = assertThrows(IllegalArgumentException.class, () ->
      Telescope.mapperForward(
        Holder.class,
        HolderDto.class,
        to(Holder::n, HolderDto::label),
        constant(HolderDto::n, new InnerDto("k")),
        to(Inner::v, InnerDto::w)
      )
    );
    assertTrue(refused.getMessage().contains("never visits"), refused.getMessage());
  }
}
