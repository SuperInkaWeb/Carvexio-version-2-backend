package com.saas.automotriz.model;

import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import org.hibernate.annotations.CreationTimestamp;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Un lote de un producto (E3-08): unidades que llegaron juntas, con su fecha de vencimiento (opcional).
 * Regla: para un producto que controla lotes, la suma de {@code remainingQuantity} de sus lotes es igual
 * a su stock total ({@code Product.stock}).
 */
@Data
@Entity
@Table(
    name = "product_lots",
    uniqueConstraints = @UniqueConstraint(name = "uk_product_lot", columnNames = {"product_id", "lot_code"}),
    indexes = {
        @Index(name = "idx_lot_product", columnList = "product_id"),
        @Index(name = "idx_lot_business_expiry", columnList = "business_id, expiry_date")
    }
)
public class ProductLot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "business_id", nullable = false)
    private Business business;

    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    /** Codigo del lote, en mayusculas. "SIN-LOTE" agrupa el stock que llego sin indicar lote. */
    @Column(nullable = false, length = 64)
    private String lotCode;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime receivedAt;

    /** Ultimo dia en que el lote se puede vender. Vacio = no vence. */
    private LocalDate expiryDate;

    @Column(nullable = false)
    private Integer initialQuantity;

    @Column(nullable = false)
    private Integer remainingQuantity;

    /** Dato interno de costos (solo administrador): no se expone en las respuestas de lotes. */
    @Column(precision = 14, scale = 4)
    private BigDecimal unitCost;
}
