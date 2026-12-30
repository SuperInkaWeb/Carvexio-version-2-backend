package com.saas.automotriz.request;

import lombok.Data;

/** Crear o editar un almacen (E3-06). */
@Data
public class WarehouseRequest {
    private String name;
    private String address;
}
