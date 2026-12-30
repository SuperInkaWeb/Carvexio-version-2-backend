package com.saas.automotriz.model;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * Un almacen (deposito de stock) de una empresa (E3-06). Cada empresa tiene uno principal;
 * las ventas, entradas y conteos afectan al principal y los traslados mueven stock entre almacenes.
 */
@Data
@Entity
@Table(
    name = "warehouses",
    uniqueConstraints = @UniqueConstraint(name = "uk_warehouse_name", columnNames = {"business_id", "name"})
)
public class Warehouse {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "business_id", nullable = false)
    private Business business;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(length = 255)
    private String address;

    @Column(name = "is_main", nullable = false)
    private Boolean main = false;

    @Column(nullable = false)
    private Boolean active = true;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;
}
