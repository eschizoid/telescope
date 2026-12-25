package io.github.eschizoid.telescope.quarkus.tests.tags;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/** Mappers that ask no bean, which the extension registers as their own values. */
public final class TagMappers {

  private TagMappers() {}

  public static final Mapper<Tag, TagView> TAG = map(Tag.class).to(TagView.class);

  public static final Mapper<TagView, TagCode> CODE = map(TagView.class).to(TagCode.class);

  public static final Mapper<TagCode, Tag> IDLE = map(TagCode.class).to(Tag.class);

  public static final Mapper<TagCode, TagView> LATE = map(TagCode.class).to(TagView.class);

  /** The providers the processor generates for these mappers, which an application registers. */
  public static final String[] PROVIDERS = {
    "io.github.eschizoid.telescope.quarkus.tests.tags.TagMappers_TAGProvider",
    "io.github.eschizoid.telescope.quarkus.tests.tags.TagMappers_CODEProvider",
    "io.github.eschizoid.telescope.quarkus.tests.tags.TagMappers_IDLEProvider",
    "io.github.eschizoid.telescope.quarkus.tests.tags.TagMappers_LATEProvider",
  };
}
