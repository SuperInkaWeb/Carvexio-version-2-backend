package com.saas.automotriz.model;

/** Tipo de movimiento del Kardex (E3-04). */
public enum InventoryMovementType {
    /** Suma unidades al stock (compra, reposicion, stock inicial). */
    ENTRADA,
    /** Resta unidades al stock (venta, merma, consumo). */
    SALIDA,
    /** Corrige el stock a un valor real (conteo, error de carga). */
    AJUSTE
}
