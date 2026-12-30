package com.saas.automotriz.request;

import lombok.Data;

/** Abrir un conteo fisico (E3-05). La nota es opcional, por ejemplo "Conteo de fin de mes". */
@Data
public class StockCountRequest {
    private String note;
}
