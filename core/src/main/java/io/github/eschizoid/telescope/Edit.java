package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.Telescope.Accessor;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * A single edit packaged for {@link Telescope#all(Edit[])}: a pre-built path plus the per-leaf
 * transformation to apply at that path. Build with the static {@link #over(Telescope, Function)}
 * factory, or {@link #over(Accessor, Function)} for one property of the root (both intended to be
 * static-imported so the call site reads like a sentence).
 *
 * <pre>{@code
 * import static io.github.eschizoid.telescope.Edit.over;
 *
 * static final Telescope<Company, String> EMAILS     = ...;
 * static final Telescope<Company, String> DEPT_NAMES = ...;
 *
 * final Telescope<Company, Company> normalize = Telescope.all(
 *     over(EMAILS,        String::toLowerCase),
 *     over(DEPT_NAMES,    String::trim),
 *     over(Company::name, String::strip));
 *
 * final Company a = normalize.apply(companyA);
 * normalize.apply(companyB);    // reusable across sources
 * }</pre>
 *
 * <p>The leaf type {@code X} is captured per-edit and hidden once the edit is boxed into {@code
 * Edit<S>}, so {@code Telescope.all(Edit<S>...)} can take heterogeneous edits (each with its own
 * leaf type) without users having to name them.
 *
 * <p>Compared to the existing chain accumulator ({@link Telescope#update(Telescope, Function)} /
 * {@link Telescope#with(Function)}), {@code Telescope.all(over(...), over(...))} is the recommended
 * shape for two or more distinct paths: each edit lives on its own line, the count is visible at a
 * glance, and there is no visual chain-blur between paths.
 */
public interface Edit<S> {
  /**
   * Bind a pre-built telescope to its per-leaf transformation. Pass the result to {@link
   * Telescope#all(Edit[])}.
   *
   * @param path the navigation to follow when this edit runs
   * @param fn the transformation at the focused leaf
   * @param <S> the root type the path starts at
   * @param <X> the leaf type the path focuses on (existential — hidden once returned as {@code
   *     Edit<S>})
   */
  static <S, X> Edit<S> over(final Telescope<S, X> path, final Function<X, X> fn) {
    if (path.hasPendingEdits()) throw new IllegalArgumentException(
      "over(...) received a telescope carrying pending chain edits (built via .with(...) / " +
        ".update(path, fn) / Telescope.all(...)); the edit would run against the bare path and " +
        "silently drop them. Run them with .apply(source) first, or pass the pure path."
    );
    return new EditImpl<>(path, fn);
  }

  /**
   * Bind one property of the root, named by its accessor, to its per-leaf transformation. Pass the
   * result to {@link Telescope#all(Edit[])}.
   *
   * <pre>{@code
   * final Telescope<OrderDto, OrderDto> tidy = Telescope.all(
   *     over(OrderDto::fullName, String::strip),
   *     over(OrderDto::email, String::toLowerCase));
   * }</pre>
   *
   * <p>{@code over(OrderDto::fullName, fn)} is the edit {@code
   * over(Telescope.of(OrderDto.class).field(OrderDto::fullName), fn)} builds: the same path, and
   * the same hop {@link Telescope#all(Edit[])} fuses by, so the two forms fuse with each other and
   * with any other edit sharing the root. The path starts where {@link Telescope#path(Accessor,
   * Accessor)} starts: at the class the accessor is applied to where it is written, through {@link
   * Telescope#of(Class)} for a record and {@link Telescope#ofBean(Class)} for any other class. For
   * a property further down, pass a path, such as {@code over(path(Order::customer,
   * Customer::email), fn)}.
   *
   * <p>The accessor is a method reference, as {@link Telescope#field(Accessor)} takes one, and a
   * lambda or a class implementing {@link Accessor} is refused in the words {@code field(...)}
   * refuses it with. Java infers the root from the accessor, and cannot when it names an overloaded
   * method; give the edit a typed variable or a type witness there.
   *
   * @param property the accessor of a property of the class the edit starts at
   * @param fn the transformation of that property's value
   * @param <S> the root type, the class {@code property} is applied to
   * @param <X> the property's type (existential — hidden once returned as {@code Edit<S>})
   * @return the edit
   * @throws IllegalArgumentException when {@code property} is not a method reference, or is applied
   *     to a primitive or an array
   * @throws IllegalStateException when the class {@code property} is applied to cannot be loaded,
   *     which inside a native image happens for a class not registered for reflection
   * @throws NullPointerException when {@code property} is null
   */
  static <S, X> Edit<S> over(final Accessor<S, X> property, final Function<X, X> fn) {
    return new EditImpl<>(Telescope.propertyPath(property), fn);
  }

  /**
   * Conditional edit — directly replace the focused leaf with {@code value} when it is non-null,
   * otherwise do nothing. The ergonomic shape for sparse-PATCH controllers where each request DTO
   * field is nullable and you want to land it 1:1 on the domain.
   *
   * <pre>{@code
   * Telescope.all(
   *     Edit.overIfPresent(ORDER_NUMBER,  req.orderNumber()),
   *     Edit.overIfPresent(SHIPPING_CITY, req.shippingCity()))
   * }</pre>
   *
   * <p>If {@code value} is {@code null}, the returned edit is identity — the surrounding {@link
   * Telescope#all(Edit[])} composition still runs, but this slot contributes no change.
   */
  static <S, X> Edit<S> overIfPresent(final Telescope<S, X> path, final X value) {
    return value == null ? identity() : new EditImpl<>(path, __ -> value);
  }

  /**
   * Conditional edit — replace the focused leaf with {@code mapper.apply(value)} when {@code value}
   * is non-null, otherwise do nothing. Use this when the leaf type differs from the DTO type (e.g.
   * lower-case the incoming email before it lands).
   *
   * <pre>{@code
   * Edit.overIfPresent(CUSTOMER_EMAIL, req.customerEmail(), String::toLowerCase)
   * }</pre>
   */
  static <S, X, V> Edit<S> overIfPresent(final Telescope<S, X> path, final V value, final Function<V, X> mapper) {
    return value == null ? identity() : new EditImpl<>(path, __ -> mapper.apply(value));
  }

  /**
   * Conditional edit — when {@code value} is non-null, transform each focused leaf via {@code
   * transform.apply(value, currentLeaf)}; otherwise do nothing. Use this when the patch carries a
   * delta or an instruction rather than a replacement.
   *
   * <pre>{@code
   * Edit.mapIfPresent(LINE_ITEM_QUANTITIES, req.quantityDelta(), (delta, q) -> q + delta)
   * }</pre>
   *
   * <p>Distinct name from {@link #overIfPresent(Telescope, Object, Function)} so the lambda's arity
   * does not need to disambiguate the overload at the call site — pick {@code overIfPresent} when
   * the value alone yields the new leaf; pick {@code mapIfPresent} when the new leaf depends on
   * both the value and the current leaf.
   */
  static <S, X, V> Edit<S> mapIfPresent(
    final Telescope<S, X> path,
    final V value,
    final BiFunction<V, X, X> transform
  ) {
    return value == null ? identity() : new EditImpl<>(path, x -> transform.apply(value, x));
  }

  /**
   * Identity edit — returns its input unchanged. Used internally by the {@code overIfPresent}
   * factories when the carried value is {@code null}, so a sparse-PATCH composition can keep its
   * slot count visible without each null check distorting the surrounding shape.
   */
  @SuppressWarnings("unchecked")
  static <S> Edit<S> identity() {
    // A shared singleton (safe: stateless) so Telescope.all's fusion pass can recognize and skip
    // identity slots instead of treating each fresh lambda as an opaque, unfusible edit.
    return (Edit<S>) EditIdentity.INSTANCE;
  }

  /**
   * Run this edit against {@code s}. Called by {@link Telescope#all(Edit[])} when it folds the
   * edits into a single {@code Function<S, S>}.
   */
  S apply(S s);
}
