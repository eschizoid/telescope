package io.github.eschizoid.telescope.codegen.lombok.shop;

sealed interface Payment permits Card, PayPal {}
