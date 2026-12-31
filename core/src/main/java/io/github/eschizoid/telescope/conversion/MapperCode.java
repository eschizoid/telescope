package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.introspection.OpticNode;
import java.util.List;

/**
 * Codegen-support seam: the code the processor generated for a {@code map(...).to(...)} chain, one
 * implementing class per chain, so the call into it from {@link Mapper#map} has a single concrete
 * receiver. {@link #forward} converts; every other method answers {@code explain()}, the services
 * the chain's words call, or the binding of those services.
 *
 * @param <A> the class the chain maps from
 * @param <B> the class the chain maps to
 */
public interface MapperCode<A, B> {
  /** Converts {@code source}, null to null. */
  B forward(A source);

  /**
   * Codegen-support seam: hands the class generated from a {@code map(...).to(...)} chain every
   * step of the chain's {@code from} words, in order, when the chain is built; the generated class
   * keeps the lambdas among them, which it calls. Nothing by default.
   *
   * @param functions the steps
   */
  default void withFunctions(final List<Object> functions) {}

  /**
   * Codegen-support seam: the text of the lambda the class generated from a {@code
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
   * Codegen-support seam: the places of its source the {@code map(...).to(...)} chain this class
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
   * Codegen-support seam: the methods the {@code map(...).to(...)} chain this generated class was
   * generated from hands the whole source to, as {@code Texts.greeting}, whose reads the processor
   * cannot see, for {@code explain()}; empty by default.
   *
   * @return the methods, or an empty list
   */
  default List<String> unseen() {
    return List.of();
  }

  /**
   * Codegen-support seam: the text the source writes for the value a {@code to} or an {@code
   * orElse} of the chain this class was generated from was given, keyed as {@code to:shop} or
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
   * Codegen-support seam: the services the words this class was generated from call, their own and
   * those of the generated classes they convert through, in the order the field's mapper lists them
   * in {@code services()}, one need per word calling one. A generated class whose words call none
   * answers an empty list, which it does by default.
   */
  default List<ServiceNeeds.Need> serviceNeeds() {
    return List.of();
  }

  /**
   * Codegen-support seam: this code bound to {@code services}, one value for each class of service
   * {@link #serviceNeeds()} names, in the order it first names them. Every operation of the
   * generated class returned calls the generated methods with those services; the generated class
   * this is called on calls none and refuses each operation.
   *
   * @throws UnsupportedOperationException by default, for a generated class whose words call no
   *     service
   */
  default MapperCode<A, B> bind(final Object[] services) {
    throw new UnsupportedOperationException(getClass().getName() + " calls no service, so there is nothing to bind");
  }

  /**
   * Codegen-support seam: how the class writes each collection of its pair, as the nodes {@code
   * explain()} reports for a mapper over the same words. Empty by default.
   *
   * @return the nodes, one per collection
   */
  default List<OpticNode> collectionWrites() {
    return List.of();
  }
}
