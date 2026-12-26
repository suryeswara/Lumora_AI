package com.lumora.shop.model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@Entity(name = "orders")
@Data
@AllArgsConstructor
@NoArgsConstructor
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true)
    private String orderId;
    private String customerName;
    private String email;
    @Enumerated(EnumType.STRING)
    private OrderStatus status;
    private LocalDate orderDate;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL)
    private List<OrderItem> items;

    // Owner of the order (null for orders created before authentication existed)
    @ManyToOne(fetch = FetchType.LAZY)
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private AppUser user;

    // Delivery details, copied from the checkout form. Later profile edits never change an existing order.
    private String shippingPhone;
    private String shippingLine1;
    private String shippingLine2;
    private String shippingCity;
    private String shippingState;
    private String shippingPincode;

    // Set by an admin once the delivery date is confirmed with the courier
    private LocalDate expectedDeliveryDate;

    // Payment (null for legacy orders created before payments existed)
    @Enumerated(EnumType.STRING)
    private PaymentStatus paymentStatus;
    @Enumerated(EnumType.STRING)
    private PaymentMethod paymentMethod;
    private String paymentReference;     // gateway transaction id
    private Instant createdAt;
    private Instant paymentDeadline;     // unpaid orders are cancelled after this moment
    private Instant paidAt;
}
