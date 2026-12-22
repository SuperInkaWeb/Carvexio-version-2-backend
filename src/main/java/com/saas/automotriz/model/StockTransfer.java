package com.saas.automotriz.model;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/** Un traslado de unidades de un producto entre dos almacenes de la misma empresa (E3-06). */
@Data
@Entity
@Table(
    name = "stock_transfers",
    indexes = {
        @Index(name = "idx_stock_transfer_business", columnList = "business_id, created_at"),
        @Index(name = "idx_stock_transfer_product", columnList = "product_id, created_at")
    }
)
public class StockTransfer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "business_id", nullable = false)
    private Business business;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "from_warehouse_id", nullable = false)
    private Warehouse fromWarehouse;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "to_warehouse_id", nullable = false)
    private Warehouse toWarehouse;

    @Column(nullable = false)
    private Integer quantity;

    @Column(length = 255)
    private String note;

    // Datos simples (no FK) para que el historial sobreviva si se borra el usuario.
    private Long createdById;

    @Column(length = 255)
    private String createdByEmail;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;
}
