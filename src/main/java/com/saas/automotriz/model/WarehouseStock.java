package com.saas.automotriz.model;

import jakarta.persistence.*;
import lombok.Data;

/**
 * Cuantas unidades de un producto hay en un almacen (E3-06).
 * Regla: la suma de todos los almacenes de un producto es igual a su stock total ({@code Product.stock}).
 */
@Data
@Entity
@Table(
    name = "warehouse_stocks",
    uniqueConstraints = @UniqueConstraint(name = "uk_warehouse_stock", columnNames = {"warehouse_id", "product_id"}),
    indexes = @Index(name = "idx_warehouse_stock_product", columnList = "product_id")
)
public class WarehouseStock {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "warehouse_id", nullable = false)
    private Warehouse warehouse;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Column(nullable = false)
    private Integer quantity = 0;
}
