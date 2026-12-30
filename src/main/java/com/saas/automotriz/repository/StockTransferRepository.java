package com.saas.automotriz.repository;

import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.StockTransfer;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface StockTransferRepository extends JpaRepository<StockTransfer, Long> {

    // Historial de traslados del negocio, del mas reciente al mas antiguo.
    List<StockTransfer> findByBusinessOrderByCreatedAtDescIdDesc(Business business, Pageable pageable);

    // Historial de traslados de un producto.
    List<StockTransfer> findByBusinessAndProductIdOrderByCreatedAtDescIdDesc(
            Business business, Long productId, Pageable pageable);
}
