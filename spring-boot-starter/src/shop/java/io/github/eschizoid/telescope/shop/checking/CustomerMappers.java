package io.github.eschizoid.telescope.shop.checking;

import static io.github.eschizoid.telescope.Telescope.mapStrict;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.time.LocalDate;

/** The mapper of the file of customers. */
public interface CustomerMappers {
  Mapper<CustomerRow, Customer> CUSTOMER = mapStrict(CustomerRow.class)
    .to(Customer.class)
    .set(Customer::birthDate)
    .from(CustomerRow::birthDate, LocalDate::parse);
}
