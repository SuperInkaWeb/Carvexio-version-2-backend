package com.saas.automotriz.repository;

import com.saas.automotriz.model.StockCount;
import com.saas.automotriz.model.StockCountLine;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface StockCountLineRepository extends JpaRepository<StockCountLine, Long> {

    List<StockCountLine> findByStockCountOrderByProductIdAsc(StockCount stockCount);

    Optional<StockCountLine> findByStockCountAndProductId(StockCount stockCount, Long productId);
}
