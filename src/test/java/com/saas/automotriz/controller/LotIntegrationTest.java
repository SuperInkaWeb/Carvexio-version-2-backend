package com.saas.automotriz.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.BusinessMember;
import com.saas.automotriz.model.BusinessMemberStatus;
import com.saas.automotriz.model.BusinessRole;
import com.saas.automotriz.model.Cart;
import com.saas.automotriz.model.CartItem;
import com.saas.automotriz.model.Product;
import com.saas.automotriz.model.ProductLot;
import com.saas.automotriz.model.Role;
import com.saas.automotriz.model.User;
import com.saas.automotriz.repository.BusinessMemberRepository;
import com.saas.automotriz.repository.BusinessRepository;
import com.saas.automotriz.repository.CartRepository;
import com.saas.automotriz.repository.ProductLotRepository;
import com.saas.automotriz.repository.ProductRepository;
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
import org.springframework.jdbc.core.JdbcTemplate;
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

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * E3-08: lotes y vencimientos. Un producto que controla lotes reparte su stock en lotes; las salidas
 * toman primero lo que vence antes (FEFO) y, sin vencimiento, lo que entro primero (FIFO); las ventas no
 * toman lotes vencidos; hay alerta de vencimiento y trazabilidad por lote.
 * Prueba hermetica: levanta su propio Postgres (Testcontainers).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@ActiveProfiles("test")
@Testcontainers
class LotIntegrationTest {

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
    @Autowired ProductLotRepository lotRepo;
    @Autowired CartRepository carts;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManagerFactory emf;
    @PersistenceContext EntityManager em;

    private final ObjectMapper json = new ObjectMapper();

    private RequestPostProcessor ownerA;
    private RequestPostProcessor ownerB;
    private Business businessA;

    @BeforeEach
    void setUp() {
        ownerA = empresa("lote-a@test.local", "Taller A");
        businessA = businesses.findByOwnerId(users.findFirstByEmailIgnoreCase("lote-a@test.local").orElseThrow().getId()).orElseThrow();
        ownerB = empresa("lote-b@test.local", "Taller B");
    }

    // ---------------------------------------------------------------- ayudas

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

    private long crearProducto(RequestPostProcessor dueno, String nombre, int stock, boolean controlaLotes) throws Exception {
        String res = mvc.perform(post("/api/products").with(dueno).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + nombre + "\",\"price\":10.0,\"stock\":" + stock
                                + ",\"trackLots\":" + controlaLotes + "}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return Long.parseLong(res.replaceAll(".*\"id\":(\\d+).*", "$1"));
    }

    private ResultActions mover(RequestPostProcessor quien, long productId, String body) throws Exception {
        return mvc.perform(post("/api/inventory/" + productId + "/movements").with(quien)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** Entrada con lote. codigo o vencimiento null = no se indican. */
    private ResultActions entrada(RequestPostProcessor quien, long productId, int cantidad, String codigo, LocalDate vence) throws Exception {
        StringBuilder b = new StringBuilder("{\"type\":\"ENTRADA\",\"quantity\":" + cantidad);
        if (codigo != null) b.append(",\"lotCode\":\"").append(codigo).append("\"");
        if (vence != null) b.append(",\"expiryDate\":\"").append(vence).append("\"");
        return mover(quien, productId, b.append("}").toString());
    }

    private ResultActions salida(RequestPostProcessor quien, long productId, int cantidad) throws Exception {
        return mover(quien, productId, "{\"type\":\"SALIDA\",\"quantity\":" + cantidad + "}");
    }

    private JsonNode lotes(RequestPostProcessor quien, long productId) throws Exception {
        String res = mvc.perform(get("/api/inventory/" + productId + "/lots").with(quien))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(res);
    }

    private JsonNode alerta(RequestPostProcessor quien, String query) throws Exception {
        String res = mvc.perform(get("/api/inventory/lots/expiring" + query).with(quien))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(res);
    }

    private JsonNode lote(JsonNode lista, String codigo) {
        for (JsonNode n : lista) if (codigo.equals(n.get("lotCode").asText())) return n;
        return null;
    }

    private int restante(RequestPostProcessor quien, long productId, String codigo) throws Exception {
        JsonNode l = lote(lotes(quien, productId), codigo);
        return l == null ? 0 : l.get("remainingQuantity").asInt();
    }

    /** Stock leido de la BD (las ventas lo descuentan con una consulta directa, que no refresca el cache). */
    private int stock(long productId) {
        return products.currentStock(productId);
    }

    private long sumaDeLotes(long productId) {
        return lotRepo.sumRemaining(products.findById(productId).orElseThrow());
    }

    /** Cambia a mano la fecha de vencimiento de un lote (para simular que ya vencio). */
    private void ponerVencimiento(long productId, String codigo, LocalDate fecha) {
        ProductLot l = lotRepo.findByProductAndLotCode(products.findById(productId).orElseThrow(), codigo).orElseThrow();
        l.setExpiryDate(fecha);
        lotRepo.save(l);
    }

    private static LocalDate enDias(int dias) {
        return LocalDate.now().plusDays(dias);
    }

    private long idDe(ResultActions res) throws Exception {
        return json.readTree(res.andReturn().getResponse().getContentAsString()).get("id").asLong();
    }

    // ---------------------------------------------------------------- producto sin lotes

    @Test
    void productoSinLotes_funcionaIgualYNoTieneLotes() throws Exception {
        long id = crearProducto(ownerA, "Espejo", 0, false);
        entrada(ownerA, id, 10, null, null).andExpect(status().is2xxSuccessful());
        salida(ownerA, id, 3).andExpect(status().is2xxSuccessful());

        assertThat(stock(id)).isEqualTo(7);
        assertThat(lotes(ownerA, id)).isEmpty();
        assertThat(sumaDeLotes(id)).isZero();
    }

    @Test
    void loteEnProductoQueNoLoControla_seRechazaYNoCambiaNada() throws Exception {
        long id = crearProducto(ownerA, "Espejo", 0, false);

        entrada(ownerA, id, 10, "L-1", enDias(30)).andExpect(status().isBadRequest());
        entrada(ownerA, id, 10, null, enDias(30)).andExpect(status().isBadRequest());

        assertThat(stock(id)).isZero();
    }

    @Test
    void loteEnUnaSalida_seRechaza() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 0, true);
        entrada(ownerA, id, 10, "L-1", enDias(30)).andExpect(status().is2xxSuccessful());

        mover(ownerA, id, "{\"type\":\"SALIDA\",\"quantity\":2,\"lotCode\":\"L-1\"}").andExpect(status().isBadRequest());

        assertThat(stock(id)).isEqualTo(10);
    }

    // ---------------------------------------------------------------- entradas

    @Test
    void entradaConLote_creaElLoteYSumaElStock() throws Exception {
        long id = crearProducto(ownerA, "Liquido de frenos", 0, true);
        LocalDate vence = enDias(40);

        entrada(ownerA, id, 10, "L-001", vence).andExpect(status().is2xxSuccessful());

        JsonNode lista = lotes(ownerA, id);
        assertThat(lista).hasSize(1);
        JsonNode l = lista.get(0);
        assertThat(l.get("lotCode").asText()).isEqualTo("L-001");
        assertThat(l.get("expiryDate").asText()).isEqualTo(vence.toString());
        assertThat(l.get("initialQuantity").asInt()).isEqualTo(10);
        assertThat(l.get("remainingQuantity").asInt()).isEqualTo(10);
        assertThat(l.get("status").asText()).isEqualTo("VIGENTE");
        assertThat(l.get("daysToExpiry").asInt()).isEqualTo(40);
        assertThat(stock(id)).isEqualTo(10);
        assertThat(sumaDeLotes(id)).isEqualTo(10);
    }

    @Test
    void elCostoNoSeExponeEnLosLotes() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 0, true);
        mover(ownerA, id, "{\"type\":\"ENTRADA\",\"quantity\":5,\"unitCost\":12.5,\"lotCode\":\"L-1\"}")
                .andExpect(status().is2xxSuccessful());

        String cuerpo = mvc.perform(get("/api/inventory/" + id + "/lots").with(ownerA))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(cuerpo).doesNotContain("unitCost").doesNotContain("12.5");

        String alerta = mvc.perform(get("/api/inventory/lots/expiring?days=365").with(ownerA))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(alerta).doesNotContain("unitCost");
    }

    @Test
    void mismoCodigo_sumaAlMismoLote_sinImportarMayusculas() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 0, true);
        LocalDate vence = enDias(40);

        entrada(ownerA, id, 10, "L-001", vence).andExpect(status().is2xxSuccessful());
        entrada(ownerA, id, 5, "l-001", vence).andExpect(status().is2xxSuccessful());

        JsonNode lista = lotes(ownerA, id);
        assertThat(lista).hasSize(1);
        assertThat(lista.get(0).get("lotCode").asText()).isEqualTo("L-001");
        assertThat(lista.get(0).get("remainingQuantity").asInt()).isEqualTo(15);
        assertThat(lista.get(0).get("initialQuantity").asInt()).isEqualTo(15);
        assertThat(stock(id)).isEqualTo(15);
    }

    @Test
    void mismoCodigoConOtraFecha_seRechazaYNoCambiaNada() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 0, true);
        entrada(ownerA, id, 10, "L-001", enDias(40)).andExpect(status().is2xxSuccessful());

        entrada(ownerA, id, 5, "L-001", enDias(80)).andExpect(status().isBadRequest());

        assertThat(stock(id)).isEqualTo(10);
        assertThat(restante(ownerA, id, "L-001")).isEqualTo(10);
    }

    @Test
    void vencimientoEnElPasado_seRechaza() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 0, true);

        entrada(ownerA, id, 10, "L-1", enDias(-1)).andExpect(status().isBadRequest());

        assertThat(stock(id)).isZero();
        assertThat(lotes(ownerA, id)).isEmpty();
    }

    @Test
    void codigoDeLoteMuyLargo_seRechaza() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 0, true);

        entrada(ownerA, id, 10, "X".repeat(65), null).andExpect(status().isBadRequest());

        assertThat(stock(id)).isZero();
    }

    @Test
    void entradaSinLote_vaAlLoteSinLote() throws Exception {
        long id = crearProducto(ownerA, "Bateria", 0, true);

        entrada(ownerA, id, 8, null, null).andExpect(status().is2xxSuccessful());

        JsonNode lista = lotes(ownerA, id);
        assertThat(lista).hasSize(1);
        assertThat(lista.get(0).get("lotCode").asText()).isEqualTo("SIN-LOTE");
        assertThat(lista.get(0).get("remainingQuantity").asInt()).isEqualTo(8);
        assertThat(lista.get(0).get("status").asText()).isEqualTo("SIN_VENCIMIENTO");
        assertThat(lista.get(0).get("expiryDate").isNull()).isTrue();
    }

    @Test
    void stockInicialDeUnProductoConLotes_quedaEnElLoteSinLote() throws Exception {
        long id = crearProducto(ownerA, "Bateria", 12, true);

        JsonNode lista = lotes(ownerA, id);
        assertThat(lista).hasSize(1);
        assertThat(lista.get(0).get("lotCode").asText()).isEqualTo("SIN-LOTE");
        assertThat(lista.get(0).get("remainingQuantity").asInt()).isEqualTo(12);
        assertThat(sumaDeLotes(id)).isEqualTo(stock(id));
    }

    // ---------------------------------------------------------------- salidas: FEFO y FIFO

    @Test
    void salida_FEFO_sacaPrimeroElLoteQueVenceAntes() throws Exception {
        long id = crearProducto(ownerA, "Liquido de frenos", 0, true);
        // B entra primero pero vence despues; A entra despues pero vence antes
        entrada(ownerA, id, 10, "B", enDias(90)).andExpect(status().is2xxSuccessful());
        entrada(ownerA, id, 10, "A", enDias(20)).andExpect(status().is2xxSuccessful());

        salida(ownerA, id, 4).andExpect(status().is2xxSuccessful());

        assertThat(restante(ownerA, id, "A")).isEqualTo(6);
        assertThat(restante(ownerA, id, "B")).isEqualTo(10);
        // el listado viene en el orden en que saldrian: primero el que vence antes
        JsonNode lista = lotes(ownerA, id);
        assertThat(lista.get(0).get("lotCode").asText()).isEqualTo("A");
        assertThat(lista.get(1).get("lotCode").asText()).isEqualTo("B");
        assertThat(stock(id)).isEqualTo(16);
        assertThat(sumaDeLotes(id)).isEqualTo(16);
    }

    @Test
    void salida_FIFO_sinVencimiento_sacaPrimeroElQueEntroAntes() throws Exception {
        long id = crearProducto(ownerA, "Espejo", 0, true);
        entrada(ownerA, id, 5, "VIEJO", null).andExpect(status().is2xxSuccessful());
        entrada(ownerA, id, 5, "NUEVO", null).andExpect(status().is2xxSuccessful());

        salida(ownerA, id, 3).andExpect(status().is2xxSuccessful());

        assertThat(restante(ownerA, id, "VIEJO")).isEqualTo(2);
        assertThat(restante(ownerA, id, "NUEVO")).isEqualTo(5);
    }

    @Test
    void salida_losLotesConVencimientoSalenAntesQueLosQueNoVencen() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 0, true);
        entrada(ownerA, id, 5, "SIN-FECHA", null).andExpect(status().is2xxSuccessful());
        entrada(ownerA, id, 5, "CON-FECHA", enDias(100)).andExpect(status().is2xxSuccessful());

        salida(ownerA, id, 2).andExpect(status().is2xxSuccessful());

        assertThat(restante(ownerA, id, "CON-FECHA")).isEqualTo(3);
        assertThat(restante(ownerA, id, "SIN-FECHA")).isEqualTo(5);
    }

    @Test
    void salidaQueCruzaLotes_tomaDeVarios_yDejaTrazabilidad() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 0, true);
        entrada(ownerA, id, 3, "A", enDias(20)).andExpect(status().is2xxSuccessful());
        long entradaB = idDe(entrada(ownerA, id, 10, "B", enDias(60)).andExpect(status().is2xxSuccessful()));

        long movimiento = idDe(salida(ownerA, id, 5).andExpect(status().is2xxSuccessful()));

        // A se agoto y sale del listado; B queda con 8
        assertThat(lote(lotes(ownerA, id), "A")).isNull();
        assertThat(restante(ownerA, id, "B")).isEqualTo(8);

        // de que lotes salio ese movimiento
        JsonNode usos = json.readTree(mvc.perform(get("/api/inventory/movements/" + movimiento + "/lots").with(ownerA))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(usos).hasSize(2);
        assertThat(usos.get(0).get("lotCode").asText()).isEqualTo("A");
        assertThat(usos.get(0).get("quantity").asInt()).isEqualTo(-3);
        assertThat(usos.get(1).get("lotCode").asText()).isEqualTo("B");
        assertThat(usos.get(1).get("quantity").asInt()).isEqualTo(-2);
        assertThat(usos.get(0).get("movementType").asText()).isEqualTo("SALIDA");

        // que movimientos tocaron el lote B: la salida (-2) y su entrada (+10)
        long loteB = lote(lotes(ownerA, id), "B").get("id").asLong();
        JsonNode historial = json.readTree(mvc.perform(get("/api/inventory/lots/" + loteB + "/movements").with(ownerA))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(historial).hasSize(2);
        assertThat(historial.get(0).get("movementId").asLong()).isEqualTo(movimiento);
        assertThat(historial.get(0).get("quantity").asInt()).isEqualTo(-2);
        assertThat(historial.get(1).get("movementId").asLong()).isEqualTo(entradaB);
        assertThat(historial.get(1).get("quantity").asInt()).isEqualTo(10);
    }

    @Test
    void salidaMayorQueElStock_seRechazaYNoCambiaNada() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 0, true);
        entrada(ownerA, id, 5, "A", enDias(30)).andExpect(status().is2xxSuccessful());

        salida(ownerA, id, 6).andExpect(status().isBadRequest());

        assertThat(stock(id)).isEqualTo(5);
        assertThat(restante(ownerA, id, "A")).isEqualTo(5);
    }

    // ---------------------------------------------------------------- lotes vencidos

    @Test
    void loteVencido_noSeVende() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 0, true);
        entrada(ownerA, id, 5, "VIEJO", enDias(20)).andExpect(status().is2xxSuccessful());
        entrada(ownerA, id, 3, "BUENO", enDias(50)).andExpect(status().is2xxSuccessful());
        ponerVencimiento(id, "VIEJO", enDias(-5)); // ya vencio

        // hay 8 en total pero solo 3 sin vencer
        salida(ownerA, id, 4).andExpect(status().isBadRequest());
        assertThat(stock(id)).isEqualTo(8);
        assertThat(restante(ownerA, id, "VIEJO")).isEqualTo(5);
        assertThat(restante(ownerA, id, "BUENO")).isEqualTo(3);

        // lo vigente si se vende, y sin tocar el vencido
        salida(ownerA, id, 3).andExpect(status().is2xxSuccessful());
        assertThat(restante(ownerA, id, "BUENO")).isZero();
        assertThat(restante(ownerA, id, "VIEJO")).isEqualTo(5);

        // ya solo quedan vencidos: no se vende y el mensaje lo explica
        String mensaje = salida(ownerA, id, 1).andExpect(status().isBadRequest())
                .andReturn().getResponse().getErrorMessage();
        assertThat(mensaje).contains("vencieron");
        assertThat(stock(id)).isEqualTo(5);
    }

    @Test
    void unLoteQueVenceHoy_todaviaSePuedeVender() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 0, true);
        entrada(ownerA, id, 5, "HOY", enDias(10)).andExpect(status().is2xxSuccessful());
        ponerVencimiento(id, "HOY", LocalDate.now());

        salida(ownerA, id, 2).andExpect(status().is2xxSuccessful());

        assertThat(restante(ownerA, id, "HOY")).isEqualTo(3);
        assertThat(lote(lotes(ownerA, id), "HOY").get("status").asText()).isEqualTo("POR_VENCER");
    }

    @Test
    void ajusteHaciaAbajo_puedeDarDeBajaUnLoteVencido() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 0, true);
        entrada(ownerA, id, 5, "VIEJO", enDias(20)).andExpect(status().is2xxSuccessful());
        entrada(ownerA, id, 3, "BUENO", enDias(50)).andExpect(status().is2xxSuccessful());
        ponerVencimiento(id, "VIEJO", enDias(-5));

        // se botan las 5 unidades vencidas: el stock real queda en 3
        mvc.perform(put("/api/inventory/" + id + "/stock?quantity=3").with(ownerA)).andExpect(status().isOk());

        assertThat(stock(id)).isEqualTo(3);
        assertThat(restante(ownerA, id, "VIEJO")).isZero();
        assertThat(restante(ownerA, id, "BUENO")).isEqualTo(3);
        assertThat(sumaDeLotes(id)).isEqualTo(3);
    }

    @Test
    void ajusteHaciaArriba_vaAlLoteSinLote() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 0, true);
        entrada(ownerA, id, 5, "A", enDias(30)).andExpect(status().is2xxSuccessful());

        mvc.perform(put("/api/inventory/" + id + "/stock?quantity=9").with(ownerA)).andExpect(status().isOk());

        assertThat(restante(ownerA, id, "A")).isEqualTo(5);
        assertThat(restante(ownerA, id, "SIN-LOTE")).isEqualTo(4);
        assertThat(sumaDeLotes(id)).isEqualTo(9);
    }

    // ---------------------------------------------------------------- activar y desactivar el control

    @Test
    void activarElControlConStock_creaElLoteSinLote() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 12, false);
        assertThat(lotes(ownerA, id)).isEmpty();

        mvc.perform(put("/api/products/" + id).with(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"trackLots\":true}")).andExpect(status().isOk());

        JsonNode lista = lotes(ownerA, id);
        assertThat(lista).hasSize(1);
        assertThat(lista.get(0).get("lotCode").asText()).isEqualTo("SIN-LOTE");
        assertThat(lista.get(0).get("remainingQuantity").asInt()).isEqualTo(12);
        assertThat(sumaDeLotes(id)).isEqualTo(12);
    }

    @Test
    void desactivarYVolverAActivar_reacomodaLosLotes() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 0, true);
        entrada(ownerA, id, 10, "A", enDias(30)).andExpect(status().is2xxSuccessful());

        mvc.perform(put("/api/products/" + id).with(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"trackLots\":false}")).andExpect(status().isOk());
        salida(ownerA, id, 4).andExpect(status().is2xxSuccessful()); // sin control: no toca lotes
        assertThat(stock(id)).isEqualTo(6);
        assertThat(lotes(ownerA, id)).isEmpty();

        mvc.perform(put("/api/products/" + id).with(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"trackLots\":true}")).andExpect(status().isOk());

        // al volver a activarlo, los lotes se ajustan al stock real
        assertThat(restante(ownerA, id, "A")).isEqualTo(6);
        assertThat(sumaDeLotes(id)).isEqualTo(6);
    }

    @Test
    void elProductoInformaSiControlaLotes() throws Exception {
        long conLotes = crearProducto(ownerA, "Aceite", 0, true);
        long sinLotes = crearProducto(ownerA, "Espejo", 0, false);

        String uno = mvc.perform(get("/api/products/my").with(ownerA))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode lista = json.readTree(uno);
        for (JsonNode p : lista) {
            if (p.get("id").asLong() == conLotes) assertThat(p.get("trackLots").asBoolean()).isTrue();
            if (p.get("id").asLong() == sinLotes) assertThat(p.get("trackLots").asBoolean()).isFalse();
        }
    }

    // ---------------------------------------------------------------- alerta de vencimiento

    @Test
    void alertaDeVencimiento_listaLosVencidosYLosQueVencenPronto() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 0, true);
        entrada(ownerA, id, 2, "VENCIDO", enDias(5)).andExpect(status().is2xxSuccessful());
        entrada(ownerA, id, 4, "PRONTO", enDias(10)).andExpect(status().is2xxSuccessful());
        entrada(ownerA, id, 5, "LEJOS", enDias(60)).andExpect(status().is2xxSuccessful());
        entrada(ownerA, id, 7, "SIN-FECHA", null).andExpect(status().is2xxSuccessful());
        entrada(ownerA, id, 1, "AGOTADO", enDias(7)).andExpect(status().is2xxSuccessful());
        ponerVencimiento(id, "VENCIDO", enDias(-3));
        // Se venden 3: salen del lote que vence antes entre los vigentes. AGOTADO (1 unidad, vence en 7 dias)
        // se agota y PRONTO (vence en 10) pierde 2. El vencido no se toca.
        salida(ownerA, id, 3).andExpect(status().is2xxSuccessful());

        JsonNode porDefecto = alerta(ownerA, "");
        // se espera: VENCIDO (vencio hace 3 dias) y PRONTO (con las unidades que le quedan); AGOTADO ya no alerta
        assertThat(porDefecto).hasSize(2);
        assertThat(porDefecto.get(0).get("lotCode").asText()).isEqualTo("VENCIDO");
        assertThat(porDefecto.get(0).get("status").asText()).isEqualTo("VENCIDO");
        assertThat(porDefecto.get(0).get("daysToExpiry").asInt()).isEqualTo(-3);
        assertThat(porDefecto.get(0).get("remainingQuantity").asInt()).isEqualTo(2);
        assertThat(porDefecto.get(1).get("lotCode").asText()).isEqualTo("PRONTO");
        assertThat(porDefecto.get(1).get("status").asText()).isEqualTo("POR_VENCER");
        assertThat(porDefecto.get(1).get("remainingQuantity").asInt()).isEqualTo(2);
        assertThat(porDefecto.get(1).get("productName").asText()).isEqualTo("Aceite");

        // con una ventana mas larga entra tambien el lote lejano; el que no vence nunca no aparece
        JsonNode amplia = alerta(ownerA, "?days=90");
        assertThat(amplia).hasSize(3);
        assertThat(amplia.get(2).get("lotCode").asText()).isEqualTo("LEJOS");
        assertThat(amplia.get(2).get("status").asText()).isEqualTo("VIGENTE");
    }

    @Test
    void alertaDeVencimiento_noIncluyeProductosQueYaNoControlanLotes() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 0, true);
        entrada(ownerA, id, 4, "PRONTO", enDias(10)).andExpect(status().is2xxSuccessful());
        assertThat(alerta(ownerA, "")).hasSize(1);

        mvc.perform(put("/api/products/" + id).with(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"trackLots\":false}")).andExpect(status().isOk());

        assertThat(alerta(ownerA, "")).isEmpty();
    }

    // ---------------------------------------------------------------- aislamiento y permisos

    @Test
    void otroTaller_noVeNiToca_losLotesDeMiEmpresa() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 0, true);
        long entrada = idDe(entrada(ownerA, id, 10, "A", enDias(5)).andExpect(status().is2xxSuccessful()));
        long loteA = lote(lotes(ownerA, id), "A").get("id").asLong();

        mvc.perform(get("/api/inventory/" + id + "/lots").with(ownerB)).andExpect(status().isNotFound());
        mvc.perform(get("/api/inventory/movements/" + entrada + "/lots").with(ownerB)).andExpect(status().isNotFound());
        mvc.perform(get("/api/inventory/lots/" + loteA + "/movements").with(ownerB)).andExpect(status().isNotFound());
        entrada(ownerB, id, 5, "HACKER", enDias(30)).andExpect(status().isNotFound());
        assertThat(alerta(ownerB, "?days=365")).isEmpty();

        assertThat(restante(ownerA, id, "A")).isEqualTo(10);
        assertThat(lote(lotes(ownerA, id), "HACKER")).isNull();
    }

    @Test
    void permisos_elVendedorNoVeLotes_elAlmaceneroSi() throws Exception {
        RequestPostProcessor vendedor = empleadoDeA("lote-vendedor@test.local", BusinessRole.VENDEDOR);
        RequestPostProcessor almacenero = empleadoDeA("lote-almacen@test.local", BusinessRole.ALMACENERO);
        long id = crearProducto(ownerA, "Aceite", 0, true);

        mvc.perform(get("/api/inventory/" + id + "/lots").with(vendedor)).andExpect(status().isForbidden());
        mvc.perform(get("/api/inventory/lots/expiring").with(vendedor)).andExpect(status().isForbidden());

        entrada(almacenero, id, 6, "L-ALM", enDias(30)).andExpect(status().is2xxSuccessful());
        assertThat(lotes(almacenero, id)).hasSize(1);
        assertThat(alerta(almacenero, "?days=60")).hasSize(1);
    }

    // ---------------------------------------------------------------- la suma de lotes siempre cuadra

    @Test
    void despuesDeVariasOperaciones_laSumaDeLosLotesEsElStock() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 5, true);
        assertThat(sumaDeLotes(id)).isEqualTo(stock(id));

        entrada(ownerA, id, 10, "A", enDias(20)).andExpect(status().is2xxSuccessful());
        assertThat(sumaDeLotes(id)).isEqualTo(stock(id));
        entrada(ownerA, id, 7, "B", enDias(70)).andExpect(status().is2xxSuccessful());
        assertThat(sumaDeLotes(id)).isEqualTo(stock(id));
        salida(ownerA, id, 12).andExpect(status().is2xxSuccessful());
        assertThat(sumaDeLotes(id)).isEqualTo(stock(id));
        mvc.perform(put("/api/inventory/" + id + "/stock?quantity=20").with(ownerA)).andExpect(status().isOk());
        assertThat(sumaDeLotes(id)).isEqualTo(stock(id));
        mvc.perform(put("/api/inventory/" + id + "/stock?quantity=4").with(ownerA)).andExpect(status().isOk());
        assertThat(sumaDeLotes(id)).isEqualTo(stock(id));
        salida(ownerA, id, 4).andExpect(status().is2xxSuccessful());

        assertThat(stock(id)).isZero();
        assertThat(sumaDeLotes(id)).isZero();
        assertThat(lotes(ownerA, id)).isEmpty();
    }

    // ---------------------------------------------------------------- venta en linea

    private RequestPostProcessor clienteConCarrito(String email, long productId, int cantidad) {
        User cliente = new User();
        cliente.setEmail(email);
        cliente.setName("Cliente");
        cliente.setRole(Role.CLIENTE);
        cliente = users.save(cliente);
        Cart carrito = new Cart();
        carrito.setClient(cliente);
        carrito.setItems(new ArrayList<>());
        CartItem item = new CartItem();
        item.setCart(carrito);
        item.setProduct(products.findById(productId).orElseThrow());
        item.setQuantity(cantidad);
        carrito.getItems().add(item);
        carts.save(carrito);
        return authentication(new UsernamePasswordAuthenticationToken(
                cliente, null, List.of(new SimpleGrantedAuthority("CLIENTE"))));
    }

    @Test
    void ventaEnLinea_descuentaDeLosLotesQueVencenPrimero() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 0, true);
        entrada(ownerA, id, 10, "TARDE", enDias(90)).andExpect(status().is2xxSuccessful());
        entrada(ownerA, id, 10, "PRONTO", enDias(15)).andExpect(status().is2xxSuccessful());
        RequestPostProcessor cliente = clienteConCarrito("cliente-lote@test.local", id, 4);

        mvc.perform(post("/api/orders/checkout").with(cliente).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk());

        assertThat(stock(id)).isEqualTo(16);
        assertThat(restante(ownerA, id, "PRONTO")).isEqualTo(6);
        assertThat(restante(ownerA, id, "TARDE")).isEqualTo(10);
        assertThat(sumaDeLotes(id)).isEqualTo(16);

        // queda en el Kardex y se sabe de que lote salio
        JsonNode kardex = json.readTree(mvc.perform(get("/api/inventory/" + id + "/movements").with(ownerA))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode venta = kardex.get(0);
        assertThat(venta.get("type").asText()).isEqualTo("SALIDA");
        JsonNode usos = json.readTree(mvc.perform(get("/api/inventory/movements/" + venta.get("id").asLong() + "/lots").with(ownerA))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(usos).hasSize(1);
        assertThat(usos.get(0).get("lotCode").asText()).isEqualTo("PRONTO");
        assertThat(usos.get(0).get("quantity").asInt()).isEqualTo(-4);
    }

    @Test
    void ventaEnLinea_noVendeUnLoteVencido_yNoCambiaNada() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 0, true);
        entrada(ownerA, id, 5, "VIEJO", enDias(10)).andExpect(status().is2xxSuccessful());
        ponerVencimiento(id, "VIEJO", enDias(-2));
        RequestPostProcessor cliente = clienteConCarrito("cliente-vencido@test.local", id, 2);

        mvc.perform(post("/api/orders/checkout").with(cliente).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());

        assertThat(stock(id)).isEqualTo(5);
        assertThat(restante(ownerA, id, "VIEJO")).isEqualTo(5);
    }

    // ---------------------------------------------------------------- consultar no modifica

    @Test
    void consultarLosLotesNoCreaNiCambiaNadaAunqueNoCuadrenConElStock_yUnaEscrituraSiLosAcomoda() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 10, true); // queda un lote SIN-LOTE de 10
        em.flush();
        jdbc.update("UPDATE products SET stock = 15 WHERE id = ?", id); // el stock cambio por fuera de los lotes
        em.clear();
        Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();

        JsonNode lista = lotes(ownerA, id);
        em.flush();

        // el GET solo muestra lo que hay: no crea lotes, no los actualiza
        assertThat(lista).hasSize(1);
        assertThat(lista.get(0).get("remainingQuantity").asInt()).isEqualTo(10);
        var estadisticas = stats.getEntityStatistics(ProductLot.class.getName());
        assertThat(estadisticas.getInsertCount()).isZero();
        assertThat(estadisticas.getUpdateCount()).isZero();
        assertThat(sumaDeLotes(id)).isEqualTo(10);

        // una escritura (entrada) si acomoda los lotes al stock real
        entrada(ownerA, id, 5, "NUEVO", enDias(60)).andExpect(status().is2xxSuccessful());
        assertThat(stock(id)).isEqualTo(20);
        assertThat(sumaDeLotes(id)).isEqualTo(20);
        assertThat(restante(ownerA, id, "SIN-LOTE")).isEqualTo(15);
    }

    @Test
    void editarUnProductoQueControlaLotesLosAcomodaAlStockReal() throws Exception {
        long id = crearProducto(ownerA, "Filtro", 8, true);
        em.flush();
        jdbc.update("DELETE FROM inventory_movement_lots");
        jdbc.update("DELETE FROM product_lots WHERE product_id = ?", id); // se pierden los lotes: stock 8, lotes 0
        em.clear();
        assertThat(lotes(ownerA, id)).isEmpty();

        mvc.perform(put("/api/products/" + id).with(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Filtro de aceite\"}")).andExpect(status().isOk());

        JsonNode lista = lotes(ownerA, id);
        assertThat(lista).hasSize(1);
        assertThat(lista.get(0).get("lotCode").asText()).isEqualTo("SIN-LOTE");
        assertThat(lista.get(0).get("remainingQuantity").asInt()).isEqualTo(8);
    }
}
