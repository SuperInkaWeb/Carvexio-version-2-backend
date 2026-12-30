package com.saas.automotriz.controller;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * E3-05: inventario fisico. Se cuenta, se revisan las diferencias y recien al aplicar el stock cambia,
 * dejando cada ajuste en el Kardex. Prueba hermetica: levanta su propio Postgres (Testcontainers).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@ActiveProfiles("test")
@Testcontainers
class StockCountIntegrationTest {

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
    @Autowired EntityManagerFactory emf;

    private RequestPostProcessor ownerA;
    private RequestPostProcessor ownerB;
    private Business businessA;

    @BeforeEach
    void setUp() {
        ownerA = empresa("conteo-a@test.local", "Taller A");
        businessA = businesses.findByOwnerId(users.findFirstByEmailIgnoreCase("conteo-a@test.local").orElseThrow().getId()).orElseThrow();
        ownerB = empresa("conteo-b@test.local", "Taller B");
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

    private long abrirConteo(RequestPostProcessor dueno, String nota) throws Exception {
        String body = nota == null ? "{}" : "{\"note\":\"" + nota + "\"}";
        String res = mvc.perform(post("/api/inventory/counts").with(dueno)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return Long.parseLong(res.replaceAll(".*\"id\":(\\d+).*", "$1"));
    }

    private ResultActions contar(RequestPostProcessor dueno, long conteoId, long productId, int contado) throws Exception {
        return mvc.perform(put("/api/inventory/counts/" + conteoId + "/lines").with(dueno)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\":" + productId + ",\"countedStock\":" + contado + "}"));
    }

    private ResultActions aplicar(RequestPostProcessor dueno, long conteoId) throws Exception {
        return mvc.perform(post("/api/inventory/counts/" + conteoId + "/apply").with(dueno));
    }

    private ResultActions kardex(RequestPostProcessor dueno, long productId) throws Exception {
        return mvc.perform(get("/api/inventory/" + productId + "/movements").with(dueno));
    }

    private int stockDe(long productId) {
        return products.findById(productId).orElseThrow().getStock();
    }

    @Test
    void seAbreUnConteoVacioYAbiertoNomas() throws Exception {
        mvc.perform(post("/api/inventory/counts").with(ownerA).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"Fin de mes\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.note").value("Fin de mes"))
                .andExpect(jsonPath("$.lineCount").value(0))
                .andExpect(jsonPath("$.createdByEmail").value("conteo-a@test.local"));
    }

    @Test
    void noSePuedeAbrirOtroConteoMientrasHayUnoAbierto() throws Exception {
        abrirConteo(ownerA, null);
        mvc.perform(post("/api/inventory/counts").with(ownerA).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isConflict());
        // Otra empresa no se ve afectada.
        abrirConteo(ownerB, null);
    }

    @Test
    void anotarLoContadoMuestraLaDiferenciaPeroNoCambiaElStock() throws Exception {
        long p = crearProducto(ownerA, "Bateria", 10);
        long c = abrirConteo(ownerA, null);

        contar(ownerA, c, p, 8).andExpect(status().isOk())
                .andExpect(jsonPath("$.lineCount").value(1))
                .andExpect(jsonPath("$.differenceCount").value(1))
                .andExpect(jsonPath("$.lines[0].systemStock").value(10))
                .andExpect(jsonPath("$.lines[0].countedStock").value(8))
                .andExpect(jsonPath("$.lines[0].difference").value(-2));

        assertThat(stockDe(p)).isEqualTo(10);
        kardex(ownerA, p).andExpect(jsonPath("$.length()").value(1)); // solo el stock inicial
    }

    @Test
    void corregirLaMismaLineaNoLaDuplica() throws Exception {
        long p = crearProducto(ownerA, "Filtro", 10);
        long c = abrirConteo(ownerA, null);
        contar(ownerA, c, p, 7).andExpect(status().isOk());
        contar(ownerA, c, p, 9).andExpect(status().isOk())
                .andExpect(jsonPath("$.lineCount").value(1))
                .andExpect(jsonPath("$.lines[0].countedStock").value(9));
    }

    @Test
    void aplicarDejaElStockEnLoContadoYCadaAjusteQuedaEnElKardex() throws Exception {
        long conDiferencia = crearProducto(ownerA, "Bateria", 10);
        long sinDiferencia = crearProducto(ownerA, "Filtro", 4);
        long c = abrirConteo(ownerA, "Fin de mes");
        contar(ownerA, c, conDiferencia, 8).andExpect(status().isOk());
        contar(ownerA, c, sinDiferencia, 4).andExpect(status().isOk());

        aplicar(ownerA, c).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPLIED"))
                .andExpect(jsonPath("$.appliedByEmail").value("conteo-a@test.local"))
                .andExpect(jsonPath("$.lineCount").value(2))
                .andExpect(jsonPath("$.differenceCount").value(1));

        assertThat(stockDe(conDiferencia)).isEqualTo(8);
        assertThat(stockDe(sinDiferencia)).isEqualTo(4);

        kardex(ownerA, conDiferencia).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].type").value("AJUSTE"))
                .andExpect(jsonPath("$[0].delta").value(-2))
                .andExpect(jsonPath("$[0].stockBefore").value(10))
                .andExpect(jsonPath("$[0].stockAfter").value(8))
                .andExpect(jsonPath("$[0].reference").value("Conteo #" + c))
                .andExpect(jsonPath("$[0].note").value("Inventario fisico #" + c + " - Fin de mes"))
                .andExpect(jsonPath("$[0].createdByEmail").value("conteo-a@test.local"));
        // El que no tuvo diferencia no genera movimiento nuevo.
        kardex(ownerA, sinDiferencia).andExpect(jsonPath("$.length()").value(1));

        var entradas = auditLogs.findAll().stream().filter(a -> a.getAction().equals("INVENTORY_COUNT_APPLIED")).toList();
        assertThat(entradas).hasSize(1);
        assertThat(entradas.get(0).getTargetId()).isEqualTo(c);
        assertThat(entradas.get(0).getDetails()).contains("1 de 2");
    }

    @Test
    void siElStockCambioDespuesDeContarNoSeAplicaNadaYSePideRecontar() throws Exception {
        long p1 = crearProducto(ownerA, "Bateria", 10);
        long p2 = crearProducto(ownerA, "Filtro", 5);
        long c = abrirConteo(ownerA, null);
        contar(ownerA, c, p1, 8).andExpect(status().isOk());
        contar(ownerA, c, p2, 3).andExpect(status().isOk());

        // Se vende una bateria despues de contar.
        mvc.perform(post("/api/inventory/" + p1 + "/movements").with(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"SALIDA\",\"quantity\":1}")).andExpect(status().isOk());

        aplicar(ownerA, c).andExpect(status().isConflict());

        assertThat(stockDe(p1)).isEqualTo(9); // quedo como estaba tras la venta
        assertThat(stockDe(p2)).isEqualTo(5); // el otro tampoco se toco
        mvc.perform(get("/api/inventory/counts/" + c).with(ownerA))
                .andExpect(jsonPath("$.status").value("OPEN"));

        // Volver a contar ese producto actualiza el stock del sistema y ya se puede aplicar.
        contar(ownerA, c, p1, 8).andExpect(status().isOk())
                .andExpect(jsonPath("$.lines[?(@.productId==" + p1 + ")].systemStock").value(9));
    }

    @Test
    void noSePuedeAplicarUnConteoSinProductos() throws Exception {
        long c = abrirConteo(ownerA, null);
        aplicar(ownerA, c).andExpect(status().isBadRequest());
    }

    @Test
    void cancelarNoTocaElStockYPermiteAbrirOtro() throws Exception {
        long p = crearProducto(ownerA, "Bateria", 10);
        long c = abrirConteo(ownerA, null);
        contar(ownerA, c, p, 1).andExpect(status().isOk());

        mvc.perform(post("/api/inventory/counts/" + c + "/cancel").with(ownerA))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        assertThat(stockDe(p)).isEqualTo(10);

        contar(ownerA, c, p, 2).andExpect(status().isConflict());
        aplicar(ownerA, c).andExpect(status().isConflict());
        abrirConteo(ownerA, null); // ya no hay uno abierto
    }

    @Test
    void unConteoAplicadoNoSePuedeAplicarDosVeces() throws Exception {
        long p = crearProducto(ownerA, "Bateria", 10);
        long c = abrirConteo(ownerA, null);
        contar(ownerA, c, p, 6).andExpect(status().isOk());
        aplicar(ownerA, c).andExpect(status().isOk());
        aplicar(ownerA, c).andExpect(status().isConflict());
        assertThat(stockDe(p)).isEqualTo(6);
        kardex(ownerA, p).andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void sePuedeQuitarUnProductoDelConteo() throws Exception {
        long p = crearProducto(ownerA, "Bateria", 10);
        long c = abrirConteo(ownerA, null);
        contar(ownerA, c, p, 6).andExpect(status().isOk());
        mvc.perform(delete("/api/inventory/counts/" + c + "/lines/" + p).with(ownerA))
                .andExpect(status().isOk()).andExpect(jsonPath("$.lineCount").value(0));
        mvc.perform(delete("/api/inventory/counts/" + c + "/lines/" + p).with(ownerA))
                .andExpect(status().isNotFound());
    }

    @Test
    void validaLosDatosDeLaLinea() throws Exception {
        long p = crearProducto(ownerA, "Bateria", 10);
        long c = abrirConteo(ownerA, null);
        contar(ownerA, c, p, -1).andExpect(status().isBadRequest());
        mvc.perform(put("/api/inventory/counts/" + c + "/lines").with(ownerA)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"countedStock\":3}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/inventory/counts/" + c + "/lines").with(ownerA)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"productId\":" + p + "}"))
                .andExpect(status().isBadRequest());
        contar(ownerA, c, 999999, 3).andExpect(status().isNotFound());
    }

    @Test
    void otraEmpresaNoVeNiTocaMisConteosNiMisProductos() throws Exception {
        long p = crearProducto(ownerA, "Privado", 10);
        long c = abrirConteo(ownerA, null);
        contar(ownerA, c, p, 4).andExpect(status().isOk());

        mvc.perform(get("/api/inventory/counts/" + c).with(ownerB)).andExpect(status().isNotFound());
        contar(ownerB, c, p, 0).andExpect(status().isNotFound());
        aplicar(ownerB, c).andExpect(status().isNotFound());
        mvc.perform(post("/api/inventory/counts/" + c + "/cancel").with(ownerB)).andExpect(status().isNotFound());
        mvc.perform(get("/api/inventory/counts").with(ownerB))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));

        // Un producto de A no entra en un conteo de B.
        long cb = abrirConteo(ownerB, null);
        contar(ownerB, cb, p, 0).andExpect(status().isNotFound());
        assertThat(stockDe(p)).isEqualTo(10);
    }

    @Test
    void soloAdministradorYAlmaceneroPuedenContar() throws Exception {
        RequestPostProcessor almacenero = empleadoDeA("almacen@test.local", BusinessRole.ALMACENERO);
        RequestPostProcessor vendedor = empleadoDeA("ventas@test.local", BusinessRole.VENDEDOR);

        mvc.perform(post("/api/inventory/counts").with(vendedor).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/inventory/counts").with(vendedor)).andExpect(status().isForbidden());

        long c = abrirConteo(almacenero, "Contado por almacen");
        long p = crearProducto(ownerA, "Bateria", 10);
        contar(almacenero, c, p, 9).andExpect(status().isOk());
        aplicar(vendedor, c).andExpect(status().isForbidden());
        aplicar(almacenero, c).andExpect(status().isOk());
        assertThat(stockDe(p)).isEqualTo(9);
    }

    // ---------- la lista de conteos (rendimiento) ----------

    private void cancelar(RequestPostProcessor dueno, long conteoId) throws Exception {
        mvc.perform(post("/api/inventory/counts/" + conteoId + "/cancel").with(dueno)).andExpect(status().isOk());
    }

    @Test
    void laListaTraeLosContadoresDeCadaConteo() throws Exception {
        long p1 = crearProducto(ownerA, "Aceite", 10);
        long p2 = crearProducto(ownerA, "Filtro", 20);

        long c1 = abrirConteo(ownerA, "primero");
        contar(ownerA, c1, p1, 5).andExpect(status().isOk());   // con diferencia
        contar(ownerA, c1, p2, 20).andExpect(status().isOk());  // sin diferencia
        cancelar(ownerA, c1);

        long c2 = abrirConteo(ownerA, "segundo");
        contar(ownerA, c2, p1, 10).andExpect(status().isOk());  // sin diferencia
        cancelar(ownerA, c2);

        long c3 = abrirConteo(ownerA, "tercero");               // abierto y vacio

        mvc.perform(get("/api/inventory/counts").with(ownerA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].id").value(c3))
                .andExpect(jsonPath("$[0].lineCount").value(0))
                .andExpect(jsonPath("$[0].differenceCount").value(0))
                .andExpect(jsonPath("$[1].id").value(c2))
                .andExpect(jsonPath("$[1].lineCount").value(1))
                .andExpect(jsonPath("$[1].differenceCount").value(0))
                .andExpect(jsonPath("$[2].id").value(c1))
                .andExpect(jsonPath("$[2].lineCount").value(2))
                .andExpect(jsonPath("$[2].differenceCount").value(1))
                .andExpect(jsonPath("$[0].lines").doesNotExist());
    }

    @Test
    void laListaNoHaceMasConsultasAunqueHayaMasConteos() throws Exception {
        long p1 = crearProducto(ownerA, "Aceite", 10);
        long p2 = crearProducto(ownerA, "Filtro", 20);
        Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);

        long c = abrirConteo(ownerA, null);
        contar(ownerA, c, p1, 1).andExpect(status().isOk());
        contar(ownerA, c, p2, 2).andExpect(status().isOk());
        mvc.perform(get("/api/inventory/counts").with(ownerA)).andExpect(status().isOk()); // calentamiento

        stats.clear();
        mvc.perform(get("/api/inventory/counts").with(ownerA)).andExpect(status().isOk());
        long conUno = stats.getPrepareStatementCount();

        for (int i = 0; i < 5; i++) { // seis conteos en total, todos con lineas
            cancelar(ownerA, c);
            c = abrirConteo(ownerA, null);
            contar(ownerA, c, p1, 1).andExpect(status().isOk());
            contar(ownerA, c, p2, 2).andExpect(status().isOk());
        }
        mvc.perform(get("/api/inventory/counts").with(ownerA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(6));

        stats.clear();
        mvc.perform(get("/api/inventory/counts").with(ownerA)).andExpect(status().isOk());
        long conSeis = stats.getPrepareStatementCount();

        assertThat(conSeis).as("consultas con 6 conteos vs con 1").isEqualTo(conUno);
    }
}
