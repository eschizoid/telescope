package io.github.eschizoid.telescope.quarkus.tests.unindexed;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.Bin;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.BinView;
import io.quarkus.arc.All;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;

/** A bean asking for every mapper of a type a module of its own declares, as a list. */
@Singleton
public class ListBins {

  @Inject
  @All
  public List<Mapper<Bin, BinView>> bins;
}
