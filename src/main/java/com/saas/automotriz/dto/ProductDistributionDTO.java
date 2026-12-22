package com.saas.automotriz.dto;

import lombok.Data;

import java.util.List;

/** Como esta repartido el stock de un producto entre los almacenes (la suma es el stock total). */
@Data
public class ProductDistributionDTO {

    @Data
    public static class Entry {
        private Long warehouseId;
        private String warehouseName;
        private boolean main;
        private Integer quantity;
    }

    private Long productId;
    private String productName;
    private Integer totalStock;
    private List<Entry> warehouses;
}
