package com.saas.automotriz.repository;

import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.Product;
import com.saas.automotriz.model.ProductLot;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ProductLotRepository extends JpaRepository<ProductLot, Long> {

    /** Lotes del producto que todavia tienen unidades (el orden de salida lo decide el servicio). */
    List<ProductLot> findByProductAndRemainingQuantityGreaterThan(Product product, int quantity);

    Optional<ProductLot> findByProductAndLotCode(Product product, String lotCode);

    Optional<ProductLot> findByIdAndBusiness(Long id, Business business);

    /** Suma de unidades que quedan en los lotes del producto. */
    @Query("select coalesce(sum(l.remainingQuantity), 0) from ProductLot l where l.product = :product")
    long sumRemaining(@Param("product") Product product);

    /** Lotes con unidades que vencen hasta la fecha limite (los ya vencidos tambien entran). */
    @Query("""
            select l from ProductLot l join fetch l.product
            where l.business = :business and l.remainingQuantity > 0
              and l.expiryDate is not null and l.expiryDate <= :limit
            order by l.expiryDate asc, l.id asc
            """)
    List<ProductLot> findExpiring(@Param("business") Business business, @Param("limit") LocalDate limit);
}
