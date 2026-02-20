package com.example.demo.entity;

import jakarta.persistence.*;
import lombok.*;

/**
 * OrderItem — the "Many" side of Many-to-One with Order
 * Many OrderItems → One Order
 */
@Entity
@Table(name = "order_items")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class OrderItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String productName;

    @Column(nullable = false)
    private Integer quantity;

    @Column(nullable = false)
    private Double unitPrice;

    @Column(nullable = false)
    private Double subtotal;

    /**
     * Many OrderItems → One Order
     * @JoinColumn creates FK column "order_id" in order_items table
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;
}
