package io.github.eschizoid.telescope.shop.checking;

import java.math.BigDecimal;
import java.time.LocalDate;

/** A customer, as the shop keeps one. */
public record Customer(String number, String name, Country country, LocalDate birthDate, BigDecimal creditLimit) {}
