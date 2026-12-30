package com.saas.automotriz.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * Reporte de valorizacion del inventario (E3-07): cuanto vale lo que hay guardado, a costo promedio
 * ponderado. Los productos sin costo se listan aparte y no suman al total.
 */
@Data
public class ValuationReportDTO {

    @Data
    public static class Item {
        private Long productId;
        private String productName;
        private String sku;
        private Integer quantity;
        /** Null si el producto todavia no tiene costo. */
        private BigDecimal unitCost;
        /** cantidad x costo; null si no tiene costo. */
        private BigDecimal value;
    }

    private String method;
    /** Null cuando el reporte es de todos los almacenes. */
    private Long warehouseId;
    private String warehouseName;
    private BigDecimal totalValue;
    /** Unidades de los productos que si tienen costo. */
    private long valuedUnits;
    private int valuedProducts;
    private int productsWithoutCost;
    private List<Item> items;
}
