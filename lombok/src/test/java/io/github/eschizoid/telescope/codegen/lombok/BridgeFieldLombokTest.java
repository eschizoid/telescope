package io.github.eschizoid.telescope.codegen.lombok;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.codegen.lombok.fixtures.FieldBridgedLombokUser;
import io.github.eschizoid.telescope.codegen.lombok.fixtures.FieldBridgedLombokView;
import io.github.eschizoid.telescope.codegen.lombok.fixtures.LombokFieldMappers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A mapper over a Lombok-annotated source: its words name getters only Lombok writes, so the
 * processor reads them once Lombok has patched the class, and the field's mapper runs the code
 * generated from them. Compiled by Gradle's own pipeline, where Lombok's hooks install.
 */
class BridgeFieldLombokTest {

  @Test
  @DisplayName("a mapper over a @Data source runs its generated code, renaming and converting")
  void aMapperOverALombokSourceRunsItsGeneratedCode() {
    final var mapper = LombokFieldMappers.USER;
    assertTrue(mapper.explain().generated());
    final var view = mapper.map(new FieldBridgedLombokUser("ada", "Ada@Example.COM"));
    assertEquals(new FieldBridgedLombokView("ada", "ada@example.com"), view);
  }
}
