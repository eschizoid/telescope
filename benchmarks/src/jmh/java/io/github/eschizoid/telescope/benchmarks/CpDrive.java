package io.github.eschizoid.telescope.benchmarks;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * One mapping of an order into its receipt that {@link ChainPolicyBenchmark} measures, loaded by
 * the class loader the benchmark builds for it, so the {@code ContainerCopy} it reaches takes that
 * loader's policy. {@code generated} and {@code runtime} map through {@link CpMappers#RECEIPT} and
 * {@link CpMappers.Runtime#RECEIPT}; {@code hand} builds the same receipt by hand, reaching no
 * telescope code.
 */
public final class CpDrive implements Supplier<Object> {

  private final String mode;
  private final CpOrder order;

  public CpDrive(final String mode) {
    this.mode = mode;
    final var lines = new ArrayList<CpLine>();
    for (var i = 0; i < 3; i++) lines.add(new CpLine("sku-" + i, i));
    order = new CpOrder("SO-1", new CpCustomer("Ada Lovelace"), List.copyOf(lines));
  }

  @Override
  public Object get() {
    return switch (mode) {
      case "generated" -> CpMappers.RECEIPT.map(order);
      case "runtime" -> CpMappers.Runtime.RECEIPT.map(order);
      case "hand" -> {
        final var views = new ArrayList<CpLineView>(order.lines().size());
        for (final var line : order.lines()) views.add(new CpLineView(line.sku(), line.quantity()));
        final var customer = order.customer();
        yield new CpReceipt(order.number(), customer == null ? null : customer.name(), views);
      }
      default -> throw new IllegalArgumentException(mode);
    };
  }
}
