package io.github.eschizoid.telescope.codegen.lombok.shop;

/** What a receipt shows of a payment: never a card's token. */
sealed interface PaymentShown permits CardShown, PayPalShown {}
