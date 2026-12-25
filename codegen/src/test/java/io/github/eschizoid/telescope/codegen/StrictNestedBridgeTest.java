package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.annotation.processing.Processor;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A class-level {@code @Bridge} converts both ways and pairs every property, and it says so of its
 * own pair whatever else the compilation declares: a forward-only {@code @Bridge} field whose pair
 * holds the same pair below it converts it through that bridge, and leaves it as strict as it is
 * alone.
 */
class StrictNestedBridgeTest {

  private static final Map<String, String> MODEL = Map.of(
    "sn.GemForm",
    "package sn;\n@io.github.eschizoid.telescope.annotations.Bridge(GemDto.class)\npublic record GemForm(String color) {}\n",
    "sn.GemDto",
    "package sn;\npublic record GemDto(String color, String cut) {}\n",
    "sn.TrayForm",
    "package sn;\npublic record TrayForm(String name, java.util.List<GemForm> gems) {}\n",
    "sn.TrayDto",
    "package sn;\npublic record TrayDto(String name, java.util.List<GemDto> gems) {}\n"
  );

  private static final String TRAYS =
    "package sn;\npublic final class Trays {\n" +
    "  @io.github.eschizoid.telescope.annotations.Bridge\n" +
    "  public static final io.github.eschizoid.telescope.conversion.Mapper<TrayForm, TrayDto> TRAY =" +
    " io.github.eschizoid.telescope.Telescope.mapperForward(TrayForm.class, TrayDto.class);\n}\n";

  /** The errors of compiling the model, with {@code Trays} first, last or not at all. */
  private static List<String> errors(final String where) {
    final var sources = new LinkedHashMap<String, String>();
    if (where.equals("first")) sources.put("sn.Trays", TRAYS);
    sources.putAll(MODEL);
    if (where.equals("last")) sources.put("sn.Trays", TRAYS);
    final var files = new ArrayList<JavaFileObject>();
    for (final var source : sources.entrySet()) files.add(ProcessorHarness.source(source.getKey(), source.getValue()));
    final var c = ProcessorHarness.compileFully(
      List.<Processor>of(new BridgeProcessor()),
      List.of(),
      files.toArray(JavaFileObject[]::new)
    );
    final var errors = new ArrayList<String>();
    for (final var error : c.errors()) errors.add(error.getMessage(Locale.ROOT));
    return errors;
  }

  @Test
  @DisplayName("a strict class-level @Bridge refuses what it refuses alone, beside a field holding its pair")
  void strictBesideAForwardOnlyField() {
    final var alone = errors("none");
    assertFalse(alone.isEmpty(), "GemDto.cut is paired with nothing");
    assertEquals(alone, errors("first"), "the field declared first");
    assertEquals(alone, errors("last"), "the field declared last");
  }
}
