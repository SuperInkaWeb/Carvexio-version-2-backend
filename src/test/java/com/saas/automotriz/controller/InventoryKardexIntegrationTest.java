package com.saas.automotriz.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.Cart;
import com.saas.automotriz.model.CartItem;
import com.saas.automotriz.model.Role;
import com.saas.automotriz.model.User;
import com.saas.automotriz.repository.AuditLogRepository;
import com.saas.automotriz.repository.BusinessRepository;
import com.saas.automotriz.repository.CartRepository;
import com.saas.automotriz.repository.ProductRepository;
import com.saas.automotriz.repository.UserRepository;
import com.saas.automotriz.service.Auth0ManagementService;
import com.saas.automotriz.service.EmailService;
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

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * E3-04: Kardex (entradas, salidas y ajustes). Cada movimiento queda registrado y el stock cuadra.
 * Prueba de integracion hermetica: levanta su propio Postgres (Testcontainers), igual que las pruebas de E2.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@ActiveProfiles("test")
@Testcontainers
class InventoryKardexIntegrationTest {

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
    @Autowired ProductRepository products;
    @Autowired AuditLogRepository auditLogs;
    @Autowired CartRepository carts;

    private RequestPostProcessor ownerA;
    private RequestPostProcessor ownerB;

    @BeforeEach
    void setUp() {
        ownerA = empresa("kardex-a@test.local", "Taller A");
        ownerB = empresa("kardex-b@test.local", "Taller B");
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

    private ResultActions kardex(RequestPostProcessor dueno, long productId) throws Exception {
        return mvc.perform(get("/api/inventory/" + productId + "/movements").with(dueno));
    }

    private int stockDe(long productId) {
        return products.findById(productId).orElseThrow().getStock();
    }

    @Test
    void productoNuevoConStockEmpiezaSuKardexConUnaEntradaInicial() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 8);
        kardex(ownerA, id).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].type").value("ENTRADA"))
                .andExpect(jsonPath("$[0].delta").value(8))
                .andExpect(jsonPath("$[0].stockBefore").value(0))
                .andExpect(jsonPath("$[0].stockAfter").value(8))
                .andExpect(jsonPath("$[0].note").value("Stock inicial"));
    }

    @Test
    void productoNuevoSinStockNoGeneraMovimientos() throws Exception {
        long id = crearProducto(ownerA, "Vacio", 0);
        kardex(ownerA, id).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void entradaSumaAlStockYQuedaRegistrada() throws Exception {
        long id = crearProducto(ownerA, "Filtro", 10);
        mover(ownerA, id, "{\"type\":\"ENTRADA\",\"quantity\":5,\"note\":\"Compra\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("ENTRADA"))
                .andExpect(jsonPath("$.delta").value(5))
                .andExpect(jsonPath("$.stockBefore").value(10))
                .andExpect(jsonPath("$.stockAfter").value(15))
                .andExpect(jsonPath("$.createdByEmail").value("kardex-a@test.local"));
        assertThat(stockDe(id)).isEqualTo(15);
    }

    @Test
    void salidaRestaAlStockYQuedaRegistrada() throws Exception {
        long id = crearProducto(ownerA, "Bujia", 10);
        mover(ownerA, id, "{\"type\":\"SALIDA\",\"quantity\":4}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delta").value(-4))
                .andExpect(jsonPath("$.stockBefore").value(10))
                .andExpect(jsonPath("$.stockAfter").value(6));
        assertThat(stockDe(id)).isEqualTo(6);
    }

    @Test
    void salidaMayorAlStockSeRechazaYNoCambiaNada() throws Exception {
        long id = crearProducto(ownerA, "Pastilla", 3);
        mover(ownerA, id, "{\"type\":\"SALIDA\",\"quantity\":4}").andExpect(status().isBadRequest());
        assertThat(stockDe(id)).isEqualTo(3);
        kardex(ownerA, id).andExpect(jsonPath("$.length()").value(1)); // solo el stock inicial
    }

    @Test
    void ajusteFijaElStockRealYRegistraLaDiferencia() throws Exception {
        long id = crearProducto(ownerA, "Liquido", 10);
        mover(ownerA, id, "{\"type\":\"AJUSTE\",\"quantity\":7,\"note\":\"Conteo fisico\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delta").value(-3))
                .andExpect(jsonPath("$.stockBefore").value(10))
                .andExpect(jsonPath("$.stockAfter").value(7));
        assertThat(stockDe(id)).isEqualTo(7);
    }

    @Test
    void ajusteSinNotaOSinCambioSeRechaza() throws Exception {
        long id = crearProducto(ownerA, "Correa", 10);
        mover(ownerA, id, "{\"type\":\"AJUSTE\",\"quantity\":7}").andExpect(status().isBadRequest());
        mover(ownerA, id, "{\"type\":\"AJUSTE\",\"quantity\":10,\"note\":\"igual\"}").andExpect(status().isBadRequest());
        assertThat(stockDe(id)).isEqualTo(10);
    }

    @Test
    void cantidadesInvalidasSeRechazan() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 10);
        mover(ownerA, id, "{\"type\":\"ENTRADA\",\"quantity\":0}").andExpect(status().isBadRequest());
        mover(ownerA, id, "{\"type\":\"ENTRADA\",\"quantity\":-2}").andExpect(status().isBadRequest());
        mover(ownerA, id, "{\"type\":\"SALIDA\",\"quantity\":0}").andExpect(status().isBadRequest());
        mover(ownerA, id, "{\"type\":\"AJUSTE\",\"quantity\":-1,\"note\":\"x\"}").andExpect(status().isBadRequest());
        mover(ownerA, id, "{\"type\":\"ENTRADA\"}").andExpect(status().isBadRequest());
        mover(ownerA, id, "{\"quantity\":3}").andExpect(status().isBadRequest());
        mover(ownerA, id, "{\"type\":\"ENTRADA\",\"quantity\":2000000}").andExpect(status().isBadRequest());
        assertThat(stockDe(id)).isEqualTo(10);
    }

    @Test
    void elKardexCuadraSiempreConElStockActual() throws Exception {
        long id = crearProducto(ownerA, "Neumatico", 20);
        mover(ownerA, id, "{\"type\":\"SALIDA\",\"quantity\":5}").andExpect(status().isOk());
        mover(ownerA, id, "{\"type\":\"ENTRADA\",\"quantity\":12}").andExpect(status().isOk());
        mover(ownerA, id, "{\"type\":\"AJUSTE\",\"quantity\":25,\"note\":\"Conteo\"}").andExpect(status().isOk());
        mover(ownerA, id, "{\"type\":\"SALIDA\",\"quantity\":1}").andExpect(status().isOk());

        String body = kardex(ownerA, id).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5)).andReturn().getResponse().getContentAsString();
        List<Integer> before = com.jayway.jsonpath.JsonPath.read(body, "$[*].stockBefore");
        List<Integer> after = com.jayway.jsonpath.JsonPath.read(body, "$[*].stockAfter");
        List<Integer> delta = com.jayway.jsonpath.JsonPath.read(body, "$[*].delta");
        // del mas reciente al mas antiguo: cada linea cuadra y empalma con la siguiente
        for (int i = 0; i < before.size(); i++) {
            assertThat(after.get(i)).isEqualTo(before.get(i) + delta.get(i));
            if (i + 1 < before.size()) assertThat(before.get(i)).isEqualTo(after.get(i + 1));
        }
        assertThat(before.get(before.size() - 1)).isEqualTo(0);
        assertThat(after.get(0)).isEqualTo(stockDe(id)).isEqualTo(24);
    }

    @Test
    void ajusteRapidoDelInventarioYEdicionDelProductoTambienQuedanRegistrados() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 10);
        mvc.perform(put("/api/inventory/" + id + "/stock").with(ownerA).param("quantity", "6"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.stock").value(6));
        mvc.perform(put("/api/products/" + id).with(ownerA).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stock\":9}"))
                .andExpect(status().isOk());

        kardex(ownerA, id).andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].type").value("AJUSTE"))
                .andExpect(jsonPath("$[0].stockBefore").value(6))
                .andExpect(jsonPath("$[0].stockAfter").value(9))
                .andExpect(jsonPath("$[1].stockBefore").value(10))
                .andExpect(jsonPath("$[1].stockAfter").value(6));
    }

    @Test
    void editarUnProductoSinTocarElStockNoGeneraMovimientos() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 10);
        mvc.perform(put("/api/products/" + id).with(ownerA).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Aceite 5W-30\"}"))
                .andExpect(status().isOk());
        kardex(ownerA, id).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void losMovimientosManualesQuedanEnLaAuditoriaGeneral() throws Exception {
        long id = crearProducto(ownerA, "Auditado", 10);
        mover(ownerA, id, "{\"type\":\"SALIDA\",\"quantity\":3,\"note\":\"Merma\"}").andExpect(status().isOk());
        mvc.perform(put("/api/inventory/" + id + "/stock").with(ownerA).param("quantity", "2")).andExpect(status().isOk());

        var entries = auditLogs.findAll().stream().filter(a -> Long.valueOf(id).equals(a.getTargetId())).toList();
        assertThat(entries).extracting(a -> a.getAction()).containsExactlyInAnyOrder("INVENTORY_SALIDA", "INVENTORY_AJUSTE");
        assertThat(entries).allSatisfy(a -> {
            assertThat(a.getActorEmail()).isEqualTo("kardex-a@test.local");
            assertThat(a.getTargetType()).isEqualTo("PRODUCT");
        });
        assertThat(entries.stream().filter(a -> a.getAction().equals("INVENTORY_SALIDA")).findFirst().orElseThrow().getDetails())
                .contains("-3").contains("10 -> 7").contains("Merma");
    }

    @Test
    void elKardexDelNegocioSeFiltraPorTipo() throws Exception {
        long a = crearProducto(ownerA, "Uno", 10);
        long b = crearProducto(ownerA, "Dos", 10);
        mover(ownerA, a, "{\"type\":\"SALIDA\",\"quantity\":2}").andExpect(status().isOk());
        mover(ownerA, b, "{\"type\":\"SALIDA\",\"quantity\":1}").andExpect(status().isOk());

        mvc.perform(get("/api/inventory/movements").with(ownerA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4));
        mvc.perform(get("/api/inventory/movements").with(ownerA).param("type", "SALIDA"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].productName").value("Dos"));
        mvc.perform(get("/api/inventory/movements").with(ownerA).param("limit", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void otraEmpresaNoPuedeMoverNiVerElKardex() throws Exception {
        long id = crearProducto(ownerA, "Privado", 10);

        mover(ownerB, id, "{\"type\":\"SALIDA\",\"quantity\":1}").andExpect(status().isNotFound());
        mover(ownerB, id, "{\"type\":\"ENTRADA\",\"quantity\":1}").andExpect(status().isNotFound());
        mvc.perform(put("/api/inventory/" + id + "/stock").with(ownerB).param("quantity", "0"))
                .andExpect(status().isForbidden());
        assertThat(stockDe(id)).isEqualTo(10);

        kardex(ownerB, id).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/inventory/movements").with(ownerB)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    // ---------- venta en linea (checkout) ----------

    private RequestPostProcessor clienteConCarrito(String email, long[] productIds, int[] cantidades) {
        User cliente = new User();
        cliente.setEmail(email);
        cliente.setName("Cliente");
        cliente.setRole(Role.CLIENTE);
        cliente = users.save(cliente);
        Cart carrito = new Cart();
        carrito.setClient(cliente);
        carrito.setItems(new ArrayList<>());
        for (int i = 0; i < productIds.length; i++) {
            CartItem item = new CartItem();
            item.setCart(carrito);
            item.setProduct(products.findById(productIds[i]).orElseThrow());
            item.setQuantity(cantidades[i]);
            carrito.getItems().add(item);
        }
        carts.save(carrito);
        return authentication(new UsernamePasswordAuthenticationToken(
                cliente, null, List.of(new SimpleGrantedAuthority("CLIENTE"))));
    }

    private ResultActions comprar(RequestPostProcessor cliente) throws Exception {
        return mvc.perform(post("/api/orders/checkout").with(cliente).contentType(MediaType.APPLICATION_JSON).content("{}"));
    }

    /** Stock leido de la BD (la compra lo descuenta con una consulta directa, no por la entidad). */
    private int stockActual(long productId) {
        return products.currentStock(productId);
    }

    @Test
    void laCompraEnLineaDescuentaElStockYElKardexAnotaElAntesYElDespues() throws Exception {
        long id = crearProducto(ownerA, "Aceite", 10);
        RequestPostProcessor cliente = clienteConCarrito("kx-cli1@test.local", new long[]{id}, new int[]{4});

        comprar(cliente).andExpect(status().isOk());

        assertThat(stockActual(id)).isEqualTo(6);
        JsonNode movs = new ObjectMapper().readTree(kardex(ownerA, id).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(movs).hasSize(2); // el stock inicial y la venta
        JsonNode venta = movs.get(0);
        assertThat(venta.get("type").asText()).isEqualTo("SALIDA");
        assertThat(venta.get("delta").asInt()).isEqualTo(-4);
        assertThat(venta.get("stockBefore").asInt()).isEqualTo(10);
        assertThat(venta.get("stockAfter").asInt()).isEqualTo(6);
    }

    @Test
    void laCompraConVariosProductosAnotaElStockDeCadaUno() throws Exception {
        long a = crearProducto(ownerA, "Filtro", 8);
        long b = crearProducto(ownerA, "Bujia", 20);
        RequestPostProcessor cliente = clienteConCarrito("kx-cli2@test.local", new long[]{a, b}, new int[]{3, 5});

        comprar(cliente).andExpect(status().isOk());

        assertThat(stockActual(a)).isEqualTo(5);
        assertThat(stockActual(b)).isEqualTo(15);
        kardex(ownerA, a).andExpect(jsonPath("$[0].stockBefore").value(8)).andExpect(jsonPath("$[0].stockAfter").value(5));
        kardex(ownerA, b).andExpect(jsonPath("$[0].stockBefore").value(20)).andExpect(jsonPath("$[0].stockAfter").value(15));
    }

    @Test
    void laCompraSinStockSuficienteSeRechazaYNoCambiaNada() throws Exception {
        long id = crearProducto(ownerA, "Pastilla", 3);
        RequestPostProcessor cliente = clienteConCarrito("kx-cli3@test.local", new long[]{id}, new int[]{4});

        comprar(cliente).andExpect(status().isBadRequest());

        assertThat(stockActual(id)).isEqualTo(3);
        kardex(ownerA, id).andExpect(jsonPath("$.length()").value(1)); // solo el stock inicial
    }

    @Test
    void laCompraDeTodoElStockLoDejaEnCero() throws Exception {
        long id = crearProducto(ownerA, "Ultimo", 2);
        RequestPostProcessor cliente = clienteConCarrito("kx-cli4@test.local", new long[]{id}, new int[]{2});

        comprar(cliente).andExpect(status().isOk());

        assertThat(stockActual(id)).isZero();
        kardex(ownerA, id).andExpect(jsonPath("$[0].stockAfter").value(0));
    }
}
