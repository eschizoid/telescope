package io.github.eschizoid.telescope.consumer;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** The orders the entity guide's resource reads and saves. */
public interface OrderRepository extends JpaRepository<Order, Long> {
  Optional<Order> findByNumber(String number);
}
