package com.saas.automotriz.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class InventoryMovementDTO {
    private Long id;
    private Long productId;
    private String productName;
    private String sku;
    private String type;
    private Integer delta;
    private Integer stockBefore;
    private Integer stockAfter;
    private String note;
    private String reference;
    private String createdByEmail;
    private LocalDateTime createdAt;
}
