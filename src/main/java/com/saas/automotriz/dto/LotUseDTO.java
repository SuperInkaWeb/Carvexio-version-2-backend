package com.saas.automotriz.dto;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Trazabilidad (E3-08): un renglon que une un movimiento del Kardex con un lote.
 * {@code quantity} es firmado: positivo = entro al lote, negativo = salio del lote.
 */
@Data
public class LotUseDTO {
    private Long movementId;
    private String movementType;
    private String reference;
    private LocalDateTime movementAt;
    private Long lotId;
    private String lotCode;
    private LocalDate expiryDate;
    private Integer quantity;
}
