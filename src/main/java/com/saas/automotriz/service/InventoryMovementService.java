package com.saas.automotriz.service;

import com.saas.automotriz.dto.InventoryMovementDTO;
import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.InventoryMovement;
import com.saas.automotriz.model.InventoryMovementType;
import com.saas.automotriz.model.Product;
import com.saas.automotriz.model.User;
import com.saas.automotriz.repository.InventoryMovementRepository;
import com.saas.automotriz.repository.ProductRepository;
import com.saas.automotriz.request.InventoryMovementRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/**
 * Kardex (E3-04): registra cada entrada, salida y ajuste de stock y garantiza que cuadre
 * ({@code stockDespues = stockAntes + cambio}) y que el stock nunca quede negativo.
 */
@Service
@RequiredArgsConstructor
public class InventoryMovementService {

    private static final int MAX_QUANTITY = 1_000_000;
    private static final int MAX_NOTE = 255;
    private static final int DEFAULT_LIMIT = 100;
    private static final int MAX_LIMIT = 500;

    private final ProductRepository productRepository;
    private final InventoryMovementRepository movementRepository;
    private final WarehouseStockService warehouseStockService;

    /** Aplica un movimiento manual (entrada, salida o ajuste) sobre un producto de la empresa. */
    @Transactional
    public InventoryMovement register(Business business, Long productId, InventoryMovementRequest request, User user) {
        if (request == null || request.getType() == null) {
            throw bad("Indique el tipo de movimiento: ENTRADA, SALIDA o AJUSTE");
        }
        Integer quantity = request.getQuantity();
        if (quantity == null || quantity > MAX_QUANTITY) {
            throw bad("Indique una cantidad valida (maximo " + MAX_QUANTITY + ")");
        }
        String note = cleanNote(request.getNote());

        Product product = productRepository.findByIdForUpdate(productId)
                .filter(p -> Boolean.TRUE.equals(p.getActive()))
                .filter(p -> p.getBusiness().getId().equals(business.getId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Producto no encontrado"));

        int before = product.getStock() == null ? 0 : product.getStock();
        int after;
        switch (request.getType()) {
            case ENTRADA -> {
                if (quantity <= 0) throw bad("La cantidad de una entrada debe ser mayor que 0");
                after = before + quantity;
            }
            case SALIDA -> {
                if (quantity <= 0) throw bad("La cantidad de una salida debe ser mayor que 0");
                if (quantity > before) {
                    throw bad("Stock insuficiente: hay " + before + " y se intenta sacar " + quantity);
                }
                after = before - quantity;
            }
            case AJUSTE -> {
                if (quantity < 0) throw bad("El stock real no puede ser negativo");
                if (note == null) throw bad("Un ajuste necesita una nota que explique el motivo");
                if (quantity == before) throw bad("El ajuste no cambia el stock (ya hay " + before + ")");
                after = quantity;
            }
            default -> throw bad("Tipo de movimiento no valido");
        }

        product.setStock(after);
        productRepository.save(product);
        return log(product, request.getType(), before, after, note, null, user);
    }

    /**
     * Registra un cambio de stock que ya se aplico por otro camino (stock inicial, edicion del producto,
     * ajuste rapido, venta). No modifica el stock. Si no hubo cambio no guarda nada.
     */
    @Transactional
    public void recordApplied(Product product, int before, int after, InventoryMovementType type,
                              String note, String reference, User user) {
        if (before == after) return;
        log(product, type, before, after, note, reference, user);
    }

    /** Fija el stock a un valor exacto y deja constancia como ajuste (usado por el ajuste rapido del inventario). */
    @Transactional
    public InventoryMovement setStock(Business business, Long productId, int newStock, String note, User user) {
        if (newStock < 0 || newStock > MAX_QUANTITY) throw bad("Indique un stock valido (0 a " + MAX_QUANTITY + ")");
        Product product = productRepository.findByIdForUpdate(productId)
                .filter(p -> Boolean.TRUE.equals(p.getActive()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Producto no encontrado"));
        // Este endpoint ya existia y respondia 403 ante un producto de otra empresa: se mantiene.
        if (!product.getBusiness().getId().equals(business.getId())) {
            throw new AccessDeniedException("El recurso no pertenece a tu empresa");
        }
        int before = product.getStock() == null ? 0 : product.getStock();
        product.setStock(newStock);
        productRepository.save(product);
        return before == newStock ? null : log(product, InventoryMovementType.AJUSTE, before, newStock, note, null, user);
    }

    /**
     * Aplica el resultado de un conteo fisico (E3-05): deja el stock en lo contado y registra el AJUSTE
     * con la referencia del conteo. El producto ya debe venir bloqueado ({@code findByIdForUpdate})
     * dentro de la transaccion del que llama. Devuelve null si no hay diferencia.
     */
    @Transactional
    public InventoryMovement applyCountedStock(Product lockedProduct, int counted, String note, String reference, User user) {
        if (counted < 0 || counted > MAX_QUANTITY) throw bad("Indique un stock valido (0 a " + MAX_QUANTITY + ")");
        int before = lockedProduct.getStock() == null ? 0 : lockedProduct.getStock();
        if (before == counted) return null;
        lockedProduct.setStock(counted);
        productRepository.save(lockedProduct);
        return log(lockedProduct, InventoryMovementType.AJUSTE, before, counted, cleanNote(note), reference, user);
    }

    @Transactional(readOnly = true)
    public List<InventoryMovementDTO> kardexOfProduct(Business business, Long productId, Integer limit) {
        return movementRepository
                .findByBusinessAndProductIdOrderByCreatedAtDescIdDesc(business, productId, page(limit))
                .stream().map(InventoryMovementService::toDTO).toList();
    }

    @Transactional(readOnly = true)
    public List<InventoryMovementDTO> kardexOfBusiness(Business business, InventoryMovementType type, Integer limit) {
        return movementRepository.findByBusiness(business, type, page(limit))
                .stream().map(InventoryMovementService::toDTO).toList();
    }

    private InventoryMovement log(Product product, InventoryMovementType type, int before, int after,
                                  String note, String reference, User user) {
        InventoryMovement m = new InventoryMovement();
        m.setBusiness(product.getBusiness());
        m.setProduct(product);
        m.setType(type);
        m.setDelta(after - before);
        m.setStockBefore(before);
        m.setStockAfter(after);
        m.setNote(note);
        m.setReference(reference);
        if (user != null) {
            m.setCreatedById(user.getId());
            m.setCreatedByEmail(user.getEmail());
        }
        // E3-06: el cambio del stock total se refleja en los almacenes (siempre cuadran).
        warehouseStockService.applyDelta(product, after - before);
        return movementRepository.save(m);
    }

    private static PageRequest page(Integer limit) {
        int size = limit == null ? DEFAULT_LIMIT : Math.max(1, Math.min(limit, MAX_LIMIT));
        return PageRequest.of(0, size);
    }

    private static String cleanNote(String note) {
        if (note == null || note.isBlank()) return null;
        String trimmed = note.trim();
        if (trimmed.length() > MAX_NOTE) throw bad("La nota no puede superar " + MAX_NOTE + " caracteres");
        return trimmed;
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    public static InventoryMovementDTO toDTO(InventoryMovement m) {
        InventoryMovementDTO dto = new InventoryMovementDTO();
        dto.setId(m.getId());
        dto.setProductId(m.getProduct().getId());
        dto.setProductName(m.getProduct().getName());
        dto.setSku(m.getProduct().getSku());
        dto.setType(m.getType().name());
        dto.setDelta(m.getDelta());
        dto.setStockBefore(m.getStockBefore());
        dto.setStockAfter(m.getStockAfter());
        dto.setNote(m.getNote());
        dto.setReference(m.getReference());
        dto.setCreatedByEmail(m.getCreatedByEmail());
        dto.setCreatedAt(m.getCreatedAt());
        return dto;
    }
}
