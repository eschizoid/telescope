package io.github.eschizoid.telescope;

import static io.github.eschizoid.telescope.mapping.Mapping.compute;
import static io.github.eschizoid.telescope.mapping.Mapping.constant;
import static io.github.eschizoid.telescope.mapping.Mapping.to;
import static io.github.eschizoid.telescope.mapping.Mapping.when;
import static io.github.eschizoid.telescope.mapping.Mapping.zip;
import static org.junit.jupiter.api.Assertions.*;

import io.github.eschizoid.telescope.mapping.Mapping;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Pins {@code Mapping.when(predicate, inner)} — the whole-source predicate-gated wrapper around
 * telescope-based rows. Closes MapStruct's {@code @Condition} for cases where the predicate
 * operates on the entire source (not a single field). Forward-only by design — backward direction
 * skips the row entirely, matching the retraction semantics of {@code Constant} / {@code Compute}.
 */
class MappingWhenTest {

  record Address(String city, String country) {}

  record Order(String id, Address shipping, int priority) {}

  record OrderDto(String id, String shipCity, String shipCountry, boolean expediteFlag, String tenant) {}

  @Nested
  @DisplayName("when(predicate, to(srcAcc, targetTelescope)) — gated flat→nested write")
  class GatedFlatToNested {

    record Src(String name, String email) {}

    record Wrapper(String value) {}

    record Dst(String name, Wrapper wrapped) {}

    @Test
    @DisplayName("predicate true → inner TelescopeTo applies; predicate false → the object on the path stays null")
    void predicateGatesTelescopeTo() {
      final var emailTelescope = Telescope.of(Dst.class).field(Dst::wrapped).field(Wrapper::value);
      final var mapper = Telescope.mapperForward(
        Src.class,
        Dst.class,
        to(Src::name, Dst::name),
        when(s -> s.email() != null && !s.email().isBlank(), to(Src::email, emailTelescope))
      );

      // predicate true → email written deep into wrapped.value
      assertEquals(new Dst("Alice", new Wrapper("alice@ex.com")), mapper.map(new Src("Alice", "alice@ex.com")));

      // predicate false (null email) → row skipped, and nothing builds the object on its path
      final var skipped = mapper.map(new Src("Bob", null));
      assertEquals("Bob", skipped.name());
      assertNull(skipped.wrapped(), "skipped row → nothing written through the path");

      // predicate false (blank email) → same skip path
      final var blankSkipped = mapper.map(new Src("Carol", "   "));
      assertNull(blankSkipped.wrapped());
    }
  }

  @Nested
  @DisplayName("when(predicate, constant(targetTelescope, value)) — gated stamping")
  class GatedConstant {

    @Test
    @DisplayName("high-priority orders get expediteFlag stamped; low-priority orders do not")
    void prioritySkippedFlag() {
      final java.util.function.Predicate<Order> highPriority = o -> o.priority() >= 10;
      final var mapper = Telescope.mapperForward(
        Order.class,
        OrderDto.class,
        to(Order::id, OrderDto::id),
        when(highPriority, constant(OrderDto::expediteFlag, true))
      );

      final var lowPrio = new Order("ORD-1", new Address("Chicago", "US"), 1);
      final var highPrio = new Order("ORD-2", new Address("Chicago", "US"), 99);

      assertFalse(mapper.map(lowPrio).expediteFlag(), "low priority → stamp skipped");
      assertTrue(mapper.map(highPrio).expediteFlag(), "high priority → stamped");
    }
  }

  @Nested
  @DisplayName("when(predicate, compute(targetTelescope, supplier)) — gated lazy stamping")
  class GatedCompute {

    @Test
    @DisplayName("supplier fires only when predicate accepts source")
    void supplierFiresOnlyOnAccept() {
      final var calls = new AtomicInteger();
      final java.util.function.Predicate<Order> highPriority = o -> o.priority() >= 10;
      final var mapper = Telescope.mapperForward(
        Order.class,
        OrderDto.class,
        to(Order::id, OrderDto::id),
        when(
          highPriority,
          compute(OrderDto::tenant, () -> {
            calls.incrementAndGet();
            return "expedite-tenant";
          })
        )
      );

      // low priority → predicate rejects, supplier NOT invoked
      mapper.map(new Order("a", new Address("Chicago", "US"), 1));
      assertEquals(0, calls.get(), "supplier should not fire when predicate rejects");

      // high priority → supplier fires once
      final var hi = mapper.map(new Order("b", new Address("Chicago", "US"), 50));
      assertEquals("expedite-tenant", hi.tenant());
      assertEquals(1, calls.get());
    }
  }

  @Nested
  @DisplayName("when(predicate, to(srcTelescope, tgtAcc)) — gated nested→flat read")
  class GatedNestedToFlat {

    @Test
    @DisplayName("predicate true → deep read applies; predicate false → target field stays at default")
    void predicateGatesFromTelescopeTo() {
      final var cityTelescope = Telescope.of(Order.class).field(Order::shipping).field(Address::city);
      final var mapper = Telescope.mapperForward(
        Order.class,
        OrderDto.class,
        to(Order::id, OrderDto::id),
        when(o -> o.shipping() != null, to(cityTelescope, OrderDto::shipCity))
      );

      final var withShip = new Order("ORD-1", new Address("Chicago", "US"), 1);
      final var noShip = new Order("ORD-2", null, 1);

      assertEquals("Chicago", mapper.map(withShip).shipCity());
      assertNull(mapper.map(noShip).shipCity(), "no shipping → row skipped → leaf stays null");
    }
  }

  @Nested
  @DisplayName("when(predicate, to(srcTelescope, tgtTelescope)) — gated nested→nested write")
  class GatedNestedToNested {

    @Test
    @DisplayName("broadcast deep write only fires when predicate accepts")
    void predicateGatesTelescopeToTelescope() {
      final var srcCity = Telescope.of(Order.class).field(Order::shipping).field(Address::city);
      final var tgtCity = Telescope.of(OrderDto.class).field(OrderDto::shipCity);
      final var mapper = Telescope.mapperForward(
        Order.class,
        OrderDto.class,
        to(Order::id, OrderDto::id),
        when(o -> o.shipping() != null, to(srcCity, tgtCity))
      );

      assertEquals("Berlin", mapper.map(new Order("a", new Address("Berlin", "DE"), 1)).shipCity());
      assertNull(mapper.map(new Order("b", null, 1)).shipCity());
    }
  }

  @Nested
  @DisplayName("when(predicate, zip(srcTelescope, tgtTelescope)) — gated positional zip")
  class GatedZip {

    record Cart(boolean active, List<String> items) {}

    record CartDto(boolean active, List<String> items) {}

    @Test
    @DisplayName("zip-Kind row composes cleanly under Conditional — same dispatch as broadcast")
    void predicateGatesZip() {
      // Same-name 'items' on both sides so auto-recursion populates target.items from source.items
      // (identity copy). The when(zip(...)) row then conditionally re-applies a positional overlay
      // on top — when predicate accepts, zip runs (identity over the already-copied list, no-op);
      // when rejects, zip skipped. The test pins that Kind.ZIP routes through Conditional without
      // throwing — the Kind.BROADCAST shape is exercised separately in GatedNestedToNested.
      final var srcItems = Telescope.of(Cart.class).each(Cart::items);
      final var tgtItems = Telescope.of(CartDto.class).each(CartDto::items);
      final var mapper = Telescope.mapperForward(
        Cart.class,
        CartDto.class,
        to(Cart::active, CartDto::active),
        when(Cart::active, zip(srcItems, tgtItems))
      );

      assertEquals(
        new CartDto(true, List.of("a", "b", "c")),
        mapper.map(new Cart(true, List.of("a", "b", "c"))),
        "active → zip applies on top of auto-copy"
      );
      assertEquals(
        new CartDto(false, List.of("x", "y", "z")),
        mapper.map(new Cart(false, List.of("x", "y", "z"))),
        "inactive → zip skipped, auto-copy stands"
      );
    }
  }

  @Nested
  @DisplayName("Composable predicates — Predicate#and / Predicate#or / negate")
  class ComposablePredicates {

    record Src(String name, Integer score) {}

    record Wrapper(Integer value) {}

    record Dst(String name, Wrapper scoreWrap) {}

    @Test
    @DisplayName("predicate composition with and() — both conditions gate the inner row")
    void composeAnd() {
      final var scoreTel = Telescope.of(Dst.class).field(Dst::scoreWrap).field(Wrapper::value);
      final java.util.function.Predicate<Src> positiveScore = s -> s.score() != null && s.score() > 0;
      final var mapper = Telescope.mapperForward(
        Src.class,
        Dst.class,
        to(Src::name, Dst::name),
        when(positiveScore.and(s -> s.name() != null), to(Src::score, scoreTel))
      );

      // both true → score lands in scoreWrap.value
      assertEquals(42, mapper.map(new Src("Alice", 42)).scoreWrap().value(), "both true → applies");
      // score == -1 → first predicate fails → row skipped → nothing builds the object on its path
      assertNull(mapper.map(new Src("Bob", -1)).scoreWrap(), "score not > 0 → skipped");
      // name null → second predicate fails → row skipped → nothing builds the object on its path
      assertNull(mapper.map(new Src(null, 42)).scoreWrap(), "name null → skipped");
    }
  }

  @Nested
  @DisplayName("Self-recursive types — Conditional cycles cleanly through the lattice")
  class SelfRecursiveCycle {

    record Node(String value, Node child) {}

    record NodeDto(String value, NodeDto child, String flag) {}

    @Test
    @DisplayName("Conditional row on a recursive pair is gated at every level by that level's source")
    void conditionalAtRootOnly() {
      final java.util.function.Predicate<Node> isRoot = n -> n.value().equals("root");
      final var mapper = Telescope.mapperForward(
        Node.class,
        NodeDto.class,
        when(isRoot, constant(NodeDto::flag, "ROOT"))
      );

      final var leaf = new Node("leaf", null);
      final var mid = new Node("mid", leaf);
      final var root = new Node("root", mid);

      final var dto = mapper.map(root);

      // Top-level: predicate accepts root → flag stamped
      assertEquals("ROOT", dto.flag());
      // The row is keyed to (Node, NodeDto), which the recursion converts at every level; the
      // predicate receives each level's Node and rejects the nested ones, whose flag stays null.
      assertEquals("root", dto.value());
      assertEquals("mid", dto.child().value());
      assertNull(dto.child().flag(), "nested NodeDto.flag stays at recursive default — predicate rejected this level");
      assertEquals("leaf", dto.child().child().value());
      assertNull(dto.child().child().flag());
    }
  }

  @Nested
  @DisplayName("Predicate-throws decoration — failure points at the when(...) call site")
  class PredicateThrowsDecoration {

    record Src(String name) {}

    record Dst(String name, String stamped) {}

    @Test
    @DisplayName("predicate NPE wrapped in IllegalStateException naming inner-kind + source field")
    void decoratedExceptionNamesInnerAndField() {
      final java.util.function.Predicate<Src> brokenPredicate = s -> !s.name().isEmpty();
      // ^ throws NPE when name is null; the row's inner is Constant whose targetField is "stamped".
      final var mapper = Telescope.mapperForward(
        Src.class,
        Dst.class,
        to(Src::name, Dst::name),
        when(brokenPredicate, constant(Dst::stamped, "X"))
      );

      final var ex = assertThrows(IllegalStateException.class, () -> mapper.map(new Src(null)));
      final var msg = ex.getMessage();
      assertTrue(msg.contains("Mapping.when"), "message names the construct");
      assertTrue(msg.contains("Constant"), "message names the inner kind");
      // The failure class name (NullPointerException) MUST appear even when the predicate's NPE
      // carries a null message — otherwise the user sees "Predicate failure: null" and learns
      // nothing actionable. This pins the decoration improvement.
      assertTrue(msg.contains("NullPointerException"), "message names the failure class");
      assertInstanceOf(NullPointerException.class, ex.getCause(), "original predicate cause preserved");
    }
  }

  @Nested
  @DisplayName("Keying contract — Conditional reports its inner row's metadata")
  class KeyingContract {

    record Src(String name) {}

    record Dst(String name) {}

    @Test
    @DisplayName("Conditional.sourceClass / targetClass / sourceField / targetField are the inner row's")
    void reportsTheInnerRow() {
      final var nameTel = Telescope.of(Dst.class).field(Dst::name);
      final var inner = to(Src::name, nameTel);
      final var conditional = when(s -> true, inner);

      assertEquals(Src.class, inner.sourceClass());
      assertEquals(inner.sourceClass(), conditional.sourceClass());
      assertEquals(inner.targetClass(), conditional.targetClass());
      assertEquals("name", inner.sourceField());
      assertEquals(inner.sourceField(), conditional.sourceField());
      assertEquals(inner.targetField(), conditional.targetField());
    }
  }

  @Nested
  @DisplayName("Construction-time rejection — invalid inner rows")
  class ConstructionRejection {

    record Src(String name) {}

    record Dst(String name) {}

    @Test
    @DisplayName("field-iso row (plain to(srcAcc, tgtAcc)) rejected with clear error pointing at toOrElse")
    void rejectsFieldIsoInner() {
      final var ex = assertThrows(IllegalArgumentException.class, () -> when(s -> true, to(Src::name, Dst::name)));
      final var msg = ex.getMessage();
      assertTrue(msg.contains("toOrElse"), "error suggests the field-level alternative");
      assertTrue(msg.contains("telescope-based"), "error names the supported shape");
      assertTrue(msg.contains("SameTypedTo"), "error names the rejected kind");
      assertTrue(msg.contains("name → name"), "error names the actual field claim so the user can find the row");
    }

    @Test
    @DisplayName("forward-only row rejected with hint pointing at fold-the-predicate-into-fn")
    void rejectsForwardOnlyTransformTo() {
      final var ex = assertThrows(IllegalArgumentException.class, () ->
        when(s -> true, Mapping.toOneWay(Src::name, Dst::name, String::toUpperCase))
      );
      final var msg = ex.getMessage();
      assertTrue(msg.contains("Mapping.toOneWay"), "error names the forward-only construct");
      assertTrue(msg.contains("fold the predicate"), "error suggests inlining the predicate into the forward function");
      assertTrue(msg.contains("ForwardOnlyTransformTo"), "error names the rejected kind");
    }

    @Test
    @DisplayName("nested Conditional rejected — combine via Predicate#and/or instead")
    void rejectsNestedConditional() {
      final var emailTel = Telescope.of(Dst.class).field(Dst::name);
      final Mapping<Src, Dst> inner = when(s -> s.name() != null, to(Src::name, emailTel));
      final var ex = assertThrows(IllegalArgumentException.class, () -> when(s -> true, inner));
      assertTrue(ex.getMessage().contains("does not nest"), "error explains nesting is rejected");
    }

    @Test
    @DisplayName("null predicate rejected")
    void rejectsNullPredicate() {
      final var emailTel = Telescope.of(Dst.class).field(Dst::name);
      assertThrows(NullPointerException.class, () -> when((Predicate<Src>) null, to(Src::name, emailTel)));
    }

    @Test
    @DisplayName("null inner rejected")
    void rejectsNullInner() {
      assertThrows(NullPointerException.class, () -> when((java.util.function.Predicate<Src>) s -> true, null));
    }
  }
}
