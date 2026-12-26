package io.github.eschizoid.telescope.demo.spring.substrate;


/**
 * How a till purchase was paid, as records. {@code @Bridge} on the sealed root generates {@code
 * TenderBridge.BRIDGE}, which dispatches each case to the bridge its own {@code @Bridge} generates.
 */
public sealed interface Tender permits CardTender, CashTender {}
