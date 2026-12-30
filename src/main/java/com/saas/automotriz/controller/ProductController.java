package com.saas.automotriz.controller;

import com.saas.automotriz.dto.CompatibilityDTO;
import com.saas.automotriz.dto.ProductDTO;
import com.saas.automotriz.request.ProductRequest;
import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.InventoryMovementType;
import com.saas.automotriz.model.Branch;
import com.saas.automotriz.model.Product;
import com.saas.automotriz.model.ProductCompatibility;
import com.saas.automotriz.model.User;
import com.saas.automotriz.repository.BranchRepository;
import com.saas.automotriz.repository.BusinessRepository;
import com.saas.automotriz.repository.ProductRepository;
import com.saas.automotriz.security.BusinessAccessGuard;
import com.saas.automotriz.service.CloudinaryService;
import com.saas.automotriz.service.InventoryMovementService;
import com.saas.automotriz.service.LotService;
import com.saas.automotriz.service.PlanLimitService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@RestController
@RequestMapping("/api/products")
@RequiredArgsConstructor
public class ProductController {

    private final ProductRepository productRepository;
    private final BusinessRepository businessRepository;
    private final CloudinaryService cloudinaryService;
    private final BranchRepository branchRepository;
    private final PlanLimitService planLimitService;
    private final BusinessAccessGuard accessGuard;
    private final InventoryMovementService inventoryMovementService;
    private final LotService lotService;

    // negocio ve sus productos
    @GetMapping("/my")
    public ResponseEntity<List<ProductDTO>> getMyProducts(@AuthenticationPrincipal User user,
                                                          @RequestParam(required = false) Long localId,
                                                          @RequestParam(required = false) String code,
                                                          @RequestParam(required = false) String make,
                                                          @RequestParam(required = false) String model,
                                                          @RequestParam(required = false) Integer year) {
        Business business = accessGuard.requireInventory(user);
        List<Product> list;
        if (code != null && !code.isBlank()) {
            // E3-01: ?code= busca por SKU o codigo de barras directo en la BD (usa los indices)
            list = productRepository.findByBusinessAndCode(business, code.trim());
            if (localId != null) {
                list = list.stream()
                        .filter(p -> p.getBranch() != null && localId.equals(p.getBranch().getId()))
                        .toList();
            }
        } else if (localId != null) {
            list = productRepository.findByBusinessAndBranchIdAndActiveTrue(business, localId);
        } else {
            list = productRepository.findByBusinessAndActiveTrue(business);
        }
        // E3-02: filtra los repuestos que sirven para un vehiculo (marca, modelo, ano)
        list = filterByVehicle(list, business, make, model, year);
        List<ProductDTO> products = list.stream().map(this::toDTO).toList();
        return ResponseEntity.ok(products);
    }

    // negocio crea producto
    @PostMapping
    @Transactional
    public ResponseEntity<ProductDTO> createProduct(@AuthenticationPrincipal User user,
                                                    @RequestBody ProductRequest request) {
        Business business = accessGuard.requireInventory(user);
        planLimitService.checkProductLimit(business, productRepository.countByBusinessAndActiveTrue(business), 1);
        Product product = new Product();
        product.setBusiness(business);
        product.setBranch(resolveOwnedBranch(request.getLocalId(), business));
        applyRequest(product, request);
        Product saved = productRepository.save(product);
        recordInitialStock(saved, user);
        return ResponseEntity.ok(toDTO(saved));
    }

    // negocio crea productos en lote
    @PostMapping("/bulk")
    @Transactional
    public ResponseEntity<List<ProductDTO>> createProductsBulk(@AuthenticationPrincipal User user,
                                                              @RequestBody List<ProductRequest> requests) {
        Business business = accessGuard.requireInventory(user);
        planLimitService.checkProductLimit(business, productRepository.countByBusinessAndActiveTrue(business), requests.size());
        // E3-01: dos productos del mismo lote no pueden compartir SKU (la BD aun no los ve)
        Set<String> skusInBatch = new HashSet<>();
        for (ProductRequest request : requests) {
            String sku = normalizeCode(request.getSku(), "SKU");
            if (sku != null && !skusInBatch.add(sku.toLowerCase(Locale.ROOT))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "SKU repetido en el lote: " + sku);
            }
        }
        List<Product> products = requests.stream().map(request -> {
            Product product = new Product();
            product.setBusiness(business);
            product.setBranch(resolveOwnedBranch(request.getLocalId(), business));
            applyRequest(product, request);
            return product;
        }).toList();
        List<Product> saved = productRepository.saveAll(products);
        saved.forEach(p -> recordInitialStock(p, user));
        return ResponseEntity.ok(saved.stream().map(this::toDTO).toList());
    }

    // negocio edita producto
    @PutMapping("/{id}")
    @Transactional
    public ResponseEntity<ProductDTO> updateProduct(@AuthenticationPrincipal User user,
                                                    @PathVariable Long id,
                                                    @RequestBody ProductRequest request) {
        // E3-04: se bloquea el producto para que el Kardex registre el stock real de antes y de despues
        Product product = productRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new RuntimeException("Producto no encontrado"));

        accessGuard.requireSameBusiness(accessGuard.requireInventory(user), product.getBusiness().getId());

        if (request.getLocalId() != null) {
            product.setBranch(resolveOwnedBranch(request.getLocalId(), product.getBusiness()));
        }
        int stockBefore = product.getStock() == null ? 0 : product.getStock();
        applyRequest(product, request);
        Product saved = productRepository.save(product);
        int stockAfter = saved.getStock() == null ? 0 : saved.getStock();
        inventoryMovementService.recordApplied(saved, stockBefore, stockAfter,
                InventoryMovementType.AJUSTE, "Edicion del producto", null, user);
        // E3-08: si el producto controla lotes (por ejemplo, se acaba de activar), los lotes se acomodan al
        // stock real aqui, al escribir; consultar los lotes no modifica nada.
        if (LotService.tracks(saved)) lotService.reconcile(saved, stockAfter);
        return ResponseEntity.ok(toDTO(saved));
    }

    // negocio elimina producto (soft delete)
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteProduct(@AuthenticationPrincipal User user,
                                              @PathVariable Long id) {
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Producto no encontrado"));

        accessGuard.requireSameBusiness(accessGuard.requireInventory(user), product.getBusiness().getId());

        product.setActive(false);
        productRepository.save(product);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/search")
    public ResponseEntity<List<ProductDTO>> searchProducts(
            @RequestParam(required = false) String name,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String brand,
            @RequestParam(required = false) Double minPrice,
            @RequestParam(required = false) Double maxPrice,
            @RequestParam(required = false) String make,
            @RequestParam(required = false) String model,
            @RequestParam(required = false) Integer year) {

        // E3-02: si piden un vehiculo, la BD calcula primero que productos sirven (join, con indice)
        Set<Long> vehicleIds = vehicleMatches(null, make, model, year);
        List<Product> results;

        if (name != null) {
            results = productRepository.findByNameContainingIgnoreCaseAndActiveTrue(name);
        } else if (category != null) {
            results = productRepository.findByCategoryIgnoreCaseAndActiveTrue(category);
        } else if (brand != null) {
            results = productRepository.findByBrandIgnoreCaseAndActiveTrue(brand);
        } else if (minPrice != null && maxPrice != null) {
            results = productRepository.findByPriceBetweenAndActiveTrue(minPrice, maxPrice);
        } else if (vehicleIds != null) {
            // Solo filtro por vehiculo: se parte directo de lo que la BD ya encontro
            results = productRepository.findAllById(vehicleIds);
        } else {
            results = productRepository.findAll()
                    .stream().filter(p -> p.getActive()).toList();
        }

        // E3-02: ademas del filtro principal, se puede acotar por vehiculo
        if (vehicleIds != null) {
            results = results.stream().filter(p -> vehicleIds.contains(p.getId())).toList();
        }
        return ResponseEntity.ok(results.stream().map(this::toDTO).toList());
    }

    @PutMapping("/{id}/photo")
    public ResponseEntity<ProductDTO> uploadPhoto(@AuthenticationPrincipal User user,
                                                  @PathVariable Long id,
                                                  @RequestParam MultipartFile file) {
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Producto no encontrado"));

        accessGuard.requireSameBusiness(accessGuard.requireInventory(user), product.getBusiness().getId());

        String url = cloudinaryService.uploadImage(file);
        product.setPhotoUrl(url);
        return ResponseEntity.ok(toDTO(productRepository.save(product)));
    }

    // PARA EL MARKETPLACE: Obtener productos de un negocio
    @GetMapping("/public/business/{businessId}")
    public ResponseEntity<List<ProductDTO>> getPublicProducts(@PathVariable Long businessId) {
        Business business = businessRepository.findById(businessId)
                .orElseThrow(() -> new RuntimeException("Negocio no encontrado"));

        List<ProductDTO> products = productRepository.findByBusinessAndActiveTrue(business)
                .stream().map(this::toDTO).toList();

        return ResponseEntity.ok(products);
    }


    // Resuelve la sucursal solo si pertenece al negocio; evita asignar el producto
    // a una sucursal ajena (ID-009). Devuelve null si no corresponde o no existe.
    private Branch resolveOwnedBranch(Long localId, Business business) {
        if (localId == null) return null;
        return branchRepository.findById(localId)
                .filter(b -> b.getBusiness().getId().equals(business.getId()))
                .orElse(null);
    }

    // E3-04: un producto nuevo con stock empieza su Kardex con una entrada de "stock inicial".
    private void recordInitialStock(Product product, User user) {
        int stock = product.getStock() == null ? 0 : product.getStock();
        inventoryMovementService.recordApplied(product, 0, stock, InventoryMovementType.ENTRADA, "Stock inicial", null, user);
    }

    private void applyRequest(Product product, ProductRequest r) {
        // E3-03: se valida antes de modificar nada, contra los valores que quedarian guardados
        validateStockLimits(r.getMinStock() != null ? r.getMinStock() : product.getMinStock(),
                r.getMaxStock() != null ? r.getMaxStock() : product.getMaxStock());
        // E3-02: la lista de compatibilidades se valida entera ANTES de modificar el producto
        List<ProductCompatibility> newCompatibilities =
                r.getCompatibilities() == null ? null : toCompatibilities(r.getCompatibilities());
        if (r.getName() != null) product.setName(r.getName());
        if (r.getDescription() != null) product.setDescription(r.getDescription());
        if (r.getPrice() != null) product.setPrice(r.getPrice());
        if (r.getStock() != null) product.setStock(r.getStock());
        if (r.getCategory() != null) product.setCategory(r.getCategory());
        if (r.getBrand() != null) product.setBrand(r.getBrand());
        if (r.getSupplier() != null) product.setSupplier(r.getSupplier());
        if (r.getSku() != null) {
            String sku = normalizeCode(r.getSku(), "SKU");
            if (sku != null && productRepository.existsByBusinessAndSkuIgnoreCaseAndActiveTrueAndIdNot(
                    product.getBusiness(), sku, product.getId() == null ? -1L : product.getId())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Ya existe un producto con el SKU " + sku);
            }
            product.setSku(sku);
        }
        if (r.getBarcode() != null) product.setBarcode(normalizeCode(r.getBarcode(), "codigo de barras"));
        if (r.getMinStock() != null) product.setMinStock(r.getMinStock());
        if (r.getMaxStock() != null) product.setMaxStock(r.getMaxStock());
        if (newCompatibilities != null) {
            product.getCompatibilities().clear();
            product.getCompatibilities().addAll(newCompatibilities);
        }
        if (r.getIgv() != null) product.setIgv(r.getIgv());
        if (r.getDeliveryAvailable() != null) product.setDeliveryAvailable(r.getDeliveryAvailable());
        if (r.getTrackLots() != null) product.setTrackLots(r.getTrackLots());
    }

    // E3-01: recorta espacios; vacio equivale a "sin codigo"; maximo 64 caracteres.
    private String normalizeCode(String value, String label) {
        if (value == null) return null;
        String clean = value.trim();
        if (clean.isEmpty()) return null;
        if (clean.length() > 64) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El " + label + " no puede superar 64 caracteres");
        }
        return clean;
    }

    // E3-03: minimo y maximo no pueden ser negativos y el minimo no puede superar al maximo.
    private void validateStockLimits(Integer min, Integer max) {
        if ((min != null && min < 0) || (max != null && max < 0)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El stock minimo y maximo no pueden ser negativos");
        }
        if (min != null && max != null && min > max) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El stock minimo no puede ser mayor que el maximo");
        }
    }

    // E3-02: valida y limpia la lista de compatibilidades recibida.
    private List<ProductCompatibility> toCompatibilities(List<CompatibilityDTO> items) {
        if (items.size() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Maximo 100 compatibilidades por producto");
        }
        Set<String> seen = new HashSet<>();
        List<ProductCompatibility> result = new java.util.ArrayList<>();
        for (CompatibilityDTO item : items) {
            if (item == null) continue;
            String make = item.getMake() == null ? "" : item.getMake().trim();
            if (make.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cada compatibilidad necesita la marca del vehiculo");
            }
            String model = item.getModel() == null ? "" : item.getModel().trim();
            if (make.length() > 60 || model.length() > 60) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Marca y modelo no pueden superar 60 caracteres");
            }
            Integer from = item.getYearFrom();
            Integer to = item.getYearTo();
            if ((from != null && (from < 1900 || from > 2100)) || (to != null && (to < 1900 || to > 2100))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El ano debe estar entre 1900 y 2100");
            }
            if (from != null && to != null && from > to) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El ano inicial no puede ser mayor que el final");
            }
            String key = make.toLowerCase(Locale.ROOT) + "|" + model.toLowerCase(Locale.ROOT) + "|" + from + "|" + to;
            if (!seen.add(key)) continue; // repetida: se ignora
            ProductCompatibility pc = new ProductCompatibility();
            pc.setMake(make);
            pc.setModel(model.isEmpty() ? null : model);
            pc.setYearFrom(from);
            pc.setYearTo(to);
            result.add(pc);
        }
        return result;
    }

    // E3-02: un producto sirve para el vehiculo si alguna compatibilidad coincide en
    // marca, modelo (vacio = todos) y ano (dentro del rango). Sin filtros devuelve todo.
    // Quien decide es la BD (join a product_compatibilities), no un filtro en memoria.
    private List<Product> filterByVehicle(List<Product> list, Business business, String make, String model, Integer year) {
        Set<Long> ids = vehicleMatches(business, make, model, year);
        if (ids == null) return list;
        return list.stream().filter(p -> ids.contains(p.getId())).toList();
    }

    // Ids de los productos compatibles con el vehiculo pedido; null si no se pidio ningun filtro.
    // Con business, solo los de ese negocio.
    private Set<Long> vehicleMatches(Business business, String make, String model, Integer year) {
        boolean hasMake = make != null && !make.isBlank();
        boolean hasModel = model != null && !model.isBlank();
        if (!hasMake && !hasModel && year == null) return null;
        String wantedMake = hasMake ? make.trim().toLowerCase(Locale.ROOT) : null;
        String wantedModel = hasModel ? model.trim().toLowerCase(Locale.ROOT) : null;
        List<Long> ids = business == null
                ? productRepository.findIdsByVehicle(wantedMake, wantedModel, year)
                : productRepository.findIdsByVehicleInBusiness(business, wantedMake, wantedModel, year);
        return new HashSet<>(ids);
    }

    private static boolean isLowStock(Product p) {
        return p.getMinStock() != null && (p.getStock() == null ? 0 : p.getStock()) <= p.getMinStock();
    }

    private static Integer reorderQuantity(Product p) {
        if (p.getMaxStock() == null) return null;
        int missing = p.getMaxStock() - (p.getStock() == null ? 0 : p.getStock());
        return missing > 0 ? missing : 0;
    }

    private ProductDTO toDTO(Product p) {
        ProductDTO dto = new ProductDTO();
        dto.setId(p.getId());
        dto.setName(p.getName());
        dto.setDescription(p.getDescription());
        dto.setPrice(p.getPrice());
        dto.setStock(p.getStock());
        dto.setMinStock(p.getMinStock());
        dto.setMaxStock(p.getMaxStock());
        dto.setLowStock(isLowStock(p));
        dto.setReorderQuantity(reorderQuantity(p));
        dto.setCategory(p.getCategory());
        dto.setBrand(p.getBrand());
        dto.setSku(p.getSku());
        dto.setBarcode(p.getBarcode());
        dto.setPhotoUrl(p.getPhotoUrl());
        dto.setBusinessId(p.getBusiness().getId());
        dto.setBusinessName(p.getBusiness().getName());
        dto.setIgv(p.getIgv());
        dto.setDeliveryAvailable(Boolean.TRUE.equals(p.getDeliveryAvailable()));
        dto.setTrackLots(Boolean.TRUE.equals(p.getTrackLots()));
        if (p.getBranch() != null) dto.setLocalId(p.getBranch().getId());
        for (ProductCompatibility pc : p.getCompatibilities()) {
            CompatibilityDTO item = new CompatibilityDTO();
            item.setMake(pc.getMake());
            item.setModel(pc.getModel());
            item.setYearFrom(pc.getYearFrom());
            item.setYearTo(pc.getYearTo());
            dto.getCompatibilities().add(item);
        }
        return dto;
    }
}
