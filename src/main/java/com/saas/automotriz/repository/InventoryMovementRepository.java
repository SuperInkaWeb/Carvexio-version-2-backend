package com.saas.automotriz.repository;

import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.InventoryMovement;
import com.saas.automotriz.model.InventoryMovementType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface InventoryMovementRepository extends JpaRepository<InventoryMovement, Long> {

    // Kardex de un producto, del mas reciente al mas antiguo.
    List<InventoryMovement> findByBusinessAndProductIdOrderByCreatedAtDescIdDesc(
            Business business, Long productId, Pageable pageable);

    // Kardex de todo el negocio, con filtro opcional por tipo.
    @Query("SELECT m FROM InventoryMovement m WHERE m.business = :business "
            + "AND (:type IS NULL OR m.type = :type) ORDER BY m.createdAt DESC, m.id DESC")
    List<InventoryMovement> findByBusiness(@Param("business") Business business,
                                           @Param("type") InventoryMovementType type,
                                           Pageable pageable);
}
