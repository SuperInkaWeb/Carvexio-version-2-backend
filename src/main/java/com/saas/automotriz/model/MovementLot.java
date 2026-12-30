package com.saas.automotriz.model;

import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

/**
 * Trazabilidad (E3-08): de que lote entraron o salieron las unidades de un movimiento del Kardex.
 * {@code quantity} es firmado: positivo = entro al lote, negativo = salio del lote.
 */
@Data
@Entity
@Table(
    name = "inventory_movement_lots",
    indexes = {
        @Index(name = "idx_mov_lot_movement", columnList = "movement_id"),
        @Index(name = "idx_mov_lot_lot", columnList = "lot_id")
    }
)
public class MovementLot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "movement_id", nullable = false)
    private InventoryMovement movement;

    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "lot_id", nullable = false)
    private ProductLot lot;

    @Column(nullable = false)
    private Integer quantity;
}
