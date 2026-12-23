package com.saas.automotriz.model;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.Data;

/**
 * E3-02: vehiculo con el que es compatible un producto.
 * make = marca, model = modelo (null = todos los modelos de la marca),
 * yearFrom / yearTo = rango de anos (null = sin limite por ese lado).
 */
@Data
@Embeddable
public class ProductCompatibility {

    @Column(name = "make", nullable = false, length = 60)
    private String make;

    @Column(name = "model", length = 60)
    private String model;

    @Column(name = "year_from")
    private Integer yearFrom;

    @Column(name = "year_to")
    private Integer yearTo;
}
