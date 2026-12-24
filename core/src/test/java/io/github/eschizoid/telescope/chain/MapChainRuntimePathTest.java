package io.github.eschizoid.telescope.chain;

import static io.github.eschizoid.telescope.Telescope.map;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.chain.Shop.Order;
import io.github.eschizoid.telescope.chain.Shop.PickList;
import io.github.eschizoid.telescope.conversion.BridgeRegistry;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.introspection.OpticNode;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What a chain held by a field says when it runs on the runtime path, the processor not having
 * compiled its class: a warning once per pair, and, where generated code is required, a refusal
 * that names the field and never asks for an annotation.
 */
class MapChainRuntimePathTest {

  private static final boolean IN_IMAGE = System.getProperty("org.graalvm.nativeimage.imagecode") != null;

  /** A chain only the warning test uses, so it is the first to build it. */
  interface Warned {
    ForwardMapper<Order, PickList> PICK_LIST = map(Order.class).to(PickList.class);
  }

  /** A chain only the refusal test uses. */
  interface Required {
    ForwardMapper<Order, PickList> PICK_LIST = map(Order.class).to(PickList.class);
  }

  @Test
  @DisplayName("a chain's field on the runtime path is warned on once, naming the field and the fix")
  void warnsOnce() {
    assumeFalse(IN_IMAGE, "inside a native image the fields of a class are not read, so no field is named");
    final var logger = Logger.getLogger(Telescope.class.getName());
    final var records = new ArrayList<LogRecord>();
    final var handler = new Handler() {
      @Override
      public void publish(final LogRecord record) {
        if (record.getLevel() == Level.WARNING) records.add(record);
      }

      @Override
      public void flush() {}

      @Override
      public void close() {}
    };
    logger.addHandler(handler);
    try {
      Warned.PICK_LIST.explain();
      Warned.PICK_LIST.forward(new Order());
    } finally {
      logger.removeHandler(handler);
    }
    final var messages = records.stream().map(LogRecord::getMessage).toList();
    assertEquals(
      List.of(
        "The mapper io.github.eschizoid.telescope.chain.MapChainRuntimePathTest$Warned.PICK_LIST (Order →" +
          " PickList) has no generated code, so it works out each conversion as it runs, which is slower:" +
          " telescope-codegen compiled io.github.eschizoid.telescope.chain.MapChainRuntimePathTest$Warned and" +
          " generated no code for this mapper, since" +
          " io.github.eschizoid.telescope.chain.MapChainRuntimePathTest.Warned is a nested class. The compiler's" +
          " message on the field says what to write."
      ),
      messages
    );
    assertEquals(
      "telescope-codegen compiled io.github.eschizoid.telescope.chain.MapChainRuntimePathTest$Warned and generated no" +
        " code for this mapper, since io.github.eschizoid.telescope.chain.MapChainRuntimePathTest.Warned is a nested" +
        " class",
      Warned.PICK_LIST.explain().declared().orElseThrow().why()
    );
    assertEquals(OpticNode.Runs.RUNTIME, Warned.PICK_LIST.explain().declared().orElseThrow().runs());
  }

  @Test
  @DisplayName(
    "with generated code required, a chain's field on the runtime path is refused without asking for @Bridge"
  )
  void requiredIsRefused() {
    assumeFalse(IN_IMAGE, "inside a native image the fields of a class are not read, so no field is named");
    final var previous = System.getProperty(BridgeRegistry.REQUIRE_GENERATED);
    System.setProperty(BridgeRegistry.REQUIRE_GENERATED, "true");
    try {
      final var refused = assertThrows(IllegalStateException.class, () -> Required.PICK_LIST.forward(new Order()));
      assertTrue(refused.getMessage().contains("MapChainRuntimePathTest$Required.PICK_LIST"), refused.getMessage());
      assertTrue(refused.getMessage().contains("telescope-codegen"), refused.getMessage());
      assertFalse(refused.getMessage().contains("@Bridge"), refused.getMessage());
    } finally {
      if (previous == null) System.clearProperty(BridgeRegistry.REQUIRE_GENERATED);
      else System.setProperty(BridgeRegistry.REQUIRE_GENERATED, previous);
    }
  }
}
