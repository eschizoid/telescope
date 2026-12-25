package io.github.eschizoid.telescope.shop;

import org.mapstruct.Mapper;
import org.mapstruct.ValueMapping;

/** The migration guide's MapStruct mapper of a status, which OrderMappers.STATUS replaces. */
@Mapper(componentModel = "spring")
interface StatusMapper {
  @ValueMapping(source = "ARCHIVED", target = "CLOSED")
  @ValueMapping(source = "DELETED", target = "CLOSED")
  StatusView toView(Status status);
}
