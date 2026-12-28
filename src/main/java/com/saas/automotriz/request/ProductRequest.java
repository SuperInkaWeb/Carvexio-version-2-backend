package com.saas.automotriz.request;

import lombok.Data;

@Data
public class ProductRequest {
    private String name;
    private String description;
    private Double price;
    private Integer stock;
    private Integer minStock;
    private Integer maxStock;
    private String category;
    private String brand;
    private String supplier;
    private String sku;
    private String barcode;
    private Boolean igv;
    private Boolean deliveryAvailable;
    // E3-08: activa o desactiva el control por lotes; si es null no se toca
    private Boolean trackLots;
    private Long localId;
    // E3-02: si viene (aunque sea vacia) reemplaza la lista de compatibilidades; si es null no se toca
    private java.util.List<com.saas.automotriz.dto.CompatibilityDTO> compatibilities;
}
