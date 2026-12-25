package io.github.eschizoid.telescope.sealedroots;

import static io.github.eschizoid.telescope.mapping.Cases.cases;
import static io.github.eschizoid.telescope.mapping.NullHint.NullStrategy.DEFAULT;
import static io.github.eschizoid.telescope.mapping.NullHint.nullSourceValues;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.RuntimeWalk;
import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.Reports;
import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import io.github.eschizoid.telescope.introspection.OpticNode.Dispatched;
import io.github.eschizoid.telescope.mapping.Cases;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A runtime mapper between two sealed interfaces converts each value through the pair its own case
 * belongs to. A case pairs with the case a {@code cases} row names for it, and otherwise with the
 * case its own {@code @Bridge} converts to, which is how the bridge a {@code @Bridge} on the sealed
 * source generates pairs them. The generated bridges beside the {@code Sr} fixtures are the
 * reference each runtime answer is held to.
 */
class SealedRootsTest {

  private static final SrCircle CIRCLE = new SrCircle(2.0);
  private static final SrSquare SQUARE = new SrSquare(3.0, "sq");

  @Test
  @DisplayName("each case converts through the case its own bridge pairs it with")
  void forwardAndBackwardDispatchOnTheCase() {
    final var mapper = RuntimeWalk.walked(SrShape.class, SrShapeDto.class);
    for (final SrShape shape : List.of(CIRCLE, SQUARE)) {
      assertEquals(SrShapeBridge.forward(shape), mapper.map(shape));
    }
    assertEquals(new SrSquareDto(3.0, "sq"), mapper.map(SQUARE));
  }

  @Test
  @DisplayName("a case converts through its own bridge's renames")
  void aCaseConvertsAndPatchesThroughItsOwnBridge() {
    final var mapper = RuntimeWalk.walked(SbNote.class, SbNoteDto.class);
    final var text = new SbText("hello", 5);
    assertEquals(new SbTextDto("hello", 5), mapper.map(text));
    assertEquals(SbNoteBridge.forward(text), mapper.map(text));
  }

  @Test
  @DisplayName("a mapper's Telescope and a forward-only mapper with rows dispatch on the case too")
  void mapAndMapperForwardDispatchOnTheCase() {
    assertEquals(SrShapeBridge.forward(SQUARE), RuntimeWalk.walked(SrShape.class, SrShapeDto.class).map(SQUARE));
    assertEquals(
      SrShapeBridge.forward(CIRCLE),
      Telescope.mapperForward(SrShape.class, SrShapeDto.class, nullSourceValues(DEFAULT)).map(CIRCLE)
    );
  }

  @Test
  @DisplayName("a sealed value in a field and inside a List, Optional and Map converts as the generated parent does")
  void aNestedSealedValueConvertsAsTheGeneratedParentDoes() {
    final var drawing = new SrDrawing("d", CIRCLE, List.of(SQUARE, CIRCLE), Optional.of(SQUARE), Map.of("a", CIRCLE));
    final var mapper = RuntimeWalk.walked(SrDrawing.class, SrDrawingDto.class);
    final var dto = SrDrawingBridge.forward(drawing);
    assertEquals(dto, mapper.map(drawing));
  }

  @Test
  @DisplayName("cases rows pair the cases of two sealed interfaces no bridge pairs, in every operation")
  void casesRowsPairCasesNoBridgePairs() {
    final var mapper = Telescope.mapperForward(
      SuPet.class,
      SuPetDto.class,
      cases(SuCat.class, SuCatDto.class),
      cases(SuDog.class, SuDogDto.class)
    );
    assertEquals(new SuDogDto("rex", 3), mapper.map(new SuDog("rex", 3)));
  }

  @Test
  @DisplayName("a case that neither a row nor its own bridge pairs is refused by name when the mapper is built")
  void anUnpairedCaseIsRefusedByName() {
    final var refused = assertThrows(IllegalStateException.class, () ->
      Telescope.mapperForward(SuPet.class, SuPetDto.class, cases(SuCat.class, SuCatDto.class))
    );
    assertEquals(PairingMessages.unpairedCase("SuPet", "SuPetDto", "SuDog"), refused.getMessage());
  }

  @Test
  @DisplayName("a row wins over the case's own bridge")
  void aRowWinsOverTheCaseBridge() {
    final var forwardOnly = Telescope.mapperForward(
      SrShape.class,
      SrShapeDto.class,
      cases(SrCircle.class, SrSquareDto.class)
    );
    assertEquals(new SrSquareDto(0.0, null), forwardOnly.map(CIRCLE));
    assertEquals(new SrSquareDto(3.0, "sq"), forwardOnly.map(SQUARE));
  }

  @Test
  @DisplayName("two rows pairing the same case are refused by name")
  void twoRowsPairingOneCaseAreRefused() {
    final var refused = assertThrows(IllegalArgumentException.class, () ->
      Telescope.mapperForward(
        SuPet.class,
        SuPetDto.class,
        cases(SuCat.class, SuCatDto.class),
        cases(SuCat.class, SuCatDto.class),
        cases(SuDog.class, SuDogDto.class)
      )
    );
    assertEquals(PairingMessages.caseRowPairedTwice("SuPet", "SuPetDto", "SuCat"), refused.getMessage());
  }

  @Test
  @DisplayName("a row no sealed pair the mapper converts takes is refused by name")
  void aRowNoSealedPairTakesIsRefused() {
    final var refused = assertThrows(IllegalArgumentException.class, () ->
      Telescope.mapperForward(SrCircle.class, SrCircleDto.class, cases(SuCat.class, SuCatDto.class))
    );
    assertEquals(
      PairingMessages.caseRowsNeverDispatched(
        "SrCircle",
        "SrCircleDto",
        List.of(PairingMessages.caseRow("SuCat", "SuCatDto"))
      ),
      refused.getMessage()
    );
  }

  @Test
  @DisplayName("a row naming a class no sealed interface permits is refused where it is written")
  void aRowNamingNoCaseIsRefused() {
    final var refused = assertThrows(IllegalArgumentException.class, () -> cases(SrDrawing.class, SrCircleDto.class));
    assertEquals(
      PairingMessages.notACase(PairingMessages.caseRow("SrDrawing", "SrCircleDto"), "SrDrawing"),
      refused.getMessage()
    );
  }

  @Test
  @DisplayName("a case that holds its own sealed root converts at every depth")
  void aCaseHoldingItsOwnRootConvertsAtEveryDepth() {
    final var mapper = Telescope.mapperForward(
      SuExpr.class,
      SuExprDto.class,
      cases(SuLit.class, SuLitDto.class),
      cases(SuAdd.class, SuAddDto.class)
    );
    final var expr = new SuAdd(new SuLit(1), new SuAdd(new SuLit(2), new SuLit(3)));
    final var dto = new SuAddDto(new SuLitDto(1), new SuAddDto(new SuLitDto(2), new SuLitDto(3)));
    assertEquals(dto, mapper.map(expr));
  }

  @Test
  @DisplayName("a pair whose own bridge transforms a sealed field converts through that bridge, as on main")
  void aBridgeTransformingASealedFieldStillDecides() {
    final var mapper = RuntimeWalk.walked(SvTop.class, SvTopDto.class);
    final var top = new SvTop(new SvX("ab", new SvLeaf(1)));
    assertEquals(new SvTopDto(SvXToSvXDtoBridge.forward(top.x())), mapper.map(top));
    assertEquals(new SvTopDto(new SvXDto("AB", new SvLeafDto(100))), mapper.map(top));
  }

  @Test
  @DisplayName("a case whose @Bridge names several targets pairs through the bridge it declares to a case")
  void aCaseBridgingSeveralTargetsPairsThroughItsDeclaredBridge() {
    final var mapper = RuntimeWalk.walked(SfShape.class, SfShapeDto.class);
    assertEquals(new SfADto(3), mapper.map(new SfA(3)));
    final var holder = new SfHolder(new SfA(3));
    assertEquals(SfHolderBridge.forward(holder), RuntimeWalk.walked(SfHolder.class, SfHolderDto.class).map(holder));
  }

  @Test
  @DisplayName("a case whose only bridge the processor derived for it is refused, naming that bridge")
  void aCaseWithOnlyADerivedBridgeIsRefused() {
    final var refused = assertThrows(IllegalStateException.class, () ->
      RuntimeWalk.walked(ShShape.class, ShShapeDto.class)
    );
    assertEquals(
      PairingMessages.undeclaredCaseBridge("ShShape", "ShShapeDto", "ShC", "ShCDto", "ShCToShCDtoBridge"),
      refused.getMessage()
    );
    assertEquals(
      new ShCDto(3),
      Telescope.mapperForward(ShShape.class, ShShapeDto.class, cases(ShC.class, ShCDto.class)).map(new ShC(3))
    );
  }

  @Test
  @DisplayName("a sealed bridge's BRIDGE_FN patches as its static patch does, for every partial")
  void aSealedBridgeFnPatchesAsItsStaticPatch() {
    for (final SrShapeDto partial : Arrays.asList(new SrSquareDto(9.0, null), new SrCircleDto(1.0), null)) {
      assertEquals(SrShapeBridge.patch(SQUARE, partial), SrShapeBridge.BRIDGE_FN.patch(SQUARE, partial));
    }
    assertEquals(new SrSquare(9.0, "sq"), SrShapeBridge.BRIDGE_FN.patch(SQUARE, new SrSquareDto(9.0, null)));
  }

  @Test
  @DisplayName("a cases row built directly through its record is checked as the factory checks it")
  void aCasePairRecordIsChecked() {
    assertThrows(IllegalArgumentException.class, () -> new Cases.CasePair(SrDrawing.class, SrCircleDto.class));
  }

  @Test
  @DisplayName(
    "a cycle through the cases of two sealed fields is cut at the same reference as the generated bridge cuts it"
  )
  void aCycleThroughTwoSealedFieldsIsCutAsOnTheGeneratedPath() {
    final var mapper = RuntimeWalk.walked(ScSrc.class, ScTgt.class);
    final var source = cycle();
    assertEquals("Tgt(GroupDto(HolderDto(back=null)))", render(ScSrcBridge.forward(source)));
    assertEquals(render(ScSrcBridge.forward(source)), render(mapper.map(source)));
    final var target = ScSrcBridge.forward(cycle());
    ((ScHolderDto) ((ScGroupDto) target.getS()).getNode()).setBack(target);
    final var partial = new ScTgt();
    final var group = new ScGroupDto();
    group.setNode(new ScLeafDto(4));
    partial.setS(group);
  }

  @Test
  @DisplayName("a cases row for a sealed field reached through another sealed field's case is taken")
  void aRowForASealedFieldBehindAnotherIsTaken() {
    final var mapper = Telescope.mapperForward(ScSrc.class, ScTgt.class, cases(ScHolder.class, ScHolderDto.class));
    final var source = cycle();
    assertEquals(render(ScSrcBridge.forward(source)), render(mapper.map(source)));
  }

  @Test
  @DisplayName("a pair whose own bridge transforms a field leading back to its parent converts through that bridge")
  void aBridgeTransformingAFieldLeadingBackStillDecides() {
    final var mapper = RuntimeWalk.walked(StTop.class, StTopDto.class);
    final var top = new StTop(new StX("ab", new StBack(null)));
    assertEquals(new StTopDto(StXToStXDtoBridge.forward(top.x())), mapper.map(top));
    assertEquals(new StTopDto(new StXDto("AB", new StBackDto(null))), mapper.map(top));
  }

  /** The cyclic sample: a source whose group's holder points back at the source. */
  private static ScSrc cycle() {
    final var src = new ScSrc();
    final var group = new ScGroup();
    final var holder = new ScHolder();
    holder.setBack(src);
    group.setNode(holder);
    src.setS(group);
    return src;
  }

  /** A cycle's value, case by case, ending where the conversion cut it or after a few levels. */
  private static String render(final Object value) {
    return render(value, 0);
  }

  private static String render(final Object value, final int depth) {
    if (depth > 6) return "...";
    return switch (value) {
      case null -> "null";
      case ScSrc src -> "Src(" + render(src.getS(), depth + 1) + ")";
      case ScTgt tgt -> "Tgt(" + render(tgt.getS(), depth + 1) + ")";
      case ScGroup group -> "Group(" + render(group.getNode(), depth + 1) + ")";
      case ScGroupDto group -> "GroupDto(" + render(group.getNode(), depth + 1) + ")";
      case ScHolder holder -> "Holder(back=" + render(holder.getBack(), depth + 1) + ")";
      case ScHolderDto holder -> "HolderDto(back=" + render(holder.getBack(), depth + 1) + ")";
      default -> value.toString();
    };
  }

  @Test
  @DisplayName("explain names each case pairing, and trace marks the one the value took")
  void explainAndTraceShowTheDispatch() {
    final var mapper = RuntimeWalk.walked(SrShape.class, SrShapeDto.class);
    assertEquals(
      List.of(
        new Dispatched("", SrCircle.class, SrCircleDto.class),
        new Dispatched("", SrSquare.class, SrSquareDto.class)
      ),
      Reports.of(mapper.explain()).dispatched()
    );
    assertTrue(mapper.explain().toString().contains("Cases:"), () -> mapper.explain().toString());
    final var trace = mapper.trace(SQUARE).toString();
    assertTrue(trace.contains("SrCircleDto (not taken)"), trace);
    assertTrue(trace.contains("✓ SrSquare"), trace);
    final var nested = Reports.of(RuntimeWalk.walked(SrDrawing.class, SrDrawingDto.class).explain()).dispatched();
    assertTrue(nested.contains(new Dispatched("main", SrCircle.class, SrCircleDto.class)), nested::toString);
  }
}
