package com.saas.automotriz.model;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * Un conteo fisico de inventario (E3-05): se abre, se anota lo contado producto por producto
 * y, al aplicarlo, las diferencias quedan como ajustes en el Kardex.
 */
@Data
@Entity
@Table(
    name = "stock_counts",
    indexes = @Index(name = "idx_stock_count_business", columnList = "business_id, created_at")
)
public class StockCount {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "business_id", nullable = false)
    private Business business;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private StockCountStatus status = StockCountStatus.OPEN;

    @Column(length = 255)
    private String note;

    // Datos simples (no FK) para que el historial sobreviva si se borra el usuario.
    private Long createdById;

    @Column(length = 255)
    private String createdByEmail;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    private Long appliedById;

    @Column(length = 255)
    private String appliedByEmail;

    private LocalDateTime appliedAt;
}
