package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Text a word refuses in a class that contains itself is named by its whole place in {@code map}'s
 * refusal, the way to it through every level included, on the generated and the runtime path: in a
 * list, three levels deep, a map, an {@code Optional}, a bean, and through a named mapper.
 */
class SelfPairPlaceTest {

  private static final String MODEL = """
    sp.S
    public class S {
      private java.util.Optional<String> p0Src; private java.util.List<S> kids = new java.util.ArrayList<>();
      private java.util.List<String> p2Src = new java.util.ArrayList<>();
      public java.util.Optional<String> getP0Src() { return p0Src; } public void setP0Src(final java.util.Optional<String> v) { p0Src = v; }
      public java.util.List<S> getKids() { return kids; } public void setKids(final java.util.List<S> v) { kids = v; }
      public java.util.List<String> getP2Src() { return p2Src; } public void setP2Src(final java.util.List<String> v) { p2Src = v; }
    }
    sp.T
    public record T(Integer p0, java.util.List<T> kids, java.util.List<Integer> p2, String p1) {}
    sp.Labels
    public class Labels {
      public String label(final S s) { return "L"; }
    }
    sp.ByName
    public record ByName(String count, java.util.Map<String, ByName> byName) {}
    sp.ByNameOut
    public record ByNameOut(Integer total, java.util.Map<String, ByNameOut> byName) {}
    sp.Chain
    public record Chain(String count, java.util.Optional<Chain> next) {}
    sp.ChainOut
    public record ChainOut(Integer total, java.util.Optional<ChainOut> next) {}
    sp.Tree
    public record Tree(String name, java.util.List<Chain> chains) {}
    sp.TreeOut
    public record TreeOut(String name, java.util.List<ChainOut> chains) {}
    sp.Bean
    public class Bean {
      private String count; private java.util.List<Bean> kids = new java.util.ArrayList<>();
      public String getCount() { return count; } public void setCount(final String v) { count = v; }
      public java.util.List<Bean> getKids() { return kids; } public void setKids(final java.util.List<Bean> v) { kids = v; }
    }
    sp.BeanOut
    public class BeanOut {
      private Integer total; private java.util.List<BeanOut> kids = new java.util.ArrayList<>();
      public Integer getTotal() { return total; } public void setTotal(final Integer v) { total = v; }
      public java.util.List<BeanOut> getKids() { return kids; } public void setKids(final java.util.List<BeanOut> v) { kids = v; }
    }
    sp.M
    import static io.github.eschizoid.telescope.Telescope.map;
    import io.github.eschizoid.telescope.conversion.Mapper;
    public interface M {
      Mapper<S, T> MAP = map(S.class).to(T.class)
        .set(T::p0).from(S::getP0Src).orElse(7)
        .set(T::p2).from(S::getP2Src)
        .set(T::p1).fromService(Labels::label);
      Mapper<ByName, ByNameOut> BY_NAME = map(ByName.class).to(ByNameOut.class).set(ByNameOut::total).from(ByName::count);
      Mapper<Chain, ChainOut> CHAIN = map(Chain.class).to(ChainOut.class).set(ChainOut::total).from(Chain::count);
      Mapper<Tree, TreeOut> TREE = map(Tree.class).to(TreeOut.class).each(TreeOut::chains, CHAIN);
      Mapper<Bean, BeanOut> BEAN = map(Bean.class).to(BeanOut.class).set(BeanOut::getTotal).from(Bean::getCount);
    }
    sp.Run
    import java.util.*;
    public final class Run {
      static String refusal(final Runnable run) {
        try {
          run.run();
          return "no refusal";
        } catch (RuntimeException e) {
          return e.getMessage().lines().findFirst().orElse("");
        }
      }
      static S s(final String p0, final S... kids) {
        final var s = new S();
        s.setP0Src(p0 == null ? null : Optional.of(p0));
        s.getKids().addAll(List.of(kids));
        return s;
      }
      static Bean bean(final String count, final Bean... kids) {
        final var b = new Bean();
        b.setCount(count);
        b.getKids().addAll(List.of(kids));
        return b;
      }
      public static String run() {
        final var map = M.MAP.with(new Labels());
        final var listKid = s(null);
        listKid.getP2Src().addAll(List.of("1", "2", "x3"));
        return String.join("\\n",
          refusal(() -> map.map(s(null, s("x1")))),
          refusal(() -> map.map(s(null, listKid))),
          refusal(() -> map.map(s(null, s("1"), s(null, s("2"), s("x3"))))),
          refusal(() -> map.map(s("1", s("2", s("3"))))),
          refusal(() -> M.BY_NAME.map(new ByName("1", Map.of("a", new ByName("1", Map.of("b", new ByName("x", Map.of()))))))),
          refusal(() -> M.CHAIN.map(new Chain("1", Optional.of(new Chain("2", Optional.of(new Chain("x", Optional.empty()))))))),
          refusal(() -> M.TREE.map(new Tree("t", List.of(new Chain("1", Optional.empty()), new Chain("1", Optional.of(new Chain("x", Optional.empty()))))))),
          refusal(() -> M.BEAN.map(bean("1", bean("2", bean("3"), bean("x"))))),
          String.valueOf(map.check(s(null, s("x1")))));
      }
    }
    """;

  @Test
  @DisplayName("map names text a word refuses below a class that contains itself by its whole place, on both paths")
  void wholePlace() {
    assertEquals(
      String.join(
        "\n",
        "M.MAP could not make a T: kids[0].p0Src is not a number",
        "M.MAP could not make a T: kids[0].p2Src[2] is not a number",
        "M.MAP could not make a T: kids[1].kids[1].p0Src is not a number",
        "no refusal",
        "M.BY_NAME could not make a ByNameOut: byName[a].byName[b].count is not a number",
        "M.CHAIN could not make a ChainOut: next.next.count is not a number",
        "M.TREE could not make a TreeOut: chains[1].next.count is not a number",
        "M.BEAN could not make a BeanOut: kids[0].kids[1].count is not a number",
        "kids[0].p0Src is not a number"
      ),
      bothPaths()
    );
  }

  /** What {@code sp.Run.run} gives, the same on the runtime and generated path. */
  private static String bothPaths() {
    final var sources = new ArrayList<JavaFileObject>();
    final var lines = MODEL.split("\n");
    var i = 0;
    while (i < lines.length) {
      final var name = lines[i++];
      final var body = new StringBuilder("package sp;\n");
      while (i < lines.length && !lines[i].matches("sp\\.\\w+")) body.append(lines[i++]).append('\n');
      sources.add(ProcessorHarness.source(name, body.toString()));
    }
    final var columns = new ApplyColumns(sources.toArray(JavaFileObject[]::new));
    final var runtime = ApplyColumns.run(columns.runtime, "sp.Run", "run");
    assertEquals(runtime, ApplyColumns.run(columns.generated, "sp.Run", "run"), "both paths name the whole place");
    return runtime;
  }
}
