package io.github.eschizoid.telescope.shop.checking;

/** A row of the file of customers, every cell as text. */
public record CustomerRow(String number, String name, String country, String birthDate, String creditLimit) {}
