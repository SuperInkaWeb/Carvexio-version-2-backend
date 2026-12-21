package com.saas.automotriz.dto;

import lombok.Data;

@Data
public class ProductDTO {
    private Long id;
    private String name;
    private String description;
    private Double price;
    private Integer stock;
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
    private Long localId;
    private java.util.List<CompatibilityDTO> compatibilities = new java.util.ArrayList<>();

}
