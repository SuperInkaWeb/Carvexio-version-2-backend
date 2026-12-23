package com.saas.automotriz.dto;

import lombok.Data;

@Data
public class CompatibilityDTO {
    private String make;
    private String model;
    private Integer yearFrom;
    private Integer yearTo;
}
