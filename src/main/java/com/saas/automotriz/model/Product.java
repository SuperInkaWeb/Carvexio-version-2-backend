package com.saas.automotriz.model;

import jakarta.persistence.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import java.math.BigDecimal;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
@Entity
@Table(name = "products")
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String name;
    private String description;  // nuevo
    private Double price;
    private Integer stock;

    // E3-03: stock minimo (alerta de reposicion) y maximo (tope de compra); ambos opcionales
    private Integer minStock;
    private Integer maxStock;

    // E3-08: si es true, el stock se reparte en lotes (con vencimiento) y las salidas siguen FEFO/FIFO.
    @Column(nullable = false)
    private Boolean trackLots = false;

    // E3-07: costo unitario (promedio ponderado de las entradas). Es dato interno: nunca sale en el JSON
    // de productos (el catalogo es publico); solo lo ve el reporte de valorizacion del administrador.
    @JsonIgnore
    @Column(precision = 14, scale = 4)
    private BigDecimal unitCost;

    private String category;     // nuevo - filtros, aceites, frenos, baterías, neumáticos
    private String brand;        // nuevo - marca del repuesto
    private String photoUrl;     // nuevo - para Fase 6 S3

    private Boolean active = true; // soft delete
    private String supplier; // nombre del proveedor

    // E3-01: codigo interno del negocio (unico por negocio entre productos activos)
    @Column(length = 64)
    private String sku;

    // E3-01: codigo de barras (EAN/UPC); puede repetirse, no es clave de negocio
    @Column(length = 64)
    private String barcode;

    // E3-02: vehiculos compatibles (marca / modelo / rango de anos)
    // Carga bajo demanda y por lotes: una consulta cada 50 productos, no una por producto.
    @ElementCollection(fetch = FetchType.LAZY)
    @BatchSize(size = 50)
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    @CollectionTable(name = "product_compatibilities", joinColumns = @JoinColumn(name = "product_id"))
    private List<ProductCompatibility> compatibilities = new ArrayList<>();

    private Boolean igv = false;
    private Boolean deliveryAvailable = false;
    @ManyToOne
    @JoinColumn(name = "business_id")
    private Business business;   // cambio: de Long a relación real

    @ManyToOne
    @JoinColumn(name = "local_id")
    private Branch branch;

    @CreationTimestamp
    private LocalDateTime createdAt;
}
