package io.github.eschizoid.telescope.shop;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/** The guide's mapper of a page inside an object, each order by the receipt's mapper. */
interface SearchMappers {
  Mapper<OrderSearch, ReceiptSearch> SEARCH = map(OrderSearch.class)
    .to(ReceiptSearch.class)
    .set(ReceiptSearch::results)
    .from(OrderSearch::results, OrderMappers.RECEIPT);
}
