package com.saas.automotriz.repository;

import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.Warehouse;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface WarehouseRepository extends JpaRepository<Warehouse, Long> {

    // El principal primero, luego por nombre.
    List<Warehouse> findByBusinessOrderByMainDescNameAsc(Business business);

    List<Warehouse> findByBusinessAndActiveTrueOrderByMainDescNameAsc(Business business);

    Optional<Warehouse> findByBusinessAndMainTrue(Business business);

    boolean existsByBusinessAndNameIgnoreCase(Business business, String name);

    /**
     * Crea el almacen principal de la empresa si no existe. Si otra peticion lo creo al mismo tiempo, no falla
     * (ON CONFLICT DO NOTHING) y devuelve 0: basta con volver a leerlo.
     */
    @Modifying
    @Query(value = "INSERT INTO warehouses (business_id, name, is_main, active, created_at) "
            + "VALUES (:businessId, :name, TRUE, TRUE, now()) ON CONFLICT DO NOTHING", nativeQuery = true)
    int insertMainIfAbsent(@Param("businessId") Long businessId, @Param("name") String name);
}
