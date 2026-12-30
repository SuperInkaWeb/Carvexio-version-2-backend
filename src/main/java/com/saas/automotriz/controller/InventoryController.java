package com.saas.automotriz.controller;

import com.saas.automotriz.dto.InventoryMovementDTO;
import com.saas.automotriz.dto.ProductDTO;
import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.InventoryMovementType;
import com.saas.automotriz.model.Product;
import com.saas.automotriz.model.User;
import com.saas.automotriz.repository.ProductRepository;
import com.saas.automotriz.request.InventoryMovementRequest;
import com.saas.automotriz.security.BusinessAccessGuard;
import com.saas.automotriz.model.InventoryMovement;
import com.saas.automotriz.service.AuditService;
import com.saas.automotriz.service.InventoryMovementService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/inventory")
@RequiredArgsConstructor
public class InventoryController {

    private final ProductRepository productRepository;
    private final BusinessAccessGuard accessGuard;
    private final InventoryMovementService inventoryMovementService;
    private final AuditService auditService;

    private static final int DEFAULT_MIN_STOCK = 5;

    // ver todo el inventario
    @GetMapping
    public ResponseEntity<List<ProductDTO>> getInventory(@AuthenticationPrincipal User user,
                                                         @RequestParam(required = false) Long localId) {
        Business business = accessGuard.requireInventory(user);
        List<Product> list;
        if (localId != null) {
            list = productRepository.findByBusinessAndBranchIdAndActiveTrue(business, localId);
        } else {
            list = productRepository.findByBusinessAndActiveTrue(business);
        }
        List<ProductDTO> products = list.stream().map(this::toDTO).toList();
        return ResponseEntity.ok(products);
    }

    // alertas de stock bajo.
    // E3-03: sin ?minStock cada producto usa su propio minimo (si no tiene, se usa 5 como antes).
    // Con ?minStock=N se mantiene el comportamiento anterior: todos contra ese umbral.
    @GetMapping("/alerts")
    public ResponseEntity<List<ProductDTO>> getLowStock(@AuthenticationPrincipal User user,
                                                        @RequestParam(required = false) Integer minStock,
                                                        @RequestParam(required = false) Long localId) {
        Business business = accessGuard.requireInventory(user);
        List<Product> list;
        if (localId != null) {
            list = productRepository.findByBusinessAndBranchIdAndActiveTrue(business, localId);
        } else {
            list = productRepository.findByBusinessAndActiveTrue(business);
        }
        List<ProductDTO> products = list.stream()
                .filter(p -> {
                    int stock = p.getStock() == null ? 0 : p.getStock();
                    int threshold = minStock != null ? minStock
                            : (p.getMinStock() != null ? p.getMinStock() : DEFAULT_MIN_STOCK);
                    return stock <= threshold;
                })
                .map(this::toDTO).toList();
        return ResponseEntity.ok(products);
    }

    // actualizar stock de un producto (queda en el Kardex como ajuste)
    @PutMapping("/{productId}/stock")
    public ResponseEntity<ProductDTO> updateStock(@AuthenticationPrincipal User user,
                                                  @PathVariable Long productId,
                                                  @RequestParam Integer quantity) {
        Business business = accessGuard.requireInventory(user);
        InventoryMovement movement = inventoryMovementService.setStock(business, productId, quantity, "Ajuste manual de stock", user);
        audit(user, movement);
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new RuntimeException("Producto no encontrado"));
        return ResponseEntity.ok(toDTO(product));
    }

    // E3-04: registra una entrada, una salida o un ajuste de stock
    @PostMapping("/{productId}/movements")
    public ResponseEntity<InventoryMovementDTO> registerMovement(@AuthenticationPrincipal User user,
                                                                 @PathVariable Long productId,
                                                                 @RequestBody InventoryMovementRequest request) {
        Business business = accessGuard.requireInventory(user);
        InventoryMovement movement = inventoryMovementService.register(business, productId, request, user);
        audit(user, movement);
        return ResponseEntity.ok(InventoryMovementService.toDTO(movement));
    }

    // E1-03: deja constancia en la auditoria general de quien movio el stock a mano (null = sin cambios).
    private void audit(User user, InventoryMovement m) {
        if (m == null) return;
        auditService.log(user, "INVENTORY_" + m.getType().name(), "PRODUCT", m.getProduct().getId(),
                m.getType().name() + " " + (m.getDelta() > 0 ? "+" : "") + m.getDelta()
                        + " (stock " + m.getStockBefore() + " -> " + m.getStockAfter() + ")"
                        + (m.getNote() != null ? ": " + m.getNote() : ""));
    }

    // E3-04: Kardex de un producto (mas reciente primero)
    @GetMapping("/{productId}/movements")
    public ResponseEntity<List<InventoryMovementDTO>> getProductKardex(@AuthenticationPrincipal User user,
                                                                       @PathVariable Long productId,
                                                                       @RequestParam(required = false) Integer limit) {
        Business business = accessGuard.requireInventory(user);
        return ResponseEntity.ok(inventoryMovementService.kardexOfProduct(business, productId, limit));
    }

    // E3-04: Kardex de todo el negocio, con filtro opcional por tipo
    @GetMapping("/movements")
    public ResponseEntity<List<InventoryMovementDTO>> getBusinessKardex(@AuthenticationPrincipal User user,
                                                                        @RequestParam(required = false) InventoryMovementType type,
                                                                        @RequestParam(required = false) Integer limit) {
        Business business = accessGuard.requireInventory(user);
        return ResponseEntity.ok(inventoryMovementService.kardexOfBusiness(business, type, limit));
    }

    private ProductDTO toDTO(Product p) {
        ProductDTO dto = new ProductDTO();
        dto.setId(p.getId());
        dto.setName(p.getName());
        dto.setDescription(p.getDescription());
        dto.setPrice(p.getPrice());
        dto.setStock(p.getStock());
        dto.setMinStock(p.getMinStock());
        dto.setMaxStock(p.getMaxStock());
        dto.setLowStock(p.getMinStock() != null && (p.getStock() == null ? 0 : p.getStock()) <= p.getMinStock());
        if (p.getMaxStock() != null) {
            dto.setReorderQuantity(Math.max(0, p.getMaxStock() - (p.getStock() == null ? 0 : p.getStock())));
        }
        dto.setSku(p.getSku());
        dto.setBarcode(p.getBarcode());
        dto.setCategory(p.getCategory());
        dto.setBrand(p.getBrand());
        dto.setPhotoUrl(p.getPhotoUrl());
        dto.setBusinessName(p.getBusiness().getName());
        return dto;
    }
}
