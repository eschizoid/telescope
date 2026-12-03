package io.github.eschizoid.telescope.spring.web.fixtures.stale;

import static io.github.eschizoid.telescope.Telescope.edits;

import io.github.eschizoid.telescope.conversion.EditMapper;
import jakarta.persistence.OptimisticLockException;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * PATCHes a counter held at version 4, as a handler PATCHes the entity it loaded, and raises an
 * optimistic-locking failure of its own, as a flush past the version check would.
 */
@RestController
public class CounterController {

  static final EditMapper<CounterChanges, Counter> EDITS = edits(CounterChanges.class, Counter.class);

  public CounterController() {}

  @PatchMapping("/counters/1")
  public Counter change(@RequestBody final CounterChanges changes) {
    return EDITS.patchInto(new Counter(1L, 4L, 0), changes);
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
