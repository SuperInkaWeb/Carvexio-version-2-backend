package com.saas.automotriz.model;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;
import java.math.BigDecimal;

/**
 * Una linea del Kardex (E3-04): cada vez que cambia el stock de un producto se guarda
 * cuanto cambio ({@code delta}) y el stock antes y despues, de modo que el historial siempre cuadra:
 * {@code stockAfter == stockBefore + delta}.
 */
@Data
@Entity
@Table(
    name = "inventory_movements",
    indexes = {
        @Index(name = "idx_inv_mov_product", columnList = "product_id, created_at"),
        @Index(name = "idx_inv_mov_business", columnList = "business_id, created_at")
    }
)
public class InventoryMovement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "business_id", nullable = false)
    private Business business;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private InventoryMovementType type;

    /** Cambio firmado: positivo suma, negativo resta. */
    @Column(nullable = false)
    private Integer delta;

    @Column(nullable = false)
    private Integer stockBefore;

    @Column(nullable = false)
    private Integer stockAfter;

    @Column(length = 255)
    private String note;

    /** Origen del movimiento, por ejemplo "Pedido #12". */
    @Column(length = 100)
    private String reference;

    /** E3-07: costo unitario con el que entro (solo en una ENTRADA con costo indicado). */
    @Column(precision = 14, scale = 4)
    private BigDecimal unitCost;

    // Se guardan como datos simples (no FK) para que el historial sobreviva si se borra el usuario.
    private Long createdById;

    @Column(length = 255)
    private String createdByEmail;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;
}
