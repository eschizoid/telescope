package io.github.eschizoid.telescope.sealedroots;

import static io.github.eschizoid.telescope.Telescope.mapper;
import static io.github.eschizoid.telescope.mapping.Mapping.to;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.TwoWayMapper;

public record SbText(String body, int size) implements SbNote {
  @Bridge
  public static final TwoWayMapper<SbText, SbTextDto> DTO = mapper(
    SbText.class,
    SbTextDto.class,
    to(SbText::body, SbTextDto::text)
  );
}
