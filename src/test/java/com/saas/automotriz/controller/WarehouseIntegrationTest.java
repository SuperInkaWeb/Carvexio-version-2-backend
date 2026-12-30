package com.saas.automotriz.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.BusinessMember;
import com.saas.automotriz.model.BusinessMemberStatus;
import com.saas.automotriz.model.BusinessRole;
import com.saas.automotriz.model.Role;
import com.saas.automotriz.model.User;
import com.saas.automotriz.repository.AuditLogRepository;
import com.saas.automotriz.repository.BusinessMemberRepository;
import com.saas.automotriz.repository.BusinessRepository;
import com.saas.automotriz.repository.ProductRepository;
import com.saas.automotriz.repository.WarehouseRepository;
import com.saas.automotriz.repository.UserRepository;
import com.saas.automotriz.service.Auth0ManagementService;
import com.saas.automotriz.service.EmailService;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * E3-06: multi-almacen y transferencias. El stock se reparte por almacen, un traslado resta en el origen
 * y suma en el destino, y la suma de los almacenes siempre es igual al stock total del producto.
 * Prueba hermetica: levanta su propio Postgres (Testcontainers).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@ActiveProfiles("test")
@Testcontainers
class WarehouseIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16");

    @TestConfiguration
    static class TestBeans {
        // Evita la validacion real de tokens (sin red). La autenticacion se inyecta en cada request.
        @Bean
        JwtDecoder jwtDecoder() {
            return token -> {
                throw new UnsupportedOperationException("JwtDecoder no usado en test");
            };
        }
    }

    @MockitoBean Auth0ManagementService auth0ManagementService;
    @MockitoBean EmailService emailService;

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired BusinessRepository businesses;
    @Autowired BusinessMemberRepository members;
    @Autowired ProductRepository products;
    @Autowired AuditLogRepository auditLogs;
    @Autowired WarehouseRepository warehouses;
    @Autowired EntityManagerFactory emf;

    private final ObjectMapper json = new ObjectMapper();

    private RequestPostProcessor ownerA;
    private RequestPostProcessor ownerB;
    private Business businessA;

    @BeforeEach
    void setUp() {
        ownerA = empresa("almacen-a@test.local", "Taller A");
        businessA = businesses.findByOwnerId(users.findFirstByEmailIgnoreCase("almacen-a@test.local").orElseThrow().getId()).orElseThrow();
        ownerB = empresa("almacen-b@test.local", "Taller B");
    }

    private RequestPostProcessor empresa(String email, String nombre) {
        User u = new User();
        u.setEmail(email);
        u.setName(nombre);
        u.setRole(Role.EMPRESA);
        u = users.save(u);
        Business b = new Business();
        b.setName(nombre);
        b.setOwner(u);
        businesses.save(b);
        return authentication(new UsernamePasswordAuthenticationToken(
                u, null, List.of(new SimpleGrantedAuthority("EMPRESA"))));
    }

    /** Un empleado de la empresa A con el rol interno indicado. */
    private RequestPostProcessor empleadoDeA(String email, BusinessRole rol) {
        User u = new User();
        u.setEmail(email);
        u.setName(email);
        u.setRole(Role.EMPRESA);
        u = users.save(u);
        BusinessMember m = new BusinessMember();
        m.setBusiness(businessA);
        m.setUser(u);
        m.setRole(rol);
        m.setStatus(BusinessMemberStatus.ACTIVE);
        members.save(m);
        return authentication(new UsernamePasswordAuthenticationToken(
                u, null, List.of(new SimpleGrantedAuthority("EMPRESA"))));
    }

    private long crearProducto(RequestPostProcessor dueno, String nombre, int stock) throws Exception {
        String res = mvc.perform(post("/api/products").with(dueno).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + nombre + "\",\"price\":10.0,\"stock\":" + stock + "}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return Long.parseLong(res.replaceAll(".*\"id\":(\\d+).*", "$1"));
    }

    private long crearAlmacen(RequestPostProcessor dueno, String nombre) throws Exception {
        String res = mvc.perform(post("/api/inventory/warehouses").with(dueno).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + nombre + "\",\"address\":\"Av. Lima 123\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return Long.parseLong(res.replaceAll(".*\"id\":(\\d+).*", "$1"));
    }

    private long principalDe(RequestPostProcessor dueno) throws Exception {
        String res = mvc.perform(get("/api/inventory/warehouses").with(dueno))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        for (JsonNode w : json.readTree(res)) {
            if (w.get("main").asBoolean()) return w.get("id").asLong();
        }
        throw new AssertionError("No hay almacen principal");
    }

    private ResultActions trasladar(RequestPostProcessor dueno, long producto, long origen, long destino, int cantidad) throws Exception {
        return mvc.perform(post("/api/inventory/transfers").with(dueno).contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\":" + producto + ",\"fromWarehouseId\":" + origen
                        + ",\"toWarehouseId\":" + destino + ",\"quantity\":" + cantidad + "}"));
    }

    private ResultActions mover(RequestPostProcessor dueno, long productId, String body) throws Exception {
        return mvc.perform(post("/api/inventory/" + productId + "/movements").with(dueno)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions reparto(RequestPostProcessor dueno, long productId) throws Exception {
        return mvc.perform(get("/api/inventory/" + productId + "/warehouses").with(dueno));
    }

    /** Cantidad del producto en un almacen, leida del reparto. */
    private int cantidadEn(RequestPostProcessor dueno, long productId, long warehouseId) throws Exception {
        JsonNode r = json.readTree(reparto(dueno, productId).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        for (JsonNode w : r.get("warehouses")) {
            if (w.get("warehouseId").asLong() == warehouseId) return w.get("quantity").asInt();
        }
        throw new AssertionError("El almacen " + warehouseId + " no aparece en el reparto");
    }

    /** La regla de oro: la suma de los almacenes es igual al stock total del producto. */
    private void assertCuadra(RequestPostProcessor dueno, long productId) throws Exception {
        JsonNode r = json.readTree(reparto(dueno, productId).andReturn().getResponse().getContentAsString());
        int suma = 0;
        for (JsonNode w : r.get("warehouses")) suma += w.get("quantity").asInt();
        assertThat(suma).as("suma de almacenes").isEqualTo(r.get("totalStock").asInt());
        assertThat(products.findById(productId).orElseThrow().getStock()).isEqualTo(r.get("totalStock").asInt());
    }

    private int stockDe(long productId) {
        return products.findById(productId).orElseThrow().getStock();
    }

    @Test
    void cadaEmpresaTieneSuAlmacenPrincipalDesdeElInicio() throws Exception {
        mvc.perform(get("/api/inventory/warehouses").with(ownerA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Principal"))
                .andExpect(jsonPath("$[0].main").value(true))
                .andExpect(jsonPath("$[0].active").value(true))
                .andExpect(jsonPath("$[0].units").value(0));
    }

    @Test
    void sePuedeCrearUnAlmacenPeroNoRepetirElNombre() throws Exception {
        mvc.perform(post("/api/inventory/warehouses").with(ownerA).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Norte\",\"address\":\"Av. Lima 123\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Norte"))
                .andExpect(jsonPath("$.address").value("Av. Lima 123"))
                .andExpect(jsonPath("$.main").value(false));
        mvc.perform(post("/api/inventory/warehouses").with(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"norte\"}")).andExpect(status().isConflict());
        mvc.perform(post("/api/inventory/warehouses").with(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"principal\"}")).andExpect(status().isConflict());
        mvc.perform(post("/api/inventory/warehouses").with(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"  \"}")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/inventory/warehouses").with(ownerA)).andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void sePuedeEditarElNombreDeUnAlmacen() throws Exception {
        long norte = crearAlmacen(ownerA, "Norte");
        crearAlmacen(ownerA, "Sur");
        mvc.perform(put("/api/inventory/warehouses/" + norte).with(ownerA).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Norte 2\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Norte 2"));
        mvc.perform(put("/api/inventory/warehouses/" + norte).with(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Sur\"}")).andExpect(status().isConflict());
    }

    @Test
    void unProductoNuevoQuedaTodoEnElPrincipal() throws Exception {
        long principal = principalDe(ownerA);
        long norte = crearAlmacen(ownerA, "Norte");
        long p = crearProducto(ownerA, "Bateria", 10);

        reparto(ownerA, p).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalStock").value(10))
                .andExpect(jsonPath("$.warehouses.length()").value(2));
        assertThat(cantidadEn(ownerA, p, principal)).isEqualTo(10);
        assertThat(cantidadEn(ownerA, p, norte)).isZero();
        assertCuadra(ownerA, p);
    }

    @Test
    void trasladarRestaEnElOrigenSumaEnElDestinoYNoCambiaElTotal() throws Exception {
        long principal = principalDe(ownerA);
        long norte = crearAlmacen(ownerA, "Norte");
        long p = crearProducto(ownerA, "Bateria", 10);

        mvc.perform(post("/api/inventory/transfers").with(ownerA).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + p + ",\"fromWarehouseId\":" + principal
                                + ",\"toWarehouseId\":" + norte + ",\"quantity\":4,\"note\":\"Reponer sucursal\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.quantity").value(4))
                .andExpect(jsonPath("$.fromWarehouseName").value("Principal"))
                .andExpect(jsonPath("$.toWarehouseName").value("Norte"))
                .andExpect(jsonPath("$.note").value("Reponer sucursal"))
                .andExpect(jsonPath("$.createdByEmail").value("almacen-a@test.local"));

        assertThat(cantidadEn(ownerA, p, principal)).isEqualTo(6);
        assertThat(cantidadEn(ownerA, p, norte)).isEqualTo(4);
        assertThat(stockDe(p)).isEqualTo(10);
        assertCuadra(ownerA, p);

        // El stock total no cambia, asi que el Kardex solo tiene el stock inicial.
        mvc.perform(get("/api/inventory/" + p + "/movements").with(ownerA))
                .andExpect(jsonPath("$.length()").value(1));

        mvc.perform(get("/api/inventory/warehouses/" + norte + "/stock").with(ownerA))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].productName").value("Bateria"))
                .andExpect(jsonPath("$[0].quantity").value(4));
        mvc.perform(get("/api/inventory/warehouses").with(ownerA))
                .andExpect(jsonPath("$[?(@.name=='Norte')].units").value(4))
                .andExpect(jsonPath("$[?(@.name=='Principal')].units").value(6));

        var entradas = auditLogs.findAll().stream().filter(a -> a.getAction().equals("INVENTORY_TRANSFER")).toList();
        assertThat(entradas).hasSize(1);
        assertThat(entradas.get(0).getTargetId()).isEqualTo(p);
        assertThat(entradas.get(0).getDetails()).contains("4 unidades").contains("Principal -> Norte");
    }

    @Test
    void sePuedeTrasladarDeVueltaYEntreDosAlmacenesNoPrincipales() throws Exception {
        long principal = principalDe(ownerA);
        long norte = crearAlmacen(ownerA, "Norte");
        long sur = crearAlmacen(ownerA, "Sur");
        long p = crearProducto(ownerA, "Bateria", 10);

        trasladar(ownerA, p, principal, norte, 6).andExpect(status().isCreated());
        trasladar(ownerA, p, norte, sur, 5).andExpect(status().isCreated());
        trasladar(ownerA, p, sur, principal, 2).andExpect(status().isCreated());

        assertThat(cantidadEn(ownerA, p, principal)).isEqualTo(6);
        assertThat(cantidadEn(ownerA, p, norte)).isEqualTo(1);
        assertThat(cantidadEn(ownerA, p, sur)).isEqualTo(3);
        assertCuadra(ownerA, p);
    }

    @Test
    void noSeTrasladaMasDeLoQueHayEnElOrigen() throws Exception {
        long principal = principalDe(ownerA);
        long norte = crearAlmacen(ownerA, "Norte");
        long p = crearProducto(ownerA, "Bateria", 10);

        trasladar(ownerA, p, principal, norte, 11).andExpect(status().isBadRequest());
        trasladar(ownerA, p, norte, principal, 1).andExpect(status().isBadRequest()); // en Norte no hay nada

        assertThat(cantidadEn(ownerA, p, principal)).isEqualTo(10);
        assertThat(cantidadEn(ownerA, p, norte)).isZero();
        mvc.perform(get("/api/inventory/transfers").with(ownerA)).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void validaLosDatosDelTraslado() throws Exception {
        long principal = principalDe(ownerA);
        long norte = crearAlmacen(ownerA, "Norte");
        long p = crearProducto(ownerA, "Bateria", 10);

        trasladar(ownerA, p, principal, norte, 0).andExpect(status().isBadRequest());
        trasladar(ownerA, p, principal, norte, -3).andExpect(status().isBadRequest());
        trasladar(ownerA, p, principal, principal, 1).andExpect(status().isBadRequest());
        mvc.perform(post("/api/inventory/transfers").with(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\":" + p + ",\"quantity\":1}")).andExpect(status().isBadRequest());
        trasladar(ownerA, p, principal, 999999, 1).andExpect(status().isNotFound());
        trasladar(ownerA, 999999, principal, norte, 1).andExpect(status().isNotFound());
    }

    @Test
    void lasSalidasTomanDelPrincipalYSiNoAlcanzaDeLosOtros() throws Exception {
        long principal = principalDe(ownerA);
        long norte = crearAlmacen(ownerA, "Norte");
        long p = crearProducto(ownerA, "Bateria", 10);
        trasladar(ownerA, p, principal, norte, 4).andExpect(status().isCreated()); // Principal 6, Norte 4

        // Una venta o salida de 3 sale del principal.
        mover(ownerA, p, "{\"type\":\"SALIDA\",\"quantity\":3}").andExpect(status().isOk());
        assertThat(cantidadEn(ownerA, p, principal)).isEqualTo(3);
        assertThat(cantidadEn(ownerA, p, norte)).isEqualTo(4);
        assertCuadra(ownerA, p);

        // Una salida de 5: 3 del principal y las 2 que faltan, de Norte.
        mover(ownerA, p, "{\"type\":\"SALIDA\",\"quantity\":5}").andExpect(status().isOk());
        assertThat(cantidadEn(ownerA, p, principal)).isZero();
        assertThat(cantidadEn(ownerA, p, norte)).isEqualTo(2);
        assertThat(stockDe(p)).isEqualTo(2);
        assertCuadra(ownerA, p);
    }

    @Test
    void lasEntradasYLosAjustesVanAlPrincipal() throws Exception {
        long principal = principalDe(ownerA);
        long norte = crearAlmacen(ownerA, "Norte");
        long p = crearProducto(ownerA, "Bateria", 10);
        trasladar(ownerA, p, principal, norte, 4).andExpect(status().isCreated()); // Principal 6, Norte 4

        mover(ownerA, p, "{\"type\":\"ENTRADA\",\"quantity\":5}").andExpect(status().isOk());
        assertThat(cantidadEn(ownerA, p, principal)).isEqualTo(11);
        assertThat(cantidadEn(ownerA, p, norte)).isEqualTo(4);
        assertCuadra(ownerA, p);

        mvc.perform(put("/api/inventory/" + p + "/stock").with(ownerA).param("quantity", "20")).andExpect(status().isOk());
        assertThat(cantidadEn(ownerA, p, principal)).isEqualTo(16);
        assertThat(cantidadEn(ownerA, p, norte)).isEqualTo(4);
        assertCuadra(ownerA, p);

        mvc.perform(put("/api/inventory/" + p + "/stock").with(ownerA).param("quantity", "3")).andExpect(status().isOk());
        assertThat(stockDe(p)).isEqualTo(3);
        assertCuadra(ownerA, p);
    }

    @Test
    void elConteoFisicoAplicadoTambienCuadraConLosAlmacenes() throws Exception {
        long principal = principalDe(ownerA);
        long norte = crearAlmacen(ownerA, "Norte");
        long p = crearProducto(ownerA, "Bateria", 10);
        trasladar(ownerA, p, principal, norte, 4).andExpect(status().isCreated());

        String res = mvc.perform(post("/api/inventory/counts").with(ownerA).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long conteo = Long.parseLong(res.replaceAll(".*\"id\":(\\d+).*", "$1"));
        mvc.perform(put("/api/inventory/counts/" + conteo + "/lines").with(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\":" + p + ",\"countedStock\":7}")).andExpect(status().isOk());
        mvc.perform(post("/api/inventory/counts/" + conteo + "/apply").with(ownerA)).andExpect(status().isOk());

        assertThat(stockDe(p)).isEqualTo(7);
        assertCuadra(ownerA, p);
    }

    @Test
    void elHistorialDeTrasladosSePuedeFiltrarPorProducto() throws Exception {
        long principal = principalDe(ownerA);
        long norte = crearAlmacen(ownerA, "Norte");
        long p1 = crearProducto(ownerA, "Bateria", 10);
        long p2 = crearProducto(ownerA, "Filtro", 10);
        trasladar(ownerA, p1, principal, norte, 1).andExpect(status().isCreated());
        trasladar(ownerA, p2, principal, norte, 2).andExpect(status().isCreated());
        trasladar(ownerA, p1, principal, norte, 3).andExpect(status().isCreated());

        mvc.perform(get("/api/inventory/transfers").with(ownerA))
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].quantity").value(3)); // el mas reciente primero
        mvc.perform(get("/api/inventory/transfers").param("productId", String.valueOf(p1)).with(ownerA))
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void soloSePuedeDesactivarUnAlmacenVacioQueNoSeaElPrincipal() throws Exception {
        long principal = principalDe(ownerA);
        long norte = crearAlmacen(ownerA, "Norte");
        long p = crearProducto(ownerA, "Bateria", 10);

        mvc.perform(post("/api/inventory/warehouses/" + principal + "/deactivate").with(ownerA))
                .andExpect(status().isConflict());

        trasladar(ownerA, p, principal, norte, 4).andExpect(status().isCreated());
        mvc.perform(post("/api/inventory/warehouses/" + norte + "/deactivate").with(ownerA))
                .andExpect(status().isConflict()); // todavia tiene 4

        trasladar(ownerA, p, norte, principal, 4).andExpect(status().isCreated());
        mvc.perform(post("/api/inventory/warehouses/" + norte + "/deactivate").with(ownerA))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));

        trasladar(ownerA, p, principal, norte, 1).andExpect(status().isConflict());
        reparto(ownerA, p).andExpect(jsonPath("$.warehouses.length()").value(1));
    }

    @Test
    void otraEmpresaNoVeNiTocaMisAlmacenesNiMisProductos() throws Exception {
        long principalA = principalDe(ownerA);
        long norteA = crearAlmacen(ownerA, "Norte");
        long p = crearProducto(ownerA, "Privado", 10);

        mvc.perform(get("/api/inventory/warehouses").with(ownerB))
                .andExpect(jsonPath("$.length()").value(1)); // solo su propio principal
        reparto(ownerB, p).andExpect(status().isNotFound());
        mvc.perform(get("/api/inventory/warehouses/" + norteA + "/stock").with(ownerB)).andExpect(status().isNotFound());
        mvc.perform(put("/api/inventory/warehouses/" + norteA).with(ownerB).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Mio\"}")).andExpect(status().isNotFound());
        mvc.perform(post("/api/inventory/warehouses/" + norteA + "/deactivate").with(ownerB)).andExpect(status().isNotFound());

        // B no puede mover mi producto ni usar mis almacenes.
        long principalB = principalDe(ownerB);
        long norteB = crearAlmacen(ownerB, "Norte"); // el mismo nombre en otra empresa si se permite
        trasladar(ownerB, p, principalB, norteB, 1).andExpect(status().isNotFound());
        trasladar(ownerB, p, principalA, norteA, 1).andExpect(status().isNotFound());
        long pB = crearProducto(ownerB, "De B", 5);
        trasladar(ownerB, pB, principalA, norteB, 1).andExpect(status().isNotFound());

        assertThat(cantidadEn(ownerA, p, principalA)).isEqualTo(10);
        mvc.perform(get("/api/inventory/transfers").with(ownerB)).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void soloAdministradorYAlmaceneroPuedenUsarAlmacenes() throws Exception {
        RequestPostProcessor almacenero = empleadoDeA("almacen@test.local", BusinessRole.ALMACENERO);
        RequestPostProcessor vendedor = empleadoDeA("ventas@test.local", BusinessRole.VENDEDOR);

        mvc.perform(get("/api/inventory/warehouses").with(vendedor)).andExpect(status().isForbidden());
        mvc.perform(post("/api/inventory/warehouses").with(vendedor).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Norte\"}")).andExpect(status().isForbidden());
        mvc.perform(get("/api/inventory/transfers").with(vendedor)).andExpect(status().isForbidden());

        long principal = principalDe(almacenero);
        long norte = crearAlmacen(almacenero, "Norte");
        long p = crearProducto(ownerA, "Bateria", 10);
        trasladar(vendedor, p, principal, norte, 1).andExpect(status().isForbidden());
        trasladar(almacenero, p, principal, norte, 1).andExpect(status().isCreated());
        assertCuadra(almacenero, p);
    }

    // ---------- la lista de almacenes (rendimiento) y el principal ----------

    @Test
    void laListaTraeLasUnidadesYLosProductosDeCadaAlmacen() throws Exception {
        long principal = principalDe(ownerA);
        long norte = crearAlmacen(ownerA, "Norte");
        crearAlmacen(ownerA, "Sur"); // queda vacio
        long p1 = crearProducto(ownerA, "Bateria", 10);
        crearProducto(ownerA, "Filtro", 5);
        trasladar(ownerA, p1, principal, norte, 10).andExpect(status().isCreated()); // todo p1 pasa al Norte

        mvc.perform(get("/api/inventory/warehouses").with(ownerA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].name").value("Principal"))
                .andExpect(jsonPath("$[0].units").value(5))
                .andExpect(jsonPath("$[0].productCount").value(1)) // p1 quedo en 0: no cuenta
                .andExpect(jsonPath("$[1].name").value("Norte"))
                .andExpect(jsonPath("$[1].units").value(10))
                .andExpect(jsonPath("$[1].productCount").value(1))
                .andExpect(jsonPath("$[2].name").value("Sur"))
                .andExpect(jsonPath("$[2].units").value(0))
                .andExpect(jsonPath("$[2].productCount").value(0));
    }

    @Test
    void laListaNoHaceMasConsultasAunqueHayaMasAlmacenes() throws Exception {
        crearProducto(ownerA, "Bateria", 10);
        Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        mvc.perform(get("/api/inventory/warehouses").with(ownerA)).andExpect(status().isOk()); // calentamiento

        stats.clear();
        mvc.perform(get("/api/inventory/warehouses").with(ownerA)).andExpect(status().isOk());
        long conUno = stats.getPrepareStatementCount();

        for (int i = 1; i <= 5; i++) crearAlmacen(ownerA, "Sucursal " + i);
        mvc.perform(get("/api/inventory/warehouses").with(ownerA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(6));

        stats.clear();
        mvc.perform(get("/api/inventory/warehouses").with(ownerA)).andExpect(status().isOk());
        long conSeis = stats.getPrepareStatementCount();

        assertThat(conSeis).as("consultas con 6 almacenes vs con 1").isEqualTo(conUno);
    }

    @Test
    void crearElPrincipalCuandoYaExisteNoFallaNiDuplica() throws Exception {
        principalDe(ownerA); // la primera vez lo crea
        // otra peticion que llega al mismo tiempo intenta crearlo: no debe dar error ni crear un segundo
        assertThat(warehouses.insertMainIfAbsent(businessA.getId(), "Principal")).isZero();
        mvc.perform(get("/api/inventory/warehouses").with(ownerA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].main").value(true));
    }

    @Test
    void sinPrincipalSeCreaUnoSoloAunqueSePidaVariasVeces() throws Exception {
        for (int i = 0; i < 3; i++) {
            mvc.perform(get("/api/inventory/warehouses").with(ownerA)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1));
        }
        assertThat(warehouses.findByBusinessAndMainTrue(businessA)).isPresent();
    }
}
