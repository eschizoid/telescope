package io.github.eschizoid.telescope.benchmarks;

import org.mapstruct.InheritInverseConfiguration;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.factory.Mappers;

/** MapStruct's mapper for {@link FormatBenchmark}'s pair, by its own format attributes. */
@Mapper
public interface FmtMapStruct {
  FmtMapStruct INSTANCE = Mappers.getMapper(FmtMapStruct.class);

  @Mapping(target = "shipDate", dateFormat = FmtMappers.DATE_PATTERN)
  @Mapping(target = "total", numberFormat = FmtMappers.AMOUNT_PATTERN)
  FmtOrderDto toDto(FmtOrder source);

  @InheritInverseConfiguration
  FmtOrder fromDto(FmtOrderDto source);
}
