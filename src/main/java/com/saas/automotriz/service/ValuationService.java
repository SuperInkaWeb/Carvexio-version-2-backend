package com.saas.automotriz.service;

import com.saas.automotriz.dto.ValuationReportDTO;
import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.Product;
import com.saas.automotriz.model.User;
import com.saas.automotriz.model.Warehouse;
import com.saas.automotriz.repository.ProductRepository;
import com.saas.automotriz.repository.WarehouseRepository;
import com.saas.automotriz.repository.WarehouseStockRepository;
import com.saas.automotriz.request.ProductCostRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;

/**
 * Valoracion de existencias (E3-07) a costo promedio ponderado: valor = unidades x costo unitario.
 * El costo se alimenta con las entradas que lo indican o se fija a mano por producto.
 */
@Service
@RequiredArgsConstructor
public class ValuationService {

    public static final String METHOD = "PROMEDIO_PONDERADO";

    private final ProductRepository productRepository;
    private final WarehouseRepository warehouseRepository;
    private final WarehouseStockRepository warehouseStockRepository;
    private final AuditService auditService;

    /** Reporte de toda la empresa o, con {@code warehouseId}, de un solo almacen. */
    @Transactional(readOnly = true)
    public ValuationReportDTO report(Business business, Long warehouseId) {
        Warehouse warehouse = null;
        List<ValuationReportDTO.Item> items;
        if (warehouseId == null) {
            items = productRepository.findByBusinessAndActiveTrue(business).stream()
                    .filter(p -> p.getStock() != null && p.getStock() > 0)
                    .map(p -> item(p, p.getStock())).toList();
        } else {
            warehouse = warehouseRepository.findById(warehouseId)
                    .filter(w -> w.getBusiness().getId().equals(business.getId()))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Almacen no encontrado"));
            items = warehouseStockRepository.findByWarehouseAndQuantityGreaterThanOrderByProduct_NameAsc(warehouse, 0).stream()
                    .filter(s -> Boolean.TRUE.equals(s.getProduct().getActive()))
                    .map(s -> item(s.getProduct(), s.getQuantity())).toList();
        }
        items = items.stream()
                .sorted(Comparator.comparing(ValuationReportDTO.Item::getProductName,
                        Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)))
                .toList();

        BigDecimal total = items.stream().map(ValuationReportDTO.Item::getValue)
                .filter(v -> v != null).reduce(BigDecimal.ZERO, BigDecimal::add);
        long valuedUnits = items.stream().filter(i -> i.getValue() != null).mapToLong(ValuationReportDTO.Item::getQuantity).sum();
        int valued = (int) items.stream().filter(i -> i.getValue() != null).count();

        ValuationReportDTO dto = new ValuationReportDTO();
        dto.setMethod(METHOD);
        dto.setWarehouseId(warehouse == null ? null : warehouse.getId());
        dto.setWarehouseName(warehouse == null ? null : warehouse.getName());
        dto.setTotalValue(total.setScale(2, RoundingMode.HALF_UP));
        dto.setValuedUnits(valuedUnits);
        dto.setValuedProducts(valued);
        dto.setProductsWithoutCost(items.size() - valued);
        dto.setItems(items);
        return dto;
    }

    /** Fija (o borra, con null) el costo unitario de un producto. */
    @Transactional
    public void setCost(Business business, Long productId, ProductCostRequest request, User user) {
        BigDecimal cost = InventoryMovementService.cleanCost(request == null ? null : request.getUnitCost());
        Product product = productRepository.findByIdForUpdate(productId)
                .filter(p -> Boolean.TRUE.equals(p.getActive()))
                .filter(p -> p.getBusiness().getId().equals(business.getId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Producto no encontrado"));
        BigDecimal before = product.getUnitCost();
        product.setUnitCost(cost);
        productRepository.save(product);
        auditService.log(user, "INVENTORY_COST", "PRODUCT", product.getId(),
                "Costo unitario " + (before == null ? "sin costo" : before.toPlainString())
                        + " -> " + (cost == null ? "sin costo" : cost.toPlainString()));
    }

    private static ValuationReportDTO.Item item(Product p, int quantity) {
        ValuationReportDTO.Item item = new ValuationReportDTO.Item();
        item.setProductId(p.getId());
        item.setProductName(p.getName());
        item.setSku(p.getSku());
        item.setQuantity(quantity);
        item.setUnitCost(p.getUnitCost());
        item.setValue(p.getUnitCost() == null ? null
                : p.getUnitCost().multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP));
        return item;
    }
}
