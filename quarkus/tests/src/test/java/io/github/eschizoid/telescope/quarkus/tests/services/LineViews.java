package io.github.eschizoid.telescope.quarkus.tests.services;

import io.github.eschizoid.telescope.annotations.TelescopeMapper;

/** A generated mapper bean over the pair a field calling a service declares. */
@TelescopeMapper(from = Line.class, to = LineView.class)
public interface LineViews {
  LineView map(Line line);
}
