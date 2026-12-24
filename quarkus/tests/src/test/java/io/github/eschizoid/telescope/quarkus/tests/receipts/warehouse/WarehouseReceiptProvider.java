package io.github.eschizoid.telescope.quarkus.tests.receipts.warehouse;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.quarkus.tests.receipts.Receipt;
import io.github.eschizoid.telescope.quarkus.tests.receipts.Sale;

/** Stands for the provider a warehouse module compiled apart would write for its receipt field. */
public final class WarehouseReceiptProvider implements BridgeProvider {

  public WarehouseReceiptProvider() {}

  @Override
  public Class<?> sourceType() {
    return Sale.class;
  }

  @Override
  public Class<?> targetType() {
    return Receipt.class;
  }

  @Override
  public Object bridge() {
    return null;
  }

  @Override
  public Class<?> declaringType() {
    return WarehouseMappers.class;
  }

  @Override
  public String fieldName() {
    return "RECEIPT";
  }

  @Override
  public boolean chain() {
    return true;
  }

  @Override
  public Class<?> fieldType() {
    return ForwardMapper.class;
  }

  @Override
  public Object field() {
    return WarehouseMappers.RECEIPT;
  }
}
