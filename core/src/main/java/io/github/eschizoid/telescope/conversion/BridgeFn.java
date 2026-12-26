package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.introspection.OpticNode;
import java.util.List;

/**
 * Two-method bidirectional conversion pair. Companion to {@link Telescope#bridge(BridgeFn)}.
 *
 * <p>Each implementation supplies a {@link #forward forward} and a {@link #backward backward}
 * method that undo each other: {@code backward(forward(a)).equals(a)} and {@code
 * forward(backward(b)).equals(b)} for the components involved.
 *
 * <p><b>Purpose — monomorphic dispatch.</b> {@code BridgeFn} exists so generated code can hand
 * telescope a concrete typed pair instead of two raw {@link java.util.function.Function Function}
 * values. The class generated for a chain declares its own implementing class, so the dispatch site
 * inside the resulting {@link Telescope} sees a single concrete implementation per generated
 * constant — no megamorphic {@code Function::apply} hop shared across every one loaded into the
 * JVM. A chain converts one way, so its {@code backward} refuses.
 *
 * <p>Hand-written callers can implement this directly too: usually a {@code record} with two
 * method-reference returns is enough.
 *
 * <pre>{@code
 * final BridgeFn<UserEntity, UserDto> bridge = new BridgeFn<>() {
 *   public UserDto forward(final UserEntity e) { return new UserDto(e.id(), e.email()); }
 *   public UserEntity backward(final UserDto d) { return new UserEntity(d.id(), d.email()); }
 * };
 * final Telescope<UserEntity, UserDto> userBridge = Telescope.bridge(bridge);
 * }</pre>
 *
 * <p>For two functions written in place, a path step is the more ergonomic form: {@code
 * Telescope.of(UserEntity.class).as(forward, backward)}, see {@link Telescope#as(
 * java.util.function.Function, java.util.function.Function)}.
 *
 * @param <A> source type (forward input, backward output)
 * @param <B> target type (forward output, backward input)
 * @see Telescope#bridge(BridgeFn)
 * @see Telescope#as(java.util.function.Function, java.util.function.Function)
 */
public interface BridgeFn<A, B> {
  /** Forward conversion {@code A -> B}. */
  B forward(A source);

  /** Backward conversion {@code B -> A}, inverse of {@link #forward}. */
  A backward(B target);

  /**
   * Codegen-support seam: hands the bridge generated from a {@code map(...).to(...)} chain every
   * step of the chain's {@code from} words, in order, when the chain is built; the bridge keeps the
   * lambdas among them, which it calls. Nothing by default.
   *
   * @param functions the steps
   */
  default void withFunctions(final List<Object> functions) {}

  /**
   * Codegen-support seam: the text of the lambda the bridge generated from a {@code
   * map(...).to(...)} chain holds at {@code place} among every step of the chain's {@code from}
   * words, as the source writes it, for {@code explain()}; null where no lambda is there or no text
   * was kept, which is the default.
   *
   * @param place the step's place among every step of the chain's from words
   * @return the lambda's text, or null
   */
  default String lambdaText(final int place) {
    return null;
  }

  /**
   * Codegen-support seam: the places of its source the {@code map(...).to(...)} chain this bridge
   * was generated from reads nowhere, as {@code Order.internalNote}, worked out by the processor,
   * which sees what a lambda reads, for {@code explain()}; null where it worked out none, which is
   * the default.
   *
   * @return the places, or null
   */
  default List<String> unread() {
    return null;
  }

  /**
   * Codegen-support seam: the methods the {@code map(...).to(...)} chain this bridge was generated
   * from hands the whole source to, as {@code Texts.greeting}, whose reads the processor cannot
   * see, for {@code explain()}; empty by default.
   *
   * @return the methods, or an empty list
   */
  default List<String> unseen() {
    return List.of();
  }

  /**
   * Codegen-support seam: the text the source writes for the value a {@code to} or an {@code
   * orElse} of the chain this bridge was generated from was given, keyed as {@code to:shop} or
   * {@code orElse:customerName}, where it is a literal or a constant's name, for {@code explain()};
   * null by default.
   *
   * @param key the word and the target property's accessor
   * @return the text, or null
   */
  default String valueText(final String key) {
    return null;
  }

  /**
   * Codegen-support seam: the services the rows this bridge was generated from call, their own and
   * those of the bridges they convert through, in the order the field's mapper lists them in {@code
   * services()}, one need per row calling one. A bridge whose rows call none answers an empty list,
   * which it does by default.
   */
  default List<ServiceNeeds.Need> serviceNeeds() {
    return List.of();
  }

  /**
   * Codegen-support seam: this bridge bound to {@code services}, one value for each class of
   * service {@link #serviceNeeds()} names, in the order it first names them. Every operation of the
   * bridge returned calls the generated methods with those services; the bridge this is called on
   * calls none and refuses each operation.
   *
   * @throws UnsupportedOperationException by default, for a bridge whose rows call no service
   */
  default BridgeFn<A, B> bind(final Object[] services) {
    throw new UnsupportedOperationException(getClass().getName() + " calls no service, so there is nothing to bind");
  }

  /**
   * Codegen-support seam: how the bridge writes each collection of its pair, as the nodes {@code
   * explain()} reports for a mapper over the same rows. Empty by default.
   *
   * @return the nodes, one per collection
   */
  default List<OpticNode> collectionWrites() {
    return List.of();
  }
}
