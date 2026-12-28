package com.saas.automotriz.dto;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** Un lote para mostrar (E3-08). No incluye el costo: es informacion solo del administrador. */
@Data
public class ProductLotDTO {
    private Long id;
    private Long productId;
    private String productName;
    private String sku;
    private String lotCode;
    private LocalDateTime receivedAt;
    private LocalDate expiryDate;
    private Integer initialQuantity;
    private Integer remainingQuantity;
    /** VENCIDO, POR_VENCER (vence en 30 dias o menos), VIGENTE o SIN_VENCIMIENTO. */
    private String status;
    /** Dias que faltan para vencer (negativo si ya vencio). Vacio si el lote no vence. */
    private Long daysToExpiry;
}
