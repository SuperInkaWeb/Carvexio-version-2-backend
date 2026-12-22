package com.saas.automotriz.dto;

import lombok.Data;

/** Un almacen con un resumen de lo que guarda. */
@Data
public class WarehouseDTO {
    private Long id;
    private String name;
    private String address;
    private boolean main;
    private boolean active;
    /** Unidades en total dentro del almacen. */
    private long units;
    /** Productos distintos con unidades en el almacen. */
    private long productCount;
}
