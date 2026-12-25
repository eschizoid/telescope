package io.github.eschizoid.telescope.demo.spring;

import io.github.eschizoid.telescope.demo.api.OrderRow;
import io.github.eschizoid.telescope.demo.order.OrderMappers;
import io.github.eschizoid.telescope.demo.order.OrderStatus;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.data.web.PageableDefault;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The back office's dashboard: one page of the orders in a status, newest first, one {@link
 * OrderRow} each, read through the repository alone.
 */
@RestController
class DashboardController {

  private final OrderRepository orders;

  DashboardController(final OrderRepository orders) {
    this.orders = orders;
  }

  /**
   * One page of the orders in a status, with their customers. The status is named in any case, and
   * a missing or unknown one is a 400 that lists the statuses there are. A row carries its tags
   * only when the client asks for them with {@code expand=tags}, which loads them for the whole
   * page in one more query; without it each row's tags are null.
   */
  @GetMapping("/orders/dashboard")
  @Transactional(readOnly = true)
  public Page<OrderRow> dashboard(
    @RequestParam(required = false) final String status,
    @PageableDefault(size = 20, sort = { "placedOn", "number" }, direction = Direction.DESC) final Pageable pageable,
    @RequestParam(defaultValue = "") final Set<String> expand
  ) {
    final var withTags = expand.contains("tags");
    final var page = orders.findByStatus(OrderStatus.named(status), pageable);
    if (withTags && page.hasContent()) orders.loadTags(page.getContent());
    return page.map(order -> withTags ? OrderMappers.ROW.map(order) : OrderMappers.ROW.map(order).withoutTags());
  }
}
