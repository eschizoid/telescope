package io.github.eschizoid.telescope.jpa.fixtures;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * The mappers the tests run: one with generated code and one runtime mapper, over the same shape.
 */
public final class AuthorMappers {

  private AuthorMappers() {}

  /** Compiled by {@code telescope-codegen} into {@code AuthorMappers_VIEW}. */
  public static final Mapper<Author, AuthorView> VIEW = map(Author.class).to(AuthorView.class);

  /**
   * Built in a method, which telescope-codegen generates no code for, so it works out each
   * conversion as it runs.
   */
  public static final Mapper<Author, AuthorRow> ROW = rows();

  private static Mapper<Author, AuthorRow> rows() {
    return map(Author.class).to(AuthorRow.class);
  }
}
