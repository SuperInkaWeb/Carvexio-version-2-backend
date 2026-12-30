package com.saas.automotriz.controller;

import com.saas.automotriz.dto.LotUseDTO;
import com.saas.automotriz.dto.ProductLotDTO;
import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.User;
import com.saas.automotriz.security.BusinessAccessGuard;
import com.saas.automotriz.service.LotService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Lotes y vencimientos (E3-08). Mismo permiso que el resto de inventario (administrador y almacenero).
 * Los lotes se crean al dar entrada de mercaderia ({@code POST /api/inventory/{id}/movements}).
 */
@RestController
@RequestMapping("/api/inventory")
@RequiredArgsConstructor
public class LotController {

    private final BusinessAccessGuard accessGuard;
    private final LotService lotService;

    // lotes con unidades de un producto, en el orden en que saldrian (vacio si no controla lotes)
    @GetMapping("/{productId}/lots")
    public ResponseEntity<List<ProductLotDTO>> lotsOfProduct(@AuthenticationPrincipal User user,
                                                              @PathVariable Long productId) {
        Business business = accessGuard.requireInventory(user);
        return ResponseEntity.ok(lotService.lotsOf(business, productId));
    }

    // alerta: lotes ya vencidos o que vencen en los proximos dias (por defecto 30)
    @GetMapping("/lots/expiring")
    public ResponseEntity<List<ProductLotDTO>> expiring(@AuthenticationPrincipal User user,
                                                        @RequestParam(required = false) Integer days) {
        Business business = accessGuard.requireInventory(user);
        return ResponseEntity.ok(lotService.expiring(business, days));
    }

    // trazabilidad: de que lotes entro o salio un movimiento del Kardex
    @GetMapping("/movements/{movementId}/lots")
    public ResponseEntity<List<LotUseDTO>> lotsOfMovement(@AuthenticationPrincipal User user,
                                                          @PathVariable Long movementId) {
        Business business = accessGuard.requireInventory(user);
        return ResponseEntity.ok(lotService.lotsOfMovement(business, movementId));
    }

    // trazabilidad: que movimientos tocaron un lote
    @GetMapping("/lots/{lotId}/movements")
    public ResponseEntity<List<LotUseDTO>> movementsOfLot(@AuthenticationPrincipal User user,
                                                          @PathVariable Long lotId) {
        Business business = accessGuard.requireInventory(user);
        return ResponseEntity.ok(lotService.movementsOfLot(business, lotId));
    }
}
