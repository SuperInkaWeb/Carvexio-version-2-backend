package com.saas.automotriz.controller;

import com.saas.automotriz.dto.StockCountDTO;
import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.User;
import com.saas.automotriz.request.StockCountLineRequest;
import com.saas.automotriz.request.StockCountRequest;
import com.saas.automotriz.security.BusinessAccessGuard;
import com.saas.automotriz.service.StockCountService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Inventario fisico (E3-05): conteos de stock y ajuste de diferencias.
 * Mismo permiso que el resto de inventario (administrador y almacenero).
 */
@RestController
@RequestMapping("/api/inventory/counts")
@RequiredArgsConstructor
public class StockCountController {

    private final BusinessAccessGuard accessGuard;
    private final StockCountService stockCountService;

    // abrir un conteo (solo uno abierto a la vez)
    @PostMapping
    public ResponseEntity<StockCountDTO> open(@AuthenticationPrincipal User user,
                                              @RequestBody(required = false) StockCountRequest request) {
        Business business = accessGuard.requireInventory(user);
        return ResponseEntity.status(HttpStatus.CREATED).body(stockCountService.open(business, request, user));
    }

    // historial de conteos (mas reciente primero)
    @GetMapping
    public ResponseEntity<List<StockCountDTO>> list(@AuthenticationPrincipal User user) {
        Business business = accessGuard.requireInventory(user);
        return ResponseEntity.ok(stockCountService.list(business));
    }

    // detalle de un conteo con sus lineas y diferencias
    @GetMapping("/{countId}")
    public ResponseEntity<StockCountDTO> detail(@AuthenticationPrincipal User user, @PathVariable Long countId) {
        Business business = accessGuard.requireInventory(user);
        return ResponseEntity.ok(stockCountService.detail(business, countId));
    }

    // anotar (o corregir) lo contado de un producto
    @PutMapping("/{countId}/lines")
    public ResponseEntity<StockCountDTO> recordLine(@AuthenticationPrincipal User user,
                                                    @PathVariable Long countId,
                                                    @RequestBody StockCountLineRequest request) {
        Business business = accessGuard.requireInventory(user);
        return ResponseEntity.ok(stockCountService.recordLine(business, countId, request));
    }

    // quitar un producto del conteo
    @DeleteMapping("/{countId}/lines/{productId}")
    public ResponseEntity<StockCountDTO> removeLine(@AuthenticationPrincipal User user,
                                                    @PathVariable Long countId,
                                                    @PathVariable Long productId) {
        Business business = accessGuard.requireInventory(user);
        return ResponseEntity.ok(stockCountService.removeLine(business, countId, productId));
    }

    // aplicar las diferencias al stock (quedan como ajustes en el Kardex)
    @PostMapping("/{countId}/apply")
    public ResponseEntity<StockCountDTO> apply(@AuthenticationPrincipal User user, @PathVariable Long countId) {
        Business business = accessGuard.requireInventory(user);
        return ResponseEntity.ok(stockCountService.apply(business, countId, user));
    }

    // cancelar el conteo sin tocar el stock
    @PostMapping("/{countId}/cancel")
    public ResponseEntity<StockCountDTO> cancel(@AuthenticationPrincipal User user, @PathVariable Long countId) {
        Business business = accessGuard.requireInventory(user);
        return ResponseEntity.ok(stockCountService.cancel(business, countId));
    }
}
