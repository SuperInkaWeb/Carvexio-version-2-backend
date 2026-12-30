package com.saas.automotriz.service;

import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.Product;
import com.saas.automotriz.model.Warehouse;
import com.saas.automotriz.model.WarehouseStock;
import com.saas.automotriz.repository.WarehouseRepository;
import com.saas.automotriz.repository.WarehouseStockRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Mecanica del stock por almacen (E3-06). Mantiene la regla: la suma de los almacenes de un producto
 * es igual a su stock total ({@code Product.stock}).
 *
 * <p>Todo cambio de stock que no nombra un almacen (ventas, entradas, ajustes, conteos) se aplica al
 * almacen principal. Si una salida es mayor que lo que hay en el principal, el resto se descuenta de los
 * otros almacenes para que el total siempre cuadre y nunca quede nada negativo.
 */
@Service
@RequiredArgsConstructor
public class WarehouseStockService {

    private static final String MAIN_NAME = "Principal";

    private final WarehouseRepository warehouseRepository;
    private final WarehouseStockRepository stockRepository;

    /**
     * Almacen principal de la empresa; lo crea si todavia no existe (empresas nuevas).
     * Si dos peticiones lo crean a la vez, una gana y la otra solo lo vuelve a leer (sin error).
     */
    @Transactional
    public Warehouse getOrCreateMain(Business business) {
        return warehouseRepository.findByBusinessAndMainTrue(business).orElseGet(() -> {
            warehouseRepository.insertMainIfAbsent(business.getId(), MAIN_NAME);
            return warehouseRepository.findByBusinessAndMainTrue(business).orElseThrow(() -> new IllegalStateException(
                    "No se pudo crear el almacen principal de la empresa " + business.getId()));
        });
    }

    /**
     * Refleja en los almacenes un cambio del stock total del producto ({@code delta} = despues - antes).
     * Lo llama el Kardex cada vez que registra un movimiento.
     */
    @Transactional
    public void applyDelta(Product product, int delta) {
        if (delta == 0 || product.getBusiness() == null) return;
        Warehouse main = getOrCreateMain(product.getBusiness());
        WarehouseStock mainRow = rowOf(main, product);

        if (delta > 0) {
            mainRow.setQuantity(mainRow.getQuantity() + delta);
            stockRepository.save(mainRow);
            return;
        }

        int needed = -delta;
        int fromMain = Math.min(mainRow.getQuantity(), needed);
        mainRow.setQuantity(mainRow.getQuantity() - fromMain);
        stockRepository.save(mainRow);
        needed -= fromMain;

        // Lo que falte se toma de los otros almacenes, empezando por donde hay mas.
        for (WarehouseStock other : stockRepository.findByProductOrderByQuantityDescIdAsc(product)) {
            if (needed == 0) break;
            if (other.getId().equals(mainRow.getId()) || other.getQuantity() <= 0) continue;
            int take = Math.min(other.getQuantity(), needed);
            other.setQuantity(other.getQuantity() - take);
            stockRepository.save(other);
            needed -= take;
        }
    }

    /**
     * Si el total del producto y la suma de sus almacenes no coinciden (datos anteriores a E3-06),
     * la diferencia se asigna al principal. Se llama antes de mover stock entre almacenes.
     */
    @Transactional
    public void reconcile(Product product) {
        if (product.getBusiness() == null) return;
        int total = product.getStock() == null ? 0 : product.getStock();
        long sum = stockRepository.sumByProduct(product);
        if (total == sum) return;
        Warehouse main = getOrCreateMain(product.getBusiness());
        WarehouseStock mainRow = rowOf(main, product);
        long fixed = mainRow.getQuantity() + (total - sum);
        if (fixed < 0) return; // no se puede cuadrar sin dejar negativo: no se toca
        mainRow.setQuantity((int) fixed);
        stockRepository.save(mainRow);
    }

    /** Unidades del producto en un almacen (0 si no hay fila). */
    @Transactional(readOnly = true)
    public int quantityIn(Warehouse warehouse, Product product) {
        return stockRepository.findByWarehouseAndProduct(warehouse, product)
                .map(WarehouseStock::getQuantity).orElse(0);
    }

    /** Fila de stock de un producto en un almacen; la crea en 0 si no existe. */
    @Transactional
    public WarehouseStock rowOf(Warehouse warehouse, Product product) {
        return stockRepository.findByWarehouseAndProduct(warehouse, product).orElseGet(() -> {
            WarehouseStock row = new WarehouseStock();
            row.setWarehouse(warehouse);
            row.setProduct(product);
            row.setQuantity(0);
            return stockRepository.save(row);
        });
    }

    @Transactional(readOnly = true)
    public List<WarehouseStock> rowsOf(Product product) {
        return stockRepository.findByProductOrderByQuantityDescIdAsc(product);
    }
}
