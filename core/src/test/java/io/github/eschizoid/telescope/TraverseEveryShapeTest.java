package io.github.eschizoid.telescope;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import io.github.eschizoid.telescope.Telescope.Accessor;
import io.github.eschizoid.telescope.Telescope.IterableAccessor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Every public {@code traverse(...)} overload builds the chain its parameter types name: {@code
 * of(L0.class).each(first)}, then {@code each} for each {@link IterableAccessor} parameter and
 * {@code field} for each plain {@link Accessor} one, with the same hops {@code Telescope.all} fuses
 * by and the same values read.
 */
class TraverseEveryShapeTest {

  public record L5(String v) {}

  public record L4(List<L5> many, L5 one) {}

  public record L3(List<L4> many, L4 one) {}

  public record L2(List<L3> many, L3 one) {}

  public record L1(List<L2> many, L2 one) {}

  public record L0(List<L1> many) {}

  private static final Accessor<L0, List<L1>> FIRST = L0::many;

  /** The step into each level's list, from the level the second accessor reads. */
  private static final List<IterableAccessor<?, ?>> MANY = List.of(
    (IterableAccessor<L1, L2>) L1::many,
    (IterableAccessor<L2, L3>) L2::many,
    (IterableAccessor<L3, L4>) L3::many,
    (IterableAccessor<L4, L5>) L4::many
  );

  /** The step through each level's single value, from the level the second accessor reads. */
  private static final List<Accessor<?, ?>> ONE = List.of(
    (Accessor<L1, L2>) L1::one,
    (Accessor<L2, L3>) L2::one,
    (Accessor<L3, L4>) L3::one,
    (Accessor<L4, L5>) L4::one
  );

  private static final L0 ROOT = root();

  private static L0 root() {
    final var l4 = new L4(List.of(new L5("a"), new L5("b")), new L5("c"));
    final var l3 = new L3(List.of(l4, new L4(List.of(), new L5("d"))), l4);
    final var l2 = new L2(List.of(l3, l3), l3);
    final var l1 = new L1(List.of(l2), new L2(List.of(), l3));
    return new L0(List.of(l1, l1));
  }

  /** The fusion identity of each hop, in order. */
  private static List<Object> hopKeys(final Telescope<?, ?> path) {
    final var keys = new ArrayList<Object>();
    for (final var hop : path.hops) keys.add(hop.key());
    return keys;
  }

  /** The chain {@code steps}, the parameter types of a traverse overload, stand for. */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static Telescope<?, ?> chainOf(final Class<?>[] steps) {
    Telescope chain = Telescope.of(L0.class).each(FIRST);
    for (var i = 1; i < steps.length; i++) {
      chain = steps[i] == IterableAccessor.class ? chain.each((Accessor) MANY.get(i - 1)) : chain.field(ONE.get(i - 1));
    }
    return chain;
  }

  /** What calling {@code overload} with the accessor each of its parameters names builds. */
  private static Telescope<?, ?> traverseOf(final Method overload) throws ReflectiveOperationException {
    final var steps = overload.getParameterTypes();
    final var args = new Object[steps.length];
    args[0] = FIRST;
    for (var i = 1; i < steps.length; i++) args[i] =
      steps[i] == IterableAccessor.class ? MANY.get(i - 1) : ONE.get(i - 1);
    try {
      return (Telescope<?, ?>) overload.invoke(null, args);
    } catch (final InvocationTargetException e) {
      throw new AssertionError("traverse" + List.of(steps) + " failed", e.getCause());
    }
  }

  @Test
  @DisplayName("each of the thirty overloads is the chain its parameter types name, hop for hop")
  void everyOverloadIsItsChain() throws ReflectiveOperationException {
    var overloads = 0;
    for (final var method : Telescope.class.getMethods()) {
      if (!method.getName().equals("traverse") || !Modifier.isStatic(method.getModifiers())) continue;
      overloads++;
      final var steps = method.getParameterTypes();
      final var chain = chainOf(steps);
      final var shorthand = traverseOf(method);
      final var shape = List.of(steps).toString();
      assertEquals(hopKeys(chain), hopKeys(shorthand), shape);
      assertEquals(chain.explain(), shorthand.explain(), shape);
      assertEquals(chain.firstHopName, shorthand.firstHopName, shape);
      assertSame(chain.rootClass, shorthand.rootClass, shape);
      assertEquals(read(chain), read(shorthand), shape);
    }
    assertEquals(30, overloads);
  }

  /** Every value {@code path} reaches from the sample root. */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static List<?> read(final Telescope path) {
    return path.toList(ROOT);
  }
}
