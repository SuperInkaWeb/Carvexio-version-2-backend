package com.saas.automotriz.model;

/** Estado de un conteo fisico (E3-05): abierto mientras se cuenta; despues aplicado o cancelado. */
public enum StockCountStatus {
    OPEN,
    APPLIED,
    CANCELLED
}
