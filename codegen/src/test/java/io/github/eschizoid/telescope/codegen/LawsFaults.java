package io.github.eschizoid.telescope.codegen;

import java.util.ArrayList;
import java.util.List;

/**
 * What every accessor, step and bean method of an invented model calls: it counts the call, keeps
 * the setters and beans called in order, and throws a {@link Fault} at the call a run armed. Public
 * because the models are compiled into packages of their own. One run at a time: the law machine is
 * not run in parallel.
 */
public final class LawsFaults {

  private LawsFaults() {}

  /** The fault an armed call throws. */
  public static final class Fault extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** The kind of the method that threw: get, set, step or bean. */
    public final String kind;

    Fault(final String kind, final String at) {
      super("fault at " + kind + " " + at, null, false, false);
      this.kind = kind;
    }
  }

  private static boolean counting;
  private static int calls;
  private static int armed;
  private static Fault thrown;
  private static final List<String> order = new ArrayList<>();

  /** Counts a call of {@code kind} at {@code at}, and throws where it is the armed one. */
  public static void tick(final String kind, final String at) {
    if (!counting) return;
    calls++;
    if (kind.equals("set") || kind.equals("bean")) order.add(kind + " " + at);
    if (calls == armed) {
      thrown = new Fault(kind, at);
      throw thrown;
    }
  }

  /** Starts counting, the {@code n}-th call throwing, or none where {@code n} is 0. */
  static void start(final int n) {
    counting = true;
    calls = 0;
    armed = n;
    thrown = null;
    order.clear();
  }

  /** Stops counting, so reading what a run built calls nothing. */
  static void stop() {
    counting = false;
  }

  /** How many calls the run made. */
  static int calls() {
    return calls;
  }

  /** The fault the run threw, or null. */
  static Fault thrown() {
    return thrown;
  }

  /** The setters and beans the run called, in order. */
  static List<String> order() {
    return List.copyOf(order);
  }
}
