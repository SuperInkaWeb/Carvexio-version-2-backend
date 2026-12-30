package com.saas.automotriz.repository;

import com.saas.automotriz.model.Product;
import com.saas.automotriz.model.Warehouse;
import com.saas.automotriz.model.WarehouseStock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface WarehouseStockRepository extends JpaRepository<WarehouseStock, Long> {

    Optional<WarehouseStock> findByWarehouseAndProduct(Warehouse warehouse, Product product);

    // Reparto de un producto: de donde hay mas a donde hay menos.
    List<WarehouseStock> findByProductOrderByQuantityDescIdAsc(Product product);

    // Productos con unidades en un almacen, por nombre.
    List<WarehouseStock> findByWarehouseAndQuantityGreaterThanOrderByProduct_NameAsc(Warehouse warehouse, Integer quantity);

    @Query("SELECT COALESCE(SUM(s.quantity), 0) FROM WarehouseStock s WHERE s.product = :product")
    long sumByProduct(@Param("product") Product product);

    @Query("SELECT COALESCE(SUM(s.quantity), 0) FROM WarehouseStock s WHERE s.warehouse = :warehouse")
    long sumByWarehouse(@Param("warehouse") Warehouse warehouse);

    @Query("SELECT COUNT(s) FROM WarehouseStock s WHERE s.warehouse = :warehouse AND s.quantity > 0")
    long countProductsInWarehouse(@Param("warehouse") Warehouse warehouse);

    /**
     * Para la lista de almacenes: por cada uno, unidades y productos con unidades, en UNA sola consulta
     * (evita preguntar almacen por almacen). Filas: (id del almacen, unidades, productos con unidades).
     */
    @Query("SELECT s.warehouse.id, COALESCE(SUM(s.quantity), 0), SUM(CASE WHEN s.quantity > 0 THEN 1 ELSE 0 END) "
            + "FROM WarehouseStock s WHERE s.warehouse.id IN :ids GROUP BY s.warehouse.id")
    List<Object[]> totalsByWarehouseIds(@Param("ids") Collection<Long> ids);
}
