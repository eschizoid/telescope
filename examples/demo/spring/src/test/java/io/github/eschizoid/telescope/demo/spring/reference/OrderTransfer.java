package io.github.eschizoid.telescope.demo.spring.reference;

/**
 * An order handed to another customer, named by the customer's identifier under the association's
 * name.
 */
public record OrderTransfer(Long customer) {}
