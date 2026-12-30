package com.saas.automotriz.request;

import lombok.Data;

/** Trasladar unidades de un producto de un almacen a otro (E3-06). */
@Data
public class StockTransferRequest {
    private Long productId;
    private Long fromWarehouseId;
    private Long toWarehouseId;
    private Integer quantity;
    private String note;
}
