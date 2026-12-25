package io.github.eschizoid.telescope.shop;

/** The email a customer gets when the order leaves. */
record ShippingEmail(
  String number,
  Receipt receipt,
  String shippedOn,
  String carrier,
  String tracking,
  String parcels,
  String postage,
  String note,
  String sender
) {}
