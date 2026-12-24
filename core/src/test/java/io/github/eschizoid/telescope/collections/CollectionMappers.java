package io.github.eschizoid.telescope.collections;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.TwoWayMapper;

/**
 * The generated mappers {@link CollectionPathsTest} holds against runtime mappers over the same
 * rows, which it builds itself, from a class no {@code @Bridge} field declares the pairs in.
 */
public final class CollectionMappers {

  private CollectionMappers() {}

  @Bridge
  public static final TwoWayMapper<MOrderDto, MOrder> M = Telescope.mapper(MOrderDto.class, MOrder.class);

  @Bridge
  public static final TwoWayMapper<MOrder, MOrder> M_COPY = Telescope.mapper(MOrder.class, MOrder.class);

  @Bridge
  public static final TwoWayMapper<HOrderDto, HOrder> H = Telescope.mapper(HOrderDto.class, HOrder.class);

  @Bridge
  public static final TwoWayMapper<WOrderDto, WOrder> W = Telescope.mapper(WOrderDto.class, WOrder.class);

  @Bridge
  public static final TwoWayMapper<ZOrderDto, ZOrder> Z = Telescope.mapper(ZOrderDto.class, ZOrder.class);

  @Bridge
  public static final TwoWayMapper<GLineBoxDto, GLineBox> G = Telescope.mapper(GLineBoxDto.class, GLineBox.class);

  @Bridge
  public static final TwoWayMapper<ATaggedDto, ATagged> A = Telescope.mapper(ATaggedDto.class, ATagged.class);

  @Bridge
  public static final TwoWayMapper<ATagged, ATaggedDto> A_BACK = Telescope.mapper(ATagged.class, ATaggedDto.class);
}
