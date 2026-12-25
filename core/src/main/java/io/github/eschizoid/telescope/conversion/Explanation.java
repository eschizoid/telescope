package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.introspection.OpticNode;
import io.github.eschizoid.telescope.introspection.OpticReport;
import java.io.PrintStream;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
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
public class Explanation {

  /** The lines and the places nothing reads, worked out together. */
  private record Said(String text, List<String> unread) {}

  /** The one class besides this one an explanation may be of: the one a chain's words make. */
  private static final String CHAINS = "io.github.eschizoid.telescope.Explaining$Explained";

  private final boolean generated;
  private final Supplier<Said> said;
  private final OpticReport report;
  // What a trace of the mapper shows of what its conversion recorded, or null for an updater and
  // a mapper of the older factories.
  private final Function<Checks.Recording, Traced> tracer;
  private volatile Said known;

  /**
   * <b>Module-internal seam — NOT public API.</b> The explanation a chain's words make, of a mapper
   * that runs generated code where {@code generated} holds, whose lines {@code text} works out and
   * whose source places no line reads {@code unread} gives: each asked once, when first needed; a
   * trace of the mapper shows what {@code tracer} makes of what its conversion recorded, and none
   * is made where it is null.
   *
   * @throws IllegalArgumentException for any class but the one telescope makes them with
   */
  protected Explanation(
    final boolean generated,
    final Supplier<String> text,
    final Supplier<List<String>> unread,
    final Function<Checks.Recording, Traced> tracer
  ) {
    if (!getClass().getName().equals(CHAINS)) throw new IllegalArgumentException(
      "Only telescope makes an Explanation, of what a mapper's words say"
    );
    Objects.requireNonNull(text, "text");
    Objects.requireNonNull(unread, "unread");
    this.generated = generated;
    this.said = () -> new Said(text.get(), List.copyOf(unread.get()));
    this.report = null;
    this.tracer = tracer;
  }

  /** The explanation of an older mapper, telling what {@code report} tells. */
  private Explanation(final OpticReport report) {
    this.generated = report
      .declared()
      .map(declared -> declared.runs() == OpticNode.Runs.GENERATED)
      .orElse(false);
    this.said = () ->
      new Said(report.toString(), report.unusedSources().stream().map(OpticNode.UnusedSource::field).toList());
    this.report = report;
    this.tracer = null;
  }

  /**
   * The explanation of a mapper declared by {@code Telescope.mapperForward} or {@code fromMap},
   * which tells what {@code report} tells; it goes with those factories.
   */
  static Explanation ofReport(final OpticReport report) {
    return new Explanation(report);
  }

  /**
   * The report of a mapper declared by {@code Telescope.mapperForward} or {@code fromMap}, empty
   * for any other; it goes with those factories.
   */
  final OpticReport report() {
    return report != null ? report : new OpticReport(List.of());
  }

  /** What a trace of the mapper shows of what its conversion recorded, or null. */
  final Function<Checks.Recording, Traced> tracer() {
    return tracer;
  }

  /** Whether the mapper runs the code telescope-codegen generated for it. */
  public final boolean generated() {
    return generated;
  }

  /**
   * The properties of the source no line reads, each as its place below the source, as {@code
   * internalNote} or {@code customer.email}: on a {@code mapAll}, those its {@code except} names. A
   * place a method handed the whole source, or a lambda the running program cannot see into, may
   * read is not listed.
   */
  public final List<String> unread() {
    return said().unread();
  }

  /** Writes {@link #toString()} to {@code System.out}. */
  public final void print() {
    print(System.out);
  }

  /** Writes {@link #toString()} to {@code out}. */
  public final void print(final PrintStream out) {
    out.println(toString());
  }

  /** The table, as {@link #print()} writes it. */
  @Override
  public final String toString() {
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
