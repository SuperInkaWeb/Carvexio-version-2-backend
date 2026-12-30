package com.saas.automotriz.repository;

import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.StockCount;
import com.saas.automotriz.model.StockCountStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface StockCountRepository extends JpaRepository<StockCount, Long> {

    List<StockCount> findByBusinessOrderByCreatedAtDescIdDesc(Business business);

    boolean existsByBusinessAndStatus(Business business, StockCountStatus status);
}
