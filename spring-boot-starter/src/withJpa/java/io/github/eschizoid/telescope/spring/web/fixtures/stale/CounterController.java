package io.github.eschizoid.telescope.spring.web.fixtures.stale;

import static io.github.eschizoid.telescope.Telescope.apply;

import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.jpa.edits.StaleEditException;
import jakarta.persistence.OptimisticLockException;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * PATCHes a counter held at version 4, as a handler PATCHes the entity it loaded, refusing a change
 * made against another version, and raises an optimistic-locking failure of its own, as a flush
 * past that check would.
 */
@RestController
public class CounterController {

  static final Updater<CounterChanges, Counter> CHANGES = apply(CounterChanges.class)
    .to(Counter.class)
    .ignoring(CounterChanges::version);

  static final Updater<CounterCount, Counter> COUNT = apply(CounterCount.class)
    .to(Counter.class)
    .matching(Counter::getId);

  public CounterController() {}

  /** Updates the counter with what the body sends, which names the counter by its identifier. */
  @PatchMapping("/counters/1/count")
  public Counter count(@RequestBody final CounterCount count) {
    return COUNT.update(new Counter(1L, 4L, 0), count);
  }

  /** Refuses a change made against a version the counter no longer holds, as a service does. */
  @PostMapping("/counters/1/at/{version}")
  public Counter at(@PathVariable final long version) {
    final var counter = new Counter(1L, 4L, 0);
    if (counter.getVersion() != version) throw new StaleEditException(counter, counter.getVersion(), version);
    return counter;
  }

  @PatchMapping("/counters/1")
  public Counter change(@RequestBody final CounterChanges changes) {
    final var counter = new Counter(1L, 4L, 0);
    if (changes.version() != null && !changes.version().equals(counter.getVersion())) {
      throw new StaleEditException(counter, counter.getVersion(), changes.version());
    }
    return CHANGES.update(counter, changes);
  }

  /**
   * The same PATCH through a layer that wraps what it throws, as persistence exception translation
   * wraps a persistence exception in one of its own.
   */
  @PatchMapping("/counters/1/translated")
  public Counter translated(@RequestBody final CounterChanges changes) {
    try {
      return change(changes);
    } catch (final RuntimeException failed) {
      throw new IllegalStateException("translated", failed);
    }
  }

  @PostMapping("/counters/1/flush")
  public Counter flush() {
    throw new OptimisticLockException("Row was updated or deleted by another transaction");
  }
}
