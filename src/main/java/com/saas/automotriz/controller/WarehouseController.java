package com.saas.automotriz.controller;

import com.saas.automotriz.dto.ProductDistributionDTO;
import com.saas.automotriz.dto.StockTransferDTO;
import com.saas.automotriz.dto.WarehouseDTO;
import com.saas.automotriz.dto.WarehouseStockDTO;
import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.User;
import com.saas.automotriz.request.StockTransferRequest;
import com.saas.automotriz.request.WarehouseRequest;
import com.saas.automotriz.security.BusinessAccessGuard;
import com.saas.automotriz.service.WarehouseService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Multi-almacen y transferencias (E3-06). Mismo permiso que el resto de inventario
 * (administrador y almacenero).
 */
@RestController
@RequestMapping("/api/inventory")
@RequiredArgsConstructor
public class WarehouseController {

    private final BusinessAccessGuard accessGuard;
    private final WarehouseService warehouseService;

    // ---- almacenes ----

    @GetMapping("/warehouses")
    public ResponseEntity<List<WarehouseDTO>> list(@AuthenticationPrincipal User user) {
        Business business = accessGuard.requireInventory(user);
        return ResponseEntity.ok(warehouseService.list(business));
    }

    @PostMapping("/warehouses")
    public ResponseEntity<WarehouseDTO> create(@AuthenticationPrincipal User user,
                                               @RequestBody WarehouseRequest request) {
        Business business = accessGuard.requireInventory(user);
        return ResponseEntity.status(HttpStatus.CREATED).body(warehouseService.create(business, request));
    }

    @PutMapping("/warehouses/{warehouseId}")
    public ResponseEntity<WarehouseDTO> update(@AuthenticationPrincipal User user,
                                               @PathVariable Long warehouseId,
                                               @RequestBody WarehouseRequest request) {
        Business business = accessGuard.requireInventory(user);
        return ResponseEntity.ok(warehouseService.update(business, warehouseId, request));
    }

    // desactivar un almacen vacio (no el principal)
    @PostMapping("/warehouses/{warehouseId}/deactivate")
    public ResponseEntity<WarehouseDTO> deactivate(@AuthenticationPrincipal User user,
                                                   @PathVariable Long warehouseId) {
        Business business = accessGuard.requireInventory(user);
        return ResponseEntity.ok(warehouseService.deactivate(business, warehouseId));
    }

    // productos que hay en un almacen
    @GetMapping("/warehouses/{warehouseId}/stock")
    public ResponseEntity<List<WarehouseStockDTO>> stockOf(@AuthenticationPrincipal User user,
                                                           @PathVariable Long warehouseId) {
        Business business = accessGuard.requireInventory(user);
        return ResponseEntity.ok(warehouseService.stockOf(business, warehouseId));
    }

    // como esta repartido el stock de un producto
    @GetMapping("/{productId}/warehouses")
    public ResponseEntity<ProductDistributionDTO> distribution(@AuthenticationPrincipal User user,
                                                               @PathVariable Long productId) {
        Business business = accessGuard.requireInventory(user);
        return ResponseEntity.ok(warehouseService.distribution(business, productId));
    }

    // ---- traslados ----

    @PostMapping("/transfers")
    public ResponseEntity<StockTransferDTO> transfer(@AuthenticationPrincipal User user,
                                                     @RequestBody StockTransferRequest request) {
        Business business = accessGuard.requireInventory(user);
        return ResponseEntity.status(HttpStatus.CREATED).body(warehouseService.transfer(business, request, user));
    }

    @GetMapping("/transfers")
    public ResponseEntity<List<StockTransferDTO>> transfers(@AuthenticationPrincipal User user,
                                                            @RequestParam(required = false) Long productId,
                                                            @RequestParam(required = false) Integer limit) {
        Business business = accessGuard.requireInventory(user);
        return ResponseEntity.ok(warehouseService.transfers(business, productId, limit));
    }
}
