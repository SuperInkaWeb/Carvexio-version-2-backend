package com.saas.automotriz.dto;

import lombok.Data;

import java.time.LocalDateTime;

/** Un traslado entre almacenes. */
@Data
public class StockTransferDTO {
    private Long id;
    private Long productId;
    private String productName;
    private String sku;
    private Long fromWarehouseId;
    private String fromWarehouseName;
    private Long toWarehouseId;
    private String toWarehouseName;
    private Integer quantity;
    private String note;
    private String createdByEmail;
    private LocalDateTime createdAt;
}
