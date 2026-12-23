package com.saas.automotriz.controller;

import com.saas.automotriz.dto.ProductDTO;
import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.Product;
import com.saas.automotriz.model.User;
import com.saas.automotriz.repository.ProductRepository;
import com.saas.automotriz.security.BusinessAccessGuard;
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

    // actualizar stock de un producto
    @PutMapping("/{productId}/stock")
    public ResponseEntity<ProductDTO> updateStock(@AuthenticationPrincipal User user,
                                                  @PathVariable Long productId,
                                                  @RequestParam Integer quantity) {
        Business business = accessGuard.requireInventory(user);
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new RuntimeException("Producto no encontrado"));
        accessGuard.requireSameBusiness(business, product.getBusiness().getId());

        product.setStock(quantity);
        return ResponseEntity.ok(toDTO(productRepository.save(product)));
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
