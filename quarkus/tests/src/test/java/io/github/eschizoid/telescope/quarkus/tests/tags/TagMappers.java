package io.github.eschizoid.telescope.quarkus.tests.tags;

import static io.github.eschizoid.telescope.Telescope.mapper;
import static io.github.eschizoid.telescope.Telescope.mapperForward;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.conversion.TwoWayMapper;

/**
 * TwoWayMapper fields whose rows call no service, which the extension registers as their own
 * values.
 */
public final class TagMappers {

  private TagMappers() {}

  @Bridge
  public static final ForwardMapper<Tag, TagView> TAG = mapperForward(Tag.class, TagView.class);

  @Bridge
  public static final TwoWayMapper<TagView, TagCode> CODE = mapper(TagView.class, TagCode.class);

  @Bridge
  public static final ForwardMapper<TagCode, Tag> IDLE = mapperForward(TagCode.class, Tag.class);

  @Bridge
  public static final ForwardMapper<TagCode, TagView> LATE = mapperForward(TagCode.class, TagView.class);

  /** The providers the processor generates for these fields, which an application registers. */
  public static final String[] PROVIDERS = {
    "io.github.eschizoid.telescope.quarkus.tests.tags.TagToTagViewBridgeProvider",
    "io.github.eschizoid.telescope.quarkus.tests.tags.TagViewToTagCodeBridgeProvider",
    "io.github.eschizoid.telescope.quarkus.tests.tags.TagCodeToTagBridgeProvider",
    "io.github.eschizoid.telescope.quarkus.tests.tags.TagCodeToTagViewBridgeProvider",
  };
}
