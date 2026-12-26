package com.lumora.shop.model;

/** Payment state of an ORDER (not of a single attempt). Legacy orders created before payments existed have null. */
public enum PaymentStatus {
    PENDING,    // order placed, waiting for payment (auto-cancelled when the window closes)
    PAID,
    REFUNDED,   // paid, then cancelled: money returned
    VOIDED      // never paid, then cancelled
}
