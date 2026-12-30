package com.saas.automotriz.model;

import jakarta.persistence.*;
import lombok.Data;

/**
 * Lo contado de un producto dentro de un conteo (E3-05). {@code systemStock} es el stock que tenia
 * el sistema al momento de contar; la diferencia es {@code countedStock - systemStock}.
 */
@Data
@Entity
@Table(
    name = "stock_count_lines",
    uniqueConstraints = @UniqueConstraint(name = "uk_stock_count_line", columnNames = {"stock_count_id", "product_id"}),
    indexes = @Index(name = "idx_stock_count_line_count", columnList = "stock_count_id")
)
public class StockCountLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "stock_count_id", nullable = false)
    private StockCount stockCount;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Column(nullable = false)
    private Integer systemStock;

    @Column(nullable = false)
    private Integer countedStock;
}
