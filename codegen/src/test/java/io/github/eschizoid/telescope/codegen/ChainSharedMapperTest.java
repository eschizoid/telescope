package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.bothColumns;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.holder;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * One chain is one mapper for every caller: a loop is cut and a shared object is not, so a node
 * reached by two branches is mapped on each, into equal objects, whichever threads call the mapper
 * at once; and what the mapper keeps of the objects it is converting belongs to the call that is
 * converting them, so a call made from inside another, from a getter, gives what a call of its own
 * gives and leaves the outer call's answer whole, and a call a getter fails leaves nothing behind
 * for the next. Each chain is {@code map(Node.class).to(NodeDto.class)} over a tree that shares a
 * leaf, compiled with the processor and without it, and both paths owe the same answer.
 */
class ChainSharedMapperTest {

  private static final String[] MODELS = {
    "$.Hook",
    "public final class Hook { public static volatile Runnable onRead; private Hook() {} }",
    "$.Node",
    "public record Node(String name, java.util.List<Node> children) {" +
    " @Override public String name() { final Runnable r = Hook.onRead; if (r != null) r.run(); return name; } }",
    "$.NodeDto",
    "public record NodeDto(String name, java.util.List<NodeDto> children) {}",
  };

  private static final String[] CHAIN = holder("M", "  Mapper<Node, NodeDto> R = map(Node.class).to(NodeDto.class);\n");

  /** The tree {@code root(left(leaf), right(leaf))}, one leaf reached by both branches. */
  private static Object diamond(final Map<String, Class<?>> classes, final String column)
    throws ReflectiveOperationException {
    final var node = classes.get(column + ".Node").getConstructors()[0];
    final var leaf = node.newInstance("leaf", List.of());
    return node.newInstance(
      "root",
      List.of(node.newInstance("left", List.of(leaf)), node.newInstance("right", List.of(leaf)))
    );
  }

  private static final String DIAMOND =
    "NodeDto[name=root, children=[NodeDto[name=left, children=[NodeDto[name=leaf, children=[]]]]," +
    " NodeDto[name=right, children=[NodeDto[name=leaf, children=[]]]]]]";

  @Test
  @DisplayName("one chain called by 32 tasks on four threads maps a shared leaf on both branches every time")
  void oneMapperOnManyThreads() throws ReflectiveOperationException {
    final var answers = bothColumns(PACKAGE + ".csm", join(MODELS, CHAIN), (classes, column) -> {
      final var chain = chain(classes, column);
      final var root = diamond(classes, column);
      final var seen = new LinkedHashSet<String>();
      try (var executor = Executors.newFixedThreadPool(4)) {
        final var tasks = new ArrayList<Future<Object>>();
        for (var i = 0; i < 32; i++) tasks.add(executor.submit(() -> chain.map(root)));
        for (final var task : tasks) seen.add(String.valueOf(task.get()).replace(column + ".", "$."));
      } catch (final InterruptedException | ExecutionException e) {
        return "threw " + e;
      }
      return String.join(" | ", seen);
    });
    assertEquals(List.of(DIAMOND, DIAMOND), answers);
  }

  @Test
  @DisplayName("a call from inside another gives what a call of its own gives, and a failed call leaves no trace")
  void reentrantAndFailedCalls() throws ReflectiveOperationException {
    final var answers = bothColumns(PACKAGE + ".csr", join(MODELS, CHAIN), (classes, column) -> {
      final var chain = chain(classes, column);
      final var root = diamond(classes, column);
      final var hook = classes.get(column + ".Hook").getField("onRead");
      final Function<Object, String> shown = value -> String.valueOf(value).replace(column + ".", "$.");
      try {
        hook.set(
          null,
          (Runnable) () -> {
            throw new IllegalArgumentException("getter failure");
          }
        );
        String failed;
        try {
          failed = "mapped " + shown.apply(chain.map(root));
        } catch (final IllegalArgumentException e) {
          failed = "the getter's own " + e.getMessage();
        }
        hook.set(null, null);
        final var after = shown.apply(chain.map(root));
        final var entered = new AtomicBoolean();
        final var nested = new AtomicReference<Object>();
        hook.set(
          null,
          (Runnable) () -> {
            if (entered.compareAndSet(false, true)) nested.set(chain.map(root));
          }
        );
        final var outer = shown.apply(chain.map(root));
        return failed + "; then " + after + "; outer " + outer + "; inner " + shown.apply(nested.get());
      } finally {
        hook.set(null, null);
      }
    });
    final var owed = "the getter's own getter failure; then " + DIAMOND + "; outer " + DIAMOND + "; inner " + DIAMOND;
    assertEquals(List.of(owed, owed), answers);
  }

  @SuppressWarnings("unchecked")
  private static Mapper<Object, Object> chain(final Map<String, Class<?>> classes, final String column)
    throws ReflectiveOperationException {
    return (Mapper<Object, Object>) classes.get(column + ".M").getField("R").get(null);
  }
}
