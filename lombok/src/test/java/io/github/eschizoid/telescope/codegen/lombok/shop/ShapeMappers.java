package io.github.eschizoid.telescope.codegen.lombok.shop;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * Chains over a class only {@code @Getter} and {@code @Setter} write, and a class reaching itself.
 */
interface ShapeMappers {
  Mapper<Label, LabelRow> LABEL = map(Label.class).to(LabelRow.class);

  Mapper<Part, PartRow> PART = map(Part.class).to(PartRow.class);
}
