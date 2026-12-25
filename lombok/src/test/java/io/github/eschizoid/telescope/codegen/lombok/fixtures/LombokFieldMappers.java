package io.github.eschizoid.telescope.codegen.lombok.fixtures;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * Fixture: a mapper over a Lombok-annotated source, with a rename from a getter Lombok writes and a
 * step the generated code calls.
 */
public final class LombokFieldMappers {

  private LombokFieldMappers() {}

  public static String lower(final String s) {
    return s.toLowerCase();
  }

  public static final Mapper<FieldBridgedLombokUser, FieldBridgedLombokView> USER = map(FieldBridgedLombokUser.class)
    .to(FieldBridgedLombokView.class)
    .set(FieldBridgedLombokView::username)
    .from(FieldBridgedLombokUser::getLogin)
    .set(FieldBridgedLombokView::email)
    .from(FieldBridgedLombokUser::getEmail, LombokFieldMappers::lower);
}
