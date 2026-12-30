package com.saas.automotriz.repository;

import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.Product;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ProductRepository extends JpaRepository<Product, Long> {
    List<Product> findByBusinessAndActiveTrue(Business business);
    long countByBusinessAndActiveTrue(Business business);
    List<Product> findByBusinessAndBranchIdAndActiveTrue(Business business, Long branchId);
    List<Product> findByCategoryIgnoreCaseAndActiveTrue(String category);
    List<Product> findByNameContainingIgnoreCaseAndActiveTrue(String name);
    // E3-01: el SKU debe ser unico por negocio (sin distinguir mayusculas) entre productos activos.
    boolean existsByBusinessAndSkuIgnoreCaseAndActiveTrueAndIdNot(Business business, String sku, Long id);

    // E3-01: busqueda por SKU (sin distinguir mayusculas) o codigo de barras exacto, dentro del negocio.
    // Usa lower(sku) y barcode, las mismas columnas de los indices de la migracion.
    @Query("SELECT p FROM Product p WHERE p.business = :business AND p.active = true AND (lower(p.sku) = lower(:code) OR p.barcode = :code)")
    List<Product> findByBusinessAndCode(@Param("business") Business business, @Param("code") String code);

    // E3-02: productos compatibles con un vehiculo, resuelto en la BD con un join a product_compatibilities.
    // make/model llegan ya en minusculas (usa el indice lower(make)); null = no filtrar por ese dato.
    // Modelo vacio en la compatibilidad = todos los modelos de la marca; anos vacios = sin limite.
    @Query("SELECT DISTINCT p.id FROM Product p JOIN p.compatibilities c WHERE p.active = true "
            + "AND (:make IS NULL OR lower(c.make) = :make) "
            + "AND (:model IS NULL OR c.model IS NULL OR lower(c.model) = :model) "
            + "AND (:year IS NULL OR ((c.yearFrom IS NULL OR c.yearFrom <= :year) AND (c.yearTo IS NULL OR c.yearTo >= :year)))")
    List<Long> findIdsByVehicle(@Param("make") String make, @Param("model") String model, @Param("year") Integer year);

    // Lo mismo, acotado a los productos de un negocio.
    @Query("SELECT DISTINCT p.id FROM Product p JOIN p.compatibilities c WHERE p.active = true AND p.business = :business "
            + "AND (:make IS NULL OR lower(c.make) = :make) "
            + "AND (:model IS NULL OR c.model IS NULL OR lower(c.model) = :model) "
            + "AND (:year IS NULL OR ((c.yearFrom IS NULL OR c.yearFrom <= :year) AND (c.yearTo IS NULL OR c.yearTo >= :year)))")
    List<Long> findIdsByVehicleInBusiness(@Param("business") Business business, @Param("make") String make,
                                          @Param("model") String model, @Param("year") Integer year);

    // E3-04: bloquea la fila del producto mientras dura la transaccion, para que dos movimientos
    // simultaneos no se pisen y el Kardex siempre cuadre. Solo usar dentro de @Transactional.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Product p WHERE p.id = :id")
    Optional<Product> findByIdForUpdate(@Param("id") Long id);

    // E3-04: stock actual leido de la BD (no del cache de la sesion).
    @Query("SELECT COALESCE(p.stock, 0) FROM Product p WHERE p.id = :id")
    int currentStock(@Param("id") Long id);

    List<Product> findByBrandIgnoreCaseAndActiveTrue(String brand);
    List<Product> findByPriceBetweenAndActiveTrue(Double minPrice, Double maxPrice);

    // Decremento atomico y condicional del stock: solo descuenta si hay suficiente.
    // Evita la condicion de carrera (overselling) en checkouts concurrentes (ID-005).
    // Devuelve el stock que quedo (RETURNING), o null si no alcanzaba y no se desconto nada;
    // asi no hace falta una lectura aparte para el Kardex.
    @Query(value = "UPDATE products SET stock = stock - :quantity WHERE id = :id AND stock >= :quantity RETURNING stock",
            nativeQuery = true)
    Integer decrementStock(@Param("id") Long id, @Param("quantity") int quantity);
}
