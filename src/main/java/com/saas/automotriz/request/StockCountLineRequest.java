package com.saas.automotriz.request;

import lombok.Data;

/** Anotar lo contado de un producto dentro de un conteo (E3-05). */
@Data
public class StockCountLineRequest {
    private Long productId;
    private Integer countedStock;
}
