package com.saas.automotriz.controller;

import com.saas.automotriz.dto.ValuationReportDTO;
import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.User;
import com.saas.automotriz.request.ProductCostRequest;
import com.saas.automotriz.security.BusinessAccessGuard;
import com.saas.automotriz.service.ValuationService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * Valoracion de existencias (E3-07). Es informacion de dinero (costos): solo la ve y la cambia el
 * administrador de la empresa, a diferencia del resto de inventario que tambien opera el almacenero.
 */
@RestController
@RequestMapping("/api/inventory")
@RequiredArgsConstructor
public class ValuationController {

    private final BusinessAccessGuard accessGuard;
    private final ValuationService valuationService;

    // cuanto vale el inventario (toda la empresa o un almacen)
    @GetMapping("/valuation")
    public ResponseEntity<ValuationReportDTO> valuation(@AuthenticationPrincipal User user,
                                                        @RequestParam(required = false) Long warehouseId) {
        Business business = accessGuard.requireReports(user);
        return ResponseEntity.ok(valuationService.report(business, warehouseId));
    }

    // fijar a mano el costo unitario de un producto (vacio = sin costo)
    @PutMapping("/{productId}/cost")
    public ResponseEntity<Void> setCost(@AuthenticationPrincipal User user,
                                        @PathVariable Long productId,
                                        @RequestBody ProductCostRequest request) {
        Business business = accessGuard.requireBusinessAdmin(user);
        valuationService.setCost(business, productId, request, user);
        return ResponseEntity.noContent().build();
    }
}
