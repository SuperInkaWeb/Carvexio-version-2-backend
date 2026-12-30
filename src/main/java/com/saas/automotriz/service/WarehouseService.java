package com.saas.automotriz.service;

import com.saas.automotriz.dto.ProductDistributionDTO;
import com.saas.automotriz.dto.StockTransferDTO;
import com.saas.automotriz.dto.WarehouseDTO;
import com.saas.automotriz.dto.WarehouseStockDTO;
import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.Product;
import com.saas.automotriz.model.StockTransfer;
import com.saas.automotriz.model.User;
import com.saas.automotriz.model.Warehouse;
import com.saas.automotriz.model.WarehouseStock;
import com.saas.automotriz.repository.ProductRepository;
import com.saas.automotriz.repository.StockTransferRepository;
import com.saas.automotriz.repository.WarehouseRepository;
import com.saas.automotriz.repository.WarehouseStockRepository;
import com.saas.automotriz.request.StockTransferRequest;
import com.saas.automotriz.request.WarehouseRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.HashMap;

/**
 * Multi-almacen y transferencias (E3-06). Los almacenes de una empresa reparten el stock de cada
 * producto; un traslado resta unidades en el origen y las suma en el destino, todo en una sola
 * transaccion. El stock total del producto no cambia con un traslado.
 */
@Service
@RequiredArgsConstructor
public class WarehouseService {

    private static final int MAX_QUANTITY = 1_000_000;
    private static final int MAX_NAME = 100;
    private static final int MAX_ADDRESS = 255;
    private static final int MAX_NOTE = 255;
    private static final int DEFAULT_LIMIT = 100;
    private static final int MAX_LIMIT = 500;

    private final WarehouseRepository warehouseRepository;
    private final WarehouseStockRepository stockRepository;
    private final StockTransferRepository transferRepository;
    private final ProductRepository productRepository;
    private final WarehouseStockService warehouseStockService;
    private final AuditService auditService;

    // ---------------------------------------------------------------------
    // Almacenes
    // ---------------------------------------------------------------------

    @Transactional
    public List<WarehouseDTO> list(Business business) {
        warehouseStockService.getOrCreateMain(business);
        List<Warehouse> warehouses = warehouseRepository.findByBusinessOrderByMainDescNameAsc(business);
        // Una sola consulta agrupada con las unidades y productos de todos los almacenes.
        Map<Long, long[]> totals = new HashMap<>();
        if (!warehouses.isEmpty()) {
            for (Object[] row : stockRepository.totalsByWarehouseIds(warehouses.stream().map(Warehouse::getId).toList())) {
                totals.put((Long) row[0], new long[]{((Number) row[1]).longValue(), ((Number) row[2]).longValue()});
            }
        }
        return warehouses.stream().map(w -> {
            long[] t = totals.getOrDefault(w.getId(), new long[]{0, 0});
            WarehouseDTO dto = header(w);
            dto.setUnits(t[0]);
            dto.setProductCount(t[1]);
            return dto;
        }).toList();
    }

    @Transactional
    public WarehouseDTO create(Business business, WarehouseRequest request) {
        warehouseStockService.getOrCreateMain(business);
        String name = cleanName(request);
        if (warehouseRepository.existsByBusinessAndNameIgnoreCase(business, name)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ya existe un almacen con ese nombre");
        }
        Warehouse warehouse = new Warehouse();
        warehouse.setBusiness(business);
        warehouse.setName(name);
        warehouse.setAddress(cleanAddress(request.getAddress()));
        warehouse.setMain(false);
        warehouse.setActive(true);
        return toDTO(warehouseRepository.save(warehouse));
    }

    @Transactional
    public WarehouseDTO update(Business business, Long warehouseId, WarehouseRequest request) {
        Warehouse warehouse = findOwn(business, warehouseId);
        String name = cleanName(request);
        if (!name.equalsIgnoreCase(warehouse.getName())
                && warehouseRepository.existsByBusinessAndNameIgnoreCase(business, name)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ya existe un almacen con ese nombre");
        }
        warehouse.setName(name);
        warehouse.setAddress(cleanAddress(request.getAddress()));
        return toDTO(warehouseRepository.save(warehouse));
    }

    /** Desactiva un almacen: no puede ser el principal ni tener unidades. */
    @Transactional
    public WarehouseDTO deactivate(Business business, Long warehouseId) {
        Warehouse warehouse = findOwn(business, warehouseId);
        if (Boolean.TRUE.equals(warehouse.getMain())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El almacen principal no se puede desactivar");
        }
        if (stockRepository.sumByWarehouse(warehouse) > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "El almacen todavia tiene productos: trasladelos antes de desactivarlo");
        }
        warehouse.setActive(false);
        return toDTO(warehouseRepository.save(warehouse));
    }

    /** Productos con unidades en un almacen. */
    @Transactional(readOnly = true)
    public List<WarehouseStockDTO> stockOf(Business business, Long warehouseId) {
        Warehouse warehouse = findOwn(business, warehouseId);
        return stockRepository.findByWarehouseAndQuantityGreaterThanOrderByProduct_NameAsc(warehouse, 0).stream()
                .map(WarehouseService::toDTO).toList();
    }

    /** Como esta repartido el stock de un producto entre los almacenes activos. */
    @Transactional(readOnly = true)
    public ProductDistributionDTO distribution(Business business, Long productId) {
        Product product = findOwnProduct(business, productId);
        int total = product.getStock() == null ? 0 : product.getStock();
        List<WarehouseStock> rows = stockRepository.findByProductOrderByQuantityDescIdAsc(product);
        long sum = rows.stream().mapToLong(WarehouseStock::getQuantity).sum();

        List<ProductDistributionDTO.Entry> entries = warehouseRepository
                .findByBusinessAndActiveTrueOrderByMainDescNameAsc(business).stream().map(w -> {
                    int qty = rows.stream().filter(r -> r.getWarehouse().getId().equals(w.getId()))
                            .mapToInt(WarehouseStock::getQuantity).sum();
                    // Datos anteriores a E3-06 sin cuadrar: la diferencia se muestra en el principal.
                    if (Boolean.TRUE.equals(w.getMain()) && total > sum) qty += (int) (total - sum);
                    ProductDistributionDTO.Entry e = new ProductDistributionDTO.Entry();
                    e.setWarehouseId(w.getId());
                    e.setWarehouseName(w.getName());
                    e.setMain(Boolean.TRUE.equals(w.getMain()));
                    e.setQuantity(qty);
                    return e;
                }).toList();

        ProductDistributionDTO dto = new ProductDistributionDTO();
        dto.setProductId(product.getId());
        dto.setProductName(product.getName());
        dto.setTotalStock(total);
        dto.setWarehouses(entries);
        return dto;
    }

    // ---------------------------------------------------------------------
    // Traslados
    // ---------------------------------------------------------------------

    @Transactional
    public StockTransferDTO transfer(Business business, StockTransferRequest request, User user) {
        if (request == null || request.getProductId() == null
                || request.getFromWarehouseId() == null || request.getToWarehouseId() == null) {
            throw bad("Indique el producto, el almacen de origen y el de destino");
        }
        Integer quantity = request.getQuantity();
        if (quantity == null || quantity <= 0 || quantity > MAX_QUANTITY) {
            throw bad("Indique una cantidad valida (1 a " + MAX_QUANTITY + ")");
        }
        if (request.getFromWarehouseId().equals(request.getToWarehouseId())) {
            throw bad("El almacen de origen y el de destino deben ser distintos");
        }
        String note = cleanNote(request.getNote());

        Warehouse from = findOwn(business, request.getFromWarehouseId());
        Warehouse to = findOwn(business, request.getToWarehouseId());
        if (!Boolean.TRUE.equals(from.getActive()) || !Boolean.TRUE.equals(to.getActive())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No se puede trasladar desde o hacia un almacen desactivado");
        }

        // Se bloquea el producto: un traslado y una venta del mismo producto no se pisan.
        Product product = productRepository.findByIdForUpdate(request.getProductId())
                .filter(p -> Boolean.TRUE.equals(p.getActive()))
                .filter(p -> p.getBusiness().getId().equals(business.getId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Producto no encontrado"));

        warehouseStockService.reconcile(product);
        int available = warehouseStockService.quantityIn(from, product);
        if (quantity > available) {
            throw bad("Stock insuficiente en " + from.getName() + ": hay " + available
                    + " y se intenta trasladar " + quantity);
        }

        WarehouseStock fromRow = warehouseStockService.rowOf(from, product);
        WarehouseStock toRow = warehouseStockService.rowOf(to, product);
        fromRow.setQuantity(fromRow.getQuantity() - quantity);
        toRow.setQuantity(toRow.getQuantity() + quantity);
        stockRepository.save(fromRow);
        stockRepository.save(toRow);

        StockTransfer transfer = new StockTransfer();
        transfer.setBusiness(business);
        transfer.setProduct(product);
        transfer.setFromWarehouse(from);
        transfer.setToWarehouse(to);
        transfer.setQuantity(quantity);
        transfer.setNote(note);
        if (user != null) {
            transfer.setCreatedById(user.getId());
            transfer.setCreatedByEmail(user.getEmail());
        }
        StockTransfer saved = transferRepository.save(transfer);

        auditService.log(user, "INVENTORY_TRANSFER", "PRODUCT", product.getId(),
                quantity + " unidades: " + from.getName() + " -> " + to.getName()
                        + (note != null ? " (" + note + ")" : ""));
        return toDTO(saved);
    }

    @Transactional(readOnly = true)
    public List<StockTransferDTO> transfers(Business business, Long productId, Integer limit) {
        PageRequest page = PageRequest.of(0, limit == null ? DEFAULT_LIMIT : Math.max(1, Math.min(limit, MAX_LIMIT)));
        List<StockTransfer> list = productId == null
                ? transferRepository.findByBusinessOrderByCreatedAtDescIdDesc(business, page)
                : transferRepository.findByBusinessAndProductIdOrderByCreatedAtDescIdDesc(business, productId, page);
        return list.stream().map(WarehouseService::toDTO).toList();
    }

    // ---------------------------------------------------------------------

    /** Un almacen de otra empresa responde 404 (no se revela que existe). */
    private Warehouse findOwn(Business business, Long warehouseId) {
        return warehouseRepository.findById(warehouseId)
                .filter(w -> w.getBusiness().getId().equals(business.getId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Almacen no encontrado"));
    }

    private Product findOwnProduct(Business business, Long productId) {
        return productRepository.findById(productId)
                .filter(p -> Boolean.TRUE.equals(p.getActive()))
                .filter(p -> p.getBusiness().getId().equals(business.getId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Producto no encontrado"));
    }

    /** Un almacen con sus totales (para uno solo: crear, editar, desactivar). */
    private WarehouseDTO toDTO(Warehouse w) {
        WarehouseDTO dto = header(w);
        dto.setUnits(stockRepository.sumByWarehouse(w));
        dto.setProductCount(stockRepository.countProductsInWarehouse(w));
        return dto;
    }

    /** Los datos del almacen sin sus totales. */
    private static WarehouseDTO header(Warehouse w) {
        WarehouseDTO dto = new WarehouseDTO();
        dto.setId(w.getId());
        dto.setName(w.getName());
        dto.setAddress(w.getAddress());
        dto.setMain(Boolean.TRUE.equals(w.getMain()));
        dto.setActive(Boolean.TRUE.equals(w.getActive()));
        return dto;
    }

    private static WarehouseStockDTO toDTO(WarehouseStock s) {
        WarehouseStockDTO dto = new WarehouseStockDTO();
        dto.setProductId(s.getProduct().getId());
        dto.setProductName(s.getProduct().getName());
        dto.setSku(s.getProduct().getSku());
        dto.setQuantity(s.getQuantity());
        return dto;
    }

    private static StockTransferDTO toDTO(StockTransfer t) {
        StockTransferDTO dto = new StockTransferDTO();
        dto.setId(t.getId());
        dto.setProductId(t.getProduct().getId());
        dto.setProductName(t.getProduct().getName());
        dto.setSku(t.getProduct().getSku());
        dto.setFromWarehouseId(t.getFromWarehouse().getId());
        dto.setFromWarehouseName(t.getFromWarehouse().getName());
        dto.setToWarehouseId(t.getToWarehouse().getId());
        dto.setToWarehouseName(t.getToWarehouse().getName());
        dto.setQuantity(t.getQuantity());
        dto.setNote(t.getNote());
        dto.setCreatedByEmail(t.getCreatedByEmail());
        dto.setCreatedAt(t.getCreatedAt());
        return dto;
    }

    private static String cleanName(WarehouseRequest request) {
        String name = request == null || request.getName() == null ? "" : request.getName().trim();
        if (name.isEmpty()) throw bad("Indique el nombre del almacen");
        if (name.length() > MAX_NAME) throw bad("El nombre no puede superar " + MAX_NAME + " caracteres");
        return name;
    }

    private static String cleanAddress(String address) {
        if (address == null || address.isBlank()) return null;
        String trimmed = address.trim();
        if (trimmed.length() > MAX_ADDRESS) throw bad("La direccion no puede superar " + MAX_ADDRESS + " caracteres");
        return trimmed;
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
