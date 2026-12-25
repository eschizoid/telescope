package io.github.eschizoid.telescope.quarkus.tests.unindexed;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.Bin;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.BinView;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;

/** A bean whose startup observer asks for a mapper a module of its own declares. */
@Singleton
public class ObserverBins {

  public static volatile Object seen;

  void on(@Observes final StartupEvent event, final Mapper<Bin, BinView> bins) {
    seen = bins;
  }
}
