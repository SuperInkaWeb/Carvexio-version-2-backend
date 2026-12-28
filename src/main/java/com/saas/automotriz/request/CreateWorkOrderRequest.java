package com.saas.automotriz.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Datos de entrada para registrar la recepción de un vehículo (E6-01).
 * La validación declarativa (Bean Validation) rechaza la petición antes de llegar a la lógica (§4).
 */
@Data
public class CreateWorkOrderRequest {

    @NotNull(message = "El cliente es obligatorio")
    private Long clientId;

    @NotNull(message = "El vehículo es obligatorio")
    private Long vehicleId;

    /** Sucursal de recepción; opcional. */
    private Long localId;

    @PositiveOrZero(message = "El kilometraje no puede ser negativo")
    private Integer mileageAtReception;

    @NotBlank(message = "El motivo de ingreso es obligatorio")
    @Size(max = 2000, message = "El motivo de ingreso no puede superar 2000 caracteres")
    private String reportedIssue;

    @Size(max = 2000, message = "Las observaciones no pueden superar 2000 caracteres")
    private String notes;
}
