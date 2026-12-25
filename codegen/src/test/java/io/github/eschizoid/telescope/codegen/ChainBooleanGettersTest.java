package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.answer;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.bothColumns;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.holder;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A {@code boolean} property read through an {@code is} getter on both sides of a chain between
 * beans, by name and through a word, compiled with the processor and without it; and a null bean
 * mapped to null.
 */
class ChainBooleanGettersTest {

  private static String bean(final String name) {
    return (
      "public class " +
      name +
      " { private boolean shipped; private String name;" +
      " public boolean isShipped() { return shipped; } public void setShipped(boolean v) { shipped = v; }" +
      " public String getName() { return name; } public void setName(String v) { name = v; }" +
      " public String toString() { return \"" +
      name +
      "[shipped=\" + shipped + \", name=\" + name + \"]\"; } }"
    );
  }

  @Test
  @DisplayName("a boolean read through an is getter maps by name and through a word, and null maps to null")
  void aBooleanThroughAnIsGetterMaps() throws ReflectiveOperationException {
    final var files = join(
      new String[] {
        "$.Order",
        bean("Order"),
        "$.OrderDto",
        bean("OrderDto"),
        "$.Flag",
        "public record Flag(boolean done, String name) {}",
      },
      holder(
        "M",
        "  Mapper<Order, OrderDto> BY_NAME = map(Order.class).to(OrderDto.class);\n",
        "  Mapper<Order, Flag> WORD = map(Order.class).to(Flag.class).set(Flag::done).from(Order::isShipped);\n"
      )
    );
    final var answers = bothColumns(PACKAGE + ".cbool", files, (classes, q) -> {
      final var order = classes.get(q + ".Order").getConstructor().newInstance();
      order.getClass().getMethod("setShipped", boolean.class).invoke(order, true);
      order.getClass().getMethod("setName", String.class).invoke(order, "alice");
      return (
        answer(classes, q + ".M", "BY_NAME", order) +
        " " +
        answer(classes, q + ".M", "WORD", order) +
        " " +
        answer(classes, q + ".M", "BY_NAME", null)
      );
    });
    final var owed = "OrderDto[shipped=true, name=alice] Flag[done=true, name=alice] null";
    assertEquals(List.of(owed, owed), answers);
  }
}
