package com.saas.automotriz.dto;

import lombok.Data;

@Data
public class ProductDTO {
    private Long id;
    private String name;
    private String description;
    private Double price;
    private Integer stock;
    private Integer minStock;
    private Integer maxStock;
    // E3-03: true si el stock esta en el minimo o por debajo (solo si hay minimo definido)
    private Boolean lowStock;
    // E3-03: unidades sugeridas para llegar al maximo (solo si hay maximo y el stock esta por debajo)
    private Integer reorderQuantity;
    private String category;
    private String brand;
    private String photoUrl;
    private Long businessId;
    private String businessName;
    private String supplier;
    private String sku;
    private String barcode;
    private Boolean igv;
    private Boolean deliveryAvailable;
    // E3-08: true si el producto controla lotes y vencimientos
    private Boolean trackLots;
    private Long localId;
    private java.util.List<CompatibilityDTO> compatibilities = new java.util.ArrayList<>();

}
