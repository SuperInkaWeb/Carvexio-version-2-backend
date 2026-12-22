package com.saas.automotriz.request;

import lombok.Data;

import java.math.BigDecimal;

/** Fijar a mano el costo unitario de un producto (E3-07). Vacio (null) lo deja "sin costo". */
@Data
public class ProductCostRequest {
    private BigDecimal unitCost;
}
