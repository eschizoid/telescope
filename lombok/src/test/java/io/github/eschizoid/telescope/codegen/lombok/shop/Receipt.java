package io.github.eschizoid.telescope.codegen.lombok.shop;

import java.math.BigDecimal;

record Receipt(String number, String customerName, BigDecimal total, PaymentShown payment) {}
