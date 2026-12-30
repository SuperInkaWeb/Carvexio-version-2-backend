package com.saas.automotriz.dto;

import lombok.Data;

/** Cuantas unidades de un producto hay en un almacen. */
@Data
public class WarehouseStockDTO {
    private Long productId;
    private String productName;
    private String sku;
    private Integer quantity;
}
