package com.saas.automotriz.request;

import com.saas.automotriz.model.InventoryMovementType;
import lombok.Data;
import java.math.BigDecimal;

@Data
public class InventoryMovementRequest {
    private InventoryMovementType type;
    /** ENTRADA/SALIDA: unidades a sumar o restar (mayor que 0). AJUSTE: el stock real que debe quedar (0 o mas). */
    private Integer quantity;
    /** Obligatoria en los ajustes. */
    private String note;
    /** Solo en una ENTRADA, opcional (E3-07): lo que costo cada unidad. Alimenta el costo promedio del producto. */
    private BigDecimal unitCost;
}
