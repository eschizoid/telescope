package io.github.eschizoid.telescope.demo.nativeimage;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.demo.api.ItemsV2;
import io.github.eschizoid.telescope.demo.api.NewLine;
import io.github.eschizoid.telescope.demo.api.NewLineV2;
import io.github.eschizoid.telescope.demo.api.PlaceOrder;
import io.github.eschizoid.telescope.demo.api.PlaceOrderV2;
import java.util.List;

// spotless:off
/**
 * The way back from {@code RequestMappers.V2}: the version 2 request rebuilt from the request the
 * service places orders from, each renamed field and item named back.
 */
public interface VersionTwoMappers {
  Mapper<PlaceOrder, PlaceOrderV2> REQUEST = map(PlaceOrder.class).to(PlaceOrderV2.class)
    .set(PlaceOrderV2::buyerEmail).from(PlaceOrder::customerEmail)
    .set(PlaceOrderV2::coupon).from(PlaceOrder::discountCode)
    .set(PlaceOrderV2::items).from(PlaceOrder::lines, VersionTwoMappers::items);

  /** The version 2 items of {@code lines}. */
  static List<NewLineV2> items(final List<NewLine> lines) {
    return lines.stream().map(ItemsV2::backward).toList();
  }
}
// spotless:on
