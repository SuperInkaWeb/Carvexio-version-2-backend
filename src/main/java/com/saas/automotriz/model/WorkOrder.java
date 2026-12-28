package com.saas.automotriz.model;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * Orden de trabajo: recepción de un vehículo en el taller (E6-01).
 *
 * <p>Referencia a un cliente registrado ({@link User}) y a su {@link Vehicle}, dentro de la
 * empresa y (opcionalmente) la sucursal del usuario que la registra. Es una entidad multiempresa:
 * siempre pertenece a una {@link Business}, que es la frontera de aislamiento (OWASP A01).
 */
@Data
@Entity
@Table(name = "work_orders")
public class WorkOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "business_id", nullable = false)
    private Business business;

    /** Sucursal donde se recibe el vehículo; opcional. Reutiliza la tabla "locales". */
    @ManyToOne
    @JoinColumn(name = "local_id")
    private Branch branch;

    @ManyToOne(optional = false)
    @JoinColumn(name = "client_id", nullable = false)
    private User client;

    @ManyToOne(optional = false)
    @JoinColumn(name = "vehicle_id", nullable = false)
    private Vehicle vehicle;

    /** Momento de la recepción (dominio); lo fija el servicio al registrar. */
    @Column(nullable = false)
    private LocalDateTime receptionDate;

    /** Kilometraje con el que ingresa el vehículo; opcional. */
    private Integer mileageAtReception;

    /** Motivo de ingreso reportado por el cliente. */
    @Column(nullable = false, length = 2000)
    private String reportedIssue;

    /** Observaciones internas del taller; opcional. */
    @Column(length = 2000)
    private String notes;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private WorkOrderStatus status = WorkOrderStatus.RECIBIDO;

    /** Auditoría: instante en que se creó el registro. */
    @CreationTimestamp
    private LocalDateTime createdAt;
}
