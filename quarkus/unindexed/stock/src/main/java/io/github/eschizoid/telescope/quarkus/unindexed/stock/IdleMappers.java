package io.github.eschizoid.telescope.quarkus.unindexed.stock;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/** A mapper asking a bean no application declares, which no application injects. */
public interface IdleMappers {
  Mapper<Idle, IdleView> IDLE = map(Idle.class).to(IdleView.class).set(IdleView::note).fromService(Absent::note);
}
