package com.saas.automotriz.repository;

import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.Warehouse;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface WarehouseRepository extends JpaRepository<Warehouse, Long> {

    // El principal primero, luego por nombre.
    List<Warehouse> findByBusinessOrderByMainDescNameAsc(Business business);

    List<Warehouse> findByBusinessAndActiveTrueOrderByMainDescNameAsc(Business business);

    Optional<Warehouse> findByBusinessAndMainTrue(Business business);

    boolean existsByBusinessAndNameIgnoreCase(Business business, String name);
}
