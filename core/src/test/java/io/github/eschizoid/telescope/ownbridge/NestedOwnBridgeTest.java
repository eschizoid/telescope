package io.github.eschizoid.telescope.ownbridge;

import static io.github.eschizoid.telescope.mapping.Mapping.SETTERS;
import static io.github.eschizoid.telescope.mapping.Mapping.to;
import static io.github.eschizoid.telescope.mapping.Mapping.writeBean;
import static io.github.eschizoid.telescope.mapping.Mapping.writeBeans;
import static io.github.eschizoid.telescope.mapping.NullHint.NullStrategy.DEFAULT;
import static io.github.eschizoid.telescope.mapping.NullHint.NullStrategy.PROPAGATE;
import static io.github.eschizoid.telescope.mapping.NullHint.nullSourceValues;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.RuntimeWalk;
import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.BridgeFn;
import io.github.eschizoid.telescope.conversion.Reports;
import io.github.eschizoid.telescope.introspection.OpticNode;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A runtime mapper reaching a nested pair the mapper does not configure converts it through the
 * bridge the pair's own {@code @Bridge} generated, so the pair converts as it does inside a
 * generated parent bridge.
 */
class NestedOwnBridgeTest {

  @Test
  @DisplayName("a nested pair converts through its own bridge's transform, in a field and in a list")
  void aNestedPairConvertsThroughItsOwnBridge() {
    final var mapper = RuntimeWalk.walked(ObOrder.class, ObOrderDto.class);
    final var order = new ObOrder("o-1", new ObLine(ObStatus.A), List.of(new ObLine(ObStatus.B)));
    assertEquals(
      new ObOrderDto("o-1", new ObLineDto(ObStatusDto.A), List.of(new ObLineDto(ObStatusDto.B))),
      mapper.map(order)
    );
  }

  @Test
  @DisplayName("a forward-only mapper given a step converts a nested pair through its own bridge too")
  void aForwardOnlyMapperUsesTheNestedPairsOwnBridge() {
    // A step of any kind takes the mapper off the root's own bridge and onto the walk.
    final var mapper = Telescope.mapperForward(ObShipment.class, ObShipmentDto.class, nullSourceValues(PROPAGATE));
    assertEquals(
      new ObShipmentDto(new ObParcelDto("BOX", new ObTagDto("t"))),
      mapper.map(new ObShipment(new ObParcel("box", new ObTag("t"))))
    );
  }

  @Test
  @DisplayName("explain names a pair its own bridge converts as one node, not by the fields a walk would read")
  void explainNamesABridgedPairAsOneNode() {
    final var nodes = Reports.of(RuntimeWalk.walked(ObOrder.class, ObOrderDto.class).explain()).nodes();
    assertTrue(nodes.contains(new OpticNode.Transformed("line", "line", "ObLine", "ObLineDto")), nodes::toString);
    assertTrue(
      nodes.stream().noneMatch(node -> node instanceof OpticNode.Mapped m && m.to().startsWith("line.")),
      nodes::toString
    );
    assertTrue(
      nodes.stream().noneMatch(node -> node instanceof OpticNode.Transformed t && t.to().startsWith("line.")),
      nodes::toString
    );
  }

  @Test
  @DisplayName("a write hint naming a class of a nested pair decides that pair, rather than its own bridge")
  void aWriteHintForTheNestedPairWinsOverItsOwnBridge() {
    final var letter = new ObLetter(new ObNote("hi"));
    assertEquals("HI", RuntimeWalk.walked(ObLetter.class, ObLetterDto.class).map(letter).note().getText());
    final var hinted = Telescope.mapperForward(ObLetter.class, ObLetterDto.class, writeBean(ObNoteBean.class, SETTERS));
    assertEquals("hi", hinted.map(letter).note().getText());
  }

  @Test
  @DisplayName("a row for a pair below a nested pair's own bridge makes the mapper walk that pair itself")
  void aRowBelowABridgedPairMakesTheMapperWalkIt() {
    final var shipment = new ObShipment(new ObParcel("box", new ObTag("t")));
    assertEquals(
      new ObShipmentDto(new ObParcelDto("BOX", new ObTagDto("t"))),
      RuntimeWalk.walked(ObShipment.class, ObShipmentDto.class).map(shipment)
    );
    final var withRow = Telescope.mapperForward(
      ObShipment.class,
      ObShipmentDto.class,
      to(ObTag::code, ObTagDto::code, (final String s) -> s + "!", (final String s) -> s)
    );
    assertEquals(new ObShipmentDto(new ObParcelDto("box", new ObTagDto("t!"))), withRow.map(shipment));
  }

  @Test
  @DisplayName("a row below one bridged pair walks that pair, and a sibling pair keeps its own bridge")
  void aRowBelowOneBridgedPairLeavesItsSiblingBridged() {
    final var mapper = Telescope.mapperForward(
      ObManifest.class,
      ObManifestDto.class,
      to(ObTag::code, ObTagDto::code, (final String s) -> s + "!", (final String s) -> s)
    );
    final var manifest = new ObManifest(new ObLine(ObStatus.A), new ObParcel("box", new ObTag("t")));
    assertEquals(
      new ObManifestDto(new ObLineDto(ObStatusDto.A), new ObParcelDto("box", new ObTagDto("t!"))),
      mapper.map(manifest)
    );
  }

  @Test
  @DisplayName("a write hint for a class below a bridged pair makes the mapper walk that pair")
  void aWriteHintBelowABridgedPairMakesTheMapperWalkIt() {
    final var post = new ObPost(new ObEnvelope(new ObNote("hi")));
    assertEquals("HI", RuntimeWalk.walked(ObPost.class, ObPostDto.class).map(post).envelope().note().getText());
    final var hinted = Telescope.mapperForward(ObPost.class, ObPostDto.class, writeBean(ObNoteBean.class, SETTERS));
    assertEquals("hi", hinted.map(post).envelope().note().getText());
  }

  @Test
  @DisplayName("a row for a pair below a bridged pair is found through a property a bean inherits from a generic base")
  void aRowBelowABridgedPairIsFoundThroughAnInheritedGenericProperty() {
    final var mapper = Telescope.mapperForward(
      ObGTop.class,
      ObGTopDto.class,
      to(ObTag::code, ObTagDto::code, (final String s) -> s + "!", (final String s) -> s)
    );
    final var sub = new ObGSub();
    sub.setValue(new ObTag("t"));
    final var converted = mapper.map(new ObGTop(new ObLine(ObStatus.A), new ObGHolder("box", sub)));
    assertEquals(new ObTagDto("t!"), converted.holder().sub().getValue());
    assertEquals("box", converted.holder().label());
  }

  @Test
  @DisplayName("a nested pair holding a type bounded by itself still converts through its own bridge")
  void aSelfBoundedTypeBelowABridgedPairIsRead() {
    final var converted = RuntimeWalk.walked(ObClimb.class, ObClimbDto.class).map(
      new ObClimb(new ObLadder("up", new ObRankA()))
    );
    assertEquals("UP", converted.ladder().label());
  }

  @Test
  @DisplayName(
    "a row for the elements of a container class of its own, below a bridged pair, makes the mapper walk that pair"
  )
  void aRowForTheElementsOfAContainerClassBelowABridgedPairIsFound() {
    final var mapper = Telescope.mapperForward(
      ObCart.class,
      ObCartDto.class,
      to(ObTag::code, ObTagDto::code, (final String s) -> s + "!", (final String s) -> s)
    );
    final var bag = new ObBag();
    bag.add(new ObTag("t"));
    final var converted = mapper.map(new ObCart(new ObSack("box", bag)));
    assertEquals(List.of(new ObTagDto("t!")), List.copyOf(converted.sack().bag()));
    assertEquals("box", converted.sack().label());
  }

  @Test
  @DisplayName("a mapper-wide null default reaches inside a nested pair, which the mapper then walks")
  void aMapperWideNullDefaultWalksANestedPair() {
    final var mapper = Telescope.mapperForward(ObShipment.class, ObShipmentDto.class, nullSourceValues(DEFAULT));
    assertEquals("", mapper.map(new ObShipment(new ObParcel(null, new ObTag("t")))).parcel().label());
  }

  @Test
  @DisplayName("a mapper-wide write strategy reaches inside a nested pair, which the mapper then walks")
  void aMapperWideWriteStrategyWalksANestedPair() {
    final var mapper = Telescope.mapperForward(ObLetter.class, ObLetterDto.class, writeBeans(SETTERS));
    assertEquals("hi", mapper.map(new ObLetter(new ObNote("hi"))).note().getText());
  }

  @Test
  @DisplayName(
    "a nested pair that reaches back to its parent converts through its own bridge, and an object reaching itself converts to null"
  )
  void aNestedPairOnACycleConvertsThroughItsOwnBridge() {
    final var a = new ObCa();
    final var b = new ObCb();
    a.setName("a");
    a.setB(b);
    b.setLabel("b");
    b.setA(a);
    final var converted = RuntimeWalk.walked(ObCa.class, ObCaDto.class).map(a);
    assertNull(converted.getB().getA());
    assertEquals("B", converted.getB().getLabel());
  }

  @Test
  @DisplayName("a bridged pair converts through its own bridge off a cycle and where it closes one")
  void aBridgedPairConvertsThroughItsBridgeOnAndOffACycle() {
    final var a = new ObCa();
    final var b = new ObCb();
    a.setName("a");
    a.setB(b);
    b.setLabel("b");
    b.setA(a);
    final var converted = RuntimeWalk.walked(ObOff.class, ObOffDto.class).map(new ObOff(b, a));
    assertNull(converted.a().getB().getA());
    assertEquals("B", converted.a().getB().getLabel());
    assertEquals("B", converted.b().getLabel());
  }

  @Test
  @DisplayName("a mapper called from inside another mapper's row converts a bridged pair on a path of its own")
  void aMapperCalledFromARowStartsItsOwnPath() {
    final var a = new ObCa();
    final var b = new ObCb();
    a.setName("a");
    a.setB(b);
    b.setLabel("b");
    b.setA(a);
    final var inner = RuntimeWalk.walked(ObWrapB.class, ObWrapBDto.class);
    final var alone = inner.map(new ObWrapB(b)).b();
    assertEquals("B", alone.getLabel());
    assertEquals("a", alone.getA().getName());
    assertNull(alone.getA().getB());
    final var inside = new ArrayList<ObCbDto>();
    final var outer = Telescope.mapperForward(
      ObCa.class,
      ObCaDto.class,
      to(
        ObCa::getName,
        ObCaDto::getName,
        (final String name) -> {
          inside.add(inner.map(new ObWrapB(b)).b());
          return name;
        },
        (final String name) -> name
      )
    );
    outer.map(a);
    assertEquals("B", inside.getFirst().getLabel());
    assertEquals("a", inside.getFirst().getA().getName());
    assertNull(inside.getFirst().getA().getB());
  }

  @Test
  @DisplayName("a bridge claiming the active path without converting along it refuses rather than restarting the path")
  void aBridgeClaimingThePathWithoutTakingItRefuses() {
    final BridgeFn<String, String> fn = new BridgeFn<>() {
      @Override
      public String forward(final String source) {
        return source;
      }

      @Override
      public String backward(final String target) {
        return target;
      }

      @Override
      public boolean takesActivePath() {
        return true;
      }
    };
    final var forward = assertThrows(UnsupportedOperationException.class, () ->
      fn.forward("x", new IdentityHashMap<>())
    );
    assertTrue(forward.getMessage().contains("overrides both forward and backward taking a path"), forward::getMessage);
    assertThrows(UnsupportedOperationException.class, () -> fn.backward("x", new IdentityHashMap<>()));
  }

  @Test
  @DisplayName("a bridge that does not take the active path is walked where it reaches back to its parent")
  void aBridgeTakingNoPathIsWalkedOnACycle() {
    final var bs = new ArrayList<ObOb>();
    final var a = new ObOa("a", bs);
    bs.add(new ObOb("b", a));
    final var converted = RuntimeWalk.walked(ObOa.class, ObOaDto.class).map(a);
    assertEquals("b", converted.bs().getFirst().label());
    assertNull(converted.bs().getFirst().a());
  }

  @Test
  @DisplayName("a pair walked where it closes a cycle stays walked there when the mapper meets it again off the cycle")
  void aPairWalkedOnACycleStaysWalkedThere() {
    final var xs = new ArrayList<ObX>();
    final var p = new ObP(xs);
    final var x = new ObX(p);
    xs.add(x);
    final var converted = RuntimeWalk.walked(ObRoot.class, ObRootDto.class).map(new ObRoot(x, p));
    final var list = new ArrayList<ObXDto>();
    list.add(null);
    assertEquals(new ObPDto(list), converted.x().p());
  }

  @Test
  @DisplayName("a mapper with no steps for a source declaring several targets converts through its long-form bridge")
  void aMapperWithNoStepsReadsTheLongFormBridge() {
    assertEquals(new ObMultiDto("X"), Telescope.mapperForward(ObMulti.class, ObMultiDto.class).map(new ObMulti("x")));
  }

  @Test
  @DisplayName("a nested pair whose source declares several targets converts through the bridge it declares")
  void aNestedPairReadsItsDeclaredLongFormBridge() {
    final var mapper = RuntimeWalk.walked(ObMultiBox.class, ObMultiBoxDto.class);
    final var box = new ObMultiBox(new ObMulti("x"));
    assertEquals(new ObMultiBoxDto(new ObMultiDto("X")), mapper.map(box));
    assertEquals(ObMultiBoxBridge.forward(box), mapper.map(box));
  }

  @Test
  @DisplayName("a class under a nested pair's long-form name with no BRIDGE field is no bridge, and the pair is walked")
  void aLongFormClassWithNoBridgeFieldIsNoBridge() {
    final var mapper = RuntimeWalk.walked(ObHandBox.class, ObHandBoxDto.class);
    assertEquals(new ObHandBoxDto(new ObHandDto("q")), mapper.map(new ObHandBox(new ObHand("q"))));
  }

  @Test
  @DisplayName("a mapper with no steps reads a long-form bridge whose target a class elsewhere shares a name with")
  void aLongFormBridgeIsReadForItsOwnTarget() {
    assertEquals(new ObTwinDto("BOB"), Telescope.mapperForward(ObTwin.class, ObTwinDto.class).map(new ObTwin("bob")));
  }

  @Test
  @DisplayName("the pair a mapper is built for is walked at every depth, though it has a bridge of its own")
  void theMappersOwnPairIsWalkedAtEveryDepth() {
    final var node = new ObNode("a", new ObNode("b", null));
    assertEquals(
      new ObNodeDto("a", new ObNodeDto("b", null)),
      RuntimeWalk.walked(ObNode.class, ObNodeDto.class).map(node)
    );
  }

  @Test
  @DisplayName("a nested pair converts through a carrier bridge registered for it")
  void aNestedPairConvertsThroughItsCarrierBridge() {
    // By name the pin's status A would stay A; the carrier bridge's own conversion makes it C.
    assertEquals(
      new ObBoardDto(new ObPinDto(ObStatusDto.C)),
      RuntimeWalk.walked(ObBoard.class, ObBoardDto.class).map(new ObBoard(new ObPin(ObStatus.A)))
    );
  }
}
