package com.saas.automotriz.service;

import com.saas.automotriz.dto.LotUseDTO;
import com.saas.automotriz.dto.ProductLotDTO;
import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.InventoryMovement;
import com.saas.automotriz.model.InventoryMovementType;
import com.saas.automotriz.model.MovementLot;
import com.saas.automotriz.model.Product;
import com.saas.automotriz.model.ProductLot;
import com.saas.automotriz.repository.InventoryMovementRepository;
import com.saas.automotriz.repository.MovementLotRepository;
import com.saas.automotriz.repository.ProductLotRepository;
import com.saas.automotriz.repository.ProductRepository;
import com.saas.automotriz.request.InventoryMovementRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Lotes y vencimientos (E3-08). Un producto que controla lotes ({@code Product.trackLots}) reparte su
 * stock en lotes, y la suma de los lotes es siempre igual a su stock total.
 *
 * <p>Orden de salida: primero el lote que vence antes (FEFO); entre los que no vencen, el que entro
 * primero (FIFO). Las ventas nunca toman un lote vencido; un ajuste de stock si puede darlos de baja.
 * El stock que llega sin indicar lote va al lote "SIN-LOTE".
 */
@Service
@RequiredArgsConstructor
public class LotService {

    public static final String GENERIC_CODE = "SIN-LOTE";
    /** Un lote que vence en este numero de dias o menos se considera "por vencer". */
    static final int WARNING_DAYS = 30;
    private static final int DEFAULT_ALERT_DAYS = 30;
    private static final int MAX_ALERT_DAYS = 365;
    private static final int MAX_CODE = 64;

    /** Sale primero lo que vence antes; sin fecha de vencimiento va al final; empate: el que entro primero. */
    private static final Comparator<ProductLot> OUT_ORDER = Comparator
            .comparing(ProductLot::getExpiryDate, Comparator.nullsLast(Comparator.<LocalDate>naturalOrder()))
            .thenComparing(ProductLot::getReceivedAt, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(ProductLot::getId, Comparator.nullsLast(Comparator.naturalOrder()));

    private final ProductLotRepository lotRepository;
    private final MovementLotRepository movementLotRepository;
    private final ProductRepository productRepository;
    private final InventoryMovementRepository movementRepository;

    /** Datos del lote que llegan en una entrada. Todo es opcional: sin codigo va al lote "SIN-LOTE". */
    public record LotInput(String code, LocalDate expiry, BigDecimal unitCost) {}

    public static boolean tracks(Product product) {
        return Boolean.TRUE.equals(product.getTrackLots());
    }

    // ------------------------------------------------------------------ validacion

    /**
     * Valida el lote que viene en una peticion de movimiento. Devuelve null si no corresponde
     * (la salida y el ajuste no llevan lote). Se llama antes de cambiar nada.
     */
    public LotInput validateInput(Product product, InventoryMovementRequest request, BigDecimal entryCost) {
        String code = cleanCode(request.getLotCode());
        LocalDate expiry = request.getExpiryDate();
        boolean hasLotData = code != null || expiry != null;

        if (hasLotData && request.getType() != InventoryMovementType.ENTRADA) {
            throw bad("El lote y el vencimiento solo se indican en una entrada");
        }
        if (hasLotData && !tracks(product)) {
            throw bad("El producto no controla lotes: active \"controlar por lotes\" en el producto");
        }
        if (expiry != null && expiry.isBefore(LocalDate.now())) {
            throw bad("La fecha de vencimiento ya paso");
        }
        if (!tracks(product) || request.getType() != InventoryMovementType.ENTRADA) return null;
        // Un codigo de lote que ya existe debe traer la misma fecha: se comprueba ahora, antes de cambiar el stock.
        if (code != null && expiry != null) {
            lotRepository.findByProductAndLotCode(product, code).ifPresent(existing -> checkSameExpiry(existing, code, expiry));
        }
        return new LotInput(code, expiry, entryCost);
    }

    private static void checkSameExpiry(ProductLot existing, String code, LocalDate expiry) {
        if (!expiry.equals(existing.getExpiryDate())) {
            throw bad("El lote " + code + " ya existe con otra fecha de vencimiento"
                    + (existing.getExpiryDate() == null ? " (sin vencimiento)" : " (" + existing.getExpiryDate() + ")"));
        }
    }

    /**
     * Comprueba, antes de descontar, que hay unidades vendibles (en lotes que no vencieron).
     * No hace nada si el producto no controla lotes.
     */
    @Transactional
    public void requireSellable(Product product, int currentStock, int quantity) {
        if (!tracks(product)) return;
        reconcile(product, currentStock);
        LocalDate today = LocalDate.now();
        int sellable = 0;
        int expired = 0;
        for (ProductLot lot : lotRepository.findByProductAndRemainingQuantityGreaterThan(product, 0)) {
            if (isExpired(lot, today)) expired += lot.getRemainingQuantity();
            else sellable += lot.getRemainingQuantity();
        }
        if (quantity > sellable) throw insufficient(sellable, expired, quantity);
    }

    // ------------------------------------------------------------------ cambios de stock

    /**
     * Refleja en los lotes un cambio del stock total del producto. Lo llama el Kardex cada vez que
     * registra un movimiento. {@code before} es el stock antes del cambio y {@code delta} = despues - antes.
     */
    @Transactional
    public void apply(Product product, InventoryMovementType type, int before, int delta,
                      InventoryMovement movement, LotInput input) {
        if (!tracks(product) || delta == 0) return;
        reconcile(product, before);
        if (delta > 0) {
            addToLot(product, delta, input, movement);
        } else {
            // Una venta (SALIDA) no toma lotes vencidos; un ajuste si, para poder darlos de baja.
            take(product, -delta, movement, type == InventoryMovementType.SALIDA);
        }
    }

    /**
     * Si la suma de los lotes no coincide con el stock del producto (stock anterior a E3-08, o el control
     * de lotes se acaba de activar), la diferencia se acomoda: lo que sobra en el stock va al lote
     * "SIN-LOTE"; lo que sobra en los lotes se descuenta en el orden de salida.
     */
    @Transactional
    public void reconcile(Product product, int expectedStock) {
        long diff = (long) expectedStock - lotRepository.sumRemaining(product);
        if (diff > 0) {
            addToLot(product, (int) diff, null, null);
        } else if (diff < 0) {
            take(product, (int) -diff, null, false);
        }
    }

    private void addToLot(Product product, int quantity, LotInput input, InventoryMovement movement) {
        String code = input != null && input.code() != null ? input.code() : GENERIC_CODE;
        LocalDate expiry = input == null ? null : input.expiry();
        BigDecimal cost = input == null ? null : input.unitCost();

        ProductLot lot = lotRepository.findByProductAndLotCode(product, code).orElse(null);
        if (lot == null) {
            lot = new ProductLot();
            lot.setBusiness(product.getBusiness());
            lot.setProduct(product);
            lot.setLotCode(code);
            lot.setExpiryDate(expiry);
            lot.setInitialQuantity(quantity);
            lot.setRemainingQuantity(quantity);
            lot.setUnitCost(cost);
        } else {
            if (expiry != null) checkSameExpiry(lot, code, expiry);
            if (cost != null) {
                lot.setUnitCost(InventoryMovementService.averageCost(
                        lot.getRemainingQuantity(), lot.getUnitCost(), quantity, cost));
            }
            lot.setInitialQuantity(lot.getInitialQuantity() + quantity);
            lot.setRemainingQuantity(lot.getRemainingQuantity() + quantity);
        }
        lot = lotRepository.save(lot);
        link(movement, lot, quantity);
    }

    private void take(Product product, int needed, InventoryMovement movement, boolean skipExpired) {
        LocalDate today = LocalDate.now();
        List<ProductLot> lots = new ArrayList<>(lotRepository.findByProductAndRemainingQuantityGreaterThan(product, 0));
        lots.sort(OUT_ORDER);

        int pending = needed;
        int expiredSkipped = 0;
        for (ProductLot lot : lots) {
            if (pending == 0) break;
            if (skipExpired && isExpired(lot, today)) {
                expiredSkipped += lot.getRemainingQuantity();
                continue;
            }
            int taken = Math.min(lot.getRemainingQuantity(), pending);
            lot.setRemainingQuantity(lot.getRemainingQuantity() - taken);
            lotRepository.save(lot);
            link(movement, lot, -taken);
            pending -= taken;
        }
        if (pending > 0) throw insufficient(needed - pending, expiredSkipped, needed);
    }

    private void link(InventoryMovement movement, ProductLot lot, int signedQuantity) {
        if (movement == null) return;
        MovementLot use = new MovementLot();
        use.setMovement(movement);
        use.setLot(lot);
        use.setQuantity(signedQuantity);
        movementLotRepository.save(use);
    }

    // ------------------------------------------------------------------ consultas

    /** Lotes con unidades de un producto, en el orden en que saldrian. */
    @Transactional
    public List<ProductLotDTO> lotsOf(Business business, Long productId) {
        Product product = productRepository.findByIdForUpdate(productId)
                .filter(p -> Boolean.TRUE.equals(p.getActive()))
                .filter(p -> p.getBusiness().getId().equals(business.getId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Producto no encontrado"));
        if (!tracks(product)) return List.of();
        // el stock se lee de la BD (no del cache de la sesion): las ventas lo descuentan con una consulta directa
        reconcile(product, productRepository.currentStock(productId));
        LocalDate today = LocalDate.now();
        List<ProductLot> lots = new ArrayList<>(lotRepository.findByProductAndRemainingQuantityGreaterThan(product, 0));
        lots.sort(OUT_ORDER);
        return lots.stream().map(l -> toDTO(l, today)).toList();
    }

    /** Alerta de vencimiento: lotes con unidades que ya vencieron o vencen en los proximos {@code days} dias. */
    @Transactional(readOnly = true)
    public List<ProductLotDTO> expiring(Business business, Integer days) {
        int window = days == null ? DEFAULT_ALERT_DAYS : Math.max(1, Math.min(days, MAX_ALERT_DAYS));
        LocalDate today = LocalDate.now();
        return lotRepository.findExpiring(business, today.plusDays(window)).stream()
                .filter(l -> Boolean.TRUE.equals(l.getProduct().getActive()) && tracks(l.getProduct()))
                .map(l -> toDTO(l, today))
                .toList();
    }

    /** Trazabilidad: de que lotes entro o salio un movimiento del Kardex. */
    @Transactional(readOnly = true)
    public List<LotUseDTO> lotsOfMovement(Business business, Long movementId) {
        InventoryMovement movement = movementRepository.findById(movementId)
                .filter(m -> m.getBusiness().getId().equals(business.getId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Movimiento no encontrado"));
        return movementLotRepository.findByMovement(movement).stream()
                .map(u -> toUseDTO(movement, u.getLot(), u.getQuantity()))
                .toList();
    }

    /** Trazabilidad: que movimientos tocaron un lote. */
    @Transactional(readOnly = true)
    public List<LotUseDTO> movementsOfLot(Business business, Long lotId) {
        ProductLot lot = lotRepository.findByIdAndBusiness(lotId, business)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Lote no encontrado"));
        return movementLotRepository.findByLot(lot).stream()
                .map(u -> toUseDTO(u.getMovement(), lot, u.getQuantity()))
                .toList();
    }

    // ------------------------------------------------------------------ utilidades

    private static boolean isExpired(ProductLot lot, LocalDate today) {
        return lot.getExpiryDate() != null && lot.getExpiryDate().isBefore(today);
    }

    private static ProductLotDTO toDTO(ProductLot lot, LocalDate today) {
        ProductLotDTO dto = new ProductLotDTO();
        dto.setId(lot.getId());
        dto.setProductId(lot.getProduct().getId());
        dto.setProductName(lot.getProduct().getName());
        dto.setSku(lot.getProduct().getSku());
        dto.setLotCode(lot.getLotCode());
        dto.setReceivedAt(lot.getReceivedAt());
        dto.setExpiryDate(lot.getExpiryDate());
        dto.setInitialQuantity(lot.getInitialQuantity());
        dto.setRemainingQuantity(lot.getRemainingQuantity());
        if (lot.getExpiryDate() == null) {
            dto.setStatus("SIN_VENCIMIENTO");
        } else {
            long left = ChronoUnit.DAYS.between(today, lot.getExpiryDate());
            dto.setDaysToExpiry(left);
            dto.setStatus(left < 0 ? "VENCIDO" : left <= WARNING_DAYS ? "POR_VENCER" : "VIGENTE");
        }
        return dto;
    }

    private static LotUseDTO toUseDTO(InventoryMovement movement, ProductLot lot, int quantity) {
        LotUseDTO dto = new LotUseDTO();
        dto.setMovementId(movement.getId());
        dto.setMovementType(movement.getType().name());
        dto.setReference(movement.getReference());
        dto.setMovementAt(movement.getCreatedAt());
        dto.setLotId(lot.getId());
        dto.setLotCode(lot.getLotCode());
        dto.setExpiryDate(lot.getExpiryDate());
        dto.setQuantity(quantity);
        return dto;
    }

    /** Recorta espacios y pasa a mayusculas; vacio equivale a "sin codigo". */
    private static String cleanCode(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String code = raw.trim().toUpperCase(Locale.ROOT);
        if (code.length() > MAX_CODE) throw bad("El codigo de lote no puede superar " + MAX_CODE + " caracteres");
        return code;
    }

    private static ResponseStatusException insufficient(int sellable, int expired, int requested) {
        return bad("Stock insuficiente en lotes vigentes: hay " + sellable + " sin vencer y se intenta sacar "
                + requested + (expired > 0 ? " (" + expired + " unidades ya vencieron y no se pueden vender)" : ""));
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
