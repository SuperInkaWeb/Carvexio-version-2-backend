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
import com.saas.automotriz.repository.UserRepository;
import com.saas.automotriz.service.Auth0ManagementService;
import com.saas.automotriz.service.EmailService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceContext;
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

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * E3-07: valoracion de existencias a costo promedio ponderado. Las entradas con costo alimentan el costo
 * del producto, el reporte multiplica unidades por costo, y el costo es informacion solo del administrador.
 * Prueba hermetica: levanta su propio Postgres (Testcontainers).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@ActiveProfiles("test")
@Testcontainers
class ValuationIntegrationTest {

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
    @Autowired AuditLogRepository auditLogs;
    @Autowired EntityManagerFactory emf;
    @PersistenceContext EntityManager em;

    private final ObjectMapper json = new ObjectMapper();

    private RequestPostProcessor ownerA;
    private RequestPostProcessor ownerB;
    private Business businessA;

    @BeforeEach
    void setUp() {
        ownerA = empresa("valor-a@test.local", "Taller A");
        businessA = businesses.findByOwnerId(users.findFirstByEmailIgnoreCase("valor-a@test.local").orElseThrow().getId()).orElseThrow();
        ownerB = empresa("valor-b@test.local", "Taller B");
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

    private ResultActions mover(RequestPostProcessor dueno, long productId, String body) throws Exception {
        return mvc.perform(post("/api/inventory/" + productId + "/movements").with(dueno)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions entrada(RequestPostProcessor dueno, long productId, int cantidad, String costo) throws Exception {
        return mover(dueno, productId, "{\"type\":\"ENTRADA\",\"quantity\":" + cantidad
                + (costo == null ? "" : ",\"unitCost\":" + costo) + "}");
    }

    private ResultActions ponerCosto(RequestPostProcessor dueno, long productId, String costoJson) throws Exception {
        return mvc.perform(put("/api/inventory/" + productId + "/cost").with(dueno)
                .contentType(MediaType.APPLICATION_JSON).content("{\"unitCost\":" + costoJson + "}"));
    }

    private JsonNode reporte(RequestPostProcessor dueno, Long warehouseId) throws Exception {
        var req = get("/api/inventory/valuation").with(dueno);
        if (warehouseId != null) req = req.param("warehouseId", String.valueOf(warehouseId));
        return json.readTree(mvc.perform(req).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private static JsonNode item(JsonNode reporte, long productId) {
        for (JsonNode i : reporte.get("items")) if (i.get("productId").asLong() == productId) return i;
        throw new AssertionError("El producto " + productId + " no esta en el reporte");
    }

    private static void assertDinero(JsonNode nodo, String esperado) {
        assertThat(new BigDecimal(nodo.asText())).isEqualByComparingTo(esperado);
    }

    @Test
    void lasEntradasConCostoDanElPromedioPonderado() throws Exception {
        long p = crearProducto(ownerA, "Aceite", 0);
        entrada(ownerA, p, 10, "20").andExpect(status().isOk());
        entrada(ownerA, p, 10, "30").andExpect(status().isOk()); // 10 a 20 + 10 a 30 = 20 a 25

        JsonNode r = reporte(ownerA, null);
        assertThat(r.get("method").asText()).isEqualTo("PROMEDIO_PONDERADO");
        assertDinero(item(r, p).get("unitCost"), "25");
        assertThat(item(r, p).get("quantity").asInt()).isEqualTo(20);
        assertDinero(item(r, p).get("value"), "500");
        assertDinero(r.get("totalValue"), "500");
        assertThat(r.get("valuedProducts").asInt()).isEqualTo(1);
        assertThat(r.get("productsWithoutCost").asInt()).isZero();
    }

    @Test
    void elPromedioSeRedondeaACuatroDecimales() throws Exception {
        long p = crearProducto(ownerA, "Filtro", 0);
        entrada(ownerA, p, 2, "10").andExpect(status().isOk());
        entrada(ownerA, p, 1, "11").andExpect(status().isOk()); // 31 / 3 = 10.3333

        JsonNode r = reporte(ownerA, null);
        assertDinero(item(r, p).get("unitCost"), "10.3333");
        assertDinero(item(r, p).get("value"), "31.00"); // 3 x 10.3333 = 30.9999 -> 31.00
    }

    @Test
    void unaSalidaNoCambiaElCostoPeroSiElValor() throws Exception {
        long p = crearProducto(ownerA, "Aceite", 0);
        entrada(ownerA, p, 10, "20").andExpect(status().isOk());
        entrada(ownerA, p, 10, "30").andExpect(status().isOk());
        mover(ownerA, p, "{\"type\":\"SALIDA\",\"quantity\":5}").andExpect(status().isOk());

        JsonNode r = reporte(ownerA, null);
        assertDinero(item(r, p).get("unitCost"), "25");
        assertThat(item(r, p).get("quantity").asInt()).isEqualTo(15);
        assertDinero(item(r, p).get("value"), "375");
    }

    @Test
    void unaEntradaSinCostoNoCambiaElCostoDelProducto() throws Exception {
        long p = crearProducto(ownerA, "Aceite", 0);
        entrada(ownerA, p, 10, "20").andExpect(status().isOk());
        entrada(ownerA, p, 5, null).andExpect(status().isOk());

        JsonNode r = reporte(ownerA, null);
        assertDinero(item(r, p).get("unitCost"), "20");
        assertThat(item(r, p).get("quantity").asInt()).isEqualTo(15);
        assertDinero(item(r, p).get("value"), "300");
    }

    @Test
    void siSeVaciaElStockLaSiguienteEntradaFijaUnCostoNuevo() throws Exception {
        long p = crearProducto(ownerA, "Aceite", 0);
        entrada(ownerA, p, 10, "20").andExpect(status().isOk());
        mover(ownerA, p, "{\"type\":\"SALIDA\",\"quantity\":10}").andExpect(status().isOk());
        entrada(ownerA, p, 4, "50").andExpect(status().isOk());

        assertDinero(item(reporte(ownerA, null), p).get("unitCost"), "50");
    }

    @Test
    void losProductosSinCostoSalenAparteYNoSumanAlTotal() throws Exception {
        long conCosto = crearProducto(ownerA, "Con costo", 0);
        long sinCosto = crearProducto(ownerA, "Sin costo", 7);
        long vacio = crearProducto(ownerA, "Sin stock", 0);
        entrada(ownerA, conCosto, 4, "10").andExpect(status().isOk());

        JsonNode r = reporte(ownerA, null);
        assertThat(r.get("items").size()).isEqualTo(2); // el de stock 0 no aparece
        assertThat(item(r, sinCosto).get("unitCost").isNull()).isTrue();
        assertThat(item(r, sinCosto).get("value").isNull()).isTrue();
        assertDinero(r.get("totalValue"), "40");
        assertThat(r.get("valuedProducts").asInt()).isEqualTo(1);
        assertThat(r.get("productsWithoutCost").asInt()).isEqualTo(1);
        assertThat(r.get("valuedUnits").asLong()).isEqualTo(4);
        assertThat(vacio).isPositive();
    }

    @Test
    void elAdministradorPuedeFijarYBorrarElCostoAMano() throws Exception {
        long p = crearProducto(ownerA, "Bateria", 6);
        ponerCosto(ownerA, p, "12.5").andExpect(status().isNoContent());
        JsonNode r = reporte(ownerA, null);
        assertDinero(item(r, p).get("unitCost"), "12.5");
        assertDinero(item(r, p).get("value"), "75");
        assertDinero(r.get("totalValue"), "75");

        ponerCosto(ownerA, p, "null").andExpect(status().isNoContent()); // sin costo
        assertThat(item(reporte(ownerA, null), p).get("unitCost").isNull()).isTrue();

        var entradas = auditLogs.findAll().stream().filter(a -> a.getAction().equals("INVENTORY_COST")).toList();
        assertThat(entradas).hasSize(2);
        assertThat(entradas.get(0).getDetails()).contains("sin costo -> 12.5");
    }

    @Test
    void validaLosCostos() throws Exception {
        long p = crearProducto(ownerA, "Bateria", 6);
        ponerCosto(ownerA, p, "-1").andExpect(status().isBadRequest());
        ponerCosto(ownerA, p, "2000000").andExpect(status().isBadRequest());
        entrada(ownerA, p, 1, "-5").andExpect(status().isBadRequest());
        // El costo solo va en una entrada.
        mover(ownerA, p, "{\"type\":\"SALIDA\",\"quantity\":1,\"unitCost\":5}").andExpect(status().isBadRequest());
        mover(ownerA, p, "{\"type\":\"AJUSTE\",\"quantity\":3,\"note\":\"conteo\",\"unitCost\":5}").andExpect(status().isBadRequest());
        assertThat(reporte(ownerA, null).get("productsWithoutCost").asInt()).isEqualTo(1);
    }

    @Test
    void elReportePuedeSerDeUnSoloAlmacen() throws Exception {
        String res = mvc.perform(get("/api/inventory/warehouses").with(ownerA)).andReturn().getResponse().getContentAsString();
        long principal = json.readTree(res).get(0).get("id").asLong();
        res = mvc.perform(post("/api/inventory/warehouses").with(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Norte\"}")).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long norte = json.readTree(res).get("id").asLong();

        long p = crearProducto(ownerA, "Bateria", 10);
        ponerCosto(ownerA, p, "10").andExpect(status().isNoContent());
        mvc.perform(post("/api/inventory/transfers").with(ownerA).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + p + ",\"fromWarehouseId\":" + principal
                                + ",\"toWarehouseId\":" + norte + ",\"quantity\":4}"))
                .andExpect(status().isCreated());

        JsonNode soloNorte = reporte(ownerA, norte);
        assertThat(soloNorte.get("warehouseName").asText()).isEqualTo("Norte");
        assertThat(item(soloNorte, p).get("quantity").asInt()).isEqualTo(4);
        assertDinero(soloNorte.get("totalValue"), "40");

        JsonNode soloPrincipal = reporte(ownerA, principal);
        assertDinero(soloPrincipal.get("totalValue"), "60");
        assertDinero(reporte(ownerA, null).get("totalValue"), "100"); // los almacenes suman el total
    }

    @Test
    void elCostoNoSeFiltraPorLasRespuestasDeProductosNiDelKardex() throws Exception {
        long p = crearProducto(ownerA, "Aceite", 0);
        entrada(ownerA, p, 10, "20").andExpect(status().isOk());

        String productos = mvc.perform(get("/api/products/my").with(ownerA)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String kardex = mvc.perform(get("/api/inventory/" + p + "/movements").with(ownerA)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String inventario = mvc.perform(get("/api/inventory").with(ownerA)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String respuestaEntrada = entrada(ownerA, p, 1, "30").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        for (String cuerpo : List.of(productos, kardex, inventario, respuestaEntrada)) {
            assertThat(cuerpo).doesNotContain("unitCost").doesNotContain("\"cost\"");
        }
    }

    @Test
    void soloElAdministradorVeElReporteYFijaCostosPeroElAlmaceneroPuedeRegistrarEntradasConCosto() throws Exception {
        RequestPostProcessor almacenero = empleadoDeA("almacen@test.local", BusinessRole.ALMACENERO);
        RequestPostProcessor vendedor = empleadoDeA("ventas@test.local", BusinessRole.VENDEDOR);
        long p = crearProducto(ownerA, "Aceite", 0);

        entrada(almacenero, p, 10, "20").andExpect(status().isOk());
        assertDinero(item(reporte(ownerA, null), p).get("unitCost"), "20");

        mvc.perform(get("/api/inventory/valuation").with(almacenero)).andExpect(status().isForbidden());
        mvc.perform(get("/api/inventory/valuation").with(vendedor)).andExpect(status().isForbidden());
        ponerCosto(almacenero, p, "99").andExpect(status().isForbidden());
        ponerCosto(vendedor, p, "99").andExpect(status().isForbidden());
        assertDinero(item(reporte(ownerA, null), p).get("unitCost"), "20");
    }

    @Test
    void otraEmpresaNoVeNiCambiaMisCostos() throws Exception {
        long p = crearProducto(ownerA, "Privado", 0);
        entrada(ownerA, p, 10, "20").andExpect(status().isOk());

        ponerCosto(ownerB, p, "1").andExpect(status().isNotFound());
        assertThat(reporte(ownerB, null).get("items").size()).isZero();
        assertDinero(reporte(ownerB, null).get("totalValue"), "0");

        // El almacen de otra empresa tampoco se puede usar como filtro.
        String res = mvc.perform(get("/api/inventory/warehouses").with(ownerA)).andReturn().getResponse().getContentAsString();
        long principalA = json.readTree(res).get(0).get("id").asLong();
        mvc.perform(get("/api/inventory/valuation").with(ownerB).param("warehouseId", String.valueOf(principalA)))
                .andExpect(status().isNotFound());
        assertDinero(item(reporte(ownerA, null), p).get("unitCost"), "20");
    }

    @Test
    void laEntradaConCostoGuardaElMovimientoUnaSolaVezYConSuCosto() throws Exception {
        long p = crearProducto(ownerA, "Aceite", 0);
        Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();

        entrada(ownerA, p, 10, "12.5").andExpect(status().isOk());
        em.flush();

        // sin segundo guardado: el movimiento se inserta con su costo y nunca se actualiza
        var movimiento = stats.getEntityStatistics("com.saas.automotriz.model.InventoryMovement");
        assertThat(movimiento.getInsertCount()).isEqualTo(1);
        assertThat(movimiento.getUpdateCount()).isZero();
        java.math.BigDecimal costo = em.createQuery(
                "SELECT m.unitCost FROM InventoryMovement m WHERE m.product.id = :id ORDER BY m.id DESC", java.math.BigDecimal.class)
                .setParameter("id", p).setMaxResults(1).getSingleResult();
        assertThat(costo).isEqualByComparingTo("12.5");
    }

    @Test
    void unMovimientoSinCostoQuedaSinCosto() throws Exception {
        long p = crearProducto(ownerA, "Filtro", 0);
        entrada(ownerA, p, 5, null).andExpect(status().isOk());
        java.math.BigDecimal costo = em.createQuery(
                "SELECT m.unitCost FROM InventoryMovement m WHERE m.product.id = :id ORDER BY m.id DESC", java.math.BigDecimal.class)
                .setParameter("id", p).setMaxResults(1).getSingleResult();
        assertThat(costo).isNull();
    }
}
