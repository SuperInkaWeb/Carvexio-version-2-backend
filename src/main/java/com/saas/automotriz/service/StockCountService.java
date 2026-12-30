package com.saas.automotriz.service;

import com.saas.automotriz.dto.StockCountDTO;
import com.saas.automotriz.dto.StockCountLineDTO;
import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.Product;
import com.saas.automotriz.model.StockCount;
import com.saas.automotriz.model.StockCountLine;
import com.saas.automotriz.model.StockCountStatus;
import com.saas.automotriz.model.User;
import com.saas.automotriz.repository.ProductRepository;
import com.saas.automotriz.repository.StockCountLineRepository;
import com.saas.automotriz.repository.StockCountRepository;
import com.saas.automotriz.request.StockCountLineRequest;
import com.saas.automotriz.request.StockCountRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;

/**
 * Inventario fisico (E3-05). Flujo en dos pasos para que nadie cambie el stock por error:
 * <ol>
 *   <li>Se abre un conteo y se anota lo contado de cada producto (el stock del sistema NO cambia).</li>
 *   <li>Al aplicarlo, cada diferencia queda como un AJUSTE en el Kardex con la referencia del conteo.</li>
 * </ol>
 * Si el stock de un producto cambio despues de contarlo (por ejemplo una venta), el conteo de ese
 * producto ya no es confiable: no se aplica nada y se pide volver a contarlo.
 */
@Service
@RequiredArgsConstructor
public class StockCountService {

    private static final int MAX_QUANTITY = 1_000_000;
    private static final int MAX_NOTE = 255;

    private final StockCountRepository countRepository;
    private final StockCountLineRepository lineRepository;
    private final ProductRepository productRepository;
    private final InventoryMovementService movementService;
    private final AuditService auditService;

    @Transactional
    public StockCountDTO open(Business business, StockCountRequest request, User user) {
        if (countRepository.existsByBusinessAndStatus(business, StockCountStatus.OPEN)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Ya hay un conteo abierto: apliquelo o cancelelo antes de abrir otro");
        }
        StockCount count = new StockCount();
        count.setBusiness(business);
        count.setStatus(StockCountStatus.OPEN);
        count.setNote(cleanNote(request == null ? null : request.getNote()));
        if (user != null) {
            count.setCreatedById(user.getId());
            count.setCreatedByEmail(user.getEmail());
        }
        return toDTO(countRepository.save(count), true);
    }

    @Transactional(readOnly = true)
    public List<StockCountDTO> list(Business business) {
        List<StockCount> counts = countRepository.findByBusinessOrderByCreatedAtDescIdDesc(business);
        // Una sola consulta agrupada para los contadores de todos los conteos (sin cargar sus lineas).
        Map<Long, int[]> counters = new HashMap<>();
        if (!counts.isEmpty()) {
            for (Object[] row : lineRepository.countersByStockCountIds(counts.stream().map(StockCount::getId).toList())) {
                counters.put((Long) row[0], new int[]{((Number) row[1]).intValue(), ((Number) row[2]).intValue()});
            }
        }
        return counts.stream().map(c -> {
            int[] n = counters.getOrDefault(c.getId(), new int[]{0, 0});
            StockCountDTO dto = header(c);
            dto.setLineCount(n[0]);
            dto.setDifferenceCount(n[1]);
            return dto;
        }).toList();
    }

    @Transactional(readOnly = true)
    public StockCountDTO detail(Business business, Long countId) {
        return toDTO(findOwn(business, countId), true);
    }

    /** Anota (o corrige) lo contado de un producto. Guarda el stock que tiene el sistema en ese momento. */
    @Transactional
    public StockCountDTO recordLine(Business business, Long countId, StockCountLineRequest request) {
        StockCount count = findOpen(business, countId);
        if (request == null || request.getProductId() == null) {
            throw bad("Indique el producto contado");
        }
        Integer counted = request.getCountedStock();
        if (counted == null || counted < 0 || counted > MAX_QUANTITY) {
            throw bad("Indique una cantidad contada valida (0 a " + MAX_QUANTITY + ")");
        }
        Product product = productRepository.findById(request.getProductId())
                .filter(p -> Boolean.TRUE.equals(p.getActive()))
                .filter(p -> p.getBusiness().getId().equals(business.getId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Producto no encontrado"));

        StockCountLine line = lineRepository.findByStockCountAndProductId(count, product.getId())
                .orElseGet(StockCountLine::new);
        line.setStockCount(count);
        line.setProduct(product);
        line.setSystemStock(product.getStock() == null ? 0 : product.getStock());
        line.setCountedStock(counted);
        lineRepository.save(line);
        return toDTO(count, true);
    }

    @Transactional
    public StockCountDTO removeLine(Business business, Long countId, Long productId) {
        StockCount count = findOpen(business, countId);
        StockCountLine line = lineRepository.findByStockCountAndProductId(count, productId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ese producto no esta en el conteo"));
        lineRepository.delete(line);
        return toDTO(count, true);
    }

    /** Aplica las diferencias al stock, todas o ninguna (una sola transaccion). */
    @Transactional
    public StockCountDTO apply(Business business, Long countId, User user) {
        StockCount count = findOpen(business, countId);
        List<StockCountLine> lines = lineRepository.findByStockCountOrderByProductIdAsc(count);
        if (lines.isEmpty()) {
            throw bad("El conteo no tiene productos: anote al menos uno antes de aplicarlo");
        }

        // Se bloquean los productos en orden de id (evita bloqueos cruzados entre conteos y ventas).
        List<Product> locked = new ArrayList<>();
        List<String> changed = new ArrayList<>();
        for (StockCountLine line : lines) {
            Product product = productRepository.findByIdForUpdate(line.getProduct().getId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Producto no encontrado"));
            int current = product.getStock() == null ? 0 : product.getStock();
            if (current != line.getSystemStock()) {
                changed.add(product.getName() + " (contado con " + line.getSystemStock() + ", ahora hay " + current + ")");
            }
            locked.add(product);
        }
        if (!changed.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "El stock cambio desde el conteo en: " + String.join("; ", changed)
                            + ". Vuelva a contar esos productos.");
        }

        String reference = "Conteo #" + count.getId();
        String fullNote = "Inventario fisico #" + count.getId() + (count.getNote() != null ? " - " + count.getNote() : "");
        String note = fullNote.length() > MAX_NOTE ? fullNote.substring(0, MAX_NOTE) : fullNote;
        int adjusted = 0;
        for (int i = 0; i < lines.size(); i++) {
            if (movementService.applyCountedStock(locked.get(i), lines.get(i).getCountedStock(), note, reference, user) != null) {
                adjusted++;
            }
        }

        count.setStatus(StockCountStatus.APPLIED);
        count.setAppliedAt(LocalDateTime.now());
        if (user != null) {
            count.setAppliedById(user.getId());
            count.setAppliedByEmail(user.getEmail());
        }
        countRepository.save(count);

        auditService.log(user, "INVENTORY_COUNT_APPLIED", "STOCK_COUNT", count.getId(),
                adjusted + " de " + lines.size() + " productos ajustados");
        return toDTO(count, true);
    }

    @Transactional
    public StockCountDTO cancel(Business business, Long countId) {
        StockCount count = findOpen(business, countId);
        count.setStatus(StockCountStatus.CANCELLED);
        countRepository.save(count);
        return toDTO(count, true);
    }

    // ---------------------------------------------------------------------

    /** Un conteo de otra empresa responde 404 (no se revela que existe). */
    private StockCount findOwn(Business business, Long countId) {
        return countRepository.findById(countId)
                .filter(c -> c.getBusiness().getId().equals(business.getId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Conteo no encontrado"));
    }

    private StockCount findOpen(Business business, Long countId) {
        StockCount count = findOwn(business, countId);
        if (count.getStatus() != StockCountStatus.OPEN) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El conteo ya esta cerrado (" + count.getStatus() + ")");
        }
        return count;
    }

    /** El conteo con sus lineas (detalle): aqui las lineas se cargan de todas formas, una sola vez. */
    private StockCountDTO toDTO(StockCount count, boolean withLines) {
        List<StockCountLine> lines = lineRepository.findByStockCountOrderByProductIdAsc(count);
        List<StockCountLineDTO> lineDtos = lines.stream().map(StockCountService::toDTO).toList();
        StockCountDTO dto = header(count);
        dto.setLineCount(lines.size());
        dto.setDifferenceCount((int) lineDtos.stream().filter(l -> l.getDifference() != 0).count());
        if (withLines) dto.setLines(lineDtos);
        return dto;
    }

    /** Los datos del conteo sin contadores ni lineas. */
    private static StockCountDTO header(StockCount count) {
        StockCountDTO dto = new StockCountDTO();
        dto.setId(count.getId());
        dto.setStatus(count.getStatus().name());
        dto.setNote(count.getNote());
        dto.setCreatedByEmail(count.getCreatedByEmail());
        dto.setCreatedAt(count.getCreatedAt());
        dto.setAppliedByEmail(count.getAppliedByEmail());
        dto.setAppliedAt(count.getAppliedAt());
        return dto;
    }

    private static StockCountLineDTO toDTO(StockCountLine line) {
        StockCountLineDTO dto = new StockCountLineDTO();
        dto.setProductId(line.getProduct().getId());
        dto.setProductName(line.getProduct().getName());
        dto.setSku(line.getProduct().getSku());
        dto.setSystemStock(line.getSystemStock());
        dto.setCountedStock(line.getCountedStock());
        dto.setDifference(line.getCountedStock() - line.getSystemStock());
        return dto;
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
}
