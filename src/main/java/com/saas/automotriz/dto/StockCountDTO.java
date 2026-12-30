package com.saas.automotriz.dto;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/** Un conteo fisico con su resumen y, en el detalle, sus lineas. */
@Data
public class StockCountDTO {
    private Long id;
    private String status;
    private String note;
    private String createdByEmail;
    private LocalDateTime createdAt;
    private String appliedByEmail;
    private LocalDateTime appliedAt;
    /** Productos contados. */
    private int lineCount;
    /** De esos, cuantos tienen diferencia con el sistema. */
    private int differenceCount;
    /** Solo en el detalle de un conteo. */
    private List<StockCountLineDTO> lines;
}
