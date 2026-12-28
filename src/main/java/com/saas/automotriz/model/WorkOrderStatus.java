package com.saas.automotriz.model;

/**
 * Estado del ciclo de vida de una orden de trabajo (E6).
 *
 * <p>E6-01 solo contempla la recepción del vehículo ({@code RECIBIDO}). Los estados posteriores
 * (diagnóstico, en proceso, entregado, etc.) se agregan en E6-02/E6-03, cuando el consumo de
 * repuestos se integre con el Kardex de inventario.
 */
public enum WorkOrderStatus {
    RECIBIDO // vehículo recibido en taller
}
