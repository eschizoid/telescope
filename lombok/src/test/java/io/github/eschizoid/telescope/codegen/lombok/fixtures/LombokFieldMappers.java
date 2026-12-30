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

  public static final Mapper<FieldMappedLombokUser, FieldMappedLombokView> USER = map(FieldMappedLombokUser.class)
    .to(FieldMappedLombokView.class)
    .set(FieldMappedLombokView::username)
    .from(FieldMappedLombokUser::getLogin)
    .set(FieldMappedLombokView::email)
    .from(FieldMappedLombokUser::getEmail, LombokFieldMappers::lower);
}
