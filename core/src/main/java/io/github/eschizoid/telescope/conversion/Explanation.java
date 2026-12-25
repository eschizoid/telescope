package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.introspection.OpticNode;
import io.github.eschizoid.telescope.introspection.OpticReport;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * What a mapper or an updater does, as {@code explain()} says it: one line for each property of
 * what it makes or changes, the word written for it, or {@code by name} and the conversion, with
 * the first line saying how it runs.
 *
 * <pre>{@code
 * Mappers.RECEIPT  Order → Receipt  generated code, shop.Mappers_RECEIPT
 *   number        by name
 *   customerName  set(Receipt::customerName).from(Order::customer, Customer::name).orElse("walk-in")
 *   lines         each(Receipt::lines, Mappers.LINE)
 *                   Mappers.LINE  Line → LineView  generated code, shop.Mappers_LINE
 *                     sku       by name
 *                     quantity  by name
 *   not read      Order.internalNote
 * }</pre>
 *
 * <p>It holds no value a conversion was given: only what the mapper was written with. The lines are
 * worked out the first time {@link #toString()} or {@link #unread()} asks for them, so {@link
 * #generated()} alone reads nothing of the classes.
 */
public final class Explanation {

  /** The lines and the places nothing reads, worked out together. */
  private record Said(String text, List<String> unread) {}

  private final boolean generated;
  private final Supplier<Said> said;
  private final Supplier<OpticReport> report;
  private volatile Said known;

  private Explanation(final boolean generated, final Supplier<Said> said, final Supplier<OpticReport> report) {
    this.generated = generated;
    this.said = said;
    this.report = report;
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> The explanation of a mapper that runs generated
   * code where {@code generated} holds, whose lines {@code text} works out and whose source
   * properties no line reads {@code unread} gives, each a place below the source, as {@code
   * customer.email}: each asked once, when first needed.
   */
  public static Explanation of(
    final boolean generated,
    final Supplier<String> text,
    final Supplier<List<String>> unread
  ) {
    Objects.requireNonNull(text, "text");
    Objects.requireNonNull(unread, "unread");
    return new Explanation(
      generated,
      () -> new Said(text.get(), List.copyOf(unread.get())),
      () -> new OpticReport(List.of())
    );
  }

  /**
   * The explanation of a mapper declared by {@code Telescope.mapperForward}, {@code merge} or
   * {@code fromMap}, which tells what {@code report} tells; it goes with those factories.
   */
  static Explanation ofReport(final OpticReport report) {
    final var generated = report
      .declared()
      .map(declared -> declared.runs() == OpticNode.Runs.GENERATED)
      .orElse(false);
    return new Explanation(
      generated,
      () -> new Said(report.toString(), report.unusedSources().stream().map(OpticNode.UnusedSource::field).toList()),
      () -> report
    );
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> The report of a mapper declared by {@code
   * Telescope.mapperForward}, {@code merge} or {@code fromMap}; it goes with those factories.
   */
  public OpticReport report() {
    return report.get();
  }

  /** Whether the mapper runs the code telescope-codegen generated for it. */
  public boolean generated() {
    return generated;
  }

  /**
   * The properties of the source no line reads, each as its place below the source, as {@code
   * internalNote} or {@code customer.email}: on a {@code mapAll}, those its {@code except} names.
   */
  public List<String> unread() {
    return said().unread();
  }

  /** The lines, the first saying how the mapper runs. */
  @Override
  public String toString() {
    return said().text();
  }

  private Said said() {
    var found = known;
    if (found == null) {
      found = said.get();
      known = found;
    }
    return found;
  }
}
