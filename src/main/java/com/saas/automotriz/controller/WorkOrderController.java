package com.saas.automotriz.controller;

import com.saas.automotriz.dto.WorkOrderDTO;
import com.saas.automotriz.model.User;
import com.saas.automotriz.request.CreateWorkOrderRequest;
import com.saas.automotriz.service.WorkOrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * API de órdenes de trabajo (E6-01). Solo recibe la petición y delega en {@link WorkOrderService};
 * la lógica de negocio y la autorización viven en el servicio y el guard (§4).
 */
@RestController
@RequestMapping("/api/work-orders")
@RequiredArgsConstructor
public class WorkOrderController {

    private final WorkOrderService workOrderService;

    /** Registra la recepción de un vehículo. */
    @PostMapping
    public ResponseEntity<WorkOrderDTO> create(@AuthenticationPrincipal User user,
                                               @Valid @RequestBody CreateWorkOrderRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(workOrderService.create(user, request));
    }

    /** Lista paginada de las órdenes de la empresa; filtra por sucursal con ?localId=. */
    @GetMapping
    public ResponseEntity<Page<WorkOrderDTO>> list(
            @AuthenticationPrincipal User user,
            @RequestParam(required = false) Long localId,
            @PageableDefault(size = 20, sort = "receptionDate", direction = Sort.Direction.DESC) Pageable pageable) {
        return ResponseEntity.ok(workOrderService.list(user, localId, pageable));
    }

    /** Detalle de una orden de la empresa. */
    @GetMapping("/{id}")
    public ResponseEntity<WorkOrderDTO> get(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return ResponseEntity.ok(workOrderService.get(user, id));
    }
}
