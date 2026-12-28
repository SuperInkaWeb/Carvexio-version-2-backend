package com.saas.automotriz.dto;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * Representación de salida de una orden de trabajo. No expone entidades internas (§6):
 * solo los datos que el cliente de la API necesita.
 */
@Data
public class WorkOrderDTO {
    private Long id;
    private Long businessId;
    private String businessName;
    private Long localId;
    private Long clientId;
    private String clientName;
    private VehicleDTO vehicle;
    private LocalDateTime receptionDate;
    private Integer mileageAtReception;
    private String reportedIssue;
    private String notes;
    private String status;
    private LocalDateTime createdAt;
}
