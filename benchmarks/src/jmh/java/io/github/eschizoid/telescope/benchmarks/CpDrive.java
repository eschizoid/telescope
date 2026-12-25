package io.github.eschizoid.telescope.benchmarks;

import io.github.eschizoid.telescope.conversion.Mapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.metamodel.Metamodel;
import java.lang.reflect.Proxy;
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
    if (mode.equals("generated")) CodePaths.generated(CpMappers.RECEIPT.explain());
    if (mode.equals("runtime")) CodePaths.runtime(CpMappers.Runtime.RECEIPT.explain());
  }

  /**
   * Whether the parcel chain of {@code mode}, {@code generated} or {@code runtime}, makes its
   * warehouse a reference, which only a mapper that knows telescope-jpa's policy does: such a
   * mapper takes the {@link EntityManager} it makes references through, and any other refuses one,
   * or, on the runtime path, is refused when it is built on first use, since nothing turns a {@code
   * Long} into a warehouse.
   */
  public static boolean makesReferences(final String mode) {
    final Mapper<CpParcelForm, CpParcel> mapper = mode.equals("generated")
      ? CpParcelMappers.PARCEL
      : CpParcelMappers.Runtime.PARCEL;
    final var metamodel = Proxy.newProxyInstance(
      Metamodel.class.getClassLoader(),
      new Class<?>[] { Metamodel.class },
      (proxy, method, arguments) -> null
    );
    final var manager = (EntityManager) Proxy.newProxyInstance(
      EntityManager.class.getClassLoader(),
      new Class<?>[] { EntityManager.class },
      (proxy, method, arguments) -> method.getName().equals("getMetamodel") ? metamodel : null
    );
    try {
      mapper.with(manager);
      return true;
    } catch (final IllegalArgumentException takesNone) {
      return false;
    } catch (final IllegalStateException refusedWhenBuilt) {
      if (mode.equals("generated")) throw refusedWhenBuilt;
      return false;
    }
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
