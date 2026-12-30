package com.saas.automotriz.repository;

import com.saas.automotriz.model.StockCount;
import com.saas.automotriz.model.StockCountLine;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface StockCountLineRepository extends JpaRepository<StockCountLine, Long> {

    List<StockCountLine> findByStockCountOrderByProductIdAsc(StockCount stockCount);

    Optional<StockCountLine> findByStockCountAndProductId(StockCount stockCount, Long productId);

    /**
     * Para la lista de conteos: por cada conteo, cuantas lineas tiene y cuantas tienen diferencia, en UNA sola consulta
     * (evita cargar las lineas de cada conteo). Filas: (id del conteo, lineas, lineas con diferencia).
     */
    @Query("SELECT l.stockCount.id, COUNT(l), SUM(CASE WHEN l.countedStock <> l.systemStock THEN 1 ELSE 0 END) "
            + "FROM StockCountLine l WHERE l.stockCount.id IN :ids GROUP BY l.stockCount.id")
    List<Object[]> countersByStockCountIds(@Param("ids") Collection<Long> ids);
}
