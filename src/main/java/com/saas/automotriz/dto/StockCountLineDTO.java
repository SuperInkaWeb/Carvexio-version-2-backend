package com.saas.automotriz.dto;

import lombok.Data;

/** Una linea de un conteo: lo que decia el sistema, lo contado y la diferencia (contado - sistema). */
@Data
public class StockCountLineDTO {
    private Long productId;
    private String productName;
    private String sku;
    private Integer systemStock;
    private Integer countedStock;
    private Integer difference;
}
