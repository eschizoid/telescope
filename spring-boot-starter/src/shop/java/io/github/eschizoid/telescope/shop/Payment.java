package io.github.eschizoid.telescope.shop;

/** How an order is paid. */
sealed interface Payment permits Card, PayPal {}
